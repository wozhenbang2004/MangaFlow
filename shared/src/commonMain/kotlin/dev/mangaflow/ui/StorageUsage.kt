package dev.mangaflow.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.mangaflow.storage.StoredCacheItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext

internal data class StorageReading(val bytes: Long? = null, val loading: Boolean = true) {
    val label: String get() = bytes?.let(::storageBytes) ?: if (loading) "统计中" else "读取失败"
}

/** A slow disk or an unavailable library cannot delay the other owners' figures. */
@Composable
internal fun storageReading(
    active: Boolean,
    revision: Int,
    owner: Any,
    change: Any? = null,
    read: suspend () -> Long?,
): StorageReading {
    var reading by remember(owner) { mutableStateOf(StorageReading()) }
    LaunchedEffect(active, revision, owner, change) {
        if (!active) return@LaunchedEffect
        reading = StorageReading()
        val bytes = try {
            withContext(Dispatchers.IO) { read() }?.takeIf { it >= 0L }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            null
        }
        reading = StorageReading(bytes, loading = false)
    }
    return reading
}

/** Selection refers to a sampled generation. Replacements with the same path need a new tap. */
internal class StorageSelection private constructor(private val entries: Map<String, StoredCacheItem>) {
    val size get() = entries.size
    val active get() = entries.isNotEmpty()

    fun includes(item: StoredCacheItem): Boolean = !item.protected && entries[item.resource.id] == item

    fun covers(rows: List<StoredCacheItem>): Boolean {
        if (!active) return false
        var any = false
        for (item in rows) {
            if (item.protected) continue
            if (!includes(item)) return false
            any = true
        }
        return any
    }

    fun toggle(rows: List<StoredCacheItem>): StorageSelection {
        val remove = covers(rows)
        val changed = entries.toMutableMap()
        for (item in rows) {
            if (item.protected) continue
            if (remove) changed.remove(item.resource.id) else changed[item.resource.id] = item
        }
        return StorageSelection(changed)
    }

    fun without(reviewed: List<StoredCacheItem>): StorageSelection {
        if (!active) return this
        val remaining = entries.toMutableMap()
        for (item in reviewed) if (includes(item)) remaining.remove(item.resource.id)
        return StorageSelection(remaining)
    }

    companion object {
        val Empty = StorageSelection(emptyMap())
    }
}

internal class StorageReviewScope(rows: List<StoredCacheItem>, selection: StorageSelection) {
    // A selection outside the visible work never turns into permission to clear this entire page.
    val chosen = if (selection.active) rows.filter(selection::includes) else rows
    val reclaimable = chosen.filterNot { it.protected }
    val bytes = chosen.sumOf { it.bytes }
    val reclaimableBytes = reclaimable.sumOf { it.bytes }
    val excluded = if (selection.active) selection.size - chosen.size else 0
}

/** Only measured owners participate. A missing reading is labelled at the top and on its row. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun StorageUsageBar(occupied: Long, reclaimable: Long, independent: Long, overview: Boolean) {
    if (occupied <= 0L) return
    val colors = MaterialTheme.colorScheme
    val free = reclaimable.coerceIn(0L, occupied)
    val offline = if (overview) independent.coerceIn(0L, occupied - free) else 0L
    val other = occupied - free - offline
    val passive = colors.onSurface.copy(alpha = .26f)
    @Composable
    fun Legend(ink: Color, label: String) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            Spacer(Modifier.size(7.dp).background(ink, CircleShape))
            Text(label, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
        }
    }
    Row(Modifier.fillMaxWidth().padding(top = 10.dp).height(7.dp).clip(CircleShape)) {
        if (free > 0L) Spacer(Modifier.weight(free.toFloat()).fillMaxHeight().background(colors.primary))
        if (other > 0L) Spacer(Modifier.weight(other.toFloat()).fillMaxHeight().background(passive))
        if (offline > 0L) Spacer(Modifier.weight(offline.toFloat()).fillMaxHeight().background(colors.tertiary))
    }
    if (overview) {
        FlowRow(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)) {
            if (free > 0L) Legend(colors.primary, "可清理")
            if (other > 0L) Legend(passive, "保留 ${storageBytes(other)}")
            if (offline > 0L) Legend(colors.tertiary, "独立保存 ${storageBytes(offline)}")
        }
    }
}
