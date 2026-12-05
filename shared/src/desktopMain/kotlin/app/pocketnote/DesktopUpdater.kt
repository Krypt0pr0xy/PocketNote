package app.pocketnote

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** Selbst-Update der PC-App aus dem Branch "apk" (gleiche version.json wie Android). */
object DesktopUpdater {
    private const val VERSION_URL = "https://raw.githubusercontent.com/Krypt0pr0xy/PocketNote/apk/version.json"

    data class Release(val versionCode: Long, val buildId: Long, val versionName: String, val commit: String, val sha256: String, val url: String)

    suspend fun check(): Release? = withContext(Dispatchers.IO) {
        val c = URL("$VERSION_URL?t=${System.currentTimeMillis()}").openConnection() as HttpURLConnection
        c.connectTimeout = 10_000; c.readTimeout = 10_000; c.useCaches = false
        try {
            if (c.responseCode != 200) error("HTTP ${c.responseCode}")
            val j = Json.parseToJsonElement(c.inputStream.bufferedReader().readText()).jsonObject
            val d = j["desktop"]?.jsonObject?.get(DesktopInfo.os)?.jsonObject ?: error("Keine PC-Version für ${DesktopInfo.platform}")
            val r = Release(
                j["versionCode"]!!.jsonPrimitive.longOrNull ?: 0, j["buildId"]?.jsonPrimitive?.longOrNull ?: 0,
                j["versionName"]!!.jsonPrimitive.content, j["commit"]?.jsonPrimitive?.content ?: "",
                d["sha256"]?.jsonPrimitive?.content ?: "", d["url"]!!.jsonPrimitive.content,
            )
            if (!r.url.startsWith("https://")) error("bad url")
            val newer = r.versionCode > DesktopInfo.versionCode || (r.versionCode == DesktopInfo.versionCode && r.buildId > DesktopInfo.buildId)
            if (newer) r else null
        } finally { c.disconnect() }
    }

    suspend fun download(r: Release, progress: (Float) -> Unit): File = withContext(Dispatchers.IO) {
        val out = DesktopInfo.updateJar.apply { parentFile.mkdirs() }
        val part = File(out.parentFile, out.name + ".part")
        var url = URL(r.url)
        var c: HttpURLConnection
        var hops = 0
        while (true) {
            c = url.openConnection() as HttpURLConnection
            c.connectTimeout = 15_000; c.readTimeout = 30_000; c.instanceFollowRedirects = false
            val code = c.responseCode
            if (code in 300..399 && hops++ < 5) {
                val loc = c.getHeaderField("Location") ?: error("redirect without location")
                c.disconnect(); url = URL(url, loc)
                if (url.protocol != "https") error("insecure redirect")
                continue
            }
            if (code != 200) { c.disconnect(); error("HTTP $code") }
            break
        }
        val total = c.contentLengthLong
        val md = MessageDigest.getInstance("SHA-256")
        try {
            c.inputStream.use { inp ->
                part.outputStream().use { os ->
                    val buf = ByteArray(64 * 1024); var done = 0L
                    while (true) {
                        val n = inp.read(buf); if (n < 0) break
                        os.write(buf, 0, n); md.update(buf, 0, n); done += n
                        if (total > 0) progress(done.toFloat() / total)
                    }
                }
            }
        } finally { c.disconnect() }
        val sha = md.digest().joinToString("") { "%02x".format(it) }
        if (r.sha256.isNotEmpty() && !sha.equals(r.sha256, ignoreCase = true)) { part.delete(); error("SHA-256 stimmt nicht") }
        out.delete()
        if (!part.renameTo(out)) error("Konnte Update nicht speichern")
        out
    }
}
