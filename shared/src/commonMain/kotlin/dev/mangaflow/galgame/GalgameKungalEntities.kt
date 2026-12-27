package dev.mangaflow.galgame

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Spacer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.mangaflow.anime.sources.AnimeSourceStage
import dev.mangaflow.anime.sources.animePublicUrl
import dev.mangaflow.anime.sources.objects
import dev.mangaflow.anime.sources.text
import dev.mangaflow.data.reviewPlainText
import dev.mangaflow.json.JSONObject
import dev.mangaflow.net.HttpUrl.Companion.toHttpUrlOrNull
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.platform.PlatformNotices
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive

private val galKungalEntitySite = animePublicUrl("https://www.kungal.com/")
private val galKungalEntityCursor = Regex("cur_[A-Za-z0-9_-]{1,508}")
private val galKungalEntityImageHosts = setOf("image.kungal.iloveren.link", "image.kungal.com", "images.vndb.org")
private const val KUNGAL_ENTITY_PAGE_SIZE = 20
private const val KUNGAL_ENTITY_NUMBERED_LIMIT = 10_000

private enum class KungalEntityKind(
    val path: String,
    val route: String,
    val wireType: String,
    val title: String,
    val worksTitle: String,
    val collection: String = "works",
    val itemType: String = "work",
    val cursorPaged: Boolean = false,
) {
    CHARACTER("character", "characters", "character", "角色", "登场作品", "appearances", "appearance", true),
    STAFF("staff", "credit-names", "credit_name", "制作人员", "参与作品", "credits", "credit", true),
    COMPANY("official", "companies", "company", "会社", "公司作品", itemType = "company_work"),
    SERIES("series", "series", "series", "系列", "系列作品"),
    ENGINE("engine", "engines", "engine", "引擎", "使用此引擎的作品"),
    TAG("tag", "tags", "tag", "标签", "含此标签的作品"),
}

private data class KungalEntity(val kind: KungalEntityKind, val id: String) {
    val page: String get() = "https://www.kungal.com/galgame/${kind.path}/$id"
    fun api() = galKungalEntitySite.newBuilder().addPathSegments("api/v1").addPathSegment(kind.route).addPathSegment(id)
}

private fun galKungalEntity(url: String): KungalEntity? {
    val page = url.toHttpUrlOrNull()?.takeIf { it.isHttps && it.port == 443 && it.username.isEmpty() &&
        it.password.isEmpty() && it.host in setOf("www.kungal.com", "kungal.com") && it.query == null && it.fragment == null }
        ?: return null
    val parts = page.pathSegments.dropLastWhile(String::isEmpty)
    if (parts.size != 3 || parts[0] != "galgame") return null
    val kind = KungalEntityKind.entries.firstOrNull { it.path == parts[1] } ?: return null
    val id = parts[2].takeIf(::isKungalEntityId) ?: return null
    return KungalEntity(kind, id)
}

private fun isKungalEntityId(value: String): Boolean =
    value.toLongOrNull()?.let { it > 0 && it.toString() == value } == true

internal fun isGalKungalEntityPage(url: String): Boolean = galKungalEntity(url) != null

private data class KungalEntityProfile(
    val name: String,
    val images: List<String>,
    val description: String?,
    val facts: List<GalWorkFact>,
    val links: List<GalWorkLink>,
)

private data class KungalEntityWork(val game: GalOnlineGame, val description: String?)
private data class KungalEntityPosition(val page: Int = 1, val cursor: String? = null)
private data class KungalEntityPage(
    val position: KungalEntityPosition,
    val works: List<KungalEntityWork>,
    val next: KungalEntityPosition?,
    val total: Int?,
    val lowerBound: Boolean,
)

private suspend fun readKungalEntity(context: PlatformContext, entity: KungalEntity): KungalEntityProfile {
    val kind = entity.kind
    val url = entity.api().apply {
        if (kind == KungalEntityKind.CHARACTER || kind == KungalEntityKind.TAG) addQueryParameter("include_nsfw", "false")
    }.build()
    return readGalKungal(context, url, AnimeSourceStage.METADATA) { row ->
        check(row.text("object") == kind.wireType && row.text("id") == entity.id && !row.optBoolean("is_sexual")) {
            "鲲站没有返回当前条目的资料。"
        }
        val name = kungalLocalizedName(row).takeIf(String::isNotEmpty) ?: error("鲲站未返回名称。")
        val images = when (kind) {
            KungalEntityKind.CHARACTER -> listOfNotNull(kungalEntityImage(row, "image"), kungalEntityImage(row, "figure"))
            KungalEntityKind.STAFF -> listOfNotNull(kungalEntityImage(row, "photo"))
            KungalEntityKind.COMPANY -> listOfNotNull(kungalEntityImage(row, "logo"))
            else -> emptyList()
        }.distinct()
        val description = kungalDescriptions(row).firstOrNull()?.text?.take(3_500)
            ?: reviewPlainText(row.text("description").take(6_000)).take(3_500).takeIf(String::isNotEmpty)
        KungalEntityProfile(name, images, description, kungalEntityFacts(row, kind, name), kungalEntityLinks(row))
    }
}

