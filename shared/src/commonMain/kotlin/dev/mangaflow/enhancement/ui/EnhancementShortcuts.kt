package dev.mangaflow.enhancement.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import dev.mangaflow.enhancement.*
import dev.mangaflow.enhancement.engine.*
import dev.mangaflow.ui.motion.MotionButton

/** Never wait for a download and then apply a choice to a possibly different title. */
@Composable
internal fun MangaStart(center: EnhancementCenter, policy: EnhancementPolicy, inventory: EngineInventory,
    progress: Map<String, EngineProgress>, enabled: Boolean, onChange: (EnhancementPolicy) -> Unit) {
    val starting = policy.tier == QualityTier.ORIGINAL
    val local = policy.tier in setOf(QualityTier.LIGHT, QualityTier.AUTO, QualityTier.BALANCED) &&
        policy.scale == 1 && policy.activeMangaModels.isEmpty()
    if (policy.modelId != null || (!starting && !local)) return
    val smart = policy.copy(tier = if (starting) QualityTier.AUTO else policy.tier, scale = 2,
        preparation = policy.preparation + PreparationMode.IMMEDIATE)
    // A saved per-style choice can have a different native scale. Match the same
    // content and model resolver as the engine before advertising a 2× shortcut.
    val scales = remember(inventory, smart) {
        val styles = if (smart.style == ImageStyle.AUTO) mangaStyles else listOf(smart.style)
        styles.map { style ->
            runCatching { selectReaderEnhancementModel(inventory, smart, style.pageContent(EngineContent.BLACK_WHITE)).scale }
                .getOrNull()
        }
    }
    if (scales.none { it == null }) {
        val double = scales.all { it == 2 }
        MotionButton({ onChange(smart) }, modifier = Modifier.fillMaxWidth(), enabled = enabled) {
            Text(when {
                !double -> "恢复已选模型"
                starting -> "开启 2× 超分"
                else -> "切换到 2× 超分"
            })
        }
        EnhancementQuiet(when {
            !double -> "按已选模型的原生倍率处理，整本沿用。"
            local -> "当前 1× 只增强线条。2× 会放大图像，处理时间和缓存用量会增加。"
            smart.style != ImageStyle.AUTO -> "按${smart.style.label}处理整本漫画。"
            else -> "整本自动适配黑白正文和彩页，切换阅读方式不用重设。"
        })
        return
    }
    if (inventory.engines.none { it.id == EnhancementEngineIds.MANGAJANAI || it.id == EnhancementEngineIds.ANDROID_ONNX }) return
    var setup by rememberSaveable { mutableStateOf(false) }
    EnhancementDetailToggle(setup, { setup = !setup }, if (local) "从 1× 线条增强升级到 2× 超分" else "准备 2× 超分")
    if (!setup) return
    val desktop = inventory.engines.firstOrNull { it.id == EnhancementEngineIds.MANGAJANAI }
    if (desktop != null) {
        EnhancementEngineInstall(desktop, progress[desktop.id], "准备漫画增强组件") { center.installEngine(desktop.id) }
        EnhancementQuiet(if (desktop.canInstall) "准备黑白漫画和彩页模型，实际下载量取决于本机组件。" else desktop.detail)
        return
    }
    val runtime = inventory.engines.firstOrNull { it.id == EnhancementEngineIds.ANDROID_ONNX } ?: return
    if (runtime.readiness == EngineReadiness.UNSUPPORTED) {
        EnhancementQuiet(runtime.detail)
        return
    }
    val offer = enhancementModelOffers.first { it.id == "animesharp-v2-mosr-soft-fp32" }
    val installed = inventory.models.any { it.engineId == runtime.id && it.sha256 == offer.sha256 }
    val modelJob = progress["model:${offer.id}"]
    val runtimeJob = progress[runtime.id]
    val running = listOfNotNull(modelJob, runtimeJob).firstOrNull { it.installing() }
    val failure = listOfNotNull(modelJob, runtimeJob).firstOrNull { it.failed }
    val needsRuntime = runtime.readiness == EngineReadiness.NOT_INSTALLED || runtime.readiness == EngineReadiness.FAILED
    if (installed && !needsRuntime && running == null) {
        EnhancementQuiet("当前模型未覆盖所选页面类型，请在档位中检查首选模型。")
        return
    }
    MotionButton({
        if (needsRuntime && runtime.canInstall) center.installEngine(runtime.id)
        if (!installed) center.downloadModel(offer)
    }, modifier = Modifier.fillMaxWidth(), enabled = enabled && running == null && (!needsRuntime || runtime.canInstall)) {
        Text(when {
            running != null -> running.shortProgress()
            failure != null -> "重新准备智能增强"
            installed -> "准备运行组件"
            needsRuntime -> "下载通用模型和运行组件"
            else -> "下载通用模型 · 17.4 MB"
        })
    }
    EnhancementQuiet(failure?.detail ?: if (needsRuntime && !runtime.canInstall && running == null) runtime.detail
        else "AnimeSharp 柔和 2× · 非商用 · 约 17.4 MB，运行组件另计。", error = failure != null)
}

