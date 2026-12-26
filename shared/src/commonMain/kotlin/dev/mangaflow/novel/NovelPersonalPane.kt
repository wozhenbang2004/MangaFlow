package dev.mangaflow.novel

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.chrisbanes.haze.rememberHazeState
import dev.mangaflow.ui.EmptyMessage
import dev.mangaflow.ui.LocalMangaWindow
import dev.mangaflow.ui.MangaLayout
import dev.mangaflow.ui.QuietLoading
import dev.mangaflow.ui.ReadingQueryField
import dev.mangaflow.ui.glass.mangaHazeSource
import dev.mangaflow.ui.motion.GlyphMotion
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.MotionTabTreatment
import dev.mangaflow.ui.motion.MotionTabs
import dev.mangaflow.ui.motion.motionPress
import dev.mangaflow.ui.motion.rememberSceneArrival
import dev.mangaflow.ui.motion.sceneArrival
import dev.mangaflow.ui.readingTerms
import dev.mangaflow.ui.screenFitContentInsets

@Composable
internal fun NovelPersonalPane(
    navigationVisible: Boolean,
    tab: NovelTab,
    onTab: (NovelTab) -> Unit,
    query: String?,
    onQuery: (String?) -> Unit,
    onFind: () -> Unit,
    focusRequest: Int,
    active: Boolean,
    navigation: @Composable () -> Unit,
    library: NovelLibraryState,
    resumableBooks: Map<NovelBookKey, NovelCheckpoint>,
    downloads: Map<NovelChapterKey, NovelDownloadJob>,
    transfersLoading: Boolean,
    transferNotice: String?,
    onOpenTools: () -> Unit,
    localSourceId: String,
    sourceLabel: (String) -> String,
    onImport: () -> Unit,
    importing: Boolean,
    following: Map<NovelBookKey, NovelFollowResult>,
    onCheckFollowing: () -> Unit,
    onOpenBookmark: (NovelBookmark) -> Unit,
    onOpenChapterHistory: (NovelCheckpoint) -> Unit,
    onOpenBook: (NovelBook) -> Unit,
    onResume: (NovelCheckpoint) -> Unit,
    onOpenDownload: (NovelDownload) -> Unit,
    onRemoveDownload: (NovelDownload) -> Unit,
    onRemoveHistory: (NovelBook) -> Unit,
    onResumeDownload: (NovelDownloadJob) -> Unit,
    onRetryFailures: (List<NovelDownloadJob>) -> Unit,
    onPauseDownload: (NovelDownloadJob) -> Unit,
    onDismissFailure: (NovelDownloadJob) -> Unit,
    onCancelDownload: (NovelDownloadJob) -> Unit,
) {
    val contentLimit = when (tab) {
        NovelTab.SHELF -> MangaLayout.DesktopWorkspaceWidth
        NovelTab.DOWNLOADS -> MangaLayout.DetailWidth
        else -> MangaLayout.ListWidth
    }
    val inset = MangaLayout.sidePadding(LocalMangaWindow.current.width)
    val backdrop = rememberHazeState()
    val arrival = rememberSceneArrival(tab, active)
    val terms = remember(query) { readingTerms(query.orEmpty()) }
    val clear = { onQuery(null) }
    Column(Modifier.fillMaxSize().windowInsetsPadding(screenFitContentInsets()).imePadding(),
        horizontalAlignment = Alignment.CenterHorizontally) {
        NovelWorkspaceHeader(tab, onTab, navigation, navigationVisible = navigationVisible,
            modifier = Modifier.widthIn(max = contentLimit).padding(
                horizontal = if (navigationVisible) 8.dp else inset, vertical = 2.dp),
            backdrop = backdrop, arrival = arrival, actions = {
            if (tab == NovelTab.SHELF) {
                MotionIconButton(onClick = onImport, enabled = !importing, modifier = Modifier.size(44.dp), tooltip = "导入 EPUB 或 TXT") {
                    Icon(Icons.Outlined.FileOpen, "导入 EPUB 或 TXT")
                }
                if (library.following.isNotEmpty()) MotionIconButton(onClick = onCheckFollowing,
                    modifier = Modifier.size(44.dp), tooltip = "检查追更", glyphMotion = GlyphMotion.Rotate) {
                    Icon(Icons.Outlined.Refresh, "检查追更")
                }
                MotionIconButton(onClick = onOpenTools, modifier = Modifier.size(44.dp), tooltip = "轻小说书架工具") {
                    Icon(Icons.Outlined.MoreVert, "轻小说书架工具")
                }
            }
            val searchLabel = if (query == null) "查找${tab.label}" else "关闭查找"
            MotionIconButton(onClick = { if (query == null) onFind() else onQuery(null) },
                modifier = Modifier.size(44.dp), tooltip = searchLabel,
                glyphMotion = if (query == null) GlyphMotion.Search else GlyphMotion.Lift) {
                Icon(if (query == null) Icons.Outlined.Search else Icons.Outlined.Close, searchLabel)
            }
        })
        if (query != null) {
            val requester = remember { FocusRequester() }
            var appliedFocus by rememberSaveable { mutableIntStateOf(0) }
            LaunchedEffect(focusRequest, active) {
                if (active && focusRequest != 0 && appliedFocus != focusRequest) {
                    withFrameNanos { }
                    if (requester.requestFocus()) appliedFocus = focusRequest
                }
            }
            ReadingQueryField(query, { onQuery(it) },
                if (tab == NovelTab.SHELF) "查找书名、作者、来源或续读章节" else "查找书名、作者、来源或章节",
                requester, Modifier.widthIn(max = contentLimit).fillMaxWidth().padding(horizontal = inset), active)
        }
        Box(Modifier.weight(1f).widthIn(max = contentLimit).fillMaxWidth().mangaHazeSource(backdrop)
            .sceneArrival(arrival, 2), contentAlignment = Alignment.Center) {
            when {
                library.readUnavailable -> EmptyMessage("小说记录读取失败", "本机保存的记录保留在原处。")
                importing && tab == NovelTab.SHELF -> QuietLoading("正在导入轻小说")
                tab == NovelTab.SHELF -> NovelShelf(library, resumableBooks, following, localSourceId,
                    sourceLabel, terms, inset, backdrop, active, clear, onImport, onOpenBook, onResume)
                tab == NovelTab.HISTORY -> NovelHistory(library, resumableBooks, sourceLabel, terms, inset,
                    clear, onOpenBook, onOpenBookmark, onOpenChapterHistory, onResume, onRemoveHistory)
                tab == NovelTab.DOWNLOADS -> NovelOfflinePane(library.downloads, downloads, transfersLoading,
                    transferNotice, resumableBooks, sourceLabel, terms, inset, clear, onOpenBook, onResume,
                    onOpenDownload, onRemoveDownload, onResumeDownload, onRetryFailures, onPauseDownload,
                    onDismissFailure, onCancelDownload)
            }
        }
    }
}

