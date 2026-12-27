package dev.mangaflow.anime.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.mangaflow.anime.*
import dev.mangaflow.anime.danmaku.*
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.ui.*
import dev.mangaflow.ui.motion.*
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** Forms exclude frame positions, so an open setting does not recompose on every video frame. */
@Composable
internal fun AnimeDanmakuPane(section: AnimePlayerPanel, controller: AnimeController, screen: AnimeScreenState,
    onSection: (AnimePlayerPanel) -> Unit, modifier: Modifier = Modifier) {
    val control = controller.danmaku
    val formState = remember(control) { control.state.map { it.copy(visible = emptyList(), positionMs = 0L, playing = false) }
        .distinctUntilChanged() }
    val state by formState.collectAsStateWithLifecycle(initialValue = control.state.value.copy(
        visible = emptyList(), positionMs = 0L, playing = false))
    val current = screen.detail?.episodes?.firstOrNull { it.id == screen.selectedEpisodeId }
    var query by remember(state.ownerKey) { mutableStateOf(state.query.ifBlank { screen.detail?.subject?.title.orEmpty() }) }
    var episodeQuery by remember(state.ownerKey) { mutableStateOf(if (state.query.isNotBlank()) state.episodeQuery else current?.let {
        if (it.kind == AnimeEpisodeKind.MAIN) animeEpisodeNumber(it.number) else it.title
    }.orEmpty()) }
    val nameInput = remember(state.ownerKey) { AnimeSearchInput(query, limit = 200) }
    val episodeInput = remember(state.ownerKey) { AnimeSearchInput(episodeQuery, limit = 30) }
    var anchor by remember(state.ownerKey) { mutableStateOf(nameInput) }
    val searchScope = rememberCoroutineScope()
    var fontDraft by remember(state.ownerKey) { mutableStateOf(state.settings.fontScale.toString()) }
    var densityDraft by remember(state.ownerKey) { mutableStateOf(state.settings.density.toString()) }
    var offsetDraft by remember(state.ownerKey) { mutableStateOf(state.settings.offsetMs.toString()) }
    var wordsDraft by remember(state.ownerKey) { mutableStateOf(state.settings.blockedWords.joinToString("，")) }
    var appId by remember { mutableStateOf("") }
    var appSecret by remember { mutableStateOf("") }
    var removingConfiguration by remember { mutableStateOf(false) }
    var inputError by remember { mutableStateOf<String?>(null) }
    val scrolls = remember(control) { mutableMapOf<AnimePlayerPanel, LazyListState>() }
    val scroll = remember(section) { scrolls.getOrPut(section) { LazyListState() } }
    LaunchedEffect(section) {
        inputError = null
        if (section != AnimePlayerPanel.DANMAKU_ACCESS) { appId = ""; appSecret = ""; removingConfiguration = false }
        if (section == AnimePlayerPanel.DANMAKU_DISPLAY) {
            fontDraft = state.settings.fontScale.toString(); densityDraft = state.settings.density.toString()
            offsetDraft = state.settings.offsetMs.toString(); wordsDraft = state.settings.blockedWords.joinToString("，")
        }
    }
    val owner = state.ownerKey
    val canSearch = query.isNotBlank() && !state.searching && owner != null && !nameInput.composing && !episodeInput.composing
    val submitSearch: () -> Unit = {
        val live = control.state.value
        if (query.isNotBlank() && owner != null && owner == live.ownerKey && !live.searching &&
            !nameInput.composing && !episodeInput.composing) {
            scroll.requestScrollToItem(0)
            control.search(query.trim(), episodeQuery.trim())
        }
    }
    val submitted = state.query to state.episodeQuery
    fun ownsResults() = control.state.value.ownerKey == owner && query.trim() == submitted.first &&
        episodeQuery.trim() == submitted.second && !nameInput.composing && !episodeInput.composing
    val editing = state.query.isNotBlank() && (query.trim() != state.query || episodeQuery.trim() != state.episodeQuery)
    val groups = remember(state.candidates) {
        state.candidates.distinctBy { it.episodeId }.groupBy { it.animeId to it.animeTitle }
    }
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val desktop = platformKind == PlatformKind.DESKTOP
        val paired = desktop && maxWidth >= 422.dp * scale
        val pinnedSearch = desktop && maxHeight >= 356.dp * scale && section == AnimePlayerPanel.DANMAKU_SEARCH && state.configured
        val reveal: (() -> Unit)? = if (editing || groups.isEmpty()) null else ({
            searchScope.launch {
                if (!ownsResults()) return@launch
                scroll.scrollToItem(if (pinnedSearch) 2 else 3)
                anchor.results.requestSearchFocus { ownsResults() }
            }
        })
        val searchForm: @Composable () -> Unit = {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                DanmakuFieldPair(paired, first = {
                    AnimeSearchField(query, { query = it }, "番剧名称或别名", onSubmit = submitSearch,
                        input = nameInput, revealResults = reveal,
                        inputModifier = Modifier.onFocusChanged { if (it.isFocused) anchor = nameInput })
                }, second = {
                    AnimeSearchField(episodeQuery, { episodeQuery = it }, "集号或集名，可留空", onSubmit = submitSearch,
                        input = episodeInput, revealResults = reveal,
                        inputModifier = Modifier.onFocusChanged { if (it.isFocused) anchor = episodeInput })
                })
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    MotionButton(onClick = submitSearch, enabled = canSearch,
                        modifier = Modifier.weight(1f).heightIn(min = 44.dp)) {
                        Text(if (state.searching) "正在搜索" else "搜索弹幕")
                    }
                    if (state.searching) MotionTextButton(onClick = control::cancelSearch,
                        modifier = Modifier.heightIn(min = 44.dp)) { Text("取消") }
                }
            }
        }
        Column(Modifier.fillMaxWidth()) {
            if (pinnedSearch) Box(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp)) { searchForm() }
            AnimeScrollableList(Modifier.weight(1f, fill = false).fillMaxWidth()
                .dismissSearchKeyboardOnScroll(section == AnimePlayerPanel.DANMAKU_SEARCH), state = scroll,
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = if (pinnedSearch) 2.dp else 16.dp, bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when (section) {
                    AnimePlayerPanel.DANMAKU -> {
                        item { SettingsToggle("显示弹幕", state.settings.enabled, Icons.Outlined.Subtitles,
                            onCheckedChange = { control.updateSettings(state.settings.copy(enabled = it)) }) }
                        item {
                            val matched = state.selectionLabel
                            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(17.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainerLow).padding(horizontal = 14.dp, vertical = 11.dp),
                                verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Text(if (state.loading) "正在加载本集弹幕" else matched ?: "本集还没有弹幕",
                                        style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                                        maxLines = 3, overflow = TextOverflow.Ellipsis)
                                    val caption = if (state.loading) matched else current?.let(::animeEpisodeLabel)?.takeUnless { it == matched }
                                    if (!caption.isNullOrBlank()) AnimeQuietLabel(caption)
                                }
                                if (!state.loading && matched != null) Row(verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(mangaNumberText(state.totalCount.toString()), style = MaterialTheme.typography.titleLarge)
                                    Text("条弹幕", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
                                }
                                if (screen.sourceDanmakuAvailable) MotionTextButton(onClick = controller::loadCurrentSourceDanmaku,
                                    enabled = !state.loading, modifier = Modifier.heightIn(min = 44.dp)) {
                                    Text("使用当前线路的弹幕")
                                }
                            }
                        }
                        item { CompactMenuAction(Icons.Outlined.Search, if (state.selectionLabel == null) "匹配本集弹幕" else "更换弹幕来源",
                            enabled = state.ownerKey != null, onClick = { onSection(AnimePlayerPanel.DANMAKU_SEARCH) }) }
                        item { CompactMenuAction(Icons.Outlined.Tune, "显示、偏移与屏蔽词",
                            onClick = { onSection(AnimePlayerPanel.DANMAKU_DISPLAY) }) }
                        item { CompactMenuAction(Icons.Outlined.Key, if (state.configured) "弹幕服务 · 已配置" else "配置弹幕服务",
                            onClick = { onSection(AnimePlayerPanel.DANMAKU_ACCESS) }) }
                        if (state.selectionLabel != null || state.loading) item {
                            CompactMenuAction(Icons.Outlined.LinkOff, "取消本集弹幕匹配", onClick = control::clearSelection)
                        }
                    }
                    AnimePlayerPanel.DANMAKU_SEARCH -> {
                        if (!state.configured) item {
                            AnimeMessage("先配置弹幕服务", "填写你自己的弹弹play应用凭据后，可通过官方服务搜索剧集。",
                                action = "配置服务", onAction = { onSection(AnimePlayerPanel.DANMAKU_ACCESS) })
                        } else {
                            if (!pinnedSearch) item(key = "search-form") { searchForm() }
                            if (editing) item(key = "restore-search") {
                                MotionTextButton(onClick = {
                                    if (control.state.value.ownerKey == owner) {
                                        query = submitted.first
                                        episodeQuery = submitted.second
                                    }
                                }, modifier = Modifier.animeSearchResults(anchor)) {
                                    Text("返回上次查询 · " + listOf(submitted.first, submitted.second)
                                        .filter(String::isNotBlank).joinToString(" · "), maxLines = 2, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            if (!editing && groups.isNotEmpty()) item(key = "danmaku-count") {
                                AnimeQuietLabel("找到 ${groups.values.sumOf { it.size }} 集 · 核对季度与集号")
                            }
                            if (!editing) groups.forEach { (anime, episodes) ->
                                item(key = "anime:${anime.first}:${anime.second}") { AnimeSectionTitle(anime.second) }
                                items(episodes, key = { it.episodeId }) { candidate ->
                                    AnimeSelection(candidate.episodeTitle, selected = state.selected?.episodeId == candidate.episodeId,
                                        modifier = Modifier.animeSearchResults(anchor) {
                                            searchScope.launch {
                                                if (!pinnedSearch) scroll.scrollToItem(0)
                                                anchor.field.requestSearchFocus { ownsResults() }
                                            }
                                        },
                                        onClick = {
                                            val live = control.state.value
                                            if (ownsResults() && live.query == submitted.first && live.episodeQuery == submitted.second &&
                                                candidate in live.candidates) {
                                                control.select(candidate)
                                                onSection(AnimePlayerPanel.DANMAKU)
                                            }
                                        })
                                }
                            }
                            if (!editing && !state.searching && state.query.isNotBlank() && state.candidates.isEmpty() && state.error == null) item {
                                AnimeMessage("没有找到对应弹幕", "试试别名，或清空集号后查看候选。")
                            }
                        }
                    }
                    AnimePlayerPanel.DANMAKU_DISPLAY -> {
                        item {
                            AnimeSectionTitle("透明度", (state.settings.opacity * 100).toInt().toString() + "%")
                            MotionSlider(state.settings.opacity, onValueChange = {
                                control.updateSettings(control.state.value.settings.copy(opacity = it))
                            }, valueRange = 0f..1f, formatValue = { (it * 100).toInt().toString() + "%" },
                                modifier = Modifier.fillMaxWidth())
                        }
                        item { SettingsToggle("显示彩色弹幕", state.settings.showColored, Icons.Outlined.Palette,
                            onCheckedChange = { control.updateSettings(state.settings.copy(showColored = it)) }) }
                        item { SettingsToggle("合并重复内容", state.settings.deduplicate, Icons.Outlined.FilterList,
                            onCheckedChange = { control.updateSettings(state.settings.copy(deduplicate = it)) }) }
                        item {
                            DanmakuFieldPair(paired, first = {
                                AnimeTextField(fontDraft, { fontDraft = it; inputError = null }, "字号倍率")
                            }, second = {
                                AnimeTextField(densityDraft, { densityDraft = it; inputError = null }, "同时显示条数")
                            })
                        }
                        item { AnimeTextField(offsetDraft, { offsetDraft = it; inputError = null }, "时间偏移（毫秒，可为负）") }
                        item { AnimeQuietLabel("正数延后，负数提前。1000 毫秒为 1 秒。") }
                        item { AnimeTextField(wordsDraft, { wordsDraft = it; inputError = null }, "屏蔽词，用逗号分隔") }
                        item {
                            MotionButton(onClick = {
                                val font = fontDraft.trim().toFloatOrNull()
                                val density = densityDraft.trim().toIntOrNull()
                                val offset = offsetDraft.trim().toLongOrNull()
                                if (font == null || !font.isFinite() || font <= 0f) inputError = "字号倍率必须是大于零的数字。"
                                else if (density == null || density <= 0) inputError = "同时显示条数必须是大于零的整数。"
                                else if (offset == null) inputError = "时间偏移需要整数毫秒，数值不能超出可保存范围。"
                                else {
                                    control.updateSettings(state.settings.copy(fontScale = font, density = density, offsetMs = offset,
                                        blockedWords = wordsDraft.split(',', '，', '\n').map(String::trim).filter(String::isNotBlank).distinct()))
                                    inputError = null
                                }
                            }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("应用显示设置") }
                        }
                    }
                    AnimePlayerPanel.DANMAKU_ACCESS -> {
                        item { AnimeQuietLabel("使用你自己的弹弹play应用凭据。凭据保存在本机的秘密存储中，不放入追番备份。") }
                        if (state.configured) item { AnimeQuietLabel("已保存服务凭据，可在下方替换。") }
                        item { AnimeTextField(appId, { appId = it; inputError = null }, "App ID") }
                        item { AnimeTextField(appSecret, { appSecret = it; inputError = null }, "App Secret", secret = true) }
                        item { MotionButton(onClick = {
                            control.configure(appId, appSecret)
                            appId = ""; appSecret = ""
                        }, enabled = appId.isNotBlank() && appSecret.isNotBlank(),
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("保存服务配置") } }
                        if (state.configured) item {
                            if (!removingConfiguration) CompactMenuAction(Icons.Outlined.DeleteOutline, "移除服务凭据", destructive = true,
                                onClick = { removingConfiguration = true })
                            else {
                                Text("移除后需要重新配置才能通过官方服务搜索弹幕。", style = MaterialTheme.typography.bodySmall)
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    MotionTextButton(onClick = { removingConfiguration = false }, modifier = Modifier.heightIn(min = 48.dp)) { Text("取消") }
                                    MotionButton(onClick = { control.clearConfiguration(); removingConfiguration = false },
                                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text("确认移除凭据") }
                                }
                            }
                        }
                    }
                    else -> Unit
                }
                if (inputError != null) item { Text(inputError.orEmpty(), Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
                state.error?.let { failure -> item {
                    AnimeDiscoveryInlineStatus(failure, retry = submitSearch.takeIf { section == AnimePlayerPanel.DANMAKU_SEARCH &&
                        state.configured && canSearch }, showIssue = true)
                } }
                if (state.notice != null) item { AnimeQuietLabel(state.notice.orEmpty(), Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
            }
        }
    }
}

@Composable
private fun DanmakuFieldPair(paired: Boolean, first: @Composable () -> Unit, second: @Composable () -> Unit) {
    if (paired) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.weight(1f)) { first() }
        Box(Modifier.weight(1f)) { second() }
    } else Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        first()
        second()
    }
}
