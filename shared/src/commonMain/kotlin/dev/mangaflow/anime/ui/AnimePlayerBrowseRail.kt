package dev.mangaflow.anime.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.*
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.mangaflow.anime.AnimeController
import dev.mangaflow.anime.AnimeSubject
import dev.mangaflow.anime.canonicalDoubanId
import dev.mangaflow.ui.DesktopVerticalScrollbar
import dev.mangaflow.ui.requestSearchFocus
import dev.mangaflow.ui.mangaFontFamily
import dev.mangaflow.enhancement.ui.mediaSettingsPage
import dev.mangaflow.typography.MangaFontScene
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.motion.motionInputGate
import dev.mangaflow.ui.motion.rememberKeyboardNavigation
import kotlinx.coroutines.CancellationException

/** One local presentation, so Workspace Back still understands a preview even without keyboard focus. */
internal class AnimePlayerBrowseVisit(val subjectId: String) {
    var previewId by mutableStateOf<String?>(null)
        private set
    var focusRevision by mutableIntStateOf(1)
        private set
    var returnId by mutableStateOf<String?>(null)
        private set

    fun preview(id: String) {
        returnId = null
        previewId = id
        focusRevision++
    }

    fun returnToResults(): Boolean {
        returnId = previewId ?: return false
        previewId = null
        focusRevision++
        return true
    }

    fun focusSearch() {
        returnId = null
        previewId = null
        focusRevision++
    }
}

