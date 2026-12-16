#!/usr/bin/env python3
"""Baut die Hilfe-Seite (guide/index.html) aus den Emulator-Bildern in guide/img/.
Einfach erklärt, Schritt für Schritt – so, dass es auch ein Kind versteht."""
import html, os, sys

ROOT = sys.argv[1] if len(sys.argv) > 1 else "guide"
IMG = os.path.join(ROOT, "img")

# Tasten-Überblick ganz oben (Standard-Belegung, in den Einstellungen änderbar)
KEYS = [
    ("▲ ▼", "Sender wechseln"),
    ("◀", "Senderliste – nochmal ◀: Gruppen, nochmal: Menü"),
    ("OK", "zurück zum letzten Sender"),
    ("OK lang / Grün / Menü-Taste", "Schnellmenü"),
    ("▶ lang", "Was läuft gerade? (Sendungsinfo)"),
    ("Gelb", "Sender suchen"),
    ("Blau", "Einstellungen"),
    ("Zurück", "Fenster schließen – eine Stufe zurück"),
]

# (Kapitel, [(Bild, Überschrift, [Schritte])])
CHAPTERS = [
    ("Los geht's", [
        ("erster-start", "Der allererste Start", [
            "Beim ersten Start öffnen sich die Einstellungen.",
            "Mit ▲ ▼ wanderst du durch die Liste, OK wählt aus. Auf Handy und Tablet tippst du einfach drauf.",
        ]),
        ("handy-qr", "Playlist mit dem Handy eingeben", [
            "Links „Playlists“ wählen, dann „Handy-Eingabe starten“.",
            "Den QR-Code mit der Handy-Kamera scannen und den Link antippen.",
            "Handy und Fernseher müssen im selben WLAN sein.",
        ]),
        ("handy-seite", "So sieht es auf dem Handy aus", [
            "Den Playlist-Link von deinem Anbieter einfügen und „Senden“ tippen.",
            "Ein paar Sekunden später sind die Sender auf dem Fernseher.",
        ]),
    ]),
    ("Fernsehen", [
        ("fernsehen", "Fernsehen schauen", [
            "Unten zeigt die Infoleiste Sender, Sendung und in Grün, was danach kommt.",
            "▲ ▼ schaltet um. Du kannst auch die Nummer eintippen.",
            "Handy/Tablet: nach oben oder unten wischen schaltet um, einmal tippen zeigt die Knöpfe.",
        ]),
        ("senderliste", "Senderliste und Gruppen", [
            "◀ öffnet die Senderliste, nochmal ◀ die Gruppen (z. B. Deutsch, Sport, Türkisch).",
            "OK schaltet um. OK lang auf einem Sender: Favorit, ausblenden, Sender suchen.",
        ]),
        ("menue", "Das Menü", [
            "Noch einmal ◀: Filme, Serien, Suchen, Entdecken, Fußball heute, SkorText, Einstellungen und „App beenden“.",
        ]),
        ("schnellmenue", "Das Schnellmenü", [
            "OK lang (oder die grüne Taste) öffnet unten eine Leiste.",
            "Oben: Ton, Lautstärke, Bild, Fußball, Multi-View. Unten „Wechseln zu“: Sender suchen, Entdecken, Filme, Serien, Einstellungen.",
        ]),
        ("suche", "Sender suchen", [
            "Gelbe Taste oder im Schnellmenü „Sender suchen“. Ein paar Buchstaben tippen – OK schaltet um.",
        ]),
        ("multiview", "Multi-View: mehrere Sender gleichzeitig", [
            "Im Schnellmenü „Multi-View“ wählen. ◀ ▶ wählt ein Bild, OK sucht einen Sender dafür.",
            "Zurück beendet Multi-View – der gewählte Sender läuft weiter.",
        ]),
    ]),
    ("Entdecken – nach Themen suchen", [
        ("entdecken", "Filme, Serien und Sendungen zu jedem Thema", [
            "Öffnen: im Schnellmenü unten „Entdecken“, im Menü „Entdecken“ oder in Filme & Serien die Zeile „Entdecken“.",
            "Tippe ein Thema ein – irgendein Wort, z. B. „Zeitreise“, „Bankraub“ oder „Piraten“. Es gibt keine Vorgaben.",
            "Die App sucht in Titeln, Beschreibungen und zusätzlich im Internet, welche Filme und Serien zum Thema gehören – und zeigt nur die, die in deinen Listen sind.",
            "Die Treffer stehen in Reihen: Dokus, Im Fernsehen, Filme, Serien. Die Prozentzahl zeigt, wie gut es passt.",
            "Am Ende einer Reihe zeigt „Weiter ›“ 40 weitere Treffer.",
            "OK auf einen Film öffnet die Details. Zurück bringt dich genau dorthin, wo du warst. Noch einmal Zurück schließt Entdecken.",
            "Erwachsenen-Inhalte nur, wenn du oben „Erwachsene: an“ wählst.",
            "Privat: Es gibt keinen Suchverlauf und keine Vorschläge. Was du eintippst, wird nirgends gespeichert.",
        ]),
    ]),
    ("Filme & Serien", [
        ("filme", "Filme aussuchen", [
            "Im Menü „Filme“ oder „Serien“ wählen. Links die Kategorien, rechts die Cover.",
            "Ganz oben: Suchen, Entdecken und Sortieren (wie beim Anbieter, Neueste zuerst oder Beste Bewertung).",
            "Bei der Suche steht, wenn es auch Treffer bei den Serien (bzw. Filmen) gibt – ein Druck wechselt dorthin.",
        ]),
        ("film-details", "Film abspielen", [
            "Inhalt, Länge, Bewertung. „Abspielen“ startet – oder macht dort weiter, wo du aufgehört hast.",
            "Trailer, Vormerken (Merkliste) und Herunterladen.",
            "Unten „Ähnliche Filme“ mit denselben Hauptthemen – OK öffnet sie.",
        ]),
    ]),
    ("Fußball", [
        ("fussball", "Fußball heute", [
            "Im Menü „Fußball heute“: alle Spiele von heute mit Uhrzeit und Liga.",
            "OK auf ein Spiel zeigt die Sender aus deiner Liste, die es übertragen.",
        ]),
        ("liveticker-tor", "Liveticker", [
            "Fällt in einem großen Spiel ein Tor, erscheint kurz eine Einblendung.",
            "Nur Profi- und Nationalmannschaften – keine U21- oder Jugendspiele von Vereinen.",
        ]),
        ("liveticker-spiel", "Spiel-Details", [
            "OK, solange das Tor eingeblendet ist: Stand, Minute, Torschützen und Rote Karten – jeweils auf der Seite der Mannschaft.",
        ]),
        ("einst-fussball", "Ein- und ausschalten", [
            "Einstellungen → Fußball: „Spiele heute“, „SkorText“ und „Liveticker“ – jedes für sich.",
            "Was aus ist, verschwindet auch aus Menü und Schnellmenü.",
        ]),
    ]),
    ("Einstellungen", [
        ("einst-start", "Übersicht", [
            "Links die Bereiche in drei Gruppen: Inhalte, Bedienung & Anzeige, Sicherheit & System.",
            "Normal steht nur das Wichtigste da. Technik erscheint erst mit „Erweiterte Einstellungen“ ganz unten.",
            "Nicht gefunden? Ganz oben „Suchen“ – tippe z. B. „PIN“ und die App zeigt, wo es steht.",
        ]),
        ("einst-playlists", "Playlists", ["Playlists hinzufügen (auch mit dem Handy), ändern, neu laden, Fernhilfe."]),
        ("einst-listen", "Listen bearbeiten", ["Ausgeblendete Sender, Gruppen und Kategorien wieder einblenden, Senderliste sortieren."]),
        ("einst-live-tv", "Live-TV", ["Favoriten mit eigener Nummer (1, 2, 3 …), Zuletzt gesehen, Programmzeitschrift."]),
        ("einst-filme-serien", "Filme & Serien", ["Weiterschauen, Verlauf, Merkliste und Trailer."]),
        ("einst-startbereich", "Start", ["Womit die App beginnt (gleich Live-TV oder erst die Auswahl) und Autostart beim Einschalten."]),
        ("einst-fernbedienung", "Fernbedienung", ["Zappen, Infoleiste beim Umschalten – erweitert: Tasten selbst belegen."]),
        ("einst-bild-ton", "Bild & Ton", ["Bildformat und Untertitel. Bildqualität und 50/60 Hz richten sich nach deinem Gerät."]),
        ("einst-aussehen", "Aussehen", ["Stil und Farben der App."]),
        ("einst-pin-kinderschutz", "PIN & Kinderschutz", [
            "PIN-Abfrage einschalten (Start-PIN 0000, dort änderbar), Sender und Gruppen sperren, Erwachsenen-Filter.",
        ]),
        ("einst-sichern", "Sichern & Wiederherstellen", ["Alle Einstellungen sichern – mit dem Code holst du alles auf ein anderes Gerät."]),
        ("einst-system", "System & Info", ["App-Update, diese Anleitung, Erklär-Videos, Version."]),
    ]),
    ("App-Update", [
        ("einst-system", "Neue Version installieren", [
            "Einstellungen → System & Info → App-Update. Ist eine neue Version da, lädt die App sie und fragt „Installieren“.",
            "Deine Playlists, Favoriten und Einstellungen bleiben erhalten.",
            "Klappt die Installation nicht (Bild wird kurz schwarz, alte Version bleibt): meist ist der Speicher voll. Ungenutzte Apps löschen oder deren Cache leeren und nochmal versuchen.",
            "Oder mit der App „Downloader“ diese Adresse öffnen: github.com/Postmen1971/Aze-iptv-Player-/releases/latest",
        ]),
    ]),
]

