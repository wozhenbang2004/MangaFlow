@file:OptIn(me.saket.telephoto.ExperimentalTelephotoApi::class)

package dev.mangaflow.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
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
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.LocalTouchExplorationEnabled
import dev.mangaflow.ui.motion.MotionBusyIndicator
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.motion.rememberDelayedBusy
import kotlinx.coroutines.launch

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
        val zoomed by remember(pager) {
            derivedStateOf {
                cameras[pager.settledPage]?.zoomableState?.let {
                    (it.zoomFraction ?: 0f) > .001f || it.isAnimationRunning
                } == true
            }
        }
        val motion = LocalMotionEnabled.current
        val accessible = LocalTouchExplorationEnabled.current
        val focus = remember { FocusRequester() }
        val scope = rememberCoroutineScope()
        var chrome by remember { mutableStateOf(true) }
        val current = pager.settledPage
        val ready = active && !pager.isScrollInProgress
        fun step(delta: Int) {
            val target = current + delta
            if (!active || pager.isScrollInProgress || current != pager.settledPage || target !in blocks.indices) return
            scope.launch {
                if (motion) pager.animateScrollToPage(target) else pager.scrollToPage(target)
            }
        }
        LaunchedEffect(active, accessible, chrome) {
            if (active && !accessible) focus.requestFocus()
        }
        val background = Color(0xFF101012)
        BoxWithConstraints(Modifier.fillMaxSize().background(background)
            .semantics { paneTitle = "本章插图" }
            .onPreviewKeyEvent { event ->
                if (!active || event.isAltPressed || event.isCtrlPressed || event.isMetaPressed ||
                    event.isShiftPressed) return@onPreviewKeyEvent false
                when (event.key) {
                    Key.DirectionLeft, Key.PageUp -> if (event.type == KeyEventType.KeyDown) step(-1)
                    Key.DirectionRight, Key.PageDown -> if (event.type == KeyEventType.KeyDown) step(1)
                    Key.Escape -> if (event.type == KeyEventType.KeyUp) onDismiss()
                    else -> return@onPreviewKeyEvent false
                }
                true
            }.focusRequester(focus).focusable()) {
            val preview = with(LocalDensity.current) {
                readerPreviewSize(maxWidth.roundToPx(), maxHeight.roundToPx(), limit.width, limit.height)
            }
            val wide = maxWidth >= 440.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
            HorizontalPager(pager, Modifier.fillMaxSize(), key = { blocks[it] },
                userScrollEnabled = active && !zoomed && blocks.size > 1) { page ->
                val image = document.blocks[blocks[page]] as NovelBlock.Image
                var attempt by remember { mutableIntStateOf(0) }
                key(attempt) {
                    val failed = remember(preview) { mutableStateOf(false) }
                    val request = rememberNovelIllustrationRequest(image, sourceId, preview, attempt, failed)
                    // A failed image cannot receive the tap that normally brings the controls back.
                    if (current == page && (failed.value || request == null)) LaunchedEffect(Unit) { chrome = true }
                    val camera = rememberReaderImageState()
                    DisposableEffect(camera) {
                        cameras[page] = camera
                        onDispose { if (cameras[page] === camera) cameras.remove(page) }
                    }
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        when {
                            request == null -> Text("插图地址不可用", color = Color.White)
                            failed.value -> MotionTextButton(onClick = { attempt++ }, enabled = ready && page == current) {
                                Text("插图读取失败 · 重试", color = Color.White)
                            }
                            else -> {
                                ReaderZoomableImage(request, "第 ${page + 1} 张插图", Modifier.fillMaxSize(),
                                    state = camera, gesturesEnabled = active, onClick = {
                                        if (active && !accessible && !pager.isScrollInProgress && pager.settledPage == page)
                                            chrome = !chrome
                                    })
                                if (rememberDelayedBusy(!camera.isImageDisplayed)) MotionBusyIndicator(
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
                    Text(chapter.ifBlank { "本章插图" }, Modifier.weight(1f), color = Color.White, maxLines = 1,
                        overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                    Text("${current + 1} / ${blocks.size}", Modifier.padding(horizontal = 12.dp)
                        .semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.labelLarge,
                        color = Color.White, maxLines = 1)
                    MotionIconButton(onDismiss, Modifier.size(48.dp), tooltip = "关闭插图") {
                        Icon(Icons.Outlined.Close, "关闭插图", tint = Color.White)
                    }
                }
                Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(background.copy(alpha = .85f))
                    .windowInsetsPadding(readerNavigationInsets().union(WindowInsets.displayCutout)
                        .only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)),
                    horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                    if (blocks.size > 1) MotionIconButton({ step(-1) }, Modifier.size(48.dp),
                        enabled = ready && current > 0, tooltip = "上一张") {
                        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "上一张", tint = Color.White)
                    }
                    MotionTextButton(onClick = {
                        if (active && !pager.isScrollInProgress && pager.settledPage == current) onLocate(blocks[current])
                    }, enabled = ready, modifier = Modifier.weight(1f, fill = false).heightIn(min = 48.dp)) {
                        Text(if (wide) "定位原文 · 第 ${blocks[current] + 1} 段" else "定位原文",
                            color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (blocks.size > 1) MotionIconButton({ step(1) }, Modifier.size(48.dp),
                        enabled = ready && current < blocks.lastIndex, tooltip = "下一张") {
                        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "下一张", tint = Color.White)
                    }
                }
            }
        }
    }
}
