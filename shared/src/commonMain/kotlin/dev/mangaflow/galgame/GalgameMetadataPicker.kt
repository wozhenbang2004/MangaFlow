package dev.mangaflow.galgame

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SportsEsports
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.ui.motion.MotionBusyIndicator
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.motion.motionPress
import dev.mangaflow.ui.motion.rememberDelayedBusy
import dev.mangaflow.ui.platform.PlatformNotices

@Composable
internal fun GalMetadataPicker(gameId: String, title: String, onSelect: (GalOnlineGame) -> Unit) {
    val context = LocalMangaContext.current
    val keyboard = LocalSoftwareKeyboardController.current
    val colors = MaterialTheme.colorScheme
    var open by remember(gameId) { mutableStateOf(false) }
    var query by remember(gameId) { mutableStateOf(title) }
    var source by remember(gameId) { mutableStateOf(GalSource.BANGUMI) }
    var attempt by remember(gameId) { mutableIntStateOf(0) }
    var submitted by remember(gameId) { mutableStateOf("") }
    var result by remember(gameId) { mutableStateOf<GalSourceResults?>(null) }
    var showSources by remember(gameId) { mutableStateOf(false) }

    fun search(provider: GalSource = source) {
        keyboard?.hide()
        source = provider
        result = null
        submitted = query.trim()
        attempt++
    }

    LaunchedEffect(gameId, open, source, attempt, submitted) {
        if (!open || submitted.isBlank() || result != null) return@LaunchedEffect
        val request = attempt
        val response = browseGalSource(context, source, submitted)
        if (request == attempt) result = response
    }

    MotionTextButton(onClick = {
        open = !open
        if (open && submitted.isEmpty()) query = title
        if (!open) keyboard?.hide()
    }) {
        Icon(Icons.Outlined.Search, null, Modifier.size(17.dp))
        Text(if (open) "收起资料搜索" else "搜索并关联作品资料", Modifier.padding(start = 6.dp))
    }
    if (!open) return
    Box {
        MotionTextButton(onClick = { showSources = true }, contentPadding = PaddingValues(horizontal = 6.dp)) {
            Text("资料来源 · ${source.title}", Modifier.weight(1f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Icon(Icons.Outlined.ExpandMore, null, Modifier.size(18.dp))
        }
        DropdownMenu(expanded = showSources, onDismissRequest = { showSources = false }) {
            GalSource.entries.filter { it.kind == GalSourceKind.METADATA }.forEach { provider ->
                DropdownMenuItem(text = { Text(provider.title) }, onClick = {
                    showSources = false
                    search(provider)
                }, modifier = Modifier.semantics { selected = provider == source },
                    trailingIcon = if (source == provider) ({ Icon(Icons.Outlined.Check, null, Modifier.size(18.dp)) }) else null)
            }
        }
    }
    OutlinedTextField(query, { query = it.take(160) }, label = { Text("作品名或别名") },
        singleLine = true, modifier = Modifier.fillMaxWidth(),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { if (query.isNotBlank()) search() }),
        trailingIcon = {
            MotionIconButton(onClick = { search() }, enabled = query.isNotBlank(), tooltip = "搜索作品资料") {
                Icon(Icons.Outlined.Search, "搜索作品资料", Modifier.size(20.dp))
            }
        })

    // A changed keyword immediately invalidates the old choices, including the apply action.
    if (submitted.isBlank() || submitted != query.trim()) return
    val current = result
    val loading = rememberDelayedBusy(current == null)
    when {
        current == null -> if (loading) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MotionBusyIndicator(Modifier.size(16.dp), strokeWidth = 1.5.dp)
                Text("正在读取${source.title}", style = MaterialTheme.typography.bodySmall)
            }
        }
        current.error != null -> Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(current.error, Modifier.weight(1f), color = colors.error, style = MaterialTheme.typography.bodySmall)
            MotionTextButton(onClick = { search() }) { Text("重试") }
        }
        current.games.isEmpty() -> Text("没有匹配条目，可改用别名或切换资料来源。", style = MaterialTheme.typography.bodySmall)
        else -> {
            var choice by remember(gameId, attempt) { mutableStateOf<String?>(null) }
            var limit by remember(gameId, attempt) { mutableIntStateOf(4) }
            Text("${current.games.size} 个条目 · 选择后核对资料", style = MaterialTheme.typography.labelMedium,
                color = colors.onSurfaceVariant)
            // This is already inside the editor's scroll column. Only request artwork for revealed rows.
            current.games.take(limit).forEach { candidate ->
                key(candidate.stageId) {
                    GalMatchRow(candidate, choice == candidate.stageId, onChoose = {
                        choice = if (choice == candidate.stageId) null else candidate.stageId
                    }, onApply = {
                        onSelect(candidate)
                        PlatformNotices.show("已填入作品草稿，保存后生效。")
                        submitted = ""
                        result = null
                        open = false
                    })
                }
            }
            if (limit < current.games.size) MotionTextButton(onClick = { limit += 4 }) {
                Text("显示更多 · 还有 ${current.games.size - limit} 个")
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GalMatchRow(candidate: GalOnlineGame, chosen: Boolean, onChoose: () -> Unit, onApply: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(12.dp)
    val openWebsite = LocalGalWebsiteOpener.current
    Column(if (chosen) Modifier.background(colors.secondaryContainer.copy(alpha = .54f), shape) else Modifier) {
        Row(Modifier.fillMaxWidth().clip(shape).semantics { selected = chosen }
            .clickable(interaction, indication = null, role = Role.Button, onClick = onChoose)
            .motionPress(interaction, pressedScale = .99f).padding(7.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            GalRecordPreview(candidate.cover, "条目封面", Modifier.size(52.dp, 72.dp), alternative = candidate.artwork)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(candidate.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val facts = listOfNotNull(candidate.released, candidate.info.developer,
                    candidate.aliases.firstOrNull { it != candidate.title }).filter(String::isNotBlank)
                if (facts.isNotEmpty()) Text(facts.joinToString(" · "), style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant, maxLines = if (chosen) 4 else 2, overflow = TextOverflow.Ellipsis)
            }
            if (chosen) Icon(Icons.Outlined.Check, null, Modifier.size(17.dp), tint = colors.primary)
        }
        if (chosen) {
            val origin = galProviderPage(candidate.source, candidate.pageUrl)
            if (candidate.synopsis.isNotBlank()) Text(candidate.synopsis, Modifier.padding(horizontal = 10.dp),
                style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
            FlowRow(Modifier.padding(6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                MotionButton(onClick = onApply, enabled = origin != null) { Text("填入草稿") }
                if (origin != null) MotionTextButton(onClick = {
                    if (!openWebsite(origin, candidate.title)) PlatformNotices.show("无法打开作品原页。")
                }) { Text("核对原条目") }
            }
        }
    }
}

@Composable
internal fun GalRecordPreview(model: String?, label: String, modifier: Modifier, alternative: String? = null) {
    val colors = MaterialTheme.colorScheme
    var failed by remember(model, alternative) { mutableStateOf(false) }
    val preview = if (!failed && !model.isNullOrBlank()) model else alternative?.takeUnless { it == model || it.isBlank() }
    Box(modifier.clip(RoundedCornerShape(8.dp)).background(colors.surfaceVariant), contentAlignment = Alignment.Center) {
        var unavailable by remember(preview) { mutableStateOf(false) }
        if (preview == null || unavailable) {
            val missing = if (model.isNullOrBlank() && alternative.isNullOrBlank()) "未设置" else "加载失败"
            Icon(Icons.Outlined.SportsEsports, "$label$missing", Modifier.size(21.dp), tint = colors.onSurfaceVariant)
        } else {
            AsyncImage(model = preview, contentDescription = label, contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(), onError = {
                    if (preview == model) failed = true else unavailable = true
                })
        }
    }
}
