package dev.mangaflow.enhancement.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.mangaflow.anime.player.AnimePlayerState
import dev.mangaflow.anime.player.AnimeVideoEnhancementPhase
import dev.mangaflow.anime.ui.currentEnhancementProtection
import dev.mangaflow.anime.ui.desktopMotionStatus
import dev.mangaflow.enhancement.EnhancementContent
import dev.mangaflow.enhancement.EnhancementPolicy
import dev.mangaflow.enhancement.EnhancementSignal
import dev.mangaflow.enhancement.FrameMode
import dev.mangaflow.enhancement.QualityTier
import dev.mangaflow.enhancement.engine.EngineInventory
import dev.mangaflow.enhancement.enhancementPresetDescription
import dev.mangaflow.enhancement.realtimePlaybackFrameModel
import dev.mangaflow.platform.formatDecimal

/** Windows' filter/decoder state and recent delivery figures are not screen presentation. */
@Composable
internal fun WindowsPlaybackEnhancementOverview(
    draft: EnhancementPolicy,
    confirmed: EnhancementPolicy,
    playback: AnimePlayerState?,
    signals: AnimeEnhancementSignals?,
    inventory: EngineInventory,
) {
    val picture = remember(draft, inventory) {
        val modelId = draft.modelId ?: draft.animePresetModels[draft.tier]
        val model = inventory.models.firstOrNull { it.id == modelId }?.title
            ?: inventory.engines.firstOrNull { it.id == modelId }?.title
        if (draft.tier == QualityTier.ORIGINAL) listOfNotNull("原画", model?.let { "保留 $it" }).joinToString(" · ")
        else listOfNotNull(
            "已关闭".takeUnless { draft.realtimeEnhancementEnabled },
            if (draft.adaptiveVideoScale) "设置 ${draft.scale}×（自适应仅安卓）" else "${draft.scale}×",
            model ?: if (modelId != null) "已选模型" else
                enhancementPresetDescription(EnhancementContent.ANIME, draft, inventory).algorithm,
        ).joinToString(" · ")
    }
    val frames = remember(draft, inventory) {
        if (draft.frameMode == FrameMode.ORIGINAL) "原始帧率"
        else listOfNotNull("已关闭".takeUnless { draft.realtimeInterpolationEnabled },
            if (draft.frameMode == FrameMode.CUSTOM) "${draft.customFps} FPS" else draft.frameMode.label,
            inventory.realtimePlaybackFrameModel(draft.frameQuality)?.title ?: draft.frameQuality.label,
        ).joinToString(" · ")
    }
    val selected: @Composable (Modifier) -> Unit = { modifier ->
        WindowsEnhancementReadoutGroup("所选策略", listOf("画质" to picture, "补帧" to frames), modifier)
    }
    val actual: @Composable (Modifier) -> Unit = { modifier ->
        if (playback == null) WindowsEnhancementReadoutGroup("本番运行", listOf("播放" to "暂无运行回执"), modifier)
        else WindowsEnhancementReadoutGroup("本番运行", listOf(
            "画质" to playback.pictureReceipt(confirmed, signals?.picture),
            "补帧" to playback.windowsMotionReceipt(confirmed, signals?.frames),
            "视频输出" to playback.videoOutputReceipt(),
        ), modifier)
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        if (maxWidth >= 406.dp * scale) Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            selected(Modifier.weight(1f))
            actual(Modifier.weight(1f))
        } else Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            selected(Modifier.fillMaxWidth())
            actual(Modifier.fillMaxWidth())
        }
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.onSurface.copy(alpha = .10f))
}

@Composable
private fun WindowsEnhancementReadoutGroup(title: String, readings: List<Pair<String, String>>, modifier: Modifier) {
    Column(modifier.padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall)
        readings.forEach { (name, value) ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(name, Modifier.weight(.70f), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(value, Modifier.weight(1.6f), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

private fun AnimePlayerState.pictureReceipt(policy: EnhancementPolicy, signal: EnhancementSignal?): String = when {
    hasVideoTracks == false -> "无视频轨道"
    preEnhanced -> "播放离线增强版"
    videoEnhancement.renderedOriginalFallback -> "已恢复原画"
    !policy.realtimeEnhancementEnabled || policy.tier == QualityTier.ORIGINAL ->
        if (videoEnhancement.phase == AnimeVideoEnhancementPhase.OFF) "未报告增强输出" else "等待切回原画"
    signal == EnhancementSignal.SUSPENDED -> "保护暂缓"
    videoEnhancement.phase == AnimeVideoEnhancementPhase.FAILED -> "增强失败"
    videoEnhancement.phase == AnimeVideoEnhancementPhase.UNAVAILABLE -> "增强未生效"
    signal?.showing == true -> "已检测到增强输出"
    signal == EnhancementSignal.PAUSED -> "暂停测量"
    videoEnhancement.phase == AnimeVideoEnhancementPhase.ACTIVE && nativeReceiptWithoutOutputFps() &&
        nativeVideoStatistics?.confirmedSpatialOutputSize != null -> "已确认增强处理 · 未报告视频帧率"
    else -> "等待增强输出回执"
}

/** The filter receipt is not a measured video output or screen-presented FPS. */
internal fun AnimePlayerState.windowsMotionReceipt(policy: EnhancementPolicy, signal: EnhancementSignal?): String = when {
    hasVideoTracks == false -> "无视频轨道"
    preEnhanced -> "播放离线增强版"
    !policy.realtimeInterpolationEnabled || policy.frameMode == FrameMode.ORIGINAL ->
        if (realtimeMotion == null || realtimeMotion.phase == AnimeVideoEnhancementPhase.OFF) "未报告补帧输出" else "等待切回原帧率"
    currentEnhancementProtection()?.motion == true -> "保护暂缓"
    realtimeMotion?.phase == AnimeVideoEnhancementPhase.ACTIVE && signal?.showing != true -> when {
        !isPlaying || playbackSuppressed -> "暂停测量"
        nativeReceiptWithoutOutputFps() && realtimeMotion?.graphFps?.let { it.isFinite() && it > 0.0 } == true ->
            "补帧滤镜已运行 · 未报告视频帧率"
        else -> "等待补帧输出回执"
    }
    else -> desktopMotionStatus()
}

// A native model/filter receipt is useful even on a renderer with no published-frame counter.
private fun AnimePlayerState.nativeReceiptWithoutOutputFps(): Boolean =
    isPlaying && !isBuffering && !playbackSuppressed && firstFrameRendered != false && rendererOutputFps() == null

private fun AnimePlayerState.rendererOutputFps(): Double? =
    frameMetrics?.outputFps?.takeIf { it.isFinite() && it >= 0.0 }

private fun AnimePlayerState.videoOutputReceipt(): String {
    if (hasVideoTracks == false) return "无视频轨道"
    if (isBuffering) return "缓冲中"
    if (!isPlaying || playbackSuppressed) return "暂停测量"
    if (firstFrameRendered == false) return "等待画面"
    val presented = presentedFps?.takeIf { it.isFinite() && it >= 0.0 }
    if (presented != null) return "屏幕呈现 ${formatDecimal(presented, 1)} FPS"
    val output = rendererOutputFps()
    return if (output != null) "最近 ${formatDecimal(output, 1)} FPS · 屏幕未测"
    else "未报告帧率 · 屏幕未测"
}
