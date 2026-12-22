#!/usr/bin/env bash
# Bilder für die Anleitung (Hilfe-Seite): der Emulator bedient die echte App und macht Bildschirmfotos.
# Ergebnis: guide/img/*.jpg, danach baut build_guide.py daraus guide/index.html
set -u
PKG=de.aze.iptv
APK="${1:-qa/aze-qa-x86_64.apk}"
OUT=guide/img
mkdir -p "$OUT"
log() { echo "[$(date +%H:%M:%S)] $*"; }
k() { adb shell input keyevent "$1"; sleep "${2:-1.2}"; }
qa() { adb logcat -d -s AzeQA:I 2>/dev/null | grep -F "AzeQA"; }
shot() {  # shot <name>: Bildschirmfoto als JPG (1280 breit)
  adb exec-out screencap -p > "/tmp/g.png" 2>/dev/null
  ffmpeg -loglevel error -y -i /tmp/g.png -vf "scale=1280:-2" -q:v 4 "$OUT/$1.jpg" && log "Bild: $1"
}
# fto <qaName> <Taste> <max>: Markierung mit der Taste dorthin bewegen
fto() { local i; for i in $(seq 1 "$3"); do qa | grep -o "FOCUS .*" | tail -1 | grep -qF "FOCUS $1" && return 0; k "$2" 0.8; done
  qa | grep -o "FOCUS .*" | tail -1 | grep -qF "FOCUS $1"; }
start() { adb shell am start -S -n $PKG/.MainActivity --es aze_test_lang "$L" --es aze_test_playlist "http://10.0.2.2:8090/demo.m3u" "$@" >/dev/null; sleep 10; }

adb shell wm density 240 || true   # wie ein Fernseher (1280 × 720 dp)
adb install -r "$APK" >/dev/null 2>&1 || true
adb forward tcp:8080 tcp:8080

