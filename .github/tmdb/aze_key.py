"""Gleiche Schlüssel wie die App (TmdbMeta.key = VodSearch.normalize(Tmdb.clean(name)) + Jahr).
Muss zu app/.../data/VodSearch.kt und Tmdb.kt passen – geprüft mit key_cases.tsv (Kotlin-Test TmdbMetaKeyTest)."""
import hashlib, re, unicodedata

def normalize(s: str) -> str:
    lower = s.lower().replace('ı', 'i').replace('ß', 'ss')
    plain = ''.join(c for c in unicodedata.normalize('NFD', lower) if unicodedata.category(c) != 'Mn')
    plain = plain.replace('ae', 'a').replace('oe', 'o').replace('ue', 'u')
    out, prev_sep = [], False
    for c in plain:
        if unicodedata.category(c)[0] in 'LN':
            out.append(c); prev_sep = False
        elif not prev_sep:
            out.append(' '); prev_sep = True
    return ''.join(out).strip()

def clean(name: str):
    n = name.strip()
    years = list(re.finditer(r'[(\[]?\b(19\d{2}|20\d{2})\b[)\]]?', n))
    year = years[-1].group(1) if years else None
    n = re.sub(r'^\s*[|\[(]?\s*[A-Z]{2,3}(-[A-Z]{2})?\s*[|\])]?\s*[-:|]\s*', '', n)
    n = re.sub(r'^\s*[|\[][A-Z]{2,3}[|\]]\s*', '', n)
    n = re.sub(r'[(\[][^)\]]*[)\]]', ' ', n)
    n = re.sub(r'\b(19|20)\d{2}\b', ' ', n)
    n = re.sub(r'(?i)\b(4k|uhd|fhd|hd|sd|hevc|h265|x265|multi[- ]?sub|multi|dual|altyaz[ıi]l[ıi]|t[üu]rk[çc]e dublaj|dublaj)\b', ' ', n)
    n = re.sub(r'\s+', ' ', n).strip().strip(' -:|')
    return n, year

def key(series: bool, name: str, year) -> str:
    t, y = clean(name)
    yy = (year or '')[:4] if year else (y or '')
    return ('s|' if series else 'm|') + normalize(t) + '|' + yy

def short(k: str) -> str:
    return hashlib.sha256(k.encode('utf-8')).hexdigest()[:16]
