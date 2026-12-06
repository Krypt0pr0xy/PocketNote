package app.pocketnote

import app.pocketnote.crypto.Crypto
import java.util.Base64

/**
 * Updates sind mit Ed25519 signiert (scripts/publish.sh signiert version.json, Schlüssel nur auf dem Build-Rechner).
 * Die App installiert nur, wenn die Signatur stimmt; die APK/JAR wird danach per SHA-256 aus der signierten
 * version.json geprüft. Ein manipuliertes GitHub-Konto oder ein Angreifer im Netz kann so kein Update unterschieben.
 */
object UpdateSig {
    private val PUBLIC_KEY: ByteArray = Base64.getDecoder().decode("GyqOseD19OoPz42vPpNxW6fKjurcF6/fFvoRGS6uJ9k=")

    fun verify(json: ByteArray, sigB64: String): Boolean {
        val sig = runCatching { Base64.getDecoder().decode(sigB64.trim()) }.getOrNull() ?: return false
        return Crypto.verifyEd25519(PUBLIC_KEY, json, sig)
    }

    /** Lädt [url] (klein, ohne Cache) als Bytes. */
    fun fetch(url: String, max: Int = 1 shl 20): ByteArray {
        val c = java.net.URL("$url?t=${System.currentTimeMillis()}").openConnection() as java.net.HttpURLConnection
        c.connectTimeout = 10_000; c.readTimeout = 10_000; c.useCaches = false
        try {
            if (c.responseCode != 200) error("HTTP ${c.responseCode}")
            val out = java.io.ByteArrayOutputStream()
            c.inputStream.use { inp ->
                val buf = ByteArray(8192)
                while (true) { val n = inp.read(buf); if (n < 0) break; out.write(buf, 0, n); if (out.size() > max) error("zu gross") }
            }
            return out.toByteArray()
        } finally { c.disconnect() }
    }

    /** version.json laden und Signatur (version.sig) prüfen; wirft bei falscher Signatur. */
    fun fetchVerified(versionUrl: String): String {
        val json = fetch(versionUrl)
        val sig = String(fetch(versionUrl.removeSuffix(".json") + ".sig", 4096))
        if (!verify(json, sig)) error("Update-Signatur ungültig – Update abgelehnt")
        return String(json)
    }
}
