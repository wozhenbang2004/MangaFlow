package dev.mangaflow.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.mangaflow.data.Manga
import dev.mangaflow.data.UnifiedMangaRepository
import dev.mangaflow.data.sourceDisplayName
import dev.mangaflow.platform.formatInstantMillis
import dev.mangaflow.storage.ReadingProgress
import dev.mangaflow.ui.motion.MotionIconButton

/** Only mounted after choosing 接着读. The catalogue below keeps its own full order. */
@Composable
internal fun MangaResumeStage(
    works: List<Manga>,
    record: ReadingProgress,
    repository: UnifiedMangaRepository,
    enabled: Boolean,
    onSelect: (String) -> Unit,
    onContinue: (ReadingProgress) -> Unit,
    onHistory: ((ReadingProgress) -> Unit)?,
    onOpen: (Manga) -> Unit,
    onManage: (Manga) -> Unit,
    desktopActions: (Manga) -> List<DesktopMenuAction>,
) {
    val work = record.manga
    val index = works.indexOfFirst { it.id == work.id && it.sourceId == work.sourceId }
    if (index < 0) return
    val colors = MaterialTheme.colorScheme
    val source = work.sourceName.ifBlank { sourceDisplayName(work.sourceId) }
    val time = remember(record.updatedAt) { formatInstantMillis(record.updatedAt, "M/d HH:mm") }
    val canOpen: (Manga) -> Boolean = { book ->
        enabled && !repository.isAdultSource(book.sourceId) && repository.canAssociateWorkSource(book, book.sourceId)
    }
    val transition = LocalMangaCoverTransition.current
    val lead: @Composable () -> Unit = {
        key(record) {
            ResumeSpotlight(
                title = work.title, kicker = "$time  ·  $source", action = "继续阅读",
                position = recentReadingLocation(record, record.continueChapterCaption()),
                progress = detailReadingFraction(record),
                enabled = enabled,
                onResume = { if (canOpen(work)) onContinue(record) },
                cover = { bounds -> MangaCover(work, repository, bounds) },
                secondaryLabel = "章节记录",
                onSecondary = onHistory?.let { show -> { if (canOpen(work)) show(record) } },
                accent = FeaturedCoverColors.get(work.coverUrl) ?: colors.primary,
            )
        }
    }
    val picker: @Composable () -> Unit = {
        Column(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(if (works.size > 1) "最近阅读  ${index + 1} / ${works.size}" else "最近阅读",
                    Modifier.weight(1f), color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelMedium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (works.size > 1) {
                    MotionIconButton(onClick = { onSelect(works[(index + works.size - 1) % works.size].id) },
                        modifier = Modifier.size(44.dp), enabled = enabled, tooltip = "上一本") {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, "上一本", Modifier.size(18.dp))
                    }
                    MotionIconButton(onClick = { onSelect(works[(index + 1) % works.size].id) },
                        modifier = Modifier.size(44.dp), enabled = enabled, tooltip = "下一本") {
                        Icon(Icons.AutoMirrored.Outlined.ArrowForward, "下一本", Modifier.size(18.dp))
                    }
                }
                key(work.id) {
                    MotionIconButton(onClick = { if (canOpen(work)) onManage(work) }, enabled = enabled,
                        modifier = Modifier.size(44.dp), tooltip = "详情、书架和评分") {
                        Icon(Icons.Outlined.MoreHoriz, "《${work.title}》更多操作", Modifier.size(19.dp))
                    }
                }
            }
            if (works.size > 1) DiscoverArtworkStrip(works, work.id, repository, 64.dp, enabled, onSelect,
                onOpen = { selected ->
                    if (canOpen(selected)) {
                        transition?.select?.invoke(null)
                        onOpen(selected)
                    }
                }, desktopActions = desktopActions, onArtwork = false)
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        if (works.size > 1 && maxWidth >= 840.dp * scale) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                Box(Modifier.weight(3f)) { lead() }
                Box(Modifier.weight(2f)) { picker() }
            }
        } else Column {
            lead()
            picker()
        }
    }
}
