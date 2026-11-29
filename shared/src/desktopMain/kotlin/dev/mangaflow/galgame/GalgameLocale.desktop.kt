package dev.mangaflow.galgame

import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.openPlatformUrl
import org.w3c.dom.Element
import org.xml.sax.helpers.DefaultHandler
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.net.URI
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory

private const val LocaleRemulatorReleases = "https://github.com/InWILL/Locale_Remulator/releases"
private const val MaxProfileBytes = 1024 * 1024
private const val WindowsX86 = 0x014c
private const val WindowsX64 = 0x8664
private val LocaleProfileGuid = Regex("[0-9a-fA-F]{8}(?:-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}")

private enum class JapaneseLocaleTool(
    val executable: String, val title: String, val config: String, val configRoot: String,
    val requiredDlls: List<String>,
) {
    EMULATOR("LEProc.exe", "Locale Emulator", "LEConfig.xml", "LEConfig",
        listOf("LoaderDll.dll", "LocaleEmulator.dll")),
    REMULATOR("LRProc.exe", "Locale Remulator", "LRConfig.xml", "LRConfig",
        listOf("LRHookx64.dll")),
}

private data class SelectedLocaleTool(val tool: JapaneseLocaleTool, val executable: Path)

internal fun launchJapaneseGalGame(game: GalGame, executable: Path): GalLaunchResult {
    val selected = localeToolFromUri(game.localeLauncherUri)
        ?: return GalLaunchResult(GalLaunchStatus.SETUP_REQUIRED,
            "请在作品详情选择本机已配置的 LEProc.exe 或 LRProc.exe。")
    val tool = selected.tool
    val directory = selected.executable.parent
    if (tool.requiredDlls.any { localToolFile(directory, it) == null }) {
        return GalLaunchResult(GalLaunchStatus.SETUP_REQUIRED,
            tool.title + " 的文件不完整，请选择其完整的官方安装目录里的启动器。")
    }
    val machine = gameMachine(executable)
    if (machine != WindowsX86 && machine != WindowsX64) {
        return GalLaunchResult(GalLaunchStatus.INVALID_ENTRY, "日语转区需要有效的 Windows x86 或 x64 游戏 EXE。")
    }
    if (tool == JapaneseLocaleTool.EMULATOR && machine != WindowsX86) {
        return GalLaunchResult(GalLaunchStatus.SETUP_REQUIRED, "Locale Emulator 只支持 32 位游戏。此游戏需要 Locale Remulator。")
    }
    val profile = ordinaryJapaneseProfile(directory.resolve(tool.config), tool)
        ?: return GalLaunchResult(GalLaunchStatus.SETUP_REQUIRED,
            "请在 " + tool.title + " 的配置工具里保存一个日语（日本）配置，并取消管理员运行。")
    // LEProc uses -runas; LRProc takes the GUID directly and inherits the game's working directory.
    val command = if (tool == JapaneseLocaleTool.EMULATOR)
        listOf(selected.executable.toString(), "-runas", profile, executable.toString())
    else listOf(selected.executable.toString(), profile, executable.toString())
    return try {
        ProcessBuilder(command)
            .directory(executable.parent.toFile())
            .redirectOutput(ProcessBuilder.Redirect.DISCARD)
            .redirectError(ProcessBuilder.Redirect.DISCARD)
            .start()
        GalLaunchResult(GalLaunchStatus.HANDED_OFF, "已将日语转区启动交给 " + tool.title + "。")
    } catch (_: IOException) {
        GalLaunchResult(GalLaunchStatus.FAILED, "无法启动 " + tool.title + "，请检查安装和游戏目录。")
    } catch (_: SecurityException) {
        GalLaunchResult(GalLaunchStatus.FAILED, "Windows 未授予转区启动权限。")
    }
}

