package dev.mangaflow.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import dev.mangaflow.storage.ReadingProgress
import dev.mangaflow.ui.motion.motionPress

/** Share only the geometry. Each catalogue owns its identity, scores, progress and actions. */
@Composable
internal fun CompactSearchWorkLayout(
    modifier: Modifier, cover: @Composable () -> Unit, identity: @Composable () -> Unit,
    details: @Composable () -> Unit, actions: @Composable () -> Unit,
    hasContinuation: Boolean = false, manyActions: Boolean = false,
) {
    // Each group stays at a single composition site when a source arrives or a window
    // crosses a breakpoint. This preserves focus and each source strip's scroll position.
    Layout(modifier = modifier.fillMaxWidth(), content = {
        Box { cover() }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) { identity() }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) { details() }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) { actions() }
    }) { slots, constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val artwork = slots[0].measure(loose)
        val width = if (constraints.hasBoundedWidth) constraints.maxWidth else maxOf(constraints.minWidth, 440.dp.roundToPx())
        val start = (artwork.width + 12.dp.roundToPx()).coerceAtMost(width)
        val available = width - start
        val scale = fontScale.coerceAtLeast(1f)
        val fullDetails = available < ((if (hasContinuation) 244.dp else 172.dp) * scale).roundToPx()
        val fullActions = fullDetails || manyActions && available < (320.dp * scale).roundToPx()
        val side = loose.copy(maxWidth = available)
        val full = loose.copy(maxWidth = width)
        val title = slots[1].measure(side)
        val info = slots[2].measure(if (fullDetails) full else side)
        val buttons = slots[3].measure(if (fullActions) full else side)
        val gap = 4.dp.roundToPx()
        val infoTop = (if (fullDetails) maxOf(artwork.height, title.height) else title.height) + gap
        val afterInfo = if (info.height == 0) title.height else infoTop + info.height
        val buttonsTop = (if (fullActions) maxOf(artwork.height, afterInfo) else afterInfo) + gap
        val afterButtons = if (buttons.height == 0) afterInfo else buttonsTop + buttons.height
        val height = maxOf(artwork.height, afterButtons).coerceIn(constraints.minHeight, constraints.maxHeight)
        layout(width, height) {
            artwork.placeRelative(0, 0)
            title.placeRelative(start, 0)
            info.placeRelative(if (fullDetails) 0 else start, infoTop)
            buttons.placeRelative(if (fullActions) 0 else start, buttonsTop)
        }
    }
}

@Composable
internal fun CompactGlobalSearchRow(
    modifier: Modifier, identity: @Composable () -> Unit, cover: @Composable () -> Unit,
    progress: ReadingProgress?, resume: (@Composable () -> Unit)?, resumeSource: String? = null,
    metrics: @Composable () -> Unit, sourceCount: Int, sources: @Composable () -> Unit,
) {
    CompactSearchWorkLayout(modifier, cover, identity, details = {
        if (progress != null && resume != null) SearchReadingPosition(progress, resumeSource, resume)
        metrics()
    }, actions = sources, hasContinuation = progress != null && resume != null, manyActions = sourceCount > 2)
}

@Composable
private fun SearchReadingPosition(
    progress: ReadingProgress, resumeSource: String?, resume: @Composable () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val location = progress.phoneResumeLocation(caption = "")
    val fraction = detailReadingFraction(progress)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(Modifier.weight(1f).padding(vertical = 3.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            if (!resumeSource.isNullOrBlank()) Text("独立续读 · $resumeSource",
                style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (progress.chapterTitle.isNotBlank())
                Text(mangaNumberText(progress.chapterTitle), style = MaterialTheme.typography.labelMedium,
                    color = colors.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(mangaNumberText(location), maxLines = 2, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = colors.onSurfaceVariant)
                if (fraction != null) Box(Modifier.weight(1f).height(3.dp)
                    .background(colors.onSurface.copy(alpha = .10f), RoundedCornerShape(2.dp))) {
                    Box(Modifier.fillMaxWidth(fraction).fillMaxHeight()
                        .background(colors.primary, RoundedCornerShape(2.dp)))
                }
            }
        }
        resume()
    }
}

/** The material is 32dp high; the original 48dp control remains independently clickable. */
@Composable
internal fun CompactSearchResumeButton(
    location: String, title: String, active: Boolean, backdrop: HazeState?, onResume: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val colors = MaterialTheme.colorScheme
    val ink = colors.onSurface.copy(alpha = if (active) 1f else .48f)
    val contents: @Composable () -> Unit = {
        Row(Modifier.heightIn(min = 32.dp).padding(horizontal = 8.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.PlayArrow, null, Modifier.size(14.dp), tint = ink)
            Text("续读", style = MaterialTheme.typography.labelMedium, color = ink, maxLines = 1)
        }
    }
    val target = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
        .semantics(mergeDescendants = true) { contentDescription = "继续阅读$title，$location" }
        .clickable(enabled = active, interactionSource = interaction, indication = null, role = Role.Button,
            onClick = onResume)
    Box(target, contentAlignment = Alignment.Center) {
        if (backdrop != null) LiquidGlassSurface(backdrop, cornerRadius = 12.dp, role = GlassSurfaceRole.CONTROL,
            elevation = 0.dp, surfaceColor = colors.surfaceContainer, contentColor = ink, interactionSource = interaction) {
            contents()
        } else Box(Modifier.motionPress(interaction, enabled = active, pressedScale = .96f)
            .background(colors.surfaceContainer, RoundedCornerShape(12.dp))) { contents() }
    }
}
