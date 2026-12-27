package dev.mangaflow.galgame

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.mangaflow.anime.sources.animePublicUrl
import dev.mangaflow.json.JSONArray
import dev.mangaflow.json.JSONObject
import dev.mangaflow.net.HttpUrl.Companion.toHttpUrlOrNull
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.platform.randomUuid
import dev.mangaflow.platform.storage.preferences
import dev.mangaflow.platform.wallTimeMillis
import dev.mangaflow.storage.MAX_OBSERVED_DAYS
import dev.mangaflow.storage.addObservedDuration
import dev.mangaflow.storage.readObservedDays
import dev.mangaflow.ui.platform.PlatformNotices
import dev.mangaflow.ui.platform.readDocumentText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.datetime.TimeZone

internal enum class GalView(val title: String) {
    DISCOVER("发现"), STAGE("舞台"), LIBRARY("游戏库"), RECENT("最近"), FAVORITES("收藏")
}

internal enum class GalEngine(val title: String) {
    UNKNOWN("未识别"), KIRIKIRI("吉里吉里"), RENPY("Ren’Py"), NSCRIPTER("ONS / NScripter"),
    TYRANO("Tyrano"), ARTEMIS("Artemis"), SIGLUS("Siglus"), RPG_MAKER("RPG Maker"),
    BGI("BGI / Ethornell"), CMVS("CMVS"), FVP("FVP"), REALLIVE("RealLive"),
    SYSTEM35("AliceSoft System 3.x"), SYSTEM4("AliceSoft System 4"), SHIINARIO("ShiinaRio")
}

internal enum class GalRunner(val title: String) {
    AUTO("自动选择"), WINDOWS("Windows 本地启动"),
    WINDOWS_JAPANESE("Windows 日语转区"),
    KIRIKIRI_WEB("Kayo · 吉里吉里 Web"),
    KIRIKIRI_NATIVE("Kayo · 吉里吉里原生"), ONS_NATIVE("Kayo · ONScripter"),
    RENPY("Kayo · Ren’Py"), LOCAL_HTML("Kayo · 本地网页"),
    ENGINEHOST("Enginehost"),
    WINLATOR("Winlator-CN"),
    HITODE("Hitode"),
    STEAM("Steam"),
    ANDROID_APP("Android 应用"),
    PPSSPP("PPSSPP"),
}

internal enum class GalPlayStatus(val title: String) {
    UNMARKED("未标记"), WANT_TO_PLAY("想玩"), PLAYING("游玩中"), COMPLETED("已通关"),
    PAUSED("搁置"), DROPPED("已弃置"),
}

internal enum class GalMetadataField(val title: String) {
    COVER("封面"), ARTWORK("横版原画"), SYNOPSIS("简介"),
}

internal data class GalCatalogReference(val source: GalSource, val page: String)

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
    val vndbId: String? = null,
    val aliases: List<String> = emptyList(),
    val playStatus: GalPlayStatus = GalPlayStatus.UNMARKED,
    val customTags: List<String> = emptyList(),
    val notes: String = "",
    val personalScore: Int? = null,
    val hidden: Boolean = false,
    val androidPackageName: String? = null,
    val androidSigningKey: String? = null,
    val pspDocumentUri: String? = null,
    val lockedMetadata: Set<GalMetadataField> = emptySet(),
    val autoSnapshotOnExit: Boolean = false,
    val catalogReference: GalCatalogReference? = null,
    val kirikiriWebCompatible: Boolean? = null,
    val androidEdition: GalAndroidEdition? = null,
    val androidVersionCode: Long? = null,
    val lastRequestAt: Long = 0L,
    val requestedRunner: GalRunner? = null,
    val lastHostSession: String? = null,
    val lastHostMillis: Long = 0L,
    val hostCounters: Map<String, Long> = emptyMap(),
    val preferEmbeddedWindow: Boolean = true,
    // Included in playtimeMillis. The latest hand-off remains editable until the next launch.
    val manualPlaytimeMillis: Long = 0L,
    val requestMinutes: Int = 0,
    val requestToken: String? = null,
    // Older versions did not issue a token. Only a known entry change retires that history.
    val requestRetired: Boolean = false,
    // Local observation only. Neither imported totals nor manual adjustments
    // carry evidence of when a game was actually running.
    val playDays: Map<String, Long> = emptyMap(),
    val hostDayCounters: Map<String, Map<String, Long>> = emptyMap(),
    val lastSettlement: GalPlaySettlement? = null,
)

/** Merge only the part of a cumulative sample accepted by the existing
 * lifetime counter. A replayed or stale receipt cannot move time across dates. */
private fun Map<String, Long>.withObservedPlay(
    days: Map<String, Long>, credited: Long, counted: Map<String, Long> = emptyMap(),
): Map<String, Long> {
    if (credited <= 0L || days.isEmpty()) return this
    val updated = toMutableMap()
    var remaining = credited
    for (date in days.keys.sortedDescending()) {
        val increment = days.getValue(date) - (counted[date] ?: 0L)
        if (increment <= 0L) continue
        val previous = updated[date] ?: 0L
        val applied = minOf(increment, remaining, Long.MAX_VALUE - previous)
        updated[date] = previous + applied
        remaining -= applied
        if (remaining <= 0L) break
    }
    return if (updated.size <= MAX_OBSERVED_DAYS) updated
        else updated.keys.sortedDescending().take(MAX_OBSERVED_DAYS).associateWith { updated.getValue(it) }
}

/** If a recovered host sample has moved old minutes to a different date, clipping that
 * difference to the new increment would invent a date. Keep the lifetime increment only. */
private fun Map<String, Long>.consistentAdvance(prior: Map<String, Long>, credited: Long): Boolean {
    var remaining = credited
    for ((day, value) in this) {
        val delta = value - (prior[day] ?: 0L)
        if (delta !in 0L..remaining) return false
        remaining -= delta
    }
    return true
}

internal val GalGame.manualRequestRunner: GalRunner?
    get() = if (requestRetired || lastRequestAt <= lastOpenedAt || lastRequestAt <= 0L) null else when (requestedRunner) {
        GalRunner.ANDROID_APP, GalRunner.PPSSPP, GalRunner.ENGINEHOST, GalRunner.WINLATOR,
        GalRunner.WINDOWS_JAPANESE -> requestedRunner
        else -> null
    }

// Session and backup counters advance independently. Only a concurrent change
// to fields owned by the open editor invalidates its baseline.
internal fun GalGame.sameEditorFields(other: GalGame): Boolean =
    sameLaunchSettings(other) && addedAt == other.addedAt && hidden == other.hidden &&
        title == other.title && cover == other.cover && artwork == other.artwork && synopsis == other.synopsis &&
        aliases == other.aliases && vndbId == other.vndbId && bangumiId == other.bangumiId &&
        onlineSource == other.onlineSource && onlinePage == other.onlinePage && browserPlayable == other.browserPlayable &&
        lockedMetadata == other.lockedMetadata && catalogReference == other.catalogReference

internal fun GalGame.sameRecordFields(other: GalGame): Boolean =
    id == other.id && addedAt == other.addedAt && playStatus == other.playStatus && customTags == other.customTags &&
        notes == other.notes && personalScore == other.personalScore && hidden == other.hidden && lockedMetadata == other.lockedMetadata

internal class GalLibraryConflict(message: String) : IllegalStateException(message)

internal data class GalManualAdjustment(val original: GalGame, val minutes: Int)

private fun GalGame.samePlayEntry(prior: GalGame): Boolean =
    id == prior.id && addedAt == prior.addedAt && runner == prior.runner && steamId == prior.steamId &&
        folderUri == prior.folderUri && executable == prior.executable && localeLauncherUri == prior.localeLauncherUri &&
        androidPackageName == prior.androidPackageName && androidVersionCode == prior.androidVersionCode &&
        androidSigningKey == prior.androidSigningKey && pspDocumentUri == prior.pspDocumentUri &&
        androidEdition?.htmlEntry == prior.androidEdition?.htmlEntry && sameSaveEnvironment(prior)

// Comparison only. A library root plus "bin/game.exe" and its nested "bin" root
// plus "game.exe" can refer to the same running program.
private fun GalGame.desktopPlayKey(): String? {
    val folder = folderUri?.galFolderKey() ?: return null
    val file = galEntryKey(executable) ?: return null
    return folder.replace('\\', '/').trimEnd('/').lowercase() + "/" + file
}

internal fun GalGame.sameManualRequest(prior: GalGame): Boolean =
    samePlayEntry(prior) && requestToken == prior.requestToken && requestRetired == prior.requestRetired &&
        lastRequestAt == prior.lastRequestAt &&
        manualRequestRunner == prior.manualRequestRunner && requestMinutes == prior.requestMinutes

private fun GalGame.adjustRequestTime(change: GalManualAdjustment?): GalGame {
    if (change == null) return this
    check(manualRequestRunner != null && sameManualRequest(change.original)) {
        "启动记录或版本已变化，请重新打开游玩记录再补记。"
    }
    val previous = requestMinutes * 60_000L
    val added = change.minutes * 60_000L
    check(change.minutes >= 0 && previous in 0L..manualPlaytimeMillis && manualPlaytimeMillis <= playtimeMillis &&
        playtimeMillis - previous <= Long.MAX_VALUE - added) { "请检查补记时长。" }
    return copy(requestMinutes = change.minutes, manualPlaytimeMillis = manualPlaytimeMillis - previous + added,
        playtimeMillis = playtimeMillis - previous + added)
}

internal data class GalFolder(
    val uri: String,
    val title: String,
    val engine: GalEngine,
    val executables: List<String>,
    val cover: String?,
    val artwork: String?,
    val runnerPathAvailable: Boolean = true,
    val kirikiriWebCompatible: Boolean = false,
    val androidEdition: GalAndroidEdition? = null,
    val preferredWindowsExecutable: String? = null,
)

internal enum class GalLaunchStatus { STARTED, OPENING, HANDED_OFF, RUNNER_MISSING, SETUP_REQUIRED, INVALID_ENTRY, FAILED }

internal data class GalLaunchResult(
    val status: GalLaunchStatus,
    val message: String,
    val session: GalRunningSession? = null,
)

internal expect val galPlatformAvailable: Boolean
internal expect suspend fun inspectGalFolder(context: PlatformContext, uri: String): GalFolder
internal expect suspend fun launchGalGame(
    context: PlatformContext, game: GalGame, runner: GalRunner, request: GalLaunchRequest,
): GalLaunchResult
internal expect fun retainGalArtwork(context: PlatformContext, uri: String)

private val galEnginehostFamilies = setOf(GalEngine.KIRIKIRI, GalEngine.RENPY, GalEngine.NSCRIPTER, GalEngine.TYRANO,
    GalEngine.RPG_MAKER, GalEngine.BGI)
private const val GalAndroidLocalTree = "content://com.android.externalstorage.documents/tree/"

