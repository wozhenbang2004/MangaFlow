package dev.mangaflow.galgame

import dev.mangaflow.ui.motion.MotionCheckOption
import dev.mangaflow.ui.MangaFormField
import dev.mangaflow.ui.DiscoveryHeading
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material3.Icon
import dev.mangaflow.ui.RecoveryHint
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.mangaflow.anime.sources.AnimeSourceException
import dev.mangaflow.anime.sources.AnimeSourceStage
import dev.mangaflow.anime.sources.animePublicUrl
import dev.mangaflow.anime.sources.objects
import dev.mangaflow.json.JSONObject
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.ui.ActionMenuEntry
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.MotionTextButton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

private const val KUNGAL_DISCOVERY_LIMIT = 16
private const val KUNGAL_DISCOVERY_MAX_PAGE = 10000 / KUNGAL_DISCOVERY_LIMIT
private val kungalDiscoveryApi = animePublicUrl("https://www.kungal.com/api/v1/works")
private val kungalDiscoveryDate = Regex("[0-9]{4}(-(0[1-9]|1[0-2]))?")

private enum class KungalBrowseAxis(val parameter: String, val title: String, val multiple: Boolean = true) {
    TYPE("resource_type", "资源类别", false), LANGUAGE("resource_languages", "语言"),
    HOST("resource_providers", "包含网盘"), EXCLUDED_HOST("excluded_sole_providers", "排除仅由这些网盘托管"),
    GAME_TYPE("game_type", "作品风格", false), RELEASE_MONTH("released_months", "发售月份"),
    COLLECTED_MONTH("collected_months", "收录月份"),
}

private val kungalBrowseSorts = linkedMapOf(
    "resource_updated" to "资源更新", "created" to "收录时间", "release_date" to "发售日期", "rating" to "鲲站评分",
    "view" to "总浏览", "view_1d" to "日浏览", "view_7d" to "周浏览", "view_30d" to "月浏览",
)
private val kungalBrowseHosts = linkedMapOf(
    "baidu" to "百度网盘", "aliyun" to "阿里云盘", "quark" to "夸克网盘", "pan123" to "123 云盘",
    "tianyiyun" to "天翼云盘", "caiyun" to "中国移动云盘", "xunlei" to "迅雷云盘", "uc" to "UC 网盘",
    "lanzou" to "蓝奏云", "other" to "其他网盘",
)
private val kungalBrowseMonths = (1..12).associate { it.toString() to "$it 月" }
private val kungalBrowseValues = mapOf(
    KungalBrowseAxis.TYPE to linkedMapOf(
        "game" to "游戏本体", "patch" to "补丁", "collection" to "合集", "crack_fix" to "运行修正", "mod" to "模组",
        "tool" to "工具", "walkthrough" to "攻略", "ost" to "原声带", "voice" to "语音", "cg" to "鉴赏 CG",
        "wallpaper" to "壁纸", "artbook" to "设定资料", "video" to "视频", "other" to "其他资源",
    ),
    KungalBrowseAxis.LANGUAGE to linkedMapOf("zh-cn" to "简体中文", "zh-tw" to "繁体中文", "ja-jp" to "日语",
        "en-us" to "英语", "other" to "其他语言"),
    KungalBrowseAxis.HOST to kungalBrowseHosts, KungalBrowseAxis.EXCLUDED_HOST to kungalBrowseHosts,
    KungalBrowseAxis.GAME_TYPE to linkedMapOf("plot" to "剧情作", "moe" to "萌系", "daily" to "日常系",
        "ba_saku" to "拔作", "uncategorized" to "未分类"),
    KungalBrowseAxis.RELEASE_MONTH to kungalBrowseMonths, KungalBrowseAxis.COLLECTED_MONTH to kungalBrowseMonths,
)

