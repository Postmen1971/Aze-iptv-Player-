@file:kotlin.OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package de.aze.iptv.ui

import androidx.compose.foundation.layout.imePadding
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.aze.iptv.AppController
import de.aze.iptv.Discovery
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.ui.focus.onFocusChanged

/** Suchbegriffe und geöffnete Titel nur im Test-Build protokollieren – im echten Build bleibt nichts davon stehen (Aziz 14.12.) */
private fun dLog(msg: String) { if (de.aze.iptv.BuildConfig.TEST_HOOKS) qaLog(msg) }

/**
 * AZE Deep Discovery (Aziz 14.12.): Themensuche über Programmzeitschrift, Filme und Serien aller Playlists.
 * Ergebnisse in Gruppen (Dokus, TV, Filme, Serien), je Treffer Übereinstimmung in Prozent und der Grund.
 * OK auf eine Sendung, die gerade läuft = umschalten; Film/Serie = Details öffnen.
 */
@Composable
fun DiscoverScreen(
    app: AppController, onOpenRef: (de.aze.iptv.data.VodRef) -> Unit, onClose: () -> Unit,
    /** Sender wurde umgeschaltet: dorthin, wo man ihn sieht (aus Filme & Serien: zum Fernsehen) */
    onLive: () -> Unit = onClose,
) {
    // Schließen: gemerkte Ansicht verwerfen (sie gilt nur für „Film ansehen und zurück“)
    val close = { Discovery.saved = null; onClose() }
    val live = { Discovery.saved = null; onLive() }
    BackHandler(onBack = close)
    // zurück aus einem Film: die ganze Ansicht wieder da, ohne neu zu suchen (Aziz 16.12.)
    val saved = remember { Discovery.saved.also { Discovery.saved = null; app.discoverBack = null } }
    val restored = saved?.query.orEmpty()
    var query by remember { mutableStateOf(restored) }
    var asked by remember { mutableStateOf(restored) }
    // wofür die angezeigten Treffer gelten – nach dem Zurückkommen nicht neu suchen, auch nicht, wenn das Verzeichnis
    // neu eingelesen wird (z. B. Programmzeitschrift aktualisiert, Emulator-Test 16.12.)
    val searchedFor = remember { arrayOf<Pair<String, Boolean>?>(saved?.let { it.query to app.discoverAdult }) }
    /** Internet-Suche zu den angezeigten Treffern fertig? (beim Öffnen eines Films abgebrochen → danach weitersuchen) */
    val onlineDone = remember { booleanArrayOf(saved?.onlineDone ?: true) }
    val listState = remember { androidx.compose.foundation.lazy.LazyListState(saved?.listIndex ?: 0, saved?.listOffset ?: 0) }
    val now0 = remember { DiscoverNow().apply { search = searchedFor[0]; restoring = saved != null } }
    val rowStates = remember { HashMap<String, androidx.compose.foundation.lazy.LazyListState>() }
    fun rowState(title: String) = rowStates.getOrPut(title) {
        val r = saved?.rows?.get(title)?.takeIf { now0.restoring }
        androidx.compose.foundation.lazy.LazyListState(r?.first ?: 0, r?.second ?: 0)
    }
    var focusBack by remember { mutableStateOf(saved?.let { it.focusGroup to it.focusKey }) }
    // ▲▼ zwischen den Reihen selbst steuern (Aziz 16.12.: „Markierung springt“): Compose suchte die nächste Kachel
    // nach Lage auf dem Bild – bei unterschiedlich weit geblätterten Reihen oder einer noch nicht gezeichneten Reihe
    // landete man in einer falschen Kachel. Jetzt: ▼/▲ = nächste/vorige Reihe, dort an der zuletzt markierten Stelle
    // (sonst an der ersten sichtbaren Kachel), die Reihe steht dann oben. ◀ am Anfang und ▶ am Ende bleiben stehen.
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val cardFocus = remember { HashMap<Pair<Int, Int>, FocusRequester>() }
    val lastIdx = remember { HashMap<Int, Int>() }
    var wantFirst by remember { mutableStateOf(false) }
    val now = now0
    /** Reihe [gi], Kachel [idx] markieren (Kachel [n] = „Weiter ›“); die Reihe kommt nach oben */
    fun moveTo(gi: Int, idx: Int) {
        val gs = now.groups ?: return
        if (gi !in gs.indices) return
        val grp = gs[gi]
        val n = now.shown[grp.title] ?: PAGE
        val last = minOf(n, grp.hits.size) - 1 + if (grp.hits.size > n) 1 else 0
        val target = idx.coerceIn(0, last.coerceAtLeast(0))
        // Nachbarreihe: weich nach oben gleiten, die Markierung ist trotzdem sofort da; sonst direkt hin
        val near = kotlin.math.abs(listState.firstVisibleItemIndex - gi) == 1 && listState.layoutInfo.visibleItemsInfo.any { it.index == gi }
        if (near) scope.launch { runCatching { listState.animateScrollToItem(gi) } }
        scope.launch {
            if (!near) runCatching { listState.scrollToItem(gi) }
            val rs = rowState(grp.title)
            val vis = rs.layoutInfo.visibleItemsInfo.map { it.index }
            if (target !in vis) runCatching { rs.scrollToItem((target - 1).coerceAtLeast(0)) }
            for (k in 0 until 12) {
                androidx.compose.runtime.withFrameNanos { }
                val fr = cardFocus[gi to target]
                if (fr != null && runCatching { fr.requestFocus() }.isSuccess) break
                delay(30)
            }
        }
    }
    /** wohin ▲/▼ in Reihe [gi] führt: zuletzt markierte Kachel, sonst die erste sichtbare */
    fun idxFor(gi: Int): Int {
        lastIdx[gi]?.let { return it }
        val gs = now.groups ?: return 0
        return if (gi in gs.indices) rowState(gs[gi].title).firstVisibleItemIndex else 0
    }
    var entries by remember { mutableStateOf<List<Discovery.Entry>?>(null) }
    var progress by remember { mutableStateOf("Inhalte werden eingelesen …") }
    var groups by remember { mutableStateOf<List<Discovery.Group>?>(saved?.groups) }
    var online by remember { mutableStateOf(false) }
    val field = remember { FocusRequester() }
    val chipFocus = remember { FocusRequester() }
    /** Kategorien-Leiste über den Reihen (Aziz 23.12.: „nicht nachvollziehbar, dass unten noch andere Kategorien sind“) */
    val catFocus = remember { List(6) { FocusRequester() } }
    val curRow = remember { androidx.compose.runtime.mutableIntStateOf(0) }
    // Leiste unten nur mit Fernbedienung und genug Höhe (sonst verdeckt sie die Cover)
    val infoBar = !Device.isTouch && androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp >= 500
    /** markierter Treffer – Beschreibung und Grund stehen unten in der Leiste */
    val info = remember { mutableStateOf<Discovery.Hit?>(null) }
    var fieldFocused by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    val adult = app.discoverAdult

    androidx.compose.runtime.DisposableEffect(Unit) { Discovery.opened(); onDispose { qaLog("DISCOVERY zu"); Discovery.closed() } }
    LaunchedEffect(Unit) {
        qaLog("DISCOVERY auf")
        // Das Schnellmenü gibt den Fokus beim Schließen erst einen Moment später ab → Suchfeld mehrmals anfordern
        // (nicht beim Zurückkommen aus einem Film: dann bekommt die zuletzt geöffnete Kachel den Fokus)
        if (saved == null) launch {
            repeat(8) {
                androidx.compose.runtime.withFrameNanos { }
                delay(120)
                if (fieldFocused) return@launch
                runCatching { field.requestFocus() }
            }
        }
        entries = Discovery.index(app) { progress = it }
        // erst danach: sonst lesen beide gleichzeitig alle Film-Listen ein (doppelter Speicher)
        app.startEnricher()
    }
    // suchen, sobald man kurz nicht tippt (oder mit „Suchen“ auf der Tastatur)
    LaunchedEffect(query) { delay(600); asked = query.trim() }
    LaunchedEffect(asked, entries, adult) {
        val e = entries ?: return@LaunchedEffect
        if (asked.length < 2) { groups = null; return@LaunchedEffect }
        val same = searchedFor[0] == (asked to adult) && groups != null
        if (same && onlineDone[0]) return@LaunchedEffect
        val g = if (same) groups!! else Discovery.search(e, asked, adult)
        searchedFor[0] = asked to adult
        onlineDone[0] = false
        groups = g
        dLog("DISCOVERY_SUCHE „$asked“: " + g.joinToString(" | ") { it.title + " " + it.hits.size })
        // dazu live im Internet (TMDB-Schlagwörter) – wie die HTML-Themensuche; im Test-Build nicht (kein Netz verlassen)
        if (de.aze.iptv.data.Tmdb.enabled && !de.aze.iptv.BuildConfig.TEST_HOOKS) {
            online = true
            val live = runCatching {
                de.aze.iptv.data.TmdbTopics.find(asked, adult) { first -> groups = Discovery.withLive(groups ?: g, e, first, adult) }
            }.onFailure { online = false; if (it is kotlinx.coroutines.CancellationException) throw it }.getOrNull()
            online = false
            if (live != null) { groups = Discovery.withLive(groups ?: g, e, live, adult); qaLog("DISCOVERY_INTERNET ${live.titles.size}") }
        }
        onlineDone[0] = true
    }

    // Zurück schließt mit EINEM Druck (Aziz 16.12.) – sonst nahm Compose den ersten Druck nur zum Verlassen der Markierung
    // (in Filme & Serien; beim Fernsehen fängt PlayerScreen ihn schon vorher ab)
    Box(
        Modifier.fillMaxSize().glowScreen().onPreviewKeyEvent { ev ->
            if (ev.key != androidx.compose.ui.input.key.Key.Back) false
            else { if (ev.type == androidx.compose.ui.input.key.KeyEventType.KeyUp) close(); true }
        },
    ) {
        val slim = Device.isTouch && rememberFit().slim
        Column(
            Modifier.fillMaxSize().then(if (Device.isTouch) Modifier.imePadding() else Modifier).padding(horizontal = if (slim) 14.dp else 28.dp, vertical = if (slim) 10.dp else 18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val searchBox: @Composable (Modifier) -> Unit = { mod ->
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    placeholder = { Text("Was möchtest du entdecken?", color = Palette.TextMuted) },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    // „Suchen“/Enter auf der Tastatur: Tastatur zu, weiter nach unten zu den Treffern
                    keyboardActions = KeyboardActions(onSearch = {
                        asked = query.trim(); keyboard?.hide()
                        if (!groups.isNullOrEmpty() && searchedFor[0]?.first == asked) moveTo(0, idxFor(0)) else wantFirst = true
                    }),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Palette.Text, unfocusedTextColor = Palette.Text,
                        focusedBorderColor = Palette.Accent, unfocusedBorderColor = Palette.Line, cursorColor = Palette.Accent,
                        focusedContainerColor = Palette.PanelDark, unfocusedContainerColor = Palette.PanelDark,
                    ),
                    shape = RoundedCornerShape(28.dp),
                    modifier = mod.searchGlow(fieldFocused, Palette.Accent).focusRequester(field)
                        .onFocusChanged { fieldFocused = it.isFocused; if (it.isFocused) { now.inCards = false; qaLog("DISCOVERY_FELD fokus") } }
                        // ▼ aus dem Suchfeld: in die erste Reihe (nicht irgendwohin nach Lage)
                        .onPreviewKeyEvent { ev ->
                            // ▲ aus dem Suchfeld: zum Schalter daneben (▶ gehört im Textfeld der Schreibmarke)
                            if (ev.key == androidx.compose.ui.input.key.Key.DirectionUp) {
                                if (ev.type == androidx.compose.ui.input.key.KeyEventType.KeyDown) runCatching { chipFocus.requestFocus() }
                                true
                            } else if (ev.key != androidx.compose.ui.input.key.Key.DirectionDown || groups.isNullOrEmpty()) false
                            else { if (ev.type == androidx.compose.ui.input.key.KeyEventType.KeyDown) moveTo(0, idxFor(0)); true }
                        },
                )
            }
            val adultChip: @Composable () -> Unit = {
                Box(Modifier.focusRequester(chipFocus)) { Chip(if (adult) "Erwachsene: an" else "Erwachsene: aus", Tints.Orange, "D Erwachsene") { app.toggleDiscoverAdult() } }
            }
            // Handy hochkant: Suchfeld in eigener Zeile über die ganze Breite
            if (slim) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Entdecken", color = Palette.Text, fontSize = 23.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.weight(1f))
                    adultChip()
                    CloseX(onClick = close)
                }
                searchBox(Modifier.fillMaxWidth())
            } else Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Entdecken", color = Palette.Text, fontSize = 23.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                searchBox(Modifier.weight(1f))
                adultChip()
                // Fernseher: die Zurück-Taste schließt – der Knopf nur zum Antippen
                CloseX(onClick = close)
            }
            // Nur der Schalter – keine Vorschläge, kein „Zuletzt gesucht“: Stichworte gibt Aziz selbst ein, niemand soll
            // daraus etwas schließen können (Aziz 14.12.)
            val g = groups
            if (asked.length >= 2 && !g.isNullOrEmpty()) CategoryBar(
                g, current = { if (Device.isTouch) listState.firstVisibleItemIndex else curRow.intValue }, focus = catFocus, online = online,
                // ◀ ▶ in der Leiste: die Reihe darunter kommt gleich mit
                onFocused = { i -> now.inCards = false; curRow.intValue = i; if (!Device.isTouch) scope.launch { runCatching { listState.animateScrollToItem(i) } } },
                onOpen = { i -> if (Device.isTouch) scope.launch { runCatching { listState.animateScrollToItem(i) } } else moveTo(i, idxFor(i)) },
                toField = { runCatching { field.requestFocus() } },
            ) else Text(
                when {
                    // erstes Einlesen (Aziz 17.12.): Hinweis, dass es dauert, und wie weit es ist
                    entries == null && query.isBlank() -> "Die erste Suche dauert etwas länger: Die App liest einmal alle Inhalte ein. · $progress"
                    entries == null -> "Einen Moment – Inhalte werden eingelesen: $progress"
                    asked.length < 2 -> "${entries!!.size} Inhalte durchsuchbar. Gib ein Stichwort oder Thema ein."
                    g == null -> "Suche …"
                    g.isEmpty() && online -> "Suche im Internet …"
                    else -> "Nichts Passendes gefunden." + if (!adult) " (Erwachsenen-Inhalte sind ausgeschlossen.)" else ""
                },
                color = Palette.TextMuted, fontSize = 14.sp, modifier = Modifier.qaPos("DISCOVERY_STATUS"),
            )
            // Stufe 2: wie weit die Beschreibungen der Filme/Serien schon geholt sind
            if (app.expertMode && app.enrichTotal > 0) Text(
                "Mit Beschreibung: ${de.aze.iptv.data.TmdbMeta.found} von ${app.enrichTotal} Filmen/Serien" +
                    if (app.enrichDone < app.enrichTotal) " – wird noch geladen (${app.enrichDone} geprüft); bei den übrigen nur Titel und Kategorie." else "",
                color = Palette.TextMuted, fontSize = 12.sp,
            )
            // je Reihe: wie viele Treffer gezeigt werden; nach „Weiter“ der Fokus auf den ersten neuen
            // bleibt erhalten, wenn nur Internet-Treffer dazukommen (gleiche Suche) – sonst klappte „Weiter“ wieder zu
            val shown = remember(searchedFor[0] ?: (asked to adult)) { mutableStateMapOf<String, Int>().apply { if (saved != null && g === saved.groups) putAll(saved.shown) } }
            var focusNew by remember(g) { mutableStateOf<Pair<String, Int>?>(null) }
            now.groups = g; now.shown = shown
            // Neue Suche: immer ganz oben und in jeder Reihe vorne anfangen (Aziz 02.01.: „bin mitten in der Liste“ – die
            // Stelle der vorigen Suche blieb stehen). Kommen nur Internet-Treffer dazu, bleibt alles stehen – außer man ist
            // noch ganz am Anfang: dann auch am Anfang bleiben, sonst schieben sich die neuen Treffer davor.
            // SideEffect = nach dem Zusammenstellen, aber noch vor dem Anordnen: man sieht kein Springen.
            androidx.compose.runtime.SideEffect {
                if (g == null) { now.search = null; now.placed = null; return@SideEffect }
                if (now.placed === g) return@SideEffect
                val fresh = now.search != searchedFor[0]
                // zurück aus einem Film: gemerkte Ansicht, nichts verschieben
                if (!fresh && now.placed == null) { now.placed = g; return@SideEffect }
                now.placed = g
                now.search = searchedFor[0]
                fun androidx.compose.foundation.lazy.LazyListState.atStart() = firstVisibleItemIndex == 0 && firstVisibleItemScrollOffset == 0
                if (fresh) {
                    now.restoring = false
                    lastIdx.clear(); curRow.intValue = 0; info.value = null; focusBack = null
                    listState.requestScrollToItem(0)
                    rowStates.values.forEach { it.requestScrollToItem(0) }
                    dLog("DISCOVERY_ANFANG")
                } else {
                    // mit der Fernbedienung schon in den Kacheln: nur wenn man noch auf der allerersten steht
                    val untouched = lastIdx.isEmpty() || (lastIdx.size == 1 && lastIdx[0] == 0)
                    if ((Device.isTouch || untouched) && listState.atStart()) listState.requestScrollToItem(0)
                    if (Device.isTouch || untouched) rowStates.values.forEach { if (it.atStart()) it.requestScrollToItem(0) }
                    if (!Device.isTouch && now.inCards && untouched) { lastIdx.clear(); wantFirst = true }
                }
            }
            // Treffer ändern sich (z. B. Ergebnisse aus dem Internet kommen dazu) und die markierte Kachel ist weg:
            // Markierung zurückholen, sonst „hing“ Entdecken (Aziz 17.12.: springt irgendwohin, bewegt sich nicht mehr)
            LaunchedEffect(FocusRescue.tick) {
                if (FocusRescue.tick == 0 || fieldFocused) return@LaunchedEffect
                qaLog("DISCOVERY_FOKUS_RETTUNG")
                val gi = lastIdx.keys.minOrNull()
                if (!g.isNullOrEmpty()) moveTo(gi ?: 0, gi?.let { idxFor(it) } ?: 0) else runCatching { field.requestFocus() }
            }
            LaunchedEffect(g) {
                delay(350)
                if (FocusRescue.anyFocused || fieldFocused) return@LaunchedEffect
                qaLog("DISCOVERY_FOKUS_WEG")
                if (!g.isNullOrEmpty()) moveTo(0, 0) else runCatching { field.requestFocus() }
            }
            // „Suchen“ gedrückt, bevor die Treffer da waren: sobald sie da sind, in die erste Reihe
            LaunchedEffect(g, wantFirst) { if (wantFirst && !g.isNullOrEmpty() && searchedFor[0]?.first == asked) { wantFirst = false; moveTo(0, 0) } }
            // Aziz 22.12. (Foto): Fernseher rücken die markierte Zeile von sich aus auf ein Drittel der Höhe – dadurch stand oben
            // eine angeschnittene Reihe. Mit Fernbedienung bestimmt nur [moveTo], wo die Reihe steht (immer ganz oben);
            // der Abstand unten lässt auch die letzte Reihe bis nach oben.
            val rowSpec = androidx.compose.foundation.gestures.LocalBringIntoViewSpec.current
            val listSpec = remember(infoBar, rowSpec) {
                if (!infoBar) rowSpec else object : androidx.compose.foundation.gestures.BringIntoViewSpec {
                    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = 0f
                }
            }
            if (g != null) androidx.compose.foundation.layout.BoxWithConstraints(Modifier.weight(1f)) {
            val below = if (infoBar) (maxHeight - ROW_H).coerceAtLeast(12.dp) else 16.dp
            androidx.compose.runtime.CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides listSpec) {
            LazyColumn(Modifier.fillMaxSize(), state = listState, verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(bottom = below)) {
                itemsIndexed(g, key = { _, it -> it.title }) { gi, grp ->
                    androidx.compose.runtime.CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides rowSpec) { Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(grp.title, color = Palette.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                            Text("${grp.hits.size}", color = Palette.TextMuted, fontSize = 13.sp)
                        }
                        LazyRow(state = rowState(grp.title), horizontalArrangement = Arrangement.spacedBy(13.dp), contentPadding = PaddingValues(vertical = 6.dp, horizontal = 5.dp)) {
                            val n = shown[grp.title] ?: PAGE
                            val visible = grp.hits.take(n)
                            val lastInRow = visible.size - 1 + if (grp.hits.size > n) 1 else 0
                            itemsIndexed(visible, key = { _, h -> Discovery.hitKey(h) }) { i, h ->
                                val fr = remember { FocusRequester() }
                                androidx.compose.runtime.DisposableEffect(gi, i) { cardFocus[gi to i] = fr; onDispose { if (cardFocus[gi to i] === fr) cardFocus.remove(gi to i) } }
                                val back = focusBack?.let { it.first == grp.title && it.second == Discovery.hitKey(h) } == true
                                val want = back || focusNew?.let { it.first == grp.title && it.second == i } == true
                                HitCard(h, Modifier.focusRequester(fr).rowKeys(gi, i, lastInRow, g.size, { a, b -> moveTo(a, b) }, ::idxFor) { if (runCatching { catFocus[0].requestFocus() }.isFailure) runCatching { field.requestFocus() } },
                                    onFocused = { now.inCards = true; info.value = h; lastIdx[gi] = i; curRow.intValue = gi; if (de.aze.iptv.BuildConfig.TEST_HOOKS) qaLog("DISCOVERY_FOKUS $gi $i") }) {
                                    // Film/Serie: Ansicht merken, damit „Zurück“ genau hierher führt
                                    if (h.e.ref != null) Discovery.saved = Discovery.Saved(
                                        query, g, shown.toMap(), listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset,
                                        rowStates.mapValues { (_, st) -> st.firstVisibleItemIndex to st.firstVisibleItemScrollOffset },
                                        grp.title, Discovery.hitKey(h), onlineDone[0],
                                    )
                                    open(app, h, onOpenRef, live)
                                }
                                if (want) LaunchedEffect(Unit) {
                                    for (k in 0 until 10) {
                                        androidx.compose.runtime.withFrameNanos { }
                                        if (runCatching { fr.requestFocus() }.isSuccess) { if (back) qaLog("DISCOVERY_WIEDER_DA"); break }
                                        delay(60)
                                    }
                                    focusNew = null; focusBack = null
                                }
                            }
                            if (grp.hits.size > n) item(key = "weiter") {
                                val fr = remember { FocusRequester() }
                                androidx.compose.runtime.DisposableEffect(gi, n) { cardFocus[gi to n] = fr; onDispose { if (cardFocus[gi to n] === fr) cardFocus.remove(gi to n) } }
                                MoreCard(grp.hits.size - n, Modifier.focusRequester(fr).rowKeys(gi, n, lastInRow, g.size, { a, b -> moveTo(a, b) }, ::idxFor) { if (runCatching { catFocus[0].requestFocus() }.isFailure) runCatching { field.requestFocus() } },
                                    onFocused = { now.inCards = true; lastIdx[gi] = n; curRow.intValue = gi }) {
                                    qaLog("DISCOVERY_WEITER ${grp.title} ${n + PAGE}")
                                    focusNew = grp.title to n
                                    shown[grp.title] = n + PAGE
                                }
                            }
                        }
                    } }
                }
            }
            }
            }
            // eigene Fläche unter den Reihen (nicht mehr darüber): Beschreibung zum markierten Treffer
            if (infoBar) g?.firstOrNull()?.hits?.firstOrNull()?.let { HitInfo(info, it) }
        }
    }
}

