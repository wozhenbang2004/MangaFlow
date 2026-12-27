package dev.mangaflow.galgame

import dev.mangaflow.ui.MangaFormField
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import dev.mangaflow.ui.ActionMenuEntry
import dev.mangaflow.ui.CollectionTabs
import dev.mangaflow.ui.DiscoveryHeading
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Icon
import dev.mangaflow.ui.motion.MotionIconButton
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import androidx.compose.foundation.shape.RoundedCornerShape
import dev.mangaflow.ui.RecoveryHint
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.mangaflow.anime.sources.AnimeSourceStage
import dev.mangaflow.anime.sources.animePublicUrl
import dev.mangaflow.anime.sources.objects
import dev.mangaflow.anime.sources.text
import dev.mangaflow.json.JSONObject
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.formatDecimal
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.MotionTextButton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private const val RANKINGS_PAGE_SIZE = 20
private val nextMoeRankingsUrl = animePublicUrl("https://api.nextmoe.dev/v2/catalog/rankings")
private val rankSourceKeys = listOf("consensus", "vndb", "bangumi", "dlsite", "erogamescape", "nextmoe", "howlongtobeat")
private val rankingYearText = Regex("[0-9]{4}(?:-[0-9]{4})?")

private enum class GalRankMetric(val token: String, val title: String) {
    LOWER("lower", "90% 区间下界"), UPPER("upper", "90% 区间上界"), MEAN("mean", "模型估计"),
    MEDIAN("median", "模型中位数"), NATIVE("native", "原始评分"), PERCENTILE("percentile", "百分位"),
    SPREAD("spread", "评分离散度"), VOTES("votes", "投票数"), SOURCES("sources", "评分来源数"), DIVERGENCE("divergence", "跨站分歧"),
}

private fun rankMetrics(source: String): List<GalRankMetric> = if (source == "consensus") {
    listOf(GalRankMetric.LOWER, GalRankMetric.MEAN, GalRankMetric.UPPER, GalRankMetric.PERCENTILE,
        GalRankMetric.VOTES, GalRankMetric.SOURCES, GalRankMetric.DIVERGENCE)
} else {
    listOf(GalRankMetric.NATIVE, GalRankMetric.MEAN, GalRankMetric.LOWER, GalRankMetric.UPPER,
        GalRankMetric.MEDIAN, GalRankMetric.PERCENTILE, GalRankMetric.VOTES, GalRankMetric.SPREAD)
}

private data class GalRankQuery(
    val source: String, val metric: GalRankMetric, val ascending: Boolean, val year: String, val minVotes: Int,
)

private data class GalRankRequest(val cursor: String? = null, val revision: Int = 0)
private data class GalRankVote(val source: String, val score: Double, val votes: Long, val scale: Double?)
private data class GalRankConsensus(val score: Double, val sources: Long, val votes: Long)
private data class GalRankWork(
    val game: GalOnlineGame, val rank: Long, val value: Double, val sources: List<GalRankVote>, val consensus: GalRankConsensus?,
)
private data class GalRankPage(
    val model: String, val unit: String, val scale: Double?, val rows: List<GalRankWork>, val nextCursor: String?,
    val usedCursors: Set<String> = emptySet(),
)

private data class GalRankSnapshot(val query: GalRankQuery, val page: GalRankPage) : GalToolPage

