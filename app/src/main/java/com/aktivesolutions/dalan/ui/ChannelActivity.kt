package com.aktivesolutions.dalan.ui

import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.aktivesolutions.dalan.R
import com.aktivesolutions.dalan.data.ChannelTab
import com.aktivesolutions.dalan.data.Filters
import com.aktivesolutions.dalan.data.PlayQueue
import com.aktivesolutions.dalan.data.Repo
import com.aktivesolutions.dalan.util.ShareLinks
import com.google.android.material.tabs.TabLayout
import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup
import io.reactivex.Observable
import io.reactivex.disposables.Disposable
import java.util.concurrent.TimeoutException

/** Channel page: one bar with avatar and name, then the channel's tabs. Also used for playlists (EXTRA_PLAYLIST). */
class ChannelActivity : ThemedActivity() {
    /** The list on the screen: the open tab's, or the only one. */
    private lateinit var feed: FeedView
    private lateinit var feedBox: FrameLayout
    private lateinit var tabs: TabLayout
    private lateinit var uploadsLabel: View
    private var pages: List<Page> = emptyList()
    private var wantedTab: String? = null
    private lateinit var mini: MiniPlayer
    private var channelId: String? = null
    private var isPlaylist = false
    private var action: Disposable? = null
    private var filtersSeen = Filters.version
    private lateinit var top: TopBar
    private lateinit var share: View
    private lateinit var search: View
    private var avatar: View? = null
    private lateinit var playAll: View
    private var playlist: MediaGroup? = null
    private var playAllAction: Disposable? = null

