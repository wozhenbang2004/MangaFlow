package dev.mangaflow.enhancement

import dev.mangaflow.anime.player.Anime4KOptionalModels
import dev.mangaflow.enhancement.engine.DesktopRealtimeRifeModels
import dev.mangaflow.enhancement.engine.EnhancementEngineIds
import dev.mangaflow.enhancement.engine.EngineContent
import dev.mangaflow.enhancement.engine.EngineDescriptor
import dev.mangaflow.enhancement.engine.EngineInventory
import dev.mangaflow.enhancement.engine.EngineModel
import dev.mangaflow.enhancement.engine.EngineReadiness
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import kotlin.math.abs

internal fun FrameQuality.supportsRealtimePlayback(): Boolean = when (platformKind) {
    PlatformKind.DESKTOP -> this == FrameQuality.LIGHT || this == FrameQuality.BALANCED
    PlatformKind.ANDROID -> this == FrameQuality.BALANCED
    else -> false
}

internal fun EngineInventory.realtimePlaybackFrameModel(quality: FrameQuality): EngineModel? {
    if (!quality.supportsRealtimePlayback()) return null
    return if (platformKind == PlatformKind.DESKTOP) {
        val modelId = if (quality == FrameQuality.LIGHT) DesktopRealtimeRifeModels.LITE_ID else DesktopRealtimeRifeModels.FULL_ID
        readyRealtimeFrameModel(EnhancementEngineIds.DESKTOP_REALTIME_RIFE, modelId)
    } else readyRealtimeFrameModel(EnhancementEngineIds.ANDROID_RIFE_VULKAN)
}

