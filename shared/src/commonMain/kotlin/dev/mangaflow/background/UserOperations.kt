package dev.mangaflow.background

import coil3.ImageLoader
import dev.mangaflow.data.plugins.ScriptSourcePackage
import dev.mangaflow.data.plugins.SourcePluginStore
import dev.mangaflow.net.DownloadRouteSnapshot
import dev.mangaflow.json.JSONObject
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.applicationContext
import dev.mangaflow.storage.BodySourceRegistry
import dev.mangaflow.storage.DownloadEntry
import dev.mangaflow.storage.DownloadStore
import dev.mangaflow.storage.LibraryBackupInfo
import dev.mangaflow.storage.ReadingBackupReview
import dev.mangaflow.storage.ReadingBackupPart
import dev.mangaflow.storage.LibraryStore
import dev.mangaflow.storage.WebDavBackupStore
import dev.mangaflow.storage.WebDavOverwriteReview
import dev.mangaflow.storage.WebDavTransferSnapshot
import dev.mangaflow.storage.StoredCacheItem
import dev.mangaflow.storage.StorageCacheStore
import dev.mangaflow.ui.platform.readDocumentText
import dev.mangaflow.ui.platform.releasePickedDocuments
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

internal object UserOperationKeys {
    const val CACHE = "settings:cache"
    const val BACKUP = "settings:backup"
    const val LOCAL_IMPORT = "downloads:local-import"
    const val SOURCE_INSTALL = "sources:install"
}

internal sealed interface LocalImportInput {
    class Drive(val book: dev.mangaflow.anime.cloud.DriveBook) : LocalImportInput
    data class Archive(val uri: String) : LocalImportInput
    data class Pdf(val uri: String) : LocalImportInput
    data class Images(val uris: List<String>) : LocalImportInput
    data class Folder(val uri: String) : LocalImportInput
    fun documents(): List<String> = when (this) {
        is Drive -> emptyList()
        is Archive -> listOf(uri)
        is Pdf -> listOf(uri)
        is Images -> uris
        is Folder -> listOf(uri)
    }
}

internal class InspectedReadingBackup(
    val payload: String, val info: LibraryBackupInfo, val webDavRevision: Long? = null,
)
internal class ExportedReadingBackup(val payload: String, val partial: Boolean)
internal class WebDavOperationDraft(
    val endpoint: String, val username: String, val password: String, val remotePath: String, val revision: Long,
) {
    suspend fun transferTarget(store: WebDavBackupStore, route: DownloadRouteSnapshot): WebDavTransferSnapshot {
        val snapshot = store.captureTransfer(route, revision)
        val config = snapshot.config
        if (endpoint != config.endpoint || username != config.username || remotePath != config.remotePath ||
            password.isNotEmpty() && password != snapshot.password)
            throw dev.mangaflow.storage.ReadingBackupFailure("备份目标已变化，请先保存连接后重新选择。")
        return snapshot
    }
}

/** Confirmed intent is copied before submission; these workers never capture a composable. */
internal fun ApplicationOperations.importLocal(
    store: DownloadStore, input: LocalImportInput, mangaTitle: String, chapterTitle: String,
    reviewed: dev.mangaflow.storage.ReviewedFolder? = null, restore: DownloadEntry? = null,
): ApplicationOperationHandle<DownloadEntry> {
    val acceptedInput = when (input) {
        is LocalImportInput.Images -> input.copy(uris = input.uris.toList())
        else -> input
    }
    return submit(UserOperationKeys.LOCAL_IMPORT, ApplicationOperationKind.LOCAL_IMPORT,
        if (restore == null) "导入本地漫画" else "修复本地章节",
        onTerminal = { releasePickedDocuments(acceptedInput.documents()) }) {
        when (acceptedInput) {
            is LocalImportInput.Drive -> store.importDriveBook(acceptedInput.book, mangaTitle, chapterTitle, restore)
            is LocalImportInput.Archive -> store.importArchive(acceptedInput.uri, mangaTitle, chapterTitle, restore)
            is LocalImportInput.Pdf -> store.importPdf(acceptedInput.uri, mangaTitle, chapterTitle, restore)
            is LocalImportInput.Images -> store.importImages(acceptedInput.uris, mangaTitle, chapterTitle, restore)
            is LocalImportInput.Folder -> if (reviewed == null) store.importFolder(acceptedInput.uri, mangaTitle, chapterTitle, restore)
                else {
                    require(reviewed.plan.uri == acceptedInput.uri)
                    store.importReviewedFolder(reviewed, mangaTitle, chapterTitle, restore) { completed, count ->
                        reportImportProgress(id, completed, count)
                    }
                }
        }
    }
}

internal data class StorageCleanupResult(val freedBytes: Long, val skipped: Int, val failed: Int,
    val accountingComplete: Boolean = true)
internal class StorageCleanupFailure(val result: StorageCleanupResult) :
    IllegalStateException("部分缓存未能清理，请刷新后重试")

/** The reviewed exact identities remain authoritative; deletion rechecks their live protection. */
internal fun ApplicationOperations.clearStorageCache(
    store: StorageCacheStore, imageLoader: ImageLoader, items: List<StoredCacheItem>,
    clearLegacy: Boolean, legacyRevision: Long?, legacyStamp: String?,
): ApplicationOperationHandle<StorageCleanupResult> {
    val reviewed = items.toList()
    return submit(UserOperationKeys.CACHE, ApplicationOperationKind.CACHE_CLEAR, "清理缓存") {
        var freed = 0L
        var skipped = 0
        var failed = 0
        var accountingComplete = false
        try {
            val result = store.clear(reviewed, clearLegacy, legacyRevision, legacyStamp,
                removeMemory = { keys ->
                    imageLoader.memoryCache?.let { memory ->
                        if (memory is dev.mangaflow.experience.ExperienceMemoryCache) memory.removeReviewed(keys)
                        else memory.keys.filter { it.key in keys }.forEach { memory.remove(it) }
                    }
                })
            freed += result.freedBytes
            skipped += result.skipped
            failed += result.failed
            accountingComplete = true


        } catch (cancel: kotlinx.coroutines.CancellationException) {
            throw cancel
        } catch (_: Exception) {
            throw StorageCleanupFailure(StorageCleanupResult(freed, skipped, failed + 1, accountingComplete))
        }
        StorageCleanupResult(freed, skipped, failed).also { result ->
            if (result.failed > 0) throw StorageCleanupFailure(result)
        }
    }
}