private fun kungalEntityImage(row: JSONObject, key: String): String? {
    val image = row.optJSONObject(key) ?: return null
    val sexual = image.text("sexual")
    if (sexual != "safe" && !(sexual.isEmpty() && key in setOf("photo", "logo"))) return null
    val url = galPublicWorkUrl(image.text("url"))?.toHttpUrlOrNull() ?: return null
    return url.takeIf { it.port == 443 && it.host in galKungalEntityImageHosts }?.toString()
}

private fun kungalEntityFacts(row: JSONObject, kind: KungalEntityKind, name: String): List<GalWorkFact> = buildList {
    fun addFact(label: String, value: String?) {
        if (!value.isNullOrBlank()) add(GalWorkFact(label, value))
    }
    val aliases = row.optJSONArray("aliases")?.let { array ->
        (0 until minOf(array.length(), 60)).mapNotNull { index ->
            (array.opt(index) as? String)?.trim()?.take(120)?.takeIf { it.isNotEmpty() && it != name }
        }
    }.orEmpty()
    addFact("名称", row.text("display_name").take(120).takeUnless { it == name })
    addFact("别名", aliases.distinct().take(12).joinToString(" · "))
    addFact("语言", row.text("lang").take(35))
    when (kind) {
        KungalEntityKind.CHARACTER -> {
            val traits = row.entityRows("traits").filter {
                it.text("spoiler") == "none" && !it.optBoolean("is_sexual") && !it.optBoolean("is_lie")
            }
            addFact("角色特征", entityNames(traits).joinToString(" · "))
        }
        KungalEntityKind.STAFF -> addFact("其他署名", entityNames(row.entityRows("siblings")).joinToString(" · "))
        KungalEntityKind.COMPANY -> addFact("类型", when (val type = row.text("company_kind")) {
            "game_brand" -> "游戏品牌"
            "bunko" -> "文库"
            "publisher" -> "发行商"
            "anime_studio" -> "动画制作公司"
            "doujin_circle" -> "同人社团"
            "group" -> "集团"
            else -> type.take(40)
        })
        KungalEntityKind.SERIES -> addFact("鲲站收录", row.optInt("listed_work_count").takeIf { it > 0 }?.let { "$it 部" })
        KungalEntityKind.TAG -> {
            addFact("上级标签", entityNames(row.entityRows("parent_tags").filterNot { it.optBoolean("is_sexual") }).joinToString(" · "))
            addFact("下级标签", entityNames(row.entityRows("subtags").filterNot { it.optBoolean("is_sexual") }).joinToString(" · "))
        }
        KungalEntityKind.ENGINE -> Unit
    }
}

private fun kungalEntityLinks(row: JSONObject): List<GalWorkLink> = row.entityRows("links").mapNotNull { entry ->
    val url = galPublicWorkUrl(entry.text("url")) ?: return@mapNotNull null
    val name = when (val key = entry.text("site")) {
        "official_site" -> "官方网站"
        "vndb" -> "VNDB"
        "bangumi" -> "Bangumi"
        "wikipedia" -> "维基百科"
        "twitter" -> "X / Twitter"
        else -> key.take(64).ifBlank { "资料链接" }
    }
    GalWorkLink(name, url)
}.distinctBy { it.url }.take(10)

private fun JSONObject.entityRows(key: String): List<JSONObject> = optJSONArray(key)?.objects().orEmpty().take(80)

private fun entityNames(rows: List<JSONObject>): List<String> = rows.map { kungalLocalizedName(it, 90) }
    .filter(String::isNotEmpty).distinct().take(18)

