package de.aze.iptv.ui

import androidx.compose.foundation.focusGroup
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import kotlinx.coroutines.launch

/**
 * Rundlauf (Aziz 12.12.: „wenn er unten angekommen ist, soll er wieder oben anfangen – überall“):
 * ▼ auf dem untersten Eintrag einer Liste → oberster, ▲ auf dem obersten → unterster.
 *
 * Für ganze Listen/Spalten ohne eigene ▲▼-Behandlung der Zeilen. Funktioniert so: ▲/▼ bewegt die Markierung selbst
 * (dasselbe wie sonst); geht es in die Richtung nicht weiter (Rand der Liste), wird an den Anfang bzw. das Ende
 * gerollt und die Markierung dort gesetzt. Gehaltene Taste läuft nicht über den Rand (sonst springt man beim
 * Scrollen ungewollt). [toStart]/[toEnd] rollen die Liste (z. B. `state.scrollToItem(0)`).
 */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
internal fun Modifier.wrapFocus(
    tag: String,
    toStart: suspend () -> Unit,
    toEnd: suspend () -> Unit,
    /** Wenn gesetzt: letzten Eintrag direkt markieren (statt sich von oben hinunterzuhangeln – nötig, wo das
     *  Markieren eines Eintrags etwas auslöst, z. B. Kategorie wechseln). true = geklappt. */
    focusEnd: (() -> Boolean)? = null,
    focusStart: (() -> Boolean)? = null,
    /** ◀ aus der Liste hinaus führt genau hierhin (statt zum zufällig nächsten Eintrag auf gleicher Höhe) */
    exitLeft: FocusRequester? = null,
): Modifier = composed {
    val fm = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val group = remember { FocusRequester() }
    this
        .onPreviewKeyEvent { e ->
            if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            val down = e.key == Key.DirectionDown
            if (!down && e.key != Key.DirectionUp) return@onPreviewKeyEvent false
            if (fm.moveFocus(if (down) FocusDirection.Down else FocusDirection.Up)) return@onPreviewKeyEvent true
            if (e.nativeKeyEvent.repeatCount > 0) return@onPreviewKeyEvent true
            scope.launch {
                runCatching { if (down) toStart() else toEnd() }
                withFrameNanos { }
                withFrameNanos { }
                // Gruppe markieren = erster sichtbarer Eintrag; nach unten: von dort bis zum letzten weiter
                val direct = if (down) focusStart else focusEnd
                if (direct != null) {
                    var ok = false
                    for (i in 0 until 6) { if (runCatching { direct() }.getOrDefault(false)) { ok = true; break }; withFrameNanos { } }
                    if (ok) { qaLog("RUNDLAUF $tag ${if (down) "oben" else "unten"}"); return@launch }
                }
                if (runCatching { group.requestFocus() }.isFailure) return@launch
                if (!down) {
                    withFrameNanos { }
                    for (i in 0 until 80) if (!fm.moveFocus(FocusDirection.Down)) break
                }
                qaLog("RUNDLAUF $tag ${if (down) "oben" else "unten"}")
            }
            true
        }
        .focusRequester(group)
        // ▲▼ verlassen die Liste nicht seitwärts (z. B. aus der rechten Einstellungs-Seite in die linke Leiste) –
        // am Rand gilt stattdessen der Rundlauf
        .focusProperties {
            exit = { d -> if (d == FocusDirection.Up || d == FocusDirection.Down) FocusRequester.Cancel else if (d == FocusDirection.Left && exitLeft != null) exitLeft else FocusRequester.Default }
        }
        .focusGroup()
}
