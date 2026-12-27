package dev.mangaflow.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.progressSemantics
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.mangaflow.typography.MangaFontScene
import dev.mangaflow.ui.motion.LocalPlatformAccessibilityPreferences
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.motion.motionPress

/** The caller owns record identity, access checks and resume semantics. No title-based lookups. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ResumeSpotlight(
    title: String,
    kicker: String,
    position: String,
    action: String,
    onResume: () -> Unit,
    cover: @Composable (Modifier) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    progress: Float? = null,
    coverRatio: Float = 2f / 3f,
    secondaryLabel: String? = null,
    onSecondary: (() -> Unit)? = null,
    accent: Color = MaterialTheme.colorScheme.primary,
) {
    val colors = MaterialTheme.colorScheme
    val access = LocalPlatformAccessibilityPreferences.current
    val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    val ink = if (access.increaseContrast) colors.onSurface else colors.onSurfaceVariant
    val paper = if (access.increaseContrast) colors.surface else colors.surfaceContainerLow
    val pigment = if (access.increaseContrast || access.reduceTransparency) paper else lerp(paper, accent, .16f)
    val fraction = progress?.takeIf { it.isFinite() }?.coerceIn(0f, 1f)
    val ratio = coverRatio.takeIf { it.isFinite() }?.coerceIn(.5f, 2.4f) ?: 2f / 3f
    val source = remember(title) { MutableInteractionSource() }
    BoxWithConstraints(modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
        .clickable(interactionSource = source, indication = null, enabled = enabled, role = Role.Button,
            onClickLabel = action, onClick = onResume)
        .motionPress(source, enabled, pressedScale = .988f)
        .drawWithCache {
            val x = if (layoutDirection == LayoutDirection.Rtl) size.width else 0f
            val wash = Brush.radialGradient(listOf(pigment, paper), Offset(x, size.height * .22f),
                radius = (size.width * .76f).coerceAtLeast(1f))
            onDrawBehind { drawRect(wash) }
        }) {
        val wide = maxWidth >= 560.dp * scale
        val margin = if (wide) 20.dp else 12.dp
        val gap = if (wide) 24.dp else 13.dp
        val usable = (maxWidth - margin * 2).coerceAtLeast(1.dp)
        val stacked = usable < 72.dp + 122.dp * scale || ratio >= 1.2f && usable < 345.dp * scale
        val w = minOf((if (wide) 172.dp else 142.dp) * ratio,
            if (stacked) usable else usable * if (wide) .37f else .345f)
        val textWidth = if (stacked) usable else usable - w - gap
        val inlineActions = textWidth >= 202.dp * scale
        val showSecondary = onSecondary != null && !secondaryLabel.isNullOrBlank()
        val jacket: @Composable () -> Unit = {
            cover(Modifier.size(w, w / ratio).mangaCoverCard(if (wide) 10.dp else 8.dp, shadowRadius = 7.dp)
                .background(colors.surfaceVariant))
        }
        val resume: @Composable () -> Unit = {
            Row(Modifier.heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(action, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge,
                    color = colors.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Icon(Icons.AutoMirrored.Outlined.ArrowForward, null, Modifier.size(17.dp), tint = colors.primary)
            }
        }
        val secondary: @Composable () -> Unit = {
            if (onSecondary != null && !secondaryLabel.isNullOrBlank()) {
                MotionTextButton(onClick = onSecondary, enabled = enabled,
                    modifier = Modifier.heightIn(min = 44.dp).semantics {
                        contentDescription = "《$title》$secondaryLabel"
                    }, contentPadding = PaddingValues(horizontal = 6.dp)) {
                    Text(secondaryLabel, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        val caption: @Composable () -> Unit = {
            Column(Modifier.width(textWidth)) {
                if (kicker.isNotBlank()) {
                    Text(kicker, style = MaterialTheme.typography.labelMedium, color = ink,
                        maxLines = if (textWidth < 220.dp * scale) 2 else 1,
                        overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(if (wide) 7.dp else 4.dp))
                }
                Text(title, fontFamily = mangaFontFamily(MangaFontScene.WORK_TITLE), fontWeight = FontWeight.Bold,
                    fontSize = if (wide) 25.sp else 18.sp, lineHeight = if (wide) 32.sp else 24.sp,
                    color = colors.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (position.isNotBlank()) {
                    Spacer(Modifier.height(5.dp))
                    Text(position, style = MaterialTheme.typography.bodyMedium, color = ink, maxLines = 2,
                        overflow = TextOverflow.Ellipsis)
                }
                if (fraction != null) {
                    Spacer(Modifier.height(10.dp))
                    Box(Modifier.widthIn(max = 420.dp).fillMaxWidth().height(4.dp).progressSemantics(fraction)
                        .clip(RoundedCornerShape(50))
                        .background(lerp(paper, colors.onSurface, .12f))) {
                        Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().background(colors.primary))
                    }
                }
                if (inlineActions || !showSecondary) FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    resume()
                    secondary()
                }
            }
        }
        Column(Modifier.fillMaxWidth().padding(start = margin, end = margin, top = margin,
            bottom = if (wide) 14.dp else 6.dp)) {
            if (stacked) {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { jacket() }
                Spacer(Modifier.height(gap))
                caption()
            } else Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(gap)) {
                jacket()
                caption()
            }
            if (!inlineActions && showSecondary) FlowRow(Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween) {
                resume()
                secondary()
            }
        }
    }
}
