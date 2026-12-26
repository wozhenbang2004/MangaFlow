package dev.mangaflow.storage

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** A chapter holds only the actual documents shown in the review. Do not re-list folders
 * after confirmation: new files and directories were never part of the user's selection. */
internal data class LocalFolderChapter(
    val directory: String,
    val title: String,
    val documents: List<LocalDocument>,
)

internal class LocalFolderPlan(
    val uri: String,
    val documents: List<LocalDocument>,
    val chapters: List<LocalFolderChapter>,
) {
    val totalPages get() = documents.size
}

internal suspend fun localFolderPlan(uri: String, documents: List<LocalDocument>): LocalFolderPlan {
    val groups = linkedMapOf<String, MutableList<LocalDocument>>()
    val unique = mutableSetOf<String>()
    for (document in documents) {
        currentCoroutineContext().ensureActive()
        if (!unique.add(document.uri)) continue
        val path = document.name.replace('\\', '/')
        val directory = path.substringBeforeLast('/', "")
        groups.getOrPut(directory) { mutableListOf() } += document
    }
    val leaves = groups.keys.groupingBy { it.substringAfterLast('/').trim().lowercase() }.eachCount()
    val occurrences = mutableMapOf<String, Int>()
    val used = mutableSetOf<String>()
    val chapters = groups.entries.sortedWith(compareByNatural { it.key }).map { (directory, pages) ->
        currentCoroutineContext().ensureActive()
        val leaf = directory.substringAfterLast('/').trim()
        val stem = when {
            leaf.isBlank() -> "根目录"
            leaves[leaf.lowercase()] == 1 -> leaf
            else -> directory.replace("/", " · ")
        }.filterNot(Char::isISOControl).trim().ifBlank { "未命名" }.takeLast(120)
        var name = stem
        var occurrence = occurrences[stem.lowercase()] ?: 1
        while (!used.add(name.lowercase())) {
            val suffix = " (${++occurrence})"
            name = stem.take(120 - suffix.length) + suffix
        }
        occurrences[stem.lowercase()] = occurrence
        LocalFolderChapter(directory, name, pages.toList())
    }
    return LocalFolderPlan(uri, if (unique.size == documents.size) documents else documents.distinctBy { it.uri }, chapters)
}

/** Null selection is the original one-chapter order. An explicit set is always a split. */
internal class ReviewedFolder(val plan: LocalFolderPlan, selection: Set<String>?) {
    val chapters = selection?.let { chosen -> plan.chapters.filter { it.directory in chosen } }
    val count get() = chapters?.size ?: 1
}

internal class LocalImportFailure(val reason: String) : IllegalStateException(reason)
