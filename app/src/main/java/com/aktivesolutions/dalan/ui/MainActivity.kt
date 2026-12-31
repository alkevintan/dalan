package com.aktivesolutions.dalan.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.core.view.MenuItemCompat
import com.aktivesolutions.dalan.R
import com.aktivesolutions.dalan.data.ContentLanguage
import com.aktivesolutions.dalan.data.Filters
import com.aktivesolutions.dalan.data.Repo
import com.aktivesolutions.dalan.data.Settings
import com.google.android.material.R as MR
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.android.material.navigation.NavigationBarView
import com.google.android.material.navigationrail.NavigationRailView
import com.google.android.material.tabs.TabLayout
import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup
import io.reactivex.disposables.Disposable

/**
 * Browse screen: a navigation rail (a bottom bar on phones), a search bar and the feed.
 *
 * Signed out, the destinations are the topic feeds that work without an account (Music is the default). Signed in, they are
 * Home (the default), Subscriptions, History, Playlists and the topics. A signed-out Home is empty by design; if it returns rows anyway
 * it is offered too. A tablet's rail lists every topic; a phone has no room for more than five items, so there the topics fold into one
 * destination, Topics, which holds them as tabs.
 */
class MainActivity : ThemedActivity() {
    /** [rows]: the feed of titled rows it shows ([MediaGroup.getType]), null for a grid. */
    internal enum class Tab(val label: Int, val icon: Int, val topic: Boolean, val rows: Int? = null) {
        HOME(R.string.home, R.drawable.ic_nav_home, false, MediaGroup.TYPE_HOME),
        SUBS(R.string.subscriptions, R.drawable.ic_nav_subscriptions, false),
        HISTORY(R.string.history, R.drawable.ic_nav_history, false),
        PLAYLISTS(R.string.playlists, R.drawable.ic_nav_playlists, false),
        MUSIC(R.string.music, R.drawable.ic_nav_music, true, MediaGroup.TYPE_MUSIC),
        GAMING(R.string.gaming, R.drawable.ic_nav_gaming, true, MediaGroup.TYPE_GAMING),
        NEWS(R.string.news, R.drawable.ic_nav_news, true, MediaGroup.TYPE_NEWS),
        SPORTS(R.string.sports, R.drawable.ic_nav_sports, true, MediaGroup.TYPE_SPORTS),
        LIVE(R.string.live, R.drawable.ic_nav_live, true, MediaGroup.TYPE_LIVE);

        /** Needs an account. */
        val personal get() = this == SUBS || this == HISTORY || this == PLAYLISTS
    }

    private lateinit var feed: FeedView
    private lateinit var mini: MiniPlayer
    private lateinit var search: SearchField
    private lateinit var shell: LinearLayout
    private var nav: NavigationBarView? = null
    private var topicTabs: TabLayout? = null
    /** Subscriptions as videos or as channels. */
    private var subsTabs: TabLayout? = null
    private var shellClass: WidthClass? = null
    /** Whether the shell on screen was built with the topics folded. */
    private var shellFolded = false
    private var tab = Tab.MUSIC
    /** The topic that Topics opens: the last one looked at. */
    private var lastTopic = Tab.MUSIC
    private var homeShown = false
    /** Set while the code (not the user) changes the selection. */
    private var syncing = false
    private var filtersSeen = Filters.version
    private var languageSeen = ContentLanguage.version
    private var signedIn = false
    private val accountListener: () -> Unit = { onAccountChanged() }
    private var loadAction: Disposable? = null
    private var homeProbe: Disposable? = null
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = getString(R.string.app_name)
        feed = FeedView(this)
        search = SearchField(this) { startSearch(it) }
        shell = LinearLayout(this)
        shell.isBaselineAligned = false // else it measures the feed beside the rail twice, first with no width limit, which moves scrolled rows
        setContentView(shell)

