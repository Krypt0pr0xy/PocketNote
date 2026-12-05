#!/bin/sh
# PocketNote starten (eigene Java-Laufzeit im Ordner runtime, keine Installation nötig)
D="$(cd "$(dirname "$0")" && pwd)"
exec "$D/runtime/bin/java" -jar "$D/lib/PocketNote.jar" "$@"
