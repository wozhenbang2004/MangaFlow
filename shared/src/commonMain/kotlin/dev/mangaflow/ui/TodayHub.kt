package dev.mangaflow.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import dev.mangaflow.MangaViewModel
import dev.mangaflow.anime.AnimeWatchProgress
import dev.mangaflow.novel.NovelCheckpoint
import dev.mangaflow.data.Manga
import dev.mangaflow.galgame.galPlatformAvailable
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.storage.ReadingProgress
import dev.mangaflow.ui.motion.*
import dev.mangaflow.ui.platform.formatUiDate
import dev.mangaflow.ui.platform.localToday
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private enum class TodayPage(val label: String) { NOW("今天"), WORKS("作品中心"), AGENDA("追更"), STATS("足迹") }

private sealed interface TodaySelection {
    class Local(val entry: TodayEntry, val event: AgendaEvent?) : TodaySelection
    data class Remote(val work: OnlineWork) : TodaySelection
    data class Downloads(val kind: TodayKind, val fromSummary: Boolean) : TodaySelection
    data class Relay(val review: Boolean) : TodaySelection
}

@Composable
internal fun TodayHub(
    model: MangaViewModel,
    favorites: List<Manga>,
    history: List<ReadingProgress>,
    backdrop: HazeState?,
    onDismiss: () -> Unit,
    onManga: (Manga, ReadingProgress?, MangaAgendaTarget?) -> Unit,
    onNovel: (String, Boolean, NovelCheckpoint?, String?) -> Unit,
    onAnime: (String, Boolean, AnimeWatchProgress?, String?, AgendaEvent?) -> Unit,
    onGame: (String, Long) -> Unit,
    onOnline: (OnlineWork) -> Unit,
    onLocal: (kind: TodayKind, gameStorage: Boolean) -> Unit,
    agendaTicket: Int,
    returning: WorkCenterReturn?,
    onLeaveWorks: (WorkCenterReturn?) -> Unit,
) {
    var refresh by remember { mutableIntStateOf(0) }
    val animeSources = rememberTodayAnimeSources(refresh)
    val catalog = rememberTodayCatalog(model, favorites, history, refresh, animeSources)
    var pending by remember { mutableStateOf<TodaySelection?>(null) }
    var page by remember { mutableStateOf(when {
        agendaTicket != 0 -> TodayPage.AGENDA
        returning != null -> TodayPage.WORKS
        else -> TodayPage.NOW
    }) }
    var query by remember { mutableStateOf(returning?.query.orEmpty()) }
    var scope by remember { mutableIntStateOf(returning?.scope ?: 0) }
    val kinds = remember {
        TodayKind.entries.filter {
            (it != TodayKind.GAME || galPlatformAvailable) &&
                (it != TodayKind.NOVEL || platformKind != PlatformKind.IOS)
        }
    }
    var ticket by remember { mutableIntStateOf(returning?.search?.id ?: 0) }
    var request by remember { mutableStateOf(returning?.search) }
    val search = request?.takeIf { page == TodayPage.WORKS && it.query == query.trim() }
    val online = search?.let { session -> key(session) { rememberOnlineCatalog(model, session) } }
    val latestOnline by rememberUpdatedState(online)
    val active = pending == null
    var focusTicket by remember { mutableIntStateOf(0) }
    val todayPosition = rememberLazyGridState()
    val workState = remember(query.trim(), search?.id) {
        returning?.takeIf { it.query == query && it.search === search }?.state ?: WorkCenterState()
    }
    val workPosition = remember(workState, scope) { LazyGridState() }
    fun retainWorkResults() {
        if (page != TodayPage.WORKS) {
            onLeaveWorks(null)
            return
        }
        workState.leave(scope, workPosition, opening = true)
        val localOnly = search?.let { OnlineQuery(it.id, it.query, it.kinds, latestOnline?.groups.orEmpty()) }
        onLeaveWorks(WorkCenterReturn(query, scope, localOnly, workState))
    }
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
    var relay by remember { mutableStateOf<Boolean?>(null) }
    val controller = model.services.lanReadingSync
    if (relay != null) {
        LanReadingSyncSheet(controller, reviewFirst = relay == true) { relay = null }
        return
    }
    val current by rememberUpdatedState(liveRows)
    val groups = remember(entries) { entries.filter { it.eligible }.groupBy { it.kind } }
    val shown = page
    val agenda = if (shown == TodayPage.NOW || shown == TodayPage.AGENDA)
        rememberTodayAgenda(model, entries, groups, fullCalendar = shown == TodayPage.AGENDA,
            unavailable = catalog.unavailable, loading = loading) else null
    val latestAgenda by rememberUpdatedState(agenda)
    val downloads = if (page == TodayPage.NOW) rememberTodayDownloads(model, groups, animeSources) else emptyMap()
    val latestDownloads by rememberUpdatedState(downloads)
    MotionBottomSheet(
        onDismissRequest = {
            // Re-resolve after the close animation. A changed or cleared checkpoint
            // must not silently turn a resume gesture into another action.
            val target = pending
            pending = null
            when (target) {
                is TodaySelection.Local -> {
                    val entry = current[target.entry.key]
                    val event = target.event
                    val detail = event?.opensProgress == false
                    if (entry == null || !entry.eligible || !detail && entry.resume != target.entry.resume ||
                        event != null && (event.owner != entry.key || event !in latestAgenda?.events.orEmpty())) {
                        onDismiss()
                    } else {
                        retainWorkResults()
                        // Destination stores compare the originally offered cursor before acting.
                        (if (detail) entry.copy(resume = false) else target.entry).open(onManga, onNovel, onAnime, onGame, event?.takeUnless { it.type == AgendaType.PLAN })
                    }
                }
                is TodaySelection.Remote -> {
                    val work = target.work
                    val group = latestOnline?.groups?.firstOrNull { it.kind == work.kind && work in it.rows }
                    if (group == null) onDismiss() else {
                        retainWorkResults()
                        val destination = if (work is OnlineWork.Book)
                            work.copy(editions = group.rows.filterIsInstance<OnlineWork.Book>().map { it.book })
                        else work
                        onOnline(destination)
                    }
                }
                is TodaySelection.Downloads -> {
                    if (target.fromSummary && target.kind !in latestDownloads) onDismiss()
                    else onLocal(target.kind, target.kind == TodayKind.GAME && !target.fromSummary)
                }
                is TodaySelection.Relay -> relay = target.review
                null -> onDismiss()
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
        fun select(target: TodaySelection) {
            if (pending == null && accepting()) {
                pending = target
                keyboard?.hide()
                dismiss()
            }
        }
        val open: (TodayEntry) -> Unit = { entry ->
            if (entry.eligible) select(TodaySelection.Local(entry, null))
        }
        val openEvent: (AgendaEvent) -> Unit = { event ->
            val entry = latestAgenda?.visible?.get(event.owner)
            if (entry != null && event in latestAgenda?.events.orEmpty())
                select(TodaySelection.Local(entry, event))
        }
        LaunchedEffect(agendaTicket) {
            if (agendaTicket > 0) navigate(TodayPage.AGENDA)
        }
        val remoteOpen: (OnlineWork) -> Unit = { work ->
            if (request == search &&
                online?.groups?.any { it.kind == work.kind && work in it.rows } == true) {
                select(TodaySelection.Remote(work))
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
                page == TodayPage.WORKS && scope == 0 && workState.showLinks -> {
                    workState.showLinks = false
                    workPosition.requestScrollToItem(0)
                }
                request != null -> request = null
                page == TodayPage.WORKS && query.isNotEmpty() -> query = ""
                else -> navigate(TodayPage.NOW)
            }
        }
        BoxWithConstraints(Modifier.fillMaxWidth().weight(1f).imePadding().semantics {
            paneTitle = "我的今天"
        }.pointerInput(workState, page) {
            if (page == TodayPage.WORKS) awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                workState.userInput()
            }
        }.onPreviewKeyEvent { event ->
            if (page == TodayPage.WORKS && event.type == KeyEventType.KeyDown) workState.userInput()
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
            val compactActions = maxWidth < (if (short) 405.dp else 328.dp) * scale
            val gutter = if (wide) 28.dp else 16.dp
            val colors = MaterialTheme.colorScheme
            val shortTitles = maxWidth < 350.dp * scale
            val pageNames = remember { TodayPage.entries.map { it.label } }
            val navigation = if (shortTitles) listOf("今天", "作品", "追更", "足迹") else pageNames
            Column(Modifier.fillMaxSize()) {
                Row(Modifier.fillMaxWidth().padding(start = gutter, end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    if (wide) {
                        Text("我的今天", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.width(24.dp))
                    }
                    CollectionTabs(navigation, page.ordinal,
                        { navigate(TodayPage.entries[it]) }, Modifier.weight(1f), enabled = active, descriptions = pageNames)
                    Box(Modifier.width(if (wide) 84.dp else if (shortTitles) 16.dp else 24.dp), contentAlignment = Alignment.Center) {
                        if (rememberDelayedBusy(loading)) {
                            MotionBusyIndicator(Modifier.size(16.dp), strokeWidth = 1.5.dp)
                        } else if (wide && !loading) {
                            Text(formatUiDate(agenda?.today ?: localToday(), "M月d日"),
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
                                select(TodaySelection.Downloads(kind, fromSummary = false))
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
                when (shown) {
                    TodayPage.NOW -> TodayOverview(entries, liveRows, todayPosition, wide, loading, open,
                        onAll = { navigate(TodayPage.WORKS) }, findTitle = { selected ->
                            val title = current[selected.key]?.takeIf { it.title == selected.title }?.title
                            if (!title.isNullOrBlank() && pending == null && accepting()) {
                                scope = 0
                                query = title.trim()
                                navigate(TodayPage.WORKS)
                            }
                        }, relay = {
                            TodayRelay(controller) { review -> select(TodaySelection.Relay(review)) }
                        }, agenda = requireNotNull(agenda),
                        onAgenda = { navigate(TodayPage.AGENDA) }, openEvent = openEvent,
                        downloads = downloads, onDownloads = { kind ->
                            if (page == TodayPage.NOW && kind in latestDownloads)
                                select(TodaySelection.Downloads(kind, fromSummary = true))
                        })
                    TodayPage.AGENDA -> key(agendaTicket) {
                        AgendaPanel(model, entries, loading, wide, requireNotNull(agenda), openEvent)
                    }
                    TodayPage.STATS -> savedPages.SaveableStateProvider("footprint") {
                        TodayFootprint(model, entries, kinds, Modifier.fillMaxWidth(), open)
                    }
                    TodayPage.WORKS -> {
                        val tabs = remember(kinds) { listOf("全部") + kinds.map { it.label } }
                        val kind = kinds.getOrNull(scope - 1)
                        val selectScope: (Int) -> Unit = { next ->
                            if (active && accepting() && scope != next) {
                                workState.leave(scope, workPosition)
                                if (search?.kinds?.size == 1) request = null
                                scope = next
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        Row(Modifier.fillMaxWidth().padding(horizontal = gutter),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ReadingQueryField(query, {
                                if (it != query) request = null
                                query = it.take(160).trimEnd { char -> char.isHighSurrogate() }
                            }, if (wide) "搜本机收藏与历史 · 书名、作者、拼音" else "搜本机作品",
                                requester, Modifier.weight(1f), active = active)
                            if (short) Box {
                                var expanded by remember { mutableStateOf(false) }
                                MotionTextButton(onClick = { expanded = !expanded }, enabled = active,
                                    modifier = Modifier.heightIn(min = 44.dp).semantics { contentDescription = "搜索范围，当前" + tabs[scope] },
                                    contentPadding = PaddingValues(horizontal = 6.dp)) {
                                    if (compactActions) Icon(Icons.Outlined.FilterList, null,
                                        Modifier.size(19.dp), tint = if (scope == 0) colors.onSurfaceVariant else colors.primary)
                                    else Text(tabs[scope], maxLines = 1)
                                }
                                AnchoredActionMenu(expanded && active, tabs.mapIndexed { index, label ->
                                    ActionMenuEntry(label, selected = index == scope) { selectScope(index) }
                                }, { expanded = false }, backdrop)
                            }
                            val buttonWidth = if (compactActions) 48.dp else if (wide) 120.dp * scale else 84.dp * scale
                            if (online == null) {
                                MotionButton(onClick = submit, enabled = active && query.trim().length in 1..120,
                                    contentPadding = PaddingValues(horizontal = 8.dp),
                                    modifier = Modifier.width(buttonWidth).heightIn(min = 44.dp).semantics {
                                        contentDescription = "联网搜索" + (kind?.label ?: "全部专区")
                                    }) {
                                    if (compactActions) Icon(Icons.Outlined.Language, null, Modifier.size(20.dp))
                                    else Text(if (wide) "联网搜 · " + tabs[scope] else "联网搜", maxLines = 1)
                                }
                            } else MotionTextButton(onClick = { request = null }, enabled = active,
                                contentPadding = PaddingValues(horizontal = 6.dp),
                                modifier = Modifier.width(buttonWidth).heightIn(min = 44.dp)) {
                                if (compactActions) Icon(Icons.Outlined.Close, "关闭联网结果，仅搜本机", Modifier.size(20.dp))
                                else Text("仅本机", maxLines = 1)
                            }
                        }
                        LaunchedEffect(focusTicket) {
                            if (focusTicket != 0 && pending == null && accepting()) {
                                if (requester.requestSearchFocus { pending == null && accepting() && page == TodayPage.WORKS })
                                    keyboard?.show()
                                focusTicket = 0
                            }
                        }
                        val terms = remember(query) { readingTerms(query) }
                        val matches = rememberReadingMatches(entries, terms, keepPrevious = false) { it.terms }
                        val results = matches.orEmpty()
                        val filtered = remember(results, kind) {
                            if (kind == null) results else results.filter { it.kind == kind }
                        }
                        if (!short) {
                            val byKind = remember(results) { results.groupingBy { it.kind }.eachCount() }
                            val counts = remember(byKind, online?.groups, kinds, matches == null) {
                                val numbers = kinds.map { medium ->
                                    val group = online?.groups?.firstOrNull { it.kind == medium }
                                    when {
                                        group != null && group.rows.isEmpty() && group.loading -> null
                                        group != null -> group.rows.size
                                        matches == null -> null
                                        else -> byKind[medium] ?: 0
                                    }
                                }
                                listOf(numbers.filterNotNull().sum().takeIf { numbers.any { it != null } }) + numbers
                            }
                            Row(Modifier.fillMaxWidth().padding(horizontal = gutter),
                                verticalAlignment = Alignment.CenterVertically) {
                                val showingOnline = online?.groups?.size == kinds.size
                                CollectionTabs(tabs, scope, selectScope, Modifier.weight(1f), enabled = active,
                                    counts = counts.takeIf { online == null || showingOnline },
                                    unit = if (showingOnline) "项联网结果" else "部本机作品")
                                if (wide) Text(if (online == null && platformKind == PlatformKind.DESKTOP)
                                    "本机 · Ctrl + Enter 联网搜索" else if (online == null) "本机作品"
                                    else if (showingOnline) "联网结果 · 按来源筛选" else "联网 · ${kind?.label.orEmpty()}",
                                    color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelMedium,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        if (query.trim().length > 120) Text("联网查询最多 120 字", Modifier.padding(horizontal = gutter),
                            style = MaterialTheme.typography.bodySmall, color = colors.error)
                        WorkCenter(model, filtered, entries, workPosition, workState, scope, wide, loading || matches == null,
                            query.trim(), kind, online, open, remoteOpen)
                    }
                }
            }
        }
    }
}
