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
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import dev.mangaflow.ui.motion.rememberKeyboardNavigation
import dev.mangaflow.ui.platform.localToday
import dev.mangaflow.ui.platform.PlatformNotices
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Restore only the control that opened the sheet by keyboard, and only while
 * the same work is still visible. A pointer dismissal must not scroll the page. */
@Composable
internal fun GalProfileTarget(
    owner: String, visible: Boolean, enabled: Boolean, open: () -> Unit,
    content: @Composable (Modifier, () -> Unit) -> Unit,
) {
    val keyboard = rememberKeyboardNavigation()
    val anchor = remember(owner) { FocusRequester() }
    var restore by remember(anchor) { mutableStateOf(false) }
    LaunchedEffect(anchor, visible, enabled) {
        if (!visible && restore) {
            restore = false
            if (enabled) {
                withFrameNanos { }
                if (keyboard()) runCatching { anchor.requestFocus() }
            }
        }
    }
    key(owner) {
        content(Modifier.focusRequester(anchor)) {
            if (enabled && !visible) {
                restore = keyboard()
                open()
            }
        }
    }
}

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
    val identity = remember(version, count, local, onOpen != null, mode) {
        val entry = version.executable?.substringAfterLast('/')?.substringAfterLast('\\')?.takeIf(String::isNotBlank)
        val runner = resolveGalRunner(version).takeUnless { it == GalRunner.AUTO }?.title
        val build = listOfNotNull(version.androidVersionCode?.let { "版本号 $it" } ?: entry, runner,
            version.engine.takeUnless { it == GalEngine.UNKNOWN }?.title).distinct().joinToString(" · ")
        val action = when {
            onOpen == null && mode == GalEntryMode.MISSING -> "本机版本"
            onOpen == null -> "本机版本 · 来源未启用"
            local -> "查找版本与资源"
            count > 1 -> "已选版本"
            else -> "已入库 · 查看记录"
        }
        listOfNotNull(action, build.takeIf(String::isNotBlank), version.title.takeIf { count > 1 }).joinToString(" · ")
    }
    val detail = listOfNotNull(
        mode?.takeIf { it == GalEntryMode.CONFIGURE || it == GalEntryMode.MISSING }?.label,
        version.playStatus.takeUnless { it == GalPlayStatus.UNMARKED }?.title,
        galActivityLabel(version, GalRecentScope.ALL, sessionSummary = summary),
    ).joinToString(" · ").ifBlank { "尚无游玩记录" }
    key(version.id, version.addedAt) {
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
    var saving by remember(version?.id, version?.addedAt, online?.stageId) { mutableStateOf(false) }
    var saves by remember(version?.id, version?.addedAt, online?.stageId) { mutableStateOf(false) }
    val favorite = version?.favorite == true
    val active = enabled && !saving && !saves
    @Composable
    fun Buttons() {
        key(version?.id, version?.addedAt, favorite, online?.stageId) {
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
        if (version != null && galSaveBackupsAvailable) {
            GalProfileTarget("${version.id}:${version.addedAt}", saves, enabled && !saving,
                { if (active && current()) saves = true }) { frame, open ->
                MotionTextButton(onClick = open, modifier = frame, enabled = active) {
                    Icon(Icons.Outlined.FolderOpen, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("管理存档")
                }
            }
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
                MotionTextButton(onClick = onSelect, enabled = active) { Text(if (selected) "查看概览" else "选用版本") }
                MotionTextButton(onClick = onLocal, enabled = active) { Text("库内记录") }
                if (entry?.playable == true) key(version.id, version.addedAt, entry) {
                    MotionIconButton(onClick = onPlay, enabled = active, tooltip = entry.title(version)) {
                        Icon(entry.glyph(version), "${entry.title(version)} · $label")
                    }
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
        val compact = maxWidth < 356.dp * scale
        val gap = if (compact) 8.dp else 12.dp
        val available = onlineEnabled && (!game.cover.isNullOrBlank() || !game.artwork.isNullOrBlank())
        // Set aside room for the title before allocating a jacket. The button row
        // and progress sit below it and keep the full measure on both layouts.
        val width = minOf(maxWidth * .28f, 128.dp, maxWidth - gap - 148.dp * scale)
        val showCover = available && width >= 60.dp
        val picture = remember(game.id, game.addedAt, game.cover, game.artwork, onlineEnabled) {
            GalCoverState(GalCoverImages(game.cover, game.artwork), wide = false)
        }
        val art = if (available && (showCover || profileVisible)) rememberGalDetailArt(picture,
            maxOf(width, 148.dp), maxOf(width * 1.44f, 212.dp), LocalGalDetailReads.current) else null
        val interactive = enabled && !profileVisible
        val owner = "${game.id}:${game.addedAt}"
        val alternate = remember(game.title, game.aliases) {
            game.aliases.firstOrNull { it.isNotBlank() && !it.equals(game.title, ignoreCase = true) }
        }
        val surface = colors.surface
        val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth().drawWithCache {
                val origin = Offset(if (rtl) size.width - width.toPx() * .5f else width.toPx() * .5f, size.height * .45f)
                val wash = if (!showCover) null else art?.pigment?.let {
                    Brush.radialGradient(listOf(lerp(surface, it, .22f), surface.copy(alpha = 0f)),
                        center = origin, radius = (size.width * .88f).coerceAtLeast(1f))
                }
                onDrawBehind { if (wash != null) drawRect(wash) }
            }, horizontalArrangement = Arrangement.spacedBy(gap), verticalAlignment = Alignment.CenterVertically) {
                if (showCover) Box(Modifier.size(width, width * 1.44f).clip(RoundedCornerShape(10.dp))
                    .background(colors.surfaceVariant), contentAlignment = Alignment.Center) {
                    when {
                        art != null -> art.Draw(Modifier.fillMaxSize(), ContentScale.Fit, "作品封面")
                        picture.source != null -> MediaCoverLoading()
                        else -> {
                            MediaCoverFallback(game.title, MediaCoverSection.GALGAME, miniature = true)
                            MediaCoverRetry(Modifier.align(Alignment.BottomEnd), game.title,
                                enabled = interactive, onRetry = picture::retry)
                        }
                    }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    GalProfileTarget(owner, profileVisible, enabled, onOpen) { frame, open ->
                        MediaDetailTitle(game.title, frame.fillMaxWidth(), compact = compact, maxLines = 3,
                            style = MaterialTheme.typography.titleLarge.copy(
                                fontSize = if (compact) 20.sp else 24.sp, lineHeight = if (compact) 26.sp else 31.sp,
                                fontWeight = FontWeight.Bold),
                            enabled = interactive, onOpen = open)
                    }
                    if (!compact && alternate != null) Text(alternate, style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(byline, style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            actions()
            if (game.synopsis.isNotBlank()) GalProfileTarget(owner, profileVisible, enabled, onOpen) { frame, open ->
                MediaDetailSynopsis(game.synopsis, modifier = frame, lines = if (compact) 2 else 3,
                    enabled = interactive, onOpen = open)
            }
        }
        if (profileVisible) {
            val cover: (@Composable (Modifier) -> Unit)? = if (art == null) null else ({ frame ->
                art.Draw(frame.clip(RoundedCornerShape(9.dp)), ContentScale.Fit, "作品封面")
            })
            MediaDetailSheet(game.title, game.synopsis, onDismiss, byline = byline, cover = cover,
                section = MediaCoverSection.GALGAME, pigment = art?.pigment,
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
