package com.liskovsoft.youtubeapi.browse.v2.gen

import com.google.gson.Gson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** DALAN: the tabs of a channel page, as YouTube's WEB client returned them on 2026-12-26 (in German: titles can't identify a tab). */
class DalanChannelTabsTest {
    private val tabs = listOf(
        "Übersicht" to "EghmZWF0dXJlZPIGBAoCMgA%3D", "Videos" to "EgZ2aWRlb3PyBgQKAjoA", "Shorts" to "EgZzaG9ydHPyBgUKA5oBAA%3D%3D",
        "Live" to "EgdzdHJlYW1z8gYECgJ6AA%3D%3D", "Sendungen" to "EgVzaG93c_IGBAoCYgA%3D", "Veröffentlichungen" to "EghyZWxlYXNlc_IGBQoDsgEA",
        "Podcasts" to "Eghwb2RjYXN0c_IGBQoDugEA", "Playlists" to "EglwbGF5bGlzdHPyBgoKCEIGCgIQaCIA", "Beiträge" to "EgVwb3N0c_IGBAoCSgA%3D",
        "Shop" to "EgVzdG9yZfIGBAoCGgA%3D",
    )

    private fun page(selected: String, content: String = "\"richGridRenderer\":{\"contents\":[]}"): BrowseResult {
        val list = tabs.joinToString { (title, params) ->
            val c = if (title == selected) ""","selected":true,"content":{$content}""" else ""
            """{"tabRenderer":{"title":"$title","endpoint":{"browseEndpoint":{"browseId":"UCx","params":"$params"}}$c}}"""
        }
        val search = """{"expandableTabRenderer":{"title":"Suchen","endpoint":{"browseEndpoint":{"browseId":"UCx","params":"EgZzZWFyY2jyBgQKAloA"}}}}"""
        return Gson().fromJson("""{"contents":{"twoColumnBrowseResultsRenderer":{"tabs":[$list,$search]}}}""", BrowseResult::class.java)
    }

    @Test fun onlyReadableTabsAreListed() =
        assertEquals(listOf("videos", "shorts", "streams", "releases", "podcasts", "playlists"), page("Videos").getChannelTabs().map { it.getChannelTabName() })

    @Test fun anotherTabThanAskedForIsNotTaken() {
        assertEquals("Shorts", page("Shorts").getLoadedChannelTab("shorts")?.getTitle())
        assertNull("YouTube answers with Home when there is no such tab", page("Übersicht").getLoadedChannelTab("shorts"))
        assertNull(page("Videos").getLoadedChannelTab("shorts"))
        assertNull(page("Übersicht").getLoadedChannelTab(null))
    }

    @Test fun playlistsSitInAGridInsideASection() {
        val lockup = """{"lockupViewModel":{"contentType":"LOCKUP_CONTENT_TYPE_PLAYLIST","contentId":"PLx"}}"""
        val p = page("Playlists", """"sectionListRenderer":{"contents":[{"itemSectionRenderer":{"contents":[{"gridRenderer":{"items":[$lockup,$lockup]}}]}}]}""")
        assertEquals(2, p.getLoadedChannelTab("playlists")?.getItems()?.size)
    }

    /** As returned on 2026-12-28: one section per result, then the token of the next page. */
    @Test fun searchResults() {
        val results = """{"itemSectionRenderer":{"contents":[{"videoRenderer":{"videoId":"a"}}]}},{"itemSectionRenderer":{"contents":[{"playlistRenderer":{"playlistId":"PLx"}}]}},
            {"continuationItemRenderer":{"continuationEndpoint":{"continuationCommand":{"token":"next"}}}}"""
        fun search(sections: String) = Gson().fromJson("""{"contents":{"twoColumnBrowseResultsRenderer":{"tabs":[{"tabRenderer":{"title":"Videos","endpoint":{"browseEndpoint":{"browseId":"UCx","params":"EgZ2aWRlb3PyBgQKAjoA"}}}},
            {"expandableTabRenderer":{"title":"Suchen","selected":true,"endpoint":{"browseEndpoint":{"browseId":"UCx","params":"EgZzZWFyY2jyBgQKAloA"}},"content":{"sectionListRenderer":{"contents":[$sections]}}}}]}}}""", BrowseResult::class.java)
        val tab = search(results).getChannelSearchTab()
        assertEquals(2, tab?.getItems()?.size)
        assertEquals("next", tab?.getContinuationToken())
        val none = search("""{"itemSectionRenderer":{"contents":[{"messageRenderer":{"text":{"runs":[{"text":"no content"}]}}}]}}""").getChannelSearchTab()
        assertNull(none?.getContinuationToken())
        assertNull("a channel without search answers with Home", page("Übersicht").getChannelSearchTab())
    }

    @Test fun pageWithoutTabs() = assertEquals(0, Gson().fromJson("{}", BrowseResult::class.java).getChannelTabs().size)
}
