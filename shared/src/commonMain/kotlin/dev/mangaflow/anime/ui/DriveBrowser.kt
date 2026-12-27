package dev.mangaflow.anime.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.Subtitles
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.mangaflow.anime.AnimeDetail
import dev.mangaflow.anime.cloud.*
import dev.mangaflow.ui.RecoveryHint
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.MotionOutlinedButton
import dev.mangaflow.ui.motion.MotionTextButton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

internal class DriveFolderIssue(val message: String, val requiresAuthorization: Boolean = false)

internal class DriveFolder(val account: CloudAccount, val path: String, val parent: DriveFolder? = null) {
    val filters = DriveFilters()
    var contents by mutableStateOf<CloudDirectory?>(null)
    var selected by mutableStateOf<CloudFile?>(null)
    var refresh by mutableStateOf(false)
    var error by mutableStateOf<DriveFolderIssue?>(null)

    fun failed(failure: Exception) {
        val requiresAuthorization = failure is DriveAuthRequired
        val issue = DriveFolderIssue(failure.driveMessage(), requiresAuthorization)
        if (requiresAuthorization) {
            // Back and path navigation must not reveal an ancestor's private cached
            // rows once this account has explicitly rejected the credential.
            for (folder in generateSequence(this) { it.parent }.takeWhile { it.account == account }) {
                folder.contents = null
                folder.selected = null
                folder.filters.clearPrivateState()
                folder.refresh = false
                folder.error = issue
            }
        }
        error = issue
    }

    fun back(): DriveFolder? = when {
        selected != null -> apply { selected = null }
        filters.searching -> apply { filters.clearSearch() }
        else -> parent
    }
}

internal fun String.inDriveRoot(root: String): Boolean {
    val base = root.trimEnd('/')
    return startsWith('/') && (this == base || startsWith("$base/")) &&
        '\\' !in this && none(Char::isISOControl) && "//" !in this && split('/').none { it == "." || it == ".." }
}

private fun CloudFile.browserType(): DriveFileType = when {
    directory -> DriveFileType.DIRECTORY
    isVideo -> DriveFileType.VIDEO
    isSubtitle -> DriveFileType.SUBTITLE
    else -> DriveFileType.OTHER
}

private val browserTypes = DriveFileType.entries.toList()

/** Never reinterpret a DAV href, token or display label as a navigable path. */
private suspend fun DriveFolder.read(media: CloudMedia): CloudDirectory = withContext(Dispatchers.IO) {
    check(media.account(account.id) == account && path.inDriveRoot(account.root))
    val route = media.route()
    val driver = media.accounts.provider(account.id)
    check(CloudCapability.LIST in driver.capabilities)
    val listing = try { driver.list(path) }
    catch (required: DriveAuthRequired) {
        currentCoroutineContext().ensureActive()
        check(media.account(account.id) == account && media.route() == route)
        throw required
    }
    currentCoroutineContext().ensureActive()
    check(media.account(account.id) == account && media.route() == route)
    val parent = path.trimEnd('/')
    val unique = linkedMapOf<String, CloudFile>()
    for (file in listing.files) {
        currentCoroutineContext().ensureActive()
        check(file.accountId == account.id && file.path.inDriveRoot(account.root) &&
            file.path.substringBeforeLast('/') == parent && file.name.isNotEmpty())
        val previous = unique.put(file.path, file)
        check(previous == null || previous == file)
    }
    listing.copy(files = unique.values.toList())
}

@Composable
internal fun ColumnScope.DriveBrowser(
    media: CloudMedia, folder: DriveFolder, active: Boolean, canUse: () -> Boolean,
    navigate: (DriveFolder) -> Unit, onAccountSettings: () -> Unit,
    detail: AnimeDetail? = null, onVideo: (MediaAsset) -> Unit = {}, onMatched: () -> Unit = {},
    folderActions: (@Composable () -> Unit)? = null,
) {
    val account = folder.account
    val accounts by media.accounts.accounts.collectAsStateWithLifecycle()
    if (!account.enabled || account !in accounts) {
        AnimeMessage("账号已停用或变更，请返回后重新选择")
        return
    }
    key(folder) {
        DriveFolderContents(media, folder, active, canUse, navigate, onAccountSettings, detail, onVideo, onMatched, folderActions)
    }
}

