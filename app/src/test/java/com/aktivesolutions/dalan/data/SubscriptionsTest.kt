package com.aktivesolutions.dalan.data

import com.aktivesolutions.dalan.ui.TestApp
import com.liskovsoft.mediaserviceinterfaces.MediaItemService
import io.reactivex.plugins.RxJavaPlugins
import io.reactivex.schedulers.TestScheduler
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.lang.reflect.Proxy

@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class, sdk = [30])
class SubscriptionsTest {
    private val io = TestScheduler()
    private val sent = ArrayList<String>()
    private var refuse = false

    @Before fun setUp() {
        RxJavaPlugins.setIoSchedulerHandler { io }
        Repo.itemsForTest = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(MediaItemService::class.java)) { _, m, a -> sent.add("${m.name} ${a[0]}"); if (refuse) throw IllegalStateException(); null } as MediaItemService
        Subscriptions.clear()
    }

    @After fun tearDown() { Subscriptions.clear(); Repo.itemsForTest = null; RxJavaPlugins.reset() }

    private fun answer() { io.triggerActions(); shadowOf(android.os.Looper.getMainLooper()).idle() }

    @Test fun anAnswerFromBeforeAChangeIsOutOfDate() {
        val before = Subscriptions.now()
        Subscriptions.learn("a", false, before); Subscriptions.learn("b", false, before)
        Subscriptions.set("a", true) {}
        assertTrue(Subscriptions.isBusy("a")); assertEquals(true, Subscriptions["a"])
        val during = Subscriptions.now()
        Subscriptions.set("a", false) {} // one at a time
        Subscriptions.learn("a", false, during)
        answer()
        assertEquals(listOf("subscribe a"), sent); assertFalse(Subscriptions.isBusy("a"))
        Subscriptions.learn("a", false, before); Subscriptions.learn("a", false, during)
        assertEquals("what the user picked counts", true, Subscriptions["a"])
        Subscriptions.learn("b", true, before); assertEquals("another channel's answer is still good", true, Subscriptions["b"])
        Subscriptions.learn("a", false, Subscriptions.now()); assertEquals("changed elsewhere since", false, Subscriptions["a"])
    }

    @Test fun aRefusedChangeIsTakenBack() {
        Subscriptions.learn("a", true, Subscriptions.now())
        refuse = true
        var failed = 0
        Subscriptions.set("a", false) { failed++ }; assertEquals(false, Subscriptions["a"])
        answer()
        assertEquals(true, Subscriptions["a"]); assertEquals(1, failed); assertFalse(Subscriptions.isBusy("a"))
    }

    @Test fun anotherAccount() {
        val before = Subscriptions.now()
        Subscriptions.learn("a", true, before)
        Subscriptions.set("b", true) {}
        Subscriptions.clear(); answer()
        assertNull(Subscriptions["a"]); assertNull(Subscriptions["b"])
        Subscriptions.learn("a", true, before); assertNull("asked for the last account", Subscriptions["a"])
    }
}
