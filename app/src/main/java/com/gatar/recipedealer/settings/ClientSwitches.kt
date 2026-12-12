package com.gatar.recipedealer.settings

import android.content.Context
import androidx.core.content.edit
import com.gatar.recipedealer.api.ApiResult
import com.gatar.recipedealer.api.ClientConfig
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Switches the server flips for every app (`GET /v1/client-config`, no token, so preview mode gets them too). Read
 * fresh before a social video capture; offline, slow or an older backend → the last value this environment got,
 * `true` when it never got one (user, 2026-12-12: the switch for a Google Play objection).
 */
class ClientSwitches(
    private val stored: Store,
    private val timeoutMs: Long = 4_000L,
    private val fetch: suspend () -> ApiResult<ClientConfig>,
) {
    /** The last answer the server gave; null = never one. */
    interface Store {
        var socialVideoMedia: Boolean?
    }

    /** May the phone read the audio / subtitles of a social video, or only the post's caption? */
    suspend fun socialVideoMedia(): Boolean {
        val fresh = withTimeoutOrNull(timeoutMs) { fetch() } as? ApiResult.Ok
        fresh?.value?.let { stored.socialVideoMedia = it.socialVideoMedia }
        return stored.socialVideoMedia ?: true
    }

    companion object {
        /** SharedPreferences per environment (production and stage are different servers). */
        fun of(context: Context, environment: AppEnvironment, fetch: suspend () -> ApiResult<ClientConfig>): ClientSwitches {
            val prefs = context.getSharedPreferences("client-switches-" + environment.name.lowercase(), Context.MODE_PRIVATE)
            val store = object : Store {
                override var socialVideoMedia: Boolean?
                    get() = if (prefs.contains(KEY)) prefs.getBoolean(KEY, true) else null
                    set(value) = prefs.edit { if (value == null) remove(KEY) else putBoolean(KEY, value) }
            }
            return ClientSwitches(store, fetch = fetch)
        }

        private const val KEY = "socialVideoMedia"
    }
}