// https://developer.nextmoe.dev/docs/v2/listCatalogRankings
private suspend fun loadGalNextMoeRankPage(context: PlatformContext, query: GalRankQuery, cursor: String?): GalRankPage {
    val order = if (query.ascending) "asc" else "desc"
    val url = nextMoeRankingsUrl.newBuilder()
        .addQueryParameter("by", query.source).addQueryParameter("metric", query.metric.token)
        .addQueryParameter("scope", "vn").addQueryParameter("order", order)
        .addQueryParameter("nsfw", "false").addQueryParameter("content_limit", "sfw")
        .addQueryParameter("include", "titles,refs,companies")
        .addQueryParameter("limit", RANKINGS_PAGE_SIZE.toString()).apply {
            if (cursor != null) addQueryParameter("cursor", cursor)
            if (query.year.isNotEmpty()) addQueryParameter("year", query.year)
            if (query.minVotes > 0) addQueryParameter("min_votes", query.minVotes.toString())
        }.build()
    return withGalCatalogHttp(context, NEXT_MOE_SOURCE) { http ->
        val response = http.json(url, AnimeSourceStage.CATALOG)
        withContext(Dispatchers.Default) {
            check(response.text("object") == "list" && response.text("by") == query.source &&
                response.text("metric") == query.metric.token && response.text("scope") == "vn" &&
                response.text("direction") == order) { "未萌返回了其他榜单。" }
            val unit = response.text("unit").takeIf { it in setOf("deviation", "percentile", "native", "votes", "count", "points") }
                ?: error("未萌没有返回榜单的分值单位。")
            val model = response.optJSONObject("model")?.takeIf { it.text("object") == "rating_model" }
                ?: error("未萌没有返回榜单模型。")
            val modelId = model.text("id").takeIf { it.isNotEmpty() && it.length <= 20 && it.all { char -> char in '0'..'9' } }
                ?: error("未萌没有返回有效的榜单模型编号。")
            val scales = model.optJSONArray("sources")?.objects().orEmpty().mapNotNull { source ->
                val key = source.text("source").takeIf { it.isNotEmpty() && it in rankSourceKeys } ?: return@mapNotNull null
                val scale = source.optDouble("scale_max").takeIf { it.isFinite() && it > 0 } ?: return@mapNotNull null
                key to scale
            }.toMap()
            val items = response.optJSONArray("items") ?: error("未萌没有返回排行作品。")
            val rows = items.objects()
            check(rows.size == items.length() && rows.size <= RANKINGS_PAGE_SIZE) { "未萌返回了无效排行列表。" }
            val entries = rows.mapNotNull { rankWork(it, scales) }
            check(entries.zipWithNext().all { (left, right) -> left.rank < right.rank }) { "未萌返回了异常的排行顺序。" }
            GalRankPage(modelId, unit, scales[query.source], entries, nextMoePageCursor(response, cursor))
        }
    }
}

