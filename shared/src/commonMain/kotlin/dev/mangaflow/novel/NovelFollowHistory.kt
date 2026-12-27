package dev.mangaflow.novel

import dev.mangaflow.data.hexString
import dev.mangaflow.json.JSONArray
import dev.mangaflow.json.JSONObject
import dev.mangaflow.platform.sha256
import dev.mangaflow.platform.wallTimeMillis

internal const val NOVEL_NOTICE_LIFETIME = 366L * 86_400_000L
internal const val MAX_NOVEL_NOTICES = 32

private fun String.fingerprint() = sha256(encodeToByteArray()).hexString()

internal fun NovelBook.agendaIdentity(): String =
    "${remoteUuid.length}:$remoteUuid${key.homeResumeKey()}".fingerprint()

internal fun String.novelNoticeLabel() = trim().filterNot(Char::isISOControl).take(96)
    .trimEnd { it.isHighSurrogate() }.takeUnless { it.isBlank() || "://" in it } ?: "目录更新"

private fun String.checkedId() = also {
    require(it.length in 1..4096 && it.isNotBlank() && "://" !in it && it.none(Char::isISOControl))
}

/** Only the native volume and chapter can locate a notice. Never store a
 * chapter URL, its query parameters, credentials or any body text here. */
internal data class NovelNotice(
    val volumeId: String, val chapterId: String, private val address: String,
    val volume: String, val title: String, val at: Long,
) {
    private val suffix by lazy { "${volumeId.length}:$volumeId$chapterId".fingerprint() }
    fun eventKey(identity: String): String = "novel2:$identity:$suffix"

    fun sameChapter(other: NovelNotice) = volumeId == other.volumeId && chapterId == other.chapterId

    fun matches(chapter: NovelChapter) = !chapter.ambiguous && chapter.id == chapterId &&
        chapter.locator.fingerprint() == address

    fun encode() = JSONObject().put("v", volumeId).put("c", chapterId).put("address", address)
        .put("volume", volume).put("title", title).put("at", at)

    companion object {
        fun capture(volume: NovelVolume, row: NovelChapter, now: Long): NovelNotice {
            require(!row.ambiguous && row.title.isNotBlank() && row.locator.isNotBlank())
            return NovelNotice(volume.id.checkedId(), row.id.checkedId(), row.locator.fingerprint(),
                volume.title.novelNoticeLabel(), row.title.novelNoticeLabel(), now)
        }

        fun decode(row: JSONObject) = NovelNotice(
            row.getString("v").checkedId(), row.getString("c").checkedId(),
            row.getString("address").also { require(it.length == 64 && it.all { digit -> digit in "0123456789abcdef" }) },
            row.getString("volume").novelNoticeLabel(), row.getString("title").novelNoticeLabel(),
            row.getLong("at").also { require(it in 1L..253_402_300_799_999L) },
        )
    }
}

/** Device-only evidence, published atomically with the shelf. The first
 * complete directory establishes a baseline, never a release date. */
internal data class NovelFollowHistory(
    val latest: NovelNotice, val notices: List<NovelNotice> = emptyList(), val pending: Boolean = false,
) {
    // Reader checkpoints often rewrite the index. Reuse the unchanged JSON projection.
    val encoded by lazy {
        JSONObject().put("latest", latest.encode()).put("pending", pending)
            .put("notices", JSONArray(notices.map(NovelNotice::encode)))
    }

    fun pendingNotice() = if (!pending) null else notices.firstOrNull { it.sameChapter(latest) }

    fun resolve(book: NovelBook, event: String): NovelNotice? {
        val identity = book.agendaIdentity()
        val now = wallTimeMillis()
        return notices.singleOrNull { it.eventKey(identity) == event && now - it.at in 0L..NOVEL_NOTICE_LIFETIME }
    }
}

