package de.aze.iptv.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn

/**
 * Der Look der Startauswahl (Aziz 07.12.: „das perfekte Design – bitte durch die ganze Bedienung“):
 * weiches Leuchten im Akzentton, großes blasses Logo, runde Karten mit eigenem Farbschimmer, markierte Karte
 * etwas größer mit hellem Rahmen und farbigem Schatten, Symbole im getönten Kreis.
 * Nur Zeichnen – nichts wird geladen, nichts macht die App langsamer.
 */
object Tints {
    val Live = Color(0xFFE5484D)
    val Film = Color(0xFF5AA9E6)
    val Series = Color(0xFF8E7CF8)
    val Mint = Color(0xFF3EE6C1)
    val Teal = Color(0xFF2EC4B6)
    val Sky = Color(0xFF4FC3F7)
    val Green = Color(0xFF7BD389)
    val Rose = Color(0xFFE57EC4)
    val Orange = Color(0xFFF2A65A)
    val Blue = Color(0xFF5C8DFF)
    val Grey = Color(0xFF9AA4B2)
    val Coral = Color(0xFFFF8A65)
}

/** Hintergrund wie die Startauswahl: Grund + Verlauf + Leuchten oben links + blasses Logo unten rechts */
@Composable
internal fun GlowBackdrop(modifier: Modifier = Modifier, logo: Boolean = true) {
    BoxWithConstraints(modifier.fillMaxSize().background(Palette.Ground).background(Palette.ScreenBrush)) {
        val glowRadius = with(LocalDensity.current) { (maxWidth * 0.75f).toPx() }
        val portrait = maxHeight > maxWidth
        Box(
            Modifier.fillMaxSize().background(
                Brush.radialGradient(listOf(Palette.Accent.copy(alpha = 0.16f), Color.Transparent), center = Offset(0f, 0f), radius = glowRadius),
            ),
        )
        if (logo) AzeLogo(
            if (portrait) 300.dp else 420.dp,
            ring = Palette.Text.copy(alpha = 0.045f), orbit = Palette.Highlight.copy(alpha = 0.06f),
            modifier = Modifier.align(Alignment.BottomEnd).offset(x = 90.dp, y = 90.dp),
        )
    }
}

/**
 * Karte im Startauswahl-Stil: Fläche + Farbschimmer (oben links kräftig, nach unten rechts weg), feiner Rand;
 * markiert: kräftigerer Schimmer, heller Rahmen, farbiger Schatten.
 */
internal fun Modifier.glowCard(tint: Color, focused: Boolean = false, shape: Shape = RoundedCornerShape(20.dp), strength: Float = 1f): Modifier =
    this
        .shadow(if (focused) 18.dp else 0.dp, shape, ambientColor = tint, spotColor = tint)
        .clip(shape)
        .background(Palette.Panel)
        .background(
            Brush.linearGradient(
                listOf(tint.copy(alpha = (if (focused) 0.40f else 0.16f) * strength), tint.copy(alpha = 0.03f * strength), Color.Transparent),
                start = Offset(0f, 0f), end = Offset(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY),
            ),
        )
        .border(
            if (focused) 2.dp else 1.dp,
            if (focused) Color.White.copy(alpha = 0.9f) else Palette.Text.copy(alpha = 0.08f),
            shape,
        )

/** Schrift/Symbol auf einer Markierung im Startauswahl-Look: hell (statt dunkel auf vollem Akzent) */
val Palette.OnFocus: Color get() = Palette.Text

/**
 * Markierung im Startauswahl-Look (app-weit, Aziz 07.12.): Farbschimmer statt voller Akzentfläche, heller Rahmen,
 * farbiger Schatten. Nur das markierte Element zeichnet den Schatten – Listen bleiben flüssig.
 * Das Schnellmenü behält seine eigene Markierung (Aziz: „perfekt“).
 */
internal fun Modifier.focusGlow(shape: Shape, tint: Color = Palette.Accent): Modifier =
    this
        .shadow(10.dp, shape, ambientColor = tint, spotColor = tint)
        // fester Grund unter dem durchscheinenden Verlauf: sonst schien der Schatten durch und zeichnete einen
        // dunklen Balken in die markierte Zeile (Foto Aziz 16.12., Seitenmenü „Einstellungen“)
        .background(Palette.Ground, shape)
        .background(
            Brush.linearGradient(
                listOf(tint.copy(alpha = 0.50f), tint.copy(alpha = 0.18f)),
                start = Offset(0f, 0f), end = Offset(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY),
            ),
            shape,
        )
        .border(2.dp, Color.White.copy(alpha = 0.9f), shape)

/** Bildschirm-Hintergrund wie die Startauswahl (ohne Logo): Grund, Verlauf und weiches Leuchten oben links */
internal fun Modifier.glowScreen(): Modifier =
    this
        .background(Palette.Ground)
        .background(Palette.ScreenBrush)
        .drawWithCache {
            val glow = Brush.radialGradient(
                listOf(Palette.Accent.copy(alpha = 0.16f), Color.Transparent),
                center = Offset(0f, 0f), radius = size.width * 0.75f,
            )
            onDrawBehind { drawRect(glow) }
        }

