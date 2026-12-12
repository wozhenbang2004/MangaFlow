package dev.mangaflow.anime.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.glass.LocalGlassAccessibilitySettings
import dev.mangaflow.enhancement.ui.EnhancementPanelHost
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.ui.GlassSurfaceRole
import dev.mangaflow.ui.LiquidGlassSurface
import dev.mangaflow.ui.glass.softSurfaceShadow
import dev.mangaflow.ui.glass.DesktopGlassMaterial
import dev.mangaflow.ui.glass.DesktopGradientPanel
import dev.mangaflow.ui.glass.LocalDesktopGlassAppearance
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.MangaMotion
import dev.mangaflow.ui.motion.rememberPlatformAccessibilityPreferences

/** Only the Windows Direct3D player window supplies a sampleable live video layer. */
internal val LocalWindowsVideoDock = compositionLocalOf { false }

@Composable
fun ProvideWindowsVideoDock(supportsLiveInput: Boolean, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalWindowsVideoDock provides supportsLiveInput, content = content)
}

internal val LocalClearVideoGlass = staticCompositionLocalOf { false }
private val VideoControlGlass = Color(0xFFF8FBFE)
private val VideoControlInk = Color(0xFF182027)
private val VideoControlSecondaryInk = Color(0xFF2B353D)
private val DesktopVideoSurface = Color(0xFF15181C)
private val DesktopVideoInk = Color(0xFFF9FAFC)
private val DesktopVideoSecondaryInk = Color(0xFFD4D8DF)
private val VideoGlassWash = Brush.verticalGradient(
    0f to Color.White.copy(alpha = .30f),
    .20f to Color.White.copy(alpha = .16f),
    .66f to Color.White.copy(alpha = .10f),
    1f to VideoControlGlass.copy(alpha = .21f),
)
private val VideoControlRim = Brush.linearGradient(
    0f to Color.White.copy(alpha = .78f),
    .34f to Color.White.copy(alpha = .21f),
    .70f to Color(0xFF45525C).copy(alpha = .16f),
    1f to Color.White.copy(alpha = .56f),
)
private val VideoPlayWash = Brush.verticalGradient(listOf(Color.White.copy(alpha = .78f), VideoControlGlass.copy(alpha = .54f)))
private val GlyphEdge = Color.White.copy(alpha = .91f)
private val GlyphEdgeFilter = ColorFilter.tint(GlyphEdge)

/** Outline the already shaped glyphs so black bars and bright footage can share a clear lens. */
@Composable
internal fun AnimeGlassLabel(text: String, modifier: Modifier = Modifier, style: TextStyle = MaterialTheme.typography.labelMedium,
    color: Color = LocalContentColor.current, maxLines: Int = Int.MAX_VALUE, overflow: TextOverflow = TextOverflow.Clip) {
    val layout = if (LocalClearVideoGlass.current) remember { mutableStateOf<TextLayoutResult?>(null) } else null
    val edge = if (layout == null) Modifier else Modifier.drawWithCache {
        val stroke = Stroke(width = 1.6.dp.toPx(), join = StrokeJoin.Round)
        onDrawBehind {
            layout.value?.takeIf { it.layoutInput.text.text == text }?.let { drawText(it, color = GlyphEdge, drawStyle = stroke) }
        }
    }
    Text(text, modifier.then(edge), color = color, style = style, maxLines = maxLines, overflow = overflow,
        onTextLayout = { layout?.value = it })
}

@Composable
internal fun AnimeGlassIcon(image: ImageVector, description: String?, modifier: Modifier = Modifier,
    tint: Color = LocalContentColor.current) {
    val painter = rememberVectorPainter(image)
    val edge = if (!LocalClearVideoGlass.current) Modifier else Modifier.drawWithCache {
        val inset = .8.dp.toPx()
        onDrawBehind {
            with(painter) {
                translate(left = -inset) { draw(size, colorFilter = GlyphEdgeFilter) }
                translate(left = inset) { draw(size, colorFilter = GlyphEdgeFilter) }
                translate(top = -inset) { draw(size, colorFilter = GlyphEdgeFilter) }
                translate(top = inset) { draw(size, colorFilter = GlyphEdgeFilter) }
            }
        }
    }
    Icon(painter, description, modifier.then(edge), tint)
}

