package dev.mangaflow.ui

import dev.mangaflow.anime.AnimeSubject
import dev.mangaflow.data.Manga
import dev.mangaflow.galgame.GalOnlineGame
import dev.mangaflow.novel.NovelBook
import dev.mangaflow.net.DownloadRouteSnapshot

/** A result always carries the original repository object. The displayed title is never a route. */
internal sealed interface OnlineWork {
    val kind: TodayKind
    val key: String
    val title: String
    val aliases: List<String>
    val source: String
    val subtitle: String

    data class Comic(val manga: Manga, override val source: String) : OnlineWork {
        override val kind = TodayKind.MANGA
        override val key = "comic:${manga.sourceId.length}:${manga.sourceId}:${manga.id}"
        override val title get() = manga.title
        override val aliases get() = manga.alternativeTitles
        override val subtitle get() = manga.authors.firstOrNull().orEmpty().ifBlank { manga.latestChapter }
    }
    data class Show(val subject: AnimeSubject, override val source: String) : OnlineWork {
        override val kind = TodayKind.ANIME
        override val key = "show:${subject.id}"
        override val title get() = subject.title.ifBlank { subject.originalTitle }
        override val aliases = (subject.aliases + subject.originalTitle).filter(String::isNotBlank).distinct()
        override val subtitle = listOfNotNull(subject.year?.takeIf { it > 0 }?.toString(),
            subject.episodeCount?.takeIf { it > 0 }?.let { "$it 集" }).joinToString(" · ")
    }
    data class Book(val book: NovelBook, override val source: String, val editions: List<NovelBook> = emptyList()) : OnlineWork {
        override val kind = TodayKind.NOVEL
        override val key = "book:${book.sourceId.length}:${book.sourceId}:${book.id}"
        override val title get() = book.title
        override val aliases get() = book.aliases
        override val subtitle get() = book.author.ifBlank { book.latest }
    }
    data class Game(val game: GalOnlineGame, override val source: String) : OnlineWork {
        override val kind = TodayKind.GAME
        override val key = "game:${game.source.name}:${game.key}"
        override val title get() = game.title
        override val aliases get() = game.aliases
        override val subtitle get() = game.platformNote.orEmpty()
    }
}

/** No saved-state or disk serialization. Returning from a work restores only reviewed results. */
internal class OnlineQuery(
    val id: Int, val query: String, val kinds: Set<TodayKind>, val returning: List<OnlineGroup>? = null,
)
internal data class OnlineSourceStatus(
    val id: String, val name: String, val requested: Boolean, val keys: Set<String>?, val problem: String?,
    val route: DownloadRouteSnapshot?, val loading: Boolean, val retryAt: Long? = null,
    val accessDenied: Boolean = false,
) {
    val status get() = when {
        !requested -> "未搜索"
        loading && !keys.isNullOrEmpty() -> "更新中"
        loading -> "查询中"
        accessDenied -> "需确认访问"
        problem != null && !keys.isNullOrEmpty() -> "${keys.size} 项 · 部分失败"
        problem != null -> "失败"
        keys == null -> "等待重试"
        keys.isEmpty() -> "无匹配"
        else -> "${keys.size} 项"
    }
}
internal data class OnlineGroup(
    val kind: TodayKind, val rows: List<OnlineWork>, val loading: Boolean, val error: String? = null,
    val sources: List<OnlineSourceStatus> = emptyList(), val offline: Boolean = false,
    val sourcesChanged: Boolean = false,
)
internal data class OnlineCatalog(
    val groups: List<OnlineGroup>, val refreshSources: (TodayKind) -> Unit, val request: (TodayKind, String?) -> Unit,
)
