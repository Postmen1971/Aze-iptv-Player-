package de.aze.iptv

import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.WindowInsets
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.input.pointer.pointerInput
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.launch
import kotlinx.coroutines.asCoroutineDispatcher
import de.aze.iptv.ui.Palette
import de.aze.iptv.ui.PinScreen
import de.aze.iptv.ui.VodScreen
import de.aze.iptv.ui.PlayerScreen
import de.aze.iptv.ui.SettingsScreen
import de.aze.iptv.ui.StartChooser
import de.aze.iptv.ui.softAppear
import de.aze.iptv.ui.windowCard

private enum class Screen { PLAYER, PIN, SETTINGS, VOD,
    /** Startauswahl Live-TV / Filme / Serien (Einstellungen → Startbildschirm, Aziz 02.12.) – hier läuft kein Sender */
    HOME,
}

class MainActivity : ComponentActivity() {

    private lateinit var app: AppController

    private suspend fun runRemoteHelpTest(relay: String) {
        val log = { m: String -> de.aze.iptv.ui.qaLog(m) }
        suspend fun waitFor(sec: Int, cond: () -> Boolean): Boolean {
            repeat(sec * 2) { if (cond()) return true; kotlinx.coroutines.delay(500) }
            return cond()
        }
        app.remoteRelay = relay
        if (!waitFor(90) { app.editGroups.isNotEmpty() }) { log("FH_TEST_FAIL keine Senderliste"); return }
        app.remoteHost.start(fixedCode = "TESTAB23")
        val guest = app.remoteGuest("test-ab23")
        if (!waitFor(60) { guest.connected && guest.list != null }) { log("FH_TEST_FAIL keine Verbindung: ${guest.status}"); return }
        val model = guest.list!!
        val first = model.editGroups.first()
        log("FH_TEST_CONNECTED ${model.editGroups.size} Gruppen, ${guest.sources.size} Playlists, erste Gruppe ${first.name}")
        // Senderliste: erste Gruppe ausblenden und ihren ersten Sender ans Ende schieben
        guest.editing = true
        model.toggleGroupHidden(first.key)
        first.channels.firstOrNull()?.let { ch -> repeat(first.channels.size - 1) { model.moveChannel(first.key, ch.key, +1) } }
        guest.sendList(model)
        guest.editing = false
        val origKey = app.editGroups.first().key
        if (!waitFor(30) { app.editGroups.firstOrNull { it.key == origKey }?.hidden == true }) { log("FH_TEST_FAIL Ausblenden kam nicht an"); return }
        log("FH_TEST_HIDDEN ok")
        // wieder einblenden (neuer Stand von der Box muss erst da sein)
        if (!waitFor(30) { guest.list !== model && guest.list?.editGroups?.firstOrNull { it.key == first.key }?.hidden == true }) { log("FH_TEST_FAIL kein neuer Stand"); return }
        val m2 = guest.list!!
        m2.toggleGroupHidden(first.key)
        guest.sendList(m2)
        if (!waitFor(30) { app.editGroups.firstOrNull { it.key == origKey }?.hidden == false }) { log("FH_TEST_FAIL Einblenden kam nicht an"); return }
        log("FH_TEST_SHOWN ok")
        // Playlist umbenennen (Korrektur aus der Ferne)
        val src = app.sources.first()
        guest.updateSource(guest.sources.first { it.id == src.id }.copy(name = "Test Fern"))
        if (!waitFor(30) { app.sources.first().name == "Test Fern" }) { log("FH_TEST_FAIL Umbenennen kam nicht an"); return }
        log("FH_TEST_RENAMED ok")
        guest.updateSource(guest.sources.first { it.id == src.id }.copy(name = src.name))
        waitFor(20) { app.sources.first().name == src.name }
        guest.stop()
        if (!waitFor(30) { !app.remoteHost.active }) { log("FH_TEST_FAIL Box blieb offen"); return }
        log("FH_TEST_OK")
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // Startfenster mit Logo (Theme.AzeIPTV.Start im Manifest) – ab hier wieder der normale schwarze Grund
        setTheme(R.style.Theme_AzeIPTV)
        super.onCreate(savedInstanceState)
        guardMainLoop()
        de.aze.iptv.data.HangLog.init(applicationContext)
        de.aze.iptv.data.Tmdb.init(applicationContext)
        de.aze.iptv.data.CoverStore.init(applicationContext)
        de.aze.iptv.data.VodDisk.init(applicationContext)
        // KEIN Vorwärmen der Web-Anzeige im Hintergrund-Thread: Chromium bindet sich dann an diesen Thread,
        // und SkorText ließ sich danach gar nicht mehr öffnen.
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        hideSystemBars()

        // Absturz-Protokoll: Ursache beim nächsten Start anzeigen (hilft beim Finden von Fehlern)
        val crashFile = filesDir.resolve("letzter_absturz.txt")
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        if (previous !is CrashLogger) Thread.setDefaultUncaughtExceptionHandler(CrashLogger(crashFile, previous))

        de.aze.iptv.data.Ram.init(applicationContext)
        // Warum wurde die App beim letzten Mal beendet? Android weiß das auch dann, wenn die App selbst nichts mehr
        // schreiben konnte (Absturz in einem Geräte-Baustein/Decoder, Speicher voll, „reagiert nicht“) → ins Protokoll.
        if (savedInstanceState == null && android.os.Build.VERSION.SDK_INT >= 30) runCatching {
            de.aze.iptv.data.HangLog.init(applicationContext)
            val am = getSystemService(ACTIVITY_SERVICE) as android.app.ActivityManager
            val info = am.getHistoricalProcessExitReasons(packageName, 0, 1).firstOrNull()
            val prefs = getSharedPreferences("app_ende", MODE_PRIVATE)
            if (info != null && info.timestamp != prefs.getLong("t", 0L)) {
                prefs.edit().putLong("t", info.timestamp).apply()
                val reason = when (info.reason) {
                    android.app.ApplicationExitInfo.REASON_CRASH -> "Absturz in der App"
                    android.app.ApplicationExitInfo.REASON_CRASH_NATIVE -> "Absturz in einem Geräte-Baustein (Decoder/VLC)"
                    android.app.ApplicationExitInfo.REASON_ANR -> "App reagierte nicht"
                    android.app.ApplicationExitInfo.REASON_LOW_MEMORY -> "Gerät hatte zu wenig Speicher"
                    android.app.ApplicationExitInfo.REASON_SIGNALED -> "vom System beendet (Signal ${info.status})"
                    android.app.ApplicationExitInfo.REASON_USER_REQUESTED -> "vom Nutzer beendet"
                    android.app.ApplicationExitInfo.REASON_USER_STOPPED -> "vom Nutzer gestoppt"
                    android.app.ApplicationExitInfo.REASON_EXIT_SELF -> "selbst beendet"
                    else -> "Grund ${info.reason}"
                }
                val at = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.GERMANY).format(java.util.Date(info.timestamp))
                de.aze.iptv.data.HangLog.add(
                    "APP_ENDE um $at: $reason · ${info.description.orEmpty().take(140)} · Speicher ${info.rss / 1024} MB · Wichtigkeit ${info.importance}",
                )
                // „Reagierte nicht“ (Aziz 14.12.): Android hebt auf, woran der Haupt-Thread hing → die wichtigsten Zeilen
                // ins Protokoll, damit die Ursache beim nächsten Mal feststeht (keine Inhalte, nur Programmstellen)
                if (info.reason == android.app.ApplicationExitInfo.REASON_ANR) runCatching {
                    val text = info.traceInputStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                    val main = text.substringAfter("\"main\"", "").lineSequence().drop(1)
                        .takeWhile { it.isNotBlank() }
                        .map { it.trim() }
                        .filter { it.startsWith("at ") || it.startsWith("native:") || it.startsWith("- waiting") || it.startsWith("- locked") || it.startsWith("#") }
                        .take(18).toList()
                    if (main.isNotEmpty()) de.aze.iptv.data.HangLog.add("ANR_HAUPTFADEN " + main.joinToString(" | ").take(1800))
                }
            }
        }

