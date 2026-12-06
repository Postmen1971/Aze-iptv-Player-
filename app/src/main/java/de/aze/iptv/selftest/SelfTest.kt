package de.aze.iptv.selftest

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import de.aze.iptv.AppController
import de.aze.iptv.BuildConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.lang.ref.WeakReference
import kotlin.coroutines.resume

/**
 * Selbsttest (Aziz 03.12.) – nur in der eigenen App „Aze-Selbsttest“ (`BuildConfig.SELFTEST`). Prüft auf dem echten
 * Gerät mit den echten Playlists: Umschalten (Zeit bis Bild), schnelles Durchzappen, Dauerlauf (Lücken, Wächter),
 * Bedienung mit zufälligen Tasten, Hänger der Oberfläche, Speicher, Ruckeln, Ton/Decoder/Auflösung/Hz und Gerät.
 * Am Ende ein Ampel-Bericht + Bildschirmfotos auf dpaste.org (Link für Claude). Keine Adressen, Logins oder Passwörter.
 *
 * In der normalen App ist [events] immer null – der Aufruf in `qaLog` kostet dort nichts, der Rest wird nie benutzt.
 */
object SelfTest {
    /** Empfänger aller qaLog-Meldungen, solange ein Selbsttest läuft */
    @Volatile var events: ((String) -> Unit)? = null

    /** Wege durch die App (setzt MainActivity) */
    interface Nav { fun live(); fun settings(); fun vod(series: Boolean) }
    var nav: Nav? = null
    var activity: WeakReference<Activity>? = null

    /** Während der Zufallstasten: Einstellungen, Filme/Serien und App-Ende gesperrt (nichts darf gelöscht werden) */
    @Volatile var blockNav = false

    enum class Mode(val title: String, val zaps: Int, val longRunMin: Int, val keys: Int) {
        KURZ("kurz", 15, 5, 120),
        LANG("lang", 30, 30, 250),
        EMU("Emulator", 6, 1, 60),
    }

    class Light(val color: Int, val title: String, val text: String) // 0 grün, 1 gelb, 2 rot, 3 nur Info

    var running by mutableStateOf(false); private set
    var phase by mutableStateOf(""); private set
    var progress by mutableStateOf(0f); private set
    var link by mutableStateOf<String?>(null); private set
    var lights by mutableStateOf<List<Light>>(emptyList()); private set
    var status by mutableStateOf<String?>(null); private set
    /** Fotos werden gerade gemacht – Laufband ausblenden */
    var shooting by mutableStateOf(false); private set

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var job: Job? = null
    private var lastReport: String? = null
    private var lastShots: List<Pair<String, ByteArray>> = emptyList()
    private var lastPhotosLink: String? = null

    // ---------------- Aufzeichnung ----------------
    private class Ev(val t: Long, val msg: String)
    private val log = ArrayList<Ev>()
    private fun mark(): Int = synchronized(log) { log.size }
    private fun since(m: Int): List<String> = synchronized(log) { log.subList(m.coerceAtMost(log.size), log.size).map { it.msg } }
    private fun sinceEv(m: Int): List<Ev> = synchronized(log) { ArrayList(log.subList(m.coerceAtMost(log.size), log.size)) }

    fun cancel(reason: String) {
        if (!running) return
        job?.cancel()
        finish()
        status = "Abgebrochen: $reason"
    }

    private fun finish() {
        events = null
        blockNav = false
        running = false
        shooting = false
    }

    fun start(app: AppController, context: Context, mode: Mode) {
        if (running) return
        running = true; link = null; lights = emptyList(); status = null; progress = 0f
        synchronized(log) { log.clear() }
        events = { m -> synchronized(log) { if (log.size < 50_000) log.add(Ev(SystemClock.elapsedRealtime(), m)) } }
        job = scope.launch {
            try {
                run(app, context.applicationContext, mode)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Throwable) {
                status = "Selbsttest abgebrochen: ${e.javaClass.simpleName} ${e.message.orEmpty()}"
                de.aze.iptv.ui.qaLog("SELBSTTEST_FEHLER ${e.javaClass.simpleName} ${e.message}")
            } finally {
                finish()
            }
        }
    }

    /** Bericht erneut hochladen (z. B. nach Netzfehler) */
    fun retryUpload() {
        val r = lastReport ?: return
        scope.launch { upload(r, lastShots) }
    }

    // Aziz 06.12.: Der Link stand ganz unten und war mit der Fernbedienung nicht erreichbar; nach einem Update war er
    // dann weg (nur im Speicher). Jetzt: Link wird gemerkt, und der auf dem Gerät gespeicherte Bericht lässt sich
    // jederzeit nochmal hochladen (die Datei bleibt bei Updates erhalten, nur Deinstallieren löscht sie).
    /** Zeit des zuletzt gemerkten Links (0 = keiner) */
    var linkAt by mutableStateOf(0L); private set

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("selbsttest", Context.MODE_PRIVATE)