/** A dedicated catalogue visit. Selecting a row never opens an active anime detail or a player. */
@Composable
internal fun AnimePlayerBrowseRail(
    controller: AnimeController,
    visit: AnimePlayerBrowseVisit,
    active: Boolean,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val catalogue = remember(controller, scope) { controller.newPlaybackCatalogueSearch(scope) }
    val search by catalogue.state.collectAsStateWithLifecycle()
    val isActive by rememberUpdatedState(active)
    var draft by remember { mutableStateOf("") }
    val previewId = visit.previewId
    val term = draft.trim()
    val ownsResults = term.isNotEmpty() && search.query == term
    val rows = remember(ownsResults, search.index.displayedItems) {
        if (ownsResults) search.index.displayedItems.filter { it.canonicalDoubanId() != null }.distinctBy { it.id }
        else emptyList()
    }
    val preview = previewId?.let { id -> rows.firstOrNull { it.id == id } }
    val input = remember { AnimeSearchInput(draft) }
    val previewFocus = remember { FocusRequester() }
    val rowFocus = remember { FocusRequester() }
    val keyboardNavigation = rememberKeyboardNavigation()
    var escapePressed by remember(active) { mutableStateOf(false) }
    var focusTargetPlaced by remember(preview?.id) { mutableStateOf(false) }
    var appliedFocus by remember { mutableIntStateOf(0) }
    val resultsList = rememberLazyListState()
    val draftList = rememberLazyListState()
    val list = if (ownsResults) resultsList else draftList

    LaunchedEffect(catalogue) { catalogue.observeRoutes() }
    LaunchedEffect(previewId, preview?.id) {
        if (previewId != null && preview == null && visit.previewId == previewId) visit.returnToResults()
    }
    val focusRevision = visit.focusRevision
    val returnId = visit.returnId.takeIf { focusRevision != appliedFocus && ownsResults }
    LaunchedEffect(focusRevision, active, focusTargetPlaced, preview?.id, returnId) {
        if (!active || !focusTargetPlaced || focusRevision == appliedFocus || preview?.id != visit.previewId) {
            return@LaunchedEffect
        }
        fun current() = isActive && visit.focusRevision == focusRevision && visit.previewId == preview?.id
        if (returnId != null && keyboardNavigation()) {
            val index = rows.indexOfFirst { it.id == returnId }
            if (index >= 0 && !resultsList.isScrollInProgress) {
                if (resultsList.layoutInfo.visibleItemsInfo.none { it.key == returnId }) resultsList.scrollToItem(index + 1)
                if (rowFocus.requestSearchFocus { current() && keyboardNavigation() }) {
                    appliedFocus = focusRevision
                    return@LaunchedEffect
                }
            }
        }
        val target = if (preview == null) input.field else previewFocus
        if (target.requestSearchFocus(::current)) appliedFocus = focusRevision
    }

    fun ownsLiveResults() = isActive && draft.trim() == term && term.isNotEmpty() &&
        catalogue.state.value.query == term
    fun submit() {
        if (!isActive || draft.isBlank() || input.composing) return
        if (catalogue.state.value.query != draft.trim()) resultsList.requestScrollToItem(0)
        catalogue.submit(draft)
    }

    Column(modifier.motionInputGate(active).onPreviewKeyEvent { event ->
        if (!isActive || event.key != Key.Escape) false
        else if (event.type == KeyEventType.KeyDown) {
            escapePressed = !input.composing
            escapePressed
        } else if (event.type == KeyEventType.KeyUp && escapePressed) {
            escapePressed = false
            if (!input.composing && !visit.returnToResults()) onClose()
            true
        } else false
    }.semantics { paneTitle = "边看边逛" }.padding(horizontal = 12.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
            if (preview != null) MotionIconButton(onClick = { visit.returnToResults() }, enabled = active,
                modifier = Modifier.size(40.dp).focusRequester(previewFocus).onPlaced { focusTargetPlaced = true },
                tooltip = "返回搜索结果") {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, "返回搜索结果", Modifier.size(19.dp))
            }
            Column(Modifier.weight(1f)) {
                Text("边看边逛", style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
                AnimeQuietLabel("番剧目录 · 豆瓣")
            }
            MotionIconButton(onClick = onClose, enabled = active, modifier = Modifier.size(42.dp), tooltip = "收起边看边逛") {
                Icon(Icons.Outlined.Close, "收起边看边逛", Modifier.size(19.dp))
            }
        }
        if (preview == null) {
            AnimeSearchField(draft, { draft = it }, placeholder = "搜索番剧", input = input,
                enabled = active, onSubmit = ::submit, emptyHint = "作品名或别名",
                inputModifier = Modifier.onPlaced { focusTargetPlaced = true })
            MotionTextButton(onClick = ::submit, enabled = active && term.isNotEmpty() && !input.composing,
                modifier = Modifier.align(Alignment.End).heightIn(min = 40.dp)) { Text("查找") }
        }
        Box(Modifier.weight(1f).fillMaxWidth().mediaSettingsPage(preview?.id ?: Unit, true)) {
            if (preview != null) key(term, preview.id) {
                // Search rows carry partial metadata. A preview belongs only to this visit, and
                // must never replace the watched work, its catalogue or its discussion context.
                var extra by remember { mutableStateOf<AnimeSubject?>(null) }
                var loading by remember { mutableStateOf(true) }
                var error by remember { mutableStateOf<String?>(null) }
                var revision by remember { mutableIntStateOf(0) }
                var completed by remember { mutableIntStateOf(-1) }
                LaunchedEffect(controller, active, revision) {
                    if (!active || completed == revision || !ownsLiveResults()) return@LaunchedEffect
                    fun current() = ownsLiveResults() && visit.previewId == preview.id &&
                        catalogue.state.value.index.displayedItems.any { it.id == preview.id }
                    loading = true
                    error = null
                    try {
                        val detail = controller.readPlaybackPreview(preview, forceRefresh = revision > 0)
                        if (!current()) return@LaunchedEffect
                        check(detail.id == preview.id && detail.canonicalDoubanId() == preview.canonicalDoubanId()) {
                            "资料已更新，请重新查看。"
                        }
                        extra = detail
                        completed = revision
                    } catch (cancel: CancellationException) {
                        throw cancel
                    } catch (failure: Exception) {
                        if (current()) {
                            error = failure.message ?: "作品资料暂未载入。"
                            completed = revision
                        }
                    } finally {
                        loading = false
                    }
                }
                val work = extra ?: preview
                val synopsis = remember(work.description, preview.description) { animeSynopsisText(work, preview) }
                LazyColumn(Modifier.fillMaxSize(), userScrollEnabled = active,
                    contentPadding = PaddingValues(top = 10.dp, end = 6.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    item {
                        Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            AnimePoster(work, Modifier.size(78.dp, 112.dp))
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                Text(work.title, style = MaterialTheme.typography.titleMedium,
                                    fontFamily = mangaFontFamily(MangaFontScene.WORK_TITLE),
                                    maxLines = 4, overflow = TextOverflow.Ellipsis)
                                work.originalTitle.takeIf { it.isNotBlank() && it != work.title }?.let { AnimeQuietLabel(it) }
                                playbackCatalogueFacts(work).takeIf(String::isNotBlank)?.let { AnimeQuietLabel(it) }
                            }
                        }
                    }
                    if (synopsis.text.isNotBlank()) item(key = "synopsis") {
                        Text(synopsis.heading, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall)
                        Text(synopsis.text, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodyMedium)
                    }
                    item(key = "synopsis-status") {
                        when {
                            loading && synopsis.text.isBlank() -> AnimeDiscoveryLoading("正在读取简介")
                            error != null -> AnimeDiscoveryInlineStatus(
                                if (synopsis.text.isBlank()) "简介暂未载入" else "资料更新失败",
                                retry = if (active) ({ revision++ }) else null, detail = error)
                            !loading && synopsis.text.isBlank() -> AnimeDiscoveryInlineStatus("当前资料没有提供简介",
                                retry = if (active) ({ revision++ }) else null, retryLabel = "刷新", showIssue = false)
                            else -> Unit
                        }
                    }
                }
            } else {
                val artwork = rememberDiscoveryArtwork(active && ownsResults, list)
                LazyColumn(Modifier.fillMaxSize().animeSearchResults(input, active), state = list, userScrollEnabled = active,
                    contentPadding = PaddingValues(top = 4.dp, end = 6.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    if (!ownsResults) item(key = "catalogue-draft") {
                        val previous = search.query
                        if (previous.isNotBlank()) MotionTextButton(onClick = {
                            if (isActive && catalogue.state.value.query == previous) draft = previous
                        }, enabled = active) {
                            Text("返回「$previous」的结果", maxLines = 2, overflow = TextOverflow.Ellipsis)
                        } else AnimeQuietLabel("输入作品名查找，不会中断播放。", Modifier.padding(vertical = 8.dp))
                    } else {
                        val index = search.index
                        item(key = "catalogue-status") {
                            val status = when {
                                index.loading && index.restartRequired -> "正在从第一页查找"
                                index.loading && index.page > 0 -> "正在加载更多"
                                index.loading && index.fromCache -> "已显示缓存，正在更新"
                                index.loading -> "正在查找番剧"
                                index.restartRequired -> "搜索分页已过期"
                                index.error != null && index.fromCache -> "更新失败，已保留缓存"
                                index.error != null -> "目录未能完成查找"
                                rows.isEmpty() && index.hasMore -> "本页暂无匹配"
                                rows.isEmpty() && index.fromCache -> "缓存中暂无匹配"
                                rows.isEmpty() -> "未找到匹配作品。试试原名或别名。"
                                index.fromCache -> "已显示 ${rows.size} 部 · 含缓存"
                                else -> "已显示 ${rows.size} 部"
                            }
                            val retryEmpty = rows.isEmpty() && index.fromCache && !index.loading && !index.hasMore
                            AnimeDiscoveryInlineStatus(status, detail = index.error,
                                retryLabel = if (retryEmpty || index.restartRequired) "重新查找" else "重试",
                                showIssue = index.error != null,
                                retry = if (!active || index.error == null && !retryEmpty) null else ({
                                    if (ownsLiveResults() && catalogue.state.value.index === index) {
                                        if (retryEmpty) catalogue.submit(term) else catalogue.retry()
                                    }
                                }))
                        }
                        items(rows, key = { it.id }, contentType = { "catalogue-result" }) { row ->
                            AnimeSearchWorkRow(row, playbackCatalogueFacts(row),
                                row.originalTitle.takeIf { it.isNotBlank() && it != row.title }, emptyList(),
                                active, onOpen = {
                                    if (ownsLiveResults() && catalogue.state.value.index.displayedItems.any { it == row }) {
                                        visit.preview(row.id)
                                    }
                                }, openLabel = "查看作品资料，不切换播放", matchedQuery = term, loadArtwork = artwork.shows(row.id),
                                modifier = if (row.id == returnId) Modifier.focusRequester(rowFocus) else Modifier)
                        }
                        if (search.index.canLoadMore || search.index.loading && search.index.page > 0) item(key = "catalogue-more") {
                            if (search.index.loading) AnimeQuietLabel("正在加载更多", Modifier.padding(vertical = 10.dp))
                            else MotionTextButton(onClick = { if (ownsLiveResults()) catalogue.loadMore() }, enabled = active) {
                                Text("更多结果")
                            }
                        }
                    }
                }
                DesktopVerticalScrollbar(list, Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(5.dp))
            }
        }
    }
}

private fun playbackCatalogueFacts(subject: AnimeSubject): String =
    listOfNotNull(subject.year?.toString(), subject.episodeCount?.takeIf { it > 0 }?.let { "$it 集" })
        .joinToString(" · ")
