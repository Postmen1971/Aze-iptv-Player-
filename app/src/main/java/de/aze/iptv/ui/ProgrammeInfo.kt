package de.aze.iptv.ui

import androidx.compose.ui.Alignment
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import de.aze.iptv.AppController
import de.aze.iptv.data.NumberedChannel
import de.aze.iptv.data.ProgrammeDetail
import kotlinx.coroutines.launch

/**
 * Sendungs-Info (Aziz 12.12.): rechts lang → Infoleiste, dort OK (kurz oder lang) → dieses Fenster mit der Beschreibung
 * der laufenden Sendung. Bleibt offen, bis Zurück gedrückt wird. ▲▼ blättern bei langem Text.
 * Die Beschreibung kommt aus der EPG-Datei auf dem Gerät und wird erst jetzt gelesen (nichts im Speicher, nichts geladen).
 */
@Composable
internal fun ProgrammeInfo(app: AppController, cur: NumberedChannel, onClose: () -> Unit) {
    val now = remember(cur.channel.key) { System.currentTimeMillis() }
    // Aziz 23.12.: ▶ = die nächste Sendung mit Beschreibung (immer weiter), ◀ = zurück bis zur laufenden
    val list = remember(cur.channel.key) { app.epg.programmes(cur.channel).orEmpty().filter { it.stop > now } }
    var idx by remember(cur.channel.key) { mutableStateOf(0) }
    val pr = list.getOrNull(idx)
    val next = list.getOrNull(idx + 1)
    fun step(d: Int) { val n = (idx + d).coerceIn(0, (list.size - 1).coerceAtLeast(0)); if (n != idx) idx = n }
    var detail by remember(cur.channel.key, idx) { mutableStateOf<ProgrammeDetail?>(null) }
    var loaded by remember(cur.channel.key, idx) { mutableStateOf(false) }
    val scroll = rememberScrollState()
    LaunchedEffect(cur.channel.key, idx) {
        scroll.scrollTo(0)
        // schnell weitergedrückt: nur die Sendung nachlesen, auf der man stehen bleibt
        if (idx > 0) kotlinx.coroutines.delay(150)
        detail = pr?.let { runCatching { app.programmeDetail(cur.channel, it) }.getOrNull() }
        loaded = true
        qaLog("SENDUNG_INFO ${cur.channel.name} · ${pr?.title ?: "ohne Programm"} · ${if (detail?.desc.isNullOrEmpty()) "ohne Beschreibung" else "mit Beschreibung"}")
    }
    val hm = remember { java.text.SimpleDateFormat("HH:mm", java.util.Locale.GERMANY) }
    val dm = remember { java.text.SimpleDateFormat("dd.MM.", java.util.Locale.GERMANY) }
    val scope = rememberCoroutineScope()
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { repeat(10) { if (runCatching { focus.requestFocus() }.isSuccess) return@LaunchedEffect; kotlinx.coroutines.delay(30) } }
    val cfg = androidx.compose.ui.platform.LocalConfiguration.current
    Dialog(onDismissRequest = { qaLog("SENDUNG_INFO zu"); onClose() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        WindowLook(Tints.Orange) {
            Column(
                Modifier
                    .widthIn(max = minOf(720, cfg.screenWidthDp - 32).dp)
                    .heightIn(max = (cfg.screenHeightDp - 32).dp)
                    .popIn()
                    .windowCard(Tints.Orange)
                    // Handy/Tablet (Aziz 24.12.): nach links wischen = nächste Sendung, nach rechts = vorige
                    .then(
                        if (!Device.isTouch) Modifier else Modifier.pointerInput(cur.channel.key) {
                            var dx = 0f
                            detectHorizontalDragGestures(
                                onDragStart = { dx = 0f },
                                onDragEnd = { if (dx < -48.dp.toPx()) step(1) else if (dx > 48.dp.toPx()) step(-1) },
                            ) { change, amount -> dx += amount; change.consume() }
                        },
                    )
                    .padding(if (cfg.screenWidthDp < 600 || cfg.screenHeightDp < 480) 16.dp else 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(verticalAlignment = Alignment.Top) { Box(Modifier.weight(1f)) { WindowHeader(
                    LineIcon.EPG, Tints.Orange,
                    title = pr?.title ?: "Keine Programmdaten",
                    kicker = "${cur.number}  ${cur.channel.name}",
                    sub = pr?.let {
                        val span = "${hm.format(it.start)} – ${hm.format(it.stop)}"
                        val wait = (it.start - now) / 60_000
                        when {
                            it.start <= now -> "$span · noch ${((it.stop - now) / 60_000).coerceAtLeast(0)} min"
                            wait < 90 -> "$span · beginnt in ${wait + 1} min"
                            dm.format(it.start) == dm.format(now) -> span
                            else -> "${dm.format(it.start)} · $span"
                        }
                    },
                ) }; CloseX { qaLog("SENDUNG_INFO zu"); onClose() } }
                pr?.let { p ->
                    val bar = androidx.compose.foundation.shape.RoundedCornerShape(2.dp)
                    Box(Modifier.fillMaxWidth().height(4.dp).background(Palette.Line, bar)) {
                        Box(Modifier.fillMaxWidth(if (p.start <= now) p.progress(now) else 0f).height(4.dp).background(Tints.Orange, bar))
                    }
                }
                val d = detail
                val facts = listOfNotNull(
                    d?.subTitle?.takeIf { it.isNotBlank() },
                    d?.category?.takeIf { it.isNotBlank() },
                    d?.year?.takeIf { it.isNotBlank() },
                ).joinToString(" · ")
                if (facts.isNotEmpty()) Text(facts, color = Palette.Running, fontSize = Type.Label, fontWeight = Type.Medium)
                Box(
                    Modifier
                        .weight(1f, fill = false)
                        // Fenster wird beim Weiterschalten nicht ständig kleiner und größer
                        .heightIn(min = 120.dp)
                        .focusRequester(focus)
                        .focusable()
                        .onPreviewKeyEvent { e ->
                            if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                            when (e.key) {
                                Key.DirectionDown -> { scope.launch { scroll.animateScrollBy(140f) }; true }
                                Key.DirectionUp -> { scope.launch { scroll.animateScrollBy(-140f) }; true }
                                Key.DirectionRight -> { step(1); true }
                                Key.DirectionLeft -> { step(-1); true }
                                // alles andere außer Zurück tut nichts (Fenster bleibt offen, bis Zurück)
                                Key.Back -> false
                                else -> true
                            }
                        }
                        .verticalScroll(scroll),
                ) {
                    Text(
                        when {
                            !loaded -> "…"
                            !d?.desc.isNullOrBlank() -> d!!.desc
                            pr == null -> "Für diesen Sender gibt es keine Programmdaten."
                            else -> "Der Sender liefert zu dieser Sendung keine Beschreibung."
                        },
                        color = Palette.Text, fontSize = 16.sp, lineHeight = 23.sp,
                        modifier = Modifier.qaPos("SENDUNG_TEXT"),
                    )
                }
                next?.let { n ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
                        Text("Danach ${hm.format(n.start)}", color = Palette.TextMuted, fontSize = Type.Label)
                        Text(n.title, color = Palette.TextSoft, fontSize = Type.Label, maxLines = 1)
                    }
                }
                if (Device.isTouch && list.size > 1) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (idx > 0) TvButton("Vorherige Sendung", onClick = { step(-1) })
                    if (next != null) TvButton("Nächste Sendung", onClick = { step(1) })
                }
                val keys = !Device.isTouch && list.size > 1
                if (!Device.isTouch) Text(
                    when {
                        keys && scroll.maxValue > 0 -> "◀ ▶ andere Sendung · ▲▼ blättern · Zurück schließt"
                        keys -> "◀ ▶ andere Sendung · Zurück schließt"
                        scroll.maxValue > 0 -> "▲▼ blättern · Zurück schließt"
                        else -> "Zurück schließt"
                    }, color = Palette.TextMuted, fontSize = Type.Small)
            }
        }
    }
}

private suspend fun androidx.compose.foundation.ScrollState.animateScrollBy(px: Float) {
    animateScrollTo((value + px.toInt()).coerceIn(0, maxValue))
}
