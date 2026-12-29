package de.aze.iptv.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Erscheinungsbild „Orbit“: Logo, Schriftzug, dünne Linien-Symbole und Startbildschirm.
 * Alles gezeichnet (keine Bilddateien) – passt sich dem Farbschema an.
 */

/**
 * Logo „Monogramm A“ (Aziz 13.12.): großes A aus zwei runden Strichen, der Querstrich ist ein Abspielzeichen im
 * Verlauf [orbit] → Violett. Gleiches Bild wie App-Symbol und Fire-TV-Kachel (res: mipmap-…/ic_aze_a, drawable-…/banner_aze_a).
 */
@Composable
fun AzeLogo(size: Dp, ring: Color = Palette.Text, orbit: Color = Tints.Sky, modifier: Modifier = Modifier) {
    Canvas(modifier.size(size)) {
        val u = this.size.width / 120f
        val a = Path().apply { moveTo(28 * u, 98 * u); lineTo(60 * u, 22 * u); lineTo(92 * u, 98 * u) }
        drawPath(a, ring, style = Stroke(width = 9f * u, cap = StrokeCap.Round, join = StrokeJoin.Round))
        val play = Path().apply { moveTo(50 * u, 60 * u); lineTo(74 * u, 74 * u); lineTo(50 * u, 88 * u); close() }
        val brush = androidx.compose.ui.graphics.Brush.linearGradient(listOf(orbit, Tints.Series.copy(alpha = orbit.alpha)), Offset(50 * u, 60 * u), Offset(74 * u, 88 * u))
        drawPath(play, brush)
        drawPath(play, brush, style = Stroke(width = 3f * u, join = StrokeJoin.Round))
    }
}

/** Schriftzug „AZE“: dünn, weit gesperrt. */
@Composable
fun AzeWordmark(fontSize: TextUnit = 22.sp, color: Color = Palette.Text) {
    Text("AZE", color = color, fontSize = fontSize, fontWeight = FontWeight.Light, letterSpacing = (fontSize.value * 0.3f).sp)
}

/** Dünne Linien-Symbole (24er-Raster, Strichstärke 1,6). */
enum class LineIcon {
    SEARCH, TV, MOVIE, SERIES, FOOTBALL, SKORTEXT, PLAYLIST, SETTINGS, EXIT, EYE_OFF, PICTURE, GUIDE, REMOTE, LOOK, SAVE, HELP, INFO, SLIDERS,
    // einheitliche Symbole statt Schrift-Zeichen (Aziz 30.11.: ► ★ ⬇ ✓ ↺ ☰ ▲▼ sahen je nach Gerät anders aus)
    PLAY, PAUSE, STAR, DOWNLOAD, CHECK, RECENT, FORWARD, MENU, UP, DOWN, LEFT, RIGHT, CLOSE,
    // Schnellmenü und Film-Details
    TRAILER, BOOKMARK, SOUND, ASPECT, EPG, CALENDAR, MULTIVIEW, MORE, LIPSYNC, ENGINE, BUFFER, INFOBAR, CONVERT,
    // Startbildschirm (Aziz 02.12.)
    HOME,
    // Sender/Gruppe mit PIN gesperrt (Aziz 05.12.)
    LOCK,
    // Wieder einblenden (Aziz 07.12.)
    EYE,
}

@Composable
fun LineIconView(kind: LineIcon, color: Color, size: Dp = 20.dp, modifier: Modifier = Modifier, weight: Float = 1.6f) {
    Canvas(modifier.size(size)) { drawLineIcon(kind, color, weight) }
}

