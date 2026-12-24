# PocketNote auf dem iPhone / iPad

Der App-Code ist zu ~95 % derselbe wie auf Android und PC (Kotlin Multiplatform + Compose).
Fürs iPhone gibt es eigene Umsetzungen für Netzwerk (POSIX-Sockets), Dateien, Kamera (QR-Code),
Fotoauswahl, Dateiauswahl/Export und Verschlüsselung (reines Kotlin, Zufall von `SecRandomCopyBytes`,
bitgenau gegen BouncyCastle getestet).

## Was du brauchst

- Einen **Mac** mit **Xcode** (15 oder neuer) – iPhone-Apps lassen sich nur auf macOS bauen.
- Eine **Apple-ID**. Zum Testen auf dem eigenen iPhone reicht die kostenlose (App läuft 7 Tage, dann neu installieren).
  Für TestFlight / App Store: **Apple Developer Program** (99 $/Jahr).
- JDK 17 (z. B. `brew install openjdk@17`) und **XcodeGen** (`brew install xcodegen`).

## Bauen

```sh
git clone https://github.com/Krypt0pr0xy/PocketNote.git
cd PocketNote/iosApp
xcodegen                    # erzeugt PocketNote.xcodeproj aus project.yml
open PocketNote.xcodeproj
```

In Xcode: Ziel **PocketNote** → *Signing & Capabilities* → dein Team wählen → iPhone anschliessen → ▶︎.
Beim ersten Build baut Xcode automatisch das Kotlin-Framework (`./gradlew :shared:embedAndSignAppleFrameworkForXcode`,
dauert einige Minuten).

Nur prüfen, ob der Kotlin-Code fürs iPhone kompiliert (geht auch unter Linux):

```sh
./gradlew :shared:compileKotlinIosArm64 :shared:compileKotlinIosSimulatorArm64
```

## Sync auf dem iPhone

- Beim ersten Start fragt iOS nach **Zugriff auf das lokale Netzwerk** → erlauben, sonst findet die App keine Geräte.
- **Koppeln:** am PC *Sync → Kopplungscode anzeigen*, am iPhone *QR-Code scannen*.
- Apple erlaubt den **Empfang von Broadcasts** nur mit dem Recht `com.apple.developer.networking.multicast`
  (bei Apple beantragen, dann in `iosApp/iosApp/PocketNote.entitlements` einkommentieren).
  Ohne dieses Recht funktioniert der Sync trotzdem: alle PocketNote-Geräte schicken ihre (verschlüsselten)
  Ankündigungen zusätzlich direkt an bereits bekannte Geräte, und unter *Sync → Gerät per Adresse* kann man
  die Adresse des PCs fest eintragen.
- Sync läuft nur, solange die App im Vordergrund ist (wie auf Android).

## Dateien

Die Notizen liegen als Markdown in der **Dateien-App → Auf meinem iPhone → PocketNote → Notizen**
(mit Obsidian & Co. kompatibel). Gerät, Tresorschlüssel und Einstellungen liegen im privaten App-Bereich.

## Updates

Auf dem iPhone gibt es keine Selbst-Updates (verbietet Apple): neue Versionen kommen über Xcode, TestFlight oder den App Store.
