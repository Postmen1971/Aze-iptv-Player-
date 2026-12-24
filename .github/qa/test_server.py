"""Test-Server für den Emulator-Test: liefert Test-Sender wie ein IPTV-Anbieter in Echtzeit.
  /list.m3u   Playlist
  /ok.ts      läuft normal
  /stall.ts   nach 15 s kommen keine Daten mehr, Verbindung bleibt offen (tote Verbindung)
  /vstop.ts   nach 15 s nur noch Ton, kein Bild
  /drop.ts    wie ein echter Anbieter 3× schneller als Echtzeit (großer Vorrat), nach 15 s trennt der Server
  /one.ts     „Anbieter mit nur 1 Verbindung“: 2× schneller, trennt alle 20 s; eine neue Verbindung wird abgelehnt (403),
              solange die alte läuft und noch 2 s danach (Anbieter gibt den Platz verzögert frei)
  /slow.ts    zäher Nachschub: erste Verbindung 12 s Echtzeit, danach nur noch 0,25-fach (Bild steht immer wieder);
              jede weitere Verbindung bekommt wie bei echten Anbietern erst einen Schwung (6 s lang 3-fach), dann Echtzeit
  /reject.ts  Anbieter sperrt den Sender: ab der ersten Anfrage 20 s lang HTTP 403, danach normal (Aziz 22.11.: RTL,
              PROSIEBEN MAXX je ~30 s)
"""
import os, re, sys, time, threading, json
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

MEDIA = os.path.join(os.path.dirname(os.path.abspath(__file__)), "media")
# fest im Projekt liegende Test-Dateien (ohne ffmpeg im Test-Lauf), z. B. der Dolby-Sender (AC3-Ton)
FIXED = os.path.join(os.path.dirname(os.path.abspath(__file__)), "fixed")
PORT = int(sys.argv[1]) if len(sys.argv) > 1 else 8090
DURATION = {"ok.ts": 240.0, "vstop.ts": 150.0, "jump.ts": 135.0, "dolby.ts": 120.0, "schau.ts": 240.0}
# Schaubild-Modus (Aziz 21.12.): für Anleitung, Erklär-Videos und README eigenes Bild statt Testbalken,
# eigene Cover und echt klingende (erfundene) Filmtitel. Start: SHOWCASE=1 python3 test_server.py 8090
SHOWCASE = os.environ.get("SHOWCASE") == "1"
SCHAU = os.path.join(os.path.dirname(os.path.abspath(__file__)), "schau")
SHOW_TITLES = ["Nordlicht", "Stadt der Lichter", "Der stille Wald", "Sternenfahrer", "Wüstenwind", "Wellenreiter", "Mondstraße",
               "Gipfelsturm", "Der letzte Hafen", "Neonnacht", "Tiefer Grund", "Kometenjagd", "Goldene Dünen", "Blaue Bucht",
               "Die lange Fahrt", "Eisgipfel"]
SHOW_SERIES = ["Küstenwache Nord", "Die Nachbarn", "Großstadtrevier Ost", "Sternenhafen", "Bergdoktorin", "Familie Sonnenschein",
               "Nachtschicht", "Abenteuer Ozean", "Die Inselklinik", "Spurensuche", "Wüstenfunk", "Kometenkinder", "Hafenlichter",
               "Blaue Stunde", "Fernweh", "Gipfelglück"]