private const val ulId = "anime4k-optional-ul"
private const val performanceId = "animejanai-live:performance"

@Composable
internal fun DesktopCombination(policy: EnhancementPolicy, inventory: EngineInventory,
    progress: Map<String, EngineProgress>, enabled: Boolean, install: (String) -> Unit,
    change: (EnhancementPolicy) -> Unit) {
    val rife = inventory.engines.firstOrNull { it.id == EnhancementEngineIds.DESKTOP_REALTIME_RIFE &&
        it.readiness != EngineReadiness.UNSUPPORTED } ?: return
    var expanded by rememberSaveable { mutableStateOf(false) }
    var preferUl by rememberSaveable { mutableStateOf(policy.modelId != performanceId) }
    EnhancementDetailToggle(expanded, { expanded = !expanded }, "画质 + 补帧")
    if (!expanded) return
    EnhancementChoices(listOf(true, false), preferUl, label = { if (it) "画质优先" else "流畅优先" },
        onSelect = { preferUl = it }, description = "组合方案", columns = 2)
    val modelId = if (preferUl) ulId else performanceId
    val engineId = if (preferUl) ulId else EnhancementEngineIds.DESKTOP_REALTIME
    val picture = inventory.engines.firstOrNull { it.id == engineId } ?: return
    val choice = policy.copy(tier = if (preferUl) QualityTier.ULTRA else QualityTier.FINE,
        modelId = modelId, scale = 2, frameMode = FrameMode.DOUBLE, frameQuality = FrameQuality.LIGHT,
        adaptiveVideoScale = false, detectScenes = true, realtimeEnhancementEnabled = true,
        realtimeInterpolationEnabled = true, preparation = policy.preparation + PreparationMode.IMMEDIATE)
    val title = if (preferUl) "Anime4K UL/UL" else "AnimeJaNai Performance"
    EnhancementQuiet("$title 2× + RIFE 4.22 Lite 2×")
    val missing = when {
        inventory.realtimePlaybackFrameModel(FrameQuality.LIGHT) == null -> rife
        2 !in enhancementOutputScales(EnhancementContent.ANIME, choice, inventory) -> picture
        else -> null
    }
    if (missing != null) {
        EnhancementEngineInstall(missing, progress[missing.id],
            if (missing == rife) "准备补帧和播放内核" else "准备 $title") { install(missing.id) }
        EnhancementQuiet(missing.detail)
    } else {
        AnimeEnhancementNavigation(Icons.Outlined.AutoAwesome, if (policy == choice) "已选择此组合" else "使用此组合",
            "首次安装内核后需重开应用。1080p 轻量补帧需 NVIDIA 硬解，实际帧率见播放状态。",
            enabled = enabled && policy != choice, onClick = { change(choice) })
    }
}
