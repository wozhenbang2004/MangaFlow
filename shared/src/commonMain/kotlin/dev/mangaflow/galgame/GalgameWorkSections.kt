@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package dev.mangaflow.galgame

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Spacer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import dev.mangaflow.anime.sources.animeMediaUrl
import dev.mangaflow.ui.ManagementResultFilter
import dev.mangaflow.ui.MediaCoverRetry
import dev.mangaflow.ui.MediaDetailName
import dev.mangaflow.ui.MediaDetailSheet
import dev.mangaflow.ui.MediaCoverSection
import dev.mangaflow.ui.MediaDetailSynopsis
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.platform.PlatformNotices

internal val LocalGalProfileLinkHandler = staticCompositionLocalOf<((String) -> Boolean)?> { null }

/** Projection for the compact overview and the full profile. No gallery or related images here. */
internal class GalProfileSummary(game: GalOnlineGame) {
    private val profile = game.profile
    val descriptions = profile.descriptions.filter { it.text.isNotBlank() }.distinct().ifEmpty {
        listOfNotNull(game.synopsis.takeIf(String::isNotBlank)?.let { GalWorkDescription(it, source = game.source.title) })
    }.sortedBy { it.machine }
    val descriptionLabels = descriptions.map(GalWorkDescription::provenance).let { labels ->
        val counts = labels.groupingBy { it }.eachCount()
        labels.mapIndexed { index, label ->
            when {
                label.isBlank() -> "简介 ${index + 1}"
                counts[label] == 1 -> label
                else -> "${index + 1} · $label"
            }
        }
    }
    val titles = (profile.titles + game.aliases.map { GalWorkTitle(it) })
        .filter { it.name.isNotBlank() && !it.name.trim().equals(game.title.trim(), ignoreCase = true) }
        .distinctBy { it.name.trim().lowercase() }
    private val device = currentGalDownloadPlatform
    val links = profile.links.filter(GalWorkLink::visibleOnGalDevice)
    val facts = buildList<GalWorkFact> {
        addAll(profile.facts.mapNotNull { fact ->
            when {
                fact.label.isBlank() || fact.value.isBlank() -> null
                fact.label in setOf("平台", "发行平台", "资源平台", "支持平台") ->
                    device?.takeIf { it in galDeclaredPlatforms(listOf(fact.value)) }?.let { fact.copy(value = it.title) }
                fact.label in setOf("引擎", "游戏引擎", "运行环境") -> null
                else -> fact
            }
        }.distinct())
        game.released?.takeIf(String::isNotBlank)?.takeIf { release -> none { it.value == release } }
            ?.let { add(GalWorkFact("发行日期", it)) }
        game.info.developer?.takeIf(String::isNotBlank)?.takeIf { developer ->
            none { it.value == developer } && profile.companies.none { it.name == developer }
        }?.let { add(GalWorkFact("开发", it)) }
    }
    val tags = profile.tags.filter { it.name.isNotBlank() }.ifEmpty { game.info.tags.filter(String::isNotBlank).map { GalWorkTag(it) } }
    val warnings = profile.warnings.filter(String::isNotBlank).distinct()
}

@Composable
internal fun GalProfileSynopsis(
    owner: String, synopsis: GalWorkDescription?, summary: GalProfileSummary, profileVisible: Boolean,
    active: Boolean, onProfile: () -> Unit,
) {
    // Limit the fallback to ordinary release data. Other provider fields stay in
    // the full profile until the user chooses to open it.
    val excerpt = remember(synopsis, summary) {
        synopsis?.text ?: summary.facts.firstOrNull {
            it.label in setOf("平台", "发行平台", "资源平台", "支持平台", "语言", "年龄分级")
        }?.let { "${it.label} · ${it.value}" }
            ?: summary.titles.firstOrNull()?.let { "其他标题 · ${it.name}" }
            ?: summary.facts.takeIf { it.isNotEmpty() }?.let { "查看作品资料 · ${it.size} 项" }
    } ?: return
    val alternatives = summary.descriptions.size
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (synopsis != null && (synopsis.machine || alternatives > 1)) {
            GalProfileNote(listOfNotNull(synopsis.provenance().takeIf(String::isNotBlank),
                "可选择 $alternatives 份简介".takeIf { alternatives > 1 }).joinToString(" · "))
        }
        GalProfileTarget(owner, profileVisible, active, onProfile) { frame, open ->
            MediaDetailSynopsis(excerpt, modifier = frame, lines = if (LocalGalCompactDetail.current) 2 else 3,
                enabled = active, onOpen = open)
        }
    }
}

