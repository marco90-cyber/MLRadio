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
run -e class $P.ColdStartTest

# Da qui MLRadio gira da sola, come sul telefono: chiusa del tutto, la comanda soltanto l'auto (un'altra app).
AUTO=""
esito() { echo "Auto · $1"; AUTO="$AUTO"$'\n'"Auto · $1"; }
auto() { adb shell am start -n $P.test/$P.CarActivity --es cmd "$1" ${2:+--es arg "$(printf %s "$2" | base64 -w0 | tr '+/' '-_')"} >/dev/null; }
stato() { adb shell dumpsys media_session | grep -A15 "package=$P" | grep -m1 -oE "state=(PlaybackState \{state=)?[A-Z]+"; }
suona() { for _ in $(seq 40); do stato | grep -q PLAYING && return 0; sleep 0.5; done; return 1; }
in_primo_piano() { adb shell dumpsys activity services $P/.audio.PlaybackService | grep -q "isForeground=true"; }
verifica() { # descrizione
  if suona && in_primo_piano; then esito "$1: OK"; else
    bad=1; esito "$1: NON RIUSCITO ($(stato), primo piano: $(in_primo_piano && echo sì || echo no))"
    adb logcat -d -t 600 | grep -E "AutoFinta|ocus|oreground|MLRadio|FATAL" | tail -25
  fi
}
adb logcat -d -s AndroidRuntime:E AS.HardeningEnforcer:V > logcat.txt
adb logcat -c
python3 tools/radio_finta.py 18555 &
RADIO=$!
adb reverse tcp:18555 tcp:18555
adb shell am force-stop $P.test; adb shell am force-stop $P
auto play; verifica "app chiusa, l'auto preme play"
n=$(curl -s http://127.0.0.1:18555/conta); [ "$n" = 1 ] || { bad=1; esito "collegamenti aperti: $n invece di 1"; }
sleep 12 # finiti i dieci secondi in cui Android concede di ripartire dal sottofondo
curl -s http://127.0.0.1:18555/stacca >/dev/null; sleep 12
verifica "il server stacca mentre c'è un'altra app davanti"
adb shell am force-stop $P.test; adb shell am force-stop $P
auto id "mlradio_favorites#custom-fissa"; verifica "app chiusa, scelta di un preferito"
auto pausa; sleep 15; auto play; verifica "pausa lunga e di nuovo play"
# la radio è spenta quando la si sceglie: per quattordici secondi l'auto deve vedere «caricamento», poi si parte
kill $RADIO
adb shell am force-stop $P.test; adb shell am force-stop $P
auto id "mlradio_favorites#custom-fissa"
for _ in $(seq 20); do [ -n "$(stato)" ] && break; sleep 0.5; done # l'app si sta aprendo
visti=""; for _ in $(seq 7); do sleep 2; visti="$visti $(stato | grep -oE "[A-Z]+$")/$(in_primo_piano && echo sì || echo no)"; done
if echo "$visti" | grep -qE "NONE|ERROR|STOPPED|/no"; then bad=1; esito "radio spenta: NON RIUSCITO, stati visti:$visti"; else esito "radio spenta: l'auto vede$visti"; fi
python3 tools/radio_finta.py 18555 &
RADIO=$!
verifica "la radio si riaccende"
kill $RADIO
adb pull /sdcard/Android/data/$P/files/prova prova || true
adb logcat -d -s AndroidRuntime:E AutoFinta:V AS.HardeningEnforcer:V MSessionService:E >> logcat.txt || true
echo "=== RAPPORTO"
cat prova/esito.txt 2>/dev/null
echo "$AUTO"
echo "--- ultime righe del registro dell'app"
tail -80 prova/registro.txt 2>/dev/null | cut -c1-220
echo "=== FINE RAPPORTO"
if [ $bad = 1 ]; then
  grep -A25 "FATAL EXCEPTION" logcat.txt | head -60
  echo "::error::La prova su Android non è passata"
  exit 1
fi