    /** No name was passed in: use the title of the loaded feed, if it has one, else leave the name out. */
    private fun fallbackName(g: MediaGroup?) {
        if (!top.title.text.isNullOrBlank()) return
        val t = g?.title?.takeIf { it.isNotBlank() } ?: return
        top.title.text = t
        title = t
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        channelId = intent.getStringExtra(EXTRA_CHANNEL_ID)
        isPlaylist = intent.getBooleanExtra(EXTRA_PLAYLIST, false)
        wantedTab = savedInstanceState?.getString("tab")
        val name = intent.getStringExtra(EXTRA_NAME) ?: ""
        title = name

        val root = column(this)
        top = TopBar(this) { finish() }
        top.title.text = name
        if (!isPlaylist) showAvatar(intent.getStringExtra(EXTRA_AVATAR), name)
        playAll = tonalButton(this, getString(R.string.playlist_play_all), R.drawable.ic_play) { playAll() }
        playAll.visibility = View.GONE // until there is something to play
        if (isPlaylist) top.addView(playAll, LinearLayout.LayoutParams(WRAP, dp(this, 48)).apply { leftMargin = dp(this@ChannelActivity, 8) })
        search = iconButton(this, R.drawable.ic_search, R.string.search_channel) {
            startActivity(Intent(this, SearchActivity::class.java).putExtra(SearchActivity.EXTRA_CHANNEL_ID, channelId)
                .putExtra(SearchActivity.EXTRA_CHANNEL_NAME, top.title.text.toString()))
        }
        search.visibility = View.GONE // until the tabs are there: a channel without them has no search either
        top.addView(search, LinearLayout.LayoutParams(dp(this, 48), dp(this, 48)).apply { leftMargin = dp(this@ChannelActivity, 4) })
        share = iconButton(this, R.drawable.ic_share, R.string.share) { shareLink()?.let { ShareUi.send(this, it, top.title.text.toString()) } }
        share.visibility = if (shareLink() != null) View.VISIBLE else View.GONE
        top.addView(share, LinearLayout.LayoutParams(dp(this, 48), dp(this, 48)).apply { leftMargin = dp(this@ChannelActivity, 4); rightMargin = -dp(this@ChannelActivity, 12) })
        feed = FeedView(this)
        feed.titleOnlyFilters = !isPlaylist // on a channel's own page its channel block / name rules would hide everything
        root.addView(top)
        uploadsLabel = text(this, 16f, medium = true).apply {
            setText(R.string.uploads)
            setPadding(edgeMargin, dp(context, 4), edgeMargin, dp(context, 4))
            visibility = View.GONE
        }
        root.addView(uploadsLabel)
        tabs = TabLayout(this).apply {
            setBackgroundColor(0)
            tabMode = TabLayout.MODE_SCROLLABLE
            tabGravity = TabLayout.GRAVITY_START
            setPadding(if (widthClass == WidthClass.COMPACT) 0 else edgeMargin - dp(context, 16), 0, 0, 0)
            visibility = View.GONE // until the channel's tabs are known
            addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
                override fun onTabSelected(t: TabLayout.Tab) = openTab(t.tag as Page)
                override fun onTabUnselected(t: TabLayout.Tab) {}
                override fun onTabReselected(t: TabLayout.Tab) = feed.scrollToTop()
            })
        }
        root.addView(tabs, LinearLayout.LayoutParams(MATCH, WRAP))
        feedBox = FrameLayout(this)
        feedBox.addView(feed, FrameLayout.LayoutParams(MATCH, MATCH))
        root.addView(feedBox, LinearLayout.LayoutParams(MATCH, 0, 1f))
        mini = MiniPlayer(this)
        root.addView(mini.view)
        setContentView(root)
        load()
    }

    private fun shareLink() = if (isPlaylist) intent.getStringExtra(EXTRA_SHARE_LINK) else ShareLinks.channel(channelId)

    private fun showAvatar(url: String?, name: String) {
        avatar?.let { top.removeView(it) }
        avatar = avatar(this, url, name, 40)
        top.addView(avatar, 1, LinearLayout.LayoutParams(dp(this, 40), dp(this, 40)).apply { leftMargin = dp(this@ChannelActivity, 4); rightMargin = dp(this@ChannelActivity, 8) })
    }

    /** The page was opened without the channel's id: finds it through the video or the subscription it was opened from. */
    private fun findChannel() {
        val video = intent.getStringExtra(EXTRA_VIDEO_ID)
        val key = intent.getStringExtra(EXTRA_RELOAD_KEY)
        val failed = { e: Throwable -> feed.showError(if (e is TimeoutException) null else e.message) { load() } }
        if (video != null) action = Repo.channelOf(video).subscribe({ m ->
            val name = m.author?.takeIf { it.isNotBlank() } ?: top.title.text.toString()
            top.title.text = name
            title = name
            showAvatar(m.authorImageUrl, name)
            if (m.channelId.isNullOrEmpty()) feed.showEmpty() else found(m.channelId)
        }, failed)
        else if (key != null) action = Repo.subscribedChannel(key).subscribe({ (videos, id) ->
            // Without an id there are no tabs, but the videos are here.
            if (id != null) found(id) else { uploadsLabel.visibility = View.VISIBLE; feed.showGroups(listOf(videos), sections = false) }
        }, failed)
        else feed.showEmpty()
    }

    private fun found(id: String) {
        channelId = id
        share.visibility = if (shareLink() != null) View.VISIBLE else View.GONE
        load()
    }

    private fun load() {
        action?.dispose()
        feed.showLoading()
        if (isPlaylist) {
            val item = Repo.pendingItem
            if (item == null) { feed.showEmpty(); return }
            var got = false
            action = Repo.group(item).subscribe(
                { g ->
                    got = true; fallbackName(g); feed.showGroups(listOf(g), sections = false)
                    playlist = g
                    playAll.visibility = if (g.mediaItems.orEmpty().any { PlayQueue.accepts(it) }) View.VISIBLE else View.GONE
                },
                { e -> feed.showError(e.message) { load() } },
                { if (!got) feed.showEmpty() },
            )
            return
        }
        val id = channelId
        if (id == null) { findChannel(); return }
        // No tabs (a music channel, or the list didn't load): show the uploads as one list.
        action = Repo.channelTabs(id).subscribe({ if (it.isEmpty()) loadUploads(id) else showTabs(it) }, { e ->
            if (e is TimeoutException) feed.showError(null) { load() } else loadUploads(id)
        })
    }

    private fun loadUploads(id: String) {
        uploadsLabel.visibility = View.VISIBLE
        var shown = false
        var last: List<MediaGroup> = emptyList()
        val source: Observable<List<MediaGroup>> = Repo.channel(id)
        action = source.subscribe({ groups ->
            last = groups
            if (!shown) {
                val uploads = groups.firstOrNull { it.type == MediaGroup.TYPE_CHANNEL_UPLOADS && !it.mediaItems.isNullOrEmpty() }
                if (uploads != null) {
                    shown = true
                    fallbackName(uploads)
                    feed.showGroups(listOf(uploads), sections = false)
                    action?.dispose()
                }
            }
        }, { e ->
            if (!shown) feed.showError(e.message) { load() }
        }, {
            // Finished without a dedicated uploads group: show the first non-empty one.
            if (!shown) {
                shown = true
                val first = last.firstOrNull { !it.mediaItems.isNullOrEmpty() }
                fallbackName(first)
                if (first != null) feed.showGroups(listOf(first), sections = false) else feed.showEmpty()
            }
        })
    }

    // ------------------------------------------------------------------ tabs

    /** One tab: its list is loaded when the tab is first opened, and kept. */
    private class Page(val tab: ChannelTab, val group: MediaGroup) {
        var feed: FeedView? = null
        var loaded = false
    }

    internal fun showTabs(list: List<Pair<ChannelTab, MediaGroup>>) {
        uploadsLabel.visibility = View.GONE
        pages = list.map { Page(it.first, it.second) }
        val first = pages.firstOrNull { it.tab.key == wantedTab } ?: pages.first()
        tabs.removeAllTabs()
        for (p in pages) tabs.addTab(tabs.newTab().setText(p.tab.label).setTag(p), false)
        tabs.visibility = View.VISIBLE
        search.visibility = View.VISIBLE
        tabs.getTabAt(pages.indexOf(first))!!.select()
    }

    private fun openTab(p: Page) {
        wantedTab = p.tab.key
        action?.dispose() // a tab left while it was loading starts over when it is opened again
        if (p.feed == null) {
            // The first tab takes over the view that showed the loading state.
            val view = if (pages.all { it.feed == null }) feed else FeedView(this).also { feedBox.addView(it, FrameLayout.LayoutParams(MATCH, MATCH)) }
            view.titleOnlyFilters = true
            view.holdsPlaylists = p.tab.hasPlaylists
            p.feed = view
        }
        for (o in pages) o.feed?.visibility = if (o === p) View.VISIBLE else View.GONE
        feed = p.feed!!
        if (!p.loaded) loadTab(p)
    }

    private fun loadTab(p: Page) {
        val view = p.feed ?: return
        if (!p.group.mediaItems.isNullOrEmpty()) { showPage(p, p.group); return }
        view.showLoading()
        action = Repo.channelTab(p.group).subscribe({ showPage(p, it) }, { e -> view.showError(e.message) { loadTab(p) } })
    }

    private fun showPage(p: Page, g: MediaGroup) {
        p.loaded = true
        p.feed?.showGroups(listOf(g), sections = false)
    }

    private fun feeds(): List<FeedView> = pages.mapNotNull { it.feed }.ifEmpty { listOf(feed) }

    /** Opens the first video and puts the others at the front of the queue. */
    private fun playAll() {
        val g = playlist ?: return
        playAll.isEnabled = false
        playAllAction = Repo.allItems(g, MAX_PLAY_ALL).subscribe({ all ->
            playAll.isEnabled = true
            val videos = Filters.filter(all).filter { PlayQueue.accepts(it) }
            val first = videos.firstOrNull() ?: return@subscribe
            PlayQueue.add(videos.drop(1), next = true)
            Nav.openVideo(this, first.videoId, first.title, first.author)
        }, { playAll.isEnabled = true })
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig); feeds().forEach { it.updateSpan() }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("tab", wantedTab)
    }

    override fun onResume() {
        super.onResume()
        if (!recreating && filtersSeen != Filters.version) { filtersSeen = Filters.version; feeds().forEach { it.reapplyFilters() } }
    }

    override fun onStart() { super.onStart(); mini.onStart() }

    override fun onStop() { mini.onStop(); super.onStop() }

    override fun onDestroy() { action?.dispose(); playAllAction?.dispose(); feeds().forEach { it.dispose() }; super.onDestroy() }

    companion object {
        private const val MAX_PLAY_ALL = 200
        const val EXTRA_CHANNEL_ID = "channel_id"
        /** Without EXTRA_CHANNEL_ID: a video of the channel, or the key of a subscription. */
        const val EXTRA_VIDEO_ID = "video_id"
        const val EXTRA_RELOAD_KEY = "reload_key"
        const val EXTRA_NAME = "name"
        const val EXTRA_AVATAR = "avatar"
        const val EXTRA_PLAYLIST = "playlist"
        const val EXTRA_SHARE_LINK = "share_link"
    }
}