@Composable
internal fun GalProfileOverview(workId: String, summary: GalProfileSummary) {
    if (summary.tags.isNotEmpty()) GalProfileGroup("标签") { GalProfileTags(workId, summary.tags) }
    if (summary.warnings.isNotEmpty()) GalProfileGroup("补充资料") {
        summary.warnings.forEach { warning -> Text(warning, style = MaterialTheme.typography.bodyMedium) }
    }
    if (summary.links.isNotEmpty()) GalProfileGroup("相关链接") { GalProfileLinkList(summary.links) }
}

@Composable
internal fun GalProfileDataSheet(
    work: GalOnlineGame, summary: GalProfileSummary, selected: GalWorkDescription?,
    onSelect: (GalWorkDescription) -> Unit, art: GalDetailArt?, picture: GalCoverState, onDismiss: () -> Unit,
) {
    val cover: (@Composable (Modifier) -> Unit)? = if (art == null) null else ({ frame ->
        art.Draw(frame.clip(RoundedCornerShape(9.dp)), ContentScale.Fit, "作品封面")
    })
    val retry: (@Composable (() -> Unit) -> Unit)? = if (picture.canRetry) ({ _ ->
        MediaCoverRetry(title = work.title, onRetry = picture::retry)
    }) else null
    MediaDetailSheet(work.title, selected?.text.orEmpty(), onDismiss, byline = work.source.title,
        section = MediaCoverSection.GALGAME, pigment = art?.pigment, landscape = art?.wide == true,
        cover = cover, headerAction = retry, identityExtra = {
            val byline = listOfNotNull(work.info.developer, work.released).filter(String::isNotBlank).distinct()
                .filterNot { value -> summary.facts.any { it.value == value } }
            if (byline.isNotEmpty()) GalProfileNote(byline.joinToString(" · "))
            if (summary.descriptions.size > 1) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    summary.descriptions.forEachIndexed { index, description ->
                        ManagementResultFilter(summary.descriptionLabels[index],
                            selected = description == selected, enabled = true) { onSelect(description) }
                    }
                }
            } else selected?.provenance()?.takeIf { it.isNotEmpty() && it != work.source.title }?.let { GalProfileNote(it) }
        }) {
        if (summary.facts.isNotEmpty()) GalProfileGroup("作品信息") {
            summary.facts.forEach { fact ->
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    GalProfileNote(fact.label)
                    Text(fact.value, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        if (summary.titles.isNotEmpty()) GalProfileGroup("其他标题") {
            val groups = remember(summary.titles) { summary.titles.groupBy { it.language?.let(::galLanguageLabel) ?: "其他" } }
            groups.forEach { (language, values) ->
                GalProfileNote(language)
                values.forEach { title ->
                    MediaDetailName(title.name)
                    title.role?.takeIf(String::isNotBlank)?.let { GalProfileNote(it) }
                }
            }
        }
    }
}

private fun GalWorkDescription.provenance(): String = listOfNotNull(
    language?.let(::galLanguageLabel)?.takeIf(String::isNotBlank), source?.takeIf(String::isNotBlank),
    "机器翻译".takeIf { machine },
).distinct().joinToString(" · ")

@Composable
private fun GalProfileTags(workId: String, tags: List<GalWorkTag>) {
    val (spoilers, ordinary) = remember(tags) {
        tags.distinct().partition { it.spoiler || galSpoilerLabel(it.spoilerLevel) != null }
    }
    var expanded by rememberSaveable(workId) { mutableStateOf(false) }
    var reveal by rememberSaveable(workId) { mutableStateOf(false) }
    GalProfileTagGroups(if (expanded) ordinary else ordinary.take(16))
    if (ordinary.size > 16 || spoilers.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (ordinary.size > 16) MotionTextButton(onClick = { expanded = !expanded }) {
            Text(if (expanded) "收起标签" else "展开全部 ${ordinary.size} 个标签")
        }
        if (spoilers.isNotEmpty()) MotionTextButton(onClick = { reveal = !reveal }) {
            Text(if (reveal) "隐藏剧透标签" else "显示 ${spoilers.size} 个剧透标签")
        }
    }
    if (reveal) GalProfileTagGroups(spoilers)
}

@Composable
private fun GalProfileTagGroups(tags: List<GalWorkTag>) {
    tags.groupBy { it.kind?.takeIf(String::isNotBlank) }.forEach { (kind, entries) ->
        if (kind != null) GalProfileNote(kind)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp),
            itemVerticalAlignment = Alignment.CenterVertically) {
            entries.forEach { tag ->
                val destination = sectionProfileUrl(tag.page)
                val label = galSpoilerLabel(tag.spoilerLevel)?.let { "${tag.name} · $it" } ?: tag.name
                if (destination != null) GalProfileLink(label, destination)
                else Text(label, Modifier.clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(horizontal = 10.dp, vertical = 5.dp),
                    style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

@Composable
internal fun GalProfilePeople(game: GalOnlineGame) {
    val profile = game.profile
    val companies = profile.companies.filter { it.name.isNotBlank() }.distinct()
    val credits = profile.credits.ifEmpty {
        listOf(GalWorkCreditGroup("制作人员", game.info.credits.filter(String::isNotBlank).distinct().map { GalWorkCredit(it) }))
    }.filter { it.people.any { person -> person.name.isNotBlank() } }
    val (spoilers, cast) = remember(profile.characters) {
        profile.characters.filter { it.name.isNotBlank() }.distinctBy { it.id.ifBlank { it.name } }
            .partition { it.spoiler || galSpoilerLabel(it.spoilerLevel) != null }
    }
    var allCast by rememberSaveable(game.stageId) { mutableStateOf(false) }
    var revealCast by rememberSaveable(game.stageId) { mutableStateOf(false) }
    val hiddenNames = remember(spoilers, revealCast) {
        if (revealCast) emptySet() else spoilers.flatMap { listOfNotNull(it.name, it.original) }.mapTo(hashSetOf()) { it.trim().lowercase() }
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(if (LocalGalCompactDetail.current) 14.dp else 22.dp)) {
        if (companies.isNotEmpty()) GalProfileGroup("开发与发行") {
            companies.forEach { company ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    GalProfilePortrait(company.image, fit = true)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        GalProfileLink(company.name, company.page)
                        company.roles.distinct().filter(String::isNotBlank).joinToString(" · ")
                            .takeIf(String::isNotBlank)?.let { GalProfileNote(it) }
                    }
                }
            }
        }
        if (cast.isNotEmpty() || spoilers.isNotEmpty()) GalProfileGroup("角色与配音") {
            (if (allCast) cast else cast.take(8)).forEach { character -> key(character.id, character.name) {
                GalProfileCharacterRow(character, hiddenNames)
            } }
            if (cast.size > 8) MotionTextButton(onClick = { allCast = !allCast }) {
                Text(if (allCast) "收起角色" else "查看全部 ${cast.size} 位角色")
            }
            if (spoilers.isNotEmpty()) MotionTextButton(onClick = { revealCast = !revealCast }) {
                Text(if (revealCast) "隐藏剧透角色" else "显示 ${spoilers.size} 位剧透角色")
            }
            if (revealCast) spoilers.forEach { character -> key(character.id, character.name) {
                GalProfileCharacterRow(character, hiddenNames)
            } }
        }
        if (credits.isNotEmpty()) GalProfileGroup("制作人员") {
            credits.forEachIndexed { index, group ->
                val people = group.people.filter { it.name.isNotBlank() }.distinct()
                var showAll by rememberSaveable(game.stageId, index, group.role) { mutableStateOf(false) }
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    group.role.takeIf(String::isNotBlank)?.let { GalProfileNote(it) }
                    (if (showAll) people else people.take(10)).forEach { person -> GalProfileCreditRow(person, hiddenNames) }
                    if (people.size > 10) MotionTextButton(onClick = { showAll = !showAll }) {
                        Text(if (showAll) "收起名单" else "查看全部 ${people.size} 位${group.role}")
                    }
                }
            }
        }
        if (companies.isEmpty() && credits.isEmpty() && cast.isEmpty() && spoilers.isEmpty()) GalProfileNote("暂无角色或制作人员资料。")
    }
}

@Composable
private fun GalProfileCharacterRow(character: GalWorkCharacter, hiddenNames: Set<String>) {
    var showDescription by remember(character.id, character.description) { mutableStateOf(false) }
    val portrait = sectionProfileUrl(character.portrait) ?: sectionProfileUrl(character.figure)
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        GalProfilePortrait(portrait, fit = false)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            GalProfileLink(character.name, character.page, title = true)
            val labels = listOfNotNull(character.original?.takeUnless { it == character.name }, character.role,
                galSpoilerLabel(character.spoilerLevel))
                .distinct().filter(String::isNotBlank)
            if (labels.isNotEmpty()) GalProfileNote(labels.joinToString(" · "))
            character.voices.filter { it.name.isNotBlank() }.distinct().forEach { voice ->
                GalProfileCreditRow(voice, hiddenNames, lead = "配音")
            }
            val figure = sectionProfileUrl(character.figure)
            val description = character.description?.takeIf(String::isNotBlank)
            if (figure != null || description != null) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (figure != null) GalProfileLink("查看立绘", figure)
                if (description != null) MotionTextButton(onClick = { showDescription = !showDescription }) {
                    Text(if (showDescription) "收起角色简介" else "角色简介")
                }
            }
            if (showDescription && description != null) Text(description, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun GalProfileCreditRow(credit: GalWorkCredit, hiddenNames: Set<String>, lead: String? = null) {
    val name = if (lead != null) "$lead · ${credit.name}" else credit.name
    val voiced = credit.voiced.distinct().filter { it.isNotBlank() && it.trim().lowercase() !in hiddenNames }.joinToString("、")
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        GalProfileLink(name, credit.page)
        if (voiced.isNotBlank()) GalProfileNote("配音角色 $voiced")
    }
}

@Composable
internal fun GalProfileRelations(
    game: GalOnlineGame, lookup: GalGameLibrary.DiscoveryLookup, sources: List<GalSource>, active: Boolean,
    onWork: (GalOnlineGame) -> Unit,
) {
    val relations = remember(game, sources) {
        game.profile.relations.filter { row ->
            val target = row.target
            row.title.isNotBlank() && (target == null ||
                target.source in sources && target.stageId != game.stageId && target.validWorkPage())
        }.distinct()
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        if (game.profile.series.isNotEmpty()) GalProfileGroup("所属系列") { GalProfileLinkList(game.profile.series) }
        relations.groupBy { relation ->
            relation.relation.ifBlank { relation.types.filter(String::isNotBlank).distinct().joinToString(" · ") }
                .ifBlank { "关联作品" }
        }.forEach { (label, entries) ->
            GalProfileGroup(label) {
                entries.forEach { relation ->
                    val target = relation.target
                    if (target == null) {
                        Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            GalProfilePortrait(relation.cover, fit = false)
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                GalProfileLink(relation.title, relation.page, title = true)
                                relation.released?.takeIf(String::isNotBlank)?.let { GalProfileNote(it) }
                            }
                        }
                    } else key(target.stageId, target.pageUrl, relation.title) {
                        val versions = remember(target, sources, lookup) {
                            lookup.visibleEditions(listOf(target)).filter { it.sourcesAvailable(sources) }
                        }
                        val automatic = remember(target, versions, lookup) {
                            versions.singleOrNull()?.takeIf { lookup.automaticEdition(target, listOf(target), it) }
                        }
                        MotionTextButton(onClick = { onWork(target) }, enabled = active,
                            modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 7.dp)) {
                            GalProfilePortrait(relation.cover ?: target.cover, fit = false)
                            Column(Modifier.weight(1f).padding(horizontal = 10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(relation.title, style = MaterialTheme.typography.titleSmall)
                                val status = when {
                                    automatic != null -> galDetailProgress(automatic) ?: "已入库"
                                    versions.size > 1 -> "库内 ${versions.size} 版 · 对比版本"
                                    versions.isNotEmpty() -> "库内版本待核对"
                                    else -> null
                                }
                                val note = listOfNotNull(relation.released ?: target.released, status).filter(String::isNotBlank)
                                if (note.isNotEmpty()) GalProfileNote(note.joinToString(" · "))
                            }
                            Icon(Icons.Outlined.ChevronRight, null)
                        }
                    }
                }
            }
        }
        if (relations.isEmpty() && game.profile.series.isEmpty()) GalProfileNote("暂无可用的作品关系。")
    }
}

