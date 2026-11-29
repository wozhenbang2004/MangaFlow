package dev.mangaflow.galgame

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import dev.mangaflow.MangaApplicationServices
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.tracking.BangumiGameCollection
import dev.mangaflow.tracking.MangaTrackingProvider
import dev.mangaflow.tracking.MangaTrackingStatus
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.MotionTextButton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

private val bangumiGameStatuses = linkedMapOf(
    MangaTrackingStatus.PLANNING to "想玩",
    MangaTrackingStatus.READING to "在玩",
    MangaTrackingStatus.COMPLETED to "玩过",
    MangaTrackingStatus.PAUSED to "搁置",
    MangaTrackingStatus.DROPPED to "抛弃",
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GalTrackingControls(game: GalGame, library: GalGameLibrary, enabled: Boolean) {
    val subjectId = game.bangumiId?.takeIf { it > 0 } ?: return
    val context = LocalMangaContext.current
    val tracking = remember(context) { MangaApplicationServices.get(context).mangaTracking }
    val accounts by tracking.state.collectAsState()
    val account = accounts.accounts[MangaTrackingProvider.BANGUMI]
    val currentAccount by rememberUpdatedState(account)
    val currentEnabled by rememberUpdatedState(enabled)
    val work = game.id to subjectId
    val currentWork by rememberUpdatedState(work)
    val scope = rememberCoroutineScope()
    var expanded by remember(game.id, subjectId) { mutableStateOf(false) }
    var remote by remember(game.id, subjectId, account) { mutableStateOf<BangumiGameCollection?>(null) }
    var selected by remember(game.id, subjectId, account) { mutableStateOf<MangaTrackingStatus?>(null) }
    var busy by remember(game.id, subjectId, account) { mutableStateOf(false) }
    var statusMenu by remember(game.id, subjectId, account) { mutableStateOf(false) }
    var problem by remember(game.id, subjectId, account) { mutableStateOf<String?>(null) }

    fun checkBinding() {
        check(currentEnabled && currentWork == work && currentAccount == account && library.items.orEmpty().any {
            it.id == game.id && it.bangumiId == subjectId
        }) { "游戏关联或账号已变化，请重新读取。" }
    }

    fun runAction(writing: Boolean, action: suspend () -> BangumiGameCollection) {
        if (!enabled || busy || account == null) return
        busy = true
        problem = null
        scope.launch {
            try {
                checkBinding()
                val result = withTimeoutOrNull(20_000L) { action() } ?: error(
                    if (writing) "更新请求超时，请先重新读取 Bangumi 状态。" else "Bangumi 状态读取超时，请稍后重试。",
                )
                checkBinding()
                check(result.id == subjectId && result.ownerId == account.ownerId) { "Bangumi 返回了其他账号或游戏的状态。" }
                remote = result
                selected = result.status
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                remote = null
                selected = null
                problem = failure.message?.take(160) ?: "Bangumi 暂时无法读取，请稍后重试。"
            } finally {
                busy = false
            }
        }
    }

    HorizontalDivider()
    MotionTextButton(onClick = { expanded = !expanded }, enabled = enabled && !busy) {
        Text("Bangumi 游玩状态")
    }
    if (!expanded) return
    if (account == null) {
        Text(if (accounts.ready) "在漫画同步中连接 Bangumi 账号，即可读写这部游戏的收藏状态。" else "正在读取账号配置。",
            style = MaterialTheme.typography.bodySmall)
        return
    }

    val receipt = remote
    Text(listOfNotNull(account.displayName.takeIf(String::isNotBlank), "本机 · ${game.playStatus.title}").joinToString("  ·  "),
        style = MaterialTheme.typography.bodySmall)
    if (receipt != null) {
        val label = receipt.status?.let(bangumiGameStatuses::get) ?: "未收藏"
        val visibility = when {
            receipt.status == null -> ""
            receipt.isPrivate -> " · 私有"
            else -> " · 公开"
        }
        Text("${receipt.title} · $label$visibility", style = MaterialTheme.typography.bodyMedium)
    }
    if (busy) Text("正在与 Bangumi 核对…", style = MaterialTheme.typography.bodySmall)
    problem?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        MotionTextButton(onClick = { runAction(writing = false) { tracking.repository.readBangumiGame(subjectId) } },
            enabled = enabled && !busy) { Text(if (receipt == null) "读取状态" else "重新读取") }
        if (receipt != null) {
            Box {
                MotionTextButton(onClick = { statusMenu = true }, enabled = enabled && !busy) {
                    Text(selected?.let(bangumiGameStatuses::get) ?: "选择状态")
                }
                DropdownMenu(expanded = statusMenu && enabled && !busy, onDismissRequest = { statusMenu = false }) {
                    bangumiGameStatuses.forEach { (status, title) ->
                        DropdownMenuItem(text = { Text(title) }, onClick = { selected = status; statusMenu = false })
                    }
                }
            }
            val desired = selected
            MotionButton(onClick = {
                if (desired != null) runAction(writing = true) {
                    tracking.repository.writeBangumiGame(receipt, desired, beforeMutation = ::checkBinding)
                }
            }, enabled = enabled && !busy && desired != null && desired != receipt.status) {
                Text("写入 Bangumi")
            }
        }
    }
    if (receipt != null && receipt.status == null) Text("新增收藏默认设为私有。", style = MaterialTheme.typography.bodySmall)
}
