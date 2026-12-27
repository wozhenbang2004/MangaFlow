package dev.mangaflow.ui

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.Modifier
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import dev.mangaflow.data.Chapter
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.storage.ChapterPreparationState
import dev.mangaflow.storage.DownloadEntry
import dev.mangaflow.storage.DownloadStatus
import dev.mangaflow.storage.ReadingProgress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

internal enum class CatalogReading(val label: String) {
    ALL("全部"), NEW("未读"), STARTED("在读"), FINISHED("读完"), DOWNLOADED("已下载"), OFFLINE_QUEUE("离线待看");

    val localOnly: Boolean get() = this == DOWNLOADED || this == OFFLINE_QUEUE
}

@Composable
internal fun chapterReadingOptions(historyKnown: Boolean, hasCopies: Boolean, applied: CatalogReading): List<CatalogReading> =
    remember(historyKnown, hasCopies, applied) {
        CatalogReading.entries.filter { option ->
            option == CatalogReading.ALL || option == applied ||
                when (option) {
                    CatalogReading.DOWNLOADED -> hasCopies
                    CatalogReading.OFFLINE_QUEUE -> historyKnown && hasCopies
                    else -> historyKnown
                }
        }
    }

@Composable
internal fun ChapterReadingTabs(
    options: List<CatalogReading>, applied: CatalogReading, enabled: Boolean,
    sizeOf: (CatalogReading) -> Int?, modifier: Modifier, onSelect: (CatalogReading) -> Unit,
) {
    val counts = options.map { sizeOf(it) }
    val names = options.map { it.label }
    BoxWithConstraints(modifier) {
        val compact = maxWidth < (options.size * 46 + 42).dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
        val labels = if (compact) options.map {
            when (it) {
                CatalogReading.DOWNLOADED -> "本地"
                CatalogReading.OFFLINE_QUEUE -> "待看"
                else -> it.label
            }
        } else names
        CollectionTabs(labels, options.indexOf(applied), { index -> onSelect(options[index]) },
            enabled = enabled, counts = counts, unit = "章", descriptions = names)
    }
}

// The reading groups share one snapshot of chapter identity and reading progress. Switching a tab
// does not rescan variants, and an in-flight projection cannot own taps for the next query.
internal class ChapterBuckets(val rows: List<Chapter>) {
    val unread = mutableListOf<Chapter>()
    val started = mutableListOf<Chapter>()
    val finished = mutableListOf<Chapter>()
    val downloaded = mutableListOf<Chapter>()
    val offlineQueue = mutableListOf<Chapter>()

    fun insert(row: Chapter, progress: ReadingProgress?) {
        when {
            progress == null -> unread.add(row)
            detailReadingFraction(progress) == 1f -> finished.add(row)
            else -> started.add(row)
        }
    }

    fun readingRows(filter: CatalogReading): List<Chapter> = when (filter) {
        CatalogReading.ALL -> rows
        CatalogReading.DOWNLOADED -> downloaded
        CatalogReading.OFFLINE_QUEUE -> offlineQueue
        CatalogReading.NEW -> unread
        CatalogReading.STARTED -> started
        CatalogReading.FINISHED -> finished
    }
}

@Composable
internal fun rememberChapterBuckets(
    rows: List<Chapter>?, positions: Map<String, ReadingProgress>?, latest: ReadingProgress?,
    completeIds: Set<String>, mergeEditions: Boolean = true,
): ChapterBuckets? {
    if (rows == null) return null
    fun build(context: kotlin.coroutines.CoroutineContext): ChapterBuckets {
        val groups = ChapterBuckets(rows)
        for ((index, row) in rows.withIndex()) {
            if (index % 64 == 0) context.ensureActive()
            // The embedded reader can only change to an ID from its current session.
            // The detail view can also resolve a merged edition through its source owner.
            val progress = if (positions == null) null else
                if (mergeEditions) ChapterKeys(row).progress(positions, latest) else positions[row.id]
            if (positions != null) groups.insert(row, progress)
            if (completeIds.isNotEmpty() && (row.id in completeIds ||
                    mergeEditions && row.variants.any { it.storageId in completeIds })) {
                groups.downloaded.add(row)
                if (positions != null && detailReadingFraction(progress) != 1f) groups.offlineQueue.add(row)
            }
        }
        return groups
    }
    if (rows.size < 256) return remember(rows, positions, latest, completeIds, mergeEditions) { build(kotlin.coroutines.EmptyCoroutineContext) }
    val result = remember(rows, positions, latest, completeIds, mergeEditions) { mutableStateOf<ChapterBuckets?>(null) }
    LaunchedEffect(result) {
        result.value = withContext(Dispatchers.Default) { build(coroutineContext) }
    }
    return result.value
}

