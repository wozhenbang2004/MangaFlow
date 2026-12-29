package dev.mangaflow.novel

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import dev.mangaflow.ui.searchMatchText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.mangaflow.account.AccountProfile
import dev.mangaflow.account.CloudPage
import dev.mangaflow.account.CopyAccountRepository
import dev.mangaflow.account.CopySessionAccess
import dev.mangaflow.data.MangaReview
import dev.mangaflow.data.ReviewPage
import dev.mangaflow.data.ReviewSource
import dev.mangaflow.data.ReviewStatus
import dev.mangaflow.experience.ExperiencePolicyStore
import dev.mangaflow.net.DownloadRoutingStore
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.platform.monotonicTimeMillis
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.ui.AccountReviewList
import dev.mangaflow.ui.CatalogueKeywordField
import dev.mangaflow.ui.FittedChoiceTabs
import dev.mangaflow.ui.browseTitleStyle
import dev.mangaflow.ui.mangaCoverCard
import dev.mangaflow.ui.rememberReadingMatches
import dev.mangaflow.ui.readingTerms
import dev.mangaflow.ui.CommentListSkeleton
import dev.mangaflow.ui.CommunityDiscussionComment
import dev.mangaflow.ui.LocalMangaWindow
import dev.mangaflow.ui.QuietLoading
import dev.mangaflow.ui.SourceAccountField
import dev.mangaflow.ui.motion.MotionBottomSheet
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.MotionTabTreatment
import dev.mangaflow.ui.motion.MotionTextButton
import kotlinx.atomicfu.atomic
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun NovelCopyDiscussionSheet(book: NovelBook, account: CopyAccountRepository, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    val context = LocalMangaContext.current
    val community = remember(context) { NovelCopyCommunity(policy = ExperiencePolicyStore.get(context)) }
    val lifetime = remember(book.key, book.remoteUuid, account) { PanelLifetime() }
    val pages = remember(lifetime) { PanelPages<NovelComment>(NovelComment::id) }
    val profile by account.profile.collectAsStateWithLifecycle()
    val access by account.access.collectAsStateWithLifecycle()
    val observedVersion = account.sessionVersion
    var composer by remember(lifetime) { mutableStateOf<CommentComposer?>(null) }
    var draft by remember(lifetime) { mutableStateOf("") }
    var postJob by remember(lifetime) { mutableStateOf<Job?>(null) }
    var posting by remember(lifetime) { mutableStateOf(false) }
    var feedback by remember(lifetime) { mutableStateOf<String?>(null) }
    var postError by remember(lifetime) { mutableStateOf<String?>(null) }
    val changedReplies = remember(lifetime) { mutableStateMapOf<String, Int>() }
    val commentsList = key(lifetime) { rememberLazyListState() }
    val subject = remember(book.key, book.remoteUuid, book.url) {
        ReviewSource("copy", "拷贝", ReviewStatus.READY, book.url, subjectId = book.remoteUuid, supportsReplies = true)
    }
    fun load(refresh: Boolean = false) {
        pages.load(scope, refresh, lifetime::isOpen, "暂时无法读取小说评论。") { page ->
            val result = withContext(Dispatchers.IO) { community.comments(book, page) }
            CloudPage(result.items, result.hasMore)
        }
    }
    LaunchedEffect(lifetime) { load() }
    val nearEnd by remember(commentsList) {
        derivedStateOf {
            val info = commentsList.layoutInfo
            info.totalItemsCount > 0 &&
                (info.visibleItemsInfo.lastOrNull()?.index ?: -1) >= info.totalItemsCount - 4
        }
    }
    LaunchedEffect(lifetime, nearEnd, pages.items.size, composer) {
        if (nearEnd && composer == null && pages.loaded && !pages.busy && pages.hasMore && pages.error == null)
            load()
    }
    LaunchedEffect(lifetime, profile?.username, observedVersion) {
        if (composer?.owner?.isCurrent(account) == false) {
            composer = null
            draft = ""
            postJob?.cancel()
            postError = null
            feedback = "拷贝账号已切换，请重新编辑。"
        }
    }
    DisposableEffect(lifetime) { onDispose { lifetime.close(); pages.cancel(); postJob?.cancel() } }

    fun edit(reply: NovelComment?) {
        if (!lifetime.isOpen() || posting) return
        if (account.access.value == CopySessionAccess.REJECTED) {
            feedback = CopySessionAccess.REJECTED.detail
            return
        }
        val user = account.profile.value ?: return
        val owner = PanelAccount(user.username, account.sessionVersion)
        if (!owner.isCurrent(account)) return
        if (composer?.owner != owner || composer?.reply?.id != reply?.id) draft = ""
        composer = CommentComposer(owner, user.displayName(), reply)
        feedback = null
        postError = null
    }

    fun send() {
        val editor = composer ?: return
        val text = draft.trim()
        if (!lifetime.isOpen() || posting || text.length > 400 || copyNovelCommentLength(text) !in 3..200) return
        if (!editor.owner.isCurrent(account)) {
            composer = null
            draft = ""
            postError = null
            feedback = "拷贝账号已切换，请重新编辑。"
            return
        }
        if (account.access.value == CopySessionAccess.REJECTED) {
            postError = CopySessionAccess.REJECTED.detail
            return
        }
        posting = true
        feedback = null
        postError = null
        postJob = scope.launch {
            try {
                account.postNovelComment(book.remoteUuid, text, editor.reply?.id) {
                    currentCoroutineContext().ensureActive()
                    if (!lifetime.isOpen() || !editor.owner.isCurrent(account)) throw CancellationException()
                    check(account.access.value != CopySessionAccess.REJECTED)
                }
                currentCoroutineContext().ensureActive()
                if (!lifetime.isOpen() || !editor.owner.isCurrent(account) || composer != editor) return@launch
                composer = null
                draft = ""
                feedback = if (editor.reply == null) "评论已发表" else "回复已发表"
                editor.reply?.let { reply ->
                    changedReplies[reply.id] = (changedReplies[reply.id] ?: 0) + 1
                }
                load(refresh = true)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (failure: Exception) {
                if (lifetime.isOpen() && editor.owner.isCurrent(account) && composer == editor)
                    postError = account.access.value.takeIf { it.needsAttention }?.detail
                        ?: failure.novelMessage("发表失败，请核对来源状态。")
            } finally {
                if (lifetime.isOpen()) posting = false
            }
        }
    }

    fun stop() {
        lifetime.close()
        pages.cancel()
        postJob?.cancel()
    }
    MotionBottomSheet(onDismissRequest = { stop(); onDismiss() }, desktopWidth = 732.dp) { dismiss ->
        val colors = MaterialTheme.colorScheme
        val desktop = platformKind == PlatformKind.DESKTOP
        // Keep the active text field mounted when the IME opens. A tall draft scrolls independently.
        val short = LocalMangaWindow.current.height < 490.dp * LocalDensity.current.fontScale
        Column(Modifier.fillMaxWidth().fillMaxHeight(.86f).imePadding()
            .padding(horizontal = if (desktop) 22.dp else 16.dp)) {
            val waiting = rememberNovelRetryTime(pages.retryAt)
            NovelPanelHeading("小说评论", waiting?.let { "$it 后可重试" } ?: book.title, pages.busy,
                if (waiting == null) ({ load(refresh = true) }) else null) { stop(); dismiss() }
            val editor: @Composable () -> Unit = {
                val rejected = access == CopySessionAccess.REJECTED
                CopyDiscussionComposer(profile, composer, draft, posting, rejected,
                    if (rejected) access.detail else feedback, if (rejected) null else postError,
                    onEdit = { edit(null) }, onChange = { draft = it }, onSend = ::send,
                    onCancel = { composer = null; draft = ""; postError = null })
            }
            AccountReviewList(Modifier.weight(1f).fillMaxWidth(), state = commentsList,
                contentPadding = PaddingValues(bottom = 10.dp)) {
                if (short && composer != null) item("comment:editor") { editor() }
                items(pages.items, key = { "comment-" + it.id }) { comment ->
                    val revision = changedReplies[comment.id]
                    key(lifetime, revision) {
                        CommunityDiscussionComment(
                            source = subject,
                            review = comment.asReview(book),
                            loadReplies = { _, review, page ->
                                if (!lifetime.isOpen()) throw CancellationException()
                                val reply = withContext(Dispatchers.IO) { community.comments(book, page, review.id) }
                                currentCoroutineContext().ensureActive()
                                if (!lifetime.isOpen()) throw CancellationException()
                                ReviewPage(reply.items.map { it.asReview(book) }, nextPage = if (reply.hasMore) page + 1 else null)
                            },
                            foreground = colors.onSurface,
                            muted = colors.onSurfaceVariant,
                            comfortable = desktop,
                            previewCopyWorkReplies = true,
                            copyReplyIdIsValid = ::isCopyNovelCommentId,
                        )
                    }
                    if (profile != null && access != CopySessionAccess.REJECTED)
                        MotionTextButton(onClick = { edit(comment) }, enabled = !posting,
                            modifier = Modifier.padding(start = if (desktop) 44.dp else 36.dp)) { Text("回复") }
                    Spacer(Modifier.height(4.dp))
                }
                if (pages.items.isEmpty() && !pages.loaded && pages.error == null)
                    item("comment:loading") { CommentListSkeleton() }
                else pagination(pages, "正在读取小说评论…", "暂无评论", waiting) { load() }
            }
            if (!short || composer == null) {
                Column(Modifier.fillMaxWidth().heightIn(max = LocalMangaWindow.current.height * .48f)
                    .verticalScroll(rememberScrollState())) { editor() }
            }
            LaunchedEffect(short, composer) {
                if (short && composer != null) commentsList.scrollToItem(0)
            }
        }
    }
}

/** Only the route to a book retains a private cloud list. Store plain offsets,
 * not a LazyListState with obsolete item providers or a saveable owner. */
internal class NovelCloudViewport {
    var query by mutableStateOf("")
    val focus = NovelReturnTarget()
    var base = 0 to 0
    var search = 0 to 0
    var term = ""
}

@Composable
internal fun rememberCloudList(view: NovelCloudViewport): LazyListState {
    val query = view.query.trim()
    val list = remember(view, query) {
        val position = when {
            query.isEmpty() -> view.base
            query == view.term -> view.search
            else -> 0 to 0
        }
        LazyListState(position.first, position.second)
    }
    DisposableEffect(view, list) {
        onDispose {
            val position = list.firstVisibleItemIndex to list.firstVisibleItemScrollOffset
            if (query.isEmpty()) view.base = position
            else {
                view.term = query
                view.search = position
            }
        }
    }
    return list
}

internal class NovelCopyCloudVisit(private val route: String?) {
    fun currentRoute() = route != null && route == DownloadRoutingStore.sourceRevision("copy")
    val shelf = PanelPages<CopyNovelCloudEntry> { it.book.key to it.book.remoteUuid }
    val history = PanelPages<CopyNovelCloudEntry> { it.book.key to it.book.remoteUuid }
    val favorites = NovelCloudViewport()
    val recent = NovelCloudViewport()
    val tab = mutableStateOf(CloudTab.SHELF)
}

private fun CopyNovelCloudEntry.cloudKey() = "book-" + book.collectionRowKey()

@Composable
internal fun NovelCopyCloudSheet(
    account: CopyAccountRepository, expectedVersion: Long?, visit: NovelCopyCloudVisit, active: Boolean,
    onOpen: (NovelBook) -> Unit, onDismiss: () -> Unit,
) {
    val profile by account.profile.collectAsStateWithLifecycle()
    val access by account.access.collectAsStateWithLifecycle()
    var retired by remember(account, expectedVersion) { mutableStateOf(false) }
    val owner = profile?.let { PanelAccount(it.username, account.sessionVersion) }
        ?.takeIf { !retired && visit.currentRoute() && it.version == expectedVersion && it.isCurrent(account) &&
            access != CopySessionAccess.REJECTED }
    LaunchedEffect(owner) { if (owner == null) retired = true }
    val scope = rememberCoroutineScope()
    val lifetime = remember(account, owner, visit) { PanelLifetime() }
    val shelf = visit.shelf
    val history = visit.history
    var tab by visit.tab
    var opening by remember(lifetime) { mutableStateOf<NovelBook?>(null) }
    val shown = tab
    val pages = if (shown == CloudTab.SHELF) shelf else history
    val viewport = if (shown == CloudTab.SHELF) visit.favorites else visit.recent
    val query = viewport.query
    val terms = remember(query) { readingTerms(query) }
    val visible = rememberReadingMatches(pages.items, terms, keepPrevious = false) {
        it.book.searchFields("") + "\n" + it.readVolumeTitle
    }
    val visibleNow by rememberUpdatedState(active)
    fun current(): Boolean = visibleNow && shown == tab && lifetime.isOpen() && visit.currentRoute() &&
        owner?.isCurrent(account) == true &&
        account.access.value != CopySessionAccess.REJECTED
    fun load(refresh: Boolean = false) {
        if (!current()) return
        pages.load(scope, refresh, ::current, "拷贝云端记录暂时无法读取。") { page ->
            if (shown == CloudTab.SHELF) account.novelFavorites(page) else account.novelHistory(page)
        }
    }
    // The two tabs keep independent pages and positions, never two active reads.
    // Returning only finishes an interrupted first page. Failures and subsequent
    // pages still require the original explicit retry or load-more action.
    LaunchedEffect(lifetime, tab, active) {
        if (!active || tab != CloudTab.SHELF) shelf.cancel()
        if (!active || tab != CloudTab.HISTORY) history.cancel()
        if (active && !pages.loaded && pages.error == null) load()
    }
    DisposableEffect(lifetime) { onDispose { lifetime.close(); shelf.cancel(); history.cancel() } }

    MotionBottomSheet(onDismissRequest = {
        val selected = opening?.takeIf { book -> current() && pages.items.any { it.book === book } }
        lifetime.close()
        shelf.cancel()
        history.cancel()
        onDismiss()
        selected?.let(onOpen)
    }, desktopWidth = 736.dp) { dismiss ->
        val desktop = platformKind == PlatformKind.DESKTOP
        Column(Modifier.fillMaxWidth().fillMaxHeight(.83f).imePadding().padding(horizontal = if (desktop) 22.dp else 16.dp)) {
            val waiting = rememberNovelRetryTime(pages.retryAt)
            val caption = when {
                owner == null -> ""
                waiting != null -> "$waiting 后可重试"
                pages.invalidated -> "云收藏可能已变化，请刷新"
                pages.error != null && pages.items.isNotEmpty() -> "读取失败，保留上次结果"
                else -> profile?.displayName().orEmpty()
            }
            NovelPanelHeading("拷贝云书架", caption, pages.busy,
                if (owner != null && waiting == null) ({ load(refresh = true) }) else null, dismiss)
            if (owner == null) {
                CopyPanelHint(when {
                    access == CopySessionAccess.REJECTED -> access.detail
                    profile == null -> "请先在拷贝账号中登录。"
                    else -> "账号或线路已变化，请返回后重新打开云书架。"
                })
            } else {
                FittedChoiceTabs(CloudTab.entries.map(CloudTab::label), tab.ordinal, { tab = CloudTab.entries[it] },
                    active && opening == null, Modifier.widthIn(max = 320.dp).fillMaxWidth().align(Alignment.CenterHorizontally),
                    treatment = MotionTabTreatment.Underline)
                val scroll = rememberCloudList(viewport)
                val focus = rememberNovelReturnFocus(viewport.focus, active, visible != null) { target ->
                    if (visible != null && scroll.layoutInfo.visibleItemsInfo.none { it.key == target }) {
                        val index = visible.indexOfFirst { it.cloudKey() == target }
                        if (index >= 0) scroll.scrollToItem(index)
                    }
                }
                if (pages.items.size > 5 || query.isNotEmpty()) CatalogueKeywordField(query, { value ->
                    if (current() && opening == null) viewport.query = value
                }, "查找已加载的书名、作者或卷名", enabled = active && opening == null,
                    modifier = Modifier.padding(top = 6.dp))
                if (visible == null) QuietLoading("正在查找云端记录")
                else LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = scroll,
                    contentPadding = PaddingValues(top = 8.dp, bottom = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    if (visible.isEmpty() && pages.items.isNotEmpty()) item("no-match") {
                        MotionTextButton({ viewport.query = "" }) { Text("已加载的${tab.label}中没有匹配作品，清除查找") }
                    }
                    items(visible, key = { it.cloudKey() }) { entry ->
                        val position = if (entry.readVolumeId.isBlank()) ""
                            else entry.readVolumeTitle.takeIf(String::isNotBlank)?.let { "云端读到 $it" } ?: "有卷级阅读记录"
                        val key = entry.cloudKey()
                        NovelCloudBookRow(entry.book, position, query.trim(), focus.modifier(key),
                            active && visibleNovelRow(scroll, key)) {
                            if (current() && opening == null && pages.items.any { it === entry }) {
                                focus.launch(key)
                                opening = entry.book
                                dismiss()
                            }
                        }
                    }
                    pagination(pages, "正在读取${tab.label}…", "暂无${tab.label}", waiting) { load() }
                }
            }
        }
    }
}

@Composable
private fun CopyDiscussionComposer(account: AccountProfile?, composer: CommentComposer?, text: String, posting: Boolean, rejected: Boolean,
    feedback: String?, error: String?, onEdit: () -> Unit, onChange: (String) -> Unit, onSend: () -> Unit, onCancel: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)
        .background(colors.onSurface.copy(alpha = .045f), RoundedCornerShape(16.dp))
        .padding(horizontal = 12.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        feedback?.let { Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall) }
        if (account == null) {
            Text("连接拷贝账号后可以发表评论和回复。", color = colors.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall)
        } else if (composer == null) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(account.displayName(), Modifier.weight(1f), color = colors.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium)
                MotionTextButton(onClick = onEdit, enabled = !posting && !rejected) { Text("写评论") }
            }
        } else {
            val count = copyNovelCommentLength(text)
            val reply = composer.reply
            Text(if (reply == null) "以 ${composer.displayName} 发表评论" else "以 ${composer.displayName} 回复 ${reply.author}",
                color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall, maxLines = 2,
                overflow = TextOverflow.Ellipsis)
            if (reply != null && reply.text.isNotBlank()) Row(Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Spacer(Modifier.size(3.dp, 22.dp).background(colors.primary, RoundedCornerShape(50)))
                Text(reply.text, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            SourceAccountField(if (reply == null) "评论" else "回复", text, enabled = !posting, secret = false,
                singleLine = false) { value -> if (value.length <= 2_000) onChange(value) }
            error?.let { Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                color = colors.error, style = MaterialTheme.typography.bodySmall) }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                val hint = when {
                    count < 3 -> "至少输入 3 个字"
                    count > 200 -> "请删减 ${count - 200} 个字"
                    else -> "$count / 200"
                }
                Text(hint, Modifier.weight(1f), color = if (count > 200) colors.error else colors.onSurfaceVariant,
                    style = MaterialTheme.typography.labelSmall)
                MotionTextButton(onClick = onCancel, enabled = !posting) { Text("取消") }
                MotionButton(onClick = onSend, enabled = !posting && !rejected && count in 3..200) {
                    Text(if (posting) "发表中…" else if (reply == null) "发表" else "回复")
                }
            }
        }
    }
}

