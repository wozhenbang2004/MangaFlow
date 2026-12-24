package dev.mangaflow.anime.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.mangaflow.anime.downloads.AnimeEpisodeDownloadChoice
import dev.mangaflow.anime.downloads.AnimeEpisodeDownloadTarget
import dev.mangaflow.anime.downloads.AnimeOfflineDownloadChoices
import dev.mangaflow.anime.downloads.animeDownloadFrameModes
import dev.mangaflow.enhancement.FrameMode
import dev.mangaflow.enhancement.FrameQuality
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.ui.motion.MotionButton

private enum class DownloadMode { DEFAULT, ORIGINAL, ENHANCE }

/** Edits a one-time download draft. It never writes playback or global enhancement settings. */
@Composable
internal fun AnimeEpisodeDownloadChoices(
    target: AnimeEpisodeDownloadTarget,
    options: AnimeOfflineDownloadChoices,
    current: Boolean,
    submitting: Boolean,
    onSubmit: (AnimeEpisodeDownloadChoice) -> Unit,
) {
    var mode by remember(target) { mutableStateOf(DownloadMode.DEFAULT) }
    var model by remember(target) { mutableStateOf<String?>(null) }
    var frames by remember(target) { mutableStateOf(FrameMode.ORIGINAL) }
    var motion by remember(target) { mutableStateOf<FrameQuality?>(null) }
    val enabled = current && !submitting
    val choice = when (mode) {
        DownloadMode.DEFAULT -> AnimeEpisodeDownloadChoice.FollowDefaults
        DownloadMode.ORIGINAL -> AnimeEpisodeDownloadChoice.OriginalOnly
        DownloadMode.ENHANCE -> AnimeEpisodeDownloadChoice.Enhance(model, frames, motion).takeIf {
            options.isAvailable && options.policy(it) != null
        }
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(target.subject, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            AnimeQuietLabel(listOfNotNull(animeEpisodeLabel(target.episode), animeEpisodeSubtitle(target.episode),
                target.source.takeIf(String::isNotBlank)).distinct().joinToString(" · "))
        }
        if (!current) AnimeQuietLabel("播放内容已切换。返回播放设置，重新选择要下载的剧集。")
        Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            AnimePaneChoice("沿用默认", mode == DownloadMode.DEFAULT, { mode = DownloadMode.DEFAULT }, Icons.Outlined.Tune,
                detail = "新任务沿用现有番剧偏好；已有下载保留原选择。", enabled = enabled)
            AnimePaneChoice("仅下载原片", mode == DownloadMode.ORIGINAL, { mode = DownloadMode.ORIGINAL }, Icons.Outlined.Download,
                detail = "这次不自动增强，下载后仍可手动处理。", enabled = enabled)
            if (options.isAvailable || mode == DownloadMode.ENHANCE) AnimePaneChoice("下载后离线增强", mode == DownloadMode.ENHANCE,
                { mode = DownloadMode.ENHANCE }, Icons.Outlined.AutoAwesome, detail = "先保存原片，再尝试另存增强版。不更改当前播放。",
                enabled = enabled && options.isAvailable)
        }
        if (!options.isAvailable) AnimeQuietLabel(if (target.canTryOfflineEnhancement)
            "尚未确认有可用的离线增强组件或模型；原片仍可下载。"
        else "来源声明的格式不适用于 Android 的单文件 MP4 增强；仍可下载原片。")
        if (mode == DownloadMode.ENHANCE && options.isAvailable) {
            AnimeOfflineEnhancementFields(options,
                AnimeEpisodeDownloadChoice.Enhance(model, frames, motion),
                enabled, target.canTryOfflineFrames, pendingDownload = true) { update ->
                val next = update(AnimeEpisodeDownloadChoice.Enhance(model, frames, motion))
                model = next.videoModelId
                frames = next.frameMode
                motion = next.frameQuality
            }
        }
        MotionButton(onClick = { choice?.let(onSubmit) }, enabled = enabled && choice != null,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            Text(if (submitting) "正在登记下载" else "开始下载")
        }
    }
}

