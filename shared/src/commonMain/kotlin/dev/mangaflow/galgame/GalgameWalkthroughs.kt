package dev.mangaflow.galgame

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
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
import dev.mangaflow.anime.sources.AnimeHttp
import dev.mangaflow.anime.sources.AnimeSourceStage
import dev.mangaflow.anime.sources.animePublicUrl
import dev.mangaflow.anime.sources.objects
import dev.mangaflow.json.JSONObject
import dev.mangaflow.net.DownloadRoutingStore
import dev.mangaflow.net.HttpUrl
import dev.mangaflow.net.HttpUrl.Companion.toHttpUrlOrNull
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.platform.PlatformNotices
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

private val guideSite = animePublicUrl("https://www.kungal.com/")
private val guideId = Regex("[1-9][0-9]{0,18}")
private val guideWorkPath = Regex("/galgame/([1-9][0-9]{0,18})/?")
private val guideCursor = Regex("cur_[A-Za-z0-9_-]{1,508}")
private val guideDate = Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}")
private const val GUIDE_ROUTE = "galgame-kungal"

private data class GalGuideSummary(
    val id: String,
    val source: String,
    val sourceUrl: String?,
    val author: String?,
    val sourceDate: String?,
    val language: String?,
    val release: List<String>,
    val hints: Boolean,
)

private data class GalGuidePage(val guides: List<GalGuideSummary>, val next: String?)

private data class GalGuideText(val original: String, val translation: String? = null, val machine: Boolean = false) {
    fun label(): String {
        val translated = translation ?: return original
        return if (machine) "$original（机译 $translated）" else "$original（$translated）"
    }
}

private data class GalGuideEnding(val name: GalGuideText, val type: String?)
private data class GalGuideEntry(val label: GalGuideText, val unlockEnding: String?)

private data class GalGuideStep(
    val type: String,
    val text: GalGuideText?,
    val options: List<GalGuideText>,
    val remark: GalGuideText?,
    val achievement: Boolean,
)

private data class GalGuideSegment(
    val key: String,
    val start: String?,
    val finish: String?,
    val condition: GalGuideText?,
    val requirements: List<GalGuideText>,
    val steps: List<GalGuideStep>,
)

private data class GalGuideGroup(val heading: GalGuideText?, val segments: List<GalGuideSegment>)
private data class GalGuideChart(val legend: List<GalGuideText>, val groups: List<GalGuideGroup>)
private data class GalGuideDetail(val summary: GalGuideSummary, val chart: GalGuideChart)

@Composable
internal fun GalWalkthroughControls(source: GalSource?, pageUrl: String?) {
    if (source != GalSource.KUNGAL) return
    val workId = remember(pageUrl) { guideWorkId(pageUrl) } ?: return
    var opened by remember(workId) { mutableStateOf(false) }
    MotionTextButton(onClick = { opened = !opened }) { Text(if (opened) "收起路线攻略" else "路线攻略") }
    if (opened) key(workId) { GalGuideBrowse(workId) }
}

private fun guideWorkId(raw: String?): String? {
    val url = raw?.toHttpUrlOrNull() ?: return null
    if (!url.isHttps || url.port != 443 || url.host !in setOf("www.kungal.com", "kungal.com") ||
        url.username.isNotEmpty() || url.password.isNotEmpty()) return null
    return guideWorkPath.matchEntire(url.encodedPath)?.groupValues?.get(1)
}

