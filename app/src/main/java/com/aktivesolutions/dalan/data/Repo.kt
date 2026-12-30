package com.aktivesolutions.dalan.data

import android.util.Log
import com.liskovsoft.mediaserviceinterfaces.ContentService
import com.liskovsoft.mediaserviceinterfaces.MediaItemService
import com.liskovsoft.mediaserviceinterfaces.ServiceManager
import com.liskovsoft.mediaserviceinterfaces.SignInService
import com.liskovsoft.mediaserviceinterfaces.data.ChatItem
import com.liskovsoft.mediaserviceinterfaces.oauth.Account
import com.liskovsoft.mediaserviceinterfaces.data.CommentGroup
import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup
import com.liskovsoft.mediaserviceinterfaces.data.MediaItem
import com.liskovsoft.mediaserviceinterfaces.data.MediaItemFormatInfo
import com.liskovsoft.mediaserviceinterfaces.data.MediaItemMetadata
import com.liskovsoft.mediaserviceinterfaces.data.PlaylistInfo
import com.liskovsoft.mediaserviceinterfaces.data.SectionList
import com.liskovsoft.youtubeapi.service.YouTubeServiceManager
import com.liskovsoft.youtubeapi.service.YouTubeSignInService
import com.liskovsoft.youtubeapi.service.data.YouTubeMediaItem
import io.reactivex.Completable
import io.reactivex.Observable
import io.reactivex.android.schedulers.AndroidSchedulers
import io.reactivex.functions.Function
import io.reactivex.schedulers.Schedulers
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Thin wrapper over MediaServiceCore's [YouTubeServiceManager]. Everything runs on
 * `Schedulers.io()` and is delivered on the main thread. Callers own the returned Disposables.
 */
object Repo {
    private val manager: ServiceManager get() = YouTubeServiceManager.instance()
    /** Tests only: answers instead of YouTube. */
    @Volatile internal var contentForTest: ContentService? = null
    private val content: ContentService get() = contentForTest ?: manager.contentService
    @Volatile internal var itemsForTest: MediaItemService? = null
    private val items: MediaItemService get() = itemsForTest ?: manager.mediaItemService

    /** Max number of partial emissions to take from a feed observable (they otherwise page through the whole feed). */
    private const val FEED_PARTIALS = 3

    /** A feed that produced nothing for this long ends in the error state (with Retry). */
    private const val TIMEOUT_S = 20L

    /** Item handed to the next activity (MediaItem isn't Parcelable). Only valid momentarily. */
    @Volatile var pendingItem: MediaItem? = null

    /**
     * The first page of a feed of titled rows: [MediaGroup.TYPE_HOME], or a topic (MUSIC, GAMING, NEWS, SPORTS, LIVE), which works without an
     * account. (WEB FEtrending is probably retired by YouTube, so no Trending.) It arrives in one or more parts; the last one leads to
     * [moreSections]. Home is empty for a logged-out user (SmartTube's BrowsePresenter switches to Music on first run for that reason).
     */
    fun sections(type: Int): Observable<SectionList> = parts(content.getSectionsObserve(type).offMain().doOnNext { AiSlop.prefetch(it.groups) })

    /** The page of rows after [page], in one or more parts. No rows: that was the last page. */
    fun moreSections(page: SectionList): Observable<SectionList> =
        parts(content.continueSectionsObserve(page).offMain().doOnNext { AiSlop.prefetch(it.groups) })

    /** @param options flags of SearchOptions, 0 for none */
    fun search(q: String, options: Int = 0): Observable<List<MediaGroup>> = feed(if (options == 0) content.getSearchObserve(q) else content.getSearchObserve(q, options))
    fun channel(item: MediaItem): Observable<List<MediaGroup>> = feed(content.getChannelObserve(item))
    fun channel(channelId: String): Observable<List<MediaGroup>> = feed(content.getChannelObserve(channelId))

    /** The channel's tabs that Dalan knows, in our order; Videos already has its first page. Empty if YouTube lists none. */
    fun channelTabs(channelId: String): Observable<List<Pair<ChannelTab, MediaGroup>>> =
        ui(content.getChannelTabsObserve(channelId).offMain()
            .map { groups -> ChannelTab.values().mapNotNull { t -> groups.firstOrNull { it.title == t.key }?.let { t to it } } }
            .doOnNext { tabs -> tabs.forEach { AiSlop.prefetch(it.second) } }
            .timeout(TIMEOUT_S, TimeUnit.SECONDS))

