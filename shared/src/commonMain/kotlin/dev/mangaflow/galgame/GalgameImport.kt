package dev.mangaflow.galgame

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.SportsEsports
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.ui.MangaFormField
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.MotionTextButton
import io.ktor.http.decodeURLPart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext

// Comparison keys only. Never turn a display name, a decoded URI or a lower-cased path into a launch target.
internal fun String.galFolderKey(): String {
    val path = trimEnd('/')
    if (platformKind != PlatformKind.DESKTOP || !path.startsWith("file:", true)) return path
    val encoded = path.substringAfter(':')
    val text = if ('%' in encoded) runCatching { encoded.decodeURLPart() }.getOrDefault(encoded) else encoded
    val local = text.replace('\\', '/').trimStart('/')
    return (if (local.getOrNull(1) == ':') local else "//$local").lowercase()
}

internal fun galEntryKey(path: String?): String? = galRelativePath(path)?.let {
    if (platformKind == PlatformKind.DESKTOP) it.lowercase() else it
}

internal fun GalGame.sameFolderEntry(other: GalGame): Boolean =
    folderUri?.galFolderKey() == other.folderUri?.galFolderKey() && galEntryKey(executable) == galEntryKey(other.executable) &&
        (platformKind != PlatformKind.ANDROID || (runner == GalRunner.WINLATOR) == (other.runner == GalRunner.WINLATOR))

internal fun GalGame.sameLaunchSettings(other: GalGame): Boolean = id == other.id &&
    folderUri == other.folderUri && executable == other.executable && runner == other.runner &&
    localeLauncherUri == other.localeLauncherUri && preferEmbeddedWindow == other.preferEmbeddedWindow &&
    androidPackageName == other.androidPackageName && androidVersionCode == other.androidVersionCode &&
    androidSigningKey == other.androidSigningKey && pspDocumentUri == other.pspDocumentUri && steamId == other.steamId

internal fun GalGame.folderConflict(entries: Collection<GalGame>): GalGame? {
    val folder = folderUri?.galFolderKey() ?: return null
    val entry = galEntryKey(executable)
    return entries.firstOrNull { other ->
        if (other.id == id || other.folderUri?.galFolderKey() != folder) false
        else {
            val otherEntry = galEntryKey(other.executable)
            // An unresolved folder must be disambiguated on its own record first.
            entry == null || otherEntry == null || entry == otherEntry ||
                platformKind == PlatformKind.ANDROID && (runner != GalRunner.WINLATOR || other.runner != GalRunner.WINLATOR)
        }
    }
}

internal fun galFolderLabel(uri: String): String {
    val part = when {
        uri.startsWith("content:") -> uri.substringAfter("/tree/", "").substringBefore('/').substringBefore('?')
        uri.startsWith("file:", true) -> uri.substringAfter(':').trimEnd('/')
        else -> ""
    }
    val decoded = runCatching { part.decodeURLPart() }.getOrDefault(part)
    return decoded.trimStart('/').filterNot(Char::isISOControl).takeLast(280).ifBlank { "本地目录" }
}

internal fun GalFolder.entriesForDevice(): List<String> = when (platformKind) {
    PlatformKind.DESKTOP -> galWindowsGameCandidates(executables).distinctBy(::galEntryKey)
    PlatformKind.ANDROID -> androidEdition?.windowsExecutables?.keys?.toList().orEmpty()
    PlatformKind.IOS -> emptyList()
}