internal fun GalFolder.hasGalDeviceLaunchTarget(): Boolean = galPlatformAvailable && when (platformKind) {
    PlatformKind.DESKTOP -> galWindowsGameCandidates(executables).isNotEmpty()
    PlatformKind.ANDROID -> (runnerPathAvailable && engine in galEnginehostFamilies) || kirikiriWebCompatible ||
        androidEdition?.let { it.nativeRunner != null || it.needsKiri16 || it.renpyVersion != null || it.htmlIdentity != null ||
            uri.startsWith(GalAndroidLocalTree) && it.windowsExecutables.isNotEmpty() } == true
    PlatformKind.IOS -> false
}

internal fun galRunnersForGame(game: GalGame): List<GalRunner> {
    if (!galPlatformAvailable) return emptyList()
    val folder = game.folderUri.orEmpty()
    return when (platformKind) {
        PlatformKind.ANDROID -> buildList {
            if (galAndroidPackageName(game.androidPackageName) != null) add(GalRunner.ANDROID_APP)
            if (galPspDocumentUri(game.pspDocumentUri) != null) add(GalRunner.PPSSPP)
            val localTree = folder.startsWith(GalAndroidLocalTree)
            val managedFolder = folder.startsWith("file:") && (game.androidEdition != null || game.runner != GalRunner.WINLATOR)
            val inAppFolder = managedFolder || folder.startsWith("content://")
            val edition = game.androidEdition
            if (game.engine == GalEngine.KIRIKIRI && inAppFolder &&
                (game.kirikiriWebCompatible == true || game.kirikiriWebCompatible == null && game.runner == GalRunner.KIRIKIRI_WEB)) {
                add(GalRunner.KIRIKIRI_WEB)
            }
            if (inAppFolder && edition != null) {
                edition.nativeRunner?.let { add(it) }
                if (game.engine == GalEngine.KIRIKIRI && edition.nativeRunner == null && edition.needsKiri16)
                    add(GalRunner.KIRIKIRI_NATIVE)
                if (game.engine == GalEngine.RENPY && edition.renpyVersion != null) add(GalRunner.RENPY)
                if (edition.htmlEntry != null && edition.htmlIdentity != null) add(GalRunner.LOCAL_HTML)
            }
            if ((localTree || managedFolder) && game.engine in galEnginehostFamilies) add(GalRunner.ENGINEHOST)
            // Old Android releases could automatically assign Winlator to a downloaded Windows file: root.
            // A manually selected local tree and an existing explicit runner are required for the legacy tool.
            if (localTree && galWindowsExecutable(game.executable) &&
                (edition?.windowsExecutables?.get(game.executable) != null || game.runner == GalRunner.WINLATOR && edition == null))
                add(GalRunner.WINLATOR)
        }
        PlatformKind.DESKTOP -> buildList {
            if (folder.startsWith("file:", ignoreCase = true) && galWindowsExecutable(game.executable)) {
                add(GalRunner.WINDOWS)
                add(GalRunner.WINDOWS_JAPANESE)
            }
        }
        PlatformKind.IOS -> emptyList()
    }
}

internal fun resolveGalRunner(game: GalGame): GalRunner {
    val choices = galRunnersForGame(game)
    // Keep an explicit locale choice visible while its launcher is still being selected.
    return game.runner.takeIf { it in choices } ?: choices.firstOrNull {
        it != GalRunner.ENGINEHOST && it != GalRunner.WINLATOR && it != GalRunner.HITODE
    } ?: GalRunner.ENGINEHOST.takeIf { it in choices } ?: GalRunner.AUTO
}

internal fun GalGame.needsRunnerSetup(route: GalRunner = resolveGalRunner(this)): Boolean =
    runner == GalRunner.WINDOWS_JAPANESE && localeLauncherUri == null ||
        runner != GalRunner.AUTO && route != GalRunner.AUTO && runner != route

internal fun GalRunner.displayTitle(): String = title

private fun galWindowsExecutable(value: String?): Boolean = galRelativePath(value)?.endsWith(".exe", ignoreCase = true) == true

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
        files.any { it.startsWith("renpy/") || it.contains("/renpy/") || it.endsWith(".rpyc") || it.endsWith(".rpy") || it.endsWith(".rpa") } -> GalEngine.RENPY
        names.any { it.endsWith(".xp3") } || "startup.tjs" in names -> GalEngine.KIRIKIRI
        names.any { it in setOf("nscript.dat", "nscr_sec.dat", "nscript.___", "onscript.nt2", "onscript.nt3") } ||
            names.any { it == "0.txt" || it == "00.txt" } && names.any { it.endsWith(".nsa") || it.endsWith(".sar") } -> GalEngine.NSCRIPTER
        "gameexe.dat" in names && "scene.pck" in names -> GalEngine.SIGLUS
        files.any { candidate ->
            candidate.endsWith("data/system/config.tjs") && candidate.removeSuffix("data/system/config.tjs").let { root ->
                "${root}index.html" in files && files.any { it.startsWith("${root}tyrano/") }
            }
        } -> GalEngine.TYRANO
        names.any { it.endsWith(".rgssad") || it.endsWith(".rgss2a") || it.endsWith(".rgss3a") || it in setOf("rpg_core.js", "rmmz_core.js", "rpg_rt.ldb") } -> GalEngine.RPG_MAKER
        names.any { it == "bgi.exe" || it == "buriko.exe" || it == "ethornell.exe" } &&
            names.any { it.endsWith(".arc") || it.endsWith(".bgi") } -> GalEngine.BGI
        names.any { it == "cmvs32.exe" || it == "cmvs64.exe" } -> GalEngine.CMVS
        names.any { it.endsWith(".hcb") } -> GalEngine.FVP
        "gameexe.ini" in names && (("reallive.exe" in names && "seen.txt" in names) ||
            names.any { Regex("seen[0-9]{4}\\.txt").matches(it) }) -> GalEngine.REALLIVE
        ("system40.ini" in names || "alicestart.ini" in names) && names.any { it.endsWith(".ain") && it != "system39.ain" } -> GalEngine.SYSTEM4
        "system39.ain" in names && names.any { it.endsWith("sa.ald") || it == "adisk.ald" } -> GalEngine.SYSTEM35
        "rio.ini" in names && names.any { it.endsWith(".war") } -> GalEngine.SHIINARIO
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
            isGalWindowsUtility(relative) -> 0
            key.isNotEmpty() && key == folderKey -> 100
            key in setOf("game", "start", "main", "launcher", "bgi", "siglusengine", "cmvs32", "cmvs64") -> 80
            else -> 50
        }
        return rank - relative.count { it == '/' }.coerceAtMost(9)
    }
    return paths.asSequence().mapNotNull(::galRelativePath).filter { it.endsWith(".exe", ignoreCase = true) }
        .distinct().sortedWith(compareByDescending<String>(::score).thenBy { it.lowercase() }).take(36).toList()
}

private val galWindowsUtilityPrefixes = listOf("setup", "install", "unins", "redist", "dxsetup", "dxwebsetup",
    "config", "patch", "update", "crash", "repair", "unitycrashhandler", "unitycrashreporter",
    "vcredist", "vc_redist", "dotnet-install", "unityshadercompiler", "unitypackage")

private val galWindowsDependencyFolders = setOf("_commonredist", "redist", "redistributables", "prerequisites")

private fun isGalWindowsUtility(path: String): Boolean {
    val parts = path.lowercase().split('/')
    return galWindowsUtilityPrefixes.any(parts.last()::startsWith) ||
        parts.dropLast(1).any(galWindowsDependencyFolders::contains)
}

internal fun galWindowsGameCandidates(paths: List<String>): List<String> =
    paths.mapNotNull(::galRelativePath).filter { galWindowsExecutable(it) && !isGalWindowsUtility(it) }.distinct()

internal val GalGame.hasWindowsFolder: Boolean
    get() = platformKind == PlatformKind.DESKTOP && folderUri?.startsWith("file:", ignoreCase = true) == true

internal fun suggestedGalExecutable(paths: List<String>, title: String = "", directoryEntries: List<String> = emptyList()): String? {
    val entries = galWindowsGameCandidates(paths)
    entries.singleOrNull()?.let { return it }
    val files = directoryEntries.map { it.lowercase() }.toSet()
    val unity = entries.filter { relative ->
        val stem = relative.substringBeforeLast('.').lowercase()
        val dataFolder = "${stem}_data/"
        val directory = relative.substringBeforeLast('/', "").lowercase().let { if (it.isEmpty()) "" else "$it/" }
        val player = "${directory}unityplayer.dll"
        (dataFolder in files || files.any { it.startsWith(dataFolder) }) && player in files
    }
    if (unity.isNotEmpty()) return unity.singleOrNull()
    val titleKey = title.lowercase().filter(Char::isLetterOrDigit)
    return entries.singleOrNull {
        titleKey.isNotEmpty() && it.substringAfterLast('/').substringBeforeLast('.').lowercase().filter(Char::isLetterOrDigit) == titleKey
    }
}

internal fun GalGame.withGalFolder(folder: GalFolder): GalGame {
    // Re-registering an archive must never silently move an existing record to a different executable.
    val retained = folderUri?.galFolderKey() == folder.uri.galFolderKey()
    val entry = if (retained) executable else galWindowsGameCandidates(folder.executables).singleOrNull()
    return copy(folderUri = folder.uri, executable = entry, engine = folder.engine,
        kirikiriWebCompatible = folder.kirikiriWebCompatible, androidEdition = folder.androidEdition,
        cover = if (GalMetadataField.COVER in lockedMetadata) cover else cover ?: folder.cover,
        artwork = if (GalMetadataField.ARTWORK in lockedMetadata) artwork else artwork ?: folder.artwork)
}

internal const val GAL_MAX_NOTES_LENGTH = 4_000
private const val GAL_LIBRARY_FORMAT = "kayo.galgame.library"
private const val GAL_LIBRARY_FORMAT_VERSION = 1
private const val GAL_LIBRARY_BACKUP_LIMIT = 8 * 1024 * 1024
private const val GAL_LIBRARY_BACKUP_GAMES = 10_000
private val galVndbIdPattern = Regex("v[1-9][0-9]{0,11}")

internal fun normalizedGalVndbId(value: String?): String? =
    value?.trim()?.lowercase()?.takeIf(galVndbIdPattern::matches)

internal fun normalizedGalAliases(values: List<String>): List<String> = normalizedGalLabels(values, 200, 32)

internal fun normalizedGalTags(values: List<String>): List<String> = normalizedGalLabels(values, 36, 32)

private fun normalizedGalLabels(values: List<String>, maxLength: Int, limit: Int): List<String> =
    if (values.isEmpty()) emptyList() else values.asSequence().map { it.trim().take(maxLength) }
        .filter { it.isNotEmpty() && it.none(Char::isISOControl) }.distinctBy { it.lowercase() }.take(limit).toList()

private fun JSONObject.galLabels(key: String): List<String> {
    val values = optJSONArray(key) ?: return emptyList()
    return List(values.length().coerceAtMost(32)) { values.opt(it) as? String ?: "" }
}