@Composable
internal fun AnimePlayFace(modifier: Modifier, content: @Composable (Color) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val clear = LocalClearVideoGlass.current
    val face = if (clear) Modifier.background(VideoPlayWash, CircleShape).border(Dp.Hairline, VideoControlRim, CircleShape)
        else Modifier.background(colors.onSurface, CircleShape)
    Box(modifier.then(face), contentAlignment = Alignment.Center) {
        content(if (clear) VideoControlInk else colors.surface)
    }
}

@Composable
internal fun AnimePlaybackPanel(
    visible: Boolean,
    overVideo: Boolean,
    artwork: HazeState?,
    onDismiss: () -> Unit,
    onClosed: () -> Unit,
    content: @Composable () -> Unit,
) = AnimePlaybackPanel(visible, overVideo, artwork, onDismiss, onClosed, 456.dp, onDismiss, content = content)

@Composable
internal fun AnimePlaybackPanel(
    visible: Boolean,
    overVideo: Boolean,
    artwork: HazeState?,
    onDismiss: () -> Unit,
    onClosed: () -> Unit,
    maximumWidth: Dp,
    onWindowBack: () -> Unit,
    inlineDesktop: Boolean = false,
    content: @Composable () -> Unit,
) {
    EnhancementPanelHost(visible, artwork, onDismiss, onClosed, maximumWidth = maximumWidth,
        playbackOverlay = true, onWindowBack = onWindowBack, inlineDesktop = inlineDesktop,
        surface = { modifier, body ->
            if (platformKind == PlatformKind.DESKTOP) {
                DesktopGradientPanel(modifier, cornerRadius = 23.dp, inWorkspace = !overVideo,
                    overVideo = overVideo, backdrop = artwork.takeIf { inlineDesktop }, content = body)
            }
            else AnimePlaybackSurface(artwork.takeIf { overVideo }, modifier, overVideo = overVideo,
                panel = true, cornerRadius = 24.dp, content = body)
        }, content = content)
}

