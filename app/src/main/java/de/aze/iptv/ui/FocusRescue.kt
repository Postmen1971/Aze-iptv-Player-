package de.aze.iptv.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties

/** Ein Knopf/eine Zeile ([Focusable]) als Ziel für „zurück an dieselbe Stelle“ */
class FocusSpot {
    val req = androidx.compose.ui.focus.FocusRequester()
    var name: String? = null
    /** Seite, zu der er gehört (nur wo [LocalFocusArea] gesetzt ist) und seine Lage darin */
    var area: FocusArea? = null
    var x = 0f
    var y = 0f
    var w = 0f
    var h = 0f
}

/** Seite, die sich die Markierung merkt; [origin] = ihr Inhalt (Lage unabhängig vom Blättern) */
class FocusArea { var origin: androidx.compose.ui.layout.LayoutCoordinates? = null }
internal val LocalFocusArea = androidx.compose.runtime.staticCompositionLocalOf<FocusArea?> { null }

/**
 * Seite über einer anderen (PIN, Senderliste bearbeiten …): Pfeiltasten bleiben darin, und nach dem Schließen steht die
 * Markierung wieder genau dort, wo sie vorher war (Aziz 23.12.: „immer wieder an der gleichen Stelle landen“).
 */
@androidx.compose.runtime.Composable
internal fun ReturnFocus(back: Boolean = true, content: @androidx.compose.runtime.Composable () -> Unit) {
    val trail = androidx.compose.runtime.remember { FocusRescue.trail() }
    val level = androidx.compose.runtime.remember { intArrayOf(0) }
    androidx.compose.runtime.DisposableEffect(Unit) {
        FocusRescue.covers++
        level[0] = FocusRescue.covers
        onDispose {
            FocusRescue.covers--
            if (back && !Device.isTouch) {
                val h = android.os.Handler(android.os.Looper.getMainLooper())
                // erst wenn die Seite weg ist und die darunter wieder gezeichnet hat; einmal nachfassen
                val go = { again: Boolean ->
                    // inzwischen liegt schon die nächste Seite darüber (PIN → Senderliste): die behält die Markierung
                    if (FocusRescue.covers >= level[0]) true
                    else if (again && FocusRescue.anyFocused) true
                    else FocusRescue.giveBack(trail)
                }
                h.postDelayed({ if (!go(false)) h.postDelayed({ go(true) }, 250) }, 60)
            }
        }
    }
    androidx.compose.foundation.layout.Box(
        androidx.compose.ui.Modifier
            .then(FullSize)
            .stayInside(),
    ) { content() }
}
private val FullSize = androidx.compose.ui.Modifier.fillMaxSize()

/** Pfeiltasten verlassen diese Seite nicht (darunter liegt noch eine andere) */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
internal fun androidx.compose.ui.Modifier.stayInside(): androidx.compose.ui.Modifier = this
    .focusProperties {
        exit = { d ->
            if (d == FocusDirection.Up || d == FocusDirection.Down || d == FocusDirection.Left || d == FocusDirection.Right ||
                d == FocusDirection.Next || d == FocusDirection.Previous
            ) FocusRequester.Cancel else FocusRequester.Default
        }
    }
    .focusGroup()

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
    fun gained(token: Any) { focusedNow.add(token); (token as? FocusSpot)?.let { remember(it) } }
    fun released(token: Any) { focusedNow.remove(token) }

    // ---- Zurück an dieselbe Stelle (Aziz 23.12.) ----
    /** so viele Seiten liegen gerade übereinander ([ReturnFocus]) */
    var covers = 0
    private val alive = HashSet<FocusSpot>()
    /** zuletzt markierte Knöpfe/Zeilen (neueste hinten) mit der Aufschrift von damals */
    private val history = ArrayDeque<Pair<FocusSpot, String?>>()
    fun attached(s: FocusSpot) { alive.add(s) }
    fun detached(s: FocusSpot) { alive.remove(s); focusedNow.remove(s) }
    private fun remember(s: FocusSpot) {
        history.removeAll { it.first === s }
        history.addLast(s to s.name)
        while (history.size > 24) history.removeFirst()
    }
    /** was gerade markiert ist bzw. zuletzt markiert war, neuestes zuerst – beim Öffnen einer Seite darüber merken */
    fun trail(): List<Pair<FocusSpot, String?>> = history.asReversed().toList()
    /** Seite darüber ist zu: Markierung dorthin, wo sie vorher war (sonst auf den Eintrag mit derselben Aufschrift) */
    fun giveBack(trail: List<Pair<FocusSpot, String?>>): Boolean {
        for ((s, name) in trail) {
            val t = when {
                s in alive && s.name == name -> s
                name != null -> alive.firstOrNull { it.name == name } ?: s.takeIf { it in alive }
                else -> s.takeIf { it in alive }
            } ?: continue
            if (runCatching { t.req.requestFocus() }.isSuccess) { gaveBackAt = android.os.SystemClock.uptimeMillis(); qaLog("ZURUECK_STELLE ${t.name}"); return true }
        }
        return false
    }
    fun isThere(s: FocusSpot) = s in alive
    /** steht links von [s] in derselben Zeile noch etwas? (sonst sucht Compose schräg nach oben oder unten) */
    fun hasLeft(s: FocusSpot): Boolean = alive.any { o ->
        o !== s && o.area === s.area && o.x + o.w <= s.x + 2f && o.y < s.y + s.h * 0.75f && o.y + o.h > s.y + s.h * 0.25f
    }
    /** wann zuletzt eine Markierung zurückgegeben wurde */
    var gaveBackAt = 0L
        private set
    /** was auf dieser Seite gerade markiert ist */
    fun current(area: Any): FocusSpot? = focusedNow.firstOrNull { it is FocusSpot && it.area === area } as FocusSpot?
    /** nächster noch vorhandener Eintrag derselben Seite ([area]) zu der Stelle, an der zuletzt etwas markiert war */
    fun nearest(area: Any): FocusSpot? {
        val last = history.lastOrNull { it.first.area === area }?.first ?: return null
        if (last in alive) return last
        return alive.filter { it.area === area }.minByOrNull { kotlin.math.abs(it.y - last.y) * 3 + kotlin.math.abs(it.x - last.x) }
    }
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
