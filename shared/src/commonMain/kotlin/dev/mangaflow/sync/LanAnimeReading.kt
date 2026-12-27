package dev.mangaflow.sync

import dev.mangaflow.anime.AnimeDetail
import dev.mangaflow.anime.AnimeEpisode
import dev.mangaflow.anime.AnimeEpisodeKind
import dev.mangaflow.anime.AnimeLibraryEntry
import dev.mangaflow.anime.AnimeLibraryState
import dev.mangaflow.anime.AnimeSubject
import dev.mangaflow.anime.AnimeWatchProgress
import dev.mangaflow.anime.AnimeWatchStatus
import dev.mangaflow.anime.animeBangumiReferenceId
import dev.mangaflow.anime.cloud.CLOUD_SOURCE
import dev.mangaflow.anime.cloud.CloudPreference
import dev.mangaflow.json.JSONArray
import dev.mangaflow.json.JSONObject

// A native-only subject depends on a local source URL. Never transfer those URLs to reconstruct it.
internal val animeLanSources = setOf("bangumi", "douban", "preference")
private const val PREFERENCES = "preference:cloud"
private val digest = Regex("[0-9a-f]{64}")

internal sealed interface LanAnimeValue {
    data class Library(val status: AnimeWatchStatus, val followed: Boolean) : LanAnimeValue
    data class Position(val position: Long, val duration: Long, val completed: Boolean,
        val number: Double?, val kind: AnimeEpisodeKind?, val cloud: Boolean) : LanAnimeValue
    data class Mapping(val digest: String) : LanAnimeValue
    data class Preference(val settings: CloudPreference) : LanAnimeValue
}

private fun validTitle(value: String, limit: Int): Boolean = value.length <= limit &&
    value.none { it.code < 32 } && "://" !in value && !value.startsWith('/')

internal fun validAnimeBook(book: LanReadingBook): Boolean {
    if (book.sourceId != book.id.substringBefore(':') || book.sourceMangaId.isNotEmpty() ||
        book.sourceName.isNotEmpty() || book.title.isBlank() || !validTitle(book.title, 256)) return false
    return when (book.sourceId) {
        "preference" -> book.id == PREFERENCES
        "bangumi" -> animeBangumiReferenceId(book.id) != null
        "douban" -> book.id.substringAfter(':').toLongOrNull()?.let { it > 0L && book.id == "douban:$it" } == true
        else -> false
    }
}

private fun validEpisode(work: String, episode: String): Boolean = when {
    work.startsWith("bangumi:") -> animeBangumiReferenceId(episode) != null
    work.startsWith("douban:") -> episode.startsWith("$work:episode:") && digest.matches(episode.removePrefix("$work:episode:"))
    else -> false
}

/** Douban episode hashes can depend on the source that first supplied the local catalogue. */
internal fun animeEpisodesJson(episodes: List<AnimeEpisode>) = JSONArray(episodes.map {
    JSONObject().put("id", it.id).put("title", it.title).put("number", it.number)
        .put("kind", it.kind.name).put("local", it.numberInSubject)
})

internal fun readAnimeEpisodes(row: JSONObject): List<AnimeEpisode> {
    val episodes = row.optJSONArray("episodes") ?: return emptyList()
    val id = row.getString("id")
    require(id.startsWith("douban:")) { "仅豆瓣本地目录需要携带剧集身份。" }
    return (0 until episodes.length()).map { index ->
        val value = episodes.getJSONObject(index)
        val episode = AnimeEpisode(value.getString("id"), id, value.getString("title"),
            value.getDouble("number"), AnimeEpisodeKind.valueOf(value.getString("kind")),
            numberInSubject = if (value.isNull("local")) null else value.getDouble("local"))
        require(validEpisode(id, episode.id) && validTitle(episode.title, 160) &&
            episode.number.isFinite() && episode.numberInSubject?.isFinite() != false) { "同步选集无效。" }
        episode
    }.also { require(it.distinctBy(AnimeEpisode::id).size == it.size) { "同步选集存在重复。" } }
}

internal fun validAnimeItem(value: LanReadingItem): Boolean {
    if (value.at < 0L || value.workId.length !in 1..64 || !validTitle(value.chapterTitle, 160)) return false
    val data = value.animeValue
    if (value.kind == LanReadingKind.ANIME_PREFERENCE) {
        if (value.workId != PREFERENCES || data !is LanAnimeValue.Preference || value.chapterId.isNotEmpty()) return false
        val p = data.settings
        return p.accountId.isEmpty() && listOf(p.codec, p.release, p.subtitle).all { validTitle(it, 80) }
    }
    if (value.workId == PREFERENCES) return false
    if (value.kind == LanReadingKind.ANIME_LIBRARY)
        return data is LanAnimeValue.Library && value.chapterId.isEmpty()
    if (!validEpisode(value.workId, value.chapterId)) return false
    return when (value.kind) {
        LanReadingKind.ANIME_POSITION -> data is LanAnimeValue.Position && data.position >= 0L &&
            data.duration >= 0L && data.number?.isFinite() != false
        LanReadingKind.ANIME_MAPPING -> data is LanAnimeValue.Mapping && digest.matches(data.digest)
        LanReadingKind.ANIME_WATCHED, LanReadingKind.ANIME_RECENT -> data == null
        else -> false
    }
}

