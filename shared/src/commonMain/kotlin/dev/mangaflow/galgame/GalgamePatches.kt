package dev.mangaflow.galgame

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import com.fleeksoft.ksoup.Ksoup
import dev.mangaflow.anime.sources.AnimeHttp
import dev.mangaflow.anime.sources.AnimeSourceStage
import dev.mangaflow.anime.sources.AnimeVerificationRequired
import dev.mangaflow.anime.sources.animePublicUrl
import dev.mangaflow.anime.sources.objects
import dev.mangaflow.json.JSONObject
import dev.mangaflow.net.DownloadRoutingStore
import dev.mangaflow.net.HttpUrl
import dev.mangaflow.net.HttpUrl.Companion.toHttpUrlOrNull
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.normalizeNfkc
import dev.mangaflow.ui.RecoveryHint
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.platform.PlatformNotices
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

private val moyuPatchSite = animePublicUrl("https://www.moyu.moe/")
private val fanPatchSite = animePublicUrl("https://fan2d.top/")
private val fanDownloadPath = Regex("/downloads/([1-9][0-9]{0,17})/?")
private val patchDate = Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}")
private val patchToken = Regex("[A-Za-z0-9_-]{1,32}")

private enum class GalPatchProvider(val label: String, val route: String) {
    MOYU("鲲 Galgame 补丁", "galgame-moyu"),
    FAN("2DFan", "galgame-2dfan"),
}

private data class GalPatchQuery(
    val terms: List<String>,
    val vndbId: String?,
    val bangumiId: Int?,
    val fanPage: String?,
    val kungalWorkId: String?,
    val device: GalDownloadPlatform,
)

private data class GalPatchWork(
    val id: Long,
    val names: List<String>,
    val vndbId: String? = null,
    val bangumiId: Int? = null,
    val date: String? = null,
    val fanPage: String? = null,
) {
    val title: String get() = names.first()

    fun conflictsWith(query: GalPatchQuery): Boolean =
        (vndbId != null && query.vndbId != null && vndbId != query.vndbId) ||
            (bangumiId != null && query.bangumiId != null && bangumiId != query.bangumiId)

    fun hasSharedId(query: GalPatchQuery): Boolean = !conflictsWith(query) &&
        (vndbId != null && vndbId == query.vndbId || bangumiId != null && bangumiId == query.bangumiId)
}

private data class GalPatchResource(
    val title: String,
    val url: String,
    val device: GalDownloadPlatform,
    val facts: List<String>,
)
private data class GalLinkedMoyu(val resources: List<GalPatchResource>, val workPages: List<String>)

@Composable
internal fun GalPatchControls(
    title: String,
    enabledSources: List<GalSource>,
    vndbId: String? = null,
    aliases: List<String> = emptyList(),
    bangumiId: Int? = null,
    fanPage: String? = null,
    kungalPage: String? = null,
) {
    val device = currentGalDownloadPlatform ?: return
    val kungal = GalSource.KUNGAL in enabledSources
    val fan = GalSource.TWO_D_FAN in enabledSources
    if (!kungal && !fan) return
    val query = remember(title, vndbId, aliases, bangumiId, fanPage, kungalPage, device) {
        GalPatchQuery(
            (listOf(title) + aliases).map { it.trim().take(100) }.filter(String::isNotEmpty).distinct().take(3),
            normalizedGalVndbId(vndbId),
            bangumiId?.takeIf { it > 0 },
            fanPage?.let(::gal2DFanWorkPage),
            kungalPage?.let(::galKungalWorkPageId),
            device,
        )
    }
    if (query.terms.isEmpty()) return
    var expanded by remember(query, kungal, fan) { mutableStateOf(false) }
    MotionTextButton(onClick = { expanded = !expanded }) {
        val destinations = listOfNotNull("鲲".takeIf { kungal }, "2DFan".takeIf { fan }).joinToString("、")
        Text(if (expanded) "收起补丁" else "查找汉化与补丁 · $destinations")
    }
    if (expanded) Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val workId = query.kungalWorkId
        if (kungal) {
            if (workId != null) key(workId, device) { GalKungalLinkedMoyu(workId, device) }
            else key(GalPatchProvider.MOYU) { GalPatchProviderPane(GalPatchProvider.MOYU, query) }
        }
        if (fan) key(GalPatchProvider.FAN) { GalPatchProviderPane(GalPatchProvider.FAN, query) }
    }
}

