package dev.mangaflow

import dev.mangaflow.data.*
import dev.mangaflow.experience.ContentCacheKind
import dev.mangaflow.platform.wallTimeMillis
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SiteRankingsState(
    val selection: SiteRankingSelection = SiteRankingSelection(),
    val entries: List<SiteRankingEntry> = emptyList(),
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    val loadingMore: Boolean = false,
    val hasMore: Boolean = false,
    val page: Int = 0,
    val fetchedAt: Long = 0,
    val error: String? = null,
    val linkedIds: Set<String> = emptySet(),
    val failedPage: Int? = null,
    val restoringSelection: Boolean = false,
    val preferenceError: String? = null,
)
data class RankedReadingSource(val manga: Manga, val verified: Boolean, val relevant: Boolean = true)
data class RankedSourcePreview(val selected: Manga, val canonical: Manga, val request: Long)

/** Session positions live in the existing save-state owner; each query owns its complete snapshot. */
class SiteRankingsController(
    val repository: SiteRankingsRepository,
    private val scope: CoroutineScope,
) {
    private val mutable = MutableStateFlow(SiteRankingsState(restoringSelection = true))
    val state = mutable.asStateFlow()
    private val snapshots = LinkedHashMap<String, SiteRankingsState>()
    private val selections = mutableMapOf<RankingSite, SiteRankingSelection>()
    private val readingLinks = mutableMapOf<String, Manga>()
    private var checkedEntries: List<SiteRankingEntry>? = null
    private var editsDuringLinkRead: MutableSet<String>? = null
    fun cachedLink(work: SiteRankedWork): Manga? = readingLinks[work.key]?.takeIf { repository.acceptsSource(work, it) }
    private var request = 0L
    private var job: Job? = null
    private var visible = false

    private var restored = false
    private var selectionChanges = 0L
    private var preferenceWrite: Job? = null

    init {
        scope.launch {
            val saved = try { repository.readViewState() }
            catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { null }
            if (selectionChanges == 0L && saved != null) {
                selections.putAll(saved.perSite)
                mutable.value = SiteRankingsState(saved.selected)
            }
            restored = true
            mutable.update { it.copy(restoringSelection = false) }
            // A user selection already started its own request while preferences were loading.
            if (visible && selectionChanges == 0L) load()
        }
    }

    private fun persistSelection(selection: SiteRankingSelection) {
        preferenceWrite?.cancel()
        val saved = SiteRankingViewState(selection, selections.toMap() + (selection.site to selection))
        preferenceWrite = scope.launch {
            try {
                repository.writeViewState(saved)
                mutable.update { if (it.selection == selection) it.copy(preferenceError = null) else it }
            } catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) {
                mutable.update { if (it.selection == selection)
                    it.copy(preferenceError = "当前选择尚未保存，重启后可能恢复上次选择。") else it }
            }
        }
    }

    fun setVisible(value: Boolean) {
        if (visible == value) return
        visible = value
        if (!value) {
            request++
            job?.cancel()
            mutable.update { it.copy(refreshing = false, loadingMore = false) }
        } else if (restored) load()
    }

    fun selectSite(site: RankingSite) {
        val selection = selections[site] ?: SiteRankingSelection(site, SiteRankingKind.SCORE, site.scopes.first())
        select(selection)
    }
    fun selectKind(kind: SiteRankingKind) = select(mutable.value.selection.copy(kind = kind).normalized())
    fun selectScope(value: SiteRankingScope) = select(mutable.value.selection.copy(scope = value).normalized())
    fun applySelection(selection: SiteRankingSelection) = select(selection.normalized())

    private fun select(selection: SiteRankingSelection) {
        if (!selection.valid() || selection == mutable.value.selection) return
        selectionChanges++
        restored = true
        val old = mutable.value
        if (!repository.contentCachePolicy().enabled) snapshots.clear()
        if (repository.contentCachePolicy().enabled && old.entries.isNotEmpty() && old.entries.size <= 600)
            snapshots[old.selection.key] = old.copy(loading = false, refreshing = false, loadingMore = false, error = null)
        while (snapshots.size > 12) snapshots.remove(snapshots.keys.first())
        selections[selection.site] = selection
        request++
        job?.cancel()
        mutable.value = snapshots[selection.key]?.takeIf {
            val policy = repository.contentCachePolicy()
            policy.enabled && wallTimeMillis() - it.fetchedAt in 0L..policy.retentionMillis
        } ?: SiteRankingsState(selection)
        persistSelection(selection)
        if (visible) load()
    }

    fun refresh() {
        val current = mutable.value
        if (!current.loading && !current.refreshing && !current.loadingMore) load(force = true)
    }
    fun retry() {
        if ((mutable.value.failedPage ?: 0) > 0) more() else refresh()
    }

    private fun isFresh(state: SiteRankingsState): Boolean {
        if (state.entries.isEmpty() || state.error != null || state.failedPage != null || state.fetchedAt <= 0L) return false
        val policy = repository.contentCachePolicy()
        val ttl = minOf(policy.freshMillis(ContentCacheKind.RANKING), policy.retentionMillis)
        return wallTimeMillis() - state.fetchedAt in 0L until ttl
    }

    private fun load(force: Boolean = false) {
        if (!visible || !restored) return
        val token = ++request
        job?.cancel()
        val current = mutable.value
        val selected = current.selection
        val reuse = !force && isFresh(current)
        mutable.update { it.copy(loading = it.entries.isEmpty(), refreshing = !reuse && it.entries.isNotEmpty(), error = null) }
        job = scope.launch {
            try {
                if (reuse) {
                    if (checkedEntries !== current.entries) publishLinks(token, current.entries)
                    return@launch
                }
                val epoch = repository.cacheGeneration()
                if (mutable.value.entries.isEmpty()) {
                    val cached = repository.readCache(selected)
                    if (token != request) return@launch
                    if (cached != null) {
                        val restored = SiteRankingsState(selected, cached.entries, loading = false,
                            hasMore = cached.hasMore, page = cached.page, fetchedAt = cached.fetchedAt,
                            preferenceError = mutable.value.preferenceError)
                        val fresh = !force && isFresh(restored)
                        mutable.value = restored.copy(refreshing = !fresh)
                        if (fresh) {
                            publishLinks(token, cached.entries)
                            return@launch
                        }
                    }
                }
                val displayed = mutable.value.entries
                // Local identity checks can run beside page zero. Only the exact displayed list
                // may publish those links if the network wins the race or selection changes.
                val hydration = if (displayed.isNotEmpty() && checkedEntries !== displayed)
                    launch { publishLinks(token, displayed) } else null
                // Replace a refresh only after its entire retained page range has arrived.
                val lastPage = mutable.value.page.takeIf { mutable.value.entries.isNotEmpty() } ?: 0
                val rows = mutableListOf<SiteRankingEntry>()
                var hasMore = true
                var receivedPage = 0
                for (page in 0..lastPage) {
                    if (!hasMore) break
                    val result = repository.page(selected, page)
                    if (token != request) return@launch
                    rows.addAll(result.entries)
                    hasMore = result.hasMore
                    receivedPage = page
                }
                val unique = withContext(Dispatchers.Default) { rows.distinctBy { it.work.key } }
                if (token != request) return@launch
                hydration?.cancel()
                val snapshot = SiteRankingSnapshot(selected, unique, receivedPage, hasMore, wallTimeMillis())
                mutable.value = SiteRankingsState(selected, snapshot.entries, loading = false,
                    hasMore = hasMore, page = receivedPage, fetchedAt = snapshot.fetchedAt,
                    preferenceError = mutable.value.preferenceError)
                launch { save(snapshot, epoch) }
                publishLinks(token, snapshot.entries)
            } catch (cancel: CancellationException) { throw cancel }
            catch (failure: Exception) {
                if (token == request) mutable.update {
                    it.copy(loading = false, refreshing = false, error = failure.message ?: "榜单暂时无法读取，请重试。", failedPage = 0)
                }
            }
        }
    }

    fun more() {
        val current = mutable.value
        if (!visible || current.loading || current.refreshing || current.loadingMore || !current.hasMore) return
        val token = ++request
        job?.cancel()
        mutable.update { it.copy(loadingMore = true, error = null) }
        job = scope.launch {
            try {
                val epoch = repository.cacheGeneration()
                val result = repository.page(current.selection, current.page + 1)
                if (token != request) return@launch
                val unique = withContext(Dispatchers.Default) {
                    (current.entries + result.entries).distinctBy { it.work.key }
                }
                if (token != request) return@launch
                val snapshot = SiteRankingSnapshot(current.selection, unique,
                    current.page + 1, result.hasMore, current.fetchedAt)
                mutable.update { it.copy(entries = snapshot.entries, page = snapshot.page,
                    hasMore = result.hasMore, loadingMore = false, error = null, failedPage = null) }
                launch { save(snapshot, epoch) }
                publishLinks(token, snapshot.entries, previous = current.entries)
            } catch (cancel: CancellationException) { throw cancel }
            catch (failure: Exception) {
                if (token == request) mutable.update { it.copy(loadingMore = false,
                    error = failure.message ?: "下一页暂时无法读取，请重试。", failedPage = current.page + 1) }
            }
        }
    }

    fun recordLink(work: SiteRankedWork, manga: Manga) {
        if (!repository.acceptsSource(work, manga)) return
        editsDuringLinkRead?.add(work.key)
        readingLinks[work.key] = manga
        mutable.update { it.copy(linkedIds = it.linkedIds + work.key) }
        snapshots.toMap().forEach { (key, snapshot) ->
            snapshots[key] = snapshot.copy(linkedIds = snapshot.linkedIds + work.key)
        }
    }

    fun forgetLink(work: SiteRankedWork) {
        editsDuringLinkRead?.add(work.key)
        readingLinks.remove(work.key)
        mutable.update { it.copy(linkedIds = it.linkedIds - work.key) }
        snapshots.toMap().forEach { (key, snapshot) ->
            snapshots[key] = snapshot.copy(linkedIds = snapshot.linkedIds - work.key)
        }
    }

    private suspend fun publishLinks(token: Long, rows: List<SiteRankingEntry>, previous: List<SiteRankingEntry>? = null) {
        // An append keeps its exact preceding rows. If their read was cancelled, hydrate the full range.
        val prefix = previous?.takeIf { it === checkedEntries }?.size
        val changed = if (prefix == null) rows else rows.subList(prefix, rows.size)
        val edits = mutableSetOf<String>()
        editsDuringLinkRead = edits
        try {
            val links = repository.linkedEntries(changed)
            if (token != request || mutable.value.entries !== rows) return
            val visible = if (prefix == null) mutableSetOf<String>() else mutable.value.linkedIds.toMutableSet()
            for (row in changed) {
                val key = row.work.key
                if (key !in edits) {
                    val manga = links[key]
                    if (manga == null) readingLinks.remove(key) else readingLinks[key] = manga
                }
                if (key in readingLinks) visible.add(key) else visible.remove(key)
            }
            checkedEntries = rows
            mutable.update { it.copy(linkedIds = visible) }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            // A failed optional local link lookup never discards or cancels the native ranking.
        } finally {
            if (editsDuringLinkRead === edits) editsDuringLinkRead = null
        }
    }

    private suspend fun save(snapshot: SiteRankingSnapshot, epoch: Long) {
        try { repository.writeCache(snapshot, epoch) }
        catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) { /* A disposable cache write cannot hide a successful native list. */ }
    }

    suspend fun clearCache() {
        request++
        job?.cancel()
        checkedEntries = null
        repository.clearCache()
        snapshots.clear()
        mutable.value = SiteRankingsState(mutable.value.selection)
        if (visible) load()
    }
}
