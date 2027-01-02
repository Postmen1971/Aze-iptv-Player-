#!/usr/bin/env bash
# Automatischer Test im Android-Emulator: App starten, Test-Sender abspielen, Hänger simulieren.
# Prüft: App stürzt nicht ab, Bild kommt, Wächter startet hängende Sender neu und das Bild kommt wieder,
# und ein normal laufender Sender wird NICHT unnötig neu gestartet.
set -uo pipefail
APK="$1"
OUT="${2:-qa-out}"
PKG=de.aze.iptv
mkdir -p "$OUT"
FAILS=0
STEP=0

log() {
  echo "[$(date +%H:%M:%S)] $*"
  # Aziz 20.12.: ist im vorigen Test etwas schiefgegangen, startet der nächste mit frischer App –
  # ein Fehler zieht so nicht die folgenden Tests mit
  case "$*" in "== Test "*)
    if [ "${FAILS:-0}" -gt "${LAST_FAILS:-0}" ] && type fresh_app >/dev/null 2>&1; then
      echo "[$(date +%H:%M:%S)] (voriger Test mit Fehler → App frisch starten)"; fresh_app
    fi
    LAST_FAILS=${FAILS:-0} ;;
  esac
}
# „adb shell input …“ (Tastendruck/Tippen) kann im Emulator selten hängen bleiben – 1.0.369: 21 min bei Test 19,
# die App lief dabei normal weiter, der ganze Lauf brach nach 60 min ab. Darum nach 15 s abbrechen und weitermachen.
adb() { if [ "${1:-}" = shell ] && [ "${2:-}" = input ]; then timeout 15 adb "$@" || true; else command adb "$@"; fi; }
# App-Protokoll: läuft ab dem Start laufend in eine Datei mit. Vorher wurde jedes Mal der Logcat-Puffer im Gerät gelesen –
# der läuft bei diesem langen Test über, alte Zeilen fielen heraus und „warte auf das NÄCHSTE FIRST_FRAME“ zählte falsch
# (1.0.314: Test 15 meldete „kein Bild“, obwohl es nach 0,2 s da war).
QA_FILE="$OUT/azeqa-stream.txt"
QA_LC=""
qa_stream() {  # Mitschnitt starten bzw. nach einem adb-Aussetzer neu starten (-T 1: nur neue Zeilen)
  if [ -z "$QA_LC" ] || ! kill -0 "$QA_LC" 2>/dev/null; then
    adb logcat -T 1 -v threadtime -s AzeQA:I >> "$QA_FILE" 2>/dev/null &
    QA_LC=$!
  fi
}
# Lücken im Mitschnitt füllen: Das Mitlesen lässt selten einzelne Zeilen aus – wenn gerade eine Kernel-/Audit-Zeile
# mit älterer Uhrzeit dazwischenrutscht (1.0.391: SORT_END und RECENT_CLEAR fehlten im Mitschnitt, standen aber im
# Puffer des Geräts → zwei falsche Fehler). Darum höchstens einmal je Sekunde die letzten 2 Minuten direkt aus dem
# Puffer holen und Zeilen, die im Mitschnitt fehlen, in eine zweite Datei nachtragen (nur ältere als die letzte
# mitgeschnittene Zeile – Neueres ist evtl. nur noch unterwegs und käme sonst doppelt).
QA_FIX="$OUT/azeqa-nachgetragen.txt"
: > "$QA_FIX"
qa_fill() {
  local now last since stamp="$OUT/.qa-fill"
  now=$(date +%s)
  [ "$now" != "$(cat "$stamp" 2>/dev/null)" ] || return 0
  echo "$now" > "$stamp"
  last=$(tail -n 20 "$QA_FILE" 2>/dev/null | grep -E '^[0-9]{2}-[0-9]{2} [0-9]{2}:[0-9]{2}:[0-9]{2}\.[0-9]{3} ' | tail -n 1 | cut -c1-18)
  [ -n "$last" ] || return 0
  since=$(date -u -d "2000-${last:0:5} ${last:6:8} 120 seconds ago" "+%m-%d %H:%M:%S.000" 2>/dev/null) || return 0
  adb logcat -d -v threadtime -s AzeQA:I -T "$since" > "$OUT/.qa-dump" 2>/dev/null || return 0
  LC_ALL=C awk -v since="$since" -v last="$last" -v fix="$QA_FIX" -v dump="$OUT/.qa-dump" '
    FILENAME != dump { if (substr($0, 1, 18) >= since) seen[$0] = 1; next }
    index($0, " AzeQA ") && substr($0, 1, 18) >= since && substr($0, 1, 18) < last && !($0 in seen) { print >> fix; seen[$0] = 1 }
  ' "$QA_FILE" "$QA_FIX" "$OUT/.qa-dump" 2>/dev/null || true
}
logclear() { adb logcat -c; : > "$QA_FILE"; : > "$QA_FIX"; rm -f "$OUT/.qa-fill"; }
# Mitschnitt + Nachgetragenes, nach Uhrzeit zusammengeführt (Reihenfolge im Mitschnitt bleibt)
qlog() { if [ -n "$QA_LC" ]; then qa_stream; qa_fill; LC_ALL=C sort -m -s -k1,2 "$QA_FILE" "$QA_FIX" 2>/dev/null; else adb logcat -d -s AzeQA:I 2>/dev/null; fi; }
qa() { qlog | grep -F "AzeQA" | grep -v " TICK " | grep -v ": BEAT [0-9]*$" ; }
# Prüfen ohne „grep -q“ direkt an der Leitung: das bricht beim ersten Treffer ab, qa bekommt SIGPIPE und
# mit pipefail gilt die Prüfung als gescheitert, obwohl die Zeile da ist (1.0.404: SORT_CH_END … 0 stand im Protokoll)
qhas() { local o; o=$(qa); grep -q "$@" <<<"$o"; }
# größte Lücke im Herzschlag (Haupt-Thread) in Sekunden – je Prozess, ab Zeile „seit“ (Uhrzeit HH:MM:SS)
beat_gap() { qlog | grep -E ": BEAT [0-9]+$" | awk -v since="${1:-00:00:00}" '
  { split($2,t,":"); s=t[1]*3600+t[2]*60+t[3]; if ($2 < since) next;
    if (($3 in last) && s-last[$3] > max) max=s-last[$3]; last[$3]=s }
  END { printf "%.1f", max+0 }'; }
# Alarm: Lücke über 1,5 s UND deutlich länger (+0,7 s) als beim normalen Zappen im selben Emulator
hang_check() { local g; g=$(beat_gap "${2:-}"); log "Herzschlag $1: längste Lücke ${g} s (Vergleich Zappen: ${BASE_GAP:-0} s)"
  qa | grep "STALL" | tail -4 | while IFS= read -r l; do log "  $l"; done
  awk -v g="$g" -v b="${BASE_GAP:-0}" 'BEGIN{exit !(g>1.5 && g>b+0.7)}' && fail "$1: App hing ${g} s (Haupt-Thread blockiert)"; true; }
ticks() { qlog | grep -F " TICK " ; }
count() { qa | grep -cF -- "$1" || true; }
shot() { STEP=$((STEP+1)); adb exec-out screencap -p > "$OUT/$(printf %02d $STEP)-$1.png" 2>/dev/null || true; }
alive() { [ -n "$(adb shell pidof $PKG | tr -d '\r')" ]; }
# Androids eigenes Vorschaubild der App (App-Übersicht; beim Zurückholen zeigt Android es kurz als Standbild –
# Aziz 05.12.). Holt das Foto der App-Aufgabe nach $OUT/NN-$1.jpg (Emulator-Abbild mit su) und gibt die mittlere
# Helligkeit 0–255 aus; leer = nicht lesbar.
snap_luma() {
  local task img
  # (1.0.394: „PIL_OK: unbound variable“ wegen set -u – darum ${PIL_OK:-}; Gründe fürs Scheitern gehen nach stderr ins Protokoll)
  if [ -z "${PIL_OK:-}" ]; then
    python3 -c "import PIL" 2>/dev/null || timeout 120 pip3 install -q --user --break-system-packages pillow >/dev/null 2>&1 || true
    python3 -c "import PIL" 2>/dev/null || echo "[snap_luma] pillow fehlt" >&2
    PIL_OK=1
  fi
  task=$(adb shell dumpsys activity recents 2>/dev/null | tr -d '\r' | grep -m1 "A=[0-9]*:$PKG" | grep -oE 'Task\{[0-9a-f]+ #[0-9]+' | grep -oE '[0-9]+$')
  [ -n "$task" ] || { echo "[snap_luma] $1: keine App-Aufgabe in der App-Übersicht gefunden" >&2; return 0; }
  STEP=$((STEP+1)); img="$OUT/$(printf %02d $STEP)-$1.jpg"
  # Android speichert das Foto etwas verzögert – bis zu 10 s darauf warten
  local i=0
  while [ $i -lt 10 ]; do
    adb exec-out "su 0 cat /data/system_ce/0/snapshots/$task.jpg" > "$img" 2>/dev/null
    [ "$(head -c 2 "$img" 2>/dev/null | od -An -tx1 | tr -d ' \n')" = "ffd8" ] && break
    sleep 1; i=$((i+1))
  done
  [ "$(head -c 2 "$img" 2>/dev/null | od -An -tx1 | tr -d ' \n')" = "ffd8" ] || {
    echo "[snap_luma] $1: Foto von Aufgabe #$task nicht lesbar ($(adb shell "su 0 ls /data/system_ce/0/snapshots/" 2>&1 | tr -d '\r' | tr '\n' ' ' | head -c 300))" >&2
    rm -f "$img"; return 0; }
  # ohne -I: pillow liegt (pip --user) im Benutzerordner, den -I ausblendet (1.0.395: darum „nicht lesbar“)
  python3 - "$img" <<'PY' 2>/dev/null || true
import sys
try:
    from PIL import Image, ImageStat
except Exception:
    sys.exit(0)
print(int(ImageStat.Stat(Image.open(sys.argv[1]).convert("L")).mean[0]))
PY
}
FAILLIST=""
fail() { log "FEHLER: $*"; echo "::error title=Emulator-Test::$*"; FAILS=$((FAILS+1)); FAILLIST="$FAILLIST | $*"; shot "fehler"; }
# Mehrzeiligen Text als einen Hinweis am Lauf zeigen (Logs/Artefakte sind von außen nicht immer abrufbar)
note() { local t="$1"; shift; local m; m=$(printf '%s' "$*" | tail -c 30000 | sed ':a;N;$!ba;s/%/%25/g;s/\r//g;s/\n/%0A/g'); echo "::notice title=$t::$m"; }

# wartet, bis $1 mindestens $2-mal im Protokoll steht (max. $3 s)
wait_for() {
  local pat="$1" n="$2" t="$3" i=0 dead=0
  while [ $i -lt "$t" ]; do
    [ "$(count "$pat")" -ge "$n" ] && { log "ok: '$pat' ($n×) nach ${i}s"; return 0; }
    # erst nach 3 Sekunden ohne laufende App als Absturz werten (direkt nach dem Start ist sie evtl. noch nicht da)
    if alive; then dead=0; else dead=$((dead+1)); fi
    [ "$dead" -ge 3 ] && { fail "App läuft nicht mehr (Absturz?) beim Warten auf '$pat'"; return 1; }
    sleep 1; i=$((i+1))
  done
  fail "'$pat' kam nicht ${n}× innerhalb ${t}s"
  return 1
}

# wartet, bis eines der Muster (Regex, mit | getrennt) im Protokoll steht (max. $2 s)
wait_re() {
  local i=0
  while [ $i -lt "$2" ]; do
    [ "$(qa | grep -cE -- "$1" || true)" -ge 1 ] && { log "ok: '$1' nach ${i}s"; return 0; }
    sleep 1; i=$((i+1))
  done
  fail "'$1' kam nicht innerhalb ${2}s"; return 1
}

# wartet bis zu $2 s auf ein NEUES Sekunden-Protokoll mit laufendem Bild
picture_back() {
  local base i=0
  base=$(ticks | wc -l)
  while [ $i -lt "$2" ]; do
    if ticks | tail -n +$((base+1)) | grep -q " img=[1-9]"; then log "ok: Bild läuft ($1) nach ${i}s"; return 0; fi
    sleep 1; i=$((i+1))
  done
  fail "Bild kam nicht wieder ($1)"; return 1
}

# längste Folge von Sekunden ohne neues Bild (nach dem ersten Bild) ab Protokollzeile $1
max_gap() {
  ticks | tail -n +$(($1+1)) | awk '{ if ($0 ~ / img=0 /) { if (seen) { run++; if (run>max) max=run } } else { seen=1; run=0 } } END { print max+0 }'
}

# ── Touch (Tablet): die App (Test-Build) schreibt die Position jedes Knopfs ins Protokoll (POS Name|x|y|sichtbare Höhe)
# echte Bildschirmgröße wie gerade gedreht (wm size zeigt im Querformat die Hochformat-Werte!)
scr() { adb shell dumpsys window displays 2>/dev/null | grep -o 'cur=[0-9]*x[0-9]*' | head -1 | cut -d= -f2; }
tap() {  # tap "Name": Knopf antippen (scrollt bei Bedarf, auch seitlich); 1 = nicht da
  local WH W H; WH=$(scr); W=${WH%x*}; H=${WH#*x}; W=${W:-1000}; H=${H:-1000}
  for try in 1 2 3 4 5 6 7 8; do
    local l; l=$(qa | grep -F -e "POS $1|" -e "GONE $1" | sed 's/.*AzeQA[^:]*: //' | tail -1)
    case "$l" in
      "POS $1|"*) local x y v w; IFS='|' read -r _ x y v w <<<"$l"
        # Mitte außerhalb des Bildschirms (Eintrag nur angeschnitten, z. B. ganz oben y=-10) → erst hinwischen
        if [ "$y" -lt 5 ] || [ "$y" -gt $((H-5)) ] || [ "$x" -lt 5 ] || [ "$x" -gt $((W-5)) ]; then v=0; fi
        if [ "$v" -ge 10 ] && [ "$try" -eq 1 ]; then adb shell input tap "$x" "$y"; sleep 1.5; return 0; fi
        if [ "$v" -ge 10 ]; then
          # nach dem Wischen erst tippen, wenn nichts mehr scrollt (sonst trifft man den Nachbarn)
          sleep 0.6; local l2; l2=$(qa | grep -F -e "POS $1|" -e "GONE $1" | sed 's/.*AzeQA[^:]*: //' | tail -1)
          if [ "$l2" = "$l" ]; then adb shell input tap "$x" "$y"; sleep 1.5; return 0; fi
          continue
        fi
        echo "  (tap $1: verdeckt bei x=$x y=$y, Bildschirm $WH → wischen)"
        if [ "$x" -gt "$W" ]; then adb shell input swipe $((W*3/4)) "$y" $((W/4)) "$y" 500
        elif [ "$x" -lt 0 ]; then adb shell input swipe $((W/4)) "$y" $((W*3/4)) "$y" 500
        elif [ "$y" -gt $((H/2)) ]; then adb shell input swipe "$x" $((H*3/4)) "$x" $((H/4)) 500
        else adb shell input swipe "$x" $((H/4)) "$x" $((H*3/4)) 500; fi
        sleep 2 ;;
      *) sleep 1 ;;
    esac
  done
  return 1
}
# Senderliste per Knopf öffnen (bis zu 3 Versuche)
open_list() { for t in 1 2 3; do local N; N=$(count "LIST_OPEN"); bar; tap "☰ Sender"; sleep 2; [ "$(count "LIST_OPEN")" -gt "$N" ] && return 0; done; return 1; }
# Fernsehbild ohne offenes Fenster, dann Knopfleiste zeigen
list_open() { [ "$(qa | grep -E ": LIST_(OPEN|CLOSED)" | tail -1 | grep -c LIST_OPEN)" -eq 1 ]; }
bar() {
  local WH; WH=$(scr); local W=${WH%x*} H=${WH#*x}
  # hochkant steht das Bild oben (aufs Bild tippen schließt die Liste), quer liegt es rechts daneben
  if list_open; then if [ "$H" -gt "$W" ]; then adb shell input tap $((W/2)) $((W/4)); else adb shell input tap $((W-15)) $((H/2)); fi; sleep 1.5; fi
  local l; l=$(qa | grep -F -e "POS ☰ Sender|" -e "GONE ☰ Sender" | tail -1)
  case "$l" in *"POS ☰ Sender|"*) return 0 ;; esac
  adb shell input tap $((W/2)) $((H*2/3)); sleep 2
}
last_is() { [ "$(qa | grep -E "$1" | tail -1 | sed 's/.*AzeQA[^:]*: //')" = "$2" ]; }

# Markierung mit einer Taste bis zu einem Namen bewegen (früher erst ab Test 10c da – Test 10 lief damit ins Leere)
# Einstellungen verlassen: Zurück geht erst links auf den Bereich, dann hinaus (Aziz 23.12.)
set_close() { local n i; n=$(count "SET_CLOSE"); for i in 1 2 3; do adb shell input keyevent KEYCODE_BACK; sleep 1.8; [ "$(count "SET_CLOSE")" -gt "$n" ] && return 0; done; return 1; }
focus_to() { local i; for i in $(seq 1 "${3:-8}"); do [ "$(qa | grep -o "FOCUS .*" | tail -1)" = "FOCUS $1" ] && return 0; adb shell input keyevent "$2"; sleep 0.9; done; [ "$(qa | grep -o "FOCUS .*" | tail -1)" = "FOCUS $1" ]; }

# App frisch starten wie nach der Einrichtung: Fernseher-Bildschirm, hochkant, Test-Playlist, Bild läuft.
# Wartet auf das erste Bild statt einer festen Zeit (Kurztest vor jedem Test, im großen Lauf nach einem Fehler)
fresh_app() {
  adb shell wm size 1920x1080 >/dev/null 2>&1 || true
  adb shell wm density 320 >/dev/null 2>&1 || true
  adb shell settings put system user_rotation 0 >/dev/null 2>&1 || true
  adb shell am force-stop $PKG; sleep 1
  local n; n=$(count "FIRST_FRAME")
  adb shell am start -W -n $PKG/.MainActivity --es aze_test_playlist "http://10.0.2.2:8090/list.m3u" >/dev/null
  # Touch-Modus verlassen wie nach den vorigen Tests (sonst schaltet der erste Tastendruck nur die Markierung ein
  # und alles danach ist um einen Schritt verschoben) – F12 macht in der App nichts
  adb shell input keyevent KEYCODE_F12
  local i; for i in $(seq 1 60); do [ "$(count "FIRST_FRAME")" -gt "$n" ] && { log "App frisch gestartet, Bild nach ${i}s"; adb shell input keyevent KEYCODE_F12
    # 7 s schauen: zählt dann als „Zuletzt gesehen“ (ab 5 s) – so wie im großen Lauf, wo vorher schon Sender liefen
    sleep 7; return 0; }; sleep 1; done
  log "App frisch gestartet (kein Bild nach 60 s)"; return 0
}

channel() {  # Sender per Zifferntaste wählen
  adb shell input keyevent "KEYCODE_$1"; sleep 0.3; adb shell input keyevent KEYCODE_DPAD_CENTER
}

# Bildschirm wie ein Fernseher: 1920×1080 quer, 960×540 dp (der Standard-Emulator war ein kleines Handy, 320 dp breit –
# „Senderliste verwalten“ hatte dort für die Sender-Spalte 0 px Höhe)
adb shell wm size 1920x1080 || true
adb shell wm density 320 || true
adb shell settings put system accelerometer_rotation 0 || true
# Tests 1–12 sind auf das Hochformat abgestimmt, das der Emulator hier fast immer zeigte (320×516 dp). Mit
# user_rotation 1 drehte er ab und zu doch quer (540 dp breit, 1.0.342/343 und zweimal 1.0.386) → 10c/10d scheiterten.
# Deshalb fest Hochformat; die späteren Tests stellen Größe und Drehung selbst ein.
adb shell settings put system user_rotation 0 || true
log "Installiere $APK"
# direkt nach dem Hochfahren ist Androids Paketdienst manchmal noch nicht bereit („Broken pipe“, 02.01.) – mehrmals versuchen
inst=0; for i in 1 2 3 4 5; do adb wait-for-device; adb install -r "$APK" && { inst=1; break; }; log "Installation: Versuch $i gescheitert"; sleep 15; done
[ "$inst" = 1 ] || { echo "::error::Installation fehlgeschlagen"; exit 1; }
adb logcat -G 16M 2>/dev/null || true
adb logcat -c
: > "$QA_FILE"
qa_stream

# Aziz 06.12.: so muss die App nach einer frischen Installation sein – PIN-Abfrage aus, Infoleiste an, Start mit der
# Auswahl Live-TV · Filme · Serien; ohne Playlist öffnen sich die Einstellungen bei „Playlists“ (ohne PIN)
log "== Test 0: erster Start wie frisch installiert (Standardwerte, erste Einrichtung)"
adb shell pm clear $PKG >/dev/null 2>&1 || true
adb shell am start -W -n $PKG/.MainActivity --ez aze_test_fresh true >/dev/null
if wait_for "STANDARD " 1 60 >/dev/null; then
  std=$(qa | grep -o 'STANDARD .*' | tail -1)
  log "Standardwerte: $std"   # nur ins Protokoll – GitHub zeigt je Schritt nur 10 Hinweise
  case "$std" in *"frisch=ja"*) ;; *) fail "Test 0: App hält sich nicht für frisch installiert ($std)";; esac
  case "$std" in *"pin=aus"*) ;; *) fail "Frisch installiert: PIN-Abfrage ist an ($std)";; esac
  case "$std" in *"start=auswahl"*) ;; *) fail "Frisch installiert: Start nicht mit der Auswahl ($std)";; esac
  case "$std" in *"info=leiste"*) ;; *) fail "Frisch installiert: Infoleiste nicht an ($std)";; esac
  case "$std" in *"erweitert=aus"*) ;; *) fail "Frisch installiert: „Erweiterte Einstellungen“ sind an ($std)";; esac
  wait_for "SET_PANE Playlists" 1 20 >/dev/null || fail "Frisch ohne Playlist: Einstellungen öffnen sich nicht bei „Playlists“"
  sleep 2
  # Bereiche links heißen im Test „SET …“; direkt nach dem Hochfahren ist der Emulator (Handy) im Touch-Modus –
  # dann ist noch gar nichts markiert (auf dem Fernseher gibt es den Touch-Modus nicht)
  f0=$(qa | grep -o 'FOCUS .*' | tail -1)
  case "$f0" in
    "FOCUS SET Playlists"|"") log "Erste Einrichtung: Markierung ${f0:-noch keine (Touch-Modus nach dem Hochfahren)}";;
    *) note "Erste Einrichtung" "Markierung nicht auf „Playlists“: $f0";;
  esac
  shot "test0-erster-start"
  # Playlist dazu (wie „Speichern und laden“) → „Los geht's“ führt zur Startauswahl, Einstellungen dort ohne PIN
  adb shell am force-stop $PKG
  adb shell am start -W -n $PKG/.MainActivity --ez aze_test_fresh true --es aze_test_playlist "http://10.0.2.2:8090/list.m3u" >/dev/null
  if wait_for "START_AUSWAHL zeigt" 1 60 >/dev/null; then
    sleep 3; shot "test0-startauswahl"
    ns=$(count "SET_PANE")
    # Handy hochkant: Live-TV, Filme, Serien untereinander, darunter „Einstellungen“; der erste ▼ im Touch-Modus
    # schaltet nur die Markierung ein → bis zu 5×
    for i in 1 2 3 4 5; do [ "$(qa | grep -o 'FOCUS .*' | tail -1)" = "FOCUS Einstellungen" ] && break; adb shell input keyevent KEYCODE_DPAD_DOWN; sleep 1; done
    if [ "$(qa | grep -o 'FOCUS .*' | tail -1)" = "FOCUS Einstellungen" ]; then
      adb shell input keyevent KEYCODE_DPAD_CENTER
      wait_for "SET_PANE" $((ns+1)) 10 >/dev/null || fail "Frisch installiert: Einstellungen öffnen sich nicht ohne PIN"
      sleep 1; shot "test0-einstellungen-ohne-pin"
    else note "Erste Einrichtung" "„Einstellungen“ in der Startauswahl nicht erreicht: $(qa | grep -o 'FOCUS .*' | tail -1)"; fi
  else fail "Frisch installiert mit Playlist: Startauswahl erscheint nicht"; fi
else fail "Test 0: keine STANDARD-Zeile (App startet nicht?)"; fi
alive || fail "Test 0: App nicht mehr da"
adb shell am force-stop $PKG; sleep 1

adb shell am start -W -n $PKG/.MainActivity --es aze_test_playlist "http://10.0.2.2:8090/list.m3u"

log "== Test 1: normaler Sender startet und läuft ruhig"
wait_for "FIRST_FRAME Test 1" 1 120 && shot "test1-bild"
sleep 45
w=$(count "WATCHDOG"); [ "$w" -eq 0 ] || fail "Wächter hat einen normal laufenden Sender neu gestartet ($w×)"
alive || fail "App nach Test 1 nicht mehr da"
shot "test1-nach-45s"

log "== Test 1b: Senderliste – ▲ oben springt ans Ende, nie in die Gruppen-Kopfzeile"
adb shell input keyevent KEYCODE_BACK   # Zurück öffnet die Senderliste
sleep 3
for i in $(seq 1 30); do adb shell input keyevent KEYCODE_DPAD_UP; done
sleep 2
shot "test1b-liste-nach-hoch"
note "Senderliste ▲" "$(qa | grep -E "LIST_|ROOT_KEY" | head -40)"
[ "$(count "LIST_HEAD_FOCUS")" -eq 0 ] || fail "Senderliste: ▲ ist in der Gruppen-Kopfzeile gelandet"
[ "$(count "LIST_WRAP")" -ge 1 ] || fail "Senderliste: ▲ oben ist nicht ans Ende gesprungen"
o=$(count "LIST_OPEN")
adb shell input keyevent KEYCODE_DPAD_RIGHT   # Rechts schließt die Liste
sleep 3
[ "$(count "LIST_CLOSED")" -ge 1 ] || fail "Senderliste: ▶ hat die Liste nicht geschlossen"
[ "$(count "LIST_OPEN")" -eq "$o" ] || fail "Senderliste: ▶ hat die Liste geschlossen und gleich wieder geöffnet"
# ▶ öffnet die Liste (kurz), ▶ nochmal schließt sie wieder
c=$(count "LIST_CLOSED")
adb shell input keyevent KEYCODE_DPAD_RIGHT
sleep 3
adb shell input keyevent KEYCODE_DPAD_RIGHT
sleep 3
[ "$(count "LIST_CLOSED")" -gt "$c" ] || fail "Senderliste: ▶ ▶ geht nicht zurück zum laufenden Sender"
o=$(count "LIST_OPEN"); sleep 2
[ "$(count "LIST_OPEN")" -eq "$o" ] || fail "Senderliste: nach ▶ ▶ ging die Liste wieder auf"

log "== Test 2: Server schickt keine Daten mehr (tote Verbindung)"
channel 2
wait_for "FIRST_FRAME Test 2" 1 60
# tote Verbindung: entweder der Wächter greift oder (Wächter: Vorrat leer, 5 s ohne Fortschritt) wird nahtlos neu verbunden
wait_re "WATCHDOG starved Test 2|TRANSITION Test 2" 50
picture_back "Test 2" 30 && shot "test2-wieder-da"

log "== Test 3: Bild bleibt stehen, Ton läuft weiter (Bild hört 15 s nach Start auf)"
w=$(count "WATCHDOG")
channel 3
wait_for "FIRST_FRAME Test 3" 1 60
# spätestens ~15 s Bild + 12 s Erkennung → Neustart
wait_for "WATCHDOG" $((w+1)) 35
wait_for "FIRST_FRAME Test 3" 2 30 && shot "test3-wieder-da"
note "Zustand Test 3" "$(ticks | tail -45)"

log "== Test 4: Server trennt die Verbindung"
w=$(count "WATCHDOG")
channel 4
wait_for "FIRST_FRAME Test 4" 1 60
sleep 2
tb=$(ticks | wc -l)  # Lücken erst ab laufendem Bild zählen (nicht die Umschaltzeit)
# Server liefert 3× schnell und trennt nach 15 s: die neue Verbindung kommt erst kurz vor Ende des Vorrats (~3 s vorher,
# sonst liefe dieselbe Szene doppelt) und muss dann nahtlos übernehmen
wait_for "REJOIN Test 4" 1 75
# Übergang kommt erst, wenn der alte Vorrat (bei 3× Lieferung ~30 s) abgespielt ist
wait_for "TRANSITION Test 4" 1 60 && shot "test4-uebergang"
picture_back "Test 4" 10
sleep 5
[ "$(count "ENDED Test 4")" -eq 0 ] || fail "Stream-Ende nicht nahtlos (Notlösung mit Neustart gebraucht)"
[ "$(count "WATCHDOG")" -eq "$w" ] || fail "Nach Stream-Ende musste der Wächter eingreifen"
g=$(max_gap "$tb")
note "Test 4 Übergang" "längste Lücke ohne Bild: ${g} s"
[ "$g" -le 1 ] || fail "Übergang nach Stream-Ende nicht flüssig: ${g} s ohne Bild"

log "== Test 4b: Zeitsprung im Stream (Bildzeit springt 60 s vor, Ton läuft weiter)"
channel 5
wait_for "FIRST_FRAME Test 5" 1 60
# 15 s normal, dann Zeitsprung → spätestens nach ~3 s Erkennung neu synchronisieren, Bild wieder da
# je nach Zeitpunkt meldet der Player „läuft“ (Zeitsprung) oder „puffert“ (keine verwertbaren Daten) – beides muss schnell greifen
wait_re "WATCHDOG (jump|starved) Test 5" 35
wait_for "FIRST_FRAME Test 5" 2 15 && shot "test4b-nach-zeitsprung"
note "Zustand Test 4b" "$(ticks | tail -25)"
channel 4
sleep 3

log "== Test 4c: Anbieter mit nur 1 Verbindung, trennt alle 20 s – 3 Minuten Dauerlauf"
w=$(count "WATCHDOG"); e=$(count "ENDED")
channel 6
wait_for "FIRST_FRAME Test 6" 1 60
sleep 2
tb=$(ticks | wc -l)  # Lücken erst ab laufendem Bild zählen (nicht die Umschaltzeit)
sleep 180
t=$(count "TRANSITION Test 6")
g=$(max_gap "$tb")
note "Test 4c Dauerlauf" "nahtlose Übergänge: $t · längste Lücke ohne Bild: ${g} s · abgelehnte Verbindungen werden schnell neu versucht"
[ "$t" -ge 4 ] || fail "Dauerlauf: zu wenige nahtlose Neuverbindungen ($t)"
[ "$g" -le 1 ] || fail "Dauerlauf: ${g} s ohne Bild"
[ "$(count "WATCHDOG")" -eq "$w" ] || fail "Dauerlauf: Wächter musste eingreifen"
[ "$(count "ENDED")" -eq "$e" ] || fail "Dauerlauf: Notlösung mit Neustart gebraucht"
shot "test4c-dauerlauf"

log "== Test 4d: zäher Nachschub (nach 12 s nur noch 0,25-fach) – neu verbinden statt lange auf Tröpfchen warten"
curl -s -m 5 http://127.0.0.1:8090/sender-reset >/dev/null || true
ln=$(count "LANGSAM_NEU")
channel 8
wait_for "FIRST_FRAME Test 8" 1 60
sleep 2
tb=$(ticks | wc -l)
sleep 55
g=$(max_gap "$tb")
l=$(( $(count "LANGSAM_NEU") - ln ))
moving=$(ticks | tail -15 | grep -cE 'img=([5-9]|[1-9][0-9])' || true)
note "Test 4d Zäher Nachschub" "neu verbunden: ${l}× · längste Lücke ohne Bild: ${g} s (ohne Neuverbinden 8–16 s) · Bild am Ende: ${moving}/15 s · $(qa | grep -E 'LANGSAM|NEUVERBINDEN|WATCHDOG .*Test 8' | tail -4)"
[ "$l" -ge 1 ] || fail "Zäher Nachschub: nicht neu verbunden"
[ "$g" -le 9 ] || fail "Zäher Nachschub: ${g} s ohne Bild"
[ "$moving" -ge 12 ] || fail "Zäher Nachschub: Bild läuft am Ende nicht flüssig ($moving von 15 s)"
shot "test4d-zaeher-nachschub"

log "== Test 4e: Anbieter sperrt den Sender 20 s lang (HTTP 403) – Wächter wartet, Hinweis in der Ecke, Bild kommt gleich danach"
curl -s -m 5 http://127.0.0.1:8090/sender-reset >/dev/null || true
w=$(count "WATCHDOG")
channel 9
wait_for "ABGELEHNT HTTP 403 Test 9" 1 25 && shot "test4e-gesperrt-hinweis"
wait_for "FIRST_FRAME Test 9" 1 45
zt=$(qa | grep -o "ZAPTIME [0-9]* Test 9" | tail -1 | awk '{print $2}')
wait_for "ABGELEHNT_ENDE" 1 10
note "Test 4e Gesperrt" "Bild nach ${zt:-?} ms (Sperre 20 s) · Anfragen beim Server: $(grep -c 'reject: abgelehnt' qa-server.log 2>/dev/null || echo ?) · $(qa | grep -E 'ABGELEHNT|ERROR .*Test 9' | tail -3)"
[ "$(count "WATCHDOG")" -eq "$w" ] || fail "Gesperrter Sender: Wächter griff trotzdem ein"
[ "${zt:-99999}" -le 26000 ] || fail "Gesperrter Sender: Bild erst nach ${zt:-?} ms (Sperre endete nach 20 s)"
# Test 5 beginnt wie bisher bei Sender 6
channel 6
sleep 3

log "== Test 5: schnelles Zappen (20× hoch/runter), danach muss Test 1 laufen"
T5=$(adb shell date +%H:%M:%S | tr -d '\r')
for i in $(seq 1 10); do adb shell input keyevent KEYCODE_DPAD_UP; adb shell input keyevent KEYCODE_DPAD_DOWN; done
sleep 3
n=$(count "FIRST_FRAME Test 1")
channel 1
wait_for "FIRST_FRAME Test 1" $((n+1)) 60 && shot "test5-nach-zappen"
sleep 20
alive || fail "App nach dem Zappen nicht mehr da"

BASE_GAP=$(beat_gap "$T5"); log "Herzschlag beim normalen Zappen (Vergleichswert): ${BASE_GAP} s"
note "Herzschlag Zappen" "längste Lücke beim normalen Zappen: ${BASE_GAP} s"
log "== Test 5b: Umschaltzeit messen (10× zwischen zwei normalen Sendern)"
z0=$(count "ZAPTIME")
for i in $(seq 1 5); do
  channel 7; wait_for "ZAPTIME" $((z0+1)) 30 >/dev/null; z0=$(count "ZAPTIME"); sleep 4
  channel 1; wait_for "ZAPTIME" $((z0+1)) 30 >/dev/null; z0=$(count "ZAPTIME"); sleep 4
done
vals=$(qa | grep -o "ZAPTIME [0-9]*" | tail -10 | awk '{print $2}' | sort -n)
n=$(echo "$vals" | grep -c . || true)
if [ "$n" -ge 6 ]; then
  med=$(echo "$vals" | awk '{a[NR]=$1} END{print a[int((NR+1)/2)]}')
  mx=$(echo "$vals" | tail -1)
  base=$(cat .github/qa/zap_baseline.txt 2>/dev/null | tr -dc 0-9)
  # Grenze: höchstens 0,5 s im Median (Ziel ~0,3 s; der Emulator ist etwas langsamer als ein echtes Gerät)
  limit=500
  note "Umschaltzeit" "Median ${med} ms · langsamster ${mx} ms · Messungen: $(echo $vals | tr '\n' ' ') · Grenze ${limit} ms (Basis ${base:-keine})"
  [ "$med" -le "$limit" ] || fail "Umschalten zu langsam: Median ${med} ms (Grenze ${limit} ms)"
  run=$(qa | grep -o "ZAPLAUF [0-9]*" | tail -10 | awk '{print $2}' | sort -n)
  rmed=$(echo "$run" | awk 'NF{a[++n]=$1} END{if(n) print a[int((n+1)/2)]; else print "-"}')
  note "Bild läuft" "Median ${rmed} ms bis Bild und Ton laufen · Messungen: $(echo $run | tr '\n' ' ') · Planung fest: $(qa | grep -o "PLANUNG_FEST [A-Za-z]*" | tail -1)"
else
  fail "Umschaltzeit: zu wenige Messungen ($n)"
fi

log "== Test 6: Lippensynchron +3000 ms (2000 allgemein + 1000 Sender, Ton später) – Bild darf nicht stehen bleiben"
adb shell am force-stop $PKG
sleep 2
w=$(count "WATCHDOG")
n=$(count "FIRST_FRAME Test 1")
adb shell am start -W -n $PKG/.MainActivity --es aze_test_playlist "http://10.0.2.2:8090/list.m3u" --ei aze_test_audio_delay 2000 --es aze_test_channel_delay_url "http://10.0.2.2:8090/ok.ts" --ei aze_test_channel_delay 1000
wait_for "FIRST_FRAME Test 1" $((n+1)) 90
sleep 40
w2=$(count "WATCHDOG")
[ "$w2" -eq "$w" ] || fail "Lippensynchron: Wächter musste $((w2-w))× neu starten (Bild blieb stehen)"
# in den letzten 10 Sekunden müssen laufend Bilder kommen
moving=$(ticks | tail -10 | grep -cE 'img=([5-9]|[1-9][0-9])' || true)
[ "$moving" -ge 8 ] || fail "Lippensynchron: Bild steht (nur $moving von 10 Sekunden mit Bildern) – $(ticks | tail -12 | awk '{o=$2; for(i=6;i<=NF;i++) if ($i ~ /^(st|img|pos|buf|starved)=/) o=o" "$i; printf "%s | ", o}')"
note "Zustand Test 6" "$(ticks | tail -25)"
shot "test6-lippensynchron"
adb shell am force-stop $PKG
adb shell am start -W -n $PKG/.MainActivity --ei aze_test_audio_delay 0 --es aze_test_channel_delay_url "http://10.0.2.2:8090/ok.ts" --ei aze_test_channel_delay 0
sleep 5

log "== Test 7: Zwischenspeicher leeren, während ein Sender läuft"
adb shell am force-stop $PKG
sleep 2
n=$(count "FIRST_FRAME")
adb shell am start -W -n $PKG/.MainActivity --ez aze_test_clear_cache true
wait_for "CACHE_CLEARED" 1 60
sleep 15
alive || fail "App nach dem Leeren des Zwischenspeichers nicht mehr da"
[ "$(count FIRST_FRAME)" -gt "$n" ] || fail "Nach dem Leeren kein Bild"
shot "test7-nach-leeren"

log "== Test 8: Multi-View mit zwei Sendern gleichzeitig"
adb shell am force-stop $PKG
sleep 2
logclear
adb shell am start -W -n $PKG/.MainActivity --ez aze_test_multiview true
wait_for "MV_FIRST_FRAME 0" 1 90
wait_for "MV_FIRST_FRAME 1" 1 60
# Bild 2 = „Test 4 Abbruch“: Server beendet den Stream nach 15 s → Bild muss sich OHNE Wächter selbst erholen
wait_for "MV_REJOIN 1" 1 75
wait_for "MV_TRANSITION 1 Test 4" 1 60
sleep 5
[ "$(count "MV_ENDED 1")" -eq 0 ] || fail "Multi-View: Stream-Ende nicht nahtlos (Notlösung mit Neustart gebraucht)"
[ "$(count "MV_WATCHDOG 1")" -eq 0 ] || fail "Multi-View: nach Stream-Ende musste der Wächter eingreifen (Neuverbindung zu langsam)"
# Bild 2 wählen und über die Senderauswahl (OK → Gruppe → Sender) einen anderen Sender setzen
adb shell input keyevent KEYCODE_DPAD_RIGHT
sleep 1
n=$(count "MV_FIRST_FRAME 1")
adb shell input keyevent KEYCODE_DPAD_CENTER
sleep 2
adb shell input keyevent KEYCODE_DPAD_CENTER
sleep 2
adb shell input keyevent KEYCODE_DPAD_DOWN
adb shell input keyevent KEYCODE_DPAD_DOWN
sleep 1
adb shell input keyevent KEYCODE_DPAD_CENTER
# ▼▼ in der Senderliste: dritter Sender der Gruppe („Test 3“) muss gewählt werden – prüft, dass die Pfeiltasten in der Liste wirken
wait_for "MV_FIRST_FRAME 1 Test 3" 1 40 || fail "Multi-View-Senderauswahl: Pfeiltasten wirken nicht (falscher Sender gewählt)"
shot "test8-nach-auswahl"
# Das Bild OHNE Ton (Bild 1, nachdem Bild 2 gewählt ist) muss weiterlaufen – kein Wächter-Neustart in 40 s
w=$(count "MV_WATCHDOG 0")
sleep 40
[ "$(count "MV_WATCHDOG 0")" -eq "$w" ] || fail "Multi-View: Bild ohne Ton blieb stehen (Wächter musste neu starten)"
[ "$(count "MV_AUDIO 0 aus")" -ge 1 ] || fail "Multi-View: Bild 1 hat seine Tonspur nicht abgegeben"
adb shell input keyevent KEYCODE_MENU
sleep 10
alive || fail "App nach Multi-View nicht mehr da"
shot "test8-multiview"
adb shell input keyevent KEYCODE_BACK
sleep 3
alive || fail "App nach Verlassen von Multi-View nicht mehr da"

log "== Test 9: Senderliste verwalten – Gruppe von ganz unten nach ganz oben verschieben (Liste muss mitscrollen)"
# frischer Emulator ist noch im Touch-Modus: dort gibt es keine Markierung und die erste Taste schaltet nur um
adb shell input keyevent KEYCODE_DPAD_DOWN; sleep 1
adb shell am start -S -n $PKG/.MainActivity --ez aze_test_listeditor true >/dev/null
sleep 6
wait_for "SORT_OPEN" 1 30 || fail "Senderliste verwalten ging nicht auf"
sleep 2
for i in $(seq 1 30); do adb shell input keyevent KEYCODE_DPAD_DOWN; done
sleep 1
adb shell input keyevent --longpress KEYCODE_DPAD_CENTER
sleep 2
wait_for "SORT_START" 1 10 || fail "Sortieren: langes OK hat das Verschieben nicht gestartet"
for i in $(seq 1 30); do adb shell input keyevent KEYCODE_DPAD_UP; done
sleep 1
adb shell input keyevent KEYCODE_DPAD_CENTER
sleep 2
shot "test9-sortiert"
note "Sortieren" "$(qa | grep -E "SORT_" | head -8; echo ...; qa | grep -E "SORT_" | tail -8; echo; qa | grep -vE "TICK|SORT_" | tail -6)"
qhas "SORT_END .* 0$" || fail "Sortieren: Gruppe kam nicht ganz nach oben (Fokus verloren / Liste scrollt nicht mit)"

log "== Test 9b: Sender von ganz unten nach ganz oben verschieben (Gruppe „Viele Sender“, 35 Sender)"
# die eben nach oben verschobene Gruppe ist „Viele Sender“ und hat den Fokus → ▶ zu ihren Sendern
for i in 1 2 3; do
  [ "$(count "SORT_CH_FOCUS")" -ge 1 ] && break
  adb shell input keyevent KEYCODE_DPAD_RIGHT; sleep 1
done
wait_for "SORT_CH_FOCUS" 1 5 || fail "Sortieren: ▶ kommt nicht zu den Sendern"
for i in $(seq 1 40); do adb shell input keyevent KEYCODE_DPAD_DOWN; done
# langsamer Emulator verschluckt bei 40 schnellen Tasten manchmal welche – noch ein paar mit Pause hinterher
sleep 1; for i in $(seq 1 8); do adb shell input keyevent KEYCODE_DPAD_DOWN; sleep 0.3; done
sleep 1
adb shell input keyevent --longpress KEYCODE_DPAD_CENTER
sleep 2
wait_for "SORT_CH_START" 1 10 || fail "Sortieren: langes OK auf dem Sender hat das Verschieben nicht gestartet"
qhas "SORT_CH_START .* 34$" || fail "Sortieren: ▼ kam nicht bis zum letzten Sender"
for i in $(seq 1 40); do adb shell input keyevent KEYCODE_DPAD_UP; done
sleep 1
adb shell input keyevent KEYCODE_DPAD_CENTER
sleep 2
shot "test9b-sender-sortiert"
note "Sender sortieren" "$(qa | grep -E "SORT_(LAYOUT|RIGHT|CH_START|CH_END|CH_FOCUS 0)|BRING" | tail -12)"
qhas "SORT_CH_END .* 0$" || fail "Sortieren: Sender kam nicht ganz nach oben (Fokus verloren / Liste scrollt nicht mit)"
alive || fail "App nach dem Sortieren nicht mehr da"

hang_check "Sortieren"

log "== Test 10: Filme & Serien mit Test-Anbieter (3000 Filme, 600 Serien) – Cover, Cover-Vorrat, keine Hänger"
T10=$(adb shell date +%H:%M:%S | tr -d '\r')
adb shell am start -S -n $PKG/.MainActivity --es aze_test_xtream "http://10.0.2.2:8090" --ez aze_test_vod true >/dev/null
wait_for "VOD_CAT" 1 60 || fail "Filme: erste Kategorie kam nicht"
T10=$(adb shell date +%H:%M:%S | tr -d '\r')   # ab hier: Filme sind offen (App-Start zählt nicht)
sleep 15
shot "test10-filme"
# Zugang laut Anbieter (Ablaufdatum wie bei TiviMate): Test-Anbieter meldet „in 109 Tagen“, 1 von 2 Verbindungen
wait_re "ZUGANG .*Gültig bis" 30 >/dev/null || fail "Zugang: Ablaufdatum des Test-Anbieters nicht abgefragt ($(qa | grep ZUGANG | tail -1))"
note "Zugang" "$(qa | grep "ZUGANG" | tail -1)"
qa | grep "ZUGANG" | tail -1 | grep -q "noch 10[89] Tage · Verbindungen 1 von 2" || fail "Zugang: falsch angezeigt – $(qa | grep ZUGANG | tail -1)"
c=$(qa | grep -c "COVER " || true)
note "Filme" "$(qa | grep -E "VOD_|COVER" | head -20)"
[ "$(count "VOD_CAT_ERROR")" -eq 0 ] || fail "Filme: Kategorie konnte nicht geladen werden"
# durch die Kategorien und das Raster blättern
for i in 1 2 3 4 5; do adb shell input keyevent KEYCODE_DPAD_DOWN; sleep 1; done
# Kategorie mit Filmen? Sonst eine weiter (frisch gestartet ist „Zuletzt gesehen“ leer) – dann ▶ ins Raster
for i in 1 2 3; do
  adb shell input keyevent KEYCODE_DPAD_RIGHT; sleep 1.5
  qa | grep -o "FOCUS .*" | tail -1 | grep -q "^FOCUS V " && break
  adb shell input keyevent KEYCODE_DPAD_LEFT; sleep 0.8; adb shell input keyevent KEYCODE_DPAD_DOWN; sleep 1
done
for i in $(seq 1 15); do adb shell input keyevent KEYCODE_DPAD_DOWN; sleep 0.15; done
sleep 3
alive || fail "Filme: App nach dem Blättern nicht mehr da"
hang_check "Filme blättern" "$T10"
# Eigene Suche nur in Filmen: ◀ zurück in die Kategorien, ▲ bis ganz oben zur Suchzeile, OK, tippen, Enter
nf=$(count "FOCUS VOD_SUCHE"); ns=$(count "VOD_SEARCH")
adb shell input keyevent KEYCODE_DPAD_LEFT; sleep 1
for i in $(seq 1 14); do
  [ "$(count "FOCUS VOD_SUCHE")" -gt "$nf" ] && break
  # im Menü gelandet (◀ zu weit): ▶ zurück in die Kategorien
  if qa | grep -o "FOCUS .*" | tail -1 | grep -q "^FOCUS M "; then adb shell input keyevent KEYCODE_DPAD_RIGHT; sleep 1; continue; fi
  adb shell input keyevent KEYCODE_DPAD_UP; sleep 0.7
done
if [ "$(count "FOCUS VOD_SUCHE")" -gt "$nf" ]; then
  adb shell input keyevent KEYCODE_DPAD_CENTER; sleep 2
  nv=$(count "VOD_VORSCHLAG")
  adb shell input text "kahramanmaras"; sleep 2
  # Aziz 11.12.: Vorschläge schon beim Tippen
  [ "$(count "VOD_VORSCHLAG")" -gt "$nv" ] || fail "Filme-Suche: keine Vorschläge beim Tippen"
  note "Vorschläge" "$(qa | grep -o 'VOD_VORSCHLAG .*' | tail -1)"
  shot "test10-suche-vorschlaege"
  adb shell input keyevent KEYCODE_ENTER
  # Enter übernimmt (Tastatur „Fertig“); sonst ▼ auf „Übernehmen“ und OK
  for i in $(seq 1 10); do [ "$(count "VOD_SEARCH")" -gt "$ns" ] && break; sleep 1; done
  if [ "$(count "VOD_SEARCH")" -le "$ns" ]; then
    adb shell input keyevent KEYCODE_DPAD_DOWN; sleep 1; adb shell input keyevent KEYCODE_DPAD_CENTER
  fi
  wait_for "VOD_SEARCH" $((ns+1)) 40 >/dev/null
  sleep 3; shot "test10-filme-suche"
  hit=$(qa | grep "VOD_SEARCH" | tail -1)
  note "Filme-Suche" "$hit"
  # „kahramanmaras“ (ohne ş) findet genau „Der Schatz von Kahramanmaraş“
  echo "$hit" | grep -q " 1 Treffer (Filme" || fail "Filme-Suche: erwartet genau 1 Treffer – $hit"
  # Aziz 11.12.: Suche als ganze Seite – Treffer öffnen, Zurück landet wieder in der Suche auf dem Cover,
  # erst das nächste Zurück beendet die Suche
  sleep 1; qa | grep -o "FOCUS .*" | tail -1 | grep -q "^FOCUS V 1$" || adb shell input keyevent KEYCODE_DPAD_DOWN
  sleep 1; nw=$(count "VOD_SUCHSEITE wieder")
  adb shell input keyevent KEYCODE_DPAD_CENTER; sleep 3; shot "test10-suche-details"
  adb shell input keyevent KEYCODE_BACK; sleep 3
  if [ "$(count "VOD_SUCHSEITE wieder")" -gt "$nw" ]; then
    qa | grep -o "FOCUS .*" | tail -1 | grep -q "^FOCUS V 1$" || fail "Suche: nach Zurück aus den Details nicht auf dem Treffer ($(qa | grep -o 'FOCUS .*' | tail -1))"
    shot "test10-suche-zurueck"
  else fail "Suche: Zurück aus den Details landet nicht wieder in der Suche ($(qa | grep -E 'VOD_SUCHSEITE|FOCUS ' | tail -3 | tr '\n' ' '))"; fi
  # Aziz 21.12.: Film aus der Suche ansehen (Abspielen) und zurück – wieder in der Suche auf demselben Film
  nw=$(count "VOD_SUCHSEITE wieder"); nf=$(count "FIRST_FRAME")
  adb shell input keyevent KEYCODE_DPAD_CENTER; sleep 3          # Details
  adb shell input keyevent KEYCODE_DPAD_CENTER                   # Abspielen
  for i in $(seq 1 15); do [ "$(count "FIRST_FRAME")" -gt "$nf" ] && break; sleep 1; done
  [ "$(count "FIRST_FRAME")" -gt "$nf" ] || note "Suche" "Film aus der Suche: kein Bild (Abspielen nicht markiert?)"
  sleep 2
  for i in 1 2 3; do [ "$(count "VOD_SUCHSEITE wieder")" -gt "$nw" ] && break; adb shell input keyevent KEYCODE_BACK; sleep 3; done
  if [ "$(count "VOD_SUCHSEITE wieder")" -gt "$nw" ]; then
    qa | grep -o "FOCUS .*" | tail -1 | grep -q "^FOCUS V 1$" || fail "Suche: nach dem Film nicht auf dem Treffer ($(qa | grep -o 'FOCUS .*' | tail -1))"
  else fail "Suche: nach dem Film aus der Suche nicht wieder in der Suche ($(qa | grep -E 'VOD_SUCHSEITE|FOCUS ' | tail -3 | tr '\n' ' '))"; fi
  nz=$(count "VOD_SUCHSEITE zu")
  adb shell input keyevent KEYCODE_BACK; sleep 2   # Suche beenden
  [ "$(count "VOD_SUCHSEITE zu")" -gt "$nz" ] || fail "Suche: zweites Zurück beendet die Suche nicht"
  # Aziz 07.12.: OK lang auf einer Kategorie = „Kategorie ausblenden?“ (Rückfrage, Abbrechen vorgewählt) – keine Suche mehr
  # Markierung in die Kategorien (steht sie auf einem Cover: ◀ öffnet die Kategorien-Leiste)
  for i in 1 2 3; do qa | grep -o "FOCUS .*" | tail -1 | grep -qE "^FOCUS (K |VOD_SUCHE)" && break; adb shell input keyevent KEYCODE_DPAD_LEFT; sleep 1.5; done
  for i in 1 2 3 4 5 6 7; do qa | grep -o "FOCUS .*" | tail -1 | grep -qE "^FOCUS K [^↺▶★✦⬇]" && break; adb shell input keyevent KEYCODE_DPAD_DOWN; sleep 1; done
  na=$(count "AUSBLENDEN_FRAGE Kategorie")
  adb shell input keyevent --longpress KEYCODE_DPAD_CENTER; sleep 2
  shot "test10-kategorie-ausblenden-frage"
  if [ "$(count "AUSBLENDEN_FRAGE Kategorie")" -gt "$na" ]; then
    [ "$(qa | grep -o 'FOCUS .*' | tail -1)" = "FOCUS Abbrechen" ] || fail "Ausblenden-Rückfrage: „Abbrechen“ ist nicht vorgewählt ($(qa | grep -o 'FOCUS .*' | tail -1))"
    nh=$(count "KATEGORIE_AUSGEBLENDET")
    adb shell input keyevent KEYCODE_DPAD_CENTER; sleep 2   # Abbrechen
    [ "$(count "KATEGORIE_AUSGEBLENDET")" -eq "$nh" ] || fail "Ausblenden-Rückfrage: „Abbrechen“ hat trotzdem ausgeblendet"
    # die Kategorie bleibt hinter dem Fenster markiert (kein neues FOCUS) – ▼ muss zur nächsten Kategorie gehen
    adb shell input keyevent KEYCODE_DPAD_DOWN; sleep 1.2
    qa | grep -o "FOCUS .*" | tail -1 | grep -q "^FOCUS K " || fail "Nach „Abbrechen“ keine Markierung in den Kategorien ($(qa | grep -o 'FOCUS .*' | tail -1))"
  else fail "Filme: OK lang auf einer Kategorie fragt nicht „ausblenden?“ ($(qa | grep -E 'FOCUS |KATEGORIE_EIGENE' | tail -2 | tr '\n' ' '))"; fi
else
  fail "Filme-Suche: Suchzeile über den Kategorien nicht erreichbar ($(qa | grep -E 'FOCUS ' | tail -2 | tr '\n' ' '))"
fi
# Aziz 22.12.: Filme → Einstellungen → Zurück = wieder in Filme (nicht im Fernsehen)
nk=$(count "VOD_STELLE_WIEDER")
for i in 1 2 3; do qa | grep -o "FOCUS .*" | tail -1 | grep -q "^FOCUS M " && break; adb shell input keyevent KEYCODE_BACK; sleep 1.5; done
if focus_to "M Einstellungen" KEYCODE_DPAD_DOWN 12; then
  np=$(count "SET_PANE")
  adb shell input keyevent KEYCODE_DPAD_CENTER; sleep 2.5
  if [ "$(count "SET_PANE")" -le "$np" ]; then for d in 0 0 0 0; do adb shell input keyevent KEYCODE_$d; sleep 0.4; done; sleep 2; fi
  [ "$(count "SET_PANE")" -gt "$np" ] || fail "Filme → Einstellungen: gehen nicht auf"
  adb shell input keyevent KEYCODE_BACK
  for i in $(seq 1 10); do [ "$(count "VOD_STELLE_WIEDER")" -gt "$nk" ] && break; sleep 0.5; done
  [ "$(count "VOD_STELLE_WIEDER")" -gt "$nk" ] || fail "Filme → Einstellungen → Zurück landet nicht wieder in Filme ($(qa | grep -E 'SET_|FOCUS ' | tail -3 | tr '\n' ' '))"
  sleep 2; shot "test10-filme-nach-einstellungen"
else fail "Rückkehr: Einstellungen im Filme-Menü nicht erreichbar ($(qa | grep -o 'FOCUS .*' | tail -1))"; fi
# zurück zum Fernsehen: der Cover-Vorrat füllt sich jetzt im Hintergrund – Umschalten muss trotzdem flüssig bleiben
T10b=$(adb shell date +%H:%M:%S | tr -d '\r')
for i in 1 2 3 4; do adb shell input keyevent KEYCODE_BACK; sleep 2; done
adb shell am start -n $PKG/.MainActivity >/dev/null; sleep 2
for i in $(seq 1 8); do adb shell input keyevent KEYCODE_CHANNEL_UP; sleep 2; done
sleep 30
alive || fail "Cover-Vorrat: App nicht mehr da"
hang_check "Fernsehen während Cover-Vorrat" "$T10b"
note "Cover-Vorrat" "$(qa | grep -E "COVER_STOCK|VOD_ALL" | tail -5)"

log "== Test 10c: Filme & Serien – Neu hinzugefügt, Weiterschauen, Merkliste, Trailer, nächste Folge"
# Knopf sichtbar? (letzte gemeldete Position, mindestens 20 Pixel zu sehen) – hier schon nötig, nicht erst ab Test 14
pos_visible() {
  local l v; l=$(qa | grep -F -e "POS $1|" | sed 's/.*AzeQA[^:]*: //' | tail -1)
  case "$l" in "POS $1|"*) v=$(echo "$l" | cut -d'|' -f4); [ "${v:-0}" -ge 20 ] ;; *) return 1 ;; esac
}
# sucht Knopf $1 in den Film-Details mit den Pfeiltasten (auf schmalen Bildschirmen brechen die Knöpfe um)
# Seit 1.0.338 wechseln ▲/▼ am Rand der Details zum vorigen/nächsten Film und ◀ geht zur Übersicht – blind drücken
# geht also nicht mehr. Deshalb nach Lage: Ziel tiefer → ▼, höher → ▲, gleiche Zeile → ▶ bzw. ◀ (dann gibt es dort
# sicher einen Nachbarn). Lage = Mitte aus der letzten POS-Zeile.
pos_xy() { qa | grep -F -e "POS $1|" | sed 's/.*AzeQA[^:]*: //' | tail -1 | cut -d'|' -f2,3 | tr '|' ' '; }
focus_btn() {
  local want="$1" i cur t c tx ty cx cy k
  for i in $(seq 1 12); do
    cur=$(qa | grep -o "FOCUS .*" | tail -1 | sed 's/^FOCUS //')
    [ "$cur" = "$want" ] && return 0
    t=$(pos_xy "$want"); c=$(pos_xy "$cur")
    if [ -z "$t" ] || [ -z "$c" ]; then k=RIGHT
    else
      tx=${t% *}; ty=${t#* }; cx=${c% *}; cy=${c#* }
      if [ $((ty - cy)) -gt 20 ]; then k=DOWN
      elif [ $((cy - ty)) -gt 20 ]; then k=UP
      elif [ "$tx" -gt "$cx" ]; then k=RIGHT
      else k=LEFT; fi
    fi
    adb shell input keyevent KEYCODE_DPAD_$k; sleep 0.9
  done
  [ "$(qa | grep -o "FOCUS .*" | tail -1)" = "FOCUS $want" ]
}
# drückt $2, bis die Markierung auf $1 steht (höchstens $3-mal)
T10c=$(adb shell date +%H:%M:%S | tr -d '\r')
c=$(count "VOD_CAT")
adb shell am start -S -n $PKG/.MainActivity --es aze_test_xtream "http://10.0.2.2:8090" --ez aze_test_vod true >/dev/null
wait_for "VOD_CAT" $((c+1)) 60 >/dev/null; sleep 3
# ▲ aus der ersten Kategorie: „Neu hinzugefügt“ (die neuesten 200, neueste zuerst)
if focus_to "K ✦ Neu hinzugefügt" KEYCODE_DPAD_UP 3; then
  wait_for "VOD_CAT ✦ Neu hinzugefügt" 1 40 >/dev/null
  note "Neu hinzugefügt" "$(qa | grep "VOD_CAT ✦" | tail -1)"
  qa | grep "VOD_CAT ✦ Neu hinzugefügt" | tail -1 | grep -q "Neu hinzugefügt 200 in" || fail "Neu hinzugefügt: erwartet 200 Filme – $(qa | grep "VOD_CAT ✦" | tail -1)"
  sleep 2; shot "test10c-neu-hinzugefuegt"
else fail "Neu hinzugefügt: Kategorie fehlt über den Anbieter-Kategorien ($(qa | grep -o 'FOCUS .*' | tail -2 | tr '\n' ' '))"; fi
# Film öffnen, abspielen, auf 20 % springen (1:12 von 6:00) und zurück → steht in „Weiterschauen“
adb shell input keyevent KEYCODE_DPAD_RIGHT; sleep 1
adb shell input keyevent KEYCODE_DPAD_CENTER; sleep 3
if wait_for "FOCUS Abspielen" 1 15 >/dev/null; then
  sleep 1; shot "test10c-film-details"
  pos_visible "Trailer" || fail "Trailer: Knopf fehlt in den Film-Details (Anbieter liefert einen Trailer)"
  pos_visible "Vormerken" || fail "Merkliste: Knopf „Vormerken“ fehlt in den Film-Details"
  qhas "POS DETAIL_RES " || fail "Details: keine Auflösung (Anbieter liefert 1920×800)"
  nres=$(count "POS DETAIL_RES 270p")
  np=$(count "VOD_READY")
  adb shell input keyevent KEYCODE_DPAD_CENTER
  wait_for "VOD_READY" $((np+1)) 40 >/dev/null
  note "Film läuft" "$(qa | grep -E "VOD_PLAY|VOD_READY" | tail -2 | tr '\n' ' ')"
  # Auflösung (Aziz 08.12.): beim Start oben in der Leiste neben dem Titel, danach in den Details
  if wait_for "VOD_AUFLOESUNG" 1 10 >/dev/null; then
    note "Film-Auflösung" "$(qa | grep -E "VOD_AUFLOESUNG|POS VOD_RES" | tail -2 | tr '\n' ' ')"
    qhas "POS VOD_RES" || fail "Film: Auflösung steht beim Start nicht in der Leiste"
    note "Film-Angaben" "$(qa | grep -o 'POS VOD_INFO [^|]*' | tail -1)"
    shot "test10c-film-aufloesung"
  fi
  sleep 2; adb shell input keyevent KEYCODE_2; sleep 4; shot "test10c-film-laeuft"
  nw=$(count "WEITERSCHAUEN_NEU")
  for i in 1 2 3; do adb shell input keyevent KEYCODE_BACK; sleep 2; [ "$(count "WEITERSCHAUEN_NEU")" -gt "$nw" ] && break; done
  [ "$(count "WEITERSCHAUEN_NEU")" -gt "$nw" ] || fail "Weiterschauen: angefangener Film wurde nicht aufgenommen ($(qa | grep -E 'WEITERSCHAUEN|VOD_' | tail -3 | tr '\n' ' '))"
  sleep 2
  qhas "POS Weiterschauen ab" || fail "Weiterschauen: Knopf „Weiterschauen ab …“ fehlt nach dem Zurückkommen"
  # gemessen (Testfilm 480×270) geht vor der Anbieter-Angabe
  [ "$(count "POS DETAIL_RES 270p")" -gt "$nres" ] || fail "Details: gemessene Auflösung fehlt nach dem Abspielen ($(qa | grep -E 'VOD_AUFLOESUNG|DETAIL_RES' | tail -2 | tr '\n' ' '))"
  note "Details-Auflösung" "$(qa | grep -o 'POS DETAIL_RES [^|]*' | tail -1)"
  # Trailer (YouTube) öffnen und mit Zurück schließen
  if focus_btn "Trailer"; then
    nt=$(count "TRAILER "); nl=$(count "TRAILER_LAEUFT")
    adb shell input keyevent KEYCODE_DPAD_CENTER; sleep 3
    [ "$(count "TRAILER ")" -gt "$nt" ] || fail "Trailer: OK auf „Trailer“ öffnet nichts"
    # beim Laden zeigt er seit 19.12. den Ladekreis statt des Hinweises
    pos_visible "TRAILER HINWEIS" || pos_visible "TRAILER LADEKREIS" || fail "Trailer: Trailer-Bildschirm kam nicht"
    # läuft das Video? (braucht YouTube im Emulator – fehlt das, nur ein Hinweis)
    # (wait_for zählt ein Ausbleiben als Fehler – hier soll es nur ein Hinweis sein)
    for i in $(seq 1 16); do [ "$(count "TRAILER_LAEUFT")" -gt "$nl" ] && break; sleep 1; done
    if [ "$(count "TRAILER_LAEUFT")" -gt "$nl" ]; then note "Trailer" "läuft: $(qa | grep TRAILER_LAEUFT | tail -1)"
    else
      # ohne Bild nach 12 s: Hinweis auf die YouTube-App muss da sein
      sleep 2
      [ "$(count "TRAILER_STARTET_NICHT")" -gt 0 ] || [ "$(count "TRAILER_FEHLER")" -gt 0 ] || [ "$(count "TRAILER_NAECHSTER")" -gt 0 ] || fail "Trailer: kein Bild, kein anderer Trailer und kein Hinweis auf die YouTube-App"
      note "Trailer" "kein Video im Emulator (YouTube fehlt dort) – Hinweis „OK = in der YouTube-App öffnen“ erscheint: $(qa | grep -E 'TRAILER_FEHLER|TRAILER_STARTET|TRAILER_NAECHSTER|TRAILER_KANDIDATEN' | tail -2 | tr '\n' ' ')"
    fi
    sleep 2; shot "test10c-trailer"
    adb shell input keyevent KEYCODE_BACK; sleep 3
    qa | grep -o "FOCUS .*" | tail -1 | grep -q "^FOCUS Weiterschauen ab" || fail "Trailer: nach Zurück steht die Markierung nicht wieder auf „Weiterschauen ab …“ ($(qa | grep -o 'FOCUS .*' | tail -1))"
  else fail "Trailer: Knopf mit der Fernbedienung nicht erreichbar ($(qa | grep -o 'FOCUS .*' | tail -2 | tr '\n' ' '))"; fi
  # Vormerken
  nm=$(count "MERKLISTE_NEU")
  if focus_btn "Vormerken"; then
    adb shell input keyevent KEYCODE_DPAD_CENTER; sleep 2
    [ "$(count "MERKLISTE_NEU")" -gt "$nm" ] || fail "Merkliste: „Vormerken“ hat nichts gemerkt"
    shot "test10c-vorgemerkt"
  else fail "Merkliste: „Vormerken“ mit der Fernbedienung nicht erreichbar ($(qa | grep -o 'FOCUS .*' | tail -2 | tr '\n' ' '))"; fi
  adb shell input keyevent KEYCODE_BACK; sleep 3
  qhas "POS K ▶ Weiterschauen|" || fail "Weiterschauen: Reihe steht nicht oben in den Kategorien"
  qhas "POS K ★ Merkliste|" || fail "Merkliste: Kategorie steht nicht oben"
  shot "test10c-eigene-listen"
  # Menütaste auf dem Cover entfernt den Eintrag (erst Merkliste, dann Weiterschauen)
  adb shell input keyevent KEYCODE_DPAD_LEFT; sleep 1
  # Rundlauf (12.12.): erst ▼ (Merkliste steht unter „Neu“), ▲ liefe oben herum ans Ende der Liste
  if focus_to "K ★ Merkliste" KEYCODE_DPAD_DOWN 6 || focus_to "K ★ Merkliste" KEYCODE_DPAD_UP 8; then
    sleep 2; adb shell input keyevent KEYCODE_DPAD_RIGHT; sleep 1
    ne=$(count "MERKLISTE_ENTFERNT"); adb shell input keyevent KEYCODE_MENU; sleep 2
    [ "$(count "MERKLISTE_ENTFERNT")" -gt "$ne" ] || fail "Merkliste: Menütaste entfernt den Eintrag nicht ($(qa | grep -o 'FOCUS .*' | tail -1))"
  else fail "Merkliste: Kategorie mit der Fernbedienung nicht erreichbar"; fi
  # die Merkliste ist jetzt leer und verschwindet – die Markierung springt auf die Kategorien (sonst ◀ aus den Kacheln)
  sleep 1; qa | grep -o "FOCUS .*" | tail -1 | grep -q "^FOCUS V " && { adb shell input keyevent KEYCODE_DPAD_LEFT; sleep 1; }
  if focus_to "K ▶ Weiterschauen" KEYCODE_DPAD_UP 8; then
    sleep 2; adb shell input keyevent KEYCODE_DPAD_RIGHT; sleep 1; shot "test10c-weiterschauen"
    ne=$(count "WEITERSCHAUEN_ENTFERNT"); adb shell input keyevent KEYCODE_MENU; sleep 2
    [ "$(count "WEITERSCHAUEN_ENTFERNT")" -gt "$ne" ] || fail "Weiterschauen: Menütaste entfernt den Eintrag nicht ($(qa | grep -o 'FOCUS .*' | tail -1))"
  else fail "Weiterschauen: Kategorie mit der Fernbedienung nicht erreichbar ($(qa | grep -o 'FOCUS .*' | tail -2 | tr '\n' ' '))"; fi
else fail "Film-Details: „Abspielen“ bekam keine Markierung ($(qa | grep -o 'FOCUS .*' | tail -2 | tr '\n' ' '))"; fi
# Serie: Folge zu Ende → „Nächste Folge in 10 Sekunden“ → nächste Folge startet; Zurück schließt den Hinweis
c=$(count "VOD_CAT")
adb shell am start -S -n $PKG/.MainActivity --es aze_test_xtream "http://10.0.2.2:8090" --ez aze_test_vod true --ez aze_test_series true >/dev/null
wait_for "VOD_CAT" $((c+1)) 60 >/dev/null; sleep 3
adb shell input keyevent KEYCODE_DPAD_RIGHT; sleep 1
adb shell input keyevent KEYCODE_DPAD_CENTER; sleep 3
if wait_for "FOCUS Staffel 1" 1 15 >/dev/null && focus_to "E 1.1" KEYCODE_DPAD_DOWN 3; then
  nn=$(count "NAECHSTE_FOLGE "); nx=$(count "VOD_NEXT")
  adb shell input keyevent KEYCODE_DPAD_CENTER
  wait_for "NAECHSTE_FOLGE " $((nn+1)) 60 >/dev/null && { sleep 3; shot "test10c-naechste-folge"; }
  wait_for "VOD_NEXT" $((nx+1)) 20 >/dev/null
  note "Nächste Folge" "$(qa | grep -E "VOD_PLAY|NAECHSTE_FOLGE|VOD_NEXT" | tail -4 | tr '\n' ' ')"
  qa | grep "VOD_PLAY" | tail -1 | grep -q "S1 E2" || fail "Nächste Folge: es startete nicht Folge 2 ($(qa | grep VOD_PLAY | tail -1))"
  # am Ende der zweiten Folge: Zurück schließt den Hinweis (zurück zu den Folgen, keine dritte)
  if wait_for "NAECHSTE_FOLGE " $((nn+2)) 60 >/dev/null; then
    na=$(count "NAECHSTE_FOLGE_AB"); nx=$(count "VOD_NEXT")
    adb shell input keyevent KEYCODE_BACK; sleep 12
    [ "$(count "NAECHSTE_FOLGE_AB")" -gt "$na" ] || fail "Nächste Folge: Zurück schließt den Hinweis nicht"
    [ "$(count "VOD_NEXT")" -eq "$nx" ] || fail "Nächste Folge: trotz Zurück startete die nächste Folge"
    shot "test10c-hinweis-zu"
  fi
else fail "Serie: Folgen mit der Fernbedienung nicht erreichbar ($(qa | grep -o 'FOCUS .*' | tail -2 | tr '\n' ' '))"; fi
alive || fail "Filme & Serien: App nicht mehr da"
hang_check "Weiterschauen/Merkliste/Folgen" "$T10c"

log "== Test 10d: Film herunterladen, vom Gerät abspielen, löschen"
T10d=$(adb shell date +%H:%M:%S | tr -d '\r')
c=$(count "VOD_CAT")
adb shell am start -S -n $PKG/.MainActivity --es aze_test_xtream "http://10.0.2.2:8090" --ez aze_test_vod true >/dev/null
wait_for "VOD_CAT" $((c+1)) 60 >/dev/null; sleep 3
adb shell input keyevent KEYCODE_DPAD_RIGHT; sleep 1
adb shell input keyevent KEYCODE_DPAD_CENTER; sleep 3
# Download-Knöpfe stehen hinter Trailer/Vormerken: mit ▶ hinlaufen
dl_btn() { local i; for i in 1 2 3 4 5 6 7; do [ "$(qa | grep -o "FOCUS .*" | tail -1)" = "FOCUS $1" ] && return 0; adb shell input keyevent KEYCODE_DPAD_RIGHT; sleep 0.9; done; focus_btn "$1"; }
if wait_for "FOCUS Abspielen" 1 15 >/dev/null && dl_btn "⬇ Herunterladen"; then
  nf=$(count "DL_FERTIG")
  adb shell input keyevent KEYCODE_DPAD_CENTER; sleep 3; shot "test10d-laedt"
  if wait_for "DL_FERTIG" $((nf+1)) 120 >/dev/null; then
    note "Download" "$(qa | grep -E "DL_NEU|DL_START|DL_FERTIG|DL_NEUVERSUCH|DL_FEHLER" | tail -4)"
    sleep 2; shot "test10d-fertig"
    # vom Gerät abspielen
    nv=$(count "VOD_VOM_GERAET"); nr=$(count "VOD_READY")
    # zurück auf „Abspielen“ (auf dem schmalen Test-Bildschirm stehen die Knöpfe untereinander) – nach Lage, nicht blind
    focus_btn "Abspielen" || fail "Download: „Abspielen“ nicht erreichbar ($(qa | grep -o 'FOCUS .*' | tail -1))"
    adb shell input keyevent KEYCODE_DPAD_CENTER
    wait_for "VOD_READY" $((nr+1)) 30 >/dev/null || fail "Download: geladener Film startet nicht"
    [ "$(count "VOD_VOM_GERAET")" -gt "$nv" ] || fail "Download: Film lief nicht vom Gerät ($(qa | grep -E 'VOD_PLAY|VOD_VOM' | tail -2 | tr '\n' ' '))"
    sleep 3; shot "test10d-vom-geraet"
    for i in 1 2 3; do adb shell input keyevent KEYCODE_BACK; sleep 2; qa | grep -o "FOCUS .*" | tail -1 | grep -qE "^FOCUS (Abspielen|Weiterschauen ab)" && break; done
    # Kategorie „Heruntergeladen“ steht oben (nach Zurück in die Übersicht)
    adb shell input keyevent KEYCODE_BACK; sleep 3
    qhas "POS K ⬇ Heruntergeladen|" || fail "Download: Kategorie „⬇ Heruntergeladen“ fehlt oben"
    shot "test10d-kategorie"
    # Einstellungen → Downloads (eigener Bereich, Aziz 30.11.): Ordner steht da, „Ansehen“ öffnet die Details
    indet=0
    adb shell am start -S -n $PKG/.MainActivity --es aze_test_xtream "http://10.0.2.2:8090" --ez aze_test_settings true >/dev/null; sleep 6
    for i in 1 2 3; do tap "SET Downloads" && break; sleep 1; done
    sleep 2; shot "test10d-einstellungen"
    if [ "$(qa | grep -o "SET_PANE .*" | tail -1)" = "SET_PANE Downloads" ]; then
      k=$(qa | grep -o "POS DL ANSEHEN [^|]*" | tail -1 | sed 's/^POS //')
      nk=$(count "POS DL KNOPF|")
      if [ -n "$k" ] && tap "$k"; then
        sleep 4; shot "test10d-ansehen"
        if [ "$(count "POS DL KNOPF|")" -gt "$nk" ]; then indet=1; else fail "Downloads: „Ansehen“ öffnet die Film-Details nicht"; fi
      else fail "Downloads: „Ansehen“ fehlt in Einstellungen → Downloads"; fi
    else fail "Downloads: Bereich „Downloads“ in den Einstellungen nicht geöffnet ($(qa | grep -o 'SET_PANE .*' | tail -1))"; fi
    if [ $indet = 0 ]; then
      c=$(count "VOD_CAT")
      adb shell am start -S -n $PKG/.MainActivity --es aze_test_xtream "http://10.0.2.2:8090" --ez aze_test_vod true >/dev/null
      wait_for "VOD_CAT" $((c+1)) 60 >/dev/null; sleep 3
      focus_to "K ⬇ Heruntergeladen" KEYCODE_DPAD_UP 8; adb shell input keyevent KEYCODE_DPAD_RIGHT; sleep 1
      adb shell input keyevent KEYCODE_DPAD_CENTER; sleep 3
    fi
    # löschen (Rückfrage: Markierung auf „Abbrechen“ → ▶ „Löschen“)
    nd=$(count "DL_GELOESCHT")
    if dl_btn "✓ Auf dem Gerät · löschen"; then
      adb shell input keyevent KEYCODE_DPAD_CENTER; sleep 2; shot "test10d-rueckfrage"
      adb shell input keyevent KEYCODE_DPAD_RIGHT; sleep 1; adb shell input keyevent KEYCODE_DPAD_CENTER; sleep 2
      [ "$(count "DL_GELOESCHT")" -gt "$nd" ] || fail "Download: Löschen hat nichts gelöscht ($(qa | grep -o 'FOCUS .*' | tail -2 | tr '\n' ' '))"
    else fail "Download: Knopf „✓ Auf dem Gerät · löschen“ nicht erreichbar ($(qa | grep -o 'FOCUS .*' | tail -2 | tr '\n' ' '))"; fi
  else fail "Download: nicht fertig geworden ($(qa | grep -E 'DL_' | tail -3 | tr '\n' ' '))"; fi
else fail "Download: Knopf „⬇ Herunterladen“ in den Film-Details nicht erreichbar ($(qa | grep -o 'FOCUS .*' | tail -2 | tr '\n' ' '))"; fi
alive || fail "Download: App nicht mehr da"
hang_check "Herunterladen" "$T10d"

log "== Test 11: Rundgang – Schnellmenü, Suche, Infoleiste (▶ lang), Senderliste, Einstellungen"
adb shell am start -S -n $PKG/.MainActivity >/dev/null
sleep 3; wait_for "FIRST_FRAME" 1 30; sleep 3
T11=$(adb shell date +%H:%M:%S | tr -d '\r')
adb shell input keyevent --longpress KEYCODE_DPAD_RIGHT; sleep 2; shot "test11-infoleiste"
[ "$(count "INFO_BAR an")" -ge 1 ] || fail "Infoleiste: ▶ lang hat sie nicht geöffnet ($(qa | grep -E "ARROW|INFO_BAR" | tail -3 | tr '\n' ' '))"
sleep 6
adb shell input keyevent KEYCODE_PROG_GREEN; sleep 2; shot "test11-schnellmenue"; adb shell input keyevent KEYCODE_BACK; sleep 2
adb shell input keyevent KEYCODE_PROG_YELLOW; sleep 2; shot "test11-suche"
# Zurück, bis die Suche zu ist (Tastatur offen: der erste Druck schließt nur sie)
ns=$(count "GONE Schließen")
for i in 1 2 3; do adb shell input keyevent KEYCODE_BACK; sleep 2; [ "$(count "GONE Schließen")" -gt "$ns" ] && break; done
[ "$(count "GONE Schließen")" -gt "$ns" ] || fail "Suche: Zurück schließt sie nicht"
adb shell input keyevent KEYCODE_DPAD_LEFT; sleep 2; shot "test11-senderliste"
[ "$(count "LIST_OPEN")" -ge 1 ] || fail "Senderliste: ◀ hat sie nicht geöffnet"
# steht die Markierung auf einem Sender, führt ◀ in die Gruppen (vorher öffnete ein überzähliges Zurück die Liste schon)
qa | grep -o "FOCUS .*" | tail -1 | grep -q "^FOCUS C " && { adb shell input keyevent KEYCODE_DPAD_LEFT; sleep 2; }
# Gruppenübersicht wie bei TiviMate: Playlist-Name als Kopfzeile, OK klappt die Gruppen zu und wieder auf
# (◀ öffnet die Liste schon in den Gruppen – ein weiteres ◀ wäre das Menü)
np=$(count "FOCUS P "); ng=$(count "GONE G QA"); nz=$(count "PLAYLIST_ZU"); na=$(count "PLAYLIST_AUF")
for i in $(seq 1 40); do [ "$(count "FOCUS P ")" -gt "$np" ] && break; adb shell input keyevent KEYCODE_DPAD_UP; sleep 0.5; done
[ "$(count "FOCUS P ")" -gt "$np" ] || fail "Gruppen: Playlist-Kopfzeile nicht erreichbar ($(qa | grep -E 'FOCUS (G|P) ' | tail -3 | tr '\n' ' '))"
adb shell input keyevent KEYCODE_DPAD_CENTER; sleep 2; shot "test11-playlist-zu"
[ "$(count "PLAYLIST_ZU")" -gt "$nz" ] || fail "Gruppen: Kopfzeile klappt nicht zu"
[ "$(count "GONE G QA")" -gt "$ng" ] || fail "Gruppen: nach dem Zuklappen sind die Gruppen noch zu sehen"
adb shell input keyevent KEYCODE_DPAD_CENTER; sleep 2; shot "test11-playlist-auf"
[ "$(count "PLAYLIST_AUF")" -gt "$na" ] || fail "Gruppen: Kopfzeile klappt nicht wieder auf"
note "Playlist-Kopfzeile" "$(qa | grep -E 'FOCUS P |PLAYLIST_' | tail -3)"
# zurück auf die Gruppe QA, dann wie bisher ▶ (Senderliste)
nq=$(count "FOCUS G QA")
for i in $(seq 1 6); do [ "$(count "FOCUS G QA")" -gt "$nq" ] && break; adb shell input keyevent KEYCODE_DPAD_DOWN; sleep 1; done
adb shell input keyevent KEYCODE_DPAD_RIGHT; sleep 2
adb shell input keyevent KEYCODE_PROG_BLUE; sleep 3
for d in 0 0 0 0; do adb shell input keyevent KEYCODE_$d; done   # Standard-PIN 0000
sleep 3; shot "test11-einstellungen"
for i in $(seq 1 18); do adb shell input keyevent KEYCODE_DPAD_DOWN; sleep 1; done   # jeden Bereich einmal öffnen
shot "test11-einstellungen-ende"
for i in 1 2 3; do adb shell input keyevent KEYCODE_BACK; sleep 2; done
alive || fail "Rundgang: App nicht mehr da"
hang_check "Rundgang" "$T11"

log "== Test 12: SkorText öffnet (Hinweis „startet …“, Seite lädt) und schließt wieder"
adb shell am start -S -n $PKG/.MainActivity --ez aze_test_skortext true >/dev/null
wait_for "SKOR_PAGE" 1 40 || fail "SkorText: Seite kam nicht ($(qa | grep -E "SKOR_" | tail -3 | tr '\n' ' '))"
[ "$(count "SKOR_FAIL")" -eq 0 ] || fail "SkorText: Anzeige ließ sich nicht anlegen"
sleep 5; shot "test12-skortext"
[ "$(count "SKOR_CLOSE")" -eq 0 ] || fail "SkorText: ging nach dem Laden von selbst wieder zu"
note "SkorText" "$(qa | grep -E "SKOR_" | head -12)"
adb shell input keyevent KEYCODE_BACK; sleep 2
alive || fail "SkorText: App nach dem Schließen nicht mehr da"
# geschlossen steht die Seite still (27.12.), beim zweiten Öffnen ist sie gleich wieder da
[ "$(count "SKOR_STILL an")" -ge 1 ] || fail "SkorText: läuft geschlossen im Hintergrund weiter"
sleep 3; na12=$(count "SKOR_STILL aus")
adb shell input keyevent KEYCODE_TV_TELETEXT; sleep 3; shot "test12-skortext-wieder"
[ "$(count "SKOR_STILL aus")" -gt "$na12" ] || fail "SkorText: wacht beim zweiten Öffnen nicht auf"
adb shell input keyevent KEYCODE_BACK; sleep 2

log "== Test 13: Tablet (Touch) – alles antippbar, überall zurück"
T13=$(date +%H:%M:%S)
# wie das Fire Max 11: 1920×1200 quer, 240 dpi (= 1280×800 dp). Handy-Größe kommt mit der Handy-Version eigens dran.
adb shell settings put system accelerometer_rotation 0; adb shell settings put system user_rotation 1
adb shell wm size 1920x1200; adb shell wm density 240; sleep 2
log "Tablet-Größe: $(scr) (soll quer sein)"
adb shell am start -S -n $PKG/.MainActivity >/dev/null; sleep 8
adb shell input tap 300 300; sleep 2; shot "test13-knopfleiste"
tap "⚙ Einstellungen" || fail "Touch: Knopf „⚙ Einstellungen“ nicht da (Knopfleiste nach Tippen aufs Bild)"
sleep 2
for d in 0 0 0 0; do tap "PIN $d" || { fail "Touch: PIN-Taste $d nicht antippbar"; break; }; done
sleep 2; shot "test13-einstellungen"
# Bereich öffnen: tippen und prüfen; rollt die linke Liste noch (Nachbar getroffen), warten bis sie ruht und neu tippen
open_pane() {
  local c="$1" r
  for r in 1 2 3 4 5; do
    tap "SET $c" || return 1
    sleep 1.2
    last_is "SET_PANE" "SET_PANE $c" && return 0
    sleep 1.5   # Liste ausrollen lassen, dann frische Position lesen
  done
  last_is "SET_PANE" "SET_PANE $c"
}
# die 12 Bereiche seit 1.0.380 (Aziz 03.12.)
for c in "Playlists" "Listen bearbeiten" "Start" "Live-TV" "Filme & Serien" "Downloads" "Bild & Ton" "Fußball" "Fernbedienung" "Aussehen" "PIN & Kinderschutz" "Sichern & Wiederherstellen" "System & Info" "Suchen"; do
  open_pane "$c" || { fail "Touch: Bereich „$c“ öffnet sich nicht ($(qa | grep SET_PANE | tail -1 | sed 's/.*: //'))"; shot "test13-bereich"; }
done
# Sichern: Code muss erscheinen (Bereich sicher öffnen, Knopf erst nach dem Aufbau antippen)
open_pane "Sichern & Wiederherstellen" || fail "Touch: Bereich „Sichern & Wiederherstellen“ öffnet sich nicht"
sleep 1.5
N=$(count "BACKUP_"); tap "Sicherung erstellen" || fail "Touch: „Sicherung erstellen“ nicht antippbar"
for w in $(seq 1 40); do [ "$(count "BACKUP_")" -gt "$N" ] && break; sleep 1.5; done  # paste.rs/dpaste können bis ~40 s brauchen
shot "test13-sicherung"
if [ "$(count "BACKUP_OK")" -gt 0 ] && qa | grep -E "BACKUP_" | tail -1 | grep -q BACKUP_OK; then
  # Löschen mit Sicherheitsfrage
  tap "Sicherung löschen" || fail "Touch: „Sicherung löschen“ nicht da"
  sleep 1.5; shot "test13-loeschen-frage"
  tap "Ja, löschen" || fail "Touch: Sicherheitsfrage „Ja, löschen“ nicht antippbar"
  for w in 1 2 3 4 5 6 7 8; do [ "$(count "BACKUP_DELETED")" -gt 0 ] && break; sleep 1.5; done
  [ "$(count "BACKUP_DELETED")" -gt 0 ] || fail "Touch: Sicherung wurde nicht gelöscht"
elif qa | grep -E "BACKUP_" | tail -1 | grep -q BACKUP_FAIL; then
  why="$(qa | grep BACKUP_FAIL | tail -1 | sed 's/.*BACKUP_FAIL//')"
  # Hochlade-Dienste im Internet vom Test-Rechner aus nicht erreichbar = Störung draußen, kein Fehler der App
  if echo "$why" | grep -qiE "failed to connect|timed out|timeout|UnknownHost|Unable to resolve|Trust anchor|ECONNREFUSED|Network is unreachable"; then
    note "Sichern" "Hochlade-Dienst gerade nicht erreichbar (übersprungen):$why"
  else fail "Sichern geht nicht:$why"; fi
else note "Sicherung" "nach 60 s noch keine Antwort vom Sicherungs-Dienst (Netz des Test-Rechners) – nicht als Fehler gewertet"; fi
# Links direkt antippen (öffnet den Browser) – Einstellungen frisch öffnen
adb shell am start -S -n $PKG/.MainActivity >/dev/null; sleep 8
bar; tap "⚙ Einstellungen"; sleep 2; for d in 0 0 0 0; do tap "PIN $d"; done; sleep 2
open_pane "System & Info"; N=$(count "OPEN_URL"); tap "🔗 Anleitung öffnen" || fail "Touch: System & Info – Link „Anleitung öffnen“ nicht antippbar"
sleep 3; [ "$(count "OPEN_URL")" -gt "$N" ] || fail "Touch: System & Info – Anleitung-Link öffnet nichts"
adb shell am start -n $PKG/.MainActivity >/dev/null; sleep 3
open_pane "Playlists"; tap "Handy-Eingabe starten" && { sleep 2; N=$(count "OPEN_URL"); tap "🔗 Hier auf dem Gerät öffnen" || fail "Touch: Handy-Eingabe – Link nicht antippbar"
  sleep 3; [ "$(count "OPEN_URL")" -gt "$N" ] || fail "Touch: Handy-Eingabe – Link öffnet nichts"
  adb shell am start -n $PKG/.MainActivity >/dev/null; sleep 3; tap "Beenden"; }
open_pane "Listen bearbeiten"; tap "TAB Live-TV"; sleep 1; tap "Senderliste bearbeiten öffnen" || fail "Touch: „Senderliste bearbeiten öffnen“ nicht antippbar"
sleep 3; shot "test13-senderliste"
[ "$(count "SORT_OPEN")" -ge 1 ] || fail "Touch: Senderliste verwalten öffnet sich nicht"
tap "›" || fail "Touch: „›“ (Sender der Kategorie) nicht antippbar"
tap "Sortieren" || fail "Touch: „Sortieren“ nicht antippbar"
tap "Sortieren beenden" || fail "Touch: „Sortieren beenden“ nicht antippbar"
N=$(count "SORT_CLOSE"); adb shell input keyevent KEYCODE_BACK; sleep 2
[ "$(count "SORT_CLOSE")" -gt "$N" ] || fail "Touch: Zurück schließt „Senderliste verwalten“ nicht"
N=$(count "SET_CLOSE"); adb shell input keyevent KEYCODE_BACK; sleep 2
[ "$(count "SET_CLOSE")" -gt "$N" ] || fail "Touch: Zurück schließt die Einstellungen nicht"
for b in "☰ Sender" "⋯ Menü" "⚽ Heute"; do
  bar
  if tap "$b"; then sleep 3; shot "test13-knopf"
    if [ "$b" = "☰ Sender" ]; then   # Senderliste: Tippen aufs Bild daneben schließt sie (Zurück führt zu den Gruppen)
      N=$(count "LIST_CLOSED"); W=$(scr); adb shell input tap $(( ${W%x*} - 15 )) $(( ${W#*x} / 2 )); sleep 2
      [ "$(count "LIST_CLOSED")" -gt "$N" ] || { fail "Touch: Senderliste schließt nicht beim Tippen daneben"; adb shell input keyevent KEYCODE_BACK; }
    else
      adb shell input keyevent KEYCODE_BACK; sleep 2
    fi
  else fail "Touch: Knopf „$b“ nicht da"; fi
  alive || { fail "Touch: App nach „$b“ weg"; break; }
done

# ---- weitere Touch-Wege: Multi-View, Senderliste → Menü → Filme/Suchen, Sender antippen, Fußball, Schnellmenü
WH=$(scr); SW=${WH%x*}; SH=${WH#*x}; log "Bildschirm: $WH"
swipe_r() { adb shell input swipe 60 $((SH/2)) $((SW/2)) $((SH/2)) 300; sleep 1.5; }
seen_log() { [ "$(count "$1")" -gt "$2" ]; }
# Multi-View
bar; tap "⋯ Menü" && sleep 2
# Aziz 23.12.: Multi-View steht unter „Mehr …“
if tap "QM Mehr" && sleep 1 && tap "QM Multi-View"; then
  sleep 4; shot "test13-multiview"
  N=$(count "MV_PICK 2")
  tap "MV Bild 2" || fail "Touch: Multi-View – Bild 2 nicht antippbar"
  sleep 2; G=$(qa | grep -o "POS MV [^|]*" | grep -v "MV Bild" | head -1 | sed 's/POS //')
  if [ -n "$G" ] && tap "$G"; then
    sleep 2; # nur Zeilen nach dem Öffnen der Gruppe („‹ Gruppen“) – die Zahl sichtbarer Zeilen hängt von der Zeilenhöhe ab
    C=$(qa | grep -oE "POS MV [^|]*\|[-0-9]*\|[-0-9]*\|[0-9]+" | grep -v "MV Bild" | awk -F'|' '/‹ Gruppen/{n=0;next} $4>=40{z[++n]=$1} END{print z[(n>1)?2:1]}' | sed 's/POS //')
    [ -n "$C" ] && tap "$C"
  fi
  sleep 3; seen_log "MV_PICK 2" "$N" || fail "Touch: Multi-View – für Bild 2 ließ sich kein Sender wählen"
  N=$(count "MV_TAP 0"); tap "MV Bild 1"; seen_log "MV_TAP 0" "$N" || fail "Touch: Multi-View – Bild 1 nicht wählbar"
  tap "Anordnung" || fail "Touch: Multi-View – „Anordnung“ nicht antippbar"
  sleep 2; N=$(count "MV_CLOSE"); tap "✕ Schließen" || adb shell input keyevent KEYCODE_BACK; sleep 3
  seen_log "MV_CLOSE" "$N" || { fail "Touch: Multi-View schließt nicht"; adb shell input keyevent KEYCODE_BACK; sleep 2; }
else fail "Touch: Schnellmenü – „Multi-View“ nicht antippbar"; adb shell input keyevent KEYCODE_BACK; sleep 1; fi
alive || fail "Touch: App nach Multi-View weg"
# Sender in der Liste antippen
open_list || fail "Touch: Senderliste geht über „☰ Sender“ nicht auf"
N=$(count "FIRST_FRAME"); CUR=$(qa | grep -o "FIRST_FRAME .*" | tail -1 | sed 's/FIRST_FRAME //')
C=$(qa | tail -300 | grep -oE "POS C [^|]*\|[-0-9]*\|[-0-9]*\|[0-9]+" | awk -F'|' '$4>=40' | cut -d'|' -f1 | sed 's/POS //' | grep -vxF "C $CUR" | tail -1)
if [ -z "$C" ] || ! tap "$C"; then fail "Touch: Sender in der Liste nicht antippbar (${C:-keiner sichtbar})"; fi
sleep 4; seen_log "FIRST_FRAME" "$N" || fail "Touch: Antippen eines Senders schaltet nicht um"
# Senderliste → Wischen → Gruppen → Menü → Filme
open_list; NG=$(count "POS G "); swipe_r; [ "$(count "POS G ")" -gt "$NG" ] || { swipe_r; [ "$(count "POS G ")" -gt "$NG" ] || fail "Touch: Wischen nach rechts zeigt keine Gruppen"; }
swipe_r
if tap "M Filme"; then
  sleep 6; shot "test13-filme"
  # Erste Playlist ohne Filme: die App springt selbst in eine mit Filmen (VOD_PLAYLIST_LEER); sonst eine Kategorie antippen
  for p in 1 2 3; do qa | tail -400 | grep -q "POS V 1|" && break
    K=$(qa | tail -300 | grep -oE "POS K [^|]*\|[-0-9]*\|[-0-9]*\|[0-9]+" | awk -F'|' '$4>=30' | cut -d'|' -f1 | sed 's/POS //' | grep -v "K ▶\|K ★\|K ⬇\|K ✦\|K ↺" | head -1)
    [ -n "$K" ] && tap "$K"; sleep 4; done
  tap "V 1" && { sleep 3; shot "test13-film"; tap "Zurück" || adb shell input keyevent KEYCODE_BACK; sleep 2; } || fail "Touch: Film-Cover nicht antippbar"
  tap "Serien" || fail "Touch: Filme – „Serien“ nicht antippbar"
  sleep 3; tap "📺 Live-TV" || { fail "Touch: Filme – „📺 Live-TV“ nicht antippbar"; adb shell input keyevent KEYCODE_BACK; }
  sleep 3
else fail "Touch: Menü – „Filme“ nicht antippbar"; adb shell input keyevent KEYCODE_BACK; adb shell input keyevent KEYCODE_BACK; fi
alive || fail "Touch: App nach Filme weg"
# Suchen
open_list; swipe_r; swipe_r
if tap "M Suchen"; then sleep 2; shot "test13-suche"; tap "Schließen" || { fail "Touch: Suche – „Schließen“ nicht antippbar"; adb shell input keyevent KEYCODE_BACK; }
else fail "Touch: Menü – „Suchen“ nicht antippbar"; adb shell input keyevent KEYCODE_BACK; fi
sleep 2
# Fußball heute: Spiel antippen, zurück
bar
if tap "⚽ Heute"; then sleep 8
  if qhas "POS F 0"; then tap "F 0"; sleep 3; shot "test13-spiel"; adb shell input keyevent KEYCODE_BACK; sleep 2; fi
  # Aziz 20.12.: nach Zurück wieder beim Spiel, aus dem man kam (nicht ganz oben) – nur wenn heute genug Spiele da sind
  if qhas "POS F 1"; then
    nz=$(count "FUSSBALL_ZURUECK 1")
    tap "F 1"; sleep 3; adb shell input keyevent KEYCODE_BACK
    for i in $(seq 1 10); do [ "$(count "FUSSBALL_ZURUECK 1")" -gt "$nz" ] && break; sleep 0.5; done
    [ "$(count "FUSSBALL_ZURUECK 1")" -gt "$nz" ] || fail "Fußball heute: nach Zurück nicht wieder beim Spiel ($(qa | grep FUSSBALL_ZURUECK | tail -1))"
    sleep 1
  else note "Fußball heute" "zu wenige Spiele heute – Zurück-Stelle nicht geprüft"; fi
  adb shell input keyevent KEYCODE_BACK; sleep 2
fi
alive || fail "Touch: App nach Fußball weg"
# Schnellmenü: Infoleiste umschalten
# (seit dem neuen Schnellmenü steht die Infoleiste unter „Mehr …“)
# zweimal: aus und wieder an (sonst fehlte die Infoleiste in Test 14 am Handy)
bar; tap "⋯ Menü" && { tap "QM Mehr" && tap "QM Infoleiste" && sleep 1 && tap "QM Infoleiste" || fail "Touch: Schnellmenü – „Mehr …“ / „Infoleiste“ nicht antippbar"; adb shell input keyevent KEYCODE_BACK; sleep 1; adb shell input keyevent KEYCODE_BACK; sleep 1; }
note "Touch-Test" "$(qa | grep -E "SET_|SORT_OPEN|SORT_CLOSE|LIST_OPEN|MV_|FIRST_FRAME" | tail -40)"
alive || fail "Touch: App nicht mehr da"
hang_check "Touch" "$T13"

# sichtbar? (letzte gemeldete Position des Knopfs, mindestens 20 px zu sehen)
pos_visible() {
  # letzte gemeldete Position (die Knopfleiste blendet sich nach ein paar Sekunden von selbst aus – das ist kein Fehler)
  local l v; l=$(qa | grep -F -e "POS $1|" | sed 's/.*AzeQA[^:]*: //' | tail -1)
  case "$l" in "POS $1|"*) v=$(echo "$l" | cut -d'|' -f4); [ "${v:-0}" -ge 20 ] ;; *) return 1 ;; esac
}
is_landscape() { local WH; WH=$(scr); [ "${WH%x*}" -gt "${WH#*x}" ]; }

log "== Test 14: Handy (quer, ca. 870×390 dp wie ein Xiaomi 12 Pro) – Geräte-Erkennung, Abspielen-Knopf sichtbar, Fotos"
T14=$(date +%H:%M:%S)
adb shell wm size 576x1280; adb shell wm density 235; sleep 2
adb shell am start -S -n $PKG/.MainActivity --es aze_test_device phone --es aze_test_xtream "http://10.0.2.2:8090" --ez aze_test_vod true >/dev/null
sleep 10
log "Handy: Bildschirm $(scr) · $(qa | grep -o "DEVICE .*" | tail -1)"
qa | grep -o "DEVICE .*" | tail -1 | grep -q "^DEVICE PHONE" || fail "Handy: Geräteart ist nicht „Handy“"
is_landscape || fail "Handy: Bildschirm ist nicht quer ($(scr))"
WH=$(scr); SW=${WH%x*}; SH=${WH#*x}
wait_for "VOD_CAT" 1 40 >/dev/null; sleep 6; shot "test14-handy-filme"
if tap "V 1"; then
  sleep 4; shot "test14-handy-film"
  pos_visible "Abspielen" || pos_visible "Von vorn" || fail "Handy: „Abspielen“ ist in den Film-Details nicht zu sehen"
  pos_visible "Zurück" || fail "Handy: „Zurück“ ist in den Film-Details nicht zu sehen"
  # Vormerken antippen (und wieder weg, damit die Liste leer bleibt)
  nm=$(count "MERKLISTE_NEU")
  if tap "Vormerken"; then
    sleep 1; [ "$(count "MERKLISTE_NEU")" -gt "$nm" ] || fail "Handy: „Vormerken“ antippen merkt nichts"
    shot "test14-handy-vorgemerkt"
    tap "✓ Vorgemerkt" || fail "Handy: „✓ Vorgemerkt“ nicht antippbar"; sleep 1
  else fail "Handy: „Vormerken“ ist in den Film-Details nicht antippbar"; fi
  # Wischen durch die Filme der Kategorie: ↑ nächster (mit Beschreibung), ↓ voriger, → zurück zur Kachel-Übersicht
  WH=$(scr); SW=${WH%x*}; SH=${WH#*x}
  # Details können länger als der Bildschirm sein („Ähnliche Filme“, 13.12.): erst wird bis unten gescrollt,
  # dann wechselt das nächste Wischen den Film – also bis zu viermal wischen
  for i in 1 2 3 4; do adb shell input swipe $((SW/2)) $((SH*3/4)) $((SW/2)) $((SH/4)) 250; sleep 3; [ "$(count "VOD_WISCHEN 2/")" -ge 1 ] && break; done
  [ "$(count "VOD_WISCHEN 2/")" -ge 1 ] || fail "Handy: nach oben wischen zeigt nicht den nächsten Film"
  shot "test14-handy-film-gewischt"
  for i in 1 2 3 4; do adb shell input swipe $((SW/2)) $((SH/4)) $((SW/2)) $((SH*3/4)) 250; sleep 3; [ "$(count "VOD_WISCHEN 1/")" -ge 1 ] && break; done
  [ "$(count "VOD_WISCHEN 1/")" -ge 1 ] || fail "Handy: nach unten wischen geht nicht zum vorigen Film"
  note "Wischen" "$(qa | grep VOD_WISCHEN | tail -2 | tr '\n' ' ')"
  nv=$(qa | grep -c "POS V 1|" || true)
  adb shell input swipe $((SW/5)) $((SH/2)) $((SW*4/5)) $((SH/2)) 250; sleep 3
  if [ "$(qa | grep -c "POS V 1|" || true)" -le "$nv" ]; then
    fail "Handy: zur Seite wischen führt nicht zurück zur Übersicht"
    tap "Zurück" || adb shell input keyevent KEYCODE_BACK; sleep 2
  fi
else fail "Handy: Film-Cover nicht antippbar"; fi
tap "Serien" && { sleep 4; shot "test14-handy-serien"; }
tap "📺 Live-TV" || { adb shell input keyevent KEYCODE_BACK; sleep 1; adb shell input keyevent KEYCODE_BACK; }
sleep 4
# Infoleiste am Handy: mit dem Finger umschalten (nach oben wischen) und gleich fotografieren – sie steht nur ein paar
# Sekunden (vorher Taste „Kanal hoch“ + 1,5 s: auf dem Foto war sie schon wieder weg)
nz=$(count "ZAP_START")
adb shell input swipe $((SW/2)) $((SH*3/4)) $((SW/2)) $((SH/4)) 200; sleep 0.3; shot "test14-handy-infoleiste"
[ "$(count "ZAP_START")" -gt "$nz" ] || note "Handy Infoleiste" "Wischen hat nicht umgeschaltet – Foto evtl. ohne Infoleiste"
sleep 5
# nach links wischen = Infoleiste (Aziz 24.12.)
ni=$(count "INFO_BAR an"); adb shell input swipe $((SW*3/4)) $((SH/2)) $((SW/4)) $((SH/2)) 250; sleep 1; shot "test14-handy-wischen-links"
[ "$(count "INFO_BAR an")" -gt "$ni" ] || fail "Handy: nach links wischen zeigt die Infoleiste nicht"
sleep 9
bar; sleep 1; shot "test14-handy-knopfleiste"
pos_visible "☰ Sender" || fail "Handy: Knopf „☰ Sender“ nicht zu sehen"
pos_visible "✕ Beenden" || pos_visible "⚙ Einstellungen" || fail "Handy: Knopfleiste passt nicht auf den Bildschirm"
if open_list; then sleep 1; shot "test14-handy-senderliste"; swipe_r; shot "test14-handy-gruppen"; swipe_r; shot "test14-handy-menue"
  tap "M Einstellungen" || fail "Handy: „Einstellungen“ im Seitenmenü nicht erreichbar"
  sleep 2; for d in 0 0 0 0; do tap "PIN $d" || break; done; sleep 2
  adb shell input keyevent KEYCODE_BACK; sleep 2
  else fail "Handy: Senderliste geht nicht auf"; fi
bar; tap "⋯ Menü" && { sleep 2; shot "test14-handy-schnellmenue"; adb shell input keyevent KEYCODE_BACK; sleep 1; }
bar
if tap "⚙ Einstellungen"; then
  sleep 2; for d in 0 0 0 0; do tap "PIN $d" || break; done
  sleep 2; shot "test14-handy-einstellungen"
  open_pane "Aussehen" && { sleep 1; shot "test14-handy-aussehen"; }
  open_pane "Playlists" && { sleep 1; shot "test14-handy-playlists"
    # Ablauf als Ampel: unter der Playlist – hinscrollen (langsam, ohne Schwung)
    for i in 1 2 3; do pos_visible "ZUGANG Test-VOD" && break; adb shell input swipe $((SW*3/4)) $((SH*3/4)) $((SW*3/4)) $((SH/3)) 600; sleep 1.5; done
    shot "test14-handy-ampel"; pos_visible "ZUGANG Test-VOD" || note "Ampel" "nicht ins Bild gescrollt"; }
  # Kategorien ausblenden am Handy: der Dialog muss in die geringe Höhe passen – „Alle auswählen“ und „OK“ sichtbar
  if open_pane "Listen bearbeiten"; then
    tap "TAB Filme" || fail "Handy: Unterkategorie „Filme“ in „Listen bearbeiten“ nicht antippbar"
    sleep 1.5; shot "test14-handy-listen-filme"
    kb=$(qa | grep -o "POS Filme-Kategorien ausblenden[^|]*" | tail -1 | sed 's/^POS //')
    if [ -n "$kb" ] && tap "$kb"; then
      sleep 4; shot "test14-handy-ausblenden"
      pos_visible "Alle auswählen" || fail "Handy: im Dialog „Kategorien ausblenden“ ist „Alle auswählen“ nicht zu sehen"
      pos_visible "ALLE OBEN" || fail "Handy: „Alle auswählen“ oben im Dialog ist nicht zu sehen"
      pos_visible "OK" || fail "Handy: im Dialog „Kategorien ausblenden“ ist „OK“ nicht zu sehen"
      na=$(count "AUSBLENDEN_ALLE")
      tap "Alle auswählen" && { sleep 1; [ "$(count "AUSBLENDEN_ALLE")" -gt "$na" ] || fail "Handy: „Alle auswählen“ hakt nichts an"; shot "test14-handy-alle-ausgewaehlt"; }
      tap "Abbrechen" || adb shell input keyevent KEYCODE_BACK; sleep 2
    else fail "Handy: Knopf „Filme-Kategorien ausblenden“ nicht antippbar"; fi
  fi
  open_pane "Bild & Ton" && { sleep 1; shot "test14-handy-bild-ton"
    pos_visible "PIP SCHALTER" || { adb shell pm list features 2>/dev/null | grep -q picture_in_picture && fail "Handy: Schalter „Bild-im-Bild“ fehlt in Bild & Ton"; }; }
  adb shell input keyevent KEYCODE_BACK; sleep 2; adb shell input keyevent KEYCODE_BACK; sleep 2
else fail "Handy: „⚙ Einstellungen“ nicht antippbar"; fi
# Bild-im-Bild: Home-Taste, während ein Sender läuft → kleines Fenster, der Sender läuft weiter
if adb shell pm list features 2>/dev/null | grep -q "picture_in_picture"; then
  np=$(count "BILD_IM_BILD ")
  adb shell input keyevent KEYCODE_HOME; sleep 5; shot "test14-handy-bild-im-bild"
  if [ "$(count "BILD_IM_BILD ")" -gt "$np" ]; then
    picture_back "Bild-im-Bild" 15 || true
    note "Bild-im-Bild" "$(qa | grep "BILD_IM_BILD" | tail -1)"
  else fail "Bild-im-Bild: Home-Taste öffnet kein kleines Fenster ($(qa | grep -E 'BILD_IM_BILD' | tail -1))"; fi
  adb shell am start -n $PKG/.MainActivity >/dev/null; sleep 4
else note "Bild-im-Bild" "Emulator kann kein Bild-im-Bild – nicht geprüft"; fi
alive || fail "Handy: App nicht mehr da"
hang_check "Handy" "$T14"

log "== Test 15: Fernseher (960×540 dp, Fernbedienung, keine Touch-Knöpfe) – Fotos der wichtigsten Seiten"
T15=$(date +%H:%M:%S)
adb shell wm size 540x960; adb shell wm density 160; sleep 2
n=$(count "FIRST_FRAME")
adb shell am start -S -n $PKG/.MainActivity --es aze_test_device tv >/dev/null
sleep 3; wait_for "FIRST_FRAME" $((n+1)) 40 >/dev/null; sleep 4
log "Fernseher: Bildschirm $(scr) · $(qa | grep -o "DEVICE .*" | tail -1)"
qa | grep -o "DEVICE .*" | tail -1 | grep -q "^DEVICE TV" || fail "Fernseher: Geräteart ist nicht „Fernseher“"
is_landscape || fail "Fernseher: Bildschirm ist nicht quer ($(scr))"
shot "test15-tv-bild"
adb shell input keyevent --longpress KEYCODE_DPAD_RIGHT; sleep 2; shot "test15-tv-infoleiste"; sleep 6
o=$(count "LIST_OPEN")
adb shell input keyevent KEYCODE_DPAD_LEFT; sleep 2; shot "test15-tv-senderliste"
[ "$(count "LIST_OPEN")" -gt "$o" ] || fail "Fernseher: ◀ öffnet die Senderliste nicht"
adb shell input keyevent KEYCODE_DPAD_DOWN; adb shell input keyevent KEYCODE_DPAD_DOWN; sleep 1
adb shell input keyevent KEYCODE_DPAD_LEFT; sleep 2; shot "test15-tv-gruppen"
adb shell input keyevent KEYCODE_DPAD_LEFT; sleep 2; shot "test15-tv-menue"
adb shell input keyevent KEYCODE_BACK; sleep 1; adb shell input keyevent KEYCODE_DPAD_RIGHT; sleep 1; adb shell input keyevent KEYCODE_DPAD_RIGHT; sleep 2
adb shell input keyevent KEYCODE_PROG_GREEN; sleep 2; shot "test15-tv-schnellmenue"; adb shell input keyevent KEYCODE_BACK; sleep 2
adb shell input keyevent KEYCODE_PROG_BLUE; sleep 3
for d in 0 0 0 0; do adb shell input keyevent KEYCODE_$d; done   # Standard-PIN 0000
sleep 3; shot "test15-tv-einstellungen"
for i in $(seq 1 9); do adb shell input keyevent KEYCODE_DPAD_DOWN; sleep 0.6; done
sleep 1; shot "test15-tv-aussehen"
for i in 1 2 3; do adb shell input keyevent KEYCODE_BACK; sleep 2; done
log "Fernseher: Handy-Eingabe mit der Fernbedienung starten – die Markierung darf nicht aus dem Bereich fallen"
adb shell am start -S -n $PKG/.MainActivity --es aze_test_device tv --ez aze_test_settings true >/dev/null; sleep 6
adb shell input keyevent KEYCODE_DPAD_DOWN; sleep 0.6; adb shell input keyevent KEYCODE_DPAD_DOWN; sleep 1.5
adb shell input keyevent KEYCODE_DPAD_RIGHT; sleep 1
ok=0
for i in $(seq 1 30); do   # seit 1.0.380 stehen erst die Playlists, dann die Handy-Eingabe
  [ "$(qa | grep -o "FOCUS .*" | tail -1)" = "FOCUS Handy-Eingabe starten" ] && { ok=1; break; }
  adb shell input keyevent KEYCODE_DPAD_DOWN; sleep 0.8
done
if [ $ok = 1 ]; then
  adb shell input keyevent KEYCODE_DPAD_CENTER; sleep 3; shot "test15-tv-handy-eingabe"
  pane=$(qa | grep -o "SET_PANE .*" | tail -1)
  [ "$pane" = "SET_PANE Playlists" ] || fail "Fernseher: nach „Handy-Eingabe starten“ springt die Ansicht weg ($pane)"
  note "Fernseher Handy-Eingabe" "Bereich danach: $pane · Markierung danach: $(qa | grep -o 'FOCUS .*' | tail -1)"
else
  note "Fernseher Handy-Eingabe" "Knopf mit der Fernbedienung nicht erreicht: $(qa | grep -o 'FOCUS .*' | tail -4 | tr '\n' ' ')"
fi
for i in 1 2 3; do adb shell input keyevent KEYCODE_BACK; sleep 2; done
log "Fernseher: Kategorien ausblenden – „Alle auswählen“ steht oben und hat gleich die Markierung (alles mit der Fernbedienung)"
adb shell am start -S -n $PKG/.MainActivity --es aze_test_device tv --ez aze_test_settings true >/dev/null; sleep 6
if focus_to "SET Listen bearbeiten" KEYCODE_DPAD_DOWN 14; then
  sleep 1.5; adb shell input keyevent KEYCODE_DPAD_RIGHT; sleep 1
  # Unterkategorien: ▶ aus der linken Leiste auf „Live-TV“, nochmal ▶ = „Filme“
  [ "$(qa | grep -o 'FOCUS .*' | tail -1)" = "FOCUS TAB Live-TV" ] || fail "Listen bearbeiten: ▶ landet nicht auf der Unterkategorie „Live-TV“ ($(qa | grep -o 'FOCUS .*' | tail -1))"
  adb shell input keyevent KEYCODE_DPAD_RIGHT; sleep 1.5
  [ "$(count "LISTEN_TAB Filme")" -ge 1 ] || fail "Listen bearbeiten: ▶ wechselt nicht zu „Filme“"
  shot "test15-listen-filme"
  ok=0
  for i in $(seq 1 22); do
    # Filme oder Serien – derselbe Dialog (▼ landet je nach Breite auf dem einen oder anderen Knopf)
    # der Knopf der Test-Xtream-Playlist (die M3U-Playlist „Test“ hat keine Serien → kein Dialog)
    qa | grep -o "FOCUS .*" | tail -1 | grep -qE "^FOCUS (Filme|Serien)-Kategorien ausblenden( \(Test-VOD\))?$" && { ok=1; break; }
    adb shell input keyevent KEYCODE_DPAD_DOWN; sleep 0.8
  done
  if [ $ok = 1 ]; then
    adb shell input keyevent KEYCODE_DPAD_CENTER; sleep 4; shot "test15-tv-ausblenden"
    pos_visible "ALLE OBEN" || fail "Fernseher: „Alle auswählen“ oben im Dialog fehlt"
    [ "$(qa | grep -o "FOCUS .*" | tail -1)" = "FOCUS Alle auswählen" ] || fail "Fernseher: Markierung steht nicht auf „Alle auswählen“ ($(qa | grep -o 'FOCUS .*' | tail -1))"
    na=$(count "AUSBLENDEN_ALLE")
    adb shell input keyevent KEYCODE_DPAD_CENTER; sleep 1.5
    [ "$(count "AUSBLENDEN_ALLE")" -gt "$na" ] || fail "Fernseher: OK auf „Alle auswählen“ hakt nichts an"
    shot "test15-tv-alle-ausgewaehlt"
    adb shell input keyevent KEYCODE_DPAD_DOWN; sleep 1
    qa | grep -o "FOCUS .*" | tail -1 | grep -q "^FOCUS H " || fail "Fernseher: ▼ unter „Alle auswählen“ führt nicht in die Liste ($(qa | grep -o 'FOCUS .*' | tail -1))"
    adb shell input keyevent KEYCODE_BACK; sleep 2   # schließt, ohne etwas zu übernehmen
  else fail "Fernseher: Knopf „Filme-Kategorien ausblenden“ mit der Fernbedienung nicht erreicht ($(qa | grep -o 'FOCUS .*' | tail -3 | tr '\n' ' '))"; fi
else fail "Fernseher: Bereich „Listen bearbeiten“ mit der Fernbedienung nicht erreicht ($(qa | grep -o 'FOCUS .*' | tail -2 | tr '\n' ' '))"; fi
for i in 1 2 3; do adb shell input keyevent KEYCODE_BACK; sleep 2; done
c=$(count "VOD_CAT")
adb shell am start -S -n $PKG/.MainActivity --es aze_test_device tv --es aze_test_xtream "http://10.0.2.2:8090" --ez aze_test_vod true >/dev/null
wait_for "VOD_CAT" $((c+1)) 40 >/dev/null; sleep 8; shot "test15-tv-filme"
adb shell input keyevent KEYCODE_DPAD_RIGHT; sleep 1; adb shell input keyevent KEYCODE_DPAD_RIGHT; sleep 2; shot "test15-tv-filme-raster"
adb shell input keyevent KEYCODE_DPAD_CENTER; sleep 4; shot "test15-tv-film"
# Fernbedienung in den Details (Aziz 26.11.): ▼ nächster Film mit Beschreibung, ▲ voriger, ◀ zurück zur Kachel
cur=$(qa | grep "VOD_WISCHEN\|FOCUS V " | tail -1)
nw=$(count "VOD_WISCHEN")
for i in 1 2 3 4 5; do adb shell input keyevent KEYCODE_DPAD_DOWN; sleep 1.3; [ "$(count "VOD_WISCHEN")" -gt "$nw" ] && break; done
if [ "$(count "VOD_WISCHEN")" -gt "$nw" ]; then
  w1=$(qa | grep "VOD_WISCHEN" | tail -1 | grep -o "VOD_WISCHEN [0-9]*" | grep -o "[0-9]*$")
  sleep 3; shot "test15-tv-naechster-film"
  nw=$(count "VOD_WISCHEN")
  for i in 1 2 3 4 5; do adb shell input keyevent KEYCODE_DPAD_UP; sleep 1.3; [ "$(count "VOD_WISCHEN")" -gt "$nw" ] && break; done
  w2=$(qa | grep "VOD_WISCHEN" | tail -1 | grep -o "VOD_WISCHEN [0-9]*" | grep -o "[0-9]*$")
  note "Fernseher Details ▼▲" "▼ → Film $w1, ▲ → Film $w2"
  [ -n "$w2" ] && [ "$w2" -eq $((w1 - 1)) ] || fail "Fernseher: ▲ in den Details führt nicht zum vorigen Film (▼ $w1, ▲ ${w2:-–})"
  sleep 2
else fail "Fernseher: ▼ in den Details wechselt nicht zum nächsten Film ($(qa | grep -o 'FOCUS .*' | tail -2 | tr '\n' ' '))"; fi
for i in 1 2 3 4 5 6; do adb shell input keyevent KEYCODE_DPAD_LEFT; sleep 1.2; qa | grep -o "FOCUS .*" | tail -1 | grep -q "^FOCUS V " && break; done
qa | grep -o "FOCUS .*" | tail -1 | grep -q "^FOCUS V ${w2:-2}$" || fail "Fernseher: ◀ in den Details führt nicht zurück zur Kachel ($(qa | grep -o 'FOCUS .*' | tail -1))"
sleep 1; shot "test15-tv-zurueck-kacheln"
# Suche (Suchzeile ganz oben über den Kategorien): das Fenster steht oben, die Tastatur unten verdeckt es nicht
for i in 1 2 3 4; do qa | grep -o "FOCUS .*" | tail -1 | grep -qE "^FOCUS (K |VOD_SUCHE)" && break; adb shell input keyevent KEYCODE_DPAD_LEFT; sleep 1.5; done
for i in $(seq 1 16); do [ "$(qa | grep -o 'FOCUS .*' | tail -1)" = "FOCUS VOD_SUCHE" ] && break; adb shell input keyevent KEYCODE_DPAD_UP; sleep 0.8; done
[ "$(qa | grep -o 'FOCUS .*' | tail -1)" = "FOCUS VOD_SUCHE" ] || note "Fernseher Suche" "Suchzeile nicht erreicht: $(qa | grep -o 'FOCUS .*' | tail -1)"
ns15=$(count "POS EINGABE KNOEPFE")
adb shell input keyevent KEYCODE_DPAD_CENTER; sleep 3; shot "test15-tv-suche-tastatur"
if [ "$(count "POS EINGABE KNOEPFE")" -gt "$ns15" ]; then
  WH=$(scr); H=${WH#*x}
  ky=$(pos_xy "EINGABE KNOEPFE" | cut -d' ' -f2)
  note "Fernseher Suche" "Knöpfe der Suche bei y=${ky:-?} von $H"
  [ -n "$ky" ] && [ "$ky" -lt $((H / 2)) ] || fail "Fernseher: Suchfenster steht nicht oben (Knöpfe bei y=${ky:-?} von $H) – die Tastatur würde es verdecken"
  adb shell input keyevent KEYCODE_BACK; sleep 1; adb shell input keyevent KEYCODE_BACK; sleep 2
else fail "Fernseher: Suchzeile öffnet kein Suchfenster ($(qa | grep -o 'FOCUS .*' | tail -1))"; fi
alive || fail "Fernseher: App nicht mehr da"
hang_check "Fernseher" "$T15"
adb shell wm size reset; adb shell wm density reset

log "== Test 16: Sender mit Dolby-Ton (AC3) – Ton-Umwandler in der App springt ein, Bild und Ton laufen"
c=$(count "FIRST_FRAME Test D"); cd0=$(count "TON_DECODER"); ce0=$(count "ERROR ")
adb shell wm size reset; adb shell wm density reset
adb shell am start -S -n $PKG/.MainActivity --es aze_test_device tv --es aze_test_playlist "http://10.0.2.2:8090/dolby.m3u" --es aze_test_play_url "http://10.0.2.2:8090/dolby.ts" >/dev/null
if wait_for "FIRST_FRAME Test D" $((c+1)) 90 >/dev/null; then
  sleep 20; shot "test16-dolby"
  dec=$(qa | grep "TON_DECODER" | tail -n +$((cd0+1)) | tail -1 | sed 's/.*TON_DECODER //')
  if [ -z "$dec" ]; then fail "Dolby: kein Ton-Entschlüssler gestartet (Ton fehlt)"
  else note "Dolby-Ton" "Entschlüssler: $dec"; fi
  [ "$(count "ERROR ")" -eq "$ce0" ] || fail "Dolby: Abspielfehler:$(qa | grep 'ERROR ' | tail -1 | sed 's/.*AzeQA *: //')"
  w=$(qa | grep -c "WATCHDOG.*Test D" || true); [ "$w" -eq 0 ] || fail "Dolby: Wächter musste eingreifen ($w×)"
else
  fail "Dolby: Sender mit AC3-Ton startet nicht"
fi
alive || fail "Dolby: App nicht mehr da"

log "== Test 17: Fernhilfe – Code, verschlüsselter Briefkasten, Senderliste aus der Ferne ausblenden/einblenden, Playlist umbenennen"
c=$(count "FH_TEST_OK"); cf=$(count "FH_TEST_FAIL")
adb shell am start -S -n $PKG/.MainActivity --es aze_test_device tv --es aze_test_fernhilfe "http://10.0.2.2:8090/ntfy" >/dev/null
for i in $(seq 1 120); do
  [ "$(count "FH_TEST_OK")" -gt "$c" ] && break
  [ "$(count "FH_TEST_FAIL")" -gt "$cf" ] && break
  sleep 2
done
fh=$(qa | grep -E "FH_" | tail -14 | sed 's/.*AzeQA *: //')
if [ "$(count "FH_TEST_OK")" -gt "$c" ]; then note "Fernhilfe" "$fh"
else fail "Fernhilfe:$(qa | grep 'FH_TEST_FAIL' | tail -1 | sed 's/.*AzeQA *: //') · $(echo "$fh" | tail -4 | tr '\n' ' ')"; fi
shot "test17-fernhilfe"
alive || fail "Fernhilfe: App nicht mehr da"
# echter Briefkasten (ntfy.sh) vom Test-Rechner aus: kleine Nachricht + Anhang wie die App sie schickt
t="azefhci$RANDOM$RANDOM"
r1=$(curl -s -m 20 -d "AZF1:test" "https://ntfy.sh/$t" | head -c 200)
head -c 6000 /dev/urandom | base64 -w0 > /tmp/fh_big.txt
r2=$(curl -s -m 30 -X PUT -H "Filename: aze.txt" --data-binary @/tmp/fh_big.txt "https://ntfy.sh/$t" | head -c 300)
sleep 2
r3=$(curl -s -m 20 "https://ntfy.sh/$t/json?poll=1&since=all" | head -c 900)
r4=$(curl -s -N -m 6 "https://ntfy.sh/$t/json?since=all" | head -c 900)
u=$(echo "$r4$r3" | grep -o 'https://ntfy.sh/file/[A-Za-z0-9]*\.txt' | head -1)
r5=$( [ -n "$u" ] && curl -s -m 20 "$u" | wc -c)
cors=$(curl -s -m 10 -o /dev/null -D - -H "Origin: https://postmen1971.github.io" "https://ntfy.sh/$t/json?poll=1" | grep -i "access-control-allow-origin" | tr -d '\r')
cors2=$( [ -n "$u" ] && curl -s -m 10 -o /dev/null -D - -H "Origin: https://postmen1971.github.io" "$u" | grep -i "access-control-allow-origin" | tr -d '\r')
note "Fernhilfe ntfy.sh" "klein: $r1 · Anhang: $r2 · abholen (poll): $r3 · Strom: $r4 · Anhang geladen: $r5 Bytes · CORS: $cors / Anhang: $cors2"

log "== Test 18: Einstellungen öffnen zugeklappt (nur App-Update offen) – auf-/zuklappen mit Fernbedienung und Touch"
adb shell wm size 540x960; adb shell wm density 160; sleep 2
p0=$(count "POS Handy-Eingabe starten|"); a0=$(count "SEC_AUF"); z0=$(count "SEC_ZU"); pA0=$(count "POS Ändern|")
adb shell am start -S -n $PKG/.MainActivity --es aze_test_device tv --ez aze_test_settings true --ez aze_test_sections_closed true >/dev/null; sleep 6
focus_to "SET Playlists" KEYCODE_DPAD_DOWN 5 || fail "Einstellungen: „Playlists“ links nicht erreichbar"; sleep 1
shot "test18-zugeklappt"
[ "$(count "POS Handy-Eingabe starten|")" -eq "$p0" ] || fail "Einstellungen: „Playlist vom Handy eingeben“ ist beim Öffnen schon aufgeklappt"
adb shell input keyevent KEYCODE_DPAD_RIGHT; sleep 1
f1=$(qa | grep -o "FOCUS .*" | tail -1)
case "$f1" in "FOCUS SEC "*) ;; *) fail "Fernbedienung: ▶ landet nicht auf einer Abschnitts-Überschrift ($f1)";; esac
t1="${f1#FOCUS SEC }"; n0=$(count "SEC_")
adb shell input keyevent KEYCODE_DPAD_CENTER; sleep 1.5
[ "$(count "SEC_")" -gt "$n0" ] || fail "Fernbedienung: OK klappt „$t1“ nicht auf/zu"
f2=$(qa | grep -o "FOCUS .*" | tail -1); [ "$f2" = "$f1" ] || fail "Fernbedienung: Markierung nach dem Klappen verloren ($f1 → $f2)"
shot "test18-geklappt"
n1=$(count "SEC_")
adb shell input keyevent KEYCODE_DPAD_CENTER; sleep 1.5
[ "$(count "SEC_")" -gt "$n1" ] || fail "Fernbedienung: zweites OK klappt „$t1“ nicht zurück"
f3=$(qa | grep -o "FOCUS .*" | tail -1); [ "$f3" = "$f1" ] || fail "Fernbedienung: Markierung nach dem Zurückklappen verloren ($f1 → $f3)"
last=$(qa | grep -oF -e "SEC_AUF $t1" -e "SEC_ZU $t1" | tail -1)
adb shell input keyevent KEYCODE_DPAD_DOWN; sleep 1
f4=$(qa | grep -o "FOCUS .*" | tail -1)
if [ "${last%% *}" = "SEC_ZU" ]; then
  case "$f4" in "FOCUS SEC "*) [ "$f4" != "$f1" ] || fail "Fernbedienung: ▼ kommt nicht zum nächsten Abschnitt";; *) fail "Fernbedienung: ▼ landet nicht auf dem nächsten Abschnitt ($f4)";; esac
else
  [ "$f4" != "$f1" ] || fail "Fernbedienung: ▼ bewegt die Markierung nicht"
fi
# Touch: Abschnitt „Playlists“ per Antippen auf und zu
T="Freie Sender (iptv-org)"
[ "$(count "POS Ändern|")" -gt "$pA0" ] || fail "Einstellungen: „Playlists“ (grundlegend) ist beim Öffnen nicht offen"
a1=$(count "SEC_AUF $T"); z1=$(count "SEC_ZU $T")
tap "SEC $T" || fail "Touch: Abschnitt „$T“ nicht antippbar"
sleep 1.5; [ "$(count "SEC_AUF $T")" -gt "$a1" ] || fail "Touch: Antippen klappt „$T“ nicht auf"
shot "test18-touch-auf"
tap "SEC $T" || true
sleep 1.5; [ "$(count "SEC_ZU $T")" -gt "$z1" ] || fail "Touch: zweites Antippen klappt „$T“ nicht zu"
# System: App-Update ist von selbst offen
u0=$(count "POS Nach Update suchen|")
tap "SET System & Info" || fail "Touch: Bereich „System & Info“ nicht antippbar"
sleep 2; shot "test18-system"
[ "$(count "POS Nach Update suchen|")" -gt "$u0" ] || fail "Einstellungen: „App-Update“ ist beim Öffnen nicht offen"
note "Einstellungen zugeklappt" "Markierung: $f1 → nach OK $f2 → nach OK $f3 → ▼ $f4 · Abschnitte auf: $(count SEC_AUF) zu: $(count SEC_ZU)"
alive || fail "Einstellungen zugeklappt: App nicht mehr da"
adb shell wm size reset; adb shell wm density reset

log "== Test 19: Zuletzt gesehen (Sender ≥ 5 s → Liste, kurz gezappt zählt nicht, in Favoriten ohne Doppelte, leeren)"
T19=$(date +%H:%M:%S)
adb shell wm size 540x960; adb shell wm density 160; sleep 2
n=$(count "FIRST_FRAME"); r0=$(count "RECENT_ADD")
adb shell am start -S -n $PKG/.MainActivity --es aze_test_device tv --ez aze_test_recent true >/dev/null
sleep 3; wait_for "FIRST_FRAME" $((n+1)) 40 >/dev/null
sleep 7                                   # erster Sender ≥ 5 s
channel 2; sleep 7                        # zweiter ≥ 5 s
channel 3; sleep 2                        # nur kurz – darf NICHT in die Liste
kurz=$(qa | grep -o "RECENT_WAIT .*" | tail -1 | sed 's/RECENT_WAIT //'); k0=$(count "RECENT_ADD $kurz (")
channel 4; sleep 7                        # dritter ≥ 5 s
added=$(( $(count "RECENT_ADD") - r0 ))
note "Zuletzt gesehen" "$(qa | grep -E "RECENT_(WAIT|ADD)" | tail -8)"
[ "$added" -ge 3 ] || fail "Zuletzt gesehen: nur $added Sender gemerkt (erwartet 3)"
[ -n "$kurz" ] && [ "$(count "RECENT_ADD $kurz (")" -gt "$k0" ] && fail "Zuletzt gesehen: kurz gezappter Sender „$kurz“ wurde gemerkt"
# Liste öffnen → Gruppen → „↺ Zuletzt gesehen“
o=$(count "LIST_OPEN")
adb shell input keyevent KEYCODE_DPAD_LEFT; sleep 2
adb shell input keyevent KEYCODE_DPAD_LEFT; sleep 2
# erst ganz nach oben (Kopfzeile „Alle Playlists“), dann ▼ – unabhängig davon, in welcher Gruppe der Sender gerade läuft
focus_to "P Alle Playlists" KEYCODE_DPAD_UP 40 >/dev/null
# Aziz 10.12.: Rundlauf in den Gruppen – ▲ ganz oben → ganz unten, ▼ ganz unten → wieder ganz oben
if [ "$(qa | grep -o "FOCUS .*" | tail -1)" = "FOCUS P Alle Playlists" ]; then
  nr=$(count "GRUPPEN_RUNDLAUF unten")
  adb shell input keyevent KEYCODE_DPAD_UP; sleep 2
  [ "$(count "GRUPPEN_RUNDLAUF unten")" -gt "$nr" ] || fail "Gruppen: ▲ ganz oben springt nicht ans Ende"
  shot "test19-gruppen-rundlauf-unten"
  adb shell input keyevent KEYCODE_DPAD_DOWN; sleep 2
  [ "$(qa | grep -o "FOCUS .*" | tail -1)" = "FOCUS P Alle Playlists" ] || fail "Gruppen: ▼ ganz unten springt nicht wieder nach oben ($(qa | grep -o 'FOCUS .*' | tail -1))"
  note "Gruppen-Rundlauf" "$(qa | grep -E 'GRUPPEN_RUNDLAUF' | tail -2 | tr '\n' ' ')"
fi
if focus_to "G Zuletzt gesehen" KEYCODE_DPAD_DOWN 4; then
  shot "test19-gruppen"
  adb shell input keyevent KEYCODE_DPAD_CENTER; sleep 2; shot "test19-liste"
  qa | grep -o "LIST_OPEN .*" | tail -1 | grep -q "LIST_OPEN Zuletzt gesehen" || fail "Zuletzt gesehen: Gruppe öffnet nicht ($(qa | grep -o 'LIST_OPEN .*' | tail -1))"
  # ▲ vom ersten Sender → Knöpfe
  if focus_to "★ Alle zu Favoriten hinzufügen" KEYCODE_DPAD_UP 3; then
    for runde in 1 2; do
      f0=$(count "RECENT_FAV")
      adb shell input keyevent KEYCODE_DPAD_CENTER; sleep 1.5; shot "test19-rueckfrage-$runde"
      focus_to "Hinzufügen" KEYCODE_DPAD_RIGHT 3 || fail "Zuletzt gesehen: Rückfrage ohne „Hinzufügen“ ($(qa | grep -o 'FOCUS .*' | tail -1))"
      adb shell input keyevent KEYCODE_DPAD_CENTER; sleep 2
      [ "$(count "RECENT_FAV")" -gt "$f0" ] || fail "Zuletzt gesehen: „Alle zu Favoriten“ hat nichts getan (Runde $runde)"
      focus_to "★ Alle zu Favoriten hinzufügen" KEYCODE_DPAD_UP 4 || true
    done
    fav=$(qa | grep -o "RECENT_FAV .*" | tail -2)
    note "Zuletzt gesehen → Favoriten" "$fav"
    echo "$fav" | head -1 | grep -q "RECENT_FAV +[1-9]" || qhas "RECENT_FAV +[1-9]" || fail "Zuletzt gesehen: kein Sender in die Favoriten übernommen ($fav)"
    echo "$fav" | tail -1 | grep -q "RECENT_FAV +0" || fail "Zuletzt gesehen: zweites Übernehmen hat Doppelte eingetragen ($fav)"
    # Liste leeren
    if focus_to "Liste leeren" KEYCODE_DPAD_DOWN 3; then
      c0=$(count "RECENT_CLEAR")
      adb shell input keyevent KEYCODE_DPAD_CENTER; sleep 1.5
      focus_to "Leeren" KEYCODE_DPAD_RIGHT 3; adb shell input keyevent KEYCODE_DPAD_CENTER; sleep 2; shot "test19-geleert"
      [ "$(count "RECENT_CLEAR")" -gt "$c0" ] || fail "Zuletzt gesehen: „Liste leeren“ hat nichts getan"
    else fail "Zuletzt gesehen: „Liste leeren“ nicht erreichbar ($(qa | grep -o 'FOCUS .*' | tail -1))"; fi
    # Zappen nur in den Favoriten (Aziz 03.12.): Sender aus „Favoriten“ gewählt → Programm +/- bleibt in den Favoriten
    adb shell input keyevent KEYCODE_BACK; sleep 2
    if focus_to "G Favoriten" KEYCODE_DPAD_UP 14; then
      n0=$(qa | wc -l)
      adb shell input keyevent KEYCODE_DPAD_RIGHT; sleep 2
      favs=$(qa | tail -n +$((n0+1)) | grep -oE ": POS C [^|]+" | sed 's/: POS C //' | sort -u)
      nb=$(count "ZAP_BEREICH FAVORITES")
      adb shell input keyevent KEYCODE_DPAD_CENTER; sleep 3
      [ "$(count "ZAP_BEREICH FAVORITES")" -gt "$nb" ] || fail "Favoriten-Zappen: Auswahl aus den Favoriten nicht erkannt"
      raus=""
      for i in 1 2 3 4; do
        adb shell input keyevent KEYCODE_CHANNEL_UP; sleep 2
        z=$(qa | grep -o "ZAP_START .*" | tail -1 | sed 's/ZAP_START //')
        echo "$favs" | grep -qxF "$z" || raus="$raus $z"
      done
      note "Favoriten-Zappen" "Favoriten: $(echo "$favs" | tr '\n' ',') · gezappt bis: $(qa | grep -o 'ZAP_START .*' | tail -4 | sed 's/ZAP_START //' | tr '\n' ',')"
      [ -z "$raus" ] || fail "Favoriten-Zappen: Programm + verließ die Favoriten ($raus)"
    else note "Favoriten-Zappen" "Gruppe „Favoriten“ nicht erreicht ($(qa | grep -o 'FOCUS .*' | tail -2 | tr '\n' ' ')) – nicht geprüft"; fi
  else fail "Zuletzt gesehen: Knöpfe mit ▲ nicht erreichbar ($(qa | grep -o 'FOCUS .*' | tail -2 | tr '\n' ' '))"; fi
else fail "Zuletzt gesehen: Gruppe in der Übersicht nicht gefunden ($(qa | grep -o 'FOCUS .*' | tail -2 | tr '\n' ' '))"; fi
alive || fail "Zuletzt gesehen: App nicht mehr da"
hang_check "Zuletzt gesehen" "$T19"
adb shell wm size reset; adb shell wm density reset

log "== Test 20: Neues Schnellmenü (Leiste unten / Seitenleiste) und neue Film-/Serien-Details in Fernseher-Größe"
T20=$(date +%H:%M:%S)
adb shell wm size 540x960; adb shell wm density 160; sleep 2      # wie Test 19: quer ca. 960×516 dp wie ein Fernseher
for st in 0 1; do
  n=$(count "FIRST_FRAME")
  adb shell am start -S -n $PKG/.MainActivity --es aze_test_device tv --ei aze_test_quickstyle $st >/dev/null
  sleep 3; wait_for "FIRST_FRAME" $((n+1)) 40 >/dev/null; sleep 4
  nf=$(count "FOCUS QM Ton")
  adb shell input keyevent KEYCODE_PROG_GREEN; sleep 2
  if [ "$(count "FOCUS QM Ton")" -gt "$nf" ]; then
    shot "test20-schnellmenue-$st"
    # Aziz 13.12.: „Programm“ raus, alle Kacheln auf einer Seite, „Sender suchen“ unter „Wechseln zu“
    qhas -F "POS QM Programm|" && fail "Schnellmenü $st: Kachel „Programm“ ist noch da"
    qhas -F "POS QM Sender suchen|" || fail "Schnellmenü $st: „Sender suchen“ fehlt unter „Wechseln zu“"
    if [ "$st" = 0 ]; then
      # ganz rechts „Mehr …“ muss ohne Weiterblättern vollständig zu sehen sein (gleich breit sichtbar wie „Ton“)
      wt=$(qa | grep -F "POS QM Ton|" | tail -1 | cut -d'|' -f5); wm=$(qa | grep -F "POS QM Mehr|" | tail -1 | cut -d'|' -f5)
      log "Schnellmenü: sichtbare Breite Ton=$wt Mehr=$wm"
      [ "${wm:-0}" -ge $(( ${wt:-999} - 3 )) ] || fail "Schnellmenü: nicht alle Kacheln auf einer Seite („Mehr …“ sichtbar ${wm:-0} px, „Ton“ ${wt:-?} px)"
    fi
    if [ "$st" = 0 ]; then focus_to "QM Mehr" KEYCODE_DPAD_RIGHT 8; else focus_to "QM Mehr" KEYCODE_DPAD_DOWN 8; fi
    if [ "$(qa | grep -o "FOCUS .*" | tail -1)" = "FOCUS QM Mehr" ]; then
      m=$(count "QM_MEHR auf")
      adb shell input keyevent KEYCODE_DPAD_CENTER; sleep 2; shot "test20-schnellmenue-$st-mehr"
      [ "$(count "QM_MEHR auf")" -gt "$m" ] || fail "Schnellmenü $st: „Mehr …“ klappt nicht auf"
      qa | grep -o "FOCUS .*" | tail -1 | grep -qE "^FOCUS QM (Dolby-Ton umwandeln|Lippensynchron)" || fail "Schnellmenü $st: Markierung nicht im aufgeklappten „Mehr …“ ($(qa | grep -o 'FOCUS .*' | tail -1))"
      z=$(count "QM_MEHR zu")
      adb shell input keyevent KEYCODE_BACK
      for i in 1 2 3 4 5; do [ "$(count "QM_MEHR zu")" -gt "$z" ] && break; sleep 1; done
      [ "$(count "QM_MEHR zu")" -gt "$z" ] || fail "Schnellmenü $st: Zurück klappt „Mehr …“ nicht zu ($(qa | grep -E 'QM_' | tail -3 | tr '\n' ' '))"
      sleep 1
      [ "$(qa | grep -o "FOCUS .*" | tail -1)" = "FOCUS QM Mehr" ] || fail "Schnellmenü $st: nach dem Zuklappen steht die Markierung nicht auf „Mehr …“ ($(qa | grep -o 'FOCUS .*' | tail -1))"
    else fail "Schnellmenü $st: „Mehr …“ mit der Fernbedienung nicht erreichbar ($(qa | grep -o 'FOCUS .*' | tail -2 | tr '\n' ' '))"; fi
    g=$(count "GONE QM Ton")
    adb shell input keyevent KEYCODE_BACK
    for i in 1 2 3 4; do [ "$(count "GONE QM Ton")" -gt "$g" ] && break; sleep 1; done
    [ "$(count "GONE QM Ton")" -gt "$g" ] || fail "Schnellmenü $st: Zurück schließt das Menü nicht ($(qa | grep -E 'QM_' | tail -3 | tr '\n' ' '))"
    # „Sender suchen“ im Schnellmenü öffnet die Sendersuche
    sleep 1; nf=$(count "FOCUS QM Ton")
    adb shell input keyevent KEYCODE_PROG_GREEN; sleep 2
    if [ "$(count "FOCUS QM Ton")" -gt "$nf" ]; then
      # ▼ bis in die Reihe „Wechseln zu“, dann ◀ bis ganz links („Sender suchen“ steht vorn)
      # Seitenleiste (16.12.): „Wechseln zu“ in zwei Reihen – „Sender suchen“ steht oben links
      if [ "$st" = 0 ]; then focus_to "QM Sender suchen" KEYCODE_DPAD_DOWN 3; else focus_to "QM Sender suchen" KEYCODE_DPAD_DOWN 14; fi \
        || focus_to "QM Sender suchen" KEYCODE_DPAD_LEFT 4 \
        || focus_to "QM Sender suchen" KEYCODE_DPAD_UP 1 \
        || { focus_to "QM Entdecken" KEYCODE_DPAD_UP 1 || true; focus_to "QM Sender suchen" KEYCODE_DPAD_LEFT 4; }
      if [ "$(qa | grep -o "FOCUS .*" | tail -1)" = "FOCUS QM Sender suchen" ]; then
        ns=$(count "SENDERSUCHE auf")
        adb shell input keyevent KEYCODE_DPAD_CENTER; sleep 2
        [ "$(count "SENDERSUCHE auf")" -gt "$ns" ] || fail "Schnellmenü $st: „Sender suchen“ öffnet die Suche nicht"
        shot "test20-schnellmenue-$st-suche"
        adb shell input keyevent KEYCODE_BACK; sleep 1
      else fail "Schnellmenü $st: „Sender suchen“ nicht erreichbar ($(qa | grep -o 'FOCUS .*' | tail -2 | tr '\n' ' '))"; adb shell input keyevent KEYCODE_BACK; sleep 1; fi
    fi
  else fail "Schnellmenü $st: öffnet nicht oder Markierung nicht auf „Ton“ ($(qa | grep -o 'FOCUS .*' | tail -2 | tr '\n' ' '))"; fi
done
adb shell am start -S -n $PKG/.MainActivity --ei aze_test_quickstyle 0 >/dev/null; sleep 3
# Film- und Serien-Details in Fernseher-Größe (Bild für die Kontrolle der neuen Gestaltung)
c=$(count "VOD_CAT")
adb shell am start -S -n $PKG/.MainActivity --es aze_test_device tv --es aze_test_xtream "http://10.0.2.2:8090" --ez aze_test_vod true >/dev/null
wait_for "VOD_CAT" $((c+1)) 60 >/dev/null; sleep 3
# Neue Übersicht (Aziz 30.11.): großes Bild oben, Cover über die ganze Breite. Beim Öffnen stehen zuerst die
# Kategorien offen (Aziz 01.12.: man sucht sich aus, wo man hineingeht); ▶ = zu den Covern, ◀ am Rand = wieder auf,
# ◀ in der Leiste = Menü, OK auf „Filme“ im Menü = Kategorien bleiben offen
sleep 2; shot "test20-uebersicht-kategorien"
f0=$(qa | grep -o "FOCUS .*" | tail -1)
echo "$f0" | grep -q "^FOCUS K " || fail "Übersicht (TV): beim Öffnen stehen die Kategorien nicht offen ($f0)"
nk=$(count "VOD_KATEGORIEN auf"); nz=$(count "VOD_KATEGORIEN zu")
adb shell input keyevent KEYCODE_DPAD_RIGHT; sleep 2
[ "$(count "VOD_KATEGORIEN zu")" -gt "$nz" ] || fail "Übersicht (TV): ▶ blendet die Kategorien nicht aus"
f1=$(qa | grep -o "FOCUS .*" | tail -1)
[ "$f1" = "FOCUS V 1" ] || fail "Übersicht (TV): nach ▶ steht die Markierung nicht auf dem ersten Cover ($f1)"
shot "test20-uebersicht"
adb shell input keyevent KEYCODE_DPAD_LEFT; sleep 2
[ "$(count "VOD_KATEGORIEN auf")" -gt "$nk" ] || fail "Übersicht (TV): ◀ blendet die Kategorien nicht ein ($(qa | grep -o 'FOCUS .*' | tail -1))"
qa | grep -o "FOCUS .*" | tail -1 | grep -q "^FOCUS K " || fail "Übersicht (TV): Markierung steht nicht in den Kategorien ($(qa | grep -o 'FOCUS .*' | tail -1))"
# Menü: ◀ in der Leiste, dann ▼ auf „Filme“ und OK – die Kategorien müssen offen bleiben
nz=$(count "VOD_KATEGORIEN zu")
adb shell input keyevent KEYCODE_DPAD_LEFT; sleep 2
for i in 1 2 3; do qa | grep -o "FOCUS .*" | tail -1 | grep -q "^FOCUS M Filme$" && break; adb shell input keyevent KEYCODE_DPAD_DOWN; sleep 1; done
if qa | grep -o "FOCUS .*" | tail -1 | grep -q "^FOCUS M Filme$"; then
  adb shell input keyevent KEYCODE_DPAD_CENTER; sleep 3
  fm=$(qa | grep -o "FOCUS .*" | tail -1)
  echo "$fm" | grep -q "^FOCUS K " || fail "Übersicht (TV): OK auf „Filme“ im Menü landet nicht in den Kategorien ($fm)"
  [ "$(count "VOD_KATEGORIEN zu")" -eq "$nz" ] || fail "Übersicht (TV): OK auf „Filme“ im Menü schließt die Kategorien"
  shot "test20-menue-filme-ok"
else fail "Übersicht (TV): Menü-Eintrag „Filme“ nicht erreicht ($(qa | grep -o 'FOCUS .*' | tail -3 | tr '\n' ' '))"; fi
adb shell input keyevent KEYCODE_DPAD_RIGHT; sleep 2
qa | grep -o "FOCUS .*" | tail -1 | grep -q "^FOCUS V " || fail "Übersicht (TV): nach ▶ steht die Markierung nicht wieder auf einem Cover ($(qa | grep -o 'FOCUS .*' | tail -1))"
note "Übersicht (TV)" "Start $f0 · ▶ → $f1 · ◀ → Kategorien · Menü „Filme“ OK → ${fm:-?} · ▶ → $(qa | grep -o 'FOCUS .*' | tail -1)"
adb shell input keyevent KEYCODE_DPAD_RIGHT; sleep 3   # ruht > 0,6 s: Inhaltsangabe und Szenenbild oben
shot "test20-uebersicht-2"
# ▼: die nächste Reihe rückt ganz nach oben (kein Rest der Reihe darüber), ▲ wieder zurück
adb shell input keyevent KEYCODE_DPAD_DOWN; sleep 2
shot "test20-reihe-unten"
adb shell input keyevent KEYCODE_DPAD_UP; sleep 2
adb shell input keyevent KEYCODE_DPAD_CENTER; sleep 3
sleep 3; shot "test20-film-details"
qa | grep -o "FOCUS .*" | tail -1 | grep -qE "^FOCUS (Abspielen|Weiterschauen ab)" || fail "Film-Details (TV): Abspielen bekam keine Markierung ($(qa | grep -o 'FOCUS .*' | tail -2 | tr '\n' ' '))"
pos_visible "Vormerken" || pos_visible "✓ Vorgemerkt" || fail "Film-Details (TV): Knopf „Vormerken“ fehlt"
c=$(count "VOD_CAT")
ne=$(count "POS E 1.1|")
adb shell am start -S -n $PKG/.MainActivity --es aze_test_device tv --es aze_test_xtream "http://10.0.2.2:8090" --ez aze_test_vod true --ez aze_test_series true >/dev/null
wait_for "VOD_CAT" $((c+1)) 60 >/dev/null; sleep 4
shot "test20-serien-uebersicht"
adb shell input keyevent KEYCODE_DPAD_RIGHT; sleep 2   # Kategorien zu, erstes Cover
adb shell input keyevent KEYCODE_DPAD_CENTER; sleep 3
sleep 3; shot "test20-serien-details"
[ "$(count "POS E 1.1|")" -gt "$ne" ] || fail "Serien-Details (TV): Folgenliste fehlt"
# kurzer Halt am Rand (Aziz 30.11.): ▲ von „Staffel 1“ zu den Knöpfen, sofort nochmal ▲ = 2 s nichts (statt vorige Serie)
nh=$(count "RAND_HALT")
adb shell "input keyevent 19; input keyevent 19"; sleep 2
[ "$(count "RAND_HALT")" -gt "$nh" ] || fail "Serien-Details (TV): kein kurzer Halt am Rand ($(qa | grep -o 'FOCUS .*' | tail -2 | tr '\n' ' '))"
# Staffel-Sprung (Aziz 03.12.): ▼ auf der letzten Folge von Staffel 1 → erste Folge von Staffel 2 (nicht die nächste Serie)
sleep 2
if focus_to "E 1.6" KEYCODE_DPAD_DOWN 12; then
  ns=$(count "STAFFEL_WEITER"); nw=$(count "VOD_WISCHEN")
  adb shell input keyevent KEYCODE_DPAD_DOWN; sleep 2
  shot "test20-staffel-2"
  note "Staffel-Sprung" "$(qa | grep -E 'STAFFEL_WEITER|FOCUS E ' | tail -3 | sed 's/.*AzeQA[^:]*: //' | tr '\n' ' ')"
  [ "$(count "STAFFEL_WEITER")" -gt "$ns" ] || fail "Serien-Details: ▼ auf der letzten Folge sprang nicht in Staffel 2 ($(qa | grep -o 'FOCUS .*' | tail -1))"
  [ "$(qa | grep -o 'FOCUS .*' | tail -1)" = "FOCUS E 2.1" ] || fail "Serien-Details: nach dem Staffel-Sprung nicht auf Folge 2.1 ($(qa | grep -o 'FOCUS .*' | tail -1))"
  [ "$(count "VOD_WISCHEN")" -eq "$nw" ] || fail "Serien-Details: ▼ auf der letzten Folge wechselte zur nächsten Serie statt zu Staffel 2"
else fail "Serien-Details: letzte Folge von Staffel 1 nicht erreichbar ($(qa | grep -o 'FOCUS .*' | tail -2 | tr '\n' ' '))"; fi
alive || fail "Test 20: App nicht mehr da"
hang_check "Schnellmenü/Details" "$T20"
adb shell wm size reset; adb shell wm density reset

log "== Test 21: Senderliste verwalten „Alle abwählen/anwählen“; nach einem Erwachsenen-Sender ohne Sender starten"
T21=$(date +%s)
so=$(count "SORT_OPEN"); na=$(count "SORT_ALLE_AUS"); nn=$(count "SORT_ALLE_AN")
adb shell am start -S -n $PKG/.MainActivity --ez aze_test_listeditor true >/dev/null
if wait_for "SORT_OPEN" $((so+1)) 30 >/dev/null; then
  sleep 2
  for i in 1 2 3; do qa | grep -o "FOCUS .*" | tail -1 | grep -q "^FOCUS Alle abwählen$" && break; adb shell input keyevent KEYCODE_DPAD_UP; sleep 1; done
  # nach einem Touch-Test war noch nichts markiert: ▲ landet dann auf „Sortieren“ – der Knopf liegt darunter
  focus_to "Alle abwählen" KEYCODE_DPAD_DOWN 4 || true
  if qa | grep -o "FOCUS .*" | tail -1 | grep -q "^FOCUS Alle abwählen$"; then
    adb shell input keyevent KEYCODE_DPAD_CENTER; sleep 2
    [ "$(count "SORT_ALLE_AUS")" -gt "$na" ] || fail "Alle abwählen: Knopf wirkt nicht"
    shot "test21-alle-abgewaehlt"
    qa | grep -o "FOCUS .*" | tail -1 | grep -q "^FOCUS Alle anwählen$" || fail "Alle abwählen: Knopf heißt danach nicht „Alle anwählen“ ($(qa | grep -o 'FOCUS .*' | tail -1))"
    adb shell input keyevent KEYCODE_DPAD_CENTER; sleep 2
    [ "$(count "SORT_ALLE_AN")" -gt "$nn" ] || fail "Alle anwählen: Knopf wirkt nicht"
  else fail "Senderliste verwalten: Knopf „Alle abwählen“ mit ▲ nicht erreicht ($(qa | grep -o 'FOCUS .*' | tail -2 | tr '\n' ' '))"; fi
else fail "Senderliste verwalten ging für Test 21 nicht auf"; fi
adb shell input keyevent KEYCODE_BACK; sleep 2
# Gegenprobe für Androids Vorschaubild: normaler Sender → Home → das Foto zeigt das Fernsehbild (hell)
LUM_NORMAL=""
f=$(count "FIRST_FRAME")
adb shell am start -S -n $PKG/.MainActivity --es aze_test_device tv --es aze_test_play_url "http://10.0.2.2:8090/ok.ts" >/dev/null
if wait_for "FIRST_FRAME" $((f+1)) 60 >/dev/null; then
  sleep 4; adb shell input keyevent KEYCODE_HOME; sleep 4
  LUM_NORMAL=$(snap_luma "test21-vorschau-normaler-sender")
fi
# Erwachsenen-Sender schauen, Home, zurück: Kanal 1 läuft (Aziz 10.12.; vorher ohne Sender + Liste offen)
c=$(count "TEST_PLAY Test X"); f=$(count "FIRST_FRAME"); nbs=$(count "BILDSCHUTZ an")
adb shell am start -S -n $PKG/.MainActivity --es aze_test_device tv --ez aze_test_adult_filter false --es aze_test_playlist "http://10.0.2.2:8090/erwachsene.m3u" --es aze_test_play_url "http://10.0.2.2:8090/ok.ts?x=1" >/dev/null
if wait_for "TEST_PLAY Test X" $((c+1)) 90 >/dev/null && wait_for "FIRST_FRAME" $((f+1)) 30 >/dev/null; then
  sleep 5   # gespeichert wird der letzte Sender nach 2,5 s
  [ "$(count "BILDSCHUTZ an")" -gt "$nbs" ] || fail "Erwachsenen-Sender: kein Schutz vor Androids Vorschaubild (BILDSCHUTZ an fehlt)"
  no=$(count "OHNE_SENDER nach Hintergrund"); nl=$(count "LISTE_OHNE_SENDER"); nba=$(count "BILDSCHUTZ aus")
  adb shell input keyevent KEYCODE_HOME; sleep 4
  [ "$(count "OHNE_SENDER nach Hintergrund")" -gt "$no" ] || fail "Erwachsenen-Sender: beim Verlassen der App nicht abgewählt"
  [ "$(count "BILDSCHUTZ aus")" -eq "$nba" ] || fail "Erwachsenen-Sender: Bildschutz beim Verlassen schon wieder aus"
  # Aziz 05.12.: beim Zurückholen zeigte Android das letzte Bild als Standbild – das Foto muss jetzt schwarz sein
  LUM_ADULT=$(snap_luma "test21-vorschau-erwachsenen-sender")
  note "Androids Vorschaubild" "Helligkeit 0–255 · normaler Sender: ${LUM_NORMAL:-nicht lesbar} · Erwachsenen-Sender: ${LUM_ADULT:-nicht lesbar}"
  # schwarz heißt < 20 (1.0.395 war es Androids Grau 48 – kein Fernsehbild, aber auch nicht schwarz)
  if [ -n "$LUM_ADULT" ] && [ "$LUM_ADULT" -ge 20 ]; then fail "Erwachsenen-Sender: Androids Vorschaubild ist nicht schwarz (Helligkeit $LUM_ADULT, Fernsehbild ${LUM_NORMAL:-?})"; fi
  [ -n "$LUM_ADULT" ] || echo "::warning title=Androids Vorschaubild::nicht messbar – Gründe stehen als [snap_luma] im Protokoll"
  # Aziz 10.12.: zurück in der App läuft Kanal 1 (nie der Erwachsenen-Sender), statt ohne Sender mit offener Liste
  f=$(count "FIRST_FRAME"); nk=$(count "START_KANAL_1")
  adb shell am start -n $PKG/.MainActivity --es aze_test_device tv >/dev/null
  wait_for "START_KANAL_1" $((nk+1)) 20 >/dev/null || fail "Erwachsenen-Sender: nach Rückkehr startet nicht Kanal 1"
  wait_for "FIRST_FRAME" $((f+1)) 30 >/dev/null || fail "Erwachsenen-Sender: nach Rückkehr kommt kein Bild von Kanal 1"
  qa | grep "START_KANAL_1" | tail -1 | grep -q "Test X" && fail "Erwachsenen-Sender: nach Rückkehr wieder der Erwachsenen-Sender"
  sleep 2; shot "test21-zurueck-kanal-1"
  # Erwachsenen-Sender noch einmal wählen (Nummer der Erwachsenen-Gruppe per Test-Haken), dann App ganz neu starten
  c=$(count "TEST_PLAY Test X"); f=$(count "FIRST_FRAME")
  adb shell am start -S -n $PKG/.MainActivity --es aze_test_device tv --ez aze_test_adult_filter false --es aze_test_play_url "http://10.0.2.2:8090/ok.ts?x=1" >/dev/null
  wait_for "TEST_PLAY Test X" $((c+1)) 60 >/dev/null; wait_for "FIRST_FRAME" $((f+1)) 30 >/dev/null; sleep 5
  ns=$(count "START_ZULETZT"); nk=$(count "START_KANAL_1"); f=$(count "FIRST_FRAME")
  adb shell am start -S -n $PKG/.MainActivity --es aze_test_device tv >/dev/null
  wait_for "START_ZULETZT" $((ns+1)) 30 >/dev/null || fail "Erwachsenen-Sender: App-Start merkt nicht, dass zuletzt ein Erwachsenen-Sender lief"
  wait_for "START_KANAL_1" $((nk+1)) 40 >/dev/null || fail "Erwachsenen-Sender: App-Start beginnt nicht mit Kanal 1"
  wait_for "FIRST_FRAME" $((f+1)) 30 >/dev/null || fail "Erwachsenen-Sender: beim App-Start kein Bild von Kanal 1"
  qa | grep "START_KANAL_1" | tail -1 | grep -q "Test X" && fail "Erwachsenen-Sender: App-Start wieder mit dem Erwachsenen-Sender"
  sleep 2; shot "test21-start-kanal-1"
  note "Kanal 1 nach Erwachsenen-Sender" "$(qa | grep -E 'OHNE_SENDER|START_ZULETZT|START_KANAL_1|TEST_PLAY Test X' | tail -6 | tr '\n' ' ')"
else fail "Erwachsenen-Test-Sender startet nicht"; fi
alive || fail "Test 21: App nicht mehr da"
hang_check "Alle abwählen / ohne Sender" "$T21"

log "== Test 22: Live-TV stoppt bei Filmen & Serien, Verlauf bei Filmen, Startauswahl (Fernseher)"
T22=$(date +%H:%M:%S)
adb shell wm size 540x960; adb shell wm density 160; sleep 2
audio_on() { adb shell dumpsys audio 2>/dev/null | grep -c "state:started" || true; }
# a) Live-TV läuft (Test 1 Normal), dann über das Seitenmenü zu „Filme“: Live-TV muss sofort aufhören (Aziz 02.12.)
f=$(count "FIRST_FRAME"); c=$(count "VOD_CAT")
adb shell am start -S -n $PKG/.MainActivity --es aze_test_device tv --ez aze_test_adult_filter true --es aze_test_xtream "http://10.0.2.2:8090" --es aze_test_play_url "http://10.0.2.2:8090/ok.ts" >/dev/null
if wait_for "FIRST_FRAME" $((f+1)) 60 >/dev/null; then
  sleep 5; a1=$(audio_on)
  adb shell input keyevent KEYCODE_DPAD_LEFT; sleep 2
  for i in 1 2 3; do qa | grep -o "FOCUS .*" | tail -1 | grep -q "^FOCUS M " && break; adb shell input keyevent KEYCODE_DPAD_LEFT; sleep 1.5; done
  if focus_to "M Filme" KEYCODE_DPAD_DOWN 8; then
    ls0=$(count "LIVE_STOP")
    adb shell input keyevent KEYCODE_DPAD_CENTER
    wait_for "VOD_CAT" $((c+1)) 60 >/dev/null
    [ "$(count "LIVE_STOP")" -gt "$ls0" ] || fail "Filme über das Menü: Live-TV wurde nicht beendet"
    sleep 3; t0=$(ticks | wc -l); sleep 6; t1=$(ticks | wc -l); a2=$(audio_on)
    note "Live-TV beim Wechsel zu Filmen" "Live-Messzeilen in 6 s: $((t1-t0)) · Tonspuren aktiv: vorher $a1, in Filme $a2"
    [ "$t1" -eq "$t0" ] || fail "Filme: Live-TV läuft im Hintergrund weiter ($((t1-t0)) Messzeilen in 6 s)"
    # (dumpsys audio zählt auch längst beendete Tonspuren mit – darum nur als Hinweis; maßgeblich sind die Messzeilen)
    shot "test22-filme-ohne-live"
  else fail "Seitenmenü: „Filme“ nicht erreicht ($(qa | grep -o 'FOCUS .*' | tail -3 | tr '\n' ' '))"; fi
else fail "Test 22: Test-Sender startet nicht"; fi
# b) Verlauf: Film 12 s abspielen → oben „↺ Zuletzt gesehen“, Menütaste entfernt ihn wieder
qa | grep -o "FOCUS .*" | tail -1 | grep -q "^FOCUS K " || { adb shell input keyevent KEYCODE_DPAD_LEFT; sleep 2; }
adb shell input keyevent KEYCODE_DPAD_RIGHT; sleep 2
adb shell input keyevent KEYCODE_DPAD_CENTER; sleep 3
for i in $(seq 1 15); do qa | grep -o "FOCUS .*" | tail -1 | grep -qE "^FOCUS (Abspielen|Weiterschauen ab)" && break; sleep 1; done
if qa | grep -o "FOCUS .*" | tail -1 | grep -qE "^FOCUS (Abspielen|Weiterschauen ab)"; then
  nr=$(count "VOD_READY"); nv=$(count "VERLAUF_NEU")
  adb shell input keyevent KEYCODE_DPAD_CENTER
  wait_for "VOD_READY" $((nr+1)) 40 >/dev/null
  for i in $(seq 1 20); do [ "$(count "VERLAUF_NEU")" -gt "$nv" ] && break; sleep 1; done
  [ "$(count "VERLAUF_NEU")" -gt "$nv" ] || fail "Verlauf: Film wurde nach 10 s nicht aufgenommen ($(qa | grep -E 'VERLAUF|VOD_PLAY' | tail -2 | tr '\n' ' '))"
  for i in 1 2 3; do adb shell input keyevent KEYCODE_BACK; sleep 2; qa | grep -o "FOCUS .*" | tail -1 | grep -q "^FOCUS V " && break; done
  adb shell input keyevent KEYCODE_DPAD_LEFT; sleep 2
  if focus_to "K ↺ Zuletzt gesehen" KEYCODE_DPAD_UP 8 || focus_to "K ↺ Zuletzt gesehen" KEYCODE_DPAD_DOWN 10; then
    wait_for "VOD_CAT ↺ Zuletzt gesehen" 1 20 >/dev/null
    note "Verlauf" "$(qa | grep -E 'VOD_CAT ↺|VERLAUF_' | tail -4)"
    sleep 2; shot "test22-verlauf"
    adb shell input keyevent KEYCODE_DPAD_RIGHT; sleep 2
    # Aziz 25.12.: ▲ → „Alles löschen“ → bestätigen → leer mit „Rückgängig“ → alles wieder da
    na=$(count "VERLAUF_ALLES_WEG"); nz=$(count "VERLAUF_ZURUECK")
    adb shell input keyevent KEYCODE_DPAD_UP; sleep 1; shot "test22-verlauf-alles"
    qa | grep -o "FOCUS .*" | tail -1 | grep -q "Alles löschen" || fail "Verlauf: ▲ führt nicht zu „Alles löschen“ ($(qa | grep -o 'FOCUS .*' | tail -1))"
    adb shell input keyevent KEYCODE_DPAD_CENTER; sleep 2; shot "test22-verlauf-frage"
    adb shell input keyevent KEYCODE_DPAD_RIGHT; sleep 1; adb shell input keyevent KEYCODE_DPAD_CENTER; sleep 3; shot "test22-verlauf-leer"
    [ "$(count "VERLAUF_ALLES_WEG")" -gt "$na" ] || fail "Verlauf: „Alles löschen“ leert die Liste nicht"
    qa | grep -o "FOCUS .*" | tail -1 | grep -q "Rückgängig" || fail "Verlauf: nach dem Löschen steht die Markierung nicht auf „Rückgängig“ ($(qa | grep -o 'FOCUS .*' | tail -1))"
    adb shell input keyevent KEYCODE_DPAD_CENTER; sleep 3
    [ "$(count "VERLAUF_ZURUECK")" -gt "$nz" ] || fail "Verlauf: „Rückgängig“ holt die Liste nicht zurück"
    qa | grep -o "FOCUS .*" | tail -1 | grep -q "^FOCUS V " || fail "Verlauf: nach „Rückgängig“ steht die Markierung nicht auf einem Cover ($(qa | grep -o 'FOCUS .*' | tail -1))"
    ne=$(count "VERLAUF_ENTFERNT")
    adb shell input keyevent KEYCODE_MENU; sleep 2
    [ "$(count "VERLAUF_ENTFERNT")" -gt "$ne" ] || fail "Verlauf: Menütaste ☰ auf dem Cover entfernt den Film nicht ($(qa | grep -o 'FOCUS .*' | tail -1))"
  else fail "Verlauf: Kategorie „↺ Zuletzt gesehen“ fehlt ($(qa | grep -o 'FOCUS .*' | tail -3 | tr '\n' ' '))"; fi
else fail "Verlauf: Film-Details öffnen nicht ($(qa | grep -o 'FOCUS .*' | tail -2 | tr '\n' ' '))"; fi
# c) Startauswahl: kein Sender läuft; Filme → Zurück → Auswahl; Live-TV → Zurück (Liste, Gruppen) → Auswahl
ns=$(count "START_AUSWAHL zeigt"); f=$(count "FIRST_FRAME"); ls0=$(count "LIVE_STOP")
adb shell am start -S -n $PKG/.MainActivity --es aze_test_device tv --ei aze_test_start_screen 1 >/dev/null
if wait_for "START_AUSWAHL zeigt" $((ns+1)) 30 >/dev/null; then
  sleep 6
  [ "$(count "FIRST_FRAME")" -eq "$f" ] || fail "Startauswahl: im Hintergrund läuft schon ein Sender"
  shot "test22-startauswahl"
  [ "$(qa | grep -o 'FOCUS .*' | tail -1)" = "FOCUS START Live-TV" ] || fail "Startauswahl: Markierung nicht auf „Live-TV“ ($(qa | grep -o 'FOCUS .*' | tail -1))"
  c=$(count "VOD_CAT")
  adb shell input keyevent KEYCODE_DPAD_RIGHT; sleep 1
  if focus_to "START Filme" KEYCODE_DPAD_RIGHT 2; then
    adb shell input keyevent KEYCODE_DPAD_CENTER
    wait_for "VOD_CAT" $((c+1)) 60 >/dev/null; sleep 2
    [ "$(count "FIRST_FRAME")" -eq "$f" ] || fail "Startauswahl → Filme: Live-TV läuft im Hintergrund"
    for i in 1 2 3 4; do adb shell input keyevent KEYCODE_BACK; sleep 2; [ "$(count "START_AUSWAHL zeigt")" -gt "$((ns+1))" ] && break; done
    [ "$(count "START_AUSWAHL zeigt")" -gt "$((ns+1))" ] || fail "Startauswahl: Zurück aus Filmen führt nicht zur Auswahl ($(qa | grep -o 'FOCUS .*' | tail -2 | tr '\n' ' '))"
  else fail "Startauswahl: „Filme“ nicht erreichbar ($(qa | grep -o 'FOCUS .*' | tail -2 | tr '\n' ' '))"; fi
  sleep 2
  focus_to "START Live-TV" KEYCODE_DPAD_LEFT 3
  adb shell input keyevent KEYCODE_DPAD_CENTER
  if wait_for "FIRST_FRAME" $((f+1)) 40 >/dev/null; then
    sleep 4; nh=$(count "START_AUSWAHL zurück")
    for i in 1 2 3 4; do adb shell input keyevent KEYCODE_BACK; sleep 2; [ "$(count "START_AUSWAHL zurück")" -gt "$nh" ] && break; done
    [ "$(count "START_AUSWAHL zurück")" -gt "$nh" ] || fail "Startauswahl: Zurück aus Live-TV (Gruppen) führt nicht zur Auswahl"
    sleep 2
    [ "$(count "LIVE_STOP")" -gt "$ls0" ] || fail "Startauswahl: Live-TV läuft nach Zurück zur Auswahl weiter"
    t0=$(ticks | wc -l); sleep 5; [ "$(ticks | wc -l)" -eq "$t0" ] || fail "Startauswahl: Live-TV läuft unter der Auswahl weiter"
    shot "test22-startauswahl-zurueck"
  else fail "Startauswahl: „Live-TV“ startet keinen Sender"; fi
  note "Startauswahl" "$(qa | grep -E 'START_AUSWAHL|LIVE_STOP|FIRST_FRAME' | tail -10)"
else fail "Startauswahl erscheint nicht"; fi
alive || fail "Test 22: App nicht mehr da"
hang_check "Startauswahl/Verlauf" "$T22"
adb shell wm size reset; adb shell wm density reset

log "== Test 23: Handy hochkant (seit 02.12. dreht das Handy mit) – Startauswahl, Live-TV, Senderliste, Filme, Einstellungen"
T23=$(date +%H:%M:%S)
adb shell wm size 576x1280; adb shell wm density 235; sleep 2
ns=$(count "START_AUSWAHL zeigt")
adb shell am start -S -n $PKG/.MainActivity --es aze_test_device phone --ez aze_test_portrait true --ei aze_test_start_screen 1 >/dev/null
if wait_for "START_AUSWAHL zeigt" $((ns+1)) 30 >/dev/null; then
  sleep 3; WH=$(scr); SW=${WH%x*}; SH=${WH#*x}
  log "Handy hochkant: Bildschirm $WH"
  [ "$SW" -lt "$SH" ] || fail "Handy hochkant: Bildschirm ist nicht hochkant ($WH)"
  shot "test23-hochkant-startauswahl"
  for b in "START Live-TV" "START Filme" "START Serien" "Einstellungen"; do pos_visible "$b" || fail "Handy hochkant: „$b“ auf der Startauswahl nicht zu sehen"; done
  f=$(count "FIRST_FRAME")
  if tap "START Live-TV" && wait_for "FIRST_FRAME" $((f+1)) 40 >/dev/null; then
    sleep 4; shot "test23-hochkant-live"
    bar; sleep 1; shot "test23-hochkant-knopfleiste"
    tap "⋯ Menü" && { sleep 2; shot "test23-hochkant-schnellmenue"; adb shell input keyevent KEYCODE_BACK; sleep 1; }
    if open_list; then sleep 1; shot "test23-hochkant-senderliste"; swipe_r; sleep 1; shot "test23-hochkant-gruppen"
      # Zurück in den Gruppen führt zur Startauswahl (sie ist eingestellt)
      nh=$(count "START_AUSWAHL zurück"); adb shell input keyevent KEYCODE_BACK; sleep 2
      [ "$(count "START_AUSWAHL zurück")" -gt "$nh" ] || fail "Handy hochkant: Zurück aus den Gruppen führt nicht zur Startauswahl"
    else fail "Handy hochkant: Senderliste geht nicht auf"; fi
  else fail "Handy hochkant: Live-TV startet nicht"; fi
  # Filme: erst die Kategorien über die ganze Breite, Antippen → Cover, „‹ Kategorien“ → wieder die Liste
  c=$(count "VOD_CAT")
  adb shell am start -S -n $PKG/.MainActivity --es aze_test_device phone --ez aze_test_portrait true --ei aze_test_start_screen 1 >/dev/null
  sleep 6
  if tap "START Filme" && wait_for "VOD_CAT" $((c+1)) 60 >/dev/null; then
    sleep 3; shot "test23-hochkant-filme-kategorien"
    # Namen mit „|“ kann tap nicht lesen (Trennzeichen der POS-Zeile) → Mitte selbst ausrechnen
    kxy=$(qa | grep -F "POS K DE | Filme Action|" | tail -1 | awk -F'|' '{print $(NF-3), $(NF-2)}')
    nkz=$(count "VOD_KATEGORIEN zu")
    [ -n "$kxy" ] && adb shell input tap $kxy; sleep 2
    if [ "$(count "VOD_KATEGORIEN zu")" -gt "$nkz" ]; then
      sleep 4; shot "test23-hochkant-filme-cover"
      pos_visible "‹ Kategorien" || fail "Handy hochkant: „‹ Kategorien“ fehlt über den Covern"
      if tap "V 1"; then
        sleep 4; shot "test23-hochkant-film-details"
        pos_visible "Abspielen" || pos_visible "Weiterschauen ab" || pos_visible "Von vorn" || fail "Handy hochkant: „Abspielen“ ist in den Film-Details nicht zu sehen"
        tap "Zurück" || adb shell input keyevent KEYCODE_BACK; sleep 2
      else fail "Handy hochkant: Cover nicht antippbar"; fi
      tap "‹ Kategorien" && sleep 2
    else fail "Handy hochkant: Kategorie nicht antippbar"; fi
  else fail "Handy hochkant: Filme öffnen nicht"; fi
else fail "Handy hochkant: Startauswahl erscheint nicht"; fi
# Einstellungen hochkant: erst die Bereiche über die ganze Breite, Antippen öffnet den Bereich, „‹ Bereiche“ zurück
adb shell am start -S -n $PKG/.MainActivity --es aze_test_device phone --ez aze_test_portrait true --ez aze_test_settings true >/dev/null
sleep 6; shot "test23-hochkant-einstellungen"
if open_pane "Start"; then
  sleep 1; shot "test23-hochkant-startbildschirm"
  pos_visible "START AUSWAHL" || fail "Handy hochkant: Knopf „Erst die Auswahl“ nicht zu sehen"
  nl=$(count "SET_LISTE")
  tap "‹ Bereiche" || fail "Handy hochkant: „‹ Bereiche“ nicht antippbar"
  [ "$(count "SET_LISTE")" -gt "$nl" ] || fail "Handy hochkant: „‹ Bereiche“ führt nicht zur Liste"
  open_pane "Playlists" && { sleep 1; shot "test23-hochkant-playlists"; }
else fail "Handy hochkant: Bereich „Start“ öffnet nicht"; fi
alive || fail "Test 23: App nicht mehr da"
hang_check "Handy hochkant" "$T23"
# wieder wie vorher: Live-TV beim Start
adb shell am start -S -n $PKG/.MainActivity >/dev/null; sleep 3
adb shell wm size reset; adb shell wm density reset

# ═══ Durcheinander-Test (Aziz 02.12.: „in den Menüs hin und her, aus Versehen was Falsches drücken, OK wo nichts ist –
#     bleibt er hängen, kommt man nicht zurück oder vor?“). Zufällige Tasten mit festem Startwert (jeder Lauf gleich,
#     Fehler lassen sich nachstellen). Nach jedem Durchgang: läuft die App, hing sie (Herzschlag), kommt eine Taste
#     noch an, und führt Zurück wieder heraus?
in_front() { adb shell dumpsys window 2>/dev/null | grep -E "mCurrentFocus|mFocusedApp" | grep -q "$PKG"; }
# Reaktionen der App auf Tasten (Markierung bewegt, Liste auf/zu, Bereich gewechselt, Sender gewechselt, Film-Taste …)
REACT=': (FOCUS |ZAP_START|LIST_OPEN|LIST_CLOSED|VOD_KATEGORIEN|VOD_KEY|SET_PANE|SET_LISTE|QM_|START_AUSWAHL|MV_|SEC_|SKOR_|VOD_WISCHEN|RAND_HALT|VOD_PLAY|VOD_SUCHE|PLAYLIST_|GONE QM)'
reacts() { qa | grep -cE "$REACT" || true; }
# Taste kommt an? DOWN, UP, RIGHT, LEFT nacheinander, bis sich etwas tut
probe() {
  local r0 k; r0=$(reacts)
  for k in 20 19 22 21; do adb shell input keyevent $k; sleep 1.2; [ "$(reacts)" -gt "$r0" ] && return 0; done
  return 1
}
# zufällige Tasten: Pfeile und OK häufig, Zurück/Menü/Farben/Ziffern/Programm seltener, ab und zu OK lang
RANDOM=4711
rand_keys() {  # $1 = Anzahl – in Häppchen zu 6, damit eine Rückkehr zum Startbildschirm von Android nicht weiter bedient wird
  local n=$1 i k cmd="" left=0
  local pool=(19 19 19 20 20 20 21 21 21 22 22 22 23 23 23 4 82 166 167 8 12 183 184 186 165 85 LONG)
  for i in $(seq 1 "$n"); do
    k=${pool[$((RANDOM % ${#pool[@]}))]}
    if [ "$k" = LONG ]; then cmd="$cmd input keyevent --longpress 23; sleep 0.4;"; else cmd="$cmd input keyevent $k; sleep 0.25;"; fi
    left=$((left+1))
    if [ "$left" -ge 6 ] || [ "$i" -eq "$n" ]; then
      adb shell "$cmd" >/dev/null 2>&1; cmd=""; left=0
      if ! in_front; then DX_OUT=$((DX_OUT+1)); adb shell am start -n $PKG/.MainActivity >/dev/null; sleep 3; fi
    fi
  done
}
# ein Durchgang: Startzustand herstellen ($2 = am-start-Zusätze), $3 zufällige Tasten, dann prüfen
durcheinander() {
  local name="$1" extra="$2" n="$3" since stalls g
  since=$(date +%H:%M:%S)
  # shellcheck disable=SC2086
  adb shell am start -S -n $PKG/.MainActivity --es aze_test_device tv $extra >/dev/null; sleep 8
  local st0; st0=$(count "STALL ")
  rand_keys "$n"
  sleep 2
  alive || { fail "Durcheinander „$name“: App läuft nicht mehr"; adb shell am start -n $PKG/.MainActivity >/dev/null; sleep 4; return; }
  in_front || { DX_OUT=$((DX_OUT+1)); adb shell am start -n $PKG/.MainActivity >/dev/null; sleep 3; }
  g=$(beat_gap "$since")
  stalls=$(( $(count "STALL ") - st0 ))
  log "Durcheinander „$name“: längste Herzschlag-Lücke ${g} s, Hänger-Meldungen $stalls"
  awk -v g="$g" 'BEGIN { exit !(g > 2.5) }' && fail "Durcheinander „$name“: App hing ${g} s (Herzschlag) – $(qa | grep 'STALL ' | tail -1 | sed 's/.*AzeQA[^:]*: //' | cut -c1-300)"
  if probe; then DX_OK=$((DX_OK+1)); else
    # Ausweg suchen: bis zu 6× Zurück, danach muss eine Taste wieder ankommen (oder die App ist regulär zu)
    shot "durcheinander-$name-keine-reaktion"
    # Eingabefeld (z. B. Suche über OK lang) offen? Dann gehen die Tasten an die Bildschirm-Tastatur – das ist normal.
    local eingabe; eingabe=$(qa | grep -E ': (POS|GONE) EINGABE KNOEPFE' | tail -1 | grep -c ': POS ' || true)
    local i ok=0
    for i in 1 2 3 4 5 6; do
      adb shell input keyevent KEYCODE_BACK; sleep 1.5
      in_front || { ok=1; break; }
      probe && { ok=1; break; }
    done
    if [ "$ok" -eq 1 ] && [ "$eingabe" -eq 1 ]; then DX_INPUT=$((DX_INPUT+1)); log "Durcheinander „$name“: Eingabefeld mit Bildschirm-Tastatur war offen (Tasten gehen dort an die Tastatur, normal) – ${i}× Zurück schloss es"
    elif [ "$ok" -eq 1 ]; then DX_BACK=$((DX_BACK+1)); note "Durcheinander „$name“" "Tasten kamen erst nach ${i}× Zurück wieder an – Stelle: $(qa | grep -o 'FOCUS .*' | tail -1) · Tasten davor: $(qa | grep -E ': KEY |FOKUS_RETTUNG' | tail -14 | sed 's/.*AzeQA[^:]*: //' | tr '\n' ' ')"
    else fail "Durcheinander „$name“: hängt fest – keine Taste kommt mehr an, auch nicht nach 6× Zurück ($(qa | grep -E "$REACT" | tail -3 | sed 's/.*AzeQA[^:]*: //' | tr '\n' ' '))"; fi
  fi
  shot "durcheinander-$name"
}

log "== Test 24: Durcheinander mit der Fernbedienung (zufällige und falsche Tasten in allen Bereichen)"
T24=$(date +%H:%M:%S); DX_OK=0; DX_BACK=0; DX_OUT=0; DX_INPUT=0
adb shell wm size 540x960; adb shell wm density 160; sleep 2
durcheinander "live" "" 70
durcheinander "startauswahl" "--ei aze_test_start_screen 1" 70
durcheinander "filme" "--es aze_test_xtream http://10.0.2.2:8090 --ez aze_test_vod true" 80
durcheinander "serien" "--es aze_test_xtream http://10.0.2.2:8090 --ez aze_test_vod true --ez aze_test_series true" 80
durcheinander "live-2" "" 90
durcheinander "einstellungen" "--ez aze_test_settings true" 70
note "Durcheinander (Fernbedienung)" "6 Durchgänge · danach Tasten sofort angekommen: $DX_OK · erst nach Zurück: $DX_BACK · Eingabefeld/Tastatur offen (normal): $DX_INPUT · App per Zurück verlassen und neu geöffnet: $DX_OUT"
alive || fail "Durcheinander: App am Ende nicht mehr da"
hang_check "Durcheinander (Fernbedienung)" "$T24"
adb shell wm size reset; adb shell wm density reset

log "== Test 25: Durcheinander mit dem Finger (Android-Monkey: zufälliges Tippen und Wischen) – Handy hochkant und Tablet"
T25=$(date +%H:%M:%S)
monkey_run() {  # $1 Name, $2 Start-Zusätze, $3 Ereignisse
  local name="$1" extra="$2" ev="$3" out
  # shellcheck disable=SC2086
  adb shell am start -S -n $PKG/.MainActivity $extra >/dev/null; sleep 8
  local since; since=$(date +%H:%M:%S)
  # keine System-Tasten (Home/Zurück), kein Drehen, keine Rechte-Änderungen – nur Tippen, Wischen, Pfeile/OK/Menü
  out=$(timeout 420 adb shell monkey -p $PKG -s 4711 --throttle 220 --pct-touch 57 --pct-motion 20 --pct-nav 6 --pct-majornav 10 \
    --pct-syskeys 0 --pct-appswitch 4 --pct-anyevent 0 --pct-trackball 0 --pct-flip 0 --pct-pinchzoom 3 --pct-rotation 0 --pct-permission 0 \
    -v "$ev" 2>&1 | tail -25)
  echo "$out" | tail -4
  echo "$out" | grep -qE "// CRASH|// NOT RESPONDING" && fail "Monkey „$name“: Absturz oder „reagiert nicht“ – $(echo "$out" | grep -E '// CRASH|// NOT RESPONDING|Exception' | head -3 | tr '\n' ' ')"
  echo "$out" | grep -q "Events injected" || note "Monkey „$name“" "$(echo "$out" | tail -6)"
  sleep 2
  alive || { fail "Monkey „$name“: App läuft danach nicht mehr"; return; }
  local g; g=$(beat_gap "$since")
  log "Monkey „$name“: längste Herzschlag-Lücke ${g} s"
  awk -v g="$g" 'BEGIN { exit !(g > 2.5) }' && fail "Monkey „$name“: App hing ${g} s (Herzschlag)"
  shot "monkey-$name"
}
adb shell wm size 576x1280; adb shell wm density 235; sleep 2
monkey_run "handy-hochkant" "--es aze_test_device phone --ez aze_test_portrait true --ei aze_test_start_screen 1" 700
adb shell settings put system accelerometer_rotation 0; adb shell settings put system user_rotation 1
adb shell wm size 1920x1200; adb shell wm density 240; sleep 2
monkey_run "tablet" "--es aze_test_device tablet" 700
adb shell wm size reset; adb shell wm density reset
alive || adb shell am start -n $PKG/.MainActivity >/dev/null
hang_check "Durcheinander (Finger)" "$T25"

log "== Test 26: Senderliste – farbige Playlist-Kopfzeilen (zweiter Anbieter), langes OK = Fenster „Zu Favoriten / Ausblenden“"
T26=$(date +%H:%M:%S)
adb shell wm size 540x960; adb shell wm density 160; sleep 2
n=$(count "FIRST_FRAME")
# Name mit Leerzeichen: adb shell setzt die Wörter neu zusammen – deshalb zusätzlich in einfache Anführungszeichen
adb shell am start -S -n $PKG/.MainActivity --es aze_test_device tv --es aze_test_playlist "http://10.0.2.2:8090/demo.m3u" --es aze_test_playlist_name "'Zweiter Anbieter'" >/dev/null
sleep 3; wait_for "FIRST_FRAME" $((n+1)) 40 >/dev/null; sleep 6
adb shell input keyevent KEYCODE_DPAD_LEFT; sleep 2    # Senderliste
adb shell input keyevent KEYCODE_DPAD_LEFT; sleep 2    # Gruppen
# die erste Playlist hat 27 Gruppen – zuklappen, dann steht die Kopfzeile des zweiten Anbieters darunter im Bild
# erst ganz nach oben – der laufende Sender hängt von den Zufallstests davor ab (1.0.385: lief in „TR Spor“)
focus_to "P Alle Playlists" KEYCODE_DPAD_UP 60 >/dev/null
if focus_to "P Test" KEYCODE_DPAD_DOWN 5; then
  adb shell input keyevent KEYCODE_DPAD_CENTER; sleep 2
  shot "test26-playlist-kopfzeilen"
  pos_visible "P Zweiter Anbieter" || fail "Playlist-Kopfzeilen: „Zweiter Anbieter“ fehlt in der Gruppenübersicht ($(qa | grep -o 'POS P .*' | tail -3 | tr '\n' ' '))"
  adb shell input keyevent KEYCODE_DPAD_CENTER; sleep 2   # wieder aufklappen
  # Aziz 11.12. (Video): nach dem Aufklappen blieb man nicht in der Playlist – Markierung muss auf der Kopfzeile bleiben,
  # ▼ führt in ihre erste Gruppe (nicht zurück nach oben, kein erneutes Zuklappen)
  sleep 1
  [ "$(qa | grep -o "FOCUS .*" | tail -1)" = "FOCUS P Test" ] || fail "Aufklappen: Markierung nicht mehr auf der Kopfzeile ($(qa | grep -o 'FOCUS .*' | tail -1))"
  adb shell input keyevent KEYCODE_DPAD_DOWN; sleep 1.5
  case "$(qa | grep -o "FOCUS .*" | tail -1)" in "FOCUS G "*) ;; *) fail "Aufklappen: ▼ führt nicht in die erste Gruppe ($(qa | grep -o 'FOCUS .*' | tail -1))";; esac
  qa | grep -E "PLAYLIST_(AUF|ZU) Test" | tail -1 | grep -q "PLAYLIST_AUF" || fail "Aufklappen: Playlist ist wieder zugeklappt"
  shot "test26-aufgeklappt-runter"
  focus_to "P Test" KEYCODE_DPAD_UP 3 >/dev/null
else fail "Playlist-Kopfzeilen: Kopfzeile „Test“ nicht erreichbar ($(qa | grep -o 'FOCUS .*' | tail -1))"; fi
# eine normale Gruppe (in „Favoriten“ gibt es absichtlich kein „Ausblenden“)
focus_to "G QA" KEYCODE_DPAD_DOWN 4 || fail "Gruppe QA nicht erreichbar ($(qa | grep -o 'FOCUS .*' | tail -1))"
adb shell input keyevent KEYCODE_DPAD_RIGHT; sleep 2   # Sender der Gruppe
adb shell input keyevent KEYCODE_DPAD_DOWN; sleep 1.5
nm=$(count "SENDER_MENUE"); fa=$(count "FAVORIT an")
adb shell input keyevent --longpress KEYCODE_DPAD_CENTER; sleep 2
if wait_for "SENDER_MENUE" $((nm+1)) 6 >/dev/null; then
  shot "test26-sender-fenster"
  name=$(qa | grep -o "SENDER_MENUE .*" | tail -1 | sed 's/SENDER_MENUE //')
  qhas -F "POS A Sender suchen …|" || fail "Sender-Fenster: Eintrag „Sender suchen …“ fehlt"
  [ "$(count "FAVORIT an")" -eq "$fa" ] || fail "Langes OK: Sender kam sofort in die Favoriten (ohne Fenster)"
  first=$(qa | grep -o "FOCUS .*" | tail -1)
  note "Sender-Fenster" "$name · Markierung: $first"
  case "$first" in "FOCUS A Zu Favoriten hinzufügen"|"FOCUS A Aus Favoriten entfernen") ;; *) fail "Sender-Fenster: Markierung nicht oben auf „Favoriten“ ($first)";; esac
  if [ "$first" = "FOCUS A Zu Favoriten hinzufügen" ]; then
    adb shell input keyevent KEYCODE_DPAD_CENTER; sleep 3
    [ "$(count "FAVORIT an $name")" -ge 1 ] || fail "Sender-Fenster: „Zu Favoriten hinzufügen“ hat nichts getan"
    # der Fehler vom 03.12.: der Sender muss in seiner Kategorie bleiben
    qa | grep -F -e "POS C $name|" -e "GONE C $name" | tail -1 | grep -qF "POS C $name|" || fail "Favorit: „$name“ verschwand aus seiner Kategorie"
    adb shell input keyevent --longpress KEYCODE_DPAD_CENTER; sleep 2
  fi
  if focus_to "A Ausblenden" KEYCODE_DPAD_DOWN 4; then
    nq=$(count "AUSBLENDEN_FRAGE Sender")
    adb shell input keyevent KEYCODE_DPAD_CENTER; sleep 2
    [ "$(count "AUSBLENDEN_FRAGE Sender")" -gt "$nq" ] || fail "Sender-Fenster: „Ausblenden“ fragt nicht nach"
    shot "test26-rueckfrage"
    np=$(count "PIN_ABFRAGE")
    focus_to "Ausblenden" KEYCODE_DPAD_RIGHT 3 && adb shell input keyevent KEYCODE_DPAD_CENTER; sleep 2
    [ "$(count "PIN_ABFRAGE")" -gt "$np" ] && { for i in 1 2 3 4; do adb shell input keyevent KEYCODE_0; sleep 0.4; done; sleep 2; }
    sleep 1; shot "test26-ausgeblendet"
    [ "$(count "SENDER_AUSGEBLENDET $name")" -ge 1 ] || fail "Sender-Fenster: „Ausblenden“ hat nichts getan"
    qa | grep -F -e "POS C $name|" -e "GONE C $name" | tail -1 | grep -qF "GONE C $name" || fail "Ausblenden: „$name“ steht noch in der Liste"
    qa | grep -o "FOCUS .*" | tail -1 | grep -q "^FOCUS C " || fail "Ausblenden: danach keine Markierung in der Liste ($(qa | grep -o 'FOCUS .*' | tail -1))"
  else fail "Sender-Fenster: „Ausblenden“ nicht erreichbar ($(qa | grep -o 'FOCUS .*' | tail -2 | tr '\n' ' '))"; fi
else fail "Langes OK auf einem Sender öffnet kein Fenster ($(qa | grep -o 'FOCUS .*' | tail -1))"; fi
adb shell input keyevent KEYCODE_BACK; sleep 1; adb shell input keyevent KEYCODE_BACK; sleep 1
adb shell wm size reset; adb shell wm density reset
alive || fail "Test 26: App nicht mehr da"
hang_check "Senderliste-Fenster" "$T26"

log "== Test 27: Einstellungen → Fernbedienung – Durchsichtigkeit der Infoleiste mit dem Schieber (◀ ▶)"
T27=$(date +%H:%M:%S)
adb shell wm size 540x960; adb shell wm density 160; sleep 2
adb shell am start -S -n $PKG/.MainActivity --es aze_test_device tv --ez aze_test_settings true >/dev/null; sleep 6
# Lauf 400: der Emulator nahm hier einmal 30 s lang keine Tasten an (Markierung blieb auf „Fernsehen“) → einmal neu starten
if [ "$(qa | grep -o 'FOCUS .*' | tail -1)" = "FOCUS SET Fernsehen" ]; then
  adb shell input keyevent KEYCODE_DPAD_DOWN; sleep 1.5
  if [ "$(qa | grep -o 'FOCUS .*' | tail -1)" = "FOCUS SET Fernsehen" ]; then
    note "Test 27" "Tasten kamen nicht an – App neu gestartet"
    adb shell am start -S -n $PKG/.MainActivity --es aze_test_device tv --ez aze_test_settings true >/dev/null; sleep 8
  fi
fi
if focus_to "SET Fernbedienung" KEYCODE_DPAD_DOWN 14; then
  sleep 1.5; adb shell input keyevent KEYCODE_DPAD_RIGHT; sleep 1
  if focus_to "SCHIEBER Infoleiste" KEYCODE_DPAD_DOWN 30; then
    n0=$(count "INFO_DURCHSICHT")
    adb shell input keyevent KEYCODE_DPAD_RIGHT; sleep 0.6; adb shell input keyevent KEYCODE_DPAD_RIGHT; sleep 1
    v=$(qa | grep -o "INFO_DURCHSICHT [0-9]*" | tail -1 | cut -d' ' -f2)
    [ "$(count "INFO_DURCHSICHT")" -ge $((n0+2)) ] || fail "Schieber: ▶ ändert die Durchsichtigkeit nicht"
    [ "$(qa | grep -o 'FOCUS .*' | tail -1)" = "FOCUS SCHIEBER Infoleiste" ] || fail "Schieber: ▶ hat die Markierung weggenommen ($(qa | grep -o 'FOCUS .*' | tail -1))"
    shot "test27-infoleiste-durchsichtig"
    for i in 1 2 3 4 5 6; do adb shell input keyevent KEYCODE_DPAD_LEFT; sleep 0.4; done; sleep 1
    v2=$(qa | grep -o "INFO_DURCHSICHT [0-9]*" | tail -1 | cut -d' ' -f2)
    shot "test27-infoleiste-deckend"
    note "Infoleiste" "Schieber: ▶▶ → ${v:-?} %, ◀×6 → ${v2:-?} %"
    [ "${v2:-1}" -lt "${v:-0}" ] || fail "Schieber: ◀ macht nicht deckender (${v:-?} → ${v2:-?})"
    # wieder auf Standard (15 %)
    for i in 1 2 3; do adb shell input keyevent KEYCODE_DPAD_RIGHT; sleep 0.4; done
  else fail "Schieber „Durchsichtigkeit der Infoleiste“ nicht erreichbar ($(qa | grep -o 'FOCUS .*' | tail -2 | tr '\n' ' '))"; fi
else fail "Einstellungen: Bereich „Fernbedienung“ nicht erreichbar"; fi
adb shell input keyevent KEYCODE_BACK; sleep 1
adb shell wm size reset; adb shell wm density reset
alive || fail "Test 27: App nicht mehr da"
hang_check "Schieber Infoleiste" "$T27"

log "== Test 29: langes OK auf einem Sender → „Verschieben …“ (Liste geht mit dem Sender aufgenommen auf), auch in den Favoriten"
# läuft VOR Test 28 – der sperrt einen Sender und die Gruppe „Viele Sender“ dauerhaft
T29=$(date +%H:%M:%S)
# move_test <Eintrag im Sender-Fenster> <Bildname>: aufnehmen, einen Platz verschieben, ablegen, Zurück
move_test() {
  local entry="$1" pic="$2" nm np ns ne nc name pick pos pname pidx ptotal key want endl
  nm=$(count "SENDER_MENUE")
  adb shell input keyevent --longpress KEYCODE_DPAD_CENTER; sleep 2
  if ! wait_for "SENDER_MENUE" $((nm+1)) 6 >/dev/null; then fail "Verschieben ($pic): langes OK öffnet kein Sender-Fenster ($(qa | grep -o 'FOCUS .*' | tail -1))"; return; fi
  name=$(qa | grep -o "SENDER_MENUE .*" | tail -1 | sed 's/SENDER_MENUE //')
  if ! focus_to "A $entry" KEYCODE_DPAD_DOWN 4; then
    fail "Verschieben ($pic): „$entry“ fehlt im Sender-Fenster ($(qa | grep -o 'FOCUS .*' | tail -2 | tr '\n' ' '))"
    adb shell input keyevent KEYCODE_BACK; sleep 1; return
  fi
  np=$(count "PIN_ABFRAGE"); ns=$(count "SORT_PICK")
  adb shell input keyevent KEYCODE_DPAD_CENTER; sleep 2
  if [ "$(count "PIN_ABFRAGE")" -gt "$np" ]; then for i in 1 2 3 4; do adb shell input keyevent KEYCODE_0; sleep 0.4; done; fi
  if ! wait_for "SORT_PICK" $((ns+1)) 10 >/dev/null; then fail "Verschieben ($pic): Liste geht nicht mit dem Sender aufgenommen auf"; return; fi
  # Zeile: SORT_PICK <Platz>/<Anzahl> <Name>
  pick=$(qa | grep -o "SORT_PICK .*" | tail -1 | sed 's/SORT_PICK //')
  pos=${pick%% *}; pname=${pick#* }; pidx=${pos%/*}; ptotal=${pos#*/}
  [ "$pname" = "$name" ] || fail "Verschieben ($pic): aufgenommen ist „$pname“ statt „$name“ ($pick)"
  sleep 1; shot "test29-$pic-aufgenommen"
  if [ "${ptotal:-0}" -lt 2 ] 2>/dev/null; then
    note "Verschieben ($pic)" "nur ${ptotal:-?} Sender in der Liste – Verschieben nicht prüfbar ($pick)"
    adb shell input keyevent KEYCODE_BACK; sleep 1; adb shell input keyevent KEYCODE_BACK; sleep 2; return
  fi
  # erster Platz → einen nach unten, sonst einen nach oben
  if [ "$pidx" = "0" ]; then key=KEYCODE_DPAD_DOWN; want=1; else key=KEYCODE_DPAD_UP; want=$((pidx-1)); fi
  ne=$(count "SORT_CH_END")
  adb shell input keyevent $key; sleep 1.5
  adb shell input keyevent KEYCODE_DPAD_CENTER; sleep 2
  if wait_for "SORT_CH_END" $((ne+1)) 5 >/dev/null; then
    endl=$(qa | grep -o "SORT_CH_END .*" | tail -1)
    [ "$endl" = "SORT_CH_END $name $want" ] || fail "Verschieben ($pic): erwartet „$name“ auf Platz $want, ist: $endl"
  else fail "Verschieben ($pic): OK legt den Sender nicht ab"; fi
  shot "test29-$pic-abgelegt"
  note "Verschieben ($pic)" "$name: Platz $pidx → $(qa | grep -o 'SORT_CH_END .*' | tail -1) · Markierung: $(qa | grep -o 'FOCUS .*' | tail -1)"
  nc=$(count "SORT_CLOSE")
  adb shell input keyevent KEYCODE_BACK; sleep 2
  [ "$(count "SORT_CLOSE")" -gt "$nc" ] || fail "Verschieben ($pic): Zurück schließt die Liste nicht"
  sleep 2
}
adb shell wm size 540x960; adb shell wm density 160; sleep 2
n=$(count "FIRST_FRAME")
adb shell am start -S -n $PKG/.MainActivity --es aze_test_device tv >/dev/null
sleep 3; wait_for "FIRST_FRAME" $((n+1)) 40 >/dev/null; sleep 5
adb shell input keyevent KEYCODE_DPAD_LEFT; sleep 2      # Senderliste
adb shell input keyevent KEYCODE_DPAD_LEFT; sleep 2      # Gruppen
focus_to "P Alle Playlists" KEYCODE_DPAD_UP 60 >/dev/null
# a) normale Gruppe „QA“, zweiter Sender
if focus_to "G QA" KEYCODE_DPAD_DOWN 8; then
  adb shell input keyevent KEYCODE_DPAD_RIGHT; sleep 2
  adb shell input keyevent KEYCODE_DPAD_DOWN; sleep 1.5
  move_test "Verschieben …" "gruppe"
else fail "Verschieben: Gruppe QA nicht erreichbar ($(qa | grep -o 'FOCUS .*' | tail -1))"; fi
# b) Favoriten: Reihenfolge der Favoriten
for i in 1 2; do qa | grep -o "FOCUS .*" | tail -1 | grep -q "^FOCUS G " && break; adb shell input keyevent KEYCODE_DPAD_LEFT; sleep 2; done
if focus_to "G Favoriten" KEYCODE_DPAD_UP 10; then
  adb shell input keyevent KEYCODE_DPAD_RIGHT; sleep 2
  move_test "In den Favoriten verschieben …" "favoriten"
else fail "Verschieben: Gruppe „Favoriten“ nicht erreichbar ($(qa | grep -o 'FOCUS .*' | tail -2 | tr '\n' ' '))"; fi
adb shell input keyevent KEYCODE_BACK; sleep 1; adb shell input keyevent KEYCODE_BACK; sleep 1
adb shell wm size reset; adb shell wm density reset
alive || fail "Test 29: App nicht mehr da"
hang_check "Verschieben aus dem Sender-Fenster" "$T29"

log "== Test 28: Sender und Gruppe mit PIN sperren, Fenster bei langem OK auf einer Gruppe"
T28=$(date +%H:%M:%S)
pin0000() { for i in 1 2 3 4; do adb shell input keyevent KEYCODE_0; sleep 0.4; done; }
adb shell wm size 540x960; adb shell wm density 160; sleep 2
n=$(count "FIRST_FRAME")
adb shell am start -S -n $PKG/.MainActivity --es aze_test_device tv >/dev/null
sleep 3; wait_for "FIRST_FRAME" $((n+1)) 40 >/dev/null; sleep 5
adb shell input keyevent KEYCODE_DPAD_LEFT; sleep 2      # Senderliste, Markierung auf dem laufenden Sender
adb shell input keyevent KEYCODE_DPAD_DOWN; sleep 1.5    # der nächste Sender
nm=$(count "SENDER_MENUE")
adb shell input keyevent --longpress KEYCODE_DPAD_CENTER; sleep 2
if wait_for "SENDER_MENUE" $((nm+1)) 6 >/dev/null && focus_to "A Mit PIN sperren" KEYCODE_DPAD_DOWN 5; then
  name=$(qa | grep -o "SENDER_MENUE .*" | tail -1 | sed 's/SENDER_MENUE //')
  adb shell input keyevent KEYCODE_DPAD_CENTER; sleep 2
  [ "$(count "SPERRE an $name")" -ge 1 ] || fail "Sperren: „$name“ wurde nicht gesperrt"
  shot "test28-sender-gesperrt"
  # Liste zu, Programm+ vom Sender davor → der gesperrte muss übersprungen werden
  adb shell input keyevent KEYCODE_DPAD_RIGHT; sleep 1.5
  adb shell input keyevent KEYCODE_CHANNEL_UP; sleep 3
  [ "$(count "SPERRE_UEBERSPRUNGEN $name")" -ge 1 ] || fail "Programm+: gesperrter Sender „$name“ nicht übersprungen ($(qa | grep -o 'ZAP_START .*' | tail -1))"
  [ "$(qa | grep -o 'ZAP_START .*' | tail -1)" != "ZAP_START $name" ] || fail "Programm+: gesperrter Sender „$name“ lief ohne PIN"
  # Programm− zurück: wieder überspringen → der Sender davor läuft, in der Liste steht der gesperrte gleich darunter
  nsk=$(count "SPERRE_UEBERSPRUNGEN $name")
  adb shell input keyevent KEYCODE_CHANNEL_DOWN; sleep 3
  [ "$(count "SPERRE_UEBERSPRUNGEN $name")" -gt "$nsk" ] || fail "Programm−: gesperrter Sender „$name“ nicht übersprungen ($(qa | grep -o 'ZAP_START .*' | tail -1))"
  # in der Liste auswählen → PIN-Abfrage, 0000 → läuft
  adb shell input keyevent KEYCODE_DPAD_LEFT; sleep 2
  if focus_to "C $name" KEYCODE_DPAD_DOWN 3; then
    np=$(count "PIN_ABFRAGE")
    adb shell input keyevent KEYCODE_DPAD_CENTER; sleep 2
    if wait_for "PIN_ABFRAGE" $((np+1)) 5 >/dev/null; then
      shot "test28-pin-abfrage"
      pin0000; sleep 3
      [ "$(count "ENTSPERRT $name")" -ge 1 ] || fail "PIN 0000 hat „$name“ nicht freigegeben"
      [ "$(qa | grep -o 'ZAP_START .*' | tail -1)" = "ZAP_START $name" ] || fail "Nach der PIN läuft „$name“ nicht ($(qa | grep -o 'ZAP_START .*' | tail -1))"
    else fail "Gesperrten Sender gewählt: keine PIN-Abfrage"; fi
  else fail "Gesperrter Sender „$name“ in der Liste nicht erreichbar ($(qa | grep -o 'FOCUS .*' | tail -1))"; fi
else fail "Sender-Fenster: „Mit PIN sperren“ nicht da ($(qa | grep -o 'FOCUS .*' | tail -2 | tr '\n' ' '))"; fi
# Gruppen: langes OK → Fenster (◀ bis eine Gruppe markiert ist – Liste evtl. schon offen, ein ◀ zu viel öffnet das Seitenmenü)
for i in 1 2; do qa | grep -o "FOCUS .*" | tail -1 | grep -q "^FOCUS G " && break; adb shell input keyevent KEYCODE_DPAD_LEFT; sleep 2; done
ng=$(count "GRUPPEN_MENUE")
adb shell input keyevent --longpress KEYCODE_DPAD_CENTER; sleep 2
if wait_for "GRUPPEN_MENUE" $((ng+1)) 6 >/dev/null; then
  gname=$(qa | grep -o "GRUPPEN_MENUE .*" | tail -1 | sed 's/GRUPPEN_MENUE //')
  first=$(qa | grep -o "FOCUS .*" | tail -1)
  case "$first" in "FOCUS A Gruppe ausblenden"|"FOCUS A Gruppen sortieren …") ;; *) fail "Gruppen-Fenster: Markierung nicht oben ($first)";; esac
  shot "test28-gruppen-fenster"
  if focus_to "A Gruppen sortieren …" KEYCODE_DPAD_DOWN 3; then
    ns=$(count "SORT_OPEN"); np=$(count "PIN_ABFRAGE")
    adb shell input keyevent KEYCODE_DPAD_CENTER; sleep 2
    [ "$(count "PIN_ABFRAGE")" -gt "$np" ] && { pin0000; sleep 2; }
    if wait_for "SORT_OPEN" $((ns+1)) 8 >/dev/null; then
      shot "test28-sortieren"
      note "Gruppen-Fenster" "Gruppe: $gname · Sortieren öffnet: $(qa | grep -o 'SORT_OPEN .*' | tail -1) · Markierung: $(qa | grep -o 'FOCUS .*' | tail -1)"
      adb shell input keyevent KEYCODE_BACK; sleep 2
    else fail "Gruppen-Fenster: „Gruppen sortieren“ öffnet die Liste nicht"; fi
  else fail "Gruppen-Fenster: „Gruppen sortieren“ nicht erreichbar"; fi
  # Gruppe sperren (eine echte Gruppe – Favoriten/Zuletzt gesehen lassen sich nicht als Gruppe sperren)
  note "Nach dem Sortieren" "Markierung: $(qa | grep -o 'FOCUS .*' | tail -1)"
  focus_to "G Viele Sender" KEYCODE_DPAD_DOWN 6 || true
  adb shell input keyevent --longpress KEYCODE_DPAD_CENTER; sleep 2
  if focus_to "A Gruppe mit PIN sperren" KEYCODE_DPAD_DOWN 4; then
    adb shell input keyevent KEYCODE_DPAD_CENTER; sleep 2
    [ "$(count "SPERRE_GRUPPE an")" -ge 1 ] || fail "Gruppe sperren hat nichts getan"
    shot "test28-gruppe-gesperrt"
  else note "Gruppen-Fenster" "„Gruppe mit PIN sperren“ nicht erreichbar (evtl. Favoriten-Gruppe): $(qa | grep -o 'FOCUS .*' | tail -1)"; adb shell input keyevent KEYCODE_BACK; sleep 1; fi
else fail "Langes OK auf einer Gruppe öffnet kein Fenster ($(qa | grep -o 'FOCUS .*' | tail -1))"; fi
adb shell input keyevent KEYCODE_BACK; sleep 1; adb shell input keyevent KEYCODE_BACK; sleep 1
adb shell wm size reset; adb shell wm density reset
alive || fail "Test 28: App nicht mehr da"
hang_check "Sperren mit PIN" "$T28"

log "== Test 30: schlichte Einstellungen (ohne „Erweitert“), langes OK = Ausblenden mit Rückfrage, Einblenden in den Einstellungen (Fernseher)"
T30=$(date +%H:%M:%S)
adb shell wm size 540x960; adb shell wm density 160; sleep 2
# a) schlicht: ohne „Erweitert“ keine Technik (Puffer, Bildqualität, Lippensynchron, Hänger-Protokoll, Tempo)
s30=$(count "SET_PANE")
adb shell am start -S -n $PKG/.MainActivity --es aze_test_device tv --ez aze_test_expert false --ez aze_test_pin false --ez aze_test_settings true >/dev/null
wait_for "SET_PANE" $((s30+1)) 20 >/dev/null; sleep 4
qa | grep -o "STANDARD .*" | tail -1 | grep -q "erweitert=aus" || fail "Test 30: „Erweitert“ ist nicht aus ($(qa | grep -o 'STANDARD .*' | tail -1))"
shot "test30-einstellungen-schlicht"
# Zeilen ab dem Start (POS-Meldungen aus früheren Tests mit „Erweitert“ zählen nicht)
m30=$(qa | grep -n "STANDARD .*erweitert=aus" | tail -1 | cut -d: -f1); m30=$(( ${m30:-1} - 1 ))
since30() { qa | tail -n +$((m30+1)); }
# ohne Pipe in grep -q: bei frühem Treffer bekäme qa SIGPIPE und mit pipefail zählte das als „nicht gefunden“ (wie 08.12.)
s30has() { local o; o=$(since30); grep -qF -e "$1" <<<"$o"; }
s30has "POS SET Erweiterte Einstellungen|" || fail "Schlicht: links fehlt „Erweiterte Einstellungen“"
if focus_to "SET Bild & Ton" KEYCODE_DPAD_DOWN 14; then
  sleep 2; shot "test30-bild-ton-schlicht"
  s30has "POS Original|" || fail "Schlicht: in „Bild & Ton“ fehlt das Bildformat"
  s30has "POS Immer beste Stufe|" && fail "Schlicht: Bildqualität ist ohne „Erweitert“ zu sehen"
  s30has "POS SEC Ton-Bild-Synchron" && fail "Schlicht: Lippensynchron ist ohne „Erweitert“ zu sehen"
else fail "Schlicht: Bereich „Bild & Ton“ nicht erreichbar ($(qa | grep -o 'FOCUS .*' | tail -1))"; fi
if focus_to "SET System & Info" KEYCODE_DPAD_DOWN 10; then
  sleep 2
  s30has "POS SEC App-Update" || fail "Schlicht: in „System & Info“ fehlt „App-Update“"
  s30has "POS SEC Hänger-Protokoll" && fail "Schlicht: „Hänger-Protokoll“ ist ohne „Erweitert“ zu sehen"
  # „Erweiterte Einstellungen“ einschalten: Technik erscheint im selben Bereich, wieder aus
  if focus_to "SET Erweiterte Einstellungen" KEYCODE_DPAD_DOWN 6; then
    adb shell input keyevent KEYCODE_DPAD_CENTER; sleep 3
    [ "$(count "ERWEITERT an")" -ge 1 ] || fail "„Erweiterte Einstellungen“ lässt sich nicht einschalten"
    qa | grep -o "SET_PANE .*" | tail -1 | grep -q "System & Info" || fail "Erweitert an: Bereich hat gewechselt ($(qa | grep -o 'SET_PANE .*' | tail -1))"
    s30has "POS SEC Hänger-Protokoll" || fail "Erweitert an: „Hänger-Protokoll“ erscheint nicht"
    shot "test30-erweitert-an"
    adb shell input keyevent KEYCODE_DPAD_CENTER; sleep 2
    [ "$(count "ERWEITERT aus")" -ge 1 ] || fail "„Erweiterte Einstellungen“ lassen sich nicht wieder ausschalten"
  else fail "„Erweiterte Einstellungen“ links nicht erreichbar"; fi
else fail "Schlicht: Bereich „System & Info“ nicht erreichbar"; fi
set_close
# b) Sender und Gruppe ausblenden – langes OK, Rückfrage, „Ausblenden“
# warten ohne Fehler-Eintrag (wait_for trägt ein Ausbleiben als Fehler ein)
waitq() { local i; for i in $(seq 1 "$3"); do [ "$(count "$1")" -ge "$2" ] && return 0; sleep 1; done; return 1; }
f=$(count "FIRST_FRAME")
adb shell am start -S -n $PKG/.MainActivity --es aze_test_device tv --ez aze_test_expert false --ez aze_test_pin false --es aze_test_play_url "http://10.0.2.2:8090/ok.ts" >/dev/null
waitq "FIRST_FRAME" $((f+1)) 40 || note "Test 30" "Test-Sender ohne erstes Bild"; sleep 4
mk=$(qa | wc -l)
lastf() { qa | tail -n +$((mk+1)) | grep -o "FOCUS .*" | tail -1; }
# in die Gruppenübersicht: ◀ bis eine Gruppe/Kopfzeile markiert ist (ein ◀ zu viel öffnet das Seitenmenü → ▶)
for i in 1 2 3; do
  case "$(lastf)" in "FOCUS G "*|"FOCUS P "*) break;; "FOCUS M "*) adb shell input keyevent KEYCODE_DPAD_RIGHT; sleep 1.5; break;; esac
  adb shell input keyevent KEYCODE_DPAD_LEFT; sleep 2
done
focus_to "P Alle Playlists" KEYCODE_DPAD_UP 60 >/dev/null
chname=""
if focus_to "G QA" KEYCODE_DPAD_DOWN 8; then
  adb shell input keyevent KEYCODE_DPAD_RIGHT; sleep 2    # Sender der Gruppe
  adb shell input keyevent KEYCODE_DPAD_DOWN; sleep 1.5
  nm=$(count "SENDER_MENUE")
  adb shell input keyevent --longpress KEYCODE_DPAD_CENTER; sleep 2
  if waitq "SENDER_MENUE" $((nm+1)) 6 && focus_to "A Ausblenden" KEYCODE_DPAD_DOWN 5; then
    nq=$(count "AUSBLENDEN_FRAGE Sender")
    adb shell input keyevent KEYCODE_DPAD_CENTER; sleep 2
    if [ "$(count "AUSBLENDEN_FRAGE Sender")" -gt "$nq" ]; then
      [ "$(qa | grep -o 'FOCUS .*' | tail -1)" = "FOCUS Abbrechen" ] || fail "Rückfrage Sender: „Abbrechen“ nicht vorgewählt"
      sleep 1; shot "test30-rueckfrage-sender"
      ns=$(count "SENDER_AUSGEBLENDET")
      focus_to "Ausblenden" KEYCODE_DPAD_RIGHT 3 && adb shell input keyevent KEYCODE_DPAD_CENTER; sleep 3
      [ "$(count "SENDER_AUSGEBLENDET")" -gt "$ns" ] && chname=$(qa | grep -o "SENDER_AUSGEBLENDET .*" | tail -1 | sed 's/SENDER_AUSGEBLENDET //')
      [ -n "$chname" ] || fail "Rückfrage Sender: „Ausblenden“ hat nichts getan"
    else fail "„Ausblenden“ im Sender-Fenster fragt nicht nach"; fi
  else fail "Test 30: Sender-Fenster / „Ausblenden“ nicht erreichbar ($(qa | grep -o 'FOCUS .*' | tail -2 | tr '\n' ' '))"; adb shell input keyevent KEYCODE_BACK; sleep 1; fi
else fail "Test 30: Gruppe „QA“ nicht erreichbar ($(qa | grep -o 'FOCUS .*' | tail -1))"; fi
# Gruppe: zurück in die Gruppen, „Viele Sender“ – langes OK → oben „Gruppe ausblenden“
for i in 1 2; do qa | grep -o "FOCUS .*" | tail -1 | grep -q "^FOCUS G " && break; adb shell input keyevent KEYCODE_DPAD_LEFT; sleep 2; done
gname=""
# Reihenfolge: Favoriten, Zuletzt gesehen, Viele Sender, QA, Gruppe 01 … – also von „QA“ aus nach oben
if focus_to "G Viele Sender" KEYCODE_DPAD_UP 6 || focus_to "G Viele Sender" KEYCODE_DPAD_DOWN 45; then
  ng=$(count "GRUPPEN_MENUE")
  adb shell input keyevent --longpress KEYCODE_DPAD_CENTER; sleep 2
  if waitq "GRUPPEN_MENUE" $((ng+1)) 6; then
    [ "$(qa | grep -o 'FOCUS .*' | tail -1)" = "FOCUS A Gruppe ausblenden" ] || fail "Gruppen-Fenster: oben nicht „Gruppe ausblenden“ ($(qa | grep -o 'FOCUS .*' | tail -1))"
    nq=$(count "AUSBLENDEN_FRAGE Gruppe")
    adb shell input keyevent KEYCODE_DPAD_CENTER; sleep 2
    if [ "$(count "AUSBLENDEN_FRAGE Gruppe")" -gt "$nq" ]; then
      sleep 1; shot "test30-rueckfrage-gruppe"
      ng2=$(count "GRUPPE_AUSGEBLENDET")
      focus_to "Ausblenden" KEYCODE_DPAD_RIGHT 3 && adb shell input keyevent KEYCODE_DPAD_CENTER; sleep 3
      [ "$(count "GRUPPE_AUSGEBLENDET")" -gt "$ng2" ] && gname=$(qa | grep -o "GRUPPE_AUSGEBLENDET .*" | tail -1 | sed 's/GRUPPE_AUSGEBLENDET //')
      [ -n "$gname" ] || fail "Rückfrage Gruppe: „Ausblenden“ hat nichts getan"
    else fail "„Gruppe ausblenden“ fragt nicht nach"; fi
  else fail "Langes OK auf „Viele Sender“ öffnet kein Gruppen-Fenster"; fi
else fail "Test 30: Gruppe „Viele Sender“ nicht erreichbar ($(qa | grep -o 'FOCUS .*' | tail -1))"; fi
note "Ausblenden" "Sender: ${chname:-?} · Gruppe: ${gname:-?}"
# c) Einblenden: Einstellungen → Live-TV → „Ausgeblendete Sender & Gruppen“ → OK auf den Sender
s30=$(count "SET_PANE")
adb shell am start -S -n $PKG/.MainActivity --es aze_test_device tv --ez aze_test_expert false --ez aze_test_pin false --ez aze_test_settings true >/dev/null
wait_for "SET_PANE" $((s30+1)) 20 >/dev/null; sleep 4
if focus_to "SET Listen bearbeiten" KEYCODE_DPAD_DOWN 8; then
  sleep 2; shot "test30-einblenden-liste"
  # nur „da“ prüfen, nicht „sichtbar“: im kleinen Fernseher-Fenster steht die 3. Zeile unter dem Rand (402: sichtbar=0)
  [ -z "$chname" ] || qhas -F "POS EIN $chname|" || fail "Einblenden: „$chname“ fehlt in der Liste"
  if [ -n "$chname" ]; then
    adb shell input keyevent KEYCODE_DPAD_RIGHT; sleep 1
    if focus_to "EIN $chname" KEYCODE_DPAD_DOWN 12; then
      ne=$(count "EINGEBLENDET Sender")
      adb shell input keyevent KEYCODE_DPAD_CENTER; sleep 3
      [ "$(count "EINGEBLENDET Sender")" -gt "$ne" ] || fail "Einblenden: OK hat „$chname“ nicht eingeblendet"
      qa | grep -o "FOCUS .*" | tail -1 | grep -qE "^FOCUS (EIN |SEC |Alle wieder)" || fail "Einblenden: Markierung danach nicht mehr in der Liste ($(qa | grep -o 'FOCUS .*' | tail -1))"
      shot "test30-eingeblendet"
    else fail "Einblenden: Zeile „$chname“ nicht erreichbar ($(qa | grep -o 'FOCUS .*' | tail -2 | tr '\n' ' '))"; fi
  fi
  # alles andere (Gruppe, Sender aus Test 26) auf einmal: „Alle wieder einblenden“ → Rückfrage → Einblenden
  if focus_to "Alle wieder einblenden" KEYCODE_DPAD_DOWN 16; then
    adb shell input keyevent KEYCODE_DPAD_CENTER; sleep 2
    focus_to "Einblenden" KEYCODE_DPAD_RIGHT 3 && adb shell input keyevent KEYCODE_DPAD_CENTER; sleep 3
    [ "$(count "EINGEBLENDET alle")" -ge 1 ] || fail "„Alle wieder einblenden“ hat nichts getan"
  else note "Einblenden" "„Alle wieder einblenden“ nicht da (nur noch ein Eintrag?) – $(qa | grep -o 'FOCUS .*' | tail -1)"; fi
else fail "Einblenden: Bereich „Listen bearbeiten“ nicht erreichbar"; fi
set_close
# d) Filme: langes OK auf eine Kategorie → Rückfrage → ausblenden; Einstellungen → Filme & Serien → wieder einblenden
f=$(count "FIRST_FRAME"); c=$(count "VOD_CAT")
adb shell am start -S -n $PKG/.MainActivity --es aze_test_device tv --ez aze_test_expert false --ez aze_test_pin false --es aze_test_xtream "http://10.0.2.2:8090" --es aze_test_play_url "http://10.0.2.2:8090/ok.ts" >/dev/null
cname=""
if wait_for "FIRST_FRAME" $((f+1)) 60 >/dev/null; then
  sleep 4
  adb shell input keyevent KEYCODE_DPAD_LEFT; sleep 2
  for i in 1 2 3; do qa | grep -o "FOCUS .*" | tail -1 | grep -q "^FOCUS M " && break; adb shell input keyevent KEYCODE_DPAD_LEFT; sleep 1.5; done
  if focus_to "M Filme" KEYCODE_DPAD_DOWN 8; then
    adb shell input keyevent KEYCODE_DPAD_CENTER
    wait_for "VOD_CAT" $((c+1)) 60 >/dev/null; sleep 3
    for i in 1 2 3 4 5 6 7 8; do qa | grep -o "FOCUS .*" | tail -1 | grep -qE "^FOCUS K [^↺▶★✦⬇]" && break; adb shell input keyevent KEYCODE_DPAD_DOWN; sleep 1; done
    nq=$(count "AUSBLENDEN_FRAGE Kategorie")
    adb shell input keyevent --longpress KEYCODE_DPAD_CENTER; sleep 2
    if [ "$(count "AUSBLENDEN_FRAGE Kategorie")" -gt "$nq" ]; then
      sleep 1; shot "test30-rueckfrage-kategorie"
      focus_to "Ausblenden" KEYCODE_DPAD_RIGHT 3 && adb shell input keyevent KEYCODE_DPAD_CENTER; sleep 3
      cname=$(qa | grep -o "KATEGORIE_AUSGEBLENDET .*" | tail -1 | sed 's/KATEGORIE_AUSGEBLENDET //')
      [ -n "$cname" ] || fail "Rückfrage Kategorie: „Ausblenden“ hat nichts getan"
      qa | grep -o "FOCUS .*" | tail -1 | grep -q "^FOCUS K " || fail "Nach dem Ausblenden keine Markierung in den Kategorien ($(qa | grep -o 'FOCUS .*' | tail -1))"
      shot "test30-kategorie-ausgeblendet"
    else fail "Filme: langes OK auf eine Kategorie fragt nicht nach ($(qa | grep -o 'FOCUS .*' | tail -1))"; fi
  else fail "Test 30: Seitenmenü „Filme“ nicht erreicht"; fi
else fail "Test 30: Test-Sender startet nicht"; fi
if [ -n "$cname" ]; then
  s30=$(count "SET_PANE")
  adb shell am start -S -n $PKG/.MainActivity --es aze_test_device tv --ez aze_test_expert false --ez aze_test_pin false --ez aze_test_settings true >/dev/null
  wait_for "SET_PANE" $((s30+1)) 20 >/dev/null; sleep 4
  if focus_to "SET Listen bearbeiten" KEYCODE_DPAD_DOWN 8; then
    sleep 2
    adb shell input keyevent KEYCODE_DPAD_RIGHT; sleep 1   # Unterkategorie „Live-TV“
    nkb=$(count "POS Filme-Kategorien ausblenden")
    focus_to "TAB Filme" KEYCODE_DPAD_RIGHT 3 || fail "Listen bearbeiten: Unterkategorie „Filme“ nicht erreichbar ($(qa | grep -o 'FOCUS .*' | tail -1))"
    sleep 1.5; shot "test30-kategorien-einblenden"
    # Aziz 08.12.: „viele Kategorien auf einmal ausblenden“ auch ohne „Erweitert“
    [ "$(count "POS Filme-Kategorien ausblenden")" -gt "$nkb" ] || fail "Listen bearbeiten: ohne „Erweitert“ fehlt „Filme-Kategorien ausblenden“"
    if focus_to "EIN $cname" KEYCODE_DPAD_DOWN 8; then
      ne=$(count "EINGEBLENDET Kategorie")
      adb shell input keyevent KEYCODE_DPAD_CENTER; sleep 3
      [ "$(count "EINGEBLENDET Kategorie")" -gt "$ne" ] || fail "Einblenden: OK hat die Kategorie „$cname“ nicht eingeblendet"
    else fail "Einblenden: Kategorie „$cname“ fehlt in „Ausgeblendete Kategorien“ ($(qa | grep -o 'FOCUS .*' | tail -2 | tr '\n' ' '))"; fi
  else fail "Einblenden: Bereich „Listen bearbeiten“ nicht erreichbar"; fi
  set_close
fi
adb shell wm size reset; adb shell wm density reset
alive || fail "Test 30: App nicht mehr da"
hang_check "Schlicht + Aus-/Einblenden" "$T30"

log "== Test 31: Liveticker – nur Tor-Einblendung (keine Ergebnis-Leiste), nur große Ligen, Schnellmenü an/aus"
T31=$(date +%H:%M:%S)
adb shell wm size 540x960; adb shell wm density 160; sleep 2
curl -s --max-time 5 http://127.0.0.1:8090/ticker-reset >/dev/null || note "Test 31" "Zähler des Test-Servers nicht zurückgesetzt"
na=$(count "TICKER_ABFRAGE 1 live"); nt=$(count "TICKER_TOR Test"); nl=$(count "POS TICKER_LEISTE")
adb shell am start -S -n $PKG/.MainActivity --es aze_test_device tv --es aze_test_play_url "http://10.0.2.2:8090/ok.ts" \
  --es aze_test_ticker "http://10.0.2.2:8090" --ei aze_test_ticker_mode 1 >/dev/null
# nur das Bundesliga-Spiel zählt als „live“ (2. Bundesliga wird weggelassen)
if wait_for "TICKER_ABFRAGE 1 live" $((na+1)) 40 >/dev/null; then
  sleep 3; shot "test31-ohne-leiste"
  [ "$(count "POS TICKER_LEISTE")" -eq "$nl" ] || fail "Liveticker: Ergebnis-Leiste erscheint (soll nur Tore zeigen)"
  if wait_for "TICKER_TOR Test" $((nt+1)) 30 >/dev/null; then
    sleep 1.5; shot "test31-tor"
    # Aziz 13.12.: OK auf die Tor-Einblendung → Spiel-Fenster mit Stand, Torschützen und Rot je Mannschaftsseite
    nd=$(count "TICKER_DETAILS auf")
    adb shell input keyevent KEYCODE_DPAD_CENTER; sleep 3
    if [ "$(count "TICKER_DETAILS auf")" -gt "$nd" ]; then
      for i in 1 2 3 4 5 6 7 8 9 10; do qhas -F "POS EREIGNIS 45+2 H" && break; sleep 1; done; sleep 1; shot "test31-spiel-fenster"
      qhas -F "POS EREIGNIS 23 H TOR Max Muster|" || fail "Spiel-Fenster: Tor 23' Max Muster (Heim) fehlt"
      qhas -F "POS EREIGNIS 41 G ROT Karl Rot|" || fail "Spiel-Fenster: Rot 41' Karl Rot (Gast) fehlt"
      qhas -F "POS EREIGNIS 45+2 H TOR Elf Schuetze|" || fail "Spiel-Fenster: Elfmeter 45+2' fehlt"
      qhas -F "Gelb Spieler" && fail "Spiel-Fenster: Gelbe Karte wird gezeigt (nur Tore und Rot)"
      qhas -F "Vorlage Mann" && fail "Spiel-Fenster: Vorlage wird als Ereignis gezeigt"
      # nach Minuten geordnet: 23' über 41' über 45+2'
      y1=$(qa | grep -F "POS EREIGNIS 23 H" | tail -1 | cut -d'|' -f3); y2=$(qa | grep -F "POS EREIGNIS 41 G" | tail -1 | cut -d'|' -f3); y3=$(qa | grep -F "POS EREIGNIS 45+2 H" | tail -1 | cut -d'|' -f3)
      [ "${y1:-0}" -lt "${y2:-0}" ] && [ "${y2:-0}" -lt "${y3:-0}" ] || fail "Spiel-Fenster: nicht nach Minuten geordnet ($y1 $y2 $y3)"
      # Heim links, Gast rechts vom Minuten-Feld: Mittelpunkt der Zeilen ist gleich – Seite über das Protokoll-Kürzel geprüft
      nz=$(count "TICKER_DETAILS zu")
      adb shell input keyevent KEYCODE_BACK; sleep 2
      [ "$(count "TICKER_DETAILS zu")" -gt "$nz" ] || fail "Spiel-Fenster: Zurück schließt nicht"
    else fail "Liveticker: OK auf die Tor-Einblendung öffnet kein Spiel-Fenster"; fi
    qa | grep -F ": TICKER_TOR " | tail -1 | grep -q "Test Heim 1:0 Test Gast" || fail "Liveticker: falsches Tor gemeldet ($(qa | grep -F ': TICKER_TOR ' | tail -1))"
    sleep 6
    qa | grep -F ": TICKER_TOR " | grep -q "Zweit" && fail "Liveticker: Tor aus der 2. Bundesliga gemeldet (nur große Ligen)"
    [ "$(count "POS TICKER_LEISTE")" -eq "$nl" ] || fail "Liveticker: Ergebnis-Leiste nach dem Tor"
  else fail "Liveticker: Tor (0:0 → 1:0) wurde nicht eingeblendet"; fi
else fail "Liveticker: keine Abfrage mit 1 Live-Spiel ($(qa | grep -o 'TICKER_[A-Z]* .*' | tail -2 | tr '\n' ' '))"; fi
# Schnellmenü: „Liveticker“ an → aus → an
n0=$(count "TICKER aus"); n2=$(count "TICKER an")
adb shell input keyevent --longpress KEYCODE_DPAD_CENTER; sleep 2
if focus_to "QM Liveticker" KEYCODE_DPAD_RIGHT 8; then
  shot "test31-schnellmenue"
  adb shell input keyevent KEYCODE_DPAD_CENTER; sleep 1.5
  [ "$(count "TICKER aus")" -gt "$n0" ] || fail "Liveticker: Schnellmenü schaltet nicht aus"
  adb shell input keyevent KEYCODE_BACK; sleep 1   # Menü schließt sich sonst nach 6 s selbst
  ab=$(count "TICKER_ABFRAGE"); sleep 10
  [ "$(count "TICKER_ABFRAGE")" -eq "$ab" ] || fail "Liveticker: fragt nach dem Ausschalten weiter ab"
  # Aziz 20.12.: ausgeschaltet bleibt „Liveticker“ im Schnellmenü und lässt sich dort wieder einschalten
  # (Menü ist schon zu – ein weiteres Zurück würde die Senderliste öffnen)
  adb shell input keyevent --longpress KEYCODE_DPAD_CENTER; sleep 2.5
  if focus_to "QM Liveticker" KEYCODE_DPAD_RIGHT 8; then
    adb shell input keyevent KEYCODE_DPAD_CENTER; sleep 1.5
    [ "$(count "TICKER an")" -gt "$n2" ] || fail "Liveticker: lässt sich im Schnellmenü nicht wieder einschalten"
    adb shell input keyevent KEYCODE_DPAD_CENTER; sleep 1   # wieder aus wie vorher (weitere Tests ohne Ticker)
  else fail "Liveticker: verschwindet ausgeschaltet aus dem Schnellmenü"; fi
  adb shell input keyevent KEYCODE_BACK; sleep 1
else fail "Liveticker: „Liveticker“ im Schnellmenü nicht erreichbar ($(qa | grep -o 'FOCUS .*' | tail -1))"; fi
adb shell wm size reset; adb shell wm density reset
alive || fail "Test 31: App nicht mehr da"
hang_check "Liveticker" "$T31"

log "== Test 32: Rundlauf – unten angekommen → wieder oben (Einstellungen, Filme-Kategorien, Cover)"
T32=$(date +%H:%M:%S)
adb shell wm size 540x960; adb shell wm density 160; sleep 2
# ▲ so lange, bis die Liste unten weitermacht; dann ▼ → wieder oben
rund() { # $1 = Name im Protokoll, $2 = max. Tastendrücke
  local nu no; nu=$(count "RUNDLAUF $1 unten"); no=$(count "RUNDLAUF $1 oben")
  for i in $(seq 1 "$2"); do adb shell input keyevent KEYCODE_DPAD_UP; sleep 0.5; [ "$(count "RUNDLAUF $1 unten")" -gt "$nu" ] && break; done
  sleep 1
  [ "$(count "RUNDLAUF $1 unten")" -gt "$nu" ] || { fail "Rundlauf $1: ▲ oben springt nicht nach unten ($(qa | grep -o 'FOCUS .*' | tail -1))"; return; }
  shot "test32-$1-unten"
  adb shell input keyevent KEYCODE_DPAD_DOWN; sleep 1.5
  [ "$(count "RUNDLAUF $1 oben")" -gt "$no" ] || fail "Rundlauf $1: ▼ unten springt nicht nach oben ($(qa | grep -o 'FOCUS .*' | tail -1))"
  shot "test32-$1-oben"
}
adb shell am start -S -n $PKG/.MainActivity --es aze_test_device tv --es aze_test_xtream "http://10.0.2.2:8090" --ez aze_test_settings true >/dev/null; sleep 6
adb shell input keyevent KEYCODE_DPAD_LEFT; sleep 0.5
rund einstellungen 25
adb shell am start -S -n $PKG/.MainActivity --es aze_test_device tv --es aze_test_xtream "http://10.0.2.2:8090" --ez aze_test_vod true >/dev/null; sleep 8
rund kategorien 40
# Cover: ▶ zu den Covern, dann ▲ in der ersten Reihe → letzte Reihe
adb shell input keyevent KEYCODE_DPAD_RIGHT; sleep 2
rund cover 6
adb shell wm size reset; adb shell wm density reset
alive || fail "Test 32: App nicht mehr da"
hang_check "Rundlauf" "$T32"

log "== Test 33: Lautstärke je Sender (Schnellmenü) – lauter/leiser, gemerkt, kein Fehler"
T33=$(date +%H:%M:%S)
adb shell wm size 540x960; adb shell wm density 160; sleep 2
adb shell am start -S -n $PKG/.MainActivity --es aze_test_device tv --es aze_test_play_url "http://10.0.2.2:8090/ok.ts" >/dev/null
wait_for "FIRST_FRAME" "$(( $(count FIRST_FRAME) + 1 ))" 30 >/dev/null || note "Test 33" "kein erstes Bild"
sleep 2
nl=$(count "LAUTSTAERKE lauter +1"); nf=$(count "LAUTSTAERKE_FEHLER")
adb shell input keyevent --longpress KEYCODE_DPAD_CENTER; sleep 2
if focus_to "QM Lautstärke" KEYCODE_DPAD_RIGHT 8; then
  adb shell input keyevent KEYCODE_DPAD_CENTER; sleep 1.5
  shot "test33-lauter"
  [ "$(count "LAUTSTAERKE lauter +1")" -gt "$nl" ] || fail "Lautstärke: Schnellmenü stellt nicht auf „lauter +1“"
  # zurück auf normal: +2, +3, −2, −1, normal
  for i in 1 2 3 4 5; do adb shell input keyevent KEYCODE_DPAD_CENTER; sleep 0.8; done
  qhas "LAUTSTAERKE normal" || fail "Lautstärke: kommt nicht zurück auf „normal“"
  adb shell input keyevent KEYCODE_BACK; sleep 1
else fail "Lautstärke: „Lautstärke“ im Schnellmenü nicht erreichbar ($(qa | grep -o 'FOCUS .*' | tail -1))"; fi
[ "$(count "LAUTSTAERKE_FEHLER")" -eq "$nf" ] || fail "Lautstärke: Verstärker ließ sich nicht setzen ($(qa | grep -o 'LAUTSTAERKE_FEHLER.*' | tail -1))"
adb shell wm size reset; adb shell wm density reset
alive || fail "Test 33: App nicht mehr da"
hang_check "Lautstärke" "$T33"

log "== Test 34: Sendungs-Info – ▶ lang (Infoleiste), dann OK → Beschreibung, bleibt bis Zurück"
T34=$(date +%H:%M:%S)
adb shell wm size 540x960; adb shell wm density 160; sleep 2
adb shell am start -S -n $PKG/.MainActivity --es aze_test_device tv --es aze_test_playlist "http://10.0.2.2:8090/epg.m3u" --es aze_test_play_url "http://10.0.2.2:8090/ok.ts?e=1" >/dev/null
sleep 12
ni=$(count "SENDUNG_INFO auf"); nm=$(count "mit Beschreibung"); nz=$(count "SENDUNG_INFO zu")
nr=$(count "POS INFO_REST"); nd=$(count "POS INFO_DANACH")
adb shell input keyevent --longpress KEYCODE_DPAD_RIGHT; sleep 1.5; shot "test34-infoleiste"
if [ "$(count "POS INFO_REST")" -gt "$nr" ]; then [ "$(count "POS INFO_DANACH")" -gt "$nd" ] || fail "Infoleiste: „Danach“ fehlt"
else note "Test 34" "Infoleiste ohne Programm – EPG evtl. noch nicht geladen"; fi
adb shell input keyevent KEYCODE_DPAD_CENTER; sleep 2.5
[ "$(count "SENDUNG_INFO auf")" -gt "$ni" ] || fail "Sendungs-Info: OK bei offener Infoleiste öffnet sie nicht ($(qa | grep -E 'INFO_BAR|SENDUNG' | tail -2 | tr '\n' ' '))"
shot "test34-sendungsinfo"
[ "$(count "mit Beschreibung")" -gt "$nm" ] || note "Test 34" "keine Beschreibung angezeigt ($(qa | grep -o 'SENDUNG_INFO .*' | tail -1)) – EPG evtl. noch nicht geladen"
# andere Tasten schließen nicht, nur Zurück
adb shell input keyevent KEYCODE_DPAD_CENTER; sleep 1; adb shell input keyevent KEYCODE_DPAD_RIGHT; sleep 2
[ "$(count "SENDUNG_INFO zu")" -eq "$nz" ] || fail "Sendungs-Info: schließt schon bei OK/▶ (soll nur bei Zurück)"
# Aziz 23.12.: ▶ = nächste Sendung, ◀ = zurück bis zur laufenden
if [ "$(count "mit Beschreibung")" -gt "$nm" ]; then
  qa | grep -o 'SENDUNG_INFO .*' | tail -1 | grep -q "Nachrichten" || fail "Sendungs-Info: ▶ zeigt nicht die nächste Sendung ($(qa | grep -o 'SENDUNG_INFO .*' | tail -1))"
  shot "test34-naechste-sendung"
  adb shell input keyevent KEYCODE_DPAD_LEFT; sleep 2; adb shell input keyevent KEYCODE_DPAD_LEFT; sleep 1
  qa | grep -o 'SENDUNG_INFO .*' | tail -1 | grep -q "Testfilm am Abend" || fail "Sendungs-Info: ◀ führt nicht zur laufenden Sendung zurück ($(qa | grep -o 'SENDUNG_INFO .*' | tail -1))"
fi
adb shell input keyevent KEYCODE_BACK; sleep 1.5
[ "$(count "SENDUNG_INFO zu")" -gt "$nz" ] || fail "Sendungs-Info: Zurück schließt nicht"
# Handy (Aziz 24.12.): nach links wischen = Infoleiste, antippen = Beschreibung, darin wischen = andere Sendung
f=$(count "FIRST_FRAME")
adb shell am start -S -n $PKG/.MainActivity --es aze_test_device phone --ez aze_test_portrait true --es aze_test_playlist "http://10.0.2.2:8090/epg.m3u" --es aze_test_play_url "http://10.0.2.2:8090/ok.ts?e=1" >/dev/null
wait_for "FIRST_FRAME" $((f+1)) 60 >/dev/null; sleep 9
WH=$(scr); SW=${WH%x*}; SH=${WH#*x}
ni=$(count "SENDUNG_INFO auf"); nz=$(count "SENDUNG_INFO zu"); nb=$(count "INFO_BAR an")
links34() { adb shell input swipe $((SW*3/4)) $((SH/2)) $((SW/4)) $((SH/2)) 250; }
links34; sleep 1; shot "test34-handy-infoleiste"
[ "$(count "INFO_BAR an")" -gt "$nb" ] || fail "Handy: nach links wischen zeigt die Infoleiste nicht"
tap "INFO_LEISTE"; sleep 2; shot "test34-handy-beschreibung"
if [ "$(count "SENDUNG_INFO auf")" -gt "$ni" ]; then
  links34; sleep 2; shot "test34-handy-naechste"
  qa | grep -o 'SENDUNG_INFO .*' | tail -1 | grep -q "Nachrichten" || fail "Handy: in der Beschreibung nach links wischen zeigt nicht die nächste Sendung ($(qa | grep -o 'SENDUNG_INFO .*' | tail -1))"
  adb shell input swipe $((SW/4)) $((SH/2)) $((SW*3/4)) $((SH/2)) 250; sleep 2
  qa | grep -o 'SENDUNG_INFO .*' | tail -1 | grep -q "Testfilm am Abend" || fail "Handy: nach rechts wischen führt nicht zur vorigen Sendung zurück ($(qa | grep -o 'SENDUNG_INFO .*' | tail -1))"
  tap "Schließen"; sleep 1; [ "$(count "SENDUNG_INFO zu")" -gt "$nz" ] || fail "Handy: Beschreibung schließt nicht mit ✕"
else fail "Handy: Infoleiste antippen öffnet die Beschreibung nicht"; fi
adb shell wm size reset; adb shell wm density reset
alive || fail "Test 34: App nicht mehr da"
hang_check "Sendungs-Info" "$T34"

log "== Test 35: Filme – Sortieren (Neueste / Bewertung) und „Ähnliche Filme“ in den Details"
T35=$(date +%H:%M:%S)
adb shell wm size 540x960; adb shell wm density 160; sleep 2
c=$(count "VOD_CAT")
adb shell am start -S -n $PKG/.MainActivity --es aze_test_device tv --es aze_test_xtream "http://10.0.2.2:8090" --ez aze_test_vod true >/dev/null
wait_for "VOD_CAT" $((c+1)) 60 >/dev/null; sleep 3
if focus_to "VOD_SORTIEREN" KEYCODE_DPAD_UP 12; then
  qhas -F "POS SORT_WERT Wie Anbieter|" || note "Test 35" "Sortierung stand nicht auf „Wie Anbieter“"
  nc=$(count "VOD_CAT")
  adb shell input keyevent KEYCODE_DPAD_CENTER; sleep 2.5
  qhas -F "VOD_SORT Neueste zuerst" || fail "Sortieren: OK schaltet nicht auf „Neueste zuerst“"
  [ "$(count "VOD_CAT")" -gt "$nc" ] || fail "Sortieren: Kacheln werden nach dem Umschalten nicht neu geordnet"
  shot "test35-neueste"
  adb shell input keyevent KEYCODE_DPAD_CENTER; sleep 2
  qhas -F "VOD_SORT Beste Bewertung" || fail "Sortieren: zweites OK schaltet nicht auf „Beste Bewertung“"
  adb shell input keyevent KEYCODE_DPAD_CENTER; sleep 2
  qhas -F "VOD_SORT Wie Anbieter" || fail "Sortieren: drittes OK kommt nicht zurück auf „Wie Anbieter“"
else fail "Sortieren: Zeile „Sortieren“ mit der Fernbedienung nicht erreichbar ($(qa | grep -o 'FOCUS .*' | tail -1))"; fi
# Entdecken direkt aus Filme & Serien (Aziz 16.12.): Zeile über „Sortieren“, Zurück kommt wieder in die Filme
if focus_to "VOD_ENTDECKEN" KEYCODE_DPAD_UP 4; then
  nd=$(count "DISCOVERY auf"); nz=$(count "DISCOVERY zu")
  adb shell input keyevent KEYCODE_DPAD_CENTER; sleep 3
  [ "$(count "DISCOVERY auf")" -gt "$nd" ] || fail "Entdecken: aus Filme & Serien nicht zu öffnen"
  shot "test35-entdecken"
  # Tastatur zu („Suchen“), dann schließt EIN Zurück
  adb shell input keyevent KEYCODE_ENTER; sleep 1.5
  adb shell input keyevent KEYCODE_BACK; sleep 2
  [ "$(count "DISCOVERY zu")" -gt "$nz" ] || fail "Entdecken (aus Filme): Zurück schließt nicht"
  focus_to "VOD_SORTIEREN" KEYCODE_DPAD_DOWN 4 >/dev/null || note "Test 35" "nach Entdecken nicht wieder bei „Sortieren“"
else fail "Entdecken: Zeile in Filme & Serien nicht erreichbar ($(qa | grep -o 'FOCUS .*' | tail -1))"; fi
# Ähnliche Filme: ins Raster, ersten Film öffnen
focus_to "VOD_SORTIEREN" KEYCODE_DPAD_UP 3 >/dev/null; adb shell input keyevent KEYCODE_DPAD_DOWN; sleep 1; adb shell input keyevent KEYCODE_DPAD_DOWN; sleep 1
adb shell input keyevent KEYCODE_DPAD_RIGHT; sleep 2
na=$(count "AEHNLICH ")
adb shell input keyevent KEYCODE_DPAD_CENTER; sleep 6
if [ "$(count "AEHNLICH ")" -gt "$na" ]; then
  note "Ähnliche Filme" "$(qa | grep -o 'AEHNLICH .*' | tail -1)"
  if qhas -F "POS AE "; then
    shot "test35-aehnlich"
    for i in 1 2 3 4 5 6; do qa | grep -o "FOCUS .*" | tail -1 | grep -q "^FOCUS AE " && break; adb shell input keyevent KEYCODE_DPAD_DOWN; sleep 1; done
    if qa | grep -o "FOCUS .*" | tail -1 | grep -q "^FOCUS AE "; then
      no=$(count "AEHNLICH_OEFFNET")
      adb shell input keyevent KEYCODE_DPAD_CENTER; sleep 3
      [ "$(count "AEHNLICH_OEFFNET")" -gt "$no" ] || fail "Ähnliche Filme: OK öffnet den Film nicht"
      # Aziz 22.12.: Zurück aus dem ähnlichen Film = wieder der Film davor (nicht gleich die Übersicht)
      nz=$(count "DETAIL_ZURUECK"); adb shell input keyevent KEYCODE_BACK
      for i in $(seq 1 8); do [ "$(count "DETAIL_ZURUECK")" -gt "$nz" ] && break; sleep 0.5; done
      [ "$(count "DETAIL_ZURUECK")" -gt "$nz" ] || fail "Ähnliche Filme: Zurück führt nicht zum Film davor"
      sleep 3; qa | grep -o "FOCUS .*" | tail -1 | grep -q "^FOCUS AE " || note "Ähnliche Filme" "nach Zurück Markierung auf $(qa | grep -o 'FOCUS .*' | tail -1)"
    else note "Ähnliche Filme" "Reihe mit ▼ nicht erreicht ($(qa | grep -o 'FOCUS .*' | tail -1))"; fi
  else note "Ähnliche Filme" "keine Treffer (Test-Anbieter, ohne TMDB) – Reihe nicht gezeigt"; fi
else fail "Ähnliche Filme: Suche lief in den Details nicht ($(qa | grep -o 'FOCUS .*' | tail -1))"; fi
adb shell wm size reset; adb shell wm density reset
alive || fail "Test 35: App nicht mehr da"
hang_check "Filme sortieren/ähnlich" "$T35"

log "== Test 36: AZE Deep Discovery – Themensuche über TV, Filme und Serien"
T36=$(date +%H:%M:%S)
adb shell am start -S -n $PKG/.MainActivity --es aze_test_device tv --es aze_test_xtream "http://10.0.2.2:8090" >/dev/null; sleep 8
adb shell input keyevent KEYCODE_PROG_GREEN; sleep 2
focus_to "QM Ton" KEYCODE_DPAD_UP 2 >/dev/null
if focus_to "QM Entdecken" KEYCODE_DPAD_DOWN 3 || focus_to "QM Entdecken" KEYCODE_DPAD_RIGHT 3 || focus_to "QM Entdecken" KEYCODE_DPAD_DOWN 14; then
  nd=$(count "DISCOVERY auf")
  adb shell input keyevent KEYCODE_DPAD_CENTER; sleep 3
  if [ "$(count "DISCOVERY auf")" -gt "$nd" ]; then
    for i in $(seq 1 40); do qhas -F "DISCOVERY_INDEX" && break; sleep 1; done
    note "Deep Discovery" "$(qa | grep -o 'DISCOVERY_INDEX.*' | tail -1)"
    qhas -F "DISCOVERY_INDEX" || fail "Entdecken: Inhalte werden nicht eingelesen"
    qhas -F "DISCOVERY_FELD fokus" || fail "Entdecken: Suchfeld hat beim Öffnen keinen Fokus"
    adb shell input text "Abenteuer"; sleep 4
    for i in $(seq 1 10); do qhas -F "DISCOVERY_SUCHE „Abenteuer“" && break; sleep 1; done
    note "Deep Discovery Suche" "$(qa | grep -o 'DISCOVERY_SUCHE.*' | tail -1)"
    qa | grep -o 'DISCOVERY_SUCHE „Abenteuer“.*' | tail -1 | grep -q "Filme [1-9]" || fail "Entdecken: „Abenteuer“ findet keine Filme"
    shot "test36-entdecken"
    # Erwachsene bleiben aus, bis man sie einschaltet
    qhas -F "POS D Erwachsene|" || fail "Entdecken: Schalter „Erwachsene“ fehlt"
    # ersten Treffer öffnen: Enter („Suchen“ auf der Tastatur) schließt die Tastatur und geht nach unten
    adb shell input keyevent KEYCODE_ENTER; sleep 2
    for i in 1 2 3 4 5 6; do qa | grep -o "FOCUS .*" | tail -1 | grep -q "^FOCUS DH " && break; adb shell input keyevent KEYCODE_DPAD_DOWN; sleep 1; done
    if qa | grep -o "FOCUS .*" | tail -1 | grep -q "^FOCUS DH "; then
      # Aziz 16.12. „Markierung springt“: ▼/▲ wechselt die Reihe und kommt an dieselbe Stelle zurück
      f0=$(qa | grep -o 'DISCOVERY_FOKUS .*' | tail -1)
      adb shell input keyevent KEYCODE_DPAD_RIGHT; sleep 1
      f1=$(qa | grep -o 'DISCOVERY_FOKUS .*' | tail -1)
      rows=$(( $(qa | grep -o 'DISCOVERY_SUCHE „Abenteuer“.*' | tail -1 | grep -o ' | ' | wc -l) + 1 ))
      if [ "$rows" -ge 2 ]; then
        adb shell input keyevent KEYCODE_DPAD_DOWN; sleep 1.5
        qa | grep -o 'DISCOVERY_FOKUS .*' | tail -1 | grep -q "^DISCOVERY_FOKUS 1 " || fail "Entdecken: ▼ führt nicht in die zweite Reihe ($(qa | grep -o 'DISCOVERY_FOKUS .*' | tail -1))"
        sleep 0.6; shot "test36-zweite-reihe"
        adb shell input keyevent KEYCODE_DPAD_UP; sleep 1.5
        [ "$(qa | grep -o 'DISCOVERY_FOKUS .*' | tail -1)" = "$f1" ] || fail "Entdecken: ▲ kommt nicht an dieselbe Stelle zurück (war „$f1“, jetzt „$(qa | grep -o 'DISCOVERY_FOKUS .*' | tail -1)“)"
      else note "Entdecken" "nur eine Reihe – ▲▼-Prüfung übersprungen"; fi
      # Aziz 23.12.: Leiste mit allen Kategorien – ▲ aus der ersten Reihe, ▶ nächste Kategorie, OK geht in die Reihe
      adb shell input keyevent KEYCODE_DPAD_UP; sleep 1
      qa | grep -o "FOCUS .*" | tail -1 | grep -q "^FOCUS DC " || fail "Entdecken: ▲ führt nicht in die Kategorien-Leiste ($(qa | grep -o 'FOCUS .*' | tail -1))"
      if [ "$rows" -ge 2 ]; then
        adb shell input keyevent KEYCODE_DPAD_RIGHT; sleep 1.5; shot "test36-kategorien"
        adb shell input keyevent KEYCODE_DPAD_CENTER; sleep 1.5
        qa | grep -o 'DISCOVERY_FOKUS .*' | tail -1 | grep -q "^DISCOVERY_FOKUS 1 " || fail "Entdecken: Kategorie öffnen führt nicht in ihre Reihe ($(qa | grep -o 'DISCOVERY_FOKUS .*' | tail -1))"
        adb shell input keyevent KEYCODE_DPAD_UP; sleep 1.5
      else adb shell input keyevent KEYCODE_DPAD_DOWN; sleep 1.5; fi
      [ "$(qa | grep -o 'DISCOVERY_FOKUS .*' | tail -1)" = "$f1" ] || fail "Entdecken: aus der Kategorien-Leiste nicht zurück an dieselbe Stelle ($(qa | grep -o 'DISCOVERY_FOKUS .*' | tail -1))"
      adb shell input keyevent KEYCODE_DPAD_LEFT; sleep 1
      [ "$(qa | grep -o 'DISCOVERY_FOKUS .*' | tail -1)" = "$f0" ] || note "Entdecken" "◀ nicht zurück auf die erste Kachel ($(qa | grep -o 'DISCOVERY_FOKUS .*' | tail -1))"
      no=$(count "DISCOVERY_OEFFNET")
      adb shell input keyevent KEYCODE_DPAD_CENTER; sleep 4
      [ "$(count "DISCOVERY_OEFFNET")" -gt "$no" ] || fail "Entdecken: OK auf einen Treffer öffnet nichts"
      shot "test36-geoeffnet"
      # Film/Serie geöffnet: Zurück aus den Details → wieder Entdecken mit derselben Suche (Aziz 15.12.)
      if qa | grep -o 'DISCOVERY_OEFFNET .*' | tail -1 | grep -qE '^DISCOVERY_OEFFNET (1|2) '; then
        # Absturz 23.12.: ähnlichen Film (nicht den ersten) öffnen und zurück – die Liste davor ist kürzer
        for i in $(seq 1 8); do qa | grep -o "FOCUS .*" | tail -1 | grep -q "^FOCUS AE " && break; adb shell input keyevent KEYCODE_DPAD_DOWN; sleep 1; done
        if qa | grep -o "FOCUS .*" | tail -1 | grep -q "^FOCUS AE "; then
          adb shell input keyevent KEYCODE_DPAD_RIGHT; sleep 1
          na=$(count "AEHNLICH_OEFFNET"); adb shell input keyevent KEYCODE_DPAD_CENTER; sleep 3
          [ "$(count "AEHNLICH_OEFFNET")" -gt "$na" ] || fail "Ähnliche Filme aus Entdecken: OK öffnet nicht"
          nr=$(count "DETAIL_ZURUECK"); adb shell input keyevent KEYCODE_BACK; sleep 3
          [ "$(count "DETAIL_ZURUECK")" -gt "$nr" ] || fail "Ähnliche Filme aus Entdecken: Zurück führt nicht zum Film davor"
          alive || fail "Ähnliche Filme: Absturz beim Zurückgehen"
        else note "Test 36" "Reihe „Ähnliche Filme“ nicht erreicht ($(qa | grep -o 'FOCUS .*' | tail -1))"; fi
        nd2=$(count "DISCOVERY auf"); ns2=$(count "DISCOVERY_SUCHE „Abenteuer“")
        adb shell input keyevent KEYCODE_BACK; sleep 4
        qhas -F "DISCOVERY_ZURUECK" || fail "Entdecken: Zurück aus den Film-Details führt nicht zu Entdecken"
        [ "$(count "DISCOVERY auf")" -gt "$nd2" ] || fail "Entdecken: nach Zurück nicht wieder offen"
        # Aziz 16.12.: dieselbe Ansicht ohne neue Suche – die zuletzt geöffnete Kachel hat wieder den Fokus
        for i in $(seq 1 15); do qhas -F "DISCOVERY_WIEDER_DA" && break; sleep 1; done
        qhas -F "DISCOVERY_WIEDER_DA" || fail "Entdecken: nach Zurück nicht wieder auf der geöffneten Kachel"
        [ "$(count "DISCOVERY_SUCHE „Abenteuer“")" -gt "$ns2" ] && fail "Entdecken: nach Zurück wurde neu gesucht (soll die alte Ansicht behalten)"
        shot "test36-wieder-da"
        # einmal Zurück schließt Entdecken (Aziz 16.12.: „muss mehrmals Zurück drücken“)
        nz=$(count "DISCOVERY zu")
        adb shell input keyevent KEYCODE_BACK; sleep 2
        [ "$(count "DISCOVERY zu")" -gt "$nz" ] || fail "Entdecken: ein Zurück schließt das Fenster nicht"
      else note "Deep Discovery" "erster Treffer ist kein Film – Zurück-Prüfung übersprungen"; fi
    else fail "Entdecken: Treffer mit der Fernbedienung nicht erreichbar ($(qa | grep -o 'FOCUS .*' | tail -1))"; fi
  else fail "Entdecken: öffnet nicht"; fi
else fail "Entdecken: Eintrag im Schnellmenü fehlt ($(qa | grep -o 'FOCUS .*' | tail -1))"; fi
alive || fail "Test 36: App nicht mehr da"
hang_check "Deep Discovery" "$T36"

log "== Test 37: VLC – verlassene Sender werden erst im Hintergrund angehalten (kein „App reagiert nicht“)"
T37=$(date +%H:%M:%S)
nv=$(count "FIRST_FRAME_VLC"); na=$(count "VLC_ABBAU")
adb shell am start -S -n $PKG/.MainActivity --es aze_test_device tv --es aze_test_engine vlc >/dev/null
for i in $(seq 1 25); do [ "$(count "FIRST_FRAME_VLC")" -gt "$nv" ] && break; sleep 1; done
if [ "$(count "FIRST_FRAME_VLC")" -gt "$nv" ]; then
  for k in KEYCODE_CHANNEL_UP KEYCODE_CHANNEL_UP KEYCODE_CHANNEL_DOWN KEYCODE_CHANNEL_UP; do adb shell input keyevent $k; sleep 4; done
  sleep 4
  note "VLC-Abbau" "$(qa | grep -o 'VLC_ABBAU.*' | tail -3 | tr '\n' ' ')"
  [ "$(count "VLC_ABBAU")" -ge $((na+3)) ] || fail "VLC: verlassene Sender werden nicht im Hintergrund angehalten ($(count "VLC_ABBAU") Abbau)"
  qa | grep -o 'VLC_ABBAU.*' | tail -4 | grep -q "zu lange" && note "VLC-Abbau" "einmal länger als 4 s"
  shot "test37-vlc"
else note "VLC-Abbau" "kein VLC-Bild im Emulator – übersprungen"; fi
alive || fail "Test 37: App nicht mehr da"
hang_check "VLC umschalten" "$T37"
adb shell am start -S -n $PKG/.MainActivity --es aze_test_device tv --es aze_test_engine auto >/dev/null; sleep 4

log "== Test 38: Sendersuche – Treffer durchschalten, Liste bleibt offen; Schnellmenü verschieben (OK lang, ◀ ▶) – Aziz 16.12."
T38=$(date +%H:%M:%S)
adb shell am start -S -n $PKG/.MainActivity --es aze_test_device tv >/dev/null; sleep 8
ns=$(count "SENDERSUCHE auf")
adb shell input keyevent KEYCODE_PROG_YELLOW; sleep 2
if [ "$(count "SENDERSUCHE auf")" -gt "$ns" ]; then
  adb shell input text "Normal"; sleep 2
  adb shell input keyevent KEYCODE_ENTER; sleep 1.5
  qa | grep -o "FOCUS .*" | tail -1 | grep -q "^FOCUS S " || { adb shell input keyevent KEYCODE_DPAD_DOWN; sleep 1; }
  # nicht den Sender nehmen, der schon läuft (sonst gibt es nichts umzuschalten)
  cur=$(qa | grep -o 'ZAP_START .*' | tail -1 | sed 's/^ZAP_START //')
  [ "$(qa | grep -o "FOCUS .*" | tail -1)" = "FOCUS S $cur" ] && { adb shell input keyevent KEYCODE_DPAD_DOWN; sleep 1; }
  f1=$(qa | grep -o "FOCUS .*" | tail -1 | sed 's/^FOCUS S //')
  if [ -n "$f1" ] && qa | grep -o "FOCUS .*" | tail -1 | grep -q "^FOCUS S "; then
    ng=$(count "GONE Schließen"); nz=$(count "ZAP_START $f1")
    adb shell input keyevent KEYCODE_DPAD_CENTER; sleep 3
    [ "$(count "ZAP_START $f1")" -gt "$nz" ] || fail "Sendersuche: OK schaltet nicht auf „$f1“ um"
    [ "$(count "GONE Schließen")" -eq "$ng" ] || fail "Sendersuche: Liste geht nach dem Umschalten zu (soll offen bleiben)"
    shot "test38-suche-zappt"
    # zum anderen Treffer und wieder umschalten – Liste bleibt offen
    adb shell input keyevent KEYCODE_DPAD_DOWN; sleep 1
    qa | grep -o "FOCUS .*" | tail -1 | grep -q "^FOCUS S $f1$" && { adb shell input keyevent KEYCODE_DPAD_UP; sleep 1; }
    f2=$(qa | grep -o "FOCUS .*" | tail -1 | sed 's/^FOCUS S //')
    if [ -n "$f2" ] && [ "$f2" != "$f1" ] && qa | grep -o "FOCUS .*" | tail -1 | grep -q "^FOCUS S "; then
      nz2=$(count "ZAP_START $f2")
      adb shell input keyevent KEYCODE_DPAD_CENTER; sleep 3
      [ "$(count "ZAP_START $f2")" -gt "$nz2" ] || fail "Sendersuche: zweiter Treffer „$f2“ schaltet nicht um"
      [ "$(count "GONE Schließen")" -eq "$ng" ] || fail "Sendersuche: Liste geht beim zweiten Umschalten zu"
      qa | grep -o "FOCUS .*" | tail -1 | grep -q "^FOCUS S " || fail "Sendersuche: nach dem Umschalten keine Markierung mehr in der Liste ($(qa | grep -o 'FOCUS .*' | tail -1))"
    else note "Sendersuche" "zweiter Treffer nicht erreichbar ($(qa | grep -o 'FOCUS .*' | tail -1))"; fi
    # Zurück schließt die Liste
    for i in 1 2; do adb shell input keyevent KEYCODE_BACK; sleep 2; [ "$(count "GONE Schließen")" -gt "$ng" ] && break; done
    [ "$(count "GONE Schließen")" -gt "$ng" ] || fail "Sendersuche: Zurück schließt die Liste nicht"
  else fail "Sendersuche: Treffer für „Normal“ nicht erreichbar ($(qa | grep -o 'FOCUS .*' | tail -1))"; fi
else fail "Sendersuche: Gelb öffnet die Suche nicht"; fi
sleep 2
# Schnellmenü verschieben (Aziz 16.12.: direkt in der Leiste mit ◀ ▶): OK lang auf „Ton“, ▶ verschiebt, OK legt ab;
# ganz nach rechts = unter „Mehr …“; OK lang unter „Mehr …“ holt ihn zurück in die Leiste
adb shell input keyevent KEYCODE_PROG_GREEN; sleep 2
focus_to "QM Ton" KEYCODE_DPAD_LEFT 4 >/dev/null
lastf() { qa | grep -o 'FOCUS .*' | tail -1; }
if [ "$(lastf)" = "FOCUS QM Ton" ]; then
  nv=$(count "QM_VERSCHIEBEN Ton")
  adb shell input keyevent --longpress KEYCODE_DPAD_CENTER; sleep 2
  if [ "$(count "QM_VERSCHIEBEN Ton")" -gt "$nv" ]; then
    qhas -F "QM_ABGELEGT Ton" && fail "Verschieben: das Loslassen des langen OK hat „Ton“ gleich wieder abgelegt"
    adb shell input keyevent KEYCODE_DPAD_RIGHT; sleep 1
    qa | grep -o "QM_VERSCHOBEN.*" | tail -1 | grep -q "^QM_VERSCHOBEN Ton L 1$" || fail "Verschieben: ▶ schiebt „Ton“ nicht an Platz 2 ($(qa | grep -o 'QM_VERSCHOBEN.*' | tail -1))"
    [ "$(lastf)" = "FOCUS QM Ton" ] || fail "Verschieben: Markierung bleibt nicht auf „Ton“ ($(lastf))"
    shot "test38-verschieben"
    adb shell input keyevent KEYCODE_DPAD_CENTER; sleep 1
    qhas -F "QM_ABGELEGT Ton" || fail "Verschieben: OK legt „Ton“ nicht ab"
    adb shell input keyevent KEYCODE_DPAD_LEFT; sleep 1
    [ "$(lastf)" = "FOCUS QM Lautstärke" ] || fail "Verschieben: links von „Ton“ steht nicht „Lautstärke“ ($(lastf))"
    # ganz nach rechts → unter „Mehr …“
    adb shell input keyevent KEYCODE_DPAD_RIGHT; sleep 1
    adb shell input keyevent --longpress KEYCODE_DPAD_CENTER; sleep 2
    for i in $(seq 1 14); do qhas -F "QM_IN_MEHR Ton" && break; adb shell input keyevent KEYCODE_DPAD_RIGHT; sleep 0.8; done
    if qhas -F "QM_IN_MEHR Ton"; then
      sleep 1; [ "$(lastf)" = "FOCUS QM Mehr" ] || note "Verschieben" "nach „unter Mehr“ nicht auf „Mehr …“ ($(lastf))"
      shot "test38-unter-mehr"
      # „Mehr …“ öffnen, „Ton“ steht dort oben – OK lang holt ihn zurück in die Leiste, ◀ bis ganz vorne
      focus_to "QM Mehr" KEYCODE_DPAD_RIGHT 12 >/dev/null
      adb shell input keyevent KEYCODE_DPAD_CENTER; sleep 1.5
      if [ "$(lastf)" = "FOCUS QM Ton" ]; then
        nv=$(count "QM_VERSCHIEBEN Ton")
        adb shell input keyevent --longpress KEYCODE_DPAD_CENTER; sleep 2
        [ "$(count "QM_VERSCHIEBEN Ton")" -gt "$nv" ] || fail "Verschieben: OK lang unter „Mehr …“ holt „Ton“ nicht in die Leiste"
        [ "$(lastf)" = "FOCUS QM Ton" ] || fail "Verschieben: nach dem Zurückholen nicht auf „Ton“ ($(lastf))"
        for i in $(seq 1 14); do qa | grep -o "QM_VERSCHOBEN.*" | tail -1 | grep -q "^QM_VERSCHOBEN Ton L 0$" && break; adb shell input keyevent KEYCODE_DPAD_LEFT; sleep 0.8; done
        qa | grep -o "QM_VERSCHOBEN.*" | tail -1 | grep -q "^QM_VERSCHOBEN Ton L 0$" || fail "Verschieben: ◀ bringt „Ton“ nicht wieder nach vorne ($(qa | grep -o 'QM_VERSCHOBEN.*' | tail -1))"
        adb shell input keyevent KEYCODE_BACK; sleep 1   # Zurück legt auch ab
        [ "$(count "QM_ABGELEGT Ton")" -ge 2 ] || fail "Verschieben: Zurück legt „Ton“ nicht ab"
      else fail "Verschieben: „Ton“ steht nicht oben unter „Mehr …“ ($(lastf))"; fi
    else fail "Verschieben: ganz nach rechts landet „Ton“ nicht unter „Mehr …“"; fi
  else fail "Schnellmenü: OK lang beginnt kein Verschieben"; fi
  adb shell input keyevent KEYCODE_BACK; sleep 1
else fail "Schnellmenü: „Ton“ nicht markiert ($(lastf))"; fi
alive || fail "Test 38: App nicht mehr da"
hang_check "Sendersuche/Verschieben" "$T38"

log "== Test 39: Sprache Englisch (Aziz 16.12.: App auf Deutsch, Englisch, Türkisch) – lädt, Rundgang, fehlende Texte melden"
T39=$(date +%H:%M:%S)
en_start() { adb shell am start -S -n $PKG/.MainActivity --es aze_test_device tv --es aze_test_lang en --es aze_test_xtream "http://10.0.2.2:8090" "$@" >/dev/null; sleep 8; }
en_start
qhas -F "I18N en" || fail "Sprache: englische Übersetzung wird nicht geladen ($(qa | grep -o 'I18N .*' | tail -1))"
shot "test39-en-fernsehen"
adb shell input keyevent KEYCODE_PROG_GREEN; sleep 2; shot "test39-en-schnellmenue"
adb shell input keyevent KEYCODE_BACK; sleep 1.5
for i in 1 2 3; do adb shell input keyevent KEYCODE_DPAD_LEFT; sleep 1.5; done; shot "test39-en-menue"
# (kein mehrfaches Zurück: das beendet die App – jeder Abschnitt startet sie neu)
en_start; adb shell input keyevent KEYCODE_PROG_YELLOW; sleep 2; shot "test39-en-suche"
# Entdecken und Filme über das Schnellmenü
en_start; adb shell input keyevent KEYCODE_PROG_GREEN; sleep 2
if focus_to "QM Entdecken" KEYCODE_DPAD_DOWN 3 || focus_to "QM Entdecken" KEYCODE_DPAD_RIGHT 6; then
  adb shell input keyevent KEYCODE_DPAD_CENTER; sleep 4; shot "test39-en-entdecken"
else note "Sprache" "Entdecken nicht erreicht ($(qa | grep -o 'FOCUS .*' | tail -1))"; fi
en_start; adb shell input keyevent KEYCODE_PROG_GREEN; sleep 2
if focus_to "QM Filme" KEYCODE_DPAD_DOWN 3 || focus_to "QM Filme" KEYCODE_DPAD_RIGHT 6; then
  adb shell input keyevent KEYCODE_DPAD_CENTER; sleep 6; shot "test39-en-filme"
  adb shell input keyevent KEYCODE_DPAD_RIGHT; sleep 1.5; adb shell input keyevent KEYCODE_DPAD_CENTER; sleep 4; shot "test39-en-film-details"
else note "Sprache" "Filme nicht erreicht ($(qa | grep -o 'FOCUS .*' | tail -1))"; fi
# Einstellungen: durch die Bereiche
adb shell am start -S -n $PKG/.MainActivity --es aze_test_device tv --es aze_test_lang en --ez aze_test_settings true >/dev/null; sleep 6
shot "test39-en-einstellungen"
for i in $(seq 1 16); do adb shell input keyevent KEYCODE_DPAD_DOWN; sleep 0.8; done; shot "test39-en-einstellungen-unten"
# Türkisch: lädt
adb shell am start -S -n $PKG/.MainActivity --es aze_test_device tv --es aze_test_lang tr >/dev/null; sleep 7
qhas -F "I18N tr" || fail "Sprache: türkische Übersetzung wird nicht geladen"
shot "test39-tr-fernsehen"
adb shell input keyevent KEYCODE_PROG_GREEN; sleep 2; shot "test39-tr-schnellmenue"
adb shell input keyevent KEYCODE_BACK; sleep 1.5
for i in 1 2 3; do adb shell input keyevent KEYCODE_DPAD_LEFT; sleep 1.5; done; shot "test39-tr-menue"
note "Fehlende Übersetzungen (englisch)" "$(qa | grep -o 'I18N_FEHLT .*' | sed 's/^I18N_FEHLT //' | sort -u | head -200)"
alive || fail "Test 39: App nicht mehr da"
hang_check "Sprache" "$T39"
# Neuinstallation: zuerst Sprachauswahl (Aziz 17.12.)
adb shell am start -S -n $PKG/.MainActivity --es aze_test_device tv --ez aze_test_langpick true >/dev/null; sleep 5
qhas -F "SPRACHWAHL offen" || fail "Sprachauswahl beim ersten Start fehlt"
shot "test39-sprachwahl"
focus_to "Sprache de" KEYCODE_DPAD_RIGHT 4 || fail "Sprachauswahl: Deutsch nicht erreichbar ($(qa | grep -o 'FOCUS .*' | tail -1))"
adb shell input keyevent KEYCODE_DPAD_CENTER; sleep 3
qhas -F "SPRACHWAHL de" || fail "Sprachauswahl: OK wählt nicht"
qhas -F "SPRACHE de" || fail "Sprachauswahl: Sprache nicht gesetzt"
alive || fail "Sprachauswahl: App nicht mehr da"
adb shell am start -S -n $PKG/.MainActivity --es aze_test_device tv --es aze_test_lang de >/dev/null; sleep 4

log "== Test 40: Fußball heute – Spiel-Übersicht (OK lang) mit und ohne Sender stürzt nicht ab (Aziz 22.12.)"
T40=$(date +%H:%M:%S)
fuss_da() { alive || { fail "Fußball heute: App abgestürzt ($1)"; return 1; }; }
adb shell wm size 540x960; adb shell wm density 160; sleep 2
nz=$(count "FUSSBALL_ZURUECK"); ns=$(count "POS SPIEL_FENSTER sender"); na=$(count "POS SPIEL_FENSTER aehnlich"); nl=$(count "POS SPIEL_FENSTER leer"); nf=$(count "FIRST_FRAME")
adb shell am start -S -n $PKG/.MainActivity --es aze_test_device tv --es aze_test_play_url "http://10.0.2.2:8090/ok.ts" \
  --es aze_test_ticker "http://10.0.2.2:8090" --ei aze_test_ticker_mode 0 >/dev/null
wait_for "FIRST_FRAME" $((nf+1)) 40 >/dev/null; sleep 3
# echter Weg wie am Fernseher: OK lang → Schnellmenü → „Fußball heute“
adb shell input keyevent --longpress KEYCODE_DPAD_CENTER; sleep 2.5
if focus_to "QM Fußball heute" KEYCODE_DPAD_RIGHT 10; then
  adb shell input keyevent KEYCODE_DPAD_CENTER
  if wait_for "FUSSBALL_ZURUECK" $((nz+1)) 60 >/dev/null; then
    sleep 1; shot "test40-liste"
    # 0 = Zweit Heim (ohne Sender), 1 = Test Heim (Sender im TV-Plan)
    if focus_to "F 1" KEYCODE_DPAD_DOWN 4; then
      adb shell input keyevent --longpress KEYCODE_DPAD_CENTER
      if wait_for "POS SPIEL_FENSTER sender" $((ns+1)) 15 >/dev/null; then
        sleep 1; shot "test40-uebersicht"; fuss_da "Übersicht mit Sendern"
        # Sender aus dem TV-Plan → ähnliche eigene Sender
        if focus_to "SPIEL_PLAN 0" KEYCODE_DPAD_DOWN 10; then
          adb shell input keyevent KEYCODE_DPAD_CENTER
          wait_for "POS SPIEL_FENSTER aehnlich" $((na+1)) 10 >/dev/null || fail "Fußball heute: ähnliche Sender öffnen nicht"
          sleep 1; shot "test40-aehnlich"; fuss_da "ähnliche Sender"
          adb shell input keyevent KEYCODE_BACK; sleep 1
        else fail "Fußball heute: Sender aus dem TV-Plan nicht erreichbar ($(qa | grep -o 'FOCUS .*' | tail -1))"; fi
        nz=$(count "FUSSBALL_ZURUECK 1")
        adb shell input keyevent KEYCODE_BACK
        wait_for "FUSSBALL_ZURUECK 1" $((nz+1)) 10 >/dev/null || fail "Fußball heute: Zurück aus der Übersicht landet nicht beim Spiel"
        sleep 1
      else fail "Fußball heute: Spiel-Übersicht (OK lang) öffnet nicht"; fi
    else fail "Fußball heute: Spiel mit Sendern nicht erreichbar ($(qa | grep -o 'FOCUS .*' | tail -1))"; fi
    # Spiel ohne Sender: kurzes OK zeigt die Übersicht mit Hinweis
    if focus_to "F 0" KEYCODE_DPAD_UP 4; then
      adb shell input keyevent KEYCODE_DPAD_CENTER
      wait_for "POS SPIEL_FENSTER leer" $((nl+1)) 10 >/dev/null || fail "Fußball heute: Übersicht ohne Sender öffnet nicht"
      sleep 1; shot "test40-ohne-sender"; fuss_da "Übersicht ohne Sender"
      adb shell input keyevent KEYCODE_BACK; sleep 1
    else fail "Fußball heute: Spiel ohne Sender nicht erreichbar ($(qa | grep -o 'FOCUS .*' | tail -1))"; fi
    adb shell input keyevent KEYCODE_BACK; sleep 2
  else fail "Fußball heute: Spiele laden nicht"; fi
else fail "Fußball heute: Kachel im Schnellmenü nicht erreichbar ($(qa | grep -o 'FOCUS .*' | tail -1))"; fi
adb shell wm size reset; adb shell wm density reset
alive || fail "Test 40: App nicht mehr da"
hang_check "Fußball heute" "$T40"

log "== Test 41: Liveticker – Tor aberkannt (Mannschaft und Schütze), Halbzeit, Endstand (Aziz 22.12.)"
T41=$(date +%H:%M:%S)
adb shell wm size 540x960; adb shell wm density 160; sleep 2
curl -s --max-time 5 http://127.0.0.1:8090/ticker-reset-var >/dev/null || note "Test 41" "Test-Server nicht umgestellt"
na=$(count ": TICKER_ABERKANNT"); nh=$(count ": TICKER_HALBZEIT"); ne=$(count ": TICKER_ENDE"); nt=$(count ": TICKER_TOR ")
adb shell am start -S -n $PKG/.MainActivity --es aze_test_device tv --es aze_test_play_url "http://10.0.2.2:8090/ok.ts" \
  --es aze_test_ticker "http://10.0.2.2:8090" --ei aze_test_ticker_mode 1 >/dev/null
wait_for ": TICKER_TOR " $((nt+1)) 60 >/dev/null || fail "Liveticker: Tor vor dem Aberkennen nicht gemeldet"
if wait_for ": TICKER_ABERKANNT" $((na+1)) 60 >/dev/null; then
  sleep 1.5; shot "test41-aberkannt"
  z=$(qa | grep -F ": TICKER_ABERKANNT" | tail -1)
  case "$z" in *"vorher 1:0 (Max Muster, 61')"*) ;; *) fail "Liveticker: aberkanntes Tor ohne Schütze/alten Stand ($z)";; esac
else fail "Liveticker: aberkanntes Tor wird nicht gemeldet"; fi
if wait_for ": TICKER_HALBZEIT" $((nh+1)) 60 >/dev/null; then sleep 9; shot "test41-halbzeit"; else fail "Liveticker: Halbzeitstand wird nicht gemeldet"; fi
if wait_for ": TICKER_ENDE" $((ne+1)) 60 >/dev/null; then sleep 6; shot "test41-ende"; else fail "Liveticker: Endstand wird nicht gemeldet"; fi
sleep 9
# (Verzögerung je Liga wird unten geprüft)
[ "$(count ": TICKER_ABERKANNT")" -eq $((na+1)) ] && [ "$(count ": TICKER_HALBZEIT")" -eq $((nh+1)) ] && [ "$(count ": TICKER_ENDE")" -eq $((ne+1)) ] || fail "Liveticker: Meldung doppelt"
curl -s --max-time 5 http://127.0.0.1:8090/ticker-reset >/dev/null || true
# Verzögerung je Liga (Aziz 24.12.): die Einblendung kommt erst nach den eingestellten Sekunden
nw=$(count ": TICKER_WARTET"); nt=$(count ": TICKER_TOR ")
adb shell am start -S -n $PKG/.MainActivity --es aze_test_device tv --es aze_test_play_url "http://10.0.2.2:8090/ok.ts" \
  --es aze_test_ticker "http://10.0.2.2:8090" --ei aze_test_ticker_mode 1 --ei aze_test_ticker_delay 15 >/dev/null
if wait_for ": TICKER_WARTET 15 s" $((nw+1)) 60 >/dev/null; then
  sleep 5; [ "$(count ": TICKER_TOR ")" -eq "$nt" ] || fail "Liveticker: Tor kommt trotz Verzögerung sofort"
  wait_for ": TICKER_TOR " $((nt+1)) 25 >/dev/null || fail "Liveticker: Tor kommt nach der Verzögerung nicht"
else fail "Liveticker: Verzögerung wird nicht angewendet"; fi
# Einstellungen → Fußball → „Liveticker: Verzögerung“
adb shell am start -S -n $PKG/.MainActivity --es aze_test_device phone --ez aze_test_portrait true --ez aze_test_pin false --ez aze_test_settings true --es aze_test_ticker "http://10.0.2.2:8090" --ei aze_test_ticker_mode 1 >/dev/null; sleep 8
# (im Test-Build sind alle Abschnitte schon aufgeklappt)
if open_pane "Fußball" && sleep 1 && tap "VERZUG+ alle"; then
  tap "VERZUG- alle"; sleep 1; shot "test41-verzoegerung"
  nv=$(count "TICKER_VERZUG 1 5")
  tap "VERZUG+ Bundesliga" && sleep 1
  [ "$(count "TICKER_VERZUG 1 5")" -gt "$nv" ] || fail "Liveticker: Verzögerung für die Bundesliga lässt sich nicht erhöhen"
  shot "test41-verzoegerung-5s"
else fail "Liveticker: „Verzögerung“ in den Einstellungen nicht erreichbar"; fi
adb shell am start -S -n $PKG/.MainActivity --ei aze_test_ticker_mode 0 --es aze_test_ticker "http://10.0.2.2:8090" >/dev/null; sleep 3
adb shell wm size reset; adb shell wm density reset
alive || fail "Test 41: App nicht mehr da"
hang_check "Liveticker aberkannt" "$T41"

log "== Test 42: immer an derselben Stelle – Einstellungen (◀, Zurück, Senderliste bearbeiten) und Senderliste (Aziz 23.12.)"
T42=$(date +%H:%M:%S)
lastf42() { qa | grep -o 'FOCUS .*' | tail -1; }
s42=$(count "SET_PANE")
adb shell am start -S -n $PKG/.MainActivity --es aze_test_device tv --ez aze_test_expert false --ez aze_test_pin false --ez aze_test_settings true >/dev/null
wait_for "SET_PANE" $((s42+1)) 20 >/dev/null; sleep 4
if focus_to "SET Listen bearbeiten" KEYCODE_DPAD_DOWN 16; then
  sleep 0.6; adb shell input keyevent KEYCODE_DPAD_RIGHT; sleep 1
  if focus_to "Senderliste bearbeiten öffnen" KEYCODE_DPAD_DOWN 12; then
    # ◀ aus der Mitte der Seite: auf den gewählten Bereich, ▶ wieder auf denselben Knopf
    adb shell input keyevent KEYCODE_DPAD_LEFT; sleep 1.2
    [ "$(lastf42)" = "FOCUS SET Listen bearbeiten" ] || fail "Einstellungen: ◀ landet nicht auf dem gewählten Bereich ($(lastf42))"
    adb shell input keyevent KEYCODE_DPAD_RIGHT; sleep 1.2
    [ "$(lastf42)" = "FOCUS Senderliste bearbeiten öffnen" ] || fail "Einstellungen: ▶ landet nicht wieder auf demselben Knopf ($(lastf42))"
    no=$(count "SORT_OPEN"); nc=$(count "SORT_CLOSE")
    adb shell input keyevent KEYCODE_DPAD_CENTER; sleep 3
    [ "$(count "SORT_OPEN")" -gt "$no" ] || fail "Einstellungen: Senderliste bearbeiten öffnet nicht"
    adb shell input keyevent KEYCODE_DPAD_DOWN; sleep 1; adb shell input keyevent KEYCODE_DPAD_LEFT; sleep 1
    qa | grep -o 'FOCUS .*' | tail -1 | grep -q "^FOCUS SET " && fail "Senderliste bearbeiten: ◀ springt in die Einstellungen dahinter ($(lastf42))"
    adb shell input keyevent KEYCODE_BACK; sleep 2
    [ "$(count "SORT_CLOSE")" -gt "$nc" ] || fail "Einstellungen: Zurück schließt „Senderliste bearbeiten“ nicht"
    [ "$(lastf42)" = "FOCUS Senderliste bearbeiten öffnen" ] || fail "Einstellungen: nach „Senderliste bearbeiten“ nicht wieder auf dem Knopf ($(lastf42))"
    shot "test42-zurueck"
    nz=$(count "SET_CLOSE"); adb shell input keyevent KEYCODE_BACK; sleep 1.5
    [ "$(lastf42)" = "FOCUS SET Listen bearbeiten" ] || fail "Einstellungen: Zurück geht nicht auf den gewählten Bereich ($(lastf42))"
    [ "$(count "SET_CLOSE")" -eq "$nz" ] || fail "Einstellungen: ein Zurück schließt schon alles"
    set_close || fail "Einstellungen: Zurück auf dem Bereich schließt nicht"
  else fail "Einstellungen: „Senderliste bearbeiten öffnen“ nicht erreichbar ($(lastf42))"; fi
else fail "Einstellungen: Bereich „Listen bearbeiten“ nicht erreichbar ($(lastf42))"; fi
# Senderliste: ◀ zu den Gruppen und mit ▶ wieder hinein = derselbe Sender
adb shell am start -S -n $PKG/.MainActivity --es aze_test_device tv --es aze_test_playlist "http://10.0.2.2:8090/list.m3u" >/dev/null; sleep 9
adb shell input keyevent KEYCODE_BACK; sleep 2
adb shell input keyevent KEYCODE_DPAD_DOWN; sleep 0.8; adb shell input keyevent KEYCODE_DPAD_DOWN; sleep 1
i1=$(qa | grep -o 'LIST_ITEM_FOCUS .*' | tail -1); n1=$(count "LIST_ITEM_FOCUS")
adb shell input keyevent KEYCODE_DPAD_LEFT; sleep 1.5; adb shell input keyevent KEYCODE_DPAD_RIGHT; sleep 2
[ "$(count "LIST_ITEM_FOCUS")" -gt "$n1" ] && [ "$(qa | grep -o 'LIST_ITEM_FOCUS .*' | tail -1)" = "$i1" ] || fail "Senderliste: nach Gruppen und zurück nicht wieder auf demselben Sender (vorher „$i1“, jetzt „$(qa | grep -o 'LIST_ITEM_FOCUS .*' | tail -1)“)"
alive || fail "Test 42: App nicht mehr da"
hang_check "Dieselbe Stelle" "$T42"

log "== Test 43: Sender hält in Einstellungen und Entdecken an und läuft danach weiter (Aziz 24.12.)"
T43=$(date +%H:%M:%S)
f=$(count "FIRST_FRAME")
adb shell am start -S -n $PKG/.MainActivity --es aze_test_device tv --ez aze_test_pin false --es aze_test_play_url "http://10.0.2.2:8090/ok.ts" >/dev/null
# $1 = Name: Sender muss stehen (keine Messzeilen), $2 = Zahl der LIVE_PAUSE vorher
steht43() {
  wait_for "LIVE_PAUSE" $(($2+1)) 10 >/dev/null || fail "$1: Sender wird nicht angehalten"
  sleep 2; local t0 t1; t0=$(ticks | wc -l); sleep 5; t1=$(ticks | wc -l)
  [ "$t1" -eq "$t0" ] || fail "$1: Sender läuft im Hintergrund weiter ($((t1-t0)) Messzeilen in 5 s)"
}
laeuft43() {
  wait_for "LIVE_WEITER" $(($2+1)) 10 >/dev/null || fail "$1: Sender startet nach dem Schließen nicht"
  local i; for i in $(seq 1 15); do sleep 1; ticks | tail -1 | grep -qE "st=3 .*img=[1-9].*first=true" && return 0; done
  fail "$1: nach dem Schließen kein laufendes Bild ($(ticks | tail -1 | grep -o 'TICK.*'))"
}
if wait_for "FIRST_FRAME" $((f+1)) 60 >/dev/null; then
  sleep 4
  p=$(count "LIVE_PAUSE"); w=$(count "LIVE_WEITER"); s=$(count "SET_PANE")
  adb shell input keyevent KEYCODE_PROG_BLUE
  wait_for "SET_PANE" $((s+1)) 15 >/dev/null || fail "Test 43: Einstellungen gehen nicht auf"
  steht43 "Einstellungen" "$p"
  set_close || fail "Test 43: Einstellungen gehen nicht zu"
  laeuft43 "Einstellungen" "$w"; shot "test43-nach-einstellungen"
  p=$(count "LIVE_PAUSE"); w=$(count "LIVE_WEITER"); nd=$(count "DISCOVERY auf"); nz=$(count "DISCOVERY zu")
  adb shell input keyevent KEYCODE_PROG_GREEN; sleep 2
  focus_to "QM Ton" KEYCODE_DPAD_UP 2 >/dev/null
  if focus_to "QM Entdecken" KEYCODE_DPAD_DOWN 3 || focus_to "QM Entdecken" KEYCODE_DPAD_RIGHT 6; then
    adb shell input keyevent KEYCODE_DPAD_CENTER
    wait_for "DISCOVERY auf" $((nd+1)) 10 >/dev/null || fail "Test 43: Entdecken geht nicht auf"
    steht43 "Entdecken" "$p"
    for i in 1 2 3; do adb shell input keyevent KEYCODE_BACK; sleep 2; [ "$(count "DISCOVERY zu")" -gt "$nz" ] && break; done
    laeuft43 "Entdecken" "$w"
  else fail "Test 43: „Entdecken“ im Schnellmenü nicht erreichbar ($(qa | grep -o 'FOCUS .*' | tail -1))"; fi
else fail "Test 43: Test-Sender startet nicht"; fi
alive || fail "Test 43: App nicht mehr da"
hang_check "Sender anhalten" "$T43"

log "== Test 44: Handy klein (hoch und quer) und Tablet hochkant – jede Seite auf, Knöpfe da, mit ✕ wieder zu (Aziz 24.12.)"
T44=$(date +%H:%M:%S)
# $1 = Name, $2 = Größe, $3 = Gerät
zu44() { # Seite mit dem ✕ schließen; $2 = Seite
  local n; n=$(count "GONE Schließen"); tap "Schließen" && sleep 1
  [ "$(count "GONE Schließen")" -gt "$n" ] || { fail "$1: „$2“ lässt sich nicht mit ✕ schließen"; adb shell input keyevent KEYCODE_BACK; sleep 1; }
}
menue44() { bar; tap "⋯ Menü" || { fail "$1: „Menü“ nicht antippbar"; return 1; }; sleep 1.5; }
rundgang44() {
  local n="$1" f b s xy
  adb shell wm size "$2"; adb shell wm density 160; sleep 2
  f=$(count "FIRST_FRAME")
  adb shell am start -S -n $PKG/.MainActivity --es aze_test_device "$3" --ez aze_test_portrait $4 --ez aze_test_pin false --es aze_test_play_url "http://10.0.2.2:8090/ok.ts" >/dev/null
  wait_for "FIRST_FRAME" $((f+1)) 60 >/dev/null || { fail "$n: Sender startet nicht"; return; }
  sleep 3; log "$n: Bildschirm $(scr)"
  case "$n" in *quer*) is_landscape || fail "$n: Bildschirm ist nicht quer";; esac
  b=$(count "INFO_BAR an"); f=$(scr); adb shell input swipe $(( ${f%x*} * 3 / 4 )) $(( ${f#*x} / 2 )) $(( ${f%x*} / 4 )) $(( ${f#*x} / 2 )) 250; sleep 1; shot "test44-$n-infoleiste"
  [ "$(count "INFO_BAR an")" -gt "$b" ] || fail "$n: nach links wischen zeigt die Infoleiste nicht"
  sleep 9
  bar; shot "test44-$n-knopfleiste"
  for b in "☰ Sender" "⋯ Menü" "⚙ Einstellungen" "✕ Beenden" "▲" "▼"; do pos_visible "$b" || fail "$n: Knopf „$b“ nicht zu sehen"; done
  if open_list; then sleep 1; shot "test44-$n-senderliste"
    adb shell input swipe 60 $(( $(scr | cut -dx -f2) * 3 / 4 )) $(( $(scr | cut -dx -f1) * 2 / 3 )) $(( $(scr | cut -dx -f2) * 3 / 4 )) 300; sleep 1.5; shot "test44-$n-gruppen"
    if tap "☰ Menü"; then sleep 1; shot "test44-$n-seitenmenue"; else fail "$n: ☰ über den Gruppen nicht antippbar"; fi
    adb shell input keyevent KEYCODE_BACK; sleep 1
  else fail "$n: Senderliste geht nicht auf"; fi
  if open_list; then b=$(count "LIST_CLOSED"); W44=$(scr)
    if [ "${W44#*x}" -gt "${W44%x*}" ]; then tap "Schließen"; else adb shell input tap $(( ${W44%x*} - 15 )) $(( ${W44#*x} / 2 )); fi; sleep 1
    [ "$(count "LIST_CLOSED")" -gt "$b" ] || fail "$n: Senderliste schließt nicht"
  fi
  if menue44 "$n"; then shot "test44-$n-schnellmenue"
    for b in "QM Ton" "QM Fußball heute" "QM Mehr"; do pos_visible "$b" || fail "$n: Schnellmenü – „$b“ nicht zu sehen"; done
    tap "QM Mehr" && { sleep 1; shot "test44-$n-mehr"; tap "QM Mehr"; sleep 1; }
    zu44 "$n" "Schnellmenü"
  fi
  if menue44 "$n" && tap "QM Sender suchen"; then sleep 2; shot "test44-$n-suche-tastatur"; adb shell input text "test"; sleep 1.5
    # 25.12.: Android schob mit offener Tastatur manchmal das ganze Fenster nach oben (Suchfeld weg)
    f=$(pos_xy "Schließen"); f=${f#* }; [ "${f:-0}" -gt 0 ] || fail "$n: Sendersuche mit Tastatur nach oben aus dem Bild geschoben (Höhe $f)"
    # Zurück nur, solange die Tastatur offen ist – sonst schließt es schon die Suche
    adb shell dumpsys input_method | grep -q "mInputShown=true" && { adb shell input keyevent KEYCODE_BACK; sleep 1.5; }
    shot "test44-$n-suche"; zu44 "$n" "Sender suchen"; fi
  # an spielfreien Tagen (Weihnachten) gibt es keine Zeile „F 0“ – alte Meldungen aus früheren Tests zählen nicht
  bar; nf0=$(count "POS F 0|"); if tap "⚽ Heute"; then sleep 7; shot "test44-$n-fussball"
    if [ "$(count "POS F 0|")" -gt "$nf0" ]; then
      # ✕ der Seite merken: hat das erste Spiel keine Sender (29.12.), geht statt des TV-Plans das Fenster „Übersicht“ auf –
      # dessen ✕ heißt genauso, danach wäre die zuletzt gemeldete Stelle die falsche
      xy=$(pos_xy "Schließen"); s=$(count "POS Schließen|")
      tap "F 0"; sleep 3; shot "test44-$n-tvplan"
      if [ "$(count "POS Schließen|")" -gt "$s" ]; then tap "Schließen"; else tap "Zurück" || adb shell input keyevent KEYCODE_BACK; fi; sleep 1.5
      b=$(count "GONE Schließen"); adb shell input tap $xy; sleep 1.5
      [ "$(count "GONE Schließen")" -gt "$b" ] || { fail "$n: „Fußball heute“ lässt sich nicht mit ✕ schließen"; adb shell input keyevent KEYCODE_BACK; sleep 1; }
    else zu44 "$n" "Fußball heute"; fi
  else fail "$n: „Heute“ nicht antippbar"; fi
  if menue44 "$n" && tap "QM Entdecken"; then sleep 2; adb shell input keyevent KEYCODE_BACK; sleep 1; qa | grep -E "DISCOVERY (auf|zu)" | tail -1 | grep -q "auf" && { shot "test44-$n-entdecken"; zu44 "$n" "Entdecken"; }; fi
  bar; if tap "⚙ Einstellungen"; then sleep 2; shot "test44-$n-einstellungen"
    open_pane "Playlists" && { sleep 1; shot "test44-$n-playlists"; }
    pos_visible "‹ Bereiche" && tap "‹ Bereiche"
    if open_pane "Listen bearbeiten"; then tap "TAB Live-TV"; sleep 1
      if tap "Senderliste bearbeiten öffnen"; then sleep 2; shot "test44-$n-bearbeiten"; tap "›" && { sleep 1; shot "test44-$n-bearbeiten-sender"; }
        pos_visible "Fertig" || fail "$n: „Fertig“ nicht zu sehen"
        tap "Fertig" || fail "$n: Senderliste bearbeiten – „Fertig“ nicht antippbar"; fi; fi
  else fail "$n: „Einstellungen“ nicht antippbar"; fi
  adb shell am start -S -n $PKG/.MainActivity --es aze_test_device "$3" --ez aze_test_portrait $4 --es aze_test_xtream "http://10.0.2.2:8090" --ez aze_test_vod true >/dev/null
  sleep 9; shot "test44-$n-filme"
  for b in "📺 Live-TV" "Filme" "Serien" "🔍 Filme suchen" "Entdecken" "⚙ Einstellungen"; do pos_visible "$b" || log "$n: Filme – „$b“ nicht zu sehen"; done
  local kxy; kxy=$(qa | grep -F "POS K DE | Filme Action|" | tail -1 | awk -F'|' '{print $(NF-3), $(NF-2)}')
  # nur die letzte Meldung zählt (frühere Tests hatten auch schon Cover offen)
  { [ "$n" != "klein-hoch" ] && qhas "POS V 1|"; } || { [ -n "$kxy" ] && adb shell input tap $kxy; sleep 4; }
  shot "test44-$n-cover"
  if tap "V 1"; then sleep 4; shot "test44-$n-film"
    if tap "Abspielen" || tap "Von vorn"; then sleep 7; adb shell input tap $(( $(scr | cut -dx -f1) / 2 )) $(( $(scr | cut -dx -f2) / 3 )); sleep 1; shot "test44-$n-player"; else fail "$n: „Abspielen“ nicht antippbar"; fi
  else fail "$n: Cover nicht antippbar"; fi
  alive || fail "$n: App nicht mehr da"
}
rundgang44 "klein-hoch" 360x640 phone true
rundgang44 "klein-quer" 360x640 phone false
rundgang44 "tablet-hoch" 800x1280 tablet true
note "Zu kleine Tippflächen" "$(qa | grep -o 'KLEIN .*' | sort | uniq -c | sort -rn | head -40)"
adb shell am start -S -n $PKG/.MainActivity >/dev/null; sleep 3
adb shell wm size reset; adb shell wm density reset
hang_check "Handy und Tablet" "$T44"

log "== Test 45: Bedienung schnell – Filme-Übersicht und Film-Details (Aziz 27.12.: „Hauptaugenmerk … schnell zu steuern“)"
T45=$(date +%H:%M:%S)
v=$(count "VOD_CAT "); b45=$(count "BEDIENUNG")
adb shell am start -S -n $PKG/.MainActivity --es aze_test_device tv --es aze_test_xtream "http://10.0.2.2:8090" --ez aze_test_vod true >/dev/null
wait_for "VOD_CAT " $((v+1)) 60 >/dev/null || fail "Test 45: Filme gehen nicht auf"
sleep 6
for i in 1 2 3 4; do adb shell input keyevent KEYCODE_DPAD_DOWN; sleep 0.6; done
for i in 1 2 3; do
  adb shell input keyevent KEYCODE_DPAD_RIGHT; sleep 1.5
  qa | grep -o "FOCUS .*" | tail -1 | grep -q "^FOCUS V " && break
  adb shell input keyevent KEYCODE_DPAD_LEFT; sleep 0.8; adb shell input keyevent KEYCODE_DPAD_DOWN; sleep 1
done
qa | grep -o "FOCUS .*" | tail -1 | grep -q "^FOCUS V " || fail "Test 45: Markierung kommt nicht in die Cover"
for i in $(seq 1 14); do adb shell input keyevent KEYCODE_DPAD_DOWN; sleep 0.2; done
for i in $(seq 1 12); do adb shell input keyevent KEYCODE_DPAD_UP; sleep 0.2; done
adb shell input keyevent KEYCODE_DPAD_DOWN; sleep 1
adb shell input keyevent KEYCODE_DPAD_CENTER; sleep 3; shot "test45-details"
# in den Details: Knöpfe hin und her, dann zurück
for i in 1 2 3 4 5; do adb shell input keyevent KEYCODE_DPAD_RIGHT; sleep 0.3; done
for i in 1 2 3; do adb shell input keyevent KEYCODE_DPAD_LEFT; sleep 0.3; done
adb shell input keyevent KEYCODE_BACK; sleep 3; shot "test45-uebersicht"
# Startbild „Version 2.0 Final“ (Aziz 29.12.) – steht nur kurz, deshalb mehrere Fotos
adb shell am start -S -n $PKG/.MainActivity --es aze_test_device tv >/dev/null; for i in 1 2 3 4 5 6 7; do shot "test45-startbild-$i"; done; sleep 4
wait_for "STARTBILD" 1 20 || fail "Startbild geht nicht weg"
# dasselbe mit „Erst die Auswahl“ (so ist es bei Aziz; dort fehlte das Startbild bis 1.1.544)
sb=$(count "STARTBILD_ZEIGT")
adb shell am start -S -n $PKG/.MainActivity --es aze_test_device tv --ei aze_test_start_screen 1 >/dev/null; for i in 1 2 3 4 5 6 7 8; do shot "test45-startbild-auswahl-$i"; done; sleep 4
[ "$(count "STARTBILD_ZEIGT")" -gt "$sb" ] || fail "Startbild fehlt beim Start mit der Auswahl"
[ "$(qa | grep -o 'FOCUS .*' | tail -1)" = "FOCUS START Live-TV" ] || fail "Startauswahl nach dem Startbild: Markierung fehlt ($(qa | grep -o 'FOCUS .*' | tail -1))"
adb shell am start -S -n $PKG/.MainActivity --es aze_test_device tv --ei aze_test_start_screen 0 >/dev/null; sleep 5
# Fernsehen: Senderliste blättern und umschalten (Aziz 27.12.: „und Hauptsache Live-TV“)
f=$(count "FIRST_FRAME")
adb shell am start -S -n $PKG/.MainActivity --es aze_test_device tv --ez aze_test_pin false --es aze_test_play_url "http://10.0.2.2:8090/ok.ts" >/dev/null
if wait_for "FIRST_FRAME" $((f+1)) 60 >/dev/null; then
  sleep 4; adb shell input keyevent KEYCODE_DPAD_LEFT; sleep 2
  for i in $(seq 1 12); do adb shell input keyevent KEYCODE_DPAD_DOWN; sleep 0.2; done
  for i in $(seq 1 10); do adb shell input keyevent KEYCODE_DPAD_UP; sleep 0.2; done
  shot "test45-senderliste"; adb shell input keyevent KEYCODE_DPAD_RIGHT; sleep 2
  s=$(count "SET_PANE"); adb shell input keyevent KEYCODE_PROG_BLUE; wait_for "SET_PANE" $((s+1)) 15 >/dev/null; sleep 1
  set_close || true
  [ "$(count "BEDIENUNG Fernsehen")" -ge 1 ] || fail "Test 45: Fernsehen nicht gemessen"
else fail "Test 45: Test-Sender startet nicht"; fi
note "Bedienung" "$(qa | grep -o 'BEDIENUNG .*' | tail -n +$((b45+1)))"
[ "$(count "BEDIENUNG Filme-Übersicht")" -ge 1 ] || fail "Test 45: Übersicht nicht gemessen"
[ "$(count "BEDIENUNG Film-Details")" -ge 1 ] || fail "Test 45: Details nicht gemessen"
# Der Emulator zeichnet ohne Grafikchip – Grenze deshalb großzügig; sie soll echte Ausrutscher finden
qa | grep -oE 'BEDIENUNG (Film|Fernsehen).*' | tail -n 5 | while read -r l; do m=$(echo "$l" | grep -o 'Mitte [0-9]*' | cut -d' ' -f2); [ "${m:-0}" -le 600 ] || echo "$l"; done > /tmp/zaeh45
[ -s /tmp/zaeh45 ] && fail "Bedienung zäh: $(head -1 /tmp/zaeh45)"
alive || fail "Test 45: App nicht mehr da"
hang_check "Bedienung" "$T45"

log "== Test 46: Favorit setzen bleibt in der eigenen Liste; Entdecken: neue Suche beginnt oben, laufende Sendung geht zum Sender (Aziz 02.01.)"
T46=$(date +%H:%M:%S)
adb shell wm size 540x960; adb shell wm density 160; sleep 2
n=$(count "FIRST_FRAME")
adb shell am start -S -n $PKG/.MainActivity --es aze_test_device tv --es aze_test_playlist "http://10.0.2.2:8090/list.m3u" >/dev/null
wait_for "FIRST_FRAME" $((n+1)) 40 >/dev/null; sleep 4
letzte46() { qa | grep -o "LIST_OPEN .* start=" | tail -1 | sed 's/LIST_OPEN //; s/ start=//'; }
adb shell input keyevent KEYCODE_DPAD_LEFT; sleep 2; adb shell input keyevent KEYCODE_DPAD_LEFT; sleep 2
focus_to "G Favoriten" KEYCODE_DPAD_UP 60 >/dev/null
if focus_to "G QA" KEYCODE_DPAD_DOWN 30; then
  adb shell input keyevent KEYCODE_DPAD_RIGHT; sleep 2
  ok46=0
  for i in 1 2 3 4 5; do
    nm=$(count "SENDER_MENUE"); adb shell input keyevent --longpress KEYCODE_DPAD_CENTER; sleep 2
    [ "$(count "SENDER_MENUE")" -gt "$nm" ] || break
    [ "$(qa | grep -o 'FOCUS .*' | tail -1)" = "FOCUS A Zu Favoriten hinzufügen" ] && ok46=1
    adb shell input keyevent KEYCODE_BACK; sleep 1.5
    [ "$ok46" = 1 ] && break
    adb shell input keyevent KEYCODE_DPAD_DOWN; sleep 1
  done
  if [ "$ok46" = 1 ]; then
    # diesen Sender schauen, dann zum Favoriten machen, Liste zu und wieder auf: immer noch dieselbe Gruppe
    adb shell input keyevent KEYCODE_DPAD_CENTER; sleep 5
    adb shell input keyevent KEYCODE_DPAD_LEFT; sleep 2; vor=$(letzte46)
    adb shell input keyevent --longpress KEYCODE_DPAD_CENTER; sleep 2; fa=$(count "FAVORIT an")
    adb shell input keyevent KEYCODE_DPAD_CENTER; sleep 3
    [ "$(count "FAVORIT an")" -gt "$fa" ] || fail "Test 46: Favorit wurde nicht gesetzt"
    adb shell input keyevent KEYCODE_DPAD_RIGHT; sleep 2
    lo=$(count "LIST_OPEN"); adb shell input keyevent KEYCODE_DPAD_LEFT; sleep 2; nach=$(letzte46)
    shot "test46-nach-favorit"
    note "Favorit setzen" "Liste vorher „$vor“, nachher „$nach“"
    [ "$(count "LIST_OPEN")" -gt "$lo" ] || fail "Test 46: Senderliste ging nicht wieder auf"
    [ "$vor" = "$nach" ] || fail "Favorit setzen: danach in „$nach“ statt in „$vor“"
    adb shell input keyevent --longpress KEYCODE_DPAD_CENTER; sleep 2
    [ "$(qa | grep -o 'FOCUS .*' | tail -1)" = "FOCUS A Aus Favoriten entfernen" ] && { adb shell input keyevent KEYCODE_DPAD_CENTER; sleep 2; } || adb shell input keyevent KEYCODE_BACK
  else note "Test 46" "kein Sender ohne Favorit in „QA“ gefunden – Favoriten-Teil nicht geprüft"; fi
else fail "Test 46: Gruppe QA nicht erreichbar ($(qa | grep -o 'FOCUS .*' | tail -1))"; fi
# Entdecken aus Filme & Serien; erst die Programmzeitschrift laden lassen
adb shell am start -S -n $PKG/.MainActivity --es aze_test_device tv --es aze_test_playlist "http://10.0.2.2:8090/epg.m3u" --es aze_test_xtream "http://10.0.2.2:8090" >/dev/null; sleep 16
c=$(count "VOD_CAT")
adb shell am start -S -n $PKG/.MainActivity --es aze_test_device tv --ez aze_test_vod true >/dev/null
wait_for "VOD_CAT" $((c+1)) 60 >/dev/null; sleep 4
if focus_to "VOD_ENTDECKEN" KEYCODE_DPAD_UP 14; then
  ni=$(count "DISCOVERY_INDEX"); adb shell input keyevent KEYCODE_DPAD_CENTER; sleep 3
  wait_for "DISCOVERY_INDEX" $((ni+1)) 40 >/dev/null
  na=$(count "DISCOVERY_ANFANG"); adb shell input text "Abenteuer"; wait_for "DISCOVERY_ANFANG" $((na+1)) 15 >/dev/null; sleep 1
  adb shell input keyevent KEYCODE_ENTER; sleep 2
  for i in 1 2 3 4; do adb shell input keyevent KEYCODE_DPAD_RIGHT; sleep 0.5; done
  adb shell input keyevent KEYCODE_DPAD_DOWN; sleep 1; for i in 1 2 3; do adb shell input keyevent KEYCODE_DPAD_RIGHT; sleep 0.5; done
  shot "test46-gescrollt"; weit=$(qa | grep -o 'DISCOVERY_FOKUS .*' | tail -1)
  nf=$(count "DISCOVERY_FELD fokus")
  for i in 1 2 3 4 5; do adb shell input keyevent KEYCODE_DPAD_UP; sleep 1; [ "$(count "DISCOVERY_FELD fokus")" -gt "$nf" ] && break; done
  [ "$(count "DISCOVERY_FELD fokus")" -gt "$nf" ] || fail "Test 46: ▲ führt nicht ins Suchfeld"
  adb shell input keyevent KEYCODE_MOVE_END; for i in $(seq 1 9); do adb shell input keyevent KEYCODE_DEL; done
  na=$(count "DISCOVERY_ANFANG"); adb shell input text "Testfilm"
  wait_for "DISCOVERY_ANFANG" $((na+1)) 15 >/dev/null || fail "Entdecken: neue Suche beginnt nicht oben"
  sleep 1; shot "test46-neue-suche"
  nk=$(count "DISCOVERY_FOKUS"); adb shell input keyevent KEYCODE_ENTER; sleep 2.5
  jetzt=$(qa | grep -o 'DISCOVERY_FOKUS .*' | tail -1)
  note "Entdecken neue Suche" "gescrollt bis „$weit“, neue Suche: „$jetzt“ · $(qa | grep -o 'DISCOVERY_SUCHE.*' | tail -1)"
  [ "$(count "DISCOVERY_FOKUS")" -gt "$nk" ] && [ "$jetzt" = "DISCOVERY_FOKUS 0 0" ] || fail "Entdecken: neue Suche steht nicht am Anfang der Liste ($jetzt)"
  ff=$(count "FIRST_FRAME"); nv=$(count "VOD_CAT"); adb shell input keyevent KEYCODE_DPAD_CENTER; sleep 3
  if qa | grep -o 'DISCOVERY_OEFFNET .*' | tail -1 | grep -q '^DISCOVERY_OEFFNET 0 '; then
    wait_for "FIRST_FRAME" $((ff+1)) 25 >/dev/null || fail "Entdecken (aus Filme): laufende Sendung startet den Sender nicht"
    sleep 2; shot "test46-sender"
    [ "$(count "VOD_CAT")" -eq "$nv" ] || fail "Entdecken (aus Filme): nach der Sendung wieder in den Filmen"
  else fail "Test 46: erster Treffer ist keine laufende Sendung ($(qa | grep -o 'DISCOVERY_OEFFNET .*' | tail -1))"; fi
else fail "Test 46: Entdecken in Filme & Serien nicht erreichbar ($(qa | grep -o 'FOCUS .*' | tail -1))"; fi
adb shell wm size reset; adb shell wm density reset
alive || fail "Test 46: App nicht mehr da"
hang_check "Favorit/Entdecken" "$T46"

log "== Absturz-Prüfung"
alive || fail "App ist am Ende nicht mehr da"
if adb logcat -d -b crash | grep -q "$PKG"; then
  fail "Absturz im Protokoll gefunden"
  log "Absturz-Protokoll:"; adb logcat -d -b crash | grep -v "^---" | head -60
fi

adb logcat -d > "$OUT/logcat.txt"
qa > "$OUT/azeqa.txt"; ticks > "$OUT/ticks.txt"
log "Protokoll (AzeQA):"; cat "$OUT/azeqa.txt"
note "AzeQA-Protokoll" "$(cat "$OUT/azeqa.txt")"
note "App-Fehler im Protokoll" "$(grep -E 'AndroidRuntime|FATAL|de\.aze|ExoPlayerImpl|MediaCodec.*(rror|xception)' "$OUT/logcat.txt" | grep -v 'AzeQA' | tail -60)"
if [ $FAILS -gt 0 ]; then log "ERGEBNIS: $FAILS Fehler:$FAILLIST"; echo "::notice title=Fehlerliste::$FAILLIST"; exit 1; fi
log "ERGEBNIS: alle Tests bestanden"
echo "::notice title=Emulator-Test::Alle Tests bestanden"
