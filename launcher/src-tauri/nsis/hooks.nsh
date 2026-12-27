; The jar of the mod has its version in the name, so an update leaves the one of the last version next to the new one,
; and the uninstaller, which knows only its own files, would leave it on the disk for good.
; Only the launcher's own folder: the mods of the player are in the data folder and are not touched.
; The launcher is closed first: if the player cancels there, the installed mod is still in place.
!macro NSIS_HOOK_PREINSTALL
  !insertmacro CheckIfAppIsRunning "$INSTDIR\${MAINBINARYNAME}.exe" "${PRODUCTNAME}"
  Delete "$INSTDIR\phase-core-*.jar"
!macroend
!macro NSIS_HOOK_PREUNINSTALL
  !insertmacro CheckIfAppIsRunning "$INSTDIR\${MAINBINARYNAME}.exe" "${PRODUCTNAME}"
  Delete "$INSTDIR\phase-core-*.jar"
!macroend
