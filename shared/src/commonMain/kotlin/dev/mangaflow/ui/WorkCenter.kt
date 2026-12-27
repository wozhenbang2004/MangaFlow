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
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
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
    state: WorkCenterState, scope: Int, wide: Boolean, loading: Boolean,
    query: String, filter: TodayKind?, catalog: OnlineCatalog?,
    onLocal: (TodayEntry) -> Unit, onRemote: (OnlineWork) -> Unit,
) {
    val groups = catalog?.groups.orEmpty().filter { filter == null || it.kind == filter }
    val remote = remember(groups) { groups.flatMap { it.rows } }
    // Building a catalogue index can traverse years of history. Never keep a previous
    // snapshot's resume targets alive while the new visibility rules are being indexed.
    val games = if (catalog != null && model.galLibrary.isInitialized()) model.galLibrary.value.items.orEmpty() else emptyList()
    var progress by remember(library, games, remote) { mutableStateOf<WorkProgress?>(null) }
    LaunchedEffect(library, games, remote) {
        if (remote.isNotEmpty()) progress = withContext(Dispatchers.Default) { WorkProgress(library, games, remote) }
    }
    val sourceFilters = state.sourceFilters
    val requestedSource = remember(state) { mutableStateMapOf<TodayKind, String>() }
    // Keep the previous rows under the pointer until the requested provider has usable
    // results. A later selection always wins, including "all" during a slow request.
    LaunchedEffect(groups, requestedSource.toMap()) {
        for (group in groups) {
            val id = requestedSource[group.kind] ?: continue
            val source = group.sources.firstOrNull { it.id == id }
            if (source != null && source.loading) continue
            if (!source?.keys.isNullOrEmpty()) sourceFilters[group.kind] = id
            requestedSource.remove(group.kind)
        }
    }
    val expanded = state.expanded
    val showAll = state.showAll
    val chosen = state.chosen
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
    val showLinks = state.showLinks
    val linking = matchRelations && relations.value == null
    if (local.isEmpty() && links.isEmpty() && catalog == null && !loading && !linking) {
        TodayEmpty(if (query.isBlank()) "这个范围还没有收藏或进度" else "本机没有匹配的作品",
            if (query.isBlank()) "输入标题后，可选择专区联网搜索。" else "可试试作者、拼音首字母，或点「联网搜」。")
        return
    }
    val hasRelations = filter == null && (catalog != null || library.size > 1)
    val selected = if (showLinks) links.firstOrNull { it.key == chosen } else null
    val localLimit = if (wide) 4 else 2
    val collapse = catalog != null && local.size > localLimit
    val personal = if (collapse && !showAll) local.take(localLimit) else local
    val sections = groups.map { group ->
        val source = group.sources.firstOrNull { it.id == sourceFilters[group.kind] && !it.keys.isNullOrEmpty() }
        val rows = source?.keys?.let { keys -> group.rows.filter { it.key in keys } } ?: group.rows
        val limit = if (filter != null) Int.MAX_VALUE else if (wide) 4 else 3
        WorkSection(group, source, rows, limit, group.kind in expanded)
    }

    // Resolve the previous visible key after each independent library has published.
    // Never pull a user back after they started scrolling during a slow return.
    var restore by remember(position) { mutableStateOf(state.position(scope)) }
    val anchor = restore
    if (anchor != null) {
        val waiting = loading || groups.any { it.loading && it.sources.isEmpty() } || (showLinks && linking)
        LaunchedEffect(position, waiting, position.isScrollInProgress) {
            if (position.isScrollInProgress) restore = null
            else if (!waiting) {
                val keys = buildList {
                    if (hasRelations) add("relations")
                    if (selected != null) {
                        selected.local.forEach { add("linked:" + it.key) }
                        selected.online.forEach { add("linked-remote:" + it.key) }
                    }
                    if (personal.isNotEmpty()) add("personal")
                    personal.forEach { add("personal:" + it.key) }
                    for (section in sections) {
                        add("headline:${section.group.kind}")
                        section.visible.forEach { add("remote:" + it.key) }
                        if (section.more) add("more:${section.group.kind}")
                    }
                }
                val index = anchor.key?.let { keys.indexOf(it) }?.takeIf { it >= 0 } ?: anchor.index
                if (keys.isNotEmpty()) position.scrollToItem(index.coerceIn(keys.indices), anchor.offset)
                restore = null
            }
        }
    }
    TodayGrid(wide, position) {
        if (hasRelations) item("relations", span = { GridItemSpan(maxLineSpan) }) {
            RelationShelf(model, links, selected, wide, showLinks, linking || groups.any { it.loading },
                onToggle = {
                    if (!showLinks && links.none { it.key == chosen }) state.chosen = links.firstOrNull()?.key
                    state.showLinks = !showLinks
                },
                onSelect = { state.chosen = if (chosen == it.key) null else it.key })
        }
        if (selected != null) {
            items(selected.local, key = { "linked:" + it.key }, contentType = { "local" }) {
                TodayLine(it, it.subtitle, onLocal)
            }
            items(selected.online, key = { "linked-remote:" + it.key }, contentType = { "remote" }) {
                OnlineLine(model, it, onRemote, progress?.get(it), onLocal)
            }
        }
        if (local.isNotEmpty()) {
            item("personal", span = { GridItemSpan(maxLineSpan) }) {
                Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("本机 · ${local.size}", Modifier.weight(1f).semantics { heading() },
                        style = MaterialTheme.typography.titleMedium)
                    if (collapse) MotionTextButton(onClick = { state.showAll = !showAll }) {
                        Text(if (showAll) "收起" else "其余 ${local.size - localLimit} 部")
                    }
                }
            }
            items(personal, key = { "personal:" + it.key }, contentType = { "local" }) { entry ->
                TodayLine(entry, entry.subtitle.takeIf { entry.resume }, onLocal)
            }
        } else if (loading) item("local-busy", span = { GridItemSpan(maxLineSpan) }) {
            Box(Modifier.fillMaxWidth().height(48.dp), contentAlignment = Alignment.Center) {
                if (rememberDelayedBusy(true)) MotionBusyIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            }
        }
        sections.forEach { section ->
            val group = section.group
            val medium = group.kind
            item("headline:$medium", span = { GridItemSpan(maxLineSpan) }) {
                OnlineHeading(group, section.source, onSource = { id ->
                    requestedSource.remove(medium)
                    if (id == null) sourceFilters.remove(medium) else sourceFilters[medium] = id
                }, onRequest = { id ->
                    if (id == null) requestedSource.remove(medium) else requestedSource[medium] = id
                    catalog?.request?.invoke(medium, id)
                })
            }
            items(section.visible, key = { "remote:" + it.key },
                contentType = { "remote" }) { work -> OnlineLine(model, work, onRemote, progress?.get(work), onLocal) }
            if (section.more) item("more:$medium", span = { GridItemSpan(maxLineSpan) }) {
                MotionTextButton(onClick = {
                    state.expanded = if (section.all) expanded - medium else expanded + medium
                }, modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp)) {
                    Text(if (section.all) "收起${medium.label}" else "查看其余 ${section.rows.size - section.limit} 项")
                    Icon(if (section.all) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null, Modifier.size(18.dp))
                }
            }
        }
    }
}

