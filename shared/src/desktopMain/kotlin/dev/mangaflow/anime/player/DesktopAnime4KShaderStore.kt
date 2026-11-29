package dev.mangaflow.anime.player

import dev.mangaflow.enhancement.engine.DesktopArtCnn
import dev.mangaflow.enhancement.engine.EngineContent
import dev.mangaflow.enhancement.engine.EngineDescriptor
import dev.mangaflow.enhancement.engine.EngineModel
import dev.mangaflow.enhancement.engine.EngineReadiness
import dev.mangaflow.enhancement.engine.EnhancementEngineIds
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.sha256
import dev.mangaflow.platform.storage.dataDirectory
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.nio.file.StandardOpenOption.WRITE
import java.nio.file.attribute.PosixFilePermissions
import java.security.MessageDigest

/** App-owned, immutable-by-version resources; no media/source identity enters paths. */
internal object DesktopAnime4KShaderStore {
    const val CASCADE_MEDIUM_PASS = "MangaFlow-Anime4K-4x-M"
    const val CASCADE_SMALL_PASS = "MangaFlow-Anime4K-4x-S"
    private const val CASCADE_SOURCE_LONG_SIDE = 1280
    private const val CASCADE_SOURCE_SHORT_SIDE = 720
    private const val CASCADE_TITLE = "Anime4K 双阶段"
    private const val CASCADE_SOURCE = "https://github.com/bloc97/Anime4K/tree/${Anime4KShaderLibrary.UPSTREAM_COMMIT}"
    private const val ANIME4K_VIEWPORT_GATE = "//!WHEN OUTPUT.w MAIN.w / 1.200 > OUTPUT.h MAIN.h / 1.200 > *"
    private val cascadeSources by lazy {
        listOf(
            Anime4KShaderLibrary.sources(AnimeVideoEnhancementMode.QUALITY).single { it.name == "Anime4K_Upscale_CNN_x2_M.glsl" },
            Anime4KShaderLibrary.sources(AnimeVideoEnhancementMode.FAST).single { it.name == "Anime4K_Upscale_CNN_x2_S.glsl" },
        )
    }

    val cascadeDescriptor = EngineDescriptor(EnhancementEngineIds.DESKTOP_ANIME4K_CASCADE, CASCADE_TITLE,
        Anime4KShaderLibrary.UPSTREAM_COMMIT, "MIT", CASCADE_SOURCE, EngineReadiness.BUILT_IN,
        "Windows 内置 · 720p 及以下 SDR 片源 · M 与 S 各放大 2×，执行状态见当前播放。",
        setOf(4), setOf(EngineContent.VIDEO), realtime = true)

    val cascadeModel by lazy {
        val bytes = cascadeSources.map { it.source.encodeToByteArray() }
        val digest = MessageDigest.getInstance("SHA-256")
        bytes.forEach { digest.update(it) }
        val id = EnhancementEngineIds.DESKTOP_ANIME4K_CASCADE
        val fingerprint = digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
        EngineModel(id, id, CASCADE_TITLE, "builtin:anime4k/$id", fingerprint,
            4, setOf(EngineContent.VIDEO), "MIT", Anime4KShaderLibrary.UPSTREAM_COMMIT,
            bytes.sumOf { it.size.toLong() }, inputType = "GLSL")
    }

    fun cascadeSupportsSource(width: Int, height: Int): Boolean =
        maxOf(width, height) in 1..CASCADE_SOURCE_LONG_SIDE && minOf(width, height) in 1..CASCADE_SOURCE_SHORT_SIDE

