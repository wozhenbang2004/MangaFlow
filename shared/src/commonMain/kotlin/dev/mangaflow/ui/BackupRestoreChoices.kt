package dev.mangaflow.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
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
import dev.mangaflow.storage.WebDavOverwriteReview
import dev.mangaflow.platform.formatInstantMillis
import dev.mangaflow.storage.ReadingBackupPart
import dev.mangaflow.storage.ReadingBackupReview
import dev.mangaflow.ui.motion.MotionSwitchThumb
import dev.mangaflow.ui.motion.motionPress

private val ReadingBackupPart.scriptSource: Boolean get() =
    this == ReadingBackupPart.MANGA_SOURCES || this == ReadingBackupPart.ANIME_SOURCES

// Neither counts nor a different default, warning or accent should reveal whether a
// cross-profile store contains records. The warning is the same for every backup.
private fun LibraryBackupInfo.discloseEmpty(part: ReadingBackupPart) = !part.includesAllProfiles && empty(part)

private fun LibraryBackupInfo.describe(part: ReadingBackupPart): String = when (part) {
    ReadingBackupPart.MANGA -> "全部分区 · 收藏、历史、画面、时长及阅读偏好"
    ReadingBackupPart.ANIME -> animeSummary ?: "记录 $animeEntries 部 · 播放进度与设置"
    ReadingBackupPart.NOVEL -> "书架 $novelSaved · 历史 $novelHistory · 书签 $novelBookmarks"
    ReadingBackupPart.MANGA_SOURCES -> "全部分区 · 保留本机受限和停用标记。分区未知的新脚本默认停用并放入受限分区"
    ReadingBackupPart.ANIME_SOURCES -> animeSourceSummary ?: "来源配置 $animeSources 项"
}

private fun ReadingBackupPart.exportHint(): String = when (this) {
    ReadingBackupPart.MANGA -> "全部分区 · 收藏、历史、画面及阅读偏好"
    ReadingBackupPart.MANGA_SOURCES -> "全部分区 · 已安装的漫画源脚本"
    ReadingBackupPart.ANIME -> "追番、播放进度及偏好"
    ReadingBackupPart.ANIME_SOURCES -> "已安装的脚本和内置选择，不含私密参数"
    ReadingBackupPart.NOVEL -> "书架、追更、进度及书签，不含正文"
}

@Composable
internal fun BackupExportPermission(
    remote: Boolean, selected: Set<ReadingBackupPart>, checked: Boolean, enabled: Boolean,
    onSelection: (Set<ReadingBackupPart>) -> Unit, onChange: (Boolean) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val allProfiles = selected.any { it.includesAllProfiles }
    Text("备份内容 · 已选 ${selected.size} 项", style = MaterialTheme.typography.titleSmall)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        ReadingBackupPart.entries.forEach { part ->
            BackupChoiceRow(part.title, part.exportHint(), part in selected,
                caution = false, enabled = enabled) { choose ->
                onSelection(if (choose) selected + part else selected - part)
            }
        }
    }
    val hint = when {
        selected.isEmpty() -> "请至少选择一项。"
        selected.size < ReadingBackupPart.entries.size -> "分项文件需用支持分项备份的版本恢复。"
        else -> "完整备份沿用原格式。"
    }
    Text(hint + "游戏库和存档请到游戏专区分别备份。",
        style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
    val verb = if (remote) "上传" else "导出"
    BackupChoiceRow(if (allProfiles) "同意$verb，包含漫画全部分区" else "同意${verb}所选内容",
        (if (allProfiles) "可能包含受限分区。 " else "") +
            if (remote) "远端文件为明文 JSON，有读取权限的人可查看所选内容。"
            else "文件为明文 JSON，请保存在私有目录。",
        checked, caution = true, enabled = enabled && selected.isNotEmpty(), onChange = onChange)
}

