package com.aktivesolutions.dalan.data

import android.content.Context
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.os.Build
import com.aktivesolutions.dalan.BuildConfig
import io.reactivex.Maybe
import io.reactivex.Single
import io.reactivex.schedulers.Schedulers
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/** In-app updates from the app registry (an F-Droid repo, see [RepoIndex]): check, download, verify. Installing is in ui/UpdateUi. */
object Updater {
    /** Where to get an APK by hand when an update can't be installed in place. */
    const val RELEASES_PAGE = "https://github.com/alkevintan/dalan/releases"

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build()
    }

    /** Emits the newest published build if it is newer than this one, otherwise just completes. Runs on io, delivered on the main thread. */
    fun check(context: Context): Maybe<Release> {
        val app = context.applicationContext
        return Maybe.fromCallable<Release> { findRelease(app) } // null completes; Single would fail with an NPE
            .subscribeOn(Schedulers.io()).observeOn(io.reactivex.android.schedulers.AndroidSchedulers.mainThread())
    }

    private fun findRelease(app: Context): Release? {
        val jar = File.createTempFile("entry", ".jar", app.cacheDir)
        val entry = try {
            jar.writeBytes(fetch("${RepoIndex.URL}/entry.jar", 1L shl 20))
            RepoIndex.readEntry(jar)
        } finally {
            jar.delete()
        }
        val body = fetch(RepoIndex.URL + entry.name, 8L shl 20)
        // Also happens for a moment while a new index is being published; the next check gets a matching pair.
        if (RepoIndex.sha256(body) != entry.sha256) throw IOException("registry: index does not match entry.jar")
        return RepoIndex.latest(JSONObject(String(body, Charsets.UTF_8)), app.packageName, BuildConfig.VERSION_CODE.toLong(), Build.VERSION.SDK_INT)
    }

    /** The body at [url], refusing anything over [maxBytes]. */
    private fun fetch(url: String, maxBytes: Long): ByteArray =
        client.newCall(Request.Builder().url(url).header("User-Agent", "Dalan-Updater").build()).execute().use { r ->
            if (!r.isSuccessful) throw IOException("HTTP ${r.code()}")
            val source = r.body()!!.source()
            if (source.request(maxBytes + 1)) throw IOException("response too large")
            source.readByteArray()
        }

    fun updatesDir(context: Context): File = File(context.externalCacheDir ?: context.cacheDir, "updates")

    /**
     * Downloads the APK into the updates dir (older files there are deleted first) and checks its SHA-256
     * against the signed index. Disposing the Single cancels the HTTP call. [onProgress] is called on the io thread, 0..100.
     */
    fun download(context: Context, r: Release, onProgress: (Int) -> Unit): Single<File> {
        val dir = updatesDir(context)
        return Single.create<File> { emitter ->
            dir.deleteRecursively()
            dir.mkdirs()
            val out = File(dir, "dalan-${r.versionCode}.apk")
            val digest = MessageDigest.getInstance("SHA-256")
            val call: Call = client.newCall(Request.Builder().url(r.apkUrl).header("User-Agent", "Dalan-Updater").build())
            emitter.setCancellable { call.cancel() }
            try {
                call.execute().use { resp ->
                    if (!resp.isSuccessful) throw IOException("HTTP ${resp.code()}")
                    val body = resp.body()!!
                    val total = if (r.apkSize > 0) r.apkSize else body.contentLength()
                    var done = 0L
                    var last = -1
                    body.byteStream().use { ins ->
                        out.outputStream().use { os ->
                            val buf = ByteArray(32 * 1024)
                            while (true) {
                                val n = ins.read(buf)
                                if (n < 0) break
                                os.write(buf, 0, n)
                                digest.update(buf, 0, n)
                                done += n
                                if (total > 0) {
                                    val pct = (done * 100 / total).toInt().coerceAtMost(100)
                                    if (pct != last) { last = pct; onProgress(pct) }
                                }
                            }
                        }
                    }
                    if (RepoIndex.hex(digest.digest()) != r.sha256) throw IOException("sha256 mismatch")
                }
                if (!emitter.isDisposed) emitter.onSuccess(out)
            } catch (e: Throwable) {
                out.delete()
                if (!emitter.isDisposed) emitter.onError(e)
            }
        }.subscribeOn(Schedulers.io()).observeOn(io.reactivex.android.schedulers.AndroidSchedulers.mainThread())
    }

    enum class Verdict { OK, NOT_OURS, NOT_NEWER, BAD_SIGNATURE }

    /**
     * Checks the downloaded APK is Dalan, newer than the installed build, and signed with the installed certificate(s).
     * Parses and verifies the whole APK: call it off the main thread.
     */
    @Suppress("DEPRECATION")
    fun verify(context: Context, apk: File): Verdict {
        val pm = context.packageManager
        val modern = Build.VERSION.SDK_INT >= 28
        // API 28's getPackageArchiveInfo only collects certificates when GET_SIGNATURES is set, so pass both there.
        val flags = if (modern) PackageManager.GET_SIGNING_CERTIFICATES or PackageManager.GET_SIGNATURES else PackageManager.GET_SIGNATURES
        val archive = pm.getPackageArchiveInfo(apk.path, flags) ?: return Verdict.NOT_OURS
        if (archive.packageName != context.packageName) return Verdict.NOT_OURS
        val code = if (Build.VERSION.SDK_INT >= 28) archive.longVersionCode else archive.versionCode.toLong()
        if (code <= BuildConfig.VERSION_CODE) return Verdict.NOT_NEWER
        val installed = pm.getPackageInfo(context.packageName, flags)
        val ok = if (modern) {
            val a = archive.signingInfo
            val i = installed.signingInfo
            when {
                a == null || i == null -> false
                // Multiple signers: no rotation, the sets must match exactly (as the platform requires).
                a.hasMultipleSigners() || i.hasMultipleSigners() ->
                    a.apkContentsSigners.toSet() == i.apkContentsSigners.toSet()
                // One signer: the update's lineage (rotated keys included) must contain the installed signer.
                else -> i.apkContentsSigners.firstOrNull()?.let { it in a.signingCertificateHistory } ?: false
            }
        } else {
            val a = archive.signatures?.toSet().orEmpty()
            a.isNotEmpty() && a == installed.signatures?.toSet().orEmpty()
        }
        return if (ok) Verdict.OK else Verdict.BAD_SIGNATURE
    }
}