private fun rankWork(row: JSONObject, scales: Map<String, Double>): GalRankWork? {
    check(row.text("object") == "ranking_entry") { "未萌返回了无效排行条目。" }
    val rank = row.optLong("rank", -1L).takeIf { it > 0 } ?: error("未萌没有返回有效名次。")
    val value = row.optDouble("value").takeIf { it.isFinite() && it >= 0.0 } ?: error("未萌没有返回有效榜单分值。")
    val rawWork = row.optJSONObject("work") ?: error("未萌没有返回排行作品身份。")
    val game = parseNextMoeWork(rawWork) ?: return null
    val sources = row.optJSONArray("per_source")?.objects().orEmpty().mapNotNull { info ->
        val origin = info.text("source").takeIf { it in rankSourceKeys && it != "consensus" } ?: return@mapNotNull null
        val scale = scales[origin]
        val score = info.optDouble("score").takeIf { it.isFinite() && it >= 0.0 && (scale == null || it <= scale) }
            ?: return@mapNotNull null
        val votes = info.optLong("vote_count", -1L).takeIf { it >= 0 } ?: return@mapNotNull null
        GalRankVote(origin, score, votes, scale)
    }.distinctBy(GalRankVote::source)
    val model = row.optJSONObject("consensus")
    val score = model?.optDouble("score")?.takeIf { it.isFinite() && it in 0.0..100.0 }
    val votes = model?.optLong("vote_count", -1L)?.takeIf { it >= 0 }
    val contributors = model?.optLong("source_count", -1L)?.takeIf { it > 0 }
    val consensus = if (score != null && votes != null && contributors != null) GalRankConsensus(score, contributors, votes) else null
    return GalRankWork(game, rank, value, sources, consensus)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GalNextMoeRankings(onWork: (GalOnlineGame) -> Unit, onDismiss: () -> Unit, memory: GalToolMemory) {
    val context = LocalMangaContext.current
    var source by rememberSaveable { mutableStateOf("consensus") }
    var metricToken by rememberSaveable { mutableStateOf(GalRankMetric.LOWER.token) }
    var ascending by rememberSaveable { mutableStateOf(false) }
    var year by rememberSaveable { mutableStateOf("") }
    var savedYear by rememberSaveable { mutableStateOf("") }
    var minVotes by rememberSaveable { mutableStateOf(0) }
    var showSort by rememberSaveable { mutableStateOf(false) }
    var showBreakdown by rememberSaveable { mutableStateOf(false) }
    var draftMetric by rememberSaveable { mutableStateOf(metricToken) }
    var draftAscending by rememberSaveable { mutableStateOf(ascending) }
    var draftVotes by rememberSaveable { mutableStateOf(minVotes) }
    val metrics = remember(source) { rankMetrics(source) }
    val metric = metrics.firstOrNull { it.token == metricToken } ?: metrics.first()
    val query = GalRankQuery(source, metric, ascending, savedYear, minVotes)
    var request by remember(query) { mutableStateOf(GalRankRequest()) }
    var ranks by remember(query) { mutableStateOf((memory.page as? GalRankSnapshot)?.takeIf { it.query == query }?.page) }
    var loading by remember(query) { mutableStateOf(ranks == null) }
    val list = key(query) { rememberLazyListState() }
    var failure by remember(query) { mutableStateOf<String?>(null) }
    var restart by remember(query) { mutableStateOf(false) }
    var connectionIssue by remember(query) { mutableStateOf(false) }
    var settled by remember(query) { mutableStateOf<GalRankRequest?>(null) }
    val offline = rememberGalOffline(context)
    val foreground = galInForeground()
    val pause = rememberGalSourceLimits(touchGalSessionChanges.value)[GalSource.NEXTMOE]

    fun fetch(cursor: String?) {
        if (loading || !foreground || offline || GalSource.NEXTMOE.paused(touchGalSessionChanges.value)) return
        loading = true
        request = GalRankRequest(cursor, request.revision + 1)
    }

    val fetching = request
    LaunchedEffect(query, fetching, offline, foreground) {
        if (!foreground || fetching == settled || fetching.revision == 0 && ranks != null) return@LaunchedEffect
        loading = true
        failure = null
        restart = false
        connectionIssue = false
        try {
            delay(140)
            if (offline || galOffline(context)) {
                failure = if (ranks == null) "尚未读取本期榜单。" else "尚未更新，已保留当前榜单。"
                connectionIssue = true
                settled = fetching
                return@LaunchedEffect
            }
            val cursor = fetching.cursor
            val ready = withGalReadLimit(GalSource.NEXTMOE) { loadGalNextMoeRankPage(context, query, cursor) }
            currentCoroutineContext().ensureActive()
            val previous = ranks.takeIf { cursor != null }
            val lastRank = previous?.rows?.lastOrNull()?.rank
            val firstRank = ready.rows.firstOrNull()?.rank
            val repeatedRank = lastRank != null && firstRank != null && firstRank <= lastRank
            if (previous != null && (previous.model != ready.model || previous.unit != ready.unit || previous.scale != ready.scale || repeatedRank)) {
                restart = true
                failure = "未萌已更新榜单，请重新读取第一页。"
            } else {
                val used = previous?.usedCursors.orEmpty() + listOfNotNull(cursor)
                check(ready.nextCursor == null || ready.nextCursor !in used) { "未萌返回了重复的榜单续页。" }
                ranks = ready.copy(rows = (previous?.rows.orEmpty() + ready.rows).distinctBy { it.game.stageId }, usedCursors = used)
                if (cursor == null && fetching.revision > 0) list.requestScrollToItem(0)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            currentCoroutineContext().ensureActive()
            failure = galSourceFailure(error)
            connectionIssue = error.galConnectionFailure()
        } finally {
            loading = false
        }
        settled = fetching
    }

    val labels = remember { rankSourceKeys.map { if (it == "consensus") "共识" else nextMoeSourceLabel(it) } }
    val page = ranks
    val sourceIndex = rankSourceKeys.indexOf(source).coerceAtLeast(0)
    val breakdownAvailable = remember(page) { page?.rows?.any { it.sources.isNotEmpty() } == true }
    GalPanel(if (showSort) "筛选与排序" else "视觉小说评分榜", onDismiss = {
        if (showSort) showSort = false else onDismiss()
    }, maximumWidth = 824.dp, scrollContent = showSort) {
        if (showSort) {
            val sorting = metrics.firstOrNull { it.token == draftMetric } ?: metric
            val validYear = validRankYear(year.trim())
            Text(labels[sourceIndex], style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                GalChoiceMenu(sorting.title) {
                    for (option in metrics) add(ActionMenuEntry(option.title, selected = option == sorting) {
                        draftMetric = option.token
                    })
                }
                GalChoiceMenu(if (draftAscending) "升序" else "降序") {
                    add(ActionMenuEntry("降序", selected = !draftAscending) { draftAscending = false })
                    add(ActionMenuEntry("升序", selected = draftAscending) { draftAscending = true })
                }
                fun label(limit: Int) = if (limit == 0) "票数不限" else "至少 $limit 票"
                GalChoiceMenu(label(draftVotes)) {
                    for (limit in listOf(0, 10, 50, 100, 500)) {
                        add(ActionMenuEntry(label(limit), selected = limit == draftVotes) { draftVotes = limit })
                    }
                }
            }
            MangaFormField(year, { year = it }, label = { Text("发行年份或区间") },
                placeholder = { Text("如 2015-2020") }, singleLine = true, modifier = Modifier.fillMaxWidth(), isError = !validYear)
            if (!validYear) Text("请填写四位年份，或按先后顺序填写年份区间。", color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MotionButton(onClick = {
                    metricToken = sorting.token
                    ascending = draftAscending
                    minVotes = draftVotes
                    savedYear = year.trim()
                    showSort = false
                }, enabled = validYear) { Text("应用筛选") }
                MotionTextButton(onClick = {
                    draftMetric = metrics.first().token
                    draftAscending = false
                    draftVotes = 0
                    year = ""
                }) { Text("恢复默认") }
                MotionTextButton(onClick = { showSort = false }) { Text("取消") }
            }
            return@GalPanel
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            CollectionTabs(labels, sourceIndex, { index ->
                val option = rankSourceKeys[index]
                if (source != option) {
                    source = option
                    metricToken = rankMetrics(option).first().token
                }
            }, Modifier.weight(1f))
            MotionIconButton(onClick = {
                draftMetric = metric.token
                draftAscending = ascending
                draftVotes = minVotes
                year = savedYear
                showSort = true
            }, tooltip = "筛选与排序") {
                Icon(Icons.Outlined.Tune, "筛选与排序", tint = MaterialTheme.colorScheme.primary)
            }
        }
        LazyColumn(Modifier.fillMaxWidth(), state = list, verticalArrangement = Arrangement.spacedBy(5.dp)) {
            item("summary") {
                DiscoveryHeading(metric.title, detail = if (ascending) "升序" else "降序")
                val summary = listOfNotNull(savedYear.takeIf { it.isNotEmpty() }?.let { "$it 年" },
                    "至少 $minVotes 票".takeIf { minVotes > 0 }, page?.let { "已载入 ${it.rows.size} 部" })
                if (summary.isNotEmpty()) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(summary.joinToString(" · "), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (breakdownAvailable) MotionTextButton(onClick = { showBreakdown = !showBreakdown }) {
                            Text(if (showBreakdown) "收起分站评分" else "分站评分")
                        }
                    }
                }
                if (source == "consensus") Text("共识采用未萌模型偏差值，50 代表典型作品。",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (page != null && page.rows.isNotEmpty()) {
                items(page.rows, key = { it.game.stageId }) { row ->
                    GalRankRow(row, query, page, showBreakdown) { game ->
                        memory.page = GalRankSnapshot(query, page)
                        onWork(game)
                    }
                }
            } else if (page != null && !loading && failure == null) item {
                Text("这页暂无可显示的作品。", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            item("footer") {
                if (loading) GalLoadingLine(if (request.cursor == null) "正在读取未萌榜单…" else "正在读取下一页…")
                failure?.let { problem ->
                    Text(problem, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    RecoveryHint(active = connectionIssue || offline)
                    MotionTextButton(onClick = { fetch(if (restart) null else request.cursor) },
                        enabled = foreground && !loading && !offline && pause == null) {
                        Text(if (restart) "更新榜单" else "重试")
                    }
                }
                if (!loading && failure == null) page?.nextCursor?.let { next ->
                    pause?.let { Text(it.label, style = MaterialTheme.typography.bodySmall) }
                    MotionTextButton(onClick = { fetch(next) }, modifier = Modifier.fillMaxWidth(),
                        enabled = foreground && !offline && pause == null) { Text("加载更多") }
                }
            }
        }
    }
}

private fun validRankYear(value: String): Boolean {
    if (value.isEmpty()) return true
    if (!rankingYearText.matches(value)) return false
    val start = value.substringBefore('-').toInt()
    val end = value.substringAfter('-', value).toInt()
    return start > 0 && end >= start
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GalRankRow(row: GalRankWork, query: GalRankQuery, page: GalRankPage, showBreakdown: Boolean,
    onWork: (GalOnlineGame) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val top = row.rank <= 3
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
        .clickable(role = Role.Button, onClickLabel = "查看作品详情") { onWork(row.game) }
        .padding(vertical = 7.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(66.dp, 90.dp).clip(RoundedCornerShape(9.dp)).background(colors.surfaceVariant)) {
            GalOnlineThumb(row.game, Modifier.fillMaxSize())
            Text("#${row.rank}", modifier = Modifier.background(if (top) colors.primary else colors.surface,
                RoundedCornerShape(bottomEnd = 9.dp)).padding(horizontal = 7.dp, vertical = 3.dp),
                style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold,
                color = if (top) colors.onPrimary else colors.onSurface)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(row.game.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val release = listOfNotNull(row.game.info.developer, row.game.released).joinToString(" · ")
            if (release.isNotBlank()) Text(release, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("${query.metric.title} · ${rankValue(row.value, page)}", style = MaterialTheme.typography.labelLarge,
                color = colors.primary, fontWeight = FontWeight.SemiBold)
            if (query.source == "consensus") row.consensus?.let { estimate ->
                Text("共识 ${formatDecimal(estimate.score, 2)} · ${estimate.sources} 源 · ${estimate.votes} 票",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (showBreakdown && row.sources.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.sources.forEach { vote ->
                    val scale = vote.scale?.let { "/${formatDecimal(it, if (it == it.toLong().toDouble()) 0 else 2)}" }.orEmpty()
                    Text("${nextMoeSourceLabel(vote.source)} ${formatDecimal(vote.score, 2)}$scale · ${vote.votes} 票",
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

private fun rankValue(value: Double, page: GalRankPage): String = when (page.unit) {
    "native" -> formatDecimal(value, 2) + (page.scale?.let { "/${formatDecimal(it, if (it == it.toLong().toDouble()) 0 else 2)}" }.orEmpty())
    "percentile" -> "${formatDecimal(value, 2)}%"
    "votes" -> "${formatDecimal(value, 0)} 票"
    "count" -> "${formatDecimal(value, 0)} 源"
    "points" -> "${formatDecimal(value, 2)} 个百分点"
    else -> "${formatDecimal(value, 2)} 偏差值"
}
