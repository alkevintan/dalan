package com.aktivesolutions.dalan.ui

import android.content.Intent
import android.content.res.Configuration
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.aktivesolutions.dalan.R
import com.aktivesolutions.dalan.data.Repo
import com.google.android.material.R as MR
import com.google.android.material.button.MaterialButton
import io.reactivex.disposables.Disposable

/**
 * Sign in with a YouTube TV code: shows the code from [Repo.signIn], the user approves it at
 * yt.be/activate on another device, then the account is persisted by MediaServiceCore and we finish.
 * Polling stops after ~10 minutes (200 x 3 s in AuthService); any error just shows "Get new code".
 */
class SignInActivity : ThemedActivity() {
    private lateinit var codeView: TextView
    private lateinit var progress: View
    private lateinit var status: TextView
    private lateinit var retry: MaterialButton
    private lateinit var body: LinearLayout
    private lateinit var intro: LinearLayout
    private lateinit var card: LinearLayout
    private var action: Disposable? = null
    private var gotCode = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = getString(R.string.signin_title)

        intro = column(this)
        intro.addView(text(this, 24f).apply { setText(R.string.signin_instructions); setLineSpacing(dp(context, 4).toFloat(), 1f) })
        val buttons = row(this)
        val browser = Intent(Intent.ACTION_VIEW, Uri.parse("https://yt.be/activate"))
        if (browser.resolveActivity(packageManager) != null) {
            buttons.addView(tonalButton(this, getString(R.string.signin_open_browser), R.drawable.ic_open_in_new) {
                try { startActivity(browser) } catch (_: Exception) { }
            }, LinearLayout.LayoutParams(WRAP, dp(this, 48)).apply { rightMargin = dp(this@SignInActivity, 8) })
        }
        val cancel = textButton(this, getString(R.string.cancel)) { finish() }
        // Without the browser button its text lines up with the instructions.
        buttons.addView(cancel, LinearLayout.LayoutParams(WRAP, dp(this, 48)).apply { if (buttons.childCount == 0) leftMargin = -cancel.paddingLeft })
        intro.addView(buttons, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(this@SignInActivity, 24) })

        card = column(this)
        card.gravity = Gravity.CENTER_HORIZONTAL
        card.background = GradientDrawable().apply { cornerRadius = dp(this@SignInActivity, 28).toFloat(); setColor(themeColor(MR.attr.colorSurfaceContainerHigh)) }
        card.setPadding(dp(this, 16), dp(this, 32), dp(this, 16), dp(this, 32))
        card.addView(text(this, 22f, themeColor(R.attr.dalanAccent)).apply { setText(R.string.signin_url); gravity = Gravity.CENTER })
        codeView = text(this, 44f).apply {
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            gravity = Gravity.CENTER; setTextIsSelectable(true); maxLines = 1
            androidx.core.widget.TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(this, 24, 44, 2, android.util.TypedValue.COMPLEX_UNIT_SP)
        }
        card.addView(codeView, LinearLayout.LayoutParams(MATCH, dp(this, 64)).apply { topMargin = dp(this@SignInActivity, 16); bottomMargin = dp(this@SignInActivity, 16) })
        val wait = row(this)
        progress = inflate(this, R.layout.progress_wavy_circular, wait)
        wait.addView(progress)
        status = text(this, 14f, themeColor(R.attr.dalanTextSecondary))
        wait.addView(status, LinearLayout.LayoutParams(WRAP, WRAP).apply { leftMargin = dp(this@SignInActivity, 12) })
        card.addView(wait, LinearLayout.LayoutParams(WRAP, WRAP))
        retry = tonalButton(this, getString(R.string.retry), R.drawable.ic_refresh) { start() }
        card.addView(retry, LinearLayout.LayoutParams(WRAP, dp(this, 48)).apply { topMargin = dp(this@SignInActivity, 16) })

        body = LinearLayout(this)
        arrange()
        // Vertically centred when it fits, scrolls otherwise (small screens / landscape).
        val sv = ScrollView(this)
        sv.isFillViewport = true
        sv.addView(body, ViewGroup.LayoutParams(MATCH, MATCH))
        val root = column(this)
        root.addView(TopBar(this) { finish() }.apply { title.setText(R.string.signin_title) })
        root.addView(sv, LinearLayout.LayoutParams(MATCH, 0, 1f))
        setContentView(root)

        start()
    }

    /** Instructions next to the code, or above it on phones. */
    private fun arrange() {
        val wide = widthClass != WidthClass.COMPACT
        body.removeAllViews()
        body.orientation = if (wide) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        body.gravity = Gravity.CENTER
        val m = if (wide) dp(this, 32) else edgeMargin
        body.setPadding(m, dp(this, 8), m, dp(this, 24))
        if (wide) {
            body.addView(intro, LinearLayout.LayoutParams(0, WRAP, 1f).apply { rightMargin = dp(this@SignInActivity, 32) })
            body.addView(card, LinearLayout.LayoutParams(0, WRAP, 1f))
        } else {
            body.addView(intro, LinearLayout.LayoutParams(MATCH, WRAP))
            body.addView(card, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(this@SignInActivity, 32) })
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        arrange()
    }

    private fun start() {
        action?.dispose()
        gotCode = false
        codeView.text = ""
        codeView.visibility = View.INVISIBLE
        progress.visibility = View.VISIBLE
        retry.visibility = View.GONE
        status.setText(R.string.loading)
        action = Repo.signIn().subscribe(
            { code -> showCode(code) },
            { _ ->
                showError()
            },
            {
                if (!Repo.isSignedIn()) { showError(); return@subscribe }
                val acc = Repo.account()
                val name = acc?.name?.takeIf { it.isNotBlank() } ?: acc?.email?.takeIf { it.isNotBlank() }
                val msg = if (name != null) getString(R.string.signin_done, name) else getString(R.string.signin_done_generic)
                Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
                setResult(RESULT_OK)
                finish()
            },
        )
    }

    internal fun showCode(code: String) {
        gotCode = true
        codeView.text = code
        codeView.visibility = View.VISIBLE
        status.setText(R.string.signin_waiting)
    }

    private fun showError() {
        progress.visibility = View.GONE
        codeView.visibility = View.INVISIBLE
        status.setText(if (gotCode) R.string.signin_expired else R.string.signin_error)
        retry.setText(if (gotCode) R.string.signin_new_code else R.string.retry)
        retry.visibility = View.VISIBLE
    }

    override fun onDestroy() {
        action?.dispose()
        super.onDestroy()
    }
}
