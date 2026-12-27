package dev.mangaflow.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.MangaMotion
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import dev.mangaflow.ui.motion.MotionTextButton
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.mangaflow.ui.motion.MotionTabTreatment
import dev.mangaflow.ui.motion.MotionTabs
import dev.mangaflow.ui.motion.TabMeasurements
import dev.mangaflow.ui.motion.rememberTabLabelPixels

/** In a constrained header the menu is the only overflow affordance. Keep its
 * width independent of selection and keep the active item accessible by name. */
@Composable
internal fun ChoiceMenu(
    labels: List<String>, selected: Int, onSelect: (Int) -> Unit, enabled: Boolean,
    modifier: Modifier = Modifier, captions: List<String> = labels, height: Dp = 44.dp,
    accent: Color = MaterialTheme.colorScheme.primary, muted: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    prefixCount: Int = 0, selectable: List<Boolean>? = null, allowReselect: Boolean = false,
    symbol: (@Composable (Int) -> Unit)? = null,
) {
    if (labels.isEmpty()) return
    var open by remember(labels, enabled, prefixCount) { mutableStateOf(false) }
    val trigger = remember { FocusRequester() }
    var restore by remember(labels, enabled, prefixCount) { mutableStateOf(false) }
    var present by remember { mutableStateOf(false) }
    // A command can transfer focus to a new route or a text field. Only an
    // explicit keyboard dismissal should return it to the previous trigger.
    LaunchedEffect(open, present, restore, enabled) {
        if (restore && enabled && !open && !present) {
            trigger.requestFocus()
            restore = false
        }
    }
    val turn = animateFloatAsState(if (open) 180f else 0f,
        if (LocalMotionEnabled.current) tween(MangaMotion.Quick) else snap(), label = "choice-chevron")
    val current = selected in prefixCount..labels.lastIndex
    val name = if (current) labels[selected] else if (prefixCount == 0) "选择" else "更多"
    val ink = if (current) accent else muted
    val description = if (current) captions.getOrNull(selected) ?: name else "更多选项"
    Box(modifier, contentAlignment = Alignment.CenterStart) {
        MotionTextButton({ restore = false; open = !open },
            Modifier.heightIn(min = height).focusRequester(trigger).onPreviewKeyEvent { event ->
                if (enabled && !open && event.isAltPressed && !event.isCtrlPressed && !event.isMetaPressed &&
                    !event.isShiftPressed && event.key == Key.DirectionDown && event.type == KeyEventType.KeyDown) {
                    restore = false
                    open = true
                    true
                } else false
            }.semantics {
                contentDescription = description
                stateDescription = if (open) "选项已展开" else "选项已收起"
            }, enabled = enabled, contentPadding = PaddingValues(horizontal = 6.dp)) {
            if (current && symbol != null) symbol(selected)
            Text(name, Modifier.weight(1f, fill = false), color = ink, fontSize = 14.sp,
                fontWeight = if (current) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Icon(Icons.Outlined.ExpandMore, null, Modifier.size(18.dp).graphicsLayer { rotationZ = turn.value }, tint = ink)
        }
        val latestLabels by rememberUpdatedState(labels)
        val currentIndex by rememberUpdatedState(selected)
        val pick by rememberUpdatedState(onSelect)
        val available by rememberUpdatedState(enabled)
        val options by rememberUpdatedState(selectable)
        val repeat by rememberUpdatedState(allowReselect)
        // Nothing in an unopened selector needs the complete list of menu nodes.
        if (open || present) {
            val entries = remember(labels, captions, selected, prefixCount, selectable) {
                labels.indices.drop(prefixCount).map { index ->
                    ActionMenuEntry(captions.getOrNull(index) ?: labels[index],
                        enabled = selectable?.getOrNull(index) != false, selected = index == selected) {
                        if (available && latestLabels == labels && options?.getOrNull(index) != false &&
                            (repeat || currentIndex != index)) pick(index)
                    }
                }
            }
            AnchoredActionMenu(open, entries, { open = false }, alignToStart = true,
                onPresenceChange = { present = it }, onKeyboardDismiss = { open = false; restore = true })
        }
    }
}

/** Measure the two label weights before deciding whether all choices fit. Keep
 * source marks and a full target on touch, including when text is enlarged. */
@Composable
internal fun FittedChoiceTabs(
    labels: List<String>, selected: Int, choose: (Int) -> Unit, enabled: Boolean, modifier: Modifier,
    height: Dp = 44.dp, symbol: (@Composable (Int) -> Unit)? = null,
    treatment: MotionTabTreatment = MotionTabTreatment.Soft, captions: List<String> = labels,
    fontSize: androidx.compose.ui.unit.TextUnit = 13.sp,
    indicator: Color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (treatment == MotionTabTreatment.Underline) .68f else .10f),
    hoverLens: Boolean = false,
) {
    if (labels.isEmpty()) return
    val density = LocalDensity.current
    BoxWithConstraints(modifier) {
        val possible = labels.size <= 12 && maxWidth >= 44.dp * labels.size
        val pixels = if (possible) rememberTabLabelPixels(labels, fontSize, FontWeight.SemiBold, FontWeight.Medium)
            else emptyList()
        val cells = pixels.map { width ->
            maxOf(44.dp, with(density) { width.toDp() } + if (symbol != null) 35.dp else 14.dp)
        }
        val minimum = if (hoverLens) (cells.maxOrNull() ?: 0.dp) * labels.size
            else cells.fold(0.dp) { total, width -> total + width }
        if (possible && minimum <= maxWidth) {
            MotionTabs(selected, labels, choose, Modifier.fillMaxWidth(), enabled = enabled, controlHeight = height,
                treatment = treatment, indicator = indicator, selectedFontWeight = FontWeight.SemiBold, fontSize = fontSize,
                selectionVisible = selected in labels.indices, singleAndroidTouchFeedback = true, hoverLens = hoverLens,
                measurements = TabMeasurements(pixels, cells), tooltips = captions, itemContent = { index, current, color ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        symbol?.invoke(index)
                        Text(labels[index], color = color, fontSize = fontSize, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            fontWeight = if (current) FontWeight.SemiBold else FontWeight.Medium)
                    }
                })
        } else ChoiceMenu(labels, selected, choose, enabled, Modifier.fillMaxWidth(), height = height, captions = captions,
            accent = MaterialTheme.colorScheme.onSurface, symbol = symbol)
    }
}