    /** Gemerkten Link nach einem Neustart/Update wieder anzeigen */
    fun restore(ctx: Context) {
        if (running || link != null) return
        val p = prefs(ctx)
        p.getString("link", null)?.let { link = it; linkAt = p.getLong("linkAt", 0L) }
    }

    private fun saveLink(ctx: Context?, l: String) {
        linkAt = System.currentTimeMillis()
        ctx?.let { prefs(it).edit().putString("link", l).putLong("linkAt", linkAt).apply() }
    }

    /** Auf dem Gerät gespeicherter Bericht vom letzten Lauf (auch von einer älteren Version) */
    fun savedReport(ctx: Context): java.io.File? =
        runCatching { ctx.getExternalFilesDir("selbsttest")?.let { java.io.File(it, "bericht.txt") }?.takeIf { it.isFile && it.length() > 0 } }.getOrNull()

    /** Gespeicherten Bericht hochladen (Fotos-Link steht schon im Bericht) */
    fun uploadSaved(ctx: Context) {
        if (running) return
        val f = savedReport(ctx) ?: run { status = "Kein gespeicherter Bericht auf dem Gerät"; return }
        val app = ctx.applicationContext
        scope.launch {
            status = "Wird hochgeladen …"
            withContext(Dispatchers.IO) {
                runCatching { put(f.readText()) }
                    .onSuccess { l -> link = l; saveLink(app, l); status = null; de.aze.iptv.ui.qaLog("SELBSTTEST_LINK $l (gespeicherter Bericht)") }
                    .onFailure { status = "Hochladen hat nicht geklappt (${it.message}) – nochmal versuchen"; de.aze.iptv.ui.qaLog("SELBSTTEST_UPLOAD_FEHLER ${it.message}") }
            }
        }
    }