// Keep early exits outside the inline Compose key. A directory still owns a
// single composition, including its loading jobs and the selected file view.
@Composable
private fun ColumnScope.DriveFolderContents(
    media: CloudMedia, folder: DriveFolder, active: Boolean, canUse: () -> Boolean,
    navigate: (DriveFolder) -> Unit, onAccountSettings: () -> Unit, detail: AnimeDetail?, onVideo: (MediaAsset) -> Unit,
    onMatched: () -> Unit, folderActions: (@Composable () -> Unit)?,
) {
    val account = folder.account
    val scope = rememberCoroutineScope()
    val accepts by rememberUpdatedState(canUse)
    val visible by rememberUpdatedState(active)
    fun allowed() = visible && accepts() && media.account(account.id) == account
    val selected = folder.selected
    if (selected != null) {
        DriveFileInfo(media, folder, selected, active, ::allowed)
        return
    }
    var busy by remember { mutableStateOf(false) }
    val loading = folder.refresh || folder.contents == null && folder.error == null
    LaunchedEffect(active, folder.refresh) {
        if (!active || !loading) return@LaunchedEffect
        try {
            val listing = withTimeoutOrNull(30_000L) { folder.read(media) }
            currentCoroutineContext().ensureActive()
            if (listing == null) folder.error = DriveFolderIssue("读取超时，请稍后重试")
            else if (visible && media.account(account.id) == account) {
                folder.contents = listing
                folder.error = null
            }
        } catch (cancelled: CancellationException) {
            currentCoroutineContext().ensureActive()
            folder.error = DriveFolderIssue("目录读取中断，请重试")
        } catch (failure: Exception) {
            currentCoroutineContext().ensureActive()
            if (visible && media.account(account.id) == account) folder.failed(failure)
        } finally {
            folder.refresh = false
        }
    }
    fun refresh() {
        if (allowed() && !busy && !loading) {
            folder.error = null
            folder.refresh = true
        }
    }
    fun submit(block: suspend () -> Unit) {
        if (!allowed() || busy || loading) return
        busy = true
        scope.launch {
            try {
                if (allowed()) block()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                if (allowed()) folder.failed(failure)
            } finally { busy = false }
        }
    }
    val listing = folder.contents
    val rows = rememberDriveItems(listing?.files.orEmpty(), folder.filters) {
        DriveItem(it, it.name, it.browserType(), it.size)
    }
    val trail = generateSequence(folder) { it.parent }.toList().asReversed().map { item ->
        val name = if (item.parent == null) account.label else item.path.substringAfterLast('/')
        name to { if (allowed() && !busy) navigate(item) }
    }
    if (folder.error?.requiresAuthorization != true)
        DriveBrowserTools(folder.filters, trail, browserTypes, active && !busy, busy || loading, ::refresh)
    val usable = active && !busy && !loading
    // An error inserted above the first row would be invisible halfway down a
    // retained directory. Keep its retry beside the tools without moving the list.
    if (listing != null) folder.error?.let { issue ->
        Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Text(issue.message + " · 已保留上次目录", Modifier.weight(1f)
                .semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            MotionTextButton(::refresh, enabled = usable) { Text("刷新") }
        }
    }
    // Do not attach a one-row placeholder to a remembered list state.
    // That would clamp the return position before filtering completes.
    if (listing != null && rows == null) {
        AnimeQuietLabel("正在整理文件…")
        return
    }
    AnimeScrollableList(Modifier.weight(1f), state = folder.filters.scroll, contentPadding = PaddingValues(bottom = 16.dp)) {
        if (listing == null) folder.error?.let { problem ->
            item("error") {
                Text(problem.message,
                    Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                if (problem.requiresAuthorization) {
                    MotionOutlinedButton({
                        if (allowed() && !busy && !folder.refresh && folder.error === problem && folder.selected == null)
                            onAccountSettings()
                    }, enabled = usable) { Text("返回账号设置") }
                } else {
                    RecoveryHint(active = active)
                    MotionTextButton(::refresh, enabled = usable) { Text("重试") }
                }
            }
        }
        if (listing != null) {
            item("summary") {
                val info = listOfNotNull(
                    if (rows == null) "正在整理" else "${rows.size} / ${listing.files.size} 项",
                    listing.available?.takeIf { it >= 0L }?.let { "可用 " + animeBytes(it) },
                    listing.used?.takeIf { it >= 0L }?.let { "已用 " + animeBytes(it) },
                )
                AnimeQuietLabel(info.joinToString(" · "), Modifier.padding(horizontal = 8.dp, vertical = 5.dp))
                SelectionContainer { AnimeQuietLabel(folder.path, Modifier.padding(horizontal = 8.dp)) }
                if (detail != null && listing.files.isNotEmpty()) {
                    MotionOutlinedButton({
                        submit {
                            media.discovery.addFolder(detail, account.id, folder.path)
                            if (allowed()) onMatched()
                        }
                    }, enabled = usable && folder.error == null) { Text("将此目录与本作匹配") }
                }
                if (usable && folder.error == null) folderActions?.invoke()
            }
            if (rows?.isEmpty() == true) item("empty") {
                AnimeQuietLabel(if (listing.files.isEmpty()) "目录为空" else "没有匹配项，可切换类型或清除筛选",
                    Modifier.padding(vertical = 12.dp))
                if (listing.files.isNotEmpty()) MotionTextButton({
                    if (allowed() && folder.contents === listing) {
                        folder.filters.clearSearch()
                        folder.filters.change(type = DriveFileType.ALL)
                    }
                }, enabled = usable && folder.filters.ready) { Text("清除筛选") }
            }
            items(rows.orEmpty(), key = { "file-" + it.item.key }) { entry ->
                val file = entry.item
                val icon = when (entry.type) {
                    DriveFileType.DIRECTORY -> Icons.Outlined.Folder
                    DriveFileType.VIDEO -> Icons.Outlined.PlayCircle
                    DriveFileType.SUBTITLE -> Icons.Outlined.Subtitles
                    else -> Icons.Outlined.Description
                }
                val previous = folder.filters.lastOpenedKey == file.key
                AnimePaneChoice(entry.name, previous, {
                    if (allowed() && !busy && !loading && folder.contents === listing && folder.filters.ready) {
                        if (file.directory) {
                            folder.filters.lastOpenedKey = file.key
                            navigate(DriveFolder(account, file.path, folder))
                        }
                        else if (detail != null && file.isVideo) submit {
                            val asset = withContext(Dispatchers.Default) {
                                val files = listing.files.filter { it.isSubtitle || it == file }
                                DriveMatching(detail).match(files, emptySet()) { true }.singleOrNull()
                            }
                            if (asset != null && allowed() && folder.contents === listing) {
                                folder.filters.lastOpenedKey = file.key
                                onVideo(asset)
                            } else if (allowed()) folder.error = DriveFolderIssue("文件已变化，请刷新目录")
                        } else {
                            folder.filters.lastOpenedKey = file.key
                            folder.selected = file
                        }
                    }
                }, icon = icon, detail = if (file.directory) "上次打开".takeIf { previous } else listOfNotNull(
                    "上次打开".takeIf { previous },
                    file.name.substringAfterLast('.', "").uppercase().takeIf { it.length in 1..10 },
                    entry.size?.takeIf { it >= 0L }?.let(::animeBytes),
                ).joinToString(" · ").ifBlank { entry.type.label }, enabled = usable && folder.filters.ready,
                    modifier = Modifier.animeSearchResults(folder.filters.input, usable && folder.filters.searching))
            }
        }
    }
}

@Composable
private fun ColumnScope.DriveFileInfo(
    media: CloudMedia, folder: DriveFolder, file: CloudFile, active: Boolean, allowed: () -> Boolean,
) {
    val account = folder.account
    val scope = rememberCoroutineScope()
    var copying by remember(file) { mutableStateOf(false) }
    var result by remember(file) { mutableStateOf<String?>(null) }
    val canCopy = remember(account, file) {
        (file.isVideo || file.isSubtitle) && account.importDir.isNotBlank() &&
            account.importDir.trimEnd('/') != folder.path.trimEnd('/') &&
            runCatching { CloudCapability.COPY in media.accounts.provider(account.id).capabilities }.getOrDefault(false)
    }
    Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SelectionContainer { Text(file.name, style = MaterialTheme.typography.titleMedium) }
        AnimeQuietLabel(listOfNotNull(account.label, file.browserType().label,
            file.size?.takeIf { it >= 0L }?.let(::animeBytes)).joinToString(" · "))
        SelectionContainer { Text(folder.path, style = MaterialTheme.typography.bodySmall) }
        if (file.isSubtitle) AnimeQuietLabel("与视频同目录的字幕将在选择视频时按文件名匹配")
        if (canCopy) {
            Text("复制到 " + account.importDir, style = MaterialTheme.typography.titleSmall)
            AnimeQuietLabel("保留原文件，遇到同名文件先核对，不覆盖已有内容。")
            MotionButton({
                if (!copying && result == null && allowed() && folder.selected === file) {
                    copying = true
                    scope.launch {
                        try {
                            if (!allowed() || folder.selected !== file) return@launch
                            val item = MediaAsset(file, null, Confidence.LOW, MediaQuality())
                            media.copies.save(item, expectedAccount = account)
                            result = "已在转存目录确认文件"
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (required: DriveAuthRequired) {
                            if (allowed() && folder.selected === file) folder.failed(required)
                        } catch (failure: Exception) {
                            result = failure.driveMessage()
                        } finally { copying = false }
                    }
                }
            }, enabled = active && !copying && result == null) {
                Text(if (copying) "正在复制" else "确认复制")
            }
            result?.let { AnimeQuietLabel(it) }
        }
        MotionTextButton({ if (allowed() && !copying) folder.selected = null }, enabled = active && !copying) {
            Text("返回目录")
        }
    }
}
