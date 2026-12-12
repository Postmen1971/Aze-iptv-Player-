package de.aze.iptv.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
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
internal fun LiveTickerLayer(app: AppController, showBar: Boolean, showGoal: Boolean, lift: Boolean, modifier: Modifier = Modifier) {
    val mode = app.tickerMode
    val goals = remember { mutableStateListOf<LiveTicker.Goal>() }
    val lifecycle = LocalLifecycleOwner.current.lifecycle

    // Abfragen: nur wenn eingeschaltet und die App sichtbar ist
    LaunchedEffect(mode) {
        if (mode == LiveTicker.OFF) { app.tickerMatches = emptyList(); goals.clear(); return@LaunchedEffect }
        var before: Map<String, String?>? = null
        while (true) {
            var wait = 60_000L
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                val list = withContext(Dispatchers.IO) { runCatching { Football.today() }.getOrNull() }
                if (list != null) {
                    val big = LiveTicker.big(list)
                    before?.let { b ->
                        LiveTicker.goals(b, big).forEach { g ->
                            goals.add(g)
                            qaLog("TICKER_TOR ${LiveTicker.line(g.match)}")
                        }
                    }
                    before = LiveTicker.snapshot(big)
                    app.tickerMatches = big
                    qaLog("TICKER_ABFRAGE ${LiveTicker.shown(big).size} live")
                    wait = if (app.tickerPollMs < 45_000L) app.tickerPollMs
                    else LiveTicker.nextPollMs(big, System.currentTimeMillis(), app.tickerPollMs)
                } else {
                    qaLog("TICKER_FEHLER")
                }
            } else {
                // im Hintergrund: Stand vergessen, sonst kämen beim Zurückkommen alte Tore als „neu“
                before = null
                wait = 5_000L
            }
            delay(wait)
        }
    }

    // Tor-Einblendung: eins nach dem anderen, je 10 s
    val goal = goals.firstOrNull()
    LaunchedEffect(goal) {
        if (goal != null) {
            delay(10_000)
            goals.remove(goal)
        }
    }

    Box(modifier) {
        val live = LiveTicker.shown(app.tickerMatches)
        // Leiste mit durchlaufenden Ergebnissen abgeschaltet (Aziz 12.12.: nur Tore)
        if (false && mode == LiveTicker.ON && showBar && live.isNotEmpty() && (goal == null || !showGoal)) {
            TickerBar(live, Modifier.align(Alignment.BottomStart).padding(start = 24.dp, bottom = 18.dp))
        }
        if (goal != null && showGoal) {
            GoalCard(goal, Modifier.align(Alignment.BottomStart).padding(start = 24.dp, bottom = if (lift) 150.dp else 18.dp))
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

@Composable
private fun GoalCard(g: LiveTicker.Goal, modifier: Modifier) {
    val m = g.match
    Row(
        modifier
            .softAppear(220)
            .widthIn(max = 620.dp)
            .glowCard(Tints.Green, focused = true, shape = RoundedCornerShape(16.dp))
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .qaPos("TICKER_TOR"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        IconDisc(LineIcon.FOOTBALL, Tints.Green, 40.dp)
        Column {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("TOR!", color = Tints.Green, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                Text(m.league + if (m.status.isNotEmpty()) " · " + (if (m.status.all { it.isDigit() }) "${m.status}'" else m.status) else "",
                    color = Palette.TextMuted, fontSize = 13.sp, maxLines = 1)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(m.home, color = Palette.Text, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    fontWeight = if (g.home == true) FontWeight.SemiBold else FontWeight.Normal)
                Text(m.score ?: "", color = Tints.Green, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                Text(m.away, color = Palette.Text, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    fontWeight = if (g.home == false) FontWeight.SemiBold else FontWeight.Normal)
            }
        }
    }
}