    // ---------------- Ablauf ----------------
    private suspend fun run(app: AppController, ctx: Context, mode: Mode) {
        val started = System.currentTimeMillis()
        val out = StringBuilder()
        val shots = ArrayList<Pair<String, ByteArray>>()
        val lights = ArrayList<Light>()
        val act = activity?.get() ?: error("keine Ansicht")
        step("Gerät wird erfasst …", 0.02f)
        val device = withContext(Dispatchers.Default) { DeviceInfo.collect(act) }
        val exitsBefore = DeviceInfo.exits(ctx)
        if (app.lineup.all.isEmpty()) {
            lights += Light(2, "Playlists", "Keine Sender – erst unter „Sichern & Wiederherstellen“ den Sicherungs-Code eingeben")
            report(out, mode, started, device, lights, emptyList(), "", exitsBefore, "")
            this.lights = lights
            status = "Keine Sender da – erst unter „Sichern & Wiederherstellen“ deinen Sicherungs-Code eingeben, dann nochmal starten."
            de.aze.iptv.ui.qaLog("SELBSTTEST_FEHLER keine Sender")
            return
        }
        val meter = FrameMeter(act).also { it.start() }
        val dog = MainWatchdog().also { it.start() }
        val mem = java.util.Collections.synchronizedList(ArrayList<Long>())
        val memJob = scope.launch(Dispatchers.Default) {
            while (true) { mem += android.os.Debug.getPss() / 1024; delay(15_000) }
        }
        try {
            // ---- 1 Fernsehen starten ----
            step("Fernsehen startet …", 0.04f)
            nav?.live()
            delay(2_500)
            if (app.current == null) app.lineup.all.firstOrNull()?.let { app.play(it) }
            waitFor("FIRST_FRAME", mark(), 20_000)
            delay(3_000)

            // ---- 2 Umschalten ----
            val zaps = ArrayList<IntArray>() // [zaptime, zaplauf, ok 1/0]
            val zapLines = StringBuilder()
            for (i in 0 until mode.zaps) {
                step("Umschalten ${i + 1} von ${mode.zaps} …", 0.05f + 0.25f * i / mode.zaps)
                val m = mark()
                key(KeyEvent.KEYCODE_CHANNEL_UP)
                delay(7_000)
                val seg = since(m)
                val zt = seg.firstOrNull { it.startsWith("ZAPTIME ") }?.split(' ')?.getOrNull(1)?.toIntOrNull() ?: -1
                val zl = seg.firstOrNull { it.startsWith("ZAPLAUF ") }?.split(' ')?.getOrNull(1)?.toIntOrNull() ?: -1
                val name = app.current?.channel?.name ?: "?"
                val errs = seg.count { it.startsWith("ERROR") || it.startsWith("LADEFEHLER") }
                val rej = seg.any { it.startsWith("ABGELEHNT ") }
                zaps += intArrayOf(zt, zl, if (zt >= 0) 1 else 0)
                zapLines.append("  ${i + 1}. ${clean(name)}: ")
                    .append(if (zt >= 0) "Bild nach $zt ms" else "KEIN BILD in 7 s")
                    .append(if (zl >= 0) " · läuft nach $zl ms" else "")
                    .append(if (errs > 0) " · Fehler $errs×" else "")
                    .append(if (rej) " · vom Anbieter abgelehnt" else "")
                    .append('\n')
            }
            val okTimes = zaps.filter { it[0] >= 0 }.map { it[0] }.sorted()
            val median = okTimes.getOrNull(okTimes.size / 2) ?: -1
            val noPic = zaps.count { it[0] < 0 }
            lights += Light(
                when { okTimes.isEmpty() -> 2; noPic > zaps.size / 3 -> 2; median > 1_500 || noPic > 0 -> 1; median > 800 -> 1; else -> 0 },
                "Umschalten",
                "Median ${if (median >= 0) "$median ms" else "–"} bis Bild · langsamster ${okTimes.lastOrNull() ?: "–"} ms · ohne Bild: $noPic von ${zaps.size}",
            )

            // ---- 3 Schnell durchzappen ----
            step("Schnell durchzappen …", 0.32f)
            val m3 = mark()
            var lastKey = 0L
            repeat(12) { lastKey = SystemClock.elapsedRealtime(); key(KeyEvent.KEYCODE_CHANNEL_UP); delay(700) }
            val pic = waitFor("FIRST_FRAME", m3, 12_000, after = lastKey)
            val fastMs = pic?.let { it - lastKey } ?: -1L
            lights += Light(
                if (pic == null) 2 else if (fastMs > 3_000) 1 else 0,
                "Schnell durchzappen",
                "12× im 0,7-s-Takt · Bild danach ${if (pic != null) "nach $fastMs ms" else "NICHT in 12 s"}",
            )
            delay(4_000)

            // ---- 4 Dauerlauf ----
            val runName = clean(app.current?.channel?.name ?: "?")
            val m4 = mark()
            val runMs = mode.longRunMin * 60_000L
            val runStart = SystemClock.elapsedRealtime()
            while (SystemClock.elapsedRealtime() - runStart < runMs) {
                val done = (SystemClock.elapsedRealtime() - runStart).toFloat() / runMs
                step("Dauerlauf auf $runName – noch ${((runMs - (SystemClock.elapsedRealtime() - runStart)) / 60_000) + 1} min …", 0.36f + 0.34f * done)
                delay(1_000)
            }
            val seg4 = since(m4)
            val gaps = seg4.filter { it.startsWith("LUECKE ") }
            val gapSec = gaps.sumOf { it.removePrefix("LUECKE ").substringBefore('s').toIntOrNull() ?: 0 }
            val dogs = seg4.count { it.startsWith("WATCHDOG ") }
            val errs4 = seg4.count { it.startsWith("ERROR") }
            val rejoin = seg4.count { it.startsWith("TRANSITION") || it.startsWith("REJOIN") }
            lights += Light(
                when { gapSec == 0 && dogs == 0 -> 0; gapSec <= 5 && dogs <= 2 -> 1; else -> 2 },
                "Dauerlauf ${mode.longRunMin} min",
                "Lücken ${gaps.size} (zusammen $gapSec s) · Wächter-Eingriffe $dogs · Fehler $errs4 · nahtlose Neuverbindungen $rejoin",
            )

            // ---- 5 Bildschirme und Fotos ----
            step("Bildschirme werden fotografiert …", 0.72f)
            key(KeyEvent.KEYCODE_CHANNEL_UP); delay(700); shot(act, "infoleiste", shots)
            delay(4_500)
            key(KeyEvent.KEYCODE_DPAD_LEFT); delay(1_300); shot(act, "senderliste", shots)
            key(KeyEvent.KEYCODE_DPAD_LEFT); delay(1_000); shot(act, "gruppen", shots)
            key(KeyEvent.KEYCODE_DPAD_RIGHT); delay(700); key(KeyEvent.KEYCODE_DPAD_RIGHT); delay(900)
            key(KeyEvent.KEYCODE_DPAD_CENTER, long = true); delay(1_200); shot(act, "schnellmenue", shots)
            key(KeyEvent.KEYCODE_BACK); delay(1_000)
            nav?.settings(); delay(2_000); shot(act, "einstellungen", shots)
            repeat(3) { key(KeyEvent.KEYCODE_DPAD_DOWN); delay(450) }
            key(KeyEvent.KEYCODE_DPAD_RIGHT); delay(1_200); shot(act, "einstellungen-bereich", shots)
            nav?.vod(false); delay(5_000); shot(act, "filme", shots)
            key(KeyEvent.KEYCODE_DPAD_RIGHT); delay(1_500); shot(act, "filme-cover", shots)
            key(KeyEvent.KEYCODE_DPAD_CENTER); delay(3_500); shot(act, "film-details", shots)
            key(KeyEvent.KEYCODE_BACK); delay(800)
            nav?.live(); delay(1_500)
            nav?.vod(true); delay(5_000); shot(act, "serien", shots)
            nav?.live(); delay(4_000)

            // ---- 6 Bedienung mit Zufallstasten ----
            step("Bedienung mit Zufallstasten …", 0.80f)
            blockNav = true
            val rnd = java.util.Random(4711)
            val pool = intArrayOf(
                KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_CHANNEL_DOWN,
                KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_UP,
            )
            val stallBefore = dog.maxStallMs
            for (i in 0 until mode.keys) {
                if (i % 10 == 0) step("Bedienung mit Zufallstasten ${i + 1} von ${mode.keys} …", 0.80f + 0.12f * i / mode.keys)
                key(pool[rnd.nextInt(pool.size)])
                delay(250L + rnd.nextInt(350))
            }
            delay(1_500)
            nav?.live(); delay(2_500)
            var back: Long? = null
            var t6 = 0L
            var tries = 0
            while (back == null && tries < 3) {
                tries++
                if (tries > 1) {
                    // offenes Menü/Liste/Suche schließen: Zurück, dann ▶ ▶ (schließt Senderliste bzw. Gruppen)
                    key(KeyEvent.KEYCODE_BACK); delay(700)
                    key(KeyEvent.KEYCODE_DPAD_RIGHT); delay(500); key(KeyEvent.KEYCODE_DPAD_RIGHT); delay(900)
                }
                val m6 = mark()
                t6 = SystemClock.elapsedRealtime()
                key(KeyEvent.KEYCODE_CHANNEL_UP)
                back = waitFor("FIRST_FRAME", m6, 8_000)
            }
            blockNav = false
            val uiStall = maxOf(dog.maxStallMs, stallBefore)
            lights += Light(
                when { back == null || uiStall >= 5_000 -> 2; uiStall >= 2_000 -> 1; else -> 0 },
                "Bedienung",
                "${mode.keys} Zufallstasten · danach Umschalten ${if (back != null) "nach ${back - t6} ms" + (if (tries > 1) " (vorher Menü geschlossen)" else "") else "NICHT möglich"} · " +
                    "längster Hänger der Oberfläche ${uiStall / 100 / 10.0} s",
            )

            // ---- 7 Ruckeln, Speicher, Abstürze ----
            step("Bericht wird erstellt …", 0.94f)
            val f = meter.stop()
            lights += Light(
                when { f.total < 50 -> 3; f.jankPct < 5 -> 0; f.jankPct < 15 -> 1; else -> 2 },
                "Ruckeln der Oberfläche",
                "${f.total} Bilder gezeichnet · über 34 ms: ${f.janky} (${"%.1f".format(f.jankPct)} %) · über 100 ms: ${f.stalls} · längstes ${f.maxMs} ms",
            )
            val memCopy = synchronized(mem) { ArrayList(mem) }
            val memStart = memCopy.firstOrNull() ?: 0L
            val memMax = memCopy.maxOrNull() ?: 0L
            val memEnd = memCopy.lastOrNull() ?: 0L
            lights += Light(
                // Filme & Serien legen Cover in den Speicher – erst deutlich mehr Zuwachs ist auffällig
                when { memEnd - memStart < 100 -> 0; memEnd - memStart < 200 -> 1; else -> 2 },
                "Speicher",
                "Anfang $memStart MB · höchstens $memMax MB · Ende $memEnd MB",
            )
            val anrs = synchronized(dog.events) { ArrayList(dog.events) }
            lights += Light(
                if (anrs.any { it.first >= 5_000 }) 2 else if (anrs.isNotEmpty()) 1 else 0,
                "Hänger der Oberfläche",
                if (anrs.isEmpty()) "keiner über 2 s" else anrs.joinToString(" · ") { "${it.first / 100 / 10.0} s (${it.second})" },
            )
            val all = sinceEv(0)
            val audio = all.map { it.msg }.filter { it.startsWith("TON_DECODER") || it.startsWith("DOLBY_") || it.startsWith("TON_UMGEWANDELT") }
                .map { it.substringBefore(' ') + " " + it.substringAfter(' ').take(60) }.distinct().take(8)
            lights += Light(3, "Ton & Bild", (device.audioLine + if (audio.isNotEmpty()) " · im Test: " + audio.joinToString(", ") else ""))
            report(out, mode, started, device, lights, shots, zapLines.toString(), exitsBefore, summarize(all))
            lastShots = shots
            this.lights = lights
        } finally {
            memJob.cancel()
            dog.stop()
            meter.stopQuietly()
            blockNav = false
        }
        step("Wird hochgeladen …", 0.97f)
        upload(out.toString(), shots)
        step("Fertig", 1f)
        // Ergebnis gleich zeigen: Einstellungen → Selbsttest (öffnet sich ohne PIN)
        nav?.settings()
    }

