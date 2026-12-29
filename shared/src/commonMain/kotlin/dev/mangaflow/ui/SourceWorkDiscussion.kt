package dev.mangaflow.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.data.Manga
import dev.mangaflow.data.MangaReview
import dev.mangaflow.data.ReviewPage
import dev.mangaflow.data.ReviewSource
import dev.mangaflow.data.ReviewStatus
import dev.mangaflow.data.SourceFailureKind
import dev.mangaflow.data.SourceStage
import dev.mangaflow.data.UnifiedMangaRepository
import dev.mangaflow.data.sourceFailureSummary
import dev.mangaflow.data.sources.BodySourceInfo
import dev.mangaflow.data.sources.SourceComment
import dev.mangaflow.ui.motion.MotionTabTreatment
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.motion.motionInputGate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

internal data class SourceCommentWork(val manga: Manga, val source: BodySourceInfo, val pagedReplies: Boolean)

private data class WorkCommentIdentity(val manga: String, val source: String, val revision: String, val account: Int)

private class WorkDiscussionLane {
    val position = LazyListState()
    var session: String? = null
    var rows by mutableStateOf<List<SourceComment>>(emptyList())
    var nextPage by mutableStateOf<Int?>(null)
    var initialized by mutableStateOf(false)
    var loading by mutableStateOf(false)
    var failure by mutableStateOf<Pair<Int, String>?>(null)
    var needsAccount by mutableStateOf(false)
    var request: Job? = null

    fun cancel() {
        request?.cancel()
        request = null
        loading = false
    }

    fun reset() {
        cancel()
        rows = emptyList()
        nextPage = null
        initialized = false
        failure = null
        needsAccount = false
    }
}

