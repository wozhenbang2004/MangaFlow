package dev.mangaflow.storage

import dev.mangaflow.data.Chapter
import dev.mangaflow.data.Manga
import dev.mangaflow.enhancement.EnhancementPolicy
import dev.mangaflow.enhancement.FrameMode
import dev.mangaflow.enhancement.ImageStyle
import dev.mangaflow.enhancement.PreparationMode
import dev.mangaflow.enhancement.QualityTier
import dev.mangaflow.json.JSONObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ChapterDownloadPostActionTest {
    @Test fun missingDefaultAndOriginalOnlyStayDistinct() {
        val old = JSONObject("""{"schema":1,"workId":"old"}""")
        assertNull(old.readChapterDownloadPostAction())
        old.writeChapterDownloadPostAction(null)
        assertFalse(old.has(CHAPTER_POST_ACTION))
        assertTrue(old.readChapterDownloadPostAction().followsLegacyEnhancement)

        for ((decision, follows) in listOf(ChapterDownloadPostAction.FollowDefaults to true,
                ChapterDownloadPostAction.OriginalOnly to false)) {
            val disk = JSONObject().apply { writeChapterDownloadPostAction(decision) }
            val restored = JSONObject(disk.toString()).readChapterDownloadPostAction()
            assertEquals(decision, restored)
            assertEquals(follows, restored.followsLegacyEnhancement)
        }
    }

    @Test fun explicitPolicyHasOnlyAnOfflineSnapshotAndRoundTripsItsReceipt() {
        val current = EnhancementPolicy(tier = QualityTier.FINE, scale = 2, style = ImageStyle.WEBTOON,
            frameMode = FrameMode.DOUBLE, enhanceAfterDownload = true, cacheMiB = 2048,
            mangaPresetModels = mapOf(QualityTier.FINE to mapOf(ImageStyle.WEBTOON to "chosen"),
                QualityTier.LIGHT to mapOf(ImageStyle.COLOR to "irrelevant")))
        val intent = ChapterDownloadPostAction.Enhance("11111111-2222-3333-4444-555555555555",
            ChapterOfflineRecipe.from(current), "11111111-2222-3333-4444-666666666666")
        val disk = JSONObject().apply { writeChapterDownloadPostAction(intent) }
        val restored = assertIs<ChapterDownloadPostAction.Enhance>(JSONObject(disk.toString()).readChapterDownloadPostAction())
        assertEquals(intent, restored)
        assertFalse(restored.followsLegacyEnhancement)
        val policy = restored.recipe.offlinePolicy()
        assertEquals(setOf(PreparationMode.COMPLETE), policy.preparation)
        assertEquals(mapOf(QualityTier.FINE to mapOf(ImageStyle.WEBTOON to "chosen")), policy.mangaPresetModels)
        assertEquals(FrameMode.ORIGINAL, policy.frameMode)
        assertFalse(policy.enhanceAfterDownload)
        assertFalse(policy.realtimeEnhancementEnabled)
        assertFalse(policy.realtimeInterpolationEnabled)
    }

    @Test fun completedOfflineOwnerRequiresItsExactGenerationReceiptAndFullChapter() {
        val then = "11111111-2222-3333-4444-555555555555"
        val intent = ChapterDownloadPostAction.Enhance(then,
            ChapterOfflineRecipe(QualityTier.BALANCED, 2, ImageStyle.AUTO, null, emptyMap(), 1024))
        val completed = DownloadEntry("one", Manga("work", "漫画", ""), Chapter("chapter", "一话", 0),
            DownloadStatus.COMPLETED, completedPages = 2, totalPages = 2, downloadedBytes = 100, createdAt = 1,
            progress = DownloadProgress(generation = "current"), postAction = intent)
        val owner = ChapterOfflineOwner("one", "current", then)
        assertTrue(owner.matches(completed))
        assertTrue(owner.matches(completed.copy(postAction = intent.copy(acceptedGeneration = then))))
        assertFalse(owner.copy(generation = "previous").matches(completed))
        assertFalse(owner.copy(downloadId = "another").matches(completed))
        assertFalse(owner.copy(receipt = "older").matches(completed))
        assertFalse(owner.matches(completed.copy(completedPages = 1)))
        assertFalse(owner.matches(completed.copy(status = DownloadStatus.PAUSED)))
        val originalOnly = completed.copy(postAction = ChapterDownloadPostAction.OriginalOnly)
        assertFalse(owner.matches(originalOnly))
        assertTrue(owner.copy(receipt = null).matches(originalOnly))
    }

    @Test fun unknownOrMalformedActionDoesNotBecomeLegacyAutomatic() {
        listOf(
            """{"postAction":null}""",
            """{"postAction":{"kind":"future","values":[1,2]}}""",
            """{"postAction":{"kind":"enhance-v1","receipt":"bad","tier":"FINE","scale":2,"cacheMiB":1024,"style":"AUTO"}}""",
            """{"postAction":{"kind":"enhance-v1","receipt":"11111111-2222-3333-4444-555555555555","tier":"FINE","scale":2.5,"cacheMiB":1024,"style":"AUTO"}}""",
        ).forEach { raw ->
            val parsed = assertIs<ChapterDownloadPostAction.Unavailable>(JSONObject(raw).readChapterDownloadPostAction())
            assertFalse(parsed.followsLegacyEnhancement)
            val rewritten = JSONObject("""{"schema":1,"workId":"old"}""").apply { writeChapterDownloadPostAction(parsed) }
            assertEquals("old", rewritten.getString("workId"))
            assertEquals(parsed, JSONObject(rewritten.toString()).readChapterDownloadPostAction())
        }
    }
}
