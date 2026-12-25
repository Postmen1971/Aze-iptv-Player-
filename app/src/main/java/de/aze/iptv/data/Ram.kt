package de.aze.iptv.data

import android.app.ActivityManager
import android.content.Context

/**
 * Freier Arbeitsspeicher des Geräts (Aziz 25.12.: Android hat die App beim Öffnen von „Entdecken“ beendet). Vor großen
 * Aufgaben fragen; ist wenig frei, Zwischenspeicher leeren – alles davon liegt auch auf dem Gerät und kommt von selbst wieder.
 */
object Ram {
    private var am: ActivityManager? = null
    private var ctx: Context? = null

    fun init(context: Context) {
        ctx = context.applicationContext
        am = context.applicationContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
    }

    private fun info() = runCatching { am?.let { a -> ActivityManager.MemoryInfo().also { a.getMemoryInfo(it) } } }.getOrNull()

    /** MB frei (-1 = unbekannt) */
    fun free(): Long = info()?.let { it.availMem / MB } ?: -1

    /** Ab hier beendet Android bald Apps: unter der Schwelle des Systems plus dem, was das Einlesen braucht */
    fun tight(): Boolean = info()?.let { tight(it.availMem / MB, it.threshold / MB, it.lowMemory) } ?: false

    internal fun tight(free: Long, threshold: Long, low: Boolean) = low || free < threshold + NEED

    fun makeRoom() {
        runCatching { ctx?.let { coil.Coil.imageLoader(it).memoryCache?.clear() } }
        runCatching { XtreamVod.trimMemory() }
        de.aze.iptv.ui.YtPool.clear("Speicher knapp")
    }

    private const val MB = 1024L * 1024
    /** so viel braucht das Einlesen großer Film-Listen etwa (MB) */
    private const val NEED = 400L
}
