package com.gatar.recipedealer.settings

import android.content.Context
import android.content.Intent
import androidx.core.content.edit
import androidx.work.WorkManager
import com.gatar.recipedealer.BuildConfig
import java.io.File

/**
 * The server the app talks to: production, or stage for testing new backend versions (user, 2026-12-01). Only users
 * of the default household see the switch (`environmentSwitch` of `GET /v1/me`); on stage it is always there, so the
 * way back never depends on a stage login. Each environment keeps its own login, captures and recipe cache; device
 * settings (theme, switches) are shared.
 */
enum class AppEnvironment(val url: String) {
    PROD(BuildConfig.SERVER_URL),
    STAGE(BuildConfig.SERVER_URL_STAGE);

    /** Where this environment's captures and recipe cache live: production keeps the paths from before stage. */
    fun dataDir(filesDir: File): File = if (this == PROD) filesDir else File(filesDir, "stage")

    /** SharedPreferences with this environment's login (token, user, household); production keeps the old file. */
    val sessionPrefs: String get() = if (this == PROD) "settings" else "settings-stage"
}

/** The chosen environment (read once per process: switching restarts the app) and whether the switch is offered. */
class EnvironmentStore(private val context: Context) {
    private val prefs = context.getSharedPreferences("environment", Context.MODE_PRIVATE)

    val current: AppEnvironment =
        AppEnvironment.entries.firstOrNull { it.name == prefs.getString(KEY_ENV, null) } ?: AppEnvironment.PROD

    /** The production server said this user may switch (`environmentSwitch`); remembered for the settings screen. */
    var switchAllowed: Boolean
        get() = current == AppEnvironment.STAGE || productionAllowed
        set(value) { prefs.edit { putBoolean(KEY_ALLOWED, value) } }

    /**
     * Production's own verdict (the default household), without the "always on stage": the crash tests follow it,
     * so no other household sees them, not even on stage (D4-6).
     */
    val productionAllowed: Boolean get() = prefs.getBoolean(KEY_ALLOWED, false)

    /**
     * The environment whose server holds this phone's restore key (one key per app on a phone, accounts plan §6):
     * another one registers its own when chosen.
     */
    var restoreKeyFor: AppEnvironment?
        get() = AppEnvironment.entries.firstOrNull { it.name == prefs.getString(KEY_RESTORE, null) }
        set(value) { prefs.edit { putString(KEY_RESTORE, value?.name) } }

    /**
     * Stores [target] and restarts the app, so every part (settings, captures, cache, workers) starts in the new
     * environment. Pending uploads of the other environment wait until it is chosen again (resumed at app start).
     */
    fun switchTo(target: AppEnvironment) {
        if (target == current) return
        prefs.edit(commit = true) { putString(KEY_ENV, target.name) } // written before the process exits below
        WorkManager.getInstance(context).cancelAllWorkByTag(UPLOAD_TAG)
        val launch = context.packageManager.getLaunchIntentForPackage(context.packageName) ?: return
        context.startActivity(Intent.makeRestartActivityTask(launch.component))
        Runtime.getRuntime().exit(0)
    }

    private companion object {
        const val KEY_ENV = "environment"
        const val KEY_ALLOWED = "switchAllowed"
        const val KEY_RESTORE = "restoreKeyFor"
        const val UPLOAD_TAG = "upload"
    }
}
