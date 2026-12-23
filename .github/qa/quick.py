#!/usr/bin/env python3
"""Kurztest (Aziz 20.12.): aus run_emulator_test.sh nur die genannten Tests herausziehen.

Aufruf: quick.py "31 38" > kurz.sh ; bash kurz.sh <apk> <ausgabe>

- Vorspann (Installation, Hilfsfunktionen) und Schluss (Absturz-Prüfung) bleiben.
- Gewünschte Tests kommen ganz hinein, davor startet die App jeweils frisch (fresh_app).
- Von allen anderen Tests bleiben nur die Hilfsfunktionen und Variablen stehen, die spätere Tests brauchen.
- „10“ wählt auch 10b, 10c … ; Test 0 wird durch eine kurze Einrichtung ersetzt.
"""
import re
import sys

SCRIPT = ".github/qa/run_emulator_test.sh"
want = {w.strip() for w in re.split(r"[ ,;]+", sys.argv[1] if len(sys.argv) > 1 else "") if w.strip()}
# Tests, die auf einem früheren aufbauen (z. B. Test 13 tippt Film-Cover an, die erst Test 10 lädt)
DEPS = {"13": ["10"], "29": ["26"]}
for w in list(want):
    want.update(DEPS.get(w.rstrip("abcdefghijklmnopqrstuvwxyz"), []))
lines = open(SCRIPT, encoding="utf-8").read().split("\n")

head_re = re.compile(r'^log "== Test (\w+)[: ]')
func_re = re.compile(r"^[A-Za-z_][A-Za-z0-9_]*\(\)\s*\{")
var_re = re.compile(r"^[A-Z_][A-Z0-9_]*=")

starts = [i for i, l in enumerate(lines) if head_re.match(l)]
tail = next(i for i, l in enumerate(lines) if l.startswith('log "== Absturz-Prüfung'))
pre = lines[: starts[0]]


LETTERS = "abcdefghijklmnopqrstuvwxyz"


def group(tid: str) -> str:
    return tid.rstrip(LETTERS)


# „10c“ baut auf Test 10 auf (Anbieter, Filme offen): Teiltests laufen immer mit ihrer ganzen Gruppe davor
want_groups = {group(w) for w in want}


def wanted(tid: str) -> bool:
    g = group(tid)
    if g not in want_groups:
        return False
    # ganze Gruppe gewünscht („10“) → alle; sonst die Gruppe bis einschließlich des gewünschten Teiltests
    if g in want:
        return True
    last = max((w for w in want if group(w) == g), key=lambda w: (len(w), w))
    return (len(tid), tid) <= (len(last), last)


def keep_defs(block):
    """nur Funktionen (Spalte 0) und GROSS-Variablen eines übersprungenen Tests"""
    out, i = [], 0
    while i < len(block):
        l = block[i]
        if func_re.match(l):
            if l.count("{") <= l.count("}"):
                out.append(l)
            else:
                while i < len(block):
                    out.append(block[i])
                    if block[i] == "}":
                        break
                    i += 1
        elif var_re.match(l) and not any(x in l for x in (";", "||", "&&", "adb", "tap ", "fail")):
            # nur reine Zuweisungen – nie Zeilen, die nebenbei etwas tun (z. B. „N=…; tap …“)
            out.append(l)
        i += 1
    return out


out = list(pre)
out += [
    'log "== Kurztest: nur Tests ' + " ".join(sorted(want)) + '"',
    # Hänger-Prüfung vergleicht mit dem Zappen aus Test 1 (Emulator ruckelt selbst) – im Kurztest fehlt Test 1,
    # darum ein üblicher Emulator-Wert statt 0 (sonst zählt schon ein Grafik-Ruckler des Emulators als Hänger)
    'BASE_GAP=${BASE_GAP:-1.2}',
    "# Einrichtung statt Test 0: frisch, Test-Playlist, dann normal starten",
    "adb shell pm clear $PKG >/dev/null 2>&1 || true",
    'adb shell am start -W -n $PKG/.MainActivity --ez aze_test_fresh true --es aze_test_playlist "http://10.0.2.2:8090/list.m3u" >/dev/null',
    'wait_for "START_AUSWAHL zeigt" 1 60 >/dev/null || fail "Kurztest: Einrichtung – Startauswahl kommt nicht"',
]
found = []
for n, s in enumerate(starts):
    e = starts[n + 1] if n + 1 < len(starts) else tail
    block = lines[s:e]
    tid = head_re.match(lines[s]).group(1)
    if tid == "0":
        continue
    if wanted(tid):
        found.append(tid)
        # frisch nur am Anfang einer Gruppe – „10c“ macht dort weiter, wo „10“ aufgehört hat
        if tid == group(tid):
            out.append("fresh_app")
        out += block
    else:
        out += keep_defs(block)
missing = want - set(found) - {group(f) for f in found}
if missing:
    sys.stderr.write("Kurztest: diese Tests gibt es nicht: " + " ".join(sorted(missing)) + "\n")
    sys.exit(2)
out += lines[tail:]
print("\n".join(out))
