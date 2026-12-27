package dev.mangaflow.ui

import dev.mangaflow.anime.AnimeWatchStatus
import dev.mangaflow.galgame.GalPlayStatus
import dev.mangaflow.platform.wallTimeMillis
import dev.mangaflow.ui.platform.localToday
import dev.mangaflow.ui.platform.minusDays
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlin.random.Random

internal data class TodayPick(val entry: TodayEntry, val reason: String)

private val genericSignals = setOf(
    "其他", "其它", "未知", "暂无", "佚名", "作者不详", "未知作者", "不详", "未知分类", "unknown", "none",
    "完结", "已完结", "连载", "连载中", "漫画", "动画", "番剧", "小说", "轻小说", "游戏", "日漫", "tv",
)

internal fun String.interestLabel(): String? = trim().lowercase().takeIf { text ->
    text.length in 1..32 && text !in genericSignals && text.any(Char::isLetter) &&
        text.none { it.isISOControl() || it in "/\\:@<>?#" }
}

private data class InterestRow(
    val entry: TodayEntry,
    val titleKey: String,
    val authors: List<String>,
    val tags: List<String>,
)

// Duplicate editions are one signal. Never recommend a work on the strength of its own metadata.
private class Interest {
    private val weights = mutableMapOf<String, Int>()
    private var total = 0

    fun observe(title: String, weight: Int) {
        val previous = weights[title] ?: 0
        if (weight <= previous) return
        weights[title] = weight
        total += weight - previous
    }

    fun otherTitles(title: String): Int = total - (weights[title] ?: 0)
}

private data class RankedPick(
    val pick: TodayPick, val titleKey: String, val score: Int, val rotation: Int,
)

/**
 * All inputs belong to the visible catalogue. Never open a provider, inspect a private
 * collection or persist a second copy of someone's interests. A title match here only
 * suppresses repetitive artwork; it does not confer identity or a continuation target.
 */
