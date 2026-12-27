package dev.mangaflow.anime.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.mangaflow.anime.*
import dev.mangaflow.anime.player.AnimePlayerPhase
import dev.mangaflow.anime.player.AnimePlayerState
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.MotionTextButton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private class SkipDraft(times: AnimeEpisodeSkips) {
    var opening by mutableStateOf(times.openingSeconds.toString())
    var ending by mutableStateOf(times.endingSeconds.toString())

    fun times(): AnimeEpisodeSkips? {
        val start = durationSeconds(opening) ?: return null
        val end = durationSeconds(ending) ?: return null
        return AnimeEpisodeSkips(start, end)
    }

    // The saved unit stays whole seconds. Only the leading component can exceed 59.
    private fun durationSeconds(text: String): Int? {
        val pieces = text.trim().split(':', '：', limit = 4)
        if (pieces.size > 3) return null
        var seconds = 0L
        for ((index, piece) in pieces.withIndex()) {
            if (piece.isEmpty() || piece.any { !it.isDigit() }) return null
            val part = piece.toIntOrNull() ?: return null
            if (index > 0 && (part > 59 || piece.length > 2)) return null
            seconds = seconds * 60L + part
            if (seconds > Int.MAX_VALUE) return null
        }
        return seconds.toInt()
    }
}

internal fun AnimeEpisodeSkips.skipSummary(): String =
    if (openingSeconds == 0 && endingSeconds == 0) "完整播放" else "片头 ${openingSeconds} 秒 · 片尾 ${endingSeconds} 秒"