/** Installed picture capabilities, not desired settings or a claim of measured device performance. */
internal fun enhancementOutputScales(content: EnhancementContent, policy: EnhancementPolicy,
    inventory: EngineInventory): List<Int> {
    val contents = when {
        content == EnhancementContent.ANIME -> setOf(EngineContent.VIDEO)
        policy.style == ImageStyle.MONOCHROME -> setOf(EngineContent.BLACK_WHITE)
        policy.style == ImageStyle.COLOR -> setOf(EngineContent.COLOR)
        policy.style == ImageStyle.WEBTOON -> setOf(EngineContent.WEBTOON)
        else -> setOf(EngineContent.BLACK_WHITE, EngineContent.COLOR, EngineContent.WEBTOON)
    }
    val engines = inventory.engines.filter { it.availableForScaleSelection() && it.contents.any(contents::contains) }
    fun profileScales(id: String): Set<Int> = engines.firstOrNull { it.id == id }
        ?.supportedScales.orEmpty().intersect(setOf(1, 2))
    fun modelScales(id: String): Set<Int> {
        val model = inventory.models.firstOrNull { it.id == id } ?: return emptySet()
        val engine = engines.firstOrNull { it.id == model.engineId } ?: return emptySet()
        if (model.contents.none { it in contents && it in engine.contents }) return emptySet()
        // Anime4K's installed profile stores its 2× identity; restore-only is also a real 1× path.
        return if (content == EnhancementContent.ANIME && Anime4KOptionalModels.supports(model.engineId))
            engine.supportedScales.intersect(setOf(1, 2))
        else setOf(model.nativeScale).intersect(engine.supportedScales).filter { it > 0 }.toSet()
    }
    fun chosenModelScales(id: String): List<Int> =
        if (content == EnhancementContent.ANIME && id in setOf(
                EnhancementEngineIds.ANIME4K_SMALL, EnhancementEngineIds.ANIME4K_MEDIUM))
            profileScales(id).sorted()
        else modelScales(id).sorted()
    policy.modelId?.let { return chosenModelScales(it) }
    if (content == EnhancementContent.ANIME && policy.tier != QualityTier.ORIGINAL) {
        policy.animePresetModels[policy.tier]?.let { id ->
            val scales = chosenModelScales(id)
            if (scales.isNotEmpty()) return scales
        }
    }

    // Original stores a future enhancement choice without enabling or rewriting the saved tier.
    val tier = policy.tier.takeUnless { it == QualityTier.ORIGINAL } ?: QualityTier.AUTO
    val scales = mutableSetOf<Int>()
    if (content != EnhancementContent.ANIME) {
        if (tier in setOf(QualityTier.LIGHT, QualityTier.AUTO, QualityTier.BALANCED) &&
            engines.any { it.id == EnhancementEngineIds.LOCAL_DETAIL && 1 in it.supportedScales }) scales += 1
        inventory.models.forEach { model ->
            scales += modelScales(model.id).filter {
                it > 1 || tier in setOf(QualityTier.FINE, QualityTier.ULTRA)
            }
        }
        return scales.sorted()
    }

    val selectedRealtimeScales = mutableSetOf<Int>()
    when (tier) {
        QualityTier.LIGHT -> scales += profileScales(EnhancementEngineIds.ANIME4K_SMALL)
        QualityTier.BALANCED -> scales += profileScales(EnhancementEngineIds.ANIME4K_MEDIUM)
        QualityTier.AUTO -> {
            scales += profileScales(EnhancementEngineIds.ANIME4K_SMALL)
            scales += profileScales(EnhancementEngineIds.ANIME4K_MEDIUM)
        }
        QualityTier.FINE, QualityTier.ULTRA -> when (platformKind) {
            PlatformKind.DESKTOP -> {
                // Keep AnimeController.preferredRealtimeModel's exact tier priority, including
                // its choice before matching scale; a different installed profile is not fallback.
                val preferred = if (tier == QualityTier.FINE) "animejanai-live:performance" else "animejanai-live:balanced"
                val id = if (inventory.models.any { it.id == preferred }) preferred
                    else if (tier == QualityTier.FINE) "artcnn:C4F16" else "artcnn:C4F32"
                inventory.models.firstOrNull { it.id == id && it.nativeScale in 1..2 && it.engineId in setOf(
                    EnhancementEngineIds.DESKTOP_ARTCNN, EnhancementEngineIds.DESKTOP_REALTIME,
                ) }?.let { model ->
                    selectedRealtimeScales += model.nativeScale
                    scales += modelScales(model.id).intersect(setOf(1, 2))
                }
            }
            PlatformKind.ANDROID -> {
                val realtime = inventory.engines.firstOrNull { it.id == EnhancementEngineIds.ANDROID_VIDEO_REALTIME }
                // The current Android player admits model enhancement only on Android 10+.
                if (realtime != null && realtime.readiness != EngineReadiness.UNSUPPORTED) {
                    val models = inventory.models.filter { EngineContent.VIDEO in it.contents && it.engineId in setOf(
                        EnhancementEngineIds.ANDROID_CUGAN_VIDEO, EnhancementEngineIds.ANDROID_VIDEO_ONNX,
                    ) }
                    models.groupBy { it.nativeScale }.values.forEach { candidates ->
                        val model = candidates.firstOrNull { it.engineId == EnhancementEngineIds.ANDROID_CUGAN_VIDEO }
                            ?: candidates.first()
                        selectedRealtimeScales += model.nativeScale
                        if (model.engineId != EnhancementEngineIds.ANDROID_VIDEO_ONNX || realtime.availableForScaleSelection())
                            scales += modelScales(model.id).intersect(realtime.supportedScales)
                    }
                }
            }
            else -> Unit
        }
        QualityTier.ORIGINAL -> Unit
    }
    // These are the existing automatic preparation routes. Interpolation-only descriptors and
    // frame weights never contribute a picture scale, even when their runtime reports ready.
    val offlineAutomatic = tier in setOf(QualityTier.AUTO, QualityTier.BALANCED)
    val realtimeFramesSelected = policy.realtimeInterpolationEnabled &&
        policy.frameMode != FrameMode.ORIGINAL &&
        (policy.frameMode != FrameMode.CUSTOM || policy.customFps in 1..(if (platformKind == PlatformKind.ANDROID) 120 else 240)) &&
        inventory.realtimePlaybackFrameModel(policy.frameQuality) != null
    val onlineAutomatic = tier in setOf(QualityTier.AUTO, QualityTier.BALANCED, QualityTier.FINE, QualityTier.ULTRA) &&
        policy.realtimeEnhancementEnabled && PreparationMode.SMART in policy.preparation && !realtimeFramesSelected
    val onlineEngines = when (platformKind) {
        PlatformKind.ANDROID -> setOf(EnhancementEngineIds.ANDROID_CUGAN_VIDEO, EnhancementEngineIds.ANDROID_VIDEO_ONNX)
        PlatformKind.DESKTOP -> setOf(EnhancementEngineIds.VIDEOJANAI)
        else -> emptySet()
    }
    if (offlineAutomatic) inventory.models.filter { model ->
        EngineContent.VIDEO in model.contents && engines.any { it.id == model.engineId && it.videoOutput != null }
    }.groupBy { it.nativeScale }.values.forEach { candidates ->
        scales += modelScales(candidates.first().id)
    }
    if (onlineAutomatic) inventory.models.filter {
        EngineContent.VIDEO in it.contents && it.engineId in onlineEngines
    }.groupBy { it.nativeScale }.values.forEach { candidates ->
        val model = candidates.firstOrNull { it.engineId == EnhancementEngineIds.ANDROID_CUGAN_VIDEO }
            ?: candidates.first()
        // The player does not prepare an online window while this scale selects MODEL mode.
        if (!policy.realtimeEnhancementEnabled || model.nativeScale !in selectedRealtimeScales)
            scales += modelScales(model.id)
    }
    return scales.sorted()
}

