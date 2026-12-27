package dev.mangaflow.galgame

import androidx.compose.runtime.*
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.formatInstantMillis
import dev.mangaflow.platform.storage.deleteSecret
import dev.mangaflow.platform.storage.readSecret
import dev.mangaflow.platform.storage.writeSecret
import dev.mangaflow.platform.wallTimeMillis
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

private const val TOUCHGAL_SECRET = "galgame_touchgal_api_token_v1"
private val touchGalSession = MutableStateFlow(Any())
private val credentials = Mutex()
internal val touchGalSessionChanges: StateFlow<Any> get() = touchGalSession

internal enum class TouchGalState(val status: String, val detail: String) {
    LOADING("读取中", "正在读取本机授权…"),
    MISSING("未配置", "需要开发者 API Token。网页登录不能代替接口授权。"),
    UNREADABLE("读取失败", "暂时无法读取系统安全存储。请先重试，游戏库和存档不受影响。"),
    INVALID("格式异常", "已保存的内容无法用作 TouchGal Token，请核对后更换。"),
    STORED("已保存", "尚未验证。下次搜索或读取 TouchGal 作品时使用。"),
    ACCEPTED("最近可用", "上次请求成功。"),
    REJECTED("授权被拒", "TouchGal 拒绝了凭据（401）。已暂停请求，请核对 Token 或应用状态后重新保存。"),
    FORBIDDEN("访问受限", "TouchGal 拒绝了本次访问（403）。请检查应用权限或线路，稍后可重试原操作。"),
    LIMITED("请求受限", "来源限制了请求频率，请稍后重试原操作。"),
    UNAVAILABLE("服务异常", "来源暂时不可用，请稍后重试原操作。"),
    CONNECTION("连接异常", "请求未完成。请检查网络或线路后重试，已保存的授权保留。"),
    RESPONSE("响应异常", "来源未返回预期的资料，已保留本机授权。"),
    UNCERTAIN("写入待核对", "安全存储未确认本次修改，请核对本机授权后再使用。"),
}

// Only the last accepted business response for this credential revision lives in memory.
// No account identifier, request URL, title, query, response body or secret is stored here.
private class Report(val owner: Any, val order: Long, val state: TouchGalState, val at: Long = wallTimeMillis())
private var sequence = 0L
private val report = MutableStateFlow<Report?>(null)

private val TouchGalState.needsAttention: Boolean
    get() = when (this) {
        TouchGalState.LOADING, TouchGalState.MISSING, TouchGalState.STORED, TouchGalState.ACCEPTED -> false
        else -> true
    }

@Composable
internal fun rememberTouchGalNotice(): Boolean {
    val owner by touchGalSessionChanges.collectAsState()
    val last by report.collectAsState()
    return last?.takeIf { it.owner === owner }?.state?.needsAttention == true
}

internal fun touchGalAccessCurrent(owner: Any): Boolean {
    if (owner !== touchGalSession.value) return false
    return when (report.value?.takeIf { it.owner === owner }?.state) {
        TouchGalState.REJECTED, TouchGalState.UNCERTAIN, TouchGalState.UNREADABLE -> false
        else -> true
    }
}

internal class TouchGalAccount(
    internal val owner: Any, private val local: TouchGalState, private val state: TouchGalState,
    private val at: Long?, private val pause: GalRetryWindow?, internal val retry: () -> Unit,
) {
    val status get() = state.status
    val detail get() = if (at == null) state.detail else buildString {
        append(formatInstantMillis(at, "MM-dd HH:mm")).append(" · ").append(state.detail)
        if (!rejected && pause != null) append(" ").append(pause.label)
    }
    val needsAttention get() = state.needsAttention
    val configured get() = local == TouchGalState.STORED && !failed
    internal val saved get() = configured || local == TouchGalState.INVALID
    internal val reading get() = local == TouchGalState.LOADING
    internal val failed get() = local == TouchGalState.UNREADABLE || state == TouchGalState.UNREADABLE
    internal val rejected get() = state == TouchGalState.REJECTED || state == TouchGalState.UNCERTAIN
}