        // Zwischenspeicher automatisch aufräumen (wie „Cache leeren“, aber ohne Logos/Playlists zu verlieren)
        if (savedInstanceState == null) de.aze.iptv.data.CacheCleaner.onStart(applicationContext)

        app = AppController(applicationContext, lifecycleScope)
        if (BuildConfig.SELFTEST) de.aze.iptv.selftest.SelfTest.activity = java.lang.ref.WeakReference(this)
        // Geräteart erkennen (Fernseher / Tablet / Handy) – oder wie in den Einstellungen festgelegt.
        // Test-Build: Geräteart per Start-Parameter; ohne Parameter bleibt das Drehen wie bisher (Emulator-Test).
        val qaDevice = if (BuildConfig.TEST_HOOKS) intent?.getStringExtra("aze_test_device") else null
        de.aze.iptv.ui.Device.init(applicationContext, when (qaDevice) { "tv" -> 1; "tablet" -> 2; "phone" -> 3; else -> app.deviceMode })
        // Sprache (Aziz 16.12.): Deutsch / Englisch / Türkisch – Test-Build: Deutsch, außer per Start-Parameter
        app.initLanguage(if (BuildConfig.TEST_HOOKS) intent?.getStringExtra("aze_test_lang") else null)
        orientationOn = !BuildConfig.TEST_HOOKS || qaDevice != null
        testPortrait = BuildConfig.TEST_HOOKS && intent?.getBooleanExtra("aze_test_portrait", false) == true
        de.aze.iptv.ui.Device.portraitLayouts = !BuildConfig.TEST_HOOKS || testPortrait
        applyOrientation()
        de.aze.iptv.ui.qaLog("DEVICE ${de.aze.iptv.ui.Device.kind} (erkannt ${de.aze.iptv.ui.Device.detected}) ${resources.configuration.screenWidthDp}×${resources.configuration.screenHeightDp} dp")
        app.start()
        // Bei jeder Rückkehr in die App (Home-Taste, Standby – Android TV beendet sie dabei kaum) und danach alle
        // 30 min: fällige Senderliste, Programmzeitschrift und Zugangsdaten nachladen
        lifecycleScope.launch {
            repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
                while (true) {
                    app.onForeground()
                    kotlinx.coroutines.delay(30 * 60_000L)
                }
            }
        }
        // Nur im Test-Build (Emulator-Test bei GitHub): Test-Playlist per Start-Parameter. Im normalen Build gibt es das nicht.
        if (BuildConfig.TEST_HOOKS) {
            // Zwischenspeicher leeren wie der Knopf in den Einstellungen (während ein Sender läuft)
            if (intent?.getBooleanExtra("aze_test_clear_cache", false) == true) {
                lifecycleScope.launch {
                    kotlinx.coroutines.delay(8_000)
                    de.aze.iptv.data.CacheCleaner.clearAll(applicationContext)
                    de.aze.iptv.ui.qaLog("CACHE_CLEARED")
                }
            }
            if (intent?.getBooleanExtra("aze_test_multiview", false) == true) app.testMultiView = true
            if (intent?.getBooleanExtra("aze_test_listeditor", false) == true) app.testListEditor = true
            // Schnellmenü-Form testen: 0 = Leiste unten, 1 = Seitenleiste rechts
            // Liveticker testen: Spiele vom Test-Server, kurzer Takt, Einstellung (0/1/2)
            intent?.getStringExtra("aze_test_ticker")?.let { host ->
                de.aze.iptv.data.Football.testHost = host
                app.tickerPollMs = 4_000L
                app.updateTickerMode(intent.getIntExtra("aze_test_ticker_mode", 2))
                app.updateTickerDelay(de.aze.iptv.data.Football.leagueNames, intent.getIntExtra("aze_test_ticker_delay", 0))
            }
            if (intent?.hasExtra("aze_test_quickstyle") == true) app.updateQuickStyle(intent.getIntExtra("aze_test_quickstyle", 0))
            // Test: Abspielprogramm erzwingen (vlc / media3 / auto) – für den VLC-Abbau-Test (Aziz 14.12.)
            intent?.getStringExtra("aze_test_engine")?.let { e ->
                app.updateEngine(when (e) { "vlc" -> de.aze.iptv.player.PlayerEngine.VLC; "media3" -> de.aze.iptv.player.PlayerEngine.MEDIA3; else -> de.aze.iptv.player.PlayerEngine.AUTO })
            }
            // „Zuletzt gesehen“ testen: einschalten, 5 s, leere Liste
            if (intent?.getBooleanExtra("aze_test_recent", false) == true) {
                app.updateRecentEnabled(false)
                app.updateRecentEnabled(true)
                app.updateRecentSeconds(5)
            }
            // Test 0 („wie frisch installiert“): keine Vorgaben, es gelten die echten Standardwerte
            val qaFresh = intent?.getBooleanExtra("aze_test_fresh", false) == true
            if (!qaFresh) {
                // Startbildschirm: jeder Test-Start beginnt wie bisher im Live-TV, außer der Test will die Startauswahl (1)
                app.updateStartScreen(intent?.getIntExtra("aze_test_start_screen", 0) ?: 0)
                // PIN-Abfrage: in den Tests wie bisher an (sie tippen 0000), neu installiert ist sie seit 06.12. aus
                app.updatePinEnabled(intent?.getBooleanExtra("aze_test_pin", true) ?: true)
                // Tasten-Hinweis beim ersten Live-TV würde die Fotos der Tests verdecken
                app.liveTipDone()
                // Erweiterte Einstellungen: die Tests bedienen auch Technik-Abschnitte → an, außer der Test prüft die
                // schlichten Einstellungen (Aziz 07.12.)
                app.updateExpertMode(intent?.getBooleanExtra("aze_test_expert", true) ?: true)
            }
            de.aze.iptv.ui.qaLog(
                "STANDARD pin=${if (app.pinEnabled) "an" else "aus"} start=${if (app.startScreen == 1) "auswahl" else "live"} " +
                    "info=${if (app.nameDisplay == 3) "leiste" else app.nameDisplay.toString()} frisch=${if (app.freshInstall) "ja" else "nein"} " +
                    "erweitert=${if (app.expertMode) "an" else "aus"}",
            )
            app.testOpenSettings = intent?.getBooleanExtra("aze_test_settings", false) == true
            // Tests tippen direkt auf Knöpfe in den Abschnitten → offen lassen, außer der Test prüft das Zuklappen selbst
            de.aze.iptv.ui.testSectionsOpen = intent?.getBooleanExtra("aze_test_sections_closed", false) != true
            // Test-Anbieter für Filme & Serien (Xtream) hinzufügen
            intent?.getStringExtra("aze_test_xtream")?.let { url ->
                if (app.sources.none { it.url == url }) {
                    app.addSource(de.aze.iptv.data.PlaylistSource(java.util.UUID.randomUUID().toString(), "Test-VOD", de.aze.iptv.data.SourceType.XTREAM, url, "qa", "qa"))
                }
            }
            app.testOpenVod = intent?.getBooleanExtra("aze_test_vod", false) == true
            app.testOpenSeries = intent?.getBooleanExtra("aze_test_series", false) == true
            app.testSkorText = intent?.getBooleanExtra("aze_test_skortext", false) == true
            if (intent?.getBooleanExtra("aze_test_football", false) == true) app.pendingFootball = true
            // Herzschlag aus dem Haupt-Thread alle 0,25 s: Lücken > 1,5 s = App hing (prüft der Emulator-Test)
            // Herzschlag am Haupt-Thread für den ganzen Prozess (nicht an die Activity gebunden): auch wenn die App per Zurück
            // beendet und gleich wieder geöffnet wird (Durcheinander-Test), zeigt eine Lücke nur echtes Hängen
            if (!beatOn) {
                beatOn = true
                val h = android.os.Handler(android.os.Looper.getMainLooper())
                h.post(object : Runnable {
                    override fun run() {
                        lastBeat = android.os.SystemClock.uptimeMillis(); de.aze.iptv.ui.qaLog("BEAT ${beatNo++}")
                        h.postDelayed(this, 250)
                    }
                })
            }
            // Stockt der Haupt-Thread > 1 s: festhalten, WO er gerade hängt (zeigt der Emulator-Test als STALL)
            if (!stallWatch) {
                stallWatch = true
                val main = android.os.Looper.getMainLooper().thread
                de.aze.iptv.ui.qaLog("STALL_WATCH an")
                Thread {
                    var reported = 0L
                    while (true) {
                        Thread.sleep(200)
                        val gap = android.os.SystemClock.uptimeMillis() - lastBeat
                        if (lastBeat > 0 && gap > 1_000 && reported != lastBeat) {
                            reported = lastBeat
                            val st = main.stackTrace.filter { !it.className.startsWith("java.") && !it.className.startsWith("android.os.MessageQueue") }
                                .take(14).joinToString(" < ") { "${it.className.substringAfterLast('.')}.${it.methodName}:${it.lineNumber}" }
                            de.aze.iptv.ui.qaLog("STALL ${gap} ms: $st")
                        }
                    }
                }.apply { isDaemon = true; name = "qa-stall" }.start()
            }
            // Lippensynchron-Wert für den Test setzen
            intent?.getIntExtra("aze_test_audio_delay", Int.MIN_VALUE)?.takeIf { it != Int.MIN_VALUE }?.let { app.updateAudioDelay(it) }
            // zusätzlicher Versatz für einen Sender (Schlüssel = Adresse)
            intent?.getStringExtra("aze_test_channel_delay_url")?.let { key ->
                app.updateChannelDelay(key, intent.getIntExtra("aze_test_channel_delay", 0))
            }
            // Erwachsenen-Filter für den Test aus-/einschalten (Standard an – dann gäbe es den Erwachsenen-Test-Sender gar nicht)
            if (intent?.hasExtra("aze_test_adult_filter") == true) app.updateAdultFilter(intent.getBooleanExtra("aze_test_adult_filter", true))
            intent?.getStringExtra("aze_test_playlist")?.let { url ->
                if (app.sources.none { it.url == url }) {
                    // eigener Name (Test 26: zweiter Anbieter für die farbigen Playlist-Kopfzeilen)
                    val name = intent?.getStringExtra("aze_test_playlist_name") ?: "Test"
                    app.addSource(de.aze.iptv.data.PlaylistSource(java.util.UUID.randomUUID().toString(), name, de.aze.iptv.data.SourceType.M3U, url))
                }
            }
            // Fernhilfe im Test: diese App ist zugleich die Box mit Code und der Helfer (eigener Briefkasten im Test-Server)
            intent?.getStringExtra("aze_test_fernhilfe")?.let { relay ->
                lifecycleScope.launch { runRemoteHelpTest(relay) }
            }
            // einen bestimmten Sender (nach Adresse) abspielen, sobald er in der Liste ist
            intent?.getStringExtra("aze_test_play_url")?.let { url ->
                lifecycleScope.launch {
                    repeat(120) {
                        app.lineup.all.firstOrNull { it.channel.url == url }?.let { ch -> app.play(ch); de.aze.iptv.ui.qaLog("TEST_PLAY ${ch.channel.name}"); return@launch }
                        kotlinx.coroutines.delay(500)
                    }
                }
            }
        }
        if (crashFile.exists()) {
            val first = runCatching { crashFile.readLines().take(2).joinToString(" · ") }.getOrDefault("")
            crashFile.delete()
            if (first.isNotBlank()) app.message = "Beim letzten Mal ist die App abgestürzt: ${first.take(200)}"
        }

        // Bilder (Poster, Logos): großer Speicher-Zwischenspeicher und dauerhafter Zwischenspeicher auf dem Gerät,
        // auch wenn der Server "nicht speichern" meldet – so sind Poster beim zweiten Mal sofort da.
        // „Filme & Serien bevorzugt“: größerer Zwischenspeicher (1 GB statt 250 MB), mehr Bilder im Arbeitsspeicher
        val vodFast = app.vodFast
        de.aze.iptv.ui.CoverUrls.proxy = app.coverProxy
        de.aze.iptv.ui.CoverUrls.tmdbFirst = app.coverTmdbFirst
        // ein gemeinsamer Zwischenspeicher auf dem Gerät für sichtbare und vorgeladene Cover
        val coverDisk = coil.disk.DiskCache.Builder()
            .directory(cacheDir.resolve("bilder"))
            .maxSizeBytes(if (vodFast) 1024L * 1024 * 1024 else 250L * 1024 * 1024)
            .build()
        // Vorladen im Hintergrund über eine eigene, schmale Leitung (2 gleichzeitig):
        // so stehen die sichtbaren Cover nie hinter hunderten vorgeladenen Schlange.
        de.aze.iptv.ui.CoverUrls.bg = coil.ImageLoader.Builder(this)
            .memoryCache(null as coil.memory.MemoryCache?)
            .diskCache(coverDisk)
            .okHttpClient {
                okhttp3.OkHttpClient.Builder()
                    .dispatcher(okhttp3.Dispatcher().apply { maxRequests = 4; maxRequestsPerHost = 4 })
                    .connectTimeout(6, java.util.concurrent.TimeUnit.SECONDS)
                    .readTimeout(10, java.util.concurrent.TimeUnit.SECONDS)
                    .build()
            }
            .components { add(CoverFallback()) }
            // Cover-Prüfungen (Dateien, Merkliste) nicht im Haupt-Thread
            .interceptorDispatcher(kotlinx.coroutines.Dispatchers.IO)
            .respectCacheHeaders(false)
            .build()
        // Cover-Vorrat NIE im Haupt-Thread (Listen mit zehntausenden Einträgen + Dateiprüfungen → Hänger/Abstürze)
        // Cover-Vorrat mit niedrigster Priorität: Laden/Verkleinern darf Fernsehen und Bedienung nie bremsen
        lifecycleScope.launch(coverStockDispatcher) { runCatching { de.aze.iptv.ui.runCoverStock(app, applicationContext) } }
        coil.Coil.setImageLoader(
            coil.ImageLoader.Builder(this)
                .memoryCache { coil.memory.MemoryCache.Builder(this).maxSizePercent(if (vodFast) 0.25 else 0.15).build() }
                .diskCache(coverDisk)
                // Standard lädt nur 5 Bilder gleichzeitig vom selben Server – Cover standen Schlange
                .okHttpClient {
                    okhttp3.OkHttpClient.Builder()
                        .dispatcher(okhttp3.Dispatcher().apply { maxRequests = 16; maxRequestsPerHost = 6 })
                        // hängt ein Bild, nicht ewig warten (dann Rückfall bzw. nächstes Bild)
                        .connectTimeout(6, java.util.concurrent.TimeUnit.SECONDS)
                        .readTimeout(10, java.util.concurrent.TimeUnit.SECONDS)
                        .build()
                }
                // Bilderdienst nicht erreichbar oder Bild dort unbekannt → Original direkt vom Anbieter laden
                .components { add(CoverFallback()) }
            // Cover-Prüfungen (Dateien, Merkliste) nicht im Haupt-Thread
            .interceptorDispatcher(kotlinx.coroutines.Dispatchers.IO)
                .respectCacheHeaders(false)
                .crossfade(false)
                .build(),
        )

        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Palette.Accent,
                    onPrimary = Palette.OnAccent,
                    background = Palette.Ground,
                    surface = Palette.Panel,
                    onSurface = Palette.Text,
                ),
            ) {
                // Neuinstallation: zuerst die Sprache wählen (Aziz 17.12.)
                var langPick by remember { mutableStateOf(app.needsLangPick(if (BuildConfig.TEST_HOOKS) intent?.getBooleanExtra("aze_test_langpick", false) == true else false)) }
                if (langPick) de.aze.iptv.ui.LanguagePickScreen { app.updateAppLang(it); langPick = false } else {
                // Einstellungen sind mit PIN geschützt (Standard 0000).
                // Erster Start ohne Playlist: direkt in die Einstellungen (ohne PIN) – die App schließt sich dabei nie von selbst
                // nach der YouTube-App neu gestartet (Android hatte die App beendet): zurück zum Film statt ins Live-TV
                val vodReturn = remember { if (app.hasAnySource) app.takeVodReturn()?.also { app.pendingVodReturn = it; de.aze.iptv.ui.qaLog("RUECKKEHR_FILM ${it.name}") } else null }
                var screen by remember {
                    mutableStateOf(
                        when {
                            !app.hasAnySource || app.testListEditor || app.testOpenSettings -> Screen.SETTINGS
                            app.testOpenVod || vodReturn != null -> Screen.VOD
                            // Startauswahl: noch kein Sender, man wählt erst Live-TV, Filme oder Serien
                            app.startScreen == 1 -> Screen.HOME
                            else -> Screen.PLAYER
                        },
                    )
                }
                androidx.compose.runtime.LaunchedEffect(screen) {
                    // Filme & Serien melden sich selbst (Übersicht/Details)
                    when (screen) {
                        Screen.SETTINGS -> "Einstellungen"
                        Screen.PLAYER -> "Fernsehen"
                        Screen.HOME -> "Startauswahl"
                        else -> null
                    }?.let { de.aze.iptv.ui.Steer.place = it }
                }
                var vodSeries by remember { mutableStateOf(vodReturn?.series ?: app.testOpenSeries) }
                // Wohin PIN/Einstellungen zurückkehren: zur Startauswahl oder ins Live-TV. Live-TV läuft unter den
                // Einstellungen nur weiter, wenn man von dort kam (aus der Startauswahl heraus startet kein Sender).
                // Erster Start ohne Playlist mit Startauswahl: nach dem Einrichten führt „Los geht's“/Zurück zur Auswahl
                var base by remember { mutableStateOf(if (screen == Screen.HOME || (screen == Screen.SETTINGS && app.startScreen == 1)) Screen.HOME else Screen.PLAYER) }
                // Selbsttest-App: während der Zufallstasten keine Einstellungen, kein Filme/Serien, kein App-Ende
                val blocked = { BuildConfig.SELFTEST && de.aze.iptv.selftest.SelfTest.blockNav }
                /** Einstellungen → Downloads → „Ansehen“: Zurück aus den Details führt wieder in „Downloads“ */
                var vodFromDownloads by remember { mutableStateOf(false) }
                var settingsArea by remember { mutableStateOf<String?>(null) }
                val toBase = {
                    settingsArea = null
                    if (base == Screen.VOD) { de.aze.iptv.ui.VodKeep.returning = true; vodSeries = de.aze.iptv.ui.VodKeep.series }
                    screen = base
                }
                val openSettings = {
                    if (!blocked()) {
                        // auch aus Filme & Serien: Zurück führt wieder dorthin (Aziz 22.12.)
                        if (screen == Screen.HOME || screen == Screen.PLAYER || screen == Screen.VOD) base = screen
                        screen = if (app.pinEnabled) Screen.PIN else Screen.SETTINGS
                    }
                }
                if (BuildConfig.SELFTEST) androidx.compose.runtime.SideEffect {
                    de.aze.iptv.selftest.SelfTest.nav = object : de.aze.iptv.selftest.SelfTest.Nav {
                        override fun live() { base = Screen.PLAYER; screen = Screen.PLAYER }
                        override fun settings() { base = Screen.PLAYER; screen = Screen.SETTINGS }
                        override fun vod(series: Boolean) { vodSeries = series; screen = Screen.VOD }
                    }
                }
                // Startauswahl eingestellt: Zurück ganz hinaus (Live-TV aus den Gruppen, Filme/Serien aus dem Menü) → Auswahl
                // Selbsttest-App: während der Zufallstasten nicht zur Auswahl (neu installiert ist „Erst die Auswahl“ Standard –
                // die Zufallstasten sollen im Live-TV bleiben wie bisher)
                val goHome: (() -> Unit)? = if (app.startScreen == 1) ({ if (!blocked()) { base = Screen.HOME; screen = Screen.HOME } }) else null
                // Aziz 05.12.: nach einem Erwachsenen- oder gesperrten Sender zeigte Android beim Zurückholen der App kurz
                // das letzte Fernsehbild als Standbild – das ist Androids eigenes Foto für die App-Übersicht, aufgenommen
                // beim Verlassen (vor onStop, also bevor die App das Bild wegräumen kann). Solange so ein Sender läuft,
                // bekommt Android kein echtes Foto, sondern nur den schwarzen Hintergrund. Ohne Sender (nach dem Abwählen)
                // bleibt die letzte Einstellung, damit beim Weggehen nicht doch noch ein Foto entsteht.
                // snapshotFlow statt app.current hier zu lesen: sonst würde bei JEDEM Umschalten die ganze Oberfläche neu
                // aufgebaut (Tempo!). Der Fluss meldet nur Änderungen, umgestellt wird nur beim Wechsel geschützt ↔ normal.
                androidx.compose.runtime.LaunchedEffect(Unit) {
                    androidx.compose.runtime.snapshotFlow { app.current?.channel?.let { app.isAdultChannel(it) || app.isLocked(it) } }
                        .collect { on -> on?.let { setFrameProtection(it) } }
                }
                // Geräteart in den Einstellungen geändert → Drehen sofort anpassen (Handy/Tablet: frei)
                androidx.compose.runtime.LaunchedEffect(de.aze.iptv.ui.Device.kind, de.aze.iptv.ui.Device.freeRotation) { applyOrientation() }
                // Installer wieder zu (abgebrochen oder fertig) und die App ist 5 s am Stück vorn: zurück ins Querformat.
                // Nicht sofort – zwischen Installer und Fingerabdruck-Abfrage ist die App kurz vorn.
                androidx.compose.runtime.LaunchedEffect(de.aze.iptv.ui.Device.freeRotation) {
                    if (!de.aze.iptv.ui.Device.freeRotation) return@LaunchedEffect
                    var front = 0
                    while (front < 5) {
                        kotlinx.coroutines.delay(1_000)
                        front = if (hasWindowFocus() && lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) front + 1 else 0
                    }
                    de.aze.iptv.ui.Device.freeRotation = false
                }
                // Startbildschirm mit Logo, solange die Senderliste beim Start noch lädt (mind. 1,5 s, höchstens 25 s)
                var splash by remember { mutableStateOf(app.hasAnySource) }
                androidx.compose.runtime.LaunchedEffect(Unit) {
                    if (!splash) return@LaunchedEffect
                    val start = System.currentTimeMillis()
                    // Logo zeigen, bis „Final“ fertig geschrieben ist (0,7 s) und kurz steht (Aziz 29.12.; vorher 0,6 s – zu kurz).
                    // Der Sender startet derweil schon dahinter.
                    kotlinx.coroutines.delay(1_500)
                    // Start mit der Auswahl: die braucht keine fertige Senderliste
                    while (screen != Screen.HOME && System.currentTimeMillis() - start < 25_000 && (app.loading || app.lineup.all.isEmpty()) && app.hasAnySource) {
                        // Sofortstart: der letzte Sender läuft schon → Bild zeigen, die Liste kommt gleich nach
                        if (app.instantStart && app.current != null) break
                        kotlinx.coroutines.delay(150)
                        if (!app.loading && app.lineup.all.isNotEmpty()) break
                        // keine Kopie und Laden fehlgeschlagen: nicht ewig warten
                        if (!app.loading && System.currentTimeMillis() - start > 3_000) break
                    }
                    splash = false
                    de.aze.iptv.ui.qaLog("STARTBILD ${System.currentTimeMillis() - start} ms")
                }
                // Handy: nichts unter dem Kamera-Ausschnitt (Android 15 zeichnet sonst darunter)
                val touch = de.aze.iptv.ui.Device.isTouch
                // Bildschirm-Tastatur am Handy/Tablet: die Seiten machen selbst Platz (imePadding). Ohne diese Angabe
                // schob Android manchmal zusätzlich das ganze Fenster nach oben – Suchfeld und Treffer waren dann weg.
                androidx.compose.runtime.LaunchedEffect(touch) {
                    if (touch) window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
                }
                val cut = if (touch) Modifier.background(androidx.compose.ui.graphics.Color.Black).windowInsetsPadding(WindowInsets.displayCutout) else Modifier
                androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().then(cut)) {
                    // Live-TV bleibt unter PIN und Einstellungen bestehen: kein Abbau/Neuaufbau des Players,
                    // beim Zurückkommen ist das Bild sofort da. Nur Filme & Serien (eigener Player) ersetzen ihn.
                    // Filme & Serien und die Startauswahl: kein Live-TV im Hintergrund (Aziz 02.12.: „sobald man in Filme
                    // oder Serien geht, soll der Player stoppen“) – der Player wird dabei ganz abgebaut
                    if (screen == Screen.PLAYER || ((screen == Screen.PIN || screen == Screen.SETTINGS) && base == Screen.PLAYER)) {
                        PlayerScreen(
                            app,
                            onOpenSettings = openSettings,
                            onOpenVod = { series ->
                                if (!blocked()) {
                                    vodFromDownloads = false
                                    vodSeries = series
                                    screen = Screen.VOD
                                }
                            },
                            active = screen == Screen.PLAYER && !splash,
                            covered = screen == Screen.SETTINGS || screen == Screen.PIN,
                            onHome = goHome,
                        )
                    }
                    when (screen) {
                        Screen.PLAYER -> Unit
                        // erst nach dem Startbild aufbauen, damit die Markierung gleich richtig sitzt
                        Screen.HOME -> if (!splash) StartChooser(
                            app,
                            onLive = { base = Screen.PLAYER; screen = Screen.PLAYER },
                            onVod = { series -> if (!blocked()) { vodFromDownloads = false; vodSeries = series; screen = Screen.VOD } },
                            onSettings = openSettings,
                            onQuit = { finish() },
                        )
                        Screen.VOD -> VodScreen(
                            app, startWithSeries = vodSeries, onExit = { base = Screen.PLAYER; screen = Screen.PLAYER }, onOpenSettings = openSettings,
                            onFootball = { app.backToVod = true; app.pendingFootball = true; base = Screen.PLAYER; screen = Screen.PLAYER },
                            onSkorText = { app.backToVod = true; app.pendingSkor = true; base = Screen.PLAYER; screen = Screen.PLAYER },
                            onQuit = { finish() },
                            onBackOut = goHome ?: { screen = Screen.PLAYER },
                            onFirstBack = if (vodFromDownloads) ({ vodFromDownloads = false; settingsArea = "Downloads"; screen = Screen.SETTINGS }) else null,
                        )
                        Screen.PIN -> CoverLayer(back = false) {
                            PinScreen(
                                title = "PIN für die Einstellungen",
                                hint = if (app.pinIsDefault) "Standard-PIN: 0000 – bitte in den Einstellungen ändern" else null,
                                onEntered = { pin ->
                                    val ok = app.checkPin(pin)
                                    if (ok) screen = Screen.SETTINGS
                                    ok
                                },
                                onCancel = toBase,
                            )
                        }
                        Screen.SETTINGS -> CoverLayer(back = false) {
                            SettingsScreen(
                                app, onClose = toBase, startArea = settingsArea,
                                // „Fernsehen“ meint das Fernsehen, auch wenn man aus Filme & Serien kam
                                onTv = { if (base == Screen.VOD) { base = Screen.PLAYER; screen = Screen.PLAYER } else toBase() },
                                // Einstellungen → Downloads → „Ansehen“: Details des Films bzw. der Serie öffnen
                                onOpenVod = { ref -> vodFromDownloads = true; app.pendingVodReturn = ref; vodSeries = ref.series; screen = Screen.VOD },
                            )
                        }
                    }
                    // Meldungen (gespeichert, Fehler, Fernhilfe …) überall kurz unten einblenden – vorher nur oben in den
                    // Einstellungen, und sie verschwanden nie
                    if (!splash) de.aze.iptv.ui.MessageToast(app)
                    // Kurzer Hinweis auf ein neues Update: einmal je Start, ca. 3 s unten rechts, ohne Fenster/Tastendruck
                    var updateHint by remember { mutableStateOf<String?>(null) }
                    androidx.compose.runtime.LaunchedEffect(Unit) {
                        kotlinx.coroutines.delay(4_000)
                        while (splash) kotlinx.coroutines.delay(500)
                        val rel = runCatching { de.aze.iptv.update.Updater.check() }.getOrNull() ?: return@LaunchedEffect
                        updateHint = rel.versionName
                        kotlinx.coroutines.delay(3_000)
                        updateHint = null
                    }
                    androidx.compose.animation.AnimatedVisibility(
                        visible = updateHint != null,
                        enter = androidx.compose.animation.fadeIn(),
                        exit = androidx.compose.animation.fadeOut(),
                        modifier = Modifier.align(androidx.compose.ui.Alignment.BottomEnd).padding(28.dp),
                    ) {
                        androidx.compose.foundation.layout.Row(
                            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                            horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp),
                            // Aziz 08.12.: im neuen Look (Karte mit Farbschimmer)
                            modifier = Modifier
                                .windowCard(de.aze.iptv.ui.Tints.Mint, radius = 16.dp)
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                        ) {
                            de.aze.iptv.ui.AzeLogo(20.dp)
                            de.aze.iptv.ui.Text(
                                "Update verfügbar · Einstellungen → System & Info",
                                color = Palette.Text, fontSize = 13.sp,
                            )
                        }
                    }
                    // bei jedem Start, auch mit „Erst die Auswahl“ (Aziz 29.12.: sah nur das alte Logo – es kam nur bei „Gleich Live-TV“)
                    if (splash && (screen == Screen.PLAYER || screen == Screen.HOME)) CoverLayer(back = false) {
                        de.aze.iptv.ui.SplashScreen(
                            status = if (app.loading) "Senderliste wird geladen …" else "Gleich geht's los …",
                        )
                    }
                    // „Gruppen sortieren“ aus der Senderliste (langes OK auf einer Gruppe, Aziz 05.12.)
                    // „Verschieben“ aus dem Sender-Fenster: derselbe Weg, der Sender ist gleich aufgenommen;
                    // in der Favoriten-Gruppe nur die Reihenfolge der Favoriten
                    app.listEditorAt?.let { at ->
                        CoverLayer {
                            val close = { app.listEditorAt = null; app.listEditorPick = null }
                            val pick = app.listEditorPick
                            val pickNote = pick?.let { k -> app.lineup.byKey[k]?.channel?.name }
                                ?.let { "„$it“ ist aufgenommen – ▲▼ verschieben, OK legt ab" }
                            if (at == de.aze.iptv.ui.FavoritesEditTarget.KEY) {
                                val favTarget = remember(app) { de.aze.iptv.ui.FavoritesEditTarget(app) }
                                de.aze.iptv.ui.ListEditor(
                                    favTarget, onClose = close, title = "Favoriten sortieren", note = pickNote,
                                    startKey = at, startSorting = true, pickKey = pick, sortOnly = true,
                                )
                            } else de.aze.iptv.ui.ListEditor(
                                app, onClose = close, note = pickNote,
                                startKey = at.ifEmpty { null }, startSorting = true, pickKey = pick,
                            )
                        }
                    }
                    // PIN-Abfrage für gesperrte Sender/Gruppen und geschützte Aktionen – über allem
                    app.pinRequest?.let { r ->
                        CoverLayer {
                            de.aze.iptv.ui.PinScreen(
                                title = r.title, hint = r.hint,
                                onEntered = { app.answerPin(it) },
                                onCancel = { app.pinRequest = null; de.aze.iptv.ui.qaLog("PIN_ABGEBROCHEN") },
                            )
                        }
                    }
                    // Selbsttest-App: immer als TEST erkennbar, während des Tests oben ein Laufband
                    if (BuildConfig.SELFTEST) de.aze.iptv.ui.SelfTestOverlay(
                        Modifier.align(androidx.compose.ui.Alignment.TopEnd),
                    )
                    if (BuildConfig.TEST_HOOKS && BuildConfig.SELFTEST) androidx.compose.runtime.LaunchedEffect(Unit) {
                        // Emulator: Selbsttest von selbst starten, sobald die Test-Playlist da ist
                        val m = intent?.getStringExtra("aze_selftest") ?: return@LaunchedEffect
                        while (app.lineup.all.isEmpty()) kotlinx.coroutines.delay(500)
                        kotlinx.coroutines.delay(3_000)
                        de.aze.iptv.selftest.SelfTest.start(app, this@MainActivity, if (m == "lang") de.aze.iptv.selftest.SelfTest.Mode.LANG else if (m == "kurz") de.aze.iptv.selftest.SelfTest.Mode.KURZ else de.aze.iptv.selftest.SelfTest.Mode.EMU)
                    }
                }
                }
            }
        }
    }

    /** Android meldet knappen Speicher: Bilder im Arbeitsspeicher sofort freigeben. */
    private val coverStockDispatcher by lazy {
        java.util.concurrent.Executors.newFixedThreadPool(2) { r ->
            Thread({ runCatching { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_LOWEST) }; r.run() }, "cover-vorrat")
                .apply { isDaemon = true; priority = Thread.MIN_PRIORITY }
        }.asCoroutineDispatcher()
    }

    override fun onStart() {
        super.onStart()
        de.aze.iptv.data.Downloader.appVisible = true
        // App lief weiter (nicht neu gestartet): sie steht ohnehin noch beim Film – gemerkten Rückkehr-Punkt vergessen
        if (::app.isInitialized) app.clearVodReturn()
    }

    override fun onStop() {
        super.onStop()
        // Bild-im-Bild zählt als sichtbar (dort läuft ja etwas) – sonst laden Downloads jetzt mit voller Geschwindigkeit
        de.aze.iptv.data.Downloader.appVisible = ::app.isInitialized && app.inPip
        if (::app.isInitialized) { app.flushLast(); app.onBackground() }
        // Selbsttest-App: App verlassen (Home-Taste) bricht den Test ab
        if (BuildConfig.SELFTEST && !isChangingConfigurations) de.aze.iptv.selftest.SelfTest.cancel("App verlassen")
    }

    /** Selbsttest-App: während der Zufallstasten darf „App beenden“ den Test nicht beenden */
    override fun finish() {
        if (BuildConfig.SELFTEST && de.aze.iptv.selftest.SelfTest.blockNav) { de.aze.iptv.ui.qaLog("SELBSTTEST_BEENDEN_GESPERRT"); return }
        super.finish()
    }

    /**
     * Bild-im-Bild (Handy/Tablet, Aziz 25.11.): Home-Taste oder App-Wechsel, während ein Sender oder Film läuft →
     * weiter im kleinen Fenster. Abschaltbar in den Einstellungen; am Fernseher nie.
     */
    /**
     * Menütaste (☰), die die App selbst nicht braucht: NICHT an Android weiterreichen. Durcheinander-Test 03.12.:
     * nach einer solchen Menütaste kamen Pfeiltasten und Zurück eine Zeit lang gar nicht mehr in der App an
     * (Android öffnete sein eigenes, unsichtbares Menü), erst ein Zurück löste das.
     */
    override fun onKeyDown(keyCode: Int, event: android.view.KeyEvent): Boolean =
        if (keyCode == android.view.KeyEvent.KEYCODE_MENU) true else super.onKeyDown(keyCode, event)

    override fun onKeyUp(keyCode: Int, event: android.view.KeyEvent): Boolean {
        if (keyCode == android.view.KeyEvent.KEYCODE_MENU) {
            if (BuildConfig.TEST_HOOKS) de.aze.iptv.ui.qaLog("MENU_ABGEFANGEN")
            return true
        }
        return super.onKeyUp(keyCode, event)
    }

    override fun onKeyLongPress(keyCode: Int, event: android.view.KeyEvent): Boolean =
        if (keyCode == android.view.KeyEvent.KEYCODE_MENU) true else super.onKeyLongPress(keyCode, event)

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (!::app.isInitialized || !app.pip || !de.aze.iptv.ui.Device.isTouch || !pipSupported()) return
        val live = app.pipLive && app.current != null
        if (!live && !app.vodPlaying) return
        if (android.os.Build.VERSION.SDK_INT >= 26) enterPip()
    }

    @androidx.annotation.RequiresApi(26)
    private fun enterPip() {
        runCatching {
            val params = android.app.PictureInPictureParams.Builder().setAspectRatio(android.util.Rational(16, 9)).build()
            if (enterPictureInPictureMode(params)) de.aze.iptv.ui.qaLog("BILD_IM_BILD ${if (app.vodPlaying) "Film" else "Sender"}")
        }.onFailure { de.aze.iptv.ui.qaLog("BILD_IM_BILD_FEHLER ${it.javaClass.simpleName}") }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: android.content.res.Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        if (::app.isInitialized) app.inPip = isInPictureInPictureMode
    }

    /** Kann das Gerät Bild-im-Bild? (ab Android 8, nicht jedes Gerät) */
    fun pipSupported(): Boolean = android.os.Build.VERSION.SDK_INT >= 26 &&
        packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_PICTURE_IN_PICTURE)

    override fun onDestroy() {
        // Fernhilfe nicht im Hintergrund weiterlaufen lassen (der Briefkasten-Strom hielt sonst den Prozess beschäftigt)
        if (::app.isInitialized && isFinishing) app.remoteHost.stop(null)
        // gehört zu diesem Fenster – nicht in ein neues mitnehmen
        de.aze.iptv.ui.YtPool.clear("Fenster zu")
        super.onDestroy()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
            runCatching { coil.Coil.imageLoader(this).memoryCache?.clear() }
        }
        // App nicht mehr sichtbar: große Film-/Serienlisten freigeben (liegen als Kopie auf dem Gerät), dazu der
        // Entdecken-Index und die Bilder im Speicher – sonst beendet das System die App im Hintergrund (Aziz 17.12.:
        // Trailer in der YouTube-App → „vom System beendet“, 501 MB)
        if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) {
            Discovery.releaseNow("Hintergrund")
            de.aze.iptv.ui.YtPool.clear("Hintergrund")
            runCatching { coil.Coil.imageLoader(this).memoryCache?.clear() }
            val n = runCatching { de.aze.iptv.data.XtreamVod.trimMemory() }.getOrDefault(0)
            if (n > 0) de.aze.iptv.ui.qaLog("SPEICHER_FREI im Hintergrund: $n Film-/Serienlisten freigegeben")
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    private var orientationOn = true

    /** Emulator-Test: App fest im Hochformat (Handy hochkant prüfen) */

    private var testPortrait = false

    /** Handy und Tablet drehen frei (hoch und quer, seit 02.12.), Fernseher wie das Gerät es vorgibt. Emulator-Test siehe unten. */
    private fun applyOrientation() {
        if (!orientationOn) return
        val want = when {
            // Installer offen: Drehen frei, damit Androids Abfragen (Fingerabdruck) im Hochformat passen
            de.aze.iptv.ui.Device.freeRotation -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            // nur im Emulator-Test: Hochformat fest (Test 22), Handy sonst quer wie bisher (Test 14), Fernseher quer
            BuildConfig.TEST_HOOKS && testPortrait -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            BuildConfig.TEST_HOOKS && de.aze.iptv.ui.Device.isPhone -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            BuildConfig.TEST_HOOKS && de.aze.iptv.ui.Device.isTv -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            // Handy und Tablet drehen frei – hoch und quer (Aziz 02.12.; vorher war das Handy immer quer).
            // Ein echter Fernseher ist immer quer und wird nicht angefasst.
            else -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
        if (requestedOrientation != want) runCatching { requestedOrientation = want }
    }

    private var frameProtected = false

    /**
     * Kein echtes Foto für Androids App-Übersicht (siehe Aufruf in setContent): ab Android 13 eigener Schalter,
     * Android 9–12 der Vorgänger, darunter nur über FLAG_SECURE (verhindert dann auch Bildschirmfotos – nur solange
     * so ein Sender läuft). Wird nur beim Wechsel zwischen geschütztem und normalem Sender umgestellt, nie bei jedem Zappen.
     */
    private fun setFrameProtection(on: Boolean) {
        if (on == frameProtected) return
        frameProtected = on
        val done = runCatching {
            when {
                android.os.Build.VERSION.SDK_INT >= 33 -> { setRecentsScreenshotEnabled(!on); true }
                // Android 9–12: setDisablePreviewScreenshots – öffentlich auf den Geräten, fehlt aber in der
                // Bauvorlage (compileSdk 36), daher über Reflexion; klappt das nicht, FLAG_SECURE
                android.os.Build.VERSION.SDK_INT >= 28 -> {
                    android.app.Activity::class.java
                        .getMethod("setDisablePreviewScreenshots", Boolean::class.javaPrimitiveType)
                        .invoke(this, on)
                    true
                }
                else -> false
            }
        }.getOrDefault(false)
        if (!done) runCatching {
            if (on) window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
            else window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        }
        de.aze.iptv.ui.qaLog("BILDSCHUTZ ${if (on) "an" else "aus"}${if (done) "" else " (FLAG_SECURE)"}")
    }

    /**
     * Jede Taste: Wird eine Pfeiltaste oder OK von niemandem angenommen (keine Markierung da), zählt das für die
     * Markierungs-Rettung (FocusRescue). Im Test-Build steht jede Taste im Protokoll („KEY 20 an“ / „ins Leere“).
     */
    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        de.aze.iptv.ui.Steer.touched()
        val handled = super.dispatchKeyEvent(event)
        // Pfeiltasten und OK, auch gehalten: wie lange bis zum fertigen Bild?
        if (event.action == android.view.KeyEvent.ACTION_DOWN && event.keyCode in android.view.KeyEvent.KEYCODE_DPAD_UP..android.view.KeyEvent.KEYCODE_DPAD_CENTER) {
            de.aze.iptv.ui.Steer.key(event.eventTime)
        }
        if (event.action == android.view.KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
            val nav = when (event.keyCode) {
                android.view.KeyEvent.KEYCODE_DPAD_UP, android.view.KeyEvent.KEYCODE_DPAD_DOWN,
                android.view.KeyEvent.KEYCODE_DPAD_LEFT, android.view.KeyEvent.KEYCODE_DPAD_RIGHT,
                android.view.KeyEvent.KEYCODE_DPAD_CENTER, android.view.KeyEvent.KEYCODE_ENTER -> true
                else -> false
            }
            if (BuildConfig.TEST_HOOKS) de.aze.iptv.ui.qaLog("KEY ${event.keyCode} ${if (handled) "an" else "ins Leere"}")
            if (nav && !handled && !de.aze.iptv.ui.Device.isTouch) de.aze.iptv.ui.FocusRescue.keyLost()
        }
        return handled
    }

    override fun dispatchTouchEvent(event: android.view.MotionEvent): Boolean {
        de.aze.iptv.ui.Steer.touched()
        return super.dispatchTouchEvent(event)
    }

    private fun hideSystemBars() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }
}