CSS = """
:root{--bg:#0b1530;--card:#13214a;--text:#eef3ff;--muted:#a9b6d8;--accent:#3ad6a8;--line:#24356a}
@media (prefers-color-scheme: light){:root:not([data-theme=dark]){--bg:#f3f6fc;--card:#fff;--text:#0b1530;--muted:#4a587c;--accent:#0f9d76;--line:#d5ddef}}
*{box-sizing:border-box}body{margin:0;background:var(--bg);color:var(--text);font:17px/1.55 system-ui,-apple-system,Segoe UI,Roboto,sans-serif}
header{padding:28px 16px 8px;max-width:980px;margin:auto}h1{margin:0 0 6px;font-size:30px}header p{color:var(--muted);margin:0}
nav{max-width:980px;margin:12px auto;padding:0 16px;display:flex;flex-wrap:wrap;gap:8px}
nav a{color:var(--text);text-decoration:none;background:var(--card);border:1px solid var(--line);padding:7px 14px;border-radius:999px;font-weight:600;font-size:15px}
main{max-width:980px;margin:auto;padding:0 16px 60px}h2{margin:38px 0 12px;font-size:24px;border-bottom:2px solid var(--accent);padding-bottom:6px}
.step{background:var(--card);border:1px solid var(--line);border-radius:16px;padding:16px;margin:14px 0;display:grid;gap:14px}
@media (min-width:820px){.step{grid-template-columns:1.35fr 1fr;align-items:start}}
.step img{width:100%;border-radius:10px;border:1px solid var(--line);display:block}
.step img.phone{max-width:260px;margin:auto}
h3{margin:0 0 8px;font-size:20px}ol{margin:0;padding-left:22px}li{margin:6px 0}
.tip{color:var(--muted);font-size:14px;text-align:center;margin-top:30px}
table.keys{width:100%;border-collapse:collapse;background:var(--card);border:1px solid var(--line);border-radius:16px;overflow:hidden}
table.keys td{padding:10px 14px;border-bottom:1px solid var(--line)}table.keys tr:last-child td{border-bottom:0}
table.keys td:first-child{font-weight:700;white-space:nowrap;color:var(--accent);width:1%}
"""

