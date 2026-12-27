package dev.mangaflow.galgame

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SportsEsports
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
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
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.ui.ActionMenuEntry
import dev.mangaflow.ui.FittedChoiceTabs
import dev.mangaflow.ui.MediaCoverRetry
import dev.mangaflow.ui.RecoveryHint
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
private fun GalLookupField(input: GalSearchInput, active: Boolean, canSearch: Boolean, action: String?, submit: () -> Unit) {
    OutlinedTextField(input.editor, input::edit, label = { Text("作品名或别名") },
        singleLine = true, enabled = active, modifier = Modifier.fillMaxWidth().onPreviewKeyEvent { event ->
            if (platformKind == PlatformKind.DESKTOP && event.type == KeyEventType.KeyDown &&
                (event.key == Key.Enter || event.key == Key.NumPadEnter) && !input.composing) {
                if (canSearch) submit()
                true
            } else false
        },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { if (canSearch) submit() }),
        trailingIcon = if (action == null) null else ({
            MotionIconButton(onClick = { submit() }, enabled = canSearch, tooltip = action) {
                Icon(Icons.Outlined.Search, action, Modifier.size(20.dp))
            }
        }))
}

// An unbound local game may have a user-authored title or a folder name. Neither a
// launch failure nor opening this preview authorises a request to any provider.
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GalLocalSearchReview(
    game: GalGame, initialScope: String, sources: List<GalSource>, onClose: () -> Unit,
    onSearch: (String, String) -> Unit,
) {
    val context = LocalMangaContext.current
    val keyboard = LocalSoftwareKeyboardController.current
    val input = remember(game.id, game.addedAt) { GalSearchInput().apply { replace(game.title) } }
    val names = remember(game.title, game.aliases) {
        (listOf(game.title) + game.aliases).map(String::trim).filter(String::isNotEmpty).distinctBy { it.lowercase() }
    }
    var selected by remember(input) { mutableStateOf(initialScope) }
    val scope = remember(selected, sources) { GalCatalogScope(sources, selected) }
    val term = input.term.trim()
    val available = remember(term, scope) { scope.sources.filter { it.queryHint(term) == null } }
    val offline = rememberGalOffline(context)
    val active = galInForeground()
    val canSearch = active && !input.composing && term.isNotBlank() && available.isNotEmpty() &&
        (!offline || available.all { it == GalSource.AUTHOR })
    fun submit() {
        if (canSearch && !input.composing && term == input.term.trim() && scope.name == selected &&
            (!galOffline(context) || available.all { it == GalSource.AUTHOR })) {
            keyboard?.hide()
            onSearch(term, selected)
        }
    }
    GalPanel("查找版本与资源", onClose, maximumWidth = 520.dp, footer = {
        MotionButton(onClick = ::submit, enabled = canSearch) {
            Text(if (available.size > 1) "搜索 ${available.size} 个来源" else "开始搜索")
        }
    }) {
        GalLookupField(input, active, canSearch, null, ::submit)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            GalChoiceMenu("范围 · ${scope.title}", enabled = active) {
                for ((id, label) in scope.choices) {
                    if (id != scope.provider?.name) add(ActionMenuEntry(label, selected = id == selected) { selected = id })
                }
                for (site in sources) add(ActionMenuEntry(site.title, selected = site.name == selected) { selected = site.name })
            }
            if (names.size > 1 || term != game.title) GalChoiceMenu("填入标题或别名", enabled = active) {
                for (name in names) add(ActionMenuEntry(name, selected = name == term) { input.replace(name) })
            }
        }
        Text(when {
            scope.sources.isEmpty() -> "当前范围没有启用的来源，请更换范围或检查来源设置。"
            term.isBlank() -> "请输入公开作品名。"
            available.isEmpty() -> scope.sources.firstNotNullOfOrNull { it.queryHint(term) } ?: "请调整关键词。"
            else -> "仅用上方名称查找，不会自动绑定库内记录。"
        }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        RecoveryHint(active = offline && scope.sources.any { it != GalSource.AUTHOR })
    }
}