/** Ebene über dem Live-TV: fängt alle Berührungen ab, damit kein Tippen zum Player darunter durchgeht. */
@androidx.compose.runtime.Composable
private fun CoverLayer(back: Boolean = true, content: @androidx.compose.runtime.Composable () -> Unit) {
    androidx.compose.foundation.layout.Box(
        Modifier
            .fillMaxSize()
            .softAppear()
            .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } },
    ) { de.aze.iptv.ui.ReturnFocus(back = back, content = content) }
}

/** Schreibt die Absturz-Ursache in eine Datei und gibt dann an Android weiter. */
private class CrashLogger(private val file: java.io.File, private val next: Thread.UncaughtExceptionHandler?) : Thread.UncaughtExceptionHandler {
    override fun uncaughtException(t: Thread, e: Throwable) {
        // Bekannter Compose-Fehler (BringIntoViewRequester) kommt über einen Coroutine-Fehler hierher:
        // harmlos (es wird nur nicht hingescrollt) – nicht die ganze App beenden.
        if (generateSequence(e) { it.cause }.any { it is IllegalStateException && it.message?.contains("BringIntoViewRequester") == true }) {
            runCatching { de.aze.iptv.ui.qaLog("COMPOSE_BRING_INTO_VIEW abgefangen") }
            return
        }
        runCatching {
            val root = generateSequence(e) { it.cause }.last()
            file.writeText(
                "${root.javaClass.simpleName}: ${root.message.orEmpty()}\n" +
                    (root.stackTrace.firstOrNull { it.className.startsWith("de.aze") }?.toString() ?: "") + "\n\n" +
                    e.stackTraceToString().take(8_000),
            )
        }
        // auch ins Hänger-Protokoll (Einstellungen → Hilfe & Fehlersuche → Anzeigen)
        runCatching {
            val root = generateSequence(e) { it.cause }.last()
            de.aze.iptv.data.HangLog.addNow("ABSTURZ ${root.javaClass.simpleName}: ${root.message.orEmpty().take(120)} @ " +
                (root.stackTrace.firstOrNull { it.className.startsWith("de.aze") }?.let { "${it.fileName}:${it.lineNumber}" } ?: "?") +
                " · " + root.stackTrace.take(6).joinToString(" < ") { "${it.fileName ?: it.className.takeLast(20)}:${it.lineNumber}" } +
                " · Speicher frei ${Runtime.getRuntime().let { r -> (r.maxMemory() - (r.totalMemory() - r.freeMemory())) / 1048576 }} MB")
        }
        next?.uncaughtException(t, e)
    }
}

