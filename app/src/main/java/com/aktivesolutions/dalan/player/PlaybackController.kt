package com.aktivesolutions.dalan.player

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.annotation.VisibleForTesting
import com.aktivesolutions.dalan.data.AiSlop
import com.aktivesolutions.dalan.data.Filters
import com.aktivesolutions.dalan.data.PlayQueue
import com.aktivesolutions.dalan.data.Repo
import com.aktivesolutions.dalan.data.ResumeStore
import com.aktivesolutions.dalan.data.Settings
import com.aktivesolutions.dalan.data.Subscriptions
import com.google.android.exoplayer2.C
import com.google.android.exoplayer2.ExoPlaybackException
import com.google.android.exoplayer2.ParserException
import com.google.android.exoplayer2.upstream.HttpDataSource
import com.google.android.exoplayer2.PlaybackParameters
import com.google.android.exoplayer2.Player
import com.google.android.exoplayer2.SimpleExoPlayer
import com.google.android.exoplayer2.source.MediaSource
import com.google.android.exoplayer2.source.TrackGroupArray
import com.google.android.exoplayer2.source.sabr.manifest.SabrManifest
import com.google.android.exoplayer2.source.sabr.parser.exceptions.PoTokenError
import com.google.android.exoplayer2.source.sabr.parser.exceptions.SabrBackoffError
import com.google.android.exoplayer2.source.sabr.parser.exceptions.SabrReloadPlayerError
import com.google.android.exoplayer2.trackselection.TrackSelectionArray
import com.liskovsoft.mediaserviceinterfaces.data.MediaItemFormatInfo
import com.liskovsoft.mediaserviceinterfaces.data.MediaItemMetadata
import com.liskovsoft.mediaserviceinterfaces.data.MediaSubtitle
import io.reactivex.disposables.Disposable

/**
 * Owns the playback logic for the one [SimpleExoPlayer] that lives in the PlaybackService:
 * resolve the format info, build the media source, apply track/caption policy, recover from
 * errors, persist the resume position and autoplay the next video. Main thread only.
 */
