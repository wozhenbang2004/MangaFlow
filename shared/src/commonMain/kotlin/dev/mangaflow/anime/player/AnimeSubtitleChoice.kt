package dev.mangaflow.anime.player

/** Native track IDs and their list order are only meaningful in one open player session. */
internal data class AnimeSubtitleChoice(val label: String?, private val language: String?) {
    val disabled: Boolean get() = label == null

    fun match(tracks: List<AnimePlayerTrack>): AnimePlayerTrack? {
        if (disabled) return null
        return tracks.singleOrNull { track ->
            track.kind == AnimeTrackKind.SUBTITLE && track.label.trim() == label &&
                track.language?.trim()?.lowercase() == language
        }?.takeIf { candidate -> candidate.id.isNotBlank() &&
            tracks.count { it.kind == candidate.kind && it.id == candidate.id } == 1 }
    }

    companion object {
        fun current(playback: AnimePlayerState): AnimeSubtitleChoice? {
            if (playback.phase != AnimePlayerPhase.READY ||
                AnimePlayerCapability.SUBTITLE_TRACKS !in playback.capabilities) return null
            val subtitles = playback.tracks.filter { it.kind == AnimeTrackKind.SUBTITLE }
            if (subtitles.isEmpty()) return null
            if (subtitles.none { it.selected }) return AnimeSubtitleChoice(null, null)
            val selected = subtitles.singleOrNull { it.selected } ?: return null
            val language = selected.language?.trim()?.lowercase() ?: return null
            // The native adapters synthesize numbered titles for unnamed tracks.
            val label = selected.label.trim()
            if (language.isBlank() || language == "und" || language == "mul" || language == "zxx" ||
                label.isBlank() || label.removePrefix("字幕 ").toIntOrNull() != null) return null
            return AnimeSubtitleChoice(label, language).takeIf { it.match(subtitles) === selected }
        }
    }
}
