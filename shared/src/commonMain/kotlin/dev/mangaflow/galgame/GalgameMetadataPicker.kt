package dev.mangaflow.galgame

import dev.mangaflow.ui.MangaFormField
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SportsEsports
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.ui.ActionMenuEntry
import dev.mangaflow.ui.MediaCoverRetry
import dev.mangaflow.ui.SearchProviderLine
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import dev.mangaflow.ui.motion.MotionBusyIndicator
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.motion.MotionCheckOption
import dev.mangaflow.ui.motion.motionPress
import dev.mangaflow.ui.motion.rememberDelayedBusy
import dev.mangaflow.ui.platform.PlatformNotices

@Composable
internal fun GalMetadataPicker(
    draft: GalEditor, sources: List<GalSource>, lookup: GalGameLibrary.DiscoveryLookup,
    canApply: () -> Boolean, onSelect: (GalOnlineGame, Boolean) -> Unit,
) {
    val gameId = draft.game.id
    val title = draft.title
    val providers = remember(sources) { sources.filter { it.kind == GalSourceKind.METADATA } }
    if (providers.isEmpty()) {
        Text("请先在来源设置中启用资料来源。", style = MaterialTheme.typography.bodySmall)
        return
    }
    val context = LocalMangaContext.current
    val keyboard = LocalSoftwareKeyboardController.current
    val colors = MaterialTheme.colorScheme
    var expanded by remember(gameId) { mutableStateOf(false) }
    var query by remember(gameId) { mutableStateOf(title) }
    var edited by remember(gameId) { mutableStateOf(false) }
    var source by remember(gameId, providers) { mutableStateOf(GalSource.BANGUMI.takeIf { it in providers } ?: providers.first()) }
    var attempt by remember(gameId, providers) { mutableIntStateOf(0) }
    var submitted by remember(gameId, providers) { mutableStateOf("") }
    // Only the latest submitted keyword is retained, and only for this open editor.
    var results by remember(gameId, providers) { mutableStateOf(emptyMap<GalSource, GalSourceResults>()) }
    var pending by remember(gameId, providers) { mutableStateOf(false) }
    fun search(provider: GalSource = source, refresh: Boolean = true) {
        if (provider !in providers || !canApply()) return
        keyboard?.hide()
        val keyword = query.trim()
        if (submitted != keyword) results = emptyMap()
        submitted = keyword
        source = provider
        pending = keyword.isNotEmpty() && (refresh || provider !in results)
        attempt++
    }

    val applicable = expanded && submitted.isNotBlank() && submitted == query.trim()
    LaunchedEffect(gameId, applicable, providers, source, attempt, submitted) {
        if (!applicable || !pending) return@LaunchedEffect
        val request = attempt
        val provider = source
        val keyword = submitted
        val response = browseGalSource(context, provider, keyword)
        currentCoroutineContext().ensureActive()
        if (request == attempt && pending && expanded && provider == source && keyword == submitted && keyword == query.trim()) {
            val visible = if (response.error == null) response.copy(games = response.games.filter {
                it.source == provider && it.matchesCatalogPage()
            })
                else response.copy(games = results[provider]?.games.orEmpty())
            results = results + (provider to visible)
            pending = false
        }
    }

    MotionTextButton(onClick = {
        expanded = !expanded
        if (expanded && !edited && submitted.isEmpty()) query = title
        if (!expanded) keyboard?.hide()
    }) {
        Icon(Icons.Outlined.Search, null, Modifier.size(17.dp))
        Text(if (expanded) "收起资料搜索" else "搜索并关联作品资料", Modifier.padding(start = 6.dp))
    }
    if (!expanded) return
    key(gameId) {
        GalChoiceMenu("资料来源 · ${source.title}") {
            for (provider in providers) {
                add(ActionMenuEntry(provider.title, selected = provider == source) { search(provider, refresh = provider == source) })
            }
        }
    }
    MangaFormField(query, { edited = true; query = it.take(160) }, label = { Text("作品名或别名") },
        singleLine = true, modifier = Modifier.fillMaxWidth(),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { if (query.isNotBlank()) search() }),
        trailingIcon = {
            MotionIconButton(onClick = { search() }, enabled = query.isNotBlank(), tooltip = "搜索作品资料") {
                Icon(Icons.Outlined.Search, "搜索作品资料", Modifier.size(20.dp))
            }
        })

    // A changed keyword immediately invalidates the old choices, including the apply action.
    if (!applicable) return
    val provider = source
    val keyword = submitted
    val current = results[provider]
    val loading = rememberDelayedBusy(pending)
    if (pending && loading) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MotionBusyIndicator(Modifier.size(16.dp), strokeWidth = 1.5.dp)
            Text("正在读取${provider.title}", style = MaterialTheme.typography.bodySmall)
        }
    }
    if (current == null) return
    if (current.error != null && !pending) {
        SearchProviderLine(provider.title,
            if (current.games.isEmpty()) "读取失败" else "保留上次结果", current.error,
            onRetry = { search() }) {
            Icon(Icons.Outlined.Search, null, Modifier.size(17.dp), tint = colors.error)
        }
    }
    when {
        current.hint != null -> Text(current.hint, style = MaterialTheme.typography.bodySmall)
        current.games.isEmpty() -> if (current.error == null && !pending)
            Text("没有匹配条目，可改用别名或切换资料来源。", style = MaterialTheme.typography.bodySmall)
        else -> {
            var choice by remember(gameId, attempt, current) { mutableStateOf<String?>(null) }
            val owner = attempt
            val base = draft.game.copy(vndbId = draft.vndbId, bangumiId = draft.bangumiId)
            var limit by remember(gameId, provider, keyword) { mutableIntStateOf(4) }
            Text("${current.games.size} 个条目 · 选择后核对资料", style = MaterialTheme.typography.labelMedium,
                color = colors.onSurfaceVariant)
            // This is already inside the editor's scroll column. Only request artwork for revealed rows.
            current.games.take(limit).forEach { candidate ->
                key(candidate.stageId, draft.game.catalogReference, draft.bangumiId, draft.vndbId) {
                    val chosen = choice == candidate.stageId
                    val conflict = base.hasOnlineIdConflict(candidate)
                    val related = remember(chosen, candidate, lookup, sources, gameId) {
                        if (!chosen) 0 else lookup.visibleEditions(listOf(candidate))
                            .count { it.id != gameId && it.sourcesAvailable(sources) }
                    }
                    GalMatchRow(candidate, chosen, conflict, related, !pending && current.error == null, onChoose = {
                        choice = if (choice == candidate.stageId) null else candidate.stageId
                    }, onApply = {
                        if (!canApply() || choice != candidate.stageId || pending || attempt != owner || current.error != null ||
                            query.trim() != keyword || submitted != keyword || source != provider ||
                            results[provider] !== current || !expanded) return@GalMatchRow
                        onSelect(candidate, conflict)
                        PlatformNotices.show("已填入作品草稿，保存后生效。")
                        submitted = ""
                        results = emptyMap()
                        edited = false
                        pending = false
                        expanded = false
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
private fun GalMatchRow(
    candidate: GalOnlineGame, chosen: Boolean, conflict: Boolean, related: Int, applicable: Boolean,
    onChoose: () -> Unit, onApply: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(12.dp)
    val openWebsite = LocalGalWebsiteOpener.current
    Column(if (chosen) Modifier.background(colors.secondaryContainer.copy(alpha = .54f), shape) else Modifier) {
        Row(Modifier.fillMaxWidth().clip(shape).semantics { selected = chosen }
            .clickable(interaction, indication = null, role = Role.Button, onClick = onChoose)
            .motionPress(interaction, pressedScale = .99f).padding(7.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            GalOnlineThumb(candidate, Modifier.size(52.dp, 72.dp).clip(RoundedCornerShape(8.dp)))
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
            var replace by remember(candidate, conflict) { mutableStateOf(false) }
            val links = listOfNotNull(candidate.vndbId?.let { "VNDB $it" }, candidate.bangumiId?.let { "Bangumi $it" })
            if (links.isNotEmpty()) Text(links.joinToString(" · "), Modifier.padding(horizontal = 10.dp),
                style = MaterialTheme.typography.labelMedium)
            if (related > 0) Text("另有 $related 条库记录关联该作品。各版本的时长、收藏和存档仍单独保留。",
                Modifier.padding(horizontal = 10.dp), style = MaterialTheme.typography.bodySmall)
            if (conflict) MotionCheckOption("替换冲突的资料关联，清除新条目未提供的旧编号", replace, applicable) { replace = it }
            if (candidate.synopsis.isNotBlank()) Text(candidate.synopsis, Modifier.padding(horizontal = 10.dp),
                style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
            FlowRow(Modifier.padding(6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                MotionButton(onClick = { if (applicable && (!conflict || replace)) onApply() },
                    enabled = applicable && origin != null && (!conflict || replace)) { Text("填入草稿") }
                if (origin != null) MotionTextButton(onClick = {
                    if (!openWebsite(origin, candidate.title)) PlatformNotices.show("无法打开作品原页。")
                }) { Text("核对原条目") }
            }
        }
    }
}

@Composable
internal fun GalRecordPreview(model: String?, label: String, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    // These are independent editor fields. Never present the other field as the current URL.
    val image = remember(model) { GalCoverState(GalCoverImages(model, null), wide = false) }
    Box(modifier.clip(RoundedCornerShape(8.dp)).background(colors.surfaceVariant), contentAlignment = Alignment.Center) {
        when {
            model.isNullOrBlank() -> Icon(Icons.Outlined.SportsEsports, "${label}未设置",
                Modifier.size(21.dp), tint = colors.onSurfaceVariant)
            image.source == null -> MediaCoverRetry(title = label, onRetry = image::retry)
            else -> GalCoverPicture(image, label, Modifier.semantics { contentDescription = label }, contentScale = ContentScale.Fit)
        }
    }
}
