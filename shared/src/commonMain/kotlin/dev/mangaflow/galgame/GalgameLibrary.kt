package dev.mangaflow.galgame

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.platform.randomUuid
import dev.mangaflow.platform.storage.preferences
import dev.mangaflow.platform.wallTimeMillis
import dev.mangaflow.json.JSONArray
import dev.mangaflow.json.JSONObject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import dev.mangaflow.net.HttpUrl.Companion.toHttpUrlOrNull
import dev.mangaflow.ui.platform.PlatformNotices

internal enum class GalView(val title: String) {
    DISCOVER("发现"), STAGE("舞台"), LIBRARY("游戏库"), RECENT("最近"), FAVORITES("收藏")
}

internal enum class GalEngine(val title: String) {
    UNKNOWN("未识别"), KIRIKIRI("吉里吉里"), RENPY("Ren’Py"), NSCRIPTER("ONS / NScripter"),
    TYRANO("Tyrano"), ARTEMIS("Artemis"), SIGLUS("Siglus"), RPG_MAKER("RPG Maker"),
    BGI("BGI / Ethornell"), CMVS("CMVS"), FVP("FVP")
}

internal enum class GalRunner(val title: String, val releasePage: String? = null) {
    AUTO("自动选择"), WINDOWS("Windows 本地启动"),
    WINDOWS_JAPANESE("Windows 日语转区"),
    KIRIKIRI_WEB("吉里吉里 · 漫流内运行"),
    ENGINEHOST("Enginehost", "https://github.com/mytop-project/enginehost/releases/tag/v0.1.5-dev.702"),
    WINLATOR("Winlator-CN", "https://github.com/hostei33/winlator-cn/releases/tag/v0.4.11.2"),
    STEAM("Steam", "https://github.com/utkarshdalal/GameNative/releases/tag/v1.4.1")
}

internal data class GalGame(
    val id: String,
    val title: String,
    val folderUri: String? = null,
    val executable: String? = null,
    val engine: GalEngine = GalEngine.UNKNOWN,
    val runner: GalRunner = GalRunner.AUTO,
    val steamId: Int? = null,
    val cover: String? = null,
    val artwork: String? = null,
    val synopsis: String = "",
    val bangumiId: Int? = null,
    val favorite: Boolean = false,
    val addedAt: Long = 0L,
    val lastOpenedAt: Long = 0L,
    val onlineSource: GalSource? = null,
    val onlinePage: String? = null,
    val browserPlayable: Boolean = false,
    val playtimeMillis: Long = 0L,
    val saveFolderUri: String? = null,
    val localeLauncherUri: String? = null,
)

internal data class GalFolder(
    val uri: String,
    val title: String,
    val engine: GalEngine,
    val executables: List<String>,
    val cover: String?,
    val artwork: String?,
    val runnerPathAvailable: Boolean = true,
)

internal enum class GalLaunchStatus { STARTED, HANDED_OFF, RUNNER_MISSING, SETUP_REQUIRED, INVALID_ENTRY, FAILED }

internal data class GalLaunchResult(
    val status: GalLaunchStatus,
    val message: String,
    val session: GalRunningSession? = null,
)

internal expect val galPlatformAvailable: Boolean
internal expect fun galPlatformRunners(): List<GalRunner>
internal expect suspend fun inspectGalFolder(context: PlatformContext, uri: String): GalFolder
internal expect suspend fun launchGalGame(context: PlatformContext, game: GalGame, runner: GalRunner): GalLaunchResult
internal expect fun openGalRunnerSetup(context: PlatformContext, game: GalGame, runner: GalRunner): Boolean
internal expect fun retainGalArtwork(context: PlatformContext, uri: String)

internal fun resolveGalRunner(game: GalGame): GalRunner = when {
    game.runner != GalRunner.AUTO -> game.runner
    game.steamId != null && game.folderUri == null -> GalRunner.STEAM
    platformKind == PlatformKind.DESKTOP -> GalRunner.WINDOWS
    game.engine == GalEngine.UNKNOWN -> GalRunner.WINLATOR
    game.engine in setOf(GalEngine.KIRIKIRI, GalEngine.RENPY, GalEngine.NSCRIPTER, GalEngine.TYRANO,
        GalEngine.RPG_MAKER, GalEngine.BGI, GalEngine.CMVS) -> GalRunner.ENGINEHOST
    else -> GalRunner.WINLATOR
}

internal fun GalRunner.displayTitle(): String =
    if (this == GalRunner.STEAM && platformKind == PlatformKind.ANDROID) "GameNative · Steam" else title

