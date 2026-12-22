package de.aze.iptv.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.aze.iptv.AppController
import de.aze.iptv.data.NumberedChannel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** „1080p“ → „Full HD“ (Aziz 22.12.); unbekannte Angaben bleiben, wie sie sind */
internal fun qualityLabel(q: String): String {
    val h = q.removeSuffix("p").toIntOrNull() ?: return q
    return when {
        h >= 2000 -> "4K"
        h >= 1400 -> "WQHD"
        h >= 1000 -> "Full HD"
        h >= 700 -> "HD"
        else -> "SD"
    }
}

/** Ton kurz: „AAC Stereo“ → „Stereo“; Besonderes (Dolby, DTS) bleibt vollständig stehen */
internal fun shortAudio(a: String): String {
    val plain = listOf("AAC ", "MP3 ", "MPEG ", "Opus ", "PCM ")
    return plain.firstOrNull { a.startsWith(it) }?.let { a.removePrefix(it) } ?: a
}

/**
 * Infoleiste unten beim Umschalten (Entwurf „7-Infoleiste“, Aziz 22.12.): Nummer als Feld, Sendung mit Restzeit,
 * Fortschritt mit Punkt für „jetzt“, rechts „Danach“ und die Uhr mit Datum. Ohne Programmdaten eine schmale Leiste.
 * Schmale Bildschirme (Handy hochkant): „Danach“ unter dem Balken, kein Datum, keine Bild-/Ton-Angabe.
 */
