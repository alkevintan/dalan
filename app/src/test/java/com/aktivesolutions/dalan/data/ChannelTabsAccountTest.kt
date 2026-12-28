package com.aktivesolutions.dalan.data

import com.aktivesolutions.dalan.ui.TestApp
import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.lang.reflect.Proxy

/**
 * Channel tabs and channel search come from YouTube's WEB client, which rejects the account's TV credentials: signed in, 0.6.0 got no tabs. So these requests
 * must be marked to go out without them.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class, sdk = [30])
class ChannelTabsAccountTest {
    private val sentWithoutAccount = ArrayList<Boolean>()

    // By name: internal to the vendored module, like the HTTP libraries it uses.
    private val service = Class.forName("com.liskovsoft.youtubeapi.browse.v2.BrowseService2")
    private val http = Class.forName("com.liskovsoft.googlecommon.common.helpers.RetrofitOkHttpHelper")

    @Suppress("UNCHECKED_CAST")
    private fun service(): Any = service.getDeclaredConstructor().newInstance().also { s ->
        val field = service.getDeclaredField("mBrowseApi").apply { isAccessible = true }
        val skipList = http.getDeclaredField("authSkipList").apply { isAccessible = true }.get(http.getField("INSTANCE").get(null)) as Collection<Any?>
        field.set(s, Proxy.newProxyInstance(javaClass.classLoader, arrayOf(field.type)) { _, _, _ ->
            val builder = Class.forName("okhttp3.Request\$Builder")
            val request = builder.getMethod("build").invoke(builder.getMethod("url", String::class.java).invoke(builder.getDeclaredConstructor().newInstance(), "https://www.youtube.com/"))
            Proxy.newProxyInstance(javaClass.classLoader, arrayOf(Class.forName("retrofit2.Call"))) { _, m, _ ->
                when (m.name) {
                    "request" -> request
                    "execute" -> { sentWithoutAccount.add(request in skipList); throw java.io.IOException("offline") }
                    else -> null
                }
            }
        })
    }

    @Test fun requestsLeaveTheAccountOut() {
        val tab = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(MediaGroup::class.java)) { _, m, _ ->
            when (m.name) { "getChannelId" -> "UCx"; "getTitle" -> "shorts"; "getParams" -> "x"; "getType" -> 0; else -> null }
        } as MediaGroup
        val s = service()
        try { service.getMethod("getChannelTabs", String::class.java).invoke(s, "UCx") } catch (_: Exception) { }
        try { service.getMethod("getChannelTab", MediaGroup::class.java).invoke(s, tab) } catch (_: Exception) { }
        try { service.getMethod("getChannelSearch", String::class.java, String::class.java).invoke(s, "UCx", "rain") } catch (_: Exception) { }
        assertEquals(listOf(true, true, true), sentWithoutAccount)
    }
}
