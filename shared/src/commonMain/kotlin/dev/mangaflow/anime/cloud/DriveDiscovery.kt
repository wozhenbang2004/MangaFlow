package dev.mangaflow.anime.cloud

import dev.mangaflow.anime.AnimeDetail
import dev.mangaflow.anime.AnimeDriveSelection
import dev.mangaflow.anime.AnimeLibraryStore
import dev.mangaflow.anime.sources.AnimeMetadataCache
import dev.mangaflow.anime.sources.animeHash
import dev.mangaflow.background.ApplicationOperations
import dev.mangaflow.experience.ContentCacheKind
import dev.mangaflow.json.JSONArray
import dev.mangaflow.json.JSONObject
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.monotonicTimeMillis
import dev.mangaflow.platform.storage.StorageLock
import dev.mangaflow.platform.storage.preferences
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit

/** A short visit may end before any DAV response. The application owns each finite scan. */
internal class DriveDiscovery(
    private val context: PlatformContext, private val accounts: DriveAccounts,
) : CloudDiscovery {
    private val scope = ApplicationOperations.get(context).scope
    private val library = AnimeLibraryStore.get(context)
    private val cache = AnimeMetadataCache.get(context)
    private val folders by lazy { preferences(context, "anime_drive_folders") }
    private val registry = StorageLock()
    private val searches = linkedMapOf<String, Search>()
    private val permits = Semaphore(4)
    private val requests = mutableMapOf<String, Deferred<List<CloudFile>>>()
    private val editFolders = Mutex()
    override val preference = library.state.map { it.cloudPreference }
        .stateIn(scope, SharingStarted.Eagerly, library.state.value.cloudPreference)

    private class Search(
        val detail: AnimeDetail, val owners: List<CloudAccount>, val generation: Long,
        val view: MutableStateFlow<SearchSnapshot> = MutableStateFlow(SearchSnapshot()),
    ) {
        val episodeIds = detail.episodes.mapTo(mutableSetOf()) { it.id }
        val tasks = mutableMapOf<String, Job>()
        val matching by lazy { DriveMatching(detail) }
        val merge = Mutex()
        val results = mutableMapOf<String, List<MediaAsset>>()
        val additions = mutableMapOf<String, MutableMap<String, MediaAsset>>()
        val cached = mutableSetOf<String>()
    }

    init {
        scope.launch(Dispatchers.Default) {
            library.state.map { it.cloudPreference to it.confirmedCloudMappings }.distinctUntilChanged().collect {
                val retained = synchronized(registry) { searches.values.toList() }
                for (search in retained) search.merge.withLock { project(search) }
            }
        }
        scope.launch(Dispatchers.Default) {
            accounts.accounts.collect {
                synchronized(registry) {
                    val current = accounts.accounts.value.filter(CloudAccount::enabled)
                    val stale = searches.values.filter { it.owners != current }
                    for (search in stale) {
                        searches.remove(search.detail.subject.id)
                        search.tasks.values.forEach { it.cancel() }
                        search.view.value = SearchSnapshot()
                    }
                }
            }
        }
    }

    override fun watch(detail: AnimeDetail, refresh: Boolean, retryId: String?): StateFlow<SearchSnapshot> =
        start(detail, refresh, retryId, replace = false)

    private fun start(requestedDetail: AnimeDetail, refresh: Boolean, retryId: String?, replace: Boolean,
        preferRetainedDetail: Boolean = false): StateFlow<SearchSnapshot> =
        synchronized(registry) {
            val id = requestedDetail.subject.id
            val owners = accounts.accounts.value.filter(CloudAccount::enabled)
            val previous = searches.remove(id)
            // Saving a work folder can outlive a same-work catalogue update.
            // Keep that retained search's detail and subscriber instead of replacing it with the old click.
            val detail = if (preferRetainedDetail) previous?.detail ?: requestedDetail else requestedDetail
            val search = if (previous != null && previous.detail == detail && previous.owners == owners &&
                previous.generation == cache.generation) previous else {
                previous?.tasks?.values?.forEach { it.cancel() }
                if (previous != null && previous.detail == detail && previous.owners == owners) {
                    // A cache clear changes the owner epoch. Keep the observed flow connected on manual refresh.
                    previous.view.value = SearchSnapshot()
                    Search(detail, owners, cache.generation, previous.view)
                } else Search(detail, owners, cache.generation)
            }
            searches[id] = search
            while (searches.size > 12) {
                val eldest = searches.entries.firstOrNull { it.key != id && it.value.view.subscriptionCount.value == 0 } ?: break
                searches.remove(eldest.key)?.tasks?.values?.forEach { it.cancel() }
            }
            for (account in owners) {
                if (retryId != null && retryId != account.id && search === previous) continue
                val active = search.tasks[account.id]
                if (active != null && !active.isCompleted) {
                    if (!replace) continue
                    active.cancel()
                }
                search.view.update { it.copy(running = it.running + account.id, failures = it.failures - account.id,
                    completed = it.completed - account.id) }
                search.tasks[account.id] = scope.launch(Dispatchers.Default) {
                    scan(search, account, refresh || retryId != null)
                }
            }
            search.view
        }

    override suspend fun addFolder(detail: AnimeDetail, accountId: String, path: String) = withContext(Dispatchers.IO) {
        val owner = account(accountId)
        val directory = path.trimEnd('/').ifEmpty { "/" }
        require(directory.within(owner.root)) { "只能选择已授权目录内的文件夹" }
        val key = owner.folderKey(detail)
        editFolders.withLock {
            val selected = folders.getStringSet(key).orEmpty()
            check(folders.edit().putStringSet(key, selected + directory).commit()) { "保存网盘目录失败" }
        }
        start(detail, refresh = true, retryId = accountId, replace = true, preferRetainedDetail = true)
        Unit
    }

    override suspend fun confirm(detail: AnimeDetail, episodeId: String, asset: MediaAsset) =
        confirmPlaybackFile(detail, episodeId, asset, null)

    internal suspend fun confirmPlaybackFile(detail: AnimeDetail, episodeId: String, asset: MediaAsset,
        selected: AnimeDriveSelection?) {
        selected?.checkCurrent(library.state.value)
        val file = asset.file
        val account = account(file.accountId)
        require(file.isVideo && file.path.within(account.root) &&
            detail.episodes.any { it.id == episodeId && it.subjectId == detail.subject.id }) { "请重新选择番剧和视频" }
        val digest = portableMediaKey(account, file)
        // Only a local lookup hint. On another device, the authorized drive must independently resolve this digest.
        withContext(Dispatchers.IO) {
            val parent = file.path.substringBeforeLast('/').ifEmpty { "/" }
            folders.edit().putString(account.locatorKey(digest), parent).apply()
        }
        check(this.account(file.accountId) == account) { "网盘账号已变化，请重新选择文件。" }
        library.confirmCloudMapping(detail.subject, episodeId, digest, selected)
        val search = synchronized(registry) { searches[detail.subject.id] } ?: return
        withContext(Dispatchers.Default) {
            search.merge.withLock {
                // A just copied file may not have been indexed by the original directory scan.
                val old = search.results[account.id].orEmpty()
                val observed = asset.copy(confirmed = false)
                if (old.none { it.file == file })
                    search.results[account.id] = old.filterNot { it.file.path == file.path } + observed
                if (account.id in search.view.value.running)
                    search.additions.getOrPut(account.id) { mutableMapOf() }[file.path] = observed
                project(search)
            }
        }
    }

    // Retain application ownership of submitted writes, while returning the actual
    // disk result to the settings page instead of reporting success on dispatch.
    override suspend fun setPreference(value: CloudPreference) {
        scope.async {
            try { library.setCloudPreference(value) }
            catch (cancel: CancellationException) { throw cancel }
            catch (failure: Exception) { throw IllegalStateException("无法保存片源偏好，请检查本地存储。", failure) }
        }.await()
    }

    override suspend fun clearPreferenceForRemovedAccount(accountId: String) {
        scope.async { library.clearCloudPreferredAccount(accountId) }.await()
    }

    private fun account(id: String) = accounts.accounts.value.firstOrNull { it.enabled && it.id == id }
        ?: throw DriveAuthRequired()

    /** Serialize merges per work. A late result from one account never replaces a sibling's rows. */
    private fun project(search: Search, finished: String? = null, failure: String? = null, task: Job? = null) {
        val state = library.state.value
        val assignments = state.confirmedCloudMappings[search.detail.subject.id].orEmpty().entries
            .groupBy({ it.value }, { it.key })
        val rows = search.owners.flatMap { owner ->
            search.results[owner.id].orEmpty().map { item ->
                val choices = if (assignments.isEmpty()) null else assignments[portableMediaKey(owner, item.file)]
                val correction = choices?.singleOrNull()
                when {
                    choices == null -> item
                    correction == null || correction !in search.episodeIds ->
                        item.copy(episodeId = null, confidence = Confidence.LOW, confirmed = false)
                    else -> item.copy(episodeId = correction, confidence = Confidence.HIGH, confirmed = true)
                }
            }
        }
        val sorted = rankedCloudMedia(rows, state.cloudPreference, search.owners)
        synchronized(registry) {
            if (searches[search.detail.subject.id] !== search || task?.isCancelled == true) return@synchronized
            search.view.update { old ->
                val next = old.copy(items = sorted, cached = search.cached.isNotEmpty())
                when {
                    finished == null -> next
                    failure == null -> next.copy(running = next.running - finished, completed = next.completed + finished,
                        failures = next.failures - finished)
                    else -> next.copy(running = next.running - finished, failures = next.failures + (finished to failure))
                }
            }
        }
    }

    private suspend fun scan(search: Search, owner: CloudAccount, force: Boolean) {
        val id = owner.id
        val task = currentCoroutineContext().job
        val key = owner.folderKey(search.detail)
        val snapshot = "cloud-search-v1:$key"
        val current = linkedMapOf<String, CloudFile>()
        val saved = linkedMapOf<String, CloudFile>()
        var failure: String? = null
        try {
            library.awaitLoaded()
            val pinned = withContext(Dispatchers.IO) { folders.getStringSet(key).orEmpty().filter { it.within(owner.root) }.toSet() }
            val remembered = withContext(Dispatchers.IO) {
                library.state.value.confirmedCloudMappings[search.detail.subject.id].orEmpty().values
                    .mapNotNull { folders.getString(owner.locatorKey(it)) }.filter { it.within(owner.root) }.toSet()
            }
            val matcher = search.matching
            fun selected(file: CloudFile): Boolean {
                val confirmed = library.state.value.confirmedCloudMappings[search.detail.subject.id]
                return !confirmed.isNullOrEmpty() && portableMediaKey(owner, file) in confirmed.values
            }
            val old = cachedFiles(snapshot, owner)
            old.forEach { saved[it.path] = it }

            suspend fun publish(complete: Boolean) {
                currentCoroutineContext().ensureActive()
                check(account(id) == owner) { "网盘配置已更新，请重新搜索" }
                val visible = if (complete && failure == null) current else saved + current
                val items = matcher.match(visible.values, pinned, ::selected)
                val visibleItems = search.merge.withLock {
                    currentCoroutineContext().ensureActive()
                    if (saved.isNotEmpty() && (!complete || failure != null)) search.cached += id else search.cached -= id
                    val added = search.additions[id].orEmpty()
                    val merged = if (added.isEmpty()) items else items.filterNot { it.file.path in added } + added.values
                    search.results[id] = merged
                    if (complete) search.additions.remove(id)
                    project(search, id.takeIf { complete }, failure, task)
                    merged
                }
                if (current.isNotEmpty() || complete && failure == null)
                    remember(snapshot, visibleItems.flatMap { listOf(it.file) + it.subtitles }.distinctBy { it.path }, search.generation)
            }
            if (old.isNotEmpty()) publish(complete = false)
            val queue = ArrayDeque<String>()
            val seen = mutableSetOf<String>()
            fun offer(path: String, priority: Boolean) {
                if (path.within(owner.root) && seen.add(path)) {
                    if (priority) queue.addFirst(path) else queue.addLast(path)
                }
            }
            offer(owner.root, false)
            owner.importDir.takeIf { it.isNotBlank() }?.let { offer(it, true) }
            pinned.forEach { offer(it, true) }
            remembered.forEach { offer(it, true) }
            var visited = 0
            var lastUpdate = 0L
            val ended = withTimeoutOrNull(60_000L) {
                // Search supplements the directory fallback. A failed index must not discard local matches.
                val driver = accounts.provider(id)
                val hits = linkedSetOf<String>()
                if (driver is CloudSearchProvider && CloudCapability.SEARCH in driver.capabilities) {
                    val queries = cloudSearchTerms(cloudDetailTitles(search.detail))
                    // Account indexes are independent of public search. Keep successful
                    // paths if a later name times out, and stay within the selected root.
                    val slots = Semaphore(3)
                    val paths = Array(queries.size) { emptyList<String>() }
                    withTimeoutOrNull(9_000L) {
                        queries.forEachIndexed { index, query ->
                            launch {
                                try {
                                    paths[index] = slots.withPermit { driver.searchFolders(query) }
                                        .filter { it.within(owner.root) }
                                } catch (cancel: CancellationException) { throw cancel }
                                catch (auth: DriveAuthRequired) { throw auth }
                                catch (_: Exception) { /* Directory traversal below remains available. */ }
                            }
                        }
                    }
                    // Interleave names so the broadest term cannot fill the whole directory budget.
                    for (offset in 0 until (paths.maxOfOrNull { it.size } ?: 0)) {
                        for (entries in paths) entries.getOrNull(offset)?.let { hits.add(it) }
                        if (hits.size >= 48) break
                    }
                }
                hits.take(48).asReversed().forEach { offer(it, true) }
                while (queue.isNotEmpty() && visited++ < 96 && current.size < 12_000) {
                    currentCoroutineContext().ensureActive()
                    val path = queue.removeFirst()
                    val listed = try {
                        directory(owner, path, force || path in remembered, search.generation)
                    } catch (cancel: CancellationException) { throw cancel }
                    catch (auth: DriveAuthRequired) { throw auth }
                    catch (error: Exception) {
                        if (path == owner.root) throw error
                        failure = "部分目录不可用，请重试"
                        continue
                    }
                    val inWork = pinned.any { path.within(it) } || matcher.relevant(path)
                    val depth = path.removePrefix(owner.root).trim('/').count { it == '/' }
                    var changed = false
                    for ((index, file) in listed.withIndex()) {
                        if (index % 128 == 0) currentCoroutineContext().ensureActive()
                        if (file.directory) {
                            val likely = inWork || matcher.relevant(file.path)
                            if (likely || hits.isEmpty() && depth < 2) offer(file.path, likely)
                        } else if (file.isSubtitle || file.isVideo && (inWork || matcher.relevant(file.path) || selected(file))) {
                            current[file.path] = file
                            changed = true
                        }
                    }
                    if (changed && (lastUpdate == 0L || monotonicTimeMillis() - lastUpdate >= 500L)) {
                        publish(complete = false)
                        lastUpdate = monotonicTimeMillis()
                    }
                }
                queue.isEmpty()
            }
            if (ended != true && failure == null) failure = "已显示部分目录，指定番剧文件夹可缩小搜索范围"
            publish(complete = true)
        } catch (cancel: CancellationException) {
            currentCoroutineContext().ensureActive()
            search.merge.withLock {
                search.additions.remove(id)
                project(search, id, "网盘读取已中断，请重试", task)
            }
        } catch (error: Exception) {
            search.merge.withLock {
                search.additions.remove(id)
                project(search, id, error.driveMessage(), task)
            }
        }
    }

    /** Coalesce directory reads across different works sharing an authorized root. */
    private suspend fun directory(owner: CloudAccount, path: String, force: Boolean, generation: Long): List<CloudFile> {
        val key = "cloud-dir-v1:" + animeHash(owner.identity() + "\u0000" + path)
        if (!force) {
            val document = cache.read(key)
            if (document != null && cache.isFresh(document, ContentCacheKind.DETAILS))
                decodeFiles(document.text, owner)?.let { return it }
        }
        val ticket = "$key:$generation"
        val request = synchronized(registry) {
            requests.getOrPut(ticket) {
                scope.async(Dispatchers.Default, start = CoroutineStart.LAZY) {
                    try {
                        permits.withPermit {
                            check(account(owner.id) == owner) { "网盘配置已变化" }
                            val result = withTimeoutOrNull(15_000L) { accounts.provider(owner.id).list(path) }
                                ?: error("网盘目录读取超时")
                            val rows = result.files.filter { it.accountId == owner.id && it.path.within(owner.root) &&
                                it.path.substringBeforeLast('/').ifEmpty { "/" } == path }
                            remember(key, rows, generation)
                            rows
                        }
                    } finally { synchronized(registry) { requests.remove(ticket) } }
                }
            }
        }
        request.start()
        return request.await()
    }

    private suspend fun cachedFiles(key: String, owner: CloudAccount) =
        cache.read(key)?.let { decodeFiles(it.text, owner) }.orEmpty()

    private fun decodeFiles(text: String, owner: CloudAccount): List<CloudFile>? = runCatching {
        val array = JSONArray(text)
        List(array.length()) { i ->
            val item = array.getJSONObject(i)
            val path = item.getString("path")
            require(path.within(owner.root))
            CloudFile(owner.id, path, item.optBoolean("directory"), item.optLong("size", -1L).takeIf { it >= 0 },
                item.optString("version"), item.optString("mime", null))
        }
    }.getOrNull()

    private suspend fun remember(key: String, files: List<CloudFile>, generation: Long) {
        val data = JSONArray(files.map { item ->
            JSONObject().put("path", item.path).put("directory", item.directory).put("size", item.size)
                .put("version", item.version).put("mime", item.mime)
        })
        cache.write(key, data.toString(), generation)
    }

    private fun CloudAccount.identity() = animeHash(listOf(id, kind.name, endpoint, ownerId.ifBlank { username }, root).joinToString("\u0000"))
    private fun CloudAccount.locatorKey(digest: String) = "where.$id.$digest"
    private fun CloudAccount.folderKey(detail: AnimeDetail) = animeHash(identity() + "\u0000" + detail.subject.id)

    private fun String.within(root: String): Boolean = startsWith('/') && (this == root || startsWith(root.trimEnd('/') + "/")) &&
        split('/').none { it == ".." || it == "." } && '\u0000' !in this
}