internal fun encodeCloudPreference(value: CloudPreference): JSONObject = JSONObject()
    .put("codec", value.codec).put("subtitle", value.subtitle).put("release", value.release).put("fast", value.fast)

internal fun decodeCloudPreference(row: JSONObject): CloudPreference = CloudPreference(codec = row.optString("codec"),
    subtitle = row.optString("subtitle"), release = row.optString("release"), fast = row.optBoolean("fast"))

internal fun animeItemJson(item: LanReadingItem): JSONObject = JSONObject()
    .put("kind", item.kind.name).put("work", item.workId).put("episode", item.chapterId)
    .put("title", item.chapterTitle).put("at", item.at).apply {
        when (val data = item.animeValue) {
            is LanAnimeValue.Library -> put("status", data.status.name).put("followed", data.followed)
            is LanAnimeValue.Position -> put("position", data.position).put("duration", data.duration)
                .put("completed", data.completed).put("number", data.number).put("episodeKind", data.kind?.name)
                .put("cloud", data.cloud)
            is LanAnimeValue.Mapping -> put("fileKey", data.digest)
            is LanAnimeValue.Preference -> put("preferences", encodeCloudPreference(data.settings))
            null -> Unit
        }
    }

internal fun readAnimeItem(row: JSONObject, kind: LanReadingKind): LanReadingItem {
    val data = when (kind) {
        LanReadingKind.ANIME_LIBRARY -> LanAnimeValue.Library(AnimeWatchStatus.valueOf(row.getString("status")),
            row.getBoolean("followed"))
        LanReadingKind.ANIME_POSITION -> LanAnimeValue.Position(row.getLong("position"), row.getLong("duration"),
            row.getBoolean("completed"), if (row.isNull("number")) null else row.getDouble("number"),
            row.optString("episodeKind", null)?.let { AnimeEpisodeKind.valueOf(it) }, row.getBoolean("cloud"))
        LanReadingKind.ANIME_MAPPING -> LanAnimeValue.Mapping(row.getString("fileKey"))
        LanReadingKind.ANIME_PREFERENCE -> LanAnimeValue.Preference(decodeCloudPreference(row.getJSONObject("preferences")))
        else -> null
    }
    return LanReadingItem(kind, row.getString("work"), row.getString("episode"), row.getString("title"),
        at = row.getLong("at"), animeValue = data).also {
        require(validAnimeItem(it)) { "番剧观看位置或作品关联无效。" }
    }
}

internal fun captureAnimeReading(state: AnimeLibraryState, revision: Long, ledger: String?): LanLibrarySnapshot {
    val books = linkedMapOf<String, LanReadingBook>()
    val items = linkedMapOf<String, LanReadingItem>()
    fun add(item: LanReadingItem) {
        if (validAnimeItem(item)) items[item.key] = item
    }
    for ((id, entry) in state.entries) {
        val catalogue = if (id.startsWith("douban:") && !state.confirmedCloudMappings[id].isNullOrEmpty())
            entry.catalogDetail?.episodes.orEmpty().map { episode ->
                val title = episode.title.take(160).takeIf { validTitle(it, 160) }.orEmpty()
                AnimeEpisode(episode.id, id, title, episode.number, episode.kind,
                    numberInSubject = episode.numberInSubject?.takeIf { it.isFinite() })
            } else emptyList()
        val book = LanReadingBook(id, entry.subject.title.take(256), id.substringBefore(':'), "",
            anime = true, animeEpisodes = catalogue)
        if (!validAnimeBook(book)) continue
        books[id] = book
        if (entry.followed || entry.status != AnimeWatchStatus.WATCHING)
            add(LanReadingItem(LanReadingKind.ANIME_LIBRARY, id, at = entry.updatedAt,
                animeValue = LanAnimeValue.Library(entry.status, entry.followed)))
        for (episode in entry.completedEpisodeIds)
            add(LanReadingItem(LanReadingKind.ANIME_WATCHED, id, episode, at = entry.updatedAt))
        for ((episode, key) in state.confirmedCloudMappings[id].orEmpty())
            add(LanReadingItem(LanReadingKind.ANIME_MAPPING, id, episode, animeValue = LanAnimeValue.Mapping(key)))
    }
    for (progress in state.progress.values + state.legacyResumeOffsets.values) {
        val id = progress.subjectId
        if (id !in books || progress.updatedAt <= (state.clearedHistoryAt[id] ?: -1L)) continue
        val label = progress.episodeTitle.take(160).takeIf { validTitle(it, 160) }.orEmpty()
        val item = LanReadingItem(LanReadingKind.ANIME_POSITION, id, progress.episodeId, label, at = progress.updatedAt,
            animeValue = LanAnimeValue.Position(progress.positionMs, progress.durationMs, progress.completed,
                progress.episodeNumber, progress.episodeKind, progress.sourceId == CLOUD_SOURCE))
        add(item)
        val recent = state.entries[id]?.resume
        if (recent?.episodeId == progress.episodeId && item.key in items)
            add(LanReadingItem(LanReadingKind.ANIME_RECENT, id, progress.episodeId, label, at = recent.updatedAt))
    }
    val preference = state.cloudPreference.copy(accountId = "")
    if (preference != CloudPreference()) {
        books[PREFERENCES] = LanReadingBook(PREFERENCES, "网盘播放偏好", "preference", "", anime = true)
        add(LanReadingItem(LanReadingKind.ANIME_PREFERENCE, PREFERENCES, animeValue = LanAnimeValue.Preference(preference)))
    }
    return LanLibrarySnapshot(revision, books, items, ledger)
}

