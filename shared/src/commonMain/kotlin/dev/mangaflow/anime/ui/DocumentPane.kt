package dev.mangaflow.anime.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.mangaflow.anime.AnimeSubject
import dev.mangaflow.anime.cloud.*
import dev.mangaflow.anime.sources.animeHash
import dev.mangaflow.ui.*
import dev.mangaflow.ui.motion.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

@Composable
internal expect fun DocumentReader(
    url: String, reload: Int, scan: Int, visible: Boolean, modifier: Modifier,
    onLink: (String) -> Unit, onSnapshot: (String) -> Unit, onStatus: (Boolean, String?) -> Unit,
)

/** Owned by the current source panel. Never save an address or pasted text into UI restoration state. */
internal class DocumentNavigation(initial: DocumentSource) {
    var source by mutableStateOf(initial)
    var tab by mutableIntStateOf(if (initial.links.isEmpty()) 0 else 1)
    var query by mutableStateOf("")
    var choice by mutableStateOf<ShareHint?>(null)
    var pasting by mutableStateOf(false)
    var confirmingRemoval by mutableStateOf(false)
    val scroll = LazyListState()

    fun back(): Boolean {
        when {
            confirmingRemoval -> confirmingRemoval = false
            choice != null -> choice = null
            pasting -> pasting = false
            else -> return false
        }
        return true
    }
}

@Composable
internal fun ColumnScope.DocumentPane(page: DocumentNavigation, index: AuthorizedIndex,
    navigation: CloudNavigation, results: IndexState, subject: AnimeSubject) {
    val catalog by index.documents.catalog.collectAsStateWithLifecycle()
    val source = page.source
    val saved = catalog.sources.any { it.url == source.url }
    val scope = rememberCoroutineScope()
    val updates = remember { Mutex() }
    var writing by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var reload by remember { mutableIntStateOf(0) }
    var scan by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }

    fun update(explicit: Boolean = false, action: suspend () -> Unit) {
        scope.launch {
            updates.withLock {
                try { action() }
                catch (cancel: CancellationException) { throw cancel }
                catch (failure: Exception) {
                    error = when (failure) {
                        is IllegalArgumentException, is IllegalStateException -> failure.message
                            ?.takeIf { "://" !in it && it.length < 80 && it.any { ch -> ch in '一'..'龥' } }
                            ?: "无法读取文档，请刷新或粘贴选区"
                        else -> "无法更新文档，请检查本机存储"
                    }
                } finally { if (explicit) writing = false }
            }
        }
    }

    fun merge(paste: Boolean = false, transform: (DocumentSource) -> DocumentSource) = update(explicit = paste) {
        val before = page.source
        val after = withContext(Dispatchers.Default) { transform(before) }
        if (after === before) {
            notice = if (before.links.isEmpty()) "当前区域没有可识别的分享，可滚动原文或粘贴选区" else "已读区域没有新条目"
        } else {
            if (index.documents.catalog.value.sources.any { it.url == after.url })
                index.documents.save(after, existingOnly = true)
            page.source = after
            notice = null
        }
        if (paste && page.pasting) {
            page.pasting = false
            page.query = ""
            page.scroll.requestScrollToItem(0)
            page.tab = 1
        }
    }

    fun pin(remove: Boolean) {
        writing = true
        error = null
        update(explicit = true) {
            index.documents.save(page.source, remove = remove)
            page.confirmingRemoval = false
            if (remove) navigation.document = null
            else notice = "已收录到本机，浏览新章节时自动更新"
        }
    }

    val choice = page.choice
    val main = choice == null && !page.pasting && !page.confirmingRemoval
    val readerVisible = main && page.tab == 0
    var opened by remember { mutableStateOf(page.tab == 0) }
    if (main) Row(verticalAlignment = Alignment.CenterVertically) {
        AnimeChoiceStrip(listOf("原文", "资源 ${source.links.size}"), page.tab, {
            if (it == 0) opened = true
            page.tab = it
            notice = null
        }, modifier = Modifier.weight(1f))
        if (writing || readerVisible && loading) MotionBusyIndicator(Modifier.size(15.dp), strokeWidth = 1.5.dp)
        MotionTextButton({ if (saved) page.confirmingRemoval = true else pin(false) },
            enabled = !writing && !catalog.unavailable) { Text(if (saved) "已收录" else "收录") }
    }
    if (main) error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
    // Retain the same reader while inspecting a link or filtering the native list.
    // Opening an already indexed document starts in the list and makes no web request.
    if (opened) {
        DocumentReader(source.url, reload, scan, readerVisible,
            if (readerVisible) Modifier.weight(1f).fillMaxWidth() else Modifier.size(0.dp),
            onLink = { url ->
                if (readerVisible && isDocumentShare(url)) page.choice = page.source.links.firstOrNull { it.url == url }
                    ?: ShareHint("金山文档", "", url)
            },
            onSnapshot = { raw -> merge { it.capture(raw) } },
            onStatus = { busy, problem ->
                loading = busy
                if (problem != null) error = problem
            })
    }
    if (choice != null) {
        DocumentShare(choice, subject, results.saved.any { it.url == choice.url }, index, navigation)
        return
    }
    if (page.pasting) {
        error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
        DocumentPaste(writing) { text ->
            error = null
            writing = true
            merge(paste = true) { old ->
                val rows = pastedDocumentShares(text)
                require(rows.isNotEmpty()) { "没有识别出分享，请粘贴包含网盘地址的文本" }
                old.append(rows)
            }
        }
        return
    }
    if (page.confirmingRemoval) {
        AnimeQuietLabel("移除本机文档及其索引？已收藏的单条分享和已转存的文件会保留。")
        Row {
            MotionTextButton({ page.confirmingRemoval = false }, enabled = !writing) { Text("取消") }
            MotionTextButton({ pin(true) }, enabled = !writing) { Text("确认移除") }
        }
        error?.let { AnimeQuietLabel(it) }
        return
    }
    if (page.tab == 0) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AnimeQuietLabel(notice ?: if (saved) "滚动原文可补充条目" else "收录后仅在本机匹配番剧",
                Modifier.weight(1f))
            MotionTextButton({ error = null; notice = null; scan++ }, enabled = !loading) { Text("读取此页") }
            MotionIconButton({ error = null; notice = null; reload++ }, Modifier.size(44.dp), tooltip = "刷新文档") {
                Icon(Icons.Outlined.Refresh, "刷新文档", Modifier.size(20.dp))
            }
        }
    } else {
        val query = page.query
        val rows by produceState(if (query.isBlank()) source.links else emptyList(), source, query) {
            value = withContext(Dispatchers.Default) { source.filtered(query) }
        }
        AnimeTextField(query, {
            page.query = it.take(150)
            page.scroll.requestScrollToItem(0)
            notice = null
        }, "搜索文档资源", emptyHint = "番名、季度或网盘域名")
        Row(verticalAlignment = Alignment.CenterVertically) {
            AnimeQuietLabel(notice ?: if (rows.isEmpty()) "没有相关条目，可滚动原文加载更多"
                else "${rows.size} 条 · 仅含已读取的内容", Modifier.weight(1f))
            MotionTextButton({ page.pasting = true }) { Text("粘贴选区") }
        }
        AnimeScrollableList(Modifier.weight(1f), state = page.scroll, contentPadding = PaddingValues(bottom = 14.dp)) {
            items(rows, key = { animeHash(it.url + "\n" + it.label) }) { row ->
                AnimePaneChoice(row.label.ifBlank { row.host }, false, { page.choice = row },
                    detail = row.type + " · " + row.host + if (row.code.isNotEmpty()) " · 有提取码" else "")
            }
        }
    }
}

