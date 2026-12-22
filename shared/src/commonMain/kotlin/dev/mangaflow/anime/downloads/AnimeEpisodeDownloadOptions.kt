package dev.mangaflow.anime.downloads

import dev.mangaflow.anime.AnimeEpisode
import dev.mangaflow.anime.player.AnimePlayerState
import dev.mangaflow.enhancement.EnhancementPolicy
import dev.mangaflow.enhancement.FrameMode
import dev.mangaflow.enhancement.FrameQuality
import dev.mangaflow.enhancement.PreparationMode
import dev.mangaflow.enhancement.QualityTier
import dev.mangaflow.enhancement.engine.EngineContent
import dev.mangaflow.enhancement.engine.EngineDescriptor
import dev.mangaflow.enhancement.engine.EngineInventory
import dev.mangaflow.enhancement.engine.EngineModel
import dev.mangaflow.enhancement.engine.EngineReadiness
import dev.mangaflow.enhancement.engine.offlineVideoFrameModel

/** No address, account secret, or active player's settings are copied into this one-shot UI target. */
internal data class AnimeEpisodeDownloadTarget(
    val subject: String,
    val episode: AnimeEpisode,
    val source: String,
    val sessionGeneration: Long,
    val assetKey: String,
    val canTryOfflineEnhancement: Boolean,
    val canTryOfflineFrames: Boolean,
) {
    fun matches(playback: AnimePlayerState) = sessionGeneration == playback.sessionGeneration &&
        episode.id == playback.episodeId && assetKey == playback.assetKey
}

internal sealed interface AnimeEpisodeDownloadChoice {
    data object FollowDefaults : AnimeEpisodeDownloadChoice
    data object OriginalOnly : AnimeEpisodeDownloadChoice
    data class Enhance(
        val videoModelId: String?, val frameMode: FrameMode, val frameQuality: FrameQuality?,
    ) : AnimeEpisodeDownloadChoice
}

internal data class AnimeOfflineDownloadFrameOffer(val quality: FrameQuality, val model: EngineModel)

internal data class AnimeOfflineDownloadChoices(
    val qualityModels: List<EngineModel>,
    private val motionByModel: Map<String?, List<AnimeOfflineDownloadFrameOffer>>,
) {
    val isAvailable: Boolean get() = qualityModels.isNotEmpty() || framesFor(null).isNotEmpty()

    fun framesFor(modelId: String?): List<AnimeOfflineDownloadFrameOffer> = motionByModel[modelId].orEmpty()

    fun policy(choice: AnimeEpisodeDownloadChoice.Enhance): EnhancementPolicy? {
        val model = choice.videoModelId?.let { id ->
            qualityModels.firstOrNull { it.id == id } ?: return null
        }
        val frameQuality = if (choice.frameMode == FrameMode.ORIGINAL) {
            if (model == null) return null
            FrameQuality.BALANCED
        } else {
            if (choice.frameMode !in animeDownloadFrameModes) return null
            choice.frameQuality?.takeIf { quality -> framesFor(model?.id).any { it.quality == quality } } ?: return null
        }
        return EnhancementPolicy(tier = if (model == null) QualityTier.ORIGINAL else QualityTier.BALANCED,
            scale = model?.nativeScale ?: 1, modelId = model?.id, frameMode = choice.frameMode,
            frameQuality = frameQuality, preparation = setOf(PreparationMode.COMPLETE))
    }
}

internal val animeDownloadFrameModes = listOf(FrameMode.ORIGINAL, FrameMode.DOUBLE, FrameMode.FPS60, FrameMode.FPS120)

/** This is a declaration check, not evidence about the actual download's container. */
internal fun mayBeSingleMp4ForOfflineEnhancement(mime: String?, originalName: String): Boolean {
    val type = mime?.substringBefore(';')?.trim()?.lowercase()
    val extension = originalName.substringBefore('?').substringBefore('#').substringAfterLast('/')
        .substringAfterLast('.', "").lowercase()
    if (extension in setOf("m3u8", "m3u", "mpd")) return false
    if (type in setOf("video/mp4", "application/mp4", "video/x-mp4", "video/x-m4v")) return true
    val unspecified = type.isNullOrEmpty() || type in setOf("application/octet-stream", "binary/octet-stream",
        "application/binary", "application/x-download", "application/force-download", "application/download")
    // Signed, extensionless, or generic media links are common; the offline track validates the real file.
    return unspecified && extension !in setOf("mkv", "webm", "ts", "mov", "avi", "flv", "wmv", "ogv", "mp3", "aac")
}

internal fun EngineInventory.animeOfflineDownloadChoices(
    mayHaveCompatibleInput: Boolean, canTryInterpolation: Boolean,
): AnimeOfflineDownloadChoices {
    if (!mayHaveCompatibleInput) return AnimeOfflineDownloadChoices(emptyList(), emptyMap())
    val outputs = engines.filter { it.videoOutput != null }
    val installed = outputs.filter { it.readiness == EngineReadiness.BUILT_IN || it.readiness == EngineReadiness.READY_FOR_TRIAL }
    val quality = models.filter { model ->
        EngineContent.VIDEO in model.contents && installed.any { it.id == model.engineId && model.nativeScale in it.supportedScales }
    }.distinctBy(EngineModel::id)
    fun frames(engine: EngineDescriptor?) =
        if (canTryInterpolation && engine?.supportsInterpolation == true)
            FrameQuality.entries.mapNotNull { quality ->
                offlineVideoFrameModel(engine, quality)?.let { AnimeOfflineDownloadFrameOffer(quality, it) }
            } // Balanced and Fine can share weights but still execute different ensemble passes.
        else emptyList()
    val motion = buildMap<String?, List<AnimeOfflineDownloadFrameOffer>> {
        // Match the offline worker's choice when no picture model is requested: its first output engine.
        val frameOnly = outputs.firstOrNull()?.takeIf { it in installed && 1 in it.supportedScales }
        put(null, frames(frameOnly))
        quality.forEach { model -> put(model.id, frames(installed.firstOrNull { it.id == model.engineId })) }
    }
    return AnimeOfflineDownloadChoices(quality, motion)
}
