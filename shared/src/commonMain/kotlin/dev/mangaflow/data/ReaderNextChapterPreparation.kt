package dev.mangaflow.data

/** Display at the moment the upcoming chapter was requested. A resize must not
 * invalidate completed transfers or reset their byte budget. */
enum class ReaderOpeningLayout { SINGLE, PAIRS, COVER_ALONE }

enum class ReaderNextChapterPreparationPhase { QUEUED, MANIFEST, PREPARING, READY, DEFERRED, FAILED }

/** A bounded look-ahead owned by the visible chapter; never part of its current page window. */
data class ReaderNextChapterPreparation(
    val sessionEpoch: Long,
    val workId: String,
    val currentChapterId: String,
    val chapterId: String,
    val chapterTitle: String,
    val sourceId: String,
    val sourceMangaId: String,
    val phase: ReaderNextChapterPreparationPhase,
    val totalPages: Int? = null,
    val requestedPages: Int = 0,
    /** Currently inspected original artifacts, not launches or decoded previews. */
    val originalReadyPages: Int = 0,
    val queuedPages: Int = 0,
    /** Work admitted to resolution, transfer or cache inspection, not coroutine count. */
    val activePages: Int = 0,
    val resolvingPages: Int = 0,
    val downloadingPages: Int = 0,
    val checkingPages: Int = 0,
    val failedPages: Int = 0,
    val deferredPages: Int = 0,
    /** Image body bytes actually observed in this attempt; no cache-size or budget substitution. */
    val receivedBytes: Long? = null,
    val reason: String? = null,
    /** Directory intent is queued separately from the upcoming image window. */
    val manifestQueued: Boolean = false,
    /** Actual ownership of the existing directory admission, never inferred from phase. */
    val manifestActive: Boolean = false,
    /** Zero-based page at the head of this preparation window, independent of completion. */
    val landingPageIndex: Int = 0,
    /** Another original in the opening spread. Its index may precede the saved page. */
    val openingLayout: ReaderOpeningLayout? = null,
    val openingPartnerIndex: Int? = null,
    val openingReadyPages: Int = 0,
    /** Only a transient directory failure before the first page ticket is eligible. */
    val canRetryManifest: Boolean = false,
    val attemptId: Long = 0L,
) {
    val openingSize: Int get() = if (openingPartnerIndex == null) 1 else 2
    val openingReady: Boolean get() = requestedPages > 0 && openingReadyPages == openingSize
    val openingLabel: String get() {
        val page = landingPageIndex + 1
        val other = openingPartnerIndex?.plus(1) ?: return "第 $page 页"
        return "第 ${minOf(page, other)}–${maxOf(page, other)} 页"
    }
}
