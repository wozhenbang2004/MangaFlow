package dev.mangaflow.ui.glass

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Replay
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import dev.mangaflow.ui.motion.BackHandler
import androidx.compose.ui.text.style.TextOverflow
import dev.mangaflow.ui.motion.motionFocusVisible
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.rememberHazeState
import dev.mangaflow.ui.motion.MotionTabTreatment
import dev.mangaflow.ui.motion.MotionTabs
import dev.mangaflow.ui.SettingsDisclosure
import dev.mangaflow.ui.LocalReplayOpening
import dev.mangaflow.ui.SettingsChoices
import dev.mangaflow.ui.SettingsToggle
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.MangaMotion
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.motion.motionPress

@Composable
internal fun InterfaceGradientSettings(expanded: Boolean, onToggle: () -> Unit, wallpaper: Boolean,
    header: Modifier = Modifier) {
    val preference = LocalInterfaceGradient.current ?: return
    val tone = preference.tone
    val depth = preference.depth
    val changed = tone != InterfaceTone.MIST || depth != WashDepth.LOW
    val colors = MaterialTheme.colorScheme
    val showSkins = LocalSkinPainter.current != null
    val replay = LocalReplayOpening.current
    // V54 blossom: hover is private to the sample. Only a click changes preferences.
    val solid = LocalGlassFinish.current == GlassFinish.SOLID
    val allowSample = expanded && !solid && platformKind == PlatformKind.DESKTOP
    var sampleTone by remember(allowSample, tone) { mutableStateOf<InterfaceTone?>(null) }
    // The pointer can be over a swatch while keyboard focus remains elsewhere.
    if (allowSample) BackHandler(sampleTone != null) { sampleTone = null }
    SettingsDisclosure(if (showSkins || replay != null) "主题与配色" else "渐变配色", "${tone.label} · ${depth.label}", Icons.Outlined.Palette, expanded,
        onToggle, headerModifier = header, modified = changed) {
        if (replay != null) {
            MotionTextButton(onClick = replay, enabled = expanded) {
                Icon(Icons.Outlined.Replay, null, Modifier.size(17.dp))
                Text("重播开场", Modifier.padding(start = 6.dp))
            }
        }
        if (showSkins) {
            PersonaChoices(preference)
            if (tone.illustration != null) {
                val options = preference.persona
                SettingsChoices(PersonaLevel.entries.map { it to it.label }, options.level) {
                    preference.configure(options.copy(level = it))
                }
                val expressive = options.level != PersonaLevel.CLEAN
                SettingsToggle("角色立绘", options.artwork, Icons.Outlined.Image, enabled = expressive) {
                    preference.configure(options.copy(artwork = it))
                }
                SettingsToggle("环境光效", options.ambient, Icons.Outlined.AutoAwesome,
                    enabled = expressive && LocalMotionEnabled.current) {
                    preference.configure(options.copy(ambient = it))
                }
                if (platformKind == PlatformKind.DESKTOP) SettingsToggle("圆球跟随指针", options.pointer,
                    Icons.Outlined.TouchApp, enabled = expressive && LocalMotionEnabled.current) {
                    preference.configure(options.copy(pointer = it))
                }
                val cue = rememberPersonaCue()
                if (LocalPersonaCue.current != null) SettingsToggle("导航按压与切换音效", options.sound, Icons.Outlined.VolumeUp) {
                    preference.configure(options.copy(sound = it))
                    if (it) cue()
                }
                Text("基础配色", style = MaterialTheme.typography.titleSmall)
            }
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
            val columns = when {
                maxWidth >= 600.dp * scale -> 8
                maxWidth >= 228.dp * scale -> 4
                else -> 2
            }
            Column(Modifier.fillMaxWidth().selectableGroup(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                InterfaceTone.entries.filter { it.illustration == null }.chunked(columns).forEach { row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        row.forEach { choice ->
                    ToneChoice(choice, choice == tone, Modifier.weight(1f), allowSample,
                        onPreview = { hovering ->
                            if (hovering) sampleTone = choice else if (sampleTone == choice) sampleTone = null
                        }) { preference.select(choice) }
                        }
                    }
                }
            }
        }
        if (!solid) {
            // This sample uses the same light sources as the workspace. It stays visible
            // when the user's photo or video overrides the background.
            val sample = rememberHazeState()
            val glass = LocalDesktopLiveGlass.current
            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))) {
                // Capture the swatch itself below the moving lens. Text and hit areas are siblings.
                Box(Modifier.matchParentSize().mangaHazeSource(sample)
                    .background(if (glass) colors.surface else colors.background)
                    .interfaceWash(glass = glass, preview = true, previewTone = sampleTone))
                Column(Modifier.fillMaxWidth().padding(start = 6.dp, end = 6.dp, bottom = 6.dp)) {
                    Row(Modifier.fillMaxWidth().padding(start = 8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(sampleTone?.let { "试色 · ${it.label}" } ?: "渐变浓度", Modifier.weight(1f),
                            style = MaterialTheme.typography.titleSmall, color = colors.onSurface,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        MotionTextButton({ preference.select(InterfaceTone.MIST, WashDepth.LOW) }, enabled = changed) {
                            Text("恢复默认")
                        }
                    }
                    MotionTabs(selected = depth.ordinal, labels = WashDepth.entries.map { it.label },
                        onSelect = { preference.select(nextDepth = WashDepth.entries[it]) },
                        modifier = Modifier.fillMaxWidth(), selectionBackdrop = sample,
                        foreground = colors.onSurface, muted = colors.onSurfaceVariant,
                        track = colors.onSurface.copy(alpha = .055f), indicator = colors.surface,
                        role = Role.RadioButton, controlHeight = 48.dp, fullWidthIndicator = true,
                        treatment = MotionTabTreatment.Capsule, selectedFontWeight = FontWeight.SemiBold,
                        unselectedFontWeight = FontWeight.Normal)
                }
            }
        } else if (changed) {
            MotionTextButton({ preference.select(InterfaceTone.MIST, WashDepth.LOW) }) { Text("恢复默认") }
        }
        val note = when {
            solid -> "系统已减少透明效果或启用高对比，保留配色选择。"
            wallpaper -> "壁纸优先显示。选中的颜色仍用于按钮和页签。"
            else -> null
        }
        if (note != null) Text(note, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
    }
}

