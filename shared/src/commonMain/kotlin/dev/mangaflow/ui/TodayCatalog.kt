package dev.mangaflow.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import dev.mangaflow.MangaViewModel
import dev.mangaflow.anime.AnimeLibraryEntry
import dev.mangaflow.anime.AnimeLibraryStore
import dev.mangaflow.anime.sources.AnimeSourceRepository
import dev.mangaflow.anime.ui.AnimePoster
import dev.mangaflow.data.Manga
import dev.mangaflow.data.MangaRepository
import dev.mangaflow.galgame.GalCoverImages
import dev.mangaflow.anime.AnimeWatchProgress
import dev.mangaflow.novel.NovelCheckpoint
import dev.mangaflow.galgame.GalCoverPicture
import dev.mangaflow.galgame.GalCoverState
import dev.mangaflow.galgame.GalGame
import dev.mangaflow.galgame.GalSource
import dev.mangaflow.galgame.galPlatformAvailable
import dev.mangaflow.galgame.hasGalTouchGalToken
import dev.mangaflow.galgame.touchGalSessionChanges
import dev.mangaflow.novel.NovelBook
import dev.mangaflow.novel.NovelBookKey
import dev.mangaflow.novel.NovelCover
import dev.mangaflow.novel.homeResumeKey
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.storage.DownloadEntry
import dev.mangaflow.storage.ReadingProgress
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

internal enum class TodayKind(val label: String) { MANGA("漫画"), ANIME("番剧"), NOVEL("轻小说"), GAME("游戏") }

internal data class TodayEntry(
    val key: String,
    val kind: TodayKind,
    val title: String,
    val subtitle: String,
    val position: String,
    val action: String,
    val terms: String,
    val lastAt: Long,
    val saved: Boolean,
    val resume: Boolean,
    val tags: List<String> = emptyList(),
    val updated: Boolean = false,
    val updatedAt: Long = 0L,
    val eligible: Boolean = true,
    val recommendable: Boolean = true,
    val durationMillis: Long = 0L,
    val manga: Manga? = null,
    val mangaRepository: MangaRepository? = null,
    val chapter: ReadingProgress? = null,
    val anime: AnimeLibraryEntry? = null,
    val novel: NovelBook? = null,
    val game: GalGame? = null,
    val animeContinuationId: String? = null,
    val novelPosition: NovelCheckpoint? = null,
)

internal data class TodayCatalog(
    val entries: List<TodayEntry>,
    val loading: Boolean,
    val unavailable: Set<TodayKind> = emptySet(),
)

private val waitingForLibrary = TodayCatalog(emptyList(), loading = true)
private val emptyLibrary = TodayCatalog(emptyList(), loading = false)
internal fun unavailableToday(kind: TodayKind) = TodayCatalog(emptyList(), false, setOf(kind))

/** Children have independent lifetimes. A slow local index must not hold the other shelves back. */
@Composable
private fun todayLibrary(kind: TodayKind, read: suspend () -> Flow<TodayCatalog>): TodayCatalog {
    val result by produceState(waitingForLibrary, kind) {
        try {
            flow<TodayCatalog> { emitAll(read()) }.flowOn(Dispatchers.Default).collect { value = it }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            value = unavailableToday(kind)
        }
    }
    return result
}

@Composable
internal fun rememberTodayAnimeSources(refresh: Int): Lazy<AnimeSourceRepository> {
    val context = LocalMangaContext.current
    return remember(context, refresh) { lazy { AnimeSourceRepository(context) } }
}

