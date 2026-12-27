package dev.mangaflow.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.mangaflow.background.WebDavOperationDraft
import dev.mangaflow.net.DownloadRouteException
import dev.mangaflow.storage.ReadingBackupFailure
import dev.mangaflow.storage.ReadingBackupPart
import dev.mangaflow.storage.WebDavOverwriteReview
import kotlinx.coroutines.CancellationException

/** The read is owned by this visible confirmation step. Only the final, explicit write
 * is transferred to the background operation owner. No preview or credentials are saved. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ColumnScope.WebDavUploadBody(
    target: WebDavOperationDraft, revision: Long, active: Boolean, compactHeight: Boolean,
    compare: suspend (WebDavOperationDraft, Set<ReadingBackupPart>) -> WebDavOverwriteReview,
    dismiss: () -> Unit,
    submit: (WebDavOverwriteReview?, Set<ReadingBackupPart>) -> Unit,
) {
    var parts by remember { mutableStateOf(ReadingBackupPart.entries.toSet()) }
    val selected = parts
    var replace by remember(selected) { mutableStateOf(false) }
    var confirmed by remember(selected) { mutableStateOf(false) }
    var comparing by remember(selected, replace) { mutableStateOf(false) }
    var comparison by remember(selected, replace) { mutableStateOf<WebDavOverwriteReview?>(null) }
    var issue by remember(selected, replace) { mutableStateOf<String?>(null) }
    val reviewed = comparison
    val connected = revision == target.revision
    val editable = active && connected && !comparing
    val colors = MaterialTheme.colorScheme
    if (comparing && connected && active) LaunchedEffect(target, selected, revision) {
        try {
            comparison = compare(target, selected)
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: ReadingBackupFailure) { issue = failure.reason }
        catch (_: DownloadRouteException) { issue = "请检查 WebDAV 下载线路后再对照。" }
        catch (_: Exception) { issue = "未能对照远端版本。尚未上传，可更改文件名后另存。" }
        finally { comparing = false }
    }

    val actions: @Composable () -> Unit = {
        FlowRow(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp,
            androidx.compose.ui.Alignment.End)) {
            TextButton(onClick = { if (reviewed == null) dismiss() else comparison = null },
                modifier = Modifier.heightIn(min = 44.dp)) {
                Text(if (reviewed == null) "取消" else "返回选择")
            }
            val overwrite = replace
            key(target, selected, confirmed, overwrite, reviewed, comparing) {
                Button(onClick = {
                    if (editable && !comparing && confirmed && selected.isNotEmpty() && parts == selected &&
                        replace == overwrite && comparison === reviewed) {
                        when {
                            !overwrite -> submit(null, selected)
                            reviewed == null -> { issue = null; comparing = true }
                            reviewed.selected == selected -> submit(reviewed, selected)
                            else -> comparison = null
                        }
                    }
                }, enabled = editable && confirmed && selected.isNotEmpty(), modifier = Modifier.heightIn(min = 44.dp),
                    colors = if (reviewed == null) ButtonDefaults.buttonColors() else
                        ButtonDefaults.buttonColors(containerColor = colors.error, contentColor = colors.onError)) {
                    Text(when {
                        comparing -> "正在对照…"
                        reviewed != null -> "覆盖此版本"
                        overwrite -> "对照远端"
                        else -> "新建上传"
                    })
                }
            }
        }
    }
    val feedback: @Composable () -> Unit = {
        issue?.let {
            Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.bodySmall, color = colors.error)
        }
    }
    key(reviewed) {
        PreferenceDialogBody(Modifier.weight(1f)) {
            Text(target.remotePath, style = MaterialTheme.typography.titleSmall)
            Text(target.endpoint, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            when {
                !connected -> Text("连接设置已更改，请返回后重新选择上传目标。", color = colors.error)
                reviewed != null -> WebDavOverwriteComparison(reviewed)
                else -> {
                    BackupExportPermission(true, selected, confirmed, editable, { parts = it }) { confirmed = it }
                    val warning = when {
                        !replace -> "默认仅新建，遇到同名文件就停止。"
                        selected.size < ReadingBackupPart.entries.size -> "先对照远端版本。覆盖会移除远端文件中未选的项目。"
                        else -> "先读取同名备份，对照内容后再决定是否替换。"
                    }
                    BackupChoiceRow("对照并覆盖同名备份", warning, replace, caution = true,
                        enabled = editable && selected.isNotEmpty()) { replace = it }
                }
            }
            if (compactHeight) {
                feedback()
                actions()
            }
        }
    }
    if (!compactHeight) {
        feedback()
        actions()
    }
}
