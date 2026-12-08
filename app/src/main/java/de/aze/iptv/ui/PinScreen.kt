package de.aze.iptv.ui

import android.view.KeyEvent as AndroidKeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * PIN-Eingabe: Zifferntasten der Fernbedienung oder Tastenfeld (Steuerkreuz/Touch).
 * onEntered gibt false zurück, wenn die PIN falsch ist.
 */
@Composable
fun PinScreen(
    title: String,
    hint: String? = null,
    onEntered: (String) -> Boolean,
    onCancel: () -> Unit,
) {
    BackHandler(onBack = onCancel)
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    val firstKey = remember { FocusRequester() }
    val rescueTick = FocusRescue.tick
    LaunchedEffect(rescueTick) { if (rescueTick > 0) runCatching { firstKey.requestFocus() } }

    LaunchedEffect(Unit) {
        withFrameNanos { }
        runCatching { firstKey.requestFocus() }
    }

    fun add(d: String) {
        if (pin.length >= 4) return
        pin += d
        error = null
        if (pin.length == 4) {
            if (!onEntered(pin)) {
                error = "Falsche PIN"
                pin = ""
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .glowScreen()
            .onKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onKeyEvent false
                val code = e.nativeKeyEvent.keyCode
                when (code) {
                    in AndroidKeyEvent.KEYCODE_0..AndroidKeyEvent.KEYCODE_9 -> {
                        add((code - AndroidKeyEvent.KEYCODE_0).toString()); true
                    }
                    in AndroidKeyEvent.KEYCODE_NUMPAD_0..AndroidKeyEvent.KEYCODE_NUMPAD_9 -> {
                        add((code - AndroidKeyEvent.KEYCODE_NUMPAD_0).toString()); true
                    }
                    AndroidKeyEvent.KEYCODE_DEL -> {
                        pin = pin.dropLast(1); true
                    }
                    else -> false
                }
            }
            .focusable(),
        contentAlignment = Alignment.Center,
    ) {
        // niedrige Bildschirme (Handy quer): kompakter und scrollbar – sonst lag die untere Tastenreihe (0) außerhalb
        val low = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp < 520
        Column(
            modifier = Modifier.verticalScroll(rememberScrollState()).padding(vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(if (low) 8.dp else 18.dp),
        ) {
            // Aziz 08.12.: im neuen Look – Schloss im Farbkreis, Tasten als Karten mit Farbschimmer
            if (!low) IconDisc(LineIcon.LOCK, PIN_TINT, 56.dp)
            Text(title, color = Palette.Text, fontSize = if (low) 20.sp else 26.sp, fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                repeat(4) { i ->
                    Box(
                        modifier = Modifier
                            .size(18.dp)
                            .background(if (i < pin.length) PIN_TINT else Palette.Line, CircleShape)
                            .border(1.dp, if (i < pin.length) Color.White.copy(alpha = 0.7f) else Color.Transparent, CircleShape),
                    )
                }
            }
            Text(error ?: hint ?: " ", color = if (error != null) Palette.Error else Palette.TextMuted, fontSize = 15.sp)

            val rows = listOf(listOf("1", "2", "3"), listOf("4", "5", "6"), listOf("7", "8", "9"), listOf("←", "0", "✕"))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                rows.forEachIndexed { r, row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEachIndexed { c, label ->
                            Focusable(
                                modifier = if (r == 0 && c == 0) Modifier.focusRequester(firstKey) else Modifier,
                                qaName = "PIN $label",
                                onClick = {
                                    when (label) {
                                        "←" -> pin = pin.dropLast(1)
                                        "✕" -> onCancel()
                                        else -> add(label)
                                    }
                                },
                            ) { focused ->
                                Box(
                                    modifier = Modifier
                                        .size(width = 76.dp, height = if (low) 44.dp else 56.dp)
                                        .focusGrow(focused, 0.05f)
                                        .glowCard(if (label == "✕") Tints.Grey else PIN_TINT, focused, RoundedCornerShape(14.dp), strength = 0.8f),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (label == "✕" || label == "←") {
                                        LineIconView(if (label == "✕") LineIcon.CLOSE else LineIcon.LEFT, Palette.Text, size = 22.dp, weight = 2f)
                                    } else Text(
                                        label,
                                        color = Palette.Text,
                                        fontSize = 22.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Farbe der PIN-Abfrage – wie „Mit PIN sperren“ in den Sender-/Gruppen-Fenstern */
private val PIN_TINT get() = Tints.Rose
