package dev.mangaflow.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Bookmarks
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.mangaflow.CopyExploreState
import dev.mangaflow.data.CopyCatalogSelection
import dev.mangaflow.json.JSONArray
import dev.mangaflow.json.JSONObject
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.platform.storage.preferences
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.platform.PlatformNotices
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

private const val PIN_LIMIT = 8
private val pinLock = Mutex()
private data class FilterPaths(val theme: String, val scope: String, val order: String) {
    // Never send a persisted directory path. Resolve it against the current provider's
    // own directory so removed or renamed filters are explicit.
    fun resolve(state: CopyExploreState): CopyCatalogSelection? {
        val category = if (theme.isEmpty()) null else
            state.directory.themes.firstOrNull { it.path == theme }
                ?: state.themes.firstOrNull { it.path == theme } ?: return null
        val range = if (scope.isEmpty()) null else state.directory.scopes.firstOrNull { it.path == scope } ?: return null
        if (order != CopyCatalogSelection().ordering && state.directory.orderings.none { it.path == order }) return null
        return CopyCatalogSelection(category, range, order)
    }
}

private data class FilterPin(val paths: FilterPaths, val caption: String)

private fun CopyCatalogSelection.pin(state: CopyExploreState): FilterPin? {
    if (original != null || this == CopyCatalogSelection()) return null
    val orderLabel = state.directory.orderings.firstOrNull { it.path == ordering }?.name
        ?.takeIf { ordering != CopyCatalogSelection().ordering }
    val caption = listOfNotNull(theme?.name, scope?.name, orderLabel).joinToString(" · ").take(80)
    val paths = FilterPaths(theme?.path.orEmpty(), scope?.path.orEmpty(), ordering)
    if (caption.isBlank() || paths.resolve(state) == null) return null
    return FilterPin(paths, caption)
}

private fun readPins(source: String?): List<FilterPin> {
    if (source.isNullOrBlank()) return emptyList()
    val array = JSONArray(source)
    return buildList<FilterPin> {
        repeat(minOf(PIN_LIMIT, array.length())) { index ->
            val row = array.optJSONObject(index) ?: return@repeat
            val caption = row.optString("label").take(80).trim()
            val value = FilterPaths(row.optString("theme"), row.optString("scope"), row.optString("order"))
            if (caption.isNotEmpty() && value.order.isNotBlank()) add(FilterPin(value, caption))
        }
    }.distinctBy { it.paths }
}

@Composable
internal fun CopyQuickFilters(
    state: CopyExploreState, active: Boolean, backdrop: dev.chrisbanes.haze.HazeState,
    select: (CopyCatalogSelection) -> Unit, openFilters: () -> Unit,
) {
    val context = LocalMangaContext.current
    val store = remember(context) { preferences(context, "copy_catalog_shortcuts_v1") }
    val scope = rememberCoroutineScope()
    var pins by remember(store) { mutableStateOf<List<FilterPin>?>(null) }
    var saving by remember { mutableStateOf(false) }
    var unreadable by remember { mutableStateOf(false) }
    var opened by remember(active, state.contentKey) { mutableStateOf(false) }
    var managing by remember(opened) { mutableStateOf(false) }
    val current by rememberUpdatedState(state)
    val enabled by rememberUpdatedState(active)
    LaunchedEffect(store) {
        try {
            pins = withContext(Dispatchers.IO) { pinLock.withLock { readPins(store.getString("pins")) } }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { unreadable = true }
    }
    val choices = pins.orEmpty()
    val here = state.selection.pin(state)
    val pinned = here != null && choices.any { it.paths == here.paths }

    fun save(pin: FilterPin, remove: Boolean) {
        if (saving || !enabled || pins == null) return
        saving = true
        scope.launch {
            try {
                pins = withContext(Dispatchers.IO) {
                    pinLock.withLock {
                        val previous = readPins(store.getString("pins"))
                        if (previous != choices) return@withLock previous
                        val rest = previous.filterNot { it.paths == pin.paths }
                        val next = if (remove) rest else listOf(pin) + rest
                        check(next.size <= PIN_LIMIT)
                        val array = JSONArray()
                        for (item in next) array.put(JSONObject().put("theme", item.paths.theme)
                            .put("scope", item.paths.scope).put("order", item.paths.order).put("label", item.caption))
                        check(store.edit().putString("pins", array.toString()).commit())
                        next
                    }
                }
                val saved = pins.orEmpty().any { it.paths == pin.paths }
                PlatformNotices.show(when {
                    saved == remove -> "常用筛选已变化，请重新选择。"
                    saved -> "已收藏「${pin.caption}」"
                    else -> "已从常用筛选移除"
                })
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { PlatformNotices.show("常用筛选未能保存，请检查存储空间。") }
            finally { saving = false }
        }
    }

    val actions = if (!opened) emptyList() else buildList<ActionMenuEntry> {
        if (managing) {
            for (pin in choices) add(ActionMenuEntry("移除 · ${pin.caption}", icon = Icons.Outlined.Close) { save(pin, true) })
        } else {
            if (unreadable) add(ActionMenuEntry("常用筛选无法读取", enabled = false) {})
            else if (here != null && (pinned || choices.size < PIN_LIMIT)) {
                add(ActionMenuEntry(if (pinned) "取消收藏当前筛选" else "收藏当前筛选",
                    icon = if (pinned) Icons.Outlined.Bookmarks else Icons.Outlined.BookmarkBorder) {
                    if (current.selection.pin(current)?.paths == here.paths) save(here, pinned)
                })
            } else if (here != null) add(ActionMenuEntry("已收藏 8 组，可移除后再添加", enabled = false) {})
            else add(ActionMenuEntry("选择可收藏的题材和范围", icon = Icons.Outlined.Tune, onClick = openFilters))
            for (pin in choices) {
                val resolved = pin.paths.resolve(state)
                val caption = resolved?.pin(state)?.caption ?: "${pin.caption} · 目录中未找到"
                add(ActionMenuEntry(caption, enabled = resolved != null, selected = pin.paths == here?.paths) {
                    if (enabled) pin.paths.resolve(current)?.let(select)
                })
            }
            if (state.selection != CopyCatalogSelection()) add(ActionMenuEntry("清除当前筛选",
                icon = Icons.Outlined.RestartAlt) { if (enabled) select(CopyCatalogSelection()) })
            if (choices.isNotEmpty()) add(ActionMenuEntry("管理常用筛选", keepOpen = true) { managing = true })
        }
    }
    Box {
        MotionIconButton({ opened = !opened }, Modifier.size(44.dp),
            enabled = active && !saving && (pins != null || unreadable), tooltip = "常用筛选") {
            Icon(if (pinned) Icons.Outlined.Bookmarks else Icons.Outlined.BookmarkBorder, "常用筛选",
                Modifier.size(19.dp), tint = if (pinned) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
        }
        AnchoredActionMenu(opened, actions, { opened = false }, backdrop)
    }
}