internal fun encodeGalGame(game: GalGame): JSONObject = JSONObject()
    .put("id", game.id).put("title", game.title).put("folder", game.folderUri).put("exe", game.executable)
    .put("engine", game.engine.name).put("runner", game.runner.name).put("steam", game.steamId ?: 0)
    .put("cover", game.cover).put("artwork", game.artwork).put("synopsis", game.synopsis)
    .put("bangumi", game.bangumiId ?: 0).put("favorite", game.favorite)
    .put("added", game.addedAt).put("opened", game.lastOpenedAt)
    .put("onlineSource", game.onlineSource?.name).put("onlinePage", game.onlinePage).put("browserPlayable", game.browserPlayable)
    .put("playtime", game.playtimeMillis).put("saveFolder", game.saveFolderUri).put("localeLauncher", game.localeLauncherUri)
    .put("vndb", game.vndbId).put("aliases", JSONArray(game.aliases))
    .put("playStatus", game.playStatus.name).put("tags", JSONArray(game.customTags))
    .put("notes", game.notes).put("score", game.personalScore).put("hidden", game.hidden)
    .put("androidPackage", game.androidPackageName).put("androidSigningKey", game.androidSigningKey)
    .put("pspDocument", game.pspDocumentUri)
    .put("kirikiriWebCompatible", game.kirikiriWebCompatible)
    .put("androidEdition", game.androidEdition?.toJson()).put("androidVersionCode", game.androidVersionCode)
    .put("lastRequestAt", game.lastRequestAt).put("requestedRunner", game.requestedRunner?.name)
    .apply {
        game.lastSettlement?.let { put("lastSettlement", it.encode()) }
        if (game.manualPlaytimeMillis > 0) put("manualPlaytime", game.manualPlaytimeMillis)
        if (game.playDays.isNotEmpty()) put("playDays", JSONObject(game.playDays))
        if (game.hostDayCounters.isNotEmpty()) put("hostDayCounters",
            JSONObject(game.hostDayCounters.mapValues { (_, days) -> JSONObject(days) }))
        if (game.requestMinutes > 0) put("requestMinutes", game.requestMinutes)
        if (game.requestToken != null) put("requestToken", game.requestToken)
        if (game.requestRetired) put("requestRetired", true)
    }
    .put("lastHostSession", game.lastHostSession).put("lastHostMillis", game.lastHostMillis)
    .put("hostCounters", JSONObject(game.hostCounters))
    .put("lockedMetadata", JSONArray(game.lockedMetadata.map { it.name }))
    .put("autoSnapshotOnExit", game.autoSnapshotOnExit)
    .put("preferEmbeddedWindow", game.preferEmbeddedWindow)
    .put("catalogReference", game.catalogReference?.let { JSONObject().put("source", it.source.name).put("page", it.page) })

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
    playDays = readObservedDays(entry.optJSONObject("playDays"),
        entry.optLong("playtime").coerceAtLeast(0L) - entry.manualTime()),
    saveFolderUri = entry.optString("saveFolder", null),
    localeLauncherUri = entry.optString("localeLauncher", null),
    vndbId = normalizedGalVndbId(entry.optString("vndb", null)),
    aliases = normalizedGalAliases(entry.galLabels("aliases")),
    playStatus = GalPlayStatus.entries.firstOrNull { it.name == entry.optString("playStatus") } ?: GalPlayStatus.UNMARKED,
    customTags = normalizedGalTags(entry.galLabels("tags")),
    notes = entry.optString("notes").take(GAL_MAX_NOTES_LENGTH),
    personalScore = entry.optInt("score").takeIf { it in 1..10 },
    hidden = entry.optBoolean("hidden"),
    androidPackageName = galAndroidPackageName(entry.optString("androidPackage", null)),
    androidSigningKey = galAndroidSigningKey(entry.optString("androidSigningKey", null)),
    pspDocumentUri = galPspDocumentUri(entry.optString("pspDocument", null)),
    kirikiriWebCompatible = if (entry.isNull("kirikiriWebCompatible")) null else entry.optBoolean("kirikiriWebCompatible"),
    androidEdition = readGalAndroidEdition(entry.optJSONObject("androidEdition")),
    androidVersionCode = entry.optLong("androidVersionCode").takeIf { it > 0L },
    lastRequestAt = entry.optLong("lastRequestAt").coerceAtLeast(0),
    requestedRunner = GalRunner.entries.firstOrNull { it.name == entry.optString("requestedRunner") },
    manualPlaytimeMillis = entry.manualTime(),
    requestMinutes = entry.optLong("requestMinutes").takeIf {
        it in 0L..Int.MAX_VALUE.toLong() && it <= entry.manualTime() / 60_000L
    }?.toInt() ?: 0,
    requestToken = entry.optString("requestToken", null)?.takeIf { it.length in 1..80 },
    requestRetired = entry.optBoolean("requestRetired"),
    lastHostSession = entry.optString("lastHostSession", null), lastHostMillis = entry.optLong("lastHostMillis").coerceAtLeast(0),
    lastSettlement = entry.readGalSettlement(),
    hostCounters = entry.optJSONObject("hostCounters")?.let { counters ->
        counters.keys().asSequence().filter { it.length in 1..80 }.associateWith { counters.optLong(it).coerceAtLeast(0) }
    }.orEmpty(),
    hostDayCounters = entry.optJSONObject("hostDayCounters")?.let { days ->
        val totals = entry.optJSONObject("hostCounters")
        days.keys().asSequence().filter { it.length in 1..80 }.associateWith { id ->
            readObservedDays(days.optJSONObject(id), totals?.optLong(id) ?: 0L)
        }.filterValues { it.isNotEmpty() }
    }.orEmpty(),
    lockedMetadata = entry.galLabels("lockedMetadata").let { names -> GalMetadataField.entries.filter { it.name in names }.toSet() },
    preferEmbeddedWindow = entry.optBoolean("preferEmbeddedWindow", true),
    autoSnapshotOnExit = entry.optBoolean("autoSnapshotOnExit") && !entry.optString("saveFolder").isBlank(),
    catalogReference = entry.optJSONObject("catalogReference")?.let { reference ->
        val source = GalSource.entries.firstOrNull { it.kind == GalSourceKind.METADATA && it.name == reference.optString("source") }
        source?.let { galProviderPage(it, reference.optString("page"))?.let { page -> GalCatalogReference(source, page) } }
    },
)

private fun JSONObject.manualTime(): Long =
    optLong("manualPlaytime").coerceIn(0L, optLong("playtime").coerceAtLeast(0L))

private fun GalGame.portableGame(): GalGame {
    fun cleanLink(page: String) = page.toHttpUrlOrNull()?.let { it.query == null && it.fragment == null } == true
    fun portableArt(value: String?): String? = value?.takeIf { it.length <= 2048 }?.let {
        runCatching { animePublicUrl(it) }.getOrNull()?.takeIf { url -> url.query == null && url.fragment == null }?.toString()
    }
    val source = onlineSource
    val page = if (source != null && onlinePage != null) {
        galProviderPage(source, onlinePage)?.takeIf(::cleanLink)
    } else null
    return copy(
        title = title.take(200), folderUri = null, executable = null, runner = GalRunner.AUTO, steamId = null,
        cover = portableArt(cover), artwork = portableArt(artwork), synopsis = synopsis.take(12_000),
        addedAt = addedAt.coerceAtLeast(0), lastOpenedAt = lastOpenedAt.coerceAtLeast(0),
        onlineSource = source.takeIf { page != null }, onlinePage = page,
        browserPlayable = page != null && source == GalSource.ITCH && browserPlayable,
        saveFolderUri = null, localeLauncherUri = null, androidPackageName = null, androidSigningKey = null, pspDocumentUri = null,
        kirikiriWebCompatible = null, androidEdition = null, androidVersionCode = null,
        lastHostSession = null, lastHostMillis = 0, hostCounters = emptyMap(), lastRequestAt = 0, requestedRunner = null,
        playDays = emptyMap(), hostDayCounters = emptyMap(), lastSettlement = null,
        requestToken = null, requestMinutes = 0, requestRetired = false,
        autoSnapshotOnExit = false, preferEmbeddedWindow = true,
        catalogReference = catalogReference?.takeIf { cleanLink(it.page) },
    )
}

internal class GalGameLibrary(private val context: PlatformContext) {
    val downloads = GalDownloadCenter(context)
    private val prefs by lazy { preferences(context, "galgame_library_v1") }
    private val writeLock = Mutex()
    private val saveLock = Mutex()
    private val sessionScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var sessions by mutableStateOf<Map<String, GalRunningSession>>(emptyMap())
    // Replaced atomically. A play button owns the window it actually described.
    val sessionSnapshot get() = sessions
    val activeSessions: Set<String> get() = sessions.keys

    fun runningGame(id: String): GalRunningSession? = sessions[id]?.takeUnless { it.finishing || it.completion.isCompleted }
    var activeSaveGame by mutableStateOf<String?>(null)
        private set
    var saveStorageRevision by mutableStateOf(0L)
        private set
    var autoSnapshotFailures by mutableStateOf<Map<String, String>>(emptyMap())
        private set
    // Publish rows and their indexes together, only after a successful read or commit.
    // Retain null for unreadable libraries so an empty browse pane can never authorize a write.
    private var published by mutableStateOf<GalLibrarySnapshot?>(null)
    private val unavailable by lazy { GalLibrarySnapshot(this, emptyList()) }
    val items: List<GalGame>? get() = published?.items
    val browseSnapshot get() = published ?: unavailable
    fun currentGame(id: String): GalGame? = published?.byId?.get(id)
    var loaded by mutableStateOf(false)
        private set
    val unreadable: Boolean get() = loaded && items == null

    suspend fun load() = readLibrary(retry = false)
    suspend fun retryLoad() = readLibrary(retry = true)