@Composable
internal fun ZapBar(app: AppController, cur: NumberedChannel, quality: String?, modifier: Modifier, audio: String? = null) {
    val now = System.currentTimeMillis()
    val epg = app.epg
    val minute = now / 60_000L
    val prog = remember(cur.channel, epg, minute) { epg.now(cur.channel) }
    val next = remember(cur.channel, epg, minute) { epg.next(cur.channel) }
    val hm = remember { SimpleDateFormat("HH:mm", Locale.GERMANY) }
    val day = remember(I18n.tick) { SimpleDateFormat("EE, d. MMM", I18n.locale) }
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val narrow = maxWidth < 600.dp
        val wide = maxWidth >= 820.dp
        val shape = RoundedCornerShape(if (narrow) 20.dp else 24.dp)
        // Durchsichtigkeit einstellbar (Einstellungen → Fernbedienung); nach oben etwas durchsichtiger
        val a = infoBarAlpha(app.infoTransparency)
        Row(
            Modifier.softAppear()
                .fillMaxWidth()
                .padding(start = if (narrow) 12.dp else 30.dp, end = if (narrow) 12.dp else 30.dp, bottom = if (narrow) 10.dp else 16.dp)
                .drawWithCache {
                    val r = CornerRadius((if (narrow) 20.dp else 24.dp).toPx())
                    val base = Brush.verticalGradient(listOf(Palette.Panel.copy(alpha = a * 0.80f), Palette.PanelDark.copy(alpha = a)))
                    val glow = Brush.radialGradient(listOf(Palette.Accent.copy(alpha = 0.16f * a), Color.Transparent), center = Offset(0f, 0f), radius = size.width * 0.4f)
                    onDrawBehind { drawRoundRect(base, cornerRadius = r); drawRoundRect(glow, cornerRadius = r) }
                }
                .border(1.dp, Color.White.copy(alpha = 0.10f), shape)
                .padding(horizontal = if (narrow) 12.dp else 18.dp, vertical = if (prog == null) 9.dp else 13.dp),
            horizontalArrangement = Arrangement.spacedBy(if (narrow) 12.dp else 18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val tile = if (narrow) 42.dp else if (prog == null) 46.dp else 56.dp
            Box(
                Modifier.widthIn(min = tile).height(tile).background(Palette.Accent.copy(alpha = 0.18f), RoundedCornerShape(if (narrow) 13.dp else 16.dp)).padding(horizontal = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "${cur.number}", color = Palette.Highlight, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false,
                    fontSize = if (narrow) 18.sp else if (cur.number > 999) 22.sp else 26.sp,
                )
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    // lange Sendernamen kürzen – sonst schoben sie „LIVE“ und die Bildqualität aus der Leiste (Handy)
                    Text(
                        cur.channel.name, color = Palette.Text, fontSize = if (narrow) 18.sp else 21.sp, lineHeight = if (narrow) 22.sp else 26.sp,
                        fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false).padding(end = 2.dp),
                    )
                    InfoTag("LIVE", Color.White, Palette.Live)
                    // Tonformat, wie gesendet (Aziz 17.12.), und Bildqualität – ruhig dahinter
                    if (!narrow) quality?.let { InfoTag(qualityLabel(it)) }
                    if (!narrow) audio?.let { InfoTag(shortAudio(it), modifier = Modifier.qaPos("INFO_TON")) }
                }
                if (prog != null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        // laufende Sendung im gedämpften Gelb wie in der Senderliste (Aziz 25.11.: dezent, nicht leuchtend)
                        Text(
                            prog.title, color = Palette.EpgText, fontSize = if (narrow) 14.sp else 16.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                        )
                        val left = ((prog.stop - now + 59_999) / 60_000).coerceAtLeast(0)
                        Text("noch $left min", color = Palette.TextSoft, fontSize = 13.sp, lineHeight = 18.sp, maxLines = 1, softWrap = false, modifier = Modifier.qaPos("INFO_REST"))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        SmallTime(hm.format(Date(prog.start)))
                        InfoProgress(prog.progress(now), Modifier.weight(1f))
                        SmallTime(hm.format(Date(prog.stop)))
                    }
                    if (!wide) next?.let { n ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.qaPos("INFO_DANACH")) {
                            SmallTime("Danach ${hm.format(Date(n.start))}")
                            Text(n.title, color = Tints.Green.copy(alpha = 0.88f), fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
            // nächste Sendung mit eigenem Platz, in gedämpftem Grün (Aziz 13.12.)
            if (wide && prog != null) next?.let { n ->
                Divider(56.dp)
                Column(Modifier.width(188.dp).qaPos("INFO_DANACH"), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    SmallTime("Danach um ${hm.format(Date(n.start))}")
                    Text(
                        n.title, color = Tints.Green.copy(alpha = 0.92f), fontSize = 15.sp, lineHeight = 19.sp, fontWeight = FontWeight.Medium,
                        maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (!narrow) Divider(if (prog == null) 36.dp else 56.dp)
            Column(horizontalAlignment = Alignment.End) {
                Text(hm.format(Date(now)), color = Palette.Text, fontSize = if (narrow) 19.sp else 27.sp, lineHeight = if (narrow) 24.sp else 31.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
                if (!narrow) SmallTime(day.format(Date(now)))
            }
        }
    }
}

@Composable
private fun SmallTime(text: String) = Text(text, color = Palette.TextMuted, fontSize = 12.sp, lineHeight = 16.sp, maxLines = 1, softWrap = false)

@Composable
private fun Divider(h: Dp) = Box(Modifier.width(1.dp).height(h).background(Color.White.copy(alpha = 0.11f)))

@Composable
private fun InfoTag(text: String, color: Color = Palette.TextSoft, ground: Color = Color.White.copy(alpha = 0.09f), modifier: Modifier = Modifier) {
    Text(
        text, color = color, fontSize = 11.sp, lineHeight = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false,
        modifier = modifier.background(ground, RoundedCornerShape(8.dp)).padding(horizontal = 8.dp, vertical = 3.dp),
    )
}

/** Fortschritt der Sendung: Balken mit hellem Punkt an der Stelle „jetzt“ */
@Composable
private fun InfoProgress(p: Float, modifier: Modifier) {
    val from = Palette.Highlight
    Canvas(modifier.height(12.dp)) {
        val h = 5.dp.toPx(); val y = (size.height - h) / 2; val dot = 5.dp.toPx()
        val x = dot + (size.width - 2 * dot) * p.coerceIn(0f, 1f)
        drawRoundRect(Color.White.copy(alpha = 0.14f), topLeft = Offset(0f, y), size = Size(size.width, h), cornerRadius = CornerRadius(h / 2))
        drawRoundRect(Brush.horizontalGradient(listOf(from, Tints.Film), startX = 0f, endX = x), topLeft = Offset(0f, y), size = Size(x, h), cornerRadius = CornerRadius(h / 2))
        drawCircle(Tints.Film.copy(alpha = 0.35f), radius = dot * 1.6f, center = Offset(x, size.height / 2))
        drawCircle(Color.White, radius = dot, center = Offset(x, size.height / 2))
    }
}
