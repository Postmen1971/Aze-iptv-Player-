package de.aze.iptv.ui

import android.view.KeyEvent as AndroidKeyEvent
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import de.aze.iptv.AppController
import kotlinx.coroutines.flow.first
import de.aze.iptv.data.Http
import de.aze.iptv.data.KeyAction
import de.aze.iptv.data.NumberedChannel
import de.aze.iptv.data.RemoteKey
import de.aze.iptv.data.StalkerClient
import de.aze.iptv.data.YouTube
import androidx.compose.runtime.key
import de.aze.iptv.player.AspectMode
import de.aze.iptv.player.BufferLevel
import de.aze.iptv.player.FpsProbe
import de.aze.iptv.player.FrameRate
import de.aze.iptv.player.rememberDisplayWatch
import de.aze.iptv.player.awaitChange
import de.aze.iptv.player.PlaybackConfig
import de.aze.iptv.player.TrackHelper
import de.aze.iptv.player.PlayerEngine
import de.aze.iptv.player.VlcHandle
import de.aze.iptv.player.SlowStall
import de.aze.iptv.player.VlcVideo
import de.aze.iptv.player.vlcCachingMs
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Vollbild-Wiedergabe.
 *  Hoch/Runter      Sender wechseln (ohne Einblendung)
 *  0–9              Direktwahl (Nummer klein oben rechts)
 *  OK kurz          zum zuletzt geschauten Sender springen (bei getippter Nummer: sofort umschalten)
 *  OK lang / Menü   Schnellmenü: Bildformat, Tonspur, Untertitel, Puffer
 *  Links/Rechts     Senderliste
 * Touch: Tippen = Senderliste, doppelt Tippen = letzter Sender, lange Tippen = Schnellmenü.
 */
