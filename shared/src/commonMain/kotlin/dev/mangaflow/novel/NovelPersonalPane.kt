package dev.mangaflow.novel

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.FileOpen
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.rememberHazeState
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.ui.CollectionTabs
import dev.mangaflow.ui.ActionMenuEntry
import dev.mangaflow.ui.dismissSearchKeyboardOnScroll
import dev.mangaflow.ui.EmptyMessage
import dev.mangaflow.ui.KeepSearchSceneStable
import dev.mangaflow.ui.LocalMangaWindow
import dev.mangaflow.ui.MangaLayout
import dev.mangaflow.ui.QuietLoading
import dev.mangaflow.ui.ReadingQueryField
import dev.mangaflow.ui.glass.mangaHazeSource
import dev.mangaflow.ui.motion.GlyphMotion
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.motionInputGate
import dev.mangaflow.ui.motion.motionPress
import dev.mangaflow.ui.motion.rememberKeyboardNavigation
import dev.mangaflow.ui.motion.sceneArrival
import dev.mangaflow.ui.readingTerms
import dev.mangaflow.ui.screenFitSceneInsets
import dev.mangaflow.ui.tryAttachedFocus
import kotlinx.coroutines.ensureActive

@Composable
internal fun NovelPersonalPane(
    navigationVisible: Boolean,
    tab: NovelTab,
    onTab: (NovelTab) -> Unit,
    query: String?,
    historyBook: String?,
    collectionQuery: String?,
    onHistoryBook: (String?) -> Unit,
    onQuery: (String?) -> Unit,
    onFind: () -> Unit,
    focusRequest: Int,
    active: Boolean,
    navigation: @Composable () -> Unit,
    library: NovelLibraryState,
    libraryReady: Boolean,
    shelfIndex: NovelShelfIndex?,
    batch: NovelShelfBatch?,
    onBatch: (NovelShelfBatch?) -> Unit,
    resumableBooks: Map<NovelBookKey, NovelCheckpoint>,
    downloads: Map<NovelChapterKey, NovelDownloadJob>,
    transfersLoading: Boolean,
    transferNotice: String?,
    onOpenTools: () -> Unit,
    onDiscover: () -> Unit,
    localSourceId: String,
    sourceLabel: (String) -> String,
    onImport: () -> Unit,
    imports: NovelImportQueue,
    onRepairLocal: (String) -> Unit,
    onRestoreShelf: (NovelBook) -> Unit,
    following: Map<NovelBookKey, NovelFollowResult>,
    onCheckFollowing: () -> Unit,
    onRetryFollowing: (Map<NovelBookKey, NovelFollowResult>) -> Unit,
    onOpenBookmark: (NovelBookmark) -> Unit,
    onRemoveBookmark: suspend (NovelBookmark) -> Unit,
    onOpenChapterHistory: (NovelCheckpoint) -> Unit,
    onOpenBook: (NovelBook) -> Unit,
    onResume: (NovelCheckpoint) -> Unit,
    onOpenDownload: (NovelDownload, NovelCheckpoint?) -> Unit,
    onRemoveDownload: (NovelOfflineRemoval) -> Unit,
    onInspectDownloads: NovelArchiveInspector,
    onRepairDownloads: (List<NovelDownload>) -> Unit,
    onRemoveHistory: (NovelHistorySelection) -> Unit,
    onChangeDownloads: NovelDownloadAction,
    onRestartDownloads: () -> Unit,
) {
    val contentLimit = when (tab) {
        NovelTab.SHELF -> MangaLayout.DesktopWorkspaceWidth
        NovelTab.DOWNLOADS -> MangaLayout.DetailWidth
        else -> if (historyBook != null) MangaLayout.BrowseWidth else MangaLayout.ListWidth
    }
    val inset = MangaLayout.sidePadding(LocalMangaWindow.current.width)
    val backdrop = rememberHazeState()
    val arrival = rememberNovelArrival(tab, active)
    val terms = remember(query) { readingTerms(query.orEmpty()) }
    val hasUpdates = remember(library.following, localSourceId) { library.following.any { it.sourceId != localSourceId } }
    val checking = remember(following, library.following) { following.any { it.key in library.following && it.value.checking } }
    val importVisible = platformKind != PlatformKind.IOS && (tab == NovelTab.SHELF || tab == NovelTab.DOWNLOADS)
    val canImport = importVisible && active && !imports.busy && libraryReady && !library.readUnavailable
    val clear = { onQuery(null) }
    val findButton = remember(tab, historyBook) { FocusRequester() }
    val keyboard = rememberKeyboardNavigation()
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    var wasFinding by remember(active, tab, historyBook) { mutableStateOf(false) }
    LaunchedEffect(active, query != null, windowFocused, findButton) {
        if (!active || !windowFocused) return@LaunchedEffect
        if (query != null) wasFinding = true
        else if (wasFinding) {
            wasFinding = false
            withFrameNanos { }
            if (keyboard()) findButton.tryAttachedFocus()
        }
    }
    KeepSearchSceneStable(active && query != null)
    NovelPersonalLayout(active, query != null) { compactFind, smallTools ->
        val foldTools = tab == NovelTab.SHELF && smallTools && (hasUpdates || importVisible)
        val canCheck = active && !checking && libraryReady && !library.readUnavailable
        if (!compactFind && batch == null) NovelWorkspaceHeader(tab, onTab, navigation, navigationVisible = navigationVisible,
            modifier = Modifier.motionInputGate(active),
            toolsWidth = (if (importVisible && !foldTools) 44.dp else 0.dp) + when {
                tab != NovelTab.SHELF -> 0.dp
                !hasUpdates || foldTools -> 44.dp
                else -> 88.dp
            },
            backdrop = backdrop, actions = {
                if (importVisible && !foldTools) MotionIconButton(onClick = onImport, enabled = canImport, modifier = Modifier.size(44.dp),
                    tooltip = "从本机或网盘导入小说") {
                    Icon(Icons.Outlined.FileOpen, "从本机或网盘导入 TXT、EPUB")
                }
                if (tab == NovelTab.SHELF && hasUpdates && !foldTools) MotionIconButton(onClick = onCheckFollowing,
                    enabled = canCheck,
                    modifier = Modifier.size(44.dp), tooltip = "联网检查全部追更", glyphMotion = GlyphMotion.Rotate) {
                    Icon(Icons.Outlined.Refresh, if (checking) "正在检查追更" else "联网检查全部追更")
                }
                if (tab == NovelTab.SHELF) {
                    val trigger = remember { FocusRequester() }
                    var expanded by remember(foldTools, active) { mutableStateOf(false) }
                    Box(Modifier.focusRequester(trigger)) {
                        MotionIconButton(onClick = { if (foldTools) expanded = true else onOpenTools() },
                            modifier = Modifier.size(44.dp), enabled = active, tooltip = "轻小说书架工具") {
                            Icon(Icons.Outlined.MoreVert, "轻小说书架工具")
                        }
                        if (foldTools) NovelActionMenu(trigger, expanded, active, buildList {
                            if (importVisible) add(ActionMenuEntry("从本机或网盘导入", canImport,
                                icon = Icons.Outlined.FileOpen, onClick = onImport))
                            if (hasUpdates) add(ActionMenuEntry(if (checking) "正在检查追更" else "联网检查全部追更",
                                canCheck, icon = Icons.Outlined.Refresh, onClick = onCheckFollowing))
                            add(ActionMenuEntry("统计、同步与账号", onClick = onOpenTools))
                        }, { expanded = false }, backdrop = backdrop)
                    }
                }
            }, searchAction = {
                val searchLabel = if (query == null) "查找${tab.label}" else "关闭查找"
                MotionIconButton(onClick = { if (query == null) onFind() else clear() },
                    modifier = Modifier.size(44.dp).focusRequester(findButton), tooltip = searchLabel,
                    glyphMotion = if (query == null) GlyphMotion.Search else GlyphMotion.Lift) {
                    Icon(if (query == null) Icons.Outlined.Search else Icons.Outlined.Close, searchLabel)
                }
            })
        // The field can leave composition while a single book owns search. A
        // restored collection query must not replay its original focus request.
        var appliedFocus by rememberSaveable { mutableIntStateOf(0) }
        if (query != null && batch == null) key(historyBook) {
            val requester = remember { FocusRequester() }
            val canFocus = active && LocalWindowInfo.current.isWindowFocused
            LaunchedEffect(focusRequest, canFocus) {
                if (!canFocus || focusRequest == 0 || appliedFocus == focusRequest) return@LaunchedEffect
                repeat(2) {
                    withFrameNanos { }
                    if (requester.tryAttachedFocus()) {
                        appliedFocus = focusRequest
                        return@LaunchedEffect
                    }
                }
            }
            // Do not remount the IME field as the available height changes.
            // In landscape the close action replaces the two navigation rows.
            Row(Modifier.widthIn(max = contentLimit).fillMaxWidth().padding(horizontal = inset),
                verticalAlignment = Alignment.CenterVertically) {
                ReadingQueryField(query, { onQuery(it) }, when {
                    historyBook != null -> "查找本书的卷章或书签"
                    compactFind -> "查找${tab.label}中的作品"
                    tab == NovelTab.SHELF -> "查找书名、别名、作者或续读卷章"
                    else -> "查找书名、别名、作者、来源或章节"
                }, requester, Modifier.weight(1f), active)
                if (compactFind) MotionIconButton(clear, Modifier.size(44.dp), enabled = active, tooltip = "关闭查找") {
                    Icon(Icons.Outlined.Close, "关闭查找")
                }
            }
        }
        if (batch == null && (tab == NovelTab.SHELF || tab == NovelTab.DOWNLOADS) && (!compactFind || imports.busy)) {
            NovelImportStrip(imports, active, library, onOpenBook,
                Modifier.widthIn(max = contentLimit).fillMaxWidth().padding(horizontal = inset))
        }
        val content = rememberSaveableStateHolder()
        Box(Modifier.weight(1f).widthIn(max = contentLimit).fillMaxWidth().mangaHazeSource(backdrop)
            .sceneArrival(arrival, 2), contentAlignment = Alignment.Center) {
            if (!libraryReady || tab == NovelTab.SHELF && shelfIndex == null) QuietLoading("正在读取轻小说记录")
            else if (library.readUnavailable) NovelCollectionEmpty("小说记录读取失败", "本机保存的记录保留在原处。")
            else content.SaveableStateProvider(tab.name) {
                when {
                    tab == NovelTab.SHELF && shelfIndex != null ->
                        NovelShelf(library, shelfIndex, resumableBooks, following, localSourceId, batch, onBatch,
                            sourceLabel, terms, inset, backdrop, active, clear, onImport, canImport,
                            imports.revision.takeUnless { imports.running },
                            onOpenBook, onResume, onRetryFollowing, onRepairLocal.takeIf { canImport }, onDiscover)
                    tab == NovelTab.HISTORY -> NovelHistory(library, resumableBooks, sourceLabel, terms, inset,
                        clear, onOpenBook, onOpenBookmark, onOpenChapterHistory, onResume, onRemoveHistory,
                        onRemoveBookmark, historyBook, onHistoryBook, collectionQuery, active, backdrop)
                    tab == NovelTab.DOWNLOADS -> NovelOfflinePane(library.downloads, library.damaged, downloads, transfersLoading,
                        transferNotice, resumableBooks, library.chapterProgress, sourceLabel, terms, inset, clear, onOpenBook,
                        onResume, onOpenDownload, onRemoveDownload, onInspectDownloads, onRepairDownloads,
                        onChangeDownloads, onRestartDownloads, backdrop, active, imports.revision,
                        library.saved, onRestoreShelf, onRepairLocal.takeIf { canImport })
                }
            }
        }
    }
}

