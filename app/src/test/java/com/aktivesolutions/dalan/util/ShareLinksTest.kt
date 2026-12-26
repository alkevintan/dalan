package com.aktivesolutions.dalan.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ShareLinksTest {
    @Test fun videoLinksOpenInDalanAgain() {
        assertEquals("https://youtu.be/j440-D5JhjI", ShareLinks.video("j440-D5JhjI"))
        assertEquals(ParsedVideo("j440-D5JhjI", 116), VideoUrlParser.parse(ShareLinks.video("j440-D5JhjI", 116)))
    }

    @Test fun channelsAndPlaylists() {
        assertEquals("https://www.youtube.com/channel/UCSJ4gkVC6NrvII8umztf0Ow", ShareLinks.channel("UCSJ4gkVC6NrvII8umztf0Ow"))
        assertEquals("https://www.youtube.com/playlist?list=PL6NdkXsPL07KN01gH2vucrHCEyyNmVEx4", ShareLinks.playlist("VLPL6NdkXsPL07KN01gH2vucrHCEyyNmVEx4"))
        assertEquals("https://www.youtube.com/playlist?list=OLAK5uy_nI4Vz_n2kDM2J6kRkAYVNj-8ABWQr91F8", ShareLinks.playlist("OLAK5uy_nI4Vz_n2kDM2J6kRkAYVNj-8ABWQr91F8"))
    }

    @Test fun nothingForPrivateOrOddIds() {
        for (id in listOf(null, "", "WL", "LL", "LM", "VLWL", "VLLL", "RDj440-D5JhjI", "RDMM", "1", "PL123&list=x456789", "FEhistory")) assertNull("$id", ShareLinks.playlist(id))
        for (id in listOf(null, "", "short", "j440-D5Jhj&", "j440-D5JhjI1")) assertNull("$id", ShareLinks.video(id))
        for (id in listOf(null, "UCx", "@lofigirl", "VLPL718D16542AE44430", "FEmusic")) assertNull("$id", ShareLinks.channel(id))
    }
}