@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(
    app: AppController,
    onOpenSettings: () -> Unit,
    onOpenVod: (series: Boolean) -> Unit = {},
    /**
     * false = Einstellungen/PIN liegen darüber. Das Programm läuft weiter (beim Zurückkommen ist das Bild sofort da),
     * aber der Player holt sich dann weder Fokus noch Zurück-Taste.
     */
    active: Boolean = true,
    /** Startauswahl eingestellt (Aziz 02.12.): Zurück aus den Gruppen führt dorthin statt die App zu beenden */
    onHome: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val level = app.bufferLevel

    // Bei geänderter Puffer-Stufe wird der Player neu aufgebaut.
    val tunnel = app.tunneling
    // Ton-Bild-Versatz nur einbauen, wenn er auch genutzt wird (sonst exakt der Standard-Player)
    val syncUsed = app.audioDelay != 0 || app.audioDelays.isNotEmpty()
    // „Ton später“ braucht mehr Bild im Vorrat (in 0,5-s-Stufen, damit der Player nicht bei jeder Kleinigkeit neu entsteht)
    // Vorrat nach dem GRÖSSTEN eingestellten Versatz – sonst entstand der Player bei jedem Senderwechsel neu
    // (Sender mit eigenem Versatz), und das kostete jedes Mal Decoder-Neustart und eine kurze Blockade.
    val maxLead = (app.audioDelay + (app.audioDelays.values.maxOrNull() ?: 0).coerceAtLeast(0)).coerceIn(0, 3_000)
    val audioLeadMs = ((maxLead + 499) / 500) * 500
    val http = remember {
        DefaultHttpDataSource.Factory()
            .setUserAgent(Http.USER_AGENT)
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15_000)
            // Live-Sender schicken laufend Daten: 10 s Stille heißt Verbindung tot (vorher 20 s Standbild)
            .setReadTimeoutMs(10_000)
    }
    // Nahtloses Neuverbinden, wenn der Anbieter den Stream beendet (siehe LiveSource)
    // Live-Sender lesen mit 20 s Geduld. Viele Anbieter schicken erst einen großen Vorrat und danach nur noch stoßweise
    // mit Pausen von mehreren Sekunden. Eine kürzere Lesezeit (4 s in 1.0.255, auch die alten 10 s gelegentlich) hielt
    // so eine Pause für eine tote Leitung; nach dem Neuverbinden kam derselbe Vorrat noch einmal → Szenen liefen doppelt.
    // Android schließt die Verbindung bei Zeitablauf selbst – „einfach weiterlesen“ geht danach nicht.
    // Eine wirklich tote Leitung bemerkt der Wächter am leeren Vorrat (puffert 5 s ohne Fortschritt → neu verbinden).
    val httpLive = remember {
        DefaultHttpDataSource.Factory()
            .setUserAgent(Http.USER_AGENT)
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15_000)
            .setReadTimeoutMs(20_000)
    }
    val live = remember { de.aze.iptv.player.LiveSource(context, httpLive) }
    /** Zeitpunkt des letzten Senderwechsels (0 = keiner offen) – für die Messung der Umschaltzeit */
    val zapStartedAt = remember { longArrayOf(0L) }
    /** wie zapStartedAt, aber bis das Bild LÄUFT (mit Ton) – das erste Bild kann noch kurz stehen */
    val zapRunAt = remember { longArrayOf(0L) }
    /** true, solange beim Umschalten der alte Sender nur angehalten ist (Wächter soll ihn nicht wieder starten) */
    val zapHold = remember { booleanArrayOf(false) }
    /**
     * Anbieter lehnt den Sender ab (HTTP-Fehler wie 403), Media3 versucht still neu: [0] = letzte Ablehnung,
     * [1] = Beginn dieser Ablehnungs-Phase, [2] = HTTP-Code (alles elapsedRealtime). Aziz' Protokoll 22.11.: PROSIEBEN FUN,
     * RTL, PROSIEBEN MAXX wurden je 15–50 s lang abgelehnt, während andere Sender sofort liefen – ein Ausfall beim
     * Anbieter, nicht in der App. Der Wächter griff trotzdem ein (Eingriff 2, 3 …) und brachte nichts.
     */
    val rejectAt = remember { longArrayOf(0L, 0L, 0L) }
    // Zeitpunkt des letzten Senderwechsels (für die kurze Wartezeit beim einzelnen Umschalten)
    val lastZapAt = remember { longArrayOf(0L) }
    /** Beim Neuverbinden das letzte Bild stehen lassen statt Schwarz (beim Senderwechsel aus) */
    val playerViewRef = remember { arrayOfNulls<PlayerView>(1) }
    // muss VOR player.stop() gesetzt sein – darum direkt an der Bildfläche, nicht über den Compose-Zustand
    fun keepFrame(on: Boolean) { playerViewRef[0]?.setKeepContentOnPlayerReset(on) }
    /** Puffer-Steuerung des aktuellen Players (schneller Wiederanlauf nach Bildlücken, siehe LiveLoadControl) */
    val loadCtlRef = remember { arrayOfNulls<de.aze.iptv.player.LiveLoadControl>(1) }
    val loudness = remember { arrayOfNulls<android.media.audiofx.LoudnessEnhancer>(1) }
    val loudnessSession = remember { intArrayOf(0) }
    val player = remember(level, tunnel, syncUsed, audioLeadMs) {
        // je Player eine eigene Instanz (merkt sich die Hänger genau dieses Players)
        val loadCtl = PlaybackConfig.liveLoadControl(context, level, audioLeadMs).also { loadCtlRef[0] = it }
        ExoPlayer.Builder(context)
            .setRenderersFactory(
                (if (syncUsed) de.aze.iptv.player.SyncRenderersFactory(context) else DefaultRenderersFactory(context))
                    .setEnableDecoderFallback(true)
                    // Ton-Umwandler (FFmpeg) als Rückfall: springt nur ein, wenn das Gerät eine Tonart (z. B. Dolby
                    // AC3/E-AC3) weder selbst abspielen noch weiterreichen kann. Alles andere läuft wie bisher.
                    .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON),
            )
            // Audio-Fokus: bei Anrufen/anderen Apps leiser bzw. Pause, wie es Android erwartet
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(),
                true,
            )
            // Nur auf Handys/Tablets bei abgezogenem Kopfhörer pausieren. Auf dem Fernseher meldet Android das auch,
            // wenn HDMI beim Umschalten der Bildwiederholrate kurz den Ton trennt – dann blieb das Bild stehen.
            .setHandleAudioBecomingNoisy(!de.aze.iptv.player.FrameRate.isTv(context))
            .setMediaSourceFactory(DefaultMediaSourceFactory(DefaultDataSource.Factory(context, http)))
            .setLoadControl(loadCtl)
            // Leitung von Anfang an gut einschätzen: schneller Start, aber gleich mit hoher Qualitätsstufe
            .setBandwidthMeter(
                androidx.media3.exoplayer.upstream.DefaultBandwidthMeter.Builder(context)
                    .setInitialBitrateEstimate(8_000_000L)
                    .build(),
            )
            .also { b ->
                // Media3 1.11 schaltet „dynamic scheduling“ neu ein (Arbeitsschleife nicht mehr im festen Takt).
                // Aziz: Umschalten war mit 1.9.4 schneller → aus, wie bis 1.9.4. Per Name, weil die Methode je nach
                // Media3-Version anders heißt (Vergleichs-App mit 1.5.1); fehlt sie, bleibt alles wie es ist.
                val m = b.javaClass.methods.firstOrNull {
                    it.name.contains("DynamicScheduling") && it.parameterTypes.contentEquals(arrayOf(Boolean::class.javaPrimitiveType))
                }
                if (m != null && runCatching { m.invoke(b, false) }.isSuccess) qaLog("PLANUNG_FEST ${m.name}")
                else qaLog("PLANUNG_FEST fehlt")
            }
            .build()
            .apply {
                playWhenReady = true
                // Frequenz wählt die App selbst (siehe FrameRate) – nicht zusätzlich der Player
                videoChangeFrameRateStrategy = C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_OFF
                // Tunneling: Bild direkt an den Video-Chip des Geräts
                (trackSelector as? androidx.media3.exoplayer.trackselection.DefaultTrackSelector)?.let { ts ->
                    ts.setParameters(ts.buildUponParameters().setTunnelingEnabled(tunnel))
                }
                // Welcher Ton-Entschlüssler läuft? Umwandler in der App → ins Protokoll (zur Fehlersuche)
                addAnalyticsListener(object : androidx.media3.exoplayer.analytics.AnalyticsListener {
                    override fun onAudioDecoderInitialized(
                        eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime,
                        decoderName: String,
                        initializedTimestampMs: Long,
                        initializationDurationMs: Long,
                    ) {
                        qaLog("TON_DECODER $decoderName")
                        if (decoderName.contains("ffmpeg", ignoreCase = true)) {
                            de.aze.iptv.data.HangLog.add("TON_UMGEWANDELT ${app.current?.channel?.name} ($decoderName)")
                        }
                    }

                    // Abgelehnte/abgebrochene Verbindungsversuche: Media3 versucht sie still neu (LiveSource.livePolicy:
                    // bis zu 20×), im Protokoll stand davon bisher nichts. Langsames Umschalten (Aziz 21./22.11.:
                    // Ballermann TV 3,3 s, DAZN 2 BAR 7 s) und „keine Daten mehr“ (Magenta TV Info) ließen sich so nicht
                    // erklären. Jetzt: Art des Fehlers (z. B. HTTP 403, Zeitüberschreitung) gebündelt höchstens alle 3 s.
                    // Nur Fehlerart und Sendername – keine Adresse.
                    private var errCount = 0
                    private var errLoggedAt = 0L
                    override fun onLoadError(
                        eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime,
                        loadEventInfo: androidx.media3.exoplayer.source.LoadEventInfo,
                        mediaLoadData: androidx.media3.exoplayer.source.MediaLoadData,
                        error: java.io.IOException,
                        wasCanceled: Boolean,
                    ) {
                        if (wasCanceled) return
                        errCount++
                        val now = android.os.SystemClock.elapsedRealtime()
                        // Ablehnung durch den Anbieter (nicht die des alten Senders in der Wartezeit beim Umschalten)
                        if (error is androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException && !zapHold[0]) {
                            if (rejectAt[0] == 0L || now - rejectAt[0] > 4_000) rejectAt[1] = now
                            rejectAt[0] = now
                            rejectAt[2] = error.responseCode.toLong()
                        }
                        if (now - errLoggedAt < 3_000) return
                        val what = when (error) {
                            is androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException -> "HTTP ${error.responseCode}"
                            is androidx.media3.datasource.DataSourceException ->
                                PlaybackException.getErrorCodeName(error.reason).removePrefix("ERROR_CODE_") +
                                    (error.cause?.let { " (${it.javaClass.simpleName})" } ?: "")
                            else -> error.cause?.javaClass?.simpleName ?: error.javaClass.simpleName
                        }
                        val zap = zapStartedAt[0].takeIf { it > 0 }?.let { " · beim Umschalten nach ${now - it} ms" } ?: ""
                        qaLog("LADEFEHLER $what ×$errCount ${app.current?.channel?.name}$zap")
                        errLoggedAt = now
                        errCount = 0
                    }
                })
            }
    }

    // Schnellmenü „Dolby-Ton umwandeln“ (nur für diesen Sender): den Ton-Weg des Geräts abschalten, damit der
    // Umwandler in der App übernimmt. Für alle anderen Sender bleibt der Ton-Weg des Geräts an.
    val dolbyForced = app.current?.channel?.key?.let { it in app.dolbyChannels } == true
    LaunchedEffect(player, dolbyForced) {
        val ts = player.trackSelector as? androidx.media3.exoplayer.trackselection.DefaultTrackSelector ?: return@LaunchedEffect
        var platform = -1
        var hasConverter = false
        for (i in 0 until player.rendererCount) {
            val r = player.getRenderer(i)
            if (r is androidx.media3.exoplayer.audio.MediaCodecAudioRenderer) platform = i
            if (r.javaClass.simpleName.contains("Ffmpeg")) hasConverter = true
        }
        // ohne Umwandler nie den Geräte-Ton abschalten (sonst wäre es ganz stumm)
        if (platform < 0 || !hasConverter) return@LaunchedEffect
        ts.setParameters(ts.buildUponParameters().setRendererDisabled(platform, dolbyForced))
        qaLog("DOLBY_UMWANDELN ${if (dolbyForced) "an" else "aus"}")
    }

    // Bildwiederholrate an den Sender anpassen
    val activity = remember(context) { FrameRate.findActivity(context) }
    val afrOn = app.afr
    // Umschalten wie bei TiviMate: Sender anhalten → Frequenz umstellen → warten, bis der Fernseher fertig ist →
    // Sender neu starten. (Umschalten mitten in der Wiedergabe lässt auf SHIELD/Fire TV das Bild einfrieren.)
    val displayWatch = rememberDisplayWatch()
    var restartTick by remember { mutableIntStateOf(0) }
    // Wächter verlangt einen kompletten Neustart des Senders (Fehler-Wartezeiten zurücksetzen)
    val fullRestart = remember { booleanArrayOf(false) }
    /** Stream-Enden kurz hintereinander: [Anzahl, Zeitpunkt des letzten] – für die wachsende Pause vor dem Neuverbinden */
    val endedRuns = remember { longArrayOf(0L, 0L) }
    /** Zeitpunkt des letzten nahtlosen Übergangs (Folge-Verbindung) – danach darf das Bild kurz auf ein Schlüsselbild warten */
    val switchedAt = remember { longArrayOf(0L) }
    var switching by remember { mutableStateOf(false) }
    val probe = remember(player) {
        FpsProbe { fps ->
            val act = activity ?: return@FpsProbe
            if (!app.afr || switching) return@FpsProbe
            val mode = FrameRate.target(act, fps) ?: return@FpsProbe
            switching = true
            player.stop()
            scope.launch {
                // finally: auch bei Abbruch darf „Umschalten“ nie hängen bleiben – sonst startet kein Sender mehr
                try {
                    val before = displayWatch.tick
                    FrameRate.apply(act, mode)
                    displayWatch.awaitChange(before, 8_000)
                    delay(app.afrDelay * 1_000L) // Fernseher/HDMI braucht nach dem Wechsel noch einen Moment
                } finally {
                    switching = false
                    restartTick++
                }
            }
        }.also { it.attach(player) }
    }
    // „Immer 50 Hz“ einschalten bzw. beim Ausschalten zurück zur Standard-Frequenz – immer wie oben:
    // anhalten → umschalten → warten → neu starten (nie mitten in der Wiedergabe, das friert auf SHIELD/Fire TV ein)
    val afr50On = app.afr50
    LaunchedEffect(afrOn, afr50On) {
        val act = activity ?: return@LaunchedEffect
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.M) return@LaunchedEffect
        val mode: Int = when {
            afr50On -> FrameRate.target50(act) ?: return@LaunchedEffect
            !afrOn && act.window.attributes.preferredDisplayModeId != 0 -> 0
            else -> return@LaunchedEffect
        }
        switching = true
        app.displaySettleUntil = System.currentTimeMillis() + 15_000
        try {
            player.stop()
            val before = displayWatch.tick
            if (mode == 0) FrameRate.reset(act) else FrameRate.apply(act, mode)
            displayWatch.awaitChange(before, 8_000)
            delay(app.afrDelay * 1_000L)
        } finally {
            app.displaySettleUntil = 0
            switching = false
            restartTick++
        }
    }
    // Wächter gegen stehendes Bild:
    //  1. „läuft“, aber 6 s kein neues Bild – auch wenn der Ton weiterläuft
    //  2. „puffert“ und 8 s kommen GAR KEINE Daten mehr (Verbindung tot) → neu verbinden, statt bis zur
    //     Zeitüberschreitung zu warten. Beim Senderstart erst, wenn nach 10 s noch kein Bild da ist.
    //  3. Puffern, solange noch Daten kommen, wird NIE unterbrochen (das verursachte früher die Neustart-Schleife).
    //  Gibt nie ganz auf, wird aber immer ruhiger: sofort, dann frühestens nach 5 s, 15 s, 30 s, danach jede Minute.
    //  Nach 60 s flüssigem Bild beginnt die Zählung von vorn. Keine Neustarts, solange z. B. Alexa den Ton hat.
    var watchdogRestarts by remember { mutableIntStateOf(0) }
    var diagText by remember { mutableStateOf("") }
    /** Seit dem letzten (Neu-)Start schon ein Bild gezeigt? (vom Player gemeldet, klappt auch mit Tunneling) */
    var firstFrameSeen by remember { mutableStateOf(false) }
    /** Zeitpunkt des letzten Starts (prepare) */
    var preparedAt by remember { mutableStateOf(0L) }
    /** Hinweis in der Ecke, solange der Anbieter den Sender ablehnt */
    var rejectHint by remember { mutableStateOf<String?>(null) }
    /** Sender, bei denen Neuverbinden das Bild schnell (≤ 3 s) zurückgebracht hat – dort greift der Wächter früher */
    val reconnectProven = remember { HashSet<String>() }
    /** Sender, bei denen Neuverbinden bei zähem Nachschub nichts gebracht hat → so lange keine weiteren Versuche */
    val slowBlockedUntil = remember { HashMap<String, Long>() }
    LaunchedEffect(player) {
        var lastFrames = -1L
        var lastPos = -1L
        var lastBuffered = -1L
        var lastAhead = -1L
        var frozen = 0
        var starved = 0
        var jump = 0
        var healthy = 0
        var nextAllowed = 0L
        // Player „läuft“ (Ton da), aber seit dem Start kam nie ein erstes Bild – bisher sah das kein Wächter
        var noFirst = 0
        var noFirstTries = 0
        var suppressed = 0
        var suppressedNext = 0L
        // Bildlücke: Sekunden, in denen Bild laufen sollte, aber keins kam (fürs Hänger-Protokoll)
        var gap = 0
        var gapInfo = ""
        var gapLast = ""
        var gapKey: String? = null
        // zäher Nachschub (siehe SlowStall): Sekunden im Hänger, Vorrat zu Beginn, letzter Versuch
        var stallSec = 0
        var stallAhead0 = 0L
        /** letzter Neustart (Wächter oder zäher Nachschub) – dazwischen mindestens 10 s Ruhe */
        var lastRestartEr = 0L
        // Neustart abwarten: hat er das Bild schnell zurückgebracht? (Art: LANGSAM oder WAECHTER)
        var verdictAt = 0L
        var verdictKind = ""
        var verdictKey: String? = null
        // Ablehnungs-Phase schon gemeldet (Beginn für die Dauer im Protokoll)
        var rejectLoggedSince = 0L
        // Notbremse (Aziz 12.12.: ProSieben Fun stand 10–15 s und mehr, Bild UND Ton, erst Hoch-/Runterschalten half):
        // Steht das Bild 8 s – egal aus welchem Grund –, wird der Sender frisch gestartet wie beim Umschalten von Hand.
        // Greift auch, wenn der übrige Wächter gerade seine wachsende Pause (15/30/60 s) einhält oder das Neuverbinden
        // bei zähem Nachschub für den Sender gesperrt ist – diese beiden Lücken ließen solche Hänger stehen.
        // Nicht während der Anbieter ablehnt (dort hilft Neustarten nicht). Höchstens 3× ohne gesundes Bild dazwischen.
        var brakeTries = 0
        while (true) {
            delay(1_000)
            val now = System.currentTimeMillis()
            val nowEr = android.os.SystemClock.elapsedRealtime()
            val f = probe.frames
            val pos = player.currentPosition
            val buffered = player.bufferedPosition
            // Pausiert, obwohl Live-TV laufen soll (z. B. nach HDMI-Umschaltung)? Sofort weiter.
            if (!switching && !zapHold[0] && player.playbackState != Player.STATE_IDLE && !player.playWhenReady) {
                player.playWhenReady = true
            }
            // Fernseher/Box: Eine andere App (Sprachassistent, Hinweiston) hat den Ton kurz übernommen und gibt ihn nie
            // zurück – der Sender stünde sonst für immer. Nach 20 s den Ton neu anfordern (höchstens alle 60 s).
            // Nicht am Handy/Tablet: dort ist das meist ein Telefonat, das nicht übertönt werden darf.
            if (!switching && Device.isTv && player.playWhenReady && player.playbackState == Player.STATE_READY &&
                player.playbackSuppressionReason == Player.PLAYBACK_SUPPRESSION_REASON_TRANSIENT_AUDIO_FOCUS_LOSS
            ) {
                if (++suppressed >= 20 && now >= suppressedNext) {
                    suppressed = 0
                    suppressedNext = now + 60_000
                    qaLog("TON_ZURUECK nach 20 s ohne Ton-Freigabe")
                    player.playWhenReady = false
                    player.playWhenReady = true
                }
            } else suppressed = 0
            // Bei Tunneling meldet das Gerät keine einzelnen Bilder – dann gilt die laufende Zeit
            val pictureMoving = if (app.tunneling) lastPos >= 0 && pos != lastPos else lastFrames >= 0 && f != lastFrames
            val hasVideo = player.videoFormat != null
            val unsuppressed = player.playbackSuppressionReason == Player.PLAYBACK_SUPPRESSION_REASON_NONE
            val ready = player.playbackState == Player.STATE_READY && player.playWhenReady && unsuppressed
            val buffering = player.playbackState == Player.STATE_BUFFERING && player.playWhenReady
            val sinceStart = if (preparedAt > 0) now - preparedAt else 0L

            frozen = if (!switching && ready && hasVideo && firstFrameSeen && !pictureMoving) frozen + 1 else 0
            // Zeitsprung im Stream: Uhr/Ton läuft, Vorrat da, aber kein neues Bild (Bilder „noch nicht dran“) → nach 3 s neu
            // Ausnahme: kurz nach einem nahtlosen Übergang läuft der Ton schon weiter, während das Bild auf das nächste
            // Schlüsselbild wartet (Doppeltes übersprungen) – das ist gewollt und kein Zeitsprung (bis 6 s).
            val afterSwitch = android.os.SystemClock.elapsedRealtime() - switchedAt[0] < 6_000
            jump = if (!switching && !app.tunneling && !afterSwitch && player.isPlaying && hasVideo && firstFrameSeen &&
                lastFrames >= 0 && f == lastFrames && lastPos >= 0 && pos != lastPos && buffered - pos > 1_000
            ) jump + 1 else 0
            // Kein Nachschub = Vorrat vor der Uhr wächst nicht. Bisher: Vorratsende unverändert – bei HLS-Live rückt aber das
            // Fenster beim Nachladen der Liste um ein Stück weiter (Position UND Vorratsende springen gemeinsam z. B. 6 s
            // zurück). Das setzte den Zähler alle 5–6 s auf 0, der Wächter griff nie ein (Langzeit-Test 23.11., Abschnitt G:
            // TRT Muzik 11 s ohne Bild, obwohl die Leitung nach 4 s wieder voll da war).
            val ahead0 = buffered - pos
            val noNewData = lastBuffered >= 0 && lastAhead >= 0 && ahead0 <= lastAhead
            starved = if (!switching && buffering && noNewData && (firstFrameSeen || sinceStart >= 10_000)) starved + 1 else 0
            noFirst = if (!switching && !app.tunneling && ready && hasVideo && !firstFrameSeen) noFirst + 1 else 0
            if (firstFrameSeen && pictureMoving && !buffering) healthy++ else if (!pictureMoving) healthy = 0
            if (healthy >= 30) brakeTries = 0
            if (healthy >= 60) { healthy = 0; watchdogRestarts = 0; nextAllowed = 0 }
            val stateName = when (player.playbackState) {
                Player.STATE_READY -> if (player.isPlaying) "läuft" else "bereit"
                Player.STATE_BUFFERING -> "puffert"
                Player.STATE_IDLE -> "angehalten"
                else -> "Ende"
            }
            val snap = "$stateName · Vorrat %.1f s · Uhr %s · Ton %s".format(
                (buffered - pos).coerceAtLeast(0) / 1000f, if (pos != lastPos) "läuft" else "steht",
                if (player.audioFormat != null) "ja" else "–",
            )
            val key = app.current?.channel?.key
            if (key != gapKey) {
                // Bild stand und der Zuschauer hat selbst weggeschaltet: genau diese Hänger fehlten bisher im Protokoll
                if (gap >= 3) qaLog("LUECKE ${gap}s WEGGESCHALTET (Wächter-Eingriffe $watchdogRestarts) | Beginn: $gapInfo | zuletzt: $gapLast")
                gap = 0; gapKey = key
                // Neuer Sender: Sperrzeit und Zähler gehören zum alten – sonst griff der Wächter nach dem Umschalten
                // bis zu 60 s lang nicht ein
                nextAllowed = 0; frozen = 0; starved = 0; jump = 0; noFirst = 0; noFirstTries = 0; brakeTries = 0
                if (rejectLoggedSince > 0) qaLog("ABGELEHNT_ENDE weggeschaltet nach ${(nowEr - rejectLoggedSince) / 1000} s")
                rejectLoggedSince = 0; stallSec = 0; verdictAt = 0
            }
            // Bild läuft wirklich wieder (nach probe.restart() beim vollen Neustart springt der Zähler auf 0 – das ist
            // keine Bewegung)
            val moved = firstFrameSeen && pictureMoving && (app.tunneling || f > lastFrames)
            // Anbieter lehnt gerade ab (letzte Ablehnung < 3,5 s her; Media3 versucht alle 0,3–1,5 s neu): der Wächter
            // wartet – ein Neustart brächte nur eine weitere abgelehnte Verbindung und zählte als Eingriff, sodass nach
            // dem Ende der Sperre gleich der volle Neustart kam. Nach 2 s sagt die Ecke, woran es liegt.
            val rejecting = !switching && rejectAt[0] > 0 && nowEr - rejectAt[0] < 3_500
            if (rejecting) {
                starved = 0
                val secs = (nowEr - rejectAt[1]) / 1000
                if (secs >= 2 && (buffering || !firstFrameSeen || !pictureMoving)) {
                    if (rejectLoggedSince == 0L) {
                        rejectLoggedSince = rejectAt[1]
                        qaLog("ABGELEHNT HTTP ${rejectAt[2]} ${app.current?.channel?.name} – Anbieter lässt den Sender gerade nicht zu, Wächter wartet")
                    }
                    rejectHint = "Anbieter lässt den Sender gerade nicht zu (Fehler ${rejectAt[2]}) – neuer Versuch läuft · $secs s"
                }
            } else {
                if (rejectHint != null) rejectHint = null
                if (rejectLoggedSince > 0 && moved) {
                    qaLog("ABGELEHNT_ENDE nach ${(nowEr - rejectLoggedSince) / 1000} s ${app.current?.channel?.name}")
                    rejectLoggedSince = 0
                }
            }
            // Ergebnis eines Neustarts: Bild nach ≤ 3 s wieder da → Neuverbinden hilft bei diesem Sender
            if (verdictAt > 0) {
                val k = verdictKey
                val waited = nowEr - verdictAt
                if (k == null || key != k) verdictAt = 0
                else if (moved) {
                    if (waited <= SlowStall.HELPED_SEC * 1_000L + 500) {
                        if (reconnectProven.add(k) || verdictKind == "LANGSAM") qaLog("NEUVERBINDEN_HILFT nach $waited ms ($verdictKind) ${app.current?.channel?.name}")
                    }
                    verdictAt = 0
                } else if (rejecting || waited > SlowStall.HELPED_SEC * 1_000L + 500) {
                    reconnectProven.remove(k)
                    if (verdictKind == "LANGSAM") {
                        slowBlockedUntil[k] = nowEr + SlowStall.BLOCK_MS
                        qaLog("LANGSAM_NUTZLOS ${app.current?.channel?.name} – Neuverbinden brachte keinen Schwung, 10 min aus")
                    }
                    verdictAt = 0
                }
            }
            if (!switching && firstFrameSeen && player.playWhenReady && !pictureMoving &&
                player.playbackState != Player.STATE_IDLE
            ) {
                if (gap == 0) gapInfo = snap
                gapLast = snap
                gap++
            } else {
                if (gap >= 1 && pictureMoving) qaLog("LUECKE ${gap}s ${app.current?.channel?.name} | Beginn: $gapInfo")
                gap = 0
            }

            if (app.showDiag) {
                @Suppress("DEPRECATION")
                val hz = activity?.windowManager?.defaultDisplay?.refreshRate ?: 0f
                val state = when (player.playbackState) {
                    Player.STATE_READY -> if (player.isPlaying) "läuft" else "bereit"
                    Player.STATE_BUFFERING -> "puffert"
                    Player.STATE_IDLE -> "angehalten"
                    else -> "Ende"
                }
                diagText = "%.2f Hz · Bilder +%d/s · Zeit %s · %s · Vorrat %.1f s · Ton %s%s".format(
                    hz, if (lastFrames < 0) 0 else (f - lastFrames), if (pos != lastPos) "läuft" else "steht", state,
                    (buffered - pos).coerceAtLeast(0) / 1000f,
                    if (player.audioFormat != null) "ja" else "–",
                    if (switching) " · Umschalten …" else if (watchdogRestarts > 0) " · Neustarts $watchdogRestarts" else "",
                )
            }
            // Nur im Test-Build: Zustand jede Sekunde ins Protokoll (zur Auswertung des Emulator-Tests)
            if (de.aze.iptv.BuildConfig.TEST_HOOKS && preparedAt > 0) {
                qaLog(
                    "TICK st=${player.playbackState} pwr=${player.playWhenReady} sup=${player.playbackSuppressionReason} " +
                        "img=${if (lastFrames < 0) 0 else f - lastFrames} pos=$pos buf=$buffered first=$firstFrameSeen " +
                        "frozen=$frozen starved=$starved",
                )
            }
            lastFrames = f
            lastPos = pos
            lastBuffered = buffered
            lastAhead = buffered - pos
            // Läuft schon (erstes Bild war da) und puffert 5 s ohne neue Daten → neu (3 s, wo Neuverbinden bewährt ist).
            // Beim Start weiterhin 8 s Geduld.
            val proven = key != null && key in reconnectProven
            val starvedLimit = SlowStall.starvedLimit(firstFrameSeen, proven)
            // Zäher Nachschub (siehe SlowStall): Bild steht, es kommt nur tröpfchenweise etwas nach
            val ahead = player.totalBufferedDuration
            if (!switching && !rejecting && buffering && firstFrameSeen) {
                if (stallSec == 0) stallAhead0 = ahead
                stallSec++
            } else stallSec = 0
            if (stallSec > 0 && key != null && verdictAt == 0L && nowEr - lastRestartEr >= 10_000 &&
                (slowBlockedUntil[key] ?: 0L) <= nowEr
            ) {
                val resumeAt = (loadCtlRef[0]?.resumeAtMs() ?: 4_000).toLong()
                val gained = ahead - stallAhead0
                val window = (stallSec - 1) * 1_000L
                if (SlowStall.shouldReconnect(stallSec, ahead, resumeAt, gained, window, proven)) {
                    qaLog(
                        "LANGSAM_NEU ${app.current?.channel?.name} | Vorrat %.1f s von %.1f s, Nachschub %.2f-fach – verbindet neu".format(
                            java.util.Locale.GERMANY, ahead / 1000f, resumeAt / 1000f, if (window > 0) gained.toFloat() / window else 0f,
                        ),
                    )
                    lastRestartEr = nowEr
                    verdictAt = nowEr; verdictKind = "LANGSAM"; verdictKey = key
                    stallSec = 0; starved = 0; frozen = 0
                    keepFrame(true)
                    player.stop()
                    preparedAt = System.currentTimeMillis()
                    player.prepare()
                }
            }
            if (!switching && !rejecting && gap >= 8 && brakeTries < 3 && nowEr - lastRestartEr >= 8_000) {
                brakeTries++
                qaLog("NOTBREMSE ${gap}s ${app.current?.channel?.name} (Versuch $brakeTries, Wächter-Eingriffe $watchdogRestarts) | $snap")
                lastRestartEr = nowEr
                frozen = 0; starved = 0; jump = 0; stallSec = 0; healthy = 0; gap = 0
                if (brakeTries == 1 && key != null) {
                    // Aziz 14.12. (Protokoll): nach der Notbremse half erst das LEICHTE Neuverbinden des Wächters 10 s
                    // später – innerhalb von 1 s. Darum erster Versuch jetzt gleich leicht (gleiche Adresse, letztes Bild
                    // bleibt), erst der zweite startet den Sender komplett neu.
                    verdictAt = nowEr; verdictKind = "NOTBREMSE"; verdictKey = key
                    keepFrame(true)
                    player.stop()
                    preparedAt = System.currentTimeMillis()
                    player.prepare()
                } else {
                    verdictAt = 0
                    fullRestart[0] = true
                    restartTick++
                }
                continue
            }
            // Stehendes Bild bei laufendem Player: 6 s (bewährt) oder 4 s (Schalter unter Einstellungen → System)
            val frozenLimit = if (app.freezeFast) 4 else 6
            // 10 s „läuft“ ohne je ein Bild: Sender komplett neu starten – höchstens 2× je Sender (kann das Gerät das
            // Bildformat gar nicht, soll wenigstens der Ton ungestört weiterlaufen)
            val blind = noFirst >= 10 && noFirstTries < 2
            if ((jump >= 2 || frozen >= frozenLimit || starved >= starvedLimit || blind) && now >= nextAllowed) {
                qaLog("WATCHDOG ${if (jump >= 2) "jump" else if (frozen >= frozenLimit) "frozen" else if (blind) "keinbild" else "starved"} ${app.current?.channel?.name} | $snap")
                if (blind) noFirstTries++
                noFirst = 0
                // Leicht neu verbinden (gleiche Adresse, letztes Bild bleibt). Nur Portal-Links (laufen ab) holen eine neue Adresse.
                // Erster Eingriff: leicht neu verbinden. Hat das nicht geholfen (zweiter Eingriff ohne gesundes Bild dazwischen):
                // kompletter Neustart des Senders – dasselbe, was sonst nur Hoch-/Runterschalten von Hand gebracht hat.
                val light = !blind && watchdogRestarts == 0 && (starved < starvedLimit || (key != null && !StalkerClient.isStalker(key)))
                frozen = 0
                starved = 0
                jump = 0
                healthy = 0
                val pause = longArrayOf(5_000, 15_000, 30_000, 60_000)
                nextAllowed = now + pause[minOf(watchdogRestarts, pause.size - 1)]
                watchdogRestarts++
                stallSec = 0
                lastRestartEr = nowEr
                if (key != null && !blind) { verdictAt = nowEr; verdictKind = "WAECHTER"; verdictKey = key }
                if (!light) qaLog("WATCHDOG voll (Eingriff $watchdogRestarts) ${app.current?.channel?.name}")
                if (light) {
                    // Verbindung ist da, nur das Bild hängt: direkt neu synchronisieren – ohne Senderwechsel-Ablauf,
                    // ohne Namenseinblendung, letztes Bild bleibt stehen
                    keepFrame(true)
                    player.stop()
                    preparedAt = System.currentTimeMillis()
                    player.prepare()
                } else {
                    // wie von Hand umgeschaltet: Wartezeiten nach Fehlern zurücksetzen, Sender frisch starten
                    fullRestart[0] = true
                    restartTick++
                }
            }
        }
    }

    var noPicture by remember { mutableStateOf(true) }
    var digits by remember { mutableStateOf("") }
    var notFound by remember { mutableStateOf<String?>(null) }
    var overlay by remember { mutableStateOf(false) }
    var quickMenu by remember { mutableStateOf(false) }
    var search by remember { mutableStateOf(false) }
    // AZE Deep Discovery (Aziz 14.12.): Themensuche über TV, Filme und Serien
    var discover by remember { mutableStateOf(false) }
    // VLC-Bilder: aktueller Sender + verlassene, die gerade im Hintergrund angehalten werden
    val vlcSlots = remember { androidx.compose.runtime.mutableStateListOf<VlcSlot>() }
    val vlcSlotSerial = remember { intArrayOf(0) }
    var ytError by remember { mutableStateOf<String?>(null) }
    // Fußball-Videotext (SkorText) als Ebene über dem Programm
    var teletext by remember { mutableStateOf(false) }
    var football by remember { mutableStateOf(false) }
    /** Fußball: TV-Plan mit Vorschau offen → Bild klein oben rechts */
    var footballPreview by remember { mutableStateOf(false) }
    // 1 = Ton-Bild-Synchron für den Sender, 2 = EPG zuordnen
    var tool by remember { mutableStateOf(0) }
    // „Fußball heute“: Liste der gefundenen Sender rechts, bleibt beim Durchschalten offen
    var matchZap by remember { mutableStateOf<Pair<String, List<NumberedChannel>>?>(null) }
    // Multi-View: mehrere Sender gleichzeitig (der normale Player pausiert so lange)
    var multiView by remember { mutableStateOf(false) }
    var mvSecond by remember { mutableStateOf<NumberedChannel?>(null) }
    // Nur im Test-Build: Multi-View direkt mit zwei Sendern öffnen
    LaunchedEffect(app.lineup) {
        if (app.testMultiView && app.lineup.all.size >= 2) {
            app.testMultiView = false
            // letzter Sender der Liste (im Test: „Test 4 Abbruch“ – Server trennt nach 15 s)
            mvSecond = app.lineup.all.firstOrNull { it.channel.name.contains("Abbruch") }
                ?: app.lineup.all.lastOrNull { it.channel.key != app.current?.channel?.key }
            multiView = true
        }
    }
    // Senderliste direkt in der Gruppenübersicht öffnen (Taste mit Aktion „Gruppen“)
    var overlayGroups by remember { mutableStateOf(false) }
    var overlayFocused by remember { mutableStateOf(false) }
    var overlayKick by remember { mutableIntStateOf(0) }
    LaunchedEffect(overlay) { if (!overlay) overlayFocused = false }
    // Ohne Sender gestartet bzw. zurückgekommen (zuletzt lief ein Erwachsenen-Sender): gleich die Senderliste zum Aussuchen
    LaunchedEffect(app.waitForChoice, app.lineup, active) {
        if (app.waitForChoice && active && app.current == null && app.lineup.all.isNotEmpty() && !overlay) {
            overlay = true
            qaLog("LISTE_OHNE_SENDER")
        }
    }
    // Fernbedienung: Die Liste ist offen, aber NICHTS ist markiert (Markierung verloren, z. B. weil sich die Liste
    // im Hintergrund neu aufgebaut hat). Dann kommen gar keine Tasten mehr an – nur „Zurück“, und das beendet in den
    // Gruppen die App. Deshalb die Markierung nach kurzer Zeit von selbst zurückholen, nicht erst auf Tastendruck.
    // Nicht, solange die PIN-Abfrage oder „Gruppen sortieren“ darüber liegt – die haben die Markierung zu Recht
    // (1.0.391: nach 0,6 s holte sich die Liste die Markierung zurück, die PIN-Ziffern landeten im Fernsehbild)
    val overlayAlone = active && overlay && !overlayFocused && !multiView && !quickMenu && !search && !teletext && !football && matchZap == null && tool == 0 &&
        app.pinRequest == null && app.listEditorAt == null
    LaunchedEffect(overlayAlone) {
        if (!overlayAlone || !Device.isTv) return@LaunchedEffect
        delay(600)
        repeat(5) {
            overlayKick++
            de.aze.iptv.data.HangLog.add("FOKUS_ZURUECK Liste offen ohne Markierung (Versuch ${it + 1})")
            delay(1_200)
        }
    }
    // Tablet/Handy: Leiste mit großen Knöpfen (Tippen ins Bild zeigt/versteckt sie)
    val touchDevice = Device.isTouch
    var touchBar by remember { mutableStateOf(false) }
    var touchTick by remember { mutableIntStateOf(0) }
    var teletextWeb by remember { mutableStateOf<android.webkit.WebView?>(null) }
    // SkorText lädt noch → Hinweis in der Bildmitte („SkorText startet …“)
    var skorLoading by remember { mutableStateOf(false) }
    // aus „Fußball heute“ im Menü der Filme: hier öffnen
    LaunchedEffect(app.pendingDiscover) { if (app.pendingDiscover) { app.pendingDiscover = false; discover = true } }
    LaunchedEffect(app.pendingFootball) { if (app.pendingFootball) { app.pendingFootball = false; football = true } }
    // aus Filme & Serien gekommen: nach dem Schließen wieder dorthin (nicht, wenn man einen Sender gewählt hat)
    val sideOpen = remember { booleanArrayOf(false) }
    LaunchedEffect(football, teletext) {
        if (football || teletext) sideOpen[0] = true
        else if (sideOpen[0]) {
            sideOpen[0] = false
            if (app.backToVod) { app.backToVod = false; VodKeep.returning = true; onOpenVod(VodKeep.series) }
        }
    }
    LaunchedEffect(app.pendingSkor) { if (app.pendingSkor) { app.pendingSkor = false; teletext = true; skorLoading = teletextWeb == null } }
    LaunchedEffect(Unit) { if (app.testSkorText) { app.testSkorText = false; delay(3_000); teletext = true; skorLoading = true } }
    // Versteckter Videotext rechnet nicht weiter im Hintergrund – bleibt aber 10 Minuten bereit (zweites Öffnen sofort)
    LaunchedEffect(teletext) {
        if (!teletext && teletextWeb != null) qaLog("SKOR_CLOSE")
        teletextWeb?.let { if (teletext) it.onResume() else it.onPause() }
        if (!teletext && teletextWeb != null) {
            delay(10 * 60_000L)
            val w = teletextWeb
            teletextWeb = null
            runCatching { w?.loadUrl("about:blank"); w?.destroy() }
        }
    }
    // SkorText-WebView erst beim Verlassen des Players freigeben
    DisposableEffect(Unit) {
        onDispose {
            runCatching {
                teletextWeb?.loadUrl("about:blank")
                teletextWeb?.destroy()
            }
        }
    }
    val backDispatcher = androidx.activity.compose.LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
    // Zurück beim Fernsehen: erst die Senderliste zeigen (weiter: Gruppen, dann App beenden)
    androidx.activity.compose.BackHandler(enabled = active && !multiView && !overlay && !quickMenu && !search && !discover && !teletext && !football && matchZap == null && tool == 0) {
        // noch keine Sender (keine Playlist): statt leerer Favoriten-Liste gleich in die Einstellungen
        if (app.lineup.all.isEmpty() && !app.loading) { app.message = "Noch keine Sender – bitte zuerst eine Playlist hinzufügen."; onOpenSettings() }
        else overlay = true
    }
    var tracksVersion by remember { mutableIntStateOf(0) }
    var digitJob by remember { mutableStateOf<Job?>(null) }
    var retryJob by remember { mutableStateOf<Job?>(null) }
    var retries by remember { mutableIntStateOf(0) }
    var okLong by remember { mutableStateOf(false) }
    var arrowLong by remember { mutableStateOf(false) }
    // welche Pfeiltaste hier gedrückt wurde – das Loslassen zählt nur dann (sonst öffnete z. B. das Loslassen von ▶,
    // mit dem die Senderliste gerade geschlossen wurde, die Liste gleich wieder)
    var arrowDown by remember { mutableIntStateOf(0) }
    // Abspiel-Adresse (bei Portal + MAC erst beim Umschalten angefordert)
    var resolvedUrl by remember { mutableStateOf<String?>(null) }
    var relinkTick by remember { mutableIntStateOf(0) }
    var startedKey by remember { mutableStateOf<String?>(null) }
    val focus = remember { FocusRequester() }
    // Markierung verloren (Tasten kamen nirgends an): Senderliste offen → dorthin, sonst aufs Fernsehbild
    val rescueTick = FocusRescue.tick
    LaunchedEffect(rescueTick) {
        if (rescueTick == 0 || !active || app.pinRequest != null || app.listEditorAt != null) return@LaunchedEffect
        // Sendersuche offen: die holt die Markierung selbst zurück (bleibt beim Umschalten offen, Aziz 16.12.)
        // Entdecken offen: das holt die Markierung selbst zurück – sonst landete sie auf dem Fernsehbild dahinter
        // und die Tasten schalteten Sender um (Aziz 17.12.: „springt irgendwohin, bewegt sich nicht mehr“)
        if (search || discover) return@LaunchedEffect
        if (overlay) overlayKick++ else runCatching { focus.requestFocus() }
    }
    // PIN-Abfrage bzw. „Gruppen sortieren“ (aus der Senderliste) liegt darüber: danach die Markierung zurückgeben
    val coverOpen = app.pinRequest != null || app.listEditorAt != null
    var coverWasOpen by remember { mutableStateOf(false) }
    LaunchedEffect(coverOpen) {
        if (coverOpen) { coverWasOpen = true; return@LaunchedEffect }
        if (!coverWasOpen || !active) return@LaunchedEffect
        coverWasOpen = false
        withFrameNanos { }
        if (overlay) overlayKick++ else runCatching { focus.requestFocus() }
    }
    val vlcHandle = remember { VlcHandle() }
    val curCh = app.current?.channel
    // VLC statt Media3: wenn so eingestellt, oder automatisch für Sender, die Media3 nicht schafft.
    val useVlc = curCh != null && !YouTube.isYouTube(curCh.url) &&
        (app.playerEngine == PlayerEngine.VLC || (app.playerEngine == PlayerEngine.AUTO && app.vlcFor(curCh.key)))
    // Ton-Bild-Versatz: allgemein + dieser Sender (wirkt sofort, auch während der Wiedergabe)
    val syncMs = app.effectiveDelay(curCh?.key)
    androidx.compose.runtime.SideEffect { de.aze.iptv.player.AudioSync.setMs(syncMs) }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onRenderedFirstFrame() {
                // Bild des ALTEN Senders, das in der kurzen Wartezeit beim Umschalten noch fertig wurde (Aziz' Protokoll
                // 22.11.: „ZAPTIME 2“, „ZAPTIME 10“, „ZAPTIME 36“ beim schnellen Zappen). Bisher zählte es als erstes Bild
                // des NEUEN Senders: Wächter ohne Start-Geduld (griff schon nach 5 s statt 18 s ein und unterbrach einen
                // noch verbindenden Sender), Nummer/Name in der Ecke verschwand zu früh, echte Umschaltzeit fehlte.
                // Gleiche Regel wie bei ERROR_ALT/ENDED_ALT.
                if (zapHold[0]) { qaLog("BILD_ALT ignoriert"); return }
                firstFrameSeen = true
                qaLog("FIRST_FRAME ${app.current?.channel?.name}")
                // Umschaltzeit: vom Senderwechsel bis zum ersten Bild (für Emulator-Messung und Hänger-Protokoll)
                if (zapStartedAt[0] > 0) {
                    qaLog("ZAPTIME ${android.os.SystemClock.elapsedRealtime() - zapStartedAt[0]} ${app.current?.channel?.name}")
                    zapStartedAt[0] = 0
                }
                noPicture = false
                if (ytError?.startsWith("Anbieter antwortet") == true) ytError = null
                // ein Bild heißt: eine Verbindung ging durch – die Sperre ist vorbei (nicht erst 3,5 s nach der letzten Ablehnung)
                rejectHint = null
                rejectAt[0] = 0
                retries = 0
            }

            override fun onTracksChanged(tracks: Tracks) {
                tracksVersion++
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying) app.notePlaying()
                // Umschaltzeit bis das Bild wirklich läuft (erstes Bild + Start-Vorrat) – fürs Hänger-Protokoll
                if (isPlaying && zapRunAt[0] > 0) {
                    qaLog("ZAPLAUF ${android.os.SystemClock.elapsedRealtime() - zapRunAt[0]} ${app.current?.channel?.name}")
                    zapRunAt[0] = 0
                }
            }

            override fun onPlaybackStateChanged(state: Int) {
                // läuft wieder: ein Hänger ist vorbei (auch wenn Media3 ihn ohne Rückfrage an die Puffer-Steuerung beendet hat)
                if (state == Player.STATE_READY) loadCtlRef[0]?.stallOver()
                // Manche Live-Streams "enden" einfach (Verbindung vom Server getrennt): neu verbinden.
                if (state == Player.STATE_ENDED && player.currentMediaItem != null) {
                    // während des Umschaltens hängt noch der ALTE Sender am Player – sein Ende gehört nicht zum neuen
                    if (zapHold[0]) { qaLog("ENDED_ALT ignoriert"); return }
                    qaLog("ENDED ${app.current?.channel?.name}")
                    retryJob?.cancel()
                    // Anbieter hat den Stream beendet: nach 0,3 s neu verbinden (stop + prepare, wie im Multi-View)
                    // Endet er gleich wieder (mehrmals in 30 s), wächst die Pause: 0,3 → 0,6 → 1,2 … höchstens 5 s
                    val nowE = android.os.SystemClock.elapsedRealtime()
                    if (nowE - endedRuns[1] > 30_000) endedRuns[0] = 0
                    val pause = minOf(300L shl minOf(endedRuns[0].toInt(), 5), 5_000L)
                    endedRuns[0]++; endedRuns[1] = nowE
                    retryJob = scope.launch {
                        delay(pause)
                        keepFrame(true)
                        player.stop()
                        player.prepare()
                    }
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                // Fehler des ALTEN Senders in der kurzen Wartezeit beim Umschalten: nicht dem neuen anrechnen
                // (sonst falsche Meldung, Neustart oder sogar Wechsel auf VLC für den neuen Sender)
                if (zapHold[0]) { qaLog("ERROR_ALT ignoriert ${error.errorCodeName}"); return }
                val http = generateSequence<Throwable>(error) { it.cause }
                    .filterIsInstance<androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException>().firstOrNull()
                // mit HTTP-Code: 404 (Sender gibt es beim Anbieter nicht) ist etwas anderes als 403 (gerade gesperrt)
                qaLog("ERROR ${error.errorCodeName}${http?.let { " HTTP ${it.responseCode}" } ?: ""} ${app.current?.channel?.name}")
                noPicture = true
                retryJob?.cancel()
                // Automatisch: Format-/Decoder-Fehler (erst beim ZWEITEN ohne Bild dazwischen – ein einzelner ist oft nur
                // ein kaputtes Stück im Stream) oder wiederholte Abbrüche → diesen Sender mit VLC abspielen.
                val key = app.current?.channel?.key
                val group = error.errorCode / 1000
                // Media3 meldet seit 1.9 selbst „Player steckt fest“ – das ist ein Hänger, kein Format-Problem: normal neu
                // verbinden, aber nicht als Grund für den Ersatz-Player zählen
                val stuck = generateSequence<Throwable>(error) { it.cause }.any { it.javaClass.simpleName == "StuckPlayerException" } // (gibt es erst ab Media3 1.9 – Name statt Klasse, damit auch „Aze alt“ baut)
                if (stuck) qaLog("STUCK ${app.current?.channel?.name}")
                if (!stuck && app.playerEngine == PlayerEngine.AUTO && key != null && (((group == 3 || group == 4) && retries >= 1) || (retries >= 2 && http == null && group != 2))) {
                    player.stop()
                    app.markVlc(key)
                    return
                }
                // Portal-Links laufen ab: nach kurzer Pause einen neuen Link anfordern.
                if (key != null && StalkerClient.isStalker(key) &&
                    error.errorCode != PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW
                ) {
                    retryJob = scope.launch {
                        delay(minOf(2_000L shl minOf(retries, 3), 15_000L))
                        retries++
                        relinkTick++
                    }
                    return
                }
                // Viele Anbieter erlauben nur 1 Verbindung gleichzeitig und geben die alte erst nach ein paar
                // Sekunden frei. Beim schnellen Vorwärts-Zappen lehnt der Server den neuen Sender dann ab (403/429/509 …),
                // obwohl er eigentlich geht. Darum gleich nach dem Umschalten schnell und mehrfach neu versuchen.
                if (http != null && retries < 12) ytError = "Anbieter antwortet mit Fehler ${http.responseCode} – neuer Versuch …"
                retryJob = scope.launch {
                    if (error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
                        // Zu weit hinter "live" gefallen: direkt an den Live-Punkt springen.
                        player.seekToDefaultPosition()
                    } else {
                        // Neu verbinden: erst schnell (0,7 · 1 · 1,5 · 2 · 3 s), dann seltener bis 15 s.
                        // Abgelehnte Verbindung: höchstens 5 s Pause – Sperren beim Anbieter dauerten 15–50 s (Protokoll
                        // 22.11.); mit 8/15 s Pause kam das Bild bis zu 15 s nach dem Ende der Sperre. Media3 selbst
                        // versucht dazwischen nur alle 1,5 s, das überrennt keinen Anbieter.
                        val steps = if (http != null) longArrayOf(1_500, 2_500, 4_000, 5_000)
                        else longArrayOf(2_000, 4_000, 8_000, 15_000)
                        delay(steps[minOf(retries, steps.size - 1)])
                        retries++
                    }
                    player.prepare()
                }
            }
        }
        player.addListener(listener)
        val detachLive = live.attach(
            player,
            onRejoin = { qaLog("REJOIN ${app.current?.channel?.name}") },
            onSwitch = { switchedAt[0] = android.os.SystemClock.elapsedRealtime(); qaLog("TRANSITION ${app.current?.channel?.name}") },
        )
        onDispose {
            retryJob?.cancel()
            detachLive()
            player.removeListener(listener)
            player.stop()
            player.release()
            // z. B. Filme & Serien oder Startauswahl: Live-TV läuft nicht im Hintergrund weiter (Emulator-Test prüft das)
            qaLog("LIVE_STOP")
        }
    }

    // App im Hintergrund (Home-Taste, Bildschirmschoner): Wiedergabe stoppen, beim Zurückkommen neu laden.
    val lifecycleOwner = LocalLifecycleOwner.current
    var resumeTick by remember { mutableIntStateOf(0) }
    var inBackground by remember { mutableStateOf(false) }
    DisposableEffect(lifecycleOwner, player) {
        var stopped = false
        val obs = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> {
                    stopped = true
                    inBackground = true
                    retryJob?.cancel()
                    player.stop()
                }
                Lifecycle.Event.ON_START -> if (stopped) {
                    stopped = false
                    inBackground = false
                    resumeTick++
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    val currentKey = app.current?.channel?.key
    // Lautstärke je Sender (Aziz 12.12.): leiser über die Player-Lautstärke, lauter über den Lautheits-Verstärker der
    // Tonspur. Nur ein Wert wird gesetzt – bremst das Umschalten nicht.
    val volStep = app.volumeFor(currentKey)
    LaunchedEffect(player, volStep) {
        player.volume = de.aze.iptv.player.ChannelVolume.playerVolume(volStep)
        val gain = de.aze.iptv.player.ChannelVolume.gainMb(volStep)
        val cur = loudness[0]
        if (gain == 0) { runCatching { cur?.enabled = false } ; return@LaunchedEffect }
        val sid = player.audioSessionId
        // ohne eigene Tonspur-Kennung (0) ginge der Verstärker auf den ganzen Geräte-Ton – dann nichts tun
        if (sid == C.AUDIO_SESSION_ID_UNSET) return@LaunchedEffect
        // Anlegen/Setzen des Verstärkers geht über den Audio-Dienst und kann dauern → nicht im Haupt-Thread
        // (Emulator-Test 13.12.: App hing 1,7 s)
        val fail = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            val le = if (cur != null && loudnessSession[0] == sid) cur else {
                runCatching { cur?.release() }
                runCatching { android.media.audiofx.LoudnessEnhancer(sid) }.getOrNull().also { loudness[0] = it; loudnessSession[0] = sid }
            }
            runCatching { le?.setTargetGain(gain); le?.enabled = true }.exceptionOrNull()
        }
        if (fail != null && loudnessSession[0] != -sid) { loudnessSession[0] = -sid; qaLog("LAUTSTAERKE_FEHLER ${fail.javaClass.simpleName} ${fail.message?.take(80)}") }
    }
    DisposableEffect(Unit) { onDispose { runCatching { loudness[0]?.release() }; loudness[0] = null } }
    // YouTube-App: nur beim Wählen des Senders öffnen, nicht erneut beim Zurückkommen in die App
    var startedYt by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(currentKey) { watchdogRestarts = 0; CoverUrls.lastZap = System.currentTimeMillis() }
    // Sendername beim Umschalten (Einstellung „3 Sekunden mit Sendung“)
    var zapInfo by remember { mutableStateOf(false) }
    // Infoleiste per Taste (Einstellungen → Bedienung → Tastenbelegung): zeigen bzw. wieder ausblenden
    var infoForced by remember { mutableStateOf(false) }
    // Sendungs-Info (Aziz 12.12.): bei offener Infoleiste (rechts lang) öffnet OK die Beschreibung der Sendung
    var progInfo by remember { mutableStateOf(false) }
    // Spiel-Fenster des Livetickers (Aziz 13.12.: OK auf die Tor-Einblendung)
    var matchDetail by remember { mutableStateOf<de.aze.iptv.data.TodayMatch?>(null) }
    var infoTick by remember { mutableIntStateOf(0) }
    LaunchedEffect(infoTick) {
        if (infoTick == 0 || !infoForced) return@LaunchedEffect
        delay(app.infoSeconds * 1_000L + 2_000L)
        infoForced = false
    }
    LaunchedEffect(currentKey) {
        if ((app.nameDisplay == 1 || app.nameDisplay == 3) && currentKey != null) {
            zapInfo = true
            delay(app.infoSeconds * 1_000L)
            zapInfo = false
        }
    }
    LaunchedEffect(currentKey, player, resumeTick, useVlc, relinkTick, restartTick, multiView) {
        val ch = app.current?.channel ?: run {
            // kein Sender (nach einem Erwachsenen-Sender): das letzte Bild darf nicht stehen bleiben
            if (startedKey != null) {
                retryJob?.cancel()
                keepFrame(false)
                player.stop()
                player.clearMediaItems()
                startedKey = null
                resolvedUrl = null
            }
            noPicture = true
            return@LaunchedEffect
        }
        // Multi-View offen: eigener Player je Bild – der normale Player gibt Decoder und Verbindung frei
        if (multiView) {
            retryJob?.cancel()
            player.stop()
            return@LaunchedEffect
        }
        retryJob?.cancel()
        // Einzelnes Umschalten startet fast sofort; nur wer schnell hintereinander drückt (oder ein Neustart
        // desselben Senders), wartet die volle Zeit – so lädt beim Durchzappen weiter nur der letzte Sender.
        var settleMs = 220L
        if (fullRestart[0]) { fullRestart[0] = false; retries = 0 }
        val newChannel = startedKey != ch.key
        if (newChannel) {
            retries = 0
            // Hänger des vorigen Senders zählen nicht für den neuen (erster Hänger → schneller Wiederanlauf)
            loadCtlRef[0]?.newChannel()
            // Ablehnung durch den Anbieter gehört zum vorigen Sender
            rejectAt[0] = 0; rejectAt[1] = 0
            rejectHint = null
            val nowZap = android.os.SystemClock.elapsedRealtime()
            if (app.zapFast && nowZap - lastZapAt[0] > 700) settleMs = 60L
            lastZapAt[0] = nowZap
            zapStartedAt[0] = nowZap
            zapRunAt[0] = nowZap
            // für den Langzeit-Test: welcher Sender wurde gewählt (auch wenn nie ein Bild kommt) – nur im Test-Build
            qaLog("ZAP_START ${ch.name}")
        }
        // gleicher Sender (Neustart): letztes Bild halten. Neuer Sender: mit „Bild halten“ (Standard) bleibt das alte
        // Bild stehen, bis das neue da ist – kein Schwarz dazwischen, Umschalten wirkt sofort. Aus = wie früher schwarz.
        keepFrame(startedKey == ch.key || app.holdFrame)
        startedKey = ch.key
        noPicture = true
        ytError = null
        resolvedUrl = null
        // Altes Programm sofort anhalten, damit beim schnellen Durchschalten nichts nachläuft.
        // Neuer Sender: nur anhalten statt stoppen – stop() baut die Entschlüssler (Bild/Ton) ab, beim nächsten
        // Sender müssen sie neu aufgebaut werden. Mit setMediaSource unten bleiben sie erhalten und werden nur
        // geleert (Media3 nimmt sie weiter, wenn das Format passt) → erstes Bild schneller.
        // Neustart desselben Senders, VLC und YouTube: wie bisher ganz stoppen.
        val keepDecoder = newChannel && !useVlc && !YouTube.isYouTube(ch.url) && player.playbackState != Player.STATE_IDLE
        zapHold[0] = keepDecoder
        if (keepDecoder) player.playWhenReady = false else player.stop()
        // erst NACH dem Anhalten zurücksetzen – sonst zählen Bilder des alten Senders für den neuen
        firstFrameSeen = false
        probe.restart()
        // App im Hintergrund (Home-Taste): nichts starten, sonst läuft der Ton hinter anderen Apps
        // im Hintergrund nichts festhalten (Entschlüssler für andere Apps freigeben)
        if (inBackground) { zapHold[0] = false; player.stop(); return@LaunchedEffect }
        if (YouTube.isYouTube(ch.url)) {
            // YouTube läuft in einem eigenen Player; Media3 leeren.
            player.clearMediaItems()
            if (app.youtubeExternal && startedYt != ch.key) {
                // Nach kurzem Warten (schnelles Durchschalten) in der offiziellen YouTube-App öffnen
                delay(600)
                startedYt = ch.key
                val ok = runCatching {
                    context.startActivity(
                        android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(YouTube.watchUrl(ch.url)))
                            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                }.isSuccess
                ytError = if (ok) "In der YouTube-App geöffnet" else "YouTube-App ist nicht installiert"
            }
            return@LaunchedEffect
        }
        startedYt = null
        if (useVlc) player.clearMediaItems()
        // Kurz warten: wer mehrfach schnell ▲/▼ drückt, lädt nur den Sender, bei dem er stehen bleibt.
        // (Ein neuer Tastendruck bricht diese Wartezeit ab.)
        delay(settleMs)
        // Bildschirm schaltet gerade die Frequenz um: erst danach starten
        if (switching || System.currentTimeMillis() < app.displaySettleUntil) {
            // sonst sah es aus, als wären alle Sender schwarz
            ytError = "Bildschirm wird umgestellt – der Sender startet gleich …"
            while (switching || System.currentTimeMillis() < app.displaySettleUntil) delay(200)
            ytError = null
        }
        val url = try {
            app.resolveStreamUrl(ch.url)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            // Portal antwortet nicht (z. B. Netz direkt nach dem Einschalten noch nicht da): nicht schwarz stehen bleiben,
            // sondern von selbst neu versuchen – wie bei einem Abspielfehler (2 / 4 / 8 / 15 s)
            ytError = "Portal: Sender nicht verfügbar – neuer Versuch …"
            zapHold[0] = false
            player.stop()
            val wait = minOf(2_000L shl minOf(retries, 3), 15_000L)
            retryJob = scope.launch { delay(wait); retries++; relinkTick++ }
            return@LaunchedEffect
        }
        // im Hintergrund nichts festhalten (Entschlüssler für andere Apps freigeben)
        if (inBackground) { zapHold[0] = false; player.stop(); return@LaunchedEffect }
        resolvedUrl = url
        if (useVlc) return@LaunchedEffect
        // Bevorzugte Tonsprache und Untertitel-Wahl gelten für jeden neuen Sender.
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .clearOverrides()
            .setPreferredAudioLanguage(app.audioLanguage)
            // Sofort die beste Qualitätsstufe statt vorsichtig hochzuschalten
            .setForceHighestSupportedBitrate(app.forceHighest)
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, !app.subtitlesOn)
            .build()
        val builder = MediaItem.Builder().setUri(url)
        if (url.contains(".m3u8", ignoreCase = true)) builder.setMimeType(MimeTypes.APPLICATION_M3U8)
        if (url.contains(".mpd", ignoreCase = true)) builder.setMimeType(MimeTypes.APPLICATION_MPD)
        // Abspielgeschwindigkeit fest 1,0: Media3 regelt bei Live-HLS sonst zwischen 0,97× und 1,03× nach,
        // um den Abstand zu „live“ zu halten – auf dem Fernseher sind das doppelte/ausgelassene Bilder (Ruckeln)
        val liveCfg = MediaItem.LiveConfiguration.Builder().setMinPlaybackSpeed(1f).setMaxPlaybackSpeed(1f)
        level.liveOffsetMs?.let { liveCfg.setTargetOffsetMs(it) }
        builder.setLiveConfiguration(liveCfg.build())
        // ein noch laufender Neuversuch gehört zum vorigen Sender bzw. Versuch
        retryJob?.cancel()
        player.setMediaSource(live.create(builder.build()))
        // Live-TV läuft immer – auch falls der Player zuvor (z. B. vom System) pausiert wurde
        zapHold[0] = false
        player.playWhenReady = true
        preparedAt = System.currentTimeMillis()
        player.prepare()
    }

    fun commitDigits() {
        digitJob?.cancel()
        val n = digits.toIntOrNull()
        digits = ""
        if (n != null && !app.playNumber(n)) {
            notFound = "$n ?"
            scope.launch {
                delay(1_500)
                notFound = null
            }
        }
    }

    fun typeDigit(d: Int) {
        digits = (digits + d).takeLast(4)
        digitJob?.cancel()
        digitJob = scope.launch {
            delay(2_000)
            commitDigits()
        }
    }

    LaunchedEffect(active, overlay, quickMenu, search, teletext, football, matchZap, tool, multiView) {
        if (active && !multiView && !overlay && !quickMenu && !search && !football && matchZap == null && tool == 0 && app.pinRequest == null) {
            withFrameNanos { }
            runCatching { focus.requestFocus() }
        }
    }

    // YouTube: Manche Geräte (z. B. Fire TV) zeigen das Video der WebView auf einer Ebene HINTER der App
    // ("durchgestanzt"). Dann muss alles darüber durchsichtig sein – sonst Ton ohne Bild.
    val ytActive = curCh != null && YouTube.isYouTube(curCh.url) && !inBackground
    DisposableEffect(ytActive) {
        val w = activity?.window
        if (ytActive && w != null) {
            w.setFormat(android.graphics.PixelFormat.TRANSLUCENT)
            w.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT))
        }
        onDispose {
            if (ytActive && w != null) {
                w.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.BLACK))
                w.setFormat(android.graphics.PixelFormat.OPAQUE)
            }
        }
    }

    /** Aktion einer (frei belegbaren) Taste ausführen. */
    fun perform(a: KeyAction) {
        when (a) {
            KeyAction.NONE -> Unit
            KeyAction.PREVIOUS -> app.playPrevious()
            KeyAction.LIST -> { overlayGroups = false; overlay = true }
            KeyAction.GROUPS -> { overlayGroups = true; overlay = true }
            KeyAction.QUICK -> quickMenu = true
            KeyAction.NEXT_CH -> app.step(+1)
            KeyAction.PREV_CH -> app.step(-1)
            KeyAction.SEARCH -> search = true
            KeyAction.FOOTBALL -> football = true
            KeyAction.SKORTEXT -> { teletext = true; skorLoading = teletextWeb == null }
            KeyAction.MOVIES -> onOpenVod(false)
            KeyAction.SERIES -> onOpenVod(true)
            KeyAction.SETTINGS -> onOpenSettings()
            KeyAction.INFO -> { infoForced = !infoForced; infoTick++; qaLog("INFO_BAR ${if (infoForced) "an" else "aus"}") }
        }
    }

    // Bild-im-Bild nur beim normalen Fernsehbild (nicht Mehrfachansicht, Videotext oder Fußball)
    androidx.compose.runtime.SideEffect { app.pipLive = active && !multiView && !teletext && !football }
    // Filme & Serien ersetzen den Live-Player: dann kein Bild-im-Bild für Live
    DisposableEffect(Unit) { onDispose { app.pipLive = false } }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(if (ytActive) Color.Transparent else Color.Black)
            .focusRequester(focus)
            .onPreviewKeyEvent { e ->
                // Zurück in Suche, Fußball, Werkzeugen: gleich an die Zurück-Behandlung des Fensters. Sonst nahm Compose
                // den ersten Druck nur, um die Markierung aus dem Fenster aufs Fernsehbild zu „verlassen“ – man musste
                // zweimal Zurück drücken (Emulator-Test 30.11.; das Schnellmenü macht es selbst).
                // Ebenso in der Senderliste (02.12., Emulator-Test 22: Zurück in der Liste erreichte nie „Gruppen“ bzw.
                // die Startauswahl – Compose nahm jeden Druck nur zum Verlassen der Markierung, die Liste holte sie zurück)
                // Ebenso in Entdecken (Aziz 16.12.: „komme schlecht raus, muss mehrmals Zurück drücken“)
                if (e.key == androidx.compose.ui.input.key.Key.Back && !teletext && (search || discover || football || tool != 0 || matchZap != null || overlay)) {
                    if (e.type == KeyEventType.KeyUp) backDispatcher?.onBackPressed()
                    return@onPreviewKeyEvent true
                }
                // Senderliste offen, aber ohne Fokus (z. B. nach Touch-Bedienung): ▲/▼ holt den Fokus in die Liste
                if (overlay && !overlayFocused && e.type == KeyEventType.KeyDown &&
                    (e.key == androidx.compose.ui.input.key.Key.DirectionUp || e.key == androidx.compose.ui.input.key.Key.DirectionDown ||
                        e.key == androidx.compose.ui.input.key.Key.DirectionLeft || e.key == androidx.compose.ui.input.key.Key.DirectionRight ||
                        e.key == androidx.compose.ui.input.key.Key.DirectionCenter || e.key == androidx.compose.ui.input.key.Key.Enter)
                ) { overlayKick++; qaLog("ROOT_KEY kick=$overlayKick"); return@onPreviewKeyEvent true }
                false
            }
            .onKeyEvent { e ->
                // Einstellungen/PIN liegen darüber: keine Tasten an den Player (sonst unsichtbares Umschalten)
                if (!active || multiView) return@onKeyEvent false
                val code = e.nativeKeyEvent.keyCode
                // Videotext offen: alle Tasten gehen an den Videotext.
                if (teletext) {
                    // Während SkorText noch startet: nur Zurück zählt (sonst landeten ungeduldige OK-Drücke in der Seite)
                    if (skorLoading) {
                        if (e.type == KeyEventType.KeyDown && code == AndroidKeyEvent.KEYCODE_BACK) { teletext = false; skorLoading = false }
                        return@onKeyEvent true
                    }
                    if (e.type == KeyEventType.KeyDown) {
                        val k = Teletext.mapKey(code)
                        val w = teletextWeb
                        if (k != null && w != null) Teletext.sendKey(w, k) { teletext = false }
                        else if (code == AndroidKeyEvent.KEYCODE_BACK) teletext = false
                    }
                    return@onKeyEvent true
                }
                // Ziffern in der Senderliste: Liste schließen und direkt wählen (wie bei Enigma2).
                if (overlay && e.type == KeyEventType.KeyDown &&
                    (code in AndroidKeyEvent.KEYCODE_0..AndroidKeyEvent.KEYCODE_9 || code in AndroidKeyEvent.KEYCODE_NUMPAD_0..AndroidKeyEvent.KEYCODE_NUMPAD_9)
                ) {
                    overlay = false
                    typeDigit(if (code <= AndroidKeyEvent.KEYCODE_9) code - AndroidKeyEvent.KEYCODE_0 else code - AndroidKeyEvent.KEYCODE_NUMPAD_0)
                    return@onKeyEvent true
                }
                // Offene Fenster (Senderliste, Schnellmenü, Suche, Fußball heute) bekommen die Tasten selbst
                if (overlay || quickMenu || search || discover || football || matchZap != null || tool != 0 || progInfo || matchDetail != null) return@onKeyEvent false
                val isOk = code == AndroidKeyEvent.KEYCODE_DPAD_CENTER || code == AndroidKeyEvent.KEYCODE_ENTER ||
                    code == AndroidKeyEvent.KEYCODE_NUMPAD_ENTER

                if (isOk && infoForced && digits.isEmpty() && app.current != null) {
                    // kurz oder lang: beim Loslassen öffnen (langes OK löst dann nicht das Schnellmenü aus)
                    if (e.type == KeyEventType.KeyUp) { progInfo = true; infoForced = false; okLong = false; qaLog("SENDUNG_INFO auf") }
                    return@onKeyEvent true
                }
                if (isOk) {
                    when (e.type) {
                        KeyEventType.KeyDown -> {
                            if (e.nativeKeyEvent.repeatCount == 0) {
                                okLong = false
                            } else if (!okLong && digits.isEmpty()) {
                                okLong = true
                                perform(app.keyAction(RemoteKey.OK_LONG))
                            }
                        }
                        KeyEventType.KeyUp -> {
                            if (!okLong) {
                                val yt = app.current?.channel?.url?.takeIf { YouTube.isYouTube(it) }
                                when {
                                    digits.isNotEmpty() -> commitDigits()
                                    // Tor-Einblendung steht → Spiel-Fenster (Aziz 13.12.)
                                    app.tickerGoalShown != null -> matchDetail = app.tickerGoalShown
                                    // YouTube-Sender, der nicht eingebettet laufen darf: OK öffnet ihn in der YouTube-App
                                    yt != null && ytError != null -> {
                                        val ok = runCatching {
                                            context.startActivity(
                                                android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(YouTube.watchUrl(yt)))
                                                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
                                            )
                                        }.isSuccess
                                        if (!ok) ytError = "YouTube-App ist nicht installiert"
                                    }
                                    else -> perform(app.keyAction(RemoteKey.OK_SHORT))
                                }
                            }
                            okLong = false
                        }
                    }
                    return@onKeyEvent true
                }
                // Pfeiltasten mit eigener Belegung für „lang gedrückt“: kurz = beim Loslassen, lang = nach ~0,5 s
                val arrow = when (code) {
                    AndroidKeyEvent.KEYCODE_DPAD_UP -> RemoteKey.UP to RemoteKey.UP_LONG
                    AndroidKeyEvent.KEYCODE_DPAD_DOWN -> RemoteKey.DOWN to RemoteKey.DOWN_LONG
                    AndroidKeyEvent.KEYCODE_DPAD_LEFT -> RemoteKey.LEFT to RemoteKey.LEFT_LONG
                    AndroidKeyEvent.KEYCODE_DPAD_RIGHT -> RemoteKey.RIGHT to RemoteKey.RIGHT_LONG
                    else -> null
                }
                if (arrow != null && app.keyAction(arrow.second) != KeyAction.NONE) {
                    when (e.type) {
                        KeyEventType.KeyDown -> if (e.nativeKeyEvent.repeatCount == 0) { arrowLong = false; arrowDown = code; qaLog("ARROW down $code") }
                            else if (!arrowLong && arrowDown == code) { arrowLong = true; perform(app.keyAction(arrow.second)) }
                        KeyEventType.KeyUp -> { if (!arrowLong && arrowDown == code) perform(app.keyAction(arrow.first)); arrowLong = false; arrowDown = 0 }
                    }
                    return@onKeyEvent true
                }
                if (e.type != KeyEventType.KeyDown) return@onKeyEvent false

                when (code) {
                    in AndroidKeyEvent.KEYCODE_0..AndroidKeyEvent.KEYCODE_9 -> {
                        typeDigit(code - AndroidKeyEvent.KEYCODE_0); true
                    }
                    in AndroidKeyEvent.KEYCODE_NUMPAD_0..AndroidKeyEvent.KEYCODE_NUMPAD_9 -> {
                        typeDigit(code - AndroidKeyEvent.KEYCODE_NUMPAD_0); true
                    }
                    // Frei belegbare Tasten (Einstellungen → Bedienung)
                    AndroidKeyEvent.KEYCODE_DPAD_UP -> { perform(app.keyAction(RemoteKey.UP)); true }
                    AndroidKeyEvent.KEYCODE_DPAD_DOWN -> { perform(app.keyAction(RemoteKey.DOWN)); true }
                    AndroidKeyEvent.KEYCODE_DPAD_LEFT -> { perform(app.keyAction(RemoteKey.LEFT)); true }
                    AndroidKeyEvent.KEYCODE_DPAD_RIGHT -> { perform(app.keyAction(RemoteKey.RIGHT)); true }
                    AndroidKeyEvent.KEYCODE_MENU, AndroidKeyEvent.KEYCODE_INFO -> { perform(app.keyAction(RemoteKey.MENU)); true }
                    AndroidKeyEvent.KEYCODE_PROG_RED -> { perform(app.keyAction(RemoteKey.RED)); true }
                    AndroidKeyEvent.KEYCODE_PROG_GREEN -> { perform(app.keyAction(RemoteKey.GREEN)); true }
                    AndroidKeyEvent.KEYCODE_PROG_YELLOW -> { perform(app.keyAction(RemoteKey.YELLOW)); true }
                    AndroidKeyEvent.KEYCODE_PROG_BLUE -> { perform(app.keyAction(RemoteKey.BLUE)); true }
                    AndroidKeyEvent.KEYCODE_MEDIA_REWIND -> { perform(app.keyAction(RemoteKey.REWIND)); true }
                    AndroidKeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> { perform(app.keyAction(RemoteKey.FORWARD)); true }
                    // Feste Tasten
                    AndroidKeyEvent.KEYCODE_CHANNEL_UP -> { app.step(+1); true }
                    AndroidKeyEvent.KEYCODE_CHANNEL_DOWN -> { app.step(-1); true }
                    AndroidKeyEvent.KEYCODE_GUIDE, AndroidKeyEvent.KEYCODE_TV_INPUT -> { overlayGroups = false; overlay = true; true }
                    AndroidKeyEvent.KEYCODE_LAST_CHANNEL -> { app.playPrevious(); true }
                    AndroidKeyEvent.KEYCODE_CAPTIONS -> { quickMenu = true; true }
                    AndroidKeyEvent.KEYCODE_TV_TELETEXT -> {
                        teletext = true; skorLoading = teletextWeb == null; true
                    }
                    AndroidKeyEvent.KEYCODE_SEARCH -> {
                        search = true; true
                    }
                    AndroidKeyEvent.KEYCODE_SETTINGS -> {
                        onOpenSettings(); true
                    }
                    else -> false
                }
            }
            .focusProperties { canFocus = active }
            .focusable()
            .pointerInput(Unit) {
                detectTapGestures(
                    // Nur wenn kein Fenster offen ist – sonst würde ein Tipp daneben ein zweites Fenster öffnen
                    onTap = {
                        if (!overlay && !quickMenu && !search && !football && !teletext && matchZap == null && tool == 0) {
                            if (touchDevice) { touchBar = !touchBar; touchTick++ } else overlay = true
                        }
                    },
                    onDoubleTap = { if (!overlay && !quickMenu && !search && !football && !teletext && matchZap == null && tool == 0) app.playPrevious() },
                    onLongPress = { if (!overlay && !search && !football && !teletext && matchZap == null && tool == 0) quickMenu = true },
                )
            }
            .pointerInput(Unit) {
                // Wischen: hoch = nächster Sender, runter = vorheriger, nach rechts = Senderliste
                var dx = 0f
                var dy = 0f
                detectDragGestures(
                    onDragStart = { dx = 0f; dy = 0f },
                    onDrag = { change, amount -> dx += amount.x; dy += amount.y; change.consume() },
                    onDragEnd = {
                        if (!overlay && !quickMenu && !search && !football && !teletext && matchZap == null && tool == 0) {
                            val limit = 60.dp.toPx()
                            when {
                                kotlin.math.abs(dy) > kotlin.math.abs(dx) && dy < -limit -> app.step(+1)
                                kotlin.math.abs(dy) > kotlin.math.abs(dx) && dy > limit -> app.step(-1)
                                kotlin.math.abs(dx) > kotlin.math.abs(dy) && dx > limit -> overlay = true
                            }
                        }
                    },
                )
            },
    ) {
        // Hochformat (Tablet/Handy in der Hand): immer seitengerecht einpassen, nie strecken oder abschneiden
        val portrait = androidx.compose.ui.platform.LocalConfiguration.current.orientation ==
            android.content.res.Configuration.ORIENTATION_PORTRAIT
        // Bildformat dieses Senders (im Schnellmenü gewählt) – sonst das allgemeine aus den Einstellungen
        val aspect = app.aspectFor(app.current?.channel?.key).let { if (portrait && (it == AspectMode.STRETCH || it == AspectMode.ZOOM)) AspectMode.FIT else it }
        val preview = football && footballPreview
        val previewModifier = Modifier.align(Alignment.TopEnd).padding(top = 24.dp, end = 24.dp)
            .width(footballPreviewWidth(androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp)).aspectRatio(16f / 9f)
        val videoModifier = if (preview) previewModifier else if (aspect.ratio != null) {
            Modifier.align(Alignment.Center).aspectRatio(aspect.ratio)
        } else {
            Modifier.fillMaxSize()
        }
        val resize = when (aspect) {
            AspectMode.FIT -> AspectRatioFrameLayout.RESIZE_MODE_FIT
            AspectMode.ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
            else -> AspectRatioFrameLayout.RESIZE_MODE_FILL
        }
        val ytUrl = app.current?.channel?.url?.takeIf { YouTube.isYouTube(it) }
        // Vorschau: Rest des Bildschirms ruhig dunkel
        if (preview) Box(Modifier.fillMaxSize().background(Palette.Ground))
        // VLC (Aziz 14.12.): verlassene Sender erst im Hintergrund anhalten, dann entfernen – das Entfernen einer
        // VLC-Bildfläche, die noch ein 4K-Bild ausgibt, blockierte die App („App reagierte nicht“ nach TRT 4K)
        val vlcWanted = if (useVlc && !multiView && ytUrl == null && !inBackground) resolvedUrl?.let { (currentKey ?: "") to it } else null
        LaunchedEffect(vlcWanted) {
            val id = vlcWanted?.let { it.first + "|" + it.second }
            for (i in vlcSlots.indices) if (!vlcSlots[i].retired && vlcSlots[i].id != id) vlcSlots[i] = vlcSlots[i].copy(retired = true)
            if (vlcWanted != null && id != null && vlcSlots.none { it.id == id && !it.retired }) {
                vlcSlotSerial[0]++
                vlcSlots.add(VlcSlot(id + "#" + vlcSlotSerial[0], id, vlcWanted.second))
            }
        }
        for (slot in vlcSlots.toList()) key(slot.uid) {
            VlcVideo(
                            url = slot.url,
                            cachingMs = level.vlcCachingMs(),
                            aspect = aspect,
                            handle = vlcHandle,
                            audioDelayMs = syncMs,
                            volume = de.aze.iptv.player.ChannelVolume.vlcVolume(app.volumeFor(currentKey)),
                            onFirstFrame = { noPicture = false; retries = 0 },
                            modifier = if (slot.retired) Modifier.size(1.dp) else if (preview) previewModifier else Modifier.fillMaxSize(),
                    retired = slot.retired,
                    onRetired = { vlcSlots.removeAll { it.uid == slot.uid } },
                            onError = {
                                noPicture = true
                                // Portal-Link abgelaufen? Neuen anfordern.
                                if (currentKey != null && StalkerClient.isStalker(currentKey) && retries < 5) {
                                    retries++
                                    // als retryJob: schaltet man vorher um, wird er abgebrochen (sonst traf er den neuen Sender)
                                    retryJob?.cancel()
                                    retryJob = scope.launch { delay(3_000); relinkTick++ }
                                }
                            },
                        )
        }
        if (multiView) {
            // Multi-View zeigt eigene Bilder – hier kein zweiter Player (YouTube/VLC)
        } else if (ytUrl != null) {
            // Im Hintergrund wird der YouTube-Player entfernt, damit kein Ton weiterläuft.
            // Gleiche WebView für alle YouTube-Sender (kein key) – das Umschalten geht so deutlich schneller
            if (!inBackground && !app.youtubeExternal) {
                YouTubeView(
                    url = ytUrl,
                    modifier = Modifier.fillMaxSize(),
                    onPlaying = { noPicture = false },
                    onError = { ytError = "$it · OK = in YouTube-App öffnen" },
                )
            }
        } else if (useVlc) {
            // VLC wird weiter oben gezeichnet (eigene Liste, siehe vlcSlots)
        } else key(if (afrOn || afr50On) displayWatch.surfaceTick else 0) {
            // Nach einem Frequenzwechsel die Bildfläche neu anlegen: manche Geräte lassen die alte stehen (Standbild)
            AndroidView(
            modifier = videoModifier,
            factory = { ctx ->
                PlayerView(ctx).apply {
                    useController = false
                    setShutterBackgroundColor(android.graphics.Color.BLACK)
                    isFocusable = false
                    descendantFocusability = android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS
                }
            },
            update = { view ->
                view.player = player
                playerViewRef[0] = view
                view.resizeMode = resize
            },
            onRelease = { view -> view.player = null; if (playerViewRef[0] === view) playerViewRef[0] = null },
        )
        }

        // Bild-im-Bild (Handy/Tablet): im kleinen Fenster nur das Bild – keine Leisten, Listen oder Hinweise
        if (app.inPip) return@Box

        if (app.lineup.all.isEmpty()) {
            if (app.loading) {
                Text("Senderliste wird geladen …", color = Palette.TextMuted, fontSize = 20.sp, modifier = Modifier.align(Alignment.Center).padding(32.dp))
            } else if (active) {
                // Noch keine Playlist: klare Knöpfe statt Sackgasse
                val btn = remember { FocusRequester() }
                LaunchedEffect(active) { if (active) { withFrameNanos { }; runCatching { btn.requestFocus() } } }
                Column(
                    Modifier.align(Alignment.Center).padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Text("Noch keine Sender. Bitte in den Einstellungen eine Playlist hinzufügen.", color = Palette.TextSoft, fontSize = 18.sp)
                    TvButton("Einstellungen öffnen", modifier = Modifier.focusRequester(btn), onClick = onOpenSettings)
                    TvButton("App beenden", onClick = { activity?.finish() })
                }
            }
        }

        // Kein Sender gewählt (nach einem Erwachsenen-Sender) und Liste zu: kurzer Hinweis in der Mitte
        if (app.current == null && app.lineup.all.isNotEmpty() && !overlay && active && !multiView) {
            GlyphText(
                Device.hint("Kein Sender gewählt · ◀ oder Zurück öffnet die Senderliste", "Kein Sender gewählt · tippen öffnet die Senderliste"),
                color = Palette.TextSoft, fontSize = 18.sp,
                modifier = Modifier.align(Alignment.Center).padding(32.dp),
            )
        }

        // Kleine Anzeige oben rechts: getippte Ziffern, sonst Nummer + Name nur bei schwarzem Bild.
        val cur = app.current
        // Erstes Live-TV nach der Installation (Aziz 06.12.): einmal die wichtigsten Tasten oben links
        val liveTip = remember { app.liveTipPending && !Device.isTouch }
        if (liveTip) {
            LiveTip(
                app, visible = active && cur != null && !overlay && !quickMenu && !search && !teletext && !football &&
                    matchZap == null && tool == 0 && !multiView,
                modifier = Modifier.align(Alignment.TopStart),
            )
        }
        val corner: (@Composable () -> Unit)? = when {
            digits.isNotEmpty() -> { { Text(digits, color = Palette.Highlight, fontSize = 30.sp, fontWeight = FontWeight.SemiBold) } }
            notFound != null -> { { Text(notFound ?: "", color = Palette.Error, fontSize = 30.sp, fontWeight = FontWeight.SemiBold) } }
            rejectHint != null && cur != null && !overlay && !search && !teletext && !football && matchZap == null && tool == 0 -> {
                {
                    Column {
                        Row {
                            Text("${cur.number}", color = Palette.Highlight, fontSize = 26.sp, fontWeight = FontWeight.SemiBold)
                            Text("  ${cur.channel.name}", color = Palette.Text, fontSize = 26.sp, fontWeight = FontWeight.SemiBold)
                        }
                        Text(rejectHint ?: "", color = Palette.Error, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            ytError != null && !overlay && !search -> { { Text(ytError ?: "", color = Palette.Error, fontSize = 22.sp, fontWeight = FontWeight.SemiBold) } }
            cur != null && !overlay && !search && !teletext && !football && matchZap == null && tool == 0 &&
                when (app.nameDisplay) { 0 -> noPicture; 1 -> zapInfo || noPicture; 3 -> noPicture && !zapInfo; else -> false } -> {
                {
                    Column {
                        Row {
                            Text("${cur.number}", color = Palette.Highlight, fontSize = 26.sp, fontWeight = FontWeight.SemiBold)
                            Text("  ${cur.channel.name}", color = Palette.Text, fontSize = 26.sp, fontWeight = FontWeight.SemiBold)
                        }
                        if (app.nameDisplay == 1) {
                            app.epg.now(cur.channel)?.let { p ->
                                Text(p.title, color = Palette.EpgText, fontSize = 15.sp, maxLines = 1)
                            }
                        }
                    }
                }
            }
            else -> null
        }
        if (app.showDiag && !overlay) {
            // eigener kleiner Baustein: die sekündlich neue Messzeile zeichnet nur sich selbst neu, nicht den ganzen Player
            DiagLine({ diagText }, Modifier.align(Alignment.TopStart))
        }
        // Liveticker (Aziz 12.12.): Leiste nur bei freiem Bild, Tor-Einblendung auch über der Infoleiste
        val zapBarShown = ((app.nameDisplay == 3 && zapInfo) || infoForced) && cur != null
        val tickerFree = cur != null && !overlay && !quickMenu && !search && !discover && !teletext && !football && matchZap == null && tool == 0 && !multiView && matchDetail == null && !progInfo
        LiveTickerLayer(
            app,
            showBar = tickerFree && !zapBarShown,
            showGoal = tickerFree,
            lift = zapBarShown,
            modifier = Modifier.fillMaxSize(),
            onOpen = { matchDetail = it },
        )
        matchDetail?.let { md -> MatchDetailDialog(app, md, onClose = { matchDetail = null }) }
        // Infoleiste unten beim Umschalten (Einstellung „Infoleiste unten“)
        if (((app.nameDisplay == 3 && zapInfo) || infoForced) && cur != null && !overlay && !quickMenu && !search && !teletext && !football && matchZap == null && tool == 0) {
            val vf = player.videoFormat
            ZapBar(app, cur, vf?.let { f -> if (f.height > 0) "${f.height}p" else null }, Modifier.align(Alignment.BottomCenter), audio = audioLabel(player.audioFormat))
        }
        if (corner != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 20.dp, end = 28.dp)
                    .background(Palette.Ground.copy(alpha = 0.85f), RoundedCornerShape(8.dp))
                    .padding(horizontal = 12.dp, vertical = 2.dp),
            ) { corner() }
        }

        if (overlay) {
            val openSettings = {
                overlay = false
                onOpenSettings()
            }
            val openSearch = {
                overlay = false
                search = true
            }
            ChannelOverlay(
                app = app, onClose = { overlay = false }, onOpenSettings = openSettings, onSearch = openSearch,
                onVod = { overlay = false; onOpenVod(it) },
                onExitApp = { activity?.finish() },
                onHome = onHome,
                onFootball = { overlay = false; football = true },
                onSkorText = { overlay = false; teletext = true; skorLoading = teletextWeb == null },
                onDiscover = { overlay = false; discover = true },
                startInGroups = overlayGroups,
                focusKick = overlayKick,
                onFocusInside = { overlayFocused = it },
            )
        }

        if (search) {
            SearchOverlay(app = app, onClose = { search = false })
        }
        if (discover) {
            DiscoverScreen(
                app,
                // Film/Serie: in Filme & Serien öffnen; Zurück dort führt wieder hierher (gleiche Ansicht)
                onOpenRef = { ref -> app.pendingVodReturn = ref; app.discoverBack = "1"; discover = false; onOpenVod(ref.series) },
                onClose = { discover = false },
            )
        }

        // Tablet/Handy: Knopfleiste (oben) und große Zapp-Knöpfe (rechts); verschwindet nach 6 s
        if (touchDevice && touchBar && !overlay && !quickMenu && !search && !discover && !football && !teletext && matchZap == null && tool == 0) {
            LaunchedEffect(touchTick) {
                delay(6_000)
                touchBar = false
            }
            Column(
                Modifier.align(Alignment.TopEnd).padding(12.dp)
                    .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(12.dp)).padding(8.dp),
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                // bricht auf schmalen Bildschirmen (Hochformat) um – vorher lagen „Einstellungen“ und „Beenden“ außerhalb
                val narrowBar = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp < 720
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TvButton("☰ Sender", onClick = { touchBar = false; overlay = true })
                    if (app.footballShown) TvButton("⚽ Heute", onClick = { touchBar = false; football = true })
                    TvButton("⋯ Menü", onClick = { touchBar = false; quickMenu = true })
                    if (!narrowBar) {
                        TvButton("⚙ Einstellungen", onClick = { touchBar = false; onOpenSettings() })
                        TvButton("✕ Beenden", danger = true, onClick = { activity?.finish() })
                    }
                }
                if (narrowBar) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TvButton("⚙ Einstellungen", onClick = { touchBar = false; onOpenSettings() })
                    TvButton("✕ Beenden", danger = true, onClick = { activity?.finish() })
                }
                GlyphText("Wischen ▲▼ = Sender wechseln · nach rechts = Senderliste · doppelt tippen = letzter Sender", color = Color.White.copy(alpha = 0.8f), fontSize = 12.sp)
            }
            Column(
                Modifier.align(Alignment.CenterEnd).padding(end = 16.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                TvButton("  ▲  ", onClick = { touchTick++; app.step(+1) })
                TvButton("  ▼  ", onClick = { touchTick++; app.step(-1) })
            }
        }

        if (football) {
            FootballGuide(
                app = app, onClose = { football = false },
                onWatch = { title, list -> app.backToVod = false; matchZap = title to list },
                onPreview = { footballPreview = it },
            )
        }

        // Fußball heute: gefundene Sender rechts – bleibt beim Durchschalten offen, Zurück schließt
        matchZap?.let { (title, list) ->
            MatchZapPanel(
                app = app, title = title, channels = list,
                modifier = Modifier.align(Alignment.CenterEnd),
                onClose = { matchZap = null },
            )
        }

        if (teletext) {
            // Erst den Hinweis zeigen, DANN die Web-Anzeige anlegen (das erste Anlegen dauert auf dem Gerät einige Sekunden –
            // vorher war in dieser Zeit nichts zu sehen und das Schnellmenü wirkte eingefroren)
            LaunchedEffect(Unit) {
                if (teletextWeb != null) return@LaunchedEffect
                skorLoading = true
                androidx.compose.runtime.withFrameNanos { }
                androidx.compose.runtime.withFrameNanos { }
                val created = Teletext.create(context, onReady = { skorLoading = false }, onCrash = {
                    // Absturz der Anzeige: nur den Videotext schließen und beim nächsten Mal neu anlegen.
                    val dead = teletextWeb
                    teletext = false
                    teletextWeb = null
                    android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ runCatching { dead?.destroy() } }, 500)
                })
                if (created == null) {
                    qaLog("SKOR_FAIL Anzeige ließ sich nicht anlegen")
                    app.message = "SkorText konnte nicht starten – bitte gleich nochmal versuchen"
                    skorLoading = false
                    teletext = false
                } else teletextWeb = created
            }
            teletextWeb?.let { TeletextView(web = it, modifier = Modifier.fillMaxSize()) }
            if (skorLoading) {
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f)), contentAlignment = Alignment.Center) {
                    Column(
                        Modifier.windowCard(Tints.Green).padding(horizontal = 34.dp, vertical = 22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        IconDisc(LineIcon.SKORTEXT, Tints.Green, 46.dp)
                        Text("SkorText startet …", color = Palette.Text, fontSize = 24.sp, fontWeight = FontWeight.SemiBold)
                        Text("einen Moment bitte – Zurück bricht ab", color = Palette.TextMuted, fontSize = 14.sp)
                    }
                }
            }
        }

        if (progInfo) {
            val nc = app.current
            if (nc != null) ProgrammeInfo(app, nc, onClose = { progInfo = false }) else progInfo = false
        }

        if (tool != 0 && curCh != null) {
            if (tool == 1) AudioSyncPanel(app, curCh, onClose = { tool = 0 })
            else EpgMapDialog(app, curCh, onClose = { tool = 0 })
        }

        if (quickMenu) {
            // tracksVersion lesen, damit die Werte nach einem Spurwechsel neu angezeigt werden.
            @Suppress("UNUSED_VARIABLE") val v = tracksVersion
            // Neu gestaltet (Aziz 30.11.): oben/links die Kacheln für den Sender (Ton, Bild, Programm) und zum Ansehen
            // (Fußball, Spiele, Multi-View), Seltenes unter „Mehr …“, darunter „Wechseln zu“ Filme/Serien/Einstellungen.
            val items = listOfNotNull(
                QuickItem("Ton", if (useVlc) vlcHandle.audioLabel() else TrackHelper.currentLabel(player, C.TRACK_TYPE_AUDIO, "Standard"), LineIcon.SOUND, QuickGroup.CHANNEL) {
                    if (useVlc) vlcHandle.nextAudio()
                    else TrackHelper.nextAudio(player)?.language?.let { app.updateAudioLanguage(it) }
                    tracksVersion++
                },
                // Lautstärke je Sender (Aziz 12.12.) – gilt nur für diesen Sender
                QuickItem("Lautstärke", de.aze.iptv.player.ChannelVolume.label(app.volumeFor(app.current?.channel?.key)) + " · nur hier", LineIcon.SOUND, QuickGroup.CHANNEL) {
                    app.current?.channel?.key?.let { k -> app.updateChannelVolume(k, de.aze.iptv.player.ChannelVolume.next(app.volumeFor(k))) }
                },
                // gilt nur für diesen Sender – beim Umschalten auf einen anderen Sender gilt dort dessen Format
                QuickItem("Bild", aspect.label + if (app.current?.channel?.key?.let { app.channelAspects.containsKey(it) } == true) " · nur hier" else "", LineIcon.ASPECT, QuickGroup.CHANNEL) {
                    val all = AspectMode.entries
                    val key = app.current?.channel?.key
                    val next = all[(all.indexOf(aspect) + 1) % all.size]
                    if (key != null) app.updateChannelAspect(key, next) else app.updateAspect(next)
                },
                // „Programm“ (EPG zuordnen) entfernt – Aziz 13.12.: braucht er nicht; geht weiter über die Einstellungen (Erweitert)
                // Fußball-Kacheln nur, wenn in den Einstellungen nicht ausgeblendet (Aziz 14.12.)
                if (app.skorShown) QuickItem("Fußball", "SkorText", LineIcon.FOOTBALL, QuickGroup.WATCH) {
                    quickMenu = false
                    teletext = true
                    skorLoading = teletextWeb == null
                } else null,
                // Liveticker (Aziz 20.12.): bleibt immer im Schnellmenü und schaltet nur an/aus –
                // vorher verschwand der Knopf beim Ausschalten und ging nur über die Einstellungen wieder an
                QuickItem("Liveticker", de.aze.iptv.data.LiveTicker.label(app.tickerMode), LineIcon.FOOTBALL, QuickGroup.WATCH) {
                    app.updateTickerMode(de.aze.iptv.data.LiveTicker.next(app.tickerMode))
                },
                if (app.footballShown) QuickItem("Spiele", "heute", LineIcon.CALENDAR, QuickGroup.WATCH) {
                    quickMenu = false
                    football = true
                } else null,
                if (app.multiViewOn) QuickItem("Multi-View", "Beta · 2 Sender", LineIcon.MULTIVIEW, QuickGroup.WATCH) {
                    quickMenu = false
                    mvSecond = null
                    multiView = true
                } else null,
                // gilt nur für diesen Sender: kein Ton (z. B. Dolby auf Chromecast) → Ton in der App umwandeln
                if (!useVlc && curCh != null) QuickItem("Dolby-Ton umwandeln", if (curCh.key in app.dolbyChannels) "an · nur hier" else "aus", LineIcon.CONVERT, QuickGroup.MORE) {
                    app.toggleDolby(curCh.key)
                } else null,
                QuickItem("Lippensynchron", msLabel(app.channelDelay(curCh?.key)), LineIcon.LIPSYNC, QuickGroup.MORE) {
                    quickMenu = false
                    if (curCh != null) tool = 1
                },
                QuickItem(
                    "Player",
                    when {
                        app.playerEngine != PlayerEngine.AUTO -> app.playerEngine.label
                        useVlc -> "VLC"
                        else -> "Media3"
                    },
                    LineIcon.ENGINE, QuickGroup.MORE,
                ) {
                    // Automatisch-Modus: diesen Sender zwischen Media3 und VLC umschalten.
                    val k = app.current?.channel?.key
                    if (app.playerEngine == PlayerEngine.AUTO && k != null) app.toggleVlc(k)
                },
                QuickItem("Puffer", level.label, LineIcon.BUFFER, QuickGroup.MORE) {
                    val all = BufferLevel.entries
                    app.updateBuffer(all[(all.indexOf(level) + 1) % all.size])
                },
                QuickItem("Infoleiste", if (app.nameDisplay == 3) "an" else "aus", LineIcon.INFOBAR, QuickGroup.MORE) {
                    app.updateNameDisplay(if (app.nameDisplay == 3) 0 else 3)
                },
                // Sender suchen auch hier (Aziz 13.12.)
                QuickItem("Sender suchen", "öffnen ›", LineIcon.SEARCH, QuickGroup.NAV) {
                    quickMenu = false
                    search = true
                },
                // Deep Discovery (Aziz 14.12.): Themen finden in TV, Filmen und Serien
                QuickItem("Entdecken", "Themen ›", LineIcon.STAR, QuickGroup.NAV) {
                    quickMenu = false
                    discover = true
                },
                QuickItem("Filme", "öffnen ›", LineIcon.MOVIE, QuickGroup.NAV) {
                    quickMenu = false
                    onOpenVod(false)
                },
                QuickItem("Serien", "öffnen ›", LineIcon.SERIES, QuickGroup.NAV) {
                    quickMenu = false
                    onOpenVod(true)
                },
                QuickItem("Einstellungen", "öffnen ›", LineIcon.SETTINGS, QuickGroup.NAV) {
                    quickMenu = false
                    onOpenSettings()
                },
            )
            val sub = app.current?.let { "${it.number} · ${it.channel.name}" }
            QuickMenu(
                items = items, style = app.quickStyle, subtitle = sub, onClose = { quickMenu = false },
                layout = app.quickLayout, onLayout = { app.updateQuickLayout(it) },
            )
        }

        if (multiView) {
            MultiViewScreen(
                app = app,
                start = app.current,
                startSecond = mvSecond,
                onExit = { ch ->
                    multiView = false
                    // Sender des gewählten Bildes läuft im Vollbild weiter
                    if (ch != null && ch.channel.key != app.current?.channel?.key) app.play(ch) else restartTick++
                },
            )
        }
    }
}


