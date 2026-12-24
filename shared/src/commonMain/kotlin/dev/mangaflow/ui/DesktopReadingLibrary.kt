package dev.mangaflow.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.ViewList
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.*
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.sp
import dev.mangaflow.data.Manga
import dev.mangaflow.data.MangaRepository
import dev.mangaflow.ui.platform.localToday
import dev.mangaflow.storage.LibraryStore
import dev.mangaflow.storage.ReadingProgress
import dev.mangaflow.typography.MangaFontScene
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.LocalPlatformAccessibilityPreferences
import dev.mangaflow.ui.motion.MangaMotion
import dev.mangaflow.ui.motion.motionPress
import kotlin.math.abs

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DesktopResumeShelf(
    recent: List<ReadingProgress>, repository: MangaRepository, active: Boolean,
    onContinue: (ReadingProgress) -> Unit, onDetails: (Manga) -> Unit, onHistory: (Manga) -> Unit,
    rotation: DesktopResumeRotation? = null,
) {
    if (recent.isEmpty()) return
    if (rotation != null) {
        val old = rotation.selectedKey()
        if (old != null && recent.none { it.historyBookKey() == old }) SideEffect {
            if (rotation.selectedKey() == old) rotation.onSelect(recent.first().historyBookKey())
        }
    }
    val controls = if (rotation != null && recent.size > 1) {
        val keys = remember(recent) { recent.map(ReadingProgress::historyBookKey) }
        rememberDesktopResumeControls(rotation, keys, active)
    } else null
    val latest = recent[controls?.index ?: 0]
    val colors = MaterialTheme.colorScheme
    BoxWithConstraints(Modifier.fillMaxWidth().then(controls?.modifier ?: Modifier)) {
        val density = LocalDensity.current
        val split = recent.size > 1 && maxWidth >= 660.dp * density.fontScale.coerceAtLeast(1f)
        val gap = 18.dp
        val secondaryWidth = if (split) (maxWidth - gap) / 2.35f else maxWidth
        val totalWidthPx = constraints.maxWidth
        val leadWidth = if (split) with(density) {
            (totalWidthPx - gap.roundToPx() - secondaryWidth.roundToPx()).toDp()
        } else maxWidth
        // Keep the same book and menu owners as the secondary list moves below the lead.
        FlowRow(Modifier.fillMaxWidth(), maxItemsInEachRow = if (split) 2 else 1,
            horizontalArrangement = Arrangement.spacedBy(gap), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val columnAlignment = if (controls != null) Alignment.Top else Alignment.CenterVertically
            Box(Modifier.width(leadWidth).align(columnAlignment).padding(vertical = 4.dp)) {
                Column {
                    key(latest.manga.sourceId, latest.manga.id) {
                        DesktopResumeContext(if (active) listOf(
                            DesktopMenuAction("章节记录", icon = Icons.Outlined.History) { onHistory(latest.manga) },
                            DesktopMenuAction("详情与目录", icon = Icons.Outlined.ViewList) { onDetails(latest.manga) })
                            else emptyList(), controls) {
                            ReadingShelfLead(latest, repository, active, onContinue, onDetails, prominent = true,
                                onHistory = { onHistory(latest.manga) })
                        }
                    }
                    if (controls != null) DesktopResumeNavigation(controls, active)
                }
            }
            if (recent.size > 1) Column(Modifier.width(secondaryWidth).align(columnAlignment),
                verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(if (controls != null) "最近阅读" else "其他最近阅读",
                    Modifier.padding(start = 4.dp, bottom = 5.dp).semantics { heading() },
                    style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                // Windows keeps every normal recent row in the same place as the separate preview advances.
                val entries = if (controls != null) recent else recent.drop(1)
                entries.forEach { progress -> key(progress.manga.sourceId, progress.manga.id) {
                    DesktopResumeContext(if (active) listOf(
                        DesktopMenuAction("继续阅读", icon = Icons.Outlined.AutoStories) { onContinue(progress) },
                        DesktopMenuAction("详情与目录", icon = Icons.Outlined.ViewList) { onDetails(progress.manga) },
                        DesktopMenuAction("章节记录", icon = Icons.Outlined.History) { onHistory(progress.manga) })
                        else emptyList(), controls) {
                        ContinueRow(progress, repository, { if (active) onContinue(it) }, namedHistory = true,
                            onHistory = { if (active) onHistory(progress.manga) })
                    }
                } }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ReadingShelfLead(
    progress: ReadingProgress, repository: MangaRepository, active: Boolean,
    onContinue: (ReadingProgress) -> Unit, onDetails: ((Manga) -> Unit)? = null, prominent: Boolean = false,
    onHistory: (() -> Unit)? = null,
    workbench: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val narrow = maxWidth < 318.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
        val coverWidth = when {
            workbench && maxWidth >= 550.dp -> 124.dp
            workbench && !narrow -> 92.dp
            !prominent || narrow -> 68.dp
            maxWidth < 440.dp -> 84.dp
            else -> 100.dp
        }.coerceAtMost(maxWidth * if (workbench) .30f else .27f)
        val cover: @Composable () -> Unit = {
            MangaCover(progress.manga, repository, Modifier.width(coverWidth).aspectRatio(.70f)
                .mangaCoverCard(8.dp, shadowRadius = 5.dp))
        }
        val information: @Composable () -> Unit = {
            val titleStyle = when {
                workbench && maxWidth >= 550.dp -> browseTitleStyle(32.sp, 40.sp)
                prominent && !narrow -> browseTitleStyle(25.sp, 32.sp)
                prominent -> browseTitleStyle(21.sp, 27.sp)
                else -> MaterialTheme.typography.titleLarge
            }
            Text(progress.manga.title, Modifier.semantics { heading() }, style = titleStyle,
                fontWeight = FontWeight.SemiBold, fontFamily = mangaFontFamily(MangaFontScene.WORK_TITLE),
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                detailReadingPage(progress)?.let { page ->
                    Text(mangaNumberText("$page/${progress.pageCount} 页"), style = mangaMetricValueStyle(),
                        color = colors.primary)
                }
                val caption = progress.continueChapterCaption()
                val location = if (progress.pageCount > 0) caption else progress.phoneResumeLocation(caption)
                if (location.isNotBlank()) Text(mangaNumberText(location), Modifier.weight(1f),
                    style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            val fraction = detailReadingFraction(progress)
            if (prominent && fraction != null) ManagementProgressTrack(fraction, "本章阅读进度", colors.primary,
                Modifier.widthIn(max = if (workbench) 260.dp else 160.dp).fillMaxWidth().height(3.dp),
                interpolateSteps = false)
        }
        val actions: @Composable () -> Unit = {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                MotionButton(onClick = { onContinue(progress) }, enabled = active, shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 13.dp, vertical = 5.dp)) {
                    Icon(Icons.Outlined.PlayArrow, null, Modifier.size(17.dp))
                    Text("继续阅读", Modifier.padding(start = 5.dp), maxLines = 1)
                }
                if (onDetails != null) MotionTextButton(onClick = { onDetails(progress.manga) }, enabled = active,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 5.dp)) { Text("详情", maxLines = 1) }
                if (onHistory != null) MotionIconButton(onClick = onHistory, enabled = active,
                    modifier = Modifier.size(36.dp), tooltip = "章节记录") {
                    Icon(Icons.Outlined.History, "章节记录", Modifier.size(17.dp))
                }
            }
        }
        val currentActions by rememberUpdatedState(actions)
        val placeActions = remember { movableContentOf { currentActions() } }
        Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
            val spacing = if (workbench) 16.dp else if (prominent) 18.dp else 12.dp
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(spacing),
                verticalAlignment = Alignment.CenterVertically) {
                cover()
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(if (prominent) 7.dp else 3.dp)) {
                    information()
                    if (!narrow) placeActions()
                }
            }
            if (narrow) placeActions()
        }
    }
}