    fun prepare(context: PlatformContext, mode: AnimeVideoEnhancementMode, scale: Int, model: EngineModel?,
        enhanceAtNativeSize: Boolean): List<String> {
        val cascade = model?.engineId == EnhancementEngineIds.DESKTOP_ANIME4K_CASCADE
        val optional = model?.takeIf { Anime4KOptionalModels.supports(it.engineId) }
        val dedicated = mode == AnimeVideoEnhancementMode.MODEL && optional == null && !cascade
        val shaders = when {
            cascade -> {
                require(mode == AnimeVideoEnhancementMode.MODEL && model == cascadeModel && scale == 4)
                val (medium, small) = cascadeSources
                listOf(
                    medium.name to enableCascadeStage(medium.source, CASCADE_MEDIUM_PASS, bindNative = true),
                    small.name to enableCascadeStage(small.source, CASCADE_SMALL_PASS, bindNative = false),
                )
            }
            dedicated -> listOf(DesktopArtCnn.verifiedShader(checkNotNull(model)))
            optional != null -> Anime4KOptionalModels(context).shaders(optional, scale).map { it.name to it.source.encodeToByteArray() }
            else -> Anime4KShaderLibrary.sources(mode, scale).map { it.name to it.source.encodeToByteArray() }
        }
        if (shaders.isEmpty()) return emptyList()
        val root = Path.of(dataDirectory(context).path).toAbsolutePath().normalize()
        val privateRoot = privateDirectory(root.resolve(if (dedicated) "artcnn" else "anime4k"))
        val version = if (dedicated) DesktopArtCnn.VERSION else Anime4KShaderLibrary.UPSTREAM_COMMIT
        val manualUpscale = scale == 2 && enhanceAtNativeSize
        val directoryName = when {
            cascade -> "$version-cascade-4x"
            manualUpscale -> "$version-manual-2x"
            else -> version
        }
        val directory = privateDirectory(privateRoot.resolve(directoryName))
        check(shaders.map { it.first }.distinct().size == shaders.size) { "Duplicate enhancement resource" }
        return shaders.map { (name, source) ->
            check(Regex("(?:Anime4K|ArtCNN)_[A-Za-z0-9_]+\\.glsl").matches(name)) { "Invalid enhancement resource" }
            val bytes = if (manualUpscale && (dedicated || name.startsWith("Anime4K_Upscale_")))
                enableNativeSize(source, dedicated) else source
            val path = directory.resolve(name)
            val digest = sha256(bytes)
            if (!matches(path, bytes.size, digest)) {
                check(!Files.isSymbolicLink(path)) { "Enhancement resource must be an ordinary file" }
                val temporary = Files.createTempFile(directory, ".anime4k-", ".tmp")
                try {
                    privateFile(temporary)
                    FileChannel.open(temporary, WRITE).use { channel ->
                        val buffer = ByteBuffer.wrap(bytes)
                        while (buffer.hasRemaining()) channel.write(buffer)
                        channel.force(true)
                    }
                    // An unsupported atomic move makes this optional enhancement
                    // unavailable; never expose a partially-written shader to mpv.
                    Files.move(temporary, path, ATOMIC_MOVE, REPLACE_EXISTING)
                } finally {
                    Files.deleteIfExists(temporary)
                }
            }
            check(matches(path, bytes.size, digest)) { "Enhancement resource is incomplete" }
            privateFile(path)
            path.toString()
        }
    }

    private fun enableCascadeStage(source: String, label: String, bindNative: Boolean): ByteArray {
        check(ANIME4K_VIEWPORT_GATE in source && "//!DESC " in source)
        // Both stages watch the source before MAIN changes size. This keeps a track switch
        // from running an oversized frame while mpv is preparing the next observation.
        val longSide = CASCADE_SOURCE_LONG_SIDE
        val shortSide = CASCADE_SOURCE_SHORT_SIDE
        val sourceLimit = "//!WHEN NATIVE.w $longSide > ! NATIVE.h $shortSide > ! * " +
            "NATIVE.w $shortSide > ! NATIVE.h $longSide > ! * +"
        val bounded = source.replace(ANIME4K_VIEWPORT_GATE, sourceLimit).replace("//!DESC ", "//!DESC $label ")
        if (!bindNative) return bounded.encodeToByteArray()
        // Binding in the first pass makes mpv retain NATIVE for both stages' size expressions.
        check("//!BIND MAIN\n" in bounded)
        return bounded.replaceFirst("//!BIND MAIN\n", "//!BIND MAIN\n//!BIND NATIVE\n").encodeToByteArray()
    }

    private fun enableNativeSize(bytes: ByteArray, artCnn: Boolean): ByteArray {
        val plane = if (artCnn) "LUMA" else "MAIN"
        val threshold = if (artCnn) "1.3" else "1.200"
        val gate = "//!WHEN OUTPUT.w $plane.w / $threshold > OUTPUT.h $plane.h / $threshold > *"
        val source = bytes.decodeToString()
        check(gate in source) { "无法确认模型的放大条件" }
        // Keep the upstream display-size rule for large sources. A requested 2× graph
        // can also process up to 1080p before mpv resamples to the actual window size.
        val requested = "$gate $plane.w $plane.h * ${1920 * 1080} > ! +"
        return source.replace(gate, requested).encodeToByteArray()
    }

    private fun privateDirectory(path: Path): Path {
        if (!Files.exists(path, NOFOLLOW_LINKS)) {
            val attributes = if (Files.getFileStore(path.parent).supportsFileAttributeView("posix"))
                arrayOf(PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")))
            else emptyArray()
            try { Files.createDirectory(path, *attributes) }
            catch (_: FileAlreadyExistsException) { /* Another player prepared the same pinned version. */ }
        }
        check(Files.isDirectory(path, NOFOLLOW_LINKS)) { "Enhancement directory is unavailable" }
        if (Files.getFileStore(path).supportsFileAttributeView("posix"))
            Files.setPosixFilePermissions(path, PosixFilePermissions.fromString("rwx------"))
        return path
    }

    private fun privateFile(path: Path) {
        if (Files.getFileStore(path).supportsFileAttributeView("posix"))
            Files.setPosixFilePermissions(path, PosixFilePermissions.fromString("rw-------"))
    }

    private fun matches(path: Path, size: Int, digest: ByteArray): Boolean =
        Files.isRegularFile(path, NOFOLLOW_LINKS) && Files.size(path) == size.toLong() &&
            MessageDigest.isEqual(sha256(Files.readAllBytes(path)), digest)
}
