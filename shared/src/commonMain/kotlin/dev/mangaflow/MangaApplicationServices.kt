package dev.mangaflow

import dev.mangaflow.anime.AnimeController
import dev.mangaflow.account.CopyAccountRepository
import dev.mangaflow.account.CopyReadingOutbox
import dev.mangaflow.account.CopyShelfSyncController
import dev.mangaflow.account.AdultShelfProvider
import dev.mangaflow.account.AdultShelfSyncController
import dev.mangaflow.background.ApplicationOperations
import dev.mangaflow.data.CopyAnonymousIdentityStore
import dev.mangaflow.data.CopyCommunityRepository
import dev.mangaflow.data.CopyMangaRepository
import dev.mangaflow.data.MangaMetricsRepository
import dev.mangaflow.data.ReviewRepository
import dev.mangaflow.data.SiteRankingsRepository
import dev.mangaflow.data.SourceCheckController
import dev.mangaflow.data.UnifiedMangaRepository
import dev.mangaflow.enhancement.offlineMangaContent
import dev.mangaflow.data.plugins.ScriptBodySource
import dev.mangaflow.data.plugins.ScriptSourcePackage
import dev.mangaflow.data.plugins.SourcePluginStore
import dev.mangaflow.data.plugins.StarterSourceInstaller
import dev.mangaflow.data.sources.BaoziBodySource
import dev.mangaflow.data.sources.GuaziBodySource
import dev.mangaflow.data.sources.ManhuarenBodySource
import dev.mangaflow.data.sources.RumanhuaBodySource
import dev.mangaflow.data.sources.ZaimanhuaBodySource
import dev.mangaflow.data.sources.KomiicBodySource
import dev.mangaflow.data.sources.MangaBzBodySource
import dev.mangaflow.data.sources.MangaDexBodySource
import dev.mangaflow.data.sources.ManhuaguiBodySource
import dev.mangaflow.data.sources.PicacgBodySource
import dev.mangaflow.data.sources.createJmBodySource
import dev.mangaflow.experience.ExperiencePolicyStore
import dev.mangaflow.net.RelayLinkController
import dev.mangaflow.net.NetworkAutoCheckController
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.applicationContext
import dev.mangaflow.platform.platformKind
import dev.mangaflow.platform.storage.preferences
import dev.mangaflow.storage.BodySourceRegistry
import dev.mangaflow.storage.BrowseCache
import dev.mangaflow.storage.ChapterPreparationStore
import dev.mangaflow.storage.DownloadStore
import dev.mangaflow.storage.LibraryStore
import dev.mangaflow.storage.ReaderCatalogStore
import dev.mangaflow.storage.UnifiedChapterStore
import dev.mangaflow.update.UpdateManager
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.concurrent.Volatile

/** One process owns stores and account writers; screens own only presentation requests. */
internal class MangaApplicationServices private constructor(context: PlatformContext) {
    private val application = applicationContext(context)
    val operations = ApplicationOperations.get(application)
    val scope = operations.scope
    private var animeForeground = false
    private val animeDownloadsOwner = lazy {
        dev.mangaflow.anime.downloads.AnimeDownloadStore(application, scope).also { it.setForeground(animeForeground) }
    }
    val animeDownloads get() = animeDownloadsOwner.value
    private val animeEnhancementsOwner = lazy {
        val center = dev.mangaflow.enhancement.EnhancementCenter.get(application)
        dev.mangaflow.enhancement.VideoPreparationStore(application, animeDownloads, center).also {
            center.attachVideoPreparation(it)
        }
    }
    val animeEnhancements get() = animeEnhancementsOwner.value
    private val visibleAnimeController = kotlinx.coroutines.flow.MutableStateFlow<AnimeController?>(null)
    internal val initializedAnimeController: kotlinx.coroutines.flow.StateFlow<AnimeController?> = visibleAnimeController
    private val animeOwner = lazy {
        AnimeController(application, scope, downloadStore = { animeDownloads },
            videoPreparationStore = { animeEnhancements }).also { controller ->
            controller.setForeground(animeForeground)
            visibleAnimeController.value = controller
            relayLink.updateSources(bodySources.entries.value.filter { it.enabled && !it.removed && it.isInstalled }
                .associate { it.source.id to it.source.homeUrl } + controller.sourceHomes)
            scope.launch {
                controller.extensions.state.collect {
                    relayLink.updateSources(bodySources.entries.value.filter { it.enabled && !it.removed && it.isInstalled }
                        .associate { it.source.id to it.source.homeUrl } + controller.sourceHomes)
                }
            }
        }
    }
    val anime: AnimeController get() = animeOwner.value
    val novels by lazy { dev.mangaflow.novel.NovelServices(application, scope, accountRepository) }

