package dev.mangaflow.reader

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material.icons.outlined.Source
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import dev.chrisbanes.haze.HazeState
import dev.mangaflow.ui.GlassSurfaceRole
import dev.mangaflow.ui.LiquidGlassSurface
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.MangaMotion
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.motion.motionInputGate
import kotlinx.coroutines.delay

internal enum class ReaderCommandKind { POSITION, EDGE, SOURCE, COLLECTION, DOWNLOAD, REPAIR, ISSUE }

/** Each completed user action owns its expiry, even when a repeated action reports the same text. */
internal class ReaderCommandReceipt(val kind: ReaderCommandKind, val text: String, val collected: Boolean? = null)

/** The library owns membership. Initial composition is already settled, so
 * opening the page grid or scrolling past a saved image cannot replay a save. */
@Composable
internal fun ReaderCollectionMark(collected: Boolean, label: String?, diameter: Dp) {
    val motion = LocalMotionEnabled.current
    val colors = MaterialTheme.colorScheme
    val fill = animateFloatAsState(if (collected) 1f else 0f,
        if (motion) tween(MangaMotion.Enter, easing = MangaMotion.ListFadeEasing) else snap(),
        label = "reader-picture-saved")
    Box(Modifier.size(diameter).semantics { if (label != null) contentDescription = label }
        .drawWithContent {
            drawContent()
            val fraction = fill.value
            if (!motion || fraction <= 0f || fraction >= 1f) return@drawWithContent
            val weight = 4f * fraction * (1f - fraction)
            val radius = size.minDimension * (.59f + .18f * fraction)
            val ink = if (collected) colors.tertiary else colors.onSurfaceVariant
            drawArc(ink.copy(alpha = .84f * weight), startAngle = -90f, sweepAngle = 360f * fraction,
                useCenter = false, topLeft = center - Offset(radius, radius),
                size = Size(radius * 2f, radius * 2f), style = Stroke(1.5.dp.toPx(), cap = StrokeCap.Round))
        }, contentAlignment = Alignment.Center) {
        val picture = Modifier.size(diameter).graphicsLayer {
            val amount = if (motion) 4f * fill.value * (1f - fill.value) else 0f
            scaleX = 1f + (if (collected) .16f else -.13f) * amount
            scaleY = scaleX
        }
        Icon(Icons.Rounded.FavoriteBorder, null, picture.graphicsLayer { alpha = 1f - fill.value },
            tint = colors.onSurfaceVariant)
        Icon(Icons.Rounded.Favorite, null, picture.drawWithContent {
            if (fill.value > 0f) clipRect(top = size.height * (1f - fill.value)) { this@drawWithContent.drawContent() }
        }, tint = colors.tertiary)
    }
}

