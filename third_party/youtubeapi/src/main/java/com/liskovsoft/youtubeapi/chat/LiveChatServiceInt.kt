package com.liskovsoft.youtubeapi.chat

import com.liskovsoft.mediaserviceinterfaces.data.ChatItem
import com.liskovsoft.sharedutils.mylogger.Log
import com.liskovsoft.youtubeapi.chat.gen.LiveChatResult
import com.liskovsoft.youtubeapi.chat.gen.getActions
import com.liskovsoft.youtubeapi.chat.gen.getContinuation
import com.liskovsoft.youtubeapi.chat.impl.ChatItemImpl
import com.liskovsoft.googlecommon.common.helpers.RetrofitHelper

internal object LiveChatServiceInt {
    private val TAG = LiveChatServiceInt::class.simpleName
    private const val RETRY_MS = 5_000L
    private const val MIN_PAUSE_MS = 500L
    private const val MAX_ENDS = 3
    private val mApi by lazy { RetrofitHelper.create(LiveChatApi::class.java) }

    /**
     * DALAN: rewritten. Upstream only noticed an interruption while it slept: interrupted during a request it went on for good,
     * without a pause. It also retried without a pause while there was no network, and never noticed the end of a chat.
     */
    fun openLiveChat(chatKey: String, onChatItem: OnChatItem, isStopped: () -> Boolean) =
        listen(chatKey, onChatItem, isStopped, ::getLiveChatResult, Thread::sleep)

    internal fun listen(chatKey: String, onChatItem: OnChatItem, isStopped: () -> Boolean, fetch: (String) -> LiveChatResult?, sleep: (Long) -> Unit) {
        var key = chatKey
        var ends = 0
        while (!isStopped()) {
            var pauseMs = RETRY_MS
            try {
                val result = fetch(key) // null: no answer
                if (isStopped()) return
                result?.getActions()?.forEach { it?.let { onChatItem.onChatItem(ChatItemImpl(it)) } }

                val continuation = result?.getContinuation()
                val next = continuation?.continuation
                if (!next.isNullOrEmpty()) {
                    ends = 0
                    key = next
                    pauseMs = continuation.timeoutMs?.toLong()?.coerceAtLeast(MIN_PAUSE_MS) ?: RETRY_MS
                } else if (result != null) {
                    // It's common for a stream to be interrupted: the end is only the end when it stays that way.
                    if (++ends >= MAX_ENDS) return
                    key = chatKey
                }
            } catch (e: NullPointerException) {
                Log.e(TAG, "Oops. Stopping. Got NPE.")
                e.printStackTrace()
                return
            } catch (e: Throwable) {
                // No network, or a request that failed: try again after a pause.
                // Android 4.4: StackOverflowError sometimes (is it recoverable?)
                Log.e(TAG, e.message)
                key = chatKey
            }
            try {
                if (!isStopped()) sleep(pauseMs)
            } catch (e: InterruptedException) {
                return
            }
        }
    }

    private fun getLiveChatResult(chatKey: String): LiveChatResult? {
        val chatQuery = LiveChatApiParams.getLiveChatQuery(chatKey)
        val wrapper = mApi.getLiveChat(chatQuery)
        return RetrofitHelper.get(wrapper)
    }

    interface OnChatItem {
        fun onChatItem(chatItem: ChatItem)
    }
}