private data class KungalBrowseFilters(
    val sort: String = "resource_updated",
    val descending: Boolean = true,
    val axes: Map<KungalBrowseAxis, Set<String>> = emptyMap(),
    val releasedFrom: String = "",
    val releasedTo: String = "",
    val collectedFrom: String = "",
    val collectedTo: String = "",
    val rating: String = "",
    val ratingCount: String = "",
    val allOriginalLanguages: Boolean = false,
) {
    fun toggle(axis: KungalBrowseAxis, value: String?): KungalBrowseFilters {
        val selected = axes[axis].orEmpty()
        val next = when {
            value == null -> emptySet()
            !axis.multiple -> setOf(value)
            value in selected -> selected - value
            else -> selected + value
        }
        return copy(axes = if (next.isEmpty()) axes - axis else axes + (axis to next))
    }

    fun error(): String? {
        if (listOf(releasedFrom, releasedTo, collectedFrom, collectedTo).any {
                it.isNotEmpty() && (!kungalDiscoveryDate.matches(it) || it.startsWith("0000"))
            }) return "日期请填年份或年月，例如 2022 或 2022-06。"
        if (!ordered(releasedFrom, releasedTo) || !ordered(collectedFrom, collectedTo)) return "开始日期应早于或等于结束日期。"
        if (rating.isNotEmpty() && rating.toDoubleOrNull()?.let { it in 0.0..10.0 } != true) return "最低评分须在 0 至 10 之间。"
        if (ratingCount.isNotEmpty() && ratingCount.toIntOrNull()?.let { it >= 0 } != true) return "最低评分人数须填非负整数。"
        return null
    }

    fun summary(): String = buildList {
        if (sort != "resource_updated" || !descending) add("${kungalBrowseSorts[sort]}${if (descending) "降序" else "升序"}")
        for ((axis, values) in axes) {
            val options = kungalBrowseValues[axis].orEmpty()
            val selected = values.mapNotNull(options::get).take(2).joinToString(" / ")
            val suffix = if (values.size > 2) " 等 ${values.size} 项" else ""
            add("${axis.title} $selected$suffix")
        }
        if (releasedFrom.isNotEmpty() || releasedTo.isNotEmpty()) add("发售 ${releasedFrom.ifEmpty { "不限" }}–${releasedTo.ifEmpty { "不限" }}")
        if (collectedFrom.isNotEmpty() || collectedTo.isNotEmpty()) add("收录 ${collectedFrom.ifEmpty { "不限" }}–${collectedTo.ifEmpty { "不限" }}")
        rating.toDoubleOrNull()?.takeIf { it > 0 }?.let { add("$it 分起") }
        ratingCount.toIntOrNull()?.takeIf { it > 0 }?.let { add("$it 人评价起") }
        if (allOriginalLanguages) add("全部原始语言")
    }.joinToString(" · ")

    private fun ordered(from: String, to: String): Boolean = from.isEmpty() || to.isEmpty() ||
        (if (from.length == 4) "$from-01" else from) <= (if (to.length == 4) "$to-12" else to)
}

private val kungalBrowseSaver = Saver<KungalBrowseFilters, String>(
    save = { filters ->
        JSONObject().put("sort", filters.sort).put("descending", filters.descending)
            .put("rf", filters.releasedFrom).put("rt", filters.releasedTo)
            .put("cf", filters.collectedFrom).put("ct", filters.collectedTo)
            .put("rating", filters.rating).put("votes", filters.ratingCount)
            .put("allLanguages", filters.allOriginalLanguages)
            .apply { filters.axes.forEach { (axis, values) -> put(axis.parameter, values.joinToString(",")) } }.toString()
    },
    restore = { saved ->
        runCatching {
            val row = JSONObject(saved)
            KungalBrowseFilters(
                sort = row.optString("sort").takeIf(kungalBrowseSorts::containsKey) ?: "resource_updated",
                descending = row.optBoolean("descending", true),
                axes = KungalBrowseAxis.entries.mapNotNull { axis ->
                    val allowed = kungalBrowseValues[axis].orEmpty()
                    val values = row.optString(axis.parameter).split(',').filter(allowed::containsKey)
                        .let { if (axis.multiple) it else it.take(1) }.toSet()
                    if (values.isEmpty()) null else axis to values
                }.toMap(),
                releasedFrom = row.optString("rf").take(7), releasedTo = row.optString("rt").take(7),
                collectedFrom = row.optString("cf").take(7), collectedTo = row.optString("ct").take(7),
                rating = row.optString("rating").take(6), ratingCount = row.optString("votes").take(10),
                allOriginalLanguages = row.optBoolean("allLanguages"),
            )
        }.getOrNull()
    },
)

