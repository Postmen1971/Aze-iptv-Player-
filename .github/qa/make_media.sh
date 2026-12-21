#!/usr/bin/env bash
# Test-Videos für den Emulator-Test (frei erzeugt, keine echten Sender)
set -euo pipefail
cd "$(dirname "$0")"
mkdir -p media
V="-c:v libx264 -preset veryfast -profile:v main -pix_fmt yuv420p -g 50 -b:v 600k -maxrate 700k -bufsize 1400k"
A="-c:a aac -b:a 96k -ar 48000"
# Normales Programm, 4 Minuten
ffmpeg -loglevel error -y -f lavfi -i "testsrc2=size=640x360:rate=25" -f lavfi -i "sine=frequency=440:sample_rate=48000" \
  -t 240 $V $A -f mpegts media/ok.ts
# Bild hört nach 15 s auf, Ton läuft weiter (stehendes Bild)
ffmpeg -loglevel error -y -f lavfi -i "testsrc2=size=640x360:rate=25:duration=15" -f lavfi -i "sine=frequency=660:sample_rate=48000:duration=150" \
  $V $A -f mpegts media/vstop.ts
# Zeitsprung: 15 s normal, danach springt die BILD-Zeit um 60 s nach vorn, der Ton läuft normal weiter
ffmpeg -loglevel error -y -f lavfi -i "testsrc2=size=640x360:rate=25" -f lavfi -i "sine=frequency=500:sample_rate=48000" \
  -t 15 $V $A -f mpegts media/jA.ts
ffmpeg -loglevel error -y -itsoffset 60 -f lavfi -i "testsrc2=size=640x360:rate=25" -f lavfi -i "sine=frequency=500:sample_rate=48000" \
  -t 120 -fps_mode passthrough $V $A -output_ts_offset 15 -f mpegts media/jB.ts
cat media/jA.ts media/jB.ts > media/jump.ts
rm -f media/jA.ts media/jB.ts
# Filme & Serien des Test-Anbieters: Film 6 Minuten (Weiterschauen braucht 1 min .. Ende − 3 min), Folge 20 Sekunden
V2="-c:v libx264 -preset veryfast -profile:v main -pix_fmt yuv420p -g 50 -b:v 250k -maxrate 300k -bufsize 600k"
ffmpeg -loglevel error -y -f lavfi -i "testsrc2=size=480x270:rate=25" -f lavfi -i "sine=frequency=550:sample_rate=48000" \
  -t 360 $V2 $A -f mpegts media/film.ts
ffmpeg -loglevel error -y -f lavfi -i "testsrc2=size=480x270:rate=25" -f lavfi -i "sine=frequency=770:sample_rate=48000" \
  -t 20 $V2 $A -f mpegts media/folge.ts
# Schaubild für Anleitung und README (Aziz 21.12.: eigenes Bild statt Testbalken) – selbst gemaltes Bild, 4 Minuten
ffmpeg -loglevel error -y -loop 1 -framerate 25 -i schau/hintergrund.jpg -f lavfi -i "anoisesrc=color=brown:amplitude=0.02:sample_rate=48000" \
  -t 240 -c:v libx264 -preset veryfast -tune stillimage -profile:v main -pix_fmt yuv420p -g 50 -b:v 900k -maxrate 1000k -bufsize 2000k $A -f mpegts media/schau.ts
# dasselbe als Film (6 Minuten wie film.ts, damit „Weiterschauen“ gleich funktioniert)
ffmpeg -loglevel error -y -loop 1 -framerate 25 -i schau/hintergrund.jpg -f lavfi -i "anoisesrc=color=brown:amplitude=0.02:sample_rate=48000" \
  -t 360 -c:v libx264 -preset veryfast -tune stillimage -profile:v main -pix_fmt yuv420p -g 50 -b:v 500k -maxrate 600k -bufsize 1200k $A -f mpegts media/schau_film.ts
# Film-Cover für den Test-Anbieter (ein Bild, 400×600 wie echte Poster)
ffmpeg -loglevel error -y -f lavfi -i "color=c=0x2a6fdb:s=400x600" -frames:v 1 media/poster.jpg
ls -la media
