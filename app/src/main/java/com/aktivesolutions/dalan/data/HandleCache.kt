package com.aktivesolutions.dalan.data

import android.content.Context
import android.util.Log
import com.liskovsoft.mediaserviceinterfaces.data.MediaItem
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.ThreadFactory
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * channelId -> @handle, needed because the AiSList blocklist names channels by handle while Dalan's feeds (all
 * TVHTML5 responses) carry only the channel id. Unknown channels are looked up once through YouTube's oEmbed
 * endpoint (~440 bytes per video, `author_url` = https://www.youtube.com/@handle) and remembered on disk.
 *
 * Only used while the AI slop filter is on. Lookups never run on the main thread.
 */
object HandleCache {
    private const val TAG = "HandleCache"
    private const val CAPACITY = 5000
    private const val MAX_TRIES_PER_CHANNEL = 3 // per session: oEmbed refuses some videos (embedding disabled, age gate)

    private lateinit var file: File
    private val map = LruMap<String, String>(CAPACITY) // guarded by itself
    private val tries = ConcurrentHashMap<String, Int>()
    private val inFlight = ConcurrentHashMap<String, Future<*>>()
    @Volatile private var loaded = false
    @Volatile private var dirty = false

    /** Called on a worker thread with the channel key and the handle that was just learned. */
    @Volatile var onResolved: ((String, String) -> Unit)? = null

    private val pool = Executors.newFixedThreadPool(4, ThreadFactory { r ->
        Thread(r, "dalan-handles").apply { isDaemon = true; priority = Thread.MIN_PRIORITY + 1 }
    })

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder().connectTimeout(5, TimeUnit.SECONDS).readTimeout(5, TimeUnit.SECONDS).build()
    }

    fun init(context: Context) {
        file = File(File(context.filesDir, "aislop"), "handles.tsv")
    }

    /** Reads the saved map. Call off the main thread; cheap when already loaded. */
    fun load() {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            try {
                if (file.exists()) file.bufferedReader().useLines { lines ->
                    synchronized(map) {
                        for (l in lines) {
                            val tab = l.indexOf('\t')
                            if (tab > 0 && tab < l.length - 1) map[l.substring(0, tab)] = l.substring(tab + 1)
                        }
                    }
                }
            } catch (e: Exception) { Log.w(TAG, "load failed", e) }
            loaded = true
        }
    }

    /** Videos without a channel id are keyed by video (memory only through the LRU; still worth a lookup). */
    private fun key(item: MediaItem): String? =
        item.channelId?.takeIf { it.isNotEmpty() } ?: item.videoId?.takeIf { it.isNotEmpty() }?.let { "v:$it" }

    /** The cached handle (normalized, no @) for [item]'s channel, or null when unknown. Never touches the network. */
    fun handleFor(item: MediaItem): String? {
        if (!loaded) return null
        val k = key(item) ?: return null
        return synchronized(map) { map[k] }
    }

    fun size(): Int = synchronized(map) { map.size }

    /**
     * Starts lookups for every item whose channel handle is unknown and waits up to [waitMs] for them (0 = don't
     * wait). Lookups still running at the deadline carry on in the background and report through [onResolved].
     */
    fun resolve(items: Iterable<MediaItem>, waitMs: Long) {
        load()
        val started = ArrayList<Future<*>>()
        for (item in items) {
            val k = key(item) ?: continue
            val videoId = item.videoId?.takeIf { it.isNotEmpty() } ?: continue // channel tiles: nothing to ask oEmbed
            if (synchronized(map) { map.containsKey(k) }) continue
            if ((tries[k] ?: 0) >= MAX_TRIES_PER_CHANNEL) continue
            inFlight[k]?.let { started.add(it); continue }
            tries[k] = (tries[k] ?: 0) + 1
            val f = pool.submit { try { lookup(k, videoId) } finally { inFlight.remove(k) } }
            inFlight[k] = f
            started.add(f)
        }
        if (started.isEmpty()) return
        if (waitMs > 0) {
            val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(waitMs)
            for (f in started) {
                val left = deadline - System.nanoTime()
                if (left <= 0) break
                try { f.get(left, TimeUnit.NANOSECONDS) } catch (_: TimeoutException) { break } catch (_: Exception) { }
            }
        }
        scheduleSave()
    }

    private fun lookup(key: String, videoId: String) {
        val url = HttpUrl.parse("https://www.youtube.com/oembed")!!.newBuilder()
            .addQueryParameter("format", "json")
            .addQueryParameter("url", "https://www.youtube.com/watch?v=$videoId")
            .build()
        val handle = try {
            client.newCall(Request.Builder().url(url).build()).execute().use { r ->
                if (!r.isSuccessful) return
                Handles.fromUrl(JSONObject(r.body()?.string() ?: return).optString("author_url"))
            }
        } catch (e: Exception) { Log.d(TAG, "oEmbed $videoId: $e"); null } ?: return
        synchronized(map) { map[key] = handle }
        dirty = true
        onResolved?.invoke(key, handle)
    }

    // Saving gets its own thread: waiting for lookups on the lookup pool itself could starve it.
    private val saver = Executors.newSingleThreadExecutor(ThreadFactory { r -> Thread(r, "dalan-handles-save").apply { isDaemon = true } })
    private val savePending = java.util.concurrent.atomic.AtomicBoolean(false)

    private fun scheduleSave() {
        if (!savePending.compareAndSet(false, true)) return
        saver.submit {
            try {
                // Let the batch's lookups land first, so one write covers them (bounded: lookups time out in ~10 s).
                var waited = 0
                while (inFlight.isNotEmpty() && waited < 15_000) { Thread.sleep(250); waited += 250 }
            } finally {
                savePending.set(false)
                save()
            }
        }
    }

    @Synchronized
    private fun save() {
        if (!dirty) return
        dirty = false
        try {
            val snapshot = synchronized(map) { map.entries.filter { !it.key.startsWith("v:") }.map { it.key to it.value } }
            file.parentFile?.mkdirs()
            val tmp = File(file.path + ".tmp")
            tmp.bufferedWriter().use { w -> for ((k, v) in snapshot) { w.write(k); w.write('\t'.code); w.write(v); w.write('\n'.code) } }
            if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
        } catch (e: Exception) { Log.w(TAG, "save failed", e) }
    }
}
