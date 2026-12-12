package dev.mangaflow.platform

import java.awt.image.BufferedImage
import java.awt.image.ComponentSampleModel
import java.awt.image.DataBufferByte

/** Read the same straight sRGB ARGB values as BufferedImage.getRGB, including cropped rasters.
 * Keep Java's color conversion for gray, indexed, premultiplied and custom color models. */
internal fun BufferedImage.readArgbRows(first: Int, rows: Int, output: IntArray) {
    val stride = when (type) {
        BufferedImage.TYPE_3BYTE_BGR -> 3
        BufferedImage.TYPE_4BYTE_ABGR -> 4
        BufferedImage.TYPE_INT_ARGB -> {
            raster.getDataElements(0, first, width, rows, output)
            return
        }
        else -> {
            getRGB(0, first, width, rows, output, 0, width)
            return
        }
    }
    val model = raster.sampleModel as ComponentSampleModel
    val buffer = raster.dataBuffer as DataBufferByte
    val bytes = buffer.data
    // Band 2 is blue. Standard ABGR has its alpha immediately before that byte.
    val start = buffer.offset + model.getOffset(-raster.sampleModelTranslateX, first - raster.sampleModelTranslateY, 2)
    var target = 0
    for (y in 0 until rows) {
        var blue = start + y * model.scanlineStride
        repeat(width) {
            val alpha = if (stride == 4) bytes[blue - 1].toInt() shl 24 else -0x1000000
            val red = bytes[blue + 2].toInt() and 255
            val green = bytes[blue + 1].toInt() and 255
            output[target++] = alpha or (red shl 16) or (green shl 8) or (bytes[blue].toInt() and 255)
            blue += stride
        }
    }
}