/** Filters are local to this collection. Keep navigation and its keyboard focus above them. */
@Composable
internal fun NovelCollectionBar(
    labels: List<String>, selected: Int, onSelect: (Int) -> Unit, inset: Dp,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Row(Modifier.fillMaxWidth().padding(horizontal = inset), verticalAlignment = Alignment.CenterVertically) {
        BoxWithConstraints(Modifier.weight(1f)) {
            val density = LocalDensity.current
            val railWidth = maxOf(60.dp, 52.dp * density.fontScale) * labels.size
            val viewport = minOf(maxWidth, 84.dp * labels.size)
            val width = maxOf(railWidth, viewport)
            val scroll = rememberScrollState()
            val animate = LocalMotionEnabled.current
            LaunchedEffect(selected, width, viewport, density, labels.size) {
                val target = with(density) {
                    (width / labels.size * (selected + .5f) - viewport / 2).coerceIn(0.dp, width - viewport).roundToPx()
                }
                if (animate) scroll.animateScrollTo(target) else scroll.scrollTo(target)
            }
            Box(Modifier.width(viewport).horizontalScroll(scroll)) {
                MotionTabs(selected, labels, onSelect, Modifier.width(width), controlHeight = 46.dp,
                    treatment = MotionTabTreatment.Underline, foreground = MaterialTheme.colorScheme.primary,
                    indicator = MaterialTheme.colorScheme.primary, selectedFontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp)
            }
        }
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

internal fun NovelBook.searchFields(source: String, chapter: NovelChapter? = null): String =
    listOfNotNull(title, author, source, chapter?.title).joinToString("\n")

internal fun novelChapterLocation(chapter: NovelChapter, blockIndex: Int): String =
    if (blockIndex < 0) chapter.title else chapter.title + " · 章内位置 " + (blockIndex + 1L)

@Composable
internal fun NovelNoMatches(onClear: () -> Unit) {
    EmptyMessage("没有匹配的记录", "换个关键词，或回到原来的列表。", "清除查找", onClear)
}
