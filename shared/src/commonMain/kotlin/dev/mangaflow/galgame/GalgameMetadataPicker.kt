package dev.mangaflow.galgame

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.platform.PlatformNotices

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GalMetadataPicker(gameId: String, title: String, onSelect: (GalOnlineGame) -> Unit) {
    val context = LocalMangaContext.current
    val openWebsite = LocalGalWebsiteOpener.current
    var open by remember(gameId) { mutableStateOf(false) }
    var query by remember(gameId) { mutableStateOf(title) }
    var source by remember(gameId) { mutableStateOf(GalSource.BANGUMI) }
    var attempt by remember(gameId) { mutableStateOf(0) }
    var submitted by remember(gameId) { mutableStateOf("") }
    var result by remember(gameId) { mutableStateOf<GalSourceResults?>(null) }

    LaunchedEffect(open, source, attempt, submitted) {
        if (!open || submitted.isBlank()) return@LaunchedEffect
        result = browseGalSource(context, source, submitted)
    }

    MotionTextButton(onClick = { open = !open; if (open && submitted.isEmpty()) query = title }) {
        Text(if (open) "收起资料搜索" else "搜索并关联作品资料")
    }
    if (!open) return
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (option in GalSource.entries.filter { it.kind == GalSourceKind.METADATA }) {
            if (option == source) MotionButton(onClick = { if (query.isNotBlank()) { result = null; submitted = query.trim(); attempt++ } }) {
                Text(option.title)
            } else MotionTextButton(onClick = { result = null; submitted = query.trim(); source = option }) { Text(option.title) }
        }
    }
    OutlinedTextField(query, { query = it.take(160) }, label = { Text("作品名或别名") },
        singleLine = true, modifier = Modifier.fillMaxWidth())
    MotionTextButton(onClick = { result = null; submitted = query.trim(); attempt++ }, enabled = query.isNotBlank()) { Text("搜索") }
    when {
        submitted.isBlank() -> Unit
        result == null -> Text("正在读取${source.title}…")
        result?.error != null -> Text(result?.error.orEmpty(), color = MaterialTheme.colorScheme.error)
        result?.games.isNullOrEmpty() -> Text("没有找到匹配条目。")
    }
    for (candidate in result?.games.orEmpty().take(12)) {
        HorizontalDivider()
        Text(candidate.title, style = MaterialTheme.typography.titleSmall)
        val facts = listOfNotNull(candidate.aliases.firstOrNull(), candidate.released, candidate.info.developer)
        if (facts.isNotEmpty()) Text(facts.joinToString(" · "), style = MaterialTheme.typography.bodySmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MotionButton(onClick = { onSelect(candidate); open = false }) { Text("使用这部作品的资料") }
            MotionTextButton(onClick = {
                val url = galProviderPage(candidate.source, candidate.pageUrl)
                if (url != null && !openWebsite(url, candidate.title)) PlatformNotices.show("无法打开作品原页。")
            }) { Text("核对原条目") }
        }
    }
}
