package dev.mangaflow.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import dev.mangaflow.storage.LibraryBackupInfo
import dev.mangaflow.storage.ReadingBackupPart
import dev.mangaflow.ui.motion.MotionSwitchThumb
import dev.mangaflow.ui.motion.motionPress

private val ReadingBackupPart.scriptSource: Boolean get() =
    this == ReadingBackupPart.MANGA_SOURCES || this == ReadingBackupPart.ANIME_SOURCES

// Neither counts nor a different default, warning or accent should reveal whether a
// cross-profile store contains records. The warning is the same for every backup.
private fun LibraryBackupInfo.discloseEmpty(part: ReadingBackupPart) = !part.includesAllProfiles && empty(part)

private fun LibraryBackupInfo.describe(part: ReadingBackupPart): String = when (part) {
    ReadingBackupPart.MANGA -> "全部分区 · 收藏、历史、画面、时长及阅读偏好"
    ReadingBackupPart.ANIME -> "追番 $animeEntries 部 · 播放进度与设置"
    ReadingBackupPart.NOVEL -> "书架 $novelSaved · 历史 $novelHistory · 书签 $novelBookmarks"
    ReadingBackupPart.MANGA_SOURCES -> "全部分区 · 替换本机漫画源脚本"
    ReadingBackupPart.ANIME_SOURCES -> "$animeSources 个源 · 自定义参数可能需重新填写"
}

@Composable
internal fun BackupExportPermission(
    remote: Boolean, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit,
) {
    Text("备份包含漫画、追番、轻小说记录及来源脚本。漫画资料和漫画源涉及全部分区，可能包含受限分区的内容。",
        style = MaterialTheme.typography.bodyMedium)
    BackupChoiceRow(if (remote) "同意上传全部分区" else "同意导出全部分区",
        if (remote) "备份为明文 JSON。有权读取远端文件的人可查看全部内容。"
        else "备份为明文 JSON。持有文件的人可查看全部内容，请保存在私有目录。",
        checked, caution = true, enabled = enabled, onChange = onChange)
}

@Composable
internal fun BackupRestoreChoices(
    info: LibraryBackupInfo, selected: Set<ReadingBackupPart>, review: Boolean,
    enabled: Boolean, onChange: (Set<ReadingBackupPart>) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    if (review) {
        Text("将覆盖 " + selected.joinToString("、") { it.title },
            style = MaterialTheme.typography.titleSmall)
        val empty = selected.filter { info.discloseEmpty(it) }
        if (empty.isNotEmpty()) Text(empty.joinToString("、") { it.title } +
            " 没有作品或来源。继续会清除对应的本机记录。", color = colors.error, style = MaterialTheme.typography.bodyMedium)
        if (selected.any { it.scriptSource }) Text("来源可能含可执行脚本。仅在信任备份提供者时恢复，已有来源和私密参数可能被替换。",
            color = colors.error, style = MaterialTheme.typography.bodyMedium)
        return
    }
    Text("仅覆盖所选项目，保留下载文件和登录状态。涉及全部分区的项目隐藏数量，空备份也会清除所选记录。", color = colors.onSurfaceVariant,
        style = MaterialTheme.typography.bodySmall)
    if (info.unavailable.isNotEmpty()) Text("以下项目未通过校验，已跳过 " +
        info.unavailable.joinToString("、") { it.title }, style = MaterialTheme.typography.bodySmall, color = colors.error)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        info.available.forEach { part ->
            val empty = info.discloseEmpty(part)
            BackupChoiceRow(part.title, if (empty) "未收录作品或来源 · 选中后会清除本机记录" else info.describe(part),
                checked = part in selected, caution = empty || part.scriptSource || part.includesAllProfiles,
                enabled = enabled) { checked ->
                onChange(if (checked) selected + part else selected - part)
            }
        }
    }
}

@Composable
internal fun BackupChoiceRow(
    title: String, detail: String, checked: Boolean, caution: Boolean, enabled: Boolean,
    onChange: (Boolean) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val accent = if (caution) colors.error else colors.primary
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
        .background(if (checked) accent.copy(alpha = .09f) else colors.surfaceContainer)
        .preferencePointerSurface(interaction)
        .toggleable(checked, enabled = enabled, interactionSource = interaction, indication = null,
            role = Role.Switch, onValueChange = onChange)
        .motionPress(interaction, enabled = enabled, pressedScale = .99f)
        .heightIn(min = 60.dp).padding(horizontal = 12.dp, vertical = 9.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = if (checked) accent else colors.onSurface)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = if (checked && caution) accent else colors.onSurfaceVariant)
        }
        MotionSwitchThumb(checked, interaction)
    }
}