/** Kurze Zeilen fürs Protokoll (logcat, Kennung AzeQA) – der automatische Emulator-Test liest sie mit. */
private val qaUiNoise = arrayOf("LIST_", "ROOT_KEY", "SORT_", "SET_", "SEC_", "ARROW", "INFO_BAR", "MV_TAP", "MV_PICK", "VOD_CAT ", "OPEN_URL", "ZAP_START", "VERLAUF_", "START_AUSWAHL", "DREHUNG", "VOD_KEY", "ZAP_BEREICH")
private val qaPrivate = arrayOf("VOD_", "AEHNLICH", "TRAILER", "VERLAUF", "WEITERSCHAUEN", "STAFFEL", "TMDB_", "DISCOVERY", "SENDERSUCHE", "RUECKKEHR_FILM", "DOWNLOAD")
internal fun qaLog(msg: String) {
    // Reine Bedien-Meldungen (jeder Tastendruck in der Senderliste …) braucht nur der automatische Test:
    // im normalen Build weglassen – spart bei jedem ▲▼ Arbeit und hält das Hänger-Protokoll frei für echte Hänger.
    // Selbsttest-App: jede Meldung mitzählen (Umschaltzeiten, Lücken, Wächter …)
    de.aze.iptv.selftest.SelfTest.events?.invoke(msg)
    if (!de.aze.iptv.BuildConfig.TEST_HOOKS && qaUiNoise.any { msg.startsWith(it) }) return
    // Privat: Suchbegriffe und Film-/Serientitel nie ins Geräte-Log oder Hänger-Protokoll – nur der Name des Ereignisses
    val m = if (!de.aze.iptv.BuildConfig.TEST_HOOKS && qaPrivate.any { msg.startsWith(it) }) msg.substringBefore(' ') else msg
    android.util.Log.i("AzeQA", m)
    // auch ins Hänger-Protokoll auf dem Gerät (ohne die sekündlichen Messzeilen)
    if (!m.startsWith("TICK") && !m.startsWith("MV_TICK") && !m.startsWith("BEAT")) de.aze.iptv.data.HangLog.add(m)
}