private class WorkSection(
    val group: OnlineGroup, val source: OnlineSourceStatus?, val rows: List<OnlineWork>, val limit: Int, val all: Boolean,
) {
    val visible = if (all || rows.size <= limit) rows else rows.take(limit)
    val more = rows.size > limit
}

@Composable
private fun RelationShelf(
    model: MangaViewModel, links: List<RelatedWorks>, selected: RelatedWorks?, wide: Boolean, expanded: Boolean,
    busy: Boolean, onToggle: () -> Unit, onSelect: (RelatedWorks) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val active = links.isNotEmpty()
    val open = expanded && active
    val interaction = remember { MutableInteractionSource() }
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp).clip(RoundedCornerShape(20.dp))
        .background(Brush.horizontalGradient(listOf(colors.primaryContainer.copy(alpha = .62f),
            colors.tertiaryContainer.copy(alpha = .38f), colors.surfaceContainer)))) {
        Row(Modifier.fillMaxWidth().preferencePointerSurface(interaction)
            .clickable(interaction, null, enabled = active, role = Role.Button,
                onClickLabel = if (open) "收起关联作品" else "展开关联作品", onClick = onToggle)
            .motionPress(interaction, enabled = active, pressedScale = .99f)
            .heightIn(min = 76.dp).padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (active) {
                val first = selected ?: links.first()
                RelationPosters(model, first)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(if (active) "跨区关联 · ${links.size} 组" else "跨区关联",
                    Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium,
                    color = colors.onSurface, fontWeight = FontWeight.SemiBold)
                val detail = when {
                    selected != null -> selected.title + " · " + selected.reason
                    active -> links.first().title + " · " + links.first().reason
                    busy -> "正在对照作品名、原名和系列资料"
                    else -> "暂未发现跨区关联"
                }
                Text(detail, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (active) Icon(if (open) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                null, tint = colors.primary)
        }
        if (open) {
            LazyRow(Modifier.fillMaxWidth(), contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(links, key = { it.key }) { group ->
                    RelationTile(group, selected?.key == group.key, wide) { onSelect(group) }
                }
            }
        }
    }
}

@Composable
private fun RelationPosters(model: MangaViewModel, group: RelatedWorks) {
    val local = group.local.distinctBy { it.kind }.take(3)
    val kinds = local.map { it.kind }
    val remote = group.online.filterNot { it.kind in kinds }.distinctBy { it.kind }.take(3 - local.size)
    val count = local.size + remote.size
    val colors = MaterialTheme.colorScheme
    Box(Modifier.width((40 + (count - 1) * 16).dp).height(56.dp)) {
        for (index in 0 until count) {
            Box(Modifier.offset(x = (16 * index).dp).size(40.dp, 56.dp)
                .background(colors.surface, RoundedCornerShape(8.dp)).padding(2.dp)
                .clip(RoundedCornerShape(6.dp)).background(colors.surfaceContainerHigh)) {
                if (index < local.size) TodayCover(local[index], Modifier.fillMaxSize())
                else OnlineCover(remote[index - local.size], model, Modifier.fillMaxSize())
            }
        }
    }
}

@Composable
private fun RelationTile(group: RelatedWorks, open: Boolean, wide: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val kinds = (group.local.map { it.kind } + group.online.map { it.kind }).distinct()
    Column(Modifier.width(if (wide) 230.dp else 186.dp).clip(RoundedCornerShape(14.dp))
        .background(if (open) colors.primary else colors.surface)
        .preferencePointerSurface(interaction).motionPress(interaction)
        .semantics { selected = open }
        .clickable(interaction, null, role = Role.Button, onClickLabel = if (open) "收起" else "查看关联作品", onClick = onClick)
        .padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(group.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
            color = if (open) colors.onPrimary else colors.onSurface,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(kinds.joinToString(" · ") { it.label }, maxLines = 1, overflow = TextOverflow.Ellipsis,
            color = if (open) colors.onPrimary else colors.primary, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun OnlineHeading(
    group: OnlineGroup, source: OnlineSourceStatus?,
    onSource: (String?) -> Unit, onRequest: (String?) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val failed = group.sources.count { it.problem != null }
    val retrySource = source?.takeIf { it.problem != null && !it.loading }
    val retry = !group.offline && (failed > 0 || group.error != null && group.sources.isEmpty() && !group.loading)
    val status = when {
        source != null -> "${source.name} · ${source.status}"
        group.loading && group.rows.isEmpty() -> "查询中"
        group.rows.isNotEmpty() -> "${group.rows.size} 项"
        group.error != null -> "未取得结果"
        else -> "未找到匹配项"
    }
    Column(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 4.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("${group.kind.label} · $status", Modifier.weight(1f).semantics {
                heading()
                liveRegion = LiveRegionMode.Polite
            }, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (rememberDelayedBusy(group.loading)) MotionBusyIndicator(Modifier.size(16.dp), strokeWidth = 1.5.dp)
            if (retry) MotionTextButton(onClick = { onRequest(retrySource?.id) }, modifier = Modifier.heightIn(min = 44.dp)) {
                Icon(Icons.Outlined.Refresh, null, Modifier.size(16.dp))
                Text(when {
                    retrySource != null -> "重试此来源"
                    failed > 1 -> "重试 $failed 个来源"
                    else -> "重试"
                })
            }
        }
        if (group.sources.size > 1) DirectoryOptions(group, source, onSource, onRequest)
        val details = when {
            group.offline -> group.error
            source?.problem != null -> source.problem
            failed > 1 -> null
            else -> group.error
        }
        if (details != null) Text(details, Modifier.padding(top = 5.dp),
            color = if (group.offline) colors.onSurfaceVariant else colors.error, style = MaterialTheme.typography.bodySmall)
        if (!group.offline && failed > 1 && source?.problem == null) {
            var expanded by remember(group.kind, group.sources.map { it.id }) { mutableStateOf(false) }
            MotionTextButton(onClick = { expanded = !expanded }, modifier = Modifier.heightIn(min = 44.dp)) {
                Text(if (expanded) "收起原因" else "查看 $failed 个来源的失败原因")
                Icon(if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null, Modifier.size(16.dp))
            }
            if (expanded) group.sources.forEach { item ->
                if (item.problem != null) Text("${item.name} · ${item.problem}", Modifier.padding(vertical = 3.dp),
                    style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DirectoryOptions(
    group: OnlineGroup, source: OnlineSourceStatus?, onSource: (String?) -> Unit, onRequest: (String?) -> Unit,
) {
    val all = ActionMenuEntry("全部来源 · ${group.rows.size} 项", selected = source == null) { onSource(null) }
    val commands = group.sources.map { item ->
        val hasRows = !item.keys.isNullOrEmpty()
        val query = !item.requested || item.problem != null && !hasRows
        val label = when {
            query && group.offline -> "设备离线"
            !item.requested -> "点按搜索"
            query -> "点按重试"
            else -> item.status
        }
        ActionMenuEntry("${item.name} · $label", enabled = hasRows || query && !group.offline && !item.loading,
            selected = source?.id == item.id) {
            if (query) onRequest(item.id) else onSource(item.id)
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val wide = maxWidth >= 112.dp * (1 + commands.size) * LocalDensity.current.fontScale.coerceAtLeast(1f)
        if (wide) {
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                DirectoryFilter("全部", "${group.rows.size} 项", source == null, enabled = true, action = all.onClick)
                group.sources.forEachIndexed { i, item -> key(item.id) {
                    val command = commands[i]
                    DirectoryFilter(item.name, command.label.removePrefix("${item.name} · "), command.selected == true,
                        enabled = command.enabled, failed = item.problem != null, action = command.onClick)
                } }
            }
        } else {
            var open by remember(group.kind, group.sources.map { it.id }) { mutableStateOf(false) }
            val returned = group.sources.count { it.requested && !it.loading && it.problem == null }
            Box {
                MotionTextButton(onClick = { open = true }, modifier = Modifier.heightIn(min = 44.dp)) {
                    Text(source?.name ?: "全部来源")
                    Text("已返回 $returned / ${group.sources.size}", Modifier.padding(horizontal = 8.dp),
                        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Icon(Icons.Outlined.ExpandMore, "选择或搜索来源", Modifier.size(17.dp))
                }
                AnchoredActionMenu(open, listOf(all) + commands, { open = false }, alignToStart = true)
            }
        }
    }
}

@Composable
private fun DirectoryFilter(
    name: String, detail: String, active: Boolean, enabled: Boolean, failed: Boolean = false, action: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    Column(Modifier.clip(RoundedCornerShape(12.dp))
        .background(if (active) colors.primaryContainer else colors.surfaceContainer)
        .preferencePointerSurface(interaction)
        .semantics { selected = active }
        .clickable(interaction, null, enabled = enabled, role = Role.Button, onClick = action)
        .motionPress(interaction, enabled = enabled, pressedScale = 1f).widthIn(min = 68.dp).heightIn(min = 48.dp)
        .padding(horizontal = 12.dp, vertical = 5.dp), verticalArrangement = Arrangement.Center) {
        Text(name, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold,
            color = if (active) colors.onPrimaryContainer else colors.onSurface)
        Text(detail, style = MaterialTheme.typography.labelSmall, color = when {
            failed -> colors.error
            active -> colors.onPrimaryContainer
            enabled -> colors.primary
            else -> colors.onSurfaceVariant
        })
    }
}

@Composable
private fun OnlineLine(
    model: MangaViewModel, work: OnlineWork, open: (OnlineWork) -> Unit,
    local: TodayEntry? = null, onLocal: ((TodayEntry) -> Unit)? = null,
) {
    val interaction = remember(work.key) { MutableInteractionSource() }
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp).clip(RoundedCornerShape(16.dp))
        .background(if (local != null) colors.tertiaryContainer.copy(alpha = .24f) else colors.surfaceContainerLow)
        .preferencePointerSurface(interaction).motionPress(interaction, pressedScale = .985f)
        .clickable(interaction, null, role = Role.Button, onClickLabel = "查看详情") { open(work) }
        .padding(horizontal = 10.dp, vertical = 9.dp),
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
