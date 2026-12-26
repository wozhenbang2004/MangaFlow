package dev.mangaflow.data

import dev.mangaflow.data.sources.SourceAccountCleanupException
import dev.mangaflow.net.DownloadRouteException
import dev.mangaflow.platform.wallTimeMillis
import kotlinx.atomicfu.atomic
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class SourceStage(val label: String) { CATALOGUE("目录"), SEARCH("搜索"), DETAIL("详情"), PAGES("图片清单"), IMAGE_RESOLVE("图片地址"), IMAGE_READ("图片读取"), IMAGE_DECODE("图片解码"), ACCOUNT("账号"), FAVORITES("站点收藏"), COMMENTS("评论") }
enum class SourceFailureKind(val label: String) { LOGIN("需要登录"), NETWORK("连接失败"), RESPONSE("站点响应"), PARSING("解析失败"), UNSUPPORTED("能力不兼容"), UNKNOWN("读取失败"), CLEANUP("收尾异常") }
data class SourceHealth(val sourceId: String, val stage: SourceStage, val lastAttemptAt: Long = 0,
    val lastSuccessAt: Long = 0, val checking: Boolean = false, val failure: SourceFailureKind? = null,
    val message: String = "", val operationId: Long = 0)

internal data class SourceFailureSummary(val kind: SourceFailureKind, val message: String)

/** Classify this operation only; never expose arbitrary exception text, URLs or credentials. */
internal fun sourceFailureSummary(stage: SourceStage, failure: Exception): SourceFailureSummary {
    if (stage == SourceStage.ACCOUNT && failure is SourceAccountCleanupException)
        return SourceFailureSummary(SourceFailureKind.CLEANUP, requireNotNull(failure.message))
    // Native PicACG registration translates provider codes into fixed, secret-free
    // explanations. Preserve only those explicitly authored messages in source health.
    val safeAccount = failure as? SourceException
    val safeMessage = safeAccount?.message.orEmpty()
    if (stage == SourceStage.ACCOUNT && safeAccount != null &&
        (safeMessage.startsWith("哔咔注册：") || safeMessage.startsWith("哔咔登录："))) {
        return SourceFailureSummary(SourceFailureKind.RESPONSE, safeMessage.take(210))
    }
    val type = when {
        failure is DownloadRouteException -> SourceFailureKind.NETWORK
        safeAccount?.httpStatus == 401 || safeMessage.startsWith("此来源需要登录") ||
            safeMessage.contains("要求登录后访问") || safeMessage.contains("請先登入會員") ||
            failure.message.orEmpty().startsWith("请先登录") -> SourceFailureKind.LOGIN
        failure is TimeoutCancellationException || Regex("(?i)timeout|connect|dns|network|超时|连接|网络").containsMatchIn(failure.message.orEmpty()) -> SourceFailureKind.NETWORK
        (failure as? SourceException)?.httpStatus != null -> SourceFailureKind.RESPONSE
        Regex("不支持|不兼容|能力").containsMatchIn(failure.message.orEmpty()) -> SourceFailureKind.UNSUPPORTED
        Regex("解析|格式|JSON|目录为空").containsMatchIn(failure.message.orEmpty()) -> SourceFailureKind.PARSING
        else -> SourceFailureKind.UNKNOWN
    }
    val code = (failure as? SourceException)?.httpStatus?.let { " · HTTP $it" }.orEmpty()
    return SourceFailureSummary(type, stage.label + " · " + type.label + code)
}

/** Search errors are cached and may be copied from the provider list. Keep them free of
 * transport text (which can contain query strings, signed URLs and account details). */
internal fun searchFailureMessage(failure: Exception): String {
    val response = failure as? SourceException
    val status = response?.httpStatus
    val retry = response?.retryAfterSeconds ?: 0L
    val summary = sourceFailureSummary(SourceStage.SEARCH, failure)
    return when {
        failure is TimeoutCancellationException || failure.message.orEmpty().contains("超时") ->
            "查询超时，请稍后重试。"
        summary.kind == SourceFailureKind.LOGIN -> "需要登录，请在来源设置中检查账号。"
        status == 403 -> "站点拒绝访问，请检查授权或到原站确认访问要求。"
        status == 503 -> if (retry in 1L..86_400L)
            "站点繁忙，建议间隔 $retry 秒再试。" else "站点繁忙，请稍后重试。"
        status == 209 || status == 210 -> "站点要求额外确认，请查看原站提示。"
        status == 429 || retry > 0L -> if (retry in 1L..86_400L)
            "站点限制请求频率，建议间隔 $retry 秒再试。" else "站点限制请求频率，请稍后重试。"
        status != null && status in 400..599 -> "站点暂时无法响应（HTTP $status），请稍后重试。"
        summary.kind == SourceFailureKind.NETWORK -> "连接失败，请检查网络或来源线路。"
        summary.kind == SourceFailureKind.PARSING -> "站点返回的内容无法解析，可先查看其他来源。"
        response?.message == "普通漫画区没有已启用的来源" -> "请先在普通漫画区启用至少一个来源。"
        failure is IllegalArgumentException && failure.message == "请输入 1–120 个字的搜索内容或选择标签。" ->
            "请输入 1–120 个字或选择标签。"
        summary.kind == SourceFailureKind.UNSUPPORTED -> "该来源暂不支持此检索条件。"
        else -> "暂时无法读取搜索结果，请稍后重试。"
    }
}

/** Contains only redacted operation summaries, never request bodies, URLs, credentials or cookies. */
internal class SourceDiagnostics {
    private val sequence = atomic(0L)
    private val mutable = MutableStateFlow<Map<String, SourceHealth>>(emptyMap())
    val state = mutable.asStateFlow()
    fun imageResult(id: String, stage: SourceStage, success: Boolean, at: Long) {
        val token = sequence.incrementAndGet()
        mutable.update { old ->
            val previous = old[id]
            if (previous != null && previous.lastAttemptAt > at) old else old + (id to SourceHealth(id, stage,
                lastAttemptAt = at, lastSuccessAt = if (success) at else previous?.lastSuccessAt ?: 0,
                failure = if (success) null else SourceFailureKind.RESPONSE,
                message = if (success) "" else stage.label + " · 读取失败，请重试或检查来源设置", operationId = token))
        }
    }
    suspend fun <T> track(id: String, stage: SourceStage, operation: suspend () -> T): T {
        val at = wallTimeMillis()
        val token = sequence.incrementAndGet()
        mutable.update { old -> old + (id to SourceHealth(id, stage, at, old[id]?.lastSuccessAt ?: 0, true, operationId = token)) }
        try {
            return operation().also {
                mutable.update { old -> if (old[id]?.operationId == token)
                    old + (id to SourceHealth(id, stage, at, wallTimeMillis(), operationId = token)) else old }
            }
        } catch (failure: Exception) {
            if (failure is CancellationException && failure !is TimeoutCancellationException) {
                mutable.update { old -> if (old[id]?.operationId == token) old + (id to old.getValue(id).copy(checking = false)) else old }
                throw failure
            }
            val summary = sourceFailureSummary(stage, failure)
            mutable.update { old -> if (old[id]?.operationId == token)
                old + (id to old.getValue(id).copy(checking = false, failure = summary.kind, message = summary.message)) else old }
            throw failure
        }
    }
}
