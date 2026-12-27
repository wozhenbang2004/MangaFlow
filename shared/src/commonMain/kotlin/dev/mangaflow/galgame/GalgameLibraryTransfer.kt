package dev.mangaflow.galgame

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import dev.mangaflow.ui.ActionMenuEntry
import dev.mangaflow.ui.MangaFormField
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.MotionCheckOption
import dev.mangaflow.ui.motion.MotionTextButton

internal class GalLibraryFile(val format: String, val games: List<GalGame>)

internal enum class GalImportKind(val label: String) {
    NEW("新增"), REVIEW("疑似同作，勾选后单独建档"), EXISTING("已在库中，保留本机记录"),
    CONFLICT("文件内同一标识有多条不同记录，已跳过"),
}

internal class GalLibraryRow(val game: GalGame, val kind: GalImportKind, val hidden: Boolean, val copies: Int) {
    val selectable get() = kind == GalImportKind.NEW || kind == GalImportKind.REVIEW
}

private class GalLibraryHints {
    private val seen = mutableMapOf<String, Int>()

    private fun keys(game: GalGame) = listOfNotNull(
        "title:" + game.title.trim().lowercase(), game.vndbId?.let { "v:$it" }, game.bangumiId?.let { "b:$it" },
        game.onlinePage?.let { "p:$it" }, game.catalogReference?.page?.takeIf { it != game.onlinePage }?.let { "p:$it" },
    )

    fun add(game: GalGame) {
        if (!game.hidden) for (key in keys(game)) seen[key] = (seen[key] ?: 0) + 1
    }

    fun hasOther(game: GalGame) = keys(game).any { (seen[it] ?: 0) > (if (game.hidden) 0 else 1) }
}

/** Only exact record IDs block an import. Metadata links and titles can describe multiple editions. */
internal class GalLibraryPreview(val file: GalLibraryFile, local: List<GalGame>) {
    val rows: List<GalLibraryRow>
    val byId: Map<String, GalLibraryRow>
    val skipped: Int
    val initial: Set<String>

    init {
        val existing = local.associateBy(GalGame::id)
        val grouped = file.games.groupBy(GalGame::id)
        val hints = GalLibraryHints()
        local.forEach(hints::add)
        for ((id, copies) in grouped) if (existing[id]?.hidden != true && copies.none { it.hidden }) hints.add(copies.first())
        rows = grouped.values.map { copies ->
            val game = copies.first()
            val prior = existing[game.id]
            val kind = when {
                copies.any { it != game } -> GalImportKind.CONFLICT
                prior != null -> GalImportKind.EXISTING
                hints.hasOther(game) -> GalImportKind.REVIEW
                else -> GalImportKind.NEW
            }
            GalLibraryRow(game, kind, prior?.hidden == true || copies.any { it.hidden }, copies.size)
        }
        byId = rows.associateBy { it.game.id }
        skipped = file.games.size - rows.count { it.selectable }
        initial = rows.filter { !it.hidden && it.kind == GalImportKind.NEW }.mapTo(linkedSetOf()) { it.game.id }
    }

    fun selectedGames(current: List<GalGame>, ids: Set<String>, hidden: Boolean, notes: Boolean): List<GalGame> {
        require(ids.isNotEmpty())
        val fresh = GalLibraryPreview(file, current)
        return ids.map { id ->
            val row = byId[id]
            if (row == null || !row.selectable || row.hidden && !hidden || fresh.byId[id]?.kind != row.kind)
                throw GalLibraryConflict("选中的记录已有变化，请刷新预览并重新核对。")
            if (notes) row.game else row.game.copy(notes = "")
        }
    }
}

