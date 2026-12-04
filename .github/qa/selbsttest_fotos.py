"""Fotos aus dem Selbsttest-Bericht holen: Zeile „FOTOS: <link>“ → Text mit „### name.jpg“ + Base64 → JPG-Dateien.
Aufruf: python3 selbsttest_fotos.py bericht.txt zielordner"""
import base64, os, re, sys, urllib.request

def raw(u):
    m = re.search(r"dpaste\.org/([A-Za-z0-9]+)", u)
    return f"https://dpaste.org/{m.group(1)}/raw" if m else u

rep, out = sys.argv[1], sys.argv[2]
os.makedirs(out, exist_ok=True)
txt = open(rep, encoding="utf-8").read()
m = re.search(r"^FOTOS: (https://\S+)", txt, re.M)
if not m:
    print("keine Foto-Zeile im Bericht"); sys.exit(0)
data = urllib.request.urlopen(urllib.request.Request(raw(m.group(1)), headers={"User-Agent": "Aze-IPTV"}), timeout=60).read().decode("utf-8")
n = 0
for part in data.split("### ")[1:]:
    name, _, b64 = part.partition("\n")
    name = re.sub(r"[^a-z0-9.-]", "", name.strip())
    if not name.endswith(".jpg"):
        continue
    open(os.path.join(out, name), "wb").write(base64.b64decode(b64.strip()))
    n += 1
print(f"{n} Fotos geholt")