internal fun openGalJapaneseLocaleSetup(context: PlatformContext, game: GalGame): Boolean {
    val selected = localeToolFromUri(game.localeLauncherUri)
    if (selected != null) {
        val directory = selected.executable.parent
        val command = when (selected.tool) {
            JapaneseLocaleTool.EMULATOR -> listOf(selected.executable.toString(), "-global")
            JapaneseLocaleTool.REMULATOR -> localToolFile(directory, "LREditor.exe")?.let { listOf(it.toString()) }
        }
        if (command != null && runCatching {
                ProcessBuilder(command).directory(directory.toFile())
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .redirectError(ProcessBuilder.Redirect.DISCARD)
                    .start()
                true
            }.getOrDefault(false)) return true
    }
    return openPlatformUrl(context, LocaleRemulatorReleases)
}

private fun localeToolFromUri(raw: String?): SelectedLocaleTool? = runCatching {
    if (raw == null) return null
    val uri = URI(raw)
    if (uri.scheme != "file" || uri.isOpaque || uri.authority != null || uri.path.startsWith("//") ||
        uri.query != null || uri.fragment != null) return null
    val requested = Path.of(uri)
    if (!Files.isRegularFile(requested, NOFOLLOW_LINKS)) return null
    val path = requested.toRealPath()
    val tool = JapaneseLocaleTool.entries.firstOrNull { it.executable.equals(path.fileName.toString(), true) } ?: return null
    if (!Files.isReadable(path)) return null
    SelectedLocaleTool(tool, path)
}.getOrNull()

private fun localToolFile(parent: Path, filename: String): Path? = runCatching {
    val file = parent.resolve(filename)
    if (!Files.isRegularFile(file, NOFOLLOW_LINKS)) return null
    file.toRealPath().takeIf { it.parent == parent && Files.isReadable(it) }
}.getOrNull()

private fun ordinaryJapaneseProfile(config: Path, tool: JapaneseLocaleTool): String? = runCatching {
    val file = localToolFile(config.parent, config.fileName.toString()) ?: return null
    val bytes = Files.newInputStream(file).use { it.readNBytes(MaxProfileBytes + 1) }
    if (bytes.size > MaxProfileBytes) return null
    val parser = DocumentBuilderFactory.newDefaultInstance().apply {
        isXIncludeAware = false
        isExpandEntityReferences = false
        setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true)
        setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
        setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "")
        setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "")
    }.newDocumentBuilder().apply { setErrorHandler(DefaultHandler()) }
    val data = ByteArrayInputStream(bytes).use(parser::parse).documentElement ?: return null
    if (data.tagName != tool.configRoot) return null
    val container = (0 until data.childNodes.length).firstNotNullOfOrNull { index ->
        (data.childNodes.item(index) as? Element)?.takeIf { it.tagName == "Profiles" }
    } ?: return null
    val profiles = container.childNodes
    (0 until profiles.length).firstNotNullOfOrNull { index ->
        val profile = (profiles.item(index) as? Element)?.takeIf { it.tagName == "Profile" }
            ?: return@firstNotNullOfOrNull null
        val guid = profile.getAttribute("Guid").trim().takeIf(LocaleProfileGuid::matches)
            ?: return@firstNotNullOfOrNull null
        if (!profile.field("Location").equals("ja-JP", true) || profile.field("RunAsAdmin").equals("true", true) ||
            profile.field("RunWithSuspend").equals("true", true)) return@firstNotNullOfOrNull null
        if (tool == JapaneseLocaleTool.REMULATOR &&
            (profile.field("CodePage") != "932" || profile.field("LCID") != "1041")) return@firstNotNullOfOrNull null
        guid
    }
}.getOrNull()

private fun Element.field(name: String): String = getElementsByTagName(name).item(0)?.textContent.orEmpty().trim()

/** Check the target PE machine before handing a 64-bit game to a 32-bit-only tool. */
private fun gameMachine(executable: Path): Int? = runCatching {
    RandomAccessFile(executable.toFile(), "r").use { file ->
        if (file.length() < 64 || file.readUnsignedShort() != 0x4d5a) return@use null
        file.seek(0x3c)
        val header = Integer.toUnsignedLong(Integer.reverseBytes(file.readInt()))
        if (header < 64 || header > file.length() - 6) return@use null
        file.seek(header)
        if (file.readInt() != 0x50450000) return@use null
        java.lang.Short.toUnsignedInt(java.lang.Short.reverseBytes(file.readShort()))
    }
}.getOrNull()