private enum class ImportView(val title: String) {
    ALL("全部条目"), NEW("可直接新增"), REVIEW("疑似同作"), SKIP("已跳过"), PICKED("已勾选"),
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GalLibraryImportReview(
    preview: GalLibraryPreview, enabled: Boolean, onBack: () -> Unit, onRefresh: () -> Unit,
    onConfirm: (Set<String>, Boolean, Boolean) -> Unit,
) = key(preview) {
    var selected by remember { mutableStateOf(preview.initial) }
    var hidden by remember { mutableStateOf(false) }
    var notes by remember(selected) { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var view by remember { mutableStateOf(ImportView.ALL) }
    var page by remember(view, query, hidden) { mutableStateOf(0) }
    val hiddenCount = remember { preview.rows.count { it.hidden } }
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    fun conceal() {
        hidden = false
        notes = false
        query = ""
        selected = selected.filterTo(linkedSetOf()) { preview.byId[it]?.hidden == false }
    }
    LaunchedEffect(lifecycle) {
        if (!lifecycle.isAtLeast(Lifecycle.State.STARTED)) conceal()
    }
    val visible = remember(hidden, view, query, if (view == ImportView.PICKED) selected else null) {
        val term = query.trim()
        preview.rows.filter { row ->
            (hidden || !row.hidden) && (term.isEmpty() || row.game.title.contains(term, true)) && when (view) {
                ImportView.ALL -> true
                ImportView.NEW -> row.kind == GalImportKind.NEW
                ImportView.REVIEW -> row.kind == GalImportKind.REVIEW
                ImportView.SKIP -> !row.selectable
                ImportView.PICKED -> row.game.id in selected
            }
        }
    }
    val colors = MaterialTheme.colorScheme
    val small = MaterialTheme.typography.bodySmall
    Text("${preview.file.format} · 共 ${preview.file.games.size} 条", style = MaterialTheme.typography.titleMedium)
    Text("已跳过 ${preview.skipped} 条已有、重复或冲突记录。仅添加勾选项，保留本机游戏、进度和存档。疑似同作需逐条勾选。",
        style = small, color = colors.onSurfaceVariant)
    if (hiddenCount > 0) MotionCheckOption("显示隐藏条目 · $hiddenCount", hidden, enabled) {
        if (it) hidden = true else conceal()
    }
    MangaFormField(query, { query = it.take(160) }, label = { Text("筛选文件中的作品名") },
        enabled = enabled, modifier = Modifier.fillMaxWidth(), singleLine = true)
    GalChoiceMenu("${view.title} · ${visible.size}", enabled) {
        for (option in ImportView.entries) add(ActionMenuEntry(option.title, selected = view == option) { view = option })
    }
    val last = ((visible.size - 1) / 5).coerceAtLeast(0)
    val current = page.coerceIn(0, last)
    for (row in visible.subList(current * 5, minOf(visible.size, current * 5 + 5))) key(row.game.id) {
        val game = row.game
        Column(Modifier.fillMaxWidth()) {
            MotionCheckOption(game.title, game.id in selected, enabled && row.selectable) {
                selected = if (it) selected + game.id else selected - game.id
            }
            val details = listOfNotNull(row.kind.label, "文件内共 ${row.copies} 条".takeIf { row.copies > 1 },
                "隐藏".takeIf { row.hidden },
                game.vndbId, game.bangumiId?.let { "Bangumi $it" },
                game.playStatus.takeUnless { it == GalPlayStatus.UNMARKED }?.title,
                galTrackedTime(game.playtimeMillis).takeIf { game.playtimeMillis > 0 },
                "含备注".takeIf { game.notes.isNotBlank() })
            Text(details.joinToString(" · "), style = small,
                color = if (row.kind == GalImportKind.REVIEW) colors.primary else colors.onSurfaceVariant)
        }
    }
    if (visible.isEmpty()) Text("当前范围没有条目。", style = small)
    if (last > 0) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        MotionTextButton(onClick = { page = current - 1 }, enabled = enabled && current > 0) { Text("上一页") }
        MotionTextButton(onClick = { page = current + 1 }, enabled = enabled && current < last) { Text("下一页") }
        Text("第 ${current + 1} / ${last + 1} 页", style = small)
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        MotionTextButton(onClick = {
            selected = visible.filter { it.kind == GalImportKind.NEW && !it.hidden }.mapTo(linkedSetOf()) { it.game.id }
        }, enabled = enabled && visible.any { it.kind == GalImportKind.NEW && !it.hidden }) { Text("仅选筛选中的新增项") }
        MotionTextButton(onClick = { selected = emptySet() }, enabled = enabled && selected.isNotEmpty()) { Text("清空勾选") }
        MotionTextButton(onClick = onRefresh, enabled = enabled) { Text("重新比对并重置") }
    }
    val chosen = remember(selected) { selected.mapNotNull(preview.byId::get) }
    val notesCount = remember(chosen) { chosen.count { it.game.notes.isNotBlank() } }
    val hiddenChosen = remember(chosen) { chosen.count { it.hidden } }
    if (notesCount > 0) MotionCheckOption("一并导入所选备注 · $notesCount", notes, enabled) { notes = it }
    val outside = remember(visible, selected) { chosen.size - visible.count { it.game.id in selected } }
    var includeOutside by remember(selected, visible) { mutableStateOf(false) }
    if (outside > 0) {
        MotionCheckOption("保留筛选结果外已勾选的 $outside 条", includeOutside, enabled) { includeOutside = it }
        MotionTextButton(onClick = {
            selected = visible.mapNotNullTo(linkedSetOf()) { it.game.id.takeIf(selected::contains) }
        }, enabled = enabled) { Text("取消范围外勾选") }
    }
    Text("已选 ${chosen.size} 条 · 隐藏 $hiddenChosen · 备注 ${if (notes) notesCount else 0}", style = MaterialTheme.typography.labelLarge)
    val confirmed = selected
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        MotionButton(onClick = {
            if (selected == confirmed && (outside == 0 || includeOutside)) onConfirm(confirmed, hidden, notes && notesCount > 0)
        }, enabled = enabled && selected.isNotEmpty() && (outside == 0 || includeOutside)) { Text("确认新增 ${chosen.size} 条") }
        MotionTextButton(onClick = onBack, enabled = enabled) { Text("取消导入") }
    }
}
