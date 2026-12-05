package dev.mangaflow.ui.glass

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.win32.StdCallLibrary
import java.io.ByteArrayOutputStream
import java.io.File
import javax.imageio.ImageIO
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.skia.Image

private interface WindowsWallpaperSettings : StdCallLibrary {
    fun SystemParametersInfoW(action: Int, length: Int, buffer: Pointer, flags: Int): Boolean
}

private val wallpaperSettings by lazy { Native.load("user32", WindowsWallpaperSettings::class.java) }
private val wallpaperLock = Any()
private data class WallpaperSample(val file: File, val modified: Long, val size: Long, val bitmap: ImageBitmap)
private var lastWallpaper: WallpaperSample? = null

suspend fun readWindowsPanelWallpaper(): ImageBitmap? = withContext(Dispatchers.IO) {
    runCatching {
        val file = wallpaperFile() ?: return@runCatching null
        synchronized(wallpaperLock) {
            val modified = file.lastModified()
            val size = file.length()
            lastWallpaper?.takeIf { it.file == file && it.modified == modified && it.size == size }?.bitmap
                ?: decodeWallpaper(file)?.also { lastWallpaper = WallpaperSample(file, modified, size, it) }
        }
    }.getOrNull()
}

private fun wallpaperFile(): File? {
    val capacity = 32_768
    return Memory(capacity.toLong() * Native.WCHAR_SIZE).use { buffer ->
        buffer.clear()
        if (!wallpaperSettings.SystemParametersInfoW(0x0073, capacity, buffer, 0)) return@use null
        val path = buffer.getWideString(0)
        path.takeIf { it.isNotBlank() }?.let(::File)?.takeIf { it.isAbsolute && it.isFile && it.canRead() }
    }
}

private fun decodeWallpaper(file: File): ImageBitmap? = ImageIO.createImageInputStream(file)?.use { input ->
    val readers = ImageIO.getImageReaders(input)
    if (!readers.hasNext()) return@use null
    val reader = readers.next()
    val sample = try {
        reader.setInput(input, true, true)
        val longest = maxOf(reader.getWidth(0), reader.getHeight(0))
        val step = ((longest.toLong() + 767) / 768).toInt().coerceAtLeast(1)
        reader.read(0, reader.defaultReadParam.apply { setSourceSubsampling(step, step, 0, 0) })
    } finally {
        reader.dispose()
    } ?: return@use null
    val output = ByteArrayOutputStream()
    if (!ImageIO.write(sample, "png", output)) return@use null
    Image.makeFromEncoded(output.toByteArray()).toComposeImageBitmap()
}
