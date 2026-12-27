package dev.mangaflow.galgame

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Favorite
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.mangaflow.ui.MediaCoverFallback
import dev.mangaflow.ui.MediaCoverLoading
import dev.mangaflow.ui.MediaCoverRetry
import dev.mangaflow.ui.MediaCoverSection
import dev.mangaflow.ui.MediaDetailNames
import dev.mangaflow.ui.MediaDetailSheet
import dev.mangaflow.ui.MediaDetailSynopsis
import dev.mangaflow.ui.MediaDetailTitle
import dev.mangaflow.ui.MediaDetailTrail
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.platform.localToday
import dev.mangaflow.ui.platform.PlatformNotices
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun galDetailProgress(game: GalGame): String? {
    val today = localToday()
    return remember(game, today) {
        listOfNotNull(game.playStatus.takeUnless { it == GalPlayStatus.UNMARKED }?.title,
            galActivityLabel(game, GalRecentScope.ALL, today = today)).joinToString(" · ").takeIf(String::isNotBlank)
    }
}

private fun GalGame.detailBuild(): String = listOfNotNull(
    resolveGalRunner(this).takeUnless { it == GalRunner.AUTO }?.displayTitle(),
    onlineSource?.title, androidPackageName,
    androidVersionCode?.let { "版本号 $it" },
    folderUri?.let { locationDetail().substringAfterLast('/').substringAfterLast('\\') }?.takeUnless { it.isBlank() || it == title },
    executable?.substringAfterLast('/')?.substringAfterLast('\\')?.takeIf(String::isNotBlank),
).distinct().joinToString(" · ")

