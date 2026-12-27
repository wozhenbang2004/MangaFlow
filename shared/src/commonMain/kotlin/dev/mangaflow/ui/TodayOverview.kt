package dev.mangaflow.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.material.icons.outlined.Search
import dev.mangaflow.ui.motion.MotionIconButton
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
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
    val recent: List<TodayEntry>,
    val updates: List<TodayEntry>,
    val suggestions: List<TodayPick>,
)

private suspend fun overview(entries: List<TodayEntry>): Overview {
    val available = entries.filter { it.eligible && it.recommendable }
    val ongoing = available.filter { it.lastAt > 0 && (it.resume || it.kind == TodayKind.GAME) }
    val suggestions = todayPicks(entries)
    val lead = ongoing.firstOrNull() ?: suggestions.firstOrNull()?.entry ?: available.firstOrNull()
    val recent = ongoing.drop(1).take(4)
    val used = recent.mapTo(mutableSetOf()) { it.key }
    if (lead != null) used += lead.key
    val updates = available.filter { it.updated && it.key !in used }.sortedByDescending { it.updatedAt }.take(6)
    updates.forEach { used += it.key }
    return Overview(lead, recent, updates, suggestions.filterNot { it.entry.key in used }.take(36))
}

@Composable
internal fun TodayOverview(
    entries: List<TodayEntry>, position: LazyGridState, wide: Boolean,
    loading: Boolean, open: (TodayEntry) -> Unit, onAll: () -> Unit,
    findTitle: (TodayEntry) -> Unit, relay: @Composable () -> Unit,
) {
    val state = remember(entries) { mutableStateOf<Overview?>(null) }
    LaunchedEffect(state) { state.value = withContext(Dispatchers.Default) { overview(entries) } }
    val panel = state.value ?: return
    val lead = panel.lead
    val pool = panel.suggestions
    val batch = if (wide) 6 else 4
    var offset by remember(pool) { mutableIntStateOf(0) }
    val shown = if (pool.size <= batch) pool else List(batch) { pool[(offset + it) % pool.size] }
    if (lead == null) {
        TodayGrid(wide, position) {
            item("relay", span = { GridItemSpan(maxLineSpan) }) { relay() }
            if (entries.isNotEmpty()) {
                section("最近打开", onAll)
                items(entries.take(6), key = { it.key }) { TodayLine(it, null, open, findTitle) }
            } else if (!loading) item("empty", span = { GridItemSpan(maxLineSpan) }) {
                TodayEmpty("还没有收藏或进度", "收藏一部作品，或从任一专区开始阅读、观看或游玩。")
            }
        }
        return
    }
    TodayGrid(wide, position) {
        item("lead", span = { GridItemSpan(maxLineSpan) }) { TodayLead(lead, wide, open, findTitle) }
        if (panel.recent.isNotEmpty()) {
            section("上次打开", onAll)
            items(panel.recent, key = { "recent:" + it.key }, contentType = { "work" }) {
                TodayLine(it, null, open, findTitle)
            }
        }
        item("relay", span = { GridItemSpan(maxLineSpan) }) { relay() }
        if (panel.updates.isNotEmpty()) {
            section("追更动态")
            items(panel.updates, key = { "fresh:" + it.key }, contentType = { "work" }) {
                TodayLine(it, null, open, findTitle)
            }
        }
        if (shown.isNotEmpty()) {
            if (pool.size <= batch) section("为你推荐")
            else section("为你推荐", { offset = (offset + batch) % pool.size }, "换一批")
            items(shown, key = { "suggest:" + it.entry.key }, contentType = { "work" }) {
                TodayLine(it.entry, it.reason, open, findTitle)
            }
        }
        if (panel.recent.isEmpty()) item("all", span = { GridItemSpan(maxLineSpan) }) {
            MotionTextButton(onClick = onAll, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text("查看全部收藏与历史")
            }
        }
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
private fun TodayLead(entry: TodayEntry, wide: Boolean, open: (TodayEntry) -> Unit, findTitle: (TodayEntry) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val bg = Brush.linearGradient(listOf(colors.primary.copy(alpha = .16f),
        colors.primary.copy(alpha = .055f), colors.tertiary.copy(alpha = .10f)))
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(bg).openWork(entry, open, findTitle)
        .padding(if (wide) 24.dp else 16.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (wide) 28.dp else 16.dp)) {
        TodayCover(entry, Modifier.width(if (wide) 144.dp else 94.dp)
            .aspectRatio(2f / 3f).clip(RoundedCornerShape(10.dp)))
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
            Text(entry.title, style = if (wide) MaterialTheme.typography.headlineMedium
                else MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, maxLines = 2,
                overflow = TextOverflow.Ellipsis)
            val hint = entry.position.ifBlank { entry.subtitle }
            if (hint.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(hint, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall,
                    maxLines = if (wide) 2 else 1, overflow = TextOverflow.Ellipsis)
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

@Composable
internal fun TodayLine(entry: TodayEntry, reason: String?, open: (TodayEntry) -> Unit,
    findTitle: ((TodayEntry) -> Unit)? = null) {
    val colors = MaterialTheme.colorScheme
    val detail = when {
        !entry.eligible -> entry.action
        !reason.isNullOrBlank() -> reason
        else -> entry.position.ifBlank { entry.subtitle }
    }
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).openWork(entry, open, findTitle)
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
        }
    }
}
