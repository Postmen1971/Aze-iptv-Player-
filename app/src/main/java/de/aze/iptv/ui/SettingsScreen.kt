package de.aze.iptv.ui

import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import de.aze.iptv.AppController
import de.aze.iptv.BuildConfig
import de.aze.iptv.data.Network
import de.aze.iptv.data.PlaylistSource
import de.aze.iptv.data.PlaylistTarget
import de.aze.iptv.RemoteHelpGuest
import de.aze.iptv.data.ProxySettings
import de.aze.iptv.data.ProxyType
import de.aze.iptv.data.PhoneInputServer
import de.aze.iptv.data.WebEditServer
import de.aze.iptv.data.Secure
import androidx.compose.runtime.DisposableEffect
import de.aze.iptv.player.AspectMode
import de.aze.iptv.player.BufferLevel
import kotlinx.coroutines.delay
import de.aze.iptv.data.SourceType
import de.aze.iptv.update.Release
import de.aze.iptv.update.Updater
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

private val intervals = listOf(0 to "Nur manuell", 24 to "24 Std.", 48 to "48 Std.", 72 to "72 Std.", 336 to "2 Wochen")

@Composable
fun SettingsScreen(app: AppController, onClose: () -> Unit, onOpenVod: (de.aze.iptv.data.VodRef) -> Unit = {}, onTv: () -> Unit = onClose, startArea: String? = null) {
    var editingList by remember { mutableStateOf(app.testListEditor.also { app.testListEditor = false }) }
    // Gewählter Bereich – steht VOR den Unterseiten (Senderliste bearbeiten, PIN, Hilfe-Video), damit man nach
    // der Rückkehr wieder im selben Bereich landet statt ganz oben
    // Selbsttest-App: der Bereich „Selbsttest“ steht ganz oben und ist gleich gewählt
    var cat by remember { mutableStateOf(startArea?.let { visibleAreas(app.expertMode, de.aze.iptv.data.Downloader.entries.isNotEmpty()).indexOf(it) }?.takeIf { it >= 0 } ?: if (BuildConfig.SELFTEST) 0 else 1) }
    // Erste Einrichtung (geöffnet ohne Playlist): sobald eine Playlist da ist, oben „Los geht's“ zeigen
    val firstSetup = remember { !app.hasAnySource }
    // Der Inhalt rechts folgt dem Fokus mit 0,1 s Verzögerung: beim schnellen Blättern durch die Bereiche wird
    // nicht jeder Bereich komplett aufgebaut (auf langsamen Sticks hakte ▲▼ dadurch). Antippen/OK zeigt sofort.
    var shownCat by remember { mutableStateOf(cat) }
    // Fokus auf „Fernsehen“: rechts statt eines Bereichs das Aze-Logo und „OK = zurück zum Fernsehen“
    val toTv = onTv
    val startCat = remember { startArea?.let { visibleAreas(app.expertMode, de.aze.iptv.data.Downloader.entries.isNotEmpty()).indexOf(it) }?.takeIf { it >= 0 } }
    var onTv by remember { mutableStateOf(startCat == null && app.hasAnySource && !(BuildConfig.SELFTEST && (de.aze.iptv.selftest.SelfTest.link != null || de.aze.iptv.selftest.SelfTest.lights.isNotEmpty()))) }
    // true = die Markierung ist in der linken Leiste. Fällt sie aus dem rechten Teil heraus (dort verschwand der
    // markierte Knopf, z. B. „Handy-Eingabe starten“ → QR-Code), landet sie von selbst links oben auf „Fernsehen“ –
    // das darf dann NICHT den Bereich schließen (sonst wurde z. B. die Handy-Eingabe sofort wieder beendet).
    var inLeft by remember { mutableStateOf(true) }
    /** true, sobald die Übersicht einmal zu sehen war – danach ist jedes Erscheinen eine Rückkehr aus einer Unterseite */
    val visited = remember { booleanArrayOf(startCat != null) }
    // Fernhilfe geben: Playlists und Senderliste einer anderen Box bearbeiten
    var guest by remember { mutableStateOf<RemoteHelpGuest?>(null) }
    // PIN ändern: 1 = neue PIN eingeben, 2 = wiederholen
    var pinStep by remember { mutableStateOf(0) }
    var newPin by remember { mutableStateOf("") }
    BackHandler(onBack = onClose)
    val firstFocus = remember { FocusRequester() }
    val catFocus = remember { FocusRequester() }
    // Markierung verloren (Durcheinander-Test): zurück auf den gewählten Bereich links
    val subOpen = remember { booleanArrayOf(false) }
    val rescueTick = FocusRescue.tick
    LaunchedEffect(rescueTick) {
        if (rescueTick == 0 || subOpen[0]) return@LaunchedEffect
        if (runCatching { catFocus.requestFocus() }.isFailure) runCatching { firstFocus.requestFocus() }
    }
    LaunchedEffect(cat) { if (shownCat != cat) { kotlinx.coroutines.delay(100); shownCat = cat } }
    // Aziz 03.12.: 12 statt 16 Bereiche, geordnet wie bei großen Apps – Häufiges oben, System & Info ganz unten.
    // In jedem Bereich steht das Wichtige oben und offen, Seltenes zugeklappt, Technik nur bei „Erweitert“.
    // Aziz 07.12.: schlicht – „Downloads“ nur, wenn es Downloads gibt (oder Erweitert an ist)
    val hasDl = de.aze.iptv.data.Downloader.entries.isNotEmpty()
    val cats = visibleAreas(app.expertMode, hasDl)
    var helpVideo by remember { mutableStateOf<HelpVideo?>(null) }
    // „Listen bearbeiten“: gewählte Unterkategorie (0 Live-TV, 1 Filme, 2 Serien)
    var listsTab by remember { mutableStateOf(0) }
    LaunchedEffect(onTv, cat) { qaLog("SET_PANE " + if (onTv) "TV" else cats.getOrNull(cat)) }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { qaLog("SET_CLOSE") } }
    // Unterseiten liegen ÜBER den Einstellungen (Aziz 23.12.): Bereich, Reiter, offene Abschnitte und Bildlauf bleiben,
    // Zurück landet wieder auf genau dem Knopf, von dem aus man sie geöffnet hat.
    val covered = editingList || guest != null || pinStep > 0 || helpVideo != null
    subOpen[0] = covered
    // rechte Seite: merkt sich, was markiert war
    val paneArea = remember { FocusArea() }
    /** letzter Druck auf ◀ bzw. Zurück im rechten Teil – nur dann verlässt die Markierung ihn mit Absicht */
    val leftAt = remember { longArrayOf(0L) }
    val backDown = remember { booleanArrayOf(false) }
    var paneLost by remember { mutableStateOf(0) }
    /** zuletzt rechts markiert, solange derselbe Bereich gezeigt wird (▶ führt wieder dorthin) */
    val paneSpot = remember(shownCat) { arrayOfNulls<FocusSpot>(1) }
    val fallenOut = { !inLeft && !Device.isTouch && !subOpen[0] && android.os.SystemClock.uptimeMillis() - leftAt[0] > 600 }
    LaunchedEffect(paneLost) {
        if (paneLost == 0) return@LaunchedEffect
        // Der markierte Knopf ist verschwunden (z. B. nach „Installieren“ oder „Löschen“): Markierung auf den nächsten
        // Knopf derselben Seite – vorher sprang sie links oben auf „Fernsehen“ (Aziz 23.12.)
        repeat(4) { androidx.compose.runtime.withFrameNanos { } }
        if (inLeft || subOpen[0] || FocusRescue.current(paneArea) != null) return@LaunchedEffect
        FocusRescue.nearest(paneArea)?.let { s -> runCatching { s.req.requestFocus() }; qaLog("SET_STELLE_GEHALTEN ${s.name}") }
        androidx.compose.runtime.withFrameNanos { }
        // rechts gibt es nichts mehr zu markieren: dann gilt die linke Leiste ganz normal
        if (FocusRescue.current(paneArea) == null) inLeft = true
    }
    // Erstes Öffnen: Fokus auf „Fernsehen“. Rückkehr aus einer Unterseite: Fokus auf den Bereich, in dem man war.
    LaunchedEffect(Unit) {
        if (subOpen[0]) { visited[0] = true; return@LaunchedEffect }
        val back = visited[0] && !onTv
        visited[0] = true
        // Noch keine Playlist: Markierung gleich auf „Playlists“ (dort steht, wie man eine hinzufügt) –
        // „Fernsehen“ führt dann nirgendwohin
        if (back || !app.hasAnySource) {
            androidx.compose.runtime.withFrameNanos { }
            if (runCatching { catFocus.requestFocus() }.isSuccess) return@LaunchedEffect
        }
        runCatching { firstFocus.requestFocus() }
    }

    // Handy hochkant (Aziz 02.12.): zu schmal für zwei Spalten → erst die Liste der Bereiche über die ganze Breite,
    // Antippen öffnet den Bereich über die ganze Breite, „‹ Bereiche“ oder Zurück führt zur Liste.
    val setCfg = androidx.compose.ui.platform.LocalConfiguration.current
    val narrow = Device.portraitLayouts && setCfg.screenWidthDp < 600 && setCfg.screenHeightDp > setCfg.screenWidthDp
    var paneOpen by remember { mutableStateOf(false) }
    BackHandler(enabled = narrow && paneOpen) { paneOpen = false; qaLog("SET_LISTE (Zurück)") }
    // Kompakt: links die Bereiche, rechts nur der gewählte Bereich.
    // ▶ aus der linken Leiste landet immer auf der ersten Überschrift oben im Bereich (wie bei großen Apps) –
    // nicht auf irgendeinem Knopf, der zufällig auf gleicher Höhe steht
    val firstSection = remember(shownCat, onTv) { FirstSection(FocusRequester()) }
    // Hintergrund wie die Startauswahl (Aziz 07.12.): Leuchten oben links, blasses Logo unten rechts
    Box(Modifier.fillMaxSize()) {
    GlowBackdrop()
    Row(modifier = Modifier.fillMaxSize()) {
        // Linke Leiste scrollt mit (auf manchen Fernsehern passten nicht alle Bereiche auf den Bildschirm)
        val leftScroll = rememberScrollState()
        val expertFocus = remember { FocusRequester() }
        if (!narrow || !paneOpen) Column(
            modifier = Modifier
                .then(
                    if (narrow) Modifier.fillMaxWidth()
                    // 300 dp: „Sichern & Wiederherstellen“ passt ganz hinein (280 schnitt es am Fernseher ab)
                    else Modifier.width(minOf(312, (setCfg.screenWidthDp * 0.38f).toInt()).dp),
                )
                .fillMaxHeight()
                // schwebende Fläche wie Seitenmenü, Senderliste und Gruppen (Aziz 23.12.: jedes Menü gleich)
                .then(if (narrow) Modifier else Modifier.padding(start = 10.dp, top = 10.dp, bottom = 10.dp).floatPanel().clip(RoundedCornerShape(24.dp)))
                // Rundlauf (Aziz 12.12.): ▼ auf „Erweiterte Einstellungen“ → „Fernsehen“ oben, ▲ oben → unten
                .wrapFocus(
                    "einstellungen",
                    toStart = { leftScroll.scrollTo(0) },
                    toEnd = { leftScroll.scrollTo(leftScroll.maxValue) },
                    focusStart = { firstFocus.requestFocus(); true },
                    focusEnd = { expertFocus.requestFocus(); true },
                )
                .verticalScroll(leftScroll)
                // ▶ direkt nach ▼ (Inhalt noch vom vorigen Bereich): erst den richtigen Bereich zeigen
                .onPreviewKeyEvent { e ->
                    if (e.type != KeyEventType.KeyDown || e.key != Key.DirectionRight) false
                    else if (shownCat != cat) { shownCat = cat; true }
                    // eben mit ◀ von rechts gekommen: ▶ geht wieder auf dieselbe Stelle, sonst auf die erste Überschrift
                    else if (paneSpot[0]?.let { s -> s.area === paneArea && FocusRescue.isThere(s) && runCatching { s.req.requestFocus() }.isSuccess } == true) true
                    else runCatching { firstSection.req.requestFocus() }.isSuccess
                }
                .padding(start = if (narrow) 16.dp else 12.dp, end = if (narrow) 14.dp else 12.dp, top = if (narrow) 26.dp else 18.dp, bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            // Kopf wie im Aurora-Entwurf: Logo, Name, Version
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.padding(start = 8.dp, bottom = 18.dp),
            ) {
                AzeLogo(34.dp)
                Column {
                    Text("Aze-IPTV", color = Palette.Text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                    AzeClock(13.sp)
                    Text("Version ${BuildConfig.VERSION_NAME}", color = Palette.TextMuted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            CategoryItem("Fernsehen", selected = false, icon = LineIcon.TV, tint = Tints.Live, value = "zurück zum Bild", modifier = Modifier.focusRequester(firstFocus), onFocus = { if (fallenOut()) paneLost++ else { if (inLeft && app.hasAnySource) onTv = true; inLeft = true } }, onClick = toTv)
            cats.forEachIndexed { i, name ->
                AREA_GROUP_START[name]?.let { g ->
                    Text(
                        tr(g).uppercase(I18n.locale), color = Palette.TextMuted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.5.sp,
                        modifier = Modifier.padding(start = 12.dp, top = 14.dp, bottom = 2.dp),
                    )
                }
                // gewählter Bereich nur markiert, solange nicht „Fernsehen“ den Fokus hat (sonst zwei Markierungen gleichzeitig)
                CategoryItem(name, selected = i == cat && !onTv, icon = CATEGORY_ICON[name], tint = areaTint(name), value = areaValue(app, name), modifier = if (i == cat) Modifier.focusRequester(catFocus) else Modifier, onFocus = { if (fallenOut()) paneLost++ else { if (inLeft) { onTv = false; cat = i }; inLeft = true } }, onClick = { onTv = false; cat = i; shownCat = i; inLeft = true; if (narrow) paneOpen = true; qaLog("SET_CAT $name") })
            }
            Spacer(Modifier.height(Space.M))
            // Aziz 07.12.: alles, was nur zum Ausprobieren/Fehlersuchen da war, steht erst nach „Erweitert“ in den Bereichen
            CategoryItem(
                "Erweiterte Einstellungen",
                selected = app.expertMode, icon = LineIcon.SLIDERS, tint = Tints.Grey, onFocus = {},
                modifier = Modifier.focusRequester(expertFocus),
                value = if (app.expertMode) "an · alle Technik-Einstellungen" else "aus · nur das Wichtigste",
                onClick = {
                    val here = cats.getOrNull(cat)
                    val on = !app.expertMode
                    app.updateExpertMode(on)
                    qaLog("ERWEITERT ${if (on) "an" else "aus"}")
                    val next = visibleAreas(on, hasDl)
                    cat = here?.let { next.indexOf(it) }?.takeIf { it >= 0 } ?: next.indexOf(AREA_SYSTEM)
                    shownCat = cat
                    app.message = if (on) "Erweiterte Einstellungen an – zusätzliche Punkte stehen jetzt in den Bereichen (markiert mit „Erweitert“)."
                    else "Erweiterte Einstellungen aus – nur noch das Wichtigste."
                },
            )
        }
        if (narrow && !paneOpen) return@Row
        // neuer Bereich = wieder oben anfangen (sonst landet man mitten auf der Seite)
        val paneScroll = rememberScrollState()
        LaunchedEffect(shownCat, onTv) { paneScroll.scrollTo(0) }
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .onFocusChanged { if (it.hasFocus) inLeft = false }
                .onPreviewKeyEvent { e ->
                    if (e.type == KeyEventType.KeyDown && e.key == Key.DirectionLeft) leftAt[0] = android.os.SystemClock.uptimeMillis()
                    if (e.type == KeyEventType.KeyDown) FocusRescue.current(paneArea)?.let { paneSpot[0] = it }
                    // ◀ ohne Nachbarn in derselben Zeile: hinaus auf den gewählten Bereich (nicht schräg auf irgendeinen Knopf)
                    if (e.type == KeyEventType.KeyDown && e.key == Key.DirectionLeft && !narrow) {
                        val s = FocusRescue.current(paneArea)
                        if (s != null && !FocusRescue.hasLeft(s)) { runCatching { catFocus.requestFocus() }; return@onPreviewKeyEvent true }
                    }
                    // Zurück: erst links auf den gewählten Bereich, von dort schließt es die Einstellungen
                    if (e.key == Key.Back && !narrow && !Device.isTouch) {
                        if (e.type == KeyEventType.KeyDown) backDown[0] = true
                        else if (backDown[0]) { backDown[0] = false; leftAt[0] = android.os.SystemClock.uptimeMillis(); runCatching { catFocus.requestFocus() }; qaLog("SET_ZURUECK_BEREICH") }
                        true
                    } else false
                }
                // Rundlauf auch rechts: unten angekommen → wieder oben auf der Seite
                .wrapFocus("einstellungen-seite", toStart = { paneScroll.scrollTo(0) }, toEnd = { paneScroll.scrollTo(paneScroll.maxValue) }, exitLeft = if (narrow) null else catFocus)
                .verticalScroll(paneScroll)
                .onPlaced { paneArea.origin = it }
                .padding(horizontal = if (narrow) 16.dp else 30.dp, vertical = if (narrow) 18.dp else 26.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (narrow) {
                // hochkant: zurück zur Liste der Bereiche
                TvButton("‹ Bereiche", icon = null, onClick = { paneOpen = false; qaLog("SET_LISTE") })
            }
            if (onTv && !narrow) {
                Column(
                    Modifier.fillMaxWidth().padding(top = 80.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    AzeLogo(120.dp)
                    Text("Aze-IPTV", color = Palette.Text, fontSize = 34.sp, fontWeight = FontWeight.SemiBold)
                    Text(Device.hint("OK = zurück zum Fernsehen", "„Fernsehen“ antippen = zurück zum Bild"), color = Palette.TextSoft, fontSize = 18.sp)
                    GlyphText(Device.hint("▼ wählt einen Bereich der Einstellungen", "Links einen Bereich antippen"), color = Palette.TextMuted, fontSize = 15.sp)
                }
                return@Column
            }
            // Seitentitel des gewählten Bereichs – Symbol im Farbkreis wie auf den Karten der Startauswahl
            val areaName = cats.getOrNull(shownCat)
            areaName?.let { name ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.L), modifier = Modifier.padding(bottom = Space.XS)) {
                    CATEGORY_ICON[name]?.let { IconDisc(it, areaTint(name), 46.dp) }
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(name, color = Palette.Text, fontSize = Type.Page, fontWeight = Type.Strong)
                        (if (app.expertMode) CATEGORY_HINT_EXPERT[name] ?: CATEGORY_HINT[name] else CATEGORY_HINT[name])?.let { Text(it, color = Palette.TextMuted, fontSize = Type.Label) }
                    }
                }
            }
            androidx.compose.runtime.CompositionLocalProvider(LocalFirstSection provides firstSection, LocalFocusArea provides paneArea, LocalAreaTint provides areaTint(areaName)) {
            when (cats.getOrNull(shownCat)) {
                "Suchen" -> SettingsSearch(app, onGo = { name -> onTv = false; cat = cats.indexOf(name).coerceAtLeast(0); shownCat = cat; if (narrow) paneOpen = true })
                // Aziz 07.12.: schlicht – normal nur das Nötigste, alles für Technik/Fehlersuche erst bei „Erweitert“
                "Playlists" -> {
                    // Neu ohne Liste: erst „Willkommen“ und der leichteste Weg (Handy-Eingabe), dann die Playlists
                    if (!app.hasAnySource) { WelcomeSection(); PhoneInputSection(app) }
                    // Erste Playlist gerade eingerichtet: klarer Weg zum Schauen
                    if (firstSetup && app.hasAnySource) ReadySection(app, onGo = onClose)
                    PlaylistSection(app)
                    if (app.hasAnySource) PhoneInputSection(app)
                    RefreshSection(app)
                    RemoteHelpSection(app, onGive = { code -> guest = app.remoteGuest(code) })
                    if (app.expertMode) ExpertBlock { FreeListSection(app); YouTubeSection(app) }
                }
                "Start" -> {
                    StartScreenSection(app)
                    AutostartSection(app)
                }
                // Aziz 07.12.: alles zum Ausblenden/Einblenden/Sortieren an einer Stelle – oben die Unterkategorien
                AREA_LISTS -> {
                    ListsTabs(app, listsTab, onTab = { listsTab = it })
                    when (listsTab) {
                        0 -> {
                            HiddenLiveSection(app)
                            ListEditSection(app, onEditList = { editingList = true })
                            if (app.expertMode) ExpertBlock { PlaybackSection(app, onEditList = { editingList = true }, part = 1) }
                        }
                        1 -> HiddenVodSection(app, series = false)
                        else -> HiddenVodSection(app, series = true)
                    }
                }
                "Live-TV" -> {
                    FavoritesSection(app)
                    RecentSection(app)
                    EpgSection(app)
                    if (app.expertMode) ExpertBlock { LearnedChannelsSection(app) }
                }
                "Filme & Serien" -> {
                    VodListsSection(app)
                    if (app.expertMode) ExpertBlock {
                        VodCoverSection(app)
                        PlaybackSection(app, onEditList = { editingList = true }, part = 3)
                    }
                }
                // eigener Bereich, damit man Heruntergeladenes wiederfindet (Aziz 30.11.)
                "Downloads" -> DownloadsSection(onOpen = onOpenVod)
                "Bild & Ton" -> {
                    PipSection(app)
                    PlaybackSection(app, onEditList = { editingList = true }, part = 2)
                }
                // eigener Bereich (Aziz 14.12.: hat mit Bild & Ton nichts zu tun)
                "Fußball" -> FootballSettingsSection(app)
                "Fernbedienung" -> ControlsSection(app)
                "Aussehen" -> AppearanceSection(app)
                "PIN & Kinderschutz" -> {
                    PinSection(app, onChangePin = { pinStep = 1 })
                    LocksSection(app)
                    PrivacySection()
                }
                AREA_BACKUP -> BackupSection(app)
                AREA_SELFTEST -> SelfTestSection(app)
                AREA_SYSTEM -> {
                    UpdateSection()
                    GuideSection()
                    HelpVideosSection(onPlay = { helpVideo = it })
                    if (app.expertMode) ExpertBlock { AboutSection(app, help = true) }
                    if (app.expertMode) Section("Tempo ausprobieren", expert = true) {
                        Text(
                            "Zum Vergleichen: einschalten, eine Weile fernsehen, bei Problemen wieder ausschalten. Wirkt sofort beim nächsten Umschalten.",
                            color = Palette.TextMuted, fontSize = Type.Hint,
                        )
                        TvSwitch(
                            "Schnelles Umschalten",
                            "Ein = einzelner Senderwechsel startet sofort (neu) · Aus = wie bisher mit kurzer Wartezeit. Aus, falls Sender nach dem Umschalten öfter erst spät kommen.",
                            app.zapFast,
                        ) { app.updateZapFast(!app.zapFast) }
                        TvSwitch(
                            "Kein Schwarz beim Umschalten",
                            "Ein = das alte Bild bleibt stehen, bis der neue Sender sein erstes Bild hat · Aus = dazwischen kurz schwarz (wie früher).",
                            app.holdFrame,
                        ) { app.updateHoldFrame(!app.holdFrame) }
                        TvSwitch(
                            "Stehendes Bild schneller beheben",
                            "Ein = Neuverbinden schon nach 4 s Standbild · Aus = nach 6 s (bewährt). Aus, falls das Bild dadurch öfter kurz neu startet.",
                            app.freezeFast,
                        ) { app.updateFreezeFast(!app.freezeFast) }
                    }
                    if (app.expertMode) ExpertBlock { NetworkSection(app) }
                    // Version und Hinweise ganz unten
                    AboutSection(app)
                }
                else -> AboutSection(app)
            }
            }
        }
    }
    if (editingList) SettingsCover { ListEditor(app, onClose = { editingList = false }) }
    guest?.let { g -> SettingsCover { RemoteHelpGuestScreen(g, onClose = { g.stop(); guest = null }) } }
    if (pinStep > 0) SettingsCover {
            androidx.compose.runtime.key(pinStep) { PinScreen(
                title = if (pinStep == 1) "Neue PIN eingeben" else "Neue PIN wiederholen",
                onEntered = { pin ->
                    if (pinStep == 1) {
                        newPin = pin
                        pinStep = 2
                        true
                    } else if (pin == newPin) {
                        app.changePin(pin)
                        app.message = "PIN geändert."
                        pinStep = 0
                        true
                    } else {
                        false
                    }
                },
                onCancel = { pinStep = 0 },
            ) }
    }
    helpVideo?.let { v -> SettingsCover { HelpVideoPlayer(app, v.url, v.title, onExit = { helpVideo = null }) } }
    }
}

/** Unterseite über den Einstellungen */
@Composable
private fun SettingsCover(content: @Composable () -> Unit) {
    Box(
        Modifier.fillMaxSize().softAppear()
            .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } },
    ) { ReturnFocus(content = content) }
}

