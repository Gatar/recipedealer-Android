package com.gatar.recipedealer.settings

import android.app.Activity
import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import androidx.core.content.edit
import java.util.Locale

/**
 * The app's language: the device language by default (a language the app does not have falls back to British
 * English, `values/`), or one chosen in Settings → General. Android 13+ keeps the choice itself (per-app language,
 * also in the system settings via `res/xml/locales_config.xml`); Android 11–12 keeps it in our preferences and every
 * activity wraps its context ([wrap]).
 */
object AppLanguage {

    /**
     * Languages the app has texts for, as BCP 47 tags (same list as `locales_config.xml`). Resource folders differ
     * for a few: Indonesian is `in` (Android's legacy code, as its own locales report it), `zh-CN` → `values-zh-rCN`, `ro-MD` uses `values-ro`.
     */
    val TAGS = listOf(
        "en-GB", "en-US", "pl", "de", "fr", "es", "it", "pt", "nl", "da", "sv", "nb", "fi", "et", "lv", "lt",
        "cs", "sk", "hu", "ro", "ro-MD", "bg", "hr", "sr", "sq", "el", "tr", "uk", "be", "kk", "ky", "tg", "uz",
        "cy", "ar", "fa", "ur", "hi", "zh-CN", "ja", "ko", "th", "vi", "ms", "in", "tl", "mg", "sw",
    )

    private const val PREFS = "app_language"
    private const val KEY = "tag"

    /** The chosen tag, or null for the device language. */
    fun selected(context: Context): String? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.getSystemService(LocaleManager::class.java).applicationLocales.toLanguageTags().ifEmpty { null }
        } else {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)
        }

    /** Switches the language (null = device language); the activity shows it at once. */
    fun select(activity: Activity, tag: String?) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            // the system recreates the activities
            activity.getSystemService(LocaleManager::class.java).applicationLocales =
                if (tag == null) LocaleList.getEmptyLocaleList() else LocaleList.forLanguageTags(tag)
            return
        }
        activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit { putString(KEY, tag) }
        Locale.setDefault(tag?.let(Locale::forLanguageTag) ?: systemLocale())
        // the application context serves notifications and background texts
        val app = activity.applicationContext
        @Suppress("DEPRECATION")
        app.resources.updateConfiguration(configured(app.resources.configuration, tag), app.resources.displayMetrics)
        // Not at once: the picker's dropdown is still closing. Recreated during its exit animation, the popup window
        // stayed EXITING and kept the window focus, so the next touch or Back ended in an ANR (Android 12, D5-7).
        activity.window.decorView.postDelayed({
            if (!activity.isFinishing && !activity.isDestroyed) activity.recreate()
        }, RECREATE_DELAY_MS)
    }

    private const val RECREATE_DELAY_MS = 400L

    /** Android 11–12: the context with the chosen language (activities' and the application's `attachBaseContext`). */
    fun wrap(base: Context): Context {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return base
        val tag = base.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null) ?: return base
        Locale.setDefault(Locale.forLanguageTag(tag))
        return base.createConfigurationContext(configured(base.resources.configuration, tag))
    }

    /** Android 11–12 with a chosen language: its layout direction (null: the system's is right). */
    fun layoutDirection(context: Context): androidx.compose.ui.unit.LayoutDirection? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return null
        val tag = selected(context)
        val locale = tag?.let(Locale::forLanguageTag) ?: systemLocale()
        return if (android.text.TextUtils.getLayoutDirectionFromLocale(locale) == android.view.View.LAYOUT_DIRECTION_RTL)
            androidx.compose.ui.unit.LayoutDirection.Rtl else androidx.compose.ui.unit.LayoutDirection.Ltr
    }

    /** The language's own name, e.g. "Deutsch", "English (United Kingdom)". */
    fun displayName(tag: String): String {
        val locale = Locale.forLanguageTag(tag)
        return locale.getDisplayName(locale).replaceFirstChar { it.titlecase(locale) }
    }

    private fun configured(base: Configuration, tag: String?): Configuration = Configuration(base).apply {
        setLocales(if (tag == null) LocaleList(systemLocale()) else LocaleList.forLanguageTags(tag))
        // setLocales leaves the layout direction as it was: Arabic stayed left-to-right on Android 11-12 (D5-11)
        setLayoutDirection(locales[0])
    }

    private fun systemLocale(): Locale = android.content.res.Resources.getSystem().configuration.locales[0]
}
