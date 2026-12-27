package de.aze.iptv.ui

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Choreographer
import de.aze.iptv.data.HangLog
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay

/**
 * Bedienung hat Vorrang (Aziz 27.12.: „mein Hauptaugenmerk ist, dass die App schnell zu steuern ist“).
 *  - Hintergrund-Arbeit (Cover-Vorrat, Vorladen, TMDB, Ähnliche) wartet mit [quiet], solange Tasten oder Finger aktiv sind,
 *    und rechnet auf [low] mit niedriger Priorität.
 *  - Misst je Seite, wie lange es vom Tastendruck bis zum fertigen Bild dauert → Zeile „BEDIENUNG …“ im Protokoll.
 */
object Steer {
    private const val QUIET_MS = 1_500L
    @Volatile private var last = -10_000L

    val busy: Boolean get() = SystemClock.uptimeMillis() - last < QUIET_MS

    fun touched() { last = SystemClock.uptimeMillis() }

    /** erst weitermachen, wenn 1,5 s niemand gedrückt oder gewischt hat */
    suspend fun quiet() { while (busy) delay(250) }

    /** zwei Threads mit niedriger Priorität für Rechenarbeit, die warten kann */
    val low by lazy {
        java.util.concurrent.Executors.newFixedThreadPool(2) { r ->
            Thread({ runCatching { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND) }; r.run() }, "nebenher")
                .apply { isDaemon = true; priority = Thread.MIN_PRIORITY }
        }.asCoroutineDispatcher()
    }

    /**
     * Für Rechenarbeit, auf die man wartet („Entdecken“ einlesen): alle Kerne bis auf einen, aber eine Stufe unter der
     * Bedienung – Tasten kommen dazwischen.
     */
    val work by lazy {
        java.util.concurrent.Executors.newFixedThreadPool((Runtime.getRuntime().availableProcessors() - 1).coerceIn(1, 4)) { r ->
            Thread({ runCatching { android.os.Process.setThreadPriority(4) }; r.run() }, "rechnen").apply { isDaemon = true }
        }.asCoroutineDispatcher()
    }

    // ---- Messen (nur Haupt-Thread) ----
    private val main by lazy { Handler(Looper.getMainLooper()) }
    private val times = ArrayList<Long>()
    private var lastGood = -600_000L

    /** Seite, auf der gerade gedrückt wird */
    var place = "Fernsehen"
        set(v) { if (v != field) { flush(8); field = v; times.clear() } }

    /** nach einem Tastendruck: Zeit von [eventTime] bis das nächste Bild fertig gezeichnet ist */
    fun key(eventTime: Long) {
        val at = place
        Choreographer.getInstance().postFrameCallback {
            // der Rückruf kommt vor dem Zeichnen dieses Bildes – danach eingereiht = Bild fertig
            main.postAtFrontOfQueue {
                if (at != place) return@postAtFrontOfQueue
                times.add(SystemClock.uptimeMillis() - eventTime)
                if (times.size >= 40) { flush(8); times.clear() }
            }
        }
    }

    private fun flush(min: Int) {
        if (times.size < min) return
        val text = summary(times)
        val now = SystemClock.uptimeMillis()
        val slow = slow(times)
        // zähe Bedienung immer ins Protokoll, gute höchstens alle 10 Minuten (sonst wird es voll)
        if (!slow && !de.aze.iptv.BuildConfig.TEST_HOOKS && now - lastGood < 600_000) return
        if (!slow) lastGood = now
        val rt = Runtime.getRuntime()
        val line = "BEDIENUNG $place: $text · App ${(rt.totalMemory() - rt.freeMemory()) / 1_048_576} MB · frei ${de.aze.iptv.data.Ram.free()} MB" +
            (if (YtPool.waiting) " · YouTube wartet" else "") + if (slow) " · ZÄH" else ""
        if (de.aze.iptv.BuildConfig.TEST_HOOKS) qaLog(line) else HangLog.add(line)
    }

    internal fun slow(t: List<Long>): Boolean = t.sorted().let { it.isNotEmpty() && (it[it.size / 2] > 120 || it[it.size * 9 / 10] > 300) }

    internal fun summary(t: List<Long>): String {
        val s = t.sorted()
        return "${s.size} Tasten, Mitte ${s[s.size / 2]} ms, 9 von 10 unter ${s[s.size * 9 / 10]} ms, längste ${s.last()} ms"
    }
}
