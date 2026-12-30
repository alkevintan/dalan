package com.aktivesolutions.dalan.data

import okhttp3.HttpUrl
import okhttp3.MediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/** What a link alone doesn't tell: the id of a channel (with the call YouTube's own site uses for links), the title of a playlist. Blocking. */
internal object LinkLookup {
    private const val URL = "https://www.youtube.com/youtubei/v1/navigation/resolve_url?prettyPrint=false"
    private const val CLIENT_VERSION = "2.20261201.00.00"

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(10, TimeUnit.SECONDS).build()
    }

    /** Tests only: answers instead of YouTube. */
    @Volatile var forTest: ((String) -> String)? = null

    /** @throws NoSuchElementException there is no such channel */
    fun id(url: String): String {
        forTest?.let { return it(url) }
        val body = RequestBody.create(MediaType.parse("application/json"), request(url))
        client.newCall(Request.Builder().url(URL).post(body).build()).execute().use { r ->
            if (r.code() == 404) throw NoSuchElementException(url)
            if (!r.isSuccessful) throw IOException("HTTP ${r.code()}")
            return parse(r.body()?.string().orEmpty()) ?: throw NoSuchElementException(url)
        }
    }

    /** The title of a public playlist, or null. */
    fun playlistTitle(url: String): String? {
        forTest?.let { return it(url) }
        val oEmbed = HttpUrl.parse("https://www.youtube.com/oembed")!!.newBuilder().addQueryParameter("format", "json").addQueryParameter("url", url).build()
        client.newCall(Request.Builder().url(oEmbed).build()).execute().use { r ->
            return if (r.isSuccessful) JSONObject(r.body()?.string().orEmpty()).optString("title").takeIf { it.isNotBlank() } else null
        }
    }

    fun request(url: String): String = JSONObject()
        .put("context", JSONObject().put("client", JSONObject().put("clientName", "WEB").put("clientVersion", CLIENT_VERSION)))
        .put("url", url).toString()

    /** Null when the address leads to something else than a channel. */
    fun parse(json: String): String? = JSONObject(json).optJSONObject("endpoint")?.optJSONObject("browseEndpoint")
        ?.optString("browseId")?.takeIf { it.startsWith("UC") }
}