@Composable
internal fun GalEditionSummary(
    version: GalGame?, mode: GalEntryMode?, count: Int, library: GalGameLibrary,
    enabled: Boolean, local: Boolean = false, onOpen: (() -> Unit)?,
) {
    if (version == null) {
        MediaDetailTrail(MediaCoverSection.GALGAME, "游戏库 · $count 版",
            "选择版本后可查看对应的游玩记录和存档", enabled = enabled, actionLabel = "对比并选择版本", onClick = onOpen)
        return
    }
    val live = library.runningGame(version.id)
    val summary = when {
        live != null -> "本次运行 ${rememberGalElapsed(live.elapsedMillis)}"
        version.id in library.pendingHostWrites -> "游玩记录待同步"
        else -> library.lastPlayLabel(version)
    }
    val identity = remember(version, count, local, onOpen != null) {
        val entry = version.executable?.substringAfterLast('/')?.substringAfterLast('\\')?.takeIf(String::isNotBlank)
        val runner = resolveGalRunner(version).takeUnless { it == GalRunner.AUTO }?.title
        val build = listOfNotNull(runner, version.engine.takeUnless { it == GalEngine.UNKNOWN }?.title,
            version.androidVersionCode?.let { "版本号 $it" } ?: entry).distinct().joinToString(" · ")
        val action = when {
            onOpen == null -> "本机版本 · 来源未启用"
            local -> "查找版本与资源"
            count > 1 -> "库内记录 · ${version.title}"
            else -> "已入库 · 查看记录"
        }
        if (build.isBlank()) action else "$action · $build"
    }
    val detail = listOfNotNull(
        mode?.takeIf { it == GalEntryMode.CONFIGURE || it == GalEntryMode.MISSING }?.label,
        version.playStatus.takeUnless { it == GalPlayStatus.UNMARKED }?.title,
        galActivityLabel(version, GalRecentScope.ALL, sessionSummary = summary),
    ).joinToString(" · ").ifBlank { "尚无游玩记录" }
    key(version.id) {
        MediaDetailTrail(MediaCoverSection.GALGAME, identity, detail, enabled = enabled,
            actionLabel = if (local) "查找资源与其他版本" else "打开本机记录", onClick = onOpen)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GalEditionActions(
    library: GalGameLibrary, version: GalGame?, enabled: Boolean,
    online: GalOnlineGame? = null, origins: List<GalOnlineGame> = emptyList(),
    inRow: Boolean = false, automatic: Boolean = false,
    current: () -> Boolean,
) {
    val scope = rememberCoroutineScope()
    var saving by remember(version?.id, online?.stageId) { mutableStateOf(false) }
    var saves by remember(version?.id, online?.stageId) { mutableStateOf(false) }
    val favorite = version?.favorite == true
    val active = enabled && !saving && !saves
    @Composable
    fun Buttons() {
        key(version?.id, favorite, online?.stageId) {
            MotionTextButton(onClick = {
                if (active && !saving && current()) {
                    saving = true
                    scope.launch {
                        try {
                            if (!current()) return@launch
                            if (version != null) library.toggleFavorite(version, origins, automatic)
                            else if (online != null) library.addOnline(online, favorite = true, origins = origins)
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (conflict: GalLibraryConflict) {
                            PlatformNotices.show(conflict.message ?: "版本已变化，请重新选择。")
                        } catch (_: Exception) {
                            PlatformNotices.show("收藏状态未保存，请检查存储空间后重试。")
                        } finally { saving = false }
                    }
                }
            }, enabled = active) {
                Icon(if (favorite) Icons.Outlined.Favorite else Icons.Outlined.FavoriteBorder, null, Modifier.size(18.dp))
                Spacer(Modifier.width(5.dp))
                Text(when {
                    saving -> "正在保存"
                    version == null -> "收藏并入库"
                    favorite -> "取消收藏"
                    else -> "收藏"
                })
            }
        }
        if (version != null && galSaveBackupsAvailable) MotionTextButton(onClick = {
            if (active && current()) saves = true
        }, enabled = active) {
            Icon(Icons.Outlined.FolderOpen, null, Modifier.size(18.dp))
            Spacer(Modifier.width(5.dp))
            Text("管理存档")
        }
    }
    if (inRow) Buttons() else FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Buttons()
    }
    if (saves && version != null) {
        GalPanel("存档 · ${version.title}", onDismiss = { saves = false },
            dismissEnabled = library.activeSaveGame != version.id) {
            version.libraryBuildLabel()?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            GalSaveControls(version, library, enabled = enabled, initiallyExpanded = true)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GalEditionOption(
    version: GalGame, entry: GalEntryMode?, selected: Boolean, active: Boolean, canEdit: Boolean,
    onSelect: () -> Unit, onLocal: () -> Unit, onPlay: () -> Unit, onEdit: () -> Unit, modifier: Modifier = Modifier,
    association: String? = null,
) {
    val colors = MaterialTheme.colorScheme
    val build = remember(version) { version.detailBuild() }
    val selectedVersion = selected
    val label = listOfNotNull(version.title, build.takeIf(String::isNotBlank)).joinToString(" · ")
    val activity = galDetailProgress(version)
    val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    BoxWithConstraints(modifier.fillMaxWidth().background(
        if (selected) colors.primary.copy(alpha = .09f) else colors.surfaceVariant.copy(alpha = .35f),
        RoundedCornerShape(14.dp)).padding(horizontal = 12.dp, vertical = 9.dp)
        .semantics { this.selected = selectedVersion }) {
        val stacked = maxWidth < 528.dp * scale
        @Composable
        fun Identity(modifier: Modifier) {
            Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(version.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (build.isNotBlank()) Text(build, style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant)
                Text(activity ?: "尚无游玩记录", style = MaterialTheme.typography.bodySmall)
                val status = listOfNotNull(
                    "当前版本".takeIf { selected }, association,
                    if (entry == null) "仅库记录" else entry.label.takeUnless { entry.playable },
                    "已收藏".takeIf { version.favorite }, version.personalScore?.let { "评分 $it/10" },
                    when {
                        version.autoSnapshotOnExit -> "退出自动备份"
                        version.saveFolderUri != null -> "已关联存档"
                        else -> null
                    })
                if (status.isNotEmpty()) Text(status.joinToString(" · "), style = MaterialTheme.typography.labelMedium, color = colors.primary)
            }
        }
        @Composable
        fun Actions() {
            FlowRow(verticalArrangement = Arrangement.spacedBy(4.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                MotionTextButton(onClick = onSelect, enabled = active) { Text(if (selected) "查看概览" else "选用此版本") }
                MotionTextButton(onClick = onLocal, enabled = active) { Text("库内记录") }
                if (entry?.playable == true) MotionIconButton(onClick = onPlay, enabled = active, tooltip = entry.title(version)) {
                    Icon(Icons.Outlined.PlayArrow, "${entry.title(version)} · $label")
                }
                MotionIconButton(onClick = onEdit, enabled = active && canEdit, tooltip = "编辑版本 · $label") {
                    Icon(Icons.Outlined.Edit, "编辑版本 · $label")
                }
            }
        }
        if (stacked) Column(Modifier.fillMaxWidth()) {
            Identity(Modifier.fillMaxWidth())
            Actions()
        } else Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Identity(Modifier.weight(1f))
            Actions()
        }
    }
}

@Composable
internal fun GalLocalIdentity(
    game: GalGame, onlineEnabled: Boolean, profileVisible: Boolean, enabled: Boolean,
    onOpen: () -> Unit, onDismiss: () -> Unit,
    actions: @Composable () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val byline = remember(game) {
        listOfNotNull("已隐藏".takeIf { game.hidden }, game.onlineSource?.title ?: game.catalogReference?.source?.title,
            when {
                game.folderUri != null -> game.locationTitle()
                game.androidPackageName != null -> "Android 应用"
                game.pspDocumentUri != null -> "本机 PSP 游戏"
                game.browserPlayable -> "网页版"
                game.onlinePage != null -> "来源记录"
                !game.hasGalLaunchTarget() -> "等待关联游戏目录"
                else -> "游戏库"
            }).distinct().joinToString(" · ")
    }
    val platform = remember(game) {
        listOfNotNull(game.engine.takeUnless { it == GalEngine.UNKNOWN }?.title,
            resolveGalRunner(game).takeUnless { it == GalRunner.AUTO }?.title,
            game.androidVersionCode?.let { "版本号 $it" }).distinct().joinToString(" · ")
    }
    val progress = galDetailProgress(game)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val compact = maxWidth < 352.dp * scale
        val hasCover = !game.cover.isNullOrBlank() || !game.artwork.isNullOrBlank()
        val showCover = onlineEnabled && hasCover && maxWidth >= 264.dp * scale
        val width = if (compact) 68.dp else 92.dp
        val picture = remember(game.id, game.cover, game.artwork, onlineEnabled) {
            GalCoverState(GalCoverImages(game.cover, game.artwork), wide = false)
        }
        val art = if (showCover) rememberGalDetailArt(picture, 104.dp, 150.dp) else null
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically) {
                if (showCover) Box(Modifier.size(width, width * 1.42f).clip(RoundedCornerShape(10.dp))
                    .background(colors.surfaceVariant), contentAlignment = Alignment.Center) {
                    when {
                        art != null -> art.Draw(Modifier.fillMaxSize(), ContentScale.Fit, "作品封面")
                        picture.source != null -> MediaCoverLoading()
                        else -> {
                            MediaCoverFallback(game.title, MediaCoverSection.GALGAME, miniature = true)
                            MediaCoverRetry(Modifier.align(Alignment.BottomEnd), game.title,
                                enabled = enabled && !profileVisible, onRetry = picture::retry)
                        }
                    }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(byline, style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant)
                    MediaDetailTitle(game.title, compact = compact, maxLines = if (compact) 2 else 3,
                        enabled = enabled && !profileVisible, onOpen = onOpen)
                }
            }
            actions()
            MediaDetailSynopsis(game.synopsis, lines = if (compact) 2 else 3, enabled = enabled && !profileVisible, onOpen = onOpen)
        }
        if (profileVisible) {
            val cover: (@Composable (Modifier) -> Unit)? = if (art == null) null else ({ frame ->
                art.Draw(frame.clip(RoundedCornerShape(9.dp)), ContentScale.Fit, "作品封面")
            })
            MediaDetailSheet(game.title, game.synopsis, onDismiss, byline = byline, cover = cover,
                section = MediaCoverSection.GALGAME, image = picture.decoded?.detailImage,
                landscape = art?.wide == true, identityExtra = {
                if (platform.isNotBlank()) Text(platform, style = MaterialTheme.typography.bodyMedium)
                if (progress != null) Text(progress, style = MaterialTheme.typography.labelLarge, color = colors.primary)
            }) {
                MediaDetailNames("其他标题", game.aliases)
                val facts = remember(game) { listOfNotNull(
                    game.personalScore?.let { "我的评分" to "$it/10" },
                    game.customTags.takeIf { it.isNotEmpty() }?.let { "我的标签" to it.joinToString(" · ") },
                    game.androidPackageName?.let { "应用包名" to it },
                    game.executable?.let { "启动文件" to it },
                    game.bangumiId?.let { "Bangumi" to it.toString() },
                    game.vndbId?.let { "VNDB" to it },
                ) }
                for ((label, value) in facts) {
                    Text(label, Modifier.semantics { heading() }, style = MaterialTheme.typography.labelLarge,
                        color = colors.onSurfaceVariant)
                    SelectionContainer { Text(value, style = MaterialTheme.typography.bodyMedium) }
                }
            }
        }
    }
}
