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
fun QuickMenu(
    items: List<QuickItem>, style: Int, subtitle: String?, onClose: () -> Unit,
    /** eigene Reihenfolge (siehe [QuickLayout]); [onLayout] = null: kein Anordnen */
    layout: String = "", onLayout: ((String) -> Unit)? = null,
) {
    var moreOpen by remember { mutableStateOf(false) }
    // Anordnen (Aziz 16.12.: „lange OK → ins Umsetzen-Menü, Reihenfolge selbst bestimmen“): Titel des Eintrags,
    // auf dem das Fenster mit der Markierung öffnet; null = zu
    var arrangeAt by remember { mutableStateOf<String?>(null) }
    val arrList = remember { androidx.compose.runtime.mutableStateListOf<Pair<String, Char>>() }
    var picked by remember { mutableStateOf<String?>(null) }
    val layoutNow by androidx.compose.runtime.rememberUpdatedState(layout)
    val onLayoutNow by androidx.compose.runtime.rememberUpdatedState(onLayout)
    val arranged = QuickLayout.arrange(items, layout)
    val arrangedNow by androidx.compose.runtime.rememberUpdatedState(arranged)
    fun saveArr() { onLayoutNow?.invoke(QuickLayout.save(arrList.toList(), layoutNow)) }
    fun openArrange(title: String) {
        if (onLayoutNow == null) return
        arrList.clear(); arrList.addAll(arrangedNow.map { it.first.title to it.second })
        picked = null; moreOpen = false; arrangeAt = title
        qaLog("QM_ANORDNEN auf")
    }
    fun finishArrange() {
        saveArr(); picked = null; arrangeAt = null
        qaLog("QM_ANORDNEN fertig")
    }
    fun moveArr(dir: Int) {
        val p = picked ?: return
        val i = arrList.indexOfFirst { it.first == p }
        if (i < 0) return
        val sec = arrList[i].second
        val si = QuickLayout.SECTIONS.indexOf(sec)
        val j = i + dir
        if (j in arrList.indices && arrList[j].second == sec) { val t = arrList[j]; arrList[j] = arrList[i]; arrList[i] = t }
        // am Rand eines Bereichs: in den nächsten Bereich (Leiste ↔ „Mehr …“ ↔ „Wechseln zu“)
        else if (si + dir in QuickLayout.SECTIONS.indices) arrList[i] = p to QuickLayout.SECTIONS[si + dir]
        else return
        val k = arrList.indexOfFirst { it.first == p }
        qaLog("QM_VERSCHOBEN $p ${arrList[k].second} ${arrList.take(k).count { it.second == arrList[k].second }}")
    }
    // Zurück klappt erst „Mehr …“ zu, dann schließt es das Menü; beim Anordnen: erst ablegen, dann fertig
    val back: () -> Unit = {
        qaLog(if (arrangeAt != null) "QM_ZURUECK anordnen" else if (moreOpen) "QM_ZURUECK mehr" else "QM_ZURUECK")
        when {
            arrangeAt != null && picked != null -> { picked = null; saveArr() }
            arrangeAt != null -> finishArrange()
            moreOpen -> moreOpen = false
            else -> onClose()
        }
    }
    BackHandler(onBack = back)
    var touched by remember { mutableIntStateOf(0) }
    val touchDevice = Device.isTouch
    LaunchedEffect(touched, arrangeAt) {
        // beim Anordnen nicht von selbst schließen
        if (arrangeAt != null) return@LaunchedEffect
        // Tablet: länger offen (Lesen und Tippen dauert länger als mit der Fernbedienung)
        delay(if (touchDevice) 12_000 else 6_000)
        onClose()
    }
    val main = arranged.filter { it.second == 'L' }.map { it.first }
    val more = arranged.filter { it.second == 'M' }.map { it.first }
    val nav = arranged.filter { it.second == 'N' }.map { it.first }
    val first = remember { FocusRequester() }
    val moreFirst = remember { FocusRequester() }
    val moreEntry = remember { FocusRequester() }
    var wasOpen by remember { mutableStateOf(false) }
    // nach dem Anordnen: Markierung wieder auf den ersten Eintrag
    var wasArranging by remember { mutableStateOf(false) }
    LaunchedEffect(arrangeAt == null) {
        if (arrangeAt != null) { wasArranging = true; return@LaunchedEffect }
        if (!wasArranging) return@LaunchedEffect
        wasArranging = false
        withFrameNanos { }
        runCatching { first.requestFocus() }
    }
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
        arrange = if (onLayout != null) ::openArrange else null,
        custom = QuickLayout.parse(layout).isNotEmpty(),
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
            // Tippen daneben (aufs Bild) schließt das Menü (beim Anordnen: fertig)
            .pointerInput(Unit) { detectTapGestures(onTap = { if (arrangeAt != null) finishArrange() else onClose() }) },
    ) {
        val at = arrangeAt
        if (at != null) QuickArrange(
            items = items, list = arrList, picked = picked, startFocus = at,
            onPick = { t ->
                if (t == null) { if (picked != null) { qaLog("QM_ABGELEGT $picked"); picked = null; saveArr() } }
                else { picked = t; qaLog("QM_GENOMMEN $t") }
                touched++
            },
            onMove = { moveArr(it) },
            onDone = { finishArrange() },
            onReset = {
                picked = null
                arrList.clear(); arrList.addAll(QuickLayout.arrange(items, "").map { it.first.title to it.second })
                onLayoutNow?.invoke("")
                qaLog("QM_ANORDNEN zurueckgesetzt")
            },
        )
        else if (style == 1) QuickSide(ctx) else QuickBar(ctx)
    }
}