@Composable
private fun CategoryItem(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    icon: LineIcon? = null,
    /** Farbe des Bereichs (Farbschimmer und Symbol-Kreis wie auf den Karten der Startauswahl) */
    tint: androidx.compose.ui.graphics.Color = Tints.Mint,
    /** aktueller Wert in kleiner Schrift unter dem Namen (z. B. „Live-TV · Autostart“) */
    value: String? = null,
    onFocus: () -> Unit,
    onClick: () -> Unit,
) {
    // Test-Name mit „SET “ davor – sonst verwechselt der Touch-Test z. B. „Suchen“ mit dem Seitenmenü hinter den Einstellungen
    Focusable(modifier = modifier.fillMaxWidth(), onClick = onClick, onFocus = onFocus, qaName = "SET $label") { focused ->
        // Startauswahl-Look (Aziz 07.12.): markiert = Karte mit kräftigem Farbschimmer, hellem Rahmen und farbigem
        // Schatten, leicht größer; gewählter Bereich = zarter Schimmer; Symbol im getönten Kreis
        val shape = RoundedCornerShape(16.dp)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .focusGrow(focused, 0.03f)
                .then(
                    when {
                        focused -> Modifier.glowCard(tint, focused = true, shape = shape)
                        selected -> Modifier.glowCard(tint, shape = shape, strength = 0.9f)
                        else -> Modifier
                    },
                )
                .padding(horizontal = 10.dp, vertical = if (value != null) 6.dp else 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.M),
        ) {
            if (icon != null) IconDisc(icon, tint, 32.dp, focused = focused || selected)
            else Box(Modifier.size(8.dp).background(if (focused || selected) tint else Palette.Line, androidx.compose.foundation.shape.CircleShape))
            Column {
                Text(
                    label, color = if (focused || selected) Palette.Text else Palette.TextSoft, fontSize = Type.Body,
                    fontWeight = if (focused || selected) Type.Strong else Type.Medium, maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                )
                if (!value.isNullOrBlank()) Text(
                    value, color = if (focused) Palette.TextSoft else Palette.TextMuted,
                    fontSize = Type.Small, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** Nur der automatische Test: Abschnitte offen lassen (die übrigen Tests tippen direkt auf Knöpfe darin) */
internal var testSectionsOpen = false

/**
 * Einklappbarer Abschnitt: Überschrift antippen bzw. OK. Aziz: Grundlegendes darf offen sein ([startOpen]: Playlists,
 * Senderliste bearbeiten, Favoriten, Zappen, Aussehen, Wiedergabe, EPG, PIN, Sichern, App-Update …), alles, was man
 * nur ab und zu braucht (Hilfe, YouTube, Handy-Eingabe, Fernhilfe, Tempo, Netzwerk …), ist beim Öffnen zu –
 * sonst eine ewig lange, für Laien unübersichtliche Liste. [keepOpen]: gerade läuft etwas darin (QR-Code, Code).
 */
/** Platz für die erste Abschnitts-Überschrift eines Bereichs: der zuerst aufgebaute Abschnitt nimmt ihn sich */
private class FirstSection(val req: FocusRequester) { var taken = false }
private val LocalFirstSection = androidx.compose.runtime.staticCompositionLocalOf<FirstSection?> { null }

/** Farbe des gerade gezeigten Bereichs – die Abschnitte schimmern darin (Startauswahl-Look, Aziz 07.12.) */
private val LocalAreaTint = androidx.compose.runtime.staticCompositionLocalOf { Tints.Mint }
/** Abschnitte, die nur bei „Erweitert“ zu sehen sind, tragen ein kleines Schild „Erweitert“ */
private val LocalExpertMark = androidx.compose.runtime.staticCompositionLocalOf { false }

/** Nur bei „Erweiterte Einstellungen“: die Abschnitte darin bekommen das Schild „Erweitert“ */
@Composable
private fun ExpertBlock(content: @Composable () -> Unit) {
    androidx.compose.runtime.CompositionLocalProvider(LocalExpertMark provides true) { content() }
}

@Composable
private fun Section(title: String, startOpen: Boolean = false, keepOpen: Boolean = false, expert: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    var open by remember(title) { mutableStateOf(startOpen || testSectionsOpen) }
    val slot = LocalFirstSection.current
    val firstReq = remember(slot) { slot?.takeIf { !it.taken }?.let { it.taken = true; it.req } }
    val shown = open || keepOpen
    val tint = LocalAreaTint.current
    val mark = expert || LocalExpertMark.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            // Karte im Startauswahl-Stil: Farbschimmer des Bereichs, runde Ecken, feiner Rand
            .glowCard(if (mark) Tints.Grey else tint, shape = RoundedCornerShape(24.dp), strength = if (shown) 0.75f else 0.55f)
            .padding(horizontal = if (Device.isPhone) Space.L else Space.XL, vertical = Space.L),
        verticalArrangement = Arrangement.spacedBy(Space.M),
    ) {
        Focusable(modifier = Modifier.fillMaxWidth().then(if (firstReq != null) Modifier.focusRequester(firstReq) else Modifier), qaName = "SEC $title", onClick = { open = !shown; qaLog("SEC_${if (open) "AUF" else "ZU"} $title") }) { focused ->
            val hs = RoundedCornerShape(14.dp)
            Row(
                Modifier.fillMaxWidth()
                    .then(
                        if (focused) Modifier.focusGlow(hs, tint)
                        else Modifier,
                    )
                    .heightIn(min = if (Device.isTouch) 48.dp else 0.dp).padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Space.S),
            ) {
                // Titel und Schild nehmen den ganzen Platz – der Pfeil steht damit in jeder Karte ganz rechts (vorher mittendrin)
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S)) {
                    Text(title, color = Palette.Text, fontSize = Type.Heading, fontWeight = Type.Strong, modifier = Modifier.weight(1f, fill = false))
                    if (mark) Text(
                        "Erweitert", color = Palette.TextSoft, fontSize = Type.Small,
                        modifier = Modifier.background(Palette.Text.copy(alpha = 0.10f), RoundedCornerShape(8.dp)).padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                }
                LineIconView(if (shown) LineIcon.UP else LineIcon.DOWN, if (focused) Palette.Text else Palette.TextMuted, size = 16.dp, weight = 2f)
            }
        }
        if (shown) content()
    }
}

/** Bedienung: Zappen, Sendernamen, Tastenbelegung. */
@Composable
private fun ControlsSection(app: AppController) {
    Section("Zappen", startOpen = true) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            TvButton("Alle Sender", selected = !app.zapInGroup, onClick = { app.updateZapInGroup(false) })
            TvButton("Nur in der Gruppe", selected = app.zapInGroup, onClick = { app.updateZapInGroup(true) })
        }
        Text(
            "„Nur in der Gruppe“: Hoch/Runter bleibt in der Gruppe des laufenden Senders (am Ende geht es von vorn los).",
            color = Palette.TextMuted, fontSize = 13.sp,
        )
    }
    Section("Sendername beim Umschalten") {
        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            TvButton("Nur bei schwarzem Bild", selected = app.nameDisplay == 0, onClick = { app.updateNameDisplay(0) })
            TvButton("Name mit Sendung", selected = app.nameDisplay == 1, onClick = { app.updateNameDisplay(1) })
            TvButton("Infoleiste unten", selected = app.nameDisplay == 3, onClick = { app.updateNameDisplay(3) })
            TvButton("Aus", selected = app.nameDisplay == 2, onClick = { app.updateNameDisplay(2) })
        }
        Text(
            "„Infoleiste unten“: beim Umschalten eine Leiste mit Sender, Sendung, Fortschritt und was danach kommt.",
            color = Palette.TextMuted, fontSize = 13.sp,
        )
        if (app.nameDisplay == 1 || app.nameDisplay == 3) {
            Text("Anzeigedauer", color = Palette.TextSoft, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                TvButton("  −  ", onClick = { app.updateInfoSeconds(app.infoSeconds - 1) })
                Text("${app.infoSeconds} Sekunde${if (app.infoSeconds == 1) "" else "n"}", color = Palette.Highlight, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                TvButton("  +  ", onClick = { app.updateInfoSeconds(app.infoSeconds + 1) })
            }
            Text("1 bis 7 Sekunden", color = Palette.TextMuted, fontSize = 12.sp)
        }
        if (app.nameDisplay == 3) {
            // Aziz 04.12.: Durchsichtigkeit der Infoleiste mit Schieber, darunter gleich die Vorschau
            Text("Durchsichtigkeit der Infoleiste", color = Palette.TextSoft, fontSize = Type.Label, fontWeight = Type.Strong)
            // Vorschau ÜBER dem Schieber: wer mit ▼ zum Schieber kommt, hat sie dabei im Bild
            InfoBarPreview(app)
            TvSlider(
                value = app.infoTransparency, range = 0..80, step = 5,
                valueText = "${app.infoTransparency} %", qaName = "SCHIEBER Infoleiste",
                onChange = { app.updateInfoTransparency(it) },
            )
            Text(
                Device.hint("◀ deckender · ▶ durchsichtiger (0 % = ganz deckend, Standard 15 %)", "Nach links = deckender, nach rechts = durchsichtiger (Standard 15 %)"),
                color = Palette.TextMuted, fontSize = Type.Small,
            )
            if (app.infoTransparency != 15) TvButton("Zurück auf Standard (15 %)", onClick = { app.updateInfoTransparency(15) })
        }
    }
    if (app.expertMode) Section("Tastenbelegung der Fernbedienung", expert = true) {
        Text(
            "OK auf einer Taste wählt die nächste Aktion. Zifferntasten und Zurück bleiben fest.",
            color = Palette.TextMuted, fontSize = 13.sp,
        )
        de.aze.iptv.data.RemoteKey.entries.forEach { k ->
            val a = app.keyAction(k)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(k.label, color = Palette.TextSoft, fontSize = 14.sp, modifier = Modifier.width(150.dp))
                TvButton(a.label + if (a == k.default) "" else "  ✎", onClick = {
                    val all = de.aze.iptv.data.KeyAction.entries
                    app.setKeyAction(k, all[(a.ordinal + 1) % all.size])
                })
            }
        }
        TvButton("Alle Tasten zurücksetzen", onClick = { app.resetKeyMap() })
    }
}

/** Freie Sender (iptv-org) per Knopfdruck dazunehmen – jeweils als eigene Playlist und eigene Gruppe. */
/** Erster Start (noch keine Liste): klar sagen, was die App ist – ein Player ohne eigene Inhalte. */
@Composable
private fun WelcomeSection() {
    Section("Willkommen", startOpen = true) {
        Text("Dein Player für deine eigenen Listen", color = Palette.Text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
        Text(
            "Aze ist ein reiner Player. Die App enthält keine Sender, Filme oder Serien. Du spielst nur Inhalte ab, " +
                "für die du selbst die Rechte oder ein gültiges Abo hast.",
            color = Palette.TextSoft, fontSize = 15.sp,
        )
        Text(
            "Kein Konto nötig. Deine Zugangsdaten bleiben verschlüsselt auf diesem Gerät. Mehr dazu unter „PIN & Kinderschutz“ → Datenschutz.",
            color = Palette.TextMuted, fontSize = 13.sp,
        )
    }
}

/**
 * Erste Playlist eingerichtet (Aziz 06.12.: wer sich nicht auskennt, soll ohne Umwege zum Schauen kommen) –
 * „Los geht's“ führt zur Startauswahl bzw. ins Fernsehen und bekommt die Markierung, sobald die Liste geladen ist.
 */
@Composable
private fun ReadySection(app: AppController, onGo: () -> Unit) {
    val go = remember { FocusRequester() }
    val loading = app.loading
    val channels = app.lineup.all.size
    Section("Fertig eingerichtet", startOpen = true) {
        if (loading) {
            LoadingHint("Deine Playlist wird geladen …")
        } else {
            Text(
                if (channels > 0) "$channels Sender geladen – viel Spaß!" else "Die Playlist ist gespeichert.",
                color = Palette.Text, fontSize = Type.Title, fontWeight = Type.Strong,
            )
            if (channels == 0) {
                Text(
                    "Erscheinen keine Sender, unten bei der Playlist „Ändern“ wählen und Link bzw. Login prüfen.",
                    color = Palette.TextMuted, fontSize = Type.Hint,
                )
            }
            TvButton(
                "Los geht's", icon = LineIcon.PLAY, modifier = Modifier.focusRequester(go),
                onClick = { qaLog("ERSTE_EINRICHTUNG los"); onGo() },
            )
            Text(
                if (app.startScreen == 1) "Weiter zur Auswahl Live-TV · Filme · Serien." else "Weiter zum Fernsehen.",
                color = Palette.TextMuted, fontSize = Type.Hint,
            )
        }
    }
    LaunchedEffect(loading) {
        if (loading) return@LaunchedEffect
        // kurz warten: direkt nach „Speichern und laden“ beginnt das Laden erst – sonst spränge die Markierung hin und her
        kotlinx.coroutines.delay(400)
        if (app.loading) return@LaunchedEffect
        runCatching { go.requestFocus() }
        qaLog("ERSTE_EINRICHTUNG fertig ($channels Sender)")
    }
}

/** Vorschau der Infoleiste auf einem bunten „Fernsehbild“ – zeigt sofort, wie durchsichtig sie ist */
@Composable
private fun InfoBarPreview(app: AppController) {
    val picture = androidx.compose.ui.graphics.Brush.linearGradient(
        listOf(androidx.compose.ui.graphics.Color(0xFF3F7FC4), androidx.compose.ui.graphics.Color(0xFFE9A15B), androidx.compose.ui.graphics.Color(0xFF4F9C6B)),
    )
    Box(
        Modifier
            .widthIn(max = 560.dp)
            .fillMaxWidth()
            .height(148.dp)
            .background(picture, RoundedCornerShape(Palette.radius + 2.dp)),
        contentAlignment = Alignment.BottomCenter,
    ) {
        // helle und dunkle Streifen wie ein Bild, damit man den Unterschied gut sieht
        Row(Modifier.fillMaxWidth().height(148.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
            repeat(5) { i ->
                Box(Modifier.width(14.dp).fillMaxHeight().background(if (i % 2 == 0) androidx.compose.ui.graphics.Color.White.copy(alpha = 0.35f) else androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.25f)))
            }
        }
        val cur = app.current
        if (cur != null) de.aze.iptv.ui.ZapBar(app, cur, "1080p", Modifier, audio = "AAC Stereo")
        else Box(
            Modifier.padding(horizontal = 12.dp, vertical = 10.dp).fillMaxWidth().height(56.dp)
                .background(
                    androidx.compose.ui.graphics.Brush.verticalGradient(
                        infoBarAlpha(app.infoTransparency).let { a -> listOf(Palette.PanelDark.copy(alpha = a * 0.69f), Palette.PanelDark.copy(alpha = a)) },
                    ),
                    RoundedCornerShape(Palette.barRadius),
                ),
            contentAlignment = Alignment.CenterStart,
        ) { Text("  1  Beispiel-Sender", color = Palette.Text, fontSize = Type.Body, fontWeight = Type.Strong) }
    }
}

/** Selbsttest-App: starten, Fortschritt, Ampel und Link zum Bericht (mit QR-Code) */
@kotlin.OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun SelfTestSection(app: AppController) {
    val st = de.aze.iptv.selftest.SelfTest
    val ctx = LocalContext.current
    Section("Selbsttest", startOpen = true) {
        Text(
            "Prüft dieses Gerät mit deinen echten Playlists: Umschalten (Zeit bis zum Bild), schnelles Durchzappen, einen Dauerlauf " +
                "(Lücken, Wächter), Bedienung mit Zufallstasten, Hänger, Speicher, Ruckeln, Ton/Dolby, Decoder, Auflösung und Hz. " +
                "Danach wird ein Bericht mit Bildschirmfotos hochgeladen – ohne Adressen, Logins oder Passwörter. " +
                "Während des Tests bitte nichts drücken; die Home-Taste bricht ab.",
            color = Palette.TextMuted, fontSize = Type.Hint,
        )
        if (!app.hasAnySource) Text(
            "Noch keine Playlist: erst unter „$AREA_BACKUP“ → „Wiederherstellen“ deinen Sicherungs-Code eingeben.",
            color = Palette.Error, fontSize = Type.Label,
        )
        // gemerkten Link nach Neustart/Update wieder zeigen; gespeicherter Bericht vom letzten Lauf (bleibt bei Updates)
        LaunchedEffect(Unit) { st.restore(ctx) }
        val saved = remember(st.running, st.link) { st.savedReport(ctx) }
        if (st.running) {
            Text(st.phase, color = Palette.Text, fontSize = Type.Body, fontWeight = Type.Medium)
        } else {
            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.S), verticalArrangement = Arrangement.spacedBy(Space.S)) {
                TvButton("Selbsttest starten – kurz (ca. 10 min)", selected = true, onClick = { st.start(app, ctx, de.aze.iptv.selftest.SelfTest.Mode.KURZ) })
                TvButton("Lang (ca. 40 min)", onClick = { st.start(app, ctx, de.aze.iptv.selftest.SelfTest.Mode.LANG) })
                if (saved != null) {
                    val whenTxt = remember(saved) { java.text.SimpleDateFormat("dd.MM. HH:mm", java.util.Locale.GERMANY).format(java.util.Date(saved.lastModified())) }
                    TvButton(
                        if (st.link == null) "Letzten Bericht hochladen (vom $whenTxt)" else "Bericht nochmal hochladen",
                        icon = LineIcon.FORWARD,
                        onClick = { st.uploadSaved(ctx) },
                    )
                }
            }
        }
        st.status?.let { Text(it, color = Palette.Error, fontSize = Type.Label) }
        // Aziz 06.12.: Link GANZ OBEN direkt unter den Knöpfen – unten unter der Ampel war er mit der Fernbedienung
        // nicht erreichbar (darunter kein Knopf → die Seite rollt nicht weiter)
        st.link?.let { link ->
            Row(horizontalArrangement = Arrangement.spacedBy(Space.L), verticalAlignment = Alignment.CenterVertically) {
                QrCode(link, 140.dp)
                Column(verticalArrangement = Arrangement.spacedBy(Space.XS)) {
                    val at = st.linkAt
                    Text(
                        if (at > 0) "Bericht hochgeladen · " + java.text.SimpleDateFormat("dd.MM. HH:mm", java.util.Locale.GERMANY).format(java.util.Date(at)) else "Bericht hochgeladen",
                        color = Palette.Text, fontSize = Type.Body, fontWeight = Type.Strong,
                    )
                    Text(link, color = Palette.Highlight, fontSize = Type.Body, fontWeight = Type.Strong)
                    Text("Diesen Link an Claude schicken (abfotografieren, abtippen oder QR-Code scannen).", color = Palette.TextMuted, fontSize = Type.Hint)
                }
            }
        }
        if (!st.running && st.status?.contains("Hochladen") == true && st.link == null && saved == null) TvButton("Nochmal hochladen", onClick = { st.retryUpload() })
        if (st.lights.isNotEmpty()) {
            Text("Ergebnis", color = Palette.TextSoft, fontSize = Type.Label, fontWeight = Type.Strong)
            st.lights.forEach { l ->
                Row(horizontalArrangement = Arrangement.spacedBy(Space.S), verticalAlignment = Alignment.Top) {
                    Box(Modifier.padding(top = 4.dp).size(10.dp).background(
                        when (l.color) { 0 -> androidx.compose.ui.graphics.Color(0xFF4CC38A); 1 -> androidx.compose.ui.graphics.Color(0xFFE5C04B); 2 -> Palette.Error; else -> Palette.TextMuted },
                        androidx.compose.foundation.shape.CircleShape,
                    ))
                    Column {
                        Text(l.title, color = Palette.Text, fontSize = Type.Label, fontWeight = Type.Medium)
                        Text(l.text, color = Palette.TextMuted, fontSize = Type.Hint)
                    }
                }
            }
        }
    }
}

