package com.aktivesolutions.dalan.ui

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import com.aktivesolutions.dalan.R
import com.aktivesolutions.dalan.util.VideoUrlParser

/** Has no screen of its own: opens what a YouTube link, or a text with one in it, leads to. */
class LinkActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val link = when (intent.action) {
            Intent.ACTION_VIEW -> VideoUrlParser.parseLink(intent.dataString)
            Intent.ACTION_SEND -> VideoUrlParser.parseLinkFromText(intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString())
            else -> null
        }
        if (link != null) Nav.openLink(this, link) else Toast.makeText(this, R.string.link_unsupported, Toast.LENGTH_SHORT).show()
        finish() // before onResume: the theme has no window
    }
}
