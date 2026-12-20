#!/usr/bin/env bash
# Kurztest (Aziz 20.12.): erst nur die betroffenen Tests (~10 min), der große Lauf startet nur, wenn sie bestehen.
# $1 = Tests, z. B. "31 38" (leer = kein Kurztest), $2 = APK, $3 = Ausgabe
set -uo pipefail
[ -z "${1// /}" ] && { echo "Kein Kurztest gewünscht"; exit 0; }
python3 .github/qa/quick.py "$1" > /tmp/kurztest.sh || { echo "::error title=Kurztest::Tests nicht gefunden: $1"; exit 1; }
echo "::notice title=Kurztest::Tests $1 zuerst"
bash /tmp/kurztest.sh "$2" "$3"
r=$?
[ $r -eq 0 ] && echo "::notice title=Kurztest::bestanden – jetzt der große Lauf" || echo "::error title=Kurztest::nicht bestanden – großer Lauf entfällt"
exit $r
