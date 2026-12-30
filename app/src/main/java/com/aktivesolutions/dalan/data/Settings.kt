package com.aktivesolutions.dalan.data

import android.content.Context
import android.content.SharedPreferences
import android.preference.PreferenceManager
import java.util.Locale

/** Typed view over the default shared preferences (the same file the settings screen edits). */
class Settings(context: Context) {
    val prefs: SharedPreferences = PreferenceManager.getDefaultSharedPreferences(context.applicationContext)

    val maxQuality: Int get() = prefs.getString("max_quality", "720")?.toIntOrNull() ?: 720
    val allow60fps: Boolean get() = prefs.getBoolean("allow_60fps", false)
    val preferVp9: Boolean get() = prefs.getBoolean("prefer_vp9", false)
    val backgroundPlay: Boolean get() = prefs.getBoolean("background_play", true)
    /** Picture-in-picture when the player is left while it plays. */
    val pip: Boolean get() = prefs.getBoolean("pip", true)
    val autoplayNext: Boolean get() = prefs.getBoolean("autoplay_next", true)

    /** BCP-47 language tag for content (YouTube `hl`); empty means the system language. */
    val contentLanguage: String get() = prefs.getString("content_language", "") ?: ""

    /** Country for content (YouTube `gl`); empty means the system country. */
    val contentCountry: String get() = prefs.getString("content_country", "") ?: ""

    /** Subscriptions shows the channels instead of their newest videos. */
    var subscriptionsAsChannels: Boolean
        get() = prefs.getBoolean("subscriptions_channels", false)
        set(v) { prefs.edit().putBoolean("subscriptions_channels", v).apply() }
    /** Videos watched here go to the account's watch history. */
    val saveHistory: Boolean get() = prefs.getBoolean("save_history", true)
    val autoUpdateCheck: Boolean get() = prefs.getBoolean("auto_update_check", true)

    /** "system" (default), "light" or "dark". */
    val themeMode: String get() = prefs.getString("theme", "system") ?: "system"

    /** "off", "system" or a BCP-47 language code. */
    var captionLang: String
        get() = prefs.getString("caption_lang", "off") ?: "off"
        set(v) { prefs.edit().putString("caption_lang", v).apply() }

    fun resolvedCaptionLang(): String? = when (val l = captionLang) {
        "off", "" -> null
        "system" -> Locale.getDefault().language
        else -> l
    }

    companion object {
        @Volatile private var instance: Settings? = null
        fun get(context: Context): Settings =
            instance ?: synchronized(this) { instance ?: Settings(context).also { instance = it } }
    }
}
