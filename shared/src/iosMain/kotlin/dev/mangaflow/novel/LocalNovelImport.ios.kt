package dev.mangaflow.novel

import dev.mangaflow.platform.storage.StorageFile

internal actual suspend fun parseLocalNovel(
    original: StorageFile,
    extension: String,
    fallbackTitle: String,
    output: LocalNovelWriter,
): LocalNovelMetadata = error("本地小说导入目前适用于 Android 和 Windows。")
