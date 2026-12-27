@file:OptIn(me.saket.telephoto.ExperimentalTelephotoApi::class)

package dev.mangaflow.reader

import androidx.compose.animation.core.SnapSpec
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ZoomIn
import androidx.compose.material.icons.outlined.ZoomOut
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.mangaflow.experience.readerPreviewSize
import dev.mangaflow.novel.NovelBlock
import dev.mangaflow.novel.NovelDocument
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.LocalTouchExplorationEnabled
import dev.mangaflow.ui.motion.MotionBusyIndicator
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.motion.rememberDelayedBusy
import kotlinx.coroutines.launch

@Suppress("DEPRECATION") // Telephoto 0.16 provides the fit scale in the decoder's current coordinate space.
private suspend fun ReaderImageState.adjustIllustration(viewport: IntSize, pan: Offset? = null) {
    if (!isImageDisplayed || viewport.width <= 0 || viewport.height <= 0) return
    val zoom = zoomableState
    if (zoom.isAnimationRunning) return
    val pose = zoom.contentTransformation
    if (!pose.isSpecified) return
    if (pan != null) {
        if ((zoom.zoomFraction ?: 0f) > .001f) zoom.panBy(pan, animationSpec = SnapSpec())
    } else if ((zoom.zoomFraction ?: 0f) > .001f) {
        zoom.resetZoom(SnapSpec())
    } else {
        val fit = pose.scaleMetadata.initialScale
        val minimum = maxOf(fit.scaleX, fit.scaleY)
        val target = (minimum * 2f).coerceAtMost(zoom.zoomSpec.maximum.factor)
        if (target > minimum && minimum > 0f) zoom.zoomTo(target,
            centroid = Offset(viewport.width / 2f, viewport.height / 2f), animationSpec = SnapSpec())
    }
}

