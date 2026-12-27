package dev.mangaflow.novel

import dev.mangaflow.json.JSONArray
import dev.mangaflow.json.JSONObject
import dev.mangaflow.platform.normalizeNfkc

private val missingByline = setOf("未知", "未知作者", "作者不详", "作者不詳", "不详", "不詳", "不明", "佚名",
    "匿名", "暂无", "暫無", "无", "無", "unknown", "n/a", "none", "anonymous", "null")
private val genericTitle = missingByline + setOf("未命名", "无题", "無題", "合集", "轻小说", "輕小說", "小说",
    "小說", "番外", "短篇", "正文", "untitled", "novel")

/** Only explicit provider metadata is eligible. Do not split the displayed
 * title at parentheses, dashes, slashes or subtitles to manufacture aliases. */
internal fun JSONObject.novelAliases(title: String, vararg fields: String): List<String> {
    val aliases = linkedMapOf<String, String>()
    val original by lazy { novelComparisonText(title) }
    fun add(value: Any?) {
        val label = (value as? String)?.trim() ?: return
        if (aliases.size >= 6 || label.length !in 2..160 || label.none(Char::isLetter) ||
            label.any(Char::isISOControl) || "://" in label || '<' in label || '>' in label) return
        val key = novelComparisonText(label)
        if (key != original && key !in genericTitle) aliases.getOrPut(key) { label }
    }
    for (field in fields) {
        val value = opt(field)
        when {
            value is JSONArray -> for (i in 0 until minOf(value.length(), 12)) add(value.opt(i))
            field == "alias" && value is String && value.length <= 1024 ->
                value.split(',', '，', limit = 12).forEach(::add)
            else -> add(value)
        }
    }
    return aliases.values.toList()
}

// Name order can differ between catalogue cards. The complete list of
// explicitly named authors must agree, never just the first contributor.
private fun byline(value: String): String {
    if (value.isBlank() || value.length > 512) return ""
    val names = novelComparisonText(value).removePrefix("作者:").split('、')
    if (names.any { it in missingByline || it.none(Char::isLetterOrDigit) }) return ""
    return names.distinct().sorted().joinToString("、")
}

private const val ordinalToken = "([0-9]{1,6}(?:\\.[0-9]+)?|[零〇一二三四五六七八九十百千]{1,7})"
private val numbered = Regex("$ordinalToken\\s*(卷|巻|册|冊|部|季|集|篇)")
private val namedVolume = Regex("(?:卷|巻|册|冊|\\bvol(?:ume)?\\.?)\\s*$ordinalToken")
private val numberedSuffix = Regex("(?:\\s+|[-(\\[【])([0-9]{1,5}(?:\\.[0-9]+)?|i{1,3}|iv|v|vi{1,3}|ix|x)[)\\]】]?$")
private val split = Regex("(?:[（(\\[【]|\\s)(上|中|下|前|后|後)(?:卷|巻|册|冊|篇)?[)）\\]】]?$|([上中下前后後])(?:卷|巻|册|冊|篇)$")
private val specialEdition = Regex("番外|外传|外傳|特典|短篇集|续篇|續篇|续作|續作|后日谈|後日談|新装版|新裝版|修订版|修訂版|改订版|改訂版|完全版|合订本|合訂本|\\bspin[- ]?off\\b")

private fun markers(title: String): Set<String> {
    val text = normalizeNfkc(title).lowercase().trim()
    return buildSet {
        fun mark(unit: String, raw: String) {
            val number = if (raw.first().isDigit()) raw.trimStart('0').ifBlank { "0" }
                else chineseOrdinal(raw) ?: raw
            add("$unit/$number")
        }
        for (item in numbered.findAll(text)) {
            val unit = item.groupValues[2]
            mark(if (unit in "卷巻册冊") "卷" else unit, item.groupValues[1])
        }
        for (item in namedVolume.findAll(text)) mark("卷", item.groupValues[1])
        if (isEmpty()) numberedSuffix.find(text)?.let { mark("号", it.groupValues[1]) }
        split.find(text)?.let { add("分/" + (it.groupValues[1] + it.groupValues[2]).replace('後', '后')) }
        for (item in specialEdition.findAll(text)) add(item.value.replace('傳', '传').replace('續', '续')
            .replace('後', '后').replace('談', '谈').replace('裝', '装').replace('訂', '订'))
    }
}

/** Bound to the immutable book. The catalogue computes these once on its
 * worker and reuses them on the next provider reply or page. */
internal class NovelWorkIdentity(book: NovelBook) {
    val title = novelComparisonText(book.title)
    val author = byline(book.author)
    val usable = title !in genericTitle && book.title.length <= 1024 && title.length in 1..512 &&
        title.any(Char::isLetterOrDigit)
    val edition = if (usable) markers(book.title) else emptySet()
    val aliases = book.aliases.map(::novelComparisonText)
    val confirmedAliases = if (!usable || author.isBlank() || aliases.isEmpty()) emptySet() else
        book.aliases.mapIndexedNotNull { index, name ->
            aliases[index].takeIf { it.length >= 3 && it !in genericTitle && markers(name) == edition }
        }.toSet()

    fun accepts(other: NovelWorkIdentity): Boolean {
        if (!usable || !other.usable || edition != other.edition ||
            author.isNotEmpty() && other.author.isNotEmpty() && author != other.author) return false
        if (title == other.title) return true
        return author.isNotEmpty() && author == other.author &&
            (title in other.confirmedAliases || other.title in confirmedAliases)
    }
}

/** Negative evidence only. An absence of conflicts is not a title match. */
internal fun NovelBook.conflictsWithEdition(other: NovelBook): Boolean {
    if (sourceId == other.sourceId && !sameDownloadEdition(other)) return true
    val a = workIdentity
    val b = other.workIdentity
    return a.edition != b.edition || a.author.isNotEmpty() && b.author.isNotEmpty() && a.author != b.author
}

/** A shared name is useful for discovery only. The native key and any known
 * UUIDs still fence every lookup of a shelf entry or a reading position. */
internal fun NovelBook.sameReadingEdition(other: NovelBook): Boolean {
    if (!sameDownloadEdition(other)) return false
    if (sourceId == "local_novel" || title == other.title && author == other.author) return true
    return !conflictsWithEdition(other) && (workIdentity.title == other.workIdentity.title ||
        remoteUuid.isNotBlank() && remoteUuid == other.remoteUuid || workIdentity.accepts(other.workIdentity))
}
