package dev.mangaflow.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.mangaflow.MangaViewModel
import dev.mangaflow.ui.motion.MotionBusyIndicator
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.motion.motionPress
import dev.mangaflow.ui.motion.rememberDelayedBusy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

@Composable
internal fun WorkCenter(
    model: MangaViewModel, local: List<TodayEntry>, library: List<TodayEntry>, position: LazyGridState,
    wide: Boolean, loading: Boolean, query: String, filter: TodayKind?, catalog: OnlineCatalog?,
    onLocal: (TodayEntry) -> Unit, onRemote: (OnlineWork) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val groups = catalog?.groups.orEmpty().filter { filter == null || it.kind == filter }
    val remote = remember(groups) { groups.flatMap { it.rows } }
    // Building a catalogue index can traverse years of history. Never keep a previous
    // snapshot's resume targets alive while the new visibility rules are being indexed.
    var progress by remember(library, catalog != null) { mutableStateOf<WorkProgress?>(null) }
    LaunchedEffect(library, catalog != null) {
        if (catalog != null) progress = withContext(Dispatchers.Default) { WorkProgress(library) }
    }
    val sourceFilters = remember(query, filter, catalog == null) { mutableStateMapOf<TodayKind, String>() }
    val requestedSource = remember(query, filter, catalog == null) { mutableStateMapOf<TodayKind, String>() }
    // Keep the previous rows under the pointer until the requested provider has usable
    // results. A later selection always wins, including "all" during a slow request.
    LaunchedEffect(groups, requestedSource.toMap()) {
        for (group in groups) {
            val id = requestedSource[group.kind] ?: continue
            val source = group.sources.firstOrNull { it.id == id }
            if (source != null && source.keys == null && source.problem == null) continue
            if (!source?.keys.isNullOrEmpty()) sourceFilters[group.kind] = id
            requestedSource.remove(group.kind)
        }
    }
    var expanded by remember(query, filter, catalog == null) { mutableStateOf(setOf<TodayKind>()) }
    var showAll by remember(query, filter, catalog == null) { mutableStateOf(false) }
    var chosen by remember(query, filter) { mutableStateOf<String?>(null) }
    val matchRelations = filter == null && (remote.isNotEmpty() || library.size > 1)
    val relations = remember(query, remote, library, filter) { mutableStateOf<List<RelatedWorks>?>(null) }
    if (matchRelations) {
        LaunchedEffect(relations) {
            // Transliterate once after a burst of keystrokes or provider responses.
            if (query.isNotEmpty()) delay(120)
            relations.value = withContext(Dispatchers.Default) { relatedWorks(query, remote, library) }
        }
    }
    val links = relations.value.orEmpty()
    var showLinks by remember(query, filter) { mutableStateOf(false) }
    val linking = matchRelations && relations.value == null
    if (local.isEmpty() && links.isEmpty() && catalog == null && !loading && !linking) {
        TodayEmpty(if (query.isBlank()) "这个范围还没有收藏或进度" else "本机没有匹配的作品",
            if (query.isBlank()) "输入标题后，可选择专区联网搜索。" else "可试试作者、拼音首字母，或点「联网搜」。")
        return
    }
    TodayGrid(wide, position) {
        if (filter == null && (catalog != null || library.size > 1)) item("relations", span = { GridItemSpan(maxLineSpan) }) {
            val selected = links.firstOrNull { it.key == chosen }
            Column(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                // Keep the results anchored while independent providers arrive. Only an
                // explicit expansion moves the list down to display related works.
                Row(Modifier.fillMaxWidth().heightIn(min = 44.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    val message = when {
                        links.isNotEmpty() -> "发现 ${links.size} 组可能相关的作品"
                        linking || groups.any { it.loading } -> "正在查找跨区作品"
                        catalog != null -> "当前结果未发现跨区关联"
                        else -> "漫画、番剧、轻小说与游戏"
                    }
                    Text(message, Modifier.weight(1f).semantics { heading() },
                        style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (links.isNotEmpty()) MotionTextButton(onClick = { showLinks = !showLinks },
                        modifier = Modifier.heightIn(min = 44.dp)) {
                        Text(if (showLinks) "收起关联" else "查看关联")
                    }
                }
                if (showLinks && links.isNotEmpty()) {
                    LazyRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(links, key = { it.key }) { group ->
                            RelationTile(group, selected == group, wide) {
                                chosen = if (selected == group) null else group.key
                            }
                        }
                    }
                    if (selected != null) {
                        Text(selected.reason, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                        selected.local.forEach { work -> key("local", work.key) { TodayLine(work, null, onLocal) } }
                        selected.online.forEach { work -> key("online", work.key) { OnlineLine(model, work, onRemote) } }
                    }
                }
            }
        }
        if (local.isNotEmpty()) {
            val limit = if (wide) 4 else 2
            val collapse = catalog != null && local.size > limit
            item("personal", span = { GridItemSpan(maxLineSpan) }) {
                Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("本机 · ${local.size}", Modifier.weight(1f).semantics { heading() },
                        style = MaterialTheme.typography.titleMedium)
                    if (collapse) MotionTextButton(onClick = { showAll = !showAll }) {
                        Text(if (showAll) "收起" else "展开全部")
                    }
                }
            }
            items(if (collapse && !showAll) local.take(limit) else local, key = { "personal:" + it.key },
                contentType = { "local" }) { TodayLine(it, null, onLocal) }
        } else if (loading) item("local-busy", span = { GridItemSpan(maxLineSpan) }) {
            Box(Modifier.fillMaxWidth().height(48.dp), contentAlignment = Alignment.Center) {
                if (rememberDelayedBusy(true)) MotionBusyIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            }
        }
        groups.forEach { group ->
            val medium = group.kind
            val source = group.sources.firstOrNull { it.id == sourceFilters[medium] && !it.keys.isNullOrEmpty() }
            val rows = source?.keys?.let { keys -> group.rows.filter { it.key in keys } } ?: group.rows
            val limit = if (filter != null) Int.MAX_VALUE else if (wide) 4 else 3
            val all = medium in expanded
            item("headline:$medium", span = { GridItemSpan(maxLineSpan) }) {
                OnlineHeading(group, source, onSource = { id ->
                    requestedSource.remove(medium)
                    if (id == null) sourceFilters.remove(medium) else sourceFilters[medium] = id
                }, onRequest = { id ->
                    if (id == null) requestedSource.remove(medium) else requestedSource[medium] = id
                    catalog?.request?.invoke(medium, id)
                })
            }
            items(if (all) rows else rows.take(limit), key = { "remote:" + it.key },
                contentType = { "remote" }) { work -> OnlineLine(model, work, onRemote, progress?.get(work), onLocal) }
            if (rows.size > limit) item("more:$medium", span = { GridItemSpan(maxLineSpan) }) {
                MotionTextButton(onClick = { expanded = if (all) expanded - medium else expanded + medium },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp)) {
                    Text(if (all) "收起${medium.label}" else "查看其余 ${rows.size - limit} 项")
                    Icon(if (all) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null, Modifier.size(18.dp))
                }
            }
        }
    }
}