/** Update the same library consumed by the player. Never replace device-local source or playback settings. */
internal fun projectAnimeReading(
    state: AnimeLibraryState, previous: LanLibrarySnapshot, books: Map<String, LanReadingBook>,
    next: Map<String, LanReadingItem>,
): AnimeLibraryState {
    require(next.all { (key, item) -> key == item.key && item.kind.anime && item.allowed(books, animeLanSources) })
    val changed = (previous.items.keys + next.keys).filter { key ->
        val before = previous.items[key]
        val incoming = next[key]
        if (before == null || incoming == null || incoming.kind.recent) before != incoming
        else !incoming.sameContent(before)
    }
    if (changed.isEmpty()) return state
    val entries = state.entries.toMutableMap()
    val positions = state.progress.toMutableMap()
    val mappings = state.confirmedCloudMappings.toMutableMap()
    val cleared = state.clearedHistoryAt.toMutableMap()
    val handoffs = state.handoffVersions.toMutableMap()
    fun invalidate(subject: String, episode: String) {
        val key = subject to episode
        handoffs[key] = (handoffs[key] ?: 0L) + 1L
    }
    var preference = state.cloudPreference
    var undo = state.undo
    val modified = changed.groupBy { (next[it] ?: previous.items.getValue(it)).workId }
    for ((id, keys) in modified) {
        if (id == PREFERENCES) {
            val remote = next[keys.single()]?.animeValue as? LanAnimeValue.Preference
            preference = (remote?.settings ?: CloudPreference()).copy(accountId = preference.accountId)
            continue
        }
        val book = books.getValue(id)
        val entry = entries[id] ?: AnimeLibraryEntry(AnimeSubject(id, book.title,
            externalIds = mapOf(book.sourceId to id.substringAfter(':'))))
        var followed = entry.followed
        var status = entry.status
        var recent = entry.resume?.episodeId
        var recentTime: Long? = null
        val removedEpisodes = mutableSetOf<String>()
        var updated = entry.updatedAt
        val watched = entry.completedEpisodeIds.toMutableSet()
        val confirmed = mappings[id].orEmpty().toMutableMap()
        for (key in keys) {
            val incoming = next[key]
            val identity = incoming ?: previous.items.getValue(key)
            val episode = identity.chapterId
            if (incoming != null) updated = maxOf(updated, incoming.at)
            when (identity.kind) {
                LanReadingKind.ANIME_LIBRARY -> {
                    val value = incoming?.animeValue as? LanAnimeValue.Library
                    followed = value?.followed == true
                    status = value?.status ?: AnimeWatchStatus.WATCHING
                }
                LanReadingKind.ANIME_WATCHED -> if (incoming == null) watched.remove(episode) else watched.add(episode)
                LanReadingKind.ANIME_RECENT -> {
                    recent = incoming?.chapterId
                    recentTime = incoming?.at
                }
                LanReadingKind.ANIME_POSITION -> {
                    val old = positions[episode]
                    require(old == null || old.subjectId == id) { "两部番的剧集身份冲突，请核对来源。" }
                    // A translated title alone is not a new playhead. Retain this device's
                    // verified stream or offline file, without sending that identity to a peer.
                    if (old != null && incoming != null && incoming.animeValue == previous.items[key]?.animeValue) {
                        positions[episode] = old.copy(episodeTitle = incoming.chapterTitle)
                        continue
                    }
                    invalidate(id, episode)
                    if (incoming == null) {
                        removedEpisodes += episode
                        positions.remove(episode)
                    } else {
                        val data = incoming.animeValue as LanAnimeValue.Position
                        val timestamp = incoming.at
                        if (timestamp <= (cleared[id] ?: -1L)) {
                            cleared.remove(id)
                            invalidate(id, "")
                        }
                        positions[episode] = AnimeWatchProgress(episodeId = episode, assetId = "",
                            sourceId = if (data.cloud) CLOUD_SOURCE else "", positionMs = data.position,
                            durationMs = data.duration, updatedAt = timestamp, completed = data.completed,
                            subjectId = id, episodeTitle = incoming.chapterTitle, episodeNumber = data.number,
                            episodeKind = data.kind)
                    }
                }
                LanReadingKind.ANIME_MAPPING -> if (incoming == null) confirmed.remove(episode)
                    else confirmed[episode] = (incoming.animeValue as LanAnimeValue.Mapping).digest
                else -> error("未知的番剧记录类型。")
            }
        }
        if (confirmed.isEmpty()) mappings.remove(id) else mappings[id] = confirmed
        val linked = recent?.let { episode ->
            positions[episode]?.also { require(it.subjectId == id || it.subjectId.isBlank() && entry.resume?.episodeId == episode) {
                "续播位置与番剧不符。"
            } } ?: entry.resume?.takeIf { it.episodeId == episode && episode !in state.progress &&
                episode !in removedEpisodes }
        }
        // POSITION ignores a timestamp-only change. RECENT owns ordering, so a stationary pause
        // on another device must not be published back as a new local edit on the next exchange.
        val stamp = recentTime
        val resume = if (linked != null && stamp != null && stamp > linked.updatedAt) {
            linked.copy(updatedAt = stamp).also { if (it.episodeId in positions) positions[it.episodeId] = it }
        } else linked
        if (resume?.episodeId != entry.resume?.episodeId || resume?.updatedAt != entry.resume?.updatedAt)
            invalidate(id, "")
        val semanticChange = followed != entry.followed || status != entry.status || watched != entry.completedEpisodeIds
        if (semanticChange && undo?.subjectId == id) undo = null
        val initialCatalog = if (entry.catalogDetail == null && confirmed.isNotEmpty() &&
            book.animeEpisodes.any { it.id in confirmed }) AnimeDetail(entry.subject, book.animeEpisodes) else entry.catalogDetail
        entries[id] = entry.copy(followed = followed, status = status, completedEpisodeIds = watched, resume = resume,
            catalogDetail = initialCatalog, updatedAt = updated, revision = if (semanticChange) entry.revision + 1L else entry.revision)
    }
    return state.copy(entries = entries, progress = positions, cloudPreference = preference, undo = undo,
        clearedHistoryAt = cleared, confirmedCloudMappings = mappings, handoffVersions = handoffs)
}