internal fun galGameArt(url: String): String? = url.trim().takeIf { it.length in 1..2048 }
    ?.toHttpUrlOrNull()?.takeIf { it.isHttps && it.username.isEmpty() && it.password.isEmpty() }?.toString()

internal fun galRelativePath(value: String?): String? {
    val path = value?.trim()?.replace('\\', '/')?.takeIf { it.isNotBlank() } ?: return null
    val parts = path.split('/')
    return path.takeIf { it.length <= 1024 && parts.all { part ->
        part.isNotEmpty() && part != "." && part != ".." && part.none { char -> char == ':' || char.isISOControl() }
    } }
}

internal fun detectGalEngine(paths: List<String>): GalEngine {
    val files = paths.map { it.replace('\\', '/').lowercase() }
    val names = files.map { it.substringAfterLast('/') }.toSet()
    return when {
        files.any { it.startsWith("renpy/") || it.contains("/renpy/") || it.endsWith(".rpyc") || it.endsWith(".rpa") } -> GalEngine.RENPY
        names.any { it.endsWith(".xp3") } || "startup.tjs" in names -> GalEngine.KIRIKIRI
        names.any { it in setOf("nscript.dat", "nscr_sec.dat", "0.txt", "00.txt") } &&
            ("nscript.dat" in names || "nscr_sec.dat" in names || names.any { it.endsWith(".nsa") || it.endsWith(".sar") }) -> GalEngine.NSCRIPTER
        "gameexe.dat" in names && "scene.pck" in names -> GalEngine.SIGLUS
        files.any { it.contains("tyrano/plugins/") || it.endsWith("tyrano.js") } -> GalEngine.TYRANO
        names.any { it.endsWith(".rgssad") || it.endsWith(".rgss2a") || it.endsWith(".rgss3a") || it in setOf("rpg_core.js", "rmmz_core.js", "rpg_rt.ldb") } -> GalEngine.RPG_MAKER
        names.any { it == "bgi.exe" || it == "buriko.exe" || it == "ethornell.exe" } -> GalEngine.BGI
        names.any { it == "cmvs32.exe" || it == "cmvs64.exe" } -> GalEngine.CMVS
        names.any { it.endsWith(".hcb") } -> GalEngine.FVP
        "system.ini" in names && names.any { it.endsWith(".pfs") || it.endsWith(".pf8") } -> GalEngine.ARTEMIS
        else -> GalEngine.UNKNOWN
    }
}

internal fun rankGalExecutables(paths: List<String>, title: String): List<String> {
    val folderKey = title.lowercase().filter(Char::isLetterOrDigit)
    fun score(relative: String): Int {
        val name = relative.substringAfterLast('/').lowercase().removeSuffix(".exe")
        val key = name.filter(Char::isLetterOrDigit)
        val rank = when {
            listOf("setup", "install", "unins", "redist", "dxsetup", "config", "patch", "update", "crash", "repair")
                .any { key.startsWith(it) } -> 0
            key.isNotEmpty() && key == folderKey -> 100
            key in setOf("game", "start", "main", "launcher", "bgi", "siglusengine", "cmvs32", "cmvs64") -> 80
            else -> 50
        }
        return rank - relative.count { it == '/' }.coerceAtMost(9)
    }
    return paths.asSequence().mapNotNull(::galRelativePath).filter { it.endsWith(".exe", ignoreCase = true) }
        .distinct().sortedWith(compareByDescending<String>(::score).thenBy { it.lowercase() }).take(36).toList()
}

internal fun suggestedGalExecutable(paths: List<String>): String? = paths.singleOrNull()?.takeUnless {
    val leaf = it.substringAfterLast('/').lowercase()
    listOf("setup", "install", "unins", "redist", "dxsetup", "config", "patch", "update", "crash", "repair")
        .any(leaf::startsWith)
}

internal fun encodeGalGame(game: GalGame): JSONObject = JSONObject()
    .put("id", game.id).put("title", game.title).put("folder", game.folderUri).put("exe", game.executable)
    .put("engine", game.engine.name).put("runner", game.runner.name).put("steam", game.steamId ?: 0)
    .put("cover", game.cover).put("artwork", game.artwork).put("synopsis", game.synopsis)
    .put("bangumi", game.bangumiId ?: 0).put("favorite", game.favorite)
    .put("added", game.addedAt).put("opened", game.lastOpenedAt)
    .put("onlineSource", game.onlineSource?.name).put("onlinePage", game.onlinePage).put("browserPlayable", game.browserPlayable)
    .put("playtime", game.playtimeMillis).put("saveFolder", game.saveFolderUri).put("localeLauncher", game.localeLauncherUri)

