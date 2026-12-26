package dev.mangaflow.galgame

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.MotionTextButton

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GalLocalOverview(
    game: GalGame,
    library: GalGameLibrary,
    mode: GalEntryMode,
    busy: Boolean,
    record: GalRecordState,
    onDismiss: () -> Unit,
    onEdit: () -> Unit,
    onRelocate: () -> Unit,
    onPlay: () -> Unit,
    onFind: () -> Unit,
) {
    val recordChanged = record.changed
    val savingRecord = record.saving
    var confirm by remember(game.id) { mutableStateOf(false) }
    val enabled = !busy && !savingRecord && !recordChanged
    val retryInstall = mode == GalEntryMode.MISSING && game.storedGalOnlineGame() != null
    val configure = mode == GalEntryMode.CONFIGURE || mode == GalEntryMode.MISSING && !retryInstall
    val launchLabel = when {
        retryInstall -> "查看安装"
        configure -> if (game.folderUri == null) "管理游戏" else "选择运行方式"
        mode == GalEntryMode.READY && !game.hasGalLaunchTarget() && game.browserPlayable -> "网页版游玩"
        else -> mode.title(game)
    }
    GalPanel("本机作品", onDismiss = { if (record.changed) confirm = true else if (!record.saving) onDismiss() },
        dismissEnabled = !busy && !savingRecord, maximumWidth = 920.dp,
        supportingContent = {
            GalLibraryRecordControls(game, library, record, enabled = !busy)
            if (recordChanged && !savingRecord) Text("保存游玩记录后可继续启动或编辑作品。", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            GalSaveControls(game, library, enabled = !busy && !savingRecord)
            GalWalkthroughControls(game.onlineSource, game.onlinePage)
            GalTrackingControls(game, library, enabled = !busy && !savingRecord)
        },
        footer = {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp),
                itemVerticalAlignment = Alignment.CenterVertically) {
                MotionButton(onClick = if (configure) onEdit else onPlay,
                    enabled = enabled && (mode.playable || configure || retryInstall)) {
                    if (mode.playable) {
                        Icon(Icons.Outlined.PlayArrow, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(5.dp))
                    }
                    Text(launchLabel, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                if (!configure) MotionTextButton(onClick = onEdit, enabled = enabled) {
                    Icon(Icons.Outlined.Edit, null, Modifier.size(17.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("编辑作品")
                }
            }
        }) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val showCover = !game.cover.isNullOrBlank() || !game.artwork.isNullOrBlank()
            val wide = maxWidth >= 292.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically) {
                if (showCover && wide) GalRecordPreview(game.cover, "作品封面",
                    Modifier.width(96.dp).height(136.dp), game.artwork)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(game.title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                    Text(listOfNotNull("已隐藏".takeIf { game.hidden }, galLibraryLocationLabel(game),
                        game.engine.takeUnless { it == GalEngine.UNKNOWN }?.title,
                        resolveGalRunner(game).takeUnless { it == GalRunner.AUTO }?.title).distinct().joinToString(" · "),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    galActivityLabel(game, GalRecentScope.ALL)?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                    if (mode == GalEntryMode.MISSING) Text(mode.label, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        if (game.folderUri != null) {
            Text(listOfNotNull(game.locationTitle(), game.onlineSource?.title).joinToString(" · "),
                style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { heading() })
            Text(game.locationDetail(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            game.executable?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
            MotionTextButton(onClick = onRelocate, enabled = enabled && !library.isStarting(game.id) &&
                game.id !in library.activeSessions && !hasLiveGalHost(game.id)) {
                Text(if (game.hasWindowsFolder) "重新定位游戏目录" else "重新授权或定位目录")
            }
        }
        if (game.synopsis.isNotBlank()) {
            var expanded by remember(game.id) { mutableStateOf(false) }
            var clipped by remember(game.id, game.synopsis) { mutableStateOf(false) }
            Text(game.synopsis, style = MaterialTheme.typography.bodyMedium, maxLines = if (expanded) Int.MAX_VALUE else 4,
                overflow = TextOverflow.Ellipsis, onTextLayout = { if (!expanded) clipped = it.hasVisualOverflow })
            if (clipped || expanded) MotionTextButton(onClick = { expanded = !expanded }) {
                Text(if (expanded) "收起简介" else "展开简介")
            }
        }
        if (game.requestedRunner != null || game.lastHostSession != null) GalLastHostDetails(game)
        MotionTextButton(onClick = onFind, enabled = enabled) { Text("查找资源与其他版本") }
    }
    if (confirm) GalDiscardChanges("游玩记录", onCancel = { confirm = false }, onDiscard = {
        confirm = false
        if (!busy && !record.saving) {
            record.draft = null
            onDismiss()
        }
    })
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GalDiscardChanges(section: String, onCancel: () -> Unit, onDiscard: () -> Unit) {
    GalPanel("放弃未保存的修改？", onCancel, maximumWidth = 440.dp) {
        Text("对${section}的修改尚未保存。返回编辑后可以继续修改或保存。")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), itemVerticalAlignment = Alignment.CenterVertically) {
            MotionButton(onClick = onCancel) { Text("继续编辑") }
            MotionTextButton(onClick = onDiscard) { Text("放弃修改", color = MaterialTheme.colorScheme.error) }
        }
    }
}
