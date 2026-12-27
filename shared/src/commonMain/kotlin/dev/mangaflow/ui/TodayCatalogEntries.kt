package dev.mangaflow.ui

import dev.mangaflow.anime.AnimeEpisode
import dev.mangaflow.anime.AnimeEpisodeKind
import dev.mangaflow.anime.AnimeLibraryState
import dev.mangaflow.anime.AnimeWatchProgress
import dev.mangaflow.anime.canonicalBangumiId
import dev.mangaflow.novel.paragraphPosition
import dev.mangaflow.anime.AnimeWatchStatus
import dev.mangaflow.anime.LOCAL_VIDEO_SOURCE
import dev.mangaflow.anime.cloud.CLOUD_SOURCE
import dev.mangaflow.anime.downloads.AnimeDownloadEntry
import dev.mangaflow.anime.downloads.AnimeDownloadStatus
import dev.mangaflow.anime.downloads.AnimeOfflineSeries
import dev.mangaflow.anime.downloads.represents
import dev.mangaflow.anime.sources.isRetiredAnimeSource
import dev.mangaflow.anime.sources.lanerc.LanercSourceListing
import dev.mangaflow.anime.ui.animeEpisodeLabel
import dev.mangaflow.anime.ui.animeStatusLabel
import dev.mangaflow.anime.ui.belongsToWatchHistory
import dev.mangaflow.data.Manga
import dev.mangaflow.data.MangaRepository
import dev.mangaflow.data.SourceKeys
import dev.mangaflow.data.chapterSourceMangaId
import dev.mangaflow.data.sourceDisplayName
import dev.mangaflow.galgame.GalEngine
import dev.mangaflow.galgame.GalGame
import dev.mangaflow.galgame.GalPlayStatus
import dev.mangaflow.galgame.GalSource
import dev.mangaflow.galgame.galTrackedTime
import dev.mangaflow.data.SourceDiscoveryIdentity
import dev.mangaflow.novel.sameReadingEdition
import dev.mangaflow.novel.NovelBookKey
import dev.mangaflow.novel.NovelFollowResult
import dev.mangaflow.novel.NovelLibraryState
import dev.mangaflow.novel.NovelServices
import dev.mangaflow.novel.homeResumeCheckpoints
import dev.mangaflow.novel.homeResumeKey
import dev.mangaflow.platform.wallTimeMillis
import dev.mangaflow.storage.BodySourceRegistryEntry
import dev.mangaflow.storage.DownloadEntry
import dev.mangaflow.storage.DownloadStatus
import dev.mangaflow.storage.DownloadStore
import dev.mangaflow.storage.ReadingProgress
import dev.mangaflow.storage.ShelfState
import dev.mangaflow.ui.platform.localDateAt
import dev.mangaflow.ui.platform.localToday
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn

private fun line(vararg parts: String) =
    parts.map(String::trim).filter(String::isNotEmpty).distinct().joinToString(" · ")

// Only public, human-visible fields enter search. Keys, addresses, game notes,
// directories and credentials never enter either the subtitle or the keyword list.
private fun terms(vararg parts: String, aliases: List<String> = emptyList(), tags: List<String> = emptyList()) =
    (parts.asSequence() + aliases.asSequence() + tags.asSequence()).map(String::trim)
        .filter(String::isNotEmpty).distinct().joinToString("\n")

/** One identity and visibility rule for both the snapshot and a later tap. */
internal class MangaAccess(sources: List<BodySourceRegistryEntry>, downloads: List<DownloadEntry>) {
    private val allowed = sources.asSequence().filter {
        it.isInstalled && !it.removed && it.enabled && !it.adult && !it.source.adult
    }.map { it.source.id }.toSet()
    private val local by lazy {
        downloads.asSequence().filter { it.manga.sourceUrl == DownloadStore.LOCAL_SOURCE_URL &&
            it.status == DownloadStatus.COMPLETED && it.totalPages > 0 && it.completedPages == it.totalPages }
            .groupBy { it.manga.id }
    }

