package com.aktivesolutions.dalan.ui

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.ActivityInfo
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.OrientationEventListener
import android.view.ContextThemeWrapper
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.core.content.ContextCompat
import com.google.android.material.R as MR
import com.google.android.material.button.MaterialButton
import com.google.android.material.slider.Slider
import com.aktivesolutions.dalan.R
import com.aktivesolutions.dalan.data.Filters
import com.aktivesolutions.dalan.data.PlayQueue
import com.aktivesolutions.dalan.data.Repo
import com.aktivesolutions.dalan.player.PlaybackController
import com.aktivesolutions.dalan.player.PlaybackService
import com.aktivesolutions.dalan.player.SleepTimer
import com.aktivesolutions.dalan.util.ShareLinks
import com.aktivesolutions.dalan.util.VideoUrlParser
import com.google.android.exoplayer2.C
import com.google.android.exoplayer2.Player
import com.google.android.exoplayer2.ui.AspectRatioFrameLayout
import com.google.android.exoplayer2.ui.PlayerView
import com.liskovsoft.mediaserviceinterfaces.data.MediaItem
import com.liskovsoft.mediaserviceinterfaces.data.MediaItemMetadata
import java.util.Locale

/**
 * Full player screen. The SimpleExoPlayer lives in [PlaybackService]; this Activity binds to it,
 * attaches its PlayerView and draws the controls plus the info / related list.
 * Handles rotation itself (configChanges) so the player is never recreated.
 */
class PlayerActivity : ThemedActivity(), PlaybackController.Listener {

    override val playerTheme: Boolean get() = true

    private var service: PlaybackService? = null
    private var controller: PlaybackController? = null
    private var bound = false
    private val handler = Handler(Looper.getMainLooper())

    private lateinit var root: LinearLayout
    /** Video, with the info list below it. The related videos join that list, or get [relatedList] in the split layout. */
    private lateinit var mainColumn: LinearLayout
    private lateinit var playerFrame: FrameLayout
    private lateinit var playerView: PlayerView
    private lateinit var spinner: View
    private lateinit var statusBox: LinearLayout
    private lateinit var statusIcon: View
    private lateinit var statusText: TextView
    private lateinit var retryButton: Button
    private lateinit var controls: LinearLayout
    private lateinit var titleStrip: LinearLayout
    private lateinit var stripTitle: TextView
    private lateinit var stripSleep: MaterialButton
    private lateinit var seek: SeekSlider
    private lateinit var positionText: TextView
    private lateinit var durationText: TextView
    private lateinit var playPause: MaterialButton
    private lateinit var qualityBtn: Button
    private lateinit var ccBtn: MaterialButton
    private lateinit var speedBtn: Button
    private lateinit var fullscreenBtn: MaterialButton
    private lateinit var nextBtn: MaterialButton
    private lateinit var infoList: RecyclerView
    private lateinit var relatedList: RecyclerView
    private var split = false
    private val infoAdapter = PanelAdapter(relatedOnly = false)
    private val relatedAdapter = PanelAdapter(relatedOnly = true)
    private val panel = Panel()
    /** Takes the place of the info in [infoList] while the comments are open. */
    private var comments: CommentsAdapter? = null

    private var fullscreen = true
    /** Landscape was forced by the fullscreen button from portrait (lock kept until the device is physically landscape). */
    private var forcedLandscape = false
    private var resumed = false
    private val orientationListener by lazy {
        object : OrientationEventListener(this) {
            override fun onOrientationChanged(orientation: Int) {
                if (!forcedLandscape || orientation == ORIENTATION_UNKNOWN) return
                // Degrees from the natural orientation: landscape is 90/270 on portrait-natural devices (this tablet), 0/180 otherwise.
                val d = (orientation + (if (naturalLandscape()) 90 else 0)) % 180
                val nearLandscape = Math.abs(d - 90) <= 20
                if (nearLandscape && autoRotateOn()) releaseForcedLandscape()
            }
        }
    }
    private var controlsVisible = true
    private var dragging = false
    private var pendingIntent: Intent? = null
    private var started = false
    private var restored = false

    private val hideControls = Runnable { setControlsVisible(false) }
    private val ticker = object : Runnable {
        override fun run() {
            updateProgress()
            updateKeepScreenOn()
            updateSleep()
            handler.postDelayed(this, 500)
        }
    }

