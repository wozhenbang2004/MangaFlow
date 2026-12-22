package dev.mangaflow.enhancement.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.mangaflow.anime.player.AnimePlayerPhase
import dev.mangaflow.anime.player.AnimePlayerState
import dev.mangaflow.anime.player.AnimeVideoEnhancementMode
import dev.mangaflow.anime.player.AnimeVideoEnhancementPhase
import dev.mangaflow.anime.player.AnimeEnhancementProtectionCause
import dev.mangaflow.anime.ui.desktopMotionStatus
import dev.mangaflow.anime.ui.currentEnhancementProtection
import dev.mangaflow.anime.ui.currentPictureSubmission
import dev.mangaflow.enhancement.EnhancementContent
import dev.mangaflow.enhancement.EnhancementPolicy
import dev.mangaflow.enhancement.EnhancementSessionMetrics
import dev.mangaflow.enhancement.EnhancementTaskPhase
import dev.mangaflow.enhancement.QualityTier
import dev.mangaflow.enhancement.ReaderEnhancementState
import dev.mangaflow.enhancement.animeEnhancementSessionKey
import dev.mangaflow.enhancement.engine.EngineInventory
import dev.mangaflow.experience.ExperienceResources
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.formatDecimal
import dev.mangaflow.platform.monotonicTimeMillis
import dev.mangaflow.platform.platformKind
import dev.mangaflow.platform.windowsPlatform
import dev.mangaflow.ui.motion.MotionTabTreatment
import dev.mangaflow.ui.motion.MotionTabs
import dev.mangaflow.ui.motion.MotionTextButton

internal const val ANDROID_COMBINED_MOTION_HELP =
    "组合处理规则：未配置预处理模型且画质按 1× 处理时，Anime4K 或原尺寸实时修复先做画质、再补帧；其他组合先补帧。" +
        "实时补帧最高支持 1080p SDR 输入，实际速度取决于设备与组合负载。"