        val saved = savedInstanceState?.getString("tab")?.let { n -> Tab.values().firstOrNull { it.name == n } }
        signedIn = Repo.isSignedIn()
        tab = saved ?: defaultTab()
        savedInstanceState?.getString("topic")?.let { n -> Tab.values().firstOrNull { it.name == n && it.topic } }?.let { lastTopic = it }
        updateDestinations()
        load()
        Repo.addAccountListener(accountListener)
        UpdateUi.autoCheck(this)
    }

    private fun defaultTab() = if (signedIn) Tab.HOME else Tab.MUSIC

    /** Works out which destinations exist for the account state, then rebuilds the navigation. */
    private fun updateDestinations() {
        homeProbe?.dispose()
        if (!signedIn) {
            if (tab.personal) tab = Tab.MUSIC
            homeShown = tab == Tab.HOME
            if (!homeShown) probeHome()
        } else homeShown = true
        buildShell()
    }

    /** Tablets have room for every topic beside the other destinations; phones don't, not even in landscape (too low). */
    private val foldTopics get() = homeShown && (widthClass == WidthClass.COMPACT || resources.configuration.smallestScreenWidthDp < 600)

    /** Puts the navigation, search bar, feed and mini player together for the current window width. */
    private fun buildShell() {
        val wc = widthClass
        val compact = wc == WidthClass.COMPACT
        shellFolded = foldTopics
        shell.removeAllViews()
        (feed.parent as? ViewGroup)?.removeView(feed)
        (search.bar.parent as? ViewGroup)?.removeView(search.bar)
        if (shellClass != wc) { // the mini player's size depends on the width
            if (shellClass != null) mini.onStop()
            mini = MiniPlayer(this)
            if (shellClass != null && visible) mini.onStart()
            shellClass = wc
        }
        (mini.view.parent as? ViewGroup)?.removeView(mini.view)

        val top = row(this)
        top.setPadding(edgeMargin, dp(this, 8), edgeMargin - dp(this, 12), dp(this, 8))
        // Wider windows have the logo on the navigation rail.
        if (compact) top.addView(logo(), LinearLayout.LayoutParams(dp(this, 40), dp(this, 40)).apply { rightMargin = dp(this@MainActivity, 8) })
        val barBox = FrameLayout(this)
        search.bar.maxWidth = dp(this, 720)
        barBox.addView(search.bar, FrameLayout.LayoutParams(MATCH, dp(this, 48)))
        top.addView(barBox, LinearLayout.LayoutParams(0, dp(this, 48), 1f))
        val btn = { LinearLayout.LayoutParams(dp(this, 48), dp(this, 48)) }
        top.addView(iconButton(this, R.drawable.ic_refresh, R.string.refresh) { load() }, btn().apply { leftMargin = dp(this@MainActivity, 4) })
        top.addView(iconButton(this, R.drawable.ic_settings, R.string.settings) { startActivity(Intent(this, SettingsActivity::class.java)) },
            btn().apply { leftMargin = dp(this@MainActivity, 4) })

        val tabs = if (foldTopics) buildTopicTabs(compact) else null
        topicTabs = tabs
        val subs = if (signedIn) buildSubsTabs(compact) else null
        subsTabs = subs
        val content = column(this)
        content.addView(top, LinearLayout.LayoutParams(MATCH, WRAP))
        if (tabs != null) content.addView(tabs, LinearLayout.LayoutParams(MATCH, WRAP))
        if (subs != null) content.addView(subs, LinearLayout.LayoutParams(MATCH, WRAP))
        content.addView(feed, LinearLayout.LayoutParams(MATCH, 0, 1f))
        content.addView(mini.view, LinearLayout.LayoutParams(MATCH, WRAP))

        if (compact) {
            shell.orientation = LinearLayout.VERTICAL
            val bar = BottomNavigationView(this)
            bar.setBackgroundColor(themeColor(MR.attr.colorSurfaceContainer))
            fillNav(bar)
            shell.addView(content, LinearLayout.LayoutParams(MATCH, 0, 1f))
            shell.addView(bar, LinearLayout.LayoutParams(MATCH, WRAP))
        } else {
            shell.orientation = LinearLayout.HORIZONTAL
            val rail = FullRail(this)
            rail.menuGravity = Gravity.TOP
            val header = FrameLayout(this)
            header.addView(logo(), FrameLayout.LayoutParams(dp(this, 40), dp(this, 40)))
            rail.addHeaderView(header)
            fillNav(rail)
            // Phones in landscape are too low for every item.
            val scroll = ScrollView(this)
            scroll.isFillViewport = true
            scroll.isVerticalScrollBarEnabled = false
            scroll.addView(rail, ViewGroup.LayoutParams(dp(this, 96), WRAP))
            shell.addView(scroll, LinearLayout.LayoutParams(dp(this, 96), MATCH))
            shell.addView(content, LinearLayout.LayoutParams(0, MATCH, 1f))
        }
        syncSelection()
    }

    /** The app icon, as decoration. */
    private fun logo() = ImageView(this).apply {
        setImageResource(R.drawable.ic_launcher)
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    private fun fillNav(v: NavigationBarView) {
        nav = v
        v.contentDescription = getString(R.string.destinations)
        v.labelVisibilityMode = NavigationBarView.LABEL_VISIBILITY_LABELED
        val items = Tab.values().filter {
            when {
                it.topic -> !foldTopics
                it.personal -> signedIn
                else -> homeShown
            }
        }
        // Five destinations leave a phone no room for the whole word.
        val short = v is BottomNavigationView
        items.forEachIndexed { i, t ->
            val item = v.menu.add(0, t.ordinal + 1, i, if (short && t == Tab.SUBS) R.string.subscriptions_short else t.label).setIcon(t.icon)
            MenuItemCompat.setContentDescription(item, getString(t.label))
        }
        if (foldTopics) v.menu.add(0, TOPICS_ID, items.size, R.string.topics).setIcon(R.drawable.ic_nav_topics)
        v.setOnItemSelectedListener { item ->
            if (!syncing) select(if (item.itemId == TOPICS_ID) lastTopic else Tab.values()[item.itemId - 1])
            true
        }
        v.setOnItemReselectedListener { if (!syncing) feed.scrollToTop() }
    }

    private fun buildTopicTabs(compact: Boolean) =
        buildTabs(compact, Tab.values().filter { it.topic }.map { it.label to it }) { select(it as Tab) }

    private fun buildSubsTabs(compact: Boolean) =
        buildTabs(compact, listOf(R.string.tab_videos to false, R.string.subscriptions_channels to true)) {
            Settings.get(this).subscriptionsAsChannels = it as Boolean
            load()
        }

    /** A row of tabs, each a label and a tag; [onPick] gets the tag of the tab the user opens. */
    private fun buildTabs(compact: Boolean, items: List<Pair<Int, Any>>, onPick: (Any) -> Unit): TabLayout {
        val tl = TabLayout(this)
        tl.setBackgroundColor(0)
        tl.tabMode = TabLayout.MODE_SCROLLABLE
        tl.setPadding(if (compact) 0 else edgeMargin - dp(this, 16), 0, 0, 0)
        for ((label, tag) in items) tl.addTab(tl.newTab().setText(label).setTag(tag), false)
        tl.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(x: TabLayout.Tab) { if (!syncing) onPick(x.tag!!) }
            override fun onTabUnselected(x: TabLayout.Tab) {}
            override fun onTabReselected(x: TabLayout.Tab) { if (!syncing) feed.scrollToTop() }
        })
        return tl
    }

    /** Shows [tab] as selected in the navigation and the tabs below the search bar. */
    private fun syncSelection() {
        syncing = true
        if (tab.topic) lastTopic = tab
        nav?.selectedItemId = if (tab.topic && foldTopics) TOPICS_ID else tab.ordinal + 1
        topicTabs?.let { sync(it, tab.topic, tab) }
        subsTabs?.let { sync(it, tab == Tab.SUBS, Settings.get(this).subscriptionsAsChannels) }
        syncing = false
    }

    private fun sync(tl: TabLayout, shown: Boolean, selected: Any) {
        tl.visibility = if (shown) View.VISIBLE else View.GONE
        for (i in 0 until tl.tabCount) tl.getTabAt(i)?.let { if (it.tag == selected && !it.isSelected) it.select() }
    }

    private fun onAccountChanged() {
        val now = Repo.isSignedIn()
        if (now == signedIn) return
        signedIn = now
        val valid = if (now) true else tab != Tab.HOME && !tab.personal
        // Signing in: land on Home. Signing out: only move if the current tab vanished.
        if (now || !valid) tab = defaultTab()
        updateDestinations()
        load()
    }

    override fun onResume() {
        super.onResume()
        if (recreating) return
        val languageChanged = languageSeen != ContentLanguage.version
        languageSeen = ContentLanguage.version
        val wasSignedIn = signedIn
        onAccountChanged()
        // onAccountChanged() already reloaded if the account changed; otherwise reload for the new language.
        if (languageChanged && wasSignedIn == signedIn) { updateDestinations(); load() }
        if (filtersSeen != Filters.version) { filtersSeen = Filters.version; feed.reapplyFilters() }
    }

    /** Offers Home only if it actually returns rows (it is empty when logged out). */
    private fun probeHome() {
        homeProbe = Repo.sections(MediaGroup.TYPE_HOME).subscribe({ part ->
            if (!homeShown && part.groups.any { !it?.mediaItems.isNullOrEmpty() }) {
                homeShown = true
                buildShell()
                homeProbe?.dispose()
            }
        }, { })
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("tab", tab.name)
        outState.putString("topic", lastTopic.name)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        search.close() // its panel sits where the bar was
        if (widthClass != shellClass || foldTopics != shellFolded) buildShell()
        feed.updateSpan()
    }

    private fun select(t: Tab) {
        if (t == tab) { feed.scrollToTop(); return }
        tab = t
        syncSelection()
        load()
    }

    private fun load() {
        loadAction?.dispose()
        val channels = tab == Tab.SUBS && Settings.get(this).subscriptionsAsChannels
        feed.filterEnabled = tab != Tab.HISTORY && tab != Tab.PLAYLISTS && !channels // the user's own records: never hide anything in them
        feed.showLoading()
        feed.holdsChannels = channels
        feed.mixed = tab == Tab.HOME
        val onError = { e: Throwable -> feed.showError(e.message) { load() } }
        val rows = tab.rows
        if (rows != null) {
            var got = false
            loadAction = Repo.sections(rows).subscribe({ got = true; feed.addSections(it) }, onError, { if (!got) feed.showEmpty() })
            return
        }
        val source = when (tab) {
            Tab.HISTORY -> Repo.history()
            Tab.PLAYLISTS -> Repo.playlists()
            else -> if (channels) Repo.subscribedChannels() else Repo.subscriptions()
        }
        loadAction = source.subscribe({ groups -> feed.showGroups(groups, sections = false) }, onError)
    }

    private fun startSearch(q: String) {
        startActivity(Intent(this, SearchActivity::class.java).putExtra(SearchActivity.EXTRA_QUERY, q))
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() { if (!search.close()) super.onBackPressed() }

    private var visible = false

    override fun onStart() { super.onStart(); visible = true; mini.onStart() }

    override fun onStop() { visible = false; mini.onStop(); super.onStop() }

    override fun onDestroy() {
        Repo.removeAccountListener(accountListener)
        loadAction?.dispose(); homeProbe?.dispose(); search.dispose(); feed.dispose()
        super.onDestroy()
    }

    /** A rail that shows all its items: Material hides those after the seventh unless the rail is expanded, and a tablet has nine. */
    @SuppressLint("RestrictedApi", "ViewConstructor")
    private class FullRail(c: Context) : NavigationRailView(c) {
        override fun getCollapsedMaxItemCount() = Tab.values().size
    }

    private companion object { const val TOPICS_ID = 100 }
}
