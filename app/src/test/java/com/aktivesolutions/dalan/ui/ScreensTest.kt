package com.aktivesolutions.dalan.ui

import android.app.Activity
import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import com.aktivesolutions.dalan.R
import com.aktivesolutions.dalan.data.AiSlop
import com.aktivesolutions.dalan.data.FilterRule
import com.aktivesolutions.dalan.data.Filters
import com.aktivesolutions.dalan.data.PlayQueue
import com.aktivesolutions.dalan.data.Repo
import com.aktivesolutions.dalan.data.Scope
import com.aktivesolutions.dalan.data.Settings
import com.aktivesolutions.dalan.player.PlaybackService
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.android.material.navigationrail.NavigationRailView
import com.google.android.material.navigation.NavigationBarView
import com.google.android.material.tabs.TabLayout
import com.liskovsoft.mediaserviceinterfaces.data.CommentGroup
import com.liskovsoft.mediaserviceinterfaces.data.CommentItem
import com.liskovsoft.mediaserviceinterfaces.data.FeedbackEndpoint
import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup
import com.liskovsoft.mediaserviceinterfaces.data.MediaItem
import com.liskovsoft.mediaserviceinterfaces.data.MediaItemMetadata
import com.liskovsoft.mediaserviceinterfaces.data.PlaylistInfo
import io.reactivex.subjects.PublishSubject
import com.liskovsoft.sharedutils.prefs.GlobalPreferences
import io.reactivex.plugins.RxJavaPlugins
import io.reactivex.schedulers.TestScheduler
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import java.io.File
import java.lang.reflect.Proxy

/** The app without the parts that talk to YouTube. */
class TestApp : Application() {
    override fun onCreate() {
        super.onCreate()
        GlobalPreferences.instance(this)
        ImageLoader.init(this)
        Filters.init(this)
        AiSlop.init(this)
    }
}

