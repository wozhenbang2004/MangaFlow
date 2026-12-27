package dev.mangaflow.galgame

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.mangaflow.ui.GameAgendaInfo
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.motion.rememberTabLabelPixels

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GalLocalOverview(
    game: GalGame,
    library: GalGameLibrary,
    mode: GalEntryMode,
    busy: Boolean,
    record: GalRecordState,
    locationIssue: String?,
    onlineEnabled: Boolean,
    catalogSource: GalSource?,
    release: GameAgendaInfo?,
    onRelease: () -> Unit,
    onCatalog: () -> Unit,
    onDismiss: () -> Unit,
    onEdit: () -> Unit,
    onRelocate: () -> Unit,
    onPlay: () -> Unit,
    onFind: () -> Unit,
) {
    val recordChanged = record.changed
    val savingRecord = record.saving
    var confirm by remember(game.id, game.addedAt) { mutableStateOf(false) }
    var showProfile by remember(game.id, game.addedAt) { mutableStateOf(false) }
    val enabled = !busy && !savingRecord && !recordChanged && !showProfile && !confirm
    val retryInstall = remember(mode, onlineEnabled, catalogSource, game) {
        mode == GalEntryMode.MISSING && onlineEnabled && (catalogSource != null ||
            game.storedGalOnlineGame()?.let { it.validWorkPage() && !game.hasOnlineIdConflict(it) } == true)
    }
    val configure = mode == GalEntryMode.CONFIGURE || mode == GalEntryMode.MISSING && !retryInstall ||
        !onlineEnabled && mode == GalEntryMode.READY && !game.hasGalLaunchTarget()
    val launchLabel = when {
        retryInstall -> "查看安装版本"
        configure -> if (game.folderUri == null) "管理游戏" else "选择运行方式"
        else -> mode.title(game)
    }
    val launchIcon = when {
        retryInstall -> Icons.Outlined.Layers
        configure -> Icons.Outlined.Tune
        else -> mode.glyph(game)
    }
    GalPanel("本机作品", onDismiss = { if (record.changed) confirm = true else if (!record.saving) onDismiss() },
        dismissEnabled = !busy && !savingRecord && !showProfile, maximumWidth = 1056.dp,
        supportingContent = {
            Text("记录与攻略", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall)
            if (release != null) Text(release.summary, style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            GalLibraryRecordControls(game, library, record, enabled = !busy && !showProfile) {
                if (release != null && release.work.source != catalogSource) MotionTextButton(onClick = onRelease,
                    enabled = enabled) { Text("查看${release.work.source.title}发售资料") }
                if (catalogSource != null) MotionTextButton(onClick = onCatalog, enabled = enabled) {
                    Text("查看${catalogSource.title}资料")
                }
            }
            if (recordChanged && !savingRecord) Text("保存游玩记录后可继续启动或编辑作品。", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (game.id in library.failedPlaytimes) GalLastPlaySummary(game, library, enabled)
            if (onlineEnabled) GalWalkthroughControls(game.onlineSource, game.onlinePage)
            GalTrackingControls(game, library, enabled = !busy && !savingRecord)
        },
        footer = {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val style = MaterialTheme.typography.labelLarge
                val widths = rememberTabLabelPixels(listOf(launchLabel, "编辑作品"), style.fontSize,
                    FontWeight.SemiBold, FontWeight.Medium, style)
                val tight = maxWidth < with(LocalDensity.current) { widths.sum().toDp() } + 152.dp
                val primarySpace = maxWidth - if (configure) 0.dp else 56.dp
                val roomForIcon = primarySpace >= with(LocalDensity.current) { widths.first().toDp() } + 48.dp
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically) {
                    // A late installation check must not convert a held press into a launch.
                    key(game.id, game.addedAt, mode, retryInstall, configure, launchLabel) {
                        MotionButton(onClick = when {
                            retryInstall -> onFind
                            configure -> onEdit
                            else -> onPlay
                        }, modifier = if (tight) Modifier.weight(1f) else Modifier,
                            contentPadding = PaddingValues(horizontal = if (tight) 10.dp else 20.dp, vertical = 9.dp),
                            enabled = enabled && (mode.playable || configure || retryInstall)) {
                            if (roomForIcon) {
                                Icon(launchIcon, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                            }
                            Text(launchLabel, maxLines = 2, style = style, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    if (!configure && tight) {
                        MotionIconButton(onClick = onEdit, enabled = enabled, tooltip = "编辑作品") {
                            Icon(Icons.Outlined.Edit, "编辑作品", Modifier.size(20.dp))
                        }
                    } else if (!configure) MotionTextButton(onClick = onEdit, enabled = enabled) {
                        Icon(Icons.Outlined.Edit, null, Modifier.size(17.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("编辑作品")
                    }
                }
            }
        }) {
        GalLocalIdentity(game, onlineEnabled, profileVisible = showProfile, enabled = !busy && !confirm && !savingRecord,
            onOpen = { showProfile = true },
            onDismiss = { showProfile = false }) {
            GalEditionSummary(game, mode, 1, library, enabled, local = true,
                onOpen = onFind.takeIf { onlineEnabled && !retryInstall })
            GalEditionActions(library, game, enabled) {
                !record.changed && !record.saving && !confirm && !showProfile &&
                    library.items?.any { it == game } == true
            }
        }
        library.recentSettlement(game)?.nonZeroExit?.let { code ->
            Text("上次进程退出码 · ${code.galExitLabel()}", color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.titleSmall)
            Text(code.galExitAdvice(), style = MaterialTheme.typography.bodySmall)
            if (game.saveFolderUri != null)
                Text("如需回退，请先在「管理存档」核对备份时间和文件差异。", style = MaterialTheme.typography.bodySmall)
        }
        if (game.folderUri != null || game.pspDocumentUri != null || game.androidPackageName != null) {
            Text("启动位置",
                style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { heading() })
            Text(game.androidPackageName ?: if (game.pspDocumentUri != null) "本机 PSP 文件" else game.locationDetail(),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            game.executable?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
            if (locationIssue != null) Text(locationIssue, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error)
            val idle = enabled && !library.isStarting(game.id) && game.id !in library.activeSessions && !hasLiveGalHost(game.id)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                val checks = GalEntryCheckButton(library, listOf(game), idle)
                if (game.folderUri != null) MotionTextButton(onClick = onRelocate, enabled = idle && !checks.running) {
                    Text(if (game.hasWindowsFolder) "重新定位游戏目录" else "重新授权或定位目录")
                }
                GalEntryCheckResult(checks, game)
            }
        }
        if (game.requestedRunner != null || game.lastHostSession != null || game.id in library.pendingHostWrites)
            GalLastHostDetails(game, library)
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
