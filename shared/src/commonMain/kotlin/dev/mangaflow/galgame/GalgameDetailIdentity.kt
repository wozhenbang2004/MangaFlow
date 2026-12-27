package dev.mangaflow.galgame

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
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
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.platform.localToday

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
    folderUri?.let { locationDetail() }?.takeUnless { it.isBlank() || it == title },
    executable?.takeIf(String::isNotBlank),
).distinct().joinToString(" · ")

@Composable
internal fun GalEditionSummary(
    version: GalGame?, mode: GalEntryMode?, count: Int, activity: String?, enabled: Boolean, onOpen: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val identity = remember(version) {
        version?.let { it.libraryBuildLabel() ?: it.engine.takeUnless { engine -> engine == GalEngine.UNKNOWN }?.title ?: it.title }
    }
    val information = listOfNotNull(
        version?.let(::resolveGalRunner)?.takeUnless { it == GalRunner.AUTO }?.displayTitle(),
        mode?.takeUnless { it == GalEntryMode.READY }?.label,
        activity.takeIf { version != null },
    ).joinToString(" · ")
    MotionTextButton(onClick = onOpen, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
        colors = ButtonDefaults.textButtonColors(containerColor = colors.primary.copy(alpha = .08f), contentColor = colors.onSurface),
        shape = RoundedCornerShape(14.dp), contentPadding = PaddingValues(horizontal = 12.dp, vertical = 9.dp)) {
        Icon(Icons.Outlined.Layers, null, modifier = Modifier.size(18.dp), tint = colors.primary)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(if (identity == null) "选择本机版本 · $count 个" else "本机 · $identity",
                style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val detail = if (version == null) "选择后可查看对应的游玩记录" else information
            if (detail.isNotEmpty()) Text(detail, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
        Icon(Icons.Outlined.ChevronRight, "查看版本与资源", Modifier.size(18.dp), tint = colors.primary)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GalEditionOption(
    version: GalGame, entry: GalEntryMode, selected: Boolean, canChoose: Boolean, active: Boolean, canEdit: Boolean,
    onSelect: () -> Unit, onPlay: () -> Unit, onEdit: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val build = remember(version) { version.detailBuild() }
    val selectedVersion = selected
    val title = if (selected) "当前版本 · ${version.title}" else version.title
    val label = listOfNotNull(version.title, build.takeIf(String::isNotBlank)).joinToString(" · ")
    val activity = galDetailProgress(version)
    val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    BoxWithConstraints(Modifier.fillMaxWidth().background(
        if (selected) colors.primary.copy(alpha = .09f) else colors.surfaceVariant.copy(alpha = .35f),
        RoundedCornerShape(14.dp)).padding(horizontal = 12.dp, vertical = 9.dp)
        .semantics { this.selected = selectedVersion }) {
        val stacked = maxWidth < 318.dp * scale
        @Composable
        fun Identity(modifier: Modifier) {
            Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (build.isNotBlank()) Text(build, style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant)
                if (activity != null) Text(activity, style = MaterialTheme.typography.bodySmall)
                if (!entry.playable) Text(entry.label, style = MaterialTheme.typography.labelMedium, color = colors.primary)
            }
        }
        @Composable
        fun Actions() {
            FlowRow(verticalArrangement = Arrangement.spacedBy(4.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                if (canChoose) MotionTextButton(onClick = onSelect, enabled = active) {
                    Text(if (selected) "查看记录" else "选用此版本")
                }
                if (entry.playable) MotionIconButton(onClick = onPlay, enabled = active, tooltip = entry.title(version)) {
                    Icon(Icons.Outlined.PlayArrow, "${entry.title(version)} · $label")
                }
                MotionIconButton(onClick = onEdit, enabled = active && canEdit, tooltip = "编辑版本 · $label") {
                    Icon(Icons.Outlined.Edit, "编辑版本 · $label")
                }
            }
        }
        if (stacked || canChoose) Column(Modifier.fillMaxWidth()) {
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
    game: GalGame, mode: GalEntryMode, profileVisible: Boolean, enabled: Boolean,
    onOpen: () -> Unit, onDismiss: () -> Unit,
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
        val showCover = hasCover && maxWidth >= 264.dp * scale
        val width = if (compact) 68.dp else 92.dp
        val picture = remember(game.id, game.cover, game.artwork) {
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
                    if (platform.isNotBlank()) Text(platform, style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant)
                    if (mode == GalEntryMode.MISSING) Text(mode.label, style = MaterialTheme.typography.bodySmall,
                        color = colors.error)
                }
            }
            if (progress != null) Text(progress, style = MaterialTheme.typography.labelLarge, color = colors.primary)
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