@Composable
internal fun rememberTouchGalAccount(): TouchGalAccount {
    val context = LocalMangaContext.current
    val revision by touchGalSessionChanges.collectAsState()
    val result by report.collectAsState()
    val owner = revision
    var retry by remember(context, owner) { mutableIntStateOf(0) }
    var local by remember(context, owner, retry) { mutableStateOf(TouchGalState.LOADING) }
    LaunchedEffect(context, owner, retry) {
        local = try {
            withContext(Dispatchers.IO) {
                credentials.withLock {
                    val token = readSecret(context, TOUCHGAL_SECRET)
                    if (owner === touchGalSession.value && report.value?.state == TouchGalState.UNREADABLE)
                        report.value = null
                    when (token) {
                        null -> TouchGalState.MISSING
                        else -> if (isGalTouchGalToken(token)) TouchGalState.STORED else TouchGalState.INVALID
                    }
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) { TouchGalState.UNREADABLE }
    }
    val last = result?.takeIf {
        it.owner === owner && (local == TouchGalState.STORED ||
            it.state == TouchGalState.UNCERTAIN && local == TouchGalState.MISSING)
    }
    val pause = if (last != null) rememberGalSourceLimits(owner)[GalSource.TOUCHGAL] else null
    return TouchGalAccount(owner, local, last?.state ?: local, last?.at, pause) { retry++ }
}

internal suspend fun hasGalTouchGalToken(context: PlatformContext): Boolean = withContext(Dispatchers.IO) {
    credentials.withLock { readSecret(context, TOUCHGAL_SECRET)?.let(::isGalTouchGalToken) == true }
}

// One conditional write for both the account centre and the source sheet. An old
// confirmation cannot replace or remove a credential saved by another surface.
internal suspend fun updateGalTouchGalToken(context: PlatformContext, owner: Any, value: String?) =
    withContext(Dispatchers.IO) {
        require(value == null || isGalTouchGalToken(value))
        credentials.withLock {
            currentCoroutineContext().ensureActive()
            check(owner === touchGalSession.value)
            val next = Any()
            var confirmed = false
            try {
                if (value == null) deleteSecret(context, TOUCHGAL_SECRET) else writeSecret(context, TOUCHGAL_SECRET, value)
                check(readSecret(context, TOUCHGAL_SECRET) == value)
                confirmed = true
            } finally {
                // Android can apply a preference edit in memory before commit reports failure.
                // Invalidate previous requests even when the final disk state is uncertain.
                report.value = if (confirmed) null else Report(next, ++sequence, TouchGalState.UNCERTAIN)
                touchGalSession.value = next
            }
        }
    }

internal class GalTouchGalAccessDenied(val state: TouchGalState, val window: GalRetryWindow? = null) :
    IllegalStateException(state.detail)
internal class TouchGalRequest(private val owner: Any, val token: String, private val order: Long) {
    suspend fun finish(context: PlatformContext, state: TouchGalState, routeCurrent: () -> Boolean) =
        withContext<Unit>(Dispatchers.IO) {
            credentials.withLock {
                currentCoroutineContext().ensureActive()
                check(owner === touchGalSession.value)
                check(routeCurrent()) { "网络线路已变更，请重新加载来源。" }
                val last = report.value
                if (last != null && last.order > order && last.state == TouchGalState.REJECTED)
                    throw GalTouchGalAccessDenied(last.state)
                val saved = requestToken(context, owner)
                if (saved != token) {
                    // Security storage changed outside this process. Do not use a response
                    // authenticated with the old token or let a pending edit replace the new one.
                    report.value = null
                    touchGalSession.value = Any()
                    error("凭据已更改，请重新选择。")
                }
                currentCoroutineContext().ensureActive()
                check(routeCurrent()) { "网络线路已变更，请重新加载来源。" }
                if (last == null || last.owner !== owner || last.order < order) {
                    report.value = Report(owner, order, state)
                }
                Unit
            }
        }
}

// Called only inside the credential lock. A storage failure is never an HTTP rejection.
private fun requestToken(context: PlatformContext, owner: Any): String? =
    try { readSecret(context, TOUCHGAL_SECRET) }
    catch (cancelled: CancellationException) { throw cancelled }
    catch (_: Exception) {
        report.value = Report(owner, ++sequence, TouchGalState.UNREADABLE)
        throw GalTouchGalAccessDenied(TouchGalState.UNREADABLE)
    }

internal suspend fun beginTouchGalRequest(context: PlatformContext, owner: Any): TouchGalRequest =
    withContext(Dispatchers.IO) {
        credentials.withLock {
            currentCoroutineContext().ensureActive()
            check(owner === touchGalSession.value)
            val last = report.value?.takeIf { it.owner === owner }
            if (last != null && (last.state == TouchGalState.REJECTED || last.state == TouchGalState.UNCERTAIN))
                throw GalTouchGalAccessDenied(last.state)
            val token = requestToken(context, owner) ?: throw GalTouchGalAccessDenied(TouchGalState.MISSING)
            if (!isGalTouchGalToken(token)) throw GalTouchGalAccessDenied(TouchGalState.INVALID)
            TouchGalRequest(owner, token, ++sequence)
        }
    }
