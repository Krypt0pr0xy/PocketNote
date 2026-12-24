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
  <a href="https://github.com/Krypt0pr0xy/PocketNote/raw/apk/PocketNote-Setup.exe"><img src="https://img.shields.io/badge/Windows-Setup-0078D4?style=for-the-badge&logo=windows&logoColor=white" alt="Windows"></a>
  <a href="https://github.com/Krypt0pr0xy/PocketNote/raw/apk/PocketNote.deb"><img src="https://img.shields.io/badge/Linux-.deb-FCC624?style=for-the-badge&logo=linux&logoColor=black" alt="Linux"></a>
  <a href="https://github.com/Krypt0pr0xy/PocketNote/raw/apk/PocketNote.pkg.tar.zst"><img src="https://img.shields.io/badge/Arch-pkg-1793D1?style=for-the-badge&logo=archlinux&logoColor=white" alt="Arch Linux"></a>
  <img src="https://img.shields.io/badge/Kotlin-Compose%20Multiplatform-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white" alt="Kotlin">
</p>

<p align="center"><img src="docs/pc.png" alt="PocketNote auf dem PC"></p>
<p align="center"><img src="docs/screens.png" alt="PocketNote auf dem Handy"></p>

## Funktionen

| | |
|---|---|
| 📓 **Notizbücher, Seiten, Unterseiten** | Aufbau wie OneNote, auf dem PC drei Spalten nebeneinander |
| 🔗 **Verlinkte Notizen** | `[[Seitenname]]` wie in Obsidian, Rückverweise unten auf jeder Seite, fehlende Seiten werden per Klick angelegt |
| ✍️ **Editor** | Formatierung sofort sichtbar, Leiste mit Fett/Kursiv/Listen/Aufgaben/Links, Listen laufen bei Enter weiter, Rückgängig, Tastenkürzel (Strg+B/I/K/Z/1/2/3/L), Vorschläge beim Tippen von `[[` |
| 📁 **Lesbar gespeichert** | Jede Seite ist eine normale Markdown-Datei, ein Ordner pro Notizbuch. Mit Obsidian oder einem Texteditor bearbeitbar, Änderungen werden übernommen |
| 🔎 **Suche & #Schlagwörter** | Volltextsuche über alle Notizbücher |
| 🔄 **Sync im lokalen Netz** | WLAN/LAN, ohne Server und ohne Internet. Geräte finden sich automatisch |
| 🔐 **Nur deine Geräte** | Gekoppelt per 8-stelligem Code. Geräte anderer Personen im gleichen Netz bekommen nichts |
| ⚔️ **Konfliktsicher** | Gleichzeitige Änderungen auf zwei Geräten: beide Fassungen bleiben erhalten |
| 🖼️ **Bilder** | Über die Leiste, aus der Galerie oder per Strg+V einfügen; liegen als Dateien in `Anhänge/` (Obsidian-kompatibel `![[bild.png]]`), werden synchronisiert und im PDF mitexportiert |
| 📤 **Export / Import** | Seite oder Notizbuch als PDF oder Markdown; Markdown-Dateien oder ganze Ordner (Obsidian) importieren |
| 📷 **Koppeln per QR-Code** | PC zeigt QR-Code, Handy scannt ihn mit der Kamera |
| 🎨 **4 Designs** | Kontrast, Feuilleton, Magazin, Terminal, jeweils hell und dunkel, wie in allen Pocket-Apps |
| ⬆️ **Automatische Updates** | PC: lädt neue Versionen im Hintergrund, Neustart mit einem Klick. Android: Hinweis beim Start |
| 🖥️ **Einfache Installation** | Windows: Setup.exe (ohne Adminrechte, Startmenü + Desktop). Linux: .deb (Debian/Ubuntu/Mint), .pkg.tar.zst (Arch/Manjaro) oder portables Archiv. Java ist eingebaut |
| 🍏 **iPhone/iPad (vorbereitet)** | Gleicher Code wie Android/PC; bauen auf einem Mac mit Xcode, siehe [docs/IOS.md](docs/IOS.md) |