@Composable
private fun DiagLine(text: () -> String, modifier: Modifier) {
    val t = text()
    if (t.isEmpty()) return
    Text(
        t, color = Color.White, fontSize = 13.sp,
        modifier = modifier.padding(12.dp)
            .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(6.dp))
            .padding(horizontal = 8.dp, vertical = 3.dp),
    )
}

/** Deckkraft des unteren Rands der Infoleiste aus der Durchsichtigkeit in Prozent (15 % → 0,85 wie vorher) */
internal fun infoBarAlpha(transparency: Int): Float = (1f - transparency / 100f).coerceIn(0.2f, 1f)

/**
 * Erstes Live-TV nach der Installation (Aziz 06.12.: wer sich nicht auskennt, soll ohne Probleme bedienen können):
 * einmal 12 s die wichtigsten Tasten. Nur Zeichnen – keine Markierung, keine Taste wird abgefangen.
 */
@Composable
private fun LiveTip(app: AppController, visible: Boolean, modifier: Modifier) {
    var phase by remember { mutableIntStateOf(0) } // 0 wartet, 1 zeigt, 2 vorbei
    val vis by androidx.compose.runtime.rememberUpdatedState(visible)
    LaunchedEffect(Unit) {
        androidx.compose.runtime.snapshotFlow { vis }.first { it }
        kotlinx.coroutines.delay(1_500)
        phase = 1
        app.liveTipDone()
        qaLog("LIVE_TIPP zeigt")
        kotlinx.coroutines.delay(12_000)
        phase = 2
    }
    if (phase != 1 || !visible) return
    val rows = listOf(
        "▲ ▼" to "Sender wechseln",
        // Aziz 06.12.: ausdrücklich sagen, dass die Senderliste nur über ◀ kommt (OK = letzter Sender bleibt)
        "◀" to "Senderliste – nur mit ◀ nach links, nicht mit OK",
        "◀ ◀" to "in der Senderliste nochmal ◀ = Gruppen",
        "OK" to "zurück zum letzten Sender",
        "OK lang" to "Schnellmenü: Ton, Bild, Filme …",
        "Zurück" to if (app.startScreen == 1) "Senderliste · Gruppen · Startauswahl" else "Senderliste · Gruppen · Beenden",
    )
    Column(
        modifier
            .padding(top = 20.dp, start = 28.dp)
            // Aziz 08.12.: im neuen Look (Karte mit Farbschimmer, Symbol im Farbkreis)
            .windowCard(Tints.Live, radius = 20.dp)
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            IconDisc(LineIcon.REMOTE, Tints.Live, 34.dp)
            Text("So bedienst du Live-TV", color = Palette.Text, fontSize = Type.Heading, fontWeight = Type.Strong)
        }
        rows.forEach { (k, v) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                GlyphText(k, color = Palette.Accent, fontSize = Type.Label, fontWeight = Type.Strong, modifier = Modifier.width(84.dp))
                Text(v, color = Palette.TextSoft, fontSize = Type.Label)
            }
        }
    }
}

