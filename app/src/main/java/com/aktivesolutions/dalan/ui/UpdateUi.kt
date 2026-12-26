package com.aktivesolutions.dalan.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.provider.Settings as AndroidSettings
import android.os.Build
import android.widget.LinearLayout
import android.widget.ScrollView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.loadingindicator.LoadingIndicator
import com.google.android.material.progressindicator.LinearProgressIndicator
import android.widget.Toast
import androidx.core.content.FileProvider
import com.aktivesolutions.dalan.R
import com.aktivesolutions.dalan.data.Release
import com.aktivesolutions.dalan.data.Settings
import com.aktivesolutions.dalan.data.Updater
import io.reactivex.android.schedulers.AndroidSchedulers
import io.reactivex.schedulers.Schedulers
import java.io.File

/** Dialogs and install hand-off for in-app updates (the logic lives in [Updater]). */
object UpdateUi {
    private const val KEY_LAST_CHECK = "update_last_check"
    private const val KEY_SKIPPED = "update_skipped_version"
    private const val DAY_MS = 24L * 60 * 60 * 1000

    /** At most once per 24 h and only if enabled; silent on failure, and honours "Skip this version". */
    fun autoCheck(activity: Activity) {
        val s = Settings.get(activity)
        val now = System.currentTimeMillis()
        val last = s.prefs.getLong(KEY_LAST_CHECK, 0)
        if (!s.autoUpdateCheck || (now >= last && now - last < DAY_MS)) return // now < last: clock went back, check again
        val checked = { s.prefs.edit().putLong(KEY_LAST_CHECK, now).apply() }
        Updater.check(activity).subscribe({ r ->
            checked()
            if (r.version != s.prefs.getString(KEY_SKIPPED, null) && activity.alive()) showAvailable(activity, r)
        }, { }, { checked() })
    }

    /** dismiss() on a dialog whose activity was destroyed (e.g. Settings rotated mid-download) throws. */
    private fun safeDismiss(d: android.app.Dialog) { try { if (d.isShowing) d.dismiss() } catch (_: IllegalArgumentException) { } }

    fun showAvailable(activity: Activity, r: Release) {
        val tv = text(activity, 14f, activity.themeColor(R.attr.dalanTextSecondary)).apply {
            text = r.notes.ifEmpty { activity.getString(R.string.update_no_notes) }
            setPadding(dp(activity, 24), dp(activity, 8), dp(activity, 24), dp(activity, 8))
        }
        MaterialAlertDialogBuilder(activity)
            .setTitle(activity.getString(R.string.update_title, r.version))
            .setView(ScrollView(activity).apply { addView(tv) })
            .setPositiveButton(R.string.update_install) { _, _ -> start(activity, r) }
            .setNeutralButton(R.string.update_later, null)
            .setNegativeButton(R.string.update_skip) { _, _ ->
                Settings.get(activity).prefs.edit().putString(KEY_SKIPPED, r.version).apply()
            }
            .showSized()
    }

    private fun start(activity: Activity, r: Release) {
        // canRequestPackageInstalls() is always false for targetSdk < 26; the system installer then asks for the
        // "install unknown apps" permission itself, so only pre-check it when targeting 26+.
        if (Build.VERSION.SDK_INT >= 26 && activity.applicationInfo.targetSdkVersion >= 26 &&
            !activity.packageManager.canRequestPackageInstalls()) {
            MaterialAlertDialogBuilder(activity)
                .setMessage(R.string.update_need_permission)
                .setPositiveButton(android.R.string.ok) { _, _ ->
                    try {
                        activity.startActivity(Intent(AndroidSettings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${activity.packageName}")))
                    } catch (_: ActivityNotFoundException) { }
                }
                .setNegativeButton(R.string.cancel, null)
                .showSized()
            return
        }
        download(activity, r)
    }

    /** A small dialog with a loading indicator and one line of text; already shown. */
    fun busyDialog(activity: Activity, label: Int): android.app.Dialog {
        val row = row(activity)
        row.setPadding(dp(activity, 24), dp(activity, 24), dp(activity, 24), dp(activity, 24))
        row.addView(LoadingIndicator(activity))
        row.addView(text(activity, 16f).apply { setText(label) }, LinearLayout.LayoutParams(WRAP, WRAP).apply { leftMargin = dp(activity, 16) })
        return MaterialAlertDialogBuilder(activity).setView(row).showSized(320)
    }

    private fun download(activity: Activity, r: Release) {
        val box = column(activity)
        box.setPadding(dp(activity, 24), dp(activity, 16), dp(activity, 24), 0)
        val bar = inflate(activity, R.layout.progress_wavy_linear, box) as LinearProgressIndicator
        val percent = text(activity, 14f, activity.themeColor(R.attr.dalanTextSecondary)).apply { text = "0%" }
        box.addView(bar)
        box.addView(percent, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(activity, 12) })
        val dlg = MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.update_downloading)
            .setView(box)
            .setNegativeButton(R.string.cancel) { d, _ -> d.cancel() }
            .create()
        dlg.setCanceledOnTouchOutside(false)
        val app = activity.applicationContext
        val sub = Updater.download(activity, r) { p -> activity.runOnUiThread { bar.setProgressCompat(p, true); percent.text = "$p%" } }
            .observeOn(Schedulers.io())
            .map { file -> file to Updater.verify(app, file) } // parses and checks the whole APK: keep it off the UI thread
            .observeOn(AndroidSchedulers.mainThread())
            .subscribe({ (file, verdict) ->
                safeDismiss(dlg)
                if (activity.alive()) install(activity, r, file, verdict) else if (verdict != Updater.Verdict.OK) file.delete()
            }, { e ->
                safeDismiss(dlg)
                if (activity.alive() && e !is java.util.concurrent.CancellationException) Toast.makeText(activity, R.string.update_download_failed, Toast.LENGTH_LONG).show()
            })
        dlg.setOnCancelListener { sub.dispose() }
        dlg.showSized()
    }

    private fun install(activity: Activity, r: Release, file: File, verdict: Updater.Verdict) {
        if (verdict != Updater.Verdict.OK) {
            file.delete()
            val msg = when (verdict) {
                Updater.Verdict.NOT_OURS -> activity.getString(R.string.update_bad_package)
                Updater.Verdict.NOT_NEWER -> activity.getString(R.string.update_not_newer)
                else -> activity.getString(R.string.update_bad_signature, Updater.RELEASES_PAGE)
            }
            MaterialAlertDialogBuilder(activity)
                .setMessage(msg)
                .setPositiveButton(R.string.update_open_page) { _, _ ->
                    try { activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(Updater.RELEASES_PAGE))) } catch (_: ActivityNotFoundException) { }
                }
                .setNegativeButton(R.string.cancel, null)
                .showSized()
            return
        }
        try {
            // The pre-N installer only accepts file:// (the APK is in the world-readable external cache there).
            val uri = if (Build.VERSION.SDK_INT >= 24) FileProvider.getUriForFile(activity, "${activity.packageName}.updates", file)
                else Uri.fromFile(file)
            activity.startActivity(
                Intent(Intent.ACTION_VIEW)
                    .setDataAndType(uri, "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (e: Exception) {
            Toast.makeText(activity, R.string.update_install_failed, Toast.LENGTH_LONG).show()
        }
    }
}
