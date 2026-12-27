package dev.mangaflow.galgame

import dev.mangaflow.json.JSONArray
import dev.mangaflow.json.JSONObject
import dev.mangaflow.platform.sha256
import kotlin.time.Instant

// Formats: PotatoVN f18d015 Galgame.cs and RecordPlayTimeTask.cs, LunaBox 38bdde2 PlayniteGame,
// and YukiHub 5e77852's Vnite gameDocs.json / legacy LunaBox games.csv migration contracts.
internal fun parseGalForeignLibrary(payload: String, objectRoot: JSONObject?, maxRows: Int): GalLibraryFile {
    // Retain repeated IDs for review. Different versions must not silently inherit the first row.
    return when {
        objectRoot != null -> {
            require(objectRoot.length() in 1..maxRows) { "Vnite 游戏库条目数有误。" }
            GalLibraryFile("Vnite JSON", objectRoot.keys().asSequence().map { id ->
                readVniteGame(objectRoot.getJSONObject(id), id)
            }.toList())
        }
        payload.startsWith('[') -> {
            val rows = JSONArray(payload)
            require(rows.length() in 1..maxRows) { "游戏库条目数有误。" }
            val first = rows.getJSONObject(0)
            fun parse(format: String, convert: (JSONObject) -> GalGame) =
                GalLibraryFile(format, List(rows.length()) { index -> convert(rows.getJSONObject(index)) })
            when {
                first.has("Name") && first.has("Ids") && (first.has("Uuid") || first.has("RssType")) ->
                    parse("PotatoVN JSON", ::readPotatoGame)
                first.has("metadata") && (first.has("_id") || first.has("id")) ->
                    parse("Vnite JSON") { readVniteGame(it) }
                first.has("name") && first.has("source_type") && first.has("source_id") ->
                    parse("Playnite JSON", ::readPlayniteGame)
                else -> error("未识别此游戏库格式。请使用游戏库备份或对应软件的导出文件。")
            }
        }
        else -> GalLibraryFile("LunaBox CSV", readLegacyLunaBox(payload, maxRows))
    }
}

private fun readPotatoGame(row: JSONObject): GalGame {
    fun property(name: String): String = row.optJSONObject(name)?.optString("Value").orEmpty().ifBlank { row.opt(name) as? String ?: "" }
    val name = property("ChineseName").ifBlank { row.optString("CnName") }.ifBlank { property("Name") }
    val ids = row.optJSONArray("Ids")
    val game = foreignGal("potatovn", row.optString("Uuid"), name, row.optString("ExePath"),
        ids?.optString(0), ids?.optString(1), ids?.optString(5))
    val playedTime = row.optJSONObject("PlayedTime")
    val minutes = row.optLong("TotalPlayTime").takeIf { it > 0 }
        ?: playedTime?.keys()?.asSequence()?.fold(0L) { total, date ->
            total + playedTime.optLong(date).coerceIn(0, Long.MAX_VALUE - total)
        } ?: 0L
    return game.copy(
        aliases = normalizedGalAliases(listOf(property("Name"), property("OriginalName"))).filterNot { it == game.title },
        artwork = row.optString("HeaderImageUrl", null), synopsis = property("Description"),
        customTags = row.optJSONObject("Tags")?.optJSONArray("Value").foreignTags(),
        notes = row.optString("Comment").take(GAL_MAX_NOTES_LENGTH), personalScore = row.optInt("MyRate").takeIf { it in 1..10 },
        addedAt = foreignTime(row.optString("AddTime")), lastOpenedAt = foreignTime(row.optString("LastPlayTime")),
        playtimeMillis = minutes.coerceIn(0, Long.MAX_VALUE / 60_000L) * 60_000L,
        playStatus = when (row.optString("PlayType").lowercase()) {
            "1", "playing" -> GalPlayStatus.PLAYING
            "2", "played" -> GalPlayStatus.COMPLETED
            "3", "shelved" -> GalPlayStatus.PAUSED
            "4", "abandoned" -> GalPlayStatus.DROPPED
            "5", "wanttoplay" -> GalPlayStatus.WANT_TO_PLAY
            else -> GalPlayStatus.UNMARKED
        },
    )
}

