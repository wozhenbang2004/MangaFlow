package dev.mangaflow.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.mangaflow.MangaViewModel
import dev.mangaflow.data.hexString
import dev.mangaflow.novel.NovelBook
import dev.mangaflow.novel.NovelBookKey
import dev.mangaflow.novel.NovelFollowResult
import dev.mangaflow.novel.NovelLibraryState
import dev.mangaflow.novel.NovelServices
import dev.mangaflow.novel.homeResumeKey
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.applicationContext
import dev.mangaflow.platform.monotonicTimeMillis
import dev.mangaflow.platform.sha256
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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

private val novelAgendaWriter = Mutex()
private const val NOVEL_NOTICES = "chapter_changes"
private const val NOVEL_HISTORY_MS = 366L * 86_400_000

private data class NovelNotice(val book: String, val chapter: String, val at: Long, val label: String) {
    fun encode() = "$book|$chapter|$at|$label"
}

private fun String.novelAgendaHash() = sha256(encodeToByteArray()).hexString()

private fun NovelBook.agendaIdentity(): String =
    "${remoteUuid.length}:$remoteUuid${key.homeResumeKey()}".novelAgendaHash()

private fun String.chapterLabel() = trim().take(96).filterNot(Char::isISOControl)
    .takeUnless { it.isBlank() || "://" in it } ?: "最新章节有变化"

private fun decodeNovelNotice(value: String, now: Long): NovelNotice? {
    val fields = value.split('|', limit = 4)
    if (fields.size != 4 || fields[0].length != 64 || fields[1].length != 64) return null
    val at = fields[2].toLongOrNull()?.takeIf { it > 0L && now - it <= NOVEL_HISTORY_MS } ?: return null
    return NovelNotice(fields[0], fields[1], at, fields[3].chapterLabel())
}

private fun NovelServices.trackedBooks(snapshot: NovelLibraryState): List<NovelBook> =
    snapshot.saved.filter { it.key in snapshot.following && it.sourceId != local.id }

// refreshFollowing checks the whole shelf. Never silently widen a request from a
// restricted view, even if the shelf changed after the refresh button was drawn.
private fun NovelServices.canCheckAgenda(books: List<NovelBook>, owners: Map<NovelBookKey, String>): Boolean {
    val onlineIds = online.mapTo(mutableSetOf()) { it.id }
    return books.isNotEmpty() && books.all { it.key in owners && it.sourceId in onlineIds }
}

private fun NovelFollowResult.discoveredAt(now: Long, clock: Long): Long? {
    if (checking || problem != null || !updated) return null
    // The service's freshness clock is monotonic. Only its elapsed age can be
    // subtracted from the wall clock, and only a completed observation has an age.
    val elapsed = clock - (checkedAt ?: return null)
    return (now - elapsed).takeIf { elapsed in 0L..NOVEL_HISTORY_MS && it > 0L }
}

