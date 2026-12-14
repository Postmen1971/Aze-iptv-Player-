"""Gemeinsame Film-/Serien-Beschreibungen für alle AZE-Geräte (Aziz 14.12., Deep Discovery Stufe 2).

Liest den Katalog EINER Playlist (Secret AZE_PLAYLIST: M3U-Link oder „Server Benutzer Passwort“), holt für neue Titel
Beschreibung, Genres und Schlagwörter von TMDB und schreibt tmdb_meta.tsv.gz:
  <Prüfsumme des Titel-Schlüssels> TAB 1 TAB Genres TAB Schlagwörter TAB Beschreibung   (gefunden)
  <Prüfsumme> TAB 0                                                                     (bei TMDB nicht gefunden)
Die Datei enthält keine Titel (nur Prüfsummen) und keine Zugangsdaten. Die App lädt sie und nimmt sich, was zu ihrem
eigenen Katalog passt – egal welcher Anbieter."""
import gzip, json, os, re, sys, time, urllib.parse, urllib.request
from concurrent.futures import ThreadPoolExecutor
sys.path.insert(0, os.path.dirname(__file__))
from aze_key import key, short, clean

TMDB = os.environ.get('TMDB_KEY', '').strip()
PL = os.environ.get('AZE_PLAYLIST', '').strip()
OLD = sys.argv[1] if len(sys.argv) > 1 else 'old.tsv.gz'
OUT = sys.argv[2] if len(sys.argv) > 2 else 'tmdb_meta.tsv.gz'
MAX_NEW = int(os.environ.get('MAX_NEW', '60000'))
# wie die App (Http.USER_AGENT) – manche Anbieter lassen nur Player-Kennungen durch
UA = 'VLC/3.0.20 LibVLC/3.0.20'
ADULT = re.compile(r'(?i)(xxx|adult|erotik|erotic|18\+|porn)')

def note(msg): print(msg, flush=True)

def creds(pl):
    if pl.startswith('http'):
        u = urllib.parse.urlparse(pl)
        q = urllib.parse.parse_qs(u.query)
        return f"{u.scheme}://{u.netloc}", q.get('username', [''])[0], q.get('password', [''])[0]
    parts = pl.split()
    return parts[0].rstrip('/'), parts[1], parts[2]

def get(url, tries=3, timeout=60):
    for i in range(tries):
        try:
            req = urllib.request.Request(url, headers={'User-Agent': UA})
            with urllib.request.urlopen(req, timeout=timeout) as r:
                return json.loads(r.read().decode('utf-8', 'replace'))
        except Exception as e:
            if i == tries - 1: raise
            time.sleep(2 + 3 * i)

def catalog():
    """Alle Playlists aus dem Secret – eine je Zeile (Aziz 14.12.: zwei Playlists)."""
    out = []
    lines = [l.strip() for l in PL.splitlines() if l.strip() and not l.strip().startswith('#')]
    for n, line in enumerate(lines, 1):
        try:
            out += catalog_one(line)
        except Exception as e:
            code = getattr(e, 'code', None)
            why = getattr(e, 'reason', None)
            note(f'Playlist {n}: nicht lesbar ({type(e).__name__} {code or ""} {why or ""}) – übersprungen')
    return out

def catalog_one(pl):
    host, user, pw = creds(pl)
    base = f"{host}/player_api.php?username={urllib.parse.quote(user)}&password={urllib.parse.quote(pw)}"
    out = []
    for series, cats_a, items_a in ((False, 'get_vod_categories', 'get_vod_streams'), (True, 'get_series_categories', 'get_series')):
        cats = {str(c.get('category_id')): c.get('category_name', '') for c in (get(base + '&action=' + cats_a) or [])}
        items = get(base + '&action=' + items_a, timeout=300) or []
        for it in items:
            name = it.get('name') or it.get('title') or ''
            if not name: continue
            year = str(it.get('year') or it.get('releaseDate') or it.get('release_date') or '')[:4] or None
            cat = cats.get(str(it.get('category_id')), '')
            out.append((series, name, year, bool(ADULT.search(cat) or ADULT.search(name))))
        note(f"{'Serien' if series else 'Filme'}: {len(items)}")
    return out

def tmdb(path, **params):
    params['api_key'] = TMDB
    return get('https://api.themoviedb.org/3/' + path + '?' + urllib.parse.urlencode(params), tries=4, timeout=30)

def search_id(title, year, series, adult):
    kind = 'tv' if series else 'movie'
    p = {'language': 'de-DE', 'include_adult': 'true' if adult else 'false', 'query': title}
    if year: p['first_air_date_year' if series else 'year'] = year
    r = (tmdb('search/' + kind, **p).get('results') or [])
    return r[0]['id'] if r else None

def meta(item):
    series, name, year, adult = item
    t, y = clean(name)
    if len(t) < 2: return None
    i = search_id(t, y or year, series, adult) or ((y or year) and search_id(t, None, series, adult))
    if not i: return None
    o = tmdb(('tv/' if series else 'movie/') + str(i), language='de-DE', append_to_response='keywords')
    g = ', '.join(x.get('name', '') for x in o.get('genres') or [])
    kw = (o.get('keywords') or {}).get('results' if series else 'keywords') or []
    k = ', '.join(x.get('name', '') for x in kw[:20])
    clean_txt = lambda s: re.sub(r'[\t\r\n]+', ' ', s or '').strip()
    return clean_txt(g), clean_txt(k), clean_txt(o.get('overview'))[:600]

def main():
    if not PL or not TMDB:
        note('Kein AZE_PLAYLIST- oder TMDB_KEY-Secret – nichts zu tun.'); return 0
    old = {}
    if os.path.exists(OLD):
        with gzip.open(OLD, 'rt', encoding='utf-8') as f:
            for line in f:
                h = line.split('\t', 1)[0]
                if h: old[h] = line.rstrip('\n')
    note(f'Bisher in der Datei: {len(old)}')
    todo, seen = [], set()
    for it in catalog():
        h = short(key(it[0], it[1], it[2]))
        if h in old or h in seen: continue
        seen.add(h); todo.append((h, it))
    todo = todo[:MAX_NEW]
    note(f'Neu bei TMDB zu holen: {len(todo)}')
    done = 0
    def work(x):
        h, it = x
        try:
            m = meta(it)
        except Exception:
            return None  # Netzfehler: beim nächsten Lauf nochmal
        return h + ('\t0' if m is None else '\t1\t' + '\t'.join(m))
    with ThreadPoolExecutor(8) as ex:
        for line in ex.map(work, todo):
            if line: old[line.split('\t', 1)[0]] = line
            done += 1
            if done % 1000 == 0: note(f'  {done}/{len(todo)}')
    with gzip.open(OUT, 'wt', encoding='utf-8') as f:
        for line in old.values(): f.write(line + '\n')
    found = sum(1 for l in old.values() if l.split('\t')[1] == '1')
    note(f'Fertig: {len(old)} Einträge, davon mit Beschreibung {found}')
    return 0

if __name__ == '__main__':
    sys.exit(main())
