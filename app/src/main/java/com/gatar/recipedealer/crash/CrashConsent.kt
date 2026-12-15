package com.gatar.recipedealer.crash

import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The user's answer about crash reports and the bookkeeping around it (docs/crash-reporting.md §1), in its own
 * SharedPreferences: a setting of the device, the same for production and stage.
 *
 * [State.UNASKED]: reports are kept and the dialog may ask ("Tylko tym razem" stays here); [State.ALWAYS]: every
 * report goes ("Wysyłaj zawsze", the switch on); [State.NEVER]: nothing is recorded ("Nie wysyłaj", the switch off).
 */
class CrashConsent(private val prefs: SharedPreferences, private val now: () -> Long = System::currentTimeMillis) {

    enum class State { UNASKED, ALWAYS, NEVER }

    private val _state = MutableStateFlow(read())
    val state: StateFlow<State> = _state.asStateFlow()
    val current get() = _state.value

    fun set(state: State) {
        prefs.edit(commit = true) { putString(KEY_STATE, state.name); putLong(KEY_ASKED, now()) }
        _state.value = state
    }

    /** When the dialog was last answered or dismissed; it asks at most once a day. */
    val lastAskedAt get() = prefs.getLong(KEY_ASKED, 0L)

    fun dismissed() = prefs.edit(commit = true) { putLong(KEY_ASKED, now()) }

    /** Exits newer than this were already looked at; null = never (the first start reports no old history). */
    var exitInfoSince: Long?
        get() = prefs.getLong(KEY_EXIT_SINCE, -1L).takeIf { it >= 0 }
        set(value) = prefs.edit(commit = true) { if (value == null) remove(KEY_EXIT_SINCE) else putLong(KEY_EXIT_SINCE, value) }

    /** Processes whose crash the handler recorded: `ApplicationExitInfo` skips their `REASON_CRASH`. */
    fun handledPids(): Set<Int> =
        prefs.getString(KEY_PIDS, "").orEmpty().split(',').mapNotNull { it.toIntOrNull() }.toSet()

    /** From the crash handler: written at once ([SharedPreferences.Editor.commit]). */
    fun addHandledPid(pid: Int) {
        val pids = (prefs.getString(KEY_PIDS, "").orEmpty().split(',').filter { it.isNotBlank() } + pid.toString())
            .takeLast(MAX_PIDS)
        prefs.edit(commit = true) { putString(KEY_PIDS, pids.joinToString(",")) }
    }

    /** Counts one report against the daily limit; false when [MAX_PER_DAY] went within the last 24 h. */
    fun trySend(): Boolean {
        val dayAgo = now() - DAY_MS
        val sent = prefs.getString(KEY_SENT, "").orEmpty().split(',').mapNotNull { it.toLongOrNull() }.filter { it > dayAgo }
        if (sent.size >= MAX_PER_DAY) return false
        prefs.edit(commit = true) { putString(KEY_SENT, (sent + now()).joinToString(",")) }
        return true
    }

    private fun read() = State.entries.firstOrNull { it.name == prefs.getString(KEY_STATE, null) } ?: State.UNASKED

    companion object {
        const val PREFS = "crash-reports"
        const val MAX_PER_DAY = 20
        const val DAY_MS = 24L * 60 * 60 * 1000
        private const val MAX_PIDS = 20
        private const val KEY_STATE = "consent"
        private const val KEY_ASKED = "lastAskedAt"
        private const val KEY_EXIT_SINCE = "exitInfoSince"
        private const val KEY_PIDS = "handledPids"
        private const val KEY_SENT = "sentAt"
    }
}
