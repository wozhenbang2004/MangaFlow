package dev.mangaflow.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.mangaflow.BrowseState
import dev.mangaflow.data.DiscoveryMode
import dev.mangaflow.ui.motion.LocalPlatformAccessibilityPreferences
import dev.mangaflow.ui.motion.MotionBusyIndicator
import dev.mangaflow.ui.motion.MotionTextButton

/** Measure the live controls first so the first populated frame leaves them exactly enough room. */
@Composable
internal fun LandscapeDiscoveryFrame(top: Dp, horizontalSafety: Modifier, toolbar: @Composable () -> Unit,
    viewport: @Composable (Dp) -> Unit) {
    SubcomposeLayout(Modifier.fillMaxSize()) { bounds ->
        val y = top.roundToPx().coerceIn(0, bounds.maxHeight)
        val controls = subcompose("controls") {
            Box(Modifier.fillMaxWidth().then(horizontalSafety)) { toolbar() }
        }.single().measure(bounds.copy(minHeight = 0, maxHeight = bounds.maxHeight - y))
        val clearance = (y + controls.height).toDp()
        val content = subcompose("content") {
            Box(Modifier.fillMaxSize()) { viewport(clearance) }
        }.single().measure(bounds)
        layout(content.width, content.height) {
            content.placeRelative(0, 0)
            controls.placeRelative(0, y)
        }
    }
}

internal val LocalDiscoveryToolbarArtwork = compositionLocalOf { false }

/** Only the grouped glyphs acquire a backing over imagery. Their full hit rectangles stay clear. */
@Composable
internal fun Modifier.discoveryToolbarFace(): Modifier {
    val artwork = LocalDiscoveryToolbarArtwork.current
    if (!artwork && !LocalWallpaperActive.current) return this
    val access = LocalPlatformAccessibilityPreferences.current
    val ground = if (artwork) DiscoverySceneBase else MaterialTheme.colorScheme.surface
    val opacity = if (access.reduceTransparency || access.increaseContrast) 1f else if (artwork) .72f else .94f
    return drawBehind {
        val height = 30.dp.toPx().coerceAtMost(size.height)
        drawRoundRect(ground.copy(alpha = opacity), Offset(0f, (size.height - height) / 2f),
            Size(size.width, height), CornerRadius(10.dp.toPx()))
    }
}

@Composable
internal fun LandscapeDiscoveryToolbar(
    width: Dp,
    gutter: Dp,
    artwork: Boolean,
    title: String?,
    leading: (@Composable () -> Unit)?,
    source: (@Composable () -> Unit)?,
    onExplore: (() -> Unit)?,
    active: Boolean,
    tools: (@Composable () -> Unit)?,
) {
    val hasContext = leading != null || source != null || title != null
    if (!hasContext && tools == null && onExplore == null) return
    val colors = MaterialTheme.colorScheme
    val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    val ink = if (artwork) DiscoverySceneInk else colors.onSurface
    CompositionLocalProvider(LocalDiscoveryToolbarArtwork provides artwork, LocalContentColor provides ink) {
        Layout(modifier = Modifier.fillMaxWidth().padding(horizontal = gutter), content = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                leading?.invoke()
                if (source != null) source()
                else if (title != null) Text(title, Modifier.semantics { heading() },
                    color = colors.onSurface, style = browseTitleStyle(17.sp, 22.sp),
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Row(Modifier.discoveryToolbarFace(), verticalAlignment = Alignment.CenterVertically) {
                if (onExplore != null) MotionTextButton(onClick = onExplore, enabled = active,
                    modifier = Modifier.heightIn(min = 48.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp),
                    colors = ButtonDefaults.textButtonColors(
                        containerColor = Color.Transparent,
                        contentColor = ink)) {
                    val showLabel = width >= 520.dp * fontScale.coerceAtMost(1.4f)
                    Icon(Icons.Outlined.Explore, if (showLabel) null else "分类与专题", Modifier.size(18.dp))
                    if (showLabel) {
                        Spacer(Modifier.width(6.dp))
                        Text("分类", style = MaterialTheme.typography.labelLarge)
                    }
                }
                tools?.invoke()
            }
        }) { children, bounds ->
            val loose = bounds.copy(minWidth = 0, minHeight = 0)
            val actions = children[1].measure(loose)
            val gap = if (actions.width > 0 && hasContext) 8.dp.roundToPx() else 0
            val remaining = (bounds.maxWidth - actions.width - gap).coerceAtLeast(0)
            val stack = hasContext && actions.width > 0 && remaining < (132.dp * fontScale).roundToPx()
            val context = children[0].measure(loose.copy(maxWidth = if (stack) bounds.maxWidth else remaining))
            val height = if (stack) context.height + actions.height else maxOf(context.height, actions.height)
            layout(bounds.maxWidth, height.coerceIn(bounds.minHeight, bounds.maxHeight)) {
                context.placeRelative(0, if (stack) 0 else (height - context.height) / 2)
                actions.placeRelative(bounds.maxWidth - actions.width,
                    if (stack) context.height else (height - actions.height) / 2)
            }
        }
    }
}

