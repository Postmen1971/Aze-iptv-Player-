package de.aze.iptv.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Menüs aus einem Guss (Entwürfe „4-Senderliste“, „5-Gruppen“, „6-Fußball“, Aziz 22.12.): abgerundete, leicht
 * leuchtende Fläche über dem Bild, Nummern/Uhrzeiten als Felder, überall dieselbe Markierung. Nur Zeichnen; nichts
 * davon bewegt sich dauernd – das Bild dahinter und schnelles Blättern bleiben flüssig.
 */

/** schwebende Fläche mit weichem Leuchten oben links */
internal fun Modifier.floatPanel(tint: Color = Palette.Accent, radius: Dp = 24.dp, alpha: Float = 0.94f): Modifier =
    this
        .drawWithCache {
            val r = CornerRadius(radius.toPx())
            val base = Brush.verticalGradient(listOf(Palette.Panel.copy(alpha = alpha), Palette.Ground.copy(alpha = alpha)))
            val glow = Brush.radialGradient(listOf(tint.copy(alpha = 0.20f), Color.Transparent), center = Offset(0f, 0f), radius = maxOf(size.width, size.height * 0.5f))
            onDrawBehind { drawRoundRect(base, cornerRadius = r); drawRoundRect(glow, cornerRadius = r) }
        }
        .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(radius))

/** Menü gleitet kurz herein (200 ms). Nur gezeichnet versetzt – antippbar und bedienbar ist alles sofort an seinem Platz. */
@Composable
internal fun Modifier.glideIn(fromRight: Boolean = false): Modifier {
    val p = remember { Animatable(0f) }
    LaunchedEffect(Unit) { p.animateTo(1f, tween(200, easing = FastOutSlowInEasing)) }
    return this
        .graphicsLayer { alpha = 0.15f + 0.85f * p.value }
        .drawWithContent {
            val off = (1f - p.value) * 36.dp.toPx()
            if (off < 0.5f) drawContent() else translate(left = if (fromRight) off else -off) { this@drawWithContent.drawContent() }
        }
}

/** Sendernummer als Feld */
@Composable
internal fun NumberTile(number: Int, focused: Boolean, playing: Boolean, modifier: Modifier = Modifier) {
    Box(
        modifier.widthIn(min = 38.dp).height(28.dp)
            .background(if (focused) Color.White.copy(alpha = 0.18f) else if (playing) Palette.Accent.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.06f), RoundedCornerShape(9.dp))
            .padding(horizontal = 5.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            "$number", color = if (focused) Palette.OnFocus else if (playing) Palette.Highlight else Palette.TextMuted,
            fontSize = 13.sp, fontWeight = if (focused || playing) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1,
        )
    }
}

/** „läuft gerade“: drei Balken (bewusst ruhig – eine Dauer-Animation über dem Bild kostet auf dem Fire TV Leistung) */
@Composable
internal fun PlayingBars(focused: Boolean, modifier: Modifier = Modifier) {
    val c = if (focused) Color.White else Palette.Highlight
    Canvas(modifier.size(16.dp, 14.dp)) {
        val w = size.width / 5f
        listOf(0.5f, 1f, 0.7f).forEachIndexed { i, h ->
            drawRoundRect(c, topLeft = Offset(i * 2 * w, size.height * (1f - h)), size = Size(w, size.height * h), cornerRadius = CornerRadius(w / 2))
        }
    }
}

/** kleine Zahl/Angabe im Kopf eines Menüs („2 / 10“) */
@Composable
internal fun CountPill(text: String, modifier: Modifier = Modifier) {
    Text(
        text, color = Palette.TextSoft, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1,
        modifier = modifier.background(Color.White.copy(alpha = 0.07f), RoundedCornerShape(12.dp)).padding(horizontal = 10.dp, vertical = 4.dp),
    )
}

private val codeTints = listOf(Tints.Teal, Tints.Series, Tints.Orange, Tints.Rose, Tints.Green, Tints.Sky)
private fun codeTint(code: String): Color = when (code) {
    "DE", "AT", "CH" -> Palette.Rating
    "TR", "AZ" -> Tints.Coral
    "UK", "GB", "EN", "US", "USA", "CA", "AU", "IE" -> Tints.Blue
    else -> codeTints[Math.floorMod(code.hashCode(), codeTints.size)]
}

/** Feld vor einem Gruppennamen: Länder-Kürzel in seiner Farbe, ★ Favoriten, ↺ Zuletzt gesehen, sonst ein ruhiges TV-Zeichen */
@Composable
internal fun GroupTile(name: String, favorites: Boolean, recent: Boolean, focused: Boolean) {
    val code = remember(name) { if (favorites || recent) null else de.aze.iptv.data.GroupCode.of(name) }
    val tint = if (favorites) Palette.Rating else if (recent) Tints.Sky else code?.let { codeTint(it) } ?: Tints.Grey
    Box(
        Modifier.width(36.dp).height(26.dp)
            .background(if (focused) Color.White.copy(alpha = 0.18f) else tint.copy(alpha = 0.16f), RoundedCornerShape(8.dp)),
        contentAlignment = Alignment.Center,
    ) {
        val c = if (focused) Palette.OnFocus else tint
        if (code != null) Text(code, color = c, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Clip)
        else LineIconView(if (favorites) LineIcon.STAR else if (recent) LineIcon.RECENT else LineIcon.TV, c, size = 15.dp, weight = 2f)
    }
}

/** Schalter an/aus (statt Häkchen) */
@Composable
internal fun MiniSwitch(on: Boolean, focused: Boolean, modifier: Modifier = Modifier, small: Boolean = false) {
    val p by animateFloatAsState(if (on) 1f else 0f, tween(140), label = "schalter")
    val track = if (on) Palette.Highlight else Palette.Line
    val rim = focused
    Canvas(if (small) modifier.size(24.dp, 14.dp) else modifier.size(36.dp, 20.dp)) {
        val r = size.height / 2
        drawRoundRect(track.copy(alpha = if (on) 0.85f else 0.7f), cornerRadius = CornerRadius(r))
        if (rim) drawRoundRect(Color.White.copy(alpha = 0.6f), cornerRadius = CornerRadius(r), style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx()))
        drawCircle(Color.White, radius = r * 0.72f, center = Offset(r + (size.width - 2 * r) * p, r))
    }
}