internal fun ApplicationOperations.exportReadingBackup(
    library: LibraryStore, selected: Set<ReadingBackupPart>, confirmed: Boolean,
): ApplicationOperationHandle<ExportedReadingBackup> {
    val accepted = selected.toSet()
    require(confirmed && accepted.isNotEmpty())
    return submit(UserOperationKeys.BACKUP, ApplicationOperationKind.BACKUP_EXPORT, "准备阅读备份") {
        ExportedReadingBackup(library.exportBackup(accepted), accepted.size != ReadingBackupPart.entries.size)
    }
}

internal fun ApplicationOperations.inspectReadingBackup(
    context: PlatformContext, library: LibraryStore, uri: String,
): ApplicationOperationHandle<InspectedReadingBackup> {
    val application = applicationContext(context)
    return submit(UserOperationKeys.BACKUP, ApplicationOperationKind.BACKUP_INSPECT, "读取阅读备份",
        onTerminal = { releasePickedDocuments(listOf(uri)) }) {
        val payload = readDocumentText(application, uri, maxBytes = 8 * 1024 * 1024)
        InspectedReadingBackup(payload, library.inspectBackup(payload))
    }
}

internal fun ApplicationOperations.restoreReadingBackup(
    library: LibraryStore, review: ReadingBackupReview, allProfilesConfirmed: Boolean,
    webDavRevision: Long? = null,
): ApplicationOperationHandle<String> {
    val accepted = review.selected
    require(accepted.isNotEmpty() && (allProfilesConfirmed || accepted.none { it.includesAllProfiles }))
    return submit(UserOperationKeys.BACKUP, ApplicationOperationKind.BACKUP_RESTORE,
        "恢复阅读记录") { library.restoreBackup(review, webDavRevision) }
}

/** Configuration and route intent are fixed for this explicit operation, never silently replayed. */
internal fun ApplicationOperations.webDav(
    library: LibraryStore, store: WebDavBackupStore,
    action: String, draft: WebDavOperationDraft?, route: DownloadRouteSnapshot,
    overwrite: WebDavOverwriteReview?, confirmed: Boolean, selected: Set<ReadingBackupPart>,
): ApplicationOperationHandle<InspectedReadingBackup?> {
    val revision = draft?.revision ?: store.connectionRevision.value
    val selectedParts = selected.toSet()
    require(overwrite == null || (action == "upload" && overwrite.selected == selectedParts))
    require(action != "upload" || (confirmed && selectedParts.isNotEmpty()))
    val kind = when (action) {
        "upload" -> ApplicationOperationKind.WEBDAV_UPLOAD
        "download" -> ApplicationOperationKind.WEBDAV_READ
        else -> ApplicationOperationKind.WEBDAV_SAVE
    }
    val title = when (action) { "upload" -> "上传阅读备份"; "download" -> "读取远端备份"; else -> "保存备份连接" }
    return submit(UserOperationKeys.BACKUP, kind, title) {
        if (action == "clear") {
            store.clearAtRevision(revision)
            return@submit null
        }
        val accepted = requireNotNull(draft)
        if (action == "upload") {
            val snapshot = accepted.transferTarget(store, route)
            val payload = overwrite?.payload ?: library.exportBackup(selectedParts)
            store.upload(payload, snapshot, overwrite)
            return@submit null
        }
        when (action) {
            "download" -> {
                val snapshot = accepted.transferTarget(store, route)
                val payload = store.download(snapshot)
                InspectedReadingBackup(payload, library.inspectBackup(payload), snapshot.revision)
            }
            "save" -> {
                store.saveAtRevision(accepted.endpoint, accepted.username, accepted.remotePath,
                    accepted.password.takeIf { it.isNotEmpty() }, revision)
                null
            }
            else -> error("未知 WebDAV 操作")
        }
    }
}

internal fun ApplicationOperations.installSource(
    store: SourcePluginStore, registry: BodySourceRegistry, bundle: ScriptSourcePackage, markAdult: Boolean,
    expectedDigest: String?,
): ApplicationOperationHandle<String> {
    val sourceEpoch = store.restoreEpoch
    val registryEpoch = registry.restoreEpoch
    val accepted = bundle.copy(metadata = JSONObject(bundle.metadata.toString()))
    return submit(UserOperationKeys.SOURCE_INSTALL,
        ApplicationOperationKind.SOURCE_INSTALL, "安装漫画源") {
        store.install(accepted, expectedDigest, sourceEpoch)
        withTimeout(10_000L) {
            registry.entries.first { entries -> entries.any {
                it.isInstalled && it.source.id == accepted.sourceId && it.source.revision == accepted.digest
            } }
        }
        registry.enableInstalled(accepted.sourceId, accepted.digest, markAdult, registryEpoch) {
            store.restoreEpoch == sourceEpoch &&
                store.installed.value.any { it.sourceId == accepted.sourceId && it.digest == accepted.digest }
        }
        accepted.metadata.optString("name")
    }
}
