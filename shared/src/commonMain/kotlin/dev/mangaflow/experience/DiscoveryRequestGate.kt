package dev.mangaflow.experience

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/** Optional foreground metadata admission. A zero limit preserves existing independent
 * source scheduling. New requests adopt edited budgets; in-flight calls keep their leases.
 * Hold only while making a real request, not during cache reads or server backoff. */
internal class DiscoveryRequestGate {
    private val guard = SynchronizedObject()
    private var currentLimit = 0
    private var semaphore: Semaphore? = null

    suspend fun <T> read(limit: Int, request: suspend () -> T): T {
        val admitted = synchronized(guard) {
            if (currentLimit != limit) {
                currentLimit = limit
                semaphore = limit.takeIf { it > 0 }?.let { Semaphore(it) }
            }
            semaphore
        }
        currentCoroutineContext().ensureActive()
        if (admitted == null) return request()
        return admitted.withPermit {
            currentCoroutineContext().ensureActive()
            request()
        }
    }
}