@Composable
internal fun GalProfileScores(game: GalOnlineGame) {
    val native = game.profile.scores.filter { it.source.isNotBlank() && it.value.isFinite() && it.value >= 0 &&
        (it.value > 0 || (it.votes ?: 0) > 0) &&
        (it.scale == null || it.scale > 0 && it.value <= it.scale) }.distinct()
    val sources = native.mapTo(hashSetOf()) { it.source.trim().lowercase() }
    val scores = native + game.info.ratings.filter { it.source.isNotBlank() && it.source.trim().lowercase() !in sources &&
        it.value.isFinite() && it.scale > 0 && it.value in 0.0..it.scale.toDouble() && (it.value > 0 || it.votes > 0) }
        .map { GalWorkScore(it.source, it.value, it.scale, it.votes.takeIf { votes -> votes >= 0 }) }.distinct()
    val playtimes = game.profile.playtimes.filter { it.source.isNotBlank() && it.minutes > 0 }.distinct()
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(if (LocalGalCompactDetail.current) 14.dp else 22.dp)) {
        if (scores.isNotEmpty()) GalProfileGroup("来源评分") {
            scores.forEachIndexed { index, score ->
                if (index > 0) Spacer(Modifier.height(4.dp))
                GalProfileScore(score)
            }
        }
        if (playtimes.isNotEmpty()) GalProfileGroup("来源时长统计") {
            playtimes.forEach { playtime ->
                Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(playtime.source, style = MaterialTheme.typography.titleSmall)
                        val notes = listOfNotNull(playtime.kind?.takeIf(String::isNotBlank),
                            playtime.samples?.takeIf { it >= 0 }?.let { "$it 份样本" })
                        if (notes.isNotEmpty()) GalProfileNote(notes.joinToString(" · "))
                    }
                    val hours = playtime.minutes / 60
                    val minutes = playtime.minutes % 60
                    Text(listOfNotNull("$hours 小时".takeIf { hours > 0 }, "$minutes 分钟".takeIf { minutes > 0 }).joinToString(" "),
                        style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.End)
                }
            }
        }
        if (scores.isEmpty() && playtimes.isEmpty()) GalProfileNote("暂无来源评分或时长统计。")
    }
}

