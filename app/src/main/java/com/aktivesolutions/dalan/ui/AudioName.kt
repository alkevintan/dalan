package com.aktivesolutions.dalan.ui

import android.content.Context
import com.aktivesolutions.dalan.R
import java.util.Locale

/** What people call an audio track. The library names it "de (dubbed-auto)", with a special hyphen in "en-US". */
internal fun audioName(c: Context, language: String): String {
    val code = language.substringBefore(" (").replace(Regex("[\u2010-\u2015]"), "-")
    val name = Locale.forLanguageTag(code).displayName.ifBlank { code }.replaceFirstChar { it.uppercase() }
    val kind = when (language.substringAfter(" (", "").removeSuffix(")")) {
        "original" -> R.string.audio_original
        "descriptive" -> R.string.audio_descriptive
        "dubbed-auto" -> R.string.audio_auto_dubbed
        else -> return name
    }
    return "$name (${c.getString(kind)})"
}
