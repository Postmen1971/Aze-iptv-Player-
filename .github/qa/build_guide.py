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
            "Eigene Reihenfolge: lange OK auf eine Kachel, mit ◀ ▶ verschieben, OK legt ab. Über das rechte Ende hinaus = unter „Mehr …“.",
        ]),
        ("suche", "Sender suchen", [
            "Gelbe Taste oder im Schnellmenü „Sender suchen“. Ein paar Buchstaben tippen – OK schaltet um.",
            "Die Liste bleibt offen, so kannst du die Treffer durchschalten. Zurück schließt sie.",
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
            "▲ ▼ wechselt die Reihe, ◀ ▶ geht in der Reihe weiter. Am Ende einer Reihe zeigt „Weiter ›“ 40 weitere Treffer.",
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
        ("einst-aussehen", "Aussehen", ["Sprache (Deutsch · English · Türkçe), Stil und Farben der App."]),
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
            "Oder mit der App „Downloader“ diese Adresse öffnen: github.com/Postmen1971/Aze-iptv-Player-/releases/latest – oder den Downloader-Code 8774889 eingeben.",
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


# ---------------------------------------------------------------- Englisch und Türkisch (Aziz 16.12.)
KEYS_EN = [
    ("▲ ▼", "Change channel"),
    ("◀", "Channel list – ◀ again: groups, again: menu"),
    ("OK", "Back to the last channel"),
    ("OK long / Green / Menu key", "Quick menu"),
    ("▶ long", "What's on now? (show info)"),
    ("Yellow", "Search channel"),
    ("Blue", "Settings"),
    ("Back", "Close window – one step back"),
]
KEYS_TR = [
    ("▲ ▼", "Kanal değiştir"),
    ("◀", "Kanal listesi – tekrar ◀: gruplar, bir daha: menü"),
    ("OK", "Son kanala dön"),
    ("Uzun OK / Yeşil / Menü tuşu", "Hızlı menü"),
    ("Uzun ▶", "Şu an ne var? (program bilgisi)"),
    ("Sarı", "Kanal ara"),
    ("Mavi", "Ayarlar"),
    ("Geri", "Pencereyi kapat – bir adım geri"),
]
CHAPTERS_EN = [
    ("Getting started", [
        ("erster-start", "The very first start", [
            "On the first start the settings open.",
            "Move through the list with ▲ ▼, OK selects. On phone and tablet you simply tap.",
        ]),
        ("handy-qr", "Enter the playlist with your phone", [
            "Choose “Playlists” on the left, then “Start phone input”.",
            "Scan the QR code with your phone camera and tap the link.",
            "Phone and TV must be in the same Wi-Fi.",
        ]),
        ("handy-seite", "This is how it looks on the phone", [
            "Paste the playlist link from your provider and tap “Send”.",
            "A few seconds later the channels are on the TV.",
        ]),
    ]),
    ("Watching TV", [
        ("fernsehen", "Watching TV", [
            "At the bottom the info bar shows channel, show and – in green – what's next.",
            "▲ ▼ changes the channel. You can also type the number.",
            "Phone/tablet: swiping up or down changes the channel, tapping once shows the buttons.",
        ]),
        ("senderliste", "Channel list and groups", [
            "◀ opens the channel list, ◀ again the groups (e.g. German, Sports, Turkish).",
            "OK switches. OK long on a channel: favourite, hide, search channel.",
        ]),
        ("menue", "The menu", [
            "◀ once more: movies, series, search, Discover, football today, SkorText, settings and “Quit app”.",
        ]),
        ("schnellmenue", "The quick menu", [
            "OK long (or the green key) opens a bar at the bottom.",
            "Top: audio, volume, picture, football, Multi-View. Bottom “Go to”: search channel, Discover, movies, series, settings.",
            "Your own order: OK long on a tile, move it with ◀ ▶, OK drops it. Past the right end = under “More …”.",
        ]),
        ("suche", "Search channel", [
            "Yellow key or “Search channel” in the quick menu. Type a few letters – OK switches.",
            "The list stays open, so you can flick through the results. Back closes it.",
        ]),
        ("multiview", "Multi-View: several channels at once", [
            "Choose “Multi-View” in the quick menu. ◀ ▶ selects a picture, OK searches a channel for it.",
            "Back ends Multi-View – the chosen channel keeps playing.",
        ]),
    ]),
    ("Discover – search by topic", [
        ("entdecken", "Movies, series and shows for any topic", [
            "Open: “Discover” at the bottom of the quick menu, “Discover” in the menu, or the “Discover” row in movies & series.",
            "Type any topic – any word, e.g. “time travel”, “bank robbery” or “pirates”. There are no presets.",
            "The app searches titles, descriptions and also the internet for movies and series about the topic – and only shows those in your lists.",
            "The results are in rows: documentaries, on TV, movies, series. The percentage shows how well it fits.",
            "▲ ▼ changes the row, ◀ ▶ moves within the row. At the end of a row “More ›” shows 40 more results.",
            "OK on a movie opens the details. Back brings you exactly to where you were. Back again closes Discover.",
            "Adult content only if you choose “Adults: on” at the top.",
            "Private: there is no search history and no suggestions. Nothing you type is saved anywhere.",
        ]),
    ]),
    ("Movies & series", [
        ("filme", "Choosing movies", [
            "Choose “Movies” or “Series” in the menu. Categories on the left, covers on the right.",
            "At the very top: search, Discover and sort (as the provider, newest first or best rated).",
            "When searching, it says if there are also results in series (or movies) – one press switches there.",
        ]),
        ("film-details", "Playing a movie", [
            "Plot, length, rating. “Play” starts – or continues where you stopped.",
            "Trailer, remember (watch list) and download.",
            "At the bottom “Similar movies” with the same main topics – OK opens them.",
        ]),
    ]),
    ("Football", [
        ("fussball", "Football today", [
            "“Football today” in the menu: all of today's matches with time and league.",
            "OK on a match shows the channels from your list that broadcast it.",
        ]),
        ("liveticker-tor", "Live ticker", [
            "When a goal is scored in a big match, a short alert appears.",
            "Professional and national teams only – no U21 or youth matches of clubs.",
        ]),
        ("liveticker-spiel", "Match details", [
            "OK while the goal is shown: score, minute, scorers and red cards – each on the side of the team.",
        ]),
        ("einst-fussball", "Switching on and off", [
            "Settings → Football: “Today's matches”, “SkorText” and “Live ticker” – each on its own.",
            "What is off also disappears from the menu and quick menu.",
        ]),
    ]),
    ("Settings", [
        ("einst-start", "Overview", [
            "On the left the areas in three groups: content, controls & display, security & system.",
            "Normally only the essentials are shown. Technical options only appear with “Advanced settings” at the very bottom.",
            "Can't find it? “Search” at the very top – type e.g. “PIN” and the app shows where it is.",
        ]),
        ("einst-playlists", "Playlists", ["Add playlists (also with your phone), change, reload, remote help."]),
        ("einst-listen", "Edit lists", ["Show hidden channels, groups and categories again, sort the channel list."]),
        ("einst-live-tv", "Live TV", ["Favourites with their own number (1, 2, 3 …), recently watched, TV guide."]),
        ("einst-filme-serien", "Movies & series", ["Continue watching, history, watch list and trailers."]),
        ("einst-startbereich", "Start", ["What the app starts with (live TV right away or the choice first) and autostart when switched on."]),
        ("einst-fernbedienung", "Remote control", ["Zapping, info bar when switching – advanced: assign keys yourself."]),
        ("einst-bild-ton", "Picture & sound", ["Aspect ratio and subtitles. Picture quality and 50/60 Hz follow your device."]),
        ("einst-aussehen", "Look", ["Language (Deutsch · English · Türkçe), style and colours of the app."]),
        ("einst-pin-kinderschutz", "PIN & parental control", [
            "Switch on the PIN prompt (start PIN 0000, changeable there), lock channels and groups, adult filter.",
        ]),
        ("einst-sichern", "Backup & restore", ["Back up all settings – with the code you bring everything to another device."]),
        ("einst-system", "System & Info", ["App update, this guide, explainer videos, version."]),
    ]),
    ("App update", [
        ("einst-system", "Installing a new version", [
            "Settings → System & Info → App update. If a new version is there, the app loads it and asks “Install”.",
            "Your playlists, favourites and settings are kept.",
            "If the installation doesn't work (the picture goes black briefly, the old version stays): usually the storage is full. Delete unused apps or clear their cache and try again.",
            "Or open this address with the “Downloader” app: github.com/Postmen1971/Aze-iptv-Player-/releases/latest – or enter the Downloader code 8774889.",
        ]),
    ]),
]
CHAPTERS_TR = [
    ("Başlarken", [
        ("erster-start", "İlk açılış", [
            "İlk açılışta ayarlar açılır.",
            "▲ ▼ ile listede gezersin, OK seçer. Telefonda ve tablette sadece dokunursun.",
        ]),
        ("handy-qr", "Listeyi telefonla gir", [
            "Solda „Listeler“i, sonra „Telefon girişini başlat“ı seç.",
            "QR kodu telefon kamerasıyla okut ve linke dokun.",
            "Telefon ve TV aynı Wi-Fi ağında olmalı.",
        ]),
        ("handy-seite", "Telefonda böyle görünür", [
            "Sağlayıcının liste linkini yapıştır ve „Gönder“e dokun.",
            "Birkaç saniye sonra kanallar TV'de.",
        ]),
    ]),
    ("TV izleme", [
        ("fernsehen", "TV izle", [
            "Altta bilgi çubuğu kanalı, programı ve yeşil renkte sonra ne geleceğini gösterir.",
            "▲ ▼ kanalı değiştirir. Numarayı da yazabilirsin.",
            "Telefon/tablet: yukarı ya da aşağı kaydırmak kanalı değiştirir, bir kez dokunmak düğmeleri gösterir.",
        ]),
        ("senderliste", "Kanal listesi ve gruplar", [
            "◀ kanal listesini, tekrar ◀ grupları açar (ör. Almanca, Spor, Türkçe).",
            "OK kanalı değiştirir. Bir kanalda uzun OK: favori, gizle, kanal ara.",
        ]),
        ("menue", "Menü", [
            "Bir kez daha ◀: filmler, diziler, arama, Keşfet, bugünkü maçlar, SkorText, ayarlar ve „Uygulamadan çık“.",
        ]),
        ("schnellmenue", "Hızlı menü", [
            "Uzun OK (ya da yeşil tuş) altta bir çubuk açar.",
            "Üstte: ses, ses seviyesi, görüntü, futbol, Multi-View. Altta „Geç“: kanal ara, Keşfet, filmler, diziler, ayarlar.",
            "Kendi sıran: bir kutucukta uzun OK, ◀ ▶ ile taşı, OK bırakır. Sağ uçtan öteye = „Daha fazla …“ altına.",
        ]),
        ("suche", "Kanal ara", [
            "Sarı tuş ya da hızlı menüde „Kanal ara“. Birkaç harf yaz – OK kanalı değiştirir.",
            "Liste açık kalır, böylece sonuçlar arasında gezebilirsin. Geri kapatır.",
        ]),
        ("multiview", "Multi-View: aynı anda birden fazla kanal", [
            "Hızlı menüde „Multi-View“yu seç. ◀ ▶ bir görüntü seçer, OK onun için kanal arar.",
            "Geri Multi-View'u bitirir – seçilen kanal oynamaya devam eder.",
        ]),
    ]),
    ("Keşfet – konuya göre ara", [
        ("entdecken", "Her konuya filmler, diziler ve programlar", [
            "Aç: hızlı menünün altında „Keşfet“, menüde „Keşfet“ ya da filmler ve dizilerde „Keşfet“ satırı.",
            "Herhangi bir konu yaz – herhangi bir kelime, ör. „zaman yolculuğu“, „banka soygunu“ ya da „korsanlar“. Hazır seçenek yok.",
            "Uygulama başlıklarda, açıklamalarda ve ayrıca internette o konuya ait filmleri ve dizileri arar – ve sadece listelerinde olanları gösterir.",
            "Sonuçlar satırlar hâlinde: belgeseller, TV'de, filmler, diziler. Yüzde ne kadar uyduğunu gösterir.",
            "▲ ▼ satırı değiştirir, ◀ ▶ satırda gezer. Satırın sonunda „Daha fazla ›“ 40 sonuç daha gösterir.",
            "Bir filmde OK ayrıntıları açar. Geri seni tam olarak kaldığın yere getirir. Tekrar Geri Keşfet'i kapatır.",
            "Yetişkin içerik sadece üstte „Yetişkin: açık“ı seçersen.",
            "Gizli: arama geçmişi ve öneri yok. Yazdığın hiçbir yere kaydedilmez.",
        ]),
    ]),
    ("Filmler ve diziler", [
        ("filme", "Film seç", [
            "Menüde „Filmler“ ya da „Diziler“i seç. Solda kategoriler, sağda kapaklar.",
            "En üstte: arama, Keşfet ve sıralama (sağlayıcıdaki gibi, en yeniler önce ya da en yüksek puan).",
            "Aramada dizilerde (ya da filmlerde) de sonuç varsa yazar – tek tuşla oraya geçersin.",
        ]),
        ("film-details", "Film oynat", [
            "Konu, süre, puan. „Oynat“ başlatır – ya da kaldığın yerden devam eder.",
            "Fragman, listeye ekle (izleme listesi) ve indir.",
            "Altta aynı ana konulara sahip „Benzer filmler“ – OK onları açar.",
        ]),
    ]),
    ("Futbol", [
        ("fussball", "Bugünkü maçlar", [
            "Menüde „Bugünkü maçlar“: günün tüm maçları saat ve lig bilgisiyle.",
            "Bir maçta OK, onu yayınlayan listendeki kanalları gösterir.",
        ]),
        ("liveticker-tor", "Canlı skor", [
            "Büyük bir maçta gol olursa kısa bir bildirim çıkar.",
            "Sadece profesyonel takımlar ve milli takımlar – kulüplerin U21 ya da gençlik maçları yok.",
        ]),
        ("liveticker-spiel", "Maç ayrıntıları", [
            "Gol gösterilirken OK: skor, dakika, golcüler ve kırmızı kartlar – her biri takımın tarafında.",
        ]),
        ("einst-fussball", "Açma ve kapatma", [
            "Ayarlar → Futbol: „Bugünkü maçlar“, „SkorText“ ve „Canlı skor“ – her biri ayrı.",
            "Kapalı olan menüden ve hızlı menüden de kaybolur.",
        ]),
    ]),
    ("Ayarlar", [
        ("einst-start", "Genel bakış", [
            "Solda üç grupta bölümler: içerik, kullanım ve görünüm, güvenlik ve sistem.",
            "Normalde sadece en önemliler görünür. Teknik seçenekler ancak en alttaki „Gelişmiş ayarlar“ ile çıkar.",
            "Bulamadın mı? En üstte „Ara“ – ör. „PIN“ yaz, uygulama nerede olduğunu gösterir.",
        ]),
        ("einst-playlists", "Listeler", ["Liste ekle (telefonla da), değiştir, yeniden yükle, uzaktan yardım."]),
        ("einst-listen", "Listeleri düzenle", ["Gizli kanalları, grupları ve kategorileri yeniden göster, kanal listesini sırala."]),
        ("einst-live-tv", "Canlı TV", ["Kendi numaralı favoriler (1, 2, 3 …), son izlenenler, yayın akışı."]),
        ("einst-filme-serien", "Filmler ve diziler", ["İzlemeye devam, geçmiş, izleme listesi ve fragmanlar."]),
        ("einst-startbereich", "Başlangıç", ["Uygulama neyle başlar (hemen canlı TV ya da önce seçim) ve cihaz açılınca otomatik başlatma."]),
        ("einst-fernbedienung", "Kumanda", ["Kanal geçişi, geçişte bilgi çubuğu – gelişmiş: tuşları kendin ata."]),
        ("einst-bild-ton", "Görüntü ve ses", ["Görüntü formatı ve altyazı. Görüntü kalitesi ve 50/60 Hz cihazına uyar."]),
        ("einst-aussehen", "Görünüm", ["Dil (Deutsch · English · Türkçe), uygulamanın stili ve renkleri."]),
        ("einst-pin-kinderschutz", "PIN ve çocuk koruması", [
            "PIN sorgusunu aç (başlangıç PIN'i 0000, orada değiştirilebilir), kanalları ve grupları kilitle, yetişkin filtresi.",
        ]),
        ("einst-sichern", "Yedekle ve geri yükle", ["Tüm ayarları yedekle – kodla her şeyi başka bir cihaza taşırsın."]),
        ("einst-system", "Sistem ve Bilgi", ["Uygulama güncellemesi, bu kılavuz, açıklama videoları, sürüm."]),
    ]),
    ("Uygulama güncellemesi", [
        ("einst-system", "Yeni sürüm yükle", [
            "Ayarlar → Sistem ve Bilgi → Uygulama güncellemesi. Yeni sürüm varsa uygulama onu indirir ve „Yükle“ diye sorar.",
            "Listelerin, favorilerin ve ayarların korunur.",
            "Kurulum olmazsa (görüntü kısa siyah olur, eski sürüm kalır): çoğu zaman depolama doludur. Kullanmadığın uygulamaları sil ya da önbelleklerini temizle ve tekrar dene.",
            "Ya da „Downloader“ uygulamasıyla şu adresi aç: github.com/Postmen1971/Aze-iptv-Player-/releases/latest – ya da Downloader kodu 8774889'u gir.",
        ]),
    ]),
]

# ausführliche Schritt-für-Schritt-Texte (Aziz 21.12.) – ersetzen die kurzen Kapitel oben
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from guide_texts import CHAPTERS, CHAPTERS_EN, CHAPTERS_TR  # noqa: E402

TOC_WORD = {"de": ("Inhalt", "nach oben"), "en": ("Contents", "back to top"), "tr": ("İçindekiler", "yukarı")}

# Seiten je Sprache: Datei, Titel, Untertitel, Tasten, Kapitel, Fußzeile
LANGS = [
    ("de", "index.html", "Aze-IPTV – Anleitung", "Schritt für Schritt erklärt, mit Bildern aus der echten App. Tippe im Inhalt auf ein Thema.",
     "Die wichtigsten Tasten", "Tasten", KEYS, CHAPTERS, "Fragen? In der App unter Einstellungen → Hilfe gibt es auch Erklär-Videos."),
    ("en", "en.html", "Aze IPTV – Guide", "Explained step by step, with pictures from the real app. Tap a topic in the contents.",
     "The most important keys", "Keys", KEYS_EN, CHAPTERS_EN, "Questions? In the app under Settings → System & Info there are also explainer videos."),
    ("tr", "tr.html", "Aze IPTV – Kılavuz", "Adım adım anlatım, gerçek uygulamadan resimlerle. İçindekilerde bir konuya dokun.",
     "En önemli tuşlar", "Tuşlar", KEYS_TR, CHAPTERS_TR, "Sorular mı var? Uygulamada Ayarlar → Sistem ve Bilgi altında açıklama videoları da var."),
]
SWITCH = '<div class="langs"><a href="index.html"{de}>Deutsch</a><a href="en.html"{en}>English</a><a href="tr.html"{tr}>Türkçe</a></div>'

def page(lang, fname, title, sub, keys_h, keys_nav, keys, chapters, tip):
    sw = SWITCH.format(**{l: (' class="on"' if l == lang else '') for l in ("de", "en", "tr")})
    out = [f'<!doctype html><html lang="{lang}"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">',
           f'<title>{html.escape(title)}</title><style>' + CSS + LANG_CSS + '</style></head><body>',
           f'<header id="oben">{sw}<h1>{html.escape(title)}</h1><p>{html.escape(sub)}</p></header>']
    toc_h, up = TOC_WORD[lang]
    # Inhaltsverzeichnis: jedes Kapitel mit seinen Schritten, alles zum Antippen
    out.append(f'<nav class="toc"><h2>{html.escape(toc_h)}</h2><p class="keylink"><a href="#tasten">⌨ {html.escape(keys_h)}</a></p><ol class="chap">')
    for i, (chap, steps) in enumerate(chapters):
        out.append(f'<li><a href="#k{i}">{html.escape(chap)}</a><ol>' +
                   ''.join(f'<li><a href="#s{i}-{j}">{html.escape(st)}</a></li>' for j, (_, st, _) in enumerate(steps)) + '</ol></li>')
    out.append('</ol></nav><main>')
    out.append(f'<h2 id="tasten">{html.escape(keys_h)}</h2><table class="keys">' +
               ''.join(f'<tr><td>{html.escape(k)}</td><td>{html.escape(v)}</td></tr>' for k, v in keys) + '</table>')
    for i, (chap, steps) in enumerate(chapters):
        out.append(f'<h2 id="k{i}"><span class="no">{i + 1}</span> {html.escape(chap)}</h2>')
        for j, (img, stitle, items) in enumerate(steps):
            # Bilder in der Sprache der Seite (img/en/…), sonst die deutschen
            f = f"img/{lang}/{img}.jpg" if lang != "de" and os.path.exists(os.path.join(ROOT, f"img/{lang}/{img}.jpg")) else f"img/{img}.jpg"
            has = os.path.exists(os.path.join(ROOT, f))
            out.append(f'<section class="step" id="s{i}-{j}">')
            if has:
                cls = ' class="phone"' if img == "handy-seite" else ''
                out.append(f'<img{cls} src="{f}" alt="{html.escape(stitle)}" loading="lazy">')
            out.append(f'<div><h3><span class="no">{i + 1}.{j + 1}</span> {html.escape(stitle)}</h3><ol>' +
                       ''.join(f'<li>{html.escape(x)}</li>' for x in items) + f'</ol><a class="up" href="#oben">↑ {html.escape(up)}</a></div></section>')
    out.append(f'<p class="tip">{html.escape(tip)}</p></main></body></html>')
    with open(os.path.join(ROOT, fname), "w", encoding="utf-8") as fh:
        fh.write("\n".join(out))
    print("Anleitung gebaut:", os.path.join(ROOT, fname))

LANG_CSS = """
.toc{max-width:980px;margin:12px auto;padding:0 16px}.toc h2{margin:10px 0}
.toc ol.chap{background:var(--card);border:1px solid var(--line);border-radius:16px;padding:14px 18px 14px 40px;margin:0}
.toc ol.chap>li{margin:8px 0;font-weight:700}.toc ol ol{font-weight:400;padding-left:20px;margin:4px 0 10px}
.toc a{color:var(--text);text-decoration:none;background:none;border:0;padding:0;border-radius:0;font-size:inherit;font-weight:inherit}
.toc{display:block}.keylink{margin:0 0 10px}.keylink a{font-weight:700}.toc a:hover,.toc a:focus{color:var(--accent);text-decoration:underline}
.toc ol ol li{margin:3px 0}.toc ol ol a{color:var(--muted)}
.no{color:var(--accent);font-weight:800;margin-right:4px}
.up{display:inline-block;margin-top:10px;color:var(--muted);font-size:14px;text-decoration:none}
html{scroll-behavior:smooth}section.step,h2{scroll-margin-top:12px}
.langs{display:flex;gap:8px;justify-content:flex-end;margin-bottom:6px}
.langs a{color:var(--muted);text-decoration:none;border:1px solid var(--line);padding:4px 12px;border-radius:999px;font-size:14px;font-weight:600}
.langs a.on{color:var(--text);background:var(--card);border-color:var(--accent)}
"""

def main():
    os.makedirs(ROOT, exist_ok=True)
    for args in LANGS:
        page(*args)

if __name__ == "__main__":
    main()
