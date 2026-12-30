package com.liskovsoft.youtubeapi.chat

import com.google.gson.Gson
import com.liskovsoft.mediaserviceinterfaces.data.ChatItem
import com.liskovsoft.youtubeapi.chat.gen.LiveChatResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.InterruptedIOException
import java.net.UnknownHostException

/** DALAN: when the live chat loop goes on, waits and stops. */
class DalanLiveChatTest {
    private val asked = ArrayList<String>()
    private val slept = ArrayList<Long>()
    private var messages = 0
    private var stopped = false

    private fun answer(next: String?, timeoutMs: Int? = 1000): LiveChatResult = Gson().fromJson(
        """{"continuationContents":{"liveChatContinuation":{"actions":[{"addChatItemAction":{"item":{"liveChatTextMessageRenderer":{"id":"a"}}}}]""" +
            (if (next == null) "" else ""","continuations":[{"timedContinuationData":{"continuation":"$next"${if (timeoutMs == null) "" else ""","timeoutMs":$timeoutMs"""}}}]""") + "}}}", LiveChatResult::class.java)

    private fun listen(fetch: (String) -> LiveChatResult?) = LiveChatServiceInt.listen("first", object : LiveChatServiceInt.OnChatItem {
        override fun onChatItem(chatItem: ChatItem) { messages++ }
    }, { stopped }, { asked.add(it); check(asked.size < 50) { "goes on and on" }; fetch(it) }, { slept.add(it) })

    @Test fun followsTheChatUntilItEnds() {
        val answers = arrayListOf(answer("b"), answer("c", 0), answer("d", null), answer(null), answer("e"), answer(null), answer(null), answer(null))
        listen { answers.removeAt(0) }
        assertEquals("three times without a next page is the end", listOf("first", "b", "c", "d", "first", "e", "first", "first"), asked)
        assertEquals("never without a pause", listOf(1000L, 500L, 5000L, 5000L, 1000L, 5000L, 5000L), slept)
        assertEquals(8, messages)
    }

    @Test fun waitsWhileThereIsNoNetwork() {
        listen { if (asked.size < 4) throw IllegalStateException(UnknownHostException()) else if (asked.size == 5) { stopped = true; null } else null }
        assertEquals(listOf(5000L, 5000L, 5000L, 5000L), slept)
    }

    @Test fun stopsWhenClosedDuringARequest() {
        listen { stopped = true; throw IllegalStateException(InterruptedIOException()) }
        assertEquals(1, asked.size); assertTrue(slept.isEmpty())
    }

    @Test fun nothingArrivesAfterItIsClosed() { listen { stopped = true; answer("b") }; assertEquals(0, messages) }
}
