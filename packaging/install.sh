#!/bin/sh
# Fügt PocketNote ins Startmenü ein (nur für den aktuellen Benutzer).
D="$(cd "$(dirname "$0")" && pwd)"
mkdir -p "$HOME/.local/share/applications"
cat > "$HOME/.local/share/applications/pocketnote.desktop" <<EOD
[Desktop Entry]
Type=Application
Name=PocketNote
Comment=Notizen, lokal und ohne Server
Exec="$D/PocketNote.sh"
Icon=$D/pocketnote.png
Categories=Office;Utility;
Terminal=false
EOD
echo "PocketNote ist jetzt im Startmenü."
