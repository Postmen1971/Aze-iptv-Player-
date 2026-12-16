package de.aze.iptv.ui

import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.Key
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.aze.iptv.AppController
import de.aze.iptv.data.Football
import de.aze.iptv.data.MatchChannel
import de.aze.iptv.data.TodayMatch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private class GuideData(
    val matches: List<TodayMatch>,
    /** eigene Sender je Spiel (Programmzeitschrift + TV-Plan zugeordnet) */
    val channels: Map<String, List<MatchChannel>>,
    /** alle Sender laut TV-Plan je Spiel */
    val listed: Map<String, List<de.aze.iptv.data.TvListings.Broadcast>>,
    val error: String?,
    /** Woher kamen Daten – zur Fehlersuche unten angezeigt */
    val diag: String = "",
    /** zur Fehlersuche: ähnliche Spiele bei liveonsat je Spiel */
    val similar: Map<String, List<String>> = emptyMap(),
    /** eigene Sender für die Ähnlichkeitssuche (Sender aus dem TV-Plan selbst auswählen) */
    val names: Football.NameIndex? = null,
)

/**
 * „Fußball heute“: alle Spiele des Tages (wie in SkorText) – OK öffnet ein Fenster mit den Sendern,
 * die das Spiel laut Programmzeitschrift zeigen. OK auf einem Sender schaltet hin, Zurück schließt das Fenster.
 */
