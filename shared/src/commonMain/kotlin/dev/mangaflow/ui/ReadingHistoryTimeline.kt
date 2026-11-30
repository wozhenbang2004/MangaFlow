package dev.mangaflow.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.ViewList
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.mangaflow.typography.MangaFontScene
import dev.chrisbanes.haze.HazeState
import dev.mangaflow.data.Manga
import dev.mangaflow.data.MangaRepository
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.storage.ReadingProgress
import dev.mangaflow.ui.motion.FeelEvent
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.LocalPlatformAccessibilityPreferences
import dev.mangaflow.ui.motion.MangaMotion
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.motionPress
import dev.mangaflow.ui.motion.rememberFeelFeedback
import dev.mangaflow.ui.motion.rememberKeyboardNavigation
import dev.mangaflow.ui.platform.localToday
import kotlinx.coroutines.flow.first
import kotlin.math.abs

internal fun hasReadingHistoryTimelineRoom(width: Dp, height: Dp, fontScale: Float): Boolean {
    val scale = fontScale.coerceAtLeast(1f)
    return width >= 390.dp + 54.dp * scale && height >= 100.dp + 70.dp * scale
}

private enum class HistoryControl { COVER, CHAPTERS, MENU }

private data class ReadingDay(val key: String, val label: String, val books: List<ReadingProgress>)

