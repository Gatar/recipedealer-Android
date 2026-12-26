package com.gatar.recipedealer.settings

import android.content.Context
import androidx.core.content.edit
import com.gatar.recipedealer.BuildConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

/** The app's colors: SYSTEM is the original look (wallpaper colors, system light / dark); the others are fixed. */
enum class ColorTheme { SYSTEM, LIGHT, DARK, KITCHEN }

/**
 * Recipe detail layout (user, 2026-12-02), both on the recipe cards:
 * [TITLE_BESIDE_PHOTO] title 1/3 + photo 2/3, then ingredients, steps (the original tablet view, the tablet default);
 * [TITLE_ABOVE_PHOTO] one column: title, photo, ingredients, steps (the phone default).
 * A third one, ingredients beside the photo, was tried and dropped the same day (looked bad); a stored value of it
 * reads as "not chosen".
 */
enum class DetailLayout {
    TITLE_BESIDE_PHOTO, TITLE_ABOVE_PHOTO;

    val next get() = entries[(ordinal + 1) % entries.size]

    companion object {
        /** Before the user picks one: by screen width, like the main screen. */
        fun default(wide: Boolean) = if (wide) TITLE_BESIDE_PHOTO else TITLE_ABOVE_PHOTO
    }
}

/**
 * Text size of the recipe detail, changed with a pinch on it (user, 2026-12-26). [NORMAL], the size from before, is
 * the smallest. [scale]: of the running text; headings grow less (`Typography.scaledFor`).
 */
enum class DetailTextSize(val scale: Float) {
    NORMAL(1f), LARGE(1.25f), LARGEST(1.5f);

    /** [steps] sizes up (or down, when negative), stopping at the ends. */
    fun step(steps: Int) = entries[(ordinal + steps).coerceIn(entries.indices)]
}