    /** Diagnostics must not initialize an unused anime controller or native player. */
    fun peekAnimeNativeVideoStatistics() =
        if (animeOwner.isInitialized()) animeOwner.value.peekNativeVideoStatistics() else null
    // A background worker also creates this singleton. Only the app window needs to
    // bootstrap the wallpaper account, which may load native code or start a transfer.
    private val windowDrawn = CompletableDeferred<Unit>()
    internal fun onWindowDrawn() {
        if (windowDrawn.complete(Unit) && platformKind != PlatformKind.IOS) {
            scope.launch(Dispatchers.IO) { steamWallpaperClient }
        }
    }
    private val steamOwner = lazy { dev.mangaflow.storage.createSteamWallpaperClient(application) }
    val steamWallpaperClient: dev.mangaflow.storage.SteamWallpaperClient get() = steamOwner.value
    fun flushAnimePlayback() { if (animeOwner.isInitialized()) animeOwner.value.flushPlayback() }
    fun setAnimeForeground(value: Boolean) {
        animeForeground = value
        if (animeDownloadsOwner.isInitialized()) animeDownloadsOwner.value.setForeground(value)
        if (animeOwner.isInitialized()) animeOwner.value.setForeground(value)
    }
    val relayLink = RelayLinkController.get(application)
    private val sourcePreferences = preferences(application, "mangaflow_library")
    val copyRepository = CopyMangaRepository(identityProvider = { CopyAnonymousIdentityStore.load(application) },
        cachePreferences = { dev.mangaflow.experience.contentCachePreferences(application) },
        runtimePreferences = { ExperiencePolicyStore.get(application).state.value.runtime })
    val komiicSource = KomiicBodySource {
        sourcePreferences.getString("body_source_komiic_domain", KomiicBodySource.BASE_URLS.first())
            ?.takeIf { it in KomiicBodySource.BASE_URLS } ?: KomiicBodySource.BASE_URLS.first()
    }
    val picacgSource = PicacgBodySource(application)
    val unifiedChapters = UnifiedChapterStore(application)
    val readerCatalogs = ReaderCatalogStore(application)
    val repository = UnifiedMangaRepository(copyRepository, unifiedChapters,
        bodySources = listOf(BaoziBodySource(), ManhuaguiBodySource(), MangaBzBodySource(
            cachePreferences = { dev.mangaflow.experience.contentCachePreferences(application) }), komiicSource,
            MangaDexBodySource(), picacgSource, GuaziBodySource(), ManhuarenBodySource(),
            RumanhuaBodySource(), ZaimanhuaBodySource()) + listOfNotNull(createJmBodySource(application)),
        catalogStore = readerCatalogs, storageCache = dev.mangaflow.storage.StorageCacheStore.get(application))
    val bodySources = BodySourceRegistry(application, repository.sources)
    val networkChecks = NetworkAutoCheckController(application, repository, bodySources, operations,
        prepareSources = ::awaitSourcesReady)
    val sourcePlugins = SourcePluginStore.get(application)
    val starterSources = StarterSourceInstaller(application, sourcePlugins, scope)
    val library = LibraryStore(application)
    val lanReadingSync = dev.mangaflow.sync.LanReadingSyncController(application, library, scope) {
        bodySources.entries.value.filter { !it.adult && !it.source.adult && !it.removed && it.isInstalled }
            .mapTo(mutableSetOf()) { it.source.id }
    }
    val mangaTracking = dev.mangaflow.tracking.MangaTrackingController(application, library, scope,
        aniListClientId = dev.mangaflow.tracking.MangaTrackingBuildConfig.aniListClientId)
    val novelTracking by lazy { dev.mangaflow.novel.NovelTrackingController(application, scope, mangaTracking) }
    val novelReadingAppearance by lazy { dev.mangaflow.reader.NovelReadingAppearanceStore(application, scope) }
    val novelReadingActivity by lazy { dev.mangaflow.novel.NovelLibraryStore.get(application).readingActivity }
    val adultProgressSync = dev.mangaflow.account.AdultProgressSyncController(application, library, scope) {
        bodySources.entries.value.filter { it.adult }.mapTo(mutableSetOf()) { it.source.id }
    }
    val sourceChecks = SourceCheckController(application, repository, library, operations,
        prepareSources = ::awaitSourcesReady)
    val downloads = DownloadStore.get(application)
    val updates = UpdateManager.get(application)
    val community = CopyCommunityRepository(copyRepository)
    val reviews = ReviewRepository(application)
    val siteRankingsRepository = SiteRankingsRepository(application)
    val browseCache = BrowseCache(application)
    val metricsRepository = MangaMetricsRepository(application, reviews, community)
    val accountRepository = CopyAccountRepository(application)
    val copyShelfSync = CopyShelfSyncController(application, accountRepository, library, repository, scope)
    val adultShelfSync = AdultShelfProvider.entries.associate { provider ->
        provider.sourceId to AdultShelfSyncController(repository, library, scope, provider)
    }
    val readingOutbox = CopyReadingOutbox(application, accountRepository, scope)

