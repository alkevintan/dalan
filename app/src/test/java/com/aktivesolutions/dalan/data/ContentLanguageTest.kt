package com.aktivesolutions.dalan.data

import com.liskovsoft.googlecommon.common.locale.LocaleManager
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ContentLanguageTest {
    @After fun tearDown() = ContentLanguage.apply("", "")

    @Test fun countryOutlivesUnhold() {
        ContentLanguage.apply("", "JP")
        assertEquals("JP", LocaleManager.instance().country)
        LocaleManager.unhold()
        assertEquals("JP", LocaleManager.instance().country)
        ContentLanguage.apply("", "")
        val system = java.util.Locale.getDefault().country
        assertEquals(ContentLanguage.countryOverride("", system) ?: system, LocaleManager.instance().country)
    }

    @Test fun feedsReloadOncePerChange() {
        ContentLanguage.apply("de", "JP")
        val v = ContentLanguage.version
        ContentLanguage.apply("de", "JP"); assertEquals(v, ContentLanguage.version)
        ContentLanguage.apply("de", "US"); assertEquals(v + 1, ContentLanguage.version)
        ContentLanguage.apply("fr", "US"); assertEquals(v + 2, ContentLanguage.version)
    }

    @Test fun systemCountryIsReplacedOnlyWhenYouTubeLacksIt() {
        assertNull(ContentLanguage.countryOverride("", "PH"))
        assertNull(ContentLanguage.countryOverride("", ""))
        assertEquals("GB", ContentLanguage.countryOverride("", "AQ"))
        assertEquals("JP", ContentLanguage.countryOverride("JP", "AQ"))
    }

    @Test fun everyCountryHasAName() {
        val l = ContentLanguage.labelledCountries()
        assertEquals(109, l.map { it.first }.toSet().size)
        assertTrue(l.all { it.second.isNotBlank() && it.second != it.first })
    }

    @Test fun labelsAreNonBlankAndCoverEveryTag() {
        val l = ContentLanguage.labelled()
        assertEquals(ContentLanguage.TAGS.toSet(), l.map { it.first }.toSet())
        assertTrue(l.all { it.second.isNotBlank() })
    }

    @Test fun labelIsOwnLanguageName() {
        val m = ContentLanguage.labelled(listOf("de", "fr")).toMap()
        assertEquals("Deutsch", m["de"])
        assertEquals("Français", m["fr"])
    }
}
