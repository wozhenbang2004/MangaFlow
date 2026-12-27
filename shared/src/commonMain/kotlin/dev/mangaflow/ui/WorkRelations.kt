package dev.mangaflow.ui

import dev.mangaflow.anime.animeWorkTitlesConflict
import dev.mangaflow.anime.animeWrittenSeriesName
import dev.mangaflow.data.Manga
import dev.mangaflow.novel.NovelBook
import dev.mangaflow.novel.sameReadingEdition
import dev.mangaflow.galgame.GalGame
import dev.mangaflow.galgame.visibleLibraryMatch
import dev.mangaflow.platform.normalizeNfkc
import dev.mangaflow.platform.transliterate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

internal data class RelatedWorks(
    val key: String, val title: String, val reason: String,
    val editions: List<RelatedEdition>, val total: Int,
) {
    val kinds = editions.map { it.kind }.distinct()
    val sources = editions.mapNotNull { it.remote?.source }.distinct()
}

internal class RelatedEdition(val local: TodayEntry?, val remote: OnlineWork?) {
    val kind = local?.kind ?: requireNotNull(remote).kind
    val key = local?.let { "linked:" + it.key } ?: ("linked-remote:" + requireNotNull(remote).key)
}

private const val GROUP_LIMIT = 6
private const val MEMBER_LIMIT = 24
private const val NAME_LIMIT = 320

/** A key is only for removing the exact same catalogue entry. Neither an equal title
 * nor a third-party numeric ID is allowed to redirect a user's progress to a new edition. */
private data class CatalogueId(val kind: TodayKind, val owner: String, val id: String, val onlineOnly: Boolean = false)

private fun TodayEntry.catalogueId(): CatalogueId? = when (kind) {
    TodayKind.MANGA -> manga?.let { CatalogueId(kind, it.sourceId, it.id) }
    TodayKind.NOVEL -> novel?.let { CatalogueId(kind, it.sourceId, it.id) }
    TodayKind.ANIME -> anime?.let { CatalogueId(kind, "", it.subject.id) }
    TodayKind.GAME -> game?.let { CatalogueId(kind, it.onlineSource?.name.orEmpty(), it.id) }
}

private fun OnlineWork.catalogueId(): CatalogueId = when (this) {
    is OnlineWork.Comic -> CatalogueId(kind, manga.sourceId, manga.id)
    is OnlineWork.Book -> CatalogueId(kind, book.sourceId, book.id)
    is OnlineWork.Show -> CatalogueId(kind, "", subject.id)
    is OnlineWork.Game -> CatalogueId(kind, game.source.name, game.stageId)
}

private fun TodayEntry.acceptsOnlineEdition(work: OnlineWork): Boolean = when (work) {
    is OnlineWork.Comic -> manga?.sameTodayEdition(work.manga) == true &&
        chapter?.manga?.sameTodayEdition(work.manga) != false
    is OnlineWork.Book -> novel?.sameReadingEdition(work.book) == true &&
        novelPosition?.book?.sameReadingEdition(work.book) != false
    is OnlineWork.Show -> anime?.subject?.sameWorkEdition(work.subject) == true
    is OnlineWork.Game -> false // All installed editions, including hidden ones, must be considered together.
}

/** Resolve once off Main. The online list, related shelf and resume actions use
 * precisely the same evidence and never choose by the most recent checkpoint. */
internal class WorkProgress(entries: List<TodayEntry>, games: List<GalGame>, remote: List<OnlineWork>) {
    private val matches = buildMap<String, TodayEntry> {
        val records = mutableMapOf<CatalogueId, TodayEntry>()
        val visible = mutableMapOf<String, TodayEntry>()
        val duplicate = mutableSetOf<CatalogueId>()
        for (entry in entries) {
            if (!entry.eligible || entry.game?.hidden == true) continue
            val id = entry.catalogueId() ?: continue
            if (id.id.isBlank()) continue
            if (records.put(id, entry) != null) duplicate += id
            if (entry.game != null) visible[entry.game.id] = entry
        }
        for (row in remote) {
            val entry = if (row is OnlineWork.Game) {
                if (visible.isEmpty()) continue
                val match = row.game.visibleLibraryMatch(games) ?: continue
                val installed = visible[match.id] ?: continue
                val id = installed.catalogueId() ?: continue
                installed.takeIf { it.game == match && id !in duplicate }
            } else {
                val id = row.catalogueId()
                if (id in duplicate) continue
                records[id]?.takeIf { it.acceptsOnlineEdition(row) }
            }
            if (entry != null) put(row.key, entry)
        }
    }

    operator fun get(work: OnlineWork): TodayEntry? = matches[work.key]
}

