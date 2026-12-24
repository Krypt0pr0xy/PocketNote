package app.pocketnote

import app.pocketnote.platform.*
import app.pocketnote.crypto.Crypto
import app.pocketnote.data.Item
import app.pocketnote.data.Kind
import app.pocketnote.data.Merge
import app.pocketnote.data.Store
import app.pocketnote.sync.SyncService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.assertFailsWith

class SyncTest {
    private fun store() = Store(Files.createTempDirectory("pn").toFile().pn())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private fun waitFor(ms: Long = 8000, cond: () -> Boolean): Boolean {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) { if (cond()) return true; Thread.sleep(100) }
        return cond()
    }

    @Test fun recoveryCodeRoundTrip() {
        val k = Crypto.random(32)
        val c = Crypto.recoveryCode(k)
        assertTrue(Crypto.parseRecoveryCode(c)!!.contentEquals(k))
        assertNull(Crypto.parseRecoveryCode(c.replaceFirst(c[0], if (c[0] == 'A') 'B' else 'A')))
    }

    @Test fun concurrentEditsKeepBoth() {
        val base = Item("p1", Kind.PAGE, title = "T", body = "x", vv = mapOf("a" to 1))
        val a = base.copy(body = "von A", modified = 10, vv = mapOf("a" to 2))
        val b = base.copy(body = "von B", modified = 20, vv = mapOf("a" to 1, "b" to 1))
        val onA = Merge.merge(a, b); val onB = Merge.merge(b, a)
        assertEquals(2, onA.size)
        assertEquals(onA.toSet(), onB.toSet())   // beide Geräte kommen zum gleichen Ergebnis
        assertEquals("von B", onA[0].body)
        assertEquals("von A", onA[1].body)
    }

    @Test fun syncSameVaultOnly(): Unit = runBlocking {
        val v = Store.newVault()
        val a = store().apply { setVault(v) }
        val b = store().apply { setVault(v) }
        val c = store().apply { setVault(Store.newVault()) }  // andere Person
        val sa = SyncService(a, scope, "Test"); val sb = SyncService(b, scope, "Test"); val sc = SyncService(c, scope, "Test")
        sa.start(); sb.start(); sc.start()
        try {
            a.save(Item("n1", Kind.NOTEBOOK, title = "Arbeit"))
            a.save(Item("p1", Kind.PAGE, parent = "n1", title = "Hallo", body = "Geheim"))
            c.save(Item("x1", Kind.PAGE, title = "Fremd"))
            a.updateSettings(a.settings.copy(manualPeers = listOf("127.0.0.1:${sb.status.value.tcpPort}", "127.0.0.1:${sc.status.value.tcpPort}")))
            sa.syncNow()
            assertTrue(waitFor { b.get("p1")?.body == "Geheim" }, "B hat die Notiz")
            Thread.sleep(800)
            assertNull(c.get("p1"), "fremdes Gerät bekommt nichts")
            assertNull(a.get("x1"), "nichts vom fremden Gerät")
            // Änderung auf B kommt zurück
            b.save(b.get("p1")!!.copy(body = "Geändert auf B"))
            sa.syncNow()
            assertTrue(waitFor { a.get("p1")?.body == "Geändert auf B" })
        } finally { sa.stop(); sb.stop(); sc.stop() }
    }

    @Test fun pairingWithCode(): Unit = runBlocking {
        val a = store(); val b = store()
        val sa = SyncService(a, scope, "Test"); val sb = SyncService(b, scope, "Test")
        sa.start(); sb.start()
        try {
            a.save(Item("p9", Kind.PAGE, title = "Vom PC"))
            val code = sa.startPairing()
            val wrong = if (code == "00000000") "11111111" else "00000000"
            assertFailsWith<Exception> { sb.join("127.0.0.1", sa.status.value.tcpPort, wrong) }
            assertNull(b.vault)
            val sb2 = sb
            val v = sb2.join("127.0.0.1", sa.status.value.tcpPort, code)
            assertEquals(a.vault!!.key, v.key)
            assertNotNull(b.get("p9"), "nach dem Beitritt sofort synchronisiert")
        } finally { sa.stop(); sb.stop() }
    }

    @Test fun autoDiscoveryInLan(): Unit = runBlocking {
        val v = Store.newVault()
        val a = store().apply { setVault(v) }
        val b = store().apply { setVault(v) }
        val c = store().apply { setVault(Store.newVault()) }
        val sa = SyncService(a, scope, "Test"); val sb = SyncService(b, scope, "Test"); val sc = SyncService(c, scope, "Test")
        sa.start(); sb.start(); sc.start()
        try {
            a.save(Item("auto1", Kind.PAGE, title = "Automatisch"))
            sa.localChanged()
            assertTrue(waitFor(15000) { b.get("auto1") != null }, "B findet A per Broadcast und gleicht ab")
            assertTrue(sb.status.value.online.containsKey(a.device.id))
            assertTrue(sc.status.value.online.isEmpty(), "fremder Tresor sieht niemanden")
            assertNull(c.get("auto1"))
        } finally { sa.stop(); sb.stop(); sc.stop() }
    }
}
