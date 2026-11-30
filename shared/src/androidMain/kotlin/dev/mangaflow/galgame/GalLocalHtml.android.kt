package dev.mangaflow.galgame

import android.app.Activity
import android.content.Context
import android.content.Intent
import dev.mangaflow.platform.PlatformContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.security.MessageDigest

internal data class GalHtmlRelease(val entry: String? = null, val identity: String? = null, val limitation: String? = null)

internal val galHtmlBlockedExtensions = setOf("exe", "dll", "node", "bat", "sh", "apk", "so", "pem", "key")

private val htmlNodeOnly = Regex("""(?:<script[^>]*\bsrc\s*=\s*["'][^"']+\.node\b|(?:^|[;\n])\s*(?:const|let|var)\s+\w+\s*=\s*require\s*\(\s*["'](?:electron|nw\.gui|child_process|ffi-napi|[^"']+\.node)["'])""", setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE))
private val enabledRpgPlugin = Regex("""["']name["']\s*:\s*["']([^"'\\/]{1,128})["']\s*,\s*["']status["']\s*:\s*true""")

internal data class GalHtmlLayout(val entry: String, val tyrano: Boolean, val mz: Boolean, val ambiguous: Boolean) {
    val base = entry.substringBeforeLast('/', "")
}

internal class GalHtmlInput(val length: Long?, val open: () -> InputStream)
private const val multipleHtmlReleases = "目录里有多个网页发行版，请选择其中一个游戏目录。"

/** This discovery reads directory metadata. The subsequently verified scripts can come from a sealed snapshot. */
internal suspend fun findGalHtmlLayouts(files: AndroidGalGameFiles): List<GalHtmlLayout> {
    val layouts = mutableListOf<GalHtmlLayout>()
    for (base in listOf("", "www/")) {
        val index = files.resolve(base + "index.html")?.takeUnless { it.directory } ?: continue
        val mv = files.resolve(base + "js/rpg_core.js")?.directory == false
        val mz = files.resolve(base + "js/rmmz_core.js")?.directory == false
        val tyrano = files.resolve(base + "tyrano")?.directory == true && files.resolve(base + "data/system/Config.tjs")?.directory == false
        if (tyrano || mv || mz) layouts += GalHtmlLayout(index.path, tyrano, mz, mv && mz)
    }
    return layouts
}

internal suspend fun inspectGalLocalHtml(context: Context, folder: GalFolder): GalHtmlRelease? {
    val files = androidGalGameFiles(context, folder.uri)
    val layouts = findGalHtmlLayouts(files)
    if (layouts.isEmpty()) return null
    val layout = layouts.singleOrNull()?.takeUnless { it.ambiguous } ?: return GalHtmlRelease(limitation = multipleHtmlReleases)
    return inspectGalHtmlScripts(layout) { relative ->
        val path = if (layout.base.isEmpty()) relative else "${layout.base}/$relative"
        files.resolve(path)?.takeUnless { it.directory }?.let { file -> GalHtmlInput(file.length) { files.open(file) } }
    }
}

internal suspend fun inspectGalHtmlScripts(layout: GalHtmlLayout, resolve: suspend (String) -> GalHtmlInput?): GalHtmlRelease {
    val required = if (layout.tyrano) listOf("index.html", "data/system/Config.tjs", "data/scenario/first.ks")
        else listOf("index.html", "data/System.json", "js/plugins.js", if (layout.mz) "js/rmmz_core.js" else "js/rpg_core.js")
    val digest = MessageDigest.getInstance("SHA-256")
    var inspectedBytes = 0L
    suspend fun script(relative: String, maxBytes: Int): String? {
        val item = resolve(relative) ?: return null
        if ((item.length ?: 0) > maxBytes) return null
        val content = item.open().use { input ->
            val buffer = ByteArray(32 * 1024)
            val bytes = ByteArrayOutputStream()
            while (true) {
                currentCoroutineContext().ensureActive()
                val size = input.read(buffer)
                if (size < 0) break
                if (bytes.size() + size > maxBytes) return null
                inspectedBytes += size
                if (inspectedBytes > 64L * 1024 * 1024) return null
                bytes.write(buffer, 0, size)
            }
            bytes.toByteArray()
        }
        digest.update(relative.toByteArray(Charsets.UTF_8))
        digest.update(0.toByte())
        digest.update(content.size.toString().toByteArray(Charsets.US_ASCII))
        digest.update(0.toByte())
        digest.update(content)
        return content.toString(Charsets.UTF_8)
    }
    for (path in required) {
        val content = script(path, 8 * 1024 * 1024) ?: return GalHtmlRelease(limitation = "网页发行版缺少可读取的 $path。")
        if (path == "index.html" && htmlNodeOnly.containsMatchIn(content)) {
            return GalHtmlRelease(limitation = "此发行版需要桌面 NW.js 或 Node 扩展。")
        }
        if (path == "js/plugins.js") {
            val plugins = enabledRpgPlugin.findAll(content).map { it.groupValues[1] }.distinct().take(129).toList()
            if (plugins.size > 128) return GalHtmlRelease(limitation = "启用的 RPG Maker 插件过多，尚未核实此版本。")
            for (plugin in plugins) {
                val source = script("js/plugins/$plugin.js", 4 * 1024 * 1024)
                    ?: return GalHtmlRelease(limitation = "无法核实网页发行版的插件 $plugin。")
                if (htmlNodeOnly.containsMatchIn(source) && !source.contains("isNwjs") && !source.contains("typeof require"))
                    return GalHtmlRelease(limitation = "插件 $plugin 依赖桌面 Node 运行环境。")
            }
        }
    }
    return GalHtmlRelease(layout.entry, digest.digest().joinToString("") { "%02x".format(it) })
}

internal suspend fun launchGalLocalHtml(context: PlatformContext, game: GalGame): GalLaunchResult {
    val folder = game.folderUri ?: return GalLaunchResult(GalLaunchStatus.INVALID_ENTRY, "请重新选择游戏目录。")
    val edition = game.androidEdition ?: return GalLaunchResult(GalLaunchStatus.INVALID_ENTRY, "请重新识别游戏的发行版。")
    val entry = edition.htmlEntry ?: return GalLaunchResult(GalLaunchStatus.INVALID_ENTRY, "此发行版没有浏览器入口。")
    return withContext(Dispatchers.Main.immediate) {
        val intent = Intent(context, GalLocalHtmlActivity::class.java)
            .putExtra("folder", folder).putExtra("entry", entry).putExtra("identity", edition.htmlIdentity)
            .putExtra("game", game.id).putExtra("title", game.title).putExtra("engine", game.engine.name)
        if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        GalLaunchResult(GalLaunchStatus.OPENING, "正在打开本地游戏。")
    }
}
