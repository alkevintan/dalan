package com.aktivesolutions.dalan.ui

import android.app.Activity
import android.content.Context
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import com.aktivesolutions.dalan.R
import com.aktivesolutions.dalan.data.Repo
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import com.liskovsoft.mediaserviceinterfaces.data.PlaylistInfo

/** "Save to playlist": puts a video in the account's playlists or takes it out. Needs a signed-in account. */
object PlaylistUi {
    fun save(c: Context, videoId: String) {
        Repo.playlistsFor(videoId).subscribe({ if (alive(c)) choose(c, videoId, it) }, { toast(c, R.string.playlists_failed) })
    }

    internal fun choose(c: Context, videoId: String, playlists: List<PlaylistInfo>) {
        val known = playlists.filter { !it.playlistId.isNullOrEmpty() }
        if (known.isEmpty()) { create(c, videoId); return }
        val before = BooleanArray(known.size) { known[it].isSelected }
        val now = before.copyOf()
        MaterialAlertDialogBuilder(c)
            .setTitle(R.string.playlist_save)
            .setView(Sheets.checkList(c, known.map { it.title.orEmpty() }, now))
            .setNeutralButton(R.string.playlist_new) { _, _ -> create(c, videoId) }
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.filter_save) { _, _ ->
                val changed = known.indices.filter { before[it] != now[it] }
                if (changed.isEmpty()) return@setPositiveButton
                val (add, remove) = changed.partition { now[it] }
                Repo.updatePlaylists(videoId, add.map { known[it].playlistId }, remove.map { known[it].playlistId })
                    .subscribe({ toast(c, R.string.playlists_updated) }, { toast(c, R.string.playlists_failed) })
            }
            .showSized(440)
    }

    private fun create(c: Context, videoId: String) {
        val box = TextInputLayout(c)
        box.hint = c.getString(R.string.playlist_name)
        val name = TextInputEditText(box.context)
        name.setSingleLine()
        box.addView(name)
        val frame = FrameLayout(c)
        frame.setPadding(dp(c, 24), dp(c, 8), dp(c, 24), 0)
        frame.addView(box)
        val d = MaterialAlertDialogBuilder(c).setTitle(R.string.playlist_new).setView(frame)
            .setPositiveButton(R.string.playlist_create, null) // wired below: an empty name keeps the dialog open
            .setNegativeButton(R.string.cancel, null)
            .create()
        d.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        d.showSized(440)
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val n = name.text?.toString()?.trim().orEmpty()
            if (n.isEmpty()) return@setOnClickListener
            d.dismiss()
            Repo.createPlaylist(n, videoId).subscribe({ toast(c, R.string.playlists_updated) }, { toast(c, R.string.playlists_failed) })
        }
        name.requestFocus()
    }

    private fun alive(c: Context) = (c as? Activity)?.alive() ?: true

    private fun toast(c: Context, text: Int) = Toast.makeText(c.applicationContext, text, Toast.LENGTH_SHORT).show()
}
