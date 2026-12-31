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
import com.aktivesolutions.dalan.data.LinkLookup
import com.aktivesolutions.dalan.data.ChannelTab
import com.aktivesolutions.dalan.data.ContentLanguage
import com.aktivesolutions.dalan.data.FilterRule
import com.aktivesolutions.dalan.data.Filters
import com.aktivesolutions.dalan.data.PlayQueue
import com.aktivesolutions.dalan.data.Repo
import com.aktivesolutions.dalan.data.ResumeStore
import com.aktivesolutions.dalan.data.Scope
import com.aktivesolutions.dalan.data.Settings
import com.aktivesolutions.dalan.data.SubscribedChannel
import com.aktivesolutions.dalan.data.Subscriptions
import com.aktivesolutions.dalan.player.DalanTrackSelector
import com.aktivesolutions.dalan.player.PlaybackController
import com.aktivesolutions.dalan.player.PlaybackService
import com.google.android.exoplayer2.ExoPlayerFactory
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.android.material.navigationrail.NavigationRailView
import com.google.android.material.navigation.NavigationBarView
import com.google.android.material.tabs.TabLayout
import com.aktivesolutions.dalan.util.YouTubeLink
import com.liskovsoft.googlecommon.common.locale.LocaleManager
import com.liskovsoft.mediaserviceinterfaces.data.CommentGroup
import com.liskovsoft.mediaserviceinterfaces.data.CommentItem
import com.liskovsoft.mediaserviceinterfaces.data.FeedbackEndpoint
import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup
import com.liskovsoft.mediaserviceinterfaces.data.MediaItem
import com.liskovsoft.mediaserviceinterfaces.data.MediaItemFormatInfo
import com.liskovsoft.mediaserviceinterfaces.data.MediaItemMetadata
import com.liskovsoft.mediaserviceinterfaces.data.SearchOptions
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
        LinkLookup.forTest = null
        Subscriptions.clear()
        ResumeStore.forget()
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

    /** Answers like YouTube: [first] is the first page of the feed [type]; [down] and [group] are asked for the rest. */
    private fun feedOf(type: Int, first: SectionList, down: (SectionList) -> Observable<SectionList>, group: (MediaGroup) -> Observable<MediaGroup>) {
        RxJavaPlugins.setIoSchedulerHandler { Schedulers.trampoline() }
        Repo.contentForTest = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(ContentService::class.java)) { _, m, args ->
            when (m.name) {
                "getSectionsObserve" -> if (args[0] == type) Observable.just(first) else Observable.empty<SectionList>()
                "continueSectionsObserve" -> down(args[0] as SectionList)
                "continueGroupObserve" -> group(args[0] as MediaGroup)
                else -> null
            }
        } as ContentService
    }

    @Test fun groupsShowMoreOnRequestAndLoadDownwards() {
        for ((q, few) in mapOf(phone to 4, tablet to 8)) {
            size(q, false)
            val asked = ArrayList<SectionList>()
            val first = page(true, *(0..5).map { pagedGroup("Row $it", it * 20..it * 20 + 13, if (it == 0) "more" else null) }.toTypedArray())
            val second = page(true, *(6..11).map { pagedGroup("Row $it", it * 20..it * 20 + 13, null) }.toTypedArray())
            var down: Observable<SectionList> = Observable.error(java.io.IOException("offline"))
            var moreAsked = 0
            var more: Observable<MediaGroup> = Observable.error(java.io.IOException("offline"))
            feedOf(MediaGroup.TYPE_MUSIC, first, { asked.add(it); down }, { moreAsked++; more })
            val a = start<MainActivity>()
            val list = rowsOf(a)
            fun count() = list.adapter!!.itemCount
            val closed = few + 2 // with the title and the button
            assertEquals(6 * closed, count())
            assertTrue("a title above the cards", a.withText("Row 0")!!.isShown)
            assertEquals("nothing more until the user scrolls", 0, asked.size + moreAsked)
            shot("groups-${a.widthClass}", a)

            // Down: fails, then goes on with the same page at the next scroll, until a page has no rows.
            list.scrollToPosition(count() - 1); idle()
            assertEquals(1, asked.size); assertEquals(6 * closed, count())
            list.scrollBy(0, -400); idle(); assertEquals("not while scrolling away", 1, asked.size)
            down = Observable.just(second)
            list.scrollBy(0, 400); idle()
            assertEquals(12 * closed, count()); assertTrue(asked[1] === first)
            down = Observable.just(page(false))
            list.scrollToPosition(count() - 1); idle(); list.scrollBy(0, 50); idle()
            assertTrue(asked.last() === second)
            val n = asked.size
            list.scrollBy(0, -300); idle(); list.scrollBy(0, 300); idle()
            assertEquals("the end", n, asked.size); assertEquals(12 * closed, count())

            // Show more: first the videos that are here, then the next page. Only that group grows.
            fun button(i: Int): View {
                list.scrollToPosition(i); idle()
                return (list.findViewHolderForAdapterPosition(i)!!.itemView as ViewGroup).getChildAt(0)
            }
            assertEquals("Show more: Row 0", button(few + 1).contentDescription)
            val top = (list.layoutManager as LinearLayoutManager).findFirstVisibleItemPosition()
            button(few + 1).performClick(); idle()
            assertEquals("no request yet", 0, moreAsked); assertEquals(16 + 11 * closed, count())
            assertEquals("the list stays where it is", top, (list.layoutManager as LinearLayoutManager).findFirstVisibleItemPosition())
            button(15).performClick(); idle()
            assertEquals(1, moreAsked); assertEquals(16 + 11 * closed, count()); assertTrue("can be tried again", button(15).isEnabled)
            val slow = io.reactivex.subjects.PublishSubject.create<MediaGroup>(); more = slow
            button(15).performClick(); idle(); assertFalse("waits", button(15).isEnabled); button(15).performClick(); assertEquals(2, moreAsked)
            slow.onNext(pagedGroup(null, 300..309, null)); slow.onComplete(); idle()
            assertEquals("25 with the title, and no button", 25 + 11 * closed, count())
            button(25 + few + 1).performClick(); idle()
            assertEquals("a group without further pages has no button either", 25 + 15 + 10 * closed, count()); assertEquals(2, moreAsked)

            // Leaving the tab drops it all.
            a.find<FeedView>()!!.showLoading(); a.find<FeedView>()!!.addSections(page(false, pagedGroup("New", 0..13, null))); idle()
            assertEquals(closed, count())
            a.find<FeedView>()!!.showLoading(); a.find<FeedView>()!!.addSections(page(false, pagedGroup("New", 0 until few + 2, null))); idle()
            assertEquals("no button for two more", few + 3, count())
        }
    }

    @Test fun homeIsOneFeed() {
        for ((name, q) in sizes) {
            size(q, false)
            val asked = ArrayList<String>()
            val first = page(true, pagedGroup("Recommended", 0..19, "a"), pagedGroup("Live now", 10..29, null))
            feedOf(MediaGroup.TYPE_HOME, first, { asked.add("rows"); Observable.just(page(false, pagedGroup("Again", 0..9, "b"), pagedGroup("New", 30..34, null))) },
                { asked.add(it.nextPageKey); if (it.nextPageKey == "a") Observable.just(pagedGroup(null, 40..44, null)) else Observable.empty() })
            val a = build(MainActivity::class.java).create(android.os.Bundle().apply { putString("tab", "HOME") }).start().resume().visible().get(); idle()
            val list = rowsOf(a)
            assertEquals("each video once", 30, list.adapter!!.itemCount)
            assertTrue(a.window.decorView.texts().none { it == "Recommended" || it == "Live now" || it == "Show more" })
            assertEquals(emptyList<String>(), asked)
            shot("home-$name", a)
            list.scrollToPosition(29); idle()
            assertEquals("rows first", "rows", asked[0]); assertTrue(list.adapter!!.itemCount >= 35)
            list.scrollToPosition(list.adapter!!.itemCount - 1); idle(); list.scrollBy(0, 50); idle()
            assertEquals("then the rows go on, until they end", listOf("rows", "a", "b"), asked)
            assertEquals(40, list.adapter!!.itemCount)
            list.scrollBy(0, -300); idle(); list.scrollBy(0, 300); idle(); assertEquals(3, asked.size)
            a.find<NavigationBarView>()!!.let { it.selectedItemId = it.menu.getItem(1).itemId }; idle()
            a.find<FeedView>()!!.showGroups(rows(), true); idle(); assertTrue("a topic has titles", "New this week" in a.window.decorView.texts())
        }
    }

    /** Rows arrive in parts, and a page that the filters hide completely doesn't end the feed. */
    @Test fun rowsInPartsAndHiddenPages() {
        size(tablet, false)
        val hidden = fake<MediaItem>(mapOf("getType" to MediaItem.TYPE_VIDEO, "getVideoId" to "hidden00001", "getTitle" to "Spoilers", "getChannelId" to "UChidden", "getAuthor" to "Nope"))
        Filters.blockChannel("UChidden", "Nope")
        var pages = 0
        answer("getSectionsObserve" to Observable.just(page(false, pagedGroup("A", 0..3, null)), page(true, pagedGroup("B", 10..13, null))),
            "continueSectionsObserve" to Observable.defer {
                pages++
                Observable.just(if (pages < 3) page(true, group("Hidden", listOf(hidden))) else page(false, pagedGroup("C", 20..23, null)))
            })
        val a = start<MainActivity>()
        assertEquals("two rows don't fill the screen", 3, pages)
        assertEquals(15, rowsOf(a).adapter!!.itemCount)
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

    @Test fun linksOpenTheirPage() {
        size(phone, false)
        fun open(i: Intent): Intent? {
            val a = build(LinkActivity::class.java, i).create().get()
            assertTrue("has no window to show", a.isFinishing)
            return shadowOf(a).nextStartedActivity
        }
        fun view(url: String) = open(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url)))
        fun send(text: String) = open(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text))
        val id = "UCBJycsmduvYEL83R_U4JriQ"
        for (i in listOf(view("https://www.youtube.com/channel/$id"), send("See https://www.youtube.com/channel/$id"))) {
            assertEquals(ChannelActivity::class.java.name, i!!.component!!.className)
            assertEquals(id, i.getStringExtra(ChannelActivity.EXTRA_CHANNEL_ID))
        }
        val v = send("Watch https://youtu.be/abcdefghijk?t=42 now")!!
        assertEquals(PlayerActivity::class.java.name, v.component!!.className)
        assertEquals("abcdefghijk", v.getStringExtra(PlayerActivity.EXTRA_VIDEO_ID)); assertEquals(42, v.getIntExtra(PlayerActivity.EXTRA_START_SECONDS, 0))
        assertEquals("a mix has no page", "abcdefghijk", view("https://www.youtube.com/playlist?list=RDabcdefghijk")!!.getStringExtra(PlayerActivity.EXTRA_VIDEO_ID))
        val p = view("https://www.youtube.com/playlist?list=PL718D16542AE44430")!!
        assertTrue(p.getBooleanExtra(ChannelActivity.EXTRA_PLAYLIST, false))
        assertEquals("https://www.youtube.com/playlist?list=PL718D16542AE44430", p.getStringExtra(ChannelActivity.EXTRA_SHARE_LINK))
        assertEquals("PL718D16542AE44430", p.getStringExtra(ChannelActivity.EXTRA_PLAYLIST_ID))
        for (path in listOf("@mkbhd", "c/veritasium", "user/x")) for (i in listOf(view("https://www.youtube.com/$path"), send("See https://www.youtube.com/$path!")))
            assertEquals("https://www.youtube.com/$path", i!!.getStringExtra(ChannelActivity.EXTRA_LINK))
        val styled = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, android.text.SpannableString("https://youtu.be/abcdefghijk") as CharSequence)
        assertEquals("abcdefghijk", open(styled)!!.getStringExtra(PlayerActivity.EXTRA_VIDEO_ID))
        assertNull(send("nothing here")); assertEquals("Dalan can't open this link.", org.robolectric.shadows.ShadowToast.getTextOfLatestToast())
    }

    /** The system offers Dalan for the links it shares. */
    @Test fun theManifestTakesSharedLinks() {
        val app = RuntimeEnvironment.getApplication()
        fun target(url: String) = app.packageManager.queryIntentActivities(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE), 0).map { it.activityInfo.name.substringAfterLast('.') }
        for (u in listOf("channel/UCBJycsmduvYEL83R_U4JriQ", "@mkbhd", "c/veritasium", "user/x", "playlist?list=PL1")) assertEquals(u, listOf("LinkActivity"), target("https://www.youtube.com/$u"))
        assertEquals("not ours", emptyList<String>(), target("https://www.youtube.com/playlists"))
        for (u in listOf("https://youtu.be/abcdefghijk", "https://www.youtube.com/watch?v=abcdefghijk")) assertEquals(u, listOf("PlayerActivity"), target(u))
    }

    @Test fun aHandleOpensItsChannel() {
        size(phone, false)
        val id = "UCSJ4gkVC6NrvII8umztf0Ow"
        val link = Intent().putExtra(ChannelActivity.EXTRA_LINK, "https://www.youtube.com/@tinorchards").putExtra(ChannelActivity.EXTRA_NAME, "@tinorchards").putExtra(ChannelActivity.EXTRA_FROM_LINK, true)
        answer("getChannelTabsObserve" to Observable.just(listOf(tab(ChannelTab.VIDEOS, listOf(video(1))).second)))
        fun details(channel: String) { Repo.itemsForTest = fake<MediaItemService>(mapOf("getMetadataObserve" to Observable.just(fake<MediaItemMetadata>(mapOf("getAuthor" to "The Tin Orchards", "getChannelId" to channel))))) }
        LinkLookup.forTest = { assertEquals("https://www.youtube.com/@tinorchards", it); id }
        details(id)
        assertTrue(start<ChannelActivity>(link).window.decorView.texts().containsAll(listOf("The Tin Orchards", titles[1])))
        details("UCother")
        assertTrue("the video belongs to another channel", "@tinorchards" in start<ChannelActivity>(link).window.decorView.texts())
        // A channel without tabs: its uploads are one list.
        details(id)
        answer("getChannelTabsObserve" to Observable.just(emptyList<MediaGroup>()), "getChannelObserve" to Observable.just(listOf(group(null, listOf(video(1))))))
        assertTrue(start<ChannelActivity>(link).window.decorView.texts().containsAll(listOf("The Tin Orchards", titles[1])))
        LinkLookup.forTest = { throw NoSuchElementException(it) }
        assertTrue("This channel doesn't exist." in start<ChannelActivity>(link).window.decorView.texts())
    }

    @Test fun aPlaylistLinkFindsItsTitle() {
        size(phone, false)
        answer("getGroupObserve" to Observable.just(group(null, listOf(video(1)))))
        LinkLookup.forTest = { if (it == "https://www.youtube.com/playlist?list=PL718D16542AE44430") "Quiet hours" else throw java.io.IOException(it) }
        fun open(id: String): List<String> {
            val a = start<SettingsActivity>()
            Nav.openLink(a, YouTubeLink.Playlist(id))
            Repo.pendingItem = null // as after the process was killed
            return start<ChannelActivity>(shadowOf(a).nextStartedActivity).window.decorView.texts()
        }
        assertTrue(open("PL718D16542AE44430").containsAll(listOf("Quiet hours", titles[1], "Play all")))
        assertTrue("the videos show without a title too", titles[1] in open("PLnotitle0000000"))
    }

    @Test fun historySwitchNeedsAnAccount() {
        size(phone, false)
        for (signedIn in listOf(false, true)) {
            Repo.signedInForTest = signedIn
            val a = start<SettingsActivity>()
            assertEquals(signedIn, rowOf(a, R.string.pref_history).isEnabled)
        }
        val a = start<SettingsActivity>()
        assertTrue(Settings.get(a).saveHistory)
        rowOf(a, R.string.pref_history).performClick(); assertFalse(Settings.get(a).saveHistory)
        rowOf(a, R.string.pref_history).performClick(); assertTrue(Settings.get(a).saveHistory)
    }

    private fun items(sent: ArrayList<String>, subscribed: Boolean, fail: () -> Boolean): MediaItemService = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(MediaItemService::class.java)) { _, m, args ->
        when (m.name) {
            "subscribe", "unsubscribe" -> { sent.add("${m.name} ${args[0]}"); if (fail()) throw IllegalStateException("HTTP 403"); null }
            "getMetadataObserve" -> Observable.just(owned(subscribed))
            else -> if (m.returnType == Observable::class.java) Observable.never<Any>() else null
        }
    } as MediaItemService

    private fun owned(subscribed: Boolean): MediaItemMetadata = fake(mapOf("getTitle" to "Harbor Lights", "getAuthor" to "The Tin Orchards", "getChannelId" to "UCtin", "isSubscribed" to subscribed))

    @Test fun subscribeInThePlayer() {
        Repo.signedInForTest = true
        for ((name, q) in mapOf("phone" to phone, "tablet" to tabletPort)) for (dark in listOf(false, true)) {
            size(q, dark); Subscriptions.clear()
            val sent = ArrayList<String>(); var fail = false
            RxJavaPlugins.setIoSchedulerHandler { Schedulers.trampoline() }
            Repo.itemsForTest = items(sent, false) { fail }
            val p = build(PlayerActivity::class.java, Intent().putExtra(PlayerActivity.EXTRA_VIDEO_ID, "abcdefghijk")).create(android.os.Bundle().apply { putBoolean("fullscreen", false) }).start().resume().visible().get(); idle()
            val root = p.window.decorView
            assertFalse("not known yet", "Subscribe" in root.texts())
            play(p, 0)
            shot("subscribe-$name-$dark", p)
            root.click("Subscribe")
            assertEquals(listOf("subscribe UCtin"), sent); assertTrue("Subscribed" in root.texts())
            shot("subscribed-$name-$dark", p)
            p.onMetadata(owned(false)); idle()
            assertTrue("the player opened again, with what YouTube said before", "Subscribed" in root.texts())
            root.click("Subscribed")
            assertEquals("asks first", 1, sent.size)
            assertTrue("Unsubscribe from The Tin Orchards?" in dialogRoot().texts()); shot("unsubscribe-$name-$dark", dialogRoot())
            dialogRoot().click("Cancel"); assertTrue("Subscribed" in root.texts())
            fail = true
            root.click("Subscribed"); dialogRoot().click("Unsubscribe")
            assertEquals("unsubscribe UCtin", sent.last())
            assertTrue("put back", "Subscribed" in root.texts()); assertEquals("Couldn't unsubscribe. Try again.", org.robolectric.shadows.ShadowToast.getTextOfLatestToast())
            fail = false
            root.click("Subscribed"); dialogRoot().click("Unsubscribe"); assertTrue("Subscribe" in root.texts())
        }
        Repo.signedInForTest = false
        val p = build(PlayerActivity::class.java, Intent().putExtra(PlayerActivity.EXTRA_VIDEO_ID, "abcdefghijk")).create(android.os.Bundle().apply { putBoolean("fullscreen", false) }).start().resume().visible().get(); idle()
        p.onMetadata(owned(true)); idle()
        assertTrue("signed out", p.window.decorView.texts().none { it.startsWith("Subscribe") })
    }

    @Test fun aLinkedChannelIsNamedInTheQuestion() {
        size(phone, false); Repo.signedInForTest = true
        answer("getChannelTabsObserve" to Observable.just(listOf(tab(ChannelTab.VIDEOS, (0..9).map { video(it) }).second)))
        Repo.itemsForTest = items(ArrayList(), true) { false }
        val a = start<ChannelActivity>(Intent().putExtra(ChannelActivity.EXTRA_CHANNEL_ID, "UCtin").putExtra(ChannelActivity.EXTRA_FROM_LINK, true))
        a.window.decorView.click("Subscribed")
        assertTrue("Unsubscribe from The Tin Orchards?" in dialogRoot().texts())
    }

    @Test fun subscribeOnTheChannelPage() {
        for ((name, q) in mapOf("phone" to phone, "tablet" to tablet)) {
            size(q, name == "phone"); Subscriptions.clear(); Repo.signedInForTest = true
            val sent = ArrayList<String>()
            answer("getChannelTabsObserve" to Observable.just(listOf(tab(ChannelTab.VIDEOS, (0..9).map { video(it) }).second)))
            Repo.itemsForTest = items(sent, true) { false }
            fun open(id: String) = start<ChannelActivity>(Intent().putExtra(ChannelActivity.EXTRA_CHANNEL_ID, id).putExtra(ChannelActivity.EXTRA_NAME, "The Tin Orchards"))
            val a = open("UCtin")
            assertTrue("one of its videos tells", "Subscribed" in a.window.decorView.texts())
            shot("channel-subscribed-$name", a)
            assertTrue("the video is another channel's", open("UCother").window.decorView.texts().none { it.startsWith("Subscribe") })
            a.window.decorView.click("Subscribed"); dialogRoot().click("Unsubscribe")
            assertEquals(listOf("unsubscribe UCtin"), sent)
            shot("channel-subscribe-$name", a)
            assertTrue("the next page knows", "Subscribe" in open("UCtin").window.decorView.texts())
            Repo.signedInForTest = false
            assertTrue("signed out", open("UCtin").window.decorView.texts().none { it.startsWith("Subscribe") })
        }
    }

    @Test fun progressOnThumbnails() {
        for (q in listOf(phone, tablet)) {
            size(q, q == phone); ResumeStore.forget()
            RuntimeEnvironment.getApplication().getSharedPreferences("resume", 0).edit().clear().commit()
            val a = start<MainActivity>()
            val store = ResumeStore.get(a)
            fun item(id: String, percent: Int, type: Int = MediaItem.TYPE_VIDEO, live: Boolean = false): MediaItem = fake(mapOf("getType" to type, "getVideoId" to id, "getTitle" to id, "getPercentWatched" to percent, "isLive" to live, "getDurationMs" to 600_000L))
            store.save("here", 150_000, 600_000)
            val f = a.find<FeedView>()!!
            f.showGroups(listOf(group(null, listOf(item("there", 40), item("here", 0), item("none", -1), item("live", 40, live = true), item("list", 40, MediaItem.TYPE_PLAYLIST), item("done", 100)))), false); idle()
            shot("progress-${a.widthClass}", a)
            fun bars(): Map<String, Float> {
                val out = HashMap<String, Float>()
                fun walk(v: View) { if (v.findViewById<View>(R.id.thumb) != null && v.id != R.id.thumb && v is ViewGroup && v.findViewById<View>(R.id.title)?.parent?.parent === v) out[v.findViewById<android.widget.TextView>(R.id.title).text.toString()] = v.findViewById<ThumbView>(R.id.thumb).watched else if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i)) }
                walk(f); return out
            }
            assertEquals(mapOf("there" to 0.4f, "here" to 0.25f, "none" to 0f, "live" to 0f, "list" to 0f, "done" to 1f), bars())
            store.save("there", 540_000, 600_000) // played here after the list was loaded
            f.dispatchWindowVisibilityChanged(View.GONE); f.dispatchWindowVisibilityChanged(View.VISIBLE); idle()
            assertEquals(0.9f, bars()["there"]!!, 0f)
            f.showGroups(listOf(group(null, listOf(item("none", -1), item("none2", 0)))), false); idle()
            assertTrue("a reused card", bars().values.all { it == 0f })

            f.showGroups(listOf(group("Row", listOf(item("here", 0), item("row", 40))), group("Other", listOf(item("none", -1)))), true); idle()
            assertEquals(mapOf("here" to 0.25f, "row" to 0.4f, "none" to 0f), bars())
            val card = a.withText("here")
            store.save("here", 300_000, 600_000)
            f.dispatchWindowVisibilityChanged(View.GONE); f.dispatchWindowVisibilityChanged(View.VISIBLE); idle()
            assertEquals(0.5f, bars()["here"]!!, 0f)
            assertTrue("the same card", card === a.withText("here"))
            f.holdsPlaylists = true
            f.showGroups(listOf(group(null, listOf(item("here", 40)))), false); idle()
            assertEquals("a podcast that YouTube describes as its first video", 0f, bars()["here"]!!, 0f)
        }
    }

    // ------------------------------------------------------------------ player

    private fun player(q: String, fullscreen: Boolean = false, dark: Boolean = false): PlayerActivity {
        size(q, dark)
        return build(PlayerActivity::class.java, Intent().putExtra(PlayerActivity.EXTRA_VIDEO_ID, "abcdefghijk")).create(android.os.Bundle().apply { putBoolean("fullscreen", fullscreen) }).start().resume().visible().get().also { idle() }
    }

    /** Plays silence of a known length: enough for everything that has to do with time. */
    private fun PlaybackController.silence(ms: Long, at: Long = 0) {
        player.playWhenReady = false
        // There is no sound card here.
        selector.setParameters(selector.buildUponParameters().apply { for (i in 0 until player.rendererCount) setRendererDisabled(i, true) })
        player.prepare(com.google.android.exoplayer2.source.SilenceMediaSource(ms * 1000), true, true)
        val end = System.currentTimeMillis() + 5_000
        while (player.duration <= 0 && System.currentTimeMillis() < end) { idle(); Thread.sleep(5) }
        player.seekTo(at); pass(500)
    }

    private fun pass(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(ms))

    @Suppress("UNCHECKED_CAST")
    private fun <T> PlayerActivity.part(name: String): T = PlayerActivity::class.java.getDeclaredField(name).apply { isAccessible = true }.get(this) as T

    /** The player reports from a thread of its own. */
    private fun until(what: () -> Boolean) { val end = System.currentTimeMillis() + 5_000; while (!what() && System.currentTimeMillis() < end) { idle(); Thread.sleep(5) } }

    private var downAt = 0L
    private fun View.touch(action: Int, x: Float, y: Float) {
        val now = android.os.SystemClock.uptimeMillis()
        if (action == android.view.MotionEvent.ACTION_DOWN) downAt = now
        android.view.MotionEvent.obtain(downAt, now, action, x, y, 0).let { dispatchTouchEvent(it); it.recycle() }
    }
    private fun View.tap(x: Float, y: Float) { touch(android.view.MotionEvent.ACTION_DOWN, x, y); pass(30); touch(android.view.MotionEvent.ACTION_UP, x, y); pass(60) }

    @Test fun tapsOnTheVideo() {
        for (q in listOf(phone, tablet)) {
            val p = player(q, fullscreen = q == tablet)
            val c = play(p, 0); c.silence(100_000, 50_000)
            val frame = p.part<View>("playerFrame"); val controls = p.part<View>("controls"); val hint = p.part<android.widget.TextView>("seekHint")
            val y = 20f + frame.height / 4; val left = frame.width * 0.1f; val middle = frame.width * 0.5f; val right = frame.width * 0.9f
            fun shown() = controls.visibility == View.VISIBLE
            assertTrue(shown())
            frame.tap(middle, y); assertFalse("in the middle at once", shown())
            pass(500); assertFalse("and once", shown())
            frame.tap(left, y); assertFalse("at a side it waits for a second tap", shown())
            pass(500); assertTrue(shown())
            assertEquals(50_000L, c.player.currentPosition)

            frame.tap(right, y); frame.tap(right, y); assertEquals(60_000L, c.player.currentPosition)
            assertEquals("+10 s", hint.text.toString()); assertEquals(View.VISIBLE, hint.visibility)
            pass(300); frame.tap(right, y); assertEquals(70_000L, c.player.currentPosition)
            pass(300); frame.tap(right, y); assertEquals("taps add up", 80_000L, c.player.currentPosition)
            assertEquals("+30 s", hint.text.toString())
            shot("taps-${p.widthClass}", p)
            pass(1000); assertEquals(View.GONE, hint.visibility); assertTrue("the controls stay as they were", shown())
            frame.tap(right, y); pass(600); assertEquals("a tap later on is a tap", 80_000L, c.player.currentPosition); assertFalse(shown())

            repeat(4) { frame.tap(right, y) }; assertEquals("not past the end", 100_000L, c.player.currentPosition)
            pass(1000)
            c.silence(100_000, 5_000)
            frame.tap(left, y); frame.tap(left, y); assertEquals("nor before the start", 0L, c.player.currentPosition)
            pass(1000)
        }
    }

    @Test fun holdForDoubleSpeed() {
        val p = player(tablet, fullscreen = true)
        val c = play(p, 0); c.silence(1_000_000)
        val frame = p.part<View>("playerFrame"); val hint = p.part<View>("fastHint")
        fun hold(then: () -> Unit) { frame.touch(android.view.MotionEvent.ACTION_DOWN, 500f, 300f); pass(800); then(); frame.touch(android.view.MotionEvent.ACTION_UP, 500f, 300f); idle() }
        hold { assertEquals("paused: nothing to speed up", 1f, c.player.playbackParameters.speed, 0f); assertEquals(View.GONE, hint.visibility) }
        c.setSpeed(1.25f); c.player.playWhenReady = true; idle()
        until { c.player.playbackParameters.speed == 1.25f && c.player.playbackState == com.google.android.exoplayer2.Player.STATE_READY }
        hold { until { c.player.playbackParameters.speed == 2f }; assertEquals(2f, c.player.playbackParameters.speed, 0f); assertEquals(View.VISIBLE, hint.visibility); shot("hold", p) }
        until { c.player.playbackParameters.speed == 1.25f }
        assertEquals("back to what it was", 1.25f, c.player.playbackParameters.speed, 0f); assertEquals(View.GONE, hint.visibility)
        frame.touch(android.view.MotionEvent.ACTION_DOWN, 500f, 300f); pass(800); until { c.player.playbackParameters.speed == 2f }; assertEquals(2f, c.player.playbackParameters.speed, 0f)
        running.last().pause(); until { c.player.playbackParameters.speed == 1.25f }; assertEquals("left while holding", 1.25f, c.player.playbackParameters.speed, 0f)
    }

    @Test fun slideForBrightnessAndVolume() {
        for (q in listOf(phone, tablet)) {
            val p = player(q, fullscreen = q == tablet)
            val c = play(p, 0); c.silence(100_000, 50_000)
            val audio = p.getSystemService(android.content.Context.AUDIO_SERVICE) as android.media.AudioManager
            val music = android.media.AudioManager.STREAM_MUSIC; val max = audio.getStreamMaxVolume(music)
            audio.setStreamVolume(music, max / 3, 0)
            android.provider.Settings.System.putInt(p.contentResolver, android.provider.Settings.System.SCREEN_BRIGHTNESS, 64)
            val frame = p.part<View>("playerFrame"); val hint = p.part<android.widget.TextView>("levelHint"); val controls = p.part<View>("controls")
            frame.tap(frame.width * 0.5f, frame.height * 0.3f); pass(500); assertEquals(View.GONE, controls.visibility)
            val left = frame.width * 0.2f; val right = frame.width * 0.8f; val none = android.view.WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
            fun bright() = p.window.attributes.screenBrightness
            /** From [y] over [dy], both as parts of the height, in small steps. */
            fun slide(x: Float, y: Float, dy: Float, dx: Float = 0f, release: Boolean = true) {
                frame.touch(android.view.MotionEvent.ACTION_DOWN, x, frame.height * y)
                for (i in 1..20) { pass(10); frame.touch(android.view.MotionEvent.ACTION_MOVE, x + frame.width * dx * i / 20, frame.height * (y + dy * i / 20)) }
                if (release) { frame.touch(android.view.MotionEvent.ACTION_UP, x + frame.width * dx, frame.height * (y + dy)); idle() }
            }

            slide(right, 0.7f, -0.3f, release = false)
            val louder = audio.getStreamVolume(music); assertTrue("up is louder: $louder of $max", louder > max / 3)
            assertEquals(View.VISIBLE, hint.visibility); assertEquals("${Math.round(100f * louder / max)}%", hint.text.toString())
            assertEquals("the brightness stays", none, bright(), 0f)
            shot("slide-volume-${p.widthClass}", p)
            frame.touch(android.view.MotionEvent.ACTION_UP, right, frame.height * 0.4f); pass(600); assertEquals(View.GONE, hint.visibility)
            repeat(3) { slide(right, 0.1f + 0.05f, 0.7f) }; assertEquals(0, audio.getStreamVolume(music)); assertEquals("0%", hint.text.toString())
            repeat(3) { slide(right, 0.85f, -0.7f) }; assertEquals(max, audio.getStreamVolume(music)); assertEquals("100%", hint.text.toString())

            slide(left, 0.4f, 0.1f); val darker = bright(); assertTrue("from the system's 25%, down: $darker", darker > 0f && darker < 0.25f)
            slide(left, 0.7f, -0.2f); assertTrue("up is brighter", bright() > darker)
            repeat(3) { slide(left, 0.15f, 0.7f) }; assertEquals("never off", 0.01f, bright(), 0f); assertEquals("0%", hint.text.toString())
            repeat(3) { slide(left, 0.85f, -0.7f) }; assertEquals(1f, bright(), 0f); shot("slide-brightness-${p.widthClass}", p)
            assertEquals("the volume stays", max, audio.getStreamVolume(music))

            pass(1000)
            slide(left, 0.5f, 0.05f, dx = 0.5f); slide(right, 0.01f, 0.5f)
            assertEquals("not sideways, nor from the edge", View.GONE, hint.visibility); assertEquals(max, audio.getStreamVolume(music)); assertEquals(1f, bright(), 0f)
            pass(500); assertEquals("a slide is no tap", View.GONE, controls.visibility); assertEquals(50_000L, c.player.currentPosition)

            p.onPictureInPictureModeChanged(true, p.resources.configuration); idle(); assertEquals("not for the app below the small window", none, bright(), 0f)
            p.onPictureInPictureModeChanged(false, p.resources.configuration); idle(); assertEquals(1f, bright(), 0f)

            fun fixed(on: Boolean) = org.robolectric.util.ReflectionHelpers.setField(p.applicationContext.getSystemService(android.content.Context.AUDIO_SERVICE), "mUseFixedVolume", on)
            fixed(true); slide(right, 0.3f, 0.4f); assertEquals("a device with a fixed volume", View.GONE, hint.visibility)
            fixed(false)
        }
    }

    private fun chapter(ms: Long, title: String): com.liskovsoft.mediaserviceinterfaces.data.ChapterItem = fake(mapOf("getStartTimeMs" to ms, "getTitle" to title))
    private fun described(text: String, vararg chapters: Pair<Long, String>): MediaItemMetadata =
        fake(mapOf("getTitle" to "Harbor Lights", "getAuthor" to "The Tin Orchards", "getChannelId" to "UCtin", "getDescription" to text, "getChapters" to chapters.map { chapter(it.first, it.second) }.ifEmpty { null }))

    @Test fun chapters() {
        for ((name, q) in mapOf("phone" to phone, "tablet" to tablet)) {
            val p = player(q, dark = name == "phone")
            val c = play(p, 0); c.silence(1_000_000, 70_000)
            val root = p.window.decorView; val seek = p.part<SeekSlider>("seek")
            assertFalse("Chapters" in root.texts()); assertEquals(emptyList<Long>(), seek.marks)
            p.onMetadata(described("x", 0L to "Red light", 60_000L to "Honeycomb", 460_000L to "Tug of war")); pass(600)
            assertEquals(listOf(0L, 60_000L, 460_000L), seek.marks)
            assertTrue("Honeycomb" in root.texts())
            shot("chapters-$name", p)
            root.click("Chapters"); shot("chapter-list-$name", dialogRoot())
            assertTrue(dialogRoot().texts().containsAll(listOf("0:00  Red light", "1:00  Honeycomb", "7:40  Tug of war")))
            dialogRoot().click("7:40  Tug of war"); assertEquals(460_000L, c.player.currentPosition)
            pass(600); assertTrue("Tug of war" in root.texts())
            assertEquals("Red light", seek.labelFor(59_999))
            root.click("Chapters")
            c.open("bbbbbbbbbbb"); idle(); c.silence(1_000_000, 5_000)
            dialogRoot().click("1:00  Honeycomb"); assertEquals("a time of the last video", 5_000L, c.player.currentPosition)
            assertFalse("the next video", "Chapters" in root.texts()); assertEquals(emptyList<Long>(), seek.marks)
        }
        val p = player(tablet, fullscreen = true)
        val c = play(p, 0); c.silence(1_000_000, 70_000)
        val button = p.part<View>("chapterBtn")
        assertEquals(View.GONE, button.visibility)
        p.onMetadata(described("x", 0L to "Red light", 60_000L to "Honeycomb")); pass(600)
        assertEquals(View.VISIBLE, button.visibility); shot("chapters-full", p)
        p.window.decorView.click("Honeycomb"); dialogRoot().click("0:00  Red light"); assertEquals(0L, c.player.currentPosition)
    }

    /** Taps the first [part] of a text. */
    private fun android.widget.TextView.tapOn(part: String) {
        val at = text.toString().indexOf(part) + 1
        val line = layout.getLineForOffset(at)
        val r = android.graphics.Rect(0, 0, width, height)
        val top = rootView as ViewGroup
        top.offsetDescendantRectToMyCoords(this, r)
        top.tap(r.left + totalPaddingLeft + layout.getPrimaryHorizontal(at) + 2, r.top + totalPaddingTop + (layout.getLineTop(line) + layout.getLineBottom(line)) / 2f); idle()
    }

    @Test fun linksInTexts() {
        val p = player(phone)
        val c = play(p, 0); c.silence(200_000)
        val text = "Solo at 1:23, end at 9:59\nhttps://youtu.be/bbbbbbbbbbb?t=5 and https://www.youtube.com/@tin\nhttps://example.com/a.\n\n\nThe end"
        p.onMetadata(described(text)); pass(600)
        p.window.decorView.click("Show more")
        val desc = p.withText("Solo at") as android.widget.TextView
        shot("links", p)
        desc.tapOn("1:23"); assertEquals(83_000L, c.player.currentPosition)
        desc.tapOn("9:59"); assertEquals("past the end: no link", 83_000L, c.player.currentPosition)
        desc.tapOn("https://youtu"); shadowOf(p).nextStartedActivity.let { assertEquals("bbbbbbbbbbb", it.getStringExtra(PlayerActivity.EXTRA_VIDEO_ID)); assertEquals(5, it.getIntExtra(PlayerActivity.EXTRA_START_SECONDS, 0)) }
        desc.tapOn("https://www"); assertEquals(ChannelActivity::class.java.name, shadowOf(p).nextStartedActivity.component!!.className)
        desc.tapOn("https://example"); shadowOf(p).nextStartedActivity.let { assertEquals(Intent.ACTION_VIEW, it.action); assertEquals("https://example.com/a", it.dataString) }

        val long = fake<CommentItem>(mapOf("getMessage" to "Best part 0:42\n" + "more words\n".repeat(20), "getAuthorName" to "@a", "isEmpty" to true))
        answer(); Repo.itemsForTest = null
        val links = PlayerActivity::class.java.getDeclaredMethod("withLinks", String::class.java).apply { isAccessible = true }
        p.showComments(CommentsAdapter(p, "k", { Observable.just(page(null, long)) }, { links.invoke(p, it) as CharSequence }) {}); idle()
        val comment = p.withText("Best part") as android.widget.TextView
        val lines = comment.maxLines
        comment.tapOn("0:42"); assertEquals(42_000L, c.player.currentPosition); assertEquals("only follows the link", lines, comment.maxLines)
        comment.tapOn("Best"); assertEquals("a tap beside it opens the comment", Int.MAX_VALUE, comment.maxLines); assertEquals(42_000L, c.player.currentPosition)
    }

    @Test fun verticalVideosFillThePortraitScreen() {
        for (q in listOf(phone, tabletPort)) {
            val p = player(q); val c = running.last()
            play(p, 0)
            val info = p.part<View>("infoList"); val frame = p.part<View>("playerFrame"); val button = p.part<View>("fullscreenBtn")
            p.onVideoSize(1080, 1920); idle(); assertEquals("not by itself", View.VISIBLE, info.visibility)
            button.performClick(); idle()
            assertEquals(View.GONE, info.visibility); assertEquals(p.window.decorView.height, frame.height)
            assertEquals("the screen isn't turned", android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED, p.requestedOrientation)
            shot("vertical-${p.widthClass}", p)
            button.performClick(); idle(); assertEquals(View.VISIBLE, info.visibility)
            button.performClick(); idle()
            @Suppress("DEPRECATION") p.onBackPressed(); idle(); assertFalse("Back leaves fullscreen first", p.isFinishing); assertEquals(View.VISIBLE, info.visibility)
            button.performClick(); idle()

            fun turn(w: Int, h: Int) { val cfg = android.content.res.Configuration(p.resources.configuration); cfg.screenWidthDp = w; cfg.screenHeightDp = h
                cfg.orientation = if (w > h) android.content.res.Configuration.ORIENTATION_LANDSCAPE else android.content.res.Configuration.ORIENTATION_PORTRAIT; c.configurationChange(cfg); idle() }
            val w = p.resources.configuration.screenWidthDp; val h = p.resources.configuration.screenHeightDp
            turn(h, w); turn(w, h); assertEquals("still fullscreen after turning it and back", View.GONE, info.visibility)
            p.onVideoSize(1920, 1080); idle(); assertEquals("the next video is a wide one", View.VISIBLE, info.visibility)
            button.performClick(); idle(); assertEquals("a wide one turns the screen", android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE, p.requestedOrientation)
        }
    }

    @Test fun audioLanguages() {
        for ((name, full) in mapOf("phone" to false, "tablet" to true)) {
            val p = player(if (full) tablet else phone, fullscreen = full)
            val c = play(p, 0)
            val root = p.window.decorView
            fun has() = ArrayList<View>().also { root.findViewsWithText(it, "Audio language", View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION) }.any { it.isShown }
            assertFalse("one language", has())
            fun set(field: String, v: Any?) = DalanTrackSelector::class.java.getDeclaredField(field).apply { isAccessible = true }.set(c.selector, v)
            set("audioLanguages", listOf("en\u2010US (original)", "de (dubbed)", "fr (dubbed-auto)", "en (descriptive)")); set("selectedAudio", "en\u2010US (original)")
            p.onTracksChanged(); idle()
            assertTrue(has()); shot("audio-$name", p)
            root.click("Audio language"); shot("audio-list-$name", dialogRoot())
            assertTrue(dialogRoot().texts().toString(), dialogRoot().texts().containsAll(listOf("English (United States) (original)", "German", "French (auto-dubbed)", "English (audio description)")))
            dialogRoot().click("German"); assertEquals("de (dubbed)", c.selector.chosenAudio)
            c.setQuality(480); assertEquals("de (dubbed)", c.selector.chosenAudio)
            c.retry(); assertEquals("kept when the video is loaded again", "de (dubbed)", c.selector.chosenAudio)
            c.open("bbbbbbbbbbb"); idle(); assertNull(c.selector.chosenAudio); assertFalse("the next video", has())
        }
    }

    @Test fun theRightCaptionIsTicked() {
        val p = player(tablet)
        val c = play(p, 0)
        fun sub(name: String, lang: String, url: String, type: String?): com.liskovsoft.mediaserviceinterfaces.data.MediaSubtitle = fake(mapOf("getName" to name, "getLanguageCode" to lang, "getVssId" to "a.en", "getBaseUrl" to url, "getType" to type))
        fun tracks() = listOf(sub("English*", "en", "https://x/t?v=1", "asr"), sub("German*", "de", "https://x/t?v=1&tlang=de", "asr"), sub("French*", "fr", "https://x/t?v=1&tlang=fr", "asr"))
        fun load() = PlaybackController::class.java.getDeclaredField("formatInfo").apply { isAccessible = true }.set(c, fake<MediaItemFormatInfo>(mapOf("getSubtitles" to tracks())))
        fun ticked(): String { p.window.decorView.click("Captions"); fun all(v: View): List<android.widget.RadioButton> = if (v is android.widget.RadioButton) listOf(v) else if (v is ViewGroup) (0 until v.childCount).flatMap { all(v.getChildAt(it)) } else emptyList()
            return all(dialogRoot()).single { it.isChecked }.text.toString() }
        load()
        assertEquals("Off", ticked()); assertTrue(dialogRoot().texts().containsAll(listOf("English (auto)", "German (translated)", "French (translated)")))
        dialogRoot().click("French (translated)"); assertEquals("French (translated)", ticked())
        dialogRoot().click("English (auto)"); assertEquals("English (auto)", ticked())
        dialogRoot().click("German (translated)"); load(); assertEquals("after a reload", "German (translated)", ticked())
    }

    private fun View.all(): List<View> = listOf(this) + if (this is ViewGroup) (0 until childCount).flatMap { getChildAt(it).all() } else emptyList()

    @Test fun searchFilters() {
        for ((name, q) in mapOf("phone" to phone, "tablet" to tablet)) {
            size(q, name == "tablet")
            val asked = ArrayList<List<Any?>>()
            Repo.contentForTest = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(ContentService::class.java)) { _, m, a -> if (m.name == "getSearchObserve") { asked.add(a.toList()); Observable.never<Any>() } else if (m.returnType == Observable::class.java) Observable.never<Any>() else null } as ContentService
            RxJavaPlugins.setIoSchedulerHandler { Schedulers.trampoline() }
            val intent = Intent().putExtra(SearchActivity.EXTRA_QUERY, "quiet piano")
            val c = build(SearchActivity::class.java, intent).setup(); idle()
            val root = c.get().window.decorView
            fun chips() = dialogRoot().all().filterIsInstance<com.google.android.material.chip.Chip>().associateBy { it.text.toString() + if ((it.parent as ViewGroup).indexOfChild(it) == 0 && it.text == "Any") (it.parent as View).hashCode() else "" }
            root.click("Search filters")
            chips()["This week"]!!.performClick(); chips()["Over 20 minutes"]!!.performClick(); chips()["4K"]!!.performClick(); chips()["HDR"]!!.performClick(); chips()["View count"]!!.performClick(); idle()
            shot("search-filters-$name", dialogRoot())
            dialogRoot().click("Show results")
            val all = (SearchOptions.UPLOAD_DATE_THIS_WEEK or SearchOptions.DURATION_OVER_20 or SearchOptions.FEATURE_4K or SearchOptions.FEATURE_HDR or SearchOptions.SORT_BY_VIEW_COUNT)
            assertEquals(listOf(listOf("quiet piano"), listOf("quiet piano", all)), asked)
            shot("search-filtered-$name", c.get())

            val state = android.os.Bundle(); c.saveInstanceState(state)
            val again = build(SearchActivity::class.java, intent).create(state).start().resume().visible().get(); idle()
            assertEquals("after a rotation or restart", listOf("quiet piano", all), asked.last())
            val view = again.window.decorView
            view.click("Search filters, 5 on"); assertTrue(chips()["This week"]!!.isChecked)
            chips()["Playlists"]!!.performClick(); idle(); assertFalse("playlists have no date", chips()["This week"]!!.isEnabled)
            shot("search-filters-playlists-$name", dialogRoot())
            dialogRoot().click("Show results"); assertEquals((SearchOptions.TYPE_PLAYLIST or SearchOptions.SORT_BY_VIEW_COUNT), asked.last()[1])
            val n = asked.size
            view.click("Search filters, 2 on"); dialogRoot().click("Show results"); assertEquals("nothing changed", n, asked.size)
            view.click("Search filters, 2 on"); dialogRoot().click("Reset"); assertEquals(listOf("quiet piano"), asked.last())
            view.click("Search filters"); assertFalse(chips()["This week"]!!.isChecked)
            val one = build(SearchActivity::class.java, Intent(intent).putExtra(SearchActivity.EXTRA_CHANNEL_ID, "UCtin")).setup().get(); idle()
            assertTrue("not in one channel", one.window.decorView.all().none { it.contentDescription == "Search filters" })
        }
    }

    private fun story(eachMs: Int = 2_000): com.liskovsoft.mediaserviceinterfaces.data.MediaItemStoryboard {
        val size = fake<com.liskovsoft.mediaserviceinterfaces.data.MediaItemStoryboard.Size>(mapOf("getDurationEachMS" to eachMs, "getWidth" to 160, "getHeight" to 90, "getRowCount" to 5, "getColCount" to 5))
        return object : com.liskovsoft.mediaserviceinterfaces.data.MediaItemStoryboard {
            override fun getGroupDurationMS() = 50_000
            override fun getGroupSize() = size
            override fun getGroupUrl(n: Int) = "sheet$n"
        }
    }
    private fun sheet() = Bitmap.createBitmap(800, 450, Bitmap.Config.RGB_565).also { val c = Canvas(it); for (i in 0 until 25) { c.save(); c.clipRect(i % 5 * 160, i / 5 * 90, i % 5 * 160 + 160, i / 5 * 90 + 90); c.drawColor(android.graphics.Color.HSVToColor(floatArrayOf(i * 14f, 0.6f, 0.8f))); c.restore() } }

    @Test fun seekPreviewLoadsOneSheetAtATime() {
        size(tablet, false)
        val asked = ArrayList<String>(); val answers = ArrayList<(Bitmap?) -> Unit>()
        val v = SeekPreview(start<MainActivity>()) { url, done -> asked.add(url); answers.add(done) }
        v.show(1_000, "0:01", 90); assertFalse(v.isReady); assertEquals(View.GONE, v.visibility)
        v.set(story(), 1_000_000); assertTrue(v.isReady)
        v.show(10_000, "0:10", 90); v.show(60_000, "1:00", 90); v.show(260_000, "4:20", 90)
        assertEquals(listOf("sheet0"), asked)
        answers[0](sheet()); assertEquals("then the latest, not all in between", listOf("sheet0", "sheet5"), asked)
        answers[1](sheet()); v.show(255_000, "", 90); v.show(20_000, "", 90); assertEquals("kept", 2, asked.size)
        for (i in 1..4) { v.show(i * 50_000L, "", 90); answers.last()(sheet()) }
        v.show(0, "", 90); assertEquals("only three are kept", "sheet0", asked.last()); answers.last()(null)
        val n = asked.size; v.show(1_000, "", 90); assertEquals("not again and again when it fails", n, asked.size)
        v.hide(); v.show(1_000, "", 90); assertEquals("but when dragged again", n + 1, asked.size); answers.last()(null)
        v.show(100_000, "", 90); val late = answers.last(); val m = asked.size
        v.set(story(), 50_000); late(sheet()); v.show(0, "", 90); assertEquals("a late answer for the last video", m + 1, asked.size)
        v.hide(); assertEquals(View.GONE, v.visibility)
        v.set(story(eachMs = 0), 50_000); assertFalse("no interval", v.isReady)
    }

    @Test fun seekPreviewInThePlayer() {
        for ((name, q) in mapOf("phone" to phone, "tablet" to tablet)) {
            val p = player(q, fullscreen = name == "tablet")
            val c = play(p, 0); c.silence(1_000_000, 0)
            p.onMetadata(described("x", 0L to "Red light", 460_000L to "Honeycomb")); idle()
            val seek = p.part<SeekSlider>("seek"); val preview = p.part<SeekPreview>("preview"); val frame = p.part<View>("playerFrame")
            assertEquals("the bubble, without frames", com.google.android.material.slider.LabelFormatter.LABEL_FLOATING, seek.labelBehavior)
            fun load(f: MediaItemFormatInfo) { PlaybackController::class.java.getDeclaredField("formatInfo").apply { isAccessible = true }.set(c, f); p.onTracksChanged(); idle() }
            load(fake(mapOf("getLengthSeconds" to "1000", "createStoryboard" to story())))
            assertEquals(com.google.android.material.slider.LabelFormatter.LABEL_GONE, seek.labelBehavior)
            @Suppress("UNCHECKED_CAST") (SeekPreview::class.java.getDeclaredField("sheets").apply { isAccessible = true }.get(preview) as android.util.LruCache<Int, Bitmap>).let { l -> l.put(9, sheet()); l.put(19, sheet()) }
            fun at(x: Float, a: Int) = seek.touch(a, x, seek.height / 2f).also { idle() }
            at(seek.width * 0.5f, android.view.MotionEvent.ACTION_DOWN); at(seek.width * 0.49f, android.view.MotionEvent.ACTION_MOVE); at(seek.width * 0.48f, android.view.MotionEvent.ACTION_MOVE)
            assertEquals(View.VISIBLE, preview.visibility); assertTrue(preview.all().filterIsInstance<android.widget.TextView>().single().text.endsWith("Honeycomb"))
            shot("preview-$name", p)
            at(seek.width.toFloat(), android.view.MotionEvent.ACTION_MOVE)
            assertTrue("inside the picture", preview.right <= frame.width && preview.top >= 0 && preview.left > frame.width / 2)
            shot("preview-end-$name", p)
            at(seek.width.toFloat(), android.view.MotionEvent.ACTION_UP); assertEquals(View.GONE, preview.visibility)
            load(fake(mapOf("getLengthSeconds" to "1000", "isLive" to true, "createStoryboard" to story())))
            assertEquals("live", com.google.android.material.slider.LabelFormatter.LABEL_FLOATING, seek.labelBehavior)
        }
    }

    private fun message(i: Int, text: String? = "message $i"): com.liskovsoft.mediaserviceinterfaces.data.ChatItem = fake(mapOf("getId" to "m$i", "getMessage" to text, "getAuthorName" to "@listener$i"))

    @Test fun liveChat() {
        for ((name, q) in mapOf("phone" to phone, "tablet" to tablet)) {
            val p = player(q, dark = name == "tablet"); val screen = running.last()
            val root = p.window.decorView; val list = p.part<RecyclerView>("infoList")
            p.onMetadata(described("x")); idle(); assertFalse("Live chat" in root.texts())
            p.onMetadata(fake(mapOf("getTitle" to "Lofi", "getLiveChatKey" to "chat"))); idle(); assertTrue("Live chat" in root.texts())
            var asked = 0; var s = PublishSubject.create<List<com.liskovsoft.mediaserviceinterfaces.data.ChatItem>>()
            p.showChat("chat") { asked++; s = PublishSubject.create(); s }; idle()
            assertTrue(s.hasObservers())
            s.onNext((1..30).map { message(it) } + message(31, null)); idle()
            assertEquals(31, list.adapter!!.itemCount)
            assertTrue("the newest at the top", root.texts().first { "message" in it }.contains("message 30"))
            s.onNext(listOf(message(30), message(32))); idle()
            assertEquals("no message twice", 32, list.adapter!!.itemCount); assertTrue(root.texts().first { "message" in it }.contains("message 32"))
            shot("chat-$name", p)
            for (b in 0..9) s.onNext((100 + b * 50 until 150 + b * 50).map { message(it) }); idle()
            assertEquals("capped", 1 + ChatAdapter.MAX, list.adapter!!.itemCount)
            list.scrollBy(0, 2000); idle(); val top = (list.layoutManager as LinearLayoutManager).findFirstVisibleItemPosition(); assertTrue(top > 0)
            s.onNext(listOf(message(900), message(901))); idle()
            assertEquals("stays where it is read", top + 2, (list.layoutManager as LinearLayoutManager).findFirstVisibleItemPosition())

            val before = s
            screen.pause().stop(); assertFalse("in the background", before.hasObservers())
            screen.start().resume(); idle(); assertEquals(2, asked); assertTrue(s.hasObservers())
            s.onComplete(); idle(); screen.pause().stop(); screen.start().resume(); idle(); assertEquals("ended: not again", 2, asked)
            p.showChat("chat") { s = PublishSubject.create(); s }; idle(); val last = s
            @Suppress("DEPRECATION") p.onBackPressed(); idle()
            assertFalse(p.isFinishing); assertFalse("closed", last.hasObservers()); assertTrue("Lofi" in root.texts())
            p.showChat("chat") { s = PublishSubject.create(); s }; s.onComplete(); idle(); assertTrue("The chat has ended." in root.texts())
            root.click("Close live chat"); assertTrue("Lofi" in root.texts())
        }
    }

    // ------------------------------------------------------------------ picture-in-picture

    @Test fun pictureInPicture() {
        val pm = shadowOf(RuntimeEnvironment.getApplication().packageManager)
        val p = player(phone); val screen = running.last(); val c = play(p, 0); c.silence(1_000_000)
        val info = p.part<View>("infoList"); val controls = p.part<View>("controls")
        fun leave(): Boolean { screen.userLeaving(); return p.isInPictureInPictureMode }
        c.player.playWhenReady = true; idle()
        assertFalse("the device can't", leave())
        pm.setSystemFeature(android.content.pm.PackageManager.FEATURE_PICTURE_IN_PICTURE, true)
        c.player.playWhenReady = false; idle(); assertFalse("paused", leave())
        c.player.playWhenReady = true; idle()
        c.settings.prefs.edit().putBoolean("pip", false).commit(); assertFalse("switched off", leave())
        c.settings.prefs.edit().putBoolean("pip", true).commit()
        p.startActivity(Intent(p, QueueActivity::class.java)); assertFalse("to another screen of the app", leave())
        screen.pause().resume()
        shadowOf(RuntimeEnvironment.getApplication()).checkActivities(true)
        PlayerActivity::class.java.getDeclaredMethod("followLink", com.aktivesolutions.dalan.util.TextLinks.Target::class.java).apply { isAccessible = true }
            .invoke(p, com.aktivesolutions.dalan.util.TextLinks.Target.Web("https://example.com")) // no browser: still here
        shadowOf(RuntimeEnvironment.getApplication()).checkActivities(false)
        assertTrue(leave())

        val cfg = p.resources.configuration
        p.onPictureInPictureModeChanged(true, cfg); idle()
        assertEquals(View.GONE, info.visibility); assertEquals(View.GONE, controls.visibility); shot("pip", p)
        p.part<View>("playerFrame").performClick(); idle(); assertEquals("no controls in the small window", View.GONE, controls.visibility)
        c.player.playWhenReady = false; idle(); assertEquals(View.GONE, controls.visibility)
        p.onPictureInPictureModeChanged(false, cfg); idle()
        assertEquals(View.VISIBLE, info.visibility); assertEquals(View.VISIBLE, controls.visibility)
    }

    @Test fun closingTheSmallWindow() {
        size(phone, false)
        fun inWindow(): Pair<PlayerActivity, org.robolectric.android.controller.ActivityController<*>> {
            val p = player(phone); val c = play(p, 0); c.silence(1_000_000); c.player.playWhenReady = true; idle()
            p.onPictureInPictureModeChanged(true, p.resources.configuration); idle()
            return p to running.last()
        }
        inWindow().let { (p, s) ->
            p.onPictureInPictureModeChanged(false, p.resources.configuration); idle(); s.pause().resume(); idle()
            assertFalse("expanded", p.isFinishing); s.pause().stop(); assertFalse("left later", p.isFinishing)
        }
        inWindow().let { (p, s) -> s.pause().stop(); assertFalse("the screen turned off", p.isFinishing)
            p.onPictureInPictureModeChanged(false, p.resources.configuration); assertTrue("closed, stopped first", p.isFinishing) }
        inWindow().let { (p, s) -> s.pause(); p.onPictureInPictureModeChanged(false, p.resources.configuration); s.stop(); assertTrue("closed, stopped last", p.isFinishing) }
        inWindow().let { (p, _) -> p.onSessionClosed(); assertTrue("closed in the app", p.isFinishing) }
        val p = player(phone); p.onSessionClosed(); assertFalse("the whole player stays", p.isFinishing)
    }

    @Test fun nothingLiesOnTheSmallWindow() {
        val p = player(phone); val c = play(p, 0); c.silence(1_000_000)
        p.onMetadata(described("x", 0L to "Red light", 60_000L to "Honeycomb")); idle()
        p.window.decorView.click("Chapters")
        val sheet = org.robolectric.shadows.ShadowDialog.getLatestDialog(); assertTrue(sheet.isShowing)
        p.onPictureInPictureModeChanged(true, p.resources.configuration); idle(); assertFalse(sheet.isShowing)
    }

    @Test @Config(sdk = [25]) fun noPictureInPictureBeforeAndroid8() {
        size(phone, false)
        shadowOf(RuntimeEnvironment.getApplication().packageManager).setSystemFeature(android.content.pm.PackageManager.FEATURE_PICTURE_IN_PICTURE, true)
        val p = player(phone); val c = play(p, 0); c.silence(1_000_000); c.player.playWhenReady = true; idle()
        running.last().userLeaving()
        assertFalse(PipUi.isSupported(p))
        assertFalse("Picture-in-picture" in start<SettingsActivity>().window.decorView.texts())
    }

    @Test fun pictureInPictureShapesAndButtons() {
        assertEquals(1920 to 1080, PipUi.ratio(1920, 1080)); assertEquals(1080 to 1920, PipUi.ratio(1080, 1920))
        assertEquals("too wide for Android", 239 to 100, PipUi.ratio(3000, 1000)); assertEquals(100 to 239, PipUi.ratio(1000, 3000)); assertEquals("not known yet", 16 to 9, PipUi.ratio(0, 0))
        size(phone, false); val a = start<MainActivity>()
        fun titles(playing: Boolean, skip: Boolean): List<String> {
            val params = PipUi.params(a, 16, 9, playing, skip, null)
            @Suppress("UNCHECKED_CAST") return (android.app.PictureInPictureParams::class.java.getDeclaredMethod("getActions").apply { isAccessible = true }.invoke(params) as List<android.app.RemoteAction>).map { it.title.toString() }
        }
        assertEquals(listOf("Pause"), titles(true, false)); assertEquals(listOf("Play", "Next video"), titles(false, true))
    }

    @Test fun aRatingThatFailsIsTakenBack() {
        size(phone, false); Repo.signedInForTest = true
        val io = TestScheduler(); val sent = ArrayList<String>(); var fail = true
        val p = player(phone); val c = play(p, 0)
        RxJavaPlugins.setIoSchedulerHandler { io }
        Repo.itemsForTest = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(MediaItemService::class.java)) { _, m, _ -> sent.add(m.name); if (fail) throw IllegalStateException("HTTP 403"); null } as MediaItemService
        val none = MediaItemMetadata.LIKE_STATUS_INDIFFERENT
        p.window.decorView.click("Like"); assertEquals(MediaItemMetadata.LIKE_STATUS_LIKE, c.likeStatus)
        p.window.decorView.click("Like") // while the first is on its way
        io.triggerActions(); idle()
        assertEquals(listOf("setLike"), sent); assertEquals(none, c.likeStatus); assertEquals("Couldn't update your rating. Try again.", org.robolectric.shadows.ShadowToast.getTextOfLatestToast())
        fail = false
        p.window.decorView.click("Like"); io.triggerActions(); idle(); assertEquals(MediaItemMetadata.LIKE_STATUS_LIKE, c.likeStatus)
        p.window.decorView.click("Like"); io.triggerActions(); idle(); assertEquals(none, c.likeStatus); assertEquals(listOf("setLike", "setLike", "removeLike"), sent)
    }

    /** What Dalan does with an answer can take a while (looking up handles), so it mustn't happen on the main thread. */
    @Test fun answersAreHandledOffTheMainThread() {
        RxJavaPlugins.reset()
        val at = java.util.concurrent.LinkedBlockingQueue<Boolean>()
        val g = object : MediaGroup by group(null, emptyList()) { override fun getMediaItems(): MutableList<MediaItem> { at.add(Looper.myLooper() == Looper.getMainLooper()); return ArrayList() } }
        val main = io.reactivex.android.schedulers.AndroidSchedulers.mainThread()
        Repo.contentForTest = fake<ContentService>(mapOf("getGroupObserve" to Observable.just<MediaGroup>(g).observeOn(main)))
        var delivered: Boolean? = null
        val d = Repo.subscribedChannel("key").subscribe { delivered = Looper.myLooper() == Looper.getMainLooper() }
        val end = System.currentTimeMillis() + 5_000
        while (delivered == null && System.currentTimeMillis() < end) { idle(); Thread.sleep(10) }
        d.dispose()
        assertEquals(false, at.poll()); assertEquals("the screen gets it on the main thread", true, delivered)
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
