package dev.mangaflow.ui

import androidx.compose.runtime.*
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.platform.storage.PreferenceChangeListener
import dev.mangaflow.platform.storage.Preferences
import dev.mangaflow.platform.storage.preferences
import dev.mangaflow.ui.platform.localToday
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal enum class PickFocus(val label: String) {
    BALANCED("综合"), UNOPENED("新发现"), RETURN("想继续"), INTEREST("兴趣相近"),
}

private const val STORE = "today_recommendations"
private const val EXCLUDE = "disabled_kinds"
private const val FOCUS = "today_focus"
private val writer = Mutex()

internal data class PersonalPicks(
    val disabled: Set<String> = emptySet(),
    val focus: PickFocus = PickFocus.BALANCED,
    val skipped: Set<String> = emptySet(),
) {
    fun enabled(kind: TodayKind) = kind.name !in disabled
}

private fun Preferences.readPicks(day: String?): PersonalPicks {
    val mode = getString(FOCUS)
    return PersonalPicks(
        disabled = getStringSet(EXCLUDE).orEmpty().toSet(),
        focus = PickFocus.entries.firstOrNull { it.name == mode } ?: PickFocus.BALANCED,
        skipped = if (day != null && day == getString("date")) getStringSet("skip").orEmpty().toSet() else emptySet(),
    )
}

// The app owns one subscription. Going back to a discovery surface must not
// briefly replace the selected shelf while the preference store opens again.
internal val LocalPickExclusions = staticCompositionLocalOf<State<Set<String>?>?> { null }

@Composable
internal fun rememberPickExclusions(): State<Set<String>?> {
    val context = LocalMangaContext.current
    return key(context) {
        produceState<Set<String>?>(null) {
            val changes = Channel<Unit>(Channel.CONFLATED)
            val listener = PreferenceChangeListener { _, key ->
                if (key == null || key == EXCLUDE) changes.trySend(Unit)
            }
            try {
                val store = withContext(Dispatchers.IO) { preferences(context, STORE) }
                store.registerOnSharedPreferenceChangeListener(listener)
                try {
                    changes.trySend(Unit)
                    for (event in changes) {
                        value = withContext(Dispatchers.IO) {
                            try { store.getStringSet(EXCLUDE).orEmpty().toSet() }
                            catch (cancelled: CancellationException) { throw cancelled }
                            catch (_: Exception) { null }
                        }
                    }
                } finally { store.unregisterOnSharedPreferenceChangeListener(listener) }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { value = null }
            finally { changes.close() }
        }
    }
}

@Composable
internal fun rememberPersonalPicksEnabled(kind: TodayKind): Boolean {
    val excluded = LocalPickExclusions.current ?: rememberPickExclusions()
    return excluded.value?.let { kind.name !in it } == true
}

internal class PickPreferences(private val store: Preferences, private val day: String) {
    var value by mutableStateOf<PersonalPicks?>(null)
        private set
    var saving by mutableStateOf(false)
        private set
    var problem by mutableStateOf<String?>(null)
        private set

    suspend fun reload() {
        try {
            value = withContext(Dispatchers.IO) { writer.withLock { store.readPicks(day) } }
            problem = null
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) {
            value = null
            problem = "读取推荐偏好失败，已暂停推荐。"
        }
    }

    suspend fun change(edit: (PersonalPicks) -> PersonalPicks) {
        val before = value ?: return
        if (saving || day != localToday().toString()) return
        val next = edit(before)
        if (next == before) return
        saving = true
        try {
            val saved = withContext(Dispatchers.IO) {
                writer.withLock {
                    val current = store.readPicks(day)
                    if (before != current || day != localToday().toString()) return@withLock current
                    val editor = store.edit()
                    if (before.disabled != next.disabled) editor.putStringSet(EXCLUDE, next.disabled)
                    if (before.focus != next.focus) editor.putString(FOCUS, next.focus.name)
                    // Keep only the most recent day of opaque identifiers on this device.
                    if (next.skipped != before.skipped || store.getString("date") != day) {
                        editor.putString("date", day).putStringSet("skip", next.skipped)
                    }
                    check(editor.commit())
                    next
                }
            }
            value = saved
            problem = if (saved == next) null else "推荐偏好已变化，请重新选择。"
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) {
            value = null
            problem = "推荐偏好未能保存，请检查本机空间后重试。"
        } finally { saving = false }
    }
}

@Composable
internal fun rememberPickPreferences(day: String): PickPreferences {
    val context = LocalMangaContext.current
    val target = remember(context, day) { PickPreferences(preferences(context, STORE), day) }
    LaunchedEffect(target) { target.reload() }
    return target
}