    fun visible(work: Manga): Boolean {
        if (work.id.isBlank() || work.title.isBlank()) return false
        // Legacy imports use Manga's default "copy" despite their local chapter IDs.
        if (work.sourceUrl == DownloadStore.LOCAL_SOURCE_URL || work.sourceId == "local")
            return work.id.startsWith("local:") && (work.sourceId == "copy" || work.sourceId == "local") &&
                work.id in local
        if (work.sourceId !in allowed || work.id.startsWith("local:")) return false
        val ref = runCatching { SourceKeys.decodeManga(work.id) }.getOrNull() ?: return false
        return ref.sourceId == work.sourceId && (work.sourceMangaId.isBlank() || work.sourceMangaId == ref.mangaId)
    }

    fun completedDownload(row: DownloadEntry): Boolean {
        if (row.status != DownloadStatus.COMPLETED || row.totalPages <= 0 || row.completedPages != row.totalPages ||
            row.manga.sourceUrl == DownloadStore.LOCAL_SOURCE_URL || !visible(row.manga)) return false
        val chapter = row.chapter
        if (chapter.id.isBlank() || chapter.sourceId !in allowed) return false
        val owner = runCatching {
            SourceKeys.decodeChapter(chapterSourceMangaId(row.manga.id, chapter), chapter.id)
        }.getOrNull() ?: return false
        return owner.sourceId == chapter.sourceId && (chapter.sourceMangaId.isBlank() || owner.mangaId == chapter.sourceMangaId) &&
            (chapter.sourceChapterId.isBlank() || owner.chapterId == chapter.sourceChapterId) &&
            (owner.sourceId != row.manga.sourceId || owner.mangaId == SourceKeys.decodeManga(row.manga.id).mangaId)
    }

    fun readable(point: ReadingProgress): Boolean {
        if (!visible(point.manga) || point.chapterId.isBlank() || point.pageIndex < 0 ||
            point.pageCount < 0 || point.pageCount > 0 && point.pageIndex >= point.pageCount) return false
        if (point.manga.id.startsWith("local:"))
            return local[point.manga.id].orEmpty().any { it.chapter.id == point.chapterId && point.pageIndex < it.totalPages }
        val ref = runCatching { SourceKeys.decodeChapter(point.manga.id, point.chapterId) }.getOrNull() ?: return false
        // A selected variant can have a different provider from its canonical work.
        if (ref.sourceId !in allowed) return false
        return ref.sourceId != point.manga.sourceId ||
            ref.mangaId == SourceKeys.decodeManga(point.manga.id).mangaId
    }
}

internal fun Manga.todayVisible(sources: List<BodySourceRegistryEntry>, downloads: List<DownloadEntry>) =
    MangaAccess(sources, downloads).visible(this)

internal fun ReadingProgress.todayReadable(sources: List<BodySourceRegistryEntry>, downloads: List<DownloadEntry>) =
    MangaAccess(sources, downloads).readable(this)

/** A reused slug must never transplant a checkpoint onto a different work.
 * Legacy imports can be missing either upstream identifier. */
internal fun Manga.sameTodayEdition(other: Manga): Boolean {
    if (this === other) return true
    if (sourceId != other.sourceId || id != other.id) return false
    if (sourceUuid.isNotBlank() && other.sourceUuid.isNotBlank() && sourceUuid != other.sourceUuid) return false
    if (sourceMangaId.isNotBlank() && other.sourceMangaId.isNotBlank() && sourceMangaId != other.sourceMangaId) return false
    return !SourceDiscoveryIdentity.conflictingIds(this, other)
}