/** Infoleiste unten beim Umschalten (Einstellung „Infoleiste unten“, Aurora-Design) */
@Composable
internal fun ZapBar(app: AppController, cur: de.aze.iptv.data.NumberedChannel, quality: String?, modifier: Modifier, audio: String? = null) {
    val now = System.currentTimeMillis()
    val prog = app.epg.now(cur.channel)
    val next = app.epg.next(cur.channel)
    val hm = remember { java.text.SimpleDateFormat("HH:mm", java.util.Locale.GERMANY) }
    // Aziz 03.12.: dezenter und einen Tick kleiner – gleiche Schriftgrößen, aber weniger Innenabstand, engere Zeilen,
    // dünnerer Balken, durchsichtiger Hintergrund mit weichem Verlauf nach oben, Schrift etwas weniger dick
    val shape = RoundedCornerShape(Palette.barRadius)
    // Schmaler Bildschirm (Handy hochkant): weniger Rand, Bildqualität weg, Uhr kleiner – sonst wurde der
    // Sendername auf null gedrückt und „360p“ Buchstabe für Buchstabe untereinander geschrieben
    val narrow = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp < 600
    Row(
        modifier
            .fillMaxWidth()
            .padding(start = if (narrow) 12.dp else 44.dp, end = if (narrow) 12.dp else 44.dp, bottom = 10.dp)
            .background(
                androidx.compose.ui.graphics.Brush.verticalGradient(
                    // Durchsichtigkeit einstellbar (Einstellungen → Fernbedienung); Verlauf nach oben bleibt (oben 69 % davon)
                    infoBarAlpha(app.infoTransparency).let { a -> listOf(Palette.PanelDark.copy(alpha = a * 0.69f), Palette.PanelDark.copy(alpha = a)) },
                ),
                shape,
            )
            .border(1.dp, Color.White.copy(alpha = 0.05f), shape)
            .padding(horizontal = if (narrow) 14.dp else 18.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(if (narrow) 12.dp else 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("${cur.number}", color = Palette.Highlight, fontSize = 24.sp, fontWeight = FontWeight.SemiBold)
                // lange Sendernamen kürzen – sonst schoben sie „LIVE“ und die Bildqualität aus der Leiste (Handy)
                Text(
                    cur.channel.name, color = Palette.Text, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                )
                Text(
                    "● LIVE", color = Palette.Live, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false,
                    modifier = Modifier.background(Palette.Live.copy(alpha = 0.13f), RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 2.dp),
                )
                // Tonformat, wie gesendet (Aziz 17.12.: „in der Infoleiste soll auch der Ton stehen“)
                if (!narrow) audio?.let {
                    Text(
                        it, color = Palette.TextMuted, fontSize = 11.sp, fontWeight = FontWeight.Medium, maxLines = 1, softWrap = false,
                        modifier = Modifier.qaPos("INFO_TON").background(Palette.Raised.copy(alpha = 0.55f), RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
                // Nebensache: Bildqualität klein und gedämpft
                if (!narrow) quality?.let {
                    Text(
                        it, color = Palette.TextMuted, fontSize = 11.sp, fontWeight = FontWeight.Medium, maxLines = 1, softWrap = false,
                        modifier = Modifier.background(Palette.Raised.copy(alpha = 0.55f), RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }
            if (prog != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    // laufende Sendung im gedämpften Gelb wie in der Senderliste (Aziz 25.11.: dezent, nicht leuchtend)
                    Text(prog.title, color = Palette.EpgText, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    Text(hm.format(java.util.Date(prog.start)) + " – " + hm.format(java.util.Date(prog.stop)), color = Palette.TextMuted, fontSize = 13.sp, maxLines = 1, softWrap = false)
                }
                Box(Modifier.padding(vertical = 2.dp).fillMaxWidth().height(3.dp).background(Palette.Raised.copy(alpha = 0.8f), RoundedCornerShape(2.dp))) {
                    Box(Modifier.fillMaxWidth(prog.progress(now)).height(3.dp).background(Palette.ProgressBrush, RoundedCornerShape(2.dp)))
                }
                // nächste Sendung in gedämpftem Grün (Aziz 13.12.: passend zum Gesamtbild – wie das Gelb der laufenden
                // Sendung zurückhaltend, Grün wie Fußball/Liveticker); „Danach“ bleibt grau
                next?.let {
                    Text(
                        androidx.compose.ui.text.buildAnnotatedString {
                            append("Danach  ")
                            pushStyle(androidx.compose.ui.text.SpanStyle(color = Tints.Green.copy(alpha = 0.72f)))
                            append(hm.format(java.util.Date(it.start)))
                            pop()
                            pushStyle(androidx.compose.ui.text.SpanStyle(color = Tints.Green.copy(alpha = 0.88f), fontWeight = FontWeight.Medium))
                            append("  " + it.title)
                            pop()
                        },
                        color = Palette.TextMuted, fontSize = 13.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        modifier = Modifier.qaPos("INFO_DANACH"),
                    )
                }
            } else {
                Text("Keine Programminfo", color = Palette.TextMuted, fontSize = 13.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            }
        }
        Text(hm.format(java.util.Date(now)), color = Palette.Text, fontSize = if (narrow) 20.sp else 26.sp, fontWeight = FontWeight.Medium, maxLines = 1, softWrap = false)
    }
}

/** Ein VLC-Bild: [retired] = Sender verlassen, wird im Hintergrund angehalten und danach entfernt */
internal data class VlcSlot(val uid: String, val id: String, val url: String, val retired: Boolean = false)


/** Tonformat für die Infoleiste: „Dolby Digital 5.1“, „AAC Stereo“ … (null = unbekannt, z. B. beim VLC-Player) */
internal fun audioLabel(f: androidx.media3.common.Format?): String? {
    f ?: return null
    val codec = when (f.sampleMimeType) {
        "audio/ac3" -> "Dolby Digital"
        "audio/eac3" -> "Dolby Digital+"
        "audio/eac3-joc" -> "Dolby Atmos"
        "audio/ac4" -> "Dolby AC-4"
        "audio/true-hd" -> "Dolby TrueHD"
        "audio/mp4a-latm" -> "AAC"
        "audio/mpeg" -> "MP3"
        "audio/mpeg-L1", "audio/mpeg-L2" -> "MPEG"
        "audio/opus" -> "Opus"
        "audio/vnd.dts", "audio/vnd.dts.hd" -> "DTS"
        "audio/raw" -> "PCM"
        else -> f.sampleMimeType?.substringAfter('/')?.uppercase()
    } ?: return null
    val ch = when (f.channelCount) {
        1 -> "Mono"; 2 -> "Stereo"; 6 -> "5.1"; 8 -> "7.1"
        androidx.media3.common.Format.NO_VALUE -> null
        else -> "${f.channelCount} ch"
    }
    return if (ch == null) codec else "$codec $ch"
}
