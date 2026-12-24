package app.pocketnote.ui

import app.pocketnote.platform.nowMs
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.pocketnote.AppState
import app.pocketnote.LocalSnackbar
import app.pocketnote.crypto.Crypto
import app.pocketnote.sync.Discovery
import app.pocketnote.sync.PairOffer
import app.pocketnote.sync.SyncService
import app.pocketnote.rememberQrScanner
import app.pocketnote.ui.icons.QrCode2
import app.pocketnote.ui.icons.QrCodeScanner
import androidx.compose.foundation.layout.size
import kotlinx.coroutines.delay
import app.pocketnote.platform.unb64

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SyncScreen(a: AppState, bottomBar: @Composable () -> Unit) {
    val st by a.sync.status.collectAsState()
    val cs = MaterialTheme.colorScheme
    var now by remember { mutableLongStateOf(nowMs()) }
    LaunchedEffect(Unit) { while (true) { delay(1000); now = nowMs() } }
    var joinOffer by remember { mutableStateOf<PairOffer?>(null) }
    var joinManual by remember { mutableStateOf(false) }
    var showKey by remember { mutableStateOf(false) }
    var rotate by remember { mutableStateOf(false) }
    var enterKey by remember { mutableStateOf(false) }
    var renameVault by remember { mutableStateOf(false) }

    Scaffold(
        snackbarHost = { SnackbarHost(LocalSnackbar.current) },
        topBar = {
            TopAppBar(colors = appBarColors(), title = { Text("Sync", maxLines = 1) }, actions = {
                if (a.settings.syncEnabled) IconButton(onClick = { a.sync.syncNow(); a.message = "Abgleich gestartet" }) { Icon(Icons.Filled.Refresh, "Jetzt abgleichen") }
            })
        },
        bottomBar = bottomBar,
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            Column(
                Modifier.widthIn(max = 760.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // ---- Status ----
                Card(colors = CardDefaults.cardColors(containerColor = cs.surfaceContainer), border = cardBorder(), shape = MaterialTheme.shapes.medium) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Lock, null, tint = cs.primary)
                            Spacer(Modifier.width(8.dp))
                            Text(a.vault?.name ?: "Kein Tresor", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f).clickable { renameVault = true })
                        }
                        val online = st.online.size
                        Text(
                            when {
                                !a.settings.syncEnabled -> "Sync ist ausgeschaltet"
                                !st.running -> "Sync startet …"
                                st.syncing.isNotEmpty() -> "Gleiche ab …"
                                online == 0 -> "Kein anderes eigenes Gerät im Netzwerk gefunden"
                                else -> "$online eigene${if (online == 1) "s Gerät" else " Geräte"} online"
                            },
                            style = MaterialTheme.typography.bodyLarge,
                        )
                        if (st.lastSyncAt > 0) Hint("Letzter Abgleich ${fmtTime(st.lastSyncAt)}" + if (st.lastReceived > 0) " · ${st.lastReceived} Änderungen empfangen" else "")
                        st.lastError?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = cs.error) }
                        Hint("Dieses Gerät: ${a.device.name} · ${Discovery.localAddresses().joinToString(", ").ifEmpty { "kein Netzwerk" }}" + if (st.tcpPort > 0) " · Port ${st.tcpPort}" else "")
                    }
                }
                Toggle("Automatisch synchronisieren", "Im gleichen Netzwerk (WLAN/LAN), nur mit deinen eigenen Geräten", a.settings.syncEnabled) {
                    a.updateSettings(a.settings.copy(syncEnabled = it))
                }

                // ---- Koppeln ----
                Header("Neues Gerät koppeln", Modifier.padding(top = 8.dp))
                val code = st.pairingCode
                if (code != null) {
                    Card(colors = CardDefaults.cardColors(containerColor = cs.secondaryContainer), shape = MaterialTheme.shapes.medium) {
                        Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("Mit dem Handy scannen", style = MaterialTheme.typography.labelLarge)
                            QrCode(PairQr.encode(code, st.tcpPort, Discovery.localAddresses(), a.device.name, st.pairingSecret), 210.dp, Modifier.padding(vertical = 10.dp))
                            Text("oder Code eingeben", style = MaterialTheme.typography.labelLarge)
                            Text(code.chunked(4).joinToString(" "), fontSize = 40.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, letterSpacing = 4.sp, color = cs.primary)
                            val left = ((st.pairingExpires - now) / 1000).coerceAtLeast(0)
                            Hint("Auf dem neuen Gerät: Sync → Mit meinem Tresor verbinden · noch ${left / 60}:${(left % 60).toString().padStart(2, '0')}")
                            TextButton(onClick = { a.sync.stopPairing() }) { Text("Abbrechen") }
                        }
                    }
                } else {
                    Hint("Zeigt einen QR-Code und einen 8-stelligen Code. Das neue Gerät erhält damit deinen Tresorschlüssel (SRP-Verfahren: der Code selbst wird nie übertragen).")
                    Button(onClick = { if (!a.settings.syncEnabled) a.updateSettings(a.settings.copy(syncEnabled = true)); a.sync.startPairing() }) {
                        Icon(Icons.Rounded.QrCode2, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Kopplungscode anzeigen")
                    }
                }

                Header("Mit meinem Tresor verbinden", Modifier.padding(top = 8.dp))
                Hint("Auf einem neuen Gerät: verbindet es mit dem Tresor deines anderen Geräts. Notizen auf diesem Gerät bleiben erhalten und werden übernommen.")
                val scanner = rememberQrScanner()
                var qrBusy by remember { mutableStateOf(false) }
                if (scanner != null) Button(enabled = !qrBusy, onClick = {
                    scanner { txt ->
                        val info = PairQr.decode(txt)
                        if (info == null) a.message = "Kein PocketNote-Kopplungscode"
                        else { qrBusy = true; a.message = "Verbinde mit „${info.name}“ …"; a.joinQr(info) { e -> qrBusy = false; a.message = e ?: "Verbunden. Notizen werden abgeglichen." } }
                    }
                }) {
                    if (qrBusy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = cs.onPrimary) else Icon(Icons.Rounded.QrCodeScanner, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp)); Text("QR-Code scannen")
                }
                if (st.offers.isEmpty()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (st.running) { CircularProgressIndicator(Modifier.padding(end = 10.dp).width(18.dp), strokeWidth = 2.dp) }
                        Hint("Suche Geräte, die einen Kopplungscode anzeigen …")
                    }
                } else for (o in st.offers) {
                    OutlinedButton(onClick = { joinOffer = o }, modifier = Modifier.fillMaxWidth()) { Text("Mit „${o.name}“ verbinden (${o.host})") }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { joinManual = true }) { Text("Adresse eingeben …") }
                    TextButton(onClick = { enterKey = true }) { Text("Schlüssel eingeben …") }
                }

                // ---- Geräte ----
                Header("Meine Geräte", Modifier.padding(top = 8.dp))
                val peers = a.peers.values.sortedByDescending { it.lastSeen }
                if (peers.isEmpty()) Hint("Noch keine. Gekoppelte Geräte erscheinen hier, sobald sie im Netzwerk sind.")
                for (p in peers) {
                    val on = st.online.containsKey(p.id)
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Dot(if (on) androidx.compose.ui.graphics.Color(0xFF2EA66F) else cs.outline)
                        Column(Modifier.weight(1f).padding(start = 12.dp)) {
                            Text(p.name.ifEmpty { "Gerät ${p.id.take(6)}" } + if (p.platform.isNotEmpty()) " · ${p.platform}" else "", style = MaterialTheme.typography.bodyLarge)
                            Hint(
                                (if (p.id in st.syncing) "gleicht ab … · " else if (on) "online · " else "zuletzt gesehen ${fmtTime(p.lastSeen)} · ") +
                                    "Abgleich ${fmtTime(p.lastSync)}",
                            )
                        }
                        IconButton(onClick = { a.store.removePeer(p.id); a.refresh() }) { Icon(Icons.Filled.Delete, "Aus Liste entfernen") }
                    }
                }

                // ---- Manuelle Adressen ----
                Header("Feste Adressen", Modifier.padding(top = 8.dp))
                Hint("Nur nötig, wenn sich die Geräte nicht automatisch finden (z. B. Gäste-WLAN, verschiedene Subnetze). IP-Adresse des anderen Geräts, optional mit :Port.")
                for (m in a.settings.manualPeers) Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(m, fontFamily = FontFamily.Monospace, modifier = Modifier.weight(1f))
                    IconButton(onClick = { a.updateSettings(a.settings.copy(manualPeers = a.settings.manualPeers - m)) }) { Icon(Icons.Filled.Delete, "Entfernen") }
                }
                var addr by remember { mutableStateOf("") }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(addr, { addr = it.trim() }, Modifier.weight(1f), singleLine = true, placeholder = { Text("192.168.1.20") })
                    TextButton(enabled = addr.isNotEmpty(), onClick = {
                        a.updateSettings(a.settings.copy(manualPeers = (a.settings.manualPeers + addr).distinct())); addr = ""; a.sync.syncNow()
                    }) { Text("Hinzufügen") }
                }

                // ---- Schlüssel ----
                Header("Tresorschlüssel", Modifier.padding(top = 8.dp))
                Hint("Damit kann ein Gerät auch ohne Kopplungscode beitreten. Wie ein Passwort behandeln: Wer ihn kennt, kann deine Notizen synchronisieren.")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { showKey = true }) { Text("Schlüssel anzeigen") }
                    TextButton(onClick = { rotate = true }) { Text("Neuen Schlüssel erzeugen …", color = cs.error) }
                }

                Header("Sicherheit", Modifier.padding(top = 8.dp))
                Hint(
                    "• Kein Server: Notizen liegen nur auf deinen Geräten.\n" +
                        "• Geräte finden sich per verschlüsselter Ankündigung im lokalen Netz (ähnlich Reticulum). Fremde sehen nur Zufallsbytes.\n" +
                        "• Jede Verbindung: hybrider Schlüsseltausch X25519 + ML-KEM-768 (post-quanten-sicher) + Tresorschlüssel → HKDF → AES-256-GCM. Ein fremdes Gerät scheitert schon beim Handshake.\n" +
                        "• Kopplung: SRP-6a + ML-KEM-768, per QR-Code zusätzlich mit einem 256-Bit-Geheimnis. Max. 3 Versuche.\n" +
                        "• Nur lokale Netze, Verbindungslimits, Sperre nach Fehlversuchen; Updates sind signiert (Ed25519).\n" +
                        "• Gleichzeitige Änderungen auf zwei Geräten gehen nicht verloren: es entsteht eine Konfliktkopie.",
                    Modifier.padding(bottom = 24.dp),
                )
            }
        }
    }

    joinOffer?.let { o -> JoinDialog(a, o.name, o.host, o.port) { joinOffer = null } }
    if (joinManual) ManualJoinDialog(a) { joinManual = false }
    if (renameVault) TextDialog("Tresor umbenennen", a.vault?.name ?: "", onDismiss = { renameVault = false }) { a.renameVault(it) }
    if (rotate) AlertDialog(
        onDismissRequest = { rotate = false },
        title = { Text("Neuen Tresorschlüssel erzeugen?") },
        text = { Hint("Für den Fall, dass ein Gerät verloren ging oder der Schlüssel bekannt wurde: Alle anderen Geräte können danach nicht mehr synchronisieren. Deine eigenen Geräte koppelst du anschliessend neu. Notizen bleiben erhalten.") },
        confirmButton = { TextButton(onClick = { rotate = false; a.rotateVault() }) { Text("Erzeugen", color = cs.error) } },
        dismissButton = { TextButton(onClick = { rotate = false }) { Text("Abbrechen") } },
    )
    if (showKey) {
        val key = a.vault?.let { Crypto.recoveryCode(unb64(it.key)) } ?: ""
        AlertDialog(
            onDismissRequest = { showKey = false },
            title = { Text("Tresorschlüssel") },
            text = { Column { Hint("Geheim halten. Auf dem anderen Gerät unter Sync → Schlüssel eingeben."); Spacer(Modifier.width(8.dp)); SelectionContainer { Text(key, fontFamily = FontFamily.Monospace, fontSize = 16.sp, modifier = Modifier.padding(top = 10.dp)) } } },
            confirmButton = { TextButton(onClick = { showKey = false }) { Text("Schliessen") } },
        )
    }
    if (enterKey) {
        var k by remember { mutableStateOf("") }
        var err by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { enterKey = false },
            title = { Text("Tresorschlüssel eingeben") },
            text = {
                Column {
                    Hint("Dieses Gerät wechselt in den Tresor des Schlüssels. Lokale Notizen bleiben und werden übernommen.")
                    OutlinedTextField(k, { k = it; err = false }, Modifier.fillMaxWidth().padding(top = 8.dp), isError = err, supportingText = { if (err) Text("Schlüssel ungültig (Tippfehler?)") })
                }
            },
            confirmButton = { TextButton(onClick = { if (a.joinWithRecovery(k)) { enterKey = false; a.message = "Tresor übernommen" } else err = true }) { Text("Übernehmen") } },
            dismissButton = { TextButton(onClick = { enterKey = false }) { Text("Abbrechen") } },
        )
    }
}