/** [weight] = Strichstärke auf 24er Raster (klein im Text etwas kräftiger, damit es neben der Schrift nicht dünn wirkt) */
internal fun DrawScope.drawLineIcon(kind: LineIcon, color: Color, weight: Float = 1.6f) {
    val s = size.width / 24f
    val stroke = Stroke(width = weight * s, cap = StrokeCap.Round, join = StrokeJoin.Round)
    fun o(x: Float, y: Float) = Offset(x * s, y * s)
    fun line(x1: Float, y1: Float, x2: Float, y2: Float) =
        drawLine(color, o(x1, y1), o(x2, y2), strokeWidth = stroke.width, cap = StrokeCap.Round)
    fun poly(vararg pts: Float, closed: Boolean = false) {
        val p = Path()
        p.moveTo(pts[0] * s, pts[1] * s)
        var i = 2
        while (i < pts.size) { p.lineTo(pts[i] * s, pts[i + 1] * s); i += 2 }
        if (closed) p.close()
        drawPath(p, color, style = stroke)
    }
    fun rrect(l: Float, t: Float, r: Float, b: Float, rad: Float) {
        val p = Path().apply { addRoundRect(RoundRect(Rect(l * s, t * s, r * s, b * s), CornerRadius(rad * s))) }
        drawPath(p, color, style = stroke)
    }
    when (kind) {
        LineIcon.SEARCH -> {
            drawCircle(color, radius = 6.5f * s, center = o(11f, 11f), style = stroke)
            line(16f, 16f, 20.5f, 20.5f)
        }
        LineIcon.TV -> {
            rrect(3f, 5f, 21f, 17f, 2f)
            line(9f, 20.5f, 15f, 20.5f)
        }
        LineIcon.LOCK -> {
            // Schloss: Bügel oben, Körper, Schlüsselloch
            drawArc(color, 180f, 180f, false, topLeft = o(8f, 4f), size = Size(8f * s, 8f * s), style = stroke)
            line(8f, 8f, 8f, 11f)
            line(16f, 8f, 16f, 11f)
            rrect(5f, 11f, 19f, 20.5f, 2f)
            line(12f, 14.5f, 12f, 17f)
        }
        LineIcon.HOME -> {
            // Haus: Dach und Wände, Tür in der Mitte
            poly(3.5f, 11f, 12f, 4f, 20.5f, 11f)
            poly(6f, 9.5f, 6f, 20f, 18f, 20f, 18f, 9.5f)
            poly(10f, 20f, 10f, 14.5f, 14f, 14.5f, 14f, 20f)
        }
        LineIcon.MOVIE -> {
            rrect(3.5f, 8f, 20.5f, 20f, 1.5f)
            poly(3.5f, 8f, 6f, 3.5f, 20.5f, 3.5f, 18f, 8f)
            line(9f, 3.5f, 7f, 8f)
            line(14f, 3.5f, 12f, 8f)
        }
        LineIcon.SERIES -> {
            rrect(6f, 7f, 20f, 20f, 1.5f)
            poly(4f, 16f, 4f, 5f, 16f, 5f)
            poly(11f, 11f, 15.5f, 13.5f, 11f, 16f, closed = true)
        }
        LineIcon.FOOTBALL -> {
            drawCircle(color, radius = 8.5f * s, center = o(12f, 12f), style = stroke)
            poly(12f, 7.5f, 16f, 10.4f, 14.5f, 15f, 9.5f, 15f, 8f, 10.4f, closed = true)
            line(12f, 3.5f, 12f, 7.5f); line(16f, 10.4f, 20f, 9f); line(14.5f, 15f, 17f, 18.5f)
            line(9.5f, 15f, 7f, 18.5f); line(8f, 10.4f, 4f, 9f)
        }
        LineIcon.SKORTEXT -> {
            // Videotext-Tafel: Bildschirm mit Textzeilen, oben ein Ergebnis-Kästchen
            rrect(3f, 4f, 21f, 18f, 2f)
            line(6.5f, 8f, 11f, 8f); rrect(13.5f, 6.5f, 17.5f, 9.5f, 0.6f)
            line(6.5f, 11.5f, 17.5f, 11.5f); line(6.5f, 14.5f, 14f, 14.5f)
            line(9f, 21f, 15f, 21f)
        }
        LineIcon.PLAYLIST -> {
            line(4f, 6f, 15f, 6f); line(4f, 11f, 15f, 11f); line(4f, 16f, 11f, 16f)
            line(17f, 14f, 17f, 20f); line(14f, 17f, 20f, 17f)
        }
        LineIcon.SETTINGS -> {
            drawCircle(color, radius = 3f * s, center = o(12f, 12f), style = stroke)
            line(12f, 2.8f, 12f, 5.2f); line(12f, 18.8f, 12f, 21.2f); line(2.8f, 12f, 5.2f, 12f); line(18.8f, 12f, 21.2f, 12f)
            line(5.5f, 5.5f, 7.2f, 7.2f); line(16.8f, 16.8f, 18.5f, 18.5f); line(5.5f, 18.5f, 7.2f, 16.8f); line(16.8f, 7.2f, 18.5f, 5.5f)
        }
        LineIcon.EXIT -> {
            poly(13f, 4f, 5f, 4f, 5f, 20f, 13f, 20f)
            line(10f, 12f, 20.5f, 12f)
            poly(17.5f, 9f, 20.5f, 12f, 17.5f, 15f)
        }
        LineIcon.EYE -> {
            poly(2.5f, 12f, 6f, 7.5f, 12f, 6f, 18f, 7.5f, 21.5f, 12f, 18f, 16.5f, 12f, 18f, 6f, 16.5f, closed = true)
            drawCircle(color, radius = 2.8f * s, center = o(12f, 12f), style = stroke)
        }
        LineIcon.EYE_OFF -> {
            poly(2.5f, 12f, 6f, 7.5f, 12f, 6f, 18f, 7.5f, 21.5f, 12f, 18f, 16.5f, 12f, 18f, 6f, 16.5f, closed = true)
            drawCircle(color, radius = 2.8f * s, center = o(12f, 12f), style = stroke)
            line(4f, 4f, 20f, 20f)
        }
        LineIcon.PICTURE -> {
            // Bild & Ton: Bildschirm mit Schallwellen
            rrect(2.5f, 5f, 15.5f, 16f, 1.8f)
            line(6f, 19.5f, 12f, 19.5f)
            poly(18.5f, 8f, 20f, 10.5f, 18.5f, 13f)
            poly(20.8f, 6f, 22.8f, 10.5f, 20.8f, 15f)
        }
        LineIcon.GUIDE -> {
            // Programmzeitschrift: Kalenderblatt mit Zeilen
            rrect(3.5f, 5f, 20.5f, 20.5f, 2f)
            line(3.5f, 9.5f, 20.5f, 9.5f)
            line(8f, 3f, 8f, 6.5f); line(16f, 3f, 16f, 6.5f)
            line(7f, 13.5f, 17f, 13.5f); line(7f, 17f, 13.5f, 17f)
        }
        LineIcon.REMOTE -> {
            rrect(7.5f, 2.5f, 16.5f, 21.5f, 2.5f)
            drawCircle(color, radius = 2.2f * s, center = o(12f, 7.5f), style = stroke)
            drawCircle(color, radius = 1.1f * s, center = o(10.2f, 13f)); drawCircle(color, radius = 1.1f * s, center = o(13.8f, 13f))
            drawCircle(color, radius = 1.1f * s, center = o(10.2f, 16.5f)); drawCircle(color, radius = 1.1f * s, center = o(13.8f, 16.5f))
        }
        LineIcon.LOOK -> {
            // Aussehen: Farbpalette
            drawCircle(color, radius = 8.8f * s, center = o(12f, 12f), style = stroke)
            drawCircle(color, radius = 1.1f * s, center = o(8f, 9f)); drawCircle(color, radius = 1.1f * s, center = o(12f, 7f)); drawCircle(color, radius = 1.1f * s, center = o(16f, 9f))
            drawCircle(color, radius = 2f * s, center = o(14.5f, 15.5f), style = stroke)
        }
        LineIcon.SAVE -> {
            // Sichern: Wolke mit Pfeil nach oben
            poly(7f, 18f, 5f, 18f, 3f, 15.5f, 4f, 12.5f, 7f, 11.5f, 8.5f, 8f, 12.5f, 6.5f, 16f, 8.5f, 17f, 11.5f, 20f, 12.5f, 21f, 15.5f, 19f, 18f, 17f, 18f)
            line(12f, 20.5f, 12f, 13f)
            poly(9.5f, 15.5f, 12f, 13f, 14.5f, 15.5f)
        }
        LineIcon.HELP -> {
            drawCircle(color, radius = 8.8f * s, center = o(12f, 12f), style = stroke)
            poly(9.3f, 9.6f, 10f, 7.8f, 12f, 7f, 14f, 7.8f, 14.7f, 9.6f, 12f, 12.2f, 12f, 13.8f)
            drawCircle(color, radius = 1.1f * s, center = o(12f, 16.8f))
        }
        LineIcon.INFO -> {
            drawCircle(color, radius = 8.8f * s, center = o(12f, 12f), style = stroke)
            line(12f, 11f, 12f, 16.8f)
            drawCircle(color, radius = 1.1f * s, center = o(12f, 7.5f))
        }
        LineIcon.SLIDERS -> {
            // Erweitert: Schieberegler
            line(4f, 7f, 20f, 7f); line(4f, 12f, 20f, 12f); line(4f, 17f, 20f, 17f)
            drawCircle(color, radius = 1.9f * s, center = o(9f, 7f)); drawCircle(color, radius = 1.9f * s, center = o(15f, 12f)); drawCircle(color, radius = 1.9f * s, center = o(8f, 17f))
        }
        LineIcon.PLAY -> {
            // gefüllt – klein im Text sonst kaum als Dreieck zu erkennen
            val p = Path().apply { moveTo(8f * s, 5.5f * s); lineTo(8f * s, 18.5f * s); lineTo(18.5f * s, 12f * s); close() }
            drawPath(p, color); drawPath(p, color, style = stroke)
        }
        LineIcon.PAUSE -> { line(9f, 6f, 9f, 18f); line(15f, 6f, 15f, 18f) }
        LineIcon.STAR -> {
            val p = Path().apply {
                val pts = floatArrayOf(12f, 4.2f, 14.4f, 9.1f, 19.8f, 9.9f, 15.9f, 13.7f, 16.8f, 19.1f, 12f, 16.5f, 7.2f, 19.1f, 8.1f, 13.7f, 4.2f, 9.9f, 9.6f, 9.1f)
                moveTo(pts[0] * s, pts[1] * s)
                var i = 2
                while (i < pts.size) { lineTo(pts[i] * s, pts[i + 1] * s); i += 2 }
                close()
            }
            drawPath(p, color); drawPath(p, color, style = stroke)
        }
        LineIcon.DOWNLOAD -> {
            line(12f, 4f, 12f, 15f)
            poly(7.5f, 10.5f, 12f, 15f, 16.5f, 10.5f)
            line(5f, 19.5f, 19f, 19.5f)
        }
        LineIcon.CHECK -> poly(5.5f, 12.5f, 9.5f, 16.5f, 18.5f, 7.5f)
        LineIcon.RECENT -> {
            // Uhr mit Pfeil gegen den Uhrzeigersinn („zuletzt“)
            drawArc(color, 180f, -330f, false, topLeft = o(4f, 4f), size = Size(16f * s, 16f * s), style = stroke)
            poly(5.1f, 4.4f, 5.1f, 8f, 8.8f, 8f)
            poly(12f, 8f, 12f, 12f, 14.8f, 13.8f)
        }
        LineIcon.FORWARD -> {
            // Pfeil im Uhrzeigersinn (vorspulen)
            drawArc(color, 0f, 330f, false, topLeft = o(4f, 4f), size = Size(16f * s, 16f * s), style = stroke)
            poly(18.9f, 4.4f, 18.9f, 8f, 15.2f, 8f)
        }
        LineIcon.MENU -> { line(5f, 7f, 19f, 7f); line(5f, 12f, 19f, 12f); line(5f, 17f, 19f, 17f) }
        LineIcon.UP -> poly(6f, 15f, 12f, 9f, 18f, 15f)
        LineIcon.DOWN -> poly(6f, 9f, 12f, 15f, 18f, 9f)
        LineIcon.LEFT -> poly(15f, 6f, 9f, 12f, 15f, 18f)
        LineIcon.RIGHT -> poly(9f, 6f, 15f, 12f, 9f, 18f)
        LineIcon.CLOSE -> { line(6.5f, 6.5f, 17.5f, 17.5f); line(17.5f, 6.5f, 6.5f, 17.5f) }
        LineIcon.TRAILER -> {
            rrect(3f, 5f, 21f, 19f, 2f)
            poly(10f, 9.5f, 10f, 14.5f, 14.5f, 12f, closed = true)
        }
        LineIcon.BOOKMARK -> poly(7f, 4f, 17f, 4f, 17f, 20f, 12f, 16.5f, 7f, 20f, closed = true)
        LineIcon.SOUND -> {
            poly(4f, 9.5f, 7.5f, 9.5f, 12f, 6f, 12f, 18f, 7.5f, 14.5f, 4f, 14.5f, closed = true)
            drawArc(color, -45f, 90f, false, topLeft = o(9f, 8.5f), size = Size(7f * s, 7f * s), style = stroke)
            drawArc(color, -50f, 100f, false, topLeft = o(6f, 5.5f), size = Size(13f * s, 13f * s), style = stroke)
        }
        LineIcon.ASPECT -> {
            rrect(3f, 5.5f, 21f, 18.5f, 2f)
            poly(7f, 12.5f, 7f, 9.5f, 10f, 9.5f)
            poly(17f, 11.5f, 17f, 14.5f, 14f, 14.5f)
        }
        LineIcon.EPG -> {
            rrect(3.5f, 4.5f, 20.5f, 19.5f, 2f)
            line(3.5f, 9f, 20.5f, 9f); line(8f, 13f, 16f, 13f); line(8f, 16f, 13f, 16f)
        }
        LineIcon.CALENDAR -> {
            rrect(4f, 5.5f, 20f, 19.5f, 2f)
            line(4f, 10f, 20f, 10f); line(8.5f, 3.5f, 8.5f, 7.5f); line(15.5f, 3.5f, 15.5f, 7.5f); line(8f, 14f, 11f, 14f)
        }
        LineIcon.MULTIVIEW -> { rrect(3f, 6f, 11f, 18f, 1.5f); rrect(13f, 6f, 21f, 18f, 1.5f) }
        LineIcon.MORE -> {
            drawCircle(color, radius = 1.5f * s, center = o(6f, 12f)); drawCircle(color, radius = 1.5f * s, center = o(12f, 12f)); drawCircle(color, radius = 1.5f * s, center = o(18f, 12f))
        }
        LineIcon.LIPSYNC -> {
            line(4f, 12f, 5.5f, 12f); line(8f, 8f, 8f, 16f); line(11f, 5f, 11f, 19f)
            line(14f, 9f, 14f, 15f); line(17f, 7f, 17f, 17f); line(19.5f, 12f, 20.5f, 12f)
        }
        LineIcon.ENGINE -> {
            rrect(6.5f, 6.5f, 17.5f, 17.5f, 1.5f)
            line(9.5f, 3.5f, 9.5f, 6.5f); line(14.5f, 3.5f, 14.5f, 6.5f); line(9.5f, 17.5f, 9.5f, 20.5f); line(14.5f, 17.5f, 14.5f, 20.5f)
            line(3.5f, 9.5f, 6.5f, 9.5f); line(3.5f, 14.5f, 6.5f, 14.5f); line(17.5f, 9.5f, 20.5f, 9.5f); line(17.5f, 14.5f, 20.5f, 14.5f)
        }
        LineIcon.BUFFER -> {
            drawArc(color, 180f, 180f, false, topLeft = o(4.5f, 8.5f), size = Size(15f * s, 15f * s), style = stroke)
            line(12f, 16f, 15.5f, 11.5f)
        }
        LineIcon.INFOBAR -> { rrect(3f, 5f, 21f, 19f, 2f); line(3f, 14.5f, 21f, 14.5f) }
        LineIcon.CONVERT -> {
            line(5f, 9f, 16f, 9f); poly(13f, 6f, 16f, 9f, 13f, 12f)
            line(19f, 15f, 8f, 15f); poly(11f, 12f, 8f, 15f, 11f, 18f)
        }
    }
}