/** Keep user choices and edits. A missing old executable is never replaced by a different suggestion. */
internal fun GalEditor.withLocation(folder: GalFolder): GalEditor {
    val paths = folder.entriesForDevice()
    val prior = galEntryKey(executable)
    val old = game.folderUri
    val same = old?.galFolderKey() == folder.uri.galFolderKey()
    val selected = when {
        prior != null -> paths.firstOrNull { galEntryKey(it) == prior } ?: executable.takeIf { same }
        old == null -> paths.singleOrNull()
        else -> null
    }
    fun image(value: String?, discovered: String?, field: GalMetadataField): String? {
        val previous = if (field == GalMetadataField.COVER) original.cover else original.artwork
        if (field in game.lockedMetadata || (value != previous && old == original.folderUri)) return value
        if (value == null) return discovered
        if (old == null || same || discovered == null || !value.startsWith(old.trimEnd('/') + "/")) return value
        return discovered
    }
    val detected = game.copy(folderUri = folder.uri, executable = selected, engine = folder.engine,
        kirikiriWebCompatible = folder.kirikiriWebCompatible, androidEdition = folder.androidEdition)
    val nextRunner = if (platformKind == PlatformKind.DESKTOP) runner
        else runner.takeIf { it in galRunnersForGame(detected.copy(runner = runner)) } ?: GalRunner.AUTO
    return copy(game = detected, folder = folder, steamOnly = false, runner = nextRunner, explicitInspection = true,
        executable = selected.orEmpty(), cover = image(cover, folder.cover, GalMetadataField.COVER),
        artwork = image(artwork, folder.artwork, GalMetadataField.ARTWORK))
}

internal class GalFolderWork(name: String) {
    var progress by mutableStateOf(GalScanProgress(name))
    var stopping by mutableStateOf(false)
    var job: Job? = null
    fun cancel() {
        stopping = true
        job?.cancel()
    }
}

internal data class GalImportEntry(
    val number: Int, val folder: GalFolder, val path: String, val multiple: Boolean, val sameTitle: Boolean,
) {
    val name = if (!multiple) folder.title else folder.title.take(124) + " · " + path.substringBeforeLast('.').takeLast(72)
    val suggested = multiple && galEntryKey(folder.preferredWindowsExecutable) == galEntryKey(path)
}

internal class GalBatchReview(val scan: GalBatchScan, knownTitles: Set<String>) {
    val rows = buildList<GalImportEntry> {
        for (folder in scan.folders) {
            val paths = folder.entriesForDevice()
            val sameTitle = folder.title.trim().lowercase() in knownTitles
            for (path in paths) add(GalImportEntry(size, folder, path, paths.size > 1, sameTitle))
        }
    }
    val defaults = rows.filterNot { it.multiple || it.sameTitle }.mapTo(mutableSetOf()) { it.number }.toSet()
    val multiple = rows.any { it.multiple }
    val sameTitles = rows.any { it.sameTitle }
    var selection by mutableStateOf(defaults)
    var filter by mutableStateOf("")
    var added by mutableStateOf<List<GalGame>?>(null)
    var saving by mutableStateOf(false)
    var issue by mutableStateOf<String?>(null)

    suspend fun submit(library: GalGameLibrary) {
        check(!saving && added == null && selection.size in 1..64)
        val chosen = selection
        saving = true
        issue = null
        try {
            val games = withContext(Dispatchers.Default) {
                rows.filter { it.number in chosen }.map { row ->
                    library.newGame(row.name).withGalFolder(row.folder).copy(executable = row.path)
                }
            }
            added = library.saveBatch(games)
        } finally {
            saving = false
        }
    }
}

