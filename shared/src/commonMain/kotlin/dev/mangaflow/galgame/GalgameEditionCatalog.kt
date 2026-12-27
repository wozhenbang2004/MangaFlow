package dev.mangaflow.galgame

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import dev.mangaflow.ui.RecoveryHint
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.MotionTextButton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeoutOrNull

internal data class GalEditionCatalog(
    val editions: List<GalWorkEdition>,
    val remote: Boolean,
    val pending: Boolean,
    val failed: Boolean,
    val connectionIssue: Boolean,
    val offline: Boolean,
    val loadMore: (() -> Unit)?,
    val retry: () -> Unit,
)

@Composable
internal fun rememberGalEditionCatalog(
    game: GalOnlineGame, visible: Boolean, offline: Boolean, nextMoeEnabled: Boolean,
): GalEditionCatalog {
    val context = LocalMangaContext.current
    val remote = nextMoeEnabled && (game.source == GalSource.KUNGAL || game.source == GalSource.NEXTMOE)
    val workKey = galCatalogEditionWorkId(game)?.let { "catalog:$it" } ?: game.stageId
    var entries by remember(workKey) { mutableStateOf<List<GalWorkEdition>>(emptyList()) }
    var initialized by remember(workKey) { mutableStateOf(false) }
    var attempt by remember(workKey) { mutableStateOf(0) }
    var completed by remember(workKey) { mutableStateOf(-1) }
    val pending = remote && completed != attempt
    var failed by remember(workKey) { mutableStateOf(false) }
    var connectionIssue by remember(workKey) { mutableStateOf(false) }
    var nextCursor by remember(workKey) { mutableStateOf<String?>(null) }
    var seenCursors by remember(workKey) { mutableStateOf<Set<String>>(emptySet()) }

    fun load() {
        if (!remote || !visible || offline || completed != attempt) return
        attempt++
    }
    LaunchedEffect(workKey, visible, remote, attempt, offline) {
        if (!visible || !pending) return@LaunchedEffect
        val cursor = nextCursor.takeIf { initialized }
        failed = false
        connectionIssue = offline || galOffline(context)
        if (connectionIssue) failed = true
        else try {
            val page = withTimeoutOrNull(14_000L) { loadGalCatalogEditions(context, game, cursor) }
            currentCoroutineContext().ensureActive()
            if (page == null) {
                failed = true
                connectionIssue = true
            } else {
                val compatible = page.editions.mapNotNull(GalWorkEdition::forGalDevice)
                entries = (if (cursor == null) compatible else entries + compatible).distinctBy(GalWorkEdition::id)
                cursor?.let { seenCursors = seenCursors + it }
                nextCursor = page.nextCursor?.takeIf { it.isNotBlank() && it !in seenCursors }
                initialized = true
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            currentCoroutineContext().ensureActive()
            failed = true
            connectionIssue = failure.galConnectionFailure()
        }
        completed = attempt
    }
    return GalEditionCatalog(
        editions = if (remote) entries else game.profile.editions.mapNotNull(GalWorkEdition::forGalDevice),
        remote = remote, pending = pending, failed = remote && failed && !pending,
        connectionIssue = remote && connectionIssue, offline = offline,
        loadMore = if (remote && nextCursor != null && !failed && !pending && !offline) ::load else null,
        retry = ::load,
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GalPublisherEditions(game: GalOnlineGame, catalog: GalEditionCatalog, showRecovery: Boolean) {
    val device = currentGalDownloadPlatform ?: return
    if (!catalog.remote && catalog.editions.isEmpty()) return
    val provider = if (catalog.remote) GalSource.NEXTMOE.title else game.source.title
    Text("${device.title} 发行记录 · $provider", style = MaterialTheme.typography.titleLarge)
    if (catalog.editions.isNotEmpty()) {
        var language by rememberSaveable(game.stageId) { mutableStateOf<String?>(null) }
        val languages = catalog.editions.flatMap(GalWorkEdition::languages).distinct().sorted()
        GalEditionFilters("语言", languages, language) { language = it }
        val selectedLanguage = language
        val matches = remember(catalog.editions, selectedLanguage) {
            catalog.editions.filter { selectedLanguage == null || selectedLanguage in it.languages }
        }
        if (matches.isEmpty()) Text("已加载的版本中没有符合筛选的条目。", color = MaterialTheme.colorScheme.onSurfaceVariant)
        GalProfileEditions(matches)
    } else if (!catalog.pending && !catalog.failed) {
        Text("已加载的记录里暂无 ${device.title} 发行版。", color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (catalog.pending) Text("正在读取发行版本…", color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (catalog.failed) {
        RecoveryHint(active = showRecovery && (catalog.connectionIssue || catalog.offline))
        MotionTextButton(onClick = catalog.retry, enabled = !catalog.offline) {
            Text(if (catalog.editions.isEmpty()) "发行目录暂时无法读取 · 重试" else "重试下一页发行记录")
        }
    }
    catalog.loadMore?.let { onClick -> MotionTextButton(onClick = onClick) { Text("加载更多发行版本") } }
    Spacer(Modifier.height(6.dp))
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
