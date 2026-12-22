package de.aze.iptv.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.StartOffset
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.aze.iptv.data.GroupSections

/**
 * Feinschliff (Aziz 03.12.): gemeinsame Bausteine für Playlist-Kopfzeilen, Lade- und Leer-Hinweise und dezentes
 * Einblenden. Alles nur Zeichnen – nichts lädt, nichts wartet, das Umschalten bleibt unberührt.
 */

/** Eigene ruhige Farbe je Playlist – man sieht auf einen Blick, wo die Liste eines anderen Anbieters anfängt. */
object PlaylistTint {
    private val tints = listOf(
        // kein Gold (nur für Bewertungen) und kein Rot (nur für LIVE) – siehe Farbrollen in Design.kt
        Color(0xFF7AA6F2), // Blau
        Color(0xFF78C99C), // Salbei
        Color(0xFFA996EC), // Lavendel
        Color(0xFFE3917F), // Koralle
        Color(0xFF6FC4D8), // Himmel
        Color(0xFFCF96C4), // Rosé
    )

    /** [ids] = alle Playlists in ihrer Reihenfolge (auch pausierte – so bleibt die Farbe einer Playlist gleich). */
    fun of(sourceId: String?, ids: List<String>): Color {
        if (sourceId == null || sourceId == GroupSections.ALL) return Palette.Highlight
        val i = ids.indexOf(sourceId)
        return tints[if (i >= 0) i % tints.size else (sourceId.hashCode() and 0x7fffffff) % tints.size]
    }
}

/**
 * Kopfzeile einer Playlist (Gruppen beim Fernsehen, Kategorien bei Filmen & Serien): schmaler Farbstreifen links,
 * zarter Hintergrund in der Farbe der Playlist, Name in normaler (nicht fetter) Schrift.
 */
