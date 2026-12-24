package de.aze.iptv.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import de.aze.iptv.AppController
import de.aze.iptv.data.Football
import de.aze.iptv.data.LiveTicker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Liveticker im Live-TV (Aziz 12.12.): unten links eine dezente Leiste mit den laufenden Spielen der großen Ligen
 * (wechselt alle 6 s), bei einem Tor 10 s eine Einblendung darüber. Nur Zeichnen + eine kleine Abfrage alle 45 s,
 * solange ein Spiel läuft – nichts am Abspielen.
 * @param showBar Leiste darf gerade stehen (keine Senderliste, kein Schnellmenü, keine Infoleiste …)
 * @param showGoal Tor-Einblendung darf gerade stehen
 * @param lift Infoleiste steht unten → Tor-Einblendung höher setzen
 */
@Composable
internal fun LiveTickerLayer(app: AppController, showBar: Boolean, showGoal: Boolean, lift: Boolean, modifier: Modifier = Modifier, onOpen: (de.aze.iptv.data.TodayMatch) -> Unit = {}) {
    // eigener Schalter (Aziz 14.12.): unabhängig von „Fußball heute“
    val mode = app.tickerMode
    val goals = remember { mutableStateListOf<LiveTicker.Notice>() }
    /** Torschützen je Spiel (für „welches Tor wurde aberkannt?“) und die Zeile dazu */
    val scorers = remember { HashMap<String, List<de.aze.iptv.data.MatchEvent>>() }
    val detail = remember { androidx.compose.runtime.mutableStateMapOf<LiveTicker.Notice, String>() }
    val lifecycle = LocalLifecycleOwner.current.lifecycle

    // Abfragen: nur wenn eingeschaltet und die App sichtbar ist
    LaunchedEffect(mode) {
        if (mode == LiveTicker.OFF) { app.tickerMatches = emptyList(); goals.clear(); return@LaunchedEffect }
        val tracker = LiveTicker.Tracker()
        fun show(n: LiveTicker.Notice) {
            when (n.kind) {
                LiveTicker.Kind.GOAL -> { goals.add(n); qaLog("TICKER_TOR ${LiveTicker.line(n.match)}") }
                LiveTicker.Kind.REVOKED -> {
                    // steht die Tor-Meldung noch (an), ist sie jetzt falsch → weg damit
                    goals.removeAll { it.kind == LiveTicker.Kind.GOAL && it.match.id == n.match.id }
                    goals.add(n)
                    qaLog("TICKER_ABERKANNT ${LiveTicker.line(n.match)} vorher ${n.was} (${detail[n] ?: "?"})")
                }
                else -> if (app.tickerBreaks) {
                    goals.add(n)
                    n.matches.forEach { qaLog("TICKER_${if (n.kind == LiveTicker.Kind.HALF) "HALBZEIT" else "ENDE"} ${LiveTicker.line(it)}") }
                }
            }
        }
        while (true) {
            var wait = 60_000L
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                val list = withContext(Dispatchers.IO) { runCatching { Football.today() }.getOrNull() }
                if (list != null) {
                    val leagues = app.tickerLeagues
                    val big = LiveTicker.big(list, leagues)
                    for (n in tracker.update(big)) {
                        if (n.kind == LiveTicker.Kind.REVOKED) {
                            // Schütze gleich nachsehen (nicht erst nach der Verzögerung – dann kennt die Quelle ihn nicht mehr)
                            val old = scorers[n.match.id].orEmpty()
                            val new = withContext(Dispatchers.IO) { runCatching { Football.incidents(n.match.id) }.getOrNull() }
                            if (new != null) {
                                LiveTicker.revoked(old, new, n.home)?.let { detail[n] = "${it.name}, ${it.minute}'" }
                                scorers[n.match.id] = new
                            }
                        }
                        // Verzögerung je Liga (Aziz 24.12.): erst zeigen, wenn das Tor auch im Bild gefallen ist
                        for ((sec, part) in LiveTicker.delayed(n, app.tickerDelays)) {
                            if (sec == 0) show(part) else {
                                qaLog("TICKER_WARTET $sec s ${LiveTicker.line(part.match)}")
                                launch {
                                    delay(sec * 1_000L)
                                    // inzwischen im Hintergrund: überholt
                                    if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) show(part) else detail.remove(part)
                                }
                            }
                        }
                    }
                    // Torschützen merken, solange die Zahl der bekannten Tore nicht zum Stand passt (höchstens 3 kleine Abfragen je Runde)
                    big.filter { m ->
                        val sc = LiveTicker.parse(m.score)
                        m.live && sc != null && sc.first + sc.second > (scorers[m.id]?.count { it.isGoal } ?: 0)
                    }.take(3).forEach { m ->
                        withContext(Dispatchers.IO) { runCatching { Football.incidents(m.id) }.getOrNull() }?.let { scorers[m.id] = it }
                    }
                    app.tickerMatches = big
                    qaLog("TICKER_ABFRAGE ${LiveTicker.shown(big, leagues).size} live")
                    wait = if (app.tickerPollMs < 45_000L) app.tickerPollMs
                    else LiveTicker.nextPollMs(big, System.currentTimeMillis(), app.tickerPollMs, leagues)
                } else {
                    qaLog("TICKER_FEHLER")
                }
            } else {
                // im Hintergrund: Stand vergessen, sonst kämen beim Zurückkommen alte Tore als „neu“
                tracker.reset()
                wait = 5_000L
            }
            delay(wait)
        }
    }

    // Einblendungen: eine nach der anderen
    val goal = goals.firstOrNull()
    LaunchedEffect(goal) {
        if (goal != null) {
            delay(LiveTicker.showMs(goal))
            goals.remove(goal); detail.remove(goal)
        }
    }

    // Aziz 13.12.: solange die Tor-Einblendung steht, öffnet OK das Spiel-Fenster
    val shownMatch = if (goal != null && showGoal && goal.matches.size == 1) goal.match else null
    androidx.compose.runtime.SideEffect { if (app.tickerGoalShown !== shownMatch) app.tickerGoalShown = shownMatch }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { app.tickerGoalShown = null } }

    Box(modifier) {
        val live = LiveTicker.shown(app.tickerMatches, app.tickerLeagues)
        // Leiste mit durchlaufenden Ergebnissen abgeschaltet (Aziz 12.12.: nur Tore)
        if (false && mode == LiveTicker.ON && showBar && live.isNotEmpty() && (goal == null || !showGoal)) {
            TickerBar(live, Modifier.align(Alignment.BottomStart).padding(start = 24.dp, bottom = 18.dp))
        }
        if (goal != null && showGoal) {
            GoalCard(goal, detail[goal], Modifier.align(Alignment.BottomStart).padding(start = 24.dp, bottom = if (lift) 150.dp else 18.dp)
                // Tablet/Handy: Antippen öffnet das Spiel-Fenster
                .then(if (Device.isTouch && goal.matches.size == 1) Modifier.clickable { onOpen(goal.match) } else Modifier))
        }
    }
}