@Composable
internal fun EnhancementLiveStatus(
    content: EnhancementContent,
    sample: EnhancementSessionMetrics?,
    playback: AnimePlayerState?,
    resources: ExperienceResources,
    queued: Int,
    onOpenTasks: () -> Unit,
    showHeading: Boolean = true,
    animeScope: Int? = null,
    onAnimeScopeChange: ((Int) -> Unit)? = null,
    readerState: ReaderEnhancementState? = null,
    policy: EnhancementPolicy? = null,
    inventory: EngineInventory? = null,
) {
    if (content == EnhancementContent.ANIME) {
        AnimeEnhancementStatus(sample, playback, resources, queued, onOpenTasks, showHeading,
            animeScope, onAnimeScopeChange)
        return
    }
    var expanded by remember(content, sample?.sessionKey) { mutableStateOf(false) }
    var deviceExpanded by remember(content, sample?.sessionKey) { mutableStateOf(false) }
    val currentTask = readerState?.currentTask
    val currentReady = readerState?.currentEnhanced ?: sample?.currentEnhanced
    val actual = when {
        policy?.tier == QualityTier.ORIGINAL -> "当前选择原图"
        currentReady == true -> "本页增强文件已备"
        currentTask?.phase == EnhancementTaskPhase.RUNNING -> "正在增强本页，原图可继续阅读"
        currentTask?.phase == EnhancementTaskPhase.FAILED -> "本页增强未完成，可查看原因并重试"
        currentTask?.phase == EnhancementTaskPhase.PAUSED -> "本页增强已暂停"
        currentTask?.phase == EnhancementTaskPhase.CANCELLED -> "本页增强已取消"
        currentTask?.phase == EnhancementTaskPhase.COMPLETED -> "增强已完成，正在准备本页显示"
        currentTask != null -> "本页增强正在等待"
        currentReady == false -> "本页尚无增强结果，原图可继续阅读"
        else -> "等待本页增强状态"
    }
    val summary = actual + if (readerState?.nextReady ?: (sample?.nextReady == true)) " · 前方增强已备" else ""
    val configuredModel = policy?.modelId?.let { id ->
        inventory?.models?.firstOrNull { it.id == id }?.title ?: "所选模型未就绪"
    } ?: "自动选择${policy?.tier?.let { " · ${it.label}" }.orEmpty()}"
    EnhancementSection("运行状态", Icons.Outlined.Speed, summary,
        action = { EnhancementDetailToggle(expanded, { expanded = !expanded }) }) {
        EnhancementValue("所选模型", configuredModel)
        currentTask?.let { task ->
            EnhancementValue(task.title ?: "当前任务", task.readableStatus())
            if (task.phase == EnhancementTaskPhase.RUNNING) task.progress?.detail?.let { EnhancementQuiet(it) }
        }
        MotionTextButton(onOpenTasks, contentPadding = PaddingValues(horizontal = 0.dp)) {
            Icon(Icons.Outlined.Layers, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
            Text(if (queued > 0) "$queued 项任务" else "任务记录", style = MaterialTheme.typography.labelMedium)
        }
        sample?.reason?.takeIf { it != currentTask?.reason }?.let { EnhancementQuiet(it) }
        if (expanded) {
            if ((sample?.imageSamples ?: 0) > 0) {
                EnhancementValue("整页增强 P50 / P95", millis(sample?.imageP50Millis) + " / " + millis(sample?.imageP95Millis),
                    "整页实际耗时，包含引擎处理与输出；与 GPU 执行耗时分开。")
                EnhancementValue("处理页样本", sample?.imageSamples.toString())
            } else EnhancementQuiet("尚未完成处理页，完成后才有整页耗时样本。")
            EnhancementValue("本页增强结果", if (currentReady == true)
                listOfNotNull(sample?.model, dimensions(sample?.outputWidth, sample?.outputHeight)).joinToString(" · ")
                    .ifBlank { "文件已备，等待尺寸信息" }
                else "尚未产出")
            EnhancementValue("增强 GPU 计时", if (sample?.gpuP50Millis != null || sample?.gpuP95Millis != null)
                millis(sample?.gpuP50Millis) + " / " + millis(sample?.gpuP95Millis) else "暂无计时观测")
            EnhancementValue("增强缓存命中", sample?.let { metric -> metric.cacheHitRatio?.let {
                formatDecimal(it * 100, 1) + "% · ${metric.cacheHits}/${metric.cacheLookups}"
            } } ?: "尚无查询样本")
            EnhancementDivider()
            EnhancementSection("设备读数", Icons.Outlined.Memory,
                listOfNotNull(resources.processCpuLoad?.let { "CPU ${percent(it)}" },
                    resources.processResidentBytes?.let { "内存 ${enhancementBytes(it)}" }).joinToString(" · ")
                    .ifBlank { "等待设备采样" },
                action = { EnhancementDetailToggle(deviceExpanded, { deviceExpanded = !deviceExpanded }) }) {
                if (deviceExpanded) {
                    EnhancementValue("进程 CPU / 系统 CPU", percent(resources.processCpuLoad) + " / " + percent(resources.cpuLoad))
                    EnhancementValue("进程驻留内存", enhancementBytes(resources.processResidentBytes))
                    EnhancementValue("进程堆 / 上限", enhancementBytes(resources.processHeapBytes) + " / " + enhancementBytes(resources.processHeapLimitBytes))
                    EnhancementValue("系统可用内存", enhancementBytes(resources.availableMemoryBytes))
                    EnhancementValue("热压力", thermalLabel(resources.thermalPressure))
                    EnhancementQuiet("当前版本未提供 GPU 负载与显存读数；缺测不代表增强没有执行。")
                    resources.sampledAtMillis?.let { time ->
                        EnhancementQuiet("设备数据距今 ${formatDecimal((monotonicTimeMillis() - time).coerceAtLeast(0) / 1000.0, 1)} 秒")
                    } ?: EnhancementQuiet("设备尚未提供采样。")
                }
            }
            sample?.adjustments?.takeLast(5)?.takeIf { it.isNotEmpty() }?.let { adjustments ->
                EnhancementDivider()
                Text("自动调整记录", style = MaterialTheme.typography.labelLarge)
                adjustments.forEach { EnhancementQuiet(it) }
            }
            playback?.videoEnhancement?.detail?.let { EnhancementQuiet(it) }
        }
    }
}

private fun millis(value: Double?): String = value?.let { formatDecimal(it, 2) + " ms" } ?: "不可用"
private fun percent(value: Double?): String = value?.let { formatDecimal(it * 100, 1) + "%" } ?: "不可用"
private fun dimensions(width: Int?, height: Int?): String? =
    if (width != null && height != null) "$width × $height" else null

/** Keep observed playback, renderer submissions and device readings in separate scopes. */
@Composable
private fun AnimeEnhancementStatus(
    sample: EnhancementSessionMetrics?,
    playback: AnimePlayerState?,
    resources: ExperienceResources,
    queued: Int,
    onOpenTasks: () -> Unit,
    showHeading: Boolean,
    animeScope: Int?,
    onAnimeScopeChange: ((Int) -> Unit)?,
) {
    var localScope by remember(playback?.assetKey, playback?.sessionGeneration) { mutableIntStateOf(0) }
    var playbackDetails by remember(playback?.assetKey, playback?.sessionGeneration) { mutableStateOf(false) }
    val scope = (animeScope ?: localScope).coerceIn(0, 2)
    val hasSession = playback?.assetKey != null && playback.phase !in setOf(AnimePlayerPhase.IDLE, AnimePlayerPhase.RELEASED)
    val metrics = sample?.takeIf {
        hasSession && playback != null && it.content == EnhancementContent.ANIME &&
            it.sessionKey == animeEnhancementSessionKey(playback)
    }
    val effect = playback?.videoEnhancement.takeIf { hasSession }
    val prepared = playback?.preparedVideoWindow.takeIf { hasSession }
    val observation = effect?.observation
    val desktop = platformKind == PlatformKind.DESKTOP
    val native = playback?.nativeVideoStatistics.takeIf { hasSession }
    val playing = hasSession && playback?.isPlaying == true && !playback.isBuffering && !playback.playbackSuppressed &&
        playback.hasVideoTracks != false && playback.firstFrameRendered != false
    val submission = playback?.takeIf { hasSession }?.currentPictureSubmission()
    val recentlySubmitting = submission?.prepared == false
    val protection = playback?.currentEnhancementProtection()
    val stateLabel = when {
        playback?.phase == AnimePlayerPhase.ERROR -> "播放未成功"
        playback?.phase == AnimePlayerPhase.OPENING -> "正在打开视频"
        !hasSession -> "未开始播放"
        playback?.phase == AnimePlayerPhase.ENDED -> "本集已结束"
        playback?.playbackSuppressed == true -> "系统暂缓播放"
        playback?.playWhenReady == false -> "已暂停"
        playback?.isBuffering == true -> "正在缓冲"
        playback?.firstFrameRendered == false && playback.hasVideoTracks != false -> "等待首帧"
        playback?.hasVideoTracks == false -> "正在播放音轨"
        playing -> "播放中"
        else -> "等待播放状态"
    }
    val processingLabel = when {
        !hasSession -> "打开视频后显示本集数据，设备读数仍可查看。"
        playback?.preEnhanced == true -> "已选择离线增强版本"
        submission?.prepared == true -> "正在复用预处理帧"
        protection?.picture == true && protection.cause != AnimeEnhancementProtectionCause.GPU_BUDGET -> protection.description
        effect?.phase == AnimeVideoEnhancementPhase.FAILED -> "增强未成功 · 原因见处理页"
        effect?.phase == AnimeVideoEnhancementPhase.UNAVAILABLE -> "当前增强不可用 · 原因见处理页"
        effect?.mode == AnimeVideoEnhancementMode.OFF -> if (prepared != null) "增强帧已备，等待复用" else "当前使用原画"
        recentlySubmitting -> "正在提交增强帧"
        desktop && effect?.phase == AnimeVideoEnhancementPhase.ACTIVE -> "画质增强已生效"
        effect?.phase == AnimeVideoEnhancementPhase.ACTIVE -> if (playing) "等待当前位置的增强帧" else "增强已配置，正等待播放"
        desktop && effect?.phase == AnimeVideoEnhancementPhase.CONFIGURED -> "等待确认画质增强输出"
        effect?.phase == AnimeVideoEnhancementPhase.CONFIGURED -> "增强已配置 · 等待处理样本"
        else -> "等待增强处理样本"
    }
    val frameMetrics = playback?.frameMetrics.takeIf { playing }
    val currentFps = frameMetrics?.outputFps?.takeIf { !windowsPlatform || it.isFinite() && it >= 0.0 }
    val presentedFps = playback?.presentedFps.takeIf { playing }
        ?.takeIf { !windowsPlatform || it.isFinite() && it >= 0.0 }
    val estimatedFps = native?.estimatedFilterFps.takeIf { playing }
    val recentWindow = frameMetrics?.windowDurationMs?.takeIf { it < 4_500L }
        ?.let { "近 ${formatDecimal(it / 1000.0, 1)} 秒" } ?: "近 5 秒"
    val inputSize = dimensions(playback?.videoWidth, playback?.videoHeight).takeIf { hasSession }
    val submittedSize = submission?.dimensions
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (showHeading) Text("运行状态", style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.semantics { heading() })
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(when {
                playback?.phase == AnimePlayerPhase.ERROR -> Icons.Outlined.ErrorOutline
                !hasSession -> Icons.Outlined.PlayCircleOutline
                playback?.playWhenReady == false -> Icons.Outlined.Pause
                playing -> Icons.Outlined.PlayCircleOutline
                else -> Icons.Outlined.Schedule
            }, null, Modifier.padding(top = 2.dp).size(20.dp),
                tint = if (playback?.phase == AnimePlayerPhase.ERROR) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurfaceVariant)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stateLabel, style = MaterialTheme.typography.titleSmall)
                val motionLabel = playback?.takeIf { desktop && hasSession &&
                    (it.realtimeMotion != null || protection?.motion == true) }?.let { current ->
                    val motion = current.realtimeMotion
                    when {
                        !windowsPlatform || motion?.phase != AnimeVideoEnhancementPhase.ACTIVE ->
                            current.desktopMotionStatus()
                        protection?.motion == true -> "补帧暂缓"
                        !playing -> "暂停测量"
                        // A seek can reset the filter receipt before the renderer publishes new video FPS.
                        motion.graphFps?.let { it.isFinite() && it > 0.0 } != true -> "暂无补帧滤镜回执"
                        // The last filter receipt can outlive a pause; renderer output is a separate reading.
                        currentFps != null -> {
                            val source = current.sourceFps?.times(current.speed)?.takeIf { it.isFinite() && it > 0.0 }
                            val target = motion.targetFps?.times(current.speed)?.takeIf { it.isFinite() && it > 0.0 }
                            val comparison = when {
                                source == null -> ""
                                currentFps <= source * 1.07 -> "，未明显高于片源节奏"
                                target == null -> "，高于片源节奏"
                                currentFps < target * .94 -> "，高于片源节奏但未达目标"
                                else -> "，接近或超过目标"
                            }
                            "滤镜已有回执 · 近期视频输出 ${animeFps(currentFps)}$comparison"
                        }
                        else -> "滤镜已有回执 · 视频输出未报告"
                    }
                }
                EnhancementQuiet(listOfNotNull(processingLabel, motionLabel).joinToString(" · "))
            }
        }
        MotionTabs(scope, listOf("播放", "处理", "设备"), onSelect = {
            localScope = it
            onAnimeScopeChange?.invoke(it)
        },
            modifier = Modifier.fillMaxWidth(), controlHeight = 44.dp, treatment = MotionTabTreatment.Soft)
        when (scope) {
            0 -> {
                if (desktop) AnimeMetricGrid(listOf(
                    "实时输出帧率" to animeFps(currentFps),
                    "输出分辨率" to (native?.renderedVideoSize?.let { dimensions(it.width, it.height) } ?: "—"),
                )) else {
                    AnimeMetricGrid(listOf(
                        (if (playback?.preEnhanced == true) "增强文件帧率" else "源视频帧率") to
                            animeFps(playback?.sourceFps.takeIf { hasSession }),
                        "所选帧率目标" to animeFps(metrics?.targetFps),
                        when {
                            presentedFps != null -> "屏幕呈现" to animeFps(presentedFps)
                            currentFps != null -> "视频输出" to animeFps(currentFps)
                            estimatedFps != null -> "滤镜帧率估计" to animeFps(estimatedFps)
                            else -> "视频输出" to "—"
                        },
                        "前方缓冲" to animeSeconds(playback?.bufferedAheadMs?.takeIf { hasSession && it >= 0 }?.div(1000.0)),
                    ))
                }
                AnimeMetricRow("$recentWindow · 丢帧", frameMetrics?.recentDroppedFrames?.let { "$it 帧" } ?: "—")
                frameMetrics?.recentDropPercent?.let {
                    AnimeMetricRow("$recentWindow · 丢帧占比", formatDecimal(it, 1) + "%")
                }
                if (frameMetrics?.recentDecoderDroppedFrames != null || frameMetrics?.recentOutputDroppedFrames != null)
                    AnimeMetricRow("$recentWindow · 解码 / 输出丢帧", animeCount(frameMetrics?.recentDecoderDroppedFrames) +
                        " / " + animeCount(frameMetrics?.recentOutputDroppedFrames))
                EnhancementQuiet(when {
                    !hasSession -> "尚无本集数据。— 表示未采集，不代表数值为零。"
                    !playing -> "播放未在进行，当前帧率与近期丢帧暂停采样。"
                    presentedFps != null -> "屏幕呈现取自播放器实际呈现的帧。"
                    windowsPlatform && currentFps != null -> "按渲染器发布的视频帧计数，不代表屏幕呈现。"
                    windowsPlatform -> "暂无视频输出帧率读数，屏幕呈现未测。"
                    desktop && currentFps != null -> "按渲染器实际输出的画面计数。"
                    desktop -> "正在采集实时输出。"
                    currentFps != null -> "按播放器的视频输出回调计数。"
                    estimatedFps != null -> "内核按帧时间戳估算滤镜帧率。当前屏幕呈现帧率未采集。"
                    else -> "正在等待当前采样；未提供的读数保留为空，不以目标帧率代替。"
                })
                EnhancementDivider()
                if (!desktop) {
                    playback?.displayRefreshHz?.takeIf { hasSession }?.let {
                        AnimeMetricRow("播放屏幕刷新率", formatDecimal(it, 1) + " Hz")
                    }
                    AnimeMetricRow(if (playback?.preEnhanced == true) "增强文件尺寸" else "视频输入尺寸", inputSize ?: "—")
                }
                if (playback?.preEnhanced != true && (!desktop || submittedSize != null))
                    AnimeMetricRow("已提交帧尺寸", submittedSize ?: "—")
                AnimeMetricRow("接收速度", playback?.downloadBytesPerSecond?.takeIf { hasSession && it >= 0 }
                    ?.let { enhancementBytes(it) + "/s" } ?: "—")
                EnhancementDetailToggle(playbackDetails, { playbackDetails = !playbackDetails }, "累计与原生统计")
                if (playbackDetails) {
                    if (desktop) {
                        AnimeMetricRow("原始帧率", animeFps(playback?.sourceFps))
                        AnimeMetricRow("设置目标", animeFps(metrics?.targetFps))
                        AnimeMetricRow("视频输入尺寸", inputSize ?: "—")
                        AnimeMetricRow("渲染前尺寸", native?.filterOutputSize?.let { dimensions(it.width, it.height) } ?: "—")
                        AnimeMetricRow("前方缓冲", animeSeconds(playback?.bufferedAheadMs?.takeIf { it >= 0 }?.div(1000.0)))
                        playback?.displayRefreshHz?.let { AnimeMetricRow("屏幕刷新率", formatDecimal(it, 1) + " Hz") }
                        native?.avSyncSeconds?.takeIf { playing }?.let {
                            AnimeMetricRow("音画偏差", formatDecimal(it * 1000.0, 1) + " ms")
                        }
                    }
                    AnimeMetricRow("实际采用目标", animeFps(playback?.realtimeMotion?.targetFps))
                    AnimeMetricRow("屏幕呈现帧率", presentedFps?.let { animeFps(it) } ?: "未测得")
                    AnimeMetricRow("已呈现帧 · 累计", animeCount(playback?.presentedFrames.takeIf { hasSession }))
                    if (playback?.nativeVideoStatistics == null) {
                        AnimeMetricRow("解码/输出缓冲丢弃 · 累计", animeCount(playback?.droppedFrames.takeIf { hasSession }))
                    }
                    AnimeMetricRow("重复帧 · 累计", animeCount(metrics?.repeatedFrames))
                    if (native != null) {
                        AnimeMetricRow("解码器 / 视频输出", (native.hardwareDecoder ?: "—") + " / " + (native.videoOutput ?: "—"))
                        AnimeMetricRow("累计丢帧 · 解码 / 视频输出", animeCount(native.decoderDroppedFrames) + " / " +
                            animeCount(native.outputDroppedFrames))
                        AnimeMetricRow(if (windowsPlatform) "最近滤镜估计" else "滤镜估计", animeFps(estimatedFps))
                        AnimeMetricRow("输出延迟帧 · 估计", animeCount(native.estimatedDelayedFrames))
                        EnhancementQuiet("来源：mpv 原生属性。输出延迟帧是内核估计。")
                    }
                    EnhancementQuiet("累计计数可能在定位或重建后重置。")
                }
                if (playback?.phase == AnimePlayerPhase.ERROR) playback.error?.takeIf { it.isNotBlank() }
                    ?.let { EnhancementQuiet(it, error = true) }
            }
            1 -> {
                val model = if (playback?.preEnhanced == true) "离线增强版本" else effect?.modelName ?: when (effect?.mode) {
                    AnimeVideoEnhancementMode.OFF -> "原画"
                    AnimeVideoEnhancementMode.FAST -> "Anime4K S/S"
                    AnimeVideoEnhancementMode.QUALITY -> "Anime4K M/M"
                    AnimeVideoEnhancementMode.MODEL -> effect.modelName ?: "等待模型回执"
                    null -> "—"
                }
                AnimeMetricRow(if (playback?.preEnhanced == true) "当前版本" else "已配置模型", model)
                val duration = observation?.sampleDurationMillis
                val frames = observation?.sampleFrames
                val submitFps = if (recentlySubmitting && duration != null && duration > 0 && frames != null)
                    frames * 1000.0 / duration else null
                AnimeMetricGrid(listOf(
                    "提交频率" to (submitFps?.let { formatDecimal(it, 1) + " 帧/s" } ?: "—"),
                    "前方增强" to animeSeconds(metrics?.preparedSeconds),
                ))
                effect?.filteredFps?.let { AnimeMetricRow("滤镜输出估计", formatDecimal(it, 1) + " FPS") }
                playback?.realtimeMotion?.let { motion ->
                    val detailLabel = if (windowsPlatform) "最近补帧状态" else "实时补帧"
                    AnimeMetricRow("$detailLabel · ${motion.modelName}", motion.detail)
                    dimensions(motion.inputWidth, motion.inputHeight)?.let {
                        AnimeMetricRow("补帧输入", it)
                        if (platformKind == PlatformKind.ANDROID) EnhancementQuiet(ANDROID_COMBINED_MOTION_HELP)
                    }
                    motion.targetFps?.let { AnimeMetricRow("本次处理目标", animeFps(it)) }
                    val graphRate = if (windowsPlatform) animeFps(motion.graphFps?.takeIf {
                        playing && protection?.motion != true && motion.phase == AnimeVideoEnhancementPhase.ACTIVE &&
                            it.isFinite() && it > 0.0
                    }) else motion.graphFps?.takeIf { playing }?.let { formatDecimal(it, 1) + " FPS" } ?: "—"
                    AnimeMetricGrid(listOf(
                        "已生成插值帧 · 累计" to (if (windowsPlatform) "未报告" else animeCount(motion.synthesizedFrames)),
                        (if (windowsPlatform) "上次滤镜时间轴估计" else "处理时间轴帧率") to graphRate,
                        "插值生成速度" to (motion.generationFps?.takeIf { playing }?.let { formatDecimal(it, 1) + " 帧/s" } ?: "—"),
                        "单次插值推理" to animeMillis(motion.inferenceNanos?.div(1_000_000.0)),
                    ))
                    AnimeMetricRow("已送至视频输出的插值帧 · 累计",
                        if (windowsPlatform) "未报告" else animeCount(motion.outputInterpolatedFrames))
                    EnhancementQuiet(if (windowsPlatform)
                        "Windows 未报告这两项累计。滤镜估计可能来自暂停前，不是实测视频输出或屏幕呈现帧率。"
                    else "视频输出计数来自生成帧的输出释放回调，不是屏幕呈现回执。处理时间轴按帧时间戳计算；实测输出帧率见播放页，不能由累计生成数或目标值代替。")
                }
                if (prepared != null) {
                    AnimeMetricRow("预处理模型", prepared.modelName)
                    AnimeMetricRow("预处理耗时 / 缓存", animeMillis(prepared.processingMillis.toDouble()) +
                        " / " + enhancementBytes(prepared.bytes))
                    if (prepared.usageIsSampled) {
                        AnimeMetricRow("已缓存 · 帧", prepared.frames.toString())
                        AnimeMetricRow("已确认复用 · 样本", prepared.framesUsed.toString())
                        EnhancementQuiet("只累计实际视频输出中核对到的增强帧样本，不代表全部输出帧数或屏幕呈现帧率。")
                    } else AnimeMetricRow("已缓存 / 实际复用 · 帧", "${prepared.frames} / ${prepared.framesUsed}")
                }
                playback?.preparedVideoRetainedBytes?.takeIf { hasSession && it > 0L }?.let {
                    AnimeMetricRow("增强暂存待复用", enhancementBytes(it))
                }
                EnhancementQuiet("提交频率不等于 GPU 完成或屏幕呈现帧率；提交尺寸对应处理缓冲区，不代表屏幕呈现分辨率。")
                EnhancementDivider()
                AnimeMetricRow("提交 / GPU 完成 / 呈现 · 累计",
                    animeCount(observation?.submittedFrames ?: metrics?.submittedFrames) + " / " +
                        animeCount(metrics?.completedFrames) + " / " + animeCount(playback?.presentedFrames.takeIf { hasSession }))
                AnimeMetricRow("GPU 处理 P50 / P95", animeMillis(metrics?.gpuP50Millis) + " / " + animeMillis(metrics?.gpuP95Millis))
                if (desktop && hasSession && effect?.mode != AnimeVideoEnhancementMode.OFF &&
                    metrics?.gpuP50Millis == null && metrics?.gpuP95Millis == null)
                    EnhancementQuiet("当前渲染器没有报告可用于分位数统计的增强 GPU 耗时。")
                AnimeMetricRow("CPU 提交 P50 / P95", animeMillis(metrics?.submitCpuP50Millis) + " / " + animeMillis(metrics?.submitCpuP95Millis))
                AnimeMetricRow("最近提交线程 CPU", animeMillis(observation?.submitThreadCpuNanos?.div(1_000_000.0)))
                AnimeMetricRow("最近 GPU 执行", animeMillis(observation?.gpuExecutionNanos?.div(1_000_000.0)))
                val submittedAt = observation?.gpuSubmittedAtNanos
                val completedAt = observation?.gpuCompletionObservedAtNanos
                AnimeMetricRow("提交到完成观测", animeMillis(if (submittedAt != null && completedAt != null && completedAt >= submittedAt)
                    (completedAt - submittedAt) / 1_000_000.0 else null))
                AnimeMetricRow("最终呈现回执", if (observation?.presentedAtNanos != null) "已收到" else "—")
                AnimeMetricRow("中间纹理估算", observation?.intermediateTextureBytes?.let(::enhancementBytes) ?: "—")
                EnhancementQuiet("耗时为本次会话已收到的样本。完成观测包含调度延迟；纹理大小是估算，不是实测显存。")
                EnhancementDivider()
                AnimeMetricRow("补帧生成 / 失败或跳过", animeCount(metrics?.generatedFrames) + " / " + animeCount(metrics?.skippedFrames))
                AnimeMetricRow("补帧生成速度", metrics?.generationFps?.let { formatDecimal(it, 1) + " 帧/s" } ?: "—")
                AnimeMetricRow("增强缓存命中", metrics?.let { metric -> metric.cacheHitRatio?.let {
                    formatDecimal(it * 100, 1) + "% · ${metric.cacheHits}/${metric.cacheLookups}"
                } } ?: "—")
                listOfNotNull(metrics?.reason, effect?.detail).filter { it.isNotBlank() }.distinct().forEach { EnhancementQuiet(it) }
                metrics?.adjustments?.takeLast(5)?.takeIf { it.isNotEmpty() }?.let { adjustments ->
                    EnhancementDivider()
                    Text("自动调整记录", style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.semantics { heading() })
                    adjustments.forEach { EnhancementQuiet(it) }
                }
            }
            else -> {
                AnimeMetricGrid(listOf(
                    "进程 CPU" to animePercent(resources.processCpuLoad),
                    "系统 CPU" to animePercent(resources.cpuLoad),
                    "进程驻留内存" to (resources.processResidentBytes?.let(::enhancementBytes) ?: "—"),
                    "系统可用内存" to (resources.availableMemoryBytes?.let(::enhancementBytes) ?: "—"),
                ))
                EnhancementDivider()
                AnimeMetricRow("进程堆 / 上限", (resources.processHeapBytes?.let(::enhancementBytes) ?: "—") +
                    " / " + (resources.processHeapLimitBytes?.let(::enhancementBytes) ?: "—"))
                AnimeMetricRow("热压力", resources.thermalPressure?.takeIf { it in 0..3 }?.let(::thermalLabel) ?: "—")
                if (platformKind == PlatformKind.DESKTOP) AnimeMetricRow("Kayo GPU", playbackGpuLabel())
                else AnimeMetricRow("GPU 负载 / 显存", "未采集")
                resources.sampledAtMillis?.let { time ->
                    EnhancementQuiet("设备采样于 ${formatDecimal((monotonicTimeMillis() - time).coerceAtLeast(0) / 1000.0, 1)} 秒前。")
                } ?: EnhancementQuiet("设备尚未提供采样；— 不代表资源占用为零。")
            }
        }
        EnhancementDivider()
        MotionTextButton(onOpenTasks, modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
            contentPadding = PaddingValues(horizontal = 0.dp, vertical = 8.dp)) {
            Icon(Icons.Outlined.Layers, null, Modifier.size(18.dp))
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("增强任务", style = MaterialTheme.typography.bodyMedium)
                Text(if (queued > 0) "全部番剧 · $queued 项未完成" else "查看全部番剧记录", style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.width(6.dp))
            Icon(Icons.Outlined.ChevronRight, null, Modifier.size(18.dp))
        }
    }
}

