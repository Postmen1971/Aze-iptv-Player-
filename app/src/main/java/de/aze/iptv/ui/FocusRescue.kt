package de.aze.iptv.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue

/**
 * Markierung retten (Durcheinander-Test 03.12.): Nach wilden Tastenfolgen kam es vor, dass Pfeiltasten und OK
 * nirgends ankamen, bis man einmal Zurück drückte. MainActivity zählt Pfeil-/OK-Tasten, die niemand annimmt –
 * dreimal innerhalb von 3 s (am Listenende einmal ins Leere drücken ist normal), dann [tick]++. Jeder Bildschirm setzt daraufhin die Markierung auf seine Grundstellung
 * (Senderliste: laufender Sender, Filme: Kategorie/Cover, Einstellungen: Bereich …).
 */
object FocusRescue {
    var tick by mutableIntStateOf(0)
        private set

    private var lostAt = 0L
    private var lost = 0

    /** Taste kam nicht an (kein markiertes Element nahm sie) */
    fun keyLost() {
        val now = android.os.SystemClock.uptimeMillis()
        lost = if (now - lostAt < 3_000) lost + 1 else 1
        lostAt = now
        if (lost >= 3) {
            lost = 0
            tick++
            qaLog("FOKUS_RETTUNG $tick")
        }
    }
}
