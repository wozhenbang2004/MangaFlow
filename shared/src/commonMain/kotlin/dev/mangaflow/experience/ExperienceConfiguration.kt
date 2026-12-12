package dev.mangaflow.experience

import dev.mangaflow.reader.ReaderRecoveryPreferences

enum class ExperienceMode { AUTO, ECO, PERFORMANCE }
enum class PrefetchMode { SMART, OFF, MANUAL }
enum class RefreshPreference { SYSTEM, INTERACTION, MANUAL }
enum class SourceRecoveryMode { OFF, BALANCED, AGGRESSIVE }

// Only reading-window preferences use this marker. It is never a byte allocation or worker count.
internal const val UNLIMITED_PREFETCH = Int.MAX_VALUE
internal const val DEFAULT_NEXT_CHAPTER_PAGES = 3

internal fun prefetchPageLabel(pages: Int): String = when (pages) {
    UNLIMITED_PREFETCH -> "不设上限"
    0 -> "关闭"
    else -> "$pages 页"
}

/** Null follows the adaptive goal. Explicit values are the user's requested allocation, without a product ceiling. */
data class ExperienceOverrides(
    val prefetchMode: PrefetchMode = PrefetchMode.SMART,
    val ahead: Int? = null,
    val behind: Int? = null,
    val prefetchRequests: Int? = null,
    val prefetchMiB: Int? = null,
    val crossChapter: Boolean = true,
    val allowMeteredPrefetch: Boolean = false,
    val readerRequests: Int? = null,
    val resolveRequests: Int? = null,
    val decodeRequests: Int? = null,
    val downloadPages: Int? = null,
    val sourcePages: Int? = null,
    val chapters: Int? = null,
    val yieldToReading: Boolean = true,
    val memoryMiB: Int? = null,
    val diskMiB: Int? = null,
    val refresh: RefreshPreference? = null,
    val refreshHz: Int? = null,
    val batteryProtection: Boolean = true,
    val allowBackgroundDownloads: Boolean = true,
    /** Total nearby image count across both sides, excluding the visible viewport; not a resident-memory guarantee. */
    val decodedPrefetchPages: Int? = null,
    val sourceRecovery: SourceRecoveryMode? = null,
    val browseWarmup: Boolean = true,
    val standbySources: Int? = null,
    val standbyPages: Int = 3,
    val standbyMiB: Int? = null,
    val standbyMemoryWarmup: Boolean = true,
    val readerStatusPlacement: ReaderStatusPlacement = ReaderStatusPlacement.BOTTOM,
    val contentCache: ContentCachePreferences = ContentCachePreferences(),
    val runtime: ExperienceRuntimePreferences = ExperienceRuntimePreferences(),
    val recovery: ReaderRecoveryPreferences = ReaderRecoveryPreferences(),
)

/** Selected mode's automatic intent; explicit allocations are applied independently. */
data class ExperienceGoalBudget(
    val prefetchAhead: Int = 6,
    val prefetchBehind: Int = 1,
    val decodedPrefetchPages: Int = 1,
    val backgroundPages: Int = 2,
    val chapterParallelism: Int = 2,
    val sourceParallelism: Int = 2,
    val readerRequests: Int = 2,
    val resolveRequests: Int = 2,
    val decodeRequests: Int = 1,
    val prefetchRequests: Int = 1,
    val prefetchBytes: Long = 24L * EXPERIENCE_MIB,
    val standbySources: Int = 1,
    val browseWarmup: Boolean = true,
    val memoryCacheFraction: Double = .18,
    val diskCacheBytes: Long = 512L * EXPERIENCE_MIB,
    val sourceHedgeDelayMillis: Long = 1_800L,
    val sourceRecovery: SourceRecoveryMode = SourceRecoveryMode.BALANCED,
)

