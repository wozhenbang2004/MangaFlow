package dev.mangaflow.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.mangaflow.data.Chapter
import dev.mangaflow.data.ChapterSemantics
import dev.mangaflow.data.Manga
import dev.mangaflow.net.DownloadNetworkTransport
import dev.mangaflow.net.readDownloadNetworkEnvironment
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.platform.sha256
import dev.mangaflow.platform.storage.preferences
import dev.mangaflow.storage.followChapter
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.motion.MotionSwap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private val followWrites = Mutex()

private fun followDigest(value: String) = sha256(value.encodeToByteArray()).joinToString("") {
    (it.toInt() and 255).toString(16).padStart(2, '0')
}

private data class FollowTip(val chapter: Chapter, val ordinal: Long, val lane: String, val nativeId: String) {
    val marker: String get() = "$ordinal:" + followDigest("${lane.length}:$lane:$nativeId")
}

/** Only a unique, numbered episode in the selected provider's own serial can move the marker. */
private fun followTip(manga: Manga, chapter: Chapter): FollowTip? {
    val exact = followChapter(manga, chapter) ?: return null
    val meaning = ChapterSemantics.parse(chapter) ?: return null
    if (meaning.system != "chapter" || meaning.part.isNotEmpty()) return null
    val ordinal = meaning.normalized.toLongOrNull() ?: return null
    val lane = meaning.branch
    return FollowTip(chapter, ordinal, lane, exact.id)
}

