package dev.mangaflow.anime.player

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import dev.mangaflow.enhancement.engine.DesktopEnginePackages
import dev.mangaflow.enhancement.engine.DesktopEngineRuntime
import dev.mangaflow.enhancement.engine.runEngineProcess
import dev.mangaflow.platform.PlatformContext
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.skia.Image

internal suspend fun readDesktopTimelineThumbnail(
    context: PlatformContext,
    owner: AnimePlayerRequest,
    localUrl: String?,
    scope: CoroutineScope,
    cache: AnimeStreamCache?,
    positionMs: Long,
): ImageBitmap? = withContext(Dispatchers.IO) {
    // Use a separate bridge for online previews so transport errors and buffering stay isolated.
    val runtime = DesktopEngineRuntime(File(context.dataRoot, "enhancement/engines"))
    val probe = runtime.executable(DesktopEnginePackages.ffmpeg) ?: return@withContext null
    val ffmpeg = File(probe.parentFile, "ffmpeg.exe").takeIf(File::isFile) ?: return@withContext null
    var bridge: AnimeStreamBridge? = null
    var output: File? = null
    try {
        val mediaUrl = localUrl ?: AnimeStreamBridge.create(
            owner.asset, scope, startupByteLimit = 12L * 1024L * 1024L, cache = cache,
        ).also { bridge = it }.mediaUrl
        val cacheFolder = Files.createDirectories(File(context.cacheRoot, "anime-timeline").toPath())
        val frame = Files.createTempFile(cacheFolder, "frame-", ".jpg").toFile().also { output = it }
        runEngineProcess(ffmpeg, listOf(
            "-nostdin", "-hide_banner", "-v", "error", "-filter_threads", "1",
            "-ss", (positionMs / 1000.0).toString(),
            "-threads", "1", "-rw_timeout", "2000000", "-probesize", "2000000", "-analyzeduration", "1000000",
            "-protocol_whitelist", "http,tcp,crypto,data", "-i", mediaUrl,
            "-map", "0:v:0", "-an", "-sn", "-dn", "-frames:v", "1",
            "-vf", "scale=192:108:force_original_aspect_ratio=decrease,setsar=1",
            "-threads", "1", "-q:v", "5", "-f", "image2", "-update", "1", "-y", frame.absolutePath,
        ), timeoutMillis = 4_000L)
        if (frame.length() !in 1L..(256L * 1024L)) return@withContext null
        Image.makeFromEncoded(frame.readBytes()).toComposeImageBitmap()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    } finally {
        bridge?.close()
        output?.delete()
    }
}