def main():
    out = ['<!doctype html><html lang="de"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">',
           '<title>Aze-IPTV Anleitung</title><style>' + CSS + '</style></head><body>',
           '<header><h1>Aze-IPTV – Anleitung</h1><p>Kurz und einfach erklärt, mit Bildern aus der echten App. Das Fernsehbild ist ein Test-Bild.</p></header><nav>',
           '<a href="#tasten">Tasten</a>']
    for i, (chap, _) in enumerate(CHAPTERS):
        out.append(f'<a href="#k{i}">{html.escape(chap)}</a>')
    out.append('</nav><main>')
    out.append('<h2 id="tasten">Die wichtigsten Tasten</h2><table class="keys">' +
               ''.join(f'<tr><td>{html.escape(k)}</td><td>{html.escape(v)}</td></tr>' for k, v in KEYS) + '</table>')
    for i, (chap, steps) in enumerate(CHAPTERS):
        out.append(f'<h2 id="k{i}">{html.escape(chap)}</h2>')
        for img, title, items in steps:
            f = f"img/{img}.jpg"
            has = os.path.exists(os.path.join(ROOT, f))
            out.append('<section class="step">')
            if has:
                cls = ' class="phone"' if img == "handy-seite" else ''
                out.append(f'<img{cls} src="{f}" alt="{html.escape(title)}" loading="lazy">')
            out.append(f'<div><h3>{html.escape(title)}</h3><ol>' + ''.join(f'<li>{html.escape(s)}</li>' for s in items) + '</ol></div></section>')
    out.append('<p class="tip">Fragen? In der App unter Einstellungen → Hilfe gibt es auch Erklär-Videos.</p></main></body></html>')
    os.makedirs(ROOT, exist_ok=True)
    with open(os.path.join(ROOT, "index.html"), "w", encoding="utf-8") as fh:
        fh.write("\n".join(out))
    print("Anleitung gebaut:", os.path.join(ROOT, "index.html"))

if __name__ == "__main__":
    main()