private data class DiscoveryNotice(val title: String, val action: String = "", val onClick: (() -> Unit)? = null)

@Composable
internal fun LandscapeDiscoveryNotice(
    state: BrowseState,
    active: Boolean,
    adultProfile: Boolean,
    gutter: Dp,
    safeBottom: Dp,
    onRetrySourceFilters: (() -> Unit)?,
    onManageSources: (() -> Unit)?,
    onRetry: () -> Unit,
    onMore: () -> Unit,
    onRefresh: () -> Unit,
) {
    val ranking = state.mode == DiscoveryMode.RANKING
    val busy = state.loading || state.refreshing || state.loadingMore
    val notice = when {
        busy -> DiscoveryNotice(when {
            state.loadingMore -> "正在获取下一页"
            ranking -> "正在获取${state.period.label}"
            state.mode == DiscoveryMode.LATEST -> "正在获取更新"
            else -> "正在获取推荐"
        })
        state.error != null && onRetrySourceFilters != null ->
            DiscoveryNotice("来源筛选未能载入", "重试", onRetrySourceFilters)
        state.error != null && adultProfile && state.searchSources.isEmpty() && state.failedPage == null && onManageSources != null ->
            DiscoveryNotice("来源尚未就绪", "选择来源", onManageSources)
        state.error != null -> DiscoveryNotice("暂时无法载入", "重试", onRetry)
        state.hasMore -> DiscoveryNotice("这一页没有作品", "继续加载", onMore)
        adultProfile && ranking && state.searchSources.isEmpty() && onManageSources != null ->
            DiscoveryNotice("当前来源没有可用榜单", "选择来源", onManageSources)
        ranking -> DiscoveryNotice("本期榜单暂无作品", "刷新", onRefresh)
        else -> DiscoveryNotice("当前列表暂无作品", "刷新", onRefresh)
    }
    val detail = state.error?.trim()?.takeIf { !busy && it.isNotEmpty() && it != notice.title }
    val colors = MaterialTheme.colorScheme
    val access = LocalPlatformAccessibilityPreferences.current
    val wallpaper = LocalWallpaperActive.current
    val paper = if (access.reduceTransparency || access.increaseContrast) colors.surface else colors.surface.copy(alpha = .95f)
    BoxWithConstraints(Modifier.fillMaxSize().padding(start = gutter, end = gutter, bottom = safeBottom)) {
        val insetY = (maxHeight * .10f).coerceIn(0.dp, 24.dp)
        Column(Modifier.align(Alignment.BottomStart).padding(vertical = insetY)
            .widthIn(max = 420.dp)
            .then(if (wallpaper) Modifier.background(paper, RoundedCornerShape(if (detail == null && busy) 24.dp else 16.dp)) else Modifier)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = if (wallpaper) 16.dp else 0.dp, vertical = if (wallpaper) 9.dp else 4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(Modifier.semantics(mergeDescendants = true) { if (active) liveRegion = LiveRegionMode.Polite },
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                if (busy && active) MotionBusyIndicator(Modifier.size(16.dp).clearAndSetSemantics {},
                    color = colors.primary, strokeWidth = 1.8.dp)
                else Icon(if (detail != null) Icons.Outlined.CloudOff else Icons.AutoMirrored.Outlined.MenuBook,
                    null, Modifier.size(20.dp), tint = colors.onSurfaceVariant)
                Text(notice.title, style = if (busy) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.titleMedium,
                    color = colors.onSurface)
            }
            if (notice.onClick != null) MotionTextButton(onClick = notice.onClick, enabled = active,
                modifier = Modifier.heightIn(min = 48.dp),
                contentPadding = PaddingValues(horizontal = 14.dp),
                colors = ButtonDefaults.textButtonColors(containerColor = colors.secondaryContainer,
                    contentColor = colors.onSecondaryContainer)) { Text(notice.action) }
            if (detail != null) Text(detail, style = MaterialTheme.typography.bodySmall,
                color = if (access.increaseContrast) colors.onSurface else colors.onSurfaceVariant)
        }
    }
}
