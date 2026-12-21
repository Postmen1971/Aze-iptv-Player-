"""Texte der Gebrauchsanweisung (Aziz 21.12.): Schritt für Schritt, kurz, mit Bildern, Deutsch · English · Türkçe.
Jeder Schritt: (Bildname ohne .jpg, Überschrift, [Schritte]). Fehlt ein Bild, steht der Schritt ohne Bild da."""

CHAPTERS = [
    ("Los geht's", [
        ("sprache", "Sprache wählen", [
            "Beim allerersten Start fragt die App nach der Sprache: Deutsch, English oder Türkçe.",
            "Mit ◀ ▶ auswählen, OK bestätigt. Später änderbar unter Einstellungen → Aussehen.",
        ]),
        ("erster-start", "Die Einstellungen beim ersten Start", [
            "Danach öffnen sich die Einstellungen bei „Playlists“.",
            "▲ ▼ wandert durch die Liste, ▶ geht nach rechts in den Bereich, OK wählt aus.",
            "Handy und Tablet: einfach antippen.",
        ]),
    ]),
    ("Playlist laden", [
        ("playlist-m3u", "Mit einem M3U-Link", [
            "Unter „Playlist hinzufügen“ den Knopf „M3U-Link“ wählen.",
            "Bei „Name“ etwas Beliebiges eintragen, z. B. „Mein Anbieter“.",
            "Bei „M3U-Link (komplett)“ den ganzen Link vom Anbieter einfügen – er beginnt mit http://",
            "„Speichern und laden“ drücken. Nach kurzer Zeit sind die Sender da.",
        ]),
        ("playlist-xtream", "Mit Server und Login (Xtream)", [
            "Den Knopf „Server + Login“ wählen.",
            "Server-Adresse (z. B. http://server:port), Benutzer und Passwort vom Anbieter eintragen.",
            "„Speichern und laden“: Live-TV, Filme und Serien werden geladen.",
        ]),
        ("playlist-stalker", "Mit Portal und MAC (Stalker)", [
            "Den Knopf „Portal + MAC“ wählen.",
            "Portal-Adresse eintragen, meist endet sie auf /c/ – z. B. http://server:port/c/",
            "MAC-Adresse eintragen. Sie beginnt meist mit 00:1A:79: – die ersten Zeichen stehen schon da.",
            "„Speichern und laden“ drücken. Die MAC muss beim Anbieter freigeschaltet sein.",
        ]),
        ("handy-qr", "Bequemer: mit dem Handy eintippen", [
            "In „Playlists“ den Knopf „Handy-Eingabe starten“ wählen.",
            "Den QR-Code mit der Handy-Kamera scannen und den Link antippen.",
            "Handy und Fernseher müssen im selben WLAN sein.",
        ]),
        ("handy-seite", "So sieht es auf dem Handy aus", [
            "Art wählen (M3U, Login oder Portal), Daten einfügen und „Senden“ tippen.",
            "Ein paar Sekunden später ist die Playlist auf dem Fernseher.",
        ]),
        ("einst-playlists", "Playlists verwalten", [
            "Du kannst mehrere Playlists haben – die Sender aller Listen stehen in der Senderliste.",
            "Jede Playlist lässt sich neu laden, ändern, umbenennen oder löschen.",
            "„Fernhilfe“: Jemand anderes kann die Playlist für dich über das Internet eintragen.",
        ]),
    ]),
    ("Fernsehen", [
        ("fernsehen", "Fernsehen und Infoleiste", [
            "▲ ▼ schaltet um. Du kannst auch die Sendernummer eintippen.",
            "Beim Umschalten erscheint unten die Infoleiste: Nummer und Name des Senders, „LIVE“, Tonformat (z. B. AAC Stereo, Dolby Digital 5.1), Bildqualität (z. B. 1080p) und die Uhrzeit.",
            "Darunter die laufende Sendung mit Fortschrittsbalken und in Grün, was danach kommt.",
            "OK springt zurück zum vorherigen Sender. ▶ lang zeigt die ausführliche Sendungsinfo.",
            "Handy/Tablet: nach oben oder unten wischen schaltet um, einmal tippen zeigt die Knöpfe.",
        ]),
        ("senderliste", "Die Senderliste", [
            "◀ öffnet die Senderliste. ▲ ▼ wählt, OK schaltet um – die Liste bleibt dabei offen.",
            "Neben jedem Sender steht, was gerade läuft.",
            "OK lang auf einem Sender: als Favorit merken, ausblenden oder Sender suchen.",
            "Zurück oder ▶ schließt die Liste.",
        ]),
        ("gruppen", "Die Gruppenliste", [
            "In der Senderliste noch einmal ◀: die Gruppen, z. B. Favoriten, Zuletzt gesehen, Deutsch, Sport, Türkisch.",
            "OK auf eine Gruppe: Die Senderliste zeigt nur noch diese Gruppe.",
            "Gruppen mehrerer Playlists stehen untereinander und lassen sich auf- und zuklappen.",
        ]),
        ("menue", "Das Menü", [
            "In den Gruppen noch einmal ◀: das Menü.",
            "Dort: Filme, Serien, Suchen, Entdecken, Fußball heute, SkorText, Einstellungen und „App beenden“.",
        ]),
        ("schnellmenue", "Das Schnellmenü", [
            "OK lang (oder die grüne Taste) öffnet unten eine Leiste.",
            "Oben: Ton (Tonspur), Lautstärke, Bild, Fußball, Liveticker an/aus, Spiele heute, Multi-View und „Mehr …“.",
            "Unten „Wechseln zu“: Sender suchen, Entdecken, Filme, Serien, Einstellungen.",
            "Eigene Reihenfolge: OK lang auf eine Kachel, mit ◀ ▶ verschieben, OK legt ab. Über das rechte Ende hinaus = unter „Mehr …“.",
        ]),
        ("suche", "Sender suchen", [
            "Gelbe Taste oder im Schnellmenü „Sender suchen“.",
            "Ein paar Buchstaben tippen – die Treffer erscheinen sofort.",
            "OK schaltet um, die Liste bleibt offen: So kannst du die Treffer durchschalten. Zurück schließt sie.",
        ]),
        ("multiview", "Multi-View: mehrere Sender gleichzeitig", [
            "Im Schnellmenü „Multi-View“ wählen.",
            "◀ ▶ wählt ein Bild, OK sucht einen Sender dafür.",
            "Zurück beendet Multi-View – der gewählte Sender läuft weiter.",
        ]),
    ]),
    ("Live-TV sortieren und aufräumen", [
        ("editor", "Senderliste verwalten", [
            "Einstellungen → Listen bearbeiten → „Senderliste verwalten“.",
            "Links die Kategorien (Gruppen), rechts die Sender der gewählten Kategorie. ◀ ▶ wechselt zwischen beiden Seiten.",
            "OK blendet eine Kategorie oder einen Sender ein bzw. aus.",
            "Menü-Taste: Kategorie umbenennen. „Zurücksetzen“ holt den Originalzustand zurück.",
        ]),
        ("editor-sender", "Reihenfolge ändern", [
            "„Sortieren“ wählen.",
            "OK nimmt eine Kategorie oder einen Sender auf, ▲ ▼ verschiebt, OK legt ab.",
            "Fertig: „Sortieren beenden“ oder Zurück. Die neue Reihenfolge gilt sofort in der Senderliste.",
        ]),
        ("einst-live-tv", "Favoriten mit eigener Nummer", [
            "Einstellungen → Live-TV: Favoriten bekommen die Nummern 1, 2, 3 … – so sind deine Lieblingssender ganz vorne.",
            "Auch: „Zuletzt gesehen“ und die Programmzeitschrift.",
        ]),
    ]),
    ("Filme & Serien", [
        ("filme", "Die Filmliste", [
            "Im Menü oder Schnellmenü „Filme“ wählen.",
            "Links die Kategorien, rechts die Cover. ▲ ▼ ◀ ▶ bewegt die Markierung, OK öffnet den Film.",
            "Oben in der Liste: Filme suchen, Entdecken, Sortieren (wie beim Anbieter, Neueste zuerst, Beste Bewertung), Zuletzt gesehen und Neu hinzugefügt.",
        ]),
        ("film-suche", "Filme suchen", [
            "„Filme suchen“ wählen und ein paar Buchstaben eines Titels tippen.",
            "Gibt es den Titel auch bei den Serien, steht das dabei – ein Druck wechselt dorthin.",
        ]),
        ("film-details", "Film abspielen", [
            "Inhalt, Länge, Bewertung, Regie und Besetzung.",
            "„Abspielen“ startet – oder macht dort weiter, wo du aufgehört hast.",
            "„Trailer“ zeigt die Vorschau. „Vormerken“ legt den Film auf die Merkliste, „Herunterladen“ speichert ihn zum Schauen ohne Internet.",
            "Unten „Ähnliche Filme“ – OK öffnet sie. ▲ ▼ blättert zum nächsten Film.",
        ]),
        ("serien", "Die Serienliste", [
            "Im Menü „Serien“ wählen. Bedienung wie bei den Filmen.",
        ]),
        ("serie-details", "Staffeln und Folgen", [
            "OK auf eine Serie: oben die Staffeln, darunter die Folgen.",
            "OK auf eine Folge spielt sie ab. Die nächste Folge kommt danach von selbst.",
            "Bereits gesehene Folgen sind markiert – „Weiterschauen“ macht bei der letzten Folge weiter.",
        ]),
        ("einst-filme-serien", "Weiterschauen, Verlauf und Merkliste", [
            "Einstellungen → Filme & Serien: Weiterschauen, Verlauf, Merkliste und wie Trailer abgespielt werden.",
            "Hängt ein Trailer, kann er hier auch in der YouTube-App abgespielt werden.",
        ]),
    ]),
    ("Entdecken – nach Themen suchen", [
        ("entdecken", "Filme, Serien und Sendungen zu jedem Thema", [
            "Öffnen: im Schnellmenü „Entdecken“, im Menü „Entdecken“ oder in Filme & Serien die Zeile „Entdecken“.",
            "Ein Thema eintippen – irgendein Wort. Es gibt keine Vorgaben.",
            "Beim ersten Mal liest die App einmal alle Inhalte ein – das dauert etwas, die Prozente zeigen den Fortschritt.",
            "Die App sucht in Titeln, Beschreibungen und zusätzlich im Internet – und zeigt nur, was in deinen Listen ist.",
            "Die Treffer stehen in Reihen: Dokus, Im Fernsehen, Filme, Serien. Die Prozentzahl zeigt, wie gut es passt.",
            "▲ ▼ wechselt die Reihe, ◀ ▶ geht in der Reihe weiter. „Weiter ›“ am Ende zeigt mehr Treffer.",
            "OK öffnet die Details, Zurück bringt dich genau dorthin zurück.",
            "Erwachsenen-Inhalte nur, wenn du oben „Erwachsene: an“ wählst.",
            "Privat: kein Suchverlauf, keine Vorschläge. Was du eintippst, wird nirgends gespeichert.",
        ]),
    ]),
    ("Fußball", [
        ("fussball", "Fußball heute", [
            "Im Menü oder Schnellmenü „Fußball heute“ bzw. „Spiele heute“.",
            "Alle Spiele von heute, nach Uhrzeit sortiert, mit Liga. Laufende Spiele zeigen den Stand.",
            "▲ ▼ blättert durch die Spiele.",
        ]),
        ("fussball-sender", "Wo läuft das Spiel?", [
            "OK auf ein Spiel: die Sender aus deiner Liste, die es übertragen – OK schaltet direkt hin.",
            "OK lang: die Übersicht mit allen Sendern aus Programmzeitschrift und TV-Plan.",
            "Zurück bringt dich wieder genau zu dem Spiel, bei dem du warst.",
        ]),
        ("liveticker-tor", "Liveticker: Tore sofort sehen", [
            "Einschalten: im Schnellmenü die Kachel „Liveticker“ – OK schaltet an und aus.",
            "Fällt ein Tor, erscheint kurz eine Einblendung mit Liga, Minute und Stand – egal, was du gerade schaust.",
            "Nur Profi- und Nationalmannschaften, keine Jugendspiele von Vereinen.",
        ]),
        ("liveticker-spiel", "Spiel-Details", [
            "OK, solange das Tor eingeblendet ist: Stand, Minute, Torschützen und Rote Karten – jeweils auf der Seite der Mannschaft.",
            "„Schließen“ oder Zurück, und es geht weiter mit deinem Sender.",
        ]),
        ("skortext", "SkorText – Fußball wie früher im Videotext", [
            "Wofür? Alle Ergebnisse, Tabellen und Spielpläne auf einen Blick – schlicht und schnell wie die alten Videotext-Seiten im Fernsehen.",
            "Öffnen: im Menü „SkorText“ oder im Schnellmenü „Fußball“.",
            "Er liegt als Videotext-Seite über dem laufenden Programm. Mit den Pfeiltasten und OK wählst du Ligen und Seiten, die Farbtasten springen wie im Videotext, Zurück schließt.",
        ]),
        ("einst-fussball", "Ligen wählen und einstellen", [
            "Einstellungen → Fußball: „Spiele heute“, „SkorText“ und „Liveticker“ – jedes für sich.",
            "„Liveticker: Ligen“: hier wählst du, aus welchen Ligen Tore kommen – ab Werk die großen Ligen, dazu viele weitere europäische Ligen zum Einschalten.",
            "SkorText: Ergebnisse und Tabellen im Videotext-Stil.",
        ]),
    ]),
    ("Einstellungen", [
        ("pin", "PIN", [
            "Die Einstellungen sind mit einer PIN geschützt – ab Werk 0000.",
            "Ändern unter Einstellungen → PIN & Kinderschutz.",
        ]),
        ("einst-start", "Übersicht", [
            "Links die Bereiche in drei Gruppen: Inhalte, Bedienung & Anzeige, Sicherheit & System.",
            "Normal steht nur das Wichtigste da. Technik erscheint erst mit „Erweiterte Einstellungen“ ganz unten.",
            "Nicht gefunden? Ganz oben „Suchen“ – tippe z. B. „PIN“ und die App zeigt, wo es steht.",
        ]),
        ("einst-listen", "Listen bearbeiten", ["Ausgeblendete Sender, Gruppen und Kategorien wieder einblenden, Senderliste sortieren."]),
        ("einst-startbereich", "Start", ["Womit die App beginnt (gleich Live-TV oder erst die Auswahl) und Autostart beim Einschalten."]),
        ("einst-fernbedienung", "Fernbedienung", ["Zappen, Infoleiste beim Umschalten – erweitert: Tasten selbst belegen."]),
        ("einst-bild-ton", "Bild & Ton", ["Bildformat und Untertitel. Bildqualität und 50/60 Hz richten sich nach deinem Gerät."]),
        ("einst-aussehen", "Aussehen", ["Sprache (Deutsch · English · Türkçe), Stil und Farben der App, Reihenfolge des Schnellmenüs zurücksetzen."]),
        ("einst-pin-kinderschutz", "PIN & Kinderschutz", [
            "PIN-Abfrage einschalten und ändern, Sender und Gruppen sperren, Erwachsenen-Filter.",
        ]),
        ("einst-sichern", "Sichern & Wiederherstellen", ["Alle Einstellungen sichern – mit dem Code holst du alles auf ein anderes Gerät."]),
        ("einst-system", "System & Info", ["App-Update, diese Anleitung, Erklär-Videos, Version."]),
    ]),
    ("App-Update", [
        ("einst-system", "Neue Version installieren", [
            "Einstellungen → System & Info → App-Update. Ist eine neue Version da, lädt die App sie und fragt „Installieren“.",
            "Deine Playlists, Favoriten und Einstellungen bleiben erhalten.",
            "Klappt die Installation nicht: meist ist der Speicher voll. Ungenutzte Apps löschen oder deren Cache leeren und nochmal versuchen.",
            "Neu installieren: auf dem Fire TV mit der App „Downloader“ und dem Code 8774889.",
        ]),
    ]),
]

