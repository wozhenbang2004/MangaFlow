package dev.mangaflow.novel

internal actual fun decodeNovelText(bytes: ByteArray, encoding: String): String =
    error("轻小说仅在 Android 和 Windows 启用。")

internal actual fun encodeNovelQuery(query: String, encoding: String): String =
    error("轻小说仅在 Android 和 Windows 启用。")