private suspend fun readKungalEntityWorks(
    context: PlatformContext,
    entity: KungalEntity,
    position: KungalEntityPosition,
): KungalEntityPage {
    val kind = entity.kind
    val url = entity.api().addPathSegment(kind.collection).addQueryParameter("include_nsfw", "false")
        .addQueryParameter("limit", KUNGAL_ENTITY_PAGE_SIZE.toString()).apply {
            if (kind.cursorPaged) {
                if (position.page == 1) addQueryParameter("include_total", "true")
                position.cursor?.let { addQueryParameter("cursor", it) }
            } else {
                addQueryParameter("page", position.page.toString())
                addQueryParameter("include_all_original_languages", "true")
            }
        }.build()
    return readGalKungal(context, url, AnimeSourceStage.METADATA) { response ->
        check(response.text("object") == "list") { "鲲站没有返回作品列表。" }
        val rows = response.optJSONArray("items") ?: error("鲲站没有返回作品列表。")
        val works = rows.objects().take(KUNGAL_ENTITY_PAGE_SIZE).mapNotNull { row -> parseKungalEntityWork(row, kind) }
        val total = response.optInt("total", -1).takeIf { it >= 0 }
        val lowerBound = response.text("total_relation") == "gte"
        val next = if (kind.cursorPaged) {
            val cursor = response.text("next_cursor")
            if (cursor.isEmpty()) null else {
                check(galKungalEntityCursor.matches(cursor) && cursor != position.cursor) { "鲲站返回了异常的翻页位置。" }
                KungalEntityPosition(position.page + 1, cursor)
            }
        } else {
            val consumed = position.page * KUNGAL_ENTITY_PAGE_SIZE
            val more = (total != null && consumed < total) || (lowerBound && rows.length() == KUNGAL_ENTITY_PAGE_SIZE)
            if (more && consumed < KUNGAL_ENTITY_NUMBERED_LIMIT) {
                KungalEntityPosition(position.page + 1)
            } else null
        }
        KungalEntityPage(position, works, next, total, lowerBound)
    }
}

private fun parseKungalEntityWork(row: JSONObject, kind: KungalEntityKind): KungalEntityWork? {
    if (row.text("object") != kind.itemType) return null
    val work = if (kind.itemType == "work") row else row.optJSONObject("work_summary") ?: return null
    if (work.text("object") != "work" || work.optBoolean("is_nsfw")) return null
    val game = kungalOnlineGame(work) ?: return null
    val notes = when (kind) {
        KungalEntityKind.CHARACTER -> entityNames(row.entityRows("voices")).joinToString("、").takeIf(String::isNotEmpty)?.let { "声优 $it" }
        KungalEntityKind.STAFF -> {
            val roles = row.entityRows("credit_roles").map { it.text("display_name", "role_key").take(80) }
                .filter(String::isNotEmpty).distinct().take(12).joinToString("、")
            val characters = entityNames(row.entityRows("characters")).joinToString("、").takeIf(String::isNotEmpty)
            listOfNotNull(roles.takeIf(String::isNotEmpty), characters?.let { "配音 $it" }).joinToString(" · ")
        }
        KungalEntityKind.COMPANY -> row.optJSONObject("via_company")?.let { kungalLocalizedName(it, 90) }
            ?.takeIf(String::isNotEmpty)?.let { "经品牌 $it" }
        else -> null
    }
    return KungalEntityWork(game, notes?.takeIf(String::isNotEmpty))
}

