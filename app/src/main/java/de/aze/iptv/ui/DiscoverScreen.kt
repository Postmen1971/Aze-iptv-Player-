package de.aze.iptv.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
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
import androidx.compose.material3.Text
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
fun DiscoverScreen(app: AppController, onOpenRef: (de.aze.iptv.data.VodRef) -> Unit, onClose: () -> Unit) {
    // Schließen: gemerkte Ansicht verwerfen (sie gilt nur für „Film ansehen und zurück“)
    val close = { Discovery.saved = null; onClose() }
    BackHandler(onBack = close)
    // zurück aus einem Film: die ganze Ansicht wieder da, ohne neu zu suchen (Aziz 16.12.)
    val saved = remember { Discovery.saved.also { Discovery.saved = null; app.discoverBack = null } }
    val restored = saved?.query.orEmpty()
    var query by remember { mutableStateOf(restored) }
    var asked by remember { mutableStateOf(restored) }
    // wofür die angezeigten Treffer gelten – nach dem Zurückkommen nicht neu suchen, auch nicht, wenn das Verzeichnis
    // neu eingelesen wird (z. B. Programmzeitschrift aktualisiert, Emulator-Test 16.12.)
    val searchedFor = remember { arrayOf<Pair<String, Boolean>?>(saved?.let { it.query to app.discoverAdult }) }
    val listState = remember { androidx.compose.foundation.lazy.LazyListState(saved?.listIndex ?: 0, saved?.listOffset ?: 0) }
    val rowStates = remember { HashMap<String, androidx.compose.foundation.lazy.LazyListState>() }
    fun rowState(title: String) = rowStates.getOrPut(title) {
        val r = saved?.rows?.get(title)
        androidx.compose.foundation.lazy.LazyListState(r?.first ?: 0, r?.second ?: 0)
    }
    var focusBack by remember { mutableStateOf(saved?.let { it.focusGroup to it.focusKey }) }
    var entries by remember { mutableStateOf<List<Discovery.Entry>?>(null) }
    var progress by remember { mutableStateOf("Inhalte werden eingelesen …") }
    var groups by remember { mutableStateOf<List<Discovery.Group>?>(saved?.groups) }
    var online by remember { mutableStateOf(false) }
    val field = remember { FocusRequester() }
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
        app.startEnricher()
        entries = Discovery.index(app) { progress = it }
    }
    // suchen, sobald man kurz nicht tippt (oder mit „Suchen“ auf der Tastatur)
    LaunchedEffect(query) { delay(600); asked = query.trim() }
    LaunchedEffect(asked, entries, adult) {
        val e = entries ?: return@LaunchedEffect
        if (asked.length < 2) { groups = null; return@LaunchedEffect }
        if (searchedFor[0] == (asked to adult) && groups != null) return@LaunchedEffect
        searchedFor[0] = asked to adult
        val g = Discovery.search(e, asked, adult)
        groups = g
        dLog("DISCOVERY_SUCHE „$asked“: " + g.joinToString(" | ") { it.title + " " + it.hits.size })
        // dazu live im Internet (TMDB-Schlagwörter) – wie die HTML-Themensuche; im Test-Build nicht (kein Netz verlassen)
        if (de.aze.iptv.data.Tmdb.enabled && !de.aze.iptv.BuildConfig.TEST_HOOKS) {
            online = true
            val live = runCatching { de.aze.iptv.data.TmdbTopics.find(asked, adult) }
                .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrNull()
            online = false
            if (live != null) { groups = Discovery.withLive(g, e, live, adult); qaLog("DISCOVERY_INTERNET ${live.titles.size}") }
        }
    }

    // Zurück schließt mit EINEM Druck (Aziz 16.12.) – sonst nahm Compose den ersten Druck nur zum Verlassen der Markierung
    // (in Filme & Serien; beim Fernsehen fängt PlayerScreen ihn schon vorher ab)
    Box(
        Modifier.fillMaxSize().background(Palette.Ground.copy(alpha = 0.97f)).onPreviewKeyEvent { ev ->
            if (ev.key != androidx.compose.ui.input.key.Key.Back) false
            else { if (ev.type == androidx.compose.ui.input.key.KeyEventType.KeyUp) close(); true }
        },
    ) {
        Column(Modifier.fillMaxSize().padding(horizontal = 28.dp, vertical = 18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                IconDisc(LineIcon.SEARCH, Tints.Series, 38.dp)
                Column(Modifier.weight(1f)) {
                    Text("AZE DEEP DISCOVERY", color = Palette.Text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 3.sp)
                    Text("Suche nach Themen – im Fernsehen, in Filmen und Serien aller Playlists", color = Palette.TextMuted, fontSize = 13.sp)
                }
                WindowLook(Tints.Series) { TvButton("Schließen", onClick = close) }
            }
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                placeholder = { Text("Was möchtest du entdecken?", color = Palette.TextMuted) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                // „Suchen“/Enter auf der Tastatur: Tastatur zu, weiter nach unten zu den Treffern
                keyboardActions = KeyboardActions(onSearch = { asked = query.trim(); keyboard?.hide(); focusManager.moveFocus(FocusDirection.Down) }),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Palette.Text, unfocusedTextColor = Palette.Text,
                    focusedBorderColor = Tints.Series, unfocusedBorderColor = Palette.Line, cursorColor = Tints.Series,
                ),
                modifier = Modifier.fillMaxWidth().focusRequester(field)
                    .onFocusChanged { fieldFocused = it.isFocused; if (it.isFocused) qaLog("DISCOVERY_FELD fokus") },
            )
            // Nur der Schalter – keine Vorschläge, kein „Zuletzt gesucht“: Stichworte gibt Aziz selbst ein, niemand soll
            // daraus etwas schließen können (Aziz 14.12.)
            Row { Chip(if (adult) "Erwachsene: an" else "Erwachsene: aus", Tints.Orange, "D Erwachsene") { app.toggleDiscoverAdult() } }
            val g = groups
            Text(
                when {
                    entries == null -> progress
                    asked.length < 2 -> "${entries!!.size} Inhalte durchsuchbar. Gib ein Stichwort oder Thema ein."
                    g == null -> "Suche …"
                    g.isEmpty() && online -> "Suche im Internet …"
                    g.isEmpty() -> "Nichts Passendes gefunden." + if (!adult) " (Erwachsenen-Inhalte sind ausgeschlossen.)" else ""
                    else -> "${g.sumOf { it.hits.size }} Treffer – sortiert nach Übereinstimmung" + if (online) " · suche zusätzlich im Internet …" else ""
                },
                color = Palette.TextMuted, fontSize = 14.sp, modifier = Modifier.qaPos("DISCOVERY_STATUS"),
            )
            // Stufe 2: wie weit die Beschreibungen der Filme/Serien schon geholt sind
            if (app.enrichTotal > 0) Text(
                "Mit Beschreibung: ${de.aze.iptv.data.TmdbMeta.found} von ${app.enrichTotal} Filmen/Serien" +
                    if (app.enrichDone < app.enrichTotal) " – wird noch geladen (${app.enrichDone} geprüft); bei den übrigen nur Titel und Kategorie." else "",
                color = Palette.TextMuted, fontSize = 12.sp,
            )
            // je Reihe: wie viele Treffer gezeigt werden; nach „Weiter“ der Fokus auf den ersten neuen
            val shown = remember(g) { mutableStateMapOf<String, Int>().apply { if (saved != null && g === saved.groups) putAll(saved.shown) } }
            var focusNew by remember(g) { mutableStateOf<Pair<String, Int>?>(null) }
            if (g != null) LazyColumn(Modifier.weight(1f), state = listState, verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(bottom = 16.dp)) {
                items(g, key = { it.title }) { grp ->
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("${grp.title}  ·  ${grp.hits.size}", color = Palette.TextSoft, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        LazyRow(state = rowState(grp.title), horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(vertical = 4.dp, horizontal = 2.dp)) {
                            val n = shown[grp.title] ?: PAGE
                            val visible = grp.hits.take(n)
                            itemsIndexed(visible, key = { _, h -> Discovery.hitKey(h) }) { i, h ->
                                val fr = remember { FocusRequester() }
                                val back = focusBack?.let { it.first == grp.title && it.second == Discovery.hitKey(h) } == true
                                val want = back || focusNew?.let { it.first == grp.title && it.second == i } == true
                                HitCard(h, if (want) Modifier.focusRequester(fr) else Modifier) {
                                    // Film/Serie: Ansicht merken, damit „Zurück“ genau hierher führt
                                    if (h.e.ref != null) Discovery.saved = Discovery.Saved(
                                        query, g, shown.toMap(), listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset,
                                        rowStates.mapValues { (_, st) -> st.firstVisibleItemIndex to st.firstVisibleItemScrollOffset },
                                        grp.title, Discovery.hitKey(h),
                                    )
                                    open(app, h, onOpenRef, close)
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
                                MoreCard(grp.hits.size - n) {
                                    qaLog("DISCOVERY_WEITER ${grp.title} ${n + PAGE}")
                                    focusNew = grp.title to n
                                    shown[grp.title] = n + PAGE
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun open(app: AppController, h: Discovery.Hit, onOpenRef: (de.aze.iptv.data.VodRef) -> Unit, onClose: () -> Unit) {
    val e = h.e
    dLog("DISCOVERY_OEFFNET ${e.kind} ${e.title}")
    when {
        e.ref != null -> onOpenRef(e.ref)
        e.channel != null -> {
            val now = System.currentTimeMillis()
            if (e.start <= now && now < e.stop) { app.play(e.channel); onClose() }
            else app.message = "„${e.title}“ läuft ${whenText(e.start)} auf ${e.channel.channel.name}"
        }
    }
}

private fun whenText(start: Long): String {
    val now = java.util.Calendar.getInstance()
    val c = java.util.Calendar.getInstance().apply { timeInMillis = start }
    val day = when (c.get(java.util.Calendar.DAY_OF_YEAR) - now.get(java.util.Calendar.DAY_OF_YEAR)) {
        0 -> "heute"; 1 -> "morgen"; 2 -> "übermorgen"
        else -> java.text.SimpleDateFormat("EEE dd.MM.", java.util.Locale.GERMANY).format(java.util.Date(start))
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
                .padding(horizontal = 12.dp, vertical = 6.dp),
        )
    }
}

private const val PAGE = 40

/** Ende einer Reihe: „Weiter“ zeigt die nächsten 40 Treffer */
@Composable
private fun MoreCard(rest: Int, onClick: () -> Unit) {
    Focusable(onClick = onClick, qaName = "DH_WEITER") { focused ->
        Column(
            Modifier.width(150.dp).height(132.dp)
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
private fun HitCard(h: Discovery.Hit, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val e = h.e
    val ctx = LocalContext.current
    val now = System.currentTimeMillis()
    val tint = when (e.kind) { Discovery.TV -> Tints.Live; Discovery.FILM -> Tints.Film; else -> Tints.Series }
    Focusable(modifier = modifier, onClick = onClick, qaName = if (de.aze.iptv.BuildConfig.TEST_HOOKS) "DH ${e.title}" else null) { focused ->
        Row(
            Modifier.width(320.dp).height(132.dp)
                .then(if (focused) Modifier.focusGlow(RoundedCornerShape(14.dp), tint) else Modifier.background(Palette.Panel.copy(alpha = 0.85f), RoundedCornerShape(14.dp)))
                .padding(10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(Modifier.width(74.dp).height(112.dp).clip(RoundedCornerShape(8.dp)).background(Palette.Raised), contentAlignment = Alignment.Center) {
                when {
                    e.ref != null && e.cover != null -> coil.compose.AsyncImage(
                        model = posterRequest(ctx, e.cover, e.title, e.kind == Discovery.SERIE), contentDescription = null,
                        contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
                    )
                    e.cover != null -> coil.compose.AsyncImage(model = e.cover, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.size(60.dp))
                    else -> LineIconView(if (e.kind == Discovery.TV) LineIcon.TV else LineIcon.MOVIE, Palette.TextMuted, size = 26.dp)
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(e.title, color = if (focused) Palette.Text else Palette.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                        maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 17.sp, modifier = Modifier.weight(1f))
                    Text("${h.m.percent} %", color = tint, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 6.dp))
                }
                val where = when (e.kind) {
                    Discovery.TV -> (if (e.start <= now && now < e.stop) "läuft jetzt" else whenText(e.start)) + " · " + e.sub
                    Discovery.FILM -> "Film" + (if (e.sub.isNotBlank()) " · " + e.sub else "")
                    else -> "Serie" + (if (e.sub.isNotBlank()) " · " + e.sub else "")
                }
                Text(where, color = if (e.kind == Discovery.TV && e.start <= now && now < e.stop) Palette.Running else Palette.TextMuted,
                    fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(h.m.reason, color = Palette.TextSoft, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 15.sp)
                if (!e.hasDesc) Text("Keine Beschreibung vorhanden", color = Palette.TextMuted, fontSize = 11.sp, maxLines = 1)
                else if (e.desc != null) Text(e.desc, color = Palette.TextMuted, fontSize = 11.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 13.sp)
            }
        }
    }
}
