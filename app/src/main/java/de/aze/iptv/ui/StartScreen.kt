package de.aze.iptv.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import de.aze.iptv.AppController

/** Farbe je Bereich – ruhig, nur als Schimmer im Verlauf und im Symbol-Kreis */
private val LiveTint = Color(0xFFE5484D)
// Gold steht nur für Bewertungen (Farbrollen in Design.kt) – Filme deshalb in ruhigem Blau
private val FilmTint = Color(0xFF5AA9E6)
private val SeriesTint = Color(0xFF8E7CF8)

/**
 * Startauswahl (Aziz 02.12., Einstellungen → Startbildschirm → „Erst die Auswahl“): Live-TV, Filme oder Serien.
 * Hier läuft noch kein Sender – Live-TV startet erst, wenn man es wählt. Quer: drei große Karten nebeneinander,
 * hochkant (Handy/Tablet): untereinander. Zurück = App beenden (das ist die Startseite).
 *
 * Gestaltung (Aziz 02.12.: „bitte eine schöne Optik“): Grund mit weichem Leuchten und großem, blassem Orbit-Logo,
 * Begrüßung nach Tageszeit, Karten mit eigenem Farbschimmer, Live-Karte mit LIVE-Marke und laufender Sendung,
 * Film-/Serien-Karte mit den Covern der zuletzt gesehenen Titel (aus dem Verlauf – nie Erwachsenen-Inhalte).
 */