/** Short landscape windows reserve the vertical span for the covers, with dates on the leading edge. */
@Composable
internal fun ReadingHistoryTimeline(
    history: List<ReadingProgress>, repository: MangaRepository, backdrop: HazeState,
    active: Boolean, warmCovers: Boolean, selection: String?, onSelect: (String) -> Unit,
    onContinue: (ReadingProgress) -> Unit, onChapters: (Manga) -> Unit, onRemove: (String) -> Unit,
    modifier: Modifier = Modifier, onDetails: ((Manga) -> Unit)? = null,
) {
    val today = localToday()
    val days = remember(history, today) {
        readingHistoryByDay(history).map { (date, records) ->
            ReadingDay(date?.toString() ?: "undated", readingHistoryDay(date, today), records)
        }
    }
    if (days.isEmpty()) return
    var dayKey by rememberSaveable { mutableStateOf(
        days.firstOrNull { day -> selection != null && day.books.any { it.historyBookKey() == selection } }?.key ?: days.first().key) }
    val day = days.firstOrNull { it.key == dayKey } ?: days.first()
    SideEffect { if (dayKey != day.key) dayKey = day.key }
    val positions = rememberSaveableStateHolder()
    val keyboard = rememberKeyboardNavigation()
    val feedback = rememberFeelFeedback()
    var returnBook by rememberSaveable { mutableStateOf<String?>(null) }
    var returnControl by rememberSaveable { mutableStateOf(HistoryControl.COVER.name) }
    var restoreKeyboard by rememberSaveable { mutableStateOf(false) }
    var landing by remember { mutableStateOf<String?>(null) }
    val latestDays by rememberUpdatedState(days)
    val motion = LocalMotionEnabled.current
    val arrival = remember { Animatable(0f) }
    var oldDay by remember { mutableStateOf(day.key) }
    LaunchedEffect(day.key, active, motion) {
        val previous = days.indexOfFirst { it.key == oldDay }
        val next = days.indexOfFirst { it.key == day.key }
        oldDay = day.key
        if (motion && active && previous >= 0 && previous != next) {
            arrival.snapTo(next.compareTo(previous).toFloat())
            arrival.animateTo(0f, tween(MangaMotion.Quick, easing = MangaMotion.EnterEasing))
        } else arrival.snapTo(0f)
    }
    LaunchedEffect(active) {
        val key = returnBook
        if (active && key != null) {
            latestDays.firstOrNull { d -> d.books.any { it.historyBookKey() == key } }?.let {
                dayKey = it.key
                landing = key
            }
            returnBook = null
        }
    }
    LaunchedEffect(landing, days, active) {
        val key = landing ?: return@LaunchedEffect
        if (active) {
            val owner = days.firstOrNull { entry -> entry.books.any { it.historyBookKey() == key } }
            if (owner == null) landing = null else if (dayKey != owner.key) dayKey = owner.key
        }
    }
    fun rememberVisit(record: ReadingProgress, control: HistoryControl, withKeyboard: Boolean = keyboard()) {
        returnBook = record.historyBookKey()
        returnControl = control.name
        restoreKeyboard = withKeyboard
        onSelect(record.historyBookKey())
    }

    val colors = MaterialTheme.colorScheme
    BoxWithConstraints(modifier) {
        val density = LocalDensity.current
        val scale = density.fontScale.coerceAtLeast(1f)
        val dayWidth = minOf(112.dp + 28.dp * (scale - 1f), maxWidth * .25f)
        val coverHeight = (maxHeight - 12.dp - 44.dp * scale - maxOf(48.dp, 28.dp * scale)).coerceIn(48.dp, 268.dp)
        val cardWidth = maxOf(coverHeight * .70f, 100.dp + 30.dp * (scale - 1f))
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (days.size > 1) {
                val directory = rememberLazyListState()
                LaunchedEffect(day.key, days, active) {
                    if (!active) return@LaunchedEffect
                    val index = days.indexOfFirst { it.key == day.key }
                    if (index >= 0 && directory.layoutInfo.visibleItemsInfo.none { it.key == day.key })
                        directory.scrollToItem(index)
                }
                LazyColumn(Modifier.width(dayWidth).fillMaxHeight().selectableGroup(), state = directory,
                    verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    items(days, key = { it.key }) { entry ->
                        val chosen = entry.key == day.key
                        val interaction = remember { MutableInteractionSource() }
                        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .then(if (chosen) Modifier.background(colors.secondaryContainer) else Modifier)
                            .selectable(selected = chosen, enabled = active, role = Role.Tab,
                                interactionSource = interaction, indication = null, onClick = {
                                    if (!chosen) {
                                        landing = null
                                        returnBook = null
                                        dayKey = entry.key
                                        feedback.perform(FeelEvent.Selection)
                                    }
                                })
                            .motionPress(interaction, enabled = active, pressedScale = .98f)
                            .padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(entry.label, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge,
                                fontWeight = if (chosen) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (chosen) colors.onSecondaryContainer else colors.onSurface, maxLines = 2,
                                overflow = TextOverflow.Ellipsis)
                            Text(mangaNumberText(entry.books.size.toString()), style = MaterialTheme.typography.labelSmall,
                                color = if (chosen) colors.onSecondaryContainer else colors.onSurfaceVariant)
                        }
                    }
                }
            }
            positions.SaveableStateProvider(day.key) {
                val list = rememberLazyListState()
                val covers = remember(day.books) { day.books.map { it.manga } }
                BrowseCoverWarmup(covers, repository, active && warmCovers, list) { "work:" + it.sourceId + ":" + it.id }
                val destination = remember { FocusRequester() }
                LaunchedEffect(landing, day, active) {
                    val key = landing ?: return@LaunchedEffect
                    val index = day.books.indexOfFirst { it.historyBookKey() == key }
                    if (!active || index < 0) return@LaunchedEffect
                    val visibleKey = "work:$key"
                    if (list.layoutInfo.visibleItemsInfo.none { it.key == visibleKey }) list.scrollToItem(index)
                    if (restoreKeyboard && keyboard()) {
                        snapshotFlow { list.layoutInfo.visibleItemsInfo.any { it.key == visibleKey } }.first { it }
                        withFrameNanos { }
                        if (keyboard()) runCatching { destination.requestFocus() }
                    }
                    landing = null
                }
                LazyRow(Modifier.weight(1f).fillMaxHeight().focusGroup().graphicsLayer {
                    val p = if (active && motion) arrival.value else 0f
                    translationY = 6.dp.toPx() * p
                    alpha = 1f - .12f * abs(p)
                }, state = list,
                    contentPadding = PaddingValues(horizontal = 3.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    items(day.books, key = { "work:" + it.historyBookKey() }, contentType = { "reading-cover" }) { record ->
                        val restore = destination.takeIf { landing == record.historyBookKey() && restoreKeyboard }
                        HistoryCoverCard(record, day.label.takeIf { days.size == 1 }, repository, backdrop,
                            cardWidth, coverHeight, active, restore, returnControl,
                            onRead = {
                                rememberVisit(record, HistoryControl.COVER)
                                onContinue(record)
                            },
                            onChapters = {
                                rememberVisit(record, HistoryControl.CHAPTERS)
                                onChapters(record.manga)
                            },
                            onDetails = onDetails?.let { open -> { usingKeys: Boolean ->
                                rememberVisit(record, HistoryControl.MENU, usingKeys)
                                open(record.manga)
                            } },
                            onRemove = { onRemove(record.manga.id) })
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun HistoryCoverCard(
    record: ReadingProgress, singleDay: String?, repository: MangaRepository, backdrop: HazeState,
    width: Dp, coverHeight: Dp, active: Boolean, focus: FocusRequester?, restoreControl: String,
    onRead: () -> Unit, onChapters: () -> Unit, onDetails: ((Boolean) -> Unit)?, onRemove: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val access = LocalPlatformAccessibilityPreferences.current
    val location = recentReadingLocation(record)
    val fraction = detailReadingFraction(record)
    var menuOpen by remember { mutableStateOf(false) }
    var menuUsesKeyboard by remember { mutableStateOf(false) }
    val keyboard = rememberKeyboardNavigation()
    fun openMenu() {
        menuUsesKeyboard = keyboard()
        menuOpen = true
    }
    fun target(control: HistoryControl) = if (focus != null && restoreControl == control.name)
        Modifier.focusRequester(focus) else Modifier
    LaunchedEffect(active) { if (!active) menuOpen = false }
    val context = if (active && platformKind == PlatformKind.DESKTOP) listOfNotNull(
        DesktopMenuAction("继续阅读", icon = Icons.Outlined.AutoStories, onClick = onRead),
        DesktopMenuAction("章节记录", icon = Icons.Outlined.History, onClick = onChapters),
        onDetails?.let { open -> DesktopMenuAction("详情与目录", icon = Icons.Outlined.ViewList) { open(keyboard()) } },
        DesktopMenuAction("移除阅读记录", icon = Icons.Outlined.DeleteOutline, destructive = true, onClick = onRemove),
    ) else emptyList()
    DesktopContextMenuArea(context) {
        Column(Modifier.width(width).then(target(HistoryControl.COVER))
            .combinedClickable(enabled = active, role = Role.Button, interactionSource = interaction, indication = null,
                onClickLabel = "从保存的位置继续阅读", onLongClickLabel = "阅读记录操作",
                onLongClick = ::openMenu, onClick = onRead)
            .motionPress(interaction, enabled = active, pressedScale = .985f)
            .semantics { contentDescription = record.manga.title + "，" + location }
            .padding(2.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Box(Modifier.fillMaxWidth().height(coverHeight)) {
                MangaCover(record.manga, repository, Modifier.fillMaxSize().clip(RoundedCornerShape(9.dp))
                    .background(colors.surfaceContainerLow).clearAndSetSemantics { },
                    decodeSize = LocalDensity.current.coverDecodeSize(width, width / coverHeight), scale = ContentScale.Fit)
                if (fraction != null) Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .padding(horizontal = 7.dp, vertical = 4.dp).height(3.dp).clip(CircleShape)
                    .background(colors.surface)) {
                    Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().background(colors.primary))
                }
                Box(Modifier.align(Alignment.TopEnd)) {
                    MotionIconButton(onClick = ::openMenu, enabled = active,
                        modifier = Modifier.size(48.dp).then(target(HistoryControl.MENU)),
                        tooltip = "阅读记录操作") {
                        Box(Modifier.size(26.dp).background(colors.surface.copy(alpha =
                            if (access.increaseContrast || access.reduceTransparency) 1f else .92f), CircleShape),
                            contentAlignment = Alignment.Center) {
                            Icon(Icons.Outlined.MoreHoriz, "阅读记录操作", Modifier.size(17.dp), tint = colors.onSurface)
                        }
                    }
                    CompactGlassPopover(menuOpen && active, backdrop, onDismiss = { menuOpen = false }, maximumWidth = 200.dp) {
                        if (onDetails != null) CompactMenuAction(Icons.Outlined.ViewList, "详情与目录") {
                            menuOpen = false
                            onDetails(menuUsesKeyboard)
                        }
                        CompactMenuAction(Icons.Outlined.DeleteOutline, "移除阅读记录", destructive = true) {
                            menuOpen = false
                            onRemove()
                        }
                    }
                }
            }
            Text(record.manga.title, fontFamily = mangaFontFamily(MangaFontScene.WORK_TITLE),
                style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 2,
                overflow = TextOverflow.Ellipsis)
            val chapterInteraction = remember { MutableInteractionSource() }
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).then(target(HistoryControl.CHAPTERS))
                .clickable(enabled = active, role = Role.Button, interactionSource = chapterInteraction, indication = null,
                    onClickLabel = "查看各章保存的页码", onClick = onChapters)
                .motionPress(chapterInteraction, enabled = active, pressedScale = .98f),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Icon(Icons.Outlined.History, "章节记录", Modifier.size(15.dp), tint = colors.onSurfaceVariant)
                Text(mangaNumberText(if (singleDay == null) location else "$singleDay · $location"),
                    Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
