package dev.mangaflow.galgame

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.mangaflow.anime.sources.AnimeSourceException
import dev.mangaflow.anime.sources.AnimeVerificationRequired
import dev.mangaflow.data.SourceException
import dev.mangaflow.net.retryAfterMillis
import dev.mangaflow.platform.formatInstantMillis
import dev.mangaflow.platform.monotonicTimeMillis
import dev.mangaflow.platform.wallTimeMillis
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/** Wall time is for display only. Never persist a URL, query, account or response header. */
internal class GalRetryWindow private constructor(val code: Int?, val until: Long, val label: String) {
    val active get() = monotonicTimeMillis() < until

    companion object {
        fun create(code: Int?, delayMillis: Long?, received: Long = monotonicTimeMillis()): GalRetryWindow? {
            val wait = delayMillis ?: when (code) {
                429 -> 60_000L
                503 -> 30_000L
                else -> return null
            }
            val until = received + wait.coerceIn(1_000L, 86_400_000L)
            val remaining = until - monotonicTimeMillis()
            if (remaining <= 0L) return null
            val time = formatInstantMillis(wallTimeMillis() + remaining + 999L, "MM-dd HH:mm:ss")
            return GalRetryWindow(code, until, "$time 后可手动重试。")
        }
    }
}

/** One entry for each independent service. A late response cannot shorten an existing wait. */
internal class GalReadLimits<K : Any> {
    private val entries = MutableStateFlow(emptyMap<K, GalRetryWindow>())

    operator fun get(key: K) = entries.value[key]?.takeIf { it.active }

    fun record(key: K, incoming: GalRetryWindow?): GalRetryWindow? {
        if (incoming == null) return null
        entries.update { current ->
            val existing = current[key]
            if (existing != null && existing.until >= incoming.until) current
            else current.filterValues { it.active } + (key to incoming)
        }
        return get(key)
    }

    fun check(key: K) {
        val pause = get(key) ?: return
        throw GalHttpFailure(pause.code, pause)
    }

    // One UI wake-up per deadline. Neither foreground changes nor expiration starts a request.
    @Composable
    fun current(): Map<K, GalRetryWindow> {
        val snapshot by entries.collectAsStateWithLifecycle()
        if (snapshot.isEmpty()) return emptyMap()
        val foreground = galInForeground()
        var now by remember(snapshot, foreground) { mutableLongStateOf(monotonicTimeMillis()) }
        if (foreground) LaunchedEffect(snapshot) {
            while (true) {
                val next = snapshot.values.filter { it.until > now }.minOfOrNull { it.until } ?: break
                delay((next - monotonicTimeMillis()).coerceAtLeast(1L))
                now = monotonicTimeMillis()
            }
        }
        return remember(snapshot, now) { snapshot.filterValues { it.until > now } }
    }
}

internal class GalHttpFailure(val code: Int?, val window: GalRetryWindow?) : IllegalStateException("HTTP $code")

@Composable
internal fun GalRetryWindow?.waiting(): Boolean {
    val pause = this ?: return false
    val foreground = galInForeground()
    var ready by remember(pause, foreground) { androidx.compose.runtime.mutableStateOf(!pause.active) }
    if (!ready && foreground) LaunchedEffect(pause) {
        while (pause.active) delay((pause.until - monotonicTimeMillis()).coerceAtLeast(1L))
        ready = true
    }
    return !ready
}

internal fun galHttpFailure(code: Int, retryAfter: String?, serverDate: String?) =
    GalHttpFailure(code, GalRetryWindow.create(code, retryAfterMillis(retryAfter, serverDate = serverDate)))

internal fun Exception.galStatus(): Int? = when (this) {
    is GalHttpFailure -> code
    is AnimeSourceException -> httpStatus
    is SourceException -> httpStatus
    is GalTouchGalAccessDenied -> when (state) {
        TouchGalState.REJECTED -> 401
        TouchGalState.FORBIDDEN -> 403
        else -> null
    }
    else -> null
}

internal fun Exception.galAccessDenied() = this is GalTouchGalAccessDenied || this is AnimeVerificationRequired || when (galStatus()) {
    209, 210, 401, 403, 407 -> true
    else -> false
}

internal fun Exception.galRetryWindow(): GalRetryWindow? {
    val seconds = when (this) {
        is GalHttpFailure -> return window
        is GalTouchGalAccessDenied -> return window
        is AnimeSourceException -> retryAfterSeconds
        is SourceException -> retryAfterSeconds
        else -> return null
    }
    val received = (this as? AnimeSourceException)?.receivedAt ?: monotonicTimeMillis()
    return GalRetryWindow.create(galStatus(), seconds.takeIf { it > 0L }?.coerceAtMost(86_400L)?.times(1_000L), received)
}

private data class GalService(val source: GalSource, val credential: Any?)
private val limits = GalReadLimits<GalService>()
private fun GalSource.service(owner: Any) = GalService(this, owner.takeIf { this == GalSource.TOUCHGAL })

internal fun GalSource.retryAt(owner: Any): Long? = limits[service(owner)]?.until
internal fun GalSource.paused(owner: Any) = retryAt(owner) != null
internal fun GalSource.checkReadLimit(owner: Any) = limits.check(service(owner))

@Composable
internal fun rememberGalSourceLimits(owner: Any): Map<GalSource, GalRetryWindow> {
    val limitsByService = limits.current()
    return remember(limitsByService, owner) {
        buildMap {
            for ((service, window) in limitsByService) {
                if (service.credential == null || service.credential === owner) put(service.source, window)
            }
        }
    }
}

internal suspend fun <T> withGalReadLimit(
    source: GalSource, owner: Any = touchGalSessionChanges.value, read: suspend () -> T,
): T {
    val service = source.service(owner)
    currentCoroutineContext().ensureActive()
    limits.check(service)
    return try {
        read()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: Exception) {
        currentCoroutineContext().ensureActive()
        if (source != GalSource.TOUCHGAL || owner === touchGalSessionChanges.value) {
            limits.record(service, failure.galRetryWindow())
        }
        throw failure
    }
}