def show_idx(i: int) -> int:
    """Film i → Cover/Titel; benachbarte Filme einer Kategorie (i, i+6, …) bekommen verschiedene Cover"""
    return (i // 6) % 16

PLAYLIST = """#EXTM3U
#EXTINF:-1 group-title="QA",Test 1 Normal
http://10.0.2.2:{p}/ok.ts
#EXTINF:-1 group-title="QA",Test 2 Haenger
http://10.0.2.2:{p}/stall.ts
#EXTINF:-1 group-title="QA",Test 3 Bild steht
http://10.0.2.2:{p}/vstop.ts
#EXTINF:-1 group-title="QA",Test 4 Abbruch
http://10.0.2.2:{p}/drop.ts
#EXTINF:-1 group-title="QA",Test 5 Zeitsprung
http://10.0.2.2:{p}/jump.ts
#EXTINF:-1 group-title="QA",Test 6 Limit
http://10.0.2.2:{p}/one.ts
#EXTINF:-1 group-title="QA",Test 7 Normal B
http://10.0.2.2:{p}/ok2.ts
#EXTINF:-1 group-title="QA",Test 8 Langsam
http://10.0.2.2:{p}/slow.ts
#EXTINF:-1 group-title="QA",Test 9 Gesperrt
http://10.0.2.2:{p}/reject.ts
""".format(p=PORT) + "".join(
    # 25 weitere Gruppen (je 1 Sender) – damit „Senderliste verwalten“ scrollen muss (Sortier-Test)
    '#EXTINF:-1 group-title="Gruppe {n:02d}",Extra {n:02d}\nhttp://10.0.2.2:{p}/ok2.ts?g={n}\n'.format(n=n, p=PORT) for n in range(1, 26)
) + "".join(
    # letzte Gruppe mit 35 Sendern – für den Sender-Sortier-Test (Liste muss scrollen)
    '#EXTINF:-1 group-title="Viele Sender",Viel {n:02d}\nhttp://10.0.2.2:{p}/ok2.ts?v={n}\n'.format(n=n, p=PORT) for n in range(1, 36)
)


def log(msg):
    print(time.strftime("%H:%M:%S"), msg, flush=True)


ONE_LOCK = threading.Lock()
ONE_BUSY = False
TICKER_VAR = False  # Test 41: Tor wird aberkannt, dann Halbzeit und Ende
TICKER_N = 0  # Liveticker: Abfragen seit /ticker-reset
ONE_FREE_AT = 0.0
SLOW_CONNS = [0]
REJECT_UNTIL = [0.0]


DEMO_GROUPS = [
    ("DE Deutsch", ["Das Erste HD", "ZDF HD", "RTL HD", "SAT.1 HD", "ProSieben HD", "VOX HD", "kabel eins HD", "RTL ZWEI HD", "Nitro HD", "3sat HD"]),
    ("DE Sport", ["Sky Sport Bundesliga 1 HD", "Sky Sport Bundesliga 2 HD", "Sky Sport Top Event HD", "Sky Sport Mix HD", "DAZN 1 HD", "DAZN 2 HD", "Sport1 HD", "Eurosport 1 HD", "sportdigital HD", "MagentaSport 1"]),
    ("TR Ulusal", ["TRT 1 HD", "ATV HD", "Show TV HD", "Kanal D HD", "Star TV HD", "TV8 HD", "NOW HD", "Beyaz TV HD"]),
    ("TR Spor", ["beIN SPORTS 1 HD", "beIN SPORTS 2 HD", "beIN SPORTS 3 HD", "S Sport HD", "S Sport 2 HD", "TRT Spor HD", "A Spor HD", "Tivibu Spor 1 HD"]),
    ("UK Sport", ["Sky Sports Main Event HD", "Sky Sports Premier League HD", "TNT Sports 1 HD", "TNT Sports 2 HD"]),
]
DEMO = "#EXTM3U\n" + "".join(
    '#EXTINF:-1 group-title="{g}",{n}\nhttp://10.0.2.2:{p}/ok2.ts?d={i}\n'.format(g=g, n=n, p=8090, i=abs(hash(n)) % 100000)
    for g, names in DEMO_GROUPS for n in names
)

# --- Fernhilfe: Briefkasten wie ntfy.sh (POST/PUT /ntfy/<name>, GET /ntfy/<name>/json als offener Strom) ---
NTFY = {}           # name -> [(id, json-text)]
NTFY_FILES = {}     # id -> bytes
NTFY_COND = threading.Condition()
NTFY_SEQ = [0]

def ntfy_publish(topic, body, filename):
    import json
    with NTFY_COND:
        NTFY_SEQ[0] += 1
        mid = "m%06d" % NTFY_SEQ[0]
        ev = {"id": mid, "time": int(time.time()), "event": "message", "topic": topic}
        if filename:
            NTFY_FILES[mid] = body
            ev["message"] = "You received a file: " + filename
            ev["attachment"] = {"name": filename, "url": "http://10.0.2.2:%d/ntfy/file/%s.txt" % (PORT, mid), "size": len(body)}
        else:
            ev["message"] = body.decode("utf-8")
        NTFY.setdefault(topic, []).append((mid, json.dumps(ev)))
        NTFY_COND.notify_all()
    log(f"ntfy {topic[:12]}… {len(body)} Bytes" + (" (Anhang)" if filename else ""))
    return mid


class Handler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.0"

    def ntfy_post(self):
        path = self.path.split("?")[0].lstrip("/")
        n = int(self.headers.get("Content-Length") or 0)
        body = self.rfile.read(n) if n else b""
        topic = path[len("ntfy/"):]
        if not topic or "/" in topic:
            return self.send_error(400)
        filename = self.headers.get("Filename")
        if not filename and len(body) > 4096:
            return self.send_error(413)
        mid = ntfy_publish(topic, body, filename)
        return self.send_body(('{"id":"%s","event":"message"}' % mid).encode(), "application/json")

    do_POST = ntfy_post
    do_PUT = ntfy_post

    def ntfy_get(self, path):
        import urllib.parse
        if path.startswith("ntfy/file/"):
            mid = path[len("ntfy/file/"):].split(".")[0]
            data = NTFY_FILES.get(mid)
            if data is None:
                return self.send_error(404)
            return self.send_body(data, "text/plain")
        topic = path[len("ntfy/"):-len("/json")]
        q = urllib.parse.parse_qs(self.path.split("?", 1)[1] if "?" in self.path else "")
        since = (q.get("since") or ["all"])[0]
        self.send_response(200)
        self.send_header("Content-Type", "application/x-ndjson")
        self.end_headers()
        try:
            self.wfile.write(b'{"event":"open"}\n'); self.wfile.flush()
            pos = 0
            if since != "all":
                lst = NTFY.get(topic, [])
                idx = [i for i, (mid, _) in enumerate(lst) if mid == since]
                pos = idx[0] + 1 if idx else 0
            last_beat = time.time()
            while True:
                with NTFY_COND:
                    lst = NTFY.get(topic, [])
                    new = lst[pos:]
                    if not new:
                        NTFY_COND.wait(timeout=5)
                        lst = NTFY.get(topic, [])
                        new = lst[pos:]
                for _, ev in new:
                    self.wfile.write(ev.encode() + b"\n")
                pos += len(new)
                if new:
                    self.wfile.flush()
                if time.time() - last_beat > 30:
                    self.wfile.write(b'{"event":"keepalive"}\n'); self.wfile.flush()
                    last_beat = time.time()
        except (BrokenPipeError, ConnectionResetError):
            pass

    def log_message(self, *a):
        pass

    def ticker(self):
        """Liveticker: Spiele des Tages im LiveScore-Format. Ab der 3. Abfrage fällt in der Bundesliga ein Tor
        (1:0) – und in der 2. Bundesliga auch eins, das der Ticker NICHT melden darf (nur große Ligen)."""
        global TICKER_N
        TICKER_N += 1
        goal = TICKER_N >= 3
        eps = "67'"
        if TICKER_VAR:  # 1-2: 0:0 · 3-5: 1:0 · 6-8: wieder 0:0 · 9-10: Halbzeit · 11-12: läuft · ab 13: Ende
            goal = 3 <= TICKER_N <= 5
            eps = "67'" if TICKER_N <= 8 else "HT" if TICKER_N <= 10 else "80'" if TICKER_N <= 12 else "FT"
        def ev(eid, h, a, s1, s2):
            return {"Eid": eid, "T1": [{"Nm": h}], "T2": [{"Nm": a}], "Esd": 20261212150000, "Eps": eps, "Tr1": str(s1), "Tr2": str(s2)}
        body = {"Stages": [
            {"Ccd": "germany", "Scd": "bundesliga", "Events": [ev("t1", "Test Heim", "Test Gast", 1 if goal else 0, 0)]},
            {"Ccd": "germany", "Scd": "2-bundesliga", "Events": [ev("t2", "Zweit Heim", "Zweit Gast", 0, 1 if goal else 0)]},
        ]}
        return self.send_body(json.dumps(body).encode(), "application/json")

    def do_GET(self):
        path = self.path.split("?")[0].lstrip("/")
        log(f"GET /{path}")
        if path.startswith("ntfy/"):
            return self.ntfy_get(path)
        if path == "player_api.php":
            return self.xtream()
        if path == "sender-reset":
            # „zäh“ und „gesperrt“ gelten nur für die erste Verbindung – frühere Tests (Kurztest, Zappen) hatten sie verbraucht
            SLOW_CONNS[0] = 0
            REJECT_UNTIL[0] = 0.0
            return self.send_body(b"ok", "text/plain")
        if path in ("ticker-reset", "ticker-reset-var"):
            global TICKER_N, TICKER_VAR
            TICKER_N = 0
            TICKER_VAR = path.endswith("-var")
            return self.send_body(b"ok", "text/plain")
        if path.startswith("v1/api/app/date/soccer/"):
            return self.ticker()
        if path.startswith("v1/api/app/incidents/soccer/"):
            # Spielverlauf wie LiveScore (Aufbau wie SkorText/samples/api_incidents.json): Heim-Tor 23' (verschachtelt
            # mit Vorlage), Gelb Gast 30' (darf NICHT erscheinen), Rot Gast 41', Elfmeter Heim 45+2'
            body = {"Eid": "t1", "Incs": {
                "1": [
                    {"Min": 23, "Nm": 1, "Sc": [1, 0], "Incs": [
                        {"Min": 23, "Nm": 1, "Pn": "Max Muster", "IT": 36, "Sc": [1, 0]},
                        {"Min": 23, "Nm": 1, "Pn": "Vorlage Mann", "IT": 63}]},
                    {"Min": 30, "Nm": 2, "Pn": "Gelb Spieler", "IT": 43},
                    {"Min": 41, "Nm": 2, "Pn": "Karl Rot", "IT": 45},
                    {"Min": 45, "MinEx": 2, "Nm": 1, "Pn": "Elf Schuetze", "IT": 37},
                ]}}
            if TICKER_VAR:  # nur das eine Tor, das später aberkannt wird
                goal = {"Min": 61, "Nm": 1, "Pn": "Max Muster", "IT": 36}
                body = {"Eid": "t1", "Incs": {"2": [goal] if 3 <= TICKER_N <= 5 else []}}
            return self.send_body(json.dumps(body).encode(), "application/json")
        # Filme und Folgen des Test-Anbieters: ganze Datei mit Länge und Sprüngen (Range) wie echte Anbieter
        if path.startswith("movie/") or path.startswith("series/"):
            if SHOWCASE and path.startswith("movie/") and os.path.exists(os.path.join(MEDIA, "schau_film.ts")):
                return self.send_file("schau_film.ts")
            return self.send_file("film.ts" if path.startswith("movie/") else "folge.ts")
        if path == "get.php":  # Live-Liste des Test-Anbieters: leer (die Sender kommen aus list.m3u)
            return self.send_body(b"#EXTM3U\n", "audio/x-mpegurl")
        if path.startswith("poster/"):
            time.sleep(0.05)
            pf = os.path.join(MEDIA, "poster.jpg")
            if SHOWCASE:
                m = re.match(r"poster/([ms])(\d+)", path)
                if m:
                    k = show_idx(int(m.group(2))) + (5 if m.group(1) == "s" else 0)
                    pf = os.path.join(SCHAU, "poster%02d.jpg" % (k % 16))
            with open(pf, "rb") as fh:
                return self.send_body(fh.read(), "image/jpeg")
        if path == "dolby.m3u":  # ein Sender mit Dolby-Ton (AC3)
            return self.send_body('#EXTM3U\n#EXTINF:-1 group-title="QA",Test D Dolby\nhttp://10.0.2.2:{p}/dolby.ts\n'.format(p=PORT).encode(), "audio/x-mpegurl")
        if path == "epg.m3u":  # ein Sender mit Programmzeitschrift (für die Sendungs-Info)
            return self.send_body('#EXTM3U url-tvg="http://10.0.2.2:{p}/epg.xml"\n#EXTINF:-1 tvg-id="test.epg" group-title="EPG Test",Test EPG Sender\nhttp://10.0.2.2:{p}/ok.ts?e=1\n'.format(p=PORT).encode(), "audio/x-mpegurl")
        if path == "epg.xml":  # laufende Sendung mit Beschreibung, danach eine weitere
            import time as _t
            fmt = lambda ts: _t.strftime("%Y%m%d%H%M%S +0000", _t.gmtime(ts))
            now = int(_t.time())
            x = ('<?xml version="1.0" encoding="UTF-8"?><tv><channel id="test.epg"><display-name>Test EPG Sender</display-name></channel>'
                 '<programme start="{a}" stop="{b}" channel="test.epg"><title>Testfilm am Abend</title><sub-title>Folge 1</sub-title>'
                 '<desc lang="de">Testbeschreibung: Ein Kommissar ermittelt in einem kleinen Dorf.</desc><category>Krimi</category><date>2024</date></programme>'
                 '<programme start="{b}" stop="{c}" channel="test.epg"><title>Nachrichten</title></programme></tv>').format(a=fmt(now - 1800), b=fmt(now + 1800), c=fmt(now + 3600))
            return self.send_body(x.encode(), "application/xml")
        if path == "erwachsene.m3u":  # ein Sender in einer Erwachsenen-Gruppe („XXL“) – Bild vom normalen Test-Sender
            return self.send_body('#EXTM3U\n#EXTINF:-1 group-title="XXL Test",Test X Nacht\nhttp://10.0.2.2:{p}/ok.ts?x=1\n'.format(p=PORT).encode(), "audio/x-mpegurl")
        if path == "demo.m3u":  # wirklichkeitsnahe Namen für die Erklär-Videos (Bild kommt vom Test-Sender)
            return self.send_body(DEMO.encode(), "audio/x-mpegurl")
        if path == "list.m3u":
            body = PLAYLIST.encode()
            self.send_response(200)
            self.send_header("Content-Type", "audio/x-mpegurl")
            self.send_header("Content-Length", str(len(body)))
            self.end_headers()
            self.wfile.write(body)
            return
        mode = {"ok.ts": ("ok.ts", None), "stall.ts": ("ok.ts", "stall"),
                "vstop.ts": ("vstop.ts", None), "drop.ts": ("ok.ts", "drop"), "jump.ts": ("jump.ts", None),
                "one.ts": ("ok.ts", "one"), "ok2.ts": ("ok.ts", None), "dolby.ts": ("dolby.ts", None),
                "slow.ts": ("ok.ts", "slow"), "reject.ts": ("ok.ts", "reject")}.get(path)
        # Schaubild-Modus: normale Sender zeigen das eigene Bild statt der Testbalken
        if mode is not None and SHOWCASE and mode[0] == "ok.ts" and os.path.exists(os.path.join(MEDIA, "schau.ts")):
            mode = ("schau.ts", mode[1])
        if mode is None:
            self.send_error(404)
            return
        name, behaviour = mode
        global ONE_BUSY, ONE_FREE_AT
        if behaviour == "reject":
            now = time.time()
            if REJECT_UNTIL[0] == 0.0:
                REJECT_UNTIL[0] = now + 20.0
            if now < REJECT_UNTIL[0]:
                log("reject: abgelehnt (403) – Sender gesperrt")
                self.send_error(403)
                return
            self.stream(name, None, speed=1.0, cut=0)
            return
        if behaviour == "slow":
            SLOW_CONNS[0] += 1
            n = SLOW_CONNS[0]
            log(f"slow: Verbindung {n}")
            if n == 1:
                # 12 s Echtzeit, danach 0,25-fach: geliefert bis t = 12 + 0,25·(t − 12) Sekunden Bild
                prof = lambda t: t if t < 12 else 12 + 0.25 * (t - 12)
            else:
                # Schwung: 6 s lang 3-fach, dann Echtzeit
                prof = lambda t: 3 * t if t < 6 else 18 + (t - 6)
            self.stream(name, None, speed=1.0, cut=0, profile=prof)
            return
        if behaviour == "one":
            with ONE_LOCK:
                if ONE_BUSY or time.time() < ONE_FREE_AT:
                    log("one: abgelehnt (403) – Verbindung noch belegt")
                    self.send_error(403)
                    return
                ONE_BUSY = True
            try:
                self.stream(name, behaviour, speed=2.0, cut=20)
            finally:
                with ONE_LOCK:
                    ONE_BUSY = False
                    ONE_FREE_AT = time.time() + 2.0
            return
        self.stream(name, behaviour, speed=3.0 if behaviour == "drop" else 1.0, cut=15)

    def send_file(self, name):
        f = os.path.join(MEDIA, name)
        if not os.path.exists(f):
            self.send_error(404)
            return
        size = os.path.getsize(f)
        start, end = 0, size - 1
        rng = self.headers.get("Range", "")
        if rng.startswith("bytes="):
            a, _, b = rng[6:].partition("-")
            start = int(a) if a else 0
            end = min(int(b), size - 1) if b else size - 1
        if start >= size:
            self.send_response(416)
            self.send_header("Content-Range", "bytes */%d" % size)
            self.end_headers()
            return
        self.send_response(206 if rng else 200)
        self.send_header("Content-Type", "video/mp2t")
        self.send_header("Accept-Ranges", "bytes")
        self.send_header("Content-Length", str(end - start + 1))
        if rng:
            self.send_header("Content-Range", "bytes %d-%d/%d" % (start, end, size))
        self.end_headers()
        try:
            with open(f, "rb") as fh:
                fh.seek(start)
                left = end - start + 1
                while left > 0:
                    chunk = fh.read(min(65536, left))
                    if not chunk:
                        break
                    self.wfile.write(chunk)
                    left -= len(chunk)
        except (BrokenPipeError, ConnectionResetError):
            pass

    def send_body(self, body, ctype):
        self.send_response(200)
        self.send_header("Content-Type", ctype)
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def xtream(self):
        """Test-Anbieter für Filme & Serien: 6 Kategorien, 3000 Filme, 600 Serien – mit Cover-Adressen."""
        import json, urllib.parse
        q = urllib.parse.parse_qs(self.path.split("?", 1)[1] if "?" in self.path else "")
        action = (q.get("action") or [""])[0]
        cat = (q.get("category_id") or [""])[0]
        base = "http://10.0.2.2:{p}".format(p=PORT)
        cats = [("1", "DE | Filme Action"), ("2", "DE | Filme Komödie"), ("3", "TR | Yerli Filmler"),
                ("4", "EN | Movies"), ("5", "DE | Kinder"), ("6", "TR | Aksiyon")]
        if action in ("get_vod_categories", "get_series_categories"):
            data = [{"category_id": c, "category_name": n} for c, n in cats]
        elif action == "get_vod_streams":
            # ein paar echte Titel für die Suche (Test 10): Sonderbuchstaben, mehrere Kategorien
            special = {7: "Der Schatz von Kahramanmaraş (2023)", 8: "Schatzjäger (2021)", 9: "TR | Hazine Avcısı (2022)"}
            # „added“: Film 1 ist der neueste (für „Neu hinzugefügt“), dann stündlich älter
            import time as _t
            now = int(_t.time())
            def fname(i):
                if SHOWCASE: return "%s (%d)" % (SHOW_TITLES[show_idx(i)], 2008 + (i * 7) % 17)
                return "Testfilm %d (2024)" % i
            data = [{"stream_id": i, "name": special.get(i, fname(i)), "stream_icon": base + "/poster/m%d.jpg" % i,
                     "rating": "7.1", "container_extension": "mp4", "category_id": str(i % 6 + 1),
                     "added": str(now - i * 3600)} for i in range(1, 3001)]
            if cat: data = [d for d in data if d["category_id"] == cat]
        elif action == "get_series":
            import time as _t
            now = int(_t.time())
            data = [{"series_id": i, "name": (SHOW_SERIES[(show_idx(i) + 5) % 16] if SHOWCASE else "Abenteuer im Wald" if i == 11 else "Testserie %d" % i), "cover": base + "/poster/s%d.jpg" % i,
                     "rating": "8.0", "category_id": str(i % 6 + 1), "last_modified": str(now - i * 7200)} for i in range(1, 601)]
            if cat: data = [d for d in data if d["category_id"] == cat]
        elif action == "get_vod_info":
            data = {"info": {"plot": "Zwei Freunde suchen einen verlorenen Schatz und erleben dabei ein großes Abenteuer.",
                             "genre": "Abenteuer, Familie", "cast": "Anna Beispiel, Max Muster", "director": "Erika Test",
                             "duration": "01:42:00", "releasedate": "2024-05-01", "rating": "7.1",
                             "youtube_trailer": "aqz-KE-bpKQ",
                             # Bildgröße wie bei echten Anbietern (ffprobe) – die App zeigt „1080p · Full HD“, bis sie selbst gemessen hat
                             "video": {"index": 0, "codec_name": "h264", "width": 1920, "height": 800}}, "movie_data": {}}
        elif action == "get_series_info":
            data = {"info": {"plot": ("Eine Familie zieht ans Meer und erlebt jede Woche ein neues Abenteuer." if SHOWCASE else "Eine Test-Serie für die Anleitung."), "genre": "Familie", "rating": "8.0", "releaseDate": "2023-01-01"},
                    # zwei Staffeln: ▼ auf der letzten Folge von Staffel 1 springt in Staffel 2 (Emulator-Test 20)
                    "episodes": {"1": [{"id": "9%02d" % e, "title": "Folge %d" % e, "container_extension": "mp4", "info": {"duration": "00:45:00", "video": {"width": 1280, "height": 720}}} for e in range(1, 7)],
                                 "2": [{"id": "92%02d" % e, "title": "Folge %d" % e, "season": 2, "episode_num": e, "container_extension": "mp4", "info": {"duration": "00:45:00"}} for e in range(1, 4)]}}
        elif action == "":
            # wie echte Anbieter: Ablaufdatum (in 109 Tagen) und Verbindungen – die App zeigt das in der Playlist
            import time as _t
            data = {"user_info": {"auth": 1, "status": "Active", "exp_date": str(int(_t.time()) + 109 * 86400),
                                  "is_trial": "0", "active_cons": "1", "max_connections": "2"},
                    "server_info": {"url": "10.0.2.2"}}
        else:
            data = []
        return self.send_body(json.dumps(data).encode(), "application/json")

    def stream(self, name, behaviour, speed, cut, profile=None):
        path = name
        f = os.path.join(FIXED, name) if os.path.exists(os.path.join(FIXED, name)) else os.path.join(MEDIA, name)
        size = os.path.getsize(f)
        # Bytes pro Sekunde = Echtzeit. vstop hat nach 15 s nur noch Ton (wenige Bytes): mit der Rate des normalen
        # Senders liefern, sonst kommt der Bild-Teil viel zu langsam (das wäre ein anderer Fall: „Anbieter zu langsam“)
        ok = os.path.join(MEDIA, "ok.ts")
        rate = os.path.getsize(ok) / DURATION["ok.ts"] * speed
        self.send_response(200)
        self.send_header("Content-Type", "video/mp2t")
        self.end_headers()
        start = time.time()
        sent = 0
        burst = rate * 2  # wie echte Anbieter: kleiner Vorrat sofort
        try:
            with open(f, "rb") as fh:
                while True:
                    elapsed = time.time() - start
                    if behaviour and elapsed >= cut:
                        if behaviour == "stall":
                            log("stall: keine Daten mehr")
                            time.sleep(90)
                        else:
                            log(f"{behaviour}: Verbindung getrennt")
                        return
                    # profile(t) = bis zur Zeit t gelieferte Sekunden Bild (für wechselnde Liefergeschwindigkeit)
                    allowed = burst + rate * (profile(elapsed) if profile else elapsed)
                    if sent >= allowed:
                        time.sleep(0.05)
                        continue
                    chunk = fh.read(min(16384, int(allowed - sent) + 188))
                    if not chunk:
                        return
                    self.wfile.write(chunk)
                    sent += len(chunk)
        except (BrokenPipeError, ConnectionResetError):
            log(f"/{path}: Client hat getrennt")


ThreadingHTTPServer.daemon_threads = True
log(f"Test-Server auf Port {PORT}")
ThreadingHTTPServer(("0.0.0.0", PORT), Handler).serve_forever()
