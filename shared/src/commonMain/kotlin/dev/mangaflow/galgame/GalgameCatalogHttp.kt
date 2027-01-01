package dev.mangaflow.galgame

import dev.mangaflow.anime.sources.AnimeHttp
import dev.mangaflow.net.DownloadRoutingStore
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.experience.ExperiencePolicyStore
import dev.mangaflow.experience.ExperienceRuntimePreferences
import kotlinx.coroutines.withTimeoutOrNull

internal suspend fun <T : Any> withGalCatalogHttp(
    context: PlatformContext,
    sourceId: String,
    read: suspend (AnimeHttp) -> T,
): T {
    val routing = DownloadRoutingStore.get(context)
    val route = routing.sourceSnapshot(sourceId)
    return withGalCatalogReadBudget(context) {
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

private val legacyGalCatalogDefaultSeconds = ExperienceRuntimePreferences().galCatalogReadSeconds

/** The saved default keeps each provider's previous admission budget. An explicit
 * non-default value reaches the actual catalogue transport instead of being cut off
 * by an older hardcoded per-provider timeout. */
internal fun galCatalogReadMillis(runtime: ExperienceRuntimePreferences, legacyMillis: Long = 15_000L): Long =
    if (runtime.galCatalogReadSeconds == legacyGalCatalogDefaultSeconds) legacyMillis
    else runtime.galCatalogReadSeconds.toLong() * 1_000L

/** Include the original queue allowance without shortening the previous 18s outer wait. */
internal fun galCatalogQueueBudgetMillis(runtime: ExperienceRuntimePreferences): Long =
    maxOf(18L, runtime.galCatalogReadSeconds.toLong() + 3L) * 1_000L

internal suspend fun <T> withGalCatalogReadBudget(
    runtime: ExperienceRuntimePreferences, legacyMillis: Long = 15_000L, read: suspend () -> T,
): T? = withTimeoutOrNull(galCatalogReadMillis(runtime, legacyMillis)) { read() }

internal suspend fun <T> withGalCatalogReadBudget(
    context: PlatformContext, legacyMillis: Long = 15_000L, read: suspend () -> T,
): T? = withGalCatalogReadBudget(ExperiencePolicyStore.get(context).state.value.runtime, legacyMillis, read)

internal suspend fun <T> withGalCatalogQueueBudget(context: PlatformContext, read: suspend () -> T): T? =
    withTimeoutOrNull(galCatalogQueueBudgetMillis(ExperiencePolicyStore.get(context).state.value.runtime)) { read() }

/** A required public catalogue lookup keeps its caller's timeout error and external cancellation. */
internal suspend fun <T> requireGalCatalogRead(
    runtime: ExperienceRuntimePreferences, timeoutMessage: String, read: suspend () -> T,
): T = withGalCatalogReadBudget(runtime, read = read) ?: error(timeoutMessage)

internal suspend fun <T> requireGalCatalogRead(
    context: PlatformContext, timeoutMessage: String, read: suspend () -> T,
): T = requireGalCatalogRead(ExperiencePolicyStore.get(context).state.value.runtime, timeoutMessage, read)
