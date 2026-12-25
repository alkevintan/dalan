package com.aktivesolutions.dalan.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.File
import java.io.IOException
import java.util.jar.JarFile
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** `resources/repo/` is a copy of the registry's real, public `entry.jar` and `index-v2.json`. */
class RepoIndexTest {
    private fun resource(name: String) = File(javaClass.getResource("/repo/$name")!!.toURI())
    private val pkg = "com.aktivesolutions.dalan"
    private val sha = "a".repeat(64)

    private fun version(code: Long, extra: String = "", file: String = "/${pkg}_$code.apk", hash: String = sha, minSdk: Int = 21) =
        """"v$code": {"file": {"name": "$file", "sha256": "$hash", "size": 123},
            "manifest": {"versionCode": $code, "versionName": "0.$code", "usesSdk": {"minSdkVersion": $minSdk}}$extra}"""

    private fun index(vararg versions: String) =
        JSONObject("""{"packages": {"$pkg": {"versions": {${versions.joinToString(",")}}}}}""")

    /** A copy of entry.jar with [change] applied to its files. */
    private fun jarWith(change: (MutableMap<String, ByteArray>) -> Unit): File {
        val files = LinkedHashMap<String, ByteArray>()
        JarFile(resource("entry.jar"), false).use { j ->
            j.entries().asSequence().forEach { e -> files[e.name] = j.getInputStream(e).use { it.readBytes() } }
        }
        change(files)
        val out = File.createTempFile("entry", ".jar").apply { deleteOnExit() }
        ZipOutputStream(out.outputStream()).use { z ->
            files.forEach { (name, bytes) -> z.putNextEntry(ZipEntry(name)); z.write(bytes); z.closeEntry() }
        }
        return out
    }

    @Test fun signedEntryVouchesForTheIndex() {
        val entry = RepoIndex.readEntry(resource("entry.jar"))
        assertEquals("/index-v2.json", entry.name)
        assertEquals(entry.sha256, RepoIndex.sha256(resource("index-v2.json").readBytes()))
    }

    @Test fun wrongKeyIsRejected() {
        assertThrows(IOException::class.java) { RepoIndex.readEntry(resource("entry.jar"), sha) }
    }

    @Test fun alteredEntryIsRejected() {
        val jar = jarWith { it["entry.json"] = it.getValue("entry.json") + ' '.code.toByte() }
        assertThrows(IOException::class.java) { RepoIndex.readEntry(jar) }
    }

    @Test fun unsignedEntryIsRejected() {
        val jar = jarWith { files -> files.keys.removeAll { it.startsWith("META-INF/") } }
        assertThrows(IOException::class.java) { RepoIndex.readEntry(jar) }
    }

    @Test fun readsTheRealIndex() {
        val index = JSONObject(resource("index-v2.json").readText())
        val r = RepoIndex.latest(index, "com.aktivesolutions.reruns", 2, 30)!!
        assertEquals(3L, r.versionCode)
        assertEquals("1.0.2", r.version)
        assertEquals("${RepoIndex.URL}/com.aktivesolutions.reruns_3.apk", r.apkUrl)
    }

    @Test fun highestNewerVersionIsOffered() {
        val i = index(version(10), version(12, """, "whatsNew": {"en-US": "New\n"}"""), version(11))
        val r = RepoIndex.latest(i, pkg, 9, 30)!!
        assertEquals(12L, r.versionCode)
        assertEquals("New", r.notes)
        assertEquals(sha, r.sha256)
        assertEquals(123L, r.apkSize)
    }

    @Test fun sameOrOlderOrMissingIsNot() {
        assertNull(RepoIndex.latest(index(version(9), version(8)), pkg, 9, 30))
        assertNull(RepoIndex.latest(index(version(10)), "other.app", 9, 30))
        assertNull(RepoIndex.latest(JSONObject("{}"), pkg, 9, 30))
    }

    @Test fun unusableVersionsAreSkipped() {
        val i = index(
            version(10, """, "releaseChannels": ["Beta"]"""),
            version(11, minSdk = 33),
            version(12, hash = "abc"),
            version(13, file = "/../x.apk"),
        )
        assertNull(RepoIndex.latest(i, pkg, 9, 30))
    }
}
