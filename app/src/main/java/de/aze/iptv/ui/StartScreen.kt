package de.aze.iptv.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.aze.iptv.AppController

/**
 * Startauswahl (Aziz 02.12., Einstellungen → Startbildschirm → „Erst die Auswahl“): Live-TV, Filme oder Serien.
 * Hier läuft noch kein Sender – Live-TV startet erst, wenn man es wählt. Quer: drei Kacheln nebeneinander,
 * hochkant (Handy/Tablet): untereinander. Zurück = App beenden (das ist die Startseite).
 */
@Composable
fun StartChooser(
    app: AppController,
    onLive: () -> Unit,
    onVod: (series: Boolean) -> Unit,
    onSettings: () -> Unit,
    onQuit: () -> Unit,
) {
    BackHandler(onBack = onQuit)
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        qaLog("START_AUSWAHL zeigt")
        withFrameNanos { }
        runCatching { first.requestFocus() }
    }
    // zuletzt gesehener Sender (nie ein Erwachsenen-Sender: dann wählt die App beim Start gar keinen, siehe waitForChoice)
    val lastName = app.current?.channel?.name
    BoxWithConstraints(Modifier.fillMaxSize().background(Palette.ScreenBrush)) {
        val portrait = maxHeight > maxWidth
        // außerhalb der Column ablesen (darin ist BoxWithConstraints nicht mehr der Empfänger)
        val boxHeight = maxHeight
        val side = if (portrait) 20.dp else 48.dp
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = side, vertical = if (portrait) 28.dp else 30.dp),
            verticalArrangement = Arrangement.spacedBy(if (portrait) 16.dp else 20.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                AzeLogo(40.dp)
                Column {
                    Text("Aze-IPTV", color = Palette.Text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    AzeClock(13.sp)
                }
            }
            Text(
                "Was möchtest du schauen?", color = Palette.Text, fontSize = if (portrait) 24.sp else 28.sp,
                fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = if (portrait) 8.dp else 12.dp),
            )
            val tiles: List<Triple<String, String, LineIcon>> = listOf(
                Triple("Live-TV", lastName?.let { "Weiter mit $it" } ?: "Sender und Gruppen", LineIcon.TV),
                Triple("Filme", "Kategorien, Suche, Weiterschauen", LineIcon.MOVIE),
                Triple("Serien", "Staffeln und Folgen", LineIcon.SERIES),
            )
            val actions = listOf(onLive, { onVod(false) }, { onVod(true) })
            if (portrait) {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    tiles.forEachIndexed { i, (title, sub, icon) ->
                        StartTile(
                            title, sub, icon, wide = true,
                            modifier = Modifier.fillMaxWidth().height(112.dp).then(if (i == 0) Modifier.focusRequester(first) else Modifier),
                            onClick = { qaLog("START_AUSWAHL $title"); actions[i]() },
                        )
                    }
                }
            } else {
                // Höhe der Kacheln aus der Bildschirmhöhe (Fernseher ~516 dp, Handy quer ~360 dp)
                val h = (boxHeight * 0.42f).coerceIn(150.dp, 260.dp)
                Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                    tiles.forEachIndexed { i, (title, sub, icon) ->
                        StartTile(
                            title, sub, icon, wide = false,
                            modifier = Modifier.weight(1f).height(h).then(if (i == 0) Modifier.focusRequester(first) else Modifier),
                            onClick = { qaLog("START_AUSWAHL $title"); actions[i]() },
                        )
                    }
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.padding(top = 4.dp),
            ) {
                TvButton("Einstellungen", icon = LineIcon.SETTINGS, onClick = onSettings)
                if (!portrait) {
                    Text(
                        "Ändern unter Einstellungen → Startbildschirm",
                        color = Palette.TextMuted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (portrait) Text("Ändern unter Einstellungen → Startbildschirm", color = Palette.TextMuted, fontSize = 13.sp)
        }
    }
}

@Composable
private fun StartTile(title: String, sub: String, icon: LineIcon, wide: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Focusable(modifier = modifier, onClick = onClick, qaName = "START $title") { focused ->
        val shape = RoundedCornerShape(Palette.radius + 8.dp)
        val fg = if (focused) Palette.OnAccent else Palette.Text
        val soft = if (focused) Palette.OnAccent.copy(alpha = 0.8f) else Palette.TextMuted
        val box = Modifier
            .fillMaxSize()
            .background(if (focused) Palette.Accent else Palette.Panel, shape)
            .border(1.dp, if (focused) Palette.Accent else Palette.Text.copy(alpha = 0.08f), shape)
        if (wide) {
            Row(
                box.padding(horizontal = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                LineIconView(icon, color = if (focused) Palette.OnAccent else Palette.Highlight, size = 40.dp)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(title, color = fg, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    Text(sub, color = soft, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        } else {
            Column(box.padding(22.dp), verticalArrangement = Arrangement.SpaceBetween) {
                LineIconView(icon, color = if (focused) Palette.OnAccent else Palette.Highlight, size = 46.dp)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(title, color = fg, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                    Text(sub, color = soft, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}
