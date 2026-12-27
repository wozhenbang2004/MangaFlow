package dev.mangaflow.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import dev.mangaflow.APP_DISPLAY_NAME
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.platform.*
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.platform.*

/** Reuse the app's plain error state without attaching the failed scene or its materials. */
@Composable
fun LaunchFailureMessage(report: String, onRetry: () -> Unit) {
    val context = LocalMangaContext.current
    var copied by remember(report) { mutableStateOf<Boolean?>(null) }
    var details by remember(report) { mutableStateOf(false) }
    var retrying by remember(report) { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val type = remember(report) {
        report.lineSequence().firstOrNull { it.startsWith("Caused by: ") }
            ?.substringAfterLast('.') ?: report.lineSequence().drop(1)
            .firstOrNull { '.' in it && ' ' !in it }?.substringAfterLast('.')
    }
    Box(Modifier.fillMaxSize().background(colors.background).safeDrawingPadding()
        .padding(horizontal = 22.dp), contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = 500.dp).fillMaxWidth().verticalScroll(rememberScrollState())
            .padding(vertical = 24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(report.lineSequence().firstOrNull().orEmpty(), color = colors.primary,
                style = MaterialTheme.typography.labelLarge)
            Text("上次运行意外中断", Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
            Text("重试打开会保留异常记录。若仍无法启动，可长按桌面图标，选择「错误日志」。",
                style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            MotionButton(onClick = {
                if (!retrying) {
                    retrying = true
                    onRetry()
                }
            }, enabled = !retrying, modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp)) {
                Text(if (retrying) "正在打开…" else "重试打开")
            }
            type?.let { Text(it, style = MaterialTheme.typography.titleSmall, color = colors.onSurface) }
            Text("报告只保存在本机，包含版本、异常类型和调用位置。", style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MotionTextButton({ details = !details }, modifier = Modifier.weight(1f)) {
                    Text(if (details) "收起详情" else "查看详情")
                }
                MotionTextButton({
                    copied = runCatching { copyText(context, "$APP_DISPLAY_NAME 错误详情", report) }.getOrDefault(false)
                }, modifier = Modifier.weight(1f)) { Text("复制报告") }
            }
            val success = copied
            if (success != null) Text(if (success) "已复制报告" else "复制失败，可展开详情手动选择文字",
                Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.bodySmall, color = if (success) colors.primary else colors.error)
            if (details) SelectionContainer {
                Text(report, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
