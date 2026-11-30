package dev.mangaflow.galgame

import android.content.Context
import dev.mangaflow.platform.PlatformContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.io.File
import java.security.MessageDigest

private const val saveRegistry = "gal_renpy_editions_v1"
private val saveLock = Mutex()
private val liveEditions = mutableSetOf<String>()
private val fingerprintPattern = Regex("[0-9a-f]{64}")

internal class GalRenpySaveLease(val version: String, val fingerprint: String) : Closeable {
    val key = "$version/$fingerprint"
    val host: String
    private var closed = false
    init {
        require(version in galRenpyReleases && fingerprintPattern.matches(fingerprint))
        val bytes = MessageDigest.getInstance("SHA-256").digest("renpy\u0000$version\u0000$fingerprint".toByteArray(Charsets.UTF_8))
        val hash = bytes.joinToString("") { "%02x".format(it.toInt() and 255) }
        host = "r${hash.take(56)}.kayo.invalid"
    }
    fun directory(context: Context) = File(context.filesDir, "gal-renpy-snapshots/$key")
    override fun close() = synchronized(liveEditions) {
        if (!closed) {
            closed = true
            liveEditions.remove(key)
        }
    }
}

/** Only byte-identical content under the same official runtime shares an IndexedDB filesystem. */
internal suspend fun acquireGalRenpySaves(context: Context, gameId: String, version: String, fingerprint: String): GalRenpySaveLease {
    val lease = GalRenpySaveLease(version, fingerprint)
    var acquired = false
    try {
        return withContext(Dispatchers.IO) { saveLock.withLock {
            require(synchronized(liveEditions) { liveEditions.add(lease.key) }) { "同一份作品正在运行，请先退出原会话。" }
            acquired = true
            val prefs = context.getSharedPreferences(saveRegistry, 0)
            val owner = "editions/$gameId"
            val bindings = prefs.getStringSet(owner, emptySet()).orEmpty()
            if (lease.key !in bindings) {
                check(prefs.edit().putStringSet(owner, bindings + lease.key).commit()) { "无法保存作品的存档位置。" }
            }
            val directory = lease.directory(context)
            val last = directory.listFiles()?.filter {
                it.isFile && it.extension == "json" && fingerprintPattern.matches(it.nameWithoutExtension)
            }?.maxByOrNull { it.lastModified() }
            if (last != null && !galRenpyOriginHasSaves(context, lease.host)) {
                restoreGalRenpyOrigin(context, lease.host, last, directory)
            }
            lease
        } }
    } catch (failure: Throwable) {
        if (acquired) lease.close()
        throw failure
    }
}

internal suspend fun checkpointGalRenpySaves(context: Context, lease: GalRenpySaveLease): File? = saveLock.withLock {
    snapshotGalRenpyOrigin(context, lease.host, lease.directory(context))
}

/** Uses the retained origin identities even after the previous SAF grant or directory disappears. */
internal suspend fun prepareGalRenpySwitch(context: PlatformContext, game: GalGame) = withContext(Dispatchers.IO) {
    saveLock.withLock {
        val bindings = context.getSharedPreferences(saveRegistry, 0).getStringSet("editions/${game.id}", emptySet()).orEmpty()
        for (key in bindings) {
            val lease = GalRenpySaveLease(key.substringBefore('/'), key.substringAfter('/'))
            require(synchronized(liveEditions) { key !in liveEditions }) { "请先退出正在运行的 Ren’Py 游戏，再更换核心或目录。" }
            snapshotGalRenpyOrigin(context, lease.host, lease.directory(context))
        }
    }
}
