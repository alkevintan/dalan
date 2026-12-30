package com.aktivesolutions.dalan.player

import com.liskovsoft.mediaserviceinterfaces.data.MediaItemFormatInfo

/**
 * Decides when the position of the playing video goes to the account's watch history: after a few seconds of playing (a video opened by
 * mistake isn't history), once a minute, when it is paused or left, and when it has ended. Live streams have no position to report.
 */
class WatchReporter(private val send: (info: MediaItemFormatInfo, positionSec: Float) -> Unit) {
    private var info: MediaItemFormatInfo? = null
    private var lengthSec = 0f
    /** Seconds played, and how many of them there were at the last report. */
    private var played = 0
    private var reportedAt = 0
    private var positionMs = 0L
    private var reportedMs = -1L

    /** The streams of a video, also when the current one is loaded again after an error. */
    fun onLoaded(f: MediaItemFormatInfo) {
        if (f.videoId != info?.videoId) reset()
        lengthSec = f.lengthSeconds?.toFloatOrNull() ?: 0f
        info = f.takeIf { !it.isLive && lengthSec > 0 && f.playbackNonce != null }
    }

    /** Once per second of playing. */
    fun onTick(posMs: Long) {
        positionMs = posMs
        played++
        if (played == START_S || played - reportedAt >= EVERY_S) flush()
    }

    /** Also called for every seek while paused: only the first one is reported, the last one when the video is left. */
    fun onPaused(posMs: Long) { positionMs = posMs; if (played > reportedAt) flush() }

    /** Reports the last position seen, unless it has been already. */
    fun flush() { if (played >= START_S && positionMs != reportedMs) report(positionMs / 1000f) }

    /** Another video takes over, or the player goes away. */
    fun onLeft() { flush(); reset() }

    /** Watched to the end, also when it is shorter than the first few seconds. */
    fun onEnded() {
        if (played == 0) return
        positionMs = (lengthSec * 1000).toLong()
        if (positionMs != reportedMs) report(lengthSec)
    }

    private fun report(sec: Float) {
        val f = info ?: return
        reportedAt = played
        reportedMs = positionMs
        send(f, sec)
    }

    private fun reset() {
        info = null; lengthSec = 0f
        played = 0; reportedAt = 0; positionMs = 0; reportedMs = -1
    }

    private companion object { const val START_S = 5; const val EVERY_S = 60 }
}
