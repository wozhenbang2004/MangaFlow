package dev.mangaflow.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.chrisbanes.haze.HazeState
import dev.mangaflow.APP_DISPLAY_NAME
import dev.mangaflow.data.MangaReview
import dev.mangaflow.data.ReviewPage
import dev.mangaflow.data.ReviewKind
import dev.mangaflow.data.ReviewSource
import dev.mangaflow.data.ReviewStatus
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.platform.formatInstantMillis
import dev.mangaflow.platform.randomUuid
import dev.mangaflow.platform.wallTimeMillis
import dev.mangaflow.storage.PrivateChapterComment
import dev.mangaflow.storage.PrivateChapterDiscussionStore
import dev.mangaflow.storage.PrivateChapterKey
import dev.mangaflow.storage.PrivateChapterThread
import dev.mangaflow.storage.PrivateDiscussionSpace
import dev.mangaflow.storage.WebDavBackupConfig
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.ui.DesktopVerticalScrollbar
import dev.mangaflow.ui.LocalMangaWindow
import dev.mangaflow.ui.CommentListSkeleton
import dev.mangaflow.ui.CommunityDiscussionComment
import dev.mangaflow.ui.commentEntrance
import dev.mangaflow.ui.commentEntry
import dev.mangaflow.ui.rememberCommentArrival
import dev.mangaflow.ui.LiquidGlassSurface
import dev.mangaflow.ui.QuietLoading
import dev.mangaflow.ui.SourceAccountField
import dev.mangaflow.ui.motion.MotionBottomSheet
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.MotionTextButton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

internal class PrivateChapterDiscussionState(
    private val key: PrivateChapterKey,
    private val store: PrivateChapterDiscussionStore,
    val config: WebDavBackupConfig,
    parentScope: CoroutineScope,
) {
    private val lifetime = SupervisorJob(parentScope.coroutineContext[Job])
    private val scope = CoroutineScope(parentScope.coroutineContext + lifetime)
    fun dispose() { lifetime.cancel() }

    val canConnect = store.canConnect(config)
    val subject = ReviewSource("mangaflow-webdav", "$APP_DISPLAY_NAME 私有讨论", ReviewStatus.READY, "",
        subjectId = key.digest, supportsReplies = true)
    var space by mutableStateOf(store.selectedSpace(config))
        private set
    var thread by mutableStateOf<PrivateChapterThread?>(null)
        private set
    var busy by mutableStateOf(false)
        private set
    var sending by mutableStateOf(false)
        private set
    var sentTo by mutableStateOf<String?>(null)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var draft by mutableStateOf("")
    var parent by mutableStateOf<PrivateChapterComment?>(null)
    var composing by mutableStateOf(false)
    private var pending: PrivateChapterComment? = null

    fun consumeSentTarget() { sentTo = null }

    fun selectSpace(room: String, nickname: String, onSelected: () -> Unit) = operate {
        val selected = store.selectSpace(config, room, nickname)
        space = selected
        thread = null
        sentTo = null
        draft = ""
        parent = null
        pending = null
        composing = false
        onSelected()
        load(selected)
    }

    fun leaveSpace() = operate {
        store.leaveSpace()
        space = null
        thread = null
        sentTo = null
        draft = ""
        parent = null
        pending = null
        composing = false
    }

    fun refresh() {
        val selected = space ?: return
        operate { load(selected) }
    }

    fun send() {
        val selected = space ?: return
        val displayed = thread?.takeIf { it.canPost } ?: return
        val text = draft.trim()
        if (busy || text.isBlank()) return
        val parentId = parent?.id
        val retry = pending?.takeIf { it.nickname == selected.nickname && it.text == text && it.parentId == parentId }
        val message = retry ?: PrivateChapterComment(randomUuid(), selected.nickname, text, wallTimeMillis(), parentId)
        pending = message
        sending = true
        operate {
            try {
                thread = store.append(key, config, selected, message, displayed, retry = retry != null)
                finishPost(message)
            } finally { sending = false }
        }
    }

    private suspend fun load(selected: PrivateDiscussionSpace) {
        val current = store.read(key, config, selected)
        thread = current
        pending?.takeIf { it in current.rows }?.let(::finishPost)
    }

    private fun finishPost(message: PrivateChapterComment) {
        pending = null
        // A refresh may confirm an earlier send after the user has edited the draft.
        if (draft.trim() != message.text || parent?.id != message.parentId) return
        sentTo = message.parentId ?: message.id
        draft = ""
        parent = null
        composing = false
    }

    private fun operate(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = null
        scope.launch {
            try { action() }
            catch (cancel: CancellationException) { throw cancel }
            catch (failure: Exception) { error = failure.message ?: "讨论暂不可用，请重试。" }
            finally { busy = false }
        }
    }
}