@Composable
internal fun PlaylistHeadRow(
    title: String,
    detail: String?,
    arrow: String?,
    tint: Color,
    focused: Boolean,
    active: Boolean = false,
) {
    val shape = RoundedCornerShape(Palette.radius + 2.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(40.dp + Device.touchPad)
            .then(if (focused) Modifier.focusGlow(shape, tint) else Modifier.background(tint.copy(alpha = if (active) 0.16f else 0.09f), shape))
            .padding(end = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .padding(start = 6.dp, end = 10.dp)
                .width(3.dp)
                .height(20.dp)
                .background(if (focused) Palette.OnFocus.copy(alpha = 0.85f) else tint, RoundedCornerShape(2.dp)),
        )
        Text(
            title,
            color = if (focused) Palette.OnFocus else Palette.Text,
            fontSize = 15.sp, fontWeight = FontWeight.Medium,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (detail != null) {
            Text(detail, color = if (focused) Palette.OnFocus else Palette.TextMuted, fontSize = 12.sp, maxLines = 1, modifier = Modifier.padding(start = 6.dp))
        }
        if (arrow != null) {
            GlyphText(arrow, color = if (focused) Palette.OnFocus else tint, fontSize = 13.sp, modifier = Modifier.padding(start = 8.dp))
        }
    }
}

/**
 * Ladeanzeige, überall gleich (Aziz 22.12., passend zum Kreis beim Trailer): umlaufender Bogen, in der Mitte das
 * Zeichen der App, darunter der Text – waagrecht mittig. Der Kreis kommt erst nach 0,2 s (kein Aufblitzen).
 */
@Composable
internal fun LoadingHint(text: String, modifier: Modifier = Modifier) {
    val t = rememberInfiniteTransition(label = "laden")
    val turn = t.animateFloat(0f, 360f, infiniteRepeatable(tween(1300, easing = androidx.compose.animation.core.LinearEasing)), label = "bogen")
    val a = remember { Animatable(0f) }
    LaunchedEffect(Unit) { a.animateTo(1f, tween(220, delayMillis = 200)) }
    Column(
        modifier.fillMaxWidth().padding(vertical = 14.dp).graphicsLayer { alpha = a.value },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(Modifier.size(60.dp), contentAlignment = Alignment.Center) {
            androidx.compose.foundation.Canvas(Modifier.size(60.dp)) {
                val w = 3.5.dp.toPx(); val inset = w * 1.6f
                val tl = androidx.compose.ui.geometry.Offset(inset, inset)
                val s = androidx.compose.ui.geometry.Size(size.width - inset * 2, size.height - inset * 2)
                val round = androidx.compose.ui.graphics.drawscope.Stroke(width = w, cap = androidx.compose.ui.graphics.StrokeCap.Round)
                drawCircle(Palette.PanelDark.copy(alpha = 0.75f))
                drawArc(Palette.Raised, 0f, 360f, false, tl, s, style = androidx.compose.ui.graphics.drawscope.Stroke(width = w))
                drawArc(Tints.Series.copy(alpha = 0.55f), turn.value - 150f, 70f, false, tl, s, style = round)
                drawArc(Tints.Sky, turn.value - 90f, 70f, false, tl, s, style = round)
            }
            AzeLogo(26.dp)
        }
        Text(text, color = Palette.TextSoft, fontSize = 14.sp, textAlign = TextAlign.Center)
    }
}

/** Leuchten um ein Suchfeld, solange man darin schreibt (die Fläche des Felds muss deckend sein) */
@Composable
internal fun Modifier.searchGlow(on: Boolean, tint: Color): Modifier {
    val g by androidx.compose.animation.core.animateFloatAsState(if (on) 1f else 0f, tween(180), label = "suchglow")
    return this.graphicsLayer {
        shadowElevation = 16.dp.toPx() * g; shape = RoundedCornerShape(28.dp); clip = false
        ambientShadowColor = tint; spotShadowColor = tint
    }
}

/**
 * Suchfeld im Aze-Look (Entwurf „2-Suche“, Aziz 22.12.): rund, leuchtet beim Schreiben, Lupe links, Trefferzahl rechts,
 * unten läuft eine feine Linie, solange gesucht wird (erscheint weich – bei schnellen Suchen sieht man sie kaum).
 */
@Composable
internal fun SearchField(
    value: String, onValueChange: (String) -> Unit, placeholder: String, tint: Color, onSubmit: () -> Unit,
    modifier: Modifier = Modifier, searching: Boolean = false, count: String = "",
) {
    var focused by remember { mutableStateOf(false) }
    Box(modifier.onFocusChanged { focused = it.hasFocus }) {
        androidx.compose.material3.OutlinedTextField(
            value = value, onValueChange = onValueChange, singleLine = true,
            textStyle = androidx.compose.ui.text.TextStyle(fontSize = 18.sp, color = Palette.Text),
            placeholder = { Text(placeholder, color = Palette.TextMuted, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            leadingIcon = { LineIconView(LineIcon.SEARCH, if (focused) tint else Palette.TextMuted, size = 22.dp, weight = 2f, modifier = Modifier.padding(start = 6.dp)) },
            trailingIcon = if (count.isEmpty()) null else ({
                Text(
                    count, color = Palette.Text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                    modifier = Modifier.padding(horizontal = 10.dp).background(tint.copy(alpha = 0.2f), RoundedCornerShape(16.dp)).padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }),
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search),
            keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = { onSubmit() }, onDone = { onSubmit() }),
            colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                focusedTextColor = Palette.Text, unfocusedTextColor = Palette.Text,
                focusedBorderColor = tint, unfocusedBorderColor = Palette.Line, cursorColor = tint,
                focusedContainerColor = Palette.PanelDark, unfocusedContainerColor = Palette.PanelDark,
            ),
            shape = RoundedCornerShape(28.dp),
            modifier = Modifier.fillMaxWidth().searchGlow(focused, tint),
        )
        SearchLine(searching, tint, Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 30.dp).height(2.dp))
    }
}