    private fun step(text: String, p: Float) { phase = text; progress = p }

    /** wartet auf eine Meldung ab [m]; Rückgabe = Zeitpunkt (elapsedRealtime) oder null */
    private suspend fun waitFor(prefix: String, m: Int, timeoutMs: Long, after: Long = 0L): Long? {
        val end = SystemClock.elapsedRealtime() + timeoutMs
        while (SystemClock.elapsedRealtime() < end) {
            sinceEv(m).firstOrNull { it.msg.startsWith(prefix) && it.t >= after }?.let { return it.t }
            delay(150)
        }
        return null
    }

    /**
     * Taste wie von der Fernbedienung: über Androids Eingabeweg (Instrumentation, nur ins eigene Fenster erlaubt) –
     * so verlässt die App auch den Touch-Modus und die Markierung wandert wie mit der echten Fernbedienung.
     * Geht das auf einem Gerät nicht, direkt an die Activity.
     */
    private val inst by lazy { android.app.Instrumentation() }
    private suspend fun send(e: KeyEvent) {
        val ok = withContext(Dispatchers.IO) { runCatching { inst.sendKeySync(e) }.isSuccess }
        if (!ok) withContext(Dispatchers.Main) { activity?.get()?.dispatchKeyEvent(e) }
    }

    private suspend fun key(code: Int, long: Boolean = false) {
        val t = SystemClock.uptimeMillis()
        send(KeyEvent(t, t, KeyEvent.ACTION_DOWN, code, 0))
        if (long) {
            delay(550)
            send(KeyEvent(t, SystemClock.uptimeMillis(), KeyEvent.ACTION_DOWN, code, 1, 0, android.view.KeyCharacterMap.VIRTUAL_KEYBOARD, 0, KeyEvent.FLAG_LONG_PRESS))
            delay(120)
        } else delay(60)
        send(KeyEvent(t, SystemClock.uptimeMillis(), KeyEvent.ACTION_UP, code, 0))
    }