private enum class Evidence { TITLE, ORIGINAL, ALIAS, ORIGINAL_WORK, SERIES, SEASON }
private data class WorkName(val display: String, val evidence: Evidence)

private class WorkMember(val id: CatalogueId, val local: TodayEntry?) {
    var remote: OnlineWork? = null
        private set
    val names = mutableListOf<WorkName>()
    var queryScore = 0

    fun attach(work: OnlineWork) {
        if (remote != null) return
        remote = work
    }

    fun collectNames() {
        fun name(text: String, evidence: Evidence) {
            if (text.length !in 1..NAME_LIMIT || "://" in text || text.any { it.isISOControl() }) return
            val label = text.trim()
            if (label.isNotEmpty() && names.none { it.display == label }) names += WorkName(label, evidence)
        }
        fun aliases(values: List<String>) {
            for (value in values.take(12)) name(value, Evidence.ALIAS)
        }
        fun bookAliases(book: NovelBook) {
            if (book.aliases.isEmpty()) return
            val identity = book.workIdentity
            for ((index, alias) in book.aliases.withIndex()) {
                if (identity.aliases[index] in identity.confirmedAliases) name(alias, Evidence.ALIAS)
            }
        }
        fun originals(manga: Manga) {
            for (source in manga.originals.take(4)) name(source.name, Evidence.ORIGINAL_WORK)
        }

        local?.let { name(it.title, Evidence.TITLE) }
        val item = remote
        if (item != null) name(item.title, if (local == null) Evidence.TITLE else Evidence.ALIAS)
        local?.anime?.subject?.let { name(it.originalTitle, Evidence.ORIGINAL) }
        if (item is OnlineWork.Show) name(item.subject.originalTitle, Evidence.ORIGINAL)
        if (id.kind == TodayKind.ANIME) {
            // Insert before weak aliases. A base title mentioned by a numbered season
            // is a series suggestion only, never a match for that edition's progress.
            names.filter { it.evidence <= Evidence.ORIGINAL }.forEach { primary ->
                animeWrittenSeriesName(primary.display)?.let { name(it, Evidence.SEASON) }
            }
        }
        local?.anime?.let { aliases(it.subject.aliases) }
        local?.anime?.nativeMetadata?.let {
            name(it.title, Evidence.ALIAS)
            name(it.originalTitle, Evidence.ALIAS)
            aliases(it.aliases)
        }
        local?.manga?.let { aliases(it.alternativeTitles) }
        local?.novel?.let(::bookAliases)
        local?.game?.let { aliases(it.aliases) }
        if (item is OnlineWork.Book) bookAliases(item.book) else if (item != null) aliases(item.aliases)
        if (item is OnlineWork.Game) {
            for (value in item.game.profile.titles.take(8)) name(value.name, Evidence.ALIAS)
        }
        local?.manga?.let(::originals)
        if (item is OnlineWork.Comic) originals(item.manga)
        if (item is OnlineWork.Game) {
            for (series in item.game.profile.series.take(4)) name(series.label, Evidence.SERIES)
        }
    }
}

private val genericNames = setOf(
    "未知", "未知作品", "不明", "暂无", "无题", "未命名", "原作", "原创", "系列", "番剧", "动漫", "动画",
    "漫画", "轻小说", "小说", "游戏", "同人", "剧场版", "合集", "unknown", "untitled", "null", "none",
    "anime", "manga", "novel", "lightnovel", "galgame", "game", "original", "series", "ova", "tv",
)

/** The numbered edition, subtitle, sequel symbols and decimal separators stay in the key.
 * Separators between titles are never stripped: each name is normalized independently. */
private fun titleKey(value: String): String {
    val text = value.lowercase()
    return buildString(text.length) {
        text.forEachIndexed { i, ch ->
            val fraction = ch in ".-" && text.getOrNull(i - 1)?.isDigit() == true &&
                text.getOrNull(i + 1)?.isDigit() == true
            if (ch.isLetterOrDigit() || ch in "≡∞×+!?★☆♪" || fraction) append(if (ch == '迴') '回' else ch)
        }
    }
}

/** Batch common Han variants off Main. The short-lived index belongs only to this visible snapshot. */
private suspend fun nameKeys(
    query: String, members: Collection<WorkMember>, previous: Map<String, String>,
): Map<String, String> {
    val keys = mutableMapOf<String, String>()
    val pending = mutableMapOf<String, String>()
    var size = 0
    fun flush() {
        if (pending.isEmpty()) return
        val lines = transliterate(pending.values.joinToString("\n"), "Traditional-Simplified").split('\n')
        pending.entries.forEachIndexed { index, (raw, normalized) ->
            keys[raw] = titleKey(if (lines.size == pending.size) lines[index] else normalized)
        }
        pending.clear()
        size = 0
    }
    fun add(value: String) {
        if (value in keys || value in pending) return
        previous[value]?.let { keys[value] = it; return }
        val normalized = normalizeNfkc(value)
        if (normalized.none { it in '\u3400'..'\u9fff' }) {
            keys[value] = titleKey(normalized)
        } else {
            pending[value] = normalized
            size += normalized.length
            if (size >= 2048 || pending.size >= 96) flush()
        }
    }
    add(query)
    for (member in members) {
        currentCoroutineContext().ensureActive()
        member.collectNames()
        for (name in member.names) add(name.display)
    }
    flush()
    return keys
}

