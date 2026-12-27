package dev.mangaflow.storage

import dev.mangaflow.platform.storage.StorageLock
import kotlinx.coroutines.sync.Mutex

// Reading progress has its own lock. These other writers share the same preferences file.
// A restore takes the registry mutex, then the progress lock, then the metadata lock.
internal val mangaRegistryWriter = Mutex()
internal val mangaMetadataLock = StorageLock()

/** In-memory only. The owning store checks the same snapshot again inside its write lock. */
internal class ReadingBackupGuard(
    val part: ReadingBackupPart,
    val localSummary: String?,
    private val unchanged: () -> Boolean,
) {
    fun verify(expected: ReadingBackupPart) {
        if (part != expected || !unchanged()) {
            throw ReadingBackupFailure("${expected.title}在预览后已更新，请返回并重新核对。")
        }
    }
}

/** The review binds the inspected document, selected parts and their local snapshots together. */
internal class ReadingBackupReview(val payload: String, guards: List<ReadingBackupGuard>) {
    private val byPart = guards.associateBy { it.part }
    val selected = byPart.keys.toSet()

    init {
        require(selected.isNotEmpty() && selected.size == guards.size)
    }

    operator fun get(part: ReadingBackupPart): ReadingBackupGuard = byPart.getValue(part)

    fun verifyAll() {
        byPart.forEach { (part, guard) -> guard.verify(part) }
    }
}