@Composable
internal fun SourceCapabilityComments(
    repository: UnifiedMangaRepository,
    works: List<SourceCommentWork>,
    modifier: Modifier,
    bottomPadding: Dp,
    active: Boolean,
    accountRevision: Int,
    onAccount: (String) -> Unit,
) {
    if (works.isEmpty()) return
    var selected by rememberSaveable(works.first().manga.id) { mutableStateOf(works.first().manga.id) }
    var selectedProvider by rememberSaveable(works.first().manga.id) { mutableStateOf(works.first().source.id) }
    val work = works.firstOrNull { it.manga.id == selected && it.source.id == selectedProvider } ?: works.first()
    val manga = work.manga
    val provider = work.source
    val identity = WorkCommentIdentity(manga.id, provider.id, provider.revision, accountRevision)
    val lanes = remember(accountRevision) { mutableMapOf<WorkCommentIdentity, WorkDiscussionLane>() }
    val lane = remember(lanes, identity) { lanes.getOrPut(identity, ::WorkDiscussionLane) }
    val scope = rememberCoroutineScope()
    val colors = MaterialTheme.colorScheme

    fun load(page: Int) {
        if (!active || lane.loading) return
        lane.loading = true
        lane.failure = null
        lane.needsAccount = false
        lane.request = scope.launch {
            try {
                val owner = repository.sourceProbeIdentity(provider.id)
                if (lane.session != owner) {
                    lane.session = owner
                    lane.rows = emptyList()
                    lane.nextPage = null
                    lane.initialized = false
                    if (page != 0) {
                        lane.failure = 0 to "账号已变化，请重新读取作品评论。"
                        return@launch
                    }
                }
                val result = repository.sourceComments(provider.id, manga.id, page)
                currentCoroutineContext().ensureActive()
                if (repository.sourceProbeIdentity(provider.id) != owner || lane.session != owner) {
                    lane.rows = emptyList()
                    lane.nextPage = null
                    lane.initialized = false
                    lane.failure = 0 to "账号已变化，请重新读取作品评论。"
                    return@launch
                }
                lane.rows = (if (page == 0) result.items else lane.rows + result.items)
                    .filter { it.id.isNotBlank() }.distinctBy { it.id }
                lane.initialized = true
                lane.nextPage = (page + 1).takeIf { result.hasMore }
            } catch (cancel: CancellationException) { throw cancel }
            catch (failure: Exception) {
                val summary = sourceFailureSummary(SourceStage.COMMENTS, failure)
                lane.failure = page to summary.message
                lane.needsAccount = summary.kind == SourceFailureKind.LOGIN
            } finally {
                if (currentCoroutineContext().isActive) lane.loading = false
            }
        }
    }

    DisposableEffect(lane, active) { onDispose { lane.cancel() } }
    LaunchedEffect(lane, active) {
        if (!active) return@LaunchedEffect
        val session = try { repository.sourceProbeIdentity(provider.id) }
        catch (failure: Exception) {
            if (failure is CancellationException) throw failure
            lane.reset()
            lane.failure = 0 to "评论来源暂不可用，请重试。"
            return@LaunchedEffect
        }
        if (lane.session != session) {
            lane.reset()
            lane.session = session
        }
        if (!lane.initialized && lane.failure == null) load(0)
    }
    val nearEnd by remember(lane) {
        derivedStateOf {
            val layout = lane.position.layoutInfo
            layout.totalItemsCount > 0 &&
                (layout.visibleItemsInfo.lastOrNull()?.index ?: -1) >= layout.totalItemsCount - 4
        }
    }
    // Re-arm on real new rows, never spin through a source repeating the same page.
    LaunchedEffect(lane, active, nearEnd, lane.rows.size) {
        if (active && nearEnd && lane.rows.isNotEmpty() && !lane.loading && lane.failure == null)
            lane.nextPage?.let { load(it) }
    }
    Column(modifier.motionInputGate(active)) {
        val desktop = platformKind == PlatformKind.DESKTOP
        if (works.size > 1) androidx.compose.runtime.key(works.map { it.source.id to it.manga.id }) {
            val labels = works.map { candidate ->
                if (works.count { it.source.id == candidate.source.id } == 1) candidate.source.name
                else "${candidate.source.name} · ${candidate.manga.title}"
            }
            FittedChoiceTabs(labels = labels, selected = works.indexOf(work), enabled = active,
                choose = { index -> if (active) {
                    selected = works[index].manga.id
                    selectedProvider = works[index].source.id
                } },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                treatment = MotionTabTreatment.Underline)
        }
        val source = remember(work, lane.session) {
            ReviewSource(provider.id, provider.name, ReviewStatus.READY, "", subjectId = manga.id,
                supportsReplies = true)
        }
        val arrival = rememberCommentArrival(identity, lane.rows.isNotEmpty())
        Box(Modifier.weight(1f).fillMaxWidth()) {
            LazyColumn(Modifier.fillMaxSize(), state = lane.position, userScrollEnabled = active,
                contentPadding = PaddingValues(start = 16.dp, end = if (desktop) 28.dp else 16.dp,
                    top = 6.dp, bottom = bottomPadding + 16.dp)) {
                if (lane.rows.isEmpty() && (lane.loading || !lane.initialized && lane.failure == null))
                    item(key = "work-comments-loading") { CommentListSkeleton() }
                if (lane.initialized && lane.rows.isEmpty() && !lane.loading && lane.failure == null)
                    item(key = "work-comments-empty") { Text("暂无作品评论", style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant) }
                itemsIndexed(lane.rows, key = { _, row -> "comment:${provider.id}:${manga.id}:${row.id}" }) { index, row ->
                    val owner = lane.session
                    val pagedReplies = work.pagedReplies && row.inlineReplies.isEmpty()
                    key(identity, owner) {
                        CommunityDiscussionComment(source, row.toReview(work.pagedReplies), loadReplies = { subject, review, page ->
                            if (owner == null || lane.session != owner || subject.id != provider.id ||
                                subject.subjectId != manga.id || repository.sourceProbeIdentity(provider.id) != owner ||
                                (!pagedReplies && review.id != row.id)) {
                                ReviewPage(emptyList(), error = "站点账号已变化，请重新打开评论。")
                            } else if (row.inlineReplies.isNotEmpty()) {
                                ReviewPage(if (page == 0) row.inlineReplies.filter { it.id.isNotBlank() }.map { it.toReview() } else emptyList())
                            } else if (pagedReplies) {
                                try {
                                    val result = repository.sourceCommentReplies(provider.id, manga.id, review.id, page)
                                    currentCoroutineContext().ensureActive()
                                    if (lane.session != owner || repository.sourceProbeIdentity(provider.id) != owner)
                                        ReviewPage(emptyList(), error = "站点账号已变化，请重新打开评论。")
                                    else ReviewPage(result.items.filter { it.id.isNotBlank() }.map { it.toReview(pagedReplies = true) },
                                        nextPage = (page + 1).takeIf { result.hasMore })
                                } catch (cancel: CancellationException) { throw cancel }
                                catch (error: Exception) {
                                    ReviewPage(emptyList(), error = sourceFailureSummary(SourceStage.COMMENTS, error).message)
                                }
                            } else ReviewPage(emptyList())
                        }, foreground = colors.onSurface, muted = colors.onSurfaceVariant, comfortable = true,
                            modifier = Modifier.commentEntry(index, arrival),
                            previewCopyWorkReplies = pagedReplies, copyReplyIdIsValid = { it.isNotBlank() })
                    }
                }
                lane.failure?.let { (failedPage, message) -> item(key = "work-comments-error") {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(message, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant)
                        MotionTextButton(onClick = { if (lane.needsAccount) onAccount(provider.id) else load(failedPage) },
                            enabled = active && !lane.loading) { Text(if (lane.needsAccount) "登录" else "重试") }
                    }
                } }
                lane.nextPage?.takeIf { lane.failure == null }?.let { page -> item(key = "work-comments-more") {
                    MotionTextButton(onClick = { load(page) }, enabled = active && !lane.loading,
                        modifier = Modifier.fillMaxWidth()) { Text(if (lane.loading) "正在读取…" else "更多评论") }
                } }
            }
            if (desktop && active) DesktopVerticalScrollbar(lane.position, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
        }
    }
}

private fun SourceComment.toReview(pagedReplies: Boolean = false) = MangaReview(
    id = id, author = author.ifBlank { "未署名" }, summary = content, url = "", date = time,
    replyCount = replyCount ?: inlineReplies.size.takeIf { it > 0 }, avatarUrl = avatar,
    upVotes = likes.takeIf { it > 0 }, canLoadReplies = pagedReplies,
)