/** Wenn ein Cover über images.weserv.nl nicht kommt: dasselbe Bild direkt von der Original-Adresse laden. */
/** Messwerte der Cover seit dem App-Start – stehen in Einstellungen → Filme & Serien (für ein Foto an Claude) */
object CoverStats {
    val loaded = java.util.concurrent.atomic.AtomicInteger(0)
    val totalMs = java.util.concurrent.atomic.AtomicLong(0)
    val slowest = java.util.concurrent.atomic.AtomicLong(0)
    val over3s = java.util.concurrent.atomic.AtomicInteger(0)
    val failed = java.util.concurrent.atomic.AtomicInteger(0)
    val tmdb = java.util.concurrent.atomic.AtomicInteger(0)
    val store = java.util.concurrent.atomic.AtomicInteger(0)
    @Volatile var host: String = "–"
    fun text(): String {
        val n = loaded.get()
        if (n == 0 && failed.get() == 0 && store.get() == 0) return "Noch keine Cover geladen – einmal Filme oder Serien öffnen."
        return "Cover aus dem Netz: $n · Ø ${if (n > 0) totalMs.get() / n else 0} ms · langsamstes ${slowest.get()} ms · " +
            "über 3 s: ${over3s.get()} · nicht gekommen: ${failed.get()} · von TMDB: ${tmdb.get()} · aus dem Vorrat: ${store.get()} · " +
            "im Vorrat: ${de.aze.iptv.data.CoverStore.count} · Server: $host"
    }
}

