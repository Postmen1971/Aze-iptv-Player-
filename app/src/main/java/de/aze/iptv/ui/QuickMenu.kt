package de.aze.iptv.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/**
 * Farbe je Eintrag – wie die Karten der Startauswahl (Aziz 08.12.: „wenn der Look durchgehend gleich ist und gut,
 * auch im Schnellmenü“). Nur Zeichnen, nichts wird geladen.
 */
private fun quickTint(icon: LineIcon): Color = when (icon) {
    LineIcon.SOUND, LineIcon.LIPSYNC, LineIcon.CONVERT -> Tints.Sky
    LineIcon.ASPECT, LineIcon.PICTURE -> Tints.Rose
    LineIcon.EPG, LineIcon.GUIDE, LineIcon.CALENDAR -> Tints.Orange
    LineIcon.FOOTBALL, LineIcon.SKORTEXT -> Tints.Green
    LineIcon.MULTIVIEW -> Tints.Blue
    LineIcon.MOVIE -> Tints.Film
    LineIcon.SERIES -> Tints.Series
    LineIcon.SEARCH -> Tints.Sky
    LineIcon.STAR -> Tints.Series
    LineIcon.ENGINE, LineIcon.BUFFER, LineIcon.INFOBAR -> Tints.Teal
    else -> Tints.Grey
}

/** Wohin ein Eintrag im Schnellmenü gehört */
enum class QuickGroup {
    /** gilt für den laufenden Sender (Ton, Bild, Programm) */
    CHANNEL,
    /** Ansehen (Fußball, Spiele, Multi-View) */
    WATCH,
    /** selten gebraucht – steht unter „Mehr …“ */
    MORE,
    /** Wechseln zu Sender suchen, Filme, Serien, Einstellungen */
    NAV,
}

/** Ein Eintrag im Schnellmenü: Titel, aktueller Wert, Symbol, Gruppe und was OK macht (nächster Wert). */
class QuickItem(
    val title: String,
    val value: String,
    val icon: LineIcon = LineIcon.SLIDERS,
    val group: QuickGroup = QuickGroup.CHANNEL,
    val onNext: () -> Unit,
)

/**
 * Schnellmenü (OK lang beim Fernsehen), neu gestaltet nach Aziz' Wahl vom 30.11.:
 * [style] 0 = Leiste unten mit großen Kacheln (Symbol, Name, Wert), 1 = Seitenleiste rechts als Liste.
 * Selten Gebrauchtes steht unter „Mehr …“. Schließt sich nach 6 Sekunden ohne Eingabe (Tablet 12 s).
 */