/** Mit PIN gesperrte Sender und Gruppen (Aziz 05.12.): Übersicht und alle aufheben */
@Composable
private fun LocksSection(app: AppController) {
    val ch = app.lockedChannels
    val gr = app.lockedGroups
    Section("Gesperrte Sender und Gruppen", startOpen = ch.isNotEmpty() || gr.isNotEmpty()) {
        Text(
            "Sperren: in der Senderliste lange OK auf einen Sender oder eine Gruppe → „Mit PIN sperren“. " +
                "Gesperrte laufen erst nach Eingabe der PIN (gilt, bis die App in den Hintergrund geht); Programm ± überspringt sie." +
                if (app.pinIsDefault) " Achtung: Die PIN ist noch 0000 – bitte oben eine eigene festlegen." else "",
            color = if (app.pinIsDefault && (ch.isNotEmpty() || gr.isNotEmpty())) Palette.Error else Palette.TextMuted, fontSize = Type.Hint,
        )
        if (ch.isEmpty() && gr.isEmpty()) {
            Text("Nichts gesperrt.", color = Palette.TextSoft, fontSize = Type.Label)
        } else {
            if (gr.isNotEmpty()) Text(
                "Gruppen (${gr.size}): " + gr.map { it.substringAfter('|') }.sorted().joinToString(", ").take(300),
                color = Palette.TextSoft, fontSize = Type.Label,
            )
            if (ch.isNotEmpty()) Text(
                "Sender (${ch.size}): " + ch.map { k -> app.lineup.byKey[k]?.channel?.name ?: "(nicht in der Liste)" }.sorted().joinToString(", ").take(300),
                color = Palette.TextSoft, fontSize = Type.Label,
            )
            TvButton("Alle Sperren aufheben (PIN)", onClick = { app.clearLocks() })
        }
    }
}

/** PIN & Kinderschutz: PIN-Abfrage, PIN ändern, Erwachsenen-Filter. */
@Composable
private fun PinSection(app: AppController, onChangePin: () -> Unit) {
    Section("PIN & Kinderschutz", startOpen = true) {
        Text(
            when {
                // neu installiert ist die Abfrage aus (Aziz 06.12.) – kein Mahnen, nur der Weg
                !app.pinEnabled -> "Die PIN-Abfrage ist aus. Wer die Einstellungen schützen möchte (z. B. vor Kindern), " +
                    "schaltet sie hier ein – die PIN ist dann ${if (app.pinIsDefault) "0000" else "deine eigene"}."
                app.pinIsDefault -> "Die PIN ist noch 0000. Bitte eine eigene PIN festlegen."
                else -> "Die Einstellungen sind mit deiner PIN geschützt."
            },
            color = if (app.pinEnabled && app.pinIsDefault) Palette.Accent else Palette.TextSoft,
            fontSize = Type.Label,
        )
        Text("PIN-Abfrage", color = Palette.TextSoft, fontSize = Type.Label, fontWeight = Type.Strong)
        Row(horizontalArrangement = Arrangement.spacedBy(Space.S)) {
            TvButton(if (app.pinEnabled) "✓ An" else "An", selected = app.pinEnabled, onClick = { app.updatePinEnabled(true) })
            TvButton(if (!app.pinEnabled) "✓ Aus" else "Aus", selected = !app.pinEnabled, onClick = { app.updatePinEnabled(false) })
            TvButton("PIN ändern", onClick = onChangePin)
        }
        Text(
            if (app.pinEnabled) "Vor den Einstellungen wird die PIN abgefragt."
            else "Die Einstellungen öffnen sich ohne PIN – jeder mit der Fernbedienung kommt hinein.",
            color = Palette.TextMuted, fontSize = Type.Hint,
        )
        Text("Erwachsenen-Filter", color = Palette.TextSoft, fontSize = Type.Label, fontWeight = Type.Strong)
        Row(horizontalArrangement = Arrangement.spacedBy(Space.S)) {
            TvButton(if (app.adultFilter) "✓ An" else "An", selected = app.adultFilter, onClick = { app.updateAdultFilter(true) })
            TvButton(if (!app.adultFilter) "✓ Aus" else "Aus", selected = !app.adultFilter, onClick = { app.updateAdultFilter(false) })
        }
        Text(
            "Blendet Gruppen, Sender, Filme und Serien mit Erwachsenen-Inhalten aus (erkannt an Namen wie XXX, Adult, 18+, Erotik, Yetişkin).",
            color = Palette.TextMuted, fontSize = Type.Hint,
        )
        Text(
            "Zugangsdaten werden verschlüsselt gespeichert, Links nur gekürzt angezeigt, " +
                "und eine Sicherung gibt es nur, wenn du sie unter „$AREA_BACKUP“ selbst erstellst (verschlüsselt).",
            color = Palette.TextMuted, fontSize = Type.Hint,
        )
    }
}

/** Datenschutz in Klartext: was auf dem Gerät bleibt und was ins Internet geht. */
@Composable
private fun PrivacySection() {
    Section("Datenschutz") {
        Text("Die App braucht kein Konto und sammelt keine Daten über dich.", color = Palette.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        Text(
            "Auf dem Gerät bleiben: deine Listen und Zugangsdaten (verschlüsselt), Favoriten, Einstellungen und das Hänger-Protokoll.",
            color = Palette.TextSoft, fontSize = 14.sp,
        )
        Text(
            "Ins Internet geht nur, was zum Abspielen und Anzeigen nötig ist: Anfragen an deinen Anbieter, an die Quellen der " +
                "Programmzeitschrift, an die Bilderdienste für Cover (abschaltbar unter „Filme & Serien“), an die Fußball-Übersicht " +
                "und an die Update-Seite. Diese Dienste sehen dabei wie bei jeder Webseite deine Internet-Adresse.",
            color = Palette.TextSoft, fontSize = 14.sp,
        )
        Text(
            "Nur auf deinen Knopfdruck: Das Hänger-Protokoll und gemerkte Sender-Zuordnungen werden erst hochgeladen, wenn du " +
                "„Hochladen“ oder „Teilen“ wählst. Darin stehen Sendernamen und Zeiten, keine Adressen oder Zugangsdaten.",
            color = Palette.TextMuted, fontSize = 13.sp,
        )
    }
}

@Composable
private fun FreeListSection(app: AppController) {
    Section("Freie Sender (iptv-org)") {
        Text(
            "Öffentlich frei empfangbare Sender aus der Sammlung iptv-org. Die Liste wird aus dem Internet geladen und " +
                "mit „Jetzt aktualisieren“ auf den neuesten Stand gebracht. Jede Liste erscheint als eigene Gruppe. " +
                "Manche Streams sind nur im jeweiligen Land abrufbar oder zeitweise offline.",
            color = Palette.TextMuted, fontSize = 13.sp,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            de.aze.iptv.data.FreeLists.entries.forEach { e ->
                val on = app.sources.any { it.url.trim() == de.aze.iptv.data.FreeLists.url(e.code) }
                TvButton(if (on) "✓ ${e.name}" else "+ ${e.name}", selected = on, onClick = { app.toggleFreeList(e) })
            }
        }
    }
}

@Composable
@kotlin.OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
internal fun PlaylistSection(app: PlaylistTarget, title: String = "Playlists") {
    // Ablaufdatum der Zugänge auffrischen (höchstens alle 10 min beim Anbieter nachfragen)
    LaunchedEffect(Unit) { app.refreshAccountInfo(10 * 60_000L) }
    Section(title, startOpen = true) {
        if (app.sources.isEmpty()) {
            Text("Noch keine Playlist. Füge unten einen M3U-Link oder Server + Login hinzu.", color = Palette.TextMuted, fontSize = 14.sp)
        }
        if (app.sources.size > 1) {
            Text(
                "Alle Playlists erscheinen in der Senderliste untereinander, in dieser Reihenfolge. " +
                    "Oben in der Senderliste kannst du auch nur eine Playlist anzeigen lassen.",
                color = Palette.TextMuted, fontSize = 13.sp,
            )
        }
        app.sources.forEachIndexed { i, src ->
            var renaming by remember(src.id) { mutableStateOf(false) }
            var changing by remember(src.id) { mutableStateOf(false) }
            var deleting by remember(src.id) { mutableStateOf(false) }
            // Name/Link oben, Knöpfe darunter (umbrechend) – nebeneinander blieb am Handy kaum Platz für den Namen
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Column {
                    Text(
                        if (src.enabled) src.name else "${src.name} (pausiert)",
                        color = if (src.enabled) Palette.Text else Palette.TextMuted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        when (src.type) {
                            SourceType.M3U -> "M3U-Link · "
                            SourceType.XTREAM -> "Server + Login · "
                            SourceType.STALKER -> "Portal + MAC · "
                        } + Secure.shortUrl(src.url),
                        color = Palette.TextMuted,
                        fontSize = 14.sp,
                    )
                    app.sourceStatus[src.id]?.let { st ->
                        Text(st, color = if (st.startsWith("Fehler") || st.contains("keine")) Palette.Error else Palette.Accent, fontSize = 14.sp)
                    }
                    // Zugang laut Anbieter als Ampel (Aziz 25.11.): grün über 30 Tage, gelb unter 30, rot unter 7 oder abgelaufen
                    app.accountInfo[src.id]?.let { acc -> AccountLight(acc, Modifier.qaPos("ZUGANG ${src.name}")) }
                }
                androidx.compose.foundation.layout.FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                if (app.sources.size > 1) {
                    if (i > 0) TvButton("▲", onClick = { app.moveSource(src, -1) })
                    if (i < app.sources.size - 1) TvButton("▼", onClick = { app.moveSource(src, +1) })
                }
                // Pausieren: Liste wird nicht geladen, bleibt aber gespeichert und lässt sich jederzeit wieder einschalten
                TvButton(if (src.enabled) "Pausieren" else "Einschalten", selected = !src.enabled, onClick = { app.setSourceEnabled(src, !src.enabled) })
                TvButton("Ändern", onClick = { changing = true })
                TvButton("Umbenennen", onClick = { renaming = true })
                TvButton("Löschen", danger = true, onClick = { deleting = true })
                }
            }
            if (deleting) {
                ConfirmDialog(
                    "Playlist „${src.name}“ löschen?",
                    "Link und Zugangsdaten werden von diesem Gerät entfernt. Das lässt sich nicht rückgängig machen – " +
                        "zum vorübergehenden Abschalten lieber „Pausieren“.",
                    "Löschen",
                    onYes = { deleting = false; app.removeSource(src) },
                    onNo = { deleting = false },
                )
            }
            if (changing) {
                EditSourceDialog(src, onSave = { app.updateSource(it); changing = false }, onCancel = { changing = false })
            }
            if (renaming) {
                InputDialog("Name der Playlist", src.name, password = false, keyboard = KeyboardType.Text, onDone = {
                    app.renameSource(src, it)
                    renaming = false
                }, onCancel = { renaming = false })
            }
        }

        var mode by remember { mutableStateOf(SourceType.M3U) }
        var name by remember { mutableStateOf("") }
        var url by remember { mutableStateOf("") }
        var user by remember { mutableStateOf("") }
        var pass by remember { mutableStateOf("") }

        Text("Playlist hinzufügen", color = Palette.TextSoft, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        // Handy/Tablet hochkant: umbrechen – „Portal + MAC“ stand Buchstabe für Buchstabe untereinander
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            TvButton("M3U-Link", selected = mode == SourceType.M3U, onClick = { mode = SourceType.M3U })
            TvButton("Server + Login", selected = mode == SourceType.XTREAM, onClick = {
                if (mode == SourceType.STALKER) user = ""
                mode = SourceType.XTREAM
            })
            TvButton("Portal + MAC", selected = mode == SourceType.STALKER, onClick = {
                mode = SourceType.STALKER
                if (user.isBlank()) user = "00:1A:79:"
            })
        }
        InputRow("Name", name, placeholder = "z. B. Mein Anbieter") { name = it }
        if (mode == SourceType.M3U) {
            InputRow("M3U-Link (komplett)", url, placeholder = "http://…", keyboard = KeyboardType.Uri) { url = it }
        } else if (mode == SourceType.STALKER) {
            InputRow("Portal-Adresse", url, placeholder = "http://server:port/c/", keyboard = KeyboardType.Uri) { url = it }
            InputRow("MAC-Adresse", user, placeholder = "00:1A:79:XX:XX:XX") { user = it.uppercase() }
        } else {
            InputRow("Server-Adresse", url, placeholder = "http://server:port", keyboard = KeyboardType.Uri) { url = it }
            InputRow("Benutzer", user) { user = it }
            InputRow("Passwort", pass, password = true) { pass = it }
        }
        val macOk = Regex("^([0-9A-F]{2}:){5}[0-9A-F]{2}$").matches(user.trim().uppercase())
        val valid = url.isNotBlank() && when (mode) {
            SourceType.M3U -> true
            SourceType.XTREAM -> user.isNotBlank() && pass.isNotBlank()
            SourceType.STALKER -> macOk
        }
        TvButton(if (valid) "Speichern und laden" else "Speichern und laden (Angaben fehlen)", onClick = {
            if (!valid) return@TvButton
            app.addSource(
                PlaylistSource(
                    id = UUID.randomUUID().toString(),
                    name = name.ifBlank { if (mode == SourceType.M3U) "Playlist" else if (mode == SourceType.STALKER) "Portal" else "Anbieter" },
                    type = mode,
                    url = url.trim(),
                    user = user.trim(),
                    pass = pass,
                )
            )
            name = ""; url = ""; user = ""; pass = ""
        })
    }
}

/** Link, Login oder Name einer Playlist korrigieren (auch bei der Fernhilfe) */
@Composable
private fun EditSourceDialog(src: PlaylistSource, onSave: (PlaylistSource) -> Unit, onCancel: () -> Unit) {
    var name by remember { mutableStateOf(src.name) }
    var url by remember { mutableStateOf(src.url) }
    var user by remember { mutableStateOf(src.user) }
    var pass by remember { mutableStateOf(src.pass) }
    Dialog(onDismissRequest = onCancel) { WindowLook(Tints.Teal) {
        Column(
            Modifier.widthIn(max = 640.dp).fillMaxWidth().popIn().windowCard(Tints.Teal)
                .verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            WindowHeader(LineIcon.PLAYLIST, Tints.Teal, "Playlist ändern", sub = src.name)
            InputRow("Name", name) { name = it }
            when (src.type) {
                SourceType.M3U -> InputRow("M3U-Link (komplett)", url, placeholder = "http://…", keyboard = KeyboardType.Uri) { url = it }
                SourceType.STALKER -> {
                    InputRow("Portal-Adresse", url, placeholder = "http://server:port/c/", keyboard = KeyboardType.Uri) { url = it }
                    InputRow("MAC-Adresse", user, placeholder = "00:1A:79:XX:XX:XX") { user = it.uppercase() }
                }
                SourceType.XTREAM -> {
                    InputRow("Server-Adresse", url, placeholder = "http://server:port", keyboard = KeyboardType.Uri) { url = it }
                    InputRow("Benutzer", user) { user = it }
                    InputRow("Passwort", pass, password = true) { pass = it }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TvButton("Speichern und neu laden", icon = LineIcon.CHECK, onClick = {
                    if (url.isBlank()) return@TvButton
                    onSave(src.copy(name = name.trim().ifEmpty { src.name }, url = url.trim(), user = user.trim(), pass = pass))
                })
                TvButton("Abbrechen", onClick = onCancel)
            }
        }
    } }
}

/**
 * Wird ein markierter Knopf durch einen anderen ersetzt (Starten ↔ Beenden), soll die Markierung auf dem neuen
 * landen statt aus dem Bereich zu fallen. [state] = was den Wechsel auslöst; erst ab dem ersten Wechsel aktiv.
 */
@Composable
private fun focusOnSwap(state: Any?): FocusRequester {
    val fr = remember { FocusRequester() }
    val armed = remember { booleanArrayOf(false) }
    LaunchedEffect(state) {
        if (armed[0]) {
            androidx.compose.runtime.withFrameNanos { }
            runCatching { fr.requestFocus() }
        }
        armed[0] = true
    }
    return fr
}

/** Fernhilfe: Code zeigen (Hilfe bekommen) oder Code eingeben (helfen) */
@Composable
private fun RemoteHelpSection(app: AppController, onGive: (String) -> Unit) {
    val host = app.remoteHost
    var asking by remember { mutableStateOf(false) }
    val swapFocus = focusOnSwap(host.active)
    Section("Fernhilfe", keepOpen = host.active) {
        if (host.active) {
            val now by androidx.compose.runtime.produceState(de.aze.iptv.RemoteHelpTime.now(), host.code) {
                while (true) { value = de.aze.iptv.RemoteHelpTime.now(); delay(1_000) }
            }
            val left = ((host.expiresAt - now) / 1000).coerceAtLeast(0)
            Text("Code für deinen Helfer:", color = Palette.TextSoft, fontSize = 14.sp)
            Text(
                de.aze.iptv.data.RemoteCrypto.pretty(host.code.orEmpty()),
                color = Palette.Text, fontSize = 44.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 4.sp,
            )
            Text(
                "Per WhatsApp oder Telefon weitergeben. Noch ${left / 60}:${"%02d".format(left % 60)} min – " +
                    "nach 10 Minuten bleibt die Fernhilfe nur offen, solange der Helfer etwas macht (je Aktion 1 Minute).",
                color = Palette.TextMuted, fontSize = 13.sp,
            )
            Text(
                when {
                    host.connected -> "Helfer ist verbunden." + (host.lastAction?.let { " Zuletzt: $it" } ?: "")
                    host.online -> "Bereit – warte auf den Helfer …"
                    else -> "Verbinde mit dem Briefkasten …"
                },
                color = if (host.connected) Palette.Accent else Palette.TextSoft, fontSize = 14.sp,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                QrCode("$REMOTE_HELP_URL#c=${host.code}", 120.dp)
                Text(
                    "Steht der Helfer neben dir: diesen QR-Code mit dem Handy scannen – dann ist er sofort verbunden.",
                    color = Palette.TextMuted, fontSize = 13.sp, modifier = Modifier.weight(1f),
                )
            }
            TvButton("Fernhilfe beenden", modifier = Modifier.focusRequester(swapFocus), danger = true, onClick = { host.stop("selbst beendet") })
        } else {
            Text(
                "Jemand soll deine Playlists einrichten, ohne vorbeizukommen? „Fernhilfe erlauben“ zeigt einen Code – " +
                    "den gibst du ihm per WhatsApp oder Telefon. Er kann dann 10 Minuten lang (länger, solange er etwas macht) " +
                    "Playlists hinzufügen, korrigieren, ein- und ausschalten und die Senderliste sortieren und ausblenden. " +
                    "Alles geht verschlüsselt über einen Briefkasten im Internet; danach liegt alles nur auf dieser Box.",
                color = Palette.TextMuted, fontSize = 13.sp,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TvButton("Fernhilfe erlauben – Code zeigen", modifier = Modifier.focusRequester(swapFocus), onClick = { host.start() })
                TvButton("Fernhilfe geben – Code eingeben", onClick = { asking = true })
            }
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                QrCode(REMOTE_HELP_URL, 110.dp)
                Text(
                    "Helfen geht auch vom iPhone oder PC: QR-Code scannen oder $REMOTE_HELP_URL öffnen, " +
                        "Code der anderen Box eingeben – fertig. Tipp: als Lesezeichen bzw. „Zum Home-Bildschirm“ speichern.",
                    color = Palette.TextMuted, fontSize = 13.sp, modifier = Modifier.weight(1f),
                )
            }
        }
    }
    if (asking) {
        InputDialog(
            "Code von der anderen Box (z. B. K7M4-Q2XP)", "", password = false, keyboard = KeyboardType.Text,
            onDone = { code -> asking = false; onGive(code) },
            onCancel = { asking = false },
        )
    }
}

@Composable
private fun RefreshSection(app: AppController) {
    Section("Senderliste aktualisieren") {
        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            intervals.forEach { (hours, label) ->
                TvButton(label, selected = app.refreshHours == hours, onClick = { app.updateRefreshHours(hours) })
            }
        }
        val last = if (app.lastRefresh > 0) SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.GERMANY).format(Date(app.lastRefresh)) else "noch nie"
        Text("Zuletzt aktualisiert: $last", color = Palette.TextMuted, fontSize = 13.sp)
        TvButton(if (app.loading) "Wird aktualisiert …" else "Jetzt aktualisieren", onClick = { app.refreshNow() })
    }
}

/** Öffentliche EPG-Quellen zum Antippen (XMLTV, gz) */
private val epgPresets = listOf(
    "Deutschland (epgshare01)" to "https://epgshare01.online/epgshare01/epg_ripper_DE1.xml.gz",
    "Türkei (epgshare01)" to "https://epgshare01.online/epgshare01/epg_ripper_TR1.xml.gz",
)

@Composable
private fun EpgSection(app: AppController) {
    var adding by remember { mutableStateOf(false) }
    Section("Programmzeitschrift (EPG)") {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            TvButton("EPG an", selected = app.epgEnabled, onClick = { app.updateEpgEnabled(true) })
            TvButton("EPG aus", selected = !app.epgEnabled, onClick = { app.updateEpgEnabled(false) })
        }
        Text(
            if (app.epgEnabled)
                "EPG an: Unter den Sendern steht, was gerade läuft. Dafür lädt die App alle paar Stunden die Programmdaten " +
                    "(oft über 100 MB) und rechnet sie im Hintergrund um – auf schwächeren Geräten kann das kurz bremsen."
            else
                "EPG aus: Keine Programmdaten – die App lädt und rechnet nichts im Hintergrund, startet schneller und läuft am flüssigsten. " +
                    "Empfohlen, wenn du das laufende Programm nicht brauchst.",
            color = Palette.TextMuted, fontSize = 13.sp,
        )
        // Aziz 07.12.: Technisches (Zuordnung, Quellen, Zeitverschiebung, Status) nur bei „Erweiterte Einstellungen“
        if (app.expertMode) {
            Text(
                "Das Programm wird automatisch zugeordnet: zuerst über tvg-id aus der Senderliste, dann über tvg-name und den Sendernamen " +
                    "(„DE: Das Erste HD“ passt auch zu „Das Erste“). Fehlt ein Programm, im Bild OK lang → „Programm (EPG)“ den Sender von Hand zuordnen.",
                color = Palette.TextMuted, fontSize = 13.sp,
            )
            val own = remember(app.sources) { app.epgFromSources() }
            Text("Vom Anbieter / aus der Playlist", color = Palette.TextSoft, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            if (own.isEmpty()) Text("Keine – die Playlist enthält keine EPG-Adresse (url-tvg).", color = Palette.TextMuted, fontSize = 13.sp)
            own.forEach { EpgSourceRow(app, it, removable = false) }
        }
    }
    if (!app.expertMode) return
    Section("Weitere EPG-Quellen", expert = true) {
        Text(
            "Für Listen ohne oder mit lückenhaftem Programm: XMLTV-Adressen anderer Anbieter oder öffentliche Listen hinzufügen (.xml oder .xml.gz). " +
                "Alle Quellen werden zusammengeführt.",
            color = Palette.TextMuted, fontSize = 13.sp,
        )
        app.epgExtra.forEach { u -> EpgSourceRow(app, u, removable = true) }
        Text(
            "Zeiten falsch (z. B. türkisches Programm 1–2 Stunden versetzt)? Bei der Quelle mit „− 1 h“ / „+ 1 h“ korrigieren. " +
                "Zeitangaben mit Zeitzone in der Datei rechnet die App automatisch in deine Uhrzeit um.",
            color = Palette.TextMuted, fontSize = 12.sp,
        )
        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            TvButton("+ Eigene Adresse", onClick = { adding = true })
            epgPresets.filter { it.second !in app.epgExtra }.forEach { (label, url) ->
                TvButton("+ $label", onClick = { app.addEpgUrl(url) })
            }
        }
    }
    Section("EPG-Status", expert = true) {
        // im Hintergrund zählen – bei sehr großen Listen stand sonst die Bedienung
        val withEpg by androidx.compose.runtime.produceState(-1, app.epg, app.lineup) {
            val epg = app.epg; val all = app.lineup.all
            value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { all.count { epg.idFor(it.channel) != null } }
        }
        Text(
            if (app.epg.channelCount > 0) "${if (withEpg < 0) "…" else withEpg.toString()} von ${app.lineup.all.size} Sendern haben Programm · eigene Zuordnungen: ${app.epgMap.size}"
            else "Noch keine Programmdaten geladen",
            color = Palette.TextSoft, fontSize = 13.sp,
        )
        if (app.epgReport.isNotEmpty()) Text(app.epgReport, color = Palette.TextMuted, fontSize = 13.sp)
        TvButton(if (app.epgLoading) "Wird geladen …" else "Programm jetzt laden", onClick = { app.refreshEpg() })
    }
    if (adding) {
        InputDialog(
            label = "EPG-Adresse (XMLTV, auch .gz)",
            initial = "",
            password = false,
            keyboard = KeyboardType.Uri,
            onDone = {
                adding = false
                app.addEpgUrl(it)
            },
            onCancel = { adding = false },
        )
    }
}

