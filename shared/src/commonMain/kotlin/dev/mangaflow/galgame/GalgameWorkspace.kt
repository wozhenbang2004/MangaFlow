package dev.mangaflow.galgame

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.foundation.text.KeyboardOptions
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.openPlatformUrl
import dev.mangaflow.platform.platformKind
import dev.mangaflow.json.JSONArray
import dev.mangaflow.json.JSONObject
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.MotionDialog
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.platform.PlatformNotices
import dev.mangaflow.ui.platform.copyText
import dev.mangaflow.ui.platform.rememberFolderPicker
import dev.mangaflow.ui.platform.rememberOpenDocumentPicker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.launch

private enum class ArtTarget { COVER, BACKDROP }

private data class GalEditor(
    val game: GalGame,
    val folder: GalFolder? = null,
    val steamOnly: Boolean = false,
    val title: String = game.title,
    val executable: String = game.executable.orEmpty(),
    val steam: String = game.steamId?.toString().orEmpty(),
    val runner: GalRunner = game.runner,
    val cover: String? = game.cover,
    val artwork: String? = game.artwork,
    val synopsis: String = game.synopsis,
    val bangumiId: Int? = game.bangumiId,
)

private val galEditorSaver = Saver<GalEditor?, String>(
    save = { draft -> draft?.let {
        val folder = draft.folder?.let { folder ->
            JSONObject().put("uri", folder.uri).put("title", folder.title).put("engine", folder.engine.name)
                .put("choices", JSONArray(folder.executables)).put("cover", folder.cover).put("art", folder.artwork)
                .put("canLaunch", folder.runnerPathAvailable)
        }
        JSONObject().put("game", encodeGalGame(draft.game)).put("folder", folder).put("steamOnly", draft.steamOnly)
            .put("title", draft.title).put("exe", draft.executable).put("steam", draft.steam)
            .put("runner", draft.runner.name).put("cover", draft.cover).put("art", draft.artwork)
            .put("summary", draft.synopsis).put("bangumi", draft.bangumiId ?: 0).toString()
    } },
    restore = { raw -> runCatching {
        val value = JSONObject(raw)
        val folder = value.optJSONObject("folder")?.let {
            val choices = it.optJSONArray("choices") ?: JSONArray()
            GalFolder(it.optString("uri"), it.optString("title"), GalEngine.valueOf(it.optString("engine")),
                List(choices.length()) { index -> choices.optString(index) }, it.optString("cover", null),
                it.optString("art", null), it.optBoolean("canLaunch"))
        }
        GalEditor(decodeGalGame(value.getJSONObject("game")), folder, value.optBoolean("steamOnly"),
            value.optString("title"), value.optString("exe"), value.optString("steam"),
            GalRunner.valueOf(value.optString("runner")), value.optString("cover", null), value.optString("art", null),
            value.optString("summary"), value.optInt("bangumi").takeIf { it > 0 })
    }.getOrNull() },
)

private data class GalLaunchIssue(val game: GalGame, val runner: GalRunner, val result: GalLaunchResult)
private data class GalBrowseRequest(val source: GalSource?, val query: String, val refresh: Int)
private data class GalBrowseBatch(val request: GalBrowseRequest, val sources: Map<GalSource, GalSourceResults> = emptyMap())

