#!/usr/bin/env bash
# Baut Android-APK und PC-Versionen (Windows, Linux: .deb, Arch, tar.gz) und legt sie auf den Branch "apk"
# (ein einziger Commit, wird jedes Mal ersetzt). Download am Handy:
#   https://github.com/Krypt0pr0xy/PocketNote/raw/apk/PocketNote.apk
# version.json dort liest die Update-Funktion beider Apps.
set -euo pipefail
cd "$(dirname "$0")/.."
REPO=https://github.com/Krypt0pr0xy/PocketNote/raw/apk
BUILD_ID=$(date +%s)
./gradlew -q :app:assembleRelease :desktop:jarLinux :desktop:jarWindows -PbuildId="$BUILD_ID"
APK=app/build/outputs/apk/release/app-release.apk
VER=$(grep -oP '^pnVersionName=\K.+' gradle.properties)
CODE=$(grep -oP '^pnVersionCode=\K[0-9]+' gradle.properties)
REV=$(git rev-parse --short HEAD)

# Schlanke Java-Laufzeiten per jlink (Windows aus den jmods des Temurin-JDK, gleiche Version wie hier)
JDK_CACHE="$HOME/.cache/pocketnote-jdk"
HOST_VER=$(java -version 2>&1 | grep -oP 'version "\K[^"]+')
WIN_JDK=$(ls -d "$JDK_CACHE"/jdk-"$HOST_VER"* 2>/dev/null | head -1 || true)
if [ -z "$WIN_JDK" ]; then
  # jlink braucht jmods derselben Version wie das lokale JDK
  mkdir -p "$JDK_CACHE"
  curl -sfL -o "$JDK_CACHE/w.zip" "https://api.adoptium.net/v3/binary/latest/21/ga/windows/x64/jdk/hotspot/normal/eclipse"
  (cd "$JDK_CACHE" && unzip -q -o w.zip && rm w.zip)
  WIN_JDK=$(ls -d "$JDK_CACHE"/jdk-"$HOST_VER"* 2>/dev/null | head -1 || true)
  [ -n "$WIN_JDK" ] || { echo "Windows-JDK passt nicht zu Java $HOST_VER"; exit 1; }
fi
MODS=java.base,java.desktop,java.logging,java.naming,java.sql,java.management,jdk.unsupported,jdk.crypto.ec,jdk.zipfs,jdk.accessibility,java.net.http,jdk.localedata
JL="--add-modules $MODS --include-locales=de,en --strip-debug --no-header-files --no-man-pages --compress=zip-9"

TMP=$(mktemp -d); trap 'rm -rf "$TMP"' EXIT
OUT="$TMP/apk"; mkdir -p "$OUT"
cp "$APK" "$OUT/PocketNote.apk"
cp desktop/build/dist/PocketNote-linux.jar desktop/build/dist/PocketNote-windows.jar "$OUT/"

for os in windows linux; do
  P="$TMP/pkg-$os/PocketNote"; mkdir -p "$P/lib"
  if [ $os = windows ]; then jlink --module-path "$WIN_JDK/jmods" $JL --output "$P/runtime"; cp packaging/pocketnote.ico "$P/"
  else jlink $JL --output "$P/runtime"; cp packaging/PocketNote.sh packaging/install.sh "$P/"; fi
  cp desktop/build/dist/PocketNote-$os.jar "$P/lib/PocketNote.jar"
  [ $os = linux ] && cp packaging/LIESMICH.txt "$P/"
  cp docs/icon.png "$P/pocketnote.png"
done

# Windows: Setup.exe (NSIS, pro Benutzer, Startmenü + Desktop, Deinstallation in den Windows-Einstellungen)
makensis -V2 -DVERSION="$VER" -DSRC="$TMP/pkg-windows/PocketNote" -DOUT="$OUT/PocketNote-Setup.exe" packaging/windows/installer.nsi