@Composable
private fun EpgSourceRow(app: AppController, url: String, removable: Boolean) {
    val h = app.epgShifts[url] ?: 0
    Row(
        modifier = Modifier.horizontalScroll(rememberScrollState()),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(shortUrl(url), color = Palette.Text, fontSize = 13.sp, maxLines = 1, modifier = Modifier.widthIn(max = 420.dp))
        Text(if (h == 0) "Zeit ±0 h" else "Zeit ${if (h > 0) "+" else ""}$h h", color = if (h == 0) Palette.TextMuted else Palette.Highlight, fontSize = 13.sp)
        TvButton("− 1 h", onClick = { app.shiftEpg(url, h - 1) })
        TvButton("+ 1 h", onClick = { app.shiftEpg(url, h + 1) })
        if (removable) TvButton("Entfernen", danger = true, onClick = { app.removeEpgUrl(url) })
    }
}

/** Adresse ohne Login-Daten anzeigen */
private fun shortUrl(u: String): String =
    u.substringBefore('?').let { if (u.contains("password=")) "$it (mit Login)" else it }

@Composable
private fun AutostartSection(app: AppController) {
    val context = LocalContext.current
    Section("Autostart") {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            TvButton("Aus", selected = !app.autostart, onClick = { app.updateAutostart(false) })
            TvButton("Beim Einschalten starten", selected = app.autostart, onClick = { app.updateAutostart(true) })
        }
        if (app.autostart && android.os.Build.VERSION.SDK_INT >= 29 && !android.provider.Settings.canDrawOverlays(context)) {
            Text(
                "Dieses Gerät braucht dafür die Erlaubnis „Über anderen Apps anzeigen“. Ohne sie startet die App nach dem Einschalten nicht von selbst.",
                color = Palette.Accent, fontSize = 13.sp,
            )
            TvButton("Erlaubnis öffnen", onClick = {
                val i = android.content.Intent(
                    android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    android.net.Uri.parse("package:${context.packageName}"),
                ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                val ok = runCatching { context.startActivity(i) }.isSuccess
                if (!ok) app.message = "Dieses Gerät bietet die Einstellung nicht an. Autostart klappt hier evtl. nicht."
            })
        }
    }
}

@Composable
private fun PhoneInputSection(app: AppController) {
    var server by remember { mutableStateOf<PhoneInputServer?>(null) }
    var address by remember { mutableStateOf<String?>(null) }

    DisposableEffect(Unit) {
        onDispose { server?.stop() }
    }

    val swapFocus = focusOnSwap(server != null)
    Section("Playlist vom Handy eingeben", keepOpen = server != null) {
        val s = server
        if (s == null) {
            Text(
                "Handy und Fernseher müssen im selben WLAN sein. Die Eingabe ist nur 5 Minuten offen und braucht einen Code.",
                color = Palette.TextMuted, fontSize = 13.sp,
            )
            TvButton("Handy-Eingabe starten", modifier = Modifier.focusRequester(swapFocus), onClick = {
                val ip = PhoneInputServer.localAddress()
                if (ip == null) {
                    app.message = "Keine WLAN-/LAN-Adresse gefunden. Ist das Gerät mit dem Heimnetz verbunden?"
                    return@TvButton
                }
                val srv = PhoneInputServer(
                    onSource = { src ->
                        app.addSource(src)
                        app.message = "Playlist „${src.name}“ vom Handy übernommen."
                    },
                    onYoutube = { link, name -> app.addYoutube(link, name) },
                    onStopped = { server = null },
                )
                if (srv.start()) {
                    address = "http://$ip:${srv.port}"
                    server = srv
                } else {
                    app.message = "Handy-Eingabe konnte nicht gestartet werden."
                }
            })
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) {
                // QR-Code: mit der Handy-Kamera scannen – öffnet die Seite mit dem Code schon eingetragen
                QrCode("${address ?: ""}/?c=${s.code}")
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("QR-Code mit der Handy-Kamera scannen – oder im Browser öffnen:", color = Palette.TextSoft, fontSize = 14.sp)
                    Text(address ?: "", color = Palette.Accent, fontSize = 26.sp, fontWeight = FontWeight.SemiBold)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("Code:", color = Palette.TextSoft, fontSize = 18.sp)
                        Text(s.code, color = Palette.Accent, fontSize = 30.sp, fontWeight = FontWeight.SemiBold)
                    }
                    LinkOpenButton(address?.let { "$it/?c=${s.code}" } ?: "", "🔗 Hier auf dem Gerät öffnen")
                }
            }
            Text("Schließt sich nach der Eingabe oder nach 5 Minuten von selbst.", color = Palette.TextMuted, fontSize = 13.sp)
            TvButton("Beenden", modifier = Modifier.focusRequester(swapFocus), onClick = { s.stop() })
        }
    }
}

/** Senderliste am Handy oder PC bearbeiten (Ziehen zum Sortieren). */
@Composable
private fun WebEditSection(app: AppController) {
    var server by remember { mutableStateOf<WebEditServer?>(null) }
    var address by remember { mutableStateOf<String?>(null) }
    DisposableEffect(Unit) { onDispose { server?.stop() } }

    val swapFocus = focusOnSwap(server != null)
    Section("Senderliste & YouTube am Handy/PC bearbeiten", keepOpen = server != null) {
        val s = server
        if (s == null) {
            Text(
                "Gruppen und Sender im Browser per Ziehen sortieren, ein- und ausblenden, Gruppen umbenennen. " +
                    "Gleiches WLAN nötig; mit Code geschützt.",
                color = Palette.TextMuted, fontSize = 13.sp,
            )
            TvButton("Web-Bearbeitung starten", modifier = Modifier.focusRequester(swapFocus), onClick = {
                val ip = PhoneInputServer.localAddress()
                if (ip == null) {
                    app.message = "Keine WLAN-/LAN-Adresse gefunden. Ist das Gerät mit dem Heimnetz verbunden?"
                    return@TvButton
                }
                val srv = WebEditServer(
                    groups = { app.editGroups },
                    hiddenChannels = { app.hiddenChannels },
                    onSave = { edits, snap -> app.applyWebEdit(edits, snap) },
                    onStopped = { server = null },
                    yt = object : de.aze.iptv.data.YtBridge {
                        override fun list() = app.youtube
                        override fun add(link: String, name: String) = app.addYoutube(link, name)
                        override fun remove(id: String) { app.youtube.firstOrNull { it.id == id }?.let { app.removeYoutube(it) } }
                        override fun import(entries: List<de.aze.iptv.data.YtEntry>) = app.importYoutube(entries)
                    },
                )
                if (srv.start()) {
                    address = "http://$ip:${srv.port}"
                    server = srv
                } else {
                    app.message = "Web-Bearbeitung konnte nicht gestartet werden."
                }
            })
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) {
                // QR-Code: mit der Handy-Kamera scannen – öffnet die Seite mit dem Code schon eingetragen
                QrCode("${address ?: ""}/?c=${s.code}")
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("QR-Code mit der Handy-Kamera scannen – oder im Browser öffnen:", color = Palette.TextSoft, fontSize = 14.sp)
                    Text(address ?: "", color = Palette.Accent, fontSize = 26.sp, fontWeight = FontWeight.SemiBold)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("Code:", color = Palette.TextSoft, fontSize = 18.sp)
                        Text(s.code, color = Palette.Accent, fontSize = 30.sp, fontWeight = FontWeight.SemiBold)
                    }
                    LinkOpenButton(address?.let { "$it/?c=${s.code}" } ?: "", "🔗 Hier auf dem Gerät öffnen")
                }
            }
            Text("Bleibt offen, solange du bearbeitest; schließt sich 30 Minuten nach der letzten Änderung.", color = Palette.TextMuted, fontSize = 13.sp)
            TvButton("Beenden", modifier = Modifier.focusRequester(swapFocus), onClick = { s.stop() })
        }
    }
}

@Composable
private fun YouTubeSection(app: AppController) {
    Section("YouTube Live") {
        Text("Abspielen", color = Palette.TextSoft, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            TvButton("Im Player der App", selected = !app.youtubeExternal, onClick = { app.updateYoutubeExternal(false) })
            TvButton("In der YouTube-App", selected = app.youtubeExternal, onClick = { app.updateYoutubeExternal(true) })
        }
        Text(
            "Zeigt dein Gerät bei YouTube-Sendern nur Ton ohne Bild, „In der YouTube-App“ wählen: Der Sender startet dann " +
                "in der offiziellen YouTube-App, mit Zurück geht es hierher zurück.",
            color = Palette.TextMuted, fontSize = 13.sp,
        )
        Text(
            "YouTube-Livesender erscheinen als eigene Gruppe „YouTube Live“. Am besten den Kanal-Link eintragen " +
                "(z. B. youtube.com/@trthaber) – dann läuft immer der aktuelle Livestream. " +
                "Es laufen nur Kanäle, die das Einbetten erlauben.",
            color = Palette.TextMuted, fontSize = 13.sp,
        )
        app.youtube.forEachIndexed { i, e ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(e.name, color = Palette.Text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    Text(if (e.isChannel) "Kanal · immer der aktuelle Livestream" else "Einzelnes Video", color = Palette.TextMuted, fontSize = 14.sp)
                }
                if (i > 0) TvButton("▲", onClick = { app.moveYoutube(e, -1) })
                if (i < app.youtube.size - 1) TvButton("▼", onClick = { app.moveYoutube(e, +1) })
                TvButton("Löschen", danger = true, onClick = { app.removeYoutube(e) })
            }
        }
        val open = de.aze.iptv.data.YouTube.suggestions.filter { (n, _) -> app.youtube.none { it.name == n } }
        if (open.isNotEmpty()) {
            Text("Vorschläge (offizielle Kanäle, frei auf YouTube) – antippen zum Hinzufügen:", color = Palette.TextSoft, fontSize = 14.sp)
            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                open.forEach { (n, ref) -> TvButton("+ $n", onClick = { app.addYoutube(ref, n) }) }
            }
        }

        var name by remember { mutableStateOf("") }
        var link by remember { mutableStateOf("") }
        Text("Eigener Kanal:", color = Palette.TextSoft, fontSize = 14.sp)
        InputRow("Name", name, placeholder = "z. B. TRT Haber") { name = it }
        InputRow("Kanal- oder Video-Link", link, placeholder = "youtube.com/@kanal", keyboard = KeyboardType.Uri) { link = it }
        TvButton(if (link.isBlank()) "Hinzufügen (Link fehlt)" else "Hinzufügen", onClick = {
            if (link.isBlank()) return@TvButton
            app.addYoutube(link, name)
            name = ""; link = ""
        })
    }
}

/** Aussehen (unter „Bedienung“): Farbschema und Schriftfarbe. */
@Composable
private fun AppearanceSection(app: AppController) {
    Section("Aussehen", startOpen = true) {
        // Sprache (Aziz 16.12.): Überschrift immer in allen drei Sprachen – so findet man sie in jeder Sprache
        Text("Sprache · Language · Dil", color = Palette.TextSoft, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            TvButton("Deutsch", selected = app.appLang == I18n.DE, onClick = { app.updateAppLang(I18n.DE) })
            TvButton("English", selected = app.appLang == I18n.EN, onClick = { app.updateAppLang(I18n.EN) })
            TvButton("Türkçe", selected = app.appLang == I18n.TR, onClick = { app.updateAppLang(I18n.TR) })
            TvButton("Wie das Gerät", selected = app.appLang.isEmpty(), onClick = { app.updateAppLang("") })
        }
        // Stil: ändert Ecken, Fokus und Poster (nur Zeichnen, macht nichts langsamer) und stellt passende Farben ein
        Text("Stil", color = Palette.TextSoft, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            AppStyle.entries.forEach { st ->
                TvButton(st.title, selected = app.appStyle == st, onClick = { app.updateStyle(st) })
            }
        }
        Text(app.appStyle.desc + ". Farben lassen sich danach frei ändern.", color = Palette.TextMuted, fontSize = 13.sp)
        // Aurora-Farben (neues Design) gleich hier – das reicht den meisten
        val auroraFirst = Schemes.withIndex().filter { it.value.name.startsWith("Aurora") }
        Text("Farbe", color = Palette.TextSoft, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            auroraFirst.forEach { (i, sc) ->
                TvButton("● " + sc.name.removePrefix("Aurora").trim().ifEmpty { "Minz" }, selected = app.schemeIndex == i, onClick = { app.updateScheme(i) })
            }
        }
    }
    // Aziz 07.12.: alles Weitere nur bei „Erweiterte Einstellungen“
    if (app.expertMode) Section("Aussehen – mehr", expert = true) {
        // Geräteart: wird selbst erkannt, lässt sich aber festlegen (z. B. TV-Box, die sich als Tablet meldet)
        Text("Gerät", color = Palette.TextSoft, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            TvButton("Automatisch", selected = app.deviceMode == 0, onClick = { app.updateDeviceMode(0) })
            DeviceKind.entries.forEachIndexed { i, k ->
                TvButton(k.title, selected = app.deviceMode == i + 1, onClick = { app.updateDeviceMode(i + 1) })
            }
        }
        Text(
            "Erkannt: ${Device.detected.title}. Fernseher = Bedienung mit der Fernbedienung · Tablet und Handy = Knöpfe zum Antippen, " +
                "größere Tippflächen · Handy und Tablet drehen sich mit (hoch und quer).",
            color = Palette.TextMuted, fontSize = 13.sp,
        )
        // Schnellmenü (OK lang beim Fernsehen): zwei Formen zur Wahl (Aziz 30.11.)
        Text("Schnellmenü", color = Palette.TextSoft, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            TvButton("Leiste unten", selected = app.quickStyle == 0, onClick = { app.updateQuickStyle(0) })
            TvButton("Seitenleiste rechts", selected = app.quickStyle == 1, onClick = { app.updateQuickStyle(1) })
            // eigene Reihenfolge verwerfen (Aziz 16.12.: verschoben wird im Schnellmenü selbst mit OK lang)
            if (app.quickLayout.isNotEmpty()) TvButton("Reihenfolge wie vorgegeben", onClick = { app.updateQuickLayout(""); app.message = "Schnellmenü wieder in der vorgegebenen Reihenfolge" })
        }
        Text(
            "Das Menü bei OK lang: große Kacheln unten im Bild oder eine Liste am rechten Rand. Selten Gebrauchtes steht unter „Mehr …“. " +
                "Reihenfolge ändern: im Schnellmenü lange OK auf einen Eintrag, dann verschieben (über das Ende hinaus = unter „Mehr …“), OK legt ab.",
            color = Palette.TextMuted, fontSize = 13.sp,
        )
        // bisherige Farbschemata (die Aurora-Farben stehen oben unter „Farbe“)
        val classic = Schemes.withIndex().filter { !it.value.name.startsWith("Aurora") }
        Text("Farbschema – klassisch", color = Palette.TextSoft, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            classic.forEach { (i, sc) ->
                TvButton(sc.name, selected = app.schemeIndex == i, onClick = { app.updateScheme(i) })
            }
        }
        Text("Schriftfarbe", color = Palette.TextSoft, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            TextColors.forEachIndexed { i, (name, _) ->
                TvButton(name, selected = app.textColorIndex == i, onClick = { app.updateTextColor(i) })
            }
        }
    }
}

/**
 * Ablauf der Playlist als Ampel: groß und farbig, mit Resttagen und Datum (grün > 30 Tage, gelb < 30, rot < 7 / abgelaufen).
 */