internal fun decodeGalGame(entry: JSONObject): GalGame = GalGame(
    id = entry.optString("id").also { require(it.isNotBlank()) },
    title = entry.optString("title"), folderUri = entry.optString("folder", null),
    executable = galRelativePath(entry.optString("exe", null)),
    engine = GalEngine.entries.firstOrNull { it.name == entry.optString("engine") } ?: GalEngine.UNKNOWN,
    runner = GalRunner.entries.firstOrNull { it.name == entry.optString("runner") } ?: GalRunner.AUTO,
    steamId = entry.optInt("steam").takeIf { it > 0 }, cover = entry.optString("cover", null),
    artwork = entry.optString("artwork", null), synopsis = entry.optString("synopsis"),
    bangumiId = entry.optInt("bangumi").takeIf { it > 0 }, favorite = entry.optBoolean("favorite"),
    addedAt = entry.optLong("added"), lastOpenedAt = entry.optLong("opened"),
    onlineSource = GalSource.entries.firstOrNull { it.name == entry.optString("onlineSource") },
    onlinePage = entry.optString("onlinePage", null), browserPlayable = entry.optBoolean("browserPlayable"),
    playtimeMillis = entry.optLong("playtime").coerceAtLeast(0),
    saveFolderUri = entry.optString("saveFolder", null),
    localeLauncherUri = entry.optString("localeLauncher", null),
)

internal class GalGameLibrary(private val context: PlatformContext) {
    val downloads = GalDownloadCenter(context)
    private val prefs by lazy { preferences(context, "galgame_library_v1") }
    private val writeLock = Mutex()
    private val saveLock = Mutex()
    private val sessionScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    var activeSessions by mutableStateOf<Set<String>>(emptySet())
        private set
    var activeSaveGame by mutableStateOf<String?>(null)
        private set
    var items by mutableStateOf<List<GalGame>?>(null)
        private set
    var loaded by mutableStateOf(false)
        private set
    val unreadable: Boolean get() = loaded && items == null

    suspend fun load() = writeLock.withLock {
        if (loaded) return@withLock
        items = withContext(Dispatchers.IO) { runCatching { readGames(prefs.getString("games", null)) }.getOrNull() }
        loaded = true
    }

    fun matchFolder(uri: String, executable: String? = null): GalGame? {
        val matches = items.orEmpty().filter { game ->
            game.folderUri?.trimEnd('/')?.equals(uri.trimEnd('/'), ignoreCase = platformKind == PlatformKind.DESKTOP) == true
        }
        if (executable == null) return matches.singleOrNull()
        return matches.firstOrNull { it.executable.equals(executable, ignoreCase = platformKind == PlatformKind.DESKTOP) }
    }

    fun newGame(title: String) = GalGame(randomUuid(), title.take(200), addedAt = wallTimeMillis())

    suspend fun save(game: GalGame) = mutate { current ->
        if (current.none { it.id == game.id }) current + game
        else current.map { entry ->
            if (entry.id != game.id) entry else game.copy(
                lastOpenedAt = maxOf(game.lastOpenedAt, entry.lastOpenedAt),
                playtimeMillis = entry.playtimeMillis,
                saveFolderUri = entry.saveFolderUri,
            )
        }
    }

    suspend fun saveBatch(games: List<GalGame>) = mutate { current ->
        val ids = current.mapTo(hashSetOf()) { it.id }
        val folders = current.mapNotNullTo(hashSetOf()) { it.folderUri?.galFolderKey() }
        current + games.filter { game ->
            val folder = game.folderUri?.galFolderKey()
            if (game.id in ids || (folder != null && folder in folders)) false
            else {
                ids += game.id
                if (folder != null) folders += folder
                true
            }
        }
    }

    private fun String.galFolderKey(): String = trimEnd('/').let {
        if (platformKind == PlatformKind.DESKTOP) it.lowercase() else it
    }

    fun onlineEntry(game: GalOnlineGame): GalGame? = items.orEmpty().findOnline(game)

    suspend fun addOnline(game: GalOnlineGame, favorite: Boolean = false) = mutate { current ->
        val existing = current.findOnline(game)
        if (existing == null) current + game.asGame().copy(addedAt = wallTimeMillis(), favorite = favorite)
        else current.map { entry ->
            if (entry.id != existing.id) entry else entry.copy(
                cover = entry.cover ?: game.cover,
                artwork = entry.artwork ?: game.artwork,
                synopsis = entry.synopsis.ifBlank { game.synopsis },
                onlineSource = entry.onlineSource ?: game.source,
                onlinePage = entry.onlinePage ?: game.pageUrl,
                browserPlayable = entry.browserPlayable || game.browserPlayable,
                favorite = entry.favorite || favorite,
            )
        }
    }