    /** The first page of one of [channelTabs]. */
    fun channelTab(tab: MediaGroup): Observable<MediaGroup> =
        ui(content.getChannelTabObserve(tab).offMain().doOnNext { AiSlop.prefetch(it) }.timeout(TIMEOUT_S, TimeUnit.SECONDS))

    /** What a channel has for [q]: videos, Shorts, streams and playlists mixed. */
    fun channelSearch(channelId: String, q: String): Observable<MediaGroup> =
        ui(content.getChannelSearchObserve(channelId, q).offMain().doOnNext { AiSlop.prefetch(it) }.timeout(TIMEOUT_S, TimeUnit.SECONDS))

    fun group(item: MediaItem): Observable<MediaGroup> =
        ui(content.getGroupObserve(item).offMain().doOnNext { AiSlop.prefetch(it) }.timeout(TIMEOUT_S, TimeUnit.SECONDS))

    fun suggest(q: String): Observable<List<String>> = ui(content.getSearchTagsObserve(q))

    fun continueGroup(g: MediaGroup): Observable<MediaGroup> =
        ui(content.continueGroupObserve(g).offMain().doOnNext { AiSlop.prefetch(it) }.timeout(TIMEOUT_S, TimeUnit.SECONDS))

    /** With a [mixId] the suggestions start with that mix's songs. */
    fun metadata(videoId: String, mixId: String? = null): Observable<MediaItemMetadata> =
        ui(if (mixId == null) items.getMetadataObserve(videoId) else items.getMetadataObserve(videoId, mixId, 0, null))

    /** A page of comments, or of replies: [key] is the video's comments key, a comment's nested key or a page's next key. */
    fun comments(key: String): Observable<CommentGroup> =
        ui(manager.commentsService.getCommentsObserve(key).timeout(TIMEOUT_S, TimeUnit.SECONDS))

    /** The messages in a live stream's chat, from the latest ones on, a few at a time. Goes on until it is disposed. */
    fun liveChat(key: String): Observable<List<ChatItem>> =
        ui(manager.liveChatService.openLiveChatObserve(key).buffer(500, TimeUnit.MILLISECONDS).filter { it.isNotEmpty() })

    fun formatInfo(videoId: String): Observable<MediaItemFormatInfo> = ui(items.getFormatInfoObserve(videoId))

    /** Puts the position in the account's watch history. One at a time and in order: the service remembers the last one it sent. */
    fun reportWatched(info: MediaItemFormatInfo, positionSec: Float) {
        Schedulers.single().scheduleDirect {
            try { if (isSignedIn()) items.updateHistoryPosition(info, positionSec) } catch (e: Exception) { Log.w("Repo", "watch history: $e") }
        }
    }

    // ---- Account (sign in with a code at yt.be/activate) ----

    private val signInService: SignInService get() = manager.signInService

    /** Emits the user code once, then completes when the user approves it (blocks polling meanwhile). */
    fun signIn(): Observable<String> = ui(signInService.signInObserve())

    /** Tests only: pretend to be signed in (or not). */
    @Volatile internal var signedInForTest: Boolean? = null

    fun isSignedIn(): Boolean = signedInForTest ?: try { signInService.isSigned } catch (_: Throwable) { false }

    fun account(): Account? = try { if (signInService.isSigned) signInService.selectedAccount else null } catch (_: Throwable) { null }

    /** Removes every account, drops cached auth and clears the auth headers. Runs on io (removeAccount can block on the network), completes on main. */
    fun signOut(): Completable = Completable.fromAction {
        val svc = signInService
        svc.accounts?.toList()?.forEach { svc.removeAccount(it) }
        manager.invalidateCache()
        (svc as? YouTubeSignInService)?.checkAuth()
    }.subscribeOn(Schedulers.io()).observeOn(AndroidSchedulers.mainThread()).doOnTerminate { notifyAccountChanged() }

    private val accountListeners = java.util.concurrent.CopyOnWriteArrayList<() -> Unit>()
    private var accountHooked = false

    // The service holds its listener weakly, so keep a strong reference here.
    private val serviceListener = SignInService.OnAccountChange { notifyAccountChanged() }