class PlaybackController(
    private val context: Context,
    val player: SimpleExoPlayer,
    val selector: DalanTrackSelector,
) : Player.EventListener {

    interface Listener {
        fun onVideoOpened(videoId: String)
        fun onMetadata(metadata: MediaItemMetadata)
        /** [retryable] true: the UI should offer a Retry button. */
        fun onError(message: String, retryable: Boolean)
        fun onErrorCleared()
        fun onTracksChanged()
        /** The metadata request failed: the UI should stop showing a loading skeleton. */
        fun onMetadataFailed() {}
        /** The sleep timer was set, cancelled or went off. */
        fun onSleepTimerChanged() {}
        /** [likeStatus] changed. */
        fun onRatingChanged() {}
    }

    var listener: Listener? = null

    /** True when the metadata request for the current video failed. */
    var metadataFailed = false
        private set

    /** Service-side hook: called when the video title / author / thumbnail become known. */
    var metadataObserver: (() -> Unit)? = null

    val settings = Settings.get(context)
    private val resume = ResumeStore.get(context)
    private val builder = MediaSourceBuilder(context)
    private val recovery = ErrorRecovery(3)
    private val watched = WatchReporter { info, sec -> if (settings.saveHistory && Repo.isSignedIn()) Repo.reportWatched(info, sec) }
    private val handler = Handler(Looper.getMainLooper())

    var videoId: String? = null
        private set
    var metadata: MediaItemMetadata? = null
        private set
    var formatInfo: MediaItemFormatInfo? = null
        private set
    var lastError: String? = null
        private set
    var speed: Float = 1f
        private set
    var chosenCaption: MediaSubtitle? = null
        private set

    /** MediaItemMetadata.LIKE_STATUS_*: what YouTube said, then what the user picked. */
    var likeStatus = MediaItemMetadata.LIKE_STATUS_INDIFFERENT
        private set
    private var rating: String? = null // the video whose rating is on its way

    /** Rates the video with [status], or takes that back when it has it already. */
    fun rate(status: Int, onFailed: () -> Unit) {
        val id = videoId ?: return
        if (rating == id) return
        val old = likeStatus
        val new = if (old == status) MediaItemMetadata.LIKE_STATUS_INDIFFERENT else status
        likeStatus = new
        rating = id
        listener?.onRatingChanged()
        Repo.setLikeStatus(id, old, new).subscribe({ if (rating == id) rating = null }, {
            if (rating == id) rating = null
            if (id == videoId) { likeStatus = old; listener?.onRatingChanged() }
            onFailed()
        })
    }

    val sleepTimer = SleepTimer({ fallAsleep() }, { listener?.onSleepTimerChanged() })
    /** The sleep timer paused playback, and nobody resumed it yet: nothing may start by itself. */
    private var asleep = false
    private var wasPlaying = false // last playWhenReady seen
    private var lastState = Player.STATE_IDLE // last playbackState seen for the current load

    private fun fallAsleep() {
        asleep = true // also stops a video that is still loading: see start()
        player.playWhenReady = false
    }

    private val mix = MixQueue()
    /** Playlist id of the mix being played, or null. */
    val mixId: String? get() = mix.id

    private class Next(val videoId: String, val mixId: String?)
    /** Where the mix goes on once the queue that interrupted it has played. */
    private var afterQueue: Next? = null

    private var formatAction: Disposable? = null
    private var metaAction: Disposable? = null
    private var sessionMaxHeight: Int? = null // lowered after renderer/OOM errors
    private var currentKind: SourceKind? = null

    private var retryRunnable: Runnable? = null
    private var captionsFailed = false // per video: a caption caused a failure, don't add it again
    private var tickCount = 0
    private var ticking = false

    /** Runs once a second, only while playing: recovery health check + position save every 5 s. */
    private val playTick = object : Runnable {
        override fun run() {
            if (!isPlaying()) { ticking = false; return }
            recovery.onTick(player.playbackState == Player.STATE_READY, player.currentPosition)
            if (player.playbackState == Player.STATE_READY) onPlayed(player.currentPosition)
            checkStall()
            if (++tickCount % (SAVE_INTERVAL_MS / TICK_MS).toInt() == 0) savePosition()
            handler.postDelayed(this, TICK_MS)
        }
    }

    /** Another second has played. */
    @VisibleForTesting internal fun onPlayed(positionMs: Long) = watched.onTick(positionMs)

    private var bufferingTicks = 0

    /**
     * SABR problems that never reach onPlayerError: after [STALL_TICKS] s of buffering, finish a video whose last bytes
     * don't come, or act on the error the SABR stream is holding (same rules as SmartTube's ErrorFixerController).
     */
    private fun checkStall() {
        if (player.playbackState != Player.STATE_BUFFERING) { bufferingTicks = 0; return }
        if (++bufferingTicks < STALL_TICKS) return
        bufferingTicks = 0
        if (isNearEnd()) {
            if (hasNextAtEnd() || sleepTimer.choice == SleepTimer.END_OF_VIDEO) onEnded() else player.playWhenReady = false
            return
        }
        val e = (player.currentManifest as? SabrManifest)?.unthrownError ?: return
        // The server plays about the first minute while the token's attestation is pending: not a failure yet.
        if (e is PoTokenError && player.currentPosition < POTOKEN_GRACE_MS) return
        Log.w(TAG, "stalled", e)
        val reload = e as? SabrReloadPlayerError
        onFailure(sabrFailureKind(e) ?: FailureKind.SOURCE, e.message, reload?.reloadPlaybackToken, positionForRecovery())
    }

    private fun sabrFailureKind(e: Throwable): FailureKind? = when (e) {
        is SabrReloadPlayerError -> FailureKind.SABR_RELOAD
        is SabrBackoffError -> FailureKind.SABR_BACKOFF
        is PoTokenError -> FailureKind.SABR_POTOKEN
        else -> null
    }

    private fun isNearEnd(): Boolean {
        val dur = player.duration
        return formatInfo?.isLive != true && dur != C.TIME_UNSET && dur > 0 && dur - player.currentPosition < NEAR_END_MS
    }

    /** The queue plays on even with autoplay off: the user asked for those videos. */
    private fun hasNextAtEnd() = PlayQueue.size > 0 || (settings.autoplayNext && (afterQueue != null || nextVideoId() != null))

    private fun isPlaying() = player.playWhenReady &&
        (player.playbackState == Player.STATE_READY || player.playbackState == Player.STATE_BUFFERING)

    private fun updateTick() {
        if (isPlaying()) {
            if (!ticking) { ticking = true; handler.postDelayed(playTick, TICK_MS) }
        } else {
            ticking = false
            handler.removeCallbacks(playTick)
        }
    }

    private fun cancelRetry() {
        retryRunnable?.let { handler.removeCallbacks(it) }
        retryRunnable = null
    }

    init {
        player.addListener(this)
    }

    // ---------------------------------------------------------------- opening

    /**
     * Opens [id], as part of the mix [mixId] if given. If it's already the current video it plays on, unless [force]
     * (a new mix is still taken over, for what comes next).
     */
    fun open(id: String, startSeconds: Int = 0, force: Boolean = false, mixId: String? = null) {
        if (!force && id == videoId && player.playbackState != Player.STATE_IDLE) {
            if (mixId != null && mixId != mix.id) { mix.onOpened(id, mixId); loadMetadata(id) }
            PlayQueue.remove(id)
            if (player.playbackState == Player.STATE_ENDED) { player.seekTo(startSeconds * 1000L); player.playWhenReady = true } // again
            return
        }
        savePosition()
        watched.onLeft()
        asleep = false
        mix.onOpened(id, mixId)
        afterQueue = null
        if (id != videoId) captionsFailed = false
        videoId = id
        metadata = null
        metadataFailed = false
        formatInfo = null
        lastError = null
        pendingSeek = null
        sessionMaxHeight = null
        selector.reset()
        chosenCaption = null
        likeStatus = MediaItemMetadata.LIKE_STATUS_INDIFFERENT
        recovery.reset(id)
        listener?.onVideoOpened(id)
        listener?.onErrorCleared()
        val startMs = if (startSeconds > 0) startSeconds * 1000L else resume.resumeFor(id)
        load(id, startMs)
        loadMetadata(id)
        PlayQueue.remove(id) // last: the listener still finds its title there
    }

    private fun loadMetadata(id: String) {
        metaAction?.dispose()
        val asked = Subscriptions.now()
        metaAction = Repo.metadata(id, mix.id).subscribe({ m ->
            if (id == videoId) {
                metadata = m
                if (rating != id) likeStatus = m.likeStatus
                if (Repo.isSignedIn()) Subscriptions.learn(m.channelId, m.isSubscribed, asked)
                // AI slop filter: learn the related channels' handles in the background, before autoplay picks one.
                AiSlop.prefetchAsync(m.suggestions.orEmpty().flatMap { it?.mediaItems.orEmpty() })
                listener?.onMetadata(m); metadataObserver?.invoke()
            }
        }, {
            Log.w(TAG, "metadata failed", it)
            if (id == videoId) { metadataFailed = true; listener?.onMetadataFailed() }
        })
    }

    /** A position picked before the streams were there, or while they are fetched again. */
    private var pendingSeek: Long? = null

    /** Goes to [ms], also when the video is still loading. */
    fun seekTo(ms: Long) {
        if (player.playbackState == Player.STATE_IDLE) pendingSeek = ms
        player.seekTo(ms)
    }

    /** Re-resolves the current video (after an error) and continues at [positionMs]. */
    private fun load(id: String, startMs: Long) {
        bufferingTicks = 0
        lastState = Player.STATE_IDLE
        cancelRetry()
        formatAction?.dispose() // never more than one formatInfo request in flight
        player.stop(true)
        applyPolicySettings()
        formatAction = Repo.formatInfo(id).subscribe({ f ->
            if (id == videoId) { watched.onLoaded(f); onFormatInfo(f, startMs) }
        }, { e ->
            if (id == videoId) onFailure(FailureKind.FORMAT_FETCH, e.message ?: e.javaClass.simpleName, null, startMs)
        })
    }

    private fun onFormatInfo(f: MediaItemFormatInfo, startMs: Long) {
        formatInfo = f
        metadataObserver?.invoke()
        val built = try {
            builder.build(f)
        } catch (e: Exception) {
            onFailure(FailureKind.UNEXPECTED, "Can't build media source: ${e.message}", null, startMs)
            return
        }
        currentKind = built.kind
        var source: MediaSource? = built.source
        when (built.kind) {
            SourceKind.UNPLAYABLE -> { fail(f.playabilityReason ?: "This video can't be played", retryable = false); return }
            SourceKind.EMPTY -> { fail("No playable stream (maybe a not-yet-started live stream).", retryable = true); return }
            else -> {}
        }
        // Captions
        if (captionsFailed) chosenCaption = null
        chosenCaption = chosenCaption ?: defaultCaption(f)
        val cap = chosenCaption
        selector.captionsEnabled = cap != null && !f.isLive
        if (cap != null && !f.isLive && source != null) {
            source = builder.withCaption(source, cap, durationUs(f))
        }
        start(source!!, startMs, f, built.kind)
    }

    private fun start(source: MediaSource, startMs: Long, f: MediaItemFormatInfo, kind: SourceKind) {
        if (f.isLive) {
            // Live: saved positions are meaningless; go to the live edge (see LiveStart).
            val pos = LiveStart.startPositionMs(
                kind, f.startTimeMs, f.segmentDurationUs, System.currentTimeMillis()
            )
            if (pos == null) {
                player.prepare(source, true, true) // dynamic manifest: default position is the live edge
            } else {
                player.seekTo(pos)
                player.prepare(source, false, true) // resetPosition=false so the seek sticks
            }
        } else {
            val at = pendingSeek ?: startMs.coerceAtLeast(0)
            player.seekTo(at)
            player.prepare(source, at <= 0, true)
        }
        pendingSeek = null
        player.playWhenReady = !asleep
        updateTick()
    }

    private fun durationUs(f: MediaItemFormatInfo): Long {
        val s = f.lengthSeconds?.toLongOrNull() ?: 0
        return if (s > 0) s * 1_000_000 else C.TIME_UNSET
    }

    private fun applyPolicySettings() {
        val hw = Codecs.hasHardwareVp9
        val cap = minOf(settings.maxQuality, sessionMaxHeight ?: Int.MAX_VALUE)
        selector.settings = PolicySettings(cap, settings.allow60fps, settings.preferVp9 && hw, hw)
    }

    // ---------------------------------------------------------------- user controls

    /** Plays on, or from the start when the video is over. */
    fun play() {
        if (player.playbackState == Player.STATE_ENDED) player.seekTo(0)
        player.playWhenReady = true
    }

    fun togglePlay() { if (player.playWhenReady && player.playbackState != Player.STATE_ENDED) player.playWhenReady = false else play() }

    fun availableHeights(): List<Int> = selector.availableHeights
    fun chosenHeight(): Int? = selector.chosenHeight
    fun currentHeight(): Int = selector.selectedHeight

    /** null = Auto. */
    fun setQuality(height: Int?) {
        selector.chosenHeight = height
        selector.reselect()
    }

    /** Audio languages to choose from, empty when there is only one. Kept until the next video, also through a reload. */
    fun audioLanguages(): List<String> = selector.audioLanguages
    fun currentAudio(): String? = selector.selectedAudio

    fun setAudio(language: String) {
        selector.chosenAudio = language
        selector.reselect()
    }

    /** Plays at double speed until it is called with false. Returns false if there is nothing to speed up. */
    fun fastForward(on: Boolean): Boolean {
        if (on && (!isPlaying() || speed >= FAST || formatInfo?.isLive == true)) return false
        player.setPlaybackParameters(PlaybackParameters(if (on) FAST else speed))
        return true
    }

    fun setSpeed(s: Float) {
        speed = s
        player.setPlaybackParameters(PlaybackParameters(s))
    }

    fun captionTracks(): List<MediaSubtitle> = formatInfo?.subtitles?.filter { it.baseUrl != null } ?: emptyList()

    /** null turns captions off. Remembers the language for next time. */
    fun setCaption(sub: MediaSubtitle?) {
        if (sub != null) captionsFailed = false // the user explicitly asked for it
        chosenCaption = sub
        settings.captionLang = sub?.languageCode ?: "off"
        val f = formatInfo ?: return
        if (f.isLive) return
        val pos = player.currentPosition
        val built = try { builder.build(f) } catch (e: Exception) { return }
        var source = built.source ?: return
        selector.captionsEnabled = sub != null
        if (sub != null) source = builder.withCaption(source, sub, durationUs(f))
        player.seekTo(pos)
        player.prepare(source, false, false)
    }

    private fun defaultCaption(f: MediaItemFormatInfo): MediaSubtitle? {
        if (captionsFailed) return null
        val lang = settings.resolvedCaptionLang() ?: return null
        return f.subtitles?.firstOrNull { it.baseUrl != null && it.languageCode?.substringBefore('-').equals(lang, true) }
    }

    /** Disables/enables the video renderer (the activity is hidden: keep only audio). */
    fun setVideoEnabled(enabled: Boolean) {
        for (i in 0 until player.rendererCount) {
            if (player.getRendererType(i) == C.TRACK_TYPE_VIDEO) {
                selector.setParameters(selector.buildUponParameters().setRendererDisabled(i, !enabled))
            }
        }
    }

    /** The user pressed Retry. */
    fun retry() {
        val id = videoId ?: return
        lastError = null
        asleep = false
        listener?.onErrorCleared()
        cancelRetry()
        recovery.reset(id)
        load(id, positionForRecovery())
    }

    // ---------------------------------------------------------------- Player.EventListener

    override fun onPlayerStateChanged(playWhenReady: Boolean, playbackState: Int) {
        if (playWhenReady && !wasPlaying) { asleep = false; sleepTimer.onResumed() }
        wasPlaying = playWhenReady
        // Only when it gets there: pressing Play on a finished video reports "ended" once more before it starts over.
        val justEnded = playbackState == Player.STATE_ENDED && lastState != Player.STATE_ENDED
        lastState = playbackState
        if (justEnded && !asleep) onEnded()
        updateTick()
        if (!playWhenReady) {
            savePosition()
            // Closing the session stops the player first: then the last position seen counts.
            if (playbackState == Player.STATE_READY) watched.onPaused(player.currentPosition) else watched.flush()
        }
    }

    override fun onTracksChanged(trackGroups: TrackGroupArray, trackSelections: TrackSelectionArray) {
        listener?.onTracksChanged()
    }

    override fun onPlayerError(error: ExoPlaybackException) {
        val chain = generateSequence<Throwable>(error) { it.cause }.toList()
        val reload = chain.firstOrNull { it is SabrReloadPlayerError } as? SabrReloadPlayerError
        val sabr = chain.firstNotNullOfOrNull { sabrFailureKind(it) }
        val kind = when {
            sabr != null -> sabr
            error.type == ExoPlaybackException.TYPE_OUT_OF_MEMORY -> FailureKind.OUT_OF_MEMORY
            error.type == ExoPlaybackException.TYPE_SOURCE -> FailureKind.SOURCE
            error.type == ExoPlaybackException.TYPE_RENDERER -> when (player.getRendererType(error.rendererIndex)) {
                C.TRACK_TYPE_VIDEO -> FailureKind.VIDEO_RENDERER
                C.TRACK_TYPE_AUDIO -> FailureKind.AUDIO_RENDERER
                else -> FailureKind.OTHER_RENDERER
            }
            else -> FailureKind.UNEXPECTED
        }
        // The last segment failed: the video is over, don't reload it.
        if (error.type == ExoPlaybackException.TYPE_SOURCE && isNearEnd() && hasNextAtEnd() && !asleep && sleepTimer.choice != SleepTimer.END_OF_VIDEO) { onEnded(); return }
        // A subtitle problem must not kill playback: drop the caption and carry on.
        val subtitleError = error.type == ExoPlaybackException.TYPE_RENDERER &&
            player.getRendererType(error.rendererIndex) == C.TRACK_TYPE_TEXT
        val cap = chosenCaption
        val captionUrlFailed = cap != null && chain.any {
            (it is HttpDataSource.HttpDataSourceException && it.dataSpec.uri.toString() == cap.baseUrl) || it is ParserException
        }
        // A caption that was active when a second source failure happened is the prime suspect.
        val captionSuspect = cap != null && error.type == ExoPlaybackException.TYPE_SOURCE && recovery.attempts >= 1
        if (subtitleError || captionUrlFailed || captionSuspect ||
            (error.type == ExoPlaybackException.TYPE_UNEXPECTED && error.unexpectedException is NullPointerException && cap != null)) {
            chosenCaption = null
            captionsFailed = true
            selector.captionsEnabled = false
        }
        val msg = (error.cause?.message ?: error.message ?: error.javaClass.simpleName)
        Log.w(TAG, "player error kind=$kind", error)
        onFailure(kind, msg, reload?.reloadPlaybackToken, positionForRecovery())
    }

    // ---------------------------------------------------------------- recovery

    private fun positionForRecovery(): Long =
        if (currentKind == SourceKind.DASH_URL || currentKind == SourceKind.HLS_URL || formatInfo?.isLive == true) 0 else player.currentPosition.coerceAtLeast(0)

    private fun onFailure(kind: FailureKind, message: String?, token: String?, posMs: Long) {
        val id = videoId ?: return
        when (val r = recovery.onFailure(kind, message, token, posMs)) {
            is Recovery.GiveUp -> fail(r.message, retryable = true)
            is Recovery.Retry -> {
                if (kind == FailureKind.SABR_BACKOFF) Repo.invalidateFormatCache() // the same formats would be told to back off again
                if (r.reloadToken != null) Repo.reloadPlayerResponse(id, r.reloadToken)
                if (r.switchClient) Repo.switchNextClient()
                if (r.lowerQuality) {
                    sessionMaxHeight = 480
                    selector.chosenHeight = null
                }
                cancelRetry()
                val run = Runnable { retryRunnable = null; if (id == videoId) load(id, posMs) }
                retryRunnable = run
                handler.postDelayed(run, RETRY_DELAY_MS)
            }
        }
    }

    private fun fail(message: String, retryable: Boolean) {
        lastError = message
        player.stop()
        listener?.onError(message, retryable)
    }

    // ---------------------------------------------------------------- end / autoplay / position

    private fun onEnded() {
        val id = videoId ?: return
        val length = formatInfo?.takeIf { !it.isLive }?.let { f -> f.lengthSeconds?.toLongOrNull()?.takeIf { it > 0 }?.times(1000) ?: player.duration.takeIf { it > 0 } } ?: 0
        resume.save(id, length, length) // watched to its end: starts over next time
        watched.onEnded()
        if (sleepTimer.choice == SleepTimer.END_OF_VIDEO) { sleepTimer.set(SleepTimer.OFF); fallAsleep(); return }
        if (hasNextAtEnd()) playNext()
    }

    /** Cheap enough for every state update: whether [playNext] is worth offering. */
    val canSkip: Boolean
        get() = videoId != null && (PlayQueue.size > 0 || afterQueue != null || metadata?.nextVideo != null || !metadata?.suggestions.isNullOrEmpty())

    /** Plays the first video of the queue, else the next one of the mix, else a related one. False if there is nothing to play. */
    fun playNext(): Boolean {
        val queued = PlayQueue.first
        if (queued != null) {
            val back = afterQueue ?: mix.id?.let { m -> nextInMix()?.let { Next(it, m) } }
            open(queued.id, force = true) // the video that just ended can be queued to play again
            afterQueue = back?.takeIf { it.videoId != queued.id }
            return true
        }
        val next = afterQueue ?: nextVideoId()?.let { Next(it, mix.id) } ?: return false
        open(next.videoId, mixId = next.mixId)
        return true
    }

    /** Videos the user dismissed ("Not interested"): autoplay never picks them this session. */
    private val skipped = HashSet<String>()

    fun skipForAutoplay(videoId: String) { skipped.add(videoId) }

    private fun suggestions() = metadata?.suggestions?.asSequence()?.flatMap { it.mediaItems?.asSequence() ?: emptySequence() }
        ?.filter { !it.videoId.isNullOrEmpty() }?.toList() ?: emptyList()

    private fun nextInMix(): String? =
        mix.next(suggestions()) { it.videoId in skipped || PlayQueue.find(it.videoId) != null || Filters.isHidden(it) }

    private fun nextVideoId(): String? {
        val m = metadata ?: return null
        nextInMix()?.let { return it }
        val suggestions = suggestions()
        // Autoplay never lands on a video the content filters hide. m.nextVideo carries no author / channel id, so
        // also test the suggestion entry for the same video, which does.
        val next = m.nextVideo
        val nextId = next?.videoId
        if (next != null && !nextId.isNullOrEmpty() && nextId !in skipped && !Filters.isHidden(next) &&
            suggestions.none { it.videoId == nextId && Filters.isHidden(it) }) return nextId
        return suggestions.firstOrNull { it.videoId != videoId && it.videoId !in skipped && !Filters.isHidden(it) }?.videoId
    }

    fun savePosition() {
        val id = videoId ?: return
        if (formatInfo?.isLive == true) return
        val dur = player.duration
        val pos = player.currentPosition
        if (dur == C.TIME_UNSET || dur <= 0 || player.playbackState == Player.STATE_IDLE || player.playbackState == Player.STATE_ENDED) return
        resume.save(id, pos, dur)
    }

    fun release() {
        savePosition()
        watched.onLeft()
        handler.removeCallbacksAndMessages(null)
        sleepTimer.release()
        formatAction?.dispose(); metaAction?.dispose()
        player.removeListener(this)
        builder.release()
        listener = null
        metadataObserver = null
    }

    private companion object {
        private const val FAST = 2f
        const val TAG = "PlaybackController"
        const val SAVE_INTERVAL_MS = 5_000L
        const val TICK_MS = 1_000L
        const val RETRY_DELAY_MS = 800L
        const val STALL_TICKS = 20
        const val NEAR_END_MS = 3_000L
        const val POTOKEN_GRACE_MS = 58_000L
    }
}