@Composable
private fun JoinDialog(a: AppState, name: String, host: String, port: Int, onDismiss: () -> Unit) {
    var code by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text("Mit „$name“ verbinden") },
        text = {
            Column {
                Hint("Den 8-stelligen Code eingeben, den „$name“ anzeigt.")
                OutlinedTextField(
                    code, { code = it.filter { c -> c.isDigit() }.take(8); err = null }, Modifier.fillMaxWidth().padding(top = 8.dp),
                    singleLine = true, enabled = !busy, isError = err != null, supportingText = { err?.let { Text(it) } },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    textStyle = MaterialTheme.typography.headlineSmall.copy(fontFamily = FontFamily.Monospace, letterSpacing = 4.sp),
                )
                if (busy) Row(verticalAlignment = Alignment.CenterVertically) { CircularProgressIndicator(Modifier.width(18.dp), strokeWidth = 2.dp); Spacer(Modifier.width(8.dp)); Text("Verbinde …") }
            }
        },
        confirmButton = {
            TextButton(enabled = code.length == 8 && !busy, onClick = {
                busy = true
                a.join(host, port, code) { e -> busy = false; if (e == null) { onDismiss(); a.message = "Verbunden. Notizen werden abgeglichen." } else err = e }
            }) { Text("Verbinden") }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = onDismiss) { Text("Abbrechen") } },
    )
}

@Composable
private fun ManualJoinDialog(a: AppState, onDismiss: () -> Unit) {
    var host by remember { mutableStateOf("") }
    var go by remember { mutableStateOf<Pair<String, Int>?>(null) }
    go?.let { (h, p) -> JoinDialog(a, h, h, p, onDismiss); return }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Gerät per Adresse") },
        text = {
            Column {
                Hint("IP-Adresse des Geräts, das den Kopplungscode anzeigt (steht dort unter Sync).")
                OutlinedTextField(host, { host = it.trim() }, Modifier.fillMaxWidth().padding(top = 8.dp), singleLine = true, placeholder = { Text("192.168.1.20") })
            }
        },
        confirmButton = { TextButton(enabled = host.isNotEmpty(), onClick = { go = SyncService.splitHost(host) }) { Text("Weiter") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Abbrechen") } },
    )
}
