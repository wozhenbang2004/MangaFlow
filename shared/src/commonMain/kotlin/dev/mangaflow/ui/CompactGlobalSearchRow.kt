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

/** The Android global row groups identity, continuation, site measurements, then source actions. */
@Composable
internal fun CompactGlobalSearchRow(
    modifier: Modifier, identity: @Composable () -> Unit, cover: @Composable () -> Unit,
    progress: ReadingProgress?, resume: (@Composable () -> Unit)?, resumeSource: String? = null,
    metrics: @Composable () -> Unit, sourceCount: Int, sources: @Composable () -> Unit,
) {
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val fullSupplement = maxWidth < 88.dp + 172.dp * scale
        val showFullSources = fullSupplement || sourceCount > 2
        val supplement: @Composable () -> Unit = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (progress != null && resume != null) {
                    val colors = MaterialTheme.colorScheme
                    Column(Modifier.fillMaxWidth().background(colors.surfaceContainerLow, RoundedCornerShape(12.dp))
                        .padding(horizontal = 10.dp, vertical = 6.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            if (resumeSource != null) Text("独立续读 · $resumeSource",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2, overflow = TextOverflow.Ellipsis)
                            if (progress.chapterTitle.isNotBlank())
                                Text(mangaNumberText(progress.chapterTitle), style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(mangaNumberText(progress.phoneResumeLocation().substringBefore(" · ")),
                                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        resume()
                    }
                    detailReadingFraction(progress)?.let { fraction ->
                        Box(Modifier.fillMaxWidth().height(3.dp)
                            .background(colors.onSurface.copy(alpha = .08f), RoundedCornerShape(2.dp))) {
                            Box(Modifier.fillMaxWidth(fraction).fillMaxHeight()
                                .background(colors.primary, RoundedCornerShape(2.dp)))
                        }
                    }
                    }
                }
                metrics()
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                cover()
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) { identity() }
                    if (!fullSupplement && progress == null) supplement()
                    if (!showFullSources && progress == null) sources()
                }
            }
            if (fullSupplement || progress != null) supplement()
            if (showFullSources || progress != null) sources()
        }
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
