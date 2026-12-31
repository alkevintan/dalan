package com.aktivesolutions.dalan.ui

import android.app.Activity
import android.content.Context
import android.media.AudioManager
import android.provider.Settings
import android.view.WindowManager
import com.aktivesolutions.dalan.R

/**
 * The screen brightness and the media volume, set by sliding a finger over the video. The brightness is that of the
 * window of [activity]: other screens, and the device's own setting, stay as they are.
 */
internal class SlideLevels(private val activity: Activity) {
    private val audio = activity.applicationContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var volume = false
    private var level = 0f // 0 to 1. Follows the finger, also between two steps of the volume.
    private var brightness: Float? = null // chosen here
    private var paused = false

    /** Percent, of what is really set: the system may refuse a volume. */
    val percent: Int get() = Math.round((if (volume) volumeNow() else level) * 100)

    val icon: Int get() = if (!volume) R.drawable.ic_brightness else if (percent == 0) R.drawable.ic_volume_off else R.drawable.ic_volume

    /** Starts from the current level. False if the device doesn't let apps change it. */
    fun begin(volume: Boolean): Boolean {
        if (volume && audio.isVolumeFixed) return false
        this.volume = volume
        level = if (volume) volumeNow() else brightness ?: systemBrightness()
        return true
    }

    fun move(by: Float) {
        level = (level + by).coerceIn(0f, 1f)
        if (volume) setVolume() else { brightness = level; applyBrightness() }
    }

    /** The small window must not set the brightness of the app below it. */
    fun pauseBrightness(on: Boolean) { paused = on; applyBrightness() }

    private fun volumeNow() = audio.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)

    private fun setVolume() {
        val step = Math.round(level * audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC))
        if (step == audio.getStreamVolume(AudioManager.STREAM_MUSIC)) return
        try { audio.setStreamVolume(AudioManager.STREAM_MUSIC, step, 0) } catch (e: SecurityException) { } // Do Not Disturb
    }

    // The eye sees differences in the dark better: a square makes the steps look even.
    private fun systemBrightness() = Math.sqrt(Settings.System.getInt(activity.contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128) / 255.0).toFloat().coerceIn(0f, 1f)

    private fun applyBrightness() {
        val lp = activity.window.attributes
        val b = brightness
        val to = if (b == null || paused) WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE else (b * b).coerceAtLeast(DARKEST)
        if (lp.screenBrightness == to) return
        lp.screenBrightness = to
        activity.window.attributes = lp
    }

    private companion object {
        /** 0 turns the backlight off on some devices. */
        const val DARKEST = 0.01f
    }
}
