@echo off
rem PocketNote starten (eigene Java-Laufzeit im Ordner runtime, keine Installation noetig)
start "" "%~dp0runtime\bin\javaw.exe" -jar "%~dp0lib\PocketNote.jar" %*
