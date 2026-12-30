package com.aktivesolutions.dalan.data

import com.aktivesolutions.dalan.ui.TestApp
import com.liskovsoft.mediaserviceinterfaces.data.SearchOptions as O
import com.liskovsoft.youtubeapi.search.SearchApiHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.URLDecoder
import java.util.Base64

@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class, sdk = [30])
class SearchFiltersTest {
    private fun params(options: Int) = Regex("\"params\":\"([^\"]*)\"").find(SearchApiHelper.getSearchQuery("x", options))?.groupValues?.get(1)
    private fun hex(options: Int) = Base64.getUrlDecoder().decode(URLDecoder.decode(params(options)!!, "UTF-8")).joinToString(" ") { "%02x".format(it) }

    /** Values that YouTube's own pages use. */
    @Test fun requestValues() {
        assertEquals("EgQIAhAB", params(O.UPLOAD_DATE_TODAY)); assertEquals("EgYIAxABGAI%3D", params(O.UPLOAD_DATE_THIS_WEEK or O.DURATION_OVER_20)); assertEquals("EgYIBBABGAM%3D", params(O.UPLOAD_DATE_THIS_MONTH or O.DURATION_BETWEEN_4_20))
        assertEquals("CAMSAhAB", params(O.SORT_BY_VIEW_COUNT))
        assertEquals("12 02 10 03", hex(O.TYPE_PLAYLIST)); assertEquals("12 02 40 01", hex(O.FEATURE_LIVE)); assertEquals("12 07 40 01 70 01 c8 01 01", hex(O.FEATURE_LIVE or O.FEATURE_4K or O.FEATURE_HDR))
        assertEquals("not in the library's table", "08 03 12 08 08 05 10 01 18 01 70 01", hex(O.UPLOAD_DATE_THIS_YEAR or O.DURATION_UNDER_4 or O.FEATURE_4K or O.SORT_BY_VIEW_COUNT))
        assertEquals("08 03 12 02 10 02", hex(O.TYPE_CHANNEL or O.SORT_BY_VIEW_COUNT))
        assertFalse("params" in SearchApiHelper.getSearchQuery("x", 0))
    }

    @Test fun onlyVideosHaveADateAndLength() {
        val f = SearchFilters(date = O.UPLOAD_DATE_TODAY, length = O.DURATION_OVER_20, features = O.FEATURE_4K or O.FEATURE_HDR, sort = O.SORT_BY_VIEW_COUNT)
        assertEquals(5, f.count)
        assertEquals(O.TYPE_CHANNEL or O.SORT_BY_VIEW_COUNT, f.copy(type = O.TYPE_CHANNEL).options)
        assertEquals(6, f.copy(type = O.TYPE_VIDEO).count)
        assertEquals(f, SearchFilters.restore(f.save())); assertEquals(SearchFilters(), SearchFilters.restore(null)); assertEquals(0, SearchFilters().options)
    }
}