data class ExperienceBudget(
    val mode: ExperienceMode,
    val backgroundPages: Int,
    val prefetchAhead: Int,
    val prefetchBehind: Int,
    val preferHighRefresh: Boolean,
    val memoryCacheFraction: Double,
    val diskCacheBytes: Long,
    val reason: String,
    val chapterParallelism: Int = 1,
    val sourceParallelism: Int = 1,
    val readerRequests: Int = 2,
    val resolveRequests: Int = 2,
    val decodeRequests: Int = 1,
    val prefetchRequests: Int = 1,
    val prefetchBytes: Long = 0L,
    /** Working encoded buffers for memory-backed script transfers, separate from the disk window. */
    val materializationBytes: Long = 0L,
    val crossChapter: Boolean = false,
    /** New background admissions yield; already admitted transfers may still be running. */
    val downloadsYieldingToReader: Boolean = false,
    val memoryCacheBytes: Long? = null,
    val refreshHz: Int? = null,
    val protections: List<String> = emptyList(),
    val foreground: Boolean = false,
    val decodedPrefetchPages: Int = 0,
    val standbySources: Int = 0,
    val standbyPages: Int = 3,
    val standbyMemoryWarmup: Boolean = true,
    val standbyPauseReason: String? = null,
    val standbyBytes: Long? = null,
    val browseWarmup: Boolean = false,
    val sourceHedgeDelayMillis: Long = 1_800L,
    val sourceRecovery: SourceRecoveryMode = SourceRecoveryMode.OFF,
    val goal: ExperienceGoalBudget = ExperienceGoalBudget(),
    val runtime: ExperienceRuntimePreferences = ExperienceRuntimePreferences(),
    val recovery: ReaderRecoveryPreferences = ReaderRecoveryPreferences(),
    val diskReserveBytes: Long = 0L,
    val visibleImageRequests: Int? = 2,
) {
    val standbyPrefetchBytes: Long get() = if (standbySources > 0)
        standbyBytes ?: (prefetchBytes / 4L) else 0L
    private val sharedStandbyBytes: Long get() = if (standbyBytes == null) standbyPrefetchBytes else 0L
    val nextChapterPrefetchBytes: Long get() = when {
        !crossChapter || runtime.nextChapterPages == 0 -> 0L
        prefetchAhead == 0 && prefetchBehind == 0 -> (prefetchBytes - sharedStandbyBytes).coerceAtLeast(0L)
        else -> prefetchBytes / 4L
    }
    val adjacentPrefetchBytes: Long get() = (prefetchBytes - nextChapterPrefetchBytes - sharedStandbyBytes).coerceAtLeast(0L)
}

/** Only actual sensors are populated. JVM heap is labelled separately from physical RAM. */
data class ExperienceResources(
    val device: ExperienceDeviceInfo = ExperienceDeviceInfo(),
    val sampledAtMillis: Long? = null,
    val processCpuLoad: Double? = null,
    val processResidentBytes: Long? = null,
    val processProportionalBytes: Long? = null,
    val totalDiskBytes: Long? = null,
    val lowMemoryDevice: Boolean? = null,
    val memoryPressure: Boolean? = null,
    val lowPower: Boolean? = null,
    /** 0 nominal, 1 elevated, 2 serious, 3 critical. */
    val thermalPressure: Int? = null,
    val freeDiskBytes: Long? = null,
    val processHeapBytes: Long? = null,
    val processHeapLimitBytes: Long? = null,
    val availableMemoryBytes: Long? = null,
    val totalMemoryBytes: Long? = null,
    val processorCount: Int? = null,
    val cpuLoad: Double? = null,
    val batteryPercent: Int? = null,
    val charging: Boolean? = null,
    val metered: Boolean? = null,
    val networkAvailable: Boolean? = null,
    val supportedRefreshRates: List<Int> = emptyList(),
)

internal data class PlaybackGpuReading(val name: String, val percent: Double)
internal data class PlaybackDeviceReading(
    val cpuPercent: Double? = null,
    val gpu: PlaybackGpuReading? = null,
    val processWorkingSetBytes: Long? = null,
)