/**
 * Starts every screen with the real theme and layouts, at phone and tablet sizes, light and dark. Nothing reaches the network:
 * the I/O scheduler never runs. With DALAN_SHOTS set to a directory, each screen is also saved there as a PNG.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = TestApp::class, sdk = [30])
class ScreensTest {
    private val phone = "w360dp-h800dp-port-notnight-mdpi"
    private val phoneLand = "w800dp-h360dp-land-notnight-mdpi"
    private val tablet = "w1024dp-h768dp-land-notnight-mdpi"
    private val tabletPort = "w768dp-h1024dp-port-notnight-mdpi"
    private val sizes = mapOf("phone" to phone, "phone-land" to phoneLand, "tablet" to tablet, "tablet-port" to tabletPort)

    @Before fun setUp() {
        val never = TestScheduler()
        RxJavaPlugins.setIoSchedulerHandler { never }
        RxJavaPlugins.setComputationSchedulerHandler { never }
        RxJavaPlugins.setNewThreadSchedulerHandler { never }
        val app = RuntimeEnvironment.getApplication()
        shadowOf(app).declareComponentUnbindable(ComponentName(app, PlaybackService::class.java))
    }

    @After fun tearDown() {
        closeAll()
        RxJavaPlugins.reset()
        Filters.rules.forEach { Filters.delete(it.id) }
        PlayQueue.clear()
        Repo.signedInForTest = null
    }

    private fun size(q: String, dark: Boolean) {
        closeAll()
        RuntimeEnvironment.setQualifiers(q)
        Settings.get(RuntimeEnvironment.getApplication()).prefs.edit().putString("theme", if (dark) "dark" else "light").commit()
    }

    private val running = ArrayList<ActivityController<*>>()

    private fun <A : Activity> build(cls: Class<A>, intent: Intent? = null): ActivityController<A> =
        Robolectric.buildActivity(cls, intent).also { running.add(it) }

    /** Takes the screens down as Android would: left running, they stay registered with app-wide listeners and fill the memory. */
    private fun closeAll() {
        running.asReversed().forEach { it.pause().stop().destroy() }
        running.clear()
        idle()
    }

    private inline fun <reified A : Activity> start(intent: Intent? = null): A =
        build(A::class.java, intent).setup().get().also { idle() }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun shot(name: String, v: View) {
        val dir = System.getenv("DALAN_SHOTS") ?: return
        val b = Bitmap.createBitmap(v.width.coerceAtLeast(1), v.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        v.draw(Canvas(b))
        File(dir).mkdirs()
        File(dir, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun shot(name: String, a: Activity) = shot(name, a.window.decorView)

    private fun <T : View> View.find(c: Class<T>): T? {
        if (c.isInstance(this)) return c.cast(this)
        if (this is ViewGroup) for (i in 0 until childCount) getChildAt(i).find(c)?.let { return it }
        return null
    }

    private inline fun <reified T : View> Activity.find(): T? = window.decorView.find(T::class.java)

    private inline fun <reified T> fake(values: Map<String, Any?>): T = Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { p, m, args ->
        when {
            m.name == "equals" -> p === args[0]
            m.name == "hashCode" -> System.identityHashCode(p)
            m.name in values -> values[m.name]
            else -> when (m.returnType) { Boolean::class.java -> false; Int::class.java -> 0; Long::class.java -> 0L; Float::class.java -> 0f; else -> null }
        }
    } as T

    private val titles = listOf("Building a bass line from three notes", "Crate digging: ten forgotten funk singles", "Slow rain, soft keys: two hours of quiet piano",
        "Harbor Lights (live session)", "Every circuit, ranked", "Morning radio, acoustic and unhurried")

    private fun video(i: Int, live: Boolean = i % 5 == 4): MediaItem = fake(mapOf("getType" to MediaItem.TYPE_VIDEO, "getVideoId" to "video%06d".format(i), "getTitle" to titles[i % titles.size],
        "getAuthor" to "The Tin Orchards", "getSecondTitle" to "The Tin Orchards • ${84 + i}K views • 4 days ago", "isLive" to live, "getDurationMs" to 761_000L * (i + 1), "getChannelId" to "UC$i"))

    private fun channel(): MediaItem = fake(mapOf("getType" to MediaItem.TYPE_CHANNEL, "getChannelId" to "UCx", "getTitle" to "Quiet Maps", "getSecondTitle" to "18.4K subscribers"))

    private fun group(title: String?, items: List<MediaItem>): MediaGroup = fake(mapOf("getTitle" to title, "getMediaItems" to ArrayList(items)))

    private fun rows() = listOf("New this week", "Live sessions", "Focus and wind down", "More").mapIndexed { g, t -> group(t, (0..7).map { video(g + it) }) }

    private fun metadata(): MediaItemMetadata = fake(mapOf("getTitle" to "Harbor Lights (live session)", "getAuthor" to "The Tin Orchards", "getChannelId" to "UCtin", "getViewCount" to "312K views",
        "getPublishedDate" to "1 month ago", "getDescription" to "Recorded in one take on the last evening of the summer season, with the harbor bell left in. ".repeat(4),
        "getCommentsKey" to "comments", "getLikeCount" to "19K",
        "getSuggestions" to listOf(group(null, (0..9).map { video(it) }))))

    @Test fun main() {
        for ((name, q) in sizes) for (dark in listOf(false, true)) {
            size(q, dark)
            val a = start<MainActivity>()
            val feed = a.find<FeedView>()!!
            shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(500))
            shot("main-loading-$name-$dark", a)
            feed.showGroups(rows(), sections = true); idle()
            shot("main-$name-$dark", a)
            val compact = q == phone
            assertEquals(compact, a.find<BottomNavigationView>() != null)
            assertEquals(!compact, a.find<NavigationRailView>() != null)
            assertEquals("signed out: the five topics", 5, a.find<NavigationBarView>()!!.menu.size())
            feed.showGroups(listOf(group("Results", listOf(channel()) + (0..11).map { video(it) })), sections = false); idle()
            shot("grid-$name-$dark", a)
            val mini = MainActivity::class.java.getDeclaredField("mini").apply { isAccessible = true }.get(a) as MiniPlayer
            mini.view.visibility = View.VISIBLE
            mini.view.find(com.google.android.material.progressindicator.LinearProgressIndicator::class.java)!!.setProgressCompat(380, false)
            idle(); shot("mini-$name-$dark", a)
            feed.showLoading(); feed.showError(null) {}; idle()
            shot("error-$name-$dark", a)
            a.finish()
        }
    }

    /** Home is only offered when it exists; then the topics fold into one destination with tabs. */
    @Test fun topicsFoldWhenHomeExists() {
        size(phone, true)
        val c = build(MainActivity::class.java).create(android.os.Bundle().apply { putString("tab", "HOME"); putString("topic", "NEWS") })
        val a = c.start().resume().visible().get(); idle()
        val nav = a.find<NavigationBarView>()!!
        assertEquals(listOf("Home", "Topics"), (0 until nav.menu.size()).map { nav.menu.getItem(it).title.toString() })
        val tabs = a.find<TabLayout>()!!
        assertEquals(View.GONE, tabs.visibility)
        nav.selectedItemId = nav.menu.getItem(1).itemId; idle()
        assertEquals(View.VISIBLE, tabs.visibility)
        assertEquals("News", tabs.getTabAt(tabs.selectedTabPosition)!!.text) // the last topic is remembered
        a.find<FeedView>()!!.showGroups(rows(), true); idle()
        shot("topics", a)
        tabs.getTabAt(1)!!.select(); idle()
        assertEquals("Gaming", tabs.getTabAt(tabs.selectedTabPosition)!!.text)
    }

    @Test fun rotationSwapsNavigation() {
        size(tablet, false)
        val c = build(MainActivity::class.java).setup(); idle()
        assertNotNull(c.get().find<NavigationRailView>())
        val cfg = android.content.res.Configuration(c.get().resources.configuration)
        cfg.screenWidthDp = 500; cfg.screenHeightDp = 900; cfg.orientation = android.content.res.Configuration.ORIENTATION_PORTRAIT
        c.configurationChange(cfg); idle()
        assertNull(c.get().find<NavigationRailView>())
        assertNotNull(c.get().find<BottomNavigationView>())
    }

    @Test fun searchPanel() {
        for ((name, q) in mapOf("phone" to phone, "tablet" to tablet)) {
            size(q, false)
            val a = start<SearchActivity>(Intent().putExtra(SearchActivity.EXTRA_QUERY, "quiet piano"))
            a.find<FeedView>()!!.showGroups(listOf(group(null, listOf(video(1), channel()) + (2..9).map { video(it) })), false); idle()
            shot("search-$name", a)
            val f = SearchActivity::class.java.getDeclaredField("search").apply { isAccessible = true }.get(a) as SearchField
            f.bar.performClick(); idle()
            assertTrue(f.isOpen)
            f.showSuggestions((1..12).map { "quiet piano $it" }); idle()
            shot("suggest-$name", a)
            @Suppress("DEPRECATION") a.onBackPressed(); idle()
            assertFalse("Back closes the panel first", f.isOpen)
            assertFalse(a.isFinishing)
        }
    }

    /** Mixes can't be browsed: they open in the player. Playlists with a page still open that page. */
    @Test fun mixOpensInPlayer() {
        size(phone, false)
        val a = start<MainActivity>()
        fun open(vararg v: Pair<String, Any?>): Intent {
            Nav.open(a, fake(mapOf("getType" to MediaItem.TYPE_PLAYLIST, "getTitle" to "Mix", *v)))
            return shadowOf(a).nextStartedActivity
        }
        for (i in listOf(open("getVideoId" to "j440-D5JhjI", "getPlaylistId" to "RDj440-D5JhjI", "getChannelId" to "UCx"), open("getPlaylistId" to "RDj440-D5JhjI"))) {
            assertEquals(PlayerActivity::class.java.name, i.component!!.className)
            assertEquals("j440-D5JhjI", i.getStringExtra(PlayerActivity.EXTRA_VIDEO_ID))
            assertEquals("RDj440-D5JhjI", i.getStringExtra(PlayerActivity.EXTRA_MIX_ID))
        }
        val page = open("getChannelId" to "VLPL718D16542AE44430", "getPlaylistId" to "PL718D16542AE44430")
        assertEquals(ChannelActivity::class.java.name, page.component!!.className)
    }

    @Test fun channel_signIn() {
        for ((name, q) in sizes) for (dark in listOf(false, true)) {
            size(q, dark)
            val a = start<ChannelActivity>(Intent().putExtra(ChannelActivity.EXTRA_CHANNEL_ID, "UCtin").putExtra(ChannelActivity.EXTRA_NAME, "The Tin Orchards"))
            a.find<FeedView>()!!.showGroups(listOf(group("Uploads", (0..9).map { video(it) })), false); idle()
            shot("channel-$name-$dark", a)
            val s = start<SignInActivity>()
            s.showCode("HBN-DTK-VWX"); idle()
            shot("signin-$name-$dark", s)
        }
    }

    @Test fun settings() {
        for ((name, q) in sizes) for (dark in listOf(false, true)) {
            size(q, dark)
            for (cat in if (q == tablet) listOf("account", "content", "playback", "filters", "updates") else listOf("")) {
                val a = build(SettingsActivity::class.java).create(android.os.Bundle().apply { putString("category", cat) }).start().resume().visible().get(); idle()
                shot("settings-$cat-$name-$dark", a)
            }
        }
    }

    @Test fun settingsWriteTheSamePreferences() {
        size(phone, false)
        val a = start<SettingsActivity>()
        val prefs = Settings.get(a).prefs
        prefs.edit().remove("autoplay_next").commit()
        rowOf(a, R.string.pref_autoplay).performClick()
        assertFalse(Settings.get(a).autoplayNext)
        rowOf(a, R.string.pref_autoplay).performClick()
        assertTrue(Settings.get(a).autoplayNext)
        // AI slop is opt-in: the switch asks first.
        rowOf(a, R.string.pref_slop).performClick(); idle()
        assertFalse(prefs.getBoolean(AiSlop.KEY_ENABLED, false))
        assertNotNull(ShadowDialog.getLatestDialog())
        rowOf(a, R.string.pref_max_quality).performClick(); idle()
        val options = ArrayList<View>()
        ShadowDialog.getLatestDialog().window!!.decorView.findViewsWithText(options, "360p", View.FIND_VIEWS_WITH_TEXT)
        assertFalse((options.single() as android.widget.RadioButton).isChecked)
        options.single().performClick(); idle()
        assertEquals(360, Settings.get(a).maxQuality)
        prefs.edit().remove("max_quality").commit()
    }

    private fun rowOf(a: Activity, label: Int): View {
        val out = ArrayList<View>()
        a.window.decorView.findViewsWithText(out, a.getString(label), View.FIND_VIEWS_WITH_TEXT)
        return out.first { (it as android.widget.TextView).text.toString() == a.getString(label) }.parent.parent as View
    }

    @Test fun filters() {
        Filters.add(FilterRule("a", "Season finale spoilers", listOf("finale", "last episode"), Scope.BOTH, emptyMap(), true, System.currentTimeMillis() + 86_400_000L * 20))
        Filters.add(FilterRule("b", "Speedruns", listOf("speedrun*"), Scope.TITLE, mapOf("UC1" to "Pixel Harbor", "UC2" to "Tabletop Signal"), false, null))
        for ((name, q) in sizes) for (dark in listOf(false, true)) {
            size(q, dark)
            val a = start<FiltersActivity>()
            shot("filters-$name-$dark", a)
            for (id in listOf("a", "b")) {
                FilterEditDialog.show(a, Filters.rules.first { it.id == id }) {}; idle()
                val editor = ShadowDialog.getLatestDialog()
                shot("filteredit-$id-$name-$dark", editor.window!!.decorView)
                val pick = ArrayList<View>()
                editor.window!!.decorView.findViewsWithText(pick, a.getString(R.string.filter_expiry_pick), View.FIND_VIEWS_WITH_TEXT)
                pick.first().performClick(); idle()
                val picker = ShadowDialog.getLatestDialog() as android.app.DatePickerDialog
                shot("datepicker-$id-$name-$dark", picker.window!!.decorView)
                picker.dismiss(); editor.dismiss()
            }
        }
    }

    @Test fun dialogs() {
        for ((name, q) in sizes) for (dark in listOf(false, true)) {
            size(q, dark)
            val a = start<MainActivity>()
            fun last(n: String) { idle(); shot("$n-$name-$dark", ShadowDialog.getLatestDialog().window!!.decorView); ShadowDialog.getLatestDialog().dismiss() }
            FilterUi.showItemMenu(a, video(1), {}, {}); last("menu")
            Sheets.choose(a, R.string.quality, listOf("Auto (720p)", "1080p", "720p", "480p"), 2) {}; last("quality")
            UpdateUi.showAvailable(a, com.aktivesolutions.dalan.data.Release(8, "0.4.0", "New look.", "", 1, "")); last("update")
            UpdateUi.busyDialog(a, R.string.update_checking); last("busy")
        }
    }

    @Test fun player() {
        for ((name, q) in sizes) for (dark in listOf(false, true)) for (full in listOf(false, true)) {
            if (full && !q.contains("land")) continue
            size(q, dark)
            val b = android.os.Bundle().apply { putBoolean("fullscreen", full) }
            val a = build(PlayerActivity::class.java, Intent().putExtra(PlayerActivity.EXTRA_VIDEO_ID, "abcdefghijk")).create(b).start().resume().visible().get(); idle()
            val seek = a.find<SeekSlider>()!!
            seek.setTimes(0, 0, 0)
            assertFalse(seek.isEnabled)
            shot("player-opening-$name-$dark-$full", a)
            seek.setTimes(116_000, 190_000, 307_000)
            a.onMetadata(metadata()); idle()
            shot("player-$name-$dark-$full", a)
            // A shorter video after a longer one must not leave the value outside the range (the slider throws when drawn).
            seek.setTimes(5_000, 60_000, 60_000)
            shot("player-short-$name-$dark-$full", a)
            assertEquals(60_000f, seek.valueTo)
        }
    }

    private fun comment(i: Int, replies: Int = 0): CommentItem = fake(mapOf("getId" to "c$i", "getMessage" to "${titles[i % titles.size]}. ".repeat(1 + i % 4 * 5), "getAuthorName" to "@listener$i",
        "getPublishedDate" to "$i days ago", "getLikeCount" to "${i}K", "getReplyCount" to if (replies > 0) "$replies replies" else null, "getNestedCommentsKey" to "replies$i", "isEmpty" to (replies == 0)))

    private fun page(next: String?, vararg c: CommentItem?): CommentGroup = fake(mapOf("getComments" to c.toList(), "getNextCommentsKey" to next))

    private fun View.texts(): List<String> = if (visibility != View.VISIBLE) emptyList() else when (this) {
        is android.widget.TextView -> listOf(text.toString())
        is ViewGroup -> (0 until childCount).flatMap { getChildAt(it).texts() }
        else -> emptyList()
    }

    private fun Activity.withText(t: String): View = ArrayList<View>().also { window.decorView.findViewsWithText(it, t, View.FIND_VIEWS_WITH_TEXT) }.first { it.isShown }

    @Test fun commentsAndReplies() {
        for ((name, q) in mapOf("phone" to phone, "tablet" to tablet)) for (dark in listOf(false, true)) {
            size(q, dark)
            val b = android.os.Bundle().apply { putBoolean("fullscreen", false) }
            val a = build(PlayerActivity::class.java, Intent().putExtra(PlayerActivity.EXTRA_VIDEO_ID, "abcdefghijk")).create(b).start().resume().visible().get(); idle()
            a.onMetadata(metadata()); idle()
            assertTrue("Comments" in a.window.decorView.texts())
            assertFalse("signed out: nothing to rate or save", "Save" in a.window.decorView.texts())
            // Each key answers when the test says so, like the network would.
            val answers = HashMap<String, PublishSubject<CommentGroup>>()
            a.showComments(CommentsAdapter(a, "comments", { k -> answers.getOrPut(k) { PublishSubject.create() } }) {}); idle()
            answers["comments"]!!.onNext(page("page2", comment(1, replies = 3), comment(2), comment(3))); idle()
            shot("comments-$name-$dark", a)
            a.withText("3 replies").performClick(); idle()
            // The first entry of a page of replies is empty.
            answers["replies1"]!!.onNext(page("moreReplies", fake(mapOf("isEmpty" to true)), comment(4), comment(8))); idle()
            shot("comments-replies-$name-$dark", a)
            val shown = a.window.decorView.texts()
            assertTrue(shown.toString(), shown.containsAll(listOf("Hide replies", "Show more replies", "@listener4 · 4 days ago")))
            a.withText("Hide replies").performClick(); idle()
            assertFalse("Show more replies" in a.window.decorView.texts())
            @Suppress("DEPRECATION") a.onBackPressed(); idle()
            assertFalse("Back closes the comments first", a.isFinishing)
            assertTrue("Harbor Lights (live session)" in a.window.decorView.texts())
            a.finish()
        }
    }

    @Test fun commentsStopAndRetry() {
        size(phone, false)
        val a = start<PlayerActivity>(Intent().putExtra(PlayerActivity.EXTRA_VIDEO_ID, "abcdefghijk"))
        val asked = ArrayList<String>()
        var answer: PublishSubject<CommentGroup> = PublishSubject.create()
        a.showComments(CommentsAdapter(a, "k", { asked.add(it); answer = PublishSubject.create(); answer }) {}); idle()
        answer.onError(java.io.IOException()); idle()
        a.withText("Retry").performClick(); idle()
        assertEquals(listOf("k", "k"), asked)
        answer.onNext(page("again")); idle() // an empty page that points on would load for ever
        assertEquals(2, asked.size)
        assertTrue("No comments." in a.window.decorView.texts())
    }

    @Test fun queue() {
        for ((name, q) in sizes) for (dark in listOf(false, true)) {
            size(q, dark)
            PlayQueue.clear()
            val empty = start<QueueActivity>()
            shot("queue-empty-$name-$dark", empty)
            empty.finish()
            assertEquals("channels can't be queued", 5, PlayQueue.add((0..4).map { video(it) } + channel(), next = false))
            val a = start<QueueActivity>()
            shot("queue-$name-$dark", a)
            val list = a.find<androidx.recyclerview.widget.RecyclerView>()!!
            fun button(row: Int, desc: Int) = ArrayList<View>().also { list.getChildAt(row).findViewsWithText(it, a.getString(desc), View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION) }.single()
            button(1, R.string.queue_move_up).performClick(); idle()
            assertEquals(listOf("video000001", "video000000", "video000002"), PlayQueue.items.take(3).map { it.id })
            button(0, R.string.queue_remove).performClick(); idle()
            assertEquals("video000000", PlayQueue.first!!.id)
            assertEquals(4, list.adapter!!.itemCount)
            list.getChildAt(0).performClick()
            assertEquals("video000000", shadowOf(a).nextStartedActivity.getStringExtra(PlayerActivity.EXTRA_VIDEO_ID))
        }
    }

    /** With nothing playing, the bar at the bottom offers the queue. */
    @Test fun queueWithoutAPlayer() {
        size(phone, false)
        val a = start<MainActivity>()
        val mini = MainActivity::class.java.getDeclaredField("mini").apply { isAccessible = true }.get(a) as MiniPlayer
        assertEquals(View.GONE, mini.view.visibility)
        PlayQueue.add(listOf(video(1), video(2)), next = false); idle()
        assertEquals(View.VISIBLE, mini.view.visibility)
        assertTrue(mini.view.texts().containsAll(listOf("Queue", "2 videos")))
        shot("queue-mini", a)
        PlayQueue.clear(); idle()
        assertEquals(View.GONE, mini.view.visibility)
    }

    @Test fun signedIn() {
        Repo.signedInForTest = true
        for ((name, q) in sizes) for (dark in listOf(false, true)) {
            size(q, dark)
            val m = start<MainActivity>()
            val menu = m.find<NavigationBarView>()!!.menu
            assertEquals(listOf("Home", if (q == phone) "Subs" else "Subscriptions", "History", "Playlists", "Topics"), (0 until menu.size()).map { menu.getItem(it).title.toString() })
            shot("signedin-main-$name-$dark", m)
            fun last(n: String): List<String> { idle(); val d = ShadowDialog.getLatestDialog(); shot("$n-$name-$dark", d.window!!.decorView); d.dismiss(); return d.window!!.decorView.texts() }
            val endpoint: FeedbackEndpoint = fake(emptyMap())
            val card: MediaItem = fake(mapOf("getType" to MediaItem.TYPE_VIDEO, "getVideoId" to "abcdefghijk", "getTitle" to titles[0], "getFeedbackEndpoint" to endpoint, "getFeedbackToken" to null))
            FilterUi.showItemMenu(m, card, {}, {})
            assertTrue(last("signedin-menu").containsAll(listOf("Play next", "Add to queue", "Save to playlist…", "Not interested", "Don't recommend this channel")))
            FilterUi.showItemMenu(m, card, {}, {}, filtersApply = false)
            assertFalse("History takes the card's own token only", "Remove from history" in last("signedin-menu-history"))
            PlaylistUi.choose(m, "abcdefghijk", listOf("Watch later", "Funk", "Piano").mapIndexed { i, t -> fake<PlaylistInfo>(mapOf("getTitle" to t, "getPlaylistId" to "PL$i", "isSelected" to (i == 1))) })
            idle()
            val boxes = ArrayList<View>().also { ShadowDialog.getLatestDialog().window!!.decorView.findViewsWithText(it, "n", View.FIND_VIEWS_WITH_TEXT) }.filterIsInstance<android.widget.CheckBox>()
            assertEquals("starts with what the video is in", listOf("Funk" to true, "Piano" to false), boxes.map { it.text.toString() to it.isChecked })
            assertTrue("New playlist" in last("playlists-save"))

            PlayQueue.add((0..2).map { video(it) }, next = false)
            val p = build(PlayerActivity::class.java, Intent().putExtra(PlayerActivity.EXTRA_VIDEO_ID, "abcdefghijk")).create(android.os.Bundle().apply { putBoolean("fullscreen", false) }).start().resume().visible().get(); idle()
            p.onMetadata(metadata()); idle()
            shot("signedin-player-$name-$dark", p)
            assertTrue(p.window.decorView.texts().containsAll(listOf("19K", "Save", "Comments", "Queue · 3 videos")))
            p.finish(); m.finish()
        }
    }

    /** A user's playlist opens its page even when it comes with a first video. */
    @Test fun ownPlaylistOpensItsPage() {
        size(phone, false)
        val a = start<MainActivity>()
        Nav.open(a, fake(mapOf("getType" to MediaItem.TYPE_PLAYLIST, "getTitle" to "Funk", "getVideoId" to "j440-D5JhjI", "getPlaylistId" to "PL718D16542AE44430", "getChannelId" to "VLPL718D16542AE44430")))
        assertEquals(ChannelActivity::class.java.name, shadowOf(a).nextStartedActivity.component!!.className)
    }

    /** The oldest Android that Robolectric can run: the app supports 5.0, where library themes and drawables break first. (No pictures: that
     *  Android's native graphics are not available here.) */
    @Config(application = TestApp::class, sdk = [23])
    @Test fun oldAndroid() {
        for (dark in listOf(false, true)) {
            size(phone, dark)
            val a = start<MainActivity>()
            a.find<FeedView>()!!.showGroups(rows(), true); idle()
            FilterUi.showItemMenu(a, video(1), {}, {}); idle()
            FilterEditDialog.show(a, null, "Some title") {}; idle()
            start<SettingsActivity>()
            start<FiltersActivity>()
            start<SignInActivity>()
            PlayQueue.add(listOf(video(1), video(2)), next = false)
            start<QueueActivity>()
            val p = start<PlayerActivity>(Intent().putExtra(PlayerActivity.EXTRA_VIDEO_ID, "abcdefghijk"))
            p.find<SeekSlider>()!!.setTimes(10_000, 20_000, 60_000)
            p.onMetadata(metadata()); idle()
        }
    }
}