@Composable
fun StartChooser(
    app: AppController,
    onLive: () -> Unit,
    onVod: (series: Boolean) -> Unit,
    onSettings: () -> Unit,
    onQuit: () -> Unit,
) {
    BackHandler(onBack = onQuit)
    val first = remember { FocusRequester() }
    val rescueTick = FocusRescue.tick
    LaunchedEffect(rescueTick) { if (rescueTick > 0) runCatching { first.requestFocus() } }
    LaunchedEffect(Unit) {
        qaLog("START_AUSWAHL zeigt")
        withFrameNanos { }
        runCatching { first.requestFocus() }
    }
    // zuletzt gesehener Sender (nie ein Erwachsenen-Sender: dann wählt die App beim Start gar keinen, siehe waitForChoice)
    val cur = app.current
    val lastName = cur?.channel?.name
    val epg = app.epg
    val nowShow = remember(cur, epg) { cur?.let { runCatching { epg.now(it.channel) }.getOrNull() } }
    // Cover der zuletzt gesehenen Filme bzw. Serien – nur aus dem Verlauf (dort kommen Erwachsenen-Inhalte nie hinein)
    val history = app.vodHistory
    val filmPosters = remember(history) { history.filter { !it.series }.mapNotNull { it.poster }.distinct().take(3) }
    val seriesPosters = remember(history) { history.filter { it.series }.mapNotNull { it.poster }.distinct().take(3) }
    val greeting = remember {
        when (java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)) {
            in 5..10 -> "Guten Morgen"
            in 11..17 -> "Guten Tag"
            in 18..22 -> "Guten Abend"
            else -> "Gute Nacht"
        }
    }
    val today = remember(I18n.tick) { java.text.SimpleDateFormat(if (I18n.lang == I18n.DE) "EEEE, d. MMMM" else "EEEE, d MMMM", I18n.locale).format(java.util.Date()) }
    // Handy hochkant: kurzes Datum – sonst brach „Aze-IPTV“ in zwei Zeilen um (Durchsicht 16.12.)
    val todayShort = remember(I18n.tick) { java.text.SimpleDateFormat(if (I18n.lang == I18n.DE) "EE, d. MMM" else "EE, d MMM", I18n.locale).format(java.util.Date()) }

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(Palette.Ground)
            .background(Palette.ScreenBrush),
    ) {
        val portrait = maxHeight > maxWidth
        // außerhalb der Column ablesen (darin ist BoxWithConstraints nicht mehr der Empfänger)
        val boxHeight = maxHeight
        val glowRadius = with(LocalDensity.current) { (maxWidth * 0.75f).toPx() }
        // weiches Leuchten oben links im Akzentton und großes, blasses Logo unten rechts
        Box(
            Modifier.fillMaxSize().background(
                Brush.radialGradient(listOf(Palette.Accent.copy(alpha = 0.16f), Color.Transparent), center = Offset(0f, 0f), radius = glowRadius),
            ),
        )
        AzeLogo(
            if (portrait) 300.dp else 420.dp,
            ring = Palette.Text.copy(alpha = 0.045f), orbit = Palette.Highlight.copy(alpha = 0.06f),
            modifier = Modifier.align(Alignment.BottomEnd).offset(x = 90.dp, y = 90.dp),
        )
        val side = if (portrait) 20.dp else 48.dp
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = side, vertical = if (portrait) 26.dp else 28.dp),
            verticalArrangement = Arrangement.spacedBy(if (portrait) 14.dp else 18.dp),
        ) {
            // Kopf: Logo und Name links, große Uhr rechts
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                AzeLogo(42.dp)
                Column(Modifier.weight(1f)) {
                    Text("Aze-IPTV", color = Palette.Text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
                    Text("Startseite", color = Palette.TextMuted, fontSize = 13.sp, maxLines = 1, softWrap = false)
                }
                Column(horizontalAlignment = Alignment.End) {
                    AzeClock(if (portrait) 22.sp else 30.sp, withDate = false)
                    Text(if (portrait) todayShort else today, color = Palette.TextMuted, fontSize = 13.sp, maxLines = 1, softWrap = false)
                }
            }
            Column(Modifier.padding(top = if (portrait) 6.dp else 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(greeting, color = Palette.TextSoft, fontSize = if (portrait) 16.sp else 18.sp)
                Text(
                    "Was möchtest du schauen?", color = Palette.Text, fontSize = if (portrait) 26.sp else 32.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            val cards = listOf(
                StartCardInfo(
                    "Live-TV", lastName?.let { "Weiter mit $it" } ?: "Sender und Gruppen", LineIcon.TV, LiveTint, live = true,
                    extra = nowShow?.title, progress = nowShow?.progress(System.currentTimeMillis()),
                ),
                StartCardInfo(
                    "Filme", if (filmPosters.isEmpty()) "Kategorien, Suche, Weiterschauen" else "Zuletzt gesehen und mehr",
                    LineIcon.MOVIE, FilmTint, posters = filmPosters,
                ),
                StartCardInfo(
                    "Serien", if (seriesPosters.isEmpty()) "Staffeln und Folgen" else "Zuletzt gesehen und mehr",
                    LineIcon.SERIES, SeriesTint, posters = seriesPosters, series = true,
                ),
            )
            val actions = listOf(onLive, { onVod(false) }, { onVod(true) })
            if (portrait) {
                // Höhe je Karte aus dem Platz unter der Überschrift (Handy ~850 dp hoch)
                val h = ((boxHeight - 300.dp) / 3).coerceIn(112.dp, 170.dp)
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    cards.forEachIndexed { i, c ->
                        StartCard(
                            c, wide = true,
                            modifier = Modifier.fillMaxWidth().height(h).then(if (i == 0) Modifier.focusRequester(first) else Modifier),
                            onClick = { qaLog("START_AUSWAHL ${c.title}"); actions[i]() },
                        )
                    }
                }
            } else {
                // Höhe der Karten aus der Bildschirmhöhe (Fernseher ~516 dp, Handy quer ~370 dp)
                val h = (boxHeight * 0.46f).coerceIn(170.dp, 290.dp)
                Row(horizontalArrangement = Arrangement.spacedBy(22.dp), modifier = Modifier.padding(top = 6.dp)) {
                    cards.forEachIndexed { i, c ->
                        StartCard(
                            c, wide = false,
                            modifier = Modifier.weight(1f).height(h).then(if (i == 0) Modifier.focusRequester(first) else Modifier),
                            onClick = { qaLog("START_AUSWAHL ${c.title}"); actions[i]() },
                        )
                    }
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.padding(top = 4.dp),
            ) {
                TvButton("Einstellungen", icon = LineIcon.SETTINGS, onClick = onSettings)
                if (!portrait) {
                    Text(
                        "Startbildschirm ändern: Einstellungen → Start",
                        color = Palette.TextMuted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (portrait) Text("Startbildschirm ändern: Einstellungen → Start", color = Palette.TextMuted, fontSize = 13.sp)
        }
    }
}

private class StartCardInfo(
    val title: String,
    val sub: String,
    val icon: LineIcon,
    val tint: Color,
    val live: Boolean = false,
    /** Live: laufende Sendung (EPG) */
    val extra: String? = null,
    val progress: Float? = null,
    /** Filme/Serien: Cover der zuletzt gesehenen */
    val posters: List<String> = emptyList(),
    val series: Boolean = false,
)

@Composable
private fun StartCard(c: StartCardInfo, wide: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Focusable(modifier = modifier, onClick = onClick, qaName = "START ${c.title}") { focused ->
        val scale by animateFloatAsState(if (focused) 1.045f else 1f, tween(160), label = "karte")
        val shape = RoundedCornerShape(if (wide) 22.dp else 26.dp)
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { scaleX = scale; scaleY = scale }
                .shadow(if (focused) 22.dp else 6.dp, shape, ambientColor = c.tint, spotColor = c.tint)
                .clip(shape)
                .background(Palette.Panel)
                // Farbschimmer der Karte: oben links kräftiger, nach unten rechts ins Grau
                .background(
                    Brush.linearGradient(
                        listOf(c.tint.copy(alpha = if (focused) 0.42f else 0.24f), c.tint.copy(alpha = 0.04f), Color.Transparent),
                        start = Offset(0f, 0f), end = Offset(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY),
                    ),
                )
                .border(
                    if (focused) 2.dp else 1.dp,
                    if (focused) Color.White.copy(alpha = 0.9f) else Palette.Text.copy(alpha = 0.08f),
                    shape,
                ),
        ) {
            if (c.posters.isNotEmpty()) {
                PosterFan(
                    c.posters, c.series, small = wide,
                    modifier = Modifier
                        .align(if (wide) Alignment.CenterEnd else Alignment.TopEnd)
                        .padding(end = if (wide) 18.dp else 16.dp, top = if (wide) 0.dp else 18.dp),
                )
            }
            if (wide) {
                Row(
                    Modifier.fillMaxSize().padding(horizontal = 18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    IconDisc(c, 52.dp)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(c.title, color = Palette.Text, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
                            if (c.live) LiveBadge()
                        }
                        Text(c.sub, color = Palette.TextSoft, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        c.extra?.let { Text("Jetzt: $it", color = Palette.EpgText, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    }
                    // Platz für die Cover rechts
                    if (c.posters.isNotEmpty()) Spacer(Modifier.width(if (c.posters.size > 1) 96.dp else 56.dp))
                }
            } else {
                Column(Modifier.fillMaxSize().padding(22.dp), verticalArrangement = Arrangement.SpaceBetween) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        IconDisc(c, 58.dp)
                        if (c.live) LiveBadge()
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(c.title, color = Palette.Text, fontSize = 28.sp, fontWeight = FontWeight.SemiBold)
                        Text(c.sub, color = Palette.TextSoft, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        c.extra?.let {
                            Text("Jetzt: $it", color = Palette.EpgText, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        c.progress?.let { p ->
                            Box(
                                Modifier.padding(top = 4.dp).fillMaxWidth().height(3.dp)
                                    .clip(RoundedCornerShape(2.dp)).background(Palette.Text.copy(alpha = 0.12f)),
                            ) {
                                Box(Modifier.fillMaxWidth(p.coerceIn(0f, 1f)).height(3.dp).background(Palette.EpgText.copy(alpha = 0.85f)))
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Symbol im getönten Kreis */
@Composable
private fun IconDisc(c: StartCardInfo, size: Dp) {
    Box(
        Modifier.size(size).clip(CircleShape).background(c.tint.copy(alpha = 0.20f)).border(1.dp, c.tint.copy(alpha = 0.45f), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        LineIconView(c.icon, color = Color.White.copy(alpha = 0.92f), size = size * 0.5f, weight = 1.8f)
    }
}

@Composable
private fun LiveBadge() {
    Row(
        Modifier.clip(RoundedCornerShape(6.dp)).background(Palette.Live).padding(horizontal = 7.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(Modifier.size(6.dp).clip(CircleShape).background(Color.White))
        Text("LIVE", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
    }
}

/** Bis zu drei Cover leicht gefächert (vorne das zuletzt gesehene) */
@Composable
private fun PosterFan(posters: List<String>, series: Boolean, small: Boolean, modifier: Modifier) {
    val ctx = LocalContext.current
    val w = if (small) 52.dp else 74.dp
    val h = w * 1.5f
    val step = if (small) 22.dp else 30.dp
    Box(modifier.width(w + step * (posters.size - 1) + 8.dp).height(h + 12.dp)) {
        // hinten das älteste, vorne (zuletzt gezeichnet, ganz rechts) das neueste
        posters.indices.reversed().forEach { n ->
            val angle = when (posters.size) { 1 -> 0f; 2 -> if (n == 0) 4f else -6f; else -> (n - 1) * -7f }
            AsyncImage(
                model = posterRequest(ctx, posters[n], null, series),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .offset(x = step * (posters.size - 1 - n), y = if (n == 0) 8.dp else 2.dp)
                    .size(w, h)
                    .graphicsLayer { rotationZ = angle }
                    .shadow(8.dp, RoundedCornerShape(8.dp))
                    .clip(RoundedCornerShape(8.dp))
                    .background(Palette.Raised),
            )
        }
    }
}