/** „1.1 Final“ – so heißt die Version überall in der App (Aziz 29.12.: nicht 1.1.544). Die Laufnummer („Stand“) steht nur beim App-Update. */
fun versionLabel(name: String = de.aze.iptv.BuildConfig.VERSION_NAME): String = name.substringBeforeLast('.') + " Final"

/** Laufnummer der Version (für Updates und Fehlersuche) */
fun versionBuild(name: String = de.aze.iptv.BuildConfig.VERSION_NAME): String = name.substringAfterLast('.')

/** Grundfarbe von Startfenster (res/drawable/start_window.xml) und Startbild – muss gleich bleiben */
private val StartGround = Color(0xFF07152B)

/**
 * Startbild bei jedem Start: Logo, Schriftzug, „Version 1.1“ und handgeschrieben „Final“, dünner laufender Balken.
 * Aufbau und Maße sind dieselben wie im Startfenster von Android (`start_brand.png`, 320 × 234 dp, genau in der Mitte):
 * das zeigt Android, bis die App zeichnet – der Übergang ist dann nicht zu sehen, nur „Final“ wird noch geschrieben.
 */
@Composable
fun SplashScreen(status: String) {
    val t = rememberInfiniteTransition(label = "laden")
    val x by t.animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1400, easing = LinearEasing), RepeatMode.Reverse),
        label = "balken",
    )
    val low = rememberFit().low
    androidx.compose.runtime.LaunchedEffect(Unit) { qaLog("STARTBILD_ZEIGT") }
    // feste Größe, unabhängig von der Schriftgröße des Geräts – sonst passt es nicht zum Startfenster
    val density = androidx.compose.ui.platform.LocalDensity.current
    fun fixed(v: Int): TextUnit = with(density) { v.dp.toSp() }
    val glow = androidx.compose.runtime.remember { androidx.compose.animation.core.Animatable(0f) }
    androidx.compose.runtime.LaunchedEffect(Unit) { glow.animateTo(1f, tween(600, easing = LinearEasing)) }
    Box(Modifier.fillMaxSize().background(StartGround), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            drawRect(
                Brush.radialGradient(
                    listOf(Palette.Accent.copy(alpha = 0.22f * glow.value), Color.Transparent),
                    center = Offset.Zero, radius = maxOf(size.width * 0.75f, 1f),
                ),
            )
        }
        Column(
            Modifier.requiredSize(320.dp, 234.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            AzeLogo(110.dp, ring = Color.White, orbit = Tints.Sky)
            Box(Modifier.height(44.dp), contentAlignment = Alignment.Center) {
                Text("AZE", color = Color.White, fontSize = fixed(34), fontWeight = FontWeight.Light, letterSpacing = fixed(10), maxLines = 1, softWrap = false)
            }
            Row(Modifier.height(52.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Version ${versionLabel().substringBefore(' ')}", color = Color(0xFFC7CDD6), fontSize = fixed(18), maxLines = 1, softWrap = false)
                FinalScript(112.dp)
            }
        }
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(if (low) 6.dp else 12.dp),
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = if (low) 6.dp else 48.dp),
        ) {
            Box(Modifier.width(200.dp).height(3.dp).background(Palette.Line, RoundedCornerShape(2.dp))) {
                Box(
                    Modifier
                        .offset(x = (140 * x).dp)
                        .width(60.dp)
                        .height(3.dp)
                        .background(Palette.Highlight, RoundedCornerShape(2.dp)),
                )
            }
            Text(status, color = Palette.TextMuted, fontSize = fixed(13), maxLines = 1, softWrap = false)
        }
    }
}