/** The pager has no reading checkpoint. Only the explicit locate command can move the text. */
@Composable
internal fun NovelIllustrationGallery(
    chapter: String, document: NovelDocument, blocks: List<Int>, startPage: Int,
    sourceId: String, limit: IntSize, active: Boolean, onDismiss: () -> Unit, onLocate: (Int) -> Unit,
) {
    if (startPage !in blocks.indices) return
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        ConfigureReaderDialogWindow(.84f)
        val pager = rememberPagerState(initialPage = startPage) { blocks.size }
        val cameras = remember { mutableStateMapOf<Int, ReaderImageState>() }
        val detailRetries = remember { mutableStateMapOf<Int, Int>() }
        val zoomed by remember(pager) {
            derivedStateOf {
                cameras[pager.settledPage]?.zoomableState?.let {
                    (it.zoomFraction ?: 0f) > .001f || it.isAnimationRunning
                } == true
            }
        }
        val motion = LocalMotionEnabled.current
        val accessible = LocalTouchExplorationEnabled.current
        val desktop = platformKind == PlatformKind.DESKTOP
        val focus = remember { FocusRequester() }
        var bodyFocused by remember { mutableStateOf(false) }
        var viewport by remember { mutableStateOf(IntSize.Zero) }
        val scope = rememberCoroutineScope()
        var chrome by remember { mutableStateOf(true) }
        val current = pager.settledPage
        val camera = cameras[current]
        val ready = active && !pager.isScrollInProgress
        val currentActive by rememberUpdatedState(active)
        fun goToPage(target: Int) {
            if (!ready || current != pager.settledPage || target !in blocks.indices || target == current) return
            scope.launch {
                if (!currentActive || pager.isScrollInProgress || current != pager.settledPage) return@launch
                if (motion && (target == current + 1 || target == current - 1)) pager.animateScrollToPage(target)
                else pager.scrollToPage(target)
            }
        }
        fun adjust(pan: Offset? = null) {
            if (!ready || camera == null) return
            scope.launch {
                if (currentActive && pager.settledPage == current && !pager.isScrollInProgress && cameras[current] === camera)
                    camera.adjustIllustration(viewport, pan)
            }
        }
        LaunchedEffect(active, accessible, chrome) {
            if (active && !accessible) focus.requestFocus()
        }
        val background = Color(0xFF101012)
        BoxWithConstraints(Modifier.fillMaxSize().background(background)
            .semantics { paneTitle = "本章插图" }
            .onSizeChanged { viewport = it }
            .onPreviewKeyEvent { event ->
                if (!active || event.isAltPressed || event.isCtrlPressed || event.isMetaPressed ||
                    event.isShiftPressed) return@onPreviewKeyEvent false
                when (event.key) {
                    Key.DirectionLeft, Key.DirectionRight, Key.DirectionUp, Key.DirectionDown -> {
                        // The D-pad and arrows belong to the focused controls while tabbing.
                        if (!bodyFocused || accessible) return@onPreviewKeyEvent false
                        if (event.type == KeyEventType.KeyDown) {
                            if (zoomed) adjust(when (event.key) {
                                Key.DirectionLeft -> Offset(viewport.width * .2f, 0f)
                                Key.DirectionRight -> Offset(-viewport.width * .2f, 0f)
                                Key.DirectionUp -> Offset(0f, viewport.height * .2f)
                                else -> Offset(0f, -viewport.height * .2f)
                            }) else when (event.key) {
                                Key.DirectionLeft -> goToPage(current - 1)
                                Key.DirectionRight -> goToPage(current + 1)
                                else -> return@onPreviewKeyEvent false
                            }
                        }
                    }
                    Key.PageUp -> if (event.type == KeyEventType.KeyDown) goToPage(current - 1)
                    Key.PageDown -> if (event.type == KeyEventType.KeyDown) goToPage(current + 1)
                    Key.MoveHome -> if (event.type == KeyEventType.KeyDown) goToPage(0)
                    Key.MoveEnd -> if (event.type == KeyEventType.KeyDown) goToPage(blocks.lastIndex)
                    Key.Z -> if (event.type == KeyEventType.KeyUp) adjust()
                    Key.Spacebar -> {
                        if (!bodyFocused || accessible) return@onPreviewKeyEvent false
                        if (event.type == KeyEventType.KeyUp) chrome = !chrome
                    }
                    Key.Escape -> if (event.type == KeyEventType.KeyUp) onDismiss()
                    else -> return@onPreviewKeyEvent false
                }
                true
            }.focusRequester(focus).onFocusChanged { bodyFocused = it.isFocused }.focusable()) {
            val decode = readerDecodeViewport(constraints.maxWidth, constraints.maxHeight)
            val preview = readerPreviewSize(decode.width, decode.height, limit.width, limit.height)
            val wide = maxWidth >= 440.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
            HorizontalPager(pager, Modifier.fillMaxSize(), key = { blocks[it] },
                userScrollEnabled = active && !zoomed && blocks.size > 1) { page ->
                val image = document.blocks[blocks[page]] as NovelBlock.Image
                // Preserve pager position and the zoom transform across a stop, but
                // attach a preview and its detail decoder only to intersecting pages.
                val visible by remember(pager, page) {
                    derivedStateOf(structuralEqualityPolicy()) {
                        val layout = pager.layoutInfo
                        layout.visiblePagesInfo.any {
                            it.index == page && it.offset < layout.viewportEndOffset &&
                                it.offset + layout.pageSize > layout.viewportStartOffset
                        }
                    }
                }
                val attached = active && visible
                var attempt by remember { mutableIntStateOf(0) }
                val detailAttempt = detailRetries[page] ?: 0
                key(attempt, detailAttempt) {
                    val pageCamera = rememberReaderImageState()
                    val failed = remember(preview) { mutableStateOf(false) }
                    val request = rememberNovelIllustrationRequest(image, sourceId, preview,
                        if (detailAttempt == 0) attempt else 0, failed, attached = attached && !failed.value)
                    // A failed image cannot receive the tap that normally brings the controls back.
                    if (attached && current == page && (failed.value || request == null)) LaunchedEffect(Unit) { chrome = true }
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        when {
                            !attached -> Unit
                            failed.value -> MotionTextButton(onClick = {
                                if (currentActive && !pager.isScrollInProgress && pager.settledPage == page) {
                                    detailRetries.remove(page)
                                    attempt++
                                }
                            }, enabled = ready && page == current) {
                                Text("插图读取失败 · 重试", color = Color.White)
                            }
                            request == null -> Text("插图地址不可用", color = Color.White)
                            else -> {
                                DisposableEffect(pageCamera) {
                                    cameras[page] = pageCamera
                                    onDispose {
                                        pageCamera.isImageDisplayed = false
                                        if (cameras[page] === pageCamera) cameras.remove(page)
                                    }
                                }
                                ReaderZoomableImage(request, "第 ${page + 1} 张插图", Modifier.fillMaxSize(),
                                    state = pageCamera, gesturesEnabled = active, onClick = {
                                        if (active && !accessible && !pager.isScrollInProgress && pager.settledPage == page)
                                            chrome = !chrome
                                    })
                                if (rememberDelayedBusy(!pageCamera.isImageDisplayed)) MotionBusyIndicator(
                                    Modifier.size(26.dp).semantics { contentDescription = "正在读取插图" },
                                    color = Color.White, strokeWidth = 2.dp)
                            }
                        }
                    }
                }
            }
            if (chrome || accessible) {
                Row(Modifier.align(Alignment.TopCenter).fillMaxWidth().background(background.copy(alpha = .85f))
                    .windowInsetsPadding(readerStatusInsets().union(WindowInsets.displayCutout)
                        .only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                    .padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (wide) Text(chapter.ifBlank { "本章插图" }, Modifier.weight(1f), color = Color.White, maxLines = 1,
                        overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                    val countModifier = if (wide) Modifier.padding(horizontal = 12.dp) else Modifier.weight(1f)
                    Text("${current + 1} / ${blocks.size}", countModifier.semantics {
                        liveRegion = LiveRegionMode.Polite
                        contentDescription = "第 ${current + 1} 张插图，共 ${blocks.size} 张"
                    }, style = MaterialTheme.typography.labelLarge, color = Color.White,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val zoomLabel = if (zoomed) "还原全图" else "放大插图"
                    val canZoom = ready && camera?.isImageDisplayed == true
                    MotionIconButton({
                        if (desktop && !accessible) focus.requestFocus()
                        adjust()
                    }, Modifier.size(48.dp), enabled = canZoom,
                        tooltip = if (desktop) "$zoomLabel · Z，放大后用方向键移动" else zoomLabel) {
                        Icon(if (zoomed) Icons.Outlined.ZoomOut else Icons.Outlined.ZoomIn, zoomLabel,
                            tint = Color.White.copy(alpha = if (canZoom) 1f else .4f))
                    }
                    MotionIconButton(onDismiss, Modifier.size(48.dp), tooltip = "关闭插图") {
                        Icon(Icons.Outlined.Close, "关闭插图", tint = Color.White)
                    }
                }
                Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(background.copy(alpha = .85f))
                    .windowInsetsPadding(readerNavigationInsets().union(WindowInsets.displayCutout)
                        .only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    if (camera?.isImageDisplayed == true) {
                        // Preserve the usable preview. Retry the local detail decoder
                        // independently, without forcing a second download on error.
                        if (camera.detailError != null) MotionTextButton(onClick = {
                            if (currentActive && pager.settledPage == current && !pager.isScrollInProgress &&
                                cameras[current] === camera && camera.detailError != null)
                                detailRetries[current] = (detailRetries[current] ?: 0) + 1
                        }, enabled = ready, modifier = Modifier.heightIn(min = 48.dp)) {
                            Text("当前显示预览 · 重试细节", color = Color.White,
                                maxLines = 2, overflow = TextOverflow.Ellipsis)
                        } else if (camera.detailNotice != null) Text("已按设备能力调整清晰度",
                            Modifier.padding(horizontal = 12.dp, vertical = 4.dp), color = Color.White,
                            style = MaterialTheme.typography.labelMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                        if (blocks.size > 1) MotionIconButton({ goToPage(current - 1) }, Modifier.size(48.dp),
                            enabled = ready && current > 0, tooltip = if (desktop) "上一张 · Page Up" else "上一张") {
                            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "上一张",
                                tint = Color.White.copy(alpha = if (ready && current > 0) 1f else .4f))
                        }
                        MotionTextButton(onClick = {
                            if (currentActive && !pager.isScrollInProgress && pager.settledPage == current) onLocate(blocks[current])
                        }, enabled = ready, modifier = Modifier.weight(1f, fill = false).heightIn(min = 48.dp)) {
                            Text(if (wide) "定位原文 · 第 ${blocks[current] + 1} 段" else "定位原文",
                                color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        if (blocks.size > 1) MotionIconButton({ goToPage(current + 1) }, Modifier.size(48.dp),
                            enabled = ready && current < blocks.lastIndex, tooltip = if (desktop) "下一张 · Page Down" else "下一张") {
                            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "下一张",
                                tint = Color.White.copy(alpha = if (ready && current < blocks.lastIndex) 1f else .4f))
                        }
                    }
                }
            }
        }
    }
}
