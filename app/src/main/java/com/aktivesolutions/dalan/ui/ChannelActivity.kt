package com.aktivesolutions.dalan.ui

import android.content.res.Configuration
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import com.aktivesolutions.dalan.R
import com.aktivesolutions.dalan.data.Filters
import com.aktivesolutions.dalan.data.PlayQueue
import com.aktivesolutions.dalan.data.Repo
import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup
import io.reactivex.Observable
import io.reactivex.disposables.Disposable

/** Channel page: one bar with avatar and name, then the uploads. Also used for playlists (EXTRA_PLAYLIST). */
class ChannelActivity : ThemedActivity() {
    private lateinit var feed: FeedView
    private lateinit var mini: MiniPlayer
    private var channelId: String? = null
    private var isPlaylist = false
    private var action: Disposable? = null
    private var filtersSeen = Filters.version
    private lateinit var top: TopBar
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
        val name = intent.getStringExtra(EXTRA_NAME) ?: ""
        title = name

        val root = column(this)
        top = TopBar(this) { finish() }
        top.title.text = name
        if (!isPlaylist) {
            val a = avatar(this, intent.getStringExtra(EXTRA_AVATAR), name, 40)
            top.addView(a, 1, LinearLayout.LayoutParams(dp(this, 40), dp(this, 40)).apply { leftMargin = dp(this@ChannelActivity, 4); rightMargin = dp(this@ChannelActivity, 8) })
        }
        playAll = tonalButton(this, getString(R.string.playlist_play_all), R.drawable.ic_play) { playAll() }
        playAll.visibility = View.GONE // until there is something to play
        if (isPlaylist) top.addView(playAll, LinearLayout.LayoutParams(WRAP, dp(this, 48)).apply { leftMargin = dp(this@ChannelActivity, 8) })
        feed = FeedView(this)
        feed.titleOnlyFilters = !isPlaylist // on a channel's own page its channel block / name rules would hide everything
        root.addView(top)
        if (!isPlaylist) root.addView(text(this, 16f, medium = true).apply {
            setText(R.string.uploads)
            setPadding(edgeMargin, dp(context, 4), edgeMargin, dp(context, 4))
        })
        root.addView(feed, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        mini = MiniPlayer(this)
        root.addView(mini.view)
        setContentView(root)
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
        if (id == null) { feed.showEmpty(); return }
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
        super.onConfigurationChanged(newConfig); feed.updateSpan()
    }

    override fun onResume() {
        super.onResume()
        if (!recreating && filtersSeen != Filters.version) { filtersSeen = Filters.version; feed.reapplyFilters() }
    }

    override fun onStart() { super.onStart(); mini.onStart() }

    override fun onStop() { mini.onStop(); super.onStop() }

    override fun onDestroy() { action?.dispose(); playAllAction?.dispose(); feed.dispose(); super.onDestroy() }

    companion object {
        private const val MAX_PLAY_ALL = 200
        const val EXTRA_CHANNEL_ID = "channel_id"
        const val EXTRA_NAME = "name"
        const val EXTRA_AVATAR = "avatar"
        const val EXTRA_PLAYLIST = "playlist"
    }
}