/** Collected by visible controls and the detailed playback status view. */
internal expect fun playbackDeviceReadings(): kotlinx.coroutines.flow.Flow<PlaybackDeviceReading>

/**
 * Cache-owned bytes and cumulative removals for this cache instance, not process RSS/native tiles.
 * Timestamps share the platform monotonic clock; they are not wall-clock dates.
 */
data class ExperienceMemoryCacheUsage(
    val bytes: Long,
    val limit: Long,
    val entries: Int,
    val idleMinutes: Int,
    val sampledAtMillis: Long,
    val nextExpiryAtMillis: Long?,
    val lastReclaimedAtMillis: Long?,
    val expiredEntries: Long,
    val expiredBytes: Long,
    val evictedEntries: Long,
    val evictedBytes: Long,
    val clearedEntries: Long,
    val clearedBytes: Long,
    val rangeEntries: Long = 0L,
    val rangeBytes: Long = 0L,
)

data class ExperienceUsage(
    val resources: ExperienceResources = ExperienceResources(),
    val memoryBytes: Long? = null,
    val memoryLimit: Long? = null,
    val memoryCacheBasisBytes: Long? = null,
    val memoryCache: ExperienceMemoryCacheUsage? = null,
    val materializationBytes: Long = 0L,
    val diskBytes: Long? = null,
    val imageDiskBytes: Long? = null,
    val diskSampledAtMillis: Long? = null,
    val diskProtectedBytes: Long? = null,
    val diskReclaimableBytes: Long? = null,
    val diskAreas: List<ExperienceCacheAreaUsage> = emptyList(),
    val diskLimit: Long? = null,
    val diskResizePending: Boolean = false,
    val cacheError: String? = null,
    val activeChapters: Int = 0,
    val activeBackgroundPages: Int = 0,
    val activeReaderImages: Int = 0,
    val activeResolves: Int = 0,
    val activeDecodes: Int = 0,
    val activeTileDecodes: Int = 0,
    val activePreparations: Int = 0,
    val activePrefetch: Int = 0,
    val queuedTasks: Int = 0,
    val prefetchReservedBytes: Long = 0L,
    val imageRequests: Long = 0L,
    val memoryHits: Long = 0L,
    val diskHits: Long = 0L,
    val prefetchedPages: Long = 0L,
    val prefetchHits: Long = 0L,
    val requestP95Millis: Long? = null,
    val decodeP95Millis: Long? = null,
    val decodeQueueP95Millis: Long? = null,
    /** Cumulative measured decode output, not resident cache or peak application memory. */
    val decodedBytes: Long = 0L,
    val optionalDecodes: Long = 0L,
    val transferredBytes: Long = 0L,
    val transferMillis: Long = 0L,
    val throttledSources: Int = 0,
    val frameP95Millis: Double? = null,
    val frameP99Millis: Double? = null,
    val observedHeapPeakBytes: Long? = null,
    val observedResidentPeakBytes: Long? = null,
    val observedProportionalPeakBytes: Long? = null,
    val observedImageMemoryPeakBytes: Long? = null,
    val observedDiskPeakBytes: Long? = null,
    val decodedPageP90Bytes: Long? = null,
    val decodedPageMaxBytes: Long? = null,
    val decodedSampleCount: Int = 0,
    val activeEnhancements: Int = 0,
    /** Active native playback reservations, not a count of completed GPU frames. */
    val activeRealtimeRenderers: Int = 0,
)

data class ExperienceCacheAreaUsage(
    val id: String, val label: String, val bytes: Long,
    val protectedBytes: Long = 0L, val reclaimableBytes: Long = 0L,
)

internal expect fun readExperienceResources(context: dev.mangaflow.platform.PlatformContext): ExperienceResources
internal expect fun observeExperienceResources(
    context: dev.mangaflow.platform.PlatformContext, changed: (Boolean) -> Unit,
): () -> Unit

internal const val EXPERIENCE_MIB = 1024L * 1024L
