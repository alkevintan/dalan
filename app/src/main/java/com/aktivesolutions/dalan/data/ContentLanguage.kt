package com.aktivesolutions.dalan.data

import com.liskovsoft.googlecommon.common.locale.LocaleManager
import java.text.Collator
import java.util.Locale

/**
 * Applies the content language and country preferences to the vendored parser, which reads both from [LocaleManager] on every request (the
 * overrides outlive unhold()). The language steers all content. The country steers the Gaming, News, Live and Sports feeds (checked December
 * 2026); search and Music mostly follow the network location.
 */
object ContentLanguage {
    /** Common YouTube `hl` values offered in Settings. */
    val TAGS = listOf(
        "en", "en-GB", "es", "es-419", "pt", "pt-PT", "fr", "de", "it", "nl", "pl", "ru", "uk", "tr",
        "ar", "hi", "id", "ms", "fil", "vi", "th", "ja", "ko", "zh-CN", "zh-TW", "zh-HK", "sv", "da",
        "no", "fi", "cs", "el", "he", "hu", "ro", "bn", "ta", "te", "ur", "fa",
    )

    /** The countries YouTube has its own version for. */
    val COUNTRIES = listOf(
        "AE", "AR", "AT", "AU", "AZ", "BA", "BD", "BE", "BG", "BH", "BO", "BR", "BY", "CA", "CH", "CL", "CO", "CR", "CY", "CZ",
        "DE", "DK", "DO", "DZ", "EC", "EE", "EG", "ES", "FI", "FR", "GB", "GE", "GH", "GR", "GT", "HK", "HN", "HR", "HU", "ID",
        "IE", "IL", "IN", "IQ", "IS", "IT", "JM", "JO", "JP", "KE", "KH", "KR", "KW", "KZ", "LA", "LB", "LI", "LK", "LT", "LU",
        "LV", "LY", "MA", "ME", "MK", "MT", "MX", "MY", "NG", "NI", "NL", "NO", "NP", "NZ", "OM", "PA", "PE", "PG", "PH", "PK",
        "PL", "PR", "PT", "PY", "QA", "RO", "RS", "RU", "SA", "SE", "SG", "SI", "SK", "SN", "SV", "TH", "TN", "TR", "TW", "TZ",
        "UA", "UG", "US", "UY", "VE", "VN", "YE", "ZA", "ZW",
    )

    /** Stands in for a system country YouTube has no version for. */
    private const val FALLBACK_COUNTRY = "GB"

    /** Bumped when the language or country changes: screens compare it in onResume to know when to reload their feeds. */
    @Volatile var version: Int = 0
        private set

    @Volatile private var applied: Pair<String, String>? = null

    /** [tag] is a BCP-47 language tag, or empty for the system language. [country] is one of [COUNTRIES], or empty for the system country. */
    @Synchronized
    fun apply(tag: String, country: String) {
        LocaleManager.setLanguageOverride(tag.ifEmpty { null }) // survives LocaleManager.unhold(); null = system language
        LocaleManager.setCountryOverride(null)
        LocaleManager.setCountryOverride(countryOverride(country, LocaleManager.instance().country))
        val now = tag to country
        if (applied != null && applied != now) version++
        applied = now
    }

    /** Null: send the system's country. */
    internal fun countryOverride(chosen: String, system: String?): String? = when {
        chosen.isNotEmpty() -> chosen
        system.isNullOrEmpty() || system in COUNTRIES -> null
        else -> FALLBACK_COUNTRY
    }

    /** Country code to its name in the system language, sorted by name. */
    fun labelledCountries(): List<Pair<String, String>> {
        val collator = Collator.getInstance()
        return COUNTRIES.map { it to Locale("", it).displayCountry }.sortedWith { a, b -> collator.compare(a.second, b.second) }
    }

    /** Tag to its own-language display name (capitalised, tag as fallback), sorted by that name. */
    fun labelled(tags: List<String> = TAGS): List<Pair<String, String>> {
        val collator = Collator.getInstance()
        return tags
            .map { tag ->
                val l = Locale.forLanguageTag(tag)
                val name = l.getDisplayName(l).replaceFirstChar { it.uppercase(l) }
                tag to name.ifBlank { tag }
            }
            .sortedWith { a, b -> collator.compare(a.second, b.second) }
    }
}