internal fun NovelNotice.locates(book: NovelBook, detail: NovelDetail, rows: List<NovelChapter>): Boolean =
    detail.book.sameReadingEdition(book) && (book.remoteUuid.isBlank() || detail.book.remoteUuid == book.remoteUuid) &&
        detail.volumes.count { it.id == volumeId } == 1 && rows.singleOrNull { it.id == chapterId }?.let(::matches) == true

internal fun NovelDetail.observeFollow(
    tail: NovelVolume, rows: List<NovelChapter>, previous: NovelFollowHistory?,
): NovelFollowHistory {
    require(volumes.lastOrNull() == tail && volumes.count { it.id == tail.id } == 1 && rows.isNotEmpty())
    val last = rows.last()
    require(rows.count { it.id == last.id } == 1)
    val now = wallTimeMillis()
    val next = NovelNotice.capture(tail, last, now)
    val old = previous?.latest ?: return NovelFollowHistory(next)
    val retained = previous.notices.filter { now - it.at <= NOVEL_NOTICE_LIFETIME }
    if (old.sameChapter(next)) {
        // A spelling correction or changed address is not a new chapter.
        return NovelFollowHistory(next, retained, previous.pending && retained.any { it.sameChapter(next) })
    }
    // A temporarily truncated response must not roll the baseline back. Only
    // a unique unchanged anchor establishes which subsequent rows are new.
    val first = if (old.volumeId == tail.id) {
        val index = rows.indexOfFirst { it.id == old.chapterId }
        require(index >= 0 && index == rows.indexOfLast { it.id == old.chapterId } && old.matches(rows[index]))
        index + 1
    } else {
        // The new volume may reuse ids and titles. Only its tail is evidence
        // here. Do not infer dates for its other chapters or fetch more volumes.
        require(volumes.singleOrNull { it.id == old.volumeId } != null)
        rows.lastIndex
    }
    val seen = retained.filter { it.volumeId == tail.id }.mapTo(mutableSetOf()) { it.chapterId }
    val pending = next.chapterId !in seen
    // directoryChapters already collapsed duplicate links and marked conflicting
    // ids. Skip those rows without suppressing other independently verified ones.
    val arrivals = buildList<NovelNotice> {
        for (index in rows.lastIndex downTo first) {
            val row = rows[index]
            if (row.ambiguous || !seen.add(row.id)) continue
            val notice = if (index == rows.lastIndex) next else
                runCatching { NovelNotice.capture(tail, row, now) }.getOrNull() ?: continue
            add(notice)
            if (size == MAX_NOVEL_NOTICES) break
        }
    }
    return NovelFollowHistory(next, (arrivals + retained).take(MAX_NOVEL_NOTICES), pending)
}

internal fun NovelLibraryState.readFollowHistory(rows: JSONArray?): Map<NovelBookKey, NovelFollowHistory> {
    if (rows == null || following.isEmpty()) return emptyMap()
    val now = wallTimeMillis()
    return buildMap {
        for (index in 0 until rows.length()) {
            // Optional local calendar data must never make the shelf or downloads unreadable.
            val item = rows.optJSONObject(index) ?: continue
            val key = NovelBookKey(item.optString("source"), item.optString("id"))
            if (key !in following || key in this || key.sourceId == "local_novel") continue
            val history = runCatching {
                val data = item.getJSONObject("record")
                val latest = NovelNotice.decode(data.getJSONObject("latest"))
                val changes = data.getJSONArray("notices")
                require(changes.length() <= MAX_NOVEL_NOTICES)
                val notices = List(changes.length()) { NovelNotice.decode(changes.getJSONObject(it)) }
                    .filter { now - it.at <= NOVEL_NOTICE_LIFETIME }
                    .sortedBy { it.at }.distinctBy { it.volumeId to it.chapterId }.sortedByDescending { it.at }
                NovelFollowHistory(latest, notices, data.optBoolean("pending") && notices.any { it.sameChapter(latest) })
            }.getOrNull() ?: continue
            put(key, history)
        }
    }
}