@Composable
fun QuickMenu(items: List<QuickItem>, style: Int, subtitle: String?, onClose: () -> Unit) {
    var moreOpen by remember { mutableStateOf(false) }
    // Zurück klappt erst „Mehr …“ zu, dann schließt es das Menü
    val back: () -> Unit = {
        qaLog(if (moreOpen) "QM_ZURUECK mehr" else "QM_ZURUECK")
        if (moreOpen) moreOpen = false else onClose()
    }
    BackHandler(onBack = back)
    var touched by remember { mutableIntStateOf(0) }
    val touchDevice = Device.isTouch
    LaunchedEffect(touched) {
        // Tablet: länger offen (Lesen und Tippen dauert länger als mit der Fernbedienung)
        delay(if (touchDevice) 12_000 else 6_000)
        onClose()
    }
    val main = items.filter { it.group == QuickGroup.CHANNEL || it.group == QuickGroup.WATCH }
    val more = items.filter { it.group == QuickGroup.MORE }
    val nav = items.filter { it.group == QuickGroup.NAV }
    val first = remember { FocusRequester() }
    val moreFirst = remember { FocusRequester() }
    val moreEntry = remember { FocusRequester() }
    var wasOpen by remember { mutableStateOf(false) }
    LaunchedEffect(moreOpen) {
        withFrameNanos { }
        runCatching {
            when {
                moreOpen -> moreFirst.requestFocus()
                wasOpen -> moreEntry.requestFocus()
                else -> first.requestFocus()
            }
        }
        wasOpen = moreOpen
        qaLog(if (moreOpen) "QM_MEHR auf" else "QM_MEHR zu")
    }
    val ctx = QuickCtx(
        main = main, more = more, nav = nav, subtitle = subtitle, moreOpen = moreOpen,
        toggleMore = { moreOpen = !moreOpen; touched++ }, touched = { touched++ },
        first = first, moreFirst = moreFirst, moreEntry = moreEntry,
    )
    Box(
        modifier = Modifier.fillMaxSize()
            .softAppear()
            // Zurück hier selbst auswerten: sonst nahm Compose den ersten Druck nur zum „Verlassen“ der Markierung
            // und das Menü blieb offen (Emulator-Test 30.11.). Jede Taste hält das Menü außerdem offen.
            .onPreviewKeyEvent { e ->
                touched++
                if (e.key == Key.Back) {
                    if (e.type == KeyEventType.KeyUp) back()
                    true
                } else false
            }
            // jede Berührung hält das Menü offen
            .pointerInput(Unit) { awaitPointerEventScope { while (true) { awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial); touched++ } } }
            // Tippen daneben (aufs Bild) schließt das Menü
            .pointerInput(Unit) { detectTapGestures(onTap = { onClose() }) },
    ) {
        if (style == 1) QuickSide(ctx) else QuickBar(ctx)
    }
}

private class QuickCtx(
    val main: List<QuickItem>,
    val more: List<QuickItem>,
    val nav: List<QuickItem>,
    val subtitle: String?,
    val moreOpen: Boolean,
    val toggleMore: () -> Unit,
    val touched: () -> Unit,
    val first: FocusRequester,
    val moreFirst: FocusRequester,
    val moreEntry: FocusRequester,
)

/** Element links und rechts um [x] breiter als der Platz (in den Rand der Spalte hinein), Lage des Inhalts bleibt */
private fun Modifier.bleed(x: Dp): Modifier = layout { m, cs ->
    val px = x.roundToPx()
    val wide = if (cs.hasBoundedWidth) cs.copy(maxWidth = cs.maxWidth + 2 * px) else cs
    val p = m.measure(wide)
    layout((p.width - 2 * px).coerceAtLeast(0), p.height) { p.place(-px, 0) }
}

/** Tippen auf die Fläche selbst (nicht auf einen Knopf) soll das Menü nicht schließen */
private fun Modifier.keepTaps(): Modifier = this.pointerInput(Unit) { detectTapGestures { } }