@Composable
internal fun GalKungalEntityPage(url: String, onWork: (GalOnlineGame) -> Unit, onDismiss: () -> Unit) {
    val entity = galKungalEntity(url) ?: return
    val context = LocalMangaContext.current
    val openWebsite = LocalGalWebsiteOpener.current
    var profile by remember(context, entity) { mutableStateOf<KungalEntityProfile?>(null) }
    var profileAttempt by remember(context, entity) { mutableStateOf(0) }
    var profileError by remember(context, entity, profileAttempt) { mutableStateOf(false) }
    var position by remember(context, entity) { mutableStateOf(KungalEntityPosition()) }
    var positions by remember(context, entity) { mutableStateOf(listOf(KungalEntityPosition())) }
    var page by remember(context, entity) { mutableStateOf<KungalEntityPage?>(null) }
    var workCount by remember(context, entity) { mutableStateOf<Int?>(null) }
    var countIsLowerBound by remember(context, entity) { mutableStateOf(false) }
    var worksAttempt by remember(context, entity) { mutableStateOf(0) }
    var worksLoading by remember(context, entity, position, worksAttempt) { mutableStateOf(true) }
    var worksError by remember(context, entity, position, worksAttempt) { mutableStateOf(false) }
    val visible = LocalGalDetailReads.current

    LaunchedEffect(context, entity, profileAttempt, visible) {
        if (!visible || profile != null || profileError) return@LaunchedEffect
        try {
            check(!galOffline(context))
            val result = withGalReadLimit(GalSource.KUNGAL) { readKungalEntity(context, entity) }
            ensureActive()
            profile = result
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            ensureActive()
            profileError = true
        }
    }
    LaunchedEffect(context, entity, position, worksAttempt, visible) {
        if (!visible || !worksLoading) return@LaunchedEffect
        val requested = position
        try {
            check(!galOffline(context))
            val result = withGalReadLimit(GalSource.KUNGAL) { readKungalEntityWorks(context, entity, requested) }
            ensureActive()
            val cursor = result.next?.cursor
            check(cursor == null || positions.take(requested.page).none { it.cursor == cursor }) { "鲲站返回了重复的翻页位置。" }
            if (result.total != null) {
                workCount = result.total
                countIsLowerBound = result.lowerBound
            }
            page = result
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            ensureActive()
            worksError = true
        }
        worksLoading = false
    }

    fun open(pageUrl: String, title: String) {
        if (!openWebsite(pageUrl, title)) PlatformNotices.show("无法打开网页。")
    }

    GalPanel(profile?.name ?: entity.kind.title, onDismiss, footer = {
        MotionTextButton(onClick = { open(entity.page, profile?.name ?: entity.kind.title) }) { Text("打开鲲站原页") }
    }) {
        val current = profile
        when {
            current != null -> {
                KungalEntityProfileContent(current, ::open)
                Spacer(Modifier.height(6.dp))
                val count = workCount?.let { "$it${if (countIsLowerBound) "+" else ""}" }
                Text(listOfNotNull(entity.kind.worksTitle, count).joinToString(" · "), style = MaterialTheme.typography.titleMedium)
                val currentPage = page?.takeIf { it.position == position }
                val works = remember(currentPage) { currentPage?.works.orEmpty().distinctBy { it.game.stageId } }
                if (!worksLoading && !worksError) works.forEach { row -> key(row.game.stageId) { KungalEntityWorkRow(row, onWork) } }
                when {
                    worksLoading -> Text("正在加载作品…", style = MaterialTheme.typography.bodySmall)
                    worksError -> MotionTextButton(onClick = { worksAttempt++ }) { Text("重新加载作品") }
                    currentPage != null && works.isEmpty() -> Text("此页暂无可显示的作品。", style = MaterialTheme.typography.bodySmall)
                }
                if (position.page > 1 || currentPage?.next != null) Row(horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    val previous = positions.getOrNull(position.page - 2)
                    if (previous != null) MotionTextButton(enabled = !worksLoading, onClick = { position = previous }) { Text("上一页") }
                    Text("第 ${position.page} 页", style = MaterialTheme.typography.bodySmall)
                    val next = currentPage?.next
                    if (next != null && !worksError) MotionTextButton(enabled = !worksLoading, onClick = {
                        positions = positions.take(position.page) + next
                        position = next
                    }) { Text("下一页") }
                }
            }
            profileError -> MotionTextButton(onClick = { profileAttempt++ }) { Text("重新加载${entity.kind.title}资料") }
            else -> Text("正在加载${entity.kind.title}资料…", style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun KungalEntityProfileContent(profile: KungalEntityProfile, onLink: (String, String) -> Unit) {
    if (profile.images.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        profile.images.forEach { image ->
            GalDetailImage(model = image, description = profile.name, contentScale = ContentScale.Fit,
                modifier = Modifier.width(110.dp).height(132.dp).clip(RoundedCornerShape(12.dp)))
        }
    }
    profile.description?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
    profile.facts.forEach { fact ->
        Text("${fact.label} · ${fact.value}", style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    profile.links.forEach { link ->
        link.url?.let { url -> MotionTextButton(onClick = { onLink(url, link.label) }) { Text(link.label) } }
    }
}

@Composable
private fun KungalEntityWorkRow(row: KungalEntityWork, onWork: (GalOnlineGame) -> Unit) {
    MotionTextButton(onClick = { onWork(row.game) }, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            row.game.cover?.let { cover ->
                GalDetailImage(model = cover, description = null, contentScale = ContentScale.Crop,
                    modifier = Modifier.width(46.dp).height(58.dp).clip(RoundedCornerShape(6.dp)))
            }
            Column(Modifier.weight(1f)) {
                Text(row.game.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val note = listOfNotNull(row.description, row.game.released).joinToString(" · ")
                if (note.isNotEmpty()) Text(note, style = MaterialTheme.typography.bodySmall, maxLines = 2,
                    overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
