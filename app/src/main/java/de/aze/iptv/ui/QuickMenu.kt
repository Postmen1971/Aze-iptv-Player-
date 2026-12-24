package de.aze.iptv.ui

import androidx.compose.ui.platform.LocalConfiguration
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
    /** Ansehen (Fußball, Liveticker, Fußball heute) */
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
    /** eigene Reihenfolge (siehe [QuickLayout]); [onLayout] = null: kein Verschieben */
    layout: String = "", onLayout: ((String) -> Unit)? = null,
) {
    var moreOpen by remember { mutableStateOf(false) }
    // Verschieben direkt im Menü (Aziz 16.12.: „lange OK → umsetzen, Reihenfolge selbst bestimmen“, mit ◀ ▶ in der
    // Leiste): Titel des Eintrags, der gerade verschoben wird; null = keiner
    var moving by remember { mutableStateOf<String?>(null) }
    val arrList = remember { androidx.compose.runtime.mutableStateListOf<Pair<String, Char>>() }
    val layoutNow by androidx.compose.runtime.rememberUpdatedState(layout)
    val onLayoutNow by androidx.compose.runtime.rememberUpdatedState(onLayout)
    val arranged = QuickLayout.arrange(items, layout)
    val arrangedNow by androidx.compose.runtime.rememberUpdatedState(arranged)
    val byTitle = items.associateBy { it.title }
    // beim Verschieben die Arbeitsliste zeigen (ändert sich bei jedem ◀ ▶ sofort)
    val view = if (moving != null) arrList.mapNotNull { (t, sec) -> byTitle[t]?.let { it to sec } } else arranged
    val reqs = remember { HashMap<String, FocusRequester>() }
    fun req(t: String) = reqs.getOrPut(t) { FocusRequester() }
    var toMore by remember { mutableIntStateOf(0) }
    fun saveArr() { onLayoutNow?.invoke(QuickLayout.save(arrList.toList(), layoutNow)) }
    fun startMove(t: String) {
        if (onLayoutNow == null) return
        arrList.clear(); arrList.addAll(arrangedNow.map { it.first.title to it.second })
        val i = arrList.indexOfFirst { it.first == t }
        if (i < 0) return
        // aus „Mehr …“: in die Leiste holen (ans Ende) und dort weiter verschieben
        if (arrList[i].second == 'M') {
            arrList.removeAt(i)
            arrList.add(arrList.indexOfLast { it.second == 'L' } + 1, t to 'L')
            moreOpen = false
        }
        moving = t
        qaLog("QM_VERSCHIEBEN $t")
    }
    fun drop() {
        val t = moving ?: return
        saveArr(); moving = null
        qaLog("QM_ABGELEGT $t")
    }
    fun moveBy(dir: Int) {
        val t = moving ?: return
        val i = arrList.indexOfFirst { it.first == t }
        if (i < 0) return
        val sec = arrList[i].second
        val j = i + dir
        if (j in arrList.indices && arrList[j].second == sec) {
            val x = arrList[j]; arrList[j] = arrList[i]; arrList[i] = x
        } else if (dir > 0 && sec == 'L') {
            // über das Ende der Leiste hinaus: unter „Mehr …“ (dort zuoberst), fertig
            arrList[i] = t to 'M'
            saveArr(); moving = null; toMore++
            qaLog("QM_IN_MEHR $t")
            return
        } else return
        val k = arrList.indexOfFirst { it.first == t }
        qaLog("QM_VERSCHOBEN $t ${arrList[k].second} ${arrList.take(k).count { it.second == arrList[k].second }}")
    }
    // Zurück: erst ablegen, dann „Mehr …“ zuklappen, dann das Menü schließen
    val back: () -> Unit = {
        qaLog(if (moving != null) "QM_ZURUECK verschieben" else if (moreOpen) "QM_ZURUECK mehr" else "QM_ZURUECK")
        when {
            moving != null -> drop()
            moreOpen -> moreOpen = false
            else -> onClose()
        }
    }
    BackHandler(onBack = back)
    var touched by remember { mutableIntStateOf(0) }
    val touchDevice = Device.isTouch
    LaunchedEffect(touched, moving) {
        // beim Verschieben nicht von selbst schließen
        if (moving != null) return@LaunchedEffect
        // Tablet: länger offen (Lesen und Tippen dauert länger als mit der Fernbedienung)
        delay(if (touchDevice) 12_000 else 6_000)
        onClose()
    }
    val main = view.filter { it.second == 'L' }.map { it.first }
    val more = view.filter { it.second == 'M' }.map { it.first }
    val nav = view.filter { it.second == 'N' }.map { it.first }
    val first = remember { FocusRequester() }
    val moreFirst = remember { FocusRequester() }
    val moreEntry = remember { FocusRequester() }
    var wasOpen by remember { mutableStateOf(false) }
    // beim Verschieben bleibt die Markierung auf dem Eintrag (auch nach dem Umsortieren)
    val order = if (moving != null) arrList.joinToString(",") { it.first + it.second } else ""
    LaunchedEffect(order, moving) {
        val t = moving ?: return@LaunchedEffect
        withFrameNanos { }
        runCatching { req(t).requestFocus() }
    }
    // unter „Mehr …“ geschoben: Markierung auf „Mehr …“
    LaunchedEffect(toMore) { if (toMore > 0) { withFrameNanos { }; runCatching { moreEntry.requestFocus() } } }
    LaunchedEffect(moreOpen) {
        withFrameNanos { }
        runCatching {
            when {
                moving != null -> req(moving!!).requestFocus()
                moreOpen -> moreFirst.requestFocus()
                wasOpen -> moreEntry.requestFocus()
                else -> first.requestFocus()
            }
        }
        wasOpen = moreOpen
        qaLog(if (moreOpen) "QM_MEHR auf" else "QM_MEHR zu")
    }
    // OK beim Verschieben = ablegen – aber erst ein neuer Druck (das Loslassen des langen OK zählt nicht)
    var okDown by remember { mutableStateOf(false) }
    val ctx = QuickCtx(
        main = main, more = more, nav = nav, subtitle = subtitle, moreOpen = moreOpen,
        toggleMore = { moreOpen = !moreOpen; touched++ }, touched = { touched++ },
        first = first, moreFirst = moreFirst, moreEntry = moreEntry,
        startMove = if (onLayout != null) ::startMove else null,
        close = onClose, moving = moving, req = ::req, moveBy = ::moveBy, drop = ::drop,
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
                    return@onPreviewKeyEvent true
                }
                if (moving == null) { okDown = false; return@onPreviewKeyEvent false }
                val down = e.type == KeyEventType.KeyDown
                // Leiste unten: ◀ ▶ verschiebt; Seitenleiste (Liste): ▲ ▼
                val prev = if (style == 1) Key.DirectionUp else Key.DirectionLeft
                val next = if (style == 1) Key.DirectionDown else Key.DirectionRight
                when {
                    e.key == prev -> { if (down) moveBy(-1); true }
                    e.key == next -> { if (down) moveBy(1); true }
                    e.key == Key.DirectionUp || e.key == Key.DirectionDown || e.key == Key.DirectionLeft || e.key == Key.DirectionRight -> true
                    isOkKey(e.key) -> {
                        if (down && e.nativeKeyEvent.repeatCount == 0) okDown = true
                        if (!down && okDown) { okDown = false; drop() }
                        true
                    }
                    else -> false
                }
            }
            // jede Berührung hält das Menü offen
            .pointerInput(Unit) { awaitPointerEventScope { while (true) { awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial); touched++ } } }
            // Tippen daneben (aufs Bild) schließt das Menü (beim Verschieben: ablegen)
            .pointerInput(Unit) { detectTapGestures(onTap = { if (moving != null) drop() else onClose() }) },
    ) {
        if (style == 1) QuickSide(ctx) else QuickBar(ctx)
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
    /**
     * Aziz 23.12.: „Spiele“ heißt jetzt „Fußball heute“ und steht an der Stelle von Multi-View, Multi-View unter „Mehr …“.
     * Gilt auch für eine eigene Reihenfolge; nur einmal (danach kommt „Spiele“ darin nicht mehr vor).
     */
    fun migrate(layout: String): String {
        val old = parse(layout)
        if (old.none { it.first == "Spiele" }) return layout
        val swap = old.any { it.first == "Multi-View" && it.second == 'L' }
        val new = if (!swap) old.map { (t, s) -> (if (t == "Spiele") "Fußball heute" else t) to s }
            else old.filter { it.first != "Spiele" }.map { (t, s) -> (if (t == "Multi-View") "Fußball heute" else t) to s } + ("Multi-View" to 'M')
        return new.joinToString("\n") { it.first + "|" + it.second }
    }
    fun save(now: List<Pair<String, Char>>, layout: String): String {
        val present = now.map { it.first }.toSet()
        return (now + parse(layout).filter { it.first !in present }).joinToString("\n") { it.first + "|" + it.second }
    }
}

