package de.aze.iptv.ui

import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.ime
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.aze.iptv.AppController
import de.aze.iptv.data.NumberedChannel
import java.text.Normalizer

/** Vereinfacht Text für die Suche: klein, ohne Akzente, türkische Buchstaben wie ihre Grundform. */
private fun simplify(s: String): String {
    val t = s.lowercase()
        .replace('ı', 'i').replace('ç', 'c').replace('ğ', 'g')
        .replace('ö', 'o').replace('ş', 's').replace('ü', 'u')
    return Normalizer.normalize(t, Normalizer.Form.NFD).replace(marks, "")
}

/** einmal erstellt statt je Sender (bei 50 000 Sendern sonst 50 000 Mal) */
private val marks = Regex("\\p{M}+")

/** Suchtexte je Senderliste nur einmal vorbereiten (vorher bei jedem Öffnen der Suche neu) */
private var indexCache: Pair<Any, List<Pair<NumberedChannel, String>>>? = null

/**
 * Sendersuche: Name (ohne Rücksicht auf Groß/Klein und ç, ş, ü …) oder Nummer.
 * OK = umschalten, die Liste bleibt offen (Aziz 16.12.: „die gefundenen Sender zappen, bis ich mit Zurück gehe“),
 * OK lang = Favorit an/aus, Zurück schließt.
 */
@Composable
fun SearchOverlay(app: AppController, onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    var query by remember { mutableStateOf("") }
    val field = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    LaunchedEffect(Unit) { qaLog("SENDERSUCHE auf"); runCatching { field.requestFocus() } }

    // Suchtexte einmal vorbereiten und suchen – im Hintergrund, damit die Eingabe bei großen Listen nicht hakt.
    val lineup = app.lineup
    val index by androidx.compose.runtime.produceState<List<Pair<NumberedChannel, String>>>(emptyList(), lineup) {
        indexCache?.let { (l, idx) -> if (l === lineup) { value = idx; return@produceState } }
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            lineup.all.map { it to simplify(it.channel.name + " " + it.channel.group) }
        }
        indexCache = lineup to value
    }
    val q = simplify(query.trim())
    val results by androidx.compose.runtime.produceState<List<NumberedChannel>>(emptyList(), q, index) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            when {
                q.isEmpty() -> emptyList()
                q.all { it.isDigit() } -> index.filter { it.first.number.toString().startsWith(q) }.map { it.first }
                else -> {
                    val words = q.split(' ').filter { it.isNotBlank() }
                    index.filter { (_, text) -> words.all { text.contains(it) } }.map { it.first }
                }
            }.take(300)
        }
    }
    val currentKey = app.current?.channel?.key
    // Markierung auf dem gerade umgeschalteten Sender halten: beim Wechsel des Players (z. B. auf VLC) kann sie kurz
    // verloren gehen – dann wieder auf diese Zeile
    val rowFocus = remember { HashMap<String, FocusRequester>() }
    var lastKey by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(currentKey) {
        val k = lastKey ?: return@LaunchedEffect
        repeat(6) {
            kotlinx.coroutines.delay(250)
            if (!FocusRescue.anyFocused) runCatching { rowFocus[k]?.requestFocus() }
        }
    }
    LaunchedEffect(FocusRescue.tick) {
        if (FocusRescue.tick > 0) lastKey?.let { k -> runCatching { rowFocus[k]?.requestFocus() } }
    }

    val fit = rememberFit()
    // hochkant: Bild oben, Suche darunter – solange die Tastatur offen ist, bekommt die Suche den ganzen Platz
    val density = androidx.compose.ui.platform.LocalDensity.current
    val typing = androidx.compose.foundation.layout.WindowInsets.ime.getBottom(density) > 0
    val top = if (fit.upright && !typing) fit.videoH else 0.dp
    if (top > 0.dp) Box(Modifier.fillMaxWidth().height(top).clickable(interactionSource = null, indication = null, onClick = onClose))
    Row(modifier = Modifier.fillMaxSize().padding(top = top).then(if (Device.isTouch) Modifier.imePadding() else Modifier)) {
        Column(
            modifier = Modifier
                .fillMaxHeight()
                .then(if (fit.upright) Modifier.fillMaxWidth() else Modifier.widthIn(min = if (Device.isTouch) 340.dp else 300.dp).fillMaxWidth(0.38f))
                // Aziz 08.12.: im neuen Look – Leiste mit Farbschimmer, Kopf mit Symbol im Farbkreis
                .glideIn()
                .padding(10.dp)
                .floatPanel(Tints.Sky)
                .padding(horizontal = 12.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                IconDisc(LineIcon.SEARCH, Tints.Sky, 36.dp)
                Text("Sender suchen", color = Palette.Text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                if (Device.isTouch) CloseX(onClick = onClose) else WindowLook(Tints.Sky) { TvButton("Schließen", onClick = onClose) }
            }
            SearchField(
                value = query,
                onValueChange = { query = it },
                placeholder = "Name oder Nummer, z. B. trt oder 12",
                tint = Tints.Sky,
                onSubmit = { focusManager.moveFocus(FocusDirection.Down) },
                modifier = Modifier.fillMaxWidth().focusRequester(field),
            )
            Text(
                when {
                    q.isEmpty() -> "Tippe einen Namen oder eine Nummer."
                    results.isEmpty() -> "Nichts gefunden."
                    results.size >= 300 -> "Mehr als 300 Treffer – bitte genauer suchen."
                    else -> "${results.size} Treffer · " + Device.hint("OK schaltet um, Zurück schließt", "Antippen schaltet um")
                },
                color = Palette.TextMuted, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            LazyColumn(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                items(results, key = { it.channel.key }) { nc ->
                    val playing = nc.channel.key == currentKey
                    val fr = remember { FocusRequester() }
                    androidx.compose.runtime.DisposableEffect(nc.channel.key) {
                        rowFocus[nc.channel.key] = fr
                        onDispose { if (rowFocus[nc.channel.key] === fr) rowFocus.remove(nc.channel.key) }
                    }
                    Focusable(
                        modifier = Modifier.fillMaxWidth().focusRequester(fr),
                        qaName = "S " + nc.channel.name,
                        onFocus = { lastKey = nc.channel.key },
                        // umschalten, Liste bleibt offen – so lassen sich die Treffer nacheinander durchschalten
                        onClick = {
                            lastKey = nc.channel.key
                            qaLog("SENDERSUCHE zappt")
                            app.play(nc)
                        },
                        onLongClick = { app.toggleFavorite(nc.channel) },
                    ) { focused ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(if (Device.isTouch) 50.dp else 44.dp)
                                .rowFocus(focused, playing, RoundedCornerShape(14.dp))
                                .padding(horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            NumberTile(nc.number, focused, playing)
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    nc.channel.name,
                                    color = if (focused) Palette.OnFocus else Palette.Text,
                                    fontSize = 15.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    nc.channel.group,
                                    color = if (focused) Palette.OnFocus else Palette.TextMuted,
                                    fontSize = 12.sp, lineHeight = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                )
                            }
                            // läuft gerade: deutlich zeigen (man bleibt ja in der Liste)
                            if (playing) Text(
                                "läuft", color = if (focused) Palette.OnFocus else Palette.Running, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(end = 8.dp),
                            )
                            if (nc.favorite) GlyphText("★", color = if (focused) Palette.OnFocus else Palette.Accent, fontSize = 18.sp)
                        }
                    }
                }
            }
        }
        Box(modifier = Modifier.weight(1f).fillMaxHeight().clickable(onClick = onClose))
    }
}
