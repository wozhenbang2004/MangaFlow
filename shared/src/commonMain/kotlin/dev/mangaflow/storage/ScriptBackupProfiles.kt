package dev.mangaflow.storage

import dev.mangaflow.json.JSONObject
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.storage.PRIVATE_STORAGE
import dev.mangaflow.platform.storage.getSharedPreferences
import kotlinx.coroutines.sync.withLock

/** A script's manual classification belongs to the user, not the downloaded manifest. */
internal object ScriptBackupProfiles {
    const val KEY = "body_source_registry"

    fun snapshot(context: PlatformContext): String? =
        context.getSharedPreferences("mangaflow_library", PRIVATE_STORAGE).getString(KEY)

    /** An old or partial shelf cannot silently make a private or disabled source public. */
    fun preserveLocal(incoming: Map<String, Any>, previous: Map<String, Any?>): Map<String, Any> {
        val before = previous[KEY] as? String ?: return incoming
        val local = JSONObject(before)
        val restored = JSONObject(incoming[KEY] as? String ?: "{}")
        for (id in local.keys()) {
            if (!id.startsWith("js_")) continue
            val old = local.getJSONObject(id)
            val next = restored.optJSONObject(id)
            if (next == null) restored.put(id, old)
            else {
                if (old.optBoolean("adult") || old.optJSONObject("source")?.optBoolean("adult") == true)
                    next.put("adult", true)
                if (old.optBoolean("removed")) next.put("removed", true)
                if (!old.optBoolean("enabled", true) || next.optBoolean("removed")) next.put("enabled", false)
            }
        }
        return incoming + (KEY to restored.toString())
    }

    /** Store protective flags before publishing new scripts. On failure reinstate the
     * previously reviewed registry. Other registry writers use this same mutex. */
    suspend fun install(
        context: PlatformContext, classifications: Map<String, Boolean?>,
        guard: ReadingBackupGuard, commit: () -> Unit,
    ) = mangaRegistryWriter.withLock {
        guard.verify(ReadingBackupPart.MANGA_SOURCES)
        val disk = context.getSharedPreferences("mangaflow_library", PRIVATE_STORAGE)
        val before = disk.getString(KEY)
        val registry = JSONObject(before ?: "{}")
        for ((id, restricted) in classifications) {
            val row = registry.optJSONObject(id) ?: JSONObject()
            if (restricted == true || (!row.has("adult") && restricted == null)) {
                row.put("adult", true)
                if (restricted == null) row.put("enabled", false)
            } else if (!row.has("adult")) row.put("adult", false)
            registry.put(id, row)
        }
        val updated = registry.toString()
        val changed = updated != (before ?: "{}")
        try {
            if (changed) check(disk.edit().putString(KEY, updated).commit())
            commit()
        } catch (failure: Exception) {
            if (changed) {
                val rolledBack = runCatching {
                    val editor = disk.edit()
                    if (before == null) editor.remove(KEY) else editor.putString(KEY, before)
                    editor.commit()
                }.getOrDefault(false)
                if (!rolledBack) {
                    BodySourceRegistry.libraryReplaced()
                    throw ReadingBackupFailure("分区设置未能完整恢复，请检查本机来源设置。", failure)
                }
            }
            throw failure
        }
        if (changed) BodySourceRegistry.libraryReplaced()
    }
}