@Composable
private fun GalProfileScore(score: GalWorkScore) {
    val scoreValue = galScoreNumber(score.value) + (score.scale?.let { " / $it" } ?: "")
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(score.source, style = MaterialTheme.typography.titleSmall)
                val metadata = listOfNotNull(score.votes?.takeIf { it >= 0 }?.let { "$it 票" },
                    score.rank?.takeIf { it > 0 }?.let { "第 $it 名" })
                if (metadata.isNotEmpty()) GalProfileNote(metadata.joinToString(" · "))
            }
            Text(scoreValue, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.End)
        }
        score.note?.takeIf(String::isNotBlank)?.let { GalProfileNote(it) }
        val histogram = score.histogram.filter { it.value.isFinite() && it.value >= 0 && it.votes >= 0 &&
            (score.scale == null || it.value <= score.scale) }.sortedByDescending { it.value }
        if (histogram.isNotEmpty()) {
            GalProfileNote("评分分布")
            val peak = histogram.maxOf { it.votes }.coerceAtLeast(1)
            histogram.forEach { bucket ->
                Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(galScoreNumber(bucket.value), Modifier.widthIn(min = 28.dp), style = MaterialTheme.typography.labelMedium)
                    Box(Modifier.weight(1f).height(5.dp).clip(RoundedCornerShape(3.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest)) {
                        Box(Modifier.fillMaxWidth((bucket.votes.toDouble() / peak).toFloat()).height(5.dp)
                            .background(MaterialTheme.colorScheme.primary))
                    }
                    Text("${bucket.votes} 票", Modifier.widthIn(min = 56.dp), style = MaterialTheme.typography.labelMedium,
                        textAlign = TextAlign.End)
                }
            }
        }
    }
}

