package dev.mangaflow.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CloudQueue
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.mangaflow.anime.cloud.*
import dev.mangaflow.anime.ui.CloudAccountDialog
import dev.mangaflow.net.DownloadRouteSnapshot
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.storage.compareByNatural
import dev.mangaflow.storage.localPdfImportSupported
import dev.mangaflow.ui.motion.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

// Keep parent positions and filter text only for the lifetime of this panel. No
// private paths, search terms, network tickets or account ids enter SavedState.
private class BookFolder(val path: String, val parent: BookFolder? = null) {
    val position = LazyListState()
    var filtered by mutableStateOf(LazyListState())
    fun filter(value: String) {
        if (value.trim() != query.trim()) filtered = LazyListState()
        query = value
    }
    var query by mutableStateOf("")
    var search by mutableStateOf(false)
    var focus by mutableIntStateOf(0)
}

private class BookConnection(val provider: DriveBookProvider, val route: DownloadRouteSnapshot)
private class BookListing(
    val provider: DriveBookProvider,
    val route: DownloadRouteSnapshot,
    val files: List<CloudFile>,
)

private fun CloudFile.unavailable(): String? = when {
    directory -> null
    size == null -> "网盘未提供大小"
    size <= 0 -> "文件为空"
    version.isBlank() -> "网盘未提供文件版本"
    size > name.driveBookLimit() -> "超过 ${downloadBytes(name.driveBookLimit())} 上限"
    else -> null
}

private suspend fun loadBooks(media: CloudMedia, account: CloudAccount, path: String,
    novel: Boolean, connection: BookConnection?): BookListing = withContext(Dispatchers.IO) {
    val provider = connection?.provider ?: (media.accounts.provider(account.id) as? DriveBookProvider)
        ?: throw DriveAuthRequired()
    val route = connection?.route ?: media.route()
    if (!provider.currentRegistration() || route != media.route())
        throw DriveBookFailure("连接已变化，请返回账号列表重新选择。")
    if (media.account(account.id) != account || !provider.currentRegistration()) throw DriveAuthRequired()
    val files = provider.list(path).files
    val formats = if (novel) setOf("txt", "epub") else if (localPdfImportSupported)
        setOf("cbz", "zip", "pdf") else setOf("cbz", "zip")
    val worker = currentCoroutineContext()
    val ordered = files.filter {
        worker.ensureActive()
        it.accountId == account.id && (it.directory || it.name.substringAfterLast('.', "").lowercase() in formats)
    }.sortedWith(compareBy<CloudFile> { !it.directory }.then(compareByNatural<CloudFile> { it.name }))
    if (ordered.mapTo(mutableSetOf()) { it.path }.size != ordered.size)
        throw DriveBookFailure("网盘返回了重复路径，请检查目录后重试。")
    if (media.account(account.id) != account || !provider.currentRegistration() || media.route() != route)
        throw DriveBookFailure("账号或线路已变化，请刷新目录。")
    BookListing(provider, route, ordered)
}

