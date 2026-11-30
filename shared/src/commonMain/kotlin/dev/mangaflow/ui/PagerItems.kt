package dev.mangaflow.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState

/** A retained Pager can ask for keys from its previous layout while a new list is being applied. */
internal class PagerItems<T : Any>(
    private val currentItems: State<List<T>>,
    private val keyOf: (T) -> String,
) {
    val pageCount: () -> Int = { currentItems.value.size }

    // Real keys are strings. Each obsolete index gets a distinct, Android-saveable key.
    val pageKey: (Int) -> Any = { index -> currentItems.value.getOrNull(index)?.let(keyOf) ?: index }

    // Captured artwork, actions and reader spreads belong to the item from this composition.
    fun itemAt(index: Int, renderedItems: List<T>): T? =
        renderedItems.getOrNull(index)?.takeIf { it == currentItems.value.getOrNull(index) }
}

@Composable
internal fun <T : Any> rememberPagerItems(items: List<T>, keyOf: (T) -> String): PagerItems<T> {
    val currentItems = rememberUpdatedState(items)
    return remember(keyOf) { PagerItems(currentItems, keyOf) }
}
