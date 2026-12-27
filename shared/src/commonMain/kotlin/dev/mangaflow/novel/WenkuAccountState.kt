package dev.mangaflow.novel

import com.fleeksoft.ksoup.nodes.Document
import dev.mangaflow.data.SourceException
import dev.mangaflow.net.DownloadRouteException
import dev.mangaflow.net.networkFailureKind

internal enum class WenkuStatus(val label: String, val description: String, val attention: Boolean = false) {
    EMPTY("未连接", "可通过轻小说文库官网登录，其他站点仅提供官网入口。"),
    SAVED("本机已保存", "尚未核验当前登录，可手动验证或查看源站书架。"),
    ACCESSED("书架可用", "已成功读取文库书架，可手动核对账号身份。"),
    VERIFIED("已验证", "轻小说文库已确认账号身份。"),
    EXPIRED("需要重新登录", "文库要求重新登录，已停止使用原会话。本机书架和阅读记录保留。", true),
    DENIED("访问受限", "文库拒绝了本次访问。请查看官网提示，原登录已保留。", true),
    UNKNOWN("验证未完成", "暂时无法确认文库登录，已保留原登录，可稍后重新验证。", true),
    STORAGE("登录记录不可读", "请先检查系统安全存储，再重新读取本机登录。", true),
}

internal data class WenkuAccountState(
    val status: WenkuStatus, val profile: NovelWebsiteProfile? = null, val generation: Long = 0L,
    val verifiedAt: Long = 0L, val detail: String = status.description,
) {
    val statusLabel get() = status.label
    val attention get() = status.attention
    val canUse get() = profile != null && status != WenkuStatus.EXPIRED && status != WenkuStatus.STORAGE
}

/** No credential or user id is retained by navigation or used as a session key. */
internal data class WenkuOwner(val generation: Long, val route: String)

/** Exists only while the verified account is awaiting an explicit confirmation. */
internal class WenkuReview(val profile: NovelWebsiteProfile, val save: suspend () -> Unit)

internal enum class WenkuIssue(val message: String) {
    LOGIN("文库要求登录，请在官网完成登录后重新连接。"),
    DENIED("文库限制了本次访问，请先在官网查看访问或验证要求。"),
    BUSY("文库正在限流或暂时繁忙，请稍后重试。"),
    NETWORK("暂时无法连接文库，请检查网络后重试。"),
    UNKNOWN("未能从文库返回的页面核对账号信息，请稍后重试。"),
    ROUTE("文库线路已变化，请在系统线路下重新打开。"),
    CHANGED("本机文库登录已变化，请重新打开。"),
    REVIEW("本次验证已超时，请重新登录并验证。"),
    SAVE("系统安全存储操作未完成，请检查本机权限与可用空间。"),
}

internal class WenkuFailure(val issue: WenkuIssue, val retryAt: Long? = null) : Exception(issue.message)

internal fun Throwable.wenkuIssue(): WenkuIssue = when (this) {
    is WenkuFailure -> issue
    is DownloadRouteException -> WenkuIssue.ROUTE
    is SourceException -> when (httpStatus) {
        401 -> WenkuIssue.LOGIN
        403 -> WenkuIssue.DENIED
        209, 210, 429, 503 -> WenkuIssue.BUSY
        null -> if (retryAfterSeconds > 0) WenkuIssue.BUSY else WenkuIssue.NETWORK
        else -> WenkuIssue.UNKNOWN
    }
    else -> if (networkFailureKind(this) != null) WenkuIssue.NETWORK else WenkuIssue.UNKNOWN
}

internal fun Document.novelChallenge(): Boolean {
    val label = title()
    return label.contains("Just a moment", ignoreCase = true) || label.contains("Attention Required", ignoreCase = true) ||
        selectFirst("#challenge-form, #cf-challenge-running") != null
}

private val signInTitles = setOf("会员登录", "會員登錄", "用户登录", "用戶登錄", "会员登陆", "请先登录", "會員登入", "請先登入")

internal fun Document.novelLoginPage(): Boolean = title().trim() in signInTitles

// Do not mistake a header sign-in link, a subscription wall, or an empty
// shelf for proof of expiry. A site challenge is checked separately first.
internal fun Document.wenkuLoginPage(): Boolean {
    if (novelLoginPage()) return true
    val heading = title().substringBefore('-').trim()
    if (heading !in signInTitles && heading != "登录" && heading != "登入") return false
    return select("form[action]").any { form ->
        form.attr("action").substringBefore('?').substringAfterLast('/') == "login.php" &&
            form.selectFirst("input[type=password]") != null
    }
}
