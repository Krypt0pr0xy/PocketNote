; PocketNote – Windows-Installer (pro Benutzer, keine Administratorrechte nötig)
; Wird von scripts/publish.sh mit makensis gebaut: -DVERSION=… -DSRC=<Ordner> -DOUT=<Setup.exe>
Unicode true
SetCompressor /SOLID lzma
!include "MUI2.nsh"

Name "PocketNote"
OutFile "${OUT}"
InstallDir "$LOCALAPPDATA\Programs\PocketNote"
RequestExecutionLevel user
BrandingText "PocketNote ${VERSION}"
VIProductVersion "${VERSION}.0"
VIAddVersionKey "ProductName" "PocketNote"
VIAddVersionKey "FileVersion" "${VERSION}"
VIAddVersionKey "FileDescription" "PocketNote Installer"
VIAddVersionKey "LegalCopyright" "PocketNote"

!define MUI_ICON "${SRC}\pocketnote.ico"
!define MUI_UNICON "${SRC}\pocketnote.ico"
!define MUI_ABORTWARNING
!define MUI_FINISHPAGE_RUN
!define MUI_FINISHPAGE_RUN_FUNCTION StartApp
!define MUI_FINISHPAGE_RUN_TEXT "PocketNote jetzt starten"
!insertmacro MUI_PAGE_WELCOME
!insertmacro MUI_PAGE_INSTFILES
!insertmacro MUI_PAGE_FINISH
!insertmacro MUI_UNPAGE_CONFIRM
!insertmacro MUI_UNPAGE_INSTFILES
!insertmacro MUI_LANGUAGE "German"

Function StartApp
  ExecShell "" "$SMPROGRAMS\PocketNote.lnk"
FunctionEnd

!define UNINST "Software\Microsoft\Windows\CurrentVersion\Uninstall\PocketNote"

Section "PocketNote"
  ; laufende Instanz beenden (sonst ist die JAR gesperrt)
  nsExec::Exec 'taskkill /F /IM javaw.exe /FI "WINDOWTITLE eq PocketNote"'
  SetOutPath "$INSTDIR"
  RMDir /r "$INSTDIR\runtime"
  RMDir /r "$INSTDIR\lib"
  File /r "${SRC}\*"
  WriteUninstaller "$INSTDIR\Deinstallieren.exe"
  CreateShortCut "$SMPROGRAMS\PocketNote.lnk" "$INSTDIR\runtime\bin\javaw.exe" '-jar "$INSTDIR\lib\PocketNote.jar"' "$INSTDIR\pocketnote.ico" 0
  CreateShortCut "$DESKTOP\PocketNote.lnk" "$INSTDIR\runtime\bin\javaw.exe" '-jar "$INSTDIR\lib\PocketNote.jar"' "$INSTDIR\pocketnote.ico" 0
  WriteRegStr HKCU "${UNINST}" "DisplayName" "PocketNote"
  WriteRegStr HKCU "${UNINST}" "DisplayVersion" "${VERSION}"
  WriteRegStr HKCU "${UNINST}" "Publisher" "PocketNote"
  WriteRegStr HKCU "${UNINST}" "DisplayIcon" "$INSTDIR\pocketnote.ico"
  WriteRegStr HKCU "${UNINST}" "InstallLocation" "$INSTDIR"
  WriteRegStr HKCU "${UNINST}" "UninstallString" '"$INSTDIR\Deinstallieren.exe"'
  WriteRegDWORD HKCU "${UNINST}" "NoModify" 1
  WriteRegDWORD HKCU "${UNINST}" "NoRepair" 1
SectionEnd

Section "Uninstall"
  Delete "$SMPROGRAMS\PocketNote.lnk"
  Delete "$DESKTOP\PocketNote.lnk"
  RMDir /r "$INSTDIR"
  DeleteRegKey HKCU "${UNINST}"
  ; Notizen (Dokumente\PocketNote) und Einstellungen (%APPDATA%\PocketNote) bleiben erhalten
SectionEnd