private data class HistorySelection(val key: String, val positions: Map<String, Int>)

/** The selected book and its chapter history use the same scoped local record. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun DesktopReadingHistory(
    history: List<ReadingProgress>, repository: MangaRepository, library: LibraryStore, listState: LazyListState,
    active: Boolean, onContinue: (ReadingProgress) -> Unit, onRemove: (String) -> Unit,
    modifier: Modifier, selection: String?, onSelect: (String) -> Unit,
    onDetails: ((Manga) -> Unit)? = null, warmCovers: Boolean = false, header: (@Composable () -> Unit)? = null,
    workbench: Boolean = false, emptyActions: (@Composable () -> Unit)? = null,
    query: String = "", onQuery: ((String) -> Unit)? = null,
    onSelectedDetails: ((Manga) -> Unit)? = null,
) {
    val search = query.trim()
    val records = remember(history, search) {
        if (search.isEmpty()) history else history.filter {
            it.manga.title.contains(search, ignoreCase = true) || it.chapterTitle.contains(search, ignoreCase = true)
        }
    }
    val positions = remember(records) {
        buildMap<String, Int>(records.size) {
            records.forEachIndexed { index, record -> put(record.historyBookKey(), index) }
        }
    }
    var previous by remember { mutableStateOf<HistorySelection?>(null, referentialEqualityPolicy()) }
    val before = previous
    val retainedIndex = before?.let { positions[it.key] }
    val previousIndex = before?.let { it.positions[it.key] } ?: 0
    val selectedIndex = if (selection == null) 0
        else positions[selection] ?: retainedIndex ?: previousIndex.coerceAtMost(records.lastIndex)
    val selectedRecord = records.getOrNull(selectedIndex)
    if (selectedRecord == null && !workbench) return
    val selectedKey = selectedRecord?.historyBookKey()
    // If filtering or removal hid the previous book, compare both books in the old list.
    val direction = when {
        selectedKey == null || before == null || before.key == selectedKey -> 0
        retainedIndex != null -> selectedIndex.compareTo(retainedIndex)
        else -> before.positions[selectedKey]?.compareTo(previousIndex) ?: 0
    }
    SideEffect {
        if (selectedKey != null && (before == null || before.key != selectedKey || before.positions !== positions))
            previous = HistorySelection(selectedKey, positions)
    }
    val colors = MaterialTheme.colorScheme
    val today = localToday()
    val groups = remember(records) { readingHistoryByDay(records) }
    HistoryCoverWarmup(groups, repository, active && warmCovers, listState) { "work:" + it.sourceId + ":" + it.id }
    val focus = LocalFocusManager.current
    val motion = LocalMotionEnabled.current
    val placement = if (motion) spring<IntOffset>(MangaMotion.NavigationDamping, MangaMotion.NavigationStiffness) else null
    val arrival = remember { Animatable(0f) }
    LaunchedEffect(selectedKey, motion, active) {
        if (direction == 0 || !motion || !active) {
            arrival.snapTo(0f)
        } else {
            if (abs(arrival.value) < .02f) arrival.snapTo(direction.toFloat())
            arrival.animateTo(0f, tween(MangaMotion.Content, easing = MangaMotion.EnterEasing))
        }
    }
    val fontScale = LocalDensity.current.fontScale.coerceIn(1f, 1.45f)
    val contrast = LocalPlatformAccessibilityPreferences.current.increaseContrast
    val workIndex: @Composable (Modifier) -> Unit = { index ->
        Column(index.fillMaxHeight().padding(vertical = 4.dp)) {
            if (workbench && (history.isNotEmpty() || search.isNotEmpty())) {
                Text("最近阅读", Modifier.padding(start = 9.dp, bottom = 5.dp).semantics { heading() },
                    style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                if (onQuery != null) ReadingWorkbenchSearch(query, onQuery, active)
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                LazyColumn(Modifier.fillMaxSize().padding(end = 8.dp), state = listState,
                    contentPadding = PaddingValues(bottom = 16.dp)) {
                    if (header != null) item(key = "history-notice") { header() }
                    groups.forEach { (date, records) ->
                        item(key = "date:$date", contentType = "history-date") {
                            Text(mangaNumberText("${readingHistoryDay(date, today)} · ${records.size} 部"), Modifier.animateItem(fadeInSpec = null, placementSpec = placement, fadeOutSpec = null)
                                .padding(start = 10.dp, top = 10.dp, bottom = 7.dp).semantics { heading() },
                                style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant)
                        }
                        items(records, key = { "work:" + it.historyBookKey() }, contentType = { "history-book" }) { record ->
                            val chosen = record.historyBookKey() == selectedKey
                            val interaction = remember { MutableInteractionSource() }
                            var resumeKey by remember { mutableStateOf<Key?>(null) }
                            val select = { onSelect(record.historyBookKey()) }
                            val reveal = animateFloatAsState(if (chosen) 1f else 0f,
                                if (motion && active) spring(MangaMotion.SwitchDamping, MangaMotion.SwitchStiffness)
                                else snap(), label = "reading-selection")
                            val selectionColor = animateColorAsState(
                                colors.primaryContainer.copy(alpha = when {
                                    !chosen -> 0f
                                    workbench && !contrast -> .24f
                                    else -> .64f
                                }),
                                if (motion) tween(MangaMotion.Quick) else snap(), label = "history-row-selection")
                            val actions = if (!active) emptyList() else buildList {
                                add(DesktopMenuAction("继续阅读", icon = Icons.Outlined.AutoStories) { onContinue(record) })
                                onDetails?.let { open -> add(DesktopMenuAction("详情与目录", icon = Icons.Outlined.ViewList) { open(record.manga) }) }
                                add(DesktopMenuAction("移除阅读记录", icon = Icons.Outlined.DeleteOutline, destructive = true) { onRemove(record.manga.id) })
                            }
                            Box(Modifier.animateItem(fadeInSpec = null, placementSpec = placement, fadeOutSpec = null)) {
                                DesktopContextMenuArea(actions) {
                                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(9.dp))
                                        .drawBehind {
                                            drawRect(selectionColor.value)
                                            val height = size.height * .64f * reveal.value.coerceIn(0f, 1.1f)
                                            if (height > 0f) {
                                                val line = 3.dp.toPx()
                                                val x = if (layoutDirection == androidx.compose.ui.unit.LayoutDirection.Rtl)
                                                    size.width - line else 0f
                                                drawRect(colors.primary, androidx.compose.ui.geometry.Offset(x, (size.height - height) / 2f),
                                                    androidx.compose.ui.geometry.Size(line, height))
                                            }
                                        }
                                        .semantics { this.selected = chosen }
                                        .onFocusChanged { if (it.isFocused && active) select() else resumeKey = null }
                                        .onPreviewKeyEvent { event ->
                                            if (!active || event.isCtrlPressed || event.isAltPressed ||
                                                event.isShiftPressed || event.isMetaPressed) { resumeKey = null; false } else when (event.key) {
                                                Key.Enter, Key.NumPadEnter, Key.DirectionCenter, Key.ButtonA -> {
                                                    if (event.type == KeyEventType.KeyDown) resumeKey = event.key
                                                    else if (event.type == KeyEventType.KeyUp && resumeKey == event.key) {
                                                        resumeKey = null
                                                        onContinue(record)
                                                    }
                                                    true
                                                }
                                                Key.DirectionUp -> event.type == KeyEventType.KeyDown && focus.moveFocus(FocusDirection.Up)
                                                Key.DirectionDown -> event.type == KeyEventType.KeyDown && focus.moveFocus(FocusDirection.Down)
                                                else -> false
                                            }
                                        }.combinedClickable(enabled = active, interactionSource = interaction, indication = null,
                                            role = Role.Button, onClickLabel = "查看章节记录", onClick = select,
                                            onDoubleClick = { onContinue(record) }).motionPress(interaction, active, .99f)
                                        .padding(horizontal = 9.dp, vertical = 7.dp),
                                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        MangaCover(record.manga, repository, Modifier
                                            .size(if (workbench) 44.dp else 38.dp, if (workbench) 61.dp else 53.dp)
                                            .graphicsLayer {
                                                scaleX = 1f + .075f * reveal.value
                                                scaleY = scaleX
                                            }
                                            .mangaCoverCard(5.dp, shadowRadius = 2.dp))
                                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                            Text(record.manga.title, style = MaterialTheme.typography.titleSmall,
                                                color = colors.onSurface,
                                                fontWeight = if (chosen) FontWeight.SemiBold else null,
                                                maxLines = 2, overflow = TextOverflow.Ellipsis)
                                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                                ChapterReadMark(record, size = 12.dp)
                                                Text(mangaNumberText(record.phoneResumeLocation(record.continueChapterCaption())), style = MaterialTheme.typography.bodySmall,
                                                    color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            }
                                        }
                                        if (workbench) Box(Modifier.size(15.dp), contentAlignment = Alignment.Center) {
                                            if (chosen) Icon(Icons.Outlined.Check, null, Modifier.size(14.dp),
                                                tint = if (contrast) colors.onSurface else colors.primary)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                DesktopVerticalScrollbar(listState, Modifier.align(Alignment.CenterEnd))
            }
        }
    }
    // One chapter-history loader owns the visible work, including halfway through a direction change.
    val readingPane: @Composable (Modifier) -> Unit = { pane ->
        Box(pane.fillMaxHeight().clipToBounds()) {
            if (selectedRecord == null) {
                Column(Modifier.fillMaxWidth().padding(top = 22.dp),
                    verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    Text(if (search.isEmpty()) "继续阅读" else "没有匹配的阅读记录",
                        Modifier.semantics { heading() }, style = browseTitleStyle(30.sp, 37.sp))
                    if (search.isEmpty()) {
                        Text("打开一本漫画后，可以从上次停下的章节和页码继续。",
                            style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                        emptyActions?.invoke()
                    } else if (onQuery != null) {
                        MotionTextButton(onClick = { onQuery("") }, enabled = active) { Text("清除搜索") }
                    }
                }
            } else key(selectedKey) {
                Column(Modifier.fillMaxSize().graphicsLayer {
                    val displacement = if (motion) arrival.value else 0f
                    translationY = displacement * 9.dp.toPx()
                    alpha = 1f - .16f * abs(displacement)
                }) {
                    val continueReading: (ReadingProgress) -> Unit = { if (active) onContinue(it) }
                    if (workbench) ChapterHistoryContent(selectedRecord.manga, library, onContinue = continueReading,
                        embedded = true, lead = {
                            ReadingShelfLead(selectedRecord, repository, active, onContinue, onDetails,
                                prominent = true, workbench = true)
                            Spacer(Modifier.height(18.dp))
                        })
                    else {
                        ReadingShelfLead(selectedRecord, repository, active, onContinue, onSelectedDetails ?: onDetails)
                        Spacer(Modifier.height(15.dp))
                        ChapterHistoryContent(selectedRecord.manga, library, onContinue = continueReading, embedded = true,
                            preserveScrollWhileLoading = onDetails != null)
                    }
                }
            }
        }
    }
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(if (workbench) 22.dp else 16.dp)) {
        if (workbench) {
            readingPane(Modifier.weight(1f))
            if (history.isNotEmpty() || search.isNotEmpty()) workIndex(Modifier.width(256.dp * fontScale))
        } else {
            workIndex(Modifier.weight(.38f))
            readingPane(Modifier.weight(.62f))
        }
    }
}

@Composable
private fun ReadingWorkbenchSearch(query: String, onQuery: (String) -> Unit, active: Boolean) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(9.dp)
    val requester = remember { FocusRequester() }
    var focused by remember { mutableStateOf(false) }
    val style = MaterialTheme.typography.bodySmall
    Row(Modifier.fillMaxWidth().padding(horizontal = 3.dp, vertical = 5.dp)
        .heightIn(min = 38.dp)
        .background(colors.onSurface.copy(alpha = .07f), shape)
        .desktopFieldFocusLine(focused && active, colors.primary)
        .padding(start = 10.dp, end = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Outlined.Search, null, Modifier.size(16.dp), tint = colors.onSurfaceVariant)
        BasicTextField(query, onQuery, enabled = active, singleLine = true,
            textStyle = style.copy(color = colors.onSurface), cursorBrush = SolidColor(colors.primary),
            modifier = Modifier.weight(1f).padding(horizontal = 8.dp, vertical = 8.dp)
                .focusRequester(requester).onFocusChanged { focused = it.isFocused }
                .onPreviewKeyEvent { event ->
                    if (query.isNotEmpty() && event.key == Key.Escape && event.type == KeyEventType.KeyDown) {
                        onQuery("")
                        true
                    } else false
                }
                .semantics { contentDescription = "查找最近阅读的作品或章节" },
            decorationBox = { input ->
                Box {
                    if (query.isEmpty()) Text("查找作品或章节", style = style, color = colors.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    input()
                }
            })
        DesktopFieldClear(query.isNotEmpty(), active, "清空阅读记录搜索", 32.dp) {
            onQuery("")
            requester.requestFocus()
        }
    }
}
