#!/bin/bash
# Installa l'app sull'emulatore, la prova come farebbe una persona (e come farebbe Android Auto), salva esiti e schermate.
set -u
P=com.marco.mlradio
gradle :app:installDebug :app:installDebugAndroidTest --stacktrace || exit 1
adb shell pm grant $P android.permission.POST_NOTIFICATIONS
adb shell pm grant $P android.permission.BLUETOOTH_CONNECT
adb logcat -c
bad=0
run() {
  adb shell am instrument -w -r "$@" $P.test/androidx.test.runner.AndroidJUnitRunner | tee ultimo.txt
  cat ultimo.txt >> instrument.txt
  if grep -qE "FAILURES!!!|Process crashed|INSTRUMENTATION_FAILED|shortMsg" ultimo.txt || ! grep -qE "^OK \([1-9][0-9]* tests?\)" ultimo.txt; then bad=1; fi
}
run -e notClass $P.ColdStartTest
# ogni chiamata è un avvio nuovo dell'app
run -e class $P.ColdStartTest#a_listenOnce
run -e class $P.ColdStartTest#b_carPressesPlay
adb pull /sdcard/Android/data/$P/files/prova prova || true
adb logcat -d -s AndroidRuntime:E TestRunner:I > logcat.txt || true
echo "=== RAPPORTO"
cat prova/esito.txt 2>/dev/null
echo "--- ultime righe del registro dell'app"
tail -80 prova/registro.txt 2>/dev/null | cut -c1-220
echo "=== FINE RAPPORTO"
if [ $bad = 1 ]; then
  grep -A25 "FATAL EXCEPTION" logcat.txt | head -60
  echo "::error::La prova su Android non è passata"
  exit 1
fi