@Composable
internal fun rememberTodayCatalog(
    model: MangaViewModel, favorites: List<Manga>, history: List<ReadingProgress>, refresh: Int,
    animeSources: Lazy<AnimeSourceRepository>,
): TodayCatalog {
    val context = LocalMangaContext.current
    return key(model, context, refresh) {
        // Compose keys are hashed on every recomposition. Do not hash whole
        // libraries while the reader types in the filter or moves the cursor.
        val readingSnapshot = remember(favorites, history) { Any() }
        val comics = key(readingSnapshot) {
            todayLibrary(TodayKind.MANGA) {
                // The directory is stable across per-page byte samples.
                val hasImports = favorites.any { it.id.startsWith("local:") } ||
                    history.any { it.manga.id.startsWith("local:") }
                val local: Flow<List<DownloadEntry>> = if (hasImports) model.downloads.queue.map { it.directory }.distinctUntilChanged()
                    .map { rows -> rows.filter { it.manga.id.startsWith("local:") } }.distinctUntilChanged()
                else flowOf(emptyList())
                combine(model.bodySources.entries, model.library.ready, model.library.restoreError,
                    model.library.shelfStates, local) { sources, ready, error, shelf, downloads ->
                    when {
                        error != null -> unavailableToday(TodayKind.MANGA)
                        !ready -> waitingForLibrary
                        else -> todayManga(model.repository, favorites, history, sources, shelf, downloads)
                    }
                }
            }
        }
        val shows = todayLibrary(TodayKind.ANIME) {
            // No controller, player, source catalogue fetch or episode resolution.
            val (library, sources) = withContext(Dispatchers.IO) {
                AnimeLibraryStore.get(context) to animeSources.value
            }
            library.awaitLoaded()
            sources.extensions.ready.await()
            val downloads = withContext(Dispatchers.IO) { model.services.animeDownloads.playable }
            combine(library.state, sources.extensions.state, downloads) { snapshot, listings, originals ->
                todayAnime(snapshot, sources.builtInVideoSources, listings, originals)
            }
        }
        val novels = if (platformKind == PlatformKind.IOS) emptyLibrary else todayLibrary(TodayKind.NOVEL) {
            val services = withContext(Dispatchers.IO) { model.services.novels }
            services.library.awaitLoaded()
            // Each individual source check emits separately. Re-read the local
            // directory only when the underlying library snapshot changes.
            val books = services.displayLibrary.map { snapshot ->
                val localId = services.local.id
                val localKeys = buildSet<NovelBookKey> {
                    snapshot.saved.forEach { if (it.sourceId == localId) add(it.key) }
                    snapshot.progress.forEach { if (it.book.sourceId == localId) add(it.book.key) }
                }
                snapshot to services.local.missingCopies(localKeys)
            }
            combine(books, services.following) { (snapshot, missing), checks ->
                todayNovels(services, snapshot, checks, missing)
            }
        }
        val games = if (!galPlatformAvailable) emptyLibrary else rememberTodayGames(model)
        remember(comics, shows, novels, games) {
            val parts = listOf(comics, shows, novels, games)
            TodayCatalog(parts.flatMap { it.entries }, parts.any { it.loading },
                parts.flatMapTo(mutableSetOf()) { it.unavailable })
        }
    }
}

@Composable
private fun rememberTodayGames(model: MangaViewModel): TodayCatalog {
    val context = LocalMangaContext.current
    return todayLibrary(TodayKind.GAME) {
        val library = withContext(Dispatchers.IO) { model.galLibrary.value }
        // load() moves its one-time read to IO and publishes Compose state on Main.
        withContext(Dispatchers.Main) { library.load() }
        combine(snapshotFlow { library.items }, context.observeHiddenGameSources(),
            touchGalSessionChanges) { rows, hidden, session ->
            if (rows == null) unavailableToday(TodayKind.GAME) else {
                val needsTouchGal = GalSource.TOUCHGAL.name !in hidden && rows.any {
                    !it.hidden && (it.onlineSource == GalSource.TOUCHGAL ||
                        it.catalogReference?.source == GalSource.TOUCHGAL)
                }
                val touchGalReady = needsTouchGal && try {
                    hasGalTouchGalToken(context) && session === touchGalSessionChanges.value
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) { false }
                todayGames(rows, hidden, touchGalReady)
            }
        }
    }
}

@Composable
internal fun TodayCover(entry: TodayEntry, modifier: Modifier) {
    val poster = modifier.clearAndSetSemantics { }
    key(entry.key) {
        when {
            entry.manga != null && entry.mangaRepository != null ->
                MangaCover(entry.manga, entry.mangaRepository, poster)
            entry.anime != null -> AnimePoster(entry.anime, poster)
            entry.novel != null -> NovelCover(entry.novel, poster, MediaJacketScale, miniature = true)
            entry.game != null && !entry.game.hidden -> {
                val game = entry.game
                val state = remember(game.cover, game.artwork) {
                    GalCoverState(GalCoverImages(game.cover, game.artwork), wide = false)
                }
                Box(poster) { GalCoverPicture(state, game.title, miniature = true) }
            }
            else -> Unit
        }
    }
}

internal fun TodayEntry.open(
    onManga: (Manga, ReadingProgress?, MangaAgendaTarget?) -> Unit,
    onNovel: (String, Boolean, NovelCheckpoint?, String?) -> Unit,
    onAnime: (String, Boolean, AnimeWatchProgress?, String?, AgendaEvent?) -> Unit,
    onGame: (String, Long) -> Unit,
    event: AgendaEvent?,
) {
    // Workspace handlers resolve the key against the current library at execution.
    if (!eligible) return
    when (kind) {
        TodayKind.MANGA -> manga?.let { onManga(it, chapter.takeIf { resume }, event?.comic) }
        TodayKind.ANIME -> anime?.let {
            onAnime(it.subject.id, resume, it.resume.takeIf { resume }, animeContinuationId.takeIf { resume }, event)
        }
        TodayKind.NOVEL -> novel?.let { onNovel(it.key.homeResumeKey(), resume, novelPosition.takeIf { resume }, event?.key) }
        TodayKind.GAME -> game?.takeUnless { it.hidden }?.let { onGame(it.id, it.addedAt) }
    }
}
