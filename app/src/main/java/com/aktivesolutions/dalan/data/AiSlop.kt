package com.aktivesolutions.dalan.data

import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.aktivesolutions.dalan.R
import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup
import com.liskovsoft.mediaserviceinterfaces.data.MediaItem
import io.reactivex.schedulers.Schedulers
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The opt-in "AI slop" filter. No model runs anywhere: a video is hidden when its channel is on the community
 * AiSList blocklist (https://github.com/Override92/AiSList, CC BY-NC 4.0, downloaded at runtime and never bundled),
 * when the user reported the channel, or (strictest level) when its title carries AI-generation words.
 * The user's allow list beats all of these.
 *
 * It plugs into [Filters], so the master switch, History and "a video you opened yourself" behave as for
 * every other filter. Call [init] once from the Application, after [Filters.init].
 */
object AiSlop {
    private const val TAG = "AiSlop"

    const val KEY_ENABLED = "ai_slop_enabled"
    const val KEY_LEVEL = "ai_slop_level"
    const val KEY_TERMS = "ai_slop_terms"
    private const val KEY_REPORTED = "ai_slop_reported"
    private const val KEY_ALLOWED = "ai_slop_allowed"
    private const val KEY_LAST_SYNC = "ai_slop_last_sync"
    private const val KEY_ETAG = "ai_slop_etag_"

    const val LEVEL_LIST = "list"
    const val LEVEL_WARN = "warn"
    const val LEVEL_TITLES = "titles"

    const val RULE_ID = "ai_slop"

    private const val LIST_URL = "https://raw.githubusercontent.com/Override92/AiSList/main/AiSList/"
    private const val BLOCK = "aislist_blocklist"
    private const val WARN = "aislist_warnlist"
    private val SYNC_EVERY_MS = TimeUnit.DAYS.toMillis(7)

    /** How long a feed may wait for the first page's handle lookups before it is shown anyway. */
    private const val PREFETCH_WAIT_MS = 1500L

    val DEFAULT_TERMS: String get() = SlopTerms.DEFAULT

    private lateinit var appContext: Context
    private lateinit var prefs: SharedPreferences
    private lateinit var dir: File
    private var ready = false
    private val main = Handler(Looper.getMainLooper())

    @Volatile private var block: HandleSet = HandleSet.EMPTY
    @Volatile private var warn: HandleSet = HandleSet.EMPTY
    @Volatile private var titleMatcher: FilterMatcher? = null
    @Volatile private var reported: Map<String, String> = emptyMap() // channelId -> label
    @Volatile private var allowed: Map<String, String> = emptyMap()

    @Volatile var syncing = false
        private set
    @Volatile var lastError: String? = null
        private set

    /** Main thread, after list / sync status changes (the settings screen shows them). */
    @Volatile var statusListener: (() -> Unit)? = null

    lateinit var rule: FilterRule
        private set

    private val prefListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        when (key) {
            KEY_ENABLED -> {
                if (enabled) { loadAsync(); sync(force = false) }
                Filters.notifyChanged()
            }
            KEY_LEVEL -> {
                if (enabled && level != LEVEL_LIST && warn.size == 0) loadAsync(thenSync = true)
                rebuildTitleMatcher(); Filters.notifyChanged()
            }
            KEY_TERMS -> { rebuildTitleMatcher(); Filters.notifyChanged() }
        }
    }

    @Synchronized
    fun init(context: Context) {
        if (ready) return
        appContext = context.applicationContext
        prefs = Settings.get(appContext).prefs
        dir = File(appContext.filesDir, "aislop")
        rule = FilterRule(RULE_ID, appContext.getString(R.string.slop_rule_name), emptyList())
        HandleCache.init(appContext)
        HandleCache.onResolved = { _, handle -> if (enabled && isListedHandle(handle)) Filters.notifyChangedSoon() }
        reported = readMap(KEY_REPORTED)
        allowed = readMap(KEY_ALLOWED)
        rebuildTitleMatcher()
        prefs.registerOnSharedPreferenceChangeListener(prefListener)
        ready = true
        if (enabled) loadAsync(thenSync = true)
    }

    val enabled: Boolean get() = ready && prefs.getBoolean(KEY_ENABLED, false)
    val level: String get() = prefs.getString(KEY_LEVEL, LEVEL_LIST) ?: LEVEL_LIST
    val listSize: Int get() = block.size
    val warnSize: Int get() = warn.size
    val lastSyncMs: Long get() = if (ready) prefs.getLong(KEY_LAST_SYNC, 0) else 0
    fun reportedChannels(): Map<String, String> = reported
    fun allowedChannels(): Map<String, String> = allowed

    private fun isListedHandle(h: String?): Boolean =
        h != null && (block.contains(h) || (level != LEVEL_LIST && warn.contains(h)))

    /** True when the community list or the user's reports name this channel (ignores the allow list). */
    fun isListedChannel(item: MediaItem): Boolean {
        if (!enabled) return false
        val id = item.channelId
        if (!id.isNullOrEmpty() && reported.containsKey(id)) return true
        return isListedHandle(HandleCache.handleFor(item))
    }

    fun isAllowed(channelId: String?) = !channelId.isNullOrEmpty() && allowed.containsKey(channelId)

    /**
     * Whether the slop filter hides [item]. Main-thread safe and allocation-free on the hot path (no network:
     * an unknown channel counts as "not slop" until its lookup lands). [titleOnly] = a channel page the user
     * opened, where only title signals apply.
     */
    fun hides(item: MediaItem, titleOnly: Boolean): Boolean {
        if (!enabled) return false
        val id = item.channelId
        if (!id.isNullOrEmpty() && allowed.containsKey(id)) return false
        if (!titleOnly) {
            if (!id.isNullOrEmpty() && reported.containsKey(id)) return true
            if (isListedHandle(HandleCache.handleFor(item))) return true
        }
        val tm = titleMatcher ?: return false
        return tm.isHidden(item.title, null, null, titleOnly = true)
    }

    // ---- Handle lookups ----

    /** Blocking (io thread): looks up unknown channels of these groups, waiting at most ~1.5 s. */
    fun prefetch(groups: List<MediaGroup?>?) {
        if (!enabled || groups.isNullOrEmpty()) return
        val items = ArrayList<MediaItem>()
        for (g in groups) g?.mediaItems?.let { items.addAll(it) }
        prefetchItems(items)
    }

    fun prefetch(group: MediaGroup?) { if (enabled) group?.mediaItems?.let { prefetchItems(it) } }

    private fun prefetchItems(items: List<MediaItem>) {
        try { HandleCache.resolve(items, PREFETCH_WAIT_MS) } catch (e: Exception) { Log.w(TAG, "prefetch", e) }
    }

    /** Non-blocking: lookups run in the background; a hit re-filters visible screens through [Filters]. */
    fun prefetchAsync(items: List<MediaItem>) {
        if (!enabled || items.isEmpty()) return
        val copy = ArrayList(items)
        Schedulers.io().scheduleDirect { try { HandleCache.resolve(copy, 0) } catch (_: Exception) { } }
    }

    // ---- Reports and allow list (main thread) ----

    fun report(channelId: String, label: String) {
        reported = reported + (channelId to label)
        allowed = allowed - channelId
        saveMaps()
    }

    fun allow(channelId: String, label: String) {
        allowed = allowed + (channelId to label)
        reported = reported - channelId
        saveMaps()
    }

    fun forget(channelIds: Collection<String>) {
        reported = reported - channelIds
        allowed = allowed - channelIds
        saveMaps()
    }

    private fun saveMaps() {
        prefs.edit().putString(KEY_REPORTED, mapJson(reported)).putString(KEY_ALLOWED, mapJson(allowed)).apply()
        Filters.notifyChanged()
    }

    private fun mapJson(m: Map<String, String>) = JSONObject().also { o -> for ((k, v) in m) o.put(k, v) }.toString()

    private fun readMap(key: String): Map<String, String> = try {
        val o = JSONObject(prefs.getString(key, null) ?: "{}")
        val out = LinkedHashMap<String, String>()
        for (k in o.keys()) out[k] = o.optString(k, k)
        out
    } catch (_: Exception) { emptyMap() }

    private fun rebuildTitleMatcher() {
        titleMatcher = if (level == LEVEL_TITLES) {
            val terms = parseTerms(prefs.getString(KEY_TERMS, null) ?: DEFAULT_TERMS)
            FilterMatcher(listOf(FilterRule(RULE_ID, "", terms, Scope.TITLE)), 0).takeUnless { it.isEmpty() }
        } else null
    }

    // ---- The list files ----

    private fun binFile(name: String) = File(dir, "$name.bin")

    private fun loadAsync(thenSync: Boolean = false) {
        Schedulers.io().scheduleDirect {
            HandleCache.load()
            val b = readBin(BLOCK)
            if (b != null) block = b
            if (level != LEVEL_LIST) readBin(WARN)?.let { warn = it }
            if (b != null) Filters.notifyChangedSoon()
            postStatus()
            if (thenSync) sync(force = false)
        }
    }

    private fun readBin(name: String): HandleSet? = try {
        val f = binFile(name)
        if (!f.exists()) null else DataInputStream(BufferedInputStream(FileInputStream(f))).use { HandleSet.read(it) }
    } catch (e: Exception) { Log.w(TAG, "read $name", e); null }

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build()
    }
    private val syncRunning = AtomicBoolean(false)

    /** Downloads the list(s) when older than a week, or now when [force]. Silent on failure; keeps the last good copy. */
    fun sync(force: Boolean) {
        if (!enabled) return
        if (!force && System.currentTimeMillis() - lastSyncMs < SYNC_EVERY_MS && binFile(BLOCK).exists() &&
            (level == LEVEL_LIST || binFile(WARN).exists())) return
        if (!syncRunning.compareAndSet(false, true)) return
        syncing = true; lastError = null; postStatus()
        Schedulers.io().scheduleDirect {
            try {
                download(BLOCK)?.let { block = it }
                if (level != LEVEL_LIST) download(WARN)?.let { warn = it }
                prefs.edit().putLong(KEY_LAST_SYNC, System.currentTimeMillis()).apply()
                Filters.notifyChangedSoon()
            } catch (e: Exception) {
                Log.w(TAG, "sync failed", e)
                lastError = e.message ?: e.javaClass.simpleName
            } finally {
                syncing = false
                syncRunning.set(false)
                postStatus()
            }
        }
    }

    /** The new set, or null when unchanged (HTTP 304). Throws on network / parse errors. */
    private fun download(name: String): HandleSet? {
        val target = binFile(name)
        val etagKey = KEY_ETAG + name
        val req = Request.Builder().url("$LIST_URL$name.txt")
        val etag = prefs.getString(etagKey, null)
        if (etag != null && target.exists()) req.header("If-None-Match", etag)
        client.newCall(req.build()).execute().use { r ->
            if (r.code() == 304) return null
            if (!r.isSuccessful) throw java.io.IOException("HTTP ${r.code()}")
            val body = r.body() ?: throw java.io.IOException("empty body")
            val set = body.charStream().buffered().use { HandleSet.parse(it) }
            if (set.size == 0) throw java.io.IOException("empty list")
            dir.mkdirs()
            val tmp = File(target.path + ".tmp")
            DataOutputStream(BufferedOutputStream(FileOutputStream(tmp))).use { set.write(it) }
            if (!tmp.renameTo(target)) { target.delete(); if (!tmp.renameTo(target)) throw java.io.IOException("rename failed") }
            prefs.edit().putString(etagKey, r.header("ETag")).apply()
            return set
        }
    }

    private fun postStatus() { main.post { statusListener?.invoke() } }
}
