package de.aze.iptv.ui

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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.input.ImeAction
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

    Row(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxHeight()
                .widthIn(min = 300.dp)
                .fillMaxWidth(0.36f)
                // Aziz 08.12.: im neuen Look – Leiste mit Farbschimmer, Kopf mit Symbol im Farbkreis
                .glowCard(Tints.Sky, shape = androidx.compose.foundation.shape.RoundedCornerShape(topEnd = 24.dp, bottomEnd = 24.dp), strength = 1.2f)
                .padding(horizontal = 12.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                IconDisc(LineIcon.SEARCH, Tints.Sky, 36.dp)
                Text("Sender suchen", color = Palette.Text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                WindowLook(Tints.Sky) { TvButton("Schließen", onClick = onClose) }
            }
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                placeholder = { Text("Name oder Nummer, z. B. trt oder 12", color = Palette.TextMuted) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { focusManager.moveFocus(FocusDirection.Down) }),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Palette.Text,
                    unfocusedTextColor = Palette.Text,
                    focusedBorderColor = Palette.Accent,
                    unfocusedBorderColor = Palette.Line,
                    cursorColor = Palette.Accent,
                ),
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
                                .height(40.dp)
                                .then(if (focused) Modifier.focusGlow(RoundedCornerShape(10.dp)) else Modifier.background(Palette.Panel.copy(alpha = 0f), RoundedCornerShape(10.dp)))
                                .padding(horizontal = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                "${nc.number}",
                                color = if (focused) Palette.OnFocus else if (playing) Palette.Accent else Palette.TextSoft,
                                fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                                textAlign = TextAlign.End, modifier = Modifier.width(40.dp),
                            )
                            Spacer(Modifier.width(14.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    nc.channel.name,
                                    color = if (focused) Palette.OnFocus else Palette.Text,
                                    fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    nc.channel.group,
                                    color = if (focused) Palette.OnFocus else Palette.TextMuted,
                                    fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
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
