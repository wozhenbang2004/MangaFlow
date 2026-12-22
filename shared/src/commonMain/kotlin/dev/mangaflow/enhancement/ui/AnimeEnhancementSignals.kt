package dev.mangaflow.enhancement.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.mangaflow.anime.player.ANIME_ENHANCED_FRAME_FRESH_MS
import dev.mangaflow.anime.player.AnimeEnhancementProtectionCause
import dev.mangaflow.anime.player.AnimePlayerState
import dev.mangaflow.anime.player.AnimeVideoEnhancementPhase
import dev.mangaflow.anime.ui.AnimeGlassIcon
import dev.mangaflow.anime.ui.currentEnhancementProtection
import dev.mangaflow.anime.ui.currentPictureSubmission
import dev.mangaflow.enhancement.*
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.monotonicTimeMillis
import dev.mangaflow.platform.platformKind
import dev.mangaflow.ui.motion.MotionIconButton
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

internal data class AnimeEnhancementSignals(val picture: EnhancementSignal, val frames: EnhancementSignal)

// Desktop publishes native statistics once a second. Android reports RIFE progress every
// 600 ms of media; allow more than one sample at reduced playback speed.
private const val OUTPUT_FRESH_MS = 2_200L

private fun AnimePlayerState.pendingSignal(
    requested: Boolean, phase: AnimeVideoEnhancementPhase?, protected: Boolean,
): EnhancementSignal = when {
    !requested -> EnhancementSignal.OFF
    protected -> EnhancementSignal.SUSPENDED
    preEnhanced || hasVideoTracks == false || videoEnhancement.renderedOriginalFallback ||
        phase == AnimeVideoEnhancementPhase.FAILED || phase == AnimeVideoEnhancementPhase.UNAVAILABLE ->
        EnhancementSignal.INACTIVE
    !isPlaying || playbackSuppressed -> EnhancementSignal.PAUSED
    else -> EnhancementSignal.WAITING
}

private data class AnimeSignalSample(
    val idle: AnimeEnhancementSignals,
    val timeline: Long,
    val pictureUntil: Long = 0L,
    val motionUntil: Long = 0L,
    val interpolatedOutputs: Long? = null,
)

private fun AnimePlayerState.signalSample(
    sessionKey: String, pictureOn: Boolean, framesOn: Boolean,
): AnimeSignalSample {
    val effect = videoEnhancement
    val motion = realtimeMotion
    val protection = currentEnhancementProtection()
    val idle = AnimeEnhancementSignals(
        pendingSignal(pictureOn, effect.phase,
            protection?.picture == true && protection.cause != AnimeEnhancementProtectionCause.GPU_BUDGET),
        pendingSignal(framesOn, motion?.phase, protection?.motion == true),
    )
    if (assetKey == null || animeEnhancementSessionKey(this) != sessionKey || firstFrameRendered == false ||
        frameMetrics?.outputFps?.let { it.isFinite() && it > 0.0 } != true) {
        return AnimeSignalSample(idle, timelineGeneration)
    }
    val picture = idle.picture == EnhancementSignal.WAITING
    val frames = idle.frames == EnhancementSignal.WAITING && motion?.phase == AnimeVideoEnhancementPhase.ACTIVE
    if (platformKind == PlatformKind.DESKTOP) {
        val native = nativeVideoStatistics ?: return AnimeSignalSample(idle, timelineGeneration)
        val until = native.sampledAtMillis + OUTPUT_FRESH_MS
        // ACTIVE on desktop is backed by shader passes or a live filter receipt with advancing PTS.
        val spatial = picture && effect.phase == AnimeVideoEnhancementPhase.ACTIVE &&
            ((effect.shaderScale ?: 0) > 0 || native.confirmedSpatialOutputSize != null)
        val interpolated = frames && motion?.graphFps?.let { it.isFinite() && it > 0.0 } == true
        return AnimeSignalSample(idle, timelineGeneration, if (spatial) until else 0L, if (interpolated) until else 0L)
    }
    val pictureUntil = when (if (picture) currentPictureSubmission()?.prepared else null) {
        true -> preparedVideoWindow?.lastUsedAt?.plus(1_000L)
        false -> effect.observation?.lastSubmittedAtMillis?.plus(ANIME_ENHANCED_FRAME_FRESH_MS)
        null -> null
    }
    return AnimeSignalSample(idle, timelineGeneration, pictureUntil ?: 0L,
        interpolatedOutputs = motion?.outputInterpolatedFrames?.takeIf { frames && it >= 0L })
}

