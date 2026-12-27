package dev.mangaflow.galgame

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.mangaflow.anime.sources.AnimeSourceStage
import dev.mangaflow.anime.sources.objects
import dev.mangaflow.json.JSONObject
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.ui.motion.MotionTextButton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive

private val kunWallCursor = Regex("cur_[A-Za-z0-9_-]{1,508}")
private const val KUN_WALL_MASK = "███"
private const val KUN_WALL_TEXT_LIMIT = 6_000

private enum class GalKungalWallKind(val token: String) { WORK("galgame"), RATING("galgame_rating") }

private data class GalKungalWall(val kind: GalKungalWallKind, val id: String) {
    fun original(comment: String? = null): String = when (kind) {
        GalKungalWallKind.WORK -> galKungalCommunitySite.newBuilder().addPathSegment("galgame").addPathSegment(id).apply {
            if (comment == null) addQueryParameter("tab", "comment")
            else addQueryParameter("comment", comment)
        }.build().toString()
        GalKungalWallKind.RATING -> galKungalReviewPage(id) + (comment?.let { "#rating-comment-$it" } ?: "")
    }
}

private data class GalKungalWallPost(
    val id: String,
    val threadRoot: String,
    val author: GalKungalAuthor?,
    val replyTo: String?,
    val date: String?,
    val likes: Int?,
    val preview: String,
    val revealed: String?,
)

private data class GalKungalWallPage(val posts: List<GalKungalWallPost>, val next: String?)

@Composable
internal fun GalKungalDiscussion(game: GalOnlineGame) {
    val workId = galKungalCommunityWorkId(game) ?: return
    var opened by remember(workId) { mutableStateOf(false) }
    MotionTextButton(onClick = { opened = !opened }) {
        Text(if (opened) "收起讨论" else "查看作品讨论（可能剧透）")
    }
    if (opened) GalKungalWallPanel(GalKungalWall(GalKungalWallKind.WORK, workId))
}

@Composable
internal fun GalKungalRatingReplies(ratingId: String) {
    if (!validKungalCommunityId(ratingId)) return
    GalKungalWallPanel(GalKungalWall(GalKungalWallKind.RATING, ratingId))
}

