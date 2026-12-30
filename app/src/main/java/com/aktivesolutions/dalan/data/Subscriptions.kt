package com.aktivesolutions.dalan.data

import io.reactivex.disposables.Disposable
import java.util.concurrent.CopyOnWriteArrayList

/** Whether the account subscribes to a channel: what YouTube said last, or what the user has picked since. Main thread only. */
object Subscriptions {
    private val states = HashMap<String, Boolean>()
    private val running = HashMap<String, Disposable>()
    private var clock = 0
    private val changedAt = HashMap<String, Int>()
    private var clearedAt = 0
    private val listeners = CopyOnWriteArrayList<() -> Unit>()

    /** Null: not known. */
    operator fun get(channelId: String?): Boolean? = states[channelId]

    /** A change of this channel is on its way. */
    fun isBusy(channelId: String?) = channelId in running

    /** Take this before asking YouTube, for [learn]. */
    fun now() = clock

    /** What YouTube says. [asked]: [now] when it was asked; an answer from before a change, or for another account, is out of date. */
    fun learn(channelId: String?, subscribed: Boolean, asked: Int) {
        if (channelId.isNullOrEmpty() || isBusy(channelId) || states[channelId] == subscribed) return
        if (asked < clearedAt || asked < (changedAt[channelId] ?: 0)) return
        states[channelId] = subscribed
        changed()
    }

    /** Subscribes or unsubscribes, whatever happens to the screen that asked for it. [onFailed]: YouTube didn't take it, so nothing has changed. */
    fun set(channelId: String, on: Boolean, onFailed: () -> Unit) {
        if (isBusy(channelId)) return
        val old = states[channelId]
        states[channelId] = on
        changedAt[channelId] = ++clock
        var done = false
        val d = Repo.setSubscribed(channelId, on).subscribe({ done = true; running.remove(channelId); changedAt[channelId] = ++clock; changed() }, {
            done = true
            running.remove(channelId); changedAt[channelId] = ++clock
            if (old == null) states.remove(channelId) else states[channelId] = old
            changed(); onFailed()
        })
        if (!done) { running[channelId] = d; changed() }
    }

    /** Another account, or none. */
    fun clear() {
        running.values.toList().forEach { it.dispose() }
        running.clear(); states.clear(); changedAt.clear()
        clearedAt = ++clock
        changed()
    }

    fun addListener(l: () -> Unit) { listeners.add(l) }
    fun removeListener(l: () -> Unit) { listeners.remove(l) }
    private fun changed() { for (l in listeners) l() }
}