/** „Final“ als Handschrift, ein Strich nach dem anderen (Feld 200 × 92, selbst gezeichnet – keine Schriftdatei nötig) */
private val FINAL_STROKES = listOf(
    "M14 27 C16 15 34 19 46 18 C56 17 66 15 72 9", // F: Dach
    "M46 18 C43 34 38 52 30 65 C25 74 13 75 11 66", // F: Stamm
    "M24 44 C34 40 46 43 57 37", // F: Querstrich
    "M64 42 C62 49 58 57 59 62 C60 68 68 64 73 55 C75 51 77 46 78 42 C78 49 75 58 73 66 C78 54 86 41 93 41 C100 41 94 53 92 59 C91 67 98 67 105 57 " +
        "C108 49 116 41 126 43 C116 38 105 48 104 58 C104 69 116 67 123 54 C125 50 127 46 128 42 C126 50 123 58 125 63 C128 68 136 62 141 53 " +
        "C151 38 161 14 154 9 C147 6 141 36 141 54 C141 68 152 69 164 57", // i n a l
    "M66 29 C66.5 28.5 67 28.5 67 29", // i-Punkt
    "M34 84 C70 75 124 75 176 78", // Unterstrich
)

/** Schreibt „Final“ in Gelb-Orange auf (0,7 s), danach steht es still. */
@Composable
fun FinalScript(width: Dp, modifier: Modifier = Modifier) {
    val strokes = androidx.compose.runtime.remember {
        FINAL_STROKES.map { d ->
            val p = androidx.compose.ui.graphics.vector.PathParser().parsePathString(d).toPath()
            androidx.compose.ui.graphics.PathMeasure().apply { setPath(p, false) }
        }
    }
    val total = androidx.compose.runtime.remember { strokes.sumOf { it.length.toDouble() }.toFloat() }
    val written = androidx.compose.runtime.remember { androidx.compose.animation.core.Animatable(0f) }
    androidx.compose.runtime.LaunchedEffect(Unit) { written.animateTo(1f, tween(700, easing = LinearEasing)) }
    val brush = androidx.compose.runtime.remember { Brush.horizontalGradient(listOf(Color(0xFFFFCD46), Color(0xFFFF8A24)), startX = 10f, endX = 180f) }
    Canvas(modifier.size(width, width * 0.46f)) {
        val s = size.width / 200f
        withTransform({ scale(s, s, pivot = Offset.Zero) }) {
            var left = total * written.value
            for (m in strokes) {
                if (left <= 0f) break
                val part = Path()
                m.getSegment(0f, minOf(left, m.length), part, true)
                left -= m.length
                // schräg gehaltene Feder: fünfmal leicht versetzt → dicke und dünne Stellen
                for (k in 0 until 5) translate(k * 0.45f, k * -0.45f) {
                    drawPath(part, brush, style = Stroke(width = 2.6f, cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
            }
        }
    }
}

/** Kleine Kopfzeile in Listen („GRUPPEN“): klein, gesperrt, gedämpft. */
@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        tr(text).uppercase(I18n.locale), color = Palette.TextMuted, fontSize = 11.sp, fontWeight = FontWeight.Medium,
        letterSpacing = 1.6.sp, modifier = modifier,
    )
}

/**
 * Uhrzeit (mit Wochentag/Datum) – aktualisiert sich zur vollen Minute. Zeichnet nur sich selbst neu,
 * kostet also keine Leistung beim Fernsehen.
 */
@androidx.compose.runtime.Composable
fun AzeClock(fontSize: androidx.compose.ui.unit.TextUnit = 13.sp, withDate: Boolean = true) {
    val now = androidx.compose.runtime.remember { androidx.compose.runtime.mutableLongStateOf(System.currentTimeMillis()) }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(60_000L - System.currentTimeMillis() % 60_000L + 50)
            now.longValue = System.currentTimeMillis()
        }
    }
    val fmt = androidx.compose.runtime.remember(withDate, I18n.tick) {
        java.text.SimpleDateFormat(if (withDate) "EE dd.MM. · HH:mm" else "HH:mm", I18n.locale)
    }
    Text(
        fmt.format(java.util.Date(now.longValue)),
        color = Palette.Highlight, fontSize = fontSize, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
    )
}

