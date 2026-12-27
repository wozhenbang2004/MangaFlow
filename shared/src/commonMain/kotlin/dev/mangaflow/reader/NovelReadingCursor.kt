package dev.mangaflow.reader

import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.mangaflow.novel.NovelSaveIssue
import dev.mangaflow.novel.novelParagraphPosition
import dev.mangaflow.novel.paragraphPosition
import dev.mangaflow.ui.ReviewComparison
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.MotionTextButton
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.roundToInt

private data class NovelCursorValue(val block: Int, val offset: Int)
private class NovelReveal(
    val point: NovelCursorValue, val revision: Int, val follow: Boolean, val screenY: Int? = null,
    val sentenceEnd: Int? = null,
)

/** The paragraph being read can differ from the first lazy item, e.g. at the chapter end.
 * Only actual reading input and started utterances move the logical cursor. */
internal class NovelReadingCursor(block: Int, offset: Int) {
    private var point by mutableStateOf(NovelCursorValue(block, offset))
    private var reveal by mutableStateOf(if (offset > 0) NovelReveal(point, 0, false) else null)
    private var moved by mutableStateOf(false)
    var reviewing by mutableStateOf(false)
        private set
    private var reported: NovelCursorValue? = null
    private val layouts = mutableStateMapOf<Int, TextLayoutResult>()
    var headingHeight by mutableIntStateOf(0)
    val block get() = point.block
    val offset get() = point.offset

    fun measured(index: Int, layout: TextLayoutResult) { layouts[index] = layout }
    fun forget(index: Int) { layouts.remove(index) }
    fun layout(index: Int) = layouts[index]

    suspend fun linePosition(index: Int, offset: Int): Int? {
        val layout = layouts[index] ?: withTimeoutOrNull(1_500L) {
            snapshotFlow { layouts[index] }.filterNotNull().first()
        } ?: return null
        val line = layout.getLineForOffset(offset)
        return layout.getLineTop(line).roundToInt() + if (index == 0) headingHeight else 0
    }

    fun move(index: Int, offset: Int = 0, preview: Boolean = false, restoring: Boolean = false) {
        val next = NovelCursorValue(index, offset)
        reveal = null
        // Searching and locating an illustration are temporary. The original is flushed before
        // a trip. Only real input, an explicit position choice or a started sentence adopts it.
        when {
            restoring && reviewing -> reviewing = false
            preview -> if (next != point) reviewing = true
            reviewing || next != point -> {
                moved = true
                reviewing = false
            }
        }
        point = next
    }

    fun viewport(list: LazyListState, index: Int) {
        val layout = layouts[index]
        val y = list.firstVisibleItemScrollOffset - if (index == 0) headingHeight else 0
        val start = if (y <= 0 || layout == null || layout.lineCount <= 1) 0
            else layout.getLineStart(layout.getLineForVerticalPosition(y.toFloat()))
        move(index, start)
    }

    fun align(revision: Int, follow: Boolean = false, sentenceEnd: Int? = null) {
        if ((offset > 0 || follow) && reveal?.takeIf { it.revision == revision }?.screenY == null)
            reveal = NovelReveal(point, revision, follow, sentenceEnd = sentenceEnd)
    }

    // Keep the active line at the same screen ordinate across a font change.
    // An offset into a long paragraph must never be replaced by its first line.
    fun beforeReflow(list: LazyListState, revision: Int) {
        // A larger heading at the very start must not push the book off its opening edge.
        if (block == 0 && offset == 0 && !list.canScrollBackward) return
        val info = list.layoutInfo
        val item = info.visibleItemsInfo.firstOrNull { it.index == block }
        val layout = layouts[block]
        if (layout == null || item == null) {
            align(revision)
            return
        }
        val top = layout.getLineTop(layout.getLineForOffset(offset)).roundToInt() +
            if (block == 0) headingHeight else 0
        val y = item.offset + top - info.viewportStartOffset
        val visible = y in 0 until (info.viewportEndOffset - info.viewportStartOffset)
        reveal = NovelReveal(point, revision, follow = false, screenY = if (visible) y else info.beforeContentPadding)
    }

