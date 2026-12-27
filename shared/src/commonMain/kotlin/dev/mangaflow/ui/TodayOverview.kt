package dev.mangaflow.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Close
import dev.mangaflow.data.hexString
import dev.mangaflow.platform.sha256
import kotlinx.coroutines.launch
import dev.mangaflow.ui.motion.MotionIconButton
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.DownloadDone
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.unit.sp
import dev.mangaflow.ui.motion.LocalPlatformAccessibilityPreferences
import dev.mangaflow.ui.motion.MotionTabContent
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.mangaflow.platform.formatInstantMillis
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.motion.motionPress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private data class Overview(
    val lead: TodayEntry?,
    val continuations: List<TodayEntry>,
    val recent: List<TodayEntry>,
    val updates: List<TodayEntry>,
    val suggestions: List<TodayPick>,
    val muteKeys: Map<String, String>,
)

private suspend fun overview(entries: List<TodayEntry>, choices: PersonalPicks?): Overview {
    val available = entries.filter { it.eligible && it.recommendable }
    val ongoing = available.filter { it.lastAt > 0 && (it.resume || it.kind == TodayKind.GAME) }
    val ranked = if (choices == null) emptyList() else todayPicks(entries, choices)
    val keys = ranked.associate { it.entry.key to sha256(it.entry.key.encodeToByteArray()).hexString() }
    val suggestions = ranked.filterNot { keys[it.entry.key].orEmpty() in choices?.skipped.orEmpty() }
    val lead = ongoing.firstOrNull()
    // The catalogue is newest first. A long manga session must not push yesterday's
    // episode or the last game out of reach. Only use independently resumable entries.
    val continuations = ongoing.distinctBy { it.kind }.sortedBy { it.kind.ordinal }
    val featured = continuations.mapTo(mutableSetOf()) { it.key }
    val recent = ongoing.filterNot { it.key in featured }.take(4)
    val used = recent.mapTo(mutableSetOf()) { it.key }
    used.addAll(featured)
    if (lead != null) used += lead.key
    val updates = available.filter { it.updated && it.key !in used }.sortedByDescending { it.updatedAt }.take(6)
    updates.forEach { used += it.key }
    return Overview(lead, continuations, recent, updates, suggestions.filterNot { it.entry.key in used }.take(36), keys)
}

