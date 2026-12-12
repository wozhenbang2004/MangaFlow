package dev.mangaflow.data

import dev.mangaflow.platform.normalizeNfkc
import dev.mangaflow.platform.titleWordSegments

private val titleSeparator = Regex("""[\s:：/／|｜·・.,，。！？!?~～—–_()（）【】\[\]「」『』-]+""")
private val edition = Regex(
    """第\s*[零〇一二三四五六七八九十百0-9]+\s*(?:[季期集话話卷部]|シーズン)|\b(?:season|part|vol|ep|s)\s*\.?\s*\d{1,3}\b""",
    RegexOption.IGNORE_CASE,
)
private val commonWords = setOf(
    "season", "episode", "part", "movie", "the", "with", "from", "complete", "anime", "series",
    "1080p", "2160p", "720p", "动漫", "漫画", "动画", "动画版", "漫画版", "小说", "轻小说",
    "剧场版", "特别篇", "特别版", "第一", "第二", "最终", "最终季", "完结篇", "完结", "全集", "合集",
    "连载", "高清", "网盘", "双语", "字幕", "中字", "国语", "日语", "简体", "繁体", "我们", "我的", "一个",
)

/** Split the actual title before punctuation normalization. Dictionary segmentation handles
 * unspaced CJK text. Only discovery uses these fragments, never account, work or episode identity. */
internal fun titleFragments(input: String): List<String> {
    if (input.length !in 3..180) return emptyList()
    val normalized = normalizeNfkc(input).replace(edition, " ").trim()
    val parts = normalized.split(titleSeparator).filter(String::isNotBlank)
    fun useful(word: String): Boolean {
        if (word.length !in 2..48 || word.equals(normalized, true) || word.lowercase() in commonWords) return false
        return if (word.any { it in '\u3400'..'\u9fff' || it in '\u3040'..'\u30ff' || it in '\uac00'..'\ud7af' })
            word.count(Char::isLetter) >= 2 else word.count(Char::isLetter) >= 4
    }
    val phrases = parts.filter(::useful)
    val words = titleWordSegments(normalized).filter(::useful)
    // Longer phrases lead. Keep both halves of a compound when the dictionary splits
    // a run of characters into short pieces, e.g. a title without its usual colon.
    val compounds = if (parts.size == 1 && words.size >= 3) words.zipWithNext { left, right -> left + right }
        .filter { it.length >= 4 && it in normalized && useful(it) } else emptyList()
    return (phrases + words.filter { it.length >= 3 } + compounds + words)
        .distinctBy { it.lowercase() }.take(6)
}
