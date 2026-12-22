package dev.mangaflow.data

import dev.mangaflow.data.sources.SourceSearchCoverage

data class FederatedSearchSource(
    val sourceId: String,
    val sourceName: String,
    val loading: Boolean = false,
    val error: String? = null,
    val hasMore: Boolean = false,
    val nextPage: Int? = null,
    val failedPage: Int? = null,
    val coverage: SourceSearchCoverage? = null,
)

data class FederatedSearchPage(
    val hits: List<Manga>,
    val sources: Map<String, FederatedSearchSource>,
    /** Highest completed logical page in a deep refresh. Provider cursors can be sparse. */
    val lastRound: Int = 0,
)

data class FederatedSearchGroup(
    val manga: Manga,
    val matches: List<Manga>,
    val needsChoice: Boolean,
)

/** Remote native identity, rather than title, is the only search-result deduplication key. */
internal fun federatedMangaIdentity(manga: Manga): Pair<String, String> {
    val encoded = if (SourceKeys.isEncoded(manga.id)) SourceKeys.decodeManga(manga.id) else null
    return (encoded?.sourceId ?: manga.sourceId) to
        (encoded?.mangaId ?: manga.sourceMangaId.ifBlank { manga.id })
}

/** One serialized search load owns these bounded derivatives; no shared ICU instance is retained. */
internal class FederatedSearchGrouper(
    query: String,
    private val adult: Boolean = false,
    private val exactTitleFirst: Boolean = true,
) {
    private data class AuthorSignature(val names: Set<String>)
    private data class RankedGroup(
        val group: FederatedSearchGroup,
        val exact: Boolean,
        val hasCopy: Boolean,
        val popularity: Long,
        val score: Int,
        val order: Int,
    )
    private val encodedIds = LinkedHashMap<String, Pair<String, String>>()
    private val titles = LinkedHashMap<String, String>()
    private val authors = LinkedHashMap<List<String>, AuthorSignature>()
    private val relevances = LinkedHashMap<String, Int>()
    private val normalizedQuery = normalizedBodySourceTitle(query)

    private fun identity(manga: Manga): Pair<String, String> =
        if (SourceKeys.isEncoded(manga.id)) derive(encodedIds, manga.id) { federatedMangaIdentity(manga) }
        else federatedMangaIdentity(manga)

    private fun normalizedTitle(title: String): String = derive(titles, title) { normalizedBodySourceTitle(title) }

    private fun authorSignature(manga: Manga): AuthorSignature = derive(authors, manga.authors.toList()) {
        val names = manga.authors.flatMap { it.split(AUTHOR_SEPARATOR) }.map(::normalizedBodySourceAuthor)
            .filter { it.isNotBlank() && it !in UNKNOWN_AUTHORS }.toSet()
        AuthorSignature(names)
    }

    private fun relevance(title: String): Int {
        if (normalizedQuery.isEmpty()) return 0
        val normalized = normalizedTitle(title)
        return derive(relevances, normalized) {
            when {
                normalized == normalizedQuery -> 3
                normalized.startsWith(normalizedQuery) -> 2
                normalized.contains(normalizedQuery) -> 1
                else -> 0 // An API can match an alternate title that is not displayed.
            }
        }
    }

    /** Visual grouping never persists a work association or merges chapter identities. */
    fun group(hits: List<Manga>, previous: Map<String, List<Manga>> = emptyMap()): List<FederatedSearchGroup> {
        val previousOrder = previous.keys.withIndex().associate { it.value to it.index }
        val sourceOrder = mutableMapOf<Pair<String, String>, Int>()
        // Overlapping provider pages must retain both the first row and its first rank.
        val unique = hits.filterIndexed { index, manga -> sourceOrder.getOrPut(identity(manga)) { index } == index }
        val titleBuckets = unique.groupBy { manga ->
            // Keep sequel symbols, numbers and edition words in the complete title.
            normalizedTitle(manga.title).ifBlank { "identity:${identity(manga)}" }
        }.values
        val buckets = if (!adult) titleBuckets else titleBuckets.flatMap { matches ->
            // A verified conflict still gives that result its own card. Missing author
            // information can share a candidate group, with each native version selectable.
            val candidates = mutableListOf<MutableList<Manga>>()
            for (manga in matches.sortedBy { previousOrder[it.id] ?: Int.MAX_VALUE }) {
                val compatible = candidates.firstOrNull { group -> group.all { other ->
                    SourceDiscoveryIdentity.adultTitleMatches(other, manga) &&
                        SourceDiscoveryIdentity.authorEvidence(other, manga) !=
                            SourceDiscoveryIdentity.AuthorEvidence.CONFLICT
                } }
                if (compatible == null) candidates += mutableListOf(manga) else compatible += manga
            }
            candidates
        }
        return buckets.map { matches ->
            // An early non-Copy response must not permanently own the group when Copy arrives.
            val ordered = matches.sortedWith(compareByDescending<Manga> { isCopy(it) }
                .thenBy { previousOrder[it.id] ?: Int.MAX_VALUE })
            val retained = ordered.firstOrNull { it.id in previousOrder }
            val copyMatch = ordered.firstOrNull(::isCopy)
            val canonical = copyMatch ?: retained ?: ordered.first()
            val needsChoice = ordered.size > 1 && (adult ||
                ordered.distinctBy { identity(it).first }.size < ordered.size || unverifiedAuthors(ordered))
            // Compute the ranking once per card. The sort comparator must not decode IDs,
            // normalize aliases or walk every source version on every comparison.
            RankedGroup(
                group = FederatedSearchGroup(canonical, ordered, needsChoice),
                exact = !adult && exactTitleFirst && ordered.any {
                    relevance(it.title) == 3 || it.alternativeTitles.any { alias -> relevance(alias) == 3 }
                },
                hasCopy = copyMatch != null,
                popularity = copyMatch?.totalPopularity ?: copyMatch?.popularity ?: -1L,
                score = if (copyMatch != null) 0 else ordered.maxOf { relevance(it.title) },
                order = copyMatch?.let { sourceOrder[identity(it)] }
                    ?: ordered.mapNotNull { previousOrder[it.id] }.minOrNull() ?: Int.MAX_VALUE,
            )
        }.sortedWith(compareByDescending<RankedGroup> { it.exact }
            .thenByDescending { it.hasCopy }
            .thenByDescending { it.popularity }
            .thenByDescending { it.score }
            .thenBy { it.order }).map { it.group }
    }

    private fun isCopy(manga: Manga): Boolean = identity(manga).first == "copy"

    // Missing or different-script authors cannot establish that equal titles are one work.
    private fun unverifiedAuthors(matches: List<Manga>): Boolean {
        val signatures = matches.map(::authorSignature)
        return signatures.indices.any { left ->
            (left + 1 until signatures.size).any { right ->
                signatures[left].names.none { it in signatures[right].names }
            }
        }
    }

    private fun <K, V : Any> derive(cache: LinkedHashMap<K, V>, key: K, calculate: () -> V): V {
        cache[key]?.let { return it }
        return calculate().also { value ->
            cache[key] = value
            while (cache.size > MAX_DERIVED_ENTRIES) cache.remove(cache.keys.first())
        }
    }

    private companion object {
        const val MAX_DERIVED_ENTRIES = 1_200
        val AUTHOR_SEPARATOR = Regex("[/、,，;；\\n]")
        val UNKNOWN_AUTHORS = setOf("未知", "佚名", "暂无", "不详", "作者", "unknown", "anonymous", "null")
    }
}

internal fun groupFederatedSearch(hits: List<Manga>, previous: Map<String, List<Manga>> = emptyMap(),
    query: String = ""): List<FederatedSearchGroup> = FederatedSearchGrouper(query).group(hits, previous)

internal fun groupAdultSearch(hits: List<Manga>, previous: Map<String, List<Manga>> = emptyMap()): List<FederatedSearchGroup> =
    FederatedSearchGrouper("", adult = true).group(hits, previous)
