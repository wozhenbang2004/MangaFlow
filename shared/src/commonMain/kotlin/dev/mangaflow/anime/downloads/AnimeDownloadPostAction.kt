package dev.mangaflow.anime.downloads

import dev.mangaflow.enhancement.EnhancementPolicy
import dev.mangaflow.enhancement.FrameMode
import dev.mangaflow.enhancement.FrameQuality
import dev.mangaflow.enhancement.PreparationMode
import dev.mangaflow.enhancement.QualityTier
import dev.mangaflow.json.JSONObject
import dev.mangaflow.platform.randomUuid

private val receiptId = Regex("[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}")
private val videoVersionId = Regex("[0-9a-f]{64}")

sealed interface AnimeDownloadEnhancementOutcome {
    /** The enhancement store durably accepted the job, not necessarily finished it. */
    data class Accepted internal constructor(val versionId: String) : AnimeDownloadEnhancementOutcome {
        init { require(videoVersionId.matches(versionId)) }
    }

    data class Rejected internal constructor(val reason: String) : AnimeDownloadEnhancementOutcome {
        init { require(reason.isNotBlank() && reason.length <= 240) }
    }
}

sealed interface AnimeDownloadPostAction {
    data object OriginalOnly : AnimeDownloadPostAction

    data class Enhance internal constructor(
        val receipt: String,
        val recipe: AnimeDownloadEnhancementRecipe,
        val outcome: AnimeDownloadEnhancementOutcome? = null,
    ) : AnimeDownloadPostAction {
        init { require(receiptId.matches(receipt)) }
    }

    /** Invalid or newer post actions do not prevent using the original or opt into legacy automation. */
    data class Unreadable internal constructor(internal val encodedField: String) : AnimeDownloadPostAction
}

data class AnimeDownloadEnhancementRecipe internal constructor(
    val tier: QualityTier,
    val scale: Int,
    val modelId: String?,
    val tierModelId: String?,
    val frameMode: FrameMode,
    val frameQuality: FrameQuality,
    val customFps: Int,
) {
    init {
        require(scale > 0 && customFps > 0)
        require(modelId == null || modelId.length in 1..256)
        require(tierModelId == null || tier != QualityTier.ORIGINAL && tierModelId.length in 1..256)
    }

    internal fun offlinePolicy() = EnhancementPolicy(
        tier = tier, scale = scale, modelId = modelId, frameMode = frameMode,
        frameQuality = frameQuality, customFps = customFps, preparation = setOf(PreparationMode.COMPLETE),
        animePresetModels = tierModelId?.let { mapOf(tier to it) }.orEmpty(),
    )
}

/** Capture only the selected values read by the offline engine, never a live settings owner. */
internal fun captureAnimeDownloadEnhancement(policy: EnhancementPolicy) = AnimeDownloadPostAction.Enhance(
    receipt = randomUuid(),
    recipe = AnimeDownloadEnhancementRecipe(policy.tier, policy.scale, policy.modelId,
        policy.animePresetModels[policy.tier], policy.frameMode, policy.frameQuality, policy.customFps),
)

internal object AnimeDownloadPostActionCodec {
    private const val FIELD = "postAction"
    private const val ORIGINAL_ONLY = "original-only"

    fun encode(action: AnimeDownloadPostAction?): Any? = when (action) {
        null -> null
        AnimeDownloadPostAction.OriginalOnly -> ORIGINAL_ONLY
        is AnimeDownloadPostAction.Enhance -> with(action.recipe) {
            JSONObject().put("version", 1).put("kind", "enhance").put("receipt", action.receipt)
                .put("tier", tier.name).put("scale", scale).put("modelId", modelId).put("tierModelId", tierModelId)
                .put("frameMode", frameMode.name).put("frameQuality", frameQuality.name).put("customFps", customFps)
                .put("outcome", encodeOutcome(action.outcome))
        }
        is AnimeDownloadPostAction.Unreadable -> JSONObject(action.encodedField).get(FIELD)
    }

    fun decode(manifest: JSONObject): AnimeDownloadPostAction? {
        if (manifest.isNull(FIELD)) return null
        val value = manifest.get(FIELD)
        if (value == ORIGINAL_ONLY) return AnimeDownloadPostAction.OriginalOnly
        if (value is JSONObject) {
            runCatching {
                require(value.integer("version") == 1 && value.text("kind") == "enhance")
                AnimeDownloadPostAction.Enhance(
                    receipt = requireNotNull(value.text("receipt")),
                    recipe = AnimeDownloadEnhancementRecipe(
                        tier = QualityTier.valueOf(requireNotNull(value.text("tier"))),
                        scale = value.integer("scale"),
                        modelId = value.text("modelId"), tierModelId = value.text("tierModelId"),
                        frameMode = FrameMode.valueOf(requireNotNull(value.text("frameMode"))),
                        frameQuality = FrameQuality.valueOf(requireNotNull(value.text("frameQuality"))),
                        customFps = value.integer("customFps"),
                    ),
                    outcome = if (value.isNull("outcome")) null else decodeOutcome(value.getJSONObject("outcome")),
                )
            }.getOrNull()?.let { return it }
        }
        return AnimeDownloadPostAction.Unreadable(JSONObject().put(FIELD, value).toString())
    }

    private fun encodeOutcome(outcome: AnimeDownloadEnhancementOutcome?): JSONObject? = when (outcome) {
        null -> null
        is AnimeDownloadEnhancementOutcome.Accepted ->
            JSONObject().put("kind", "accepted").put("videoVersion", outcome.versionId)
        is AnimeDownloadEnhancementOutcome.Rejected ->
            JSONObject().put("kind", "rejected").put("reason", outcome.reason)
    }

    private fun decodeOutcome(value: JSONObject): AnimeDownloadEnhancementOutcome = when (value.text("kind")) {
        "accepted" -> AnimeDownloadEnhancementOutcome.Accepted(requireNotNull(value.text("videoVersion")))
        "rejected" -> AnimeDownloadEnhancementOutcome.Rejected(requireNotNull(value.text("reason")))
        else -> error("Unknown download enhancement outcome")
    }

    private fun JSONObject.text(key: String): String? =
        if (isNull(key)) null else get(key) as? String ?: error("Invalid text in download recipe")

    private fun JSONObject.integer(key: String): Int {
        val number = (get(key) as? Number)?.toDouble() ?: error("Invalid integer in download recipe")
        return number.toInt().also { require(it.toDouble() == number) }
    }
}