@Composable
private fun ToneChoice(item: InterfaceTone, selected: Boolean, modifier: Modifier, allowSample: Boolean,
    onPreview: (Boolean) -> Unit, choose: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val source = remember(item) { MutableInteractionSource() }
    if (allowSample && !selected) {
        val hover by source.collectIsHoveredAsState()
        val focus = motionFocusVisible(source.collectIsFocusedAsState().value)
        val previewNow by rememberUpdatedState(onPreview)
        LaunchedEffect(hover, focus) { previewNow(hover || focus) }
        DisposableEffect(item) { onDispose { previewNow(false) } }
    }
    val brush = remember(item) { Brush.linearGradient(listOf(item.start, item.end)) }
    val fraction = animateFloatAsState(if (selected) 1f else 0f,
        if (LocalMotionEnabled.current) spring(MangaMotion.SwitchDamping, MangaMotion.SwitchStiffness)
        else snap(), label = "tone-selection")
    Column(modifier.clip(RoundedCornerShape(12.dp)).selectable(selected = selected,
        interactionSource = source, indication = null, role = Role.RadioButton, onClick = choose)
        .motionPress(source, pressedScale = .95f).padding(3.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(Modifier.fillMaxWidth().height(36.dp).graphicsLayer {
            scaleX = .93f + .07f * fraction.value
            scaleY = .89f + .11f * fraction.value
        }.background(brush, RoundedCornerShape(9.dp)), contentAlignment = Alignment.Center) {
            Box(Modifier.size(21.dp).graphicsLayer {
                alpha = fraction.value.coerceIn(0f, 1f)
                scaleX = .6f + .4f * fraction.value
                scaleY = scaleX
                rotationZ = (fraction.value - 1f) * 24f
            }.background(item.lightInk, CircleShape), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.Check, null, Modifier.size(14.dp), tint = Color.White)
            }
        }
        Text(item.label, color = if (selected) colors.primary else colors.onSurfaceVariant,
            style = MaterialTheme.typography.labelMedium, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
    }
}
