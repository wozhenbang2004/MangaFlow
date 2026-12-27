package dev.mangaflow.novel

import dev.mangaflow.data.CopyMangaConfig
import dev.mangaflow.data.SourceException
import dev.mangaflow.experience.ExperiencePolicyStore
import dev.mangaflow.json.JSONException
import dev.mangaflow.json.JSONObject
import dev.mangaflow.net.HttpUrl.Companion.toHttpUrl
import dev.mangaflow.net.Request

internal data class NovelCommentPage(val items: List<NovelComment>, val hasMore: Boolean)

internal data class CopyNovelCloudEntry(
    val book: NovelBook,
    val readVolumeId: String = "",
    val readVolumeTitle: String = "",
)

internal fun copyNovelCommentLength(content: String): Int {
    val text = content.trim()
    return text.indices.count { index ->
        index == 0 || text[index] !in '\uDC00'..'\uDFFF' || text[index - 1] !in '\uD800'..'\uDBFF'
    }
}

private val copyNovelCommentId = Regex("[A-Za-z0-9_-]{1,160}")

/** A reply control uses the very same identifier rule as the public comment endpoint. */
internal fun isCopyNovelCommentId(id: String): Boolean = copyNovelCommentId.matches(id)

internal class NovelCopyCommunity(config: CopyMangaConfig = CopyMangaConfig(), policy: ExperiencePolicyStore? = null) {
    private val api = config.apiOrigin.toHttpUrl()
    private val website = config.websiteOrigin.trimEnd('/')
    private val http = NovelHttp("copy", policy)

    /** Public list and threaded replies documented by Kira 480ddf3; no account headers. */
    suspend fun comments(book: NovelBook, page: Int = 0, replyTo: String? = null): NovelCommentPage {
        require(book.sourceId == "copy" && bookUuid.matches(book.remoteUuid)) { "拷贝小说评论缺少作品标识。" }
        require(page in 0..1000 && (replyTo == null || isCopyNovelCommentId(replyTo))) { "拷贝小说评论页标识无效。" }
        val offset = PAGE_SIZE * page
        val url = api.newBuilder().addPathSegments("api/v3/bookcomments")
            .addQueryParameter("book_id", book.remoteUuid)
            .addQueryParameter("reply_id", replyTo.orEmpty())
            .addQueryParameter("limit", PAGE_SIZE.toString())
            .addQueryParameter("offset", offset.toString())
            .addQueryParameter("platform", "3")
            .build()
        val request = Request.Builder().url(url)
            .header("Accept", "application/json")
            .header("Origin", website)
            .header("Referer", "$website/")
            .header("sec-fetch-site", "same-site")
            .header("User-Agent", "COPY/3.1.1")
            .header("source", "copyApp")
            .header("platform", "3")
            .header("version", "3.1.1")
            .header("webp", "1")
            .build()
        val response = http.request(request, "拷贝小说评论", book.url, maximumBytes = 512L * 1024)
        val envelope = try { JSONObject(response.text) } catch (_: JSONException) { malformed() }
        val code = envelope.optInt("code", -1)
        if (code != 200) http.rejectCopy(url, code, response)
        val data = envelope.optJSONObject("results") ?: malformed()
        val rows = data.optJSONArray("list") ?: malformed()
        val total = data.optInt("total", -1)
        val size = rows.length()
        if (total < 0 || size > PAGE_SIZE ||
            (size > 0 && offset + size > total) ||
            (size < PAGE_SIZE && offset + size < total) ||
            (!data.isNull("offset") && data.optInt("offset", -1) != offset) ||
            (!data.isNull("limit") && data.optInt("limit", -1) != PAGE_SIZE)) malformed()
        val items = List(size) { index ->
            val row = rows.optJSONObject(index) ?: malformed()
            val id = row.optString("id").takeIf(::isCopyNovelCommentId) ?: malformed()
            val author = (row.opt("user_name") as? String)?.trim().orEmpty().ifEmpty { "未署名" }
            val text = (row.opt("comment") as? String)?.trim()?.takeIf(String::isNotEmpty) ?: malformed()
            NovelComment(
                id = id,
                author = author,
                text = text,
                created = row.optString("create_at"),
                replyCount = row.optInt("count").coerceAtLeast(0),
                parentId = row.optString("parent_id").takeIf(::isCopyNovelCommentId),
                parentAuthor = (row.opt("parent_user_name") as? String)?.trim().orEmpty(),
            )
        }
        if (items.map(NovelComment::id).distinct().size != items.size) malformed()
        return NovelCommentPage(items, offset + size < total)
    }

    private fun malformed(): Nothing = throw SourceException("拷贝小说评论返回的数据无法识别。")

    private companion object {
        const val PAGE_SIZE = 10
        val bookUuid = Regex("[0-9a-fA-F]{8}(?:-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}")
    }
}
