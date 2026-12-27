package dev.mangaflow.galgame

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.SportsEsports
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
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.todayVisible
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Only confirmed opens on a registered local edition or a live embedded window qualify.
 * A launch request, an imported duration or another edition of the same title never does. */
private fun recentGames(
    records: List<GalGame>, windows: Map<String, Long>, hidden: Set<String>, authorized: Boolean,
): List<GalGame> {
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

@Composable
internal fun GalRecentPanel(
    library: GalGameLibrary, checks: GalAppChecks, hidden: Set<String>, authorized: Boolean,
    enabled: Boolean, onDismiss: () -> Unit, onLibrary: () -> Unit,
    onChoose: (GalGame, GalRunningSession?, Boolean) -> Unit,
) {
    val items = library.items
    val windows = buildMap {
        for (id in library.activeSessions) {
            val session = library.runningGame(id) ?: continue
            if (session.display != null) put(id, session.openedAt)
        }
    }
    // Immediately drop stale rows when visibility or the library changes, including during an IO restore.
    var rows by remember(items, windows, hidden, authorized) { mutableStateOf<List<GalGame>?>(null) }
    LaunchedEffect(items, windows, hidden, authorized) {
        if (items != null) rows = withContext(Dispatchers.Default) { recentGames(items, windows, hidden, authorized) }
    }
    val games = rows.orEmpty()
    var choice by remember { mutableStateOf<String?>(null) }
    val selected = games.firstOrNull { it.id == choice } ?: games.firstOrNull()
    val ink = MaterialTheme.colorScheme
    GalPanel("本机续玩", onDismiss, maximumWidth = 680.dp, footerInHeader = true, footer = {
        MotionTextButton(onClick = onLibrary, enabled = enabled) { Text("打开游戏库") }
    }) {
        if (selected == null) {
            Text(when {
                library.unreadable -> "暂时无法读取游戏库，已有记录已保留。"
                rows == null -> "正在读取本机记录…"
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
                val build = game.androidVersionCode?.let { "版本号 $it" }
                    ?: game.executable?.substringAfterLast('/')?.substringAfterLast('\\')
                val caption = listOfNotNull(mode.label.takeIf { details },
                    game.playStatus.takeUnless { it == GalPlayStatus.UNMARKED }?.title,
                    resolveGalRunner(game).takeUnless { it == GalRunner.AUTO }?.title, build).joinToString(" · ")
                val art = remember(game.cover, game.artwork) {
                    GalCoverState(GalCoverImages(game.cover, game.artwork), wide = false)
                }
                ResumeSpotlight(
                    modifier = Modifier.bringIntoViewRequester(reveal),
                    title = game.title, kicker = caption, position = time.orEmpty(),
                    action = if (details) "查看本机版本" else mode.title(game),
                    enabled = enabled && (mode.playable || details),
                    onResume = { onChoose(game, active, mode.playable) },
                    secondaryLabel = if (details) null else "版本详情",
                    onSecondary = { onChoose(game, active, false) },
                    coverRatio = if (game.cover.isNullOrBlank() && !game.artwork.isNullOrBlank()) 1.7f else 2f / 3f,
                    cover = { frame ->
                        Box(frame) { GalCoverPicture(art, game.title, Modifier.fillMaxSize(), cacheOnly = true) }
                    },
                )
            }
            if (games.size > 1) {
                Text("切换作品或版本", Modifier.semantics { heading() }, color = ink.onSurfaceVariant,
                    style = MaterialTheme.typography.labelLarge)
                for (game in games) if (game.id != selected.id) key(game.id) {
                    MotionTextButton(onClick = { choice = game.id }, enabled = enabled,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp)) {
                        Icon(Icons.Outlined.SportsEsports, null, Modifier.size(20.dp))
                        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                            Text(game.title, style = MaterialTheme.typography.titleSmall, color = ink.onSurface,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val activity = if (game.id in windows) "窗口运行中"
                                else galActivityLabel(game, GalRecentScope.OPENED, compact = true)
                            Text(listOfNotNull(activity, galLibraryLocationLabel(game)).joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall, color = ink.onSurfaceVariant,
                                maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        Icon(Icons.Outlined.ChevronRight, null, Modifier.size(18.dp))
                    }
                }
            }
        }
    }
}
