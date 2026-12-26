package dev.mangaflow.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.ui.motion.LocalPlatformAccessibilityPreferences
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.motion.MotionBusyIndicator
import dev.mangaflow.ui.motion.rememberDelayedBusy
import dev.mangaflow.ui.motion.motionPress

internal fun mediaSearchFitsTwoColumns(width: Dp, height: Dp, fontScale: Float): Boolean =
    width >= 760.dp * fontScale && height >= 246.dp * fontScale

internal val LocalSearchFill = compositionLocalOf<((String) -> Unit)?> { null }

/** Each workspace supplies its own history and suggestions and owns any resulting query. */
@Composable
internal fun MediaSearchDraft(
    term: String, recents: List<String>, suggestions: List<String>,
    hint: String, discoverLabel: String, clearLabel: String,
    active: Boolean, onSubmit: (String) -> Unit, onClear: () -> Unit,
    onRemove: ((String) -> Unit)? = null, searching: Boolean = false,
    onFill: ((String) -> Unit)? = LocalSearchFill.current,
) {
    val query = term.trim()
    val recent = if (query.isNotEmpty()) emptyList() else remember(recents) {
        recents.asSequence().filter(String::isNotBlank).distinctBy { it.lowercase() }.toList()
    }
    val hints = remember(suggestions, query) {
        // All three owners already exclude displayed history when selecting discovery hints.
        suggestions.asSequence().map(String::trim).filter { it.isNotEmpty() && !it.equals(query, true) }
            .distinctBy { it.lowercase() }.toList()
    }
    if (query.isNotEmpty()) {
        Column(Modifier.fillMaxWidth()) {
            // In the anime draft the surrounding lazy item survives changes to the term.
            // A press begun on a different term must retire with that term.
            val pending = rememberDelayedBusy(active && searching, 340L)
            key(query) { SearchSuggestion(query, active, onSubmit, submit = true, pending = pending) }
            if (hints.isNotEmpty()) SearchSuggestions("相关搜索", hints, active, onSubmit, onFill, query)
        }
        return
    }
    if (recent.isEmpty() && hints.isEmpty()) {
        if (hint.isNotBlank()) Text(hint, Modifier.padding(horizontal = 8.dp, vertical = 12.dp),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    // The discovery feed can finish after the user has started managing history. Move the
    // same groups when the second column appears, so editing, confirmation and focus survive.
    Layout(modifier = Modifier.fillMaxWidth(), content = {
        Column {
            if (recent.isNotEmpty()) SearchRecents(recent, clearLabel, active, onSubmit, onClear, onRemove)
        }
        Column {
            if (hints.isNotEmpty()) SearchSuggestions(discoverLabel, hints, active, onSubmit, onFill)
        }
    }) { groups, constraints ->
        val both = recent.isNotEmpty() && hints.isNotEmpty()
        val paired = both && constraints.hasBoundedWidth &&
            constraints.maxWidth >= (680.dp * fontScale.coerceAtLeast(1f)).roundToPx()
        val gap = if (paired) 24.dp.roundToPx() else if (both) 6.dp.roundToPx() else 0
        val slot = if (paired) (constraints.maxWidth - gap) / 2 else constraints.maxWidth
        val loose = constraints.copy(minWidth = 0, maxWidth = slot, minHeight = 0)
        val history = groups[0].measure(loose)
        val discovery = groups[1].measure(loose)
        val width = if (paired) constraints.maxWidth else maxOf(history.width, discovery.width, constraints.minWidth)
        val height = if (paired) maxOf(history.height, discovery.height) else history.height + gap + discovery.height
        layout(width, height.coerceIn(constraints.minHeight, constraints.maxHeight)) {
            history.placeRelative(0, 0)
            if (paired) discovery.placeRelative(width - slot, 0)
            else discovery.placeRelative(0, history.height + gap)
        }
    }
}

@Composable
private fun SearchSuggestion(
    value: String, active: Boolean, onSubmit: (String) -> Unit, query: String = "", submit: Boolean = false, pending: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val ink = if (submit) colors.primary else colors.onSurfaceVariant
    val target = Modifier.fillMaxWidth().heightIn(min = 48.dp)
        .then(if (submit) Modifier.background(colors.primary.copy(alpha = .08f), RoundedCornerShape(10.dp)) else Modifier)
        .clickable(interactionSource = interaction, indication = null, enabled = active, role = Role.Button,
            onClickLabel = "搜索$value", onClick = { onSubmit(value) })
        .motionPress(interaction, active, pressedScale = .985f)
        .padding(horizontal = 10.dp, vertical = 5.dp)
    Row(target, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (pending) MotionBusyIndicator(Modifier.size(17.dp).semantics { contentDescription = "正在搜索" },
            strokeWidth = 1.5.dp, color = ink)
        else Icon(Icons.Outlined.Search, null, Modifier.size(17.dp), tint = ink)
        Text(searchMatchText(if (submit) "搜索「$value」" else value, query, colors.primary),
            Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (submit) FontWeight.SemiBold else FontWeight.Normal,
            color = colors.onSurface, maxLines = if (submit) 1 else 2, overflow = TextOverflow.Ellipsis)
        if (submit) Icon(Icons.Outlined.ChevronRight, null, Modifier.size(16.dp), tint = ink)
    }
}

@Composable
private fun SearchSuggestions(
    title: String, values: List<String>, active: Boolean, onSubmit: (String) -> Unit,
    onFill: ((String) -> Unit)?, query: String = "",
) {
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.heightIn(min = 40.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        val ltr = LocalLayoutDirection.current == LayoutDirection.Ltr
        for (value in values) key(query, value) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { SearchSuggestion(value, active, onSubmit, query) }
                if (onFill != null) MotionIconButton(
                    onClick = { onFill(value) }, enabled = active, modifier = Modifier.size(48.dp),
                    tooltip = "填入搜索框继续编辑",
                ) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, "填入「$value」继续编辑",
                        Modifier.size(18.dp).graphicsLayer { rotationZ = if (ltr) 45f else -45f },
                        tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

private const val RecentBatchSize = 6

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SearchRecents(
    terms: List<String>, clearLabel: String, active: Boolean, onSubmit: (String) -> Unit,
    onClear: () -> Unit, onRemove: ((String) -> Unit)?,
) {
    val colors = MaterialTheme.colorScheme
    val access = LocalPlatformAccessibilityPreferences.current
    val compact = platformKind == PlatformKind.DESKTOP && !access.touchExploration
    val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    var editing by remember(clearLabel, active) { mutableStateOf(false) }
    var confirm by remember(clearLabel, active, terms) { mutableStateOf(false) }
    var limit by remember(clearLabel) { mutableIntStateOf(RecentBatchSize) }
    val deleting = editing && onRemove != null
    SearchLayerBackHandler(active && (confirm || deleting)) {
        if (confirm) confirm = false else editing = false
    }
    @Composable
    fun Command(text: String, description: String, destructive: Boolean, action: () -> Unit) {
        MotionTextButton(action, Modifier.heightIn(min = 44.dp).semantics { contentDescription = description },
            enabled = active, contentPadding = PaddingValues(horizontal = 8.dp),
            colors = ButtonDefaults.textButtonColors(contentColor = if (destructive) colors.error else colors.primary)) {
            Text(text, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
    val historyHeading: @Composable RowScope.() -> Unit = {
        Icon(Icons.Outlined.History, null, Modifier.size(16.dp), tint = colors.onSurfaceVariant)
        Text(if (confirm) "清空记录？" else "最近搜过", Modifier.weight(1f).padding(start = 6.dp).semantics { heading() },
            style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    val commands: @Composable () -> Unit = {
        if (confirm) {
            Command("取消", "取消清空", false) { confirm = false }
            Command("清空", "确认$clearLabel", true) {
                confirm = false
                editing = false
                onClear()
            }
        } else {
            if (deleting || onRemove == null) Command("清空", clearLabel, true) { confirm = true }
            if (onRemove != null) Command(if (editing) "完成" else "管理",
                if (editing) "结束管理搜索记录" else "管理搜索记录", false) { editing = !editing }
        }
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            // Reserve the same command lane in all three states, including confirmation.
            if (maxWidth < 136.dp + 88.dp * scale) {
                Column(Modifier.fillMaxWidth()) {
                    Row(Modifier.fillMaxWidth().heightIn(min = 32.dp), verticalAlignment = Alignment.CenterVertically,
                        content = historyHeading)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) { commands() }
                }
            } else Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
                historyHeading()
                commands()
            }
        }
        // Anime history is persistent and unbounded. Compose the first batch, then expand on request.
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
            verticalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 0.dp)) {
            for (term in terms.take(limit)) key(term, deleting) {
                val interaction = remember { MutableInteractionSource() }
                val target = Modifier.widthIn(min = if (compact) 38.dp else 48.dp, max = 240.dp * scale)
                    .heightIn(min = if (compact) 38.dp else 48.dp)
                    .clickable(enabled = active && !confirm, interactionSource = interaction, indication = null,
                        role = Role.Button, onClickLabel = if (deleting) "删除这条搜索记录" else "再次搜索",
                        onClick = { if (deleting) onRemove?.invoke(term) else onSubmit(term) })
                    .motionPress(interaction, enabled = active && !confirm, pressedScale = .97f)
                Box(target, contentAlignment = Alignment.Center) {
                    val tint = if (deleting) colors.error else colors.onSurface
                    Row(Modifier.widthIn(min = 38.dp).background(tint.copy(alpha = if (access.increaseContrast) .12f else .06f),
                        RoundedCornerShape(9.dp)).padding(horizontal = 10.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically) {
                        if (deleting) Icon(Icons.Outlined.Close, null, Modifier.size(15.dp), tint = colors.error)
                        Text(term, style = MaterialTheme.typography.bodyMedium, color = colors.onSurface,
                            maxLines = if (deleting) 2 else 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            if (terms.size > limit) Command("更多 · ${terms.size - limit}", "显示更多搜索记录", false) {
                limit += RecentBatchSize
            }
            if (limit > RecentBatchSize && terms.size > RecentBatchSize)
                Command("收起", "收起搜索记录", false) { limit = RecentBatchSize }
        }
    }
}