// ------------------------------------------------------------------ A: Leiste unten

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BoxScope.QuickBar(c: QuickCtx) {
    val touch = Device.isTouch
    Column(
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .fillMaxWidth()
            // nach oben auslaufendes Dunkel, damit Schrift auf jedem Bild lesbar ist
            .background(Brush.verticalGradient(listOf(Color.Transparent, Palette.PanelDark.copy(alpha = 0.86f), Palette.PanelDark.copy(alpha = 0.95f))))
            .padding(start = 20.dp, end = 20.dp, top = 48.dp, bottom = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (c.moreOpen && c.more.isNotEmpty()) MorePanel(c)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Schnellmenü", color = Palette.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            if (c.subtitle != null) Text(c.subtitle, color = Palette.TextSoft, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            Box(Modifier.weight(1f))
            // Handy hochkant: kein Platz für den Bedien-Hinweis (lief rechts aus dem Bild)
            if (androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >= 600) GlyphText(
                Device.hint("◀ ▶ wählen · OK ändert · Zurück schließt", "Antippen = ändern · daneben tippen schließt"),
                color = Palette.TextMuted, fontSize = 11.sp, maxLines = 1,
            )
        }
        val off = Modifier.focusProperties { canFocus = !c.moreOpen }
        // Aziz 13.12.: alle Kacheln auf EINER Seite – Breite aus dem Platz berechnet (etwas kleiner als vorher),
        // die Reihe läuft nur noch seitlich mit, wenn es selbst mit der kleinsten Kachel nicht reicht
        val count = c.main.size + if (c.more.isNotEmpty()) 1 else 0
        val gap = 8.dp
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val fit = if (count > 0) (maxWidth - gap * (count - 1)) / count else maxWidth
            val tileW = fit.coerceIn(84.dp, if (touch) 104.dp else 108.dp)
            val tiles: @Composable () -> Unit = {
                c.main.forEachIndexed { i, item ->
                    QuickTile(
                        title = item.title, value = item.value, icon = item.icon, width = tileW,
                        modifier = off.then(if (i == 0) Modifier.focusRequester(c.first) else Modifier),
                        qaName = "QM " + item.title, onFocus = c.touched,
                        onClick = { item.onNext(); c.touched() },
                    )
                }
                if (c.more.isNotEmpty()) {
                    QuickTile(
                        title = "Mehr …", value = if (c.moreOpen) "geöffnet" else "${c.more.size} weitere", icon = LineIcon.MORE, width = tileW,
                        modifier = off.focusRequester(c.moreEntry).then(if (c.main.isEmpty()) Modifier.focusRequester(c.first) else Modifier),
                        qaName = "QM Mehr", onFocus = c.touched, open = c.moreOpen,
                        onClick = c.toggleMore,
                    )
                }
            }
            if (touch) FlowRow(horizontalArrangement = Arrangement.spacedBy(gap), verticalArrangement = Arrangement.spacedBy(gap)) { tiles() }
            // Reihe reicht bis an den Bildschirmrand, die Kacheln bleiben bündig mit „Schnellmenü“: so hat die
            // markierte Kachel links/rechts Platz für Vergrößerung und Schatten (Aziz 08.12.)
            else Row(
                Modifier.bleed(20.dp).horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(gap),
            ) { tiles() }
        }
        if (c.nav.isNotEmpty()) {
            // seitlich verschiebbar: am Handy hochkant passten „Filme · Serien · Einstellungen“ nicht nebeneinander
            // (Einstellungen wurde Buchstabe für Buchstabe umgebrochen, Test-Bild 02.12.)
            // Durchsicht 16.12.: am Handy hochkant waren „Filme · Serien · Einstellungen“ abgeschnitten (nur seitlich
            // wischbar) → umbrechen statt verstecken; am Fernseher passt alles in eine Zeile
            androidx.compose.foundation.layout.FlowRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("Wechseln zu", color = Palette.TextMuted, fontSize = 12.sp, modifier = Modifier.padding(end = 2.dp).align(Alignment.CenterVertically))
                c.nav.forEach { item -> QuickPill(item, off, c.touched) }
            }
        }
    }
}