private suspend fun novelAgendaSnapshot(
    context: PlatformContext, services: NovelServices, owners: Map<NovelBookKey, String>,
): AgendaPart = withContext(Dispatchers.IO) {
    novelAgendaWriter.withLock {
        val shelf = services.library.state.value
        if (shelf.readUnavailable) return@withLock AgendaPart(message = "书架暂不可用", readFailed = true)
        val checks = services.following.value
        val books = services.trackedBooks(shelf)
        val complete = services.canCheckAgenda(books, owners)
        val now = wallTimeMillis()
        val clock = monotonicTimeMillis()
        val storage = preferences(context, "novel_agenda_v1")
        val saved = storage.getStringSet(NOVEL_NOTICES, emptySet()).orEmpty()
        val journal = saved.mapNotNull { decodeNovelNotice(it, now) }.groupBy { it.book }
        val retained = mutableSetOf<String>()
        val events = mutableListOf<AgendaEvent>()
        var tracking = 0
        var checking = false
        var failed = 0
        var checked = 0
        for (book in books) {
            currentCoroutineContext().ensureActive()
            val id = book.agendaIdentity()
            val owner = owners[book.key]
            if (owner == null) {
                journal[id]?.forEach { retained.add(it.encode()) }
                continue
            }
            tracking++
            val check = checks[book.key]?.takeIf { it.observed === book }
            if (check?.checking == true) checking = true
            if (check?.problem != null) failed++
            if (check?.checkedAt != null) checked++
            val history = journal[id].orEmpty().associateBy { it.chapter }.toMutableMap()
            val latest = book.latest.trim().takeIf { it.isNotEmpty() }?.novelAgendaHash()
            val discovered = check?.discoveredAt(now, clock)
            // No baseline alert. The existing follow service owns detection and
            // acknowledgement. Re-checks or acknowledgement never re-date a chapter.
            if (latest != null && discovered != null && latest !in history) {
                history[latest] = NovelNotice(id, latest, discovered, book.latest.chapterLabel())
            }
            val source = services.label(book.sourceId)
            for (notice in history.values.sortedByDescending { it.at }.take(32)) {
                val pending = check?.updated == true && latest == notice.chapter
                val status = if (pending) "本机检查发现 · 待查看" else "本机曾检查到变化"
                retained.add(notice.encode())
                // Clock rollback may temporarily hide a real observation. Keep its timestamp.
                if (notice.at > now) continue
                events += AgendaEvent("novel:$id:${notice.chapter}", owner, localDateAt(notice.at),
                    notice.label, AgendaType.UPDATE, "$source · $status")
            }
        }
        currentCoroutineContext().ensureActive()
        val changed = retained != saved && shelf === services.library.state.value &&
            checks === services.following.value
        val savedOk = !changed || storage.edit().putStringSet(NOVEL_NOTICES, retained).commit()
        val message = when {
            !savedOk -> "未能保存本机追更记录"
            checking -> "正在核对书架最新章"
            failed > 0 -> "仅重试失败的 $failed 部，保留已有记录"
            tracking == 0 -> null
            !complete -> "可见书源有变化，请在书架核对追更范围"
            checked == 0 -> "按本机发现日期记录最新章变化"
            else -> "已检查 $checked 部 · 以本机发现日期为准"
        }
        AgendaPart(events, tracking, checking, message, failed)
    }
}

private fun refreshNovelAgenda(
    model: MangaViewModel, context: PlatformContext, services: NovelServices, owners: Map<NovelBookKey, String>,
) {
    val current = services.library.state.value
    val books = services.trackedBooks(current)
    if (current.readUnavailable || !services.canCheckAgenda(books, owners) ||
        books.any { services.following.value[it.key]?.checking == true }) return
    val checks = services.following.value
    val retry = books.mapNotNull { book ->
        checks[book.key]?.takeIf { it.problem != null && it.observed === book }?.let { book.key to it }
    }.toMap()
    if (retry.isEmpty()) services.refreshFollowing(force = true)
    else services.refreshFollowing(retry = retry)
    // The shelf owns its checks. Finish recording this batch even when the
    // calendar closes while its requests are in flight. Never wait on later checks.
    val started = services.following.value
    val batch = books.mapNotNull { started[it.key]?.request }.toSet()
    model.services.scope.launch(Dispatchers.IO) {
        try {
            services.following.first { rows ->
                rows.values.none { row -> row.request != null && row.request in batch }
            }
            novelAgendaSnapshot(context, services, owners)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // The next foreground read can recover the live observations.
        }
    }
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
    LaunchedEffect(context, model, owners, day) {
        try {
            val services = withContext(Dispatchers.IO) { model.services.novels }
            services.library.awaitLoaded()
            combine(services.library.state, services.following) { _, _ -> Unit }.conflate().collect {
                val shelf = services.library.state.value
                val allowed = !shelf.readUnavailable && services.canCheckAgenda(services.trackedBooks(shelf), owners)
                val snapshot = try {
                    novelAgendaSnapshot(context, services, owners)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    AgendaPart(message = "未能读取本机追更记录，请检查存储空间", readFailed = true)
                }
                result = if (!allowed) snapshot else snapshot.copy(refresh = {
                    refreshNovelAgenda(model, context, services, owners)
                })
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            result = result.copy(checking = false, reading = false, readFailed = true, message = "暂时无法读取本机追更记录")
        }
    }
    return result
}
