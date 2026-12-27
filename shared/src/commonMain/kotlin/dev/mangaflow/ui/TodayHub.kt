package dev.mangaflow.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import dev.mangaflow.MangaViewModel
import dev.mangaflow.data.Manga
import dev.mangaflow.galgame.galPlatformAvailable
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.platform.formatInstantMillis
import dev.mangaflow.platform.wallTimeMillis
import dev.mangaflow.storage.ReadingProgress
import dev.mangaflow.ui.motion.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private enum class TodayPage(val label: String) { NOW("今天"), WORKS("找作品"), AGENDA("追更"), STATS("足迹") }

private data class TodaySelection(val key: String, val resume: Boolean, val detailOnly: Boolean = false)

@Composable
internal fun TodayHub(
    model: MangaViewModel,
    favorites: List<Manga>,
    history: List<ReadingProgress>,
    backdrop: HazeState?,
    onDismiss: () -> Unit,
    onManga: (Manga, ReadingProgress?) -> Unit,
    onNovel: (String, Boolean) -> Unit,
    onAnime: (String, Boolean) -> Unit,
    onGame: (String) -> Unit,
    onOnline: (OnlineWork) -> Unit,
    onLocal: (TodayKind) -> Unit,
    agendaTicket: Int,
) {
    var refresh by remember { mutableIntStateOf(0) }
    val catalog = rememberTodayCatalog(model, favorites, history, refresh)
    var pending by remember { mutableStateOf<TodaySelection?>(null) }
    var page by remember { mutableStateOf(if (agendaTicket != 0) TodayPage.AGENDA else TodayPage.NOW) }
    var query by remember { mutableStateOf("") }
    var scope by remember { mutableIntStateOf(0) }
    val kinds = remember {
        TodayKind.entries.filter {
            (it != TodayKind.GAME || galPlatformAvailable) &&
                (it != TodayKind.NOVEL || platformKind != PlatformKind.IOS)
        }
    }
    var ticket by remember { mutableIntStateOf(0) }
    var request by remember { mutableStateOf<OnlineQuery?>(null) }
    val search = request?.takeIf { page == TodayPage.WORKS && it.query == query.trim() }
    val online = search?.let { session -> key(session) { rememberOnlineCatalog(model, session) } }
    val latestOnline by rememberUpdatedState(online)
    var selectedOnline by remember { mutableStateOf<OnlineWork?>(null) }
    var pendingRelay by remember { mutableStateOf<Boolean?>(null) }
    var relay by remember { mutableStateOf<Boolean?>(null) }
    var pendingLocal by remember { mutableStateOf<TodayKind?>(null) }
    val active = selectedOnline == null && pending == null && pendingRelay == null && pendingLocal == null
    var focusTicket by remember { mutableIntStateOf(0) }
    val todayPosition = rememberLazyGridState()
    val workPosition = key(scope, query.trim(), search?.id) { rememberLazyGridState() }
    val requester = remember { FocusRequester() }
    // Retain the current rows while a newly available source joins the catalogue.
    // A row replaced or removed during sorting loses its click authority immediately.
    var ordered by remember { mutableStateOf<List<TodayEntry>>(emptyList()) }
    val liveRows = remember(catalog.entries) { catalog.entries.associateBy { it.key } }
    LaunchedEffect(catalog.entries) {
        ordered = withContext(Dispatchers.Default) { catalog.entries.sortedByDescending { it.lastAt } }
    }
    val entries = remember(ordered, liveRows) {
        if (ordered.size == liveRows.size && ordered.all { liveRows[it.key] === it }) ordered
        else ordered.mapNotNull { liveRows[it.key] }
    }
    val loading = catalog.loading || entries.size != liveRows.size
    val savedPages = rememberSaveableStateHolder()
    val current by rememberUpdatedState(catalog.entries)
    val controller = model.services.lanReadingSync
    if (relay != null) {
        LanReadingSyncSheet(controller, reviewFirst = relay == true) { relay = null }
        return
    }
    MotionBottomSheet(
        onDismissRequest = {
            val local = pendingLocal
            pendingLocal = null
            val openRelay = pendingRelay
            pendingRelay = null
            // Re-resolve after the close animation. A changed or cleared checkpoint
            // must not silently turn a resume gesture into another action.
            val target = pending
            pending = null
            val live = target?.let { id -> current.firstOrNull {
                it.key == id.key && (id.detailOnly || it.resume == id.resume) && it.eligible
            } }
            val remote = selectedOnline?.let { selected ->
                latestOnline?.groups?.firstOrNull { it.kind == selected.kind }?.rows
                    ?.firstOrNull { it == selected }
            }
            selectedOnline = null
            when {
                local != null -> onLocal(local)
                openRelay != null -> relay = openRelay
                live != null -> (if (target?.detailOnly == true) live.copy(resume = false) else live)
                    .open(onManga, onNovel, onAnime, onGame)
                remote != null -> onOnline(remote)
                else -> onDismiss()
            }
        },
        backdrop = backdrop, desktopWidth = 1000.dp,
        containerColor = MaterialTheme.colorScheme.background,
    ) { dismiss ->
        val keyboard = LocalSoftwareKeyboardController.current
        val focus = LocalFocusManager.current
        val accepting = LocalMotionSheetAcceptsCallbacks.current
        val navigate: (TodayPage) -> Unit = { next ->
            if (accepting() && active && next != page) {
                request = null
                focus.clearFocus(force = true)
                keyboard?.hide()
                page = next
            }
        }
        val open: (TodayEntry) -> Unit = { entry ->
            if (entry.eligible && pending == null && selectedOnline == null && accepting()) {
                pending = TodaySelection(entry.key, entry.resume)
                keyboard?.hide()
                dismiss()
            }
        }
        LaunchedEffect(agendaTicket) {
            if (agendaTicket > 0) navigate(TodayPage.AGENDA)
        }
        val remoteOpen: (OnlineWork) -> Unit = { work ->
            if (pending == null && selectedOnline == null && accepting() && request == search &&
                online?.groups?.any { it.kind == work.kind && work in it.rows } == true) {
                selectedOnline = work
                keyboard?.hide()
                dismiss()
            }
        }
        val submit: () -> Unit = {
            val term = query.trim()
            if (active && accepting() && term.length in 1..120) {
                focus.clearFocus(force = true)
                keyboard?.hide()
                val chosen = kinds.getOrNull(scope - 1)
                val wanted = if (chosen == null) kinds.toSet() else setOf(chosen)
                if (request?.query != term || request?.kinds != wanted || online?.groups?.none { it.loading } == true) {
                    ticket++
                    request = OnlineQuery(ticket, term, wanted)
                }
            }
        }
        val find: () -> Unit = {
            navigate(TodayPage.WORKS)
            focusTicket++
        }
        SearchLayerBackHandler(page != TodayPage.NOW && active) {
            when {
                request != null -> request = null
                page == TodayPage.WORKS && query.isNotEmpty() -> query = ""
                else -> navigate(TodayPage.NOW)
            }
        }
        BoxWithConstraints(Modifier.fillMaxWidth().weight(1f).imePadding().semantics {
            paneTitle = "我的今天"
        }.onPreviewKeyEvent { event ->
            if (event.isCtrlPressed && !event.isAltPressed && !event.isShiftPressed &&
                event.key == Key.F && active) {
                if (event.type == KeyEventType.KeyUp) find()
                true
            } else if (page == TodayPage.WORKS && event.isCtrlPressed &&
                event.key == Key.Enter && !event.isAltPressed && !event.isShiftPressed) {
                if (event.type == KeyEventType.KeyUp) submit()
                true
            } else false
        }) {
            val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
            val wide = maxWidth >= 720.dp * scale
            val short = maxHeight < 335.dp * scale
            val gutter = if (wide) 28.dp else 16.dp
            val colors = MaterialTheme.colorScheme
            Column(Modifier.fillMaxSize()) {
                Row(Modifier.fillMaxWidth().padding(start = gutter, end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    if (wide) {
                        Text("我的今天", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.width(24.dp))
                    }
                    CollectionTabs(TodayPage.entries.map { it.label }, page.ordinal,
                        { navigate(TodayPage.entries[it]) }, Modifier.weight(1f), enabled = active)
                    Box(Modifier.width(if (wide) 84.dp else 24.dp), contentAlignment = Alignment.Center) {
                        if (rememberDelayedBusy(loading)) {
                            MotionBusyIndicator(Modifier.size(16.dp), strokeWidth = 1.5.dp)
                        } else if (wide && !loading) {
                            Text(remember(refresh) { formatInstantMillis(wallTimeMillis(), "M月d日") },
                                style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    if (wide && page != TodayPage.WORKS) {
                        MotionIconButton(onClick = { find() }, tooltip = "查找作品", modifier = Modifier.size(44.dp)) {
                            Icon(Icons.Outlined.Search, "查找作品", Modifier.size(20.dp))
                        }
                    }
                    Box {
                        var expanded by remember(page) { mutableStateOf(false) }
                        MotionIconButton(onClick = { expanded = !expanded }, tooltip = "下载与本地内容",
                            modifier = Modifier.size(44.dp), enabled = active) {
                            Icon(Icons.Outlined.FileDownload, "下载与本地内容", Modifier.size(20.dp))
                        }
                        AnchoredActionMenu(expanded && active, kinds.map { kind ->
                            ActionMenuEntry(if (kind == TodayKind.GAME) "游戏存储" else kind.label + "下载") {
                                if (accepting() && pending == null && selectedOnline == null &&
                                    pendingRelay == null && pendingLocal == null) {
                                    pendingLocal = kind
                                    keyboard?.hide()
                                    dismiss()
                                }
                            }
                        }, { expanded = false }, backdrop)
                    }
                    MotionIconButton(onClick = dismiss, tooltip = "关闭", modifier = Modifier.size(44.dp)) {
                        Icon(Icons.Outlined.Close, "关闭", Modifier.size(20.dp))
                    }
                }
                if (catalog.unavailable.isNotEmpty() && !loading) {
                    Row(Modifier.padding(horizontal = gutter).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(catalog.unavailable.joinToString("、") { it.label } + "载入失败", Modifier.weight(1f)
                            .semantics { liveRegion = LiveRegionMode.Polite }, maxLines = 2,
                            overflow = TextOverflow.Ellipsis, color = colors.error, style = MaterialTheme.typography.bodySmall)
                        MotionIconButton(onClick = { refresh++ }, tooltip = "重新载入", modifier = Modifier.size(44.dp)) {
                            Icon(Icons.Outlined.Refresh, "重新载入", Modifier.size(18.dp))
                        }
                    }
                }
                when (page) {
                    TodayPage.NOW -> TodayOverview(entries, todayPosition, wide, loading, open,
                        onAll = { navigate(TodayPage.WORKS) }, findTitle = { selected ->
                            val title = current.firstOrNull { it.key == selected.key && it.title == selected.title }?.title
                            if (!title.isNullOrBlank() && active && accepting()) {
                                scope = 0
                                query = title.trim()
                                navigate(TodayPage.WORKS)
                            }
                        }, relay = {
                            TodayRelay(controller) { review ->
                                if (accepting() && pending == null && selectedOnline == null && pendingRelay == null) {
                                    pendingRelay = review
                                    dismiss()
                                }
                            }
                        })
                    TodayPage.AGENDA -> key(agendaTicket) {
                        AgendaPanel(model, entries, loading, wide) { entry, progress ->
                            if (progress) open(entry)
                            else if (entry.eligible && pending == null && selectedOnline == null && accepting()) {
                                pending = TodaySelection(entry.key, false, detailOnly = true)
                                keyboard?.hide()
                                dismiss()
                            }
                        }
                    }
                    TodayPage.STATS -> savedPages.SaveableStateProvider("footprint") {
                        TodayFootprint(model, entries, Modifier.fillMaxWidth(), open)
                    }
                    TodayPage.WORKS -> {
                        Spacer(Modifier.height(6.dp))
                        Row(Modifier.fillMaxWidth().padding(horizontal = gutter),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ReadingQueryField(query, {
                                if (it != query) request = null
                                query = it.take(160)
                            }, if (wide) "搜本机收藏与历史 · 书名、作者、拼音" else "搜本机作品",
                                requester, Modifier.weight(1f), active = active)
                            if (online == null) {
                                MotionButton(onClick = submit, enabled = active && query.trim().length in 1..120,
                                    contentPadding = PaddingValues(horizontal = 14.dp), modifier = Modifier.widthIn(min = 84.dp).heightIn(min = 44.dp)) {
                                    Text("联网搜")
                                }
                            } else MotionTextButton(onClick = { request = null }, enabled = active,
                                modifier = Modifier.widthIn(min = 84.dp).heightIn(min = 44.dp)) { Text("仅本机") }
                        }
                        LaunchedEffect(focusTicket) {
                            if (focusTicket != 0 && pending == null && accepting()) {
                                requester.requestFocus()
                                keyboard?.show()
                                focusTicket = 0
                            }
                        }
                        val terms = remember(query) { readingTerms(query) }
                        val matches = rememberReadingMatches(entries, terms, keepPrevious = false) { it.terms }
                        val results = matches.orEmpty()
                        val tabs = remember(kinds) { listOf("全部") + kinds.map { it.label } }
                        val kind = kinds.getOrNull(scope - 1)
                        val filtered = remember(results, kind) {
                            if (kind == null) results else results.filter { it.kind == kind }
                        }
                        if (!short || scope != 0 || online != null) CollectionTabs(tabs, scope, {
                            if (scope != it) {
                                if (search?.kinds?.size == 1) request = null
                                scope = it
                            }
                        }, Modifier.fillMaxWidth().padding(horizontal = gutter), enabled = active)
                        if (query.trim().length > 120) Text("联网查询最多 120 字", Modifier.padding(horizontal = gutter),
                            style = MaterialTheme.typography.bodySmall, color = colors.error)
                        WorkCenter(model, filtered, entries, workPosition, wide, loading || matches == null,
                            query.trim(), kind, online, open, remoteOpen)
                    }
                }
            }
        }
    }
}
