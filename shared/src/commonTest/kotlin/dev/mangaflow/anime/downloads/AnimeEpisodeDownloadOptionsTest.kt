package dev.mangaflow.anime.downloads

import dev.mangaflow.enhancement.FrameMode
import dev.mangaflow.enhancement.FrameQuality
import dev.mangaflow.enhancement.engine.EngineContent
import dev.mangaflow.enhancement.engine.EngineDescriptor
import dev.mangaflow.enhancement.engine.EngineInventory
import dev.mangaflow.enhancement.engine.EngineModel
import dev.mangaflow.enhancement.engine.EngineReadiness
import dev.mangaflow.enhancement.engine.EngineVideoContainer
import dev.mangaflow.enhancement.engine.EnhancementEngineIds
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class AnimeEpisodeDownloadOptionsTest {
    @Test
    fun signedGenericMediaCanBeTriedButDeclaredManifestsAndNonMp4Cannot() {
        assertTrue(mayBeSingleMp4ForOfflineEnhancement(null, "https://media.example.test/play?token=test"))
        assertTrue(mayBeSingleMp4ForOfflineEnhancement("application/octet-stream", "stream"))
        assertTrue(mayBeSingleMp4ForOfflineEnhancement("application/force-download", "stream"))
        assertTrue(mayBeSingleMp4ForOfflineEnhancement("video/x-m4v", "source.m4v"))
        assertTrue(mayBeSingleMp4ForOfflineEnhancement(null, "source.m4v"))
        assertTrue(mayBeSingleMp4ForOfflineEnhancement("Video/MP4; codecs=avc1", "stream"))
        assertFalse(mayBeSingleMp4ForOfflineEnhancement("video/webm", "stream"))
        assertFalse(mayBeSingleMp4ForOfflineEnhancement("application/vnd.apple.mpegurl", "stream"))
        assertFalse(mayBeSingleMp4ForOfflineEnhancement("application/octet-stream", "source.m3u8?token=test"))
        assertFalse(mayBeSingleMp4ForOfflineEnhancement(null, "source.mpd"))
    }

    @Test
    fun androidBalancedAndFineKeepSeparatePoliciesEvenWithOneWeight() {
        val output = EngineDescriptor(EnhancementEngineIds.ANDROID_VIDEO_ONNX, "Offline MP4", "test", "test", "",
            EngineReadiness.BUILT_IN, "", setOf(1), setOf(EngineContent.VIDEO), supportsInterpolation = true,
            videoOutput = EngineVideoContainer.MP4)
        val weight = EngineModel("one-weight", EnhancementEngineIds.ANDROID_RIFE, "RIFE 4.22", "rife_v4.22.onnx",
            "test", 1, setOf(EngineContent.VIDEO), "test", "4.22", 1)
        val choices = EngineInventory(listOf(output), frameModels = listOf(weight)).animeOfflineDownloadChoices(true, true)
        assertEquals(listOf(FrameQuality.BALANCED, FrameQuality.FINE), choices.framesFor(null).map { it.quality })
        assertTrue(choices.framesFor(null).all { it.model.id == weight.id })
        for (quality in listOf(FrameQuality.BALANCED, FrameQuality.FINE)) {
            val policy = assertNotNull(choices.policy(AnimeEpisodeDownloadChoice.Enhance(null, FrameMode.DOUBLE, quality)))
            assertEquals(quality, policy.frameQuality)
        }
    }
}