    private suspend fun readLibrary(retry: Boolean) = writeLock.withLock {
        // A retry queued behind a completed read or an edit must never replace it.
        if (loaded && (!retry || !unreadable)) return@withLock
        val (snapshot, failures) = withContext(Dispatchers.IO) {
            val rows = try {
                readGames(prefs.getString("games", null))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            ensureActive()
            val pending = rows.orEmpty().mapNotNull { game ->
                game.lastSettlement?.failure?.takeIf { game.autoSnapshotOnExit }?.let { game.id to it }
            }.toMap()
            rows?.let { GalLibrarySnapshot(this@GalGameLibrary, it) } to pending
        }
        published = snapshot
        autoSnapshotFailures = failures
        loaded = true
    }

    fun matchFolder(uri: String, executable: String?): GalGame? {
        val folder = uri.galFolderKey()
        val entry = galEntryKey(executable)
        return items.orEmpty().singleOrNull { game ->
            game.folderUri?.galFolderKey() == folder && galEntryKey(game.executable) == entry
        }
    }

    // The save guard may read a SAF provider. Release it before writing the library.
    // The write transaction checks both sides of the decision again.
    private suspend fun prepareLink(target: GalGame, decision: GalSaveLinkDecision) {
        withSaveOperation(decision.before) { current ->
            val folder = current.confirmedSaveLink(target, decision)
            galSaveRecoveryWarning(context, current)?.let { throw GalLibraryConflict(it) }
            if (folder != null) {
                val verified = try {
                    prepareGalSaveFolder(context, target, folder)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    throw GalLibraryConflict("原存档目录不可用或与新入口冲突。请检查权限，或解除关联后重新选择。")
                }
                if (verified != folder) throw GalLibraryConflict("原存档目录已指向其他位置，请重新选择。")
            }
        }
    }

    suspend fun rememberWindowsEntry(game: GalGame, executable: String, decision: GalSaveLinkDecision?): GalGame? {
        val path = galWindowsGameCandidates(listOf(executable)).singleOrNull() ?: return null
        val updated = game.copy(executable = path)
        save(updated, expected = game, decision = decision)
        return items.orEmpty().firstOrNull {
            it.sameEditorFields(updated) && it.saveFolderUri == game.saveFolderUri.takeUnless { decision?.keep == false }
        }
    }

    fun newGame(title: String) = GalGame(randomUuid(), title.take(200), addedAt = wallTimeMillis())

    fun canChangeLaunchTarget(stored: GalGame, update: GalGame): Boolean =
        update.sameLaunchSettings(stored) && update.samePlayEntry(stored) ||
            (!isStarting(stored.id) && stored.id !in activeSessions && stored.id != activeSaveGame &&
                stored.id !in failedPlaytimes && stored.id !in pendingHostWrites &&
                (platformKind != PlatformKind.ANDROID || !hasPendingGalHost(context, stored.id)))

    suspend fun save(game: GalGame, expected: GalGame? = null, inserting: Boolean = false,
        inspected: Boolean = false, decision: GalSaveLinkDecision? = null) {
        if (decision != null) prepareLink(game, decision)
        saveEntry(game, expected, inserting, inspected, decision)
        if (decision != null) {
            lastPlays.remove(game.id)
            autoSnapshotFailures = autoSnapshotFailures - game.id
        }
    }

    private suspend fun saveEntry(game: GalGame, expected: GalGame?, inserting: Boolean, inspected: Boolean,
        decision: GalSaveLinkDecision?) = mutate { current ->
        val prior = current.firstOrNull { it.id == game.id }
        if (inserting && prior != null) throw GalLibraryConflict("游戏库已有此记录，请重新打开作品。")
        if (expected != null && prior?.sameEditorFields(expected) != true)
            throw GalLibraryConflict("作品资料或启动设置已变化，请重新打开作品。")
        check(prior?.sameFolderEntry(game) == true || game.folderConflict(current) == null) {
            "这个游戏入口已在库中，请从原记录编辑或改选其他入口。"
        }
        val packageName = galAndroidPackageName(game.androidPackageName)
        val inspection = if (!inspected && prior != null && game.folderUri == prior.folderUri) prior else game
        val updated = game.copy(
            engine = inspection.engine, androidEdition = inspection.androidEdition,
            kirikiriWebCompatible = inspection.kirikiriWebCompatible,
            vndbId = normalizedGalVndbId(game.vndbId), aliases = normalizedGalAliases(game.aliases),
            androidPackageName = packageName,
            androidSigningKey = galAndroidSigningKey(game.androidSigningKey).takeIf { packageName != null },
            pspDocumentUri = galPspDocumentUri(game.pspDocumentUri),
        )
        val linked = prior?.confirmedSaveLink(updated, decision)
        if (prior == null) current + updated
        else current.map { entry ->
            if (entry.id == game.id) check(canChangeLaunchTarget(entry, updated)) {
                "请先退出游戏，完成存档和游玩记录写入，再修改启动位置或方式。"
            }
            if (entry.id != game.id) entry else updated.copy(
                lastOpenedAt = maxOf(game.lastOpenedAt, entry.lastOpenedAt),
                playtimeMillis = entry.playtimeMillis,
                playDays = entry.playDays, hostDayCounters = entry.hostDayCounters,
                lastRequestAt = entry.lastRequestAt, requestedRunner = entry.requestedRunner,
                manualPlaytimeMillis = entry.manualPlaytimeMillis, requestMinutes = entry.requestMinutes,
                requestToken = entry.requestToken, requestRetired = entry.requestRetired,
                lastHostSession = entry.lastHostSession, lastHostMillis = entry.lastHostMillis, hostCounters = entry.hostCounters,
                lastSettlement = entry.lastSettlement,
                saveFolderUri = linked,
                autoSnapshotOnExit = linked != null && entry.autoSnapshotOnExit,
                favorite = entry.favorite,
                playStatus = entry.playStatus,
                customTags = entry.customTags,
                notes = entry.notes,
                personalScore = entry.personalScore,
                hidden = entry.hidden,
                lockedMetadata = entry.lockedMetadata,
            )
        }
    }

    /** The scan is only a preview. A download or another edit may have claimed a folder since then. */
    suspend fun saveBatch(games: List<GalGame>): List<GalGame> {
        var added = emptyList<GalGame>()
        mutate { current ->
            val ids = current.mapTo(hashSetOf()) { it.id }
            val existing = current.mapNotNullTo(hashSetOf()) { it.folderUri?.galFolderKey() }
            val entries = hashSetOf<Pair<String, String>>()
            added = games.filter { game ->
                val folder = game.folderUri?.galFolderKey() ?: return@filter false
                val entry = galEntryKey(game.executable) ?: return@filter false
                folder !in existing && ids.add(game.id) && entries.add(folder to entry)
            }
            current + added
        }
        return added
    }

    fun onlineEntry(game: GalOnlineGame): GalGame? = items.orEmpty().findOnline(game)

    /** Index the current immutable snapshot once. Keep the same ambiguity rules as the save path. */
    inner class DiscoveryLookup(rows: List<GalGame>) {
        val byId: Map<String, GalGame>
        val lastHostRequest: String?
        private val byPage = mutableMapOf<String, MutableList<GalGame>>()
        private val byReference = mutableMapOf<String, MutableList<GalGame>>()
        private val byVndb = mutableMapOf<String, MutableList<GalGame>>()
        private val byBangumi = mutableMapOf<Int, MutableList<GalGame>>()

        init {
            // One pass on the library IO dispatcher. Keep page order ahead of manual
            // references and keep all competing versions for ambiguity checks.
            val ids = mutableMapOf<String, GalGame>()
            var latest: GalGame? = null
            for (row in rows) {
                ids[row.id] = row
                row.onlinePage?.let { byPage.getOrPut(it) { mutableListOf() }.add(row) }
                row.catalogReference?.let { byReference.getOrPut(it.page) { mutableListOf() }.add(row) }
                row.vndbId?.let { byVndb.getOrPut(it) { mutableListOf() }.add(row) }
                row.bangumiId?.takeIf { it > 0 }?.let { byBangumi.getOrPut(it) { mutableListOf() }.add(row) }
                if (row.requestedRunner?.inKayo == true && (latest == null || row.lastRequestAt > latest.lastRequestAt))
                    latest = row
            }
            byId = ids
            lastHostRequest = latest?.id
        }

        fun mayContain(game: GalOnlineGame): Boolean = game.stageId in byId || game.pageUrl in byPage || game.pageUrl in byReference ||
            (game.catalogVndbId != null && game.catalogVndbId in byVndb) ||
            (game.bangumiId != null && game.bangumiId in byBangumi)

        fun mayContainHidden(game: GalOnlineGame): Boolean =
            byId[game.stageId]?.hidden == true || byPage[game.pageUrl]?.any(GalGame::hidden) == true ||
                byReference[game.pageUrl]?.any(GalGame::hidden) == true ||
                game.catalogVndbId?.let { byVndb[it]?.any(GalGame::hidden) } == true ||
                game.bangumiId?.let { byBangumi[it]?.any(GalGame::hidden) } == true

        private fun indexedMatches(game: GalOnlineGame): List<GalGame> {
            val vn = game.catalogVndbId?.let { byVndb[it] }.orEmpty()
            val bgm = game.bangumiId?.let { byBangumi[it] }.orEmpty()
            return when {
                vn.isEmpty() -> bgm
                bgm.isEmpty() -> vn
                else -> (vn + bgm).distinctBy(GalGame::id)
            }
        }

        fun entry(game: GalOnlineGame): GalGame? = existingEntry(game)?.takeUnless(GalGame::hidden)

        /** Check ambiguity against the full index before using a visible version as a shortcut.
         * Disabled, private and conflicting records can veto a shortcut without becoming visible. */
        fun automaticEdition(game: GalOnlineGame, origins: List<GalOnlineGame>, candidate: GalGame): Boolean {
            if (!candidate.directlyLinkedTo(game) || !game.validWorkPage()) return false
            return origins.all { work ->
                !candidate.hasOnlineIdConflict(work) &&
                    byId[work.stageId]?.let { it != candidate } != true &&
                    byPage[work.pageUrl].orEmpty().all { it == candidate } &&
                    byReference[work.pageUrl].orEmpty().all { it == candidate } &&
                    indexedMatches(work).all { it == candidate }
            }
        }

        /** Includes hidden records only to prevent accidental re-creation. */
        fun existingEntry(game: GalOnlineGame): GalGame? {
            return (listOfNotNull(byId[game.stageId]) + byPage[game.pageUrl].orEmpty() +
                byReference[game.pageUrl].orEmpty() + indexedMatches(game))
                .distinctBy(GalGame::id).findOnline(game)
        }

        // A secondary source may know only one ID. It cannot override a
        // conflicting ID supplied by another source for the same catalogue card.
        fun visibleEditions(origins: List<GalOnlineGame>): List<GalGame> = origins.flatMap { game ->
            val exact = (byPage[game.pageUrl].orEmpty() + byReference[game.pageUrl].orEmpty())
                .filter { it.isSameProviderWork(game) }
            exact + indexedMatches(game).matchingCatalogEditions(game)
        }.distinctBy(GalGame::id).filter { entry ->
            !entry.hidden && origins.none { entry.hasOnlineIdConflict(it) }
        }
    }

    private fun touchGalOwner(origins: List<GalOnlineGame>, online: GalOnlineGame? = null) =
        if (online?.source == GalSource.TOUCHGAL || origins.any { it.source == GalSource.TOUCHGAL })
            touchGalSessionChanges.value else null

    suspend fun setOnlineArtwork(
        online: GalOnlineGame, chosen: GalWorkImage, expected: GalGame?, origins: List<GalOnlineGame>,
    ) {
        val url = checkNotNull(galPublicWorkUrl(chosen.url)) { "无法使用这张图片。" }
        mutate(touchGalOwner(origins, online)) { current ->
            // The selected build can belong to a linked source. Never redirect artwork to
            // another build or add a replacement if the selected record changed meanwhile.
            val matched = current.findOnline(online)
            val existing = if (expected == null) matched else current.firstOrNull { it.id == expected.id }
            existing.requireVisibleOnlineRecord()
            val lookup = browseSnapshot.lookup
            if (existing != expected || online !in origins ||
                existing == null && origins.any(lookup::mayContain) ||
                existing != null && existing !in lookup.visibleEditions(origins))
                throw GalLibraryConflict("游戏库记录已变化，请重新选择版本后再更换图片。")
            val base = when {
                existing == null -> online.newOnlineEntry(current)
                matched?.id == existing.id -> existing.withOnlineDetails(online)
                else -> existing
            }
            val updated = if (chosen.kind == GalWorkImageKind.COVER) {
                base.copy(cover = url, lockedMetadata = base.lockedMetadata + GalMetadataField.COVER)
            } else {
                base.copy(artwork = url, lockedMetadata = base.lockedMetadata + GalMetadataField.ARTWORK)
            }
            if (existing == null) current + updated else current.map { if (it.id == existing.id) updated else it }
        }
    }

    suspend fun addOnline(game: GalOnlineGame, favorite: Boolean = false,
        origins: List<GalOnlineGame> = emptyList()) = mutate(touchGalOwner(origins, game)) { current ->
        val existing = current.findOnline(game)
        existing.requireVisibleOnlineRecord()
        if (favorite || origins.isNotEmpty()) {
            val lookup = browseSnapshot.lookup
            if (existing != null || origins.any(lookup::mayContain))
                throw GalLibraryConflict("游戏库已变化，请重新核对要操作的版本。")
        }
        if (existing == null) current + game.newOnlineEntry(current).copy(favorite = favorite)
        else current.map { entry ->
            if (entry.id != existing.id) entry else entry.withOnlineDetails(game).copy(favorite = entry.favorite || favorite)
        }
    }

    private fun GalGame?.requireVisibleOnlineRecord() {
        if (this?.hidden == true) throw GalLibraryConflict("请先在游戏库中确认作品的可见性。")
    }

    private fun List<GalGame>.findOnline(game: GalOnlineGame): GalGame? {
        firstOrNull { it.id == game.stageId && it.isSameProviderWork(game) }
            ?.let { return it }
        val exact = filter { it.isSameProviderWork(game) }
        if (exact.isNotEmpty()) return exact.singleOrNull()
        return matchingCatalogEditions(game).singleOrNull()
    }

    private fun GalGame.isSameCatalogWork(game: GalOnlineGame): Boolean =
        ((vndbId != null && vndbId == game.catalogVndbId) ||
            (bangumiId != null && bangumiId > 0 && bangumiId == game.bangumiId)) && !hasOnlineIdConflict(game)

    // A single subject can have several local builds. If the other catalogue
    // disagrees across those builds, rely only on exact provider pages until
    // the incoming work supplies both identifiers. Titles never link entries.
    private fun List<GalGame>.matchingCatalogEditions(game: GalOnlineGame): List<GalGame> {
        val matches = filter { it.isSameCatalogWork(game) }
        if (matches.size < 2) return matches
        if (game.catalogVndbId == null && matches.mapNotNull(GalGame::vndbId).distinct().size > 1)
            return emptyList()
        if (game.bangumiId == null && matches.mapNotNull(GalGame::bangumiId).distinct().size > 1)
            return emptyList()
        return matches
    }

    private fun GalGame.withOnlineDetails(game: GalOnlineGame): GalGame {
        val online = game.asGame()
        val adoptPage = onlinePage == null || onlineSource == null
        return copy(
            cover = if (GalMetadataField.COVER in lockedMetadata) cover else cover ?: online.cover,
            artwork = if (GalMetadataField.ARTWORK in lockedMetadata) artwork else artwork ?: online.artwork,
            synopsis = if (GalMetadataField.SYNOPSIS in lockedMetadata) synopsis else synopsis.ifBlank { online.synopsis },
            bangumiId = bangumiId ?: online.bangumiId,
            vndbId = vndbId ?: online.vndbId,
            aliases = normalizedGalAliases(aliases + online.aliases + online.title).filterNot { it.equals(title, ignoreCase = true) },
            onlineSource = if (adoptPage) online.onlineSource else onlineSource,
            onlinePage = if (adoptPage) online.onlinePage else onlinePage,
            browserPlayable = if (adoptPage) online.browserPlayable else browserPlayable,
        )
    }

    private fun GalOnlineGame.newOnlineEntry(current: List<GalGame>): GalGame = asGame().copy(
        id = if (current.any { it.id == stageId }) randomUuid() else stageId,
        addedAt = wallTimeMillis(),
    )

    private val GalGame.hasLocalLaunchTarget: Boolean
        get() = folderUri != null || steamId != null || androidPackageName != null || pspDocumentUri != null

    suspend fun registerOnlineFolder(online: GalOnlineGame, folder: GalFolder, runner: GalRunner = GalRunner.AUTO): GalGame {
        lateinit var registered: GalGame
        mutate { current ->
            val folderKey = folder.uri.galFolderKey()
            val alreadyInstalled = current.filter { it.folderUri?.galFolderKey() == folderKey }.findOnline(online)
            alreadyInstalled.requireVisibleOnlineRecord()
            if (alreadyInstalled != null) {
                val linked = alreadyInstalled.withOnlineDetails(online)
                val refreshed = linked.withGalFolder(folder)
                registered = if (alreadyInstalled.needsSaveLinkDecision(refreshed)) linked else refreshed
                check(canChangeLaunchTarget(alreadyInstalled, registered)) { "请先退出游戏并等待存档处理完成。" }
                return@mutate current.map { if (it.id == alreadyInstalled.id) registered else it }
            }
            val matched = current.filterNot { it.hasLocalLaunchTarget }.findOnline(online)
            matched.requireVisibleOnlineRecord()
            // An unattended archive registration cannot decide which saves an existing record should use.
            val original = matched?.takeIf { it.saveFolderUri == null }
            val base = original?.withOnlineDetails(online) ?: online.newOnlineEntry(current)
            registered = base.withGalFolder(folder).copy(runner = runner)
            check(registered.folderConflict(current) == null) { "此入口已属于另一部作品，请在游戏库核对。" }
            if (original == null) current + registered else current.map { if (it.id == original.id) registered else it }
        }
        return committedRegistration(registered)
    }

    // Storage validation may retire an edit token or an exit summary during registration.
    // Return the committed row to the next screen so it never reuses a stale request.
    private fun committedRegistration(target: GalGame): GalGame =
        items.orEmpty().firstOrNull { it.samePlayEntry(target) }
            ?: throw GalLibraryConflict("启动入口已变化，请重新打开游戏库核对。")

    private fun List<GalGame>.matchingApp(app: GalAppShortcut): GalGame? {
        val matches = filter { it.androidPackageName == app.packageName }
        return matches.firstOrNull { it.androidSigningKey == app.signingKey }
            ?: matches.singleOrNull()?.takeIf { it.androidSigningKey == null }
    }

    private fun GalGame.withAppVersion(app: GalAppShortcut) = copy(androidSigningKey = app.signingKey,
        androidVersionCode = listOfNotNull(androidVersionCode, app.versionCode).maxOrNull())

    fun reviewAppUpgrade(app: GalAppShortcut): GalAppLinkReview? {
        val prior = items.orEmpty().matchingApp(app) ?: return null
        val updated = prior.withAppVersion(app)
        if (!prior.needsSaveLinkDecision(updated)) return null
        prior.requireVisibleOnlineRecord()
        return GalAppLinkReview(prior, updated)
    }

    suspend fun registerAndroidApp(online: GalOnlineGame?, app: GalAppShortcut, decision: GalSaveLinkDecision?): GalGame {
        val packageName = checkNotNull(galAndroidPackageName(app.packageName)) { "Android 应用包名无效。" }
        val signingKey = checkNotNull(galAndroidSigningKey(app.signingKey)) { "无法确认 Android 应用签名。" }
        if (decision != null) prepareLink(decision.after, decision)
        lateinit var registered: GalGame
        mutate { current ->
            val shortcut = current.matchingApp(app)
            if (decision != null && shortcut == null) throw GalLibraryConflict("应用记录已变化，请重新选择。")
            if (shortcut != null) {
                if (online != null) shortcut.requireVisibleOnlineRecord()
                val canAddDetails = online != null && (shortcut.isSameProviderWork(online) || shortcut.isSameCatalogWork(online) ||
                    (shortcut.onlinePage == null && shortcut.vndbId == null && shortcut.bangumiId == null))
                val entry = if (canAddDetails && online != null) shortcut.withOnlineDetails(online) else shortcut
                val updated = entry.withAppVersion(app)
                val linked = shortcut.confirmedSaveLink(updated, decision)
                registered = updated.copy(saveFolderUri = linked, autoSnapshotOnExit = linked != null && entry.autoSnapshotOnExit)
                check(canChangeLaunchTarget(shortcut, registered)) { "请先退出游戏并等待存档处理完成，再更换应用版本。" }
                return@mutate current.map { if (it.id == shortcut.id) registered else it }
            }
            val matched = online?.let { current.filterNot { it.hasLocalLaunchTarget }.findOnline(it) }
            matched.requireVisibleOnlineRecord()
            val original = matched?.takeIf { it.saveFolderUri == null }
            val base = when {
                online == null -> newGame(app.title)
                original == null -> online.newOnlineEntry(current)
                else -> original.withOnlineDetails(online)
            }
            registered = base.copy(androidPackageName = packageName, androidSigningKey = signingKey,
                androidVersionCode = app.versionCode, runner = GalRunner.ANDROID_APP)
            if (original == null) current + registered else current.map { if (it.id == original.id) registered else it }
        }
        return committedRegistration(registered)
    }

    suspend fun updatePlayRecord(expected: GalGame, status: GalPlayStatus, tags: List<String>, notes: String, score: Int?,
        hidden: Boolean, locks: Set<GalMetadataField>, adjustment: GalManualAdjustment? = null) =
        mutate { current ->
            val id = expected.id
            check(current.any { it.sameRecordFields(expected) }) { "游玩记录已变化，请重新打开后再编辑。" }
            if (adjustment != null) check(!isStarting(id) && id !in activeSessions && !hasLiveGalHost(id)) {
                "正在启动或结算游戏，请稍后重新核对补记记录。"
            }
            current.map { entry ->
                if (entry.id != id) entry else entry.adjustRequestTime(adjustment).copy(
                    playStatus = status, customTags = normalizedGalTags(tags),
                    notes = notes.take(GAL_MAX_NOTES_LENGTH), personalScore = score?.takeIf { it in 1..10 }, hidden = hidden,
                    lockedMetadata = locks.toSet())
            }
        }

    suspend fun exportLibraryJson(selection: List<GalGame>, includeHidden: Boolean, includeNotes: Boolean): String {
        val snapshot = writeLock.withLock {
            val current = checkNotNull(published) { "无法读取既有游戏库。" }.byId
            check(selection.isNotEmpty() && selection.all { it == current[it.id] && (includeHidden || !it.hidden) }) {
                "游戏库已更新，请重新确认导出范围。"
            }
            selection
        }
        return withContext(Dispatchers.Default) {
            require(snapshot.size <= GAL_LIBRARY_BACKUP_GAMES) { "游戏库超过单份备份的条目上限。" }
            val payload = JSONObject().put("format", GAL_LIBRARY_FORMAT).put("version", GAL_LIBRARY_FORMAT_VERSION)
                .put("games", JSONArray(snapshot.map {
                    val portable = it.portableGame()
                    encodeGalGame(if (includeNotes) portable else portable.copy(notes = ""))
                })).toString()
            require(payload.encodeToByteArray().size <= GAL_LIBRARY_BACKUP_LIMIT) { "游戏库超过单份备份的容量上限。" }
            payload
        }
    }

    suspend fun previewLibrary(uri: String): GalLibraryPreview {
        val payload = readDocumentText(context, uri, GAL_LIBRARY_BACKUP_LIMIT)
        val snapshot = writeLock.withLock { checkNotNull(items) { "无法读取既有游戏库。" } }
        return withContext(Dispatchers.Default) {
            GalLibraryPreview(parseLibraryBackup(payload), snapshot)
        }
    }

    suspend fun refreshLibraryPreview(preview: GalLibraryPreview): GalLibraryPreview {
        val snapshot = writeLock.withLock { checkNotNull(items) }
        return withContext(Dispatchers.Default) { GalLibraryPreview(preview.file, snapshot) }
    }

    suspend fun importLibrary(preview: GalLibraryPreview, selected: Set<String>, hidden: Boolean, notes: Boolean): Int {
        // Only the exact sanitized records shown in the preview can be added. Do not read the
        // document a second time or turn an earlier duplicate into a newly selected game.
        val snapshot = writeLock.withLock { checkNotNull(items) }
        val additions = withContext(Dispatchers.Default) {
            preview.selectedGames(snapshot, selected, hidden, notes)
        }
        mutate { current ->
            if (current !== snapshot) throw GalLibraryConflict("游戏库有变化，请刷新预览后再确认。")
            current + additions
        }
        return additions.size
    }

    private fun parseLibraryBackup(payload: String): GalLibraryFile {
        val text = payload.removePrefix("\uFEFF").trimStart()
        val container = text.takeIf { it.startsWith('{') }?.let(::JSONObject)
        if (container == null || container.optString("format") != GAL_LIBRARY_FORMAT) {
            val parsed = parseGalForeignLibrary(text, container, GAL_LIBRARY_BACKUP_GAMES)
            return GalLibraryFile(parsed.format, parsed.games.map { it.portableGame() })
        }
        require(container.optInt("version") == GAL_LIBRARY_FORMAT_VERSION) { "此游戏库备份的版本暂不支持。" }
        val entries = container.getJSONArray("games")
        require(entries.length() <= GAL_LIBRARY_BACKUP_GAMES) { "这份游戏库备份包含太多条目。" }
        val games = List(entries.length()) { index ->
            decodeGalGame(entries.getJSONObject(index)).portableGame().also { game ->
                require(game.id.length <= 2_080 && game.id.none(Char::isISOControl) &&
                    game.title.isNotBlank() && game.title.none(Char::isISOControl)) {
                    "第 ${index + 1} 个游戏的名称或标识有误。"
                }
            }
        }
        return GalLibraryFile("Kayo 游戏库 JSON", games)
    }

    suspend fun toggleFavorite(
        expected: GalGame, origins: List<GalOnlineGame>, automatic: Boolean = false,
    ) = mutate(touchGalOwner(origins)) { current ->
        val target = current.firstOrNull { it.id == expected.id }
        val lookup = if (origins.isEmpty()) null else browseSnapshot.lookup
        if (target == null || !target.sameEditorFields(expected) || target.favorite != expected.favorite ||
            lookup != null && target !in lookup.visibleEditions(origins) ||
            automatic && (lookup == null || !lookup.automaticEdition(origins.first(), origins, target)))
            throw GalLibraryConflict("这个版本或收藏状态已变化，请重新选择。")
        current.map { if (it.id == expected.id) it.copy(favorite = !it.favorite) else it }
    }

    // Write the dispatch before releasing the launch reservation. The UI may have been
    // dismissed while the OS accepted the request, or another edition may now be selected.
    private suspend fun noteDispatch(target: GalGame, runner: GalRunner, at: Long, opened: Boolean) {
        withContext(NonCancellable) {
            try {
                mutate { current ->
                    check(current.any { it.samePlayEntry(target) })
                    current.map { entry ->
                        when {
                            entry.id != target.id -> entry
                            opened -> entry.copy(lastOpenedAt = maxOf(entry.lastOpenedAt, at),
                                requestRetired = entry.lastRequestAt > 0L)
                            else -> entry.copy(lastRequestAt = at, requestedRunner = runner, requestMinutes = 0,
                                requestToken = if (runner.inKayo) null else randomUuid(), requestRetired = false)
                        }
                    }
                }
            } catch (_: Exception) {
                // The transfer already happened. Do not turn a record error into a launch retry.
                PlatformNotices.show("已发起启动，但未能写入本次记录。请检查本机可用空间。")
            }
        }
    }

    var pendingHostWrites by mutableStateOf<Set<String>>(emptySet())
        private set

    /** Partial reads keep unreadable rows queued. A real storage failure is still propagated
     * to launch callers so they can retain the existing handover and save protections. */
    suspend fun syncHostHistory(id: String): Boolean {
        val complete = try {
            collectGalHostReceipts(context, id, ::recordHosts)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            pendingHostWrites = pendingHostWrites + id
            throw failure
        }
        if (complete && id in pendingHostWrites) pendingHostWrites = pendingHostWrites - id
        else if (!complete) pendingHostWrites = pendingHostWrites + id
        return complete
    }

    suspend fun recordHosts(samples: List<GalHostReceipt>, pending: Set<String>) {
        val latest = samples.filter { it.firstFrameAt != null }.maxByOrNull { it.firstFrameAt ?: 0L } ?: return
        val id = latest.gameId
        check(samples.all { it.gameId == id && it.sessionId in pending })
        mutate { current ->
            check(current.any { it.id == id }) { "这部游戏已移出游戏库。" }
            current.map { entry ->
                if (entry.id != id) return@map entry
                val counters = entry.hostCounters.filterKeys { it in pending }.toMutableMap()
                val dayCounters = entry.hostDayCounters.filterKeys { it in pending }.toMutableMap()
                var total = entry.playtimeMillis
                var days = entry.playDays
                for (receipt in samples) {
                    if (receipt.firstFrameAt == null) continue
                    val counted = counters[receipt.sessionId] ?:
                        (if (entry.lastHostSession == receipt.sessionId) entry.lastHostMillis else 0L)
                    val active = maxOf(counted, receipt.activeMillis)
                    val credited = (active - counted).coerceAtMost(Long.MAX_VALUE - total)
                    total += credited
                    if (credited > 0L && receipt.playDays.isNotEmpty()) {
                        val prior = dayCounters[receipt.sessionId]
                        // Old cumulative counters without daily checkpoints do not
                        // prove how much of a multi-day receipt was already included.
                        if ((counted == 0L || prior != null) && receipt.playDays.consistentAdvance(prior.orEmpty(), credited))
                            days = days.withObservedPlay(receipt.playDays, credited, prior.orEmpty())
                        dayCounters[receipt.sessionId] = receipt.playDays
                    }
                    counters[receipt.sessionId] = active
                }
                // Counters are committed alongside the total before the receipt store is
                // acknowledged. A cancelled acknowledgement can safely replay the batch.
                entry.copy(lastOpenedAt = maxOf(entry.lastOpenedAt, checkNotNull(latest.firstFrameAt)),
                    lastSettlement = entry.confirmedHostPlay(latest, counters.getValue(latest.sessionId)) ?: entry.lastSettlement,
                    lastHostSession = latest.sessionId, lastHostMillis = counters.getValue(latest.sessionId),
                    hostCounters = counters, playtimeMillis = total, playDays = days, hostDayCounters = dayCounters)
            }
        }
    }

    suspend fun updateAndroidInspection(expected: GalGame, folder: GalFolder) = mutate { current ->
        current.map { entry ->
            if (entry.id != expected.id || entry.folderUri != folder.uri || !entry.sameSaveLink(expected)) return@map entry
            val refreshed = entry.copy(engine = folder.engine, kirikiriWebCompatible = folder.kirikiriWebCompatible,
                androidEdition = folder.androidEdition)
            if (entry.needsSaveLinkDecision(refreshed) || !canChangeLaunchTarget(entry, refreshed)) entry else refreshed
        }
    }

    private val starting = mutableStateMapOf<String, CompletableDeferred<Unit>>()
    // Monotonic within this library instance. Previews are never saved/restored.
    // Advancing on reservation also catches a launch that failed after hand-off.
    private val saveRevisions = mutableStateMapOf<String, Long>()
    private fun invalidateSaveReview(id: String) {
        saveRevisions[id] = (saveRevisions[id] ?: 0L) + 1L
    }
    private val settlement = mutableMapOf<String, Job>()
    fun isStarting(id: String) = id in starting

    private fun requireIdleSaveTree(game: GalGame) {
        if (game.saveFolderUri == null) return
        check(items.orEmpty().none { peer ->
            peer.id != game.id && peer.saveFolderUri != null && game.sharesSaveTree(peer) &&
                (isStarting(peer.id) || peer.id in activeSessions || peer.id == activeSaveGame || hasLiveGalHost(peer.id))
        }) { "另一个版本正在使用相同或嵌套的存档目录。请等它退出并完成存档。" }
    }

    // Reserve the edition and its save tree before the first suspend point, including
    // Android's handover snapshot. Recheck foreground ownership before invoking the OS.
    suspend fun startGame(
        window: PlatformContext, game: GalGame, route: GalRunner, prepareEngineCore: Boolean,
        canLaunch: () -> Boolean,
    ): GalLaunchResult? {
        check(!prepareEngineCore || route == GalRunner.ENGINEHOST) { "该启动方式不支持准备 Enginehost 核心。" }
        check(!game.needsSaveLinkDecision(game.copy(runner = route))) { "请先在版本管理中确认运行方式和存档关联。" }
        check(game.id !in activeSessions && game.id != activeSaveGame && !isStarting(game.id) && !hasLiveGalHost(game.id)) {
            "游戏正在启动、运行或处理存档。"
        }
        val registered = CompletableDeferred<Unit>()
        invalidateSaveReview(game.id)
        starting[game.id] = registered
        try {
            fun sameTarget(stored: GalGame) = stored.sameLaunchSettings(game) && stored.addedAt == game.addedAt &&
                stored.sameSaveEnvironment(game) && stored.autoSnapshotOnExit == game.autoSnapshotOnExit &&
                stored.saveFolderUri == game.saveFolderUri && stored.hidden == game.hidden
            val caller = currentCoroutineContext()[Job]
            val request = GalLaunchRequest(prepareEngineCore) {
                caller?.isActive != false && canLaunch() && starting[game.id] === registered &&
                    items.orEmpty().any { it.id == game.id && sameTarget(it) } && !hasLiveGalHost(game.id)
            }
            // Wait out a removal or edit that began before the launch reservation.
            writeLock.withLock {
                val stored = items.orEmpty().firstOrNull { it.id == game.id }
                check(stored != null && sameTarget(stored)) {
                    "游戏位置或启动选项已变化，请重新选择作品。"
                }
                requireIdleSaveTree(stored)
                val program = if (platformKind == PlatformKind.DESKTOP) stored.desktopPlayKey() else null
                if (program != null) {
                    check(items.orEmpty().none { peer ->
                        peer.id != stored.id && (isStarting(peer.id) || peer.id in activeSessions) &&
                            peer.desktopPlayKey() == program
                    }) { "同一启动文件已在另一个版本中运行或结算。请先回到原版本。" }
                }
            }
            if (game.saveFolderUri != null) galSaveRecoveryWarning(context, game)?.let { error(it) }
            if (!canLaunch()) return null
            if (platformKind == PlatformKind.ANDROID) {
                syncHostHistory(game.id)
                val prior = game.requestedRunner?.takeIf { it.inKayo } ?: resolveGalRunner(game)
                if (prior.inKayo && prior != route) protectGalCoreSwitch(context, game.copy(runner = prior))
                if (!canLaunch()) return null
            }
            suspend fun start(): GalLaunchResult {
                val at = wallTimeMillis()
                val result = try {
                    launchGalGame(window, game, route, request)
                } catch (cancelled: CancellationException) {
                    // The Activity may already have accepted the intent before the IO dispatcher
                    // saw cancellation. Keep the accepted request, never launch it again.
                    if (request.delivered != null) noteDispatch(game, route, at, opened = false)
                    throw cancelled
                }
                when (result.status) {
                    GalLaunchStatus.STARTED -> {
                        if (result.session != null) trackSession(game.id, result.session)
                        else if (route != GalRunner.WINDOWS) noteDispatch(game, route, at, opened = true)
                    }
                    GalLaunchStatus.OPENING, GalLaunchStatus.HANDED_OFF -> noteDispatch(game, route, at, opened = false)
                    else -> Unit
                }
                return result
            }
            // Register a real Windows process even if navigation cancels the waiting screen.
            return if (route == GalRunner.WINDOWS || route == GalRunner.WINDOWS_JAPANESE)
                withContext(NonCancellable) { start() } else start()
        } finally {
            starting.remove(game.id)
            registered.complete(Unit)
        }
    }

    private data class PlayDelta(val openedAt: Long, val millis: Long, val days: Map<String, Long>)
    // Keep a fallback for this visit if the summary itself cannot be written.
    private val lastPlays = mutableStateMapOf<String, GalPlaySettlement>()

    private suspend fun recordExit(started: GalGame, session: GalRunningSession, duration: Long?, backup: GalExitBackup) {
        val record = GalPlaySettlement(started.settlementBinding(), session.openedAt, duration, backup,
            processExitCode = if (duration != null) session.exitCode() else null)
        val id = started.id
        try {
            mutate { current ->
                current.map { game ->
                    if (game.id == id && sessions[id] === session && game.settlementBinding() == record.binding)
                        game.copy(lastSettlement = record) else game
                }
            }
            lastPlays.remove(id)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            lastPlays[id] = record
            PlatformNotices.show("上次游玩摘要未能保存，请检查本机可用空间。")
        }
    }

    fun recentSettlement(game: GalGame): GalPlaySettlement? {
        val last = lastPlays[game.id]?.takeIf { it.binding == game.settlementBinding() } ?: game.lastSettlement ?: return null
        if (game.id in activeSessions || last.openedAt < game.lastRequestAt ||
            last.openedAt < game.lastOpenedAt) return null
        return last
    }

    fun lastPlayLabel(game: GalGame): String? {
        if (game.id in failedPlaytimes) return "游玩时长待写入"
        val last = recentSettlement(game) ?: return null
        val duration = last.duration ?: return null
        if (last.interrupted) return "上次会话中断 · 已记录 ${galTrackedTime(duration)} · 未确认退出和存档"
        val label = if (last.nonZeroExit != null) "上次进程非零退出 · 运行" else "上次游玩"
        return "$label ${galTrackedTime(duration)}" + when {
            last.backup == GalExitBackup.SAVED -> " · 已自动备份"
            game.id in autoSnapshotFailures -> " · 自动备份失败"
            else -> ""
        }
    }

    private val accounting = Mutex()
    private val uncommitted = mutableMapOf<String, PlayDelta>()
    var failedPlaytimes by mutableStateOf<Set<String>>(emptySet())
        private set

    // Called under accounting. A failed last write survives disposal of the process and
    // viewport. Retry only the delta, even if a new session starts for the same game.
    private suspend fun commitPlaytimes() {
        if (uncommitted.isEmpty()) return
        try {
            mutate { current ->
                val pending = uncommitted.toMutableMap()
                current.map { game ->
                    val delta = pending.remove(game.id) ?: return@map game
                    val credited = delta.millis.coerceAtMost(Long.MAX_VALUE - game.playtimeMillis)
                    game.copy(lastOpenedAt = maxOf(game.lastOpenedAt, delta.openedAt),
                        playtimeMillis = game.playtimeMillis + credited,
                        playDays = game.playDays.withObservedPlay(delta.days, credited))
                }.also { check(pending.isEmpty()) { "游戏记录已更改。" } }
            }
            uncommitted.clear()
            failedPlaytimes = emptySet()
        } catch (failure: Exception) {
            failedPlaytimes = uncommitted.keys.toSet()
            throw failure
        }
    }

    private suspend fun checkpoint(
        id: String, session: GalRunningSession, elapsed: Long, minimumAdvance: Long = 0L,
        nextZone: TimeZone = TimeZone.currentSystemDefault(),
    ) = accounting.withLock {
        if (sessions[id] !== session || elapsed <= session.sampledMillis) return@withLock
        val increment = elapsed - session.sampledMillis.coerceAtLeast(0L)
        if (increment < minimumAdvance) return@withLock
        val prior = uncommitted[id]
        val millis = prior?.millis ?: 0L
        val credited = increment.coerceAtMost(Long.MAX_VALUE - millis)
        // Desktop elapsed time spans the continuously running process and is
        // capped by its exit callback. Retrying after midnight keeps the original dates.
        val end = if (session.openedAt in 1L..(Long.MAX_VALUE - elapsed)) session.openedAt + elapsed else 0L
        uncommitted[id] = PlayDelta(maxOf(session.openedAt, prior?.openedAt ?: 0L),
            millis + credited, addObservedDuration(prior?.days.orEmpty(), credited, end, session.segmentZone))
        session.sampledMillis = elapsed
        session.segmentZone = nextZone
        commitPlaytimes()
    }

    // A hidden or detached window keeps running. Publish its current progress to the
    // library without awaiting IO in the surface's disposal callback or ending a session.
    fun checkpointParked(id: String, owner: GalRunningSession) {
        if (runningGame(id) !== owner) return
        sessionScope.launch {
            try {
                checkpoint(id, owner, owner.elapsedMillis(), minimumAdvance = 1_000L)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (id in failedPlaytimes) PlatformNotices.show("本次时长尚未写入，游戏仍在运行时会自动重试。")
            }
        }
    }

    suspend fun retryPlaytimes(): Boolean = try {
        accounting.withLock { commitPlaytimes() }
        true
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        false
    }

    // Closing the launcher is not the end of a running game. For an actual process exit,
    // wait for the existing settlement (including any requested snapshot) rather than
    // starting another one or tearing the application down mid-copy.
    suspend fun checkpointSessions(): Boolean = try {
        starting.values.toList().forEach { it.await() }
        val observed = sessions.map { (id, session) -> Triple(id, session, settlement[id]) }
        // One failed library write must not skip the later sessions or let the close
        // barrier race their exit snapshots. The sampled deltas remain retryable.
        var sampled = true
        for ((id, session, _) in observed) {
            if (session.completion.isCompleted) continue
            try {
                checkpoint(id, session, session.elapsedMillis())
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Only failures after a successful sample can be retried by commitPlaytimes.
                if (id !in failedPlaytimes) sampled = false
            }
        }
        saveLock.withLock { /* let pending save operations finish */ }
        // A process can exit during the IO above. Join its own settlement, not a new
        // session that might happen to have the same library id.
        for ((_, session, job) in observed) if (session.completion.isCompleted) job?.join()
        retryPlaytimes() && sampled
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (_: Exception) {
        false
    }

    private fun trackSession(id: String, session: GalRunningSession) {
        if (id in activeSessions || sessions.values.any { it === session }) return
        val owner = items.orEmpty().firstOrNull { it.id == id }
        val autoSnapshot = owner?.takeIf { platformKind == PlatformKind.DESKTOP && galSaveBackupsAvailable &&
            it.autoSnapshotOnExit && it.saveFolderUri != null }
        sessions = sessions + (id to session)
        val job = sessionScope.launch(start = CoroutineStart.LAZY) {
            try {
                var first = true
                while (true) {
                    val finished = when {
                        session.completion.isCompleted -> session.completion.await()
                        first -> null
                        else -> withTimeoutOrNull(30_000L) { session.completion.await() }
                    }
                    if (finished != null) session.finishing = true
                    try {
                        checkpoint(id, session, finished ?: session.elapsedMillis())
                    } catch (failure: CancellationException) {
                        throw failure
                    } catch (_: Exception) {
                        if (finished != null) PlatformNotices.show("游玩时长暂未写入，将自动重试。")
                    }
                    first = false
                    if (finished != null) {
                        val result = when {
                            autoSnapshot == null -> GalExitBackup.NONE
                            snapshotAfterExit(autoSnapshot, session.exitCode()) -> GalExitBackup.SAVED
                            else -> GalExitBackup.FAILED
                        }
                        if (owner != null) recordExit(owner, session, finished, result)
                        break
                    }
                }
            } catch (failure: CancellationException) {
                throw failure
            } catch (_: Exception) {
                if (autoSnapshot == null) PlatformNotices.show("无法继续记录此次游玩时长。")
                else {
                    reportAutoSnapshotFailure(autoSnapshot, "无法确认本地游戏进程已退出。")
                    recordExit(autoSnapshot, session, null, GalExitBackup.FAILED)
                }
            } finally {
                sessions = sessions - id
                settlement.remove(id)
                if (id in failedPlaytimes) sessionScope.launch {
                    for (wait in listOf(2_000L, 12_000L)) {
                        delay(wait)
                        if (id !in failedPlaytimes || retryPlaytimes()) break
                    }
                }
            }
        }
        settlement[id] = job
        job.start()
    }

    suspend fun setSaveFolder(expected: GalGame, uri: String?) = withSaveOperation(expected) { game ->
        val id = game.id
        if (uri == null && game.saveFolderUri != null) galSaveRecoveryWarning(context, game)?.let { error(it) }
        val folder = uri?.let { prepareGalSaveFolder(context, game, it) }
        mutate { current ->
            check(current.any { it.id == id && it.sameSaveLink(expected) } && !hasLiveGalHost(id)) {
                "版本或存档设置已变化，请重新确认。"
            }
            requireIdleSaveTree(game.copy(saveFolderUri = folder))
            current.map { entry ->
                if (entry.id != id) entry else entry.copy(saveFolderUri = folder,
                    autoSnapshotOnExit = entry.autoSnapshotOnExit && folder != null)
            }
        }
        if (folder != game.saveFolderUri) {
            autoSnapshotFailures = autoSnapshotFailures - id
            lastPlays.remove(id)
        }
    }

    suspend fun setAutoSnapshotOnExit(expected: GalGame, enabled: Boolean) = withSaveOperation(expected) { game ->
        val id = game.id
        check(platformKind == PlatformKind.DESKTOP && galSaveBackupsAvailable) { "此设备暂不支持退出时自动备份。" }
        if (enabled) {
            val folder = checkNotNull(game.saveFolderUri) { "请先选择专用存档目录。" }
            check(prepareGalSaveFolder(context, game, folder) == folder) { "存档目录位置已变化，请重新选择。" }
        }
        mutate { current ->
            check(current.any { it.id == id && it.sameSaveLink(expected) } && !hasLiveGalHost(id)) {
                "版本或存档设置已变化，请重新确认。"
            }
            current.map { if (it.id == id) it.copy(autoSnapshotOnExit = enabled).clearBackupIssue() else it }
        }
        autoSnapshotFailures = autoSnapshotFailures - id
    }

    private suspend fun snapshotAfterExit(started: GalGame, exitCode: Int?): Boolean = saveLock.withLock {
        val game = items.orEmpty().firstOrNull { it.id == started.id && it.addedAt == started.addedAt } ?: return@withLock false
        if (!game.autoSnapshotOnExit) return@withLock false
        if (!game.samePlayEntry(started) || game.saveFolderUri != started.saveFolderUri) {
            reportAutoSnapshotFailure(game, "游戏位置或存档目录已更改。")
            return@withLock false
        }
        runSaveOperation(game.id) {
            try {
                requireIdleSaveTree(game)
                createGalSaveBackup(context, game, processExitCode = exitCode)
                autoSnapshotFailures = autoSnapshotFailures - game.id
                true
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                reportAutoSnapshotFailure(game, "请检查存档目录、权限与可用空间后手动备份。")
                false
            }
        }
    }

    private fun reportAutoSnapshotFailure(game: GalGame, reason: String) {
        autoSnapshotFailures = autoSnapshotFailures + (game.id to reason)
        PlatformNotices.show("游戏自动备份失败。$reason")
    }

    suspend fun saveBackups(gameId: String): GalSaveInventory = saveLock.withLock {
        readGalSaveBackups(context, gameId)
    }

    suspend fun createSaveBackup(game: GalGame): GalSaveBackup = withSaveOperation(game) { current ->
        val snapshot = createGalSaveBackup(context, current)
        if (game.id in autoSnapshotFailures) {
            try {
                mutate { rows -> rows.map { if (it.id == game.id) it.clearBackupIssue() else it } }
                autoSnapshotFailures = autoSnapshotFailures - game.id
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                PlatformNotices.show("手动备份已完成，上次备份提醒暂时无法清除。")
            }
        }
        snapshot
    }

    private fun saveActivity(game: GalGame) = GalSaveActivity(saveRevisions[game.id] ?: 0L,
        items.orEmpty().asSequence().filter { it.id != game.id && game.sharesSaveTree(it) }
            .associate { it.saveBinding() to (saveRevisions[it.id] ?: 0L) })

    private fun inspectSaveActivity(game: GalGame): GalSaveActivity {
        // Never hold the save lock during a user preview, including a large SAF walk.
        check(game in items.orEmpty() && !isStarting(game.id) && game.id !in activeSessions &&
            activeSaveGame == null && !hasLiveGalHost(game.id)) { "版本或运行状态已变化，请重新核对。" }
        requireIdleSaveTree(game)
        return saveActivity(game)
    }

    internal fun saveReviewCurrent(game: GalGame, activity: GalSaveActivity?): Boolean = try {
        activity != null && inspectSaveActivity(game) == activity
    } catch (_: IllegalStateException) {
        false
    }

    internal suspend fun reviewSaveUpload(game: GalGame): GalUploadReview {
        val activity = inspectSaveActivity(game)
        val current = readGalSaveContents(context, game)
        check(activity == inspectSaveActivity(game)) { "版本或运行状态已变化，请重新核对。" }
        return GalUploadReview(current, activity)
    }

    suspend fun compareSaveBackup(game: GalGame, backup: GalSaveBackup): GalRestoreReview {
        val activity = inspectSaveActivity(game)
        val comparison = compareGalSaveBackup(context, game, backup)
        check(activity == inspectSaveActivity(game)) { "版本或运行状态已变化，请重新核对。" }
        return comparison.copy(activity = activity)
    }

    suspend fun restoreSaveBackup(
        confirmedGame: GalGame, confirmed: GalSaveBackup, reviewed: GalSaveInventory, comparison: GalRestoreReview,
    ): GalSaveBackup =
        withSaveOperation(confirmedGame, checkNotNull(comparison.activity)) { current ->
            check(current.saveFolderUri != null && current == confirmedGame) {
                "游戏版本或存档目录已变化，请重新确认恢复位置。"
            }
            check(confirmed in reviewed.backups && readGalSaveBackups(context, current.id) == reviewed) {
                "备份列表已变化，请重新比较后再恢复。"
            }
            check(comparison.current != comparison.selected) {
                "存档内容相同，无需恢复。"
            }
            restoreGalSaveBackup(context, current, confirmed, comparison)
        }

    suspend fun exportSaveBackup(game: GalGame, backupId: String, uri: String) =
        withSaveOperation(game) { exportGalSaveBackup(context, it, backupId, uri) }

    suspend fun importSaveBackup(game: GalGame, uri: String): GalSaveBackup =
        withSaveOperation(game) { importGalSaveBackup(context, it, uri) }

    internal suspend fun <T> withSaveOperation(
        expected: GalGame, reviewed: GalSaveActivity? = null, operation: suspend (GalGame) -> T,
    ): T = saveLock.withLock {
        val id = expected.id
        val game = writeLock.withLock {
            check(!isStarting(id) && id !in activeSessions && !hasLiveGalHost(id)) {
                "游戏正在启动或运行，请先退出游戏并等待存档写回。"
            }
            val current = checkNotNull(items.orEmpty().firstOrNull { it.id == id }) { "找不到此游戏。" }
            check(current.sameSaveLink(expected)) {
                "游戏版本或存档目录已变化，请重新确认恢复位置。"
            }
            requireIdleSaveTree(current)
            check(reviewed == null || current == expected && saveActivity(current) == reviewed) {
                "版本、运行状态或关联存档已变化，请重新核对。"
            }
            current
        }
        runSaveOperation(id) { operation(game) }
    }

    private suspend fun <T> runSaveOperation(id: String, operation: suspend () -> T): T {
        activeSaveGame = id
        try {
            return operation()
        } finally {
            invalidateSaveReview(id)
            // A failed restore may still have produced a safety snapshot.
            saveStorageRevision++
            activeSaveGame = null
        }
    }

    suspend fun remove(expected: GalGame) {
        val id = expected.id
        if (expected !in items.orEmpty()) throw GalLibraryConflict("记录已变化，请重新核对后再移除。")
        // collectGalHostReceipts calls recordHosts → mutate. Never collect under writeLock.
        if (platformKind == PlatformKind.ANDROID && !syncHostHistory(id))
            throw GalLibraryConflict("尚有会话未写入。请先重试同步游玩记录。")
        mutate { current ->
            val entry = current.firstOrNull { it.id == id }
            if (entry != expected)
                throw GalLibraryConflict("游玩记录或作品设置已变化，请核对后重新确认移除。")
            check(!isStarting(id) && id !in activeSessions && id != activeSaveGame && !hasLiveGalHost(id)) {
                "请先退出游戏，等待存档处理完成。"
            }
            if (id in failedPlaytimes || id in pendingHostWrites ||
                platformKind == PlatformKind.ANDROID && hasPendingGalHost(context, id))
                throw GalLibraryConflict("仍有游玩记录未保存，请先退出游戏并重试写入。")
            current.filterNot { it.id == id }
        }
        autoSnapshotFailures = autoSnapshotFailures - id
        lastPlays.remove(id)
    }

    private suspend fun mutate(touchGal: Any? = null, transform: (List<GalGame>) -> List<GalGame>) = writeLock.withLock {
        // Credential changes must also invalidate a catalogue operation queued on the
        // library lock. Local edits, play receipts and save operations stay independent.
        fun verifyAccount() {
            if (touchGal != null && !touchGalAccessCurrent(touchGal))
                throw GalLibraryConflict("TouchGal 授权已变化，请重新核对作品。")
        }
        verifyAccount()
        val snapshot = checkNotNull(published) { "无法读取既有游戏库。" }
        val current = snapshot.items
        val proposed = transform(current)
        if (proposed == current) return@withLock
        withContext(NonCancellable) {
            val next = withContext(Dispatchers.IO) {
                val byId = snapshot.byId
                val checked = proposed.mapIndexed { index, game ->
                    val old = current.getOrNull(index)
                    if (game === old) return@mapIndexed game
                    val checkedGame = game.validateSettlement()
                    if (game.requestRetired || game.lastRequestAt <= 0L || game.requestedRunner?.inKayo != false)
                        return@mapIndexed checkedGame
                    // Keep prior totals and the hand-off history. Moving an entry, upgrading an
                    // APK or switching cores retires the old edit even after switching back.
                    val prior = old?.takeIf { it.id == game.id } ?: byId[game.id]
                    if (prior != null && game.requestToken == prior.requestToken &&
                        game.lastRequestAt == prior.lastRequestAt && !game.samePlayEntry(prior))
                        checkedGame.copy(requestRetired = true) else checkedGame
                }
                val json = JSONArray()
                checked.forEach { json.put(encodeGalGame(it)) }
                val indexed = GalLibrarySnapshot(this@GalGameLibrary, checked)
                verifyAccount()
                check(prefs.edit().putString("games", json.toString()).commit()) { "无法保存游戏库。" }
                indexed
            }
            published = next
        }
    }

    private suspend fun readGames(raw: String?): List<GalGame> {
        if (raw == null) return emptyList()
        val owner = currentCoroutineContext()
        val entries = JSONArray(raw)
        return List(entries.length()) { index ->
            if (index % 32 == 0) owner.ensureActive()
            decodeGalGame(entries.getJSONObject(index)).validateSettlement().also { require(it.title.isNotBlank()) }
        }.distinctBy { it.id }
    }
}