@Composable
private fun QuickTile(
    title: String,
    value: String,
    icon: LineIcon,
    width: Dp,
    modifier: Modifier,
    qaName: String,
    onFocus: () -> Unit,
    onClick: () -> Unit,
    open: Boolean = false,
) {
    Focusable(modifier = modifier, onClick = onClick, onFocus = onFocus, qaName = qaName) { focused ->
        // Karte im Startauswahl-Look: Farbschimmer je Eintrag, markiert heller Rahmen + farbiger Schatten
        val shape = RoundedCornerShape(16.dp)
        val tint = quickTint(icon)
        Column(
            modifier = Modifier
                .width(width)
                .height(if (Device.isTouch) 92.dp else 82.dp)
                .graphicsLayer { val sc = if (focused) 1.06f else 1f; scaleX = sc; scaleY = sc }
                .glowCard(tint, focused = focused, shape = shape, strength = if (open) 1.5f else 0.9f)
                .padding(horizontal = 9.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            IconDisc(icon, tint, 22.dp, focused = focused || open)
            Column {
                Text(
                    title, color = Palette.Text, fontSize = 13.sp,
                    fontWeight = if (focused) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Text(
                    value, color = if (focused) Palette.Text.copy(alpha = 0.85f) else Palette.TextSoft, fontSize = 11.sp,
                    maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 13.sp,
                )
            }
        }
    }
}

/** „Wechseln zu“: Sender suchen, Filme, Serien, Einstellungen als schmale Knöpfe */
@Composable
private fun QuickPill(item: QuickItem, modifier: Modifier, onFocus: () -> Unit) {
    Focusable(modifier = modifier, onClick = item.onNext, onFocus = onFocus, qaName = "QM " + item.title) { focused ->
        val shape = RoundedCornerShape(50)
        val tint = quickTint(item.icon)
        Row(
            modifier = Modifier
                .heightIn(min = 34.dp + Device.touchPad)
                .then(if (focused) Modifier.focusGlow(shape, tint) else Modifier.glowCard(tint, shape = shape, strength = 0.7f))
                .padding(start = 10.dp, end = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            LineIconView(item.icon, if (focused) Palette.Text else tint, size = 18.dp)
            Text(item.title, color = Palette.Text, fontSize = 14.sp, fontWeight = if (focused) FontWeight.SemiBold else FontWeight.Normal)
        }
    }
}

/** Aufgeklapptes „Mehr …“ über der Leiste (rechts) */
@Composable
private fun ColumnScope.MorePanel(c: QuickCtx) {
    val shape = RoundedCornerShape(14.dp)
    Column(
        modifier = Modifier
            .align(Alignment.End)
            .width(300.dp)
            .keepTaps()
            .glowCard(Tints.Grey, shape = RoundedCornerShape(18.dp), strength = 1.1f)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text("SELTEN GEBRAUCHT", color = Palette.TextMuted, fontSize = 11.sp, letterSpacing = 1.sp, modifier = Modifier.padding(start = 8.dp, top = 2.dp, bottom = 4.dp))
        c.more.forEachIndexed { i, item ->
            QuickRow(item, if (i == 0) Modifier.focusRequester(c.moreFirst) else Modifier, c.touched)
        }
    }
}

/** Zeile: Symbol, Name, Wert rechts (Seitenleiste und „Mehr …“) */
@Composable
private fun QuickRow(item: QuickItem, modifier: Modifier, onFocus: () -> Unit, valueOverride: String? = null, onClick: (() -> Unit)? = null, qaName: String? = null) {
    Focusable(modifier = modifier, onClick = onClick ?: { item.onNext(); onFocus() }, onFocus = onFocus, qaName = qaName ?: ("QM " + item.title)) { focused ->
        val shape = RoundedCornerShape(12.dp)
        val tint = quickTint(item.icon)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 36.dp + Device.touchPad)
                .then(if (focused) Modifier.focusGlow(shape, tint) else Modifier)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            IconDisc(item.icon, tint, 26.dp, focused = focused)
            Text(
                item.title, color = Palette.Text, fontSize = 15.sp,
                fontWeight = if (focused) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                valueOverride ?: item.value, color = if (focused) Palette.Text.copy(alpha = 0.85f) else Palette.TextSoft, fontSize = 13.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 150.dp),
            )
        }
    }
}

// ------------------------------------------------------------------ B: Seitenleiste rechts

