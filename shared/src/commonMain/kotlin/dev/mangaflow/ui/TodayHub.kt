package dev.mangaflow.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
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
import dev.mangaflow.platform.formatInstantMillis
import dev.mangaflow.platform.wallTimeMillis
import dev.mangaflow.storage.ReadingProgress
import dev.mangaflow.ui.motion.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private enum class TodayPage(val label: String) { NOW("今天"), WORKS("找作品"), STATS("足迹") }

private data class TodaySelection(val key: String, val resume: Boolean)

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
) {
    var refresh by remember { mutableIntStateOf(0) }
    val catalog = rememberTodayCatalog(model, favorites, history, refresh)
    var pending by remember { mutableStateOf<TodaySelection?>(null) }
    var page by remember { mutableStateOf(TodayPage.NOW) }
    var query by remember { mutableStateOf("") }
    var scope by remember { mutableIntStateOf(0) }
    var focusTicket by remember { mutableIntStateOf(0) }
    val todayPosition = rememberLazyGridState()
    val workPosition = key(scope, query.trim()) { rememberLazyGridState() }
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
    MotionBottomSheet(
        onDismissRequest = {
            // Re-resolve after the close animation. A changed or cleared checkpoint
            // must not silently turn a resume gesture into another action.
            val target = pending
            pending = null
            val live = target?.let { id -> current.firstOrNull {
                it.key == id.key && it.resume == id.resume && it.eligible
            } }
            if (live == null) onDismiss() else live.open(onManga, onNovel, onAnime, onGame)
        },
        backdrop = backdrop, desktopWidth = 1000.dp,
        containerColor = MaterialTheme.colorScheme.background,
    ) { dismiss ->
        val keyboard = LocalSoftwareKeyboardController.current
        val focus = LocalFocusManager.current
        val accepting = LocalMotionSheetAcceptsCallbacks.current
        val navigate: (TodayPage) -> Unit = { next ->
            if (accepting() && pending == null && next != page) {
                focus.clearFocus(force = true)
                keyboard?.hide()
                page = next
            }
        }
        val open: (TodayEntry) -> Unit = { entry ->
            if (entry.eligible && pending == null && accepting()) {
                pending = TodaySelection(entry.key, entry.resume)
                keyboard?.hide()
                dismiss()
            }
        }
        val find: () -> Unit = {
            navigate(TodayPage.WORKS)
            focusTicket++
        }
        SearchLayerBackHandler(page != TodayPage.NOW && pending == null) {
            if (page == TodayPage.WORKS && query.isNotEmpty()) query = "" else navigate(TodayPage.NOW)
        }
        BoxWithConstraints(Modifier.fillMaxWidth().weight(1f).imePadding().semantics {
            paneTitle = "我的今天"
        }.onPreviewKeyEvent { event ->
            if (event.isCtrlPressed && !event.isAltPressed && !event.isShiftPressed &&
                event.key == Key.F && pending == null) {
                if (event.type == KeyEventType.KeyUp) find()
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
                        { navigate(TodayPage.entries[it]) }, Modifier.weight(1f), enabled = pending == null)
                    Box(Modifier.width(if (wide) 84.dp else 24.dp), contentAlignment = Alignment.Center) {
                        if (rememberDelayedBusy(loading)) {
                            MotionBusyIndicator(Modifier.size(16.dp), strokeWidth = 1.5.dp)
                        } else if (wide && !loading) {
                            Text(remember(refresh) { formatInstantMillis(wallTimeMillis(), "M月d日") },
                                style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    if (wide) {
                        MotionIconButton(onClick = { find() }, tooltip = "查找作品", modifier = Modifier.size(44.dp)) {
                            Icon(Icons.Outlined.Search, "查找作品", Modifier.size(20.dp))
                        }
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
                        onAll = { navigate(TodayPage.WORKS) })
                    TodayPage.STATS -> savedPages.SaveableStateProvider("footprint") {
                        TodayFootprint(model, entries, Modifier.fillMaxWidth(), open)
                    }
                    TodayPage.WORKS -> {
                        Spacer(Modifier.height(6.dp))
                        ReadingQueryField(query, { query = it.take(160) }, "搜收藏与历史 · 书名、作者、拼音",
                            requester, Modifier.padding(horizontal = gutter), active = pending == null)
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
                        val tabs = remember { listOf("全部") + TodayKind.entries.map { it.label } }
                        val counts = remember(results) {
                            val totals = IntArray(tabs.size)
                            results.forEach { totals[it.kind.ordinal + 1]++ }
                            totals[0] = results.size
                            totals.toList()
                        }
                        val filtered = remember(results, scope) {
                            if (scope == 0) results else results.filter { it.kind.ordinal + 1 == scope }
                        }
                        if (!short || scope != 0) CollectionTabs(tabs, scope, { scope = it },
                            Modifier.fillMaxWidth().padding(horizontal = gutter), counts = counts.takeIf { matches != null })
                        TodayWorks(filtered, workPosition, wide, loading || matches == null, terms.isNotEmpty(), open)
                    }
                }
            }
        }
    }
}