private data class KungalBrowsePage(val works: List<GalOnlineGame>, val total: Long, val exact: Boolean, val rawCount: Int)
private data class KungalBrowseSnapshot(
    val device: GalDownloadPlatform, val filters: KungalBrowseFilters, val page: Int, val result: KungalBrowsePage,
) : GalToolPage

// Forum browse and Catalog keyword search are distinct API populations. Only the
// published server filters are used here; the total is independent of row hydration.
private suspend fun readKungalBrowsePage(
    context: PlatformContext,
    device: GalDownloadPlatform,
    filters: KungalBrowseFilters,
    page: Int,
): KungalBrowsePage {
    require(page in 1..KUNGAL_DISCOVERY_MAX_PAGE && filters.error() == null)
    val url = kungalDiscoveryApi.newBuilder().addQueryParameter("page", page.toString())
        .addQueryParameter("limit", KUNGAL_DISCOVERY_LIMIT.toString())
        .addQueryParameter("sort", filters.sort + (if (filters.descending) "_desc" else "_asc"))
        .addQueryParameter("include_nsfw", "false")
        // The API ORs resource_runtimes with resource_platforms, so leave it unset.
        .addQueryParameter("resource_platforms", device.kungalPlatformKey)
        .apply {
            filters.axes.forEach { (axis, values) -> addQueryParameter(axis.parameter, values.joinToString(",")) }
            for ((name, value) in listOf("released_from" to filters.releasedFrom, "released_to" to filters.releasedTo,
                "collected_from" to filters.collectedFrom, "collected_to" to filters.collectedTo)) {
                if (value.isNotEmpty()) addQueryParameter(name, value)
            }
            filters.rating.toDoubleOrNull()?.takeIf { it > 0 }?.let { addQueryParameter("min_rating", it.toString()) }
            filters.ratingCount.toIntOrNull()?.takeIf { it > 0 }?.let { addQueryParameter("min_rating_count", it.toString()) }
            if (filters.allOriginalLanguages) addQueryParameter("include_all_original_languages", "true")
        }.build()
    return readGalKungal(context, url, AnimeSourceStage.CATALOG) { response ->
        val total = response.optLong("total", -1)
        val relation = response.optString("total_relation")
        check(response.optString("object") == "list" && total >= 0 && relation in setOf("eq", "gte")) {
            "鲲站没有返回可分页的作品列表。"
        }
        val rows = response.optJSONArray("items") ?: error("鲲站没有返回作品列表。")
        val games = rows.objects().asSequence().take(KUNGAL_DISCOVERY_LIMIT)
            .filter { it.optString("object") == "work" && it.hasKungalBrowsePlatform(device) }
            .mapNotNull(::kungalOnlineGame)
            .filter { galKungalWorkPageId(it.pageUrl) != null }.distinctBy { it.stageId }.toList()
        KungalBrowsePage(games, total, relation == "eq", rows.length())
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GalKungalDiscovery(onWork: (GalOnlineGame) -> Unit, onDismiss: () -> Unit, memory: GalToolMemory) {
    val device = currentGalDownloadPlatform
    if (device == null) {
        GalPanel("鲲 Galgame 资源筛选", onDismiss) { Text("当前系统没有可浏览的发行平台。") }
        return
    }
    val context = LocalMangaContext.current
    var filters by rememberSaveable(stateSaver = kungalBrowseSaver) { mutableStateOf(KungalBrowseFilters()) }
    var draft by rememberSaveable(stateSaver = kungalBrowseSaver) { mutableStateOf(filters) }
    var editing by rememberSaveable { mutableStateOf(false) }
    var more by rememberSaveable { mutableStateOf(false) }
    var page by rememberSaveable { mutableStateOf(1) }
    var retry by remember { mutableStateOf(0) }
    val pages = remember(context, device, filters, memory) {
        val prior = (memory.page as? KungalBrowseSnapshot)?.takeIf {
            it.device == device && it.filters == filters
        }
        linkedMapOf<Int, KungalBrowsePage>().apply { if (prior != null) put(prior.page, prior.result) }
    }
    var result by remember(context, device, filters, page, memory) { mutableStateOf(pages[page]) }
    val rows = androidx.compose.runtime.key(device, filters, page) { rememberLazyListState() }
    var failure by remember(context, device, filters, page, retry) { mutableStateOf<String?>(null) }
    var connectionIssue by remember(context, device, filters, page, retry) { mutableStateOf(false) }
    val offline = rememberGalOffline(context)
    val foreground = galInForeground()

    LaunchedEffect(context, device, filters, page, retry, offline, foreground) {
        if (!foreground || result != null || failure != null) return@LaunchedEffect
        if (offline || galOffline(context)) {
            connectionIssue = true
            failure = "第 $page 页尚未读取。"
            return@LaunchedEffect
        }
        val requested = page
        try {
            val loaded = readKungalBrowsePage(context, device, filters, requested)
            currentCoroutineContext().ensureActive()
            if (pages.size >= 4) pages.remove(pages.keys.first())
            pages[requested] = loaded
            result = loaded
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            currentCoroutineContext().ensureActive()
            connectionIssue = error.galConnectionFailure()
            failure = when ((error as? AnimeSourceException)?.httpStatus) {
                429 -> "鲲站请求过于频繁，请稍后重试。"
                503 -> "鲲站暂时繁忙，请稍后重试。"
                else -> "暂时无法读取鲲站作品。"
            }
        }
    }

    val validation = draft.error()
    val shown = result
    val next = shown != null && page < KUNGAL_DISCOVERY_MAX_PAGE &&
        (page.toLong() * KUNGAL_DISCOVERY_LIMIT < shown.total || (!shown.exact && shown.rawCount >= KUNGAL_DISCOVERY_LIMIT))
    GalPanel("鲲 Galgame · ${device.title}", onDismiss, scrollContent = editing, maximumWidth = 780.dp, footer = {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (editing) {
                MotionButton(onClick = { filters = draft; page = 1; editing = false }, enabled = validation == null) { Text("应用筛选") }
                MotionTextButton(onClick = { draft = KungalBrowseFilters() }) { Text("清除条件") }
                MotionTextButton(onClick = { draft = filters; editing = false }) { Text("取消") }
            } else {
                MotionTextButton(onClick = { page-- }, enabled = page > 1) { Text("上一页") }
                Text("第 $page 页", Modifier.align(Alignment.CenterVertically), style = MaterialTheme.typography.labelLarge)
                MotionTextButton(onClick = { page++ }, enabled = next) { Text("下一页") }
            }
        }
    }) {
        if (editing) {
            KungalBrowseEditor(draft, more, { more = !more }) { draft = it }
            validation?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        } else {
            val filterSummary = remember(filters) { filters.summary() }
            LazyColumn(Modifier.fillMaxWidth(), state = rows, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                item(key = "filters") {
                    val count = shown?.let { (if (it.exact) "共 " else "至少 ") + "${it.total} 部" }
                    DiscoveryHeading("资源筛选", detail = count) {
                        MotionTextButton(onClick = { draft = filters; editing = true }) { Text("筛选条件") }
                    }
                    if (filterSummary.isNotEmpty()) Text(filterSummary, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                when {
                    failure != null -> item {
                        Text(failure.orEmpty(), color = MaterialTheme.colorScheme.error)
                        RecoveryHint(active = connectionIssue || offline)
                        MotionTextButton(onClick = { retry++ }, enabled = foreground && !offline) { Text("重试这一页") }
                    }
                    shown == null -> item { GalLoadingLine("正在读取鲲站第 $page 页…") }
                    else -> {
                        if (shown.works.isEmpty()) item {
                            Text(when {
                                next -> "本页没有符合设备条件的作品，可继续查看下一页。"
                                shown.total == 0L -> "没有符合条件的作品。"
                                else -> "这一页没有可显示的作品。"
                            })
                        }
                        items(shown.works, key = { it.stageId }) { game ->
                            KungalBrowseResult(game) {
                                memory.page = KungalBrowseSnapshot(device, filters, page, shown)
                                onWork(game)
                            }
                        }
                        if (page == KUNGAL_DISCOVERY_MAX_PAGE && shown.total > page.toLong() * KUNGAL_DISCOVERY_LIMIT) item {
                            Text("已到鲲站分页上限，缩小筛选范围可查看其余匹配作品。", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun KungalBrowseEditor(
    draft: KungalBrowseFilters, more: Boolean, onMore: () -> Unit, onChange: (KungalBrowseFilters) -> Unit,
) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        KungalBrowsePicker("排序", kungalBrowseSorts, setOf(draft.sort), false, clearable = false) { sort ->
            if (sort != null) onChange(draft.copy(sort = sort))
        }
        MotionTextButton(onClick = { onChange(draft.copy(descending = !draft.descending)) }) {
            Icon(if (draft.descending) Icons.Outlined.KeyboardArrowDown else Icons.Outlined.KeyboardArrowUp, null, Modifier.size(16.dp))
            Text(if (draft.descending) "降序" else "升序")
        }
        for (axis in listOf(KungalBrowseAxis.TYPE, KungalBrowseAxis.LANGUAGE, KungalBrowseAxis.HOST)) {
            KungalBrowseAxisPicker(draft, axis, onChange)
        }
    }
    KungalBrowseDateRange("发售", draft.releasedFrom, draft.releasedTo,
        { onChange(draft.copy(releasedFrom = it)) }, { onChange(draft.copy(releasedTo = it)) })
    MotionTextButton(onClick = onMore) { Text(if (more) "收起更多筛选" else "更多筛选") }
    if (!more) return
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
        for (axis in listOf(KungalBrowseAxis.EXCLUDED_HOST, KungalBrowseAxis.GAME_TYPE,
            KungalBrowseAxis.RELEASE_MONTH, KungalBrowseAxis.COLLECTED_MONTH)) {
            KungalBrowseAxisPicker(draft, axis, onChange)
        }
        MotionCheckOption("全部原始语言", draft.allOriginalLanguages) { onChange(draft.copy(allOriginalLanguages = it)) }
    }
    KungalBrowseDateRange("收录", draft.collectedFrom, draft.collectedTo,
        { onChange(draft.copy(collectedFrom = it)) }, { onChange(draft.copy(collectedTo = it)) })
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        MangaFormField(draft.rating, { onChange(draft.copy(rating = it.trim().take(6))) },
            modifier = Modifier.weight(1f), singleLine = true, label = { Text("最低评分") })
        MangaFormField(draft.ratingCount, { onChange(draft.copy(ratingCount = it.trim().take(10))) },
            modifier = Modifier.weight(1f), singleLine = true, label = { Text("最低评分人数") })
    }
}

@Composable
private fun KungalBrowseDateRange(label: String, from: String, to: String, fromChange: (String) -> Unit, toChange: (String) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        MangaFormField(from, { fromChange(it.trim().take(7)) }, modifier = Modifier.weight(1f), singleLine = true,
            label = { Text("${label}起始年月") })
        MangaFormField(to, { toChange(it.trim().take(7)) }, modifier = Modifier.weight(1f), singleLine = true,
            label = { Text("${label}结束年月") })
    }
}

@Composable
private fun KungalBrowseAxisPicker(draft: KungalBrowseFilters, axis: KungalBrowseAxis, onChange: (KungalBrowseFilters) -> Unit) {
    KungalBrowsePicker(axis.title, kungalBrowseValues[axis].orEmpty(), draft.axes[axis].orEmpty(), axis.multiple) {
        onChange(draft.toggle(axis, it))
    }
}

@Composable
private fun KungalBrowsePicker(
    title: String, options: Map<String, String>, selected: Set<String>, multiple: Boolean,
    clearable: Boolean = true, onSelect: (String?) -> Unit,
) {
    val summary = when (selected.size) {
        0 -> title
        1 -> "$title · ${options[selected.first()].orEmpty()}"
        else -> "$title · ${selected.size} 项"
    }
    GalChoiceMenu(summary) {
        if (clearable) add(ActionMenuEntry("不限", selected = selected.isEmpty()) { onSelect(null) })
        for ((value, label) in options) {
            add(ActionMenuEntry(label, selected = value in selected, keepOpen = multiple) { onSelect(value) })
        }
        // Every toggle updates the draft. The final row only commits the menu's normal close.
        if (multiple) add(ActionMenuEntry(if (selected.isEmpty()) "完成" else "完成 · 已选 ${selected.size} 项") {})
    }
}

@Composable
private fun KungalBrowseResult(game: GalOnlineGame, onOpen: () -> Unit) {
    MotionTextButton(onClick = onOpen, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            GalOnlineThumb(game, Modifier.size(40.dp, 54.dp).clip(RoundedCornerShape(7.dp)))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(game.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val subtitle = listOfNotNull(game.info.developer, game.released).joinToString(" · ")
                if (subtitle.isNotEmpty()) Text(subtitle, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
