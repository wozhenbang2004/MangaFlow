package dev.mangaflow.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.ViewList
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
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
import dev.mangaflow.ui.motion.FeelEvent
import dev.mangaflow.ui.motion.LocalDesktopKeyboardFocus
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.LocalPlatformAccessibilityPreferences
import dev.mangaflow.ui.motion.MangaMotion
import dev.mangaflow.ui.motion.motionFocusVisible
import dev.mangaflow.ui.motion.motionPress
import dev.mangaflow.ui.motion.rememberFeelFeedback
import kotlin.math.abs

/** A horizontal recent-work picker changes the preview; only the main action resumes a chapter. */
@Composable
internal fun LandscapeResumeShelf(
    progress: ReadingProgress,
    recent: List<ReadingProgress>,
    repository: MangaRepository,
    active: Boolean,
    onSelect: (ReadingProgress) -> Unit,
    onContinue: (ReadingProgress) -> Unit,
    onDetails: (Manga) -> Unit,
    onHistory: (Manga) -> Unit,
    modifier: Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val selectedKey = progress.historyBookKey()
    val motion = LocalMotionEnabled.current
    val feedback = rememberFeelFeedback()
    val inputMode = LocalInputModeManager.current
    val keyboardFocus = LocalDesktopKeyboardFocus.current
    val readFocus = remember { FocusRequester() }
    val detailsFocus = remember { FocusRequester() }
    val chaptersFocus = remember { FocusRequester() }
    var returnControl by rememberSaveable(selectedKey) { mutableStateOf<String?>(null) }
    fun rememberControl(control: String) {
        returnControl = "$control:$selectedKey".takeIf { inputMode.inputMode == InputMode.Keyboard && keyboardFocus?.value != false }
    }
    LaunchedEffect(active, selectedKey) {
        if (!active) return@LaunchedEffect
        val restore = when (returnControl) {
            "read:$selectedKey" -> readFocus
            "detail:$selectedKey" -> detailsFocus
            "chapters:$selectedKey" -> chaptersFocus
            else -> return@LaunchedEffect
        }
        withFrameNanos { }
        if (inputMode.inputMode == InputMode.Keyboard && keyboardFocus?.value != false) runCatching { restore.requestFocus() }
        returnControl = null
    }
    val physicalDirection = if (LocalLayoutDirection.current == LayoutDirection.Ltr) 1f else -1f
    var previousKey by remember { mutableStateOf(selectedKey) }
    val arrival = remember { Animatable(0f) }
    LaunchedEffect(selectedKey, motion, active) {
        val previousIndex = recent.indexOfFirst { it.historyBookKey() == previousKey }
        val currentIndex = recent.indexOfFirst { it.historyBookKey() == selectedKey }
        previousKey = selectedKey
        if (motion && active && previousIndex >= 0 && currentIndex >= 0 && previousIndex != currentIndex) {
            arrival.snapTo(currentIndex.compareTo(previousIndex).toFloat())
            arrival.animateTo(0f, tween(MangaMotion.Content, easing = MangaMotion.EnterEasing))
        } else arrival.snapTo(0f)
    }
    val previewMotion = Modifier.graphicsLayer {
        val offset = if (motion && active) arrival.value else 0f
        translationX = offset * physicalDirection * 9.dp.toPx()
        alpha = 1f - .13f * abs(offset)
    }
    val material = lerp(colors.surface, colors.secondaryContainer, .34f)
    BoxWithConstraints(modifier.clip(RoundedCornerShape(14.dp))
        .background(Brush.verticalGradient(listOf(material, colors.surfaceContainerLow)))) {
        val density = LocalDensity.current
        val short = maxHeight / density.fontScale.coerceAtLeast(1f) < 330.dp
        val margin = if (short) 8.dp else 16.dp
        val highContrast = LocalPlatformAccessibilityPreferences.current.increaseContrast
        Column(Modifier.fillMaxSize().padding(horizontal = margin, vertical = if (short) 4.dp else 12.dp)) {
            // Give the real cover all the height left by the selected book and its controls.
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                val coverWidth = minOf(maxWidth * .84f, maxHeight * .70f)
                if (coverWidth > 1.dp) key(selectedKey) {
                    MangaCover(progress.manga, repository, Modifier.width(coverWidth).aspectRatio(.70f).then(previewMotion)
                        .mangaCoverCard(if (short) 5.dp else 10.dp, shadowRadius = if (short) 3.dp else 7.dp),
                        decodeSize = density.coverDecodeSize(coverWidth, .70f), scale = ContentScale.Fit)
                }
            }
            // The text can scroll independently with large system fonts. The
            // action row and recent picker keep their own hit targets.
            Column(Modifier.fillMaxWidth().heightIn(max = if (short) 64.dp else 135.dp).then(previewMotion)
                .verticalScroll(key(selectedKey) { rememberScrollState() }).padding(top = if (short) 3.dp else 9.dp)) {
                Text(progress.manga.title, Modifier.semantics { heading() },
                    style = if (short) browseTitleStyle(17.sp, 21.sp) else browseTitleStyle(24.sp, 30.sp),
                    color = colors.onSurface, maxLines = if (short) 1 else 2, overflow = TextOverflow.Ellipsis)
                Text(mangaNumberText(recentReadingLocation(progress)), style = MaterialTheme.typography.labelMedium,
                    color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            // Cancelling an old press here is essential: a release over the same
            // button must never open a book selected by another input meanwhile.
            key(selectedKey) {
                Row(Modifier.fillMaxWidth().padding(top = if (short) 1.dp else 5.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    MotionButton(onClick = { rememberControl("read"); onContinue(progress) }, enabled = active,
                        modifier = Modifier.weight(1f).widthIn(max = 208.dp).focusRequester(readFocus),
                        shape = RoundedCornerShape(50), contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp)) {
                        Text("继续阅读", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    MotionIconButton(onClick = { rememberControl("detail"); onDetails(progress.manga) }, enabled = active,
                        modifier = Modifier.size(44.dp).focusRequester(detailsFocus), tooltip = "详情与目录") {
                        Icon(Icons.Outlined.ViewList, "详情与目录", Modifier.size(18.dp), tint = colors.onSurfaceVariant)
                    }
                    MotionIconButton(onClick = { rememberControl("chapters"); onHistory(progress.manga) }, enabled = active,
                        modifier = Modifier.size(44.dp).focusRequester(chaptersFocus), tooltip = "章节记录") {
                        Icon(Icons.Outlined.History, "章节记录", Modifier.size(18.dp), tint = colors.onSurfaceVariant)
                    }
                }
            }
            if (recent.size > 1) LazyRow(Modifier.fillMaxWidth().selectableGroup()
                .padding(top = if (short) 1.dp else 8.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                items(recent, key = { it.historyBookKey() }) { record ->
                    val chosen = selectedKey == record.historyBookKey()
                    val interaction = remember { MutableInteractionSource() }
                    val focused = motionFocusVisible(interaction.collectIsFocusedAsState().value)
                    val shape = RoundedCornerShape(7.dp)
                    Box(Modifier.size(44.dp, if (short) 44.dp else 53.dp)
                        .onFocusChanged {
                            if (it.isFocused && active && !chosen && inputMode.inputMode == InputMode.Keyboard &&
                                keyboardFocus?.value != false) onSelect(record)
                        }
                        .selectable(selected = chosen, enabled = active, role = Role.Tab,
                            interactionSource = interaction, indication = null, onClick = {
                                if (!chosen) {
                                    feedback.perform(FeelEvent.Selection)
                                    onSelect(record)
                                }
                            })
                        .motionPress(interaction, enabled = active, pressedScale = .96f)
                        .semantics { contentDescription = record.manga.title + "，" + recentReadingLocation(record) }
                        .then(if (chosen || focused) Modifier.border(if (focused || highContrast) 2.dp else 1.5.dp,
                            if (focused) colors.primary else colors.onSurface, shape) else Modifier)
                        .padding(4.dp), contentAlignment = Alignment.Center) {
                        MangaCover(record.manga, repository,
                            Modifier.fillMaxHeight().aspectRatio(.70f).clip(RoundedCornerShape(4.dp)),
                            decodeSize = density.coverDecodeSize(36.dp, .70f))
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DesktopResumeShelf(
    recent: List<ReadingProgress>, repository: MangaRepository, active: Boolean,
    onContinue: (ReadingProgress) -> Unit, onDetails: (Manga) -> Unit, onHistory: (Manga) -> Unit,
) {
    val latest = recent.firstOrNull() ?: return
    val colors = MaterialTheme.colorScheme
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val density = LocalDensity.current
        val split = recent.size > 1 && maxWidth >= 660.dp * density.fontScale.coerceAtLeast(1f)
        val gap = 22.dp
        val secondaryWidth = if (split) (maxWidth - gap) / 2.35f else maxWidth
        val totalWidthPx = constraints.maxWidth
        val leadWidth = if (split) with(density) {
            (totalWidthPx - gap.roundToPx() - secondaryWidth.roundToPx()).toDp()
        } else maxWidth
        // Keep the same book and menu owners as the secondary list moves below the lead.
        FlowRow(Modifier.fillMaxWidth(), maxItemsInEachRow = if (split) 2 else 1,
            horizontalArrangement = Arrangement.spacedBy(gap), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.width(leadWidth).align(Alignment.CenterVertically)
                .background(Brush.horizontalGradient(listOf(lerp(colors.surface, colors.secondaryContainer, .43f),
                    colors.surfaceContainerLow)), RoundedCornerShape(18.dp)).padding(16.dp)) {
                key(latest.manga.sourceId, latest.manga.id) {
                    DesktopContextMenuArea(if (active) listOf(
                        DesktopMenuAction("章节记录", icon = Icons.Outlined.History) { onHistory(latest.manga) },
                        DesktopMenuAction("详情与目录", icon = Icons.Outlined.ViewList) { onDetails(latest.manga) })
                        else emptyList()) {
                        ReadingWorkLead(latest, repository, active, onContinue, onDetails, prominent = true,
                            onHistory = { onHistory(latest.manga) })
                    }
                }
            }
            if (recent.size > 1) Column(Modifier.width(secondaryWidth).align(Alignment.CenterVertically),
                verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("最近还读过", Modifier.padding(start = 4.dp, bottom = 3.dp).semantics { heading() },
                    style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                recent.drop(1).forEach { progress -> key(progress.manga.sourceId, progress.manga.id) {
                    DesktopContextMenuArea(if (active) listOf(
                        DesktopMenuAction("继续阅读", icon = Icons.Outlined.AutoStories) { onContinue(progress) },
                        DesktopMenuAction("详情与目录", icon = Icons.Outlined.ViewList) { onDetails(progress.manga) },
                        DesktopMenuAction("章节记录", icon = Icons.Outlined.History) { onHistory(progress.manga) })
                        else emptyList()) {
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
internal fun ReadingWorkLead(
    progress: ReadingProgress, repository: MangaRepository, active: Boolean,
    onContinue: (ReadingProgress) -> Unit, onDetails: ((Manga) -> Unit)?, prominent: Boolean = false,
    onHistory: (() -> Unit)? = null,
    compact: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val narrow = maxWidth < (if (compact) 249.dp else 318.dp) * LocalDensity.current.fontScale.coerceAtLeast(1f)
        val coverWidth = when {
            compact -> 56.dp
            !prominent || narrow -> 68.dp
            maxWidth < 440.dp -> 88.dp
            else -> 108.dp
        }.coerceAtMost(maxWidth * (if (compact) .33f else .27f))
        val cover: @Composable () -> Unit = {
            MangaCover(progress.manga, repository, Modifier.width(coverWidth).aspectRatio(.70f)
                .mangaCoverCard(8.dp, shadowRadius = 5.dp))
        }
        val information: @Composable () -> Unit = {
            Text(progress.manga.title, style = when {
                compact && prominent -> browseTitleStyle(19.sp, 24.sp)
                compact -> browseTitleStyle(17.sp, 21.sp)
                prominent -> browseTitleStyle(24.sp, 30.sp)
                else -> MaterialTheme.typography.titleLarge
            }, fontWeight = FontWeight.SemiBold,
                fontFamily = mangaFontFamily(MangaFontScene.WORK_TITLE), maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(mangaNumberText(recentReadingLocation(progress)), style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val fraction = detailReadingFraction(progress)
            if (prominent && fraction != null) Box(Modifier.widthIn(max = 160.dp).fillMaxWidth().height(3.dp)
                .clip(RoundedCornerShape(50)).background(colors.onSurface.copy(alpha = .09f))) {
                Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().background(colors.primary.copy(alpha = .8f)))
            }
        }
        val actions: @Composable () -> Unit = {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                MotionButton(onClick = { onContinue(progress) }, enabled = active,
                    shape = RoundedCornerShape(if (compact) 9.dp else 12.dp),
                    contentPadding = PaddingValues(horizontal = 13.dp, vertical = 5.dp)) {
                    Icon(Icons.Outlined.PlayArrow, null, Modifier.size(17.dp))
                    Text("继续阅读", Modifier.padding(start = 5.dp), maxLines = 1)
                }
                if (onDetails != null) {
                    if (compact) MotionIconButton(onClick = { onDetails(progress.manga) }, enabled = active,
                        modifier = Modifier.size(44.dp), tooltip = "详情与目录") {
                        Icon(Icons.Outlined.ViewList, "详情与目录", Modifier.size(17.dp), tint = colors.onSurfaceVariant)
                    } else MotionTextButton(onClick = { onDetails(progress.manga) }, enabled = active,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 5.dp)) { Text("详情", maxLines = 1) }
                }
                if (onHistory != null) MotionIconButton(onClick = onHistory, enabled = active,
                    modifier = Modifier.size(if (compact) 44.dp else 36.dp), tooltip = "章节记录") {
                    Icon(Icons.Outlined.History, "章节记录", Modifier.size(17.dp),
                        tint = if (compact) colors.onSurfaceVariant else colors.onSurface)
                }
            }
        }
        val currentActions by rememberUpdatedState(actions)
        val placeActions = remember { movableContentOf { currentActions() } }
        Column(verticalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 9.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(
                if (compact) 8.dp else if (prominent) 18.dp else 12.dp),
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
internal fun LandscapeReadingHistory(
    history: List<ReadingProgress>, repository: MangaRepository, library: LibraryStore, listState: LazyListState,
    active: Boolean, onContinue: (ReadingProgress) -> Unit, onRemove: (String) -> Unit,
    modifier: Modifier, selection: String?, onSelect: (String) -> Unit,
    onDetails: ((Manga) -> Unit)? = null, warmCovers: Boolean = false, compact: Boolean = false,
    header: (@Composable () -> Unit)? = null,
) {
    val positions = remember(history) {
        buildMap<String, Int>(history.size) {
            history.forEachIndexed { index, record -> put(record.historyBookKey(), index) }
        }
    }
    var previous by remember { mutableStateOf<HistorySelection?>(null, referentialEqualityPolicy()) }
    val before = previous
    val retainedIndex = before?.let { positions[it.key] }
    val previousIndex = before?.let { it.positions[it.key] } ?: 0
    val selectedIndex = if (selection == null) 0
        else positions[selection] ?: retainedIndex ?: previousIndex.coerceAtMost(history.lastIndex)
    val selectedRecord = history.getOrNull(selectedIndex) ?: return
    val selectedKey = selectedRecord.historyBookKey()
    // If filtering or removal hid the previous book, compare both books in the old list.
    val direction = when {
        before == null || before.key == selectedKey -> 0
        retainedIndex != null -> selectedIndex.compareTo(retainedIndex)
        else -> before.positions[selectedKey]?.compareTo(previousIndex) ?: 0
    }
    SideEffect {
        if (before == null || before.key != selectedKey || before.positions !== positions)
            previous = HistorySelection(selectedKey, positions)
    }
    val colors = MaterialTheme.colorScheme
    val today = localToday()
    val groups = remember(history) { readingHistoryByDay(history) }
    HistoryCoverWarmup(groups, repository, active && warmCovers, listState) { "work:" + it.sourceId + ":" + it.id }
    val focus = LocalFocusManager.current
    val motion = LocalMotionEnabled.current
    val placement = if (motion) spring<IntOffset>(MangaMotion.NavigationDamping, MangaMotion.NavigationStiffness) else null
    val arrival = remember { Animatable(0f) }
    LaunchedEffect(selectedKey, motion, active) {
        if (direction == 0 || !motion || !active) {
            arrival.snapTo(0f)
        } else {
            arrival.snapTo(direction.toFloat())
            arrival.animateTo(0f, tween(MangaMotion.Content, easing = MangaMotion.EnterEasing))
        }
    }
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(if (compact) 12.dp else 20.dp)) {
        val libraryPaper = if (compact) colors.onSurface.copy(alpha = .025f) else colors.surfaceContainerLow.copy(alpha = .82f)
        Box(Modifier.weight(.38f).fillMaxHeight().background(libraryPaper, RoundedCornerShape(if (compact) 10.dp else 15.dp))
            .padding(horizontal = if (compact) 3.dp else 8.dp, vertical = if (compact) 2.dp else 5.dp)) {
            LazyColumn(Modifier.fillMaxSize().padding(end = if (compact) 2.dp else 8.dp), state = listState,
                contentPadding = PaddingValues(bottom = 16.dp)) {
                if (header != null) item(key = "history-notice") { header() }
                groups.forEach { (date, records) ->
                    item(key = "date:$date") {
                        Text(readingHistoryDay(date, today), Modifier.animateItem(fadeInSpec = null, placementSpec = placement, fadeOutSpec = null)
                            .padding(start = 10.dp, top = if (compact) 4.dp else 10.dp,
                                bottom = if (compact) 3.dp else 7.dp).semantics { heading() },
                            style = if (compact) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelLarge,
                            color = colors.onSurfaceVariant)
                    }
                    items(records, key = { "work:" + it.historyBookKey() }) { record ->
                        val chosen = record.historyBookKey() == selectedKey
                        val interaction = remember { MutableInteractionSource() }
                        var resumeKey by remember { mutableStateOf<Key?>(null) }
                        val select = { onSelect(record.historyBookKey()) }
                        val rowSelection = if (compact) colors.onSurface.copy(alpha = .08f) else colors.primaryContainer
                        val selectionColor = animateColorAsState(
                            if (chosen) rowSelection else rowSelection.copy(alpha = 0f),
                            if (motion) tween(MangaMotion.Quick) else snap(), label = "history-row-selection")
                        val actions = if (!active) emptyList() else buildList {
                            add(DesktopMenuAction("继续阅读", icon = Icons.Outlined.AutoStories) { onContinue(record) })
                            onDetails?.let { open -> add(DesktopMenuAction("详情与目录", icon = Icons.Outlined.ViewList) { open(record.manga) }) }
                            add(DesktopMenuAction("移除阅读记录", icon = Icons.Outlined.DeleteOutline, destructive = true) { onRemove(record.manga.id) })
                        }
                        Box(Modifier.animateItem(fadeInSpec = null, placementSpec = placement, fadeOutSpec = null)) {
                            DesktopContextMenuArea(actions) {
                                SwipeToRemove(enabled = compact && active, onRemove = { onRemove(record.manga.id) },
                                    label = "移除阅读记录") {
                                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(9.dp))
                                    .drawBehind { drawRect(selectionColor.value) }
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
                                        onDoubleClick = if (compact) null else ({ onContinue(record) }))
                                    .motionPress(interaction, active, .99f).heightIn(min = 48.dp)
                                    .padding(horizontal = if (compact) 6.dp else 9.dp, vertical = if (compact) 4.dp else 7.dp),
                                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    MangaCover(record.manga, repository,
                                        Modifier.size(if (compact) 28.dp else 38.dp, if (compact) 40.dp else 53.dp)
                                            .mangaCoverCard(5.dp, shadowRadius = 2.dp))
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        Text(record.manga.title, style = MaterialTheme.typography.titleSmall,
                                            color = if (chosen && !compact) colors.onPrimaryContainer else colors.onSurface,
                                            fontWeight = if (chosen && compact) FontWeight.SemiBold else null,
                                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(mangaNumberText(recentReadingLocation(record)), style = MaterialTheme.typography.labelSmall,
                                            color = if (chosen && !compact) colors.onPrimaryContainer else colors.onSurfaceVariant,
                                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                                }
                            }
                        }
                    }
                }
            }
            if (!compact) DesktopVerticalScrollbar(listState, Modifier.align(Alignment.CenterEnd))
        }
        // One chapter-history loader owns the visible work, including halfway through a direction change.
        Box(Modifier.weight(.62f).fillMaxHeight().clipToBounds()) {
            key(selectedKey) {
                Column(Modifier.fillMaxSize().graphicsLayer {
                    val displacement = if (motion) arrival.value else 0f
                    translationY = displacement * 9.dp.toPx()
                    alpha = 1f - .16f * abs(displacement)
                }) {
                    val summary: @Composable () -> Unit = {
                        ReadingWorkLead(selectedRecord, repository, active, onContinue, onDetails,
                            prominent = compact, compact = compact)
                    }
                    if (!compact) {
                        summary()
                        Spacer(Modifier.height(15.dp))
                    }
                    ChapterHistoryContent(selectedRecord.manga, library, onContinue = { if (active) onContinue(it) },
                        embedded = true, lead = summary.takeIf { compact })
                }
            }
        }
    }
}