@Composable
internal fun DownloadFollowControl(
    manga: Manga, chapters: List<Chapter>, adultProfile: Boolean, visible: Boolean, ready: Boolean,
    onFollow: (Manga, Chapter, (Boolean) -> Unit) -> Unit,
) {
    if (manga.sourceId == "local" || manga.id.isBlank()) return
    val context = LocalMangaContext.current
    key(context, manga.id, manga.sourceId, adultProfile) {
        val id = remember { followDigest("$adultProfile:${manga.sourceId}:${manga.id}") }
        val scope = rememberCoroutineScope()
        var loaded by remember { mutableStateOf(false) }
        var marker by remember { mutableStateOf<String?>(null) }
        var busy by remember { mutableStateOf(false) }
        var status by remember { mutableStateOf<String?>(null) }
        var refresh by remember { mutableIntStateOf(0) }
        var canRetry by remember(chapters, ready, marker) { mutableStateOf(false) }
        var choices by remember(chapters, ready, marker) { mutableStateOf(emptyList<FollowTip>()) }
        var chosen by remember(chapters, ready, marker) { mutableIntStateOf(0) }
        LaunchedEffect(Unit) {
            try {
                marker = withContext(Dispatchers.IO) { preferences(context, "manga_follows").getString(id) }
                loaded = true
            } catch (cancel: CancellationException) { throw cancel } catch (_: Exception) { status = "无法读取追更设置" }
        }
        suspend fun save(expected: String?, next: String?): Boolean {
            val saved = try {
                withContext(Dispatchers.IO) {
                    followWrites.withLock {
                        val prefs = preferences(context, "manga_follows")
                        if (prefs.getString(id) != expected) false
                        else if (next == null) prefs.edit().remove(id).commit()
                        else prefs.edit().putString(id, next).commit()
                    }
                }
            } catch (cancel: CancellationException) { throw cancel } catch (_: Exception) { false }
            if (saved) marker = next else {
                loaded = false
                status = "追更设置未保存，请重新打开详情"
            }
            return saved
        }
        val armed = marker != null
        val inspect = ready && loaded && (visible || armed)
        LaunchedEffect(inspect, chapters, marker, refresh) {
            if (!inspect) return@LaunchedEffect
            val expected = marker
            canRetry = false
            val pair = withContext(Dispatchers.Default) {
                // Retain one leader per serial; duplicates at the highest number need a manual choice.
                val leaders = linkedMapOf<String, FollowTip>()
                val tied = mutableSetOf<String>()
                val lastNumber = expected?.substringBefore(':')?.toLongOrNull()
                val anchors = mutableListOf<FollowTip>()
                for (row in chapters) {
                    ensureActive()
                    val tip = followTip(manga, row) ?: continue
                    if (tip.ordinal == lastNumber && tip.marker == expected) anchors += tip
                    val prior = leaders[tip.lane]
                    if (prior == null || prior.ordinal < tip.ordinal) {
                        leaders[tip.lane] = tip
                        tied.remove(tip.lane)
                    } else if (prior.ordinal == tip.ordinal) tied.add(tip.lane)
                }
                val anchor = anchors.singleOrNull()
                val available = leaders.values.filter {
                    it.lane !in tied && (expected == null || anchor?.lane == it.lane)
                }.sortedBy { it.lane.isNotEmpty() }
                anchor to available
            }
            val anchor = pair.first
            choices = pair.second
            val latest = choices.singleOrNull()
            if (expected == null) return@LaunchedEffect
            if (latest == null || anchor == null) {
                status = "目录或版本已变化，暂停自动加入"
                return@LaunchedEffect
            }
            if (latest.ordinal <= anchor.ordinal) {
                status = "打开详情时检查，只下载今后最新一话"
                return@LaunchedEffect
            }
            if (busy || marker != expected) return@LaunchedEffect
            busy = true
            try {
                val valid = withContext(Dispatchers.IO) { preferences(context, "manga_follows").getString(id) == expected }
                if (!valid) {
                    status = "追更设置已变化，请重新打开详情"
                    return@LaunchedEffect
                }
                if (platformKind == PlatformKind.ANDROID) {
                    val network = withContext(Dispatchers.IO) { readDownloadNetworkEnvironment(context) }
                    if (network.connected != true || network.transport != DownloadNetworkTransport.WIFI &&
                        network.transport != DownloadNetworkTransport.ETHERNET) {
                        status = "待追最新一话 · 请连接 Wi-Fi 或有线网络"
                        canRetry = true
                        return@LaunchedEffect
                    }
                }
                val queued = CompletableDeferred<Boolean>()
                onFollow(manga, latest.chapter) { queued.complete(it) }
                if (!queued.await()) {
                    status = "暂未加入，请检查网络或下载队列"
                    canRetry = true
                } else if (save(expected, latest.marker)) {
                    status = "已跟进 · ${latest.chapter.title}"
                }
            } catch (cancel: CancellationException) { throw cancel } catch (_: Exception) {
                status = "暂未加入，请稍后重试"
                canRetry = true
            }
            finally { busy = false }
        }
        if (visible) {
            val tip = choices.getOrNull(chosen)
            val rule = if (platformKind == PlatformKind.ANDROID) "Wi-Fi 或有线时加入，传输沿用下载设置"
                else "使用当前网络，传输沿用下载设置"
            val colors = MaterialTheme.colorScheme
            val branch = tip?.chapter?.group?.takeIf { it.isNotBlank() && it != "默认" }
            val title = (branch?.let { "$it · " } ?: "") + tip?.chapter?.title.orEmpty()
            val note = when {
                !loaded -> status ?: "读取偏好中…"
                !ready -> "等待完整目录"
                armed -> status ?: "打开详情时检查最新一话"
                tip == null -> status ?: "需明确的连载话号"
                else -> "开启后只追今后最新一话。$rule"
            }
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text(if (armed) "自动追更 · 已开启" else "自动追更",
                            color = if (armed) colors.primary else colors.onSurfaceVariant,
                            style = MaterialTheme.typography.labelMedium)
                        if (tip != null) MotionSwap(title, scaleContent = false) { text ->
                            Text(text, style = MaterialTheme.typography.labelLarge, maxLines = 1,
                                overflow = TextOverflow.Ellipsis)
                        }
                    }
                    if (!armed && choices.size > 1) MotionTextButton(enabled = !busy,
                        modifier = Modifier.heightIn(min = 48.dp), onClick = {
                            if (choices.size > 1) chosen = (chosen + 1) % choices.size
                        }) {
                        Text("换组\n${chosen + 1}/${choices.size}", style = MaterialTheme.typography.labelMedium)
                    }
                    if (canRetry && armed && ready) MotionTextButton(enabled = !busy,
                        modifier = Modifier.heightIn(min = 48.dp), onClick = { refresh++ }) { Text("重查") }
                    key(armed, tip?.nativeId) {
                        MotionTextButton(enabled = !busy && loaded && (armed || ready && tip != null),
                            modifier = Modifier.heightIn(min = 48.dp), onClick = {
                                if (busy || armed != (marker != null) || !armed && tip != choices.getOrNull(chosen))
                                    return@MotionTextButton
                                val before = marker
                                val next = if (before != null) null else tip?.marker ?: return@MotionTextButton
                                busy = true
                                scope.launch {
                                    try {
                                        if (save(before, next)) status = null
                                    } finally { busy = false }
                                }
                            }) { Text(if (busy) "处理中" else if (armed) "关闭" else "开启", maxLines = 1) }
                    }
                }
                Text(note, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
        }
    }
}
