package dev.mangaflow.galgame

import dev.mangaflow.net.HttpUrl
import dev.mangaflow.net.HttpUrl.Companion.toHttpUrlOrNull
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.normalizeNfkc
import dev.mangaflow.platform.platformKind

internal enum class GalDownloadPlatform(val title: String) { WINDOWS("Windows"), ANDROID("Android") }

internal val currentGalDownloadPlatform: GalDownloadPlatform?
    get() = if (!galPlatformAvailable) null else when (platformKind) {
        PlatformKind.ANDROID -> GalDownloadPlatform.ANDROID
        PlatformKind.DESKTOP -> GalDownloadPlatform.WINDOWS
        PlatformKind.IOS -> null
    }

private val platformSeparators = Regex("[,，/|、;；]+")
private val androidName = Regex("(?:^|[^a-z0-9])(?:android|apk)(?:$|[^a-z0-9])")
private val windowsName = Regex("(?:^|[^a-z0-9])(?:windows|win(?:32|64)?|pc)(?:$|[^a-z0-9])")
private val foreignName = Regex("(?:^|[^a-z0-9])(?:linux|mac(?:os)?|osx|ios|psp|ppsspp|switch|hitode(?:32)?|winlator(?:cn)?|gamenative|mobox|exagear)(?:$|[^a-z0-9])")

internal fun galDeclaredPlatforms(values: Iterable<String>): Set<GalDownloadPlatform> = buildSet {
    for (value in values) {
        for (token in normalizeNfkc(value).lowercase().split(platformSeparators)) {
            val platform = when (token.trim()) {
                "and", "android", "android (安卓)", "android(安卓)", "安卓", "安卓端", "安卓版" -> GalDownloadPlatform.ANDROID
                "win", "windows", "win32", "win64", "windows 32-bit", "windows 64-bit", "windows (pc)", "windows(pc)",
                "windows x86", "windows x64", "windows x86_64", "windows amd64", "windows (x86)", "windows (x64)", "microsoft windows", "pc", "电脑", "电脑端", "电脑版" -> GalDownloadPlatform.WINDOWS
                else -> null
            }
            platform?.let(::add)
        }
    }
}

internal fun galBinaryPlatform(fileName: String): GalDownloadPlatform? = when (fileName.substringAfterLast('.', "").lowercase()) {
    "apk" -> GalDownloadPlatform.ANDROID
    "exe", "msi" -> GalDownloadPlatform.WINDOWS
    else -> null
}

/** Resource-level fallback for providers that expose a file name or explicit edition title only. */
internal fun galNamedResourcePlatform(value: String): GalDownloadPlatform? {
    val name = normalizeNfkc(value).trim().lowercase()
    if (name.hasForeignPlatformName()) return null
    return name.galResourceNameTargets().singleOrNull()
}

internal fun GalDownloadPlatform.acceptsGalResourceName(value: String): Boolean {
    val name = normalizeNfkc(value).trim().lowercase()
    return !name.hasForeignPlatformName() && name.galResourceNameTargets().all { it == this }
}

private fun String.hasForeignPlatformName(): Boolean =
    foreignName.containsMatchIn(this) || "模拟器" in this || "手機模擬" in this || "手机模拟" in this

private fun String.galResourceNameTargets(): Set<GalDownloadPlatform> = buildSet {
    galBinaryPlatform(this@galResourceNameTargets)?.let(::add)
    if (androidName.containsMatchIn(this@galResourceNameTargets) || "安卓" in this@galResourceNameTargets) {
        add(GalDownloadPlatform.ANDROID)
    }
    if (windowsName.containsMatchIn(this@galResourceNameTargets) ||
        listOf("电脑端", "电脑版", "電腦版", "電腦端").any { it in this@galResourceNameTargets }) {
        add(GalDownloadPlatform.WINDOWS)
    }
}

internal fun GalDownloadPlatform.canDownloadGalFile(fileName: String): Boolean {
    if (this != currentGalDownloadPlatform) return false
    val ext = fileName.substringAfterLast('.', "").lowercase()
    return ext in setOf("zip", "7z", "rar") || galBinaryPlatform(fileName) == this
}

internal fun GalOnlineRelease.forGalDevice(): GalOnlineRelease? {
    val device = currentGalDownloadPlatform ?: return null
    val targets = platforms.ifEmpty { galDeclaredPlatforms(edition?.platforms.orEmpty()) }
    if (device !in targets) return null
    return copy(platforms = setOf(device), edition = edition?.onGalDevice(device))
}

internal fun GalWorkEdition.forGalDevice(): GalWorkEdition? {
    val device = currentGalDownloadPlatform ?: return null
    if (device !in galDeclaredPlatforms(platforms)) return null
    return onGalDevice(device)
}

private fun GalWorkEdition.onGalDevice(device: GalDownloadPlatform): GalWorkEdition =
    copy(platforms = listOf(device.title), links = links.filter(GalWorkLink::visibleOnGalDevice),
        notes = notes.filterNot { it.startsWith("引擎 · ") })

/** A generic download label may point directly to a different platform's named artifact. */
internal fun GalDownloadPlatform.acceptsGalArtifactUrl(url: HttpUrl): Boolean {
    val names = buildList {
        url.pathSegments.lastOrNull()?.let(::add)
        for (key in url.queryParameterNames) {
            if (key.lowercase() in setOf("filename", "file_name", "file", "name"))
                url.queryParameter(key)?.substringAfterLast('/')?.let(::add)
        }
    }
    return names.all { name ->
        when (name.substringAfterLast('.', "").lowercase()) {
            "apk", "apks", "xapk", "aab" -> this == GalDownloadPlatform.ANDROID && acceptsGalResourceName(name)
            "exe", "msi", "msix", "msixbundle", "appx", "appxbundle" -> this == GalDownloadPlatform.WINDOWS && acceptsGalResourceName(name)
            "zip", "rar", "7z" -> acceptsGalResourceName(name)
            else -> true
        }
    }
}

internal fun GalWorkLink.visibleOnGalDevice(): Boolean {
    val device = currentGalDownloadPlatform ?: return false
    val parsed = url?.toHttpUrlOrNull()
    if (parsed != null && !device.acceptsGalArtifactUrl(parsed)) return false
    val host = parsed?.host
    return when {
        host == "apps.apple.com" || host == "itunes.apple.com" || label.equals("App Store", ignoreCase = true) -> false
        host == "play.google.com" || label.equals("Google Play", ignoreCase = true) -> device == GalDownloadPlatform.ANDROID
        host == "store.steampowered.com" || label.equals("Steam", ignoreCase = true) -> device == GalDownloadPlatform.WINDOWS
        else -> device.acceptsGalResourceName(label)
    }
}