internal fun todayManga(
    repository: MangaRepository, favorites: List<Manga>, history: List<ReadingProgress>,
    sources: List<BodySourceRegistryEntry>, shelf: Map<String, ShelfState>, downloads: List<DownloadEntry>,
): TodayCatalog {
    val access = MangaAccess(sources, downloads)
    fun Manga.key() = "${sourceId.length}:$sourceId$id"
    val saved = favorites.filter(access::visible).associateBy { it.key() }
    val positions = mutableMapOf<String, ReadingProgress>()
    for (point in history) {
        if (!access.readable(point)) continue
        val key = point.manga.key()
        if ((positions[key]?.updatedAt ?: -1L) < point.updatedAt) positions[key] = point
    }
    val entries = (saved.keys + positions.keys).mapNotNull { key ->
        val work = saved[key] ?: positions[key]?.manga ?: return@mapNotNull null
        val record = positions[key]?.takeIf { work.sameTodayEdition(it.manga) }
        val source = if (work.id.startsWith("local:")) "本地" else work.sourceName.ifBlank { sourceDisplayName(work.sourceId) }
        val position = record?.let {
            val page = it.pageIndex.toLong() + 1L
            line(it.chapterTitle, if (it.pageCount > 0) "$page / ${it.pageCount} 页" else "第 $page 页")
        } ?: work.latestChapter
        TodayEntry("manga:$key", TodayKind.MANGA, work.title, line(work.authors.firstOrNull().orEmpty(), source),
            position, if (record != null) "续读" else "查看",
            terms(work.title, source, aliases = work.alternativeTitles + work.authors + work.authorAliases +
                work.originals.map { it.name }, tags = work.tags),
            record?.updatedAt ?: 0L, key in saved, record != null, tags = work.tags,
            recommendable = shelf[work.id] != ShelfState.PAUSED, manga = work, mangaRepository = repository, chapter = record)
    }
    return TodayCatalog(entries, false)
}

internal fun todayNovels(
    services: NovelServices, library: NovelLibraryState, checks: Map<NovelBookKey, NovelFollowResult>,
    missing: Set<NovelBookKey>,
): TodayCatalog {
    if (library.readUnavailable) return unavailableToday(TodayKind.NOVEL)
    val registered = (services.online + services.local).map { it.id }.toSet()
    val saved = library.saved.associateBy { it.key }
    val positions = services.homeResumeCheckpoints(library).associateBy { it.book.key }
    val books = saved.keys + positions.keys
    val entries = books.mapNotNull { key ->
        if (key in missing || key.id.isBlank() || key.sourceId !in registered) return@mapNotNull null
        val book = saved[key] ?: positions[key]?.book ?: return@mapNotNull null
        val point = positions[key]?.takeIf { book.sameReadingEdition(it.book) }
        if (book.title.isBlank()) return@mapNotNull null
        val source = services.label(book.sourceId)
        val check = checks[key]
        val updated = key in library.following && check != null && check.observed === book && check.updated
        val position = when {
            point != null -> line(point.chapter.title, point.paragraphPosition())
            updated && book.latest.isNotBlank() -> "更新至 ${book.latest}"
            else -> book.latest
        }
        TodayEntry("novel:${key.homeResumeKey()}", TodayKind.NOVEL, book.title, line(book.author, source),
            position, if (point != null) "续读" else "查看",
            terms(book.title, book.author, source, aliases = book.aliases, tags = book.topics),
            point?.updatedAt ?: 0L, key in saved, point != null, tags = book.topics,
            updated = updated, novel = book, novelPosition = point)
    }
    return TodayCatalog(entries, false)
}

private fun AnimeWatchProgress.progressLabel(episode: AnimeEpisode?): String {
    val name = episode?.let(::animeEpisodeLabel) ?: episodeTitle
    if (completed) return line(name, "已看完")
    if (positionMs <= 0) return name
    val seconds = positionMs / 1000L
    return line(name, "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}")
}

internal fun todayAnime(
    library: AnimeLibraryState, builtIns: Map<String, String>, listings: List<LanercSourceListing>,
    originals: List<AnimeDownloadEntry>,
): TodayCatalog {
    if (library.readUnavailable) return unavailableToday(TodayKind.ANIME)
    val access = AnimeAccess(library, builtIns, listings, originals)
    return TodayCatalog(library.entries.keys.mapNotNull(access::entry), false)
}

// The destination reuses the same membership test without projecting every
// title again. Legacy checkpoint ownership still needs the full library.
internal fun todayAnimeEntry(
    id: String, library: AnimeLibraryState, builtIns: Map<String, String>, listings: List<LanercSourceListing>,
    originals: List<AnimeDownloadEntry>,
): TodayEntry? = if (library.readUnavailable) null else AnimeAccess(library, builtIns, listings, originals).entry(id)