@Composable
private fun AccountLight(acc: de.aze.iptv.data.AccountInfo, modifier: Modifier = Modifier) {
    val now = System.currentTimeMillis()
    val lvl = acc.level(now)
    val red = androidx.compose.ui.graphics.Color(0xFFC62828)
    val yellow = androidx.compose.ui.graphics.Color(0xFFF9A825)
    val green = androidx.compose.ui.graphics.Color(0xFF2E7D32)
    val bg = when (lvl) {
        de.aze.iptv.data.AccountInfo.Level.OK -> green
        de.aze.iptv.data.AccountInfo.Level.WARN -> yellow
        de.aze.iptv.data.AccountInfo.Level.BAD -> red
    }
    // auf Gelb dunkle Schrift, sonst weiß
    val fg = if (lvl == de.aze.iptv.data.AccountInfo.Level.WARN) androidx.compose.ui.graphics.Color(0xFF1B1B1B) else androidx.compose.ui.graphics.Color.White
    Row(
        modifier.padding(top = 6.dp).background(bg, RoundedCornerShape(12.dp)).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // kleine Ampel: das passende Licht leuchtet
        Column(
            Modifier.background(androidx.compose.ui.graphics.Color(0xFF151515), RoundedCornerShape(8.dp)).padding(5.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            listOf(
                de.aze.iptv.data.AccountInfo.Level.BAD to red,
                de.aze.iptv.data.AccountInfo.Level.WARN to yellow,
                de.aze.iptv.data.AccountInfo.Level.OK to green,
            ).forEach { (l, c) ->
                Box(
                    Modifier.size(16.dp)
                        .background(if (l == lvl) c else c.copy(alpha = 0.22f), androidx.compose.foundation.shape.CircleShape)
                        .then(if (l == lvl) Modifier.border(1.5.dp, androidx.compose.ui.graphics.Color.White, androidx.compose.foundation.shape.CircleShape) else Modifier),
                )
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            val days = acc.daysLine(now)
            Text(days ?: acc.dateLine(now), color = fg, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
            if (days != null) Text(acc.dateLine(now), color = fg, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            acc.extraLine()?.let { Text(it, color = fg.copy(alpha = 0.85f), fontSize = 13.sp) }
        }
    }
}

/** Knöpfe „Filme-/Serien-Kategorien ausblenden“ (je Playlist) samt Dialog – im Abschnitt „Senderliste bearbeiten“. */
@Composable
private fun VodHideButtons(app: AppController, only: Boolean? = null) {
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    // geladene Kategorien für den Dialog: Playlist, Serien?, Kategorien
    var vod by remember { mutableStateOf<Triple<de.aze.iptv.data.PlaylistSource, Boolean, List<de.aze.iptv.data.VodCategory>>?>(null) }
    var loading by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    vod?.let { (src, series, cats) ->
        val kind = if (series) "Serien" else "Filme"
        HideListDialog(
            title = "$kind: Kategorien ausblenden",
            hint = "Haken = Kategorie wird bei $kind nicht angezeigt",
            entries = cats.map { c -> HideEntry(c.id, c.name, "", app.isVodHidden(src.id, series, c.id)) },
            onApply = { ids -> app.setVodHidden(src.id, series, cats.map { it.id }, ids) },
            onClose = { vod = null },
        )
    }
    fun open(src: de.aze.iptv.data.PlaylistSource, series: Boolean) {
        if (busy) return
        busy = true
        loading = "Kategorien werden geladen …"
        scope.launch {
            val cats = runCatching {
                val p = app.vodProvider(src)
                if (series) p.seriesCategories() else p.movieCategories()
            }.getOrDefault(emptyList()).let { l ->
                if (app.adultFilter) l.filterNot { de.aze.iptv.data.AdultFilter.isAdult(it.name) } else l
            }
            busy = false
            loading = if (cats.isEmpty()) "Keine ${if (series) "Serien" else "Filme"} in „${src.name}“ gefunden." else null
            if (cats.isNotEmpty()) vod = Triple(src, series, cats)
        }
    }
    val sources = app.vodSources
    sources.forEach { src ->
        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            val suffix = if (sources.size > 1) " (${src.name})" else ""
            if (only != true) TvButton("Filme-Kategorien ausblenden$suffix", selected = true, onClick = { open(src, false) })
            if (only != false) TvButton("Serien-Kategorien ausblenden$suffix", selected = true, onClick = { open(src, true) })
        }
    }
    loading?.let { Text(it, color = Palette.TextMuted, fontSize = 13.sp) }
}

/**
 * Einblenden (Aziz 07.12.): Ausgeblendet wird direkt in der Liste (langes OK + Rückfrage). Hier steht alles, was
 * ausgeblendet ist – OK auf einen Eintrag blendet ihn wieder ein. Markierung rückt danach auf den nächsten Eintrag.
 */
@Composable
private fun HiddenLiveSection(app: AppController) {
    var bulk by remember { mutableStateOf(false) }
    var askAll by remember { mutableStateOf(false) }
    val groups = app.hiddenGroupList()
    val chans = app.hiddenChannelList()
    val rows = groups.map { g -> Triple(g, true, listOfNotNull(g.sub.takeIf { app.sources.size > 1 && it.isNotBlank() }, g.count?.let { if (it == 1) "1 Sender" else "$it Sender" }).joinToString(" · ")) } +
        chans.map { c -> Triple(c, false, "in „${c.sub}“") }
    val refocus = rememberRefocus(rows.size)
    Section("Ausgeblendete Sender & Gruppen", startOpen = true) {
        if (rows.isEmpty()) {
            NothingHidden(
                "Nichts ausgeblendet.",
                Device.hint("Ausblenden: in der Senderliste lange OK auf einen Sender oder eine Gruppe drücken.", "Ausblenden: in der Senderliste lange auf einen Sender oder eine Gruppe tippen."),
            )
        } else {
            Text(Device.hint("OK auf einen Eintrag = wieder einblenden. Er ist sofort wieder in der Senderliste.", "Eintrag antippen = wieder einblenden."), color = Palette.TextMuted, fontSize = Type.Hint)
            rows.forEachIndexed { i, (e, isGroup, sub) ->
                if (i == 0 && isGroup) SubHead("Gruppen (${groups.size})")
                if (!isGroup && (i == 0 || rows[i - 1].second)) SubHead("Sender (${chans.size})")
                HiddenRow(e.name, sub, isGroup, Modifier.focusRequester(refocus.req(i))) {
                    refocus.after(i, rows.size)
                    if (isGroup) app.showGroupAgain(e.key) else app.showChannelAgain(e.key)
                    app.message = "„${e.name}“ ist wieder in der Senderliste."
                }
            }
            if (rows.size > 1) TvButton("Alle wieder einblenden", icon = LineIcon.EYE, onClick = { askAll = true })
        }
        if (app.expertMode) {
            SubHead("Erweitert: viele Gruppen auf einmal")
            TvButton("Gruppen ausblenden (Liste) …", onClick = { bulk = true })
        }
    }
    if (bulk) HideGroupsDialog(app) { bulk = false }
    if (askAll) ConfirmDialog(
        "Alles wieder einblenden?", "${rows.size} Einträge erscheinen wieder in der Senderliste.", "Einblenden", danger = false,
        onYes = { askAll = false; app.showAllLiveAgain() }, onNo = { askAll = false },
    )
}

/** Filme bzw. Serien: ausgeblendete Kategorien wieder einblenden (Aziz 07.12.) */
@Composable
private fun HiddenVodSection(app: AppController, series: Boolean) {
    var askAll by remember { mutableStateOf(false) }
    val kindKey = if (series) "s" else "m"
    val kind = if (series) "Serien" else "Filmen"
    val allKeys = app.vodHidden
    val keys = allKeys.filter { it.split('|').getOrNull(1) == kindKey }.toSet()
    val names = app.vodHiddenNames
    // Ältere Einträge (aus dem Sammel-Dialog) haben keinen Namen gespeichert: Kategorien einmal nachladen
    LaunchedEffect(keys) {
        val missing = keys.filter { it !in names }.groupBy { it.substringBeforeLast('|') } // "playlist|m"
        missing.forEach { (pk, list) ->
            val src = app.sources.firstOrNull { it.id == pk.substringBefore('|') } ?: return@forEach
            val series = pk.endsWith("|s")
            val cats = runCatching { val p = app.vodProvider(src); if (series) p.seriesCategories() else p.movieCategories() }.getOrDefault(emptyList())
            val byId = cats.associate { it.id to it.name.trim() }
            app.rememberVodNames(list.mapNotNull { k -> byId[k.substringAfterLast('|')]?.let { k to it } }.toMap())
        }
    }
    val multi = app.vodSources.size > 1
    // sortiert: je Playlist (bei mehreren), dann Name
    val rows = keys.map { k ->
        val parts = k.split('|')
        val head = if (multi) app.playlistName(parts.getOrNull(0)) else ""
        Triple(k, head, names[k] ?: "Kategorie ${parts.drop(2).joinToString("|")}")
    }.sortedWith(compareBy({ it.second }, { it.third.lowercase() }))
    val refocus = rememberRefocus(rows.size)
    Section("Ausgeblendete Kategorien", startOpen = true) {
        if (rows.isEmpty()) {
            NothingHidden(
                "Keine Kategorie ausgeblendet.",
                Device.hint("Ausblenden: bei $kind lange OK auf eine Kategorie drücken.", "Ausblenden: bei $kind lange auf eine Kategorie tippen."),
            )
        } else {
            Text(Device.hint("OK auf eine Kategorie = wieder einblenden.", "Kategorie antippen = wieder einblenden."), color = Palette.TextMuted, fontSize = Type.Hint)
            rows.forEachIndexed { i, (k, head, name) ->
                if (head.isNotBlank() && (i == 0 || rows[i - 1].second != head)) SubHead(head)
                HiddenRow(name, null, true, Modifier.focusRequester(refocus.req(i))) {
                    refocus.after(i, rows.size)
                    app.showVodAgain(k)
                    app.message = "„$name“ ist wieder da."
                }
            }
            if (rows.size > 1) TvButton("Alle wieder einblenden", icon = LineIcon.EYE, onClick = { askAll = true })
        }
        // Aziz 08.12.: wird oft gebraucht – immer da, nicht erst mit „Erweitert“
        SubHead("Viele Kategorien auf einmal ausblenden")
        VodHideButtons(app, only = series)
    }
    if (askAll) ConfirmDialog(
        "Alle wieder einblenden?", "${rows.size} Kategorien erscheinen wieder bei $kind.", "Einblenden", danger = false,
        onYes = { askAll = false; app.showVodAgain(keys) }, onNo = { askAll = false },
    )
}

/**
 * „Listen bearbeiten“ (Aziz 07.12.): oben drei Unterkategorien Live-TV · Filme · Serien als Karten im Startauswahl-Look.
 * Markieren wechselt sofort; ▶ aus der linken Leiste landet auf der gewählten.
 */
@Composable
private fun ListsTabs(app: AppController, tab: Int, onTab: (Int) -> Unit) {
    val slot = LocalFirstSection.current
    val firstReq = remember(slot) { slot?.takeIf { !it.taken }?.let { it.taken = true; it.req } }
    val vodS = app.vodHidden.count { it.split('|').getOrNull(1) == "s" }
    val tabs = listOf(
        Triple("Live-TV", LineIcon.TV, Tints.Live) to app.hiddenLiveCount,
        Triple("Filme", LineIcon.MOVIE, Tints.Film) to app.vodHidden.size - vodS,
        Triple("Serien", LineIcon.SERIES, Tints.Series) to vodS,
    )
    Row(horizontalArrangement = Arrangement.spacedBy(Space.M), modifier = Modifier.fillMaxWidth().padding(vertical = Space.XS)) {
        tabs.forEachIndexed { i, (t, n) ->
            val (label, icon, tint) = t
            val sel = i == tab
            Focusable(
                modifier = Modifier.weight(1f).then(if (sel && firstReq != null) Modifier.focusRequester(firstReq) else Modifier),
                onClick = { if (!sel) onTab(i); qaLog("LISTEN_TAB $label") },
                onFocus = { if (!sel) { onTab(i); qaLog("LISTEN_TAB $label") } },
                qaName = "TAB $label",
            ) { focused ->
                val shape = RoundedCornerShape(18.dp)
                Row(
                    Modifier
                        .fillMaxWidth()
                        .focusGrow(focused, 0.03f)
                        .glowCard(tint, focused = focused, shape = shape, strength = if (sel) 1.5f else 0.6f)
                        .heightIn(min = 52.dp + Device.touchPad)
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (!Device.isPhone) IconDisc(icon, tint, 34.dp, focused = focused || sel)
                    Column(Modifier.weight(1f)) {
                        Text(
                            label, color = if (sel || focused) Palette.Text else Palette.TextSoft, fontSize = Type.Body,
                            fontWeight = if (sel || focused) Type.Strong else Type.Medium, maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        )
                        Text(
                            if (n == 0) "nichts ausgeblendet" else "$n ausgeblendet",
                            color = if (n > 0) Palette.TextSoft else Palette.TextMuted, fontSize = Type.Small, maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

/** Markierung nach dem Einblenden auf den nächsten Eintrag (die Zeile verschwindet ja) */
private class Refocus(n0: Int) {
    var reqs: List<FocusRequester> = List(n0) { FocusRequester() }
    var pendingIdx = -1
    var pendingN = -1
    fun req(i: Int) = reqs.getOrElse(i) { FocusRequester() }
    fun after(i: Int, n: Int) { pendingIdx = i; pendingN = n }
}

@Composable
private fun rememberRefocus(n: Int): Refocus {
    val r = remember { Refocus(n) }
    if (r.reqs.size != n) r.reqs = List(n) { FocusRequester() }
    val head = LocalFirstSection.current
    LaunchedEffect(n) {
        // erst wenn die Liste wirklich kürzer geworden ist (das Neuaufbauen der Senderliste läuft im Hintergrund)
        if (r.pendingIdx < 0 || n == r.pendingN) return@LaunchedEffect
        val target = minOf(r.pendingIdx, n - 1)
        r.pendingIdx = -1
        repeat(6) {
            androidx.compose.runtime.withFrameNanos { }
            val ok = if (target >= 0) runCatching { r.req(target).requestFocus() }.isSuccess
            else head?.let { h -> runCatching { h.req.requestFocus() }.isSuccess } == true
            if (ok) return@LaunchedEffect
        }
    }
    return r
}

/** Kleine Zwischenüberschrift in einem Abschnitt */
@Composable
private fun SubHead(text: String) {
    Text(text, color = Palette.TextSoft, fontSize = Type.Label, fontWeight = Type.Strong, modifier = Modifier.padding(top = Space.XS))
}

/** „Nichts ausgeblendet“ mit Hinweis, wie man ausblendet */
@Composable
private fun NothingHidden(title: String, hint: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.M)) {
        IconDisc(LineIcon.EYE, LocalAreaTint.current, 40.dp)
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, color = Palette.Text, fontSize = Type.Body, fontWeight = Type.Medium)
            Text(hint, color = Palette.TextMuted, fontSize = Type.Hint)
        }
    }
}

/** Ein ausgeblendeter Eintrag: OK = wieder einblenden */
@Composable
private fun HiddenRow(name: String, sub: String?, isGroup: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val tint = LocalAreaTint.current
    Focusable(modifier = modifier.fillMaxWidth(), onClick = onClick, qaName = "EIN $name") { focused ->
        val shape = RoundedCornerShape(14.dp)
        Row(
            Modifier
                .fillMaxWidth()
                .focusGrow(focused, 0.015f)
                .then(if (focused) Modifier.glowCard(tint, focused = true, shape = shape) else Modifier.background(Palette.Text.copy(alpha = 0.04f), shape))
                .heightIn(min = 46.dp + Device.touchPad)
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.M),
        ) {
            LineIconView(if (isGroup) LineIcon.PLAYLIST else LineIcon.TV, if (focused) Palette.Text else Palette.TextMuted, size = 18.dp, weight = 1.8f)
            Column(Modifier.weight(1f)) {
                Text(name, color = Palette.Text, fontSize = Type.Body, fontWeight = if (focused) Type.Strong else Type.Regular, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                if (!sub.isNullOrBlank()) Text(sub, color = Palette.TextMuted, fontSize = Type.Small, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                LineIconView(LineIcon.EYE, if (focused) Palette.Text else tint, size = 18.dp, weight = 1.8f)
                Text("Einblenden", color = if (focused) Palette.Text else Palette.TextSoft, fontSize = Type.Label, fontWeight = Type.Medium)
            }
        }
    }
}

/** Senderliste bearbeiten – gut sichtbar ganz oben unter „Senderliste“. */
@Composable
private fun ListEditSection(app: AppController, onEditList: () -> Unit) {
    Section("Senderliste bearbeiten", startOpen = true) {
        Text(
            "Gruppen und Sender sortieren, umbenennen, ein- und ausblenden – direkt hier am Fernseher.",
            color = Palette.TextMuted, fontSize = 13.sp,
        )
        TvButton("Senderliste bearbeiten öffnen", selected = true, onClick = onEditList)
    }
}

@Composable
private fun PlaybackSection(app: AppController, onEditList: () -> Unit, part: Int = 0) {
    if (part == 0 || part == 1) WebEditSection(app)
    if (part == 0 || part == 3) Section("IMDb-Bewertung") {
        GlyphText(
            "Die Bewertung des Anbieters (★ von 10) wird immer angezeigt. Für die echte IMDb-Bewertung einen kostenlosen " +
                "Schlüssel auf omdbapi.com holen (\"API Key\" → FREE, kommt per E-Mail) und hier eintragen.",
            color = Palette.TextMuted, fontSize = 13.sp,
        )
        InputRow("OMDb-Schlüssel", app.omdbKey, placeholder = "z. B. a1b2c3d4") { app.updateOmdbKey(it) }
    }
    if (part == 0 || part == 2) Section("Wiedergabe", startOpen = true) {
        // Reihenfolge (Aziz 03.12.): was man im Alltag ändert zuerst – Bildformat, Untertitel –, dann Bildqualität,
        // Bildwiederholrate, Puffer und Player (bleiben immer sichtbar, Wunsch von Aziz), Technik ganz unten.
        Text("Bildformat", color = Palette.TextSoft, fontSize = Type.Label, fontWeight = Type.Strong)
        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Space.S)) {
            AspectMode.entries.forEach { m ->
                TvButton(m.label, selected = app.aspectMode == m, onClick = { app.updateAspect(m) })
            }
        }
        Text(
            "Gilt für alle Sender. Im Schnellmenü (OK lang) unter „Bild“ geänderte Formate gelten nur für den jeweiligen Sender." +
                if (app.channelAspects.isNotEmpty()) " Eigene Formate: ${app.channelAspects.size} Sender." else "",
            color = Palette.TextMuted, fontSize = Type.Hint,
        )
        if (app.channelAspects.isNotEmpty()) TvButton("Eigene Formate der Sender zurücksetzen", onClick = { app.clearChannelAspects() })
        Text("Untertitel", color = Palette.TextSoft, fontSize = Type.Label, fontWeight = Type.Strong)
        Row(horizontalArrangement = Arrangement.spacedBy(Space.S)) {
            TvButton("Aus", selected = !app.subtitlesOn, onClick = { app.updateSubtitles(false) })
            TvButton("An (wenn vorhanden)", selected = app.subtitlesOn, onClick = { app.updateSubtitles(true) })
        }
        // Aziz 07.12.: alles Weitere richtet sich nach dem Gerät (z. B. 50/60 Hz wie am Fernseher eingestellt) und steht
        // nur bei „Erweiterte Einstellungen“
        if (!app.expertMode) {
            Text(
                "Bildqualität, Bildwiederholrate (50/60 Hz) und Ton richten sich nach deinem Gerät – so, wie Fernseher oder Stick " +
                    "eingestellt sind. Nichts schaltet um, keine Wartezeiten.",
                color = Palette.TextMuted, fontSize = Type.Hint,
            )
        }
        if (app.expertMode) {
        Text("Bildqualität", color = Palette.TextSoft, fontSize = Type.Label, fontWeight = Type.Strong)
        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Space.S)) {
            TvButton("Immer beste Stufe", selected = app.forceHighest, onClick = { app.updateForceHighest(true) })
            TvButton("Automatisch", selected = !app.forceHighest, onClick = { app.updateForceHighest(false) })
        }
        Text("Bildwiederholrate", color = Palette.TextSoft, fontSize = Type.Label, fontWeight = Type.Strong)
        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Space.S)) {
            TvButton("Nie umschalten", selected = !app.afr && !app.afr50, onClick = { app.updateAfr(false); app.updateAfr50(false) })
            TvButton("50 Hz in der App", selected = app.afr50, onClick = { app.updateAfr50(true) })
            TvButton("Je Sender", selected = app.afr, onClick = { app.updateAfr(true) })
        }
        Text(
            "Am ruhigsten ohne jedes Umschalten: „Nie umschalten“ wählen und die Frequenz einmal fest im Gerät einstellen – " +
                "SHIELD: Einstellungen → Gerät → Display & Ton → Auflösung → z. B. „4K 50 Hz“ bzw. „1080p 50 Hz“; " +
                "Fire TV: Einstellungen → Display & Töne → Display → Videoauflösung → „… 50 Hz“. " +
                "„50 Hz in der App“ stellt beim Öffnen der App um (beim Verlassen schaltet das Gerät zurück). " +
                "„Je Sender“ stellt bei jedem Sender passend um.",
            color = Palette.TextMuted, fontSize = Type.Hint,
        )
        Text("Puffer", color = Palette.TextSoft, fontSize = Type.Label, fontWeight = Type.Strong)
        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Space.S)) {
            BufferLevel.entries.forEach { lvl ->
                TvButton(lvl.label, selected = app.bufferLevel == lvl, onClick = { app.updateBuffer(lvl) })
            }
        }
        Text(app.bufferLevel.hint, color = Palette.TextMuted, fontSize = Type.Hint)
        Text("Player", color = Palette.TextSoft, fontSize = Type.Label, fontWeight = Type.Strong)
        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Space.S)) {
            de.aze.iptv.player.PlayerEngine.entries.forEach { e ->
                TvButton(e.label, selected = app.playerEngine == e, onClick = { app.updateEngine(e) })
            }
        }
        Text(
            "Automatisch: Media3 spielt ab; kann es einen Sender nicht abspielen, übernimmt VLC für diesen Sender. " +
                "Im Schnellmenü lässt sich das je Sender auch von Hand umschalten.",
            color = Palette.TextMuted, fontSize = Type.Hint,
        )
        TvSwitch("Multi-View (Beta)", "2 Sender gleichzeitig – jedes Bild ist eine eigene Verbindung; aus = nicht im Schnellmenü", app.multiViewOn) { app.updateMultiViewOn(!app.multiViewOn) }
        if (app.expertMode || app.showDiag) TvSwitch("Fehlersuche-Anzeige", "Messzeile oben links (Bilder/s, Vorrat, Zustand) – nur bei „Erweitert“ zu sehen", app.showDiag) { app.updateShowDiag(!app.showDiag) }
        }
        Text(
            "Schnell im Bild ändern: OK lang drücken oder Menütaste (Touch: lange tippen). " +
                "Dort gibt es Bild, Ton und Fußball-Videotext.",
            color = Palette.TextMuted, fontSize = Type.Hint,
        )
    }
    if ((part == 0 || part == 2) && app.expertMode) Section("Ton-Bild-Synchron (alle Sender)", expert = true) {
        Text(
            "Ist der Ton bei allen Sendern versetzt (z. B. durch Soundbar oder AV-Receiver), hier einstellen. " +
                "Für einzelne Sender: im Bild OK lang → „Lippensynchron“ – das gilt dann zusätzlich nur für diesen Sender.",
            color = Palette.TextMuted, fontSize = 13.sp,
        )
        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(msLabel(app.audioDelay), color = Palette.Highlight, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            TvButton("− 100", onClick = { app.updateAudioDelay(app.audioDelay - 100) })
            TvButton("− 20", onClick = { app.updateAudioDelay(app.audioDelay - 20) })
            TvButton("+ 20", onClick = { app.updateAudioDelay(app.audioDelay + 20) })
            TvButton("+ 100", onClick = { app.updateAudioDelay(app.audioDelay + 100) })
            TvButton("0", onClick = { app.updateAudioDelay(0) })
        }
        Text("Plus = Ton später, Minus = Ton früher.", color = Palette.TextMuted, fontSize = 12.sp)
        if (app.audioDelays.isNotEmpty()) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("${app.audioDelays.size} Sender mit eigenem Wert", color = Palette.TextSoft, fontSize = 13.sp)
                TvButton("Alle Senderwerte löschen", onClick = { app.clearChannelDelays() })
            }
        }
    }
}

@Composable
private fun NetworkSection(app: AppController) {
    val context = LocalContext.current
    var vpn by remember { mutableStateOf(Network.vpnActive(context)) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(5_000)
            vpn = Network.vpnActive(context)
        }
    }
    Section("Netzwerk") {
        Text(
            if (vpn) "VPN auf diesem Gerät: aktiv" else "VPN auf diesem Gerät: nicht aktiv",
            color = if (vpn) Palette.Accent else Palette.TextSoft,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
        )
        val p = app.proxy
        var type by remember { mutableStateOf(p.type) }
        var host by remember { mutableStateOf(p.host) }
        var port by remember { mutableStateOf(if (p.port > 0) p.port.toString() else "") }
        var user by remember { mutableStateOf(p.user) }
        var pass by remember { mutableStateOf(p.pass) }

        Text("Proxy nur für diese App (optional)", color = Palette.TextSoft, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ProxyType.entries.forEach { t ->
                TvButton(t.label, selected = type == t, onClick = { type = t })
            }
        }
        if (type != ProxyType.OFF) {
            InputRow("Proxy-Adresse", host, placeholder = "z. B. proxy.anbieter.com", keyboard = KeyboardType.Uri) { host = it }
            InputRow("Port", port, placeholder = "z. B. 1080", keyboard = KeyboardType.Number) { port = it.filter(Char::isDigit) }
            InputRow("Benutzer (falls nötig)", user) { user = it }
            InputRow("Passwort (falls nötig)", pass, password = true) { pass = it }
        }
        val pending = ProxySettings(type, host.trim(), port.toIntOrNull() ?: 0, user.trim(), pass)
        TvButton(if (pending == p) "Gespeichert" else "Proxy-Einstellung übernehmen", onClick = {
            app.updateProxy(pending)
            app.message = when {
                pending.type == ProxyType.OFF -> "Proxy ausgeschaltet."
                pending.active -> "Proxy aktiv: Verbindungen laufen über ${pending.host}:${pending.port}."
                else -> "Proxy unvollständig: Adresse und Port angeben."
            }
        })
    }
}

@kotlin.OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun RecentSection(app: AppController) {
    // Aziz 29.11.: nur auf Wunsch (Standard aus); Erwachsenen-Sender nur, wenn ausdrücklich erlaubt
    Section("Zuletzt gesehen", startOpen = app.recentEnabled) {
        GlyphText(
            "Zeigt in der Senderliste unter den Favoriten die Gruppe „↺ Zuletzt gesehen“: Sender, auf denen du eine Weile " +
                "geblieben bist (neueste oben, höchstens ${de.aze.iptv.data.RecentChannels.MAX}). Dort kannst du alle auf einmal " +
                "zu den Favoriten hinzufügen oder die Liste leeren. Ausschalten löscht die Liste.",
            color = Palette.TextMuted, fontSize = 13.sp,
        )
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            TvButton(if (app.recentEnabled) "✓ An" else "An", selected = app.recentEnabled, onClick = { app.updateRecentEnabled(true) })
            TvButton(if (!app.recentEnabled) "✓ Aus" else "Aus", selected = !app.recentEnabled, onClick = { app.updateRecentEnabled(false) })
        }
        if (app.recentEnabled) {
            Text("Ab wann ein Sender zählt", color = Palette.TextSoft, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                de.aze.iptv.data.RecentChannels.SECONDS.forEach { sec ->
                    TvButton("$sec s", selected = app.recentSeconds == sec, onClick = { app.updateRecentSeconds(sec) })
                }
            }
            Text("Kurzes Durchzappen zählt nicht.", color = Palette.TextMuted, fontSize = 12.sp)
            Text("Erwachsenen-Sender in die Liste aufnehmen", color = Palette.TextSoft, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                TvButton(if (!app.recentAdult) "✓ Nein" else "Nein", selected = !app.recentAdult, onClick = { app.updateRecentAdult(false) })
                TvButton(if (app.recentAdult) "✓ Ja" else "Ja", selected = app.recentAdult, onClick = { app.updateRecentAdult(true) })
            }
            Text(
                "Bei „Nein“ wird ein Erwachsenen-Sender gar nicht erst gemerkt – niemand sieht später, dass er geschaut wurde " +
                    "(erkannt an Namen und Gruppen wie XXX, Adult, 18+, Erotik, Yetişkin).",
                color = Palette.TextMuted, fontSize = 12.sp,
            )
        }
    }
}