@Composable
private fun RelationTile(group: RelatedWorks, open: Boolean, wide: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val kinds = (group.local.map { it.kind } + group.online.map { it.kind }).distinct()
    Column(Modifier.width(if (wide) 252.dp else 208.dp).clip(RoundedCornerShape(14.dp))
        .background(if (open) colors.primaryContainer else colors.surfaceContainerHigh)
        .preferencePointerSurface(interaction).motionPress(interaction)
        .semantics { selected = open }
        .clickable(interaction, null, role = Role.Button, onClickLabel = if (open) "收起" else "查看关联作品", onClick = onClick)
        .padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(group.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
            color = if (open) colors.onPrimaryContainer else colors.onSurface,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(kinds.joinToString(" · ") { it.label }, maxLines = 1, overflow = TextOverflow.Ellipsis,
            color = if (open) colors.onPrimaryContainer else colors.primary, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun OnlineHeading(
    group: OnlineGroup, source: OnlineSourceStatus?,
    onSource: (String?) -> Unit, onRequest: (String?) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val status = when {
        source != null -> "${source.name} · ${source.status}"
        group.loading && group.rows.isEmpty() -> "查询中"
        group.rows.isNotEmpty() -> "${group.rows.size} 项"
        group.error != null -> "未取得结果"
        else -> "未找到匹配项"
    }
    Row(Modifier.padding(top = 16.dp, bottom = 4.dp).fillMaxWidth().heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("${group.kind.label} · $status", Modifier.semantics { heading(); liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.titleMedium)
            if (group.sources.size > 1) Text(group.sources.filter { it.requested }.joinToString("  ") { "${it.name} ${it.status}" },
                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            group.error?.let { Text(it, color = colors.error, style = MaterialTheme.typography.bodySmall) }
        }
        if (rememberDelayedBusy(group.loading)) {
            MotionBusyIndicator(Modifier.size(18.dp), strokeWidth = 1.5.dp)
        }
        if (group.sources.size > 1) {
            var menu by remember(group.kind) { mutableStateOf(false) }
            Box {
                MotionTextButton(onClick = { menu = true }) {
                    Text(if (group.sources.any { !it.requested }) "更多来源" else "来源")
                    Icon(Icons.Outlined.ExpandMore, null, Modifier.size(16.dp))
                }
                AnchoredActionMenu(menu, if (menu) buildList {
                    add(ActionMenuEntry("全部结果 · ${group.rows.size} 项", selected = source == null) { onSource(null) })
                    for (item in group.sources) {
                        val query = !item.requested || item.problem != null
                        val label = when {
                            !item.requested -> "搜索 · ${item.name}"
                            item.problem != null -> "重试 · ${item.name}"
                            else -> "${item.name} · ${item.status}"
                        }
                        add(ActionMenuEntry(label, enabled = if (query) !group.offline else !item.keys.isNullOrEmpty(),
                            selected = if (query) null else item.id == source?.id) {
                            if (query) onRequest(item.id) else onSource(item.id)
                        })
                    }
                } else emptyList(), { menu = false })
            }
        } else if (group.error != null && !group.loading && !group.offline) {
            MotionTextButton(onClick = { onRequest(null) }) { Text("重试") }
        }
    }
}

@Composable
private fun OnlineLine(
    model: MangaViewModel, work: OnlineWork, open: (OnlineWork) -> Unit,
    local: TodayEntry? = null, onLocal: ((TodayEntry) -> Unit)? = null,
) {
    val interaction = remember(work.key) { MutableInteractionSource() }
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
        .preferencePointerSurface(interaction).motionPress(interaction, pressedScale = .985f)
        .clickable(interaction, null, role = Role.Button, onClickLabel = "查看详情") { open(work) }
        .padding(horizontal = 6.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        OnlineCover(work, model, Modifier.width(64.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(8.dp)))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(work.kind.label + " · " + work.source, color = colors.primary, maxLines = 1,
                overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium)
            Text(work.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (work.subtitle.isNotBlank()) Text(work.subtitle, color = colors.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (local != null) {
                val detail = local.position.takeIf { local.lastAt > 0L || local.durationMillis > 0L }
                val label = when {
                    !detail.isNullOrBlank() -> "本机 · $detail"
                    local.kind == TodayKind.GAME -> "已入库"
                    local.saved -> "已收藏"
                    else -> "有本机记录"
                }
                Text(label, color = colors.tertiary, style = MaterialTheme.typography.labelMedium,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        if (local != null && local.resume && onLocal != null)
            MotionTextButton(onClick = { onLocal(local) }) { Text(local.action) }
    }
}