/** A preset override is an executable model only when its current output scale is supported. */
internal fun EnhancementPolicy.forAnimePlayback(inventory: EngineInventory): EnhancementPolicy {
    if (modelId != null || tier == QualityTier.ORIGINAL) return this
    val id = animePresetModels[tier] ?: return this
    val candidate = copy(modelId = id)
    return if (scale in enhancementOutputScales(EnhancementContent.ANIME, candidate, inventory)) candidate else this
}

/** A preview for an explicit model-selection action; callers alone decide whether to save it. */
internal fun enhancementModelSelectionPolicy(content: EnhancementContent, policy: EnhancementPolicy,
    inventory: EngineInventory, modelId: String?): EnhancementPolicy? {
    val enableManga = content != EnhancementContent.ANIME && modelId != null
    val choice = policy.copy(modelId = modelId,
        tier = if (enableManga && policy.tier == QualityTier.ORIGINAL) QualityTier.BALANCED else policy.tier,
        preparation = if (enableManga && PreparationMode.IMMEDIATE !in policy.preparation &&
            PreparationMode.SMART !in policy.preparation) policy.preparation + PreparationMode.SMART else policy.preparation,
        realtimeEnhancementEnabled =
        if (content == EnhancementContent.ANIME && policy.tier != QualityTier.ORIGINAL) true
        else policy.realtimeEnhancementEnabled)
    val scales = enhancementOutputScales(content, choice, inventory)
    val scale = policy.scale.takeIf { it in scales }
        ?: scales.minByOrNull { abs(it.toLong() - policy.scale.toLong()) } ?: return null
    return choice.copy(scale = scale)
}

private fun EngineDescriptor.availableForScaleSelection(): Boolean =
    readiness in setOf(EngineReadiness.BUILT_IN, EngineReadiness.READY_FOR_TRIAL)

internal data class EnhancementPresetDescription(val algorithm: String, val detail: String, val unavailable: Boolean = false)