data class AppSettings(
    /** Backend base URL: the chosen environment's server (blank → local sender, only in tests). */
    val baseUrl: String = "",
    /** Production or stage ([AppEnvironment]); fixed for the process, switching restarts the app. */
    val environment: AppEnvironment = AppEnvironment.PROD,
    /** Device token of a Session (or an admin enrollment); blank → no Authorization header. Not shown. */
    val token: String = "",
    /** This device's person as the server spells it (from `GET /v1/me`); blank until it was loaded once. */
    val personName: String = "",
    /** This device's name on the server. */
    val deviceName: String = "",
    /** The household's name, for "Nie należysz już do domu „…”" once the token is dead. */
    val householdName: String = "",
    /**
     * The household whose recipes the local cache holds; blank on installs from before households (all of them in the
     * default household). A login into another household empties the cache.
     */
    val householdId: String = "",
    /** The household's recipe limit from the last `GET /v1/me` (samples not counted); null = no limit or not known. */
    val recipeLimit: Int? = null,
    /** The server rejected [token] (401): the welcome screen opens until a new login. */
    val authRejected: Boolean = false,
    /** With [authRejected]: the reason of a 401 `device_revoked` ([com.gatar.recipedealer.api.RevokeReasons]); blank otherwise. */
    val revokedReason: String = "",
    /** With [revokedReason] `household_paused`: until when the owner can restore the deleted household (ISO time). */
    val restorableUntil: String = "",
    /**
     * "Pomiń" on the welcome screen: preview mode without an account (accounts plan §3); the welcome screen does not
     * open by itself again until a login ends (a dead token still opens it).
     */
    val welcomeSkipped: Boolean = false,
    /**
     * The first start looked for a restore key of an old phone (accounts plan §6) in this environment; it does not
     * look again (a login, "Pomiń" and every definite answer set it).
     */
    val restoreChecked: Boolean = false,
    /** Share → toast + notification (default); off → the capture screen opens in the app. */
    val backgroundMode: Boolean = true,
    /** Recipe detail layout last chosen with the icon on the detail; null = [DetailLayout.default] for the screen width. */
    val detailLayout: DetailLayout? = null,
    /** Recipe cards in the color theme's colors; off = the kitchen look (white page, ecru cards, also when dark). */
    val detailThemed: Boolean = false,
    /** Text size of the recipe detail, last chosen with a pinch; one for all recipes on this device. */
    val detailTextSize: DetailTextSize = DetailTextSize.NORMAL,
    /** The tag column next to the recipe list. */
    val tagColumn: Boolean = true,
    /**
     * Recipe list layout: 0 = list, 1–3 = grid of photo cards with that many columns (3 only on a wide screen);
     * null = never chosen: the screen's widest grid (2 on a phone, 3 on a tablet).
     */
    val listColumns: Int? = null,
    val colorTheme: ColorTheme = ColorTheme.SYSTEM,
    /** Uploads ask the server to translate a new recipe into the device language (header `Translate-To`). */
    val translateNew: Boolean = true,
) {
    val hasBackend get() = baseUrl.isNotBlank()

    /** Most grid columns the screen offers: 3 only on a wide screen (tablet). */
    fun maxListColumns(wide: Boolean) = if (wide) 3 else 2

    /** [listColumns] limited to what the screen offers (a tablet's 3 falls back to 2 on a phone). */
    fun effectiveListColumns(wide: Boolean) = (listColumns ?: maxListColumns(wide)).coerceIn(0, maxListColumns(wide))

    fun detailLayout(wide: Boolean) = detailLayout ?: DetailLayout.default(wide)

    /** The language a new recipe is translated into, or null when the setting is off. */
    val translateTo: String? get() = if (translateNew) deviceLanguage() else null

    /** No usable token: the app asks for a login. */
    val needsLogin get() = token.isBlank() || authRejected

    /** A device token: the app may talk to the server (preview mode before a login sends nothing, plan §3). */
    val signedIn get() = token.isNotBlank()

    /** The welcome screen opens by itself: a dead token, or no token and "Pomiń" not chosen. */
    val showWelcome get() = authRejected || (token.isBlank() && !welcomeSkipped)

    companion object {
        /** The production server, fixed per release (stage: [AppEnvironment.STAGE]; see `app/build.gradle.kts`). */
        const val SERVER_URL = BuildConfig.SERVER_URL

        /** The household of every user from before households (backend V19). */
        const val DEFAULT_HOUSEHOLD_ID = "00000000-0000-7000-8000-000000000001"

        /** ISO 639 code of the device language, e.g. `pl`. */
        fun deviceLanguage(): String = Locale.getDefault().language

        /** The device language in itself, e.g. "polski". */
        fun deviceLanguageName(): String = Locale.getDefault().let { it.getDisplayLanguage(it) }
    }
}

/**
 * Plain SharedPreferences (excluded from backups: allowBackup=false). Device settings stay in `settings`; the login
 * (token, user, device name, household, rejection) is kept per environment ([AppEnvironment.sessionPrefs]), so
 * production's login is untouched while stage is in use.
 */