@Composable
private fun GalKungalLinkedMoyu(workId: String, device: GalDownloadPlatform) {
    val context = LocalMangaContext.current
    var result by remember(context, workId, device) { mutableStateOf<Result<GalLinkedMoyu>?>(null) }
    var attempt by remember(context, workId, device) { mutableStateOf(0) }
    val visible = LocalGalDetailReads.current
    LaunchedEffect(context, workId, device, attempt, visible) {
        if (!visible || result != null) return@LaunchedEffect
        val loaded = runPatchLookup(context, GalSource.KUNGAL) { readKungalLinkedPatches(context, workId, device) }
        ensureActive()
        result = loaded
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(GalPatchProvider.MOYU.label, style = MaterialTheme.typography.titleSmall)
        val current = result
        val linked = current?.getOrNull()
        when {
            current == null -> Text("正在读取本作补丁…", style = MaterialTheme.typography.bodySmall)
            linked == null -> GalPatchFailure(current.exceptionOrNull()) { result = null; attempt++ }
            linked.resources.isEmpty() -> GalPatchNoneForDevice(device)
            else -> GalPatchResultRows(linked.resources, device) { row -> row in result?.getOrNull()?.resources.orEmpty() }
        }
        val pages = linked?.workPages.orEmpty()
        if (pages.isNotEmpty()) {
            pages.forEachIndexed { index, url ->
                GalPatchLink(url, if (pages.size == 1) "查看原站补丁资料" else "原站补丁资料 ${index + 1}")
            }
        } else if (current != null) {
            val workPage = galKungalCommunitySite.newBuilder().addPathSegment("galgame").addPathSegment(workId).build()
            GalPatchLink(workPage.toString(), "查看鲲 Galgame 作品资料")
        }
    }
}

@Composable
private fun GalPatchProviderPane(provider: GalPatchProvider, query: GalPatchQuery) {
    val context = LocalMangaContext.current
    var search by remember(context, provider, query) { mutableStateOf<Result<List<GalPatchWork>>?>(null) }
    var selectedId by remember(context, provider, query) { mutableStateOf<Long?>(null) }
    var attempt by remember(context, provider, query) { mutableStateOf(0) }
    val visible = LocalGalDetailReads.current
    LaunchedEffect(context, provider, query, attempt, visible) {
        if (!visible || search != null) return@LaunchedEffect
        val found = findPatchWorks(context, provider, query)
        ensureActive()
        search = found
    }
    val current = search
    val candidates = current?.getOrNull().orEmpty()
    val linked = candidates.firstOrNull {
        if (provider == GalPatchProvider.FAN) query.fanPage != null && it.fanPage == query.fanPage else it.hasSharedId(query)
    }
    val selected = linked ?: candidates.firstOrNull { it.id == selectedId }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(provider.label, style = MaterialTheme.typography.titleSmall)
        when {
            current == null -> Text("正在查找作品…", style = MaterialTheme.typography.bodySmall)
            current.isFailure -> {
                GalPatchFailure(current.exceptionOrNull()) { search = null; attempt++ }
                GalPatchLink(patchSearchPage(provider, query.terms.first()), "在原站搜索")
            }
            selected != null -> {
                Text(selected.title, style = MaterialTheme.typography.bodyMedium)
                GalPatchWorkResources(provider, selected, query.device)
                if (linked == null) MotionTextButton(onClick = { selectedId = null }) { Text("选择其他作品") }
            }
            candidates.isEmpty() -> {
                Text("未找到对应作品。", style = MaterialTheme.typography.bodySmall)
                GalPatchLink(patchSearchPage(provider, query.terms.first()), "在原站搜索")
            }
            else -> {
                Text("选择要查找补丁的作品", style = MaterialTheme.typography.bodySmall)
                candidates.take(8).forEach { work ->
                    val details = listOfNotNull(work.date, work.vndbId).joinToString(" · ")
                    MotionTextButton(onClick = {
                        if (query.device == currentGalDownloadPlatform && work in search?.getOrNull().orEmpty()) {
                            selectedId = work.id
                        }
                    }) {
                        Text(listOf(work.title, details).filter(String::isNotBlank).joinToString(" · "))
                    }
                }
                GalPatchLink(patchSearchPage(provider, query.terms.first()), "在原站查看更多作品")
            }
        }
    }
}