@Composable
private fun GalKungalWallPanel(wall: GalKungalWall) {
    val context = LocalMangaContext.current
    var posts by remember(wall) { mutableStateOf(emptyList<GalKungalWallPost>()) }
    var visited by remember(wall) { mutableStateOf(emptySet<String>()) }
    var requested by remember(wall) { mutableStateOf<String?>(null) }
    var next by remember(wall) { mutableStateOf<String?>(null) }
    var attempt by remember(wall) { mutableStateOf(0) }
    var loading by remember(wall) { mutableStateOf(true) }
    var issue by remember(wall) { mutableStateOf<GalCommunityIssue?>(null) }
    val foreground = LocalGalDetailReads.current
    LaunchedEffect(context, wall, requested, attempt, foreground) {
        if (!loading || !foreground) return@LaunchedEffect
        if (galOffline(context)) {
            issue = GalCommunityIssue("尚未联网读取本页讨论。", true)
            loading = false
            return@LaunchedEffect
        }
        val cursor = requested
        try {
            val result = withGalReadLimit(GalSource.KUNGAL) { loadKungalWall(context, wall, cursor) }
            ensureActive()
            posts = (posts + result.posts).distinctBy(GalKungalWallPost::id)
            if (cursor != null) visited = visited + cursor
            next = result.next?.takeUnless { it in visited }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            ensureActive()
            issue = GalCommunityIssue(galSourceFailure(failure), failure.galConnectionFailure())
        }
        loading = false
    }

    val groups = remember(posts) { posts.groupBy(GalKungalWallPost::threadRoot) }
    Column(Modifier.padding(start = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((root, thread) in groups) {
            key(root) {
                for (post in thread) key(post.id) { GalKungalWallRow(wall, post) }
                Spacer(Modifier.height(4.dp))
            }
        }
        val nextPage = next
        val problem = issue
        when {
            loading -> Text("正在读取讨论…", style = MaterialTheme.typography.bodySmall)
            problem != null -> GalKungalCommunityRetry(problem) {
                issue = null
                loading = true
                attempt++
            }
            nextPage != null -> MotionTextButton(onClick = { loading = true; requested = nextPage }) { Text("更多讨论") }
            posts.isEmpty() -> Text("暂无公开讨论。", style = MaterialTheme.typography.bodySmall)
        }
        if (!loading && (problem != null || wall.kind == GalKungalWallKind.WORK)) {
            GalKungalCommunityLink(wall.original(), "在鲲 Galgame 查看讨论")
        }
    }
}

@Composable
private fun GalKungalWallRow(wall: GalKungalWall, post: GalKungalWallPost) {
    val indent = if (post.threadRoot == post.id) 0.dp else 16.dp
    var showSpoiler by remember(wall, post.id, post.revealed) { mutableStateOf(false) }
    Column(Modifier.padding(start = indent), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (post.author == null) {
            Text("这条评论已删除。", style = MaterialTheme.typography.bodySmall)
        } else {
            val metadata = listOfNotNull(post.replyTo?.let { "回复 $it" }, post.date, post.likes?.takeIf { it > 0 }?.let { "$it 赞" })
            GalKungalAuthorLine(post.author, metadata.joinToString(" · "))
            val text = if (showSpoiler) post.revealed.orEmpty() else post.preview
            if (text.isNotEmpty()) Text(text, style = MaterialTheme.typography.bodyMedium)
            if (post.revealed != null) MotionTextButton(onClick = { showSpoiler = !showSpoiler }) {
                Text(if (showSpoiler) "隐藏剧透" else "显示剧透")
            }
            GalKungalCommunityLink(wall.original(post.id), "原站评论")
        }
    }
}

// Public wall comments carry their own subject and root IDs. This is the same endpoint the forum renders.
// https://github.com/KunMoe/kun-galgame-forum/tree/27bb9dc834ba21b03b0cc330fb0d6b0dfe5af38b/apps/api/internal/wall/apiv1
private suspend fun loadKungalWall(context: PlatformContext, wall: GalKungalWall, cursor: String?): GalKungalWallPage {
    if (wall.kind == GalKungalWallKind.WORK && cursor == null) {
        val work = galKungalCommunitySite.newBuilder().addPathSegments("api/v1/works").addPathSegment(wall.id)
            .addQueryParameter("include_nsfw", "false").build()
        readGalKungal(context, work, AnimeSourceStage.METADATA) { row ->
            check(row.optString("object") == "work" && row.optString("id") == wall.id && !row.optBoolean("is_nsfw", true))
        }
    }
    val url = galKungalCommunitySite.newBuilder().addPathSegments("api/v1/wall-comments")
        .addQueryParameter("subject_type", wall.kind.token).addQueryParameter("subject_id", wall.id)
        .addQueryParameter("limit", "20").apply { if (cursor != null) addQueryParameter("cursor", cursor) }.build()
    return readGalKungal(context, url, AnimeSourceStage.METADATA) { response ->
        check(response.optString("object") == "list")
        GalKungalWallPage(response.getJSONArray("items").objects().mapNotNull { parseKungalWallPost(it, wall) },
            response.optString("next_cursor").takeIf(kunWallCursor::matches))
    }
}

private fun parseKungalWallPost(row: JSONObject, wall: GalKungalWall): GalKungalWallPost? {
    if (row.optString("object") != "wall_comment" || row.optString("subject_type") != wall.kind.token ||
        row.optString("subject_id") != wall.id) return null
    val id = row.optString("id").takeIf(::validKungalCommunityId) ?: return null
    val state = row.optString("state")
    if (state !in setOf("visible", "deleted")) return null
    val root = row.optString("root_comment_id").takeIf(::validKungalCommunityId)
        ?: row.optString("parent_comment_id").takeIf(::validKungalCommunityId) ?: id
    if (state == "deleted") return GalKungalWallPost(id, root, null, null, null, null, "", null)
    val author = row.optJSONObject("author")?.let(::parseKungalCommunityAuthor) ?: return null
    val content = row.optJSONObject("content")?.takeIf { it.optString("object") == "document" } ?: return null
    val masked = wallPlainText(content, reveal = false)
    val revealed = if (KUN_WALL_MASK in masked) wallPlainText(content, reveal = true).takeUnless { it == masked } else null
    val replyTo = row.optJSONObject("addressee")?.let(::parseKungalCommunityAuthor)?.name
    return GalKungalWallPost(id, root, author, replyTo, kungalCommunityDate(row.optString("created_at")),
        row.optInt("like_count", -1).takeIf { it >= 0 }, masked, revealed)
}

// Plain text only. Links and media keep their labels; the original page renders the rich body.
private fun wallPlainText(content: JSONObject, reveal: Boolean): String = buildString {
    appendWallNode(content, reveal, depth = 0)
}.trim()

private fun StringBuilder.appendWallNode(node: JSONObject, reveal: Boolean, depth: Int) {
    if (length >= KUN_WALL_TEXT_LIMIT || depth >= 32) return
    val type = node.optString("object")
    val spoiler = type in setOf("spoiler", "inline_spoiler")
    if (spoiler && !reveal) {
        append(KUN_WALL_MASK)
        if (type == "spoiler") append('\n')
        return
    }
    val value = when (type) {
        "text", "code", "inline_code", "math", "inline_math" -> node.optString("value")
        "mention" -> node.optJSONObject("mentioned_user")?.let(::parseKungalCommunityAuthor)?.let { "@${it.name}" }
        "reply_reference" -> node.optInt("floor").takeIf { it > 0 }?.let { "#$it" }
        "break", "thematic_break" -> "\n"
        "image" -> node.optString("alt").trim().ifBlank { "[图片]" }
        "video" -> "[视频]"
        else -> null
    }
    if (value != null) append(value.take(KUN_WALL_TEXT_LIMIT - length))
    else node.optJSONArray("children")?.objects()?.forEach { appendWallNode(it, reveal, depth + 1) }
    if (type in kunWallBlockEnds && length < KUN_WALL_TEXT_LIMIT) append('\n')
}

private val kunWallBlockEnds = setOf("paragraph", "heading", "list_item", "table_row", "blockquote", "spoiler", "code", "math")