@Composable
private fun SkipPreview(times: AnimeEpisodeSkips?, duration: Long) {
    val timing = times?.takeIf { it.fits(duration) }
    val start = timing?.openingMs ?: 0L
    val end = duration - (timing?.endingMs ?: 0L)
    val palette = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth().height(7.dp).clip(RoundedCornerShape(50))) {
            if (start > 0L) Spacer(Modifier.fillMaxHeight().weight(start.toFloat()).background(palette.surfaceVariant))
            Spacer(Modifier.fillMaxHeight().weight((end - start).toFloat()).background(palette.primary))
            if (end < duration) Spacer(Modifier.fillMaxHeight().weight((duration - end).toFloat()).background(palette.surfaceVariant))
        }
        AnimeQuietLabel("按本集时长预览 · ${animeTime(start)} – ${animeTime(end)}")
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AnimeSkipEditor(controller: AnimeController, screen: AnimeScreenState, current: AnimePlayerState?,
    custom: AnimeEpisodeSkips?, visible: Boolean) {
    val subject = screen.detail?.takeUnless { it.isLocalVideo }?.subject
    val epoch = screen.libraryRestoreEpoch
    val defaults = screen.settings.defaultSkips
    val scope = rememberCoroutineScope()
    var forWork by remember(subject?.id, epoch) { mutableStateOf(subject != null) }
    val workDraft = remember(subject?.id, epoch, custom, custom ?: defaults) { SkipDraft(custom ?: defaults) }
    val globalDraft = remember(epoch, defaults) { SkipDraft(defaults) }
    val draft = if (forWork) workDraft else globalDraft
    val saved = if (forWork) custom else defaults
    var busy by remember(subject?.id, epoch) { mutableStateOf(false) }
    var message by remember(subject?.id, epoch) { mutableStateOf<String?>(null) }
    val enabled = visible && !busy && !screen.libraryReadUnavailable
    val live = current?.takeIf { it.phase == AnimePlayerPhase.READY && !it.awaitingSeek &&
        it.positionMs in 0L..it.durationMs && it.durationMs in 1L..(Int.MAX_VALUE * 1_000L) }
    val times = draft.times()
    val ending by controller.endingOffer.collectAsStateWithLifecycle()
    val offer = ending?.takeIf {
        live != null && it.matches(live) && screen.detail?.subject?.id == it.subjectId &&
            screen.selectedEpisodeId == it.episodeId && !screen.resolving &&
            screen.pendingPlayback == null && screen.playbackTarget == null
    }
    var endingMessage by remember(current?.sessionGeneration) { mutableStateOf<String?>(null) }

    fun capture(opening: Boolean) {
        val shown = live ?: return
        val now = controller.player.state.value
        if (!enabled || now.sessionGeneration != shown.sessionGeneration || now.timelineGeneration != shown.timelineGeneration ||
            now.assetKey != shown.assetKey || now.episodeId != shown.episodeId || now.awaitingSeek ||
            now.phase != AnimePlayerPhase.READY || now.durationMs != shown.durationMs ||
            now.positionMs !in 0L..now.durationMs || controller.state.value.playbackTarget != null) {
            message = "播放位置已变化，请重新取点。"
            return
        }
        val seconds = ((if (opening) now.positionMs else now.durationMs - now.positionMs) + 500L) / 1_000L
        if (opening) draft.opening = seconds.toString() else draft.ending = seconds.toString()
        message = null
    }

    fun save(next: AnimeEpisodeSkips?) {
        if (busy || !enabled || next == null && !forWork) return
        val id = if (forWork) (subject?.id ?: return) else null
        busy = true
        message = null
        scope.launch {
            try {
                controller.saveEpisodeSkips(id, epoch, saved, next)
                message = if (next == null) "本番已跟随全局设置。" else "已保存，下次开播生效。"
            } catch (cancel: CancellationException) { throw cancel }
            catch (failure: Exception) { message = failure.message ?: "保存失败，请重试。" }
            finally { busy = false }
        }
    }

    Column(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (offer != null) {
            MotionTextButton(onClick = {
                endingMessage = if (controller.keepCurrentEnding(offer)) "本集将播完片尾，其他集仍按设置播放。"
                    else "播放位置已变化，请重新确认。"
            }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled = visible && !busy) {
                Text("仅本集保留片尾 · ${animeTime(offer.startMs)} 起")
            }
        }
        endingMessage?.let { Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
        if (subject != null) AnimeChoiceStrip(listOf("仅本番", "全局默认"), if (forWork) 0 else 1,
            onSelect = { forWork = it == 0; message = null }, active = enabled)
        val hint = when {
            forWork && custom == null -> "跟随全局 · ${defaults.skipSummary()}"
            forWork -> "本番已单独设置 · ${custom?.skipSummary()}"
            custom != null -> "本番已有单独设置，修改全局默认不会影响本番。"
            else -> "适用于所有跟随全局设置的视频。"
        }
        AnimeSectionTitle(if (forWork) subject?.title.orEmpty() else "全局默认", hint)
        AnimeQuietLabel("填时长，例如 90 秒可输入 90 或 1:30。片尾从结尾倒算。")
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val paired = maxWidth >= 230.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
            val fields: @Composable (Modifier) -> Unit = { width ->
                AnimeTextField(draft.opening, { draft.opening = it; message = null }, "片头时长", width, enabled = enabled)
                AnimeTextField(draft.ending, { draft.ending = it; message = null }, "片尾时长", width, enabled = enabled)
            }
            if (paired) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                fields(Modifier.weight(1f))
            } else Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { fields(Modifier.fillMaxWidth()) }
        }
        if (live != null) {
            SkipPreview(times, live.durationMs)
            AnimeQuietLabel("当前 ${animeTime(live.positionMs)} / ${animeTime(live.durationMs)} · 可暂停后取点")
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                MotionTextButton({ capture(true) }, Modifier.heightIn(min = 44.dp), enabled = enabled) {
                    Text("片头到这里")
                }
                MotionTextButton({ capture(false) }, Modifier.heightIn(min = 44.dp), enabled = enabled) {
                    Text("片尾从这里")
                }
            }
        }
        val warning = when {
            screen.libraryReadUnavailable -> "本机资料暂不可读，恢复后可以保存。"
            times == null -> "请用秒数、分:秒或时:分:秒，冒号后的每段须在 0 到 59 之间。"
            live != null && !times.fits(live.durationMs) -> "跳过时间覆盖整集，本集将完整播放。"
            else -> null
        }
        Text(warning ?: "填 0 可保留片头或片尾。下次开播生效，短于跳过总时长的视频会完整播放。",
            style = MaterialTheme.typography.bodySmall,
            color = if (warning == null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error)
        MotionButton({ times?.let(::save) }, Modifier.fillMaxWidth().heightIn(min = 48.dp),
            enabled = enabled && times != null && times != saved) {
            Text(when {
                busy -> "正在保存…"
                times == saved && saved != null -> "已保存"
                forWork -> "保存本番设置"
                else -> "保存全局默认"
            })
        }
        if (forWork && custom != null) MotionTextButton({ save(null) },
            Modifier.fillMaxWidth().heightIn(min = 44.dp), enabled = enabled) {
            Text("恢复跟随全局")
        }
        message?.let { Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
    }
}
