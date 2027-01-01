package dev.mangaflow.anime

import dev.mangaflow.anime.cloud.*
import kotlinx.coroutines.flow.collectLatest
import dev.mangaflow.anime.player.AnimePlayer
import dev.mangaflow.anime.player.AnimeEnhancementProtection
import dev.mangaflow.anime.player.AnimeEnhancementProtectionCause
import dev.mangaflow.anime.player.AnimePlayerCapability
import dev.mangaflow.anime.player.AnimePlayerPhase
import dev.mangaflow.anime.player.AnimePlayerRequest
import dev.mangaflow.anime.player.AnimePlayerState
import dev.mangaflow.anime.player.AnimeVisibleWatch
import dev.mangaflow.anime.player.AnimePlayerTrack
import dev.mangaflow.anime.player.AnimeSubtitleChoice
import dev.mangaflow.anime.player.AnimeTrackKind
import dev.mangaflow.anime.player.AnimeNativeVideoStatistics
import dev.mangaflow.anime.player.AnimePlayerOptions
import dev.mangaflow.anime.player.AnimePreparedVideoRequest
import dev.mangaflow.anime.player.AnimeStartupCacheRequest
import dev.mangaflow.anime.player.AnimeStartupCacheResult
import dev.mangaflow.anime.player.ANIME_ENHANCED_FRAME_FRESH_MS
import dev.mangaflow.anime.player.AnimeVideoEnhancementMode
import dev.mangaflow.anime.player.AnimeVideoEnhancementPhase
import dev.mangaflow.anime.player.AnimeLocalMedia
import dev.mangaflow.anime.downloads.AnimeDownloadEnqueueResult
import dev.mangaflow.anime.downloads.AnimeDownloadPostAction
import dev.mangaflow.anime.downloads.AnimeDownloadStatus
import dev.mangaflow.anime.downloads.AnimeDownloadEntry
import dev.mangaflow.anime.downloads.AnimeOfflineSeries
import dev.mangaflow.anime.downloads.represents
import dev.mangaflow.anime.downloads.AnimeEpisodeDownloadChoice
import dev.mangaflow.anime.downloads.AnimeEpisodeDownloadTarget
import dev.mangaflow.anime.downloads.animeOfflineDownloadChoices
import dev.mangaflow.anime.downloads.captureAnimeDownloadEnhancement
import dev.mangaflow.anime.downloads.mayBeSingleMp4ForOfflineEnhancement
import dev.mangaflow.anime.downloads.checkAnimeDownloadInput
import dev.mangaflow.anime.player.androidPictureRate
import dev.mangaflow.anime.player.createAnimePlayer
import dev.mangaflow.anime.player.isNearAnimeEpisodeEnd
import dev.mangaflow.anime.player.playbackIdentity
import dev.mangaflow.anime.sources.AnimeMetadataRepository
import dev.mangaflow.anime.sources.BANGUMI_PROVIDER
import dev.mangaflow.anime.sources.ANILIST_PROVIDER
import dev.mangaflow.anime.sources.DoubanAnimeRepository
import dev.mangaflow.anime.sources.DOUBAN_PROVIDER
import dev.mangaflow.anime.sources.AnimeProvider
import dev.mangaflow.anime.sources.AnimeDiscoveryRepository
import dev.mangaflow.anime.sources.AnimeTagDirectoryRepository
import dev.mangaflow.anime.sources.AnimeDiscussionController
import dev.mangaflow.anime.sources.AnimeSourceBrowseController
import dev.mangaflow.anime.sources.AnimeSourceException
import dev.mangaflow.anime.sources.stopsAutomaticDiscovery
import dev.mangaflow.anime.sources.requiresAccessCheck
import dev.mangaflow.anime.sources.AnimeSourceRepository
import dev.mangaflow.anime.sources.AnimeSourceStage
import dev.mangaflow.anime.sources.AnimeTrackingRepository
import dev.mangaflow.anime.sources.TvtFunPlaybackException
import dev.mangaflow.anime.sources.animeHash
import dev.mangaflow.anime.sources.animeMediaUrl
import dev.mangaflow.anime.sources.animeContentIdentity
import dev.mangaflow.anime.sources.isRetiredAnimeSource
import dev.mangaflow.anime.sources.sourceEpisodeKind
import dev.mangaflow.anime.sources.lanerc.LanercCapabilityException
import dev.mangaflow.anime.sources.lanerc.LanercMediaSniffingUnsupported
import dev.mangaflow.anime.sources.lanerc.LanercProvider
import dev.mangaflow.anime.sources.lanerc.ManualAnimeMeasurement
import dev.mangaflow.anime.sources.lanerc.LanercSourceKind
import dev.mangaflow.anime.sources.lanerc.readRelated
import dev.mangaflow.net.DownloadCategory
import dev.mangaflow.net.DownloadRouteException
import dev.mangaflow.net.DownloadRouteSnapshot
import dev.mangaflow.net.DownloadRouteMode
import dev.mangaflow.net.DownloadRoutingStore
import dev.mangaflow.net.SourceNetworkSettings
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.platform.randomUuid
import dev.mangaflow.platform.wallTimeMillis
import dev.mangaflow.platform.monotonicTimeMillis
import dev.mangaflow.platform.normalizeNfkc
import dev.mangaflow.platform.storage.StorageLock
import dev.mangaflow.tracking.MangaTrackingAuthorization
import dev.mangaflow.tracking.MangaTrackingBuildConfig
import dev.mangaflow.tracking.MangaTrackingProvider
import dev.mangaflow.tracking.createTrackingWebsiteAuthorization
import dev.mangaflow.tracking.isCurrent
import kotlinx.atomicfu.locks.synchronized
import dev.mangaflow.enhancement.*
import dev.mangaflow.enhancement.engine.EngineContent
import dev.mangaflow.enhancement.engine.EngineModel
import dev.mangaflow.enhancement.engine.EnhancementEngineIds
import dev.mangaflow.experience.ExperiencePolicyStore
import dev.mangaflow.experience.PrefetchMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.isActive
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.delay
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield
import kotlinx.coroutines.withContext
import kotlinx.datetime.TimeZone
import kotlinx.datetime.LocalDate
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant

internal data class AnimeRelatedSourceRequest(
    val subjectId: String, val sourceId: String, val sourceName: String,
    val titleId: String, val titleUrl: String, val revision: String,
    val generation: Long, val restoreEpoch: Long, val route: DownloadRouteSnapshot,
    /** Only a refreshed, older saved binding carries this catalogue-read receipt. */
    val refreshReceipt: Long? = null,
)

private val RANGE_NUMBER_PREFIX = Regex("""^第\s*[0-9０-９]+\s*[集话話回]""")
private val RANGE_NON_REGULAR_CAPTION = Regex(
    """(?:^|[^a-z0-9])(?:special|ova|oad|recap|opening|ending|(?:nc)?op|(?:nc)?ed)(?![a-z])|番外|花絮|総集編""",
    RegexOption.IGNORE_CASE,
)
private const val ONLINE_ANIME_SOURCE_BYTES = 24L * 1024 * 1024
private const val ONLINE_ANIME_RESULT_BYTES = 64L * 1024 * 1024
private const val ANIME_STARTUP_RESOLVE_PARALLELISM = 4
private const val ANIME_STARTUP_HEDGE_DELAY_MS = 160L
private const val ANIME_READY_QUALITY_GRACE_MS = 60L
private const val ANIME_RESUME_ALIGNMENT_WINDOW_MS = 15_000L
private const val ANIME_DRIVE_LOOKUP_MS = 35_000L
private const val ANIME_EARLY_PLAYBACK_MS = 10_000L
private const val ANIME_SUSTAINED_PLAYBACK_MS = 60_000L
private const val ANIME_SUSTAINED_STALL_MS = 6_000L
private const val ANIME_STANDBY_LIFETIME_MS = 15_000L
private const val ANIME_WATCH_CHECKPOINT_MS = 15_000L

/** The marker belongs to the open cut. A new source can have a different duration. */
internal data class AnimeEndingOffer(
    val subjectId: String, val episodeId: String, val assetId: String,
    val sessionGeneration: Long, val timelineGeneration: Long,
    val durationMs: Long, val startMs: Long,
) {
    fun matches(playback: AnimePlayerState): Boolean =
        playback.sessionGeneration == sessionGeneration && playback.timelineGeneration == timelineGeneration &&
            playback.assetKey == assetId && playback.episodeId == episodeId && playback.durationMs == durationMs &&
            playback.phase == AnimePlayerPhase.READY && !playback.awaitingSeek && playback.positionMs in 0L until startMs

    fun countdown(playback: AnimePlayerState): Int? {
        if (!matches(playback)) return null
        return playback.animeEndCountdown(startMs)
    }
}

internal fun AnimePlayerState.animeEndCountdown(endMs: Long = durationMs): Int? {
    if (!isPlaying || awaitingSeek || playbackSuppressed || inPictureInPicture ||
        positionMs !in 0L until endMs) return null
    val rate = speed.toDouble().takeIf { it.isFinite() && it > 0.0 } ?: 1.0
    return kotlin.math.ceil((endMs - positionMs) / rate / 1_000.0).toInt().takeIf { it in 1..10 }
}

/** Only the seek issued for this opening, never a later scrub to the same position. */
internal data class AnimeOpeningOffer(
    val subjectId: String, val episodeId: String, val assetId: String,
    val sessionGeneration: Long, val timelineGeneration: Long, val durationMs: Long, val targetMs: Long,
) {
    fun matches(playback: AnimePlayerState): Boolean =
        playback.sessionGeneration == sessionGeneration && playback.timelineGeneration == timelineGeneration &&
            playback.assetKey == assetId && playback.episodeId == episodeId && playback.durationMs == durationMs &&
            playback.phase == AnimePlayerPhase.READY && !playback.awaitingSeek && !playback.inPictureInPicture &&
            playback.userSeekTimeline != timelineGeneration && playback.positionMs > 0L &&
            playback.positionMs - targetMs in -1_000L..10_000L
}

private val animeShelfOrder = compareByDescending<AnimeLibraryEntry> { it.pinned }.thenByDescending { it.updatedAt }

private class AnimeShelfProjection(
    val rows: List<AnimeLibraryEntry>,
    val resume: AnimeLibraryEntry?,
    val progress: Map<String, AnimeWatchProgress>?,
)

/** The selected group must contain 1..count exactly once. Never use a maximum
 * episode number or round a special episode into the regular catalogue. */
private fun AnimeSourceCatalog.verifiedMainEpisodeCount(group: String?): Int? {
    if (group == null || notice != null) return null
    val count = episodes.count { it.group == group && it.kind == AnimeEpisodeKind.MAIN }
    if (count <= 1) return null
    val seen = BooleanArray(count)
    for (episode in episodes) {
        if (episode.group != group || episode.kind != AnimeEpisodeKind.MAIN) continue
        val number = episode.number ?: return null
        val ordinal = number.toInt()
        if (ordinal !in 1..count || ordinal.toDouble() != number || seen[ordinal - 1]) return null
        seen[ordinal - 1] = true
    }
    return count
}

/** A playback checkpoint normally replaces one entry in place. Retain the stable ordering
 * of unchanged rows. A new map order, batch update or tie needs the store's encounter order. */
private fun orderAnimeShelf(
    entries: Map<String, AnimeLibraryEntry>, previous: Map<String, AnimeLibraryEntry>?, ordered: List<AnimeLibraryEntry>,
): List<AnimeLibraryEntry> {
    fun rebuild() = entries.values.sortedWith(animeShelfOrder)
    if (previous == null || previous.size != entries.size || ordered.size != entries.size) return rebuild()
    val before = previous.iterator()
    var old: AnimeLibraryEntry? = null
    var next: AnimeLibraryEntry? = null
    for ((id, entry) in entries) {
        val original = before.next()
        if (original.key != id) return rebuild()
        if (original.value === entry) continue
        if (old != null) return rebuild()
        old = original.value
        next = entry
    }
    val replacement = next ?: return ordered
    val index = ordered.indexOfFirst { it === old }
    if (index < 0) return rebuild()
    val rows = ordered.toMutableList()
    if (animeShelfOrder.compare(rows[index], replacement) == 0) {
        rows[index] = replacement
    } else {
        rows.removeAt(index)
        val position = rows.binarySearch(replacement, animeShelfOrder)
        if (position >= 0) return rebuild()
        rows.add(-position - 1, replacement)
    }
    return rows
}

/** Application-owned data and playback. Screens keep only disclosure, drafts and scroll state. */
class AnimeController(private val context: PlatformContext, private val scope: CoroutineScope,
    downloadStore: () -> dev.mangaflow.anime.downloads.AnimeDownloadStore,
    videoPreparationStore: () -> VideoPreparationStore) {
    private val experience = ExperiencePolicyStore.get(context)
    private val enhancementCenter by lazy { EnhancementCenter.get(context) }
    private var enhancementObserver: Job? = null
    private var observedEnhancementSession: String? = null
    private var observedEnhancementTimeline = -1L
    private var reducedAutoEnhancementSession: String? = null
    private var onlineVideoJob: Job? = null
    private var onlineVideoModel: EngineModel? = null
    private var onlineVideoTimeline: Pair<Long, Long>? = null
    private var onlineVideoNotBefore = 0L
    private var onlineVideoCost = 0L
    private var onlineVideoWindowTarget = 0L
    private var onlineVideoResultBudget = 0L
    private var onlineVideoGeneration = 0L
    private val metadata = AnimeMetadataRepository(context)
    private val douban = DoubanAnimeRepository(context)
    private val sources = AnimeSourceRepository(context)
    private val lineHealth = AnimeLineHealthStore(context, scope)
    private val unifiedSearch = AnimeUnifiedSearch(scope, metadata, sources, douban, ::searchSourceOrder, observed = false,
        runtimePreferences = { experience.state.value.runtime })
    // Looking up a catalogue reference must not cancel title sources or steal their page cursors.
    private val referenceSearch = AnimeUnifiedSearch(scope, metadata, sources, douban, ::searchSourceOrder, observed = false,
        runtimePreferences = { experience.state.value.runtime })
    private var observedReference: Boolean? = null
    internal fun observeCatalogueSearch(reference: Boolean?) {
        observedReference = reference
        unifiedSearch.setObserved(applicationForeground && reference == false)
        referenceSearch.setObserved(applicationForeground && reference == true)
    }
    internal val searchState = unifiedSearch.state
    internal var searchReturn: AnimeSearchReturn? = null
    internal fun searchStateFor(reference: Boolean) = if (reference) referenceSearch.state else searchState

    private fun searchEngine(indexOnly: Boolean, provider: AnimeDiscoveryProvider) =
        if (indexOnly && provider == AnimeDiscoveryProvider.BANGUMI) referenceSearch else unifiedSearch

    private fun reconcileSearch() {
        unifiedSearch.reconcile()
        referenceSearch.reconcile()
    }

    internal fun releaseReferenceSearch() {
        if (referenceSearch.state.value.query.isNotBlank())
            referenceSearch.search("", indexOnly = true, provider = AnimeDiscoveryProvider.BANGUMI, resubmit = false)
    }
    private val discovery = AnimeDiscoveryRepository(context)
    private val discoveryTags = AnimeTagDirectoryRepository(context)
    val sourceBrowse = AnimeSourceBrowseController(context, scope, sources)
    internal var catalogueMemory = AnimeCatalogueMemory()
        private set
    private var directoryVisible = false
    internal fun setDirectoryVisible(visible: Boolean) {
        directoryVisible = visible
        sourceBrowse.setVisible(visible && applicationForeground)
    }
    internal val discussion by lazy { AnimeDiscussionController(context, scope, discovery, metadata) }
    private val tracking = AnimeTrackingRepository(context)
    private val trackingWebsiteLock = StorageLock()
    private var trackingWebsiteAttempt: TrackingWebsiteAttempt? = null

    private var accountReadGeneration = 0L
    private class TrackingWebsiteAttempt(val authorization: MangaTrackingAuthorization, val providerId: String,
        val expected: AnimeTrackingAccount?, val allowSwitch: Boolean) {
        var accepted = false
    }
    private val library = AnimeLibraryStore.get(context)
    internal val ratings by lazy { AnimeRatingsController(context, scope, metadata, discovery, douban, library) }
    private val routing = DownloadRoutingStore.get(context)
    private val mutableState = MutableStateFlow(AnimeScreenState())
    val state = mutableState.asStateFlow()
    private val discoveryLoads = AnimeDiscoveryLoads(scope, discovery,
        offline = ::networkOffline,
        currentFeed = { mutableState.value.discoveryFeeds[it] },
        publishFeed = { key, feed -> mutableState.update { state ->
            val subjectId = state.detail?.subject?.id
            val scores = if (subjectId == null) emptyList() else
                feed.items.firstOrNull { it.subject?.id == subjectId }?.sourceScores.orEmpty()
            state.copy(discoveryFeeds = state.discoveryFeeds + (key to feed),
                detailScores = (state.detailScores + scores.filter {
                    it.provider !in detailRatingRequests && it.provider !in state.detailScoreChecks
                })
                    .distinctBy { it.provider })
        } })
    val extensions get() = sources.extensions
    internal val builtInVideoSources get() = sources.builtInVideoSources
    val danmaku by lazy { dev.mangaflow.anime.danmaku.AnimeDanmakuController(context, scope, sources) }
    private val downloadsOwner = lazy { downloadStore().also {
        it.setPlaybackBusy(playbackBusy())
    } }
    val downloads get() = downloadsOwner.value
    private val enhancementsOwner = lazy { videoPreparationStore() }
    val enhancements get() = enhancementsOwner.value
    val sourceHomes: Map<String, String> get() = sources.providers.associate { it.id to it.homeUrl } +
        dev.mangaflow.anime.sources.lanerc.LANERC_SOURCE_DIRECTORY.filter { descriptor ->
            sources.extensions.state.value.any { it.id == descriptor.id && it.installed && it.enabled }
        }.associate { it.id to it.homeUrl } + mapOf(
        "anime-bangumi" to "https://api.bgm.tv/", "anime-anilist" to "https://graphql.anilist.co/",
        DOUBAN_PROVIDER to "https://movie.douban.com/",
        "anime-danmaku-dandanplay" to "https://api.dandanplay.net/")
    private var playerInstance: AnimePlayer? = null
    private val mutablePlaybackPresentation = MutableStateFlow(AnimePlaybackPresentation.FULL)
    internal val playbackPresentation = mutablePlaybackPresentation.asStateFlow()
    private val mutableRestorePlaybackView = MutableStateFlow(false)
    internal val restorePlaybackView = mutableRestorePlaybackView.asStateFlow()

    internal fun requestFullPlaybackView() {
        if (minimizePlayback()) mutableRestorePlaybackView.value = true
    }

    /** Window changes move the view, not the media session or its watched position. */
    internal fun minimizePlayback(): Boolean {
        val native = playerInstance ?: return false
        if (active == null || native.state.value.phase in setOf(AnimePlayerPhase.IDLE, AnimePlayerPhase.RELEASED))
            return false
        if (playbackPresentation.value == AnimePlaybackPresentation.FULL) {
            mutablePlaybackPresentation.value = AnimePlaybackPresentation.FLOATING
        }
        return true
    }

    internal fun setCompactPlaybackPresentation(presentation: AnimePlaybackPresentation) {
        if (!minimizePlayback() || presentation == AnimePlaybackPresentation.FULL) return
        if (presentation == AnimePlaybackPresentation.DETACHED && platformKind != PlatformKind.DESKTOP) return
        mutablePlaybackPresentation.value = presentation
        updatePlaybackForeground()
    }

    internal fun restoreFullPlayback() {
        mutableRestorePlaybackView.value = false
        if (playbackPresentation.value == AnimePlaybackPresentation.FULL) return
        mutablePlaybackPresentation.value = AnimePlaybackPresentation.FULL
        updatePlaybackForeground()
    }
    /** Diagnostic reads must never create a native player or start an anime session. */
    fun peekNativeVideoStatistics(): AnimeNativeVideoStatistics? = playerInstance?.state?.value?.nativeVideoStatistics

    /** The UI and native player flows can publish in different orders during a line or asset change. */
    internal fun ownsVideoReadout(subjectId: String, snapshot: AnimePlayerState, includePaused: Boolean = false): Boolean {
        val owner = active ?: return false
        val current = playerInstance?.state?.value ?: return false
        val screen = mutableState.value
        return owner.detail.subject.id == subjectId && screen.detail?.subject?.id == subjectId &&
            screen.selectedEpisodeId == owner.episode.id &&
            !screen.resolving && screen.playbackTarget == null && screen.pendingPlayback == null &&
            owner.libraryEpoch == library.state.value.restoreEpoch && belongsTo(owner, snapshot) &&
            belongsTo(owner, current) && current.timelineGeneration == snapshot.timelineGeneration &&
            (current.isPlaying || includePaused && current.phase == AnimePlayerPhase.READY &&
                !current.playWhenReady && !current.isBuffering) &&
            !current.inPictureInPicture && !current.playbackSuppressed && current.firstFrameRendered != false &&
            current.hasVideoTracks != false
    }

    private val mutablePlaybackPhase = MutableStateFlow(AnimePlayerPhase.IDLE)
    internal val playbackPhase = mutablePlaybackPhase.asStateFlow()
    private val mutableMediaActive = MutableStateFlow(false)
    internal val mediaActive = mutableMediaActive.asStateFlow()
    private val mutableResumeOffer = MutableStateFlow<AnimeResumeOffer?>(null)
    internal val resumeOffer = mutableResumeOffer.asStateFlow()
    private val mutableHandoffOffer = MutableStateFlow<AnimeHandoffOffer?>(null)
    internal val handoffOffer = mutableHandoffOffer.asStateFlow()
    private val mutableEndingOffer = MutableStateFlow<AnimeEndingOffer?>(null)
    internal val endingOffer = mutableEndingOffer.asStateFlow()
    private val mutableOpeningOffer = MutableStateFlow<AnimeOpeningOffer?>(null)
    internal val openingOffer = mutableOpeningOffer.asStateFlow()
    private val mutableAdvanceHold = MutableStateFlow<Long?>(null)
    internal val advanceHold = mutableAdvanceHold.asStateFlow()
    private val mutableSubtitleChoice = MutableStateFlow<AnimeSubtitleChoice?>(null)
    internal val subtitleChoice = mutableSubtitleChoice.asStateFlow()
    val player: AnimePlayer
        get() = playerInstance ?: createAnimePlayer(context, scope).also {
            playerInstance = it
            it.configure(playerOptions(mutableState.value.settings))
            it.setForeground(foreground)
            observePlayer(it)
        }

    private var discoveryDate: String? = null
    private var discoveryVisible = false
    private var discoveryTagsVisible = false
    // The catalogue can disappear while an application-owned player remains visible.
    // During a navigation transition the incoming and outgoing compositions may overlap.
    private val catalogueOwners = mutableSetOf<Any>()
    private val catalogueReady = MutableStateFlow(false)
    private val catalogueVisible get() = catalogueReady.value
    private var idleAddressRelease: Job? = null
    private val discoveryOptions = mutableMapOf<Pair<AnimeDiscoveryTab, AnimeDiscoveryProvider>, AnimeDiscoveryQuery>()
    private var detailGeneration = 0L
    private var relatedSourceOpening: Pair<Long, Long>? = null
    private var detailOpenedAt: Long? = null
    private var retryNativeReference: AnimeSourceTitle? = null
    private var searchGeneration = 0L
    private var previewGeneration = 0L
    private var resolveGeneration = 0L
    private var catalogGeneration = 0L
    private val catalogRequests = mutableMapOf<String, Long>()
    private var detailJob: Job? = null
    private data class EpisodeOptionsInput(val detail: AnimeDetail, val bindings: List<AnimeSourceBinding>,
        val catalogs: List<AnimeSourceCatalog>, val sourceNames: Map<String, String>,
        val sourceOwners: Map<String, Pair<String?, DownloadRouteSnapshot?>>)
    private var episodeOptionsJob: Job? = null
    private var episodeOptionsGeneration = 0L
    private var episodeOptionsInput: EpisodeOptionsInput? = null
    private var appliedEpisodeOptions: EpisodeOptionsInput? = null
    private var projectedEpisodeMembers = emptyMap<String, Pair<AnimeSourceCatalog, Set<AnimeSourceEpisode>>>()
    private data class DetailRatingRequest(val subject: AnimeSubject, val ownerId: String,
        val generation: Long, val route: DownloadRouteSnapshot)
    private val detailRatingJobs = mutableMapOf<AnimeDiscoveryProvider, Job>()
    private val detailRatingRequests = mutableMapOf<AnimeDiscoveryProvider, DetailRatingRequest>()
    private val deferredDetailRatings = mutableSetOf<AnimeDiscoveryProvider>()
    private var nativeMetadataJob: Job? = null
    private var detailInformationJob: Job? = null
    private data class DetailInformationRequest(
        val subjectId: String, val generation: Long, val restoreEpoch: Long, val cacheGeneration: Long,
        val manualId: String?, val disabled: Boolean, val bangumiRoute: DownloadRouteSnapshot?,
        val doubanRoute: DownloadRouteSnapshot?,
    )
    private var detailInformationRequest: DetailInformationRequest? = null
    private data class NativeMetadataRequest(val subject: AnimeSubject, val generation: Long, val restoreEpoch: Long,
        val sourceRevision: String?, val sourceRoute: DownloadRouteSnapshot?, val route: DownloadRouteSnapshot,
        val cacheGeneration: Long)
    private var nativeMetadataAutoRequest: NativeMetadataRequest? = null
    private var nativeMetadataAutoJob: Job? = null
    private var nativeDiscussionOwner: Pair<String, AnimeSubject?>? = null
    private var sourceJob: Job? = null
    private var previewJob: Job? = null
    private var previewSourceId: String? = null
    private var previewSourceRevision: String? = null
    private var resolveJob: Job? = null
    private var autoPlayJob: Job? = null
    private var autoPlayGeneration = 0L
    private var autoPlaybackDeadline = 0L
    private data class PlaybackSourcePreference(val sourceId: String?, val restoreEpoch: Long)
    private val pendingPlaybackSourcePreferences = mutableMapOf<String, PlaybackSourcePreference>()
    private var openingAddresses: OpeningAddresses? = null
    private var nextOpeningAddresses: OpeningAddresses? = null
    private var savedResumeOpening: SavedResumeOpening? = null
    private var associationGeneration = 0L
    private var associationEpisodeId: String? = null
    private var associationEvidenceEpisodes = emptyList<AnimeEpisode>()
    private var associationEvidenceVersion = 0L
    private var detailSearchTerm = ""
    private val associationJobs = mutableMapOf<String, Job>()
    private var playbackDiscoveryJob: Job? = null
    private data class PlaybackLookup(val revision: String?, val route: DownloadRouteSnapshot?,
        val cacheGeneration: Long, val missingEpisode: String?)
    private val playbackLookups = mutableMapOf<String, PlaybackLookup>()
    private val blockedDiscovery = mutableSetOf<String>()
    private data class AssociationSignature(
        val subjectId: String,
        val title: String,
        val originalTitle: String,
        val year: Int?,
        val aliases: List<String>,
        val format: AnimeDiscoveryFormat?,
        val externalIds: Map<String, String>,
        val revision: String?,
        val route: DownloadRouteSnapshot?,
        val catalogueVersion: Long?,
        val cacheGeneration: Long,
    )
    private val associationSignatures = mutableMapOf<String, AssociationSignature>()
    private data class AssociationSearchRows(val revision: String?, val route: DownloadRouteSnapshot?,
        val cacheGeneration: Long, val titles: List<AnimeSourceTitle>)
    private val associationCandidates = mutableMapOf<String, AssociationSearchRows>()
    private data class StartupDiscoveryLead(val sourceId: String, val revision: String,
        val route: DownloadRouteSnapshot, val sameWorkingDirectory: Boolean, val startupOrder: Double)
    private data class SourceCatalogueCandidate(val catalog: AnimeSourceCatalog, val revision: String?,
        val route: DownloadRouteSnapshot?, val request: Long?, val owner: Long, val restoreEpoch: Long)
    private val catalogueCandidates = mutableMapOf<String, SourceCatalogueCandidate>()
    private var cataloguePriority = emptyList<String>()
    private var catalogueJob: Job? = null
    private var catalogueRebuildRequested = false
    private var boundCatalogJob: Job? = null
    private var relatedJob: Job? = null
    private data class DetailRelatedRequest(val subjectId: String, val referenceId: String,
        val generation: Long, val restoreEpoch: Long, val route: DownloadRouteSnapshot,
        val cacheGeneration: Long)
    private var detailRelatedRequest: DetailRelatedRequest? = null
    // A cached relation can remain visible during refresh. Only rows actually
    // observed under this reference, route and restore/cache epoch can be opened.
    private val relatedEvidence = linkedMapOf<DetailRelatedRequest, List<AnimeRelatedSubject>>()
    private data class RelatedSourceRefreshReceipt(
        val subjectId: String, val titleId: String, val titleUrl: String, val savedRevision: String,
        val revision: String, val route: DownloadRouteSnapshot, val visit: Pair<Long, Long>,
        val cacheGeneration: Long, val associationOwner: Long, val catalogRequest: Long,
        val automaticProof: AnimeDetail?,
    )
    private val relatedSourceRefreshes = mutableMapOf<String, RelatedSourceRefreshReceipt>()
    private data class RelatedSourceSnapshot(val items: List<AnimeSourceTitle>, val cacheGeneration: Long)
    // Visit snapshots keep a returned recommendation grid at its original length while
    // its catalogue is checked again. They never grant permission to open a title.
    private val relatedSourceSnapshots = linkedMapOf<AnimeRelatedSourceRequest, RelatedSourceSnapshot>()
    private var prepareJob: Job? = null
    private var cacheNextJob: Job? = null
    private var sleepJob: Job? = null
    private val sourceSearchJobs = mutableMapOf<String, Job>()
    private val sourceSearchRequests = mutableMapOf<String, Long>()
    private var sourceSearchSequence = 0L
    private var foreground = true
    private var applicationForeground = true
    private var resolvingSourceId: String? = null
    private var preparationTarget: PreparationTarget? = null
    // A failed address has no live job or lease. Keep its exact target only for a
    // deliberate retry, separate from the evidence used to limit automatic spares.
    private var failedPreparationTarget: PreparationTarget? = null
    private var prepared: PreparedPlayback? = null
    private var rollback: PlaybackReceipt? = null
    private var recoveryResume: RecoveryResume? = null
    private var playbackIntent: PlaybackIntentTiming? = null
    private var resumeRequest: Pair<String, String>? = null
    private var resumeAfterCompleted: Boolean = false
    private var resumeCheckRestoreEpoch = -1L
    private var restoreEpoch = 0L
    private val recoveryOptions = mutableSetOf<String>()
    private val playbackAddressRetries = mutableSetOf<PlaybackHistoryKey>()
    private data class PlaybackHistoryKey(val subjectId: String, val episodeId: String,
        val candidate: String, val route: DownloadRouteSnapshot)
    private data class OpeningAddress(val asset: AnimePlaybackAsset, val elapsedMs: Long, val observedAt: Long,
        val network: String)
    private data class OpeningRequest(val sourceId: String, val result: Deferred<OpeningAddress>)
    private data class SavedResumeInput(
        val subject: AnimeSubject, val checkpoint: AnimeWatchProgress, val binding: AnimeSourceBinding,
        val bindingKey: String, val intrinsic: Boolean, val detailOwner: Long, val restoreEpoch: Long,
        val revision: String, val route: DownloadRouteSnapshot,
    ) {
        fun sameOwner(other: SavedResumeInput) = checkpoint == other.checkpoint && bindingKey == other.bindingKey &&
            detailOwner == other.detailOwner && restoreEpoch == other.restoreEpoch && route == other.route
    }
    private data class SavedResumeAddress(val option: AnimeEpisodeOption, val address: OpeningAddress)
    private class SavedResumeOpening(val input: SavedResumeInput, val result: Deferred<SavedResumeAddress?>)
    private class OpeningAddresses(val detailOwner: Long, val subjectId: String, val episodeId: String,
        val preferredHeight: Int, val restoreEpoch: Long, parent: CoroutineScope, val nextTarget: PreparationTarget? = null) {
        val job = SupervisorJob(parent.coroutineContext[Job])
        val owner = CoroutineScope(parent.coroutineContext + job)
        val permits = Semaphore(ANIME_STARTUP_RESOLVE_PARALLELISM)
        val requests = linkedMapOf<PlaybackHistoryKey, OpeningRequest>()
        val warmed = mutableSetOf<PlaybackHistoryKey>()
        var mediaCheck: Job? = null
        var expiry: Job? = null
        var nextProviderStarted = false
    }
    private data class PlaybackFailureReceipt(val failure: AnimePlaybackFailure, val observedAt: Long)
    private data class PlaybackMeasurementReceipt(val option: AnimeEpisodeOption, val measurements: AnimePlaybackMeasurements,
        val preferredHeight: Int, val network: String)
    private data class SourceMeasurementTarget(val episodeId: String, val lines: List<AnimeEpisodeOption>)
    private data class PlaybackProbe(
        val addressObservedAt: Long,
        val addressMs: Long?,
        val declaredQuality: String?,
        val media: AnimeMediaPreflight,
        val preferredHeight: Int,
    )
    private class PlaybackResolutionException(val failure: AnimePlaybackFailure, cause: Exception) :
        IllegalStateException(failure.description, cause)
    private val playbackFailures = mutableMapOf<PlaybackHistoryKey, PlaybackFailureReceipt>()
    private val playbackMeasurements = mutableMapOf<PlaybackHistoryKey, PlaybackMeasurementReceipt>()
    private var sourceMeasurementsJob: Job? = null
    private var sourceMeasurementsUserRequested = false
    private var sourceMeasurementsEnqueue: (() -> Unit)? = null
    private var sourceMeasurementsGeneration = 0L
    private val playbackAttemptOrder = mutableMapOf<PlaybackHistoryKey, Long>()
    private val playbackSourceAttemptOrder = mutableMapOf<PlaybackHistoryKey, Long>()
    private var playbackAttemptSequence = 0L
    private val recentPlaybackSources = mutableMapOf<String, PlaybackSourceReceipt>()
    private var startupHealthEvidence: StalledStartup? = null
    private var sourceRecoveryWindowStarted = false
    private var playbackDiscoveryRetried = false
    private val playbackStartupRefreshes = mutableSetOf<String>()
    private val playbackEpochs = mutableMapOf<String, Long>()
    private var active: ActivePlayback? = null
    private var pending: PendingPlayback? = null
    private var motionIntentSession: String? = null
    private var motionIntentPolicy: EnhancementPolicy? = null
    private var realtimeMotionIntent = 0L
    private val reviewSnapshots = mutableMapOf<String, ReviewContext>()
    private var lastCheckpointAt = 0L
    private var lastSavedPosition = -1L
    private var lastSavedPhase: AnimePlayerPhase? = null

    private data class ActivePlayback(
        val detail: AnimeDetail,
        val episode: AnimeEpisode,
        val option: AnimeEpisodeOption,
        val asset: AnimePlaybackAsset,
        val epoch: Long,
        val playerGeneration: Long,
        val libraryEpoch: Long,
        val openedAt: Long,
        val watchTime: AnimeWatchTimeCursor,
        var handoffVersion: Long,
        val skips: AnimeEpisodeSkips,
        val drive: DriveAttempt? = null,
        val quarkFile: CloudFile? = null,
        var requestedWatchMillis: Long = 0L,
        val intent: PlaybackIntentTiming? = null,
        val sourceRevision: String? = null,
        val localMedia: AnimeLocalMedia? = null,
        val offlineSeries: AnimeOfflineSeries? = null,
        val resumeLineKey: String? = null,
        var endedSaved: Boolean = false,
        var endActionHandled: Boolean = false,
        var handledReplayTimeline: Long? = null,
        var openingSkipped: Boolean = false,
        var endingSkipped: Boolean = false,
        var keepEnding: Boolean = false,
        var nextPreparationNotBefore: Long = 0L,
        var recoveryHandled: Boolean = false,
        var recoveryTimeline: Long? = null,
        var playbackStarted: Boolean = false,
        var firstFrameMeasurementSaved: Boolean = false,
        var steadyPlayback: SteadyPlayback? = null,
        var stableRecoveryReset: Boolean = false,
        var sourceReceiptSaved: Boolean = false,
        var timeNativeStartup: Boolean = false,
        var nativeAdvanceMs: Long? = null,
        val transferWindow: AnimePlaybackTransferWindow = AnimePlaybackTransferWindow(),
        var measuredDownloadSpeed: Long? = null,
        var lastSteadyMeasurementAt: Long = -1L,
        var measuredVideoSize: Pair<Int, Int>? = null,
        var savedHealthHeight: Boolean = false,
        var measuredDurationMs: Long? = null,
        val automaticIntent: Boolean = false,
        val explicitResolutionId: String? = null,
        var preservedTimeline: ResumeTimeline? = null,
        val openingTimeline: Long = -1L,
        val openingPlayWhenReady: Boolean = true,
        var pendingRecoverySeek: RecoveryPoint? = null,
        var lastReadyTimeline: Long = -1L,
        var lastReadyPositionMs: Long = 0L,
        var resumeNoticeShown: Boolean = false,
        var viewingPolicy: EnhancementPolicy? = null,
        val healthKeys: List<AnimeLineHealthKey> = emptyList(),
        val healthNetwork: String? = null,
        val healthPreferredHeight: Int = 0,
        var healthFirstFrame: Long? = null,
        var healthTimeline: Long? = null,
        var healthStallSince: Long? = null,
        var healthStalledMs: Long = 0L,
        var healthWindowFinished: Boolean = false,
        var keepRecoveryPreparation: Boolean? = null,
        var standbyAddressScheduled: Boolean = false,
    ) {
        var originalFallbackRequest: Long? = null
        var openingConflict: Long? = null
        var keptHandoffVersion: Long? = null
        var handoffSeek: PendingHandoffSeek? = null
        var queuedWatch: AnimeVisibleWatch? = null
        var writingWatch = false
        var subtitleChoiceHandled = false
        var checkedSubtitleTracks: List<AnimePlayerTrack>? = null
        val sustainedHealth = SustainedLineWatch()
        val failedNextAddresses = mutableListOf<NextAddressFailure>()
        private var adjacentCatalogue: List<AnimeEpisode>? = null
        private var adjacent: AnimeEpisode? = null
        fun nextIn(detail: AnimeDetail): AnimeEpisode? {
            // Only the neighbour is immutable. Source availability can change on every update.
            if (adjacentCatalogue !== detail.episodes) {
                adjacent = detail.nextForPlayback(episode)
                adjacentCatalogue = detail.episodes
            }
            return adjacent
        }

        fun endingSkipMs(durationMs: Long): Long =
            if (keepEnding || endingSkipped || !skips.fits(durationMs)) 0L else skips.endingMs

        fun interruptHealthObservation() {
            timeNativeStartup = false
            sustainedHealth.interrupt()
        }
    }
    private data class HandoffRequest(
        val epoch: Long, val version: Long, val progress: AnimeWatchProgress? = null,
    )
    private fun AnimeLibraryState.positionRead(episode: AnimeEpisode) =
        HandoffRequest(restoreEpoch, handoffVersion(episode.subjectId, episode.id))
    private data class PendingHandoffSeek(val offer: AnimeHandoffOffer, val timeline: Long)
    private data class LiveLineSwitch(val owner: ActivePlayback, val timeline: Long, val durationMs: Long)
    private data class PendingPlayback(
        val detail: AnimeDetail, val episode: AnimeEpisode, val option: AnimeEpisodeOption,
        val asset: AnimePlaybackAsset, val positionMs: Long, val generation: Long,
        val sourceRevision: String? = null, val playWhenReady: Boolean = true,
        val resolutionId: String? = null,
        val localMedia: AnimeLocalMedia? = null,
        val useSourceStart: Boolean = true,
        val automaticIntent: Boolean = false,
        val bypassMediaCache: Boolean = false,
        val preferredHeight: Int? = null,
        val preservedTimeline: ResumeTimeline? = null,
        val savedResumeInput: SavedResumeInput? = null,
        val pendingRecoverySeek: RecoveryPoint? = null,
        val offlineSeries: AnimeOfflineSeries? = null,
        val drive: DriveAttempt? = null,
        val quarkFile: CloudFile? = null,
        val handoff: HandoffRequest? = null,
        val liveSwitch: LiveLineSwitch? = null,
        // Reading a position pins its version, without implying the user accepted a handoff.
        val readPosition: HandoffRequest? = null,
    )
    private data class StalledStartup(val owner: ActivePlayback, val timeline: Long,
        val resolveGeneration: Long, val originResponded: Boolean)
    private data class SteadyPlayback(val timeline: Long, val startedAt: Long, val initialPosition: Long)
    private class SustainedLineWatch {
        val viewing = AnimeLineViewing()
        var recordedStall: Boolean? = null
        private var timeline = -1L
        private var playedMs = 0L
        private var sampleAt = 0L
        private var position = 0L
        private var visibleWatchMs = 0L
        private var bufferingSince: Long? = null

        fun interrupt() {
            timeline = -1L
            playedMs = 0L
            bufferingSince = null
        }

        private fun sample(snapshot: AnimePlayerState, now: Long) {
            timeline = snapshot.timelineGeneration
            sampleAt = now
            position = snapshot.positionMs
            visibleWatchMs = snapshot.visibleWatchMillis ?: 0L
        }

        /** Settle a buffer interval on recovery or a source-eligible error. A backend
         * can stay quiet for the entire stall, including until its failover fires. */
        fun observe(snapshot: AnimePlayerState, now: Long): Boolean? {
            if (snapshot.timelineGeneration != timeline) {
                interrupt()
                if (snapshot.isPlaying) sample(snapshot, now)
                return null
            }
            if (snapshot.phase == AnimePlayerPhase.READY && snapshot.isBuffering) {
                val advance = snapshot.positionMs - position
                if (advance < -500L) {
                    interrupt()
                } else if (snapshot.bufferedAheadMs >= 2_000L) {
                    // Once media refills, further decoder waiting cannot count against this line.
                    val stall = bufferingSince
                    bufferingSince = null
                    position = snapshot.positionMs
                    return true.takeIf { advance < 1_000L && stall != null && playedMs >= ANIME_EARLY_PLAYBACK_MS &&
                        now - stall >= ANIME_SUSTAINED_STALL_MS }
                } else if (bufferingSince == null || advance >= 1_000L) {
                    bufferingSince = now
                    position = snapshot.positionMs
                }
                return null
            }
            val stall = bufferingSince
            if (stall != null) {
                val stalled = playedMs >= ANIME_EARLY_PLAYBACK_MS && now - stall >= ANIME_SUSTAINED_STALL_MS &&
                    snapshot.positionMs - position in -500L until 1_000L &&
                    (snapshot.isPlaying || snapshot.phase == AnimePlayerPhase.ERROR)
                bufferingSince = null
                if (snapshot.isPlaying) sample(snapshot, now) else interrupt()
                return true.takeIf { stalled }
            }
            if (!snapshot.isPlaying) {
                interrupt()
                return null
            }
            val elapsed = now - sampleAt
            val mediaAdvance = snapshot.positionMs - position
            val speed = snapshot.speed.toDouble()
            if (elapsed !in 0L..5_000L || speed <= 0.0 || !speed.isFinite() ||
                mediaAdvance < -500L || mediaAdvance > elapsed * speed + 1_000.0) {
                interrupt()
                sample(snapshot, now)
                return null
            }
            // On Android the visible counter requires both delivered frames and media
            // time. Backends without a presented-frame signal supply a native playhead.
            val advance = if (snapshot.firstFrameRendered == null) (mediaAdvance / speed).toLong()
                else (snapshot.visibleWatchMillis ?: 0L) - visibleWatchMs
            if (advance <= 0L) return null
            playedMs += minOf(advance, elapsed)
            sample(snapshot, now)
            return false.takeIf { recordedStall == null && playedMs >= ANIME_SUSTAINED_PLAYBACK_MS }
        }
    }
    private data class PlaybackSourceReceipt(
        val sourceId: String, val revision: String, val route: DownloadRouteSnapshot, val network: String, val observedAt: Long,
        val catalogId: String, val catalogUrl: String, val group: String, val edition: String,
    ) {
        fun matches(option: AnimeEpisodeOption) = option.sourceId == sourceId && option.catalog.id == catalogId &&
            option.catalog.url == catalogUrl && option.episode.group == group && option.episode.edition == edition
    }
    private data class PreparationTarget(
        val subjectId: String, val episodeId: String, val option: AnimeEpisodeOption,
        val revision: String, val route: DownloadRouteSnapshot, val preferredHeight: Int, val timelineGeneration: Long,
        val explicitSourceId: String?, val network: String,
        val settings: AnimePlaybackSettings,
        val budget: AnimePreparationBudget,
        val progress: AnimeWatchProgress?,
        val handoffVersion: Long,
        val driveOwner: CloudAccount?,
        val unavailablePrimary: PreparationTarget? = null,
    ) {
        val spare get() = unavailablePrimary != null
    }
    private data class NextAddressFailure(val target: PreparationTarget, val sourceBackoff: Boolean, val allowsSpare: Boolean)
    private data class PreparedPlayback(
        val target: PreparationTarget, val asset: AnimePlaybackAsset, val validUntil: Long,
        var decoderAsset: AnimePlaybackAsset? = null,
        var cacheAsset: AnimePlaybackAsset? = null,
        var cacheResult: AnimeStartupCacheResult? = null,
        var cachePositionMs: Long? = null,
        var mediaSettled: Boolean = false,
    )
    private data class ResolvedPlaybackOption(val option: AnimeEpisodeOption, val asset: AnimePlaybackAsset,
        val revision: String?, val network: String)
    private sealed interface PlaybackResolutionEvent {
        data object CatalogueChanged : PlaybackResolutionEvent
        data object HedgeDelayElapsed : PlaybackResolutionEvent
        data class Completed(val option: AnimeEpisodeOption, val result: Result<ResolvedPlaybackOption>) : PlaybackResolutionEvent
    }

    private data class PlaybackReceipt(val playback: ActivePlayback, val positionMs: Long, val playWhenReady: Boolean,
        val durationMs: Long = 0L)
    /** The original watched cut survives intermediate spares that have only played from zero. */
    private data class ResumeTimeline(val assetId: String, val positionMs: Long, val durationMs: Long?,
        val option: AnimeEpisodeOption?, val asset: AnimePlaybackAsset? = null)
    private data class RecoveryResume(val playback: ActivePlayback, val timeline: ResumeTimeline,
        val playWhenReady: Boolean)
    private data class RecoveryPoint(val positionMs: Long, val durationMs: Long) {
        fun fits(actualDurationMs: Long) = positionMs in 1L until actualDurationMs &&
            kotlin.math.abs(actualDurationMs - durationMs) <= 1_000L
    }
    private data class PlaybackIntentTiming(val subjectId: String, val episodeId: String, val startedAt: Long,
        val exactSavedPosition: Boolean = false, val resumeCheckpoint: AnimeWatchProgress? = null,
        val fromBeginning: Boolean = false)
    private data class ReviewContext(val detail: AnimeDetail, val remote: AnimeTrackingSnapshot, val restoreEpoch: Long,
        val account: AnimeTrackingAccount)

    internal val cloud = CloudMedia.get(context)
    private val driveSearch = MutableStateFlow<Pair<String, kotlinx.coroutines.flow.StateFlow<SearchSnapshot>>?>(null)
    private val cloudResults = MutableStateFlow<Pair<String, SearchSnapshot>?>(null)
    internal val driveResults = cloudResults.asStateFlow()
    private val shareResults = MutableStateFlow<Pair<String, IndexState>?>(null)
    internal val indexResults = shareResults.asStateFlow()
    private val retryShareSearch = MutableSharedFlow<String>(extraBufferCapacity = 1)
    // A failed or cancelled switch must never change the file renewed by the current player.
    // Keep only the file selection and playback mode. A retry cannot replay a remote copy.
    private data class DriveAttempt(val episode: AnimeEpisode, val item: MediaAsset?, val account: CloudAccount?,
        val cache: Boolean, val transcode: Boolean, val restorePosition: Long? = null, val restorePlaying: Boolean? = null,
        val restoreRequest: HandoffRequest? = null, val subtitleKeys: Set<String>? = null)
    private var pendingDriveAttempt: DriveAttempt? = null

    private fun observeDrives(media: CloudMedia) {
        // The controller owns the projection only. Discovery retains bounded in-flight work across visits.
        scope.launch {
            combine(state.map { it.detail?.takeUnless { detail -> detail.isLocalVideo } }.distinctUntilChanged(), media.accounts.accounts) { d, list -> d to list }
                .collectLatest { (detail, accounts) ->
                    (preparationTarget ?: failedPreparationTarget)?.driveOwner?.let { account ->
                        if (accounts.none { it.enabled && it == account }) clearPreparation()
                    }
                    if (active?.asset?.driveFile?.let { file -> accounts.none { it.enabled && it.id == file.accountId } } == true) {
                        stopPlayback(discardCheckpoint = false)
                        notice("该网盘已移除或停用，已保留观看进度")
                    }
                    driveSearch.value = if (detail == null || accounts.none { it.enabled }) null
                        else detail.subject.id to media.discovery.watch(detail)
                }
        }
        scope.launch {
            driveSearch.collectLatest { search ->
                if (search == null) cloudResults.value = null
                else search.second.collect { snapshot -> cloudResults.value = search.first to snapshot }
            }
        }
        scope.launch {
            var serviceRevision = media.index.changes.value
            combine(state.map { it.detail?.takeUnless { detail -> detail.isLocalVideo }
                ?.let { detail -> detail.subject to detail.metadataSubject } }.distinctUntilChanged(),
                media.index.changes) { work, revision -> work to revision }.collectLatest { (work, revision) ->
                val detail = state.value.detail
                val id = detail?.subject?.id
                if (shareResults.value?.first != id || serviceRevision != revision) shareResults.value = null
                serviceRevision = revision
                if (work != null && detail != null && detail.subject == work.first && detail.metadataSubject == work.second) {
                    val subject = detail.subject.id
                    // An off-screen metadata result must not launch a new public search
                    // or a document reader without a host. A new work cancels this wait.
                    catalogueReady.first { it }
                    val current = state.value.detail
                    if (current == null || current.isLocalVideo || current.subject != work.first ||
                        current.metadataSubject != work.second || media.index.changes.value != revision) return@collectLatest
                    retryShareSearch.filter { it == subject }.map { true }.onStart { emit(false) }
                        .collectLatest { force ->
                            media.index.watch(current, refresh = force).collect { result ->
                                val live = state.value.detail
                                if (live != null && !live.isLocalVideo && live.subject == work.first &&
                                    live.metadataSubject == work.second && media.index.changes.value == revision)
                                    shareResults.value = subject to result
                            }
                        }
                }
            }
        }
    }

    internal fun refreshDrives(id: String? = null) {
        val detail = state.value.detail ?: return
        if (detail.isLocalVideo) return
        cloud?.discovery?.watch(detail, refresh = id == null, retryId = id)?.let {
            driveSearch.value = detail.subject.id to it
        }
        if (id == null) retryShareSearch.tryEmit(detail.subject.id)
    }

    /** Retry the work's share index without rescanning the user's enabled drives. */
    internal fun retryShareIndex(subjectId: String) {
        if (state.value.detail?.subject?.id == subjectId) retryShareSearch.tryEmit(subjectId)
    }

    private fun driveSelection(episode: AnimeEpisode, files: List<MediaAsset>): MediaAsset? {
        val matching = files.filter { it.episodeId == episode.id && cloud?.account(it.file.accountId) != null }
        // The directory can briefly show the last projection while a LAN assignment
        // is being applied. Never replace a known file with an ordinal match.
        val digest = library.state.value.confirmedCloudMappings[episode.subjectId]?.get(episode.id)
        if (digest != null) return matching.firstOrNull { item ->
            item.confirmed && !item.file.directory && cloud?.account(item.file.accountId)?.let {
                portableMediaKey(it, item.file) == digest
            } == true
        }
        if (matching.any { it.confirmed }) return null
        val playing = active?.takeIf { it.detail.subject.id == episode.subjectId }?.asset ?: return null
        val previous = playing.driveFile ?: return null
        matching.singleOrNull { it.file.key == previous.key }?.let { return it }
        val season = playing.driveSeriesFolderKey ?: previous.folderKey
        return matching.singleOrNull { it.confidence == Confidence.HIGH && it.file.accountId == previous.accountId &&
            it.file.folderKey == season }
    }

    private fun driveSelection(episode: AnimeEpisode): MediaAsset? =
        driveSelection(episode, driveResults.value?.takeIf { it.first == episode.subjectId }?.second?.items.orEmpty())

    // A newly enabled account can precede the first projection for this work. Only
    // its own completed/failed result ends the wait, or the account being disabled.
    private fun pendingDriveScan(files: SearchSnapshot?, accounts: List<CloudAccount>): Boolean =
        accounts.any { account -> account.enabled && (files == null || account.id in files.running ||
            account.id !in files.completed && account.id !in files.failures) }

    private fun readyOnlineFallback(episode: AnimeEpisode, screen: AnimeScreenState = mutableState.value): Boolean =
        !networkOffline() && screen.settings.automaticSourceRecovery && screen.settings.automaticRecoveryAttempts > 0 &&
            explicitPlaybackSource(episode.subjectId) == null && screen.detail?.subject?.id == episode.subjectId &&
            automaticPlaybackLines(episode.id, screen).isNotEmpty()

    internal fun playDrive(requested: AnimeEpisode, selected: MediaAsset? = null, checkpoint: AnimeWatchProgress? = null,
        cache: Boolean = state.value.driveCacheRequested, transcode: Boolean = false, allowAutomaticCopy: Boolean = true,
        subtitleKeys: Set<String>? = null) {
        val request = DriveAttempt(requested, selected, selected?.let { cloud?.account(it.file.accountId) }, cache, transcode,
            subtitleKeys = subtitleKeys?.toSet()?.takeIf { selected != null })
        openDrive(request, checkpoint = checkpoint, allowAutomaticCopy = allowAutomaticCopy)
    }

    private fun openDrive(request: DriveAttempt, retry: Boolean = false,
        checkpoint: AnimeWatchProgress? = null, allowAutomaticCopy: Boolean = false) {
        val media = cloud ?: return
        val requested = request.episode
        val selected = request.item
        val expectedAccount = request.account
        val cache = request.cache
        val transcode = request.transcode
        val detail = state.value.detail?.takeIf { it.subject.id == requested.subjectId && !it.isLocalVideo } ?: return
        val episode = detail.episodes.singleOrNull { it.id == requested.id && it.subjectId == requested.subjectId } ?: return
        if (selected != null && (expectedAccount == null || media.account(selected.file.accountId) != expectedAccount)) {
            notice("网盘账号已变化，请重新选择本集文件")
            return
        }
        val restoring = request.restorePosition != null
        if (selected != null && (!retry || restoring)) {
            restoreFullPlayback()
            changePlaybackSourcePreference(detail.subject, null)
        }
        val switchingFrom = active?.takeIf { selected != null && !retry && it.detail.subject.id == episode.subjectId &&
            it.episode.id == episode.id && it.libraryEpoch == library.state.value.restoreEpoch }
        val rebufferOrigin = switchingFrom?.let { playerInstance?.state?.value?.takeIf { it.firstFrameRendered == true } }
        cancelPendingResume()
        cancelEpisodeSourceMeasurements()
        cancelPlaybackResolution()
        if (!retry || restoring) resetPlaybackRecoveryWindow()
        val generation = resolveGeneration
        val visit = detailGeneration
        val opening = library.state.value
        val epoch = opening.restoreEpoch
        val selection = AnimeDriveSelection(opening, episode)
        val saved = opening.ownedProgress(episode.subjectId, episode.id) ?: checkpoint?.takeIf {
            opening.ownedProgress(episode.subjectId, it.episodeId) == it && episodeForCheckpoint(detail, it) == episode
        }
        val label = expectedAccount?.label ?: "网盘"
        pendingDriveAttempt = request
        mutableState.update { it.copy(resolving = true, sourceError = null, playbackRecoveryStopReason = null,
            playbackTarget = AnimePlaybackTarget(episode, sourceId = CLOUD_SOURCE, sourceName = label,
                recoveringPlayback = retry && !restoring && selected != null && active?.drive == request)) }
        fun current() = generation == resolveGeneration && currentDetail(visit, episode.subjectId) &&
            library.state.value.restoreEpoch == epoch && state.value.detail?.episodes?.any { it.id == episode.id } == true
        resolveJob = scope.launch {
            try {
                library.awaitLoaded()
                if (!current()) return@launch
                selection.checkCurrent(library.state.value)
                val item = selected ?: (if (retry) null else driveSelection(episode)) ?: run {
                    val results = driveSearch.value?.takeIf { !retry && it.first == episode.subjectId }?.second
                        ?: media.discovery.watch(detail, refresh = retry).also { driveSearch.value = episode.subjectId to it }
                    // Automatic continuation may have no file on this device. Observe the exact
                    // episode's verified online lines while the drive scan is still running.
                    val online = state.map { !retry && readyOnlineFallback(episode, it) }
                        .distinctUntilChanged()
                    val snapshot = withTimeoutOrNull(ANIME_DRIVE_LOOKUP_MS) {
                        combine(results, online, media.accounts.accounts) { files, ready, accounts ->
                            files.takeIf { ready || driveSelection(episode, files.items) != null ||
                                !pendingDriveScan(files, accounts) }
                        }.first { it != null }
                    } ?: results.value
                    driveSelection(episode, snapshot.items)
                }
                if (!current()) return@launch
                selection.checkCurrent(library.state.value)
                if (item == null) {
                    if (!retry && readyOnlineFallback(episode)) {
                        notice("网盘暂未找到本集，已切换到在线片源")
                        playEpisode(episode.id, resumeCheckpoint = saved?.takeUnless { it.completed }, onlineOnly = true)
                        return@launch
                    }
                    error("未找到已确认的网盘文件，请在来源中选择本集或重新授权")
                }
                val account = media.account(item.file.accountId) ?: throw DriveAuthRequired()
                check(expectedAccount == null || account == expectedAccount) { "网盘账号已变化，请重新选择本集文件" }
                if (item.confirmed && item.episodeId == episode.id)
                    check(!item.file.directory && opening.confirmedCloudMappings[episode.subjectId]?.get(episode.id) ==
                        portableMediaKey(account, item.file)) { "本集网盘对应已变化，请重新选择文件。" }
                pendingDriveAttempt = request.copy(item = item, account = account)
                val copied = if (!transcode && allowAutomaticCopy && account.autoImport)
                    media.copies.save(item, expectedAccount = account) else item
                if (!current()) return@launch
                selection.checkCurrent(library.state.value)
                val chosen = if (copied.file != item.file) copied.copy(confirmed = false) else copied
                pendingDriveAttempt = request.copy(item = chosen, account = account)
                check(media.account(account.id) == account) { "网盘账号已变化，请重新选择本集文件" }
                // A one-off subtitle choice follows this file's retries and mode changes only.
                // Confirm the full match below so subsequent visits keep every discovered track.
                val forPlayback = request.subtitleKeys?.let { ids ->
                    chosen.copy(subtitles = chosen.subtitles.filter { it.key in ids })
                } ?: chosen
                val opened = media.resolve(detail, episode, forPlayback, transcode = transcode)
                if (!current()) return@launch
                fun checkTicket() = check(opened.account == account && media.account(account.id) == account &&
                    opened.asset.route == media.route()) { "网盘账号或网络路线已变化，请重新选择本集文件" }
                checkTicket()
                selection.checkCurrent(library.state.value)
                val confirming = !chosen.confirmed || chosen.episodeId != episode.id
                if (confirming) media.confirmPlaybackFile(detail, chosen, selection)
                if (!current()) return@launch
                checkTicket()
                selection.checkCurrent(library.state.value, checkFiles = !confirming)
                val drive = DriveAttempt(episode, chosen.copy(episodeId = episode.id, confirmed = true), account, cache,
                    transcode, subtitleKeys = request.subtitleKeys)
                val previous = active?.takeIf { it.detail.subject.id == episode.subjectId }
                val live = previous?.takeIf { it.episode.id == episode.id }?.let { old ->
                    playerInstance?.state?.value?.takeIf { belongsTo(old, it) && !it.ended }
                }
                val position = request.restorePosition ?: live?.positionMs?.takeIf { it >= 0L && (!retry || it > 0) }
                    ?: saved?.takeUnless { it.completed }?.positionMs ?: 0L
                val previousPolicy = previous?.let { owner ->
                    enhancementCenter.settings.sessions.value["anime:${owner.asset.id}:${owner.playerGeneration}"]?.policy
                }
                // Resolve fresh drive tickets even for a prepared file. A rotated ticket, changed
                // sidecar selection or new resume point must not carry the old decoder forward.
                clearPreparation(prepared?.takeIf {
                    cache && !transcode && !retry && !restoring && it.target.driveOwner == account &&
                        it.target.episodeId == episode.id && it.cachePositionMs == position &&
                        it.asset == opened.asset && freshPreparation(it)
                })
                startPlayback(PendingPlayback(detail, episode, opened.option, opened.asset, position, generation,
                    sourceRevision = account.id, useSourceStart = false, bypassMediaCache = transcode || !cache,
                    playWhenReady = request.restorePlaying ?: if (retry) true else live?.playWhenReady ?: true,
                    drive = drive, handoff = request.restoreRequest, readPosition = opening.positionRead(episode)),
                    rememberPrevious = !restoring,
                    explicitEnhancementPolicy = previousPolicy)
                if (!current()) return@launch
                if (restoring) rollback = null
                if (opened.missingSubtitles > 0) notice(if (opened.asset.subtitles.isEmpty())
                    "外挂字幕暂未就绪，已先播放正片。" else "有 ${opened.missingSubtitles} 条外挂字幕未就绪，其余可用。")
            } catch (failure: Exception) {
                currentCoroutineContext().ensureActive()
                if (!current()) return@launch
                val reason = failure.driveMessage()
                if (switchingFrom != null && active === switchingFrom &&
                    keepCurrentEpisodeAfterFailedSwitch(episode.subjectId, episode.id,
                        rebufferOrigin = rebufferOrigin, driveFailure = reason)) return@launch
                failPlaybackTarget(reason)
            }
        }
    }

    internal suspend fun useSharedVideo(requested: AnimeEpisode, video: SharedVideo, provider: String,
        download: Boolean) {
        val media = cloud ?: error("网盘暂不可用")
        val detail = state.value.detail?.takeIf { it.subject.id == requested.subjectId }
            ?: error("请重新打开这部番剧")
        val episode = detail.episodes.firstOrNull { it.id == requested.id && it.subjectId == requested.subjectId }
            ?: error("请重新选择集数")
        val url = animeMediaUrl(video.url)
        require(url.isHttps && CloudFile("", video.name).isVideo) { "网页没有提供可用的视频文件" }
        val key = video.file?.key ?: animeHash(url.toString() + "\u0000" + video.name)
        val asset = AnimePlaybackAsset("share-$key", CLOUD_SHARE_SOURCE, key, url.toString(), media.route(),
            episodeId = episode.id, title = video.name, headers = video.headers, edition = "原文件",
            driveFile = video.file.takeIf { download })
        if (download) {
            notice(when (downloads.enqueueWithReceipt(detail.subject, episode, asset, provider)) {
                is AnimeDownloadEnqueueResult.Queued -> "已加入下载"
                is AnimeDownloadEnqueueResult.AlreadySaved -> "本集已有离线原片，未重复下载。"
            })
            return
        }
        restoreFullPlayback()
        changePlaybackSourcePreference(detail.subject, null)
        cancelPendingResume()
        cancelPlaybackResolution()
        resetPlaybackRecoveryWindow()
        val generation = resolveGeneration
        val visit = detailGeneration
        library.awaitLoaded()
        if (generation != resolveGeneration || !currentDetail(visit, episode.subjectId)) return
        val source = AnimeSourceTitle(CLOUD_SHARE_SOURCE, key, provider, "share:$key")
        val line = AnimeSourceEpisode(key, video.name, "share:$key", episode.number, episode.kind, edition = "原文件")
        val option = AnimeEpisodeOption(CLOUD_SHARE_SOURCE, provider, source, line, confirmed = true)
        val previous = active?.takeIf { it.detail.subject.id == episode.subjectId && it.episode.id == episode.id }
        val live = previous?.let { owner -> playerInstance?.state?.value?.takeIf { belongsTo(owner, it) && !it.ended } }
        val positionState = library.state.value
        val position = live?.takeIf { it.positionMs > 0L || it.phase == AnimePlayerPhase.READY }?.positionMs
            ?: positionState.ownedProgress(episode.subjectId, episode.id)?.takeUnless { it.completed }?.positionMs ?: 0L
        startPlayback(PendingPlayback(detail, episode, option, asset, position, generation,
            playWhenReady = live?.takeIf { it.phase == AnimePlayerPhase.READY }?.playWhenReady ?: true,
            useSourceStart = false, bypassMediaCache = true, quarkFile = video.file,
            readPosition = positionState.positionRead(episode)))
    }

    internal fun canRenewQuarkVideo(episode: AnimeEpisode): Boolean {
        val owner = active ?: return false
        return owner.quarkFile != null && owner.option.sourceId == CLOUD_SHARE_SOURCE &&
            owner.episode.id == episode.id && owner.detail.subject.id == episode.subjectId &&
            owner.libraryEpoch == library.state.value.restoreEpoch
    }

    // Only a completed Quark import has a durable file reference. Never replay a share import.
    private fun renewQuarkVideo(owner: ActivePlayback) {
        val media = cloud ?: return
        val file = owner.quarkFile ?: return
        val episode = owner.episode
        val detail = state.value.detail?.takeIf { it.ownsResumeEpisode(episode.subjectId, episode.id) } ?: return
        if (active !== owner || !canRenewQuarkVideo(episode) || state.value.selectedEpisodeId != episode.id) return
        cancelPendingResume()
        cancelEpisodeSourceMeasurements()
        cancelPlaybackResolution()
        val generation = resolveGeneration
        val visit = detailGeneration
        val route = media.route()
        fun current() = generation == resolveGeneration && active === owner && currentDetail(visit, episode.subjectId) &&
            owner.libraryEpoch == library.state.value.restoreEpoch && state.value.selectedEpisodeId == episode.id
        mutableState.update { it.copy(resolving = true, sourceError = null, playbackRecoveryStopReason = null,
            playbackTarget = AnimePlaybackTarget(episode, sourceId = CLOUD_SHARE_SOURCE,
                sourceName = owner.option.sourceName, recoveringPlayback = true)) }
        resolveJob = scope.launch {
            try {
                val ticket = media.quarkShares.open(file)
                if (!current()) return@launch
                check(ticket.file == file && media.quarkShares.auth.account.value?.id == file.accountId &&
                    media.route() == route) { "夸克账号或网络路线已变化，请重新选择本集文件" }
                val asset = owner.asset.copy(url = ticket.url, headers = ticket.headers, route = route)
                val position = playerInstance?.state?.value?.takeIf { belongsTo(owner, it) }?.let { snapshot ->
                    snapshot.positionMs.takeIf { it > 0L || snapshot.userSeekTimeline == snapshot.timelineGeneration }
                        ?: owner.lastReadyPositionMs.takeIf { it > 0L && owner.lastReadyTimeline == snapshot.timelineGeneration }
                }
                    ?: library.progressFor(episode.subjectId, episode.id)?.takeUnless { it.completed }?.positionMs ?: 0L
                startPlayback(PendingPlayback(detail, episode, owner.option, asset, position, generation,
                    useSourceStart = false, bypassMediaCache = true, quarkFile = file),
                    rememberPrevious = false, explicitEnhancementPolicy = owner.viewingPolicy)
            } catch (failure: Exception) {
                currentCoroutineContext().ensureActive()
                if (!current()) return@launch
                failPlaybackTarget(if (failure is DriveAuthRequired || media.quarkShares.auth.account.value?.id != file.accountId)
                    "请在网盘资源中登录原来的夸克账号，再重试本集。" else failure.driveMessage())
            }
        }
    }

    internal fun setDriveMode(cache: Boolean, transcode: Boolean) {
        val drive = active?.drive ?: return
        if (state.value.resolving || state.value.playbackTarget != null ||
            active?.libraryEpoch != library.state.value.restoreEpoch ||
            drive.transcode == transcode && (transcode || drive.cache == cache)) return
        openDrive(drive.copy(cache = cache, transcode = transcode))
    }

    internal fun downloadDrive(detail: AnimeDetail, entries: List<Pair<AnimeEpisode, MediaAsset>>) {
        val media = cloud ?: return
        if (detail.isLocalVideo || state.value.detail?.subject?.id != detail.subject.id || entries.isEmpty()) return
        val owners = media.accounts.accounts.value.filter { it.enabled }.associateBy { it.id }
        scope.launch {
            enhancements
            var accepted = 0
            var saved = 0
            var reason: String? = null
            for ((episode, item) in entries.distinctBy { it.first.id }) {
                if (episode.subjectId != detail.subject.id || episode !in detail.episodes) continue
                try {
                    val owner = owners[item.file.accountId] ?: throw DriveAuthRequired()
                    check(media.account(owner.id) == owner) { "网盘账号已变化，请重新选择文件" }
                    val opened = media.resolve(detail, episode, item, download = true)
                    check(opened.account == owner && media.account(owner.id) == owner &&
                        opened.asset.route == media.route()) { "网盘账号或网络路线已变化，请重新选择文件" }
                    when (downloads.enqueueWithReceipt(detail.subject, episode, opened.asset, opened.account.label)) {
                        is AnimeDownloadEnqueueResult.Queued -> accepted++
                        is AnimeDownloadEnqueueResult.AlreadySaved -> saved++
                    }
                } catch (cancel: CancellationException) { throw cancel }
                catch (failure: Exception) {
                    reason = failure.driveMessage()
                    if (failure is DriveAuthRequired) break
                }
            }
            notice(listOfNotNull("已加入下载 $accepted 集".takeIf { accepted > 0 },
                "已有离线原片 $saved 集".takeIf { saved > 0 }, reason).joinToString(" · ")
                .ifBlank { "剧集已变化，请重新选择下载。" })
        }
    }

    // Resource limits also serve plain catalogue requests. Engine inventory, model
    // telemetry and per-session overrides belong to the player, not the browse screen.
    private fun observePlaybackEnhancement() {
        if (enhancementObserver?.isActive == true) return
        enhancementObserver = scope.launch {
            combine(enhancementCenter.settings.state, enhancementCenter.settings.sessions,
                experience.usage, enhancementCenter.inventory,
                mutableState.map { it.resolving }.distinctUntilChanged()) { _, _, _, _, _ -> Unit }.collect {
                active?.let { if (!sustainedNetworkCurrent(it)) it.interruptHealthObservation() }
                configureEnhancementPolicy()
            }
        }
    }

    init {
        cloud?.let(::observeDrives)
        scope.launch {
            experience.usage.map { it.resources.networkAvailable to it.resources.metered }
                .distinctUntilChanged().collect {
                    invalidatePreparation()
                    discoveryLoads.connectivityChanged()
                    if (networkOffline()) {
                        val screen = mutableState.value
                        // The player may still have buffered media. Only retire speculative
                        // addresses and automatic recovery, never stop or reopen that media.
                        if (screen.resolving && screen.playbackTarget?.recoveringPlayback == true)
                            pausePlaybackResolution("网络中断，已停止自动恢复。请手动重试本集。")
                        if (!mutableState.value.resolving) {
                            releaseOpeningAddresses()
                            releaseSavedResume()
                        }
                    }
                }
        }
        scope.launch {
            experience.state.collect {
                if (onlineVideoResultBudget > onlineResultBudget()) cancelOnlineVideo(clear = true)
                if (active != null) playerInstance?.configure(playerOptions(mutableState.value.settings))
                // The shared budget and resource sample are published consecutively.
                // Read both before retiring an existing startup lease.
                if (preparationTarget != null) yield()
                invalidatePreparation()
            }
        }
        scope.launch {
            try {
                try { library.awaitReady() }
                catch (cancel: CancellationException) { throw cancel }
                catch (failure: Exception) { notice(failure.message ?: "追番记录未能读取，原文件已保留；可通过备份恢复。") }
                // Keep observing so an explicit recovery can replace a previously unreadable document.
                var previousBindings: List<AnimeSourceBinding>? = null
                var previousEntries: Map<String, AnimeLibraryEntry>? = null
                var previousDismissedResume: Map<String, Long>? = null
                var previousProgress: Map<String, AnimeWatchProgress>? = null
                var previousClears: Map<String, Long>? = null
                var orderedEntries = emptyList<AnimeLibraryEntry>()
                var resumeEntry: AnimeLibraryEntry? = null
                library.state.collect { stored ->
                    if (stored.settings.videoEnhancement != dev.mangaflow.anime.player.AnimeVideoEnhancementMode.OFF &&
                        !enhancementCenter.settings.isConfigured(EnhancementContent.ANIME)) {
                        enhancementCenter.savePolicy(EnhancementContent.ANIME, EnhancementPolicy(
                            tier = if (stored.settings.videoEnhancement == dev.mangaflow.anime.player.AnimeVideoEnhancementMode.FAST)
                                QualityTier.LIGHT else QualityTier.BALANCED,
                            scale = 2, preparation = setOf(PreparationMode.IMMEDIATE, PreparationMode.SMART),
                            realtimeInterpolationEnabled = false,
                        )).await()
                    }
                    val previousSettings = mutableState.value.settings
                    // A shortcut step changes UI input only, not native player configuration.
                    val playerSettingsChanged = previousSettings != stored.settings &&
                        previousSettings.copy(seekStepSeconds = stored.settings.seekStepSeconds) != stored.settings
                    val recoveryScopeChanged = previousSettings.automaticSourceRecovery != stored.settings.automaticSourceRecovery ||
                        (previousSettings.automaticRecoveryAttempts > 0) != (stored.settings.automaticRecoveryAttempts > 0)
                    val preparationChanged = !mutableState.value.settings.sameNextPreparation(stored.settings)
                    val sourceHeightChanged = mutableState.value.settings.preferredSourceHeight != stored.settings.preferredSourceHeight
                    val bindingsChanged = previousBindings != stored.bindings
                    if (stored.restoreEpoch != restoreEpoch) {
                        restoreEpoch = stored.restoreEpoch
                        searchReturn = null
                        catalogueMemory = AnimeCatalogueMemory()
                        reconcileSearch()
                        pendingPlaybackSourcePreferences.clear()
                        // The old detail also owns source previews, pending catalogue writes,
                        // and downloaded file choices. None can inherit the new library epoch.
                        val playing = active != null
                        val hadDetail = mutableState.value.detail != null
                        // A manually opened file keeps an independent bookmark outside this backup.
                        val localFile = active?.asset?.sourceId == LOCAL_VIDEO_SOURCE
                        exitDetail(discardCheckpoint = !localFile)
                        driveSearch.value = null
                        recentPlaybackSources.clear()
                        reviewSnapshots.clear()
                        mutableState.update { it.copy(reviews = emptyList()) }
                        if (localFile) notice("番剧记录已恢复，旧播放已停止。可从本地视频继续。")
                        else if (playing) notice("番剧记录已恢复，旧播放已停止。可从观看历史继续。")
                        else if (hadDetail) notice("番剧记录已恢复，请重新选择作品。")
                    }
                    updateHandoffOffer(stored)
                    // Do not suspend restore invalidation or handoff protection behind a catalogue scan.
                    // The collector is serial. Only immutable inputs cross to the worker.
                    val priorEntries = previousEntries
                    val priorRows = orderedEntries
                    val priorResume = resumeEntry
                    val catalogue = mutableState.value.detail
                    val entriesChanged = priorEntries !== stored.entries
                    val refreshResume = entriesChanged || previousDismissedResume !== stored.dismissedResume
                    val libraryChanged = mutableState.value.libraryReadUnavailable != stored.readUnavailable ||
                        mutableState.value.libraryRestoreEpoch != stored.restoreEpoch
                    val refreshProgress = entriesChanged || previousProgress !== stored.progress ||
                        previousClears !== stored.clearedHistoryAt || libraryChanged
                    fun project(): AnimeShelfProjection {
                        val rows = if (entriesChanged) orderAnimeShelf(stored.entries, priorEntries, priorRows) else priorRows
                        val resume = if (!refreshResume) priorResume else
                            stored.entries.values.asSequence().filter { entry -> entry.resume?.let { progress ->
                                !progress.completed && progress.positionMs > 0 &&
                                    progress.updatedAt > (stored.dismissedResume[entry.subject.id] ?: -1L)
                            } == true }.maxByOrNull { entry -> entry.resume?.updatedAt ?: 0L }
                        return AnimeShelfProjection(rows, resume,
                            if (refreshProgress) projectEpisodeProgress(stored, catalogue) else null)
                    }
                    val largeScan = refreshProgress && stored.progress.size >= 256 ||
                        (refreshProgress || refreshResume) && stored.entries.size >= 128
                    val projection = if (largeScan) withContext(Dispatchers.Default) { project() } else project()
                    // StateFlow also conflates a quick A -> B -> equivalent A back to A.
                    if (library.state.value != stored) return@collect
                    if (sourceHeightChanged) {
                        active?.interruptHealthObservation()
                        cancelEpisodeSourceMeasurements(clearProgress = true)
                    }
                    orderedEntries = projection.rows
                    resumeEntry = projection.resume
                    previousBindings = stored.bindings
                    previousProgress = stored.progress
                    previousClears = stored.clearedHistoryAt
                    previousEntries = stored.entries
                    previousDismissedResume = stored.dismissedResume
                    mutableState.update { it.copy(
                        libraryLoaded = true,
                        libraryReadUnavailable = stored.readUnavailable,
                        dismissedResume = stored.dismissedResume,
                        libraryRestoreEpoch = stored.restoreEpoch,
                        library = orderedEntries,
                        episodeProgress = when {
                            projection.progress == null -> it.episodeProgress
                            catalogue === it.detail || stored.directProgress && stored.legacyResumeOffsets.isEmpty() ->
                                projection.progress
                            else -> projectEpisodeProgress(stored, it.detail)
                        },
                        settings = stored.settings,
                        searchHistory = stored.searchHistory,
                        discoveryColumns = stored.discoveryColumns,
                        resumeEntry = resumeEntry,
                        canUndo = stored.undo?.let { undo ->
                            stored.entries[undo.subjectId]?.revision == undo.expectedRevision
                        } == true,
                    ) }
                    if (playerSettingsChanged && active != null) playerInstance?.configure(playerOptions(stored.settings))
                    val screen = mutableState.value
                    if (recoveryScopeChanged && !screen.resolving && screen.playbackTarget == null) active?.let { playing ->
                        if (stored.settings.automaticRecoveryAttempts <= 0) releaseOpeningAddresses()
                        else if (!stored.settings.automaticSourceRecovery) {
                            openingAddresses?.requests?.entries?.removeAll { (_, request) ->
                                (request.sourceId != playing.option.sourceId).also { remove -> if (remove) request.result.cancel() }
                            }
                        }
                        playing.standbyAddressScheduled = false
                        prepareDetailOpeningAddresses()
                    }
                    val next = preparationTarget ?: failedPreparationTarget
                    val changedResume = next != null && (stored.handoffVersion(next.subjectId, next.episodeId) != next.handoffVersion ||
                        refreshProgress && stored.ownedProgress(next.subjectId, next.episodeId) != next.progress)
                    if (preparationChanged || changedResume || next != null &&
                        (active?.let(::handoffCurrent) != true || recoveryScopeChanged && next.spare)) {
                        clearPreparation()
                        active?.nextPreparationNotBefore = 0L
                    }
                    if (bindingsChanged) rebuildOptions()
                    if (sourceHeightChanged) {
                        mutableState.value.detail?.let { startSourceAggregation(it) }
                        prepareDetailOpeningAddresses()
                    }
                    val owner = nativeDiscussionOwner
                    val subject = mutableState.value.detail?.subject
                    if (owner != null && subject?.id == owner.first) {
                        mutableState.value.detail?.let { refreshDetailDiscussion(it, detailGeneration) }
                    }
                    // Player ticks and watch-time writes cannot change an association.
                    // Catalogue, route and extension changes also have their own observers.
                    if (subject != null && "native-source" in subject.externalIds) {
                        val before = priorEntries?.get(subject.id)
                        val after = stored.entries[subject.id]
                        if (bindingsChanged || libraryChanged || priorEntries == null ||
                            before?.nativeMetadata != after?.nativeMetadata ||
                            before?.metadataAutoMatchDisabled != after?.metadataAutoMatchDisabled ||
                            nativeMetadataAutoRequest?.let { it.cacheGeneration != metadata.cacheGeneration } == true)
                            resolveNativeMetadata()
                    }
                }
            } catch (cancel: CancellationException) { throw cancel }
            catch (failure: Exception) { notice(failure.message ?: "追番记录未能读取。") }
        }
        scope.launch {
            sources.extensions.preparation.collect { preparation ->
                mutableState.update { it.copy(sourcePreparation = preparation) }
            }
        }
        scope.launch {
            sources.extensions.ready.await()
            var previous = sources.extensions.state.value.associateBy { it.id }
            sources.extensions.state.collect { listings ->
                val changed = listings.filter { old -> previous[old.id]?.let { before ->
                    before.revision != old.revision || before.enabled != old.enabled || before.installed != old.installed
                } == true }.map { it.id }.toSet()
                previous = listings.associateBy { it.id }
                mutableState.update { it.copy(sourceExtensions = listings,
                    groupSourceCandidates = it.groupSourceCandidates.filterNot { title -> title.sourceId in changed },
                    associationChoices = it.associationChoices - changed,
                    sourceCatalogs = it.sourceCatalogs.filterNot { catalog -> catalog.title.sourceId in changed },
                    sourceResults = it.sourceResults.map { result -> if (result.providerId in changed)
                        result.copy(items = emptyList(), loading = false, loadingMore = false, hasMore = false, page = 0,
                            failedPage = null, matchedTerm = null, overlappingPage = false,
                            error = "来源版本或启用状态已改变，请单独刷新。") else result }) }
                if (changed.isNotEmpty()) {
                    active?.takeIf { it.option.sourceId in changed }?.interruptHealthObservation()
                    changed.forEach {
                        associationJobs.remove(it)?.cancel()
                        associationSignatures.remove(it)
                        relatedSourceRefreshes.remove(it)
                        playbackLookups.remove(it)
                        blockedDiscovery.remove(it)
                        catalogRequests[it] = ++catalogGeneration
                        sourceSearchRequests[it] = ++sourceSearchSequence
                        sourceSearchJobs.remove(it)?.cancel()
                    }
                    if (previewSourceId in changed) dismissSourcePreview()
                    if (resolvingSourceId in changed || pending?.option?.sourceId in changed) {
                        pausePlaybackResolution("来源已更新或停用，请重试。")
                    }
                    if (preparationTarget?.option?.sourceId in changed) clearPreparation()
                    rebuildOptions()
                }
                reconcileSearch()
                mutableState.value.detail?.let { startSourceAggregation(it) }
                resolveNativeMetadata()
                projectRoutes()
            }
        }
        scope.launch {
            routing.state.collect {
                active?.let { if (it.asset.route != playbackHistoryRoute(it.option.sourceId)) it.interruptHealthObservation() }
                cancelEpisodeSourceMeasurements(clearProgress = true)
                projectRoutes()
                resolveNativeMetadata()
                loadDetailRelated()
                mutableState.value.detail?.let { startSourceAggregation(it) }
                reconcileSearch()
                invalidatePreparation()
                prepareDetailOpeningAddresses()
                if (discoveryVisible && applicationForeground) ensureDiscovery()
                else if (discoveryTagsVisible && applicationForeground) updateTagDiscoveryVisibility()
                mutableState.value.detail?.subject?.id?.let { owner ->
                    val providers = detailRatingRequests.keys.toSet() + mutableState.value.detailScoreChecks.keys +
                        AnimeDiscoveryProvider.ANILIST
                    providers.forEach { provider -> currentRatingSubject(provider)?.let { reference ->
                        startDetailRating(provider, reference, owner, detailGeneration)
                    } }
                }
            }
        }
        scope.launch {
            try { refreshAccounts() }
            catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { notice("追番账号未能读取，番剧浏览仍可使用。请重新连接账号。") }
        }
        scope.launch {
            state.map { it.resolving }.distinctUntilChanged().collect {
                if (downloadsOwner.isInitialized()) downloads.setPlaybackBusy(playbackBusy())
            }
        }
    }

    /** Search never borrows the current discovery feed, filters or cancellation generation. */
    fun search(query: String, indexOnly: Boolean = true,
        provider: AnimeDiscoveryProvider = AnimeDiscoveryProvider.DOUBAN) {
        val keyword = query.trim()
        if (keyword.isNotEmpty() && !indexOnly) mutate { library.rememberSearch(keyword) }
        searchEngine(indexOnly, provider).search(keyword, indexOnly, provider)
    }

    /** Restoring a submitted result or matching a catalogue reference is not a new history action. */
    internal fun searchWithoutHistory(term: String, indexOnly: Boolean, provider: AnimeDiscoveryProvider) {
        searchEngine(indexOnly, provider).search(term, indexOnly, provider, resubmit = false)
    }

    fun clearSearchHistory() = mutate { library.clearSearchHistory() }
    fun removeSearchHistory(query: String) = mutate { library.removeSearchHistory(query) }
    fun dismissResume(subjectId: String) = mutate { library.dismissResume(subjectId) }

    internal fun setResumeHidden(subjectId: String, expected: AnimeWatchProgress, restoreEpoch: Long, hidden: Boolean) =
        mutate { library.setResumeHidden(subjectId, expected, restoreEpoch, hidden) }

    fun setDiscoveryColumns(columns: Int) = mutate { library.setDiscoveryColumns(columns) }

    internal fun loadMoreCatalog(snapshot: AnimeUnifiedSearchState) {
        val engine = searchEngine(snapshot.indexOnly, snapshot.catalogProvider)
        val current = engine.state.value
        if (current.query == snapshot.query && current.catalogProvider == snapshot.catalogProvider &&
            current.indexOnly == snapshot.indexOnly) engine.loadMore(snapshot)
    }

    internal fun retrySearchIndex(snapshot: AnimeUnifiedSearchState) {
        val engine = searchEngine(snapshot.indexOnly, snapshot.catalogProvider)
        if (engine.state.value.index === snapshot.index) engine.retryIndex()
    }

    internal fun retrySearchProvider(sourceId: String) = unifiedSearch.retrySource(sourceId)
    internal fun retrySearch(snapshot: AnimeUnifiedSearchState) =
        searchEngine(snapshot.indexOnly, snapshot.catalogProvider).retryFailed(snapshot)

    internal fun newPlaybackCatalogueSearch(panelScope: CoroutineScope): AnimePlaybackCatalogueSearch =
        AnimePlaybackCatalogueSearch(
            AnimeUnifiedSearch(panelScope, metadata, sources, douban, ::searchSourceOrder,
                runtimePreferences = { experience.state.value.runtime }),
            routing,
        )

    /** Each destination keeps its query and completed range, including the single home catalogue. */
    fun ensureDiscovery(loadHome: Boolean = true) {
        val today = Instant.fromEpochMilliseconds(wallTimeMillis()).toLocalDateTime(TimeZone.currentSystemDefault()).date
        val season = AnimeSeason.entries[(today.monthNumber - 1) / 3]
        val seasonal = AnimeDiscoveryQuery(year = today.year, season = season)
        val calendar = AnimeDiscoveryQuery(calendar = true, weekday = today.dayOfWeek.isoDayNumber)
        val mainCatalog = AnimeDiscoveryQuery(provider = AnimeDiscoveryProvider.DOUBAN)
        val defaults = mapOf(AnimeDiscoveryTab.HOME to mainCatalog,
            AnimeDiscoveryTab.RANKING to defaultAnimeRankingQuery(AnimeDiscoveryProvider.DOUBAN), AnimeDiscoveryTab.SEASON to seasonal,
            AnimeDiscoveryTab.CALENDAR to calendar)
        if (discoveryDate != today.toString() || defaults.keys.any { animeDiscoveryFeedKey(it) !in mutableState.value.discoveryFeeds }) {
            discoveryDate = today.toString()
            val before = mutableState.value
            val feeds = before.discoveryFeeds.toMutableMap()
            defaults.forEach { (tab, query) ->
                val key = animeDiscoveryFeedKey(tab)
                if (key !in feeds) feeds[key] = AnimeDiscoveryFeed(query)
            }
            mutableState.update { it.copy(discoveryFeeds = feeds) }
        }
        if (!loadHome) return
        val visibleKeys = visibleDiscoveryKeys()
        discoveryLoads.visible(visibleKeys)
        visibleKeys.forEach(discoveryLoads::ensure)
    }

    private fun visibleDiscoveryKeys(): Set<String> = if (!applicationForeground) emptySet() else buildSet {
        val current = mutableState.value.discoveryTab
        if (discoveryVisible && current != AnimeDiscoveryTab.SOURCES) add(animeDiscoveryFeedKey(current))
        if (discoveryTagsVisible) selectedTagFeedKey()?.let(::add)
    }

    private fun selectedTagFeedKey(): String? = animeDiscoveryFeedKey(AnimeDiscoveryTab.GENRES).takeIf { key ->
        key in mutableState.value.discoveryFeeds
    }

    internal fun setDiscoveryVisible(visible: Boolean, showTags: Boolean = false) {
        discoveryVisible = visible
        discoveryTagsVisible = showTags
        if (visible && applicationForeground) ensureDiscovery() else updateTagDiscoveryVisibility()
    }

    private fun updateTagDiscoveryVisibility() {
        val keys = visibleDiscoveryKeys()
        discoveryLoads.visible(keys)
        selectedTagFeedKey()?.takeIf { discoveryTagsVisible && it in keys }?.let(discoveryLoads::ensure)
    }

    internal fun refreshDiscoveryTags() {
        if (discoveryTagsVisible && applicationForeground) selectedTagFeedKey()?.let(discoveryLoads::refresh)
    }

    fun selectDiscoveryTab(tab: AnimeDiscoveryTab) {
        ensureDiscovery(loadHome = false)
        mutableState.update { it.copy(discoveryTab = tab) }
        when (tab) {
            AnimeDiscoveryTab.SOURCES -> {
                updateTagDiscoveryVisibility()
                sourceBrowse.activate()
            }
            else -> ensureDiscovery()
        }
    }

    internal fun rememberedDiscoveryOptions(tab: AnimeDiscoveryTab, provider: AnimeDiscoveryProvider): AnimeDiscoveryQuery? =
        discoveryOptions[tab to provider]

    internal fun selectRankingProvider(provider: AnimeDiscoveryProvider) {
        val tab = AnimeDiscoveryTab.RANKING
        val current = mutableState.value.discoveryFeeds[animeDiscoveryFeedKey(tab)]?.query
        val query = current?.takeIf { it.provider == provider } ?: rememberedDiscoveryOptions(tab, provider)
            ?: defaultAnimeRankingQuery(provider)
        configureDiscovery(tab, query)
    }

    fun configureDiscovery(tab: AnimeDiscoveryTab, query: AnimeDiscoveryQuery) =
        configureDiscovery(tab, query, selectTab = true)

    internal fun configureDiscoveryTags(query: AnimeDiscoveryQuery) =
        configureDiscovery(AnimeDiscoveryTab.GENRES, query, selectTab = false)

    internal suspend fun readDiscoveryTagDirectory(provider: AnimeDiscoveryProvider, offset: Int = 0,
        forceRefresh: Boolean = false): AnimeTagDirectoryPage = discoveryTags.read(provider, offset, forceRefresh)

    private fun configureDiscovery(tab: AnimeDiscoveryTab, query: AnimeDiscoveryQuery, selectTab: Boolean) {
        if (tab == AnimeDiscoveryTab.SOURCES) return
        ensureDiscovery(loadHome = false)
        val key = animeDiscoveryFeedKey(tab)
        val tags = query.selectedTags
        val selected = query.withTags(tags)
        val normalized = when {
            tab == AnimeDiscoveryTab.HOME -> selected.copy(provider = AnimeDiscoveryProvider.DOUBAN,
                combined = false, season = null, calendar = false, weekday = null,
                order = query.order.takeIf { it in listOf(AnimeDiscoveryOrder.POPULARITY,
                    AnimeDiscoveryOrder.NEWEST, AnimeDiscoveryOrder.SCORE) } ?: AnimeDiscoveryOrder.POPULARITY,
                // Douban's default and SERIES both use tv; keep one identity for range/scroll restoration.
                format = query.format?.takeIf { it == AnimeDiscoveryFormat.MOVIE })
            tab == AnimeDiscoveryTab.RANKING -> selected.copy(combined = false, calendar = false, weekday = null,
                order = query.order.takeIf { it in animeDiscoveryOrders(query.provider) }
                    ?: defaultAnimeRankingQuery(query.provider).order)
            query.provider == AnimeDiscoveryProvider.DOUBAN -> selected.copy(combined = false)
            !query.combined -> selected
            query.order == AnimeDiscoveryOrder.TRENDING -> selected.copy(provider = AnimeDiscoveryProvider.ANILIST)
                .withTags(tags.map { tag -> animeDiscoveryGenreLabels.entries.firstOrNull { it.value == tag }?.key ?: tag })
            else -> selected.copy(provider = AnimeDiscoveryProvider.BANGUMI)
                .withTags(tags.map { animeDiscoveryGenreLabels[it] ?: it })
        }
        val current = mutableState.value.discoveryFeeds[key]
        // Detail tag searches can restore another query while hidden. Retain its loaded range
        // before replacing the feed, so reopening cannot reuse a slot behind an empty feed.
        if (tab == AnimeDiscoveryTab.GENRES && current?.query != normalized) discoveryLoads.reset(key)
        if (tab != AnimeDiscoveryTab.CALENDAR) {
            current?.query?.let { discoveryOptions[tab to it.provider] = it }
            discoveryOptions[tab to normalized.provider] = normalized
        }
        mutableState.update { it.copy(discoveryTab = if (selectTab) tab else it.discoveryTab, discoveryFeeds = it.discoveryFeeds +
            (key to if (current != null && current.query == normalized) current else AnimeDiscoveryFeed(normalized))) }
        if (selectTab) ensureDiscovery() else updateTagDiscoveryVisibility()
    }

    fun refreshDiscovery() {
        ensureDiscovery(loadHome = false)
        val current = mutableState.value
        when (current.discoveryTab) {
            AnimeDiscoveryTab.SOURCES -> sourceBrowse.refresh()
            else -> discoveryLoads.refresh(animeDiscoveryFeedKey(current.discoveryTab))
        }
    }

    fun retryDiscovery(key: String) = discoveryLoads.retry(key)
    internal fun retryDiscoveryOnReconnect(key: String, request: Long) = discoveryLoads.retryOnReconnect(key, request)

    fun loadMoreDiscovery(key: String) = discoveryLoads.more(key)

    internal fun prepareCachedDiscoveryPage(key: String) = discoveryLoads.prepareCachedPage(key)

    /** A video URL needs a saved binding; trusted index lookups may reuse their own subject ID. */
    fun knownDiscoverySubject(reference: AnimeSourceTitle, allowIndexIdentity: Boolean = false): AnimeSubject? {
        if (isRetiredAnimeSource(reference.sourceId)) return null
        if (reference.sourceRevision != null && reference.sourceRevision != discoverySourceRevision(reference.sourceId)) return null
        val stored = library.loadedReadableSnapshot() ?: return null
        val ids = stored.bindings.filter { it.catalog.sourceId == reference.sourceId &&
            it.catalog.id == reference.id && it.catalog.url == reference.url &&
            (it.catalog.sourceRevision == null || it.catalog.sourceRevision == reference.sourceRevision) &&
            reference.sourceId !in stored.entries[it.subjectId]?.excludedSourceIds.orEmpty() }
            .map { it.subjectId }.toMutableSet()
        // Extension-private IDs can be reused across catalogues. A foreign catalogue
        // may reuse only a compatible declared public ID, not an arbitrary matching field.
        val evidence = if (allowIndexIdentity) animeAuthoritativeIds(reference.externalIds) else emptySet()
        if (evidence.isNotEmpty()) for (entry in stored.entries.values) {
            val subject = entry.subject
            if ("native-source" in subject.externalIds || reference.sourceId in entry.excludedSourceIds ||
                reference.year != null && subject.year != null && subject.year != reference.year) continue
            val known = animeAuthoritativeIds(animeSubjectIds(subject))
            if (known.none { it in evidence } || conflictingAnimeIds(known, evidence)) continue
            if (!animeWorkTitlesConflict(listOf(subject.title, subject.originalTitle), listOf(reference.title)))
                ids += subject.id
        }
        // This is the fresh catalogue-card route, not an explicit reopen from history.
        // A saved association must not send a current source card to a retired owner.
        return ids.mapNotNull { stored.entries[it]?.subject }
            .filterNot { it.externalIds["native-source"]?.let(::isRetiredAnimeSource) == true }
            .singleOrNull()
    }

    fun open(subject: AnimeSubject) = openDetail(subject, resumeEpisodeId = null)

    internal fun returnToVisitedDetail(detail: AnimeDetail, related: AnimeRelatedState,
        candidates: List<AnimeSourceTitle> = emptyList(), scores: List<AnimeSourceScore> = emptyList()) {
        openDetail(detail.subject, resumeEpisodeId = null, visitedDetail = detail, visitedRelated = related,
            sourceCandidates = candidates, observedScores = scores)
    }

    internal fun openDiscoveryItem(item: AnimeDiscoveryItem) {
        val subject = item.subject ?: return
        openDetail(subject, resumeEpisodeId = null, observedScores = item.sourceScores)
    }

    internal fun retryCurrentDetail() {
        val current = mutableState.value
        val subject = current.detail?.subject ?: return
        openDetail(subject, resumeRequest?.takeIf { it.first == subject.id }?.second,
            visitedDetail = current.detail, sourceCandidates = current.groupSourceCandidates,
            observedScores = current.detailScores, forceSourceRefresh = true)
    }

    internal val relatedSourceRoutes get() = routing.state
    internal val relatedSourceVisit get() = detailGeneration to library.state.value.restoreEpoch

    /** The clicked native record is already a work identity, even before its episode list arrives.
     * Never promote a different member of a grouped search result to this role. */
    private fun nativeWorkReference(subject: AnimeSubject, stored: AnimeLibraryState): AnimeSourceTitle? {
        val sourceId = subject.externalIds["native-source"] ?: return null
        val revision = discoverySourceRevision(sourceId) ?: return null
        val reference = retryNativeReference ?: onlineBindings(stored, subject.id)
            .firstOrNull { it.catalog.sourceId == sourceId }?.catalog ?: return null
        return reference.takeIf { it.sourceId == sourceId && it.id.isNotBlank() && it.url.isNotBlank() &&
            (it.sourceRevision == null || it.sourceRevision == revision) && sourceSubject(it).id == subject.id }
    }

    /** An old saved revision is not live evidence. Admit it only after this visit's
     * bound catalogue read verified the same work on the current source and route. */
    private fun refreshedRelatedSourceToken(snapshot: AnimeScreenState, binding: AnimeSourceBinding,
        revision: String, route: DownloadRouteSnapshot): Long? {
        val subject = snapshot.detail?.subject ?: return null
        val reference = binding.catalog
        val savedRevision = reference.sourceRevision ?: return null
        if (binding.subjectId != subject.id || reference.sourceId == subject.externalIds["native-source"] ||
            savedRevision == revision || binding !in snapshot.sourceBindings) return null
        val proof = relatedSourceRefreshes[reference.sourceId] ?: return null
        val live = mutableState.value.detail ?: return null
        if (proof.subjectId != subject.id || proof.titleId != reference.id || proof.titleUrl != reference.url ||
            proof.savedRevision != savedRevision || proof.revision != revision || proof.route != route ||
            proof.visit != relatedSourceVisit || proof.cacheGeneration != metadata.cacheGeneration ||
            proof.associationOwner != associationGeneration || proof.catalogRequest != catalogRequests[reference.sourceId] ||
            discoverySourceRevision(reference.sourceId) != revision || playbackHistoryRoute(reference.sourceId) != route ||
            live.subject.id != subject.id ||
            snapshot.sourceAggregation[reference.sourceId]?.phase != AnimeAssociationPhase.LINKED ||
            binding.automatic && proof.automaticProof?.let { sameEpisodeMappingDetail(it, live) } != true)
            return null
        if (snapshot.sourceCatalogs.none { catalog ->
                catalog.notice == null && catalog.episodes.isNotEmpty() && catalog.title.let { title ->
                    title.sourceId == reference.sourceId && title.id == reference.id && title.url == reference.url &&
                        title.sourceRevision == revision
                }
            }) return null
        return proof.catalogRequest
    }

    /** A play catalogue can recommend its own titles without making a Bangumi association. */
    internal fun relatedSourceRequests(snapshot: AnimeScreenState): List<AnimeRelatedSourceRequest> {
        val subject = snapshot.detail?.subject ?: return emptyList()
        if (relatedSourceOpening != relatedSourceVisit ||
            !currentDetail(detailGeneration, subject.id) || snapshot.libraryReadUnavailable) return emptyList()
        val sourceId = subject.externalIds["native-source"]
        if (sourceId == null && subject.canonicalDoubanId() == null && subject.canonicalBangumiId() == null)
            return emptyList()
        val stored = library.state.value
        val currentBindings = onlineBindings(stored, subject.id)
        val native = nativeWorkReference(subject, stored)
        val candidates = snapshot.sourceBindings.filter { it.subjectId == subject.id && it in currentBindings }
            .map { it.preferred to it.catalog } + listOfNotNull(native?.let { true to it })
        val requests = candidates.mapNotNull { (preferred, reference) ->
            val source = sources.extensions.state.value.firstOrNull {
                it.id == reference.sourceId && it.installed && it.enabled && it.kind == LanercSourceKind.VIDEO &&
                    "related" in it.capabilities
            } ?: return@mapNotNull null
            val revision = source.revision ?: return@mapNotNull null
            if (sources.provider(source.id) == null) return@mapNotNull null
            // Other playback sources still require a confirmed binding and the matching live catalogue.
            if (native != reference && snapshot.sourceCatalogs.none { catalog ->
                    catalog.title.let { title -> title.sourceId == source.id && title.id == reference.id &&
                        title.url == reference.url && title.sourceRevision == revision }
                }) return@mapNotNull null
            val route = runCatching { routing.sourceSnapshot(source.id, DownloadCategory.ANIME) }.getOrNull()
                ?: return@mapNotNull null
            val receipt = if (reference.sourceRevision?.let { it != revision } == true) {
                val binding = currentBindings.singleOrNull { it.catalog == reference && it in snapshot.sourceBindings }
                    ?: return@mapNotNull null
                refreshedRelatedSourceToken(snapshot, binding, revision, route) ?: return@mapNotNull null
            } else null
            preferred to AnimeRelatedSourceRequest(subject.id, source.id, source.name,
                reference.id, reference.url, revision, detailGeneration, stored.restoreEpoch, route, receipt)
        }
        return requests.sortedByDescending { it.first }.map { it.second }.distinct()
    }

    internal fun ownsRelatedSource(request: AnimeRelatedSourceRequest): Boolean =
        foreground && request in relatedSourceRequests(mutableState.value)

    internal fun retainedRelatedSourceRequests(snapshot: AnimeScreenState): List<AnimeRelatedSourceRequest> {
        val subject = snapshot.detail?.subject ?: return emptyList()
        if (snapshot.libraryReadUnavailable || relatedSourceOpening != relatedSourceVisit ||
            !currentDetail(detailGeneration, subject.id)) return emptyList()
        val stored = library.state.value
        val bindings = onlineBindings(stored, subject.id)
        val native = nativeWorkReference(subject, stored)
        val generation = metadata.cacheGeneration
        return relatedSourceSnapshots.mapNotNull { (request, saved) ->
            val nativeOwner = native != null && native.sourceId == request.sourceId && native.id == request.titleId &&
                native.url == request.titleUrl && request.refreshReceipt == null &&
                (native.sourceRevision == null || native.sourceRevision == request.revision)
            if (request.subjectId != subject.id || request.restoreEpoch != stored.restoreEpoch ||
                saved.cacheGeneration != generation || !nativeOwner && bindings.none { binding ->
                    binding.catalog.let {
                        it.sourceId == request.sourceId && it.id == request.titleId && it.url == request.titleUrl &&
                            (if (request.refreshReceipt == null) it.sourceRevision == null || it.sourceRevision == request.revision
                            else refreshedRelatedSourceToken(snapshot, binding, request.revision, request.route) == request.refreshReceipt)
                    }
                }) return@mapNotNull null
            val source = sources.extensions.state.value.firstOrNull { it.id == request.sourceId &&
                it.installed && it.enabled && it.kind == LanercSourceKind.VIDEO && "related" in it.capabilities }
                ?: return@mapNotNull null
            if (source.revision != request.revision || sources.provider(source.id) == null ||
                runCatching { routing.sourceSnapshot(source.id, DownloadCategory.ANIME) }.getOrNull() != request.route)
                return@mapNotNull null
            request.copy(generation = detailGeneration)
        }
    }

    internal fun cachedDetailSourceRelated(request: AnimeRelatedSourceRequest): List<AnimeSourceTitle>? {
        if (request !in retainedRelatedSourceRequests(mutableState.value)) return null
        return relatedSourceSnapshots[request.copy(generation = 0L)]?.items
    }

    internal suspend fun readDetailSourceRelated(request: AnimeRelatedSourceRequest): List<AnimeSourceTitle> {
        if (!ownsRelatedSource(request)) throw CancellationException("Related catalogue changed")
        val cacheGeneration = metadata.cacheGeneration
        val results = withTimeoutOrNull(12_000L) {
            sources.extensions.readRelated(request.sourceId, request.titleId, request.revision, expectedRoute = request.route)
        } ?: error("等待读取来源推荐超时。")
        if (!ownsRelatedSource(request)) throw CancellationException("Related catalogue changed")
        check(results.all { row -> row.sourceId == request.sourceId && row.sourceRevision == request.revision &&
            row.id.isNotBlank() && row.url.isNotBlank() }) { "推荐条目的来源身份已变化。" }
        val items = results.filterNot { it.id == request.titleId }.distinctBy { it.id to it.url }
        check(metadata.cacheGeneration == cacheGeneration) { "资料缓存已清理，请重新读取来源推荐。" }
        val key = request.copy(generation = 0L)
        relatedSourceSnapshots.remove(key)
        relatedSourceSnapshots[key] = RelatedSourceSnapshot(items, cacheGeneration)
        while (relatedSourceSnapshots.size > 24) relatedSourceSnapshots.remove(relatedSourceSnapshots.keys.first())
        return items
    }

    internal fun canOpenDetailSourceRelated(request: AnimeRelatedSourceRequest, target: AnimeSourceTitle): Boolean =
        target.sourceId == request.sourceId && target.sourceRevision == request.revision &&
            target.id.isNotBlank() && target.id != request.titleId && target.url.isNotBlank() && ownsRelatedSource(request) &&
            relatedSourceSnapshots[request.copy(generation = 0L)]?.let { saved ->
                saved.cacheGeneration == metadata.cacheGeneration && target in saved.items
            } == true

    /** Search grouping supplies candidates, never a persisted work/episode association. */
    fun openSearchGroup(group: AnimeSearchGroup, preferredReference: AnimeSourceTitle? = null) {
        val candidates = currentVideoCandidates(group.sources)
        val query = searchState.value.query
        val native = if (preferredReference != null)
            candidates.firstOrNull { it == preferredReference } ?: run {
                notice("所选版本已变化，请返回搜索重新选择。")
                return
            }
        else searchOpeningReference(group)
        val subject = native?.let(::sourceSubject) ?: group.subject ?: return
        openDetail(subject, resumeEpisodeId = null, nativeReference = native, sourceCandidates = candidates,
            searchTerm = query)
    }

    /** Opening a work must agree with its displayed identity. Metadata and the
     * playback candidates remain independent, including during an early result tap. */
    internal fun searchOpeningReference(group: AnimeSearchGroup): AnimeSourceTitle? {
        if (group.subject != null) return null
        return currentVideoCandidates(group.sources).singleOrNull()
    }

    internal fun currentVideoCandidates(candidates: List<AnimeSourceTitle>): List<AnimeSourceTitle> =
        candidates.filter { title -> sources.provider(title.sourceId) != null &&
            (title.sourceRevision == null || title.sourceRevision == discoverySourceRevision(title.sourceId))
        }.distinctBy { Triple(it.sourceId, it.id, it.url) }

    fun stageSearchCandidates(subjectId: String, candidates: List<AnimeSourceTitle>) {
        if (mutableState.value.detail?.subject?.id != subjectId) return
        val current = currentVideoCandidates(candidates)
        ++searchGeneration
        sourceSearchJobs.values.forEach { it.cancel() }
        sourceSearchJobs.clear()
        val results = current.groupBy { it.sourceId }.map { (id, items) ->
            AnimeSourceResult(id, sources.provider(id)?.name ?: id, items.distinctBy { it.id to it.url })
        }
        mutableState.update { state ->
            state.copy(sourceSearchTerm = state.detail?.subject?.title.orEmpty().trim(), sourceResults = results)
        }
    }

    private fun historyOriginal(subjectId: String, row: AnimeWatchProgress, rows: List<AnimeDownloadEntry>) =
        rows.firstOrNull { it.id == row.localDownloadId && it.completedGeneration != null &&
            it.status == AnimeDownloadStatus.COMPLETED && it.subject.id == subjectId &&
            it.episode.subjectId == subjectId && it.episode.id == row.episodeId &&
            it.assetId == row.assetId && it.sourceId == row.sourceId &&
            (row.subjectId == subjectId || row.subjectId.isBlank() &&
                library.state.value.legacyProgressOwners[row.episodeId] == subjectId) &&
            (row.episodeKind == null || row.episodeKind == it.episode.kind) &&
            (row.episodeNumber == null || row.episodeNumber == it.episode.number) }

    internal fun historyDownloadGeneration(subjectId: String, row: AnimeWatchProgress,
        rows: List<AnimeDownloadEntry>? = null): String? =
        if (row.localDownloadId == null) null else historyOriginal(subjectId, row, rows ?: downloads.state.value.entries)?.completedGeneration

    /** A work ID alone cannot authorize expanding a mini player for a resume action. */
    internal fun restoreCompactCheckpoint(subjectId: String, checkpoint: AnimeWatchProgress): Boolean {
        if (playbackPresentation.value == AnimePlaybackPresentation.FULL || checkpoint.completed) return false
        val owner = active ?: return false
        val playerState = playerInstance?.state?.value ?: return false
        val screen = mutableState.value
        if (owner.detail.subject.id != subjectId || owner.episode.id != checkpoint.episodeId ||
            screen.detail?.subject?.id != subjectId || screen.selectedEpisodeId != checkpoint.episodeId ||
            screen.resolving || screen.playbackTarget != null || screen.pendingPlayback != null ||
            !belongsTo(owner, playerState) || !usableCurrentVideo(playerState) || !handoffCurrent(owner) ||
            !historyChoiceCurrent(subjectId, checkpoint, owner.libraryEpoch, latest = true) ||
            owner.asset.sourceId != checkpoint.sourceId || owner.asset.id != checkpoint.assetId ||
            checkpoint.resumeLineKey != null && checkpoint.resumeLineKey != owner.resumeLineKey ||
            owner.localMedia?.downloadId != checkpoint.localDownloadId) return false
        if (owner.localMedia != null) {
            val generation = historyDownloadGeneration(subjectId, checkpoint) ?: return false
            if (!owner.localMedia.matchesManualOriginal(generation)) return false
        }
        restoreFullPlayback()
        return true
    }

    internal data class OfflineContinuation(val previous: AnimeWatchProgress, val previousGeneration: String,
        val next: AnimeDownloadEntry)

    /** A fresh next episode has no watch position yet. A completed local predecessor
     * can authorize only the unique successor in the same edition, never a stream. */
    internal fun offlineContinuation(subjectId: String, previous: AnimeWatchProgress,
        rows: List<AnimeDownloadEntry>): OfflineContinuation? {
        if (!previous.completed || previous.localDownloadId == null ||
            previous.subjectId.isNotBlank() && previous.subjectId != subjectId) return null
        val stored = library.loadedReadableSnapshot() ?: return null
        val entry = stored.entries[subjectId]?.takeIf { it.resume == previous } ?: return null
        val original = historyOriginal(subjectId, previous, rows) ?: return null
        val catalogue = mutableState.value.detail?.takeIf { it.subject.id == subjectId && it.episodes.isNotEmpty() }
            ?: entry.catalogDetail?.takeIf { it.episodes.isNotEmpty() }
        val target = continuationTarget(subjectId, previous)?.takeIf { it.followsCompleted }?.episode ?: return null
        if (target.id in stored.progress || target.id in stored.legacyResumeOffsets || target.id in entry.completedEpisodeIds) return null
        if (catalogue != null && (catalogue.episodes.singleOrNull { it.id == previous.episodeId }?.let(original::represents) != true ||
                !catalogue.ownsResumeEpisode(subjectId, target.id))) return null
        val series = AnimeOfflineSeries(original, filesOnly = catalogue == null)
        if (!series.canAdvance(target, catalogue?.episodes ?: series.localEpisodes(rows))) return null
        val next = series.choices(rows)[target.id]?.takeIf { it.represents(target) } ?: return null
        return OfflineContinuation(previous, original.completedGeneration ?: return null, next)
    }

    internal fun historyChoiceCurrent(subjectId: String, row: AnimeWatchProgress, epoch: Long,
        latest: Boolean = false): Boolean {
        val stored = library.loadedReadableSnapshot() ?: return false
        if (epoch != stored.restoreEpoch || row.subjectId.isNotBlank() && row.subjectId != subjectId) return false
        val entry = stored.entries[subjectId] ?: return false
        if (latest) return row == entry.resume
        val exact = projectEpisodePosition(stored, mutableState.value.detail, row.episodeId)
        return if (exact == null) row == entry.resume && row.episodeId !in stored.progress
            else exact == row || row.subjectId.isBlank() && exact == row.copy(subjectId = subjectId)
    }

    /** A result card is a local observation, never a probe of a remote video.
     * Keep the episode, offline generation and successor shown before the click. */
    internal data class CatalogueCheckpoint(
        val entry: AnimeLibraryEntry, val row: AnimeWatchProgress, val epoch: Long,
        val fileGeneration: String?, val next: AnimeEpisode? = null, val nextGeneration: String? = null,
        val issue: String? = null,
    )

    internal fun catalogueCheckpoint(subjectId: String, epoch: Long,
        version: AnimeSourceTitle? = null): CatalogueCheckpoint? {
        val stored = library.loadedReadableSnapshot()?.takeIf { it.restoreEpoch == epoch } ?: return null
        val entry = stored.entries[subjectId]?.takeIf { it.subject.id == subjectId } ?: return null
        val row = entry.resume ?: return null
        if (row.episodeId.isBlank() || !row.completed && row.positionMs <= 0L ||
            row.subjectId != subjectId && (row.subjectId.isNotEmpty() || stored.legacyProgressOwners[row.episodeId] != subjectId) ||
            row.updatedAt <= (stored.dismissedResume[subjectId] ?: -1L) ||
            row.updatedAt <= (stored.clearedHistoryAt[subjectId] ?: -1L) ||
            row.updatedAt <= (stored.clearedEpisodes[subjectId to row.episodeId] ?: -1L)) return null
        val native = entry.subject.externalIds["native-source"]
        if (version == null) {
            if (entry.subject.canonicalDoubanId() == null && entry.subject.canonicalBangumiId() == null) return null
        } else {
            if (native != version.sourceId || row.sourceId != native || sourceSubject(version).id != subjectId ||
                version.sourceRevision != discoverySourceRevision(version.sourceId)) return null
            val saved = stored.bindings.singleOrNull { it.subjectId == subjectId && it.catalog.sourceId == native }?.catalog
                ?: return null
            if (saved.id != version.id || saved.url != version.url || saved.sourceRevision != version.sourceRevision) return null
        }
        val local = row.localDownloadId != null
        val generation = if (local) historyDownloadGeneration(subjectId, row, downloads.playable.value) else null
        val observed = CatalogueCheckpoint(entry, row, epoch, generation)
        fun unavailable(reason: String) = observed.copy(issue = reason)
        if (row.sourceId in entry.excludedSourceIds || isRetiredAnimeSource(row.sourceId))
            return unavailable("原片源已停用")
        if (local && generation == null) return unavailable("离线文件待核对")
        if (row.isHandoff) return unavailable("接力进度 · 请选片源")
        if (row.sourceId != CLOUD_SOURCE && sources.provider(row.sourceId) == null)
            return unavailable("原片源暂不可用")
        if (!historyChoiceCurrent(subjectId, row, epoch) ||
            !row.completed && projectEpisodePosition(stored, state.value.detail, row.episodeId) == null)
            return unavailable("请核对观看记录")
        if (!local) {
            if (playbackHistoryRoute(row.sourceId) == null) return unavailable("原片源暂不可用")
            if (!row.completed && row.resumeLineKey != null && savedResumeInput(subjectId, row.episodeId) == null)
                return unavailable("原线路已变化")
        }
        if (!row.completed) return observed
        val target = continuationTarget(subjectId, row) ?: return unavailable("已看完本集")
        if (!target.followsCompleted) return observed
        val next = target.episode
        if (next.id in entry.completedEpisodeIds || next.subjectId != subjectId) return unavailable("已看完本集")
        if (local) {
            val successor = offlineContinuation(subjectId, row, downloads.playable.value)?.next
            if (successor == null || successor.episode.id != next.id || successor.completedGeneration == null)
                return unavailable("暂无同版本离线下一集")
            return observed.copy(next = next, nextGeneration = successor.completedGeneration)
        }
        if (next.id in stored.progress || next.id in stored.legacyResumeOffsets)
            return unavailable("下一集已有记录，请核对版本")
        next.airDate?.takeIf { it.isNotBlank() }?.let { date ->
            val today = Instant.fromEpochMilliseconds(wallTimeMillis()).toLocalDateTime(TimeZone.currentSystemDefault()).date
            if (runCatching { LocalDate.parse(date) > today }.getOrDefault(true))
                return unavailable("下一集待更新")
        }
        return observed.copy(next = next)
    }

    private fun openHistoryDownload(entry: AnimeLibraryEntry, row: AnimeWatchProgress) {
        val generation = historyDownloadGeneration(entry.subject.id, row)
        if (generation == null) {
            openDetail(entry.subject, null)
            notice("原离线文件暂不可用，请核对下载或重新选集。")
            return
        }
        openDownload(row.localDownloadId ?: return, entry.copy(resume = row), expectedOriginal = generation)
    }

    fun resume(subjectId: String) {
        val entry = library.state.value.entries[subjectId] ?: return
        val progress = entry.resume
        if (progress == null) { openDetail(entry.subject, null); return }
        val continuation = continuationTarget(subjectId, progress)
        val target = continuation?.episode
        val completed = progress.completed
        if (completed && progress.localDownloadId != null && continuation?.followsCompleted == false) {
            openHistoryDownload(entry, progress)
        } else if (target != null && completed) {
            resumeEpisode(subjectId, target.id)
        } else if (completed && progress.localDownloadId != null) {
            openDetail(entry.subject, null)
            notice("暂未找到同一版本的下一集离线文件，请核对下载或手动选集。")
        } else if (!completed && progress.localDownloadId != null) {
            openHistoryDownload(entry, progress)
        } else if (!completed) {
            resumeEpisode(subjectId, progress.episodeId)
        } else {
            val current = mutableState.value.detail?.takeIf { it.subject.id == subjectId }
            openDetail(entry.subject, progress.episodeId,
                visitedDetail = resumeCatalogue(entry, current, progress.episodeId),
                continueAfterCompleted = completed)
        }
    }

    internal class ContinuationTarget(val episode: AnimeEpisode, val followsCompleted: Boolean = false)

    internal fun continuationEpisode(subjectId: String): AnimeEpisode? = continuationTarget(subjectId)?.episode

    /** A remapped checkpoint can have a new ID and still represent the same episode. Only
     * the next row of its own catalogue group is a continuation after completion. */
    internal fun continuationTarget(subjectId: String, expectedResume: AnimeWatchProgress? = null): ContinuationTarget? {
        val stored = library.state.value
        val entry = stored.entries[subjectId]
        val detail = mutableState.value.detail?.takeIf { it.subject.id == subjectId && it.episodes.isNotEmpty() }
            ?: entry?.catalogDetail?.takeIf { it.episodes.isNotEmpty() }
        val resume = entry?.resume
        if (detail == null) {
            if (resume == null || !resume.completed || resume.localDownloadId == null ||
                resume.subjectId != subjectId || expectedResume != null && expectedResume != resume) return null
            val rows = downloads.state.value.entries
            val origin = historyOriginal(subjectId, resume, rows) ?: return null
            val series = AnimeOfflineSeries(origin, filesOnly = true)
            val local = series.localEpisodes(rows)
            val next = local.singleOrNull { it.kind == origin.episode.kind && it.number == origin.episode.number + 1.0 }
            return next?.takeIf { series.canAdvance(it, local) }?.let { ContinuationTarget(it, followsCompleted = true) }
        }
        if (detail.subject.id != subjectId || (expectedResume != null && resume != expectedResume)) return null
        if (resume == null) return (detail.episodes.firstOrNull { it.kind == AnimeEpisodeKind.MAIN &&
            it.id !in entry?.completedEpisodeIds.orEmpty() } ?: detail.episodes.firstOrNull())?.let { ContinuationTarget(it) }
        val progress = if (resume.subjectId.isNotEmpty()) resume else {
            // A legacy entry may omit the subject. Recover only the same uniquely proven checkpoint.
            if (stored.readUnavailable || resume.updatedAt <= (stored.dismissedResume[subjectId] ?: -1L) ||
                !detail.ownsResumeEpisode(subjectId, resume.episodeId)) return null
            val expected = resume.copy(subjectId = subjectId)
            projectEpisodePosition(stored, detail, resume.episodeId)?.takeIf { it == expected } ?: return null
        }
        val previous = episodeForCheckpoint(detail, progress) ?: return null
        if (!progress.completed) return ContinuationTarget(previous)
        var found = false
        for (episode in detail.episodes) {
            if (episode.subjectId != subjectId || episode.kind != previous.kind) continue
            if (found && episode.id != previous.id) return ContinuationTarget(episode, followsCompleted = true)
            if (episode.id == previous.id) found = true
        }
        return ContinuationTarget(previous)
    }

    /** A history-row action resumes that exact episode, without the default next-episode advance. */
    internal fun resumeEpisode(subjectId: String, episodeId: String) {
        val stored = library.state.value
        val entry = stored.entries[subjectId] ?: return
        val current = mutableState.value.detail?.takeIf { it.subject.id == subjectId }
        val catalogue = resumeCatalogue(entry, current, episodeId)
        val known = catalogue?.ownsResumeEpisode(subjectId, episodeId) == true
        val progress = projectEpisodePosition(stored, current, episodeId)?.takeIf { it.subjectId == subjectId }
        val offline = progress ?: entry.resume?.takeIf { it.episodeId == episodeId && it.completed &&
            it.subjectId == subjectId && episodeId !in stored.progress }
        if (offline?.localDownloadId != null) {
            openHistoryDownload(entry, offline)
            return
        }
        val previous = entry.resume
        if (progress == null && previous?.completed == true && previous.localDownloadId != null &&
            continuationTarget(subjectId, previous)?.let { it.followsCompleted && it.episode.id == episodeId } == true) {
            val target = offlineContinuation(subjectId, previous, downloads.state.value.entries)
            if (target == null || target.next.episode.id != episodeId) {
                if (current == null) openDetail(entry.subject, null, visitedDetail = catalogue)
                notice("未找到同一版本的下一集离线文件，请核对下载或另选来源。")
            } else resumeOfflineContinuation(target)
            return
        }
        if (savedResumeInput(subjectId, episodeId) != null) {
            if (current == null) openDetail(entry.subject, null, visitedDetail = catalogue)
            if (startSavedResume(subjectId, episodeId)) return
        }
        if (!known && progress == null) { notice("这集的观看记录已变化，请重新打开作品。"); return }
        val liveEpisode = current?.episodes?.firstOrNull { it.id == episodeId }
            ?: progress?.let { row -> current?.let { episodeForCheckpoint(it, row) } }
        if (liveEpisode != null) playEpisode(liveEpisode.id, exactSavedPosition = true,
            resumeCheckpoint = progress?.takeIf { it.episodeId != liveEpisode.id })
        else openDetail(entry.subject, episodeId, visitedDetail = catalogue)
    }

    internal fun resumeOfflineContinuation(target: OfflineContinuation) {
        val expected = target.next.completedGeneration ?: return
        openDownload(target.next.id, null, expectedOriginal = expected, following = target)
    }

    /** A visible catalogue without this exact episode must not mask the last saved one. */
    private fun resumeCatalogue(entry: AnimeLibraryEntry, current: AnimeDetail?, episodeId: String): AnimeDetail? =
        current?.takeIf { it.ownsResumeEpisode(entry.subject.id, episodeId) }
            ?: entry.catalogDetail?.takeIf { it.ownsResumeEpisode(entry.subject.id, episodeId) } ?: current

    private fun AnimeDetail.ownsResumeEpisode(subjectId: String, episodeId: String): Boolean =
        subject.id == subjectId && episodesById[episodeId]?.subjectId == subjectId &&
            (episodesById.size == episodes.size || episodes.singleOrNull { it.id == episodeId } != null)

    private fun episodeForCheckpoint(detail: AnimeDetail, checkpoint: AnimeWatchProgress): AnimeEpisode? {
        if (checkpoint.subjectId != detail.subject.id) return null
        // Reuse the immutable directory index on source/score updates. A duplicated or foreign
        // ID is not a missing row and must never fall through to an ordinal remap.
        detail.episodesById[checkpoint.episodeId]?.let { row ->
            return row.takeIf { checkpoint.matchesEpisode(it) && detail.ownsResumeEpisode(checkpoint.subjectId, checkpoint.episodeId) }
        }
        // A peer's official Bangumi episode id is not interchangeable with a nearby
        // episode of the same number. Douban's local catalogue ids can differ by source.
        if (checkpoint.isHandoff && detail.subject.canonicalBangumiId() != null) return null
        val number = checkpoint.episodeNumber?.takeIf { it.isFinite() && it > 0.0 } ?: return null
        if (checkpoint.episodeKind != AnimeEpisodeKind.MAIN) return null
        val regular = detail.episodes.filter { it.subjectId == checkpoint.subjectId && it.kind == AnimeEpisodeKind.MAIN }
        return regular.singleOrNull { it.number == number || it.numberInSubject == number }
            ?.takeIf { detail.ownsResumeEpisode(checkpoint.subjectId, it.id) }
    }

    private fun savedResumeInput(subjectId: String, episodeId: String): SavedResumeInput? {
        val stored = library.loadedReadableSnapshot() ?: return null
        val entry = stored.entries[subjectId] ?: return null
        val saved = (stored.progress[episodeId] ?: stored.legacyResumeOffsets[episodeId])?.takeIf {
            it.subjectId == subjectId && it.episodeId == episodeId && !it.completed && it.localDownloadId == null &&
                it.updatedAt > (stored.clearedHistoryAt[subjectId] ?: -1L) &&
                it.sourceId.isNotBlank() && it.assetId.startsWith(it.sourceId + ":") &&
                it.sourceId !in entry.excludedSourceIds && !isRetiredAnimeSource(it.sourceId)
        } ?: return null
        val binding = stored.bindings.singleOrNull { it.subjectId == subjectId && it.catalog.sourceId == saved.sourceId }
            ?: return null
        val revision = discoverySourceRevision(saved.sourceId) ?: return null
        val bindingKey = animeResumeBindingKey(binding, episodeId, revision)
        val intrinsic = entry.subject.externalIds["native-source"] == saved.sourceId &&
            sourceSubject(binding.catalog).id == subjectId && episodeId.startsWith("$subjectId:episode:")
        // Legacy files can only recover via their own native key or an explicit saved mapping.
        // A visible “episode 2” is never evidence of this saved episode.
        if (saved.resumeLineKey != null) {
            if (saved.resumeLineKey.substringBefore('.') != bindingKey) return null
        } else if (!intrinsic && binding.episodeMappings[episodeId].isNullOrBlank()) return null
        if (sources.provider(saved.sourceId) == null) return null
        val route = playbackHistoryRoute(saved.sourceId) ?: return null
        return SavedResumeInput(entry.subject, saved, binding, bindingKey, intrinsic,
            detailGeneration, stored.restoreEpoch, revision, route)
    }

    private fun savedResumeEpisode(input: SavedResumeInput, detail: AnimeDetail): AnimeEpisode {
        val saved = input.checkpoint
        return episodeForCheckpoint(detail, saved)
            ?: AnimeEpisode(saved.episodeId, input.subject.id, saved.episodeTitle.ifBlank { "上次观看集" },
                saved.episodeNumber ?: 0.0, saved.episodeKind ?: AnimeEpisodeKind.OTHER)
    }

    internal fun savedResumeEpisode(detail: AnimeDetail, progress: AnimeWatchProgress): AnimeEpisode? {
        return episodeForCheckpoint(detail, progress) ?: savedResumeInput(detail.subject.id, progress.episodeId)
            ?.takeIf { it.checkpoint == progress }?.let { savedResumeEpisode(it, detail) }
    }

    internal fun resumeSavedEpisode(subjectId: String, expected: AnimeWatchProgress) {
        val saved = library.progressFor(subjectId, expected.episodeId)
        if (saved == expected) resumeEpisode(subjectId, expected.episodeId)
        else notice("上次观看记录已变化，请从观看历史打开。")
    }

    private fun ownsSavedResume(input: SavedResumeInput): Boolean =
        currentDetail(input.detailOwner, input.subject.id) &&
            savedResumeInput(input.subject.id, input.checkpoint.episodeId)?.let(input::sameOwner) == true

    private fun matchesSavedRow(input: SavedResumeInput, row: AnimeSourceEpisode): Boolean {
        val binding = input.binding
        if (!binding.automatic && binding.selectedGroup != null && row.group != binding.selectedGroup) return false
        val saved = input.checkpoint
        return when {
            saved.resumeLineKey != null -> animeResumeLineKey(input.bindingKey, row) == saved.resumeLineKey
            input.intrinsic -> nativeEpisodeId(input.subject, row) == saved.episodeId
            else -> binding.episodeMappings[saved.episodeId] == row.id
        }
    }

    private fun savedLines(input: SavedResumeInput) = confirmedPlaybackLines(input.checkpoint.episodeId).filter {
        it.sourceId == input.checkpoint.sourceId && it.catalog.id == input.binding.catalog.id &&
            it.catalog.url == input.binding.catalog.url && matchesSavedRow(input, it.episode)
    }

    /** At most one preferred same-line catalogue and address read per visit; no player until an explicit play. */
    private fun obtainSavedResume(input: SavedResumeInput, renew: Boolean = false): SavedResumeOpening {
        if (!renew) savedResumeOpening?.takeIf { it.input.sameOwner(input) && !it.result.isCancelled }?.let { return it }
        releaseSavedResume()
        val result = scope.async(start = CoroutineStart.LAZY) {
            try {
                withTimeoutOrNull(10_000L) read@{
                    if (!ownsSavedResume(input)) return@read null
                    val saved = input.checkpoint
                    val provider = sources.provider(saved.sourceId) ?: return@read null
                    // A cached episode may itself carry a signed URL or provider session flag.
                    // Refresh the exact native work and reuse only this visit's fresh resolve.
                    val catalog = sources.catalog(provider, input.binding.catalog, forceRefresh = true)
                    if (!ownsSavedResume(input)) return@read null
                    val row = withContext(Dispatchers.Default) {
                        catalog.episodes.singleOrNull { matchesSavedRow(input, it) }
                    } ?: return@read null
                    if (!ownsSavedResume(input)) return@read null
                    val beganAt = monotonicTimeMillis()
                    val network = playbackNetworkClass()
                    val asset = provider.resolve(catalog, row)
                    if (!ownsSavedResume(input) || asset.sourceId != saved.sourceId ||
                        asset.sourceEpisodeId != row.id || asset.sourceRevision != input.revision ||
                        asset.route != input.route || asset.expiresAt?.let { it <= wallTimeMillis() } == true) return@read null
                    // Match the exact watched timeline, including automatic quality variants, never
                    // a new media object's address even when it claims the same provider episode.
                    val exact = if (asset.id == saved.assetId) asset else asset.resolutions.asSequence()
                        .map { assetWithResolution(asset, row, it) }.singleOrNull { it.id == saved.assetId }
                        ?: return@read null
                    SavedResumeAddress(AnimeEpisodeOption(provider.id, provider.name, input.binding.catalog, row, confirmed = true),
                        OpeningAddress(exact, (monotonicTimeMillis() - beganAt).coerceAtLeast(0L), wallTimeMillis(), network))
                }
            } catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { null }
        }
        return SavedResumeOpening(input, result).also { savedResumeOpening = it; result.start() }
    }

    private fun releaseSavedResume() {
        savedResumeOpening?.result?.cancel()
        savedResumeOpening = null
    }

    private fun prepareSavedResume(detail: AnimeDetail): Boolean {
        val state = mutableState.value
        if (!catalogueVisible || networkOffline() || active != null || state.resolving || state.playbackTarget != null) return false
        val saved = library.state.value.entries[detail.subject.id]?.resume ?: return false
        val input = savedResumeInput(detail.subject.id, saved.episodeId)?.takeIf { it.checkpoint == saved } ?: return false
        if (explicitPlaybackSource(detail.subject.id)?.let { it != saved.sourceId } == true) return false
        obtainSavedResume(input)
        return true
    }

    private fun reusableSavedResumeAddress(asset: AnimePlaybackAsset): Boolean =
        asset.expiresAt == null && asset.sessionEpoch == 0L && '?' !in asset.url && '#' !in asset.url &&
            asset.headers.keys.all { it.equals("User-Agent", true) || it.equals("Referer", true) ||
                it.equals("Origin", true) } &&
            asset.headers.values.none { '?' in it || '#' in it }

    private fun startSavedResume(subjectId: String, episodeId: String, retry: Boolean = false): Boolean {
        val detail = mutableState.value.detail?.takeIf { it.subject.id == subjectId } ?: return false
        val input = savedResumeInput(subjectId, episodeId) ?: return false
        val equivalent = episodeForCheckpoint(detail, input.checkpoint)
        if (equivalent != null && equivalent.id != episodeId) {
            playEpisode(equivalent.id, exactSavedPosition = true, resumeCheckpoint = input.checkpoint)
            return true
        }
        val fixedSource = explicitPlaybackSource(subjectId)
        if (fixedSource != null && fixedSource != input.checkpoint.sourceId) {
            if (detail.ownsResumeEpisode(subjectId, episodeId)) playEpisode(episodeId, exactSavedPosition = true)
            else openDetail(detail.subject, episodeId, visitedDetail = resumeCatalogue(
                library.state.value.entries[subjectId] ?: AnimeLibraryEntry(detail.subject), detail, episodeId))
            return true
        }
        val episode = savedResumeEpisode(input, detail)
        fun canChooseReadySource(): Boolean {
            val screen = mutableState.value
            return !retry && !networkOffline() && screen.settings.automaticSourceRecovery &&
                screen.settings.automaticRecoveryAttempts > 0 && screen.detail?.ownsResumeEpisode(subjectId, episodeId) == true &&
                hasAutomaticPlaybackLine(episodeId)
        }
        if (canChooseReadySource() && savedResumeOpening?.takeIf { it.input.sameOwner(input) }?.result?.isCompleted != true) {
            playEpisode(episodeId, exactSavedPosition = true)
            return true
        }
        val opening = obtainSavedResume(input, renew = retry)
        val preparedBeforePlay = opening.result.isCompleted
        cancelPendingResume()
        cancelEpisodeSourceMeasurements()
        cancelPlaybackResolution(keepOpening = null, keepSavedResume = opening)
        resetPlaybackRecoveryWindow()
        val generation = resolveGeneration
        playbackIntent = PlaybackIntentTiming(subjectId, episodeId, monotonicTimeMillis(), exactSavedPosition = true)
        resolvingSourceId = input.binding.catalog.sourceId
        mutableState.update { it.copy(resolving = true, playbackTarget = AnimePlaybackTarget(episode,
            sourceName = sources.provider(input.binding.catalog.sourceId)?.name, sourceId = input.binding.catalog.sourceId,
            savedResume = true, exactSavedPosition = true)) }
        resolveJob = scope.launch {
            fun current() = generation == resolveGeneration && currentDetail(input.detailOwner, subjectId)
            try {
                var ready = opening.result.await()
                if (!current()) return@launch
                val renew = ownsSavedResume(input) && ready != null &&
                    (!freshOpeningAddress(ready.address) || preparedBeforePlay && !reusableSavedResumeAddress(ready.address.asset))
                if (renew && canChooseReadySource()) {
                    // A completed, expired or unusable prefetch must not serialize a normal
                    // Continue action behind a second exclusive attempt on the recorded source.
                    playEpisode(episodeId, exactSavedPosition = true)
                    return@launch
                }
                if (renew) ready = obtainSavedResume(input, renew = true).result.await()
                if (!current()) return@launch
                val incompatibleSavedAsset = ready?.let { !animePlaybackFormatSupported(it.address.asset) } == true
                val resolved = ready?.takeIf { ownsSavedResume(input) && freshOpeningAddress(it.address) && !incompatibleSavedAsset } ?: run {
                    val available = state.first { snapshot ->
                        !current() || snapshot.detail?.let { episodeForCheckpoint(it, input.checkpoint) } != null ||
                            (!snapshot.detailLoading && !snapshot.sourceAggregationRunning && !snapshot.episodeOptionsLoading)
                    }
                    if (!current()) return@launch
                    val sameEpisode = available.detail?.let { episodeForCheckpoint(it, input.checkpoint) }
                    if (sameEpisode != null && sameEpisode.id != episodeId) {
                        playEpisode(sameEpisode.id, exactSavedPosition = true, resumeCheckpoint = input.checkpoint)
                        return@launch
                    }
                    val settingsNow = library.state.value.settings
                    if (!networkOffline() && settingsNow.automaticRecoveryAttempts > 0 && sameEpisode != null) {
                        // Another rendition on this same line can be playable. Its timeline is
                        // checked by regular same-episode recovery before restoring the position.
                        val failed = if (incompatibleSavedAsset) emptySet() else savedLines(input).mapTo(mutableSetOf<String>(), ::optionKey)
                        releaseSavedResume()
                        val savedSource = input.binding.catalog.sourceId
                        if (automaticPlaybackLines(episodeId).any { optionKey(it) !in failed &&
                                (it.sourceId == savedSource || settingsNow.automaticSourceRecovery) })
                            resolveAndPlay(episodeId, attempted = failed, recoverySourceId = savedSource)
                        else autoAssociateAndPlay(episodeId, attempted = failed, recoverySourceId = savedSource)
                        return@launch
                    }
                    error("上次播放线路暂不可续看，原观看位置已保留。")
                }
                val live = mutableState.value.detail ?: return@launch
                val savedAsset = resolved.address.asset
                val resolution = savedAsset.resolutions.singleOrNull {
                    assetWithResolution(savedAsset, resolved.option.episode, it).id == savedAsset.id
                }?.id
                val asset = savedAsset.copy(episodeId = episodeId, title = live.subject.title + " · " + episode.title,
                    preferredAdaptiveHeight = if (resolution == null) library.state.value.settings.preferredSourceHeight
                        else savedAsset.preferredAdaptiveHeight)
                startPlayback(PendingPlayback(live, episode, resolved.option, asset, input.checkpoint.positionMs,
                    generation, sourceRevision(resolved.option.sourceId), resolutionId = resolution, useSourceStart = false,
                    automaticIntent = true, savedResumeInput = input))
            } catch (cancel: CancellationException) {
                if (current()) failPlaybackTarget("续看已中断，原观看位置已保留。")
                throw cancel
            } catch (failure: Exception) {
                if (current()) failPlaybackTarget(failure.message ?: "上次线路暂不可续看，原观看位置已保留。")
            } finally {
                if (current()) { resolvingSourceId = null; releaseSavedResume() }
            }
        }
        return true
    }

    /** An exact resumed episode can outlive the currently visible catalogue group without changing it. */
    internal fun currentPlaybackEpisode(subjectId: String, episodeId: String?): AnimeEpisode? =
        active?.takeIf { it.detail.subject.id == subjectId && it.episode.id == episodeId }?.episode

    private fun projectEpisodePosition(stored: AnimeLibraryState, detail: AnimeDetail?, id: String,
        row: AnimeWatchProgress? = stored.progress[id]): AnimeWatchProgress? {
        // A legacy resume offset only exists for an episode missing from the explicit progress map.
        if (row == null) return stored.legacyResumeOffsets[id]?.takeIf { catalogueOwnsLegacyOffset(stored, detail, it) }
        val owner = row.subjectId.takeIf { it.isNotBlank() } ?: run {
            val owners = stored.legacyProgressOwners
            val known = owners[id]
            val live = detail?.let { shown ->
                shown.subject.id.takeIf { subject -> subject in stored.entries &&
                    shown.episodes.any { it.id == id && it.subjectId == subject } }
            }
            when {
                id !in owners -> live
                live == null || known == live -> known
                else -> null
            }
        }
        if (owner == null || owner !in stored.entries ||
            row.updatedAt <= (stored.clearedHistoryAt[owner] ?: -1L)) return null
        return if (row.subjectId == owner) row else row.copy(subjectId = owner)
    }

    private fun projectEpisodeProgress(stored: AnimeLibraryState, detail: AnimeDetail?): Map<String, AnimeWatchProgress> {
        val direct = stored.directProgress
        if (direct && stored.legacyResumeOffsets.isEmpty()) return stored.progress
        return buildMap {
            if (direct) putAll(stored.progress) else stored.progress.forEach { (id, row) ->
                projectEpisodePosition(stored, detail, id, row)?.let { put(id, it) }
            }
            if (stored.legacyResumeOffsets.isNotEmpty()) putAll(catalogueLegacyOffsets(stored, detail))
        }
    }

    /** History/Detail may offer a recovered offset only while an exact catalogue proves ownership. */
    private fun catalogueOwnsLegacyOffset(stored: AnimeLibraryState, detail: AnimeDetail?, row: AnimeWatchProgress): Boolean {
        val catalogue = detail?.takeIf { it.subject.id == row.subjectId }
            ?: stored.entries[row.subjectId]?.catalogDetail?.takeIf { it.subject.id == row.subjectId }
        return catalogue?.episodes?.singleOrNull { it.id == row.episodeId }?.subjectId == row.subjectId
    }

    private fun catalogueLegacyOffsets(stored: AnimeLibraryState, detail: AnimeDetail?): Map<String, AnimeWatchProgress> =
        stored.legacyResumeOffsets.filterValues { catalogueOwnsLegacyOffset(stored, detail, it) }

    /** An old ownerless checkpoint also needs its ownership proof refreshed with the catalogue. */
    private fun refreshCatalogueLegacyOffsets(state: AnimeScreenState, next: AnimeDetail?): Map<String, AnimeWatchProgress> {
        val stored = library.state.value
        if (!stored.directProgress && stored.unassignedEpisodes.isNotEmpty()) return projectEpisodeProgress(stored, next)
        if (stored.legacyResumeOffsets.isEmpty()) return state.episodeProgress
        return state.episodeProgress.filterKeys { it !in stored.legacyResumeOffsets } + catalogueLegacyOffsets(stored, next)
    }

    fun sourceSubject(title: AnimeSourceTitle): AnimeSubject = AnimeSubject(
        id = "native:${title.sourceId}:${dev.mangaflow.anime.sources.animeHash(title.id + "\n" + title.url)}",
        title = title.title, coverUrl = title.coverUrl, year = title.year,
        externalIds = title.externalIds + mapOf("native-source" to title.sourceId),
    )

    fun openSourceTitle(title: AnimeSourceTitle) = openDetail(sourceSubject(title), null, title)

    /** A Douban browse card already carries its own catalogue identity; playback is resolved underneath it. */
    internal fun openCatalogueReference(title: AnimeSourceTitle) {
        if (title.sourceId !in setOf(DOUBAN_PROVIDER, "anime-lanerc-douban")) return
        if (title.sourceRevision != null && title.sourceRevision != discoverySourceRevision(title.sourceId)) {
            notice("目录已更新，请刷新后打开。")
            return
        }
        val id = (title.externalIds["douban"] ?: title.id).toLongOrNull()?.takeIf { it > 0 }
            ?: run { notice("这个条目缺少有效的豆瓣作品身份，请重新搜索。"); return }
        val subject = AnimeSubject("douban:$id", title.title, coverUrl = title.coverUrl,
            episodeCount = title.episodeCount, year = title.year, externalIds = mapOf("douban" to id.toString()))
        open(subject)
    }

    internal fun openVideoGroup(subject: AnimeSubject, nativeReference: AnimeSourceTitle?,
        candidates: List<AnimeSourceTitle>) =
        openDetail(subject, resumeEpisodeId = null, nativeReference = nativeReference, sourceCandidates = candidates)

    private fun nativeEpisodeId(subject: AnimeSubject, episode: AnimeSourceEpisode): String =
        "${subject.id}:episode:${dev.mangaflow.anime.sources.animeHash(episode.group + "\n" + episode.id)}"

    private fun nativeDetailSubject(subject: AnimeSubject, catalog: AnimeSourceCatalog): AnimeSubject =
        subject.copy(title = catalog.title.title, year = catalog.title.year ?: subject.year,
            coverUrl = catalog.title.coverUrl.ifBlank { subject.coverUrl },
            description = catalog.description.ifBlank { subject.description },
            episodeCount = catalog.title.episodeCount ?: subject.episodeCount,
            externalIds = subject.externalIds + catalog.title.externalIds +
                mapOf("native-source" to catalog.title.sourceId))

    private fun nativeDetail(subject: AnimeSubject, catalog: AnimeSourceCatalog, group: String,
        metadataSubject: AnimeSubject? = null): AnimeDetail =
        AnimeDetail(nativeDetailSubject(subject, catalog), catalog.episodes.filter { it.group == group }.map { episode ->
            AnimeEpisode(nativeEpisodeId(subject, episode), subject.id, episode.title,
                episode.number ?: 0.0, if (episode.number == null) AnimeEpisodeKind.OTHER else episode.kind)
        }, metadataSubject)

    private fun openDetail(subject: AnimeSubject, resumeEpisodeId: String?, nativeReference: AnimeSourceTitle? = null,
        visitedDetail: AnimeDetail? = null, visitedRelated: AnimeRelatedState = AnimeRelatedState(),
        sourceCandidates: List<AnimeSourceTitle> = emptyList(), observedScores: List<AnimeSourceScore> = emptyList(),
        continueAfterCompleted: Boolean = false, forceSourceRefresh: Boolean = false, searchTerm: String = "") {
        // A related-title back action can reuse the exact catalogue the user saw. Media
        // bindings and source options still resolve against the current registry and library.
        val openedAt = monotonicTimeMillis()
        val initialDetail = visitedDetail ?: library.state.value.entries[subject.id]?.catalogDetail
            ?: AnimeDetail(subject, emptyList())
        val nativeOpeningReference = nativeReference ?: retryNativeReference?.takeIf { sourceSubject(it).id == subject.id }
        retryNativeReference = nativeOpeningReference
        val request = resumeEpisodeId?.let { subject.id to it }
        cancelPendingResume()
        closePlayback()
        val generation = ++detailGeneration
        cancelSourceAggregation()
        detailSearchTerm = searchTerm
        detailOpenedAt = openedAt
        val openingRestoreEpoch = library.state.value.restoreEpoch
        // Restore can retain frozen detail and catalogue display while revoking that visit.
        // Only a real open may admit the current view's optional related-source read.
        relatedSourceOpening = generation to openingRestoreEpoch
        detailJob?.cancel()
        cancelDetailInformation()
        cancelDetailScores()
        boundCatalogJob?.cancel()
        cancelDetailRelated()
        nativeMetadataJob?.cancel()
        cancelNativeMetadataResolution()
        nativeDiscussionOwner = null
        sourceJob?.cancel()
        sourceSearchJobs.values.forEach { it.cancel() }
        sourceSearchJobs.clear()
        previewJob?.cancel()
        previewSourceId = null
        previewSourceRevision = null
        ++searchGeneration
        ++previewGeneration
        resumeRequest = request
        resumeAfterCompleted = request != null && continueAfterCompleted
        if (request != null) resumeCheckRestoreEpoch = openingRestoreEpoch
        val candidates = currentVideoCandidates(sourceCandidates)
        val ratingSnapshot = ratings.currentSnapshot(subject)
        val seedScores = observedScores + mutableState.value.discoveryFeeds.values.asSequence()
            .flatMap { it.items.asSequence() }.filter { it.subject?.id == subject.id }
            .flatMap { it.sourceScores.asSequence() }.toList()
        val scores = (ratingSnapshot?.scores.orEmpty() + seedScores.filter { score ->
            val check = ratingSnapshot?.checks?.get(score.provider)
            check == null
        }).distinctBy { it.provider }
        mutableState.update { it.copy(
            detail = initialDetail, detailLoading = true, detailError = null,
            detailInformationLoading = "native-source" !in subject.externalIds,
            pendingHistoryEpisodeId = request?.second,
            episodeProgress = projectEpisodeProgress(library.state.value, initialDetail),
            detailScores = scores, detailScoreChecks = ratingSnapshot?.checks.orEmpty().filterValues { !it.loading },
            groupSourceCandidates = candidates, associationChoices = emptyMap(),
            nativeMetadataSearch = null, nativeMetadataError = null,
            detailFromCache = visitedDetail != null, related = visitedRelated.copy(loading = false),
            sourceCatalogs = emptyList(), sourceSearchTerm = "", sourceResults = emptyList(), episodeOptions = emptyMap(),
            sourceBindings = onlineBindings(library.state.value, subject.id),
            sourceCatalogErrors = emptyMap(),
            previewCatalog = null, previewLoading = false, sourceError = null, selectedEpisodeId = null,
            sourceGroups = emptyMap(), preferredSourceId = null,
            sourceAggregation = emptyMap(), sourceAggregationRunning = false,
            sourceAggregationCompleted = 0, sourceAggregationTotal = 0,
        ) }
        // The force-fresh source read must never queue ahead of the first visible catalogue.
        if (request == null && foreground && initialDetail.episodes.isNotEmpty()) prepareSavedResume(initialDetail)
        if ("native-source" in subject.externalIds || subject.canonicalDoubanId() != null) {
            val reference = supplementarySubject(initialDetail)
            refreshNativeDiscussion(subject, reference, generation)
            if (reference == null && !mutableState.value.libraryReadUnavailable &&
                library.state.value.entries[subject.id]?.metadataAutoMatchDisabled != true &&
                subject.externalIds["native-source"]?.let(::isRetiredAnimeSource) != true)
                discussion.setWorkReferencePending(subject.id, true)
            if (subject.canonicalDoubanId() != null) mutableState.update { it.copy(detailScoreChecks =
                it.detailScoreChecks + (AnimeDiscoveryProvider.DOUBAN to AnimeScoreCheck(loading = true))) }
        } else {
            discussion.open(subject)
            mutableState.update { it.copy(detailScoreChecks = it.detailScoreChecks +
                (AnimeDiscoveryProvider.BANGUMI to AnimeScoreCheck(loading = true))) }
            loadDetailScore(subject, generation)
        }
        if (subject.externalIds["native-source"]?.let(::isRetiredAnimeSource) == true) {
            val hasRetainedEpisodes = initialDetail.episodes.isNotEmpty() &&
                initialDetail.episodes.all { it.subjectId == subject.id }
            mutableState.update { it.copy(detailLoading = false, detailError =
                "原来源已下架。观看记录和本地下载仍保留；当前没有可核对的原集目录。".takeUnless { hasRetainedEpisodes }) }
            if (hasRetainedEpisodes) {
                rebuildOptions()
                startSourceAggregation(initialDetail)
            }
            return
        }
        if (candidates.isNotEmpty()) {
            stageSearchCandidates(subject.id, candidates)
            // Group membership supplies candidates for detail lookup. The source's
            // catalogue still has to pass the existing work and episode checks.
            candidates.groupBy { it.sourceId }.forEach { (id, titles) ->
                associationCandidates[id] = AssociationSearchRows(discoverySourceRevision(id), playbackHistoryRoute(id),
                    metadata.cacheGeneration, titles)
            }
        }
        // Source catalogues have independent ownership and do not wait for the metadata service.
        boundCatalogJob = scope.launch {
            try {
                library.awaitLoaded()
                if (currentDetail(generation, subject.id)) startSourceAggregation(initialDetail, force = forceSourceRefresh)
                sources.extensions.ready.await()
                if (currentDetail(generation, subject.id)) startSourceAggregation(initialDetail)
            } catch (cancel: CancellationException) { throw cancel }
            catch (failure: Exception) { if (currentDetail(generation, subject.id)) notice(failure.message ?: "来源目录未能读取。") }
        }
        if (subject.externalIds["native-source"] != null) {
            detailJob = scope.launch {
                var attemptedCatalogue: Pair<String, AnimeAssociationProgress>? = null
                var displayedAttemptCache: AnimeSourceCatalog? = null
                try {
                    library.awaitLoaded()
                    if (!currentDetail(generation, subject.id) || library.state.value.restoreEpoch != openingRestoreEpoch)
                        return@launch
                    // A work lookup uses the source title, never its unverified episode count.
                    // It must not wait for the play catalogue, its bindings or the extension bootstrap.
                    resolveNativeMetadata(forceRefresh = forceSourceRefresh)
                    sources.extensions.ready.await()
                    if (!currentDetail(generation, subject.id) || library.state.value.restoreEpoch != openingRestoreEpoch)
                        return@launch
                    if (nativeMetadataAutoRequest == null) resolveNativeMetadata(forceRefresh = forceSourceRefresh)
                    val sourceId = subject.externalIds.getValue("native-source")
                    val saved = library.state.value.bindings.firstOrNull { it.subjectId == subject.id && it.catalog.sourceId == sourceId }
                    val reference = nativeOpeningReference ?: saved?.catalog ?: error("原始来源记录未找到，请重新搜索打开。")
                    check(sourceSubject(reference).id == subject.id) { "来源条目身份已变化。" }
                    val revision = discoverySourceRevision(sourceId)
                    check(nativeOpeningReference == null || reference.sourceRevision == null || reference.sourceRevision == revision) { "来源已更新，请重新搜索。" }
                    val provider = sources.provider(sourceId) ?: error("这个来源已停用或未安装。")
                    val route = playbackHistoryRoute(sourceId)
                    val cacheGeneration = metadata.cacheGeneration
                    val checking = AnimeAssociationProgress(AnimeAssociationPhase.SEARCHING)
                    attemptedCatalogue = provider.revision to checking
                    publishAssociation(sourceId, checking)
                    val cached = sources.cachedCatalog(provider, reference)
                    val cachedGroup = saved?.selectedGroup ?: cached?.episodes?.firstOrNull()?.group
                    if (cached != null && cachedGroup != null && cached.episodes.any { it.group == cachedGroup } &&
                        currentDetail(generation, subject.id) && library.state.value.restoreEpoch == openingRestoreEpoch) {
                        displayedAttemptCache = cached
                        mutableState.update { it.copy(
                            detail = nativeDetail(subject, cached, cachedGroup, it.detail?.metadataSubject), detailFromCache = true,
                            sourceCatalogs = it.sourceCatalogs.filterNot { row -> row.title.sourceId == sourceId } + cached,
                        ) }
                        resolveNativeMetadata()
                        rebuildOptions()
                    }
                    val catalog = sources.catalog(provider, reference, forceRefresh = forceSourceRefresh || cached != null)
                    check(catalog.title.sourceId == sourceId && catalog.title.id == reference.id && catalog.title.url == reference.url) {
                        "原始目录身份已变化，请重新搜索。"
                    }
                    check(discoverySourceRevision(sourceId) == revision && sources.provider(sourceId) != null) { "来源已经变化。" }
                    if (!currentDetail(generation, subject.id)) return@launch
                    check(library.state.value.restoreEpoch == openingRestoreEpoch) { "资料已恢复，请重新打开目录。" }
                    // A verified synopsis is ready before the library writer and
                    // the resume/group projection. Publish it even if saving fails.
                    if (catalog.description.isNotBlank()) mutableState.update { state ->
                        state.copy(detail = state.detail?.let { current ->
                            current.copy(subject = current.subject.copy(description = catalog.description))
                        })
                    }
                    val groups = catalog.episodes.map { it.group }.distinct()
                    val resume = activeResumeRequest(subject.id)
                    val resumeGroup = resume?.second?.let { id ->
                        catalog.episodes.singleOrNull { nativeEpisodeId(subject, it) == id }?.group
                    }
                    val ordinaryGroup = saved?.selectedGroup?.takeIf { it in groups } ?: groups.firstOrNull()
                    // A budgeted/failed read is not evidence that the user's saved line disappeared.
                    // Keep the binding and pending resume untouched until that exact line is observed.
                    val changedSavedGroup = saved?.selectedGroup?.let { it !in groups } == true
                    val preserveSaved = saved != null && (catalog.notice != null || changedSavedGroup)
                    val unresolvedResume = catalog.notice != null && resume != null && resumeGroup == null
                    val chosenGroup = when {
                        preserveSaved -> saved?.selectedGroup
                        unresolvedResume -> saved?.selectedGroup
                        else -> resumeGroup ?: ordinaryGroup
                    }
                    check(chosenGroup != null || catalog.notice != null) { "这个来源暂无剧集。" }
                    val catalogSubject = nativeDetailSubject(subject, catalog)
                    var binding = if (preserveSaved) requireNotNull(saved)
                        else saved?.copy(catalog = reference.copy(sourceRevision = revision), selectedGroup = chosenGroup)
                            ?: AnimeSourceBinding(subject.id, reference.copy(sourceRevision = revision), preferred = true,
                                selectedGroup = chosenGroup, automatic = true)
                    if (!preserveSaved) {
                        // Intrinsic native ownership only, never a guessed Bangumi/cross-source association.
                        library.editPlaybackAssociation(catalogSubject, editBindings = {
                            check(currentDetail(generation, subject.id) && library.state.value.restoreEpoch == openingRestoreEpoch &&
                                discoverySourceRevision(sourceId) == revision && sources.provider(sourceId) != null) {
                                "来源或页面已经变化，请重新打开。"
                            }
                            // Waiting for the Book writer can outlive the explicit history request.
                            // The ordinary catalogue remains valid; only discard its stale resume choice.
                            if (resume != null && activeResumeRequest(subject.id) !== resume)
                                binding = binding.copy(selectedGroup = ordinaryGroup)
                            library.state.value.bindings.filter { it.subjectId == subject.id &&
                                it.catalog.sourceId != sourceId } + binding
                        })
                    }
                    if (!currentDetail(generation, subject.id) || library.state.value.restoreEpoch != openingRestoreEpoch ||
                        discoverySourceRevision(sourceId) != revision || sources.provider(sourceId) == null) return@launch
                    retryNativeReference = null
                    val group = binding.selectedGroup
                    val shownCatalog = when {
                        changedSavedGroup -> catalog.copy(notice = listOfNotNull(catalog.notice,
                            "来源线路结构已更新，原线路与续看记录已保留；请打开来源面板选择新线路后继续。")
                            .joinToString(" "))
                        catalog.notice != null && (group !in groups ||
                            unresolvedResume && activeResumeRequest(subject.id) === resume) ->
                            catalog.copy(notice = catalog.notice + " 已保留原线路与续看位置，待对应剧集加载后继续。")
                        else -> catalog
                    }
                    val selection = library.state.value.entries[subject.id]
                    val knownMetadata = mutableState.value.detail?.metadataSubject?.takeIf {
                        if (selection?.nativeMetadata != null) selection.nativeMetadata.id == it.id
                        else selection?.metadataAutoMatchDisabled != true &&
                            animeNativeMetadataSubjectsMatch(catalogSubject.copy(episodeCount = null), it)
                    }
                    val visibleCatalog = retainPartialCatalog(cached, shownCatalog)
                    mutableState.update { it.copy(detail = group?.let { selected ->
                        nativeDetail(subject, visibleCatalog, selected, knownMetadata)
                    } ?: AnimeDetail(catalogSubject, emptyList(), knownMetadata), detailLoading = false,
                        detailFromCache = visibleCatalog != shownCatalog,
                        sourceCatalogErrors = it.sourceCatalogErrors - sourceId,
                        sourceCatalogs = it.sourceCatalogs.filterNot { row -> row.title.sourceId == sourceId } + visibleCatalog) }
                    mutableState.value.detail?.takeIf { it.episodes.isNotEmpty() && resumeRequest == null }
                        ?.let(::prepareSavedResume)
                    rebuildOptions()
                    publishAssociation(sourceId, AnimeAssociationProgress(
                        if (shownCatalog.notice == null) AnimeAssociationPhase.LINKED else AnimeAssociationPhase.UNAVAILABLE,
                        shownCatalog.notice))
                    mutableState.value.detail?.let { startSourceAggregation(it) }
                    mutableState.value.detail?.let { refreshDetailDiscussion(it, generation) }
                    resolveNativeMetadata()
                    sources.persistCatalog(provider, catalog, route, cacheGeneration)
                } catch (failure: Exception) {
                    currentCoroutineContext().ensureActive()
                    if (currentDetail(generation, subject.id)) {
                        val sourceId = subject.externalIds.getValue("native-source")
                        val attempt = attemptedCatalogue
                        val now = attempt?.let { sources.provider(sourceId)?.revision }
                        val superseded = attempt != null && now != null && now != attempt.first &&
                            library.state.value.restoreEpoch == openingRestoreEpoch
                        val screen = mutableState.value
                        val row = screen.sourceAggregation[sourceId]
                        // Re-enabling can queue a row without starting a new native detail read.
                        // Manual preview owns separate fields; only a committed choice can
                        // publish into this catalogue/association slot and supersede its diagnostic.
                        val ownsDiagnostic = !superseded || screen.detailLoading &&
                            (row == null || row === attempt?.second || row.phase == AnimeAssociationPhase.QUEUED) &&
                            associationJobs[sourceId]?.isActive != true &&
                            sourceId !in screen.sourceCatalogErrors && screen.sourceCatalogs.none {
                                it.title.sourceId == sourceId && it !== displayedAttemptCache
                            }
                        if (ownsDiagnostic) {
                            val message = when {
                                !superseded && failure is CancellationException -> "来源目录读取中断，请重试。"
                                !superseded -> failure.message ?: "来源目录未能加载。"
                                nativeOpeningReference?.sourceRevision?.let { stamp ->
                                    retryNativeReference === nativeOpeningReference && stamp != discoverySourceRevision(sourceId) &&
                                        screen.sourceBindings.none { it.catalog.sourceId == sourceId }
                                } == true -> "来源设置已变更，请重新搜索该作品。"
                                else -> "来源设置已变更，上次目录读取未完成。"
                            }
                            mutableState.update { it.copy(detailLoading = false,
                                detailError = message.takeIf { _ -> it.detail?.episodes.isNullOrEmpty() },
                                sourceCatalogErrors = it.sourceCatalogErrors + (sourceId to message)) }
                            publishAssociation(sourceId, AnimeAssociationProgress(
                                AnimeAssociationPhase.UNAVAILABLE, message, superseded = superseded))
                        } else {
                            // A newer catalogue, error or selection keeps its own receipt.
                            mutableState.update { it.copy(detailLoading = false) }
                        }
                        if (nativeMetadataAutoJob == null) discussion.setWorkReferencePending(subject.id, false)
                    }
                }
            }
            return
        }
        if (subject.canonicalBangumiId() != null) loadDetailRelated()
        detailJob = scope.launch {
            try {
                library.awaitLoaded()
                if (!currentDetail(generation, subject.id) || library.state.value.restoreEpoch != openingRestoreEpoch)
                    return@launch
                val storedDetail = if (visitedDetail == null) library.state.value.entries[subject.id]?.catalogDetail else null
                val snapshot = if (storedDetail == null && visitedDetail == null) {
                    try { metadata.cachedDetail(subject) }
                    catch (cancel: CancellationException) { throw cancel }
                    catch (_: Exception) { null } // A failed disposable read cannot suppress the live work.
                } else null
                (storedDetail ?: snapshot)?.let { cached ->
                    if (!currentDetail(generation, subject.id) || library.state.value.restoreEpoch != openingRestoreEpoch)
                        return@launch
                    val live = mutableState.value.detail
                    val doubanId = subject.canonicalDoubanId()
                    if (cached === snapshot && cached.episodes.isEmpty() && doubanId != null &&
                        cached.subject.canonicalDoubanId() == doubanId && live != null &&
                        live.subject.canonicalDoubanId() == doubanId && live.episodes.isNotEmpty()) {
                        // The independent source lookup already published this catalogue while the
                        // metadata-only cache was loading. Its identity and episodes stay current.
                        val synopsis = cached.subject.description.ifBlank { subject.description }
                        if (live.subject.description.isBlank() && synopsis.isNotBlank())
                            mutableState.update { it.copy(detail = live.copy(subject = live.subject.copy(description = synopsis))) }
                        return@let
                    }
                    val restored = if (cached.subject.description.isBlank() && subject.description.isNotBlank())
                        cached.copy(subject = cached.subject.copy(description = subject.description)) else cached
                    mutableState.update { it.copy(detail = restored, detailFromCache = true) }
                    refreshDetailDiscussion(restored, generation)
                    rebuildOptions()
                    startSourceAggregation(restored)
                }
                val saved = library.state.value.entries[subject.id]
                val metadataProviders = if (subject.canonicalDoubanId() != null)
                    listOf(DOUBAN_PROVIDER, dev.mangaflow.anime.sources.BANGUMI_PROVIDER)
                    else listOf(dev.mangaflow.anime.sources.BANGUMI_PROVIDER)
                fun routes() = metadataProviders.associateWith { id ->
                    runCatching { DownloadRoutingStore.activeSourceSnapshot(id, DownloadCategory.ANIME) }.getOrNull()
                }
                val requestedRoutes = routes()
                val cacheGeneration = metadata.cacheGeneration
                fun currentMetadata(): Boolean {
                    val stored = library.state.value
                    val entry = stored.entries[subject.id]
                    return currentDetail(generation, subject.id) && stored.restoreEpoch == openingRestoreEpoch &&
                        requestedRoutes == routes() && cacheGeneration == metadata.cacheGeneration &&
                        entry?.nativeMetadata?.id == saved?.nativeMetadata?.id &&
                        (entry?.metadataAutoMatchDisabled == true) == (saved?.metadataAutoMatchDisabled == true)
                }
                val result = metadata.detail(subject, previous = mutableState.value.detail,
                    reference = saved?.nativeMetadata, allowAutoMatch = saved?.metadataAutoMatchDisabled != true,
                    forceRefresh = forceSourceRefresh,
                    onReferenceAvailable = { reference -> withContext(Dispatchers.Main.immediate) {
                        if (!currentMetadata() || mutableState.value.nativeMetadataSearch?.saving == true) return@withContext
                        val previous = mutableState.value.detail ?: return@withContext
                        val manual = saved?.nativeMetadata
                        if (manual != null && manual.id != reference?.id) return@withContext
                        if (reference != null && manual == null && !animeMetadataSubjectsMatch(previous.subject, reference))
                            return@withContext
                        val keepEpisodes = reference != null && previous.metadataSubject?.id == reference.id
                        val ready = previous.copy(metadataSubject = reference,
                            subject = if (reference == null) withoutStaleMetadata(previous.subject, previous.metadataSubject)
                                else previous.subject,
                            episodes = if (keepEpisodes || previous.metadataSubject == null) previous.episodes
                                else previous.episodes.map { it.copy(metadataSubjectId = null, metadataEpisodeId = null) })
                        mutableState.update { it.copy(detail = ready, nativeMetadataError = null) }
                        refreshDetailDiscussion(ready, generation)
                        discussion.setWorkReferencePending(subject.id, false)
                        if (previous.episodes !== ready.episodes) rebuildOptions()
                    } },
                    onSubjectAvailable = { primary, problem -> withContext(Dispatchers.Main.immediate) {
                        if (!currentMetadata()) return@withContext
                        val previous = mutableState.value.detail ?: return@withContext
                        if (primary.canonicalBangumiId() != null) {
                            // Publish the actual synopsis immediately even if the episode catalogue
                            // needs more pages. The final merge still owns episode loading and errors.
                            val ready = previous.copy(subject = primary.copy(
                                description = primary.description.ifBlank { previous.subject.description }))
                            mutableState.update { it.copy(detail = ready) }
                            refreshDetailDiscussion(ready, generation)
                            startSourceAggregation(ready)
                            return@withContext
                        }
                        val reference = supplementarySubject(previous)?.takeIf { selected ->
                            saved?.nativeMetadata?.id == selected.id || animeMetadataSubjectsMatch(primary, selected)
                        }
                        val main = if (reference == null) withoutStaleMetadata(primary, previous.metadataSubject)
                            else enrichAnimeCatalogueSubject(primary, reference)
                        val ready = previous.copy(subject = main, metadataSubject = reference,
                            episodes = if (reference != null) previous.episodes else previous.episodes.map {
                                it.copy(metadataSubjectId = null, metadataEpisodeId = null)
                            })
                        val score = main.rating?.takeIf { it.isFinite() && it > 0.0 && it <= 10.0 }
                            ?.let { AnimeSourceScore(AnimeDiscoveryProvider.DOUBAN, it, 10, main.ratingCount) }
                        mutableState.update { state -> state.copy(detail = ready, detailLoading = false,
                            detailError = problem?.let { "作品资料：$it" },
                            detailScores = if (AnimeDiscoveryProvider.DOUBAN in detailRatingRequests) state.detailScores else
                                state.detailScores.filterNot { it.provider == AnimeDiscoveryProvider.DOUBAN } + listOfNotNull(score),
                            detailScoreChecks = if (AnimeDiscoveryProvider.DOUBAN in detailRatingRequests) state.detailScoreChecks else
                                state.detailScoreChecks + (AnimeDiscoveryProvider.DOUBAN to AnimeScoreCheck(error = problem,
                                    message = "豆瓣 暂无评分".takeIf { problem == null && score == null }))) }
                        refreshDetailDiscussion(ready, generation)
                        if (reference == null && saved?.metadataAutoMatchDisabled != true)
                            discussion.setWorkReferencePending(subject.id, true)
                        rebuildOptions()
                        startSourceAggregation(ready)
                        scheduleCatalogBootstrap()
                    } }) { episodes ->
                    withContext(Dispatchers.Main.immediate) {
                        if (!currentMetadata()) return@withContext
                        val current = mutableState.value.detail ?: return@withContext
                        // Douban merges supplementary episodes once, against the latest local source catalogue.
                        if (subject.canonicalDoubanId() != null) return@withContext
                        if (current.episodes == episodes) return@withContext
                        val ready = current.copy(episodes = episodes)
                        mutableState.update { it.copy(detail = ready) }
                        rebuildOptions()
                        startSourceAggregation(ready)
                    }
                }
                if (!currentDetail(generation, subject.id)) return@launch
                check(currentMetadata()) { "资料线路或本地记录已变化，请重试；现有选集和进度已保留。" }
                val previous = mutableState.value.detail
                val returned = result.subject?.let { current ->
                    current.copy(description = current.description.ifBlank { previous?.subject?.description.orEmpty() })
                } ?: previous?.subject ?: subject
                val reference = result.metadataSubject ?: previous?.metadataSubject?.takeIf { old ->
                    saved?.metadataAutoMatchDisabled != true &&
                        (saved?.nativeMetadata?.id == old.id || animeMetadataSubjectsMatch(returned, old))
                }
                val primary = if (returned.canonicalDoubanId() != null && reference == null)
                    withoutStaleMetadata(returned, previous?.metadataSubject) else returned
                val projected = if (primary.canonicalDoubanId() != null && result.metadataSubject != null &&
                    result.metadataEpisodes != null) projectAnimeMetadataEpisodes(primary,
                    AnimeDetail(result.metadataSubject, result.metadataEpisodes), previous) else null
                val episodes = (projected ?: if (primary.canonicalDoubanId() != null && previous?.episodes?.isNotEmpty() == true)
                    previous.episodes else result.episodes?.takeIf { it.isNotEmpty() } ?: previous?.episodes.orEmpty()).let { rows ->
                    if (primary.canonicalDoubanId() == null) rows
                    else rows.map { episode ->
                        when {
                            episode.metadataEpisodeId == null && episode.metadataSubjectId == null -> episode
                            reference != null && episode.metadataSubjectId == reference.id &&
                                animeBangumiReferenceId(episode.metadataEpisodeId) != null -> episode
                            else -> episode.copy(metadataEpisodeId = null, metadataSubjectId = null)
                        }
                    }
                }
                val detail = AnimeDetail(primary, episodes, reference)
                val linkProblem = result.episodeError?.takeIf { primary.canonicalDoubanId() != null &&
                    reference == null && saved?.metadataAutoMatchDisabled != true }
                val failure = listOfNotNull(result.subjectError?.let { "作品资料：$it" },
                    result.episodeError?.takeUnless { linkProblem != null && episodes.isNotEmpty() }
                        ?.let { if (primary.canonicalDoubanId() != null) "补充资料：$it" else "集数目录：$it" })
                    .joinToString("\n").ifBlank { null }
                mutableState.update { current ->
                    val primaryProvider = if (primary.canonicalDoubanId() != null)
                        AnimeDiscoveryProvider.DOUBAN else AnimeDiscoveryProvider.BANGUMI
                    val providerName = if (primaryProvider == AnimeDiscoveryProvider.DOUBAN) "豆瓣" else "Bangumi"
                    val independentScore = primaryProvider in detailRatingRequests
                    val freshScore = result.subject?.let { canonical ->
                        canonical.rating?.takeIf { it.isFinite() && it > 0.0 && it <= 10.0 }
                            ?.let { AnimeSourceScore(primaryProvider, it, 10, canonical.ratingCount) }
                    }
                    current.copy(detail = detail, detailLoading = false, detailError = failure,
                        nativeMetadataError = linkProblem ?: result.subjectError?.takeIf {
                            primary.description.isBlank() && reference?.description.isNullOrBlank() },
                        detailFromCache = current.detailFromCache && (result.subject == null || result.episodes == null),
                        detailScores = if (independentScore || result.subject == null) current.detailScores else
                            current.detailScores.filterNot { it.provider == primaryProvider } + listOfNotNull(freshScore),
                        detailScoreChecks = if (independentScore) current.detailScoreChecks else current.detailScoreChecks +
                            (primaryProvider to AnimeScoreCheck(
                                error = result.subjectError?.let { "$providerName：$it" },
                                message = "$providerName 暂无评分".takeIf { result.subject != null && freshScore == null }))
                    )
                }
                refreshDetailDiscussion(detail, generation)
                rebuildOptions()
                retainCatalogue(detail, generation, openingRestoreEpoch)
                startSourceAggregation(detail)
                scheduleCatalogBootstrap()
            } catch (failure: Exception) {
                currentCoroutineContext().ensureActive()
                if (currentDetail(generation, subject.id)) {
                    val primaryProvider = if (subject.canonicalDoubanId() != null)
                        AnimeDiscoveryProvider.DOUBAN else AnimeDiscoveryProvider.BANGUMI
                    val problem = if (failure is CancellationException) "资料读取中断，请重试。" else failure.message
                    mutableState.update {
                        it.copy(detailLoading = false, detailError = problem ?: "番剧详情未能加载，请重试。",
                            nativeMetadataError = problem ?: "作品资料暂未载入，请重试。",
                            detailScoreChecks = if (primaryProvider in detailRatingRequests) it.detailScoreChecks else
                                it.detailScoreChecks + (primaryProvider to AnimeScoreCheck(
                                    error = problem ?: "评分资料未能读取，请重试。")))
                    }
                    scheduleCatalogBootstrap()
                }
            } finally {
                if (currentDetail(generation, subject.id)) {
                    mutableState.update { screen ->
                        screen.copy(detailLoading = false, detailInformationLoading = false,
                            nativeMetadataError = if (screen.detailLoading) "资料读取被中断，请重新读取。"
                                else screen.nativeMetadataError)
                    }
                    discussion.setWorkReferencePending(subject.id, false)
                    finishPendingResumeIfIdle()
                }
            }
        }
    }

    private fun withoutStaleMetadata(primary: AnimeSubject, old: AnimeSubject?): AnimeSubject {
        if (primary.canonicalDoubanId() == null || old == null) return primary
        val names = animeCatalogueNames(old).toSet()
        return primary.copy(externalIds = primary.externalIds.filter { (key, value) ->
            key == "douban" || old.externalIds[key] != value
        }, aliases = primary.aliases.filterNot { it in names })
    }

    private fun cancelNativeMetadataResolution() {
        val owner = nativeMetadataAutoRequest?.subject?.id
        nativeMetadataAutoRequest = null
        nativeMetadataAutoJob?.cancel()
        nativeMetadataAutoJob = null
        if (owner != null) {
            discussion.setWorkReferencePending(owner, false)
            mutableState.update { it.copy(detailInformationLoading = detailInformationJob?.isActive == true) }
        }
    }

    /** Use the exact native record for a head start. Only a verified consecutive catalogue
     * can add an episode count. The latest-episode number on a card is never evidence. */
    private fun currentNativeMetadataSubject(): AnimeSubject? {
        val detail = mutableState.value.detail ?: return null
        val sourceId = detail.subject.externalIds["native-source"] ?: return null
        if (isRetiredAnimeSource(sourceId)) return null
        val stored = library.loadedReadableSnapshot() ?: return null
        val binding = onlineBindings(stored, detail.subject.id).firstOrNull { it.catalog.sourceId == sourceId }
        val catalog = mutableState.value.sourceCatalogs.singleOrNull {
            binding != null && it.title.sourceId == sourceId && it.title.id == binding.catalog.id && it.title.url == binding.catalog.url &&
                (it.title.sourceRevision == null || it.title.sourceRevision == discoverySourceRevision(sourceId))
        }
        val work = if (catalog != null) {
            if (sourceSubject(catalog.title).id != detail.subject.id) return null
            nativeDetailSubject(detail.subject, catalog)
        } else {
            val reference = nativeWorkReference(detail.subject, stored)
            when {
                reference != null -> sourceSubject(reference)
                // A history/visited work may have lost its playback binding, or an
                // extension may not be ready yet. Its own saved identity and title
                // can still be verified without guessing a different video entry.
                detail.subject.id.startsWith("native:$sourceId:") && detail.subject.title.isNotBlank() ->
                    detail.subject
                else -> return null
            }
        }
        return work.copy(coverUrl = "", description = "",
            episodeCount = catalog?.verifiedMainEpisodeCount(binding?.selectedGroup),
            tags = emptyList(), airWeekday = null, rating = null, rank = null, ratingCount = null)
    }

    private fun resolveNativeMetadata(forceRefresh: Boolean = false) {
        val snapshot = mutableState.value
        val detail = snapshot.detail?.takeIf { "native-source" in it.subject.externalIds } ?: return
        val stored = library.state.value
        if (relatedSourceOpening != (detailGeneration to stored.restoreEpoch) || stored.readUnavailable) {
            cancelNativeMetadataResolution()
            return
        }
        val saved = stored.entries[detail.subject.id]
        val primary = currentNativeMetadataSubject()
        val disabled = saved?.metadataAutoMatchDisabled == true
        // A manual choice/undo is authoritative for description, tags, scores and discussion alike.
        val manual = saved?.nativeMetadata
        if (detail.metadataSubject != null && (disabled || manual != null && manual.id != detail.metadataSubject.id ||
                manual == null && primary != null && !animeNativeMetadataSubjectsMatch(primary, detail.metadataSubject))) {
            val cleared = detail.copy(metadataSubject = null)
            mutableState.update { it.copy(detail = cleared) }
            refreshDetailDiscussion(cleared, detailGeneration)
            rebuildOptions()
        }
        if (saved?.nativeMetadata != null || disabled || primary == null) {
            cancelNativeMetadataResolution()
            if (disabled || saved?.nativeMetadata != null || !snapshot.detailLoading)
                discussion.setWorkReferencePending(detail.subject.id, false)
            if (disabled || manual != null) {
                if (disabled && snapshot.nativeMetadataError != null) mutableState.update { it.copy(nativeMetadataError = null) }
            } else if (!snapshot.detailLoading && !isRetiredAnimeSource(detail.subject.externalIds.getValue("native-source")))
                mutableState.update { it.copy(nativeMetadataError = "来源缺少可核对的作品名称，请重试或手动选择。") }
            return
        }
        if (snapshot.nativeMetadataSearch != null || !forceRefresh && !catalogueVisible) return
        val sourceId = primary.externalIds.getValue("native-source")
        val route = try { DownloadRoutingStore.activeSourceSnapshot(
            dev.mangaflow.anime.sources.BANGUMI_PROVIDER, DownloadCategory.ANIME) }
        catch (failure: Exception) {
            cancelNativeMetadataResolution()
            discussion.setWorkReferencePending(detail.subject.id, false)
            mutableState.update { it.copy(nativeMetadataError = failure.message ?: "Bangumi 资料线路未能读取。") }
            return
        }
        val request = NativeMetadataRequest(primary, detailGeneration, stored.restoreEpoch,
            discoverySourceRevision(sourceId), playbackHistoryRoute(sourceId), route, metadata.cacheGeneration)
        val earlier = nativeMetadataAutoRequest
        if (!forceRefresh && earlier == request && (nativeMetadataAutoJob?.isActive == true ||
                mutableState.value.detail?.metadataSubject != null || mutableState.value.nativeMetadataError != null)) return
        // The catalogue often arrives during the title lookup. A verified count can
        // only narrow the set, so finish that lookup and recheck it against the count.
        if (!forceRefresh && earlier != null && earlier.subject.episodeCount == null &&
            primary.episodeCount != null && earlier.copy(subject = earlier.subject.copy(episodeCount = primary.episodeCount)) == request &&
            (nativeMetadataAutoJob?.isActive == true || mutableState.value.detail?.metadataSubject != null)) return
        cancelNativeMetadataResolution()
        nativeMetadataAutoRequest = request
        mutableState.update { it.copy(nativeMetadataError = null, detailInformationLoading = true) }
        discussion.setWorkReferencePending(primary.id, true)
        val job = scope.launch(start = CoroutineStart.LAZY) {
            fun current(): Boolean {
                val entry = library.state.value.entries[primary.id]
                val live = currentNativeMetadataSubject() ?: return false
                return nativeMetadataAutoRequest === request && currentDetail(request.generation, primary.id) &&
                    library.state.value.restoreEpoch == request.restoreEpoch && !library.state.value.readUnavailable &&
                    entry?.nativeMetadata == null && entry?.metadataAutoMatchDisabled != true &&
                    (live == primary || primary.episodeCount == null && live.copy(episodeCount = null) == primary) &&
                    discoverySourceRevision(sourceId) == request.sourceRevision &&
                    playbackHistoryRoute(sourceId) == request.sourceRoute &&
                    playbackHistoryRoute(dev.mangaflow.anime.sources.BANGUMI_PROVIDER) == route
            }
            try {
                val cached = if (forceRefresh) null else metadata.cachedNativeReference(primary, request.sourceRevision, route)
                if (!current()) return@launch
                val reference = cached ?: run {
                    val result = withTimeoutOrNull(15_000L) {
                        Result.success(withContext(Dispatchers.Default) {
                            metadata.resolveBangumiReference(primary, route, forceRefresh)
                        })
                    } ?: error("Bangumi 资料匹配超时，可重试；当前选集与播放不受影响。")
                    result.getOrThrow() ?: error("暂未确认唯一的同名 Bangumi 资料，可重试或手动选择。")
                }
                if (!current()) return@launch
                check(metadata.cacheGeneration == request.cacheGeneration) { "资料缓存已清理，请重新匹配。" }
                val latest = currentNativeMetadataSubject() ?: return@launch
                check(animeNativeMetadataSubjectsMatch(latest, reference)) {
                    "来源目录更新后，作品与季度还不能唯一对应，请重新核对。"
                }
                val ready = mutableState.value.detail?.copy(metadataSubject = reference) ?: return@launch
                mutableState.update { it.copy(detail = ready, nativeMetadataError = null) }
                refreshDetailDiscussion(ready, request.generation)
                rebuildOptions()
                if (current() && cached == null) metadata.cacheNativeReference(primary, reference,
                    request.sourceRevision, route, request.cacheGeneration)
            } catch (cancel: CancellationException) { throw cancel }
            catch (failure: Exception) {
                if (current()) mutableState.update { it.copy(nativeMetadataError =
                    failure.message ?: "补充资料暂未完成，可重试或手动选择。") }
            } finally {
                if (nativeMetadataAutoRequest === request) {
                    nativeMetadataAutoJob = null
                    if (currentDetail(request.generation, primary.id)) {
                        mutableState.update { it.copy(detailInformationLoading = detailInformationJob?.isActive == true) }
                        discussion.setWorkReferencePending(primary.id, false)
                        val latest = currentNativeMetadataSubject()
                        if (latest != null && latest != primary && mutableState.value.detail?.metadataSubject == null) {
                            resolveNativeMetadata()
                        } else if (mutableState.value.detail?.metadataSubject == null &&
                            mutableState.value.nativeMetadataError == null &&
                            library.state.value.entries[primary.id]?.nativeMetadata == null) {
                            mutableState.update { it.copy(nativeMetadataError = "资料读取没有完成，请重试或手动选择。") }
                        }
                    }
                }
            }
        }
        nativeMetadataAutoJob = job
        job.start()
    }

    internal fun retryNativeMetadata(subjectId: String) = retryDetailInformation(subjectId)

    /** The player rail reads the selected work only. It cannot replace the watch page or its player. */
    internal suspend fun readPlaybackPreview(subject: AnimeSubject, forceRefresh: Boolean = false): AnimeSubject =
        withTimeoutOrNull(14_000L) {
            metadata.readWorkSubject(subject, forceRefresh).also {
                require(it.id == subject.id) { "预览资料与所选作品不一致。" }
            }
        } ?: error("预览资料读取超时，请重试。")

    private fun cancelDetailInformation() {
        val owner = detailInformationRequest?.subjectId
        detailInformationRequest = null
        detailInformationJob?.cancel()
        detailInformationJob = null
        if (owner != null) {
            discussion.setWorkReferencePending(owner, false)
            mutableState.update { it.copy(detailInformationLoading = nativeMetadataAutoJob?.isActive == true) }
        }
    }

    /** Idempotent for tab switches, window reactivation and playback overlays.
     * Never turn a restored snapshot, offline file or an unlinked work into a new association. */
    internal fun ensureDetailInformation(subjectId: String) {
        if (!catalogueVisible || mutableState.value.detail?.isLocalVideo == true || !canReadDetailRelated(subjectId)) return
        val snapshot = mutableState.value
        if (snapshot.nativeMetadataSearch != null) return
        val subject = snapshot.detail?.subject ?: return
        val native = "native-source" in subject.externalIds
        if (native) resolveNativeMetadata()
        val reference = currentRelatedReference()
        discussion.open(subject, reference)
        if (reference != null) {
            discussion.setWorkReferencePending(subjectId, false)
            loadDetailRelated()
            return
        }
        if (native || subject.canonicalDoubanId() == null || snapshot.detailLoading ||
            snapshot.nativeMetadataError != null || detailJob?.isActive == true ||
            library.state.value.entries[subjectId]?.metadataAutoMatchDisabled == true) return
        readDetailInformation(subjectId, forceRefresh = false)
    }

    /** Recovery is scoped to a work. Keep playback, options, episode IDs, scroll and source jobs intact. */
    internal fun retryDetailInformation(subjectId: String) {
        if (!canReadDetailRelated(subjectId) || mutableState.value.nativeMetadataSearch != null) return
        val subject = mutableState.value.detail?.subject ?: return
        val saved = library.state.value.entries[subjectId]
        if ("native-source" in subject.externalIds && saved?.nativeMetadata == null) {
            if (saved?.metadataAutoMatchDisabled != true && nativeMetadataAutoJob?.isActive != true)
                resolveNativeMetadata(forceRefresh = true)
            return
        }
        readDetailInformation(subjectId, forceRefresh = true)
    }

    private fun informationRequest(subject: AnimeSubject): DetailInformationRequest {
        val stored = library.state.value
        val entry = stored.entries[subject.id]
        return DetailInformationRequest(subject.id, detailGeneration, stored.restoreEpoch, metadata.cacheGeneration,
            entry?.nativeMetadata?.id, entry?.metadataAutoMatchDisabled == true, playbackHistoryRoute(BANGUMI_PROVIDER),
            if (subject.canonicalDoubanId() != null) playbackHistoryRoute(DOUBAN_PROVIDER) else null)
    }

    private fun readDetailInformation(subjectId: String, forceRefresh: Boolean) {
        val initial = mutableState.value.detail?.takeIf { it.subject.id == subjectId } ?: return
        val subject = initial.subject
        val native = "native-source" in subject.externalIds
        if (!native && detailJob?.isActive == true) return
        val request = informationRequest(subject)
        if (detailInformationRequest == request && (!forceRefresh || detailInformationJob?.isActive == true)) return
        cancelDetailInformation()
        detailInformationRequest = request
        mutableState.update { it.copy(nativeMetadataError = null, detailInformationLoading = true) }
        discussion.setWorkReferencePending(subjectId, currentRelatedReference() == null && !request.disabled)
        fun ownsPage() = detailInformationRequest === request && currentDetail(request.generation, subjectId) &&
            library.state.value.restoreEpoch == request.restoreEpoch
        fun current() = ownsPage() && !library.state.value.readUnavailable &&
            mutableState.value.nativeMetadataSearch == null && request == informationRequest(subject)
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                val direct = subject.canonicalBangumiId() != null
                var primary = subject
                var problem: String? = null
                if (!native) {
                    try {
                        primary = readPlaybackPreview(subject, forceRefresh)
                    } catch (cancel: CancellationException) { throw cancel }
                    catch (failure: dev.mangaflow.anime.sources.AnimeMetadataIdentityException) { throw failure }
                    catch (failure: Exception) {
                        if (direct) throw failure
                        problem = failure.message ?: "豆瓣作品资料未能读取。"
                    }
                    if (!current()) return@launch
                    mutableState.update { screen -> screen.copy(detail = screen.detail?.copy(subject = primary),
                        detailError = screen.detailError?.takeUnless { problem == null && it.startsWith("作品资料：") &&
                            '\n' !in it }) }
                    if (direct) {
                        refreshDetailDiscussion(mutableState.value.detail ?: return@launch, request.generation)
                        return@launch
                    }
                }
                if (request.disabled) {
                    mutableState.update { it.copy(nativeMetadataError = problem) }
                    return@launch
                }
                val confirmed = supplementarySubject(initial)?.takeIf {
                    it.id == request.manualId || animeMetadataSubjectsMatch(primary, it)
                }
                val reference = if (confirmed != null) readPlaybackPreview(confirmed, forceRefresh)
                else {
                    val route = request.bangumiRoute ?: error("Bangumi 资料线路暂不可用，请检查网络设置。")
                    val result = withTimeoutOrNull(15_000L) {
                        Result.success(withContext(Dispatchers.Default) {
                            metadata.resolveBangumiReference(primary, route, forceRefresh)
                        })
                    } ?: error("Bangumi 资料匹配超时，请重试。")
                    result.getOrThrow() ?: error("暂未确认唯一的同季度资料，可重试或手动选择。")
                }
                if (!current()) return@launch
                check(reference.id == request.manualId || animeMetadataSubjectsMatch(primary, reference)) {
                    "返回的补充资料与作品或季度不一致。"
                }
                val previous = mutableState.value.detail ?: return@launch
                val ready = previous.copy(metadataSubject = reference,
                    subject = if (native) previous.subject else enrichAnimeCatalogueSubject(primary, reference),
                    episodes = previous.episodes.map { episode ->
                        if (episode.metadataSubjectId == null || episode.metadataSubjectId == reference.id) episode
                        else episode.copy(metadataSubjectId = null, metadataEpisodeId = null)
                    })
                mutableState.update { it.copy(detail = ready, nativeMetadataError = problem?.takeIf {
                    primary.description.isBlank() && reference.description.isBlank() }) }
                refreshDetailDiscussion(ready, request.generation)
                rebuildOptions()
                // Work comments no longer wait for this independent catalogue read.
                // Episode comments still need an exact remote pair, never the list position.
                if (!native && (ready.episodes.isEmpty() || ready.episodes.any { it.metadataEpisodeId == null })) {
                    val full = withTimeoutOrNull(15_000L) {
                        metadata.detail(reference, forceRefresh = forceRefresh)
                    } ?: error("作品已关联，补充剧集目录读取超时。")
                    if (!current()) return@launch
                    val canonical = full.subject ?: reference
                    check(canonical.id == reference.id && (canonical.id == request.manualId ||
                        animeMetadataSubjectsMatch(primary, canonical))) { "番剧资料发生变化，未采用其他季度的剧集。" }
                    val remote = full.episodes ?: error(full.episodeError ?: "作品已关联，补充剧集目录未返回。")
                    val latest = mutableState.value.detail?.takeIf { it.metadataSubject?.id == reference.id } ?: return@launch
                    val projected = withContext(Dispatchers.Default) {
                        projectAnimeMetadataEpisodes(latest.subject, AnimeDetail(canonical, remote), latest)
                    }
                    if (!current() || latest != mutableState.value.detail) return@launch
                    val next = latest.copy(episodes = projected)
                    mutableState.update { screen -> screen.copy(detail = next,
                        detailError = screen.detailError?.takeUnless { it.startsWith("补充资料：") },
                        nativeMetadataError = when {
                            projected.isEmpty() -> "作品已关联，资料站暂未提供剧集。"
                            projected.any { it.metadataEpisodeId == null } -> "部分本地剧集尚未确认对应的 Bangumi 集记录。"
                            else -> screen.nativeMetadataError
                        }) }
                    rebuildOptions()
                    retainCatalogue(next, request.generation, request.restoreEpoch)
                }
            } catch (cancel: CancellationException) { throw cancel }
            catch (failure: Exception) {
                if (current()) mutableState.update { it.copy(nativeMetadataError =
                    failure.message ?: "作品资料暂未返回，请重试。") }
            } finally {
                if (detailInformationRequest === request) {
                    detailInformationJob = null
                    if (ownsPage()) {
                        mutableState.update { it.copy(detailInformationLoading = nativeMetadataAutoJob?.isActive == true) }
                        discussion.setWorkReferencePending(subjectId, false)
                        if (!current()) mutableState.update {
                            it.copy(nativeMetadataError = "资料线路或记录已变化，请重新读取。")
                        }
                    }
                }
            }
        }
        detailInformationJob = job
        job.start()
    }

    private fun supplementarySubject(detail: AnimeDetail): AnimeSubject? {
        val saved = library.state.value.entries[detail.subject.id]
        val manual = saved?.nativeMetadata
        if (manual != null) return detail.metadataSubject?.takeIf { it.id == manual.id } ?: manual
        return detail.metadataSubject.takeUnless { saved?.metadataAutoMatchDisabled == true }
    }

    private fun currentRelatedReference(): AnimeSubject? {
        val detail = mutableState.value.detail ?: return null
        return if ("native-source" in detail.subject.externalIds || detail.subject.canonicalDoubanId() != null)
            supplementarySubject(detail)
        else detail.subject.takeIf { it.canonicalBangumiId() != null }
    }

    private fun cancelDetailRelated() {
        detailRelatedRequest = null
        relatedJob?.cancel()
        relatedJob = null
    }

    internal fun retryDetailRelated() = loadDetailRelated(forceRefresh = true)

    internal fun canOpenDetailRelated(item: AnimeRelatedSubject): Boolean {
        val request = detailRelatedRequest ?: return false
        if (!foreground || !canReadDetailRelated(request.subjectId) || request.generation != detailGeneration ||
            request.referenceId != currentRelatedReference()?.id || item.subject.canonicalBangumiId() == null ||
            library.state.value.restoreEpoch != request.restoreEpoch || metadata.cacheGeneration != request.cacheGeneration ||
            runCatching { routing.sourceSnapshot(BANGUMI_PROVIDER, DownloadCategory.ANIME) }.getOrNull() != request.route)
            return false
        return item in mutableState.value.related.items && item in relatedEvidence[request.copy(generation = 0L)].orEmpty()
    }

    internal fun canReadDetailRelated(subjectId: String): Boolean =
        relatedSourceOpening == relatedSourceVisit && currentDetail(detailGeneration, subjectId) &&
            !mutableState.value.libraryReadUnavailable

    /** Optional work relationships have their own status and never gate episodes or playback. */
    private fun loadDetailRelated(forceRefresh: Boolean = false) {
        val subject = mutableState.value.detail?.subject ?: return
        if (!canReadDetailRelated(subject.id)) return
        val reference = currentRelatedReference()
        if (reference == null) {
            cancelDetailRelated()
            mutableState.update { it.copy(related = AnimeRelatedState()) }
            return
        }
        if (!catalogueVisible && !forceRefresh) return
        val previous = mutableState.value.related.takeIf { it.referenceId == reference.id }
            ?: AnimeRelatedState(referenceId = reference.id)
        val route = try { routing.sourceSnapshot(BANGUMI_PROVIDER, DownloadCategory.ANIME) }
        catch (failure: Exception) {
            cancelDetailRelated()
            mutableState.update { it.copy(related = previous.copy(loading = false,
                error = failure.message ?: "相关番剧暂未能读取，请重试。")) }
            return
        }
        val request = DetailRelatedRequest(subject.id, reference.id, detailGeneration,
            library.state.value.restoreEpoch, route, metadata.cacheGeneration)
        if (!forceRefresh && detailRelatedRequest == request &&
            (relatedJob?.isActive == true || previous.loaded || previous.error != null)) return
        cancelDetailRelated()
        detailRelatedRequest = request
        mutableState.update { it.copy(related = previous.copy(loading = true, error = null)) }
        relatedJob = scope.launch {
            fun ownsPage() = detailRelatedRequest === request &&
                currentDetail(request.generation, request.subjectId) &&
                library.state.value.restoreEpoch == request.restoreEpoch &&
                currentRelatedReference()?.id == request.referenceId
            fun current() = ownsPage() && metadata.cacheGeneration == request.cacheGeneration &&
                runCatching { routing.sourceSnapshot(BANGUMI_PROVIDER, DownloadCategory.ANIME) }.getOrNull() == request.route
            fun observed(items: List<AnimeRelatedSubject>) {
                val key = request.copy(generation = 0L)
                relatedEvidence.remove(key)
                relatedEvidence[key] = items
                while (relatedEvidence.size > 16) relatedEvidence.remove(relatedEvidence.keys.first())
            }
            try {
                val items = withTimeoutOrNull(12_000L) {
                    metadata.related(reference, request.route, forceRefresh) { cached ->
                        withContext(Dispatchers.Main.immediate) {
                            if (current()) {
                                observed(cached)
                                mutableState.update { it.copy(related = it.related.copy(items = cached, loaded = true)) }
                            }
                        }
                    }
                } ?: error("读取相关番剧超时，请重试。")
                if (current()) {
                    observed(items)
                    mutableState.update { it.copy(related = AnimeRelatedState(
                        referenceId = reference.id, items = items, loaded = true)) }
                }
            } catch (cancel: CancellationException) { throw cancel }
            catch (failure: Exception) {
                if (current()) mutableState.update { it.copy(related = it.related.copy(loading = false,
                    error = failure.message ?: "相关番剧暂未载入，请重试。")) }
            } finally {
                // A route/cache change revokes the response but must not leave an endless spinner.
                if (ownsPage() && mutableState.value.related.loading) mutableState.update {
                    it.copy(related = it.related.copy(loading = false, error = "关联资料已变化，请重新读取。"))
                }
                if (detailRelatedRequest === request) relatedJob = null
            }
        }
    }

    private fun refreshDetailDiscussion(detail: AnimeDetail, generation: Long) {
        if (detail.subject.canonicalDoubanId() != null || "native-source" in detail.subject.externalIds)
            refreshNativeDiscussion(detail.subject, supplementarySubject(detail), generation)
        else {
            discussion.open(detail.subject)
            loadDetailRelated()
            loadDetailScore(detail.subject, generation)
        }
    }

    private fun refreshNativeDiscussion(subject: AnimeSubject, reference: AnimeSubject?, generation: Long) {
        val owner = subject.id to reference
        if (nativeDiscussionOwner == owner) {
            if (discussion.state.value.subjectId != subject.id ||
                discussion.state.value.workContext?.referenceId != reference?.canonicalBangumiId()) {
                discussion.open(subject, reference)
                loadDetailRelated()
            }
            return
        }
        nativeDiscussionOwner = owner
        discussion.open(subject, reference)
        cancelDetailScores(keep = AnimeDiscoveryProvider.DOUBAN.takeIf { subject.canonicalDoubanId() != null })
        mutableState.update { it.copy(
            detailScores = it.detailScores.filter { score -> score.provider == AnimeDiscoveryProvider.DOUBAN },
            detailScoreChecks = it.detailScoreChecks.filterKeys { provider -> provider == AnimeDiscoveryProvider.DOUBAN }) }
        if (reference != null) {
            loadDetailScore(reference, generation, subject.id)
            // A newly verified full document already contains its rating. Do not
            // queue a duplicate ID lookup in front of its relation and comment reads.
            val exact = reference.takeIf { it.rating != null && it.description.isNotBlank() &&
                (nativeMetadataAutoJob?.isActive == true || detailInformationJob?.isActive == true) }
            startDetailRating(AnimeDiscoveryProvider.BANGUMI, reference, subject.id, generation, observed = exact)
        }
        loadDetailRelated()
    }

    internal fun searchNativeMetadata(subjectId: String, input: String) {
        val snapshot = mutableState.value
        val subject = snapshot.detail?.subject?.takeIf { it.id == subjectId &&
            ("native-source" in it.externalIds || it.canonicalDoubanId() != null) } ?: return
        if (snapshot.libraryReadUnavailable || snapshot.nativeMetadataSearch?.saving == true) return
        val query = input.trim().take(160)
        if (query.isEmpty()) return
        val generation = detailGeneration
        val owner = AnimeNativeMetadataSearch(subject.id, query, loading = true)
        cancelNativeMetadataResolution()
        cancelDetailInformation()
        nativeMetadataJob?.cancel()
        mutableState.update { it.copy(nativeMetadataSearch = owner) }
        nativeMetadataJob = scope.launch {
            val result = try {
                val candidates = metadata.search(query)
                val referenceId = subject.externalIds["bangumi"]?.toIntOrNull()?.takeIf { it > 0 && query == subject.title }
                val reference = if (referenceId == null || candidates.any { it.canonicalBangumiId() == referenceId }) null
                    else try { metadata.subjectByBangumiId(referenceId) }
                    catch (cancel: CancellationException) { throw cancel }
                    catch (_: Exception) { null }
                owner.copy(loading = false, candidates = (listOfNotNull(reference) + candidates)
                    .filter { it.canonicalBangumiId() != null }.distinctBy { it.id }
                    .sortedByDescending { it.canonicalBangumiId() == referenceId && referenceId != null })
            } catch (cancel: CancellationException) { throw cancel }
            catch (failure: Exception) { owner.copy(loading = false, error = failure.message ?: "Bangumi 资料查找失败。") }
            if (currentDetail(generation, subject.id) && mutableState.value.nativeMetadataSearch === owner) {
                mutableState.update { it.copy(nativeMetadataSearch = result) }
            }
        }
    }

    internal fun dismissNativeMetadataSearch(subjectId: String) {
        val search = mutableState.value.nativeMetadataSearch
        if (search?.subjectId != subjectId || search.saving) return
        nativeMetadataJob?.cancel()
        mutableState.update { it.copy(nativeMetadataSearch = null) }
        resolveNativeMetadata()
    }

    internal fun setNativeMetadata(subjectId: String, canonicalId: String?) {
        val snapshot = mutableState.value
        if (snapshot.syncing) { notice("请等本次追番核对完成后再修改资料关联。"); return }
        val subject = snapshot.detail?.subject?.takeIf { it.id == subjectId &&
            ("native-source" in it.externalIds || it.canonicalDoubanId() != null) } ?: return
        val search = snapshot.nativeMetadataSearch?.takeIf { it.subjectId == subjectId }
        if (snapshot.libraryReadUnavailable || search?.saving == true) return
        val reference = canonicalId?.let { id -> search?.candidates?.singleOrNull { it.id == id } ?: return }
        val previousDetail = snapshot.detail
        val oldReference = previousDetail?.metadataSubject
        val oldIds = oldReference?.externalIds.orEmpty()
        val oldNames = oldReference?.let(::animeCatalogueNames).orEmpty().toSet()
        val cleanSubject = if (subject.canonicalDoubanId() == null) subject else subject.copy(
            externalIds = subject.externalIds.filter { (key, value) -> key == "douban" || oldIds[key] != value },
            aliases = subject.aliases.filterNot { it in oldNames },
            originalTitle = subject.originalTitle.takeUnless { it in oldNames }.orEmpty())
        val retained = previousDetail?.takeIf { subject.canonicalDoubanId() != null }?.copy(
            subject = cleanSubject, metadataSubject = null,
            episodes = previousDetail.episodes.map { it.copy(metadataSubjectId = null, metadataEpisodeId = null) })
        val generation = detailGeneration
        val stored = library.state.value
        val owner = (search ?: AnimeNativeMetadataSearch(subject.id, subject.title)).copy(saving = true, error = null)
        cancelNativeMetadataResolution()
        cancelDetailInformation()
        nativeMetadataJob?.cancel()
        mutableState.update { it.copy(nativeMetadataSearch = owner) }
        nativeMetadataJob = scope.launch {
            fun current() = currentDetail(generation, subject.id) && library.state.value.restoreEpoch == stored.restoreEpoch
            try {
                library.edit(cleanSubject, expectedRevision = stored.entries[subject.id]?.revision ?: 0L) { entry ->
                    check(current()) { "作品或本地记录已变化，请重新打开资料关联。" }
                    entry.copy(nativeMetadata = reference,
                        catalogDetail = retained ?: entry.catalogDetail,
                        metadataAutoMatchDisabled = reference == null)
                }
                if (current()) {
                    mutableState.update { it.copy(nativeMetadataSearch = null, nativeMetadataError = null) }
                    resolveNativeMetadata()
                    if (subject.canonicalDoubanId() != null) {
                        openDetail(cleanSubject, resumeRequest?.takeIf { it.first == subject.id }?.second, visitedDetail = retained,
                            sourceCandidates = snapshot.groupSourceCandidates,
                            observedScores = snapshot.detailScores.filter { it.provider == AnimeDiscoveryProvider.DOUBAN })
                    }
                }
            } catch (cancel: CancellationException) { throw cancel }
            catch (failure: Exception) {
                if (current()) mutableState.update { it.copy(nativeMetadataSearch = owner.copy(saving = false,
                    error = failure.message ?: "资料关联未能保存，请重试。")) }
            }
        }
    }

    private fun currentRatingSubject(provider: AnimeDiscoveryProvider = AnimeDiscoveryProvider.BANGUMI): AnimeSubject? {
        val detail = mutableState.value.detail ?: return null
        val subject = detail.subject
        if (provider == AnimeDiscoveryProvider.DOUBAN) return subject.takeIf { it.canonicalDoubanId() != null }
        return (if ("native-source" in subject.externalIds || subject.canonicalDoubanId() != null)
            supplementarySubject(detail) else subject)
            ?.takeIf { it.canonicalBangumiId() != null }
    }

    private fun cancelDetailScores(keep: AnimeDiscoveryProvider? = null) {
        deferredDetailRatings.removeAll { it != keep }
        detailRatingJobs.keys.filter { it != keep }.forEach { detailRatingJobs.remove(it)?.cancel() }
        detailRatingRequests.keys.filter { it != keep }.forEach(detailRatingRequests::remove)
    }

    private fun loadDetailScore(subject: AnimeSubject, generation: Long, ownerId: String = subject.id) {
        startDetailRating(AnimeDiscoveryProvider.ANILIST, subject, ownerId, generation)
    }

    /** Explicit refresh stays in the current detail; each rating site fails independently. */
    internal fun refreshDetailScores(provider: AnimeDiscoveryProvider? = null) {
        val ownerId = mutableState.value.detail?.subject?.id ?: return
        (provider?.let { listOf(it) } ?: AnimeDiscoveryProvider.entries).forEach {
            currentRatingSubject(it)?.let { subject ->
                startDetailRating(it, subject, ownerId, detailGeneration, forceRefresh = true)
            }
        }
    }

    private fun startDetailRating(provider: AnimeDiscoveryProvider, subject: AnimeSubject, ownerId: String,
        generation: Long, forceRefresh: Boolean = false, observed: AnimeSubject? = null) {
        if (!currentDetail(generation, ownerId) ||
            (if (provider == AnimeDiscoveryProvider.DOUBAN) subject.canonicalDoubanId() == null
                else subject.canonicalBangumiId() == null)) return
        if (!forceRefresh && observed == null && !catalogueVisible) {
            deferredDetailRatings.add(provider)
            return
        }
        deferredDetailRatings.remove(provider)
        val routingId = when (provider) {
            AnimeDiscoveryProvider.BANGUMI -> dev.mangaflow.anime.sources.BANGUMI_PROVIDER
            AnimeDiscoveryProvider.ANILIST -> dev.mangaflow.anime.sources.ANILIST_PROVIDER
            AnimeDiscoveryProvider.DOUBAN -> DOUBAN_PROVIDER
        }
        val name = when (provider) {
            AnimeDiscoveryProvider.BANGUMI -> "Bangumi"
            AnimeDiscoveryProvider.ANILIST -> "AniList"
            AnimeDiscoveryProvider.DOUBAN -> "豆瓣"
        }
        val route = try { DownloadRoutingStore.activeSourceSnapshot(routingId, DownloadCategory.ANIME) }
        catch (failure: Exception) {
            detailRatingJobs.remove(provider)?.cancel()
            detailRatingRequests.remove(provider)
            mutableState.update { it.copy(detailScoreChecks = it.detailScoreChecks +
                (provider to AnimeScoreCheck(error = "$name：${failure.message ?: "评分网络线路不可用。"}"))) }
            return
        }
        val request = DetailRatingRequest(subject, ownerId, generation, route)
        if (!forceRefresh && detailRatingRequests[provider] == request) return
        detailRatingJobs.remove(provider)?.cancel()
        detailRatingRequests[provider] = request
        fun current() = detailRatingRequests[provider] === request && currentDetail(generation, ownerId) &&
            currentRatingSubject(provider)?.let { it.id == subject.id &&
                (provider == AnimeDiscoveryProvider.DOUBAN || it.externalIds == subject.externalIds) } == true &&
            runCatching { DownloadRoutingStore.activeSourceSnapshot(routingId, DownloadCategory.ANIME) }.getOrNull() == route
        mutableState.update { it.copy(detailScoreChecks = it.detailScoreChecks +
            (provider to AnimeScoreCheck(loading = true))) }
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                var message: String? = null
                val score = when (provider) {
                    AnimeDiscoveryProvider.DOUBAN -> {
                        val fresh = douban.detail(subject, forceRefresh)
                        fresh.rating?.takeIf { it.isFinite() && it > 0.0 && it <= 10.0 }
                            ?.let { AnimeSourceScore(provider, it, 10, fresh.ratingCount) }
                            .also { if (it == null) message = "豆瓣 暂无评分" }
                    }
                    AnimeDiscoveryProvider.BANGUMI -> {
                        val fresh = observed?.takeIf { it.id == subject.id && !forceRefresh } ?: withTimeoutOrNull(8_000L) {
                            metadata.subjectByBangumiId(requireNotNull(subject.canonicalBangumiId()), route)
                                ?: error("返回的作品资料与当前番剧不一致。")
                        } ?: error("等待读取评分超时。")
                        // A manually selected search row can be missing its synopsis. Reuse
                        // this exact-ID document for display without rewriting the saved choice.
                        if (current() && library.state.value.entries[ownerId]?.nativeMetadata?.id == fresh.id &&
                            fresh.description.isNotBlank()) mutableState.update { screen ->
                            screen.copy(detail = screen.detail?.copy(metadataSubject = fresh))
                        }
                        fresh.rating?.takeIf { it.isFinite() && it > 0.0 && it <= 10.0 }
                            ?.let { AnimeSourceScore(provider, it, 10, fresh.ratingCount) }
                            .also { if (it == null) message = "Bangumi 暂无评分" }
                    }
                    AnimeDiscoveryProvider.ANILIST -> {
                        val match = discussion.aniListRatingMatch(subject, forceRefresh)
                        match?.rating?.let { AnimeSourceScore(provider, it, 100, match.ratingCount) }
                            .also { if (it == null) message = if (match == null)
                                "AniList 未匹配到同一部番剧" else "AniList 暂无评分" }
                    }
                }
                if (current()) {
                    mutableState.value.detail?.let { detail ->
                        val accepted = ratings.accept(detail.subject, listOfNotNull(score),
                            mapOf(provider to AnimeScoreCheck(message = message)), supplementarySubject(detail))
                        if (accepted) mutableState.update { it.copy(
                            detailScores = it.detailScores.filterNot { value -> value.provider == provider } + listOfNotNull(score),
                            detailScoreChecks = it.detailScoreChecks + (provider to AnimeScoreCheck(message = message))) }
                        else ratings.currentSnapshot(detail.subject)?.let { confirmed ->
                            mutableState.update { it.copy(detailScores = confirmed.scores,
                                detailScoreChecks = confirmed.checks +
                                    (provider to (confirmed.checks[provider] ?: AnimeScoreCheck()).copy(loading = true))) }
                            val checked = ratings.recheck(detail.subject, provider) ?: confirmed
                            if (current()) mutableState.update {
                                it.copy(detailScores = checked.scores, detailScoreChecks = checked.checks)
                            }
                        }
                    }
                }
            } catch (cancel: CancellationException) { throw cancel }
            catch (failure: Exception) {
                if (current()) mutableState.update { it.copy(detailScoreChecks = it.detailScoreChecks +
                    (provider to AnimeScoreCheck(error = "$name：${failure.message ?: "评分读取失败，请重试。"}"))) }
            } finally {
                if (detailRatingRequests[provider] === request) detailRatingJobs.remove(provider)
            }
        }
        detailRatingJobs[provider] = job
        job.start()
    }

    fun closeDetail() = exitDetail(discardCheckpoint = false)

    private fun exitDetail(discardCheckpoint: Boolean) {
        retryNativeReference = null
        relatedSourceSnapshots.clear()
        relatedEvidence.clear()
        stopPlayback(discardCheckpoint)
        nativeDiscussionOwner = null
        nativeMetadataJob?.cancel()
        cancelNativeMetadataResolution()
        discussion.open(null)
        cancelPendingResume()
        ++detailGeneration
        cancelSourceAggregation()
        ++searchGeneration
        ++previewGeneration
        detailJob?.cancel()
        cancelDetailInformation()
        cancelDetailScores()
        boundCatalogJob?.cancel()
        cancelDetailRelated()
        sourceJob?.cancel()
        sourceSearchJobs.values.forEach { it.cancel() }
        sourceSearchJobs.clear()
        previewJob?.cancel()
        mutableState.update { it.copy(detail = null, detailLoading = false, detailError = null,
            detailInformationLoading = false,
            episodeProgress = refreshCatalogueLegacyOffsets(it, null), nativeMetadataSearch = null, nativeMetadataError = null,
            detailScores = emptyList(), detailScoreChecks = emptyMap(),
            groupSourceCandidates = emptyList(), associationChoices = emptyMap(),
            sourceSearchTerm = "", sourceResults = emptyList(), sourceCatalogs = emptyList(), episodeOptions = emptyMap(),
            previewCatalog = null, previewLoading = false, sourceError = null, preferredSourceId = null,
            sourceGroups = emptyMap(), sourceBindings = emptyList(), sourceCatalogErrors = emptyMap(),
            related = AnimeRelatedState(), detailFromCache = false) }
    }

    /** Persisted bindings keep their original IDs; only this online view drops retired matches. */
    private fun onlineBindings(stored: AnimeLibraryState, subjectId: String): List<AnimeSourceBinding> =
        stored.bindingsBySubject[subjectId].orEmpty().filterNot { isRetiredAnimeSource(it.catalog.sourceId) }

    fun refreshSource(sourceId: String) {
        val screen = mutableState.value
        val detail = screen.detail ?: return
        if (sourceId == detail.subject.externalIds["native-source"] && !screen.detailLoading &&
            screen.sourceBindings.none { it.catalog.sourceId == sourceId }) {
            retryCurrentDetail()
        } else startSourceAggregation(detail, force = true, onlySourceId = sourceId)
    }

    fun searchSources(query: String = mutableState.value.detail?.subject?.title.orEmpty()) {
        if (mutableState.value.detail == null) return
        val keyword = query.trim()
        if (keyword.isBlank()) return
        val sameQuery = keyword == mutableState.value.sourceSearchTerm
        if (!sameQuery) {
            ++searchGeneration
            sourceJob?.cancel()
            sourceSearchJobs.values.forEach { it.cancel() }
            sourceSearchJobs.clear()
        }
        val enabled = sources.providers
        val retained = if (sameQuery) mutableState.value.sourceResults.associateBy { it.providerId } else emptyMap()
        mutableState.update { it.copy(sourceError = null, sourceSearchTerm = keyword, sourceResults =
            enabled.map { source -> retained[source.id] ?: AnimeSourceResult(source.id, source.name) }) }
        val retrying = enabled.any { retained[it.id]?.error != null }
        enabled.forEach { source ->
            val row = retained[source.id]
            when {
                row?.error != null -> retrySourceSearch(source.id)
                !retrying || row == null || row.page == 0 -> requestSourceSearch(source.id, append = false)
                else -> Unit
            }
        }
    }

    fun retrySourceSearch(sourceId: String) {
        val row = mutableState.value.sourceResults.firstOrNull { it.providerId == sourceId } ?: return
        if (row.error == null) return
        val append = row.hasMore && row.page > 0 && row.failedPage == row.page + 1
        requestSourceSearch(sourceId, append = append, forceRefresh = true)
    }
    fun loadMoreSourceSearch(sourceId: String) = requestSourceSearch(sourceId, append = true)

    private fun requestSourceSearch(sourceId: String, append: Boolean, forceRefresh: Boolean = false) {
        val detail = mutableState.value.detail ?: return
        val provider = sources.provider(sourceId) ?: return
        val keyword = mutableState.value.sourceSearchTerm.ifBlank { detail.subject.title.trim() }
        if (keyword.isBlank()) return
        val existing = mutableState.value.sourceResults.firstOrNull { it.providerId == sourceId }
        val previous = existing ?: AnimeSourceResult(sourceId, provider.name)
        if (sourceSearchJobs[sourceId]?.isActive == true || append && (!previous.hasMore ||
                previous.page == Int.MAX_VALUE || previous.error != null && !forceRefresh)) return
        val page = if (append) previous.page + 1 else 1
        val owner = detailGeneration
        val generation = searchGeneration
        val epoch = library.state.value.restoreEpoch
        val request = ++sourceSearchSequence
        sourceSearchRequests[sourceId] = request
        sourceSearchJobs.remove(sourceId)?.cancel()
        if (mutableState.value.sourceSearchTerm.isBlank() || existing == null) mutableState.update {
            it.copy(sourceSearchTerm = keyword, sourceResults = if (existing == null) it.sourceResults + previous else it.sourceResults)
        }
        updateSourceResult(previous.copy(loading = !append, loadingMore = append, error = null, failedPage = null))
        val job = scope.launch(start = CoroutineStart.LAZY) {
            fun current() = generation == searchGeneration && sourceSearchRequests[sourceId] == request &&
                currentDetail(owner, detail.subject.id) && epoch == library.state.value.restoreEpoch
            try {
                val terms = if (append) listOf(previous.matchedTerm ?: keyword)
                    else withContext(Dispatchers.Default) { animeSearchTerms(keyword, detail.subject) }
                val target = detail.subject.takeIf { !append && terms.size > 1 &&
                    animeCatalogueNames(it).any { title -> animeWorkTitleKey(title) == animeWorkTitleKey(keyword) } }
                val (matchedTerm, results) = searchAnimeVariants(terms, target) { term, timeout ->
                    if (!current()) throw CancellationException("搜索目标已变化")
                    sources.search(provider, term, page, forceRefresh, timeout)
                }
                val items = results.distinctBy { it.id to it.url }
                check(items.all { it.sourceId == sourceId }) { "来源搜索返回了不同来源的条目。" }
                if (!current()) return@launch
                if (!append && items.isEmpty() && previous.items.isNotEmpty()) {
                    updateSourceResult(previous.copy(loading = false, loadingMore = false, failedPage = page,
                        error = "这次没有返回条目，已保留上次结果。"))
                    return@launch
                }
                val seen = if (append) previous.items.mapTo(hashSetOf()) { it.id to it.url } else emptySet()
                val added = if (append) items.filter { (it.id to it.url) !in seen } else items
                updateSourceResult(AnimeSourceResult(provider.id, provider.name,
                    items = if (append) previous.items + added else items, page = page,
                    matchedTerm = matchedTerm, overlappingPage = added.isEmpty() && items.isNotEmpty(),
                    hasMore = provider.supportsSearchPagination && page < Int.MAX_VALUE && items.isNotEmpty() &&
                        (added.isNotEmpty() || !previous.overlappingPage)))
            } catch (failure: Exception) {
                if (failure is CancellationException && !isActive) throw failure
                if (current()) updateSourceResult(previous.copy(loading = false, loadingMore = false, failedPage = page,
                    error = animeSearchFailure(failure)))
            }
        }
        sourceSearchJobs[sourceId] = job
        job.start()
    }

    private fun updateSourceResult(result: AnimeSourceResult) = mutableState.update {
        it.copy(sourceResults = it.sourceResults.map { old -> if (old.providerId == result.providerId) result else old })
    }

    fun previewSource(title: AnimeSourceTitle) {
        val subjectId = mutableState.value.detail?.subject?.id ?: return
        if (title.sourceRevision != null && title.sourceRevision != discoverySourceRevision(title.sourceId)) {
            dismissSourcePreview()
            mutableState.update { it.copy(sourceError = "来源已更新，请返回片源页重新选择这个条目。") }
            return
        }
        val owner = detailGeneration
        val generation = ++previewGeneration
        previewJob?.cancel()
        previewSourceId = title.sourceId
        previewSourceRevision = sourceRevision(title.sourceId)
        mutableState.update { it.copy(previewCatalog = it.previewCatalog?.takeIf { old -> old.title == title },
            previewLoading = true, sourceError = null) }
        previewJob = scope.launch {
            try {
                val provider = sources.provider(title.sourceId) ?: error("这个来源尚未安装。")
                val catalog = sources.catalog(provider, title)
                check(catalog.title.sourceId == title.sourceId && catalog.title.id == title.id && catalog.title.url == title.url) {
                    "来源返回了不同的作品目录，请重新搜索。"
                }
                if (generation == previewGeneration && currentDetail(owner, subjectId))
                    mutableState.update { it.copy(previewCatalog = retainPartialCatalog(it.previewCatalog, catalog), previewLoading = false) }
            } catch (cancel: CancellationException) { throw cancel }
            catch (failure: Exception) {
                if (generation == previewGeneration && currentDetail(owner, subjectId))
                    mutableState.update { it.copy(previewLoading = false, sourceError = failure.message ?: "来源目录未能读取。") }
            }
        }
    }

    /** An incomplete refresh cannot erase a previously observed exact native episode/line. */
    private fun retainPartialCatalog(previous: AnimeSourceCatalog?, current: AnimeSourceCatalog): AnimeSourceCatalog {
        if (current.notice == null || previous == null || previous.title.sourceId != current.title.sourceId ||
            previous.title.id != current.title.id || previous.title.url != current.title.url) return current
        // A provider may reuse its row ID in several mirrors. Only replace the row in its own group.
        val episodes = previous.episodes.groupBy { it.group to it.id } + current.episodes.groupBy { it.group to it.id }
        return current.copy(episodes = episodes.values.flatten())
    }

    fun dismissSourcePreview() {
        ++previewGeneration
        previewJob?.cancel()
        previewSourceId = null
        previewSourceRevision = null
        mutableState.update { it.copy(previewCatalog = null, previewLoading = false) }
    }

    fun bindPreviewSource() {
        val detail = mutableState.value.detail ?: return
        val catalog = mutableState.value.previewCatalog ?: return
        val nativeOrigin = detail.subject.externalIds["native-source"]
        if (nativeOrigin != null && (nativeOrigin == catalog.title.sourceId && sourceSubject(catalog.title).id != detail.subject.id ||
                nativeOrigin != catalog.title.sourceId && library.state.value.bindings.none {
                    it.subjectId == detail.subject.id && it.catalog.sourceId == nativeOrigin
                })) {
            notice("原作品目录尚未建立，或所选版本属于另一个目录。请打开该来源单独查看。")
            return
        }
        val expectedRevision = previewSourceRevision
        if (previewSourceId != catalog.title.sourceId || sources.provider(catalog.title.sourceId) == null ||
            expectedRevision != sourceRevision(catalog.title.sourceId)) {
            dismissSourcePreview()
            notice("来源已经变化，请重新读取条目后关联。")
            return
        }
        val owner = detailGeneration
        mutate {
            val groups = catalog.episodes.map { it.group }.distinct()
            library.edit(detail.subject, editBindings = { bindings ->
                check(sources.provider(catalog.title.sourceId) != null && expectedRevision == sourceRevision(catalog.title.sourceId)) {
                    "来源已经变化，请重新读取条目后关联。"
                }
                val previous = bindings.firstOrNull { it.catalog.sourceId == catalog.title.sourceId }
                bindings.filterNot { it.catalog.sourceId == catalog.title.sourceId } + AnimeSourceBinding(
                    detail.subject.id, catalog.title,
                    episodeMappings = previous?.takeIf { it.catalog.id == catalog.title.id && it.catalog.url == catalog.title.url }
                        ?.episodeMappings.orEmpty(),
                    preferred = previous?.preferred ?: bindings.isEmpty(),
                    preferredExplicitly = previous?.preferredExplicitly == true,
                    selectedGroup = previous?.takeIf { it.catalog.id == catalog.title.id && it.catalog.url == catalog.title.url }
                        ?.selectedGroup ?: groups.singleOrNull(), automatic = false)
            }, transform = { it.copy(excludedSourceIds = it.excludedSourceIds - catalog.title.sourceId) })
            if (currentDetail(owner, detail.subject.id)) {
                ++previewGeneration
                previewSourceId = null
                previewSourceRevision = null
                associationJobs.remove(catalog.title.sourceId)?.cancel()
                catalogRequests[catalog.title.sourceId] = ++catalogGeneration
                mutableState.update { it.copy(previewCatalog = null, previewLoading = false,
                    sourceCatalogErrors = it.sourceCatalogErrors - catalog.title.sourceId,
                    sourceCatalogs = it.sourceCatalogs.filterNot { old -> old.title.sourceId == catalog.title.sourceId } +
                        if (sources.provider(catalog.title.sourceId) != null && expectedRevision == sourceRevision(catalog.title.sourceId))
                            listOf(catalog) else emptyList()) }
                stageCatalogue(catalog)
                rebuildOptions()
                publishAssociation(catalog.title.sourceId, AnimeAssociationProgress(AnimeAssociationPhase.LINKED))
                if (expectedRevision != sourceRevision(catalog.title.sourceId)) refreshSource(catalog.title.sourceId)
            }
            notice("已关联这个来源，可以撤销。")
        }
    }

    fun unlinkSource(sourceId: String) {
        val detail = mutableState.value.detail ?: return
        val owner = detailGeneration
        if (detail.subject.externalIds["native-source"] == sourceId) {
            notice("这是该条目的原始来源，不能解除自身归属；可在来源设置中停用。")
            return
        }
        if (explicitPlaybackSource(detail.subject.id) == sourceId) changePlaybackSourcePreference(detail.subject, null)
        mutate {
            library.edit(detail.subject, editBindings = { bindings -> bindings.filterNot { it.catalog.sourceId == sourceId } },
                transform = { it.copy(excludedSourceIds = it.excludedSourceIds + sourceId) })
            if (currentDetail(owner, detail.subject.id)) {
                associationJobs.remove(sourceId)?.cancel()
                publishAssociation(sourceId, AnimeAssociationProgress(AnimeAssociationPhase.EXCLUDED, "已解除关联，不会自动重新关联。"))
                catalogRequests[sourceId] = ++catalogGeneration
                mutableState.update { it.copy(
                    sourceCatalogs = it.sourceCatalogs.filterNot { catalog -> catalog.title.sourceId == sourceId },
                    sourceCatalogErrors = it.sourceCatalogErrors - sourceId,
                ) }
                rebuildOptions()
            }
            notice("已解除关联，观看记录保留。")
        }
    }

    internal fun setPreferredSource(sourceId: String, subjectId: String, visit: Pair<Long, Long>) {
        val detail = sourceChoiceDetail(subjectId, visit) ?: return
        if (library.state.value.bindings.none { it.subjectId == subjectId && it.catalog.sourceId == sourceId }) {
            notice("请先关联这个来源。")
            return
        }
        changePlaybackSourcePreference(detail.subject, sourceId)
        notice("本剧已固定为${playbackSourceName(sourceId)}，后续选集沿用。")
    }

    internal fun useAutomaticPlaybackSource(subjectId: String, visit: Pair<Long, Long>): Boolean {
        val detail = sourceChoiceDetail(subjectId, visit) ?: return false
        if (explicitPlaybackSource(subjectId) != null) {
            changePlaybackSourcePreference(detail.subject, null)
            notice("本剧已恢复自动选源。")
        }
        return true
    }

    private fun sourceChoiceDetail(subjectId: String, visit: Pair<Long, Long>): AnimeDetail? =
        mutableState.value.detail?.takeIf { foreground && relatedSourceVisit == visit && it.subject.id == subjectId }

    private fun playbackSourceName(sourceId: String): String = sources.provider(sourceId)?.name ?: sourceId

    private fun changePlaybackSourcePreference(subject: AnimeSubject, sourceId: String?) {
        val currentSource = explicitPlaybackSource(subject.id)
        val savedSource = library.state.value.entries[subject.id]?.preferredPlaybackSourceId
        if (currentSource == sourceId && savedSource == sourceId && subject.id !in pendingPlaybackSourcePreferences) return
        // Episode selection and end-of-stream can arrive while the library writes.
        val preference = PlaybackSourcePreference(sourceId, library.state.value.restoreEpoch)
        pendingPlaybackSourcePreferences[subject.id] = preference
        if (currentSource != sourceId && mutableState.value.detail?.subject?.id == subject.id) {
            cancelPlaybackResolution()
            clearPreparation()
            active?.takeIf { it.detail.subject.id == subject.id }?.let {
                it.nextPreparationNotBefore = 0L
                it.standbyAddressScheduled = false
            }
            mutableState.update { it.copy(preferredSourceId = sourceId, playbackRecoveryStopReason = null) }
        }
        fun ownsPreference() = pendingPlaybackSourcePreferences[subject.id] === preference &&
            preference.restoreEpoch == library.state.value.restoreEpoch
        scope.launch {
            try {
                library.awaitReady()
                if (!ownsPreference()) return@launch
                val savedSubject = library.state.value.entries[subject.id]?.subject ?: subject
                library.edit(savedSubject, rememberUndo = false, editBindings = { bindings ->
                    if (!ownsPreference()) throw CancellationException()
                    bindings.map { binding ->
                        val pinned = sourceId == binding.catalog.sourceId
                        binding.copy(preferred = pinned || (sourceId == null && binding.preferred && !binding.preferredExplicitly),
                            preferredExplicitly = pinned)
                    }
                }) { it.copy(preferredPlaybackSourceId = sourceId) }
                if (ownsPreference()) pendingPlaybackSourcePreferences.remove(subject.id)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                if (ownsPreference() && mutableState.value.detail?.subject?.id == subject.id)
                    notice("选源已在本次运行中生效，本机记录暂未保存。")
            }
        }
    }

    fun selectSourceGroup(sourceId: String, group: String) {
        val detail = mutableState.value.detail ?: return
        val catalog = mutableState.value.sourceCatalogs.firstOrNull { it.title.sourceId == sourceId } ?: return
        if (catalog.episodes.none { it.group == group }) return
        mutate {
            library.edit(detail.subject, editBindings = { bindings -> bindings.map { binding ->
                if (binding.catalog.sourceId != sourceId) binding else {
                    check(binding.catalog.id == catalog.title.id && binding.catalog.url == catalog.title.url) {
                        "来源关联已经变化，请重新选择季与线路。"
                    }
                    binding.copy(selectedGroup = group, automatic = false,
                        episodeMappings = mappingsForGroup(binding, catalog, group))
                }
            } })
            notice("已选择季与线路；同组唯一对应的集数可直接播放。")
        }
    }

    fun mapEpisode(episodeId: String, sourceId: String, sourceEpisodeId: String) {
        val catalog = mutableState.value.sourceCatalogs.singleOrNull { it.title.sourceId == sourceId } ?: return
        val row = catalog.episodes.singleOrNull { it.id == sourceEpisodeId } ?: return
        mapEpisode(episodeId, sourceId, row)
    }

    private fun mappingsForGroup(binding: AnimeSourceBinding, catalog: AnimeSourceCatalog, group: String): Map<String, String> {
        val members = catalog.episodes.filter { it.group == group }.groupingBy { it.id }.eachCount()
        val otherIds = if (binding.selectedGroup == group) emptySet() else
            catalog.episodes.filter { it.group != group }.mapTo(hashSetOf()) { it.id }
        return binding.episodeMappings.filterValues { members[it] == 1 && it !in otherIds }
    }

    internal fun mapEpisode(episodeId: String, sourceId: String, episode: AnimeSourceEpisode,
        onReady: ((AnimeEpisodeOption) -> Unit)? = null) {
        val detail = mutableState.value.detail ?: return
        if (detail.episodes.none { it.id == episodeId }) return
        val catalog = mutableState.value.sourceCatalogs.singleOrNull { it.title.sourceId == sourceId } ?: return
        fun ownsRow(live: AnimeSourceCatalog) = live.episodes.singleOrNull {
            it.group == episode.group && it.id == episode.id
        } == episode
        if (!ownsRow(catalog)) return
        val owner = detailGeneration
        val epoch = library.state.value.restoreEpoch
        val revision = discoverySourceRevision(sourceId)
        val route = playbackHistoryRoute(sourceId)
        mutate {
            library.edit(detail.subject, editBindings = { bindings -> bindings.map { binding ->
                if (binding.catalog.sourceId != sourceId) binding else {
                    val live = mutableState.value.sourceCatalogs.singleOrNull { it.title.sourceId == sourceId }
                    check(currentDetail(owner, detail.subject.id) && epoch == library.state.value.restoreEpoch &&
                        revision == discoverySourceRevision(sourceId) && route == playbackHistoryRoute(sourceId) &&
                        mutableState.value.detail?.episodes?.any { it.id == episodeId } == true &&
                        binding.catalog.id == catalog.title.id && binding.catalog.url == catalog.title.url &&
                        live != null && live.title.id == catalog.title.id && live.title.url == catalog.title.url && ownsRow(live)) {
                        "来源关联已经变化，请重新核对这一集。"
                    }
                    binding.copy(selectedGroup = episode.group, automatic = false,
                        episodeMappings = mappingsForGroup(binding, live, episode.group) + (episodeId to episode.id))
                }
            } })
            if (onReady == null) {
                notice("已记住本集对应关系，可以撤销。")
            } else if (currentDetail(owner, detail.subject.id)) {
                rebuildOptions()
                val ready = state.first { !currentDetail(owner, detail.subject.id) || !it.episodeOptionsLoading ||
                    it.episodeOptions[episodeId].orEmpty().any { line -> line.sourceId == sourceId && line.episode == episode } }
                if (currentDetail(owner, detail.subject.id)) {
                    val line = confirmedPlaybackLines(episodeId, ready).firstOrNull { it.sourceId == sourceId && it.episode == episode }
                    if (line != null) onReady(line) else notice("目录已更新，请重新选择来源剧集。")
                }
            }
        }
    }

    internal data class EpisodeRangeEndpoint(val number: Int, val caption: String)

    internal data class EpisodeRangeReview(
        val detail: AnimeDetail, val storedSubject: AnimeSubject,
        val origin: AnimeSourceBinding, val binding: AnimeSourceBinding,
        val originCatalog: AnimeSourceCatalog, val catalog: AnimeSourceCatalog,
        val detailOwner: Long, val restoreEpoch: Long, val entryRevision: Long,
        val originRequest: Long?, val catalogRequest: Long?,
        val originRoute: DownloadRouteSnapshot, val route: DownloadRouteSnapshot,
        val mappings: Map<String, String>, val first: EpisodeRangeEndpoint, val last: EpisodeRangeEndpoint,
    )

    private fun rangeEpisodeCaption(row: AnimeSourceEpisode): String =
        row.title.trim().replaceFirst(RANGE_NUMBER_PREFIX, "").trimStart { it.isWhitespace() || it in ":：·-" }

    /** A manual offset review for two observed, already linked catalogues. Never infers a new work identity. */
    internal fun reviewEpisodeRange(detail: AnimeDetail, binding: AnimeSourceBinding,
        catalog: AnimeSourceCatalog): EpisodeRangeReview? {
        val live = mutableState.value
        if (live.detail != detail || live.playbackTarget != null || live.resolving || resumeRequest != null) return null
        val subject = detail.subject
        val localSource = subject.externalIds["native-source"] ?: return null
        val source = binding.catalog.sourceId
        val selectedGroup = binding.selectedGroup ?: return null
        if (source == localSource || binding.subjectId != subject.id) return null
        val stored = library.loadedReadableSnapshot() ?: return null
        val entry = stored.entries[subject.id] ?: return null
        if (entry.subject.id != subject.id || source in entry.excludedSourceIds || localSource in entry.excludedSourceIds) return null
        val bindings = stored.bindings.filter { it.subjectId == subject.id }
        if (bindings.singleOrNull { it.catalog.sourceId == source } != binding) return null
        val origin = bindings.singleOrNull { it.catalog.sourceId == localSource } ?: return null
        val originGroup = origin.selectedGroup ?: return null
        if (sourceSubject(origin.catalog).id != subject.id) return null

        fun catalogFor(held: AnimeSourceBinding) = live.sourceCatalogs.singleOrNull { current ->
            current.title.sourceId == held.catalog.sourceId && current.title.id == held.catalog.id &&
                current.title.url == held.catalog.url && current.notice == null
        }
        if (catalogFor(binding) != catalog) return null
        val originCatalog = catalogFor(origin) ?: return null
        val originTitle = originCatalog.title
        val sourceTitle = catalog.title
        if (!sameObservedAnimeSeason(originTitle.title, sourceTitle.title) ||
            originTitle.year != null && sourceTitle.year != null && originTitle.year != sourceTitle.year ||
            conflictingAnimeIds(animeAuthoritativeIds(originTitle.externalIds), animeAuthoritativeIds(sourceTitle.externalIds)) ||
            animeWorkTitlesConflict(listOf(originTitle.title), listOf(sourceTitle.title))) return null

        fun settledRoute(observed: AnimeSourceCatalog): DownloadRouteSnapshot? {
            val id = observed.title.sourceId
            val revision = discoverySourceRevision(id) ?: return null
            val route = playbackHistoryRoute(id) ?: return null
            val signature = associationSignatures[id] ?: return null
            if (observed.title.sourceRevision != revision || live.sourceAggregation[id]?.phase != AnimeAssociationPhase.LINKED ||
                id in live.sourceCatalogErrors || signature.subjectId != subject.id ||
                signature.revision != revision || signature.route != route) return null
            return route
        }
        val originRoute = settledRoute(originCatalog) ?: return null
        val route = settledRoute(catalog) ?: return null
        val count = detail.episodes.size
        if (count !in 3..100 || originTitle.episodeCount?.let { it != count } == true ||
            sourceTitle.episodeCount?.let { it != count } == true) return null

        fun completeRows(observed: AnimeSourceCatalog, group: String): List<AnimeSourceEpisode>? {
            val rows = observed.episodes.asSequence().filter { it.group == group }.take(count + 1).toList()
            if (rows.size != count || rows.any { row ->
                    val caption = rangeEpisodeCaption(row)
                    row.kind != AnimeEpisodeKind.MAIN || sourceEpisodeKind(caption) != AnimeEpisodeKind.MAIN ||
                        RANGE_NON_REGULAR_CAPTION.containsMatchIn(normalizeNfkc(caption)) || row.id.isBlank() ||
                        row.url.isBlank() || row.number?.let { it > 0 && it == it.toInt().toDouble() } != true
                } ||
                rows.map { it.id }.distinct().size != count || rows.map { it.edition }.distinct().size != 1) return null
            return rows.sortedBy { it.number }
        }

        val local = completeRows(originCatalog, originGroup) ?: return null
        val remote = completeRows(catalog, selectedGroup) ?: return null
        val current = detail.episodes.sortedBy { it.number }
        val start = requireNotNull(remote.first().number)
        if (start <= count || current.indices.any { index ->
                val canonical = current[index]
                val localNumber = index + 1.0
                canonical.kind != AnimeEpisodeKind.MAIN || canonical.subjectId != subject.id ||
                    canonical.number != localNumber || local[index].number != localNumber ||
                    canonical.id != nativeEpisodeId(subject, local[index]) || remote[index].number != start + index
            }) return null
        val pairs = current.indices.associate { current[it].id to remote[it].id }
        val remoteIds = pairs.values.toSet()
        if (binding.episodeMappings.any { (localId, remoteId) ->
                (localId in pairs || remoteId in remoteIds) && pairs[localId] != remoteId
            } || pairs.all { (localId, remoteId) -> binding.episodeMappings[localId] == remoteId }) return null

        fun endpoint(row: AnimeSourceEpisode) = EpisodeRangeEndpoint(requireNotNull(row.number).toInt(), rangeEpisodeCaption(row))
        return EpisodeRangeReview(detail, entry.subject, origin, binding, originCatalog, catalog, detailGeneration,
            stored.restoreEpoch, entry.revision, catalogRequests[localSource], catalogRequests[source],
            originRoute, route, pairs, endpoint(remote.first()), endpoint(remote.last()))
    }

    internal fun applyEpisodeRange(review: EpisodeRangeReview) {
        mutate {
            library.edit(review.storedSubject, expectedRevision = review.entryRevision, editBindings = { bindings ->
                check(reviewEpisodeRange(review.detail, review.binding, review.catalog) == review) {
                    "作品、线路或集数已变化，没有应用任何对应；请重新核对。"
                }
                bindings.map { bound ->
                    if (bound != review.binding) bound
                    else bound.copy(automatic = false, episodeMappings = bound.episodeMappings + review.mappings)
                }
            })
            notice("已保存这条线路的 ${review.mappings.size} 集对应，可撤销。没有开始播放。")
        }
    }

    private fun rebuildOptions() {
        val snapshot = mutableState.value
        val baseline = snapshot.detail ?: return
        val stored = library.state.value
        val bindings = onlineBindings(stored, baseline.subject.id)
        val names = bindings.mapNotNull { binding -> sources.provider(binding.catalog.sourceId)?.let {
            it.id to it.name
        } }.toMap()
        val sourceOwners = names.keys.associateWith { discoverySourceRevision(it) to playbackHistoryRoute(it) }
        val input = EpisodeOptionsInput(baseline, bindings, snapshot.sourceCatalogs, names, sourceOwners)
        val owner = detailGeneration
        val epoch = stored.restoreEpoch
        if (input == episodeOptionsInput && episodeOptionsJob?.isActive == true) return
        if (input == appliedEpisodeOptions) {
            finishOptionsRebuild(baseline)
            return
        }
        val request = ++episodeOptionsGeneration
        episodeOptionsJob?.cancel()
        val previous = episodeOptionsInput
        episodeOptionsInput = input
        appliedEpisodeOptions = null
        // Keep both the previous full projection and any early episode result only
        // where the current inputs still own those lines.
        val unchangedSources = if (previous == null || !sameEpisodeMappingDetail(previous.detail, baseline)) emptySet() else bindings.mapNotNull { binding ->
            val id = binding.catalog.sourceId
            val priorBinding = previous.bindings.firstOrNull { it.catalog.sourceId == id }
            id.takeIf { id in names && previous.sourceOwners[id] == sourceOwners[id] &&
                priorBinding?.copy(preferred = binding.preferred, preferredExplicitly = binding.preferredExplicitly) == binding &&
                previous.catalogs.firstOrNull { it.title.sourceId == id } ==
                    input.catalogs.firstOrNull { it.title.sourceId == id } }
        }.toSet()
        val preferred = explicitPlaybackSource(baseline.subject.id)
            ?: bindings.firstOrNull { it.preferred && !it.preferredExplicitly }?.catalog?.sourceId
        mutableState.update { state -> state.copy(
            episodeOptions = when {
                unchangedSources.isEmpty() -> emptyMap()
                previous != null && unchangedSources.containsAll(previous.sourceNames.keys) -> state.episodeOptions
                else -> state.episodeOptions.mapValues { (_, options) -> options.filter { it.sourceId in unchangedSources } }
            },
            episodeOptionsLoading = true, preferredSourceId = preferred, sourceBindings = bindings,
            sourceGroups = bindings.mapNotNull { binding -> binding.selectedGroup?.let { binding.catalog.sourceId to it } }.toMap(),
            sourceCatalogErrors = state.sourceCatalogErrors.filterKeys { id -> bindings.any { it.catalog.sourceId == id } },
        ) }
        fun ownsProjection() = request == episodeOptionsGeneration && currentDetail(owner, baseline.subject.id) &&
            library.state.value.restoreEpoch == epoch
        fun inputsCurrent() = mutableState.value.detail == baseline && mutableState.value.sourceCatalogs == input.catalogs &&
            onlineBindings(library.state.value, baseline.subject.id) == bindings &&
            sourceOwners.all { (id, ownership) -> sources.provider(id) != null &&
                ownership == (discoverySourceRevision(id) to playbackHistoryRoute(id)) }
        val job = scope.launch(start = CoroutineStart.LAZY) {
            // Binding persistence and its catalogue receipt can arrive in the same UI turn.
            yield()
            try {
                val focusIds = listOfNotNull(mutableState.value.playbackTarget?.episode?.id, pendingResumeEpisode(baseline)?.id,
                    associationEpisodeId, continuationEpisode(baseline.subject.id)?.id)
                val (detail, options, members) = withContext(Dispatchers.Default) {
                    val nativeSource = baseline.subject.externalIds["native-source"]
                    val nativeBinding = bindings.firstOrNull { it.catalog.sourceId == nativeSource }
                    val nativeCatalog = input.catalogs.firstOrNull { it.title.sourceId == nativeSource }
                    val detail = if (nativeBinding?.selectedGroup != null && nativeCatalog != null)
                        nativeDetail(baseline.subject, nativeCatalog, nativeBinding.selectedGroup, baseline.metadataSubject) else baseline
                    val matchers = bindings.mapNotNull { binding ->
                        val catalog = input.catalogs.firstOrNull { it.title.sourceId == binding.catalog.sourceId &&
                            it.title.id == binding.catalog.id && it.title.url == binding.catalog.url } ?: return@mapNotNull null
                        if (binding.catalog.sourceId !in names || binding.automatic && nativeSource != binding.catalog.sourceId &&
                            !autoPlaySubjectCandidate(detail.subject, catalog.title)) return@mapNotNull null
                        binding.catalog.sourceId to (catalog to AnimeEpisodeMatcher(detail, catalog))
                    }.toMap()
                    val sourceEpisodeIndexes = mutableMapOf<Pair<String, String>, Map<String, List<AnimeSourceEpisode>>>()
                    val nativeEpisodeIndexes = mutableMapOf<String, Map<String, List<AnimeSourceEpisode>>>()
                    fun rowsById(sourceId: String, group: String, matcher: AnimeEpisodeMatcher) =
                        sourceEpisodeIndexes.getOrPut(sourceId to group) { matcher.groupedEpisodes[group].orEmpty().groupBy { it.id } }
                    fun optionsFor(canonical: AnimeEpisode): List<AnimeEpisodeOption> =
                        bindings.flatMap bindingLoop@ { binding ->
                            val sourceId = binding.catalog.sourceId
                            val (catalog, matcher) = matchers[sourceId] ?: return@bindingLoop emptyList()
                            val automaticGroups = matcher.groups(canonical, binding.selectedGroup)
                            fun mappingStillMatches(episode: AnimeSourceEpisode): Boolean =
                                detail.subject.canonicalDoubanId() == null || !binding.automatic || matcher.matches(canonical, episode)
                            val mappedGroup = binding.selectedGroup?.let { selected ->
                                binding.episodeMappings[canonical.id]?.let { id ->
                                    rowsById(sourceId, selected, matcher)[id]?.singleOrNull(::mappingStillMatches)?.group
                                }
                            }
                            val groups = when {
                                mappedGroup != null -> if (binding.automatic && mappedGroup in automaticGroups)
                                    automaticGroups else listOf(mappedGroup)
                                binding.selectedGroup == null -> automaticGroups
                                !binding.automatic -> listOf(binding.selectedGroup)
                                nativeSource == binding.catalog.sourceId -> {
                                    if (automaticGroups.size > 1 && binding.selectedGroup in automaticGroups) automaticGroups
                                    else listOf(binding.selectedGroup)
                                }
                                else -> automaticGroups
                            }
                            val offered = groups.flatMap { group ->
                                val intrinsic = nativeSource == sourceId
                                val explicitId = if (intrinsic) canonical.id else binding.episodeMappings[canonical.id]
                                val explicit = explicitId?.let { id ->
                                    val byId = if (intrinsic) nativeEpisodeIndexes.getOrPut(group) {
                                        matcher.groupedEpisodes[group].orEmpty().groupBy { episode ->
                                            nativeEpisodeId(detail.subject, episode)
                                        }
                                    } else rowsById(sourceId, group, matcher)
                                    byId[id]?.filter { intrinsic || mappingStillMatches(it) }?.singleOrNull()
                                }
                                val matches = explicit?.let(::listOf) ?: if ((intrinsic && groups.size == 1) ||
                                    !canonical.number.isFinite()) emptyList() else matcher.matchingEpisodes(canonical, group)
                                matches.map { episode -> AnimeEpisodeOption(binding.catalog.sourceId,
                                    names.getValue(binding.catalog.sourceId), binding.catalog, episode,
                                    confirmed = explicit != null || matches.size == 1) }
                            }
                            // With no pinned group the matcher already offered every proven mirror.
                            // For a pin, add each equivalent group at most once for this episode.
                            if (binding.selectedGroup == null || !matcher.canExpandEquivalentRoutes())
                                return@bindingLoop offered.distinctBy(::optionKey)
                            val included = offered.filter { it.confirmed }.mapTo(hashSetOf()) { it.episode.group }
                            val expanded = offered.toMutableList()
                            for (base in offered) {
                                if (!base.confirmed || !matcher.matches(canonical, base.episode)) continue
                                val equivalent = matcher.groups(canonical, base.episode.group)
                                if (base.episode.group !in equivalent) continue
                                for (group in equivalent) {
                                    if (group in included) continue
                                    val row = matcher.matchingEpisodes(canonical, group).singleOrNull() ?: continue
                                    included += group
                                    expanded += base.copy(episode = row)
                                }
                            }
                            expanded.distinctBy(::optionKey)
                        }.sortedWith(compareByDescending<AnimeEpisodeOption> { it.sourceId == preferred }.thenBy { it.sourceName })
                    val options = LinkedHashMap<String, List<AnimeEpisodeOption>>(detail.episodes.size)
                    val focusOptions = mutableMapOf<String, List<AnimeEpisodeOption>>()
                    suspend fun publishFocus(episode: AnimeEpisode) {
                        val lines = options[episode.id] ?: focusOptions.getOrPut(episode.id) { optionsFor(episode) }
                        if (detail != baseline || lines.none { it.confirmed }) return
                        withContext(Dispatchers.Main.immediate) expose@ {
                            if (!ownsProjection() || !inputsCurrent()) return@expose
                            val state = mutableState.value
                            if (state.episodeOptions[episode.id] == lines) return@expose
                            mutableState.update { it.copy(
                                episodeOptions = it.episodeOptions + (episode.id to lines),
                                detailFirstConfirmedLineMs = it.detailFirstConfirmedLineMs ?: detailOpenElapsed(),
                            ) }
                            if (ownsProjection()) {
                                resumeAfterOptions(detail, readyEpisodeId = episode.id)
                                prepareDetailOpeningAddresses()
                            }
                        }
                    }
                    val focused = focusIds.firstNotNullOfOrNull { id -> detail.episodes.firstOrNull { it.id == id } }
                    if (focused != null) publishFocus(focused)
                    var lastFocus = focused?.id
                    for (canonical in detail.episodes) {
                        currentCoroutineContext().ensureActive()
                        // A tap can arrive halfway through a long catalogue. Publish that episode
                        // with these same source matchers instead of waiting behind the remaining rows.
                        val target = mutableState.value.playbackTarget?.episode?.id
                        if (target != null && target != lastFocus) {
                            lastFocus = target
                            detail.episodes.firstOrNull { it.id == target }?.let { publishFocus(it) }
                        }
                        options[canonical.id] = focusOptions.remove(canonical.id) ?: optionsFor(canonical)
                    }
                    Triple(detail, options, input.catalogs.associate { catalog ->
                        catalog.title.sourceId to (catalog to catalog.episodes.toSet())
                    })
                }
                if (!ownsProjection()) return@launch
                if (!inputsCurrent()) {
                    rebuildOptions()
                    return@launch
                }
                val applied = input.copy(detail = detail)
                episodeOptionsInput = applied
                appliedEpisodeOptions = applied
                projectedEpisodeMembers = members
                mutableState.update { it.copy(detail = detail, episodeOptions = options, episodeOptionsLoading = false,
                    detailFirstConfirmedLineMs = it.detailFirstConfirmedLineMs ?: detailOpenElapsed()?.takeIf {
                        options.values.any { lines -> lines.any { line -> line.confirmed } }
                    },
                    episodeProgress = projectEpisodeProgress(library.state.value, detail),
                    sourceDanmakuAvailable = active?.let(::hasSourceDanmaku) == true) }
                finishOptionsRebuild(detail)
                resolveNativeMetadata()
            } catch (cancel: CancellationException) { throw cancel }
            catch (failure: Exception) {
                if (request == episodeOptionsGeneration && currentDetail(owner, baseline.subject.id) &&
                    library.state.value.restoreEpoch == epoch) mutableState.update {
                    it.copy(episodeOptionsLoading = false,
                        sourceError = failure.message ?: "剧集对应未能完成，已保留可用线路，请重试。")
                }
            }
        }
        episodeOptionsJob = job
        job.start()
    }

    private fun sameEpisodeMappingDetail(left: AnimeDetail, right: AnimeDetail): Boolean {
        fun identity(subject: AnimeSubject) = subject.copy(coverUrl = "", description = "", tags = emptyList(),
            airWeekday = null, rating = null, rank = null, ratingCount = null)
        val sameEpisodes = sameAssociationEpisodes(left.episodes, right.episodes)
        val nativeWorkMetadataOnly = "native-source" in left.subject.externalIds &&
            "native-source" in right.subject.externalIds && (left.episodes + right.episodes).none {
                it.metadataSubjectId != null || it.metadataEpisodeId != null || it.numberInSubject != null
            }
        return identity(left.subject) == identity(right.subject) && sameEpisodes &&
            (nativeWorkMetadataOnly || left.metadataSubject?.let { it.id to it.canonicalBangumiId() } ==
                right.metadataSubject?.let { it.id to it.canonicalBangumiId() })
    }

    /** Subtitles can now identify a specific row. Air-date and runtime refreshes cannot change that proof. */
    private fun sameAssociationEpisodes(first: List<AnimeEpisode>, second: List<AnimeEpisode>): Boolean =
        first === second || first.size == second.size && first.indices.all { index ->
            val before = first[index]
            val after = second[index]
            before == after || before.copy(durationMs = after.durationMs, airDate = after.airDate) == after
        }

    private fun finishOptionsRebuild(detail: AnimeDetail) {
        scheduleCatalogBootstrap()
        invalidatePreparation()
        active?.takeIf { it.failedNextAddresses.size == 1 }?.nextPreparationNotBefore = 0L
        resumeAfterOptions(detail)
        finishPendingResumeIfIdle()
        prepareDetailOpeningAddresses()
    }

    private fun detailOpenElapsed(): Long? =
        detailOpenedAt?.let { (monotonicTimeMillis() - it).coerceAtLeast(0L) }

    private fun activeResumeRequest(subjectId: String): Pair<String, String>? = resumeRequest?.takeIf {
        it.first == subjectId && library.state.value.restoreEpoch == resumeCheckRestoreEpoch
    }

    private fun pendingResumeEpisode(detail: AnimeDetail): AnimeEpisode? {
        val request = activeResumeRequest(detail.subject.id) ?: return null
        val saved = detail.episodes.singleOrNull { it.id == request.second && it.subjectId == request.first }
            ?: library.progressFor(request.first, request.second)?.let { episodeForCheckpoint(detail, it) } ?: return null
        if (!resumeAfterCompleted) return saved
        val group = detail.episodes.filter { it.subjectId == request.first && it.kind == saved.kind }
        return group.getOrNull(group.indexOfFirst { it.id == saved.id } + 1)
            ?: saved.takeUnless { mutableState.value.detailLoading }
    }

    private fun resumeAfterOptions(detail: AnimeDetail, readyEpisodeId: String? = null) {
        val target = pendingResumeEpisode(detail) ?: return
        if (readyEpisodeId != null && target.id != readyEpisodeId ||
            episodeAvailability(target.id) == AnimeEpisodeAvailability.UPCOMING) return
        val exactSavedPosition = !resumeAfterCompleted
        val checkpoint = resumeRequest?.takeIf { exactSavedPosition && it.second != target.id }
            ?.let { library.progressFor(it.first, it.second) }
        cancelPendingResume()
        playEpisode(target.id, exactSavedPosition = exactSavedPosition, resumeCheckpoint = checkpoint)
    }

    private fun finishPendingResumeIfIdle() {
        val screen = mutableState.value
        val detail = screen.detail ?: return
        if (activeResumeRequest(detail.subject.id) == null || screen.detailLoading || screen.sourceAggregationRunning ||
            screen.episodeOptionsLoading || catalogueJob?.isActive == true) return
        val target = pendingResumeEpisode(detail)
        when {
            target == null -> {
                cancelPendingResume()
                notice("当前目录没有找到上次观看的剧集，原进度已保留。")
            }
            episodeAvailability(target.id) == AnimeEpisodeAvailability.UPCOMING -> cancelPendingResume()
            else -> resumeAfterOptions(detail)
        }
    }

    private fun hasExactSavedPosition(episode: AnimeEpisode): Boolean =
        playbackIntent?.let { it.subjectId == episode.subjectId && it.episodeId == episode.id && it.exactSavedPosition } == true ||
            mutableState.value.playbackTarget?.let {
                it.episode.subjectId == episode.subjectId && it.episode.id == episode.id && it.exactSavedPosition
            } == true

    private fun resetPlaybackRecoveryWindow(keepOpening: OpeningAddresses? = null) {
        if (keepOpening == null || openingAddresses !== keepOpening) releaseOpeningAddresses()
        autoPlaybackDeadline = monotonicTimeMillis() + 45_000L
        recoveryOptions.clear()
        playbackAddressRetries.clear()
        startupHealthEvidence = null
        sourceRecoveryWindowStarted = false
        recoveryResume = null
        playbackDiscoveryRetried = false
        playbackStartupRefreshes.clear()
        mutableState.update { it.copy(playbackRecoveryStopReason = null) }
    }

    internal fun playAutomaticOnline(episode: AnimeEpisode) {
        val detail = state.value.detail ?: return
        if (detail.ownsResumeEpisode(episode.subjectId, episode.id)) playEpisode(episode.id, onlineOnly = true)
    }

    /** Validate the visible target before lifting a pin, clearing a resolution or bringing the player forward. */
    internal fun playAutomaticFromPicker(episode: AnimeEpisode, visit: Pair<Long, Long>,
        fromContinuation: Boolean, keepSource: String?): Boolean {
        val detail = sourceChoiceDetail(episode.subjectId, visit) ?: return false
        if (!detail.ownsResumeEpisode(episode.subjectId, episode.id) ||
            fromContinuation && continuationEpisode(episode.subjectId)?.id != episode.id) {
            notice("播放目标已变化，请重新选择剧集。")
            return false
        }
        if (episodeAvailability(episode.id) == AnimeEpisodeAvailability.UPCOMING) {
            notice("本集尚未放送，请选择其他剧集。")
            return false
        }
        val keepPlaying = keepSource != null && isPlayingVideoFromSource(episode.subjectId, episode.id, keepSource)
        if (!useAutomaticPlaybackSource(episode.subjectId, visit)) return false
        if (!keepPlaying) {
            dismissNotice()
            restoreFullPlayback()
            playAutomaticOnline(episode)
        }
        return true
    }

    fun play(episodeId: String, option: AnimeEpisodeOption? = null) {
        if (option == null) {
            restoreFullPlayback()
            playEpisode(episodeId)
            return
        }
        val subjectId = mutableState.value.detail?.subject?.id ?: return
        playSelectedLine(subjectId, episodeId, option)
    }

    internal fun playSelectedLine(subjectId: String, episodeId: String, option: AnimeEpisodeOption): Boolean {
        val detail = mutableState.value.detail?.takeIf { it.ownsResumeEpisode(subjectId, episodeId) } ?: return false
        val line = currentPlaybackLine(episodeId, option)?.takeIf { canAttemptPlaybackLine(episodeId, it) }
        if (line == null) {
            notice("所选线路已变化，请重新选择。")
            return false
        }
        dismissNotice()
        restoreFullPlayback()
        changePlaybackSourcePreference(detail.subject, line.sourceId)
        val previous = rollback?.takeIf {
            it.playback.localMedia == null && it.playback.episode.id == episodeId && samePlaybackLine(it.playback.option, line)
        }
        if (previous != null && tryRestorePreviousPlayback(previous, followCurrent = true,
                onStale = { playEpisode(episodeId, line) })) return true
        playEpisode(episodeId, line)
        return true
    }

    internal fun playFromSource(episodeId: String, sourceId: String, subjectId: String): Boolean {
        val screen = mutableState.value
        val detail = screen.detail?.takeIf { it.subject.id == subjectId && it.ownsResumeEpisode(subjectId, episodeId) }
            ?: return false
        if (screen.resolving && screen.playbackTarget?.let {
                it.episode.id == episodeId && it.episode.subjectId == subjectId && it.requestedSourceId == sourceId
            } == true) return true
        val candidates = confirmedPlaybackLines(episodeId, screen).filter {
            it.sourceId == sourceId && canAttemptPlaybackLine(episodeId, it, screen)
        }
        if (candidates.isEmpty()) {
            notice("这个来源暂时没有可播放的本集内容。")
            return false
        }
        restoreFullPlayback()
        changePlaybackSourcePreference(detail.subject, sourceId)
        val owner = active?.takeIf { it.localMedia == null && it.detail.subject.id == subjectId &&
            it.episode.id == episodeId && it.option.sourceId == sourceId }
        val native = owner?.let { current -> playerInstance?.state?.value?.takeIf { belongsTo(current, it) } }
        // Keep a visibly started current stream through a failed switch, even if it
        // is paused or briefly rebuffering. A first startup with no video is a retry.
        val keepDuringSwitch = screen.playbackTarget != null && owner?.playbackStarted == true
        if (owner != null && native != null && native.phase == AnimePlayerPhase.READY &&
            !native.ended && native.error == null && native.hasVideoTracks != false &&
            (owner.playbackStarted || hasPlaybackOutput(native)) &&
            (!native.isBuffering || !native.playWhenReady || keepDuringSwitch) &&
            candidates.any { samePlaybackLine(it, owner.option) }) {
            if (screen.playbackTarget != null || pending != null) {
                cancelPlaybackResolution()
                owner.standbyAddressScheduled = false
                prepareDetailOpeningAddresses()
            }
            return true
        }
        val previous = rollback?.takeIf {
            it.playback.localMedia == null && it.playback.episode.id == episodeId &&
                it.playback.option.sourceId == sourceId && candidates.any { line -> samePlaybackLine(line, it.playback.option) }
        }
        if (previous != null && tryRestorePreviousPlayback(previous, followCurrent = true, onStale = {
                retrySelectedSource(episodeId, sourceId, detail, candidates, skipLine = null)
            })) return true
        val skip = owner?.takeIf { current -> native?.phase == AnimePlayerPhase.READY &&
            (native.hasVideoTracks == false || native.isBuffering) &&
            candidates.any { !samePlaybackLine(it, current.option) } }?.let { optionKey(it.option) }
        retrySelectedSource(episodeId, sourceId, detail, candidates, skip)
        return true
    }

    private fun retrySelectedSource(episodeId: String, sourceId: String, detail: AnimeDetail,
        candidates: List<AnimeEpisodeOption>, skipLine: String?) {
        val eligible = candidates.filterNot { optionKey(it) == skipLine }
        if (eligible.none { recentPlaybackLineFailure(episodeId, it) == null }) {
            // A deliberate retry renews temporary failures only for this episode and provider.
            eligible.forEach { line -> playbackHistoryKey(detail.subject.id, episodeId, line)?.let(playbackFailures::remove) }
        }
        dismissNotice()
        playEpisode(episodeId, requestedSourceId = sourceId, skipLine = skipLine)
    }

    /** A deliberate Play tap can precede the first catalogue reply. The detail UI owns this wait. */
    internal suspend fun playFirstWhenCatalogueArrives(subjectId: String, visit: Pair<Long, Long>, stillWanted: () -> Boolean) {
        fun ownsAction() = stillWanted() && foreground && currentDetail(visit.first, subjectId) && library.state.value.restoreEpoch == visit.second &&
            !library.state.value.readUnavailable && library.state.value.entries[subjectId]?.resume == null &&
            active == null && resumeRequest == null && mutableState.value.playbackTarget == null &&
            !mutableState.value.resolving && !mutableState.value.autoMatching && mutableState.value.pendingPlayback == null
        library.awaitLoaded()
        state.first { snapshot ->
            !ownsAction() || snapshot.detail?.episodes.orEmpty().any { it.subjectId == subjectId && it.kind == AnimeEpisodeKind.MAIN } ||
                (!snapshot.detailLoading && !snapshot.sourceAggregationRunning && !snapshot.episodeOptionsLoading)
        }
        if (!ownsAction()) return
        val first = continuationEpisode(subjectId)?.takeIf { it.subjectId == subjectId && it.kind == AnimeEpisodeKind.MAIN }
        if (first != null && episodeAvailability(first.id) != AnimeEpisodeAvailability.UPCOMING) playEpisode(first.id)
        else if (first == null) notice("来源没有返回可播放的剧集，可刷新目录后重试。")
    }

    private fun playEpisode(episodeId: String, option: AnimeEpisodeOption? = null, exactSavedPosition: Boolean = false,
        requestedSourceId: String? = null, skipLine: String? = null, resumeCheckpoint: AnimeWatchProgress? = null,
        onlineOnly: Boolean = false) {
        val requestedAt = monotonicTimeMillis()
        val detail = mutableState.value.detail ?: return
        val episode = detail.episodes.firstOrNull { it.id == episodeId } ?: return
        if (detail.isLocalVideo) {
            playAdjacentLocalVideo(episode, relatedSourceVisit)
            return
        }
        if (!onlineOnly && option == null && requestedSourceId == null && explicitPlaybackSource(detail.subject.id) == null && cloud != null) {
            val saved = resumeCheckpoint ?: library.progressFor(episode.subjectId, episode.id)
            val continuing = active?.takeIf { it.detail.subject.id == episode.subjectId }?.asset?.driveFile != null
            val previous = saved?.sourceId == CLOUD_SOURCE && saved.localDownloadId == null
            val chosen = driveSelection(episode)
            val resumeDrive = (continuing || previous) && (chosen != null || !readyOnlineFallback(episode))
            if (resumeDrive || (chosen?.confirmed == true && !hasAutomaticPlaybackLine(episodeId))) {
                if (cloud.accounts.accounts.value.any { it.enabled }) {
                    val recent = active?.takeIf { it.detail.subject.id == episode.subjectId }?.asset
                    playDrive(episode, checkpoint = saved, transcode = recent?.driveTranscoded == true &&
                        (chosen == null || chosen.file.accountId == recent.driveFile?.accountId))
                    return
                }
                notice("网盘尚未授权，继续查找本集的其他可用来源")
            }
        }
        cancelPendingResume()
        cancelEpisodeSourceMeasurements()
        val readyAddresses = matchingOpeningAddresses(episodeId) ?: takeNextOpeningAddress(episodeId, option)
        val checkpoint = resumeCheckpoint ?: playbackIntent?.takeIf { it.subjectId == detail.subject.id && it.episodeId == episodeId }
            ?.resumeCheckpoint
        cancelPlaybackResolution(readyAddresses)
        resetPlaybackRecoveryWindow(readyAddresses)
        playbackIntent = PlaybackIntentTiming(detail.subject.id, episodeId, requestedAt,
            exactSavedPosition || checkpoint != null, checkpoint)
        val fixedSource = explicitPlaybackSource(detail.subject.id)
        if (requestedSourceId == null && option == null && !hasAutomaticPlaybackLine(episodeId)) {
            // A new play intent may retry temporary failures for this exact episode and source.
            confirmedPlaybackLines(episodeId).forEach { line ->
                if (fixedSource != null && line.sourceId != fixedSource) return@forEach
                val key = playbackHistoryKey(detail.subject.id, episodeId, line) ?: return@forEach
                if (currentPlaybackFailure(key)?.unsupported == false) playbackFailures.remove(key)
            }
        }
        mutableState.update { it.copy(playbackTarget = AnimePlaybackTarget(episode, option,
            sourceName = fixedSource?.let(::playbackSourceName), sourceId = fixedSource,
            exactSavedPosition = exactSavedPosition || checkpoint != null, requestedSourceId = requestedSourceId), autoMatching = false) }
        startSourceAggregation(detail, episodeId = episodeId)
        if (requestedSourceId == null && option == null && !hasAutomaticPlaybackLine(episodeId)) {
            autoAssociateAndPlay(episodeId, includeDrive = !onlineOnly && skipLine == null)
        } else {
            resolveAndPlay(episodeId, option, attempted = setOfNotNull(skipLine), requestedSourceId = requestedSourceId)
        }
    }

    private fun cancelSourceAggregation() {
        ++episodeOptionsGeneration
        episodeOptionsJob?.cancel()
        episodeOptionsJob = null
        episodeOptionsInput = null
        appliedEpisodeOptions = null
        projectedEpisodeMembers = emptyMap()
        detailOpenedAt = null
        ++associationGeneration
        associationEpisodeId = null
        associationEvidenceEpisodes = emptyList()
        ++associationEvidenceVersion
        detailSearchTerm = ""
        associationJobs.values.forEach { it.cancel() }
        associationJobs.clear()
        playbackDiscoveryJob?.cancel()
        playbackDiscoveryJob = null
        playbackLookups.clear()
        blockedDiscovery.clear()
        associationSignatures.clear()
        relatedSourceRefreshes.clear()
        associationCandidates.clear()
        catalogueJob?.cancel()
        catalogueJob = null
        catalogueRebuildRequested = false
        catalogueCandidates.clear()
        cataloguePriority = emptyList()
        mutableState.update { it.copy(sourceAggregation = emptyMap(), sourceAggregationRunning = false,
            episodeOptionsLoading = false, detailFirstConfirmedLineMs = null,
            associationChoices = emptyMap(),
            sourceAggregationCompleted = 0, sourceAggregationTotal = 0) }
    }

    private fun settlePlaybackDiscovery(owner: ActivePlayback) {
        val settings = mutableState.value.settings
        val keep = owner.localMedia == null && settings.automaticSourceRecovery && settings.automaticRecoveryAttempts > 0
        val previous = owner.keepRecoveryPreparation
        if (previous == keep) return
        if (previous == null && owner.localMedia == null) supplementPlaybackSources(owner)
        owner.keepRecoveryPreparation = keep
        if (keep) {
            if (previous == false) prepareDetailOpeningAddresses()
        } else if (owner.localMedia != null || settings.automaticRecoveryAttempts <= 0) {
            releaseOpeningAddresses()
        }
    }

    /** One event-driven follow-up for empty/failed work searches and a missing episode.
     * Finish each provider independently, even when the player opened before its first reply. */
    private fun supplementPlaybackSources(owner: ActivePlayback) {
        playbackDiscoveryJob?.cancel()
        val subjectId = owner.detail.subject.id
        val episodeId = owner.episode.id
        val visit = detailGeneration
        val initial = associationJobs.toMap()
        fun current() = active === owner && currentDetail(visit, subjectId) &&
            library.state.value.restoreEpoch == owner.libraryEpoch && mutableState.value.playbackTarget == null &&
            !mutableState.value.resolving
        playbackDiscoveryJob = scope.launch {
            yield()
            for ((id, firstRead) in initial) {
                if (id == owner.option.sourceId) continue
                launch checkSource@{
                    firstRead.join()
                    if (!current() || associationJobs[id] !== firstRead) return@checkSource
                    val screen = state.first { !it.episodeOptionsLoading || !current() }
                    if (!current() || associationJobs[id] !== firstRead || id in blockedDiscovery) return@checkSource
                    val detail = screen.detail?.takeIf { it.ownsResumeEpisode(subjectId, episodeId) } ?: return@checkSource
                    val phase = screen.sourceAggregation[id]?.phase
                    if (phase != AnimeAssociationPhase.NO_MATCH && phase != AnimeAssociationPhase.UNAVAILABLE &&
                        phase != AnimeAssociationPhase.LINKED) return@checkSource
                    if (confirmedPlaybackLines(episodeId, screen).any { it.sourceId == id }) return@checkSource
                    val previous = associationSignatures[id] ?: return@checkSource
                    val lookup = PlaybackLookup(previous.revision, previous.route, previous.cacheGeneration,
                        episodeId.takeIf { phase == AnimeAssociationPhase.LINKED })
                    if (playbackLookups[id] == lookup) return@checkSource
                    playbackLookups[id] = lookup
                    startSourceAggregation(detail, force = true, onlySourceId = id, supplement = true)
                }
            }
        }
    }

    private fun AnimeScreenState.withAssociationRows(rows: Map<String, AnimeAssociationProgress>) = copy(
        sourceAggregation = rows, sourceAggregationRunning = rows.values.any { it.phase.checking },
        sourceAggregationCompleted = rows.values.count { !it.phase.checking && !it.superseded }, sourceAggregationTotal = rows.size,
    )

    private fun publishAssociation(sourceId: String, progress: AnimeAssociationProgress) {
        mutableState.update { current ->
            current.withAssociationRows(current.sourceAggregation + (sourceId to progress))
        }
        scheduleCatalogBootstrap()
        finishPendingResumeIfIdle()
    }

    private fun stageCatalogue(catalog: AnimeSourceCatalog) {
        val detail = mutableState.value.detail ?: return
        if (detail.subject.canonicalDoubanId() == null || catalog.notice != null) return
        val sourceId = catalog.title.sourceId
        catalogueCandidates[sourceId] = SourceCatalogueCandidate(catalog, discoverySourceRevision(sourceId),
            playbackHistoryRoute(sourceId), catalogRequests[sourceId], detailGeneration, library.state.value.restoreEpoch)
    }

    private suspend fun retainCatalogue(detail: AnimeDetail, owner: Long, epoch: Long) {
        if (detail.subject.canonicalDoubanId() == null || detail.episodes.isEmpty()) return
        fun current() = currentDetail(owner, detail.subject.id) && library.state.value.restoreEpoch == epoch &&
            mutableState.value.detail == detail
        if (!current() || library.state.value.entries[detail.subject.id]?.catalogDetail == detail) return
        library.editPlaybackAssociation(detail.subject, editBindings = { bindings ->
            check(current()) { "作品目录已经变化，未覆盖保存的选集。" }
            bindings
        }, transform = { entry ->
            check(current()) { "作品目录已经变化，未覆盖保存的选集。" }
            entry.copy(catalogDetail = detail)
        })
        if (current()) metadata.cacheCatalogDetail(detail)
    }

    private fun scheduleCatalogBootstrap() {
        val snapshot = mutableState.value
        val detail = snapshot.detail ?: return
        if (detail.subject.canonicalDoubanId() == null) return
        if (catalogueJob?.isActive == true) {
            catalogueRebuildRequested = true
            return
        }
        val owner = detailGeneration
        val epoch = library.state.value.restoreEpoch
        catalogueRebuildRequested = false
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                // Let this scheduling turn register every provider before comparing priority.
                yield()
                val live = mutableState.value
                val baseline = live.detail?.takeIf { it.subject.id == detail.subject.id } ?: return@launch
                val bindings = library.state.value.bindings.filter { it.subjectId == detail.subject.id }
                val ordered = catalogueCandidates.values.sortedWith(compareByDescending<SourceCatalogueCandidate> { candidate ->
                    bindings.any { it.catalog.sourceId == candidate.catalog.title.sourceId && it.preferred }
                }.thenBy { candidate -> cataloguePriority.indexOf(candidate.catalog.title.sourceId).takeIf { it >= 0 } ?: Int.MAX_VALUE }
                    .thenBy { it.catalog.title.sourceId })
                val eligible = ordered.filter { candidate ->
                    catalogueCurrent(candidate, baseline.subject.id) && candidate.catalog.title.sourceId !in
                        library.state.value.entries[baseline.subject.id]?.excludedSourceIds.orEmpty()
                }
                val chosen = withContext(Dispatchers.Default) {
                    eligible.firstNotNullOfOrNull { candidate ->
                        currentCoroutineContext().ensureActive()
                        projectAnimeSourceCatalogue(baseline, candidate.catalog,
                            bindings.singleOrNull { it.catalog.sourceId == candidate.catalog.title.sourceId })
                            ?.let { candidate to it }
                    }
                } ?: return@launch
                val (candidate, projection) = chosen
                val sourceId = candidate.catalog.title.sourceId
                val binding = bindings.singleOrNull { it.catalog.sourceId == sourceId }
                if (baseline.episodes == projection.episodes && binding?.episodeMappings == projection.mappings) return@launch
                val next = baseline.copy(episodes = projection.episodes)
                fun valid() = catalogueCurrent(candidate, next.subject.id) && mutableState.value.detail == baseline &&
                    sourceId !in library.state.value.entries[next.subject.id]?.excludedSourceIds.orEmpty()
                if (!valid()) {
                    catalogueRebuildRequested = true
                    return@launch
                }
                try {
                    library.editPlaybackAssociation(next.subject, editBindings = { saved ->
                        check(valid()) { "来源或作品已变化，未替换统一目录。" }
                        val previous = saved.singleOrNull { it.catalog.sourceId == sourceId }
                        check(previous == binding) { "来源选择已经变化，未覆盖新的选择。" }
                        saved.filterNot { it.catalog.sourceId == sourceId } +
                            (previous ?: AnimeSourceBinding(next.subject.id, candidate.catalog.title.copy(sourceRevision = candidate.revision),
                                preferred = saved.isEmpty(), automatic = true)).copy(
                                selectedGroup = projection.group, episodeMappings = projection.mappings)
                    }, transform = { entry ->
                        check(valid()) { "作品已变化，未替换统一目录。" }
                        entry.copy(catalogDetail = next)
                    })
                    if (!valid()) return@launch
                    mutableState.update { it.copy(detail = next,
                        sourceCatalogs = it.sourceCatalogs.filterNot { row -> row.title.sourceId == sourceId } + candidate.catalog,
                        sourceCatalogErrors = it.sourceCatalogErrors - sourceId) }
                    rebuildOptions()
                    publishAssociation(sourceId, AnimeAssociationProgress(AnimeAssociationPhase.LINKED))
                    if (catalogueCurrent(candidate, next.subject.id)) startSourceAggregation(next)
                    if (currentDetail(candidate.owner, next.subject.id) && mutableState.value.detail == next)
                        metadata.cacheCatalogDetail(next)
                } catch (cancel: CancellationException) { throw cancel }
                catch (failure: Exception) {
                    if (catalogueCurrent(candidate, next.subject.id)) notice(failure.message ?: "统一选集未能保存，请重试。")
                }
            } finally {
                val running = currentCoroutineContext()[Job]
                if (catalogueJob === running) {
                    catalogueJob = null
                    val rerun = catalogueRebuildRequested
                    catalogueRebuildRequested = false
                    if (rerun && running?.isActive == true && currentDetail(owner, detail.subject.id) &&
                        library.state.value.restoreEpoch == epoch) scheduleCatalogBootstrap()
                    finishPendingResumeIfIdle()
                }
            }
        }
        catalogueJob = job
        job.start()
    }

    private fun catalogueCurrent(candidate: SourceCatalogueCandidate, subjectId: String): Boolean {
        val id = candidate.catalog.title.sourceId
        return currentDetail(candidate.owner, subjectId) && candidate.restoreEpoch == library.state.value.restoreEpoch &&
            catalogueCandidates[id] === candidate && candidate.request == catalogRequests[id] &&
            candidate.revision == discoverySourceRevision(id) &&
            candidate.route == playbackHistoryRoute(id) && sources.provider(id) != null
    }

    /** Pick one early read across the whole provider pool, not a weak binding's tie-break. */
    private fun startupDiscoveryLead(subjectId: String, candidates: List<String>,
        bindings: Map<String, AnimeSourceBinding>): StartupDiscoveryLead? {
        val entry = library.state.value.entries[subjectId]
        val recent = currentWorkingSource(subjectId)
        val network = playbackNetworkClass()
        val height = mutableState.value.settings.preferredSourceHeight
        return candidates.asSequence().mapNotNull { id ->
            if (id in entry?.excludedSourceIds.orEmpty()) return@mapNotNull null
            val revision = discoverySourceRevision(id) ?: return@mapNotNull null
            val route = playbackHistoryRoute(id) ?: return@mapNotNull null
            val binding = bindings[id]
            val directory = binding?.catalog?.takeIf { it.sourceRevision == revision }
            val selectedGroup = binding?.selectedGroup?.takeIf { directory != null }
            val exactRecent = recent?.takeIf {
                it.sourceId == id && directory != null && directory.id == it.catalogId && directory.url == it.catalogUrl &&
                    (selectedGroup == null || selectedGroup == it.group)
            }
            val group = selectedGroup ?: exactRecent?.group
            fun health(group: String) = lineHealth.estimate(animeLineHealthKey(id, group, revision, route, height, network))
            val groupHealth = group?.takeIf(String::isNotBlank)?.let(::health)
                ?.takeIf { it.hasPlaybackHistory }
            val startup = groupHealth ?: health("")
            if (startup?.repeatedPlaybackTrouble == true) return@mapNotNull null
            if (exactRecent == null && startup?.hasWorkingHistory != true)
                return@mapNotNull null
            StartupDiscoveryLead(id, revision, route, exactRecent != null,
                healthOrder(startup?.copy(addressP50Ms = null)))
        }.minWithOrNull(compareByDescending<StartupDiscoveryLead> { it.sameWorkingDirectory }
            .thenBy { it.startupOrder })
    }

    /** Detail-owned discovery, independent of player preparation and its cancellation. */
    private fun startSourceAggregation(
        requestedDetail: AnimeDetail,
        force: Boolean = false,
        retryFailed: Boolean = false,
        episodeId: String? = null,
        onlySourceId: String? = null,
        supplement: Boolean = false,
    ) {
        // Awaiting library/extension readiness can outlive a metadata refresh. The visible
        // current detail, not the caller's older title/year snapshot, owns discovery evidence.
        val detail = mutableState.value.detail?.takeIf { it.subject.id == requestedDetail.subject.id } ?: return
        if (detail.isLocalVideo || relatedSourceOpening != relatedSourceVisit) return
        val nativeOrigin = detail.subject.externalIds["native-source"]
        val retiredOrigin = nativeOrigin?.let(::isRetiredAnimeSource) == true
        if (retiredOrigin && (detail.episodes.isEmpty() || detail.episodes.any { it.subjectId != detail.subject.id })) return
        if (nativeOrigin != null && retryNativeReference == null && library.state.value.bindings.none {
                it.subjectId == detail.subject.id && it.catalog.sourceId == nativeOrigin
            }) return
        if (episodeId != null && detail.episodes.any { it.id == episodeId }) associationEpisodeId = episodeId
        fun focusFor(value: AnimeDetail): AnimeEpisode? {
            return value.episodes.firstOrNull { it.id == associationEpisodeId }
                ?: pendingResumeEpisode(value)
                ?: continuationEpisode(value.subject.id)
                ?: value.episodes.firstOrNull { it.kind == AnimeEpisodeKind.MAIN && it.number.isFinite() && it.number > 0.0 }
        }
        val focus = if (supplement) null else focusFor(detail)
        val entryTerm = detailSearchTerm
        val sharedKeywords = lazy { autoPlaySearchKeywords(detail.subject) }
        if (associationEvidenceEpisodes !== detail.episodes) {
            if (!sameAssociationEpisodes(associationEvidenceEpisodes, detail.episodes)) ++associationEvidenceVersion
            associationEvidenceEpisodes = detail.episodes
        }
        val owner = detailGeneration
        val generation = associationGeneration
        val epoch = library.state.value.restoreEpoch
        val savedBindings = onlineBindings(library.state.value, detail.subject.id)
            .associateBy { it.catalog.sourceId }
        val cacheGeneration = metadata.cacheGeneration
        fun knownTitles(id: String) = associationCandidates[id]?.takeIf {
            it.revision == discoverySourceRevision(id) && it.route == playbackHistoryRoute(id) &&
                it.cacheGeneration == cacheGeneration
        }?.titles.orEmpty()
        // A retired native catalogue is not rematched by title. Reopen only other exact
        // associations already saved for its retained episode list.
        val availableProviders = sources.providers.filter { !retiredOrigin || it.id in savedBindings }
        val fixedSource = explicitPlaybackSource(detail.subject.id)
        // A pinned source gets the first request. Other sources still verify their own catalogues.
        val startupLead = if (!force && !retryFailed && onlySourceId == null && active == null &&
            foreground && nativeOrigin == null && fixedSource == null) {
            val readySources = focus?.let { episode -> automaticPlaybackLines(episode.id).mapTo(hashSetOf()) { it.sourceId } }
                .orEmpty()
            startupDiscoveryLead(detail.subject.id, availableProviders.map { it.id }.filter { id ->
                id !in readySources &&
                    mutableState.value.sourceAggregation[id]?.phase.let { phase ->
                        phase == null || phase == AnimeAssociationPhase.QUEUED || phase == AnimeAssociationPhase.SEARCHING
                    }
            }, savedBindings)
        } else null
        val sourceOrder = if (supplement) emptyMap() else availableProviders.associate { it.id to searchSourceOrder(it.id) }
        val providers = if (supplement) availableProviders.filter { it.id == onlySourceId } else availableProviders
            .sortedWith(compareBy<dev.mangaflow.anime.sources.AnimeProvider> { provider ->
                when {
                    // The first catalogue stored an implicit preference for display. It
                    // does not earn recurring request priority like a real user pin.
                    provider.id == nativeOrigin || provider.id == fixedSource -> 0
                    provider.id == startupLead?.sourceId -> 1
                    provider.id in savedBindings -> 2
                    knownTitles(provider.id).any { autoPlaySubjectHasSharedId(detail.subject, it) } -> 3
                    knownTitles(provider.id).any { autoPlaySubjectCandidate(detail.subject, it) } -> 4
                    else -> 5
                }
            }.thenBy { sourceOrder.getValue(it.id) })
        if (!supplement) {
            cataloguePriority = providers.map { it.id }
            val eligible = providers.map { it.id }.toSet()
            associationJobs.keys.filter { it !in eligible }.forEach { id ->
                associationJobs.remove(id)?.cancel(); associationSignatures.remove(id)
            }
            mutableState.update { state ->
                state.withAssociationRows(providers.associate { provider ->
                    provider.id to (state.sourceAggregation[provider.id] ?: AnimeAssociationProgress(AnimeAssociationPhase.QUEUED))
                })
            }
        }
        for (provider in providers) {
            val sourceId = provider.id
            val requested = onlySourceId == null || sourceId == onlySourceId
            val refresh = force && requested
            val revision = discoverySourceRevision(sourceId)
            val route = playbackHistoryRoute(sourceId)
            val bound = sourceId in savedBindings
            val oldSignature = associationSignatures[sourceId]
            val signature = with(detail.subject) {
                AssociationSignature(id, title, originalTitle, year, aliases, format, externalIds, revision, route,
                    associationEvidenceVersion.takeUnless { bound }, cacheGeneration)
            }
            val phase = mutableState.value.sourceAggregation[sourceId]?.phase
            if (sourceId == nativeOrigin && (!bound || mutableState.value.detailLoading)) continue
            // A new alias or a refreshed episode list does not authorize another
            // automatic read on a source that already refused this work.
            if (!refresh && sourceId in blockedDiscovery && oldSignature != null &&
                oldSignature.subjectId == signature.subjectId && oldSignature.revision == revision &&
                oldSignature.route == route && phase?.checking == false) continue
            val retrySource = requested && retryFailed && phase == AnimeAssociationPhase.UNAVAILABLE &&
                sourceId !in blockedDiscovery
            val sameWork = oldSignature?.copy(catalogueVersion = signature.catalogueVersion) == signature
            if (sameWork && associationJobs[sourceId]?.isActive == true) continue
            if (!refresh && !retrySource && sameWork && when (phase) {
                    AnimeAssociationPhase.LINKED, AnimeAssociationPhase.NO_MATCH, AnimeAssociationPhase.EXCLUDED -> true
                    else -> oldSignature == signature && phase?.checking == false
                }) continue
            associationJobs.remove(sourceId)?.cancel()
            associationSignatures[sourceId] = signature
            if (!sameWork || refresh) blockedDiscovery.remove(sourceId)
            // Allocate at scheduling, before the provider wait: an older queued discovery
            // must not regain ownership after an explicit refresh has started.
            val catalogRequest = ++catalogGeneration
            catalogRequests[sourceId] = catalogRequest
            relatedSourceRefreshes.remove(sourceId)
            fun current() = currentDetail(owner, detail.subject.id) && generation == associationGeneration &&
                epoch == library.state.value.restoreEpoch && associationSignatures[sourceId] == signature &&
                catalogRequests[sourceId] == catalogRequest &&
                sources.provider(sourceId) != null && discoverySourceRevision(sourceId) == revision &&
                playbackHistoryRoute(sourceId) == route
            fun report(phase: AnimeAssociationPhase, message: String? = null,
                checks: List<AnimeAssociationCandidateCheck> = emptyList()) {
                if (!current()) return
                if (checks.isNotEmpty()) {
                    val candidates = checks.map { it.title }.distinctBy { it.id to it.url }.take(12)
                    mutableState.update { it.copy(associationChoices = it.associationChoices + (sourceId to candidates)) }
                } else if (phase in setOf(AnimeAssociationPhase.LINKED, AnimeAssociationPhase.NO_MATCH,
                    AnimeAssociationPhase.EXCLUDED)) {
                    mutableState.update { it.copy(associationChoices = it.associationChoices - sourceId) }
                }
                publishAssociation(sourceId, AnimeAssociationProgress(phase, message, checks.take(12)))
            }
            report(AnimeAssociationPhase.QUEUED)
            val lead = startupLead?.takeIf { it.sourceId == sourceId && it.revision == revision && it.route == route }
            // Admit every enabled source on this pass. The repository serializes only
            // that provider's own reads and joins duplicate requests from the search list.
            associationJobs[sourceId] = scope.launch(start = if (lead != null) CoroutineStart.UNDISPATCHED else CoroutineStart.DEFAULT) {
                try {
                    library.awaitLoaded()
                    if (!current()) return@launch
                    if (sourceId in library.state.value.entries[detail.subject.id]?.excludedSourceIds.orEmpty()) {
                        report(AnimeAssociationPhase.EXCLUDED, "已按你的选择解除，不会自动重新关联。")
                        return@launch
                    }
                    var declined: AnimeSourceException? = null
                    suspend fun <T> readSource(read: suspend () -> T): T? {
                        if (!current()) return null
                        declined?.let { throw it }
                        if (mutableState.value.sourceAggregation[sourceId]?.phase != AnimeAssociationPhase.SEARCHING)
                            report(AnimeAssociationPhase.SEARCHING)
                        return try {
                            read()
                        } catch (failure: AnimeSourceException) {
                            if (failure.stopsAutomaticDiscovery && current()) {
                                declined = failure
                                blockedDiscovery += sourceId
                            }
                            throw failure
                        }
                    }
                    suspend fun findCatalogues() {
                        if (!current()) return
                        val loaded = run aggregation@ {
                            val existing = library.state.value.bindings.firstOrNull {
                                it.subjectId == detail.subject.id && it.catalog.sourceId == sourceId
                            }
                            if (retiredOrigin && (existing == null || existing != savedBindings[sourceId]))
                                return@aggregation false
                            if (existing != null) {
                                // Native detail already loaded this bound catalog. Leave its playable
                                // lines intact while the other sources are discovered in parallel.
                                val loadedCatalog = mutableState.value.sourceCatalogs.firstOrNull {
                                    it.title.sourceId == sourceId && it.title.id == existing.catalog.id &&
                                        it.title.url == existing.catalog.url && it.notice == null
                                }
                                if (!refresh && !retrySource && loadedCatalog != null &&
                                    detail.subject.externalIds["native-source"] == sourceId) {
                                    report(AnimeAssociationPhase.LINKED)
                                    return@aggregation true
                                }
                                if (loadedCatalog == null) {
                                    val cached = sources.cachedCatalog(provider, existing.catalog)
                                    if (!current() || !stillBound(detail.subject.id, existing.catalog)) return@aggregation false
                                    if (cached != null) {
                                        mutableState.update { state -> state.copy(sourceCatalogs = state.sourceCatalogs.filterNot {
                                            it.title.sourceId == sourceId
                                        } + cached) }
                                        rebuildOptions()
                                    }
                                }
                                mutableState.update { it.copy(sourceCatalogErrors = it.sourceCatalogErrors - sourceId) }
                                val catalog = readSource {
                                    sources.catalog(provider, existing.catalog, forceRefresh = true)
                                }
                                    ?: error("来源目录读取超时，请重试。")
                                check(catalog.title.sourceId == sourceId && catalog.title.id == existing.catalog.id &&
                                    catalog.title.url == existing.catalog.url) { "来源目录身份不一致。" }
                                if (!current() || !stillBound(detail.subject.id, existing.catalog)) return@aggregation false
                                check(catalog.episodes.isNotEmpty()) {
                                    catalog.notice ?: "来源暂未返回选集，已保留现有目录。"
                                }
                                mutableState.update { state -> state.copy(sourceCatalogs = state.sourceCatalogs.filterNot {
                                    it.title.sourceId == sourceId
                                } + retainPartialCatalog(state.sourceCatalogs.firstOrNull { it.title.sourceId == sourceId }, catalog),
                                    sourceCatalogErrors = state.sourceCatalogErrors - sourceId) }
                                stageCatalogue(catalog)
                                rebuildOptions()
                                val liveDetail = mutableState.value.detail ?: return@aggregation false
                                val automaticallyBound = mutableState.value.sourceBindings.any {
                                    it.catalog.sourceId == sourceId && it.automatic
                                }
                                val identityIssue = if (automaticallyBound && nativeOrigin != sourceId)
                                    withContext(Dispatchers.Default) { animeCatalogIdentityIssue(liveDetail, catalog) } else null
                                if (!current() || !stillBound(detail.subject.id, existing.catalog)) return@aggregation false
                                val phase = when {
                                    catalog.notice != null -> AnimeAssociationPhase.UNAVAILABLE
                                    identityIssue != null -> AnimeAssociationPhase.NEEDS_SELECTION
                                    else -> AnimeAssociationPhase.LINKED
                                }
                                // Do not rewrite the saved binding's discovery stamp. This
                                // optional recommendation receipt belongs only to a complete,
                                // current re-read of that exact, already bound catalogue.
                                val savedRevision = existing.catalog.sourceRevision
                                if (phase == AnimeAssociationPhase.LINKED && sourceId != nativeOrigin &&
                                    revision != null && route != null && savedRevision != null && savedRevision != revision &&
                                    catalog.title.sourceRevision == revision && cacheGeneration == metadata.cacheGeneration) {
                                    val checkedDetail = mutableState.value.detail
                                    val automaticProof = liveDetail.takeIf {
                                        automaticallyBound && checkedDetail != null && sameEpisodeMappingDetail(it, checkedDetail)
                                    }
                                    val stillSaved = library.state.value.bindings.singleOrNull {
                                        it.subjectId == detail.subject.id && it.catalog.sourceId == sourceId
                                    }
                                    if (stillSaved != null && stillSaved.catalog.id == existing.catalog.id &&
                                        stillSaved.catalog.url == existing.catalog.url &&
                                        stillSaved.catalog.sourceRevision == savedRevision &&
                                        (!stillSaved.automatic || automaticProof != null) && current() &&
                                        cacheGeneration == metadata.cacheGeneration) {
                                        relatedSourceRefreshes[sourceId] = RelatedSourceRefreshReceipt(detail.subject.id,
                                            catalog.title.id, catalog.title.url, savedRevision, revision, route, owner to epoch,
                                            cacheGeneration, generation, catalogRequest, automaticProof)
                                    }
                                }
                                report(phase, catalog.notice ?: identityIssue)
                                sources.persistCatalog(provider, catalog, route, cacheGeneration)
                                return@aggregation true
                            }
                            val keywords = withContext(Dispatchers.Default) {
                                val terms = sharedKeywords.value
                                if (supplement) terms.take(2) else
                                    (listOfNotNull(entryTerm.takeIf(String::isNotBlank)) + terms).distinct()
                            }
                            val rows = if (refresh) mutableListOf<AnimeSourceTitle>() else knownTitles(sourceId).toMutableList()
                            var searchSucceeded = false
                            var searchFailure: String? = null
                            val seenByKeyword = keywords.associateWith { mutableSetOf<Pair<String, String>>() }
                            val finishedKeywords = mutableSetOf<String>()
                            val overlapping = mutableSetOf<String>()
                            val catalogues = mutableMapOf<Pair<String, String>, Result<AnimeSourceCatalog>>()
                            val searched = mutableSetOf<String>()
                            var inspectedEarly = false
                            suspend fun tiers() = withContext(Dispatchers.Default) {
                                animeCatalogueCandidateTiers(detail.subject, rows.filter { autoPlaySubjectCandidate(detail.subject, it) })
                            }
                            suspend fun readCandidate(title: AnimeSourceTitle): Result<AnimeSourceCatalog> {
                                val key = title.id to title.url
                                catalogues[key]?.let { return it }
                                val result = try {
                                    val catalog = readSource {
                                        sources.catalog(provider, title, forceRefresh = refresh || retrySource)
                                    } ?: error("来源目录读取超时，请重试。")
                                    check(catalog.title.sourceId == sourceId && catalog.title.id == title.id &&
                                        catalog.title.url == title.url) { "来源返回了不同的作品目录，请重新核对。" }
                                    Result.success(catalog)
                                } catch (cancel: CancellationException) { throw cancel }
                                catch (failure: Exception) { Result.failure(failure) }
                                catalogues[key] = result
                                return result
                            }
                            suspend fun readyToVerify(): Boolean {
                                val best = tiers().firstOrNull() ?: return false
                                val title = best.singleOrNull()
                                    ?: return best.any { autoPlaySubjectHasSharedId(detail.subject, it) }
                                val strong = autoPlaySubjectMatches(detail.subject, title) ||
                                    animeAnnualCatalogueCandidate(detail.subject, title)
                                if (!strong) {
                                    // Let the source see the scoped title and an alternate first.
                                    val family = !autoPlayNamedSubjectCandidate(detail.subject, title)
                                    if (family && searched.size < minOf(2, keywords.size)) return false
                                    if (inspectedEarly) return false
                                    inspectedEarly = true
                                }
                                // A matching card with an unavailable or empty catalogue must not
                                // terminate recall. The final decision reuses this exact read.
                                val catalog = readCandidate(title).getOrNull() ?: return false
                                if (!current() || catalog.episodes.isEmpty()) return false
                                if (!strong) rows.indexOfFirst { it.id == title.id && it.url == title.url }.takeIf { it >= 0 }
                                    ?.let { rows[it] = catalog.title }
                                val live = mutableState.value.detail ?: return false
                                return withContext(Dispatchers.Default) { animeCatalogIdentityIssue(live, catalog) == null }
                            }
                            // Recall only. Round-robin keywords so extra title pages cannot
                            // starve the original-title first page. Leave time to read catalogues.
                            val lastPage = if (!supplement && provider.supportsSearchPagination) 3 else 1
                            run recall@ {
                                for (pageNumber in 1..lastPage) {
                                    for (keyword in keywords) {
                                        // A confirmed search hit can go straight to catalogue verification.
                                        if (readyToVerify()) return@recall true
                                        declined?.let { throw it }
                                        if (keyword in finishedKeywords) continue
                                        if (!current()) return@recall false
                                        searched += keyword
                                        val page = try {
                                            readSource {
                                                sources.search(provider, keyword, pageNumber, forceRefresh = refresh || retrySource)
                                            }
                                                ?.also { searchSucceeded = true } ?: run {
                                                searchFailure = "来源搜索超时，本次搜索尚未完成。"
                                                null
                                            }
                                        } catch (cancel: CancellationException) { throw cancel }
                                        catch (failure: Exception) {
                                            if (declined != null) throw failure
                                            searchFailure = failure.message ?: "来源搜索失败，本次搜索尚未完成。"
                                            null
                                        }
                                        if (page == null) {
                                            finishedKeywords += keyword
                                            continue
                                        }
                                        check(page.all { it.sourceId == sourceId }) { "来源搜索身份不一致。" }
                                        val seen = seenByKeyword.getValue(keyword)
                                        val fresh = page.distinctBy { it.id to it.url }.filter { seen.add(it.id to it.url) }
                                        if (fresh.isNotEmpty()) overlapping.remove(keyword)
                                        else if (page.isEmpty() || !overlapping.add(keyword)) finishedKeywords += keyword
                                        fresh.forEach { found ->
                                            // The fresh row may carry evidence missing from the staged row.
                                            val index = rows.indexOfFirst { it.id == found.id && it.url == found.url }
                                            if (index < 0) rows += found
                                            else if (autoPlaySubjectMatches(detail.subject, found)) rows[index] = found
                                        }
                                    }
                                    if (finishedKeywords.size == keywords.size) break
                                }
                                true
                            }
                            if (!current()) return@aggregation false
                            if (searchSucceeded && cacheGeneration == metadata.cacheGeneration)
                                associationCandidates[sourceId] = AssociationSearchRows(revision, route, cacheGeneration, rows.toList())
                            val choiceTiers = tiers()
                            if (choiceTiers.isEmpty()) {
                                // A source may list the same season with contradictory metadata.
                                // Never bind it automatically, but provide a clear review candidate.
                                val review = rows.filter { autoPlayTitleCandidate(detail.subject, it) }
                                when {
                                    review.isNotEmpty() -> report(AnimeAssociationPhase.NEEDS_SELECTION,
                                        checks = review.map { AnimeAssociationCandidateCheck(it, AnimeAssociationPhase.NEEDS_SELECTION,
                                            "找到同名作品，但年份或身份不一致，请核对后关联。") })
                                    searchFailure != null -> report(AnimeAssociationPhase.UNAVAILABLE, searchFailure)
                                    else -> report(AnimeAssociationPhase.NO_MATCH, "这个来源没有搜到此作品。")
                                }
                                return@aggregation true
                            }
                            var proofVersion: Long
                            var decision: AnimeCatalogueDecision
                            do {
                                if (!current()) return@aggregation false
                                val live = mutableState.value.detail ?: return@aggregation false
                                proofVersion = associationEvidenceVersion
                                decision = chooseAnimeCatalogue(choiceTiers) { title ->
                                    val result = readCandidate(title)
                                    val catalog = result.getOrNull()
                                    if (catalog == null) {
                                        val failure = result.exceptionOrNull()
                                        null to AnimeAssociationCandidateCheck(title, AnimeAssociationPhase.UNAVAILABLE,
                                            (failure as? AnimeSourceException)?.httpStatus?.let { "HTTP $it · 目录读取失败" }
                                                ?: failure?.message ?: "来源目录暂未取得，请重试。")
                                    } else if (catalog.episodes.isEmpty()) {
                                        null to AnimeAssociationCandidateCheck(catalog.title, AnimeAssociationPhase.UNAVAILABLE,
                                            catalog.notice ?: "来源暂未返回选集，请稍后重试。")
                                    } else {
                                        val issue = withContext(Dispatchers.Default) { animeCatalogIdentityIssue(live, catalog) }
                                        if (issue == null) catalog to null else null to AnimeAssociationCandidateCheck(
                                            catalog.title, AnimeAssociationPhase.NEEDS_SELECTION, issue)
                                    }
                                }
                            } while (current() && proofVersion != associationEvidenceVersion)
                            if (!current()) return@aggregation false
                            if (cacheGeneration != metadata.cacheGeneration) {
                                report(AnimeAssociationPhase.UNAVAILABLE, "目录缓存已更新，请重新核对。")
                                return@aggregation true
                            }
                            val catalog = decision.catalog
                            if (catalog == null) {
                                report(decision.phase, checks = decision.checks)
                                return@aggregation true
                            }
                            val liveSubject = mutableState.value.detail?.subject ?: return@aggregation false
                            library.editPlaybackAssociation(liveSubject, editBindings = { bindings ->
                                check(current() && proofVersion == associationEvidenceVersion && cacheGeneration == metadata.cacheGeneration &&
                                    sourceId !in library.state.value.entries[detail.subject.id]?.excludedSourceIds.orEmpty()) {
                                    "目录或来源选择已变化，自动关联已停止。"
                                }
                                check(bindings.none { it.catalog.sourceId == sourceId }) { "已有新的来源关联，未覆盖。" }
                                // This records identity only. No stream health or viewing event is fabricated.
                                bindings + AnimeSourceBinding(detail.subject.id, catalog.title.copy(sourceRevision = revision),
                                    preferred = bindings.isEmpty(), automatic = true)
                            })
                            if (!current() || !stillBound(detail.subject.id, catalog.title)) return@aggregation false
                            mutableState.update { state -> state.copy(sourceCatalogs = state.sourceCatalogs.filterNot {
                                it.title.sourceId == sourceId
                            } + catalog, sourceCatalogErrors = state.sourceCatalogErrors - sourceId) }
                            stageCatalogue(catalog)
                            rebuildOptions()
                            report(if (catalog.notice == null) AnimeAssociationPhase.LINKED else AnimeAssociationPhase.UNAVAILABLE,
                                catalog.notice)
                            sources.persistCatalog(provider, catalog, route, cacheGeneration)
                            true
                        }
                        if (loaded != true) report(AnimeAssociationPhase.UNAVAILABLE, "来源暂未完成，已保留现有目录。")
                    }
                    findCatalogues()
                } catch (cancel: CancellationException) { throw cancel }
                catch (failure: Exception) {
                    val message = failure.message ?: "来源暂不可用，现有目录保留。"
                    if (current() && bound) mutableState.update { it.copy(sourceCatalogErrors = it.sourceCatalogErrors + (sourceId to message)) }
                    report(AnimeAssociationPhase.UNAVAILABLE, message)
                }
            }
        }
    }

    fun retrySourceAggregation() {
        val screen = mutableState.value
        val detail = screen.detail ?: return
        val native = detail.subject.externalIds["native-source"]
        if (native != null && screen.sourceAggregation[native]?.phase == AnimeAssociationPhase.UNAVAILABLE &&
            screen.sourceBindings.none { it.catalog.sourceId == native }) refreshSource(native)
        else startSourceAggregation(detail, force = true)
    }

    internal fun verifyEpisodeSources(episodeId: String?, retryFailed: Boolean = false) {
        mutableState.value.detail?.let { startSourceAggregation(it, retryFailed = retryFailed, episodeId = episodeId) }
    }

    private fun referenceEpisodeDuration(episode: AnimeEpisode): Long? {
        episode.durationMs?.takeIf { it > 0L }?.let { return it }
        val saved = library.state.value.progress[episode.id] ?: return null
        // A real same-episode watch position supports the duration even if the
        // upstream catalogue omitted it. Short placeholder checkpoints cannot.
        return saved.durationMs.takeIf {
            saved.subjectId == episode.subjectId && saved.positionMs >= 60_000L && saved.positionMs <= it
        }
    }

    private fun referenceEpisodeDuration(episodeId: String): Long? =
        mutableState.value.detail?.episodes?.firstOrNull { it.id == episodeId }?.let(::referenceEpisodeDuration)

    internal fun optionKey(option: AnimeEpisodeOption): String {
        val episode = option.episode
        val url = if (option.sourceId == "anime-age") animeContentIdentity(episode.url) else episode.url
        return buildString {
            fun part(value: Any?) {
                val text = value?.toString().orEmpty()
                append(text.length).append(':').append(text)
            }
            part(option.sourceId)
            part(option.catalog.id)
            part(option.catalog.url)
            part(episode.id)
            part(episode.group)
            part(episode.kind)
            part(episode.number)
            part(episode.edition)
            part(episode.playbackData)
            part(url)
            part(discoverySourceRevision(option.sourceId))
        }
    }

    private inline fun forEachConfirmedLine(episodeId: String, snapshot: AnimeScreenState,
        visit: (AnimeEpisodeOption) -> Unit) {
        val offered = snapshot.episodeOptions[episodeId] ?: return
        val detail = snapshot.detail ?: return
        if (episodeId !in detail.episodesById) return
        for (option in offered) {
            if (!option.confirmed || sources.provider(option.sourceId) == null ||
                !stillBound(detail.subject.id, option.catalog)) continue
            if (snapshot.sourceCatalogs.any { catalog -> catalog.title.sourceId == option.sourceId &&
                    catalog.title.id == option.catalog.id && catalog.title.url == option.catalog.url &&
                    (projectedEpisodeMembers[option.sourceId]?.takeIf { it.first === catalog }?.second
                        ?.contains(option.episode) ?: (option.episode in catalog.episodes)) }) visit(option)
        }
    }

    /** The chooser and automatic recovery share the same exact episode lines.
     * A manual choice is tried first; manual non-number mappings stay exact. */
    internal fun confirmedPlaybackLines(episodeId: String,
        snapshot: AnimeScreenState = mutableState.value): List<AnimeEpisodeOption> {
        val lines = buildList<AnimeEpisodeOption> { forEachConfirmedLine(episodeId, snapshot) { add(it) } }
        return if (lines.size < 2) lines else lines.distinctBy(::optionKey)
    }

    internal fun episodeAvailability(episodeId: String,
        snapshot: AnimeScreenState = mutableState.value,
        confirmedDriveEpisodes: Set<String> = driveResults.value?.takeIf { it.first == snapshot.detail?.subject?.id }
            ?.second?.confirmedEpisodes.orEmpty(),
        fixedSource: String? = null): AnimeEpisodeAvailability {
        if (fixedSource == null && episodeId in confirmedDriveEpisodes) return AnimeEpisodeAvailability.MATCHED
        // The grid needs existence only. Keep live route and failure checks, but stop at
        // the first usable line instead of constructing the full chooser for each cell.
        var matched = false
        forEachConfirmedLine(episodeId, snapshot) {
            if (fixedSource != null && it.sourceId != fixedSource) return@forEachConfirmedLine
            matched = true
            if (recentPlaybackLineFailure(episodeId, it, snapshot) == null)
                return AnimeEpisodeAvailability.MATCHED
        }
        if (!matched) {
            val airDate = snapshot.detail?.episodesById?.get(episodeId)?.airDate
                ?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
            if (airDate != null && airDate >
                Instant.fromEpochMilliseconds(wallTimeMillis()).toLocalDateTime(TimeZone.currentSystemDefault()).date)
                return AnimeEpisodeAvailability.UPCOMING
        }
        if (snapshot.detailLoading || snapshot.sourceAggregationRunning || snapshot.episodeOptionsLoading)
            return AnimeEpisodeAvailability.CHECKING
        return if (matched) AnimeEpisodeAvailability.RECENTLY_FAILED else AnimeEpisodeAvailability.UNMATCHED
    }
    internal fun canAttemptPlaybackLine(episodeId: String, option: AnimeEpisodeOption,
        snapshot: AnimeScreenState = mutableState.value): Boolean {
        val subjectId = snapshot.detail?.subject?.id ?: return false
        val route = playbackHistoryRoute(option.sourceId) ?: return false
        if (playbackFailures.isEmpty()) return true
        return currentPlaybackFailure(PlaybackHistoryKey(subjectId, episodeId, optionKey(option), route))?.unsupported != true
    }

    internal fun hasAutomaticPlaybackLine(episodeId: String): Boolean = automaticPlaybackLines(episodeId).isNotEmpty()

    private fun automaticPlaybackLines(episodeId: String, snapshot: AnimeScreenState = mutableState.value,
        fixedSource: String? = snapshot.detail?.subject?.id?.let(::explicitPlaybackSource)) =
        confirmedPlaybackLines(episodeId, snapshot).filter {
            (fixedSource == null || it.sourceId == fixedSource) &&
                canAttemptPlaybackLine(episodeId, it, snapshot) && recentPlaybackLineFailure(episodeId, it, snapshot) == null
        }

    internal fun recentPlaybackLineFailure(episodeId: String, option: AnimeEpisodeOption,
        snapshot: AnimeScreenState = mutableState.value): String? {
        val subjectId = snapshot.detail?.subject?.id ?: return null
        val route = playbackHistoryRoute(option.sourceId) ?: return "线路配置暂不可用"
        if (playbackFailures.isEmpty()) return null
        return currentPlaybackFailure(PlaybackHistoryKey(subjectId, episodeId, optionKey(option), route))?.reason
    }

    internal fun samePlaybackLine(left: AnimeEpisodeOption, right: AnimeEpisodeOption): Boolean {
        if (left.sourceId != right.sourceId || left.catalog.id != right.catalog.id ||
            left.catalog.url != right.catalog.url) return false
        val a = left.episode
        val b = right.episode
        if (a.id != b.id || a.kind != b.kind || a.number != b.number || a.group != b.group ||
            a.edition != b.edition || a.playbackData != b.playbackData) return false
        // AGE uses content identity for its native episode ID. A catalog refresh
        // can rotate the signing query of the same media object while we resolve it.
        return a.url == b.url || (left.sourceId == "anime-age" &&
            animeContentIdentity(a.url) == animeContentIdentity(b.url))
    }

    private fun currentPlaybackLine(episodeId: String, expected: AnimeEpisodeOption): AnimeEpisodeOption? {
        val snapshot = mutableState.value
        val detail = snapshot.detail ?: return null
        val current = confirmedPlaybackLines(episodeId, snapshot)
            .singleOrNull { samePlaybackLine(it, expected) } ?: return null
        if (!stillBound(detail.subject.id, current.catalog)) return null
        return current.takeIf { snapshot.sourceCatalogs.any { catalog ->
            catalog.title.sourceId == current.sourceId && catalog.title.id == current.catalog.id &&
                catalog.title.url == current.catalog.url && current.episode in catalog.episodes
        } }
    }

    // Invalid saved routes are candidate failures, never a reason to abort the UI callback
    // or silently substitute a direct/system route while ordering other sources.
    private fun playbackHistoryRoute(sourceId: String): DownloadRouteSnapshot? = runCatching {
        if (sourceId == CLOUD_SOURCE || sourceId == CLOUD_SHARE_SOURCE) routing.snapshot(DownloadCategory.WEBDAV)
        else DownloadRoutingStore.activeSourceSnapshot(sourceId, DownloadCategory.ANIME)
    }.getOrNull()

    private fun playbackHistoryKey(subjectId: String, episodeId: String, option: AnimeEpisodeOption,
        route: DownloadRouteSnapshot? = playbackHistoryRoute(option.sourceId)) =
        route?.let { PlaybackHistoryKey(subjectId, episodeId, optionKey(option), it) }

    private fun networkOffline() = experience.usage.value.resources.networkAvailable == false

    private fun playbackNetworkClass(): String = when (experience.usage.value.resources.metered) {
        true -> "metered"
        false -> "unmetered"
        null -> "unknown"
    }

    private fun healthKeys(option: AnimeEpisodeOption, revision: String, route: DownloadRouteSnapshot,
        height: Int, network: String = playbackNetworkClass()): List<AnimeLineHealthKey> =
        listOf("", option.episode.group).distinct().map {
            animeLineHealthKey(option.sourceId, it, revision, route, height, network)
        }

    private fun lineHealthEstimate(option: AnimeEpisodeOption, route: DownloadRouteSnapshot?,
        height: Int, network: String): AnimeLineHealth? {
        val revision = discoverySourceRevision(option.sourceId) ?: return null
        if (route == null) return null
        val keys = healthKeys(option, revision, route, height, network)
        val group = lineHealth.estimate(keys.last())
        // Address-only history on a group must not hide real startup evidence on its source.
        if (keys.size == 1 || group?.hasPlaybackHistory == true) return group
        val source = lineHealth.estimate(keys.first())
        return source?.takeIf { it.hasPlaybackHistory } ?: group ?: source
    }

    private fun healthOrder(health: AnimeLineHealth?): Double {
        if (health == null) return 0.0
        val samples = health.startupSucceeded + health.startupFailed
        val reliability = (2.0 * health.startupFailed - health.startupSucceeded) / (samples + 4.0)
        val stalls = (0.65 * health.earlyStallCount + 1.5 * health.earlyFailures) /
            (health.earlyPlaybackSamples + health.earlyFailures + 3.0)
        val sustained = (2.0 * health.sustainedPlaybackStalls -
            (health.sustainedPlaybackSamples - health.sustainedPlaybackStalls)) / (health.sustainedPlaybackSamples + 4.0)
        val latency = health.firstFrameP50Ms?.let { (it - 1_500L).coerceIn(-1_500L, 6_000L) / 10_000.0 }
            ?: health.addressP50Ms?.let { (it - 1_000L).coerceIn(-1_000L, 3_000L) / 20_000.0 } ?: 0.0
        return reliability + stalls + sustained + latency
    }

    private fun sourcePlaybackHealth(sourceId: String, route: DownloadRouteSnapshot?,
        height: Int, network: String): AnimeLineHealth? {
        val revision = discoverySourceRevision(sourceId) ?: return null
        if (route == null) return null
        return lineHealth.estimate(animeLineHealthKey(sourceId, "", revision, route, height, network))
    }

    private fun searchSourceOrder(sourceId: String): Double = healthOrder(sourcePlaybackHealth(sourceId,
        playbackHistoryRoute(sourceId), mutableState.value.settings.preferredSourceHeight, playbackNetworkClass()))

    internal fun playbackMeasurements(episodeId: String, option: AnimeEpisodeOption): AnimePlaybackMeasurements? =
        mutableState.value.detail?.subject?.id?.let { playbackHistoryKey(it, episodeId, option) }
            ?.let { currentPlaybackMeasurements(it, option) }

    /** A recent confirmed line for each source on this work. All fields come from that line. */
    internal fun workPlaybackMeasurements(snapshot: AnimeScreenState = state.value): Map<String, AnimeWorkPlaybackMeasurements> {
        val detail = snapshot.detail ?: return emptyMap()
        if (detail.subject.id != mutableState.value.detail?.subject?.id || playbackMeasurements.isEmpty()) return emptyMap()
        val episodes = detail.episodes.associateBy { it.id }
        val confirmedByEpisode = mutableMapOf<String, List<AnimeEpisodeOption>>()
        val samples = mutableMapOf<String, AnimeWorkPlaybackMeasurements>()
        val batch = snapshot.sourceMeasurements?.takeIf {
            it.subjectId == detail.subject.id && it.episodeId == null
        }
        val order = compareBy<AnimePlaybackMeasurements> {
            val playedAt = it.playbackObservedAt ?: 0L
            val mediaAt = it.mediaObservedAt ?: 0L
            if (playedAt > mediaAt) true else mediaAt > 0L && it.mediaVerified == true
        }.thenBy { it.playbackObservedAt != null }.thenBy { it.mediaFailure == null }
            .thenBy { it.mediaObservedAt ?: it.addressObservedAt ?: 0L }.thenBy { it.updatedAt }
        for ((key, receipt) in playbackMeasurements) {
            if (key.subjectId != detail.subject.id) continue
            val episode = episodes[key.episodeId] ?: continue
            val measurements = currentPlaybackMeasurements(key) ?: continue
            val sourceId = receipt.option.sourceId
            val progress = batch?.sources?.get(sourceId)
            if (progress != null && (episode.id != progress.episodeId ||
                    progress.lines.none { samePlaybackLine(it, receipt.option) })) continue
            val selected = samples[sourceId]
            if (selected != null && order.compare(measurements, selected.measurements) <= 0) continue
            val option = confirmedByEpisode.getOrPut(episode.id) { confirmedPlaybackLines(episode.id, snapshot) }
                .singleOrNull { samePlaybackLine(it, receipt.option) } ?: continue
            if (playbackHistoryKey(detail.subject.id, episode.id, option) != key) continue
            samples[sourceId] = AnimeWorkPlaybackMeasurements(episode, option, measurements)
        }
        return samples
    }

    private fun currentPlaybackMeasurements(key: PlaybackHistoryKey,
        option: AnimeEpisodeOption? = null): AnimePlaybackMeasurements? {
        val receipt = playbackMeasurements[key] ?: return null
        if (option != null && !samePlaybackLine(receipt.option, option)) return null
        val data = receipt.measurements
        val now = wallTimeMillis()
        val sameConditions = receipt.preferredHeight == mutableState.value.settings.preferredSourceHeight &&
            receipt.network == playbackNetworkClass()
        val frame = data.firstFrameObservedAt?.takeIf { sameConditions && now - it in 0L until 30 * 60_000L }
        val played = data.playbackObservedAt?.takeIf { sameConditions && now - it in 0L until 30 * 60_000L }
        val duration = data.durationObservedAt?.takeIf { now - it in 0L until 30 * 60_000L }
        val resolved = data.addressObservedAt?.takeIf { sameConditions && now - it in 0L until 5 * 60_000L }
        val media = data.mediaObservedAt?.takeIf { sameConditions && now - it in 0L until 5 * 60_000L &&
            data.mediaPreferredHeight == mutableState.value.settings.preferredSourceHeight }
        if (frame == null && played == null && duration == null && resolved == null && media == null) return null
        return data.copy(updatedAt = maxOf(frame ?: 0L, played ?: 0L, duration ?: 0L, resolved ?: 0L, media ?: 0L),
            width = data.width.takeIf { played != null }, height = data.height.takeIf { played != null },
            firstFrameMs = data.firstFrameMs.takeIf { frame != null }, firstFrameObservedAt = frame,
            measuredBytesPerSecond = data.measuredBytesPerSecond.takeIf { played != null },
            durationMs = data.durationMs.takeIf { duration != null },
            durationAssetId = data.durationAssetId.takeIf { duration != null }, durationObservedAt = duration,
            addressMs = data.addressMs.takeIf { resolved != null }, declaredQuality = data.declaredQuality.takeIf { resolved != null },
            playbackObservedAt = played, addressObservedAt = resolved,
            mediaObservedAt = media, mediaPreferredHeight = data.mediaPreferredHeight.takeIf { media != null },
            mediaHttpStatus = data.mediaHttpStatus.takeIf { media != null },
            mediaVerified = data.mediaVerified.takeIf { media != null },
            mediaFailure = data.mediaFailure.takeIf { media != null },
            mediaQuality = data.mediaQuality.takeIf { media != null },
            mediaHeaderHeight = data.mediaHeaderHeight.takeIf { media != null },
            mediaSampleBytesPerSecond = data.mediaSampleBytesPerSecond.takeIf { media != null },
            mediaSampleMs = data.mediaSampleMs.takeIf { media != null })
    }

    private fun storePlaybackMeasurements(key: PlaybackHistoryKey, option: AnimeEpisodeOption,
        update: (AnimePlaybackMeasurements) -> AnimePlaybackMeasurements) {
        val now = wallTimeMillis()
        val previous = currentPlaybackMeasurements(key, option)
        val measurements = update(previous ?: AnimePlaybackMeasurements(updatedAt = now))
        playbackMeasurements.remove(key)
        playbackMeasurements[key] = PlaybackMeasurementReceipt(option, measurements.copy(updatedAt = now),
            mutableState.value.settings.preferredSourceHeight, playbackNetworkClass())
        while (playbackMeasurements.size > 256) playbackMeasurements.remove(playbackMeasurements.keys.first())
        mutableState.update { it.copy(playbackMeasurementsRevision = it.playbackMeasurementsRevision + 1) }
    }

    internal fun rankedPlaybackLines(episodeId: String): List<AnimeEpisodeOption> {
        val subjectId = mutableState.value.detail?.subject?.id ?: return emptyList()
        // The source picker still offers every confirmed source when this work is pinned.
        return fairPlaybackOptions(subjectId, episodeId, automaticPlaybackLines(episodeId, fixedSource = null))
    }

    private fun preparedForEpisode(subjectId: String, episodeId: String): PreparedPlayback? =
        prepared?.takeIf { it.target.subjectId == subjectId && it.target.episodeId == episodeId && freshPreparation(it) }

    private suspend fun probePlaybackLine(
        episodeId: String,
        provider: AnimeProvider,
        catalog: AnimeSourceCatalog,
        line: AnimeEpisodeOption,
        revision: String,
        route: DownloadRouteSnapshot,
        onResolved: (elapsedMs: Long, quality: String?, observedAt: Long) -> Unit,
        current: () -> Boolean,
    ): PlaybackProbe? {
        if (!current()) return null
        val preferredHeight = mutableState.value.settings.preferredSourceHeight
        val network = playbackNetworkClass()
        fun sameConditions() = current() && preferredHeight == mutableState.value.settings.preferredSourceHeight &&
            network == playbackNetworkClass()
        var failure: Exception? = null
        val addresses = matchingOpeningAddresses(episodeId)
        val key = mutableState.value.detail?.subject?.id?.let { playbackHistoryKey(it, episodeId, line) }
        val warm = key?.let { addresses?.requests?.get(it)?.result }?.takeUnless { it.isCancelled }
        suspend fun fetchAddress(): OpeningAddress {
            val start = monotonicTimeMillis()
            val asset = provider.resolve(catalog, line.episode)
            return OpeningAddress(asset, (monotonicTimeMillis() - start).coerceAtLeast(0L), wallTimeMillis(), network)
        }
        val address = try { withTimeoutOrNull(8_000L) {
            val cached = warm?.await()?.takeIf { freshOpeningAddress(it) }
            cached ?: fetchAddress()
        } }
            catch (cancel: CancellationException) {
                currentCoroutineContext().ensureActive()
                if (!current()) return null
                failure = cancel
                null
            } catch (resolveFailure: Exception) { failure = resolveFailure; null }
        if (!sameConditions()) return null
        val addressAt = address?.observedAt ?: wallTimeMillis()
        val asset = address?.asset
        if (asset == null) {
            val code = (failure as? AnimeSourceException)?.httpStatus
            val definite = code in setOf(401, 403, 404, 410, 429)
            val reason = when (failure) {
                is TvtFunPlaybackException -> listOfNotNull(code?.let { "HTTP $it" },
                    "${failure.playbackPhase.label}失败").joinToString(" · ")
                null -> "本集取址超时"
                is LanercMediaSniffingUnsupported -> "此线路需要当前平台未支持的嗅探能力"
                is DownloadRouteException -> "本集网络线路暂不可用"
                is LanercCapabilityException -> failure.message
                else -> code?.let { "HTTP $it · 取址失败" } ?: "本集取址未完成，可重新取址"
            }
            return PlaybackProbe(addressAt, null, null,
                AnimeMediaPreflight(addressAt, code, if (definite) false else null, reason), preferredHeight)
        }
        if (asset.sourceId != line.sourceId || asset.sourceEpisodeId != line.episode.id ||
            asset.sourceRevision != revision || asset.route != route || asset.url.isBlank() ||
            asset.expiresAt?.let { it <= addressAt } == true) {
            return PlaybackProbe(addressAt, null, null, AnimeMediaPreflight(addressAt,
                failure = "本集地址身份、网络线路或有效期已变化，请重新取址"), preferredHeight)
        }
        val elapsed = requireNotNull(address).elapsedMs
        val selected = preferredSourceAsset(asset, line.episode, preferredHeight)
        val quality = declaredPlaybackQuality(selected)
        if (!sameConditions()) return null
        onResolved(elapsed, quality, addressAt)
        val media = try { inspectAnimeMediaBeforePlayback(selected, expectedDurationMs = referenceEpisodeDuration(episodeId)) }
            catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { AnimeMediaPreflight(wallTimeMillis(), failure = "本集未取得限量媒体样本") }
        return PlaybackProbe(addressAt, elapsed, quality, media, preferredHeight)
            .takeIf { sameConditions() }
    }

    private fun storePlaybackProbe(key: PlaybackHistoryKey, option: AnimeEpisodeOption, probe: PlaybackProbe) {
        val media = probe.media
        storePlaybackMeasurements(key, option) { it.copy(addressMs = probe.addressMs,
            declaredQuality = probe.declaredQuality, addressObservedAt = probe.addressObservedAt,
            mediaObservedAt = media.observedAt, mediaPreferredHeight = probe.preferredHeight,
            mediaHttpStatus = media.httpStatus, mediaVerified = media.verified,
            mediaFailure = media.failure, mediaQuality = media.quality,
            mediaHeaderHeight = media.headerHeight,
            mediaSampleBytesPerSecond = media.sampleBytesPerSecond, mediaSampleMs = media.elapsedMs) }
    }

    /** A source sheet can read bounded headers/manifest data without opening the player.
     * A failed HTTP request is evidence for this exact episode and route, never proof that a whole site is offline. */
    internal fun measureEpisodeSources(episodeId: String, force: Boolean = false, onlyLine: AnimeEpisodeOption? = null) {
        measureSources(episodeId, force, onlyLine)
    }

    internal fun measureWorkSources(force: Boolean = false) {
        measureSources(episodeId = null, force = force)
    }

    private fun measurementPhase(
        mediaVerified: Boolean?, mediaFailure: String?, mediaHttpStatus: Int?, addressMs: Long?,
    ): AnimeSourceMeasurementPhase = when {
        mediaVerified == true && mediaFailure != null -> AnimeSourceMeasurementPhase.MANIFEST_ONLY
        mediaVerified == true -> AnimeSourceMeasurementPhase.COMPLETE
        mediaVerified == false || (mediaHttpStatus ?: 0) >= 400 -> AnimeSourceMeasurementPhase.FAILED
        addressMs != null -> AnimeSourceMeasurementPhase.ADDRESS_ONLY
        else -> AnimeSourceMeasurementPhase.FAILED
    }

    private fun cachedMeasurement(target: SourceMeasurementTarget): Pair<AnimeSourceMeasurementPhase, String?> =
        target.lines.mapNotNull { line ->
            val receipt = playbackMeasurements(target.episodeId, line) ?: return@mapNotNull null
            val playedAt = receipt.playbackObservedAt
            if (playedAt != null && playedAt > (receipt.mediaObservedAt ?: 0L)) {
                AnimeSourceMeasurementPhase.COMPLETE to null
            } else if (receipt.mediaObservedAt != null || receipt.addressObservedAt != null) {
                val phase = measurementPhase(receipt.mediaVerified, receipt.mediaFailure, receipt.mediaHttpStatus, receipt.addressMs)
                phase to receipt.mediaFailure.takeUnless { phase == AnimeSourceMeasurementPhase.COMPLETE }
            } else null
        }.maxByOrNull { it.first.evidencePriority }
            ?: (AnimeSourceMeasurementPhase.UNAVAILABLE to "尚未取得本次线路结果。")

    private fun measureSources(episodeId: String?, force: Boolean, onlyLine: AnimeEpisodeOption? = null) {
        val snapshot = mutableState.value
        val detail = snapshot.detail ?: return
        openingAddresses?.mediaCheck?.cancel()
        if (sourceMeasurementsJob?.isActive == true) {
            if (snapshot.sourceMeasurements?.episodeId == episodeId &&
                snapshot.sourceMeasurements?.subjectId == detail.subject.id && onlyLine == null &&
                (!force || sourceMeasurementsUserRequested)) {
                sourceMeasurementsEnqueue?.invoke()
                return
            }
            cancelEpisodeSourceMeasurements()
        }
        if (!force && (playbackBusy() || snapshot.autoMatching)) return
        // A passive sample must not replace the completed report of a manual batch.
        val lastBatch = snapshot.sourceMeasurements
        if (!force && lastBatch != null && lastBatch.manual && !lastBatch.running &&
            lastBatch.subjectId == detail.subject.id && lastBatch.episodeId == episodeId) return
        val detailOwner = detailGeneration
        val generation = ++sourceMeasurementsGeneration
        val checkEveryLine = force && episodeId != null
        sourceMeasurementsUserRequested = force
        mutableState.update { it.copy(sourceMeasurements = AnimeSourceMeasurementBatch(
            detail.subject.id, episodeId, running = true, sources = emptyMap(), manual = force)) }
        sourceMeasurementsJob = scope.launch(start = CoroutineStart.LAZY) {
            fun current() = currentDetail(detailOwner, detail.subject.id) && sourceMeasurementsGeneration == generation
            fun report(sourceId: String, phase: AnimeSourceMeasurementPhase, reason: String? = null,
                lines: List<AnimeEpisodeOption>? = null) {
                if (!current()) return
                mutableState.update { state ->
                    val batch = state.sourceMeasurements ?: return@update state
                    val previous = batch.sources[sourceId] ?: return@update state
                    state.copy(sourceMeasurements = batch.copy(sources = batch.sources +
                        (sourceId to previous.copy(phase = phase, reason = reason, lines = lines ?: previous.lines))))
                }
            }
            fun reportLine(sourceId: String, option: AnimeEpisodeOption, measurement: AnimeSourceLineMeasurement) {
                if (!current()) return
                mutableState.update { state ->
                    val batch = state.sourceMeasurements ?: return@update state
                    val source = batch.sources[sourceId] ?: return@update state
                    if (option !in source.lineMeasurements) return@update state
                    val lines = source.lineMeasurements + (option to measurement)
                    val results = lines.values
                    val outcome = results.firstOrNull { it.phase == AnimeSourceMeasurementPhase.RUNNING }
                        ?: results.firstOrNull { it.phase == AnimeSourceMeasurementPhase.QUEUED }
                        ?: results.maxByOrNull { it.phase.evidencePriority }
                        ?: return@update state
                    val updated = source.copy(phase = outcome.phase, reason = outcome.reason, lineMeasurements = lines)
                    state.copy(sourceMeasurements = batch.copy(sources = batch.sources + (sourceId to updated)))
                }
            }
            suspend fun measureLine(target: SourceMeasurementTarget, option: AnimeEpisodeOption): Pair<PlaybackProbe?, String?> {
                val line = currentPlaybackLine(target.episodeId, option) ?: return null to "对应线路已变化，请重新测速。"
                val provider = sources.provider(line.sourceId) ?: return null to "来源已停用或移除。"
                val revision = discoverySourceRevision(line.sourceId) ?: return null to "来源版本已变化，请重新测速。"
                val key = playbackHistoryKey(detail.subject.id, target.episodeId, line) ?: return null to "网络线路配置不可用。"
                val catalog = mutableState.value.sourceCatalogs.firstOrNull {
                    it.title.sourceId == line.sourceId && it.title.id == line.catalog.id && it.title.url == line.catalog.url
                } ?: return null to "来源目录已变化，请重新测速。"
                val probe = probePlaybackLine(target.episodeId, provider, catalog, line, revision, key.route, onResolved = { elapsed, quality, at ->
                    storePlaybackMeasurements(key, line) { it.copy(addressMs = elapsed,
                        declaredQuality = quality, addressObservedAt = at) }
                }) {
                    current() && discoverySourceRevision(line.sourceId) == revision &&
                        playbackHistoryRoute(line.sourceId) == key.route && currentPlaybackLine(target.episodeId, line) != null
                } ?: return null to "线路或画质设置已变化，请重新测速。"
                storePlaybackProbe(key, line, probe)
                return probe to null
            }
            try {
                coroutineScope {
                    // Late-arriving lines from one source join its existing lane.
                    // Passive sampling keeps its single shared slot and busy checks.
                    val passiveSlot = Semaphore(1)
                    val manualSlots = mutableMapOf<String, Semaphore>()
                    val manualCheck = if (force) ManualAnimeMeasurement() else kotlin.coroutines.EmptyCoroutineContext
                    val limited = mutableSetOf<String>()
                    val scheduled = mutableMapOf<String, MutableSet<String>>()
                    fun enqueue() {
                        if (!current()) return
                        val latest = mutableState.value
                        if (!sourceMeasurementsUserRequested && (playbackBusy() || latest.autoMatching)) return
                        val sourceIds = if (onlyLine != null) listOf(onlyLine.sourceId) else latest.sourceBindings
                            .filter { it.subjectId == detail.subject.id }.map { it.catalog.sourceId }.distinct()
                        // Work samples remain source-specific; an episode request never borrows another episode.
                        val targets = linkedMapOf<String, SourceMeasurementTarget>()
                        val episodes = if (episodeId != null) latest.detail?.episodes.orEmpty().filter { it.id == episodeId }
                            else latest.detail?.episodes.orEmpty().sortedBy { it.kind != AnimeEpisodeKind.MAIN }
                        for (episode in episodes) {
                            if (targets.keys.containsAll(sourceIds)) break
                            val options = confirmedPlaybackLines(episode.id, latest).filter {
                                it.sourceId in sourceIds && it.sourceId !in targets &&
                                    (onlyLine == null || samePlaybackLine(it, onlyLine))
                            }
                            fairPlaybackOptions(detail.subject.id, episode.id, options).groupBy { it.sourceId }.forEach { (id, lines) ->
                                targets[id] = SourceMeasurementTarget(episode.id, when {
                                    checkEveryLine -> lines
                                    force -> lines.take(2)
                                    else -> lines.take(1)
                                })
                            }
                        }
                        val pending = targets.filterKeys { checkEveryLine || it !in scheduled }.mapValues { (id, target) ->
                            val cachedSuccess = !sourceMeasurementsUserRequested && target.lines.any {
                                playbackMeasurements(target.episodeId, it)?.let { sample ->
                                    (sample.playbackObservedAt ?: 0L) > (sample.mediaObservedAt ?: 0L) ||
                                        sample.mediaVerified == true && sample.mediaFailure == null &&
                                        (sample.mediaQuality != null || sample.mediaHeaderHeight != null || sample.mediaSampleBytesPerSecond != null)
                                } == true
                            }
                            target.copy(lines = if (cachedSuccess) emptyList() else target.lines.filter {
                                optionKey(it) !in scheduled[id].orEmpty() &&
                                    (sourceMeasurementsUserRequested ||
                                        playbackMeasurements(target.episodeId, it)?.mediaObservedAt == null)
                            })
                        }.filterValues { it.lines.isNotEmpty() }
                        val previous = latest.sourceMeasurements?.sources.orEmpty()
                        val progress = sourceIds.associateWith { id ->
                            val newlyQueued = pending[id]?.takeIf { checkEveryLine }
                            if (newlyQueued != null) {
                                val prior = previous[id]
                                val lines = prior?.lineMeasurements.orEmpty() + newlyQueued.lines.associateWith {
                                    AnimeSourceLineMeasurement(AnimeSourceMeasurementPhase.QUEUED)
                                }
                                return@associateWith AnimeSourceMeasurementProgress(newlyQueued.episodeId,
                                    prior?.phase?.takeIf { it == AnimeSourceMeasurementPhase.RUNNING }
                                        ?: AnimeSourceMeasurementPhase.QUEUED,
                                    lines = lines.keys.toList(), lineMeasurements = lines)
                            }
                            previous[id]?.takeIf { id in scheduled } ?: run {
                                val target = targets[id]
                                val extension = latest.sourceExtensions.firstOrNull { it.id == id }
                                val (phase, reason) = when {
                                    id in pending -> AnimeSourceMeasurementPhase.QUEUED to null
                                    target != null -> cachedMeasurement(target)
                                    extension != null && (!extension.installed || !extension.enabled) ->
                                        AnimeSourceMeasurementPhase.UNAVAILABLE to "来源已停用，启用后可探测。"
                                    latest.sourceAggregation[id]?.superseded == true ->
                                        AnimeSourceMeasurementPhase.UNAVAILABLE to latest.sourceAggregation[id]?.message
                                    latest.sourceCatalogErrors[id] != null ->
                                        AnimeSourceMeasurementPhase.UNAVAILABLE to "目录读取失败，展开来源可重试。"
                                    latest.sourceCatalogs.none { it.title.sourceId == id } ->
                                        AnimeSourceMeasurementPhase.WAITING_CATALOG to "来源目录就绪后自动探测。"
                                    else -> AnimeSourceMeasurementPhase.NO_EPISODE to
                                        if (episodeId == null) "该来源还没有已对应的剧集。" else "本集还没有已对应的线路。"
                                }
                                AnimeSourceMeasurementProgress(target?.episodeId, phase, reason, target?.lines.orEmpty())
                            }
                        }
                        mutableState.update { it.copy(sourceMeasurements = AnimeSourceMeasurementBatch(
                            detail.subject.id, episodeId, running = true, sources = progress, manual = force)) }
                        pending.forEach { (sourceId, target) ->
                            scheduled.getOrPut(sourceId) { mutableSetOf() }.addAll(target.lines.map(::optionKey))
                            val permits = if (force) manualSlots.getOrPut(sourceId) { Semaphore(1) } else passiveSlot
                            launch(manualCheck) {
                                val measured = mutableListOf<AnimeEpisodeOption>()
                                var best = AnimeSourceMeasurementPhase.UNAVAILABLE
                                var outcomeReason: String? = null
                                for (option in target.lines) {
                                    if (!current()) return@launch
                                    val (probe, reason) = permits.withPermit {
                                        if (!current()) return@withPermit null to "此线路检查已停止。"
                                        if (sourceId in limited) return@withPermit null to "来源暂时限制了请求，请稍后重试。"
                                        if (checkEveryLine) reportLine(sourceId, option,
                                            AnimeSourceLineMeasurement(AnimeSourceMeasurementPhase.RUNNING))
                                        else report(sourceId, AnimeSourceMeasurementPhase.RUNNING)
                                        try {
                                            measureLine(target, option).also { result ->
                                                if (force && result.first?.media?.httpStatus == 429) limited += sourceId
                                            }
                                        } catch (cancel: CancellationException) {
                                            currentCoroutineContext().ensureActive()
                                            null to "此线路检查已中止，可重新测速。"
                                        } catch (_: Exception) { null to "此线路检查未完成，可重新测速。" }
                                    }
                                    if (checkEveryLine) {
                                        val measurement = if (probe != null) {
                                            val sample = probe.media
                                            AnimeSourceLineMeasurement(
                                                measurementPhase(sample.verified, sample.failure, sample.httpStatus, probe.addressMs),
                                                sample.failure,
                                            )
                                        } else AnimeSourceLineMeasurement(AnimeSourceMeasurementPhase.UNAVAILABLE, reason)
                                        reportLine(sourceId, option, measurement)
                                    } else if (probe != null) {
                                        measured += option
                                        val sample = probe.media
                                        val phase = measurementPhase(sample.verified, sample.failure, sample.httpStatus, probe.addressMs)
                                        if (phase.evidencePriority > best.evidencePriority) {
                                            best = phase
                                            outcomeReason = sample.failure.takeUnless { phase == AnimeSourceMeasurementPhase.COMPLETE }
                                        }
                                        if (phase == AnimeSourceMeasurementPhase.COMPLETE &&
                                            (sample.quality != null || sample.headerHeight != null || sample.sampleBytesPerSecond != null)) break
                                    } else if (best == AnimeSourceMeasurementPhase.UNAVAILABLE) {
                                        outcomeReason = reason
                                    }
                                }
                                if (!checkEveryLine) report(sourceId, best, outcomeReason, lines = measured.takeIf { it.isNotEmpty() })
                            }
                        }
                    }
                    sourceMeasurementsEnqueue = ::enqueue
                    enqueue()
                    // A manual click also owns sources that finish associating during this batch.
                    if (sourceMeasurementsUserRequested && (mutableState.value.sourceAggregationRunning ||
                            mutableState.value.episodeOptionsLoading)) {
                        mutableState.first { !current() || (!it.sourceAggregationRunning && !it.episodeOptionsLoading) }
                        enqueue()
                    }
                }
            } finally {
                if (current()) {
                    sourceMeasurementsJob = null
                    sourceMeasurementsEnqueue = null
                    sourceMeasurementsUserRequested = false
                    mutableState.update { it.copy(sourceMeasurements = it.sourceMeasurements?.copy(running = false)) }
                }
            }
        }
        sourceMeasurementsJob?.start()
    }

    internal fun cancelEpisodeSourceMeasurements(clearProgress: Boolean = false) {
        val job = sourceMeasurementsJob
        if (job == null && !clearProgress) return
        ++sourceMeasurementsGeneration
        sourceMeasurementsEnqueue = null
        sourceMeasurementsUserRequested = false
        sourceMeasurementsJob = null
        job?.cancel()
        mutableState.update { state -> state.copy(sourceMeasurements = if (clearProgress) null else
            state.sourceMeasurements?.let { batch -> batch.copy(running = false,
                sources = batch.sources.mapValues { (_, progress) ->
                    if (progress.phase.checking)
                        progress.copy(phase = AnimeSourceMeasurementPhase.CANCELLED, reason = "已停止，可重新测速。",
                            lineMeasurements = progress.lineMeasurements.mapValues { (_, line) ->
                                if (line.phase.checking) AnimeSourceLineMeasurement(AnimeSourceMeasurementPhase.CANCELLED)
                                else line
                            })
                    else progress
                }) }) }
    }

    private fun declaredPlaybackQuality(asset: AnimePlaybackAsset): String? = asset.resolutions
        .singleOrNull { it.url == asset.url && it.headers == asset.headers }?.label
        ?.let(::animeDeclaredHeight)?.let { "${it}p" }

    private fun currentPlaybackFailure(key: PlaybackHistoryKey): AnimePlaybackFailure? {
        val receipt = playbackFailures[key] ?: return null
        val validFor = when {
            receipt.failure.unsupported -> 30 * 60_000L
            listOf("HTTP 401", "HTTP 403", "HTTP 404", "HTTP 410").any { it in receipt.failure.reason } -> 5 * 60_000L
            else -> 60_000L
        }
        return receipt.failure.takeIf { wallTimeMillis() - receipt.observedAt in 0L until validFor }
    }

    private fun rememberPlaybackFailure(key: PlaybackHistoryKey, failure: AnimePlaybackFailure) {
        // A disconnected device provides no evidence that a particular line is broken.
        if (networkOffline() && !failure.unsupported) return
        playbackFailures.remove(key)
        playbackFailures[key] = PlaybackFailureReceipt(failure, wallTimeMillis())
        while (playbackFailures.size > 256) playbackFailures.remove(playbackFailures.keys.first())
    }

    private fun rememberPlaybackAttempt(key: PlaybackHistoryKey, sourceId: String) {
        val sequence = ++playbackAttemptSequence
        playbackAttemptOrder.remove(key)
        playbackAttemptOrder[key] = sequence
        val sourceKey = key.copy(candidate = sourceId)
        playbackSourceAttemptOrder.remove(sourceKey)
        playbackSourceAttemptOrder[sourceKey] = sequence
        while (playbackAttemptOrder.size > 256) playbackAttemptOrder.remove(playbackAttemptOrder.keys.first())
        while (playbackSourceAttemptOrder.size > 256) playbackSourceAttemptOrder.remove(playbackSourceAttemptOrder.keys.first())
    }

    private fun rememberWorkingSource(owner: ActivePlayback, snapshot: AnimePlayerState, observedAt: Long) {
        val sourceId = owner.option.sourceId
        val revision = discoverySourceRevision(sourceId) ?: return
        val network = playbackNetworkClass()
        if (owner.localMedia != null || owner.asset.sourceRevision != revision ||
            owner.asset.route != playbackHistoryRoute(sourceId) || owner.healthNetwork?.let { it != network } == true) return
        owner.sourceReceiptSaved = true
        val subjectId = owner.detail.subject.id
        recentPlaybackSources.remove(subjectId)
        val option = owner.option
        playbackHistoryKey(subjectId, owner.episode.id, option)?.let(playbackFailures::remove)
        recentPlaybackSources[subjectId] = PlaybackSourceReceipt(sourceId, revision, owner.asset.route, network, observedAt,
            option.catalog.id, option.catalog.url, option.episode.group, option.episode.edition)
        if (recentPlaybackSources.size > 128) recentPlaybackSources.remove(recentPlaybackSources.keys.first())
        if (owner.healthFirstFrame == null && snapshot.firstFrameRendered == null && owner.healthKeys.isNotEmpty() &&
            (snapshot.receivedNetworkBytes ?: 0L) > 0L && sustainedNetworkCurrent(owner) &&
            owner.healthPreferredHeight == mutableState.value.settings.preferredSourceHeight &&
            owner.libraryEpoch == library.state.value.restoreEpoch && currentPlaybackLine(owner.episode.id, option) != null) {
            val latency = owner.nativeAdvanceMs.takeIf { owner.timeNativeStartup }
            owner.healthKeys.forEach { lineHealth.recordPlayableOutput(it, latency) }
        }
        val evidence = startupHealthEvidence ?: return
        val stalled = evidence.owner
        startupHealthEvidence = null
        if (!evidence.originResponded || owner.intent == null || owner.intent !== stalled.intent ||
            owner.episode.id != stalled.episode.id ||
            samePlaybackLine(owner.option, stalled.option) || stalled.playbackStarted ||
            stalled.libraryEpoch != owner.libraryEpoch || stalled.healthNetwork != network ||
            stalled.asset.route != owner.asset.route || stalled.asset.route != playbackHistoryRoute(stalled.option.sourceId) ||
            stalled.asset.sourceRevision != discoverySourceRevision(stalled.option.sourceId)) return
        // Neither a timer nor a cached address proves failure: the original media origin
        // answered near the deadline, and a different exact line then played on the same route.
        val keys = if (sourceId == stalled.option.sourceId) stalled.healthKeys.drop(1) else stalled.healthKeys
        keys.forEach(lineHealth::recordStartupFailure)
    }

    private fun currentWorkingSource(subjectId: String): PlaybackSourceReceipt? =
        recentPlaybackSources[subjectId]?.takeIf {
            monotonicTimeMillis() - it.observedAt in 0L until 30 * 60_000L &&
                it.route == playbackHistoryRoute(it.sourceId) && it.revision == discoverySourceRevision(it.sourceId) &&
                it.network == playbackNetworkClass()
        }

    private fun observePlaybackMeasurements(owner: ActivePlayback, snapshot: AnimePlayerState, now: Long, stableFor: Long) {
        if (owner.localMedia != null || snapshot.hasVideoTracks == false) return
        val comparable = owner.healthNetwork == playbackNetworkClass() &&
            owner.healthPreferredHeight == mutableState.value.settings.preferredSourceHeight
        val firstFrame = snapshot.firstFrameAtMillis?.let { (it - owner.openedAt).takeIf { elapsed -> elapsed >= 0L } }
        val recordFirstFrame = comparable && firstFrame != null && !owner.firstFrameMeasurementSaved
        val visible = foreground || snapshot.inPictureInPicture
        val sampled = if (comparable && visible && snapshot.playWhenReady && !snapshot.playbackSuppressed)
            owner.transferWindow.observe(now, snapshot.receivedNetworkBytes) else null
        val oldSpeed = owner.measuredDownloadSpeed
        val speedChanged = sampled != null && (oldSpeed == null || now - owner.lastSteadyMeasurementAt >= 8_000L &&
            kotlin.math.abs(sampled - oldSpeed) > maxOf(1_024L, oldSpeed / 5))
        val videoOutput = snapshot.firstFrameRendered == true || snapshot.firstFrameRendered == null && owner.playbackStarted
        val width = snapshot.videoWidth?.takeIf { videoOutput && it > 0 }
        val height = snapshot.videoHeight?.takeIf { videoOutput && it > 0 }
        val size = if (width != null && height != null) width to height else null
        val sizeChanged = size != null && size != owner.measuredVideoSize
        val recordHealthHeight = comparable && visible && !owner.savedHealthHeight && stableFor >= 8_000L && height != null
        val recordSteady = comparable && visible && stableFor >= 2_000L && (sizeChanged || speedChanged ||
            owner.lastSteadyMeasurementAt < 0L || now - owner.lastSteadyMeasurementAt >= 5 * 60_000L)
        val duration = snapshot.durationMs.takeIf { it > 0L && owner.playbackStarted &&
            snapshot.phase == AnimePlayerPhase.READY }
        val recordDuration = duration != null && duration != owner.measuredDurationMs
        if (!recordFirstFrame && !recordSteady && !recordDuration && !recordHealthHeight) return
        if (owner.asset.sourceRevision != discoverySourceRevision(owner.option.sourceId)) return
        val key = playbackHistoryKey(owner.detail.subject.id, owner.episode.id, owner.option)
            ?.takeIf { it.route == owner.asset.route } ?: return
        if (currentPlaybackLine(owner.episode.id, owner.option) == null) return
        if (recordHealthHeight && height != null) {
            owner.savedHealthHeight = true
            owner.healthKeys.forEach { lineHealth.recordDecodedHeight(it, height) }
        }
        if (!recordFirstFrame && !recordSteady && !recordDuration) return
        if (recordFirstFrame) owner.firstFrameMeasurementSaved = true
        if (recordSteady) {
            owner.lastSteadyMeasurementAt = now
            if (size != null) owner.measuredVideoSize = size
            if (sampled != null) owner.measuredDownloadSpeed = sampled
        }
        if (recordDuration) owner.measuredDurationMs = duration
        val observedAt = wallTimeMillis()
        storePlaybackMeasurements(key, owner.option) {
            it.copy(width = size?.first?.takeIf { recordSteady } ?: it.width,
                height = size?.second?.takeIf { recordSteady } ?: it.height,
                firstFrameMs = if (recordFirstFrame) firstFrame else it.firstFrameMs,
                firstFrameObservedAt = if (recordFirstFrame) observedAt else it.firstFrameObservedAt,
                measuredBytesPerSecond = if (recordSteady) owner.measuredDownloadSpeed else it.measuredBytesPerSecond,
                playbackObservedAt = if (recordSteady) observedAt else it.playbackObservedAt,
                durationMs = if (recordDuration) duration else it.durationMs,
                durationAssetId = if (recordDuration) owner.asset.id else it.durationAssetId,
                durationObservedAt = if (recordDuration) observedAt else it.durationObservedAt)
        }
    }

    private fun playableEvidence(sample: AnimePlaybackMeasurements?): Boolean = sample != null &&
        (sample.playbackObservedAt != null || sample.firstFrameObservedAt != null ||
            sample.mediaVerified == true && sample.mediaFailure == null)

    private fun lineCooling(key: PlaybackHistoryKey?, sample: AnimePlaybackMeasurements?): Boolean =
        key?.let(::currentPlaybackFailure) != null || sample?.mediaVerified == false &&
            maxOf(sample.playbackObservedAt ?: 0L, sample.firstFrameObservedAt ?: 0L) < (sample.mediaObservedAt ?: 0L)

    private fun measuredSourceHeight(sample: AnimePlaybackMeasurements?): Int? = sample?.height ?: sample
        ?.takeIf { it.mediaVerified == true && it.mediaFailure == null }
        ?.let { it.mediaHeaderHeight ?: it.mediaQuality?.let(::animeDeclaredHeight) }

    /** Prefer the greatest usable height within the viewer's target. Among only taller
     * alternatives the nearest rendition is the fallback, as in the rendition chooser. */
    private fun qualityOrder(height: Int?, target: Int): Int = when {
        height == null -> Int.MIN_VALUE
        target > 0 && height > target -> -height
        else -> height
    }

    /** Reading a completed request only orders attempts. The winning address is revalidated by the resolver. */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private fun readyOpeningAsset(owner: OpeningAddresses?, key: PlaybackHistoryKey?, option: AnimeEpisodeOption,
        preferredHeight: Int): AnimePlaybackAsset? {
        if (owner == null || key == null) return null
        val request = owner.requests[key]?.takeIf { it.sourceId == option.sourceId }?.result ?: return null
        if (!request.isCompleted || request.isCancelled) return null
        val address = request.getCompleted()
        val asset = address.asset
        if (!freshOpeningAddress(address) || asset.sourceId != option.sourceId ||
            asset.sourceEpisodeId != option.episode.id || asset.sourceRevision != discoverySourceRevision(option.sourceId) ||
            asset.route != key.route) return null
        return preferredSourceAsset(asset, option.episode, preferredHeight).takeIf { it.url.isNotBlank() && animePlaybackFormatSupported(it) }
    }

    /** Choose the best episode line inside each source, then compare those sources on like-for-like
     * evidence. Each source gets a turn before extra mirrors in the same tier take the remaining slots. */
    private fun fairPlaybackOptions(subjectId: String, episodeId: String,
        options: List<AnimeEpisodeOption>, preferContinuity: Boolean = true,
        resolvedHeights: Map<AnimeEpisodeOption, Int?> = emptyMap(), warmed: PreparedPlayback? = null): List<AnimeEpisodeOption> {
        val explicit = if (preferContinuity) explicitPlaybackSource(subjectId) else null
        val recent = if (preferContinuity) currentWorkingSource(subjectId) else null
        val resumed = if (preferContinuity) library.progressFor(subjectId, episodeId)?.takeIf {
            !it.completed && it.localDownloadId == null
        }?.sourceId else null
        val routes = options.map { it.sourceId }.distinct().associateWith(::playbackHistoryRoute)
        val historyKeys = options.associateWith { playbackHistoryKey(subjectId, episodeId, it, routes[it.sourceId]) }
        val samples = options.associateWith { option ->
            historyKeys[option]?.let { currentPlaybackMeasurements(it, option) }
        }
        val height = mutableState.value.settings.preferredSourceHeight
        val network = playbackNetworkClass()
        val opening = matchingOpeningAddresses(episodeId)?.takeIf { it.subjectId == subjectId }
        val readyAssets = options.mapNotNull { line ->
            readyOpeningAsset(opening, historyKeys[line], line, height)?.let { asset -> line to asset }
        }.toMap()
        val warmLine = warmed?.takeIf { ready -> ready.target.subjectId == subjectId && ready.target.episodeId == episodeId &&
            ready.target.network == network && ready.target.preferredHeight == height && ready.target.route == routes[ready.target.option.sourceId] &&
            ready.target.revision == discoverySourceRevision(ready.target.option.sourceId) && monotonicTimeMillis() < ready.validUntil &&
            ready.asset.expiresAt?.let { it > wallTimeMillis() } != false
        }?.let { ready -> options.firstOrNull { samePlaybackLine(it, ready.target.option) } }
        val warmHeight = if (warmed != null && warmLine != null) {
            val rendition = preferredSourceAsset(warmed.asset, warmLine.episode, height)
            declaredPlaybackQuality(rendition)?.let(::animeDeclaredHeight)
        } else null
        val warmMedia = warmed?.decoderAsset != null || (warmed?.cacheResult?.bufferedDurationMs ?: 0L) > 0L
        val health = options.associateWith { lineHealthEstimate(it, historyKeys[it]?.route, height, network) }
        val sourceHealth = routes.mapValues { (id, route) ->
            sourcePlaybackHealth(id, route, height, network)?.takeIf { it.hasPlaybackHistory }
        }
        val lastLine = recent?.let { previous -> options.firstOrNull(previous::matches) }
        val recentHealth = lastLine?.let(health::get)
        val lastSource = lastLine?.sourceId
        val lastSourceHealth = lastSource?.let(sourceHealth::get)
        // During admission, a current, reusable address can start now. When comparing the
        // final ready batch, every resolved candidate has a key, even for an unlabelled master.
        val availability = compareByDescending<AnimeEpisodeOption> {
            it in resolvedHeights || it in readyAssets || it == warmLine
        }.thenByDescending { playableEvidence(samples[it]) || it == warmLine && warmMedia }
        val quality = compareByDescending<AnimeEpisodeOption> { qualityOrder(measuredSourceHeight(samples[it]), height) }
            .thenByDescending { line -> qualityOrder(resolvedHeights[line] ?: readyAssets[line]?.let(::declaredPlaybackQuality)?.let(::animeDeclaredHeight)
                ?: warmHeight.takeIf { line == warmLine } ?: samples[line]?.declaredQuality?.let(::animeDeclaredHeight)
                ?: health[line]?.decodedHeightP50, height) }
            .thenByDescending { it == warmLine && warmMedia }
        val lineOrder = compareBy<AnimeEpisodeOption> { health[it]?.repeatedPlaybackTrouble == true }
            .then(availability).then(quality)
            .thenByDescending { health[it]?.startsNoticeablyFasterThan(recentHealth) == true }
            .thenByDescending { recent?.matches(it) == true }
            .thenBy { healthOrder(health[it]) }
            .thenBy { samples[it]?.firstFrameMs ?: Long.MAX_VALUE }
            .thenByDescending { samples[it]?.measuredBytesPerSecond ?: 0L }
            .thenBy { samples[it]?.addressMs ?: Long.MAX_VALUE }
            .thenBy { dev.mangaflow.anime.sources.animePlaybackParserPriority(it.sourceId, it.episode) }
            .thenBy { historyKeys[it]?.let(playbackAttemptOrder::get) ?: Long.MIN_VALUE }
        val sourceOrder = compareByDescending<AnimeEpisodeOption> { it.sourceId == explicit }
            .then(availability)
            .thenBy { sourceHealth[it.sourceId]?.repeatedPlaybackTrouble == true }
            .then(quality)
            .thenByDescending { sourceHealth[it.sourceId]?.startsNoticeablyFasterThan(lastSourceHealth) == true ||
                health[it]?.startsNoticeablyFasterThan(recentHealth) == true }
            .thenByDescending { it.sourceId == lastSource }
            .thenBy { healthOrder(sourceHealth[it.sourceId]) }
            .thenByDescending { it.sourceId == resumed }
            .then(lineOrder)
            .thenBy { historyKeys[it]?.copy(candidate = it.sourceId)?.let(playbackSourceAttemptOrder::get) ?: Long.MIN_VALUE }
            .thenBy { it.sourceId }
        val tiers = options.groupBy { option -> when {
            lineCooling(historyKeys[option], samples[option]) -> 2
            option.sourceId != explicit && health[option]?.repeatedPlaybackTrouble == true -> 1
            else -> 0
        } }
        return (0..2).flatMap { tier ->
            val sources = tiers[tier].orEmpty().groupBy { it.sourceId }.values
                .map { it.sortedWith(lineOrder) }.sortedWith { a, b -> sourceOrder.compare(a.first(), b.first()) }
            buildList {
                repeat(sources.maxOfOrNull { it.size } ?: 0) { mirror ->
                    sources.forEach { lines -> lines.getOrNull(mirror)?.let(::add) }
                }
            }
        }
    }

    /** Wait for progressive discovery, never cancel the other sources when one can start. */
    private fun autoAssociateAndPlay(episodeId: String, attempted: Set<String> = emptySet(),
        lastFailure: AnimePlaybackFailure? = null, recoverySourceId: String? = null, includeDrive: Boolean = false) {
        val detail = mutableState.value.detail ?: return
        val episode = detail.episodes.firstOrNull { it.id == episodeId } ?: return
        clearPreparation()
        val owner = detailGeneration
        val generation = autoPlayGeneration
        ++resolveGeneration
        resolveJob?.cancel()
        if (downloadsOwner.isInitialized()) downloads.protectPlayback(active?.localMedia?.downloadId)
        pending = null
        cancelPendingResume()
        val exactSavedPosition = hasExactSavedPosition(episode)
        val fixedSource = explicitPlaybackSource(detail.subject.id)
        mutableState.update { it.copy(resolving = true, autoMatching = true,
            pendingPlayback = null, playbackTarget = AnimePlaybackTarget(episode,
                sourceName = fixedSource?.let(::playbackSourceName), sourceId = fixedSource,
                exactSavedPosition = exactSavedPosition, recoveringPlayback = recoveryFor(episode) != null)) }
        autoPlayJob = scope.launch {
            try {
                library.awaitLoaded(); sources.extensions.ready.await()
                if (generation != autoPlayGeneration || !currentDetail(owner, detail.subject.id)) return@launch
                fun nextLineAvailable(snapshot: AnimeScreenState) =
                    automaticPlaybackLines(episodeId, snapshot, fixedSource).any { optionKey(it) !in attempted &&
                        (fixedSource != null || recoverySourceId == null || it.sourceId == recoverySourceId ||
                            snapshot.settings.automaticSourceRecovery) }
                val onlySourceId = fixedSource ?: recoverySourceId?.takeUnless { library.state.value.settings.automaticSourceRecovery }
                fun searching(snapshot: AnimeScreenState) = snapshot.episodeOptionsLoading ||
                    if (onlySourceId == null) snapshot.sourceAggregationRunning
                    else snapshot.sourceAggregation[onlySourceId]?.phase?.checking == true
                // The persisted mapping is only a hint. Require a live match from the
                // current drive account before offering it to this original play request.
                val media = cloud?.takeIf { includeDrive && fixedSource == null &&
                    episodeId in library.state.value.confirmedCloudMappings[episode.subjectId].orEmpty() &&
                    it.accounts.accounts.value.any(CloudAccount::enabled) }
                fun driveReady() = media != null && explicitPlaybackSource(episode.subjectId) == null &&
                    driveSelection(episode)?.confirmed == true
                val waitingSince = monotonicTimeMillis()
                suspend fun awaitLines(): AnimeScreenState {
                    // Share one drive deadline across the initial lookup and the existing
                    // online retry. A slow scan must never delay a playable online line.
                    val remaining = ANIME_DRIVE_LOOKUP_MS - (monotonicTimeMillis() - waitingSince)
                    if (media != null && remaining > 0L) {
                        val scan = combine(driveResults, media.accounts.accounts) { result, accounts ->
                            val files = result?.takeIf { it.first == episode.subjectId }?.second
                            val matched = episodeId in files?.confirmedEpisodes.orEmpty()
                            matched to pendingDriveScan(files, accounts)
                        }.distinctUntilChanged()
                        val available = withTimeoutOrNull(remaining) {
                            combine(state, scan) { screen, (matched, pendingScan) ->
                                screen.takeIf {
                                    nextLineAvailable(screen) || matched && driveReady() ||
                                        !searching(screen) && (!pendingScan || canRetryPlaybackDiscovery(screen, onlySourceId))
                                }
                            }.first { it != null }
                        }
                        if (available != null) return available
                    }
                    return state.first { nextLineAvailable(it) || !searching(it) }
                }
                startSourceAggregation(detail, episodeId = episodeId)
                var ready = awaitLines()
                if (generation != autoPlayGeneration || !currentDetail(owner, detail.subject.id)) return@launch
                if (!nextLineAvailable(ready) && !driveReady() && canRetryPlaybackDiscovery(ready, onlySourceId)) {
                    playbackDiscoveryRetried = true
                    startSourceAggregation(detail, retryFailed = true, episodeId = episodeId, onlySourceId = onlySourceId)
                    ready = awaitLines()
                }
                if (generation != autoPlayGeneration || !currentDetail(owner, detail.subject.id)) return@launch
                if (nextLineAvailable(ready)) {
                    autoPlaybackDeadline += monotonicTimeMillis() - waitingSince
                    resolveAndPlay(episodeId, attempted = attempted, recoverySourceId = recoverySourceId)
                } else if (driveReady()) {
                    val checkpoint = playbackIntent?.takeIf { it.subjectId == episode.subjectId && it.episodeId == episode.id }
                        ?.resumeCheckpoint
                    playDrive(episode, checkpoint = checkpoint)
                } else {
                    val reason = when {
                        fixedSource != null -> "${playbackSourceName(fixedSource)}暂时没有可播放的本集线路，仍保留固定来源。可重试本集或从来源面板换源。"
                        hasRetryableAssociation(ready, onlySourceId) -> "有来源暂未响应，可在来源面板查看并重试。"
                        else -> "暂未找到其他可确认的本集线路。"
                    }
                    failPlaybackTarget(if (fixedSource != null) reason else lastFailure?.description ?: reason,
                        recoveryStopReason = reason.takeIf { lastFailure != null }, failure = lastFailure)
                }
            } catch (failure: Exception) {
                currentCoroutineContext().ensureActive()
                if (generation == autoPlayGeneration && currentDetail(owner, detail.subject.id)) {
                    failPlaybackTarget(if (failure is CancellationException) "本集来源查找中断，请重试。"
                        else failure.message ?: "未能匹配本集片源，请重试。")
                }
            }
        }
    }

    private fun resolveAndPlay(episodeId: String, option: AnimeEpisodeOption? = null,
        attempted: Set<String> = emptySet(), startupRefresh: ActivePlayback? = null,
        stalledStartup: StalledStartup? = null, requestedSourceId: String? = null, recoverySourceId: String? = null) {
        val detail = mutableState.value.detail ?: return
        val episode = detail.episodes.firstOrNull { it.id == episodeId } ?: return
        openingAddresses?.mediaCheck?.cancel()
        val exactResumeIntent = hasExactSavedPosition(episode)
        if (!sourceMeasurementsUserRequested) cancelEpisodeSourceMeasurements()
        val settings = mutableState.value.settings
        val preferredHeight = settings.preferredSourceHeight
        val automaticIntent = option == null || startupRefresh?.automaticIntent == true
        val manualOption = if (automaticIntent) null else option
        val rebufferOrigin = if (startupRefresh == null && (manualOption != null || requestedSourceId != null))
            playerInstance?.state?.value?.takeIf { it.firstFrameRendered == true } else null
        val fixedSource = explicitPlaybackSource(detail.subject.id)
        val canFallback = fixedSource == null && settings.automaticSourceRecovery && settings.automaticRecoveryAttempts > 0 && !networkOffline()
        val canTryAlternatives = settings.automaticRecoveryAttempts > 0
        val preferredSourceId = fixedSource ?: requestedSourceId ?: recoverySourceId ?: option?.sourceId
        val bounded = option == null || startupRefresh != null || canTryAlternatives
        val refreshSnapshot = startupRefresh?.let { owner ->
            playerInstance?.state?.value?.takeIf { belongsTo(owner, it) }
        }
        val refreshResolutionId = startupRefresh?.explicitResolutionId
        val ready = if (startupRefresh == null) preparedForEpisode(detail.subject.id, episodeId) else null
        val handoff = if (option == null && startupRefresh == null && attempted.isEmpty()) {
            ready?.target ?: matchingOpeningAddresses(episodeId)?.nextTarget?.takeIf { it === preparationTarget && preparationStillCurrent(it) }
        } else null
        val primary = handoff?.let { next -> next.unavailablePrimary?.takeIf { prior ->
            preparationStillCurrent(prior) && (prior.explicitSourceId != prior.option.sourceId || next.option.sourceId == prior.explicitSourceId)
        } }
        fun justFailedInPreparation(line: AnimeEpisodeOption): Boolean = primary != null && samePlaybackLine(primary.option, line) &&
            primary.network == playbackNetworkClass() && primary.revision == discoverySourceRevision(line.sourceId) &&
            primary.route == playbackHistoryRoute(line.sourceId) && primary.explicitSourceId == explicitPlaybackSource(detail.subject.id)
        fun openingOrder(lines: List<AnimeEpisodeOption>): List<AnimeEpisodeOption> {
            val candidates = lines.filterNot { optionKey(it) in attempted }.filter {
                preferredSourceId == null || it.sourceId == preferredSourceId || canFallback
            }
            val best = fairPlaybackOptions(detail.subject.id, episodeId, candidates, preferContinuity = attempted.isEmpty(),
                warmed = ready.takeIf { handoff != null })
            val firstSource = preferredSourceId ?: best.firstOrNull()?.sourceId?.takeUnless { canFallback }
            val ranked = if (firstSource == null) best else best.sortedByDescending { it.sourceId == firstSource }
            val spare = handoff?.takeIf { primary != null }?.let { target -> ranked.firstOrNull { samePlaybackLine(it, target.option) } }
            val key = spare?.let { playbackHistoryKey(detail.subject.id, episodeId, it) }
            val failed = if (spare != null && key != null && !lineCooling(key, currentPlaybackMeasurements(key, spare)))
                ranked.firstOrNull(::justFailedInPreparation) else null
            val ordered = if (failed == null) ranked else ranked.filterNot { it == failed } + failed
            // Retain the entire fair ordering. The race caps simultaneous resolutions
            // and elapsed time; a failed mirror must leave later providers eligible.
            return ordered
        }
        val options = openingOrder(automaticPlaybackLines(episodeId))
        val selected = if (option == null) options.firstOrNull { requestedSourceId == null || it.sourceId == requestedSourceId }
            else currentPlaybackLine(episodeId, option)?.takeIf {
                (fixedSource == null || it.sourceId == fixedSource) && canAttemptPlaybackLine(episodeId, it)
            }
        if (selected == null) {
            if (stalledStartup != null) return
            if ((manualOption != null || requestedSourceId != null) && startupRefresh == null &&
                keepCurrentEpisodeAfterFailedSwitch(detail.subject.id, episodeId,
                    sourceChoice = requestedSourceId != null, rebufferOrigin = rebufferOrigin)) return
            if (canFallback && monotonicTimeMillis() < autoPlaybackDeadline) {
                autoAssociateAndPlay(episodeId, attempted = attempted, recoverySourceId = preferredSourceId, lastFailure = startupRefresh?.let { previous ->
                    refreshSnapshot?.error?.let {
                        AnimePlaybackFailure(previous.option.sourceId, previous.option.sourceName, "播放视频", it)
                    }
                })
                return
            }
            cancelPlaybackResolution()
            val reason = if (fixedSource == null) "本集来源尚未确认或已变化。"
                else "${playbackSourceName(fixedSource)}暂时没有可播放的本集线路，可重试或从来源面板换源。"
            mutableState.update { it.copy(playbackTarget = AnimePlaybackTarget(episode, manualOption,
                sourceName = fixedSource?.let(::playbackSourceName), sourceId = fixedSource,
                error = reason, exactSavedPosition = exactResumeIntent, requestedSourceId = requestedSourceId)) }
            return
        }
        cancelPendingResume()
        val available = ready?.takeIf { warm -> samePlaybackLine(warm.target.option, selected) ||
            handoff != null && canFallback && options.any { samePlaybackLine(it, warm.target.option) } }
        // A personal choice gets priority. Historical speed orders the automatic race,
        // but cannot hold back an already resolved and confirmed alternative.
        val protectSelected = manualOption != null && startupRefresh == null ||
            requestedSourceId == null && recoverySourceId == null && startupRefresh == null &&
                (available?.decoderAsset != null && samePlaybackLine(available.target.option, selected) ||
                    attempted.isEmpty() && selected.sourceId == explicitPlaybackSource(detail.subject.id))
        clearPreparation(keepDecoder = available)
        val owner = detailGeneration
        val addresses = matchingOpeningAddresses(episodeId) ?: if (canTryAlternatives) {
                releaseOpeningAddresses()
                OpeningAddresses(owner, detail.subject.id, episodeId, preferredHeight, library.state.value.restoreEpoch, scope)
                    .also { openingAddresses = it }
        } else {
            releaseOpeningAddresses()
            null
        }
        addresses?.expiry?.cancel()
        addresses?.expiry = null
        val generation = ++resolveGeneration
        resolveJob?.cancel()
        if (downloadsOwner.isInitialized()) downloads.protectPlayback(active?.localMedia?.downloadId)
        val retainedLines = if (canTryAlternatives) options + selected else listOf(selected)
        val candidateKeys = retainedLines.mapNotNull { playbackHistoryKey(detail.subject.id, episodeId, it) }.toSet()
        addresses?.requests?.entries?.removeAll { (key, request) ->
            (key !in candidateKeys).also { if (it) request.result.cancel() }
        }
        pending = null
        resolvingSourceId = selected.sourceId
        mutableState.update { it.copy(resolving = true, autoMatching = false, pendingPlayback = null,
            playbackTarget = AnimePlaybackTarget(episode, manualOption, selected.sourceName, sourceId = selected.sourceId,
                requestedSourceId = requestedSourceId, exactSavedPosition = exactResumeIntent, recoveringPlayback = recoveryFor(episode) != null)) }
        resolveJob = scope.launch {
            var resolutionCompleted = false
            var manualFailed = false
            var preparedAdopted = false
            val tried = attempted.toMutableSet()
            val rejected = mutableSetOf<String>()
            try {
                library.awaitLoaded()
                fun current() = generation == resolveGeneration && currentDetail(owner, detail.subject.id) &&
                    (stalledStartup == null || startupStillWaiting(stalledStartup))
                var raceOpen = true
                fun currentAttempt() = raceOpen && current()
                val siblingSourceId = preferredSourceId ?: selected.sourceId
                fun recoveryEnabled() = fixedSource == null && library.state.value.settings.let {
                    it.automaticSourceRecovery && it.automaticRecoveryAttempts > 0
                }
                fun alternativeAllowed(line: AnimeEpisodeOption): Boolean {
                    if (networkOffline() || library.state.value.settings.automaticRecoveryAttempts <= 0) return false
                    if (line.sourceId == siblingSourceId) return true
                    return recoveryEnabled() && (requestedSourceId == null || currentEpisodeVideo(detail.subject.id, episodeId) == null)
                }
                fun permitted(line: AnimeEpisodeOption): Boolean {
                    val firstChoice = samePlaybackLine(line, selected) && startupRefresh == null && recoverySourceId == null &&
                        (attempted.isEmpty() || requestedSourceId != null || manualOption != null)
                    return firstChoice || alternativeAllowed(line)
                }
                suspend fun attempt(candidate: AnimeEpisodeOption): Result<ResolvedPlaybackOption> {
                    var admissionKey: PlaybackHistoryKey? = null
                    var admissionNetwork: String? = null
                    var admissionStillCurrent: (() -> Boolean)? = null
                    var attemptHealth = emptyList<AnimeLineHealthKey>()
                    val key = optionKey(candidate)
                    val refreshing = startupRefresh != null && samePlaybackLine(candidate, startupRefresh.option)
                    fun refreshAllowed() = if (refreshing) library.state.value.settings.automaticRecoveryAttempts > 0
                        else permitted(candidate)
                    fun checkRefreshPermission() {
                        if (!refreshAllowed()) throw AnimeSourceException(candidate.sourceId, AnimeSourceStage.RESOLVE,
                            "已关闭自动恢复，可手动重试本集。")
                    }
                    suspend fun resolveOption(): ResolvedPlaybackOption {
                        check(currentAttempt()) { "播放请求已变化。" }
                        checkRefreshPermission()
                        val line = currentPlaybackLine(episodeId, candidate)
                            ?: error("本集来源关联已变化，请重新选集。")
                        val revision = sourceRevision(candidate.sourceId)
                        val discoveryRevision = discoverySourceRevision(candidate.sourceId)
                            ?: error("这个来源当前不可用。")
                        val catalog = mutableState.value.sourceCatalogs.firstOrNull {
                            it.title.sourceId == candidate.sourceId && it.title.id == candidate.catalog.id && it.title.url == candidate.catalog.url
                        } ?: error("来源目录已变化，请重新选集。")
                        val provider = sources.provider(candidate.sourceId) ?: error("这个来源当前不可用。")
                        check(!bounded || monotonicTimeMillis() < autoPlaybackDeadline) { "本轮播放准备已到时限，请重试。" }
                        // Only admitted attempts count; exhausted-budget candidates remain untried.
                        val historyKey = playbackHistoryKey(detail.subject.id, episodeId, candidate)
                            ?: error("此来源的网络线路不可用，请检查来源设置。")
                        if (refreshing && startupRefresh != null && (active !== startupRefresh || startupRefresh.sourceRevision != revision ||
                                startupRefresh.asset.sourceRevision != discoveryRevision || startupRefresh.asset.route != historyKey.route)) {
                            throw DownloadRouteException("原播放线路或来源已变化，请手动重试。")
                        }
                        admissionKey = historyKey
                        val network = playbackNetworkClass()
                        admissionNetwork = network
                        attemptHealth = healthKeys(line, discoveryRevision, historyKey.route, preferredHeight, network)
                        admissionStillCurrent = {
                            currentAttempt() && refreshAllowed() &&
                                network == playbackNetworkClass() &&
                                mutableState.value.settings.preferredSourceHeight == preferredHeight &&
                                revision == sourceRevision(candidate.sourceId) &&
                                discoveryRevision == discoverySourceRevision(candidate.sourceId) &&
                                historyKey.route == playbackHistoryRoute(candidate.sourceId) &&
                                currentPlaybackLine(episodeId, line) != null
                        }
                        val preparedAsset = available?.takeIf { samePlaybackLine(it.target.option, line) &&
                            monotonicTimeMillis() < it.validUntil && it.asset.expiresAt?.let { expiry -> expiry > wallTimeMillis() } != false &&
                            it.target.revision == discoveryRevision && it.target.route == historyKey.route && it.target.network == network &&
                            it.target.explicitSourceId == explicitPlaybackSource(detail.subject.id) }?.asset
                        rememberPlaybackAttempt(historyKey, candidate.sourceId)
                        suspend fun fetchAddress(): OpeningAddress {
                            val start = monotonicTimeMillis()
                            val requestNetwork = playbackNetworkClass()
                            val result = provider.resolve(catalog, line.episode)
                            return OpeningAddress(result, (monotonicTimeMillis() - start).coerceAtLeast(0L), wallTimeMillis(), requestNetwork)
                        }
                        val address = when {
                            preparedAsset != null -> null
                            addresses == null -> fetchAddress()
                            refreshing -> addresses.permits.withPermit { fetchAddress() }
                            else -> readOpeningAddress(addresses, historyKey, candidate.sourceId, ::fetchAddress)
                        }
                        val resolved = (preparedAsset ?: requireNotNull(address).asset).copy(
                            episodeId = episode.id, title = detail.subject.title + " · " + episode.title)
                        checkRefreshPermission()
                        check(resolved.sourceId == line.sourceId && resolved.sourceEpisodeId == line.episode.id) {
                            "来源返回的剧集身份不一致，请重新读取目录。"
                        }
                        check(resolved.sourceRevision == discoveryRevision &&
                            discoveryRevision == discoverySourceRevision(candidate.sourceId) &&
                            revision == sourceRevision(candidate.sourceId)) {
                            "来源已更新，请重新解析。"
                        }
                        check(resolved.expiresAt == null || resolved.expiresAt > wallTimeMillis()) { "播放地址已过期，请重试解析。" }
                        check(currentAttempt()) { "播放请求已变化。" }
                        check(resolved.route == historyKey.route && resolved.route == playbackHistoryRoute(candidate.sourceId)) {
                            "本集网络线路已变化，请重试。"
                        }
                        val confirmed = currentPlaybackLine(episodeId, line)
                            ?: error("本集来源关联已变化，请重新选集。")
                        val asset = if (refreshing && refreshResolutionId != null) {
                            val resolution = resolved.resolutions.singleOrNull { it.id == refreshResolutionId }
                                ?: throw AnimeSourceException(candidate.sourceId, AnimeSourceStage.RESOLVE,
                                    "重新解析后未找到已选画质，请手动重试。")
                            assetWithResolution(resolved, confirmed.episode, resolution)
                        } else if (refreshing && startupRefresh != null) {
                            refreshSourceAsset(resolved, confirmed.episode, preferredHeight, startupRefresh.asset)
                        } else preferredSourceAsset(resolved, confirmed.episode, preferredHeight)
                        check(asset.url.isNotBlank()) { "本集没有返回可用的媒体地址。" }
                        if (!animePlaybackFormatSupported(asset)) {
                            val reason = "此线路只提供 DASH，当前播放器需要 HLS 或视频文件。"
                            throw PlaybackResolutionException(AnimePlaybackFailure(candidate.sourceId, candidate.sourceName,
                                "媒体格式", reason, unsupported = true), IllegalStateException(reason))
                        }
                        check(admissionStillCurrent?.invoke() == true) { "播放请求、画质或来源已变化。" }
                        if (address != null) {
                            storePlaybackMeasurements(historyKey, confirmed) { it.copy(addressMs = address.elapsedMs,
                                declaredQuality = declaredPlaybackQuality(asset), addressObservedAt = address.observedAt) }
                        }
                        if (address != null) attemptHealth.forEach { lineHealth.recordAddress(it, address.elapsedMs) }
                        return ResolvedPlaybackOption(confirmed, asset, revision, network)
                    }
                    suspend fun resolveOnCurrentRoute(): ResolvedPlaybackOption {
                        try { return resolveOption() }
                        catch (failure: Exception) {
                            currentCoroutineContext().ensureActive()
                            if (refreshing) throw failure
                            val previousRoute = admissionKey?.route ?: throw failure
                            val currentRoute = playbackHistoryRoute(candidate.sourceId) ?: throw failure
                            if (!currentAttempt() || previousRoute == currentRoute && admissionNetwork == playbackNetworkClass()) throw failure
                        }
                        // A real settings change discards the previous asset. Retry this exact
                        // line once using the current configured route and the same time budget.
                        return resolveOption()
                    }
                    return try {
                        val resolved = if (!bounded) resolveOnCurrentRoute()
                            else withTimeoutOrNull(minOf(8_000L, (autoPlaybackDeadline - monotonicTimeMillis()).coerceAtLeast(1L))) {
                                resolveOnCurrentRoute()
                            } ?: throw AnimeSourceException(candidate.sourceId, AnimeSourceStage.RESOLVE, "本集线路解析超时。")
                        Result.success(resolved)
                    } catch (cancel: CancellationException) {
                        // A provider can cancel its own child session on revision changes. A
                        // cancelled playback request still cancels the whole race.
                        currentCoroutineContext().ensureActive()
                        if (currentAttempt()) rejected += key
                        Result.failure(IllegalStateException("${candidate.sourceName} · 本集来源已变化，请重试。", cancel))
                    } catch (failure: Exception) {
                        val diagnostic = when {
                            (failure as? AnimeSourceException)?.httpStatus == 403 -> "请求被拒绝（HTTP 403）。"
                            failure is AnimeSourceException || failure is LanercCapabilityException || failure is DownloadRouteException ->
                                failure.message ?: "未能取得本集播放地址。"
                            else -> "未能取得本集播放地址。"
                        }
                        val incident = (failure as? PlaybackResolutionException)?.failure ?: AnimePlaybackFailure(candidate.sourceId, candidate.sourceName,
                            (failure as? TvtFunPlaybackException)?.playbackPhase?.label ?: "取播放地址",
                            diagnostic, unsupported = failure is LanercMediaSniffingUnsupported)
                        if (currentAttempt()) {
                            val admitted = admissionKey
                            if (admitted != null && admissionStillCurrent?.invoke() == true) {
                                tried += key
                                recoveryOptions += key
                                rememberPlaybackFailure(admitted, incident)
                            } else rejected += key
                        }
                        Result.failure(PlaybackResolutionException(incident, failure))
                    }
                }
                val resolvedSelection = run race@{
                    val events = Channel<PlaybackResolutionEvent>(Channel.UNLIMITED)
                    val raceJob = SupervisorJob(scope.coroutineContext[Job])
                    val attempts = CoroutineScope(scope.coroutineContext + raceJob)
                    val queued = mutableListOf<AnimeEpisodeOption>()
                    val scheduled = attempted.toMutableSet()
                    val runningLanes = mutableMapOf<AnimeEpisodeOption, String>()
                    fun lane(candidate: AnimeEpisodeOption) = if (sources.provider(candidate.sourceId) is LanercProvider)
                        "script:${candidate.sourceId}" else optionKey(candidate)
                    var selectedPending = true
                    var hedgeReady = !protectSelected
                    var sourceHeadStartElapsed = false
                    val readyLines = mutableListOf<ResolvedPlaybackOption>()
                    var qualityDeadline = Long.MAX_VALUE
                    var lastFailure: Result<ResolvedPlaybackOption>? = null
                    fun stillReady(candidate: ResolvedPlaybackOption) =
                             permitted(candidate.option) &&
                             candidate.network == playbackNetworkClass() &&
                            mutableState.value.settings.preferredSourceHeight == preferredHeight &&
                            candidate.revision == sourceRevision(candidate.option.sourceId) &&
                            candidate.asset.sourceRevision == discoverySourceRevision(candidate.option.sourceId) &&
                            candidate.asset.route == playbackHistoryRoute(candidate.option.sourceId) &&
                            candidate.asset.expiresAt?.let { it > wallTimeMillis() } != false &&
                            currentPlaybackLine(episodeId, candidate.option) != null
                    fun bestReady(): ResolvedPlaybackOption? {
                        if (readyLines.isEmpty()) return null
                        val current = readyLines.filter(::stillReady)
                        val preferred = preferredSourceId?.let { id -> current.filter { it.option.sourceId == id } }.orEmpty()
                        val usable = preferred.ifEmpty { current }
                        if (usable.size <= 1) return usable.firstOrNull()
                        val best = fairPlaybackOptions(detail.subject.id, episodeId, usable.map { it.option },
                            preferContinuity = attempted.isEmpty(), resolvedHeights = usable.associate {
                                it.option to declaredPlaybackQuality(it.asset)?.let(::animeDeclaredHeight)
                            }, warmed = available).first()
                        return usable.first { it.option == best }
                    }
                    fun rivalCouldImprove(choice: ResolvedPlaybackOption): Boolean {
                        if (selectedPending && protectSelected) return true
                        if (runningLanes.isEmpty()) return false
                        if (preferredSourceId != null && choice.option.sourceId != preferredSourceId &&
                            runningLanes.keys.any { it.sourceId == preferredSourceId && permitted(it) }) return true
                        val key = playbackHistoryKey(detail.subject.id, episodeId, choice.option)
                        val sample = key?.let { currentPlaybackMeasurements(it, choice.option) }
                        val network = playbackNetworkClass()
                        val health = lineHealthEstimate(choice.option, key?.route, preferredHeight, network)
                        val providerHealth = sourcePlaybackHealth(choice.option.sourceId, key?.route, preferredHeight, network)
                        val cooling = lineCooling(key, sample)
                        val troubled = health?.repeatedPlaybackTrouble == true
                        val knownHeight = measuredSourceHeight(sample) ?: declaredPlaybackQuality(choice.asset)?.let(::animeDeclaredHeight)
                            ?: health?.decodedHeightP50
                        return runningLanes.keys.any { rival ->
                            val rivalKey = playbackHistoryKey(detail.subject.id, episodeId, rival) ?: return@any false
                            val alternative = currentPlaybackMeasurements(rivalKey, rival)
                            val rivalCooling = lineCooling(rivalKey, alternative)
                            if (cooling != rivalCooling) return@any cooling
                            val rivalHealth = lineHealthEstimate(rival, rivalKey.route, preferredHeight, network)
                            if (troubled != (rivalHealth?.repeatedPlaybackTrouble == true)) return@any troubled
                            val rivalHeight = measuredSourceHeight(alternative) ?: alternative?.declaredQuality?.let(::animeDeclaredHeight)
                                ?: rivalHealth?.decodedHeightP50
                            val quality = qualityOrder(rivalHeight, preferredHeight).compareTo(qualityOrder(knownHeight, preferredHeight))
                            val betterSource = if (rival.sourceId == choice.option.sourceId || quality < 0) false else {
                                val source = sourcePlaybackHealth(rival.sourceId, rivalKey.route, preferredHeight, network)
                                source?.startsNoticeablyFasterThan(providerHealth) == true || providerHealth?.repeatedPlaybackTrouble == true &&
                                    source?.hasWorkingHistory == true && !source.repeatedPlaybackTrouble
                            }
                            playableEvidence(alternative) && !playableEvidence(sample) || betterSource || quality > 0 ||
                                rivalHeight == null && knownHeight != null && knownHeight < (preferredHeight.takeIf { it > 0 } ?: 1080)
                        }
                    }
                    fun enqueue(candidate: AnimeEpisodeOption, retry: Boolean = false) {
                        if (retry || scheduled.add(optionKey(candidate))) queued += candidate
                    }
                    fun addAvailableSources() {
                        if (!canTryAlternatives) return
                        val ranked = openingOrder(automaticPlaybackLines(episodeId)).filter(::permitted)
                        ranked.forEach { enqueue(it) }
                        val positions = ranked.mapIndexed { index, line -> optionKey(line) to index }.toMap()
                        queued.removeAll { candidate ->
                            val key = optionKey(candidate)
                            val displaced = key !in positions && key !in tried && !samePlaybackLine(candidate, selected)
                            if (displaced) scheduled.remove(key)
                            displaced
                        }
                        queued.sortBy { candidate ->
                            if (samePlaybackLine(candidate, selected) && runningLanes.isEmpty()) -1
                            else positions[optionKey(candidate)] ?: Int.MAX_VALUE
                        }
                    }
                    fun startAvailable() {
                        val limit = if (hedgeReady && library.state.value.settings.automaticRecoveryAttempts > 0)
                            ANIME_STARTUP_RESOLVE_PARALLELISM else 1
                        while (current() && runningLanes.size < limit &&
                            bestReady() == null &&
                            (!bounded || monotonicTimeMillis() < autoPlaybackDeadline)) {
                            val readySpareRunning = available != null && primary != null &&
                                runningLanes.keys.any { samePlaybackLine(it, available.target.option) } &&
                                monotonicTimeMillis() < available.validUntil && available.target.network == playbackNetworkClass()
                            val preferredRunning = preferredSourceId != null &&
                                runningLanes.keys.any { it.sourceId == preferredSourceId && permitted(it) }
                            val preferredBusy = preferredRunning || preferredSourceId != null &&
                                queued.any { it.sourceId == preferredSourceId && permitted(it) }
                            fun canStart(line: AnimeEpisodeOption) = lane(line) !in runningLanes.values && permitted(line) &&
                                !(readySpareRunning && justFailedInPreparation(line))
                            // A runtime recovery gives the current provider a head start. Then one slot
                            // is available for a different provider even if the current directory has
                            // six slow scripts. A deliberate switch keeps the working original protected.
                            val mayHedgeSource = preferredRunning && recoveryEnabled() &&
                                (recoverySourceId != null || startupRefresh != null || requestedSourceId != null &&
                                    manualFailed && currentEpisodeVideo(detail.subject.id, episodeId) == null)
                            val backup = if (mayHedgeSource && runningLanes.keys.none { it.sourceId != preferredSourceId })
                                queued.indexOfFirst { it.sourceId != preferredSourceId && canStart(it) } else -1
                            val index = if (backup >= 0) {
                                if (!sourceHeadStartElapsed) break
                                backup
                            } else queued.indexOfFirst { canStart(it) && (!preferredBusy || it.sourceId == preferredSourceId) }
                            if (index < 0) break
                            val candidate = queued.removeAt(index)
                            runningLanes[candidate] = lane(candidate)
                            attempts.launch { events.send(PlaybackResolutionEvent.Completed(candidate, attempt(candidate))) }
                        }
                        val displayed = if (protectSelected && selectedPending) selected else
                            runningLanes.keys.firstOrNull()?.takeIf { first -> runningLanes.keys.all { it.sourceId == first.sourceId } }
                        resolvingSourceId = displayed?.sourceId
                        mutableState.update { state ->
                            val target = state.playbackTarget
                            if (target == null || target.sourceId == displayed?.sourceId && target.sourceName == displayed?.sourceName) state
                            else state.copy(playbackTarget = target.copy(sourceName = displayed?.sourceName, sourceId = displayed?.sourceId))
                        }
                    }
                    fun retryable(failure: Throwable?): Boolean {
                        if (networkOffline()) return false
                        val incident = failure as? PlaybackResolutionException ?: return false
                        if (incident.failure.unsupported) return false
                        val cause = incident.cause
                        if (cause is DownloadRouteException || cause is LanercCapabilityException ||
                            cause is CancellationException) return false
                        return if (cause is AnimeSourceException) !cause.stopsAutomaticDiscovery &&
                            (cause.httpStatus == null || cause.httpStatus in 500..599) else cause is IllegalStateException
                    }
                    try {
                        if (canTryAlternatives) attempts.launch {
                            state.map { it.episodeOptions[episodeId] }.distinctUntilChanged().collect {
                                events.trySend(PlaybackResolutionEvent.CatalogueChanged)
                            }
                        }
                        if (canTryAlternatives && (protectSelected || preferredSourceId != null && canFallback)) attempts.launch {
                            delay(ANIME_STARTUP_HEDGE_DELAY_MS)
                            events.trySend(PlaybackResolutionEvent.HedgeDelayElapsed)
                        }
                        enqueue(selected, retry = startupRefresh != null)
                        addAvailableSources()
                        startAvailable()
                        while (current()) {
                            val now = monotonicTimeMillis()
                            val ready = bestReady()
                            if (ready == null && runningLanes.isEmpty() && queued.isNotEmpty()) startAvailable()
                            if (runningLanes.isEmpty()) break
                            // Consume all results already posted in this dispatch before comparing lines.
                            // Only an in-flight rival with a reason to improve the choice gets extra time.
                            val posted = events.tryReceive().getOrNull()
                            val waitForManual = manualOption != null && startupRefresh == null && selectedPending
                            if (ready == null) qualityDeadline = Long.MAX_VALUE
                            else if (!waitForManual) {
                                if (posted == null && !rivalCouldImprove(ready)) return@race Result.success(ready)
                                if (qualityDeadline == Long.MAX_VALUE) qualityDeadline = now + ANIME_READY_QUALITY_GRACE_MS
                            }
                            val deadline = minOf(if (bounded) autoPlaybackDeadline else Long.MAX_VALUE,
                                if (ready == null || waitForManual) Long.MAX_VALUE else qualityDeadline)
                            val remaining = if (deadline == Long.MAX_VALUE) Long.MAX_VALUE else deadline - now
                            if (remaining <= 0L) break
                            val event = posted ?: (if (remaining == Long.MAX_VALUE) events.receive()
                                else withTimeoutOrNull(remaining) { events.receive() }) ?: break
                            if (event is PlaybackResolutionEvent.CatalogueChanged) {
                                addAvailableSources()
                                startAvailable()
                                continue
                            }
                            if (event is PlaybackResolutionEvent.HedgeDelayElapsed) {
                                hedgeReady = true
                                sourceHeadStartElapsed = true
                                startAvailable()
                                continue
                            }
                            val (candidate, result) = event as PlaybackResolutionEvent.Completed
                            // Remove the admitted lane even if the source revision changed
                            // while resolving; recomputing its key would leave a ghost slot.
                            runningLanes.remove(candidate)
                            val preferred = samePlaybackLine(candidate, selected)
                            if (result.isSuccess) {
                                if (preferred && protectSelected && stillReady(result.getOrThrow())) return@race result
                                if (preferred) selectedPending = false
                                if (permitted(candidate)) readyLines += result.getOrThrow()
                                continue
                            }
                            lastFailure = result
                            if (selectedPending && preferred) {
                                selectedPending = false
                                manualFailed = true
                                if (manualOption != null && requestedSourceId == null && startupRefresh == null &&
                                    keepCurrentEpisodeAfterFailedSwitch(detail.subject.id, episodeId,
                                        rebufferOrigin = rebufferOrigin.takeIf { current() })) return@launch
                            }
                            addAvailableSources()
                            if (canTryAlternatives && alternativeAllowed(candidate) && startupRefresh == null &&
                                (preferredSourceId == null || queued.none(::permitted) && runningLanes.isEmpty()) &&
                                retryable(result.exceptionOrNull())) {
                                val key = playbackHistoryKey(detail.subject.id, episodeId, candidate)
                                if (key != null && playbackAddressRetries.add(key)) enqueue(candidate, retry = true)
                            }
                            startAvailable()
                        }
                        bestReady()?.let { Result.success(it) } ?: lastFailure ?: Result.failure(IllegalStateException("对应片源暂不可用。"))
                    } finally {
                        raceOpen = false
                        raceJob.cancel()
                        events.cancel()
                    }
                }.getOrThrow()
                val (resolvedOption, resolved, revision) = resolvedSelection
                resolutionCompleted = true
                if (!current()) return@launch
                if (addresses != null && openingAddresses === addresses) {
                    val keep = if (addresses.requests.isEmpty()) null else
                        rankedStandbyLines(detail.subject.id, episodeId, resolvedOption).mapNotNull { line ->
                            val key = playbackHistoryKey(detail.subject.id, episodeId, line) ?: return@mapNotNull null
                            val request = addresses.requests[key]?.takeUnless { it.result.isCancelled } ?: return@mapNotNull null
                            key to request
                        }.minWithOrNull(compareBy<Pair<PlaybackHistoryKey, OpeningRequest>> {
                            it.second.sourceId != resolvedOption.sourceId
                        }.thenBy { !it.second.result.isCompleted })?.first
                    addresses.requests.entries.removeAll { (key, request) ->
                        (key != keep).also { if (it) request.result.cancel() }
                    }
                    if (addresses.requests.isEmpty()) releaseOpeningAddresses()
                    else addresses.expiry = addresses.owner.launch {
                        delay(ANIME_STANDBY_LIFETIME_MS)
                        if (openingAddresses === addresses) releaseOpeningAddresses()
                    }
                }
                recoveryOptions += optionKey(resolvedOption)
                val live = active?.takeIf { it.detail.subject.id == detail.subject.id && it.episode.id == episodeId }
                val liveSnapshot = playerInstance?.state?.value?.takeIf { snapshot ->
                    live != null && belongsTo(live, snapshot) && (hasPlaybackOutput(snapshot) ||
                        snapshot.phase == AnimePlayerPhase.ERROR && live.lastReadyTimeline == snapshot.timelineGeneration)
                }
                // Some backends reset the playhead as they report a terminal failure.
                // A later seek, replay or a different session must never inherit that old position.
                val livePosition = liveSnapshot?.let { snapshot ->
                    if (snapshot.phase == AnimePlayerPhase.ERROR && snapshot.positionMs <= 0L &&
                        live != null && live.lastReadyTimeline == snapshot.timelineGeneration)
                        live.lastReadyPositionMs else snapshot.positionMs
                }
                val positionState = library.state.value
                val previous = positionState.ownedProgress(detail.subject.id, episodeId)?.takeIf {
                    it.matchesEpisode(episode, legacyOwnerVerified = true)
                } ?: playbackIntent?.takeIf { it.subjectId == detail.subject.id && it.episodeId == episodeId }
                    ?.resumeCheckpoint?.takeIf { positionState.ownedProgress(detail.subject.id, it.episodeId) == it &&
                        episodeForCheckpoint(detail, it)?.id == episodeId }
                val recovery = recoveryFor(episode)
                // After the chosen line fails, the spare was selected automatically. Its
                // cut needs the same verification as a spare picked during normal recovery.
                val spare = manualOption != null && !samePlaybackLine(manualOption, resolvedOption)
                val resolvingAutomatically = automaticIntent || spare
                val timeline = when {
                    recovery != null -> recovery.timeline
                    resolvingAutomatically && live?.preservedTimeline != null -> live.preservedTimeline
                    resolvingAutomatically && live != null && liveSnapshot != null && !liveSnapshot.ended ->
                        liveTimeline(live, liveSnapshot, livePosition ?: liveSnapshot.positionMs)
                    resolvingAutomatically && liveSnapshot == null && refreshSnapshot == null &&
                        previous != null && !previous.completed && previous.positionMs > 0L &&
                        previous.assetId != resolved.id &&
                        (previous.resumeLineKey != null || exactResumeIntent || requestedSourceId != null || spare) ->
                        savedTimeline(previous)
                    else -> null
                }
                val unconfirmed = timeline?.takeIf { it.positionMs > 0L &&
                    !canResumeTimeline(detail.subject.id, episodeId, it, resolvedOption, resolved) }
                val preserved = timeline?.takeIf { it.positionMs > 0L && it.assetId != resolved.id }
                    ?: live?.takeIf { it.asset.id == resolved.id }?.preservedTimeline
                val position = if (unconfirmed != null) 0L
                    else if (timeline != null) timeline.positionMs
                    else if (refreshSnapshot != null) refreshSnapshot.positionMs.coerceAtLeast(0)
                    else if (liveSnapshot != null && !liveSnapshot.ended) (livePosition ?: liveSnapshot.positionMs).coerceAtLeast(0)
                    else previous?.takeUnless { it.completed }?.positionMs ?: 0L
                val previousAsset = live?.asset?.id ?: previous?.assetId
                val choice = PendingPlayback(detail, episode, resolvedOption, resolved, position, generation, revision,
                    playWhenReady = recovery?.playWhenReady ?: refreshSnapshot?.playWhenReady
                        ?: liveSnapshot?.takeIf { it.phase == AnimePlayerPhase.READY }?.playWhenReady ?: true,
                    resolutionId = refreshResolutionId.takeIf { startupRefresh != null &&
                        samePlaybackLine(resolvedOption, startupRefresh.option) },
                    useSourceStart = recovery == null && startupRefresh == null && previous?.completed != true &&
                        unconfirmed == null,
                    automaticIntent = resolvingAutomatically,
                    bypassMediaCache = startupRefresh != null && samePlaybackLine(resolvedOption, startupRefresh.option),
                    preferredHeight = preferredHeight, preservedTimeline = preserved,
                    readPosition = positionState.positionRead(episode),
                    pendingRecoverySeek = unconfirmed?.let { recoveryPointFor(it, resolvedOption) })
                if (manualOption != null && !spare && startupRefresh == null && position > 0L &&
                    (live != null || previous?.isHandoff != true && previous?.localDownloadId == null) &&
                    previousAsset != null && previousAsset != resolved.id && (live == null || !samePlaybackLine(live.option, resolvedOption))) {
                    val stored = library.state.value
                    val switching = if (live != null && liveSnapshot != null && liveSnapshot.positionMs == position &&
                        canFollowLiveLine(live, liveSnapshot))
                        LiveLineSwitch(live, liveSnapshot.timelineGeneration, liveSnapshot.durationMs) else null
                    pending = choice.copy(handoff = HandoffRequest(stored.restoreEpoch,
                        stored.handoffVersion(detail.subject.id, episodeId)), liveSwitch = switching)
                    mutableState.update { it.copy(resolving = false, pendingPlayback = AnimePlaybackChoice(
                        episode, resolvedOption, position, live?.asset?.sourceId ?: previous?.sourceId.orEmpty(),
                        previousDurationMs = liveSnapshot?.durationMs ?: previous?.durationMs ?: 0L,
                        liveSwitch = switching != null)) }
                } else startPlayback(choice)
                preparedAdopted = listOfNotNull(available?.decoderAsset, available?.cacheAsset).any {
                    it.copy(title = resolved.title, resolutions = resolved.resolutions) == resolved
                }
            } catch (cancel: CancellationException) {
                if (generation == resolveGeneration && currentDetail(owner, detail.subject.id)) {
                    failPlaybackTarget("播放准备中断，请重试。")
                }
                throw cancel
            } catch (failure: Exception) {
                if (generation == resolveGeneration && currentDetail(owner, detail.subject.id)) {
                    val incident = (failure as? PlaybackResolutionException)?.failure
                    val latestSettings = library.state.value.settings
                    val stillCanFallback = !networkOffline() && latestSettings.automaticSourceRecovery && latestSettings.automaticRecoveryAttempts > 0
                    if (stalledStartup != null && !startupStillWaiting(stalledStartup)) return@launch
                    if (!resolutionCompleted && requestedSourceId != null &&
                        keepCurrentEpisodeAfterFailedSwitch(detail.subject.id, episodeId,
                            sourceChoice = true, rebufferOrigin = rebufferOrigin)) return@launch
                    if (stalledStartup == null && !resolutionCompleted && canFallback && stillCanFallback &&
                        monotonicTimeMillis() < autoPlaybackDeadline) {
                        autoAssociateAndPlay(episodeId, attempted = tried + rejected, lastFailure = incident,
                            recoverySourceId = preferredSourceId ?: selected.sourceId)
                        return@launch
                    }
                    failPlaybackTarget(failure.message ?: "未能取得本集播放地址。", failure = incident)
                }
            } finally {
                if (!preparedAdopted && available != null) {
                    listOfNotNull(available.decoderAsset, available.cacheAsset).distinctBy { it.id }
                        .forEach { playerInstance?.discardStartup(it) }
                }
                if (generation == resolveGeneration) {
                    resolvingSourceId = null
                    if (stalledStartup != null) retireInterruptedStartup(stalledStartup)
                }
            }
        }
    }

    fun confirmPlayback(shown: AnimePlaybackChoice, resumePrevious: Boolean) {
        val choice = pending ?: return
        if (mutableState.value.pendingPlayback !== shown || choice.generation != resolveGeneration ||
            mutableState.value.detail?.subject?.id != choice.detail.subject.id) return
        val live = choice.liveSwitch?.let { switching ->
            val snapshot = playerInstance?.state?.value
            if (snapshot == null || !ownsLiveSwitch(switching, snapshot)) {
                cancelPlaybackResolution()
                notice("原线路的播放状态已变化，请重新选择线路。")
                return
            }
            snapshot
        }
        pending = null
        playbackIntent = PlaybackIntentTiming(choice.detail.subject.id, choice.episode.id, monotonicTimeMillis(),
            fromBeginning = !resumePrevious)
        val confirmed = if (resumePrevious) choice.copy(useSourceStart = choice.liveSwitch == null)
            else choice.copy(positionMs = 0L, useSourceStart = false, preservedTimeline = null, pendingRecoverySeek = null,
                playWhenReady = live?.playWhenReady ?: choice.playWhenReady, liveSwitch = null)
        mutableState.update { it.copy(pendingPlayback = null, resolving = true) }
        resolveJob = scope.launch {
            try { startPlayback(confirmed) }
            catch (cancel: CancellationException) { throw cancel }
            catch (failure: Exception) {
                if (choice.generation == resolveGeneration) {
                    failPlaybackTarget(failure.message ?: "播放器未能打开。")
                }
            }
        }
    }

    fun dismissPlaybackChoice() = cancelPlaybackResolution()

    fun pausePlaybackResolution(reason: String = "已暂停准备本集。") = interruptPlaybackResolution(reason, false)

    private fun interruptPlaybackResolution(reason: String, inBackground: Boolean) {
        val target = mutableState.value.playbackTarget
        val drive = pendingDriveAttempt?.takeIf { target?.sourceId == CLOUD_SOURCE &&
            it.episode.id == target.episode.id && it.episode.subjectId == target.episode.subjectId }
        cancelPlaybackResolution()
        // Keep just the original file/account selection. A manual retry never repeats a transfer.
        pendingDriveAttempt = drive
        if (target != null) mutableState.update { it.copy(playbackRecoveryStopReason = null,
            playbackTarget = target.copy(error = reason, failure = null, pausedInBackground = inBackground)) }
    }

    internal fun cancelPendingResume() {
        resumeRequest = null
        resumeAfterCompleted = false
        resumeCheckRestoreEpoch = -1L
        if (mutableState.value.pendingHistoryEpisodeId != null)
            mutableState.update { it.copy(pendingHistoryEpisodeId = null) }
    }

    private fun failPlaybackTarget(error: String, recoveryStopReason: String? = null, failure: AnimePlaybackFailure? = null) {
        releaseOpeningAddresses()
        mutableState.update { it.copy(resolving = false, autoMatching = false,
            playbackTarget = it.playbackTarget?.copy(error = error, failure = failure), playbackRecoveryStopReason = recoveryStopReason) }
    }

    fun cancelPlaybackResolution() = cancelPlaybackResolution(keepOpening = null)

    private fun cancelPlaybackResolution(keepOpening: OpeningAddresses?, keepSavedResume: SavedResumeOpening? = null) {
        keepOpening?.mediaCheck?.cancel()
        ++autoPlayGeneration
        autoPlayJob?.cancel()
        autoPlayJob = null
        ++resolveGeneration
        resolveJob?.cancel()
        resolveJob = null
        if (downloadsOwner.isInitialized()) downloads.protectPlayback(active?.localMedia?.downloadId)
        if (keepOpening == null || openingAddresses !== keepOpening) releaseOpeningAddresses()
        if (keepSavedResume == null || savedResumeOpening !== keepSavedResume) releaseSavedResume()
        resolvingSourceId = null
        pending = null
        pendingDriveAttempt = null
        recoveryResume = null
        playbackIntent = null
        mutableState.update { it.copy(resolving = false, autoMatching = false, pendingPlayback = null, playbackTarget = null) }
    }

    private fun sourceRevision(sourceId: String): String? = sources.extensions.state.value.firstOrNull { it.id == sourceId }?.revision

    private fun discoverySourceRevision(sourceId: String): String? = sources.extensions.snapshot(sourceId)?.revision
        ?: runCatching { sources.provider(sourceId)?.revision }.getOrNull()

    private fun matchingOpeningAddresses(episodeId: String): OpeningAddresses? = openingAddresses?.takeIf {
        it.job.isActive && it.detailOwner == detailGeneration && it.episodeId == episodeId &&
            it.subjectId == mutableState.value.detail?.subject?.id &&
            it.preferredHeight == mutableState.value.settings.preferredSourceHeight &&
            it.restoreEpoch == library.state.value.restoreEpoch
    }

    private fun rankedStandbyLines(subjectId: String, episodeId: String, current: AnimeEpisodeOption): List<AnimeEpisodeOption> {
        val screen = mutableState.value
        val settings = library.state.value.settings
        if (screen.detail?.subject?.id != subjectId || settings.automaticRecoveryAttempts <= 0) return emptyList()
        val lines = automaticPlaybackLines(episodeId, screen).filter {
            (settings.automaticSourceRecovery || it.sourceId == current.sourceId) &&
                !samePlaybackLine(it, current) && optionKey(it) !in recoveryOptions
        }
        return fairPlaybackOptions(subjectId, episodeId, lines, preferContinuity = false)
            .sortedBy { it.sourceId != current.sourceId }
    }

    /** Warm one exact-episode address for the detail action, or one spare for the playing episode.
     * Both use the foreground resolver pool; neither opens another media player. */
    private fun prepareDetailOpeningAddresses() {
        val snapshot = mutableState.value
        val detail = snapshot.detail ?: return
        if (!foreground || networkOffline() || snapshot.resolving || snapshot.autoMatching || snapshot.pendingPlayback != null ||
            snapshot.playbackTarget != null || resumeRequest != null ||
            snapshot.detailLoading && detail.episodes.isEmpty()) return
        val playing = active
        val episode = if (playing != null) {
            if (playing.detail.subject.id != detail.subject.id || playing.localMedia != null || playing.recoveryHandled ||
                playing.standbyAddressScheduled || snapshot.settings.automaticRecoveryAttempts <= 0) return
            detail.episodes.singleOrNull { it.id == playing.episode.id && it.subjectId == detail.subject.id } ?: return
        } else {
            if (!catalogueVisible) return
            if (detail.episodes.isNotEmpty() && prepareSavedResume(detail)) { releaseOpeningAddresses(); return }
            continuationEpisode(detail.subject.id) ?: run { releaseOpeningAddresses(); return }
        }
        if (episodeAvailability(episode.id, snapshot) == AnimeEpisodeAvailability.UPCOMING) {
            releaseOpeningAddresses()
            return
        }
        val lines = if (playing != null) rankedStandbyLines(detail.subject.id, episode.id, playing.option)
            else fairPlaybackOptions(detail.subject.id, episode.id, automaticPlaybackLines(episode.id, snapshot))
        val existing = matchingOpeningAddresses(episode.id)
        if (existing == null && openingAddresses != null) releaseOpeningAddresses()
        if (lines.isEmpty()) {
            if (playing == null) releaseOpeningAddresses()
            return
        }
        val addresses = existing ?: OpeningAddresses(detailGeneration, detail.subject.id, episode.id,
            snapshot.settings.preferredSourceHeight, library.state.value.restoreEpoch, scope).also { owner ->
            openingAddresses = owner
            owner.expiry = owner.owner.launch {
                delay(if (playing == null) 30_000L else ANIME_STANDBY_LIFETIME_MS)
                if (openingAddresses === owner) releaseOpeningAddresses()
            }
        }
        val keyed = lines.mapNotNull { line -> playbackHistoryKey(detail.subject.id, episode.id, line)?.let { it to line } }
        val validKeys = keyed.map { it.first }.toSet()
        addresses.requests.entries.removeAll { (key, request) ->
            (key !in validKeys).also { if (it) request.result.cancel() }
        }
        addresses.warmed.retainAll(validKeys)
        if (playing != null && addresses.requests.any { (key, request) ->
                key in validKeys && !request.result.isCancelled
            }) {
            playing.standbyAddressScheduled = true
            return
        }
        if (addresses.warmed.size >= ANIME_STARTUP_RESOLVE_PARALLELISM ||
            addresses.warmed.any { addresses.requests[it]?.result?.isCancelled == false }) return
        keyed.filterNot { it.first in addresses.warmed }.take(1)
            .forEach { (key, line) ->
                if (playing != null) playing.standbyAddressScheduled = true
                addresses.warmed += key
                addresses.owner.launch {
                    fun current() = openingAddresses === addresses && matchingOpeningAddresses(episode.id) === addresses &&
                        (playing == null || active === playing) && key.route == playbackHistoryRoute(line.sourceId) &&
                        playbackHistoryKey(detail.subject.id, episode.id, line) == key &&
                        currentPlaybackLine(episode.id, line) != null
                    try {
                        val provider = sources.provider(line.sourceId) ?: return@launch
                        val catalog = mutableState.value.sourceCatalogs.firstOrNull {
                            it.title.sourceId == line.sourceId && it.title.id == line.catalog.id && it.title.url == line.catalog.url
                        } ?: return@launch
                        if (!current()) return@launch
                        val address = readOpeningAddress(addresses, key, line.sourceId) {
                            val started = monotonicTimeMillis()
                            val network = playbackNetworkClass()
                            val asset = provider.resolve(catalog, line.episode)
                            check(current() && asset.sourceId == line.sourceId && asset.sourceEpisodeId == line.episode.id &&
                                asset.sourceRevision == discoverySourceRevision(line.sourceId) && asset.route == key.route &&
                                asset.url.isNotBlank() && asset.expiresAt?.let { it > wallTimeMillis() } != false) {
                                "本集地址或来源已经变化。"
                            }
                            OpeningAddress(asset, (monotonicTimeMillis() - started).coerceAtLeast(0L), wallTimeMillis(), network)
                        }
                        if (!current()) return@launch
                        val selected = preferredSourceAsset(address.asset, line.episode, addresses.preferredHeight)
                        if (playing != null) check(selected.url.isNotBlank() && animePlaybackFormatSupported(selected))
                        val quality = declaredPlaybackQuality(selected)
                        storePlaybackMeasurements(key, line) { it.copy(addressMs = address.elapsedMs,
                            declaredQuality = quality, addressObservedAt = address.observedAt) }
                        if (playing == null) checkDetailOpeningMedia(addresses, key, line, address, selected, quality, ::current)
                    } catch (cancel: CancellationException) {
                        currentCoroutineContext().ensureActive()
                    } catch (_: Exception) {
                        // Use the same bounded slot for the next eligible standby. A user tap
                        // may already have promoted this request to foreground playback.
                        val live = mutableState.value
                        if (current() && !live.resolving && live.playbackTarget == null) {
                            addresses.requests.remove(key)?.result?.cancel()
                            if (playing != null) playing.standbyAddressScheduled = false
                            prepareDetailOpeningAddresses()
                        }
                    }
                }
            }
    }

    /** Inspect only the already warmed line. The foreground player can take its address immediately. */
    private fun checkDetailOpeningMedia(addresses: OpeningAddresses, key: PlaybackHistoryKey, line: AnimeEpisodeOption,
        address: OpeningAddress, selected: AnimePlaybackAsset, quality: String?, current: () -> Boolean) {
        val policy = experience
        fun eligible(): Boolean {
            val snapshot = mutableState.value
            val budget = policy.state.value
            val resources = policy.usage.value.resources
            return foreground && active == null && !snapshot.resolving && !snapshot.autoMatching &&
                snapshot.playbackTarget == null && snapshot.pendingPlayback == null && resumeRequest == null &&
                preparationTarget == null && sourceMeasurementsJob?.isActive != true &&
                snapshot.settings.prepareNextEpisode && snapshot.settings.nextEpisodeCacheMiB != 0 &&
                snapshot.settings.nextEpisodeBufferSeconds != 0 && budget.browseWarmup &&
                budget.prefetchRequests > 0 && budget.prefetchBytes >= ANIME_OPENING_PROBE_BYTES &&
                resources.memoryPressure != true && (resources.thermalPressure ?: 0) < 2 && resources.lowPower != true &&
                resources.networkAvailable != false && (resources.networkAvailable == true || policy.overrides.value.allowMeteredPrefetch) &&
                (resources.metered == false || policy.overrides.value.allowMeteredPrefetch) &&
                freshOpeningAddress(address) && address.asset.sourceRevision == discoverySourceRevision(line.sourceId) &&
                continuationEpisode(key.subjectId)?.id == key.episodeId && current()
        }
        if (addresses.mediaCheck != null || !eligible()) return
        val evidence = currentPlaybackMeasurements(key, line)
        if (playableEvidence(evidence) || evidence?.mediaObservedAt != null) return
        val job = addresses.owner.launch(start = CoroutineStart.LAZY) {
            try {
                withTimeoutOrNull(2_500L) {
                    val checking = requireNotNull(currentCoroutineContext()[Job])
                    val watch = launch {
                        combine(state, routing.state, policy.state, policy.usage) { _, _, _, _ -> eligible() }
                            .first { !it }
                        checking.cancel()
                    }
                    try {
                        policy.withBrowseWarmupAdmission<Unit>(line.sourceId, ANIME_OPENING_PROBE_BYTES) {
                            if (!eligible()) return@withBrowseWarmupAdmission
                            val media = inspectAnimeMediaBeforePlayback(selected, openingHint = true,
                                expectedDurationMs = referenceEpisodeDuration(key.episodeId))
                            if (!eligible() || media.verified == null || media.verified && media.failure != null)
                                return@withBrowseWarmupAdmission
                            storePlaybackProbe(key, line, PlaybackProbe(address.observedAt, address.elapsedMs,
                                quality, media, addresses.preferredHeight))
                            val settings = mutableState.value.settings
                            if (!media.verified && settings.automaticSourceRecovery && settings.automaticRecoveryAttempts > 0) {
                                // A bad signed address cannot win a later race just because it was warm.
                                // The existing resolver may use its one spare slot. Never sample a second line.
                                addresses.requests.remove(key)
                                prepareDetailOpeningAddresses()
                            }
                        }
                    } finally { watch.cancel() }
                }
            } catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { /* The real playback request can still try this line. */ }
        }
        addresses.mediaCheck = job
        job.start()
    }

    private fun releaseOpeningAddresses() {
        val previous = openingAddresses
        openingAddresses = null
        previous?.job?.cancel()
    }

    /** The current episode can keep its own spare while the next one is being resolved. */
    private suspend fun readNextPreparationAddress(target: PreparationTarget, fetch: suspend () -> AnimePlaybackAsset): AnimePlaybackAsset {
        val line = target.option
        val addresses = OpeningAddresses(detailGeneration, target.subjectId, target.episodeId, target.preferredHeight,
            library.state.value.restoreEpoch, scope, target)
        nextOpeningAddresses?.job?.cancel()
        nextOpeningAddresses = addresses
        val key = PlaybackHistoryKey(target.subjectId, target.episodeId, optionKey(line), target.route)
        val result = addresses.owner.async(start = CoroutineStart.LAZY) {
            addresses.permits.withPermit {
                experience.withResolveAdmission(promoted = { false }) {
                    if (nextOpeningAddresses !== addresses || preparationTarget !== target ||
                        !nextAddressNetworkAllowed(target.spare) || !preparationStillCurrent(target))
                        throw CancellationException("下一集取址条件已变化")
                    val start = monotonicTimeMillis()
                    addresses.nextProviderStarted = true
                    val asset = withTimeoutOrNull(8_000L) { fetch() } ?: error("下一集来源解析超时。")
                    OpeningAddress(asset, (monotonicTimeMillis() - start).coerceAtLeast(0L), wallTimeMillis(), target.network)
                }
            }
        }
        addresses.requests[key] = OpeningRequest(line.sourceId, result)
        // Time spent in the optional admission queue does not use the provider's timeout.
        val quick = withTimeoutOrNull(8_000L) { result.await() }
        if (quick != null) return quick.asset
        if (!addresses.nextProviderStarted) throw CancellationException("下一集暂未取得预读资源")
        return result.await().asset
    }

    private fun takeNextOpeningAddress(episodeId: String, requested: AnimeEpisodeOption?): OpeningAddresses? {
        val addresses = nextOpeningAddresses ?: return null
        val target = addresses.nextTarget ?: return null
        if (!addresses.nextProviderStarted || target !== preparationTarget || target.episodeId != episodeId ||
            addresses.detailOwner != detailGeneration || addresses.restoreEpoch != library.state.value.restoreEpoch ||
            requested != null && !samePlaybackLine(requested, target.option) || !preparationStillCurrent(target) ||
            addresses.requests.values.none { !it.result.isCancelled }) return null
        releaseOpeningAddresses()
        // Only the owner moves. Cancelling the speculative waiter now cannot cancel this request.
        nextOpeningAddresses = null
        openingAddresses = addresses
        return addresses
    }

    private suspend fun readOpeningAddress(addresses: OpeningAddresses, key: PlaybackHistoryKey, sourceId: String,
        fetch: suspend () -> OpeningAddress): OpeningAddress {
        fun start(): OpeningRequest {
            addresses.requests.remove(key)?.result?.cancel()
            val result = addresses.owner.async {
                // The foreground attempt owns its recovery deadline. A detail-owned
                // address may start before that playback window even exists.
                addresses.permits.withPermit {
                    withTimeoutOrNull(8_000L) { fetch() }
                        ?: throw AnimeSourceException(sourceId, AnimeSourceStage.RESOLVE, "本集线路解析超时。")
                }
            }
            return OpeningRequest(sourceId, result).also { addresses.requests[key] = it }
        }
        val existing = addresses.requests[key]?.takeUnless { it.result.isCancelled }
        val address = (existing ?: start()).result.await()
        if (freshOpeningAddress(address)) return address
        return start().result.await().also { check(freshOpeningAddress(it)) { "本集网络或地址已变化，请重新取址。" } }
    }

    private fun freshOpeningAddress(address: OpeningAddress): Boolean {
        val now = wallTimeMillis()
        return address.network == playbackNetworkClass() && now - address.observedAt in 0L until 30_000L &&
            address.asset.expiresAt?.let { it > now } != false
    }

    private fun usableCurrentVideo(snapshot: AnimePlayerState) =
        snapshot.phase == AnimePlayerPhase.READY && !snapshot.ended && snapshot.error == null &&
            snapshot.hasVideoTracks != false && hasPlaybackOutput(snapshot)

    /** A tap on the player's current episode is not a request to auto-select a
     * fresh line. Only this live session can consume it; an error remains retryable. */
    internal fun keepPlayerEpisode(episode: AnimeEpisode, selected: AnimeDownloadEntry?): Boolean {
        val screen = mutableState.value
        val detail = screen.detail ?: return false
        if (detail.subject.id != episode.subjectId || detail.episodesById[episode.id] != episode ||
            playbackPresentation.value != AnimePlaybackPresentation.FULL) return false
        if (screen.resolving || screen.pendingPlayback != null) return screen.playbackTarget?.episode == episode
        if (screen.playbackTarget != null || screen.selectedEpisodeId != episode.id) return false
        val owner = active ?: return false
        val engine = playerInstance ?: return false
        val current = engine.state.value
        // READY can precede the first frame. Reopening in this gap discards
        // precisely the in-flight start the viewer is waiting for.
        val starting = current.phase == AnimePlayerPhase.OPENING ||
            current.phase == AnimePlayerPhase.READY && current.firstFrameRendered == false && current.hasVideoTracks != false
        if (owner.episode.id != episode.id || owner.detail.subject.id != episode.subjectId ||
            owner.libraryEpoch != screen.libraryRestoreEpoch || owner.libraryEpoch != library.state.value.restoreEpoch ||
            !belongsTo(owner, current) || current.inPictureInPicture || current.error != null ||
            !starting && !usableCurrentVideo(current)) return false
        val local = owner.localMedia
        if (local != null) {
            val generation = selected?.completedGeneration ?: return false
            if (selected.id != local.downloadId || !local.matchesManualOriginal(generation) ||
                downloads.state.value.entries.none { it.id == selected.id && it.completedGeneration == generation }) return false
        } else if (selected != null) return false
        if (!current.playWhenReady && current.phase == AnimePlayerPhase.READY && !current.playbackSuppressed) engine.play()
        return true
    }

    private fun currentEpisodeVideo(subjectId: String, episodeId: String): ActivePlayback? {
        val owner = active?.takeIf { it.detail.subject.id == subjectId && it.episode.id == episodeId } ?: return null
        val current = playerInstance?.state?.value ?: return null
        return owner.takeIf { belongsTo(it, current) && usableCurrentVideo(current) && !current.isBuffering }
    }

    internal fun isPlayingVideoFromSource(subjectId: String, episodeId: String, sourceId: String): Boolean =
        currentEpisodeVideo(subjectId, episodeId)?.takeIf { it.localMedia == null }?.option?.sourceId == sourceId

    private fun keepCurrentEpisodeAfterFailedSwitch(subjectId: String, episodeId: String, sourceChoice: Boolean = false,
        rebufferOrigin: AnimePlayerState? = null, driveFailure: String? = null): Boolean {
        val ready = currentEpisodeVideo(subjectId, episodeId)
        // A manual switch may fail while the original is briefly rebuffering. Keep only that
        // already-rendered timeline; a new seek or an unopened/failed player is not a rollback.
        val playing = ready ?: rebufferOrigin?.let { origin ->
            val snapshot = playerInstance?.state?.value ?: return@let null
            val screen = mutableState.value
            active?.takeIf { owner ->
                owner.detail.subject.id == subjectId && owner.episode.id == episodeId &&
                    screen.detail?.subject?.id == subjectId && screen.selectedEpisodeId == episodeId &&
                    owner.localMedia == null && owner.libraryEpoch == library.state.value.restoreEpoch &&
                    belongsTo(owner, origin) && belongsTo(owner, snapshot) &&
                    snapshot.timelineGeneration == origin.timelineGeneration &&
                    snapshot.isBuffering && snapshot.firstFrameRendered == true && usableCurrentVideo(snapshot) &&
                    snapshot.playWhenReady && !snapshot.playbackSuppressed &&
                    (foreground || snapshot.inPictureInPicture)
            }
        } ?: return false
        releaseOpeningAddresses()
        pendingDriveAttempt = null
        mutableState.update { it.copy(resolving = false, autoMatching = false, playbackTarget = null,
            pendingPlayback = null, playbackRecoveryStopReason = null) }
        playing.standbyAddressScheduled = false
        if (ready != null) prepareDetailOpeningAddresses()
        notice(when {
            driveFailure != null -> "已保留当前播放。$driveFailure"
            ready != null -> if (sourceChoice) "所选来源暂不可用，已继续当前播放。" else "所选线路暂不可用，已继续当前播放。"
            sourceChoice -> "所选来源暂不可用，已保留当前线路，仍在缓冲。"
            else -> "所选线路暂不可用，已保留当前线路，仍在缓冲。"
        })
        return true
    }

    private fun validCandidate(choice: PendingPlayback, respectFixedSource: Boolean = true): Boolean {
        if (choice.localMedia != null) {
            val original = choice.offlineSeries?.original ?: return true
            return downloads.state.value.entries.any {
                it.id == original.id && it.status == AnimeDownloadStatus.COMPLETED &&
                    it.completedGeneration == original.completedGeneration
            }
        }
        if (choice.option.sourceId == CLOUD_SOURCE || choice.asset.driveFile != null) {
            val drive = choice.drive ?: return false
            val file = choice.asset.driveFile ?: return false
            return choice.option.sourceId == CLOUD_SOURCE && choice.asset.sourceId == CLOUD_SOURCE &&
                choice.option.episode.id == file.key && choice.asset.sourceEpisodeId == file.key &&
                drive.item?.file == file && drive.episode == choice.episode && drive.transcode == choice.asset.driveTranscoded &&
                choice.asset.episodeId == choice.episode.id && choice.asset.subjectId == choice.detail.subject.id &&
                choice.option.catalog.id == file.accountId && choice.sourceRevision == file.accountId &&
                drive.account != null && drive.account == cloud?.account(file.accountId) &&
                !file.directory && drive.account.id == file.accountId &&
                library.state.value.confirmedCloudMappings[choice.detail.subject.id]?.get(choice.episode.id) ==
                    portableMediaKey(drive.account, file) &&
                choice.asset.route == playbackHistoryRoute(CLOUD_SOURCE) &&
                mutableState.value.detail?.ownsResumeEpisode(choice.detail.subject.id, choice.episode.id) == true
        }
        if (choice.option.sourceId == CLOUD_SHARE_SOURCE || choice.quarkFile != null) {
            val file = choice.quarkFile
            return choice.option.sourceId == CLOUD_SHARE_SOURCE && choice.asset.sourceId == CLOUD_SHARE_SOURCE &&
                choice.option.episode.id == choice.asset.sourceEpisodeId && choice.asset.episodeId == choice.episode.id &&
                (file == null || file.key == choice.asset.sourceEpisodeId && choice.asset.id == "share-${file.key}" &&
                    cloud?.quarkShares?.auth?.account?.value?.id == file.accountId) &&
                choice.asset.route == cloud?.route() &&
                mutableState.value.detail?.ownsResumeEpisode(choice.detail.subject.id, choice.episode.id) == true
        }
        return (!respectFixedSource || explicitPlaybackSource(choice.detail.subject.id)?.let { it == choice.option.sourceId } != false) &&
            sources.provider(choice.option.sourceId) != null && sourceRevision(choice.option.sourceId) == choice.sourceRevision &&
            (!choice.bypassMediaCache || library.state.value.settings.automaticRecoveryAttempts > 0) &&
            (choice.preferredHeight == null || choice.preferredHeight == library.state.value.settings.preferredSourceHeight) &&
            choice.asset.sourceRevision == discoverySourceRevision(choice.option.sourceId) &&
            (choice.asset.expiresAt == null || choice.asset.expiresAt > wallTimeMillis()) &&
            choice.asset.route == playbackHistoryRoute(choice.option.sourceId) &&
            (choice.savedResumeInput?.let { input -> ownsSavedResume(input) &&
                input.checkpoint.episodeId == choice.episode.id && input.checkpoint.assetId == choice.asset.id &&
                input.checkpoint.sourceId == choice.option.sourceId }
                ?: (currentPlaybackLine(choice.episode.id, choice.option) != null))
    }

    private fun playbackResumeLineKey(choice: PendingPlayback): String? {
        if (choice.localMedia != null || choice.option.sourceId != choice.asset.sourceId ||
            choice.option.episode.id != choice.asset.sourceEpisodeId) return null
        val subjectId = choice.detail.subject.id
        val bindings = library.loadedReadableSnapshot()?.bindings ?: return null
        val binding = bindings.singleOrNull { it.subjectId == subjectId && it.catalog.sourceId == choice.option.sourceId &&
            it.catalog.id == choice.option.catalog.id && it.catalog.url == choice.option.catalog.url } ?: return null
        val bindingKey = animeResumeBindingKey(binding, choice.episode.id, choice.asset.sourceRevision)
        return animeResumeLineKey(bindingKey, choice.option.episode)
    }

    private fun checkHandoffStart(choice: PendingPlayback, stored: AnimeLibraryState): Boolean {
        val id = choice.detail.subject.id
        val episode = choice.episode.id
        val version = stored.handoffVersion(id, episode)
        val request = choice.handoff
        if (request != null) {
            val row = request.progress
            check(stored.restoreEpoch == request.epoch && version == request.version &&
                (row == null || (!stored.readUnavailable && stored.ownedProgress(id, row.episodeId) == row &&
                    (if (row.episodeId == episode) row.matchesEpisode(choice.episode)
                    else episodeForCheckpoint(choice.detail, row)?.id == episode)))) {
                "接力记录已变化，请重新选择剧集。"
            }
            return false
        }
        val saved = stored.ownedProgress(id, episode) ?: playbackIntent?.takeIf {
            it.subjectId == id && it.episodeId == episode
        }?.resumeCheckpoint?.takeIf { row ->
            stored.ownedProgress(id, row.episodeId) == row && episodeForCheckpoint(choice.detail, row)?.id == episode
        } ?: return false
        if (saved.completed || saved.positionMs <= 0L || saved.subjectId != id ||
            saved.episodeId == episode && !saved.matchesEpisode(choice.episode) ||
            !saved.isHandoff && saved.localDownloadId == null) return false
        // The peer sent no stream identity. A matching episode number or runtime cannot prove
        // an identical cut. Never transfer an offline playhead to a stream without a choice either.
        pending = choice.copy(positionMs = saved.positionMs, pendingRecoverySeek = null,
            preservedTimeline = ResumeTimeline(saved.assetId, saved.positionMs, saved.durationMs.takeIf { it > 0L }, null),
            handoff = HandoffRequest(stored.restoreEpoch, version, saved))
        mutableState.update { it.copy(resolving = false, pendingPlayback = AnimePlaybackChoice(
            choice.episode, choice.option, saved.positionMs, if (saved.isHandoff) saved.sourceId else "离线",
            handoff = saved.isHandoff, previousDurationMs = saved.durationMs)) }
        return true
    }

    private suspend fun startPlayback(choice: PendingPlayback, rememberPrevious: Boolean = true,
        inheritEnhancementSession: String? = null, explicitEnhancementPolicy: EnhancementPolicy? = null,
        expectedViewingPolicy: EnhancementPolicy? = null, explicitOriginalFallback: Boolean = false) {
        check(validCandidate(choice)) { "来源、网络路线或集数对应已变化，请重新解析。" }
        if (choice.generation != resolveGeneration) return
        if (!sourceMeasurementsUserRequested) cancelEpisodeSourceMeasurements()
        check(mutableState.value.detail?.subject?.id == choice.detail.subject.id) {
            "来源关联已变化，请重新选择这一集。"
        }
        if (inheritEnhancementSession != null && expectedViewingPolicy != null &&
            !sameViewingEffects(expectedViewingPolicy,
                enhancementCenter.settings.policy(EnhancementContent.ANIME, inheritEnhancementSession))) {
            val owner = active ?: return
            val snapshot = playerInstance?.state?.value?.takeIf { belongsTo(owner, it) } ?: return
            val local = owner.localMedia ?: return
            openDownload(local.downloadId, fallback = null,
                continuation = PlaybackReceipt(owner, snapshot.positionMs, snapshot.playWhenReady))
            return
        }
        val old = active
        val libraryState = library.state.value
        check(choice.detail.isLocalVideo || mutableState.value.libraryRestoreEpoch == libraryState.restoreEpoch) {
            "观看记录已恢复，请重新打开番剧。"
        }
        choice.readPosition?.let { read ->
            check(libraryState.positionRead(choice.episode) == read) {
                "本集的接力记录已变化，原进度已保留。请重新选集。"
            }
        }
        val sameEpisode = old?.takeIf { it.detail.subject.id == choice.detail.subject.id &&
            it.episode.id == choice.episode.id && it.episode.kind == choice.episode.kind &&
            it.episode.number == choice.episode.number && it.libraryEpoch == libraryState.restoreEpoch }
        val storedPosition = if (choice.detail.isLocalVideo) null else
            libraryState.ownedProgress(choice.detail.subject.id, choice.episode.id)
        val conflictingEpisode = storedPosition != null &&
            !storedPosition.matchesEpisode(choice.episode, legacyOwnerVerified = true)
        if ((choice.handoff != null || choice.localMedia == null && rememberPrevious && sameEpisode == null) &&
            checkHandoffStart(choice, libraryState)) return
        val engine = player
        val oldSnapshot = engine.state.value
        val switching = choice.liveSwitch
        if (switching != null) {
            check(sameEpisode === switching.owner && ownsLiveSwitch(switching, oldSnapshot)) {
                "当前播放位置已变化，请重新选择线路。"
            }
        }
        if (choice.asset.sourceId != LOCAL_VIDEO_SOURCE) playingLocalQueue = null
        val recovering = old?.takeIf { it.recoveryTimeline != null && it.episode.id == choice.episode.id &&
            it.detail.subject.id == choice.detail.subject.id && recoveryFor(choice.episode) != null }
        if (recovering != null && (!belongsTo(recovering, oldSnapshot) ||
                oldSnapshot.timelineGeneration != recovering.recoveryTimeline)) {
            cancelPlaybackResolution()
            return
        }
        val continuingSnapshot = if (inheritEnhancementSession != null) {
            val owner = old ?: return
            if ("anime:${owner.asset.id}:${owner.playerGeneration}" != inheritEnhancementSession ||
                !belongsTo(owner, oldSnapshot)) return
            // Use the latest seek and pause state at the handoff.
            oldSnapshot
        } else oldSnapshot.takeIf { switching != null }
        if (old != null) {
            savePlaybackAtHandoff(old, oldSnapshot)
            checkpointWatchTime(old, oldSnapshot, WatchCheckpoint.FLUSH)
        }
        if (rememberPrevious && old != null && old.detail.subject.id == choice.detail.subject.id &&
            belongsTo(old, oldSnapshot) && oldSnapshot.phase == AnimePlayerPhase.READY && hasPlaybackOutput(oldSnapshot))
            rollback = PlaybackReceipt(old, oldSnapshot.positionMs, oldSnapshot.playWhenReady, oldSnapshot.durationMs)
        else if (old?.detail?.subject?.id != choice.detail.subject.id) rollback = null
        val nextEpoch = (playbackEpochs[choice.detail.subject.id] ?: 0L) + 1L
        playbackEpochs[choice.detail.subject.id] = nextEpoch
        pending = null
        pendingDriveAttempt = null
        mutableResumeOffer.value = null
        mutableEndingOffer.value = null
        mutableOpeningOffer.value = null
        mutableAdvanceHold.value = if (sameEpisode != null && belongsTo(sameEpisode, oldSnapshot) &&
            sameEpisode.playerGeneration == mutableAdvanceHold.value &&
            sameEpisode.episode.kind == choice.episode.kind) oldSnapshot.sessionGeneration + 1 else null
        val requestedPosition = if (conflictingEpisode && sameEpisode == null) 0L
            else continuingSnapshot?.positionMs ?: choice.positionMs
        val position = if (requestedPosition > 0 || !choice.useSourceStart || conflictingEpisode) requestedPosition
            else choice.asset.startPositionMs?.coerceAtLeast(0) ?: 0L
        val labelledAsset = choice.asset.copy(subjectId = choice.detail.subject.id,
            subjectTitle = choice.detail.subject.title, episodeTitle = choice.episode.title)
        val healthNetwork = playbackNetworkClass().takeIf {
            choice.localMedia == null && choice.resolutionId == null && choice.asset.driveFile == null
        }
        val offlineHandoff = if (choice.offlineSeries != null && requestedPosition == 0L &&
            sameEpisode?.localMedia?.downloadId != choice.localMedia?.downloadId)
            storedPosition?.takeIf {
                !it.completed && it.subjectId == choice.detail.subject.id && it.positionMs > 0L &&
                    (it.isHandoff || it.assetId != choice.asset.id || it.sourceId != choice.asset.sourceId ||
                        it.localDownloadId != null && it.localDownloadId != choice.localMedia?.downloadId)
            } else null
        val playWhenReady = continuingSnapshot?.playWhenReady ?: oldSnapshot.playWhenReady.takeIf { recovering != null } ?: choice.playWhenReady
        if (old == null || old.libraryEpoch != libraryState.restoreEpoch || choice.detail.isLocalVideo ||
            old.detail.subject.id != choice.detail.subject.id) mutableSubtitleChoice.value = null
        active = ActivePlayback(choice.detail, choice.episode, choice.option, labelledAsset,
            nextEpoch, engine.state.value.sessionGeneration + 1, libraryState.restoreEpoch,
            openedAt = monotonicTimeMillis(),
            watchTime = AnimeWatchTimeCursor(choice.detail.subject.id, libraryState.restoreEpoch,
                libraryState.clearedHistoryAt[choice.detail.subject.id]),
            handoffVersion = if (offlineHandoff != null || conflictingEpisode && sameEpisode == null) -1L else sameEpisode?.handoffVersion ?:
                libraryState.handoffVersion(choice.detail.subject.id, choice.episode.id),
            // Editing a credits marker must not immediately finish the video under the editor.
            skips = libraryState.entries[choice.detail.subject.id]?.episodeSkips?.takeUnless { choice.detail.isLocalVideo }
                ?: libraryState.settings.defaultSkips,
            drive = choice.drive, quarkFile = choice.quarkFile,
            intent = playbackIntent?.takeIf { it.subjectId == choice.detail.subject.id && it.episodeId == choice.episode.id }
                ?: recovering?.takeUnless { it.playbackStarted }?.intent?.takeIf { it.fromBeginning },
            sourceRevision = choice.sourceRevision, localMedia = choice.localMedia, offlineSeries = choice.offlineSeries,
            openingSkipped = position > 0L || choice.preservedTimeline != null,
            keepEnding = old != null && old.keepEnding && old.libraryEpoch == libraryState.restoreEpoch &&
                old.detail.subject.id == choice.detail.subject.id && old.episode.id == choice.episode.id &&
                old.episode.kind == choice.episode.kind,
            resumeLineKey = playbackResumeLineKey(choice),
            automaticIntent = choice.automaticIntent, explicitResolutionId = choice.resolutionId,
            preservedTimeline = if (switching != null && position > 0L)
                currentTimeline(switching.owner, oldSnapshot, position) else choice.preservedTimeline,
            openingPlayWhenReady = playWhenReady,
            openingTimeline = oldSnapshot.timelineGeneration + 1, pendingRecoverySeek = choice.pendingRecoverySeek,
            timeNativeStartup = choice.automaticIntent && playWhenReady && foreground && healthNetwork != null &&
                position == 0L && continuingSnapshot == null && recovering == null && choice.pendingRecoverySeek == null,
            healthKeys = healthNetwork?.let { network ->
                healthKeys(choice.option, labelledAsset.sourceRevision, labelledAsset.route,
                    choice.preferredHeight ?: mutableState.value.settings.preferredSourceHeight, network)
            }.orEmpty(),
            healthNetwork = healthNetwork,
            healthPreferredHeight = choice.preferredHeight ?: mutableState.value.settings.preferredSourceHeight)
        active?.keptHandoffVersion = sameEpisode?.keptHandoffVersion
        active?.openingConflict = if (offlineHandoff != null || conflictingEpisode && sameEpisode == null)
            libraryState.handoffVersion(choice.detail.subject.id, choice.episode.id) else sameEpisode?.openingConflict
        updateHandoffOffer(libraryState)
        if (downloadsOwner.isInitialized()) downloads.protectPlayback(active?.localMedia?.downloadId)
        active?.let { owner ->
            if (explicitOriginalFallback) owner.originalFallbackRequest = choice.generation
            val session = "anime:${owner.asset.id}:${owner.playerGeneration}"
            val sessionEnhancementOverride = inheritEnhancementSession?.let {
                enhancementCenter.settings.sessions.value[it]?.policy
            } ?: explicitEnhancementPolicy
            enhancementCenter.settings.registerAnimeSession(session, owner.detail.subject.id)
            if (sessionEnhancementOverride != null)
                enhancementCenter.settings.setSessionOverride(session, EnhancementContent.ANIME, sessionEnhancementOverride)
            owner.viewingPolicy = enhancementCenter.settings.policy(EnhancementContent.ANIME, session)
                .forAnimePlayback(enhancementCenter.inventory.value)
        }
        danmaku.setContext(active?.takeUnless { it.detail.isLocalVideo }?.let(::playbackKey))
        lastCheckpointAt = 0L
        lastSavedPosition = -1L
        lastSavedPhase = null
        mutableState.update { it.copy(resolving = false, selectedEpisodeId = choice.episode.id, pendingPlayback = null,
            playbackTarget = null, selectedPlaybackOption = choice.option.takeIf { choice.localMedia == null },
            canRestorePlayback = false, sourceError = null, playbackRecoveryStopReason = null,
            playbackFirstFrameMs = null, playbackIntentFirstFrameMs = null,
            playbackRouteMode = choice.asset.route.mode.takeIf { choice.localMedia == null },
            driveCacheRequested = choice.asset.driveFile == null || !choice.bypassMediaCache,
            driveTranscoded = choice.asset.driveTranscoded, driveCanTranscode = choice.asset.driveCanTranscode,
            sourceDanmakuAvailable = active?.let(::hasSourceDanmaku) == true,
            playbackResolutions = choice.asset.resolutions, selectedResolutionId = choice.resolutionId ?:
                choice.asset.resolutions.singleOrNull { item -> item.url == choice.asset.url }?.id) }
        engine.configure(playerOptions(mutableState.value.settings))
        val owner = active
        engine.open(AnimePlayerRequest(labelledAsset, position, playWhenReady, choice.localMedia,
            catalogueDurationMs = choice.episode.durationMs,
            shortMediaReferenceDurationMs = referenceEpisodeDuration(choice.episode),
            bypassMediaCache = choice.bypassMediaCache, hasStartupAlternative = owner?.takeIf { it.localMedia == null }?.let { playback ->
                { hasRecoveryAlternative(playback) }
            }, onStartupWaitExpired = owner?.takeIf { it.automaticIntent && it.localMedia == null }?.let { playback ->
                val notify: suspend (Long, Boolean) -> Unit = { timeline, originResponded ->
                    recoverStalledStartup(playback, timeline, originResponded)
                }
                notify
            }))
        if (owner != null && owner === active) observePlaybackEnhancement()
        if (owner != null && owner.localMedia == null && choice.asset.driveFile == null &&
            choice.detail.ownsResumeEpisode(choice.detail.subject.id, choice.episode.id)) {
            startSourceAggregation(choice.detail, episodeId = choice.episode.id)
            if (libraryState.settings.automaticRecoveryAttempts > 0) prepareDetailOpeningAddresses()
        }
    }

    fun restorePreviousPlayback() {
        val receipt = rollback ?: return
        val previous = receipt.playback
        previous.drive?.let { drive ->
            if (handoffCurrent(previous) &&
                mutableState.value.detail?.ownsResumeEpisode(previous.detail.subject.id, previous.episode.id) == true) {
                openDrive(drive.copy(restorePosition = receipt.positionMs, restorePlaying = receipt.playWhenReady,
                    restoreRequest = HandoffRequest(previous.libraryEpoch, previous.handoffVersion)), retry = true)
            } else notice("原播放记录已变化，请重新选择本集文件。")
            return
        }
        if (tryRestorePreviousPlayback(receipt, onStale = { reopenPreviousSource(receipt) })) return
        if (previous.detail.subject.id == mutableState.value.detail?.subject?.id) reopenPreviousSource(receipt)
    }

    private fun reopenPreviousSource(receipt: PlaybackReceipt) {
        val previous = receipt.playback
        if (previous.localMedia == null &&
            playFromSource(previous.episode.id, previous.option.sourceId, previous.detail.subject.id)) return
        notice("原播放地址已失效，请重新选择来源。")
    }

    private fun canFollowLiveLine(owner: ActivePlayback, snapshot: AnimePlayerState) =
        active === owner && belongsTo(owner, snapshot) && handoffCurrent(owner) && owner.localMedia == null &&
            owner.asset.driveFile == null && owner.option.sourceId != CLOUD_SHARE_SOURCE &&
            usableCurrentVideo(snapshot) && !snapshot.awaitingSeek && owner.pendingRecoverySeek == null &&
            owner.preservedTimeline?.let { snapshot.positionMs >= it.positionMs && !snapshot.isBuffering } != false &&
            owner.sourceRevision == sourceRevision(owner.option.sourceId) && resumeLineCurrent(owner)

    private fun ownsLiveSwitch(switching: LiveLineSwitch, snapshot: AnimePlayerState) =
        snapshot.timelineGeneration == switching.timeline &&
            (switching.durationMs <= 0L || snapshot.durationMs == switching.durationMs) &&
            canFollowLiveLine(switching.owner, snapshot)

    private fun tryRestorePreviousPlayback(receipt: PlaybackReceipt, followCurrent: Boolean = false,
        onStale: () -> Unit): Boolean {
        val previous = receipt.playback
        // Returning to a cached line via the picker follows the current playhead. Explicit
        // rollback after failure still restores the receipt, including its pause state.
        val current = active?.takeIf { followCurrent && it.detail.subject.id == previous.detail.subject.id &&
            it.episode.id == previous.episode.id }
        val switching = current?.let { owner ->
            val snapshot = playerInstance?.state?.value ?: return false
            val pending = owner.preservedTimeline
            if (handoffCurrent(owner) && belongsTo(owner, snapshot) && pending != null &&
                pending.assetId == previous.asset.id && pending.positionMs == receipt.positionMs &&
                snapshot.positionMs < pending.positionMs) return@let null
            if (!canFollowLiveLine(owner, snapshot) || previous.asset.driveFile != null ||
                previous.option.sourceId == CLOUD_SHARE_SOURCE || previous.localMedia != null) return false
            val timeline = currentTimeline(owner, snapshot, snapshot.positionMs)
            if (timeline.positionMs > 0L &&
                !canResumeTimeline(previous.detail.subject.id, previous.episode.id, timeline, previous.option, previous.asset) &&
                recoveryPointFor(timeline, previous.option)?.fits(receipt.durationMs) != true) return false
            LiveLineSwitch(owner, snapshot.timelineGeneration, snapshot.durationMs)
        }
        val choice = PendingPlayback(previous.detail, previous.episode, previous.option, previous.asset,
            receipt.positionMs, resolveGeneration, previous.sourceRevision, receipt.playWhenReady,
            resolutionId = previous.explicitResolutionId, localMedia = previous.localMedia, useSourceStart = false,
            quarkFile = previous.quarkFile, bypassMediaCache = previous.option.sourceId == CLOUD_SHARE_SOURCE,
            automaticIntent = previous.automaticIntent, preservedTimeline = previous.preservedTimeline.takeIf { switching == null },
            liveSwitch = switching,
            offlineSeries = previous.offlineSeries,
            handoff = HandoffRequest(previous.libraryEpoch, previous.handoffVersion))
        if (previous.detail.subject.id != mutableState.value.detail?.subject?.id ||
            !handoffCurrent(previous) ||
            !validCandidate(choice, respectFixedSource = false)) return false
        val fixedSource = explicitPlaybackSource(choice.detail.subject.id)
        if (choice.localMedia == null && fixedSource != null && fixedSource != choice.option.sourceId)
            changePlaybackSourcePreference(choice.detail.subject, choice.option.sourceId.takeUnless { it == CLOUD_SHARE_SOURCE })
        restoreFullPlayback()
        cancelPlaybackResolution()
        clearPreparation()
        resetPlaybackRecoveryWindow()
        val restored = choice.copy(generation = resolveGeneration)
        scope.launch {
            try {
                if (restored.generation != resolveGeneration) return@launch
                startPlayback(restored, rememberPrevious = false)
                rollback = null
                notice(if (switching != null) "已切回原线路，接着当前进度播放。" else "已恢复上次播放。")
            } catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) {
                if (restored.generation == resolveGeneration) {
                    if (rollback === receipt) rollback = null
                    onStale()
                }
            }
        }
        return true
    }

    fun selectResolution(id: String) {
        val owner = active ?: return
        val resolution = owner.asset.resolutions.singleOrNull { it.id == id } ?: return
        val snapshot = playerInstance?.state?.value ?: return
        if (!belongsTo(owner, snapshot)) return
        val asset = assetWithResolution(owner.asset, owner.option.episode, resolution)
        val subjectId = owner.detail.subject.id
        val episodeId = owner.episode.id
        // Returning to the exact watched variant is different from carrying a spare's unaligned playhead.
        val position = owner.preservedTimeline?.takeIf {
            it.assetId == asset.id && asset.id != owner.asset.id && snapshot.positionMs < it.positionMs &&
                ownsResumeTimeline(owner, snapshot)
        }?.let { held ->
            val saved = library.progressFor(subjectId, episodeId)
            held.positionMs.takeIf { position ->
                saved != null && saved.subjectId == subjectId && !saved.completed &&
                    saved.assetId == held.assetId && saved.positionMs == position &&
                    !canResumeTimeline(subjectId, episodeId, held, owner.option, owner.asset) &&
                    recoveryPointFor(held, owner.option)?.fits(snapshot.durationMs) != true
            }
        } ?: snapshot.positionMs
        cancelPlaybackResolution()
        clearPreparation()
        resetPlaybackRecoveryWindow()
        val choice = PendingPlayback(owner.detail, owner.episode, owner.option, asset,
            position, resolveGeneration, owner.sourceRevision, snapshot.playWhenReady, id,
            useSourceStart = false, automaticIntent = owner.automaticIntent,
            preservedTimeline = owner.preservedTimeline)
        scope.launch {
            try { startPlayback(choice) }
            catch (cancel: CancellationException) { throw cancel }
            catch (failure: Exception) { notice(failure.message ?: "清晰度切换未完成。") }
        }
    }

    private fun assetWithResolution(asset: AnimePlaybackAsset, episode: AnimeSourceEpisode, resolution: AnimeResolution) =
        asset.copy(id = asset.sourceId + ":quality:" +
            dev.mangaflow.anime.sources.animeHash(episode.id + "\n" + resolution.id + "\n" +
                dev.mangaflow.anime.sources.animeContentIdentity(resolution.url)),
            url = resolution.url, mimeType = resolution.mimeType, headers = resolution.headers,
            preferredAdaptiveHeight = 0)

    private fun preferredSourceAsset(asset: AnimePlaybackAsset, episode: AnimeSourceEpisode, targetHeight: Int): AnimePlaybackAsset {
        // An unlabelled primary can be an adaptive master. In automatic mode let its native player adapt.
        val playable = asset.resolutions.filter { animePlaybackFormatSupported(it.url, it.mimeType) }
        val primarySupported = animePlaybackFormatSupported(asset)
        val variants = playable.mapNotNull { option -> animeDeclaredHeight(option.label)?.let { it to option } }
        val primaryIsLabelled = variants.any { (_, option) -> option.url == asset.url && option.headers == asset.headers }
        val selected = if (targetHeight > 0 || primaryIsLabelled || !primarySupported)
            variants.minByOrNull { animeRenditionOrder(it.first, targetHeight) }?.second
                ?: playable.firstOrNull().takeIf { !primarySupported }
        else null
        val result = if (selected == null || selected.url == asset.url && selected.headers == asset.headers &&
            (selected.mimeType == null || selected.mimeType == asset.mimeType)) asset
            else assetWithResolution(asset, episode, selected)
        return if (result.preferredAdaptiveHeight == targetHeight) result else result.copy(preferredAdaptiveHeight = targetHeight)
    }

    private fun refreshSourceAsset(asset: AnimePlaybackAsset, episode: AnimeSourceEpisode, targetHeight: Int,
        failed: AnimePlaybackAsset): AnimePlaybackAsset {
        val preferred = preferredSourceAsset(asset, episode, targetHeight)
        // A refreshed signature or session header can repair the same media object.
        if (preferred.url != failed.url || preferred.headers != failed.headers ||
            preferred.mimeType != failed.mimeType) return preferred
        val failedAddress = animeContentIdentity(failed.url)
        if (animeContentIdentity(asset.url) != failedAddress && animePlaybackFormatSupported(asset))
            return asset.copy(preferredAdaptiveHeight = targetHeight)
        val otherResolutions = asset.resolutions.filter { animeContentIdentity(it.url) != failedAddress &&
            animePlaybackFormatSupported(it.url, it.mimeType) }
        val next = otherResolutions.firstOrNull() ?: return preferred
        val alternate = assetWithResolution(asset, episode, next).copy(resolutions = otherResolutions)
        return preferredSourceAsset(alternate, episode, targetHeight).copy(resolutions = asset.resolutions)
    }

    fun retryPlayback() {
        val screen = state.value
        if (!foreground || screen.resolving || screen.pendingPlayback != null ||
            screen.libraryRestoreEpoch != library.state.value.restoreEpoch) return
        val target = screen.playbackTarget
        if (target?.sourceId == CLOUD_SOURCE) {
            val request = pendingDriveAttempt?.takeIf { it.episode.id == target.episode.id &&
                it.episode.subjectId == target.episode.subjectId } ?: return
            openDrive(request, retry = true)
            return
        }
        if (target?.sourceId == CLOUD_SHARE_SOURCE) {
            if (canRenewQuarkVideo(target.episode)) active?.let(::renewQuarkVideo)
            return
        }
        mutableState.value.playbackTarget?.takeIf { it.error != null }?.let {
            if (it.savedResume) {
                if (!startSavedResume(it.episode.subjectId, it.episode.id, retry = true))
                    resumeEpisode(it.episode.subjectId, it.episode.id)
                return
            }
            if (it.requestedSourceId != null) {
                if (it.requestedSourceId != explicitPlaybackSource(it.episode.subjectId))
                    notice("固定来源已变化，请重新选择本集来源。")
                else playFromSource(it.episode.id, it.requestedSourceId, it.episode.subjectId)
                return
            }
            retryOnlineEpisode(it.episode, it.manualOption, hasExactSavedPosition(it.episode))
            return
        }
        val current = active ?: return
        if (current.localMedia != null) player.retry()
        else if (current.drive != null) {
            if (current.libraryEpoch == library.state.value.restoreEpoch && screen.selectedEpisodeId == current.episode.id)
                openDrive(current.drive, retry = true)
        }
        else if (current.quarkFile != null) renewQuarkVideo(current)
        else if (current.option.sourceId == CLOUD_SHARE_SOURCE) notice("请在本集网盘资源中重新选择分享文件。")
        else if (mutableState.value.detail?.ownsResumeEpisode(current.detail.subject.id, current.episode.id) != true) {
            if (!startSavedResume(current.detail.subject.id, current.episode.id, retry = true))
                notice("上次观看记录或线路已变化，位置仍保留。")
        }
        else retryOnlineEpisode(current.episode, current.option.takeUnless { current.automaticIntent },
            current.intent?.exactSavedPosition == true)
    }

    private fun retryOnlineEpisode(episode: AnimeEpisode, selected: AnimeEpisodeOption?, exactPosition: Boolean) {
        val fixed = explicitPlaybackSource(episode.subjectId)
        val line = selected?.let { currentPlaybackLine(episode.id, it) }
        if (state.value.detail?.ownsResumeEpisode(episode.subjectId, episode.id) != true ||
            selected != null && (line == null || fixed != null && line.sourceId != fixed ||
                !canAttemptPlaybackLine(episode.id, line))) {
            notice("上次线路已变化，请重新选择本集来源。")
            return
        }
        playEpisode(episode.id, line, exactSavedPosition = exactPosition, onlineOnly = true)
    }

    fun closePlayback() = stopPlayback(discardCheckpoint = false)

    private fun stopPlayback(discardCheckpoint: Boolean) {
        val updateForeground = foreground != applicationForeground
        mutablePlaybackPresentation.value = AnimePlaybackPresentation.FULL
        mutableRestorePlaybackView.value = false
        cancelEpisodeSourceMeasurements()
        if (!discardCheckpoint) flushPlayback()
        else active?.let { playbackEpochs[it.detail.subject.id] = it.epoch + 1 }
        cancelPlaybackResolution()
        clearPreparation()
        rollback = null
        playbackDiscoveryJob?.cancel()
        playbackDiscoveryJob = null
        active = null
        enhancementObserver?.cancel()
        enhancementObserver = null
        playingLocalQueue = null
        mutableHandoffOffer.value = null
        mutableResumeOffer.value = null
        mutableEndingOffer.value = null
        mutableOpeningOffer.value = null
        mutableAdvanceHold.value = null
        mutableSubtitleChoice.value = null
        danmaku.setContext(null)
        playerInstance?.stop()
        if (downloadsOwner.isInitialized()) {
            downloads.protectPlayback(null)
            downloads.setPlaybackBusy(false)
        }
        mutableState.update { it.copy(selectedEpisodeId = null, playbackResolutions = emptyList(),
            detail = it.detail?.takeUnless { detail -> detail.isLocalVideo },
            selectedResolutionId = null, canRestorePlayback = false, sourceDanmakuAvailable = false,
            selectedPlaybackOption = null, playbackFirstFrameMs = null, playbackIntentFirstFrameMs = null,
            playbackRouteMode = null) }
        if (updateForeground) updatePlaybackForeground()
    }

    internal fun observeCatalogue(owner: Any, visible: Boolean) {
        if (visible) catalogueOwners.add(owner) else catalogueOwners.remove(owner)
        updateCatalogueVisibility()
    }

    private fun updateCatalogueVisibility() {
        val visible = applicationForeground && catalogueOwners.isNotEmpty()
        if (visible == catalogueVisible) return
        catalogueReady.value = visible
        idleAddressRelease?.cancel()
        idleAddressRelease = null
        if (!catalogueVisible) {
            // A brief drawer/back gesture can obscure a detail, but must not repeatedly
            // release and re-resolve the same opening. Playback owns its standby address.
            if (active == null && (openingAddresses != null || savedResumeOpening != null)) {
                idleAddressRelease = scope.launch {
                    delay(600L)
                    if (!catalogueVisible && active == null && !mutableState.value.resolving &&
                        pending == null && resumeRequest == null) {
                        releaseOpeningAddresses()
                        releaseSavedResume()
                    }
                }
            }
            return
        }
        val subject = mutableState.value.detail?.subject ?: return
        if (active == null) prepareDetailOpeningAddresses()
        ensureDetailInformation(subject.id)
        val deferred = deferredDetailRatings.toList()
        deferredDetailRatings.clear()
        deferred.forEach { provider ->
            currentRatingSubject(provider)?.let { reference ->
                startDetailRating(provider, reference, subject.id, detailGeneration)
            }
        }
    }

    fun setForeground(value: Boolean) {
        applicationForeground = value
        observeCatalogueSearch(observedReference)
        // A detached player may stay in front while the catalogue window is hidden.
        sourceBrowse.setVisible(directoryVisible && value)
        updatePlaybackForeground()
        updateCatalogueVisibility()
        if (value && discoveryVisible) ensureDiscovery()
        else if (value && discoveryTagsVisible) updateTagDiscoveryVisibility()
        else if (!value) discoveryLoads.visible(emptySet())
    }

    private fun updatePlaybackForeground() {
        val value = applicationForeground || playbackPresentation.value == AnimePlaybackPresentation.DETACHED
        foreground = value
        if (!value) {
            active?.timeNativeStartup = false
            if (playerInstance?.state?.value?.inPictureInPicture != true) active?.sustainedHealth?.interrupt()
        }
        if (!value) startupHealthEvidence?.let(::retireInterruptedStartup)
        if (!value && playerInstance?.state?.value?.inPictureInPicture != true &&
            !mutableState.value.settings.backgroundAudio) {
            // Invalidate the request now. A late network result must not start a new
            // player just because the app returned to the foreground in the meantime.
            val pendingHistory = resumeRequest != null
            cancelPendingResume()
            val screen = mutableState.value
            if (screen.resolving && screen.playbackTarget != null) {
                interruptPlaybackResolution("切到后台时已暂停准备，请手动重试。", inBackground = true)
            } else if (screen.resolving) {
                // An offline file may still be acquiring its handle or checking the exact version.
                cancelPlaybackResolution()
                notice("切到后台时已停止打开文件，请重新选择。")
            } else if (pendingHistory) notice("切到后台时已暂停续看，观看位置已保留。")
        }
        if (!value) flushPlayback()
        playerInstance?.setForeground(value)
        if (!value) {
            clearPreparation()
            cancelOnlineVideo(clear = true)
            if (!mutableState.value.resolving) releaseSavedResume()
            if (active == null && !mutableState.value.resolving) releaseOpeningAddresses()
        }
        if (value && active != null) prepareDetailOpeningAddresses()
    }

    fun flushPlayback() {
        val owner = active ?: return
        val snapshot = playerInstance?.state?.value ?: return
        checkpoint(owner, snapshot, force = true)
        checkpointWatchTime(owner, snapshot, WatchCheckpoint.FLUSH)
    }

    private fun handoffCurrent(owner: ActivePlayback): Boolean {
        val stored = library.state.value
        return owner.libraryEpoch == stored.restoreEpoch &&
            stored.handoffVersion(owner.detail.subject.id, owner.episode.id) == owner.handoffVersion
    }

    private fun currentHandoff(owner: ActivePlayback, stored: AnimeLibraryState): AnimeHandoffOffer? {
        if (owner.detail.isLocalVideo || stored.readUnavailable || owner.libraryEpoch != stored.restoreEpoch) return null
        return stored.playerHandoff(owner.detail, owner.episode, owner.asset.id, owner.playerGeneration,
            owner.handoffVersion, owner.keptHandoffVersion, owner.openingConflict)
    }

    private fun updateHandoffOffer(stored: AnimeLibraryState) {
        val offer = active?.let { currentHandoff(it, stored) }
        active?.let { owner -> if (owner.handoffSeek?.offer != offer) owner.handoffSeek = null }
        if (offer != null) {
            active?.pendingRecoverySeek = null
            mutableResumeOffer.value = null
        }
        mutableHandoffOffer.value = offer
    }

    /** Only an explicit choice for the displayed session can restart writes after a peer update. */
    internal fun chooseHandoff(offer: AnimeHandoffOffer, shown: AnimePlayerState, useSaved: Boolean) {
        chooseHandoff(offer, shown, if (useSaved) AnimeHandoffAction.SEEK else AnimeHandoffAction.LOCAL)
    }

    internal fun chooseHandoff(offer: AnimeHandoffOffer, shown: AnimePlayerState, action: AnimeHandoffAction) {
        val owner = active ?: return
        val engine = playerInstance ?: return
        val live = engine.state.value
        val screen = mutableState.value
        if (mutableHandoffOffer.value != offer || currentHandoff(owner, library.state.value) != offer ||
            !belongsTo(owner, shown) || !belongsTo(owner, live) || shown.timelineGeneration != live.timelineGeneration ||
            live.awaitingSeek || live.inPictureInPicture || live.phase != AnimePlayerPhase.READY && !live.ended ||
            screen.resolving || screen.pendingPlayback != null || screen.playbackTarget != null ||
            screen.detail?.subject?.id != offer.subjectId || screen.selectedEpisodeId != offer.episodeId) return
        if (action == AnimeHandoffAction.KEEP || action == AnimeHandoffAction.REVIEW) {
            owner.keptHandoffVersion = offer.version.takeIf { action == AnimeHandoffAction.KEEP }
            owner.handoffSeek = null
            updateHandoffOffer(library.state.value)
            return
        }
        if (offer.kept || owner.handoffSeek != null) return
        if (action == AnimeHandoffAction.SEEK) {
            val position = offer.positionMs?.takeIf { it in 1L until live.durationMs } ?: return
            engine.seekTo(position)
            val after = engine.state.value
            if (active !== owner || !belongsTo(owner, after) || after.timelineGeneration != live.timelineGeneration + 1 ||
                after.lastUserSeekPositionMs != position || after.phase == AnimePlayerPhase.ERROR) return
            owner.handoffSeek = PendingHandoffSeek(offer, after.timelineGeneration)
            finishHandoffSeek(owner, after)
            return
        }
        if (!hasPlaybackOutput(live) || live.isBuffering && !live.ended) {
            notice("画面尚未就绪，已保留原记录。")
            return
        }
        acceptHandoff(owner, offer, live)
    }

    /** An optimistic seek can be cancelled, superseded, or fail while opening the new
     * segment. Leave writes paused until this very timeline acknowledges the choice. */
    private fun finishHandoffSeek(owner: ActivePlayback, snapshot: AnimePlayerState) {
        val seek = owner.handoffSeek ?: return
        val position = seek.offer.positionMs ?: return
        if (snapshot.timelineGeneration != seek.timeline || snapshot.userSeekTimeline != seek.timeline ||
            snapshot.lastUserSeekPositionMs != position || snapshot.phase == AnimePlayerPhase.ERROR ||
            currentHandoff(owner, library.state.value) != seek.offer) {
            owner.handoffSeek = null
            return
        }
        if (snapshot.awaitingSeek || snapshot.isBuffering || snapshot.phase == AnimePlayerPhase.OPENING ||
            snapshot.phase == AnimePlayerPhase.READY && !hasPlaybackOutput(snapshot)) return
        owner.handoffSeek = null
        if (snapshot.phase != AnimePlayerPhase.READY || snapshot.positionMs - position !in -1_000L..3_000L) {
            notice("没有定位到所选时间，已保留原记录。")
            return
        }
        owner.openingSkipped = true
        acceptHandoff(owner, seek.offer, snapshot)
    }

    private fun acceptHandoff(owner: ActivePlayback, offer: AnimeHandoffOffer, snapshot: AnimePlayerState) {
        if (active !== owner || !belongsTo(owner, snapshot) || currentHandoff(owner, library.state.value) != offer) return
        owner.handoffVersion = offer.version
        owner.openingConflict = null
        owner.keptHandoffVersion = null
        owner.endedSaved = false
        owner.preservedTimeline = null
        owner.pendingRecoverySeek = null
        lastCheckpointAt = 0L
        lastSavedPosition = -1L
        lastSavedPhase = null
        updateHandoffOffer(library.state.value)
        checkpoint(owner, snapshot, force = true)
    }

    private fun belongsTo(owner: ActivePlayback, snapshot: AnimePlayerState) =
        snapshot.sessionGeneration == owner.playerGeneration && snapshot.episodeId == owner.episode.id && snapshot.assetKey == owner.asset.id

    private fun hasPlaybackOutput(snapshot: AnimePlayerState) =
        snapshot.firstFrameRendered != false || snapshot.hasVideoTracks == false

    private fun ownsSubtitleMenu(owner: ActivePlayback, shown: AnimePlayerState): Boolean {
        val current = playerInstance?.state?.value ?: return false
        val screen = mutableState.value
        return belongsTo(owner, shown) && belongsTo(owner, current) && shown.tracks == current.tracks &&
            (current.phase == AnimePlayerPhase.READY || current.ended) && !current.inPictureInPicture &&
            owner.libraryEpoch == library.state.value.restoreEpoch && screen.libraryRestoreEpoch == owner.libraryEpoch &&
            screen.detail?.subject?.id == owner.detail.subject.id && screen.selectedEpisodeId == owner.episode.id &&
            screen.playbackTarget == null && screen.pendingPlayback == null && !screen.resolving
    }

    internal fun retainSubtitles(shown: AnimePlayerState, expected: AnimeSubtitleChoice?, enabled: Boolean): Boolean {
        val owner = active ?: return false
        if (owner.detail.isLocalVideo || !ownsSubtitleMenu(owner, shown) || mutableSubtitleChoice.value != expected) return false
        val choice = if (enabled) (AnimeSubtitleChoice.current(shown) ?: return false) else null
        owner.subtitleChoiceHandled = true
        mutableSubtitleChoice.value = choice
        return true
    }

    internal fun chooseSubtitle(shown: AnimePlayerState, id: String?): Boolean {
        val owner = active ?: return false
        if (!ownsSubtitleMenu(owner, shown) || AnimePlayerCapability.SUBTITLE_TRACKS !in shown.capabilities) return false
        val tracks = shown.tracks.filter { it.kind == AnimeTrackKind.SUBTITLE }
        if (tracks.isEmpty() || id != null && tracks.count { it.id == id } != 1) return false
        // An explicit selection wins even if the new native track list is still arriving.
        owner.subtitleChoiceHandled = true
        mutableSubtitleChoice.value?.let { choice ->
            val same = if (id == null) choice.disabled else choice.match(tracks)?.id == id
            if (!same) mutableSubtitleChoice.value = null
        }
        player.selectTrack(AnimeTrackKind.SUBTITLE, id)
        return true
    }

    private fun restoreSubtitles(engine: AnimePlayer, owner: ActivePlayback, snapshot: AnimePlayerState) {
        val choice = mutableSubtitleChoice.value ?: return
        if (snapshot.phase == AnimePlayerPhase.OPENING) {
            // A native renderer rebuild can retain the playback session but replace all track IDs.
            owner.subtitleChoiceHandled = false
            owner.checkedSubtitleTracks = null
            return
        }
        if (owner.subtitleChoiceHandled || snapshot.phase != AnimePlayerPhase.READY || snapshot.awaitingSeek ||
            AnimePlayerCapability.SUBTITLE_TRACKS !in snapshot.capabilities || owner.checkedSubtitleTracks === snapshot.tracks ||
            owner.libraryEpoch != library.state.value.restoreEpoch || active !== owner || engine.state.value !== snapshot) return
        owner.checkedSubtitleTracks = snapshot.tracks
        if (snapshot.tracks.none { it.kind == AnimeTrackKind.SUBTITLE }) return
        val selected = if (choice.disabled) null else (choice.match(snapshot.tracks) ?: return)
        // Candidates and native default selection may arrive separately. Wait for a difference,
        // then send at most one command. Only observed selection drives the menu.
        if (selected?.selected == true ||
            selected == null && snapshot.tracks.none { it.kind == AnimeTrackKind.SUBTITLE && it.selected }) return
        owner.subtitleChoiceHandled = true
        owner.checkedSubtitleTracks = null
        engine.selectTrack(AnimeTrackKind.SUBTITLE, selected?.id)
    }

    private fun playbackKey(owner: ActivePlayback) = "${owner.detail.subject.id}/${owner.episode.id}/${owner.epoch}/${owner.libraryEpoch}"

    private fun hasSourceDanmaku(owner: ActivePlayback): Boolean = owner.localMedia == null &&
        sources.provider(owner.option.sourceId) != null &&
        mutableState.value.sourceCatalogs.any { it.title.sourceId == owner.option.sourceId &&
            it.title.id == owner.option.catalog.id && it.title.url == owner.option.catalog.url &&
            danmaku.supportsSource(it, owner.option.episode) }

    fun loadCurrentSourceDanmaku() {
        val owner = active ?: return
        val catalog = mutableState.value.sourceCatalogs.firstOrNull { it.title.sourceId == owner.option.sourceId &&
            it.title.id == owner.option.catalog.id && it.title.url == owner.option.catalog.url } ?: run {
            notice("当前来源目录已改变，请刷新后核对弹幕剧集。"); return
        }
        danmaku.loadSource(catalog, owner.option.episode)
    }

    private fun savePlaybackAtHandoff(owner: ActivePlayback, snapshot: AnimePlayerState) {
        if (owner.asset.sourceId == LOCAL_VIDEO_SOURCE) {
            checkpoint(owner, snapshot, force = true)
            return
        }
        if (library.state.value.readUnavailable) return
        if (!belongsTo(owner, snapshot) || !hasPlaybackOutput(snapshot) || !maySavePlaybackPosition(owner, snapshot) ||
            snapshot.phase != AnimePlayerPhase.READY && snapshot.phase != AnimePlayerPhase.ENDED &&
            !(snapshot.phase == AnimePlayerPhase.ERROR && owner.playbackStarted && snapshot.positionMs > 0L)) return
        val captured = progress(owner, snapshot)
        val observed = library.observePlayback(owner.libraryEpoch, owner.handoffVersion)
        scope.launch {
            try {
                library.checkpoint(owner.detail.subject, captured, observed) { true }
            } catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) {
                if (active?.detail?.subject?.id == owner.detail.subject.id) notice("上一段观看位置暂未保存。")
            }
        }
    }

    private fun progress(owner: ActivePlayback, snapshot: AnimePlayerState) = AnimeWatchProgress(
        owner.episode.id, owner.asset.id, owner.asset.sourceId, snapshot.positionMs.coerceAtLeast(0L),
        snapshot.durationMs.coerceAtLeast(0L), wallTimeMillis(), confirmedEpisodeEnd(owner, snapshot),
        owner.detail.subject.id, owner.localMedia?.downloadId,
        episodeTitle = owner.episode.title, episodeNumber = owner.episode.number.takeIf { it.isFinite() },
        episodeKind = owner.episode.kind, resumeLineKey = owner.resumeLineKey.takeIf { owner.playbackStarted })

    private fun confirmedEpisodeEnd(owner: ActivePlayback, snapshot: AnimePlayerState) =
        snapshot.ended && isNearAnimeEpisodeEnd(snapshot.positionMs, snapshot.durationMs, owner.episode.durationMs)

    private fun maySavePlaybackPosition(owner: ActivePlayback, snapshot: AnimePlayerState): Boolean {
        // A requested position is optimistic until the same player has taken the seek.
        if (snapshot.awaitingSeek) return false
        // Local bookmarks are kept outside the watch library, including at handoff.
        if (owner.asset.sourceId == LOCAL_VIDEO_SOURCE) return true
        if (!handoffCurrent(owner)) return false
        val previous = owner.preservedTimeline ?: return true
        // seekTo publishes its requested playhead before native playback acknowledges it.
        return hasPlaybackOutput(snapshot) && !snapshot.isBuffering &&
            (snapshot.phase == AnimePlayerPhase.READY && snapshot.positionMs > previous.positionMs ||
                snapshot.ended && snapshot.positionMs >= previous.positionMs)
    }

    private fun playbackBusy(snapshot: AnimePlayerState? = playerInstance?.state?.value): Boolean =
        mutableState.value.resolving || snapshot?.isBuffering == true || snapshot?.phase == AnimePlayerPhase.OPENING ||
            active?.let { snapshot != null && snapshot.sessionGeneration < it.playerGeneration } == true

    private fun sustainedNetworkCurrent(owner: ActivePlayback) = owner.healthNetwork == playbackNetworkClass() &&
        experience.usage.value.resources.networkAvailable != false

    private fun observeNativeStartup(owner: ActivePlayback, snapshot: AnimePlayerState, steady: SteadyPlayback?, now: Long) {
        if (!owner.timeNativeStartup || owner.sourceReceiptSaved) return
        val screen = mutableState.value
        if (snapshot.firstFrameRendered != null || !snapshot.playWhenReady || snapshot.playbackSuppressed ||
            !foreground || snapshot.inPictureInPicture || snapshot.timelineGeneration != owner.openingTimeline ||
            snapshot.recoveryAttempt != 0 || snapshot.speed != 1f || snapshot.hasVideoTracks == false ||
            !snapshot.sourceRecoveryAllowed || (snapshot.phase != AnimePlayerPhase.OPENING && snapshot.phase != AnimePlayerPhase.READY) ||
            snapshot.isPlaying && snapshot.playbackViewportSize == null || screen.resolving || screen.playbackTarget != null ||
            owner.healthPreferredHeight != screen.settings.preferredSourceHeight || !sustainedNetworkCurrent(owner)) {
            owner.timeNativeStartup = false
            return
        }
        if (owner.nativeAdvanceMs != null || steady == null || (snapshot.videoWidth ?: 0) <= 0 || (snapshot.videoHeight ?: 0) <= 0)
            return
        val advance = snapshot.positionMs - steady.initialPosition
        val elapsed = now - steady.startedAt
        if (advance < -250L || advance > elapsed + 750L) {
            owner.timeNativeStartup = false
            return
        }
        // Video metadata alone is available before playback. Capture the earliest
        // observation with actual origin bytes and forward movement on the loaded clock.
        if (advance >= 50L && (snapshot.receivedNetworkBytes ?: 0L) > 0L)
            owner.nativeAdvanceMs = now - owner.openedAt
    }

    private fun observeSustainedLineHealth(owner: ActivePlayback, snapshot: AnimePlayerState, now: Long) {
        val observation = owner.sustainedHealth
        if (owner.healthKeys.isEmpty() || observation.recordedStall == true) return
        val screen = mutableState.value
        if (!(foreground || snapshot.inPictureInPicture) || !snapshot.playWhenReady || snapshot.playbackSuppressed ||
            snapshot.hasVideoTracks == false || !snapshot.sourceRecoveryAllowed || owner.pendingRecoverySeek != null ||
            !sustainedNetworkCurrent(owner) || owner.healthPreferredHeight != screen.settings.preferredSourceHeight ||
            screen.resolving || screen.playbackTarget != null || snapshot.isPlaying && (snapshot.firstFrameRendered == false ||
                snapshot.firstFrameRendered == null && (snapshot.videoWidth ?: 0) <= 0)) {
            observation.interrupt()
            return
        }
        val stalled = observation.observe(snapshot, now) ?: return
        // Only this transition can write. Recheck the current binding and route, and
        // exclude a stream served entirely from the local player's media cache.
        if ((snapshot.receivedNetworkBytes ?: 0L) <= 0L || owner.libraryEpoch != library.state.value.restoreEpoch ||
            owner.asset.sourceRevision != discoverySourceRevision(owner.option.sourceId) ||
            owner.asset.route != playbackHistoryRoute(owner.option.sourceId) || currentPlaybackLine(owner.episode.id, owner.option) == null) {
            observation.interrupt()
            return
        }
        owner.healthKeys.forEach { lineHealth.recordSustainedPlayback(it, observation.viewing, stalled) }
        observation.recordedStall = stalled
    }

    private fun observeLineHealth(owner: ActivePlayback, snapshot: AnimePlayerState, now: Long) {
        if (owner.healthKeys.isEmpty() || owner.healthWindowFinished ||
            owner.healthNetwork != playbackNetworkClass() ||
            owner.asset.sourceRevision != discoverySourceRevision(owner.option.sourceId) ||
            owner.asset.route != playbackHistoryRoute(owner.option.sourceId)) return
        val frame = snapshot.firstFrameAtMillis?.takeIf { it in owner.openedAt..now }
        if (owner.healthFirstFrame == null && frame != null) {
            owner.healthFirstFrame = frame
            owner.healthTimeline = snapshot.timelineGeneration
            owner.healthKeys.forEach { lineHealth.recordFirstFrame(it, frame - owner.openedAt) }
        }
        val start = owner.healthFirstFrame
        if (snapshot.phase == AnimePlayerPhase.ERROR) {
            if (snapshot.sourceRecoveryAllowed && foreground &&
                snapshot.playWhenReady && !snapshot.playbackSuppressed &&
                experience.usage.value.resources.networkAvailable != false &&
                startupHealthEvidence?.owner !== owner) {
                if (start == null && !owner.playbackStarted) owner.healthKeys.forEach(lineHealth::recordStartupFailure)
                else if (start != null && now - start in 0L until ANIME_EARLY_PLAYBACK_MS &&
                    owner.healthTimeline == snapshot.timelineGeneration) owner.healthKeys.forEach(lineHealth::recordEarlyFailure)
            }
            owner.healthWindowFinished = true
            return
        }
        if (start == null) return
        if (owner.healthTimeline != snapshot.timelineGeneration || !snapshot.playWhenReady ||
            snapshot.playbackSuppressed || snapshot.ended) {
            owner.healthWindowFinished = true
            return
        }
        val end = start + ANIME_EARLY_PLAYBACK_MS
        if (snapshot.isBuffering) {
            if (owner.healthStallSince == null && now < end) owner.healthStallSince = now
        } else {
            owner.healthStallSince?.let { stall -> owner.healthStalledMs += (minOf(now, end) - stall).coerceAtLeast(0L) }
            owner.healthStallSince = null
        }
        if (now >= end) {
            val rebuffer = owner.healthStalledMs + (owner.healthStallSince?.let { end - it } ?: 0L)
            owner.healthKeys.forEach { lineHealth.recordEarlyPlayback(it, rebuffer) }
            owner.healthWindowFinished = true
        }
    }

    private fun observePlayer(engine: AnimePlayer) {
        scope.launch {
            engine.state.collect { snapshot ->
                observeEnhancement(snapshot)
                mutablePlaybackPhase.value = snapshot.phase
                mutableMediaActive.value = snapshot.isPlaying && !snapshot.playbackSuppressed &&
                    !snapshot.isBuffering && active?.let { belongsTo(it, snapshot) } == true
                val owner = active ?: return@collect
                if (!belongsTo(owner, snapshot)) return@collect
                if (owner.handoffSeek != null && engine.state.value === snapshot) finishHandoffSeek(owner, snapshot)
                // A queued skip can lose its turn to a pause or seek. Only the player's
                // actual timeline change consumes the one-time skip.
                if (snapshot.endingSkipFromTimeline == snapshot.timelineGeneration - 1L) owner.endingSkipped = true
                mutableOpeningOffer.value?.let { offer ->
                    if (snapshot.timelineGeneration > offer.timelineGeneration ||
                        snapshot.timelineGeneration == offer.timelineGeneration &&
                        (snapshot.ended || snapshot.userSeekTimeline == offer.timelineGeneration ||
                            snapshot.positionMs - offer.targetMs > 10_000L)) mutableOpeningOffer.value = null
                }
                owner.originalFallbackRequest?.let { request ->
                    owner.originalFallbackRequest = null
                    if (request == resolveGeneration && (snapshot.phase == AnimePlayerPhase.OPENING ||
                            snapshot.phase == AnimePlayerPhase.READY)) {
                        notice("所选增强版暂未通过校验或已不可用，本次使用原片。")
                    }
                }
                if (owner.recoveryTimeline?.let { it != snapshot.timelineGeneration } == true) {
                    owner.recoveryTimeline = null
                    owner.recoveryHandled = false
                    if (mutableState.value.playbackTarget?.recoveringPlayback == true) cancelPlaybackResolution()
                }
                startupHealthEvidence?.takeIf { it.owner === owner }?.let(::retireInterruptedStartup)
                val now = monotonicTimeMillis()
                val firstOutput = snapshot.firstFrameRendered == true || snapshot.hasVideoTracks == false && snapshot.isPlaying
                if (firstOutput || (snapshot.phase == AnimePlayerPhase.READY && snapshot.isPlaying &&
                    !snapshot.isBuffering && hasPlaybackOutput(snapshot))) owner.playbackStarted = true
                observeLineHealth(owner, snapshot, now)
                val firstFrameAt = snapshot.firstFrameAtMillis
                if (firstFrameAt != null && mutableState.value.playbackFirstFrameMs == null) {
                    val elapsed = (firstFrameAt - owner.openedAt).coerceAtLeast(0L)
                    val intentElapsed = owner.intent?.let { (firstFrameAt - it.startedAt).coerceAtLeast(0L) }
                    mutableState.update { it.copy(playbackFirstFrameMs = elapsed, playbackIntentFirstFrameMs = intentElapsed) }
                }
                if (applyRecoverySeek(engine, owner, snapshot)) return@collect
                restoreSubtitles(engine, owner, snapshot)
                observeSustainedLineHealth(owner, snapshot, now)
                if (owner.playbackStarted) {
                    if (playbackIntent === owner.intent) playbackIntent = null
                    if (snapshot.phase == AnimePlayerPhase.READY && !snapshot.awaitingSeek && hasPlaybackOutput(snapshot)) {
                        owner.lastReadyTimeline = snapshot.timelineGeneration
                        owner.lastReadyPositionMs = snapshot.positionMs.coerceAtLeast(0L)
                        if (owner.preservedTimeline != null && maySavePlaybackPosition(owner, snapshot))
                            owner.preservedTimeline = null
                    }
                    // The special startup position is not a checkpoint once this cut is playing.
                    if (owner.intent?.fromBeginning == true && owner.preservedTimeline == null &&
                        recoveryResume?.playback?.intent === owner.intent) recoveryResume = null
                }
                if (owner.preservedTimeline != null || mutableResumeOffer.value != null) {
                    mutableResumeOffer.value = currentResumeOffer(owner, snapshot)
                    val previous = owner.preservedTimeline
                    if (previous != null && !owner.resumeNoticeShown && owner.pendingRecoverySeek == null &&
                        ownsResumeTimeline(owner, snapshot) && snapshot.phase == AnimePlayerPhase.READY &&
                        snapshot.durationMs in 1L..previous.positionMs) {
                        owner.resumeNoticeShown = true
                        notice("这个来源的片长不足以接回原位置，已保留原观看进度。")
                    }
                }
                if (!owner.detail.isLocalVideo)
                    danmaku.updatePosition(playbackKey(owner), snapshot.positionMs, snapshot.isPlaying)
                if (downloadsOwner.isInitialized()) downloads.setPlaybackBusy(playbackBusy(snapshot))
                checkpoint(owner, snapshot, force = snapshot.phase != lastSavedPhase || snapshot.ended || !snapshot.playWhenReady)
                checkpointWatchTime(owner, snapshot,
                    if (snapshot.ended || snapshot.phase == AnimePlayerPhase.ERROR || !snapshot.playWhenReady)
                        WatchCheckpoint.HOLD else WatchCheckpoint.PERIODIC)
                if (snapshot.phase == AnimePlayerPhase.ERROR) {
                    if (owner.localMedia?.enhancedVersion == true && !owner.recoveryHandled) {
                        owner.recoveryHandled = true
                        openDownload(owner.localMedia.downloadId, fallback = null, useOriginal = true,
                            expectedOriginal = owner.offlineSeries?.original?.completedGeneration)
                        notice("增强版本播放失败，正在打开原始视频")
                        return@collect
                    }
                    val historyKey = playbackHistoryKey(owner.detail.subject.id, owner.episode.id, owner.option)
                    if (!owner.recoveryHandled && snapshot.sourceRecoveryAllowed && snapshot.playWhenReady &&
                        !snapshot.playbackSuppressed && historyKey != null && owner.asset.route == historyKey.route &&
                        owner.sourceRevision == sourceRevision(owner.option.sourceId) &&
                        currentPlaybackLine(owner.episode.id, owner.option) != null)
                        rememberPlaybackFailure(historyKey, AnimePlaybackFailure(owner.option.sourceId,
                            owner.option.sourceName, "播放视频", snapshot.error ?: "视频未能打开。"))
                    mutableState.update { it.copy(canRestorePlayback = rollback != null) }
                    if (!owner.recoveryHandled) { owner.recoveryHandled = true; recoverPlayback(owner) }
                }
                val playingSteadily = snapshot.isPlaying && !snapshot.playbackSuppressed && !snapshot.isBuffering &&
                    !snapshot.awaitingSeek &&
                    snapshot.phase == AnimePlayerPhase.READY &&
                    hasPlaybackOutput(snapshot)
                val steady = if (playingSteadily) owner.steadyPlayback?.takeIf {
                    it.timeline == snapshot.timelineGeneration
                } ?: SteadyPlayback(snapshot.timelineGeneration, now, snapshot.positionMs) else null
                owner.steadyPlayback = steady
                observeNativeStartup(owner, snapshot, steady, now)
                val stableFor = steady?.let { now - it.startedAt } ?: 0L
                if (stableFor >= 2_000L && mutableState.value.playbackTarget == null && !mutableState.value.resolving) {
                    settlePlaybackDiscovery(owner)
                    if (sourceMeasurementsJob != null && !sourceMeasurementsUserRequested) cancelEpisodeSourceMeasurements()
                    if (maySavePlaybackPosition(owner, snapshot)) recoveryResume = null
                }
                prepareOnlineVideo(owner, snapshot, stableFor)
                if ((preparationTarget ?: failedPreparationTarget)?.timelineGeneration
                        ?.let { !snapshot.ownsNextStartup(it) } == true)
                    clearPreparation()
                prepared?.let { ready ->
                    val decoder = ready.decoderAsset
                    if (decoder != null && !engine.retainsStartupFrame(decoder)) {
                        ready.decoderAsset = null
                        publishNextPreparation(owner, ready.target) { it.copy(
                            startupFramePrepared = false, phase = AnimePreparationPhase.PARTIAL,
                            canRetryMedia = engine.startupFrameSupported,
                            detail = "首帧资源已释放，下一集地址仍保留。") }
                    }
                }
                if (snapshot.isBuffering && sourceMeasurementsJob != null && !sourceMeasurementsUserRequested)
                    cancelEpisodeSourceMeasurements()
                observePlaybackMeasurements(owner, snapshot, now, stableFor)
                val observedVideo = snapshot.firstFrameRendered == true || snapshot.firstFrameRendered == null &&
                    snapshot.videoWidth?.let { it > 0 } == true && snapshot.videoHeight?.let { it > 0 } == true
                if (!owner.sourceReceiptSaved && owner.localMedia == null && foreground && observedVideo &&
                    steady != null && stableFor >= 2_000L && snapshot.positionMs > steady.initialPosition) {
                    rememberWorkingSource(owner, snapshot, now)
                }
                if (!owner.stableRecoveryReset && stableFor >= 30_000L && mutableState.value.playbackTarget == null) {
                    owner.stableRecoveryReset = true
                    sourceRecoveryWindowStarted = false
                    playbackAddressRetries.clear()
                    playbackStartupRefreshes.clear()
                    playbackDiscoveryRetried = false
                    recoveryOptions.clear()
                }
                if (!playingSteadily && !snapshot.ended && preparationTarget != null) {
                    if (prepared == null || snapshot.phase == AnimePlayerPhase.ERROR) {
                        clearPreparation()
                        owner.nextPreparationNotBefore = now + 1_000L
                    } else if (cacheNextJob != null) {
                        // Keep the exact address and completed cache work while current playback needs resources.
                        cacheNextJob?.cancel()
                        cacheNextJob = null
                        mutableState.update { it.copy(nextEpisodePreparation = it.nextEpisodePreparation?.copy(
                            phase = AnimePreparationPhase.WAITING, detail = "优先当前播放，已准备的下一集内容保留。")) }
                    }
                }
                val explicit = snapshot.lastUserSeekPositionMs?.takeIf {
                    snapshot.userSeekTimeline == snapshot.timelineGeneration
                }
                // A paused visit to the credits also survives a subsequent source change.
                if (explicit != null && !snapshot.awaitingSeek && snapshot.phase == AnimePlayerPhase.READY &&
                    owner.skips.endingMs > 0L && owner.skips.fits(snapshot.durationMs) &&
                    explicit >= snapshot.durationMs - owner.skips.endingMs) owner.keepEnding = true
                if (owner.skips.endingMs > 0L || mutableEndingOffer.value != null) {
                    val offer = currentEndingOffer(owner, snapshot)
                    if (offer !== mutableEndingOffer.value) mutableEndingOffer.value = offer
                }
                val screen = mutableState.value
                if (snapshot.isPlaying && !snapshot.awaitingSeek && !snapshot.playbackSuppressed &&
                    screen.playbackTarget == null && screen.pendingPlayback == null && !screen.resolving &&
                    handoffCurrent(owner)) {
                    val settings = screen.settings
                    // Honour deliberate visits to the opening or credits (including Undo).
                    // A natural arrival at the credits after a mid-episode seek still skips.
                    if (explicit != null) owner.openingSkipped = true
                    val skips = owner.skips.takeIf { it.fits(snapshot.durationMs) }
                    if (!owner.openingSkipped && skips != null && skips.openingMs > 0L) {
                        if (engine.state.value !== snapshot || active !== owner) return@collect
                        owner.openingSkipped = true
                        val target = skips.openingMs
                        if (snapshot.positionMs < target) {
                            mutableOpeningOffer.value = AnimeOpeningOffer(owner.detail.subject.id, owner.episode.id,
                                owner.asset.id, snapshot.sessionGeneration, snapshot.timelineGeneration + 1,
                                snapshot.durationMs, target)
                            engine.seekTo(target, userInitiated = false)
                            return@collect
                        }
                    }
                    val endingSkip = owner.endingSkipMs(snapshot.durationMs)
                    val remaining = snapshot.durationMs - endingSkip - snapshot.positionMs
                    if (endingSkip > 0L && remaining <= 0L) {
                        val current = engine.state.value
                        if (active !== owner || !belongsTo(owner, current) || !current.isPlaying || current.awaitingSeek ||
                            current.playbackSuppressed || current.positionMs < snapshot.durationMs - endingSkip ||
                            current.timelineGeneration != snapshot.timelineGeneration ||
                            current.durationMs != snapshot.durationMs) return@collect
                        engine.skipEnding(current)
                        return@collect
                    }
                    if (stableFor >= 2_000L && foreground && owner.localMedia == null && settings.prepareNextEpisode &&
                        now >= owner.nextPreparationNotBefore && mutableAdvanceHold.value != owner.playerGeneration &&
                        !screen.sleepAtEpisodeEnd && snapshot.durationMs > 0L &&
                        remaining <= preparationBudget(settings).nextEpisodeLeadMs) {
                        val ready = prepared
                        if (ready != null) warmNextEpisode(owner, ready)
                        else if (preparationTarget == null) prepareNext(owner, snapshot.timelineGeneration)
                    }
                }
                val completedReplay = snapshot.completedReplayTimeline
                if (!snapshot.awaitingSeek && confirmedEpisodeEnd(owner, snapshot) && hasPlaybackOutput(snapshot) &&
                    (!owner.endActionHandled || completedReplay != null && completedReplay != owner.handledReplayTimeline)) {
                    // A replay command issued while the completion notification was queued
                    // owns the new timeline. Never consume its timer or open a different episode.
                    val current = engine.state.value
                    if (active !== owner || !belongsTo(owner, current) || current.awaitingSeek ||
                        current.timelineGeneration != snapshot.timelineGeneration || !confirmedEpisodeEnd(owner, current))
                        return@collect
                    owner.endActionHandled = true
                    owner.handledReplayTimeline = completedReplay
                    val stopHere = mutableAdvanceHold.value == owner.playerGeneration
                    if (stopHere) mutableAdvanceHold.value = null
                    if (mutableState.value.sleepAtEpisodeEnd) {
                        setSleepTimer(null); cancelPlaybackResolution(); clearPreparation(); engine.pause()
                    }
                    else if (!stopHere && mutableState.value.settings.autoPlayNext && mutableState.value.playbackTarget == null &&
                        !mutableState.value.resolving && pending == null && maySavePlaybackPosition(owner, snapshot) &&
                        (foreground || mutableState.value.settings.backgroundAudio || snapshot.inPictureInPicture)) {
                        nextEpisode(owner)?.let { next ->
                            if (owner.asset.sourceId == LOCAL_VIDEO_SOURCE) {
                                if (playingLocalQueue === localVideos.queue.value &&
                                    playingLocalQueue?.consecutive(owner.episode, next) == true)
                                    playAdjacentLocalVideo(next, relatedSourceVisit)
                            } else if (owner.localMedia == null) playEpisode(next.id)
                            else playNextOffline(owner, next)
                        }
                    }
                }
            }
        }
    }

    private enum class WatchCheckpoint { PERIODIC, HOLD, FLUSH }

    private fun checkpointWatchTime(owner: ActivePlayback, snapshot: AnimePlayerState, mode: WatchCheckpoint) {
        if (owner.asset.sourceId == LOCAL_VIDEO_SOURCE) return
        val observed = snapshot.visibleWatch ?: return
        val current = library.state.value
        if (!belongsTo(owner, snapshot) || current.readUnavailable || current.restoreEpoch != owner.libraryEpoch ||
            current.clearedHistoryAt[owner.watchTime.subjectId] != owner.watchTime.clearedAt) return
        val elapsed = observed.millis - owner.requestedWatchMillis
        // A requested write may still be in flight, or may have failed while paused.
        // Only a session flush can carry that same final sample again. The library
        // compares its committed cursor under the writer lock before touching disk.
        if (elapsed < 0L || elapsed == 0L && mode != WatchCheckpoint.FLUSH ||
            mode == WatchCheckpoint.PERIODIC && elapsed < ANIME_WATCH_CHECKPOINT_MS) return
        owner.requestedWatchMillis = observed.millis
        // One writer per session. If a pause and a handoff race a slow save, keep
        // the newest cumulative observation, including all of its earlier days.
        owner.queuedWatch = observed
        if (owner.writingWatch) return
        owner.writingWatch = true
        scope.launch {
            try {
                while (true) {
                    val sample = owner.queuedWatch ?: break
                    owner.queuedWatch = null
                    try { library.recordVisibleWatchTime(owner.watchTime, sample) }
                    catch (cancel: CancellationException) { throw cancel }
                    catch (_: Exception) {
                        if (active === owner && owner.queuedWatch == null) notice("观看时长暂未保存。")
                    }
                }
            } finally {
                owner.writingWatch = false
            }
        }
    }

    private fun checkpoint(owner: ActivePlayback, snapshot: AnimePlayerState, force: Boolean) {
        val selectedVideo = owner.asset.sourceId == LOCAL_VIDEO_SOURCE
        if (!selectedVideo && library.state.value.readUnavailable) return
        val interrupted = snapshot.phase == AnimePlayerPhase.ERROR && owner.playbackStarted &&
            owner.lastReadyTimeline == snapshot.timelineGeneration && snapshot.positionMs > 0L
        if (!belongsTo(owner, snapshot) || !hasPlaybackOutput(snapshot) || !maySavePlaybackPosition(owner, snapshot) ||
            snapshot.phase != AnimePlayerPhase.READY && snapshot.phase != AnimePlayerPhase.ENDED && !interrupted) return
        val now = monotonicTimeMillis()
        if (!force && lastSavedPosition >= 0L && now - lastCheckpointAt < 5_000L) return
        val completed = confirmedEpisodeEnd(owner, snapshot)
        val ended = completed && !owner.endedSaved
        // Do not mark an optimistic, still-buffering local seek as written. Paused
        // players often deliver the same millisecond when buffering finally clears.
        val localKey = if (selectedVideo) {
            if (!completed && (snapshot.isBuffering || snapshot.phase != AnimePlayerPhase.READY ||
                    !owner.playbackStarted || snapshot.positionMs <= 0L && snapshot.lastUserSeekPositionMs != 0L)) return
            owner.localMedia?.downloadId ?: return
        } else null
        if (!ended && snapshot.positionMs == lastSavedPosition && snapshot.phase == lastSavedPhase) return
        lastCheckpointAt = now
        lastSavedPosition = snapshot.positionMs
        lastSavedPhase = snapshot.phase
        if (localKey != null) {
            if (completed) owner.endedSaved = true
            localVideos.save(localKey, if (completed) LOCAL_VIDEO_FINISHED else snapshot.positionMs.coerceAtLeast(0L))
            return
        }
        val progress = progress(owner, snapshot)
        val observed = library.observePlayback(owner.libraryEpoch, owner.handoffVersion)
        scope.launch {
            try {
                val saved = library.checkpoint(owner.detail.subject, progress, observed) {
                    playbackEpochs[owner.detail.subject.id] == owner.epoch
                }
                if (ended && saved) owner.endedSaved = true
            } catch (cancel: CancellationException) { throw cancel }
            catch (failure: Exception) {
                if (active === owner) { lastCheckpointAt = 0L; lastSavedPosition = -1L; lastSavedPhase = null }
                notice(failure.message ?: "播放进度暂未保存，请重试。")
            }
        }
    }

    internal fun offlineSeries(screen: AnimeScreenState): AnimeOfflineSeries? = active?.takeIf {
        it.localMedia != null && it.detail.subject.id == screen.detail?.subject?.id &&
            it.episode.id == screen.selectedEpisodeId && screen.playbackTarget == null
    }?.offlineSeries

    private fun playNextOffline(owner: ActivePlayback, next: AnimeEpisode) {
        val series = owner.offlineSeries ?: return
        if (!series.canAdvance(next, owner.detail.episodes)) return
        val row = series.choices(downloads.state.value.entries)[next.id] ?: return
        playOfflineEpisode(series, next, row)
    }

    internal fun playOfflineEpisode(series: AnimeOfflineSeries, episode: AnimeEpisode, selected: AnimeDownloadEntry) {
        val screen = mutableState.value
        val owner = active ?: return
        if (offlineSeries(screen) !== series || screen.resolving || screen.pendingPlayback != null ||
            owner.libraryEpoch != library.state.value.restoreEpoch ||
            screen.detail?.episodes?.singleOrNull { it.id == episode.id } != episode) return
        val current = series.choices(downloads.state.value.entries)[episode.id]
        if (current == null || !current.represents(episode) || current.id != selected.id ||
            current.completedGeneration != selected.completedGeneration || current.completedGeneration == null) {
            notice("本集离线版本已变化，请从下载列表重新选择。")
            return
        }
        openDownload(current.id, fallback = null, expectedOriginal = current.completedGeneration, fromEpisode = owner)
    }

    private fun nextEpisode(owner: ActivePlayback): AnimeEpisode? {
        val detail = mutableState.value.detail?.takeIf { it.subject.id == owner.detail.subject.id } ?: return null
        // Never skip a successor. An offline handoff proves the exact local file
        // separately, even if the catalogue still lists a future airing date.
        val next = owner.nextIn(detail) ?: return null
        return next.takeUnless { owner.offlineSeries == null && episodeAvailability(it.id) == AnimeEpisodeAvailability.UPCOMING }
    }

    private fun prepareNext(owner: ActivePlayback, timelineGeneration: Long, retry: PreparationTarget? = null) {
        if (mutableAdvanceHold.value == owner.playerGeneration || preparationTarget != null || active !== owner) return
        // An empty or still-loading catalogue should not rebuild the candidate list on every player tick.
        if (retry == null) owner.nextPreparationNotBefore = monotonicTimeMillis() + 1_000L
        if (!handoffCurrent(owner)) return
        val engine = playerInstance ?: return
        val settings = mutableState.value.settings
        val next = nextEpisode(owner) ?: return
        val subjectId = owner.detail.subject.id
        val preparing = library.state.value
        val progress = preparing.ownedProgress(subjectId, next.id)
        val handoffVersion = preparing.handoffVersion(subjectId, next.id)
        val explicit = explicitPlaybackSource(subjectId)
        // Match playEpisode: a newly pinned online source takes priority over continuing a drive.
        val continueDrive = owner.asset.driveFile != null && explicit == null
        val drive = if (continueDrive) driveSelection(next) else null
        if (continueDrive && drive == null && !readyOnlineFallback(next)) return
        // Do not wake a drive from an online viewing or prefetch an online line behind its saved selection.
        if (!continueDrive && explicit == null && progress?.sourceId == CLOUD_SOURCE && progress.localDownloadId == null &&
            (driveSelection(next) != null || !readyOnlineFallback(next))) return
        if (drive == null && episodeAvailability(next.id) != AnimeEpisodeAvailability.MATCHED) return
        val driveOwner = drive?.let { cloud?.account(it.file.accountId) ?: return }
        if (driveOwner?.autoImport == true || drive != null && (!state.value.driveCacheRequested ||
                owner.asset.driveTranscoded && owner.asset.driveFile?.accountId == drive.file.accountId)) return
        val network = playbackNetworkClass()
        val failures = owner.failedNextAddresses
        // A catalogue refreshing or an address timeout must not give the same failed line
        // unlimited new preparation attempts during this viewing.
        fun sameConditions(target: PreparationTarget) = target.episodeId == next.id && target.handoffVersion == handoffVersion &&
            target.timelineGeneration == timelineGeneration && target.network == network && target.explicitSourceId == explicit &&
            target.settings.sameNextPreparation(settings) &&
            (if (drive != null) target.driveOwner == driveOwner && target.revision == driveOwner?.id &&
                target.option.episode.id == drive.file.key
                else target.revision == discoverySourceRevision(target.option.sourceId)) &&
            target.route == playbackHistoryRoute(target.option.sourceId)
        failures.removeAll { !sameConditions(it.target) || it.target.unavailablePrimary?.let(::sameConditions) == false }
        if (retry != null && (retry !== failedPreparationTarget || !sameConditions(retry) ||
                !preparationStillCurrent(retry))) return
        val spare = retry?.spare ?: failures.isNotEmpty()
        if (!nextAddressNetworkAllowed(spare) || (spare && (drive != null || !settings.automaticSourceRecovery ||
                settings.automaticRecoveryAttempts <= 0 ||
                retry == null && (failures.size >= 2 || failures.firstOrNull()?.allowsSpare != true)))) {
            owner.nextPreparationNotBefore = monotonicTimeMillis() + 30_000L
            return
        }
        val excluded = library.state.value.entries[subjectId]?.excludedSourceIds.orEmpty()
        val candidates = automaticPlaybackLines(next.id).filter { row ->
            row.sourceId !in excluded && (if (retry != null) samePlaybackLine(retry.option, row)
                else failures.none { samePlaybackLine(it.target.option, row) ||
                    it.sourceBackoff && it.target.option.sourceId == row.sourceId })
        }
        val option = drive?.option(requireNotNull(driveOwner), next)
            ?: fairPlaybackOptions(subjectId, next.id, candidates).firstOrNull() ?: run {
            if (spare) owner.nextPreparationNotBefore = monotonicTimeMillis() + 30_000L
            return
        }
        if (retry != null && !samePlaybackLine(retry.option, option)) return
        val resolveNext: suspend () -> AnimePlaybackAsset = if (drive != null) {
            { requireNotNull(cloud).resolve(owner.detail, next, drive).asset }
        } else {
            val catalog = mutableState.value.sourceCatalogs.firstOrNull { it.title.sourceId == option.catalog.sourceId &&
                it.title.id == option.catalog.id && it.title.url == option.catalog.url } ?: return
            val provider = sources.provider(option.sourceId) ?: return
            suspend { provider.resolve(catalog, option.episode) }
        }
        val revision = driveOwner?.id ?: discoverySourceRevision(option.sourceId) ?: return
        val route = playbackHistoryRoute(option.sourceId) ?: return
        val budget = preparationBudget(settings)
        val target = PreparationTarget(subjectId, next.id, option, revision, route,
            settings.preferredSourceHeight, timelineGeneration, explicit, network, settings, budget, progress, handoffVersion, driveOwner,
            if (retry != null) retry.unavailablePrimary else failures.firstOrNull()?.target)
        val generation = resolveGeneration
        preparationTarget = target
        failedPreparationTarget = null
        mutableState.update { it.copy(nextEpisodePreparation = AnimeNextEpisodePreparation(next.id,
            targetDurationMs = budget.nextEpisodeDurationMs, maximumBytes = budget.nextEpisodeBytes,
            sourceName = if (drive != null) "网盘" else option.sourceName,
            detail = "正在准备下一集的备用线路。".takeIf { spare })) }
        prepareJob = scope.launch(start = CoroutineStart.LAZY) {
            var failed = false
            var trySpare = false
            var addressReturned = false
            fun current() = active === owner && preparationTarget === target && generation == resolveGeneration &&
                foreground && !mutableState.value.sleepAtEpisodeEnd && engine.state.value.isPlaying &&
                !engine.state.value.playbackSuppressed && !playbackBusy() && preparationStillCurrent(target)
            try {
                val asset = readNextPreparationAddress(target, resolveNext)
                addressReturned = true
                if (!current() || !nextAddressNetworkAllowed(spare)) return@launch
                check(asset.sourceId == option.sourceId && asset.sourceEpisodeId == option.episode.id &&
                    asset.sourceRevision == revision && asset.route == route)
                val rendition = preferredSourceAsset(asset, option.episode, target.preferredHeight)
                check(rendition.url.isNotBlank() && animePlaybackFormatSupported(rendition))
                val currentPlayback = engine.state.value
                val endingSkip = owner.endingSkipMs(currentPlayback.durationMs)
                val remainingMs = (currentPlayback.durationMs - endingSkip - currentPlayback.positionMs).coerceAtLeast(0L)
                val speed = currentPlayback.speed.toDouble().takeIf { it.isFinite() && it > 0.0 } ?: 1.0
                val untilSwitch = (remainingMs / speed).toLong()
                val retention = untilSwitch.coerceAtMost(Long.MAX_VALUE - monotonicTimeMillis() - 30_000L) + 30_000L
                val lifetime = asset.expiresAt?.let { expiry ->
                    val now = wallTimeMillis()
                    check(expiry > now)
                    minOf(retention, expiry - now - 2_000L)
                } ?: retention
                check(lifetime > 0L)
                val canonical = asset.copy(episodeId = next.id, title = owner.detail.subject.title + " · " + next.title,
                    subjectId = subjectId, subjectTitle = owner.detail.subject.title, episodeTitle = next.title)
                val ready = PreparedPlayback(target, canonical, monotonicTimeMillis() + lifetime)
                if (retry != null) failures.removeAll { samePlaybackLine(it.target.option, retry.option) }
                owner.nextPreparationNotBefore = 0L
                prepared = ready
                publishNextPreparation(owner, target) { it.copy(addressResolved = true, phase = AnimePreparationPhase.WAITING) }
                warmNextEpisode(owner, ready)
                delay(lifetime)
            } catch (cancel: CancellationException) {
                // Resource admission can cancel its own wait while the viewing session is still active.
                if (currentCoroutineContext()[Job]?.isActive == true && current()) {
                    failed = true
                    owner.nextPreparationNotBefore = monotonicTimeMillis() + 30_000L
                    publishNextPreparation(owner, target) { it.copy(phase = AnimePreparationPhase.FAILED,
                        canRetryAddress = !addressReturned,
                        detail = "下一集准备中断，仍可手动选集。") }
                }
                throw cancel
            } catch (failure: Exception) {
                if (current()) {
                    failed = true
                    owner.nextPreparationNotBefore = monotonicTimeMillis() + 30_000L
                    var retryable = false
                    if (prepared == null && nextAddressNetworkAllowed(spare)) {
                        val sourceError = failure as? AnimeSourceException
                        val allowsSpare = failure !is DownloadRouteException
                        // A different line on this provider still repeats the rejected request.
                        val backoff = sourceError?.stopsAutomaticDiscovery == true
                        retryable = !addressReturned && allowsSpare && !backoff && failure !is DriveAuthRequired &&
                            failure !is LanercCapabilityException &&
                            sourceError?.httpStatus?.let { it == 408 || it in 500..599 } != false
                        if (retry != null) failures.removeAll { samePlaybackLine(it.target.option, retry.option) }
                        failures += NextAddressFailure(target, backoff, allowsSpare && retry == null)
                        trySpare = retry == null && drive == null && !spare && allowsSpare &&
                            settings.automaticSourceRecovery && settings.automaticRecoveryAttempts > 0
                    }
                    publishNextPreparation(owner, target) { it.copy(phase = AnimePreparationPhase.FAILED,
                        canRetryAddress = retryable,
                        detail = when {
                            failure is DriveAuthRequired -> "下一集的网盘授权已失效，请在账号设置重新授权。"
                            failure is DownloadRouteException -> "下一集的网络路线暂不可用，请检查网络设置。"
                            failure is LanercCapabilityException -> "当前播放器不支持这条线路，可在选集中另选来源。"
                            failure is AnimeSourceException && failure.requiresAccessCheck ->
                                "来源要求确认访问权限，已暂停该来源的预读。"
                            failure is AnimeSourceException && failure.stopsAutomaticDiscovery ->
                                "来源要求稍后再试，已暂停这条线路的预读。"
                            else -> "下一集地址暂未准备好，切集时会重新获取。"
                        }) }
                }
            } finally {
                if (preparationTarget === target) {
                    releasePreparation(keepStatus = failed)
                    if (trySpare) prepareNext(owner, timelineGeneration)
                }
            }
        }
        prepareJob?.start()
    }

    private fun publishNextPreparation(owner: ActivePlayback, target: PreparationTarget,
        change: (AnimeNextEpisodePreparation) -> AnimeNextEpisodePreparation) {
        mutableState.update { state ->
            if (preparationTarget !== target || active !== owner) state else state.copy(
                nextEpisodePreparation = state.nextEpisodePreparation?.takeIf { it.episodeId == target.episodeId }?.let(change))
        }
    }

    internal fun retryNextPreparation(shown: AnimePlayerState, preparation: AnimeNextEpisodePreparation) {
        val owner = active ?: return
        val address = preparation.canRetryAddress
        val target = (if (address) failedPreparationTarget else preparationTarget) ?: return
        val screen = mutableState.value
        val current = playerInstance?.state?.value ?: return
        if (screen.nextEpisodePreparation !== preparation || !address && !preparation.canRetryMedia ||
            !belongsTo(owner, shown) || !belongsTo(owner, current) || owner.libraryEpoch != library.state.value.restoreEpoch ||
            shown.timelineGeneration != current.timelineGeneration || screen.resolving || screen.pendingPlayback != null ||
            screen.playbackTarget != null || screen.sleepAtEpisodeEnd || current.inPictureInPicture ||
            target.timelineGeneration != current.timelineGeneration || target.episodeId != preparation.episodeId ||
            cacheNextJob != null || !handoffCurrent(owner) || !screen.settings.prepareNextEpisode) return
        if (!foreground || !current.isPlaying || current.awaitingSeek || current.playbackSuppressed || playbackBusy(current) ||
            owner.steadyPlayback?.let { it.timeline == current.timelineGeneration &&
                monotonicTimeMillis() - it.startedAt >= 2_000L } != true) {
            notice("请等本集播放稳定后再试。")
            return
        }
        if (!nextAddressNetworkAllowed(target.spare)) {
            notice(if (networkOffline()) "设备当前离线。" else "当前网络不符合预读设置。")
            return
        }
        if (address) {
            if (preparationTarget != null || prepared != null || prepareJob != null) return
            prepareNext(owner, current.timelineGeneration, retry = target)
            if (failedPreparationTarget === target) {
                clearPreparation()
                notice("下一集或来源条件已变化，请重新确认。")
            }
            return
        }
        val ready = prepared?.takeIf { it.target === target } ?: return
        if (!freshPreparation(ready)) {
            clearPreparation()
            notice("下一集地址已过期或准备条件已变化。")
            return
        }
        // Keep any real cached range. A zero-byte result must not suppress the retry.
        if (ready.cacheResult?.bytes == 0L) ready.cacheResult = null
        ready.mediaSettled = false
        publishNextPreparation(owner, ready.target) { it.copy(phase = AnimePreparationPhase.WAITING,
            canRetryMedia = false, detail = null) }
        warmNextEpisode(owner, ready)
    }

    private fun warmNextEpisode(owner: ActivePlayback, ready: PreparedPlayback) {
        if (cacheNextJob != null || ready.mediaSettled || !freshPreparation(ready)) return
        val engine = playerInstance ?: return
        val target = ready.target
        val snapshot = engine.state.value
        if (!foreground || !snapshot.isPlaying || snapshot.playbackSuppressed || playbackBusy(snapshot) ||
            !nextAddressNetworkAllowed(target.spare)) return
        val option = target.option
        val settings = target.settings
        val budget = target.budget
        val policy = experience
        cacheNextJob = scope.launch(start = CoroutineStart.LAZY) nextMedia@{
            val job = currentCoroutineContext()[Job]
            fun mayPrepare() = cacheNextJob === job && foreground && !playbackBusy() &&
                nextAddressNetworkAllowed(target.spare) &&
                active === owner && prepared === ready && freshPreparation(ready)
            fun publish(change: (AnimeNextEpisodePreparation) -> AnimeNextEpisodePreparation) {
                if (cacheNextJob === job) publishNextPreparation(owner, target, change)
            }
            try {
                val startup = preferredSourceAsset(ready.asset, option.episode, target.preferredHeight)
                val previous = target.progress
                val resume = previous?.takeUnless { it.completed }?.positionMs
                val needsResumeCheck = previous != null && resume != null && resume > 0L &&
                    (previous.isHandoff || previous.localDownloadId != null ||
                        previous.assetId != startup.id && (target.spare || previous.resumeLineKey != null))
                val position = if (previous?.completed == true || needsResumeCheck) 0L else
                    resume?.takeIf { it > 0L } ?: startup.startPositionMs?.coerceAtLeast(0L) ?: 0L
                if (ready.cachePositionMs != null && ready.cachePositionMs != position) {
                    releasePreparedDecoder()
                    ready.cacheResult = null
                    ready.cachePositionMs = null
                }
                publish { it.copy(positionMs = position, cachedBytes = ready.cacheResult?.bytes ?: 0L,
                    bufferedDurationMs = ready.cacheResult?.bufferedDurationMs) }
                val pauseReason = when {
                    needsResumeCheck -> "下一集地址已准备，切集时核对原观看位置。"
                    budget.nextEpisodeBytes <= 0L -> "下一集缓存容量为 0，仅保留已解析的地址。"
                    policy.state.value.prefetchBytes < budget.nextEpisodeBytes ->
                        "共享预读预算不足以容纳所设容量；已保留设置，可在体验设置调整总预算。"
                    else -> null
                }
                if (pauseReason != null) {
                    publish { it.copy(phase = AnimePreparationPhase.PARTIAL, detail = pauseReason) }
                    ready.mediaSettled = true
                    return@nextMedia
                }
                ready.cacheAsset = startup
                val cached = ready.cacheResult.takeIf { ready.cachePositionMs == position }
                val result = cached ?: if (budget.nextEpisodeDurationMs == 0L) AnimeStartupCacheResult(0L,
                    detail = "下一集原片预读已关闭。") else try {
                    withTimeoutOrNull(minOf(ready.validUntil - monotonicTimeMillis(), 30_000L)) {
                        policy.withPrefetchAdmission(option.sourceId, budget.nextEpisodeBytes, { false },
                            onWaiting = { wait -> if (wait != null) publish { it.copy(
                                phase = AnimePreparationPhase.WAITING, detail = "等待共享预读资源，优先当前播放。") } }) {
                            if (!mayPrepare()) return@withPrefetchAdmission AnimeStartupCacheResult(0L,
                                detail = "当前播放需要资源，已暂停下一集准备。")
                            publish { it.copy(phase = AnimePreparationPhase.CACHING, detail = null) }
                            engine.prepareStartupCache(AnimeStartupCacheRequest(startup, position,
                                budget.nextEpisodeDurationMs, budget.nextEpisodeBytes, ready.validUntil))
                        }
                    } ?: AnimeStartupCacheResult(0L, detail = "下一集原片准备超时，已写入的缓存仍保留。")
                } catch (cancel: CancellationException) { throw cancel }
                catch (_: Exception) { AnimeStartupCacheResult(0L, detail = "下一集原片暂未准备完成，仍可正常切集。") }
                if (!mayPrepare()) return@nextMedia
                ready.cacheResult = result
                ready.cachePositionMs = position
                publish { it.copy(cachedBytes = result.bytes, bufferedDurationMs = result.bufferedDurationMs,
                    phase = AnimePreparationPhase.PARTIAL, detail = result.detail) }
                val timeLeft = ready.validUntil - monotonicTimeMillis()
                if (timeLeft <= 0L) return@nextMedia
                val canDecode = settings.predecodeNextEpisode && engine.startupFrameSupported
                val decoded = canDecode && withTimeoutOrNull(minOf(timeLeft, 12_000L)) {
                    policy.withPrefetchAdmission(option.sourceId, budget.nextEpisodeBytes, { false },
                        onWaiting = { wait -> if (wait != null) publish { it.copy(
                            phase = AnimePreparationPhase.WAITING, detail = "等待首帧准备资源，原片缓存已保留。") } }) {
                        policy.withDecodeAdmission(optional = true, promoted = { false }) {
                            if (!mayPrepare()) return@withDecodeAdmission false
                            publish { it.copy(phase = AnimePreparationPhase.DECODING, detail = null) }
                            engine.prepareStartup(startup, position, budget.nextEpisodeBytes, ready.validUntil)
                        }
                    }
                } == true
                if (decoded) ready.decoderAsset = startup
                if (!mayPrepare()) return@nextMedia
                val cacheReady = budget.nextEpisodeDurationMs == 0L ||
                    result.bufferedDurationMs?.let { it >= budget.nextEpisodeDurationMs } == true
                val complete = cacheReady && (!settings.predecodeNextEpisode || decoded)
                ready.mediaSettled = true
                publish { it.copy(startupFramePrepared = decoded,
                    phase = if (complete) AnimePreparationPhase.READY else AnimePreparationPhase.PARTIAL,
                    canRetryMedia = !decoded && (canDecode ||
                        budget.nextEpisodeDurationMs > 0L && result.bytes == 0L && result.retryable),
                    detail = when {
                        !cacheReady && result.bytes == 0L -> result.detail ?: "下一集原片暂未读入。"
                        settings.predecodeNextEpisode && !canDecode -> "当前输出不支持首帧预解码。"
                        canDecode && !decoded -> "首帧尚未就绪，已准备的原片仍保留。"
                        result.detail != null -> result.detail
                        !cacheReady && result.bufferedDurationMs == null -> "已缓存的字节不能换算为可靠时长。"
                        !cacheReady -> "已准备部分原片，达到本次容量或可用片段边界。"
                        else -> null
                    }) }
            } catch (failure: Exception) {
                // A cancelled owner has already handed off or stopped. A provider cancelling
                // its own child must settle the attempt instead of restarting on every frame.
                currentCoroutineContext().ensureActive()
                if (!mayPrepare()) return@nextMedia
                ready.mediaSettled = true
                publish { it.copy(phase = AnimePreparationPhase.PARTIAL,
                    canRetryMedia = settings.predecodeNextEpisode && engine.startupFrameSupported ||
                        budget.nextEpisodeDurationMs > 0L,
                    detail = if (failure is CancellationException) "预读中断，已保留下一集地址。"
                        else "媒体准备暂未完成，已保留下一集地址。") }
            } finally {
                if (cacheNextJob === job) cacheNextJob = null
            }
        }
        cacheNextJob?.start()
    }

    private fun nextAddressNetworkAllowed(spare: Boolean): Boolean {
        val policy = experience
        val resources = policy.usage.value.resources
        return resources.networkAvailable != false && (policy.overrides.value.allowMeteredPrefetch ||
            resources.metered == false || !spare && resources.metered == null)
    }

    internal fun explicitPlaybackSource(subjectId: String): String? {
        val stored = library.state.value
        pendingPlaybackSourcePreferences[subjectId]?.takeIf { it.restoreEpoch == stored.restoreEpoch }?.let {
            return it.sourceId
        }
        return stored.entries[subjectId]?.preferredPlaybackSourceId
            ?: stored.bindings.firstOrNull { it.subjectId == subjectId && it.preferred && it.preferredExplicitly }
            ?.catalog?.sourceId
    }

    private fun preparationStillCurrent(target: PreparationTarget, retainingOffline: Boolean = false): Boolean {
        val budget = preparationBudget()
        val stored = library.state.value
        return target.budget.nextEpisodeLeadMs == budget.nextEpisodeLeadMs &&
            target.budget.nextEpisodeDurationMs == budget.nextEpisodeDurationMs &&
            (target.budget.nextEpisodeBytes == budget.nextEpisodeBytes ||
                retainingOffline && budget.nextEpisodeBytes == 0L && target.settings.nextEpisodeCacheMiB == null) &&
            mutableState.value.detail?.subject?.id == target.subjectId && mutableState.value.settings.prepareNextEpisode &&
            stored.handoffVersion(target.subjectId, target.episodeId) == target.handoffVersion &&
            stored.ownedProgress(target.subjectId, target.episodeId) == target.progress &&
            mutableState.value.settings.sameNextPreparation(target.settings) &&
            mutableState.value.settings.preferredSourceHeight == target.preferredHeight &&
            (!target.spare || mutableState.value.settings.let { it.automaticSourceRecovery && it.automaticRecoveryAttempts > 0 }) &&
            playerInstance?.state?.value?.ownsNextStartup(target.timelineGeneration) == true &&
            active?.takeIf { mutableAdvanceHold.value != it.playerGeneration && handoffCurrent(it) }
                ?.let(::nextEpisode)?.id == target.episodeId &&
            target.network == playbackNetworkClass() &&
            target.route == playbackHistoryRoute(target.option.sourceId) &&
            target.explicitSourceId == explicitPlaybackSource(target.subjectId) &&
            target.option.sourceId !in library.state.value.entries[target.subjectId]?.excludedSourceIds.orEmpty() &&
            (if (target.option.sourceId == CLOUD_SOURCE) {
                target.driveOwner != null && cloud?.account(target.revision) == target.driveOwner &&
                    active?.let(::nextEpisode)?.let { driveSelection(it) }?.file?.let {
                        it.key == target.option.episode.id && it.accountId == target.revision
                    } == true
            } else target.revision == discoverySourceRevision(target.option.sourceId) &&
                currentPlaybackLine(target.episodeId, target.option) != null &&
                recentPlaybackLineFailure(target.episodeId, target.option) == null)
    }

    private fun freshPreparation(value: PreparedPlayback): Boolean =
        monotonicTimeMillis() < value.validUntil && (value.asset.expiresAt?.let { it > wallTimeMillis() } != false) &&
            preparationStillCurrent(value.target)

    private fun invalidatePreparation() {
        val target = preparationTarget ?: failedPreparationTarget ?: return
        if (nextAddressNetworkAllowed(target.spare)) {
            if (!preparationStillCurrent(target)) clearPreparation()
            return
        }
        val ready = prepared
        val owner = active
        val policy = experience
        val resources = policy.usage.value.resources
        val overrides = policy.overrides.value
        // Offline publishes a zero network budget. No new work or handoff may use that
        // exception: only an existing lease may wait for its original deadline.
        if (resources.networkAvailable != false || ready == null || owner == null || !foreground ||
            !policy.state.value.foreground || overrides.prefetchMode == PrefetchMode.OFF || overrides.prefetchMiB == 0 ||
            resources.memoryPressure == true || (resources.thermalPressure ?: 0) >= 2 ||
            resources.freeDiskBytes?.let { it <= policy.state.value.diskReserveBytes } == true ||
            owner.libraryEpoch != library.state.value.restoreEpoch || ready.target !== target ||
            monotonicTimeMillis() >= ready.validUntil || ready.asset.expiresAt?.let { it <= wallTimeMillis() } == true ||
            !preparationStillCurrent(target, retainingOffline = true)) {
            clearPreparation()
            return
        }
        // Same session, route, settings, source and network class. Preserve the validated
        // startup lease up to its original expiry without starting more work on reconnect.
        if (!ready.mediaSettled) {
            ready.mediaSettled = true
            val running = cacheNextJob
            cacheNextJob = null
            running?.cancel()
            publishNextPreparation(owner, target) { it.copy(phase = AnimePreparationPhase.PARTIAL,
                canRetryMedia = true, detail = "预读已暂停，已保留下一集地址。") }
        }
    }

    private fun releasePreparedDecoder() {
        prepared?.let { ready ->
            listOfNotNull(ready.decoderAsset, ready.cacheAsset).distinctBy { it.id }.forEach { asset ->
                playerInstance?.discardStartup(asset)
            }
            prepared?.decoderAsset = null
            prepared?.cacheAsset = null
            mutableState.update { it.copy(nextEpisodePreparation =
                it.nextEpisodePreparation?.copy(startupFramePrepared = false)) }
        }
    }

    private fun releasePreparation(keepDecoder: PreparedPlayback? = null, keepStatus: Boolean = false) {
        val addresses = nextOpeningAddresses
        nextOpeningAddresses = null
        addresses?.job?.cancel()
        if (keepDecoder == null || keepDecoder !== prepared) releasePreparedDecoder()
        failedPreparationTarget = preparationTarget.takeIf { keepStatus && prepared == null }
        preparationTarget = null
        prepareJob = null
        cacheNextJob?.cancel()
        cacheNextJob = null
        prepared = null
        if (!keepStatus) mutableState.update { it.copy(nextEpisodePreparation = null) }
    }

    private fun clearPreparation(keepDecoder: PreparedPlayback? = null) {
        val job = prepareJob
        releasePreparation(keepDecoder)
        job?.cancel()
    }

    private fun hasRetryableAssociation(snapshot: AnimeScreenState, sourceId: String? = null) =
        snapshot.sourceAggregation.any { (id, progress) ->
            (sourceId == null || id == sourceId) && id !in blockedDiscovery &&
                progress.phase == AnimeAssociationPhase.UNAVAILABLE
        }

    private fun canRetryPlaybackDiscovery(snapshot: AnimeScreenState, sourceId: String? = null) =
        !networkOffline() && !playbackDiscoveryRetried && hasRetryableAssociation(snapshot, sourceId)

    private fun hasRecoverySpare(owner: ActivePlayback, snapshot: AnimeScreenState): Boolean =
        automaticPlaybackLines(owner.episode.id, snapshot).any {
            (it.sourceId == owner.option.sourceId || snapshot.settings.automaticSourceRecovery) &&
                !samePlaybackLine(it, owner.option) && optionKey(it) !in recoveryOptions
        }

    private fun hasRecoveryAlternative(owner: ActivePlayback): Boolean {
        val snapshot = mutableState.value
        return active === owner && !networkOffline() && !owner.recoveryHandled &&
            owner.libraryEpoch == library.state.value.restoreEpoch && snapshot.detail?.subject?.id == owner.detail.subject.id &&
            snapshot.selectedEpisodeId == owner.episode.id && !snapshot.resolving && snapshot.playbackTarget == null &&
            pending == null && snapshot.settings.automaticRecoveryAttempts > 0 &&
            (!sourceRecoveryWindowStarted || monotonicTimeMillis() < autoPlaybackDeadline) && hasRecoverySpare(owner, snapshot)
    }

    private fun recoveryFor(episode: AnimeEpisode): RecoveryResume? = recoveryResume?.takeIf {
        it.playback.detail.subject.id == episode.subjectId && it.playback.episode.id == episode.id &&
            it.playback.libraryEpoch == library.state.value.restoreEpoch
    }

    private fun liveTimeline(owner: ActivePlayback, snapshot: AnimePlayerState,
        positionMs: Long = snapshot.positionMs): ResumeTimeline =
        owner.preservedTimeline ?: currentTimeline(owner, snapshot, positionMs)

    private fun currentTimeline(owner: ActivePlayback, snapshot: AnimePlayerState, positionMs: Long) =
        ResumeTimeline(owner.asset.id, positionMs.coerceAtLeast(0L),
            snapshot.durationMs.takeIf { it > 0L } ?: owner.measuredDurationMs, owner.option, owner.asset)

    private fun savedTimeline(saved: AnimeWatchProgress): ResumeTimeline {
        val input = savedResumeInput(saved.subjectId, saved.episodeId)?.takeIf { it.checkpoint == saved }
        val line = input?.let { savedLines(it).singleOrNull() }
        return ResumeTimeline(saved.assetId, saved.positionMs, saved.durationMs.takeIf { it > 0L }, line)
    }

    /** Confirmed episode correspondence and matching native runtimes allow a cross-source seek. */
    private fun recoveryPointFor(timeline: ResumeTimeline, next: AnimeEpisodeOption): RecoveryPoint? {
        val duration = timeline.durationMs ?: return null
        if (timeline.positionMs !in 1L until duration || !next.confirmed) return null
        val previous = timeline.option?.episode
        if (previous != null && (previous.kind != next.episode.kind ||
                previous.edition.isNotBlank() && next.episode.edition.isNotBlank() &&
                !previous.edition.trim().equals(next.episode.edition.trim(), ignoreCase = true))) return null
        return RecoveryPoint(timeline.positionMs, duration)
    }

    private fun canResumeTimeline(subjectId: String, episodeId: String, timeline: ResumeTimeline,
        option: AnimeEpisodeOption, asset: AnimePlaybackAsset): Boolean {
        if (asset.id == timeline.assetId) return true
        val previous = timeline.asset
        if (previous != null && previous.sourceId == asset.sourceId && previous.route == asset.route &&
            previous.headers == asset.headers && previous.sourceRevision == asset.sourceRevision &&
            animeContentIdentity(previous.url) == animeContentIdentity(asset.url)) return true
        val point = recoveryPointFor(timeline, option) ?: return false
        val key = playbackHistoryKey(subjectId, episodeId, option) ?: return false
        val duration = currentPlaybackMeasurements(key, option)?.takeIf { it.durationAssetId == asset.id }?.durationMs
            ?: return false
        return point.fits(duration)
    }

    private fun ownsResumeTimeline(owner: ActivePlayback, snapshot: AnimePlayerState): Boolean {
        val screen = mutableState.value
        return active === owner && belongsTo(owner, snapshot) && snapshot.timelineGeneration == owner.openingTimeline &&
            owner.libraryEpoch == library.state.value.restoreEpoch && !screen.resolving &&
            screen.playbackTarget == null && screen.pendingPlayback == null &&
            screen.detail?.subject?.id == owner.detail.subject.id && screen.selectedEpisodeId == owner.episode.id
    }

    /** A spare may publish its native duration after the first pictures. User seeks change
     * the timeline; a pause/play change or a sustained watch leaves the next jump to the viewer. */
    private fun applyRecoverySeek(engine: AnimePlayer, owner: ActivePlayback, snapshot: AnimePlayerState): Boolean {
        val point = owner.pendingRecoverySeek ?: return false
        if (engine.state.value !== snapshot) return false
        if (!handoffCurrent(owner) || !ownsResumeTimeline(owner, snapshot) ||
            snapshot.ended || snapshot.phase == AnimePlayerPhase.ERROR ||
            snapshot.playWhenReady != owner.openingPlayWhenReady ||
            snapshot.positionMs >= point.positionMs || snapshot.positionMs > ANIME_RESUME_ALIGNMENT_WINDOW_MS) {
            owner.pendingRecoverySeek = null
            return false
        }
        if (snapshot.phase != AnimePlayerPhase.READY || snapshot.durationMs <= 0L) return false
        owner.pendingRecoverySeek = null
        if (!point.fits(snapshot.durationMs) || !resumeLineCurrent(owner)) return false
        owner.resumeNoticeShown = true
        owner.openingSkipped = true
        engine.seekTo(point.positionMs, userInitiated = false)
        return true
    }

    private fun resumeLineCurrent(owner: ActivePlayback): Boolean =
        owner.asset.sourceRevision == discoverySourceRevision(owner.option.sourceId) &&
            owner.asset.route == playbackHistoryRoute(owner.option.sourceId) &&
            currentPlaybackLine(owner.episode.id, owner.option) != null

    private fun currentEndingOffer(owner: ActivePlayback, snapshot: AnimePlayerState): AnimeEndingOffer? {
        val skipMs = owner.endingSkipMs(snapshot.durationMs)
        if (skipMs <= 0L || !belongsTo(owner, snapshot) || !hasPlaybackOutput(snapshot) ||
            snapshot.hasVideoTracks == false || owner.pendingRecoverySeek != null ||
            owner.libraryEpoch != library.state.value.restoreEpoch) return null
        val startMs = snapshot.durationMs - skipMs
        val existing = mutableEndingOffer.value
        if (existing != null && existing.startMs == startMs && existing.matches(snapshot)) return existing
        return AnimeEndingOffer(owner.detail.subject.id, owner.episode.id, owner.asset.id,
            snapshot.sessionGeneration, snapshot.timelineGeneration, snapshot.durationMs, startMs)
            .takeIf { it.matches(snapshot) }
    }

    internal fun keepCurrentEnding(offer: AnimeEndingOffer): Boolean {
        val owner = active ?: return false
        val snapshot = playerInstance?.state?.value ?: return false
        val screen = mutableState.value
        if (snapshot.inPictureInPicture || screen.libraryRestoreEpoch != owner.libraryEpoch ||
            screen.resolving || screen.playbackTarget != null || screen.pendingPlayback != null ||
            screen.detail?.subject?.id != offer.subjectId || screen.selectedEpisodeId != offer.episodeId ||
            mutableEndingOffer.value != offer || currentEndingOffer(owner, snapshot) != offer) return false
        owner.keepEnding = true
        mutableEndingOffer.value = null
        // Do not spend cache or decoder resources on a reservation that expires before the new end.
        (preparationTarget ?: failedPreparationTarget)?.let { target ->
            val remaining = snapshot.durationMs - snapshot.positionMs
            val speed = snapshot.speed.toDouble().takeIf { it.isFinite() && it > 0.0 } ?: 1.0
            val ready = prepared
            if (ready == null && remaining > target.budget.nextEpisodeLeadMs ||
                ready != null && ready.validUntil - monotonicTimeMillis() <= remaining / speed) clearPreparation()
        }
        notice("本集将播完片尾。")
        return true
    }

    /** A shorter replacement may never reach the protected playhead. Its end will not auto-advance. */
    internal fun canOfferAutoAdvance(session: Long): Boolean {
        val owner = active?.takeIf { it.playerGeneration == session } ?: return false
        val snapshot = playerInstance?.state?.value ?: return false
        return belongsTo(owner, snapshot) && snapshot.phase == AnimePlayerPhase.READY &&
            maySavePlaybackPosition(owner, snapshot)
    }

    /** One episode only. A regular sleep deadline and the global autoplay setting stay intact. */
    internal fun holdAutoAdvance(shown: AnimePlayerState, held: Boolean, expectedNext: AnimeEpisode? = null): Boolean {
        val owner = active ?: return false
        val current = playerInstance?.state?.value ?: return false
        val screen = mutableState.value
        if (!belongsTo(owner, shown) || !belongsTo(owner, current) ||
            shown.timelineGeneration != current.timelineGeneration || current.phase != AnimePlayerPhase.READY ||
            current.awaitingSeek || current.inPictureInPicture || !handoffCurrent(owner) ||
            screen.libraryRestoreEpoch != owner.libraryEpoch || screen.resolving || screen.playbackTarget != null ||
            screen.pendingPlayback != null || screen.detail?.subject?.id != owner.detail.subject.id ||
            screen.selectedEpisodeId != owner.episode.id || screen.sleepAtEpisodeEnd || !screen.settings.autoPlayNext ||
            expectedNext != null && nextEpisode(owner) != expectedNext) return false
        mutableAdvanceHold.value = owner.playerGeneration.takeIf { held }
        if (held) clearPreparation()
        return true
    }

    private fun currentResumeOffer(owner: ActivePlayback, snapshot: AnimePlayerState): AnimeResumeOffer? {
        val target = owner.preservedTimeline?.positionMs ?: return null
        if (!handoffCurrent(owner) || owner.pendingRecoverySeek != null ||
            !ownsResumeTimeline(owner, snapshot) || !owner.option.confirmed ||
            snapshot.phase != AnimePlayerPhase.READY || target !in 1L until snapshot.durationMs ||
            snapshot.positionMs >= target) return null
        return AnimeResumeOffer(owner.detail.subject.id, owner.episode.id, owner.asset.id,
            snapshot.sessionGeneration, snapshot.timelineGeneration, target)
    }

    internal fun resumeAtOfferedPosition(offer: AnimeResumeOffer) {
        val owner = active ?: return
        val engine = playerInstance ?: return
        if (mutableResumeOffer.value != offer || currentResumeOffer(owner, engine.state.value) != offer ||
            !resumeLineCurrent(owner)) return
        mutableResumeOffer.value = null
        owner.resumeNoticeShown = true
        owner.openingSkipped = true
        engine.seekTo(offer.positionMs)
    }

    private fun startupStillWaiting(stalled: StalledStartup): Boolean {
        val owner = stalled.owner
        val screen = mutableState.value
        val state = playerInstance?.state?.value ?: return false
        return foreground && active === owner && playbackIntent === owner.intent && belongsTo(owner, state) &&
            screen.detail?.subject?.id == owner.detail.subject.id && screen.selectedEpisodeId == owner.episode.id &&
            owner.libraryEpoch == library.state.value.restoreEpoch &&
            owner.asset.route == playbackHistoryRoute(owner.option.sourceId) &&
            owner.asset.sourceRevision == discoverySourceRevision(owner.option.sourceId) &&
            owner.healthNetwork == playbackNetworkClass() &&
            experience.usage.value.resources.networkAvailable != false &&
            state.timelineGeneration == stalled.timeline && state.playWhenReady && !state.inPictureInPicture &&
            !state.playbackSuppressed && state.firstFrameRendered != true && state.hasVideoTracks != false &&
            state.sourceRecoveryAllowed && (state.phase == AnimePlayerPhase.OPENING || state.phase == AnimePlayerPhase.ERROR) &&
            screen.settings.automaticRecoveryAttempts > 0
    }

    private fun retireInterruptedStartup(stalled: StalledStartup) {
        if (startupHealthEvidence !== stalled || active !== stalled.owner ||
            stalled.resolveGeneration != resolveGeneration || startupStillWaiting(stalled)) return
        startupHealthEvidence = null
        stalled.owner.recoveryHandled = false
        if (playerInstance?.state?.value?.let { it.phase == AnimePlayerPhase.READY && it.playWhenReady } != true)
            stalled.owner.healthWindowFinished = true
        if (mutableState.value.playbackTarget?.episode?.id == stalled.owner.episode.id) cancelPlaybackResolution()
    }

    private suspend fun recoverStalledStartup(owner: ActivePlayback, timeline: Long, originResponded: Boolean) {
        if (!owner.automaticIntent || owner.intent == null || owner.explicitResolutionId != null) return
        val engine = playerInstance ?: return
        val stalled = StalledStartup(owner, timeline, resolveGeneration + 1, originResponded)
        fun sameOpening() = stalled.resolveGeneration == resolveGeneration + 1 &&
            !owner.recoveryHandled && !owner.playbackStarted && engine.state.value.phase == AnimePlayerPhase.OPENING &&
            startupStillWaiting(stalled)
        if (!sameOpening()) return
        if (!hasRecoveryAlternative(owner)) {
            // The first catalogue can win startup while other verified episode options
            // are still being published. Observe the existing work only; never restart it.
            val remaining = minOf(8_000L, autoPlaybackDeadline - monotonicTimeMillis())
            if (remaining <= 0L) return
            val available = withTimeoutOrNull(remaining) {
                combine(state, engine.state) { screen, _ ->
                    when {
                        !sameOpening() -> false
                        hasRecoveryAlternative(owner) -> true
                        !screen.sourceAggregationRunning && !screen.episodeOptionsLoading -> false
                        else -> null
                    }
                }.first { it != null }
            }
            if (available != true) return
        }
        if (!sameOpening() || !hasRecoveryAlternative(owner) ||
            currentPlaybackLine(owner.episode.id, owner.option) == null) return
        owner.recoveryHandled = true
        startupHealthEvidence = stalled
        recoverPlayback(owner, stalled)
    }

    private fun recoverPlayback(owner: ActivePlayback, stalled: StalledStartup? = null) {
        val playback = playerInstance?.state?.value?.takeIf {
            belongsTo(owner, it) && (it.phase == AnimePlayerPhase.ERROR || stalled != null && startupStillWaiting(stalled))
        } ?: return
        val screen = mutableState.value
        if (networkOffline() || !foreground && !playback.inPictureInPicture && !screen.settings.backgroundAudio ||
            !playback.playWhenReady || playback.playbackSuppressed || screen.playbackTarget != null ||
            !playback.sourceRecoveryAllowed || owner.localMedia != null || active !== owner ||
            screen.detail?.subject?.id != owner.detail.subject.id || screen.selectedEpisodeId != owner.episode.id ||
            owner.libraryEpoch != library.state.value.restoreEpoch || pending != null || screen.resolving) return
        val settings = screen.settings
        // The saved count bounds retries of one media request in the player, not how many
        // independently verified same-episode candidates may be tried. Zero still opts out.
        if (settings.automaticRecoveryAttempts == 0) return
        if (owner.option.sourceId == CLOUD_SHARE_SOURCE) {
            if (stalled == null && owner.quarkFile != null && playbackStartupRefreshes.add(owner.asset.sourceEpisodeId))
                renewQuarkVideo(owner)
            return
        }
        if (owner.drive != null) {
            if (stalled == null && playbackStartupRefreshes.add(owner.asset.sourceEpisodeId)) {
                openDrive(owner.drive, retry = true)
            }
            return
        }
        val fixedSource = explicitPlaybackSource(owner.detail.subject.id)
        if (fixedSource != null && fixedSource != owner.option.sourceId && !settings.automaticSourceRecovery) return
        val canSwitchSource = fixedSource == null && settings.automaticSourceRecovery
        val refreshFormat = playback.refreshSourceOnStartupFailure && playback.firstFrameRendered == false
        val canRetryQuality = owner.explicitResolutionId == null && owner.asset.resolutions.isNotEmpty()
        val lineKey = optionKey(owner.option)
        val canRefreshLine = stalled == null && (fixedSource == null || fixedSource == owner.option.sourceId) &&
            lineKey !in playbackStartupRefreshes &&
            (playback.prematureEnd || !owner.playbackStarted && (refreshFormat || canRetryQuality)) &&
            owner.asset.route == playbackHistoryRoute(owner.option.sourceId) &&
            owner.asset.sourceRevision == discoverySourceRevision(owner.option.sourceId) &&
            owner.sourceRevision == sourceRevision(owner.option.sourceId) &&
            currentPlaybackLine(owner.episode.id, owner.option) != null
        val hasAlternative = hasRecoverySpare(owner, screen)
        val ownCataloguePending = screen.episodeOptionsLoading ||
            screen.sourceAggregation[fixedSource ?: owner.option.sourceId]?.phase?.checking == true
        if (!canRefreshLine && !canSwitchSource && !hasAlternative && !ownCataloguePending) {
            val reason = if (fixedSource != null)
                "${playbackSourceName(fixedSource)}本集暂不可播放，仍保留固定来源。可重试或从来源面板换源。"
            else "当前来源没有其他可播放的本集线路。"
            mutableState.update { it.copy(playbackRecoveryStopReason = reason) }
            return
        }
        if (!sourceRecoveryWindowStarted) {
            sourceRecoveryWindowStarted = true
            // Native preparation has its own buffering limit. Its first terminal failure
            // gets one recovery window even when no frame rendered; never renew per source.
            autoPlaybackDeadline = monotonicTimeMillis() + 45_000L
        }
        if (monotonicTimeMillis() >= autoPlaybackDeadline) {
            mutableState.update { it.copy(playbackRecoveryStopReason = "本轮自动恢复已到时限，可手动重试本集。") }
            return
        }
        owner.recoveryTimeline = playback.timelineGeneration
        val restart = owner.intent?.takeIf { it.fromBeginning && !owner.playbackStarted }
        val userSeek = playback.lastUserSeekPositionMs
        if (restart != null && (recoveryResume?.playback?.intent !== restart || userSeek != null)) {
            // Before this restart produces output, ignore saved history and per-source defaults.
            // An explicit seek may replace it, but only through ordinary cut alignment.
            val timeline = currentTimeline(owner, playback, userSeek ?: 0L)
            recoveryResume = RecoveryResume(owner, timeline, playback.playWhenReady)
        } else if (recoveryResume == null) {
            val saved = library.progressFor(owner.detail.subject.id, owner.episode.id)?.takeUnless { it.completed }
            val position = if (playback.positionMs <= 0L && owner.lastReadyTimeline == playback.timelineGeneration)
                owner.lastReadyPositionMs else playback.positionMs.coerceAtLeast(0L)
            val timeline = owner.preservedTimeline ?: when {
                owner.playbackStarted -> liveTimeline(owner, playback, position)
                saved != null -> savedTimeline(saved)
                else -> liveTimeline(owner, playback, 0L)
            }
            recoveryResume = RecoveryResume(owner, timeline, playback.playWhenReady)
        }
        recoveryOptions += lineKey
        if (canRefreshLine) {
            // Refresh the original line once alongside available alternatives. Keep its
            // exact quality only for that line; all work shares the same recovery deadline.
            playbackStartupRefreshes += lineKey
            ++autoPlayGeneration
            autoPlayJob?.cancel()
            resolveAndPlay(owner.episode.id, owner.option, attempted = recoveryOptions.toSet(), startupRefresh = owner,
                recoverySourceId = owner.option.sourceId)
            return
        }
        val discovery = mutableState.value
        val findingSources = if (fixedSource == null) discovery.sourceAggregationRunning
            else discovery.sourceAggregation[fixedSource]?.phase?.checking == true
        if (!hasAlternative && associationEpisodeId == owner.episode.id && !findingSources && !discovery.episodeOptionsLoading &&
            !canRetryPlaybackDiscovery(discovery, fixedSource)) {
            val reason = if (fixedSource != null)
                "${playbackSourceName(fixedSource)}本集暂不可播放，仍保留固定来源。可重试或从来源面板换源。"
            else if (hasRetryableAssociation(discovery)) "本集有来源尚未完成核对，可在来源面板查看并重试。"
            else "当前已确认的本集线路暂不可用，可选择线路重试。"
            mutableState.update { it.copy(playbackRecoveryStopReason = reason) }
            return
        }
        ++autoPlayGeneration
        autoPlayJob?.cancel()
        if (hasAlternative) resolveAndPlay(owner.episode.id, attempted = recoveryOptions.toSet(), stalledStartup = stalled,
            recoverySourceId = owner.option.sourceId)
        else if (stalled == null) autoAssociateAndPlay(owner.episode.id, attempted = recoveryOptions.toSet(),
            recoverySourceId = owner.option.sourceId,
            lastFailure = playback.error?.let { AnimePlaybackFailure(owner.option.sourceId, owner.option.sourceName, "播放视频", it) })
    }

    internal fun playbackSeekDelta(forward: Boolean): Long {
        val millis = library.state.value.settings.seekStepSeconds.toLong() * 1_000L
        return if (forward) millis else -millis
    }

    internal fun setSeekStepSeconds(seconds: Int) = mutate {
        library.updateSettings { it.copy(seekStepSeconds = seconds) }
    }

    internal suspend fun saveEpisodeSkips(subjectId: String?, epoch: Long, previous: AnimeEpisodeSkips?,
        value: AnimeEpisodeSkips?) {
        val detail = state.value.detail
        val subject = if (subjectId == null) null else requireNotNull(
            detail?.takeIf { it.subject.id == subjectId && !it.isLocalVideo }?.subject
        ) { "播放作品已变化，请重新确认。" }
        val visit = relatedSourceVisit
        library.updateEpisodeSkips(subject, epoch, previous, value) {
            relatedSourceVisit == visit && state.value.detail?.subject?.id == detail?.subject?.id
        }
    }

    fun updatePlaybackSettings(change: (AnimePlaybackSettings) -> AnimePlaybackSettings) = mutate {
        library.updateSettings(change)
        // The library observer applies the committed player options, including restored settings.
        val settings = library.state.value.settings
        if (!settings.autoPlayNext) mutableAdvanceHold.value = null
        if (!settings.prepareNextEpisode || preparationTarget?.settings?.let { !it.sameNextPreparation(settings) } == true)
            clearPreparation()
        active?.nextPreparationNotBefore = 0L
    }

    fun preparationBudget(settings: AnimePlaybackSettings = mutableState.value.settings): AnimePreparationBudget =
        resolveAnimePreparationBudget(settings, experience.state.value,
            experience.usage.value.resources)

    private fun configureEnhancementPolicy() {
        val engine = playerInstance ?: return
        val owner = active
        val snapshot = engine.state.value
        if (owner != null && belongsTo(owner, snapshot)) {
            val key = animeEnhancementSessionKey(snapshot)
            val policy = enhancementCenter.settings.policy(EnhancementContent.ANIME, key)
                .forAnimePlayback(enhancementCenter.inventory.value)
            val previous = owner.viewingPolicy
            val effectsChanged = previous != null && !sameViewingEffects(previous, policy)
            if (effectsChanged) owner.timeNativeStartup = false
            // Let an explicit episode/source request finish first. Keep this edit pending
            // so a failed or cancelled request cannot leave disabled effects baked in.
            if (effectsChanged && owner.localMedia != null && mutableState.value.resolving) return
            owner.viewingPolicy = policy
            val preparationChanged = previous != null &&
                (PreparationMode.SMART in previous.preparation) != (PreparationMode.SMART in policy.preparation)
            if (effectsChanged || preparationChanged) {
                // Retire completion callbacks immediately; a late result cannot undo a viewing switch.
                cancelOnlineVideo(clear = true, retainReusable = true)
                onlineVideoNotBefore = 0L
                onlineVideoCost = 0L
            }
            if (effectsChanged && owner.localMedia != null && owner.asset.sourceId != LOCAL_VIDEO_SOURCE) {
                // Select a completed matching version or its leased original at the same position.
                // Disabling an effect must not keep playing it baked into an offline file.
                openDownload(owner.localMedia.downloadId, fallback = null,
                    continuation = PlaybackReceipt(owner, snapshot.positionMs, snapshot.playWhenReady))
                return
            }
        }
        engine.configure(playerOptions(mutableState.value.settings))
    }

    private fun sameViewingEffects(a: EnhancementPolicy, b: EnhancementPolicy): Boolean {
        val pictureA = a.realtimeEnhancementEnabled && a.tier != QualityTier.ORIGINAL
        val pictureB = b.realtimeEnhancementEnabled && b.tier != QualityTier.ORIGINAL
        val framesA = a.realtimeInterpolationEnabled && a.frameMode != FrameMode.ORIGINAL
        val framesB = b.realtimeInterpolationEnabled && b.frameMode != FrameMode.ORIGINAL
        val inventory = enhancementCenter.inventory.value
        return pictureA == pictureB && framesA == framesB &&
            (!pictureA || a.tier == b.tier && a.scale == b.scale && a.adaptiveVideoScale == b.adaptiveVideoScale &&
                a.forAnimePlayback(inventory).modelId == b.forAnimePlayback(inventory).modelId) &&
            (!framesA || a.frameMode == b.frameMode && a.frameQuality == b.frameQuality &&
                a.customFps == b.customFps && a.detectScenes == b.detectScenes)
    }

    private fun AnimePlayerState.pictureRate(policy: EnhancementPolicy): Double? =
        if (platformKind == PlatformKind.ANDROID) androidPictureRate(restoreFirst = policy.scale == 1) else sourceFps

    private fun playerOptions(settings: AnimePlaybackSettings): AnimePlayerOptions {
        val snapshot = playerInstance?.state?.value?.takeIf { value -> active?.let { belongsTo(it, value) } != false }
        val key = active?.let { "anime:${it.asset.id}:${it.playerGeneration}" } ?: snapshot?.let(::animeEnhancementSessionKey)
        val policy = enhancementCenter.settings.policy(EnhancementContent.ANIME, key)
            .forAnimePlayback(enhancementCenter.inventory.value)
        // A resource projection may temporarily remove the live request. Only a real
        // viewing choice or session change permits a failed interpolation attempt again.
        val previousIntent = motionIntentPolicy
        val autoModelSelected = policy.tier == QualityTier.AUTO && policy.modelId == null && policy.realtimeEnhancementEnabled
        val fixedAutoChanged = autoModelSelected && previousIntent?.locked != policy.locked
        if (motionIntentSession != key || previousIntent == null || fixedAutoChanged || !sameViewingEffects(previousIntent, policy)) {
            realtimeMotionIntent++
            motionIntentSession = key
            motionIntentPolicy = policy
        }
        val p95 = key?.let { enhancementCenter.telemetry.state.value.sessions[it]?.gpuP95Millis }
        val resources = experience.usage.value.resources
        val selected = selectRealtimeEnhancement(policy, resources, snapshot?.pictureRate(policy), p95,
            preferredRealtimeModel(policy, snapshot), retainLightMode = key != null && reducedAutoEnhancementSession == key)
        if (selected.protection == AnimeEnhancementProtectionCause.GPU_BUDGET) reducedAutoEnhancementSession = key
        val realtimeEnabled = active?.localMedia?.enhancedVersion != true
        val frames = if (realtimeEnabled) preferredRealtimeFrames(policy) else null
        val resourceProtection = realtimeResourceProtection(resources)
        val realtimeFrames = frames.takeIf { resourceProtection == null }
        // Record only the runnable effects actually withheld by this session's projection.
        val capabilities = snapshot?.capabilities ?: playerInstance?.state?.value?.capabilities.orEmpty()
        val pictureCause = selected.protection.takeIf { realtimeEnabled && AnimePlayerCapability.VIDEO_ENHANCEMENT in capabilities }
        val motionCause = resourceProtection.takeIf { frames != null }
        val protection = (pictureCause ?: motionCause)?.takeIf { snapshot?.hasVideoTracks != false }?.let { cause ->
            AnimeEnhancementProtection(cause, picture = pictureCause != null, motion = motionCause != null)
        }
        val prepared = preferredOnlineModel(policy, selected.mode)
            ?.takeIf { active?.localMedia == null && realtimeFrames == null &&
                selected.mode != AnimeVideoEnhancementMode.MODEL }
        // A candidate model is not a prepared frame. The Android shader chooses a matching
        // cached frame before its CNN; all other frames retain the selected realtime path.
        val preparation = preparationBudget(settings)
        return AnimePlayerOptions(
        backgroundAudio = settings.backgroundAudio,
        bufferMinMs = settings.bufferMinMs,
        bufferMaxMs = settings.bufferMaxMs,
        bufferRefillNearTarget = settings.bufferRefillNearTarget,
        bufferStartMs = settings.bufferStartMs,
        bufferRebufferMs = settings.bufferRebufferMs,
        automaticRecoveryAttempts = settings.automaticRecoveryAttempts,
        videoEnhancement = if (realtimeEnabled) selected.mode else AnimeVideoEnhancementMode.OFF,
        enhancementScale = if (realtimeEnabled) selected.scale else 1,
        adaptiveVideoScale = platformKind == PlatformKind.ANDROID && policy.adaptiveVideoScale &&
            selected.mode == AnimeVideoEnhancementMode.FAST && realtimeFrames?.automatic == true && selected.scale == 2,
        enhancementModel = selected.model.takeIf { realtimeEnabled },
        // The saved scale can request a desktop shader even when the window is smaller.
        enhanceAtNativeSize = platformKind == PlatformKind.DESKTOP && realtimeEnabled &&
            selected.mode != AnimeVideoEnhancementMode.OFF &&
            (selected.scale == 2 || selected.model?.engineId == EnhancementEngineIds.DESKTOP_ANIME4K_CASCADE),
         allowLightAnime4kFallback = platformKind == PlatformKind.DESKTOP && realtimeEnabled &&
             selected.mode == AnimeVideoEnhancementMode.QUALITY && selected.scale == 2 && !(autoModelSelected && policy.locked),
        preparedVideoModel = prepared,
        realtimeFrames = realtimeFrames,
        realtimeMotionIntent = realtimeMotionIntent,
        enhancementSessionGeneration = active?.playerGeneration,
        enhancementProtection = protection,
        bufferForwardBytes = preparation.forwardBytes,
        bufferBackBytes = preparation.backBytes,
        )
    }

    private fun preferredRealtimeModel(policy: EnhancementPolicy, snapshot: AnimePlayerState?): EngineModel? {
        val inventory = enhancementCenter.inventory.value.models
        if (platformKind == PlatformKind.DESKTOP && policy.modelId == EnhancementEngineIds.DESKTOP_ANIME4K_CASCADE) {
            return inventory.firstOrNull {
                it.id == policy.modelId && it.engineId == EnhancementEngineIds.DESKTOP_ANIME4K_CASCADE &&
                    it.nativeScale == policy.scale
            }
        }
        if (platformKind in setOf(PlatformKind.ANDROID, PlatformKind.DESKTOP) && policy.scale in 1..2) {
            inventory.firstOrNull {
                it.id == policy.modelId && dev.mangaflow.anime.player.Anime4KOptionalModels.supports(it.engineId)
            }?.let { return it.copy(nativeScale = policy.scale) }
        }
        if (platformKind == PlatformKind.DESKTOP && policy.scale in 1..2) {
            val modelId = policy.modelId ?: when (policy.tier) {
                QualityTier.FINE -> if (inventory.any { it.id == "animejanai-live:performance" })
                    "animejanai-live:performance" else "artcnn:C4F16"
                QualityTier.ULTRA -> if (inventory.any { it.id == "animejanai-live:balanced" })
                    "animejanai-live:balanced" else "artcnn:C4F32"
                else -> return null
            }
            return inventory.firstOrNull {
                it.engineId in setOf(EnhancementEngineIds.DESKTOP_ARTCNN, EnhancementEngineIds.DESKTOP_REALTIME) &&
                    it.id == modelId && it.nativeScale == policy.scale
            }
        }
        val capabilities = snapshot?.capabilities ?: playerInstance?.state?.value?.capabilities.orEmpty()
        if (dev.mangaflow.anime.player.AnimePlayerCapability.MODEL_ENHANCEMENT !in capabilities || platformKind != PlatformKind.ANDROID)
            return null
        val androidModels = inventory.filter {
            it.engineId in setOf(EnhancementEngineIds.ANDROID_VIDEO_ONNX, EnhancementEngineIds.ANDROID_CUGAN_VIDEO) &&
                it.nativeScale == policy.scale && EngineContent.VIDEO in it.contents
        }
        if (policy.modelId != null) return androidModels.firstOrNull { it.id == policy.modelId }
        if (policy.tier !in setOf(QualityTier.FINE, QualityTier.ULTRA)) return null
        return androidModels.firstOrNull { it.engineId == EnhancementEngineIds.ANDROID_CUGAN_VIDEO }
            ?: androidModels.firstOrNull()
    }

    private fun preferredRealtimeFrames(policy: EnhancementPolicy): dev.mangaflow.anime.player.AnimeRealtimeFrameRequest? {
        if (!policy.realtimeInterpolationEnabled ||
            policy.frameMode == dev.mangaflow.enhancement.FrameMode.ORIGINAL) return null
        val model = enhancementCenter.inventory.value.realtimePlaybackFrameModel(policy.frameQuality) ?: return null
        val target = when (policy.frameMode) {
            dev.mangaflow.enhancement.FrameMode.FPS60 -> 60.0
            dev.mangaflow.enhancement.FrameMode.FPS120 -> 120.0
            dev.mangaflow.enhancement.FrameMode.CUSTOM ->
                policy.customFps.toDouble().takeIf { it in 1.0..(if (platformKind == PlatformKind.ANDROID) 120.0 else 240.0) }
                    ?: return null
            dev.mangaflow.enhancement.FrameMode.DOUBLE -> null
            dev.mangaflow.enhancement.FrameMode.AUTO -> null
            dev.mangaflow.enhancement.FrameMode.ORIGINAL -> return null
        }
        return dev.mangaflow.anime.player.AnimeRealtimeFrameRequest(
            model, target, automatic = policy.frameMode == dev.mangaflow.enhancement.FrameMode.AUTO,
        )
    }

    private fun preferredOnlineModel(policy: EnhancementPolicy, mode: AnimeVideoEnhancementMode): EngineModel? {
        if (!policy.realtimeEnhancementEnabled || policy.tier == QualityTier.ORIGINAL ||
            PreparationMode.SMART !in policy.preparation) return null
        val engines = when (platformKind) {
            PlatformKind.ANDROID -> setOf(EnhancementEngineIds.ANDROID_CUGAN_VIDEO, EnhancementEngineIds.ANDROID_VIDEO_ONNX)
            PlatformKind.DESKTOP -> setOf(EnhancementEngineIds.VIDEOJANAI)
            else -> return null
        }
        val candidates = enhancementCenter.inventory.value.models.filter { model ->
            model.engineId in engines &&
                EngineContent.VIDEO in model.contents && model.nativeScale == policy.scale
        }
        if (policy.modelId != null) return candidates.firstOrNull { it.id == policy.modelId }
        if (mode == AnimeVideoEnhancementMode.FAST ||
            policy.tier !in setOf(QualityTier.AUTO, QualityTier.BALANCED, QualityTier.FINE, QualityTier.ULTRA)) return null
        return candidates.firstOrNull { it.engineId == EnhancementEngineIds.ANDROID_CUGAN_VIDEO }
            ?: candidates.firstOrNull()
    }

    private fun cancelOnlineVideo(clear: Boolean, retainReusable: Boolean = false) {
        ++onlineVideoGeneration
        onlineVideoJob?.cancel()
        if (clear) playerInstance?.discardPreparedVideo(retainReusable = retainReusable)
    }

    private fun onlineResultBudget(): Long {
        val shared = experience.state.value.diskCacheBytes.coerceAtLeast(0L)
        return if (platformKind == PlatformKind.DESKTOP) shared else minOf(ONLINE_ANIME_RESULT_BYTES, shared)
    }

    private fun prepareOnlineVideo(owner: ActivePlayback, snapshot: AnimePlayerState, stableFor: Long) {
        val engine = playerInstance ?: return
        val configuration = playerOptions(mutableState.value.settings)
        val model = configuration.preparedVideoModel
        val windowTarget = preparationBudget().onlineWindowMs
        val resultBudget = onlineResultBudget()
        val timeline = snapshot.sessionGeneration to snapshot.timelineGeneration
        val budgets = experience
        val resources = budgets.usage.value.resources
        val canUseWindow = foreground && resources.memoryPressure != true && (resources.thermalPressure ?: 0) < 2 &&
            snapshot.phase != AnimePlayerPhase.ERROR && !snapshot.ended && owner.localMedia == null
        if (onlineVideoTimeline != timeline || onlineVideoModel != model || onlineVideoWindowTarget != windowTarget ||
            onlineVideoResultBudget != resultBudget) {
            val sameAndroidSession = platformKind == PlatformKind.ANDROID && canUseWindow && !mutableState.value.resolving &&
                onlineVideoTimeline?.first == timeline.first && onlineVideoModel == model && model != null &&
                onlineVideoWindowTarget == windowTarget && onlineVideoResultBudget == resultBudget
            val canRetain = (onlineVideoTimeline == timeline || sameAndroidSession) &&
                resultBudget > 0L && resultBudget >= onlineVideoResultBudget
            onlineVideoTimeline = timeline
            onlineVideoModel = model
            onlineVideoNotBefore = 0L
            onlineVideoCost = 0L
            onlineVideoWindowTarget = windowTarget
            onlineVideoResultBudget = resultBudget
            cancelOnlineVideo(clear = true, retainReusable = canRetain)
        }
        val busy = playbackBusy(snapshot)
        if (!canUseWindow || busy) {
            // Loading the new position retires the producer. A finished, budgeted window can
            // wait for the original to resume without running another reader or inference job.
            val retain = platformKind == PlatformKind.ANDROID && canUseWindow && model != null &&
                snapshot.phase == AnimePlayerPhase.READY && snapshot.isBuffering && !mutableState.value.resolving &&
                (snapshot.preparedVideoWindow?.bytes ?: snapshot.preparedVideoRetainedBytes) in 1L..resultBudget
            if (onlineVideoJob?.isActive == true || snapshot.preparedVideoWindow != null ||
                !retain && snapshot.preparedVideoRetainedBytes > 0L) {
                cancelOnlineVideo(clear = true, retainReusable = retain)
            }
            engine.noteVideoPreparationIssue(when {
                model == null || owner.localMedia != null || !foreground || snapshot.ended ||
                    snapshot.phase == AnimePlayerPhase.ERROR -> null
                (resources.thermalPressure ?: 0) >= 2 -> "设备温度较高，暂缓在线增强准备。"
                resources.memoryPressure == true -> "内存压力较高，暂缓在线增强准备。"
                busy -> "优先恢复当前播放，稍后再准备增强片段。"
                else -> null
            })
            return
        }
        val sourceBudget = minOf(ONLINE_ANIME_SOURCE_BYTES, budgets.state.value.prefetchBytes)
        val width = snapshot.videoWidth
        val height = snapshot.videoHeight
        val position = snapshot.positionMs
        if (platformKind == PlatformKind.ANDROID && model != null && !snapshot.playbackSuppressed &&
            snapshot.preparedVideoWindow == null && snapshot.preparedVideoRetainedBytes in 1L..resultBudget &&
            width != null && width > 0 && height != null && height > 0 && sourceBudget > 0L &&
            windowTarget > 0L && position in 0L until snapshot.durationMs) {
            val end = position + minOf(windowTarget, snapshot.durationMs - position)
            val cached = AnimePreparedVideoRequest(owner.asset, timeline.first, timeline.second,
                position, end, width, height, model, sourceBudget, resultBudget, targetWindowMs = windowTarget)
            if (engine.restorePreparedVideoAt(cached, position)) {
                if (onlineVideoJob?.isActive == true) cancelOnlineVideo(clear = false)
                return
            }
        }
        if (!snapshot.isPlaying || snapshot.playbackSuppressed) {
            cancelOnlineVideo(clear = false)
            return
        }
        val session = animeEnhancementSessionKey(snapshot)
        val policy = enhancementCenter.settings.policy(EnhancementContent.ANIME, session)
            .forAnimePlayback(enhancementCenter.inventory.value)
        if (model == null) {
            engine.noteVideoPreparationIssue(when {
                policy.tier == QualityTier.ORIGINAL || !policy.realtimeEnhancementEnabled -> null
                PreparationMode.SMART !in policy.preparation -> "在线预处理未开启。"
                configuration.realtimeFrames != null -> "当前使用实时补帧；这条处理路径暂不同时准备在线增强窗口。"
                configuration.videoEnhancement == AnimeVideoEnhancementMode.MODEL -> "当前使用实时模型增强；在线窗口准备暂缓。"
                policy.modelId != null -> "所选模型当前走实时或离线路径，不能生成在线预处理窗口。"
                else -> "尚无兼容的在线预处理模型；实时增强按当前设置继续。"
            })
            return
        }
        if (stableFor < 2_000L || onlineVideoJob?.isActive == true) return
        if (resultBudget <= 0L) {
            engine.noteVideoPreparationIssue("共享缓存额度为零，可在体验策略 → 缓存中调整；原视频继续播放。")
            return
        }
        if (snapshot.durationMs <= 0L || snapshot.hasVideoTracks == false ||
            owner.asset.expiresAt?.let { it - wallTimeMillis() < 30_000L } == true) {
            engine.noteVideoPreparationIssue("当前媒体时长、视频轨或地址有效期不足以准备增强窗口。")
            return
        }
        val path = owner.asset.url.substringBefore('?')
        val supportedMedia = owner.asset.mimeType == "video/mp4" || owner.asset.mimeType?.contains("mpegurl", true) == true ||
            path.endsWith(".mp4", true) || path.endsWith(".m3u8", true)
        if (!supportedMedia) {
            engine.noteVideoPreparationIssue("当前片源格式未接通在线预处理，原视频继续播放。")
            return
        }
        if (width == null || height == null) return
        val pixels = width.toLong() * height * model.nativeScale * model.nativeScale
        val pixelLimit = if (platformKind == PlatformKind.ANDROID) 2_200_000L else 8_847_360L
        val durationRange = if (platformKind == PlatformKind.ANDROID) 5_000L..15_000L else 1_000L..30_000L
        if (pixels !in 1L..pixelLimit || snapshot.sourceFps?.let { it > 60.0 } == true || windowTarget !in durationRange) {
            engine.noteVideoPreparationIssue(when {
                pixels !in 1L..pixelLimit -> "${width}×${height} 放大 ${model.nativeScale} 倍后的输出超过当前在线处理容量；可降低倍率，或使用实时／离线增强。"
                windowTarget !in durationRange -> "当前内核在线片段支持 ${durationRange.first / 1000}–${durationRange.last / 1000} 秒；已保留所设时长。"
                else -> "当前在线预处理支持不超过 60 fps 的源视频。"
            })
            return
        }
        val now = monotonicTimeMillis()
        val existing = snapshot.preparedVideoWindow
        if (existing != null && position >= existing.endMs) {
            engine.discardPreparedVideo(retainReusable = platformKind == PlatformKind.ANDROID)
        }
        // Android has one completed frame window. Keep its final frames available until played.
        val replaceAheadMs = if (platformKind == PlatformKind.ANDROID) 0L else 2_000L
        if (now < onlineVideoNotBefore || existing != null && existing.endMs - position > replaceAheadMs) return
        val lead = (onlineVideoCost * snapshot.speed.toDouble() + 5_000).toLong().coerceAtLeast(5_000L)
        val duration = windowTarget
        val start = snapshot.positionMs + lead
        val end = minOf(start + duration, snapshot.durationMs)
        if (end - start < durationRange.first) return
        if (sourceBudget < 1024L * 1024) {
            engine.noteVideoPreparationIssue("共享原片预读预算不足，暂缓增强窗口准备。")
            return
        }
        val request = AnimePreparedVideoRequest(owner.asset, timeline.first, timeline.second, start, end, width, height, model,
            sourceBudget, resultBudget, targetWindowMs = windowTarget)
        val release = budgets.tryAcquireEnhancement(priority = 1, estimatedBytes = 160L * 1024 * 1024,
            sharedRealtimeOwner = "anime-player") ?: run {
            engine.noteVideoPreparationIssue("等待增强处理资源，当前原视频继续播放。")
            return
        }
        engine.noteVideoPreparationIssue(null)
        onlineVideoNotBefore = now + 5_000L
        val generation = onlineVideoGeneration
        onlineVideoJob = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            fun current() = generation == onlineVideoGeneration && active === owner && onlineVideoTimeline == timeline && onlineVideoModel == model &&
                onlineVideoWindowTarget == windowTarget && onlineVideoResultBudget == resultBudget &&
                engine.state.value.sessionGeneration == timeline.first &&
                engine.state.value.timelineGeneration == timeline.second
            var finished = false
            try {
                finished = withTimeoutOrNull(if (platformKind == PlatformKind.DESKTOP) 60_000L else 25_000L) {
                    budgets.withPrefetchAdmission(owner.asset.sourceId, sourceBudget, { false }) {
                        current() && !playbackBusy() && engine.prepareVideoWindow(request)
                    }
                }?.also { prepared -> if (!prepared && current() && engine.state.value.preparedVideoIssue == null)
                    engine.noteVideoPreparationIssue("这段增强尚未准备好，当前播放继续使用可用画面。") }
                    ?: false.also { if (current())
                        engine.noteVideoPreparationIssue("在线增强准备超时，稍后按实际耗时调整提前量。") }
            } catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { if (current() && engine.state.value.preparedVideoIssue == null)
                engine.noteVideoPreparationIssue("在线增强暂未完成，原视频继续播放。") }
            finally {
                release()
                if (current()) {
                    onlineVideoCost = monotonicTimeMillis() - now
                    onlineVideoNotBefore = monotonicTimeMillis() + if (finished) 1_000L else 10_000L
                }
            }
        }
    }

    private fun observeEnhancement(snapshot: AnimePlayerState) {
        val center = enhancementCenter
        val hasSession = snapshot.assetKey != null && snapshot.phase !in setOf(AnimePlayerPhase.IDLE, AnimePlayerPhase.RELEASED)
        center.resources.setRealtimeEnhancement("anime-player", hasSession && snapshot.isPlaying &&
            !snapshot.playbackSuppressed && (foreground || snapshot.inPictureInPicture) && snapshot.hasVideoTracks != false)
        val key = if (hasSession) animeEnhancementSessionKey(snapshot) else null
        if (observedEnhancementSession != key) {
            observedEnhancementSession?.let(center::endSession)
            observedEnhancementSession = key
            observedEnhancementTimeline = snapshot.timelineGeneration
            reducedAutoEnhancementSession = null
        } else if (observedEnhancementTimeline != snapshot.timelineGeneration && key != null) {
            center.scheduler.cancelSession(key)
            center.telemetry.endSession(key)
            observedEnhancementTimeline = snapshot.timelineGeneration
        }
        if (key == null) return
        val policy = center.settings.policy(EnhancementContent.ANIME, key).forAnimePlayback(center.inventory.value)
        val selection = selectRealtimeEnhancement(policy, center.resources.usage.value.resources, snapshot.pictureRate(policy),
            center.telemetry.state.value.sessions[key]?.gpuP95Millis, preferredRealtimeModel(policy, snapshot),
            retainLightMode = reducedAutoEnhancementSession == key)
        val adjustment = snapshot.enhancementProtection?.description ?: selection.reason?.takeIf {
            selection.protection == null && !snapshot.preEnhanced
        }
        val effect = snapshot.videoEnhancement
        val observation = effect.observation
        val preparedWindow = snapshot.preparedVideoWindow
        val flowing = snapshot.isPlaying && !snapshot.playbackSuppressed &&
            snapshot.hasVideoTracks != false && snapshot.firstFrameRendered != false
        val now = monotonicTimeMillis()
        val usingPrepared = flowing && preparedWindow != null && preparedWindow.framesUsed > 0 &&
            now - preparedWindow.lastUsedAt in 0L..1_000L
        val processingPicture = flowing && effect.phase == AnimeVideoEnhancementPhase.ACTIVE &&
            observation?.recentlySubmitting == true && observation.lastSubmittedAtMillis?.let {
                now - it in 0L until ANIME_ENHANCED_FRAME_FRESH_MS
            } == true
        val model = if (usingPrepared) preparedWindow?.modelName else if (snapshot.preEnhanced) "离线增强版本"
        else effect.modelName ?: when (effect.mode) {
            dev.mangaflow.anime.player.AnimeVideoEnhancementMode.OFF -> null
            dev.mangaflow.anime.player.AnimeVideoEnhancementMode.FAST -> "Anime4K S/S"
            dev.mangaflow.anime.player.AnimeVideoEnhancementMode.QUALITY -> "Anime4K M/M"
            dev.mangaflow.anime.player.AnimeVideoEnhancementMode.MODEL -> effect.modelName
        }
        center.telemetry.recordVideo(key, model, snapshot.sourceFps,
            policy.requestedTargetFps(snapshot.sourceFps),
            if (usingPrepared) preparedWindow?.outputWidth else if (snapshot.preEnhanced) snapshot.videoWidth else effect.outputWidth,
            if (usingPrepared) preparedWindow?.outputHeight else if (snapshot.preEnhanced) snapshot.videoHeight else effect.outputHeight,
            observation?.submittedFrames, observation?.submitThreadCpuNanos,
            presentedFps = snapshot.presentedFps, presentedFrames = snapshot.presentedFrames,
            droppedFrames = snapshot.droppedFrames,
            preparedSeconds = preparedWindow?.let { (it.endMs - maxOf(snapshot.positionMs, it.startMs)).coerceAtLeast(0L) / 1000.0 },
            reason = when {
                usingPrepared -> "正在复用同一原始帧的预处理结果"
                snapshot.preEnhanced -> "正在使用已完成并校验的增强版本"
                effect.phase == AnimeVideoEnhancementPhase.FAILED || effect.phase == AnimeVideoEnhancementPhase.UNAVAILABLE ->
                    effect.detail ?: adjustment
                snapshot.enhancementProtection != null -> snapshot.enhancementProtection.description
                processingPicture -> effect.detail ?: "实时增强正在处理当前画面"
                effect.detail != null -> effect.detail
                preparedWindow != null -> "预处理帧已缓存，按原视频时间与画面匹配"
                snapshot.preparedVideoIssue != null -> "本次在线预处理未完成 · ${snapshot.preparedVideoIssue}"
                else -> adjustment
            },
            gpuSampleSequence = observation?.gpuSampleSequence, gpuExecutionNanos = observation?.gpuExecutionNanos,
            gpuSubmittedAtNanos = observation?.gpuSubmittedAtNanos,
            gpuCompletionObservedAtNanos = observation?.gpuCompletionObservedAtNanos,
            presentedAtNanos = observation?.presentedAtNanos)
        adjustment?.let { center.telemetry.noteAdjustment(key, EnhancementContent.ANIME, it) }
        // GPU samples arrive independently of settings/resource changes. Apply a one-way
        // AUTO reduction to this session only, without waiting for the next user action.
        if (platformKind == PlatformKind.ANDROID && processingPicture && !snapshot.preEnhanced &&
            effect.mode == AnimeVideoEnhancementMode.QUALITY && reducedAutoEnhancementSession != key &&
            selection.protection == AnimeEnhancementProtectionCause.GPU_BUDGET &&
            active?.let { belongsTo(it, snapshot) } == true) {
            playerInstance?.configure(playerOptions(mutableState.value.settings))
        }
    }

    fun setSleepTimer(minutes: Int?, atEpisodeEnd: Boolean = false) {
        if (minutes != null && minutes <= 0) { notice("睡眠计时需要大于零的分钟数。"); return }
        sleepJob?.cancel()
        val deadline = minutes?.let { wallTimeMillis() + it * 60_000L }
        mutableState.update { it.copy(sleepDeadlineMs = deadline, sleepAtEpisodeEnd = atEpisodeEnd && deadline == null) }
        if (atEpisodeEnd && deadline == null) clearPreparation()
        if (deadline != null) sleepJob = scope.launch {
            delay((deadline - wallTimeMillis()).coerceAtLeast(0))
            if (mutableState.value.sleepDeadlineMs == deadline) {
                cancelPlaybackResolution()
                clearPreparation()
                playerInstance?.pause()
                flushPlayback()
                mutableState.update { it.copy(sleepDeadlineMs = null, sleepAtEpisodeEnd = false) }
                notice("已到睡眠时间，播放已暂停。")
            }
        }
    }

    internal fun canOfferCurrentDownload(screen: AnimeScreenState, playback: AnimePlayerState) =
        currentDownloadShortcutOwner(screen, playback) != null

    private fun currentDownloadShortcutOwner(screen: AnimeScreenState, playback: AnimePlayerState): ActivePlayback? {
        val owner = active ?: return null
        if (owner.localMedia != null || screen.resolving || screen.playbackTarget != null ||
            screen.selectedEpisodeId != owner.episode.id ||
            (playback.phase != AnimePlayerPhase.READY && playback.phase != AnimePlayerPhase.ENDED) ||
            !belongsTo(owner, playback) || isRetiredAnimeSource(owner.asset.sourceId)) return null
        val asset = owner.asset
        val drive = asset.driveFile
        // Transcoded cloud playback saves the authorized original, not the in-player stream.
        if (drive != null && asset.driveTranscoded) return owner.takeIf { cloud?.account(drive.accountId) != null }
        val input = if (drive == null || asset.subtitles.isEmpty()) asset else asset.copy(subtitles = emptyList())
        return try {
            checkAnimeDownloadInput(input)
            owner
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    internal val offlineDownloadInventory get() = enhancementCenter.inventory

    internal fun currentEpisodeDownloadTarget(shown: AnimePlayerState): AnimeEpisodeDownloadTarget? {
        val now = playerInstance?.state?.value ?: return null
        val assetKey = now.assetKey ?: return null
        if (now.sessionGeneration != shown.sessionGeneration || now.episodeId != shown.episodeId ||
            assetKey != shown.assetKey) return null
        val owner = currentDownloadShortcutOwner(state.value, now) ?: return null
        return AnimeEpisodeDownloadTarget(owner.detail.subject.title, owner.episode, owner.option.sourceName,
            now.sessionGeneration, assetKey, canTryOfflineEnhancement(owner.asset), canTryOfflineFrames(owner.asset, now))
    }

    private fun canTryOfflineEnhancement(asset: AnimePlaybackAsset): Boolean {
        if (platformKind != PlatformKind.ANDROID) return true
        val file = asset.driveFile
        // A transcoded stream does not speak for the raw drive file. Never probe a server for this preview.
        val mime = if (asset.driveTranscoded) file?.mime else asset.mimeType ?: file?.mime
        return mayBeSingleMp4ForOfflineEnhancement(mime, file?.name ?: asset.url)
    }

    private fun canTryOfflineFrames(asset: AnimePlaybackAsset, playback: AnimePlayerState): Boolean {
        // Android publishes the source decoder size. A transcode cannot attest the original's size.
        if (platformKind != PlatformKind.ANDROID || asset.driveTranscoded) return true
        val width = playback.videoWidth ?: return true
        val height = playback.videoHeight ?: return true
        return width.toLong() * height <= 1_280L * 720L
    }

    private data class EpisodeDownloadRegistrationKey(
        val subjectId: String, val episodeId: String, val nativeEpisode: String, val original: String,
    )
    private class EpisodeDownloadRegistration(val mutex: Mutex = Mutex(), var users: Int = 0)
    // Player settings and this controller scope operate on Main. Remove each entry as soon as its last request finishes.
    private val episodeDownloadRegistrations = mutableMapOf<EpisodeDownloadRegistrationKey, EpisodeDownloadRegistration>()

    private fun downloadRegistrationKey(owner: ActivePlayback): EpisodeDownloadRegistrationKey {
        val file = owner.asset.driveFile
        // A drive transcode and raw playback of that same version both request the same authorized original.
        return EpisodeDownloadRegistrationKey(owner.detail.subject.id, owner.episode.id,
            file?.key ?: owner.asset.sourceEpisodeId, file?.let { "drive:${it.key}" } ?: owner.asset.playbackIdentity())
    }

    internal fun downloadEpisodeWithChoice(
        target: AnimeEpisodeDownloadTarget, choice: AnimeEpisodeDownloadChoice,
        onResult: (Result<AnimeDownloadEnqueueResult>) -> Unit,
    ) {
        val current = playerInstance?.state?.value
        val owner = current?.takeIf(target::matches)?.let { currentDownloadShortcutOwner(state.value, it) }
        if (owner == null) {
            onResult(Result.failure(IllegalStateException("播放内容或下载条件已变化，请重新选择要下载的剧集。")))
            return
        }
        val action = when (choice) {
            AnimeEpisodeDownloadChoice.FollowDefaults -> null
            AnimeEpisodeDownloadChoice.OriginalOnly -> AnimeDownloadPostAction.OriginalOnly
            is AnimeEpisodeDownloadChoice.Enhance -> {
                val policy = offlineDownloadInventory.value.animeOfflineDownloadChoices(
                    canTryOfflineEnhancement(owner.asset), canTryOfflineFrames(owner.asset, checkNotNull(current)))
                    .policy(choice)
                if (policy == null) {
                    onResult(Result.failure(IllegalStateException("所选离线模型或媒体已变化，请重新选择。")))
                    return
                }
                captureAnimeDownloadEnhancement(policy)
            }
        }
        // Order the short registration/resolve step for this original, not unrelated media transfers.
        // An already completed prior registration is still immutable and reports AlreadySaved.
        val key = downloadRegistrationKey(owner)
        val registration = episodeDownloadRegistrations.getOrPut(key) { EpisodeDownloadRegistration() }
        registration.users++
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            val result = try {
                registration.mutex.withLock {
                    currentCoroutineContext().ensureActive()
                    library.awaitReady()
                    Result.success(saveEpisodeDownload(owner, action))
                }
            } catch (cancel: CancellationException) { throw cancel }
            catch (failure: Exception) { Result.failure(failure) }
            finally {
                registration.users--
                if (registration.users == 0) episodeDownloadRegistrations.remove(key)
            }
            onResult(result)
        }
    }

    fun downloadCurrent() {
        val owner = active ?: run { notice("请先打开要保存的剧集。"); return }
        if (owner.localMedia != null) { notice("当前播放来自已保存的离线剧集。"); return }
        enqueueCurrentDownload(owner)
    }

    private fun enqueueCurrentDownload(owner: ActivePlayback) {
        mutate {
            notice(when (saveEpisodeDownload(owner, null)) {
                is AnimeDownloadEnqueueResult.Queued -> "已加入离线下载，可在下载列表查看进度。"
                is AnimeDownloadEnqueueResult.AlreadySaved -> "本集已有离线原片，未重复下载。"
            })
        }
    }

    private suspend fun saveEpisodeDownload(owner: ActivePlayback, action: AnimeDownloadPostAction?): AnimeDownloadEnqueueResult {
        enhancements // Observe new completed originals and the explicit durable choices.
        downloads.setPlaybackBusy(playbackBusy())
        val file = owner.asset.driveFile
        val input = when {
            owner.quarkFile != null -> owner.asset.copy(driveFile = owner.quarkFile)
            file == null -> owner.asset
            owner.asset.driveTranscoded -> {
                val item = MediaAsset(file, owner.episode.id, Confidence.HIGH, MediaQuality(), owner.asset.driveSubtitles)
                requireNotNull(cloud).resolve(owner.detail, owner.episode, item, download = true).asset
            }
            else -> owner.asset.copy(subtitles = emptyList())
        }
        return downloads.enqueueWithReceipt(owner.detail.subject, owner.episode, input, owner.option.sourceName, action)
    }

    fun pauseDownload(id: String) = mutate { downloads.pause(id) }
    fun resumeDownload(id: String) = mutate { downloads.resume(id) }
    fun removeDownload(id: String) = requestDownloadRemoval(id, null)

    private fun requestDownloadRemoval(id: String, expected: AnimeDownloadEntry?) = mutate {
        if (active?.localMedia?.downloadId == id || id in downloads.protectedPlayback.value) {
            notice("本集正在播放或打开，请先关闭播放器再移除下载。")
        } else downloads.remove(id, expected)
    }

    // A stable media ID can outlive several attempts. Preserve the displayed owner
    // through library startup and the store's asynchronous command queue.
    internal fun pauseShownDownload(row: AnimeDownloadEntry) = mutate { downloads.pause(row.id, row) }
    internal fun pauseShownDownloads(rows: List<AnimeDownloadEntry>) = mutate { downloads.pauseShown(rows) }
    internal fun resumeShownDownloads(rows: List<AnimeDownloadEntry>) = mutate { downloads.resumeShown(rows) }
    internal fun removeShownDownload(row: AnimeDownloadEntry) = requestDownloadRemoval(row.id, row)

    internal fun enhanceShownDownloads(rows: List<AnimeDownloadEntry>) {
        val policy = enhancementCenter.settings.policy(EnhancementContent.ANIME)
        for (row in rows) {
            val generation = row.completedGeneration ?: continue
            if (row.status == AnimeDownloadStatus.COMPLETED) enhancements.enqueueManual(row.id, generation, policy)
        }
    }

    internal val localVideos = AnimeLocalVideos(context, scope)
    internal var playingLocalQueue: LocalAnimeQueue? = null
        private set
    internal val localVideoVisit: LocalVideoVisit get() {
        // Composing the loading surface may lazily create an idle player. Only a live owner matters.
        val playback = active?.let { playerInstance?.state?.value }
        return LocalVideoVisit(relatedSourceVisit, resolveGeneration, playback?.sessionGeneration, playback?.timelineGeneration)
    }
    private class SelectedVideo(val queue: LocalAnimeQueue, val episode: AnimeEpisode, val fromStart: Boolean,
        val visit: LocalVideoVisit)

    /** A launch argument and the in-app document picker share the same probe and lease. */
    internal suspend fun playLocalVideo(path: String) {
        val visit = localVideoVisit
        val previous = localVideos.queue.value
        try {
            val selection = localVideos.scan(listOf(path), folder = false).queue
            localVideos.initialize()
            if (visit != localVideoVisit || !localVideos.replace(previous, selection)) return
            playSelectedVideo(selection, selection.detail.episodes.single(), visit)
        } catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) { notice("本机视频未能打开，请检查读取权限或视频格式。") }
    }

    internal fun playSelectedVideo(queue: LocalAnimeQueue, episode: AnimeEpisode,
        visit: LocalVideoVisit, fromStart: Boolean = false) {
        if (visit != localVideoVisit || queue !== localVideos.queue.value ||
            queue.detail.episodesById[episode.id] != episode) {
            notice("本机播放列表已变化，请重新选择。")
            return
        }
        val key = queue.file(episode.id)?.key ?: return
        val current = active
        if (current != null && current.asset.sourceId == LOCAL_VIDEO_SOURCE && playingLocalQueue === queue &&
            current.episode.id == episode.id && playerInstance?.state?.value?.phase == AnimePlayerPhase.READY) {
            restoreFullPlayback()
            if (fromStart) {
                player.seekTo(0L)
                localVideos.save(key, 0L)
            }
            player.play()
            return
        }
        openDownload(key, fallback = null, useOriginal = true,
            selectedVideo = SelectedVideo(queue, episode, fromStart, visit))
    }

    internal fun playAdjacentLocalVideo(episode: AnimeEpisode, visit: Pair<Long, Long>) {
        val current = active ?: return
        val queue = playingLocalQueue ?: return
        val screen = mutableState.value
        if (visit != relatedSourceVisit || queue !== localVideos.queue.value || current.detail.subject.id != queue.detail.subject.id ||
            screen.detail?.subject?.id != current.detail.subject.id ||
            screen.resolving || current.episode.id == episode.id || queue.detail.episodesById[episode.id] != episode) return
        val key = queue.file(episode.id)?.key ?: return
        openDownload(key, fallback = null, useOriginal = true, fromEpisode = current,
            selectedVideo = SelectedVideo(queue, episode, false, localVideoVisit))
    }

    fun playDownload(id: String) {
        restoreFullPlayback()
        openDownload(id, fallback = null)
    }
    fun playOriginalDownload(id: String) {
        restoreFullPlayback()
        openDownload(id, fallback = null, useOriginal = true)
    }
    fun playEnhancedDownload(id: String, versionId: String) {
        restoreFullPlayback()
        openDownload(id, fallback = null, versionId = versionId)
    }
    internal fun playShownDownload(id: String, completedGeneration: String, versionId: String?, originalOnly: Boolean) {
        openDownload(id, fallback = null, versionId = versionId, useOriginal = originalOnly,
            expectedOriginal = completedGeneration)
    }

    fun enhanceDownload(id: String) { enhancements.enqueue(id) }

    /** This recipe is for one saved original only; do not write playback or work preferences. */
    internal fun enhanceDownloadWithChoice(id: String, completedGeneration: String,
        choice: AnimeEpisodeDownloadChoice.Enhance): String? {
        val original = downloads.state.value.entries.firstOrNull { it.id == id &&
            it.completedGeneration == completedGeneration &&
            it.status == AnimeDownloadStatus.COMPLETED }
            ?: return "原下载已变化，请重新选择增强"
        // The saved file's actual format and dimensions are checked by the offline worker.
        val policy = offlineDownloadInventory.value.animeOfflineDownloadChoices(true, true).policy(choice)
            ?: return "离线模型或增强设置已变化，请重新选择"
        enhancements.enqueueManual(original.id, completedGeneration, policy)
        return null
    }

    private fun openDownload(id: String, fallback: AnimeLibraryEntry?, versionId: String? = null, useOriginal: Boolean = false,
        continuation: PlaybackReceipt? = null,
        expectedOriginal: String? = continuation?.playback?.offlineSeries?.original?.completedGeneration,
        fromEpisode: ActivePlayback? = null, following: OfflineContinuation? = null,
        selectedVideo: SelectedVideo? = null) {
        val openingLibrary = library.state.value
        val epoch = openingLibrary.restoreEpoch
        val openingTimeline = fromEpisode?.let { playerInstance?.state?.value?.timelineGeneration }
        fun stillSwitchingEpisode(): Boolean {
            if (fromEpisode == null) return true
            val snapshot = playerInstance?.state?.value ?: return false
            return active === fromEpisode && belongsTo(fromEpisode, snapshot) &&
                snapshot.timelineGeneration == openingTimeline && fromEpisode.libraryEpoch == library.state.value.restoreEpoch
        }
        fun currentRecord(): Boolean {
            if (selectedVideo != null) {
                val now = localVideoVisit
                return localVideos.queue.value === selectedVideo.queue &&
                    (fromEpisode == null || playingLocalQueue === selectedVideo.queue) &&
                    now.request == selectedVideo.visit.request + 1 && selectedVideo.visit.detailVisit == now.detailVisit &&
                    selectedVideo.visit.session == now.session && selectedVideo.visit.timeline == now.timeline &&
                    selectedVideo.queue.file(selectedVideo.episode.id)?.key == id
            }
            if (epoch != libraryRestoreEpoch) return false
            if (following != null) return offlineContinuation(following.next.subject.id, following.previous,
                downloads.state.value.entries) == following
            return fallback == null || fallback.resume?.let {
                historyChoiceCurrent(fallback.subject.id, it, epoch) &&
                    historyDownloadGeneration(fallback.subject.id, it) == expectedOriginal
            } == true
        }
        cancelPlaybackResolution()
        clearPreparation()
        val request = resolveGeneration
        if (downloadsOwner.isInitialized() || selectedVideo == null)
            downloads.protectPlayback(active?.localMedia?.downloadId, id.takeIf { selectedVideo == null })
        mutableState.update { it.copy(resolving = true, sourceError = null) }
        resolveJob = scope.launch {
            try {
                if (selectedVideo == null) library.awaitLoaded()
                check(currentRecord()) { "观看记录已变化，请重新选择。" }
                val openedFile = selectedVideo?.let { selection ->
                    val chosen = selection.queue.playback(selection.episode)
                    // Do not release the current player until the exact next file is readable.
                    // The native opener rechecks the same stamp on its retained handle.
                    withContext(Dispatchers.IO) { chosen.localMedia.acquire(chosen.asset).close() }
                    chosen
                }
                val original = openedFile ?: downloads.playback(id)
                check(expectedOriginal == null || original.localMedia.matchesManualOriginal(expectedOriginal)) {
                    "离线文件已变化，请重新选择剧集。"
                }
                val continuationSession = continuation?.playback?.let { "anime:${it.asset.id}:${it.playerGeneration}" }
                val viewingPolicy = if (continuationSession == null)
                    enhancementCenter.settings.policyForWork(EnhancementContent.ANIME, original.subject.id, "")
                else enhancementCenter.settings.policy(EnhancementContent.ANIME, continuationSession)
                val offline = if (useOriginal || openedFile != null) original else try { enhancements.playback(original, versionId, viewingPolicy) }
                    catch (cancel: CancellationException) { throw cancel }
                    catch (_: Exception) { original }
                check(fallback == null || offline.subject.id == fallback.subject.id &&
                    offline.episode.id == fallback.resume?.episodeId && offline.asset.id == fallback.resume?.assetId) {
                    "离线内容与续看记录不一致。"
                }
                if (request != resolveGeneration || continuation != null && active !== continuation.playback) return@launch
                if (continuation != null) {
                    val latestPolicy = enhancementCenter.settings.policy(EnhancementContent.ANIME, continuationSession)
                    if (!sameViewingEffects(viewingPolicy, latestPolicy)) {
                        openDownload(id, fallback = null, continuation = continuation)
                        return@launch
                    }
                    if (continuation.playback.localMedia?.enhancedVersion == false && !offline.localMedia.enhancedVersion) {
                        // Both choices use the exact original; a live-effect edit needs no reopen.
                        playerInstance?.configure(playerOptions(mutableState.value.settings))
                        mutableState.update { it.copy(resolving = false, sourceError = null) }
                        return@launch
                    }
                }
                val cached = selectedVideo?.queue?.detail ?: continuation?.playback?.detail ?: fromEpisode?.takeIf {
                    it.offlineSeries?.filesOnly == false
                }?.detail ?: try { metadata.cachedDetail(offline.subject) }
                    catch (cancel: CancellationException) { throw cancel }
                    catch (_: Exception) { null }
                if (request != resolveGeneration || continuation != null && active !== continuation.playback) return@launch
                if (!stillSwitchingEpisode()) {
                    mutableState.update { it.copy(resolving = false) }
                    return@launch
                }
                // Enhancement lookup and metadata can suspend independently of the original lease.
                val rows = if (openedFile != null) emptyList() else downloads.state.value.entries
                val saved = if (openedFile != null) null else checkNotNull(rows.singleOrNull { row ->
                    row.id == id && row.status == AnimeDownloadStatus.COMPLETED && row.represents(offline.episode) &&
                        row.subject.id == offline.subject.id && row.assetId == original.asset.id &&
                        row.completedGeneration?.let(original.localMedia::matchesManualOriginal) == true
                }) { "离线文件已变化，请重新选择剧集。" }
                check(currentRecord()) { "观看记录已变化，请重新选择。" }
                if (openedFile == null) {
                    val current = library.state.value
                    val work = offline.subject.id
                    val episode = offline.episode.id
                    check(current.restoreEpoch == epoch &&
                        current.handoffVersion(work, episode) == openingLibrary.handoffVersion(work, episode)) {
                        "本集的接力记录已变化，原进度已保留。请重新选集。"
                    }
                }
                val catalogue = cached?.takeIf { it.subject.id == offline.subject.id &&
                    it.episodes.singleOrNull { episode -> episode.id == offline.episode.id }?.let { episode ->
                        saved?.represents(episode) ?: (episode.subjectId == offline.subject.id)
                    } == true }
                val series = saved?.let { AnimeOfflineSeries(it, catalogue == null ||
                    continuation?.playback?.offlineSeries?.filesOnly == true) }
                val detail = catalogue ?: AnimeDetail(offline.subject, series?.localEpisodes(rows) ?: listOf(offline.episode))
                ++detailGeneration
                cancelSourceAggregation()
                ++searchGeneration
                ++previewGeneration
                detailJob?.cancel(); cancelDetailScores(); boundCatalogJob?.cancel(); cancelDetailRelated(); previewJob?.cancel()
                cancelDetailInformation()
                relatedSourceSnapshots.clear()
                relatedEvidence.clear()
                nativeMetadataJob?.cancel()
                cancelNativeMetadataResolution()
                nativeDiscussionOwner = null
                sourceSearchJobs.values.forEach { it.cancel() }
                sourceSearchJobs.clear()
                cancelPendingResume()
                val catalog = AnimeSourceTitle(offline.asset.sourceId, id, offline.subject.title, "",
                    offline.subject.coverUrl, offline.subject.year)
                val native = AnimeSourceEpisode(offline.asset.sourceEpisodeId, offline.episode.title, "",
                    offline.episode.number, offline.episode.kind, edition = offline.asset.edition)
                val option = AnimeEpisodeOption(offline.asset.sourceId, if (openedFile != null) "本机视频" else "离线",
                    catalog, native, confirmed = true)
                val previous = if (selectedVideo == null) library.progressFor(offline.subject.id, offline.episode.id) else null
                val continuingSnapshot = if (continuation != null) playerInstance?.state?.value
                    ?.takeIf { belongsTo(continuation.playback, it) } else null
                val position = if (selectedVideo != null) {
                    val playing = active?.takeIf { it.asset.sourceId == LOCAL_VIDEO_SOURCE && it.localMedia?.downloadId == id }
                    val live = playing?.let { owner -> playerInstance?.state?.value?.takeIf {
                        belongsTo(owner, it) && it.phase == AnimePlayerPhase.READY && hasPlaybackOutput(it) && !it.isBuffering
                    } }
                    if (selectedVideo.fromStart) 0L else live?.positionMs ?: localVideos.positions.value[id]?.coerceAtLeast(0L) ?: 0L
                } else continuingSnapshot?.positionMs ?: continuation?.positionMs
                    ?: previous?.takeIf { !it.completed && it.assetId == offline.asset.id &&
                        it.sourceId == offline.asset.sourceId && (it.localDownloadId == null || it.localDownloadId == id)
                    }?.positionMs ?: 0L
                discussion.open(null)
                playingLocalQueue = selectedVideo?.queue
                // A history selection can replace a different minimized player. Lift the new
                // view only after both the selected checkpoint and original file still match.
                if (selectedVideo != null || fallback != null || following != null) restoreFullPlayback()
                mutableState.update { it.copy(detail = detail, detailLoading = false, detailError = null,
                    detailInformationLoading = false,
                    episodeProgress = refreshCatalogueLegacyOffsets(it, detail), detailFirstConfirmedLineMs = null,
                    nativeMetadataSearch = null, nativeMetadataError = null,
                    detailScores = emptyList(), detailScoreChecks = emptyMap(),
                    groupSourceCandidates = emptyList(), associationChoices = emptyMap(),
                    detailFromCache = selectedVideo == null && catalogue != null && series?.filesOnly != true, related = AnimeRelatedState(),
                    sourceSearchTerm = "", sourceResults = emptyList(),
                    sourceCatalogs = emptyList(), sourceBindings = emptyList(), sourceCatalogErrors = emptyMap(),
                    episodeOptions = emptyMap(), previewCatalog = null, previewLoading = false,
                    preferredSourceId = null, sourceGroups = emptyMap()) }
                startPlayback(PendingPlayback(detail, offline.episode, option, offline.asset, position, request,
                    playWhenReady = continuingSnapshot?.playWhenReady ?: continuation?.playWhenReady ?: true,
                    localMedia = offline.localMedia, offlineSeries = series,
                    readPosition = if (openedFile == null) openingLibrary.positionRead(offline.episode) else null,
                    useSourceStart = continuation == null && previous?.completed != true),
                    rememberPrevious = continuation == null,
                    inheritEnhancementSession = continuationSession,
                    explicitEnhancementPolicy = if (versionId != null && offline.localMedia.enhancedVersion)
                        enhancements.state.value.entries.firstOrNull { it.id == versionId }?.policy() else null,
                    expectedViewingPolicy = viewingPolicy.takeIf { continuation != null },
                    explicitOriginalFallback = versionId != null && !offline.localMedia.enhancedVersion)
            } catch (failure: Exception) {
                currentCoroutineContext().ensureActive()
                if (request == resolveGeneration) {
                    if (failure is CancellationException) {
                        mutableState.update { it.copy(resolving = false) }
                        notice("文件读取中断，请重新选择。")
                    } else if (selectedVideo != null) {
                        mutableState.update { it.copy(resolving = false) }
                        notice(if (currentRecord()) "本机视频已变化或读取授权失效，请在本机视频中重新选择。"
                            else "列表或播放位置已变化，已保留当前播放。")
                    } else if (fallback != null) {
                        // Losing a lease is never permission to start a different stream.
                        if (fallback.resume?.let { historyChoiceCurrent(fallback.subject.id, it, epoch) } == true) {
                            openDetail(fallback.subject, null)
                            notice("离线文件已变化或不可用，请核对下载或重新选集。")
                        } else {
                            mutableState.update { it.copy(resolving = false) }
                            notice("观看记录已变化，请重新选择。")
                        }
                    } else {
                        if (continuation != null && active === continuation.playback) playerInstance?.pause()
                        if (expectedOriginal != null) notice(failure.message ?: "离线文件已变化，请重新选择剧集。")
                        mutableState.update { it.copy(resolving = false,
                            sourceError = if (continuation != null) "未能切换观看效果，已暂停播放。${failure.message ?: "请检查原始下载文件。"}"
                                else failure.message ?: "离线文件未能打开，请检查下载列表。") }
                    }
                }
            } finally {
                if (request == resolveGeneration && downloadsOwner.isInitialized())
                    downloads.protectPlayback(active?.localMedia?.downloadId)
            }
        }
    }

    fun setFollowed(subject: AnimeSubject, followed: Boolean) = mutate {
        library.edit(subject) { it.copy(followed = followed) }
        notice(if (followed) "已加入追番。" else "已取消追番，观看记录仍保留。")
    }

    internal fun editShownLibraryEntry(entry: AnimeLibraryEntry, epoch: Long, followed: Boolean? = null,
        pinned: Boolean? = null, folder: String? = null, status: AnimeWatchStatus? = null) = mutate {
        library.edit(entry.subject, expectedRevision = entry.revision) { current ->
            val stored = library.state.value
            check(stored.restoreEpoch == epoch && current.subject == entry.subject && entry.subject.id in stored.entries) {
                "片单已变化，请重新选择。"
            }
            current.copy(followed = followed ?: current.followed, pinned = pinned ?: current.pinned,
                folder = folder?.trim() ?: current.folder, status = status ?: current.status)
        }
        if (followed != null) notice(if (followed) "已加入追番。" else "已取消追番，观看记录仍保留。")
        else if (status != null) notice("已更新本机追番状态，观看进度不变。")
    }

    fun setWatchStatus(subjectId: String, status: AnimeWatchStatus) {
        val subject = subject(subjectId) ?: return
        mutate { library.edit(subject) { it.copy(status = status, followed = true) } }
    }

    fun setFolder(subjectId: String, folder: String) {
        val subject = subject(subjectId) ?: return
        mutate { library.edit(subject) { it.copy(folder = folder.trim()) } }
    }

    fun setPinned(subjectId: String, pinned: Boolean) {
        val subject = subject(subjectId) ?: return
        mutate { library.edit(subject) { it.copy(pinned = pinned) } }
    }

    internal val libraryRestoreEpoch: Long get() = library.state.value.restoreEpoch

    /** Captured before the sheet confirmation or undo delay. Check again under the library writer. */
    internal class HistoryRemoval(
        val entry: AnimeLibraryEntry,
        val episode: AnimeWatchProgress?,
        val removeEntry: Boolean,
        val snapshot: AnimeLibraryState,
        val playbackEpoch: Long?,
    ) {
        fun matches(stored: AnimeLibraryState): Boolean {
            val id = entry.subject.id
            if (stored.readUnavailable || snapshot.restoreEpoch != stored.restoreEpoch ||
                stored.clearedHistoryAt[id] != snapshot.clearedHistoryAt[id]) return false
            val current = stored.entries[id] ?: return false
            if (episode != null) {
                val raw = snapshot.progress[episode.episodeId]
                val key = id to episode.episodeId
                return raw == stored.progress[episode.episodeId] && snapshot.clearedEpisodes[key] == stored.clearedEpisodes[key] &&
                    (raw != null || current.resume == episode) &&
                    (current.resume?.episodeId != episode.episodeId || current.resume == entry.resume ||
                        current.resume == raw || current.resume == episode)
            }
            if (current != entry || stored.dismissedResume[id] != snapshot.dismissedResume[id]) return false
            if (removeEntry && (stored.bindingsBySubject[id] != snapshot.bindingsBySubject[id] ||
                stored.confirmedCloudMappings[id] != snapshot.confirmedCloudMappings[id] ||
                stored.trackingTargets != snapshot.trackingTargets)) return false
            if (stored.progress === snapshot.progress && stored.entries === snapshot.entries) return true
            fun AnimeLibraryState.records() = progress.filterValues { it.subjectId == id ||
                it.subjectId.isBlank() && legacyProgressOwners[it.episodeId] == id }
            return stored.records() == snapshot.records()
        }
    }

    internal fun prepareHistoryRemoval(entry: AnimeLibraryEntry, epoch: Long,
        episode: AnimeWatchProgress? = null, removeEntry: Boolean = false): HistoryRemoval? {
        val stored = library.loadedReadableSnapshot()
        val id = entry.subject.id
        val current = stored?.entries?.get(id)
        if (stored == null || epoch != stored.restoreEpoch || current != entry ||
            episode != null && !historyChoiceCurrent(id, episode, epoch)) {
            notice("观看记录已变化，请重新选择。")
            return null
        }
        if (active?.detail?.subject?.id == id && (episode == null || episode.episodeId == active?.episode?.id)) {
            notice("请先结束这集的播放，再移除记录。")
            return null
        }
        return HistoryRemoval(entry, episode, removeEntry, stored, playbackEpochs[id])
    }

    internal fun removeShownHistory(ticket: HistoryRemoval): Job = scope.launch {
        val id = ticket.entry.subject.id
        fun current() = playbackEpochs[id] == ticket.playbackEpoch && ticket.matches(library.state.value) &&
            resumeRequest?.first != id &&
            !(mutableState.value.resolving && mutableState.value.detail?.subject?.id == id)
        try {
            val episode = ticket.episode
            if (episode == null) {
                library.clearWatchHistory(id, ticket.removeEntry, ::current)
                if (ticket.removeEntry && mutableState.value.detail?.subject?.id == id) {
                    mutableState.update { it.copy(sourceCatalogs = emptyList()) }
                    rebuildOptions()
                }
                notice(if (ticket.removeEntry) "已移除这部番的本机记录。" else "观看记录已清除，追番和已看标记保留。")
            } else library.clearEpisodeHistory(id, episode, ::current)
        } catch (cancel: CancellationException) { throw cancel }
        catch (failure: Exception) { notice(failure.message ?: "记录未移除，请重试。") }
    }

    fun clearWatchHistory(subjectId: String, expectedResume: AnimeWatchProgress? = null,
        expectedRevision: Long? = null, expectedRestoreEpoch: Long? = null, expectedVisibleWatchMillis: Long? = null) =
        clearEntryHistory(subjectId, removeEntry = false) {
            val stored = library.state.value
            val entry = stored.entries[subjectId]
            (expectedRestoreEpoch == null || stored.restoreEpoch == expectedRestoreEpoch) &&
                (expectedRevision == null || entry?.revision == expectedRevision) &&
                (expectedVisibleWatchMillis == null || entry?.visibleWatchMillis == expectedVisibleWatchMillis) &&
                (expectedResume == null && expectedRevision == null && expectedRestoreEpoch == null ||
                    entry?.resume == expectedResume)
        }
    fun removeLibraryEntry(subjectId: String) { clearEntryHistory(subjectId, removeEntry = true) }

    private fun clearEntryHistory(subjectId: String, removeEntry: Boolean, isCurrent: () -> Boolean = { true }): Job? {
        if (!isCurrent()) { notice("观看记录已变化，新的观看记录已保留。"); return null }
        val stored = library.loadedReadableSnapshot() ?: return null
        val entry = stored.entries[subjectId] ?: return null
        val ticket = prepareHistoryRemoval(entry, stored.restoreEpoch, removeEntry = removeEntry) ?: return null
        return removeShownHistory(ticket)
    }

    fun retryAutomaticSources() = sourceOperation("automatic-sources") { sources.extensions.retryAutomaticSources() }
    fun retryAutomaticSource(id: String) = sourceOperation(id) { sources.extensions.retryAutomaticSource(id) }
    fun restoreAutomaticSource(id: String) = sourceOperation(id) { sources.extensions.restoreAutomaticSource(id) }

    fun installSource(id: String) = sourceOperation(id) { sources.extensions.install(id) }
    fun updateSource(id: String) = sourceOperation(id) { sources.extensions.update(id) }
    fun rollbackSource(id: String) = sourceOperation(id) { sources.extensions.rollback(id) }
    fun enableSource(id: String, enabled: Boolean) = sourceOperation(id) { sources.extensions.setEnabled(id, enabled) }
    fun removeSource(id: String, expectedRevision: String?) = sourceOperation(id) {
        sources.extensions.remove(id, expectedRevision)
    }
    fun setSourceOptions(id: String, optionsJson: String) = sourceOperation(id) { sources.extensions.setOptions(id, optionsJson) }

    fun installVideoSources() = sourceOperation("all-video") {
        val failures = sources.extensions.installAllVideo()
        notice(if (failures.isEmpty()) "视频来源已安装，可在来源面板关联番剧。"
            else "来源安装已完成；${failures.size} 个来源失败，可在对应条目重试。")
    }

    private fun sourceOperation(id: String, block: suspend () -> Unit) {
        if (id in mutableState.value.sourceOperationIds || "all-video" in mutableState.value.sourceOperationIds ||
            id == "all-video" && mutableState.value.sourceOperationIds.isNotEmpty()) return
        val epoch = sources.extensions.restoreEpoch
        mutableState.update { it.copy(sourceOperationIds = it.sourceOperationIds + id) }
        scope.launch {
            try {
                sources.extensions.ready.await()
                check(sources.extensions.restoreEpoch == epoch) { "番剧源已恢复，请重新选择来源。" }
                block()
            }
            catch (cancel: CancellationException) { throw cancel }
            catch (failure: Exception) { notice(failure.message ?: "来源操作未完成，原版本已保留。") }
            finally { mutableState.update { it.copy(sourceOperationIds = it.sourceOperationIds - id) } }
        }
    }

    private fun projectRoutes() {
        val settings = routing.state.value
        val ids = sourceHomes.keys + sources.extensions.state.value.map { it.id } + tracking.providerIds
        mutableState.update { it.copy(sourceRoutes = ids.associateWith { id ->
            settings.sourceOverrides[id]?.mode ?: settings.categoryOverrides[dev.mangaflow.net.DownloadCategory.ANIME]
                ?: settings.defaultMode
        }) }
    }

    fun setEpisodeCompleted(episodeId: String, completed: Boolean) {
        val detail = mutableState.value.detail ?: return
        if (detail.episodes.none { it.id == episodeId }) return
        mutate {
            library.edit(detail.subject) { it.copy(completedEpisodeIds =
                if (completed) it.completedEpisodeIds + episodeId else it.completedEpisodeIds - episodeId) }
        }
    }

    internal fun trackingWebsiteConfigured(providerId: String): Boolean = when (providerId) {
        BANGUMI_PROVIDER -> true
        ANILIST_PROVIDER -> MangaTrackingBuildConfig.aniListClientId.trim().matches(Regex("[1-9][0-9]*"))
        else -> false
    }

    internal fun beginTrackingWebsite(providerId: String, registering: Boolean = false, allowSwitch: Boolean = false): MangaTrackingAuthorization? {
        val current = mutableState.value
        if (current.syncing || !current.trackingAccountsLoaded) return null
        val provider = when (providerId) {
            BANGUMI_PROVIDER -> MangaTrackingProvider.BANGUMI
            ANILIST_PROVIDER -> MangaTrackingProvider.ANILIST
            else -> return null
        }
        val authorization = createTrackingWebsiteAuthorization(provider, MangaTrackingBuildConfig.aniListClientId, registering)
        if (authorization == null) {
            notice("当前安装包尚未配置漫流的 AniList 应用 ID，可使用已有访问令牌连接。")
            return null
        }
        synchronized(trackingWebsiteLock) {
            trackingWebsiteAttempt = TrackingWebsiteAttempt(authorization, providerId,
                current.accounts.firstOrNull { it.providerId == providerId }, allowSwitch)
        }
        mutableState.update { it.copy(notice = null) }
        return authorization
    }

    internal fun cancelTrackingWebsite(id: String) = synchronized(trackingWebsiteLock) {
        val attempt = trackingWebsiteAttempt
        if (attempt != null && attempt.authorization.id == id && !attempt.accepted) trackingWebsiteAttempt = null
    }

    internal fun completeTrackingWebsite(id: String, token: String) {
        val attempt = synchronized(trackingWebsiteLock) {
            val current = trackingWebsiteAttempt ?: return@synchronized null
            if (current.authorization.id != id || current.accepted || current.authorization.registering)
                return@synchronized null
            if (!current.authorization.isCurrent()) {
                trackingWebsiteAttempt = null
                notice("本次授权已过期，请重新登录。")
                return@synchronized null
            }
            if (mutableState.value.syncing) {
                trackingWebsiteAttempt = null
                notice("追番操作尚未结束，请稍后重新登录。")
                return@synchronized null
            }
            current.accepted = true
            current
        } ?: return
        verifyTrackingAccount(attempt.providerId, token, attempt.expected, attempt.allowSwitch, attempt)
    }

    private fun beginTrackingTask(provider: String, task: AnimeTrackingTask) {
        mutableState.update { state ->
            val health = state.trackingHealth[provider] ?: AnimeTrackingHealth()
            state.copy(syncing = true, notice = null, trackingProvider = provider, trackingTask = task,
                trackingHealth = state.trackingHealth + (provider to health.copy(message = null)))
        }
    }

    private fun finishTrackingTask() {
        mutableState.update { it.copy(syncing = false, trackingTask = null, trackingProvider = null) }
    }

    private fun trackingNotice(provider: String, message: String, access: AnimeTrackingAccess? = null) {
        mutableState.update { state ->
            val previous = state.trackingHealth[provider] ?: AnimeTrackingHealth()
            val next = previous.copy(access = access ?: previous.access, message = message,
                checkedAt = if (access == AnimeTrackingAccess.CHECKED) wallTimeMillis() else previous.checkedAt)
            state.copy(trackingHealth = state.trackingHealth + (provider to next), notice = message,
                reviews = if (access?.blocksReview != true) state.reviews else state.reviews.map {
                    if (it.providerId == provider) it.copy(needsRecheck = true) else it
                })
        }
    }

    internal fun connectTracking(providerId: String, token: String, expected: AnimeTrackingAccount?, allowSwitch: Boolean) {
        val current = mutableState.value
        if (current.syncing || !current.trackingAccountsLoaded ||
            current.accounts.firstOrNull { it.providerId == providerId } != expected) return
        synchronized(trackingWebsiteLock) { trackingWebsiteAttempt = null }
        verifyTrackingAccount(providerId, token, expected, allowSwitch)
    }

    private fun verifyTrackingAccount(providerId: String, token: String, expected: AnimeTrackingAccount?,
        allowSwitch: Boolean, attempt: TrackingWebsiteAttempt? = null) {
        beginTrackingTask(providerId, AnimeTrackingTask.CONNECT)
        scope.launch {
            val verification = currentCoroutineContext()
            try {
                tracking.connect(providerId, token, expected, allowSwitch) { commit ->
                    synchronized(trackingWebsiteLock) {
                        verification.ensureActive()
                        check(trackingWebsiteAttempt === attempt && (attempt == null || attempt.authorization.isCurrent()))
                        commit()
                    }
                }
                clearProviderReviews(providerId)
                refreshAccounts()
                trackingNotice(providerId, "账号身份已核实。追番进度需在作品详情中单独确认。", AnimeTrackingAccess.CHECKED)
            } catch (cancel: CancellationException) { throw cancel }
            catch (failure: Exception) {
                val issue = if (attempt != null && !attempt.authorization.isCurrent()) "登录已过期，请重新授权。"
                    else failure.trackingFailureMessage(connecting = true)
                trackingNotice(providerId, issue + if (expected != null) " 已保存的账号未更改。" else "")
            } finally {
                synchronized(trackingWebsiteLock) { if (trackingWebsiteAttempt === attempt) trackingWebsiteAttempt = null }
                finishTrackingTask()
            }
        }
    }

    internal fun checkTrackingAccount(expected: AnimeTrackingAccount) {
        if (mutableState.value.syncing || !tracking.matches(expected)) return
        val provider = expected.providerId
        beginTrackingTask(provider, AnimeTrackingTask.CHECK)
        scope.launch {
            try {
                tracking.checkIdentity(expected)
                if (tracking.matches(expected)) trackingNotice(provider, "身份已核实，本次没有读写追番进度。", AnimeTrackingAccess.CHECKED)
            } catch (cancel: CancellationException) { throw cancel }
            catch (failure: Exception) {
                if (tracking.matches(expected)) trackingNotice(provider, failure.trackingFailureMessage(),
                    failure.trackingFailureAccess() ?: AnimeTrackingAccess.RETRY)
            } finally { finishTrackingTask() }
        }
    }

    internal fun disconnectTracking(expected: AnimeTrackingAccount) {
        if (mutableState.value.syncing || !tracking.matches(expected)) return
        val providerId = expected.providerId
        synchronized(trackingWebsiteLock) { trackingWebsiteAttempt = null }
        beginTrackingTask(providerId, AnimeTrackingTask.DISCONNECT)
        scope.launch {
            try {
                // The secret store is independent of the library. A local read failure
                // must not trap a credential on this device.
                withContext(Dispatchers.IO) { tracking.disconnect(expected) }
                clearProviderReviews(providerId)
                refreshAccounts()
                trackingNotice(providerId, "已断开本机授权，追番和观看记录保留。")
            } catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { trackingNotice(providerId, "无法删除本机授权，请解锁设备后重试。") }
            finally { finishTrackingTask() }
        }
    }

    internal fun retryTrackingStorage(provider: String) {
        if (mutableState.value.syncing || provider !in tracking.providerIds) return
        beginTrackingTask(provider, AnimeTrackingTask.READ)
        scope.launch {
            try { refreshAccounts() }
            finally { finishTrackingTask() }
        }
    }

    private suspend fun refreshAccounts() {
        val generation = ++accountReadGeneration
        val (accounts, problems) = withContext(Dispatchers.IO) {
            tracking.providerIds.mapNotNull(tracking::account) to
                tracking.providerIds.associateWith(tracking::credentialError)
        }
        if (accountReadGeneration != generation) return
        mutableState.update { state ->
            val health = tracking.providerIds.associateWith { provider ->
                val account = accounts.firstOrNull { it.providerId == provider }
                when {
                    problems[provider] != null -> AnimeTrackingHealth(AnimeTrackingAccess.UNREADABLE,
                        message = "请解锁设备后重读本机授权。原凭据未删除。")
                    account == null -> AnimeTrackingHealth()
                    account in state.accounts -> state.trackingHealth[provider] ?: AnimeTrackingHealth(AnimeTrackingAccess.SAVED)
                    else -> AnimeTrackingHealth(AnimeTrackingAccess.SAVED)
                }
            }
            state.copy(accounts = accounts, trackingAccountsLoaded = true, trackingHealth = health)
        }
    }

    private fun clearProviderReviews(providerId: String) {
        val ids = mutableState.value.reviews.filter { it.providerId == providerId }.map { it.id }.toSet()
        ids.forEach(reviewSnapshots::remove)
        mutableState.update { it.copy(reviews = it.reviews.filterNot { review -> review.id in ids }) }
    }

    private fun markReviewStale(id: String, reason: String? = null) {
        mutableState.update { state -> state.copy(reviews = state.reviews.map {
            if (it.id == id) it.copy(needsRecheck = true, recheckReason = reason) else it
        }) }
    }

    internal fun reviewSubject(review: AnimeTrackingReview): AnimeSubject? {
        val saved = reviewSnapshots[review.id] ?: return null
        if (saved.restoreEpoch != library.state.value.restoreEpoch || !tracking.matches(saved.account) ||
            review !in mutableState.value.reviews || saved.remote.remoteSubjectId != review.remoteSubjectId) return null
        return saved.detail.subject.takeIf { it.id == review.subjectId && saved.remote.providerId == review.providerId }
    }

    fun reviewTracking(providerId: String, remoteSubjectId: String? = null) {
        if (mutableState.value.detail?.subject?.externalIds?.get("native-source") != null) {
            notice("来源独有条目只保留本机进度；确认标准番剧身份前不向追番服务写入。")
            return
        }

        val detail = mutableState.value.detail ?: return
        if (detail.episodes.isEmpty() || mutableState.value.syncing) return
        val owner = detailGeneration
        val account = mutableState.value.accounts.firstOrNull { it.providerId == providerId }
            ?: run { notice("请先连接这个追番账号。"); return }
        if (!tracking.matches(account) || mutableState.value.trackingHealth[providerId]?.access?.blocksReview == true) {
            notice("请先在追番账号中核实当前授权。")
            return
        }
        val expectedEpoch = library.state.value.restoreEpoch
        val previous = mutableState.value.reviews.firstOrNull {
            it.subjectId == detail.subject.id && it.providerId == providerId
        }
        beginTrackingTask(providerId, AnimeTrackingTask.REVIEW)
        scope.launch {
            var readingTracking = false
            try {
                library.awaitReady()
                val inspectedStore = library.state.value
                val inspectedLocal = inspectedStore.entries[detail.subject.id] ?: AnimeLibraryEntry(detail.subject)
                val inspectedReference = supplementarySubject(detail)
                fun currentReview() = currentDetail(owner, detail.subject.id) &&
                    inspectedStore.restoreEpoch == expectedEpoch &&
                    library.state.value.restoreEpoch == inspectedStore.restoreEpoch &&
                    (library.state.value.entries[detail.subject.id]?.revision ?: 0L) == inspectedLocal.revision &&
                    mutableState.value.detail?.episodes == detail.episodes &&
                    mutableState.value.detail?.let(::supplementarySubject)?.id == inspectedReference?.id &&
                    tracking.matches(account)
                check(currentReview()) { "作品或本地记录已变化，请重新核对追番进度。" }
                val reviewedDetail = if (detail.subject.canonicalDoubanId() != null) {
                    check(providerId == "anime-bangumi") { "豆瓣条目的跨平台进度仍需独立核对；当前可同步已确认的 Bangumi 正片记录。" }
                    val reference = supplementarySubject(detail)?.takeIf { it.canonicalBangumiId() != null }
                        ?: error("当前尚未确认同一季的 Bangumi 资料，本机追番和续播记录会正常保存。")
                    val remoteCatalogue = metadata.cachedDetail(reference) ?: metadata.detail(reference).let { result ->
                        AnimeDetail(reference, result.episodes ?: error(result.episodeError ?: "无法读取远端剧集目录。"))
                    }
                    val main = detail.episodes.filter { it.kind == AnimeEpisodeKind.MAIN }
                    val mapped = main.map { local ->
                        check(local.metadataSubjectId == reference.id && local.metadataEpisodeId != null) {
                            "部分剧集尚未确认远端身份，不能按列表位置同步。"
                        }
                        val remoteEpisode = remoteCatalogue.episodes.singleOrNull { it.id == local.metadataEpisodeId &&
                            it.subjectId == reference.id && it.kind == AnimeEpisodeKind.MAIN }
                            ?: error("远端剧集身份已变化，请刷新资料后核对。")
                        local.copy(number = remoteEpisode.number, numberInSubject = remoteEpisode.numberInSubject)
                    }
                    check(mapped.map { it.metadataEpisodeId }.distinct().size == mapped.size) { "远端剧集对应不唯一，请重新核对。" }
                    detail.copy(episodes = detail.episodes.filterNot { it.kind == AnimeEpisodeKind.MAIN } + mapped)
                } else detail
                val requested = remoteSubjectId?.trim()?.takeIf { it.isNotEmpty() }
                val remoteId = if (providerId == BANGUMI_PROVIDER) {
                    val target = (detail.subject.canonicalBangumiId() ?: inspectedReference?.canonicalBangumiId())
                        ?.toString() ?: error("尚未确认 Bangumi 本季条目，请先更正资料关联。")
                    check(requested == null || requested == target) { "本季资料关联已变化，请从作品详情重新核对。" }
                    target
                } else {
                    val target = requested ?: library.trackingTarget(detail.subject.id, providerId, account.ownerId)
                        ?: error("请填写这个平台的番剧 ID，并确认对应的是同一季。")
                    target.toIntOrNull()?.takeIf { it > 0 && target.all(Char::isDigit) }?.toString()
                        ?: error("番剧 ID 应为该平台的正整数 ID。")
                }
                check(currentReview()) { "作品或本机记录已变化，请重新核对。" }
                readingTracking = true
                val remote = tracking.read(account, remoteId)
                readingTracking = false
                check(currentReview()) { "资料关联或本地记录已变化，未应用旧的远端结果，请重新核对。" }
                check(tracking.matches(account) && remote.ownerId == account.ownerId) {
                    "追番账号已经变化，请重新核对。"
                }
                library.setTrackingTarget(detail.subject.id, providerId, account.ownerId, remoteId, isCurrent = ::currentReview)
                check(currentReview()) { "资料关联或本地记录已变化，请重新核对。" }
                installReview(reviewedDetail, remote, inspectedLocal, inspectedStore.restoreEpoch, account)
            } catch (cancel: CancellationException) { throw cancel }
            catch (failure: Exception) {
                if (tracking.matches(account) && library.state.value.restoreEpoch == expectedEpoch) {
                    val message = if (readingTracking) failure.trackingFailureMessage()
                        else failure.message ?: "未能读取远端进度，本机记录保留。"
                    previous?.let { markReviewStale(it.id, message) }
                    val access = if (readingTracking) failure.trackingFailureAccess() else null
                    if (currentDetail(owner, detail.subject.id) || access?.blocksReview == true)
                        trackingNotice(providerId, message, access)
                }
            }
            finally { finishTrackingTask() }
        }
    }

    private fun installReview(detail: AnimeDetail, remote: AnimeTrackingSnapshot, local: AnimeLibraryEntry, epoch: Long,
        account: AnimeTrackingAccount) {
        val localNumbers = mainNumbers(detail, local.completedEpisodeIds)
        val localStatus = local.status.takeIf { local.followed }
        val previousIds = mutableState.value.reviews.filter {
            it.subjectId == detail.subject.id && it.providerId == remote.providerId
        }.map { it.id }.toSet()
        previousIds.forEach(reviewSnapshots::remove)
        val review = AnimeTrackingReview(randomUuid(), detail.subject.id, detail.subject.title, remote.providerId,
            localStatus, remote.status, localNumbers, remote.completedNumbers, remote.remoteSubjectId, local.revision)
        val same = localStatus == remote.status && localNumbers == remote.completedNumbers
        if (!same) reviewSnapshots[review.id] = ReviewContext(detail, remote, epoch, account)
        mutableState.update { it.copy(reviews = it.reviews.filterNot { row -> row.id in previousIds } +
            if (same) emptyList() else listOf(review)) }
        trackingNotice(remote.providerId, if (same) "追番状态与正片已看记录一致。秒级续播仍由本机保存。"
            else "发现差异，请分别选择追番状态和已看集数。", AnimeTrackingAccess.CHECKED)
    }

    fun applyReview(reviewId: String, statusChoice: AnimeSyncChoice, episodesChoice: AnimeSyncChoice, publish: Boolean = false) {
        if (mutableState.value.syncing) return
        val review = mutableState.value.reviews.firstOrNull { it.id == reviewId } ?: return
        val inspected = reviewSnapshots[reviewId] ?: return
        if (statusChoice == AnimeSyncChoice.MERGE) { notice("追番状态请选择本机或远端。"); return }
        fun currentReview(): Boolean {
            val snapshot = library.state.value
            return !review.needsRecheck && !snapshot.readUnavailable && snapshot.restoreEpoch == inspected.restoreEpoch &&
                (snapshot.entries[review.subjectId]?.revision ?: 0L) == review.localRevision &&
                tracking.matches(inspected.account) && review in mutableState.value.reviews &&
                mutableState.value.trackingHealth[review.providerId]?.access?.blocksReview != true &&
                library.trackingTarget(review.subjectId, review.providerId, inspected.remote.ownerId) == review.remoteSubjectId
        }
        if (!currentReview()) {
            markReviewStale(reviewId)
            notice("账号、作品或本机记录已变化，请重新核对后再应用。")
            return
        }
        beginTrackingTask(review.providerId, if (publish) AnimeTrackingTask.WRITE else AnimeTrackingTask.APPLY)
        scope.launch {
            var writing = false
            try {
                library.awaitReady()
                val before = library.state.value.entries[review.subjectId] ?: AnimeLibraryEntry(inspected.detail.subject)
                check(library.state.value.restoreEpoch == inspected.restoreEpoch) { "本地记录已恢复，请重新核对差异。" }
                check(before.revision == review.localRevision) { "本地记录已变化，请重新核对，尚未应用旧选择。" }
                check(currentReview()) {
                    "账号已变化，请重新核对。"
                }
                val nextStatus = if (statusChoice == AnimeSyncChoice.REMOTE) review.remoteStatus else review.localStatus
                val numbers = when (episodesChoice) {
                    AnimeSyncChoice.LOCAL -> review.localNumbers
                    AnimeSyncChoice.REMOTE -> review.remoteNumbers
                    AnimeSyncChoice.MERGE -> review.localNumbers + review.remoteNumbers
                }
                val main = inspected.detail.episodes.filter { it.kind == AnimeEpisodeKind.MAIN }
                val selected = numbers.map { number ->
                    main.singleOrNull { it.number == number }?.id
                        ?: error("远端包含本季目录中无法唯一对应的集数，请刷新目录并人工核对。")
                }.toSet()
                val mainIds = main.map { it.id }.toSet()
                // Remote writes are never hidden behind a local apply. Each provider revalidates its revision.
                writing = publish
                val receipt = if (publish) tracking.write(inspected.remote, nextStatus, numbers, ::currentReview) else null
                writing = false
                if (receipt != null) {
                    check(receipt.ownerId == inspected.remote.ownerId && receipt.remoteSubjectId == inspected.remote.remoteSubjectId) {
                        "远端返回的账号或番剧身份变化，请重新核对。"
                    }
                }
                try {
                    check(currentReview()) { "本机记录已变化，未覆盖新的进度。" }
                    if (nextStatus != review.localStatus || numbers != review.localNumbers) {
                        library.edit(inspected.detail.subject, expectedRevision = review.localRevision) {
                            check(currentReview()) { "账号或本机记录已变化，未覆盖新的进度。" }
                            it.copy(followed = nextStatus != null, status = nextStatus ?: it.status,
                                completedEpisodeIds = (it.completedEpisodeIds - mainIds) + selected)
                        }
                    }
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (failure: Exception) {
                    if (receipt != null) throw IllegalStateException(
                        "远端已保存；本地应用失败，原本地记录保留。请重新核对差异。", failure)
                    throw failure
                }
                reviewSnapshots.remove(reviewId)
                mutableState.update { it.copy(reviews = it.reviews.filterNot { row -> row.id == reviewId }) }
                trackingNotice(review.providerId, when {
                    publish -> "已核对并同步选定字段，秒级续播仍保存在本机。"
                    nextStatus == review.localStatus && numbers == review.localNumbers -> "已保留本机选择，远端记录未改动。"
                    else -> "已应用到本机，可以撤销。远端记录未改动。"
                }, AnimeTrackingAccess.CHECKED.takeIf { publish })
            } catch (cancel: CancellationException) {
                if (publish) markReviewStale(reviewId, "回写已中断，远端结果尚未确认。")
                throw cancel
            }
            catch (failure: Exception) {
                val message = if (writing) failure.trackingFailureMessage() else failure.message ?: "请重新核对后再应用。"
                markReviewStale(reviewId, message)
                if (tracking.matches(inspected.account) && library.state.value.restoreEpoch == inspected.restoreEpoch)
                    trackingNotice(review.providerId, message, if (writing) failure.trackingFailureAccess() else null)
                else if (writing) notice("核对期间记录已变化，远端结果尚未确认，请重新读取。")
            }
            finally { finishTrackingTask() }
        }
    }

    fun undo() = undoShown(library.state.value.undo)

    private fun undoShown(expected: AnimeUndo?) = mutate {
        if (expected == null || !library.undo(expected)) notice("记录已有后续变化，未覆盖新的操作。")
        else {
            val detail = mutableState.value.detail
            if (detail != null) {
                val restored = library.state.value.entries[detail.subject.id]?.catalogDetail
                if (restored != null && (restored.metadataSubject != detail.metadataSubject || restored.episodes != detail.episodes)) {
                    // An undone metadata choice invalidates its still-running supplement request.
                    openDetail(restored.subject, resumeRequest?.takeIf { it.first == restored.subject.id }?.second,
                        visitedDetail = restored, sourceCandidates = mutableState.value.groupSourceCandidates)
                    notice("已撤销上一步本机修改。")
                    return@mutate
                }
                mutableState.update { it.copy(sourceCatalogs = it.sourceCatalogs.filter { catalog ->
                    stillBound(detail.subject.id, catalog.title)
                }, sourceCatalogErrors = emptyMap()) }
                rebuildOptions()
                startSourceAggregation(detail, force = true)
            }
            notice("已撤销上一步本机修改。")
        }
    }

    fun setSourceRoute(sourceId: String, mode: DownloadRouteMode) {
        if (mode == DownloadRouteMode.SYSTEM) return
        mutate {
            withContext(Dispatchers.IO) {
                val settings = routing.state.value
                val existing = settings.sourceOverrides[sourceId]
                val endpoint = if (existing?.mode == DownloadRouteMode.PROXY) existing.proxy else settings.proxy
                routing.setSource(sourceId, SourceNetworkSettings(mode, if (mode == DownloadRouteMode.PROXY) endpoint else null))
            }
            notice("后续解析与播放使用新路线；当前播放保持原路线。")
        }
    }

    fun dismissNotice() = mutableState.update { it.copy(notice = null) }

    private fun mainNumbers(detail: AnimeDetail, completed: Set<String>): Set<Double> =
        detail.episodes.filter { it.kind == AnimeEpisodeKind.MAIN && it.id in completed }.map { it.number }.toSet()

    private fun subject(id: String): AnimeSubject? = mutableState.value.detail?.subject?.takeIf { it.id == id }
        ?: library.state.value.entries[id]?.subject

    internal fun stillBound(subjectId: String, title: AnimeSourceTitle): Boolean =
        library.state.value.bindingsBySubject[subjectId].orEmpty().any {
            it.catalog.sourceId == title.sourceId && it.catalog.id == title.id && it.catalog.url == title.url
        }

    private fun currentDetail(generation: Long, subjectId: String) =
        generation == detailGeneration && mutableState.value.detail?.subject?.id == subjectId

    private fun notice(message: String) = mutableState.update { it.copy(notice = message) }

    private fun mutate(block: suspend () -> Unit) {
        val epoch = mutableState.value.libraryRestoreEpoch
        scope.launch {
            try {
                library.awaitReady()
                check(library.state.value.restoreEpoch == epoch) { "番剧记录已恢复，请重新核对后操作。" }
                block()
            }
            catch (cancel: CancellationException) { throw cancel }
            catch (failure: Exception) { notice(failure.message ?: "操作尚未保存，请重试。") }
        }
    }
}