@Composable
internal fun GalProfileEditions(editions: List<GalWorkEdition>) {
    val compact = LocalGalCompactDetail.current
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(if (compact) 7.dp else 12.dp)) {
        editions.forEachIndexed { index, edition ->
            if (index > 0) Spacer(Modifier.height(4.dp))
            Column(Modifier.fillMaxWidth().padding(vertical = if (compact) 2.dp else 3.dp),
                verticalArrangement = Arrangement.spacedBy(if (compact) 3.dp else 6.dp)) {
                Text(edition.title, style = MaterialTheme.typography.titleMedium)
                val heading = listOfNotNull(edition.kind, edition.released).filter(String::isNotBlank).distinct()
                if (heading.isNotEmpty()) GalProfileNote(heading.joinToString(" · "))
                val systems = edition.platforms.filter(String::isNotBlank).distinct()
                val languages = edition.languages.map(::galLanguageLabel).filter(String::isNotBlank).distinct()
                if (systems.isNotEmpty()) GalProfileNote("平台  ${systems.joinToString("、")}")
                if (languages.isNotEmpty()) GalProfileNote("语言  ${languages.joinToString("、")}")
                edition.companies.filter(String::isNotBlank).distinct().forEach { company -> GalProfileNote(company) }
                edition.notes.filter(String::isNotBlank).distinct().forEach { note -> Text(note, style = MaterialTheme.typography.bodyMedium) }
                if (edition.links.isNotEmpty()) GalProfileLinkList(edition.links)
            }
        }
    }
}