/** Share encoded variant IDs between the visible row's reading, preparation and transfer states. */
internal class ChapterKeys(private val chapter: Chapter) {
    private val primary = chapter.id
    private val variants = if (chapter.variants.isEmpty()) emptyList() else chapter.variants.map { it.storageId }

    fun contains(record: ReadingProgress?): Boolean =
        record != null && (record.chapterId == primary || record.chapterId in variants)

    fun progress(positions: Map<String, ReadingProgress>?, latest: ReadingProgress?): ReadingProgress? {
        // The latest source may have a different page count from a previously finished edition.
        if (contains(latest)) return latest
        if (positions.isNullOrEmpty()) return null
        var recent: ReadingProgress? = null
        for (id in variants) {
            val record = positions[id] ?: continue
            if (detailReadingFraction(record) == 1f) return record
            if (recent == null || record.updatedAt > recent.updatedAt) recent = record
        }
        return positions[primary] ?: recent
    }

    fun localProgress(entry: DownloadEntry, positions: Map<String, ReadingProgress>?, latest: ReadingProgress?): ReadingProgress? =
        latest?.takeIf { it.chapterId == entry.chapter.id } ?: positions?.get(entry.chapter.id)

    fun completed(entries: Map<String, DownloadEntry>): DownloadEntry? {
        fun ready(id: String) = entries[id]?.takeIf { it.status == DownloadStatus.COMPLETED }
        return ready(primary) ?: variants.firstNotNullOfOrNull(::ready)
    }

    fun download(entries: Map<String, DownloadEntry>): DownloadEntry? {
        entries[primary]?.let { return it }
        var first: DownloadEntry? = null
        for (id in variants) {
            val entry = entries[id] ?: continue
            if (entry.status == DownloadStatus.COMPLETED) return entry
            if (first == null) first = entry
        }
        return first
    }

    /** The ordinary catalogue still opens the default variant when it borrows this badge. */
    fun alternateDownloadLabel(entries: Map<String, DownloadEntry>, preparations: Map<String, ChapterPreparationState>,
        entry: DownloadEntry?, downloadMode: Boolean): String? {
        if (platformKind != PlatformKind.ANDROID || downloadMode || entry == null ||
            entry.status != DownloadStatus.COMPLETED || entry.chapter.id == primary ||
            primary in entries || primary in preparations) return null
        val defaultSource = chapter.variants.firstOrNull { it.storageId == primary }?.sourceId
            ?.takeIf { it.isNotBlank() } ?: return null
        return "其他来源已下载".takeIf {
            chapter.variants.any { it.storageId == entry.chapter.id && it.sourceId.isNotBlank() && it.sourceId != defaultSource }
        }
    }

    fun preparation(records: Map<String, ChapterPreparationState>, entry: DownloadEntry?): ChapterPreparationState? {
        if (records.isEmpty()) return null
        // An active transfer owns its own progress. Only a retry of the same version may replace
        // a paused or failed transfer's mark while its new manifest is being prepared.
        return when (entry?.status) {
            null -> records[primary] ?: variants.firstNotNullOfOrNull { records[it] }
            DownloadStatus.FAILED, DownloadStatus.PAUSED -> records[entry.chapter.id]
            else -> null
        }
    }
}
