package dev.mangaflow.ui.glass

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.mangaflow.platform.storage.Preferences
import dev.mangaflow.ui.SettingsChoices

enum class DesktopGlassMaterial(val label: String) {
    CLEAR("清透"),
    FROSTED("磨砂"),
}

class DesktopGlassAppearance(private val preferences: Preferences) {
    var material by mutableStateOf(DesktopGlassMaterial.entries.firstOrNull {
        it.name == preferences.getString("glass_material")
    } ?: DesktopGlassMaterial.CLEAR)
        private set

    fun select(value: DesktopGlassMaterial) {
        if (value == material) return
        if (preferences.edit().putString("glass_material", value.name).commit()) material = value
    }
}

val LocalDesktopGlassAppearance = staticCompositionLocalOf<DesktopGlassAppearance?> { null }

@Composable
internal fun DesktopGlassMaterialSettings(modifier: Modifier = Modifier) {
    val appearance = LocalDesktopGlassAppearance.current ?: return
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("玻璃材质", style = MaterialTheme.typography.titleSmall)
        SettingsChoices(DesktopGlassMaterial.entries.map { it to it.label }, appearance.material, appearance::select)
    }
}
