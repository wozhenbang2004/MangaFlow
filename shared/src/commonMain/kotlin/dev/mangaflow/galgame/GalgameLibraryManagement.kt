package dev.mangaflow.galgame

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.mangaflow.ui.ActionMenuEntry
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.platform.formatUiDate
import dev.mangaflow.ui.platform.minusDays
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate

private enum class GalManagementList(val title: String) {
    LOCAL("本机入口"), SETUP("待配置入口"), UNLINKED("未关联本机"), EDITIONS("同作多版本"), SAVES("未关联存档目录"),
    ATTENTION("待处理"), WEEK("近 7 天游玩"),
}

private class ManagedGame(val game: GalGame, val week: Long, val runner: GalRunner) {
    val local = game.folderUri != null || game.androidPackageName != null || game.pspDocumentUri != null
    val needsSetup = local && (runner == GalRunner.AUTO || game.needsRunnerSetup(runner))
}

private class GalManagementIndex(games: List<GalGame>, visible: Set<String>, val dates: List<LocalDate>) {
    val daily = LongArray(dates.size)
    var total = 0L
        private set

    // Never assign an imported total, a manual edit or a launch request to a calendar day.
    private val keys = dates.map { it.toString() }
    val rows = games.map { game ->
        var week = 0L
        if (game.id in visible) for (i in keys.indices) {
            val elapsed = game.playDays[keys[i]] ?: continue
            daily[i] += elapsed.coerceAtMost(Long.MAX_VALUE - daily[i])
            week += elapsed.coerceAtMost(Long.MAX_VALUE - week)
        }
        total += week.coerceAtMost(Long.MAX_VALUE - total)
        ManagedGame(game, week, resolveGalRunner(game))
    }
    val local = rows.filter { it.local }
    val unlinked = rows.filterNot { it.local }
    val setup = local.filter { it.needsSetup }
    val noFolder = local.filter { it.game.folderUri != null && it.game.saveFolderUri == null }
    val played = rows.filter { it.week > 0L }.sortedByDescending { it.week }