# Linux: .deb (Debian/Ubuntu/Mint) + portables tar.gz
D="$TMP/deb"; mkdir -p "$D/DEBIAN" "$D/opt/pocketnote" "$D/usr/bin" "$D/usr/share/applications" "$D/usr/share/icons/hicolor/256x256/apps"
cp -r "$TMP/pkg-linux/PocketNote/runtime" "$TMP/pkg-linux/PocketNote/lib" "$D/opt/pocketnote/"
cp docs/icon.png "$D/usr/share/icons/hicolor/256x256/apps/pocketnote.png"
printf '#!/bin/sh\nexec /opt/pocketnote/runtime/bin/java -jar /opt/pocketnote/lib/PocketNote.jar "$@"\n' > "$D/usr/bin/pocketnote"; chmod 755 "$D/usr/bin/pocketnote"
printf '[Desktop Entry]\nType=Application\nName=PocketNote\nComment=Notizen, lokal und ohne Server\nExec=pocketnote\nIcon=pocketnote\nCategories=Office;Utility;\nTerminal=false\nStartupWMClass=app-pocketnote-desktop-MainKt\n' > "$D/usr/share/applications/pocketnote.desktop"
printf 'Package: pocketnote\nVersion: %s\nArchitecture: amd64\nMaintainer: PocketNote <apk@localhost>\nSection: editors\nPriority: optional\nDescription: Dezentrale Notiz-App\n Notizen wie OneNote/Obsidian, lokal als Markdown, Sync im lokalen Netz ohne Server.\n' "$VER" > "$D/DEBIAN/control"
dpkg-deb --root-owner-group -Zxz --build "$D" "$OUT/PocketNote.deb" >/dev/null
(cd "$TMP/pkg-linux" && tar -czf "$OUT/PocketNote-Linux.tar.gz" PocketNote)

# Linux: Arch-Paket (.pkg.tar.zst für "sudo pacman -U"), gleicher Inhalt wie das .deb
A="$TMP/arch"; mkdir -p "$A"; cp -r "$D/opt" "$D/usr" "$A/"
SIZE=$(du -sb "$A" | cut -f1)
cat > "$A/.PKGINFO" <<EOP
pkgname = pocketnote
pkgbase = pocketnote
pkgver = $VER-1
pkgdesc = Dezentrale Notiz-App: Notizen lokal als Markdown, Sync im lokalen Netz ohne Server
url = https://github.com/Krypt0pr0xy/PocketNote
builddate = $BUILD_ID
packager = PocketNote <apk@localhost>
size = $SIZE
arch = x86_64
license = custom
depend = libxtst
depend = libxrender
depend = libxi
depend = fontconfig
depend = hicolor-icon-theme
EOP
OWN="--uid 0 --gid 0 --uname root --gname root"
(cd "$A" && LANG=C bsdtar $OWN -czf .MTREE --format=mtree --options='!all,use-set,type,uid,gid,mode,time,size,md5,sha256,link' .PKGINFO opt usr \
  && LANG=C bsdtar $OWN --zstd -cf "$OUT/PocketNote.pkg.tar.zst" .PKGINFO .MTREE opt usr)

sha() { sha256sum "$1" | cut -d' ' -f1; }
cat > "$OUT/version.json" <<EOJ
{"versionCode":$CODE,"buildId":$BUILD_ID,"versionName":"$VER","commit":"$REV","sha256":"$(sha "$OUT/PocketNote.apk")","url":"$REPO/PocketNote.apk",
 "desktop":{"windows":{"url":"$REPO/PocketNote-windows.jar","sha256":"$(sha "$OUT/PocketNote-windows.jar")"},
            "linux":{"url":"$REPO/PocketNote-linux.jar","sha256":"$(sha "$OUT/PocketNote-linux.jar")"}}}
EOJ
# Ed25519-Signatur (Apps installieren nur signierte Updates)
SIGKEY=keystore/update-ed25519.pem
[ -f "$SIGKEY" ] || { echo "Signaturschlüssel $SIGKEY fehlt" >&2; exit 1; }
openssl pkeyutl -sign -inkey "$SIGKEY" -rawin -in "$OUT/version.json" | base64 -w0 > "$OUT/version.sig"
openssl pkeyutl -verify -pubin -inkey <(openssl pkey -in "$SIGKEY" -pubout) -rawin -in "$OUT/version.json" -sigfile <(base64 -d "$OUT/version.sig") >/dev/null
printf 'PocketNote %s (Commit %s)\n\n- Android: %s/PocketNote.apk\n- Windows: %s/PocketNote-Setup.exe\n- Linux (Debian/Ubuntu): %s/PocketNote.deb\n- Linux (Arch/Manjaro): %s/PocketNote.pkg.tar.zst\n- Linux (andere): %s/PocketNote-Linux.tar.gz\n' "$VER" "$REV" "$REPO" "$REPO" "$REPO" "$REPO" "$REPO" > "$OUT/README.md"
ls -la "$OUT"
git -C "$OUT" init -q -b apk
git -C "$OUT" add -A
git -C "$OUT" -c user.name="PocketNote" -c user.email="apk@localhost" commit -qm "Release $VER ($REV)"
git fetch -q "$OUT" apk
git push -qf origin FETCH_HEAD:refs/heads/apk
echo "$REPO/PocketNote.apk"
