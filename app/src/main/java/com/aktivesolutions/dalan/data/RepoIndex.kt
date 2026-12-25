package com.aktivesolutions.dalan.data

import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.jar.JarFile

/** A build published in the app registry. [sha256] is the APK's, from the signed index. */
data class Release(
    val versionCode: Long,
    val version: String,
    val notes: String,
    val apkUrl: String,
    val apkSize: Long,
    val sha256: String,
)

/**
 * Reads the app registry, an F-Droid repo: `entry.jar` is signed with the repo key and names `index-v2.json` with its
 * sha256; the index lists every published version of every app with the APK's sha256.
 */
object RepoIndex {
    const val URL = "https://registry.aktivesolutions.com/repo"

    /** SHA-256 of the repo signing certificate, the same value F-Droid clients pin. */
    const val FINGERPRINT = "90a043263b2788e17bd12b9daa12bdf2241912918a7b57dcbfce7ba6eff6132c"

    /** The index file `entry.jar` vouches for. */
    data class Index(val name: String, val sha256: String)

    fun sha256(bytes: ByteArray): String = hex(MessageDigest.getInstance("SHA-256").digest(bytes))

    fun hex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it) }

    /** Checks that `entry.json` inside [jar] is signed by the certificate [fingerprint], and returns its index. */
    fun readEntry(jar: File, fingerprint: String = FINGERPRINT): Index {
        val json = try {
            JarFile(jar, true).use { j ->
                val entry = j.getJarEntry("entry.json") ?: throw IOException("registry: no entry.json")
                val bytes = j.getInputStream(entry).use { it.readBytes() } // throws if the content was altered
                // certificates is only set once the entry has been read, and is null for an unsigned one.
                if (entry.certificates?.any { sha256(it.encoded) == fingerprint } != true) throw IOException("registry: wrong signer")
                String(bytes, Charsets.UTF_8)
            }
        } catch (e: SecurityException) {
            throw IOException("registry: bad signature", e)
        }
        val index = JSONObject(json).getJSONObject("index")
        return Index(index.getString("name"), index.getString("sha256").lowercase())
    }

    /**
     * The newest version of [packageName] in an index-v2 [index] that is newer than [currentVersionCode] and runs on
     * Android API [sdk], or null. Versions on a release channel (beta, ...) are not offered.
     */
    fun latest(index: JSONObject, packageName: String, currentVersionCode: Long, sdk: Int): Release? {
        val versions = index.optJSONObject("packages")?.optJSONObject(packageName)?.optJSONObject("versions") ?: return null
        var best: Release? = null
        for (key in versions.keys()) {
            val v = versions.getJSONObject(key)
            if ((v.optJSONArray("releaseChannels")?.length() ?: 0) > 0) continue
            val manifest = v.getJSONObject("manifest")
            if ((manifest.optJSONObject("usesSdk")?.optInt("minSdkVersion") ?: 0) > sdk) continue
            val code = manifest.getLong("versionCode")
            if (code <= (best?.versionCode ?: currentVersionCode)) continue
            val file = v.getJSONObject("file")
            val name = file.getString("name")
            val sha = file.getString("sha256").lowercase()
            if (!name.matches(Regex("^/[A-Za-z0-9._-]+\\.apk$")) || !sha.matches(Regex("^[0-9a-f]{64}$"))) continue
            best = Release(
                versionCode = code,
                version = manifest.optString("versionName").ifEmpty { code.toString() },
                notes = v.optJSONObject("whatsNew")?.optString("en-US").orEmpty().trim(),
                apkUrl = URL + name,
                apkSize = file.optLong("size", -1),
                sha256 = sha,
            )
        }
        return best
    }
}