/** Farbe je Eintrag im Seitenmenü – wie die Karten der Startauswahl */
internal fun menuTint(icon: LineIcon): Color = when (icon) {
    LineIcon.TV -> Tints.Live
    LineIcon.MOVIE -> Tints.Film
    LineIcon.SERIES -> Tints.Series
    LineIcon.FOOTBALL, LineIcon.SKORTEXT -> Tints.Green
    LineIcon.PLAYLIST -> Tints.Teal
    LineIcon.SEARCH -> Tints.Sky
    LineIcon.EXIT -> Palette.Error
    else -> Tints.Grey
}

/** Leichtes Vergrößern der markierten Karte (wie die Startauswahl, nur dezenter für Listen) */
@Composable
internal fun Modifier.focusGrow(focused: Boolean, by: Float = 0.025f): Modifier {
    val s by animateFloatAsState(if (focused) 1f + by else 1f, tween(140), label = "wachsen")
    return this.graphicsLayer { scaleX = s; scaleY = s }
}

/** Symbol im getönten Kreis (wie auf den Karten der Startauswahl) */
@Composable
internal fun IconDisc(icon: LineIcon, tint: Color, size: Dp, focused: Boolean = false) {
    Box(
        Modifier.size(size).clip(CircleShape)
            .background(tint.copy(alpha = if (focused) 0.32f else 0.20f))
            .border(1.dp, tint.copy(alpha = if (focused) 0.75f else 0.45f), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        LineIconView(icon, color = Color.White.copy(alpha = 0.92f), size = size * 0.52f, weight = 1.8f)
    }
}

/**
 * Farbe des offenen Fensters (Aziz 08.12.: „alles, was Fenster ist, im neuen Look“). Knöpfe darin ([TvButton])
 * werden zu Karten mit Farbschimmer und Symbol im Farbkreis – wie Schnellmenü und Startauswahl.
 */
internal val LocalWindowTint = androidx.compose.runtime.staticCompositionLocalOf<Color?> { null }

/** Inhalt im Fenster-Look zeichnen (für Fenster, die nicht über [GlowDialog] laufen) */
@Composable
internal fun WindowLook(tint: Color, content: @Composable () -> Unit) {
    androidx.compose.runtime.CompositionLocalProvider(LocalWindowTint provides tint, LocalFocusArea provides null, content = content)
}

/** Jedes Fenster geht gleich auf: 160 ms weich, minimal wachsend (nur gezeichnet – bedienbar ist es sofort) */
@Composable
internal fun Modifier.popIn(): Modifier {
    val p = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(Unit) { p.animateTo(1f, tween(160)) }
    return this.graphicsLayer { alpha = 0.2f + 0.8f * p.value; val s = 0.965f + 0.035f * p.value; scaleX = s; scaleY = s }
}

/** Fenster-Karte im Startauswahl-Stil */
internal fun Modifier.windowCard(tint: Color, radius: Dp = 24.dp): Modifier =
    glowCard(tint, shape = RoundedCornerShape(radius), strength = 1.3f)

/** Fenster (Dialog) im Startauswahl-Stil – nie höher als der Bildschirm (Handy quer), notfalls scrollbar */
@Composable
internal fun GlowDialog(tint: Color = Palette.Accent, onDismiss: () -> Unit, minWidth: Dp = 320.dp, maxWidth: Dp = 460.dp, spacing: Dp = 10.dp, content: @Composable ColumnScope.() -> Unit) {
    val cfg = androidx.compose.ui.platform.LocalConfiguration.current
    Dialog(onDismissRequest = onDismiss) {
        WindowLook(tint) {
            Column(
                Modifier
                    .widthIn(min = minOf(minWidth.value, cfg.screenWidthDp - 32f).dp, max = maxWidth)
                    .heightIn(max = (cfg.screenHeightDp - 24).dp)
                    .popIn()
                    .windowCard(tint)
                    .verticalScroll(rememberScrollState())
                    .padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(spacing),
                content = content,
            )
        }
    }
}

/** Kopf eines Fensters: Symbol im Farbkreis, darüber klein [kicker], Überschrift, darunter [sub] */
@Composable
internal fun WindowHeader(icon: LineIcon, tint: Color, title: String, sub: String? = null, kicker: String? = null, compact: Boolean = false) {
    Row(
        Modifier.padding(bottom = if (compact) 0.dp else 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (compact) 10.dp else 14.dp),
    ) {
        IconDisc(icon, tint, if (compact) 32.dp else 46.dp)
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            kicker?.let { Text(it, color = Palette.TextMuted, fontSize = Type.Label, maxLines = 1) }
            Text(
                title, color = Palette.Text, fontSize = if (compact) Type.Heading else Type.Title, fontWeight = Type.Strong,
                maxLines = if (compact) 1 else 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            )
            sub?.let {
                Text(it, color = Palette.TextMuted, fontSize = Type.Hint, maxLines = if (compact) 1 else 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            }
        }
    }
}

/**
 * Eintrag in einem Fenster als Karte (wie die Kacheln im Schnellmenü): Symbol im Farbkreis + Text,
 * markiert heller Rahmen, farbiger Schatten, etwas größer.
 */
@Composable
internal fun WindowAction(label: String, icon: LineIcon, tint: Color, modifier: Modifier = Modifier, qaName: String? = null, onClick: () -> Unit) {
    Focusable(modifier = modifier.fillMaxWidth(), onClick = onClick, qaName = qaName ?: label) { focused ->
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 46.dp + Device.touchPad)
                .focusGrow(focused, 0.02f)
                .glowCard(tint, focused, shape = RoundedCornerShape(14.dp), strength = 0.8f)
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            IconDisc(icon, tint, 30.dp, focused)
            Text(
                label, color = Palette.Text, fontSize = 15.sp,
                fontWeight = if (focused) Type.Strong else Type.Medium,
                maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            )
        }
    }
}