@Composable
fun FootballGuide(
    app: AppController,
    onClose: () -> Unit,
    /** Nach der Senderwahl: Spiel und alle gefundenen Sender (für die Liste rechts) */
    onWatch: ((String, List<de.aze.iptv.data.NumberedChannel>) -> Unit)? = null,
    /** TV-Plan mit Vorschau offen: Bild des Players klein oben rechts zeigen */
    onPreview: (Boolean) -> Unit = {},
) {
    val epg = app.epg
    val lineup = app.lineup
    var popup by remember { mutableStateOf<TodayMatch?>(null) }
    /** Spiel, dessen liveonsat-Senderliste gerade mit Vorschau durchgegangen wird */
    var zap by remember { mutableStateOf<TodayMatch?>(null) }
    LaunchedEffect(zap) { onPreview(zap != null) }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { onPreview(false) } }
    var reload by remember { mutableIntStateOf(0) }

    /** Spiel-Details (Tore, Rote Karten) aus der großen Karte */
    var details by remember { mutableStateOf<TodayMatch?>(null) }
    BackHandler { if (details != null) details = null else if (popup != null) popup = null else onClose() }

    val data by produceState<GuideData?>(null, epg, lineup, reload) {
        value = withContext(Dispatchers.IO) {
            val matches = runCatching { Football.today() }
            val list = matches.getOrDefault(emptyList())
            val plan = emptyList<de.aze.iptv.data.TvListings.Broadcast>()
            // Erste Quelle für Sender: liveonsat.com (wie das Enigma2-Plugin FootOnSat)
            val los = runCatching { de.aze.iptv.data.LiveOnSat.today() }.getOrDefault(emptyList())
            val names = Football.nameIndex(lineup)
            // Gemeinschaftsliste (von anderen Geräten gelernt) – höchstens alle 12 h aus dem Internet
            app.refreshCommunity()
            val community = app.community
            val learned = app.losLearned
            val byKey = if (learned.isEmpty()) emptyMap() else lineup.all.associateBy { it.channel.key }
            val dayStart = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0)
            }.timeInMillis
            val idx = Football.index(epg, lineup, dayStart, dayStart + 30 * 3_600_000L)
            val listed = list.associate { m ->
                // Nur europäische Sender, deutsche/türkische zuerst
                val fromLos = de.aze.iptv.data.LiveOnSat.europeanSorted(de.aze.iptv.data.LiveOnSat.forMatch(m, los))
                    .map { de.aze.iptv.data.TvListings.Broadcast("", it, "") }
                m.id to (fromLos + de.aze.iptv.data.TvListings.forMatch(m, plan)).distinctBy { it.channel.lowercase() }
            }
            GuideData(
                matches = list,
                channels = list.associate { m ->
                    val fromEpg = Football.channelsFor(m, idx)
                    val fromPlan = listed[m.id].orEmpty().flatMap { b ->
                        // selbst bestätigte Zuordnung hat Vorrang vor der automatischen Erkennung
                        val own = learned[b.channel.lowercase()]?.let { byKey[it] }
                        val shared = community[b.channel.lowercase()].orEmpty().flatMap { Football.byOwnName(it, names) }.distinct()
                        (if (own != null) listOf(own) else if (shared.isNotEmpty()) shared else Football.matchByName(b.channel, names))
                            .map { MatchChannel(it, null, true, b.channel) }
                    }
                    m.id to (fromPlan + fromEpg).distinctBy { it.channel.channel.key }
                        .sortedWith(compareBy({ !it.sure }, { it.channel.number }))
                },
                listed = listed,
                error = matches.exceptionOrNull()?.let { "Spiele konnten nicht geladen werden (Internet?)" },
                similar = list.associate { m ->
                    m.id to de.aze.iptv.data.LiveOnSat.similar(m, los).map { "${it.home} v ${it.away} (${it.channels.size} Sender)" }
                },
                names = names,
                diag = "Quellen – liveonsat: ${de.aze.iptv.data.LiveOnSat.lastStatus} · " +
                    "Programmzeitschrift: ${idx.items.size} deiner Sender mit Programm",
            )
        }
    }

    val first = remember { FocusRequester() }
    /** zuletzt markiertes Spiel (Id) – nach dem Schließen eines Fensters geht es dort weiter; null = große Karte */
    var selectedId by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(data, popup, zap, details) {
        if (data != null && popup == null && zap == null && details == null) {
            withFrameNanos { }
            runCatching { first.requestFocus() }
        }
    }
    val time = remember { SimpleDateFormat("HH:mm", Locale.GERMANY) }

    // TV-Plan mit Vorschau: statt der Spielübersicht (die Übersicht kommt mit Zurück wieder)
    val z = zap
    if (z != null) {
        ListingZap(
            app = app,
            match = z,
            listed = data?.listed?.get(z.id).orEmpty().map { it.channel },
            findSimilar = { name -> data?.names?.let { Football.matchByNameLoose(name, it) }.orEmpty() },
            // was andere Geräte zu diesem liveonsat-Sender gelernt haben
            findShared = { name ->
                val idx = data?.names
                if (idx == null) emptyList()
                else app.community[name.lowercase()].orEmpty().flatMap { Football.byOwnName(it, idx) }.distinctBy { it.channel.key }
            },
            onBack = { zap = null },
            onFull = { list ->
                onWatch?.invoke("${z.home} – ${z.away}", list)
                zap = null
                popup = null
                onClose()
            },
        )
        return
    }
    // Neuer Look (Aziz 16.12., Vorbild „Sports“ von StreamVault – nur die Idee, kein Code): ganze Fläche, oben Liga-Filter,
    // große Karte mit dem wichtigsten Spiel (Wappen, Stand, Minute, eigene Sender), darunter je Liga eine Reihe Spielkarten.
    Box(Modifier.fillMaxSize().background(Palette.Ground.copy(alpha = 0.97f)).background(Palette.ScreenBrush)) {
        Column(
            Modifier.fillMaxSize().padding(horizontal = if (Device.isTouch) 14.dp else 28.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                IconDisc(LineIcon.FOOTBALL, Tints.Green, 38.dp)
                Column(Modifier.weight(1f)) {
                    Text("Fußball heute", color = Palette.Text, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    Text(
                        remember { SimpleDateFormat("EEEE, d. MMMM", Locale.GERMANY).format(Date()) } + " · " +
                            Device.hint("OK = TV-Plan mit Vorschau · OK lang = alle Sender · Zurück schließt", "Spiel antippen = TV-Plan · lange tippen = alle Sender"),
                        color = Palette.TextMuted, fontSize = 12.sp, maxLines = 2,
                    )
                }
                if (Device.isTouch) TvButton("Schließen", onClick = onClose)
            }
            if (epg.channelCount == 0) {
                Text("Hinweis: Noch keine Programmzeitschrift geladen – ohne sie können keine Sender gefunden werden.", color = Palette.Highlight, fontSize = 12.sp)
            }
            val d = data
            if (app.showDiag || app.expertMode) d?.diag?.takeIf { it.isNotEmpty() }?.let { Text(it, color = Palette.TextMuted, fontSize = 12.sp) }
            when {
                d == null -> LoadingHint("Spiele werden geladen …")
                d.matches.isEmpty() -> {
                    Text(d.error ?: "Heute keine Spiele in den SkorText-Ligen.", color = Palette.TextSoft, fontSize = 15.sp)
                    TvButton(if (d.error != null) "Nochmal versuchen" else "Schließen", modifier = Modifier.focusRequester(first), onClick = {
                        if (d.error != null) reload++ else onClose()
                    })
                }
                else -> SportBoard(
                    app = app,
                    d = d,
                    first = first,
                    selectedId = selectedId,
                    onSelect = { selectedId = it },
                    onOpen = { m -> if (d.listed[m.id].orEmpty().isNotEmpty()) zap = m else popup = m },
                    onAll = { m -> popup = m },
                    onDetails = { m -> details = m },
                    onPlay = { m, nc ->
                        app.play(nc)
                        onWatch?.invoke("${m.home} – ${m.away}", d.channels[m.id].orEmpty().map { it.channel })
                        onClose()
                    },
                )
            }
        }

        details?.let { m -> MatchDetailDialog(app, m) { details = null } }

        val p = popup
        if (p != null) {
            MatchPopup(
                match = p,
                channels = data?.channels?.get(p.id).orEmpty(),
                listed = data?.listed?.get(p.id).orEmpty(),
                similar = data?.similar?.get(p.id).orEmpty(),
                current = app.current?.channel?.key,
                findSimilar = { name -> data?.names?.let { Football.matchByNameLoose(name, it) }.orEmpty() },
                onZap = { zap = p },
                onPlay = { nc ->
                    app.play(nc)
                    onWatch?.invoke("${p.home} – ${p.away}", data?.channels?.get(p.id).orEmpty().map { it.channel })
                    popup = null
                    onClose()
                },
                onClose = { popup = null },
            )
        }
    }
}