    fun report(send: (Int, Int, NovelSaveIssue?) -> Boolean, confirm: Boolean = false, retry: NovelSaveIssue? = null): Boolean {
        if (retry == null && (reviewing || !moved && !confirm || point == reported)) return false
        if (!send(block, offset, retry)) return false
        reported = point
        if (retry != null) reviewing = false
        return true
    }

    @Composable
    fun Observe(
        list: LazyListState, revision: () -> Int, eligible: Boolean, allowEntrySave: Boolean,
        onPosition: (Int, Int, NovelSaveIssue?) -> Boolean, margins: () -> Pair<Int, Int>, onPause: () -> Unit,
    ) {
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        val sender by rememberUpdatedState(onPosition)
        val clearance by rememberUpdatedState(margins)
        val pause by rememberUpdatedState(onPause)
        DisposableEffect(lifecycle, list) {
            val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_PAUSE) pause() }
            lifecycle.addObserver(observer)
            onDispose {
                lifecycle.removeObserver(observer)
                pause()
            }
        }
        LaunchedEffect(list, eligible) {
            if (!eligible) return@LaunchedEffect
            snapshotFlow {
                point.takeIf { list.layoutInfo.visibleItemsInfo.isNotEmpty() && !list.isScrollInProgress &&
                    !reviewing && (moved || allowEntrySave) }
            }.collectLatest { observed ->
                if (observed == null) return@collectLatest
                val initial = !moved
                // Match manga's foreground confirmation window. Exiting a preview
                // or receiving a chapter while backgrounded is not reading.
                delay(if (initial) 3_000L else 160L)
                if (observed == point && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
                    report(sender, confirm = initial)
            }
        }
        val pending = reveal
        LaunchedEffect(pending) {
            val request = pending ?: return@LaunchedEffect
            try {
                if (request.revision != revision()) return@LaunchedEffect
                val index = request.point.block
                if (request.screenY != null) {
                    // The old layout can still be registered during composition.
                    withFrameNanos { }
                    if (reveal !== request || request.revision != revision() || list.isScrollInProgress) return@LaunchedEffect
                    if (list.layoutInfo.visibleItemsInfo.none { it.index == index }) list.scrollToItem(index)
                }
                // Wait only for this text's own layout. Never retain offscreen paragraphs.
                val layout = withTimeoutOrNull(1_500L) {
                    snapshotFlow { layouts[index] }.filterNotNull().first()
                } ?: return@LaunchedEffect
                if (request.screenY == null) withFrameNanos { }
                if (reveal !== request || request.revision != revision() || list.isScrollInProgress) return@LaunchedEffect
                val current = layouts[index] ?: layout
                val line = current.getLineForOffset(request.point.offset)
                val dy = current.getLineTop(line).roundToInt() + if (index == 0) headingHeight else 0
                if (request.screenY != null) {
                    val view = list.layoutInfo
                    val item = view.visibleItemsInfo.firstOrNull { it.index == index }
                    if (item != null) {
                        val delta = item.offset + dy - view.viewportStartOffset - request.screenY
                        if (delta != 0) list.scrollBy(delta.toFloat())
                        return@LaunchedEffect
                    }
                }
                if (request.follow) {
                    val view = list.layoutInfo
                    val item = view.visibleItemsInfo.firstOrNull { it.index == index }
                    val last = request.sentenceEnd?.takeIf {
                        it > request.point.offset && it <= current.layoutInput.text.length
                    }
                        ?.let { current.getLineForOffset(it - 1) } ?: line
                    val height = (current.getLineBottom(last) - current.getLineTop(line)).roundToInt()
                    val (top, bottom) = clearance()
                    val visible = (view.viewportEndOffset - view.viewportStartOffset - top - bottom).coerceAtLeast(1)
                    // Lazy offsets are relative to content padding. The actual bars can
                    // be taller, or absent in immersive mode. Keep the entire utterance
                    // still when it fits, even if its paragraph spans many screens.
                    val y = item?.let { it.offset + dy - view.viewportStartOffset }
                    if (y != null && y >= top && y + height <= top + visible) return@LaunchedEffect
                    val breathingRoom = minOf((visible - height).coerceAtLeast(0), visible / 10)
                    list.scrollToItem(index, dy - view.viewportStartOffset - top - breathingRoom)
                    return@LaunchedEffect
                }
                list.scrollToItem(index, dy)
            } finally {
                if (reveal === request) reveal = null
            }
        }
    }
}