/** feine Linie, die beim Suchen hin und her läuft */
@Composable
private fun SearchLine(on: Boolean, tint: Color, modifier: Modifier) {
    val a by androidx.compose.animation.core.animateFloatAsState(if (on) 1f else 0f, tween(if (on) 350 else 150), label = "suchlinie")
    if (a <= 0f) return
    val t = rememberInfiniteTransition(label = "suche")
    val x = t.animateFloat(0f, 1f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "x")
    androidx.compose.foundation.Canvas(modifier) {
        val w = size.width * 0.35f
        val left = (size.width - w) * x.value
        drawRect(
            androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(Color.Transparent, tint, Color.Transparent), startX = left, endX = left + w),
            topLeft = androidx.compose.ui.geometry.Offset(left, 0f), size = androidx.compose.ui.geometry.Size(w, size.height), alpha = a,
        )
    }
}

/** Gestalteter Hinweis für leere Listen: Symbol im Kreis, kurzer Titel, darunter eine Erklärung. */
@Composable
internal fun EmptyHint(
    icon: LineIcon,
    title: String,
    text: String? = null,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    val align = if (compact) Alignment.Start else Alignment.CenterHorizontally
    val textAlign = if (compact) TextAlign.Start else TextAlign.Center
    Column(
        modifier.padding(vertical = if (compact) 8.dp else 28.dp, horizontal = if (compact) 8.dp else 0.dp).widthIn(max = 460.dp),
        horizontalAlignment = align,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            Modifier.size(if (compact) 36.dp else 52.dp).background(Palette.Raised.copy(alpha = 0.7f), CircleShape),
            contentAlignment = Alignment.Center,
        ) { LineIconView(icon, Palette.TextMuted, size = if (compact) 18.dp else 24.dp) }
        Text(title, color = Palette.TextSoft, fontSize = 15.sp, fontWeight = FontWeight.Medium, textAlign = textAlign)
        if (text != null) Text(text, color = Palette.TextMuted, fontSize = 13.sp, lineHeight = 18.sp, textAlign = textAlign)
    }
}

/** Platzhalter in Covergröße, solange eine Kategorie lädt – sie füllen sich danach mit den Bildern. */
@Composable
internal fun PosterPlaceholders(cellWidth: Dp?, tvLook: Boolean, modifier: Modifier = Modifier) {
    // dieselbe Form wie die Kacheln, darüber zieht ein Lichtstreifen (Entwurf „1-Laden“, Aziz 22.12.)
    val shape = RoundedCornerShape(12.dp)
    LazyVerticalGrid(
        columns = if (cellWidth != null) GridCells.FixedSize(cellWidth) else GridCells.Adaptive(100.dp),
        horizontalArrangement = Arrangement.spacedBy(if (tvLook) 12.dp else 8.dp),
        verticalArrangement = Arrangement.spacedBy(if (tvLook) 14.dp else 8.dp),
        contentPadding = if (tvLook) androidx.compose.foundation.layout.PaddingValues(top = 6.dp, start = 4.dp, end = 4.dp)
            else androidx.compose.foundation.layout.PaddingValues(0.dp),
        userScrollEnabled = false,
        modifier = modifier,
    ) {
        items(27) {
            Column(Modifier.clip(shape).background(Palette.Panel).lightSweep().border(1.dp, Color.White.copy(alpha = 0.06f), shape)) {
                Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f).background(Palette.Raised.copy(alpha = 0.55f)))
                Box(Modifier.fillMaxWidth().height(28.dp).padding(horizontal = 8.dp), contentAlignment = Alignment.CenterStart) {
                    Box(Modifier.fillMaxWidth(0.7f).height(8.dp).background(Palette.Raised, RoundedCornerShape(4.dp)))
                }
            }
        }
    }
}