    private val sourceSync = Mutex()
    private var installedSourceKey: String? = null
    private val mutableSourceConfiguration = MutableStateFlow(repository.sourceConfigurationKey())
    val sourceConfiguration = mutableSourceConfiguration.asStateFlow()
    private val mutableSourceError = MutableStateFlow<String?>(null)
    val sourceError = mutableSourceError.asStateFlow()
    private val passiveSyncAllowed = MutableStateFlow(false)
    private val passiveSyncLock = SynchronizedObject()
    private val passiveSyncLeases = mutableSetOf<Long>()
    private var passiveSyncSequence = 0L
    val preparations = ChapterPreparationStore(application, repository, downloads, scope, ::awaitSourcesReady)

    init {
        // Resume the download journal even in a worker-only process with no frame clock.
        // A worker or a direct novel route can always obtain the same lazy owner immediately.
        if (platformKind != PlatformKind.IOS) scope.launch(Dispatchers.IO) {
            withTimeoutOrNull(1_500L) { windowDrawn.await() }
            novels
        }
        scope.launch {
            ExperiencePolicyStore.get(application).state.map { it.foreground }.distinctUntilChanged().collect { active ->
                mangaTracking.setActive(active)
            }
        }
        dev.mangaflow.enhancement.EnhancementCenter.get(application).chapters.attach(downloads, explicitContentFor = { entry ->
            offlineMangaContent(entry, bodySources.entries.value)
        }) { entry ->
            when {
                entry.manga.sourceUrl == DownloadStore.LOCAL_SOURCE_URL -> dev.mangaflow.enhancement.EnhancementContent.MANGA
                else -> bodySources.entries.value.firstOrNull { it.source.id == entry.manga.sourceId }?.let { source ->
                    if (source.adult) dev.mangaflow.enhancement.EnhancementContent.ADULT_MANGA
                    else dev.mangaflow.enhancement.EnhancementContent.MANGA
                }
            }
        }
        // Register persisted enhanced media even before the anime workspace is opened.
        scope.launch(Dispatchers.IO) {
            animeEnhancements
            dev.mangaflow.anime.player.initializeAnimeStorage(application)
        }
        dev.mangaflow.anime.sources.AnimeMetadataCache.get(application)
        dev.mangaflow.storage.StorageCacheStore.get(application).apply {
            registerAuxiliaryOwner(browseCache.cacheOwner)
            registerAuxiliaryOwner(copyShelfSync.displayCacheOwner)
            registerAuxiliaryOwner(metricsRepository.cacheOwner)
            registerAuxiliaryOwner(siteRankingsRepository.cacheOwner)
        }
        relayLink.start(scope)
        repository.bindSourceRegistry(bodySources)
        scope.launch {
            try {
                sourcePlugins.ready.await()
                sourcePlugins.installed.collect { packages ->
                    try { attachSources(packages) }
                    catch (cancel: CancellationException) { throw cancel }
                    catch (_: Exception) { mutableSourceError.value = "第三方源暂未接入，请在漫画源设置中重试。" }
                }
            } catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { mutableSourceError.value = "第三方源未能加载，请在漫画源设置中重试。" }
        }
        scope.launch {
            bodySources.entries.collect { entries ->
                lanReadingSync.refreshSourceScope()
                relayLink.updateSources(entries.filter { it.enabled && !it.removed && it.isInstalled }
                    .associate { it.source.id to it.source.homeUrl } +
                    if (animeOwner.isInitialized()) animeOwner.value.sourceHomes else emptyMap())
                withContext(Dispatchers.Default) {
                    sourceSync.withLock {
                        repository.setSourceAvailability(bodySources.entries.value)
                        mutableSourceConfiguration.value = repository.sourceConfigurationKey()
                    }
                }
            }
        }
        scope.launch {
            library.backupRestored.drop(1).collect { copyShelfSync.invalidateAfterRestore() }
        }
        scope.launch {
            BodySourceRegistry.replacements.collect { epoch ->
                if (epoch == 0L) return@collect
                try { bodySources.reload() }
                catch (cancel: CancellationException) { throw cancel }
                catch (_: Exception) { mutableSourceError.value = "漫画源设置未能刷新，请重新打开应用。" }
            }
        }
        scope.launch {
            accountRepository.profile.collect {
                copyShelfSync.accountChanged()
                readingOutbox.accountChanged()
            }
        }
        scope.launch {
            combine(passiveSyncAllowed, accountRepository.profile,
                ExperiencePolicyStore.get(application).state) { allowed, owner, budget ->
                allowed && owner != null && budget.foreground
            }.distinctUntilChanged().collectLatest { allowed ->
                if (!allowed) return@collectLatest
                try {
                    while (true) {
                        copyShelfSync.checkInBackground()
                        kotlinx.coroutines.delay(5 * 60_000L)
                    }
                } finally {
                    copyShelfSync.pauseCheck()
                }
            }
        }
    }