@Composable
private fun NovelPersonalLayout(
    active: Boolean, finding: Boolean, content: @Composable ColumnScope.(compact: Boolean, smallTools: Boolean) -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(screenFitSceneInsets()).imePadding()
        .dismissSearchKeyboardOnScroll(active && finding)) {
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val compact = finding && maxHeight < 408.dp * scale
        val smallTools = maxWidth < 286.dp || maxHeight < 456.dp * scale && maxWidth < 380.dp * scale
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) { content(compact, smallTools) }
    }
}

/** Filters are local to this collection. Keep navigation and its keyboard focus above them. */
@Composable
internal fun NovelCollectionBar(
    labels: List<String>, selected: Int, onSelect: (Int) -> Unit, inset: Dp,
    counts: List<Int>? = null, enabled: Boolean = true, unit: String = "本",
    descriptions: List<String> = labels,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Row(Modifier.fillMaxWidth().padding(horizontal = inset), verticalAlignment = Alignment.CenterVertically) {
        CollectionTabs(labels, selected, onSelect, Modifier.weight(1f),
            counts = counts, enabled = enabled, unit = unit, descriptions = descriptions)
        actions()
    }
}

@Composable
internal fun Modifier.novelAction(label: String, onClick: () -> Unit): Modifier {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val hovered by interaction.collectIsHoveredAsState()
    val colors = MaterialTheme.colorScheme
    return background(when {
        focused -> colors.primary.copy(alpha = .12f)
        hovered -> colors.onSurface.copy(alpha = .055f)
        else -> Color.Transparent
    }, RoundedCornerShape(12.dp))
        .clickable(interactionSource = interaction, indication = null, role = Role.Button,
            onClickLabel = label, onClick = onClick)
        .motionPress(interaction, pressedScale = .986f)
}