    /** Bildschirmfoto der App-Oberfläche (das Videobild selbst bleibt dabei schwarz), verkleinert als JPEG */
    private suspend fun shot(act: Activity, name: String, into: MutableList<Pair<String, ByteArray>>) {
        shooting = true
        delay(120)
        try {
            val bmp = withContext(Dispatchers.Main) {
                val v = act.window.decorView
                if (v.width <= 0 || v.height <= 0) return@withContext null
                val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
                val ok = if (Build.VERSION.SDK_INT >= 26) suspendCancellableCoroutine<Boolean> { c ->
                    android.view.PixelCopy.request(act.window, b, { r -> c.resume(r == android.view.PixelCopy.SUCCESS) }, Handler(Looper.getMainLooper()))
                } else runCatching { v.draw(android.graphics.Canvas(b)); true }.getOrDefault(false)
                if (ok) b else null
            } ?: return
            val jpg = withContext(Dispatchers.Default) {
                val w = 800
                val h = (bmp.height * w.toFloat() / bmp.width).toInt().coerceAtLeast(1)
                val small = Bitmap.createScaledBitmap(bmp, w, h, true)
                java.io.ByteArrayOutputStream().also { small.compress(Bitmap.CompressFormat.JPEG, 72, it) }.toByteArray()
            }
            into += name to jpg
            de.aze.iptv.ui.qaLog("SELBSTTEST_FOTO $name ${jpg.size / 1024} KB")
        } finally {
            shooting = false
        }
    }

    // ---------------- Bericht ----------------
    private fun clean(s: String): String = s
        .replace(Regex("""(?i)\b[a-z][a-z0-9+.-]*://\S+"""), "[Adresse]")
        .replace(Regex("""\b\d{1,3}(\.\d{1,3}){3}(:\d+)?\b"""), "[IP]")
        .replace(Regex("""(?i)(user(name)?|pass(word)?|pwd|token|mac)=\S+"""), "$1=…")

    private val dot = arrayOf("🟢", "🟡", "🔴", "⚪")

    private fun report(
        out: StringBuilder, mode: Mode, started: Long, d: DeviceInfo.Info, lights: List<Light>, shots: List<Pair<String, ByteArray>>,
        zapLines: String, exits: String, events: String,
    ) {
        val fmt = java.text.SimpleDateFormat("dd.MM.yyyy HH:mm", java.util.Locale.GERMANY)
        out.append("AZE-SELBSTTEST · Bericht\n")
        out.append("App ${BuildConfig.VERSION_NAME} · Test ${mode.title} · ${fmt.format(java.util.Date(started))} · Dauer ${(System.currentTimeMillis() - started) / 60_000} min\n\n")
        out.append("AMPEL\n")
        lights.forEach { out.append("${dot[it.color.coerceIn(0, 3)]} ${it.title}: ${clean(it.text)}\n") }
        out.append("\nGERÄT\n").append(clean(d.text)).append('\n')
        if (zapLines.isNotEmpty()) out.append("\nUMSCHALTEN (je Sender)\n").append(zapLines)
        if (exits.isNotEmpty()) out.append("\nLETZTE BEENDIGUNGEN DER APP (Android)\n").append(clean(exits))
        if (events.isNotEmpty()) out.append("\nAUFFÄLLIGES (mit Uhrzeit seit Teststart)\n").append(clean(events))
        out.append("\nFotos gemacht: ${shots.size}\n")
        lastReport = out.toString()
    }

