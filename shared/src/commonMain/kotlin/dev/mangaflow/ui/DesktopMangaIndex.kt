package dev.mangaflow.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.mangaflow.data.Manga
import dev.mangaflow.data.MangaRepository
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.LocalPlatformAccessibilityPreferences
import dev.mangaflow.ui.motion.MangaMotion
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.motion.motionPress

/** A pointer may move between books without changing the last selection. Keep
 * that mark visible after a return, and use a separate ring for keyboard focus. */
@Composable
internal fun Modifier.catalogueRowFeedback(
    interaction: MutableInteractionSource, chosen: Boolean = false, rule: Boolean = false,
): Modifier {
    val colors = MaterialTheme.colorScheme
    val contrast = LocalPlatformAccessibilityPreferences.current.increaseContrast
    val keyboard by interaction.collectIsFocusedAsState()
    val hovered = platformKind == PlatformKind.DESKTOP && interaction.collectIsHoveredAsState().value
    val amount = animateFloatAsState(when {
        keyboard || chosen -> if (contrast) .16f else .085f
        hovered -> if (contrast) .10f else .047f
        else -> 0f
    }, if (LocalMotionEnabled.current) tween(MangaMotion.Quick) else snap(), label = "catalogue-row-ink")
    val ink = if (contrast) colors.onSurface else colors.primary
    return drawBehind {
        val corner = CornerRadius(9.dp.toPx())
        if (amount.value > 0f) drawRoundRect((if (keyboard || chosen) ink else colors.onSurface)
            .copy(alpha = amount.value), cornerRadius = corner)
        if (chosen) {
            val stroke = 3.dp.toPx()
            val top = size.height * .23f
            val x = if (layoutDirection == LayoutDirection.Rtl) size.width - stroke else 0f
            drawRoundRect(ink, Offset(x, top), Size(stroke, size.height - 2f * top), CornerRadius(stroke))
        }
        if (keyboard) drawRoundRect(ink, cornerRadius = corner,
            style = androidx.compose.ui.graphics.drawscope.Stroke(if (contrast) 2.dp.toPx() else 1.dp.toPx()))
        else if (rule && !chosen && !hovered) drawLine(colors.onSurface.copy(alpha = if (contrast) .24f else .08f),
            Offset(8.dp.toPx(), size.height), Offset(size.width - 8.dp.toPx(), size.height), 1f)
    }
}

/** Measure the remaining workspace after the app navigation has taken its share. */
@Composable
internal fun fitsDesktopIndex(width: Dp, minimum: Dp = 720.dp): Boolean =
    platformKind == PlatformKind.DESKTOP && width >= minimum * LocalDensity.current.fontScale.coerceAtLeast(1f)

@Composable
internal fun DesktopIndexColumns(
    modifier: Modifier = Modifier,
    ordinalWidth: Dp = 0.dp,
    ordinal: @Composable () -> Unit = {},
    work: @Composable () -> Unit,
    detail: @Composable () -> Unit,
    figure: (@Composable () -> Unit)? = null,
    action: @Composable () -> Unit = {},
) {
    Row(modifier.fillMaxWidth().padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        if (ordinalWidth > 0.dp) Box(Modifier.width(ordinalWidth)) { ordinal() }
        Box(Modifier.weight(if (figure == null) .64f else .50f).padding(end = 16.dp)) { work() }
        Box(Modifier.weight(if (figure == null) .36f else .26f).padding(end = 12.dp)) { detail() }
        if (figure != null) Box(Modifier.weight(.24f)) { figure() }
        Box(Modifier.width(38.dp), contentAlignment = Alignment.CenterEnd) { action() }
    }
}

@Composable
internal fun DesktopIndexLabels(detail: String, figure: String?, ordinalWidth: Dp = 0.dp,
    modifier: Modifier = Modifier) {
    val ink = MaterialTheme.colorScheme.onSurface.copy(alpha =
        if (LocalPlatformAccessibilityPreferences.current.increaseContrast) .35f else .13f)
    DesktopIndexColumns(modifier.heightIn(min = 34.dp).drawBehind {
        drawLine(ink, Offset(0f, size.height), Offset(size.width, size.height), 1f)
    }.padding(bottom = 5.dp), ordinalWidth,
        ordinal = { DesktopIndexNote("位次") }, work = { DesktopIndexNote("作品") },
        detail = { DesktopIndexNote(detail) }, figure = if (figure != null) ({ DesktopIndexNote(figure) }) else null)
}

