package dev.mangaflow.enhancement

import dev.mangaflow.data.Chapter
import dev.mangaflow.data.Manga
import dev.mangaflow.data.Page
import dev.mangaflow.data.SourceKeys
import dev.mangaflow.data.chapterSourceMangaId
import dev.mangaflow.enhancement.engine.EngineContent
import dev.mangaflow.enhancement.engine.EnhancementEngineIds
import dev.mangaflow.platform.sha256File
import dev.mangaflow.platform.storage.StorageFile
import dev.mangaflow.storage.BodySourceRegistry
import dev.mangaflow.storage.BodySourceRegistryEntry
import dev.mangaflow.storage.ChapterOfflineOwner
import dev.mangaflow.storage.DownloadEntry
import dev.mangaflow.storage.DownloadStore

/** Exact writer/reader partition, using the current registry for both actual source owners. */
internal fun offlineMangaContent(entry: DownloadEntry, sources: List<BodySourceRegistryEntry>): EnhancementContent? {
    if (entry.manga.sourceUrl == DownloadStore.LOCAL_SOURCE_URL) return EnhancementContent.MANGA
    val sourceId = runCatching {
        SourceKeys.decodeChapter(chapterSourceMangaId(entry.manga.id, entry.chapter), entry.chapter.id).sourceId
    }.getOrNull()
    val work = sources.firstOrNull { it.source.id == entry.manga.sourceId } ?: return null
    val chapter = sources.firstOrNull { it.source.id == sourceId } ?: return null
    return if (work.adult || chapter.adult) EnhancementContent.ADULT_MANGA else EnhancementContent.MANGA
}

sealed interface DownloadedMangaReadChoice {
    data object Original : DownloadedMangaReadChoice
    data class Prepared(val task: ReaderChapterEnhancementTask) : DownloadedMangaReadChoice
}

/** One navigation intent. It never becomes a stored work or global viewing preference. */
class DownloadedMangaReadTarget internal constructor(
    internal val entry: DownloadEntry,
    choice: DownloadedMangaReadChoice,
) {
    internal val preparedTask = (choice as? DownloadedMangaReadChoice.Prepared)?.task
    internal val owner = ChapterOfflineOwner(entry.id, entry.progress.generation)

    internal fun appliesTo(manga: Manga, chapter: Chapter) = entry.manga.id == manga.id && entry.chapter.id == chapter.id

    internal fun ownsChapter(manga: Manga, chapter: Chapter) = appliesTo(manga, chapter) &&
        entry.manga.sourceId == manga.sourceId &&
        entry.chapter.sourceId == chapter.sourceId && entry.chapter.sourceMangaId == chapter.sourceMangaId &&
        entry.chapter.sourceChapterId == chapter.sourceChapterId

    internal fun matches(current: DownloadEntry) = owner.matches(current) &&
        ownsChapter(current.manga, current.chapter) && entry.createdAt == current.createdAt

    internal fun preparedFor(current: DownloadEntry, content: EnhancementContent): ReaderChapterEnhancementTask? =
        preparedTask?.takeIf { task -> matches(current) && task.matchesPreparedDownload(current, content) }
}

internal fun ReaderChapterEnhancementTask.matchesPreparedDownload(entry: DownloadEntry, content: EnhancementContent) =
    offlineOwner?.matches(entry) == true && this.content == content && mangaId == entry.manga.id &&
        chapterId == entry.chapter.id && downloadCreatedAt == entry.createdAt && totalPages == entry.totalPages &&
        completedPages > 0 && policy.tier != QualityTier.ORIGINAL

internal data class PreparedMangaReaderSource(
    val store: DownloadStore,
    val task: ReaderChapterEnhancementTask,
    val sourceId: String,
    val entry: DownloadEntry,
    val registry: BodySourceRegistry,
) {
    val owner = checkNotNull(task.offlineOwner)
    fun canRead() = offlineMangaContent(entry, registry.entries.value) == task.content
}

internal data class PreparedMangaPageKey(
    val identity: EnhancedAssetIdentity,
    val content: EngineContent,
    val model: ReaderEnhancementModel,
    val parameters: ReaderEnhancementParameters,
    val width: Int,
    val height: Int,
)

/** The writer and the cache-only reader must normalize pins, source bytes and parameters identically. */
internal suspend fun preparedMangaPageKey(center: EnhancementCenter, task: ReaderChapterEnhancementTask,
    page: Page, source: StorageFile, sourceId: String, index: Int): PreparedMangaPageKey {
    val stamp = source.length() to source.lastModified()
    val info = center.engine.describeImage(source.path)
    val content = task.policy.style.pageContent(info.content)
    val inventory = center.inventory.value
    val pin = if (task.offlineDownloadReceipt != null) task.policy.activeMangaModels[content.mangaStyle()] else null
    val policy = if (pin == null) task.policy else {
        val selected = readyOfflineMangaPin(inventory, pin, content) ?: throw IncompatibleReaderModel(
            "${content.mangaStyle().label}首选模型当前不可用，保留此页原图",
            pageSpecific = task.policy.style == ImageStyle.AUTO)
        task.policy.copy(modelId = pin, scale = selected.nativeScale)
    }
    val model = selectReaderEnhancementModel(inventory, policy, content, info.height)
    val parameters = readerEnhancementParameters(center, model.engine, content)
    val digest = sha256File(source.path)
    check(stamp == (source.length() to source.lastModified())) { "原图在处理前发生变化" }
    val identity = EnhancedAssetIdentity(task.content.directory, sourceId, readerEnhancementSourceVersion(page),
        task.mangaId, task.chapterId, index.toString(), digest,
        model.model?.id ?: EnhancementEngineIds.LOCAL_DETAIL,
        model.model?.version ?: EnhancementEngineIds.LOCAL_DETAIL_VERSION,
        model.model?.sha256 ?: EnhancementEngineIds.LOCAL_DETAIL_DIGEST,
        model.scale, parameters.cacheIdentity, "png")
    return PreparedMangaPageKey(identity, content, model, parameters, info.width, info.height)
}