private class CoverFallback : coil.intercept.Interceptor {
    private val logged = java.util.concurrent.atomic.AtomicInteger(0)
    private val slow = java.util.concurrent.atomic.AtomicInteger(0)

    private fun originalOf(data: String): String =
        if (data.startsWith(de.aze.iptv.ui.CoverUrls.PROXY))
            runCatching { android.net.Uri.parse(data).getQueryParameter("url") }.getOrNull() ?: data
        else data

    /** geladenes Cover (liegt jetzt im Bild-Zwischenspeicher) klein in den eigenen Vorrat übernehmen */
    private fun keep(ctx: android.content.Context, used: String, key: String) {
        if (de.aze.iptv.data.CoverStore.full) return
        coverKeepScope.launch {
            runCatching {
                val dc = coil.Coil.imageLoader(ctx).diskCache ?: return@runCatching
                val saved = dc.openSnapshot(used)?.use { de.aze.iptv.data.CoverStore.saveFrom(it.data.toFile(), key) } == true
                // großes Original wird nicht mehr gebraucht → Platz im Zwischenspeicher frei
                if (saved) dc.remove(used)
            }
        }
    }

    private fun ok(r: coil.request.ImageResult?) = r != null && r !is coil.request.ErrorResult

    /** Ersatz von TMDB holen und laden; null = keiner gefunden */
    private suspend fun fromTmdb(chain: coil.intercept.Interceptor.Chain, title: String, series: Boolean, provider: String?, key: String): coil.request.ImageResult? {
        val url = de.aze.iptv.data.Tmdb.poster(title, series) ?: return null
        if (provider != null) de.aze.iptv.data.Tmdb.rememberReplacement(provider, url)
        val r = chain.proceed(chain.request.newBuilder().data(url).build())
        if (ok(r)) { CoverStats.tmdb.incrementAndGet(); keep(chain.request.context, url, key) }
        if (logged.getAndIncrement() < 12) de.aze.iptv.ui.qaLog("COVER TMDB-Ersatz ${if (ok(r)) "ok" else "FEHLER"}")
        return r
    }