@Composable
internal fun GalScanPanel(work: GalFolderWork) {
    GalPanel(if (work.stopping) "正在停止…" else "识别游戏目录", work::cancel, dismissEnabled = !work.stopping,
        maximumWidth = 480.dp, footer = {
            MotionTextButton(onClick = work::cancel, enabled = !work.stopping) { Text("取消扫描") }
        }) {
        val progress = work.progress
        if (progress.total <= 1) GalLoadingLine(progress.name)
        else {
            Text("扫描 ${progress.index} / ${progress.total} · ${progress.name}",
                style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
            LinearProgressIndicator(progress = { (progress.index - 1).toFloat() / progress.total }, modifier = Modifier.fillMaxWidth())
        }
        Text("仅读取目录信息，确认后再写入游戏库。", style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GalBatchPanel(
    review: GalBatchReview, busy: Boolean, onDismiss: () -> Unit, onChooseRoot: () -> Unit,
    onImport: () -> Unit, onOpen: (GalGame) -> Unit,
) {
    val scan = review.scan
    val added = review.added
    val selected = review.selection
    val filter = review.filter
    val visible = remember(review, filter) {
        val term = filter.trim()
        if (term.isEmpty()) review.rows else review.rows.filter { it.name.contains(term, true) || it.path.contains(term, true) }
    }
    val colors = MaterialTheme.colorScheme
    val report = remember(review) { listOfNotNull(
        scan.root.takeIf(String::isNotBlank),
        "${scan.folders.size} 个可导入目录",
        "跳过已登记 ${scan.known} 个".takeIf { scan.known > 0 },
        "${scan.unsupported} 个未识别到游戏 EXE".takeIf { scan.unsupported > 0 },
        "${scan.unreadable} 个无法访问".takeIf { scan.unreadable > 0 },
    ).joinToString(" · ") }
    GalPanel(if (added == null) "确认批量导入" else "已加入 ${added.size} 部游戏", onDismiss,
        dismissEnabled = !busy, maximumWidth = 660.dp, scrollContent = false,
        footer = {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                if (added != null) MotionButton(onClick = onDismiss) { Text("回到游戏库") }
                else {
                    MotionTextButton(onClick = onChooseRoot, enabled = !busy) { Text("重选总目录") }
                    if (review.rows.isNotEmpty()) MotionButton(onClick = onImport, enabled = !busy && selected.isNotEmpty()) {
                        Text(if (busy) "正在写入…" else "导入 ${selected.size} 项")
                    }
                }
            }
        }) {
        val state = remember(review, added != null) { LazyListState() }
        LazyColumn(Modifier.fillMaxWidth(), state = state, verticalArrangement = Arrangement.spacedBy(5.dp)) {
            if (added != null) {
                item {
                    Text(if (added.isEmpty()) "所选目录已在库中，原记录均已保留。" else "选择作品可查看详情、启动游戏或管理存档。",
                        style = MaterialTheme.typography.bodyMedium)
                    if (added.isNotEmpty() && added.size < selected.size)
                        Text("另有 ${selected.size - added.size} 项已在库中，已跳过。", style = MaterialTheme.typography.bodySmall)
                }
                items(added, key = { it.id }) { game ->
                    GalImportLine(game.title, game.locationDetail() + "/" + game.executable.orEmpty(), null, true) { onOpen(game) }
                }
            } else {
                item {
                    Text(report, style = MaterialTheme.typography.bodyMedium)
                    if (scan.limited) Text("本次最多检查总目录前 256 项、扫描 64 个新目录。遗漏的游戏可单独选择目录添加。",
                        style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    if (review.rows.isEmpty()) Text("可单独选择游戏安装目录，手动指定启动文件。", style = MaterialTheme.typography.bodySmall)
                    if (review.sameTitles) Text("同名作品需手动勾选后单独建档。如需保留旧记录，请在原作品中重新定位目录。",
                        style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    if (review.multiple) Text("同一目录的多个入口需手动勾选。每个入口单独建档，不会启动程序。",
                        style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    review.issue?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = colors.error) }
                }
                if (review.rows.size > 6) item {
                    MangaFormField(filter, { review.filter = it.take(160) }, enabled = !busy,
                        label = { Text("筛选目录或启动文件") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                }
                if (review.rows.isNotEmpty()) item {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                        Text("已选 ${selected.size} / ${review.rows.size}", style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier.semantics { heading() })
                        if (review.defaults.isNotEmpty()) MotionTextButton(onClick = { review.selection = review.defaults },
                            enabled = !busy && selected != review.defaults) { Text("恢复默认勾选") }
                        MotionTextButton(onClick = { review.selection = emptySet() }, enabled = !busy && selected.isNotEmpty()) {
                            Text("全部清空")
                        }
                    }
                    if (visible.isEmpty()) Text("没有匹配的入口。", style = MaterialTheme.typography.bodySmall)
                    if (selected.size >= 64) Text("一次最多导入 64 个入口。", style = MaterialTheme.typography.bodySmall)
                }
                items(visible, key = { it.number }) { item ->
                    val checked = item.number in selected
                    val description = listOfNotNull(item.folder.engine.takeUnless { it == GalEngine.UNKNOWN }?.title,
                        "库内同名".takeIf { item.sameTitle }, "推荐入口".takeIf { item.suggested }, item.path).joinToString(" · ")
                    GalImportLine(item.folder.title, description, checked, !busy && (checked || selected.size < 64)) {
                        val latest = review.selection
                        if (!review.saving) {
                            if (item.number in latest) review.selection = latest - item.number
                            else if (latest.size < 64) review.selection = latest + item.number
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GalImportLine(
    title: String, detail: String, checked: Boolean?, enabled: Boolean,
    icon: ImageVector = Icons.Outlined.SportsEsports, onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    MotionTextButton(onClick = onClick, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp)
        .semantics { if (checked != null) selected = checked },
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 7.dp)) {
        Icon(when (checked) {
            true -> Icons.Outlined.Check
            false -> Icons.Outlined.Folder
            null -> icon
        }, null, modifier = Modifier.size(18.dp), tint = if (checked == true) colors.primary else colors.onSurfaceVariant)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, color = colors.onSurface, style = MaterialTheme.typography.titleSmall)
            Text(detail, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
    }
}

/** Shown for the launch chooser and the editor. Selection alone never starts a program. */
@Composable
internal fun GalEntryOptions(
    paths: List<String>, current: String?, suggested: String?, occupied: Set<String>, enabled: Boolean,
    onSelect: (String) -> Unit,
) {
    // Bring the original choice into the first batch. Selecting another path must
    // not move the button just pressed or initialize every EXE in a large directory.
    val currentKey = remember(current) { galEntryKey(current) }
    val suggestion = remember(suggested) { galEntryKey(suggested) }
    val rows = remember(paths, suggestion, occupied) {
        val preferred = currentKey ?: suggestion
        val first = if (preferred == null) null else paths.firstOrNull { it !in occupied && galEntryKey(it) == preferred }
        if (first == null || first == paths.firstOrNull()) paths else listOf(first) + paths.filterNot { it == first }
    }
    var shown by remember(rows) { mutableStateOf(8) }
    for (path in rows.take(shown)) key(path) {
        val unavailable = path in occupied
        val entry = remember(path) { galEntryKey(path) }
        val detail = listOfNotNull(
            path.substringBeforeLast('/', "").ifBlank { "游戏根目录" },
            when {
                unavailable -> "已关联其他作品"
                entry == suggestion -> "推荐入口"
                else -> null
            },
        ).joinToString(" · ")
        GalImportLine(path.substringAfterLast('/'), detail, !unavailable && entry == currentKey,
            enabled && !unavailable) { onSelect(path) }
    }
    if (shown < rows.size) MotionTextButton(onClick = { shown += 8 }, enabled = enabled) {
        Text("显示更多启动文件 · $shown / ${rows.size}")
    }
}

internal data class GalLocationReview(
    val paths: List<String>, val occupied: Set<String>, val conflict: GalGame?,
    val moved: Boolean, val pathIssue: String?,
)

internal fun reviewGalLocation(
    draft: GalEditor, preview: GalGame, stored: GalGame?, peers: List<GalGame>,
): GalLocationReview {
    val moved = stored?.folderUri?.let { it.galFolderKey() != preview.folderUri?.galFolderKey() } == true
    val desktop = platformKind == PlatformKind.DESKTOP
    val paths: List<String> = draft.folder?.entriesForDevice() ?: if (desktop) emptyList()
        else preview.androidEdition?.windowsExecutables?.keys?.toList().orEmpty()
    val occupied: Set<String> = if (peers.isEmpty()) emptySet() else paths.filterTo(mutableSetOf()) {
        val target = preview.copy(executable = it)
        stored?.sameFolderEntry(target) != true && target.folderConflict(peers) != null
    }
    val conflict = if (stored?.sameFolderEntry(preview) == true) null else preview.folderConflict(peers)
    val pathIssue = when {
        draft.executable.isNotBlank() && preview.executable?.endsWith(".exe", true) != true ->
            "请输入游戏目录下的 .exe 相对路径。"
        desktop && preview.hasWindowsFolder && preview.executable == null &&
            (stored?.folderUri == null || moved || stored.executable != null) ->
            if (paths.isEmpty()) "请指定已安装游戏的启动文件，或重新选择目录。" else "请选择要关联的启动文件。"
        desktop && preview.executable != null && stored?.sameFolderEntry(preview) != true &&
            galWindowsGameCandidates(listOf(preview.executable)).isEmpty() -> "请选择游戏程序，避开安装、卸载与更新工具。"
        else -> null
    }
    return GalLocationReview(paths, occupied, conflict, moved, pathIssue)
}

internal fun GalGame.locationTitle(): String = when {
    hasWindowsFolder -> "Windows · 游戏目录"
    folderUri?.startsWith("file:") == true -> "Android · 托管安装"
    folderUri != null -> "Android · 授权目录"
    else -> "游戏位置"
}

internal fun GalGame.locationDetail(): String {
    val location = folderUri?.let { galFolderLabel(it) }.orEmpty()
    return if (!hasWindowsFolder && folderUri?.startsWith("file:") == true) location.substringAfterLast('/')
        else location
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GalLocationFields(
    draft: GalEditor, preview: GalGame, review: GalLocationReview, busy: Boolean,
    onFolder: () -> Unit, onInspect: () -> Unit, onChange: (GalEditor) -> Unit,
) {
    val desktop = platformKind == PlatformKind.DESKTOP
    val colors = MaterialTheme.colorScheme
    val paths = review.paths
    val folderUri = preview.folderUri
    val small = MaterialTheme.typography.bodySmall
    Text(listOfNotNull(preview.locationTitle(), preview.engine.takeUnless { it == GalEngine.UNKNOWN }?.let {
        preview.androidEdition?.renpyVersion?.let { version -> "Ren’Py $version" } ?: it.title
    }).joinToString(" · "), modifier = Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall)
    if (folderUri != null) Text(preview.locationDetail(), color = colors.onSurfaceVariant, style = small)
    if (draft.explicitInspection && draft.game.folderUri == draft.original.folderUri &&
        draft.identificationChanged(draft.original)) {
        Text("已更新识别结果，保存后生效。", color = colors.primary, style = small)
    }
    if (review.moved) {
        val prior = draft.original
        Text("原目录 · ${prior.locationDetail()}", style = small, color = colors.onSurfaceVariant)
        Text(if (prior.saveFolderUri != null) "保存前会核对是否沿用原存档目录。已有文件和游玩记录会保留。"
            else "保留本作的游玩记录和备份关联。移动游戏时请单独核对存档文件。", style = small)
    }
    draft.inputs.locationIssue?.let { Text(it, color = colors.error, style = small) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        MotionTextButton(onClick = onFolder, enabled = !busy) {
            Text(if (folderUri == null) "选择目录" else "重新定位目录")
        }
        if (folderUri != null) MotionTextButton(onClick = onInspect, enabled = !busy) {
            Text(if (!desktop) "重新识别发行版" else if (draft.folder == null) "查找启动文件" else "重新扫描")
        }
    }
    if (!desktop && folderUri != null) {
        preview.androidEdition?.limitation?.let { Text(it, style = small) }
        if (draft.folder?.runnerPathAvailable == false && galRunnersForGame(preview).none { it.inKayo })
            Text("外部运行器需要内部存储或 SD 卡上的本地游戏目录。", style = small)
    }
    if (desktop || folderUri?.startsWith("content:") == true && paths.isNotEmpty()) {
        MangaFormField(draft.executable, { onChange(draft.copy(executable = it.take(1024))) },
            enabled = !busy, label = { Text("启动文件 · 相对于游戏目录") }, singleLine = true,
            isError = review.pathIssue != null,
            supportingText = {
                if (review.pathIssue != null) Text(review.pathIssue)
                else if (draft.folder != null && draft.executable.isNotBlank() &&
                    paths.none { galEntryKey(it) == galEntryKey(draft.executable) })
                    Text("扫描结果中未找到此文件，请核对相对路径。")
            }, modifier = Modifier.fillMaxWidth())
        if (paths.isNotEmpty()) {
            var filter by remember(folderUri, paths) { mutableStateOf("") }
            val filtered = remember(paths, filter) { paths.filter { it.contains(filter.trim(), true) } }
            if (paths.size > 5) MangaFormField(filter, { filter = it.take(160) }, enabled = !busy,
                label = { Text("筛选 ${paths.size} 个启动文件") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            if (filtered.isEmpty()) MotionTextButton(onClick = { filter = "" }) { Text("没有匹配的文件，清除筛选") }
            GalEntryOptions(filtered, draft.executable, draft.folder?.preferredWindowsExecutable, review.occupied, !busy) {
                onChange(draft.copy(executable = it))
            }
        }
    }
}

internal enum class GalImportOption { FOLDER, BATCH, APPS, APK, PSP, RUNTIME, DISCOVER, DOWNLOADS }

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GalImportMenu(
    busy: Boolean, issue: String?, onDismiss: () -> Unit, choose: (GalImportOption) -> Unit,
) {
    val desktop = platformKind == PlatformKind.DESKTOP
    val colors = MaterialTheme.colorScheme
    GalPanel("添加游戏", onDismiss, dismissEnabled = !busy, maximumWidth = 540.dp) {
        if (issue != null) Text(issue, style = MaterialTheme.typography.bodyMedium, color = colors.error)
        Text("从本机添加", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall)
        GalImportLine("选择游戏目录", if (desktop) "识别已解压的游戏、启动文件和封面"
            else "识别引擎，检查可用的运行方式", null, !busy, Icons.Outlined.FolderOpen) { choose(GalImportOption.FOLDER) }
        if (desktop) GalImportLine("批量扫描", "选择总目录，跳过已登记目录，预览后勾选入口",
            null, !busy, Icons.Outlined.Layers) { choose(GalImportOption.BATCH) }
        if (platformKind == PlatformKind.ANDROID) {
            GalImportLine("添加已安装游戏", "从手机中选择应用，建立启动快捷方式",
                null, !busy, Icons.Outlined.Apps) { choose(GalImportOption.APPS) }
            GalImportLine("添加本地 APK", "核对应用包信息，按需交给系统安装",
                null, !busy, Icons.Outlined.Layers) { choose(GalImportOption.APK) }
            GalImportLine("选择 PSP 游戏文件", "关联本地文件，使用 PPSSPP 打开", null, !busy) { choose(GalImportOption.PSP) }
        }
        Text("游戏移到新位置了？打开原作品详情，重新定位目录即可保留游玩记录。",
            color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        Text("其他入口", Modifier.padding(top = 8.dp).semantics { heading() }, style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MotionTextButton(onClick = { choose(GalImportOption.DISCOVER) }, enabled = !busy) { Text("线上作品") }
            MotionTextButton(onClick = { choose(GalImportOption.DOWNLOADS) }, enabled = !busy) { Text("下载与解压记录") }
            if (platformKind == PlatformKind.ANDROID) MotionTextButton(onClick = { choose(GalImportOption.RUNTIME) }, enabled = !busy) {
                Text("安卓运行工具")
            }
        }
    }
}
