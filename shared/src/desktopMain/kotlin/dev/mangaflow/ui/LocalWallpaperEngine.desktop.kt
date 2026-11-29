package dev.mangaflow.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import dev.mangaflow.storage.LocalWallpaperEngineKind
import dev.mangaflow.storage.LocalWallpaperEngineLibrary
import dev.mangaflow.storage.LocalWallpaperEngineProject
import dev.mangaflow.storage.WallpaperStore
import dev.mangaflow.storage.isWindowsWallpaperEngineHost
import dev.mangaflow.storage.scanLocalWallpaperEngine
import dev.mangaflow.storage.setLocalWallpaperEngineDesktop
import dev.mangaflow.storage.useLocalWallpaperEngineMedia
import dev.mangaflow.ui.motion.MotionBusyIndicator
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.MotionDialog
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.MotionTabs
import dev.mangaflow.ui.motion.MotionTabTreatment
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.motion.motionPress
import dev.mangaflow.ui.platform.rememberFolderPicker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.launch

internal actual val localWallpaperEngineAvailable: Boolean get() = isWindowsWallpaperEngineHost

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal actual fun LocalWallpaperEngineSheet(
    visible: Boolean,
    store: WallpaperStore,
    onDismiss: () -> Unit,
    onApplied: () -> Unit,
) {
    if (!localWallpaperEngineAvailable) return

    var library by remember { mutableStateOf<LocalWallpaperEngineLibrary?>(null) }
    var manualFolder by rememberSaveable { mutableStateOf<String?>(null) }
    var refresh by remember { mutableIntStateOf(0) }
    var scanning by remember { mutableStateOf(true) }
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    var filter by rememberSaveable { mutableIntStateOf(0) }
    var query by rememberSaveable { mutableStateOf("") }
    var notice by remember { mutableStateOf<String?>(null) }
    var failed by remember { mutableStateOf(false) }
    var action by remember { mutableStateOf<Job?>(null) }
    val scope = rememberCoroutineScope()
    val colors = MaterialTheme.colorScheme
    val busy = action != null

    fun dismiss() {
        action?.cancel()
        onDismiss()
    }

    val chooseFolder = rememberFolderPicker { uri -> if (uri != null) {
        manualFolder = uri
        selectedId = null
        refresh++
    } }
    LaunchedEffect(visible, manualFolder, refresh) {
        if (!visible) return@LaunchedEffect
        scanning = true
        failed = false
        notice = null
        library = null
        try {
            library = scanLocalWallpaperEngine(manualFolder)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            failed = true
            notice = failure.message ?: "暂时无法读取本机壁纸。"
        } finally {
            scanning = false
        }
    }

    val entries = remember(library, filter, query) {
        val term = query.trim()
        library?.projects.orEmpty().filter { project ->
            (term.isEmpty() || project.title.contains(term, ignoreCase = true) ||
                project.directory.name.contains(term, ignoreCase = true)) && when (filter) {
                1 -> project.kind.media != null
                2 -> project.kind == LocalWallpaperEngineKind.SCENE
                3 -> project.kind == LocalWallpaperEngineKind.WEB
                else -> true
            }
        }
    }
    val selected = entries.firstOrNull { it.id == selectedId } ?: entries.firstOrNull()

    fun perform(work: suspend () -> Unit) {
        if (action != null) return
        notice = null
        failed = false
        action = scope.launch {
            try {
                work()
            } catch (_: TimeoutCancellationException) {
                failed = true
                notice = "读取原始壁纸超时。请重试或选择其他作品。"
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                failed = true
                notice = failure.message ?: "壁纸操作失败，请重试。"
            } finally {
                action = null
            }
        }
    }

    MotionDialog(visible = visible, onDismissRequest = ::dismiss, maximumWidth = 860.dp,
        properties = DialogProperties(usePlatformDefaultWidth = false)) {
        BoxWithConstraints(Modifier.padding(12.dp)) {
            val panelHeight = minOf(maxHeight, 680.dp)
            Surface(Modifier.fillMaxWidth().height(panelHeight), shape = RoundedCornerShape(24.dp),
                color = colors.surface) {
                Column(Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("本机 Wallpaper Engine", style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val status = when {
                                scanning -> "正在读取本机壁纸"
                                manualFolder != null -> "手动选择的目录"
                                library?.running == true -> "Wallpaper Engine 已运行"
                                library?.installed == true -> "已安装 Wallpaper Engine"
                                else -> "从本地工坊与项目目录读取"
                            }
                            Text(status, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                        }
                        MotionIconButton(onClick = ::dismiss, tooltip = "关闭") {
                            Icon(Icons.Outlined.Close, "关闭", Modifier.size(20.dp))
                        }
                    }
                    OutlinedTextField(query, { query = it.take(160) }, singleLine = true,
                        label = { Text("查找标题或工坊编号") }, modifier = Modifier.fillMaxWidth())
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        MotionTextButton(onClick = { chooseFolder.launch(null) }, enabled = !busy) {
                            Text("选择目录")
                        }
                        MotionTextButton(onClick = { refresh++ }, enabled = !scanning && !busy) { Text("刷新") }
                        if (manualFolder != null) MotionTextButton(onClick = {
                            manualFolder = null
                            selectedId = null
                        }, enabled = !busy) { Text("恢复自动查找") }
                    }
                    MotionTabs(selected = filter, labels = listOf("全部", "图片和视频", "场景", "网页"),
                        onSelect = { filter = it }, treatment = MotionTabTreatment.Underline, controlHeight = 40.dp)

                    if (entries.isNotEmpty()) {
                        LazyVerticalGrid(columns = GridCells.Adaptive(150.dp),
                            modifier = Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(3.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            items(entries, key = { it.id }) { project ->
                                LocalWallpaperEngineCard(project, project.id == selected?.id, enabled = !busy) {
                                    selectedId = project.id
                                    notice = null
                                    failed = false
                                }
                            }
                        }
                    } else Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        if (scanning) MotionBusyIndicator(Modifier.size(28.dp))
                        else Text(if (query.isNotEmpty() || filter != 0) "没有符合条件的壁纸"
                            else "没找到已下载项目。可选择 431960 工坊目录或单个项目目录。",
                            color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                    }

                    if (selected != null) {
                        HorizontalDivider()
                        Text(selected.title, style = MaterialTheme.typography.titleSmall,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            if (selected.kind.media != null) MotionButton(onClick = {
                                perform { useLocalWallpaperEngineMedia(selected, store); onApplied() }
                            }, enabled = !busy && !scanning) { Text("用作漫流背景") }
                            if (selected.kind.canUseOnDesktop) MotionTextButton(onClick = {
                                perform {
                                    setLocalWallpaperEngineDesktop(selected)
                                    notice = "已向 Wallpaper Engine 提交桌面请求。"
                                }
                            }, enabled = !busy && !scanning) { Text("设为 Windows 桌面") }
                        }
                        val hint = when {
                            busy -> "正在处理所选壁纸…"
                            selected.kind.media != null -> "漫流直接引用原文件。Windows 桌面操作交给运行中的 Wallpaper Engine。"
                            selected.kind.canUseOnDesktop -> "实时场景和网页由 Wallpaper Engine 渲染，可设为首个 Windows 屏幕的桌面。"
                            else -> "此项目类型只显示本地资料。"
                        }
                        Text(hint, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    }
                    notice?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall,
                            color = if (failed) colors.error else colors.onSurfaceVariant,
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                    }
                }
            }
        }
    }
}

@Composable
private fun LocalWallpaperEngineCard(
    project: LocalWallpaperEngineProject,
    selected: Boolean,
    enabled: Boolean,
    onSelect: () -> Unit,
) {
    val shape = RoundedCornerShape(12.dp)
    val colors = MaterialTheme.colorScheme
    val press = remember { MutableInteractionSource() }
    val preview = project.preview?.path
    Column(Modifier.fillMaxWidth()
        .clip(shape)
        .background(if (selected) colors.secondaryContainer else colors.surfaceContainer)
        .then(if (selected) Modifier.border(1.dp, colors.primary, shape) else Modifier)
        .selectable(selected, interactionSource = press, indication = null, enabled = enabled,
            role = Role.Button, onClick = onSelect)
        .motionPress(press, enabled)) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(colors.surfaceContainerHighest),
            contentAlignment = Alignment.Center) {
            Icon(Icons.Outlined.Image, null, Modifier.size(22.dp), tint = colors.onSurfaceVariant)
            if (preview != null) AsyncImage(preview, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
        Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(project.title, style = MaterialTheme.typography.labelLarge,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(project.kind.label, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
        }
    }
}