@Composable
internal fun ReaderCommandNotice(receipt: ReaderCommandReceipt?, active: Boolean, desktop: Boolean,
    backdrop: HazeState, modifier: Modifier, onExpire: (ReaderCommandReceipt) -> Unit,
    returnPage: Int?, onReturn: (() -> Unit)?) {
    val present = receipt != null && active
    val presence = remember { MutableTransitionState(false) }
    presence.targetState = present
    if (receipt == null && presence.isIdle && !presence.currentState) return
    val currentReceipt by rememberUpdatedState(receipt)
    val currentReturn by rememberUpdatedState(onReturn)
    val returnTarget by rememberUpdatedState(returnPage)
    val colors = MaterialTheme.colorScheme
    val motion = LocalMotionEnabled.current
    val manager = LocalAccessibilityManager.current
    val latestExpire by rememberUpdatedState(onExpire)
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    var focused by remember { mutableStateOf(false) }
    var last by remember { mutableStateOf(receipt) }
    val shown = receipt ?: last
    SideEffect { if (receipt != null) last = receipt }
    val canReturn = receipt?.kind == ReaderCommandKind.POSITION && onReturn != null
    LaunchedEffect(receipt, active, hovered, focused, canReturn, manager) {
        val current = receipt ?: run { focused = false; return@LaunchedEffect }
        if (!active) { latestExpire(current); return@LaunchedEffect }
        if (hovered || focused) return@LaunchedEffect
        val timeout = when {
            current.kind == ReaderCommandKind.COLLECTION -> 1800L
            !desktop || current.kind == ReaderCommandKind.ISSUE -> 4500L
            canReturn -> 4200L
            current.kind == ReaderCommandKind.EDGE -> 1700L
            else -> 2500L
        }
        delay(manager?.calculateRecommendedTimeoutMillis(timeout,
            containsIcons = desktop || canReturn || current.kind == ReaderCommandKind.COLLECTION,
            containsText = true, containsControls = canReturn) ?: timeout)
        latestExpire(current)
    }
    val enter = fadeIn(tween(if (motion) MangaMotion.Quick else 0))
    val exit = fadeOut(tween(if (motion) MangaMotion.Quick else 0))
    AnimatedVisibility(presence, modifier = modifier,
        enter = if (motion) enter + slideInVertically(tween(MangaMotion.Content, easing = MangaMotion.EnterEasing)) {
            -it / 6
        } else enter,
        exit = if (motion) exit + slideOutVertically(tween(MangaMotion.Quick)) { -it / 9 } else exit) {
        val displayed = shown ?: return@AnimatedVisibility
        val kind = displayed.kind
        val showReturn = kind == ReaderCommandKind.POSITION && onReturn != null
        val input = if (desktop) Modifier.hoverable(interaction).onFocusChanged { focused = it.hasFocus }
            .focusGroup().motionInputGate(present) else Modifier.motionInputGate(present)
        LiquidGlassSurface(backdrop, Modifier.widthIn(max = 386.dp).then(input),
            role = GlassSurfaceRole.POPOVER, cornerRadius = 16.dp, softCard = true) {
            Row(Modifier.padding(start = 13.dp, end = if (showReturn) 3.dp else 13.dp,
                top = if (showReturn) 2.dp else 10.dp, bottom = if (showReturn) 2.dp else 10.dp),
                horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
                if (kind == ReaderCommandKind.COLLECTION && displayed.collected != null) {
                    ReaderCollectionMark(displayed.collected, null, 17.dp)
                } else if (desktop) Icon(when (kind) {
                    ReaderCommandKind.POSITION -> Icons.Outlined.MyLocation
                    ReaderCommandKind.EDGE -> Icons.Outlined.Info
                    ReaderCommandKind.SOURCE -> Icons.Outlined.Source
                    ReaderCommandKind.COLLECTION -> Icons.Rounded.Favorite
                    ReaderCommandKind.DOWNLOAD -> Icons.Rounded.Download
                    ReaderCommandKind.REPAIR -> Icons.Rounded.Tune
                    ReaderCommandKind.ISSUE -> Icons.Outlined.ErrorOutline
                }, null, Modifier.size(16.dp), tint = if (kind == ReaderCommandKind.ISSUE) colors.error else colors.onSurfaceVariant)
                Text(displayed.text, Modifier.weight(1f, fill = false).semantics { liveRegion = LiveRegionMode.Polite },
                    color = colors.onSurface, style = MaterialTheme.typography.bodySmall,
                    maxLines = if (desktop) 3 else Int.MAX_VALUE, overflow = TextOverflow.Ellipsis)
                if (showReturn && onReturn != null) key(displayed, returnPage) {
                    val label = returnPage?.let { "返回第 ${it + 1} 页的原位置" } ?: "返回刚才的位置"
                    MotionTextButton(onClick = {
                        if (currentReceipt === displayed && returnTarget == returnPage) currentReturn?.invoke()
                    }, enabled = present, modifier = Modifier.heightIn(min = 48.dp).widthIn(max = 136.dp)
                        .semantics { contentDescription = label },
                        contentPadding = PaddingValues(horizontal = 9.dp)) {
                        Icon(Icons.AutoMirrored.Rounded.Undo, null, Modifier.size(17.dp))
                        Text(returnPage?.let { "回第 ${it + 1} 页" } ?: "返回",
                            Modifier.padding(start = 4.dp), style = MaterialTheme.typography.labelMedium,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}