/** Resolve only the requested recommendation seeds, sharing one source and file snapshot. */
internal fun todayAnimeEntries(
    ids: Set<String>, library: AnimeLibraryState, builtIns: Map<String, String>, listings: List<LanercSourceListing>,
    originals: List<AnimeDownloadEntry>,
): Map<String, TodayEntry> {
    if (library.readUnavailable || ids.isEmpty()) return emptyMap()
    val access = AnimeAccess(library, builtIns, listings, originals)
    return buildMap(ids.size) {
        for (id in ids) access.entry(id)?.let { put(id, it) }
    }
}

internal fun todayAnimeSources(builtIns: Map<String, String>, listings: List<LanercSourceListing>) =
    builtIns + listings.filter { it.enabled && it.installed && !isRetiredAnimeSource(it.id) }
        .associate { it.id to it.name } + (CLOUD_SOURCE to "网盘")

private class AnimeAccess(
    private val library: AnimeLibraryState, builtIns: Map<String, String>, listings: List<LanercSourceListing>,
    originals: List<AnimeDownloadEntry>,
) {
    private val offline by lazy { originals.groupBy { it.id } }
    private val filesByWork by lazy { originals.groupBy { it.subject.id } }
    private val available = todayAnimeSources(builtIns, listings)
    private val today = localToday()
    private val now = wallTimeMillis()

    fun entry(id: String): TodayEntry? {
        val row = library.entries[id] ?: return null
        val subject = row.subject
        val title = subject.title.ifBlank { subject.originalTitle }
        val owner = subject.externalIds["native-source"]
        if (id.isBlank() || id != subject.id || title.isBlank() || id.startsWith("$LOCAL_VIDEO_SOURCE-") ||
            owner != null && owner !in available) return null
        val progress = row.resume?.takeIf { point ->
            val original = point.localDownloadId?.let { offline[it]?.singleOrNull() }
            val ownsFile = point.localDownloadId == null || original != null &&
                original.completedGeneration != null && original.status == AnimeDownloadStatus.COMPLETED &&
                original.subject.id == id && original.episode.subjectId == id && original.episode.id == point.episodeId &&
                original.assetId == point.assetId && original.sourceId == point.sourceId
            ownsFile && point.belongsToWatchHistory(id) &&
                (point.subjectId == id || library.legacyProgressOwners[point.episodeId] == id) &&
                point.updatedAt > (library.clearedHistoryAt[id] ?: -1L) &&
                point.updatedAt > (library.dismissedResume[id] ?: -1L) &&
                point.updatedAt > (library.clearedEpisodes[id to point.episodeId] ?: -1L) &&
                point.sourceId in available && point.sourceId !in row.excludedSourceIds
        }
        if (!row.followed && progress == null) return null
        val episodes = row.catalogDetail?.takeIf { it.subject.id == id }?.episodes.orEmpty()
        val index = if (progress == null) -1 else episodes.indexOfFirst { it.subjectId == id && it.id == progress.episodeId }
        val current = episodes.getOrNull(index)
        val upcoming = if (current != null && progress?.completed == true) {
            episodes.asSequence().drop(index + 1).firstOrNull { it.subjectId == id && it.kind == current.kind &&
                it.id != current.id }?.takeIf { episode ->
                episode.id !in row.completedEpisodeIds && episode.airDate?.takeIf(String::isNotBlank)?.let {
                    runCatching { LocalDate.parse(it) < today }.getOrDefault(false)
                } != false
            }
        } else null
        // An airing event may still be useful without an offline successor.
        // The resume control, however, must offer only a unique, playable file
        // from the same edition and session as the checkpoint.
        val localId = progress?.localDownloadId
        val next = upcoming?.takeIf { episode ->
            if (localId == null) return@takeIf true
            val original = offline[localId]?.singleOrNull() ?: return@takeIf false
            if (episode.id in library.progress || episode.id in library.legacyResumeOffsets ||
                episodes.singleOrNull { it.id == original.episode.id }?.let(original::represents) != true ||
                episodes.singleOrNull { it.id == episode.id } != episode) return@takeIf false
            val series = AnimeOfflineSeries(original, filesOnly = false)
            series.canAdvance(episode, episodes) &&
                series.choices(filesByWork[id].orEmpty())[episode.id]?.represents(episode) == true
        }
        val resume = progress != null && (next != null || !progress.completed && progress.positionMs > 0L)
        // A scheduled date alone does not prove that a stream is playable. Flag
        // only an unwatched catalogue episode on a day after the recorded visit.
        val airDate = if (row.followed && progress != null && progress.updatedAt in 1L..now &&
            upcoming != null && upcoming.kind == AnimeEpisodeKind.MAIN) upcoming.airDate?.let { value ->
            runCatching { LocalDate.parse(value) }.getOrNull()?.takeIf { it > localDateAt(progress.updatedAt) && it < today }
        } else null
        val provider = owner?.let(available::get) ?: progress?.sourceId?.let(available::get).orEmpty()
        val position = when {
            next != null -> "下一集 · ${animeEpisodeLabel(next)}"
            upcoming != null -> "已看完本集 · 选择下一集版本"
            progress != null -> progress.progressLabel(current)
            else -> animeStatusLabel(row.status)
        }
        val relatedNames = row.nativeMetadata?.takeIf { it.canonicalBangumiId() != null }?.let {
            listOf(it.title, it.originalTitle) + it.aliases
        }.orEmpty()
        // Both references can be null after the final episode history was removed.
        // Following a title alone does not authorize its old viewing totals in Today.
        val hasViewingRecord = progress != null && row.resume === progress
        return TodayEntry("anime:$id", TodayKind.ANIME, title, line(subject.year?.toString().orEmpty(), provider).ifBlank { "追番" },
            position, if (resume) "续播" else "查看",
            terms(title, subject.originalTitle, provider, aliases = subject.aliases + relatedNames, tags = subject.tags),
            progress?.updatedAt ?: 0L, row.followed, resume, tags = subject.tags,
            updated = airDate != null, updatedAt = airDate?.atStartOfDayIn(TimeZone.currentSystemDefault())?.toEpochMilliseconds() ?: 0L,
            recommendable = row.status == AnimeWatchStatus.WISH || row.status == AnimeWatchStatus.WATCHING,
            durationMillis = if (hasViewingRecord) row.visibleWatchMillis.coerceAtLeast(0L) else 0L,
            animeContinuationId = next?.id,
            anime = if (hasViewingRecord) row else row.copy(resume = null,
                visibleWatchMillis = 0L, visibleWatchDays = emptyMap()))
    }
}

