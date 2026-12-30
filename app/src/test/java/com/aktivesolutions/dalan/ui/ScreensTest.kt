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
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.aktivesolutions.dalan.R
import com.aktivesolutions.dalan.data.AiSlop
import com.aktivesolutions.dalan.data.ChannelTab
import com.aktivesolutions.dalan.data.ContentLanguage
import com.aktivesolutions.dalan.data.FilterRule
import com.aktivesolutions.dalan.data.Filters
import com.aktivesolutions.dalan.data.PlayQueue
import com.aktivesolutions.dalan.data.Repo
import com.aktivesolutions.dalan.data.Scope
import com.aktivesolutions.dalan.data.Settings
import com.aktivesolutions.dalan.data.SubscribedChannel
import com.aktivesolutions.dalan.player.DalanTrackSelector
import com.aktivesolutions.dalan.player.PlaybackController
import com.aktivesolutions.dalan.player.PlaybackService
import com.google.android.exoplayer2.ExoPlayerFactory
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.android.material.navigationrail.NavigationRailView
import com.google.android.material.navigation.NavigationBarView
import com.google.android.material.tabs.TabLayout
import com.liskovsoft.googlecommon.common.locale.LocaleManager
import com.liskovsoft.mediaserviceinterfaces.data.CommentGroup
import com.liskovsoft.mediaserviceinterfaces.data.CommentItem
import com.liskovsoft.mediaserviceinterfaces.data.FeedbackEndpoint
import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup
import com.liskovsoft.mediaserviceinterfaces.data.MediaItem
import com.liskovsoft.mediaserviceinterfaces.data.MediaItemFormatInfo
import com.liskovsoft.mediaserviceinterfaces.data.MediaItemMetadata
import com.liskovsoft.mediaserviceinterfaces.data.SectionList
import com.liskovsoft.mediaserviceinterfaces.data.PlaylistInfo
import io.reactivex.subjects.PublishSubject
import com.liskovsoft.sharedutils.prefs.GlobalPreferences
import io.reactivex.plugins.RxJavaPlugins
import io.reactivex.Observable
import io.reactivex.schedulers.Schedulers
import io.reactivex.schedulers.TestScheduler
import com.liskovsoft.mediaserviceinterfaces.ContentService
import com.liskovsoft.mediaserviceinterfaces.MediaItemService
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
        controllers.forEach { it.release(); it.player.release() }
        RxJavaPlugins.reset()
        Filters.rules.forEach { Filters.delete(it.id) }
        PlayQueue.clear()
        Repo.signedInForTest = null
        Repo.contentForTest = null
        Repo.itemsForTest = null
        Settings.get(RuntimeEnvironment.getApplication()).prefs.edit().clear().commit()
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

    /** Home is only offered when it exists; then a phone folds the topics into one destination with tabs. */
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

    /** A tablet's rail has room for every topic, so there is no Topics destination and no tabs. */
    @Test fun tabletListsEveryTopic() {
        for ((name, q) in mapOf("land" to "w1024dp-h696dp-land-notnight-mdpi", "port" to tabletPort)) { // 696dp: the SM-T550 without its system bars
            size(q, false)
            val c = build(MainActivity::class.java).create(android.os.Bundle().apply { putString("tab", "HOME") })
            val a = c.start().resume().visible().get(); idle()
            val nav = a.find<NavigationBarView>()!!
            assertEquals(listOf("Home", "Music", "Gaming", "News", "Sports", "Live"), (0 until nav.menu.size()).map { nav.menu.getItem(it).title.toString() })
            assertNull(a.find<TabLayout>())
            Repo.signedInForTest = true
            val b = start<MainActivity>()
            val rail = b.find<NavigationRailView>()!!
            val scroll = rail.parent as View
            for (i in 0 until rail.menu.size()) {
                val item = rail.findViewById<View>(rail.menu.getItem(i).itemId)
                val r = android.graphics.Rect(0, 0, item.width, item.height).also { (scroll as ViewGroup).offsetDescendantRectToMyCoords(item, it) }
                assertTrue("${rail.menu.getItem(i).title} is on screen ($name): $r of ${scroll.height}", item.isShown && item.height > 0 && r.bottom <= scroll.height)
            }
            rail.selectedItemId = rail.menu.getItem(8).itemId; idle()
            b.find<FeedView>()!!.showGroups(rows(), true); idle()
            shot("tablet-topics-$name", b)
            Repo.signedInForTest = null
        }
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
            val topics = if (q == phone || q == phoneLand) listOf("Topics") else listOf("Music", "Gaming", "News", "Sports", "Live")
            assertEquals(listOf("Home", if (q == phone) "Subs" else "Subscriptions", "History", "Playlists") + topics, (0 until menu.size()).map { menu.getItem(it).title.toString() })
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

    /** Gives a player screen something that plays (no service here: it can't be bound). */
    private fun play(p: PlayerActivity, atMs: Long): PlaybackController {
        val selector = DalanTrackSelector()
        val c = PlaybackController(p, ExoPlayerFactory.newSimpleInstance(p, selector), selector).also { controllers.add(it) }
        PlayerActivity::class.java.getDeclaredField("controller").apply { isAccessible = true }.set(p, c)
        c.listener = p
        c.open("abcdefghijk"); c.player.seekTo(atMs)
        p.onMetadata(metadata()); idle()
        return c
    }
    private val controllers = ArrayList<PlaybackController>()

    private fun View.click(text: String) {
        val out = ArrayList<View>()
        findViewsWithText(out, text, View.FIND_VIEWS_WITH_TEXT or View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION)
        var v: View = out.first { it.isShown && ((it as? android.widget.TextView)?.text?.toString() == text || it.contentDescription?.toString()?.startsWith(text) == true) }
        while (!v.isClickable) v = v.parent as View
        v.performClick(); idle()
    }

    private fun dialogRoot() = ShadowDialog.getLatestDialog().window!!.decorView

    /** The text handed to the system's list of apps. */
    private fun shared(a: Activity): String? {
        val i = shadowOf(a).nextStartedActivity ?: return null
        assertEquals(Intent.ACTION_CHOOSER, i.action)
        return i.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)!!.also { assertEquals("text/plain", it.type) }.getStringExtra(Intent.EXTRA_TEXT)
    }

    /** Signed out: Share and Sleep timer show below the title, the ratings don't. */
    @Test fun shareAndSleepTimer() {
        Repo.signedInForTest = false
        for ((name, q) in sizes) for (dark in listOf(false, true)) {
            size(q, dark)
            val a = build(PlayerActivity::class.java, Intent().putExtra(PlayerActivity.EXTRA_VIDEO_ID, "abcdefghijk")).create(android.os.Bundle().apply { putBoolean("fullscreen", false) }).start().resume().visible().get(); idle()
            val c = play(a, 4_000)
            val root = a.window.decorView
            assertFalse("Save" in root.texts())
            root.click("Share"); assertEquals("too early to ask", "https://youtu.be/abcdefghijk", shared(a))
            c.player.seekTo(116_000)
            root.click("Share"); shot("share-$name-$dark", dialogRoot()); dialogRoot().click("Share video")
            assertEquals("https://youtu.be/abcdefghijk", shared(a))
            root.click("Share"); dialogRoot().click("Share from 1:56")
            assertEquals("https://youtu.be/abcdefghijk?t=116", shared(a))

            PlaybackController::class.java.getDeclaredField("formatInfo").apply { isAccessible = true }.set(c, fake<MediaItemFormatInfo>(mapOf("isLive" to true)))
            root.click("Share"); assertEquals("a live video has no moment to share", "https://youtu.be/abcdefghijk", shared(a))

            root.click("Sleep timer"); dialogRoot().click("30 minutes")
            assertTrue("30 min" in root.texts())
            shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(6 * 60 + 5))
            assertTrue("24 min" in root.texts())
            shot("sleep-on-$name-$dark", a)
            root.click("Sleep timer"); shot("sleep-$name-$dark", dialogRoot())
            assertTrue("30 minutes, 24 left" in dialogRoot().texts())
            dialogRoot().click("End of this video"); assertTrue("End of video" in root.texts())
            root.click("Sleep timer"); dialogRoot().click("Off"); assertTrue("Sleep timer" in root.texts())
        }
    }

    @Test fun fullscreenShareAndSleepTimer() {
        size(tablet, false)
        val a = build(PlayerActivity::class.java, Intent().putExtra(PlayerActivity.EXTRA_VIDEO_ID, "abcdefghijk")).create(android.os.Bundle().apply { putBoolean("fullscreen", true) }).start().resume().visible().get(); idle()
        val c = play(a, 2_000)
        shot("fullscreen-timer-off", a)
        c.sleepTimer.set(45); idle()
        assertTrue("45 min" in a.window.decorView.texts())
        shot("fullscreen-timer-on", a)
        a.window.decorView.click("Share"); assertEquals("https://youtu.be/abcdefghijk", shared(a))
    }

    @Test fun menuShares() {
        size(phone, false)
        val a = start<MainActivity>()
        fun share(item: MediaItem, filtersApply: Boolean = true): String? {
            FilterUi.showItemMenu(a, item, {}, {}, filtersApply); idle()
            if ("Share" !in dialogRoot().texts()) return null
            dialogRoot().click("Share"); return shared(a)
        }
        assertEquals("https://youtu.be/video000001", share(video(1)))
        assertEquals("https://www.youtube.com/channel/UCSJ4gkVC6NrvII8umztf0Ow", share(fake(mapOf("getType" to MediaItem.TYPE_CHANNEL, "getChannelId" to "UCSJ4gkVC6NrvII8umztf0Ow", "getTitle" to "Lofi"))))
        assertEquals("https://www.youtube.com/playlist?list=PL718D16542AE44430", share(fake(mapOf("getType" to MediaItem.TYPE_PLAYLIST, "getChannelId" to "VLPL718D16542AE44430", "getTitle" to "Funk"))))
        assertNull("Watch later is private", share(fake(mapOf("getType" to MediaItem.TYPE_PLAYLIST, "getChannelId" to "VLWL", "getPlaylistId" to "WL", "getTitle" to "Watch later"))))
    }

    private fun tab(t: ChannelTab, items: List<MediaItem> = emptyList()): Pair<ChannelTab, MediaGroup> =
        t to fake(mapOf("getTitle" to t.key, "getMediaItems" to ArrayList(items), "getChannelId" to "UCSJ4gkVC6NrvII8umztf0Ow"))

    private fun page(i: Int): MediaItem = fake(mapOf("getType" to if (i % 2 == 0) MediaItem.TYPE_PLAYLIST else MediaItem.TYPE_VIDEO, "getVideoId" to "video%06d".format(i),
        "getPlaylistId" to "PL718D16542AE4443$i", "getTitle" to titles[i % titles.size], "getSecondTitle" to "The Tin Orchards", "getBadgeText" to "${i + 8} videos"))

    @Test fun channelTabs() {
        for ((name, q) in sizes) for (dark in listOf(false, true)) {
            size(q, dark)
            val a = start<ChannelActivity>(Intent().putExtra(ChannelActivity.EXTRA_CHANNEL_ID, "UCSJ4gkVC6NrvII8umztf0Ow").putExtra(ChannelActivity.EXTRA_NAME, "The Tin Orchards"))
            val tl = a.find<TabLayout>()!!
            assertEquals("no tab row until the tabs are known", View.GONE, tl.visibility)
            a.showTabs(listOf(tab(ChannelTab.VIDEOS, (0..9).map { video(it) }), tab(ChannelTab.SHORTS), tab(ChannelTab.LIVE), tab(ChannelTab.PLAYLISTS, (0..7).map { page(it) }), tab(ChannelTab.RELEASES))); idle()
            shot("channeltabs-videos-$name-$dark", a)
            assertEquals(View.VISIBLE, tl.visibility)
            assertEquals(listOf("Videos", "Shorts", "Live", "Playlists", "Releases"), (0 until tl.tabCount).map { tl.getTabAt(it)!!.text.toString() })
            assertFalse("Uploads" in a.window.decorView.texts())
            val box = a.find<FeedView>()!!.parent as ViewGroup
            tl.getTabAt(1)!!.select(); idle()
            assertEquals("only the open tab's list shows", listOf(View.GONE, View.VISIBLE), (0 until box.childCount).map { box.getChildAt(it).visibility })
            tl.getTabAt(3)!!.select(); idle()
            shot("channeltabs-playlists-$name-$dark", a)
            tl.getTabAt(0)!!.select(); idle()
            assertEquals("lists are kept", 3, box.childCount)
            assertTrue(titles[0] in a.window.decorView.texts())
            a.window.decorView.click("Share"); assertEquals("https://www.youtube.com/channel/UCSJ4gkVC6NrvII8umztf0Ow", shared(a))
        }
    }

    @Test fun channelTabIsRememberedAndErrorsOfferRetry() {
        size(phone, false)
        val c = build(ChannelActivity::class.java, Intent().putExtra(ChannelActivity.EXTRA_CHANNEL_ID, "UCSJ4gkVC6NrvII8umztf0Ow")).create(android.os.Bundle().apply { putString("tab", "playlists") })
        val a = c.start().resume().visible().get(); idle()
        a.showTabs(listOf(tab(ChannelTab.VIDEOS, listOf(video(1))), tab(ChannelTab.PLAYLISTS))); idle()
        val tl = a.find<TabLayout>()!!
        assertEquals("Playlists", tl.getTabAt(tl.selectedTabPosition)!!.text)
        val feed = a.find<FeedView>()!!
        var retried = false
        feed.showError("HTTP 500") { retried = true }; idle()
        a.window.decorView.click("Retry"); assertTrue(retried)
    }

    private fun answer(vararg v: Pair<String, Any?>) {
        RxJavaPlugins.setIoSchedulerHandler { Schedulers.trampoline() }
        Repo.contentForTest = fake<ContentService>(mapOf(*v))
    }

    private fun openChannel() = start<ChannelActivity>(Intent().putExtra(ChannelActivity.EXTRA_CHANNEL_ID, "UCSJ4gkVC6NrvII8umztf0Ow"))

    private fun page(next: Boolean, vararg g: MediaGroup): SectionList = fake(mapOf("getGroups" to g.toList(), "hasNextPage" to next))

    private fun pagedGroup(title: String?, ids: IntRange, next: String?): MediaGroup =
        fake(mapOf("getTitle" to title, "getMediaItems" to ArrayList(ids.map { video(it) }), "getNextPageKey" to next))

    private fun rowsOf(a: MainActivity): RecyclerView = a.find<FeedView>()!!.find(RecyclerView::class.java)!!

    /** The feed of rows at [i], scrolled into view. */
    private fun rowAt(list: RecyclerView, i: Int): RecyclerView {
        list.scrollToPosition(i); idle()
        return (list.findViewHolderForAdapterPosition(i) as SectionsAdapter.RowHolder).row
    }

    @Test fun rowsLoadMoreDownAndSideways() {
        for (q in listOf(phone, tablet)) {
            size(q, false)
            val asked = ArrayList<SectionList>()
            val first = page(true, *(0..5).map { pagedGroup("Row $it", it * 10..it * 10 + 9, if (it == 0) "more" else null) }.toTypedArray())
            val second = page(true, *(6..11).map { pagedGroup("Row $it", it * 10..it * 10 + 9, null) }.toTypedArray())
            var down: Observable<SectionList> = Observable.error(java.io.IOException("offline"))
            var sideAsked = 0
            var side: Observable<MediaGroup> = Observable.error(java.io.IOException("offline"))
            RxJavaPlugins.setIoSchedulerHandler { Schedulers.trampoline() }
            Repo.contentForTest = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(ContentService::class.java)) { _, m, args ->
                when (m.name) {
                    "getSectionsObserve" -> if (args[0] == MediaGroup.TYPE_MUSIC) Observable.just(first) else Observable.empty<SectionList>()
                    "continueSectionsObserve" -> { asked.add(args[0] as SectionList); down }
                    "continueGroupObserve" -> { sideAsked++; side }
                    else -> null
                }
            } as ContentService
            val a = start<MainActivity>()
            val list = rowsOf(a)
            assertEquals(6, list.adapter!!.itemCount)
            assertEquals("nothing more until the user scrolls", 0, asked.size + sideAsked)

            // Down: fails, then goes on with the same page at the next scroll, until a page has no rows.
            list.scrollToPosition(5); idle()
            assertEquals(1, asked.size); assertEquals(6, list.adapter!!.itemCount)
            list.scrollBy(0, -400); idle(); assertEquals("not while scrolling away", 1, asked.size)
            down = Observable.just(second)
            list.scrollBy(0, 400); idle()
            assertEquals(12, list.adapter!!.itemCount); assertTrue(asked.all { it === first || it === second }); assertTrue(asked[1] === first)
            down = Observable.just(page(false))
            list.scrollToPosition(11); idle(); list.scrollBy(0, 50); idle()
            assertTrue(asked.last() === second)
            val n = asked.size
            list.scrollBy(0, -300); idle(); list.scrollBy(0, 300); idle()
            assertEquals("the end", n, asked.size); assertEquals(12, list.adapter!!.itemCount)

            // Sideways: the row grows in place, and only that row.
            var row = rowAt(list, 0)
            assertEquals(0, sideAsked)
            side = Observable.just(pagedGroup(null, 100..109, null))
            row.scrollBy(1400, 0); idle()
            assertEquals(1, sideAsked); assertEquals(20, row.adapter!!.itemCount)
            assertTrue("kept its place", (row.layoutManager as LinearLayoutManager).findFirstVisibleItemPosition() >= 4)
            row.scrollBy(5000, 0); idle(); assertEquals("no key, no request", 1, sideAsked)

            // Another row doesn't take over its place, and it is still there on the way back.
            fun where(r: RecyclerView) = (0 until r.childCount).map { r.getChildAt(it) }.associate { r.getChildAdapterPosition(it) to it.left }.toSortedMap().toString() + " w=${r.width} pad=${r.paddingLeft}"
            val place = where(row)
            for (i in 6..11) { row = rowAt(list, i); assertEquals(0, (row.layoutManager as LinearLayoutManager).findFirstVisibleItemPosition()) }
            row = rowAt(list, 0)
            assertEquals(20, row.adapter!!.itemCount); assertEquals(place, where(row))

            // Leaving the tab drops it all.
            a.find<FeedView>()!!.showLoading(); a.find<FeedView>()!!.addSections(page(false, pagedGroup("New", 0..9, null))); idle()
            assertEquals(1, list.adapter!!.itemCount)
        }
    }

    /** Rows arrive in parts, and a page that the filters hide completely doesn't end the feed. */
    @Test fun rowsInPartsAndHiddenPages() {
        size(tablet, false)
        val hidden = fake<MediaItem>(mapOf("getType" to MediaItem.TYPE_VIDEO, "getVideoId" to "hidden00001", "getTitle" to "Spoilers", "getChannelId" to "UChidden", "getAuthor" to "Nope"))
        Filters.blockChannel("UChidden", "Nope")
        var pages = 0
        answer("getSectionsObserve" to Observable.just(page(false, pagedGroup("A", 0..9, null)), page(true, pagedGroup("B", 10..19, null))),
            "continueSectionsObserve" to Observable.defer {
                pages++
                Observable.just(if (pages < 3) page(true, group("Hidden", listOf(hidden))) else page(false, pagedGroup("C", 20..29, null)))
            })
        val a = start<MainActivity>()
        assertEquals("two rows don't fill the screen", 3, pages)
        assertEquals(3, rowsOf(a).adapter!!.itemCount)
        answer("getSectionsObserve" to Observable.empty<SectionList>())
        a.find<NavigationBarView>()!!.let { it.selectedItemId = it.menu.getItem(it.menu.size() - 1).itemId }; idle()
        assertTrue(a.getString(R.string.empty) in a.window.decorView.texts())
    }

    @Test fun aTabLoadsOnceAndCanBeRetried() {
        size(phone, false)
        var loads = 0
        var reply: Observable<MediaGroup> = Observable.error(java.io.IOException("HTTP 500"))
        var cancelled = 0
        answer("getChannelTabsObserve" to Observable.just(listOf(tab(ChannelTab.VIDEOS, listOf(video(1))).second, tab(ChannelTab.SHORTS).second)),
            "getChannelTabObserve" to Observable.defer { loads++; reply })
        val a = openChannel()
        val tl = a.find<TabLayout>()!!
        assertTrue(titles[1] in a.window.decorView.texts()); assertEquals("Videos came with the tabs", 0, loads)
        tl.getTabAt(1)!!.select(); idle()
        assertTrue("HTTP 500" in a.window.decorView.texts())
        reply = Observable.never<MediaGroup>().doOnDispose { cancelled++ }
        a.window.decorView.click("Retry"); assertEquals(2, loads)
        tl.getTabAt(0)!!.select(); idle(); assertEquals("left while loading", 1, cancelled)
        reply = Observable.just(tab(ChannelTab.SHORTS, listOf(video(2))).second)
        tl.getTabAt(1)!!.select(); idle()
        assertTrue(titles[2] in a.window.decorView.texts()); assertEquals(3, loads)
        tl.getTabAt(0)!!.select(); tl.getTabAt(1)!!.select(); idle(); assertEquals("kept", 3, loads)
    }

    @Test fun withoutTabsTheUploadsShow() {
        size(phone, false)
        for (tabs in listOf(Observable.just(emptyList<MediaGroup>()), Observable.error(java.io.IOException("x")))) {
            answer("getChannelTabsObserve" to tabs, "getChannelObserve" to Observable.just(listOf(
                fake<MediaGroup>(mapOf("getType" to MediaGroup.TYPE_CHANNEL_UPLOADS, "getMediaItems" to arrayListOf(video(3)))))))
            val a = openChannel()
            assertEquals(View.GONE, a.find<TabLayout>()!!.visibility)
            assertTrue(a.window.decorView.texts().containsAll(listOf("Uploads", titles[3])))
            val button = ArrayList<View>().also { a.window.decorView.findViewsWithText(it, "Search this channel", View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION) }
            assertTrue("no tabs, no search", button.isEmpty())
        }
    }

    /** As on a device, where a new screen gets the focus: that opens the editor when there is no query. */
    private fun startSearch(i: Intent): SearchActivity = build(SearchActivity::class.java, i).setup().windowFocusChanged(true).get().also { idle() }

    @Test fun searchInAChannel() {
        for ((name, q) in sizes) for (dark in listOf(false, true)) {
            size(q, dark)
            val asked = ArrayList<String>()
            var reply: Observable<MediaGroup> = Observable.error(java.io.IOException("HTTP 500"))
            RxJavaPlugins.setIoSchedulerHandler { Schedulers.trampoline() }
            val real = fake<ContentService>(mapOf("getChannelTabsObserve" to Observable.just(listOf(tab(ChannelTab.VIDEOS, listOf(video(1))).second))))
            Repo.contentForTest = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(ContentService::class.java)) { _, m, args ->
                if (m.name == "getChannelSearchObserve") { asked.add("${args[0]}: ${args[1]}"); reply } else m.invoke(real, *(args ?: emptyArray()))
            } as ContentService
            val c = start<ChannelActivity>(Intent().putExtra(ChannelActivity.EXTRA_CHANNEL_ID, "UCSJ4gkVC6NrvII8umztf0Ow").putExtra(ChannelActivity.EXTRA_NAME, "The Tin Orchards"))
            shot("channelsearch-button-$name-$dark", c)
            c.window.decorView.click("Search this channel")
            val a = startSearch(shadowOf(c).nextStartedActivity)
            shot("channelsearch-editor-$name-$dark", a)
            val e = a.find<EditText>()!!
            assertEquals("the editor is open and names the channel", "Search The Tin Orchards", e.hint.toString())
            assertEquals("nothing is searched yet", emptyList<String>(), asked)
            e.setText("rain"); e.onEditorAction(EditorInfo.IME_ACTION_SEARCH); idle()
            assertEquals(listOf("UCSJ4gkVC6NrvII8umztf0Ow: rain"), asked)
            assertTrue("HTTP 500" in a.window.decorView.texts())
            reply = Observable.just(group(null, (0..6).map { video(it) } + page(8)))
            a.window.decorView.click("Retry")
            shot("channelsearch-results-$name-$dark", a)
            assertEquals(2, asked.size)
            assertTrue(a.window.decorView.texts().contains(titles[0]))
            @Suppress("DEPRECATION") a.onBackPressed(); assertTrue("Back leaves the results", a.isFinishing)
        }
    }

    @Test fun channelSearchWithoutAQueryGoesBack() {
        val intent = { Intent().putExtra(SearchActivity.EXTRA_CHANNEL_ID, "UCx") }
        for (q in listOf(phone, tablet)) {
            size(q, false)
            val a = startSearch(intent())
            assertEquals("Search this channel", a.find<EditText>()!!.hint.toString())
            a.onConfigurationChanged(a.resources.configuration); idle()
            assertTrue("still open after a rotation", a.find<EditText>() != null && !a.isFinishing)
            a.window.decorView.click("Back"); assertTrue(a.isFinishing)
        }
        size(phone, false)
        val b = startSearch(intent().putExtra(SearchActivity.EXTRA_QUERY, "rain"))
        assertEquals("a search that was restored shows its results", null, b.find<EditText>())
    }

    /** YouTube describes a playlist among the results by its first video; the mix has no page. */
    @Test fun playlistsInChannelSearchOpenTheirPage() {
        size(phone, false)
        fun open(id: String): String? {
            answer("getChannelSearchObserve" to Observable.just(group(null, listOf(fake<MediaItem>(mapOf("getType" to MediaItem.TYPE_PLAYLIST,
                "getVideoId" to "video000001", "getPlaylistId" to id, "getTitle" to "Rainy days"))))))
            val a = startSearch(Intent().putExtra(SearchActivity.EXTRA_CHANNEL_ID, "UCx").putExtra(SearchActivity.EXTRA_QUERY, "rain"))
            val card = generateSequence(a.withText("Rainy days")) { it.parent as? View }.first { it.isClickable }
            card.performClick(); idle()
            return shadowOf(a).nextStartedActivity.component!!.shortClassName
        }
        assertEquals(".ui.ChannelActivity", open("PL718D16542AE4443"))
        assertEquals(".ui.PlayerActivity", open("RDvideo000001"))
    }

    @Test fun aNewCountryReloadsTheFeed() {
        size(phone, false)
        Repo.signedInForTest = false
        ContentLanguage.apply("", "")
        var loads = 0
        val feed = Observable.defer { loads++; Observable.just(page(false, *rows().toTypedArray())) }
        RxJavaPlugins.setIoSchedulerHandler { Schedulers.trampoline() }
        Repo.contentForTest = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(ContentService::class.java)) { _, m, args ->
            if (m.name != "getSectionsObserve") null else if (args[0] == MediaGroup.TYPE_HOME) Observable.empty<SectionList>() else feed
        } as ContentService
        val c = build(MainActivity::class.java).setup(); idle()
        assertEquals(1, loads)
        c.pause(); c.resume(); idle(); assertEquals(1, loads)
        c.pause(); ContentLanguage.apply("", "JP"); c.resume(); idle(); assertEquals(2, loads)
        ContentLanguage.apply("", "")
    }

    /** YouTube lists a podcast as its first episode, and a playlist with its first video: both must open the list. */
    @Test fun playlistTabsOpenPages() {
        size(phone, false)
        val a = start<ChannelActivity>(Intent().putExtra(ChannelActivity.EXTRA_CHANNEL_ID, "UCSJ4gkVC6NrvII8umztf0Ow"))
        a.showTabs(listOf(tab(ChannelTab.PODCASTS, listOf(page(1))))); idle()
        a.window.decorView.click(titles[1])
        val i = shadowOf(a).nextStartedActivity
        assertEquals(ChannelActivity::class.java.name, i.component!!.className)
        assertEquals("VLPL718D16542AE44431", Repo.pendingItem!!.channelId)
        assertEquals("https://www.youtube.com/playlist?list=PL718D16542AE44431", i.getStringExtra(ChannelActivity.EXTRA_SHARE_LINK))
    }

    @Test fun contentCountryIsApplied() {
        size(tablet, false)
        val a = build(SettingsActivity::class.java).create(android.os.Bundle().apply { putString("category", "content") }).start().resume().visible().get(); idle()
        rowOf(a, R.string.pref_country).performClick(); idle()
        ContentLanguage.apply("", "")
        val before = ContentLanguage.version
        dialogRoot().click("Japan")
        assertEquals("JP", Settings.get(a).contentCountry)
        assertEquals("JP", LocaleManager.instance().country)
        assertEquals(before + 1, ContentLanguage.version)
        assertTrue("Japan" in a.window.decorView.texts())
        shot("settings-country", a)
        Settings.get(a).prefs.edit().remove("content_country").commit(); ContentLanguage.apply("", "")
    }

    /** A user's playlist opens its page even when it comes with a first video. */
    @Test fun ownPlaylistOpensItsPage() {
        size(phone, false)
        val a = start<MainActivity>()
        Nav.open(a, fake(mapOf("getType" to MediaItem.TYPE_PLAYLIST, "getTitle" to "Funk", "getVideoId" to "j440-D5JhjI", "getPlaylistId" to "PL718D16542AE44430", "getChannelId" to "VLPL718D16542AE44430")))
        assertEquals(ChannelActivity::class.java.name, shadowOf(a).nextStartedActivity.component!!.className)
    }

    private val tin = "UCSJ4gkVC6NrvII8umztf0Ow"

    /** As the library lists them: a group's type, no channel id, a key that loads the videos. */
    private fun subscription(i: Int, name: String, new: Boolean = false, key: String? = "key$i"): MediaItem = fake(mapOf("getType" to MediaGroup.TYPE_CHANNEL_UPLOADS,
        "getTitle" to name, "getReloadPageKey" to key, "hasNewContent" to new))

    private val subscriptions = listOf("Quiet Maps", "The Tin Orchards").mapIndexed { i, n -> subscription(i, n, new = true) } +
        listOf("Bass Notes", "Circuit Rankings Weekly with a Rather Long Channel Name", "Crate Diggers", "Harbor Radio", "Morning Radio", "Rainy Keys", "Zelda Lore").mapIndexed { i, n -> subscription(i + 2, n) }

    @Test fun subscriptionsAsChannels() {
        Repo.signedInForTest = true
        for ((name, q) in sizes) for (dark in listOf(false, true)) {
            size(q, dark)
            Settings.get(RuntimeEnvironment.getApplication()).subscriptionsAsChannels = false
            var channelLoads = 0
            answer("getSectionsObserve" to Observable.just(page(false, *rows().toTypedArray())), "getSubscriptionsObserve" to Observable.just(group(null, (0..11).map { video(it) })),
                "getSubscribedChannelsByNewContentObserve" to Observable.defer { channelLoads++; Observable.just(group(null, subscriptions + subscription(20, "Leads nowhere", key = null))) },
                "getHistoryObserve" to Observable.just(group(null, listOf(video(2)))))
            val a = start<MainActivity>()
            val nav = a.find<NavigationBarView>()!!
            fun shown() = a.window.decorView.texts()
            assertFalse("only in Subscriptions", "Channels" in shown())
            nav.selectedItemId = nav.menu.getItem(1).itemId; idle()
            assertTrue(shown().containsAll(listOf("Videos", "Channels", titles[0]))); assertEquals(0, channelLoads)
            shot("subs-videos-$name-$dark", a)

            Filters.add(FilterRule("t", "Quiet", listOf("quiet"), Scope.BOTH))
            a.window.decorView.click("Channels")
            assertEquals(1, channelLoads)
            assertTrue("the user's own list is never filtered", shown().containsAll(listOf("Quiet Maps", "New videos", "Bass Notes")))
            assertFalse(titles[0] in shown()); assertFalse("Leads nowhere" in shown())
            shot("subs-channels-$name-$dark", a)
            a.window.decorView.click("Bass Notes")
            val i = shadowOf(a).nextStartedActivity
            assertEquals(ChannelActivity::class.java.name, i.component!!.className)
            assertEquals("key2", i.getStringExtra(ChannelActivity.EXTRA_RELOAD_KEY)); assertEquals("Bass Notes", i.getStringExtra(ChannelActivity.EXTRA_NAME))

            nav.selectedItemId = nav.menu.getItem(2).itemId; idle()
            assertFalse("Channels" in shown()); assertTrue(titles[2] in shown())
            a.finish()
            val b = start<MainActivity>()
            b.find<NavigationBarView>()!!.let { it.selectedItemId = it.menu.getItem(1).itemId }; idle()
            assertTrue("remembered", "Quiet Maps" in b.window.decorView.texts())
            b.window.decorView.click("Videos")
            assertTrue(titles[0] in b.window.decorView.texts()); assertFalse("Quiet Maps" in b.window.decorView.texts())
            shot("subs-back-$name-$dark", b)
            Filters.delete("t")
        }
    }

    @Test fun aSubscriptionIsListedOnce() {
        fun card(name: String, key: String, avatar: String?, new: Boolean = false): MediaItem =
            fake(mapOf("getTitle" to name, "getReloadPageKey" to key, "getCardImageUrl" to avatar, "hasNewContent" to new))
        val shown = SubscribedChannel.group(group(null, listOf(
            card("Bass Notes", "k1", "https://yt3.ggpht.com/bass=s88-c", new = true),
            card("Bass Notes", "k2", "https://yt3.ggpht.com/bass=s176-c"), // again, under another key and picture size
            card("Bass Notes", "k3", "https://yt3.ggpht.com/other=s88-c"), // another channel with the same name
            card("Rainy Keys", "k4", null), card("Rainy Keys", "k4", null), card("Rainy Keys", "k5", null)))).mediaItems!!
        assertEquals(listOf("k1", "k3", "k4", "k5"), shown.map { it!!.reloadPageKey })
        assertTrue("the one with new videos stays", shown[0]!!.hasNewContent())
    }

    @Test fun aSubscriptionOpensItsChannel() {
        size(phone, false)
        fun from(channel: String?, i: Int): MediaItem = fake(mapOf("getType" to MediaItem.TYPE_VIDEO, "getVideoId" to "video%06d".format(i), "getTitle" to titles[i], "getChannelId" to channel))
        fun open() = start<ChannelActivity>(Intent().putExtra(ChannelActivity.EXTRA_RELOAD_KEY, "key1").putExtra(ChannelActivity.EXTRA_NAME, "The Tin Orchards"))
        val asked = ArrayList<Any?>()
        fun content(videos: Observable<MediaGroup>) {
            answer()
            val tabs = Observable.just(listOf(tab(ChannelTab.VIDEOS, listOf(video(1))).second, tab(ChannelTab.SHORTS).second))
            Repo.contentForTest = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(ContentService::class.java)) { _, m, args ->
                asked.add(args?.firstOrNull())
                when (m.name) { "getGroupObserve" -> videos; "getChannelTabsObserve" -> tabs; else -> null }
            } as ContentService
        }
        content(Observable.just(group(null, listOf(from("UCguest", 2), from(tin, 3), from(tin, 4)))))
        var a = open()
        assertEquals("a guest's video doesn't decide", listOf<Any?>("key1", tin), asked)
        assertTrue(a.window.decorView.texts().containsAll(listOf("The Tin Orchards", "Videos", "Shorts", titles[1])))
        a.window.decorView.click("Share"); assertEquals("https://www.youtube.com/channel/$tin", shared(a))

        // No video names the channel: ask for the details of the first; when those fail, the videos themselves show.
        content(Observable.just(group(null, listOf(from(null, 2), from(null, 3)))))
        Repo.itemsForTest = fake<MediaItemService>(mapOf("getMetadata" to metadata()))
        asked.clear(); a = open()
        assertEquals(listOf<Any?>("key1", "UCtin"), asked)
        Repo.itemsForTest = fake<MediaItemService>(emptyMap())
        a = open()
        assertTrue(a.window.decorView.texts().containsAll(listOf("Uploads", titles[2]))); assertFalse("Share" in a.window.decorView.texts())

        content(Observable.error(java.io.IOException("HTTP 500"))); a = open()
        assertTrue("HTTP 500" in a.window.decorView.texts())
        content(Observable.just(group(null, listOf(from(tin, 3)))))
        a.window.decorView.click("Retry"); assertTrue("Shorts" in a.window.decorView.texts())
    }

    @Test fun viewChannelFromAVideo() {
        size(phone, false)
        val a = start<MainActivity>()
        fun menu(item: MediaItem, own: Boolean = false): List<String> { FilterUi.showItemMenu(a, item, {}, {}, viewChannel = !own); idle(); return dialogRoot().texts() }
        assertTrue("View channel" in menu(video(1)))
        shot("menu-view-channel", dialogRoot())
        dialogRoot().click("View channel")
        var i = shadowOf(a).nextStartedActivity
        assertEquals(ChannelActivity::class.java.name, i.component!!.className)
        assertEquals("UC1", i.getStringExtra(ChannelActivity.EXTRA_CHANNEL_ID)); assertEquals("The Tin Orchards", i.getStringExtra(ChannelActivity.EXTRA_NAME))
        assertFalse("already there", "View channel" in menu(video(1), own = true))
        assertFalse("View channel" in menu(channel()))
        assertFalse("View channel" in menu(fake(mapOf("getType" to MediaItem.TYPE_PLAYLIST, "getChannelId" to "VLPL718D16542AE44430", "getVideoId" to "abcdefghijk", "getTitle" to "Funk"))))

        // Search results and related videos: no channel id.
        menu(fake(mapOf("getType" to MediaItem.TYPE_VIDEO, "getVideoId" to "abcdefghijk", "getTitle" to titles[3], "getSecondTitle" to "Tin Orch. • 9K views")))
        dialogRoot().click("View channel")
        i = shadowOf(a).nextStartedActivity
        assertNull(i.getStringExtra(ChannelActivity.EXTRA_CHANNEL_ID)); assertEquals("abcdefghijk", i.getStringExtra(ChannelActivity.EXTRA_VIDEO_ID))
        answer("getChannelTabsObserve" to Observable.just(listOf(tab(ChannelTab.VIDEOS, listOf(video(1))).second)))
        Repo.itemsForTest = fake<MediaItemService>(mapOf("getMetadataObserve" to Observable.just(metadata())))
        val c = start<ChannelActivity>(i)
        assertTrue("the video's details name it", c.window.decorView.texts().containsAll(listOf("The Tin Orchards", titles[1])))
        Repo.itemsForTest = fake<MediaItemService>(mapOf("getMetadataObserve" to Observable.error<MediaItemMetadata>(java.io.IOException("HTTP 500"))))
        assertTrue(start<ChannelActivity>(i).window.decorView.texts().containsAll(listOf("Tin Orch.", "HTTP 500", "Retry")))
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
