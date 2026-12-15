"""Gemeinsame Film-/Serien-Beschreibungen für alle AZE-Geräte (Aziz 15.12., Deep Discovery Stufe 2).

Ohne Playlist: Die IPTV-Anbieter sperren GitHub aus. Deshalb kommt die Titelliste direkt von TMDB (tägliche
ID-Listen, nach Beliebtheit) – Filme, Serien und (Aziz 15.12.: „darfst auch Erwachsenen-Filme verwenden“) das
Erwachsenen-Archiv. Für jeden Titel werden Prüfsummen der Schlüssel geschrieben, so wie die App sie bildet
(deutscher und Originaltitel, jeweils mit und ohne Jahr):
  <Prüfsumme des Titel-Schlüssels> TAB 1 TAB Genres TAB Schlagwörter TAB Beschreibung
Die App nimmt sich nur, was zu ihrem eigenen Katalog passt – egal welcher Anbieter. Kein Secret außer TMDB_KEY."""
import datetime, gzip, json, os, re, sys, time, urllib.parse, urllib.request
from concurrent.futures import ThreadPoolExecutor
sys.path.insert(0, os.path.dirname(__file__))
from aze_key import key, short

TMDB = os.environ.get('TMDB_KEY', '').strip()
OLD = sys.argv[1] if len(sys.argv) > 1 else 'old.tsv.gz'
OUT = sys.argv[2] if len(sys.argv) > 2 else 'tmdb_meta.tsv.gz'
DONE_OLD = sys.argv[3] if len(sys.argv) > 3 else 'old_done.txt.gz'
DONE_OUT = sys.argv[4] if len(sys.argv) > 4 else 'tmdb_done.txt.gz'
N_MOVIES = int(os.environ.get('N_MOVIES', '45000'))
N_ADULT = int(os.environ.get('N_ADULT', '10000'))
N_SERIES = int(os.environ.get('N_SERIES', '20000'))
MAX_NEW = int(os.environ.get('MAX_NEW', '80000'))

def note(msg): print(msg, flush=True)

def raw(url, timeout=120):
    req = urllib.request.Request(url, headers={'User-Agent': 'AZE-IPTV-Meta'})
    with urllib.request.urlopen(req, timeout=timeout) as r:
        return r.read()

def get(url, tries=4, timeout=30):
    for i in range(tries):
        try:
            return json.loads(raw(url, timeout).decode('utf-8', 'replace'))
        except urllib.error.HTTPError as e:
            if e.code == 404: return None
            if i == tries - 1: raise
            time.sleep(2 + 4 * i if e.code != 429 else 10)
        except Exception:
            if i == tries - 1: raise
            time.sleep(2 + 3 * i)

def export(kind):
    """Tägliche TMDB-ID-Liste (heute oder die letzten Tage)."""
    d = datetime.datetime.utcnow().date()
    for back in range(4):
        dd = d - datetime.timedelta(days=back)
        url = f'http://files.tmdb.org/p/exports/{kind}_ids_{dd:%m_%d_%Y}.json.gz'
        try:
            data = gzip.decompress(raw(url, 300)).decode('utf-8')
            note(f'ID-Liste {kind}: {dd}')
            return [json.loads(l) for l in data.splitlines() if l.strip()]
        except Exception:
            continue
    raise SystemExit(f'Keine TMDB-ID-Liste für {kind} gefunden')

def candidates():
    mv = export('movie')
    tv = export('tv_series')
    try:
        ad = export('adult_movie')   # Erwachsenen-Archiv steht bei TMDB in einer eigenen Liste
    except SystemExit as e:
        note(str(e)); ad = []
    normal = sorted((m for m in mv if not m.get('adult') and not m.get('video')), key=lambda m: -m.get('popularity', 0))[:N_MOVIES]
    adult = sorted(ad + [m for m in mv if m.get('adult')], key=lambda m: -m.get('popularity', 0))[:N_ADULT]
    series = sorted(tv, key=lambda m: -m.get('popularity', 0))[:N_SERIES]
    note(f'Auswahl: {len(normal)} Filme, {len(adult)} Erwachsenen-Filme, {len(series)} Serien')
    out = [(False, m['id']) for m in normal] + [(False, m['id']) for m in adult] + [(True, m['id']) for m in series]
    # nach Beliebtheit gemischt, damit bei doppelten Schlüsseln der bekanntere Titel gewinnt
    pop = {(False, m['id']): m.get('popularity', 0) for m in normal + adult}
    pop.update({(True, m['id']): m.get('popularity', 0) for m in series})
    out.sort(key=lambda x: -pop[x])
    return out

