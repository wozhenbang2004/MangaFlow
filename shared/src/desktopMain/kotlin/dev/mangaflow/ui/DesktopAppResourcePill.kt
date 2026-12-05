package dev.mangaflow.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeveloperBoard
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.mangaflow.experience.PlaybackDeviceReading
import dev.mangaflow.experience.playbackDeviceReadings
import kotlin.math.roundToInt

@Composable
internal fun DesktopAppResourcePill(modifier: Modifier = Modifier) {
    val readings = remember { playbackDeviceReadings() }
    val usage by readings.collectAsState(PlaybackDeviceReading())
    val cpu = usage.cpuPercent?.let { "${it.roundToInt()}%" } ?: "—"
    val gpu = usage.gpu?.percent?.let { "${it.roundToInt()}%" } ?: "—"
    val ram = usage.processWorkingSetBytes?.let { "${it / (1024 * 1024)} MB" } ?: "—"
    val shape = RoundedCornerShape(50)
    val edge = remember {
        Brush.verticalGradient(listOf(Color.White.copy(alpha = .23f), Color.White.copy(alpha = .06f)))
    }
    val glass = remember { Brush.verticalGradient(listOf(Color(0xE5282C35), Color(0xEB101117))) }
    Row(
        modifier.background(glass, shape).border(Dp.Hairline, edge, shape)
            .padding(horizontal = 12.dp, vertical = 5.dp)
            .clearAndSetSemantics { contentDescription = "Kayo 占用，CPU $cpu，GPU $gpu，内存 $ram" },
        horizontalArrangement = Arrangement.spacedBy(13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ResourcePillValue(Icons.Outlined.DeveloperBoard, "CPU", cpu)
        ResourcePillValue(Icons.Outlined.Videocam, "GPU", gpu)
        ResourcePillValue(Icons.Outlined.Memory, "内存", ram)
    }
}

@Composable
private fun ResourcePillValue(icon: ImageVector, label: String, value: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(12.dp), tint = Color(0xFFB7C4D8))
        Text(label, color = Color(0xFFB7C4D8), style = mangaMetricValueStyle(9.sp, 14.sp), maxLines = 1)
        Text(value, color = Color(0xFFF0F3F8), style = mangaMetricValueStyle(10.sp, 14.sp), maxLines = 1)
    }
}
