package dev.mangaflow.anime.player

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import dev.mangaflow.enhancement.engine.DesktopEnginePackages
import dev.mangaflow.enhancement.engine.DesktopEngineRuntime
import dev.mangaflow.enhancement.engine.runEngineProcess
import dev.mangaflow.platform.PlatformContext
import java.io.File
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.skia.Image

private val lastThumbnailFailure = AtomicReference<String?>()

internal suspend fun readDesktopTimelineThumbnail(
    context: PlatformContext,
    owner: AnimePlayerRequest,
    localUrl: String?,
    scope: CoroutineScope,
    positionMs: Long,
    streamCache: () -> AnimeStreamCache?,
): ImageBitmap? = withContext(Dispatchers.IO) {
    // Use a separate bridge for online previews so transport errors and buffering stay isolated.
    val runtime = DesktopEngineRuntime(File(context.dataRoot, "enhancement/engines"))
    val probe = runtime.executable(DesktopEnginePackages.ffmpeg) ?: return@withContext null
    val ffmpeg = File(probe.parentFile, "ffmpeg.exe").takeIf(File::isFile) ?: return@withContext null
    var bridge: AnimeStreamBridge? = null
    var output: File? = null
    try {
        // Like playback, an online preview can use the same bridge without its optional disk
        // cache. A local media lease already has its own bridge; do not initialize the cache.
        val cache = if (localUrl != null || owner.bypassMediaCache) null else try {
            streamCache()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) { null }
        val mediaUrl = localUrl ?: AnimeStreamBridge.create(
            owner.asset, scope, startupByteLimit = 32L * 1024L * 1024L, cache = cache,
        ).also { bridge = it }.mediaUrl
        // Known HLS input is already rewritten to registered loopback resources. The
        // upstream CDN need not give those resources a demuxer-friendly extension.
        val hlsInput = mediaUrl.endsWith(".m3u8", true) || mediaUrl.endsWith(".m3u", true)
        val inputOptions = if (hlsInput)
            listOf("-f", "hls", "-allowed_extensions", "ALL", "-extension_picky", "0") else emptyList()
        val cacheFolder = Files.createDirectories(File(context.cacheRoot, "anime-timeline").toPath())
        val frame = Files.createTempFile(cacheFolder, "frame-", ".jpg").toFile().also { output = it }
        runEngineProcess(ffmpeg, listOf(
            "-nostdin", "-hide_banner", "-v", "error", "-filter_threads", "1",
            "-ss", (positionMs / 1000.0).toString(),
            "-threads", "1", "-rw_timeout", "4500000", "-probesize", "5000000", "-analyzeduration", "2500000",
            "-protocol_whitelist", "http,tcp,crypto,data",
        ) + inputOptions + listOf(
            "-i", mediaUrl, "-map", "0:V:0", "-an", "-sn", "-dn", "-frames:v", "1",
            "-vf", "scale=224:126:force_original_aspect_ratio=decrease:force_divisible_by=2:reset_sar=1",
            "-threads", "1", "-q:v", "5", "-f", "image2", "-update", "1", "-y", frame.absolutePath,
        ), timeoutMillis = 7_000L)
        if (frame.length() !in 1L..(256L * 1024L)) return@withContext null
        lastThumbnailFailure.set(null)
        Image.makeFromEncoded(frame.readBytes()).toComposeImageBitmap()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: Exception) {
        val reason = readablePlayerError(failure)
        if (lastThumbnailFailure.getAndSet(reason) != reason) System.err.println("Kayo timeline preview: $reason")
        null
    } finally {
        bridge?.close()
        output?.delete()
    }
}
