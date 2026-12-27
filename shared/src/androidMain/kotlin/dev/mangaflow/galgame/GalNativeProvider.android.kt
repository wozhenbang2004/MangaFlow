package dev.mangaflow.galgame

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.system.Os
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.ensureActive
import org.json.JSONObject
import java.io.DataOutputStream
import java.io.File
import java.io.FileNotFoundException
import java.io.InputStream
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.Executors
import java.util.zip.ZipInputStream

/** Only the selected signed companion UID and unguessable, currently owned visit can read a game.
 * Each companion has one committed visit and at most one pending switch. The previous visit keeps
 * its save capability until its private files have been acknowledged and the next visit claims it. */
class GalNativeProvider : ContentProvider() {
    companion object {
        internal val mutation = Any()
        private val pool = Executors.newFixedThreadPool(2)
        private val sessions = mutableMapOf<String, GalHostSession>()
        private fun prefs(c: Context) = c.getSharedPreferences("gal-native-capabilities", Context.MODE_PRIVATE)
        private fun location(core: GalNativeCore, game: String, uri: String) = "edition:" + digest(
            (core.slug + "\u0000" + game + "\u0000" + uri).toByteArray())
        internal fun lastEdition(c: Context, core: GalNativeCore, game: String, uri: String) =
            prefs(c).getString(location(core, game, uri), null)
        internal fun ownsGame(c: Context, core: GalNativeCore, game: String): Boolean =
            prefs(c).getString("live-" + core.slug, null)?.let(::JSONObject)?.optString("game") == game
        // The installer can outlive an older offer. Do not dispatch its URI again
        // once another request replaced it or a companion already claimed it.
        internal fun pendingOffer(c: Context, core: GalNativeCore, token: String): Boolean =
            token.isNotBlank() && prefs(c).getString("next-" + core.slug, null)?.let(::JSONObject)?.optString("token") == token
        internal fun offer(c: Context, core: GalNativeCore, id: String, path: String): String = synchronized(mutation) {
            val token = UUID.randomUUID().toString()
            val row = JSONObject().put("token", token).put("game", id).put("folder", path)
            check(prefs(c).edit().putString("next-" + core.slug, row.toString()).commit())
            token
        }
        // Only withdraw an undelivered offer. A newer offer or an already claimed game's
        // capability (including its save acknowledgement) must survive an older callback.
        internal fun withdraw(c: Context, core: GalNativeCore, token: String) = synchronized(mutation) {
            val key = "next-" + core.slug
            val store = prefs(c)
            val next = store.getString(key, null) ?: return@synchronized
            if (JSONObject(next).optString("token") == token) store.edit().remove(key).apply()
        }
        internal suspend fun readEdition(app: Context, core: GalNativeCore, folder: String,
            output: DataOutputStream? = null): String {
            val source = androidGalGameFiles(app, folder)
            val identity = MessageDigest.getInstance("SHA-256")
            var count = 0
            val buffer = ByteArray(96 * 1024)
            suspend fun writeDirectory(entries: List<AndroidGalGameEntry>, depth: Int) {
                require(depth <= 96) { "游戏目录嵌套过深。" }
                for (entry in entries.sortedBy { it.name }) {
                    require(++count <= 300000 && entry.path.length <= 4096)
                    val name = entry.path.toByteArray(Charsets.UTF_8)
                    val tag = if (entry.directory) 1 else 2
                    output?.writeByte(tag)
                    output?.writeUTF(entry.path)
                    if (entry.directory) {
                        writeDirectory(source.children(entry), depth + 1)
                    } else {
                        val hash = MessageDigest.getInstance("SHA-256")
                        source.open(entry).use { input ->
                            while (true) {
                                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                                val n = input.read(buffer)
                                if (n < 0) break
                                if (n == 0) continue
                                output?.writeInt(n)
                                output?.write(buffer, 0, n)
                                hash.update(buffer, 0, n)
                            }
                        }
                        output?.writeInt(0)
                        if (!(core == GalNativeCore.KIRI && entry.path.startsWith("savedata/", true))) {
                            identity.update(byteArrayOf((name.size shr 8).toByte(), name.size.toByte()))
                            identity.update(name)
                            identity.update(hash.digest())
                        }
                    }
                }
            }
            writeDirectory(source.children(), 0)
            return hex(identity.digest())
        }
        private fun digest(bytes: ByteArray) = hex(MessageDigest.getInstance("SHA-256").digest(bytes))
        private fun hex(b: ByteArray) = b.joinToString("") { (it.toInt() and 255).toString(16).padStart(2, '0') }
    }
    private val app get() = requireNotNull(context)
    private fun caller(): GalNativeCore {
        val uid = Binder.getCallingUid()
        val pm = app.packageManager
        if (pm.checkSignatures(uid, app.applicationInfo.uid) != android.content.pm.PackageManager.SIGNATURE_MATCH)
            throw SecurityException("签名不匹配")
        val packages = pm.getPackagesForUid(uid).orEmpty()
        return GalNativeCore.entries.singleOrNull { packages.contentEquals(arrayOf(it.packageName)) &&
            hasGalNativeCore(app, it) } ?: throw SecurityException("未知核心")
    }
    private fun row(core: GalNativeCore, token: String, pending: Boolean = false): JSONObject {
        val raw = prefs(app).getString((if (pending) "next-" else "live-") + core.slug, null)
        return raw?.let(::JSONObject)?.takeIf { it.getString("token") == token }
            ?: throw SecurityException("游戏会话已失效")
    }
    override fun onCreate() = true
    override fun getType(uri: Uri) = "application/octet-stream"
    override fun query(uri: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?): Cursor? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = throw UnsupportedOperationException()
    override fun delete(uri: Uri, s: String?, args: Array<out String>?): Int = throw UnsupportedOperationException()
    override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<out String>?): Int = throw UnsupportedOperationException()

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val core = caller()
        require(mode == "r" && uri.pathSegments.size == 2)
        val (token, kind) = uri.pathSegments
        val visit = synchronized(mutation) { row(core, token) }
        if (kind == "save") {
            val edition = visit.getString("edition")
            val file = nativeSaveFile(app, core, visit.getString("game"), edition)
            if (!file.isFile) throw FileNotFoundException("没有存档")
            return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        }
        require(kind == "game" && !visit.optBoolean("started")) { "核心已开始执行，不能替换已交付的游戏文件。" }
        val pipe = ParcelFileDescriptor.createReliablePipe()
        pool.execute {
            try {
                val output = DataOutputStream(ParcelFileDescriptor.AutoCloseOutputStream(pipe[1]).buffered(128 * 1024))
                runBlocking {
                    val edition = readEdition(app, core, visit.getString("folder"), output)
                    synchronized(mutation) {
                        val current = row(core, token)
                        check(!current.optBoolean("started") && (!current.has("edition") || current.getString("edition") == edition)) {
                            "游戏文件在准备期间发生变化，请从作品页重新打开。"
                        }
                        current.put("edition", edition)
                        check(prefs(app).edit().putString("live-" + core.slug, current.toString())
                            .putString(location(core, current.getString("game"), current.getString("folder")), edition).commit())
                    }
                    output.writeByte(0)
                    output.flush()
                }
                output.close()
            } catch (e: Exception) { runCatching { pipe[1].closeWithError(e.message ?: "读取游戏失败") } }
        }
        return pipe[0]
    }

    @Suppress("DEPRECATION")
    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        val core = caller()
        val token = requireNotNull(arg)
        val ok = Bundle().apply { putBoolean("ok", true) }
        if (method == "claim") return synchronized(mutation) {
            val already = prefs(app).getString("live-" + core.slug, null)?.let(::JSONObject)
            if (already?.optString("token") == token) return@synchronized ok
            val visit = row(core, token, pending = true)
            val old = prefs(app).getString("live-" + core.slug, null)?.let(::JSONObject)
            if (old != null && old.optString("token") != token)
                check(!old.optBoolean("started") && !old.optBoolean("saved")) { "前次游戏尚未确认关闭和写回。" }
            check(prefs(app).edit().putString("live-" + core.slug, visit.toString()).remove("next-" + core.slug).commit())
            ok
        }
        if (method == "abandon") return synchronized(mutation) {
            val records = prefs(app)
            val owned = records.getString("live-" + core.slug, null)?.let(::JSONObject)
            if (owned != null && owned.optString("token") == token && !owned.optBoolean("started") && !owned.optBoolean("saved")) {
                val edit = records.edit().remove("live-" + core.slug)
                if (!records.contains("next-" + core.slug)) edit.putString("next-" + core.slug, owned.toString())
                check(edit.commit())
            }
            ok
        }
        if (method == "closed") return synchronized(mutation) {
            val retired = prefs(app).getString("closed-" + core.slug, null) == token
            if (!retired) row(core, token)
            Bundle().apply { putBoolean("ok", true); putBoolean("closed", retired) }
        }
        if (method == "finish") return synchronized(mutation) {
            val records = prefs(app)
            if (records.getString("closed-" + core.slug, null) == token) return@synchronized ok
            val visit = row(core, token)
            check(visit.optBoolean("saved")) { "当前会话没有已确认的存档快照。" }
            check(records.edit().remove("live-" + core.slug).putString("closed-" + core.slug, token).commit())
            sessions.remove(token)?.finish("本次核心存档目录已归档。")
            ok
        }
        val visit = synchronized(mutation) { row(core, token) }
        val edition = visit.getString("edition")
        if (method == "save") {
            val fd = requireNotNull(extras?.getParcelable<ParcelFileDescriptor>("file"))
            val target = nativeSaveFile(app, core, visit.getString("game"), edition)
            val temp = File.createTempFile("staging-", ".save", target.parentFile)
            try {
                ParcelFileDescriptor.AutoCloseInputStream(fd).use { input ->
                    temp.outputStream().use { out -> copyBounded(input, out, 768L shl 20); out.fd.sync() }
                }
                requireNativeSaveArchive(temp)
                synchronized(mutation) {
                    check(row(core, token).getString("edition") == edition)
                    Os.rename(temp.path, target.path)
                    val owned = row(core, token).put("saved", true)
                    check(prefs(app).edit().putString("live-" + core.slug, owned.toString()).commit())
                }
            } finally { temp.delete() }
            return ok
        }
        synchronized(mutation) {
            val owned = row(core, token)
            check(method == "start" || owned.optBoolean("started")) { "游戏尚未开始。" }
            when (method) {
                "start" -> {
                    check(owned.getString("edition") == edition)
                    check(prefs(app).edit().putString("live-" + core.slug, owned.put("started", true).toString()).commit())
                }
                "resume" -> sessions.getOrPut(token) {
                    galEvidenceDevice(app).session(app, visit.getString("game"), edition, galNativeCoreName(app, core),
                        visit.getString("folder"), core.runner)
                }.setForeground(true)
                "pause" -> sessions[token]?.setForeground(false)
                "frame" -> sessions[token]?.firstFrame()
                "failed" -> sessions.remove(token)?.finish("内核已退出，未收到存档写回确认。")
                else -> throw IllegalArgumentException("未知的核心消息")
            }
        }
        return ok
    }
}