CHAPTERS_EN = [
    ("Getting started", [
        ("sprache", "Choose the language", [
            "On the very first start the app asks for the language: Deutsch, English or Türkçe.",
            "Pick with ◀ ▶, OK confirms. You can change it later under Settings → Look.",
        ]),
        ("erster-start", "Settings on the first start", [
            "Then the settings open at “Playlists”.",
            "▲ ▼ moves through the list, ▶ goes right into the section, OK selects.",
            "Phone and tablet: just tap.",
        ]),
    ]),
    ("Loading a playlist", [
        ("playlist-m3u", "With an M3U link", [
            "Under “Add playlist” choose the button “M3U link”.",
            "Enter any name, e.g. “My provider”.",
            "Paste the complete link from your provider into “M3U link (complete)” – it starts with http://",
            "Press “Save and load”. The channels appear shortly after.",
        ]),
        ("playlist-xtream", "With server and login (Xtream)", [
            "Choose the button “Server + login”.",
            "Enter the server address (e.g. http://server:port), user and password from your provider.",
            "“Save and load”: live TV, movies and series are loaded.",
        ]),
        ("playlist-stalker", "With portal and MAC (Stalker)", [
            "Choose the button “Portal + MAC”.",
            "Enter the portal address, it usually ends with /c/ – e.g. http://server:port/c/",
            "Enter the MAC address. It usually starts with 00:1A:79: – the first characters are already there.",
            "Press “Save and load”. The MAC must be activated by your provider.",
        ]),
        ("handy-qr", "Easier: type it on your phone", [
            "In “Playlists” choose “Start phone input”.",
            "Scan the QR code with your phone camera and tap the link.",
            "Phone and TV must be on the same Wi-Fi.",
        ]),
        ("handy-seite", "This is how it looks on the phone", [
            "Choose the type (M3U, login or portal), paste the details and tap “Send”.",
            "A few seconds later the playlist is on the TV.",
        ]),
        ("einst-playlists", "Managing playlists", [
            "You can have several playlists – the channels of all lists are in the channel list.",
            "Each playlist can be reloaded, changed, renamed or deleted.",
            "“Remote help”: someone else can enter the playlist for you over the internet.",
        ]),
    ]),
    ("Watching TV", [
        ("fernsehen", "Watching TV and the info bar", [
            "▲ ▼ changes the channel. You can also type the channel number.",
            "When switching, the info bar appears at the bottom: channel number and name, “LIVE”, audio format (e.g. AAC Stereo, Dolby Digital 5.1), picture quality (e.g. 1080p) and the time.",
            "Below it the current show with a progress bar and, in green, what comes next.",
            "OK jumps back to the previous channel. ▶ long shows the detailed show info.",
            "Phone/tablet: swipe up or down to switch, tap once to show the buttons.",
        ]),
        ("senderliste", "The channel list", [
            "◀ opens the channel list. ▲ ▼ selects, OK switches – the list stays open.",
            "Next to each channel you see what is on now.",
            "OK long on a channel: add to favourites, hide or search channel.",
            "Back or ▶ closes the list.",
        ]),
        ("gruppen", "The group list", [
            "In the channel list press ◀ again: the groups, e.g. Favourites, Recently watched, German, Sport, Turkish.",
            "OK on a group: the channel list shows only this group.",
            "Groups of several playlists are listed one below the other and can be expanded and collapsed.",
        ]),
        ("menue", "The menu", [
            "In the groups press ◀ once more: the menu.",
            "There: Movies, Series, Search, Discover, Football today, SkorText, Settings and “Exit app”.",
        ]),
        ("schnellmenue", "The quick menu", [
            "OK long (or the green key) opens a bar at the bottom.",
            "Top: Audio (track), Volume, Picture, Football, Live ticker on/off, Matches today, Multi-View and “More …”.",
            "Bottom “Go to”: Search channel, Discover, Movies, Series, Settings.",
            "Your own order: OK long on a tile, move with ◀ ▶, OK drops it. Past the right end = under “More …”.",
        ]),
        ("suche", "Searching a channel", [
            "Yellow key or “Search channel” in the quick menu.",
            "Type a few letters – the results appear at once.",
            "OK switches, the list stays open so you can zap through the results. Back closes it.",
        ]),
        ("multiview", "Multi-View: several channels at once", [
            "Choose “Multi-View” in the quick menu.",
            "◀ ▶ selects a picture, OK searches a channel for it.",
            "Back ends Multi-View – the selected channel keeps playing.",
        ]),
    ]),
    ("Sorting and tidying live TV", [
        ("editor", "Manage the channel list", [
            "Settings → Edit lists → “Manage channel list”.",
            "Left the categories (groups), right the channels of the selected category. ◀ ▶ switches sides.",
            "OK shows or hides a category or channel.",
            "Menu key: rename a category. “Reset” brings back the original.",
        ]),
        ("editor-sender", "Changing the order", [
            "Choose “Sort”.",
            "OK picks up a category or channel, ▲ ▼ moves it, OK drops it.",
            "Done: “Finish sorting” or Back. The new order applies to the channel list at once.",
        ]),
        ("einst-live-tv", "Favourites with their own number", [
            "Settings → Live TV: favourites get the numbers 1, 2, 3 … – so your favourite channels come first.",
            "Also: “Recently watched” and the TV guide.",
        ]),
    ]),
    ("Movies & series", [
        ("filme", "The movie list", [
            "Choose “Movies” in the menu or quick menu.",
            "Left the categories, right the covers. ▲ ▼ ◀ ▶ moves the highlight, OK opens the movie.",
            "At the top of the list: Search movies, Discover, Sort (as the provider, newest first, best rating), Recently watched and Recently added.",
        ]),
        ("film-suche", "Searching movies", [
            "Choose “Search movies” and type a few letters of a title.",
            "If the title also exists among the series, it says so – one press switches there.",
        ]),
        ("film-details", "Playing a movie", [
            "Plot, length, rating, director and cast.",
            "“Play” starts – or continues where you stopped.",
            "“Trailer” shows the preview. “Remember” puts it on your watch list, “Download” saves it for watching offline.",
            "At the bottom “Similar movies” – OK opens them. ▲ ▼ goes to the next movie.",
        ]),
        ("serien", "The series list", [
            "Choose “Series” in the menu. Works like the movies.",
        ]),
        ("serie-details", "Seasons and episodes", [
            "OK on a series: the seasons at the top, the episodes below.",
            "OK on an episode plays it. The next episode follows automatically.",
            "Watched episodes are marked – “Continue” resumes the last episode.",
        ]),
        ("einst-filme-serien", "Continue watching, history and watch list", [
            "Settings → Movies & series: continue watching, history, watch list and how trailers are played.",
            "If a trailer freezes, it can also be played in the YouTube app here.",
        ]),
    ]),
    ("Discover – search by topic", [
        ("entdecken", "Movies, series and shows for any topic", [
            "Open: “Discover” in the quick menu, in the menu or the “Discover” row in Movies & series.",
            "Type a topic – any word. There are no presets.",
            "The first time the app reads all content once – this takes a moment, the percentage shows the progress.",
            "The app searches titles, descriptions and also the internet – and shows only what is in your lists.",
            "Results are in rows: Documentaries, On TV, Movies, Series. The percentage shows how well it fits.",
            "▲ ▼ changes the row, ◀ ▶ moves along it. “More ›” at the end shows more results.",
            "OK opens the details, Back brings you right back.",
            "Adult content only if you choose “Adults: on” at the top.",
            "Private: no search history, no suggestions. What you type is not saved anywhere.",
        ]),
    ]),
    ("Football", [
        ("fussball", "Football today", [
            "“Football today” or “Matches today” in the menu or quick menu.",
            "All of today's matches sorted by time, with league. Live matches show the score.",
            "▲ ▼ scrolls through the matches.",
        ]),
        ("fussball-sender", "Where is the match on?", [
            "OK on a match: the channels in your list that show it – OK switches straight there.",
            "OK long: the overview with all channels from the TV guide and TV plan.",
            "Back takes you to exactly the match where you were.",
        ]),
        ("liveticker-tor", "Live ticker: see goals at once", [
            "Switch on: the “Live ticker” tile in the quick menu – OK turns it on and off.",
            "When a goal is scored, a short alert shows league, minute and score – whatever you are watching.",
            "Only professional and national teams, no youth matches of clubs.",
        ]),
        ("liveticker-spiel", "Match details", [
            "OK while the goal is shown: score, minute, scorers and red cards – each on the team's side.",
            "“Close” or Back, and your channel continues.",
        ]),
        ("skortext", "SkorText – football like the old teletext", [
            "What for? All results, tables and fixtures at a glance – plain and fast like the old teletext pages on TV.",
            "Open: “SkorText” in the menu or “Football” in the quick menu.",
            "It lies as a teletext page over the running programme. Arrow keys and OK pick leagues and pages, the colour keys jump like in teletext, Back closes.",
        ]),
        ("einst-fussball", "Choosing leagues and settings", [
            "Settings → Football: “Matches today”, “SkorText” and “Live ticker” – each on its own.",
            "“Live ticker: leagues”: choose which leagues send goals – by default the big leagues, plus many more European leagues to switch on.",
            "SkorText: results and tables in teletext style.",
        ]),
    ]),
    ("Settings", [
        ("pin", "PIN", [
            "The settings are protected by a PIN – 0000 by default.",
            "Change it under Settings → PIN & parental control.",
        ]),
        ("einst-start", "Overview", [
            "Left the sections in three groups: Content, Control & display, Security & system.",
            "Normally only the essentials are shown. Technical options appear with “Advanced settings” at the bottom.",
            "Can't find something? “Search” at the very top – type e.g. “PIN” and the app shows where it is.",
        ]),
        ("einst-listen", "Edit lists", ["Show hidden channels, groups and categories again, sort the channel list."]),
        ("einst-startbereich", "Start", ["What the app starts with (live TV right away or the selection first) and autostart when switching on."]),
        ("einst-fernbedienung", "Remote control", ["Zapping, info bar when switching – advanced: assign keys yourself."]),
        ("einst-bild-ton", "Picture & sound", ["Aspect ratio and subtitles. Picture quality and 50/60 Hz follow your device."]),
        ("einst-aussehen", "Look", ["Language (Deutsch · English · Türkçe), style and colours, reset the quick menu order."]),
        ("einst-pin-kinderschutz", "PIN & parental control", ["Turn on and change the PIN, lock channels and groups, adult filter."]),
        ("einst-sichern", "Backup & restore", ["Back up all settings – with the code you get everything onto another device."]),
        ("einst-system", "System & info", ["App update, this guide, explainer videos, version."]),
    ]),
    ("App update", [
        ("einst-system", "Installing a new version", [
            "Settings → System & info → App update. If there is a new version, the app downloads it and asks “Install”.",
            "Your playlists, favourites and settings are kept.",
            "If installing fails: usually the storage is full. Delete unused apps or clear their cache and try again.",
            "Fresh install: on Fire TV with the app “Downloader” and the code 8774889.",
        ]),
    ]),
]

