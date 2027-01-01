package dev.mangaflow.galgame

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.mangaflow.ui.ResumeSpotlight
import dev.mangaflow.ui.CollectionTabs
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.todayVisible
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Only confirmed opens on a registered local edition or a live embedded window qualify.
 * A launch request, an imported duration or another edition of the same title never does. */
private fun recentGames(
    records: List<GalGame>, windows: Map<String, Long>, hidden: Set<String>, authorized: Boolean, local: Boolean,
): List<GalGame> {
    if (local) return records.filter { game ->
        game.todayVisible(hidden, authorized) && (game.id in windows || game.hasGalLaunchTarget() &&
            (game.folderUri != null || game.androidPackageName != null || game.pspDocumentUri != null))
    }.sortedWith(compareByDescending<GalGame> { it.id in windows }
        .thenByDescending { windows[it.id] ?: it.lastOpenedAt }.thenByDescending { it.addedAt })
    val limit = maxOf(5, windows.size)
    val selected = ArrayList<GalGame>(limit + 1)
    fun time(game: GalGame) = windows[game.id] ?: game.lastOpenedAt
    for (game in records) {
        if (time(game) <= 0 || !game.todayVisible(hidden, authorized)) continue
        val running = game.id in windows
        val index = selected.indexOfFirst {
            if (running != (it.id in windows)) running else time(it) < time(game)
        }
        if (index < 0 && selected.size == limit) continue
        if (!running && !game.hasGalLaunchTarget()) continue
        if (index < 0) selected.add(game) else selected.add(index, game)
        if (selected.size > limit) selected.removeAt(limit)
    }
    return selected
}

internal enum class GalShelfPage(val title: String) { RECENT("继续游戏"), LOCAL("本机入口"), RUNNING("运行中"), PICKS("为你选") }

@Composable
internal fun GalRecentPanel(
    library: GalGameLibrary, checks: GalAppChecks, hidden: Set<String>, authorized: Boolean,
    enabled: Boolean, page: GalShelfPage, personalPicks: Boolean, catalog: List<GalCatalogGroup>,
    retrying: Boolean, onRetry: () -> Unit,
    runningActions: List<GalWindowLink>,
    onPage: (GalShelfPage) -> Unit, onDismiss: () -> Unit, onLibrary: (() -> Unit)?,
    onCatalog: (GalCatalogGroup) -> Unit,
    onChoose: (GalGame, GalRunningSession?, Boolean) -> Unit,
) {
    GalPanel("本机游戏", onDismiss, maximumWidth = 680.dp,
        footerInHeader = true, footer = if (onLibrary == null) null else ({
            MotionTextButton(onClick = onLibrary, enabled = enabled) { Text("打开游戏库") }
        })) {
        val pages = GalShelfPage.entries.filter {
            (it != GalShelfPage.PICKS || personalPicks) &&
                (it != GalShelfPage.RUNNING || runningActions.isNotEmpty() || page == GalShelfPage.RUNNING)
        }
        CollectionTabs(pages.map { it.title }, pages.indexOf(page).coerceAtLeast(0),
            { onPage(pages[it]) }, Modifier.fillMaxWidth(), enabled = enabled)
        val items = library.items
        when {
            page == GalShelfPage.RUNNING -> GalRunningRows(runningActions, enabled)
            retrying -> GalLoadingLine("正在重新读取游戏库…")
            library.unreadable -> {
                Text("暂时无法读取游戏库，已有记录已保留。")
                MotionTextButton(onClick = onRetry, enabled = enabled) { Text("重新读取游戏库") }
            }
            items == null -> Text("正在读取本机记录…")
            page != GalShelfPage.PICKS -> key(page) {
                GalRecentRows(items, library, checks, hidden, authorized, enabled, page == GalShelfPage.LOCAL, onChoose)
            }
            personalPicks -> GalPickDeck(items, library.activeSessions.toSet(), hidden, authorized, catalog, enabled) { pick ->
                if (pick.group != null) onCatalog(pick.group) else onChoose(pick.game, null, false)
            }
            else -> Unit
        }
    }
}