private fun readVniteGame(row: JSONObject, key: String = ""): GalGame {
    val metadata = row.optJSONObject("metadata") ?: error("缺少 Vnite 游戏资料。")
    val record = row.optJSONObject("record")
    val id = row.optString("_id").ifBlank { row.optString("id") }.ifBlank { key }
    require(id.isNotBlank()) { "缺少 Vnite 游戏标识。" }
    val title = metadata.optString("name").ifBlank { metadata.optString("originalName") }
    val game = foreignGal("vnite", id, title, "", metadata.optString("vndbId", null),
        metadata.optString("bangumiId", null), metadata.optString("ymgalId", null))
    val timers = record?.optJSONArray("timers")
    var total = 0L
    var recent = foreignTime(record?.optString("lastRunDate").orEmpty())
    if (timers != null) {
        val knownSessions = hashSetOf<Pair<Long, Long>>()
        for (index in 0 until timers.length()) {
            val timer = timers.optJSONObject(index) ?: continue
            val start = foreignTime(timer.optString("start"))
            val end = foreignTime(timer.optString("end"))
            if (start > 0 && end > start && knownSessions.add(start to end)) {
                total += (end - start).coerceAtMost(Long.MAX_VALUE - total)
                recent = maxOf(recent, start)
            }
        }
    }
    return game.copy(
        aliases = normalizedGalAliases(listOf(metadata.optString("originalName"))).filterNot { it == game.title },
        synopsis = metadata.optString("description"), customTags = metadata.optJSONArray("tags").foreignTags(),
        addedAt = foreignTime(record?.optString("addDate").orEmpty()), lastOpenedAt = recent, playtimeMillis = total,
        playStatus = foreignStatus(record?.optString("playStatus").orEmpty()),
    )
}

private fun readPlayniteGame(row: JSONObject): GalGame {
    val type = row.optString("source_type").trim().lowercase()
    val id = row.optString("source_id", null)
    val game = foreignGal("playnite", row.optString("id"), row.optString("name"), row.optString("path"),
        id.takeIf { type == "vndb" }, id.takeIf { type == "bangumi" }, id.takeIf { type == "ymgal" })
    return game.copy(cover = row.optString("cover_source_url").ifBlank { row.optString("cover_url") },
        synopsis = row.optString("summary"), customTags = row.optJSONArray("tags").foreignTags(),
        addedAt = foreignTime(row.optString("created_at")), playStatus = foreignStatus(row.optString("status")))
}

private fun readLegacyLunaBox(payload: String, maxRows: Int): List<GalGame> {
    val rows = readGalCsv(payload, maxRows + 1)
    val header = rows.firstOrNull()?.map { it.trim().lowercase() }.orEmpty()
    val required = listOf("id", "name", "status", "source_type", "source_id", "summary")
    require(header.containsAll(required) && header.size == header.distinct().size) {
        "未识别此游戏库格式。LunaBox 请选择旧版备份中的 games.csv。"
    }
    val columns = header.withIndex().associate { it.value to it.index }
    return rows.drop(1).map { row ->
        fun field(name: String): String = columns[name]?.let(row::getOrNull).orEmpty()
        val type = field("source_type").trim().lowercase()
        val id = field("source_id")
        require(field("id").isNotBlank()) { "缺少 LunaBox 游戏标识。" }
        val game = foreignGal("lunabox", field("id"), field("name"), field("path"),
            id.takeIf { type == "vndb" }, id.takeIf { type == "bangumi" }, id.takeIf { type == "ymgal" })
        game.copy(cover = field("cover_url").takeIf(String::isNotBlank), synopsis = field("summary"),
            addedAt = foreignTime(field("created_at")), playStatus = foreignStatus(field("status")))
    }
}

