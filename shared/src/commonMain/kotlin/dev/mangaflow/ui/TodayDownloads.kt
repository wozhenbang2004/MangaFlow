package dev.mangaflow.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import dev.mangaflow.MangaViewModel
import dev.mangaflow.anime.downloads.AnimeDownloadStatus
import dev.mangaflow.anime.sources.AnimeSourceRepository
import dev.mangaflow.galgame.GalDownloadPhase
import dev.mangaflow.novel.downloadKey
import dev.mangaflow.novel.sameDownloadEdition
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/** A changed shelf retires only its own count. Byte samples never reach the UI. */
@Composable
internal fun rememberTodayDownloads(
    model: MangaViewModel, groups: Map<TodayKind, List<TodayEntry>>, animeSources: Lazy<AnimeSourceRepository>,
): Map<TodayKind, Int> {
    val counts = mutableMapOf<TodayKind, Int>()
    for ((kind, works) in groups) key(kind) {
        val count = remember(model, works, animeSources) { mutableIntStateOf(0) }
        LaunchedEffect(count) {
            try {
                flow<Int> {
                    emitAll(when (kind) {
                        TodayKind.MANGA -> comicDownloads(model, works)
                        TodayKind.ANIME -> animeDownloads(animeSources.value, model, works)
                        TodayKind.NOVEL -> novelDownloads(model, works)
                        TodayKind.GAME -> gameDownloads(model, works)
                    })
                }.flowOn(Dispatchers.Default).distinctUntilChanged().collect { count.intValue = it }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                count.intValue = 0
            }
        }
        if (count.intValue > 0) counts[kind] = count.intValue
    }
    return counts
}

private fun comicDownloads(model: MangaViewModel, works: List<TodayEntry>): Flow<Int> {
    val visible = works.mapNotNullTo(mutableSetOf()) { entry -> entry.manga?.let { it.sourceId to it.id } }
    // Byte samples reuse the directory. A transfer should not rescan every saved chapter.
    val directory = model.downloads.queue.map { it.directory }.distinctUntilChanged()
    return combine(directory, model.bodySources.entries, model.downloads.loading) { rows, sources, loading ->
        if (loading) return@combine 0
        val access = MangaAccess(sources, emptyList())
        rows.count { (it.manga.sourceId to it.manga.id) in visible && access.completedDownload(it) }
    }
}

private suspend fun animeDownloads(
    sources: AnimeSourceRepository, model: MangaViewModel, works: List<TodayEntry>,
): Flow<Int> {
    val visible = works.mapNotNull { it.anime }.associateBy { it.subject.id }
    sources.extensions.ready.await()
    return combine(model.services.animeDownloads.playable, sources.extensions.state) { originals, listings ->
        val allowed = todayAnimeSources(sources.builtInVideoSources, listings)
        originals.count { row ->
            val work = visible[row.subject.id] ?: return@count false
            row.status == AnimeDownloadStatus.COMPLETED && row.completedGeneration != null &&
                row.episode.subjectId == work.subject.id && row.sourceId in allowed &&
                row.sourceId !in work.excludedSourceIds
        }
    }
}

private fun novelDownloads(model: MangaViewModel, works: List<TodayEntry>): Flow<Int> {
    val visible = works.mapNotNull { it.novel }.groupBy { it.key }
    val novels = model.services.novels
    return combine(novels.library.state, novels.downloads, novels.downloadLoading) { shelf, pending, loading ->
        if (loading || shelf.readUnavailable) return@combine 0
        // A queued repair can still have an old archive in the library.
        shelf.downloads.count { row ->
            visible[row.book.key]?.any { it.sameDownloadEdition(row.book) } == true &&
                row.book.sourceId != novels.local.id && row !in shelf.damaged &&
                row.downloadKey !in pending
        }
    }
}

private suspend fun gameDownloads(model: MangaViewModel, works: List<TodayEntry>): Flow<Int> {
    val visible = works.mapNotNull { it.game }.filterNot { it.hidden }.associateBy { it.id }
    val library = model.galLibrary.value
    val downloads = library.downloads
    // Restore publishes to the shared Compose state on Main and reads receipts on IO.
    withContext(Dispatchers.Main) { downloads.restore() }
    return snapshotFlow {
        if (!downloads.restored || downloads.restoreFailed || library.unreadable) return@snapshotFlow 0
        val current = library.items.orEmpty().associateBy { it.id }
        val files = mutableSetOf<String>()
        for (row in downloads.gameStates().values) {
            if (row.phase != GalDownloadPhase.READY || row.fileIssue != null || row.message != null) continue
            val file = row.file ?: continue
            // Do not infer a private package's owner from its filename or display title.
            val owner = row.installedGameId ?: row.work?.stageId ?: continue
            val game = visible[owner] ?: continue
            if (current[owner] != game) continue
            if (row.installedGameId != null && row.installedEntry(current) != game) continue
            val work = row.work
            if (work != null && work.source != game.onlineSource && work.source != game.catalogReference?.source) continue
            if (row.installedGameId == null && work?.pageUrl != game.onlinePage) continue
            files.add(file.location)
        }
        files.size
    }
}