internal fun NovelBook.searchFields(source: String, chapter: NovelChapter? = null): String = buildString {
    append(title)
    for (alias in aliases) append('\n').append(alias)
    append('\n').append(author).append('\n').append(source)
    for (topic in topics) append('\n').append(topic)
    if (chapter != null) append('\n').append(chapter.title)
}

internal fun NovelCheckpoint.chapterPosition(): String =
    if (chapter.title.isBlank()) paragraphPosition() else chapter.title + " · " + paragraphPosition()

// Focus, scroll and the history split pane belong to this edition, even when
// a provider has reused a public book id for a different remote work.
internal fun NovelBook.collectionRowKey() = "${remoteUuid.length}:$remoteUuid${key.homeResumeKey()}"

/** A native volume id is opaque. Only use a locally verified directory name,
 * never a guessed ordinal or the title from another edition of the same work. */
internal class NovelVolumeLabels(private val files: Map<NovelReadingLocation, NovelDownload>) {
    fun title(point: NovelCheckpoint): String? =
        files[point.location]?.takeIf { it.matches(point) }?.order?.volumeTitle?.takeIf(String::isNotBlank)

    fun title(mark: NovelBookmark): String? = files[mark.location]?.takeIf {
        it.chapter.locator == mark.chapter.locator && it.book.sameReadingEdition(mark.book)
    }?.order?.volumeTitle?.takeIf(String::isNotBlank)
}

