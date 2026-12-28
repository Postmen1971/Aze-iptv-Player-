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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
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
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** zuletzt geöffnetes Spiel (nur solange die App läuft) */
private var lastMatchId: String? = null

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

    BackHandler { if (popup != null) popup = null else onClose() }

    val data by produceState<GuideData?>(null, epg, lineup, reload) {
        // beide Quellen gleichzeitig holen (vorher nacheinander), dann eine Stufe unter der Bedienung rechnen
        val (matches, los) = withContext(Dispatchers.IO) {
            kotlinx.coroutines.coroutineScope {
                val a = async { runCatching { Football.today() } }
                // Erste Quelle für Sender: liveonsat.com (wie das Enigma2-Plugin FootOnSat)
                val b = async { runCatching { de.aze.iptv.data.LiveOnSat.today() }.getOrDefault(emptyList()) }
                // Gemeinschaftsliste (von anderen Geräten gelernt) – höchstens alle 12 h aus dem Internet
                app.refreshCommunity()
                a.await() to b.await()
            }
        }
        value = withContext(Steer.work) {
            val list = matches.getOrDefault(emptyList())
            val plan = emptyList<de.aze.iptv.data.TvListings.Broadcast>()
            val names = Football.nameIndex(lineup)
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
    var selected by remember { mutableIntStateOf(0) }
    // Liste behält ihre Stelle, auch während der TV-Plan offen ist (Aziz 20.12.: nach Zurück landete man ganz oben
    // bei 11:30 statt beim 20-Uhr-Spiel, und es hing kurz – die Zeile war gar nicht da und bekam keine Markierung)
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    val spotted = remember { booleanArrayOf(false) }
    LaunchedEffect(data, popup, zap) {
        if (data != null && popup == null && zap == null) {
            // neu geöffnet: wieder beim zuletzt angesehenen Spiel (Aziz 22.12.), sonst oben
            if (!spotted[0]) {
                spotted[0] = true
                data?.matches?.indexOfFirst { it.id == lastMatchId }?.takeIf { it > 0 }?.let { selected = it }
            }
            withFrameNanos { }
            val shown = listState.layoutInfo.visibleItemsInfo.any { it.index == selected }
            if (!shown) runCatching { listState.scrollToItem((selected - 2).coerceAtLeast(0)) }
            withFrameNanos { }
            if (runCatching { first.requestFocus() }.isFailure) {
                // zur Not nochmal nach einem weiteren Bild
                withFrameNanos { }
                runCatching { first.requestFocus() }
            }
            qaLog("FUSSBALL_ZURUECK $selected")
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
    val fit = rememberFit()
    val low = fit.low
    val tightRow = Device.isTouch && fit.slim
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f))) {
        Column(
            Modifier
                .glideIn()
                .fillMaxHeight()
                .fillMaxWidth(if (fit.upright) 1f else if (Device.isTouch && fit.w < 760) 0.8f else 0.64f)
                .padding(if (low) 5.dp else 10.dp)
                .floatPanel(Tints.Green, alpha = 0.97f)
                .padding(horizontal = if (low) 12.dp else 16.dp, vertical = if (low) 8.dp else 14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Fußball heute", color = Palette.Text, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                data?.matches?.takeIf { it.isNotEmpty() }?.let { ms ->
                    CountPill(if (ms.size == 1) "1 Spiel" else "${ms.size} Spiele")
                    val live = ms.count { it.live }
                    if (live > 0) CountPill("$live live")
                }
                CloseX(onClick = onClose)
            }
            // flacher Bildschirm (Handy quer): Platz für die Spiele statt für die Bedienhilfe
            if (!low) Text(Device.hint("OK = TV-Plan mit Vorschau · OK lang = Übersicht · Zurück schließt", "Spiel antippen = TV-Plan mit Vorschau · lange tippen = Übersicht"), color = Palette.TextMuted, fontSize = 13.sp)
            if (epg.channelCount == 0) {
                Text(
                    "Hinweis: Noch keine Programmzeitschrift geladen – ohne sie können keine Sender gefunden werden.",
                    color = Palette.Highlight, fontSize = 12.sp,
                )
            }
            val d = data
            if (app.showDiag || app.expertMode) d?.diag?.takeIf { it.isNotEmpty() }?.let { Text(it, color = Palette.TextMuted, fontSize = 12.sp) }
            when {
                d == null -> LoadingHint("Spiele werden geladen …")
                d.matches.isEmpty() -> {
                    Text(d.error ?: "Heute keine Spiele in den SkorText-Ligen.", color = Palette.TextSoft, fontSize = 15.sp)
                    // Handy/Tablet hat oben schon das ✕
                    if (d.error != null || !Device.isTouch) TvButton(if (d.error != null) "Nochmal versuchen" else "Schließen", modifier = Modifier.focusRequester(first), onClick = {
                        if (d.error != null) reload++ else onClose()
                    })
                }
                else -> LazyColumn(state = listState, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    itemsIndexed(d.matches, key = { i, m -> "$i|" + m.id }) { i, m ->
                        val newLeague = i == 0 || d.matches[i - 1].league != m.league
                        if (newLeague) {
                            Row(
                                Modifier.fillMaxWidth().padding(top = if (i == 0) 2.dp else 9.dp, bottom = 4.dp, start = 4.dp, end = 4.dp),
                                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Text(m.league, color = Tints.Green, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Box(Modifier.weight(1f).height(1.dp).background(Color.White.copy(alpha = 0.09f)))
                            }
                        }
                        val n = d.channels[m.id].orEmpty().size
                        val planned = d.listed[m.id].orEmpty().size
                        Focusable(
                            qaName = "F $i",
                            // Fokus-Anker auf der zuletzt gewählten Zeile – nach dem Schließen des Fensters geht es dort weiter
                            modifier = Modifier.fillMaxWidth().then(if (i == selected) Modifier.focusRequester(first) else Modifier),
                            // OK: gleich den TV-Plan mit Vorschau öffnen (wenn liveonsat Sender kennt), sonst die Übersicht
                            // (selected auch beim Antippen merken – Touch setzt keine Markierung)
                            onClick = { selected = i; lastMatchId = m.id; if (planned > 0) zap = m else popup = m },
                            // OK lang: die Übersicht (Sender aus Programmzeitschrift und TV-Plan)
                            onLongClick = { selected = i; lastMatchId = m.id; popup = m },
                            onFocus = { selected = i },
                        ) { focused ->
                            val fg = if (focused) Palette.OnFocus else Palette.Text
                            val soft = if (focused) Palette.OnFocus else Palette.TextMuted
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .then(if (focused) Modifier.focusGlow(RoundedCornerShape(14.dp)) else Modifier.background(Color.White.copy(alpha = 0.04f), RoundedCornerShape(14.dp)))
                                    .padding(horizontal = 8.dp, vertical = if (Device.isTouch) 9.dp else 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(if (tightRow) 8.dp else 10.dp),
                            ) {
                                // Uhrzeit als Feld, laufende Spiele rot (Entwurf „6-Fußball“)
                                Box(
                                    Modifier.width(56.dp).height(28.dp)
                                        .background(if (m.live) Palette.Live else Color.White.copy(alpha = if (focused) 0.18f else 0.07f), RoundedCornerShape(9.dp)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        if (m.live) m.status else time.format(Date(m.kickoff)),
                                        color = if (m.live) Color.White else fg,
                                        fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                                    )
                                }
                                Text(
                                    if (tightRow) "${m.home}\n${m.away}" else "${m.home} – ${m.away}", color = fg, fontSize = if (tightRow) 14.sp else 15.sp, fontWeight = FontWeight.SemiBold,
                                    lineHeight = 19.sp, maxLines = if (tightRow) 2 else 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                                )
                                m.score?.let { Text(it, color = fg, fontSize = 17.sp, fontWeight = FontWeight.Bold) }
                                Text(
                                    when {
                                        n > 0 -> "$n Sender"
                                        planned > 0 -> "$planned im Plan"
                                        else -> "–"
                                    },
                                    color = if (n > 0 && !focused) Tints.Green else soft, fontSize = 12.sp, maxLines = 1,
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                    modifier = Modifier.widthIn(min = if (tightRow) 0.dp else 76.dp)
                                        .background(if (focused) Color.White.copy(alpha = 0.16f) else if (n > 0) Tints.Green.copy(alpha = 0.13f) else Color.White.copy(alpha = 0.05f), RoundedCornerShape(10.dp))
                                        .padding(horizontal = 10.dp, vertical = 4.dp),
                                )
                            }
                        }
                    }
                }
            }
        }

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
    // Senderlisten (LazyColumn) scrollen selbst. Dann darf das Fenster NICHT zusätzlich scrollen – Compose stürzt sonst ab
    // („Vertically scrollable component was measured with an infinity maximum height“, Aziz 22.12.)
    val onlyText = pick == null && channels.isEmpty() && listed.isEmpty()
    // Aziz 08.12.: Fenster im neuen Look (Karte mit Farbschimmer, Kopf mit Symbol im Farbkreis, Knöpfe als Karten)
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.5f)), contentAlignment = Alignment.Center) { WindowLook(Tints.Green) {
        Column(
            Modifier
                .padding(horizontal = 12.dp, vertical = 8.dp)
                .widthIn(max = 500.dp)
                .heightIn(max = if (Device.isTouch) 600.dp else 440.dp)
                .windowCard(Tints.Green)
                .qaPos("SPIEL_FENSTER ${if (pick != null) "aehnlich" else if (onlyText) "leer" else "sender"}")
                // Handy quer: Inhalt kann höher sein als der Bildschirm → scrollen, damit „Schließen“ erreichbar bleibt
                .then(if (onlyText) Modifier.verticalScroll(rememberScrollState()) else Modifier)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.Top) { Box(Modifier.weight(1f)) { WindowHeader(
                LineIcon.FOOTBALL, Tints.Green, "${match.home} – ${match.away}",
                sub = match.league + " · " + (if (match.live) "läuft (${match.status})" else time.format(Date(match.kickoff)) + " Uhr"),
            ) }; CloseX(onClick = onClose) }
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
                                        .then(if (focused) Modifier.focusGlow(RoundedCornerShape(14.dp), Tints.Green) else Modifier.background(Palette.PanelDark, RoundedCornerShape(14.dp)))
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
                // Handy/Tablet hat oben schon das ✕
                if (!Device.isTouch) TvButton("Schließen", modifier = Modifier.focusRequester(first), onClick = onClose)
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
                                        if (focused) Modifier.focusGlow(RoundedCornerShape(14.dp), Tints.Green)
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
                                qaName = "SPIEL_PLAN $i",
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
    val fit = rememberFit()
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
            .then(if (fit.upright) Modifier.fillMaxWidth().height(fit.h.dp - fit.videoH) else Modifier.fillMaxHeight().width(310.dp))
            .glideIn(fromRight = !fit.upright)
            .padding(10.dp)
            .floatPanel(Tints.Green)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = Palette.Text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            CloseX(onClick = onClose)
        }
        GlyphText(Device.hint("▲▼ Sender wechseln · Zurück schließt", "Sender antippen"), color = Palette.TextMuted, fontSize = 12.sp)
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
                                if (focused) Modifier.focusGlow(RoundedCornerShape(14.dp))
                                else if (playing) Modifier.background(Palette.Highlight.copy(alpha = 0.10f), RoundedCornerShape(14.dp))
                                else Modifier,
                            )
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        NumberTile(nc.number, focused, playing)
                        Text(nc.channel.name, color = if (focused) Palette.OnFocus else Palette.Text, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        if (playing) PlayingBars(focused)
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
    val fit = rememberFit()
    if (fit.upright) {
        Column(Modifier.fillMaxSize().padding(top = fit.videoH).padding(10.dp).floatPanel(Tints.Green).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("${match.home} – ${match.away}", color = Palette.Text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    app.current?.let { Text("${it.number}  ${it.channel.name}", color = Palette.TextMuted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }
                CloseX("Zurück", onClick = onBack)
            }
            GlyphText("Sender laut liveonsat – antippen", color = Palette.TextMuted, fontSize = 12.sp)
            androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                itemsIndexed(listed) { i, l ->
                    TvButton((if (app.losLearned.containsKey(l.lowercase())) "★ " else "") + l, selected = i == sel, onClick = { sel = i; leftFocus = i })
                }
            }
            Text("In deiner Liste", color = Palette.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            GlyphText("Tippen = zeigen · nochmal tippen = Vollbild + ★ merken", color = Palette.TextMuted, fontSize = 12.sp)
            if (candidates.isEmpty()) Text("„${name ?: ""}“ gibt es in deiner Liste nicht – oben einen anderen Sender wählen.", color = Palette.TextSoft, fontSize = 14.sp)
            LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                itemsIndexed(candidates, key = { i, nc -> "$i|" + nc.channel.key }) { _, nc ->
                    val playing = app.current?.channel?.key == nc.channel.key
                    Focusable(
                        modifier = Modifier.fillMaxWidth(), qaName = "TP ${nc.channel.name}",
                        onClick = { if (playing) { merke(nc); onFull(candidates) } else app.play(nc) },
                        onLongClick = { merke(nc); if (!playing) app.play(nc) },
                    ) { focused ->
                        Row(
                            Modifier.fillMaxWidth().height(50.dp).rowFocus(focused, playing, RoundedCornerShape(14.dp)).padding(horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            NumberTile(nc.number, focused, playing)
                            Text(nc.channel.name, color = Palette.Text, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            if (nc.channel.key == learnedKey) GlyphText("★", color = Palette.Highlight, fontSize = 14.sp)
                            else if (nc.channel.key in sharedKeys) GlyphText("✓", color = Palette.Highlight, fontSize = 14.sp)
                            if (playing) PlayingBars(focused)
                        }
                    }
                }
            }
        }
        return
    }
    Box(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxHeight().padding(start = 24.dp, top = 24.dp, bottom = 24.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            // Links: Sender laut liveonsat
            Column(
                Modifier.fillMaxHeight().width(leftW).floatPanel(Tints.Green, radius = 24.dp).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${match.home} – ${match.away}", color = Palette.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    CloseX("Zurück", onClick = onBack)
                }
                GlyphText(Device.hint("Sender laut liveonsat · ▶ oder OK = rechts", "Sender laut liveonsat – antippen"), color = Palette.TextMuted, fontSize = 12.sp)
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
                                    .then(if (focused) Modifier.focusGlow(RoundedCornerShape(14.dp)) else Modifier.background(if (i == sel) Palette.Accent.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.04f), RoundedCornerShape(14.dp)))
                                    .padding(horizontal = 12.dp, vertical = 9.dp),
                            )
                        }
                    }
                }
            }
            // Daneben: passende Sender aus der eigenen Liste
            Column(
                Modifier.fillMaxHeight().width(rightW).floatPanel(Tints.Green, radius = 24.dp).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Text("In deiner Liste", color = Palette.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                GlyphText(Device.hint("★ gemerkt · ✓ von anderen bestätigt · ◀ zurück", "★ gemerkt · ✓ von anderen bestätigt"), color = Palette.TextMuted, fontSize = 12.sp)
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
                                    .then(if (focused) Modifier.focusGlow(RoundedCornerShape(14.dp)) else Modifier.background(if (playing) Palette.Highlight.copy(alpha = 0.10f) else Color.White.copy(alpha = 0.04f), RoundedCornerShape(14.dp)))
                                    .padding(horizontal = 7.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                val fg = if (focused) Palette.OnFocus else Palette.Text
                                NumberTile(nc.number, focused, playing)
                                Text(nc.channel.name, color = fg, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                if (nc.channel.key == learnedKey) GlyphText("★", color = if (focused) fg else Palette.Highlight, fontSize = 13.sp)
                                else if (nc.channel.key in sharedKeys) GlyphText("✓", color = if (focused) fg else Palette.Highlight, fontSize = 13.sp)
                                if (playing) PlayingBars(focused)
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
                Modifier.padding(top = 10.dp).floatPanel(Tints.Green, radius = 16.dp).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(Device.hint("OK  = Sender in der Vorschau zeigen", "Tippen = Sender in der Vorschau zeigen"), color = Palette.TextSoft, fontSize = 13.sp)
                GlyphText(Device.hint("OK nochmal  = Vollbild + ★ merken", "nochmal tippen = Vollbild + ★ merken"), color = Palette.TextSoft, fontSize = 13.sp)
                GlyphText(Device.hint("OK lang  = nur ★ merken", "lange tippen = nur ★ merken"), color = Palette.Highlight, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                if (!Device.isTouch) GlyphText("◀ zurück zur linken Liste · ZURÜCK = Spiel", color = Palette.TextMuted, fontSize = 12.sp)
            }
        }
    }
}


/** Breite der kleinen Vorschau im TV-Plan: Fernseher 360 dp, schmalere Bildschirme anteilig */
internal fun footballPreviewWidth(screenWidthDp: Int): androidx.compose.ui.unit.Dp =
    if (screenWidthDp >= 940) 360.dp else (screenWidthDp * 0.34f).dp