    override suspend fun intercept(chain: coil.intercept.Interceptor.Chain): coil.request.ImageResult {
        val req = chain.request
        val data = req.data as? String ?: return chain.proceed(req)
        val title = req.parameters.value<String>("title")
        val series = req.parameters.value<Boolean>("series") ?: false
        val tmdb = title != null && de.aze.iptv.data.Tmdb.enabled
        val provider = if (data == "tmdb:") null else originalOf(data)
        val key = provider ?: ("tmdb:" + (title ?: ""))
        // 1. eigener Vorrat auf dem Gerät: sofort da
        de.aze.iptv.data.CoverStore.file(key)?.takeIf { it.exists() }?.let {
            CoverStats.store.incrementAndGet()
            return chain.proceed(req.newBuilder().data(it).build())
        }
        // Anbieter hat gar kein Cover → gleich TMDB
        if (provider == null) {
            return (if (tmdb) fromTmdb(chain, title!!, series, null, key) else null)
                ?: coil.request.ErrorResult(null, req, IllegalStateException("kein Cover"))
        }
        // Schalter „TMDB zuerst“: erst TMDB, Anbieter nur, wenn TMDB nichts hat
        if (tmdb && de.aze.iptv.ui.CoverUrls.tmdbFirst) {
            fromTmdb(chain, title!!, series, null, key)?.let { if (ok(it)) return it }
            return chain.proceed(req.newBuilder().data(provider).build()).also { if (ok(it)) keep(req.context, provider, key) }
        }
        // dieses Anbieter-Cover kam schon einmal nicht → gleich den gemerkten Ersatz
        if (tmdb) de.aze.iptv.data.Tmdb.replacementFor(provider)?.let { u ->
            return chain.proceed(req.newBuilder().data(u).build()).also { if (ok(it)) keep(req.context, u, key) }
        }

        val t0 = android.os.SystemClock.elapsedRealtime()
        // mit TMDB als Ersatz: höchstens 5 s auf den Anbieter warten
        val first = if (tmdb) kotlinx.coroutines.withTimeoutOrNull(5_000) { chain.proceed(req) } else chain.proceed(req)
        val ms = android.os.SystemClock.elapsedRealtime() - t0
        if (ms > 80) { // echter Download (nicht aus dem Zwischenspeicher)
            if (!ok(first)) CoverStats.failed.incrementAndGet()
            else { CoverStats.loaded.incrementAndGet(); CoverStats.totalMs.addAndGet(ms) }
            if (ms > CoverStats.slowest.get()) CoverStats.slowest.set(ms)
            if (ms > 3_000) CoverStats.over3s.incrementAndGet()
            runCatching { android.net.Uri.parse(provider).host }.getOrNull()?.let { CoverStats.host = it }
        }
        val viaProxy = data.startsWith(de.aze.iptv.ui.CoverUrls.PROXY)
        // die ersten Cover je Start mit Ladezeit ins Hänger-Protokoll (nur echte Downloads, nicht aus dem Zwischenspeicher)
        if (ms > 150 && logged.getAndIncrement() < 6) {
            de.aze.iptv.ui.qaLog("COVER ${if (viaProxy) "Bilderdienst" else "direkt"} $ms ms ${if (first == null) "ZU LANGSAM" else if (!ok(first)) "FEHLER" else "ok"} " +
                runCatching { android.net.Uri.parse(data).host }.getOrNull())
        }
        if (viaProxy && (!ok(first) || ms > 3_000)) {
            // Bilderdienst bei diesem Anbieter langsam oder erfolglos → für diesen Programmstart direkt laden
            if (slow.incrementAndGet() >= 3 && de.aze.iptv.ui.CoverUrls.proxy) {
                de.aze.iptv.ui.CoverUrls.proxy = false
                de.aze.iptv.ui.qaLog("COVER Bilderdienst zu langsam – lade direkt")
            }
        }
        if (ok(first)) { keep(req.context, data, key); return first!! }
        // Bilderdienst erfolglos → Original direkt vom Anbieter
        var result = first
        if (viaProxy && provider != data) {
            result = if (tmdb) kotlinx.coroutines.withTimeoutOrNull(5_000) { chain.proceed(req.newBuilder().data(provider).build()) }
                     else chain.proceed(req.newBuilder().data(provider).build())
            if (ok(result)) { keep(req.context, provider, key); return result!! }
        }
        // Anbieter kaputt oder zu langsam → TMDB
        if (tmdb) fromTmdb(chain, title!!, series, provider, key)?.let { if (ok(it)) return it }
        return result ?: coil.request.ErrorResult(null, req, java.io.IOException("Cover zu langsam"))
    }
}