@Composable
internal fun rememberPrivateChapterDiscussionState(key: PrivateChapterKey): PrivateChapterDiscussionState {
    val context = LocalMangaContext.current
    val store = remember(context) { PrivateChapterDiscussionStore(context) }
    val config by store.configuration.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val revision by store.connectionRevision.collectAsStateWithLifecycle()
    val state = remember(key, store, store.connectionKey(config), revision) {
        PrivateChapterDiscussionState(key, store, config, scope)
    }
    DisposableEffect(state) { onDispose { state.dispose() } }
    return state
}

@Composable
internal fun PrivateChapterDiscussionButton(backdrop: HazeState, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    LiquidGlassSurface(backdrop, modifier.size(48.dp), cornerRadius = 24.dp, trackPointer = true) {
        MotionIconButton(onClick = onOpen, modifier = Modifier.size(48.dp), tooltip = "本话私有讨论") {
            Icon(Icons.Outlined.Forum, "本话私有讨论", Modifier.size(22.dp))
        }
    }
}

/** Read witnesses and in-flight drafts are owned by the exact reader chapter, independent of panel visibility. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PrivateChapterDiscussion(chapterTitle: String, sourceName: String, state: PrivateChapterDiscussionState,
    background: Color, foreground: Color, onClose: () -> Unit, origin: androidx.compose.ui.geometry.Rect? = null) {
    val desktop = platformKind == PlatformKind.DESKTOP
    val muted = foreground.copy(alpha = if (desktop) .74f else .62f)
    val activeSpace = state.space
    var editing by remember(state) { mutableStateOf(false) }
    var room by remember(state, activeSpace) { mutableStateOf(activeSpace?.room.orEmpty()) }
    var nickname by remember(state, activeSpace) { mutableStateOf(activeSpace?.nickname.orEmpty()) }
    val position = key(state, activeSpace) { rememberLazyListState() }
    LaunchedEffect(state) {
        if (state.thread == null) state.refresh()
    }
    MotionBottomSheet(onDismissRequest = onClose, desktopWidth = 660.dp,
        modifier = Modifier.commentEntrance(origin, fromBottom = true),
        containerColor = background, contentColor = foreground) { dismiss ->
        val window = LocalMangaWindow.current
        val compactHeight = desktop && window.height < 500.dp * window.fontScale
        Column(Modifier.fillMaxWidth().fillMaxHeight(.86f).imePadding().padding(horizontal = if (desktop) 22.dp else 16.dp)) {
            Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("私有讨论", style = MaterialTheme.typography.titleMedium, color = foreground)
                    Text(listOfNotNull(chapterTitle, sourceName, activeSpace?.room).filter(String::isNotBlank).joinToString(" · "),
                        style = MaterialTheme.typography.labelMedium, color = muted,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                if (activeSpace != null && !editing) {
                    MotionIconButton(onClick = state::refresh, enabled = !state.busy, modifier = Modifier.size(44.dp), tooltip = "刷新本话讨论") {
                        Icon(Icons.Outlined.Refresh, "刷新本话讨论", Modifier.size(18.dp), tint = muted)
                    }
                    MotionIconButton(onClick = { editing = true }, enabled = !state.busy,
                        modifier = Modifier.size(44.dp), tooltip = "讨论区设置") {
                        Icon(Icons.Outlined.Settings, "讨论区设置", Modifier.size(18.dp), tint = muted)
                    }
                }
                MotionIconButton(onClick = dismiss, modifier = Modifier.size(44.dp), tooltip = "关闭讨论") {
                    Icon(Icons.Outlined.Close, "关闭讨论", Modifier.size(20.dp), tint = muted)
                }
            }
            if (!state.canConnect || activeSpace == null || editing) {
                val setup = rememberLazyListState()
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    LazyColumn(Modifier.fillMaxSize(), state = setup, verticalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(top = 8.dp, end = if (desktop) 12.dp else 0.dp, bottom = 16.dp)) {
                        if (!state.canConnect) item {
                            Text("在设置的 WebDAV 阅读备份中保存你有权限使用的 HTTPS 服务器、账号和密码，再连接讨论区。",
                                style = MaterialTheme.typography.bodySmall, color = muted)
                        } else {
                            item {
                                Text("有目录权限、使用同一讨论区名的成员可以看到消息。显示昵称由各成员填写。",
                                    style = MaterialTheme.typography.bodySmall, color = muted)
                                Text(state.config.endpoint + " · " + state.config.remotePath.substringBeforeLast('/', "").ifBlank { "/" },
                                    Modifier.padding(top = 6.dp), style = MaterialTheme.typography.labelSmall, color = muted)
                            }
                            item { SourceAccountField("讨论区名", room, !state.busy, secret = false) { room = it.take(64) } }
                            item { SourceAccountField("昵称", nickname, !state.busy, secret = false) { nickname = it.take(32) } }
                            item {
                                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                                    if (activeSpace != null) MotionTextButton(onClick = { editing = false }, enabled = !state.busy) { Text("返回") }
                                    if (activeSpace != null) MotionTextButton(onClick = { state.leaveSpace(); editing = false }, enabled = !state.busy) {
                                        Text("断开")
                                    }
                                    MotionButton(onClick = { state.selectSpace(room, nickname) { editing = false } },
                                        enabled = !state.busy && room.isNotBlank() && nickname.isNotBlank()) { Text("连接讨论区") }
                                }
                            }
                        }
                        state.error?.let { issue -> item { Text(issue, style = MaterialTheme.typography.bodySmall, color = muted) } }
                        if (state.busy) item { QuietLoading("正在读取本话讨论…") }
                    }
                    if (desktop) DesktopVerticalScrollbar(setup, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
                }
            } else {
                val thread = state.thread
                val rows = thread?.rows.orEmpty()
                val replies = remember(rows) { rows.filter { it.parentId != null }.groupBy { it.parentId } }
                val roots = remember(rows) { rows.filter { it.parentId == null }.asReversed() }
                val arrival = rememberCommentArrival(state, roots.isNotEmpty())
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    LazyColumn(Modifier.fillMaxSize(), state = position,
                        contentPadding = PaddingValues(top = 4.dp, end = if (desktop) 12.dp else 0.dp, bottom = 12.dp)) {
                        if (thread == null && state.error == null) item("loading") { CommentListSkeleton(muted) }
                        if (thread != null && rows.isEmpty()) item("empty") {
                            Text("暂未读到本话消息。", Modifier.padding(vertical = 14.dp),
                                style = MaterialTheme.typography.bodySmall, color = muted)
                        }
                        itemsIndexed(roots, key = { _, row -> row.id }) { index, row ->
                            val children = replies[row.id].orEmpty()
                            val repliesHere = remember(children) { children.map { it.toReview() } }
                            CommunityDiscussionComment(state.subject, row.toReview(children.size),
                                loadReplies = { source, review, page ->
                                    ReviewPage(if (source.subjectId == state.subject.subjectId && page == 0 && review.id == row.id)
                                        repliesHere else emptyList())
                                },
                                inlineReplySnapshot = repliesHere, foreground = foreground, muted = muted,
                                comfortable = desktop, modifier = Modifier.commentEntry(index, arrival))
                            if (thread?.canPost == true) MotionTextButton(onClick = {
                                state.parent = row
                                state.composing = true
                            }, modifier = Modifier.padding(start = 36.dp), enabled = !state.busy) { Text("回复") }
                        }
                        if (compactHeight) item("editor") { DiscussionEditor(state, muted, foreground) }
                    }
                    if (desktop) DesktopVerticalScrollbar(position, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
                }
                LaunchedEffect(state, state.sentTo) {
                    val target = state.sentTo ?: return@LaunchedEffect
                    val index = roots.indexOfFirst { it.id == target }
                    if (index >= 0) position.requestScrollToItem(index)
                    state.consumeSentTarget()
                }
                LaunchedEffect(compactHeight, state.composing) {
                    if (compactHeight && state.composing) {
                        val notice = thread == null && state.busy || thread != null && rows.isEmpty()
                        position.scrollToItem(roots.size + if (notice) 1 else 0)
                    }
                }
                if (!compactHeight) DiscussionEditor(state, muted, foreground)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DiscussionEditor(state: PrivateChapterDiscussionState, muted: Color, foreground: Color) {
    val thread = state.thread
    val desktop = platformKind == PlatformKind.DESKTOP
    val canSend = thread?.canPost == true && !state.busy && state.draft.isNotBlank()
    Column(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        state.error?.let { issue ->
            Text(issue, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.bodySmall, color = muted)
        }
        if (thread?.canPost == false) Text("本话暂为只读。服务器需提供可核对的记录版本，且讨论需有剩余容量。",
            style = MaterialTheme.typography.bodySmall, color = muted)
        if (state.composing) {
            val target = state.parent
            val requester = remember { FocusRequester() }
            if (target != null) Row(Modifier.fillMaxWidth()
                .background(foreground.copy(alpha = .05f), RoundedCornerShape(10.dp)).padding(start = 10.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
                    Text("回复 ${target.nickname}", style = MaterialTheme.typography.labelMedium, color = foreground)
                    Text(target.text, style = MaterialTheme.typography.bodySmall, color = muted,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                MotionIconButton(onClick = { state.parent = null }, enabled = !state.busy, modifier = Modifier.size(44.dp),
                    tooltip = "改为本话评论") { Icon(Icons.Outlined.Close, "取消回复对象", Modifier.size(16.dp), tint = muted) }
            }
            val field = Modifier.fillMaxWidth().focusRequester(requester).onPreviewKeyEvent { event ->
                if (desktop && canSend && event.key == Key.Enter && event.isCtrlPressed && event.type == KeyEventType.KeyDown) {
                    state.send()
                    true
                } else false
            }
            Box(field) {
                SourceAccountField(if (target == null) "本话评论" else "回复 ${target.nickname}", state.draft,
                    !state.busy, secret = false, singleLine = false) { state.draft = it.take(PrivateChapterDiscussionStore.MAX_TEXT) }
            }
            LaunchedEffect(target?.id) { if (desktop && !state.busy) requester.requestFocus() }
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                val remaining = PrivateChapterDiscussionStore.MAX_TEXT - state.draft.length
                if (remaining <= 100 || desktop) Text(
                    if (remaining <= 100) "还可输入 ${remaining} 字" else "Ctrl+Enter 发送",
                    Modifier.align(Alignment.CenterVertically), style = MaterialTheme.typography.labelSmall, color = muted)

                MotionTextButton(onClick = {
                    if (state.draft.isBlank()) state.parent = null
                    state.composing = false
                }, enabled = !state.busy) { Text("收起") }
                MotionButton(onClick = state::send, enabled = canSend) {
                    Text(if (state.sending) "发送中…" else "发送", Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                }
            }
        } else if (thread?.canPost == true) {
            MotionTextButton(onClick = { state.composing = true }, enabled = !state.busy,
                modifier = Modifier.align(Alignment.End)) {
                Text(if (state.draft.isNotBlank()) state.parent?.let { "继续回复 ${it.nickname}" } ?: "继续编辑" else "写评论")
            }
        }
    }
}

private fun PrivateChapterComment.toReview(replyCount: Int? = null) = MangaReview(
    id = id, author = nickname, summary = text, url = "", kind = ReviewKind.CHAPTER,
    date = formatInstantMillis(time, "yyyy-MM-dd HH:mm:ss"), replyCount = replyCount,
)