@Composable
private fun TickerBar(live: List<de.aze.iptv.data.TodayMatch>, modifier: Modifier) {
    var idx by remember { mutableIntStateOf(0) }
    LaunchedEffect(live.size) {
        while (true) {
            delay(6_000)
            idx++
        }
    }
    val m = live[idx % live.size]
    Row(
        modifier
            .widthIn(max = 560.dp)
            .background(Palette.PanelDark.copy(alpha = 0.62f), RoundedCornerShape(10.dp))
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .qaPos("TICKER_LEISTE"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(Modifier.size(6.dp).background(Palette.Live, CircleShape))
        AnimatedContent(m, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "ticker") { t ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(t.league, color = Palette.TextMuted, fontSize = 12.sp, maxLines = 1)
                Text(LiveTicker.line(t), color = Palette.Text.copy(alpha = 0.92f), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (live.size > 1) Text("${idx % live.size + 1}/${live.size}", color = Palette.TextMuted, fontSize = 11.sp)
    }
}

/** Einblendung unten links: Tor, aberkanntes Tor (welche Mannschaft, wer), Halbzeit- und Endstände */
@Composable
private fun GoalCard(g: LiveTicker.Notice, detail: String?, modifier: Modifier) {
    val m = g.match
    val revoked = g.kind == LiveTicker.Kind.REVOKED
    val tint = when (g.kind) { LiveTicker.Kind.GOAL -> Tints.Green; LiveTicker.Kind.REVOKED -> Tints.Orange; else -> Tints.Sky }
    Row(
        modifier
            .softAppear(220)
            .widthIn(max = 620.dp)
            .glowCard(tint, focused = true, shape = RoundedCornerShape(16.dp))
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .qaPos(if (g.kind == LiveTicker.Kind.GOAL) "TICKER_TOR" else "TICKER_KARTE ${g.kind}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        IconDisc(if (revoked) LineIcon.CLOSE else LineIcon.FOOTBALL, tint, 40.dp)
        Column {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    when (g.kind) {
                        LiveTicker.Kind.GOAL -> "TOR!"
                        LiveTicker.Kind.REVOKED -> "TOR ABERKANNT"
                        LiveTicker.Kind.HALF -> "HALBZEIT"
                        LiveTicker.Kind.END -> "ENDSTAND"
                    },
                    color = tint, fontSize = 18.sp, fontWeight = FontWeight.SemiBold,
                )
                // bei Halbzeit/Ende steht der Spielstand-Status schon in der Überschrift
                val st = if (g.kind == LiveTicker.Kind.HALF || g.kind == LiveTicker.Kind.END) "" else m.status
                if (g.matches.map { it.league }.distinct().size == 1) Text(
                    m.league + if (st.isNotEmpty()) " · " + (if (st.all { it.isDigit() }) "$st'" else st) else "",
                    color = Palette.TextMuted, fontSize = 13.sp, maxLines = 1,
                )
            }
            for (x in g.matches.take(6)) ScoreLine(x, tint, g.home.takeIf { g.matches.size == 1 }, revoked)
            if (g.matches.size > 6) Text("und ${g.matches.size - 6} weitere", color = Palette.TextMuted, fontSize = 12.sp)
            if (revoked) {
                val team = when (g.home) { true -> m.home; false -> m.away; null -> null }
                Text(if (team != null) "Das Tor von $team zählt nicht" else "Ein Tor zählt nicht", color = Palette.Text, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(listOfNotNull(detail, "vorher ${g.was}").joinToString(" · "), color = Palette.TextSoft, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (g.matches.size == 1) Text(Device.hint("OK = Spiel-Details", "Antippen = Spiel-Details"), color = Palette.TextMuted, fontSize = 12.sp, maxLines = 1)
        }
    }
}

@Composable
private fun ScoreLine(m: de.aze.iptv.data.TodayMatch, tint: androidx.compose.ui.graphics.Color, home: Boolean?, revoked: Boolean) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(m.home, color = Palette.Text, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            fontWeight = if (home == true && !revoked) FontWeight.SemiBold else FontWeight.Normal)
        Text(m.score ?: "-:-", color = tint, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        Text(m.away, color = Palette.Text, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            fontWeight = if (home == false && !revoked) FontWeight.SemiBold else FontWeight.Normal)
    }
}

/** Fußball sichtbar? (Einstellungen; gesetzt von AppController) – für Menüs ohne AppController */
internal object FootballUi {
    /** „Fußball heute“ (Spiele) */
    var shown by androidx.compose.runtime.mutableStateOf(true)
    /** SkorText */
    var skor by androidx.compose.runtime.mutableStateOf(true)
}

/**
 * Spiel-Fenster (Aziz 13.12.): OK auf die Tor-Einblendung → Stand, laufende Minute und – nach Minuten geordnet – wer
 * die Tore geschossen und wer Rot gesehen hat, jeweils auf der Seite der betroffenen Mannschaft. Aktualisiert sich
 * alle 45 s, solange es offen ist. Nur Anzeige.
 */
@Composable
internal fun MatchDetailDialog(app: AppController, start: de.aze.iptv.data.TodayMatch, onClose: () -> Unit) {
    var events by remember { mutableStateOf<List<de.aze.iptv.data.MatchEvent>?>(null) }
    var failed by remember { mutableStateOf(false) }
    val m = app.tickerMatches.firstOrNull { it.id == start.id } ?: start
    LaunchedEffect(start.id) {
        qaLog("TICKER_DETAILS auf ${start.home} ${start.away}")
        while (true) {
            val r = withContext(Dispatchers.IO) { runCatching { Football.incidents(start.id) } }
            r.onSuccess { events = it; failed = false; qaLog("TICKER_DETAILS ${it.count { e -> e.isGoal }} Tore ${it.size - it.count { e -> e.isGoal }} Rot") }
                .onFailure { failed = true; qaLog("TICKER_DETAILS_FEHLER ${it.javaClass.simpleName}") }
            delay(maxOf(app.tickerPollMs, 4_000L))
        }
    }
    val first = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(Unit) { androidx.compose.runtime.withFrameNanos { }; runCatching { first.requestFocus() } }
    GlowDialog(tint = Tints.Green, onDismiss = { qaLog("TICKER_DETAILS zu"); onClose() }, minWidth = 420.dp, maxWidth = 620.dp, spacing = 10.dp) {
        val st = when {
            m.status.isEmpty() -> "noch nicht begonnen"
            m.status.all { it.isDigit() } -> "${m.status}. Minute"
            m.status.endsWith("'") -> "${m.status.dropLast(1)}. Minute"
            m.status == "HZ" -> "Halbzeit"
            m.status == "Ende" -> "Spielende"
            else -> m.status
        }
        WindowHeader(LineIcon.FOOTBALL, Tints.Green, m.league, sub = st)
        // Stand groß, Heim links, Gast rechts
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(m.home, color = Palette.Text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 2,
                overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.End, modifier = Modifier.weight(1f))
            Text(m.score ?: "-:-", color = Tints.Green, fontSize = 28.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.qaPos("TICKER_STAND ${m.score}"))
            Text(m.away, color = Palette.Text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 2,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        }
        val ev = events
        when {
            ev == null && !failed -> LoadingHint("Lade Spielverlauf …")
            ev == null -> Text("Spielverlauf gerade nicht abrufbar.", color = Palette.TextMuted, fontSize = 14.sp)
            ev.isEmpty() -> Text("Noch keine Tore oder Platzverweise.", color = Palette.TextMuted, fontSize = 14.sp)
            else -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                // eine Zeile je Ereignis, nach Minute; Heim-Ereignisse links, Gast-Ereignisse rechts
                ev.forEach { e -> EventRow(e) }
            }
        }
        WindowAction("Schließen", LineIcon.CLOSE, Tints.Grey, Modifier.focusRequester(first), qaName = "A Schließen", onClick = { qaLog("TICKER_DETAILS zu"); onClose() })
    }
}

@Composable
private fun EventRow(e: de.aze.iptv.data.MatchEvent) {
    val what = when (e.type) {
        de.aze.iptv.data.MatchEvent.PENALTY -> " (Elfmeter)"
        de.aze.iptv.data.MatchEvent.OWN_GOAL -> " (Eigentor)"
        de.aze.iptv.data.MatchEvent.YELLOW_RED -> " (Gelb-Rot)"
        else -> ""
    }
    val mark: @Composable () -> Unit = {
        if (e.isGoal) Text("⚽", fontSize = 15.sp)
        else Box(Modifier.size(width = 11.dp, height = 15.dp).background(androidx.compose.ui.graphics.Color(0xFFE53935), RoundedCornerShape(2.dp)))
    }
    val text: @Composable (androidx.compose.ui.text.style.TextAlign) -> Unit = { align ->
        Text(e.name + what, color = Palette.Text, fontSize = 15.sp, lineHeight = 17.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = align)
    }
    Row(Modifier.fillMaxWidth().qaPos("EREIGNIS ${e.minute} ${if (e.home) "H" else "G"} ${if (e.isGoal) "TOR" else "ROT"} ${e.name}"),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), verticalAlignment = Alignment.CenterVertically) {
            if (e.home) { Box(Modifier.weight(1f, fill = false)) { text(androidx.compose.ui.text.style.TextAlign.End) }; mark() }
        }
        Text("${e.minute}'", color = Palette.TextSoft, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.width(52.dp))
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (!e.home) { mark(); Box(Modifier.weight(1f, fill = false)) { text(androidx.compose.ui.text.style.TextAlign.Start) } }
        }
    }
}