@Composable
private fun GalRecentRows(
    items: List<GalGame>, library: GalGameLibrary, checks: GalAppChecks, hidden: Set<String>, authorized: Boolean,
    enabled: Boolean, local: Boolean, onChoose: (GalGame, GalRunningSession?, Boolean) -> Unit,
) {
    val windows = buildMap {
        for (id in library.activeSessions) {
            val session = library.runningGame(id) ?: continue
            if (session.display != null) put(id, session.openedAt)
        }
    }
    // Immediately drop stale rows when visibility or the library changes, including during an IO restore.
    var rows by remember(items, windows, hidden, authorized) {
        mutableStateOf<Pair<List<GalGame>, Map<String, String>>?>(null)
    }
    LaunchedEffect(items, windows, hidden, authorized) {
        rows = withContext(Dispatchers.Default) {
            val games = recentGames(items, windows, hidden, authorized, local)
            games to galShelfLabels(games)
        }
    }
    val games = rows?.first.orEmpty()
    val names = rows?.second.orEmpty()
    var choice by remember { mutableStateOf<GalVersionSelection?>(null) }
    var shown by remember { mutableIntStateOf(10) }
    val selected = games.firstOrNull { choice?.matches(it) == true } ?: games.firstOrNull()
    val ink = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (selected == null) {
            Text(when {
                rows == null -> "正在读取本机记录…"
                local -> "暂无已关联的启动入口。可在游戏库添加目录或关联已安装的应用。"
                else -> "暂无可继续的本机游戏。仅发出启动请求的记录可在「最近」中查看。"
            }, style = MaterialTheme.typography.bodyMedium)
        } else {
            val active = library.runningGame(selected.id)
            val reveal = remember { BringIntoViewRequester() }
            LaunchedEffect(choice) {
                if (choice != null) {
                    withFrameNanos { }
                    reveal.bringIntoView()
                }
            }
            key(selected, active) {
                val game = selected
                val mode = galEntryMode(game, library, checks)
                val details = !mode.playable && mode != GalEntryMode.CHECKING
                val session = when {
                    active != null -> "本次运行 ${rememberGalElapsed(active.elapsedMillis)}"
                    game.id in library.pendingHostWrites || game.id in library.failedPlaytimes -> "游玩记录待同步"
                    else -> library.lastPlayLabel(game)
                }
                val time = galActivityLabel(game, GalRecentScope.OPENED, compact = true, sessionSummary = session)
                val caption = listOfNotNull(names[game.id], mode.label.takeIf { details }, galLibraryLocationLabel(game),
                    game.playStatus.takeUnless { it == GalPlayStatus.UNMARKED }?.title).joinToString(" · ")
                val art = remember(game.cover, game.artwork) {
                    GalCoverState(GalCoverImages(game.cover, game.artwork), wide = false)
                }
                ResumeSpotlight(
                    modifier = Modifier.bringIntoViewRequester(reveal),
                    title = game.title, kicker = caption, position = time ?: "尚无确认打开记录",
                    action = if (details) "查看本机版本" else mode.title(game),
                    enabled = enabled && (mode.playable || details),
                    onResume = { onChoose(game, active, mode.playable) },
                    secondaryLabel = if (details) null else "版本详情",
                    onSecondary = { onChoose(game, active, false) },
                    coverRatio = if (game.cover.isNullOrBlank() && !game.artwork.isNullOrBlank()) 1.7f else 2f / 3f,
                    cover = { frame ->
                        Box(frame) { GalCoverPicture(art, Modifier.fillMaxSize(), cacheOnly = true) }
                    },
                )
            }
            if (local) Text("仅列出本机已关联的入口。部分游戏启动时仍需联网。",
                color = ink.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            if (games.size > 1) {
                Text("切换作品或版本", Modifier.semantics { heading() }, color = ink.onSurfaceVariant,
                    style = MaterialTheme.typography.labelLarge)
                for (game in games.take(if (local) shown else games.size)) if (game.id != selected.id) key(game.id, game.addedAt) {
                    MotionTextButton(onClick = { choice = GalVersionSelection(game) }, enabled = enabled,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp)) {
                        GalShelfJacket(game, Modifier.size(width = 40.dp, height = 52.dp))
                        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                            Text(game.title, style = MaterialTheme.typography.titleSmall, color = ink.onSurface,
                                maxLines = 2, overflow = TextOverflow.Ellipsis)
                            val activity = if (game.id in windows) "窗口运行中"
                                else galActivityLabel(game, GalRecentScope.OPENED, compact = true)
                            Text(listOfNotNull(names[game.id], galLibraryLocationLabel(game), activity).joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall, color = ink.onSurfaceVariant,
                                maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        Icon(Icons.Outlined.ChevronRight, null, Modifier.size(18.dp))
                    }
                }
                if (local && shown < games.size) MotionTextButton(onClick = { shown += 10 }, enabled = enabled) {
                    Text("更多本机入口 · $shown / ${games.size}")
                }
            }
        }
    }
}

@Composable
private fun GalRunningRows(links: List<GalWindowLink>, enabled: Boolean) {
    if (links.isEmpty()) {
        Text("暂无可控的运行中游戏窗口。外部交接启动的游戏请在原窗口保存并关闭。")
        return
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        for (link in links) key(link.session.windowToken) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(link.title, style = MaterialTheme.typography.titleSmall, maxLines = 2,
                    overflow = TextOverflow.Ellipsis)
                Text("本次运行 ${rememberGalElapsed(link.session.elapsedMillis)}",
                    color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MotionTextButton(onClick = link.resume, enabled = enabled && link.enabled,
                        modifier = Modifier.weight(1f).heightIn(min = 44.dp)) { Text("回到游戏") }
                    val close = link.close
                    if (close != null) MotionTextButton(onClick = close,
                        enabled = enabled && link.enabled && !link.closing,
                        modifier = Modifier.weight(1f).heightIn(min = 44.dp)) {
                        Text(if (link.closing) "等待游戏确认…" else "退出游戏")
                    }
                }
                if (link.close == null) Text("请在游戏窗口保存并退出。", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
