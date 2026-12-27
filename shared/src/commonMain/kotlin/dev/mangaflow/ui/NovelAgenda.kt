package dev.mangaflow.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.mangaflow.MangaViewModel
import dev.mangaflow.novel.MAX_NOVEL_NOTICES
import dev.mangaflow.novel.NOVEL_NOTICE_LIFETIME
import dev.mangaflow.novel.NovelBookKey
import dev.mangaflow.novel.NovelCheckpoint
import dev.mangaflow.novel.NovelFollowResult
import dev.mangaflow.novel.NovelLibraryState
import dev.mangaflow.novel.NovelReadingLocation
import dev.mangaflow.novel.NovelServices
import dev.mangaflow.novel.agendaIdentity
import dev.mangaflow.novel.location
import dev.mangaflow.novel.novelNoticeLabel
import dev.mangaflow.novel.paragraphPosition
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.applicationContext
import dev.mangaflow.platform.formatInstantMillis
import dev.mangaflow.platform.storage.preferences
import dev.mangaflow.platform.wallTimeMillis
import dev.mangaflow.ui.platform.localDateAt
import dev.mangaflow.ui.platform.localToday
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

private val novelAgendaWriter = Mutex()
private const val NOVEL_NOTICES = "chapter_changes"
private val legacyFingerprint = Regex("[a-f0-9]{64}")

// The old title-only journal has no trustworthy volume or chapter id. Keep
// those dates as links to the book, without guessing a chapter from its title.
private data class LegacyNotice(val book: String, val chapter: String, val at: Long, val label: String) {
    fun encode() = "$book|$chapter|$at|$label"
}

private suspend fun legacyNotices(
    context: PlatformContext, services: NovelServices,
): Map<String, List<LegacyNotice>> = withContext(Dispatchers.IO) {
    novelAgendaWriter.withLock {
        val snapshot = services.library.state.value
        if (snapshot.readUnavailable) return@withLock emptyMap()
        val storage = preferences(context, "novel_agenda_v1")
        val saved = storage.getStringSet(NOVEL_NOTICES, emptySet()).orEmpty()
        if (saved.isEmpty()) return@withLock emptyMap()
        val now = wallTimeMillis()
        val owners = snapshot.saved.filter { it.key in snapshot.following }.mapTo(mutableSetOf()) { it.agendaIdentity() }
        val journal = saved.mapNotNull { value ->
            val parts = value.split('|', limit = 4)
            if (parts.size != 4 || parts[0] !in owners || !legacyFingerprint.matches(parts[1])) return@mapNotNull null
            val at = parts[2].toLongOrNull()?.takeIf { it in 1L..253_402_300_799_999L &&
                now - it <= NOVEL_NOTICE_LIFETIME } ?: return@mapNotNull null
            LegacyNotice(parts[0], parts[1], at, parts[3].novelNoticeLabel())
        }.sortedBy { it.at }.distinctBy { it.book to it.chapter }.asReversed()
            .groupBy { it.book }.mapValues { it.value.take(MAX_NOVEL_NOTICES) }
        val retained = journal.values.flatten().mapTo(mutableSetOf()) { it.encode() }
        currentCoroutineContext().ensureActive()
        if (saved != retained && services.library.state.value === snapshot) {
            check(storage.edit().putStringSet(NOVEL_NOTICES, retained).commit())
        }
        journal
    }
}