/** verkleinert geladene Cover nacheinander in den Vorrat (eine Aufgabe zur Zeit, blockiert nichts) */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
private val coverKeepScope = kotlinx.coroutines.CoroutineScope(
    kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO.limitedParallelism(1),
)


@Volatile private var lastBeat = 0L
// fortlaufende Nummer: sonst fasst Android gleiche Protokollzeilen zusammen („chatty“) und es sähe nach Hängern aus
private var beatNo = 0L
@Volatile private var stallWatch = false
private var beatOn = false
@Volatile private var loopGuarded = false

/**
 * Schutz vor einem bekannten Fehler in Jetpack Compose: „Expected BringIntoViewRequester to not be used before
 * parents are placed“ – tritt auf, wenn ein Eintrag den Fokus bekommt, während seine Liste gerade neu aufgebaut wird.
 * Er ist harmlos (es wird nur nicht zum Eintrag gescrollt), beendete aber die ganze App. Nur DIESER Fehler wird
 * abgefangen und protokolliert; alle anderen Fehler laufen wie gewohnt weiter.
 */
private fun guardMainLoop() {
    if (loopGuarded) return
    loopGuarded = true
    android.os.Handler(android.os.Looper.getMainLooper()).post {
        while (true) {
            try {
                android.os.Looper.loop()
            } catch (e: IllegalStateException) {
                if (e.message?.contains("BringIntoViewRequester") != true) throw e
                de.aze.iptv.ui.qaLog("COMPOSE_BRING_INTO_VIEW abgefangen")
            }
        }
    }
}