/**
 * Eigene Reihenfolge im Schnellmenü (Aziz 16.12.): je Zeile „Titel|Bereich“ – L = Leiste, M = unter „Mehr …“,
 * N = „Wechseln zu“. Einträge, die (noch) nicht gespeichert sind, stehen am Ende ihres vorgegebenen Bereichs;
 * Einträge, die gerade fehlen (z. B. Fußball ausgeschaltet), behalten ihren Platz für später.
 */
internal object QuickLayout {
    const val SECTIONS = "LMN"
    fun defaultSection(g: QuickGroup): Char = when (g) { QuickGroup.MORE -> 'M'; QuickGroup.NAV -> 'N'; else -> 'L' }
    fun parse(s: String): List<Pair<String, Char>> = s.lines().mapNotNull { l ->
        val i = l.lastIndexOf('|')
        if (i <= 0 || i != l.length - 2 || l[i + 1] !in SECTIONS) null else l.substring(0, i) to l[i + 1]
    }
    fun arrange(items: List<QuickItem>, layout: String): List<Pair<QuickItem, Char>> {
        val pos = HashMap<String, Pair<Int, Char>>()
        parse(layout).forEachIndexed { i, (t, sec) -> pos.putIfAbsent(t, i to sec) }
        return items.mapIndexed { i, it -> Triple(it, pos[it.title]?.second ?: defaultSection(it.group), pos[it.title]?.first ?: (100_000 + i)) }
            .sortedWith(compareBy({ SECTIONS.indexOf(it.second) }, { it.third }))
            .map { it.first to it.second }
    }
    fun save(now: List<Pair<String, Char>>, layout: String): String {
        val present = now.map { it.first }.toSet()
        return (now + parse(layout).filter { it.first !in present }).joinToString("\n") { it.first + "|" + it.second }
    }
}

