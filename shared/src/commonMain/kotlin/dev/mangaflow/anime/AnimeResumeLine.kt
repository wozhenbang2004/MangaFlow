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

/** Legacy checkpoints may lack a number or kind. Never ignore a known contradiction
 * just because a newer catalogue reused the same opaque episode key. */
internal fun AnimeWatchProgress.matchesEpisode(episode: AnimeEpisode, legacyOwnerVerified: Boolean = false): Boolean =
    episodeId == episode.id && (subjectId == episode.subjectId || legacyOwnerVerified && subjectId.isBlank()) &&
        (episodeKind == null || episodeKind == episode.kind) &&
        (episodeNumber == null || episodeNumber == episode.number)

internal enum class AnimeHandoffChange {
    POSITION, VERSION, DIFFERENT_EPISODE, UNVERIFIED, NO_POSITION, WATCHED, UNWATCHED, DRIVE_FILE,
}

internal enum class AnimeHandoffAction { KEEP, REVIEW, LOCAL, SEEK }

/** A remote write during an already open session must not move its playhead by itself. */
internal data class AnimeHandoffOffer(
    val subjectId: String, val episodeId: String, val assetId: String, val session: Long,
    val version: Long, val positionMs: Long?,
    val change: AnimeHandoffChange = AnimeHandoffChange.POSITION, val kept: Boolean = false, val durationMs: Long? = null,
    val otherEpisode: AnimeEpisode? = null, val otherPositionMs: Long? = null,
)

/** A new recent episode can suspend writes for this work, but its timestamp must
 * never be applied to the episode already in the decoder. Display only a verified
 * local catalogue label. The same applies to an offline version with a different cut. */
internal fun AnimeLibraryState.playerHandoff(
    detail: AnimeDetail, episode: AnimeEpisode, assetId: String, session: Long,
    expected: Long, keptVersion: Long?, openingConflict: Long?,
): AnimeHandoffOffer? {
    val id = detail.subject.id
    val version = handoffVersion(id, episode.id)
    if (version == expected) return null
    val offline = openingConflict == version
    val recent = entries[id]?.resume
    val record = ownedProgress(id, episode.id)
    val change = handoffChanges[id to episode.id]?.takeIf { !offline && it.first == version }?.second
    val reason = when {
        change != null -> change
        !offline && recent != null && recent.episodeId != episode.id -> AnimeHandoffChange.DIFFERENT_EPISODE
        record == null || !offline && recent == null -> AnimeHandoffChange.NO_POSITION
        !offline && record != recent -> AnimeHandoffChange.UNVERIFIED
        !record.matchesEpisode(episode) -> AnimeHandoffChange.UNVERIFIED
        record.completed -> AnimeHandoffChange.WATCHED
        record.positionMs <= 0L -> AnimeHandoffChange.NO_POSITION
        !record.isHandoff -> AnimeHandoffChange.VERSION
        else -> AnimeHandoffChange.POSITION
    }
    val transferable = record?.takeIf { reason == AnimeHandoffChange.POSITION || reason == AnimeHandoffChange.VERSION }
    val other = if (reason == AnimeHandoffChange.DIFFERENT_EPISODE && recent != null &&
        recent == ownedProgress(id, recent.episodeId)) {
        detail.episodesById[recent.episodeId]?.takeIf { row ->
            recent.matchesEpisode(row) && (detail.episodesById.size == detail.episodes.size ||
                detail.episodes.singleOrNull { it.id == row.id } != null)
        }
    } else null
    return AnimeHandoffOffer(id, episode.id, assetId, session, version, transferable?.positionMs,
        reason, version == keptVersion, transferable?.durationMs?.takeIf { it > 0L },
        other, recent?.takeIf { other != null && !it.completed && it.positionMs > 0L }?.positionMs)
}

/** A drive scan can outlive the selection that started it. Capture no URL or credential. */
internal class AnimeDriveSelection(stored: AnimeLibraryState, val episode: AnimeEpisode) {
    private val epoch = stored.restoreEpoch
    private val version = stored.handoffVersion(episode.subjectId, episode.id)
    private val files = stored.confirmedCloudMappings[episode.subjectId].orEmpty()

    fun checkCurrent(stored: AnimeLibraryState, checkFiles: Boolean = true, assigning: String? = null) {
        val current = stored.confirmedCloudMappings[episode.subjectId].orEmpty()
        // Assigning a file can remove it from another episode. Protect both ends
        // of that change without invalidating an unrelated episode's selection.
        check(stored.restoreEpoch == epoch && stored.handoffVersion(episode.subjectId, episode.id) == version &&
            (!checkFiles || current[episode.id] == files[episode.id]) &&
            (assigning == null || current === files ||
                current.filterValues { it == assigning } == files.filterValues { it == assigning })) {
            "本集的记录或网盘对应已变化，请重新选择。"
        }
    }
}
