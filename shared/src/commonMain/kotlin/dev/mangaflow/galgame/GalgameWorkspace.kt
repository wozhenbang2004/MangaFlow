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
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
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
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.platform.PlatformNotices
import dev.mangaflow.ui.platform.rememberFolderPicker
import dev.mangaflow.ui.platform.rememberOpenDocumentPicker
import kotlinx.coroutines.CancellationException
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GalgameWorkspace(
    library: GalGameLibrary,
    onNavigate: () -> Unit,
    searchRequest: Int,
    active: Boolean,
    modifier: Modifier = Modifier,
) {
    val context = LocalMangaContext.current
    val scope = rememberCoroutineScope()
    var viewName by rememberSaveable { mutableStateOf(GalView.STAGE.name) }
    val view = GalView.entries.firstOrNull { it.name == viewName } ?: GalView.STAGE
    var query by rememberSaveable { mutableStateOf("") }
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    var importing by rememberSaveable { mutableStateOf(false) }
    var working by remember { mutableStateOf(false) }
    var editor by rememberSaveable(stateSaver = galEditorSaver) { mutableStateOf<GalEditor?>(null) }
    var editableFolderTarget by rememberSaveable { mutableStateOf<String?>(null) }
    var artTargetName by rememberSaveable { mutableStateOf<String?>(null) }
    var launchIssue by remember { mutableStateOf<GalLaunchIssue?>(null) }
    LaunchedEffect(library) { library.load() }
    val items = library.items.orEmpty()
    val acceptsStageInput = active && !importing && editor == null && launchIssue == null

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
        launchIssue = null
        working = true
        scope.launch {
            try {
                val result = launchGalGame(context, game, runner)
                if (result.status == GalLaunchStatus.STARTED || result.status == GalLaunchStatus.HANDED_OFF) {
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

    val ordered = remember(items, view) {
        when (view) {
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
    val selected = filtered.firstOrNull { it.id == selectedId } ?: filtered.firstOrNull()

    GalgameStage(filtered, selected, view, query, working || !library.loaded,
        onNavigate = onNavigate, onView = { viewName = it.name }, onQuery = { query = it.take(160) },
        onImport = {
            if (library.unreadable) notify("无法读取既有游戏库，已保留原数据。") else importing = true
        },
        onSelect = { selectedId = it }, onPlay = { play(it) },
        onDetails = { editor = GalEditor(it, steamOnly = it.folderUri == null && it.steamId != null) },
        onToggleFavorite = { game -> scope.launch { save { library.toggleFavorite(game.id) } } }, modifier = modifier,
        active = acceptsStageInput, searchRequest = searchRequest, loadingLibrary = !library.loaded)

    if (importing) GalPanel("添加游戏", { if (!working) importing = false }) {
        Text("选择解压后的游戏目录，漫流会查找启动文件和可以使用的插画。")
        MotionButton(onClick = { chooseFolder() }, enabled = !working) { Text("选择游戏目录") }
        MotionTextButton(onClick = {
            importing = false
            editor = GalEditor(library.newGame(""), steamOnly = true, runner = GalRunner.STEAM)
        }, enabled = !working) { Text("添加 Steam 游戏") }
    }

    editor?.let { current -> key(current.game.id) {
        val storedGame = items.firstOrNull { it.id == current.game.id }
        val stored = storedGame != null
        GalgameEditor(current, stored, working, onChange = { editor = it },
            onDismiss = { if (!working) editor = null }, onFolder = { chooseFolder(current.game.id) },
            onPickArt = { artTargetName = it.name; imagePicker.launch(arrayOf("image/*")) },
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
            val page = if (issue.runner == GalRunner.STEAM && platformKind == PlatformKind.DESKTOP)
                "https://store.steampowered.com/about/" else issue.runner.releasePage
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
            GalRunner.WINLATOR, GalRunner.WINDOWS -> issue.game.folderUri != null && issue.game.executable != null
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

    GalPanel(if (stored) "作品详情" else "确认导入", onDismiss, footer = {
        if (!deleteConfirmation) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MotionButton(onClick = { onSave(draft) }, enabled = canSave) { Text("保存到游戏库") }
            MotionTextButton(onClick = onDismiss, enabled = !busy) { Text("取消") }
        }
    }) {
        if (deleteConfirmation) {
            Text("从漫流移除《${draft.title}》的游戏库记录？本地文件会保留。")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MotionTextButton(onClick = { deleteConfirmation = false }) { Text("返回") }
                MotionButton(onClick = onRemove) { Text("移除记录") }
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
                !draft.steamOnly || draft.game.folderUri != null || it == GalRunner.STEAM
            }
            options.forEach { runner ->
                val action = { onChange(draft.copy(runner = runner)) }
                if (draft.runner == runner) MotionButton(onClick = action) { Text(runner.displayTitle()) }
                else MotionTextButton(onClick = action) { Text(runner.displayTitle()) }
            }
        }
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
private fun GalPanel(
    title: String,
    onDismiss: () -> Unit,
    footer: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    MotionDialog(visible = true, onDismissRequest = onDismiss, maximumWidth = 620.dp,
        properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxWidth().padding(12.dp), shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface, contentColor = MaterialTheme.colorScheme.onSurface) {
            Column(Modifier.fillMaxWidth().heightIn(max = 680.dp).padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(title, style = MaterialTheme.typography.headlineSmall)
                Column(Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)) { content() }
                if (footer != null) footer()
            }
        }
    }
}