private fun copyBounded(input: InputStream, out: java.io.OutputStream?, limit: Long, checkActive: () -> Unit = {}): Long {
    val buffer = ByteArray(64 * 1024)
    var bytes = 0L
    while (true) {
        checkActive()
        val n = input.read(buffer)
        if (n < 0) return bytes
        bytes += n
        require(bytes <= limit) { "核心存档超出容量。" }
        out?.write(buffer, 0, n)
    }
}

internal fun requireNativeSaveArchive(file: File, checkActive: () -> Unit = {}): Int {
    var remain = 768L shl 20
    var count = 0
    // ZipFile checks the central directory as well, including a valid empty snapshot.
    val expected = java.util.zip.ZipFile(file).use { it.size().also { count -> require(count <= 20000) } }
    ZipInputStream(file.inputStream().buffered()).use { zip ->
        while (true) {
            val e = zip.nextEntry ?: break
            require(++count <= 20000 && !e.isDirectory && e.name.length <= 4096 &&
                e.name.substringBefore('/') in setOf("engine", "savedata") && '/' in e.name &&
                e.name.split('/').all { it.isNotEmpty() && it != "." && it != ".." &&
                    it.none { c -> c == '\\' || c == ':' || c.isISOControl() } })
            remain -= copyBounded(zip, null, remain, checkActive)
        }
    }
    require(count == expected)
    return count
}