/** Rahmen des Eintrags, der gerade verschoben wird */
private fun Modifier.movingFrame(on: Boolean, shape: androidx.compose.ui.graphics.Shape): Modifier =
    if (!on) this else this.border(3.dp, Tints.Orange, shape)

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
    /** OK lang auf einem Eintrag: verschieben beginnen (null = geht hier nicht) */
    val startMove: ((String) -> Unit)? = null,
    /** Titel des Eintrags, der gerade verschoben wird */
    val moving: String? = null,
    /** Markierung je Eintrag (damit sie beim Verschieben auf dem Eintrag bleibt) */
    val req: (String) -> FocusRequester = { FocusRequester() },
    val moveBy: (Int) -> Unit = {},
    val drop: () -> Unit = {},
    val close: () -> Unit = {},
    /** eigene Reihenfolge gespeichert – Seitenleiste ohne die festen Überschriften */
    val custom: Boolean = false,
) {
    fun long(t: String): (() -> Unit)? = startMove?.let { s -> { s(t) } }
}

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
    val fit = rememberFit()
    val side = if (touch && fit.slim) 14.dp else 20.dp
    Column(
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .fillMaxWidth()
            // hochkant bleibt das Bild oben frei; passt nicht alles darunter, scrollt das Menü
            .then(if (touch) Modifier.heightIn(max = if (fit.upright) fit.h.dp - fit.videoH else fit.h.dp).verticalScroll(remember(c.moreOpen) { androidx.compose.foundation.ScrollState(0) }) else Modifier)
            // nach oben auslaufendes Dunkel, damit Schrift auf jedem Bild lesbar ist
            .background(Brush.verticalGradient(listOf(if (touch && fit.low) Palette.PanelDark.copy(alpha = 0.82f) else Color.Transparent, Palette.PanelDark.copy(alpha = 0.86f), Palette.PanelDark.copy(alpha = 0.95f))))
            .padding(start = side, end = side, top = if (touch && (fit.upright || fit.low)) 18.dp else 48.dp, bottom = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Handy: „Mehr …“ ersetzt die Kacheln (mit ‹ zurück) – darüber aufgeklappt schob es sie aus dem Bild
        if (touch && (fit.slim || fit.low) && c.moreOpen && c.more.isNotEmpty()) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                RoundTouch(LineIcon.LEFT, "QM Mehr") { c.toggleMore() }
                Text("Mehr …", color = Palette.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                CloseX(onClick = c.close)
            }
            MorePanel(c)
            return@Column
        }
        if (c.moreOpen && c.more.isNotEmpty()) MorePanel(c)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Schnellmenü", color = Palette.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            if (c.subtitle != null) Text(c.subtitle, color = Palette.TextSoft, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = touch && fit.slim))
            if (c.subtitle == null || !(touch && fit.slim)) Box(Modifier.weight(1f))
            if (c.moving != null) {
                // beim Verschieben: Hinweis immer zeigen, am Tablet Knöpfe statt Pfeiltasten
                GlyphText(
                    Device.hint("◀ ▶ verschieben · ganz rechts = unter „Mehr …“ · OK legt ab", "Mit ◀ ▶ verschieben"),
                    color = Tints.Orange, fontSize = 12.sp, maxLines = 1,
                )
                if (touch) MoveButtons(c, "◀", "▶")
            }
            // Handy hochkant: kein Platz für den Bedien-Hinweis (lief rechts aus dem Bild)
            else if (!fit.slim) GlyphText(
                Device.hint("◀ ▶ wählen · OK ändert · OK lang = verschieben · Zurück schließt", "Antippen = ändern · lang drücken = verschieben"),
                color = Palette.TextMuted, fontSize = 11.sp, maxLines = 1,
            )
            CloseX(onClick = c.close)
        }
        val off = Modifier.focusProperties { canFocus = !c.moreOpen }
        // Aziz 13.12.: alle Kacheln auf EINER Seite – Breite aus dem Platz berechnet (etwas kleiner als vorher),
        // die Reihe läuft nur noch seitlich mit, wenn es selbst mit der kleinsten Kachel nicht reicht
        val count = c.main.size + if (c.more.isNotEmpty()) 1 else 0
        val gap = 8.dp
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val oneRow = if (count > 0) (maxWidth - gap * (count - 1)) / count else maxWidth
            // Handy/Tablet: Raster über die ganze Breite – so viele Kacheln je Reihe, wie gut lesbar passen
            val least = if (fit.low) 76.dp else 98.dp
            val cols = if (count > 0) ((maxWidth + gap) / (least + gap)).toInt().coerceIn(3, maxOf(3, count)).let { n ->
                // eine einzelne Kachel in der letzten Reihe sieht verloren aus: lieber gleichmäßig auf zwei Reihen
                if (n > 3 && count % n == 1) maxOf(3, (count + 1) / 2) else n
            } else 1
            val tileW = if (touch) ((maxWidth - gap * (cols - 1)) / cols - 0.5.dp).coerceAtMost(200.dp) else oneRow.coerceIn(84.dp, 108.dp)
            // bleibt „Mehr …“ allein in der letzten Reihe, füllt es sie aus
            val moreW = if (touch && count % cols == 1) (tileW * cols + gap * (cols - 1)) else tileW
            val tiles: @Composable () -> Unit = {
                c.main.forEachIndexed { i, item ->
                    androidx.compose.runtime.key(item.title) {
                        val mv = c.moving == item.title
                        QuickTile(
                            title = item.title, value = if (mv) "◀ ▶ verschieben" else item.value, icon = item.icon, width = tileW,
                            modifier = off.focusRequester(c.req(item.title)).then(if (i == 0) Modifier.focusRequester(c.first) else Modifier),
                            qaName = "QM " + item.title, onFocus = c.touched,
                            onClick = { if (c.moving == null) item.onNext(); c.touched() },
                            onLongClick = c.long(item.title),
                            moving = mv,
                        )
                    }
                }
                if (c.more.isNotEmpty()) {
                    QuickTile(
                        title = "Mehr …", value = if (c.moreOpen) "geöffnet" else "${c.more.size} weitere", icon = LineIcon.MORE, width = moreW,
                        modifier = off.focusRequester(c.moreEntry).then(if (c.main.isEmpty()) Modifier.focusRequester(c.first) else Modifier),
                        qaName = "QM Mehr", onFocus = c.touched, open = c.moreOpen,
                        onClick = { if (c.moving == null) c.toggleMore() },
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
                c.nav.forEach { item -> androidx.compose.runtime.key(item.title) { QuickPill(item, off.focusRequester(c.req(item.title)), c.touched, c) } }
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
    moving: Boolean = false,
) {
    Focusable(modifier = modifier, onClick = onClick, onLongClick = onLongClick, onFocus = onFocus, qaName = qaName) { focused ->
        // Karte im Startauswahl-Look: Farbschimmer je Eintrag, markiert heller Rahmen + farbiger Schatten
        val shape = RoundedCornerShape(16.dp)
        val tint = quickTint(icon)
        Column(
            modifier = Modifier
                .width(width)
                .height(if (Device.isTouch && LocalConfiguration.current.screenHeightDp >= 700) 92.dp else 80.dp + (if (Device.isTouch) 0.dp else 2.dp))
                .graphicsLayer { val sc = if (focused) 1.06f else 1f; scaleX = sc; scaleY = sc }
                .glowCard(tint, focused = focused, shape = shape, strength = if (open) 1.5f else 0.9f)
                .movingFrame(moving, shape)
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
private fun QuickPill(item: QuickItem, modifier: Modifier, onFocus: () -> Unit, c: QuickCtx) {
    Focusable(modifier = modifier, onClick = { if (c.moving == null) item.onNext() }, onLongClick = c.long(item.title), onFocus = onFocus, qaName = "QM " + item.title) { focused ->
        val shape = RoundedCornerShape(50)
        val tint = quickTint(item.icon)
        Row(
            modifier = Modifier
                .heightIn(min = 34.dp + Device.touchPad)
                .then(if (focused) Modifier.focusGlow(shape, tint) else Modifier.glowCard(tint, shape = shape, strength = 0.7f))
                .movingFrame(c.moving == item.title, shape)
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
            .then(if (Device.isTouch && LocalConfiguration.current.screenWidthDp < 600) Modifier.fillMaxWidth() else if (Device.isTouch && LocalConfiguration.current.screenHeightDp < 480) Modifier.fillMaxWidth() else Modifier.width(300.dp))
            .keepTaps()
            .glowCard(Tints.Grey, shape = RoundedCornerShape(18.dp), strength = 1.1f)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text("SELTEN GEBRAUCHT", color = Palette.TextMuted, fontSize = 11.sp, letterSpacing = 1.sp, modifier = Modifier.padding(start = 8.dp, top = 2.dp, bottom = 4.dp))
        c.more.forEachIndexed { i, item ->
            QuickRow(item, if (i == 0) Modifier.focusRequester(c.moreFirst) else Modifier, c.touched, c = c)
        }
    }
}

/** Tablet/Handy beim Verschieben: Knöpfe statt Pfeiltasten */
@Composable
private fun MoveButtons(c: QuickCtx, back: String, fwd: String) {
    WindowLook(Tints.Orange) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            TvButton(back, onClick = { c.moveBy(-1) })
            TvButton(fwd, onClick = { c.moveBy(1) })
            TvButton("Fertig", onClick = c.drop)
        }
    }
}

/** Zeile: Symbol, Name, Wert rechts (Seitenleiste und „Mehr …“) */
@Composable
private fun QuickRow(
    item: QuickItem, modifier: Modifier, onFocus: () -> Unit, valueOverride: String? = null, onClick: (() -> Unit)? = null, qaName: String? = null,
    c: QuickCtx? = null, movable: Boolean = c != null,
) {
    val mv = c != null && c.moving == item.title
    Focusable(
        modifier = if (movable && c != null) modifier.focusRequester(c.req(item.title)) else modifier,
        onClick = { if (c?.moving == null) (onClick ?: { item.onNext(); onFocus() })() },
        onLongClick = if (movable) c?.long(item.title) else null,
        onFocus = onFocus, qaName = qaName ?: ("QM " + item.title),
    ) { focused ->
        val shape = RoundedCornerShape(12.dp)
        val tint = quickTint(item.icon)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 36.dp + Device.touchPad)
                .then(if (focused) Modifier.focusGlow(shape, tint) else Modifier)
                .movingFrame(mv, shape)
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
                if (mv) "▲▼ verschieben" else valueOverride ?: item.value, color = if (focused) Palette.Text.copy(alpha = 0.85f) else Palette.TextSoft, fontSize = 13.sp,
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
        if (c.moving != null) GlyphText(Device.hint("▲▼ verschieben · ganz unten = unter „Mehr …“ · OK legt ab", "Mit ▲ ▼ verschieben"), color = Tints.Orange, fontSize = 12.sp)
        else GlyphText(Device.hint("▲▼ wählen · OK ändert · OK lang = verschieben · Zurück schließt", "Antippen = ändern · lang drücken = verschieben"), color = Palette.TextSoft, fontSize = 12.sp)
    }
    Column(
        modifier = Modifier
            .align(Alignment.CenterEnd)
            .width(w)
            .fillMaxHeight()
            .keepTaps()
            .glideIn(fromRight = true)
            .padding(top = 8.dp, bottom = 8.dp, end = 8.dp)
            .floatPanel()
            .padding(start = 14.dp, end = 14.dp, top = 16.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Column(Modifier.padding(start = 8.dp, bottom = 6.dp)) {
            Text("Schnellmenü", color = Palette.Text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            if (c.subtitle != null) Text(c.subtitle, color = Palette.TextSoft, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (c.moving != null && Device.isTouch) MoveButtons(c, "▲", "▼")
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
                    androidx.compose.runtime.key(item.title) { QuickRow(item, m, c.touched, c = c) }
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
                    c = c, movable = false,
                )
                if (c.moreOpen) {
                    Column(Modifier.padding(start = 14.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        c.more.forEachIndexed { i, item ->
                            QuickRow(item, if (i == 0) Modifier.focusRequester(c.moreFirst) else Modifier, c.touched, c = c)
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
                    row.forEach { item -> androidx.compose.runtime.key(item.title) { SideNavButton(item, Modifier.weight(1f).focusRequester(c.req(item.title)), c.touched, c) } }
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
private fun SideNavButton(item: QuickItem, modifier: Modifier, onFocus: () -> Unit, c: QuickCtx) {
    Focusable(modifier = modifier, onClick = { if (c.moving == null) item.onNext() }, onLongClick = c.long(item.title), onFocus = onFocus, qaName = "QM " + item.title) { focused ->
        val shape = RoundedCornerShape(14.dp)
        val tint = quickTint(item.icon)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 54.dp + Device.touchPad)
                .then(if (focused) Modifier.focusGlow(shape, tint) else Modifier.glowCard(tint, shape = shape, strength = 0.8f))
                .movingFrame(c.moving == item.title, shape)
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
