package dev.mangaflow.galgame

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.ui.DesktopVerticalScrollbar
import dev.mangaflow.ui.DiscoveryHeading
import dev.mangaflow.ui.motion.MotionTextButton

internal data class GalManagedFiles(
    val total: Long,
    val backups: Long,
    val backupsByGame: Map<String, Long>,
    val installs: Long? = null,
    val downloads: Long? = null,
    val engineSaves: Long? = null,
    val engines: Long? = null,
)

internal expect suspend fun galManagedFiles(context: PlatformContext, visibleGameIds: List<String>): GalManagedFiles?

internal suspend fun galManagedBytes(context: PlatformContext): Long? = galManagedFiles(context, emptyList())?.total

@Composable
internal fun GalStoragePanel(
    library: GalGameLibrary,
    canManage: Boolean,
    onDownloads: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalMangaContext.current
    val snapshot = library.browseSnapshot
    val ids = remember(snapshot) { snapshot.items.mapNotNull { game -> if (game.hidden) null else game.id } }
    var revision by remember { mutableStateOf(0) }
    val changes = library.saveStorageRevision
    var storage by remember(context, library, ids) { mutableStateOf<GalManagedFiles?>(null) }
    var reading by remember(context, library, revision, ids, changes) { mutableStateOf(true) }
    var gameId by rememberSaveable { mutableStateOf<String?>(null) }
    var addedAt by rememberSaveable { mutableStateOf<Long?>(null) }
    val list = rememberLazyListState()
    val selected = gameId?.let(snapshot.byId::get)?.takeIf { !it.hidden && it.addedAt == addedAt && canManage }
    // Reviewing a backup does not change storage. Defer a new walk until a write
    // finished, the visible set changed or the user requested a fresh count.
    val visible = selected == null && galInForeground() && library.loaded
    LaunchedEffect(context, library, revision, ids, changes, visible) {
        if (!visible || !reading) return@LaunchedEffect
        storage = galManagedFiles(context, ids)
        reading = false
    }
    if (selected != null) {
        key(selected.id, selected.addedAt) {
            GalPanel("存档 · ${selected.title}", onDismiss = { gameId = null; addedAt = null },
                dismissEnabled = library.activeSaveGame != selected.id) {
                selected.libraryBuildLabel()?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                GalSaveControls(selected, library, enabled = true, initiallyExpanded = true)
            }
        }
        return
    }
    val rows = remember(storage, snapshot) {
        storage?.backupsByGame.orEmpty().mapNotNull { (id, bytes) ->
            snapshot.byId[id]?.takeUnless(GalGame::hidden)?.let { it to bytes }
        }.sortedWith(compareByDescending<Pair<GalGame, Long>> { it.second }.thenBy { it.first.title })
    }
    GalPanel("游戏与存档空间", onDismiss, scrollContent = false, maximumWidth = 760.dp) {
        val desktop = platformKind == PlatformKind.DESKTOP
        Box(Modifier.fillMaxWidth()) {
            LazyColumn(Modifier.fillMaxWidth().padding(end = if (desktop) 12.dp else 0.dp),
                state = list, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item("summary") {
                    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        val usage = storage
                        DiscoveryHeading("应用内受管文件") {
                            if (reading) GalLoadingLine("统计中")
                            else MotionTextButton(onClick = { revision++ }) {
                                Text(if (usage == null) "重试" else "刷新")
                            }
                        }
                        if (usage != null) {
                            Text(galTransferAmount(usage.total), style = MaterialTheme.typography.headlineMedium)
                            @Composable
                            fun Category(name: String, bytes: Long?) {
                                if (bytes == null) return
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                                    Text(galTransferAmount(bytes), style = MaterialTheme.typography.labelLarge)
                                }
                            }
                            Category("默认安装目录", usage.installs)
                            Category("下载包", usage.downloads)
                            Category("存档备份", usage.backups)
                            Category("运行器存档", usage.engineSaves)
                            Category("运行核心与安装包", usage.engines)
                        } else if (!reading) {
                            Text("暂时无法完整读取目录，请检查存储设备后重试。", color = MaterialTheme.colorScheme.error)
                        }
                        Text("按文件大小统计。自选目录、外部媒体目录、公共下载和云存档均未计入。",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (canManage) MotionTextButton(onClick = onDownloads) { Text("查看下载与解压记录") }
                        else Text("当前作品或工具仍在使用。请先返回游戏库，再管理下载和存档。",
                            style = MaterialTheme.typography.bodySmall)
                        if (library.unreadable) Text("游戏库暂时无法读取，已保留原有备份。",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                        else if (rows.isNotEmpty()) {
                            DiscoveryHeading("本机备份", detail = "可见作品 · ${rows.size} 部")
                        } else if (!reading && usage != null) Text("当前可见作品暂无本机备份。", style = MaterialTheme.typography.bodySmall)
                    }
                }
                items(rows, key = { "backup:${it.first.id}" }) { (game, bytes) ->
                    MotionTextButton(onClick = {
                        if (library.currentGame(game.id) == game && !game.hidden) {
                            gameId = game.id
                            addedAt = game.addedAt
                        }
                    }, enabled = canManage && !reading,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text(game.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            game.libraryBuildLabel()?.let {
                                Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        Text(galTransferAmount(bytes), style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
            if (desktop) DesktopVerticalScrollbar(list, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
        }
    }
}