// Older Windows shells can load a newer Galgame module without rebuilding their renderer.
@Deprecated("Use the workspace overload that accepts home navigation", level = DeprecationLevel.HIDDEN)
@Composable
internal fun GalgameWorkspace(
    library: GalGameLibrary,
    onNavigate: () -> Unit,
    searchRequest: Int,
    active: Boolean,
    modifier: Modifier = Modifier,
) {
    GalgameWorkspace(library, onNavigate, searchRequest, active, modifier, homeGameId = null)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GalgameWorkspace(
    library: GalGameLibrary,
    onNavigate: () -> Unit,
    searchRequest: Int,
    active: Boolean,
    modifier: Modifier = Modifier,
    homeGameId: String? = null,
    onHomeGameConsumed: () -> Unit = {},
) {
    val context = LocalMangaContext.current
    val scope = rememberCoroutineScope()
    var viewName by rememberSaveable { mutableStateOf(GalView.DISCOVER.name) }
    val view = GalView.entries.firstOrNull { it.name == viewName } ?: GalView.DISCOVER
    var query by rememberSaveable { mutableStateOf("") }
    var discoverQuery by rememberSaveable { mutableStateOf("") }
    var sourceName by rememberSaveable { mutableStateOf<String?>(GalSource.KUNGAL.name) }
    val source = if (sourceName == null) null else
        GalSource.entries.firstOrNull { it.name == sourceName } ?: GalSource.KUNGAL
    val sourceList = if (source == null) GalSource.entries else listOf(source)
    var sourcePickerOpen by remember { mutableStateOf(false) }
    var selectedOnlineDetail by remember { mutableStateOf<GalOnlineGame?>(null) }
    var refresh by remember { mutableStateOf(0) }
    var browseBatch by remember { mutableStateOf<GalBrowseBatch?>(null) }
    var selectedDiscoverId by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    var importing by rememberSaveable { mutableStateOf(false) }
    var working by remember { mutableStateOf(false) }
    var editor by rememberSaveable(stateSaver = galEditorSaver) { mutableStateOf<GalEditor?>(null) }
    var editableFolderTarget by rememberSaveable { mutableStateOf<String?>(null) }
    var artTargetName by rememberSaveable { mutableStateOf<String?>(null) }
    var launchIssue by remember { mutableStateOf<GalLaunchIssue?>(null) }
    var runtimePanelOpen by remember { mutableStateOf(false) }
    LaunchedEffect(library) { library.load(); library.downloads.restore() }
    val items = library.items.orEmpty()
    val acceptsStageInput = active && !importing && editor == null && launchIssue == null &&
        !sourcePickerOpen && !runtimePanelOpen && selectedOnlineDetail == null
    val acceptsHomeGame = acceptsStageInput && !working && library.loaded
    val consumeHomeGame by rememberUpdatedState(onHomeGameConsumed)

    LaunchedEffect(library, homeGameId, acceptsHomeGame) {
        val id = homeGameId ?: return@LaunchedEffect
        if (!acceptsHomeGame) return@LaunchedEffect
        // Home opens a library preview; starting the runner is still an explicit stage action.
        if (library.items.orEmpty().any { it.id == id }) {
            viewName = GalView.STAGE.name
            query = ""
            selectedId = id
        }
        consumeHomeGame()
    }

    fun notify(message: String) = PlatformNotices.show(message)

    suspend fun save(change: suspend () -> Unit): Boolean = try {
        change()
        true
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        notify("保存游戏记录失败。请检查存储空间后重试。")
        false
    }

    fun play(game: GalGame, runner: GalRunner = resolveGalRunner(game)) {
        if (working) return
        if (library.activeSaveGame == game.id || game.id in library.activeSessions) {
            notify("游戏正在运行或正在处理存档。")
            return
        }
        launchIssue = null
        val onlineSource = game.onlineSource
        val onlinePage = game.onlinePage?.let { url -> onlineSource?.let { galProviderPage(it, url) } }
        if (onlinePage != null && game.folderUri == null && (game.browserPlayable || game.steamId == null)) {
            if (openPlatformUrl(context, onlinePage)) scope.launch { if (library.loaded && !library.unreadable) save { library.noteOpened(game.id) } }
            else notify("无法打开作品发行页。")
            return
        }
        working = true
        scope.launch {
            try {
                val result = launchGalGame(context, game, runner)
                if (result.status == GalLaunchStatus.STARTED || result.status == GalLaunchStatus.HANDED_OFF) {
                    library.trackSession(game.id, result.session)
                    notify(result.message)
                    save { library.noteOpened(game.id) }
                } else {
                    launchIssue = GalLaunchIssue(game, runner, result)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                launchIssue = GalLaunchIssue(game, runner, GalLaunchResult(GalLaunchStatus.FAILED, "启动失败。请检查游戏目录和运行方式。"))
            } finally {
                working = false
            }
        }
    }

    val folderPicker = rememberFolderPicker { uri ->
        val target = editableFolderTarget
        editableFolderTarget = null
        if (uri == null || working || library.unreadable) return@rememberFolderPicker
        working = true
        scope.launch {
            try {
                val folder = inspectGalFolder(context, uri)
                val previous = editor?.takeIf { it.game.id == target }
                val suggested = suggestedGalExecutable(folder.executables)
                val original = previous?.game ?: library.matchFolder(folder.uri, suggested) ?: library.newGame(folder.title)
                val detected = original.copy(folderUri = folder.uri, engine = folder.engine,
                    executable = original.executable?.takeIf { it in folder.executables } ?: suggested,
                    cover = original.cover?.takeUnless { it.startsWith("content:") || it.startsWith("file:") } ?: folder.cover,
                    artwork = original.artwork?.takeUnless { it.startsWith("content:") || it.startsWith("file:") } ?: folder.artwork)
                editor = if (previous == null) GalEditor(detected, folder) else previous.copy(
                    game = detected, folder = folder, steamOnly = false,
                    executable = previous.executable.takeIf { it in folder.executables } ?: detected.executable.orEmpty(),
                    cover = previous.cover ?: folder.cover, artwork = previous.artwork ?: folder.artwork)
                importing = false
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                importing = false
                notify(error.message?.takeIf { it.length <= 160 } ?: "无法读取这个文件夹。请重新选择游戏目录。")
            } finally {
                working = false
            }
        }
    }
    fun chooseFolder(id: String? = null) {
        editableFolderTarget = id
        folderPicker.launch(null)
    }

    val batchFolderPicker = rememberFolderPicker { uri ->
        if (uri == null || working || library.unreadable) return@rememberFolderPicker
        working = true
        scope.launch {
            try {
                val games = inspectGalBatch(context, uri).filter { library.matchFolder(it.uri) == null }.map { folder ->
                    library.newGame(folder.title).withGalFolder(folder)
                }
                if (games.isEmpty()) notify("没有找到新的游戏目录。")
                else if (save { library.saveBatch(games) }) {
                    notify("已导入 ${games.size} 部游戏。")
                    importing = false
                    viewName = GalView.LIBRARY.name
                    query = ""
                    selectedId = games.first().id
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                notify(failure.message?.take(140) ?: "无法扫描游戏目录。")
            } finally {
                working = false
            }
        }
    }

    val imagePicker = rememberOpenDocumentPicker { uri ->
        val target = ArtTarget.entries.firstOrNull { it.name == artTargetName }
        artTargetName = null
        if (uri == null || target == null) return@rememberOpenDocumentPicker
        try {
            retainGalArtwork(context, uri)
        } catch (_: Exception) {
            notify("无法保留这张图片的读取权限。请重新选择。")
            return@rememberOpenDocumentPicker
        }
        editor = editor?.let { if (target == ArtTarget.COVER) it.copy(cover = uri) else it.copy(artwork = uri) }
    }

    val localePicker = rememberOpenDocumentPicker { uri ->
        if (uri != null) editor = editor?.let { it.copy(game = it.game.copy(localeLauncherUri = uri)) }
    }

    suspend fun registerArchive(online: GalOnlineGame, prepared: GalPreparedPackage): String {
        library.load()
        val stored = library.onlineEntry(online)
        val draft = stored ?: online.asGame().copy(addedAt = library.newGame(online.title).addedAt)
        val version = if (draft.folderUri == null) draft else {
            val fresh = library.newGame(online.title)
            online.asGame().copy(id = fresh.id, addedAt = fresh.addedAt)
        }
        val installed = version.withGalFolder(prepared.folder)
        library.save(installed)
        notify("《${installed.title}》已解压并加入游戏库。")
        return installed.id
    }

    val ordered = remember(items, view) {
        when (view) {
            GalView.DISCOVER -> emptyList()
            GalView.STAGE -> items.sortedWith(compareByDescending<GalGame> { it.lastOpenedAt }.thenByDescending { it.addedAt })
            GalView.RECENT -> items.filter { it.lastOpenedAt > 0 }.sortedByDescending { it.lastOpenedAt }
            GalView.FAVORITES -> items.filter { it.favorite }.sortedBy { it.title.lowercase() }
            GalView.LIBRARY -> items.sortedBy { it.title.lowercase() }
        }
    }
    val filtered = remember(ordered, query) {
        val term = query.trim()
        if (term.isEmpty()) ordered else ordered.filter { it.title.contains(term, ignoreCase = true) ||
            it.engine.title.contains(term, ignoreCase = true) }
    }
    val discover = view == GalView.DISCOVER
    val request = GalBrowseRequest(source, discoverQuery.trim(), refresh)
    val feeds = browseBatch?.takeIf { it.request == request }?.sources.orEmpty()
    LaunchedEffect(discover, active, request) {
        if (!discover || !active) return@LaunchedEffect
        if (browseBatch?.request == request && browseBatch?.sources?.keys?.containsAll(sourceList) == true) return@LaunchedEffect
        if (request.query.isNotBlank()) delay(280)
        browseBatch = GalBrowseBatch(request)
        browseGalSources(context, sourceList, request.query) { provider, result ->
            val current = browseBatch?.takeIf { it.request == request } ?: return@browseGalSources
            browseBatch = current.copy(sources = current.sources + (provider to result))
        }
    }

    val discoveredGames = remember(sourceList, feeds, request.query) {
        val rows = sourceList.map { provider ->
            val initial = galSourceHighlights.filter { it.source == provider &&
                (request.query.isEmpty() || it.title.contains(request.query, ignoreCase = true)) }
            val live = feeds[provider]?.games.orEmpty().associateBy(GalOnlineGame::stageId)
            val highlights = initial.map { seed ->
                live[seed.stageId]?.let { fresh ->
                    seed.copy(cover = seed.cover ?: fresh.cover, artwork = seed.artwork ?: fresh.artwork,
                        synopsis = fresh.synopsis.ifBlank { seed.synopsis }, platformNote = fresh.platformNote ?: seed.platformNote)
                } ?: seed
            }
            (highlights + live.values).distinctBy(GalOnlineGame::stageId)
        }
        buildList {
            repeat(rows.maxOfOrNull { it.size } ?: 0) { index ->
                rows.forEach { list -> list.getOrNull(index)?.let { add(it) } }
            }
        }
    }
    val discovered = discoveredGames.firstOrNull { it.stageId == selectedDiscoverId } ?: discoveredGames.firstOrNull()
    val onlineById = remember(discoveredGames) { discoveredGames.associateBy(GalOnlineGame::stageId) }
    val stageItems = if (discover) onlineById.values.map { online ->
        online.asGame().copy(favorite = library.onlineEntry(online)?.favorite == true)
    } else filtered
    val activeSelection = if (discover) discovered?.stageId else selectedId
    val selected = stageItems.firstOrNull { it.id == activeSelection } ?: stageItems.firstOrNull()
    val allDiscoverSourcesFailed = feeds.size == sourceList.size && feeds.values.all { it.error != null }

    fun retryDiscover() {
        refresh++
    }

    fun storedDetail(game: GalGame): GalOnlineGame? {
        val provider = game.onlineSource ?: return null
        val page = game.onlinePage ?: return null
        return galDirectCatalog.firstOrNull { it.pageUrl == page } ?:
            GalOnlineGame(game.id.removePrefix("${provider.name}:"), provider, game.title, page,
                game.cover, game.artwork, game.synopsis, game.browserPlayable)
    }

    fun openSourcePage(online: GalOnlineGame) {
        val destination = galProviderPage(online.source, online.pageUrl)
        if (destination == null || !openPlatformUrl(context, destination)) notify("无法打开这个来源的发行页。")
    }

    GalgameStage(stageItems, selected, view, if (discover) discoverQuery else query, working || (!discover && !library.loaded),
        onNavigate = onNavigate, onView = { viewName = it.name },
        onQuery = { if (discover) discoverQuery = it.take(160) else query = it.take(160) },
        onImport = {
            if (library.unreadable) notify("无法读取既有游戏库，已保留原数据。") else importing = true
        },
        onSelect = { if (discover) selectedDiscoverId = it else selectedId = it },
        onPlay = { game ->
            val online = onlineById[game.id].takeIf { discover }
            if (online != null) selectedOnlineDetail = online
            else if (game.folderUri == null && game.onlineSource in setOf(GalSource.AUTHOR, GalSource.KUNGAL, GalSource.GALZY)) {
                selectedOnlineDetail = storedDetail(game)
            } else play(game)
        },
        onDetails = { game ->
            val online = onlineById[game.id].takeIf { discover }
            if (online != null) selectedOnlineDetail = online
            else if (game.folderUri == null && game.onlinePage != null && game.onlineSource != null) selectedOnlineDetail = storedDetail(game)
            else editor = GalEditor(game, steamOnly = game.folderUri == null && game.steamId != null)
        },
        onToggleFavorite = { game -> scope.launch { library.load(); save {
            val online = onlineById[game.id].takeIf { discover }
            val existing = if (online == null) null else library.onlineEntry(online)
            if (online != null && existing == null) library.addOnline(online, favorite = true)
            else library.toggleFavorite(existing?.id ?: game.id)
        } } }, modifier = modifier,
        active = acceptsStageInput, searchRequest = searchRequest, loadingLibrary = !discover && !library.loaded,
        primaryLabel = { game ->
            if (discover) "查看详情" else when {
                game.folderUri == null && game.onlineSource in setOf(GalSource.AUTHOR, GalSource.KUNGAL, GalSource.GALZY) -> "查看下载"
                game.browserPlayable -> "网页版游玩"
                game.steamId == null && game.folderUri == null && game.onlinePage != null -> "打开来源"
                else -> "开始游戏"
            }
        },
        sourceTools = if (discover) ({
            MotionTextButton(onClick = { sourcePickerOpen = true }) {
                Text(source?.title ?: "全部来源", color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }) else null,
        emptyMessage = if (!discover) {
            "暂时无法读取本机游戏库，已有数据未改动。".takeIf { library.unreadable }
        } else when {
            source == GalSource.GALZY && request.query.isEmpty() -> "搜索作品标题，查看 GalZY 资源"
            feeds.size < sourceList.size -> "正在加载线上作品…"
            allDiscoverSourcesFailed -> "暂时连不上所选来源"
            else -> "没有找到匹配的线上作品"
        },
        onRetryEmpty = if (discover && allDiscoverSourcesFailed) ({ retryDiscover() }) else null)

    if (sourcePickerOpen) GalPanel("线上来源", { sourcePickerOpen = false }) {
        MotionTextButton(onClick = { sourceName = null; selectedDiscoverId = null; sourcePickerOpen = false }) { Text("全部来源") }
        GalSource.entries.forEach { option ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MotionTextButton(onClick = { sourceName = option.name; selectedDiscoverId = null; sourcePickerOpen = false }) {
                    Text(option.title + (feeds[option]?.error?.let { " · $it" } ?: ""))
                }
                MotionTextButton(onClick = { if (!openPlatformUrl(context, option.home)) notify("无法打开来源网站。") }) { Text("访问来源") }
            }
        }
        MotionTextButton(onClick = { retryDiscover(); sourcePickerOpen = false }) { Text("刷新来源") }
    }

    selectedOnlineDetail?.let { online ->
        val stored = library.onlineEntry(online)
        GalOnlinePanel(online, stored, library.loaded && !library.unreadable, library.downloads,
            onDismiss = { selectedOnlineDetail = null }, onOpen = { openSourcePage(online) },
            findInstalled = { id -> library.items.orEmpty().firstOrNull { it.id == id && it.folderUri != null } },
            onDownload = { item -> library.downloads.startGame(item) { registerArchive(online, it) } },
            onPrepare = { downloadKey, password ->
                library.downloads.prepare(downloadKey, password) { registerArchive(online, it) }
            },
            onPlayInstalled = { game ->
                selectedOnlineDetail = null
                if (game.executable == null && resolveGalRunner(game) in
                    setOf(GalRunner.WINDOWS, GalRunner.WINDOWS_JAPANESE, GalRunner.WINLATOR)) {
                    editor = GalEditor(game)
                } else play(game)
            },
            onBind = {
                selectedOnlineDetail = null
                editor = GalEditor(stored ?: online.asGame(), steamOnly = false)
                chooseFolder((stored ?: online.asGame()).id)
            },
            onSave = { scope.launch {
                if (save { library.addOnline(online) }) notify("已加入游戏库。")
            } })
    }

    if (importing) GalPanel("添加游戏", { importing = false }, dismissEnabled = !working) {
        MotionTextButton(onClick = { importing = false; viewName = GalView.DISCOVER.name }, enabled = !working) { Text("从线上来源找游戏") }
        Text("选择解压后的游戏目录，漫流会查找启动文件和可以使用的插画。")
        MotionButton(onClick = { chooseFolder() }, enabled = !working) { Text("选择游戏目录") }
        if (platformKind == PlatformKind.DESKTOP) MotionTextButton(onClick = { batchFolderPicker.launch(null) }, enabled = !working) {
            Text("批量扫描游戏文件夹")
        }
        if (platformKind == PlatformKind.ANDROID) MotionTextButton(onClick = {
            importing = false
            runtimePanelOpen = true
        }) { Text("管理运行引擎") }
    }

    if (runtimePanelOpen) GalPanel("运行引擎", { runtimePanelOpen = false }) {
        GalRuntimeManagement(context, null, null, library.downloads, ::notify)
    }

    editor?.let { current -> key(current.game.id) {
        val storedGame = items.firstOrNull { it.id == current.game.id }
        val stored = storedGame != null
        GalgameEditor(current, stored, working, onChange = { editor = it },
            onDismiss = { if (!working) editor = null }, onFolder = { chooseFolder(current.game.id) },
            onPickArt = { artTargetName = it.name; imagePicker.launch(arrayOf("image/*")) },
            onPickLocale = { localePicker.launch(null) },
            saves = storedGame?.let { game -> { GalSaveControls(game, library, enabled = !working) } },
            onPlay = storedGame?.let { game -> { editor = null; play(game) } },
            onSave = { draft ->
                val matching = draft.game.folderUri?.let { library.matchFolder(it, draft.executable) }
                    ?.takeIf { !stored && it.id != draft.game.id }
                val previous = matching ?: draft.game
                val game = draft.game.copy(id = previous.id, title = draft.title.trim(),
                    executable = galRelativePath(draft.executable), steamId = draft.steam.trim().toIntOrNull(),
                    runner = draft.runner, cover = draft.cover, artwork = draft.artwork,
                    synopsis = draft.synopsis, bangumiId = draft.bangumiId,
                    favorite = previous.favorite, addedAt = previous.addedAt, lastOpenedAt = previous.lastOpenedAt)
                if (!working) {
                    working = true
                    scope.launch {
                        try {
                            if (save { library.save(game) }) {
                                viewName = GalView.STAGE.name
                                query = ""
                                selectedId = game.id
                                editor = null
                            }
                        } finally {
                            working = false
                        }
                    }
                }
            },
            onRemove = {
                if (!working) {
                    working = true
                    scope.launch {
                        try {
                            if (save { library.remove(current.game.id) }) {
                                if (selectedId == current.game.id) selectedId = null
                                editor = null
                            }
                        } finally {
                            working = false
                        }
                    }
                }
            })
    } }

    launchIssue?.let { issue -> GalPanel("无法启动", { launchIssue = null }) {
        Text(issue.game.title, style = MaterialTheme.typography.titleMedium)
        Text(issue.result.message)
        if (issue.result.status in setOf(GalLaunchStatus.RUNNER_MISSING, GalLaunchStatus.SETUP_REQUIRED)) {
            if (platformKind == PlatformKind.ANDROID) {
                GalRuntimeManagement(context, issue.game, issue.runner, library.downloads, ::notify)
            }
            val page = issue.runner.releasePage.takeUnless { issue.runner == GalRunner.STEAM }
            if (page != null) MotionTextButton(onClick = {
                if (!openPlatformUrl(context, page)) notify("无法打开运行器发布页。")
            }) { Text("打开 ${issue.runner.displayTitle()} 下载页") }
            if (issue.result.status == GalLaunchStatus.SETUP_REQUIRED) MotionTextButton(onClick = {
                if (!openGalRunnerSetup(context, issue.game, issue.runner)) notify("无法打开运行器设置。")
            }) { Text("打开运行器配置") }
        }
        val alternatives = galPlatformRunners().filter { runner -> runner != issue.runner && when (runner) {
            GalRunner.STEAM -> issue.game.steamId != null
            GalRunner.ENGINEHOST -> issue.game.folderUri != null
            GalRunner.KIRIKIRI_WEB -> issue.game.folderUri != null && issue.game.engine == GalEngine.KIRIKIRI
            GalRunner.WINLATOR, GalRunner.WINDOWS, GalRunner.WINDOWS_JAPANESE ->
                issue.game.folderUri != null && issue.game.executable != null
            GalRunner.AUTO -> false
        } }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MotionButton(onClick = { launchIssue = null; editor = GalEditor(issue.game, steamOnly = issue.game.folderUri == null && issue.game.steamId != null) }) { Text("编辑启动方式") }
            alternatives.forEach { runner ->
                MotionTextButton(onClick = { play(issue.game, runner) }) { Text("用 ${runner.displayTitle()} 启动") }
            }
        }
    } }
}

private fun GalGame.withGalFolder(folder: GalFolder): GalGame {
    val entries = folder.executables.filter { suggestedGalExecutable(listOf(it)) != null }
    val titleKey = title.lowercase().filter(Char::isLetterOrDigit)
    val executable = entries.singleOrNull() ?: entries.singleOrNull {
        it.substringAfterLast('/').substringBeforeLast('.').lowercase().filter(Char::isLetterOrDigit) == titleKey
    } ?: entries.singleOrNull {
        it.substringAfterLast('/').lowercase() in setOf("game.exe", "start.exe", "main.exe", "bgi.exe", "siglusengine.exe")
    }
    return copy(folderUri = folder.uri, executable = executable, engine = folder.engine,
        cover = cover ?: folder.cover, artwork = artwork ?: folder.artwork)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GalgameEditor(
    draft: GalEditor,
    stored: Boolean,
    busy: Boolean,
    onChange: (GalEditor) -> Unit,
    onDismiss: () -> Unit,
    onFolder: () -> Unit,
    onPickArt: (ArtTarget) -> Unit,
    onPickLocale: () -> Unit,
    saves: (@Composable () -> Unit)?,
    onPlay: (() -> Unit)?,
    onSave: (GalEditor) -> Unit,
    onRemove: () -> Unit,
) {
    val context = LocalMangaContext.current
    val scope = rememberCoroutineScope()
    var metadataQuery by remember(draft.game.id) { mutableStateOf(draft.title) }
    var metadataState by remember(draft.game.id) { mutableStateOf<List<GalMetadata>?>(null) }
    var metadataError by remember(draft.game.id) { mutableStateOf<String?>(null) }
    var searching by remember(draft.game.id) { mutableStateOf(false) }
    var deleteConfirmation by remember(draft.game.id) { mutableStateOf(false) }
    var coverUrl by remember(draft.game.id) { mutableStateOf("") }
    var artworkUrl by remember(draft.game.id) { mutableStateOf("") }
    var urlError by remember(draft.game.id) { mutableStateOf(false) }
    val preview = draft.game.copy(runner = draft.runner, steamId = draft.steam.trim().toIntOrNull())
    val selectedRunner = resolveGalRunner(preview)
    val steamValid = draft.steam.isBlank() || draft.steam.trim().toIntOrNull()?.let { it > 0 } == true
    val executableValid = draft.executable.isBlank() || galRelativePath(draft.executable)?.endsWith(".exe", ignoreCase = true) == true
    val canSave = !busy && draft.title.isNotBlank() && steamValid && executableValid &&
        (draft.game.folderUri != null || (draft.steam.trim().toIntOrNull() ?: 0) > 0)

    GalPanel(if (stored) "作品详情" else "确认导入", onDismiss, dismissEnabled = !busy, footer = {
        if (!deleteConfirmation) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MotionButton(onClick = { onSave(draft) }, enabled = canSave) { Text("保存到游戏库") }
            MotionTextButton(onClick = onDismiss, enabled = !busy) { Text("取消") }
        }
    }) {
        if (deleteConfirmation) {
            Text("从漫流移除《${draft.title}》的游戏库记录？本地文件会保留。")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MotionTextButton(onClick = { deleteConfirmation = false }) { Text("返回") }
                MotionButton(onClick = onRemove, enabled = !busy) { Text("移除记录") }
            }
            return@GalPanel
        }
        if (onPlay != null) MotionButton(onClick = onPlay, enabled = !busy) { Text("启动已保存的游戏") }
        OutlinedTextField(draft.title, { onChange(draft.copy(title = it.take(200))) },
            label = { Text("作品名") }, singleLine = true, modifier = Modifier.fillMaxWidth())

        if (draft.steamOnly && draft.game.folderUri == null) {
            MotionTextButton(onClick = onFolder, enabled = !busy) { Text("绑定本地游戏目录") }
        } else {
            Text("游戏位置", style = MaterialTheme.typography.titleSmall)
            Text(draft.folder?.title ?: draft.game.folderUri?.substringAfterLast('/')?.take(140).orEmpty(),
                style = MaterialTheme.typography.bodySmall)
            MotionTextButton(onClick = onFolder, enabled = !busy) { Text("重新选择目录") }
            if (draft.folder?.runnerPathAvailable == false) {
                Text("这个文件夹可读取库信息。要交给运行器，请选手机内部存储或 SD 卡上的实际游戏文件夹。",
                    color = MaterialTheme.colorScheme.error)
            }
            if (draft.folder != null) Text("检测到 ${draft.folder.engine.title}")
            OutlinedTextField(draft.executable, { onChange(draft.copy(executable = it.take(1024))) },
                label = { Text("启动文件 · 相对于游戏目录") }, singleLine = true, isError = !executableValid,
                supportingText = { if (!executableValid) Text("请输入游戏目录下的 .exe 路径") },
                modifier = Modifier.fillMaxWidth())
            val choices = draft.folder?.executables.orEmpty()
            if (choices.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                choices.forEach { file -> MotionTextButton(onClick = { onChange(draft.copy(executable = file)) }) { Text(file) } }
            }
        }

        Text("运行方式", style = MaterialTheme.typography.titleSmall)
        Text(if (draft.runner == GalRunner.AUTO) "已推荐 ${selectedRunner.displayTitle()}" else selectedRunner.displayTitle())
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            val options = listOf(GalRunner.AUTO) + galPlatformRunners().filter {
                val legacySteam = draft.game.steamId != null || draft.game.runner == GalRunner.STEAM
                (it != GalRunner.STEAM || legacySteam) && (!draft.steamOnly || draft.game.folderUri != null || it == GalRunner.STEAM)
            }
            options.forEach { runner ->
                val action = { onChange(draft.copy(runner = runner)) }
                if (draft.runner == runner) MotionButton(onClick = action) { Text(runner.displayTitle()) }
                else MotionTextButton(onClick = action) { Text(runner.displayTitle()) }
            }
        }
        if (draft.runner == GalRunner.WINDOWS_JAPANESE) {
            val launcherName = draft.game.localeLauncherUri?.substringAfterLast('/') ?: "还未选择"
            Text("日语启动工具 · $launcherName", style = MaterialTheme.typography.bodySmall)
            MotionTextButton(onClick = onPickLocale, enabled = !busy) { Text("选择 LEProc.exe 或 LRProc.exe") }
        }
        saves?.invoke()
        if (draft.steamOnly || selectedRunner == GalRunner.STEAM || draft.steam.isNotBlank()) OutlinedTextField(
            draft.steam, { onChange(draft.copy(steam = it.filter(Char::isDigit).take(10))) },
            label = { Text("Steam App ID") }, singleLine = true, isError = !steamValid,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
        if (platformKind == PlatformKind.ANDROID && selectedRunner in listOf(GalRunner.ENGINEHOST, GalRunner.WINLATOR)) {
            MotionTextButton(onClick = {
                if (!openGalRunnerSetup(context, preview, selectedRunner)) PlatformNotices.show("请先安装可用的运行器并授权。")
            }) { Text("配置 ${selectedRunner.displayTitle()}") }
        }

        HorizontalDivider()
        Text("封面与横版原画", style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MotionTextButton(onClick = { onPickArt(ArtTarget.COVER) }) { Text(if (draft.cover == null) "选择封面" else "更换封面") }
            MotionTextButton(onClick = { onPickArt(ArtTarget.BACKDROP) }) { Text(if (draft.artwork == null) "选择横版原画" else "更换横版原画") }
            if (draft.cover != null) MotionTextButton(onClick = { onChange(draft.copy(cover = null)) }) { Text("移除封面") }
            if (draft.artwork != null) MotionTextButton(onClick = { onChange(draft.copy(artwork = null)) }) { Text("移除原画") }
        }
        OutlinedTextField(coverUrl, { coverUrl = it.take(2048); urlError = false }, label = { Text("封面图片网址") },
            singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(artworkUrl, { artworkUrl = it.take(2048); urlError = false }, label = { Text("横版图片网址") },
            singleLine = true, modifier = Modifier.fillMaxWidth())
        if (urlError) Text("请输入完整的 HTTPS 图片网址。", color = MaterialTheme.colorScheme.error)
        if (coverUrl.isNotBlank() || artworkUrl.isNotBlank()) MotionTextButton(onClick = {
            val cover = galGameArt(coverUrl)
            val artwork = galGameArt(artworkUrl)
            urlError = (coverUrl.isNotBlank() && cover == null) || (artworkUrl.isNotBlank() && artwork == null)
            if (!urlError) {
                onChange(draft.copy(cover = cover ?: draft.cover, artwork = artwork ?: draft.artwork))
                coverUrl = ""
                artworkUrl = ""
            }
        }) { Text("使用图片网址") }

        HorizontalDivider()
        Text("作品资料", style = MaterialTheme.typography.titleSmall)
        draft.bangumiId?.let { id ->
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MotionTextButton(onClick = { openPlatformUrl(context, "https://bgm.tv/subject/$id") }) { Text("查看 Bangumi 条目") }
                MotionTextButton(onClick = { onChange(draft.copy(bangumiId = null, synopsis = "")) }) { Text("解除关联") }
            }
        }
        if (draft.synopsis.isNotBlank()) Text(draft.synopsis.take(1200), style = MaterialTheme.typography.bodyMedium)
        OutlinedTextField(metadataQuery, { metadataQuery = it.take(160) }, label = { Text("搜索 Bangumi 游戏") },
            singleLine = true, enabled = !searching, modifier = Modifier.fillMaxWidth())
        MotionTextButton(onClick = {
            searching = true
            metadataError = null
            metadataState = null
            val query = metadataQuery.trim()
            scope.launch {
                try {
                    metadataState = searchGalMetadata(context, query)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    metadataError = error.message?.take(160) ?: "暂时无法检索 Bangumi。"
                } finally {
                    searching = false
                }
            }
        }, enabled = metadataQuery.isNotBlank() && !searching) { Text(if (searching) "正在查找…" else "搜索作品资料") }
        metadataError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        metadataState?.let { matches ->
            if (matches.isEmpty()) Text("没有找到对应的游戏条目。")
            matches.forEach { match ->
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    HorizontalDivider()
                    Text(match.title, style = MaterialTheme.typography.titleSmall)
                    val subtitle = listOfNotNull(match.originalTitle.takeIf { it != match.title && it.isNotBlank() }, match.releaseDate).joinToString(" · ")
                    if (subtitle.isNotEmpty()) Text(subtitle, style = MaterialTheme.typography.bodySmall)
                    MotionTextButton(onClick = {
                        onChange(draft.copy(title = draft.title.ifBlank { match.title }.take(200), synopsis = match.synopsis.take(6000),
                            cover = draft.cover ?: match.coverUrl, bangumiId = match.id))
                        metadataState = null
                    }) { Text("关联这部作品") }
                }
            }
        }

        if (stored) MotionTextButton(onClick = { deleteConfirmation = true }, enabled = !busy) { Text("移除游戏记录") }
    }
}

@Composable
private fun GalOnlinePanel(
    game: GalOnlineGame,
    stored: GalGame?,
    canSave: Boolean,
    downloads: GalDownloadCenter,
    onDismiss: () -> Unit,
    onOpen: () -> Unit,
    findInstalled: (String) -> GalGame?,
    onDownload: (GalDirectDownload) -> Unit,
    onPrepare: (String, String?) -> Unit,
    onPlayInstalled: (GalGame) -> Unit,
    onBind: () -> Unit,
    onSave: () -> Unit,
) {
    val context = LocalMangaContext.current
    var releases by remember(game.stageId) { mutableStateOf<List<GalOnlineRelease>?>(null) }
    var releaseFailed by remember(game.stageId) { mutableStateOf(false) }
    var releaseAttempt by remember(game.stageId) { mutableStateOf(0) }
    val detailScope = rememberCoroutineScope()
    var resolvingResource by remember(game.stageId) { mutableStateOf<String?>(null) }
    var resolvedResources by remember(game.stageId) { mutableStateOf<Map<String, GalKungalResolved>>(emptyMap()) }
    val hasReleaseList = game.source in setOf(GalSource.CNGAL, GalSource.KUNGAL, GalSource.GALZY)
    LaunchedEffect(game.stageId, releaseAttempt) {
        if (!hasReleaseList) return@LaunchedEffect
        releases = null
        releaseFailed = false
        try {
            releases = withTimeoutOrNull(12_000L) {
                when (game.source) {
                    GalSource.KUNGAL -> loadGalKungalReleases(context, game)
                    GalSource.GALZY -> loadGalGalzyReleases(context, game)
                    else -> loadGalChineseReleases(context, game)
                }
            }
            releaseFailed = releases == null
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            releaseFailed = true
        }
    }
    fun openDownloaded(key: String, file: GalDownloadedFile) {
        detailScope.launch {
            if (!galDownloadedFileAvailable(context, file)) {
                downloads.forget(key)
                PlatformNotices.show("下载文件已移动或删除，可以重新下载。")
            } else if (!openGalDownloadedFile(context, file)) PlatformNotices.show("系统无法打开这个下载文件。")
        }
    }

    GalPanel(game.title, onDismiss) {
        Text(listOfNotNull(game.source.title, game.platformNote).joinToString(" · "), style = MaterialTheme.typography.bodySmall)
        if (game.synopsis.isNotBlank()) Text(game.synopsis.take(1500))
        stored?.takeIf { it.folderUri != null }?.let { installed ->
            MotionButton(onClick = { onPlayInstalled(installed) }) { Text("启动已安装版本") }
        }
        val direct = game.directFiles.filter { it.isUsable() }
        direct.forEach { item ->
            val state = downloads.states[item.key]
            GalFileActions(item.label, state, state?.installedGameId?.let(findInstalled),
                onStart = { onDownload(item) }, onCancel = { downloads.cancel(item.key) },
                onOpen = { file -> openDownloaded(item.key, file) }, onBind = onBind, canBind = canSave,
                onPrepare = { password -> onPrepare(item.key, password ?: item.archivePassword) }, onPlay = onPlayInstalled)
        }
        if (game.directFiles.isNotEmpty() && direct.isEmpty()) Text("本机平台没有作者直发包。")
        if (game.browserPlayable) MotionButton(onClick = onOpen) { Text("网页版游玩") }
        if (hasReleaseList) {
            when {
                releaseFailed -> {
                    Text("发行版本暂时无法读取。")
                    MotionTextButton(onClick = { releaseAttempt++ }) { Text("重试") }
                }
                releases == null -> Text("正在查找发行版本…")
                releases.orEmpty().isEmpty() -> Text("发行信息请查看作品来源页。")
                else -> releases.orEmpty().forEach { release ->
                    val resource = release.kungalResourceId
                    val galzyFile = release.galzyFile
                    val key = resource?.let { kungalKey(it, release.kungalKind) } ?: galzyFile?.let(::galzyKey)
                    if (key == null) MotionButton(onClick = {
                        if (!openPlatformUrl(context, release.url)) PlatformNotices.show("无法打开发行入口。")
                    }) { Text(release.label) }
                    else {
                        val result = resolvedResources[key]
                        val state = downloads.states[key]
                        if (result == null || result.download != null || state != null) {
                            GalFileActions(release.label, state, state?.installedGameId?.let(findInstalled),
                                onStart = {
                                    if (resolvingResource == null && state?.phase != GalDownloadPhase.TRANSFERRING) {
                                        resolvingResource = key
                                        detailScope.launch {
                                            try {
                                                val resolved = withTimeoutOrNull(16_000L) {
                                                    if (resource != null) resolveGalKungalDownload(context, resource, release.kungalKind)
                                                    else GalKungalResolved(
                                                        download = galzyFile?.let { resolveGalGalzyDownload(context, it) }, pageUrl = release.url,
                                                    )
                                                }
                                                if (resolved == null) PlatformNotices.show("资源站暂时没有返回下载地址。")
                                                else {
                                                    resolvedResources = resolvedResources + (key to resolved)
                                                    resolved.download?.takeIf { it.isUsable() }
                                                        ?.copy(archivePassword = resolved.archivePassword)?.let(onDownload)
                                                }
                                            } catch (cancelled: CancellationException) {
                                                throw cancelled
                                            } catch (_: Exception) {
                                                PlatformNotices.show("暂时拿不到下载地址，请重试或打开原站。")
                                            } finally {
                                                resolvingResource = null
                                            }
                                        }
                                    }
                                }, onCancel = { downloads.cancel(key) },
                                onOpen = { file -> openDownloaded(key, file) }, onBind = onBind,
                                onPrepare = { password -> onPrepare(key, password ?: result?.archivePassword) }, onPlay = onPlayInstalled,
                                canBind = canSave, resolving = resolvingResource == key,
                                  canStart = resolvingResource == null)
                        }
                        if (result != null) GalResourceLinks(result, release.url)
                    }
                }
            }
        }
        if (!game.browserPlayable) MotionTextButton(onClick = onOpen) { Text("打开${game.source.title}作品页") }
        MotionTextButton(onClick = onSave, enabled = canSave && stored == null) { Text(if (stored == null) "加入游戏库" else "已在游戏库") }
    }
}

@Composable
private fun GalResourceLinks(result: GalKungalResolved, sourcePage: String) {
    val context = LocalMangaContext.current
    for ((label, code) in listOf("提取码" to result.extractionCode, "解压密码" to result.archivePassword)) {
        if (!code.isNullOrBlank()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("$label  $code", modifier = Modifier.padding(top = 10.dp), style = MaterialTheme.typography.bodySmall)
                MotionTextButton(onClick = {
                    PlatformNotices.show(if (copyText(context, label, code)) "已复制$label。" else "复制${label}失败。")
                }) { Text("复制$label") }
            }
        }
    }
    if (result.download == null) {
        for (mirror in result.links) MotionButton(onClick = {
            if (!openPlatformUrl(context, mirror.url)) PlatformNotices.show("无法打开下载链接。")
        }) { Text(mirror.label) }
        MotionTextButton(onClick = {
            if (!openPlatformUrl(context, result.pageUrl ?: sourcePage)) PlatformNotices.show("无法打开资源页。")
        }) { Text("打开原站资源页") }
    }
}