@Composable
internal fun DesktopIndexNote(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
internal fun DesktopIndexWork(manga: Manga, cover: @Composable (Modifier) -> Unit, subtitle: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(13.dp)) {
        cover(Modifier.size(48.dp, 68.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(manga.title, style = browseTitleStyle(16.sp, 21.sp), maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (subtitle.isNotBlank()) DesktopIndexNote(subtitle)
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun DesktopBrowseIndexRow(
    manga: Manga,
    repository: MangaRepository,
    placement: String,
    subtitle: String = manga.authors.take(3).joinToString(" / "),
    detail: @Composable () -> Unit,
    figure: (@Composable () -> Unit)?,
    ordinalWidth: Dp = 0.dp,
    ordinal: @Composable () -> Unit = {},
    onLongClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    onOpen: () -> Unit,
) {
    val interaction = remember(manga.id) { MutableInteractionSource() }
    val transition = LocalMangaCoverTransition.current
    DesktopIndexColumns(modifier.catalogueRowFeedback(interaction, rule = true)
        .browseIntentWarmup(manga, repository, interaction)
        .combinedClickable(interactionSource = interaction, indication = null, role = Role.Button,
            onClickLabel = "查看${manga.title}", onLongClickLabel = if (onLongClick != null) "漫画操作" else null,
            onLongClick = onLongClick, onClick = {
                transition?.select?.invoke(MangaCoverKey(manga.id, placement))
                onOpen()
            })
        .motionPress(interaction, pressedScale = .997f).padding(vertical = 9.dp), ordinalWidth, ordinal,
        work = { DesktopIndexWork(manga, cover = { frame ->
            MangaCover(manga, repository, frame.mangaSharedCover(manga.id, placement).mangaCoverCard(5.dp))
        }, subtitle = subtitle) }, detail = detail, figure = figure)
}

/** Native filter options remain available while the independent catalogue is scrolled. */
@Composable
internal fun DesktopCatalogueSidebar(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val scroll = rememberScrollState()
    val colors = MaterialTheme.colorScheme
    val edge = colors.onSurface.copy(alpha = if (LocalPlatformAccessibilityPreferences.current.increaseContrast) .30f else .1f)
    Box(modifier.fillMaxHeight().background(colors.surfaceContainerLow).drawBehind {
        val x = if (layoutDirection == LayoutDirection.Rtl) 0f else size.width
        drawLine(edge, Offset(x, 0f), Offset(x, size.height), 1f)
    }) {
        Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(start = 17.dp, end = 18.dp, top = 17.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp), content = content)
        DesktopVerticalScrollbar(scroll, Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(6.dp))
    }
}

@Composable
internal fun DesktopFilterHeading(text: String) {
    Text(text, Modifier.semantics { heading() }, color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DesktopFilterOptions(heading: String, labels: List<String>, selection: Int, enabled: Boolean,
    onChoose: (Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val motion = LocalMotionEnabled.current
    val contrast = LocalPlatformAccessibilityPreferences.current.increaseContrast
    val direction = LocalLayoutDirection.current
    val focuses = remember(labels) { List(labels.size) { FocusRequester() } }
    var measured by remember(labels) { mutableStateOf<Pair<Int, Rect>?>(null) }
    var lastIndex by remember(labels) { mutableIntStateOf(-1) }
    val marker = remember(labels) { Animatable(Rect.Zero, Rect.VectorConverter) }
    val ink = remember(labels) { Animatable(1f) }
    val wash = colors.primary.copy(alpha = if (contrast) .21f else .11f)
    val target = measured?.takeIf { it.first == selection }?.second
    LaunchedEffect(selection, target, motion) {
        if (!motion || selection !in labels.indices) {
            lastIndex = -1
            return@LaunchedEffect
        }
        if (target == null) return@LaunchedEffect
        val previous = lastIndex
        lastIndex = selection
        val destinationOnSameRow = previous >= 0 && marker.value.center.y in target.top..target.bottom
        if (previous >= 0 && previous != selection && destinationOnSameRow) {
            ink.snapTo(1f)
            marker.animateTo(target, spring(MangaMotion.NavigationDamping, MangaMotion.NavigationStiffness))
        } else {
            // A resize follows the new layout immediately; changing rows settles at the
            // destination without painting a diagonal path across unrelated filters.
            marker.snapTo(target)
            if (previous >= 0 && previous != selection) {
                ink.snapTo(.36f)
                ink.animateTo(1f, tween(MangaMotion.Quick))
            } else ink.snapTo(1f)
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        DesktopFilterHeading(heading)
        FlowRow(Modifier.fillMaxWidth().selectableGroup().drawBehind {
            val box = marker.value
            if (motion && lastIndex >= 0 && selection in labels.indices && box.width > 0f) {
                val inset = minOf(4.dp.toPx(), box.height * .12f)
                val height = (box.height - 2f * inset).coerceAtLeast(0f)
                drawRoundRect(wash.copy(alpha = wash.alpha * ink.value), Offset(box.left, box.top + inset),
                    Size(box.width, height), CornerRadius(height / 2f))
            }
        }, horizontalArrangement = Arrangement.spacedBy(3.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            labels.forEachIndexed { index, label ->
                val chosen = index == selection
                val bounds = if (chosen && motion) Modifier.onGloballyPositioned { coords ->
                    val origin = coords.positionInParent()
                    measured = index to Rect(origin.x, origin.y, origin.x + coords.size.width, origin.y + coords.size.height)
                } else Modifier
                MotionTextButton(onClick = { if (!chosen) onChoose(index) }, enabled = enabled,
                    modifier = Modifier.heightIn(min = 32.dp).then(bounds).focusRequester(focuses[index])
                        .onPreviewKeyEvent { event ->
                            if (!enabled || event.isCtrlPressed || event.isAltPressed || event.isMetaPressed || event.isShiftPressed) false
                            else {
                                val next = when (event.key) {
                                    Key.MoveHome -> 0
                                    Key.MoveEnd -> labels.lastIndex
                                    Key.DirectionLeft -> index + if (direction == LayoutDirection.Ltr) -1 else 1
                                    Key.DirectionRight -> index + if (direction == LayoutDirection.Ltr) 1 else -1
                                    else -> return@onPreviewKeyEvent false
                                }.coerceIn(0, labels.lastIndex)
                                if (event.type == KeyEventType.KeyDown && next != index) focuses[next].requestFocus()
                                true
                            }
                        }.semantics { role = Role.RadioButton; selected = chosen },
                    contentPadding = PaddingValues(horizontal = 9.dp, vertical = 4.dp),
                    colors = ButtonDefaults.textButtonColors(
                        containerColor = if (chosen && (!motion || lastIndex < 0)) wash else Color.Transparent,
                        contentColor = if (chosen) colors.primary else colors.onSurface)) {
                    Text(label, style = MaterialTheme.typography.bodySmall,
                        fontWeight = if (chosen) FontWeight.SemiBold else FontWeight.Normal, maxLines = 2,
                        overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}