    private fun notifyAccountChanged() {
        val h = android.os.Handler(android.os.Looper.getMainLooper())
        h.post { Subscriptions.clear(); for (l in accountListeners) l() }
    }

    /** Listener runs on the main thread when the account is added, switched or removed. Remove it in onDestroy. */
    @Synchronized
    fun addAccountListener(l: () -> Unit) {
        if (!accountHooked) {
            accountHooked = true
            try { signInService.addOnAccountChange(serviceListener) } catch (_: Throwable) { }
        }
        accountListeners.add(l)
    }

    fun removeAccountListener(l: () -> Unit) { accountListeners.remove(l) }

    fun subscriptions(): Observable<List<MediaGroup>> = single(content.subscriptionsObserve)
    fun history(): Observable<List<MediaGroup>> = single(content.historyObserve)

    /** The channels the user subscribes to: those with new videos first, then by name. */
    fun subscribedChannels(): Observable<List<MediaGroup>> =
        single(content.subscribedChannelsByNewContentObserve.offMain().map { SubscribedChannel.group(it) })

    /** The videos behind the [key] of one of [subscribedChannels], and the channel's id if they tell it. */
    fun subscribedChannel(key: String): Observable<Pair<MediaGroup, String?>> =
        ui(content.getGroupObserve(key).offMain().map { g ->
            val videos = g.mediaItems.orEmpty().filterNotNull()
            // The id most of them have: a video made with another channel can carry that one's.
            val id = videos.mapNotNull { v -> v.channelId?.takeIf { it.startsWith("UC") } }.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key
                ?: videos.firstNotNullOfOrNull { v -> v.videoId?.takeIf { it.isNotEmpty() } }
                    ?.let { try { items.getMetadata(it)?.channelId } catch (_: Exception) { null } }
            g to id
        }.timeout(TIMEOUT_S, TimeUnit.SECONDS))

    /** The id of the channel at [url]: an address with its handle or name (see YouTubeLink.NamedChannel). */
    fun channelAt(url: String): Observable<String> = ui(Observable.fromCallable { LinkLookup.id(url) }.timeout(TIMEOUT_S, TimeUnit.SECONDS))

    /** The title of the public playlist at [url]. Emits nothing if it can't be told. */
    fun playlistTitle(url: String): Observable<String> = ui(Observable.defer { LinkLookup.playlistTitle(url)?.let { Observable.just(it) } ?: Observable.empty() })

    /** Details of the video whose channel is wanted. */
    fun channelOf(videoId: String): Observable<MediaItemMetadata> = metadata(videoId).take(1).timeout(TIMEOUT_S, TimeUnit.SECONDS, AndroidSchedulers.mainThread())

    private fun single(o: Observable<MediaGroup>): Observable<List<MediaGroup>> =
        ui(o.timeout(TIMEOUT_S, TimeUnit.SECONDS).map { listOf(it) })

    // ---- Feedback and playlists (signed in only) ----

    enum class Feedback { NOT_INTERESTED, NOT_THIS_CHANNEL }

    /** Whether YouTube takes [kind] for this card. The tokens come with the card, or are looked up through its endpoint. */
    fun canSend(kind: Feedback, item: MediaItem): Boolean =
        !item.cardToken(kind).isNullOrEmpty() || item.feedbackEndpoint != null

    /** Tells YouTube not to recommend this video, or its channel. */
    fun sendFeedback(kind: Feedback, item: MediaItem): Completable = action {
        val token = item.cardToken(kind)?.takeIf { it.isNotEmpty() }
            // The panel lists exactly these two choices; anything else isn't the menu we know (same check as SmartTube).
            ?: item.feedbackEndpoint?.let { items.getFeedbackTokens(it) }?.takeIf { it.size == 2 }?.get(kind.ordinal)
            ?: throw IllegalStateException("no feedback token")
        items.markAsNotInterested(token)
    }

    private fun MediaItem.cardToken(kind: Feedback): String? = if (kind == Feedback.NOT_INTERESTED) feedbackToken else feedbackToken2

    /** @param from,to MediaItemMetadata.LIKE_STATUS_* */
    fun setLikeStatus(videoId: String, from: Int, to: Int): Completable = action {
        val v = YouTubeMediaItem().apply { setVideoId(videoId) }
        when {
            to == MediaItemMetadata.LIKE_STATUS_LIKE -> items.setLike(v)
            to == MediaItemMetadata.LIKE_STATUS_DISLIKE -> items.setDislike(v)
            from == MediaItemMetadata.LIKE_STATUS_DISLIKE -> items.removeDislike(v)
            else -> items.removeLike(v)
        }
    }

