package dev.mangaflow.anime.sources.lanerc

import dev.mangaflow.anime.sources.BUNDLED_ANIME_SOURCE_IDS
import dev.mangaflow.anime.sources.BUNDLED_API_ANIME_IDS
import dev.mangaflow.anime.sources.RETIRED_ANIME_SOURCE_IDS
import dev.mangaflow.anime.sources.RETIRED_YZX_SCRIPT
import dev.mangaflow.anime.sources.STORED_BUNDLED_ANIME_SOURCE_IDS
import dev.mangaflow.anime.sources.bundledAnimeSourceVersion
import dev.mangaflow.anime.sources.animeHash
import dev.mangaflow.anime.sources.isRetiredAnimeSource
import dev.mangaflow.data.plugins.fetchPluginText
import dev.mangaflow.json.JSONArray
import dev.mangaflow.json.JSONObject
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.randomUuid
import dev.mangaflow.platform.storage.StorageAtomicFile
import dev.mangaflow.platform.storage.StorageFile
import dev.mangaflow.platform.storage.applicationContext
import dev.mangaflow.platform.storage.filesDir
import dev.mangaflow.platform.storage.preferences
import dev.mangaflow.platform.storage.readSecret
import dev.mangaflow.platform.storage.writeSecret
import dev.mangaflow.platform.storage.deleteSecret
import dev.mangaflow.storage.ReadingBackupGuard
import dev.mangaflow.storage.ReadingBackupPart
import kotlinx.atomicfu.atomic
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** One durable, application-owned package index. Browsing this directory never executes scripts. */
class LanercSourceStore private constructor(context: PlatformContext) {
    private val application = context.applicationContext
    private val preparationPreferences = preferences(application, "anime-source-preparation")
    private val file = StorageAtomicFile(StorageFile(application.filesDir, "anime-sources/packages.json"))
    private val writer = Mutex()
    private val storageRevision = atomic(0L)
    private val restoreGeneration = atomic(0L)
    internal val restoreEpoch: Long get() = restoreGeneration.value
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val packages = MutableStateFlow<Map<String, LanercInstalledPackage>>(emptyMap())
    private var builtIns: Map<String, BuiltInChoice> = emptyMap()
    private val packageErrors = mutableMapOf<String, PackageError>()
    private val mutableState = MutableStateFlow(project(emptyMap()))
    val state = mutableState.asStateFlow()
    private var loadFailure: Boolean = false
    internal val runtime = LanercScriptRuntime(application, this)
    val ready: Deferred<Unit> = scope.async {
        writer.withLock {
            try {
                if (file.baseFile.exists() || StorageFile(file.baseFile.path + ".bak").exists()) {
                    val text = file.openRead().use { stream ->
                        val output = mutableListOf<ByteArray>()
                        var total = 0
                        val buffer = ByteArray(16_384)
                        while (true) {
                            val count = stream.read(buffer)
                            if (count < 0) break
                            total += count
                            require(total <= MAX_STORE_BYTES)
                            output += buffer.copyOf(count)
                        }
                        ByteArray(total).also { bytes ->
                            var offset = 0
                            output.forEach { chunk -> chunk.copyInto(bytes, offset); offset += chunk.size }
                        }.decodeToString()
                    }
                    val root = JSONObject(text)
                    require(root.getInt("version") in 1..3)
                    val choices = root.optJSONArray("builtIns") ?: JSONArray()
                    require(choices.length() <= STORED_BUNDLED_ANIME_SOURCE_IDS.size)
                    val nativeChoices = (0 until choices.length()).associate { index ->
                        val item = choices.getJSONObject(index)
                        val id = item.getString("id")
                        require(id in STORED_BUNDLED_ANIME_SOURCE_IDS)
                        val revision = item.getString("revision")
                        require(revision.matches(Regex("[A-Za-z0-9-]{1,100}")))
                        id to BuiltInChoice(item.getBoolean("enabled"), item.getBoolean("removed"), revision)
                    }
                    require(nativeChoices.size == choices.length())
                    builtIns = nativeChoices
                    val array = root.getJSONArray("packages")
                    require(array.length() <= STORED_SOURCE_COUNT)
                    val restored = (0 until array.length()).map { decode(array.getJSONObject(it)) }
                    require(restored.map { it.id }.distinct().size == restored.size)
                    val migrated = restored.map { installed ->
                        if (installed.optionsKey.isEmpty() && installed.optionsJson != "{}") {
                            val key = randomUuid()
                            writeSecret(application, optionsSecret(installed.id, key), installed.optionsJson)
                            installed.copy(optionsKey = key)
                        } else installed
                    }.associateBy { it.id }
                    // A later application release may add another built-in while storage is
                    // already v3. Freeze the legacy-owner preference before any removal can run.
                    val missingLegacyChoices = BUNDLED_ANIME_SOURCE_IDS.any { id ->
                        id !in builtIns && hasLegacyChoice(id, migrated)
                    }
                    if (root.getInt("version") < 3 || missingLegacyChoices ||
                        restored.any { it.optionsKey.isEmpty() && it.optionsJson != "{}" }) commit(migrated)
                    else { packages.value = migrated; mutableState.value = project(migrated) }
                }
            } catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) {
                loadFailure = true
                mutableState.value = project(emptyMap(), "来源包未能读取，原文件已保留；请检查存储空间后重启。")
            }
        }
    }

    private val automatic = AutomaticAnimeSources(application, this, scope)
    val preparation = automatic.state
    suspend fun retryAutomaticSources() {
        val epoch = restoreEpoch
        ready.await()
        automatic.retry(epoch)
    }
    suspend fun retryAutomaticSource(id: String) {
        val epoch = restoreEpoch
        actionGate(id).withLock {
            ready.await()
            automatic.retry(epoch, setOf(id))
        }
    }
    suspend fun restoreAutomaticSource(id: String) {
        val epoch = restoreEpoch
        actionGate(id).withLock {
            ready.await()
            automatic.restore(id, epoch)
        }
    }

    private val operationGuard = SynchronizedObject()
    private val packageOperations = mutableMapOf<String, Mutex>()
    private val sourceActions = mutableMapOf<String, Mutex>()
    // User removal/restoration spans both the persistent preference and package mutation.
    // Background install jobs never acquire this gate, so removal may cancel/join them safely.
    private fun actionGate(id: String): Mutex = synchronized(operationGuard) {
        requireActiveSource(id)
        sourceActions.getOrPut(id) { Mutex() }
    }
    private fun packageGate(id: String): Mutex = synchronized(operationGuard) {
        requireActiveSource(id)
        packageOperations.getOrPut(id) { Mutex() }
    }
    init {
        val epoch = restoreEpoch
        scope.launch { ready.await(); automatic.start(epoch) }
    }

    internal suspend fun installAutomatically(id: String, epoch: Long) = packageGate(id).withLock {
        require(id in AUTOMATIC_ANIME_SOURCE_IDS)
        download(id, update = false, epoch = epoch, initialEnabled = id !in AUTOMATIC_ANIME_INACTIVE_IDS)
    }

    private fun checkRestoreEpoch(epoch: Long) {
        if (restoreEpoch != epoch) throw LanercPackagePreparationException(LanercPackageStage.STORAGE,
            "番剧源已从备份恢复，请重新选择来源。")
    }

    /** Removal choices also determine native defaults in older source backups. Serialize
     * just the preference commit here; cancellation of an installer must not hold the writer. */
    internal suspend fun setAutomaticRemoval(id: String, removed: Boolean, epoch: Long) {
        require(id in AUTOMATIC_ANIME_SOURCE_IDS)
        ready.await()
        withContext(Dispatchers.IO) { writer.withLock {
            checkRestoreEpoch(epoch)
            check(!loadFailure) { "来源存储未能读取，不能更改来源准备偏好。" }
            val key = "removed:$id"
            val editor = preparationPreferences.edit()
            if (removed) editor.putBoolean(key, true) else editor.remove(key)
            // Preferences publish memory before flushing. A failed flush must still
            // invalidate a prior preview, and a retry must attempt to flush again.
            if (preparationPreferences.getBoolean(key) != removed) storageRevision.incrementAndGet()
            check(editor.commit()) { "无法保存来源准备偏好。" }
        } }
    }

    suspend fun homeSections(id: String): List<LanercBrowseSection> = readHomeSections(id)
    suspend fun categories(id: String): List<LanercCategory> = readCategories(id)
    suspend fun searchFiltered(id: String, category: String, filtersJson: String = "{}", page: Int = 1): List<dev.mangaflow.anime.AnimeSourceTitle> =
        readFiltered(id, category, filtersJson, page)
    suspend fun related(id: String, titleId: String): List<dev.mangaflow.anime.AnimeSourceTitle> = readRelated(id, titleId)
    suspend fun danmaku(id: String, payloadJson: String, expectedRevision: String? = null): String {
        require(payloadJson.length <= 65_536)
        JSONObject(payloadJson)
        return runtime.call(id, "danmu", JSONArray(listOf(payloadJson)), expectedRevision).value?.toString() ?: "[]"
    }

    /**
     * Native adapters need no downloads. The packaged automatic manifest is user-authorized;
     * it never executes unverified directory bytes or silently updates an installed revision.
     * A known URL is not an integrity guarantee: pin downloaded bytes before validation executes JS.
     */
    suspend fun install(id: String) = install(id, restoreEpoch)

    private suspend fun install(id: String, epoch: Long) = packageGate(id).withLock {
        if (id in BUNDLED_ANIME_SOURCE_IDS) editBuiltIn(id, enabled = true, removed = false, epoch = epoch)
        else download(id, update = false, epoch = epoch)
    }
    suspend fun update(id: String) {
        val epoch = restoreEpoch
        packageGate(id).withLock {
            check(id !in BUNDLED_ANIME_SOURCE_IDS) { "此来源已内置，随应用版本更新，无需下载脚本。" }
            download(id, update = true, epoch = epoch)
        }
    }

    suspend fun installAllVideo(): Map<String, String> {
        val failures = linkedMapOf<String, String>()
        val epoch = restoreEpoch
        for (descriptor in LANERC_SOURCE_DIRECTORY.filter { it.kind == LanercSourceKind.VIDEO }) {
            checkRestoreEpoch(epoch)
            if (state.value.any { it.id == descriptor.id && it.installed }) continue
            try { install(descriptor.id, epoch) }
            catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { failures[descriptor.id] = "该来源未能安装，可单独重试。" }
        }
        return failures
    }

    private suspend fun download(id: String, update: Boolean, epoch: Long, initialEnabled: Boolean = true) {
        ready.await()
        val descriptor = descriptor(id)
        require(installable(descriptor)) { unsupported(descriptor) ?: "此类来源暂不支持。" }
        val expected = writer.withLock {
            checkRestoreEpoch(epoch)
            if (loadFailure) throw LanercPackagePreparationException(LanercPackageStage.STORAGE,
                "来源存储未能读取，原文件仍保留。请重启应用或恢复来源备份后重试。")
            packages.value[id]
        }
        if (!update && expected != null) return
        if (update) check(expected != null) { "请先安装该来源。" }
        var stage = LanercPackageStage.DOWNLOAD
        try {
            // The existing installer transport keeps its DNS/public-IP, route and redirect guards.
            val code = fetchPluginText(application, descriptor.scriptUrl)
            checkRestoreEpoch(epoch)
            stage = LanercPackageStage.INTEGRITY
            require(code.encodeToByteArray().size in 1..MAX_CODE_BYTES) { "脚本文件过大或为空。" }
            val digest = animeHash(code)
            check(digest == descriptor.observedDigest) { "来源脚本与内置校验记录不一致。" }
            val version = Regex("(?im)(?:version|版本)\\s*[:=]\\s*['\"]?([A-Za-z0-9._-]{1,48})")
                .find(code)?.groupValues?.get(1) ?: digest.take(12)
            val next = LanercInstalledPackage(id, code, digest, version, expected?.enabled ?: initialEnabled,
                randomUuid(), expected?.optionsJson ?: "{}", expected?.code, expected?.digest, expected?.version,
                optionsKey = expected?.optionsKey.orEmpty())
            stage = LanercPackageStage.ENGINE
            LanercEnginePreparation.awaitReady(application)
            checkRestoreEpoch(epoch)
            stage = LanercPackageStage.COMPATIBILITY
            runtime.validate(next, descriptor)
            stage = LanercPackageStage.STORAGE
            withContext(Dispatchers.IO) {
                writer.withLock {
                    // A missing package can be missing both before and after a replacement.
                    // Comparing only the two null package revisions would resurrect an old install.
                    checkRestoreEpoch(epoch)
                    if (packages.value[id]?.revision != expected?.revision)
                        throw LanercPackagePreparationException(LanercPackageStage.STORAGE,
                            "来源已被其他操作更改，请重新检查此来源。")
                    if (expected?.digest == digest) {
                        packageErrors.remove(id)
                        mutableState.value = project(packages.value)
                        return@withLock
                    }
                    commit(packages.value + (id to next))
                }
            }
        } catch (cancel: CancellationException) { throw cancel }
        catch (failure: Exception) {
            val message = when (stage) {
                LanercPackageStage.DOWNLOAD -> "${descriptor.name} 脚本下载失败，请检查来源包下载线路。"
                LanercPackageStage.INTEGRITY -> "${descriptor.name} 脚本内容和应用内的校验记录不符，需更新来源记录。"
                LanercPackageStage.ENGINE -> (failure as? LanercCapabilityException)?.message
                    ?: "脚本组件未能准备，请检查组件管理。"
                LanercPackageStage.COMPATIBILITY -> (failure as? LanercCapabilityException)?.message
                    ?: "${descriptor.name} 兼容验证未完成，请检查脚本组件或更新应用。"
                LanercPackageStage.STORAGE -> "${descriptor.name} 保存失败，请检查存储空间。"
            }
            val problem = failure as? LanercPackagePreparationException ?: LanercPackagePreparationException(stage, message)
            writer.withLock {
                // A backup restore or setting change may have already replaced this exact package.
                checkRestoreEpoch(epoch)
                if (packages.value[id]?.revision == expected?.revision) {
                    packageErrors[id] = PackageError(expected?.revision, problem.message.orEmpty())
                    mutableState.value = project(packages.value)
                }
            }
            throw problem
        }
    }

    suspend fun setEnabled(id: String, enabled: Boolean) {
        if (id in BUNDLED_ANIME_SOURCE_IDS) editBuiltIn(id, enabled, removed = false)
        else edit(id) { it.copy(enabled = enabled, revision = randomUuid()) }
    }

    private suspend fun editBuiltIn(id: String, enabled: Boolean, removed: Boolean, epoch: Long = restoreEpoch) {
        ready.await()
        withContext(Dispatchers.IO) { writer.withLock {
            checkRestoreEpoch(epoch)
            check(!loadFailure) { "来源存储未能读取，不能覆盖原文件。" }
            commit(packages.value, builtIns + (id to BuiltInChoice(enabled, removed, randomUuid())))
        } }
    }
    suspend fun setOptions(id: String, optionsJson: String) {
        val epoch = restoreEpoch
        requireActiveSource(id)
        check(id !in BUNDLED_ANIME_SOURCE_IDS) { "此内建来源仅使用匿名接口，不需要私密参数。" }
        require(optionsJson.encodeToByteArray().size <= 65_536) { "来源参数过大。" }
        val options = JSONObject(optionsJson).toString()
        ready.await()
        withContext(Dispatchers.IO) { writer.withLock {
            checkRestoreEpoch(epoch)
            check(!loadFailure) { "来源存储未能读取，不能覆盖原文件。" }
            val current = packages.value[id] ?: error("请先安装该来源。")
            val key = randomUuid()
            writeSecret(application, optionsSecret(id, key), options)
            try { commit(packages.value + (id to current.copy(optionsJson = options, optionsKey = key, revision = randomUuid()))) }
            catch (failure: Exception) { if (packages.value[id]?.optionsKey != key) runCatching { deleteSecret(application, optionsSecret(id, key)) }; throw failure }
            if (current.optionsKey.isNotEmpty()) runCatching { deleteSecret(application, optionsSecret(id, current.optionsKey)) }
        } }
    }
    suspend fun rollback(id: String) = edit(id) { installed ->
        check(id !in BUNDLED_ANIME_SOURCE_IDS) { "此来源已内置，随应用版本更新。" }
        val code = installed.previousCode ?: error("该来源没有可回退的版本。")
        val digest = installed.previousDigest ?: error("旧版本记录不完整。")
        check(animeHash(code) == digest) { "旧版本完整性校验失败。" }
        installed.copy(code = code, digest = digest, version = installed.previousVersion ?: digest.take(12),
            revision = randomUuid(), previousCode = installed.code, previousDigest = installed.digest,
            previousVersion = installed.version)
    }
    suspend fun remove(id: String, expectedRevision: String? = null) {
        val epoch = restoreEpoch
        actionGate(id).withLock {
            ready.await()
            fun current() {
                checkRestoreEpoch(epoch)
                check(expectedRevision == null || state.value.singleOrNull { it.id == id }?.revision == expectedRevision) {
                    "来源已变化，请重新确认移除。"
                }
            }
            current()
            automatic.suppress(id, epoch)
            packageGate(id).withLock removePackage@ {
                if (id in BUNDLED_ANIME_SOURCE_IDS) {
                    // A durable tombstone prevents automatic registration from undoing the user's removal.
                    editBuiltIn(id, enabled = false, removed = true, epoch = epoch)
                    return@removePackage
                }
                withContext(Dispatchers.IO) { writer.withLock {
                    current()
                    check(!loadFailure) { "来源存储未能读取，不能覆盖原文件。" }
                    val old = packages.value[id]
                    commit(packages.value - id)
                    if (packageErrors.remove(id) != null) mutableState.value = project(packages.value)
                    if (old?.optionsKey?.isNotEmpty() == true) runCatching { deleteSecret(application, optionsSecret(id, old.optionsKey)) }
                } }
            }
        }
    }

    /** Private user backup of installed bytes; no Ext, cookies, credentials or session state. */
    suspend fun exportBackup(): JSONArray {
        ready.await()
        return withContext(Dispatchers.IO) { writer.withLock {
            check(!loadFailure) { "来源存储未能读取，不能导出不完整的来源备份。" }
            val installed = packages.value
            // Retain an archived built-in choice if it was actually stored. Never synthesize
            // an active default or a new tombstone for retirement.
            val choices = (BUNDLED_ANIME_SOURCE_IDS + builtIns.keys).map { id ->
                val choice = builtIns[id] ?: defaultBuiltInChoice(id, installed)
                JSONObject().put("id", id).put("builtIn", true).put("enabled", choice.enabled)
                    .put("removed", choice.removed)
            }
            JSONArray(installed.values.map { item -> encode(item).also { it.remove("optionsKey") } } + choices)
        } }
    }

    fun validateBackup(value: JSONArray) {
        validatedScripts(value)
    }

    private fun validatedScripts(value: JSONArray): List<LanercInstalledPackage> {
        require(value.length() <= STORED_SOURCE_COUNT && value.toString().encodeToByteArray().size <= MAX_STORE_BYTES) { "来源备份过大。" }
        val scripts = mutableListOf<LanercInstalledPackage>()
        val ids = mutableSetOf<String>()
        repeat(value.length()) { index ->
            val item = value.getJSONObject(index)
            require(!item.has("options") && !item.has("optionsKey") && !item.has("optionsJson")) { "来源备份不能包含私密参数。" }
            val id = item.get("id") as? String ?: error("来源标识不完整。")
            require(ids.add(id)) { "来源备份包含重复来源。" }
            if (item.optBoolean("builtIn", false)) {
                require(id in STORED_BUNDLED_ANIME_SOURCE_IDS && !item.has("code") && item.isNull("previousCode"))
                item.getBoolean("enabled")
                item.getBoolean("removed")
            } else {
                require(item.get("code") is String && (item.isNull("previousCode") || item.get("previousCode") is String))
                scripts += decode(item, loadPrivateOptions = false)
            }
        }
        return scripts
    }

    private fun sourceSummary(scripts: Int, choices: Set<String>): String {
        val native = when {
            choices.isEmpty() -> "保留本机内置选择"
            !choices.containsAll(BUNDLED_ANIME_SOURCE_IDS) -> "内置选择 ${choices.size} 项，其余沿用本机"
            else -> "内置选择 ${choices.size} 项"
        }
        return "脚本包 $scripts 个 · $native"
    }

    /** Count stored records, including disabled scripts and explicit native removals. */
    internal fun backupSummary(value: JSONArray): String {
        val choices = mutableSetOf<String>()
        var scripts = 0
        for (index in 0 until value.length()) {
            val item = value.getJSONObject(index)
            if (item.optBoolean("builtIn", false)) choices.add(item.getString("id")) else scripts++
        }
        return sourceSummary(scripts, choices)
    }

    internal suspend fun reviewRestore(): ReadingBackupGuard {
        ready.await()
        return writer.withLock {
            val revision = storageRevision.value
            val summary = if (loadFailure) null else
                sourceSummary(packages.value.size, BUNDLED_ANIME_SOURCE_IDS + builtIns.keys)
            // A preview retains neither script contents nor private parameter values.
            ReadingBackupGuard(ReadingBackupPart.ANIME_SOURCES, summary) { storageRevision.value == revision }
        }
    }

    /** Restore is the user's explicit grant for these known packages; no code is evaluated here. */
    internal suspend fun restoreBackup(value: JSONArray, guard: ReadingBackupGuard) {
        val snapshot = JSONArray(value.toString())
        val scripts = validatedScripts(snapshot)
        ready.await()
        withContext(Dispatchers.IO) {
            val entries = (0 until snapshot.length()).map { snapshot.getJSONObject(it) }
            val next = scripts.associate { it.id to it.copy(revision = randomUuid()) }
            val restoredChoices = entries.filter { it.optBoolean("builtIn", false) }.associate { item ->
                item.getString("id") to BuiltInChoice(item.getBoolean("enabled"), item.getBoolean("removed"), randomUuid())
            }
            writer.withLock {
                guard.verify(ReadingBackupPart.ANIME_SOURCES)
                withContext(NonCancellable) {
                    val old = packages.value
                    // Legacy backups lack native choices; do not erase this device's explicit choices.
                    commit(next, builtIns + restoredChoices, restoring = true)
                    old.values.filter { it.optionsKey.isNotEmpty() }.forEach { installed ->
                        runCatching { deleteSecret(application, optionsSecret(installed.id, installed.optionsKey)) }
                    }
                }
            }
        }
    }

    private fun optionsSecret(id: String, key: String): String = "anime-lanerc-options:" + animeHash(id + "\n" + key)

    internal fun snapshot(id: String): LanercInstalledPackage? = packages.value[id]?.takeIf {
        it.enabled && id !in BUNDLED_ANIME_SOURCE_IDS && !isRetiredAnimeSource(id)
    }
    internal fun isCurrent(value: LanercInstalledPackage): Boolean =
        snapshot(value.id)?.let { it.revision == value.revision && it.digest == value.digest } == true
    internal fun descriptor(id: String): LanercSourceDescriptor =
        LANERC_SOURCE_DIRECTORY.firstOrNull { it.id == id } ?: error("此来源不在已知目录中。")

    private suspend fun edit(id: String, transform: (LanercInstalledPackage) -> LanercInstalledPackage) {
        requireActiveSource(id)
        val epoch = restoreEpoch
        ready.await()
        withContext(Dispatchers.IO) { writer.withLock {
            checkRestoreEpoch(epoch)
            check(!loadFailure) { "来源存储未能读取，不能覆盖原文件。" }
            val current = packages.value[id] ?: error("请先安装该来源。")
            commit(packages.value + (id to transform(current)))
        } }
    }

    private suspend fun commit(next: Map<String, LanercInstalledPackage>, choices: Map<String, BuiltInChoice> = builtIns,
        restoring: Boolean = false) = withContext(NonCancellable) {
        // Persist the legacy-owner preference, so subsequently deleting that old source cannot
        // silently activate a different adapter or change playback identity.
        val effectiveChoices = BUNDLED_ANIME_SOURCE_IDS.filter { id ->
            id !in choices && hasLegacyChoice(id, next)
        }.associateWith { defaultBuiltInChoice(it, next).copy(revision = randomUuid()) } + choices
        val bytes = JSONObject().put("version", 3).put("packages", JSONArray(next.values.map(::encode)))
            .put("builtIns", JSONArray(effectiveChoices.map { (id, choice) -> JSONObject().put("id", id)
                .put("enabled", choice.enabled).put("removed", choice.removed).put("revision", choice.revision) }))
            .toString().encodeToByteArray()
        require(bytes.size <= MAX_STORE_BYTES) { "来源包总容量超出安全存储范围。" }
        check(file.baseFile.parentFile?.let { it.isDirectory || it.mkdirs() } == true) { "无法创建来源目录。" }
        val output = file.startWrite()
        try { output.write(bytes); file.finishWrite(output) }
        catch (failure: Exception) { file.failWrite(output); throw failure }
        val previous = packages.value
        storageRevision.incrementAndGet()
        if (restoring) {
            restoreGeneration.incrementAndGet()
            loadFailure = false
            packageErrors.clear()
        }
        packages.value = next
        builtIns = effectiveChoices
        packageErrors.entries.removeAll { (id, error) -> error.revision != next[id]?.revision }
        mutableState.value = project(next)
        previous.values.filter { next[it.id]?.revision != it.revision }.forEach { runtime.invalidate(it.id) }
    }

    private fun encode(value: LanercInstalledPackage): JSONObject = JSONObject()
        .put("id", value.id).put("code", value.code).put("digest", value.digest).put("version", value.version)
        .put("enabled", value.enabled).put("revision", value.revision).put("optionsKey", value.optionsKey)
        .put("previousCode", value.previousCode ?: JSONObject.NULL)
        .put("previousDigest", value.previousDigest ?: JSONObject.NULL)
        .put("previousVersion", value.previousVersion ?: JSONObject.NULL)

    private fun decode(value: JSONObject, loadPrivateOptions: Boolean = true): LanercInstalledPackage {
        val id = value.getString("id")
        // This is storage/backup validation, not installation. Preserve the old exact script's
        // bytes and metadata under the same validation without returning an active descriptor.
        require(id !in STORED_BUNDLED_ANIME_SOURCE_IDS &&
            (id == RETIRED_YZX_SCRIPT || installable(descriptor(id))))
        val code = value.getString("code")
        val digest = value.getString("digest")
        require(code.encodeToByteArray().size in 1..MAX_CODE_BYTES && animeHash(code) == digest)
        val optionsKey = if (loadPrivateOptions) value.optString("optionsKey") else ""
        require(optionsKey.isEmpty() || optionsKey.matches(Regex("[A-Za-z0-9-]{1,80}")))
        val options = if (!loadPrivateOptions) "{}" else if (optionsKey.isNotEmpty())
            readSecret(application, optionsSecret(id, optionsKey)) ?: error("来源私密参数暂时无法读取。")
            else value.optString("options", "{}")
        require(options.encodeToByteArray().size <= 65_536)
        JSONObject(options)
        require(value.getString("version").matches(Regex("[A-Za-z0-9._-]{1,100}")) &&
            value.getString("revision").matches(Regex("[A-Za-z0-9-]{1,100}")))
        val previous = if (value.isNull("previousCode")) null else value.getString("previousCode")
        val previousDigest = if (value.isNull("previousDigest")) null else value.getString("previousDigest")
        require(previous == null || previous.encodeToByteArray().size in 1..MAX_CODE_BYTES && animeHash(previous) == previousDigest)
        require(previous != null || previousDigest == null && value.isNull("previousVersion"))
        if (previous != null) require(value.getString("previousVersion").matches(Regex("[A-Za-z0-9._-]{1,100}")))
        return LanercInstalledPackage(id, code, digest, value.getString("version"), value.getBoolean("enabled"),
            value.getString("revision"), options, previous, previousDigest,
            if (value.isNull("previousVersion")) null else value.getString("previousVersion"), optionsKey)
    }

    private fun project(packages: Map<String, LanercInstalledPackage>, loadError: String? = null) = LANERC_SOURCE_DIRECTORY.map { item ->
            val installed = packages[item.id]
            if (item.id in BUNDLED_ANIME_SOURCE_IDS) {
                val choice = builtIns[item.id] ?: defaultBuiltInChoice(item.id, packages)
                val version = bundledAnimeSourceVersion(item.id)
                return@map LanercSourceListing(item.id, item.name, item.kind, item.scriptUrl,
                    installed = !choice.removed, enabled = loadError == null && !choice.removed && choice.enabled,
                    version = version,
                    error = loadError, aliases = item.aliases, capabilities = item.functions,
                    revision = version + "-" + choice.revision)
            }
            LanercSourceListing(item.id, item.name, item.kind, item.scriptUrl,
                installed != null, installed?.enabled == true, installed?.version.orEmpty(), installed?.digest.orEmpty(),
                installed?.previousVersion, loadError ?: packageErrors[item.id]?.message ?: unsupported(item), item.aliases, item.functions,
                "{}", installable(item), installed?.revision, installed?.optionsJson?.let { it != "{}" } == true)
        }.map { listing ->
            listing.copy(
                automaticPreparation = listing.id in AUTOMATIC_ANIME_SOURCE_IDS,
                bundledAlternativeId = ANIME_BUNDLED_ALTERNATIVES[listing.id],
                preparationUnavailableReason = when (listing.id) {
                    "anime-lanerc-lmm85" -> "支持公开直链和网页声明的媒体；需要网页验证或运行播放器脚本的线路仍待适配。"
                    else -> null
                },
            )
        }

    private fun hasLegacyChoice(id: String, packages: Map<String, LanercInstalledPackage>): Boolean {
        val legacy = id.replace("anime-native-", "anime-lanerc-")
        return packages[legacy] != null || preparationPreferences.getBoolean("removed:$legacy")
    }

    private fun defaultBuiltInChoice(id: String, packages: Map<String, LanercInstalledPackage>): BuiltInChoice {
        val legacy = id.replace("anime-native-", "anime-lanerc-")
        val removed = preparationPreferences.getBoolean("removed:$legacy")
        val installed = packages[legacy]
        // New API adapters may coexist with an enabled legacy script. Saved titles keep their
        // old source IDs; explicit legacy disable/removal is carried forward, never undone.
        val enabled = !removed && if (id in BUNDLED_API_ANIME_IDS) installed?.enabled != false else installed == null
        return BuiltInChoice(enabled, removed, "bundled")
    }

    private data class BuiltInChoice(val enabled: Boolean, val removed: Boolean, val revision: String)
    private data class PackageError(val revision: String?, val message: String)

    companion object {
        private const val MAX_CODE_BYTES = 5 * 1024 * 1024
        private const val MAX_STORE_BYTES = 64 * 1024 * 1024
        private val STORED_SOURCE_COUNT = LANERC_SOURCE_DIRECTORY.size + RETIRED_ANIME_SOURCE_IDS.size
        private fun requireActiveSource(id: String) {
            check(!isRetiredAnimeSource(id)) { "原动漫来源已下架，不能重新启用。" }
        }
        private fun installable(descriptor: LanercSourceDescriptor) = descriptor.kind in
            setOf(LanercSourceKind.VIDEO, LanercSourceKind.BROWSE, LanercSourceKind.DANMAKU)
        private fun unsupported(descriptor: LanercSourceDescriptor): String? =
            lanercAccessNote(descriptor.id) ?: if (!installable(descriptor)) "正在核对来源的接入方式。" else null


        private val lock = SynchronizedObject()
        private val instances = mutableMapOf<String, LanercSourceStore>()
        fun get(context: PlatformContext): LanercSourceStore = synchronized(lock) {
            instances.getOrPut(context.applicationContext.filesDir.path) { LanercSourceStore(context) }
        }
    }
}

internal enum class LanercPackageStage { DOWNLOAD, INTEGRITY, ENGINE, COMPATIBILITY, STORAGE }

internal class LanercPackagePreparationException(val stage: LanercPackageStage, message: String) : IllegalStateException(message)