    /** Reusable by system workers; source preparation never installs a missing runtime itself. */
    suspend fun awaitSourcesReady() {
        sourcePlugins.ready.await()
        attachSources(sourcePlugins.installed.value)
    }

    private suspend fun attachSources(packages: List<ScriptSourcePackage>) = withContext(Dispatchers.Default) {
        sourceSync.withLock {
            val key = packages.joinToString("|") { "${it.sourceId}:${it.digest}" }
            if (installedSourceKey != key) {
                repository.replaceImportedSources(packages.map { ScriptBodySource(it, sourcePlugins.runtime, application) })
                bodySources.updateInstalledSources(repository.sources)
                installedSourceKey = key
            }
            repository.setSourceAvailability(bodySources.entries.value)
            mutableSourceConfiguration.value = repository.sourceConfigurationKey()
            mutableSourceError.value = null
        }
    }

    /** A retained/outgoing window can release only its own passive-check permission. */
    fun retainPassiveSync(): () -> Unit {
        val token = synchronized(passiveSyncLock) {
            (++passiveSyncSequence).also { passiveSyncLeases += it; passiveSyncAllowed.value = true }
        }
        return {
            synchronized(passiveSyncLock) {
                passiveSyncLeases.remove(token)
                passiveSyncAllowed.value = passiveSyncLeases.isNotEmpty()
            }
        }
    }

    fun resumePending() {
        networkChecks.resume()
        sourceChecks.resume()
        downloads.resumePendingDownloads()
        preparations.resumePending()
        readingOutbox.resume()
    }

    companion object {
        private val lock = SynchronizedObject()
        @Volatile private var instance: MangaApplicationServices? = null
        fun get(context: PlatformContext): MangaApplicationServices = instance ?: synchronized(lock) {
            instance ?: MangaApplicationServices(applicationContext(context)).also { instance = it }
        }
    }
}