    private fun List<GalGame>.findOnline(game: GalOnlineGame): GalGame? = firstOrNull { entry ->
        entry.id == game.stageId || (entry.onlineSource == game.source && entry.onlinePage == game.pageUrl)
    }

    suspend fun toggleFavorite(id: String) = mutate { current ->
        current.map { if (it.id == id) it.copy(favorite = !it.favorite) else it }
    }

    suspend fun noteOpened(id: String) = mutate { current ->
        current.map { if (it.id == id) it.copy(lastOpenedAt = wallTimeMillis()) else it }
    }

    fun trackSession(id: String, session: GalRunningSession?) {
        if (session == null || id in activeSessions) return
        activeSessions = activeSessions + id
        sessionScope.launch {
            var recorded = 0L
            try {
                while (true) {
                    val finished = withTimeoutOrNull(30_000L) { session.completion.await() }
                    val elapsed = finished ?: session.elapsedMillis()
                    val increment = (elapsed - recorded).coerceAtLeast(0)
                    if (increment > 0) {
                        try {
                            mutate { current -> current.map { entry ->
                                if (entry.id != id) entry else entry.copy(playtimeMillis =
                                    entry.playtimeMillis + increment.coerceAtMost(Long.MAX_VALUE - entry.playtimeMillis))
                            } }
                            recorded = elapsed
                        } catch (failure: CancellationException) {
                            throw failure
                        } catch (_: Exception) {
                            if (finished != null) PlatformNotices.show("未能保存此次游玩时长。")
                        }
                    }
                    if (finished != null) break
                }
            } catch (failure: CancellationException) {
                throw failure
            } catch (_: Exception) {
                PlatformNotices.show("无法继续记录此次游玩时长。")
            } finally {
                activeSessions = activeSessions - id
            }
        }
    }

    suspend fun setSaveFolder(id: String, uri: String?) = withSaveOperation(id) { game ->
        val folder = uri?.let { prepareGalSaveFolder(context, game, it) }
        mutate { current -> current.map { if (it.id == id) it.copy(saveFolderUri = folder) else it } }
    }

    suspend fun saveBackups(gameId: String): List<GalSaveBackup> = saveLock.withLock {
        readGalSaveBackups(context, gameId)
    }

    suspend fun createSaveBackup(gameId: String): GalSaveBackup =
        withSaveOperation(gameId) { createGalSaveBackup(context, it) }

    suspend fun restoreSaveBackup(gameId: String, backupId: String): GalSaveBackup? =
        withSaveOperation(gameId) { restoreGalSaveBackup(context, it, backupId) }

    suspend fun exportSaveBackup(gameId: String, backupId: String, uri: String) =
        withSaveOperation(gameId) { exportGalSaveBackup(context, it, backupId, uri) }

    suspend fun importSaveBackup(gameId: String, uri: String): GalSaveBackup =
        withSaveOperation(gameId) { importGalSaveBackup(context, it, uri) }

    private suspend fun <T> withSaveOperation(id: String, operation: suspend (GalGame) -> T): T = saveLock.withLock {
        check(id !in activeSessions) { "请先退出游戏。" }
        val game = checkNotNull(items.orEmpty().firstOrNull { it.id == id }) { "找不到此游戏。" }
        activeSaveGame = id
        try {
            operation(game)
        } finally {
            activeSaveGame = null
        }
    }

    suspend fun remove(id: String) = mutate { current -> current.filterNot { it.id == id } }

    private suspend fun mutate(transform: (List<GalGame>) -> List<GalGame>) = writeLock.withLock {
        val current = checkNotNull(items) { "无法读取既有游戏库。" }
        val next = transform(current)
        if (next == current) return@withLock
        withContext(NonCancellable) {
            withContext(Dispatchers.IO) {
                val json = JSONArray()
                next.forEach { json.put(encodeGalGame(it)) }
                check(prefs.edit().putString("games", json.toString()).commit()) { "无法保存游戏库。" }
            }
            items = next
        }
    }

    private fun readGames(raw: String?): List<GalGame>? {
        if (raw == null) return emptyList()
        return runCatching {
            val entries = JSONArray(raw)
            List(entries.length()) { index ->
                decodeGalGame(entries.getJSONObject(index)).also { require(it.title.isNotBlank()) }
            }.distinctBy { it.id }
        }.getOrNull()
    }
}