private fun queryScore(key: String, query: String): Int = when {
    query.isEmpty() -> 0
    key == query -> 4
    key.startsWith(query) -> 3
    key.contains(query) -> 2
    else -> 0
}

private data class NameHit(val member: WorkMember, val name: WorkName)
private data class RelationGroup(
    val key: String, val hits: List<NameHit>, val relevance: Int, val evidence: Int, val kinds: Int,
    val latest: Long,
)

/** An abbreviated alias cannot contradict the displayed edition or explicitly numbered season. */
private fun NameHit.compatible(): Boolean {
    if (name.evidence != Evidence.ALIAS && name.evidence != Evidence.ORIGINAL) return true
    val title = member.local?.title ?: member.remote?.title ?: return false
    return !animeWorkTitlesConflict(listOf(title), listOf(name.display), requireMatchingEdition = true)
}

private fun relationGroup(key: String, matches: List<NameHit>, query: String): RelationGroup? {
    // Distinct authors may publish completely unrelated books under one title.
    // A third book with no byline cannot supply a bridge between them.
    val authors = matches.mapNotNullTo(mutableSetOf()) { hit ->
        val book = hit.member.local?.novel ?: (hit.member.remote as? OnlineWork.Book)?.book
        book?.workIdentity?.author?.takeIf { it.isNotBlank() }
    }
    val hits = if (authors.size <= 1) matches else matches.filterNot { it.member.id.kind == TodayKind.NOVEL }
    val kinds = hits.mapTo(mutableSetOf()) { it.member.id.kind }
    if (kinds.size < 2) return null
    val direct = hits.filter { it.name.evidence <= Evidence.ALIAS }
    if (hits.any { it.name.evidence == Evidence.SEASON } &&
        direct.none { it.member.id.kind != TodayKind.ANIME && it.name.evidence <= Evidence.ORIGINAL }) {
        // A weak season hit must not discard an otherwise valid title group.
        return relationGroup(key, hits.filterNot { it.name.evidence == Evidence.SEASON }, query)
    }
    val named = direct.mapTo(mutableSetOf()) { it.member.id.kind }
    // Two adaptations citing the same label are not evidence for one another. A named
    // work must be present. An alias-only match needs a nontrivial shared name.
    if (direct.isEmpty() || named.size == 1 && direct.none { it.name.evidence < Evidence.ALIAS }) return null
    if (key.length < 3 && key != query && direct.none { it.name.evidence == Evidence.TITLE }) return null
    val relevance = maxOf(queryScore(key, query), hits.maxOf { it.member.queryScore })
    val evidence = direct.groupBy { it.member.id.kind }.values.sumOf { matches ->
        4 - matches.minOf { it.name.evidence.ordinal }
    }
    return RelationGroup(key, hits, relevance, evidence, kinds.size, hits.maxOf { it.member.local?.lastAt ?: 0L })
}

private fun RelationGroup.forDisplay(): RelatedWorks {
    val ranked = hits.sortedWith(compareBy<NameHit> { it.name.evidence }
        .thenByDescending { it.member.local != null }.thenByDescending { it.member.queryScore }
        .thenByDescending { it.member.local?.lastAt ?: 0L })
    val seenKinds = mutableSetOf<TodayKind>()
    val (first, remaining) = ranked.partition { seenKinds.add(it.member.id.kind) }
    val members = (first + remaining).take(MEMBER_LIMIT)
        .sortedWith(compareBy<NameHit> { it.member.id.kind }
            .thenByDescending { it.member.local?.resume == true }
            .thenByDescending { it.member.local?.lastAt ?: 0L }
            .thenBy { it.name.evidence })
    val strongest = members.minBy { it.name.evidence }
    val reason = when (hits.maxOf { it.name.evidence }) {
        Evidence.TITLE -> "完整标题相符"
        Evidence.ORIGINAL -> "原名相符"
        Evidence.ALIAS -> "别名相符"
        Evidence.ORIGINAL_WORK -> "原作标签相符"
        Evidence.SERIES -> "系列名相符"
        Evidence.SEASON -> "系列名相符，分季保留进度"
    }
    return RelatedWorks(
        key = "works:$key", title = strongest.name.display, reason = "$reason · 可能相关",
        editions = members.map { RelatedEdition(it.member.local, it.member.remote) }, total = hits.size,
    )
}