@Composable
internal fun rememberNovelVolumeLabels(files: List<NovelDownload>): NovelVolumeLabels? =
    rememberNovelProjection(files.size, files) { worker ->
        NovelVolumeLabels(buildMap {
            for ((index, file) in files.withIndex()) {
                if (index % 128 == 0) worker?.ensureActive()
                if (!file.order?.volumeTitle.isNullOrBlank()) put(file.location, file)
            }
        })
    }

internal fun NovelChapter.withVolume(volume: String?): String {
    val name = volume?.takeIf(String::isNotBlank) ?: return title
    return when {
        title.startsWith(name) -> title
        title.isBlank() -> name
        else -> "$name · $title"
    }
}

@Composable
internal fun visibleNovelRow(list: LazyListState, key: String) = remember(list, key) {
    derivedStateOf(structuralEqualityPolicy()) {
        val visible = list.layoutInfo.visibleItemsInfo
        visible.isEmpty() || visible.any { it.key == key }
    }
}.value

/** A return request lives with its scroll state. Only a newly mounted list
 * consumes it, so a menu opening or a background refresh cannot steal focus. */
internal class NovelReturnTarget(var key: String? = null)

internal class NovelReturnFocus(
    private val target: NovelReturnTarget, private val keyboard: () -> Boolean,
) {
    val returning = target.key
    val requester = FocusRequester()

    fun launch(key: String) { target.key = key.takeIf { keyboard() } }
    fun modifier(key: String): Modifier =
        if (returning == key) Modifier.focusRequester(requester) else Modifier
}

@Composable
internal fun rememberNovelReturnFocus(
    target: NovelReturnTarget, active: Boolean, ready: Boolean, locate: suspend (String) -> Unit,
): NovelReturnFocus {
    val keyboard = rememberKeyboardNavigation()
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    val focus = remember(target, keyboard) { NovelReturnFocus(target, keyboard) }
    val currentLocate by rememberUpdatedState(locate)
    LaunchedEffect(focus, active, ready, windowFocused) {
        val key = focus.returning ?: return@LaunchedEffect
        if (!active || !ready || !windowFocused || key != target.key) return@LaunchedEffect
        withFrameNanos { }
        if (keyboard() && key == target.key) {
            currentLocate(key)
            withFrameNanos { }
            if (keyboard() && key == target.key) focus.requester.tryAttachedFocus()
        }
        if (target.key == key) target.key = null
    }
    return focus
}

@Composable
internal fun NovelNoMatches(onClear: () -> Unit) {
    NovelCollectionEmpty("没有匹配的记录", "换个关键词，或回到原来的列表。", "清除查找", onClear)
}

/** The empty state replaces the list. Large text and a visible IME must not
 * keep a recovery action below the bottom of a short viewport. */
@Composable
internal fun NovelCollectionEmpty(
    title: String, detail: String, action: String? = null, onAction: () -> Unit = {},
) {
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
        EmptyMessage(title, detail, action, onAction)
    }
}
