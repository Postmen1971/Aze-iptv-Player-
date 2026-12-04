#!/usr/bin/env bash
# Selbsttest-App einmal kurz im Emulator laufen lassen (Aziz 03.12.): installieren, mit Test-Playlist starten,
# Selbsttest „Emulator“ (kurze Fassung) läuft von selbst, Bericht wird auf dpaste.org hochgeladen und vom Gerät geholt.
set -uo pipefail
APK="$1"
OUT="${2:-st-out}"
PKG=de.aze.iptv.selbsttest
mkdir -p "$OUT"
log() { echo "[$(date +%H:%M:%S)] $*"; }
FAILS=0
fail() { log "FEHLER: $*"; echo "::error title=Selbsttest::$*"; FAILS=$((FAILS+1)); }

adb install -r "$APK" | tail -1
adb shell wm size 540x960; adb shell wm density 160; adb shell settings put system user_rotation 1
adb logcat -c
adb logcat -v threadtime -s AzeQA:I AndroidRuntime:E ActivityManager:E > "$OUT/logcat.txt" 2>/dev/null &
LC=$!
adb shell am start -S -n $PKG/de.aze.iptv.MainActivity --es aze_test_device tv \
  --es aze_test_playlist "http://10.0.2.2:8090/list.m3u" --es aze_test_xtream "http://10.0.2.2:8090" --es aze_selftest emu >/dev/null
START=$(date +%s)
RESULT=""
while [ $(( $(date +%s) - START )) -lt 1200 ]; do
  RESULT=$(grep -oE "SELBSTTEST_(LINK|UPLOAD_FEHLER|FEHLER).*" "$OUT/logcat.txt" | tail -1)
  [ -n "$RESULT" ] && break
  if [ -z "$(adb shell pidof $PKG | tr -d '\r')" ]; then sleep 3; [ -z "$(adb shell pidof $PKG | tr -d '\r')" ] && { fail "App läuft nicht mehr (Absturz?)"; break; }; fi
  # alle 30 s ein Foto vom Stand (zum Nachsehen)
  [ $(( ($(date +%s) - START) % 30 )) -lt 3 ] && adb exec-out screencap -p > "$OUT/stand-$(( $(date +%s) - START )).png" 2>/dev/null
  sleep 3
done
sleep 5
kill $LC 2>/dev/null
log "Ergebnis: ${RESULT:-keins nach 20 min}"
adb exec-out screencap -p > "$OUT/ende.png" 2>/dev/null
adb shell ls -la "/sdcard/Android/data/$PKG/files/selbsttest" 2>&1 | head -20
adb pull "/sdcard/Android/data/$PKG/files/selbsttest" "$OUT/geraet" >/dev/null 2>&1 || log "Bericht nicht vom Gerät geholt"
# Ersatz: der Bericht steht Zeile für Zeile im Protokoll
if [ ! -f "$OUT/geraet/bericht.txt" ] && grep -q "SELBSTTEST_BERICHT|" "$OUT/logcat.txt"; then
  mkdir -p "$OUT/geraet"
  grep -o "SELBSTTEST_BERICHT|.*" "$OUT/logcat.txt" | sed 's/^SELBSTTEST_BERICHT|//' > "$OUT/geraet/bericht.txt"
  log "Bericht aus dem Protokoll übernommen"
fi
# Fotos über die Links holen (prüft gleich, ob das Hochladen wirklich klappt)
if [ -f "$OUT/geraet/bericht.txt" ]; then
  mkdir -p "$OUT/fotos"
  sed -n '/^FOTO-LINKS/,$p' "$OUT/geraet/bericht.txt" | grep -oE '^[a-z0-9-]+: https://[^ ]+' | while IFS= read -r l; do
    n=${l%%:*}; u=${l#*: }
    case "$u" in *dpaste.org*) u="${u%/}/raw";; esac
    curl -sSfL --retry 2 -m 40 "$u" | tail -n +2 | base64 -d > "$OUT/fotos/$n.jpg" 2>/dev/null && log "Foto $n: $(stat -c%s "$OUT/fotos/$n.jpg") Byte" || log "Foto $n nicht geladen"
  done
fi
grep -q "FATAL EXCEPTION" "$OUT/logcat.txt" && { grep -A12 "FATAL EXCEPTION" "$OUT/logcat.txt" | head -30; fail "Absturz während des Selbsttests"; }
grep -q "ANR in $PKG" "$OUT/logcat.txt" && fail "App reagierte nicht (ANR)"
case "$RESULT" in
  SELBSTTEST_LINK*) echo "::notice title=Selbsttest-Bericht::${RESULT#SELBSTTEST_LINK }" ;;
  SELBSTTEST_UPLOAD_FEHLER*) echo "::warning title=Selbsttest::Hochladen ging nicht (${RESULT#SELBSTTEST_UPLOAD_FEHLER }) – Bericht liegt im Ergebnis" ;;
  "") fail "Selbsttest kam nicht ans Ende" ;;
  *) fail "Selbsttest: $RESULT" ;;
esac
if [ -f "$OUT/geraet/bericht.txt" ]; then
  log "---- Bericht ----"; cat "$OUT/geraet/bericht.txt"
  m=$(sed -n '/^AMPEL/,/^$/p' "$OUT/geraet/bericht.txt" | sed ':a;N;$!ba;s/%/%25/g;s/\n/%0A/g')
  echo "::notice title=Selbsttest-Ampel::$m"
else
  fail "kein Bericht auf dem Gerät"
fi
exit $FAILS