internal suspend fun todayPicks(entries: List<TodayEntry>, preferences: PersonalPicks): List<TodayPick> = withContext(Dispatchers.Default) {
    if (entries.isEmpty()) return@withContext emptyList()
    val now = wallTimeMillis()
    val today = localToday()
    val zone = TimeZone.currentSystemDefault()
    val quietSince = today.minusDays(2).atStartOfDayIn(zone).toEpochMilliseconds()
    val recentSince = today.minusDays(30).atStartOfDayIn(zone).toEpochMilliseconds()
    val quiet = mutableSetOf<String>()
    val authors = mutableMapOf<String, Interest>()
    val tags = mutableMapOf<String, Interest>()
    val rows = mutableListOf<InterestRow>()
    for ((index, entry) in entries.withIndex()) {
        if (index % 64 == 0) currentCoroutineContext().ensureActive()
        if (entry.title.isBlank() || entry.game?.hidden == true || !entry.eligible || !entry.recommendable ||
            !preferences.enabled(entry.kind)) continue
        val key = entry.title.lowercase().filterNot(Char::isWhitespace)
        if (entry.lastAt >= quietSince) quiet += key
        if (entry.anime?.status == AnimeWatchStatus.DROPPED || entry.game?.playStatus == GalPlayStatus.DROPPED) continue
        val gameRating = entry.game?.personalScore ?: 0
        if (gameRating in 1..5) continue
        val interest = when {
            gameRating >= 8 -> 7
            entry.lastAt in recentSince..now -> 5
            entry.lastAt in 1L..now -> 3
            entry.saved -> 1
            else -> 0
        }
        val creators = (entry.manga?.authors ?: listOfNotNull(entry.novel?.author))
            .asSequence().mapNotNull { it.interestLabel() }.distinct().take(6).toList()
        val labels = entry.tags.asSequence().mapNotNull { it.interestLabel() }.distinct().take(12).toList()
        if (interest > 0) {
            for (label in creators) authors.getOrPut(label) { Interest() }.observe(key, interest)
            for (label in labels) tags.getOrPut(label) { Interest() }.observe(key, interest)
        }
        if (entry.saved || entry.resume || entry.game != null || entry.anime?.status == AnimeWatchStatus.WISH) {
            rows += InterestRow(entry, key, creators, labels)
        }
    }

    val ranked = mutableListOf<RankedPick>()
    val rotation = Random(today.toString().hashCode())
    for ((index, row) in rows.withIndex()) {
        if (index % 64 == 0) currentCoroutineContext().ensureActive()
        if (row.titleKey in quiet) continue
        val entry = row.entry
        val author = row.authors.maxByOrNull { authors[it]?.otherTitles(row.titleKey) ?: 0 }
        val authorAffinity = author?.let { authors[it]?.otherTitles(row.titleKey) } ?: 0
        val tag = row.tags.maxByOrNull { tags[it]?.otherTitles(row.titleKey) ?: 0 }
        val tagAffinity = tag?.let { tags[it]?.otherTitles(row.titleKey) } ?: 0
        val wished = entry.anime?.status == AnimeWatchStatus.WISH || entry.game?.playStatus == GalPlayStatus.WANT_TO_PLAY
        val affinity = authorAffinity.coerceIn(0, 10) * 2 + tagAffinity.coerceIn(0, 12)
        val returning = entry.resume || entry.kind == TodayKind.GAME && entry.lastAt in 1L..now
        val emphasis = when (preferences.focus) {
            PickFocus.BALANCED -> 0
            PickFocus.UNOPENED -> if (entry.lastAt <= 0L) 54 else 0
            PickFocus.RETURN -> if (returning) 54 else 0
            PickFocus.INTEREST -> if (affinity > 0) 22 + affinity else 0
        }
        val familiar = when {
            author != null && authorAffinity > 0 -> "同一作者 · $author"
            tag != null && tagAffinity > 0 -> "共同标签 · $tag"
            else -> null
        }
        val reason = when {
            preferences.focus == PickFocus.INTEREST && familiar != null -> familiar
            preferences.focus == PickFocus.UNOPENED && entry.lastAt <= 0L -> "本机暂无打开记录"
            preferences.focus == PickFocus.RETURN && returning -> if (entry.kind == TodayKind.GAME)
                "回到玩过的游戏" else "上次进度已保留"
            entry.updated -> "已有新内容"
            wished -> if (entry.kind == TodayKind.GAME) "标记过想玩" else "标记过想看"
            familiar != null -> familiar
            entry.resume -> "接着上次的进度"
            entry.kind == TodayKind.GAME -> if (entry.saved) "来自游戏收藏" else "来自游戏库"
            entry.saved -> when (entry.kind) {
                TodayKind.ANIME -> "来自追番列表"
                TodayKind.NOVEL -> "来自小说书架"
                else -> "来自漫画收藏"
            }
            else -> continue
        }
        val score = (if (entry.updated) 14 else 0) + (if (wished) 10 else 0) +
            (if (entry.lastAt <= 0) 6 else 0) + (if (entry.saved) 3 else 0) +
            affinity + emphasis
        ranked += RankedPick(TodayPick(entry, reason), row.titleKey, score, rotation.nextInt())
    }
    val ordered = ranked.sortedWith(compareByDescending<RankedPick> { it.score }.thenBy { it.rotation })
    val chosen = mutableListOf<TodayPick>()
    val titles = mutableSetOf<String>()
    val usedKinds = mutableSetOf<TodayKind>()
    val usedReasons = mutableSetOf<String>()
    // Give every available section a turn, then favor different reasons before filling the rest.
    for (pass in 0..2) {
        for ((index, item) in ordered.withIndex()) {
            if (index % 64 == 0) currentCoroutineContext().ensureActive()
            val pick = item.pick
            if (item.titleKey in titles || (pass == 0 && pick.entry.kind in usedKinds) ||
                (pass == 1 && pick.reason in usedReasons)) continue
            titles += item.titleKey
            usedKinds += pick.entry.kind
            usedReasons += pick.reason
            chosen += pick
            if (chosen.size == 48) return@withContext chosen
        }
    }
    chosen
}