shoot_all() {
# ── Neuinstallation: zuerst die Sprachauswahl (Aziz 21.12.: ausführliche Anleitung)
adb shell pm clear $PKG >/dev/null; adb logcat -c
adb shell am start -W -n $PKG/.MainActivity --ez aze_test_langpick true >/dev/null; sleep 5
shot sprache
# ── Erster Start: Einstellungen „Playlists“, Handy-Eingabe
adb shell pm clear $PKG >/dev/null; adb logcat -c
adb shell am start -W -n $PKG/.MainActivity --es aze_test_lang "$L" >/dev/null; sleep 6
shot erster-start
k KEYCODE_DPAD_DOWN; k KEYCODE_DPAD_DOWN; k KEYCODE_DPAD_DOWN 1.5
k KEYCODE_DPAD_RIGHT 2; k KEYCODE_DPAD_CENTER 3
shot handy-qr
CODE=$(qa | grep -o "PHONE_CODE [0-9]*" | tail -1 | awk '{print $2}')
[ "$L" = de ] && google-chrome --headless=new --disable-gpu --hide-scrollbars --window-size=390,780 --screenshot=/tmp/phone.png "http://127.0.0.1:8080/?c=$CODE" >/dev/null 2>&1 \
  && ffmpeg -loglevel error -y -i /tmp/phone.png -q:v 4 "$OUT/handy-seite.jpg"
k KEYCODE_BACK 2

# ── Fernsehen: Bild mit Infoleiste, Senderliste, Gruppen, Menü
start
k KEYCODE_DPAD_UP 2.5; shot fernsehen
k KEYCODE_DPAD_LEFT 2; shot senderliste
k KEYCODE_DPAD_LEFT 2; shot gruppen
k KEYCODE_DPAD_LEFT 2; shot menue
# ▶ zurück: Menü → Gruppen → Sender → Liste zu (Zurück in den Gruppen würde die App beenden)
k KEYCODE_DPAD_RIGHT; k KEYCODE_DPAD_RIGHT; k KEYCODE_DPAD_RIGHT 2
k KEYCODE_PROG_GREEN 2; shot schnellmenue; k KEYCODE_BACK 2
start
k KEYCODE_PROG_YELLOW 3; shot suche; k KEYCODE_BACK; k KEYCODE_BACK 2

# ── Einstellungen: PIN und jeder Bereich (frisch gestartet)
start
k KEYCODE_PROG_BLUE 2; shot pin
for d in 0 0 0 0; do k KEYCODE_$d 0.5; done
sleep 2; shot einst-start
i=0
# Reihenfolge wie in der App seit 16.12. (Gruppen: Inhalte · Bedienung & Anzeige · Sicherheit & System; Downloads nur mit Downloads)
for n in suchen playlists listen live-tv filme-serien downloads fussball startbereich fernbedienung bild-ton aussehen pin-kinderschutz sichern system; do
  k KEYCODE_DPAD_DOWN 1.8; shot "einst-$n"
done
k KEYCODE_BACK 2

# ── Playlist hinzufügen: M3U-Link, Server + Login (Xtream), Portal + MAC (Stalker) – über Einstellungen → Playlists
start
k KEYCODE_PROG_BLUE 2; for d in 0 0 0 0; do k KEYCODE_$d 0.5; done; sleep 2
k KEYCODE_DPAD_DOWN 1.5; k KEYCODE_DPAD_DOWN 1.5; k KEYCODE_DPAD_RIGHT 2
# „Portal + MAC“ wurde zuverlässig erreicht – von dort mit ◀ zu den anderen beiden Knöpfen
# erst irgendeinen der drei Knöpfe erreichen, dann mit ▶ ganz nach rechts zu „Portal + MAC“
onrow() { qa | grep -o "FOCUS .*" | tail -1 | grep -qE "FOCUS (M3U-Link|Server \+ Login|Portal \+ MAC)"; }
for i in $(seq 1 18); do onrow && break; k KEYCODE_DPAD_DOWN 0.8; done
onrow || log "Playlist-Knöpfe nicht erreicht ($(qa | grep -o 'FOCUS .*' | tail -1))"
if onrow && fto "Portal + MAC" KEYCODE_DPAD_RIGHT 3; then
  k KEYCODE_DPAD_CENTER 1.5; shot playlist-stalker
  k KEYCODE_DPAD_LEFT 1; fto "Server + Login" KEYCODE_DPAD_LEFT 1 && { k KEYCODE_DPAD_CENTER 1.5; shot playlist-xtream; }
  k KEYCODE_DPAD_LEFT 1; fto "M3U-Link" KEYCODE_DPAD_LEFT 1 && { k KEYCODE_DPAD_CENTER 1.5; shot playlist-m3u; }
else log "Playlist-Formular nicht erreicht ($(qa | grep -o 'FOCUS .*' | tail -1))"; fi
k KEYCODE_BACK 2

# ── Entdecken (Themensuche) über das Schnellmenü
adb shell am start -S -n $PKG/.MainActivity --es aze_test_device tv --es aze_test_lang "$L" --es aze_test_xtream "http://10.0.2.2:8090" >/dev/null; sleep 12
k KEYCODE_PROG_GREEN 2
if fto "QM Entdecken" KEYCODE_DPAD_DOWN 3 || fto "QM Entdecken" KEYCODE_DPAD_RIGHT 4; then
  k KEYCODE_DPAD_CENTER 6
  adb shell input text "Abenteuer"; sleep 5
  k KEYCODE_ENTER 3; shot entdecken
  k KEYCODE_BACK 2
fi

# ── Liveticker: Tor-Einblendung und Spiel-Details (Test-Server)
curl -s --max-time 5 http://127.0.0.1:8090/ticker-reset >/dev/null || true
adb shell am start -S -n $PKG/.MainActivity --es aze_test_lang "$L" --es aze_test_play_url "http://10.0.2.2:8090/ok.ts" \
  --es aze_test_ticker "http://10.0.2.2:8090" --ei aze_test_ticker_mode 1 >/dev/null
for i in $(seq 1 60); do qa | grep -q "TICKER_TOR Test" && break; sleep 1; done
sleep 1.5; shot liveticker-tor
k KEYCODE_DPAD_CENTER 3; shot liveticker-spiel
k KEYCODE_BACK 2

# ── Senderliste bearbeiten
start --ez aze_test_listeditor true
sleep 3; shot editor
k KEYCODE_DPAD_DOWN; k KEYCODE_DPAD_RIGHT 1.5; shot editor-sender

# ── Fußball heute
start --ez aze_test_football true
sleep 6; shot fussball
k KEYCODE_DPAD_DOWN; k KEYCODE_DPAD_DOWN; k KEYCODE_DPAD_CENTER 4; shot fussball-sender
k KEYCODE_BACK 2; k KEYCODE_BACK 2

# ── SkorText (Fußball-Videotext über dem Programm)
start --ez aze_test_skortext true
sleep 8; shot skortext
k KEYCODE_BACK 2

# ── Multi-View
start --ez aze_test_multiview true
sleep 6; shot multiview
k KEYCODE_BACK 2

# ── Filme & Serien (Test-Anbieter)
adb shell am start -S -n $PKG/.MainActivity --es aze_test_lang "$L" --es aze_test_xtream "http://10.0.2.2:8090" --ez aze_test_vod true >/dev/null
sleep 14; shot filme
k KEYCODE_DPAD_RIGHT 1.5; k KEYCODE_DPAD_CENTER 3; shot film-details
k KEYCODE_BACK 2
# Filme suchen: links ganz oben „Filme suchen“
k KEYCODE_DPAD_LEFT 1.5
if fto "VOD_SUCHE" KEYCODE_DPAD_UP 14; then
  k KEYCODE_DPAD_CENTER 2.5
  adb shell input text "Nord"; sleep 2; k KEYCODE_ENTER 3
  shot film-suche
  k KEYCODE_BACK 2
fi
# ── Serien: Liste und eine Serie mit Staffeln und Folgen
adb shell am start -S -n $PKG/.MainActivity --es aze_test_lang "$L" --es aze_test_xtream "http://10.0.2.2:8090" --ez aze_test_vod true --ez aze_test_series true >/dev/null
sleep 14; shot serien
k KEYCODE_DPAD_RIGHT 1.5; k KEYCODE_DPAD_CENTER 4; shot serie-details
k KEYCODE_BACK 2

}

# Anleitung auf Deutsch, Englisch und Türkisch (Aziz 16.12.): Bilder je Sprache, Englisch/Türkisch in img/en, img/tr
for L in de en tr; do
  if [ "$L" = de ]; then OUT=guide/img; else OUT=guide/img/$L; fi
  mkdir -p "$OUT"
  log "== Bilder: $L"
  shoot_all
done
OUT=guide/img
ls -la "$OUT"
