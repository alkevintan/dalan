package com.aktivesolutions.dalan.data

import com.aktivesolutions.dalan.ui.TestApp
import com.liskovsoft.youtubeapi.actions.ActionsApi
import com.liskovsoft.youtubeapi.actions.ActionsService
import okhttp3.ResponseBody
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.lang.reflect.Proxy

/** YouTube's refusal of a subscription or rating reaches the caller (patch 14 in THIRD_PARTY.md). */
@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class, sdk = [30])
class RefusedChangeTest {
    private val response = Class.forName("retrofit2.Response") // not a dependency of the app itself

    private fun service(answer: Any) = ActionsService().also { s ->
        ActionsService::class.java.getDeclaredField("mActionsApi").apply { isAccessible = true }.set(s, Proxy.newProxyInstance(javaClass.classLoader, arrayOf(ActionsApi::class.java)) { _, m, _ ->
            Proxy.newProxyInstance(javaClass.classLoader, arrayOf(m.returnType)) { _, c, _ -> if (c.name == "execute") answer else null }
        })
    }

    @Test fun isReported() {
        for (code in listOf(401, 403, 404, 500)) {
            val s = service(response.getMethod("error", Int::class.java, ResponseBody::class.java).invoke(null, code, ResponseBody.create(null, "{}")))
            for (change in listOf<() -> Unit>({ s.subscribe("UCx", null) }, { s.unsubscribe("UCx") }, { s.setLike("v") }, { s.removeLike("v") }, { s.setDislike("v") }, { s.removeDislike("v") }))
                assertThrows("HTTP $code", IllegalStateException::class.java) { change() }
        }
    }

    @Test fun anEmptyAnswerIsFine() { service(response.getMethod("success", Any::class.java).invoke(null, null as Any?)).subscribe("UCx", null) }
}