/**
 * Dezentes Einblenden beim Öffnen (Senderliste, Schnellmenü, Details): 140 ms von fast unsichtbar auf voll.
 * Nur die Zeichen-Ebene – der Inhalt ist vom ersten Bild an da und bedienbar; beim Zappen wird nichts eingeblendet.
 */
@Composable
internal fun Modifier.softAppear(ms: Int = 140): Modifier {
    val a = remember { Animatable(0.15f) }
    LaunchedEffect(Unit) { a.animateTo(1f, tween(ms)) }
    return this.graphicsLayer { alpha = a.value }
}

/**
 * Schieber für Fernbedienung und Finger (Aziz 04.12.): markiert verschiebt ◀ ▶ in Stufen (gedrückt halten = weiter),
 * ▲ ▼ gehen wie gewohnt zur nächsten Zeile; am Handy/Tablet antippen oder ziehen.
 */
@Composable
internal fun TvSlider(
    value: Int,
    range: IntRange,
    step: Int,
    valueText: String,
    qaName: String,
    onChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
    /** wird beim Markieren aufgerufen (z. B. Vorschau darunter ins Bild holen) */
    onFocus: (() -> Unit)? = null,
) {
    var focused by remember { mutableStateOf(false) }
    val cur by rememberUpdatedState(value)
    val change by rememberUpdatedState(onChange)
    val span = (range.last - range.first).coerceAtLeast(1)
    val frac = ((value - range.first).toFloat() / span).coerceIn(0f, 1f)
    fun fromFraction(f: Float): Int {
        val raw = range.first + f.coerceIn(0f, 1f) * span
        return ((kotlin.math.round((raw - range.first) / step) * step).toInt() + range.first).coerceIn(range)
    }
    val shape = RoundedCornerShape(Palette.radius + 2.dp)
    val fg = if (focused) Palette.OnFocus else Palette.Text
    Row(
        modifier
            .widthIn(max = 560.dp)
            .fillMaxWidth()
            .heightIn(min = 44.dp + Device.touchPad)
            .qaPos(qaName)
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) onFocus?.invoke()
                if (it.isFocused && de.aze.iptv.BuildConfig.TEST_HOOKS) qaLog("FOCUS $qaName")
            }
            .onPreviewKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (e.key) {
                    Key.DirectionLeft -> { change((cur - step).coerceIn(range)); true }
                    Key.DirectionRight -> { change((cur + step).coerceIn(range)); true }
                    else -> false
                }
            }
            .focusable()
            .then(if (focused) Modifier.focusGlow(shape) else Modifier.background(Palette.Raised.copy(alpha = 0.55f), shape))
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        GlyphText("◀", color = fg.copy(alpha = if (value > range.first) 0.9f else 0.3f), fontSize = 13.sp)
        androidx.compose.foundation.layout.BoxWithConstraints(
            Modifier
                .weight(1f)
                .height(32.dp)
                .pointerInput(range, step) { detectTapGestures { p -> change(fromFraction(p.x / size.width)) } }
                .pointerInput(range, step) { detectHorizontalDragGestures { c, _ -> change(fromFraction(c.position.x / size.width)) } },
            contentAlignment = Alignment.CenterStart,
        ) {
            val knob = 18.dp
            Box(Modifier.fillMaxWidth().height(4.dp).background(fg.copy(alpha = 0.25f), CircleShape))
            Box(Modifier.fillMaxWidth(frac).height(4.dp).background(if (focused) Palette.OnFocus else Palette.Highlight, CircleShape))
            Box(
                Modifier
                    .offset(x = (maxWidth - knob) * frac)
                    .size(knob)
                    .background(if (focused) Palette.OnFocus else Palette.Text, CircleShape),
            )
        }
        GlyphText("▶", color = fg.copy(alpha = if (value < range.last) 0.9f else 0.3f), fontSize = 13.sp)
        Text(valueText, color = fg, fontSize = 15.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.End, modifier = Modifier.width(54.dp))
    }
}