@Composable
private fun FavoritesSection(app: AppController) {
    Section("Favoriten (Nummer 1, 2, 3 …)", startOpen = true) {
        val favs = app.lineup.groups.firstOrNull { it.isFavorites }?.channels.orEmpty()
        if (favs.isEmpty()) {
            Text("In der Senderliste auf einem Sender OK lang drücken (Touch: lange tippen) → „Zu Favoriten hinzufügen“.", color = Palette.TextMuted, fontSize = 14.sp)
        }
        favs.forEach { nc ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("${nc.number}", color = Palette.Accent, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.widthIn(min = 40.dp))
                Text(nc.channel.name, color = Palette.Text, fontSize = 18.sp, modifier = Modifier.weight(1f))
                TvButton("▲", onClick = { app.moveFavorite(nc.channel, -1) })
                TvButton("▼", onClick = { app.moveFavorite(nc.channel, +1) })
                TvButton("Entfernen", danger = true, onClick = { app.toggleFavorite(nc.channel) })
            }
        }
    }
}

@Composable
private fun UpdateSection() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    var status by remember { mutableStateOf<String?>(null) }
    var release by remember { mutableStateOf<Release?>(null) }
    var busy by remember { mutableStateOf(false) }
    /** fertig geladene Datei – „Installieren“ öffnet dann nur noch den Installer */
    var apk by remember { mutableStateOf<java.io.File?>(null) }
    /** wartet auf die Erlaubnis „Unbekannte Apps installieren“ – geht danach von selbst weiter */
    var waitingPermission by remember { mutableStateOf(false) }

    /**
     * Installer öffnen und prüfen, ob er wirklich erscheint (die App geht dann in den Hintergrund).
     * Kommt er nicht, wird es einmal automatisch wiederholt.
     */
    suspend fun openInstaller(file: java.io.File) {
        repeat(2) { attempt ->
            status = if (attempt == 0) "Installation wird geöffnet …" else "Installer erneut öffnen …"
            // Handy: Querformat-Zwang lösen, solange der Installer offen ist (Fingerabdruck-Abfrage im Hochformat)
            Device.freeRotation = true
            val ok = runCatching { Updater.install(context, file) }.getOrElse {
                status = "Installer konnte nicht geöffnet werden: ${it.message}"
                return
            }
            if (!ok) {
                waitingPermission = true
                status = "Bitte „Unbekannte Apps installieren“ für Aze-IPTV-Player erlauben – danach geht es automatisch weiter."
                return
            }
            delay(3_000)
            // Ist der Installer da, ist die App nicht mehr im Vordergrund
            if (!lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) {
                status = "Installation gestartet."
                return
            }
        }
        status = "Der Installer hat sich nicht geöffnet. Bitte noch einmal auf „Installieren“ drücken (die Datei ist schon geladen)."
    }

    // Zurück aus den Android-Einstellungen mit erteilter Erlaubnis: Installation automatisch fortsetzen
    androidx.compose.runtime.DisposableEffect(lifecycle) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e ->
            if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME && waitingPermission) {
                val canInstall = android.os.Build.VERSION.SDK_INT < 26 || context.packageManager.canRequestPackageInstalls()
                val file = apk
                if (canInstall && file != null) {
                    waitingPermission = false
                    scope.launch { busy = true; try { openInstaller(file) } finally { busy = false } }
                }
            }
        }
        lifecycle.addObserver(obs)
        onDispose { lifecycle.removeObserver(obs) }
    }

    Section("App-Update", startOpen = true) {
        Text("Installiert: Version ${BuildConfig.VERSION_NAME}", color = Palette.TextSoft, fontSize = 14.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            TvButton("Nach Update suchen", onClick = {
                if (busy) return@TvButton
                busy = true
                status = "Suche …"
                scope.launch {
                    try {
                        release = Updater.check()
                        apk = release?.let { Updater.cached(context, it) }
                        status = release?.let { "Neue Version ${it.versionName} verfügbar." } ?: "Die App ist aktuell."
                    } catch (e: Exception) {
                        status = "Update-Prüfung fehlgeschlagen: ${e.message}"
                    }
                    busy = false
                }
            })
            release?.let { rel ->
                TvButton(
                    if (apk != null) "Version ${rel.versionName} jetzt installieren" else "Version ${rel.versionName} installieren",
                    selected = true,
                    onClick = {
                        if (busy) return@TvButton
                        busy = true
                        scope.launch {
                            try {
                                val file = apk ?: Updater.download(
                                    context, rel,
                                    onProgress = { p -> status = "Lade herunter … $p %" },
                                    onVerify = { status = "Download fertig – wird geprüft …" },
                                ).also { apk = it }
                                openInstaller(file)
                            } catch (e: Exception) {
                                status = "Download fehlgeschlagen: ${e.message}"
                            }
                            busy = false
                        }
                    },
                )
            }
        }
        status?.let { GlyphText(it, color = Palette.TextMuted, fontSize = 13.sp) }
        release?.notes?.takeIf { it.isNotBlank() }?.let { Text("Neu: $it", color = Palette.TextMuted, fontSize = 13.sp) }
    }
}

@Composable
private fun AboutSection(app: AppController, help: Boolean = false) {
    val context = LocalContext.current
    var size by remember { mutableStateOf<Long?>(null) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var clearing by remember { mutableStateOf(false) }
    if (help) LaunchedEffect(Unit) { size = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { de.aze.iptv.data.CacheCleaner.sizeMb(context) } }
    if (help) Section("Zwischenspeicher") {
        Text(
            "Wird bei jedem Start automatisch aufgeräumt (Reste von YouTube, Videotext, Updates). " +
                "Senderlogos und Filmplakate bleiben gespeichert (höchstens 250 MB), damit die Listen schnell aufgehen. " +
                "Playlists, Favoriten, Einstellungen und EPG werden nie gelöscht.",
            color = Palette.TextMuted, fontSize = 13.sp,
        )
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Belegt: ${size?.let { "$it MB" } ?: "…"}", color = Palette.TextSoft, fontSize = 13.sp)
            TvButton(if (clearing) "Wird geleert …" else "Alles leeren (auch Logos)", onClick = {
                if (clearing) return@TvButton
                clearing = true
                scope.launch {
                    try {
                        de.aze.iptv.data.CacheCleaner.clearAll(context)
                        size = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { de.aze.iptv.data.CacheCleaner.sizeMb(context) }
                        app.message = "Zwischenspeicher geleert – Logos werden beim Anzeigen neu geladen."
                    } finally {
                        clearing = false
                    }
                }
            })
        }
    }
    if (help) { HangLogSection(app); return }
    Section("Über · Version ${BuildConfig.VERSION_NAME}") {
        Text(
            "Aze-IPTV-Player ist ein Player und liefert selbst keine Sender oder Inhalte. " +
                "Bitte nur Playlists verwenden, für die du die Nutzungsrechte hast.",
            color = Palette.TextSoft, fontSize = 13.sp,
        )
        Text(
            "Verwendete Open-Source-Bausteine: AndroidX Media3 (Wiedergabe), Jetpack Compose (Oberfläche), " +
                "AndroidX Core/Activity/Lifecycle und Kotlin Coroutines – jeweils unter der Apache License 2.0 " +
                "(apache.org/licenses/LICENSE-2.0). libVLC (VideoLAN) unter der GNU LGPL 2.1 (gnu.org/licenses/lgpl-2.1), " +
                "unverändert eingebunden. SkorText-Schriften: DejaVu Fonts License.",
            color = Palette.TextMuted, fontSize = 14.sp,
        )
        if (de.aze.iptv.data.Tmdb.enabled) {
            Text(
                "Ersatz-Cover: TMDB (The Movie Database, themoviedb.org). " +
                    "This product uses the TMDB API but is not endorsed or certified by TMDB.",
                color = Palette.TextMuted, fontSize = 13.sp,
            )
        }
    }
}

/** Eingabezeile, die per OK ein Eingabefenster öffnet – so springt die Tastatur auf dem TV nicht ungewollt auf. */
@Composable
private fun InputRow(
    label: String,
    value: String,
    placeholder: String = "",
    password: Boolean = false,
    keyboard: KeyboardType = KeyboardType.Text,
    onChange: (String) -> Unit,
) {
    var editing by remember { mutableStateOf(false) }
    Focusable(modifier = Modifier.fillMaxWidth(), onClick = { editing = true }) { focused ->
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .then(if (focused) Modifier.focusGlow(RoundedCornerShape(14.dp), LocalAreaTint.current) else Modifier.background(Color.White.copy(alpha = 0.06f), RoundedCornerShape(14.dp)).border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(14.dp)))
                .padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            Text(label, color = if (focused) Palette.OnFocus else Palette.TextMuted, fontSize = 13.sp)
            val shown = when {
                value.isEmpty() -> placeholder.ifEmpty { "–" }
                password -> "•".repeat(value.length.coerceAtMost(12))
                keyboard == KeyboardType.Uri -> Secure.shortUrl(value)
                else -> value
            }
            Text(shown, color = if (focused) Palette.OnFocus else if (value.isEmpty()) Palette.TextMuted else Palette.Text, fontSize = 17.sp, maxLines = 1)
        }
    }
    if (editing) {
        InputDialog(label, value, password, keyboard, onDone = {
            onChange(it)
            editing = false
        }, onCancel = { editing = false })
    }
}

@Composable
internal fun InputDialog(
    label: String,
    initial: String,
    password: Boolean,
    keyboard: KeyboardType,
    onDone: (String) -> Unit,
    onCancel: () -> Unit,
) {
    var text by remember { mutableStateOf(initial) }
    val focus = remember { FocusRequester() }
    Dialog(onDismissRequest = onCancel) {
        // Oben am Bildschirm statt in der Mitte (Aziz 26.11.): die Tastatur am Fernseher (untere Hälfte) lag sonst über
        // Eingabefeld und Knöpfen, z. B. bei der Suche in Filmen & Serien (OK lang gedrückt)
        val dialogWindow = (androidx.compose.ui.platform.LocalView.current.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window
        val topPx = with(androidx.compose.ui.platform.LocalDensity.current) { 16.dp.roundToPx() }
        LaunchedEffect(dialogWindow) {
            dialogWindow?.let { w ->
                w.setGravity(android.view.Gravity.TOP or android.view.Gravity.CENTER_HORIZONTAL)
                w.attributes = w.attributes.apply { y = topPx }
            }
        }
        // Aziz 08.12.: Fenster im neuen Look – Kopf mit Symbol im Farbkreis, Knöpfe als Karten
        val tint = if (password) Tints.Rose else Tints.Sky
        WindowLook(tint) {
        Column(
            modifier = Modifier
                .widthIn(max = 640.dp)
                .fillMaxWidth()
                // Handy quer mit Tastatur: Knöpfe nicht verdecken – Platz für die Tastatur lassen und scrollbar
                .imePadding()
                .popIn()
                .windowCard(tint)
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            WindowHeader(
                when {
                    password -> LineIcon.LOCK
                    label.contains("such", ignoreCase = true) -> LineIcon.SEARCH
                    else -> LineIcon.SLIDERS
                },
                tint, label,
            )
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                singleLine = true,
                visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
                keyboardOptions = KeyboardOptions(keyboardType = keyboard, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { onDone(text) }),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Palette.Text,
                    unfocusedTextColor = Palette.Text,
                    focusedBorderColor = tint,
                    unfocusedBorderColor = Palette.Line,
                    cursorColor = tint,
                    focusedContainerColor = Palette.PanelDark, unfocusedContainerColor = Palette.PanelDark,
                ),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.qaPos("EINGABE KNOEPFE")) {
                TvButton("Übernehmen", onClick = { onDone(text) })
                TvButton("Abbrechen", onClick = onCancel)
            }
        }
        }
    }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
}

/** Hänger-Protokoll: Übersicht, anzeigen, hochladen (Link für Claude), leeren */
@Composable
private fun HangLogSection(app: AppController) {
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var summary by remember { mutableStateOf("…") }
    var show by remember { mutableStateOf(false) }
    var text by remember { mutableStateOf("") }
    var link by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var refresh by remember { mutableStateOf(0) }
    LaunchedEffect(refresh) {
        val (sum, t) = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            de.aze.iptv.data.HangLog.summary() to
                de.aze.iptv.data.HangLog.read().lines().filter { it.isNotBlank() }.takeLast(40).reversed().joinToString("\n")
        }
        summary = sum
        text = t
    }
    Section("Hänger-Protokoll") {
        Text(
            "Die App merkt sich jede Bildlücke, jeden Eingriff des Wächters und jeden Fehler – mit Sender, Uhrzeit und Messwerten. " +
                "„Hochladen“ legt das Protokoll als Text im Internet ab (dpaste.org, 30 Tage; nur Sendernamen und Zeiten, keine Adressen oder Zugangsdaten) " +
                "und zeigt einen kurzen Link – den kannst du Claude schicken.",
            color = Palette.TextMuted, fontSize = 13.sp,
        )
        Text(summary, color = Palette.TextSoft, fontSize = 14.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            TvButton(if (show) "Ausblenden" else "Anzeigen", selected = show, onClick = { show = !show; refresh++ })
            TvButton(if (busy) "Lädt hoch …" else "Hochladen & Link zeigen", onClick = {
                if (busy) return@TvButton
                busy = true
                link = null
                scope.launch {
                    try {
                        link = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                            de.aze.iptv.data.HangLog.upload(hangHeader(app))
                        }
                    } catch (e: Exception) {
                        app.message = "Hochladen hat nicht geklappt: ${e.message ?: "keine Verbindung"}"
                    } finally {
                        busy = false
                    }
                }
            })
            TvButton("Leeren", onClick = {
                de.aze.iptv.data.HangLog.clear()
                link = null
                scope.launch { kotlinx.coroutines.delay(300); refresh++ }
            })
        }
        link?.let {
            Text("Link: $it", color = Palette.Highlight, fontSize = 26.sp, fontWeight = FontWeight.SemiBold)
        }
        if (show) {
            Text(
                text.ifEmpty { "Noch keine Einträge." },
                color = Palette.TextSoft, fontSize = 11.sp, lineHeight = 14.sp,
            )
        }
    }
}

/** Kopfzeilen fürs hochgeladene Protokoll: Gerät, App-Version und die wichtigsten Wiedergabe-Einstellungen */
private fun hangHeader(app: AppController): String =
    "Aze-IPTV-Player ${BuildConfig.VERSION_NAME}\n" +
        "Gerät: ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL} · Android ${android.os.Build.VERSION.RELEASE} (API ${android.os.Build.VERSION.SDK_INT})\n" +
        "Puffer: ${app.bufferLevel.label} · Player: ${app.playerEngine.label} · Tunneling: ${app.tunneling} · " +
        "Frequenz: ${if (app.afr50) "50 Hz" else if (app.afr) "je Sender" else "nie"} (Wartezeit ${app.afrDelay} s) · " +
        "Ton-Versatz: ${app.audioDelay} ms"

/** Fußball: selbst gemerkte Sender (liveonsat → eigener Sender) teilen, damit alle Geräte davon lernen */
@Composable
private fun LearnedChannelsSection(app: AppController) {
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var link by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    Section("Fußball: gelernte Sender") {
        Text(
            "Was du bei „Fußball heute → TV-Plan durchgehen“ mit OK bestätigst, merkt sich die App. " +
                "„Teilen“ legt deine Zuordnungen als Text ab (nur liveonsat-Sendernamen und deine Sendernamen) und zeigt einen Link – " +
                "schick ihn Claude. Geprüft kommen sie in die Gemeinschaftsliste, die sich alle Geräte automatisch holen.",
            color = Palette.TextMuted, fontSize = 13.sp,
        )
        Text(
            "Selbst gemerkt: ${app.losLearned.size} · aus der Gemeinschaftsliste: ${app.community.size}",
            color = Palette.TextSoft, fontSize = 14.sp,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            TvButton(if (busy) "Lädt hoch …" else "Teilen & Link zeigen", onClick = {
                if (busy || app.losLearned.isEmpty()) {
                    if (app.losLearned.isEmpty()) app.message = "Noch nichts gemerkt."
                    return@TvButton
                }
                busy = true
                link = null
                val text = app.losShareText()
                scope.launch {
                    try {
                        link = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { de.aze.iptv.data.HangLog.uploadShare(text) }
                    } catch (e: Exception) {
                        app.message = "Teilen hat nicht geklappt: ${e.message ?: "keine Verbindung"}"
                    } finally {
                        busy = false
                    }
                }
            })
            TvButton("Alle vergessen", onClick = { app.forgetLos(); link = null })
        }
        link?.let { Text("Link: $it", color = Palette.Highlight, fontSize = 26.sp, fontWeight = FontWeight.SemiBold) }
    }
}

/** Filme & Serien: Cover schneller (mehr Speicher) oder Standard */
@Composable
private fun VodCoverSection(app: AppController) {
    Section("Cover") {
        // Messwerte nur für die Fehlersuche (Erweitert bzw. Fehlersuche-Anzeige) – sonst kein Neuzeichnen jede Sekunde
        if (app.expertMode || app.showDiag) {
            var stats by remember { mutableStateOf(de.aze.iptv.CoverStats.text()) }
            LaunchedEffect(Unit) { while (true) { stats = de.aze.iptv.CoverStats.text(); kotlinx.coroutines.delay(1_000) } }
            Text("Messung: $stats", color = Palette.Highlight, fontSize = 13.sp)
        }
        Text(
            "Cover werden immer in kleiner Auflösung geladen (reicht für die Kacheln und ist viel schneller). " +
                "Standard lädt beim Öffnen einer Kategorie die ersten 150 Cover vor und behält bis zu 250 MB. " +
                "„Filme & Serien bevorzugt“ lädt gleich bis zu 400 Cover im Hintergrund und behält bis zu 1 GB auf dem Gerät – " +
                "beim Blättern sind sie dann sofort da. Gilt ab dem nächsten Start der App.",
            color = Palette.TextMuted, fontSize = 13.sp,
        )
        Text(
            "Schneller Bilderdienst: Cover vom Server des Anbieters werden über images.weserv.nl verkleinert und von schnellen " +
                "Servern geladen (der Dienst sieht nur die Bild-Adresse, nie Zugangsdaten). Klappt es dort nicht, kommt das Bild direkt vom Anbieter.",
            color = Palette.TextMuted, fontSize = 13.sp,
        )
        if (de.aze.iptv.data.Tmdb.enabled) {
            TvSwitch(
                "Cover zuerst von TMDB",
                if (app.coverTmdbFirst) "An: Poster von TMDB (schnell), Anbieter nur als Ersatz" else "Aus: Cover vom Anbieter, TMDB nur als Ersatz (fehlt oder über 5 s)",
                app.coverTmdbFirst,
            ) { app.updateCoverTmdbFirst(!app.coverTmdbFirst) }
        }
        TvSwitch("Schneller Bilderdienst", "Cover verkleinert über images.weserv.nl – nur einschalten, wenn es damit schneller ist", app.coverProxy) { app.updateCoverProxy(!app.coverProxy) }
        Text("Bevorzugte Sprache – deren Cover werden zuerst geladen, dann der Rest nach und nach", color = Palette.TextSoft, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            TvButton("Deutsch, dann Türkisch", selected = app.vodLang == 0, onClick = { app.updateVodLang(0) })
            TvButton("Türkisch, dann Deutsch", selected = app.vodLang == 1, onClick = { app.updateVodLang(1) })
            TvButton("Keine Bevorzugung", selected = app.vodLang == 2, onClick = { app.updateVodLang(2) })
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            TvButton("Standard", selected = !app.vodFast, onClick = { app.updateVodFast(false) })
            TvButton("Filme & Serien bevorzugt", selected = app.vodFast, onClick = { app.updateVodFast(true) })
        }
    }
}

/** Schalter-Zeile im Aurora-Stil: Titel + Erklärung links, Schalter rechts; OK schaltet um. */
@Composable
internal fun TvSwitch(title: String, hint: String?, on: Boolean, onToggle: () -> Unit) {
    Focusable(modifier = Modifier.fillMaxWidth(), onClick = onToggle) { focused ->
        Row(
            Modifier
                .fillMaxWidth()
                .then(if (focused) Modifier.focusGlow(RoundedCornerShape(14.dp), LocalAreaTint.current) else Modifier)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, color = Palette.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                hint?.let { Text(it, color = Palette.TextMuted, fontSize = 12.5.sp) }
            }
            val track = if (on) Palette.Highlight else Palette.Line
            Row(
                Modifier
                    .width(48.dp).height(28.dp)
                    .background(track, RoundedCornerShape(14.dp))
                    .padding(3.dp),
                horizontalArrangement = if (on) Arrangement.End else Arrangement.Start,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(22.dp).background(if (on) Palette.OnAccent else Palette.TextSoft, androidx.compose.foundation.shape.CircleShape))
            }
        }
    }
}


/**
 * Startbildschirm (Aziz 02.12.): gleich Live-TV (wie bisher) oder erst die Auswahl Live-TV / Filme / Serien.
 * Bei der Auswahl läuft noch kein Sender – erst wenn man Live-TV wählt.
 */
@kotlin.OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun StartScreenSection(app: AppController) {
    Section("Womit die App beginnt", startOpen = true) {
        androidx.compose.foundation.layout.FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            TvButton(
                if (app.startScreen == 0) "✓ Gleich Live-TV" else "Gleich Live-TV", selected = app.startScreen == 0,
                icon = LineIcon.TV, modifier = Modifier.qaPos("START LIVE"),
                onClick = { app.updateStartScreen(0); qaLog("SET_START live") },
            )
            TvButton(
                if (app.startScreen == 1) "✓ Erst die Auswahl" else "Erst die Auswahl", selected = app.startScreen == 1,
                icon = LineIcon.HOME, modifier = Modifier.qaPos("START AUSWAHL"),
                onClick = { app.updateStartScreen(1); qaLog("SET_START auswahl") },
            )
        }
        Text(
            if (app.startScreen == 0) "Beim Öffnen läuft gleich der zuletzt gesehene Sender."
            else "Beim Öffnen kommt erst die Auswahl Live-TV · Filme · Serien – es läuft noch kein Sender. " +
                "Zurück aus Live-TV bzw. Filmen und Serien führt wieder zur Auswahl.",
            color = Palette.TextMuted, fontSize = 13.sp,
        )
    }
}

