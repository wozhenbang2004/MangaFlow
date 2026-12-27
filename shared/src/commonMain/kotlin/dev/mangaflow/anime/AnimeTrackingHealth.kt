package dev.mangaflow.anime

import dev.mangaflow.anime.sources.ANILIST_PROVIDER
import dev.mangaflow.anime.sources.AnimeSourceException
import dev.mangaflow.anime.sources.AnimeTrackingConflictException
import dev.mangaflow.anime.sources.AnimeTrackingFailure
import dev.mangaflow.anime.sources.BANGUMI_PROVIDER
import dev.mangaflow.net.DownloadRouteException

internal data class AnimeTrackingConnectionSummary(val status: String, val detail: String, val attention: Boolean)

internal val AnimeTrackingAccess.blocksReview: Boolean
    get() = this == AnimeTrackingAccess.REAUTHORIZE || this == AnimeTrackingAccess.CHANGED ||
        this == AnimeTrackingAccess.UNREADABLE

internal fun AnimeScreenState.trackingConnectionSummary(): AnimeTrackingConnectionSummary {
    if (!trackingAccountsLoaded) return AnimeTrackingConnectionSummary("正在读取本机授权", "番剧单独授权", false)
    val issue = trackingHealth.values.any {
        it.access.blocksReview || it.access == AnimeTrackingAccess.RETRY || it.access == AnimeTrackingAccess.REFUSED
    }
    val labels = listOf(BANGUMI_PROVIDER to "Bangumi", ANILIST_PROVIDER to "AniList").mapNotNull { (id, name) ->
        val access = trackingHealth[id]?.access ?: AnimeTrackingAccess.NONE
        val action = trackingTask?.takeIf { trackingProvider == id }
        if (access == AnimeTrackingAccess.NONE && action == null) null else "$name · ${action?.label ?: access.label}"
    }
    val pending = reviews.count { it.needsRecheck }
    val detail = when {
        pending > 0 -> "$pending 项差异需重新读取 · 本机记录保留"
        issue -> "打开追番账号核实授权，本机进度保留"
        reviews.isNotEmpty() -> "${reviews.size} 项进度差异待确认"
        else -> "番剧单独授权，仅在确认后同步"
    }
    return AnimeTrackingConnectionSummary(labels.joinToString("\n").ifBlank { "连接 Bangumi 或 AniList" },
        detail, issue || pending > 0)
}

// A rejected *new* credential cannot invalidate the saved one. A 403 can also be
// a route or permission restriction. Only an explicit 401 requires reauthorization.
internal fun Throwable.trackingFailureAccess(): AnimeTrackingAccess? {
    val chain = generateSequence(this) { it.cause }.take(5).toList()
    val response = chain.filterIsInstance<AnimeSourceException>().firstOrNull()
    return when {
        response?.httpStatus == 401 -> AnimeTrackingAccess.REAUTHORIZE
        response?.httpStatus == 403 -> AnimeTrackingAccess.REFUSED
        chain.any { it is AnimeTrackingConflictException && it.reason == AnimeTrackingFailure.ACCOUNT_CHANGED } ->
            AnimeTrackingAccess.CHANGED
        response?.httpStatus == 404 -> null
        response != null || chain.any { it is DownloadRouteException } -> AnimeTrackingAccess.RETRY
        else -> null
    }
}

internal fun Throwable.trackingFailureMessage(connecting: Boolean = false): String {
    if (this is AnimeTrackingConflictException) return message.orEmpty()
    if (this is AnimeSourceException && httpStatus == 404) return "平台未找到这个条目，请检查作品与季度。"
    return when (trackingFailureAccess()) {
        AnimeTrackingAccess.REAUTHORIZE -> if (connecting) "平台未接受这次授权，请重新登录或核对令牌。"
            else "平台未接受已保存的授权，请重新登录。原凭据和观看记录均保留。"
        AnimeTrackingAccess.REFUSED -> "平台拒绝请求，请检查权限、原站验证或网络线路。"
        AnimeTrackingAccess.RETRY -> when {
            this is AnimeSourceException && retryAfterSeconds > 0 -> "平台暂时繁忙，请在 $retryAfterSeconds 秒后重试。"
            else -> "暂时无法核实平台响应，请检查网络或稍后重试。"
        }
        else -> if (connecting) "未能验证或保存新授权，请检查令牌及本机安全存储。"
            else "本次操作未完成，请重新核对。"
    }
}