@Composable
private fun ColumnScope.DocumentPaste(writing: Boolean, add: (String) -> Unit) {
    var input by remember { mutableStateOf("") }
    val colors = MaterialTheme.colorScheme
    AnimeSectionTitle("粘贴选区", "可粘贴多行番名、网盘地址和提取码，或复制带地址的表格单元格。")
    BasicTextField(input, { input = it.take(1_000_000) }, enabled = !writing,
        modifier = Modifier.fillMaxWidth().weight(1f)
            .background(colors.onSurface.copy(alpha = .045f), RoundedCornerShape(12.dp)).padding(14.dp),
        textStyle = MaterialTheme.typography.bodyMedium.copy(color = colors.onSurface),
        cursorBrush = SolidColor(colors.primary))
    MotionButton({ add(input) }, Modifier.fillMaxWidth().padding(vertical = 8.dp), enabled = !writing && input.isNotBlank()) {
        Text(if (writing) "正在添加" else "添加到文档资源")
    }
}

@Composable
private fun ColumnScope.DocumentShare(hint: ShareHint, subject: AnimeSubject, bookmarked: Boolean,
    index: AuthorizedIndex, navigation: CloudNavigation) {
    val scope = rememberCoroutineScope()
    var code by remember(hint) { mutableStateOf(hint.code) }
    var saving by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    val share = remember(hint, code) { ShareHint(hint.type, hint.label, hint.url, code.trim()) }
    val route = share.route()
    val canTransfer = route != null && (route != ShareRoute.QUARK || quarkShareAvailable)
    AnimeScrollableList(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        item { AnimeSectionTitle(hint.label.ifBlank { hint.host }, hint.type + " · " + hint.host) }
        item { SelectionContainer { Text(hint.url, style = MaterialTheme.typography.bodySmall) } }
        item { CloudSecretInput(code, "提取码（可选）", !saving) { code = it.take(128) } }
        item { AnimeQuietLabel("当前作品为《${subject.title}》，请核对作品和季度。") }
        val website = share.website
        if (website != null) item {
            MotionButton({ navigation.website = website }, Modifier.fillMaxWidth(), enabled = !saving) {
                Text("打开${website.provider}")
            }
        }
        if (canTransfer) item {
            MotionTextButton({ navigation.transfer = share }, enabled = !saving) { Text("转存到网盘") }
        } else if (website == null) item {
            AnimeQuietLabel(if (route == ShareRoute.QUARK) "本机无法转存夸克分享，已有文件可从挂载目录播放。"
                else "该分享暂不支持自动转存，可先保存链接。")
        }
        item {
            Row {
                MotionTextButton({
                    saving = true
                    scope.launch {
                        try {
                            index.bookmark(subject.id, share, remove = bookmarked)
                            message = if (bookmarked) "已移除本作收藏" else "已保存到本作"
                        } catch (cancel: CancellationException) { throw cancel }
                        catch (failure: Exception) { message = failure.driveMessage() }
                        finally { saving = false }
                    }
                }, enabled = !saving) { Text(if (bookmarked) "移除本作收藏" else "保存到本作") }
                MotionTextButton(navigation::browseDrive, enabled = !saving) { Text("浏览网盘目录") }
            }
        }
        message?.let { item { AnimeQuietLabel(it) } }
    }
}