## Installation unter Linux

- **Debian/Ubuntu/Mint:** `sudo apt install ./PocketNote.deb`
- **Arch/Manjaro/EndeavourOS:** `sudo pacman -U PocketNote.pkg.tar.zst` (oder selbst bauen: `packaging/arch/PKGBUILD` mit `makepkg -si`)
- **Andere:** `PocketNote-Linux.tar.gz` entpacken und `PocketNote/bin/PocketNote` starten

## Geräte verbinden

1. Erstes Gerät: **Sync → Kopplungscode anzeigen** (QR-Code + 8-stelliger Code)
2. Neues Gerät (gleiches Netzwerk): **QR-Code scannen** (Handy) oder Gerät wählen und Code eingeben
3. Fertig. Ab jetzt gleichen sich die Geräte automatisch ab, sobald sie im gleichen Netz sind.

Finden sich die Geräte nicht (Gäste-WLAN, getrennte Subnetze): unter *Feste Adressen* die IP des anderen Geräts eintragen.

## Sicherheit

- **Tresor**: Jede Person hat einen geheimen 256-Bit-Schlüssel. Alle eigenen Geräte kennen ihn, sonst niemand.
- **Erkennen**: Geräte kündigen sich per UDP-Broadcast an (ähnlich den *Announces* in Reticulum). Die Ankündigung ist mit einem Schlüssel aus dem Tresor AES-GCM-verschlüsselt; Fremde sehen nur Zufallsbytes.
- **Verbinden** (post-quanten-sicher, hybrid): Pro Verbindung frische X25519- und ML-KEM-768-Schlüssel; Sitzungsschlüssel = HKDF(Tresorschlüssel ‖ X25519 ‖ ML-KEM). Beide Seiten beweisen per HMAC, dass sie den Tresorschlüssel kennen, sonst bricht die Verbindung ab. Danach AES-256-GCM. Forward Secrecy.
- **Koppeln**: SRP-6a mit 8-stelligem Code (wird nie übertragen) + ML-KEM-768; per QR-Code zusätzlich ein 256-Bit-Geheimnis. Insgesamt max. 3 Versuche, 5 Minuten gültig.
- **Netz**: nur lokale Netze, Verbindungslimits, Sperre nach Fehlversuchen. **Updates** sind Ed25519-signiert. Details und Audit: [docs/SECURITY.md](docs/SECURITY.md).
- **Abgleich**: Versionsvektoren pro Notiz. Gelöschte Notizen werden als Grabstein verteilt.

> Warum nicht direkt Reticulum (RNS)? Für Kotlin gibt es keine ausgereifte RNS-Implementierung, und im lokalen Netz braucht es kein Mesh-Routing. Das Protokoll ist aber nach demselben Muster gebaut (Announce + verschlüsselte Links mit X25519/HKDF/AES) und kann später um eine RNS-Schnittstelle ergänzt werden.

## Daten

| | |
|---|---|
| | Notizen (Markdown) | Einstellungen, Tresorschlüssel |
|---|---|---|
| Android | `Android/data/app.pocketnote/files/Notizen` | App-Speicher |
| Windows | `Dokumente\PocketNote` | `%APPDATA%\PocketNote` |
| Linux | `~/Documents/PocketNote` | `~/.local/share/PocketNote` |

```
PocketNote/
  Projekte/                  Notizbuch = Ordner
    Gartenhaus.md            Seite (kurzer Kopf mit id/Version, darunter normales Markdown)
    Gartenhaus/              Unterseiten
      Materialliste.md
```

## Entwicklung

```
./gradlew :desktop:run              # PC-App starten
./gradlew :shared:desktopTest       # Sync-/Krypto-Tests
./gradlew :desktop:test             # Screenshots nach desktop/build/screens
scripts/publish.sh                  # APK + Windows/Linux bauen und auf Branch apk legen
```

Aufbau: `shared/src/jvmShared` enthält fast alles (Modell, Speicher, Sync, Krypto, Oberfläche in Compose Multiplatform), `app` ist die Android-Hülle, `desktop` die PC-Hülle.
