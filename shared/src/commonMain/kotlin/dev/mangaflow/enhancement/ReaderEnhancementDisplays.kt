package dev.mangaflow.enhancement

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect

internal enum class ReaderLayerCoverage { OUTSIDE, PENDING, UNCHANGED, ORIGINAL, COMPARISON, SHOWN }

/** One owner per mounted layer, including overlapping old/new layouts during transitions. */
internal class ReaderLayerReceipt(val page: Int, val asset: ReaderEnhancedPage?) {
    val coverage = MutableStateFlow<ReaderLayerCoverage?>(null)

    fun record(value: ReaderLayerCoverage) {
        if (coverage.value != value) coverage.value = value
    }
}

internal class ReaderEnhancementDisplays {
    private val layers = mutableStateMapOf<ReaderLayerReceipt, ReaderLayerCoverage>()

    suspend fun observe(layer: ReaderLayerReceipt) {
        try {
            layer.coverage.collect {
                if (it == null) return@collect
                // Main.immediate can resume a collector inside Canvas. Publish only after that
                // draw, coalescing changes during the same frame and reading the latest result.
                withFrameNanos { }
                layer.coverage.value?.let { latest -> layers[layer] = latest }
            }
        } finally {
            layers.remove(layer)
        }
    }

    fun signal(state: ReaderEnhancementState): EnhancementSignal {
        val pages = state.visiblePages.ifEmpty { setOf(state.currentPage) }
        var visible = 0
        var ready = 0
        var unchanged = 0
        var shown = 0
        var comparing = false
        var original = false
        for (page in pages) {
            val asset = state.assets[page]
            var result: ReaderLayerCoverage? = null
            for ((owner, coverage) in layers) {
                if (owner.page != page || owner.asset != asset) continue
                if (result == null || coverage > result) result = coverage
            }
            if (result == ReaderLayerCoverage.OUTSIDE) continue
            visible++
            if (asset != null) ready++
            when (result) {
                ReaderLayerCoverage.UNCHANGED -> unchanged++
                ReaderLayerCoverage.SHOWN -> shown++
                ReaderLayerCoverage.COMPARISON -> comparing = true
                ReaderLayerCoverage.ORIGINAL -> original = true
                else -> Unit
            }
        }
        return when {
            comparing -> EnhancementSignal.COMPARISON
            shown > 0 && shown == visible -> EnhancementSignal.SHOWN
            shown > 0 -> EnhancementSignal.SOME_PAGES
            original -> EnhancementSignal.ORIGINAL
            unchanged > 0 && unchanged == visible -> EnhancementSignal.UNCHANGED
            ready > 0 && ready == visible -> EnhancementSignal.READY
            else -> EnhancementSignal.ENABLED
        }
    }
}

@Composable
internal fun rememberReaderLayerReceipt(
    displays: ReaderEnhancementDisplays?,
    page: Int,
    asset: ReaderEnhancedPage?,
): ReaderLayerReceipt? {
    if (displays == null || page < 0) return null
    val receipt = remember(displays, page, asset) { ReaderLayerReceipt(page, asset) }
    LaunchedEffect(receipt) { displays.observe(receipt) }
    return receipt
}

@Composable
internal fun readerEnhancementSignal(policy: EnhancementPolicy, state: ReaderEnhancementState): EnhancementSignal {
    if (policy.tier == QualityTier.ORIGINAL) return EnhancementSignal.OFF
    val displays = LocalReaderEnhancementPresentation.current?.displays
    return displays?.signal(state) ?: EnhancementSignal.ENABLED
}
