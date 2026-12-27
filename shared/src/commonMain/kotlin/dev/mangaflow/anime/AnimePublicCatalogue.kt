package dev.mangaflow.anime

import dev.mangaflow.anime.sources.DoubanAnimeRepository
import dev.mangaflow.anime.sources.AnimeMetadataPage
import dev.mangaflow.anime.sources.AnimeSourceException
import dev.mangaflow.anime.sources.readPause
import dev.mangaflow.anime.sources.requiresAccessCheck
import dev.mangaflow.anime.sources.stopsAutomaticDiscovery
import dev.mangaflow.net.DownloadRouteException
import dev.mangaflow.platform.PlatformContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** Explicit work-centre search. Use only the public catalogue and its verified animation rows. */
internal suspend fun searchPublicDouban(
    context: PlatformContext, query: String, retry: Boolean,
): AnimeMetadataPage {
    val term = query.trim()
    if (term.length !in 1..120) return AnimeMetadataPage(emptyList(), 1, false, error = "请输入 1 至 120 个字的番剧名称。")
    return try {
        // The repository checks the route and cache generation while verifying each candidate.
        // A partial page can contain real results. Never expose its raw transport errors.
        val page = DoubanAnimeRepository(context).search(term, page = 1, forceRefresh = retry)
        val verified = page.items.filter { subject ->
            subject.canonicalDoubanId() != null && (subject.title.isNotBlank() || subject.originalTitle.isNotBlank()) &&
                subject.tags.any { it == "动画" || it.equals("Animation", ignoreCase = true) }
        }
        val issue = when {
            page.error.isNullOrBlank() && verified.size == page.items.size -> null
            page.accessNotice != null -> "部分资料未核实。${page.accessNotice}"
            verified.isEmpty() -> "未能核实动画资料，请稍后重试。"
            else -> "部分资料未核实，已保留确认的动画。"
        }
        page.copy(items = verified, error = issue)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: Exception) {
        currentCoroutineContext().ensureActive()
        if (failure is AnimeSourceException && failure.requiresAccessCheck) throw failure
        val issue = when {
            failure is DownloadRouteException -> "请检查豆瓣的网络线路后重试。"
            failure is AnimeSourceException && failure.stopsAutomaticDiscovery -> animeSearchFailure(failure)
            else -> "豆瓣公开目录暂时无法读取，请稍后重试。"
        }
        AnimeMetadataPage(emptyList(), 1, false, error = issue, retryAt = (failure as? AnimeSourceException)?.readPause()?.until)
    }
}