/** The one-time offline recipe fields are shared by new downloads and saved originals. */
@Composable
internal fun AnimeOfflineEnhancementFields(
    options: AnimeOfflineDownloadChoices,
    draft: AnimeEpisodeDownloadChoice.Enhance,
    enabled: Boolean,
    canTryOfflineFrames: Boolean,
    pendingDownload: Boolean = false,
    onChange: ((AnimeEpisodeDownloadChoice.Enhance) -> AnimeEpisodeDownloadChoice.Enhance) -> Unit,
) {
    val model = draft.videoModelId
    val frames = draft.frameMode
    val motion = draft.frameQuality
    val availableFrameQualities = options.framesFor(model)
    if (platformKind == PlatformKind.ANDROID)
        AnimeQuietLabel(if (pendingDownload)
            "Android 需在下载完成后确认原片是单文件 MP4。不符合时只保留原片。"
            else "Android 需确认原片是单文件 MP4。不符合时只保留原片。")
    Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("画质", style = MaterialTheme.typography.titleSmall)
        fun chooseModel(id: String?) = onChange { current ->
            val reset = current.frameMode != FrameMode.ORIGINAL &&
                options.framesFor(id).none { it.quality == current.frameQuality }
            current.copy(videoModelId = id,
                frameMode = if (reset) FrameMode.ORIGINAL else current.frameMode,
                frameQuality = if (reset) null else current.frameQuality)
        }
        AnimePaneChoice("原画", model == null, { chooseModel(null) }, enabled = enabled)
        options.qualityModels.forEach { installed -> key(installed.id) {
            AnimePaneChoice(installed.title, model == installed.id, { chooseModel(installed.id) },
                count = "${installed.nativeScale}×", enabled = enabled)
        } }
    }
    Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("帧率目标", style = MaterialTheme.typography.titleSmall)
        animeDownloadFrameModes.forEach { targetMode ->
            if (targetMode == FrameMode.ORIGINAL || availableFrameQualities.isNotEmpty() || frames == targetMode) {
                AnimePaneChoice(if (targetMode == FrameMode.ORIGINAL) "保留原帧率" else targetMode.label,
                    frames == targetMode, {
                        onChange { current ->
                            val currentOffers = options.framesFor(current.videoModelId)
                            if (targetMode != FrameMode.ORIGINAL && currentOffers.isEmpty()) current
                            else {
                                val selectedMotion = if (targetMode != FrameMode.ORIGINAL &&
                                    currentOffers.none { it.quality == current.frameQuality })
                                    currentOffers.firstOrNull()?.quality else current.frameQuality
                                current.copy(frameMode = targetMode, frameQuality = selectedMotion)
                            }
                        }
                    }, enabled = enabled && (targetMode == FrameMode.ORIGINAL || availableFrameQualities.isNotEmpty()))
            }
        }
        if (availableFrameQualities.isEmpty()) AnimeQuietLabel(if (canTryOfflineFrames)
            "当前画质选择没有已安装的兼容离线补帧模型。" else "原片尺寸超出 Android 当前离线补帧范围。")
        else AnimeQuietLabel(if (pendingDownload) "最终帧率和可处理尺寸以下载原片校验为准。"
            else "最终帧率和可处理尺寸以原片校验为准。")
    }
    if (frames != FrameMode.ORIGINAL && availableFrameQualities.isNotEmpty()) {
        Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("补帧模型", style = MaterialTheme.typography.titleSmall)
            availableFrameQualities.forEach { offer -> key(offer.quality) {
                val doublePass = offer.quality == FrameQuality.FINE || offer.quality == FrameQuality.ULTRA
                AnimePaneChoice(offer.quality.label, motion == offer.quality, {
                    onChange { current ->
                        if (current.frameMode != FrameMode.ORIGINAL &&
                            options.framesFor(current.videoModelId).any { it.quality == offer.quality })
                            current.copy(frameQuality = offer.quality) else current
                    }
                }, detail = if (doublePass) "${offer.model.title} · 双向推理" else offer.model.title,
                    enabled = enabled)
            } }
        }
    }
}
