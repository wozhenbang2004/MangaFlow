package dev.mangaflow.novel

import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

internal actual fun decodeNovelText(bytes: ByteArray, encoding: String): String =
    Charset.forName(encoding).newDecoder()
        .onMalformedInput(CodingErrorAction.REPORT)
        .onUnmappableCharacter(CodingErrorAction.REPORT)
        .decode(ByteBuffer.wrap(bytes)).toString().removePrefix("\uFEFF")

internal actual fun encodeNovelQuery(query: String, encoding: String): String {
    val buffer = Charset.forName(encoding).newEncoder()
        .onMalformedInput(CodingErrorAction.REPORT)
        .onUnmappableCharacter(CodingErrorAction.REPORT)
        .encode(CharBuffer.wrap(query))
    return buildString {
        while (buffer.hasRemaining()) {
            val value = buffer.get().toInt() and 255
            val character = value.toChar()
            if (character in 'a'..'z' || character in 'A'..'Z' || character in '0'..'9' || character in "-_.~") {
                append(character)
            } else {
                append('%')
                append(value.toString(16).uppercase().padStart(2, '0'))
            }
        }
    }
}