/** A material can only sample a separately supplied Compose source, never an assumed native backdrop. */
@Composable
internal fun AnimePlaybackSurface(
    artwork: HazeState?,
    modifier: Modifier = Modifier,
    overVideo: Boolean = true,
    panel: Boolean = false,
    cornerRadius: Dp = 26.dp,
    throughWindow: Boolean = false,
    interactionSource: MutableInteractionSource? = null,
    content: @Composable () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val accessibility = LocalGlassAccessibilitySettings.current
    val compactVideo = overVideo && !panel
    val desktopVideo = compactVideo && platformKind == PlatformKind.DESKTOP
    val system = rememberPlatformAccessibilityPreferences()
    val solid = accessibility.reduceTransparency || accessibility.increaseContrast ||
        (desktopVideo && (system.reduceTransparency || system.increaseContrast))
    val clearVideo = compactVideo && !solid && !desktopVideo
    val windowTransmission = desktopVideo && throughWindow && !solid
    val source = artwork.takeUnless { solid || windowTransmission }
    val base = when {
        desktopVideo -> DesktopVideoSurface
        clearVideo -> VideoControlGlass
        else -> colors.surface
    }
    val ink = when {
        desktopVideo -> DesktopVideoInk
        clearVideo -> VideoControlInk
        else -> colors.onSurface
    }
    val controls = remember(colors, compactVideo, desktopVideo, clearVideo, accessibility.increaseContrast) {
        if (desktopVideo) colors.copy(surface = base, background = base, onSurface = ink, onBackground = ink,
            surfaceContainerLowest = base, surfaceContainerLow = Color(0xFF1C2025),
            surfaceContainer = Color(0xFF22262C), surfaceContainerHigh = Color(0xFF292E35),
            surfaceContainerHighest = Color(0xFF333943),
            onSurfaceVariant = if (accessibility.increaseContrast) ink else DesktopVideoSecondaryInk,
            primary = ink, onPrimary = base, inverseSurface = ink, inverseOnSurface = base)
        else if (compactVideo) colors.copy(surface = base, onSurface = ink,
            surfaceContainerHighest = if (clearVideo) VideoControlGlass else colors.surfaceContainerHighest,
            onSurfaceVariant = when {
                accessibility.increaseContrast -> ink
                clearVideo -> VideoControlSecondaryInk
                else -> colors.onSurfaceVariant
            },
            primary = ink, onPrimary = base, inverseSurface = ink, inverseOnSurface = base)
        else colors
    }
    val shape = remember(cornerRadius) { RoundedCornerShape(cornerRadius) }
    val hasSource = source != null
    val frosted = LocalDesktopGlassAppearance.current?.material == DesktopGlassMaterial.FROSTED
    val fallback = remember(base, overVideo, solid, clearVideo, desktopVideo, hasSource, windowTransmission, frosted) {
        val opacity = when {
            solid -> 1f
            desktopVideo -> .86f
            overVideo -> .93f
            else -> .96f
        }
        when {
            clearVideo -> VideoGlassWash
            windowTransmission -> Brush.linearGradient(
                0f to Color(0xC71F2631),
                .45f to Color(0xB3131820),
                1f to Color(0xA9202938),
            )
            desktopVideo && hasSource -> Brush.linearGradient(
                0f to base.copy(alpha = if (frosted) .28f else .21f),
                .56f to base.copy(alpha = if (frosted) .19f else .14f),
                1f to base.copy(alpha = if (frosted) .30f else .23f),
            )
            else -> Brush.verticalGradient(listOf(base.copy(alpha = minOf(1f, opacity + .035f)), base.copy(alpha = opacity)))
        }
    }
    val edge = when {
        accessibility.showBorders || accessibility.increaseContrast -> Modifier.border(1.dp, ink.copy(alpha = .65f), shape)
        clearVideo -> Modifier.border(Dp.Hairline, VideoControlRim, shape)
        else -> Modifier
    }
    MaterialTheme(colorScheme = controls) {
        CompositionLocalProvider(LocalContentColor provides ink, LocalClearVideoGlass provides clearVideo) {
            val shell = when {
                desktopVideo -> modifier.softSurfaceShadow(shape, light = false, strength = .38f, radius = 9.dp)
                compactVideo -> modifier
                else -> modifier.softSurfaceShadow(shape, base.luminance() > .5f,
                    strength = .65f, radius = if (panel) 12.dp else 7.dp)
            }
            Box(shell.clip(shape).then(edge), propagateMinConstraints = true) {
                if (source != null) {
                    LiquidGlassSurface(source, Modifier.matchParentSize(),
                        role = when {
                            compactVideo -> GlassSurfaceRole.VIDEO_DOCK
                            panel -> GlassSurfaceRole.PANEL
                            else -> GlassSurfaceRole.READING_DOCK
                        },
                        cornerRadius = cornerRadius, elevation = 0.dp, surfaceColor = base, contentColor = ink,
                        trackPointer = compactVideo, interactionSource = interactionSource,
                        preferSource = true, softCard = false) { }
                }
                // Support the control ink without doubling the optical edge.
                // The same footprint has a dark body when a sample is unavailable.
                if (clearVideo || desktopVideo || source == null) {
                    // Native surfaces cannot always supply a Compose sample. In that case
                    // only the existing material yields to pressure, never the video or ink.
                    val pressure = if (source == null && compactVideo && interactionSource != null &&
                        !solid && LocalMotionEnabled.current) {
                        val down = interactionSource.collectIsPressedAsState().value
                        val amount = animateFloatAsState(if (down) 1f else 0f,
                            if (down) spring(1f, MangaMotion.PressAttackStiffness)
                            else spring(MangaMotion.PressDamping, MangaMotion.PressStiffness), label = "anime-dock-pressure")
                        Modifier.graphicsLayer {
                            scaleX = 1f - .009f * amount.value
                            scaleY = 1f - .055f * amount.value
                        }.clip(shape)
                    } else Modifier
                    Box(Modifier.matchParentSize().then(pressure).background(fallback))
                }
                // Controls, focused items and scroll state survive the transition to the first native frame.
                content()
            }
        }
    }
}
