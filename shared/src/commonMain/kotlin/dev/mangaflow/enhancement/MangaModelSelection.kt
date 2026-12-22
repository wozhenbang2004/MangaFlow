package dev.mangaflow.enhancement

import dev.mangaflow.enhancement.engine.*
import dev.mangaflow.json.JSONObject
import kotlin.math.abs

internal fun EnhancementPolicy.encodeMangaPresets(): JSONObject = JSONObject().apply {
    mangaPresetModels.forEach { (tier, models) ->
        put(tier.name, JSONObject().apply { models.forEach { (style, id) -> put(style.name, id) } })
    }
}

internal fun JSONObject.decodeMangaPresets(): Map<QualityTier, Map<ImageStyle, String>> {
    val presets = optJSONObject("mangaPresetModels") ?: return emptyMap()
    return buildMap {
        for (tier in QualityTier.entries) {
            if (tier == QualityTier.ORIGINAL) continue
            val saved = presets.optJSONObject(tier.name) ?: continue
            val models = mangaStyles.mapNotNull { style ->
                saved.optString(style.name).takeIf { it.length in 1..256 }?.let { style to it }
            }.toMap()
            if (models.isNotEmpty()) put(tier, models)
        }
    }
}

internal val mangaStyles = listOf(ImageStyle.MONOCHROME, ImageStyle.COLOR, ImageStyle.WEBTOON)

internal fun ImageStyle.pageContent(detected: EngineContent): EngineContent = when (this) {
    ImageStyle.AUTO -> detected
    ImageStyle.MONOCHROME -> EngineContent.BLACK_WHITE
    ImageStyle.COLOR -> EngineContent.COLOR
    ImageStyle.WEBTOON -> EngineContent.WEBTOON
}

internal fun EngineContent.mangaStyle(): ImageStyle = when (this) {
    EngineContent.BLACK_WHITE -> ImageStyle.MONOCHROME
    EngineContent.COLOR -> ImageStyle.COLOR
    EngineContent.WEBTOON -> ImageStyle.WEBTOON
    EngineContent.VIDEO -> error("视频不属于漫画模型")
}

internal val EnhancementPolicy.activeMangaModels: Map<ImageStyle, String>
    get() = if (modelId == null) mangaPresetModels[tier].orEmpty() else emptyMap()

/** An explicit offline pin must not silently fall back, unlike the existing live preferences. */
internal fun readyOfflineMangaPin(inventory: EngineInventory, id: String, image: EngineContent): EngineModel? {
    val model = inventory.models.firstOrNull { it.id == id && image in it.contents } ?: return null
    return model.takeIf { model ->
        inventory.engines.any { it.id == model.engineId && image in it.contents && model.nativeScale in it.supportedScales &&
            it.readiness in setOf(EngineReadiness.BUILT_IN, EngineReadiness.READY_FOR_TRIAL) }
    }
}

internal fun EnhancementPolicy.withMangaModel(tier: QualityTier, kind: ImageStyle, id: String?): EnhancementPolicy {
    val old = mangaPresetModels[tier].orEmpty()
    val next = if (id == null) old - kind else old + (kind to id)
    return copy(mangaPresetModels = if (next.isEmpty()) mangaPresetModels - tier else mangaPresetModels + (tier to next))
}

private val heightToken = Regex("(?:^|[^0-9a-z])(1200|1300|1400|1500|1600|1920|2048)p(?:[^0-9a-z]|$)", RegexOption.IGNORE_CASE)

internal fun mangaTrainingHeight(title: String): Int? =
    if (title.contains("MangaJaNai", true)) heightToken.find(title)?.groupValues?.get(1)?.toIntOrNull() else null

/** A spread, viewport crop and tile size are all presentation details. Only source pixels determine the match. */
internal fun chooseMangaModel(ready: List<EngineModel>, policy: EnhancementPolicy, kind: EngineContent,
    originalHeight: Int?): EngineModel? {
    fun preference(model: EngineModel): Int {
        val title = model.title
        val soft = title.contains("AnimeSharp", true)
        val light = policy.tier == QualityTier.LIGHT || policy.tier == QualityTier.BALANCED
        if (kind == EngineContent.BLACK_WHITE) return when {
            light && soft -> 0
            mangaTrainingHeight(title) != null -> 1
            title.contains("MangaJaNai", true) -> 2
            soft -> 3
            title.contains("Real-ESRGAN", true) -> 4
            else -> 5
        }
        val clean = policy.tier == QualityTier.FINE
        return when {
            title.contains("IllustrationJaNai", true) -> when {
                title.contains(if (clean) "V3denoise" else "V3detail", true) -> 0
                title.contains("V3", true) -> 1
                else -> 2
            }
            soft && clean && kind == EngineContent.COLOR -> 0
            model.engineId == EnhancementEngineIds.ANDROID_CUGAN -> 1
            soft || title.contains("Real-ESRGAN", true) -> 3
            else -> 4
        }
    }
    return ready.minWithOrNull(compareBy<EngineModel> { preference(it) }
        .thenBy { model -> originalHeight?.let { h -> mangaTrainingHeight(model.title)?.let { abs(it - h) } } ?: Int.MAX_VALUE }
        .thenBy { mangaTrainingHeight(it.title) ?: Int.MAX_VALUE }
        .thenBy { it.id })
}