    fun setSubscribed(channelId: String, on: Boolean): Completable = action { if (on) items.subscribe(channelId) else items.unsubscribe(channelId) }

    fun playlists(): Observable<List<MediaGroup>> = single(content.playlistsObserve)

    /** The user's playlists, with the ones that hold [videoId] marked as selected. */
    fun playlistsFor(videoId: String): Observable<List<PlaylistInfo>> =
        ui(items.getPlaylistsInfoObserve(videoId).timeout(TIMEOUT_S, TimeUnit.SECONDS))

    /** Adds the video to the playlists [add] and takes it out of [remove]. */
    fun updatePlaylists(videoId: String, add: List<String>, remove: List<String>): Completable =
        Completable.concat(add.map { items.addToPlaylistObserve(it, videoId).ignoreElements() } +
            remove.map { items.removeFromPlaylistObserve(it, videoId).ignoreElements() })
            .subscribeOn(Schedulers.io()).observeOn(AndroidSchedulers.mainThread())

    fun createPlaylist(name: String, videoId: String): Completable =
        items.createPlaylistObserve(name, videoId).ignoreElements().subscribeOn(Schedulers.io()).observeOn(AndroidSchedulers.mainThread())

    /** The items of a playlist page [first] and the pages after it, until there are [max]. */
    fun allItems(first: MediaGroup, max: Int): Observable<List<MediaItem>> = ui(Observable.fromCallable {
        val all = ArrayList(first.mediaItems.orEmpty())
        var page = first
        while (all.size < max && page.nextPageKey != null) {
            // A page that fails ends the list: play what there is.
            page = try { content.continueGroup(page) } catch (_: Exception) { null } ?: break
            if (page.mediaItems.isNullOrEmpty()) break
            all.addAll(page.mediaItems.orEmpty())
        }
        all.take(max)
    })

    private fun action(f: () -> Unit): Completable =
        Completable.fromAction(f).subscribeOn(Schedulers.io()).observeOn(AndroidSchedulers.mainThread())

    fun switchNextClient() = manager.switchNextClient()
    fun invalidateFormatCache() = manager.invalidateFormatCache()
    fun reloadPlayerResponse(videoId: String, token: String?) = manager.reloadPlayerResponse(videoId, token)

    /**
     * The service delivers on the main thread already: goes back to an I/O thread for what Dalan does with the answer.
     * An error waits for the parts before it.
     */
    private fun <T> Observable<T>.offMain(): Observable<T> = observeOn(Schedulers.io(), true)

    private fun <T> ui(o: Observable<T>): Observable<T> =
        o.subscribeOn(Schedulers.io()).observeOn(AndroidSchedulers.mainThread())

    /**
     * Accumulates the first few partial emissions into one list, then stops (disposing the upstream, whose
     * paging loop checks isDisposed, see THIRD_PARTY.md patch 4). Completes without emitting -> one empty list (the UI shows its empty
     * state instead of spinning forever).
     */
    private fun feed(o: Observable<List<MediaGroup>>): Observable<List<MediaGroup>> =
        // AI slop filter (opt-in): look up the page's unknown channel handles before showing it (io thread, <= ~1.5 s).
        parts(o.take(FEED_PARTIALS.toLong()).offMain().doOnNext { AiSlop.prefetch(it) })
            .defaultIfEmpty(emptyList())
            .scan(emptyList<MediaGroup>()) { acc, next -> acc + next }
            .skip(1)

    /**
     * For content that arrives in parts:
     *  - no first part within [TIMEOUT_S] -> TimeoutException (the UI shows the error state)
     *  - an error after content was already delivered is swallowed (keep what we have)
     */
    private fun <T> parts(o: Observable<T>): Observable<T> =
        Observable.defer {
            val got = AtomicBoolean(false)
            ui(
                o.doOnNext { got.set(true) }
                    .timeout(
                        Observable.timer(TIMEOUT_S, TimeUnit.SECONDS),
                        Function<T, Observable<Long>> { Observable.never() }
                    )
                    .onErrorResumeNext { e: Throwable -> if (got.get()) Observable.empty() else Observable.error(e) }
            )
        }
}
