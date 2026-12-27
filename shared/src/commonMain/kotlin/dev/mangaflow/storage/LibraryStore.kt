package dev.mangaflow.storage

import dev.mangaflow.APP_DISPLAY_NAME
import dev.mangaflow.platform.PlatformContext as Context
import dev.mangaflow.platform.storage.*
import kotlinx.atomicfu.locks.synchronized
import dev.mangaflow.platform.wallTimeMillis
import dev.mangaflow.data.Chapter
import dev.mangaflow.data.ChapterVariant
import dev.mangaflow.data.Manga
import dev.mangaflow.data.MangaTag
import dev.mangaflow.data.Page
import dev.mangaflow.data.SourceKeys
import dev.mangaflow.data.plugins.SourcePluginStore
import dev.mangaflow.anime.AnimeLibraryStore
import dev.mangaflow.anime.sources.lanerc.LanercSourceStore
import dev.mangaflow.novel.NovelLibraryBackupCounts
import dev.mangaflow.novel.NovelLibraryStore
import dev.mangaflow.sync.LanLibrarySnapshot
import dev.mangaflow.sync.LanReadingBook
import dev.mangaflow.sync.LanReadingItem
import dev.mangaflow.sync.LanReadingKind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import dev.mangaflow.json.JSONArray
import dev.mangaflow.json.JSONObject
import kotlin.time.Instant
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.plus
import kotlinx.datetime.DateTimeUnit

data class ReadingProgress(
    val manga: Manga,
    val chapterId: String,
    val chapterTitle: String,
    val pageIndex: Int,
    val pageCount: Int,
    val scrollOffset: Int = 0,
    val updatedAt: Long = wallTimeMillis(),
    val panelIndex: Int = -1,
    val panelLayout: String = "",
)

data class ChapterProgress(
    val pageIndex: Int,
    val pageCount: Int,
    val scrollOffset: Int = 0,
    val chapterTitle: String = "",
    val updatedAt: Long = 0L,
    val panelIndex: Int = -1,
    val panelLayout: String = "",
    val legacyLongImageFraction: Float? = null,
    // Width of the local rendered strip when scrollOffset was sampled (0 for legacy/imported records).
    val scrollViewportWidth: Int = 0,
)

/** Both entries can move independently during sync or a selective restore. */
internal data class ReaderCheckpoint(
    val mangaId: String, val chapterId: String, val chapter: ChapterProgress?, val recent: ReadingProgress?,
    val restoreEpoch: Long,
) {
    // A LAN review can legitimately choose different chapter and continue positions.
    // Preserve local scaling data only when it describes the exact same location.
    fun location(preferRecent: Boolean): ChapterProgress? {
        if (!preferRecent || recent == null || recent.chapterId != chapterId) return chapter
        return if (chapterMatchesRecent()) chapter else recent.chapterProgress()
    }

    fun chapterMatchesRecent(): Boolean =
        recent != null && recent.chapterId == chapterId && chapter != null &&
            chapter.pageIndex == recent.pageIndex && chapter.scrollOffset == recent.scrollOffset &&
            chapter.panelIndex == recent.panelIndex && chapter.panelLayout == recent.panelLayout
}

internal data class ReaderCommit(val saved: Boolean, val checkpoint: ReaderCheckpoint)

enum class ShelfState { NORMAL, FOLLOWING, HOARDING, PAUSED }

data class ReaderBookmark(
    val pageIndex: Int,
    val note: String = "",
    val updatedAt: Long = wallTimeMillis(),
)

enum class ReadingBackupPart(val title: String) {
    MANGA("漫画书架与偏好"), ANIME("追番记录与设置"), NOVEL("轻小说记录"),
    MANGA_SOURCES("漫画源"), ANIME_SOURCES("番剧源");

    // These stores are shared by all manga profiles. The on-disk backup has no profile filter.
    internal val includesAllProfiles: Boolean get() = this == MANGA || this == MANGA_SOURCES
}

/** Only app-authored messages may reach the operation receipt. Never include a path, URL or raw exception. */
internal class ReadingBackupFailure(val reason: String, cause: Exception? = null) : IllegalStateException(reason, cause)

data class LibraryBackupInfo(
    val createdAt: Long,
    val favorites: Int,
    val history: Int,
    val bookmarks: Int,
    /** Null means this older backup leaves the current anime library intact. */
    val animeEntries: Int? = null,
    val animeSources: Int? = null,
    /** Null means this older backup leaves the current novel library intact. */
    val novelSaved: Int? = null,
    val novelHistory: Int? = null,
    val novelBookmarks: Int? = null,
    val mangaSources: Int? = null,
    val unavailable: Set<ReadingBackupPart> = emptySet(),
    val animeSummary: String? = null,
    val animeSourceSummary: String? = null,
    val included: Set<ReadingBackupPart>? = null,
) {
    val available: Set<ReadingBackupPart> get() = buildSet {
        if (included?.contains(ReadingBackupPart.MANGA) != false && ReadingBackupPart.MANGA !in unavailable)
            add(ReadingBackupPart.MANGA)
        if (animeEntries != null) add(ReadingBackupPart.ANIME)
        if (novelSaved != null) add(ReadingBackupPart.NOVEL)
        if (mangaSources != null) add(ReadingBackupPart.MANGA_SOURCES)
        if (animeSources != null) add(ReadingBackupPart.ANIME_SOURCES)
    }

    fun empty(part: ReadingBackupPart): Boolean = when (part) {
        ReadingBackupPart.MANGA -> favorites + history + bookmarks == 0
        ReadingBackupPart.ANIME -> animeEntries == 0
        ReadingBackupPart.NOVEL -> novelSaved == 0 && novelHistory == 0 && novelBookmarks == 0
        ReadingBackupPart.MANGA_SOURCES -> mangaSources == 0
        ReadingBackupPart.ANIME_SOURCES -> animeSources == 0
    }
}

/** Device-local reading state. Neither favorites nor reading history require a source account. */
class LibraryStore(context: Context) {
    private val application = context.applicationContext
    private val disk by lazy { application.getSharedPreferences("mangaflow_library", PRIVATE_STORAGE) }
    private val lock = StorageLock()
    private val backupLock = Mutex()
    private var restoreLegacyLongImages = false
    private val _favorites = MutableStateFlow<List<Manga>>(emptyList())
    private val _favoriteAddedTimes = MutableStateFlow<Map<String, Long>>(emptyMap())
    private val _resumeTargets = MutableStateFlow<Map<String, SavedResumeTarget>>(emptyMap())
    private val _history = MutableStateFlow<List<ReadingProgress>>(emptyList())
    private val _chapterHistoryRevision = MutableStateFlow(0L)
    // Only books with a visible or just-dismissed Undo action need invalidation.
    private val historyRemovals = mutableMapOf<String, HistoryRemoval>()
    private val _backupRestored = MutableStateFlow(0L)
    private val _lanReadingRevision = MutableStateFlow(0L)
    internal val lanReadingRevision: StateFlow<Long> = _lanReadingRevision.asStateFlow()
    val backupRestored: StateFlow<Long> = _backupRestored.asStateFlow()
    private val _shelfStates = MutableStateFlow<Map<String, ShelfState>>(emptyMap())
    private val _pageCollections = MutableStateFlow<List<PageCollection>>(emptyList())
    private val _readingActivity = MutableStateFlow<List<ReadingActivity>>(emptyList())
    private val _preferences = MutableStateFlow(ReaderPreferences())
    private val _mangaPreferences = MutableStateFlow<Map<String, ReaderPreferences>>(emptyMap())
    private val _ready = MutableStateFlow(false)
    private val _restoreError = MutableStateFlow<String?>(null)
    private var stateRestored = false
    private var restoreJob: Job? = null
    private val deferredMutations = mutableListOf<() -> Unit>()
    private val progressScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val pendingChapterPositions = mutableMapOf<String, ChapterProgress>()
    private val decodedChapterPositions = linkedMapOf<String, ChapterProgress>()
    private val chapterIndexes = linkedMapOf<String, MutableMap<String, ChapterProgress>>()
    private val pendingLongImagePositions = mutableMapOf<String, Float>()
    private val pendingLibraryValues = mutableMapOf<String, String?>()
    private val pendingProgressRemovals = mutableMapOf<String, Long>()
    private var removalSequence = 0L
    private var progressWrite: ProgressWrite? = null
    private var progressWriterRunning = false
    private var progressEpoch = 0L
    private var ignoreStoredProgress = false
    private var pendingReadingActivity: List<ReadingActivity>? = null
    private var writesIdle = CompletableDeferred(Unit)

    val favorites: StateFlow<List<Manga>> = _favorites.asStateFlow()
    val favoriteAddedTimes: StateFlow<Map<String, Long>> = _favoriteAddedTimes.asStateFlow()
    val resumeTargets: StateFlow<Map<String, SavedResumeTarget>> = _resumeTargets.asStateFlow()
    val history: StateFlow<List<ReadingProgress>> = _history.asStateFlow()
    val chapterHistoryRevision: StateFlow<Long> = _chapterHistoryRevision.asStateFlow()
    val shelfStates: StateFlow<Map<String, ShelfState>> = _shelfStates.asStateFlow()
    val pageCollections: StateFlow<List<PageCollection>> = _pageCollections.asStateFlow()
    val readingActivity: StateFlow<List<ReadingActivity>> = _readingActivity.asStateFlow()
    val preferences: StateFlow<ReaderPreferences> = _preferences.asStateFlow()
    val mangaPreferences: StateFlow<Map<String, ReaderPreferences>> = _mangaPreferences.asStateFlow()
    val ready: StateFlow<Boolean> = _ready.asStateFlow()
    val restoreError: StateFlow<String?> = _restoreError.asStateFlow()

    init { retryRestore() }