private suspend fun novelAgendaSnapshot(
    services: NovelServices, owners: Map<NovelBookKey, String>, shelf: NovelLibraryState,
    checks: Map<NovelBookKey, NovelFollowResult>, legacy: Map<String, List<LegacyNotice>>,
): AgendaPart = withContext(Dispatchers.Default) {
    if (shelf.readUnavailable) return@withContext AgendaPart(message = "书架暂不可用", readFailed = true)
    val now = wallTimeMillis()
    val online = services.online.mapTo(mutableSetOf()) { it.id }
    val books = shelf.saved.filter { it.key in shelf.following && it.key in owners && it.sourceId in online }
    val allowed = books.mapTo(mutableSetOf()) { it.key }
    val errors = mutableMapOf<NovelBookKey, NovelFollowResult>()
    val events = mutableListOf<AgendaEvent>()
    val locations = buildSet<NovelReadingLocation> {
        for (book in books) shelf.followHistory[book.key]?.notices?.forEach {
            add(NovelReadingLocation(book.key, it.volumeId, it.chapterId))
        }
    }
    // An exact recent branch takes precedence over chapter history, just as
    // it does in the reader. Avoid indexing unrelated books and old chapters.
    val positions: Map<NovelReadingLocation, NovelCheckpoint> = if (locations.isEmpty()) emptyMap() else buildMap {
        for (point in shelf.chapterProgress) if (point.location in locations) put(point.location, point)
        for (point in shelf.progress) if (point.location in locations) put(point.location, point)
    }
    var remaining = 0
    var checked = 0
    var pending = 0
    var newest = 0L
    for (book in books) {
        currentCoroutineContext().ensureActive()
        val owner = owners.getValue(book.key)
        val check = checks[book.key]?.takeIf { it.observed === book }
        if (check?.checking == true) remaining++
        if (check?.problem != null) errors[book.key] = check
        val history = shelf.followHistory[book.key]
        if (history != null && history.latest.at <= now) {
            checked++
            newest = maxOf(newest, history.latest.at)
        }
        if (history?.notices.isNullOrEmpty() && legacy.isEmpty()) continue
        val id = book.agendaIdentity()
        val source = services.label(book.sourceId)
        val latestUnseen = history?.pendingNotice()
        var slots = MAX_NOVEL_NOTICES
        for (notice in history?.notices.orEmpty()) {
            if (now - notice.at !in 0L..NOVEL_NOTICE_LIFETIME) continue
            val point = positions[NovelReadingLocation(book.key, notice.volumeId, notice.chapterId)]
                ?.takeIf { it.book.remoteUuid.isBlank() || book.remoteUuid.isBlank() || it.book.remoteUuid == book.remoteUuid }
            val unseen = latestUnseen == notice
            if (unseen) pending++
            val status = when {
                point != null && notice.matches(point.chapter) -> "读到" + point.paragraphPosition()
                unseen -> "待查看"
                else -> "目录更新"
            }
            events += AgendaEvent(notice.eventKey(id), owner, localDateAt(notice.at),
                notice.volume + " · " + notice.title, AgendaType.UPDATE, "$source · $status · 本机发现")
            slots--
        }
        for (notice in legacy[id].orEmpty()) {
            if (slots <= 0) break
            if (notice.at > now) continue
            events += AgendaEvent("novel:$id:${notice.chapter}", owner, localDateAt(notice.at),
                notice.label, AgendaType.UPDATE, "$source · 旧版记录 · 查看目录")
            slots--
        }
    }
    val message = when {
        remaining > 0 -> "正在核对末卷 · 剩余 $remaining 部" + if (errors.isNotEmpty()) " · 失败 ${errors.size} 部" else ""
        errors.isNotEmpty() -> "${errors.size} 部待重试，已保留上次记录" +
            (errors.values.mapNotNull { it.problem }.distinct().singleOrNull()?.let { " · $it" } ?: "")
        books.isEmpty() -> null
        checked == 0 -> "首次检查记录末卷与末章，之后按本机发现日期提醒"
        else -> listOfNotNull("已核对 $checked/${books.size} 部", if (pending > 0) "$pending 部待查看" else null,
            "最近 " + formatInstantMillis(newest, "MM-dd HH:mm")).joinToString(" · ")
    }
    // Freeze the exact subset and failed attempts shown. A changed, hidden or
    // newly followed book can never enter this operation via a late callback.
    val refresh: (() -> Unit)? = if (books.isEmpty() || remaining > 0) null else ({
        services.refreshFollowing(shelf, errors.takeIf { it.isNotEmpty() }, allowed)
    })
    AgendaPart(events, books.size, remaining > 0, message, errors.size, refresh)
}

@Composable
internal fun rememberNovelAgenda(model: MangaViewModel, entries: List<TodayEntry>): AgendaPart {
    val owners = remember(entries) {
        buildMap<NovelBookKey, String> {
            for (entry in entries) {
                val book = entry.novel ?: continue
                if (entry.saved && entry.eligible) put(book.key, entry.key)
            }
        }
    }
    val context = applicationContext(LocalMangaContext.current)
    val day = localToday()
    var result by remember(context, model, owners, day) { mutableStateOf(readingAgenda("正在读取小说书架")) }
    var retry by remember(context, model, owners, day) { mutableIntStateOf(0) }
    LaunchedEffect(context, model, owners, day, retry) {
        if (retry > 0) result = result.copy(checking = true, reading = true,
            refresh = null, message = "正在重新读取追更记录")
        try {
            val services = withContext(Dispatchers.IO) { model.services.novels }
            services.library.awaitLoaded()
            val legacy = try {
                legacyNotices(context, services)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            combine(services.displayLibrary, services.following) { shelf, checks -> shelf to checks }
                .flowOn(Dispatchers.Default).conflate().collect { (shelf, checks) ->
                    val part = novelAgendaSnapshot(services, owners, shelf, checks, legacy.orEmpty())
                    result = if (legacy == null && !part.readFailed) part.copy(readFailed = true,
                        refresh = { retry++ }, message = "旧版记录未能读取，已保留新版追更") else part
                }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            result = result.copy(checking = false, reading = false, readFailed = true, refresh = { retry++ },
                message = "暂时无法读取本机追更记录")
        }
    }
    return result
}
