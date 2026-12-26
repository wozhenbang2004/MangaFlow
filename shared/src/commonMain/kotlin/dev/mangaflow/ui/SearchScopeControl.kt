package dev.mangaflow.ui

import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Label
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.PersonOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.chrisbanes.haze.HazeState
import androidx.compose.material.icons.outlined.Translate
import dev.mangaflow.data.SearchTarget
import dev.mangaflow.ui.motion.FeelEvent
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.MangaMotion
import dev.mangaflow.ui.motion.MotionTabTreatment
import dev.mangaflow.ui.motion.MotionTabs
import dev.mangaflow.ui.motion.motionInputGate
import dev.mangaflow.ui.motion.motionPress
import dev.mangaflow.ui.motion.rememberFeelFeedback

/** The existing beUI right-anchor reveal around the existing Ovio scope selector. */
@Composable
internal fun SearchScopeControl(
    target: SearchTarget,
    expanded: Boolean,
    enabled: Boolean,
    copyOnly: Boolean,
    backdrop: HazeState,
    maxWidth: Dp,
    onExpandedChange: (Boolean) -> Unit,
    onTarget: (SearchTarget) -> Unit,
    modifier: Modifier = Modifier,
    translationGroupAvailable: Boolean = true,
    titleAndTagsOnly: Boolean = false,
) {
    val targets = remember(translationGroupAvailable, titleAndTagsOnly) {
        if (titleAndTagsOnly) listOf(SearchTarget.TITLE, SearchTarget.TAG)
        else listOf(SearchTarget.TITLE, SearchTarget.AUTHOR, SearchTarget.TAG) +
            if (translationGroupAvailable) listOf(SearchTarget.TRANSLATION_GROUP) else emptyList()
    }
    val labels = remember(translationGroupAvailable, titleAndTagsOnly) {
        if (titleAndTagsOnly) listOf("作品", "标签")
        else listOf("作品", "作者", "标签") + if (translationGroupAvailable) listOf("汉化组") else emptyList()
    }
    val selected = targets.indexOf(target).coerceAtLeast(0)
    val direction = LocalLayoutDirection.current
    val motion = LocalMotionEnabled.current
    val feedback = rememberFeelFeedback()
    val interaction = remember { MutableInteractionSource() }
    val transition = updateTransition(expanded && enabled, label = "search-scope")
    val reveal = transition.animateFloat(transitionSpec = {
        if (motion) spring(maxOf(1f, MangaMotion.SearchDamping), MangaMotion.SearchStiffness) else snap()
    }, label = "search-scope-reveal") { if (it) 1f else 0f }
    val progress = remember(reveal) { derivedStateOf { reveal.value.coerceIn(0f, 1f) } }
    val density = LocalDensity.current
    val style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold)
    val measurer = rememberTextMeasurer()
    val labelSlot = remember(style, labels, measurer, density) {
        derivedStateOf {
            val widest = labels.maxOf { measurer.measure(it, style, maxLines = 1).size.width }
            with(density) { maxOf(48.dp, widest.toDp() + 14.dp) }
        }
    }
    val showWords = maxWidth >= labelSlot.value * targets.size && with(density) { style.lineHeight.toDp() <= 26.dp }
    val fullWidth = minOf((if (showWords) labelSlot.value else 44.dp) * targets.size, maxWidth.coerceAtLeast(44.dp))
    // A clipped tab must not accept a press meant for the old scope icon.
    val choicesReady by remember(fullWidth, progress) {
        derivedStateOf { (fullWidth - 44.dp) * (1f - progress.value) <= 1.dp }
    }
    val triggerReady by remember(progress) { derivedStateOf { progress.value < .5f } }
    var preview by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(expanded, enabled, target) { preview = null }
    val choose: (Int) -> Unit = { index ->
        preview = null
        onTarget(targets[index])
        onExpandedChange(false)
    }

    Box(modifier.layout { measurable, constraints ->
        val width = (44.dp + (fullWidth - 44.dp) * progress.value).roundToPx()
            .coerceIn(constraints.minWidth, constraints.maxWidth)
        val content = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
        layout(width, content.height) { content.place(0, 0) }
    }.height(44.dp).clip(RoundedCornerShape(22.dp))
        .pointerInput(expanded, enabled, target, fullWidth, direction, choicesReady) {
            if (!expanded || !enabled || !choicesReady) return@pointerInput
            var lastPosition = Offset.Zero
            fun indexAt(position: Offset): Int {
                val fullX = if (direction == LayoutDirection.Rtl) position.x
                    else position.x + fullWidth.toPx() - size.width
                val physical = ((fullX / fullWidth.toPx().coerceAtLeast(1f)) * targets.size)
                    .toInt().coerceIn(targets.indices)
                return if (direction == LayoutDirection.Rtl) targets.lastIndex - physical else physical
            }
            detectHorizontalDragGestures(
                onDragStart = { position -> lastPosition = position; preview = indexAt(position) },
                onHorizontalDrag = { change, _ ->
                    change.consume()
                    lastPosition = change.position
                    preview = indexAt(lastPosition)
                },
                onDragCancel = { preview = null },
                onDragEnd = {
                    val index = preview
                    val slop = viewConfiguration.touchSlop
                    val inside = lastPosition.x in -slop..(size.width + slop) &&
                        lastPosition.y in -slop..(size.height + slop)
                    preview = null
                    if (inside && index != null) {
                        if (index != selected) feedback.perform(FeelEvent.Selection)
                        choose(index)
                    } else onExpandedChange(false)
                },
            )
        }) {
        LiquidGlassSurface(state = backdrop,
            modifier = Modifier.align(Alignment.Center).fillMaxWidth().height(36.dp),
            cornerRadius = 22.dp, role = GlassSurfaceRole.CONTROL,
            interactionSource = interaction, materialExpansion = { progress.value }) {}

        // Measure the fixed scope cells once; the moving clip never changes input/results geometry.
        Box(Modifier.fillMaxSize().layout { measurable, constraints ->
            val width = fullWidth.roundToPx()
            val placeable = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
            layout(constraints.maxWidth, constraints.maxHeight) {
                placeable.placeRelative(constraints.maxWidth - width, 0)
            }
        }.motionInputGate(expanded && enabled && choicesReady).graphicsLayer { alpha = progress.value }) {
            MotionTabs(preview ?: selected, labels, choose,
                modifier = Modifier.align(Alignment.CenterEnd).width(fullWidth),
                controlHeight = 36.dp, indicatorHeight = 28.dp, indicatorCornerRadius = 18.dp,
                fullWidthIndicator = true, treatment = MotionTabTreatment.Soft,
                fontSize = 12.sp, enabled = expanded && enabled && choicesReady,
                itemContent = { index, current, color ->
                    val description = labels[index] + when {
                        titleAndTagsOnly -> ""
                        targets[index] == SearchTarget.TRANSLATION_GROUP -> "，拷贝来源"
                        else -> "，当前分区已启用来源"
                    }
                    if (showWords) Text(labels[index], style = style,
                        fontWeight = if (current) FontWeight.SemiBold else FontWeight.Normal, color = color,
                        maxLines = 1, modifier = Modifier.clearAndSetSemantics { contentDescription = description })
                    else Icon(when (targets[index]) {
                        SearchTarget.TITLE -> Icons.AutoMirrored.Outlined.MenuBook
                        SearchTarget.AUTHOR -> Icons.Outlined.PersonOutline
                        SearchTarget.TAG -> Icons.AutoMirrored.Outlined.Label
                        SearchTarget.TRANSLATION_GROUP -> Icons.Outlined.Translate
                    }, description, Modifier.size(17.dp), tint = color)
                })
        }
        val trigger = if (triggerReady) Modifier.clickable(enabled = enabled, role = Role.Button,
            interactionSource = interaction, indication = null,
            onClickLabel = if (expanded) "收起搜索范围" else "展开搜索范围",
            onClick = { onExpandedChange(!expanded) })
            .motionPress(interaction, enabled, pressedScale = .94f)
            .semantics(mergeDescendants = true) {
                contentDescription = "搜索范围：" + labels[selected]
                stateDescription = when {
                    expanded -> "已展开"
                    titleAndTagsOnly -> "已收起"
                    target == SearchTarget.TRANSLATION_GROUP -> "拷贝来源，已收起"
                    else -> "当前分区全部已启用来源，已收起"
                }
            }
        else Modifier.clearAndSetSemantics { }
        Box(Modifier.align(Alignment.CenterEnd).size(44.dp).then(trigger)
            .graphicsLayer { alpha = (1f - progress.value * 2f).coerceIn(0f, 1f) },
            contentAlignment = Alignment.Center) {
            Box(Modifier.size(22.dp)) {
                Icon(when (target) {
                    SearchTarget.TITLE -> Icons.AutoMirrored.Outlined.MenuBook
                    SearchTarget.AUTHOR -> Icons.Outlined.PersonOutline
                    SearchTarget.TAG -> Icons.AutoMirrored.Outlined.Label
                    SearchTarget.TRANSLATION_GROUP -> Icons.Outlined.Translate
                }, null, Modifier.align(Alignment.Center).size(17.dp))

            }
        }
    }
}
