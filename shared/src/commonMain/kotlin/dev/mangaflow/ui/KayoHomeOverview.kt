package dev.mangaflow.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.mangaflow.platform.formatInstantMillis
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.LocalPlatformAccessibilityPreferences
import dev.mangaflow.ui.motion.MangaMotion
import dev.mangaflow.ui.motion.motionPress
import dev.mangaflow.ui.platform.localDateAt
import dev.mangaflow.ui.platform.localToday

private val HomeOverviewInk = Color(0xFFF9F7F4)
private val HomeOverviewQuiet = Color(0xFFC5CAD4)
private val HomeDock = Color(0xFF191D25)
internal val KayoHomeModuleOrder = listOf(KayoHomeModule.MANGA, KayoHomeModule.ADULT, KayoHomeModule.NOVEL,
    KayoHomeModule.ANIME, KayoHomeModule.GALGAME)

/** A single navigation row; no second feed or vertical scroll surface. */
@Composable
internal fun KayoHomeOverview(
    items: List<KayoHomeItem>,
    active: Boolean,
    loading: Boolean,
    onOpenModule: (KayoHomeModule) -> Unit,
    modifier: Modifier = Modifier,
    unavailable: Set<KayoHomeModule> = emptySet(),
    overArtwork: Boolean = false,
    selectedModule: KayoHomeModule? = null,
) {
    val iconRail = overArtwork && useQuietLandscapeHeader()
    val inputMode = LocalInputModeManager.current.inputMode
    var focusedModule by remember { mutableStateOf<KayoHomeModule?>(null) }
    LaunchedEffect(iconRail, active, inputMode) {
        if (!iconRail || !active || inputMode == InputMode.Touch) focusedModule = null
    }
    val labelledModule = focusedModule?.takeIf { active } ?: selectedModule ?: KayoHomeModuleOrder.first()
    val latest = remember(items) {
        items.asSequence().filter { it.updatedAt > 0L && it.title.isNotBlank() }
            .groupBy(KayoHomeItem::module)
            .mapValues { (_, records) ->
                records.maxWithOrNull(compareBy<KayoHomeItem> { it.updatedAt }.thenBy { it.key })
            }
    }
    BoxWithConstraints(modifier.fillMaxWidth().then(if (overArtwork) Modifier else Modifier.background(HomeDock)),
        contentAlignment = if (overArtwork) Alignment.CenterStart else Alignment.Center) {
        val density = LocalDensity.current
        val fontScale = density.fontScale.coerceAtLeast(1f)
        val showActivity = !overArtwork && maxWidth >= 900.dp * fontScale && maxHeight >= 480.dp
        val widths = if (iconRail) List(KayoHomeModuleOrder.size) { 48.dp } else if (overArtwork) {
            val measure = rememberTextMeasurer()
            val style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
            KayoHomeModuleOrder.map { module ->
                val textWidth = measure.measure(module.title, style, maxLines = 1).size.width
                maxOf(48.dp, with(density) { textWidth.toDp() } + 22.dp)
            }
        } else {
            val minWidth = 62.dp * fontScale
            val maxCellWidth = if (showActivity) 230.dp else 146.dp
            val available = maxWidth / KayoHomeModuleOrder.size
            val width = if (available < minWidth) minWidth else available.coerceAtMost(maxCellWidth)
            List(KayoHomeModuleOrder.size) { width }
        }
        val totalWidth = widths.fold(0.dp) { total, width -> total + width }
        val gapCount = KayoHomeModuleOrder.lastIndex
        val gap = when {
            iconRail -> 2.dp
            overArtwork -> ((maxWidth - totalWidth) / gapCount).coerceIn(4.dp, 8.dp)
            else -> 0.dp
        }
        val railWidth = totalWidth + gap * gapCount
        val labelStyle = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
        val labelGap = 8.dp
        val labelWidth = if (iconRail) {
            val measure = rememberTextMeasurer()
            val longestLabel = KayoHomeModuleOrder.maxOf { measure.measure(it.title, labelStyle, maxLines = 1).size.width }
            minOf(with(density) { longestLabel.toDp() } + 2.dp, (maxWidth - 48.dp - labelGap).coerceAtLeast(0.dp))
        } else 0.dp
        val viewport = if (iconRail) (maxWidth - labelWidth - labelGap).coerceAtLeast(0.dp) else maxWidth
        val scrollState = rememberScrollState()
        LaunchedEffect(iconRail, labelledModule, viewport, railWidth, density) {
            if (!iconRail || viewport >= railWidth) return@LaunchedEffect
            val index = KayoHomeModuleOrder.indexOf(labelledModule)
            val target = with(density) {
                val start = ((48.dp + gap) * index).roundToPx()
                val end = start + 48.dp.roundToPx()
                when {
                    start < scrollState.value -> start
                    end > scrollState.value + viewport.roundToPx() -> end - viewport.roundToPx()
                    else -> scrollState.value
                }.coerceAtLeast(0)
            }
            if (target != scrollState.value) scrollState.scrollTo(target)
        }
        val rail = if (railWidth > viewport) Modifier.width(viewport).horizontalScroll(scrollState)
            else Modifier
        Row(horizontalArrangement = Arrangement.spacedBy(labelGap), verticalAlignment = Alignment.CenterVertically) {
            Row(rail, horizontalArrangement = Arrangement.spacedBy(gap, Alignment.Start),
                verticalAlignment = Alignment.CenterVertically) {
                KayoHomeModuleOrder.forEachIndexed { index, module ->
                    key(module) {
                        val item = latest[module]
                        val time = item?.let { point -> remember(point.updatedAt) { kayoOverviewTime(point.updatedAt) } }
                        val caption = when {
                            item != null -> listOfNotNull(item.title, item.detail, time).joinToString(" · ")
                            module in unavailable -> "上次记录暂时无法读取"
                            loading -> "正在读取记录"
                            else -> "暂无活动"
                        }
                        KayoHomeModuleCell(module, caption, widths[index], showActivity, active, overArtwork,
                            isCurrentWorkModule = module == selectedModule, iconOnly = iconRail,
                            highlighted = module == labelledModule,
                            onKeyboardFocus = { focusedModule = module },
                            onBlur = { if (focusedModule == module) focusedModule = null }) { onOpenModule(module) }
                    }
                }
            }
            if (iconRail) Text(labelledModule.title, Modifier.width(labelWidth).clearAndSetSemantics { },
                color = HomeOverviewInk, style = labelStyle, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun KayoHomeModuleCell(
    module: KayoHomeModule,
    caption: String,
    width: Dp,
    showActivity: Boolean,
    active: Boolean,
    overArtwork: Boolean,
    isCurrentWorkModule: Boolean,
    iconOnly: Boolean,
    highlighted: Boolean,
    onKeyboardFocus: () -> Unit,
    onBlur: () -> Unit,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val hitArea = Modifier.width(width).heightIn(min = 48.dp)
        .then(if (iconOnly) Modifier.onFocusChanged { if (!it.isFocused) onBlur() } else Modifier)
        .then(kayoHomeFocusTarget("module:${module.name}", active, onClick, onKeyboardFocus.takeIf { iconOnly }))
        .clickable(enabled = active, interactionSource = interaction, indication = null, role = Role.Button,
            onClickLabel = "打开${module.title}", onClick = onClick)
        .semantics {
            if (iconOnly) {
                contentDescription = module.title
                selected = isCurrentWorkModule
            }
            if (!showActivity) stateDescription = if (isCurrentWorkModule) "当前作品所在分区，$caption" else caption
        }
        .motionPress(interaction, enabled = active, pressedScale = .96f)
    if (iconOnly) {
        val accessibility = LocalPlatformAccessibilityPreferences.current
        val solid = accessibility.increaseContrast || accessibility.reduceTransparency
        Box(hitArea, contentAlignment = Alignment.Center) {
            val face = if (highlighted) Modifier.background(
                if (solid) HomeDock else HomeOverviewInk.copy(alpha = .15f), RoundedCornerShape(10.dp)) else Modifier
            Box(Modifier.size(30.dp).then(face), contentAlignment = Alignment.Center) {
                Icon(module.icon, null, Modifier.size(18.dp),
                    tint = if (highlighted || accessibility.increaseContrast) HomeOverviewInk else HomeOverviewQuiet)
            }
            if (isCurrentWorkModule) Box(Modifier.align(Alignment.BottomCenter)
                .padding(bottom = 4.dp).size(10.dp, 2.dp).background(HomeOverviewInk, CircleShape))
        }
    } else if (overArtwork) {
        val accessibility = LocalPlatformAccessibilityPreferences.current
        val selection by animateFloatAsState(
            if (isCurrentWorkModule) 1f else 0f,
            animationSpec = if (LocalMotionEnabled.current && !accessibility.increaseContrast && !accessibility.reduceTransparency)
                tween(MangaMotion.Quick, easing = MangaMotion.EnterEasing) else snap(),
            label = "kayo-home-module-selection",
        )
        val solid = accessibility.reduceTransparency || accessibility.increaseContrast
        val shape = RoundedCornerShape(16.dp)
        val fill = if (solid) HomeDock.copy(alpha = selection) else HomeOverviewInk.copy(alpha = .15f * selection)
        val outline = HomeOverviewInk.copy(alpha = (if (accessibility.increaseContrast) .78f else .27f) * selection)
        val ink = if (accessibility.increaseContrast) HomeOverviewInk else lerp(HomeOverviewQuiet, HomeOverviewInk, selection)
        Box(hitArea, contentAlignment = Alignment.Center) {
            val label = Modifier.background(fill, shape).border(1.dp, outline, shape)
                .padding(horizontal = 10.dp, vertical = 6.dp)
            Text(module.title, label, color = ink, style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    } else {
        Column(hitArea.padding(horizontal = 3.dp, vertical = 5.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center) {
            Icon(module.icon, null, Modifier.size(17.dp), tint = HomeOverviewQuiet)
            Text(module.title, color = HomeOverviewInk, style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (showActivity) Text(caption, color = HomeOverviewQuiet, style = MaterialTheme.typography.labelSmall,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

private fun kayoOverviewTime(stamp: Long): String {
    val pattern = if (localDateAt(stamp).year == localToday().year) "MM-dd HH:mm" else "yyyy-MM-dd HH:mm"
    return formatInstantMillis(stamp, pattern)
}