class SettingsRepository(context: Context, private val environment: AppEnvironment = AppEnvironment.PROD) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val session = context.getSharedPreferences(environment.sessionPrefs, Context.MODE_PRIVATE)
    private val _settings = MutableStateFlow(read())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()
    val current get() = _settings.value

    @Synchronized
    fun update(change: (AppSettings) -> AppSettings) {
        val s = change(current)
        session.edit(commit = true) {
            putString(TOKEN, s.token.trim())
            putString(USER_NAME, s.personName)
            putString(HOUSEHOLD_NAME, s.householdName)
            putString(REVOKED_REASON, s.revokedReason)
            putString(RESTORABLE_UNTIL, s.restorableUntil)
            putString(DEVICE_NAME, s.deviceName.trim())
            putString(HOUSEHOLD_ID, s.householdId)
            s.recipeLimit?.let { putInt(RECIPE_LIMIT, it) } ?: remove(RECIPE_LIMIT)
            putBoolean(AUTH_REJECTED, s.authRejected)
            putBoolean(WELCOME_SKIPPED, s.welcomeSkipped)
            putBoolean(RESTORE_CHECKED, s.restoreChecked)
        }
        prefs.edit {
            putBoolean(BACKGROUND, s.backgroundMode)
            remove(AUTO_SEND)
            putString(DETAIL_LAYOUT, s.detailLayout?.name)
            putBoolean(DETAIL_THEMED, s.detailThemed)
            putString(DETAIL_TEXT_SIZE, s.detailTextSize.name)
            remove(TABLET_VIEW) // carried over into detailLayout by read()
            putBoolean(TAG_COLUMN, s.tagColumn)
            s.listColumns?.let { putInt(LIST_COLUMNS, it) } ?: remove(LIST_COLUMNS)
            putString(COLOR_THEME, s.colorTheme.name)
            putBoolean(TRANSLATE_NEW, s.translateNew)
        }
        _settings.value = read()
    }

    private fun read() = AppSettings(
        // not a setting any more (user, 2026-11-25): the stored `baseUrl` of older versions is ignored
        baseUrl = environment.url,
        environment = environment,
        token = session.getString(TOKEN, "").orEmpty(),
        personName = session.getString(USER_NAME, "").orEmpty(),
        householdName = session.getString(HOUSEHOLD_NAME, "").orEmpty(),
        revokedReason = session.getString(REVOKED_REASON, "").orEmpty(),
        restorableUntil = session.getString(RESTORABLE_UNTIL, "").orEmpty(),
        deviceName = session.getString(DEVICE_NAME, "").orEmpty(),
        householdId = session.getString(HOUSEHOLD_ID, "").orEmpty(),
        recipeLimit = if (session.contains(RECIPE_LIMIT)) session.getInt(RECIPE_LIMIT, 0) else null,
        authRejected = session.getBoolean(AUTH_REJECTED, false),
        welcomeSkipped = session.getBoolean(WELCOME_SKIPPED, false),
        restoreChecked = session.getBoolean(RESTORE_CHECKED, false),
        backgroundMode = prefs.getBoolean(BACKGROUND, true),
        detailLayout = readDetailLayout(),
        detailThemed = prefs.getBoolean(DETAIL_THEMED, false),
        detailTextSize = DetailTextSize.entries.firstOrNull { it.name == prefs.getString(DETAIL_TEXT_SIZE, null) } ?: DetailTextSize.NORMAL,
        tagColumn = prefs.getBoolean(TAG_COLUMN, true),
        listColumns = if (prefs.contains(LIST_COLUMNS)) prefs.getInt(LIST_COLUMNS, 0) else null,
        colorTheme = ColorTheme.entries.firstOrNull { it.name == prefs.getString(COLOR_THEME, null) } ?: ColorTheme.SYSTEM,
        translateNew = prefs.getBoolean(TRANSLATE_NEW, true),
    )

    /** Older versions stored only `tabletView`: on means the user chose the tablet layout, off = the default. */
    private fun readDetailLayout(): DetailLayout? =
        prefs.getString(DETAIL_LAYOUT, null)?.let { name -> DetailLayout.entries.firstOrNull { it.name == name } }
            ?: DetailLayout.TITLE_BESIDE_PHOTO.takeIf { prefs.getBoolean(TABLET_VIEW, false) }

    private companion object {
        const val TOKEN = "token"
        /** The person's name (the user's name before the accounts rebuild). */
        const val USER_NAME = "userName"
        const val HOUSEHOLD_NAME = "householdName"
        const val REVOKED_REASON = "revokedReason"
        const val RESTORABLE_UNTIL = "restorableUntil"
        const val DEVICE_NAME = "deviceName"
        const val HOUSEHOLD_ID = "householdId"
        const val RECIPE_LIMIT = "recipeLimit"
        const val AUTH_REJECTED = "authRejected"
        const val WELCOME_SKIPPED = "welcomeSkipped"
        const val RESTORE_CHECKED = "restoreChecked"
        const val BACKGROUND = "backgroundMode"
        /** Removed 2026-12-02 (every usable capture is sent): only cleared from older versions' prefs. */
        const val AUTO_SEND = "autoSend"
        /** Read only, to carry an older version's choice over ([readDetailLayout]). */
        const val TABLET_VIEW = "tabletView"
        const val DETAIL_LAYOUT = "detailLayout"
        const val DETAIL_THEMED = "detailThemed"
        const val DETAIL_TEXT_SIZE = "detailTextSize"
        const val TAG_COLUMN = "tagColumn"
        const val LIST_COLUMNS = "listColumns"
        const val COLOR_THEME = "colorTheme"
        const val TRANSLATE_NEW = "translateNew"
    }
}