CHAPTERS_TR = [
    ("Başlarken", [
        ("sprache", "Dil seçimi", [
            "İlk açılışta uygulama dili sorar: Deutsch, English veya Türkçe.",
            "◀ ▶ ile seç, OK onaylar. Sonradan Ayarlar → Görünüm altında değiştirilebilir.",
        ]),
        ("erster-start", "İlk açılışta ayarlar", [
            "Ardından ayarlar „Listeler“ bölümünde açılır.",
            "▲ ▼ listede gezinir, ▶ sağdaki bölüme geçer, OK seçer.",
            "Telefon ve tablet: sadece dokun.",
        ]),
    ]),
    ("Oynatma listesi yükleme", [
        ("playlist-m3u", "M3U bağlantısı ile", [
            "„Liste ekle“ altında „M3U linki“ düğmesini seç.",
            "İsim olarak istediğini yaz, ör. „Sağlayıcım“.",
            "„M3U linki (tam)“ alanına sağlayıcının verdiği bağlantının tamamını yapıştır – http:// ile başlar.",
            "„Kaydet ve yükle“ye bas. Kısa süre sonra kanallar gelir.",
        ]),
        ("playlist-xtream", "Sunucu ve giriş ile (Xtream)", [
            "„Sunucu + giriş“ düğmesini seç.",
            "Sunucu adresi (ör. http://server:port), kullanıcı adı ve şifreyi gir.",
            "„Kaydet ve yükle“: canlı TV, filmler ve diziler yüklenir.",
        ]),
        ("playlist-stalker", "Portal ve MAC ile (Stalker)", [
            "„Portal + MAC“ düğmesini seç.",
            "Portal adresini gir, genelde /c/ ile biter – ör. http://server:port/c/",
            "MAC adresini gir. Genelde 00:1A:79: ile başlar – ilk karakterler zaten yazılı.",
            "„Kaydet ve yükle“ye bas. MAC sağlayıcı tarafından etkinleştirilmiş olmalı.",
        ]),
        ("handy-qr", "Daha kolay: telefonla yaz", [
            "„Listeler“de „Telefon girişini başlat“ı seç.",
            "QR kodunu telefon kamerasıyla tara ve bağlantıya dokun.",
            "Telefon ve TV aynı Wi-Fi ağında olmalı.",
        ]),
        ("handy-seite", "Telefonda böyle görünür", [
            "Türü seç (M3U, giriş veya portal), bilgileri yapıştır ve „Gönder“e dokun.",
            "Birkaç saniye sonra liste TV'de.",
        ]),
        ("einst-playlists", "Listeleri yönetme", [
            "Birden fazla liste olabilir – tüm listelerin kanalları kanal listesinde.",
            "Her liste yeniden yüklenebilir, değiştirilebilir, yeniden adlandırılabilir veya silinebilir.",
            "„Uzaktan yardım“: başka biri listeyi internet üzerinden senin için girebilir.",
        ]),
    ]),
    ("TV izleme", [
        ("fernsehen", "TV izleme ve bilgi çubuğu", [
            "▲ ▼ kanal değiştirir. Kanal numarasını da yazabilirsin.",
            "Kanal değişince altta bilgi çubuğu çıkar: kanal numarası ve adı, „CANLI“, ses formatı (ör. AAC Stereo, Dolby Digital 5.1), görüntü kalitesi (ör. 1080p) ve saat.",
            "Altında ilerleme çubuğuyla şu anki program ve yeşil renkte sonraki program.",
            "OK önceki kanala döner. Uzun ▶ ayrıntılı program bilgisini gösterir.",
            "Telefon/tablet: yukarı veya aşağı kaydırarak kanal değiştir, bir dokunuş düğmeleri gösterir.",
        ]),
        ("senderliste", "Kanal listesi", [
            "◀ kanal listesini açar. ▲ ▼ seçer, OK geçer – liste açık kalır.",
            "Her kanalın yanında şu an ne olduğu yazar.",
            "Bir kanalda uzun OK: favorilere ekle, gizle veya kanal ara.",
            "Geri veya ▶ listeyi kapatır.",
        ]),
        ("gruppen", "Grup listesi", [
            "Kanal listesinde tekrar ◀: gruplar, ör. Favoriler, Son izlenenler, Almanca, Spor, Türkçe.",
            "Bir grupta OK: kanal listesi sadece bu grubu gösterir.",
            "Birden fazla listenin grupları alt alta durur, açılıp kapatılabilir.",
        ]),
        ("menue", "Menü", [
            "Gruplarda bir kez daha ◀: menü.",
            "Orada: Filmler, Diziler, Ara, Keşfet, Bugünkü maçlar, SkorText, Ayarlar ve „Uygulamadan çık“.",
        ]),
        ("schnellmenue", "Hızlı menü", [
            "Uzun OK (veya yeşil tuş) altta bir çubuk açar.",
            "Üstte: Ses (ses kanalı), Ses düzeyi, Görüntü, Futbol, Canlı skor aç/kapat, Bugünkü maçlar, Multi-View ve „Daha fazla …“.",
            "Altta „Geç“: Kanal ara, Keşfet, Filmler, Diziler, Ayarlar.",
            "Kendi sıran: bir kutucukta uzun OK, ◀ ▶ ile taşı, OK bırakır. Sağ uçtan öteye = „Daha fazla …“ altına.",
        ]),
        ("suche", "Kanal arama", [
            "Sarı tuş veya hızlı menüde „Kanal ara“.",
            "Birkaç harf yaz – sonuçlar hemen çıkar.",
            "OK geçer, liste açık kalır: sonuçlar arasında gezinebilirsin. Geri kapatır.",
        ]),
        ("multiview", "Multi-View: aynı anda birden fazla kanal", [
            "Hızlı menüde „Multi-View“ seç.",
            "◀ ▶ bir görüntü seçer, OK onun için kanal arar.",
            "Geri Multi-View'i bitirir – seçili kanal oynamaya devam eder.",
        ]),
    ]),
    ("Canlı TV'yi sıralama ve düzenleme", [
        ("editor", "Kanal listesini yönet", [
            "Ayarlar → Listeleri düzenle → „Kanal listesini yönet“.",
            "Solda kategoriler (gruplar), sağda seçili kategorinin kanalları. ◀ ▶ taraf değiştirir.",
            "OK bir kategoriyi veya kanalı gösterir ya da gizler.",
            "Menü tuşu: kategoriyi yeniden adlandır. „Sıfırla“ orijinal hali geri getirir.",
        ]),
        ("editor-sender", "Sırayı değiştirme", [
            "„Sırala“yı seç.",
            "OK bir kategoriyi veya kanalı alır, ▲ ▼ taşır, OK bırakır.",
            "Bitti: „Sıralamayı bitir“ veya Geri. Yeni sıra kanal listesinde hemen geçerli.",
        ]),
        ("einst-live-tv", "Kendi numarasıyla favoriler", [
            "Ayarlar → Canlı TV: favoriler 1, 2, 3 … numaralarını alır – sevdiğin kanallar en önde.",
            "Ayrıca: „Son izlenenler“ ve yayın akışı.",
        ]),
    ]),
    ("Filmler ve diziler", [
        ("filme", "Film listesi", [
            "Menüde veya hızlı menüde „Filmler“i seç.",
            "Solda kategoriler, sağda kapaklar. ▲ ▼ ◀ ▶ işareti hareket ettirir, OK filmi açar.",
            "Listenin üstünde: Film ara, Keşfet, Sırala (sağlayıcı gibi, en yeni, en iyi puan), Son izlenenler ve Yeni eklenenler.",
        ]),
        ("film-suche", "Film arama", [
            "„Film ara“yı seç ve bir başlığın birkaç harfini yaz.",
            "Başlık dizilerde de varsa yazar – tek basış oraya geçer.",
        ]),
        ("film-details", "Film oynatma", [
            "Konu, süre, puan, yönetmen ve oyuncular.",
            "„Oynat“ başlatır – veya kaldığın yerden devam eder.",
            "„Fragman“ önizlemeyi gösterir. „Listeye ekle“ listeye ekler, „İndir“ internetsiz izlemek için kaydeder.",
            "Altta „Benzer filmler“ – OK açar. ▲ ▼ sonraki filme geçer.",
        ]),
        ("serien", "Dizi listesi", [
            "Menüde „Diziler“i seç. Kullanımı filmlerle aynı.",
        ]),
        ("serie-details", "Sezonlar ve bölümler", [
            "Bir dizide OK: üstte sezonlar, altta bölümler.",
            "Bir bölümde OK oynatır. Sonraki bölüm kendiliğinden gelir.",
            "İzlenen bölümler işaretli – „İzlemeye devam“ son bölümden devam eder.",
        ]),
        ("einst-filme-serien", "Devam et, geçmiş ve izleme listesi", [
            "Ayarlar → Filmler ve diziler: devam et, geçmiş, izleme listesi ve fragmanların nasıl oynatılacağı.",
            "Fragman donarsa burada YouTube uygulamasında oynatılabilir.",
        ]),
    ]),
    ("Keşfet – konuya göre ara", [
        ("entdecken", "Her konuya film, dizi ve program", [
            "Açmak için: hızlı menüde „Keşfet“, menüde „Keşfet“ veya Filmler ve dizilerde „Keşfet“ satırı.",
            "Bir konu yaz – herhangi bir kelime. Hazır seçenek yok.",
            "İlk seferde uygulama tüm içeriği bir kez okur – biraz sürer, yüzde ilerlemeyi gösterir.",
            "Uygulama başlıklarda, açıklamalarda ve internette arar – sadece listelerindekini gösterir.",
            "Sonuçlar satırlarda: Belgeseller, TV'de, Filmler, Diziler. Yüzde ne kadar uyduğunu gösterir.",
            "▲ ▼ satır değiştirir, ◀ ▶ satırda ilerler. Sondaki „Daha fazla ›“ daha fazla sonuç gösterir.",
            "OK ayrıntıları açar, Geri tam olarak oraya döndürür.",
            "Yetişkin içerik sadece üstte „Yetişkin: açık“ seçilirse.",
            "Gizli: arama geçmişi yok, öneri yok. Yazdığın hiçbir yere kaydedilmez.",
        ]),
    ]),
    ("Futbol", [
        ("fussball", "Bugünkü maçlar", [
            "Menüde veya hızlı menüde „Bugünkü maçlar“.",
            "Bugünün tüm maçları saate göre sıralı, ligiyle. Canlı maçlar skoru gösterir.",
            "▲ ▼ maçlar arasında gezinir.",
        ]),
        ("fussball-sender", "Maç hangi kanalda?", [
            "Bir maçta OK: listende maçı veren kanallar – OK doğrudan geçer.",
            "Uzun OK: yayın akışı ve TV planından tüm kanallarla genel bakış.",
            "Geri seni tam olarak bulunduğun maça döndürür.",
        ]),
        ("liveticker-tor", "Canlı skor: golleri hemen gör", [
            "Açmak için: hızlı menüde „Canlı skor“ kutucuğu – OK açar ve kapatır.",
            "Gol olunca kısa bir bildirim lig, dakika ve skoru gösterir – ne izlersen izle.",
            "Sadece profesyonel ve milli takımlar, kulüplerin gençlik maçları yok.",
        ]),
        ("liveticker-spiel", "Maç ayrıntıları", [
            "Gol gösterilirken OK: skor, dakika, golcüler ve kırmızı kartlar – her biri kendi takımının tarafında.",
            "„Kapat“ veya Geri, ve kanalın devam eder.",
        ]),
        ("skortext", "SkorText – eski teletekst gibi futbol", [
            "Ne işe yarar? Tüm sonuçlar, puan durumları ve fikstürler tek bakışta – eskiden TV'deki teletekst sayfaları gibi sade ve hızlı.",
            "Açmak için: menüde „SkorText“ veya hızlı menüde „Futbol“.",
            "Çalışan programın üzerinde teletekst sayfası olarak durur. Ok tuşları ve OK ile lig ve sayfa seçilir, renkli tuşlar teletekstteki gibi atlar, Geri kapatır.",
        ]),
        ("einst-fussball", "Lig seçimi ve ayarlar", [
            "Ayarlar → Futbol: „Bugünkü maçlar“, „SkorText“ ve „Canlı skor“ – her biri ayrı.",
            "„Canlı skor: ligler“: hangi liglerden gol geleceğini seç – varsayılan büyük ligler, ayrıca açılabilen birçok Avrupa ligi.",
            "SkorText: teletekst tarzında sonuçlar ve puan durumları.",
        ]),
    ]),
    ("Ayarlar", [
        ("pin", "PIN", [
            "Ayarlar bir PIN ile korunur – varsayılan 0000.",
            "Ayarlar → PIN ve çocuk koruması altında değiştirilebilir.",
        ]),
        ("einst-start", "Genel bakış", [
            "Solda bölümler üç grupta: İçerik, Kullanım ve görünüm, Güvenlik ve sistem.",
            "Normalde sadece önemli olanlar görünür. Teknik ayarlar en alttaki „Gelişmiş ayarlar“ ile çıkar.",
            "Bulamadın mı? En üstte „Ara“ – ör. „PIN“ yaz, uygulama nerede olduğunu gösterir.",
        ]),
        ("einst-listen", "Listeleri düzenle", ["Gizlenen kanalları, grupları ve kategorileri tekrar göster, kanal listesini sırala."]),
        ("einst-startbereich", "Başlangıç", ["Uygulamanın neyle başladığı (hemen canlı TV veya önce seçim) ve açılışta otomatik başlatma."]),
        ("einst-fernbedienung", "Kumanda", ["Kanal değiştirme, değişirken bilgi çubuğu – gelişmiş: tuşları kendin ata."]),
        ("einst-bild-ton", "Görüntü ve ses", ["Görüntü oranı ve altyazılar. Görüntü kalitesi ve 50/60 Hz cihazına göre ayarlanır."]),
        ("einst-aussehen", "Görünüm", ["Dil (Deutsch · English · Türkçe), stil ve renkler, hızlı menü sırasını sıfırla."]),
        ("einst-pin-kinderschutz", "PIN ve çocuk koruması", ["PIN sorgusunu aç ve değiştir, kanal ve grupları kilitle, yetişkin filtresi."]),
        ("einst-sichern", "Yedekle ve geri yükle", ["Tüm ayarları yedekle – kodla her şeyi başka bir cihaza alırsın."]),
        ("einst-system", "Sistem ve Bilgi", ["Uygulama güncellemesi, bu kılavuz, açıklama videoları, sürüm."]),
    ]),
    ("Uygulama güncellemesi", [
        ("einst-system", "Yeni sürümü yükleme", [
            "Ayarlar → Sistem ve Bilgi → Uygulama güncellemesi. Yeni sürüm varsa uygulama indirir ve „Yükle“ diye sorar.",
            "Listelerin, favorilerin ve ayarların korunur.",
            "Yükleme olmazsa: genelde depolama doludur. Kullanılmayan uygulamaları sil veya önbelleklerini temizle ve tekrar dene.",
            "Yeniden kurulum: Fire TV'de „Downloader“ uygulaması ve 8774889 koduyla.",
        ]),
    ]),
]
