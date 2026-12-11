package dev.mangaflow.enhancement.engine

import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class AnimeJaNaiReceiptTest {
    @Test
    fun readsNumberedModelReceiptsFromPinnedNativeFilter() {
        val directory = Files.createTempDirectory("animejanai-receipt").toFile()
        DesktopAnimeJaNai.FilterSession(
            directory, "@video", "animejanai", directory.resolve("stats.log"),
            "2x_AnimeJaNai_HD_V3.1_Performance_SPANF3_b5f48_unshuffle_fp16", 2, false,
            4221, "rife_v4.22_lite", true,
        ).use { session ->
            val stats = """
                GPU: NVIDIA GeForce RTX 5060
                Original Video Resolution: 1920x1080;    Original Video FPS: 23.976
                1. Native kernels: rife_v4.22_lite (4 blocks, scales 8/4/2/1, 4 feature channels)
                2. Padded to 1920x1088, applied RIFE v4221 Interpolation 2.000x, cropped back to 1920x1080;    New Video FPS: 47.952
                3. Native kernels: 2x_AnimeJaNai_HD_V3.1_Performance_SPANF3_b5f48_unshuffle_fp16 (18 kernels)
                4. Applied Model: 2x_AnimeJaNai_HD_V3.1_Performance_SPANF3_b5f48_unshuffle_fp16;    New Video Resolution: 3840x2160
            """.trimIndent()
            val receipt = assertNotNull(session.receipt(stats, 1920, 1080))
            assertEquals(DesktopAnimeJaNai.ExecutionBackend.CUDA_KERNELS, receipt.motion)
            assertEquals(DesktopAnimeJaNai.ExecutionBackend.CUDA_KERNELS, receipt.spatial)
            assertNull(session.receipt(stats, 1280, 720))
            val otherMotion = assertNotNull(session.receipt(stats.replace("v4221 Interpolation", "v422 Interpolation"),
                1920, 1080))
            assertNull(otherMotion.motion)
        }
    }
}