@Composable
internal fun NovelCloudBookRow(
    book: NovelBook, caption: String, highlight: String, modifier: Modifier, loadCover: Boolean, onOpen: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Row(modifier.fillMaxWidth().heightIn(min = 74.dp)
        .novelAction("查看《${book.title}》目录", onOpen)
        .padding(horizontal = 3.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(11.dp)) {
        NovelCover(book, Modifier.size(62.dp, 93.dp).mangaCoverCard(9.dp, 5.dp), miniature = true, load = loadCover)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(searchMatchText(book.title, highlight, colors.primary), color = colors.onSurface,
                style = browseTitleStyle(16.sp, 22.sp), maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (book.author.isNotBlank()) Text(searchMatchText(book.author, highlight, colors.primary), color = colors.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (caption.isNotBlank()) {
                Text(searchMatchText(caption, highlight, colors.primary), color = colors.primary, style = MaterialTheme.typography.labelMedium,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        Icon(Icons.Outlined.ChevronRight, null, Modifier.size(17.dp), tint = colors.onSurfaceVariant)
    }
}

private fun LazyListScope.pagination(
    pages: PanelPages<*>, loading: String, empty: String, waiting: String?, onLoad: () -> Unit,
) {
    val failure = pages.error
    when {
        pages.busy -> item("loading") { QuietLoading(loading) }
        failure != null -> item("error") {
            Column(Modifier.fillMaxWidth().padding(vertical = 9.dp)) {
                Text(failure, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                MotionTextButton(onClick = onLoad, enabled = waiting == null) {
                    Text(if (waiting != null) "$waiting 后可重试" else "重试")
                }
            }
        }
        pages.invalidated -> item("refresh") { MotionTextButton(onClick = onLoad) { Text("刷新云收藏") } }
        pages.loaded && pages.items.isEmpty() -> item("empty") { CopyPanelHint(empty) }
        pages.loaded && pages.hasMore -> item("more") {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                MotionTextButton(onClick = onLoad) { Text("加载更多") }
            }
        }
    }
}

@Composable
private fun CopyPanelHint(message: String) {
    Text(message, Modifier.padding(vertical = 13.dp), color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodySmall)
}

private fun NovelComment.asReview(book: NovelBook) = MangaReview(
    id, author, text, book.url, body = text, date = created, replyCount = replyCount,
    replyTo = parentAuthor, canLoadReplies = replyCount > 0,
)

private fun AccountProfile.displayName(): String =
    if (nickname.isBlank() || nickname == username) username else "$nickname · $username"

private data class CommentComposer(val owner: PanelAccount, val displayName: String, val reply: NovelComment?)
private data class PanelAccount(val username: String, val version: Long) {
    fun isCurrent(account: CopyAccountRepository): Boolean =
        account.ownsShelfDisplaySession(username, version)
}

internal enum class CloudTab(val label: String) { SHELF("云收藏"), HISTORY("云历史") }

private class PanelLifetime {
    private val alive = atomic(true)
    fun isOpen(): Boolean = alive.value
    fun close() { alive.value = false }
}

/** One retained list per subject or account tab. Replacement invalidates all earlier completions. */
internal class PanelPages<T>(private val identity: (T) -> Any) {
    var invalidated by mutableStateOf(false)
        private set
    fun invalidate() { if (loaded) invalidated = true }
    var items by mutableStateOf(emptyList<T>())
        private set
    var busy by mutableStateOf(false)
        private set
    var loaded by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var retryAt by mutableStateOf<Long?>(null)
        private set
    private var next: Int? = 0
    private var failed: Int? = null
    private var generation = 0
    private var request: Job? = null
    val hasMore: Boolean get() = next != null

    fun load(scope: CoroutineScope, refresh: Boolean, current: () -> Boolean, fallback: String, fetch: suspend (Int) -> CloudPage<T>) {
        if (!current() || busy && !refresh || retryAt?.let { it > monotonicTimeMillis() } == true) return
        val page = if (refresh || invalidated) 0 else failed ?: next ?: return
        val ticket = ++generation
        request?.cancel()
        busy = true
        error = null
        retryAt = null
        failed = null
        request = scope.launch {
            try {
                val result = novelReadResult { fetch(page) }.getOrThrow()
                currentCoroutineContext().ensureActive()
                if (ticket == generation && current()) {
                    items = (if (page == 0) result.items else items + result.items).distinctBy(identity)
                    next = if (result.hasMore) page + 1 else null
                    loaded = true
                    invalidated = false
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (failure: Exception) {
                if (ticket == generation && current()) {
                    error = failure.novelReadMessage(fallback)
                    retryAt = failure.novelRetryAt()
                    failed = page
                }
            } finally {
                if (ticket == generation) busy = false
            }
        }
    }

    fun cancel() {
        generation++
        request?.cancel()
        request = null
        busy = false
    }
}
