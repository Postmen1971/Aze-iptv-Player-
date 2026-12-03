package de.aze.iptv.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue

/**
 * Markierung retten (Durcheinander-Test 03.12.): Nach wilden Tastenfolgen kam es vor, dass Pfeiltasten und OK
 * nirgends ankamen. MainActivity meldet Pfeil-/OK-Tasten, die niemand annimmt ([keyLost]). Zählt aber nur, wenn
 * wirklich KEIN Knopf/keine Zeile markiert ist ([anyFocused] – am Listenende ins Leere drücken ist normal und darf
 * die Markierung nicht versetzen). Zweimal innerhalb von 5 s → [tick]++, jeder Bildschirm setzt seine Grundstellung
 * (Senderliste: laufender Sender, Filme: Kategorie/Cover, Einstellungen: Bereich …).
 */
object FocusRescue {
    var tick by mutableIntStateOf(0)
        private set

    private val focusedNow = HashSet<Any>()
    private var lostAt = 0L
    private var lost = 0

    /** von [Focusable]: dieses Element hat die Markierung bekommen bzw. verloren (auch beim Verschwinden) */
    fun gained(token: Any) { focusedNow.add(token) }
    fun released(token: Any) { focusedNow.remove(token) }
    val anyFocused: Boolean get() = focusedNow.isNotEmpty()

    /** Pfeiltaste/OK kam nicht an */
    fun keyLost() {
        if (anyFocused) { lost = 0; return }
        val now = android.os.SystemClock.uptimeMillis()
        lost = if (now - lostAt < 5_000) lost + 1 else 1
        lostAt = now
        if (lost >= 2) {
            lost = 0
            tick++
            qaLog("FOKUS_RETTUNG $tick")
        }
    }
}
