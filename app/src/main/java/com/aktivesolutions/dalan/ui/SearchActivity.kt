package com.aktivesolutions.dalan.ui

import android.app.Activity
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.aktivesolutions.dalan.R
import com.aktivesolutions.dalan.data.Filters
import com.aktivesolutions.dalan.data.Repo
import com.aktivesolutions.dalan.data.SearchFilters
import com.google.android.material.R as MR
import com.google.android.material.button.MaterialButton
import io.reactivex.disposables.Disposable

/**
 * Search results with infinite scroll. The query stays editable in the search bar.
 * With EXTRA_CHANNEL_ID it searches that channel, and starts with the editor open when there is no query yet.
 */
class SearchActivity : ThemedActivity() {
    private lateinit var feed: FeedView
    private lateinit var search: SearchField
    private lateinit var mini: MiniPlayer
    private var query = ""
    private var channelId: String? = null
    private var action: Disposable? = null
    private var filters = SearchFilters()
    private var filterBtn: MaterialButton? = null
    private var filtersSeen = Filters.version

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        query = savedInstanceState?.getString(EXTRA_QUERY) ?: intent.getStringExtra(EXTRA_QUERY) ?: ""
        channelId = intent.getStringExtra(EXTRA_CHANNEL_ID)
        filters = SearchFilters.restore(savedInstanceState?.getIntArray("filters"))
        val name = intent.getStringExtra(EXTRA_CHANNEL_NAME)
        val hint = when {
            channelId == null -> getString(R.string.search_hint)
            name.isNullOrBlank() -> getString(R.string.search_channel)
            else -> getString(R.string.search_channel_hint, name)
        }
        title = query.ifEmpty { hint }
        feed = FeedView(this)
        if (channelId != null) {
            feed.titleOnlyFilters = true // like the channel's page
            feed.playlistPages = true
        }
        mini = MiniPlayer(this)
        search = SearchField(this, hint, suggests = channelId == null) { q -> // YouTube has no suggestions for one channel
            query = q; title = q; search.query = q
            load()
        }
        search.query = query
        search.onCancel = { if (query.isEmpty()) finish() }
        val top = row(this)
        top.clipToPadding = false // the buttons' touch areas reach into it
        top.setPadding(edgeMargin - dp(this, 12), dp(this, 8), edgeMargin, dp(this, 8))
        top.addView(iconButton(this, R.drawable.ic_arrow_back, R.string.back) { finish() }, LinearLayout.LayoutParams(dp(this, 48), dp(this, 48)))
        val barBox = FrameLayout(this)
        search.bar.maxWidth = dp(this, 720)
        barBox.addView(search.bar, FrameLayout.LayoutParams(MATCH, dp(this, 48)))
        top.addView(barBox, LinearLayout.LayoutParams(0, dp(this, 48), 1f).apply { leftMargin = dp(this@SearchActivity, 4) })
        if (channelId == null) { // YouTube has no filters for one channel
            val b = iconButton(this, R.drawable.ic_tune, R.string.search_filters) { SearchFilterUi.show(this, filters) { filters = it; bindFilters(); if (query.isNotEmpty()) load() } } as MaterialButton
            filterBtn = b
            bindFilters()
            top.addView(b, LinearLayout.LayoutParams(dp(this, 48), dp(this, 48)).apply { leftMargin = dp(this@SearchActivity, 4); rightMargin = -dp(this@SearchActivity, 12) })
        }
        val root = column(this)
        root.addView(top)
        root.addView(feed, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        root.addView(mini.view)
        setContentView(root)
        if (query.isEmpty()) feed.visibility = View.INVISIBLE else load()
    }

    /** Filled while there are filters. */
    private fun bindFilters() {
        val b = filterBtn ?: return
        val on = filters.count > 0
        b.backgroundTintList = ColorStateList.valueOf(if (on) themeColor(MR.attr.colorSecondaryContainer) else Color.TRANSPARENT)
        b.iconTint = ColorStateList.valueOf(themeColor(if (on) MR.attr.colorOnSecondaryContainer else R.attr.dalanTextSecondary))
        b.contentDescription = if (on) resources.getQuantityString(R.plurals.search_filters_on, filters.count, filters.count) else getString(R.string.search_filters)
    }

    private fun load() {
        action?.dispose()
        feed.visibility = View.VISIBLE
        feed.showLoading()
        val results = channelId?.let { id -> Repo.channelSearch(id, query).map { listOf(it) } } ?: Repo.search(query, filters.options)
        action = results.subscribe(
            { groups -> feed.showGroups(groups, sections = false) },
            { e -> feed.showError(e.message) { load() } },
        )
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig); search.close(); feed.updateSpan()
        if (query.isEmpty()) search.bar.post { if (alive()) search.open() } // back in its new place
    }

    /** The keyboard only comes up in a window that has the focus. */
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && query.isEmpty()) search.open()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(EXTRA_QUERY, query)
        outState.putIntArray("filters", filters.save())
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() { if (!search.cancel()) super.onBackPressed() }

    override fun onResume() {
        super.onResume()
        if (!recreating && filtersSeen != Filters.version) { filtersSeen = Filters.version; feed.reapplyFilters() }
    }

    override fun onStart() { super.onStart(); mini.onStart() }

    override fun onStop() { mini.onStop(); super.onStop() }

    override fun onDestroy() { action?.dispose(); search.dispose(); feed.dispose(); super.onDestroy() }

    companion object {
        const val EXTRA_QUERY = "query"
        const val EXTRA_CHANNEL_ID = "channel_id"
        const val EXTRA_CHANNEL_NAME = "channel_name"
    }
}