private fun foreignGal(format: String, id: String, title: String, foreignPath: String,
    vndb: String?, bangumi: String?, ymgal: String?): GalGame {
    val name = title.trim().take(200)
    require(name.isNotBlank() && name.none(Char::isISOControl)) { "导出文件含有空白或无效的作品名。" }
    val vndbId = normalizedGalVndbId(vndb) ?: vndb?.trim()?.toLongOrNull()?.takeIf { it > 0 }
        ?.let { normalizedGalVndbId("v$it") }
    val bangumiId = bangumi?.trim()?.toIntOrNull()?.takeIf { it > 0 }
    val ymgalId = ymgal?.trim()?.uppercase()?.takeIf { it.matches(Regex("GA[1-9][0-9]{0,17}")) }
    val source = when {
        vndbId != null -> GalSource.VNDB
        bangumiId != null -> GalSource.BANGUMI
        ymgalId != null -> GalSource.YMGAL
        else -> null
    }
    val page = when (source) {
        GalSource.VNDB -> "https://vndb.org/$vndbId"
        GalSource.BANGUMI -> "https://bgm.tv/subject/$bangumiId"
        GalSource.YMGAL -> "https://www.ymgal.games/$ymgalId"
        else -> null
    }
    val identity = id.trim().ifBlank { listOf(name, foreignPath, vndbId.orEmpty(), bangumiId?.toString().orEmpty(), ymgalId.orEmpty()).joinToString("\u0000") }
    val digest = sha256(identity.encodeToByteArray()).joinToString("") { it.toUByte().toString(16).padStart(2, '0') }
    return GalGame("$format:$digest", name, vndbId = vndbId, bangumiId = bangumiId, onlineSource = source, onlinePage = page)
}

private fun foreignTime(value: String): Long {
    val text = value.trim()
    if (text.isEmpty()) return 0L
    text.toLongOrNull()?.let { return if (it in 1..99_999_999_999L) it * 1_000L else it.coerceAtLeast(0) }
    val timestamp = text.replaceFirst(' ', 'T').substringBefore(" +")
    return (runCatching { Instant.parse(timestamp) }.getOrNull()
        ?: runCatching { Instant.parse("${timestamp}Z") }.getOrNull())?.toEpochMilliseconds()?.coerceAtLeast(0) ?: 0L
}

private fun foreignStatus(value: String): GalPlayStatus = when (value.trim().lowercase().replace('-', '_')) {
    "want_to_play", "wanttoplay", "wish" -> GalPlayStatus.WANT_TO_PLAY
    "playing" -> GalPlayStatus.PLAYING
    "completed", "played" -> GalPlayStatus.COMPLETED
    "on_hold", "paused", "shelved" -> GalPlayStatus.PAUSED
    "dropped", "abandoned" -> GalPlayStatus.DROPPED
    else -> GalPlayStatus.UNMARKED
}

private fun JSONArray?.foreignTags(): List<String> = this?.let { entries ->
    normalizedGalTags(List(entries.length().coerceAtMost(32)) { entries.opt(it) as? String ?: "" })
}.orEmpty()

private fun readGalCsv(payload: String, maxRows: Int): List<List<String>> = buildList {
    val field = StringBuilder()
    val row = mutableListOf<String>()
    var quoted = false
    var quoteClosed = false
    var index = 0
    fun finishField() {
        require(row.size < 512) { "CSV 列数超过上限。" }
        row.add(field.toString())
        field.clear()
        quoteClosed = false
    }
    fun finishRow() {
        finishField()
        if (row.any(String::isNotEmpty)) {
            require(size < maxRows) { "LunaBox 游戏库条目过多。" }
            add(row.toList())
        }
        row.clear()
    }
    while (index < payload.length) {
        val char = payload[index++]
        if (quoted) {
            if (char != '"') field.append(char)
            else if (payload.getOrNull(index) == '"') {
                field.append('"')
                index++
            } else {
                quoted = false
                quoteClosed = true
            }
        } else when (char) {
            ',' -> finishField()
            '\r', '\n' -> {
                if (char == '\r' && payload.getOrNull(index) == '\n') index++
                finishRow()
            }
            '"' -> {
                require(field.isEmpty() && !quoteClosed) { "LunaBox CSV 的引号格式有误。" }
                quoted = true
            }
            else -> {
                require(!quoteClosed) { "LunaBox CSV 的分隔符格式有误。" }
                field.append(char)
            }
        }
    }
    require(!quoted) { "LunaBox CSV 中存在未结束的字段。" }
    if (field.isNotEmpty() || row.isNotEmpty()) finishRow()
}