def txt(s): return re.sub(r'[\t\r\n]+', ' ', s or '').strip()

def meta(series, tid):
    kind = 'tv' if series else 'movie'
    o = get(f'https://api.themoviedb.org/3/{kind}/{tid}?' + urllib.parse.urlencode(
        {'api_key': TMDB, 'language': 'de-DE', 'include_adult': 'true', 'append_to_response': 'keywords,translations'}))
    if not o: return None
    g = ', '.join(x.get('name', '') for x in o.get('genres') or [])
    kw = (o.get('keywords') or {}).get('results' if series else 'keywords') or []
    k = ', '.join(x.get('name', '') for x in kw[:20])
    ov = o.get('overview') or ''
    titles = {o.get('name' if series else 'title') or '', o.get('original_name' if series else 'original_title') or ''}
    for t in (o.get('translations') or {}).get('translations') or []:
        d = t.get('data') or {}
        if t.get('iso_639_1') in ('en', 'de', 'tr'):
            n = d.get('name' if series else 'title')
            if n: titles.add(n)
            if not ov and t.get('iso_639_1') == 'en': ov = d.get('overview') or ''
    if not ov and not g: return None
    date = o.get('first_air_date' if series else 'release_date') or ''
    year = date[:4] if re.match(r'\d{4}', date) else None
    hashes = []
    for t in titles:
        if len(t.strip()) < 2: continue
        for y in ({year, None} if year else {None}):
            h = short(key(series, t, y))
            if h not in hashes: hashes.append(h)
    return hashes, '1\t' + txt(g) + '\t' + txt(k) + '\t' + txt(ov)[:500]

def main():
    if not TMDB:
        note('Kein TMDB_KEY-Secret – nichts zu tun.'); return 0
    old = {}
    if os.path.exists(OLD):
        with gzip.open(OLD, 'rt', encoding='utf-8') as f:
            for line in f:
                p = line.rstrip('\n').split('\t', 1)
                if len(p) == 2 and p[1].startswith('1'): old[p[0]] = p[1]
    done = set()
    if os.path.exists(DONE_OLD):
        with gzip.open(DONE_OLD, 'rt') as f: done = {l.strip() for l in f if l.strip()}
    note(f'Bisher: {len(old)} Schlüssel, {len(done)} Titel')
    todo = [c for c in candidates() if f"{'s' if c[0] else 'm'}{c[1]}" not in done][:MAX_NEW]
    note(f'Neu bei TMDB zu holen: {len(todo)}')
    def work(c):
        try: return c, meta(*c)
        except Exception: return c, 'FEHLER'   # Netzfehler: beim nächsten Lauf nochmal
    n = 0
    with ThreadPoolExecutor(8) as ex:
        for c, m in ex.map(work, todo):
            n += 1
            if m == 'FEHLER': continue
            done.add(f"{'s' if c[0] else 'm'}{c[1]}")
            if m:
                for h in m[0]: old.setdefault(h, m[1])
            if n % 2000 == 0: note(f'  {n}/{len(todo)}')
    # gleiche Beschreibungen hintereinander → gzip packt sie fast umsonst
    with gzip.open(OUT, 'wt', encoding='utf-8', compresslevel=9) as f:
        for h, v in sorted(old.items(), key=lambda kv: kv[1]): f.write(h + '\t' + v + '\n')
    with gzip.open(DONE_OUT, 'wt') as f:
        for d in done: f.write(d + '\n')
    note(f'Fertig: {len(old)} Schlüssel für {len(done)} Titel, Datei {os.path.getsize(OUT) // 1024} KB')
    return 0

if __name__ == '__main__':
    sys.exit(main())