/** Only the latest completed pass of this open query is retained. A cancelled
 * pass cannot mutate the index being used for the next provider response. */
internal class WorkRelations(
    val groups: List<RelatedWorks> = emptyList(),
    val names: Map<String, String> = emptyMap(),
)

/** A relation is a display suggestion, never a binding. Every row in a group must
 * carry the same complete name: an alias chain A↔B↔C cannot join A and C. */
internal suspend fun relatedWorks(
    query: String, online: List<OnlineWork>, local: List<TodayEntry>, progress: WorkProgress?,
    previousNames: Map<String, String>, pinned: String?,
): WorkRelations = withContext(Dispatchers.Default) {
    if (query.length > NAME_LIMIT) return@withContext WorkRelations()
    val members = linkedMapOf<CatalogueId, WorkMember>()
    for (entry in local) {
        if (!entry.eligible || entry.game?.hidden == true) continue
        val id = entry.catalogueId() ?: continue
        if (id.id.isNotBlank()) members.getOrPut(id) { WorkMember(id, entry) }
    }
    for (row in online) {
        // A known conflict (including a reused slug) leaves two independent results.
        val id = progress?.get(row)?.catalogueId() ?: row.catalogueId().copy(onlineOnly = true)
        if (id.id.isNotBlank()) members.getOrPut(id) { WorkMember(id, null) }.attach(row)
    }
    val firstKind = members.keys.firstOrNull()?.kind ?: return@withContext WorkRelations()
    if (members.keys.all { it.kind == firstKind }) return@withContext WorkRelations()

    val phrase = query.trim().replace('\n', ' ')
    val keys = nameKeys(phrase, members.values, previousNames)
    val term = keys.getValue(phrase)
    if (phrase.isNotEmpty() && term.isEmpty()) return@withContext WorkRelations()
    val firstHits = mutableMapOf<String, NameHit>()
    val shared = mutableMapOf<String, MutableList<NameHit>>()
    for (member in members.values) {
        currentCoroutineContext().ensureActive()
        val seen = mutableSetOf<String>()
        for (name in member.names) {
            val key = keys.getValue(name.display)
            if (key.isBlank() || key in genericNames || !seen.add(key)) continue
            if (key.length < 2 && (key != term || name.evidence != Evidence.TITLE)) continue
            if (!key.any(Char::isLetter) && (key != term || !key.any(Char::isDigit))) continue
            member.queryScore = maxOf(member.queryScore, queryScore(key, term))
            val hit = NameHit(member, name)
            val first = firstHits[key]
            if (first == null) firstHits[key] = hit
            else shared.getOrPut(key) { mutableListOf(first) }.add(hit)
        }
    }
    val candidates = shared.mapNotNull { (key, hits) ->
        currentCoroutineContext().ensureActive()
        if (hits.all { it.member.id.kind == hits.first().member.id.kind }) null
        else relationGroup(key, hits.filter { it.compatible() }, term)
    }
    // Pinyin can locate a group of already matched names. It is never evidence of a relation.
    val phonetic = if (isReadingPinyin(term)) {
        val unmatched = candidates.filter { it.relevance == 0 }
        val readings = readingPinyinIndex(unmatched.map { it.key })
        unmatched.indices.filter { "\n$term" in readings[it] }.mapTo(mutableSetOf()) { unmatched[it].key }
    } else emptySet()
    val groups = candidates.filter { group ->
        term.isEmpty() || group.relevance > 0 || group.key in phonetic || group.hits.any { it.member.remote != null }
    }.sortedWith(compareByDescending<RelationGroup> { if (it.key in phonetic) 1 else it.relevance }
        .thenByDescending { it.evidence }.thenByDescending { it.kinds }
        .thenByDescending { it.key == term }.thenByDescending { it.latest }.thenBy { it.key })
    // A provider returning a stronger alias for the same group must not replace
    // the group the reader just opened. This priority lasts only while expanded.
    val pinnedGroup = groups.firstOrNull { "works:" + it.key == pinned }
    val ordered = if (pinnedGroup == null) groups else listOf(pinnedGroup) + groups
    val used = mutableSetOf<CatalogueId>()
    val results = mutableListOf<RelatedWorks>()
    for (group in ordered) {
        currentCoroutineContext().ensureActive()
        if (group.hits.any { it.member.id in used }) continue
        results += group.forDisplay()
        group.hits.forEach { used += it.member.id }
        if (results.size == GROUP_LIMIT) break
    }
    WorkRelations(results, if (keys.size <= 16_384) keys else emptyMap())
}