    private val playerListener = object : Player.EventListener {
        override fun onPlayerStateChanged(playWhenReady: Boolean, playbackState: Int) = updatePlayState()
    }

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            val s = (binder as PlaybackService.LocalBinder).service
            service = s
            val c = s.controller
            controller = c
            attach(s)
            // Only show video while visible: a connect that completes after onStop must not re-enable it.
            c.setVideoEnabled(started)
            updatePlayState()
            // After a recreation (process restore) the service already plays something: don't replay the launch intent.
            pendingIntent?.let { if (!(restored && c.videoId != null)) handleIntent(it) }
            pendingIntent = null
            c.metadata?.let { showMetadata(it) }
            if (c.metadata == null && (c.metadataFailed || c.formatInfo != null)) panel.failed()
            c.lastError?.let { onError(it, true) }
        }

        override fun onServiceDisconnected(name: ComponentName) {
            service = null; controller = null
        }
    }

    /** (Re-)attaches this activity to the service's player. Another PlayerActivity may have taken it over. */
    private fun attach(s: PlaybackService) {
        val c = s.controller
        c.listener = this
        if (playerView.player !== s.player) playerView.player = null
        playerView.player = s.player
        s.player.removeListener(playerListener)
        s.player.addListener(playerListener)
    }

    // ------------------------------------------------------------------ lifecycle

    private var filtersSeen = Filters.version

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        restored = savedInstanceState != null
        fullscreen = savedInstanceState?.getBoolean("fullscreen", true) ?: true
        forcedLandscape = savedInstanceState?.getBoolean("forcedLandscape", false) ?: false
        if (forcedLandscape) requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        buildUi()
        applyLayout()
        pendingIntent = intent
        val i = Intent(this, PlaybackService::class.java)
        startService(i)
        bound = bindService(i, connection, Context.BIND_AUTO_CREATE)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean("fullscreen", fullscreen)
        outState.putBoolean("forcedLandscape", forcedLandscape)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (controller != null) handleIntent(intent) else pendingIntent = intent
    }

    private fun handleIntent(intent: Intent) {
        val c = controller ?: return
        val extraId = intent.getStringExtra(EXTRA_VIDEO_ID)
        val parsed = when {
            extraId != null -> com.aktivesolutions.dalan.util.ParsedVideo(extraId, intent.getIntExtra(EXTRA_START_SECONDS, 0))
            intent.action == Intent.ACTION_VIEW -> VideoUrlParser.parse(intent.dataString)
            intent.action == Intent.ACTION_SEND -> VideoUrlParser.parseFromText(intent.getStringExtra(Intent.EXTRA_TEXT))
            else -> null
        }
        if (parsed != null) {
            // Re-start the service: onNewIntent reuses this activity without onCreate, and the session may have
            // been closed meanwhile (mini player / notification), which leaves it only bound (and marked closed).
            startService(Intent(this, PlaybackService::class.java))
            hint = Hint(parsed.videoId, intent.getStringExtra(EXTRA_TITLE), intent.getStringExtra(EXTRA_AUTHOR))
            if (parsed.videoId != c.videoId) panel.reset(parsed.videoId)
            c.open(parsed.videoId, parsed.startSeconds, mixId = intent.getStringExtra(EXTRA_MIX_ID))
        } else if (c.videoId == null) {
            // Nothing to show (e.g. notification tapped after the service died, or a bad link).
            Toast.makeText(this, R.string.empty, Toast.LENGTH_SHORT).show()
            service?.close() // don't leave an empty started service behind
            finish()
        }
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        updateOrientationListener()
        if (filtersSeen != Filters.version) { filtersSeen = Filters.version; panel.refilter() }
    }

    override fun onPause() {
        resumed = false
        updateOrientationListener()
        super.onPause()
    }

    override fun onStart() {
        super.onStart()
        started = true
        visibleCount++
        service?.let { attach(it) }
        controller?.setVideoEnabled(true)
        handler.post(ticker)
        Filters.addListener(filtersChanged)
        PlayQueue.addListener(queueChanged)
        queueChanged()
    }

    // A background change (AI slop list loaded, a related channel turned out to be listed): re-filter now.
    private val filtersChanged: () -> Unit = { filtersSeen = Filters.version; panel.refilter() }

    private val queueChanged: () -> Unit = { infoAdapter.notifyItemChanged(0); updateNextButton() }

    override fun onStop() {
        Filters.removeListener(filtersChanged)
        PlayQueue.removeListener(queueChanged)
        started = false
        visibleCount--
        handler.removeCallbacks(ticker)
        setKeepScreenOn(false)
        val c = controller
        // Audio only while no PlayerActivity is visible: saves CPU on weak devices. Pausing when the whole
        // app leaves the foreground (background play off) is handled app-wide by AppVisibility.
        if (c != null && visibleCount <= 0 && !isChangingConfigurations) c.setVideoEnabled(false)
        c?.savePosition()
        super.onStop()
    }

    override fun onDestroy() {
        orientationListener.disable()
        comments?.dispose()
        handler.removeCallbacksAndMessages(null)
        controller?.let { if (it.listener === this) it.listener = null }
        service?.player?.removeListener(playerListener)
        playerView.player = null
        if (bound) { unbindService(connection); bound = false }
        super.onDestroy()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        applyLayout()
        checkTheme() // uiMode is handled here (no recreation): only the info panel is re-themed
    }

    /** Theme setting / night mode changed: the video area stays black, so only the info panel and dialogs restyle. */
    override fun restyle(): Boolean {
        setTheme(Themes.themeRes(Themes.isDark(this), true))
        infoList.setBackgroundColor(themeColor(R.attr.dalanBg))
        relatedList.setBackgroundColor(themeColor(MR.attr.colorSurfaceContainerLow))
        infoList.adapter = comments ?: infoAdapter // a new adapter attach recycles the holders, so they are rebuilt with the new colours
        relatedList.adapter = relatedAdapter
        infoList.recycledViewPool.clear(); relatedList.recycledViewPool.clear()
        return true
    }

    // ------------------------------------------------------------------ UI construction

    /** The controls always sit on a dark scrim over the video, so they use the dark theme's colours in both themes. */
    private val dark by lazy { ContextThemeWrapper(this, R.style.Theme_Dalan_Player_Dark) }

    private fun buildUi() {
        root = LinearLayout(this)
        root.setBackgroundColor(Color.BLACK)

        playerFrame = FrameLayout(this)
        playerFrame.setBackgroundColor(Color.BLACK)
        playerView = PlayerView(this)
        playerView.useController = false
        playerView.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
        playerFrame.addView(playerView, FrameLayout.LayoutParams(-1, -1))
        // PlayerView ignores touches when useController=false, so the frame (its parent) handles taps.
        playerFrame.setOnClickListener { toggleControls() }

        spinner = inflate(dark, R.layout.loading_contained, playerFrame)
        spinner.contentDescription = getString(R.string.buffering)
        playerFrame.addView(spinner, FrameLayout.LayoutParams(dp(this, 48), dp(this, 48), Gravity.CENTER))
        statusText = text(this, 16f, Color.WHITE).apply { gravity = Gravity.CENTER; setPadding(dp(context, 24), 0, dp(context, 24), dp(context, 8)) }
        retryButton = tonalButton(dark, getString(R.string.retry), R.drawable.ic_refresh) { controller?.retry() }.apply { visibility = View.GONE }
        statusBox = column(this).apply { gravity = Gravity.CENTER_HORIZONTAL; visibility = View.GONE }
        statusIcon = ImageView(this).apply { setImageResource(R.drawable.ic_error) }
        statusBox.addView(statusIcon, LinearLayout.LayoutParams(dp(this, 40), dp(this, 40)).apply { bottomMargin = dp(this@PlayerActivity, 8) })
        statusBox.addView(statusText); statusBox.addView(retryButton, LinearLayout.LayoutParams(-2, dp(this, 48)))
        playerFrame.addView(statusBox, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))

        titleStrip = row(this)
        titleStrip.isClickable = true
        titleStrip.setBackgroundColor(resources.getColor(R.color.controls_scrim))
        titleStrip.setPadding(dp(this, 16), dp(this, 4), dp(this, 24), dp(this, 4))
        titleStrip.addView(iconButton(dark, R.drawable.ic_arrow_back, R.string.back, Color.WHITE) { finish() }, LinearLayout.LayoutParams(dp(this, 48), dp(this, 48)))
        stripTitle = text(this, 18f, Color.WHITE).apply { oneLine() }
        titleStrip.addView(stripTitle, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(this@PlayerActivity, 8) })
        stripSleep = label("") { showSleepDialog() }.apply { setIconResource(R.drawable.ic_sleep); iconSize = dp(context, 24); setPadding(dp(context, 12), 0, dp(context, 12), 0) }
        titleStrip.addView(stripSleep, LinearLayout.LayoutParams(-2, dp(this, 48)))
        titleStrip.addView(control(R.drawable.ic_share, R.string.share) { share() }, LinearLayout.LayoutParams(dp(this, 48), dp(this, 48)))
        titleStrip.visibility = View.GONE
        playerFrame.addView(titleStrip, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))

        controls = column(this)
        controls.isClickable = true // swallow taps on the bar so they don't toggle (hide) it
        controls.setBackgroundColor(resources.getColor(R.color.controls_scrim))
        val seekRow = row(this)
        seekRow.setPadding(dp(this, 8), 0, dp(this, 8), 0)
        seek = SeekSlider(dark)
        seek.contentDescription = getString(R.string.seek_bar)
        seek.trackInactiveTintList = ColorStateList.valueOf(0x4DFFFFFF)
        seek.setBufferColor(0x66FFFFFF)
        seek.onStep = { seekBy(it * 10_000L); scheduleHide() }
        positionText = timeView()
        durationText = timeView()
        seekRow.addView(positionText, LinearLayout.LayoutParams(-2, -2))
        seekRow.addView(seek, LinearLayout.LayoutParams(0, dp(this, 48), 1f))
        seekRow.addView(durationText, LinearLayout.LayoutParams(-2, -2))
        val buttons = row(this)
        val back10 = control(R.drawable.ic_replay_10, R.string.cd_replay_10) { seekBy(-10_000) }
        playPause = MaterialButton(dark, null, MR.attr.materialIconButtonFilledStyle).apply {
            setIconResource(R.drawable.ic_pause)
            iconSize = dp(context, 24)
            contentDescription = getString(R.string.play_pause)
            strokeWidth = dp(context, 3)
            strokeColor = ContextCompat.getColorStateList(context, R.color.focus_stroke)
            setOnClickListener { togglePlay(); scheduleHide() }
        }
        val fwd10 = control(R.drawable.ic_forward_10, R.string.cd_forward_10) { seekBy(10_000) }
        nextBtn = control(R.drawable.ic_skip_next, R.string.play_next_now) { controller?.playNext() }
        nextBtn.visibility = View.GONE
        qualityBtn = label("") { showQualityDialog() }
        qualityBtn.contentDescription = getString(R.string.cd_quality)
        ccBtn = control(R.drawable.ic_cc_off, R.string.cd_captions) { showCaptionDialog() }
        speedBtn = label("1×") { showSpeedDialog() }
        speedBtn.contentDescription = getString(R.string.cd_speed)
        fullscreenBtn = control(R.drawable.ic_fullscreen, R.string.cd_fullscreen) { toggleFullscreen() }
        // 48dp targets; the smallest phones (320dp) cannot fit seven of them.
        val compact = widthClass == WidthClass.COMPACT && !isLandscape
        val box = dp(this, if (resources.configuration.screenWidthDp < 352) 42 else 48)
        val big = dp(this, if (compact) 48 else 56)
        val gap = if (compact) 0 else dp(this, 8)
        buttons.addView(back10, LinearLayout.LayoutParams(box, dp(this, 48)))
        buttons.addView(playPause, LinearLayout.LayoutParams(big, big).apply { leftMargin = gap; rightMargin = gap })
        buttons.addView(fwd10, LinearLayout.LayoutParams(box, dp(this, 48)))
        // No room for it in portrait on a phone; the queue row below the video has one.
        if (!compact) buttons.addView(nextBtn, LinearLayout.LayoutParams(box, dp(this, 48)))
        buttons.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        buttons.addView(qualityBtn, LinearLayout.LayoutParams(-2, dp(this, 48)))
        buttons.addView(ccBtn, LinearLayout.LayoutParams(box, dp(this, 48)).apply { leftMargin = gap })
        buttons.addView(speedBtn, LinearLayout.LayoutParams(-2, dp(this, 48)).apply { leftMargin = gap })
        buttons.addView(fullscreenBtn, LinearLayout.LayoutParams(box, dp(this, 48)).apply { leftMargin = gap })
        controls.addView(seekRow, LinearLayout.LayoutParams(-1, -2)); controls.addView(buttons, LinearLayout.LayoutParams(-1, -2))
        playerFrame.addView(controls, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))

        seek.addOnChangeListener { _, value, fromUser ->
            if (fromUser) positionText.text = clock(value.toLong())
            // Accessibility actions change the value without a touch: there is no release to wait for.
            if (fromUser && !dragging) service?.player?.seekTo(value.toLong())
        }
        seek.addOnSliderTouchListener(object : Slider.OnSliderTouchListener {
            override fun onStartTrackingTouch(s: Slider) { dragging = true; handler.removeCallbacks(hideControls) }
            override fun onStopTrackingTouch(s: Slider) {
                dragging = false
                if (seek.hasDuration) service?.player?.seekTo(s.value.toLong())
                scheduleHide()
            }
        })

        infoList = panelList(infoAdapter, themeColor(R.attr.dalanBg))
        relatedList = panelList(relatedAdapter, themeColor(MR.attr.colorSurfaceContainerLow))

        mainColumn = column(this)
        mainColumn.addView(playerFrame)
        mainColumn.addView(infoList)
        root.addView(mainColumn)
        root.addView(relatedList)
        setContentView(root)
    }

    private fun panelList(a: PanelAdapter, color: Int) = RecyclerView(this).apply {
        setBackgroundColor(color)
        layoutManager = GridLayoutManager(this@PlayerActivity, 1)
        adapter = a
        clipToPadding = false
        addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrollStateChanged(rv: RecyclerView, newState: Int) {
                ImageLoader.setPaused(newState == RecyclerView.SCROLL_STATE_SETTLING)
            }
        })
    }

    private fun timeView() = text(this, 12f, Color.WHITE, medium = true).apply { text = clock(0); gravity = Gravity.CENTER; fontFeatureSettings = "tnum" }

    private fun label(label: String, onClick: () -> Unit): MaterialButton = textButton(dark, label) { onClick(); scheduleHide() }.apply {
        setTextColor(Color.WHITE); textSize = 14f; minWidth = dp(context, 48); minimumWidth = minWidth; oneLine()
        setPadding(dp(context, 6), 0, dp(context, 6), 0)
    }

    private fun control(icon: Int, desc: Int, onClick: () -> Unit) = iconButton(dark, icon, desc, Color.WHITE) { onClick(); scheduleHide() }

    /** Remotes and keyboards: any direction key brings hidden controls back, with the focus on play / pause. */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val dpad = event.keyCode in KeyEvent.KEYCODE_DPAD_UP..KeyEvent.KEYCODE_DPAD_CENTER || event.keyCode == KeyEvent.KEYCODE_ENTER
        if (dpad && !controlsVisible && (infoList.visibility != View.VISIBLE || playerFrame.isFocused || currentFocus == null)) {
            if (event.action == KeyEvent.ACTION_DOWN) { setControlsVisible(true); playPause.requestFocus() }
            return true
        }
        if (dpad && controlsVisible) scheduleHide()
        return super.dispatchKeyEvent(event)
    }

    /**
     * Arranges the player and the info for the window size and fullscreen state: fullscreen video; video and info with a
     * related pane beside them (wide or landscape windows); or everything in one column.
     */
    private fun applyLayout() {
        val cfg = resources.configuration
        val w = dp(this, cfg.screenWidthDp)
        val full = isLandscape && fullscreen
        split = isLandscape && !full
        if (full) {
            mainColumn.layoutParams = LinearLayout.LayoutParams(-1, -1)
            playerFrame.layoutParams = LinearLayout.LayoutParams(-1, -1)
        } else {
            val pane = if (!split) 0 else if (cfg.screenWidthDp >= 840) dp(this, 360) else w * 2 / 5
            mainColumn.layoutParams = LinearLayout.LayoutParams(0, -1, 1f)
            playerFrame.layoutParams = LinearLayout.LayoutParams(-1, (w - pane) * 9 / 16)
            relatedList.layoutParams = LinearLayout.LayoutParams(pane, -1)
            infoList.layoutParams = LinearLayout.LayoutParams(-1, 0, 1f)
            // Related videos: two columns under the video on medium windows, one everywhere else.
            val cols = if (!split && widthClass != WidthClass.COMPACT) 2 else 1
            (infoList.layoutManager as GridLayoutManager).apply {
                spanCount = cols
                spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
                    override fun getSpanSize(position: Int) = if (comments == null && infoAdapter.getItemViewType(position) == TYPE_VIDEO) 1 else cols
                }
            }
            infoList.setPadding(edgeMargin - dp(this, 8), 0, edgeMargin - dp(this, 8), dp(this, 8))
            relatedList.setPadding(dp(this, 8), 0, dp(this, 8), dp(this, 8))
        }
        infoList.visibility = if (full) View.GONE else View.VISIBLE
        relatedList.visibility = if (split) View.VISIBLE else View.GONE
        titleStrip.visibility = if (full && controlsVisible) View.VISIBLE else View.GONE
        val side = dp(this, if (full) 16 else 8)
        controls.setPadding(side, dp(this, 4), side, dp(this, 8))
        // In a small player the bar covers the middle: centre the spinner and errors in what is left above it.
        val frameH = if (full) dp(this, cfg.screenHeightDp) else playerFrame.layoutParams.height
        val small = frameH < dp(this, 300)
        for (v in listOf(spinner, statusBox)) v.layoutParams = (v.layoutParams as FrameLayout.LayoutParams).apply { bottomMargin = if (small) dp(this@PlayerActivity, 112) / 2 else 0 }
        statusIcon.visibility = if (small) View.GONE else View.VISIBLE
        statusText.maxLines = if (small) 2 else 6
        applyImmersive(full)
        panel.changed()
        fullscreenBtn.setIconResource(if (full) R.drawable.ic_fullscreen_exit else R.drawable.ic_fullscreen)
        fullscreenBtn.contentDescription = getString(if (full) R.string.cd_exit_fullscreen else R.string.cd_fullscreen)
        root.requestLayout()
    }

    @Suppress("DEPRECATION")
    private fun applyImmersive(on: Boolean) {
        window.decorView.systemUiVisibility = if (on) {
            View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        } else View.SYSTEM_UI_FLAG_VISIBLE
    }

    private fun autoRotateOn(): Boolean = try {
        Settings.System.getInt(contentResolver, Settings.System.ACCELEROMETER_ROTATION, 0) == 1
    } catch (e: Exception) { false }

    @Suppress("DEPRECATION")
    private fun naturalLandscape(): Boolean {
        val rot = windowManager.defaultDisplay.rotation
        val landscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        return landscape == (rot == android.view.Surface.ROTATION_0 || rot == android.view.Surface.ROTATION_180)
    }

    private fun releaseForcedLandscape() {
        forcedLandscape = false
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        updateOrientationListener()
    }

    private fun updateOrientationListener() {
        if (forcedLandscape && resumed && orientationListener.canDetectOrientation()) orientationListener.enable()
        else orientationListener.disable()
    }

    private fun toggleFullscreen() {
        val landscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        if (!landscape) {
            fullscreen = true
            forcedLandscape = true
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            updateOrientationListener()
        } else if (forcedLandscape) {
            // Exit: hand orientation back to the system (portrait under rotation lock); keep fullscreen as the landscape default.
            forcedLandscape = false
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            updateOrientationListener()
        } else {
            fullscreen = !fullscreen
            applyLayout()
        }
    }

    // ------------------------------------------------------------------ controls

    private fun toggleControls() = setControlsVisible(!controlsVisible)

    private fun setControlsVisible(v: Boolean) {
        controlsVisible = v
        controls.visibility = if (v) View.VISIBLE else View.GONE
        titleStrip.visibility = if (v && isLandscape && fullscreen) View.VISIBLE else View.GONE
        handler.removeCallbacks(hideControls)
        if (v) scheduleHide()
    }

    private fun scheduleHide() {
        handler.removeCallbacks(hideControls)
        if (service?.player?.playWhenReady == true) handler.postDelayed(hideControls, 3500)
    }

    private fun togglePlay() { controller?.togglePlay() }

    private fun seekBy(deltaMs: Long) {
        val p = service?.player ?: return
        val dur = p.duration
        var t = p.currentPosition + deltaMs
        if (dur != C.TIME_UNSET) t = t.coerceAtMost(dur)
        p.seekTo(t.coerceAtLeast(0))
    }

    private var keepOnApplied = false

    private fun setKeepScreenOn(on: Boolean) {
        if (on == keepOnApplied) return
        keepOnApplied = on
        if (on) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    /** Window-level keep-awake: stays on through IDLE/loading gaps while playWhenReady; off when paused, ended or errored. */
    private fun updateKeepScreenOn() {
        val p = service?.player
        setKeepScreenOn(p != null && p.playWhenReady && controller?.lastError == null &&
            p.playbackState != Player.STATE_ENDED)
    }

    private fun updatePlayState() {
        updateKeepScreenOn()
        val p = service?.player ?: return
        val playing = p.playWhenReady && p.playbackState != Player.STATE_ENDED && p.playbackState != Player.STATE_IDLE
        playPause.setIconResource(if (playing) R.drawable.ic_pause else R.drawable.ic_play)
        spinner.visibility = if (p.playbackState == Player.STATE_BUFFERING ||
            (p.playbackState == Player.STATE_IDLE && controller?.lastError == null && controller?.videoId != null)) View.VISIBLE else View.GONE
        if (playing) scheduleHide() else { handler.removeCallbacks(hideControls); if (!controlsVisible) setControlsVisible(true) }
        speedBtn.text = String.format(Locale.US, "%s×", trimSpeed(controller?.speed ?: 1f))
        updateQualityLabel()
        updateNextButton()
    }

    private fun updateNextButton() { nextBtn.visibility = if (controller?.canSkip == true) View.VISIBLE else View.GONE }

    private fun updateQualityLabel() {
        val c = controller ?: return
        val h = c.chosenHeight()
        val shown = h ?: c.currentHeight().takeIf { it > 0 }
        val label = if (h != null) "${h}p" else if (shown != null) "${getString(R.string.auto)}, ${shown}p" else null
        qualityBtn.contentDescription = if (label != null) "${getString(R.string.cd_quality)}, $label" else getString(R.string.cd_quality)
        qualityBtn.text = if (shown != null) "${shown}p" else getString(R.string.auto)
        ccBtn.setIconResource(if (c.chosenCaption != null) R.drawable.ic_cc_on else R.drawable.ic_cc_off)
    }

    private fun updateProgress() {
        val p = service?.player ?: return
        if (dragging) return
        val dur = p.duration
        val known = dur != C.TIME_UNSET && dur > 0
        seek.setTimes(p.currentPosition.coerceAtLeast(0), p.bufferedPosition, if (known) dur else 0)
        positionText.text = clock(p.currentPosition)
        durationText.text = if (known) clock(dur) else ""
    }

    private fun clock(ms: Long) = formatDuration(ms).ifEmpty { "0:00" }

    private fun trimSpeed(s: Float) = if (s == s.toInt().toFloat()) s.toInt().toString() else s.toString()

    // ------------------------------------------------------------------ dialogs

    private fun showQualityDialog() {
        val c = controller ?: return
        val heights = c.availableHeights()
        val labels = ArrayList<String>().apply { add(if (c.currentHeight() > 0) "${getString(R.string.auto)} (${c.currentHeight()}p)" else getString(R.string.auto)); heights.forEach { add("${it}p") } }
        val chosen = c.chosenHeight()
        val checked = if (chosen == null) 0 else (heights.indexOf(chosen) + 1).coerceAtLeast(0)
        Sheets.choose(this, R.string.quality, labels, checked) { which ->
            c.setQuality(if (which == 0) null else heights[which - 1]); updateQualityLabel()
        }
    }

    private fun showSpeedDialog() {
        val c = controller ?: return
        val speeds = floatArrayOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f)
        val labels = speeds.map { "${trimSpeed(it)}×" }
        Sheets.choose(this, R.string.speed, labels, speeds.toList().indexOf(c.speed)) { which ->
            c.setSpeed(speeds[which]); updatePlayState()
        }
    }

    private fun showCaptionDialog() {
        val c = controller ?: return
        val tracks = c.captionTracks()
        if (tracks.isEmpty()) { Toast.makeText(this, R.string.no_captions, Toast.LENGTH_SHORT).show(); return }
        val labels = ArrayList<String>().apply {
            add(getString(R.string.captions_off))
            tracks.forEach { add((it.name ?: it.languageCode ?: "?") + if (it.type == "asr") " (auto)" else "") }
        }
        val checked = c.chosenCaption?.let { cc -> tracks.indexOfFirst { it.vssId == cc.vssId } + 1 } ?: 0
        Sheets.choose(this, R.string.captions, labels, checked.coerceAtLeast(0)) { which ->
            c.setCaption(if (which == 0) null else tracks[which - 1]); updateQualityLabel()
        }
    }

    // ------------------------------------------------------------------ sharing, sleep timer

    /** Asks whether to start at the current moment, once the video has played for a bit. */
    private fun share() {
        val c = controller ?: return
        val id = c.videoId ?: return
        val link = ShareLinks.video(id) ?: return
        val title = panel.title
        val p = c.player
        val at = (p.currentPosition / 1000).toInt()
        if (at < SHARE_FROM_S || c.formatInfo?.isLive == true || p.playbackState == Player.STATE_ENDED) { ShareUi.send(this, link, title); return }
        Sheets.menu(this, R.string.share, listOf(
            Triple(R.drawable.ic_share, getString(R.string.share_video)) { ShareUi.send(this, link, title) },
            Triple(R.drawable.ic_play_circle, getString(R.string.share_from, clock(at * 1000L))) { ShareUi.send(this, ShareLinks.video(id, at) ?: link, title) },
        ))
    }

    private fun showSleepDialog() {
        val timer = controller?.sleepTimer ?: return
        val choices = listOf(SleepTimer.OFF) + SleepTimer.MINUTES + SleepTimer.END_OF_VIDEO
        val labels = choices.map {
            when (it) {
                SleepTimer.OFF -> getString(R.string.sleep_off)
                SleepTimer.END_OF_VIDEO -> getString(R.string.sleep_end)
                else -> (if (it == 60) getString(R.string.sleep_hour) else resources.getQuantityString(R.plurals.sleep_minutes, it, it)).let { t -> if (it == timer.choice) getString(R.string.sleep_left, t, timer.minutesLeft) else t }
            }
        }
        Sheets.choose(this, R.string.sleep_timer, labels, choices.indexOf(timer.choice)) { timer.set(choices[it]) }
    }

    /** What the sleep timer's buttons say: null when it is off. */
    private fun sleepLabel(): String? {
        val t = controller?.sleepTimer ?: return null
        return when {
            !t.isOn -> null
            t.choice == SleepTimer.END_OF_VIDEO -> getString(R.string.sleep_end_short)
            else -> getString(R.string.sleep_left_short, t.minutesLeft)
        }
    }

    private var sleepShown: String? = ""

    private fun updateSleep() {
        val label = sleepLabel()
        if (label == sleepShown) return
        sleepShown = label
        stripSleep.text = label.orEmpty()
        stripSleep.iconPadding = if (label == null) 0 else dp(this, 6)
        val color = if (label == null) Color.WHITE else dark.themeColor(androidx.appcompat.R.attr.colorPrimary)
        stripSleep.setTextColor(color)
        stripSleep.iconTint = ColorStateList.valueOf(color)
        stripSleep.contentDescription = sleepDescription(label)
        (infoList.findViewHolderForAdapterPosition(0) as? HeaderHolder)?.let { bindSleep(it) }
    }

    private fun sleepDescription(label: String?) = getString(R.string.sleep_timer) + if (label == null) "" else ", $label"

    private fun bindSleep(h: HeaderHolder) {
        val label = sleepLabel()
        val on = label != null
        h.sleep.text = label ?: getString(R.string.sleep_timer)
        h.sleep.contentDescription = sleepDescription(label)
        val fg = themeColor(if (on) MR.attr.colorOnPrimary else MR.attr.colorOnSecondaryContainer)
        h.sleep.backgroundTintList = ColorStateList.valueOf(themeColor(if (on) androidx.appcompat.R.attr.colorPrimary else MR.attr.colorSecondaryContainer))
        h.sleep.setTextColor(fg)
        h.sleep.iconTint = ColorStateList.valueOf(fg)
    }

    override fun onSleepTimerChanged() = updateSleep()

    // ------------------------------------------------------------------ PlaybackController.Listener

    override fun onVideoOpened(videoId: String) {
        // Keep the activity's intent in step with what is playing (autoplay-next, related taps), so re-handling it is harmless.
        panel.reset(videoId)
        setIntent(Intent(this, PlayerActivity::class.java).putExtra(EXTRA_VIDEO_ID, videoId)
            .putExtra(EXTRA_TITLE, hint?.title).putExtra(EXTRA_AUTHOR, hint?.author).putExtra(EXTRA_MIX_ID, controller?.mixId))
        statusBox.visibility = View.GONE; retryButton.visibility = View.GONE
        updatePlayState()
    }

    override fun onMetadata(metadata: MediaItemMetadata) = showMetadata(metadata)

    private fun showMetadata(m: MediaItemMetadata) {
        panel.setMetadata(m)
        updateNextButton()
    }

    // ------------------------------------------------------------------ comments

    private fun openComments(key: String) = showComments(CommentsAdapter(this, key) { closeComments() })

    internal fun showComments(a: CommentsAdapter) {
        comments?.dispose()
        comments = a
        infoList.adapter = a
    }

    /** False if they weren't open. */
    private fun closeComments(): Boolean {
        val a = comments ?: return false
        a.dispose()
        comments = null
        infoList.adapter = infoAdapter
        return true
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        // In fullscreen the comments aren't on the screen: Back leaves the player as usual.
        if (infoList.visibility == View.VISIBLE && closeComments()) return
        super.onBackPressed()
    }

    // ------------------------------------------------------------------ rating

    /** Sets the rating to [status], or takes it back when it is that already. */
    private fun rate(status: Int) {
        val id = controller?.videoId ?: return
        val old = panel.likeStatus
        val new = if (old == status) MediaItemMetadata.LIKE_STATUS_INDIFFERENT else status
        panel.likeStatus = new
        infoAdapter.notifyItemChanged(0)
        Repo.setLikeStatus(id, old, new).subscribe({ }, {
            if (!alive()) return@subscribe
            Toast.makeText(this, R.string.like_failed, Toast.LENGTH_SHORT).show()
            if (controller?.videoId == id && panel.likeStatus == new) { panel.likeStatus = old; infoAdapter.notifyItemChanged(0) }
        })
    }

    override fun onError(message: String, retryable: Boolean) {
        statusText.text = message
        statusBox.visibility = View.VISIBLE
        retryButton.visibility = if (retryable) View.VISIBLE else View.GONE
        spinner.visibility = View.GONE
        panel.failed()
        setControlsVisible(true)
        updateKeepScreenOn()
    }

    override fun onErrorCleared() {
        statusBox.visibility = View.GONE; retryButton.visibility = View.GONE
        updateKeepScreenOn()
    }

    override fun onTracksChanged() = updateQualityLabel()

    override fun onMetadataFailed() = panel.failed()

    // ------------------------------------------------------------------ info + related list

    /** What is known about a video before it has loaded: from the tapped card, or the related list for autoplay. */
    private class Hint(val videoId: String, val title: String?, val author: String?)
    private var hint: Hint? = null

    /** The data behind the info and related lists. */
    private inner class Panel {
        var meta: MediaItemMetadata? = null
        private var rawRelated: List<MediaItem> = emptyList()
        var related: List<MediaItem> = emptyList()
            private set
        private val dismissed = ArrayList<MediaItem>()
        var descExpanded = false
        /** MediaItemMetadata.LIKE_STATUS_*: what YouTube said, then what the user picks. */
        var likeStatus = MediaItemMetadata.LIKE_STATUS_INDIFFERENT

        val title get() = meta?.title ?: controller?.formatInfo?.title ?: hint?.title ?: ""
        val author get() = meta?.author ?: controller?.formatInfo?.author ?: hint?.author ?: ""
        val channelId get() = meta?.channelId ?: controller?.formatInfo?.channelId

        fun changed() {
            stripTitle.text = title
            infoAdapter.notifyDataSetChanged(); relatedAdapter.notifyDataSetChanged()
        }

        fun reset(videoId: String) {
            if (hint?.videoId != videoId) hint = rawRelated.firstOrNull { it.videoId == videoId }?.let { Hint(videoId, it.title, it.author) }
                ?: PlayQueue.find(videoId)?.let { Hint(videoId, it.title, it.author) }
            closeComments()
            likeStatus = MediaItemMetadata.LIKE_STATUS_INDIFFERENT
            meta = null; rawRelated = emptyList(); related = emptyList(); dismissed.clear(); descExpanded = false
            changed()
        }

        /** The video failed to load, or its metadata did: show what is known. */
        fun failed() = changed()

        fun setMetadata(m: MediaItemMetadata) {
            meta = m
            likeStatus = m.likeStatus
            rawRelated = m.suggestions.orEmpty().flatMap { it.mediaItems.orEmpty() }.filter { !it.videoId.isNullOrEmpty() }
            refilter()
        }

        /** Hides related videos the content filters (or "Not interested") remove. */
        fun refilter() {
            related = Filters.filter(rawRelated).let { l -> if (dismissed.isEmpty()) l else l.filter { x -> dismissed.none { it === x } } }
            changed()
        }

        fun dismiss(item: MediaItem) { dismissed.add(item); item.videoId?.let { v -> controller?.skipForAutoplay(v) }; refilter() }
    }

    /** Rows: the info header (not when [relatedOnly]), then the "Related videos" label and the videos. */
    private inner class PanelAdapter(private val relatedOnly: Boolean) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        private val headers get() = if (relatedOnly) 0 else 1
        private val showRelated get() = panel.related.isNotEmpty() && relatedOnly == split

        override fun getItemCount() = headers + if (showRelated) 1 + panel.related.size else 0
        override fun getItemViewType(position: Int) = if (position < headers) TYPE_HEADER else if (position == headers) TYPE_LABEL else TYPE_VIDEO

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder = when (viewType) {
            TYPE_HEADER -> HeaderHolder(buildHeader())
            TYPE_LABEL -> object : RecyclerView.ViewHolder(text(this@PlayerActivity, 16f, medium = true).apply {
                setText(R.string.related)
                setPadding(dp(context, 8), dp(context, 12), dp(context, 8), dp(context, 8))
                layoutParams = RecyclerView.LayoutParams(-1, -2)
            }) {}
            else -> rowHolder(parent, if (split || widthClass == WidthClass.COMPACT) 144 else 160, 8)
        }

        override fun onBindViewHolder(h: RecyclerView.ViewHolder, position: Int) {
            if (h is HeaderHolder) { bindHeader(h); return }
            if (h !is CardHolder) return
            val item = panel.related[position - headers - 1]
            h.bind(item, dp(this@PlayerActivity, 160))
            h.itemView.setOnClickListener {
                val mixId = controller?.mixId?.takeIf { it == item.playlistId } // a song of the current mix keeps the mix going
                item.videoId?.let { id -> Nav.openVideo(this@PlayerActivity, id, item.title, item.author, mixId) }
            }
            h.itemView.setOnLongClickListener {
                FilterUi.showItemMenu(this@PlayerActivity, item, { panel.refilter() }, { panel.dismiss(it) })
                true
            }
        }

        // The header can come back from the list's cache without being bound again.
        override fun onViewAttachedToWindow(h: RecyclerView.ViewHolder) { if (h is HeaderHolder) bindSleep(h) }

        override fun onViewRecycled(h: RecyclerView.ViewHolder) { if (h is CardHolder) ImageLoader.cancel(h.thumb) }

        private fun bindHeader(h: HeaderHolder) {
            val m = panel.meta
            h.title.text = panel.title
            val author = panel.author
            h.name.text = author
            h.channel.visibility = if (author.isBlank()) View.GONE else View.VISIBLE
            val clickable = !panel.channelId.isNullOrEmpty()
            h.channel.isEnabled = clickable
            h.chevron.visibility = if (clickable) View.VISIBLE else View.INVISIBLE
            val face = "$author|${m?.authorImageUrl}"
            if (h.face != face) {
                h.face = face
                h.avatarBox.removeAllViews()
                h.avatarBox.addView(avatar(this@PlayerActivity, m?.authorImageUrl, author, 40))
            }
            h.channel.setOnClickListener {
                val id = panel.channelId ?: return@setOnClickListener
                startActivity(
                    Intent(this@PlayerActivity, ChannelActivity::class.java)
                        .putExtra(ChannelActivity.EXTRA_CHANNEL_ID, id)
                        .putExtra(ChannelActivity.EXTRA_NAME, author)
                        .putExtra(ChannelActivity.EXTRA_AVATAR, m?.authorImageUrl)
                )
            }
            h.stats.text = listOfNotNull(m?.viewCount?.takeIf { it.isNotBlank() }, m?.publishedDate?.takeIf { it.isNotBlank() }).joinToString(" · ")
            h.stats.visibility = if (h.stats.text.isEmpty()) View.GONE else View.VISIBLE
            val desc = m?.description ?: controller?.formatInfo?.description ?: ""
            h.desc.text = desc
            h.desc.visibility = if (desc.isBlank()) View.GONE else View.VISIBLE
            h.desc.maxLines = if (panel.descExpanded) Int.MAX_VALUE else 3
            h.more.text = getString(if (panel.descExpanded) R.string.show_less else R.string.show_more)
            h.more.visibility = if (desc.length > 120 || desc.count { it == '\n' } >= 3) View.VISIBLE else View.GONE
            h.more.setOnClickListener { panel.descExpanded = !panel.descExpanded; notifyItemChanged(0) }
            bindActions(h, m)
        }

        private fun bindActions(h: HeaderHolder, m: MediaItemMetadata?) {
            val rating = if (m != null && Repo.isSignedIn()) View.VISIBLE else View.GONE
            h.like.visibility = rating; h.dislike.visibility = rating; h.save.visibility = rating
            h.share.setOnClickListener { share() }
            h.sleep.setOnClickListener { showSleepDialog() }
            bindSleep(h)
            val liked = panel.likeStatus == MediaItemMetadata.LIKE_STATUS_LIKE
            val disliked = panel.likeStatus == MediaItemMetadata.LIKE_STATUS_DISLIKE
            h.like.text = m?.likeCount?.takeIf { it.isNotBlank() } ?: getString(R.string.like)
            h.like.contentDescription = getString(R.string.like)
            h.like.setIconResource(if (liked) R.drawable.ic_thumb_up_on else R.drawable.ic_thumb_up)
            h.like.isSelected = liked // read out by screen readers
            h.dislike.setIconResource(if (disliked) R.drawable.ic_thumb_down_on else R.drawable.ic_thumb_down)
            h.dislike.isSelected = disliked
            h.like.setOnClickListener { rate(MediaItemMetadata.LIKE_STATUS_LIKE) }
            h.dislike.setOnClickListener { rate(MediaItemMetadata.LIKE_STATUS_DISLIKE) }
            h.save.setOnClickListener { controller?.videoId?.let { PlaylistUi.save(this@PlayerActivity, it) } }

            val key = m?.commentsKey
            h.comments.visibility = if (key.isNullOrEmpty()) View.GONE else View.VISIBLE
            h.comments.setOnClickListener { key?.let { openComments(it) } }

            val next = PlayQueue.first
            h.queue.visibility = if (next == null) View.GONE else View.VISIBLE
            h.queueTitle.text = getString(R.string.queue) + " · " + resources.getQuantityString(R.plurals.queue_videos, PlayQueue.size, PlayQueue.size)
            h.queueNext.text = getString(R.string.queue_next_title, next?.title.orEmpty())
        }

        private fun buildHeader(): HeaderViews {
            val c = this@PlayerActivity
            val secondary = themeColor(R.attr.dalanTextSecondary)
            val box = column(c)
            box.setPadding(dp(c, 8), dp(c, 12), dp(c, 8), dp(c, 4))
            box.layoutParams = RecyclerView.LayoutParams(-1, -2)
            val title = text(c, 22f)
            val stats = text(c, 14f, secondary)
            val channel = row(c).apply { minimumHeight = dp(c, 56); setBackgroundResource(selectableRes()); isFocusable = true; actAsButton() }
            val avatarBox = FrameLayout(c)
            val name = text(c, 16f, medium = true).apply { oneLine() }
            val chevron = ImageView(c).apply { setImageDrawable(glyph(R.drawable.ic_chevron_right, secondary)) }
            channel.addView(avatarBox, LinearLayout.LayoutParams(dp(c, 40), dp(c, 40)))
            channel.addView(name, LinearLayout.LayoutParams(-2, -2, 0f).apply { leftMargin = dp(c, 12); rightMargin = dp(c, 12) })
            channel.addView(chevron, LinearLayout.LayoutParams(dp(c, 24), dp(c, 24)))
            val desc = text(c, 14f).apply { setLineSpacing(dp(c, 3).toFloat(), 1f); ellipsize = android.text.TextUtils.TruncateAt.END }
            val more = textButton(c, "") {}.apply { setPadding(0, 0, dp(c, 12), 0); minWidth = 0; minimumWidth = 0; gravity = Gravity.START or Gravity.CENTER_VERTICAL }
            box.addView(title)
            box.addView(stats, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(c, 4) })
            box.addView(channel, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(c, 8); bottomMargin = dp(c, 8) })
            box.addView(desc)
            box.addView(more, LinearLayout.LayoutParams(-2, dp(c, 48)))
            val actions = row(c)
            val gap = { LinearLayout.LayoutParams(WRAP, dp(c, 48)).apply { rightMargin = dp(c, 8) } }
            val like = tonalButton(c, "", R.drawable.ic_thumb_up) {} as MaterialButton
            val dislike = iconButton(c, R.drawable.ic_thumb_down, R.string.dislike) {} as MaterialButton
            val save = tonalButton(c, getString(R.string.save), R.drawable.ic_playlist_add) {}
            val share = tonalButton(c, getString(R.string.share), R.drawable.ic_share) {}
            val sleep = tonalButton(c, getString(R.string.sleep_timer), R.drawable.ic_sleep) {} as MaterialButton
            actions.addView(like, gap()); actions.addView(dislike, LinearLayout.LayoutParams(dp(c, 48), dp(c, 48)).apply { rightMargin = dp(c, 8) })
            actions.addView(share, gap()); actions.addView(sleep, gap()); actions.addView(save, gap())
            val actionsScroll = HorizontalScrollView(c).apply { isHorizontalScrollBarEnabled = false; addView(actions) } // phones can't fit them all
            box.addView(actionsScroll, 3, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(c, 8) }) // above the description

            val comments = panelRow(R.drawable.ic_comment)
            comments.addView(text(c, 16f, medium = true).apply { setText(R.string.comments) }, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(c, 16) })
            comments.addView(ImageView(c).apply { setImageDrawable(glyph(R.drawable.ic_chevron_right, secondary)) }, LinearLayout.LayoutParams(dp(c, 24), dp(c, 24)).apply { rightMargin = dp(c, 12) })
            box.addView(comments, LinearLayout.LayoutParams(-1, -2))

            val queue = panelRow(R.drawable.ic_queue)
            val queueTexts = column(c)
            val queueTitle = text(c, 16f, medium = true).apply { oneLine() }
            val queueNext = text(c, 14f, secondary).apply { oneLine() }
            queueTexts.addView(queueTitle); queueTexts.addView(queueNext)
            queue.addView(queueTexts, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(c, 16) })
            queue.addView(iconButton(c, R.drawable.ic_skip_next, R.string.play_next_now) { controller?.playNext() }, LinearLayout.LayoutParams(dp(c, 48), dp(c, 48)))
            queue.setOnClickListener { startActivity(Intent(c, QueueActivity::class.java)) }
            box.addView(queue, LinearLayout.LayoutParams(-1, -2))
            return HeaderViews(box, title, stats, channel, avatarBox, name, chevron, desc, more, like, dislike, share, sleep, save, comments, queue, queueTitle, queueNext)
        }
    }

    /** A tappable row of the info header, starting with [icon]. */
    private fun panelRow(icon: Int) = row(this).apply {
        minimumHeight = dp(context, 56)
        setBackgroundResource(selectableRes())
        isFocusable = true
        actAsButton()
        addView(ImageView(context).apply { setImageDrawable(glyph(icon, themeColor(R.attr.dalanTextSecondary))) }, LinearLayout.LayoutParams(dp(context, 24), dp(context, 24)))
    }

    private class HeaderViews(val root: View, val title: TextView, val stats: TextView, val channel: View, val avatarBox: FrameLayout,
                              val name: TextView, val chevron: View, val desc: TextView, val more: Button,
                              val like: MaterialButton, val dislike: MaterialButton, val share: View, val sleep: MaterialButton, val save: View, val comments: View,
                              val queue: View, val queueTitle: TextView, val queueNext: TextView)

    private class HeaderHolder(v: HeaderViews) : RecyclerView.ViewHolder(v.root) {
        val title = v.title; val stats = v.stats; val channel = v.channel; val avatarBox = v.avatarBox
        val name = v.name; val chevron = v.chevron; val desc = v.desc; val more = v.more
        val like = v.like; val dislike = v.dislike; val share = v.share; val sleep = v.sleep; val save = v.save; val comments = v.comments
        val queue = v.queue; val queueTitle = v.queueTitle; val queueNext = v.queueNext
        var face: String? = null
    }

    companion object {
        const val EXTRA_VIDEO_ID = "video_id"
        const val EXTRA_START_SECONDS = "start_seconds"
        const val EXTRA_TITLE = "title"
        const val EXTRA_AUTHOR = "author"
        const val EXTRA_MIX_ID = "mix_id"
        private const val TYPE_HEADER = 0
        /** Seconds played before "Share from" is offered. */
        private const val SHARE_FROM_S = 10
        private const val TYPE_LABEL = 1
        private const val TYPE_VIDEO = 2
        /** Number of PlayerActivity instances currently started (visible). */
        private var visibleCount = 0
    }
}