@Composable
private fun GalGuideBrowse(workId: String) {
    val context = LocalMangaContext.current
    var guides by remember { mutableStateOf(emptyList<GalGuideSummary>()) }
    var loading by remember { mutableStateOf(true) }
    var failure by remember { mutableStateOf(false) }
    var requestedCursor by remember { mutableStateOf<String?>(null) }
    var nextCursor by remember { mutableStateOf<String?>(null) }
    var visitedCursors by remember { mutableStateOf(emptySet<String>()) }
    var attempt by remember { mutableStateOf(0) }
    var selectedId by remember { mutableStateOf<String?>(null) }
    val visible = LocalGalDetailReads.current && selectedId == null
    LaunchedEffect(context, workId, requestedCursor, attempt, visible) {
        if (!visible || !loading) return@LaunchedEffect
        val result = listGalGuides(context, workId, requestedCursor)
        ensureActive()
        result.fold(onSuccess = { page ->
            guides = (guides + page.guides).distinctBy(GalGuideSummary::id)
            requestedCursor?.let { visitedCursors = visitedCursors + it }
            nextCursor = page.next?.takeUnless { it in visitedCursors }
            failure = false
        }, onFailure = { failure = true })
        loading = false
    }
    Column(Modifier.padding(start = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        val selected = guides.firstOrNull { it.id == selectedId }
        if (selected != null) {
            MotionTextButton(onClick = { selectedId = null }) { Text("返回攻略列表") }
            key(selected.id) { GalGuideReader(workId, selected.id) }
        } else {
            guides.forEach { guide ->
                key(guide.id) {
                    GalGuideSource(guide)
                    MotionTextButton(onClick = { selectedId = guide.id }) { Text("查看路线（含剧透）") }
                }
            }
            when {
                loading -> Text("正在查找路线攻略…", style = MaterialTheme.typography.bodySmall)
                failure -> GalGuideRetry("暂时无法读取攻略列表。") { loading = true; failure = false; attempt++ }
                guides.isEmpty() && nextCursor == null -> Text("鲲 Galgame 暂无这部作品的公开攻略。", style = MaterialTheme.typography.bodySmall)
            }
            val next = nextCursor
            if (!loading && !failure && next != null) MotionTextButton(onClick = {
                loading = true
                requestedCursor = next
            }) { Text("更多攻略") }
            if (!loading) GalGuideLink(guideWebPage(workId), "在鲲 Galgame 查看攻略")
        }
    }
}

@Composable
private fun GalGuideReader(workId: String, id: String) {
    val context = LocalMangaContext.current
    var detail by remember { mutableStateOf<Result<GalGuideDetail>?>(null) }
    var attempt by remember { mutableStateOf(0) }
    val visible = LocalGalDetailReads.current
    LaunchedEffect(context, workId, id, attempt, visible) {
        if (!visible || detail != null) return@LaunchedEffect
        val loaded = loadGalGuide(context, workId, id)
        ensureActive()
        detail = loaded
    }
    val result = detail
    val loaded = result?.getOrNull()
    when {
        result == null -> Text("正在读取路线…", style = MaterialTheme.typography.bodySmall)
        loaded == null -> GalGuideRetry("暂时无法读取这份攻略。") { detail = null; attempt++ }
        else -> {
            GalGuideSource(loaded.summary)
            loaded.summary.sourceUrl?.let { GalGuideLink(it, "打开原始攻略", loaded.summary.source) }
            GalGuideChartControls(loaded.chart)
        }
    }
    GalGuideLink(guideWebPage(workId, id), "在鲲 Galgame 打开本攻略")
}

@Composable
private fun GalGuideSource(guide: GalGuideSummary) {
    Text(listOfNotNull(guide.source, guide.author, guide.sourceDate).joinToString(" · "), style = MaterialTheme.typography.titleSmall)
    val releaseFacts = guide.release + listOfNotNull(guide.language?.let { "攻略 $it" })
    if (releaseFacts.isNotEmpty()) Text(releaseFacts.joinToString(" · "), style = MaterialTheme.typography.bodySmall)
    if (guide.hints) Text("本作游戏内提供路线提示。", style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun GalGuideChartControls(chart: GalGuideChart) {
    var selectedGroup by remember(chart) { mutableStateOf<Int?>(null) }
    var showLegend by remember(chart) { mutableStateOf(false) }
    var visibleGroups by remember(chart) { mutableStateOf(12) }
    if (chart.legend.isNotEmpty()) {
        MotionTextButton(onClick = { showLegend = !showLegend }) { Text(if (showLegend) "收起攻略标记" else "查看攻略标记") }
        if (showLegend) chart.legend.forEach { Text(it.label(), style = MaterialTheme.typography.bodySmall) }
    }
    if (chart.groups.isEmpty()) Text("原站暂无可展开的路线。", style = MaterialTheme.typography.bodySmall)
    chart.groups.take(visibleGroups).forEachIndexed { index, group ->
        val active = selectedGroup == index
        val heading = group.heading?.label() ?: "未归组路线"
        MotionTextButton(onClick = { selectedGroup = if (active) null else index }) {
            Text(if (active) "收起 $heading" else "$heading · ${group.segments.size} 段")
        }
        if (active) key(index) { GalGuideGroupControls(group) }
    }
    if (visibleGroups < chart.groups.size) MotionTextButton(onClick = { visibleGroups += 12 }) { Text("更多路线") }
}

@Composable
private fun GalGuideGroupControls(group: GalGuideGroup) {
    var selectedSegment by remember { mutableStateOf<String?>(null) }
    var visibleSegments by remember { mutableStateOf(12) }
    Column(Modifier.padding(start = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        group.segments.take(visibleSegments).forEachIndexed { index, segment ->
            key(segment.key) {
                val active = selectedSegment == segment.key
                MotionTextButton(onClick = { selectedSegment = if (active) null else segment.key }) {
                    Text(if (active) "收起区段 ${index + 1}" else "查看区段 ${index + 1} · ${segment.steps.size} 步")
                }
                if (active) GalGuideSegmentSteps(segment)
            }
        }
        if (visibleSegments < group.segments.size) MotionTextButton(onClick = { visibleSegments += 12 }) { Text("更多区段") }
    }
}

@Composable
private fun GalGuideSegmentSteps(segment: GalGuideSegment) {
    var visibleSteps by remember(segment.key) { mutableStateOf(20) }
    Column(Modifier.padding(start = 8.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        segment.start?.let { Text(it, style = MaterialTheme.typography.titleSmall) }
        if (segment.requirements.isNotEmpty()) Text("先达成 ${segment.requirements.joinToString("、") { it.label() }}",
            style = MaterialTheme.typography.bodySmall)
        segment.condition?.let { Text("前置条件 · ${it.label()}", style = MaterialTheme.typography.bodySmall) }
        var choiceNumber = 0
        segment.steps.take(visibleSteps).forEach { step ->
            val value = step.text?.label()
            val label = when (step.type) {
                "choice" -> "选项 ${++choiceNumber} · $value"
                "action" -> "操作 · $value"
                "save" -> value?.let { "存档 · $it" } ?: "在此存档"
                else -> value.orEmpty()
            }
            Text(label, style = when (step.type) {
                "heading", "save" -> MaterialTheme.typography.titleSmall
                "note" -> MaterialTheme.typography.bodySmall
                else -> MaterialTheme.typography.bodyMedium
            })
            step.remark?.let { Text(it.label(), style = MaterialTheme.typography.bodySmall) }
            if (step.achievement) Text("仅用于成就", style = MaterialTheme.typography.bodySmall)
            if (step.options.isNotEmpty()) Text("其他选项 · ${step.options.joinToString("、") { it.label() }}",
                style = MaterialTheme.typography.bodySmall)
        }
        if (visibleSteps < segment.steps.size) MotionTextButton(onClick = { visibleSteps += 20 }) { Text("继续显示步骤") }
        else segment.finish?.let { Text(it, style = MaterialTheme.typography.titleSmall) }
    }
}

@Composable
private fun GalGuideRetry(message: String, retry: () -> Unit) {
    Text(message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
    MotionTextButton(onClick = retry) { Text("重试") }
}

@Composable
private fun GalGuideLink(url: String, label: String, title: String = "路线攻略") {
    val openWebsite = LocalGalWebsiteOpener.current
    MotionTextButton(onClick = {
        if (!openWebsite(url, title)) PlatformNotices.show("无法打开攻略原站。")
    }) { Text(label) }
}

private fun guideWebPage(workId: String, id: String? = null): String =
    guideSite.newBuilder().addPathSegment("galgame").addPathSegment(workId).apply {
        if (id == null) addQueryParameter("tab", "walkthrough")
        else addPathSegment("walkthrough").addPathSegment(id)
    }.build().toString()

// The public cursor collection and detail endpoints are mounted on the forum's own origin.
// https://github.com/KunMoe/kun-galgame-forum/tree/27bb9dc834ba21b03b0cc330fb0d6b0dfe5af38b/apps/api/internal/galgame/walkthroughapiv1
private suspend fun listGalGuides(context: PlatformContext, workId: String, cursor: String?): Result<GalGuidePage> {
    val url = guideSite.newBuilder().addPathSegments("api/v1/walkthroughs").addQueryParameter("work_id", workId)
        .addQueryParameter("limit", "20").addQueryParameter("include_nsfw", "false").apply {
            if (cursor != null) addQueryParameter("cursor", cursor)
        }.build()
    return readGuide(context, url) { response ->
        check(response.optString("object") == "list")
        GalGuidePage(response.getJSONArray("items").objects().mapNotNull { guideSummary(it, workId) },
            response.optString("next_cursor").takeIf(guideCursor::matches))
    }
}

private suspend fun loadGalGuide(context: PlatformContext, workId: String, id: String): Result<GalGuideDetail> =
    readGuide(context, guideSite.newBuilder().addPathSegments("api/v1/walkthroughs").addPathSegment(id).build()) { response ->
        val summary = checkNotNull(guideSummary(response, workId)?.takeIf { it.id == id })
        GalGuideDetail(summary, readGuideChart(response.getJSONObject("chart")))
    }

private suspend fun <T> readGuide(context: PlatformContext, url: HttpUrl, parse: (JSONObject) -> T): Result<T> = try {
    check(!galOffline(context))
    val routes = DownloadRoutingStore.get(context)
    val route = routes.sourceSnapshot(GUIDE_ROUTE)
    val value = withTimeoutOrNull(15_000) {
        withGalReadLimit(GalSource.KUNGAL) {
            withContext(Dispatchers.Default) {
                val http = AnimeHttp(GUIDE_ROUTE, route)
                try { parse(http.json(url, AnimeSourceStage.METADATA, sameOriginRedirects = true)) } finally { http.close() }
            }
        }
    } ?: error("攻略请求超时。")
    check(routes.sourceSnapshot(GUIDE_ROUTE) == route)
    Result.success(value)
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (failure: Exception) {
    Result.failure(failure)
}

private fun guideSummary(row: JSONObject, workId: String): GalGuideSummary? {
    if (row.optString("object") != "walkthrough" || row.optString("work_id") != workId || row.optBoolean("is_nsfw", true)) return null
    val id = row.optString("id").takeIf(guideId::matches) ?: return null
    val source = row.optString("source_site")
    val name = guideSources[source] ?: return null
    val release = row.optJSONObject("followed_release")?.let { version ->
        listOfNotNull(version.guideString("release_title", 512) ?: guideReleaseKinds[version.optString("release_kind")],
            version.guideString("lang", 35)?.let(::guideLanguage)) + version.guideStrings("company_names").take(4)
    }.orEmpty()
    return GalGuideSummary(id, name, guideOriginalUrl(source, row.optString("source_page_url")),
        row.guideString("source_author", 256), row.optString("source_updated_date").takeIf(guideDate::matches),
        row.guideString("text_lang", 32)?.let(::guideLanguage), release, row.optBoolean("has_in_game_route_hints"))
}

private fun guideOriginalUrl(source: String, raw: String): String? {
    val url = raw.takeIf { it.length in 1..2048 }?.toHttpUrlOrNull() ?: return null
    val hosts = when (source) {
        "seiya" -> setOf("seiya-saiga.com", "www.seiya-saiga.com")
        "sagaoz_foolmaker" -> setOf("sagaoz.net", "www.sagaoz.net")
        else -> return null
    }
    return url.takeIf { it.isHttps && it.port == 443 && it.host in hosts && it.username.isEmpty() && it.password.isEmpty() }?.toString()
}

private fun readGuideChart(chart: JSONObject): GalGuideChart {
    val saves = chart.guideRows("save_points").guideIndex { it.guideText("label") }
    val entries = chart.guideRows("entry_points").guideIndex { row ->
        row.guideText("label")?.let { GalGuideEntry(it, row.guideString("unlocked_by_ending_key", 32)) }
    }
    val endings = chart.guideRows("chart_endings").guideIndex { row ->
        row.guideText("ending_name")?.let { GalGuideEnding(it, guideEndingTypes[row.optString("ending_type")]) }
    }
    val sections = chart.guideRows("route_sections").guideIndex { it.guideText("title") }
    val groups = linkedMapOf<String?, MutableList<GalGuideSegment>>()
    val seen = hashSetOf<String>()
    for (row in chart.guideRows("chart_segments")) {
        val key = row.guideString("key", 32)?.takeIf(seen::add) ?: continue
        val from = row.optJSONObject("from_node")
        val to = row.optJSONObject("to_node")
        val fromKey = from?.optString("node_key").orEmpty()
        val toKey = to?.optString("node_key").orEmpty()
        val start = when (from?.optString("node_type")) {
            "entry" -> entries[fromKey]?.let { "入口 · ${it.label.label()}" }
            "save" -> saves[fromKey]?.let { "读取存档 · ${it.label()}" }
            "ending" -> endings[fromKey]?.let { "从结局继续 · ${it.name.label()}" }
            "collect" -> "回收后继续"
            else -> null
        }
        val finish = when (to?.optString("node_type")) {
            "entry" -> entries[toKey]?.let { "转到入口 · ${it.label.label()}" }
            "save" -> saves[toKey]?.let { "到达存档点 · ${it.label()}" }
            "ending" -> endings[toKey]?.let { "${it.type ?: "结局"} · ${it.name.label()}" }
            "collect" -> "回收 CG 或场景"
            "open" -> "本段完毕"
            else -> null
        }
        val entryRequirement = from?.takeIf { it.optString("node_type") == "entry" }
            ?.let { entries[fromKey]?.unlockEnding }
        val requirements = (row.guideStrings("requires_ending_keys") + listOfNotNull(entryRequirement))
            .distinct().mapNotNull { endings[it]?.name }
        val steps = row.guideRows("steps").mapNotNull { guideStep(it, saves) }
        val section = row.optString("section_key").takeIf { it in sections }
        groups.getOrPut(section) { mutableListOf() } += GalGuideSegment(key, start, finish,
            row.guideText("condition", "condition_localized"), requirements, steps)
    }
    val routeGroups = (sections.keys.toList() + listOf(null)).mapNotNull { section ->
        groups[section]?.let { segments -> GalGuideGroup(section?.let { sections[it] }, segments) }
    }
    return GalGuideChart(chart.guideRows("chart_legend").mapNotNull { it.guideText("text") }, routeGroups)
}

private fun guideStep(row: JSONObject, saves: Map<String, GalGuideText>): GalGuideStep? {
    val type = row.optString("step_type").takeIf { it in setOf("choice", "save", "action", "heading", "note") } ?: return null
    val text = if (type == "save") saves[row.optString("save_key")] else row.guideText("step_text") ?: return null
    return GalGuideStep(type, text, row.guideRows("alternatives").mapNotNull { it.guideText("text") },
        row.guideText("remark", "remark_localized"), row.optBoolean("is_achievement_only"))
}

private fun JSONObject.guideRows(key: String): List<JSONObject> = getJSONArray(key).objects()
private fun JSONObject.guideString(key: String, size: Int): String? = optString(key).trim().take(size).takeIf(String::isNotEmpty)

private fun JSONObject.guideStrings(key: String): List<String> {
    val array = optJSONArray(key) ?: return emptyList()
    return (0 until array.length()).mapNotNull { array.optString(it).trim().take(256).takeIf(String::isNotEmpty) }
}

private fun JSONObject.guideText(textKey: String, localizedKey: String = "localized"): GalGuideText? {
    val original = guideString(textKey, 1024) ?: return null
    val localized = optJSONObject(localizedKey)?.optJSONObject("zh-Hans")
    return GalGuideText(original, localized?.guideString("value", 1024)?.takeUnless { it == original },
        localized?.optBoolean("is_machine") == true)
}

private fun <T : Any> List<JSONObject>.guideIndex(parse: (JSONObject) -> T?): Map<String, T> =
    mapNotNull { row -> row.guideString("key", 32)?.let { key -> parse(row)?.let { key to it } } }.toMap()

private fun guideLanguage(code: String): String = when (code) {
    "ja" -> "日语"
    "zh-Hans" -> "简体中文"
    "zh-Hant" -> "繁体中文"
    "en" -> "英语"
    else -> code
}

private val guideSources = mapOf("seiya" to "誠也の部屋", "sagaoz_foolmaker" to "愚者の館", "nextmoe" to "未萌 NextMoe")
private val guideReleaseKinds = mapOf("default" to "通常版", "digital" to "下载版", "physical" to "实体版",
    "trial" to "体验版", "patch" to "补丁版")
private val guideEndingTypes = mapOf("heroine" to "个人线结局", "harem" to "后宫结局", "true" to "真结局",
    "normal" to "普通结局", "bad" to "坏结局", "after" to "后日谈")