@Composable
private fun GalProfileGroup(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(if (LocalGalCompactDetail.current) 6.dp else 9.dp)) {
        Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
        content()
    }
}

@Composable
private fun GalProfileNote(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun GalProfileLinkList(links: List<GalWorkLink>) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp),
        itemVerticalAlignment = Alignment.CenterVertically) {
        links.filter { it.label.isNotBlank() }.distinct().forEach { link ->
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                GalProfileLink(link.label, link.url)
                link.note?.takeIf(String::isNotBlank)?.let { GalProfileNote(it) }
            }
        }
    }
}

@Composable
private fun GalProfileLink(label: String, url: String?, title: Boolean = false) {
    val destination = sectionProfileUrl(url)
    val style = if (title) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyMedium
    if (destination == null) Text(label, style = style)
    else {
        val openWebsite = LocalGalWebsiteOpener.current
        val drillDown = LocalGalProfileLinkHandler.current
        MotionTextButton(onClick = {
            if (drillDown?.invoke(destination) != true && !openWebsite(destination, label)) {
                PlatformNotices.show("无法打开这个资料页。")
            }
        }) { Text(label, style = style) }
    }
}

@Composable
private fun GalProfilePortrait(url: String?, fit: Boolean) {
    val image = sectionProfileUrl(url) ?: return
    AsyncImage(model = image, contentDescription = null, modifier = Modifier.width(58.dp).height(if (fit) 52.dp else 74.dp)
        .clip(RoundedCornerShape(9.dp)), contentScale = if (fit) ContentScale.Fit else ContentScale.Crop)
}

private fun sectionProfileUrl(value: String?): String? = galPublicWorkUrl(value)?.let { candidate ->
    runCatching { animeMediaUrl(candidate) }.getOrNull()?.takeIf { it.port == 443 }?.toString()
}

private fun galScoreNumber(value: Double): String = value.toString().removeSuffix(".0")

private fun galSpoilerLabel(value: String?): String? = when (value?.lowercase()) {
    "minor" -> "轻微剧透"
    "major" -> "重大剧透"
    else -> null
}

private fun galLanguageLabel(value: String): String = when (value.trim().lowercase().replace('_', '-')) {
    "ja", "ja-jp", "jpn", "jp" -> "日语"
    "zh", "chi", "zho" -> "中文"
    "zh-cn", "zh-hans", "zh-hans-cn", "chs" -> "简体中文"
    "zh-tw", "zh-hk", "zh-hant", "zh-hant-tw", "cht" -> "繁体中文"
    "en", "en-us", "en-gb", "eng" -> "英语"
    "ko", "kor", "kr" -> "韩语"
    "fr", "fra", "fre" -> "法语"
    "de", "deu", "ger" -> "德语"
    "es", "spa" -> "西班牙语"
    "ru", "rus" -> "俄语"
    else -> value.trim()
}