    // Group for display only. Never use title similarity to share launch settings or saves.
    val editionLabels = mutableMapOf<String, String>()
    val editions = buildList<ManagedGame> {
        val links = GalWorkLinks()
        val identified = local.filter { it.game.vndbId != null || it.game.bangumiId != null }
        for (row in identified) links.observe(row.game.vndbId, row.game.bangumiId)
        val groups = identified.groupBy { links.key(it.game.vndbId, it.game.bangumiId) ?: "vndb:${it.game.vndbId}" }
        for (group in groups.values) {
            if (group.size < 2) continue
            group.forEachIndexed { index, row ->
                editionLabels[row.game.id] = "同作版本 ${index + 1}/${group.size}"
                add(row)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GalLibraryManagement(
    library: GalGameLibrary, results: List<GalGame>, statsRows: List<GalGame>, enabled: Boolean,
    onStats: () -> Unit, onManage: (GalGame, Boolean) -> Unit,
) {
    if (!library.loaded || library.unreadable || results.isEmpty()) {
        Text(when {
            !library.loaded -> "正在读取游戏库…"
            library.unreadable -> "暂时无法读取游戏库，已有记录已保留。"
            else -> "当前没有作品，可切换筛选条件或从备份导入。"
        }, style = MaterialTheme.typography.bodyMedium)
        return
    }
    val today = rememberGalStatsDay()
    var chosen by remember { mutableStateOf<GalManagementList?>(null) }
    var day by remember(today) { mutableStateOf<LocalDate?>(null) }
    var page by remember(chosen, day) { mutableStateOf(0) }
    // Replace the holder on any scope change so previously visible private rows disappear immediately.
    var index by remember(results, statsRows, today) { mutableStateOf<GalManagementIndex?>(null) }
    LaunchedEffect(results, statsRows, today) {
        index = withContext(Dispatchers.Default) {
            GalManagementIndex(results, statsRows.mapTo(mutableSetOf(), GalGame::id),
                (6L downTo 0L).map { today.minusDays(it) })
        }
    }
    val list = index ?: return
    val failures = library.autoSnapshotFailures
    val unsaved = library.failedPlaytimes
    val pending = library.pendingHostWrites
    val attention = remember(list, failures, unsaved, pending, library.activeSessions) {
        list.rows.filter {
            val last = library.recentSettlement(it.game)
            it.game.id in failures || it.game.id in unsaved || it.game.id in pending ||
                last?.nonZeroExit != null || last?.interrupted == true
        }
    }
    val choices = linkedMapOf(
        GalManagementList.LOCAL to list.local,
        GalManagementList.SETUP to list.setup,
        GalManagementList.UNLINKED to list.unlinked,
        GalManagementList.EDITIONS to list.editions,
    )
    if (galSaveBackupsAvailable) choices[GalManagementList.SAVES] = list.noFolder
    choices[GalManagementList.ATTENTION] = attention
    choices[GalManagementList.WEEK] = list.played
    val section = chosen ?: when {
        attention.isNotEmpty() -> GalManagementList.ATTENTION
        list.local.isEmpty() -> GalManagementList.UNLINKED
        else -> GalManagementList.LOCAL
    }
    val selected = day?.takeIf { (list.daily.getOrNull(list.dates.indexOf(it)) ?: 0L) > 0L }
    val shown = if (selected == null) choices.getValue(section) else remember(list, selected) {
        list.played.filter { (it.game.playDays[selected.toString()] ?: 0L) > 0L }
            .sortedByDescending { it.game.playDays[selected.toString()] }
    }
    val colors = MaterialTheme.colorScheme
    if (statsRows.isNotEmpty()) Column(Modifier.fillMaxWidth().background(colors.surfaceContainerLow, RoundedCornerShape(14.dp))
        .padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        val duration = selected?.let { list.daily.getOrNull(list.dates.indexOf(it)) } ?: list.total
        val title = selected?.let { formatUiDate(it, "M 月 d 日") } ?: "近 7 天"
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
            itemVerticalAlignment = Alignment.CenterVertically) {
            Text("$title · ${galTrackedTime(duration)}", style = MaterialTheme.typography.titleMedium)
            MotionTextButton(onStats, enabled = enabled, contentPadding = PaddingValues(horizontal = 6.dp)) {
                Text("年度统计")
                Icon(Icons.Outlined.ChevronRight, null, Modifier.size(18.dp))
            }
        }
        if (list.total > 0L) {
            val longest = list.daily.maxOrNull()?.coerceAtLeast(1L)?.toFloat() ?: 1f
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                list.dates.forEachIndexed { i, date ->
                    val active = selected == date
                    val elapsed = list.daily[i]
                    MotionTextButton(onClick = {
                        day = if (active) null else date
                        chosen = GalManagementList.WEEK
                    }, modifier = Modifier.weight(1f).semantics {
                        contentDescription = "${formatUiDate(date, "M 月 d 日")}，${galTrackedTime(elapsed)}"
                        this.selected = active
                    }, enabled = enabled && elapsed > 0L, contentPadding = PaddingValues(0.dp),
                        shape = RoundedCornerShape(6.dp)) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(Modifier.height(32.dp), contentAlignment = Alignment.BottomCenter) {
                                val bar = if (elapsed == 0L) 1.dp else (4f + 28f * elapsed.toFloat() / longest).dp
                                Spacer(Modifier.width(14.dp).height(bar).background(
                                    if (active) colors.primary else if (elapsed > 0) colors.primary.copy(alpha = .48f)
                                    else colors.outlineVariant, RoundedCornerShape(3.dp)))
                            }
                            Text(if (date == today) "今" else date.dayOfMonth.toString(),
                                color = if (active) colors.primary else colors.onSurfaceVariant,
                                style = MaterialTheme.typography.labelSmall, maxLines = 1)
                        }
                    }
                }
            }
        }
        Text("仅统计当前可见版本的本机按日记录。补记和导入时长只计入累计。",
            style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
    }
    fun caption(option: GalManagementList) = "${option.title} · ${choices.getValue(option).size}"
    GalChoiceMenu(if (selected == null) caption(section) else "${formatUiDate(selected, "M/d")} 游玩 · ${shown.size}",
        enabled = enabled) {
        for (option in choices.keys) add(ActionMenuEntry(caption(option), selected = selected == null && option == section) {
            day = null
            chosen = option
        })
    }
    val hint = when (section) {
        GalManagementList.LOCAL -> "按登记的运行方式列出。可检查本页入口，点选对应版本修复。"
        GalManagementList.SETUP -> "尚未选定入口，或已选运行器与当前配置不符。"
        GalManagementList.UNLINKED -> "包括网页游戏和未关联本机文件的记录。可在作品详情中编辑。"
        GalManagementList.EDITIONS -> "按当前列表中无冲突的 VNDB 或 Bangumi 标识归组，每个版本独立管理入口与记录。"
        GalManagementList.SAVES -> "仅列出目录版游戏。请在对应版本中选择专用存档目录。"
        GalManagementList.ATTENTION -> "打开对应版本，核对上次退出、自动备份和游玩记录。"
        GalManagementList.WEEK -> "按本机记录的游玩时长排序。"
    }
    Text(if (shown.isEmpty()) "当前范围没有匹配记录。" else hint,
        style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
    val last = ((shown.size - 1) / 5).coerceAtLeast(0)
    val current = page.coerceIn(0, last)
    val rows = shown.subList(current * 5, minOf(shown.size, current * 5 + 5))
    val checks = GalEntryCheckButton(library, rows.filter { it.local }.map { it.game }, enabled, page = true)
    for (row in rows) key(row.game.id) {
        val game = row.game
        val issue = when (game.id) {
            in failures -> "自动备份失败"
            in unsaved -> "时长待保存"
            in pending -> "会话待写入"
            else -> library.recentSettlement(game)?.let { last ->
                if (last.interrupted) "上次会话中断" else last.nonZeroExit?.let { "退出码 ${it.galExitLabel()}" }
            }
        }
        val detail = listOfNotNull(
            "已隐藏".takeIf { game.hidden },
            if (section == GalManagementList.EDITIONS) list.editionLabels[game.id] else null,
            if (section == GalManagementList.EDITIONS) game.onlineSource?.title else null,
            game.engine.takeUnless { it == GalEngine.UNKNOWN }?.title,
            if (row.needsSetup) "待配置" else row.runner.takeUnless { it == GalRunner.AUTO }?.title,
            game.androidVersionCode?.let { "版本号 $it" } ?: game.executable?.substringAfterLast('/'),
            if (section == GalManagementList.WEEK) galTrackedTime(selected?.let { game.playDays[it.toString()] } ?: row.week)
            else if (game.autoSnapshotOnExit) "已开启自动备份" else if (game.saveFolderUri != null) "已关联存档" else null,
        ).joinToString(" · ")
        MotionTextButton(onClick = { onManage(game, section == GalManagementList.WEEK) }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
            enabled = enabled, shape = RoundedCornerShape(10.dp), contentPadding = PaddingValues(6.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(game.title, color = colors.onSurface, style = MaterialTheme.typography.titleSmall,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (issue != null) Text(issue, color = colors.error, style = MaterialTheme.typography.labelMedium)
                if (detail.isNotBlank()) Text(detail, color = colors.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                GalEntryCheckResult(checks, game)
            }
            Icon(Icons.Outlined.ChevronRight, "查看此版本", Modifier.size(18.dp))
        }
    }
    if (last > 0) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically) {
        MotionTextButton(onClick = { page = current - 1 }, enabled = current > 0) { Text("上一页") }
        Text("${current + 1} / ${last + 1}", style = MaterialTheme.typography.labelMedium)
        MotionTextButton(onClick = { page = current + 1 }, enabled = current < last) { Text("下一页") }
    }
}