@Composable
internal fun TodayOverview(
    entries: List<TodayEntry>, liveRows: Map<String, TodayEntry>, position: LazyGridState, wide: Boolean,
    loading: Boolean, open: (TodayEntry) -> Unit, onAll: () -> Unit,
    findTitle: (TodayEntry) -> Unit, relay: @Composable () -> Unit,
    agenda: TodayAgenda, onAgenda: () -> Unit, openEvent: (AgendaEvent) -> Unit,
    downloads: Map<TodayKind, Int>, onDownloads: (TodayKind) -> Unit,
) {
    val day = agenda.today.toString()
    val controls = rememberPickPreferences(day)
    val choices = controls.value
    val skipped = choices?.skipped.orEmpty()
    val actions = rememberCoroutineScope()
    var expanded by remember { mutableStateOf(false) }
    SearchLayerBackHandler(expanded) { expanded = false }
    var lastSkip by remember(day) { mutableStateOf<String?>(null) }
    val state = remember(day) { mutableStateOf<Overview?>(null) }
    LaunchedEffect(state, entries, choices) {
        state.value = withContext(Dispatchers.Default) { overview(entries, choices) }
    }
    val calculated = state.value ?: return
    // A slower section joining should not blank the already rendered home page.
    // Immediately discard rows that became hidden or whose checkpoint changed.
    val panel = remember(liveRows, calculated) {
        fun stillVisible(work: TodayEntry) = liveRows[work.key] == work
        val remaining = calculated.continuations.filter(::stillVisible)
        calculated.copy(
            lead = calculated.lead?.takeIf(::stillVisible) ?: remaining.maxByOrNull { it.lastAt },
            continuations = remaining,
            recent = calculated.recent.filter(::stillVisible),
            updates = calculated.updates.filter(::stillVisible),
            suggestions = calculated.suggestions.filter { stillVisible(it.entry) },
        )
    }
    val lead = panel.lead
    val due = remember(agenda.events, agenda.plan.marks) {
        agenda.events.filterNot { it in agenda.plan.marks }
    }
    val preview = remember(due, wide) {
        due.asSequence().distinctBy { it.owner }.take(if (wide) 4 else 3).associateBy { it.owner }
    }
    val updates = panel.updates.filterNot { it.key in preview }
    val recent = panel.recent.filterNot { it.key in preview }
    val lastOpened = remember(entries, lead, preview, updates, recent) {
        if (lead != null) emptyList() else entries.asSequence().filter {
            it.eligible && it.lastAt > 0L && it.key !in preview && it !in updates && it !in recent
        }.take(6).toList()
    }
    val pool = remember(panel, choices, preview, lastOpened) {
        panel.suggestions.filter { choices?.enabled(it.entry.kind) == true && it.entry.key !in preview && it.entry !in lastOpened &&
            panel.muteKeys[it.entry.key].orEmpty() !in skipped }
    }
    val batch = if (wide) 6 else 4
    var page by remember(day, choices?.focus, choices?.disabled) { mutableIntStateOf(0) }
    val pages = ((pool.size + batch - 1) / batch).coerceAtLeast(1)
    val currentPage = page.coerceIn(0, pages - 1)
    val shown = pool.drop(currentPage * batch).take(batch)
    TodayGrid(wide, position) {
        if (lead != null) item("lead", span = { GridItemSpan(maxLineSpan) }) {
            ContinueShelf(lead, panel.continuations, wide, open, findTitle)
        }
        if (due.isNotEmpty()) {
            section("今日安排", onAgenda, "日历 · ${due.size} 项")
            items(preview.values.toList(), key = { "due:" + it.owner }, contentType = { "agenda" }) { event ->
                val entry = agenda.visible[event.owner] ?: return@items
                AgendaWorkRow(event, entry, Modifier.fillMaxWidth()) { openEvent(event) }
            }
        }
        if (downloads.isNotEmpty()) {
            item("downloads", span = { GridItemSpan(maxLineSpan) }) {
                Column(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("已完成下载", Modifier.semantics { heading() },
                        style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text("仅统计收藏、历史和游戏库中的作品", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            items(TodayKind.entries.filter { it in downloads }, key = { "downloads:${it.name}" },
                contentType = { "downloads" }) { kind ->
                TodayDownloadLink(kind, downloads.getValue(kind)) { onDownloads(kind) }
            }
        }
        if (lead == null && lastOpened.isNotEmpty()) {
            section("最近打开", onAll)
            items(lastOpened, key = { "opened:" + it.key }) { TodayLine(it, null, open, findTitle) }
        }
        if (recent.isNotEmpty()) {
            section("更多最近打开", onAll)
            items(recent, key = { "recent:" + it.key }, contentType = { "work" }) {
                TodayLine(it, null, open, findTitle)
            }
        }
        item("relay", span = { GridItemSpan(maxLineSpan) }) { relay() }
        if (updates.isNotEmpty()) {
            section("追更动态", onAgenda, "查看日历")
            items(updates, key = { "fresh:" + it.key }, contentType = { "work" }) {
                TodayLine(it, null, open, findTitle)
            }
        }
        item("preference", span = { GridItemSpan(maxLineSpan) }) {
            TodayPickControls(controls, agenda.parts.keys.toList(), wide, expanded) { expanded = !expanded }
        }
        if (shown.isNotEmpty()) {
            if (pages == 1) section("为你推荐")
            else section("为你推荐", { page = (currentPage + 1) % pages }, "换一批  ${currentPage + 1}/$pages")
            items(shown, key = { "suggest:" + it.entry.key }, contentType = { "work" }) { pick ->
                val id = panel.muteKeys[pick.entry.key]
                TodayLine(pick.entry, pick.reason, open, findTitle, skip = if (id == null) null else ({
                    actions.launch {
                        controls.change { it.copy(skipped = (it.skipped + id).toList().takeLast(128).toSet()) }
                        if (id in controls.value?.skipped.orEmpty()) lastSkip = id
                    }
                }))
            }
        }
        if (skipped.isNotEmpty()) item("restore", span = { GridItemSpan(maxLineSpan) }) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                val latest = lastSkip?.takeIf { it in skipped }
                if (latest != null) MotionTextButton(onClick = {
                    actions.launch { controls.change { it.copy(skipped = it.skipped - latest) } }
                }, enabled = !controls.saving) { Text("撤销略过") }
                MotionTextButton(onClick = {
                    actions.launch { controls.change { it.copy(skipped = emptySet()) } }
                }, enabled = !controls.saving) { Text("恢复今天略过的推荐") }
            }
        }
        if (entries.isEmpty() && !loading) item("empty", span = { GridItemSpan(maxLineSpan) }) {
            TodayEmpty("还没有收藏或进度", "收藏一部作品，或从任一专区开始阅读、观看或游玩。")
        }
        if (panel.recent.isEmpty() && lastOpened.isEmpty() && entries.isNotEmpty()) item("all", span = { GridItemSpan(maxLineSpan) }) {
            MotionTextButton(onClick = onAll, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text("查看全部收藏与历史")
            }
        }
    }
}

@Composable
private fun TodayDownloadLink(kind: TodayKind, count: Int, onOpen: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val unit = when (kind) {
        TodayKind.MANGA -> "话"
        TodayKind.ANIME -> "集"
        TodayKind.NOVEL -> "章"
        TodayKind.GAME -> "个文件"
    }
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(colors.surfaceContainer)
        .preferencePointerSurface(interaction).motionPress(interaction, pressedScale = .985f)
        .clickable(interaction, null, role = Role.Button, onClickLabel = "管理${kind.label}下载", onClick = onOpen)
        .heightIn(min = 52.dp).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(Icons.Outlined.DownloadDone, null, Modifier.size(20.dp), tint = colors.primary)
        Text(kind.label, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
        Text("$count $unit", color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        Icon(Icons.AutoMirrored.Outlined.ArrowForward, null, Modifier.size(16.dp), tint = colors.onSurfaceVariant)
    }
}

private fun LazyGridScope.section(label: String, onAll: (() -> Unit)? = null, action: String = "查看全部") {
    item(label, span = { GridItemSpan(maxLineSpan) }, contentType = "label") {
        Row(Modifier.fillMaxWidth().padding(top = 10.dp).heightIn(min = 44.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold)
            if (onAll != null) MotionTextButton(onClick = onAll) { Text(action) }
        }
    }
}

@Composable
internal fun TodayGrid(wide: Boolean, position: LazyGridState, content: LazyGridScope.() -> Unit) {
    Box(Modifier.fillMaxSize()) {
        val side = if (wide) 28.dp else 16.dp
        LazyVerticalGrid(
            columns = GridCells.Fixed(if (wide) 2 else 1), state = position, modifier = Modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.spacedBy(24.dp), verticalArrangement = Arrangement.spacedBy(4.dp),
            contentPadding = PaddingValues(start = side, end = side, top = 8.dp, bottom = 28.dp),
            content = content,
        )
        DesktopVerticalScrollbar(position, Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(6.dp))
    }
}

@Composable
internal fun TodayEmpty(title: String, message: String) {
    Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Text(message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun Modifier.openWork(entry: TodayEntry, open: (TodayEntry) -> Unit, findTitle: ((TodayEntry) -> Unit)?): Modifier {
    val interaction = remember(entry.key) { MutableInteractionSource() }
    return preferencePointerSurface(interaction).motionPress(interaction, entry.eligible, pressedScale = .986f)
        .combinedClickable(interactionSource = interaction, indication = null, enabled = entry.eligible,
            onLongClickLabel = if (findTitle == null) null else "查找同名作品",
            onLongClick = if (findTitle == null) null else ({ findTitle(entry) }),
            role = Role.Button, onClickLabel = entry.action, onClick = { open(entry) })
}

@Composable
private fun ContinueShelf(
    latest: TodayEntry, entries: List<TodayEntry>, wide: Boolean,
    open: (TodayEntry) -> Unit, findTitle: (TodayEntry) -> Unit,
) {
    if (entries.size < 2) {
        TodayLead(latest, wide, open, findTitle)
        return
    }
    if (wide) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            Box(Modifier.weight(1.65f)) { TodayLead(latest, false, open, findTitle) }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                for (entry in entries) if (entry.key != latest.key) key(entry.key) {
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).openWork(entry, open, findTitle)
                        .padding(6.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        TodayCover(entry, Modifier.size(42.dp, 63.dp).mangaCoverCard(6.dp, 2.dp))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("${entry.kind.label} · ${entry.action}", style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary)
                            Text(entry.title, style = MaterialTheme.typography.titleSmall, maxLines = 1,
                                overflow = TextOverflow.Ellipsis)
                            Text(entry.position.ifBlank { entry.subtitle }, style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    } else {
        var selected by remember { mutableStateOf<TodayKind?>(null) }
        val current = entries.firstOrNull { it.kind == selected } ?: latest
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            MotionTabContent(current, Modifier.fillMaxWidth(), contentKey = { it.key }, order = { it.kind.ordinal },
                fillContent = false, soft = true) { visible ->
                // A revoked catalogue or hidden work must also disappear from the leaving layer.
                if (visible in entries) TodayLead(visible, false, open, findTitle)
            }
            CollectionTabs(entries.map { it.kind.label }, entries.indexOf(current),
                onSelect = { index -> selected = entries.getOrNull(index)?.kind },
                descriptions = entries.map { "${it.kind.label}，${it.title}，${it.action}" })
        }
    }
}

private fun TodayEntry.continuationFraction(): Float? {
    val point = chapter
    if (point != null && point.pageCount > 0)
        return ((point.pageIndex + 1f) / point.pageCount).coerceIn(0f, 1f)
    val watch = anime?.resume
    if (watch != null && resume && !watch.completed && watch.durationMs > 0L)
        return (watch.positionMs.toFloat() / watch.durationMs).coerceIn(0f, 1f)
    return null
}

@Composable
private fun TodayLead(entry: TodayEntry, wide: Boolean, open: (TodayEntry) -> Unit, findTitle: (TodayEntry) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val accent = when (entry.kind) {
        TodayKind.MANGA -> colors.primary
        TodayKind.ANIME -> colors.tertiary
        TodayKind.NOVEL -> colors.secondary
        TodayKind.GAME -> colors.primary
    }
    val access = LocalPlatformAccessibilityPreferences.current
    val bg = if (access.increaseContrast || access.reduceTransparency) Modifier.background(colors.surfaceContainerLow)
        else Modifier.background(Brush.linearGradient(listOf(accent.copy(alpha = .17f),
            accent.copy(alpha = .04f), colors.tertiary.copy(alpha = .09f))))
    BoxWithConstraints(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).then(bg).openWork(entry, open, findTitle)) {
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val tight = maxWidth < 288.dp * scale
        val large = wide || maxWidth >= 394.dp * scale
        Row(Modifier.fillMaxWidth().padding(if (wide) 24.dp else 16.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (large) 22.dp else 14.dp)) {
            if (!tight) TodayCover(entry, Modifier.width(if (wide) 144.dp else if (large) 118.dp else 86.dp)
                .aspectRatio(2f / 3f).mangaCoverCard(10.dp, 6.dp))
            Column(Modifier.weight(1f)) {
                val caption = when {
                    entry.updated -> "有更新"
                    entry.resume || entry.lastAt > 0 -> "上次打开"
                    else -> "为你推荐"
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(entry.kind.label + "  ·  " + caption, Modifier.weight(1f), color = colors.primary,
                        style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    MotionIconButton(onClick = { findTitle(entry) }, tooltip = "查找同名作品",
                        modifier = Modifier.size(44.dp)) {
                        Icon(Icons.Outlined.Search, "查找同名作品", Modifier.size(19.dp), tint = colors.primary)
                    }
                }
                Text(entry.title, style = if (large) browseTitleStyle(26.sp, 32.sp)
                    else browseTitleStyle(20.sp, 26.sp), fontWeight = FontWeight.Bold, maxLines = 2,
                    overflow = TextOverflow.Ellipsis)
                val hint = entry.position.ifBlank { entry.subtitle }
                if (hint.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(hint, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                val fraction = entry.continuationFraction()
                if (fraction != null) {
                    Spacer(Modifier.height(10.dp))
                    Box(Modifier.widthIn(max = 286.dp).fillMaxWidth().height(4.dp).clip(RoundedCornerShape(50))
                        .background(colors.outlineVariant).semantics { progressBarRangeInfo = ProgressBarRangeInfo(fraction, 0f..1f) }) {
                        Spacer(Modifier.fillMaxHeight().fillMaxWidth(fraction).background(accent, RoundedCornerShape(50)))
                    }
                }
                Spacer(Modifier.height(if (wide) 20.dp else 12.dp))
                Row(Modifier.clip(RoundedCornerShape(24.dp)).background(colors.primary)
                    .padding(horizontal = 16.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(entry.action, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.labelLarge,
                        color = colors.onPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Icon(Icons.AutoMirrored.Outlined.ArrowForward, null, Modifier.size(16.dp), tint = colors.onPrimary)
                }
            }
        }
    }
}

@Composable
internal fun TodayLine(entry: TodayEntry, reason: String?, open: (TodayEntry) -> Unit,
    findTitle: ((TodayEntry) -> Unit)? = null, skip: (() -> Unit)? = null, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val detail = when {
        !entry.eligible -> entry.action
        !reason.isNullOrBlank() -> reason
        else -> entry.position.ifBlank { entry.subtitle }
    }
    Row(modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).openWork(entry, open, findTitle)
        .padding(horizontal = 6.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        TodayCover(entry, Modifier.width(58.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(7.dp)))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(entry.kind.label, style = MaterialTheme.typography.labelMedium, color = colors.primary)
                if (entry.updated) Text("有更新", style = MaterialTheme.typography.labelSmall, color = colors.tertiary)
                Spacer(Modifier.weight(1f))
                if (entry.lastAt > 0) Text(remember(entry.lastAt) { formatInstantMillis(entry.lastAt, "MM/dd") },
                    style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
            }
            Text(entry.title, style = MaterialTheme.typography.titleSmall,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (detail.isNotBlank()) Text(detail, style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!reason.isNullOrBlank() && entry.eligible && entry.resume && entry.position.isNotBlank() &&
                entry.position != detail) Text(entry.position, style = MaterialTheme.typography.labelMedium,
                color = colors.tertiary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (skip != null) MotionIconButton(onClick = skip, modifier = Modifier.size(44.dp),
            tooltip = "今天不再推荐这部作品") {
            Icon(Icons.Outlined.Close, "今天不再推荐这部作品", Modifier.size(16.dp), tint = colors.onSurfaceVariant)
        }
    }
}