    /** Auffällige Meldungen mit Sekunde seit Start – höchstens 120 Zeilen */
    private fun summarize(all: List<Ev>): String {
        if (all.isEmpty()) return ""
        val t0 = all.first().t
        val keep = arrayOf("LUECKE", "WATCHDOG", "ERROR", "ABGELEHNT", "LADEFEHLER", "STUCK", "LANGSAM_", "NEUVERBINDEN", "FOKUS_", "ABSTURZ", "VOD_FEHLER", "VOD_FORMAT", "SELBSTTEST_FEHLER", "PUFFER_SCHNELL", "DOPPELT_")
        return all.filter { e -> keep.any { e.msg.startsWith(it) } }.takeLast(120)
            .joinToString("\n", postfix = "\n") { "  +${(it.t - t0) / 1000}s ${it.msg.take(160)}" }
    }

    /** Text ablegen: erst paste.c-net.org (nimmt auch große Texte; bei „zu viele Anfragen“ warten), sonst dpaste.org */
    private suspend fun put(text: String): String {
        var last: Throwable? = null
        for (wait in longArrayOf(0, 15_000, 30_000)) {
            if (wait > 0) delay(wait)
            runCatching { return de.aze.iptv.data.HangLog.cnet(text) }.onFailure { last = it }
            if (last?.message?.contains("429") != true) break
        }
        return runCatching { de.aze.iptv.data.HangLog.dpasteOrg(text, "2592000") }
            .getOrElse { error("paste.c-net.org: ${last?.message} / dpaste.org: ${it.message}") }
    }

    private suspend fun upload(report: String, shots: List<Pair<String, ByteArray>>) {
        status = "Wird hochgeladen …"
        withContext(Dispatchers.IO) {
            // alle Fotos in einem Text (die Ablage nimmt nur Text: je Bild „### name.jpg“ + Base64) – nur 2 Anfragen
            var photos: String? = null
            var photoErr: String? = null
            if (shots.isNotEmpty()) {
                val body = StringBuilder("AZE-BILDER\n")
                shots.forEach { (n, b) -> body.append("### ").append(n).append(".jpg\n").append(android.util.Base64.encodeToString(b, android.util.Base64.NO_WRAP)).append('\n') }
                runCatching { photos = put(body.toString()) }.onFailure { photoErr = it.message }
                delay(5_000)
            }
            val full = report + (photos?.let { "\nFOTOS: $it\n" } ?: "") + (photoErr?.let { "\nFOTOS NICHT HOCHGELADEN: $it\n" } ?: "")
            // Kopie auf dem Gerät und Zeile für Zeile im Protokoll (der Emulator-Test liest sie dort)
            runCatching {
                activity?.get()?.getExternalFilesDir("selbsttest")?.let { dir ->
                    java.io.File(dir, "bericht.txt").writeText(full)
                    shots.forEach { (n, b) -> java.io.File(dir, "$n.jpg").writeBytes(b) }
                }
            }.onFailure { android.util.Log.i("AzeQA", "SELBSTTEST_DATEI_FEHLER ${it.message}") }
            full.lines().forEach { android.util.Log.i("AzeQA", "SELBSTTEST_BERICHT|$it") }
            lastPhotosLink = photos
            runCatching { put(full) }
                .onSuccess { l -> link = l; saveLink(activity?.get(), l); status = null; de.aze.iptv.ui.qaLog("SELBSTTEST_LINK $l") }
                .onFailure { status = "Hochladen hat nicht geklappt (${it.message}) – „Nochmal hochladen“ versuchen"; de.aze.iptv.ui.qaLog("SELBSTTEST_UPLOAD_FEHLER ${it.message}") }
        }
    }
}

/** Gezeichnete Bilder der Oberfläche messen (Ruckeln) – nur solange der Test läuft */
private class FrameMeter(private val act: Activity) {
    class Result(val total: Int, val janky: Int, val stalls: Int, val maxMs: Long) { val jankPct get() = if (total == 0) 0.0 else janky * 100.0 / total }
    @Volatile private var total = 0
    @Volatile private var janky = 0
    @Volatile private var stalls = 0
    @Volatile private var maxMs = 0L
    private var thread: android.os.HandlerThread? = null
    private var listener: android.view.Window.OnFrameMetricsAvailableListener? = null

