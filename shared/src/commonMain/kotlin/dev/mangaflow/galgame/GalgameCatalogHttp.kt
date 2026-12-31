package dev.mangaflow.galgame

import dev.mangaflow.anime.sources.AnimeHttp
import dev.mangaflow.net.DownloadRoutingStore
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.experience.ExperiencePolicyStore
import kotlinx.coroutines.withTimeoutOrNull

internal suspend fun <T : Any> withGalCatalogHttp(
    context: PlatformContext,
    sourceId: String,
    read: suspend (AnimeHttp) -> T,
): T {
    val routing = DownloadRoutingStore.get(context)
    val route = routing.sourceSnapshot(sourceId)
    return withTimeoutOrNull(ExperiencePolicyStore.get(context).state.value.runtime.galCatalogReadSeconds.toLong() * 1_000L) {
        val http = AnimeHttp(sourceId, route)
        try {
            val result = read(http)
            check(routing.sourceSnapshot(sourceId) == route) { "网络线路已变更，请重新加载来源。" }
            result
        } finally {
            http.close()
        }
    } ?: error("读取来源超时，请稍后重试。")
}
