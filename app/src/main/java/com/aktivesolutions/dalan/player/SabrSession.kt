// Ports of SmartTube's SabrLiveHeadFetcher and SabrSessionRefresher (MIT, Copyright (c) 2020-present yuliskov).
package com.aktivesolutions.dalan.player

import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.aktivesolutions.dalan.data.Repo
import com.google.android.exoplayer2.source.sabr.SabrLiveHeadProtocol
import com.google.android.exoplayer2.source.sabr.manifest.SabrManifest
import com.google.android.exoplayer2.source.sabr.manifest.SabrManifestParser
import com.liskovsoft.googlecommon.common.helpers.DefaultHeaders
import com.liskovsoft.mediaserviceinterfaces.data.MediaItemFormatInfo
import com.liskovsoft.sharedutils.okhttp.OkHttpManager
import com.liskovsoft.youtubeapi.videoinfo.SabrLiveHead
import okhttp3.MediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import java.util.concurrent.TimeUnit

private const val TAG = "DalanSabr"

/** Asks a live stream's current position over SABR, for streams whose formats have no URLs to ask. */
class SabrLiveHeadFetcher private constructor() : SabrLiveHead.Source {
    private val client: OkHttpClient by lazy {
        OkHttpManager.instance().client.newBuilder().callTimeout(TIMEOUT_MS, TimeUnit.MILLISECONDS).build()
    }

    override fun fetch(
        serverAbrStreamingUrl: String, videoPlaybackUstreamerConfig: String, poToken: String?,
        clientInfo: MediaItemFormatInfo.ClientInfo, audio: SabrLiveHead.Format, video: SabrLiveHead.Format?,
    ): SabrLiveHead? {
        val body = SabrLiveHeadProtocol.createRequestBody(videoPlaybackUstreamerConfig, poToken, clientInfo, audio, video)
        var url = serverAbrStreamingUrl
        for (i in 0..MAX_REDIRECTS) {
            val request = Request.Builder().url(withRequestNumber(url))
                .header("User-Agent", DefaultHeaders.APP_USER_AGENT)
                .header("Accept", "application/vnd.yt-ump")
                .post(RequestBody.create(PROTOBUF, body))
                .build()
            client.newCall(request).execute().use { r ->
                val b = r.body()
                if (!r.isSuccessful || b == null) { Log.w(TAG, "live head: HTTP ${r.code()}"); return null }
                val result = SabrLiveHeadProtocol.readResponse(b.byteStream())
                if (result.head != null || result.redirectUrl == null) return result.head
                url = result.redirectUrl!!
            }
        }
        return null
    }

    /** [url] with `rn=0`, replacing any `rn` it has. */
    private fun withRequestNumber(url: String): String {
        val u = Uri.parse(url)
        val b = u.buildUpon().clearQuery()
        for (k in u.queryParameterNames) if (k != "rn") b.appendQueryParameter(k, u.getQueryParameter(k))
        return b.appendQueryParameter("rn", "0").build().toString()
    }

    companion object {
        private val PROTOBUF = MediaType.parse("application/x-protobuf")
        private const val MAX_REDIRECTS = 2
        private const val TIMEOUT_MS = 5_000L

        fun install() = SabrLiveHead.setSource(SabrLiveHeadFetcher())
    }
}

/** Fetches [videoId]'s formats again when the SABR server asks for a new session; the player keeps playing its buffer meanwhile. */
class SabrSessionRefresher(private val videoId: String) : SabrManifest.SessionRefresher {
    // Called on the playback thread; the fetch starts on the main one like Dalan's other format requests.
    override fun refresh(reloadPlaybackToken: String?, callback: SabrManifest.SessionCallback) {
        Handler(Looper.getMainLooper()).post { fetch(reloadPlaybackToken, callback) }
    }

    @Suppress("CheckResult")
    private fun fetch(token: String?, callback: SabrManifest.SessionCallback) {
        Log.d(TAG, "new session for $videoId")
        Repo.reloadPlayerResponse(videoId, token) // drops the cached formats; without the token the server keeps asking
        Repo.formatInfo(videoId).subscribe({ f ->
            callback.onSession(if (!f.isUnplayable && f.containsSabrFormats()) SabrManifestParser.parseSession(f) else null)
        }, { e ->
            Log.w(TAG, "new session failed", e)
            callback.onSession(null)
        })
    }
}