/** Describes selection, never an assertion that the model has produced or displayed an image. */
internal fun enhancementPresetDescription(content: EnhancementContent, policy: EnhancementPolicy,
    inventory: EngineInventory): EnhancementPresetDescription {
    if (policy.tier == QualityTier.ORIGINAL) return EnhancementPresetDescription(
        if (content == EnhancementContent.ANIME) "原画" else "原图", "画质增强已关闭，输出倍率与其他设置保留。")
    if (content != EnhancementContent.ANIME) {
        val types = when (policy.style) {
            ImageStyle.MONOCHROME -> listOf(EngineContent.BLACK_WHITE)
            ImageStyle.COLOR -> listOf(EngineContent.COLOR)
            ImageStyle.WEBTOON -> listOf(EngineContent.WEBTOON)
            ImageStyle.AUTO -> listOf(EngineContent.BLACK_WHITE, EngineContent.COLOR, EngineContent.WEBTOON)
        }
        val choices = types.map { type -> type to runCatching { selectReaderEnhancementModel(inventory, policy, type) } }
        fun title(choice: Result<ReaderEnhancementModel>): String = choice.getOrNull()?.let {
            val title = it.model?.title ?: return@let "本地 1× 线条增强"
            if (policy.modelId == null && mangaTrainingHeight(title) != null &&
                it.model.id !in policy.activeMangaModels.values) "MangaJaNai · 按原图高度" else title
        } ?: "暂无兼容模型"
        val titles = choices.map { title(it.second) }.distinct()
        val algorithm = if (titles.size == 1) titles.single() else choices.joinToString("；") { (type, choice) ->
            val typeLabel = when (type) {
                EngineContent.BLACK_WHITE -> "黑白"
                EngineContent.COLOR -> "彩色"
                EngineContent.WEBTOON -> "条漫"
                EngineContent.VIDEO -> "视频"
            }
            "$typeLabel：${title(choice)}"
        }
        val missing = choices.filter { it.second.isFailure }
        val reason = when {
            missing.isEmpty() -> ""
            missing.size == choices.size -> missing.mapNotNull { it.second.exceptionOrNull()?.message }.distinct().joinToString("，")
            else -> missing.joinToString("、") { it.first.mangaStyle().label } + "暂时保留原图。"
        }
        val behavior = when {
            policy.modelId != null -> "使用已选模型的原生倍率处理其支持的页面类型。"
            policy.activeMangaModels.isNotEmpty() -> if (choices.any { (kind, choice) ->
                val id = policy.activeMangaModels[kind.mangaStyle()]
                id != null && choice.getOrNull()?.model?.id != id
            }) "部分首选暂不可用，对应类型将尝试自动匹配。" else "首选模型沿用各自的倍率，其他类型使用默认倍率。"
            policy.scale == 1 && policy.tier in setOf(QualityTier.LIGHT, QualityTier.AUTO, QualityTier.BALANCED) ->
                "1× 加深柔化的线条边缘，平坦区域轻降噪。保留原尺寸。"
            policy.tier == QualityTier.FINE -> "黑白页按原图高度匹配。彩页优先柔和修复或清理网点噪声。"
            policy.tier == QualityTier.ULTRA -> "优先匹配网点和纹理。可用模型相同时，不同档位的结果相同。"
            else -> "整本沿用此档，单页、双页和连续滚动共用增强结果。"
        }
        return EnhancementPresetDescription(algorithm, listOf(behavior, reason).filter { it.isNotBlank() }.joinToString("\n"),
            missing.size == choices.size)
    }
    fun profile(id: String, fallback: String, detail: String): EnhancementPresetDescription {
        val engine = inventory.engines.firstOrNull { it.id == id }
        val available = engine != null && engine.availableForScaleSelection() && policy.scale in engine.supportedScales
        return EnhancementPresetDescription(engine?.title ?: fallback,
            detail + if (available) "" else " 当前 ${policy.scale}× 不能用于此实时预设，请调整输出倍率或自选模型。",
            unavailable = !available)
    }
    return when (policy.tier) {
        QualityTier.LIGHT -> profile(EnhancementEngineIds.ANIME4K_SMALL, "Anime4K S/S",
            "固定使用 S/S；1× 只修复，2× 修复并放大。")
        QualityTier.BALANCED -> profile(EnhancementEngineIds.ANIME4K_MEDIUM, "Anime4K M/M",
            "固定使用 M/M；1× 只修复，2× 修复并放大。")
        QualityTier.AUTO -> profile(EnhancementEngineIds.ANIME4K_MEDIUM,
            "Anime4K M/M", if (policy.locked)
                "已固定 M/M；内存或温度保护仍可暂用原画。"
            else "先使用 M/M；取得片源帧率和处理耗时后，接近帧预算时改用 S/S。本次播放降档后保持 S/S。")
            .let { if (policy.locked) it else it.copy(algorithm = "Anime4K M/M 或 S/S") }
        QualityTier.FINE, QualityTier.ULTRA -> {
            val candidates = inventory.models.filter { it.nativeScale == policy.scale && EngineContent.VIDEO in it.contents }
            val model = when (platformKind) {
                PlatformKind.DESKTOP -> {
                    val preferred = if (policy.tier == QualityTier.FINE) "animejanai-live:performance" else "animejanai-live:balanced"
                    val id = if (inventory.models.any { it.id == preferred }) preferred
                        else if (policy.tier == QualityTier.FINE) "artcnn:C4F16" else "artcnn:C4F32"
                    candidates.firstOrNull { it.id == id && it.nativeScale in 1..2 && it.engineId in setOf(
                        EnhancementEngineIds.DESKTOP_REALTIME, EnhancementEngineIds.DESKTOP_ARTCNN) }
                }
                PlatformKind.ANDROID -> candidates.firstOrNull { it.engineId == EnhancementEngineIds.ANDROID_CUGAN_VIDEO }
                    ?: candidates.firstOrNull { it.engineId == EnhancementEngineIds.ANDROID_VIDEO_ONNX }
                else -> null
            }
            val detail = if (platformKind == PlatformKind.ANDROID)
                "精细与极致当前共用兼容视频模型选择，没有独立的两级预设；档名不会改变模型强度。可自选 Anime4K 的具体型号。"
                else "按此预设的固定模型选择；实际能否实时运行，以当前播放状态为准。"
            EnhancementPresetDescription(model?.title ?: "尚无兼容的实时模型", detail,
                unavailable = model == null)
        }
        QualityTier.ORIGINAL -> EnhancementPresetDescription("原画", "画质增强已关闭。")
    }
}