@Composable
internal fun BackupRestoreChoices(
    info: LibraryBackupInfo, selected: Set<ReadingBackupPart>, review: Boolean,
    snapshot: ReadingBackupReview?, reviewError: String?,
    enabled: Boolean, onChange: (Set<ReadingBackupPart>) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    if (review) {
        when {
            reviewError != null -> Text(reviewError, color = colors.error, style = MaterialTheme.typography.bodyMedium)
            snapshot == null -> Text("正在核对本机记录…", style = MaterialTheme.typography.bodyMedium)
            else -> {
                Text("将替换 ${selected.size} 项 · 本机数据变化后需重新核对",
                    style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                info.available.filter { it in selected }.forEach { part ->
                    RestoreComparison(part, info, snapshot[part].localSummary)
                }
                if (selected.any { it.scriptSource }) Text("来源可能含可执行脚本。请只恢复可信备份，私密参数可能需要重新填写。",
                    color = colors.error, style = MaterialTheme.typography.bodyMedium)
            }
        }
        return
    }
    Text("仅覆盖所选项目，保留下载文件和登录状态。漫画及漫画源隐藏数量。游戏库和存档请在游戏专区恢复。",
        color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
    if (info.included != null) Text("分项备份 · 文件中未包含的项目保持原样",
        style = MaterialTheme.typography.bodySmall, color = colors.primary)
    if (info.unavailable.isNotEmpty()) Text("以下项目未通过校验，已跳过 " +
        info.unavailable.joinToString("、") { it.title }, style = MaterialTheme.typography.bodySmall, color = colors.error)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        info.available.forEach { part ->
            val empty = info.discloseEmpty(part)
            BackupChoiceRow(part.title, if (empty) part.emptyNotice() else info.describe(part),
                checked = part in selected, caution = empty || part.scriptSource || part.includesAllProfiles,
                enabled = enabled) { checked ->
                onChange(if (checked) selected + part else selected - part)
            }
        }
    }
}

private fun ReadingBackupPart.emptyNotice(): String =
    if (this == ReadingBackupPart.ANIME_SOURCES) "将清空本机脚本包 · 保留内置选择"
    else "备份没有记录 · 将清除对应的本机记录"

/** State exactly what will be removed by replacing the file. Keep private profile counts hidden. */
@Composable
internal fun WebDavOverwriteComparison(review: WebDavOverwriteReview) {
    val colors = MaterialTheme.colorScheme
    val remote = review.existing
    val local = review.incoming
    val before = remote.available + remote.unavailable
    val removed = before - review.selected
    val time = remote.createdAt.takeIf { it > 0L }?.let { formatInstantMillis(it, "yyyy-MM-dd HH:mm") }
    val captured = local.createdAt.takeIf { it > 0L }?.let { formatInstantMillis(it, "HH:mm:ss") }
    Text(time?.let { "远端备份 · $it" } ?: "远端备份 · 时间未知", style = MaterialTheme.typography.titleSmall)
    Text("上传本机${captured?.let { " $it " }.orEmpty()}生成的快照。之后的进度请另行备份。", style = MaterialTheme.typography.bodySmall,
        color = colors.onSurfaceVariant)
    if (removed.isNotEmpty()) Text("覆盖后远端文件将不再包含" + removed.joinToString("、") { it.title } + "。",
        color = colors.error, style = MaterialTheme.typography.bodyMedium)
    ReadingBackupPart.entries.filter { it in before || it in review.selected }.forEach { part ->
        Column(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val unknown = part in remote.unavailable
            val omitted = part !in review.selected
            val empty = !omitted && local.discloseEmpty(part)
            Text(part.title, style = MaterialTheme.typography.titleSmall)
            if (part.includesAllProfiles) {
                val message = when {
                    omitted -> "移除远端项目"
                    unknown -> "远端项目无法读取，将被替换"
                    part !in before -> "新增本机全部分区"
                    else -> "用本机全部分区替换远端项目"
                }
                Text("$message · 数量已隐藏", style = MaterialTheme.typography.bodySmall,
                    color = if (unknown || omitted) colors.error else colors.onSurfaceVariant)
            } else ReviewComparison(left = {
                val content = when {
                    unknown -> "内容无法读取"
                    part !in before -> "未包含"
                    else -> remote.describe(part)
                }
                RestoreValue("远端当前", content, unknown, Modifier.fillMaxWidth())
            }, right = {
                val content = when {
                    omitted -> "将移除"
                    empty -> "本机没有记录，将覆盖为空"
                    else -> local.describe(part)
                }
                RestoreValue("覆盖后", content, omitted || empty, Modifier.fillMaxWidth())
            })
        }
    }
}

@Composable
private fun RestoreComparison(part: ReadingBackupPart, info: LibraryBackupInfo, local: String?) {
    val colors = MaterialTheme.colorScheme
    val empty = info.discloseEmpty(part)
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
        .background(colors.surfaceContainer).padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(part.title, style = MaterialTheme.typography.titleSmall)
        if (part.includesAllProfiles) {
            Text(info.describe(part) + " · 数量已隐藏", style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant)
        } else {
            val before = local ?: "未能读取记录"
            val after = info.describe(part)
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                if (maxWidth >= 344.dp) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        RestoreValue("本机", before, local == null, Modifier.weight(1f))
                        RestoreValue("备份", after, empty, Modifier.weight(1f))
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        RestoreValue("本机", before, local == null, Modifier.fillMaxWidth())
                        RestoreValue("备份", after, empty, Modifier.fillMaxWidth())
                    }
                }
            }
            if (empty) Text(part.emptyNotice(), style = MaterialTheme.typography.bodySmall, color = colors.error)
        }
    }
}

@Composable
private fun RestoreValue(label: String, content: String, caution: Boolean, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, color = if (caution) colors.error else colors.primary, style = MaterialTheme.typography.labelMedium)
        Text(content, color = if (caution) colors.error else colors.onSurface, style = MaterialTheme.typography.bodyMedium)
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
