package com.aktivesolutions.dalan.player

import android.os.Handler
import android.os.Looper
import android.os.SystemClock

/** When playback should stop by itself: after some minutes, or at the end of the video. Main thread only. */
class SleepTimer(private val onExpired: () -> Unit, private val onChanged: () -> Unit) {
    private val handler = Handler(Looper.getMainLooper())
    private var deadline = 0L // elapsedRealtime: goes on while the device sleeps, unlike the handler's clock

    /** Minutes, [OFF] or [END_OF_VIDEO]. */
    var choice = OFF
        private set

    val isOn get() = choice != OFF

    /** Minutes to go, rounded up. 0 when off or waiting for the end of the video. */
    val minutesLeft: Int
        get() = if (choice <= 0) 0 else ((deadline - SystemClock.elapsedRealtime() + 59_999) / 60_000).toInt().coerceAtLeast(1)

    fun set(choice: Int) {
        this.choice = choice
        deadline = SystemClock.elapsedRealtime() + choice * 60_000L
        schedule()
        onChanged()
    }

    /** The user resumed playback: a time that passed while it was paused no longer counts. */
    fun onResumed() {
        if (choice <= 0) return
        if (SystemClock.elapsedRealtime() >= deadline) set(OFF) else schedule()
    }

    fun release() = handler.removeCallbacksAndMessages(null)

    private fun schedule() {
        handler.removeCallbacks(check)
        if (choice > 0) handler.postDelayed(check, (deadline - SystemClock.elapsedRealtime()).coerceAtLeast(0))
    }

    private val check: Runnable = Runnable {
        if (choice <= 0) return@Runnable
        if (SystemClock.elapsedRealtime() < deadline) schedule() else { set(OFF); onExpired() }
    }

    companion object {
        const val OFF = 0
        const val END_OF_VIDEO = -1
        val MINUTES = listOf(10, 15, 30, 45, 60)
    }
}
