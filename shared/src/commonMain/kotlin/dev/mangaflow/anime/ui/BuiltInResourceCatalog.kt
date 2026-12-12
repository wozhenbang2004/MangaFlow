package dev.mangaflow.anime.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.mangaflow.anime.cloud.DefaultResourceDocument
import dev.mangaflow.anime.cloud.DocumentIndex

/** Read the app-supplied source in the background while search results stream in. */
@Composable
internal fun BuiltInResourceCatalog(index: DocumentIndex) {
    val request by index.builtInRead.collectAsStateWithLifecycle()
    val current = request ?: return
    key(current) {
        DisposableEffect(current) { onDispose { current.close() } }
        Box(Modifier.size(0.dp).clipToBounds().clearAndSetSemantics {}) {
            DocumentReader(DefaultResourceDocument, reload = 0, scan = 0, visible = false,
                modifier = Modifier.requiredSize(860.dp, 900.dp),
                onLink = {}, onSnapshot = current::accept, onStatus = { _, error -> error?.let(current::report) },
                automatic = true, onFinished = current::finish)
        }
    }
}
