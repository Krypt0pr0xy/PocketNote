<p align="center">
  <img src="docs/icon.png" width="96" alt="PocketNote-Icon">
</p>

<h1 align="center">PocketNote</h1>

<p align="center">
  <b>Notizen wie OneNote/Obsidian, aber dezentral.</b><br>
  Kein Server, kein Konto: Die Notizen liegen nur auf deinen Geräten und gleichen sich im lokalen Netz verschlüsselt ab.
</p>

<p align="center">
  <a href="https://github.com/Krypt0pr0xy/PocketNote/raw/apk/PocketNote.apk"><img src="https://img.shields.io/badge/Android-APK-2EA66F?style=for-the-badge&logo=android&logoColor=white" alt="APK"></a>
  <a href="https://github.com/Krypt0pr0xy/PocketNote/raw/apk/PocketNote-Windows.zip"><img src="https://img.shields.io/badge/Windows-ZIP-0078D4?style=for-the-badge&logo=windows&logoColor=white" alt="Windows"></a>
  <a href="https://github.com/Krypt0pr0xy/PocketNote/raw/apk/PocketNote-Linux.tar.gz"><img src="https://img.shields.io/badge/Linux-tar.gz-FCC624?style=for-the-badge&logo=linux&logoColor=black" alt="Linux"></a>
  <img src="https://img.shields.io/badge/Kotlin-Compose%20Multiplatform-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white" alt="Kotlin">
</p>

<p align="center"><img src="docs/pc.png" alt="PocketNote auf dem PC"></p>
<p align="center"><img src="docs/screens.png" alt="PocketNote auf dem Handy"></p>

## Funktionen

| | |
|---|---|
| 📓 **Notizbücher, Seiten, Unterseiten** | Aufbau wie OneNote, auf dem PC drei Spalten nebeneinander |
| 🔗 **Verlinkte Notizen** | `[[Seitenname]]` wie in Obsidian, Rückverweise unten auf jeder Seite, fehlende Seiten werden per Klick angelegt |
| ✍️ **Markdown** | Überschriften, fett/kursiv, Listen, Aufgaben zum Abhaken, Zitate, Code. Lesen oder Bearbeiten mit einem Tipp |
| 🔎 **Suche & #Schlagwörter** | Volltextsuche über alle Notizbücher |
| 🔄 **Sync im lokalen Netz** | WLAN/LAN, ohne Server und ohne Internet. Geräte finden sich automatisch |
| 🔐 **Nur deine Geräte** | Gekoppelt per 8-stelligem Code. Geräte anderer Personen im gleichen Netz bekommen nichts |
| ⚔️ **Konfliktsicher** | Gleichzeitige Änderungen auf zwei Geräten: beide Fassungen bleiben erhalten |
| 📤 **Markdown-Export** | Ein Ordner pro Notizbuch, z. B. für Obsidian |
| 🎨 **4 Designs** | Kontrast, Feuilleton, Magazin, Terminal, jeweils hell und dunkel, wie in allen Pocket-Apps |
| ⬆️ **Update in der App** | Android und PC: *Einstellungen → Nach Updates suchen* |

## Geräte verbinden

1. Erstes Gerät: **Sync → Kopplungscode anzeigen**
2. Neues Gerät (gleiches Netzwerk): **Sync → Mit meinem Tresor verbinden**, Gerät wählen, Code eingeben
3. Fertig. Ab jetzt gleichen sich die Geräte automatisch ab, sobald sie im gleichen Netz sind.

Finden sich die Geräte nicht (Gäste-WLAN, getrennte Subnetze): unter *Feste Adressen* die IP des anderen Geräts eintragen.

## Sicherheit

- **Tresor**: Jede Person hat einen geheimen 256-Bit-Schlüssel. Alle eigenen Geräte kennen ihn, sonst niemand.
- **Erkennen**: Geräte kündigen sich per UDP-Broadcast an (ähnlich den *Announces* in Reticulum). Die Ankündigung trägt einen HMAC aus dem Tresorschlüssel; nur eigene Geräte können sie prüfen.
- **Verbinden**: Pro Verbindung frische X25519-Schlüssel; Sitzungsschlüssel = HKDF(X25519-Geheimnis, Tresorschlüssel). Beide Seiten beweisen per HMAC, dass sie den Tresorschlüssel kennen, sonst bricht die Verbindung ab, bevor Daten fliessen. Danach AES-256-GCM. Forward Secrecy.
- **Koppeln**: Der 8-stellige Code wird nie übertragen: SRP-6a (Passwort-Schlüsselaustausch, RFC 5054). Mithören hilft nicht, ein Angreifer hat einen Versuch pro Verbindung, nach 3 Fehlversuchen ist der Code ungültig, nach 5 Minuten läuft er ab.
- **Abgleich**: Versionsvektoren pro Notiz. Gelöschte Notizen werden als Grabstein verteilt.

> Warum nicht direkt Reticulum (RNS)? Für Kotlin gibt es keine ausgereifte RNS-Implementierung, und im lokalen Netz braucht es kein Mesh-Routing. Das Protokoll ist aber nach demselben Muster gebaut (Announce + verschlüsselte Links mit X25519/HKDF/AES) und kann später um eine RNS-Schnittstelle ergänzt werden.

## Daten

| | |
|---|---|
| Android | App-Speicher (nicht in Android-Backups) |
| Windows | `%APPDATA%\PocketNote` |
| Linux | `~/.local/share/PocketNote` |

Eine JSON-Datei pro Seite in `items/`, dazu `vault.json` (Tresorschlüssel, geheim halten).

## Entwicklung

```
./gradlew :desktop:run              # PC-App starten
./gradlew :shared:desktopTest       # Sync-/Krypto-Tests
./gradlew :desktop:test             # Screenshots nach desktop/build/screens
scripts/publish.sh                  # APK + Windows/Linux bauen und auf Branch apk legen
```

Aufbau: `shared/src/jvmShared` enthält fast alles (Modell, Speicher, Sync, Krypto, Oberfläche in Compose Multiplatform), `app` ist die Android-Hülle, `desktop` die PC-Hülle.