@Composable
private fun MatchPopup(
    match: TodayMatch,
    channels: List<MatchChannel>,
    listed: List<de.aze.iptv.data.TvListings.Broadcast>,
    similar: List<String>,
    current: String?,
    findSimilar: (String) -> List<de.aze.iptv.data.NumberedChannel>,
    onZap: () -> Unit,
    onPlay: (de.aze.iptv.data.NumberedChannel) -> Unit,
    onClose: () -> Unit,
) {
    val first = remember(match.id) { FocusRequester() }
    // Sender aus dem TV-Plan, zu dem gerade ähnliche eigene Sender gezeigt werden (Zurück = wieder zur Übersicht)
    var pick by remember(match.id) { mutableStateOf<String?>(null) }
    val pickFirst = remember { FocusRequester() }
    BackHandler(enabled = pick != null) { pick = null }
    LaunchedEffect(pick) {
        withFrameNanos { }
        runCatching { if (pick != null) pickFirst.requestFocus() else first.requestFocus() }
    }
    LaunchedEffect(match.id) {
        withFrameNanos { }
        runCatching { first.requestFocus() }
    }
    val time = remember { SimpleDateFormat("HH:mm", Locale.GERMANY) }
    // Aziz 08.12.: Fenster im neuen Look (Karte mit Farbschimmer, Kopf mit Symbol im Farbkreis, Knöpfe als Karten)
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.5f)), contentAlignment = Alignment.Center) { WindowLook(Tints.Green) {
        Column(
            Modifier
                .widthIn(max = 500.dp)
                .heightIn(max = 440.dp)
                .windowCard(Tints.Green)
                // Handy quer: Inhalt kann höher sein als der Bildschirm → scrollen, damit „Schließen“ erreichbar bleibt
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            WindowHeader(
                LineIcon.FOOTBALL, Tints.Green, "${match.home} – ${match.away}",
                sub = match.league + " · " + (if (match.live) "läuft (${match.status})" else time.format(Date(match.kickoff)) + " Uhr"),
            )
            val picked = pick
            if (picked != null) {
                val similarOwn = remember(picked) { findSimilar(picked) }
                Text("Ähnlich wie „$picked“ in deiner Liste:", color = Palette.TextSoft, fontSize = 14.sp)
                if (similarOwn.isEmpty()) {
                    Text("Nichts Ähnliches in deiner Senderliste gefunden.", color = Palette.TextMuted, fontSize = 13.sp)
                    TvButton("Zurück", modifier = Modifier.focusRequester(pickFirst), onClick = { pick = null })
                } else {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        itemsIndexed(similarOwn) { i, nc ->
                            Focusable(
                                modifier = Modifier.fillMaxWidth().then(if (i == 0) Modifier.focusRequester(pickFirst) else Modifier),
                                onClick = { onPlay(nc) },
                            ) { focused ->
                                Row(
                                    Modifier.fillMaxWidth()
                                        .then(if (focused) Modifier.focusGlow(RoundedCornerShape(8.dp), Tints.Green) else Modifier.background(Palette.PanelDark, RoundedCornerShape(8.dp)))
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text("${nc.number}", color = if (focused) Palette.OnFocus else Palette.Highlight, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.width(52.dp))
                                    Text(nc.channel.name, color = if (focused) Palette.OnFocus else Palette.Text, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            } else if (channels.isEmpty() && listed.isEmpty()) {
                Text(
                    "Kein Sender gefunden – weder in deiner Programmzeitschrift noch im TV-Plan.",
                    color = Palette.TextSoft, fontSize = 14.sp,
                )
                if (similar.isNotEmpty()) {
                    Text("Bei liveonsat gefunden (Name passt nicht genau): " + similar.joinToString(" · "), color = Palette.TextMuted, fontSize = 12.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
                TvButton("Schließen", modifier = Modifier.focusRequester(first), onClick = onClose)
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    // liveonsat-Liste selbst durchgehen: Sender mit Vorschau ausprobieren (▲ von oben erreichbar)
                    if (listed.isNotEmpty()) item {
                        TvButton(
                            "📺 TV-Plan durchgehen – mit Vorschau",
                            modifier = Modifier.fillMaxWidth().then(if (channels.isEmpty()) Modifier.focusRequester(first) else Modifier),
                            onClick = onZap,
                        )
                    }
                    if (channels.isEmpty()) item {
                        Text("Keiner dieser Sender wurde in deiner Senderliste sicher erkannt:", color = Palette.TextSoft, fontSize = 14.sp)
                    }
                    itemsIndexed(channels) { i, mc ->
                        Focusable(
                            modifier = Modifier.fillMaxWidth().then(if (i == 0) Modifier.focusRequester(first) else Modifier),
                            onClick = { onPlay(mc.channel) },
                        ) { focused ->
                            val fg = if (focused) Palette.OnFocus else Palette.Text
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .then(
                                        if (focused) Modifier.focusGlow(RoundedCornerShape(8.dp), Tints.Green)
                                        else Modifier.background(if (mc.channel.channel.key == current) Palette.Raised else Palette.PanelDark, RoundedCornerShape(8.dp)),
                                    )
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text("${mc.channel.number}", color = if (focused) fg else Palette.Highlight, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.width(52.dp))
                                    Text(mc.channel.channel.name, color = fg, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                    if (!mc.sure) Text("vermutlich", color = if (focused) fg else Palette.TextMuted, fontSize = 11.sp)
                                }
                                val prog = mc.programme
                                Text(
                                    if (prog != null) time.format(Date(prog.start)) + "  " + prog.title else "laut liveonsat: ${mc.listed}",
                                    color = if (focused) fg else Palette.TextMuted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                    // Weitere Sender laut TV-Plan, die nicht in deiner Liste sind
                    val own = channels.mapNotNull { it.listed?.lowercase() }.toSet()
                    val others = listed.filter { it.channel.lowercase() !in own }
                    if (others.isNotEmpty()) {
                        item {
                            Text(
                                "Laut liveonsat außerdem – OK zeigt ähnliche Sender aus deiner Liste:",
                                color = Palette.TextMuted, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                        itemsIndexed(others.take(40)) { i, b ->
                            Focusable(
                                modifier = Modifier.fillMaxWidth(),
                                onClick = { pick = b.channel },
                            ) { focused ->
                                Text(
                                    b.channel,
                                    color = if (focused) Palette.OnFocus else Palette.TextSoft, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.fillMaxWidth()
                                        .then(if (focused) Modifier.focusGlow(RoundedCornerShape(6.dp), Tints.Green) else Modifier.background(Palette.PanelDark.copy(alpha = 0.5f), RoundedCornerShape(6.dp)))
                                        .padding(horizontal = 10.dp, vertical = 5.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    } }
}


/**
 * Senderliste zum Spiel rechts am Rand: ▲▼ wählt, der Sender wird nach kurzem Verweilen gezeigt (OK sofort).
 * Bleibt offen, bis man Zurück drückt – so kann man vergleichen, wo das Spiel am besten läuft.
 */
@Composable
fun MatchZapPanel(
    app: AppController,
    title: String,
    channels: List<de.aze.iptv.data.NumberedChannel>,
    modifier: Modifier,
    onClose: () -> Unit,
) {
    BackHandler(onBack = onClose)
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var job by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    val startIndex = channels.indexOfFirst { it.channel.key == app.current?.channel?.key }.coerceAtLeast(0)
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        runCatching { first.requestFocus() }
    }
    Column(
        modifier
            .fillMaxHeight()
            .width(300.dp)
            .background(Palette.overlayBrush(0.93f))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(title, color = Palette.Text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        GlyphText(Device.hint("▲▼ Sender wechseln · Zurück schließt", "Sender antippen · Zurück schließt"), color = Palette.TextMuted, fontSize = 12.sp)
        LazyColumn(
            state = androidx.compose.foundation.lazy.rememberLazyListState(initialFirstVisibleItemIndex = (startIndex - 3).coerceAtLeast(0)),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            itemsIndexed(channels, key = { _, nc -> nc.channel.key }) { i, nc ->
                val playing = app.current?.channel?.key == nc.channel.key
                Focusable(
                    modifier = Modifier.fillMaxWidth().then(if (i == startIndex) Modifier.focusRequester(first) else Modifier),
                    onClick = { job?.cancel(); app.play(nc) },
                    onFocus = {
                        // kurz verweilen, dann umschalten (schnelles Durchblättern lädt nicht jeden Sender)
                        job?.cancel()
                        if (!playing) job = scope.launch { kotlinx.coroutines.delay(700); app.play(nc) }
                    },
                ) { focused ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .then(
                                if (focused) Modifier.focusGlow(RoundedCornerShape(9.dp))
                                else if (playing) Modifier.background(Palette.Raised, RoundedCornerShape(9.dp))
                                else Modifier,
                            )
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("${nc.number}", color = if (focused) Palette.OnFocus else Palette.Highlight, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.width(48.dp))
                        Text(nc.channel.name, color = if (focused) Palette.OnFocus else Palette.Text, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        if (playing) LineIconView(LineIcon.PLAY, if (focused) Palette.OnFocus else Palette.Highlight, size = 14.dp, weight = 2f)
                    }
                }
            }
        }
    }
}


/**
 * liveonsat-Senderliste eines Spiels selbst durchgehen: links die Sender laut liveonsat, daneben die ähnlichen Sender
 * aus der eigenen Liste. Ein eigener Sender läuft nach kurzem Verweilen (oder OK) als kleines Bild oben rechts.
 * OK auf dem laufenden Sender = Vollbild, und die Zuordnung wird gemerkt (beim nächsten Spiel automatisch richtig).
 */
@Composable
private fun ListingZap(
    app: AppController,
    match: TodayMatch,
    listed: List<String>,
    findSimilar: (String) -> List<de.aze.iptv.data.NumberedChannel>,
    findShared: (String) -> List<de.aze.iptv.data.NumberedChannel>,
    onBack: () -> Unit,
    onFull: (List<de.aze.iptv.data.NumberedChannel>) -> Unit,
) {
    BackHandler(onBack = onBack)
    var sel by remember { mutableIntStateOf(0) }
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    val ctxTouch = androidx.compose.ui.platform.LocalContext.current
    val touchDevice = Device.isTouch
    // Fokus bleibt immer in den beiden Spalten (vorher rutschte er unten ins Leere → ◀ ging nicht mehr)
    val leftReqs = remember(listed.size) { List(listed.size) { FocusRequester() } }
    var leftFocus by remember { mutableIntStateOf(0) }
    var rightFocus by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        runCatching { leftReqs.firstOrNull()?.requestFocus() }
    }
    val name = listed.getOrNull(sel)
    val learnedKey = name?.let { app.losLearned[it.lowercase()] }
    // ✓ = von anderen Geräten bestätigt (Gemeinschaftsliste)
    val shared = remember(name) { if (name == null) emptyList() else findShared(name) }
    val sharedKeys = remember(shared) { shared.map { it.channel.key }.toSet() }
    val candidates = remember(name, learnedKey) {
        if (name == null) emptyList() else {
            val own = learnedKey?.let { k -> app.lineup.all.firstOrNull { it.channel.key == k } }
            // Reihenfolge: selbst gemerkt ★, von anderen bestätigt ✓, dann ähnliche Namen
            (listOfNotNull(own) + shared + findSimilar(name)).distinctBy { it.channel.key }
        }
    }
    val rightReqs = remember(candidates) { List(candidates.size) { FocusRequester() } }
    fun merke(nc: de.aze.iptv.data.NumberedChannel) {
        if (name == null) return
        app.learnLos(name, nc)
        app.message = "★ Gemerkt: „$name“ = ${nc.channel.name}"
    }
    // Breiten aus der Bildschirmbreite: am Fernseher (960 dp) wie bisher, am Handy überlappten Vorschau, Hilfe und Listen
    val cfg = androidx.compose.ui.platform.LocalConfiguration.current
    val previewW = footballPreviewWidth(cfg.screenWidthDp)
    val listsW = (cfg.screenWidthDp.dp - previewW - 24.dp - 24.dp - 24.dp - 12.dp).coerceAtLeast(240.dp)
    val leftW = minOf(260.dp, listsW * 0.48f)
    val rightW = minOf(280.dp, listsW - leftW)
    val lowScreen = cfg.screenHeightDp < 480
    Box(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxHeight().padding(start = 24.dp, top = 24.dp, bottom = 24.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            // Links: Sender laut liveonsat
            Column(
                Modifier.fillMaxHeight().width(leftW).background(Palette.Panel, RoundedCornerShape(12.dp)).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Text("${match.home} – ${match.away}", color = Palette.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                GlyphText("Sender laut liveonsat · ▶ oder OK = rechts", color = Palette.TextMuted, fontSize = 12.sp)
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.onPreviewKeyEvent { e ->
                        if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        when (e.key) {
                            Key.DirectionUp -> leftFocus == 0
                            Key.DirectionDown -> leftFocus >= listed.size - 1
                            Key.DirectionRight -> { runCatching { rightReqs.firstOrNull()?.requestFocus() }; true }
                            Key.DirectionLeft -> true
                            else -> false
                        }
                    },
                ) {
                    itemsIndexed(listed) { i, l ->
                        Focusable(
                            modifier = Modifier.fillMaxWidth().focusRequester(leftReqs[i]),
                            // Tablet: Antippen wählt den Sender (dort gibt es keinen Fokus); Fernbedienung: OK springt nach rechts
                            onClick = {
                                if (sel != i) {
                                    sel = i; leftFocus = i
                                    // Tablet: alte Fokus-Markierung (oben) weg, damit die Auswahl sichtbar wandert
                                    if (touchDevice) focusManager.clearFocus()
                                } else runCatching { rightReqs.firstOrNull()?.requestFocus() }
                            },
                            onFocus = { sel = i; leftFocus = i },
                        ) { focused ->
                            val known = app.losLearned.containsKey(l.lowercase())
                            GlyphText(
                                (if (known) "★ " else "") + l,
                                color = if (focused) Palette.OnFocus else if (i == sel) Palette.Highlight else Palette.TextSoft,
                                fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.fillMaxWidth()
                                    .then(if (focused) Modifier.focusGlow(RoundedCornerShape(7.dp)) else Modifier.background(if (i == sel) Palette.Accent.copy(alpha = 0.28f) else Palette.PanelDark, RoundedCornerShape(7.dp)))
                                    .padding(horizontal = 10.dp, vertical = 7.dp),
                            )
                        }
                    }
                }
            }
            // Daneben: passende Sender aus der eigenen Liste
            Column(
                Modifier.fillMaxHeight().width(rightW).background(Palette.Panel, RoundedCornerShape(12.dp)).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Text("In deiner Liste", color = Palette.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                GlyphText("★ gemerkt · ✓ von anderen bestätigt · ◀ zurück", color = Palette.TextMuted, fontSize = 12.sp)
                val hint = remember(name, candidates) { name?.let { Football.otherCountryHint(it, candidates.firstOrNull()?.channel) } }
                if (hint != null) Text(hint, color = Palette.Accent, fontSize = 12.sp)
                if (candidates.isEmpty()) {
                    Text(
                        "„${name ?: ""}“ gibt es in deiner Liste nicht – links einen anderen Sender wählen.",
                        color = Palette.TextSoft, fontSize = 13.sp,
                    )
                }
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.onPreviewKeyEvent { e ->
                        if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        when (e.key) {
                            Key.DirectionUp -> rightFocus == 0
                            Key.DirectionDown -> rightFocus >= candidates.size - 1
                            Key.DirectionLeft -> { runCatching { leftReqs.getOrNull(sel)?.requestFocus() }; true }
                            Key.DirectionRight -> true
                            else -> false
                        }
                    },
                ) {
                    itemsIndexed(candidates, key = { _, nc -> nc.channel.key }) { i, nc ->
                        val playing = app.current?.channel?.key == nc.channel.key
                        Focusable(
                            modifier = Modifier.fillMaxWidth().focusRequester(rightReqs[i]),
                            // OK = in der Vorschau zeigen; OK auf dem laufenden Sender = Vollbild und merken
                            onClick = {
                                if (playing) {
                                    merke(nc)
                                    onFull(candidates)
                                } else app.play(nc)
                            },
                            // OK lang = nur merken (★), in der Vorschau bleiben
                            onLongClick = { merke(nc); if (!playing) app.play(nc) },
                            onFocus = { rightFocus = i },
                        ) { focused ->
                            Row(
                                Modifier.fillMaxWidth()
                                    .then(if (focused) Modifier.focusGlow(RoundedCornerShape(7.dp)) else Modifier.background(if (playing) Palette.Raised else Palette.PanelDark, RoundedCornerShape(7.dp)))
                                    .padding(horizontal = 10.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                val fg = if (focused) Palette.OnFocus else Palette.Text
                                Text("${nc.number}", color = if (focused) fg else Palette.Highlight, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.width(46.dp))
                                Text(nc.channel.name, color = fg, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                if (nc.channel.key == learnedKey) GlyphText("★", color = if (focused) fg else Palette.Highlight, fontSize = 13.sp)
                                else if (nc.channel.key in sharedKeys) GlyphText("✓", color = if (focused) fg else Palette.Highlight, fontSize = 13.sp)
                                if (playing) LineIconView(LineIcon.PLAY, if (focused) fg else Palette.Highlight, size = 14.dp, modifier = Modifier.padding(start = 4.dp), weight = 2f)
                            }
                        }
                    }
                }
            }
        }
        // Bedienung gut sichtbar unter dem kleinen Bild
        Column(Modifier.align(Alignment.TopEnd).padding(top = 24.dp + previewW * (9f / 16f) + 12.dp, end = 24.dp).width(previewW), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            app.current?.let { cur ->
                Text("${cur.number}  ${cur.channel.name}", color = Palette.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                app.epg.now(cur.channel)?.let { Text(it.title, color = Palette.EpgText, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis) }
            }
            // flacher Bildschirm (Handy quer): die Bedienhilfe passt nicht mehr unter das Bild
            if (!lowScreen) Column(
                Modifier.padding(top = 10.dp).background(Palette.Panel, RoundedCornerShape(10.dp)).padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text("OK  = Sender in der Vorschau zeigen", color = Palette.TextSoft, fontSize = 13.sp)
                GlyphText("OK nochmal  = Vollbild + ★ merken", color = Palette.TextSoft, fontSize = 13.sp)
                GlyphText("OK lang  = nur ★ merken", color = Palette.Highlight, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                GlyphText("◀ zurück zur linken Liste · ZURÜCK = Spiel", color = Palette.TextMuted, fontSize = 12.sp)
            }
        }
    }
}


/** Breite der kleinen Vorschau im TV-Plan: Fernseher 360 dp, schmalere Bildschirme anteilig */
internal fun footballPreviewWidth(screenWidthDp: Int): androidx.compose.ui.unit.Dp =
    if (screenWidthDp >= 940) 360.dp else (screenWidthDp * 0.34f).dp

// ───────────── „Fußball heute“ im neuen Look (16.12.) ─────────────

/** Wichtigkeit der Ligen: wählt das Spiel für die große Karte und die Reihenfolge der Reihen */
private val LEAGUE_ORDER = listOf(
    "Champions League", "Bundesliga", "Süper Lig", "Länderspiel", "Europa League", "Premier League", "LaLiga", "Serie A",
    "DFB-Pokal", "Türkiye Kupası", "Conference League", "Ligue 1", "2. Bundesliga", "Eredivisie", "Liga Portugal", "1. Lig", "3. Liga",
)
private fun leagueRank(l: String) = LEAGUE_ORDER.indexOf(l).let { if (it < 0) 99 else it }

private const val FILTER_ALL = "Alle"
private const val FILTER_LIVE = "Live"

/** Spiel für die große Karte: läuft gerade (wichtigste Liga), sonst das nächste wichtige, sonst das erste */
internal fun heroMatch(list: List<TodayMatch>, now: Long = System.currentTimeMillis()): TodayMatch? =
    list.filter { it.live }.minWithOrNull(compareBy({ leagueRank(it.league) }, { it.kickoff }))
        ?: list.filter { it.status.isEmpty() && it.kickoff >= now - 15 * 60_000L }
            .minWithOrNull(compareBy({ leagueRank(it.league) / 4 }, { it.kickoff }))
        ?: list.firstOrNull()

/** Kürzel im Kreis, wenn kein Wappen da ist: „Bayern München“ → „BM“, „Galatasaray“ → „GA“ */
internal fun teamInitials(name: String): String {
    val skip = setOf("fc", "sc", "sv", "vfb", "vfl", "tsg", "ac", "as", "ss", "cf", "rb", "fk", "sk", "afc", "ssc", "1.", "1")
    val words = name.split(' ', '-', '.').filter { it.isNotBlank() && it.lowercase() !in skip }
    return when {
        words.size >= 2 -> "${words[0].first()}${words[1].first()}"
        words.size == 1 -> words[0].take(2)
        else -> name.take(2)
    }.uppercase()
}

@Composable
private fun SportBoard(
    app: AppController,
    d: GuideData,
    first: FocusRequester,
    selectedId: String?,
    onSelect: (String?) -> Unit,
    onOpen: (TodayMatch) -> Unit,
    onAll: (TodayMatch) -> Unit,
    onDetails: (TodayMatch) -> Unit,
    onPlay: (TodayMatch, de.aze.iptv.data.NumberedChannel) -> Unit,
) {
    var filter by remember { mutableStateOf(FILTER_ALL) }
    val leagues = remember(d) { d.matches.map { it.league }.distinct().sortedBy { leagueRank(it) } }
    val liveCount = d.matches.count { it.live }
    val shown = when (filter) {
        FILTER_ALL -> d.matches
        FILTER_LIVE -> d.matches.filter { it.live }
        else -> d.matches.filter { it.league == filter }
    }
    val hero = heroMatch(shown)
    val time = remember { SimpleDateFormat("HH:mm", Locale.GERMANY) }

    // Liga-Filter
    androidx.compose.foundation.lazy.LazyRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 4.dp, horizontal = 2.dp),
    ) {
        val chips = listOf(FILTER_ALL to d.matches.size) + (if (liveCount > 0) listOf(FILTER_LIVE to liveCount) else emptyList()) +
            leagues.map { l -> l to d.matches.count { it.league == l } }
        items(chips.size) { i ->
            val (label, n) = chips[i]
            SportChip(label, n, label == filter, live = label == FILTER_LIVE) { filter = label; onSelect(null); qaLog("FUSSBALL_FILTER $label") }
        }
    }

    androidx.compose.foundation.lazy.LazyColumn(
        verticalArrangement = Arrangement.spacedBy(14.dp),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 24.dp),
    ) {
        if (hero != null) item(key = "hero") {
            HeroMatchCard(
                m = hero,
                channels = d.channels[hero.id].orEmpty(),
                planned = d.listed[hero.id].orEmpty().size,
                first = if (selectedId == null || selectedId == hero.id + "#hero") first else null,
                time = time,
                onFocus = { onSelect(hero.id + "#hero") },
                onOpen = { onOpen(hero) },
                onAll = { onAll(hero) },
                onDetails = { onDetails(hero) },
                onPlay = { nc -> onPlay(hero, nc) },
            )
        }
        val byLeague = shown.groupBy { it.league }.toList().sortedBy { leagueRank(it.first) }
        byLeague.forEach { (league, ms) ->
            item(key = "liga $league") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(league, color = Palette.Text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                        Text("${ms.size} Spiele", color = Palette.TextMuted, fontSize = 12.sp)
                    }
                    androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(ms.size) { i ->
                            val m = ms[i]
                            val idx = d.matches.indexOf(m)
                            MatchCard(
                                m = m,
                                channels = d.channels[m.id].orEmpty().size,
                                planned = d.listed[m.id].orEmpty().size,
                                time = time,
                                qaName = "F $idx",
                                modifier = if (selectedId == m.id) Modifier.focusRequester(first) else Modifier,
                                onFocus = { onSelect(m.id) },
                                onClick = { onOpen(m) },
                                onLong = { onAll(m) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SportChip(label: String, count: Int, selected: Boolean, live: Boolean, onClick: () -> Unit) {
    Focusable(onClick = onClick, qaName = "FC $label") { focused ->
        val tint = if (live) Tints.Live else Tints.Green
        Row(
            Modifier
                .then(
                    when {
                        focused -> Modifier.focusGlow(RoundedCornerShape(20.dp), tint)
                        selected -> Modifier.background(tint.copy(alpha = 0.22f), RoundedCornerShape(20.dp))
                            .border(1.dp, tint.copy(alpha = 0.7f), RoundedCornerShape(20.dp))
                        else -> Modifier.background(Palette.Panel.copy(alpha = 0.9f), RoundedCornerShape(20.dp))
                            .border(1.dp, Palette.Line, RoundedCornerShape(20.dp))
                    },
                )
                .padding(horizontal = 14.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (live) Box(Modifier.size(7.dp).background(Tints.Live, androidx.compose.foundation.shape.CircleShape))
            Text(label, color = if (focused || selected) Palette.Text else Palette.TextSoft, fontSize = 14.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1)
            Text("$count", color = Palette.TextMuted, fontSize = 12.sp)
        }
    }
}

/** LIVE-Schild bzw. Minute/Status */
@Composable
private fun LiveBadge(m: TodayMatch) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (m.live) {
            Text(
                "LIVE", color = Tints.Live, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp,
                modifier = Modifier.background(Tints.Live.copy(alpha = 0.16f), RoundedCornerShape(6.dp)).padding(horizontal = 7.dp, vertical = 2.dp),
            )
            Text(if (m.status == "HZ") "Halbzeit" else m.status, color = Palette.Text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        } else if (m.status.isNotEmpty()) {
            Text(m.status, color = Palette.TextMuted, fontSize = 13.sp)
        }
    }
}

/** Wappen (LiveScore) oder Kürzel im Kreis */
@Composable
private fun TeamCrest(url: String?, name: String, size: androidx.compose.ui.unit.Dp) {
    var failed by remember(url) { mutableStateOf(url == null) }
    Box(
        Modifier.size(size).background(Palette.Highlight.copy(alpha = if (failed) 0.12f else 0.06f), androidx.compose.foundation.shape.CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (!failed) coil.compose.AsyncImage(
            model = url, contentDescription = null, modifier = Modifier.size(size * 0.8f),
            onError = { failed = true },
        ) else Text(teamInitials(name), color = Palette.TextSoft, fontSize = (size.value * 0.36f).sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun TeamLine(name: String, img: String?, goals: String?, big: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (big) 12.dp else 8.dp)) {
        TeamCrest(img, name, if (big) 40.dp else 26.dp)
        Text(
            name, color = Palette.Text, fontSize = if (big) 22.sp else 15.sp, fontWeight = FontWeight.SemiBold,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
        )
        if (goals != null) Text(goals, color = Palette.Text, fontSize = if (big) 26.sp else 17.sp, fontWeight = FontWeight.Bold)
    }
}

private fun goalsOf(m: TodayMatch): Pair<String?, String?> {
    val p = m.score?.split(':') ?: return null to null
    return p.getOrNull(0) to p.getOrNull(1)
}

@Composable
private fun HeroMatchCard(
    m: TodayMatch,
    channels: List<MatchChannel>,
    planned: Int,
    first: FocusRequester?,
    time: SimpleDateFormat,
    onFocus: () -> Unit,
    onOpen: () -> Unit,
    onAll: () -> Unit,
    onDetails: () -> Unit,
    onPlay: (de.aze.iptv.data.NumberedChannel) -> Unit,
) {
    val (g1, g2) = goalsOf(m)
    val shape = RoundedCornerShape(20.dp)
    val narrow = Device.isTouch && androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp < 600
    val left: @Composable (Modifier) -> Unit = { mod ->
        Column(mod, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(m.league, color = Tints.Green, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                LiveBadge(m)
            }
            TeamLine(m.home, m.homeImg, g1, big = true)
            TeamLine(m.away, m.awayImg, g2, big = true)
            Text(
                when {
                    m.live -> "Anstoß war um ${time.format(Date(m.kickoff))} Uhr"
                    m.status == "Ende" -> "Beendet · Anstoß ${time.format(Date(m.kickoff))} Uhr"
                    else -> "Anstoß heute um ${time.format(Date(m.kickoff))} Uhr"
                },
                color = Palette.TextMuted, fontSize = 13.sp,
            )
        }
    }
    val right: @Composable (Modifier) -> Unit = { mod ->
        Column(mod, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                if (channels.isNotEmpty()) "Läuft bei dir auf" else if (planned > 0) "$planned Sender im TV-Plan" else "Kein Sender gefunden",
                color = Palette.TextMuted, fontSize = 13.sp,
            )
            var firstUsed = false
            channels.take(2).forEach { mc ->
                val useFirst = !firstUsed; firstUsed = true
                Focusable(
                    modifier = Modifier.fillMaxWidth().then(if (useFirst && first != null) Modifier.focusRequester(first) else Modifier),
                    onClick = { onPlay(mc.channel) }, onFocus = onFocus, qaName = "FH Sender ${mc.channel.channel.name}",
                ) { focused ->
                    Row(
                        Modifier.fillMaxWidth()
                            .then(if (focused) Modifier.focusGlow(RoundedCornerShape(12.dp), Tints.Green) else Modifier.background(Palette.Panel, RoundedCornerShape(12.dp)))
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        LineIconView(LineIcon.TV, if (focused) Palette.OnFocus else Tints.Green, size = 16.dp)
                        Text("${mc.channel.number}  ${mc.channel.channel.name}", color = Palette.Text, fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val planMod = if (!firstUsed && first != null) Modifier.focusRequester(first) else Modifier
                firstUsed = true
                if (planned > 0) TvButton("TV-Plan", modifier = planMod, onClick = { onFocus(); onOpen() })
                TvButton("Alle Sender", modifier = if (planned > 0) Modifier else planMod, onClick = { onFocus(); onAll() })
                if (m.live || m.status == "Ende") TvButton("Spiel-Details", onClick = { onFocus(); onDetails() })
            }
        }
    }
    Box(
        Modifier.fillMaxWidth()
            .glowCard(Tints.Green, shape = shape, strength = 0.9f)
            .padding(18.dp),
    ) {
        if (narrow) Column(verticalArrangement = Arrangement.spacedBy(14.dp)) { left(Modifier.fillMaxWidth()); right(Modifier.fillMaxWidth()) }
        else Row(horizontalArrangement = Arrangement.spacedBy(22.dp)) {
            left(Modifier.weight(1.15f))
            Box(Modifier.width(1.dp).height(150.dp).background(Palette.Line))
            right(Modifier.weight(1f))
        }
    }
}

@Composable
private fun MatchCard(
    m: TodayMatch,
    channels: Int,
    planned: Int,
    time: SimpleDateFormat,
    qaName: String,
    modifier: Modifier,
    onFocus: () -> Unit,
    onClick: () -> Unit,
    onLong: () -> Unit,
) {
    val (g1, g2) = goalsOf(m)
    Focusable(modifier = modifier, onClick = onClick, onLongClick = onLong, onFocus = onFocus, qaName = qaName) { focused ->
        val shape = RoundedCornerShape(16.dp)
        Column(
            Modifier.width(250.dp)
                .then(if (focused) Modifier.focusGlow(shape, Tints.Green) else Modifier.glowCard(Tints.Green, shape = shape, strength = 0.55f))
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (m.live) "" else time.format(Date(m.kickoff)) + " Uhr", color = Palette.TextSoft, fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f),
                )
                LiveBadge(m)
            }
            TeamLine(m.home, m.homeImg, g1, big = false)
            TeamLine(m.away, m.awayImg, g2, big = false)
            Text(
                when {
                    channels > 0 -> "$channels Sender bei dir"
                    planned > 0 -> "$planned im TV-Plan"
                    else -> "kein Sender gefunden"
                },
                color = if (channels > 0) Tints.Green else Palette.TextMuted, fontSize = 12.sp,
            )
        }
    }
}
