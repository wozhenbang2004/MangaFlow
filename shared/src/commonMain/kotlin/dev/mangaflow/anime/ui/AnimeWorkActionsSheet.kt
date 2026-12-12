package dev.mangaflow.anime.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.BookmarkRemove
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import dev.mangaflow.anime.AnimeSubject
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.ui.CompactMenuAction
import dev.mangaflow.ui.DesktopMenuAction
import dev.mangaflow.ui.MangaLayout
import dev.mangaflow.ui.motion.MotionBottomSheet

internal enum class AnimeWorkAction { OPEN, FOLLOW, UNFOLLOW, RATINGS }

/** The same work commands go straight into the pointer menu. Long press retains the touch sheet. */
internal class AnimeWorkActions(
    private val followedIds: Set<String>?,
    private val request: (AnimeSubject, AnimeWorkAction?) -> Unit,
) {
    fun forCurrent(resolve: (AnimeSubject) -> AnimeSubject?) = AnimeWorkActions(followedIds) { subject, command ->
        resolve(subject)?.let { request(it, command) }
    }

    fun showSheet(subject: AnimeSubject) = request(subject, null)

    fun desktopMenu(subject: AnimeSubject, onOpen: () -> Unit = { request(subject, AnimeWorkAction.OPEN) }): List<DesktopMenuAction> {
        if (platformKind != PlatformKind.DESKTOP) return emptyList()
        return buildList {
            add(DesktopMenuAction("查看详情", icon = Icons.Outlined.Info, onClick = onOpen))
            followedIds?.let { ids ->
                val followed = subject.id in ids
                add(DesktopMenuAction(if (followed) "取消追番" else "加入追番",
                    icon = if (followed) Icons.Outlined.BookmarkRemove else Icons.Outlined.BookmarkAdd,
                    destructive = followed) {
                    request(subject, if (followed) AnimeWorkAction.UNFOLLOW else AnimeWorkAction.FOLLOW)
                })
            }
            add(DesktopMenuAction("各站评分", icon = Icons.Outlined.StarOutline) {
                request(subject, AnimeWorkAction.RATINGS)
            })
        }
    }
}

/** The actual manga quick-action sheet, with anime-owned identity and explicit follow intent. */
@Composable
internal fun AnimeWorkActionsSheet(
    subject: AnimeSubject,
    followed: Boolean,
    backdrop: HazeState,
    onDismiss: () -> Unit,
    onChoose: (AnimeWorkAction) -> Unit,
) {
    MotionBottomSheet(onDismissRequest = onDismiss, backdrop = backdrop, desktopCloseButton = true,
        desktopWidth = animePanelWidth(360.dp, MangaLayout.PanelWidth)) { dismiss ->
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 16.dp)) {
            Row(Modifier.padding(bottom = 12.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                AnimePoster(subject, Modifier.size(56.dp, 84.dp))
                Text(subject.title, style = animeWorkTitleStyle(large = true),
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            CompactMenuAction(Icons.Outlined.Info, "查看详情", onClick = {
                onChoose(AnimeWorkAction.OPEN); dismiss()
            })
            CompactMenuAction(Icons.Outlined.BookmarkBorder, if (followed) "取消追番" else "加入追番", onClick = {
                onChoose(if (followed) AnimeWorkAction.UNFOLLOW else AnimeWorkAction.FOLLOW); dismiss()
            })
            CompactMenuAction(Icons.Outlined.StarOutline, "各站评分", onClick = {
                onChoose(AnimeWorkAction.RATINGS); dismiss()
            })
        }
    }
}