internal fun GalGame.todayVisible(hidden: Set<String>, touchGalReady: Boolean): Boolean {
    fun allowed(source: GalSource?) = source == null || source.name !in hidden &&
        (source != GalSource.TOUCHGAL || touchGalReady)
    return !this.hidden && id.isNotBlank() && title.isNotBlank() &&
        allowed(onlineSource) && allowed(catalogReference?.source)
}

internal fun todayGames(rows: List<GalGame>, hidden: Set<String>, touchGalReady: Boolean): TodayCatalog {
    val entries = rows.mapNotNull { game ->
        if (!game.todayVisible(hidden, touchGalReady)) return@mapNotNull null
        val source = game.onlineSource
        val played = game.playtimeMillis.coerceAtLeast(0L)
        val category = source?.title ?: game.engine.takeUnless { it == GalEngine.UNKNOWN }?.title.orEmpty().ifBlank { "本地游戏" }
        val status = game.playStatus.takeUnless { it == GalPlayStatus.UNMARKED }?.title.orEmpty()
        TodayEntry("game:${game.id}", TodayKind.GAME, game.title, category,
            line(status, if (played > 0L) galTrackedTime(played) else ""), "查看",
            terms(game.title, category, aliases = game.aliases, tags = game.customTags),
            game.lastOpenedAt.coerceAtLeast(0L), game.favorite, false, tags = game.customTags,
            recommendable = game.playStatus !in setOf(GalPlayStatus.COMPLETED, GalPlayStatus.DROPPED, GalPlayStatus.PAUSED),
            durationMillis = played, game = game)
    }
    return TodayCatalog(entries.distinctBy { it.key }, false)
}