private class GalMetadataReply(val result: GalSourceResults)

// Owned by one open editor, one committed term and one explicitly chosen set of providers.
// A retry replaces only its own request and selection, never the other providers' results.
private class GalMetadataBatch {
    var released = false
    val replies = mutableStateMapOf<GalSource, GalMetadataReply>()
    val requests = mutableStateMapOf<GalSource, Any>()
    var focused by mutableStateOf<GalSource?>(null)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GalMetadataPicker(
    draft: GalEditor, sources: List<GalSource>, lookup: GalGameLibrary.DiscoveryLookup,
    canApply: () -> Boolean, onSelect: (GalOnlineGame, Boolean) -> Unit,
) {
    val providers = remember(sources) { sources.filter { it.kind == GalSourceKind.METADATA } }
    if (providers.isEmpty()) {
        Text("请先在来源设置中启用资料来源。", style = MaterialTheme.typography.bodySmall)
        return
    }
    val context = LocalMangaContext.current
    val keyboard = LocalSoftwareKeyboardController.current
    val colors = MaterialTheme.colorScheme
    val owner = touchGalSessionChanges.collectAsState().value
    val input = remember(draft.inputs, owner) { GalSearchInput() }
    var expanded by remember(input) { mutableStateOf(false) }
    val active = galInForeground() && canApply()
    MotionTextButton(onClick = {
        expanded = !expanded
        if (expanded && input.term.isBlank()) input.replace(draft.title)
        if (!expanded) {
            input.discardCandidate()
            keyboard?.hide()
        }
    }, enabled = active || expanded) {
        Icon(Icons.Outlined.Search, null, Modifier.size(17.dp))
        Text(if (expanded) "收起资料搜索" else "搜索并关联作品资料", Modifier.padding(start = 6.dp))
    }
    if (!expanded) return
    val offline = rememberGalOffline(context)
    var source by remember(input, providers) {
        mutableStateOf<GalSource?>(GalSource.BANGUMI.takeIf { it in providers } ?: providers.first())
    }
    val scope = source
    val targets = remember(scope, providers) { if (scope == null) providers else listOf(scope) }
    val routes = rememberGalRoutes(context, targets)
    val pauses = rememberGalSourceLimits(owner)
    val revision = input.revision
    val keyword = input.term.trim()
    val batch = remember(input, revision, input.composing, targets, routes) { GalMetadataBatch() }
    DisposableEffect(batch) { onDispose { batch.released = true } }
    val ready by rememberUpdatedState(active)
    fun ownsBatch() = !batch.released && expanded && source == scope && input.revision === revision &&
        !input.composing && ready && touchGalSessionChanges.value === owner && canApply()
    fun submit(selected: List<GalSource> = targets) {
        if (!ownsBatch() || keyword.isBlank() || offline || galOffline(context)) return
        keyboard?.hide()
        for (provider in selected) {
            if (provider in targets && provider !in batch.requests && provider.routeRevision() == routes[provider]) {
                batch.requests[provider] = Any()
            }
        }
    }
    val terms = remember(draft.title, draft.aliases) {
        (listOf(draft.title) + draft.aliases).map(String::trim).filter(String::isNotEmpty).distinctBy { it.lowercase() }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        GalChoiceMenu(scope?.let { "资料来源 · ${it.title}" } ?: "全部资料源 · ${targets.size}", enabled = active) {
            if (providers.size > 1) add(ActionMenuEntry("全部已启用资料源 · ${providers.size}", selected = scope == null) { source = null })
            providers.forEach { provider ->
                add(ActionMenuEntry(provider.title, selected = provider == scope) { source = provider })
            }
        }
        if (terms.size > 1 || terms.firstOrNull()?.let { it != keyword } == true) {
            GalChoiceMenu("填入标题或别名", enabled = active) {
                terms.forEach { name -> add(ActionMenuEntry(name, selected = name == keyword) { input.replace(name) }) }
            }
        }
    }
    val canSearch = active && !offline && keyword.isNotBlank() && !input.composing && batch.requests.isEmpty() &&
        targets.any { it !in pauses }
    GalLookupField(input, active, canSearch, "搜索作品资料") { submit() }
    for (site in targets) {
        val pause = pauses[site]
        if (pause != null && batch.replies[site]?.result?.error == null)
            Text("${site.title} · ${pause.label}", style = MaterialTheme.typography.bodySmall)
    }
    RecoveryHint(active = offline || batch.replies.values.any { it.result.connectionIssue })
    if (input.composing || batch.requests.isEmpty() && batch.replies.isEmpty()) return
    for (provider in targets) {
        val request = batch.requests[provider]
        if (request != null) key(provider) {
            LaunchedEffect(batch, request, active, offline) {
                val response = if (!ownsBatch() || offline || galOffline(context) || routes[provider] != provider.routeRevision())
                    GalSourceResults(emptyList(), "搜索已中断，请手动重试。", connectionIssue = offline)
                else browseGalSource(context, provider, keyword, refresh = provider in batch.replies, owner = owner)
                currentCoroutineContext().ensureActive()
                if (!batch.released && batch.requests[provider] === request && owner === touchGalSessionChanges.value) {
                    if (routes[provider] != provider.routeRevision()) {
                        batch.replies[provider] = GalMetadataReply(GalSourceResults(emptyList(), "线路已变更，请重新搜索。"))
                    } else {
                        val previous = batch.replies[provider]?.result
                        val games = when {
                            response.accessDenied || response.needsAuthorization -> emptyList()
                            response.error != null -> previous?.games.orEmpty()
                            else -> response.games.filter { it.source == provider && it.validWorkPage() }
                        }
                        val visible = if (response.error == null && response.games.isNotEmpty() && games.isEmpty())
                            GalSourceResults(emptyList(), "作品页与来源编号不一致，请重新核对。")
                        else response.copy(games = games)
                        batch.replies[provider] = GalMetadataReply(visible)
                        if (batch.focused == null && games.isNotEmpty()) batch.focused = provider
                    }
                    batch.requests.remove(provider)
                }
            }
        }
    }
    val provider = batch.focused ?: targets.first()
    val pending = batch.requests.isNotEmpty()
    val loading = rememberDelayedBusy(pending)
    if (targets.size > 1) {
        val states = targets.map { site ->
            val row = batch.replies[site]?.result
            when {
                site in batch.requests -> "…" to "搜索中"
                site in pauses -> "…" to "暂缓请求"
                row?.error != null -> "!" to "失败"
                row?.hint != null -> "—" to "跳过"
                else -> (row?.games?.size ?: 0).let { "$it" to "$it 个条目" }
            }
        }
        // Changing the labels would close an open menu whenever a sibling completed.
        FittedChoiceTabs(targets.map(GalSource::title), targets.indexOf(provider), { batch.focused = targets[it] },
            active, Modifier.fillMaxWidth(), captions = targets.mapIndexed { i, site -> "${site.title} · ${states[i].second}" },
            symbol = { i -> Text(states[i].first, Modifier.width(24.dp), style = MaterialTheme.typography.labelSmall, maxLines = 1) })
    }
    val failures = targets.filter { site ->
        val row = batch.replies[site]?.result
        site !in batch.requests && site !in pauses && row?.error != null && !row.needsAuthorization && !row.accessDenied
    }
    if (pending && loading || targets.size > 1) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
            if (pending && loading) MotionBusyIndicator(Modifier.size(16.dp), strokeWidth = 1.5.dp)
            Text(when {
                targets.size == 1 -> "正在读取${provider.title}"
                pending -> "已返回 ${targets.size - batch.requests.size} / ${targets.size}"
                else -> "${targets.size} 个资料源 · ${batch.replies.values.count { it.result.error == null && it.result.games.isNotEmpty() }} 个有结果"
            }, style = MaterialTheme.typography.bodySmall)
            if (failures.size > 1 || failures.size == 1 && failures.single() != provider) MotionTextButton(onClick = { submit(failures) },
                enabled = active && !offline) { Text("重试 ${failures.size} 个失败来源") }
        }
    }
    val reply = batch.replies[provider] ?: return
    val current = reply.result
    val refreshing = provider in batch.requests
    if (current.error != null && !refreshing) {
        SearchProviderLine(provider.title,
            when {
                current.accessDenied -> "访问受限"
                provider in pauses -> "等待重试"
                current.games.isEmpty() -> "读取失败"
                else -> "保留上次结果 · 重试后可关联"
            }, current.error,
            onRetry = if (active && !offline && provider !in pauses && !current.needsAuthorization)
                ({ submit(listOf(provider)) }) else null) {
            Icon(Icons.Outlined.Search, null, Modifier.size(17.dp), tint = colors.error)
        }
    }
    when {
        current.hint != null -> Text(current.hint, style = MaterialTheme.typography.bodySmall)
        current.games.isEmpty() -> if (current.error == null && !refreshing)
            Text("没有匹配条目，可改用别名或切换资料来源。", style = MaterialTheme.typography.bodySmall)
        else -> key(reply) {
            var choice by remember { mutableStateOf<String?>(null) }
            val base = draft.game.copy(vndbId = draft.vndbId, bangumiId = draft.bangumiId)
            var limit by remember { mutableIntStateOf(4) }
            Text("${current.games.size} 个条目 · 选择后核对资料", style = MaterialTheme.typography.labelMedium,
                color = colors.onSurfaceVariant)
            // This is already inside the editor's scroll column. Only request artwork for revealed rows.
            current.games.take(limit).forEach { candidate ->
                key(candidate.stageId, draft.game.catalogReference, draft.bangumiId, draft.vndbId) {
                    val chosen = choice == candidate.stageId
                    val conflict = base.needsLinkReplacement(candidate)
                    val related = remember(chosen, candidate, lookup, sources, draft.game.id) {
                        if (!chosen) 0 else lookup.visibleEditions(listOf(candidate))
                            .count { it.id != draft.game.id && it.sourcesAvailable(sources) }
                    }
                    GalMatchRow(candidate, chosen, conflict, related, active && !refreshing && current.error == null,
                        onChoose = { choice = if (choice == candidate.stageId) null else candidate.stageId },
                        onApply = {
                            if (ownsBatch() && choice == candidate.stageId && provider !in batch.requests &&
                                current.error == null && batch.focused == provider && batch.replies[provider] === reply &&
                                provider.routeRevision() == routes[provider]) {
                                onSelect(candidate, conflict)
                                PlatformNotices.show("已填入作品草稿，保存后生效。")
                                input.dismiss()
                                expanded = false
                            }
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
            if (conflict) MotionCheckOption("替换原资料关联，移除新条目未提供的旧编号。保留本机标题、别名和游玩记录。",
                replace, applicable) { replace = it }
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
internal fun GalRecordPreview(model: String?, label: String, modifier: Modifier, active: Boolean) {
    val colors = MaterialTheme.colorScheme
    // These are independent editor fields. Never present the other field as the current URL.
    val image = remember(model) { GalCoverState(GalCoverImages(model, null), wide = false) }
    Box(modifier.clip(RoundedCornerShape(8.dp)).background(colors.surfaceVariant), contentAlignment = Alignment.Center) {
        when {
            model.isNullOrBlank() -> Icon(Icons.Outlined.SportsEsports, "${label}未设置",
                Modifier.size(21.dp), tint = colors.onSurfaceVariant)
            image.source == null -> MediaCoverRetry(title = label, onRetry = image::retry)
            else -> GalCoverPicture(image, label, Modifier.semantics { contentDescription = label },
                contentScale = ContentScale.Fit, active = active)
        }
    }
}
