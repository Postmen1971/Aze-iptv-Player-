package de.aze.iptv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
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
import androidx.compose.material3.Text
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
    val now = System.currentTimeMillis()
    val pr = remember(cur.channel.key) { app.epg.now(cur.channel, now) }
    val next = remember(cur.channel.key) { app.epg.next(cur.channel, now) }
    var detail by remember { mutableStateOf<ProgrammeDetail?>(null) }
    var loaded by remember { mutableStateOf(false) }
    LaunchedEffect(cur.channel.key) {
        detail = pr?.let { runCatching { app.programmeDetail(cur.channel, it) }.getOrNull() }
        loaded = true
        qaLog("SENDUNG_INFO ${cur.channel.name} · ${pr?.title ?: "ohne Programm"} · ${if (detail?.desc.isNullOrEmpty()) "ohne Beschreibung" else "mit Beschreibung"}")
    }
    val hm = remember { java.text.SimpleDateFormat("HH:mm", java.util.Locale.GERMANY) }
    val scroll = rememberScrollState()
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
                    .windowCard(Tints.Orange)
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                WindowHeader(
                    LineIcon.EPG, Tints.Orange,
                    title = pr?.title ?: "Keine Programmdaten",
                    kicker = "${cur.number}  ${cur.channel.name}",
                    sub = pr?.let { "${hm.format(it.start)} – ${hm.format(it.stop)} · noch ${((it.stop - now) / 60_000).coerceAtLeast(0)} min" },
                )
                pr?.let { p ->
                    val bar = androidx.compose.foundation.shape.RoundedCornerShape(2.dp)
                    Box(Modifier.fillMaxWidth().height(4.dp).background(Palette.Line, bar)) {
                        Box(Modifier.fillMaxWidth(p.progress(now)).height(4.dp).background(Tints.Orange, bar))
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
                        .focusRequester(focus)
                        .focusable()
                        .onPreviewKeyEvent { e ->
                            if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                            when (e.key) {
                                Key.DirectionDown -> { scope.launch { scroll.animateScrollBy(140f) }; true }
                                Key.DirectionUp -> { scope.launch { scroll.animateScrollBy(-140f) }; true }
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
                Text(if (scroll.maxValue > 0) "▲▼ blättern · Zurück schließt" else "Zurück schließt", color = Palette.TextMuted, fontSize = Type.Small)
            }
        }
    }
}

private suspend fun androidx.compose.foundation.ScrollState.animateScrollBy(px: Float) {
    animateScrollTo((value + px.toInt()).coerceIn(0, maxValue))
}