@Composable
private fun BoxScope.QuickSide(c: QuickCtx) {
    val screenW = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp
    val w = minOf(340, (screenW * 0.9f).toInt()).dp
    // Hinweis unten links auf dem Bild
    Box(
        Modifier.align(Alignment.BottomStart).padding(start = 20.dp, bottom = 18.dp)
            .background(Palette.PanelDark.copy(alpha = 0.85f), RoundedCornerShape(50)).padding(horizontal = 14.dp, vertical = 6.dp),
    ) {
        GlyphText(Device.hint("▲▼ wählen · OK ändert · Zurück schließt", "Antippen = ändern · daneben tippen schließt"), color = Palette.TextSoft, fontSize = 12.sp)
    }
    val line = Palette.Line
    Column(
        modifier = Modifier
            .align(Alignment.CenterEnd)
            .width(w)
            .fillMaxHeight()
            .keepTaps()
            .glowScreen()
            .drawBehind { drawLine(line, Offset(0f, 0f), Offset(0f, size.height), 1.dp.toPx()) }
            .padding(start = 14.dp, end = 14.dp, top = 16.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Column(Modifier.padding(start = 8.dp, bottom = 6.dp)) {
            Text("Schnellmenü", color = Palette.Text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            if (c.subtitle != null) Text(c.subtitle, color = Palette.TextSoft, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            var firstDone = false
            for (group in listOf(QuickGroup.CHANNEL, QuickGroup.WATCH)) {
                val list = c.main.filter { it.group == group }
                if (list.isEmpty()) continue
                SideLabel(if (group == QuickGroup.CHANNEL) "DIESER SENDER" else "ANSEHEN")
                list.forEach { item ->
                    val m = if (!firstDone) Modifier.focusRequester(c.first) else Modifier
                    firstDone = true
                    QuickRow(item, m, c.touched)
                }
            }
            if (c.more.isNotEmpty()) {
                QuickRow(
                    QuickItem("Mehr …", "", LineIcon.MORE) { },
                    Modifier.focusRequester(c.moreEntry).then(if (!firstDone) Modifier.focusRequester(c.first) else Modifier),
                    c.touched,
                    valueOverride = if (c.moreOpen) "zuklappen" else c.more.take(3).joinToString(", ") { it.title.substringBefore(' ').substringBefore('-') } + " …",
                    onClick = c.toggleMore,
                    qaName = "QM Mehr",
                )
                if (c.moreOpen) {
                    Column(Modifier.padding(start = 14.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        c.more.forEachIndexed { i, item ->
                            QuickRow(item, if (i == 0) Modifier.focusRequester(c.moreFirst) else Modifier, c.touched)
                        }
                    }
                }
            }
        }
        if (c.nav.isNotEmpty()) {
            Box(Modifier.fillMaxWidth().height(1.dp).background(Palette.Line))
            // Durchsicht 16.12.: fünf Knöpfe nebeneinander waren zu schmal („Entdecke-n“, „Einstellu-ngen“) → zwei Reihen
            c.nav.chunked(3).forEachIndexed { r, row ->
                Row(Modifier.fillMaxWidth().padding(top = if (r == 0) 8.dp else 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { item -> SideNavButton(item, Modifier.weight(1f), c.touched) }
                }
            }
        }
    }
}

@Composable
private fun SideLabel(text: String) {
    Text(text, color = Palette.TextMuted, fontSize = 11.sp, letterSpacing = 1.sp, modifier = Modifier.padding(start = 8.dp, top = 8.dp, bottom = 2.dp))
}

@Composable
private fun SideNavButton(item: QuickItem, modifier: Modifier, onFocus: () -> Unit) {
    Focusable(modifier = modifier, onClick = item.onNext, onFocus = onFocus, qaName = "QM " + item.title) { focused ->
        val shape = RoundedCornerShape(14.dp)
        val tint = quickTint(item.icon)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 54.dp + Device.touchPad)
                .then(if (focused) Modifier.focusGlow(shape, tint) else Modifier.glowCard(tint, shape = shape, strength = 0.8f))
                .padding(vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
        ) {
            IconDisc(item.icon, tint, 26.dp, focused = focused)
            Text(
                item.title, color = Palette.Text, fontSize = 12.sp, lineHeight = 13.sp, textAlign = TextAlign.Center,
                fontWeight = if (focused) FontWeight.SemiBold else FontWeight.Normal, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