@Composable
private fun GalFileActions(
    label: String,
    state: GalDownloadState?,
    installed: GalGame?,
    onStart: () -> Unit,
    onCancel: () -> Unit,
    onOpen: (GalDownloadedFile) -> Unit,
    onBind: () -> Unit,
    onPrepare: (String?) -> Unit,
    onPlay: (GalGame) -> Unit,
    canBind: Boolean,
    resolving: Boolean = false,
    canStart: Boolean = true,
) {
    var password by remember(state?.file?.location) { mutableStateOf("") }
    var enterPassword by remember(state?.file?.location) { mutableStateOf(false) }
    fun amount(bytes: Long): String = when {
        bytes >= 1024L * 1024 -> "${bytes / (1024L * 1024)} MB"
        else -> "${bytes / 1024L} KB"
    }
    when (state?.phase) {
        GalDownloadPhase.WAITING, GalDownloadPhase.TRANSFERRING -> {
            val current = requireNotNull(state)
            val total = current.total?.takeIf { it > 0 }
            if (total != null) LinearProgressIndicator(progress = { (current.received.toDouble() / total).toFloat().coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth())
            else LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            Text(if (current.phase == GalDownloadPhase.WAITING) "$label · 排队中" else "$label · ${amount(current.received)}" +
                (total?.let { " / ${amount(it)}" } ?: ""), style = MaterialTheme.typography.bodySmall)
            MotionTextButton(onClick = onCancel) { Text("取消下载") }
        }
        GalDownloadPhase.PREPARING -> {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            Text("正在解压并入库 · ${amount(requireNotNull(state).received)}", style = MaterialTheme.typography.bodySmall)
            MotionTextButton(onClick = onCancel) { Text("取消解压") }
        }
        GalDownloadPhase.READY -> state?.file?.let { file ->
            Text(if (installed == null) "已下载 · ${file.fileName}" else "已入库 · ${installed.title}",
                style = MaterialTheme.typography.bodyMedium)
            if (installed != null) MotionButton(onClick = { onPlay(installed) }) { Text("开始游戏") }
            if (file.isArchive && installed == null) {
                state.message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if (enterPassword) OutlinedTextField(password, { password = it.take(200) },
                    label = { Text("解压密码") }, singleLine = true, visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth())
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MotionButton(onClick = {
                        onPrepare(password.takeIf(String::isNotEmpty))
                        password = ""
                        enterPassword = false
                    }, enabled = canBind) { Text("解压并入库") }
                    if (!enterPassword) MotionTextButton(onClick = { enterPassword = true }, enabled = canBind) { Text("输入解压密码") }
                }
            }
            MotionTextButton(onClick = { onOpen(file) }) {
                Text(when {
                    platformKind == PlatformKind.DESKTOP -> "打开下载目录"
                    file.fileName.endsWith(".apk", ignoreCase = true) -> "安装 APK"
                    else -> "打开下载文件"
                })
            }
            if (installed == null && !file.fileName.endsWith(".apk", ignoreCase = true)) {
                MotionTextButton(onClick = onBind, enabled = canBind) { Text("关联已解压的游戏目录") }
            }
        }
        GalDownloadPhase.FAILED, null -> {
            if (state?.message != null) Text(state.message, color = MaterialTheme.colorScheme.error)
            MotionButton(onClick = onStart, enabled = canStart && !resolving) {
                Text(if (resolving) "正在获取下载地址…" else if (state?.phase == GalDownloadPhase.FAILED) "重新下载 · $label" else "下载 · $label")
            }
        }
    }
}

@Composable
private fun GalPanel(
    title: String,
    onDismiss: () -> Unit,
    dismissEnabled: Boolean = true,
    footer: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    MotionDialog(visible = true, onDismissRequest = { if (dismissEnabled) onDismiss() }, maximumWidth = 620.dp,
        properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxWidth().padding(12.dp), shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface, contentColor = MaterialTheme.colorScheme.onSurface) {
            Column(Modifier.fillMaxWidth().heightIn(max = 680.dp).padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(title, style = MaterialTheme.typography.headlineSmall, maxLines = 2,
                        overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    MotionIconButton(onClick = onDismiss, enabled = dismissEnabled, tooltip = "关闭") {
                        Icon(Icons.Outlined.Close, contentDescription = "关闭")
                    }
                }
                Column(Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)) { content() }
                if (footer != null) footer()
            }
        }
    }
}