/** Fenster „Schnellmenü anordnen“: OK nimmt einen Eintrag, ▲▼ verschiebt ihn (auch zwischen den Bereichen), OK legt ab */
@Composable
private fun BoxScope.QuickArrange(
    items: List<QuickItem>,
    list: List<Pair<String, Char>>,
    picked: String?,
    startFocus: String,
    onPick: (String?) -> Unit,
    onMove: (Int) -> Unit,
    onDone: () -> Unit,
    onReset: () -> Unit,
) {
    val byTitle = items.associateBy { it.title }
    val reqs = remember { HashMap<String, FocusRequester>() }
    LaunchedEffect(Unit) {
        for (k in 0 until 8) {
            withFrameNanos { }
            if (runCatching { reqs[startFocus]?.requestFocus() ?: error("") }.isSuccess) break
            delay(40)
        }
    }
    // nach jedem Verschieben die Markierung auf dem genommenen Eintrag halten
    val order = list.joinToString(",") { it.first + it.second }
    LaunchedEffect(order) { val p = picked ?: return@LaunchedEffect; withFrameNanos { }; runCatching { reqs[p]?.requestFocus() } }
    val screenW = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp
    val touch = Device.isTouch
    Column(
        modifier = Modifier
            .align(Alignment.Center)
            .width(minOf(460, (screenW * 0.94f).toInt()).dp)
            .fillMaxHeight(0.94f)
            .keepTaps()
            .windowCard(Tints.Orange)
            .padding(horizontal = 16.dp, vertical = 14.dp)
            .onPreviewKeyEvent { e ->
                if (picked == null) false
                else when (e.key) {
                    Key.DirectionUp, Key.DirectionDown -> {
                        if (e.type == KeyEventType.KeyDown) onMove(if (e.key == Key.DirectionUp) -1 else 1)
                        true
                    }
                    // seitlich nichts – sonst verliert der genommene Eintrag die Markierung
                    Key.DirectionLeft, Key.DirectionRight -> true
                    else -> false
                }
            },
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            IconDisc(LineIcon.SLIDERS, Tints.Orange, 32.dp)
            Column(Modifier.weight(1f)) {
                Text("Schnellmenü anordnen", color = Palette.Text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                GlyphText(
                    when {
                        picked != null && touch -> "Mit ▲ ▼ verschieben, nochmal antippen legt ab"
                        picked != null -> "▲▼ verschieben · OK legt ab"
                        touch -> "Eintrag antippen, dann mit ▲ ▼ verschieben"
                        else -> "OK nimmt einen Eintrag · Zurück = fertig"
                    },
                    color = Palette.TextSoft, fontSize = 12.sp, maxLines = 1,
                )
            }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            for (sec in QuickLayout.SECTIONS) {
                SideLabel(when (sec) { 'L' -> "IN DER LEISTE"; 'M' -> "UNTER „MEHR …“"; else -> "WECHSELN ZU" })
                val rows = list.filter { it.second == sec }
                if (rows.isEmpty()) Text("– leer –", color = Palette.TextMuted, fontSize = 13.sp, modifier = Modifier.padding(start = 14.dp, bottom = 2.dp))
                rows.forEach { (title, _) ->
                    val item = byTitle[title] ?: return@forEach
                    androidx.compose.runtime.key(title) {
                        val fr = remember { FocusRequester() }
                        reqs[title] = fr
                        ArrangeRow(item, picked == title, touch, Modifier.focusRequester(fr), onClick = { onPick(if (picked == title) null else title) }, onMove = onMove)
                    }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            WindowLook(Tints.Orange) {
                TvButton("Fertig", onClick = onDone)
                TvButton("Wie vorgegeben", onClick = onReset)
            }
        }
    }
}

@Composable
private fun ArrangeRow(item: QuickItem, picked: Boolean, touch: Boolean, modifier: Modifier, onClick: () -> Unit, onMove: (Int) -> Unit) {
    Focusable(modifier = modifier, onClick = onClick, qaName = "QA " + item.title) { focused ->
        val shape = RoundedCornerShape(12.dp)
        val tint = quickTint(item.icon)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 36.dp + Device.touchPad)
                .then(
                    when {
                        picked -> Modifier.background(Tints.Orange.copy(alpha = 0.30f), shape).border(2.dp, Tints.Orange, shape)
                        focused -> Modifier.focusGlow(shape, tint)
                        else -> Modifier
                    },
                )
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            IconDisc(item.icon, tint, 26.dp, focused = focused || picked)
            Text(
                item.title, color = Palette.Text, fontSize = 15.sp,
                fontWeight = if (focused || picked) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (picked && touch) {
                // Tablet/Handy: Knöpfe zum Verschieben (keine Pfeiltasten)
                Text("▲", color = Palette.Text, fontSize = 18.sp, modifier = Modifier.clickableNoFocus { onMove(-1) }.padding(horizontal = 10.dp, vertical = 6.dp))
                Text("▼", color = Palette.Text, fontSize = 18.sp, modifier = Modifier.clickableNoFocus { onMove(1) }.padding(horizontal = 10.dp, vertical = 6.dp))
            } else if (picked) GlyphText("▲▼", color = Tints.Orange, fontSize = 14.sp)
        }
    }
}

/** antippbar, ohne die Markierung zu nehmen (Pfeile im genommenen Eintrag) */
private fun Modifier.clickableNoFocus(onClick: () -> Unit): Modifier =
    this.pointerInput(Unit) { detectTapGestures(onTap = { onClick() }) }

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
    /** OK lang auf einem Eintrag: Anordnen öffnen (null = geht hier nicht) */
    val arrange: ((String) -> Unit)? = null,
    /** eigene Reihenfolge gespeichert – Seitenleiste ohne die festen Überschriften */
    val custom: Boolean = false,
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
                Device.hint("◀ ▶ wählen · OK ändert · OK lang = anordnen · Zurück schließt", "Antippen = ändern · lang drücken = anordnen"),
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
                        onLongClick = c.arrange?.let { a -> { a(item.title) } },
                    )
                }
                if (c.more.isNotEmpty()) {
                    QuickTile(
                        title = "Mehr …", value = if (c.moreOpen) "geöffnet" else "${c.more.size} weitere", icon = LineIcon.MORE, width = tileW,
                        modifier = off.focusRequester(c.moreEntry).then(if (c.main.isEmpty()) Modifier.focusRequester(c.first) else Modifier),
                        qaName = "QM Mehr", onFocus = c.touched, open = c.moreOpen,
                        onClick = c.toggleMore,
                        onLongClick = c.arrange?.let { a -> { a(c.more.first().title) } },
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
                c.nav.forEach { item -> QuickPill(item, off, c.touched, c.arrange) }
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
    onLongClick: (() -> Unit)? = null,
) {
    Focusable(modifier = modifier, onClick = onClick, onLongClick = onLongClick, onFocus = onFocus, qaName = qaName) { focused ->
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
private fun QuickPill(item: QuickItem, modifier: Modifier, onFocus: () -> Unit, arrange: ((String) -> Unit)? = null) {
    Focusable(modifier = modifier, onClick = item.onNext, onLongClick = arrange?.let { a -> { a(item.title) } }, onFocus = onFocus, qaName = "QM " + item.title) { focused ->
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
            QuickRow(item, if (i == 0) Modifier.focusRequester(c.moreFirst) else Modifier, c.touched, arrange = c.arrange)
        }
    }
}

/** Zeile: Symbol, Name, Wert rechts (Seitenleiste und „Mehr …“) */
@Composable
private fun QuickRow(
    item: QuickItem, modifier: Modifier, onFocus: () -> Unit, valueOverride: String? = null, onClick: (() -> Unit)? = null, qaName: String? = null,
    arrange: ((String) -> Unit)? = null, arrangeTitle: String = item.title,
) {
    Focusable(
        modifier = modifier, onClick = onClick ?: { item.onNext(); onFocus() }, onLongClick = arrange?.let { a -> { a(arrangeTitle) } },
        onFocus = onFocus, qaName = qaName ?: ("QM " + item.title),
    ) { focused ->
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
        GlyphText(Device.hint("▲▼ wählen · OK ändert · OK lang = anordnen · Zurück schließt", "Antippen = ändern · lang drücken = anordnen"), color = Palette.TextSoft, fontSize = 12.sp)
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
            // eigene Reihenfolge: eine Liste in dieser Reihenfolge, ohne die festen Überschriften
            val sections = if (c.custom) listOf("SCHNELLZUGRIFF" to c.main)
                else listOf(QuickGroup.CHANNEL, QuickGroup.WATCH).map { g -> (if (g == QuickGroup.CHANNEL) "DIESER SENDER" else "ANSEHEN") to c.main.filter { it.group == g } }
            for ((label, list) in sections) {
                if (list.isEmpty()) continue
                SideLabel(label)
                list.forEach { item ->
                    val m = if (!firstDone) Modifier.focusRequester(c.first) else Modifier
                    firstDone = true
                    QuickRow(item, m, c.touched, arrange = c.arrange)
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
                    arrange = c.arrange, arrangeTitle = c.more.first().title,
                )
                if (c.moreOpen) {
                    Column(Modifier.padding(start = 14.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        c.more.forEachIndexed { i, item ->
                            QuickRow(item, if (i == 0) Modifier.focusRequester(c.moreFirst) else Modifier, c.touched, arrange = c.arrange)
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
                    row.forEach { item -> SideNavButton(item, Modifier.weight(1f), c.touched, c.arrange) }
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
private fun SideNavButton(item: QuickItem, modifier: Modifier, onFocus: () -> Unit, arrange: ((String) -> Unit)? = null) {
    Focusable(modifier = modifier, onClick = item.onNext, onLongClick = arrange?.let { a -> { a(item.title) } }, onFocus = onFocus, qaName = "QM " + item.title) { focused ->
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