/** Weiterschauen, Merkliste, gemerkte Sprachen (Aziz 25.11.) */
@kotlin.OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun VodListsSection(app: AppController) {
    var ask by remember { mutableStateOf<Int?>(null) } // 1 = Weiterschauen, 2 = Merkliste, 3 = Verlauf
    Section("Weiterschauen, Verlauf & Merkliste", startOpen = true) {
        GlyphText(
            "„Weiterschauen“, „↺ Zuletzt gesehen“ und „Merkliste“ stehen ganz oben bei Filmen und Serien. Einzelne Einträge entfernt " +
                "die Menütaste ☰ auf dem Cover (am Handy in den Details). Fertig geschaute verschwinden aus Weiterschauen von selbst. " +
                "Im Verlauf landen Filme und Serien, die mindestens 10 Sekunden liefen – Erwachsenen-Inhalte nie.",
            color = Palette.TextMuted, fontSize = 13.sp,
        )
        androidx.compose.foundation.layout.FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            TvButton("Weiterschauen leeren (${app.vodContinue.size})", modifier = Modifier.qaPos("WEITERSCHAUEN LEEREN"), onClick = { ask = 1 })
            TvButton("Verlauf leeren (${app.vodHistory.size})", modifier = Modifier.qaPos("VERLAUF LEEREN"), onClick = { ask = 3 })
            TvButton("Merkliste leeren (${app.vodWatch.size})", onClick = { ask = 2 })
        }
        Box(Modifier.qaPos("UEBERSETZEN SCHALTER")) {
            TvSwitch(
                "Untertitel ins Deutsche übersetzen",
                "Fremdsprachige Untertitel (z. B. Englisch, Türkisch, Arabisch, Russisch, Japanisch, Chinesisch) erscheinen auf Deutsch. " +
                    "Läuft auf dem Gerät; je Sprache wird beim ersten Mal ein Sprachpaket (~30 MB) geladen.",
                app.subTranslate,
            ) { app.updateSubTranslate(!app.subTranslate) }
        }
        Text("Trailer abspielen", color = Palette.TextSoft, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        androidx.compose.foundation.layout.FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            TvButton("Im Player der App", selected = !app.trailerExternal, onClick = { app.updateTrailerExternal(false) })
            TvButton("In der YouTube-App", selected = app.trailerExternal, onClick = { app.updateTrailerExternal(true) })
        }
        Text(
            "Deutsche Trailer kommen zuerst; ist einer in Deutschland gesperrt, nimmt die App von selbst den nächsten. " +
                "„In der YouTube-App“ öffnet ihn dort – mit Zurück bist du wieder hier. Ohne YouTube-App läuft er immer im Player der App.",
            color = Palette.TextMuted, fontSize = 13.sp,
        )
        val langs = listOfNotNull(
            app.vodAudioLang?.let { "Ton: ${langName(it)}" },
            app.vodSubLang?.let { "Untertitel: ${if (it == "aus") "aus" else langName(it)}" },
        )
        Text(
            if (langs.isEmpty()) "Tonspur und Untertitel: wähle sie einmal im Film – der nächste nimmt dieselbe Sprache, wenn er sie hat."
            else "Gemerkte Sprache (nimmt der nächste Film, wenn er sie hat): " + langs.joinToString(" · "),
            color = Palette.TextMuted, fontSize = 13.sp,
        )
    }
    when (ask) {
        1 -> ConfirmDialog(
            "Weiterschauen leeren?", "Alle angefangenen Filme und Folgen verschwinden aus der Reihe.", "Leeren",
            onYes = { app.clearContinue(); ask = null }, onNo = { ask = null },
        )
        2 -> ConfirmDialog(
            "Merkliste leeren?", "Alle vorgemerkten Filme und Serien werden entfernt.", "Leeren",
            onYes = { app.clearWatch(); ask = null }, onNo = { ask = null },
        )
        3 -> ConfirmDialog(
            "Verlauf leeren?", "Alle Filme und Serien verschwinden aus „Zuletzt gesehen“.", "Leeren",
            onYes = { app.clearHistory(); ask = null }, onNo = { ask = null },
        )
    }
}

/**
 * Downloads (Aziz 26.11.): Filme und Folgen auf dem Gerät – Speicherort, Platz, Stand, anhalten/weiter/löschen.
 * Laden selbst: in den Film-Details „⬇ Herunterladen“, bei Serien „⬇ Staffel … herunterladen“ oder OK lang auf einer Folge.
 */
@kotlin.OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun DownloadsSection(onOpen: (de.aze.iptv.data.VodRef) -> Unit) {
    val dl = de.aze.iptv.data.Downloader
    val list = dl.entries
    var ask by remember { mutableStateOf<String?>(null) } // Schlüssel oder „*“ = alle
    Section("Downloads", startOpen = true) {
        GlyphText(
            "Filme und Folgen aufs Gerät laden und ohne Internet schauen: in den Details „⬇ Herunterladen“, bei Serien " +
                "„⬇ Staffel … herunterladen“ oder OK lang auf einer Folge. Läuft Fernsehen, lädt es langsamer – erlaubt der " +
                "Anbieter nur eine Verbindung, wartet es, bis nichts mehr läuft. Nur für den eigenen Gebrauch; beim Löschen der App " +
                "werden die Dateien mit gelöscht.",
            color = Palette.TextMuted, fontSize = 13.sp,
        )
        val roots = remember { dl.roots() }
        // Platz neu ausrechnen, wenn sich die Liste ändert
        val free = remember(list, dl.storageIdx) { dl.freeBytes() }
        val used = remember(list) { dl.usedBytes() }
        Text(
            "Speicher: ${dl.rootName(dl.storageIdx)} · frei ${de.aze.iptv.data.DownloadRules.size(free)} · belegt von Downloads ${de.aze.iptv.data.DownloadRules.size(used)}",
            color = Palette.TextSoft, fontSize = 14.sp,
        )
        if (roots.size > 1) {
            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                roots.indices.forEach { i ->
                    TvButton("Speichern auf: ${dl.rootName(i)}", selected = i == dl.storageIdx, onClick = { dl.setStorage(i) })
                }
            }
            Text("Gilt für neue Downloads.", color = Palette.TextMuted, fontSize = 12.sp)
        }
        // Wo liegt es? (Aziz 30.11.: „weiß ja nicht, wo er es abspeichert“)
        val folder = remember(dl.storageIdx) { runCatching { dl.dir().absolutePath }.getOrDefault("") }
        Text(
            "Gespeichert auf: ${dl.rootName(dl.storageIdx)}" + (folder.takeIf { it.isNotBlank() }?.let { "\nOrdner: ${it.substringAfter("/storage/emulated/0/").substringAfter("/storage/")}" } ?: ""),
            color = Palette.TextSoft, fontSize = 13.sp,
        )
        GlyphText(
            "Wiederfinden: Filme bzw. Serien → ganz oben die Kategorie „⬇ Heruntergeladen“ – oder hier unten „Ansehen“.",
            color = Palette.TextMuted, fontSize = 13.sp,
        )
        if (dl.status.isNotBlank()) Text(dl.status, color = Palette.Highlight, fontSize = 14.sp)
        if (list.isEmpty()) Text("Noch nichts heruntergeladen.", color = Palette.TextMuted, fontSize = 14.sp)
        list.sortedByDescending { it.added }.forEach { e ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(e.title, color = Palette.Text, fontSize = 14.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    val sz = if (e.total > 0) "${de.aze.iptv.data.DownloadRules.size(e.done)} von ${de.aze.iptv.data.DownloadRules.size(e.total)}"
                    else de.aze.iptv.data.DownloadRules.size(e.done)
                    val st = when (e.state) {
                        de.aze.iptv.data.DlState.DONE -> "fertig · ${de.aze.iptv.data.DownloadRules.size(e.total.coerceAtLeast(e.done))}"
                        de.aze.iptv.data.DlState.RUN -> "lädt · $sz"
                        de.aze.iptv.data.DlState.WAIT -> "wartet · $sz" + (e.error?.let { " · $it" } ?: "")
                        de.aze.iptv.data.DlState.PAUSE -> "angehalten · $sz"
                        de.aze.iptv.data.DlState.FAIL -> "Fehler: ${e.error ?: "unbekannt"}"
                    }
                    Text(st, color = if (e.state == de.aze.iptv.data.DlState.FAIL) Palette.Error else Palette.TextMuted, fontSize = 12.sp)
                }
                when (e.state) {
                    de.aze.iptv.data.DlState.RUN, de.aze.iptv.data.DlState.WAIT -> TvButton("Anhalten", onClick = { dl.pause(e.key) })
                    de.aze.iptv.data.DlState.PAUSE, de.aze.iptv.data.DlState.FAIL -> TvButton("Weiter", onClick = { dl.resume(e.key) })
                    // öffnet die Details (Film bzw. Serie mit den Folgen) – abgespielt wird von selbst die Datei
                    de.aze.iptv.data.DlState.DONE -> TvButton("Ansehen", icon = LineIcon.PLAY, modifier = Modifier.qaPos("DL ANSEHEN ${e.key}"), onClick = { onOpen(e.ref) })
                }
                TvButton("Löschen", modifier = Modifier.qaPos("DL LOESCHEN ${e.key}"), onClick = { ask = e.key })
            }
        }
        if (list.size > 1) TvButton("Alle Downloads löschen", danger = true, onClick = { ask = "*" })
    }
    ask?.let { k ->
        val one = list.firstOrNull { it.key == k }
        ConfirmDialog(
            if (k == "*") "Alle Downloads löschen?" else "Download löschen?",
            if (k == "*") "${list.size} Filme/Folgen werden vom Gerät gelöscht." else "„${one?.title ?: ""}“ wird vom Gerät gelöscht.",
            "Löschen",
            onYes = { if (k == "*") dl.deleteAll() else dl.delete(k); ask = null }, onNo = { ask = null },
        )
    }
}

/** Bild-im-Bild gibt es nur am Handy/Tablet und nur, wenn das Gerät es kann */
@Composable
private fun PipSection(app: AppController) {
    val activity = androidx.compose.ui.platform.LocalContext.current as? de.aze.iptv.MainActivity
    if (!Device.isTouch || activity?.pipSupported() != true) return
    Section("Bild-im-Bild", startOpen = true) {
        Box(Modifier.qaPos("PIP SCHALTER")) {
            TvSwitch(
                "Bild-im-Bild beim Verlassen der App",
                "Home-Taste oder App-Wechsel: der Sender bzw. Film läuft im kleinen Fenster weiter.",
                app.pip,
            ) { app.updatePip(!app.pip) }
        }
    }
}

private fun langName(code: String): String =
    java.util.Locale(code).getDisplayLanguage(I18n.locale).replaceFirstChar { it.uppercase() }.ifBlank { code }

/** Einstellungen sichern / wiederherstellen – per Code, damit es auch ohne Dateimanager am Fernseher geht */
@Composable
private fun BackupSection(app: AppController) {
    val context = LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val prefs = remember { context.getSharedPreferences("aze_backup", android.content.Context.MODE_PRIVATE) }
    // letzter Code bleibt gespeichert – geht nicht verloren, wenn man die Seite verlässt
    var code by remember { mutableStateOf(prefs.getString("last_code", null)) }
    var codeWhen by remember { mutableStateOf(prefs.getString("last_when", null)) }
    var busy by remember { mutableStateOf<String?>(null) }
    var status by remember { mutableStateOf<String?>(null) }
    var entering by remember { mutableStateOf(false) }
    var done by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    Section("Sicherung per Code", startOpen = true) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            TvButton(if (busy == "save") "Wird gesichert …" else "Sicherung erstellen", selected = true, onClick = {
                if (busy != null) return@TvButton
                busy = "save"; status = "Sicherung wird erstellt …"
                scope.launch {
                    try {
                        app.flushLayout()
                        val c = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { de.aze.iptv.data.Backup.create(context) }
                        val w = java.text.SimpleDateFormat("dd.MM.yyyy HH:mm", java.util.Locale.GERMANY).format(java.util.Date())
                        // alte Sicherung im Internet aufräumen – es gibt immer nur die neueste
                        val old = code
                        if (old != null && old != c) launch(kotlinx.coroutines.Dispatchers.IO) { runCatching { de.aze.iptv.data.Backup.delete(old) } }
                        prefs.edit().putString("last_code", c).putString("last_when", w).apply()
                        code = c; codeWhen = w; status = "✓ Sicherung erstellt."
                        qaLog("BACKUP_OK")
                    } catch (e: Exception) {
                        status = "✗ Sichern hat nicht geklappt: ${e.message ?: "keine Internet-Verbindung"}"
                        qaLog("BACKUP_FAIL ${e.message}")
                    } finally { busy = null }
                }
            })
            TvButton(if (busy == "load") "Wird eingespielt …" else "Wiederherstellen", onClick = { if (busy == null) entering = true })
        }
        status?.let { GlyphText(it, color = if (it.startsWith("✗")) Palette.Error else Palette.Highlight, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
        code?.let {
            Row(horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically) {
                QrCode(it, 130.dp)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Dein Sicherungs-Code" + (codeWhen?.let { w -> " (vom $w)" } ?: "") + ":", color = Palette.TextSoft, fontSize = 14.sp)
                    Text(it, color = Palette.Highlight, fontSize = 30.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 2.sp)
                    Text("Abfotografieren oder aufschreiben – den brauchst du zum Wiederherstellen.", color = Palette.TextMuted, fontSize = 13.sp)
                    TvButton(if (busy == "del") "Wird gelöscht …" else "Sicherung löschen", danger = true,
                        onClick = { if (busy == null) confirmDelete = true })
                }
            }
        }
        Text("So geht's:", color = Palette.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        Text("1. „Sicherung erstellen“ drücken – du bekommst einen Code (und einen QR-Code).", color = Palette.TextSoft, fontSize = 14.sp)
        Text("2. Den Code abfotografieren oder aufschreiben.", color = Palette.TextSoft, fontSize = 14.sp)
        Text("3. Auf dem neuen Gerät (oder nach dem Neuinstallieren): „Wiederherstellen“ drücken und genau diesen Code eingeben.", color = Palette.TextSoft, fontSize = 14.sp)
        Text(
            "Gesichert wird alles: Playlists mit Zugangsdaten, Favoriten, Senderliste und alle Einstellungen. " +
                "Die Sicherung wird auf dem Gerät verschlüsselt und erst dann im Internet (paste.rs bzw. dpaste.org) abgelegt – ohne den Code kann sie niemand lesen.",
            color = Palette.TextMuted, fontSize = 13.sp,
        )

        if (done) Text("Fertig – die App startet gleich neu.", color = Palette.Highlight, fontSize = 15.sp)
    }
    if (confirmDelete) {
        val c = code
        ConfirmDialog(
            question = "Sicherung wirklich löschen?",
            detail = "Danach funktioniert der Code ${c ?: ""} nicht mehr – auch nicht auf anderen Geräten.",
            yes = "Ja, löschen",
            onYes = {
                confirmDelete = false
                if (c == null) return@ConfirmDialog
                busy = "del"; status = "Sicherung wird gelöscht …"
                scope.launch {
                    try {
                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { de.aze.iptv.data.Backup.delete(c) }
                        prefs.edit().remove("last_code").remove("last_when").apply()
                        code = null; codeWhen = null; status = "✓ Sicherung gelöscht – der Code funktioniert nicht mehr."
                        qaLog("BACKUP_DELETED")
                    } catch (e: Exception) {
                        status = "✗ Löschen hat nicht geklappt: ${e.message ?: "keine Internet-Verbindung"}"
                    } finally { busy = null }
                }
            },
            onNo = { confirmDelete = false },
        )
    }
    if (entering) {
        InputDialog(
            label = "Sicherungs-Code (z. B. AbC12-KLMNP-QRS7T)",
            initial = "",
            password = false,
            keyboard = KeyboardType.Text,
            onDone = { input ->
                entering = false
                busy = "load"; status = "Sicherung wird eingespielt …"
                scope.launch {
                    try {
                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { de.aze.iptv.data.Backup.restore(context, input) }
                        done = true
                        kotlinx.coroutines.delay(1_500)
                        // neu starten, damit alles aus der Sicherung geladen wird
                        val i = context.packageManager.getLaunchIntentForPackage(context.packageName)
                            ?.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK)
                        if (i != null) context.startActivity(i)
                        android.os.Process.killProcess(android.os.Process.myPid())
                    } catch (e: Exception) {
                        status = "✗ Wiederherstellen hat nicht geklappt: ${e.message ?: "keine Verbindung"} – ist der Code richtig?"
                    } finally { busy = null }
                }
            },
            onCancel = { entering = false },
        )
    }
}


/** Name des Bereichs „Sichern & Wiederherstellen“ (auch in Texten verwendet) */
internal const val AREA_BACKUP = "Sichern & Wiederherstellen"
/** Nur in der Selbsttest-App: Bereich ganz oben */
internal const val AREA_SELFTEST = "Selbsttest"
/** Aziz 07.12.: Ausblenden, Einblenden und Sortieren für Live-TV, Filme und Serien an EINER Stelle (Unterkategorien) */
internal const val AREA_LISTS = "Listen bearbeiten"
/** Name des Bereichs „System & Info“ (App-Update, Hilfe, Version) */
internal const val AREA_SYSTEM = "System & Info"

/**
 * Die 12 Bereiche der Einstellungen (Aziz 03.12.): oben, was man oft braucht, unten System & Info.
 * „Fernsehen“ steht davor (zurück zum Bild), „Erweitert“ dahinter.
 */
internal val SETTINGS_AREAS = (if (BuildConfig.SELFTEST) listOf(AREA_SELFTEST) else emptyList()) + listOf(
    // Durchsicht 16.12.: in drei Gruppen mit Überschrift – auch für Laien schnell zu finden
    "Suchen",
    "Playlists", AREA_LISTS, "Live-TV", "Filme & Serien", "Downloads", "Fußball",
    "Start", "Fernbedienung", "Bild & Ton", "Aussehen",
    "PIN & Kinderschutz", AREA_BACKUP, AREA_SYSTEM,
)

/** Überschrift vor dem ersten Bereich einer Gruppe (linke Leiste) */
internal val AREA_GROUP_START = mapOf(
    "Playlists" to "Inhalte",
    "Start" to "Bedienung & Anzeige",
    "PIN & Kinderschutz" to "Sicherheit & System",
)

/** Sichtbare Bereiche (Aziz 07.12.: schlicht) – „Downloads“ nur, wenn es Downloads gibt oder Erweitert an ist */
internal fun visibleAreas(expert: Boolean, hasDownloads: Boolean): List<String> =
    SETTINGS_AREAS.filter { it != "Downloads" || expert || hasDownloads }

/** Farbe je Bereich – ruhig, nur als Schimmer und im Symbol-Kreis (wie die Karten der Startauswahl) */
internal fun areaTint(area: String?): androidx.compose.ui.graphics.Color = when (area) {
    "Suchen" -> Tints.Grey
    "Playlists" -> Tints.Teal
    AREA_LISTS -> Tints.Coral
    "Start" -> Tints.Mint
    "Live-TV" -> Tints.Live
    "Filme & Serien" -> Tints.Film
    "Downloads" -> Tints.Series
    "Bild & Ton" -> Tints.Sky
    "Fußball" -> Tints.Green
    "Fernbedienung" -> Tints.Green
    "Aussehen" -> Tints.Rose
    "PIN & Kinderschutz" -> Tints.Orange
    AREA_BACKUP -> Tints.Blue
    AREA_SYSTEM -> Tints.Grey
    AREA_SELFTEST -> Tints.Mint
    else -> Tints.Mint
}

/** Aktueller Wert unter dem Bereichsnamen links (z. B. „Live-TV · Autostart an“) – nur Lesen, nichts wird geladen */
@Composable
private fun areaValue(app: AppController, area: String): String? = when (area) {
    "Playlists" -> when (val n = app.sources.count { it.enabled }) {
        0 -> if (app.hasAnySource) "nur YouTube" else "noch keine Playlist"
        1 -> "1 Playlist"
        else -> "$n Playlists"
    }
    "Start" -> (if (app.startScreen == 0) "Gleich Live-TV" else "Erst die Auswahl") + if (app.autostart) " · Autostart an" else ""
    AREA_LISTS -> when (val n = app.hiddenLiveCount + app.vodHidden.size) { 0 -> "Live-TV · Filme · Serien"; 1 -> "1 ausgeblendet"; else -> "$n ausgeblendet" }
    "Live-TV" -> {
        val favs = app.lineup.groups.firstOrNull { it.isFavorites }?.channels?.size ?: 0
        (if (favs == 1) "1 Favorit" else "$favs Favoriten") + if (app.zapInGroup) " · Zappen in der Gruppe" else ""
    }
    "Filme & Serien" -> "Weiterschauen ${app.vodContinue.size} · Merkliste ${app.vodWatch.size}"
    "Downloads" -> when (val n = de.aze.iptv.data.Downloader.entries.size) { 0 -> "keine"; 1 -> "1 Download"; else -> "$n Downloads" }
    "Bild & Ton" -> app.aspectMode.label + if (app.subtitlesOn) " · Untertitel an" else ""
    "Fußball" -> listOfNotNull(
        "Spiele".takeIf { app.footballShown }, "SkorText".takeIf { app.skorShown },
        "Liveticker".takeIf { app.tickerMode != de.aze.iptv.data.LiveTicker.OFF },
    ).joinToString(" · ").ifEmpty { "alles aus" }
    "Fernbedienung" -> if (app.zapInGroup) "Zappen: nur in der Gruppe" else "Zappen: alle Sender"
    "Aussehen" -> I18n.nameOf(I18n.lang) + " · " + app.appStyle.title + " · " + Palette.scheme.name
    "PIN & Kinderschutz" -> (if (app.pinEnabled) "PIN an" else "PIN aus") + if (app.adultFilter) " · Filter an" else " · Filter aus"
    AREA_BACKUP -> {
        val ctx = LocalContext.current
        val whenSaved = remember(app.sources) { ctx.getSharedPreferences("aze_backup", android.content.Context.MODE_PRIVATE).getString("last_when", null) }
        whenSaved?.let { "Letzte Sicherung: $it" } ?: "noch keine Sicherung"
    }
    AREA_SYSTEM -> "Version ${BuildConfig.VERSION_NAME}"
    AREA_SELFTEST -> when {
        de.aze.iptv.selftest.SelfTest.running -> "läuft …"
        de.aze.iptv.selftest.SelfTest.link != null -> "fertig · Bericht hochgeladen"
        else -> "Gerät mit echten Playlists prüfen"
    }
    else -> null
}

