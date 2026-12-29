package dev.mangaflow.anime.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.chrisbanes.haze.HazeState
import dev.mangaflow.anime.player.AnimePlayer
import dev.mangaflow.anime.player.AnimePlayerState
import dev.mangaflow.platform.normalizeNfkc
import dev.mangaflow.platform.windowsPlatform
import dev.mangaflow.ui.MangaFormField
import dev.mangaflow.ui.MediaCoverLoading
import dev.mangaflow.ui.mangaMetricValueStyle
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.MotionDialog
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.MotionTextButton

/** Keep the identity and the opening clock, never the native frame or its track data. */
internal class AnimeTimeJump(state: AnimePlayerState) {
    val duration = state.durationMs
    val origin = state.positionMs
    private val session = state.sessionGeneration
    private val timeline = state.timelineGeneration
    private val asset = state.assetKey
    private val episode = state.episodeId

    fun owns(state: AnimePlayerState) = state.sessionGeneration == session && state.timelineGeneration == timeline &&
        state.assetKey == asset && state.episodeId == episode && state.durationMs == duration &&
        !state.inPictureInPicture && !state.awaitingSeek && state.error == null
}

private const val clockLimit = 20

/** Seconds or the same colon-separated media time as the transport. Never clamp an
 * invalid paste to the end: reaching the end can advance a whole episode. */
private fun animeClockTarget(raw: String): Long? {
    if (raw.isBlank() || raw.length > clockLimit) return null
    val text = normalizeNfkc(raw).trim()
    val fraction = text.substringAfter('.', "")
    if ('.' in text && (fraction.length != 1 || fraction.first() !in '0'..'9')) return null
    val parts = text.substringBefore('.').split(':')
    if (parts.size !in 1..3) return null
    var seconds = 0L
    for ((index, part) in parts.withIndex()) {
        if (part.isEmpty() || part.any { it !in '0'..'9' }) return null
        val amount = part.toIntOrNull() ?: return null
        if (index != 0 && (part.length > 2 || amount > 59)) return null
        seconds = seconds * 60 + amount
    }
    return seconds * 1_000 + (fraction.toIntOrNull() ?: 0) * 100L
}

@Composable
internal fun AnimeTimeJumpDialog(
    request: AnimeTimeJump?, player: AnimePlayer, backdrop: HazeState, onDismiss: () -> Unit,
    onCommit: (AnimeTimeJump, Long) -> Unit,
) {
    var retained by remember { mutableStateOf<AnimeTimeJump?>(null) }
    SideEffect { if (request != null) retained = request }
    val shown = request ?: retained
    MotionDialog(request != null, onDismiss, maximumWidth = 380.dp, onClosed = { retained = null }) {
        if (shown != null) key(shown) {
            val window = LocalWindowInfo.current
            var wasFocused by remember { mutableStateOf(false) }
            val keyboard = LocalSoftwareKeyboardController.current
            val focus = remember { FocusRequester() }
            var text by remember { mutableStateOf("") }
            val parsed = remember(text) { animeClockTarget(text) }
            val target = parsed?.takeIf { it < shown.duration }
            // Desktop's existing thumbnail reader can open an isolated stream.
            // Only an explicit preview may do that, never typing or confirming.
            var preview by remember(target) { mutableStateOf(false) }
            var frame by remember(target) { mutableStateOf<ImageBitmap?>(null) }
            var failed by remember(target) { mutableStateOf(false) }
            LaunchedEffect(request, target, preview) {
                if (preview && frame == null && target != null && request === shown && window.isWindowFocused &&
                    shown.owns(player.state.value) && animeClockTarget(text) == target) {
                    failed = false
                    val image = player.timelineThumbnail(target)
                    if (shown.owns(player.state.value)) {
                        frame = image
                        failed = image == null
                    }
                }
            }
            val error = when {
                text.isBlank() -> null
                parsed == null -> "请输入秒数或 分:秒，可精确到 0.1 秒"
                target == null -> "需早于片尾 ${animeTime(shown.duration)}"
                else -> null
            }
            fun confirm() {
                val position = target ?: return
                if (request !== shown || !window.isWindowFocused || animeClockTarget(text) != position) return
                keyboard?.hide()
                onCommit(shown, position)
            }
            // The parent desktop window may drop to STARTED while this modal
            // owns input. Leaving the modal itself retires its uncommitted text.
            LaunchedEffect(request, window.isWindowFocused) {
                if (request === shown && window.isWindowFocused) {
                    wasFocused = true
                    withFrameNanos { }
                    runCatching { focus.requestFocus() }
                } else if (request === shown && wasFocused) onDismiss()
            }
            var enter by remember { mutableStateOf<Pair<Key, String>?>(null) }
            AnimePanelSurface(backdrop) {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("跳到时间", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                            Text("${animeTime(shown.origin)} / ${animeTime(shown.duration)}",
                                style = mangaMetricValueStyle(13.sp, 19.sp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (windowsPlatform) MotionTextButton(onClick = { preview = !preview },
                            enabled = target != null, modifier = Modifier.heightIn(min = 44.dp),
                            contentPadding = PaddingValues(horizontal = 6.dp)) {
                            Text(if (preview) "收起" else "预览", maxLines = 1)
                        }
                        MotionIconButton(onClick = onDismiss, modifier = Modifier.size(44.dp), tooltip = "取消跳转") {
                            Icon(Icons.Outlined.Close, "取消跳转", Modifier.size(20.dp))
                        }
                    }
                    MangaFormField(text, { text = it.take(clockLimit + 1) },
                        modifier = Modifier.fillMaxWidth().focusRequester(focus)
                            .onFocusChanged { if (!it.isFocused) enter = null }
                            .onPreviewKeyEvent { event ->
                                if (event.key != Key.Enter && event.key != Key.NumPadEnter) return@onPreviewKeyEvent false
                                if (event.isAltPressed || event.isCtrlPressed || event.isMetaPressed || event.isShiftPressed) {
                                    enter = null
                                    return@onPreviewKeyEvent false
                                }
                                if (event.type == KeyEventType.KeyDown && enter == null) enter = event.key to text
                                if (event.type == KeyEventType.KeyUp) {
                                    val pressed = enter
                                    enter = null
                                    if (pressed != null && pressed.first == event.key && pressed.second == text) confirm()
                                }
                                true
                            },
                        label = { Text("分:秒 或 秒数", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        placeholder = { Text(if (shown.duration >= 3_600_000) "1:02:03 或 3723" else "1:30 或 90") },
                        textStyle = mangaMetricValueStyle(16.sp, 22.sp), singleLine = true, isError = error != null,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Go),
                        keyboardActions = KeyboardActions(onGo = { confirm() }))
                    val hint = if (preview && failed) "暂无预览画面，仍可跳转" else "也支持 时:分:秒，可精确到 0.1 秒"
                    Text(error ?: hint, style = MaterialTheme.typography.bodySmall,
                        color = if (error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                    MotionButton(onClick = ::confirm, modifier = Modifier.fillMaxWidth().heightIn(min = 46.dp),
                        enabled = request === shown && target != null) {
                        Text(if (target == null) "前往" else "前往 ${animeSeekTime(target, target % 1_000L != 0L)}",
                            style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"))
                    }
                    if (preview) Box(Modifier.fillMaxWidth().height(126.dp), contentAlignment = Alignment.Center) {
                        val image = frame
                        if (image != null) Image(image, "目标位置预览", Modifier.fillMaxSize())
                        else MediaCoverLoading(Modifier.semantics {
                            if (!failed) contentDescription = "正在读取预览画面"
                        })
                    }
                }
            }
        }
    }
}
