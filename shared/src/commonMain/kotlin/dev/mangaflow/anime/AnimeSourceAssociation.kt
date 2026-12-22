package dev.mangaflow.anime

enum class AnimeAssociationPhase {
    QUEUED, SEARCHING, LINKED, NO_MATCH, NEEDS_SELECTION, UNAVAILABLE, EXCLUDED
}

internal val AnimeAssociationPhase.checking: Boolean
    get() = this == AnimeAssociationPhase.QUEUED || this == AnimeAssociationPhase.SEARCHING

/** Structural work/episode discovery only; LINKED does not claim stream playback health. */
data class AnimeAssociationProgress(
    val phase: AnimeAssociationPhase,
    val message: String? = null,
    val candidateChecks: List<AnimeAssociationCandidateCheck> = emptyList(),
    /** The selected source changed before its old directory attempt could finish. */
    val superseded: Boolean = false,
)

data class AnimeAssociationCandidateCheck(
    val title: AnimeSourceTitle,
    val phase: AnimeAssociationPhase,
    val message: String,
)

/** A series-wide directory must not obscure an exact season returned by the same provider. */
internal fun animeCatalogueCandidateTiers(subject: AnimeSubject, candidates: List<AnimeSourceTitle>): List<List<AnimeSourceTitle>> {
    // Prefer a shared ID, then a full title with known matching metadata. A missing year can still match.
    return candidates.groupBy { title ->
        when {
            autoPlaySubjectHasSharedId(subject, title) -> 0
            autoPlaySubjectMatches(subject, title) -> 1
            autoPlayNamedSubjectCandidate(subject, title) -> 2
            else -> 3
        }
    }.toList().sortedBy { it.first }.map { it.second }
}

internal data class AnimeCatalogueDecision(
    val catalog: AnimeSourceCatalog? = null,
    val phase: AnimeAssociationPhase = AnimeAssociationPhase.NEEDS_SELECTION,
    val checks: List<AnimeAssociationCandidateCheck> = emptyList(),
)

/** Read the best remaining candidates until a usable directory or an explicit choice is available. */
internal suspend fun chooseAnimeCatalogue(
    tiers: List<List<AnimeSourceTitle>>,
    inspect: suspend (AnimeSourceTitle) -> Pair<AnimeSourceCatalog?, AnimeAssociationCandidateCheck?>,
): AnimeCatalogueDecision {
    val checks = mutableListOf<AnimeAssociationCandidateCheck>()
    for (tier in tiers) {
        val verified = mutableListOf<AnimeSourceCatalog>()
        for (title in tier) {
            val (catalog, check) = inspect(title)
            if (catalog != null) verified += catalog
            if (check != null) checks += check
        }
        if (verified.size == 1) return AnimeCatalogueDecision(catalog = verified.single())
        if (verified.size > 1) return AnimeCatalogueDecision(checks = checks + verified.map {
            AnimeAssociationCandidateCheck(it.title, AnimeAssociationPhase.NEEDS_SELECTION,
                "有多个同名目录，点开即可选择对应版本。")
        })
    }
    val phase = if (checks.any { it.phase == AnimeAssociationPhase.UNAVAILABLE }) AnimeAssociationPhase.UNAVAILABLE
        else AnimeAssociationPhase.NEEDS_SELECTION
    return AnimeCatalogueDecision(phase = phase, checks = checks)
}
