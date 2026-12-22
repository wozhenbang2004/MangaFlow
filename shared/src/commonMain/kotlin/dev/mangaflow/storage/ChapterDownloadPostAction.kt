package dev.mangaflow.storage

import dev.mangaflow.enhancement.EnhancementPolicy
import dev.mangaflow.enhancement.ImageStyle
import dev.mangaflow.enhancement.PreparationMode
import dev.mangaflow.enhancement.QualityTier
import dev.mangaflow.enhancement.activeMangaModels
import dev.mangaflow.enhancement.mangaStyles
import dev.mangaflow.json.JSONObject

/** No field is the unchanged legacy entry point; user-specified actions travel with the exact chapter. */
sealed interface ChapterDownloadPostAction {
    data object FollowDefaults : ChapterDownloadPostAction
    data object OriginalOnly : ChapterDownloadPostAction

    data class Enhance(
        val receipt: String,
        val recipe: ChapterOfflineRecipe,
        val acceptedGeneration: String? = null,
    ) : ChapterDownloadPostAction {
        init {
            require(actionId.matches(receipt))
            require(acceptedGeneration == null || actionId.matches(acceptedGeneration))
        }
    }

    /** An unreadable/future option does not prevent opening the original or launch a different recipe. */
    data class Unavailable internal constructor(internal val encoded: String) : ChapterDownloadPostAction
}

/** Only fields consumed by the offline image preparation path, never the saved/live viewer preference. */
data class ChapterOfflineRecipe(
    val tier: QualityTier,
    val scale: Int,
    val style: ImageStyle,
    val modelId: String?,
    val presets: Map<ImageStyle, String>,
    val cacheMiB: Int,
) {
    init {
        require(tier != QualityTier.ORIGINAL && scale > 0 && cacheMiB > 0)
        require(modelId == null || modelId.length in 1..256)
        require(presets.all { (kind, id) -> kind in mangaStyles && id.length in 1..256 })
    }

    internal fun offlinePolicy() = EnhancementPolicy(
        tier = tier, scale = scale, style = style, modelId = modelId, cacheMiB = cacheMiB,
        preparation = setOf(PreparationMode.COMPLETE),
        realtimeEnhancementEnabled = false, realtimeInterpolationEnabled = false,
        mangaPresetModels = if (presets.isEmpty()) emptyMap() else mapOf(tier to presets),
    ).checked()

    companion object {
        internal fun from(policy: EnhancementPolicy) = ChapterOfflineRecipe(policy.tier, policy.scale,
            policy.style, policy.modelId, policy.activeMangaModels.toMap(), policy.cacheMiB)
    }
}

internal val ChapterDownloadPostAction?.followsLegacyEnhancement: Boolean
    get() = this == null || this == ChapterDownloadPostAction.FollowDefaults

/** Exact source pick facts; null fields mean no matching row existed when the user picked a source. */
data class ChapterDownloadSelectionOwner(val downloadGeneration: String?, val preparationGeneration: Long?)

/** Receipt-less instances are explicit manual reads of a captured original, not automatic permission. */
internal data class ChapterOfflineOwner(val downloadId: String, val generation: String, val receipt: String? = null) {
    fun matches(entry: DownloadEntry): Boolean = generation.isNotBlank() && entry.id == downloadId &&
        entry.progress.generation == generation && entry.status == DownloadStatus.COMPLETED &&
        entry.totalPages > 0 && entry.completedPages == entry.totalPages &&
        (receipt == null || (entry.postAction as? ChapterDownloadPostAction.Enhance)?.receipt == receipt)
}

internal const val CHAPTER_POST_ACTION = "postAction"
internal const val CHAPTER_POST_ACTION_BYTES = 8_192L
private val actionId = Regex("[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}")
private val recipeKeys = setOf("kind", "receipt", "tier", "scale", "style", "modelId", "presets", "cacheMiB", "acceptedGeneration")

internal fun JSONObject.readChapterDownloadPostAction(): ChapterDownloadPostAction? {
    val value = opt(CHAPTER_POST_ACTION) ?: return null
    when (value) {
        "follow-defaults" -> return ChapterDownloadPostAction.FollowDefaults
        "original-only" -> return ChapterDownloadPostAction.OriginalOnly
    }
    val parsed = runCatching {
        val data = value as JSONObject
        require(data.opt("kind") == "enhance-v1")
        require(data.keys().asSequence().all(recipeKeys::contains))
        fun integer(key: String): Int = when (val raw = data.opt(key)) {
            is Int -> raw
            is Long -> raw.takeIf { it in 1L..Int.MAX_VALUE.toLong() }?.toInt()
            else -> null
        } ?: error("无效的离线参数")
        fun optionalText(key: String): String? = if (data.has(key)) data.opt(key) as String else null
        val presets = if (!data.has("presets")) emptyMap() else data.getJSONObject("presets").let { saved ->
            saved.keys().asSequence().associate { key -> ImageStyle.valueOf(key) to (saved.opt(key) as String) }
        }
        val recipe = ChapterOfflineRecipe(QualityTier.valueOf(data.opt("tier") as String), integer("scale"),
            ImageStyle.valueOf(data.opt("style") as String), optionalText("modelId"), presets, integer("cacheMiB"))
        ChapterDownloadPostAction.Enhance(data.opt("receipt") as String, recipe, optionalText("acceptedGeneration"))
    }.getOrNull()
    if (parsed != null) return parsed
    val opaque = JSONObject().put(CHAPTER_POST_ACTION, value).toString()
    return ChapterDownloadPostAction.Unavailable(if (opaque.encodeToByteArray().size.toLong() <= CHAPTER_POST_ACTION_BYTES)
        opaque else """{"postAction":"unavailable"}""")
}

internal fun JSONObject.writeChapterDownloadPostAction(value: ChapterDownloadPostAction?) {
    when (value) {
        null -> Unit
        ChapterDownloadPostAction.FollowDefaults -> put(CHAPTER_POST_ACTION, "follow-defaults")
        ChapterDownloadPostAction.OriginalOnly -> put(CHAPTER_POST_ACTION, "original-only")
        is ChapterDownloadPostAction.Unavailable -> put(CHAPTER_POST_ACTION, JSONObject(value.encoded).get(CHAPTER_POST_ACTION))
        is ChapterDownloadPostAction.Enhance -> put(CHAPTER_POST_ACTION, JSONObject().apply {
            val recipe = value.recipe
            put("kind", "enhance-v1")
            put("receipt", value.receipt)
            put("tier", recipe.tier.name); put("scale", recipe.scale); put("style", recipe.style.name)
            put("cacheMiB", recipe.cacheMiB)
            recipe.modelId?.let { put("modelId", it) }
            if (recipe.presets.isNotEmpty()) put("presets", JSONObject().apply {
                recipe.presets.forEach { (kind, id) -> put(kind.name, id) }
            })
            value.acceptedGeneration?.let { put("acceptedGeneration", it) }
        })
    }
}
