package de.aze.iptv.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage

/**
 * Cover beim Laden (Entwurf „1-Laden“, Aziz 22.12.): Lichtstreifen, solange es lädt, danach weich eingeblendet;
 * gibt es keins, ein eigenes farbiges Bild mit Titel. Schon geladene Cover (Zurückblättern) stehen sofort da.
 */

private enum class CoverPhase { NEW, LOADING, CACHED, SHOWN, MISSING }

/** Lichtstreifen, der über die Fläche zieht. Gezeichnet wird nur, was sich bewegt – kein Neuaufbau je Bild. */
@Composable
internal fun Modifier.lightSweep(): Modifier {
    val t = rememberInfiniteTransition(label = "licht")
    val x = t.animateFloat(-1f, 1.6f, infiniteRepeatable(tween(1500, easing = LinearEasing), RepeatMode.Restart), label = "x")
    return this.drawWithCache {
        val w = size.width
        val beam = Brush.linearGradient(
            0f to Color.Transparent, 0.5f to Color.White.copy(alpha = 0.09f), 1f to Color.Transparent,
            start = Offset(0f, 0f), end = Offset(w, w * 0.45f),
        )
        onDrawWithContent {
            drawContent()
            clipRect { translate(left = x.value * w) { drawRect(beam) } }
        }
    }
}

private val artTints = listOf(Tints.Series, Tints.Film, Tints.Teal, Tints.Rose, Tints.Orange, Tints.Blue, Tints.Green, Tints.Coral)

/** Eigenes Bild, wenn es kein Cover gibt: Farbe nach dem Titel (immer dieselbe), Symbol, Titel */
@Composable
internal fun CoverArt(title: String, series: Boolean, modifier: Modifier = Modifier, small: Boolean = false) {
    val tint = remember(title) { artTints[Math.floorMod(title.hashCode(), artTints.size)] }
    Box(
        modifier.background(Palette.PanelDark).drawWithCache {
            val base = Brush.linearGradient(listOf(tint.copy(alpha = 0.50f), tint.copy(alpha = 0.10f)))
            val glow = Brush.radialGradient(listOf(tint.copy(alpha = 0.55f), Color.Transparent), center = Offset(size.width * 0.85f, 0f), radius = size.width * 0.9f)
            onDrawBehind { drawRect(base); drawRect(glow) }
        },
    ) {
        LineIconView(
            if (series) LineIcon.SERIES else LineIcon.MOVIE, Color.White.copy(alpha = 0.55f), size = if (small) 22.dp else 32.dp,
            modifier = Modifier.align(Alignment.TopCenter).padding(top = if (small) 12.dp else 24.dp),
        )
        Text(
            title, color = Color.White, fontSize = if (small) 11.sp else 14.sp, lineHeight = if (small) 13.sp else 17.sp, fontWeight = FontWeight.SemiBold,
            maxLines = 4, overflow = TextOverflow.Ellipsis, modifier = Modifier.align(Alignment.BottomStart).padding(if (small) 6.dp else 9.dp),
        )
    }
}

/** Cover einer Kachel – überall gleich (Filme, Serien, Suche, Entdecken, Ähnliche) */
@Composable
internal fun CoverImage(url: String?, title: String, series: Boolean, modifier: Modifier = Modifier, small: Boolean = false) {
    val ctx = LocalContext.current
    val possible = url != null || de.aze.iptv.data.Tmdb.enabled
    var phase by remember(url, title, possible) { mutableStateOf(if (possible) CoverPhase.NEW else CoverPhase.MISSING) }
    Box(modifier) {
        when (phase) {
            CoverPhase.LOADING -> Box(Modifier.fillMaxSize().lightSweep())
            CoverPhase.MISSING -> CoverArt(title, series, Modifier.fillMaxSize(), small)
            else -> {}
        }
        if (possible) {
            val shown = phase == CoverPhase.SHOWN
            val fade = animateFloatAsState(if (shown) 1f else 0f, tween(if (shown) 260 else 0), label = "cover")
            AsyncImage(
                model = remember(url, title, series) { posterRequest(ctx, url, title, series) },
                contentDescription = title,
                contentScale = ContentScale.Crop,
                // Bild aus dem Arbeitsspeicher kommt schon als Platzhalter → kein Lichtstreifen, kein Einblenden
                onLoading = { if (it.painter != null) phase = CoverPhase.CACHED else if (phase != CoverPhase.CACHED) phase = CoverPhase.LOADING },
                onSuccess = {
                    if (phase != CoverPhase.CACHED) {
                        phase = if (it.result.dataSource == coil.decode.DataSource.MEMORY_CACHE) CoverPhase.CACHED else CoverPhase.SHOWN
                    }
                },
                onError = { if (phase != CoverPhase.CACHED) phase = CoverPhase.MISSING },
                modifier = Modifier.fillMaxSize().graphicsLayer { alpha = if (phase == CoverPhase.SHOWN) fade.value else 1f },
            )
        }
    }
}

/**
 * Weiches Farbleuchten aus dem Cover (Details ohne Szenenbild, Entwurf „3-Details“): das Cover in 6×9 Punkten, groß
 * gezogen – ergibt von selbst einen weichen Farbverlauf, ohne teure Unschärfe (läuft auch auf dem Fire TV Stick).
 */
@Composable
internal fun CoverGlow(url: String?, title: String, series: Boolean, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    AsyncImage(
        model = remember(url, title, series) {
            posterRequest(ctx, url, title, series).newBuilder()
                .size(6, 9).precision(coil.size.Precision.EXACT).allowHardware(false)
                .memoryCacheKey("glow:${url ?: title}").placeholderMemoryCacheKey(null as String?)
                .crossfade(300)
                .build()
        },
        contentDescription = null,
        contentScale = ContentScale.FillBounds,
        colorFilter = remember { ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(1.5f) }) },
        modifier = modifier,
    )
}