/**
 * Ladekreis im Aze-Stil (Aziz 19.12.): dünner Ring, der sich mit Himmelblau→Serien-Verlauf füllt,
 * in der Mitte ein Linien-Symbol, darunter die Prozente. [progress] 0..1
 */
@Composable
fun LoadRing(progress: Float, label: String, icon: LineIcon = LineIcon.TRAILER, size: Dp = 96.dp, modifier: Modifier = Modifier) {
    val shown by androidx.compose.animation.core.animateFloatAsState(progress.coerceIn(0f, 1f), tween(450), label = "ring")
    val spin = rememberInfiniteTransition(label = "ringGlow")
    val glow by spin.animateFloat(0.35f, 0.8f, infiniteRepeatable(tween(1100, easing = LinearEasing), RepeatMode.Reverse), label = "glow")
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.size(size), contentAlignment = Alignment.Center) {
            Canvas(Modifier.size(size)) {
                val w = this.size.width * 0.06f
                val inset = w / 2 + this.size.width * 0.04f
                val arcSize = Size(this.size.width - inset * 2, this.size.height - inset * 2)
                val tl = Offset(inset, inset)
                drawCircle(Palette.PanelDark.copy(alpha = 0.75f), radius = this.size.width / 2)
                drawArc(Palette.Raised, 0f, 360f, false, tl, arcSize, style = Stroke(width = w))
                val brush = androidx.compose.ui.graphics.Brush.sweepGradient(listOf(Tints.Sky, Tints.Series, Tints.Sky))
                // Schimmer hinter dem gefüllten Teil
                drawArc(Tints.Sky.copy(alpha = glow * 0.25f), -90f, 360f * shown, false, tl, arcSize, style = Stroke(width = w * 2.6f, cap = StrokeCap.Round))
                drawArc(brush, -90f, 360f * shown, false, tl, arcSize, style = Stroke(width = w, cap = StrokeCap.Round))
            }
            LineIconView(icon, Palette.Text.copy(alpha = 0.6f + glow * 0.4f), size * 0.34f)
        }
        Text("${(shown * 100).toInt()} %", color = Palette.Text, fontSize = 16.sp, fontWeight = FontWeight.Medium)
        Text(label, color = Palette.TextMuted, fontSize = 13.sp)
    }
}
