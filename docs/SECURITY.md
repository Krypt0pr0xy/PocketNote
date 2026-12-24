# PocketNote – Sicherheit

## Bedrohungsmodell
- **Angreifer im selben Netz** (WLAN, Hotel, Firma): kann mithören, Pakete fälschen/wiederholen, Verbindungen aufbauen.
- **Späterer Quantenrechner** ("jetzt mitschneiden, später entschlüsseln").
- **Manipuliertes Update** (GitHub-Konto, Netz).
- Nicht abgedeckt: ein entsperrtes eigenes Gerät mit Schadsoftware. Notizen liegen absichtlich **lesbar** (Markdown) auf dem Gerät – dafür sind Festplatten-/Geräteverschlüsselung des Betriebssystems zuständig.

## Bausteine
| Teil | Verfahren |
|---|---|
| Tresorschlüssel | 256 Bit zufällig, nur auf eigenen Geräten, Datei nur für den Benutzer lesbar (0600) |
| Ankündigung (UDP) | AES-256-GCM mit HKDF(Tresorschlüssel); Geräte-ID/Stand verschlüsselt; Zeit pro Gerät streng steigend (kein Replay) |
| Sync-Handshake (TCP) | X25519 + **ML-KEM-768** (FIPS 203) + Tresorschlüssel → HKDF-SHA256 (Salt = Protokoll-Hash) → gegenseitiger HMAC-Nachweis |
| Datenkanal | AES-256-GCM, getrennte Schlüssel je Richtung, Zähler-Nonces |
| Kopplung | SRP-6a (2048 Bit) mit 8-stelligem Code + **ML-KEM-768**; per QR zusätzlich 256-Bit-Geheimnis (geht nie übers Netz) |
| Updates | version.json mit **Ed25519** signiert, APK/JAR per SHA-256 daraus geprüft, nur HTTPS |

Post-Quanten: Die Sitzungsschlüssel hängen vom Tresorschlüssel (symmetrisch, 256 Bit) **und** vom ML-KEM-Geheimnis ab;
mitgeschnittene Kopplungen sind durch ML-KEM geschützt. X25519 bleibt als klassische Absicherung (hybrid).

## Netzwerk-Härtung
- Nur lokale/private Adressen (LAN, Link-Local, IPv6-ULA, 100.64/10 z. B. Tailscale) oder eingetragene feste Adressen.
- Höchstens 8 gleichzeitige Verbindungen, 2 pro Adresse; erste Nachricht max. 4 KB vor der Authentisierung.
- Fehlgeschlagener Handshake → Adresse 30 s gesperrt.
- Kopplung: eine gleichzeitig, insgesamt max. 3 Versuche, 5 Minuten gültig, nach Erfolg verbraucht.
- Empfangene Einträge werden geprüft (IDs, Grössen, Anzahl); Dateinamen werden bereinigt (kein Pfad-Ausbruch).
- Geräteadresse wird erst nach erfolgreichem, authentisiertem Abgleich gespeichert.

## Prüfung (Netzwerk-Audit, Version 0.3.0)
| Befund (0.2.0) | Risiko | Behoben |
|---|---|---|
| Kopplung: parallele Verbindungen umgingen das 3-Versuche-Limit | hoch | atomarer Zähler + nur eine Kopplung gleichzeitig |
| Unbegrenzte Verbindungs-Threads (DoS) | mittel | Limits + Sperre |
| Ankündigungen verrieten Geräte-ID im Klartext (Verfolgbarkeit) | mittel | verschlüsselt |
| Replay von Ankündigungen änderte gespeicherte Adresse | niedrig | Zeitprüfung, Adresse erst nach Abgleich |
| Verbindungen aus beliebigen Netzen angenommen | mittel | Adressfilter |
| Updates nur per SHA-256 aus unsignierter version.json | hoch | Ed25519-Signatur |
| SRP-Kopplung nicht post-quanten-sicher | mittel | hybrid mit ML-KEM-768 |
| Kein Widerruf bei Geräteverlust | mittel | „Neuen Schlüssel erzeugen" |
| vault.json mit Standardrechten | niedrig | 0600 |

Restrisiken: Ein Angreifer im Netz kann eine laufende Kopplung durch 3 Fehlversuche abbrechen (dann neu starten) und
Verbindungen stören (DoS). Der 8-stellige Code allein hat 1 : 33 Mio. Trefferchance bei 3 Versuchen; per QR-Code zusätzlich 256 Bit.

## iPhone

Auf Android und PC kommen die Verfahren aus BouncyCastle/JCA. Auf dem iPhone gibt es keine JVM: dort laufen
dieselben Verfahren (SHA-2, HMAC/HKDF, AES-256-GCM, X25519, ML-KEM-768, SRP-6a, Ed25519-Prüfung) als reiner
Kotlin-Code (`shared/src/commonMain/.../crypto/pure`), der in den Tests bitgenau gegen BouncyCastle geprüft wird
(auch geräteübergreifend: Handshake, Kopplung, ML-KEM in beide Richtungen). Zufall kommt von `SecRandomCopyBytes`.
Hinweis: Das reine AES nutzt eine Tabellen-S-Box und ist damit nicht gegen Cache-Timing-Angriffe gehärtet; für
eine App, die nur eigene Geräte im lokalen Netz bedient, ist das ein geringes Risiko.
