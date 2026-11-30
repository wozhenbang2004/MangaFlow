package dev.mangaflow.galgame

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

private val htmlStorageLock = Mutex()
private val htmlActive = mutableMapOf<String, GalHtmlStorage>()
private val htmlDigest = Regex("[a-f0-9]{64}")
private const val htmlRegistry = "gal_html_editions_v1"

internal class GalHtmlStorage(val identity: String) : AutoCloseable {
    init { require(htmlDigest.matches(identity)) }
    val host = "h" + identity.take(56) + ".kayo-html.invalid"
    fun directory(context: Context) = File(context.filesDir, "gal-html-snapshots/$identity")
    override fun close() {
        synchronized(htmlActive) { if (htmlActive[identity] === this) htmlActive.remove(identity) }
    }
}

internal suspend fun openGalHtmlStorage(context: Context, gameId: String, identity: String): GalHtmlStorage {
    var acquired: GalHtmlStorage? = null
    try {
        return withContext(Dispatchers.IO) {
            htmlStorageLock.withLock {
                val lease = GalHtmlStorage(identity)
                synchronized(htmlActive) {
                    check(identity !in htmlActive) { "这个发行版已有游戏会话。" }
                    htmlActive[identity] = lease
                    acquired = lease
                }
                val prefs = context.getSharedPreferences(htmlRegistry, 0)
                val bindings = prefs.getStringSet(gameId, emptySet()).orEmpty()
                if (identity !in bindings) check(prefs.edit().putStringSet(gameId, bindings + identity).commit()) { "无法保存发行版身份。" }
                val dir = lease.directory(context)
                val latest = dir.listFiles()?.filter { it.isFile && it.extension == "json" && htmlDigest.matches(it.nameWithoutExtension) }
                    ?.maxByOrNull(File::lastModified)
                if (latest != null && !galHtmlOriginHasSaves(context, lease.host)) restoreGalHtmlOrigin(context, lease.host, latest, dir)
                lease
            }
        }
    } catch (failure: Throwable) { acquired?.close(); throw failure }
}

internal suspend fun checkpointGalHtml(context: Context, storage: GalHtmlStorage): File? = htmlStorageLock.withLock {
    snapshotGalHtmlOrigin(context, storage.host, storage.directory(context))
}

internal suspend fun prepareGalHtmlSwitch(context: Context, game: GalGame) = withContext(Dispatchers.IO) {
    htmlStorageLock.withLock {
        val bindings = context.getSharedPreferences(htmlRegistry, 0).getStringSet(game.id, emptySet()).orEmpty()
        for (identity in bindings) {
            val storage = GalHtmlStorage(identity)
            require(synchronized(htmlActive) { identity !in htmlActive }) { "请先退出网页游戏，再切换发行版或运行器。" }
            snapshotGalHtmlOrigin(context, storage.host, storage.directory(context))
        }
    }
}