    fun start() {
        if (Build.VERSION.SDK_INT < 24) return
        val t = android.os.HandlerThread("aze-frames").also { it.start() }
        thread = t
        val l = android.view.Window.OnFrameMetricsAvailableListener { _, m, _ ->
            val ms = m.getMetric(android.view.FrameMetrics.TOTAL_DURATION) / 1_000_000
            total++
            if (ms > 34) janky++
            if (ms > 100) stalls++
            if (ms > maxMs) maxMs = ms
        }
        listener = l
        runCatching { act.window.addOnFrameMetricsAvailableListener(l, Handler(t.looper)) }
    }

    fun stop(): Result { stopQuietly(); return Result(total, janky, stalls, maxMs) }

    fun stopQuietly() {
        if (Build.VERSION.SDK_INT >= 24) listener?.let { runCatching { act.window.removeOnFrameMetricsAvailableListener(it) } }
        listener = null
        thread?.quitSafely(); thread = null
    }
}

/** Hängt die Oberfläche? Klopft alle 0,5 s beim Haupt-Thread an; ab 2 s ohne Antwort wird es notiert (mit Stelle im Code). */
private class MainWatchdog {
    @Volatile private var pong = SystemClock.elapsedRealtime()
    @Volatile var maxStallMs = 0L; private set
    val events = java.util.Collections.synchronizedList(ArrayList<Pair<Long, String>>())
    @Volatile private var on = false
    private val main = Handler(Looper.getMainLooper())

    fun start() {
        on = true
        Thread({
            var stallStart = 0L
            var where = ""
            while (on) {
                main.post { pong = SystemClock.elapsedRealtime() }
                Thread.sleep(500)
                val late = SystemClock.elapsedRealtime() - pong
                if (late > 2_000) {
                    if (stallStart == 0L) {
                        stallStart = pong
                        where = Looper.getMainLooper().thread.stackTrace.take(6)
                            .joinToString(" < ") { "${it.className.substringAfterLast('.')}.${it.methodName}" }
                    }
                    if (late > maxStallMs) maxStallMs = late
                } else if (stallStart != 0L) {
                    val len = pong - stallStart
                    if (events.size < 20) events += len to where
                    stallStart = 0L
                }
            }
        }, "aze-waechter-ui").apply { isDaemon = true; start() }
    }

    fun stop() { on = false }
}

/** Gerät, Bildschirm, Ton und Decoder – nur Namen und Zahlen, keine Kennungen */
internal object DeviceInfo {
    class Info(val text: String, val audioLine: String)

