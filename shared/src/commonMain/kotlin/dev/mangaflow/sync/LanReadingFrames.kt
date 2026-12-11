package dev.mangaflow.sync

import dev.mangaflow.json.JSONArray
import dev.mangaflow.json.JSONObject
import dev.mangaflow.platform.sha256

internal enum class LanSection(val field: String) {
    NOVEL("novelReading"), ANIME("animeReading")
}

private const val FRAME_VERSION = 1
private val digestPattern = Regex("[a-f0-9]{64}")
private val roundPattern = Regex("[a-fA-F0-9-]{36}")
private val sourcePattern = Regex("[A-Za-z0-9_-]{1,64}")

/** A request announces support and a digest. Only a reply to a compatible peer carries a ledger. */
internal data class LanReadingFrame(
    val reply: Boolean, val round: String, val sources: Set<String>,
    val digest: String, val acknowledged: String?, val ledger: String? = null,
)

internal fun lanReadingDigest(payload: String): String =
    sha256(payload.encodeToByteArray()).joinToString("") { (it.toInt() and 255).toString(16).padStart(2, '0') }

internal fun attachReadingFrame(payload: String, section: LanSection, frame: LanReadingFrame?): String = if (frame == null) payload else
    JSONObject(payload).put(section.field, JSONObject().put("version", FRAME_VERSION)
        .put("reply", frame.reply).put("round", frame.round)
        .put("sources", JSONArray(frame.sources.sorted()))
        .put("digest", frame.digest).put("acknowledged", frame.acknowledged)
        .apply { frame.ledger?.let { put("ledger", JSONObject(it)) } })
        .toString().also { require(it.encodeToByteArray().size <= LanReadingCodec.MAX_BYTES) {
            "局域网同步记录合计超过 8 MiB。"
        } }

internal fun readReadingFrame(payload: String, section: LanSection): LanReadingFrame? {
    val value = JSONObject(payload).optJSONObject(section.field) ?: return null
    if (value.optInt("version") != FRAME_VERSION) return null
    val reply = value.getBoolean("reply")
    val round = value.getString("round")
    val rawSources = value.getJSONArray("sources")
    require(rawSources.length() <= 64 && roundPattern.matches(round)) { "分项同步协商无效。" }
    val sources = (0 until rawSources.length()).map(rawSources::getString).toSet()
    require(sources.size == rawSources.length() && sources.all(sourcePattern::matches)) { "同步来源列表无效。" }
    val digest = value.getString("digest")
    val acknowledged = value.optString("acknowledged").takeIf { it.isNotEmpty() }
    val ledger = value.optJSONObject("ledger")?.toString()
    require(digestPattern.matches(digest) && (acknowledged == null || digestPattern.matches(acknowledged)) &&
        (if (reply) ledger != null && lanReadingDigest(ledger) == digest else !value.has("ledger"))) {
        "分项同步回执或内容摘要无效。"
    }
    return LanReadingFrame(reply, round, sources, digest, acknowledged, ledger)
}