/** Emit only semantic changes. A stalled player expires once without a permanent polling job. */
@Composable
internal fun animeEnhancementSignals(
    observations: State<AnimePlayerState>, sessionKey: String, policy: EnhancementPolicy,
): AnimeEnhancementSignals {
    val pictureOn = policy.realtimeEnhancementEnabled && policy.tier != QualityTier.ORIGINAL
    val framesOn = policy.realtimeInterpolationEnabled && policy.frameMode != FrameMode.ORIGINAL
    val initial = remember(pictureOn, framesOn) {
        AnimeEnhancementSignals(if (pictureOn) EnhancementSignal.WAITING else EnhancementSignal.OFF,
            if (framesOn) EnhancementSignal.WAITING else EnhancementSignal.OFF)
    }
    if (!pictureOn && !framesOn) return initial
    // Changing one switch must not clear the other stream's receipt or restart its pulse.
    val requested by rememberUpdatedState(initial)
    var signals by remember(observations, sessionKey) { mutableStateOf(initial) }
    LaunchedEffect(observations, sessionKey) {
        var preceding: AnimeSignalSample? = null
        var releasedUntil = 0L
        snapshotFlow {
            observations.value.signalSample(sessionKey, requested.picture.enabled, requested.frames.enabled)
        }.collectLatest { sample ->
            // Android's counter is cumulative. Opening the controls, seeking, resuming or
            // rebuilding a graph must not resurrect old output or count generated-only frames.
            val count = sample.interpolatedOutputs
            val last = preceding?.takeIf { it.timeline == sample.timeline }?.interpolatedOutputs
            if (count == null || last == null || count < last) releasedUntil = 0L
            else if (count > last) releasedUntil = monotonicTimeMillis() + OUTPUT_FRESH_MS
            preceding = sample
            val motionUntil = maxOf(releasedUntil, sample.motionUntil)
            while (true) {
                val now = monotonicTimeMillis()
                val picture = sample.pictureUntil > now
                val frames = motionUntil > now
                signals = AnimeEnhancementSignals(
                    if (!picture) sample.idle.picture else if (platformKind == PlatformKind.ANDROID)
                        EnhancementSignal.SUBMITTED else EnhancementSignal.OUTPUT,
                    if (frames) EnhancementSignal.OUTPUT else sample.idle.frames,
                )
                if (!picture && !frames) break
                val expiry = minOf(if (picture) sample.pictureUntil else Long.MAX_VALUE,
                    if (frames) motionUntil else Long.MAX_VALUE)
                delay(expiry - now)
            }
        }
    }
    return AnimeEnhancementSignals(
        if (signals.picture.enabled == pictureOn) signals.picture else initial.picture,
        if (signals.frames.enabled == framesOn) signals.frames else initial.frames,
    )
}

@Composable
internal fun AndroidAnimeEnhancementButton(
    observations: State<AnimePlayerState>, sessionKey: String, onClick: () -> Unit,
) {
    val context = LocalMangaContext.current
    val center = remember(context) { EnhancementCenter.get(context) }
    val defaults by center.settings.state.collectAsStateWithLifecycle()
    val sessions by center.settings.sessions.collectAsStateWithLifecycle()
    val policy = remember(center, defaults, sessions, sessionKey) {
        center.settings.policy(EnhancementContent.ANIME, sessionKey)
    }
    val signals = animeEnhancementSignals(observations, sessionKey, policy)
    val picture = if (signals.picture.enabled) signals.picture.label else "已关闭"
    val frames = if (signals.frames.enabled) signals.frames.label else "已关闭"
    val label = "画质与补帧，画质$picture，补帧$frames"
    Box {
        MotionIconButton(onClick = onClick, modifier = Modifier.size(44.dp), tooltip = label, releaseAccent = false) {
            AnimeGlassIcon(Icons.Outlined.AutoAwesome, label, Modifier.size(20.dp))
        }
        // A submitted image and released interpolation frames are separate observations.
        EnhancementReceipt(signals.picture, Modifier.align(Alignment.TopEnd).padding(2.dp))
        EnhancementReceipt(signals.frames, Modifier.align(Alignment.BottomEnd).padding(2.dp), frames = true)
    }
}
