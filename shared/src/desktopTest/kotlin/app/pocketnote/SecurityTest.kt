package app.pocketnote

import app.pocketnote.platform.*
import app.pocketnote.crypto.Crypto
import app.pocketnote.data.Item
import app.pocketnote.data.Kind
import app.pocketnote.data.Store
import app.pocketnote.sync.Discovery
import app.pocketnote.sync.Framed
import app.pocketnote.sync.Pairing
import app.pocketnote.sync.SecureChannel
import app.pocketnote.sync.SyncService
import app.pocketnote.ui.PairQr
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.file.Files
import java.util.Base64
import java.util.UUID
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SecurityTest {
    private fun store() = Store(Files.createTempDirectory("pn").toFile().pn())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Test fun mlkemRoundTrip() {
        val kp = Crypto.mlkem()
        assertEquals(Crypto.KEM_PK, kp.pub.size)
        val (ct, ss) = Crypto.encaps(kp.pub)
        assertEquals(Crypto.KEM_CT, ct.size)
        assertTrue(kp.decaps(ct).contentEquals(ss))
        // manipuliertes Chiffrat -> anderes Geheimnis (implizite Ablehnung)
        val bad = ct.copyOf().also { it[5] = (it[5] + 1).toByte() }
        assertFalse(kp.decaps(bad).contentEquals(ss))
    }

    private fun pair(keyA: ByteArray, keyB: ByteArray): Pair<Result<SecureChannel>, Result<SecureChannel>> {
        ServerSocket(0, 5, InetAddress.getLoopbackAddress()).use { ss ->
            var srv: Result<SecureChannel>? = null
            val t = thread { srv = runCatching { TcpSocket(ss.accept()).let { SecureChannel.handshake(it, keyB, initiator = false) } } }
            val cli = runCatching { SecureChannel.handshake(TcpSocket(Socket(InetAddress.getLoopbackAddress(), ss.localPort)), keyA, initiator = true) }
            t.join(10_000)
            return cli to srv!!
        }
    }

    @Test fun hybridHandshakeSameVault() {
        val k = Crypto.random(32)
        val (c, s) = pair(k, k)
        val a = c.getOrThrow(); val b = s.getOrThrow()
        a.sendText("hallo"); assertEquals("hallo", b.recvText())
        b.sendText("zurück"); assertEquals("zurück", a.recvText())
        a.close(); b.close()
    }

    @Test fun handshakeForeignVaultRejected() {
        val (c, s) = pair(Crypto.random(32), Crypto.random(32))
        assertTrue(c.exceptionOrNull() is SecureChannel.AuthException)
        assertTrue(s.exceptionOrNull() is SecureChannel.AuthException)
    }

    @Test fun announceEncryptedAndReplayResistant() {
        val k = Crypto.random(32); val disc = Discovery.discoveryKey(k)
        val id = UUID.randomUUID().toString()
        val pkt = Discovery.encodeMember(id, 48231, disc, Crypto.random(32))
        // Geräte-ID steht nicht im Klartext
        val raw = UUID.fromString(id).let { java.nio.ByteBuffer.allocate(16).putLong(it.mostSignificantBits).putLong(it.leastSignificantBits).array() }
        assertFalse(pkt.toList().windowed(16).any { it == raw.toList() })
        assertEquals(id, Discovery.decode(pkt, pkt.size, disc)?.deviceId)
        assertNull(Discovery.decode(pkt, pkt.size, Discovery.discoveryKey(Crypto.random(32))), "fremder Tresor kann nicht lesen")
        val forged = pkt.copyOf().also { it[20] = (it[20] + 1).toByte() }
        assertNull(Discovery.decode(forged, forged.size, disc), "Manipulation erkannt")
    }

    @Test fun localAddressFilter() {
        for (a in listOf("127.0.0.1", "192.168.1.5", "10.0.0.2", "172.16.4.4", "169.254.1.1", "100.100.1.1", "fd00::1", "fe80::1", "::1"))
            assertTrue(Discovery.isLocal(a), a)
        for (a in listOf("8.8.8.8", "1.1.1.1", "100.128.0.1", "2001:4860::8888"))
            assertFalse(Discovery.isLocal(a), a)
    }

    @Test fun pairingParallelGuessesLimited(): Unit = runBlocking {
        val a = store(); val sa = SyncService(a, scope, "Test"); sa.start()
        try {
            val code = sa.startPairing()
            val wrong = (0 until 12).map { i -> ((code.toLong() + 1 + i) % 100_000_000).toString().padStart(8, '0') }
            // 12 gleichzeitige Rateversuche: höchstens 3 dürfen überhaupt geprüft werden
            val results = wrong.map { w -> async(Dispatchers.IO) { runCatching { Pairing.join("127.0.0.1", sa.status.value.tcpPort, w, UUID.randomUUID().toString(), "x") } } }.awaitAll()
            assertTrue(results.all { it.isFailure })
            val wrongCode = results.count { it.exceptionOrNull()?.message == "Falscher Code" }
            assertTrue(wrongCode <= Pairing.MAX_FAILURES, "geprüft: $wrongCode")
        } finally { sa.stop() }
    }

    @Test fun pairingWithQrSecret(): Unit = runBlocking {
        val a = store(); val b = store(); val c = store()
        val sa = SyncService(a, scope, "Test"); val sb = SyncService(b, scope, "Test"); val sc = SyncService(c, scope, "Test")
        sa.start(); sb.start(); sc.start()
        try {
            a.save(Item("q1", Kind.PAGE, title = "QR"))
            val code = sa.startPairing()
            val qr = PairQr.encode(code, sa.status.value.tcpPort, listOf("127.0.0.1"), "PC", sa.status.value.pairingSecret)
            val info = PairQr.decode(qr)!!
            assertEquals(32, info.secret?.size)
            // richtiger Code, aber falsches QR-Geheimnis -> abgelehnt
            assertFailsWith<Exception> { sc.join("127.0.0.1", info.port, info.code, Crypto.random(32)) }
            assertNull(c.vault)
            val v = sb.join("127.0.0.1", info.port, info.code, info.secret)
            assertEquals(a.vault!!.key, v.key)
            assertNotNull(b.get("q1"))
            // Einladung ist verbraucht
            assertFailsWith<Exception> { sc.join("127.0.0.1", info.port, info.code, info.secret) }
        } finally { sa.stop(); sb.stop(); sc.stop() }
    }

    @Test fun oversizedFirstFrameRejected(): Unit = runBlocking {
        val a = store().apply { setVault(Store.newVault()) }
        val sa = SyncService(a, scope, "Test"); sa.start()
        try {
            Socket("127.0.0.1", sa.status.value.tcpPort).use { s ->
                s.soTimeout = 5000
                java.io.DataOutputStream(s.getOutputStream()).apply { writeInt(100 * 1024 * 1024); flush() }
                assertEquals(-1, runCatching { s.getInputStream().read() }.getOrDefault(-1), "Verbindung geschlossen")
            }
        } finally { sa.stop() }
    }

    @Test fun invalidItemsRejected() {
        assertTrue(SyncService.valid(Item("p1", Kind.PAGE, title = "ok")))
        assertFalse(SyncService.valid(Item("", Kind.PAGE)))
        assertFalse(SyncService.valid(Item("a\u0000b", Kind.PAGE)))
        assertFalse(SyncService.valid(Item("p", Kind.PAGE, parent = "p")))
        assertFalse(SyncService.valid(Item("p", Kind.PAGE, title = "x".repeat(2000))))
        assertFalse(SyncService.valid(Item("p", Kind.PAGE, order = Double.NaN)))
    }

    @Test fun keyRotationLocksOutOldDevices(): Unit = runBlocking {
        val v = Store.newVault()
        val a = store().apply { setVault(v) }
        val sa = SyncService(a, scope, "Test")
        val old = Base64.getDecoder().decode(v.key)
        sa.rotateVault()
        val now = Base64.getDecoder().decode(a.vault!!.key)
        assertFalse(old.contentEquals(now))
        val (c, s) = pair(old, now)
        assertTrue(c.isFailure && s.isFailure)
    }

    @Test fun vaultFileOwnerOnly() {
        val s = store().apply { setVault(Store.newVault()) }
        val f = java.io.File(s.dir.path, "vault.json")
        val perms = Files.getPosixFilePermissions(f.toPath()).map { it.name }.toSet()
        assertEquals(setOf("OWNER_READ", "OWNER_WRITE"), perms)
    }

    @Test fun updateSignature() {
        val json = """{"versionCode":1}""".toByteArray()
        assertFalse(UpdateSig.verify(json, Base64.getEncoder().encodeToString(ByteArray(64))))
        val key = java.io.File(System.getProperty("user.dir")).parentFile.resolve("keystore/update-ed25519.pem")
        if (!key.exists()) return
        val tmp = Files.createTempFile("v", ".json").toFile().apply { writeBytes(json) }
        val p = ProcessBuilder("sh", "-c", "openssl pkeyutl -sign -inkey '${key.path}' -rawin -in '${tmp.path}' | base64 -w0").start()
        val sig = p.inputStream.readBytes().decodeToString()
        p.waitFor()
        assertTrue(UpdateSig.verify(json, sig), "echte Signatur gültig")
        assertFalse(UpdateSig.verify("""{"versionCode":2}""".toByteArray(), sig), "geänderte version.json ungültig")
    }
}