@Composable
internal fun DriveBookPicker(novel: Boolean, onDismiss: () -> Unit, onSelect: (DriveBook) -> Unit) {
    val context = LocalMangaContext.current
    val media = remember(context) { CloudMedia.get(context) }
    val connected = media?.accounts?.accounts?.collectAsStateWithLifecycle()?.value.orEmpty()
    val drives = connected.filter { it.enabled && (it.kind == CloudKind.WEBDAV || it.kind == CloudKind.OPENLIST) }
    var settings by remember(media) { mutableStateOf(false) }
    if (settings && media != null) {
        CloudAccountDialog(media) { settings = false }
        return
    }
    var chosen by remember(media) { mutableStateOf<CloudAccount?>(null) }
    val account = chosen?.takeIf { it in drives }
    var connection by remember(account) { mutableStateOf<BookConnection?>(null) }
    var folder by remember(account) { mutableStateOf(BookFolder(account?.root.orEmpty())) }
    var refresh by remember(folder) { mutableIntStateOf(0) }
    var selected by remember(folder, refresh) { mutableStateOf<CloudFile?>(null) }
    var error by remember(folder, refresh) { mutableStateOf<String?>(null) }
    var listing by remember(folder, refresh) { mutableStateOf<BookListing?>(null) }
    val focus = LocalFocusManager.current
    val colors = MaterialTheme.colorScheme
    val formats = if (novel) "TXT · EPUB" else if (localPdfImportSupported) "CBZ · ZIP · PDF" else "CBZ · ZIP"
    val accountScroll = remember { LazyListState() }
    val title = if (novel) "导入小说" else "选择漫画原件"
    val file = selected
    val active = folder
    LaunchedEffect(chosen, account) { if (account == null) chosen = null }
    LaunchedEffect(active, refresh) {
        if (media == null || account == null) return@LaunchedEffect
        try {
            val result = loadBooks(media, account, active.path, novel, connection)
            currentCoroutineContext().ensureActive()
            if (active === folder) {
                connection = BookConnection(result.provider, result.route)
                listing = result
            }
        } catch (cancel: CancellationException) { throw cancel }
        catch (failure: Exception) {
            currentCoroutineContext().ensureActive()
            if (active === folder) error = when (failure) {
                is DriveAuthRequired -> "网盘授权已失效，请在设置中重新连接。"
                is DriveBookFailure -> failure.reason
                else -> "暂时无法读取目录，请检查连接和读取权限。"
            }
        }
    }

    fun back() {
        focus.clearFocus(force = true)
        when {
            file != null -> selected = null
            active.search -> { active.search = false; active.filter("") }
            active.parent != null -> folder = active.parent
            else -> chosen = null
        }
    }

    MotionBottomSheet(onDismissRequest = onDismiss, desktopWidth = 536.dp) { dismiss ->
        val accepts = LocalMotionSheetAcceptsCallbacks.current
        var committed by remember { mutableStateOf(false) }
        Column(Modifier.fillMaxWidth().heightIn(max = minOf(LocalMangaWindow.current.height * .83f, 676.dp))
            .padding(start = 10.dp, end = 10.dp, bottom = 10.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (account != null) MotionIconButton(::back, Modifier.size(44.dp), tooltip = "返回") {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, "返回")
                }
                if (account != null && file == null && active.search) {
                    key(active) {
                        ChapterSearchField(active.query, onQuery = { active.filter(it.take(128)) },
                            focusRequest = active.focus, active = true, modifier = Modifier.weight(1f),
                            showKeyboardOnOpen = true, placeholder = "筛选当前目录", subject = "网盘文件")
                    }
                } else {
                    Column(Modifier.weight(1f).padding(start = if (account == null) 10.dp else 2.dp, top = 6.dp, bottom = 6.dp)) {
                        val headingText = when {
                            account == null -> "从网盘导入"
                            file != null -> title
                            active.parent == null -> account.label
                            else -> active.path.substringAfterLast('/')
                        }
                        Text(headingText, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(if (account == null) formats else if (active.parent == null) "${account.kind.label} · $formats"
                            else "${account.label} · $formats", style = MaterialTheme.typography.labelSmall,
                            color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (account != null && file == null && listing != null) {
                        MotionIconButton({ active.search = true; active.focus++ }, Modifier.size(44.dp), tooltip = "筛选当前目录") {
                            Icon(Icons.Outlined.Search, "筛选当前目录", Modifier.size(20.dp))
                        }
                        MotionIconButton({ refresh++ }, Modifier.size(44.dp), tooltip = "刷新目录") {
                            Icon(Icons.Outlined.Refresh, "刷新目录", Modifier.size(20.dp))
                        }
                    }
                }
                MotionIconButton(dismiss, Modifier.size(44.dp), tooltip = "关闭") {
                    Icon(Icons.Outlined.Close, "关闭", Modifier.size(20.dp))
                }
            }
            val loaded = listing
            when {
                media == null -> BookPaneMessage("当前设备无法使用网盘连接。")
                drives.isEmpty() -> BookPaneMessage(
                    "添加或启用 WebDAV 或 OpenList 账号后，就能选择原件。阅读备份连接单独管理。",
                    "管理网盘连接") { if (accepts()) settings = true }
                account == null -> BookList(accountScroll) {
                    items(drives, key = { it.id }) { drive ->
                        BookPickRow(Icons.Outlined.CloudQueue, drive.label,
                            "${drive.kind.label} · ${drive.root}", enabled = true) {
                            if (accepts() && media.account(drive.id) == drive) chosen = drive
                        }
                    }
                    item {
                        MotionTextButton({ if (accepts()) settings = true }, Modifier.heightIn(min = 44.dp)) {
                            Text("管理网盘连接")
                        }
                    }
                }
                error != null -> BookPaneMessage(error.orEmpty(), "重新读取") {
                    selected = null
                    refresh++
                }
                loaded == null -> BookPaneWaiting()
                file != null -> Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState())
                    .padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(file.name, style = MaterialTheme.typography.titleMedium)
                    Text("${account.label} · ${active.path}", style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant)
                    Text("将下载 ${downloadBytes(requireNotNull(file.size))} 原件并保存本地副本，网盘文件会保留。",
                        style = MaterialTheme.typography.bodyMedium)
                    MotionButton(onClick = {
                        if (!committed && accepts() && file === selected && listing === loaded && account == chosen && active === folder) {
                            val book = DriveBook(media, account, loaded.provider, loaded.route, file)
                            if (book.isCurrent()) {
                                committed = true
                                onSelect(book)
                            } else error = "连接已变化，请刷新目录后重新选择。"
                        }
                    }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        Text(if (novel) "导入本机" else "下一步")
                    }
                }
                else -> BookDirectory(active, loaded) { next ->
                    if (accepts() && active === folder && listing === loaded && account == chosen) {
                        focus.clearFocus(force = true)
                        active.focus = 0
                        if (next.directory) folder = BookFolder(next.path, active) else selected = next
                    }
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.BookDirectory(folder: BookFolder, listing: BookListing, choose: (CloudFile) -> Unit) {
    val query = folder.query.trim()
    val state = if (query.isEmpty()) folder.position else folder.filtered
    val result = remember(listing, query) { mutableStateOf(listing.files.takeIf { query.isEmpty() }) }
    LaunchedEffect(result) {
        if (query.isNotEmpty()) result.value = withContext(Dispatchers.Default) {
            val terms = query.split(' ', '　').filter { it.isNotBlank() }
            val worker = currentCoroutineContext()
            listing.files.filter { file ->
                worker.ensureActive()
                terms.all { file.name.contains(it, ignoreCase = true) }
            }
        }
    }
    val rows = result.value
    when {
        rows == null -> BookPaneWaiting()
        rows.isEmpty() && query.isNotEmpty() -> BookPaneMessage("当前目录没有匹配的文件。", "清除筛选") { folder.filter("") }
        rows.isEmpty() -> BookPaneMessage("这里没有可导入的文件或子目录。")
        else -> BookList(state) {
            items(rows, key = { it.path }) { entry ->
                val reason = entry.unavailable()
                val subtitle = when {
                    entry.directory -> null
                    reason != null -> reason
                    else -> downloadBytes(requireNotNull(entry.size))
                }
                BookPickRow(if (entry.directory) Icons.Outlined.FolderOpen else Icons.Outlined.Inventory2,
                    entry.name, subtitle, reason == null) {
                    if (folder.query.trim() == query) choose(entry)
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.BookList(state: LazyListState, content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) {
    Box(Modifier.fillMaxWidth().weight(1f)) {
        LazyColumn(Modifier.fillMaxSize().dismissSearchKeyboardOnScroll(true), state = state,
            contentPadding = PaddingValues(top = 6.dp, end = 6.dp, bottom = 12.dp), content = content)
        DesktopVerticalScrollbar(state, Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(5.dp))
    }
}

@Composable
private fun BookPickRow(icon: ImageVector, name: String, detail: String?, enabled: Boolean, choose: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(RoundedCornerShape(12.dp))
        .preferencePointerSurface(interaction)
        .clickable(interactionSource = interaction, indication = null, enabled = enabled, role = Role.Button, onClick = choose)
        .motionPress(interaction, pressedScale = .99f).padding(horizontal = 10.dp, vertical = 9.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(21.dp), tint = if (enabled) colors.primary else colors.onSurfaceVariant)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(name, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis,
                color = if (enabled) colors.onSurface else colors.onSurfaceVariant)
            if (detail != null) Text(detail, style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (enabled) Icon(Icons.AutoMirrored.Outlined.ArrowForward, null, Modifier.size(16.dp), tint = colors.onSurfaceVariant)
    }
}

@Composable
private fun ColumnScope.BookPaneMessage(message: String, action: String? = null, onClick: () -> Unit = {}) {
    Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically)) {
        Text(message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (action != null) MotionTextButton(onClick, Modifier.heightIn(min = 44.dp)) { Text(action) }
    }
}

@Composable
private fun ColumnScope.BookPaneWaiting() {
    Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
        if (rememberDelayedBusy(true)) MotionBusyIndicator(Modifier.size(22.dp))
    }
}
