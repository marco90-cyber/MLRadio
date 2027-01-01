#!/bin/bash
# Installa l'app sull'emulatore, la prova come farebbe una persona e salva esiti e schermate.
set -u
P=com.marco.mlradio
gradle :app:installDebug :app:installDebugAndroidTest --stacktrace || exit 1
adb shell pm grant $P android.permission.POST_NOTIFICATIONS
adb shell pm grant $P android.permission.BLUETOOTH_CONNECT
adb logcat -c
adb shell am instrument -w -r $P.test/androidx.test.runner.AndroidJUnitRunner | tee instrument.txt
adb pull /sdcard/Android/data/$P/files/prova prova || true
adb logcat -d -s AndroidRuntime:E TestRunner:I > logcat.txt || true
echo "=== RAPPORTO"
cat prova/esito.txt 2>/dev/null
echo "--- ultime righe del registro dell'app"
tail -60 prova/registro.txt 2>/dev/null | cut -c1-220
echo "=== FINE RAPPORTO"
if grep -qE "FAILURES!!!|Process crashed|INSTRUMENTATION_FAILED|shortMsg" instrument.txt || ! grep -qE "^OK \([1-9][0-9]* tests?\)" instrument.txt; then
  grep -A25 "FATAL EXCEPTION" logcat.txt | head -60
  echo "::error::La prova su Android non è passata"
  exit 1
fi
