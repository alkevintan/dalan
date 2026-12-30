package com.aktivesolutions.dalan.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VideoUrlParserTest {
    private val id = "dQw4w9WgXcQ"

    @Test fun watchUrl() = assertEquals(ParsedVideo(id, 0), VideoUrlParser.parse("https://www.youtube.com/watch?v=$id"))
    @Test fun watchUrlNoScheme() = assertEquals(ParsedVideo(id, 0), VideoUrlParser.parse("youtube.com/watch?v=$id"))
    @Test fun mobile() = assertEquals(ParsedVideo(id, 0), VideoUrlParser.parse("https://m.youtube.com/watch?v=$id&feature=share"))
    @Test fun music() = assertEquals(ParsedVideo(id, 0), VideoUrlParser.parse("https://music.youtube.com/watch?v=$id"))
    @Test fun short() = assertEquals(ParsedVideo(id, 0), VideoUrlParser.parse("https://youtu.be/$id"))
    @Test fun shortWithSi() = assertEquals(ParsedVideo(id, 0), VideoUrlParser.parse("https://youtu.be/$id?si=abc"))
    @Test fun shorts() = assertEquals(ParsedVideo(id, 0), VideoUrlParser.parse("https://www.youtube.com/shorts/$id"))
    @Test fun embed() = assertEquals(ParsedVideo(id, 0), VideoUrlParser.parse("https://www.youtube.com/embed/$id"))
    @Test fun live() = assertEquals(ParsedVideo(id, 0), VideoUrlParser.parse("https://www.youtube.com/live/$id?feature=share"))
    @Test fun idNotFirstParam() = assertEquals(ParsedVideo(id, 0), VideoUrlParser.parse("https://www.youtube.com/watch?list=PL123&v=$id&index=2"))

    @Test fun timestampSeconds() = assertEquals(90, VideoUrlParser.parse("https://youtu.be/$id?t=90")!!.startSeconds)
    @Test fun timestampSecondsSuffix() = assertEquals(90, VideoUrlParser.parse("https://youtu.be/$id?t=90s")!!.startSeconds)
    @Test fun timestampMinSec() = assertEquals(90, VideoUrlParser.parse("https://www.youtube.com/watch?v=$id&t=1m30s")!!.startSeconds)
    @Test fun timestampHms() = assertEquals(3723, VideoUrlParser.parse("https://www.youtube.com/watch?v=$id&t=1h2m3s")!!.startSeconds)
    @Test fun timestampStartParam() = assertEquals(42, VideoUrlParser.parse("https://www.youtube.com/embed/$id?start=42")!!.startSeconds)
    @Test fun timestampFragment() = assertEquals(30, VideoUrlParser.parse("https://www.youtube.com/watch?v=$id#t=30")!!.startSeconds)
    @Test fun badTimestampIgnored() = assertEquals(0, VideoUrlParser.parse("https://youtu.be/$id?t=abc")!!.startSeconds)

    @Test fun garbage() {
        assertNull(VideoUrlParser.parse(null))
        assertNull(VideoUrlParser.parse(""))
        assertNull(VideoUrlParser.parse("   "))
        assertNull(VideoUrlParser.parse("hello world"))
        assertNull(VideoUrlParser.parse("https://example.com/watch?v=$id"))
        assertNull(VideoUrlParser.parse("https://www.youtube.com/"))
        assertNull(VideoUrlParser.parse("https://www.youtube.com/watch?v=short"))
        assertNull(VideoUrlParser.parse("https://www.youtube.com/watch"))
        assertNull(VideoUrlParser.parse("https://www.youtube.com/channel/UCabcdefghijklmnopqrstuv"))
        assertNull(VideoUrlParser.parse("https://evil.com/?u=https://youtu.be/$id"))
        assertNull(VideoUrlParser.parse("://::::"))
    }

    @Test fun fromSharedText() {
        assertEquals(YouTubeLink.Video(ParsedVideo(id, 5)), VideoUrlParser.parseLinkFromText("Check this out: https://youtu.be/$id?t=5 so good"))
        assertEquals(YouTubeLink.Video(ParsedVideo(id, 0)), VideoUrlParser.parseLinkFromText("https://www.youtube.com/watch?v=$id"))
        assertNull(VideoUrlParser.parseLinkFromText("no link here"))
        assertNull(VideoUrlParser.parseLinkFromText(null))
    }

    private val channel = "UCBJycsmduvYEL83R_U4JriQ"

    @Test fun channelLinks() {
        val byId = YouTubeLink.Channel(channel)
        assertEquals(byId, VideoUrlParser.parseLink("https://www.youtube.com/channel/$channel"))
        assertEquals(byId, VideoUrlParser.parseLink("https://m.youtube.com/channel/$channel/videos?view=0"))
        assertEquals(YouTubeLink.NamedChannel("@mkbhd"), VideoUrlParser.parseLink("https://www.youtube.com/@mkbhd"))
        assertEquals(YouTubeLink.NamedChannel("@mkbhd"), VideoUrlParser.parseLink("youtube.com/@mkbhd/shorts?si=x"))
        assertEquals("https://www.youtube.com/c/veritasium", (VideoUrlParser.parseLink("https://www.youtube.com/c/veritasium/about") as YouTubeLink.NamedChannel).url)
        assertEquals("veritasium", (VideoUrlParser.parseLink("https://www.youtube.com/user/veritasium") as YouTubeLink.NamedChannel).name)
        for (bad in listOf("channel/", "channel/UCshort", "channel/../x", "@", "c/", "user", "feed/subscriptions")) assertNull(bad, VideoUrlParser.parseLink("https://www.youtube.com/$bad"))
        assertNull(VideoUrlParser.parseLink("https://example.com/@mkbhd"))
        assertNull(VideoUrlParser.parseLink("https://youtube.com.example.com/@mkbhd"))
    }

    @Test fun handlesOfEveryKind() {
        fun path(url: String) = (VideoUrlParser.parseLinkFromText(url) as? YouTubeLink.NamedChannel)?.path
        assertEquals("@mkbhd", path("https://www.youtube.com/%40mkbhd"))
        for (end in listOf("!", ":", "]", "*", "?", "\u201D", "\u3002", "...", ")!")) assertEquals(end, "@mkbhd", path("See https://youtube.com/@mkbhd$end"))
        assertEquals("@\u0939\u093F\u0928\u094D\u0926\u0940", path("(https://youtube.com/@\u0939\u093F\u0928\u094D\u0926\u0940)")) // ends in a vowel sign
        assertEquals("@%E3%83%92", path("https://www.youtube.com/@%E3%83%92"))
        assertEquals("@a_b-", path("https://www.youtube.com/@a_b-"))
        assertNull(path("notyoutube.com/@mkbhd")); assertNull(path("https://my-youtube.com/@mkbhd"))
        assertEquals("@mkbhd", path("at www.youtube.com/@mkbhd"))
    }

    @Test fun playlistLinks() {
        assertEquals(YouTubeLink.Playlist("PLabc-123_x"), VideoUrlParser.parseLink("https://www.youtube.com/playlist?list=PLabc-123_x&si=y"))
        assertNull(VideoUrlParser.parseLink("https://www.youtube.com/playlist"))
        assertNull(VideoUrlParser.parseLink("https://www.youtube.com/playlist?list=a%22b"))
        assertEquals("a video of a playlist plays", YouTubeLink.Video(ParsedVideo(id)), VideoUrlParser.parseLink("https://www.youtube.com/watch?v=$id&list=PLabc"))
    }

    @Test fun everySharedLinkOpens() {
        assertEquals(YouTubeLink.Channel(channel), VideoUrlParser.parseLink(ShareLinks.channel(channel)))
        assertEquals(YouTubeLink.Playlist("PLabcdefghijk"), VideoUrlParser.parseLink(ShareLinks.playlist("VLPLabcdefghijk")))
        assertEquals(YouTubeLink.Video(ParsedVideo(id, 9)), VideoUrlParser.parseLink(ShareLinks.video(id, 9)))
    }

    @Test fun linksInSharedText() {
        assertEquals(YouTubeLink.NamedChannel("@mkbhd"), VideoUrlParser.parseLinkFromText("Look: https://www.youtube.com/@mkbhd, he is good"))
        assertEquals("links that lead nowhere are passed over", YouTubeLink.Video(ParsedVideo(id)), VideoUrlParser.parseLinkFromText("https://www.youtube.com/feed/you https://youtu.be/$id"))
    }
}
