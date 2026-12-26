package dev.mangaflow.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.mangaflow.storage.DownloadStore
import dev.mangaflow.storage.LocalFolderPlan
import dev.mangaflow.storage.ReviewedFolder
import dev.mangaflow.ui.motion.MotionBusyIndicator
import dev.mangaflow.ui.motion.MotionTabTreatment
import dev.mangaflow.ui.motion.MotionTabs
import dev.mangaflow.ui.motion.MotionTextButton
import kotlinx.coroutines.CancellationException

@Stable
internal class FolderImportReview {
    var plan by mutableStateOf<LocalFolderPlan?>(null)
    var failure by mutableStateOf<String?>(null)
    var attempt by mutableIntStateOf(0)
    var split by mutableStateOf(false)
    var skipped by mutableStateOf(emptySet<String>())

    val selection by derivedStateOf {
        val current = plan
        if (current == null || current.totalPages == 0) null else ReviewedFolder(current,
            if (split) current.chapters.mapNotNullTo(mutableSetOf()) {
                it.directory.takeUnless { path -> path in skipped }
            } else null)
    }
    val ready get() = (selection?.count ?: 0) > 0
}

@Composable
internal fun rememberFolderImportReview(owner: Any, store: DownloadStore, uri: String?, active: Boolean): FolderImportReview {
    val review = remember(owner, uri, store) { FolderImportReview() }
    LaunchedEffect(review, active, review.attempt) {
        if (uri == null || !active || review.plan != null || review.failure != null) return@LaunchedEffect
        try {
            val plan = store.reviewFolder(uri)
            if (plan.totalPages == 0) review.failure = "未找到可读图片，请选择包含漫画页的文件夹。"
            else review.plan = plan
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (failure: Exception) {
            review.failure = when {
                failure.message.orEmpty().contains("5000") -> "图片超过 5000 页，请选择较小的子目录。"
                failure.message.orEmpty().contains("层级过深") -> "目录超过 16 层，请选择靠近图片的子目录。"
                failure.message.orEmpty().contains("过多") -> "文件数量过多，请选择较小的子目录。"
                else -> "无法读取文件夹，请检查访问权限或重新选择。"
            }
        }
    }
    return review
}

@Composable
internal fun FolderImportChoices(review: FolderImportReview, existing: Set<String>, enabled: Boolean, allowSplit: Boolean) {
    val colors = MaterialTheme.colorScheme
    val plan = review.plan
    if (plan == null) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            val problem = review.failure
            if (problem == null) {
                MotionBusyIndicator(Modifier.size(16.dp), strokeWidth = 1.5.dp)
                Text("正在整理图片顺序…", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            } else {
                Text(problem, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = colors.error)
                MotionTextButton(onClick = { review.failure = null; review.attempt++ }, enabled = enabled) { Text("重读") }
            }
        }
        return
    }
    if (allowSplit && plan.chapters.size > 1) {
        MotionTabs(if (review.split) 1 else 0, listOf("合为一话", "按目录分话"), { index ->
            if (enabled) review.split = index == 1
        }, modifier = Modifier.fillMaxWidth(), treatment = MotionTabTreatment.Soft, controlHeight = 44.dp)
    }
    val chosen = review.selection?.chapters
    if (chosen == null) {
        val paths = plan.documents
        val first = paths.first().name.substringAfterLast('/').substringAfterLast('\\')
        val last = paths.last().name.substringAfterLast('/').substringAfterLast('\\')
        Text(if (paths.size == 1) "1 页 · $first" else "${paths.size} 页 · $first → $last",
            maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant)
        return
    }
    val repeated = remember(plan, existing) {
        plan.chapters.filter { it.title.trim().lowercase() in existing }.mapTo(mutableSetOf()) { it.directory }
    }
    val count = remember(chosen) { chosen.sumOf { it.documents.size } }
    val duplicateCount = remember(chosen, repeated) { chosen.count { it.directory in repeated } }
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("${chosen.size}/${plan.chapters.size} 话 · $count 页", Modifier.weight(1f),
                style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant)
            if (repeated.isNotEmpty()) MotionTextButton(onClick = { review.skipped = repeated },
                enabled = enabled && review.skipped != repeated) { Text("只选新章") }
            MotionTextButton(onClick = {
                review.skipped = if (review.skipped.isEmpty()) plan.chapters.mapTo(mutableSetOf()) { it.directory }
                    else emptySet()
            }, enabled = enabled) { Text(if (review.skipped.isEmpty()) "全不选" else "全选") }
        }
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 216.dp)) {
            items(plan.chapters, key = { it.directory }) { item ->
                val picked = item.directory !in review.skipped
                Row(Modifier.fillMaxWidth().toggleable(value = picked, enabled = enabled, role = Role.Checkbox) {
                    review.skipped = if (it) review.skipped - item.directory else review.skipped + item.directory
                }.heightIn(min = 48.dp).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(if (picked) Icons.Outlined.CheckCircle else Icons.Outlined.RadioButtonUnchecked, null,
                        Modifier.size(18.dp), tint = if (picked) colors.primary else colors.onSurfaceVariant)
                    Text(item.title, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (item.directory in repeated) Text("同名", style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant)
                    Text("${item.documents.size} 页", style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                }
            }
        }
        Text(when {
            chosen.isEmpty() -> "请选择要导入的章节。"
            duplicateCount > 0 -> "选中 $duplicateCount 个同名章节，将另存并保留原章节。"
            else -> "按目录名排序，取消时保留已完成的章节。"
        }, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall,
            color = if (duplicateCount > 0) colors.error else colors.onSurfaceVariant)
    }
}
