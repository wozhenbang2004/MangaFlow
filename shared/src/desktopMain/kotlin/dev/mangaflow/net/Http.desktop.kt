package dev.mangaflow.net

import io.ktor.client.HttpClient
import io.ktor.client.HttpClientConfig
import io.ktor.client.engine.okhttp.OkHttp
import java.util.concurrent.Executors
import okhttp3.Dispatcher
import okhttp3.Protocol

internal actual fun platformHttpClient(http1Only: Boolean, route: DownloadRouteSnapshot?, observeRelayTraffic: Boolean,
    publicMediaOnly: Boolean, configure: HttpClientConfig<*>.() -> Unit): HttpClient = HttpClient(OkHttp) {
    engine {
        config {
            // Ktor owns this client and closes its executor. Virtual threads avoid dedicating a
            // platform thread to each request while it waits for network I/O.
            dispatcher(Dispatcher(Executors.newVirtualThreadPerTaskExecutor()).apply {
                maxRequests = Int.MAX_VALUE
                maxRequestsPerHost = Int.MAX_VALUE
            })
            followRedirects(false)
            followSslRedirects(false)
            retryOnConnectionFailure(false)
            if (http1Only) protocols(listOf(Protocol.HTTP_1_1))
            applyDownloadRoute(route, observeRelayTraffic, publicMediaOnly)
            if (publicMediaOnly) applyPublicMediaNetwork(route)
        }
    }
    configure(this)
}

internal fun isDefaultCleartextAllowed(@Suppress("UNUSED_PARAMETER") host: String): Boolean = true