@Composable
internal fun NovelSavePanel(
    issue: NovelSaveIssue?, chapter: String, block: Int, offset: Int, length: Int, onRetry: (NovelSaveIssue) -> Unit,
    onDirectory: () -> Unit, onClose: () -> Unit, onUseSaved: ((NovelSaveIssue) -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    val changed = issue?.changed
    val saving = issue?.let { shown -> key(shown) { shown.saving.collectAsState().value } } == true
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(if (saving) "正在保存当前页面…" else issue?.message ?: "阅读进度已保存", Modifier.semantics { heading() },
            style = MaterialTheme.typography.titleMedium)
        if (issue != null && !saving) key(issue, block, offset) {
            val label = novelParagraphPosition(block, offset, length)
            if (changed != null) {
                val recent = changed.recent
                val saved = changed.chapter
                ReviewComparison(left = {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(when {
                            issue.otherVolume -> "最近阅读 · 其他卷"
                            recent != null && !issue.recentHere -> "最近阅读 · 同卷其他章"
                            else -> "最近阅读"
                        }, style = MaterialTheme.typography.labelLarge, color = colors.primary)
                        Text(recent?.let { it.chapter.title + " · " + it.paragraphPosition() } ?: "暂无续读记录",
                            style = MaterialTheme.typography.bodyMedium)
                        if (saved != recent) Text("本章 · " + (saved?.paragraphPosition() ?: "无记录"),
                            style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    }
                }, right = {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("本次阅读", style = MaterialTheme.typography.labelLarge, color = colors.primary)
                        Text("$chapter · $label", style = MaterialTheme.typography.bodyMedium)
                    }
                })
                val explanation = when {
                    issue.refusal != null -> issue.refusal + " 已保护原记录，请返回目录核对版本与章节。"
                    issue.storageFailure -> "请检查设备存储空间。重试保存会更新最近阅读与本章进度。"
                    recent == null && saved == null -> "记录已移除。保存当前页面会重新创建最近阅读与本章进度。"
                    onUseSaved == null && (issue.recentHere || saved != null) ->
                        "无法核实本章保存的段落，已暂停自动保存。保存当前页面会更新最近阅读与本章进度。"
                    else -> "自动保存已暂停。保存当前页面会更新最近阅读与本章进度。"
                }
                Text(explanation, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                if (onUseSaved != null) {
                    MotionButton(onClick = { onUseSaved(issue) }, modifier = Modifier.fillMaxWidth()) {
                        Text(if (issue.recentHere) "跳到最近阅读位置" else "跳到本章已存位置")
                    }
                    Text("只在本章定位，继续阅读后才更新进度。", color = colors.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall)
                }
            } else {
                Text("$chapter · $label", style = MaterialTheme.typography.bodyMedium)
                Text("自动保存已暂停，请检查设备存储空间后重试。", color = colors.onSurfaceVariant)
            }
            if (changed == null) MotionButton(onClick = { onRetry(issue) }, modifier = Modifier.fillMaxWidth()) {
                Text("重试保存")
            } else if (issue.refusal == null) MotionTextButton(onClick = { onRetry(issue) }, modifier = Modifier.fillMaxWidth()) {
                Text(if (issue.storageFailure) "重试保存当前页面" else "保存当前页面")
            }
            if (changed != null) MotionTextButton(onClick = { if (!issue.saving.value) onDirectory() },
                modifier = Modifier.fillMaxWidth()) {
                Text("保留现有记录，返回目录")
            }
        }
        MotionTextButton(onClick = onClose, modifier = Modifier.fillMaxWidth()) { Text("关闭") }
    }
}