private fun animeClock(milliseconds: Long): String {
    val total = milliseconds / 1_000L
    val minutes = total / 60L
    val hours = if (minutes >= 60L) "${minutes / 60L}:" else ""
    return hours + (minutes % 60L).toString().padStart(2, '0') + ":" + (total % 60L).toString().padStart(2, '0')
}

internal fun animePositionName(value: LanReadingItem): String {
    val title = value.chapterTitle.ifBlank { "剧集 ${value.chapterId.takeLast(8)}" }
    return when (val data = value.animeValue) {
        is LanAnimeValue.Library -> (if (data.followed) "已追番 · " else "未追番 · ") + when (data.status) {
            AnimeWatchStatus.WISH -> "想看"
            AnimeWatchStatus.WATCHING -> "在看"
            AnimeWatchStatus.COMPLETED -> "看完"
            AnimeWatchStatus.ON_HOLD -> "搁置"
            AnimeWatchStatus.DROPPED -> "弃番"
        }
        is LanAnimeValue.Position -> {
            val episode = data.number?.takeIf { it > 0.0 && data.kind == AnimeEpisodeKind.MAIN }?.let { number ->
                val printed = if (number % 1.0 == 0.0) number.toLong().toString() else number.toString()
                "第 $printed 集"
            }
            val label = value.chapterTitle.ifBlank { episode ?: title }
            val duration = if (data.duration > 0L) " / " + animeClock(data.duration) else ""
            listOfNotNull(label, animeClock(data.position) + duration, "已看完".takeIf { data.completed },
                "网盘".takeIf { data.cloud }).joinToString(" · ")
        }
        is LanAnimeValue.Mapping -> "$title · 文件 ${data.digest.take(8)}"
        is LanAnimeValue.Preference -> listOf(data.settings.release, data.settings.codec, data.settings.subtitle,
            if (data.settings.fast) "快速播放" else "画质优先").filter(String::isNotBlank).joinToString(" · ")
        null -> if (value.kind == LanReadingKind.ANIME_WATCHED) "$title · 已看" else title
    }
}
