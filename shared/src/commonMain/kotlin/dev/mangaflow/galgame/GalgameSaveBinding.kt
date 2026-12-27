package dev.mangaflow.galgame

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.MotionTextButton
import kotlinx.coroutines.CompletableDeferred

/** A decision belongs to one before/after pair, never to the work or its title. */
internal data class GalSaveLinkDecision(val before: GalGame, val after: GalGame, val keep: Boolean)

internal class GalAppLinkReview(val before: GalGame, val after: GalGame) {
    val result = CompletableDeferred<GalSaveLinkDecision>()
}

private fun GalGame.linkRunner() = runner.takeUnless { it == GalRunner.AUTO } ?: resolveGalRunner(this)

// AUTO is a preference, not the environment that will own the saves. A refreshed
// inspection can switch the selected core without changing the stored preference.
internal fun GalGame.sameSaveEnvironment(other: GalGame): Boolean =
    engine == other.engine && linkRunner() == other.linkRunner() &&
        androidEdition?.renpyVersion == other.androidEdition?.renpyVersion &&
        androidEdition?.htmlIdentity == other.androidEdition?.htmlIdentity

internal fun GalGame.needsSaveLinkDecision(next: GalGame): Boolean =
    saveFolderUri != null && (folderUri != next.folderUri || executable != next.executable ||
        androidPackageName != next.androidPackageName || pspDocumentUri != next.pspDocumentUri ||
        androidSigningKey != next.androidSigningKey || androidVersionCode != next.androidVersionCode ||
        !sameSaveEnvironment(next))

internal fun GalGame.sameSaveLink(other: GalGame): Boolean =
    sameEditorFields(other) && saveFolderUri == other.saveFolderUri && autoSnapshotOnExit == other.autoSnapshotOnExit &&
        sameSaveEnvironment(other)

internal fun GalGame.confirmedSaveLink(next: GalGame, decision: GalSaveLinkDecision?): String? {
    if (decision == null && !needsSaveLinkDecision(next)) return saveFolderUri
    if (decision == null || !sameSaveLink(decision.before) || !next.sameLaunchSettings(decision.after) ||
        next.addedAt != decision.after.addedAt || !next.sameSaveEnvironment(decision.after) ||
        !needsSaveLinkDecision(next)) {
        throw GalLibraryConflict("启动入口或存档设置已变化，请重新核对。原存档未改动。")
    }
    return saveFolderUri.takeIf { decision.keep }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GalSaveLinkPanel(
    before: GalGame, after: GalGame, launching: Boolean, onCancel: () -> Unit,
    onDecide: (GalSaveLinkDecision) -> Unit,
) {
    val folder = before.saveFolderUri ?: return
    val colors = MaterialTheme.colorScheme
    GalPanel("核对存档关联", onCancel, maximumWidth = 540.dp) {
        Text(before.title, style = MaterialTheme.typography.titleMedium)
        for ((label, entry) in listOf("原入口" to before, "新入口" to after)) {
            Column(Modifier.fillMaxWidth().background(colors.surfaceContainer, RoundedCornerShape(12.dp)).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("$label · " + entry.linkRunner().displayTitle(), style = MaterialTheme.typography.labelLarge,
                    color = colors.primary)
                val engine = entry.androidEdition?.renpyVersion?.let { "Ren’Py $it" }
                    ?: entry.engine.takeUnless { it == GalEngine.UNKNOWN }?.title
                if (engine != null) Text(engine, style = MaterialTheme.typography.bodySmall)
                if (entry.folderUri != null) Text(entry.locationDetail(), style = MaterialTheme.typography.bodySmall)
                entry.executable?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                entry.androidPackageName?.let { name ->
                    Text(name, style = MaterialTheme.typography.bodySmall)
                    Text(entry.androidVersionCode?.let { "版本号 $it" } ?: "未登记版本号",
                        style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        if (before.androidEdition?.htmlIdentity != after.androidEdition?.htmlIdentity)
            Text("网页游戏内容标识已变化。请确认存档兼容性。", color = colors.error, style = MaterialTheme.typography.bodySmall)
        if (before.androidSigningKey != after.androidSigningKey)
            Text("原记录未核实应用签名，请确认这是原存档所属的应用。", color = colors.error, style = MaterialTheme.typography.bodySmall)
        Text("原存档目录", style = MaterialTheme.typography.titleSmall)
        Text(galFolderLabel(folder), style = MaterialTheme.typography.bodySmall)
        Text(if (before.autoSnapshotOnExit) "沿用后，退出游戏时仍会备份这个目录。解除关联会同时关闭自动备份。"
            else "仅在新入口仍使用这个目录时沿用。解除关联后，可在「管理存档」中选择新目录。",
            style = MaterialTheme.typography.bodyMedium)
        Text("两种选择都保留原文件、已有备份与游玩记录。" + if (launching) "确认后将记住入口并启动游戏。" else "",
            style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MotionButton(onClick = onCancel) { Text("返回核对") }
            MotionTextButton(onClick = { onDecide(GalSaveLinkDecision(before, after, true)) }) { Text("验证并沿用") }
            MotionTextButton(onClick = { onDecide(GalSaveLinkDecision(before, after, false)) }) { Text("解除存档关联") }
        }
    }
}
