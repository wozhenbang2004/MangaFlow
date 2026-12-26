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
import androidx.compose.ui.platform.LocalDensity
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
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val available = maxWidth - 86.dp
        val fullDetails = available < (if (hasContinuation) 244.dp else 172.dp) * scale
        val fullActions = fullDetails || manyActions && available < 320.dp * scale
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                cover()
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    identity()
                    if (!fullDetails) details()
                    if (!fullActions) actions()
                }
            }
            if (fullDetails) details()
            if (fullActions) actions()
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
                Text(mangaNumberText(location), style = MaterialTheme.typography.labelSmall.copy(
                    fontFeatureSettings = "tnum"), color = colors.onSurfaceVariant)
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
