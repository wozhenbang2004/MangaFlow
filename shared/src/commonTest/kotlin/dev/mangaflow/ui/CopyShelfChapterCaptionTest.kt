package dev.mangaflow.ui

import dev.mangaflow.data.Chapter
import dev.mangaflow.data.Manga
import dev.mangaflow.data.MangaDetail
import kotlin.test.Test
import kotlin.test.assertEquals

class CopyShelfChapterCaptionTest {
    @Test
    fun restoresScreenshotLabelsWhenTheOriginalBytesSurvived() {
        assertEquals("第251話", copyShelfChapterCaption("ç¬¬251è©±"))
        assertEquals("第01話", copyShelfChapterCaption("ç¬¬01è©±"))
        assertEquals("第2卷", copyShelfChapterCaption("ç¬¬2å\u008d·"))
        assertEquals("第2話 – 番外", copyShelfChapterCaption("ç¬¬2è©± â€“ ç•ªå¤–"))
    }

    @Test
    fun doesNotInventALostVolumeOrReadUnrelatedRecords() {
        val broken = "ç¬¬2å\uFFFD·"
        assertEquals("已保存章节", copyShelfChapterCaption(broken))
        assertEquals("卷二・特別篇", copyShelfChapterCaption(broken) { "卷二・特別篇" })
        assertEquals("已保存章节", copyShelfChapterCaption(broken) { broken })
    }

    @Test
    fun leavesReadableAndUnrelatedChapterTitlesUntouched() {
        for (title in listOf("第01卷", "第1.1話", "Pokémon – Café", "鋼の錬金術師", "ç¬¬not a number", "")) {
            assertEquals(title, copyShelfChapterCaption(title) { error("No lookup for a readable title") })
        }
    }

    @Test
    fun onlyUsesTheExactNativeChapterFromTheSameWork() {
        val manga = Manga("copy-slug", "作品", "")
        val chapter = Chapter("00000000-0000-1000-8000-000000000001", "第二卷", 1)
        val cached = MangaDetail(manga, listOf(chapter))
        assertEquals("第二卷", exactCopyShelfChapterTitle(cached, manga.id, chapter.id))
        assertEquals(null, exactCopyShelfChapterTitle(cached, "other-slug", chapter.id))
        assertEquals(null, exactCopyShelfChapterTitle(cached, manga.id, "another-id"))
        assertEquals(null, exactCopyShelfChapterTitle(cached.copy(chapters = listOf(chapter, chapter)), manga.id, chapter.id))
        assertEquals(null, exactCopyShelfChapterTitle(
            cached.copy(chapters = listOf(chapter.copy(sourceMangaId = "other-slug"))), manga.id, chapter.id))
    }
}
