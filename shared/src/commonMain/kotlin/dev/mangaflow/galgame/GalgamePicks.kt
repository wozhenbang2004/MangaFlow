package dev.mangaflow.galgame

import dev.mangaflow.platform.wallTimeMillis
import dev.mangaflow.ui.todayVisible
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

internal data class GalPick(val game: GalGame, val reason: String, val group: GalCatalogGroup? = null)

private data class RankedGame(val pick: GalPick, val points: Int)

// Equality of titles can suppress a duplicate, never associate a library entry, its data or its play action.
private fun GalGame.pickKeys() = buildList {
    add("id:$id")
    onlinePage?.let { add("page:${it.trimEnd('/')}") }
    catalogReference?.let { add("page:${it.page.trimEnd('/')}") }
    normalizedGalVndbId(vndbId)?.let { add("vn:$it") }
    bangumiId?.takeIf { it > 0 }?.let { add("bgm:$it") }
    for (name in listOf(title) + aliases) {
        val key = name.lowercase().filter(Char::isLetterOrDigit)
        if (key.length >= 2) add("name:$key")
    }
}

private val genericTopics = setOf("其他", "未知", "galgame", "gal", "游戏", "视觉小说", "visual novel", "unknown")

private fun List<String>.topics() = asSequence().map { it.trim() }.filter {
    it.length in 1..48 && it.lowercase() !in genericTopics && it.none { ch -> ch.isISOControl() || ch == '/' || ch == '\\' }
}.distinctBy { it.lowercase() }.take(12).toList()

private fun GalOnlineGame.topics(): List<String> {
    val named = if (profile.tags.isNotEmpty()) profile.tags.filterNot { it.spoiler }.map { it.name } else info.tags
    return named.topics()
}

private fun GalOnlineGame.lowRating(): Boolean {
    fun low(value: Double, scale: Int?) = scale != null && scale > 0 && value.isFinite() &&
        value in 0.0..scale.toDouble() && value < scale * .6
    return info.ratings.any { low(it.value, it.scale) } || profile.scores.any { low(it.value, it.scale) }
}

/** A separate, opt-in projection. Only loaded, in-scope catalogue rows may contribute.
 * Nothing is submitted, persisted or written back to the catalogue's order. */
internal suspend fun gamePicks(
    items: List<GalGame>, running: Set<String>, hidden: Set<String>, authorized: Boolean,
    catalog: List<GalCatalogGroup>,
): List<GalPick> = withContext(Dispatchers.Default) {
    val now = wallTimeMillis()
    val excluded = mutableSetOf<String>()
    val owned = mutableSetOf<String>()
    val sample = catalog.take(96)
    for (group in sample) if (group.origins.any { it.lowRating() }) {
        for (origin in group.origins) excluded.addAll(origin.asGame().pickKeys())
    }
    val candidates = mutableListOf<GalGame>()
    for ((i, game) in items.withIndex()) {
        if (i % 64 == 0) currentCoroutineContext().ensureActive()
        val keys = game.pickKeys()
        owned.addAll(keys)
        if (!game.todayVisible(hidden, authorized) || (game.personalScore ?: 10) < 6 ||
            game.playStatus == GalPlayStatus.DROPPED || game.playStatus == GalPlayStatus.PAUSED) {
            excluded.addAll(keys)
        } else candidates += game
    }
    // Don't let a favourite flag give a game credit for matching itself. Library candidates
    // use only signals from played titles. The catalogue may also learn from the wish list.
    val playedTopics = mutableMapOf<String, Int>()
    val catalogTopics = mutableMapOf<String, Int>()
    fun MutableMap<String, Int>.observe(tags: List<String>, points: Int) {
        for (tag in tags) {
            val key = tag.lowercase()
            this[key] = maxOf(this[key] ?: 0, points)
        }
    }
    fun Map<String, Int>.best(tags: List<String>): Pair<String, Int>? {
        val tag = tags.maxByOrNull { this[it.lowercase()] ?: 0 } ?: return null
        return tag to (this[tag.lowercase()] ?: return null)
    }
    val unplayed = mutableListOf<GalGame>()
    for ((i, game) in candidates.withIndex()) {
        if (i % 64 == 0) currentCoroutineContext().ensureActive()
        if (game.pickKeys().any(excluded::contains)) continue
        val touched = game.lastOpenedAt in 1L..now || game.playDays.values.any { it > 0L }
        val weight = when {
            (game.personalScore ?: 0) >= 8 -> 8
            game.playDays.values.any { it >= 60 * 60_000L } -> 6
            game.lastOpenedAt in (now - 30L * 86_400_000L)..now -> 5
            touched -> 3
            game.favorite || game.playStatus == GalPlayStatus.WANT_TO_PLAY -> 2
            else -> 0
        }
        if (weight > 0) {
            val tags = game.customTags.topics()
            if (touched) playedTopics.observe(tags, weight)
            catalogTopics.observe(tags, weight)
        }
        if (!touched && game.lastOpenedAt == 0L && game.lastRequestAt == 0L && game.playtimeMillis == 0L &&
            game.id !in running && (game.playStatus == GalPlayStatus.WANT_TO_PLAY || game.playStatus == GalPlayStatus.UNMARKED))
            unplayed += game
    }
    val local = unplayed.mapNotNull { game ->
        val tag = playedTopics.best(game.customTags.topics())
        val wished = game.playStatus == GalPlayStatus.WANT_TO_PLAY
        val reason = when {
            wished -> "在你的想玩清单中"
            game.favorite -> "已收藏，尚无游玩记录"
            tag != null -> "玩过同标签作品"
            game.hasGalLaunchTarget() -> "本机已关联，尚无游玩记录"
            else -> return@mapNotNull null
        }
        val score = (if (wished) 12 else 0) + (if (game.favorite) 7 else 0) + (tag?.second ?: 0)
        RankedGame(GalPick(game, reason + (tag?.let { " · ${it.first}" } ?: "")), score)
    }.sortedWith(compareByDescending<RankedGame> { it.points }.thenByDescending { it.pick.game.addedAt })
    val remote = if (catalogTopics.isEmpty()) emptyList() else sample.mapNotNull { group ->
        if (group.origins.any { it.source.name in hidden || it.source == GalSource.TOUCHGAL && !authorized ||
                it.asGame().pickKeys().any { key -> key in owned || key in excluded } }) return@mapNotNull null
        val tag = catalogTopics.best(group.origins.flatMap { it.topics() }) ?: return@mapNotNull null
        RankedGame(GalPick(group.stageGame(), "与你的游戏标签相同 · ${tag.first}", group), tag.second)
    }.sortedByDescending { it.points }
    val picks = mutableListOf<GalPick>()
    val seen = mutableSetOf<String>()
    fun accept(row: RankedGame?) {
        if (row == null) return
        val keys = row.pick.game.pickKeys()
        if (keys.none(seen::contains)) {
            seen.addAll(keys)
            picks += row.pick
        }
    }
    for (index in 0 until maxOf(local.size, remote.size)) {
        accept(local.getOrNull(index))
        accept(remote.getOrNull(index))
        if (picks.size >= 24) break
    }
    picks.take(24)
}