/** A shared numeric axis without a separate card for every reading. */
@Composable
private fun AnimeMetricGrid(values: List<Pair<String, String>>) {
    val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = if (maxWidth >= 280.dp * fontScale) 2 else 1
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            values.chunked(columns).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    row.forEach { (name, value) ->
                        Column(Modifier.weight(1f).semantics(mergeDescendants = true) {},
                            verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(name, style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(value, style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"))
                        }
                    }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun AnimeMetricRow(name: String, value: String) {
    val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    BoxWithConstraints(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) {
        if (maxWidth < 320.dp * fontScale) {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(name, style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(value, style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"))
            }
        } else Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, Modifier.weight(1.15f), style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                textAlign = TextAlign.End)
        }
    }
}

private fun animeFps(value: Double?): String = value?.takeIf { it.isFinite() && it >= 0 }?.let { formatDecimal(it, 1) + " FPS" } ?: "—"
private fun animeSeconds(value: Double?): String = value?.takeIf { it.isFinite() && it >= 0 }?.let { formatDecimal(it, 1) + " 秒" } ?: "—"
private fun animeMillis(value: Double?): String = value?.takeIf { it.isFinite() && it >= 0 }?.let { formatDecimal(it, 2) + " ms" } ?: "—"
private fun animeCount(value: Long?): String = value?.takeIf { it >= 0 }?.toString() ?: "—"
private fun animePercent(value: Double?): String = value?.takeIf { it.isFinite() && it >= 0 }?.let { formatDecimal(it * 100, 1) + "%" } ?: "—"