@Composable
private fun GalPatchWorkResources(provider: GalPatchProvider, work: GalPatchWork, device: GalDownloadPlatform) {
    val context = LocalMangaContext.current
    var resources by remember(context, provider, work, device) { mutableStateOf<Result<List<GalPatchResource>>?>(null) }
    var attempt by remember(context, provider, work, device) { mutableStateOf(0) }
    val visible = LocalGalDetailReads.current
    LaunchedEffect(context, provider, work, device, attempt, visible) {
        if (!visible || resources != null) return@LaunchedEffect
        val loaded = readGalPatches(context, provider, work, device)
        ensureActive()
        resources = loaded
    }
    val current = resources
    val rows = current?.getOrNull().orEmpty()
    when {
        current == null -> Text("正在读取补丁版本…", style = MaterialTheme.typography.bodySmall)
        current.isFailure -> GalPatchFailure(current.exceptionOrNull()) { resources = null; attempt++ }
        rows.isEmpty() -> GalPatchNoneForDevice(device)
        else -> GalPatchResultRows(rows, device) { row -> row in resources?.getOrNull().orEmpty() }
    }
    GalPatchLink(patchWorkPage(provider, work).toString(), "查看原站补丁资料")
}

@Composable
private fun GalPatchNoneForDevice(device: GalDownloadPlatform) {
    Text("暂无已确认支持 ${device.title} 的补丁。", style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun GalPatchResultRows(
    rows: List<GalPatchResource>,
    device: GalDownloadPlatform,
    isCurrent: (GalPatchResource) -> Boolean,
) {
    val compatible = remember(rows, device) { rows.filter { it.device == device } }
    val active = remember(compatible, device) { mutableStateOf(true) }
    DisposableEffect(active) { onDispose { active.value = false } }
    var visible by remember(compatible) { mutableStateOf(6) }
    compatible.take(visible).forEach { resource ->
        key(resource.url) {
            GalPatchLink(resource.url, resource.title) {
                active.value && currentGalDownloadPlatform == resource.device && isCurrent(resource)
            }
            Text((listOf(resource.device.title) + resource.facts).joinToString(" · "), style = MaterialTheme.typography.bodySmall)
        }
    }
    if (visible < compatible.size) MotionTextButton(onClick = { visible += 12 }) { Text("更多补丁") }
}

@Composable
private fun GalPatchFailure(error: Throwable?, onRetry: () -> Unit) {
    val failure = error as? Exception
    val offline = rememberGalOffline(LocalMangaContext.current)
    val pause = remember(failure) { failure?.galRetryWindow() }
    val waiting = pause.waiting()
    val message = remember(failure) {
        when {
            failure is PatchOffline -> "尚未联网读取补丁。"
            failure?.galStatus() == 404 -> "原站已移除此页面。"
            failure != null -> galSourceFailure(failure)
            else -> "暂时无法读取，请稍后重试。"
        }
    }
    Text(message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
    RecoveryHint(active = offline || failure is PatchOffline || failure?.galConnectionFailure() == true)
    MotionTextButton(onClick = onRetry, enabled = !offline && !waiting) { Text("重试") }
}

@Composable
private fun GalPatchLink(url: String, label: String, canOpen: () -> Boolean = { true }) {
    val openWebsite = LocalGalWebsiteOpener.current
    MotionTextButton(onClick = {
        if (canOpen() && !openWebsite(url, label)) PlatformNotices.show("无法打开补丁原站。")
    }) { Text(label) }
}

private fun patchSearchPage(provider: GalPatchProvider, title: String): String = when (provider) {
    GalPatchProvider.MOYU -> moyuPatchSite.newBuilder().addPathSegment("search").addQueryParameter("q", title)
    GalPatchProvider.FAN -> fanPatchSite.newBuilder().addPathSegment("search").addQueryParameter("keyword", title)
}.build().toString()

private fun patchWorkPage(provider: GalPatchProvider, work: GalPatchWork): HttpUrl = when (provider) {
    GalPatchProvider.MOYU -> moyuPatchSite.newBuilder().addPathSegment("galgame").addPathSegment(work.id.toString())
        .addQueryParameter("tab", "resource")
    GalPatchProvider.FAN -> animePublicUrl(requireNotNull(work.fanPage)).newBuilder().addPathSegment("downloads")
}.build()

private suspend fun findPatchWorks(
    context: PlatformContext,
    provider: GalPatchProvider,
    query: GalPatchQuery,
): Result<List<GalPatchWork>> = runPatchLookup(context, provider.catalogue) {
    when (provider) {
        GalPatchProvider.MOYU -> readMoyu(context) { http ->
            searchPatchTitles(query, query.vndbId != null || query.bangumiId != null) { findMoyuPatchWorks(http, it) }
        }
        GalPatchProvider.FAN -> query.fanPage?.let { page -> listOf(fanPatchWork(page, listOf(query.terms.first()))) }
            ?: searchPatchTitles(query, keepSearchingForId = false) { term ->
                browseGal2DFan(context, term).mapNotNull { game ->
                    gal2DFanWorkPage(game.pageUrl)?.let { page -> fanPatchWork(page, listOf(game.title) + game.aliases, game.released) }
                }
            }
    }
}

private suspend fun searchPatchTitles(
    query: GalPatchQuery,
    keepSearchingForId: Boolean,
    search: suspend (String) -> List<GalPatchWork>,
): List<GalPatchWork> {
    val matches = linkedMapOf<Long, GalPatchWork>()
    val expectedNames = query.terms.map(::patchTitleKey).filter(String::isNotEmpty).toSet()
    for (term in query.terms) {
        val found = search(term).filterNot { it.conflictsWith(query) }
        found.firstOrNull { it.hasSharedId(query) }?.let { return listOf(it) }
        found.forEach { matches.getOrPut(it.id) { it } }
        if (!keepSearchingForId && found.any { it.matchesName(expectedNames) }) break
    }
    return matches.values.sortedByDescending { it.matchesName(expectedNames) }
}

private fun GalPatchWork.matchesName(expectedNames: Set<String>): Boolean =
    names.any { patchTitleKey(it) in expectedNames }

private fun patchTitleKey(name: String): String = normalizeNfkc(name).lowercase().filter(Char::isLetterOrDigit)

// Anonymous web routes are implemented by Moyu's own frontend/backend.
// https://github.com/KunMoe/kun-galgame-patch/blob/c4d5183/apps/api/internal/app/router.go
private suspend fun findMoyuPatchWorks(http: AnimeHttp, query: String): List<GalPatchWork> {
    val url = moyuPatchSite.newBuilder().addPathSegments("api/v1/search")
        .addQueryParameter("keywords", query).addQueryParameter("type", "galgame")
        .addQueryParameter("page", "1").addQueryParameter("limit", "24").addQueryParameter("content_limit", "sfw").build()
    val response = http.json(url, AnimeSourceStage.SEARCH, sameOriginRedirects = true)
    check(response.optInt("code", -1) == 0)
    val rows = checkNotNull(response.optJSONObject("data")?.optJSONArray("items"))
    return rows.objects().mapNotNull { row ->
        if (row.optString("content_limit") != "sfw" || !row.optBoolean("is_on_forum")) return@mapNotNull null
        val id = row.optLong("id").takeIf { it > 0 } ?: return@mapNotNull null
        val name = row.optJSONObject("name") ?: return@mapNotNull null
        val titles = listOf("zh-cn", "zh-tw", "display_name", "ja-jp", "en-us", "latin").mapNotNull { language ->
            name.optString(language).trim().take(240).takeIf(String::isNotEmpty)
        }.distinct()
        if (titles.isEmpty()) return@mapNotNull null
        GalPatchWork(id, titles,
            normalizedGalVndbId(row.optString("vndb_id")), row.optInt("bangumi_id").takeIf { it > 0 },
            row.optString("release_date").take(10).takeIf(patchDate::matches))
    }
}

private suspend fun readGalPatches(
    context: PlatformContext,
    provider: GalPatchProvider,
    work: GalPatchWork,
    device: GalDownloadPlatform,
): Result<List<GalPatchResource>> = runPatchLookup(context, provider.catalogue) {
    when (provider) {
        GalPatchProvider.MOYU -> readMoyu(context) { readMoyuPatches(it, work.id, device) }
        GalPatchProvider.FAN -> readFanPatches(context, work, device)
    }.distinctBy(GalPatchResource::url).take(48)
}

private suspend fun readMoyuPatches(http: AnimeHttp, workId: Long, device: GalDownloadPlatform): List<GalPatchResource> {
    val url = moyuPatchSite.newBuilder().addPathSegments("api/v1/patch").addPathSegment(workId.toString())
        .addPathSegment("resource").addQueryParameter("content_limit", "sfw").build()
    val response = http.json(url, AnimeSourceStage.METADATA, sameOriginRedirects = true)
    check(response.optInt("code", -1) == 0)
    val rows = response.optJSONArray("data") ?: if (response.has("data") && response.isNull("data")) {
        return emptyList()
    } else error("补丁来源未返回资源列表。")
    return rows.objects().mapNotNull { row ->
        if (row.optLong("galgame_id") != workId || row.optInt("status", -1) != 0 ||
            !row.patchSupports("platform", device)) return@mapNotNull null
        val id = row.optLong("id").takeIf { it > 0 } ?: return@mapNotNull null
        val name = row.optString("name").trim().take(260).ifBlank { "补丁资源 $id" }
        val link = moyuPatchSite.newBuilder().addPathSegment("resource").addPathSegment(id.toString()).build().toString()
        GalPatchResource(name, link, device, row.patchLabels("type", moyuPatchTypes) +
            row.patchLabels("language", moyuPatchLanguages) +
            listOfNotNull(row.optString("localization_group_name").trim().take(60).takeIf(String::isNotEmpty),
                row.optString("size").trim().take(32).takeIf(String::isNotEmpty),
                row.optString("update_time").take(10).takeIf(patchDate::matches)))
    }
}

private fun JSONObject.patchSupports(field: String, device: GalDownloadPlatform): Boolean {
    val values = optJSONArray(field) ?: return false
    return device in galDeclaredPlatforms((0 until values.length()).map { values.optString(it) })
}

private fun JSONObject.patchLabels(key: String, labels: Map<String, String>): List<String> {
    val items = optJSONArray(key) ?: return emptyList()
    return (0 until items.length()).mapNotNull { index ->
        val token = items.optString(index)
        labels[token] ?: token.takeIf(patchToken::matches)
    }.distinct().take(4)
}

// The forum resolves this association by catalog work ID. Patch page and resource IDs remain in Moyu's namespaces.
// https://github.com/KunMoe/kun-galgame-forum/blob/27bb9dc834ba21b03b0cc330fb0d6b0dfe5af38b/apps/api/internal/galgame/apiv1/register.go#L143
private suspend fun readKungalLinkedPatches(context: PlatformContext, workId: String, device: GalDownloadPlatform): GalLinkedMoyu {
    val url = galKungalCommunitySite.newBuilder().addPathSegments("api/v1/works").addPathSegment(workId)
        .addPathSegment("moyu-patches").build()
    return readGalKungal(context, url, AnimeSourceStage.METADATA) { response ->
        check(response.optString("object") == "list")
        val patchPages = mutableListOf<String>()
        val resources = mutableListOf<GalPatchResource>()
        for (patch in response.getJSONArray("items").objects()) {
            if (patch.optString("object") != "moyu_patch") continue
            val id = patch.optString("id").takeIf(::validKungalCommunityId) ?: continue
            val page = linkedMoyuUrl(patch.optString("web_url"), "galgame", id) ?: continue
            patchPages += page
            patch.getJSONArray("resources").objects().mapNotNullTo(resources) { row -> parseLinkedMoyuResource(row, device) }
        }
        GalLinkedMoyu(resources.distinctBy(GalPatchResource::url).take(48), patchPages.distinct())
    }
}

private fun parseLinkedMoyuResource(resource: JSONObject, device: GalDownloadPlatform): GalPatchResource? {
    if (resource.optString("object") != "moyu_patch_resource" || !resource.patchSupports("platforms", device)) return null
    val id = resource.optString("id").takeIf(::validKungalCommunityId) ?: return null
    val url = linkedMoyuUrl(resource.optString("web_url"), "resource", id) ?: return null
    val name = resource.optString("name").trim().take(300).ifBlank { "补丁资源 $id" }
    val publisher = resource.optJSONObject("publisher")?.let(::parseKungalCommunityAuthor)?.name
    val facts = resource.patchLabels("types", moyuPatchTypes) + resource.patchLabels("languages", moyuPatchLanguages) +
        listOfNotNull(publisher,
            resource.optString("model_name").trim().take(80).takeIf(String::isNotEmpty),
            resource.optString("size").trim().take(64).takeIf(String::isNotEmpty),
            resource.optString("updated_at").take(10).takeIf(patchDate::matches))
    return GalPatchResource(name, url, device, facts)
}

private fun linkedMoyuUrl(raw: String, section: String, id: String): String? {
    val url = raw.takeIf { it.length in 1..512 }?.toHttpUrlOrNull() ?: return null
    return url.takeIf { it.isHttps && it.port == 443 && it.host in setOf("www.moyu.moe", "moyu.moe") &&
        it.username.isEmpty() && it.password.isEmpty() && it.pathSegments.dropLastWhile(String::isEmpty) == listOf(section, id)
    }?.toString()
}

private val moyuPatchTypes = mapOf(
    "manual" to "人工翻译", "ai" to "AI 翻译", "machine_polishing" to "机翻润色", "machine" to "机器翻译",
    "save" to "存档", "fix" to "修正", "mod" to "修改", "image" to "图像", "other" to "其他",
    "crack" to "破解", "r18" to "成人内容", "decensor" to "无码",
)
private val moyuPatchLanguages = mapOf(
    "zh-Hans" to "简体中文", "zh-Hant" to "繁體中文", "ja" to "日本語", "en" to "English", "other" to "其他语言",
)
private fun fanPatchWork(page: String, names: List<String>, date: String? = null): GalPatchWork =
    GalPatchWork(page.substringAfterLast('/').toLong(), names, date = date, fanPage = page)

// 2DFan's work and patch queries share the catalog's official mirror and routing handling.
// GalGear documents the source's resource-card selectors and paths.
// https://github.com/CbShuiMu/GalGear/blob/e2e7c3b/crates/core/src/providers.rs#L456
private suspend fun readFanPatches(context: PlatformContext, work: GalPatchWork, device: GalDownloadPlatform): List<GalPatchResource> {
    val (url, body) = readGalFanPage(context, patchWorkPage(GalPatchProvider.FAN, work))
    return withContext(Dispatchers.Default) {
        val document = Ksoup.parse(body, url.toString())
        if (document.selectFirst("#challenge-form, script[src*='challenge-platform']") != null ||
            document.title().contains("Just a moment", true)) {
            throw AnimeVerificationRequired(GalPatchProvider.FAN.route, AnimeSourceStage.METADATA, "2DFan 要求在原站验证。")
        }
        document.select(".download-card").mapNotNull { card ->
            val anchor = card.selectFirst(".download-card-title a[href]") ?: return@mapNotNull null
            val resource = url.resolve(anchor.attr("href"))?.takeIf(::isGalFanUrl) ?: return@mapNotNull null
            val id = fanDownloadPath.matchEntire(resource.encodedPath)?.groupValues?.get(1) ?: return@mapNotNull null
            val name = anchor.text().trim().take(260).takeIf(String::isNotEmpty) ?: return@mapNotNull null
            // Download cards have a resource title but no verified platform field. A work's platform says nothing about this patch.
            if (galNamedResourcePlatform(name) != device) return@mapNotNull null
            val page = "https://${url.host}/downloads/$id"
            val fields = listOf(".download-card-kind", ".uploader-name", ".download-card-size", ".download-card-date")
            GalPatchResource(name, page, device, fields.mapNotNull { selector ->
                card.selectFirst(selector)?.text()?.trim()?.take(60)?.takeIf(String::isNotEmpty)
            })
        }
    }
}

private suspend fun <T> readMoyu(context: PlatformContext, read: suspend (AnimeHttp) -> T): T {
    val source = GalPatchProvider.MOYU.route
    val routes = DownloadRoutingStore.get(context)
    val route = routes.sourceSnapshot(source)
    val value = withContext(Dispatchers.Default) {
        val http = AnimeHttp(source, route)
        try { read(http) } finally { http.close() }
    }
    check(routes.sourceSnapshot(source) == route)
    return value
}

private class PatchOffline : IllegalStateException()

// The independent Moyu site uses its own AnimeHttp origin. A linked Moyu list is served by Kungal.
private val GalPatchProvider.catalogue get() = GalSource.TWO_D_FAN.takeIf { this == GalPatchProvider.FAN }

private suspend fun <T> runPatchLookup(context: PlatformContext, source: GalSource?, read: suspend () -> T): Result<T> = try {
    if (galOffline(context)) throw PatchOffline()
    val value = withTimeoutOrNull(15_000L) {
        if (source == null) read() else withGalReadLimit(source, read = read)
    } ?: error("补丁来源请求超时。")
    Result.success(value)
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (failure: Exception) {
    Result.failure(failure)
}
