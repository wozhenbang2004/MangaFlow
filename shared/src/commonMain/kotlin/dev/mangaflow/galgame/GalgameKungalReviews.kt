package dev.mangaflow.galgame

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import dev.mangaflow.anime.sources.AnimeSourceStage
import dev.mangaflow.anime.sources.animePublicUrl
import dev.mangaflow.anime.sources.objects
import dev.mangaflow.data.reviewAvatar
import dev.mangaflow.data.reviewPlainText
import dev.mangaflow.json.JSONObject
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.ui.RecoveryHint
import dev.mangaflow.ui.motion.MotionOutlinedButton
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.platform.PlatformNotices
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive

internal val galKungalCommunitySite = animePublicUrl("https://www.kungal.com/")
private val kunReviewDate = Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}")
private const val KUN_RATING_PAGE_SIZE = 20
private const val KUN_RATING_MAX_PAGE = 10_000 / KUN_RATING_PAGE_SIZE
private val kunCommunityAvatarHosts = setOf("image.kungal.iloveren.link")

internal data class GalKungalAuthor(val name: String, val avatar: String?)

private enum class GalKungalReviewOrder(val title: String, val token: String) {
    NEWEST("最新", "created_desc"),
    VIEWS("最多浏览", "view_desc"),
    HIGHEST("高分优先", "overall_desc"),
    LOWEST("低分优先", "overall_asc"),
}

private data class GalKungalReview(
    val id: String,
    val author: GalKungalAuthor,
    val rawScore: Int,
    val state: String?,
    val recommend: String?,
    val day: String?,
    val likes: Int?,
    val replies: Int?,
    val preview: String?,
    val fullText: String?,
    val spoiler: Boolean,
    val aspects: List<Pair<String, Int>>,
)

private data class GalKungalReviewPage(val items: List<GalKungalReview>, val hasMore: Boolean)

