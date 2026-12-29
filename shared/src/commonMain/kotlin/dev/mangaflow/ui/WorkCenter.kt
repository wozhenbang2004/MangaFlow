package dev.mangaflow.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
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
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.platform.monotonicTimeMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.mangaflow.MangaViewModel
import dev.mangaflow.ui.motion.LocalMotionSheetAcceptsCallbacks
import dev.mangaflow.ui.motion.MotionBusyIndicator
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.motion.rememberTabLabelPixels
import dev.mangaflow.ui.motion.motionPress
import dev.mangaflow.ui.motion.rememberDelayedBusy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private fun Map<String, OnlineWork>.retains(rows: List<OnlineWork>) =
    size >= rows.size && rows.all { this[it.key] === it }

private class LinkedSnapshot(val rows: List<OnlineWork>, val relations: WorkRelations)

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
    val games = if (remote.any { it is OnlineWork.Game } && model.galLibrary.isInitialized())
        model.galLibrary.value.items.orEmpty() else emptyList()
    val progressState = remember(library, games) { mutableStateOf<Pair<List<OnlineWork>, WorkProgress>?>(null) }
    val previous = progressState.value
    val live = remember(remote) { remote.associateBy { it.key } }
    val additive = remember(previous, live) { previous != null && live.retains(previous.first) }
    val ready = remote.isEmpty() || previous?.first == remote
    val progress = if (additive) previous?.second else null
    LaunchedEffect(progressState, remote) {
        progressState.value = if (remote.isEmpty()) null else
            remote to withContext(Dispatchers.Default) { WorkProgress(library, games, remote) }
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
    val showLinks = state.showLinks
    val pinned = chosen.takeIf { showLinks }
    // Incremental providers must not collapse an open shelf on every answer.
    // Only pure additions may keep old rows. A withdrawal revokes them immediately.
    var snapshot by remember(query, library, games, filter) { mutableStateOf<LinkedSnapshot?>(null) }
    val valid = remember(snapshot, remote) {
        val last = snapshot
        last?.takeIf { it.rows == remote || live.retains(it.rows) }
    }
    val links = valid?.relations?.groups.orEmpty()
    val preferred = links.firstOrNull { it.key == chosen }
    val selected = preferred.takeIf { showLinks }
    val linking = matchRelations && valid?.rows != remote
    val actions = rememberCoroutineScope()
    if (matchRelations && ready) {
        LaunchedEffect(query, library, games, remote, pinned) {
            if (snapshot?.rows == remote && (pinned == null || links.any { it.key == pinned })) return@LaunchedEffect
            if (query.isNotEmpty() && snapshot == null) delay(120)
            val resolved = relatedWorks(query, remote, library, progress, snapshot?.relations?.names.orEmpty(), pinned)
            snapshot = LinkedSnapshot(remote, resolved)
        }
    }
    if (local.isEmpty() && links.isEmpty() && catalog == null && !loading && !linking) {
        TodayEmpty(if (query.isBlank()) "这个范围还没有收藏或进度" else "本机没有匹配的作品",
            if (query.isBlank()) "输入标题后，可选择专区联网搜索。" else "可试试作者、拼音首字母，或点「联网搜」。")
        return
    }
    val hasRelations = filter == null && (catalog != null || library.size > 1)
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
    val returnFocus = remember(position) { FocusRequester() }
    val initialInput = remember(position) { state.interaction }
    val accepts = LocalMotionSheetAcceptsCallbacks.current
    fun result(key: String): Modifier {
        val focus = if (anchor?.focused == key) Modifier.focusRequester(returnFocus) else Modifier
        return focus.onPreviewKeyEvent { event ->
            if (event.type == KeyEventType.KeyUp && (event.key == Key.Enter || event.key == Key.NumPadEnter ||
                    event.key == Key.Spacebar || event.key == Key.DirectionCenter || event.key == Key.ButtonA))
                state.keyboardRow = key
            false
        }
    }
    if (anchor != null) {
        val waiting = loading || groups.any { it.loading && it.sources.isEmpty() } || (showLinks && linking)
        LaunchedEffect(position, waiting, position.isScrollInProgress) {
            if (position.isScrollInProgress || initialInput != state.interaction) restore = null
            else if (!waiting) {
                val keys = buildList {
                    if (hasRelations) add("relations")
                    if (selected != null) {
                        selected.editions.forEach { add(it.key) }
                        add("all-results")
                        return@buildList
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
                val target = anchor.focused
                if (target != null && target in keys) {
                    withFrameNanos { }
                    returnFocus.requestSearchFocus {
                        accepts() && state.interaction == initialInput && !position.isScrollInProgress &&
                            position.layoutInfo.visibleItemsInfo.any { it.key == target }
                    }
                }
                restore = null
            }
        }
    }
    TodayGrid(wide, position) {
        if (hasRelations) item("relations", span = { GridItemSpan(maxLineSpan) }) {
            RelationShelf(model, links, preferred, selected != null, linking || groups.any { it.loading },
                onToggle = {
                    if (selected == null) state.chosen = links.firstOrNull { it.key == chosen }?.key ?: links.firstOrNull()?.key
                    state.showLinks = selected == null
                },
                onSelect = { state.chosen = it.key })
        }
        if (selected != null) {
            items(selected.editions, key = { it.key }, contentType = { if (it.remote == null) "local" else "remote" }) { row ->
                if (row.remote != null) OnlineLine(model, row.remote, onRemote, row.local, onLocal, result(row.key))
                else if (row.local != null) TodayLine(row.local, row.local.subtitle, onLocal, modifier = result(row.key))
            }
            item("all-results", span = { GridItemSpan(maxLineSpan) }) {
                MotionTextButton(onClick = {
                    state.showLinks = false
                    actions.launch { position.scrollToItem(0) }
                }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text("返回全部结果")
                }
            }
            return@TodayGrid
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
                TodayLine(entry, entry.subtitle.takeIf { entry.resume }, onLocal, modifier = result("personal:" + entry.key))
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
                OnlineHeading(group, section.source, onRefresh = {
                    requestedSource.remove(medium)
                    catalog?.refreshSources?.invoke(medium)
                }, onSource = { id ->
                    requestedSource.remove(medium)
                    if (id == null) sourceFilters.remove(medium) else sourceFilters[medium] = id
                }, onRequest = { id ->
                    if (id == null) requestedSource.remove(medium) else requestedSource[medium] = id
                    catalog?.request?.invoke(medium, id)
                })
            }
            items(section.visible, key = { "remote:" + it.key },
                contentType = { "remote" }) { work ->
                OnlineLine(model, work, onRemote, progress?.get(work), onLocal, result("remote:" + work.key))
            }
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
    model: MangaViewModel, links: List<RelatedWorks>, preferred: RelatedWorks?, open: Boolean, busy: Boolean,
    onToggle: () -> Unit, onSelect: (RelatedWorks) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val active = links.isNotEmpty()
    val first = preferred ?: links.firstOrNull()
    val interaction = remember { MutableInteractionSource() }
    if (!active) {
        if (busy) Box(Modifier.fillMaxWidth().height(48.dp), contentAlignment = Alignment.CenterStart) {
            if (rememberDelayedBusy(true)) Text("正在对照原名和系列资料",
                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
        return
    }
    val lead = first ?: return
    // One surface expands in place. It never nests a horizontal selector inside the results.
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp).clip(RoundedCornerShape(20.dp))
        .background(Brush.horizontalGradient(listOf(colors.primaryContainer.copy(alpha = .50f),
            colors.surfaceContainer)))) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val roomForPosters = maxWidth >= 276.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
            Row(Modifier.fillMaxWidth().preferencePointerSurface(interaction)
                .clickable(interaction, null, role = Role.Button,
                    onClickLabel = if (open) "返回全部结果" else "查看跨区版本与进度", onClick = onToggle)
                .motionPress(interaction, pressedScale = .99f)
                .heightIn(min = 76.dp).padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (roomForPosters) RelationPosters(model, lead)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    val count = if (links.size > 1) "跨区关联 · ${links.size} 组" else "跨区关联"
                    val label = if (open) "返回全部结果" else count
                    Text(label, Modifier.semantics { heading() }, style = MaterialTheme.typography.labelMedium,
                        color = colors.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(lead.title, style = MaterialTheme.typography.titleMedium,
                        color = colors.onSurface, fontWeight = FontWeight.SemiBold,
                        maxLines = if (open) 3 else 1, overflow = TextOverflow.Ellipsis)
                    Text(lead.kinds.joinToString(" · ") { it.label }, color = colors.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                Icon(if (open) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null, tint = colors.primary)
            }
        }
        if (open) {
            if (links.size > 1) {
                val labels = links.indices.map { "切换关联作品  ${it + 1} / ${links.size}" }
                key(links.map { it.key }) {
                    ChoiceMenu(labels, links.indexOf(lead), { onSelect(links[it]) }, true,
                        Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                        captions = links.map { item -> item.title + " · " + item.kinds.joinToString("、") { it.label } })
                }
            }
            val count = if (lead.total > lead.editions.size) "展示 ${lead.editions.size} / ${lead.total} 项"
                else "${lead.total} 项"
            val providers = if (lead.sources.isEmpty()) "本机" else "${lead.sources.size} 个联网来源"
            Text(lead.reason + " · " + count + " · " + providers, Modifier.padding(start = 14.dp, end = 14.dp, bottom = 12.dp),
                color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun RelationPosters(model: MangaViewModel, group: RelatedWorks) {
    val posters = group.editions.distinctBy { it.kind }.take(3)
    val colors = MaterialTheme.colorScheme
    Box(Modifier.width((40 + (posters.size - 1) * 16).dp).height(56.dp)) {
        posters.forEachIndexed { index, row ->
            key(row.key) {
                Box(Modifier.offset(x = (16 * index).dp).size(40.dp, 56.dp)
                    .background(colors.surface, RoundedCornerShape(8.dp)).padding(2.dp)
                    .clip(RoundedCornerShape(6.dp)).background(colors.surfaceContainerHigh)) {
                    if (row.local != null) TodayCover(row.local, Modifier.fillMaxSize())
                    else if (row.remote != null) OnlineCover(row.remote, model, Modifier.fillMaxSize())
                }
            }
        }
    }
}

// Sleep until the next eligibility change. Do not tick every row every second or
// launch requests on wake. A source with useful results remains selectable during a pause.
@Composable
private fun pausedDirectories(sources: List<OnlineSourceStatus>): Set<String> {
    val deadlines = remember(sources) {
        sources.mapNotNull { item ->
            item.retryAt?.takeIf { item.problem != null }?.let { item.id to it }
        }.toMap()
    }
    if (deadlines.isEmpty()) return emptySet()
    var paused by remember(deadlines) { mutableStateOf(deadlines.filterValues { it > monotonicTimeMillis() }.keys) }
    LaunchedEffect(deadlines) {
        while (true) {
            val now = monotonicTimeMillis()
            val pending = deadlines.filterValues { it > now }
            paused = pending.keys
            val next = pending.values.minOrNull() ?: break
            kotlinx.coroutines.delay(next - now)
        }
    }
    return paused
}

@Composable
private fun OnlineHeading(
    group: OnlineGroup, source: OnlineSourceStatus?, onRefresh: () -> Unit,
    onSource: (String?) -> Unit, onRequest: (String?) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val failed = group.sources.count { it.problem != null }
    val paused = pausedDirectories(group.sources)
    val candidates = group.sources.filter { item ->
        (source == null || source.id == item.id) && item.problem != null && !item.loading && !item.accessDenied
    }
    val ready = candidates.count { it.id !in paused }
    val next = candidates.filter { it.id in paused }.mapNotNull { it.retryAt }.minOrNull()
    val nextAccessCheck = group.sources.asSequence().filter { item ->
        item.id in paused && item.accessDenied && (source == null || source.id == item.id)
    }.mapNotNull { it.retryAt }.minOrNull()
    val retry = !group.offline && (ready > 0 || group.error != null && group.sources.isEmpty() && !group.loading)
    val status = when {
        source != null -> "${source.name} · ${source.status}"
        group.loading && group.rows.isEmpty() -> "查询中"
        group.sources.isNotEmpty() && group.sources.none { it.requested } -> "选择来源搜索"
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
            if (retry) MotionTextButton(onClick = { onRequest(source?.id) }, modifier = Modifier.heightIn(min = 44.dp)) {
                Icon(Icons.Outlined.Refresh, null, Modifier.size(16.dp))
                Text(when {
                    source != null -> "重试此来源"
                    failed > 1 -> "重试 $ready 个来源"
                    else -> "重试"
                })
            } else if (!group.offline && next != null) RetryWaitLabel(next, "重试", Modifier.widthIn(max = 150.dp))
            else if (!group.offline && nextAccessCheck != null)
                RetryWaitLabel(nextAccessCheck, "重新搜索", Modifier.widthIn(max = 150.dp))
        }
        if (group.sources.size > 1 || group.sources.any { !it.requested })
            DirectoryOptions(group, source, paused, onSource, onRequest)
        if (group.sourcesChanged && group.sources.isNotEmpty()) {
            MotionTextButton(onClick = onRefresh, enabled = !group.loading, modifier = Modifier.heightIn(min = 44.dp)) {
                Text("线路或来源已变更，刷新来源列表", style = MaterialTheme.typography.labelMedium)
            }
        }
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

@Composable
private fun DirectoryOptions(
    group: OnlineGroup, source: OnlineSourceStatus?, paused: Set<String>,
    onSource: (String?) -> Unit, onRequest: (String?) -> Unit,
) {
    val labels = listOf("全部来源") + group.sources.map { it.name }
    val selected = group.sources.indexOfFirst { it.id == source?.id } + 1
    val available = listOf(true) + group.sources.map {
        !it.keys.isNullOrEmpty() || !group.offline && !it.loading && !it.accessDenied && it.id !in paused &&
            (!it.requested || it.problem != null)
    }
    val details = listOf("${group.rows.size} 项") + group.sources.map { item ->
        when {
            !item.keys.isNullOrEmpty() || item.loading || item.accessDenied -> item.status
            item.id in paused -> "等待重试"
            group.offline && !item.requested -> "设备离线"
            !item.requested -> "点按搜索"
            item.problem != null && !group.offline -> "点按重试"
            else -> item.status
        }
    }
    val choose: (Int) -> Unit = { index ->
        val item = group.sources.getOrNull(index - 1)
        when {
            item == null -> onSource(null)
            !item.keys.isNullOrEmpty() -> onSource(item.id)
            available[index] -> onRequest(item.id)
        }
    }
    val density = LocalDensity.current
    val typography = MaterialTheme.typography
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        // Reserve the longest status before replies arrive. A 0→18 update must
        // neither move a neighbour under the pointer nor turn the row into a menu.
        val possible = maxWidth >= (68.dp + 6.dp) * labels.size - 6.dp
        val cells = if (!possible) emptyList() else {
            val names = rememberTabLabelPixels(labels, typography.labelLarge.fontSize, FontWeight.SemiBold,
                FontWeight.Medium, typography.labelLarge)
            val states = rememberTabLabelPixels(listOf("18 项 · 部分失败", "点按搜索", "更新中"),
                typography.labelSmall.fontSize, FontWeight.SemiBold, FontWeight.Medium, typography.labelSmall)
            val status = states.maxOrNull() ?: 0f
            names.map { px -> maxOf(68.dp, with(density) { maxOf(px, status).toDp() } + 26.dp) }
        }
        val fit = cells.fold(0.dp) { total, cell -> total + cell + 6.dp } - 6.dp
        if (possible && fit <= maxWidth) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                labels.forEachIndexed { i, label ->
                    key(group.sources.getOrNull(i - 1)?.id) {
                        DirectoryFilter(label, details[i], i == selected, available[i], Modifier.width(cells[i]),
                            failed = group.sources.getOrNull(i - 1)?.problem != null) { choose(i) }
                    }
                }
            }
        } else {
            val returned = group.sources.count { it.requested && !it.loading && it.problem == null }
            val unrequested = group.sources.count { !it.requested }
            val hint = if (unrequested > 0) "还可搜 ${unrequested} 个来源" else "已返回 $returned / ${group.sources.size}"
            val showHint = maxWidth >= 266.dp * density.fontScale.coerceAtLeast(1f)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                ChoiceMenu(labels, selected, choose, true, Modifier.weight(1f), selectable = available, allowReselect = true,
                    captions = labels.mapIndexed { i, name -> "$name · ${details[i]}" })
                if (showHint) Text(hint, Modifier.padding(horizontal = 8.dp),
                    style = typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun DirectoryFilter(
    name: String, detail: String, active: Boolean, enabled: Boolean, modifier: Modifier,
    failed: Boolean, action: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    Column(modifier.clip(RoundedCornerShape(12.dp))
        .background(if (active) colors.primaryContainer else colors.surfaceContainerLow)
        .preferencePointerSurface(interaction)
        .semantics { selected = active }
        .clickable(interaction, null, enabled = enabled, role = Role.Button, onClick = action)
        .motionPress(interaction, enabled = enabled, pressedScale = 1f).heightIn(min = 48.dp)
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
    local: TodayEntry?, onLocal: (TodayEntry) -> Unit, modifier: Modifier,
) {
    val interaction = remember(work.key) { MutableInteractionSource() }
    val colors = MaterialTheme.colorScheme
    BoxWithConstraints(modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val phone = platformKind == PlatformKind.ANDROID
        val inline = maxWidth < (if (phone) 264.dp else 304.dp) * scale
        val cover = when {
            maxWidth < 240.dp * scale -> 46.dp
            phone -> 54.dp
            else -> 64.dp
        }
        val hasLibraryAction = local?.resume == true || local?.kind == TodayKind.GAME
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
            .background(if (local != null) colors.tertiaryContainer.copy(alpha = .24f) else Color.Transparent)
            .preferencePointerSurface(interaction).motionPress(interaction, pressedScale = .985f)
            .clickable(interaction, null, role = Role.Button, onClickLabel = "查看详情") { open(work) }
            .padding(horizontal = 10.dp, vertical = if (phone) 4.dp else 9.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OnlineCover(work, model, Modifier.width(cover).aspectRatio(2f / 3f).clip(RoundedCornerShape(8.dp)))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(if (phone) 2.dp else 5.dp)) {
                if (phone) Text(work.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(work.kind.label + " · " + work.source, color = if (phone) colors.onSurfaceVariant else colors.primary, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium)
                if (!phone) Text(work.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if ((!phone || local == null) && work.subtitle.isNotBlank()) Text(work.subtitle, color = colors.onSurfaceVariant,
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
                        maxLines = if (phone) 1 else 2, overflow = TextOverflow.Ellipsis)
                    if (hasLibraryAction && inline) WorkLocalAction(local, onLocal)
                }
            }
            if (local != null && hasLibraryAction && !inline) WorkLocalAction(local, onLocal)
        }
    }
}

@Composable
private fun WorkLocalAction(local: TodayEntry, onLocal: (TodayEntry) -> Unit) {
    val label = if (local.kind == TodayKind.GAME) "本机版" else local.action
    MotionTextButton(onClick = { onLocal(local) }, modifier = Modifier.heightIn(min = 44.dp)
        .semantics { contentDescription = label + " · " + local.title }, contentPadding = PaddingValues(horizontal = 10.dp)) {
        Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
