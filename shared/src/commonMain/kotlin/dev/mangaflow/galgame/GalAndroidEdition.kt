package dev.mangaflow.galgame

import dev.mangaflow.json.JSONObject
import dev.mangaflow.platform.PlatformContext

/** Observations about this installation. A successful scan is not evidence of play. */
internal data class GalAndroidEdition(
    val nativeRunner: GalRunner? = null,
    val renpyVersion: String? = null,
    val htmlEntry: String? = null,
    val htmlIdentity: String? = null,
    val windowsExecutables: Map<String, String> = emptyMap(),
    val limitation: String? = null,
    val needsKiri16: Boolean = false,
) {
    fun toJson(): JSONObject = JSONObject().put("native", nativeRunner?.name)
        .put("renpy", renpyVersion).put("html", htmlEntry).put("htmlIdentity", htmlIdentity)
        .put("windows", JSONObject().apply { windowsExecutables.forEach { (path, machine) -> put(path, machine) } })
        .put("limitation", limitation).put("needsKiri16", needsKiri16)
}

internal fun readGalAndroidEdition(json: JSONObject?): GalAndroidEdition? {
    if (json == null) return null
    val machines = json.optJSONObject("windows")
    val executables = buildMap {
        machines?.let { entries ->
            entries.keys().asSequence().take(128).forEach { path ->
                val value = entries.optString(path)
                if (galRelativePath(path) == path && value in setOf("x86", "x64")) put(path, value)
            }
        }
    }
    return GalAndroidEdition(
        nativeRunner = GalRunner.entries.firstOrNull { it.name == json.optString("native") &&
            it in setOf(GalRunner.KIRIKIRI_NATIVE, GalRunner.ONS_NATIVE) },
        renpyVersion = json.optString("renpy", null)?.takeIf { it.length in 1..40 },
        htmlEntry = galRelativePath(json.optString("html", null)),
        htmlIdentity = json.optString("htmlIdentity", null)?.takeIf { it.matches(Regex("[a-f0-9]{64}")) },
        windowsExecutables = executables, limitation = json.optString("limitation", null)?.take(240),
        needsKiri16 = json.optBoolean("needsKiri16"),
    )
}

internal val GalRunner.inKayo: Boolean get() = when (this) {
    GalRunner.KIRIKIRI_WEB, GalRunner.KIRIKIRI_NATIVE, GalRunner.ONS_NATIVE, GalRunner.RENPY, GalRunner.LOCAL_HTML -> true
    else -> false
}

internal fun GalGame.playLabel(): String = if (needsRunnerSetup()) "选择运行方式" else when (val route = resolveGalRunner(this)) {
    GalRunner.AUTO -> if (hasWindowsFolder) "选择启动文件" else "开始游戏"
    GalRunner.ANDROID_APP -> "打开安卓版"
    GalRunner.KIRIKIRI_NATIVE -> if (androidEdition?.needsKiri16 == true) "准备 16 KiB 吉里吉里" else "开始游戏"
    GalRunner.ENGINEHOST, GalRunner.WINLATOR, GalRunner.PPSSPP, GalRunner.HITODE -> "用 ${route.title} 打开"
    else -> "开始游戏"
}

internal expect suspend fun refreshGalAndroidFolder(context: PlatformContext, game: GalGame): GalFolder?
internal expect suspend fun protectGalCoreSwitch(context: PlatformContext, game: GalGame)
