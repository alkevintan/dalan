package com.aktivesolutions.dalan.data

import com.aktivesolutions.dalan.ui.TestApp
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class, sdk = [30])
class LinkLookupTest {
    @Test fun answers() {
        assertEquals("UCBJ", LinkLookup.parse("""{"endpoint":{"browseEndpoint":{"browseId":"UCBJ","params":"x"}}}"""))
        assertNull("not a channel", LinkLookup.parse("""{"endpoint":{"browseEndpoint":{"browseId":"FEtrending"}}}"""))
        assertNull(LinkLookup.parse("""{"endpoint":{"urlEndpoint":{"url":"https://www.youtube.com/"}}}"""))
        assertNull(LinkLookup.parse("{}"))
    }

    @Test fun theAddressIsEscaped() {
        val url = "https://www.youtube.com/@a\",\"x\":\"b"
        val sent = JSONObject(LinkLookup.request(url))
        assertEquals(url, sent.getString("url"))
        assertEquals(2, sent.length())
    }
}
