package com.gatar.recipedealer.settings

import android.content.Context
import androidx.core.content.edit
import com.gatar.recipedealer.api.ApiResult
import com.gatar.recipedealer.api.ClientConfig
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Switches the server flips for every app (`GET /v1/client-config`, no token, so preview mode gets them too). Read
 * fresh before a social video capture; offline, slow or an older backend → the last value this environment got,
 * `true` when it never got one (user, 2026-12-12: the switch for a Google Play objection). [feedback] is the other
 * way round: `false` until the server said `true` (docs/feedback.md: on only for test phases).
 */
class ClientSwitches(
    private val stored: Store,
    private val timeoutMs: Long = 4_000L,
    private val fetch: suspend () -> ApiResult<ClientConfig>,
) {
    /** The last answer the server gave; null = never one. */
    interface Store {
        var socialVideoMedia: Boolean?
        var crashReports: Boolean?
        var feedback: Boolean?
    }

    private suspend fun refresh() {
        val fresh = withTimeoutOrNull(timeoutMs) { fetch() } as? ApiResult.Ok
        fresh?.value?.let {
            stored.socialVideoMedia = it.socialVideoMedia
            stored.crashReports = it.crashReports
            stored.feedback = it.feedback
        }
    }

    /** May the phone read the audio / subtitles of a social video, or only the post's caption? */
    suspend fun socialVideoMedia(): Boolean {
        refresh()
        return stored.socialVideoMedia ?: true
    }

    /** May the app send crash reports and ask for consent? Read fresh before sending. */
    suspend fun crashReports(): Boolean {
        refresh()
        return stored.crashReports ?: true
    }

    /** May the app offer "Wyślij opinię"? Read fresh where the button is shown. */
    suspend fun feedback(): Boolean {
        refresh()
        return stored.feedback ?: false
    }

    /** The last `feedback` the server gave, without a call (the first frame of a screen). */
    val feedbackCached: Boolean get() = stored.feedback ?: false

    /** The last `crashReports` the server gave, without a call (the consent dialog at start). */
    val crashReportsCached: Boolean get() = stored.crashReports ?: true

    companion object {
        /** SharedPreferences per environment (production and stage are different servers). */
        fun of(context: Context, environment: AppEnvironment, fetch: suspend () -> ApiResult<ClientConfig>): ClientSwitches {
            val prefs = context.getSharedPreferences("client-switches-" + environment.name.lowercase(), Context.MODE_PRIVATE)
            val store = object : Store {
                override var socialVideoMedia: Boolean?
                    get() = if (prefs.contains(KEY)) prefs.getBoolean(KEY, true) else null
                    set(value) = prefs.edit { if (value == null) remove(KEY) else putBoolean(KEY, value) }
                override var crashReports: Boolean?
                    get() = if (prefs.contains(KEY_CRASH)) prefs.getBoolean(KEY_CRASH, true) else null
                    set(value) = prefs.edit { if (value == null) remove(KEY_CRASH) else putBoolean(KEY_CRASH, value) }
                override var feedback: Boolean?
                    get() = if (prefs.contains(KEY_FEEDBACK)) prefs.getBoolean(KEY_FEEDBACK, false) else null
                    set(value) = prefs.edit { if (value == null) remove(KEY_FEEDBACK) else putBoolean(KEY_FEEDBACK, value) }
            }
            return ClientSwitches(store, fetch = fetch)
        }

        private const val KEY = "socialVideoMedia"
        private const val KEY_CRASH = "crashReports"
        private const val KEY_FEEDBACK = "feedback"
    }
}