/** Was in welchem Bereich steht – eine Zeile unter dem Titel (normal: nur das Wichtigste) */
private val CATEGORY_HINT = mapOf(
    "Suchen" to "Tippe ein Stichwort – die App zeigt dir, wo die Einstellung ist.",
    "Playlists" to "Playlist hinzufügen (auch vom Handy), ändern, neu laden – und Fernhilfe.",
    AREA_LISTS to "Live-TV, Filme und Serien an einer Stelle: Ausgeblendetes wieder einblenden, Senderliste sortieren.",
    "Start" to "Womit die App beim Öffnen beginnt, und ob sie beim Einschalten von selbst startet.",
    "Live-TV" to "Favoriten, Zuletzt gesehen und Programmzeitschrift (EPG).",
    "Filme & Serien" to "Weiterschauen, Verlauf, Merkliste und Trailer.",
    "Downloads" to "Heruntergeladene Filme und Folgen: ansehen, anhalten, löschen.",
    "Bild & Ton" to "Bildformat und Untertitel. Bild und Ton richten sich sonst nach deinem Gerät.",
    "Fußball" to "Spiele heute, SkorText und Liveticker – jedes für sich an- oder ausschalten.",
    "Fernbedienung" to "Zappen und die Infoleiste beim Umschalten.",
    "Aussehen" to "Sprache, Stil und Farben.",
    "PIN & Kinderschutz" to "PIN für die Einstellungen, gesperrte Sender und Gruppen, Erwachsenen-Filter.",
    AREA_BACKUP to "Alle Einstellungen per Code sichern und auf ein anderes Gerät holen.",
    AREA_SYSTEM to "App-Update, Anleitung und Erklär-Videos, Version.",
    AREA_SELFTEST to "Prüft dieses Gerät mit deinen echten Playlists und lädt einen Bericht für Claude hoch.",
)

/** Mit „Erweiterte Einstellungen“: was zusätzlich in den Bereichen steht */
private val CATEGORY_HINT_EXPERT = mapOf(
    "Playlists" to "Playlist hinzufügen (auch vom Handy), neu laden, Fernhilfe – erweitert: freie Sender, YouTube.",
    AREA_LISTS to "Ausblenden, Einblenden, Senderliste sortieren – erweitert: am Handy/PC bearbeiten.",
    "Live-TV" to "Favoriten, Zuletzt gesehen, EPG – erweitert: EPG-Quellen, Fußball-Sender.",
    "Filme & Serien" to "Weiterschauen, Verlauf, Merkliste – erweitert: Cover, IMDb.",
    "Bild & Ton" to "Bildformat, Untertitel – erweitert: Bildqualität, 50 Hz, Puffer, Player, Multi-View, Lippensynchron.",
    "Fernbedienung" to "Zappen, Infoleiste – erweitert: Tasten belegen.",
    "Aussehen" to "Sprache, Stil und Farben – erweitert: Gerät, Schnellmenü, klassische Farben, Schriftfarbe.",
    AREA_SYSTEM to "App-Update, Anleitung, Videos – erweitert: Zwischenspeicher, Hänger-Protokoll, Tempo, Netzwerk.",
)

/** Stichwörter → Bereich (für „Suchen“) – nichts darf fehlen, was es in den Bereichen gibt */
private val SETTINGS_INDEX = listOf(
    Triple("Playlist hinzufügen", "playlist m3u xtream anbieter link zugang hinzufügen", "Playlists"),
    Triple("Playlist vom Handy eingeben", "handy telefon qr code eingeben tippen", "Playlists"),
    Triple("Senderliste neu laden", "aktualisieren neu laden refresh", "Playlists"),
    Triple("Freie Sender", "frei iptv-org kostenlos", "Playlists"),
    Triple("YouTube Live", "youtube live kanal", "Playlists"),
    Triple("Fernhilfe", "fernhilfe hilfe helfen andere box code", "Playlists"),
    Triple("Startbildschirm", "start startbildschirm startseite auswahl öffnen beginnen live-tv filme serien home", "Start"),
    Triple("Autostart", "autostart start einschalten", "Start"),
    Triple("Ausgeblendete Sender & Gruppen wieder einblenden", "einblenden ausgeblendet ausblenden verstecken versteckt wieder zeigen sender gruppe kanal liste", AREA_LISTS),
    Triple("Senderliste sortieren / umbenennen", "sortieren reihenfolge verschieben umbenennen gruppe kategorie senderliste liste", AREA_LISTS),
    Triple("Senderliste am Handy/PC bearbeiten", "pc computer browser handy bearbeiten", AREA_LISTS),
    Triple("Favoriten", "favorit stern nummer", "Live-TV"),
    Triple("Zuletzt gesehen", "zuletzt gesehen verlauf letzte sender geschaut favoriten übernehmen", "Live-TV"),
    Triple("Programmzeitschrift (EPG)", "epg programm sendung zeitschrift", "Live-TV"),
    Triple("Gelernte Fußball-Sender", "fußball fussball liveonsat gelernt tv-plan", "Live-TV"),
    Triple("Ausgeblendete Kategorien wieder einblenden", "kategorie land ausblenden einblenden ausgeblendet versteckt filme serien liste", AREA_LISTS),
    Triple("Filme-/Serien-Kategorien ausblenden (viele auf einmal)", "kategorie kategorien ausblenden abwählen abwahl haken alle filme serien liste land sprache", AREA_LISTS),
    Triple("Weiterschauen, Verlauf & Merkliste leeren", "weiterschauen merkliste vormerken leeren löschen angefangen verlauf", "Filme & Serien"),
    Triple("Cover schneller laden", "cover bild poster tmdb schnell langsam", "Filme & Serien"),
    Triple("IMDb-Bewertung", "imdb bewertung sterne omdb", "Filme & Serien"),
    Triple("Downloads (Filme & Serien aufs Gerät)", "download herunterladen aufnehmen offline speicher usb stick gerät laden ordner wo gespeichert", "Downloads"),
    Triple("Bildformat", "bild format zoom strecken 16:9 4:3", "Bild & Ton"),
    Triple("Untertitel", "untertitel subtitle", "Bild & Ton"),
    Triple("Bildqualität", "qualität beste stufe auflösung 4k", "Bild & Ton"),
    Triple("Bildwiederholrate (50 Hz)", "hz 50 bildwiederholrate frequenz ruckeln", "Bild & Ton"),
    Triple("Puffer / Player", "puffer player vlc media3 wiedergabe", "Bild & Ton"),
    Triple("Multi-View", "multi view zwei sender gleichzeitig", "Bild & Ton"),
    Triple("Lippensynchron (Ton-Bild)", "ton bild synchron lippen verzögerung versatz audio", "Bild & Ton"),
    Triple("Bild-im-Bild", "bild im bild pip kleines fenster handy tablet verlassen", "Bild & Ton"),
    Triple("Untertitel übersetzen", "untertitel übersetzen deutsch sprache englisch türkisch arabisch russisch japanisch chinesisch", "Filme & Serien"),
    Triple("Liveticker: Verzögerung", "liveticker verzögerung verspätung zu früh tor spoiler sekunden liga delay", "Fußball"),
    Triple("Liveticker: Ligen wählen", "liga ligen liveticker europa belgien schottland österreich schweiz griechenland polen", "Fußball"),
    Triple("Fußball & Liveticker ausblenden", "fußball fussball liveticker ticker tor skortext spiele heute ausblenden einblenden", "Fußball"),
    Triple("Zappen in der Gruppe", "zappen umschalten gruppe hoch runter", "Fernbedienung"),
    Triple("Infoleiste beim Umschalten", "infoleiste info leiste sendername anzeigen dauer sekunden", "Fernbedienung"),
    Triple("Infoleiste durchsichtig (Schieber)", "infoleiste durchsichtig transparenz transparent deckend schieber", "Fernbedienung"),
    Triple("Tastenbelegung", "taste fernbedienung belegen rot grün gelb blau lang", "Fernbedienung"),
    Triple("Sprache · Language · Dil", "sprache language dil deutsch englisch english türkisch türkçe turkce almanca ingilizce", "Aussehen"),
    Triple("Stil / Farben", "farbe design aussehen aurora thema stil kino glas klar", "Aussehen"),
    Triple("Gerät (Fernseher, Tablet, Handy)", "gerät fernseher tablet handy touch erkennung", "Aussehen"),
    Triple("Weitere EPG-Quellen", "epg quelle xmltv adresse zeit verschoben", "Live-TV"),
    Triple("Schnellmenü", "schnellmenü menü kacheln leiste seitenleiste ok lang", "Aussehen"),
    Triple("PIN ändern", "pin passwort sperre", "PIN & Kinderschutz"),
    Triple("Erwachsenen-Filter", "erwachsene kinder filter schutz", "PIN & Kinderschutz"),
    Triple("Sender oder Gruppe sperren", "sperren gesperrt sperre pin kinder schloss sender gruppe", "PIN & Kinderschutz"),
    Triple("Datenschutz", "datenschutz daten privat internet", "PIN & Kinderschutz"),
    Triple("Einstellungen sichern / wiederherstellen", "sichern backup code wiederherstellen neues gerät", AREA_BACKUP),
    Triple("App-Update", "update aktualisieren version neu", AREA_SYSTEM),
    Triple("Anleitung mit Bildern", "anleitung hilfe qr webseite", AREA_SYSTEM),
    Triple("Erklär-Videos", "hilfe video anleitung erklärung", AREA_SYSTEM),
    Triple("Zwischenspeicher leeren", "speicher cache leeren platz", AREA_SYSTEM),
    Triple("Hänger-Protokoll", "hänger protokoll fehler log absturz", AREA_SYSTEM),
    Triple("Tempo ausprobieren", "tempo schnell umschalten schwarz standbild", AREA_SYSTEM),
    Triple("Netzwerk / Proxy (Erweitert)", "netzwerk proxy vpn erweitert", AREA_SYSTEM),
    Triple("Fehlersuche-Anzeige (Erweitert)", "fehlersuche messzeile diagnose erweitert", "Bild & Ton"),
    Triple("Version / Über", "version über lizenz", AREA_SYSTEM),
)

/** Nur bei „Erweiterte Einstellungen“ zu sehen (Aziz 07.12.) – die Suche zeigt sie sonst nicht */
private val EXPERT_INDEX = setOf(
    "Freie Sender", "YouTube Live", "Senderliste am Handy/PC bearbeiten", "Gelernte Fußball-Sender", "Weitere EPG-Quellen",
    "Cover schneller laden", "IMDb-Bewertung", "Bildqualität", "Bildwiederholrate (50 Hz)", "Puffer / Player", "Multi-View",
    "Lippensynchron (Ton-Bild)", "Tastenbelegung", "Gerät (Fernseher, Tablet, Handy)", "Schnellmenü", "Zwischenspeicher leeren",
    "Hänger-Protokoll", "Tempo ausprobieren", "Netzwerk / Proxy (Erweitert)", "Fehlersuche-Anzeige (Erweitert)",
)

@Composable
private fun SettingsSearch(app: AppController, onGo: (String) -> Unit) {
    var query by remember { mutableStateOf("") }
    var entering by remember { mutableStateOf(false) }
    val areas = visibleAreas(app.expertMode, de.aze.iptv.data.Downloader.entries.isNotEmpty())
    val index = SETTINGS_INDEX.filter { (t, _, a) -> (app.expertMode || t !in EXPERT_INDEX) && a in areas }
    Section("Einstellung suchen", startOpen = true) {
        TvButton(if (query.isBlank()) "Stichwort eingeben …" else "Suche: $query", selected = true, onClick = { entering = true })
        val q = query.trim().lowercase()
        // auch in der gewählten Sprache suchen (englische/türkische Wörter finden den übersetzten Titel und Bereich)
        val hits = if (q.isEmpty()) index else index.filter { (t, k, a) ->
            t.lowercase().contains(q) || k.contains(q) || tr(t).lowercase(I18n.locale).contains(q) || tr(a).lowercase(I18n.locale).contains(q)
        }
        if (q.isNotEmpty() && !app.expertMode && hits.isEmpty() && SETTINGS_INDEX.any { (t, k, _) -> t in EXPERT_INDEX && (t.lowercase().contains(q) || k.contains(q)) })
            Text("Das steht bei den „Erweiterten Einstellungen“ (links ganz unten einschalten).", color = Palette.TextSoft, fontSize = 14.sp)
        if (hits.isEmpty()) Text("Nichts gefunden – versuch ein anderes Wort.", color = Palette.TextMuted, fontSize = 14.sp)
        hits.forEach { (title, _, area) ->
            TvButton(tr(title) + "  →  " + tr(area), onClick = { onGo(area) })
        }
    }
    if (entering) {
        InputDialog(
            label = "Wonach suchst du? (z. B. Cover, PIN, Taste, sortieren)",
            initial = query, password = false, keyboard = KeyboardType.Text,
            onDone = { query = it; entering = false },
            onCancel = { entering = false },
        )
    }
}

/** Erklär-Videos: liegen auf GitHub (Release „hilfe“), werden direkt abgespielt – nichts wird auf dem Gerät gespeichert */
internal class HelpVideo(val title: String, val url: String)

private val HELP_VIDEOS = listOf(
    HelpVideo("Playlist mit dem Handy eingeben", "https://github.com/Postmen1971/Aze-iptv-Player-/releases/download/hilfe/hilfe-playlist.mp4"),
    HelpVideo("Senderliste bearbeiten und sortieren", "https://github.com/Postmen1971/Aze-iptv-Player-/releases/download/hilfe/hilfe-senderliste.mp4"),
    HelpVideo("Fußball heute im TV", "https://github.com/Postmen1971/Aze-iptv-Player-/releases/download/hilfe/hilfe-fussball.mp4"),
)

@Composable
private fun HelpVideosSection(onPlay: (HelpVideo) -> Unit) {
    Section("Erklär-Videos") {
        Text("Kurze Videos, die zeigen, wie es geht. Zurück beendet das Video.", color = Palette.TextMuted, fontSize = 13.sp)
        HELP_VIDEOS.forEach { v -> TvButton("▶  ${v.title}", onClick = { onPlay(v) }) }
    }
}

/** Anleitung mit Bildern (Webseite) – QR-Code mit dem Handy scannen */
const val GUIDE_URL = "https://postmen1971.github.io/Aze-iptv-Player-/"

/** Anleitung in der gewählten Sprache (Aziz 16.12.: auch die Online-Hilfe auf Englisch und Türkisch) */
fun guideUrl(): String = GUIDE_URL + when (I18n.lang) { I18n.EN -> "en.html"; I18n.TR -> "tr.html"; else -> "" }
const val REMOTE_HELP_URL = "https://postmen1971.github.io/Aze-iptv-Player-/fernhilfe.html"

@Composable
private fun GuideSection() {
    Section("Anleitung mit Bildern") {
        Row(horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically) {
            QrCode(guideUrl(), 150.dp)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Schritt für Schritt erklärt – mit Bildern aus der App.", color = Palette.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Text("QR-Code mit der Handy-Kamera scannen oder im Browser öffnen:", color = Palette.TextMuted, fontSize = 13.sp)
                Text(guideUrl(), color = Palette.Highlight, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                LinkOpenButton(guideUrl(), "🔗 Anleitung öffnen")
            }
        }
    }
}


/** Symbole links neben den Bereichen */
private val CATEGORY_ICON = mapOf(
    "Fußball" to LineIcon.FOOTBALL,
    "Suchen" to LineIcon.SEARCH,
    "Playlists" to LineIcon.PLAYLIST,
    AREA_LISTS to LineIcon.EYE,
    "Start" to LineIcon.HOME,
    "Live-TV" to LineIcon.GUIDE,
    "Filme & Serien" to LineIcon.MOVIE,
    "Downloads" to LineIcon.DOWNLOAD,
    "Bild & Ton" to LineIcon.PICTURE,
    "Fernbedienung" to LineIcon.REMOTE,
    "Aussehen" to LineIcon.LOOK,
    "PIN & Kinderschutz" to LineIcon.EYE_OFF,
    AREA_BACKUP to LineIcon.SAVE,
    AREA_SYSTEM to LineIcon.SETTINGS,
    AREA_SELFTEST to LineIcon.CHECK,
)


/** Sicherheitsfrage mit „Ja“ / „Abbrechen“ (Abbrechen ist vorausgewählt) */
@Composable
internal fun ConfirmDialog(question: String, detail: String, yes: String, danger: Boolean = true, onYes: () -> Unit, onNo: () -> Unit) {
    val noFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    // Startauswahl-Look (Aziz 07.12.): Karte mit Farbschimmer – Rot nur, wenn etwas gelöscht wird;
    // Aziz 08.12.: Kopf mit Symbol im Farbkreis, Knöpfe als Karten (über LocalWindowTint)
    val tint = if (danger) Palette.Error else Tints.Mint
    GlowDialog(tint = tint, onDismiss = onNo, spacing = 14.dp) {
        WindowHeader(if (danger) LineIcon.CLOSE else LineIcon.INFO, tint, question)
        Text(detail, color = Palette.TextSoft, fontSize = 15.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TvButton("Abbrechen", modifier = Modifier.focusRequester(noFocus), onClick = onNo)
            TvButton(yes, danger = danger, onClick = onYes)
        }
    }
    LaunchedEffect(Unit) { runCatching { noFocus.requestFocus() } }
}

/** Eine Zeile „Liga  −  30 s  +“; [sec] null = die Ligen sind verschieden eingestellt */
@Composable
private fun DelayRow(name: String, sec: Int?, qa: String, onStep: (Int) -> Unit) {
    val step = de.aze.iptv.data.LiveTicker.DELAY_STEP
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(name, color = Palette.Text, fontSize = 15.sp, fontWeight = if (qa == "alle") FontWeight.SemiBold else FontWeight.Normal, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        TvButton("  −  ", modifier = Modifier.qaPos("VERZUG- $qa"), onClick = { onStep(-step) })
        Text(
            when (sec) { null -> "verschieden"; 0 -> "aus"; else -> "$sec s" },
            color = if (sec == 0) Palette.TextMuted else Palette.Highlight, fontSize = if (sec == null) 13.sp else 17.sp, fontWeight = FontWeight.SemiBold,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center, maxLines = 1, modifier = Modifier.width(84.dp),
        )
        TvButton("  +  ", modifier = Modifier.qaPos("VERZUG+ $qa"), onClick = { onStep(step) })
    }
}

/** Fußball & Liveticker (Aziz 14.12.): eigener Bereich – ab Werk an, aus = überall ausgeblendet */
@Composable
private fun FootballSettingsSection(app: AppController) {
    Section("Fußball & Liveticker", startOpen = true) {
        // drei getrennte Schalter (Aziz 14./16.12.): manche wollen das eine, aber nicht das andere
        TvSwitch(
            "Spiele heute",
            "Liste „Fußball heute“ mit allen Spielen und Sendern – aus = nicht im Seitenmenü und nicht im Schnellmenü",
            app.footballShown,
        ) { app.updateFootballShown(!app.footballShown) }
        TvSwitch(
            "SkorText",
            "Ergebnisse und Tabellen im Videotext-Stil – aus = nicht im Seitenmenü und nicht im Schnellmenü",
            app.skorShown,
        ) { app.updateSkorShown(!app.skorShown) }
        TvSwitch(
            "Liveticker",
            "Tore und aberkannte Tore als kurze Einblendung – aus = fragt nichts ab. Im Schnellmenü jederzeit an- und ausschaltbar",
            app.tickerMode != de.aze.iptv.data.LiveTicker.OFF,
        ) { app.updateTickerMode(de.aze.iptv.data.LiveTicker.next(app.tickerMode)) }
        if (app.tickerMode != de.aze.iptv.data.LiveTicker.OFF) TvSwitch(
            "Halbzeit und Endstand",
            "Zeigt auch den Stand zur Pause und am Ende – mehrere Spiele zusammen in einer Einblendung",
            app.tickerBreaks,
        ) { app.updateTickerBreaks(!app.tickerBreaks) }
    }
    // Verzögerung je Liga (Aziz 24.12.)
    if (app.tickerMode != de.aze.iptv.data.LiveTicker.OFF) Section("Liveticker: Verzögerung") {
        Text(
            "Warum? Das Bild kommt über das Internet meist 20 bis 60 Sekunden später an als das echte Spiel. " +
                "Der Liveticker ist schneller – dann siehst du „TOR!“, bevor das Tor im Bild fällt.",
            color = Palette.TextSoft, fontSize = 14.sp, lineHeight = 20.sp,
        )
        Text(
            "So stellst du es ein: Kommt die Einblendung zu früh, erhöhe die Sekunden bei dieser Liga. Kommt sie zu spät, " +
                "verringere sie. Jede Liga hat ihren eigenen Wert, weil jeder Sender anders weit hinterherläuft.",
            color = Palette.TextMuted, fontSize = 13.sp, lineHeight = 19.sp,
        )
        val shown = de.aze.iptv.data.Football.leagueNames.filter { it in app.tickerLeagues }
        if (shown.isEmpty()) Text("Noch keine Liga gewählt – siehe „Liveticker: Ligen“.", color = Palette.TextMuted, fontSize = 13.sp)
        else {
            val same = shown.map { app.tickerDelays[it] ?: 0 }.distinct().singleOrNull()
            DelayRow("Alle Ligen", same, "alle") { d -> app.updateTickerDelay(shown, (same ?: shown.maxOf { app.tickerDelays[it] ?: 0 }) + d) }
            for (name in shown) DelayRow(name, app.tickerDelays[name] ?: 0, name) { d -> app.updateTickerDelay(listOf(name), (app.tickerDelays[name] ?: 0) + d) }
        }
    }
    // Ligen für den Liveticker wählen (Aziz 19.12.)
    if (app.tickerMode != de.aze.iptv.data.LiveTicker.OFF) Section("Liveticker: Ligen") {
        Text(
            "Von welchen Ligen sollen Tore eingeblendet werden? Ab Werk nur die großen Ligen.",
            color = Palette.TextMuted, fontSize = 13.sp,
        )
        for (name in de.aze.iptv.data.Football.leagueNames) {
            TvSwitch(name, null, name in app.tickerLeagues) { app.toggleTickerLeague(name) }
        }
        TvButton("Nur die großen Ligen", onClick = { app.resetTickerLeagues() })
    }
}
