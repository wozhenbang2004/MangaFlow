package dev.mangaflow.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Text
import androidx.compose.runtime.remember
import androidx.compose.runtime.MutableState
import dev.chrisbanes.haze.HazeState
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import dev.mangaflow.ui.motion.motionInputGate
import dev.mangaflow.ui.motion.motionPress
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.mangaflow.ui.motion.LocalPlatformAccessibilityPreferences
import dev.mangaflow.ui.motion.GlyphMotion
import dev.mangaflow.ui.motion.DesktopNavigationIcon
import dev.mangaflow.ui.motion.desktopGlyphMotion
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.MotionTabTreatment
import dev.mangaflow.ui.motion.MotionTabs
import dev.mangaflow.ui.motion.TabMeasurements
import dev.mangaflow.ui.motion.rememberTabLabelPixels

@Composable
internal fun DesktopLocalNavigation(
    destinations: List<DesktopDestination>,
    selectedIndex: Int,
    enabled: Boolean,
    zones: List<DesktopZone>,
    backdrop: HazeState,
    keyboardRequest: MutableState<Boolean>,
    onNavigate: (Int) -> Unit,
    onSearch: () -> Unit,
    searchLabel: String,
    sourcesLabel: String,
    onManageSources: (() -> Unit)?,
    onBack: (() -> Unit)?,
    onForward: (() -> Unit)?,
) {
    val pages = destinations.indices.filter { !destinations[it].utility }
    val titles = pages.map { destinations[it].title }
    val current = pages.indexOf(selectedIndex)
    val colors = MaterialTheme.colorScheme
    val contrast = LocalPlatformAccessibilityPreferences.current.increaseContrast
    val captionVisible = LocalDesktopWindowControlsPresent.current
    val density = LocalDensity.current
    val pixels = rememberTabLabelPixels(titles, 14.sp, FontWeight.SemiBold, FontWeight.Normal)
    val cells = remember(density, pixels) {
        with(density) { pixels.map { maxOf(44.dp, it.toDp() + 14.dp) } }
    }
    val fittedMinimum = cells.fold(0.dp) { sum, cell -> sum + cell }
    val minimum = (cells.maxOrNull() ?: 0.dp).plus(8.dp) * cells.size
    val scale = density.fontScale.coerceAtLeast(1f)
    val line = with(density) { 20.sp.toDp() }
    val rowHeight = maxOf(52.dp, line + 24.dp)
    val tools = destinations.indices.filter { destinations[it].utility }
    BoxWithConstraints(Modifier.fillMaxWidth().semantics { paneTitle = "专区导航" }) {
        val inset = if (maxWidth < 480.dp) 8.dp else MangaLayout.sidePadding(maxWidth)
        val end = if (captionVisible) maxOf(inset, 122.dp) else inset
        val available = (maxWidth - inset - end).coerceAtLeast(0.dp)
        val widePicker = exteriorTriggerWidth(scale).dp - 12.dp
        val compact = available < widePicker + maxOf(288.dp * scale, fittedMinimum + 84.dp)
        val picker = if (zones.isEmpty()) 0.dp else (if (compact) 48.dp else widePicker) + 12.dp
        // Reserve a real drag target even when the page tabs overflow the title bar.
        val handle = (available - picker - 40.dp).coerceIn(0.dp, 32.dp)
        val room = (available - picker - handle).coerceAtLeast(0.dp)
        val history = room >= minimum + 196.dp
        val historyWidth = if (history) 84.dp else 0.dp
        val hasSearch = room >= maxOf(142.dp, fittedMinimum + 76.dp) || room < fittedMinimum + 40.dp && room >= 142.dp
        val labelledSearch = room >= historyWidth + minimum + 232.dp * scale
        val searchWidth = when {
            labelledSearch -> 162.dp * scale
            hasSearch -> 36.dp
            else -> 0.dp
        }
        // Keep every destination intact. Move secondary actions into the menu first.
        val today = tools.firstOrNull { destinations[it].today }
            ?.takeIf { room >= minimum + historyWidth + searchWidth + 100.dp }
        val widthForTabs = (room - historyWidth - searchWidth - 40.dp -
            (if (today != null) 44.dp else 0.dp)).coerceAtLeast(0.dp)
        val showTabs = titles.isNotEmpty() && widthForTabs >= fittedMinimum
        val showIcons = widthForTabs >= minimum + 24.dp * titles.size + 24.dp
        val fullWidth = minOf(widthForTabs, minimum + (if (showIcons) 24.dp * titles.size else 0.dp))
        val fit = if (showTabs && !showIcons) {
            val gap = (fullWidth - fittedMinimum) / cells.size
            remember(pixels, cells, gap) { TabMeasurements(pixels, cells.map { it + gap }) }
        } else null
        val inMenu = (if (showTabs) tools else pages + tools).filterNot { it == today }
        val actions = buildList {
            if (!hasSearch) add(DesktopMenuAction(searchLabel, icon = Icons.Outlined.Search, onClick = onSearch))
            if (!history) {
                if (onBack != null) add(DesktopMenuAction("后退", icon = Icons.AutoMirrored.Outlined.ArrowBack, onClick = onBack))
                if (onForward != null) add(DesktopMenuAction("前进", icon = Icons.AutoMirrored.Outlined.ArrowForward, onClick = onForward))
            }
            if (onManageSources != null)
                add(DesktopMenuAction(sourcesLabel, icon = Icons.Outlined.Tune, onClick = onManageSources))
            inMenu.forEach { index ->
                val destination = destinations[index]
                add(DesktopMenuAction(destination.title, icon = destination.icon,
                    selected = if (destination.utility) null else index == selectedIndex) { onNavigate(index) })
            }
        }
        Row(Modifier.fillMaxWidth().height(rowHeight).padding(start = inset, end = end)
            .motionInputGate(enabled), verticalAlignment = Alignment.CenterVertically) {
            if (zones.isNotEmpty()) {
                DesktopProfileNavigation(zones, backdrop, keyboardRequest, compact = compact, enabled = enabled)
                Spacer(Modifier.width(12.dp))
            }
            if (history) {
                MotionIconButton({ onBack?.invoke() }, Modifier.size(36.dp), enabled && onBack != null,
                    tooltip = "后退 · Alt+←", glyphMotion = GlyphMotion.Back) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, "后退", Modifier.size(18.dp), tint = colors.onSurface)
                }
                MotionIconButton({ onForward?.invoke() }, Modifier.size(36.dp), enabled && onForward != null,
                    tooltip = "前进 · Alt+→", glyphMotion = GlyphMotion.Forward) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowForward, "前进", Modifier.size(18.dp), tint = colors.onSurface)
                }
                Spacer(Modifier.width(12.dp))
            }
            if (showTabs) {
                MotionTabs(current.coerceAtLeast(0), titles, { onNavigate(pages[it]) }, Modifier.width(fullWidth),
                    foreground = if (contrast) colors.onSurface else colors.primary,
                    muted = if (contrast) colors.onSurface else colors.onSurfaceVariant,
                    indicator = if (contrast) colors.onSurface else colors.primary,
                    selectionVisible = current >= 0, controlHeight = rowHeight - 10.dp, fontSize = 14.sp,
                    fullWidthIndicator = false, treatment = MotionTabTreatment.Underline, enabled = enabled, hoverLens = false,
                    selectedFontWeight = FontWeight.SemiBold, unselectedFontWeight = FontWeight.Normal, measurements = fit,
                    leadingIcon = if (!showIcons) null else { position, interaction, tint ->
                        DesktopNavigationIcon(destinations[pages[position]].icon, interaction, enabled, tint)
                    },
                    itemContent = { position, selected, tint ->
                        Text(titles[position], style = MaterialTheme.typography.labelLarge,
                            color = tint, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    })
            } else if (widthForTabs >= 44.dp && selectedIndex in destinations.indices) {
                Text(destinations[selectedIndex].title, Modifier.widthIn(max = widthForTabs), maxLines = 1,
                    style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold,
                    overflow = TextOverflow.Ellipsis, color = colors.onSurface)
            }
            DesktopWindowDragArea(Modifier.weight(1f).height(rowHeight))
            if (today != null) {
                val destination = destinations[today]
                MotionIconButton({ onNavigate(today) }, Modifier.size(36.dp), enabled,
                    tooltip = "我的今天 · Ctrl+Shift+K") {
                    Icon(destination.icon, "我的今天", Modifier.size(19.dp), tint = colors.onSurface)
                }
                Spacer(Modifier.width(8.dp))
            }
            if (labelledSearch) {
                val interaction = remember { MutableInteractionSource() }
                Row(Modifier.width(searchWidth).height(rowHeight - 18.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (contrast) colors.surfaceContainerHighest else colors.onSurface.copy(alpha = .06f))
                    .clickable(interactionSource = interaction, indication = null, enabled = enabled, role = Role.Button,
                        onClick = onSearch)
                    .motionPress(interaction, enabled, pressedScale = 1f).padding(start = 10.dp, end = 6.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Outlined.Search, null, Modifier.size(16.dp)
                        .desktopGlyphMotion(interaction, enabled, GlyphMotion.Search), tint = colors.onSurfaceVariant)
                    Text(searchLabel, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge,
                        color = colors.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    DesktopShortcutHint("Ctrl+K")
                }
            } else if (hasSearch) {
                MotionIconButton(onSearch, enabled = enabled, modifier = Modifier.size(36.dp),
                    tooltip = "$searchLabel · Ctrl+K", glyphMotion = GlyphMotion.Search) {
                    Icon(Icons.Outlined.Search, searchLabel, Modifier.size(19.dp), tint = colors.onSurface)
                }
            }
            if (room >= 40.dp) Spacer(Modifier.width(8.dp))
            DesktopMoreButton(actions, label = if (showTabs) "专区工具与账号" else "专区导航、工具与账号")
        }
    }
}
