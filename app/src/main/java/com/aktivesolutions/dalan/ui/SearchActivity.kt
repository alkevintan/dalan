package com.aktivesolutions.dalan.ui

import android.app.Activity
import android.content.res.Configuration
import android.os.Bundle
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.aktivesolutions.dalan.R
import com.aktivesolutions.dalan.data.Filters
import com.aktivesolutions.dalan.data.Repo
import io.reactivex.disposables.Disposable

/** Search results with infinite scroll. The query stays editable in the search bar. */
class SearchActivity : ThemedActivity() {
    private lateinit var feed: FeedView
    private lateinit var search: SearchField
    private lateinit var mini: MiniPlayer
    private var query = ""
    private var action: Disposable? = null
    private var filtersSeen = Filters.version

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        query = savedInstanceState?.getString(EXTRA_QUERY) ?: intent.getStringExtra(EXTRA_QUERY) ?: ""
        title = query
        feed = FeedView(this)
        mini = MiniPlayer(this)
        search = SearchField(this) { q ->
            query = q; title = q; search.query = q
            load()
        }
        search.query = query
        val top = row(this)
        top.setPadding(edgeMargin - dp(this, 12), dp(this, 8), edgeMargin, dp(this, 8))
        top.addView(iconButton(this, R.drawable.ic_arrow_back, R.string.back) { finish() }, LinearLayout.LayoutParams(dp(this, 48), dp(this, 48)))
        val barBox = FrameLayout(this)
        search.bar.maxWidth = dp(this, 720)
        barBox.addView(search.bar, FrameLayout.LayoutParams(MATCH, dp(this, 48)))
        top.addView(barBox, LinearLayout.LayoutParams(0, dp(this, 48), 1f).apply { leftMargin = dp(this@SearchActivity, 4) })
        val root = column(this)
        root.addView(top)
        root.addView(feed, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        root.addView(mini.view)
        setContentView(root)
        load()
    }

    private fun load() {
        action?.dispose()
        feed.showLoading()
        action = Repo.search(query).subscribe(
            { groups -> feed.showGroups(groups, sections = false) },
            { e -> feed.showError(e.message) { load() } },
        )
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig); search.close(); feed.updateSpan()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(EXTRA_QUERY, query)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() { if (!search.close()) super.onBackPressed() }

    override fun onResume() {
        super.onResume()
        if (!recreating && filtersSeen != Filters.version) { filtersSeen = Filters.version; feed.reapplyFilters() }
    }

    override fun onStart() { super.onStart(); mini.onStart() }

    override fun onStop() { mini.onStop(); super.onStop() }

    override fun onDestroy() { action?.dispose(); search.dispose(); feed.dispose(); super.onDestroy() }

    companion object { const val EXTRA_QUERY = "query" }
}