internal fun galKungalCommunityWorkId(game: GalOnlineGame): String? {
    if (game.source != GalSource.KUNGAL) return null
    return galKungalWorkPageId(game.pageUrl)?.takeIf { game.key == "kungal:$it" }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GalKungalReviews(game: GalOnlineGame) {
    val workId = galKungalCommunityWorkId(game) ?: return
    val context = LocalMangaContext.current
    var order by rememberSaveable(workId) { mutableStateOf(GalKungalReviewOrder.NEWEST) }
    var noSpoilers by rememberSaveable(workId) { mutableStateOf(false) }
    var page by remember(workId, order, noSpoilers) { mutableStateOf(1) }
    var attempt by remember(workId, order, noSpoilers) { mutableStateOf(0) }
    var rows by remember(workId, order, noSpoilers) { mutableStateOf(emptyList<GalKungalReview>()) }
    var more by remember(workId, order, noSpoilers) { mutableStateOf(false) }
    var loading by remember(workId, order, noSpoilers) { mutableStateOf(true) }
    var issue by remember(workId, order, noSpoilers) { mutableStateOf<GalCommunityIssue?>(null) }
    val foreground = galInForeground()
    LaunchedEffect(context, workId, order, noSpoilers, page, attempt, foreground) {
        if (!loading || !foreground) return@LaunchedEffect
        if (galOffline(context)) {
            issue = GalCommunityIssue("尚未联网读取本页评价。", true)
            loading = false
            return@LaunchedEffect
        }
        try {
            val result = withGalReadLimit(GalSource.KUNGAL) {
                loadGalKungalReviews(context, workId, order, noSpoilers, page)
            }
            ensureActive()
            rows = (rows + result.items).distinctBy(GalKungalReview::id)
            more = result.hasMore
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            ensureActive()
            issue = GalCommunityIssue(galSourceFailure(failure), failure.galConnectionFailure())
        }
        loading = false
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("鲲 Galgame 玩家评价", style = MaterialTheme.typography.titleMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            for (sort in GalKungalReviewOrder.entries) {
                if (order == sort) MotionOutlinedButton(onClick = { order = sort }) { Text(sort.title) }
                else MotionTextButton(onClick = { order = sort }) { Text(sort.title) }
            }
            val toggle = { noSpoilers = !noSpoilers }
            if (noSpoilers) MotionOutlinedButton(onClick = toggle) { Text("仅无剧透") }
            else MotionTextButton(onClick = toggle) { Text("仅无剧透") }
        }
        rows.forEach { review ->
            key(workId, review.id) {
                GalKungalReviewRow(review)
                Spacer(Modifier.height(4.dp))
            }
        }
        val problem = issue
        when {
            loading -> Text("正在读取评价…", style = MaterialTheme.typography.bodySmall)
            problem != null -> GalKungalCommunityRetry(problem) {
                issue = null
                loading = true
                attempt++
            }
            more -> MotionTextButton(onClick = { loading = true; page++ }) { Text("更多评价") }
            rows.isEmpty() -> Text("暂无符合条件的评价。", style = MaterialTheme.typography.bodySmall)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GalKungalReviewRow(review: GalKungalReview) {
    var showSpoiler by remember(review.id, review.fullText) { mutableStateOf(false) }
    var showAspects by remember(review.id) { mutableStateOf(false) }
    var showReplies by remember(review.id) { mutableStateOf(false) }
    val metadata = listOfNotNull("${review.rawScore}/10", review.recommend, review.state, review.day,
        review.likes?.takeIf { it > 0 }?.let { "$it 赞" }).joinToString(" · ")
    GalKungalAuthorLine(review.author, metadata)
    val text = if (showSpoiler) review.fullText else review.preview
    text?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (review.spoiler && review.fullText != null) MotionTextButton(onClick = { showSpoiler = !showSpoiler }) {
            Text(if (showSpoiler) "隐藏剧透" else "显示剧透")
        }
        if (review.aspects.isNotEmpty()) MotionTextButton(onClick = { showAspects = !showAspects }) {
            Text(if (showAspects) "收起分项" else "分项评分")
        }
        if (review.replies != null && review.replies > 0) MotionTextButton(onClick = { showReplies = !showReplies }) {
            Text(if (showReplies) "收起回复" else "${review.replies} 条回复（可能剧透）")
        }
        GalKungalCommunityLink(galKungalReviewPage(review.id), "原站评价", "${review.author.name} 的评价")
    }
    if (showAspects) Text(review.aspects.joinToString(" · ") { (name, score) -> "$name $score/10" },
        style = MaterialTheme.typography.bodySmall)
    if (showReplies) GalKungalRatingReplies(review.id)
}

internal fun galKungalReviewPage(id: String): String = galKungalCommunitySite.newBuilder()
    .addPathSegment("galgame-rating").addPathSegment(id).build().toString()

@Composable
internal fun GalKungalAuthorLine(author: GalKungalAuthor, metadata: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (author.avatar != null) {
            AsyncImage(model = author.avatar, contentDescription = null, contentScale = ContentScale.Crop,
                modifier = Modifier.size(28.dp).clip(CircleShape))
        } else Box(Modifier.size(28.dp).background(MaterialTheme.colorScheme.secondaryContainer, CircleShape),
            contentAlignment = Alignment.Center) {
            Text(author.name.take(1), color = MaterialTheme.colorScheme.onSecondaryContainer,
                style = MaterialTheme.typography.labelMedium)
        }
        Column {
            Text(author.name, style = MaterialTheme.typography.titleSmall)
            if (metadata.isNotBlank()) Text(metadata, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
internal fun GalKungalCommunityLink(url: String, label: String, title: String = label) {
    val openWebsite = LocalGalWebsiteOpener.current
    MotionTextButton(onClick = {
        if (!openWebsite(url, title)) PlatformNotices.show("无法打开鲲 Galgame 原站页面。")
    }) { Text(label) }
}

internal data class GalCommunityIssue(val message: String, val connection: Boolean)

@Composable
internal fun GalKungalCommunityRetry(problem: GalCommunityIssue, onRetry: () -> Unit) {
    val offline = rememberGalOffline(LocalMangaContext.current)
    val pause = rememberGalSourceLimits(touchGalSessionChanges.value)[GalSource.KUNGAL]
    Text(problem.message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
    if (pause != null && pause.label !in problem.message) Text(pause.label, style = MaterialTheme.typography.bodySmall)
    RecoveryHint(active = offline || problem.connection)
    MotionTextButton(onClick = onRetry, enabled = !offline && pause == null) { Text("重试") }
}

// The list preserves the site's raw score and exact total; a page can be sparse after moderation filters.
// https://github.com/KunMoe/kun-galgame-forum/tree/27bb9dc834ba21b03b0cc330fb0d6b0dfe5af38b/apps/api/internal/galgame/ratingapiv1
private suspend fun loadGalKungalReviews(
    context: PlatformContext,
    workId: String,
    order: GalKungalReviewOrder,
    noSpoilers: Boolean,
    page: Int,
): GalKungalReviewPage {
    val url = galKungalCommunitySite.newBuilder().addPathSegments("api/v1/ratings")
        .addQueryParameter("work_id", workId).addQueryParameter("include_nsfw", "false")
        .addQueryParameter("sort", order.token).addQueryParameter("page", page.toString())
        .addQueryParameter("limit", KUN_RATING_PAGE_SIZE.toString()).apply {
            if (noSpoilers) addQueryParameter("spoiler_level", "none")
        }.build()
    return readGalKungal(context, url, AnimeSourceStage.METADATA) { response ->
        check(response.optString("object") == "list")
        val records = response.getJSONArray("items")
        val total = response.optInt("total", -1)
        val relation = response.optString("total_relation")
        check(total >= 0 && relation in setOf("eq", "gte"))
        val more = page < KUN_RATING_MAX_PAGE &&
            (page * KUN_RATING_PAGE_SIZE < total || relation == "gte" && records.length() >= KUN_RATING_PAGE_SIZE)
        GalKungalReviewPage(records.objects().mapNotNull { parseKungalReview(it, workId, noSpoilers) }, more)
    }
}

private fun parseKungalReview(row: JSONObject, workId: String, noSpoilers: Boolean): GalKungalReview? {
    if (row.optString("object") != "rating") return null
    val work = row.optJSONObject("work") ?: return null
    if (work.optString("object") != "work" || work.optString("id") != workId || work.optBoolean("is_nsfw", true)) return null
    val id = row.optString("id").takeIf(::validKungalCommunityId) ?: return null
    val author = row.optJSONObject("author")?.let(::parseKungalCommunityAuthor) ?: return null
    val score = row.optInt("overall").takeIf { it in 1..10 } ?: return null
    val level = row.optString("spoiler_level")
    val inlineSpoiler = row.optBoolean("has_short_summary_spoiler")
    val spoiler = level != "none" || inlineSpoiler
    if (noSpoilers && spoiler) return null
    val preview = row.optString("short_summary_text").trim().take(4_000).takeIf {
        it.isNotEmpty() && (level == "none" && !inlineSpoiler || inlineSpoiler && "███" in it && level in setOf("none", "portion"))
    }
    val fullText = if (spoiler) row.optString("short_summary_html").take(24_000).takeIf(String::isNotBlank)
        ?.let(::reviewPlainText)?.take(4_000)?.takeIf(String::isNotBlank) else null
    val aspects = row.optJSONObject("aspect_scores")
    return GalKungalReview(id, author, score, kunPlayStatus[row.optString("play_status")],
        kunRecommend[row.optString("recommend")], kungalCommunityDate(row.optString("created_at")),
        row.optInt("like_count", -1).takeIf { it >= 0 }, row.optInt("comment_count", -1).takeIf { it >= 0 },
        preview, fullText, spoiler, kunRatingAspects.mapNotNull { (name, label) ->
            aspects?.optInt(name)?.takeIf { it in 1..10 }?.let { label to it }
        })
}

internal fun validKungalCommunityId(value: String): Boolean = value.length in 1..19 &&
    value.toLongOrNull()?.let { it > 0 && it.toString() == value } == true

internal fun parseKungalCommunityAuthor(author: JSONObject): GalKungalAuthor? {
    if (author.optString("object") != "user" || !validKungalCommunityId(author.optString("id"))) return null
    val name = author.optString("name").trim().take(64).ifBlank { "已注销用户" }
    val avatar = author.optJSONObject("avatar")?.optString("url")?.let { reviewAvatar(it, kunCommunityAvatarHosts) }
        ?.takeIf(String::isNotEmpty)
    return GalKungalAuthor(name, avatar)
}

internal fun kungalCommunityDate(value: String): String? = value.take(10).takeIf(kunReviewDate::matches)

private val kunPlayStatus = mapOf("wish" to "想玩", "doing" to "游玩中", "done_one_route" to "单线通关",
    "done_main" to "主线通关", "done_all" to "全线通关", "done" to "玩过", "on_hold" to "搁置", "dropped" to "弃坑")
private val kunRecommend = mapOf("strong_yes" to "强烈推荐", "yes" to "推荐", "neutral" to "中立",
    "no" to "不推荐", "strong_no" to "强烈不推荐")
private val kunRatingAspects = listOf("art" to "美术", "story" to "剧情", "music" to "音乐", "character" to "角色",
    "route" to "路线", "system" to "系统", "voice" to "配音", "replay_value" to "重玩")
