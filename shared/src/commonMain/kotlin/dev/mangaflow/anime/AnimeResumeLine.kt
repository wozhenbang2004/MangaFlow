package dev.mangaflow.anime

import dev.mangaflow.anime.cloud.CLOUD_SOURCE
import dev.mangaflow.anime.sources.animeContentIdentity
import dev.mangaflow.anime.sources.animeHash

internal val ANIME_RESUME_LINE_KEY = Regex("[a-f0-9]{64}\\.[a-f0-9]{64}")

private fun resumeDigest(vararg fields: Any?): String = animeHash(fields.joinToString("") { field ->
    val text = field?.toString()
    if (text == null) "-:" else "${text.length}:$text"
})

/** Scope the receipt to the reviewed source work and that episode's association, not display metadata. */
internal fun animeResumeBindingKey(binding: AnimeSourceBinding, episodeId: String, revision: String): String =
    resumeDigest(binding.subjectId, episodeId, binding.catalog.sourceId,
    binding.catalog.id, binding.catalog.url, binding.selectedGroup, binding.automatic,
    binding.episodeMappings[episodeId], revision)

/** A new catalogue, not the saved receipt, must supply the actual provider episode and fresh player ticket. */
internal fun animeResumeLineKey(bindingKey: String, sourceEpisode: AnimeSourceEpisode): String =
    "$bindingKey." + resumeDigest(sourceEpisode.id, sourceEpisode.group, sourceEpisode.kind, sourceEpisode.number,
        sourceEpisode.edition, animeContentIdentity(sourceEpisode.url))

/** A one-tap transfer deliberately chosen for this exact player session and timeline. */
internal data class AnimeResumeOffer(
    val subjectId: String,
    val episodeId: String,
    val assetId: String,
    val sessionGeneration: Long,
    val timelineGeneration: Long,
    val positionMs: Long,
)

/** LAN positions intentionally carry no playable URL, source line or local download identity. */
internal val AnimeWatchProgress.isHandoff: Boolean
    get() = assetId.isEmpty() && localDownloadId == null && subjectId.isNotBlank() &&
        (sourceId.isEmpty() || sourceId == CLOUD_SOURCE)

/** A remote write during an already open session must not move its playhead by itself. */
internal data class AnimeHandoffOffer(
    val subjectId: String, val episodeId: String, val assetId: String, val session: Long,
    val version: Long, val positionMs: Long?,
)