/**
 * Feld unten (Aziz 22.12.: „soll sich abheben und zum Gesamtbild passen“): schwebende Fläche wie die Menüs, links die
 * Übereinstimmung, daneben Titel, zwei Zeilen Beschreibung und der Grund. Feste Höhe – beim Blättern springt nichts.
 */
@Composable
private fun HitInfo(state: androidx.compose.runtime.State<Discovery.Hit?>, start: Discovery.Hit) {
    val h = state.value ?: start
    val tint = when (h.e.kind) { Discovery.TV -> Tints.Live; Discovery.FILM -> Tints.Film; else -> Tints.Series }
    Row(
        Modifier.fillMaxWidth().height(INFO_H).floatPanel(tint, radius = 24.dp, alpha = 1f)
            .background(Color.White.copy(alpha = 0.05f), RoundedCornerShape(20.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column(
            Modifier.width(64.dp).height(64.dp).background(tint.copy(alpha = 0.22f), RoundedCornerShape(16.dp)),
            verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            LineIconView(when (h.e.kind) { Discovery.TV -> LineIcon.TV; Discovery.FILM -> LineIcon.MOVIE; else -> LineIcon.SERIES }, Color.White.copy(alpha = 0.9f), size = 22.dp)
            Text("${h.m.percent} %", color = Palette.Text, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(h.e.title, color = Palette.Text, fontSize = 18.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                Text(where(h.e), color = Palette.TextMuted, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            h.e.desc?.let { Text(it, color = Palette.TextSoft, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 2, overflow = TextOverflow.Ellipsis) }
            Text(h.m.reason, color = Palette.Accent, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

private fun where(e: Discovery.Entry): String {
    val now = System.currentTimeMillis()
    return when (e.kind) {
        Discovery.TV -> (if (e.start <= now && now < e.stop) "läuft jetzt" else whenText(e.start)) + " · " + e.sub
        Discovery.FILM -> "Film" + (if (e.sub.isNotBlank()) " · " + e.sub else "")
        else -> "Serie" + (if (e.sub.isNotBlank()) " · " + e.sub else "")
    }
}

private fun open(app: AppController, h: Discovery.Hit, onOpenRef: (de.aze.iptv.data.VodRef) -> Unit, onLive: () -> Unit) {
    val e = h.e
    dLog("DISCOVERY_OEFFNET ${e.kind} ${e.title}")
    when {
        e.ref != null -> onOpenRef(e.ref)
        e.channel != null -> {
            val now = System.currentTimeMillis()
            // der Eintrag mit der heutigen Nummer (das Verzeichnis kann älter sein als die Senderliste)
            if (e.start <= now && now < e.stop) { app.play(app.lineup.byKey[e.channel.channel.key] ?: e.channel); onLive() }
            else app.message = "„${e.title}“ läuft ${whenText(e.start)} auf ${e.channel.channel.name}"
        }
    }
}

private fun whenText(start: Long): String {
    val now = java.util.Calendar.getInstance()
    val c = java.util.Calendar.getInstance().apply { timeInMillis = start }
    val day = when (c.get(java.util.Calendar.DAY_OF_YEAR) - now.get(java.util.Calendar.DAY_OF_YEAR)) {
        0 -> "heute"; 1 -> "morgen"; 2 -> "übermorgen"
        else -> java.text.SimpleDateFormat("EEE dd.MM.", I18n.locale).format(java.util.Date(start))
    }
    return "$day um " + java.text.SimpleDateFormat("HH:mm", java.util.Locale.GERMANY).format(java.util.Date(start))
}

@Composable
private fun Chip(label: String, tint: androidx.compose.ui.graphics.Color, qa: String, onClick: () -> Unit) {
    Focusable(onClick = onClick, qaName = qa) { focused ->
        Text(
            label, color = if (focused) Palette.OnFocus else Palette.TextSoft, fontSize = 13.sp, maxLines = 1,
            modifier = Modifier
                .then(if (focused) Modifier.focusGlow(RoundedCornerShape(16.dp), tint) else Modifier.background(tint.copy(alpha = 0.12f), RoundedCornerShape(16.dp)))
                .padding(horizontal = 12.dp, vertical = 6.dp + Device.touchPad / 2),
        )
    }
}

/** kurze Namen für die Leiste (die Reihe selbst behält ihre volle Überschrift) */
private fun shortTitle(t: String): String = when {
    t.startsWith("Dokus") -> "Dokus"
    t.startsWith("Im Fernsehen") -> "Im Fernsehen"
    else -> t
}

/**
 * Alle gefundenen Kategorien auf einen Blick, mit Anzahl; die gerade gezeigte ist hervorgehoben.
 * ▲ aus der ersten Reihe führt hierher, ◀ ▶ blättert die Reihen mit, OK/▼ geht in die Reihe, ▲ ins Suchfeld.
 */
@Composable
private fun CategoryBar(
    groups: List<Discovery.Group>, current: () -> Int, focus: List<FocusRequester>, online: Boolean,
    onFocused: (Int) -> Unit, onOpen: (Int) -> Unit, toField: () -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth().qaPos("DISCOVERY_STATUS")) {
        Row(
            Modifier.weight(1f, fill = false).horizontalScroll(androidx.compose.foundation.rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            groups.take(focus.size).forEachIndexed { i, grp ->
                val tint = when (grp.title) { "Filme" -> Tints.Film; "Serien" -> Tints.Series; else -> if (grp.title.startsWith("Im ")) Tints.Live else Tints.Orange }
                val here = current() == i
                val shape = RoundedCornerShape(16.dp)
                Focusable(
                    onClick = { qaLog("DISCOVERY_KATEGORIE $i"); onOpen(i) }, onFocus = { onFocused(i) }, qaName = "DC ${grp.title}",
                    modifier = Modifier.focusRequester(focus[i]).onPreviewKeyEvent { ev ->
                        val down = ev.type == androidx.compose.ui.input.key.KeyEventType.KeyDown
                        when (ev.key) {
                            androidx.compose.ui.input.key.Key.DirectionDown -> { if (down) onOpen(i); true }
                            androidx.compose.ui.input.key.Key.DirectionUp -> { if (down) toField(); true }
                            androidx.compose.ui.input.key.Key.DirectionLeft -> i == 0
                            androidx.compose.ui.input.key.Key.DirectionRight -> i >= groups.size - 1
                            else -> false
                        }
                    },
                ) { focused ->
                    Row(
                        Modifier
                            .then(
                                if (focused) Modifier.focusGlow(shape, tint)
                                else Modifier.background(tint.copy(alpha = if (here) 0.34f else 0.10f), shape)
                                    .border(1.dp, tint.copy(alpha = if (here) 0.9f else 0.28f), shape),
                            )
                            .padding(horizontal = 13.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        Text(
                            shortTitle(grp.title), color = if (focused) Palette.OnFocus else if (here) Palette.Text else Palette.TextSoft,
                            fontSize = 14.sp, lineHeight = 18.sp, fontWeight = if (here || focused) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1,
                        )
                        Text("${grp.hits.size}", color = if (focused) Palette.OnFocus else Palette.TextMuted, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 1)
                    }
                }
            }
        }
        val hint = when {
            online -> "sucht weiter im Internet …"
            !Device.isTouch && groups.size > 1 -> "▲▼ Kategorie wechseln"
            else -> null
        }
        if (hint != null) Text(hint, color = Palette.TextMuted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

private const val PAGE = 40
private val COVER_W = 108.dp
private val COVER_H = 162.dp
private val CARD_H = 184.dp
/** eine Reihe mit Überschrift (für den Abstand unter der letzten Reihe) */
private val ROW_H = 226.dp
private val INFO_H = 104.dp

/** was gerade angezeigt wird – für die Pfeiltasten (kein Compose-Zustand) */
private class DiscoverNow {
    var groups: List<Discovery.Group>? = null
    var shown: Map<String, Int> = emptyMap()
    /** wofür die Reihen zuletzt an den Anfang gestellt wurden, und für welche Treffer */
    var search: Pair<String, Boolean>? = null
    var placed: List<Discovery.Group>? = null
    /** gemerkte Stellen der Reihen gelten noch (zurück aus einem Film) */
    var restoring = false
    /** Markierung steht auf einer Kachel (nicht im Suchfeld oder in der Kategorien-Leiste) */
    var inCards = false
}

/**
 * Pfeiltasten auf einer Kachel in Reihe [gi] an Stelle [i]: ▲▼ = andere Reihe (an der dort zuletzt markierten Stelle),
 * ▲ in der ersten Reihe = Suchfeld, ◀ am Anfang / ▶ am Ende = stehen bleiben (nicht in eine andere Reihe springen).
 */
private fun Modifier.rowKeys(
    gi: Int, i: Int, last: Int, rows: Int, moveTo: (Int, Int) -> Unit, idxFor: (Int) -> Int, toField: () -> Unit,
): Modifier = onPreviewKeyEvent { ev ->
    val k = ev.key
    val down = ev.type == androidx.compose.ui.input.key.KeyEventType.KeyDown
    when (k) {
        androidx.compose.ui.input.key.Key.DirectionDown -> { if (down && gi + 1 < rows) moveTo(gi + 1, idxFor(gi + 1)); true }
        androidx.compose.ui.input.key.Key.DirectionUp -> { if (down) { if (gi > 0) moveTo(gi - 1, idxFor(gi - 1)) else toField() }; true }
        androidx.compose.ui.input.key.Key.DirectionLeft -> i == 0
        androidx.compose.ui.input.key.Key.DirectionRight -> i >= last
        else -> false
    }
}

/** Ende einer Reihe: „Weiter“ zeigt die nächsten 40 Treffer */
@Composable
private fun MoreCard(rest: Int, modifier: Modifier = Modifier, onFocused: () -> Unit = {}, onClick: () -> Unit) {
    Focusable(modifier = modifier, onClick = onClick, onFocus = onFocused, qaName = "DH_WEITER") { focused ->
        Column(
            Modifier.width(COVER_W).height(COVER_H)
                .then(if (focused) Modifier.focusGlow(RoundedCornerShape(14.dp), Tints.Series) else Modifier.background(Palette.Panel.copy(alpha = 0.85f), RoundedCornerShape(14.dp)))
                .padding(10.dp),
            verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("Weiter ›", color = if (focused) Palette.Text else Tints.Series, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            Text("noch $rest", color = Palette.TextMuted, fontSize = 12.sp)
        }
    }
}

@Composable
private fun HitCard(h: Discovery.Hit, modifier: Modifier = Modifier, onFocused: () -> Unit = {}, onClick: () -> Unit) {
    val e = h.e
    val shape = RoundedCornerShape(12.dp)
    val tint = when (e.kind) { Discovery.TV -> Tints.Live; Discovery.FILM -> Tints.Film; else -> Tints.Series }
    Focusable(modifier = modifier, onClick = onClick, onFocus = onFocused, qaName = if (de.aze.iptv.BuildConfig.TEST_HOOKS) "DH ${e.title}" else null) { focused ->
        if (e.kind == Discovery.TV) {
            // Sendung: kein Cover – Senderlogo, Uhrzeit und Titel, gleich hoch wie die Cover
            val now = System.currentTimeMillis()
            val running = e.start <= now && now < e.stop
            Column(
                Modifier.width(196.dp).height(COVER_H)
                    .then(if (focused) Modifier.focusGlow(shape, tint) else Modifier.background(Palette.Panel, shape).border(1.dp, Palette.Line, shape))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Row(Modifier.fillMaxWidth().height(40.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (e.cover != null) coil.compose.AsyncImage(model = e.cover, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.size(40.dp))
                    else LineIconView(LineIcon.TV, Palette.TextMuted, size = 26.dp)
                    androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
                    PercentBadge(h.m.percent)
                }
                Text(e.title, color = Palette.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 3, overflow = TextOverflow.Ellipsis, lineHeight = 18.sp)
                androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
                Text(where(e), color = if (running) Palette.Running else Palette.TextMuted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        } else Column(Modifier.width(COVER_W).height(CARD_H).focusGrow(focused, 0.05f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Box(
                Modifier.width(COVER_W).height(COVER_H).then(if (focused) Modifier.focusGlow(shape, tint) else Modifier),
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.fillMaxSize().padding(if (focused) 2.dp else 0.dp).clip(shape).background(Palette.Raised), contentAlignment = Alignment.Center) {
                    CoverImage(e.cover, e.title, e.kind == Discovery.SERIE, Modifier.fillMaxSize())
                }
                PercentBadge(h.m.percent, Modifier.align(Alignment.TopEnd).padding(7.dp))
            }
            Text(e.title, color = if (focused) Palette.Text else Palette.TextSoft, fontSize = 12.sp, lineHeight = 15.sp,
                fontWeight = if (focused) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Übereinstimmung in Prozent – dunkles Schild, auf jedem Cover lesbar */
@Composable
private fun PercentBadge(percent: Int, modifier: Modifier = Modifier) {
    Text("$percent %", color = Palette.Accent, fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
        modifier = modifier.background(Palette.Ground.copy(alpha = 0.82f), RoundedCornerShape(7.dp)).padding(horizontal = 6.dp, vertical = 2.dp))
}
