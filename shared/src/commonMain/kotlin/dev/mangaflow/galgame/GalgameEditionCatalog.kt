package dev.mangaflow.galgame

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.MotionTextButton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

internal data class GalEditionCatalog(
    val editions: List<GalWorkEdition>,
    val remote: Boolean,
    val pending: Boolean,
    val failed: Boolean,
    val loadMore: (() -> Unit)?,
    val retry: () -> Unit,
)

@Composable
internal fun rememberGalEditionCatalog(game: GalOnlineGame, visible: Boolean): GalEditionCatalog {
    val context = LocalMangaContext.current
    val scope = rememberCoroutineScope()
    val remote = game.source == GalSource.KUNGAL || game.source == GalSource.NEXTMOE
    val workKey = galCatalogEditionWorkId(game)?.let { "catalog:$it" } ?: game.stageId
    var entries by remember(workKey) { mutableStateOf<List<GalWorkEdition>>(emptyList()) }
    var initialized by remember(workKey) { mutableStateOf(false) }
    var pending by remember(workKey) { mutableStateOf(false) }
    var failed by remember(workKey) { mutableStateOf(false) }
    var nextCursor by remember(workKey) { mutableStateOf<String?>(null) }
    var seenCursors by remember(workKey) { mutableStateOf<Set<String>>(emptySet()) }

    fun load(cursor: String?) {
        if (!remote || pending) return
        pending = true
        failed = false
        scope.launch {
            try {
                val page = withTimeoutOrNull(14_000L) { loadGalCatalogEditions(context, game, cursor) }
                if (page == null) {
                    failed = true
                } else {
                    entries = (if (cursor == null) page.editions else entries + page.editions).distinctBy(GalWorkEdition::id)
                    cursor?.let { seenCursors = seenCursors + it }
                    nextCursor = page.nextCursor?.takeIf { it.isNotBlank() && it !in seenCursors }
                    initialized = true
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                failed = true
            } finally {
                pending = false
            }
        }
    }

    LaunchedEffect(workKey, visible) {
        if (visible && !initialized && !failed) load(null)
    }
    return GalEditionCatalog(
        editions = if (remote) entries else game.profile.editions,
        remote = remote, pending = pending || (remote && visible && !initialized && !failed), failed = failed,
        loadMore = nextCursor?.takeIf { !failed && !pending }?.let { cursor -> { load(cursor) } },
        retry = { load(if (initialized) nextCursor else null) },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GalPublisherEditions(game: GalOnlineGame, catalog: GalEditionCatalog) {
    if (!catalog.remote && catalog.editions.isEmpty()) return
    Text(if (catalog.remote) "NextMoe 发行目录" else "${game.source.title} 发行目录", style = MaterialTheme.typography.titleLarge)
    if (catalog.editions.isNotEmpty()) {
        var language by rememberSaveable(game.stageId) { mutableStateOf<String?>(null) }
        var platform by rememberSaveable(game.stageId) { mutableStateOf<String?>(null) }
        val platforms = catalog.editions.flatMap(GalWorkEdition::platforms).distinct().sorted()
        val languages = catalog.editions.flatMap(GalWorkEdition::languages).distinct().sorted()
        GalEditionFilters("平台", platforms, platform) { platform = it }
        GalEditionFilters("语言", languages, language) { language = it }
        val selectedLanguage = language
        val selectedPlatform = platform
        val matches = remember(catalog.editions, selectedLanguage, selectedPlatform) {
            catalog.editions.filter { (selectedLanguage == null || selectedLanguage in it.languages) &&
                (selectedPlatform == null || selectedPlatform in it.platforms) }
        }
        if (matches.isEmpty()) Text("已加载的版本中没有符合筛选的条目。", color = MaterialTheme.colorScheme.onSurfaceVariant)
        GalProfileEditions(matches)
    } else if (!catalog.pending && !catalog.failed) {
        Text("暂无发行记录。", color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (catalog.pending) Text("正在读取发行版本…", color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (catalog.failed) MotionTextButton(onClick = catalog.retry) { Text("发行目录暂时无法读取 · 重试") }
    catalog.loadMore?.let { onClick -> MotionTextButton(onClick = onClick) { Text("加载更多发行版本") } }
    HorizontalDivider()
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GalEditionFilters(label: String, options: List<String>, selected: String?, onSelect: (String?) -> Unit) {
    if (options.size < 2 && selected == null) return
    @Composable
    fun Fields() {
        Text(label, style = MaterialTheme.typography.labelMedium)
        if (selected != null) MotionTextButton(onClick = { onSelect(null) }) { Text("全部") }
        options.forEach { option ->
            if (option == selected) MotionButton(onClick = { onSelect(null) }) { Text(option) }
            else MotionTextButton(onClick = { onSelect(option) }) { Text(option) }
        }
    }
    if (LocalGalCompactDetail.current) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) { Fields() }
    } else FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) { Fields() }
}
