package com.aktivesolutions.dalan.ui

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.aktivesolutions.dalan.R
import com.aktivesolutions.dalan.player.PlaybackService
import com.google.android.exoplayer2.C
import com.google.android.exoplayer2.Player
import com.google.android.material.progressindicator.LinearProgressIndicator

/**
 * "Now playing" bar shown at the bottom of browse screens while a Dalan session exists. It only binds to a
 * running [PlaybackService] (flags 0, never BIND_AUTO_CREATE) and shows a thumbnail, not live video.
 * Call [onStart] / [onStop] from the host activity.
 */
class MiniPlayer(private val activity: Activity) {
    val view: View
    private val compact = activity.widthClass == WidthClass.COMPACT
    private val thumbW = dp(activity, if (compact) 80 else 100)
    private val thumbH = thumbW * 9 / 16
    private val thumb = ThumbView(activity).apply { cornerDp = 8 }
    private val titleView = text(activity, 14f, medium = true).apply { oneLine() }
    private val authorView = text(activity, 12f, activity.themeColor(R.attr.dalanTextSecondary)).apply { oneLine() }
    private val playPause = iconButton(activity, R.drawable.ic_play, R.string.play_pause, activity.themeColor(R.attr.dalanTextPrimary)) { togglePlay() }
    private val progress = LinearProgressIndicator(activity)
    private val handler = Handler(Looper.getMainLooper())

    private var service: PlaybackService? = null
    private var bound = false
    private var shownId: String? = null
    private val observer: () -> Unit = { update() }

    private val ticker = object : Runnable {
        override fun run() {
            updateProgress()
            handler.postDelayed(this, 1000)
        }
    }

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            val s = (binder as PlaybackService.LocalBinder).service
            service = s
            s.addStateObserver(observer)
            update()
        }

        override fun onServiceDisconnected(name: ComponentName) { detach() }
    }

    init {
        val ctx: Context = activity
        val bar = FrameLayout(ctx)
        bar.setBackgroundColor(ctx.themeColor(R.attr.dalanSurface))
        val row = row(ctx)
        row.setBackgroundResource(ctx.selectableRes())
        row.isFocusable = true
        row.actAsButton()
        row.setOnClickListener {
            ctx.startActivity(Intent(ctx, PlayerActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
        }
        val side = if (compact) dp(ctx, 8) else ctx.edgeMargin
        row.setPadding(side, dp(ctx, 4), if (compact) dp(ctx, 4) else ctx.edgeMargin - dp(ctx, 12), 0)
        row.addView(thumb, LinearLayout.LayoutParams(thumbW, thumbH))
        val texts = column(ctx)
        texts.addView(titleView); texts.addView(authorView)
        row.addView(texts, LinearLayout.LayoutParams(0, WRAP, 1f).apply { leftMargin = dp(ctx, 12); rightMargin = dp(ctx, 8) })
        row.addView(playPause, LinearLayout.LayoutParams(dp(ctx, 48), dp(ctx, 48)))
        row.addView(iconButton(ctx, R.drawable.ic_close, R.string.close) { close() }, LinearLayout.LayoutParams(dp(ctx, 48), dp(ctx, 48)))
        bar.addView(row, FrameLayout.LayoutParams(MATCH, dp(ctx, if (compact) 64 else 72)))

        progress.max = 1000
        progress.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        bar.addView(progress, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.TOP))

        bar.visibility = View.GONE
        view = bar
        view.layoutParams = ViewGroup.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT)
    }

    fun onStart() {
        if (bound) return
        bound = activity.bindService(Intent(activity, PlaybackService::class.java), connection, 0)
        update()
    }

    fun onStop() {
        handler.removeCallbacks(ticker)
        detach()
        if (bound) { try { activity.unbindService(connection) } catch (_: Exception) {}; bound = false }
    }

    private fun detach() {
        service?.removeStateObserver(observer)
        service = null
        handler.removeCallbacks(ticker)
        view.visibility = View.GONE
    }

    private fun togglePlay() {
        val p = service?.player ?: return
        if (p.playbackState == Player.STATE_ENDED) p.seekTo(0)
        p.playWhenReady = !p.playWhenReady
    }

    private fun close() {
        // Direct call, not startService(ACTION_CLOSE): closes synchronously, so a video opened right after can't
        // be overtaken by a still-queued close, and it never creates the service just to close it.
        service?.close()
        view.visibility = View.GONE
        handler.removeCallbacks(ticker)
    }

    private fun update() {
        val s = service
        val id = s?.controller?.videoId
        if (s == null || s.closed || id == null) {
            handler.removeCallbacks(ticker)
            view.visibility = View.GONE
            shownId = null
            return
        }
        val c = s.controller
        titleView.text = c.metadata?.title ?: c.formatInfo?.title ?: activity.getString(R.string.now_playing)
        authorView.text = c.metadata?.author ?: c.formatInfo?.author ?: ""
        if (id != shownId) {
            shownId = id
            ImageLoader.load(thumb, "https://i.ytimg.com/vi/$id/mqdefault.jpg", thumbW, thumbH)
        }
        val playing = s.player.playWhenReady && s.player.playbackState != Player.STATE_ENDED
        playPause.setIconResource(if (playing) R.drawable.ic_pause else R.drawable.ic_play)
        if (view.visibility != View.VISIBLE) {
            view.visibility = View.VISIBLE
            handler.removeCallbacks(ticker)
            handler.post(ticker)
        }
        updateProgress()
    }

    private fun updateProgress() {
        val p = service?.player ?: return
        val dur = p.duration
        val v = if (dur != C.TIME_UNSET && dur > 0) (p.currentPosition * 1000 / dur).toInt().coerceIn(0, 1000) else 0
        progress.setProgressCompat(v, false)
    }
}