    fun collect(act: Activity): Info {
        val sb = StringBuilder()
        sb.append("Gerät: ${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE}) · Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
        if (Build.VERSION.SDK_INT >= 31) sb.append(" · Chip ${Build.SOC_MANUFACTURER} ${Build.SOC_MODEL}")
        sb.append('\n')
        val am = act.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager
        val mi = android.app.ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        sb.append("Speicher: ${mi.totalMem / 1_048_576} MB gesamt · frei ${mi.availMem / 1_048_576} MB · App-Grenze ${am.memoryClass}/${am.largeMemoryClass} MB${if (am.isLowRamDevice) " · wenig RAM" else ""}\n")
        val cfg = act.resources.configuration
        sb.append("Oberfläche: ${cfg.screenWidthDp}×${cfg.screenHeightDp} dp · Dichte ${act.resources.displayMetrics.densityDpi} · erkannt als ${de.aze.iptv.ui.Device.kind.title}\n")
        @Suppress("DEPRECATION")
        val display = if (Build.VERSION.SDK_INT >= 30) act.display else act.windowManager.defaultDisplay
        if (display != null) {
            val m = display.mode
            sb.append("Bildschirm jetzt: ${m.physicalWidth}×${m.physicalHeight} @ ${"%.2f".format(m.refreshRate)} Hz\n")
            val modes = display.supportedModes.groupBy { "${it.physicalWidth}×${it.physicalHeight}" }
                .map { (k, v) -> k + " @ " + v.map { "%.0f".format(it.refreshRate) }.distinct().joinToString("/") + " Hz" }
            sb.append("Mögliche Modi: ${modes.joinToString(" · ")}\n")
            @Suppress("DEPRECATION")
            val hdr = runCatching { display.hdrCapabilities?.supportedHdrTypes?.map { hdrName(it) } }.getOrNull().orEmpty()
            sb.append("HDR: ${if (hdr.isEmpty()) "keins gemeldet" else hdr.joinToString(", ")}\n")
        }
        val aud = act.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
        val outs = aud.getDevices(android.media.AudioManager.GET_DEVICES_OUTPUTS)
        val audioParts = ArrayList<String>()
        for (o in outs) {
            val enc = o.encodings.map { encName(it) }.filter { it.isNotEmpty() }.distinct()
            val n = outName(o.type)
            if (n.isEmpty()) continue
            audioParts += n + if (enc.isNotEmpty()) " (" + enc.joinToString(", ") + ")" else ""
        }
        val audioLine = "Ton-Ausgänge: " + (audioParts.distinct().joinToString(" · ").ifEmpty { "–" })
        sb.append(audioLine).append('\n')
        sb.append("Decoder: ").append(decoders()).append('\n')
        val cm = act.getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
        val caps = runCatching { cm.getNetworkCapabilities(cm.activeNetwork) }.getOrNull()
        val net = when {
            caps == null -> "keins"
            caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_ETHERNET) -> "Kabel (LAN)"
            caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) -> "WLAN"
            caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR) -> "Mobilfunk"
            else -> "anderes"
        } + if (caps?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN) == true) " + VPN" else ""
        sb.append("Netz: $net · Downlink ${caps?.linkDownstreamBandwidthKbps?.div(1000) ?: "?"} Mbit/s (Schätzung von Android)\n")
        return Info(sb.toString(), audioLine)
    }

    private fun decoders(): String {
        val want = linkedMapOf(
            "video/avc" to "H.264", "video/hevc" to "H.265", "video/av01" to "AV1", "video/x-vnd.on2.vp9" to "VP9",
            "video/mpeg2" to "MPEG-2", "audio/ac3" to "AC3", "audio/eac3" to "E-AC3", "audio/vnd.dts" to "DTS", "audio/mp4a-latm" to "AAC",
        )
        val list = runCatching { android.media.MediaCodecList(android.media.MediaCodecList.REGULAR_CODECS).codecInfos }.getOrNull() ?: return "?"
        return want.map { (mime, label) ->
            val c = list.filter { !it.isEncoder && it.supportedTypes.any { t -> t.equals(mime, true) } }
            if (c.isEmpty()) "$label nein"
            else {
                val hw = c.any { info -> if (Build.VERSION.SDK_INT >= 29) info.isHardwareAccelerated else !info.name.startsWith("OMX.google") && !info.name.startsWith("c2.android") }
                val size = if (mime.startsWith("video")) runCatching {
                    c.maxOf { info -> info.getCapabilitiesForType(mime).videoCapabilities.supportedHeights.upper }
                }.getOrNull()?.let { " bis ${it}p" } ?: "" else ""
                "$label ${if (hw) "Chip" else "Software"}$size"
            }
        }.joinToString(" · ")
    }

    private fun hdrName(t: Int) = when (t) { 1 -> "Dolby Vision"; 2 -> "HDR10"; 3 -> "HLG"; 4 -> "HDR10+"; else -> "Typ $t" }

    private fun encName(e: Int) = when (e) {
        5 -> "AC3"; 6 -> "E-AC3"; 7 -> "DTS"; 8 -> "DTS-HD"; 14 -> "TrueHD"; 17 -> "AC4"; 18 -> "E-AC3-JOC (Atmos)"; else -> ""
    }

    private fun outName(t: Int) = when (t) {
        android.media.AudioDeviceInfo.TYPE_HDMI -> "HDMI"
        android.media.AudioDeviceInfo.TYPE_HDMI_ARC -> "HDMI-ARC"
        29 -> "HDMI-eARC"
        android.media.AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "Lautsprecher"
        android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> "Bluetooth"
        android.media.AudioDeviceInfo.TYPE_WIRED_HEADPHONES, android.media.AudioDeviceInfo.TYPE_WIRED_HEADSET -> "Kopfhörer"
        android.media.AudioDeviceInfo.TYPE_USB_DEVICE, android.media.AudioDeviceInfo.TYPE_USB_HEADSET -> "USB"
        android.media.AudioDeviceInfo.TYPE_LINE_DIGITAL -> "Digital (optisch)"
        else -> ""
    }

    /** Letzte Beendigungen der App laut Android (Absturz, „reagiert nicht“, Speicher …) – ab Android 11 */
    fun exits(ctx: Context): String {
        if (Build.VERSION.SDK_INT < 30) return ""
        val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager
        val fmt = java.text.SimpleDateFormat("dd.MM. HH:mm", java.util.Locale.GERMANY)
        return runCatching {
            am.getHistoricalProcessExitReasons(ctx.packageName, 0, 6).joinToString("") { e ->
                val why = when (e.reason) {
                    android.app.ApplicationExitInfo.REASON_CRASH, android.app.ApplicationExitInfo.REASON_CRASH_NATIVE -> "ABSTURZ"
                    android.app.ApplicationExitInfo.REASON_ANR -> "REAGIERT NICHT (ANR)"
                    android.app.ApplicationExitInfo.REASON_LOW_MEMORY -> "zu wenig Speicher"
                    android.app.ApplicationExitInfo.REASON_USER_REQUESTED -> "vom Nutzer beendet"
                    android.app.ApplicationExitInfo.REASON_EXIT_SELF -> "App selbst beendet"
                    android.app.ApplicationExitInfo.REASON_SIGNALED -> "vom System beendet"
                    else -> "Grund ${e.reason}"
                }
                "  ${fmt.format(java.util.Date(e.timestamp))} $why ${e.description.orEmpty().take(80)}\n"
            }
        }.getOrDefault("")
    }
}