/** Farbe je Symbol in Fenstern (gleiche Bedeutung = gleiche Farbe, app-weit) */
internal fun actionTint(icon: LineIcon, fallback: Color): Color = when (icon) {
    LineIcon.STAR -> Tints.Orange
    LineIcon.RECENT -> Tints.Sky
    LineIcon.SLIDERS -> Tints.Blue
    LineIcon.EYE_OFF -> Tints.Coral
    LineIcon.EYE -> Tints.Mint
    LineIcon.LOCK -> Tints.Rose
    LineIcon.CLOSE -> Tints.Grey
    LineIcon.CHECK -> Tints.Green
    else -> fallback
}

private val CANCEL_WORDS = setOf("abbrechen", "schließen", "nein", "zurück", "später")

/** Knopf in einem Fenster: Farbe (Abbrechen grau, Löschen rot, sonst Farbe des Fensters) */
internal fun windowButtonTint(label: String, danger: Boolean, window: Color): Color = when {
    danger -> Palette.Error
    label.trim().lowercase() in CANCEL_WORDS -> Tints.Grey
    else -> window
}

/** Knopf in einem Fenster ohne eigenes Symbol: passendes Symbol nach der Aufschrift (sonst keins) */
internal fun windowButtonIcon(label: String): LineIcon? {
    val l = label.trim().lowercase()
    return when {
        l in CANCEL_WORDS -> LineIcon.CLOSE
        l == "ok" || l == "übernehmen" || l == "speichern" || l == "fertig" || l == "ja" || l.startsWith("hinzufügen") -> LineIcon.CHECK
        l.startsWith("einblenden") -> LineIcon.EYE
        l.startsWith("alle auswählen") || l.startsWith("alle abwählen") -> LineIcon.CHECK
        l.startsWith("löschen") || l.startsWith("leeren") || l.startsWith("entfernen") -> LineIcon.CLOSE
        else -> null
    }
}

/**
 * Rückfrage vor dem Ausblenden (Aziz 07.12.): „Wirklich ausblenden?“ mit dem Weg zum Wiedereinblenden.
 * „Abbrechen“ ist vorausgewählt – ein versehentliches OK blendet nichts aus.
 */
@Composable
internal fun HideConfirm(kind: String, name: String, what: String, where: String, onYes: () -> Unit, onNo: () -> Unit) {
    val noFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        qaLog("AUSBLENDEN_FRAGE $kind $name")
        androidx.compose.runtime.withFrameNanos { }
        runCatching { noFocus.requestFocus() }
    }
    GlowDialog(tint = Tints.Orange, onDismiss = { qaLog("AUSBLENDEN_NEIN"); onNo() }, maxWidth = 520.dp) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            IconDisc(LineIcon.EYE_OFF, Tints.Orange, 48.dp)
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("$kind ausblenden?", color = Palette.TextMuted, fontSize = Type.Label)
                Text(
                    "„$name“", color = Palette.Text, fontSize = Type.Title, fontWeight = Type.Strong,
                    maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                )
            }
        }
        Text(what, color = Palette.TextSoft, fontSize = Type.Body)
        // Hinweis, wo es wieder zu holen ist – als ruhige Karte, gut lesbar
        Row(
            Modifier.glowCard(Tints.Mint, shape = RoundedCornerShape(14.dp), strength = 0.8f).padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            LineIconView(LineIcon.EYE, Tints.Mint, size = 20.dp, weight = 1.8f)
            Column {
                Text("Wieder einblenden geht jederzeit:", color = Palette.TextSoft, fontSize = Type.Hint)
                Text(where, color = Palette.Text, fontSize = Type.Label, fontWeight = Type.Medium)
            }
        }
        Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TvButton("Abbrechen", modifier = Modifier.focusRequester(noFocus), onClick = { qaLog("AUSBLENDEN_NEIN"); onNo() })
            TvButton("Ausblenden", icon = LineIcon.EYE_OFF, onClick = { qaLog("AUSBLENDEN_JA $kind $name"); onYes() })
        }
    }
}
