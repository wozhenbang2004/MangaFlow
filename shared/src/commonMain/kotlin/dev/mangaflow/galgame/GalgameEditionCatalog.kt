package dev.mangaflow.galgame

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.ui.ActionMenuEntry
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.motion.rememberTabLabelPixels
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeoutOrNull

internal data class GalEditionCatalog(
    val editions: List<GalWorkEdition>,
    val remote: Boolean,
    val pending: Boolean,
    val problem: String?,
    val pause: GalRetryWindow?,
    val connectionIssue: Boolean,
    val offline: Boolean,
    val loadMore: (() -> Unit)?,
    val retry: () -> Unit,
) {
    val failed get() = problem != null
}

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
    var problem by remember(workKey) { mutableStateOf<String?>(null) }
    val pause = if (remote) rememberGalSourceLimits(touchGalSessionChanges.value)[GalSource.NEXTMOE] else null
    var connectionIssue by remember(workKey) { mutableStateOf(false) }
    var nextCursor by remember(workKey) { mutableStateOf<String?>(null) }
    var seenCursors by remember(workKey) { mutableStateOf<Set<String>>(emptySet()) }

    fun load() {
        if (!remote || !visible || offline || completed != attempt || GalSource.NEXTMOE.paused(touchGalSessionChanges.value)) return
        attempt++
    }
    LaunchedEffect(workKey, visible, remote, attempt, offline) {
        if (!visible || !pending) return@LaunchedEffect
        val cursor = nextCursor.takeIf { initialized }
        problem = null
        connectionIssue = offline || galOffline(context)
        if (connectionIssue) problem = "尚未联网读取发行目录。"
        else try {
            val page = withTimeoutOrNull(14_000L) {
                withGalReadLimit(GalSource.NEXTMOE) { loadGalCatalogEditions(context, game, cursor) }
            }
            currentCoroutineContext().ensureActive()
            if (page == null) {
                problem = "读取发行目录超时，请稍后重试。"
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
            problem = galSourceFailure(failure)
            if (failure.galAccessDenied()) {
                initialized = false
                entries = emptyList()
                nextCursor = null
                seenCursors = emptySet()
            }
            connectionIssue = failure.galConnectionFailure()
        }
        completed = attempt
    }
    return GalEditionCatalog(
        editions = if (remote) entries else game.profile.editions.mapNotNull(GalWorkEdition::forGalDevice),
        remote = remote, pending = pending, problem = problem.takeIf { remote && !pending }, pause = pause,
        connectionIssue = remote && connectionIssue, offline = offline,
        loadMore = if (remote && nextCursor != null && problem == null && !pending) ::load else null,
        retry = ::load,
    )
}

@Composable
internal fun GalPublisherEditions(game: GalOnlineGame, catalog: GalEditionCatalog, showRecovery: Boolean) {
    val device = currentGalDownloadPlatform ?: return
    if (!catalog.remote && catalog.editions.isEmpty()) return
    val provider = if (catalog.remote) GalSource.NEXTMOE.title else game.source.title
    Text("${device.title} 发行记录 · $provider", style = MaterialTheme.typography.titleLarge)
    if (catalog.editions.isNotEmpty()) {
        var language by rememberSaveable(game.stageId, catalog.remote) { mutableStateOf<String?>(null) }
        val languages = remember(catalog.editions) {
            catalog.editions.flatMap { it.languages.distinct() }.filter(String::isNotBlank)
                .groupingBy { it }.eachCount().entries.sortedBy { it.key }
        }
        GalEditionFilters(languages, catalog.editions.size, language) { language = it }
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
    catalog.problem?.let { problem ->
        Text(problem, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        RecoveryHint(active = showRecovery && (catalog.connectionIssue || catalog.offline))
        MotionTextButton(onClick = catalog.retry, enabled = !catalog.offline && catalog.pause == null) {
            Text(if (catalog.editions.isEmpty()) "重试发行目录" else "重试下一页发行记录")
        }
    }
    catalog.loadMore?.let { onClick ->
        catalog.pause?.let { Text(it.label, style = MaterialTheme.typography.bodySmall) }
        MotionTextButton(onClick = onClick, enabled = !catalog.offline && catalog.pause == null) { Text("加载更多发行版本") }
    }
    Spacer(Modifier.height(6.dp))
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GalEditionFilters(
    options: List<Map.Entry<String, Int>>, total: Int, selected: String?, onSelect: (String?) -> Unit,
) {
    if (options.size < 2 && selected == null) return
    val choices: List<Pair<String?, String>> = remember(options, total) {
        listOf(null to "全部 · $total") + options.map { it.key to "${it.key} · ${it.value}" }
    }
    val current = choices.firstOrNull { it.first == selected }?.second
    val style = MaterialTheme.typography.labelLarge
    val direct = if (choices.size <= 6 && current != null) {
        val widths = rememberTabLabelPixels(choices.map { it.second }, style.fontSize,
            FontWeight.Bold, FontWeight.Medium, style)
        with(LocalDensity.current) {
            // Account for the wider selected button regardless of which language is active.
            widths.fold(48.dp) { width, pixels -> width + maxOf(64.dp, pixels.toDp() + 20.dp) + 4.dp } + 32.dp
        }
    } else null
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val useMenu = direct == null || maxWidth < direct
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp),
            itemVerticalAlignment = Alignment.CenterVertically) {
            if (useMenu) {
                GalChoiceMenu("语言 · " + (current ?: "$selected · 0")) {
                    for ((value, label) in choices) add(ActionMenuEntry(label, selected = value == selected) {
                        onSelect(value)
                    })
                }
                if (selected != null) MotionTextButton(onClick = { onSelect(null) }) { Text("清除筛选") }
            } else {
                Text("语言", style = MaterialTheme.typography.labelMedium)
                for ((value, label) in choices) {
                    if (value == selected) MotionButton(onClick = { onSelect(null) }) { Text(label) }
                    else MotionTextButton(onClick = { onSelect(value) }) { Text(label) }
                }
            }
        }
    }
}