/** One stable selection rail for collection filters. The action slot lives outside the viewport. */
@Composable
internal fun CollectionTabs(
    labels: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    counts: List<Int?>? = null,
    unit: String = "部",
    descriptions: List<String> = labels,
    accent: Color = MaterialTheme.colorScheme.primary,
    muted: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    if (labels.isEmpty()) return
    val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    val captions = remember(descriptions, counts, unit) {
        descriptions.mapIndexed { i, name ->
            counts?.getOrNull(i)?.let { "$name，$it $unit" } ?: name
        }
    }
    val density = LocalDensity.current
    val pixels = rememberTabLabelPixels(labels, 14.sp, FontWeight.SemiBold, FontWeight.Medium)
    val cells = remember(pixels, density) {
        with(density) { pixels.map { maxOf(44.dp, it.toDp() + 12.dp) } }
    }
    val minimum = cells.fold(0.dp) { sum, width -> sum + width }
    // Count changes never displace a label. Drop the entire count column before
    // considering overflow, keeping its accessible name in both layouts.
    val number = 38.dp * scale
    BoxWithConstraints(modifier) {
        // Keep a stable prefix only if there is room for the widest remaining
        // name and a complete arrow button. No tab is cut in two or panned.
        val overflow = maxWidth < minimum
        val visible = if (!overflow) labels.size else {
            var before = 0.dp
            var count = 0
            val menu = maxOf(44.dp, (cells.maxOrNull() ?: 44.dp) + 22.dp)
            for (cell in cells) {
                if (before + cell + menu > maxWidth) break
                before += cell
                count++
            }
            count.takeIf { it >= 2 } ?: 0
        }
        val withCounts = !overflow && counts != null && maxWidth >= minimum + number * labels.size
        val extra = if (withCounts) number else 0.dp
        val natural = cells.take(visible).fold(0.dp) { sum, cell -> sum + cell + extra }
        val width = if (overflow) natural else minOf(maxWidth, natural + 18.dp * scale * labels.size)
        val gap = extra + (width - natural).coerceAtLeast(0.dp) / visible.coerceAtLeast(1)
        val fit = remember(cells, gap, pixels, visible) {
            TabMeasurements(pixels.take(visible), cells.take(visible).map { it + gap })
        }
        Row(Modifier.width(if (overflow) maxWidth else width), verticalAlignment = Alignment.CenterVertically) {
            if (visible > 0) MotionTabs(selected, labels.take(visible), onSelect, Modifier.width(width),
                controlHeight = 44.dp, treatment = MotionTabTreatment.Underline, fontSize = 14.sp,
                foreground = accent, indicator = accent, muted = muted, selectionVisible = selected in 0 until visible,
                tooltips = captions.take(visible), enabled = enabled, selectedFontWeight = FontWeight.SemiBold, measurements = fit,
                itemContent = { index, chosen, ink ->
                    Row(Modifier.clearAndSetSemantics { contentDescription = captions[index] },
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(labels[index], fontSize = 14.sp, maxLines = 1, color = ink,
                            fontWeight = if (chosen) FontWeight.SemiBold else FontWeight.Medium)
                        if (withCounts) Box(Modifier.width(32.dp * scale), contentAlignment = Alignment.CenterStart) {
                            counts?.getOrNull(index)?.let { n ->
                                Text(if (n > 999) "999+" else n.toString(), color = if (chosen) accent else muted,
                                    fontSize = 12.sp, maxLines = 1)
                            }
                        }
                    }
                })
            if (overflow) ChoiceMenu(labels, selected, onSelect, enabled, Modifier.weight(1f), captions,
                accent = accent, muted = muted, prefixCount = visible)
        }
    }
}