    /** Preference loading and JSON parsing never block the first frame. */
    fun retryRestore(): Unit = synchronized(lock) {
        if (stateRestored || restoreJob?.isActive == true) return@synchronized
        _restoreError.value = null
        restoreJob = progressScope.launch(start = CoroutineStart.LAZY) {
            try {
                val legacy = readLegacyLongImageMigration()
                val favorites = readArray("favorites", ::readManga).distinctBy(Manga::id)
                val history = readArray("history", ::readProgress).distinctBy { it.manga.id }
                val favoriteTimes = readFavoriteAddedTimes(favorites)
                val resumeTargets = readResumeTargets()
                val states = readShelfStates()
                val pictures = readArray(PAGE_COLLECTIONS_KEY, ::readPageCollection).distinctBy(PageCollection::key)
                val activity = readArray(READING_ACTIVITY_KEY, ::readReadingActivity).distinctBy { it.manga.id }
                val preferences = readPreferences()
                val perManga = readMangaPreferences()
                synchronized(lock) {
                    restoreLegacyLongImages = legacy
                    _favorites.value = favorites
                    _favoriteAddedTimes.value = favoriteTimes
                    _resumeTargets.value = resumeTargets
                    _history.value = history
                    _shelfStates.value = states
                    _pageCollections.value = pictures
                    _readingActivity.value = activity
                    _preferences.value = preferences
                    _mangaPreferences.value = perManga
                    stateRestored = true
                    // Replay early user intent against restored data, never against an empty shelf.
                    val pending = deferredMutations.toList()
                    deferredMutations.clear()
                    try { pending.forEach { it() } }
                    finally { _ready.value = true }
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) {
                _restoreError.value = failure.message ?: "本地记录暂时无法恢复，请重试"
            }
        }.also { it.start() }
    }

    suspend fun awaitReady() {
        val restored = combine(ready, restoreError) { loaded, error -> loaded to error }
            .first { (loaded, error) -> loaded || error != null }
        check(restored.first) { restored.second ?: "本地记录暂未恢复，请重试读取。" }
    }

    /** Await the actual library writers before flushing the platform preference write queue. */
    suspend fun flushPendingWrites(): Boolean = withContext(Dispatchers.IO) {
        synchronized(lock) { restoreJob }?.join()
        val restored = synchronized(lock) {
            if (stateRestored && progressWrite != null && !progressWriterRunning) startProgressWriter()
            stateRestored
        }
        if (!restored) return@withContext false
        // Reader preferences also use apply(). Fence those edits on IO after the journal drains.
        val libraryPersisted = withProgressIdle { progressWrite == null } &&
            runCatching { disk.edit().commit() }.getOrDefault(false)
        val preferencesPersisted = flushLocalPreferences()
        libraryPersisted && preferencesPersisted
    }

    /** Called under lock, in the same order as user actions arriving during restoration. */
    private fun deferUntilReady(action: () -> Unit): Boolean {
        if (stateRestored) return false
        deferredMutations += action
        return true
    }

    fun isFavorite(mangaId: String): Boolean = _favorites.value.any { it.id == mangaId }

    /** Unknown legacy addition times stay unknown instead of becoming the upgrade time. */
    fun favoriteAddedAt(mangaId: String): Long? = _favoriteAddedTimes.value[mangaId]

    /** Add one complete imported collection without rewriting the existing shelf per item. */
    fun mergeFavorites(mangas: List<Manga>): Int = synchronized(lock) {
        require(stateRestored) { "本机书架尚未完成恢复。" }
        val existing = _favorites.value
        val existingIds = existing.mapTo(mutableSetOf(), Manga::id)
        val additions = mangas.distinctBy(Manga::id).filter { it.id !in existingIds }
        if (additions.isEmpty()) return@synchronized 0
        // New imports retain their supplied order; existing entries keep their relative order.
        val next = additions + existing
        val importedAt = wallTimeMillis()
        val times = _favoriteAddedTimes.value + additions.associate { it.id to importedAt }
        _favoriteAddedTimes.value = times
        _favorites.value = next
        queueLibraryValue("favorites", JSONArray(next.map { it.toJson() }).toString())
        queueLibraryValue(FAVORITE_ADDED_TIMES_KEY, favoriteTimesJson(times))
        _lanReadingRevision.value++
        startProgressWriter()
        additions.size
    }

    fun toggleFavorite(manga: Manga) {
        toggleFavoriteAndGet(manga)
    }

    /** The new membership from this mutation; an early action is replayed after local restore. */
    internal fun toggleFavoriteAndGet(manga: Manga): Boolean? = synchronized(lock) {
        if (deferUntilReady { toggleFavorite(manga) }) return@synchronized null
        val removing = isFavorite(manga.id)
        val next = if (removing) _favorites.value.filterNot { it.id == manga.id }
        else listOf(manga) + _favorites.value
        _favorites.value = next
        val times = _favoriteAddedTimes.value.toMutableMap()
        if (removing) times.remove(manga.id) else times[manga.id] = wallTimeMillis()
        _favoriteAddedTimes.value = times
        queueLibraryValue("favorites", JSONArray(next.map { it.toJson() }).toString())
        queueLibraryValue(FAVORITE_ADDED_TIMES_KEY, favoriteTimesJson(times))
        _lanReadingRevision.value++
        startProgressWriter()
        if (removing) {
            removeShelfStateLocked(manga.id)
            clearResumeTarget(manga.id)
        }
        !removing
    }

    class FavoriteRemoval internal constructor(
        val manga: Manga, internal val addedAt: Long?, internal val backupRevision: Long,
        internal val target: SavedResumeTarget?,
    )

    internal fun prepareFavoriteRemoval(manga: Manga, addedAt: Long?): FavoriteRemoval? = synchronized(lock) {
        if (!_ready.value || _favorites.value.singleOrNull { it.id == manga.id } != manga ||
            _favoriteAddedTimes.value[manga.id] != addedAt) return@synchronized null
        FavoriteRemoval(manga, addedAt, _backupRestored.value, _resumeTargets.value[manga.id])
    }

    internal fun removeFavoriteIfCurrent(removal: FavoriteRemoval): Boolean = synchronized(lock) {
        val id = removal.manga.id
        if (!_ready.value || removal.backupRevision != _backupRestored.value ||
            removal.addedAt != _favoriteAddedTimes.value[id] || removal.target != _resumeTargets.value[id] ||
            _favorites.value.singleOrNull { it.id == id } != removal.manga) return@synchronized false
        removeFavoriteLocked(id)
        true
    }

    /** Idempotent removal: a stale item menu can never add the manga back. */
    fun removeFavorite(mangaId: String): Unit = synchronized(lock) {
        if (deferUntilReady { removeFavorite(mangaId) }) return@synchronized
        removeFavoriteLocked(mangaId)
    }

    private fun removeFavoriteLocked(mangaId: String) {
        val next = _favorites.value.filterNot { it.id == mangaId }
        if (next.size == _favorites.value.size) return
        _favorites.value = next
        val times = _favoriteAddedTimes.value - mangaId
        _favoriteAddedTimes.value = times
        queueLibraryValue("favorites", JSONArray(next.map { it.toJson() }).toString())
        queueLibraryValue(FAVORITE_ADDED_TIMES_KEY, favoriteTimesJson(times))
        _lanReadingRevision.value++
        startProgressWriter()
        removeShelfStateLocked(mangaId)
        clearResumeTarget(mangaId)
    }

    private fun readFavoriteAddedTimes(favorites: List<Manga>): Map<String, Long> = runCatching {
        val json = JSONObject(disk.getString(FAVORITE_ADDED_TIMES_KEY, "{}") ?: "{}")
        buildMap {
            for (manga in favorites) {
                json.optLong(manga.id).takeIf { it > 0L }?.let { put(manga.id, it) }
            }
        }
    }.getOrDefault(emptyMap())

    private fun favoriteTimesJson(times: Map<String, Long>): String = JSONObject().apply {
        times.forEach { (id, addedAt) -> put(id, addedAt) }
    }.toString()

    fun resumeTargetFor(mangaId: String, accountOwner: String? = null): SavedResumeTarget? =
        _resumeTargets.value[mangaId]?.takeIf { accountOwner == null || it.accountOwner == accountOwner }

    fun adoptResumeTarget(target: SavedResumeTarget): Unit = synchronized(lock) {
        if (deferUntilReady { adoptResumeTarget(target) }) return@synchronized
        require(target.mangaId.isNotBlank() && target.chapterId.isNotBlank() && target.accountOwner.isNotBlank())
        require(target.mangaId.length <= 1024 && target.chapterId.length <= 1024 && target.accountOwner.length <= 256)
        val bounded = target.copy(chapterTitle = target.chapterTitle.take(160))
        persistResumeTargets(_resumeTargets.value + (bounded.mangaId to bounded))
    }

    fun clearResumeTarget(mangaId: String): Unit = synchronized(lock) {
        if (deferUntilReady { clearResumeTarget(mangaId) }) return@synchronized
        if (mangaId in _resumeTargets.value) persistResumeTargets(_resumeTargets.value - mangaId)
    }

    /** Account transitions may clear one owner's choices without touching any reading history. */
    fun clearResumeTargets(accountOwner: String? = null): Unit = synchronized(lock) {
        if (deferUntilReady { clearResumeTargets(accountOwner) }) return@synchronized
        val next = if (accountOwner == null) emptyMap() else
            _resumeTargets.value.filterValues { it.accountOwner != accountOwner }
        if (next != _resumeTargets.value) persistResumeTargets(next)
    }

    private fun persistResumeTargets(targets: Map<String, SavedResumeTarget>) {
        val json = JSONObject()
        targets.forEach { (id, target) ->
            json.put(id, JSONObject().put("chapterId", target.chapterId)
                .put("chapterTitle", target.chapterTitle).put("accountOwner", target.accountOwner))
        }
        disk.edit().putString(RESUME_TARGETS_KEY, json.toString()).apply()
        _resumeTargets.value = targets
    }

    private fun readResumeTargets(): Map<String, SavedResumeTarget> = runCatching {
        val json = JSONObject(disk.getString(RESUME_TARGETS_KEY, "{}") ?: "{}")
        buildMap {
            val keys = json.keys()
            while (keys.hasNext()) {
                val id = keys.next()
                val value = json.optJSONObject(id) ?: continue
                val chapterId = value.optString("chapterId")
                val owner = value.optString("accountOwner")
                if (id.isNotBlank() && id.length <= 1024 && chapterId.isNotBlank() && chapterId.length <= 1024 &&
                    owner.isNotBlank() && owner.length <= 256) {
                    put(id, SavedResumeTarget(id, chapterId, value.optString("chapterTitle").take(160), owner))
                }
            }
        }
    }.getOrDefault(emptyMap())

    fun setShelfState(mangaId: String, state: ShelfState): Unit = synchronized(lock) {
        if (deferUntilReady { setShelfState(mangaId, state) }) return@synchronized
        if (_favorites.value.none { it.id == mangaId }) return@synchronized
        val next = LinkedHashMap(_shelfStates.value)
        if (state == ShelfState.NORMAL) next.remove(mangaId) else next[mangaId] = state
        if (next == _shelfStates.value) return@synchronized
        _shelfStates.value = next
        persistShelfStates(next)
    }

    private fun removeShelfStateLocked(mangaId: String) {
        if (mangaId !in _shelfStates.value) return
        val next = LinkedHashMap(_shelfStates.value)
        next.remove(mangaId)
        _shelfStates.value = next
        persistShelfStates(next)
    }

    private fun persistShelfStates(states: Map<String, ShelfState>) {
        val json = JSONObject()
        states.forEach { (id, state) -> json.put(id, state.name) }
        disk.edit().putString(SHELF_STATES_KEY, json.toString()).apply()
    }

    private fun readShelfStates(): Map<String, ShelfState> = runCatching {
        val json = JSONObject(disk.getString(SHELF_STATES_KEY, "{}") ?: "{}")
        buildMap {
            val keys = json.keys()
            while (keys.hasNext()) {
                val id = keys.next()
                ShelfState.entries.firstOrNull { it.name == json.optString(id) }?.let { put(id, it) }
            }
        }
    }.getOrDefault(emptyMap())

    internal suspend fun exportBackup(selected: Set<ReadingBackupPart>): String = withContext(Dispatchers.IO) {
        backupLock.withLock {
            require(selected.isNotEmpty())
            val encoded = encodeBackup(selected)
            currentCoroutineContext().ensureActive()
            // Verify the actual serialized file before offering it to the picker or replacing a remote copy.
            if (encoded.length > MAX_BACKUP_BYTES || encoded.encodeToByteArray().size > MAX_BACKUP_BYTES) {
                throw ReadingBackupFailure("所选内容超过 8 MiB，请分开备份阅读记录和来源脚本。")
            }
            try {
                decodeBackup(encoded, selected)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: ReadingBackupFailure) {
                throw ReadingBackupFailure(failure.reason + "已停止导出，可取消选择该项后重试。", failure)
            } catch (failure: Exception) {
                throw ReadingBackupFailure("备份内容未通过回读校验，已停止导出。可取消选择异常项目后重试。", failure)
            }
            encoded
        }
    }

    private suspend fun encodeBackup(selected: Set<ReadingBackupPart>): String {
        // Preserve v1 for complete backups. Older clients must reject partial files instead
        // of interpreting an intentionally omitted library as a request to clear it.
        val partial = selected.size != ReadingBackupPart.entries.size
        val root = JSONObject().put("format", BACKUP_FORMAT)
            .put("version", if (partial) PARTIAL_BACKUP_VERSION else BACKUP_VERSION)
            .put("createdAt", wallTimeMillis())
        if (partial) root.put("included", JSONArray(selected.map { it.name }))
        if (ReadingBackupPart.MANGA_SOURCES in selected)
            root.put("sourcePackages", SourcePluginStore.get(application).exportBackup())
        if (ReadingBackupPart.ANIME in selected)
            root.put("animeLibrary", AnimeLibraryStore.get(application).exportBackup())
        if (ReadingBackupPart.ANIME_SOURCES in selected)
            root.put("animeSourcePackages", LanercSourceStore.get(application).exportBackup())
        if (ReadingBackupPart.NOVEL in selected)
            root.put("novelLibrary", NovelLibraryStore.get(application).exportBackup())
        if (ReadingBackupPart.MANGA in selected) {
            awaitReady()
            val snapshot = withProgressIdle(forBackup = true) {
                disk.all.filterKeys { it != RESUME_TARGETS_KEY && it != LAN_READING_LEDGER_KEY }
                    .mapValues { (_, value) -> if (value is Set<*>) value.toSet() else value }
            }
            val entries = JSONArray()
            snapshot.entries.sortedBy { it.key }.forEach { (key, value) ->
                val entry = JSONObject().put("key", key)
                when (value) {
                    is String -> entry.put("type", "string").put("value", value)
                    is Boolean -> entry.put("type", "boolean").put("value", value)
                    is Int -> entry.put("type", "int").put("value", value)
                    is Long -> entry.put("type", "long").put("value", value)
                    is Float -> entry.put("type", "float").put("value", value.toDouble())
                    is Set<*> -> entry.put("type", "stringSet").put("value",
                        JSONArray(value.filterIsInstance<String>().sorted()))
                    else -> throw ReadingBackupFailure("漫画设置含无法导出的字段，已停止备份。")
                }
                entries.put(entry)
            }
            root.put("entries", entries)
        }
        return root.toString()
    }

    suspend fun inspectBackup(encoded: String): LibraryBackupInfo = withContext(Dispatchers.IO) {
        try {
            decodeBackup(encoded).info
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: ReadingBackupFailure) {
            throw failure
        } catch (failure: Exception) {
            throw ReadingBackupFailure("无法识别阅读备份，请检查文件版本和内容。", failure)
        }
    }

    internal suspend fun reviewRestore(
        encoded: String,
        selected: Set<ReadingBackupPart>,
    ): ReadingBackupReview = withContext(Dispatchers.IO) {
        backupLock.withLock {
            ReadingBackupReview(encoded, selected.map { part ->
                when (part) {
                    ReadingBackupPart.MANGA -> {
                        awaitReady()
                        withProgressIdle(forBackup = true) {
                            val before = disk.all.mapValues { (_, value) -> if (value is Set<*>) value.toSet() else value }
                            ReadingBackupGuard(part, null) { before == disk.all }
                        }
                    }
                    ReadingBackupPart.MANGA_SOURCES -> SourcePluginStore.get(application).reviewRestore(
                        includeRegistry = ReadingBackupPart.MANGA !in selected)
                    ReadingBackupPart.ANIME -> AnimeLibraryStore.get(application).reviewRestore()
                    ReadingBackupPart.ANIME_SOURCES -> LanercSourceStore.get(application).reviewRestore()
                    ReadingBackupPart.NOVEL -> NovelLibraryStore.get(application).reviewRestore()
                }
            })
        }
    }

    internal suspend fun restoreBackup(review: ReadingBackupReview, webDavRevision: Long? = null): String = withContext(Dispatchers.IO) {
        backupLock.withLock {
            val selected = review.selected
            val decoded = decodeBackup(review.payload, selected)
            if (ReadingBackupPart.MANGA in selected) {
                awaitReady()
                // Include progress that was still queued when the user pressed confirm.
                withProgressIdle(forBackup = true) { Unit }
            }
            if (decoded.novelLibrary != null) NovelLibraryStore.get(application).awaitRestoreReady()
            review.verifyAll()
            if (webDavRevision != null && WebDavBackupStore.get(application).connectionRevision.value != webDavRevision)
                throw ReadingBackupFailure("WebDAV 连接已变化，请关闭预览后重新读取。")
            currentCoroutineContext().ensureActive()
            // Validate all selected sections first. The stores commit independently, so a failure
            // receipt names the actual completed sections rather than claiming a global rollback.
            withContext(NonCancellable) {
                val complete = mutableListOf<String>()
                suspend fun applyPart(part: ReadingBackupPart, action: suspend (ReadingBackupGuard) -> Unit) {
                    if (part !in selected) return
                    try {
                        action(review[part])
                        complete += part.title
                    } catch (failure: Exception) {
                        val done = if (complete.isEmpty()) "" else "已恢复 " + complete.joinToString("、") + "。"
                        val detail = (failure as? ReadingBackupFailure)?.reason ?: "请检查本机存储后重试。"
                        throw ReadingBackupFailure("$done${part.title}恢复未完成。$detail", failure)
                    }
                }
                // Installing scripts can refresh source settings in the library preferences.
                applyPart(ReadingBackupPart.MANGA) { restoreManga(decoded.values, it) }
                applyPart(ReadingBackupPart.MANGA_SOURCES) {
                    SourcePluginStore.get(application).restoreBackup(requireNotNull(decoded.sourcePackages), it)
                }
                applyPart(ReadingBackupPart.ANIME) {
                    AnimeLibraryStore.get(application).restoreBackup(requireNotNull(decoded.animeLibrary), it)
                }
                applyPart(ReadingBackupPart.ANIME_SOURCES) {
                    LanercSourceStore.get(application).restoreBackup(requireNotNull(decoded.animeSourcePackages), it)
                }
                applyPart(ReadingBackupPart.NOVEL) {
                    NovelLibraryStore.get(application).restoreBackup(requireNotNull(decoded.novelLibrary).document, it)
                }
                "已恢复 " + complete.joinToString("、")
            }
        }
    }

    private suspend fun restoreManga(values: Map<String, Any>, guard: ReadingBackupGuard) {
        mangaRegistryWriter.withLock {
            withProgressIdle(forBackup = true) {
                UnifiedChapterStore.withLibraryRestore(guard) { replaceManga(values) }
            }
        }
    }

    private fun replaceManga(values: Map<String, Any>) {
        val previous = disk.all.toMap()
        val writeFailure = try {
            // A backup cannot restore an account-specific continuation choice.
            val restoredValues = ScriptBackupProfiles.preserveLocal(
                values - RESUME_TARGETS_KEY - LAN_READING_LEDGER_KEY, previous)
            val localLedger = previous[LAN_READING_LEDGER_KEY]
            if (writeBackupValues(if (localLedger == null) restoredValues else
                    restoredValues + (LAN_READING_LEDGER_KEY to localLedger))) null
            else IllegalStateException("无法写入备份，请检查存储空间。")
        } catch (failure: Exception) { failure }
        if (writeFailure != null) {
            // SharedPreferences can update memory even when its disk commit fails.
            // Put back the original snapshot and report the source store separately.
            val restored = runCatching { writeBackupValues(previous) }.getOrDefault(false)
            val libraryState = if (restored) "书架与阅读设置未替换，原数据已保留。"
                else "书架与阅读设置未能完整写入，状态可能部分更新，请检查存储空间后重试。"
            throw ReadingBackupFailure(libraryState, writeFailure)
        }

        progressEpoch++
        pendingReadingActivity = null
        progressWrite = null
        pendingChapterPositions.clear()
        pendingLongImagePositions.clear()
        pendingLibraryValues.clear()
        pendingProgressRemovals.clear()
        ignoreStoredProgress = false
        restoreLegacyLongImages = readLegacyLongImageMigration()
        _favorites.value = readArray("favorites") { readManga(it) }.distinctBy(Manga::id)
        _favoriteAddedTimes.value = readFavoriteAddedTimes(_favorites.value)
        _resumeTargets.value = emptyMap()
        _history.value = readArray("history", ::readProgress).distinctBy { it.manga.id }
        historyRemovals.clear()
        chapterIndexes.clear()
        _chapterHistoryRevision.value++
        _shelfStates.value = readShelfStates()
        _pageCollections.value = readArray(PAGE_COLLECTIONS_KEY, ::readPageCollection).distinctBy(PageCollection::key)
        _readingActivity.value = readArray(READING_ACTIVITY_KEY, ::readReadingActivity).distinctBy { it.manga.id }
        _preferences.value = readPreferences()
        _mangaPreferences.value = readMangaPreferences()
        BodySourceRegistry.libraryReplaced()
        _backupRestored.value++
        _lanReadingRevision.value++
    }

    private fun writeBackupValues(values: Map<String, Any?>): Boolean {
        val editor = disk.edit().clear()
        values.forEach { (key, value) ->
            when (value) {
                is String -> editor.putString(key, value)
                is Boolean -> editor.putBoolean(key, value)
                is Int -> editor.putInt(key, value)
                is Long -> editor.putLong(key, value)
                is Float -> editor.putFloat(key, value)
                is Set<*> -> editor.putStringSet(key, value.filterIsInstance<String>().toSet())
                else -> error("备份字段 $key 的值不支持")
            }
        }
        return editor.commit()
    }

    /** Take the snapshot or replace the backup under the same lock that admits the next writer. */
    private suspend fun <T> withProgressIdle(forBackup: Boolean = false, action: () -> T): T {
        var retried = false
        while (true) {
            val pending = synchronized(lock) {
                // A failed commit leaves a stopped writer AND pending edits. Never export
                // the previous snapshot or discard those edits during a restore.
                if (forBackup && !progressWriterRunning && progressWrite != null) {
                    if (retried) throw ReadingBackupFailure("最新漫画记录尚未写入本机。请检查可用空间后重试。")
                    retried = true
                    startProgressWriter()
                }
                if (!progressWriterRunning) return action()
                writesIdle
            }
            pending.await()
        }
    }

    private data class DecodedBackup(
        val info: LibraryBackupInfo,
        val values: Map<String, Any>,
        val sourcePackages: JSONArray?,
        val animeLibrary: JSONObject?,
        val animeSourcePackages: JSONArray?,
        val novelLibrary: NovelBackupPayload?,
    )

    private data class NovelBackupPayload(val document: JSONObject, val counts: NovelLibraryBackupCounts)

    private suspend fun decodeBackup(encoded: String, selected: Set<ReadingBackupPart>? = null): DecodedBackup {
        requireBackupSize(encoded, "阅读备份超过 8 MiB，已停止读取。")
        val root = JSONObject(encoded)
        require(root.optString("format") == BACKUP_FORMAT) { "请选择 $APP_DISPLAY_NAME 阅读备份文件" }
        val included = when (root.opt("version")) {
            BACKUP_VERSION.toLong() -> null
            PARTIAL_BACKUP_VERSION.toLong() -> {
                val list = root.getJSONArray("included")
                require(list.length() in 1 until ReadingBackupPart.entries.size)
                val parts = (0 until list.length()).map { ReadingBackupPart.valueOf(list.get(it) as String) }.toSet()
                require(parts.size == list.length() && (selected == null || parts.containsAll(selected)))
                parts
            }
            else -> throw ReadingBackupFailure("当前版本无法读取这份备份，请核对版本。")
        }
        val unavailable = mutableSetOf<ReadingBackupPart>()
        suspend fun <T : Any> section(part: ReadingBackupPart, key: String, read: suspend () -> T): T? {
            if (selected != null && part !in selected) return null
            if (included != null && part !in included) return null
            if (included == null && !root.has(key) && selected == null && part != ReadingBackupPart.MANGA) return null
            return try {
                read()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                if (selected != null) throw ReadingBackupFailure("${part.title}校验失败，本机数据未更改。", failure)
                unavailable += part
                null
            }
        }
        val manga = section(ReadingBackupPart.MANGA, "entries") {
            val values = decodeMangaValues(root.getJSONArray("entries"))
            values to mangaCounts(values)
        }
        val sourcePackages = section(ReadingBackupPart.MANGA_SOURCES, "sourcePackages") {
            val packages = root.getJSONArray("sourcePackages")
            require(packages.length() <= MAX_BACKUP_SOURCE_PACKAGES)
            var packageBytes = 0L
            repeat(packages.length()) { index ->
                packageBytes += packages.getJSONObject(index).toString().encodeToByteArray().size
                require(packageBytes <= MAX_BACKUP_BYTES)
            }
            val sourceStore = SourcePluginStore.get(application)
            sourceStore.ready.await()
            sourceStore.validateBackup(packages)
            packages
        }
        val anime = section(ReadingBackupPart.ANIME, "animeLibrary") {
            val document = root.getJSONObject("animeLibrary")
            document to AnimeLibraryStore.get(application).validateBackup(document)
        }
        val animeSources = section(ReadingBackupPart.ANIME_SOURCES, "animeSourcePackages") {
            val packages = root.getJSONArray("animeSourcePackages")
            val store = LanercSourceStore.get(application)
            store.validateBackup(packages)
            packages to store.backupSummary(packages)
        }
        val novel = section(ReadingBackupPart.NOVEL, "novelLibrary") {
            val document = root.getJSONObject("novelLibrary")
            NovelBackupPayload(document, NovelLibraryStore.get(application).validateBackup(document))
        }
        val info = LibraryBackupInfo(
            createdAt = (root.opt("createdAt") as? Long)?.takeIf { it in 1L..253_402_300_799_999L } ?: 0L,
            favorites = manga?.second?.favorites ?: 0, history = manga?.second?.history ?: 0,
            bookmarks = manga?.second?.bookmarks ?: 0, mangaSources = sourcePackages?.length(),
            animeEntries = anime?.second?.entries, animeSummary = anime?.second?.summary,
            animeSources = animeSources?.first?.length(), animeSourceSummary = animeSources?.second,
            novelSaved = novel?.counts?.saved, novelHistory = novel?.counts?.history,
            novelBookmarks = novel?.counts?.bookmarks, unavailable = unavailable.toSet(), included = included,
        )
        if (info.available.isEmpty()) throw ReadingBackupFailure("备份没有通过校验的项目，请选择其他文件。")
        return DecodedBackup(info, manga?.first.orEmpty(), sourcePackages, anime?.first, animeSources?.first, novel)
    }

    private fun decodeMangaValues(array: JSONArray): Map<String, Any> {
        val values = linkedMapOf<String, Any>()
        repeat(array.length()) { index ->
            val entry = array.optJSONObject(index) ?: error("备份字段损坏")
            val key = entry.get("key") as String
            // A source may encode a long URL in both the work and chapter identifiers.
            val scoped = key.startsWith(CHAPTER_PROGRESS_PREFIX) || key.startsWith(SPREAD_PREFIX) ||
                key.startsWith(BOOKMARK_PREFIX) || key.startsWith(LONG_IMAGE_POSITION_PREFIX) ||
                key.startsWith("picture_migrated:$BOOKMARK_PREFIX")
            val maximum = if (scoped) 64 * 1024 else 512
            require(key.isNotBlank() && key.length <= maximum && key !in values && '\u0000' !in key)
            val raw = entry.get("value")
            // The shared JSON adapter unwraps integral literals to Long on every target.
            val value: Any = when (entry.get("type")) {
                "string" -> raw as String
                "boolean" -> raw as Boolean
                "int" -> (raw as Long).also { require(it in Int.MIN_VALUE.toLong()..Int.MAX_VALUE.toLong()) }.toInt()
                "long" -> raw as Long
                "float" -> (raw as Number).toFloat().also { require(it.isFinite()) }
                "stringSet" -> {
                    val set = raw as JSONArray
                    (0 until set.length()).map { set.get(it) as String }.toSet()
                }
                else -> error("备份字段类型不支持")
            }
            when {
                key == "restore_legacy_vertical_positions" -> require(value is Boolean)
                key.startsWith(LONG_IMAGE_POSITION_PREFIX) -> require(value is Float)
                key.startsWith("picture_migrated:") -> require(value is Set<*>)
                key.startsWith(CHAPTER_PROGRESS_PREFIX) -> {
                    val position = JSONObject(value as String)
                    require((position.get("pageIndex") as Long) in 0L..Int.MAX_VALUE.toLong())
                    require((position.get("pageCount") as Long) in 0L..Int.MAX_VALUE.toLong())
                }
                key.startsWith(SPREAD_PREFIX) -> {
                    val pages = JSONArray(value as String)
                    val singles = mutableSetOf<Long>()
                    repeat(pages.length()) { index ->
                        val page = pages.get(index) as Long
                        require(page in 0L..Int.MAX_VALUE.toLong() && singles.add(page))
                    }
                }
                key == ScriptBackupProfiles.KEY -> {
                    val registry = JSONObject(value as String)
                    registry.keys().forEach { id ->
                        val entry = registry.getJSONObject(id)
                        for (flag in listOf("enabled", "removed", "adult"))
                            require(!entry.has(flag) || entry.get(flag) is Boolean)
                    }
                }
                key == UnifiedChapterStore.KEY -> UnifiedChapterStore.validateBackup(value as String)
                key == UnifiedChapterStore.ANCHOR_KEY -> UnifiedChapterStore.validateAnchors(value as String)
                key == "experience_mode_v1" || key == "body_source_komiic_domain" ||
                    key == "source_resume_policy" -> require(value is String)
                key == "reader_preferences" || key == "experience_overrides_v1" -> JSONObject(value as String)
                key == MANGA_READER_PREFERENCES_KEY || key == SHELF_STATES_KEY || key == FAVORITE_ADDED_TIMES_KEY -> {
                    val records = JSONObject(value as String)
                    records.keys().forEach { id ->
                        require(id.isNotBlank())
                        when (key) {
                            MANGA_READER_PREFERENCES_KEY -> records.getJSONObject(id)
                            SHELF_STATES_KEY -> require(records.get(id) is String)
                            else -> require(records.get(id) is Long)
                        }
                    }
                }
            }
            values[key] = value
        }
        ReaderPageRepairStore.validateBackup(values)
        return values
    }

    private fun requireBackupSize(encoded: String, message: String) {
        require(encoded.length <= MAX_BACKUP_BYTES && encoded.encodeToByteArray().size <= MAX_BACKUP_BYTES) {
            message
        }
    }

    private data class MangaCounts(val favorites: Int, val history: Int, val bookmarks: Int)

    private fun mangaCounts(values: Map<String, Any>): MangaCounts {
        // The JSON adapter normally tolerates strings as numbers and objects as strings.
        // Only accept valid identities and page numbers before replacing an entire library.
        fun validManga(json: JSONObject) {
            require((json.get("id") as String).isNotBlank() && json.get("title") is String)
            if (json.has("sourceId")) require(json.get("sourceId") is String)
        }
        fun page(row: JSONObject, name: String): Long =
            (row.get(name) as Long).also { require(it in 0L..Int.MAX_VALUE.toLong()) }
        fun records(key: String, identity: (JSONObject) -> String): Int {
            val raw = values[key] ?: return 0
            val array = JSONArray(raw as String)
            val ids = mutableSetOf<String>()
            repeat(array.length()) { index ->
                val row = array.getJSONObject(index)
                validManga(if (key == "favorites") row else row.getJSONObject("manga"))
                val id = identity(row)
                require(id.isNotBlank())
                ids += id
            }
            return ids.size
        }
        records(READING_ACTIVITY_KEY) { readReadingActivity(it).manga.id }
        val legacy = values.keys.filter { it.startsWith(BOOKMARK_PREFIX) }.sumOf { key ->
            val migrated = (values["picture_migrated:$key"] as? Set<*>)?.filterIsInstance<String>().orEmpty().toSet()
            val old = JSONArray(values.getValue(key) as String)
            val pages = mutableSetOf<Long>()
            (0 until old.length()).count { index ->
                val indexInChapter = page(old.getJSONObject(index), "pageIndex")
                pages.add(indexInChapter) && indexInChapter.toString() !in migrated
            }
        }
        return MangaCounts(
            records("favorites") { readManga(it).id },
            records("history") {
                require((it.get("chapterId") as String).isNotBlank())
                if (it.has("pageIndex")) page(it, "pageIndex")
                if (it.has("pageCount")) page(it, "pageCount")
                readProgress(it).manga.id
            },
            records(PAGE_COLLECTIONS_KEY) {
                require((it.getJSONObject("chapter").get("id") as String).isNotBlank())
                page(it, "firstPage")
                if (it.has("lastPage")) page(it, "lastPage")
                readPageCollection(it).key
            } + legacy,
        )
    }

    fun progressFor(mangaId: String): ReadingProgress? = _history.value.firstOrNull { it.manga.id == mangaId }

    /** Reopening the review queue needs only its journal, not every chapter and bookmark. */
    internal suspend fun lanReadingJournal(): String? = withContext(Dispatchers.IO) {
        awaitReady()
        synchronized(lock) { readQueuedString(LAN_READING_LEDGER_KEY) }
    }

    /** A narrow, source-checked view; whole-library backups are never a LAN payload. */
    internal suspend fun captureLanReading(sources: Set<String>): LanLibrarySnapshot = withContext(Dispatchers.IO) {
        awaitReady()
        synchronized(lock) { collectLanReading(sources) }
    }

    private fun collectLanReading(sources: Set<String>): LanLibrarySnapshot {
        val known = (_favorites.value + _history.value.map { it.manga } + _pageCollections.value.map { it.manga })
            .associateBy(Manga::id)
        val books = linkedMapOf<String, LanReadingBook>()
        val items = linkedMapOf<String, LanReadingItem>()
        fun book(id: String): LanReadingBook? {
            if (id.startsWith("local:") || known[id]?.sourceUrl == DownloadStore.LOCAL_SOURCE_URL) return null
            return books[id] ?: runCatching {
                val ref = SourceKeys.decodeManga(id)
                known[id]?.let(LanReadingBook::from) ?: LanReadingBook(id, ref.mangaId.take(256),
                    ref.sourceId, ref.mangaId, dev.mangaflow.data.sourceDisplayName(ref.sourceId))
            }.getOrNull()?.takeIf { it.allowed(sources) }?.also { books[id] = it }
        }
        fun add(item: LanReadingItem) {
            book(item.mangaId) ?: return
            if (item.allowed(books, sources)) items[item.key] = item
        }
        fun position(kind: LanReadingKind, id: String, chapter: String, value: ChapterProgress) {
            if (value.pageCount <= 0) return
            add(LanReadingItem(kind, id, chapter, value.chapterTitle.take(160),
                value.pageIndex.coerceIn(0, value.pageCount - 1), value.pageCount, value.scrollOffset,
                value.panelIndex, value.panelLayout, if (value.scrollOffset == 0)
                    value.legacyLongImageFraction ?: readLegacyLongImageFraction(id, chapter, value.pageIndex) else null,
                at = value.updatedAt))
        }
        _favorites.value.forEach { manga -> add(LanReadingItem(LanReadingKind.FAVORITE, manga.id,
            at = _favoriteAddedTimes.value[manga.id] ?: 0L)) }
        val keys = disk.all.keys + pendingLibraryValues.keys + pendingChapterPositions.keys
        keys.filter { it.startsWith(CHAPTER_PROGRESS_PREFIX) }.forEach { key ->
            val parts = splitLanStorageKey(key, CHAPTER_PROGRESS_PREFIX, chapterLength = false) ?: return@forEach
            val id = parts.first
            val chapter = parts.second
            val pending = pendingChapterPositions[key]
            val saved = pending ?: if (ignoreStoredProgress || id in pendingProgressRemovals) null
                else readQueuedString(key)?.let(::readChapterPosition)
            saved?.let { position(LanReadingKind.CHAPTER, id, chapter, it) }
        }
        _history.value.forEach { progress ->
            position(LanReadingKind.RECENT, progress.manga.id, progress.chapterId, progress.chapterProgress())
            val key = LanReadingItem(LanReadingKind.CHAPTER, progress.manga.id, progress.chapterId).key
            if (key !in items) position(LanReadingKind.CHAPTER, progress.manga.id, progress.chapterId,
                progress.chapterProgress())
        }
        keys.filter { it.startsWith(BOOKMARK_PREFIX) }.forEach { key ->
            val (id, chapter) = splitLanStorageKey(key, BOOKMARK_PREFIX, chapterLength = true) ?: return@forEach
            if (book(id) == null) return@forEach
            bookmarksFor(id, chapter).forEach { marker ->
                add(LanReadingItem(LanReadingKind.BOOKMARK, id, chapter, page = marker.pageIndex,
                    note = marker.note.take(240), at = marker.updatedAt))
            }
        }
        _pageCollections.value.forEach { picture ->
            add(LanReadingItem(LanReadingKind.PICTURE, picture.manga.id, picture.chapter.id,
                picture.chapter.title.take(160), page = picture.firstPage, lastPage = picture.lastPage,
                at = picture.savedAt))
        }
        return LanLibrarySnapshot(_lanReadingRevision.value, books, items, readQueuedString(LAN_READING_LEDGER_KEY))
    }

    private fun splitLanStorageKey(key: String, prefix: String, chapterLength: Boolean): Pair<String, String>? {
        val encoded = key.removePrefix(prefix)
        val separator = encoded.indexOf(':')
        if (separator <= 0) return null
        val length = encoded.substring(0, separator).toIntOrNull() ?: return null
        val tail = encoded.substring(separator + 1)
        if (length <= 0 || length >= tail.length) return null
        val id = tail.substring(0, length)
        val chapter = tail.substring(length)
        if (!chapterLength) return id to chapter
        val chapterSeparator = chapter.indexOf(':')
        if (chapterSeparator <= 0) return null
        val chapterSize = chapter.substring(0, chapterSeparator).toIntOrNull() ?: return null
        val value = chapter.substring(chapterSeparator + 1)
        return if (chapterSize == value.length && chapterSize > 0) id to value else null
    }

    /** The projection and causal journal use one existing disk writer and one atomic preferences commit. */
    internal suspend fun applyLanReading(
        expected: LanLibrarySnapshot,
        books: Map<String, LanReadingBook>,
        next: Map<String, LanReadingItem>,
        ledger: String,
        sources: Set<String>,
        scopeIsCurrent: () -> Boolean,
    ): Boolean = withContext(Dispatchers.IO) {
        backupLock.withLock {
            awaitReady()
            val accepted = synchronized(lock) {
                if (_lanReadingRevision.value != expected.revision || !scopeIsCurrent()) return@synchronized false
                require(next.all { (key, item) -> key == item.key && item.allowed(books, sources) }) {
                    "同步记录已不属于当前普通漫画来源。"
                }
                val liveManga = (_favorites.value + _history.value.map { it.manga } + _pageCollections.value.map { it.manga })
                    .associateBy(Manga::id)
                var libraryChanged = false
                var positionsChanged = false
                fun manga(id: String): Manga = liveManga[id] ?: books.getValue(id).manga()
                val favoriteItems = next.values.filter { it.kind == LanReadingKind.FAVORITE }.associateBy { it.mangaId }
                val removedFavorites = expected.items.values.filter { it.kind == LanReadingKind.FAVORITE && it.mangaId !in favoriteItems }
                    .mapTo(mutableSetOf()) { it.mangaId }
                val existingFavoriteIds = _favorites.value.mapTo(mutableSetOf()) { it.id }
                val favorites = favoriteItems.values.filter { it.mangaId !in existingFavoriteIds }
                    .sortedByDescending { it.at }.map { manga(it.mangaId) } +
                    _favorites.value.filterNot { it.id in removedFavorites }
                val times = _favoriteAddedTimes.value.filterKeys { it !in removedFavorites } +
                    favoriteItems.values.filter { it.at > 0L }.associate { it.mangaId to it.at }
                if (favorites != _favorites.value || times != _favoriteAddedTimes.value) {
                    libraryChanged = true
                    _favorites.value = favorites
                    _favoriteAddedTimes.value = times
                    queueLibraryValue("favorites", JSONArray(favorites.map { it.toJson() }).toString())
                    queueLibraryValue(FAVORITE_ADDED_TIMES_KEY, favoriteTimesJson(times))
                    removedFavorites.forEach { removeShelfStateLocked(it); clearResumeTarget(it) }
                }
                val write = pendingWrite()
                val chapterKeys = (expected.items.values + next.values).filter { it.kind == LanReadingKind.CHAPTER }
                    .associateBy { it.key }
                chapterKeys.forEach { (itemKey, identity) ->
                    val previous = expected.items[itemKey]
                    val value = next[itemKey]
                    if (value?.sameContent(previous) == true || value == null && previous == null) return@forEach
                    positionsChanged = true
                    historyRemovals.remove(identity.mangaId)
                    chapterIndexes.remove(identity.mangaId)
                    val key = chapterProgressKey(identity.mangaId, identity.chapterId)
                    if (value == null) {
                        pendingChapterPositions.remove(key)
                        write.chapters.remove(key)
                        queueLibraryValue(key, null)
                    } else {
                        val position = ChapterProgress(value.page, value.pages, value.offset, value.chapterTitle,
                            value.at, value.panel, value.panelLayout, value.longImage)
                        pendingChapterPositions[key] = position
                        write.chapters[key] = position
                        // A remote outer offset must not accumulate a legacy inner-pan offset.
                        val legacy = longImagePositionKey(value.mangaId, value.chapterId, value.page)
                        pendingLongImagePositions[legacy] = 0f
                        write.longImages[legacy] = 0f
                    }
                }
                val recentIds = expected.items.values.filter { it.kind == LanReadingKind.RECENT }
                    .mapTo(mutableSetOf()) { it.mangaId }
                val incomingRecent = next.values.filter { it.kind == LanReadingKind.RECENT }
                recentIds += incomingRecent.map { it.mangaId }
                val localRecent = _history.value.associateBy { it.manga.id }
                val history = (_history.value.filterNot { it.manga.id in recentIds } + incomingRecent.map { value ->
                    // RECENT has one register per work, so a different chapter must keep its own title.
                    val captured = expected.items[value.key]
                    val recent = localRecent[value.mangaId]
                    val title = if (captured != null && captured.chapterId == value.chapterId &&
                        captured.chapterTitle == value.chapterTitle)
                        recent?.takeIf { it.chapterId == value.chapterId }?.chapterTitle ?: value.chapterTitle
                    else value.chapterTitle
                    // Reapplying an unchanged row must not replace its work details with an older picture's.
                    val recentManga = recent?.manga?.takeIf {
                        captured == value && expected.books[value.mangaId] == books[value.mangaId] &&
                            it.sourceUrl != DownloadStore.LOCAL_SOURCE_URL && LanReadingBook.from(it).allowed(sources)
                    }
                    ReadingProgress(recentManga ?: manga(value.mangaId), value.chapterId, title, value.page,
                        value.pages, value.offset, value.at, value.panel, value.panelLayout)
                }).sortedByDescending { it.updatedAt }
                if (history != _history.value) {
                    positionsChanged = true
                    historyRemovals.keys.removeAll { id -> localRecent[id] != history.firstOrNull { it.manga.id == id } }
                    _history.value = history
                    write.history = history
                }
                val bookmarksByChapter = next.values.asSequence().filter { it.kind == LanReadingKind.BOOKMARK }
                    .groupBy({ it.mangaId to it.chapterId }, { ReaderBookmark(it.page, it.note, it.at) })
                // An old chapter absent from the projection must still lose its last removed bookmark.
                val bookmarkGroups = expected.items.values.asSequence().filter { it.kind == LanReadingKind.BOOKMARK }
                    .mapTo(linkedSetOf()) { it.mangaId to it.chapterId }
                bookmarkGroups.addAll(bookmarksByChapter.keys)
                bookmarkGroups.forEach { key ->
                    val (id, chapter) = key
                    val values = bookmarksByChapter[key].orEmpty().sortedBy { it.pageIndex }
                    if (values != bookmarksFor(id, chapter)) persistBookmarks(id, chapter, values)
                }
                val managedPictures = (expected.items.values + next.values).filter { it.kind == LanReadingKind.PICTURE }
                    .mapTo(mutableSetOf()) { it.key }
                fun pictureKey(value: PageCollection) = LanReadingItem(LanReadingKind.PICTURE, value.manga.id,
                    value.chapter.id, page = value.firstPage, lastPage = value.lastPage).key
                val existingPictures = _pageCollections.value.associateBy(::pictureKey)
                val pictures = _pageCollections.value.filterNot { pictureKey(it) in managedPictures } +
                    next.values.filter { it.kind == LanReadingKind.PICTURE }.map { value ->
                        existingPictures[value.key]?.let { existing ->
                            // The LAN snapshot has only the projected title. Its echo is not a local rename.
                            val chapter = if (value.chapterTitle == expected.items[value.key]?.chapterTitle) existing.chapter
                                else existing.chapter.copy(title = value.chapterTitle)
                            existing.copy(chapter = chapter, savedAt = value.at)
                        } ?: run {
                            val ref = SourceKeys.decodeChapter(value.mangaId, value.chapterId)
                            val preferences = _mangaPreferences.value[value.mangaId] ?: _preferences.value
                            PageCollection(manga(value.mangaId), Chapter(value.chapterId, value.chapterTitle, 0,
                                sourceId = ref.sourceId, sourceMangaId = ref.mangaId, sourceChapterId = ref.chapterId),
                                value.page, value.lastPage, mode = preferences.mode,
                                coverAlone = preferences.coverAlone, savedAt = value.at)
                        }
                    }
                val sortedPictures = pictures.sortedByDescending { it.savedAt }
                if (sortedPictures != _pageCollections.value) persistPageCollections(sortedPictures)
                // A stationary chapter save can have a newer local timestamp than its register.
                // Only committed position/content changes trigger another sync; RECENT ordering
                // remains timestamp-sensitive through the actual history comparison above.
                if (positionsChanged) _chapterHistoryRevision.value++
                if (libraryChanged || positionsChanged) _lanReadingRevision.value++
                if (readQueuedString(LAN_READING_LEDGER_KEY) != ledger) queueLibraryValue(LAN_READING_LEDGER_KEY, ledger)
                startProgressWriter()
                true
            }
            if (accepted) check(flushPendingWrites()) { "阅读同步尚未写入磁盘，请检查存储空间后重试。" }
            accepted
        }
    }

    internal suspend fun captureAdultProgress(sourceIds: Set<String>): AdultProgressSnapshot = withContext(Dispatchers.IO) {
        awaitReady()
        synchronized(lock) { collectAdultProgress(sourceIds) }
    }

    /** Copies the exact reviewed coordinates into the same queued writer used by live reading. */
    internal suspend fun applyAdultProgress(
        expected: AdultProgressSnapshot, selected: Map<String, AdultProgressWork>, sourceIds: Set<String>,
        scopeIsCurrent: () -> Boolean,
    ): Int = withContext(Dispatchers.IO) {
        backupLock.withLock {
            awaitReady()
            val changed = synchronized(lock) {
                check(scopeIsCurrent() && _backupRestored.value == expected.backupRevision) {
                    "本机来源或阅读数据已变更，请重新比较。"
                }
                val live = collectAdultProgress(sourceIds).works
                require(selected.keys.all { id -> live[id]?.sameLocations(expected.works[id]) ?: (id !in expected.works) }) {
                    "本机阅读位置已更新，请重新比较。"
                }
                check(selected.all { (id, work) -> id == work.manga.id && work.chapters.keys.all {
                    adultProgressChapterMatches(id, it, sourceIds)
                } }) { "所选记录已不属于成人阅读范围，请重新比较。" }
                val changes = selected.filter { (id, work) -> !work.sameLocations(live[id]) }
                if (changes.isEmpty()) return@synchronized 0
                val write = pendingWrite()
                val recent = _history.value.associateBy { it.manga.id }.toMutableMap()
                changes.forEach { (id, work) ->
                    historyRemovals.remove(id)
                    chapterIndexes.remove(id)
                    val manga = live[id]?.manga ?: work.manga
                    work.chapters.forEach { (chapterId, position) ->
                        // Comparison with the wire record must not erase local width metadata in an unchanged chapter.
                        val local = live[id]?.chapters?.get(chapterId)
                        if (local?.copy(scrollViewportWidth = position.scrollViewportWidth) != position) {
                            val key = chapterProgressKey(id, chapterId)
                            pendingChapterPositions[key] = position
                            write.chapters[key] = position
                            if (position.legacyLongImageFraction == null &&
                                readLegacyLongImageFraction(id, chapterId, position.pageIndex) != null) {
                                val imageKey = longImagePositionKey(id, chapterId, position.pageIndex)
                                pendingLongImagePositions[imageKey] = 0f
                                write.longImages[imageKey] = 0f
                            }
                        }
                    }
                    work.recentChapterId?.let { chapterId ->
                        val position = work.chapters.getValue(chapterId)
                        recent[id] = ReadingProgress(manga, chapterId, position.chapterTitle,
                            position.pageIndex, position.pageCount, position.scrollOffset, position.updatedAt,
                            position.panelIndex, position.panelLayout)
                    }
                }
                val next = recent.values.sortedByDescending { it.updatedAt }
                if (next != _history.value) {
                    _history.value = next
                    write.history = next
                }
                _chapterHistoryRevision.value++
                startProgressWriter()
                changes.size
            }
            if (changed > 0) check(flushPendingWrites()) { "本机阅读位置尚未写入磁盘；请检查存储空间后重新比较。" }
            changed
        }
    }

    /** Captures live pending saves and durable records under their existing library owner. */
    private fun collectAdultProgress(sourceIds: Set<String>): AdultProgressSnapshot {
        val recent = _history.value.associateBy { it.manga.id }
        val known = (_favorites.value + _history.value.map { it.manga }).associateBy(Manga::id)
        val collected = linkedMapOf<String, MutableMap<String, ChapterProgress>>()
        fun add(key: String, ifAbsent: Boolean = false, read: () -> ChapterProgress?) {
            if (!key.startsWith(CHAPTER_PROGRESS_PREFIX)) return
            val encoded = key.removePrefix(CHAPTER_PROGRESS_PREFIX)
            val separator = encoded.indexOf(':')
            if (separator <= 0) return
            val length = encoded.substring(0, separator).toIntOrNull() ?: return
            val value = encoded.substring(separator + 1)
            if (length <= 0 || length >= value.length) return
            val workId = value.substring(0, length)
            val chapterId = value.substring(length)
            if (!adultProgressChapterMatches(workId, chapterId, sourceIds)) return
            val chapters = collected.getOrPut(workId) { linkedMapOf() }
            if (ifAbsent && chapterId in chapters) return
            val position = read()?.takeIf { it.pageCount > 0 } ?: return
            val page = position.pageIndex.coerceIn(0, position.pageCount - 1)
            val fraction = if (position.scrollOffset == 0) position.legacyLongImageFraction
                ?: readLegacyLongImageFraction(workId, chapterId, page) else null
            chapters[chapterId] = position.copy(pageIndex = page, legacyLongImageFraction = fraction)
        }
        if (!ignoreStoredProgress) disk.all.forEach { (key, value) ->
            if (key.startsWith(CHAPTER_PROGRESS_PREFIX) && value is String &&
                pendingProgressRemovals.keys.none { isProgressKeyFor(key, it) })
                add(key) { readChapterPosition(value) }
        }
        pendingChapterPositions.forEach { (key, position) -> add(key) { position } }
        recent.values.forEach { add(chapterProgressKey(it.manga.id, it.chapterId), ifAbsent = true) { it.chapterProgress() } }
        return AdultProgressSnapshot(collected.filterValues { it.isNotEmpty() }.mapValues { (id, positions) ->
            val manga = known[id] ?: SourceKeys.decodeManga(id).let {
                Manga(id, "${dev.mangaflow.data.sourceDisplayName(it.sourceId)} · ${it.mangaId}", "",
                    sourceId = it.sourceId, sourceMangaId = it.mangaId)
            }
            AdultProgressWork(manga, positions, recent[id]?.chapterId?.takeIf { it in positions })
        }, _backupRestored.value)
    }

    /** Exact encoded values make the bounded parse cache valid across pending writes and backup restores. */
    private fun readChapterPosition(encoded: String): ChapterProgress? {
        synchronized(lock) {
            decodedChapterPositions.remove(encoded)?.also { decodedChapterPositions[encoded] = it }
        }?.let { return it }
        val parsed = runCatching {
            val json = JSONObject(encoded)
            ChapterProgress(
                pageIndex = json.getInt("pageIndex").coerceAtLeast(0),
                pageCount = json.getInt("pageCount").coerceAtLeast(0),
                scrollOffset = json.optInt("scrollOffset").coerceAtLeast(0),
                scrollViewportWidth = json.optInt("scrollViewportWidth").coerceAtLeast(0),
                chapterTitle = json.optString("chapterTitle").take(160),
                updatedAt = json.optLong("updatedAt").coerceAtLeast(0L),
                panelIndex = json.optInt("panelIndex", -1).coerceIn(-1, 127),
                panelLayout = json.optString("panelLayout").take(160),
                legacyLongImageFraction = json.optDouble("legacyLongImageFraction").toFloat()
                    .takeIf { it > 0f && it <= 1f },
            )
        }.getOrNull() ?: return null
        synchronized(lock) {
            decodedChapterPositions.remove(encoded)
            decodedChapterPositions[encoded] = parsed
            while (decodedChapterPositions.size > MAX_DECODED_CHAPTER_POSITIONS)
                decodedChapterPositions.remove(decodedChapterPositions.keys.first())
        }
        return parsed
    }

    fun progressFor(mangaId: String, chapterId: String): ChapterProgress? = synchronized(lock) {
        if (!stateRestored) return@synchronized null
        val key = chapterProgressKey(mangaId, chapterId)
        pendingChapterPositions[key]?.let { return@synchronized it }
        val stored = if (ignoreStoredProgress || mangaId in pendingProgressRemovals) null else readQueuedString(key)?.let { encoded ->
            readChapterPosition(encoded)
        }
        stored ?: progressFor(mangaId)?.takeIf { it.chapterId == chapterId }?.chapterProgress()
    }

    private class ChapterSnapshot(
        val revision: Long,
        val recent: ReadingProgress?,
        val positions: MutableMap<String, ChapterProgress>,
        val stored: Map<String, Any?>? = null,
        val shadowed: Set<String> = emptySet(),
    )

    /** A hot book needs neither a preferences scan nor a JSON parse. Cold reads snapshot the
     * journal and preferences together, then select this book's keys outside the writer lock. */
    private fun chapterSnapshot(id: String, prefix: String): ChapterSnapshot = synchronized(lock) {
        val revision = _chapterHistoryRevision.value
        val recent = progressFor(id)
        val cached = chapterIndexes.remove(id)
        if (cached != null) {
            chapterIndexes[id] = cached
            return@synchronized ChapterSnapshot(revision, recent, cached.toMutableMap())
        }
        val stored = if (ignoreStoredProgress || id in pendingProgressRemovals) emptyMap() else disk.all
        val pending = mutableMapOf<String, ChapterProgress>()
        for ((key, value) in pendingChapterPositions) {
            if (key.length > prefix.length && key.startsWith(prefix)) pending[key.removePrefix(prefix)] = value
        }
        ChapterSnapshot(revision, recent, pending, stored, pendingLibraryValues.keys.toSet())
    }

    /** The chapter directory consumes an index directly. Only a history list needs date order. */
    internal suspend fun chapterPositionsFor(manga: Manga): Map<String, ReadingProgress> = withContext(Dispatchers.IO) {
        awaitReady()
        val prefix = "$CHAPTER_PROGRESS_PREFIX${manga.id.length}:${manga.id}"
        val snapshot = chapterSnapshot(manga.id, prefix)
        val positions = snapshot.positions
        val recent = snapshot.recent
        val context = currentCoroutineContext()
        snapshot.stored?.let { stored ->
            for ((index, entry) in stored.entries.withIndex()) {
                if (index % 128 == 0) context.ensureActive()
                val key = entry.key
                val value = entry.value
                if (value !is String || key.length <= prefix.length || !key.startsWith(prefix) ||
                    key in snapshot.shadowed) continue
                val chapter = key.removePrefix(prefix)
                if (chapter !in positions) readChapterPosition(value)?.let { positions[chapter] = it }
            }
            if (positions.size <= MAX_INDEXED_CHAPTERS) {
                val copy = positions.toMutableMap()
                synchronized(lock) {
                    // A save or sync during decoding owns the newer index.
                    if (_chapterHistoryRevision.value == snapshot.revision) {
                        chapterIndexes[manga.id] = copy
                        while (chapterIndexes.size > MAX_INDEXED_BOOKS) chapterIndexes.remove(chapterIndexes.keys.first())
                    }
                }
            }
        }
        recent?.let {
            val saved = positions[it.chapterId]
            if (saved == null) positions[it.chapterId] = it.chapterProgress()
            else if (saved.chapterTitle.isBlank()) positions[it.chapterId] = saved.copy(
                chapterTitle = it.chapterTitle, updatedAt = maxOf(saved.updatedAt, it.updatedAt))
        }
        buildMap<String, ReadingProgress>(positions.size) {
            for ((index, entry) in positions.entries.withIndex()) {
                if (index % 128 == 0) context.ensureActive()
                val (chapterId, position) = entry
                if (position.pageCount > 0) put(chapterId, ReadingProgress(manga, chapterId, position.chapterTitle,
                    position.pageIndex.coerceIn(0, position.pageCount - 1), position.pageCount,
                    position.scrollOffset, position.updatedAt, position.panelIndex, position.panelLayout))
            }
        }
    }

    suspend fun chapterHistoryFor(manga: Manga): List<ReadingProgress> = withContext(Dispatchers.Default) {
        chapterPositionsFor(manga).values.sortedWith(compareByDescending<ReadingProgress> { it.updatedAt }
            .thenBy { it.chapterTitle }.thenBy { it.chapterId })
    }

    fun longImagePositionFor(mangaId: String, chapterId: String, pageIndex: Int): Float? = synchronized(lock) {
        if (!stateRestored) return@synchronized null
        if (SourceKeys.isEncoded(mangaId)) progressFor(mangaId, chapterId)?.takeIf {
            it.pageIndex == pageIndex && it.scrollOffset == 0
        }?.legacyLongImageFraction?.let { return@synchronized it }
        readLegacyLongImageFraction(mangaId, chapterId, pageIndex)
    }

    private fun readLegacyLongImageFraction(mangaId: String, chapterId: String, pageIndex: Int): Float? {
        if (!restoreLegacyLongImages) return null
        val key = longImagePositionKey(mangaId, chapterId, pageIndex)
        pendingLongImagePositions[key]?.let { return it.takeIf { fraction -> fraction > 0f } }
        if (ignoreStoredProgress || mangaId in pendingProgressRemovals || !disk.contains(key)) return null
        return runCatching { disk.getFloat(key, 0f) }.getOrNull()?.takeIf { it.isFinite() && it > 0f }?.coerceAtMost(1f)
    }

    internal fun readerCheckpoint(mangaId: String, chapterId: String): ReaderCheckpoint? = synchronized(lock) {
        if (!stateRestored) null else ReaderCheckpoint(mangaId, chapterId,
            progressFor(mangaId, chapterId), progressFor(mangaId), _backupRestored.value)
    }

    /** Called by one measured reader. Check and enqueue under the same writer lock, including
     * when a pending gesture is flushed by disposal after a remote position was accepted. */
    internal fun saveProgress(
        manga: Manga, chapter: Chapter, pageIndex: Int, pageCount: Int, scrollOffset: Int = 0,
        clearLegacyLongImagePosition: Boolean = false,
        updateRecent: Boolean = true,
        panelIndex: Int = -1,
        panelLayout: String = "",
        scrollViewportWidth: Int = 0,
        expected: ReaderCheckpoint,
    ): ReaderCommit {
        return synchronized(lock) {
            require(pageCount > 0 && expected.mangaId == manga.id && expected.chapterId == chapter.id)
            val actual = checkNotNull(readerCheckpoint(manga.id, chapter.id))
            if (actual != expected) return@synchronized ReaderCommit(false, actual)
            val progress = ReadingProgress(
                manga = manga,
                chapterId = chapter.id,
                chapterTitle = chapter.title,
                pageIndex = pageIndex.coerceIn(0, pageCount - 1),
                pageCount = pageCount,
                scrollOffset = scrollOffset.coerceAtLeast(0),
                panelIndex = panelIndex.coerceIn(-1, 127),
                panelLayout = panelLayout.take(160),
            )
            val consumeLegacy = clearLegacyLongImagePosition &&
                (longImagePositionFor(manga.id, chapter.id, progress.pageIndex) ?: 0f) > 0f
            val recent = actual.recent
            // Passive restoration cannot create a recent entry or collapse two independently
            // selected chapter and recent positions. Deliberate navigation can promote either.
            val replaceRecent = updateRecent || actual.chapterMatchesRecent()
            val write = pendingWrite()
            // Retain the 0.1.2 resume point before another chapter replaces it in recent history.
            progressFor(manga.id)?.let { previous ->
                val previousKey = chapterProgressKey(manga.id, previous.chapterId)
                val saved = progressFor(manga.id, previous.chapterId)
                if ((previousKey !in pendingChapterPositions && (ignoreStoredProgress || !disk.contains(previousKey))) ||
                    saved == null || saved.chapterTitle.isBlank() || saved.updatedAt <= 0L) {
                    val position = (saved ?: previous.chapterProgress()).copy(
                        chapterTitle = previous.chapterTitle.take(160), updatedAt = previous.updatedAt)
                    chapterIndexes[manga.id]?.set(previous.chapterId, position)
                    pendingChapterPositions[previousKey] = position
                    write.chapters[previousKey] = position
                }
            }
            val key = chapterProgressKey(manga.id, chapter.id)
            val position = progress.chapterProgress(scrollViewportWidth)
            historyRemovals.remove(manga.id)
            chapterIndexes[manga.id]?.let { index ->
                index[chapter.id] = position
                if (index.size > MAX_INDEXED_CHAPTERS) chapterIndexes.remove(manga.id)
            }
            pendingChapterPositions[key] = position
            write.chapters[key] = position
            if (consumeLegacy) {
                // Persist the converted outer offset and consume the old inner pan in one batch.
                val legacyKey = longImagePositionKey(manga.id, chapter.id, progress.pageIndex)
                pendingLongImagePositions[legacyKey] = 0f
                write.longImages[legacyKey] = 0f
            }
            if (replaceRecent) {
                val next = (listOf(progress) + _history.value.filterNot { it.manga.id == manga.id }).take(500)
                _history.value = next
                write.history = next
            }
            // Only actual confirmed reading consumes the explicitly selected cloud target.
            if (updateRecent && manga.id in _resumeTargets.value) clearResumeTarget(manga.id)
            _chapterHistoryRevision.value++
            _lanReadingRevision.value++
            startProgressWriter()
            ReaderCommit(true, ReaderCheckpoint(manga.id, chapter.id, position, if (replaceRecent) progress else recent,
                _backupRestored.value))
        }
    }

    fun clearHistory(): Unit = synchronized(lock) {
        if (deferUntilReady { clearHistory() }) return@synchronized
        historyRemovals.clear()
        chapterIndexes.clear()
        _history.value = emptyList()
        clearResumeTargets()
        _chapterHistoryRevision.value++
        _lanReadingRevision.value++
        pendingChapterPositions.clear()
        pendingLongImagePositions.clear()
        pendingProgressRemovals.clear()
        // Queue clearing after any in-flight write. Readers must not see its old disk values
        // while that write finishes, and new reading positions can join the clearing batch.
        progressEpoch++
        ignoreStoredProgress = true
        progressWrite = ProgressWrite(progressEpoch, clear = true, activity = pendingReadingActivity,
            values = pendingLibraryValues.toMutableMap())
        startProgressWriter()
    }

    class HistoryRemoval internal constructor(val record: ReadingProgress, internal val target: SavedResumeTarget?)

    /** An older chapter can change without replacing the book's most recent row. */
    internal fun prepareHistoryRemoval(record: ReadingProgress): HistoryRemoval? = synchronized(lock) {
        val id = record.manga.id
        if (!_ready.value || progressFor(id) != record || id in historyRemovals) return@synchronized null
        HistoryRemoval(record, _resumeTargets.value[id]).also { historyRemovals[id] = it }
    }

    internal fun cancelHistoryRemoval(removal: HistoryRemoval): Unit = synchronized(lock) {
        val id = removal.record.manga.id
        if (historyRemovals[id] === removal) historyRemovals.remove(id)
    }

    internal fun removeHistoryIfCurrent(removal: HistoryRemoval): Boolean = synchronized(lock) {
        val id = removal.record.manga.id
        if (historyRemovals[id] !== removal) return@synchronized false
        historyRemovals.remove(id)
        if (!_ready.value || progressFor(id) != removal.record || _resumeTargets.value[id] != removal.target)
            return@synchronized false
        removeHistoryLocked(id)
        true
    }

    /** Queue deletion after older writes so an in-flight save cannot restore a removed record. */
    fun removeHistory(mangaId: String): Unit = synchronized(lock) {
        if (deferUntilReady { removeHistory(mangaId) }) return@synchronized
        removeHistoryLocked(mangaId)
    }

    private fun removeHistoryLocked(mangaId: String) {
        historyRemovals.remove(mangaId)
        chapterIndexes.remove(mangaId)
        val next = _history.value.filterNot { it.manga.id == mangaId }
        _history.value = next
        clearResumeTarget(mangaId)
        _chapterHistoryRevision.value++
        _lanReadingRevision.value++
        pendingChapterPositions.keys.removeAll { isProgressKeyFor(it, mangaId) }
        pendingLongImagePositions.keys.removeAll { isProgressKeyFor(it, mangaId) }
        val write = pendingWrite()
        write.chapters.keys.removeAll { isProgressKeyFor(it, mangaId) }
        write.longImages.keys.removeAll { isProgressKeyFor(it, mangaId) }
        val sequence = ++removalSequence
        pendingProgressRemovals[mangaId] = sequence
        write.removedManga[mangaId] = sequence
        write.history = next
        startProgressWriter()
    }

    /** Called under [lock]; multiple pending saves share one latest history snapshot. */
    private fun pendingWrite(): ProgressWrite = progressWrite ?: ProgressWrite(progressEpoch).also { progressWrite = it }

    /** These values share the progress journal, so a LAN merge and its causal metadata commit together. */
    private fun queueLibraryValue(key: String, value: String?) {
        pendingLibraryValues[key] = value
        pendingWrite().values[key] = value
    }

    private fun readQueuedString(key: String): String? =
        if (pendingLibraryValues.containsKey(key)) pendingLibraryValues[key] else disk.getString(key, null)

    private fun startProgressWriter() {
        if (progressWriterRunning) return
        writesIdle = CompletableDeferred()
        progressWriterRunning = true
        progressScope.launch { drainProgressWrites() }
    }

    private fun drainProgressWrites() {
        while (true) {
            val write = synchronized(lock) {
                val next = progressWrite
                if (next == null) {
                    progressWriterRunning = false
                    writesIdle.complete(Unit)
                    return
                }
                progressWrite = null
                next
            }
            // JSON and disk I/O never hold the UI-facing lock. commit() runs only on IO,
            // avoiding apply() finishers that Android waits for during lifecycle changes.
            val persisted = runCatching {
                val editor = disk.edit()
                if (write.clear) {
                    editor.remove("history")
                    disk.all.keys.filter {
                        it.startsWith(CHAPTER_PROGRESS_PREFIX) || it.startsWith(LONG_IMAGE_POSITION_PREFIX)
                    }.forEach { editor.remove(it) }
                }
                if (write.removedManga.isNotEmpty()) {
                    disk.all.keys.filter { key -> write.removedManga.keys.any { isProgressKeyFor(key, it) } }
                        .forEach { editor.remove(it) }
                }
                write.values.forEach { (key, value) ->
                    if (value == null) editor.remove(key) else editor.putString(key, value)
                }
                write.chapters.forEach { (key, position) -> editor.putString(key, position.toJson().toString()) }
                write.longImages.forEach { (key, position) -> editor.putFloat(key, position) }
                write.history?.let { history -> editor.putString("history", JSONArray(history.map { it.toJson() }).toString()) }
                write.activity?.let { activity ->
                    editor.putString(READING_ACTIVITY_KEY, JSONArray(activity.map { it.toJson() }).toString())
                }
                editor.commit()
            }.getOrDefault(false)
            synchronized(lock) {
                if (write.epoch == progressEpoch) {
                    if (persisted) {
                        if (write.activity === pendingReadingActivity) pendingReadingActivity = null
                        if (write.clear) ignoreStoredProgress = false
                        write.removedManga.forEach { (mangaId, sequence) ->
                            if (pendingProgressRemovals[mangaId] == sequence) pendingProgressRemovals.remove(mangaId)
                        }
                        write.chapters.forEach { (key, position) ->
                            if (pendingChapterPositions[key] == position) pendingChapterPositions.remove(key)
                        }
                        write.longImages.forEach { (key, position) ->
                            if (pendingLongImagePositions[key] == position) pendingLongImagePositions.remove(key)
                        }
                        write.values.forEach { (key, value) ->
                            if (pendingLibraryValues.containsKey(key) && pendingLibraryValues[key] == value)
                                pendingLibraryValues.remove(key)
                        }
                    } else {
                        // Retain unsaved positions for the next save; do not spin on a full disk.
                        val newer = progressWrite
                        progressWrite = write.apply {
                            clear = clear || newer?.clear == true
                            history = newer?.history ?: history
                            activity = newer?.activity ?: activity
                            newer?.removedManga?.forEach { (mangaId, sequence) ->
                                chapters.keys.removeAll { isProgressKeyFor(it, mangaId) }
                                longImages.keys.removeAll { isProgressKeyFor(it, mangaId) }
                                removedManga[mangaId] = sequence
                            }
                            newer?.values?.forEach { (key, value) ->
                                // A failed older save must not overtake a newer LAN tombstone.
                                // A later genuine save in newer.chapters is applied afterwards.
                                if (value == null) { chapters.remove(key); longImages.remove(key) }
                                values[key] = value
                            }
                            newer?.chapters?.let(chapters::putAll)
                            newer?.longImages?.let(longImages::putAll)
                        }
                        progressWriterRunning = false
                        writesIdle.complete(Unit)
                        return
                    }
                }
            }
        }
    }

    private data class ProgressWrite(
        val epoch: Long,
        var clear: Boolean = false,
        var history: List<ReadingProgress>? = null,
        var activity: List<ReadingActivity>? = null,
        val chapters: MutableMap<String, ChapterProgress> = linkedMapOf(),
        val longImages: MutableMap<String, Float> = linkedMapOf(),
        val removedManga: MutableMap<String, Long> = linkedMapOf(),
        val values: MutableMap<String, String?> = linkedMapOf(),
    )

    fun togglePageCollection(collection: PageCollection): Unit = synchronized(lock) {
        if (deferUntilReady { togglePageCollection(collection) }) return@synchronized
        val present = _pageCollections.value.any { it.key == collection.key }
        val next = _pageCollections.value.filterNot { it.key == collection.key }
        persistPageCollections(if (present) next else listOf(collection) + next)
    }

    fun removePageCollection(key: String): Unit = synchronized(lock) {
        if (deferUntilReady { removePageCollection(key) }) return@synchronized
        persistPageCollections(_pageCollections.value.filterNot { it.key == key })
    }

    private fun persistPageCollections(values: List<PageCollection>) {
        _pageCollections.value = values
        queueLibraryValue(PAGE_COLLECTIONS_KEY, JSONArray(values.map { it.toJson() }).toString())
        _lanReadingRevision.value++
        startProgressWriter()
    }

    /** Old explicit page markers become pictures once their real chapter images are available. */
    fun migratePageBookmarks(manga: Manga, chapter: Chapter, pages: List<Page>): Unit = synchronized(lock) {
        if (deferUntilReady { migratePageBookmarks(manga, chapter, pages) }) return@synchronized
        val migrated = "picture_migrated:" + bookmarkKey(manga.id, chapter.id)
        val done = disk.getStringSet(migrated, emptySet()).orEmpty()
        val old = bookmarksFor(manga.id, chapter.id).filterNot { it.pageIndex.toString() in done }
            .mapNotNull { bookmark ->
                pages.getOrNull(bookmark.pageIndex)?.let { page ->
                    PageCollection(manga, chapter, bookmark.pageIndex,
                        previewUrls = listOf(page.url), savedAt = bookmark.updatedAt)
                }
            }
        if (old.isNotEmpty()) {
            persistPageCollections((_pageCollections.value + old)
                .distinctBy(PageCollection::key).sortedByDescending(PageCollection::savedAt))
            disk.edit().putStringSet(migrated, done + old.map { it.firstPage.toString() }).apply()
        }
    }

    /** Monotonic foreground time is allocated to local calendar days, including midnight/DST. */
    fun recordReadingTime(manga: Manga, elapsedMillis: Long, endedAt: Long, restoreEpoch: Long,
        zone: TimeZone = TimeZone.currentSystemDefault()) {
        if (elapsedMillis <= 0L || endedAt <= 0L) return
        synchronized(lock) {
            if (restoreEpoch != _backupRestored.value ||
                deferUntilReady { recordReadingTime(manga, elapsedMillis, endedAt, restoreEpoch, zone) }) return@synchronized
            val previous = _readingActivity.value.firstOrNull { it.manga.id == manga.id }
                ?: ReadingActivity(manga)
            val days = previous.days.toMutableMap()
            // Preserve every historical manga date. A deferred write still belongs to
            // the time zone of the observed segment, including local DST boundaries.
            var cursor = (endedAt - elapsedMillis).coerceAtLeast(0L)
            while (cursor < endedAt) {
                val date = Instant.fromEpochMilliseconds(cursor).toLocalDateTime(zone).date
                val boundary = date.plus(1, DateTimeUnit.DAY).atStartOfDayIn(zone).toEpochMilliseconds()
                val end = minOf(endedAt, boundary)
                val amount = end - cursor
                if (amount <= 0) break
                val old = days[date.toString()] ?: 0L
                days[date.toString()] = old + amount.coerceAtMost(Long.MAX_VALUE - old)
                cursor = end
            }
            val next = ReadingActivity(manga,
                previous.totalMillis + elapsedMillis.coerceAtMost(Long.MAX_VALUE - previous.totalMillis),
                endedAt, days.toMap())
            val values = listOf(next) + _readingActivity.value.filterNot { it.manga.id == manga.id }
            _readingActivity.value = values
            pendingReadingActivity = values
            pendingWrite().activity = values
            startProgressWriter()
        }
    }

    /** Explicit page bookmarks survive ordinary history cleanup because the user created them deliberately. */
    fun bookmarksFor(mangaId: String, chapterId: String): List<ReaderBookmark> = synchronized(lock) {
        if (!stateRestored) return@synchronized emptyList()
        val encoded = readQueuedString(bookmarkKey(mangaId, chapterId)) ?: "[]"
        runCatching {
            val array = JSONArray(encoded)
            (0 until array.length()).mapNotNull { index ->
                array.optJSONObject(index)?.let { json ->
                    val page = json.optInt("pageIndex", -1)
                    if (page < 0) null else ReaderBookmark(
                        pageIndex = page,
                        note = json.optString("note"),
                        updatedAt = json.optLong("updatedAt", 0L),
                    )
                }
            }.distinctBy(ReaderBookmark::pageIndex).sortedBy(ReaderBookmark::pageIndex)
        }.getOrDefault(emptyList())
    }

    fun saveBookmark(mangaId: String, chapterId: String, pageIndex: Int, note: String): List<ReaderBookmark> =
        synchronized(lock) {
            if (deferUntilReady { saveBookmark(mangaId, chapterId, pageIndex, note) }) return@synchronized emptyList()
            if (pageIndex < 0) return@synchronized bookmarksFor(mangaId, chapterId)
            val next = (bookmarksFor(mangaId, chapterId).filterNot { it.pageIndex == pageIndex } +
                ReaderBookmark(pageIndex, note.trim().take(240)))
                .sortedBy(ReaderBookmark::pageIndex)
            persistBookmarks(mangaId, chapterId, next)
            next
        }

    fun removeBookmark(mangaId: String, chapterId: String, pageIndex: Int): List<ReaderBookmark> =
        synchronized(lock) {
            if (deferUntilReady { removeBookmark(mangaId, chapterId, pageIndex) }) return@synchronized emptyList()
            val next = bookmarksFor(mangaId, chapterId).filterNot { it.pageIndex == pageIndex }
            persistBookmarks(mangaId, chapterId, next)
            next
        }

    private fun persistBookmarks(mangaId: String, chapterId: String, bookmarks: List<ReaderBookmark>) {
        val key = bookmarkKey(mangaId, chapterId)
        val encoded = if (bookmarks.isEmpty()) null else JSONArray(bookmarks.map { bookmark ->
            JSONObject().apply {
                put("pageIndex", bookmark.pageIndex)
                put("note", bookmark.note)
                put("updatedAt", bookmark.updatedAt)
            }
        }).toString()
        queueLibraryValue(key, encoded)
        _lanReadingRevision.value++
        startProgressWriter()
    }

    /** Explicit spread corrections live separately from reading history and source image data. */
    fun spreadSinglesFor(mangaId: String, chapterId: String): Set<Int> = synchronized(lock) {
        if (!stateRestored) return@synchronized emptySet()
        val value = disk.getString(spreadKey(mangaId, chapterId), "[]") ?: "[]"
        runCatching {
            val json = JSONArray(value)
            (0 until json.length()).mapNotNull { json.optInt(it, -1).takeIf { index -> index >= 0 } }.toSet()
        }.getOrDefault(emptySet())
    }

    fun saveSpreadSingles(mangaId: String, chapterId: String, pages: Set<Int>): Unit = synchronized(lock) {
        if (deferUntilReady { saveSpreadSingles(mangaId, chapterId, pages) }) return@synchronized
        writeSpreadSingles(spreadKey(mangaId, chapterId), pages)
    }

    /** A collection can show an old layout; change only the one page chosen in that preview. */
    internal fun setSpreadSinglePage(mangaId: String, chapterId: String, page: Int, single: Boolean): Boolean =
        synchronized(lock) {
            if (!stateRestored || page < 0) return@synchronized false
            val key = spreadKey(mangaId, chapterId)
            try {
                val encoded = disk.getString(key)
                val saved = if (encoded == null) {
                    // A wrong preference type must not be mistaken for an empty chapter.
                    if (disk.contains(key)) return@synchronized false
                    emptySet()
                } else {
                    val json = JSONArray(encoded)
                    buildSet {
                        repeat(json.length()) { index ->
                            val value = json.opt(index)?.toString()?.toIntOrNull()
                            if (value == null || value < 0) return@synchronized false
                            add(value)
                        }
                    }
                }
                val updated = if (single) saved + page else saved - page
                if (updated != saved) writeSpreadSingles(key, updated)
                true
            } catch (_: Exception) {
                false
            }
        }

    private fun writeSpreadSingles(key: String, pages: Set<Int>) {
        val cleaned = pages.filter { it >= 0 }.sorted()
        val editor = disk.edit()
        if (cleaned.isEmpty()) editor.remove(key)
        else editor.putString(key, JSONArray(cleaned).toString())
        editor.apply()
    }

    fun updatePreferences(preferences: ReaderPreferences): Unit = synchronized(lock) {
        if (deferUntilReady { updatePreferences(preferences) }) return@synchronized
        val next = preferences.sanitized()
        _preferences.value = next
        disk.edit().putString("reader_preferences", next.toJson().toString()).apply()
    }

    /** Physical page-turn preference belongs to the reader, never to an individual source/work. */
    fun updatePageTurnGesture(gesture: PageTurnGesture): Unit = synchronized(lock) {
        if (deferUntilReady { updatePageTurnGesture(gesture) }) return@synchronized
        val next = _preferences.value.copy(pageTurnGesture = gesture)
        _preferences.value = next
        disk.edit().putString("reader_preferences", next.toJson().toString()).apply()
    }

    /**
     * Reading layout is remembered per work; glass material follows the component's role,
     * not a global or per-manga preference.
     */
    fun updateMangaPreferences(mangaId: String, preferences: ReaderPreferences): Unit = synchronized(lock) {
        if (deferUntilReady { updateMangaPreferences(mangaId, preferences) }) return@synchronized
        if (mangaId.isBlank()) return@synchronized
        val next = preferences.sanitized()
        val updated = LinkedHashMap(_mangaPreferences.value)
        updated[mangaId] = next
        _mangaPreferences.value = updated
        val root = JSONObject()
        updated.forEach { (id, value) -> root.put(id, value.toJson().apply { remove("pageTurnGesture") }) }
        disk.edit().putString(MANGA_READER_PREFERENCES_KEY, root.toString()).apply()
    }

    private fun readPreferences(): ReaderPreferences = runCatching {
        JSONObject(disk.getString("reader_preferences", "{}") ?: "{}").toReaderPreferences()
    }.getOrDefault(ReaderPreferences())

    private fun readMangaPreferences(): Map<String, ReaderPreferences> = runCatching {
        val root = JSONObject(disk.getString(MANGA_READER_PREFERENCES_KEY, "{}") ?: "{}")
        buildMap {
            val keys = root.keys()
            while (keys.hasNext()) {
                val id = keys.next()
                root.optJSONObject(id)?.let { put(id, it.toReaderPreferences()) }
            }
        }
    }.getOrDefault(emptyMap())

    private fun JSONObject.toReaderPreferences(): ReaderPreferences {
        val storedMode = optString("mode")
        val mode = ReadingMode.entries.firstOrNull { it.name == storedMode } ?: ReadingMode.VERTICAL
        val lastPagedMode = optString("lastPagedMode")
        return ReaderPreferences(
            mode = mode,
            theme = ReaderTheme.entries.firstOrNull { it.name == optString("theme") } ?: ReaderTheme.PAPER,
            keepScreenOn = optBoolean("keepScreenOn", true),
            // The former webtoon choice always rendered without page gaps.
            pageGap = storedMode != "WEBTOON" && optBoolean("pageGap", false),
            doublePage = optBoolean("doublePage", false),
            coverAlone = optBoolean("coverAlone", true),
            trimPageMargins = optBoolean("trimPageMargins", false),
            adaptiveSpreads = optBoolean("adaptiveSpreads", false),
            dimAmount = optDouble("dimAmount", 0.0).toFloat().coerceIn(0f, 0.65f),
            discoverColumns = optInt("discoverColumns", 3).coerceIn(1, 4),
            updateColumns = optInt("updateColumns", 3).coerceIn(1, 4),
            desktopDiscoverColumns = optInt("desktopDiscoverColumns", 0).coerceIn(0, 8),
            desktopUpdateColumns = optInt("desktopUpdateColumns", 0).coerceIn(0, 8),
            panelEngine = dev.mangaflow.reader.panels.PanelEngine.entries.firstOrNull {
                it.name == optString("panelEngine")
            } ?: dev.mangaflow.reader.panels.PanelEngine.OFF,
            panelDirection = dev.mangaflow.reader.panels.PanelDirection.entries.firstOrNull {
                it.name == optString("panelDirection")
            } ?: dev.mangaflow.reader.panels.PanelDirection.RIGHT_TO_LEFT,
            panelLearnedOrder = optBoolean("panelLearnedOrder", false),
            pageTurnGesture = PageTurnGesture.entries.firstOrNull { it.name == optString("pageTurnGesture") }
                ?: PageTurnGesture.FOLLOW_READING_ORDER,
            lastPagedMode = ReadingMode.entries.firstOrNull { it != ReadingMode.VERTICAL && it.name == lastPagedMode }
                ?: mode.takeUnless { it == ReadingMode.VERTICAL } ?: ReadingMode.RIGHT_TO_LEFT,
        )
    }

    private fun ReaderPreferences.sanitized(): ReaderPreferences =
        copy(dimAmount = dimAmount.coerceIn(0f, 0.65f),
            discoverColumns = discoverColumns.coerceIn(1, 4), updateColumns = updateColumns.coerceIn(1, 4),
            desktopDiscoverColumns = desktopDiscoverColumns.coerceIn(0, 8),
            desktopUpdateColumns = desktopUpdateColumns.coerceIn(0, 8))

    private fun ReaderPreferences.toJson(): JSONObject = JSONObject().apply {
        put("mode", mode.name)
        put("theme", theme.name)
        put("keepScreenOn", keepScreenOn)
        put("pageGap", pageGap)
        put("doublePage", doublePage)
        put("coverAlone", coverAlone)
        put("trimPageMargins", trimPageMargins)
        put("adaptiveSpreads", adaptiveSpreads)
        put("dimAmount", dimAmount.toDouble())
        put("discoverColumns", discoverColumns)
        put("updateColumns", updateColumns)
        put("desktopDiscoverColumns", desktopDiscoverColumns)
        put("desktopUpdateColumns", desktopUpdateColumns)
        put("panelEngine", panelEngine.name)
        put("panelDirection", panelDirection.name)
        put("panelLearnedOrder", panelLearnedOrder)
        put("pageTurnGesture", pageTurnGesture.name)
        put("lastPagedMode", lastPagedMode.name)
    }

    private fun readLegacyLongImageMigration(): Boolean {
        val key = "restore_legacy_vertical_positions"
        if (disk.contains(key)) return disk.getBoolean(key, true)
        val storedMode = runCatching {
            JSONObject(disk.getString("reader_preferences", "{}") ?: "{}").optString("mode")
        }.getOrDefault("")
        // Webtoon already saved an outer offset; older inner-pan values must not be added to it.
        val restore = storedMode != "WEBTOON"
        disk.edit().putBoolean(key, restore).apply()
        return restore
    }

    private fun <T> readArray(key: String, read: (JSONObject) -> T): List<T> = runCatching {
        val array = JSONArray(disk.getString(key, "[]") ?: "[]")
        (0 until array.length()).mapNotNull { index ->
            runCatching { read(array.getJSONObject(index)) }.getOrNull()
        }
    }.getOrDefault(emptyList())

    private fun chapterProgressKey(mangaId: String, chapterId: String) =
        "$CHAPTER_PROGRESS_PREFIX${mangaId.length}:$mangaId$chapterId"

    private fun isProgressKeyFor(key: String, mangaId: String): Boolean =
        key.startsWith("$CHAPTER_PROGRESS_PREFIX${mangaId.length}:$mangaId") ||
            key.startsWith("$LONG_IMAGE_POSITION_PREFIX${mangaId.length}:$mangaId")

    private fun longImagePositionKey(mangaId: String, chapterId: String, pageIndex: Int) =
        "$LONG_IMAGE_POSITION_PREFIX${mangaId.length}:$mangaId${chapterId.length}:$chapterId:$pageIndex"

    private fun spreadKey(mangaId: String, chapterId: String) =
        "${SPREAD_PREFIX}${mangaId.length}:$mangaId${chapterId.length}:$chapterId"

    private fun bookmarkKey(mangaId: String, chapterId: String) =
        "${BOOKMARK_PREFIX}${mangaId.length}:$mangaId${chapterId.length}:$chapterId"

    private companion object {
        const val BACKUP_FORMAT = "MangaFlowLibraryBackup"
        const val BACKUP_VERSION = 1
        const val PARTIAL_BACKUP_VERSION = 2
        const val MAX_BACKUP_BYTES = 8 * 1024 * 1024
        const val MAX_DECODED_CHAPTER_POSITIONS = 512
        const val MAX_INDEXED_BOOKS = 4
        const val MAX_INDEXED_CHAPTERS = 2048
        const val MAX_BACKUP_SOURCE_PACKAGES = 64
        const val SHELF_STATES_KEY = "shelf_states"
        const val FAVORITE_ADDED_TIMES_KEY = "favorite_added_times_v1"
        const val RESUME_TARGETS_KEY = "adopted_resume_targets_v1"
        const val PAGE_COLLECTIONS_KEY = "page_collections"
        const val READING_ACTIVITY_KEY = "reading_activity"
        const val MANGA_READER_PREFERENCES_KEY = "reader_preferences_by_manga"
        const val BOOKMARK_PREFIX = "reader_bookmarks:"
        const val SPREAD_PREFIX = "spread_singles:"
        const val CHAPTER_PROGRESS_PREFIX = "chapter_progress:"
        const val LONG_IMAGE_POSITION_PREFIX = "long_image_position:"
        const val LAN_READING_LEDGER_KEY = "lan_reading_ledger_v1"
    }
}

private fun ReadingProgress.chapterProgress(scrollViewportWidth: Int = 0) = ChapterProgress(pageIndex, pageCount, scrollOffset,
    chapterTitle.take(160), updatedAt, panelIndex, panelLayout,
    scrollViewportWidth = if (scrollOffset > 0) scrollViewportWidth.coerceAtLeast(0) else 0)

private fun ChapterProgress.toJson(): JSONObject = JSONObject().apply {
    put("pageIndex", pageIndex)
    put("pageCount", pageCount)
    put("scrollOffset", scrollOffset)
    if (scrollViewportWidth > 0) put("scrollViewportWidth", scrollViewportWidth)
    if (chapterTitle.isNotBlank()) put("chapterTitle", chapterTitle.take(160))
    if (updatedAt > 0L) put("updatedAt", updatedAt)
    if (panelIndex >= 0) { put("panelIndex", panelIndex); put("panelLayout", panelLayout) }
    legacyLongImageFraction?.let { put("legacyLongImageFraction", it.toDouble()) }
}

internal fun Manga.toJson(): JSONObject = JSONObject().apply {
    put("id", id)
    put("title", title)
    put("coverUrl", coverUrl)
    put("authors", JSONArray(authors))
    put("authorPaths", JSONObject(authorPaths))
    put("tagPaths", JSONObject(tagPaths))
    put("description", description)
    put("status", status)
    put("tags", JSONArray(tags))
    put("latestChapter", latestChapter)
    put("sourceUrl", sourceUrl)
    put("sourceUuid", sourceUuid)
    put("sourceId", sourceId)
    put("sourceMangaId", sourceMangaId)
    put("sourceName", sourceName)
    if (alternativeTitles.isNotEmpty()) put("alternativeTitles", JSONArray(alternativeTitles))
    if (authorAliases.isNotEmpty()) put("authorAliases", JSONArray(authorAliases))
    if (originals.isNotEmpty()) put("originals", JSONArray(originals.map { original -> JSONObject().apply {
        put("name", original.name)
        put("path", original.path)
        original.count?.takeIf { it >= 0 }?.let { put("count", it) }
    } }))
    if (clubs.isNotEmpty()) put("clubs", JSONArray(clubs))
    if (contentType.isNotBlank()) put("contentType", contentType)
    val identities = externalIds.filter { (key, value) ->
        key.isNotBlank() && key.length <= 80 && value.isNotBlank() && value.length <= 2048 &&
            value.none { it < ' ' || it == '\u007f' }
    }
    if (identities.isNotEmpty()) put("externalIds", JSONObject(identities))
}

internal fun readManga(json: JSONObject): Manga = Manga(
    id = json.getString("id"),
    title = json.getString("title"),
    coverUrl = json.optString("coverUrl"),
    authors = json.optJSONArray("authors").strings(),
    authorPaths = json.optJSONObject("authorPaths")?.let { paths ->
        paths.keys().asSequence().mapNotNull { key -> (paths.opt(key) as? String)?.let { key to it } }.toMap()
    }.orEmpty(),
    tagPaths = json.optJSONObject("tagPaths")?.let { paths ->
        paths.keys().asSequence().mapNotNull { key -> (paths.opt(key) as? String)?.let { key to it } }.toMap()
    }.orEmpty(),
    description = json.optString("description"),
    status = json.optString("status"),
    tags = json.optJSONArray("tags").strings(),
    latestChapter = json.optString("latestChapter"),
    sourceUrl = json.optString("sourceUrl"),
    sourceUuid = json.optString("sourceUuid"),
    sourceId = json.optString("sourceId").ifBlank {
        if (json.optString("sourceUrl") == DownloadStore.LOCAL_SOURCE_URL) "local"
        else if (SourceKeys.isEncoded(json.getString("id"))) SourceKeys.decodeManga(json.getString("id")).sourceId
        else "copy"
    },
    sourceMangaId = json.optString("sourceMangaId"),
    sourceName = json.optString("sourceName"),
    alternativeTitles = json.optJSONArray("alternativeTitles").strings().distinct(),
    authorAliases = json.optJSONArray("authorAliases").strings().distinct(),
    originals = json.optJSONArray("originals")?.let { rows ->
        (0 until rows.length()).mapNotNull { index ->
            val row = rows.optJSONObject(index) ?: return@mapNotNull null
            val name = (row.opt("name") as? String)?.trim()?.takeIf(String::isNotBlank)
                ?: return@mapNotNull null
            MangaTag(name, (row.opt("path") as? String).orEmpty(),
                row.opt("count")?.toString()?.toIntOrNull()?.takeIf { it >= 0 })
        }.distinctBy { it.name to it.path }
    }.orEmpty(),
    clubs = json.optJSONArray("clubs").strings().map(String::trim).filter(String::isNotBlank).distinct(),
    contentType = (json.opt("contentType") as? String).orEmpty(),
    externalIds = json.optJSONObject("externalIds")?.let { identities ->
        identities.keys().asSequence().mapNotNull { key ->
            (identities.opt(key) as? String)?.takeIf { value ->
                key.isNotBlank() && key.length <= 80 && value.isNotBlank() && value.length <= 2048 &&
                    value.none { it < ' ' || it == '\u007f' }
            }?.let { key to it }
        }.toMap()
    }.orEmpty(),
)

internal fun Chapter.toJson(): JSONObject = JSONObject().apply {
    put("id", id)
    put("title", title)
    put("index", index)
    put("group", group)
    put("logicalId", logicalId)
    put("sourceId", sourceId)
    put("sourceMangaId", sourceMangaId)
    put("sourceChapterId", sourceChapterId)
    put("variants", JSONArray(variants.map { variant -> JSONObject().apply {
        put("sourceId", variant.sourceId)
        put("sourceName", variant.sourceName)
        put("mangaId", variant.mangaId)
        put("chapterId", variant.chapterId)
        put("title", variant.title)
        put("language", variant.language)
        put("edition", variant.edition)
        put("scanlator", variant.scanlator)
        put("url", variant.url)
        variant.pageCount?.let { put("pageCount", it) }
    } }))
}

internal fun readChapter(json: JSONObject): Chapter = Chapter(
    id = json.getString("id"),
    title = json.getString("title"),
    index = json.optInt("index"),
    group = json.optString("group", "默认"),
    logicalId = json.optString("logicalId"),
    sourceId = json.optString("sourceId", "copy"),
    sourceMangaId = json.optString("sourceMangaId"),
    sourceChapterId = json.optString("sourceChapterId"),
    variants = json.optJSONArray("variants")?.let { array ->
        (0 until array.length()).map { i ->
            val variant = array.getJSONObject(i)
            ChapterVariant(variant.getString("sourceId"), variant.getString("sourceName"),
                variant.getString("mangaId"), variant.getString("chapterId"), variant.getString("title"),
                variant.optString("language", "简中"), variant.optString("edition", "连载版"),
                variant.optString("scanlator"), variant.optString("url"),
                variant.optInt("pageCount", -1).takeIf { it >= 0 })
        }
    }.orEmpty(),
)

internal fun Page.toJson(): JSONObject = JSONObject().apply {
    put("index", index)
    put("url", url)
    put("width", width)
    put("height", height)
    // Authorization and cookies never enter a manifest or exported reading backup.
    put("headers", JSONObject(headers.filterKeys { it.equals("User-Agent", true) || it.equals("Accept", true) }))
    if (headerSecretRef.isNotBlank()) put("headerSecretRef", headerSecretRef)
    if (headerSecretBinding.isNotBlank()) put("headerSecretBinding", headerSecretBinding)
    if (sourceImageToken.isNotEmpty()) put("sourceImageToken", sourceImageToken)
    if (sourceRevision.isNotEmpty()) put("sourceRevision", sourceRevision)
    if (sourceSessionEpoch.isNotEmpty()) put("sourceSessionEpoch", sourceSessionEpoch)
    if (transform.isNotEmpty()) put("transform", transform)
}

internal fun readPage(json: JSONObject): Page = Page(
    index = json.getInt("index"),
    url = json.getString("url"),
    width = json.optInt("width"),
    height = json.optInt("height"),
    headers = json.optJSONObject("headers")?.let { value -> value.keys().asSequence()
        .filter { it.equals("User-Agent", true) || it.equals("Accept", true) }
        .associateWith(value::getString) }.orEmpty(),
    headerSecretRef = json.optString("headerSecretRef").takeIf { it.matches(Regex("[a-f0-9]{64}")) }.orEmpty(),
    headerSecretBinding = json.optString("headerSecretBinding").takeIf { it.matches(Regex("[a-f0-9]{64}")) }.orEmpty(),
    sourceImageToken = json.optString("sourceImageToken").also {
        require(it.length <= 8192 && it.none(Char::isISOControl)) { "来源图片标识无效。" }
    },
    sourceRevision = json.optString("sourceRevision").also {
        require(it.isEmpty() || it.matches(Regex("[a-f0-9]{64}"))) { "来源图片版本无效。" }
    },
    sourceSessionEpoch = json.optString("sourceSessionEpoch").also {
        require(it.length <= 80 && it.none(Char::isISOControl)) { "来源图片会话版本无效。" }
    },
    transform = json.optString("transform").also { require(it in setOf("", "jm")) { "图片处理方式暂不兼容。" } },
)

private fun ReadingProgress.toJson(): JSONObject = JSONObject().apply {
    put("manga", manga.toJson())
    put("chapterId", chapterId)
    put("chapterTitle", chapterTitle)
    put("pageIndex", pageIndex)
    put("pageCount", pageCount)
    put("scrollOffset", scrollOffset)
    put("updatedAt", updatedAt)
    if (panelIndex >= 0) { put("panelIndex", panelIndex); put("panelLayout", panelLayout) }
}

private fun readProgress(json: JSONObject): ReadingProgress = ReadingProgress(
    manga = readManga(json.getJSONObject("manga")),
    chapterId = json.getString("chapterId"),
    chapterTitle = json.optString("chapterTitle"),
    pageIndex = json.optInt("pageIndex").coerceAtLeast(0),
    pageCount = json.optInt("pageCount").coerceAtLeast(0),
    scrollOffset = json.optInt("scrollOffset").coerceAtLeast(0),
    updatedAt = json.optLong("updatedAt"),
    panelIndex = json.optInt("panelIndex", -1).coerceIn(-1, 127),
    panelLayout = json.optString("panelLayout").take(160),
)

private fun JSONArray?.strings(): List<String> = if (this == null) emptyList()
else (0 until length()).mapNotNull { optString(it).takeIf(String::isNotBlank) }
