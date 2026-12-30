package com.aktivesolutions.dalan.ui

import android.app.Activity
import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Rect
import android.graphics.drawable.Icon
import android.os.Build
import android.util.Rational
import androidx.annotation.RequiresApi
import com.aktivesolutions.dalan.R
import com.aktivesolutions.dalan.player.PlaybackService

/** The small window that a video goes on in when the player is left (Android 8+). */
internal object PipUi {
    fun isSupported(c: Context) = Build.VERSION.SDK_INT >= 26 && c.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)

    /** Android refuses windows narrower or wider than this. */
    fun ratio(width: Int, height: Int): Pair<Int, Int> = when {
        width <= 0 || height <= 0 -> 16 to 9
        width > height * 2.39 -> 239 to 100
        height > width * 2.39 -> 100 to 239
        else -> width to height
    }

    @RequiresApi(26)
    fun params(a: Activity, width: Int, height: Int, playing: Boolean, canSkip: Boolean, from: Rect?): PictureInPictureParams {
        fun action(icon: Int, title: Int, what: String, code: Int): RemoteAction {
            val t = a.getString(title)
            var flags = PendingIntent.FLAG_UPDATE_CURRENT
            if (Build.VERSION.SDK_INT >= 23) flags = flags or PendingIntent.FLAG_IMMUTABLE
            return RemoteAction(Icon.createWithResource(a, icon), t, t, PendingIntent.getService(a, code, Intent(a, PlaybackService::class.java).setAction(what), flags))
        }
        val actions = arrayListOf(action(if (playing) R.drawable.ic_pause else R.drawable.ic_play, if (playing) R.string.pause else R.string.play, PlaybackService.ACTION_TOGGLE, 11))
        if (canSkip) actions.add(action(R.drawable.ic_skip_next, R.string.play_next_now, PlaybackService.ACTION_NEXT, 12))
        val (w, h) = ratio(width, height)
        return PictureInPictureParams.Builder().setAspectRatio(Rational(w, h)).setActions(actions).setSourceRectHint(from).build()
    }

    /** False if Android doesn't allow it: the user can turn it off for an app. */
    @RequiresApi(26)
    fun enter(a: Activity, p: PictureInPictureParams): Boolean = try { a.enterPictureInPictureMode(p) } catch (e: IllegalStateException) { false }
}
