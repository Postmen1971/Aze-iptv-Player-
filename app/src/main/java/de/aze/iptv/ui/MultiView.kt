package de.aze.iptv.ui

import android.view.KeyEvent as AndroidKeyEvent
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import de.aze.iptv.AppController
import de.aze.iptv.data.Http
import de.aze.iptv.data.NumberedChannel
import de.aze.iptv.data.YouTube
import de.aze.iptv.player.PlaybackConfig
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Anordnung der Bilder im Multi-View. */
enum class MvLayout(val label: String, val slots: Int) {
    SIDE("Nebeneinander", 2),
    PIP("Bild im Bild", 2),
    GRID("4 Bilder", 4),
}

/**
 * Multi-View: mehrere Sender gleichzeitig (z. B. zwei Fußballspiele).
 *  ◀ ▶        Bild wählen (blauer Rahmen; nur dieses hat Ton)
 *  ▲ ▼ / CH±  im gewählten Bild umschalten, Ziffern = Direktwahl
 *  OK         Sender für das gewählte Bild aussuchen
 *  OK lang / Menü  Anordnung wechseln (nebeneinander, Bild im Bild, 4 Bilder)
 *  Zurück     Multi-View beenden – der Sender des gewählten Bildes läuft im Vollbild weiter
 * Hinweis: Jedes Bild ist eine eigene Verbindung – der Anbieter muss mehrere gleichzeitige Verbindungen erlauben.
 */
@kotlin.OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun MultiViewScreen(
    app: AppController,
    start: NumberedChannel?,
    startSecond: NumberedChannel? = null,
    onExit: (NumberedChannel?) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var layout by remember { mutableStateOf(MvLayout.SIDE) }
    // zweites Bild nie ein gesperrter Sender (PIN)
    val slots = remember { mutableStateListOf(start, startSecond?.takeUnless { app.needsPin(it.channel) }, null, null) }
    var active by remember { mutableIntStateOf(if (start == null) 0 else if (startSecond == null) 1 else 0) }
    var picker by remember { mutableStateOf(false) }
    var digits by remember { mutableStateOf("") }
    var digitJob by remember { mutableStateOf<Job?>(null) }
    var toast by remember { mutableStateOf<String?>(null) }
    var okLong by remember { mutableStateOf(false) }
    var pickerFocusTick by remember { mutableIntStateOf(0) }
    var pickerHasFocus by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }

    fun show(msg: String) {
        toast = msg
        scope.launch { delay(2_500); if (toast == msg) toast = null }
    }

    fun nextLayout() {
        val all = MvLayout.entries
        layout = all[(all.indexOf(layout) + 1) % all.size]
        if (active >= layout.slots) active = 0
        show(layout.label + if (layout == MvLayout.GRID) " – braucht ein starkes Gerät und 4 Verbindungen beim Anbieter" else "")
    }

    fun zap(delta: Int) {
        val all = app.lineup.all
        if (all.isEmpty()) return
        val cur = slots[active]
        val i = cur?.let { c -> all.indexOfFirst { it.channel.key == c.channel.key } } ?: -1
        // gesperrte Sender (PIN) überspringen
        var j = if (i < 0) 0 else Math.floorMod(i + delta, all.size)
        var guard = 0
        while (app.needsPin(all[j].channel) && guard++ < all.size) j = Math.floorMod(j + (if (delta < 0) -1 else 1), all.size)
        if (!app.needsPin(all[j].channel)) slots[active] = all[j]
    }

    fun commitDigits() {
        digitJob?.cancel()
        val n = digits.toIntOrNull()
        digits = ""
        val target = n?.let { app.lineup.byNumber[it] }
        if (target != null && app.needsPin(target.channel)) {
            val slot = active
            app.askPin("Gesperrter Sender", "„${target.channel.name}“ ist mit PIN gesperrt") { app.unlockForSession(target.channel); slots[slot] = target }
        } else if (target != null) slots[active] = target else if (n != null) show("$n ?")
    }

    // Touch (Tablet): Bild antippen = auswählen; gewähltes (oder leeres) Bild nochmal antippen = Sender wählen
    fun tapSlot(i: Int) {
        qaLog("MV_TAP $i")
        if (active == i || slots[i] == null) { active = i; picker = true } else active = i
    }
    val ctxMv = LocalContext.current
    val touchDevice = Device.isTouch
    val upright = rememberFit().upright

    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { qaLog("MV_CLOSE") } }
    BackHandler(enabled = !picker) { onExit(slots[active] ?: slots.firstOrNull { it != null }) }

    LaunchedEffect(picker) {
        if (!picker) {
            withFrameNanos { }
            runCatching { focus.requestFocus() }
        }
    }
    LaunchedEffect(Unit) {
        YtPool.clear("Multi-View") // Speicher und Rechenzeit gehören jetzt den Bildern
        show(if (touchDevice) "Multi-View · Bild antippen = wählen · nochmal antippen = Sender" else "Multi-View · ◀ ▶ Bild wählen · OK Sender · Menü Anordnung")
        // Wie viele gleichzeitige Verbindungen erlaubt das Abo? (Server + Login) – wichtigste Ursache für Standbilder
        val info = runCatching { app.connectionInfo(start?.channel) }.getOrNull() ?: return@LaunchedEffect
        delay(2_800)
        val (max, used) = info
        toast = if (max < 2) "Dein Abo erlaubt nur $max Verbindung – Multi-View braucht mindestens 2. Bilder werden sich gegenseitig unterbrechen."
        else "Dein Abo erlaubt $max gleichzeitige Verbindungen (gerade belegt: $used)."
        qaLog("MV_CONNECTIONS max=$max used=$used")
        delay(6_000)
        toast = null
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(focus)
            .onKeyEvent { e ->
                // Liste offen: Tasten gehören der Liste (▲ ▼ bewegen dort den Fokus – NICHT abfangen).
                // Nur wenn die Liste gar keinen Fokus hat, ihn zurückholen.
                if (picker) { if (!pickerHasFocus) pickerFocusTick++; return@onKeyEvent false }
                val code = e.nativeKeyEvent.keyCode
                val isOk = code == AndroidKeyEvent.KEYCODE_DPAD_CENTER || code == AndroidKeyEvent.KEYCODE_ENTER ||
                    code == AndroidKeyEvent.KEYCODE_NUMPAD_ENTER
                if (isOk) {
                    when (e.type) {
                        KeyEventType.KeyDown -> if (e.nativeKeyEvent.repeatCount == 0) okLong = false
                        else if (!okLong) { okLong = true; nextLayout() }
                        KeyEventType.KeyUp -> {
                            if (!okLong) { if (digits.isNotEmpty()) commitDigits() else picker = true }
                            okLong = false
                        }
                    }
                    return@onKeyEvent true
                }
                if (e.type != KeyEventType.KeyDown) return@onKeyEvent false
                when (code) {
                    AndroidKeyEvent.KEYCODE_DPAD_LEFT -> { active = Math.floorMod(active - 1, layout.slots); true }
                    AndroidKeyEvent.KEYCODE_DPAD_RIGHT -> { active = Math.floorMod(active + 1, layout.slots); true }
                    AndroidKeyEvent.KEYCODE_DPAD_UP, AndroidKeyEvent.KEYCODE_CHANNEL_UP -> { zap(+1); true }
                    AndroidKeyEvent.KEYCODE_DPAD_DOWN, AndroidKeyEvent.KEYCODE_CHANNEL_DOWN -> { zap(-1); true }
                    AndroidKeyEvent.KEYCODE_MENU, AndroidKeyEvent.KEYCODE_INFO -> { nextLayout(); true }
                    in AndroidKeyEvent.KEYCODE_0..AndroidKeyEvent.KEYCODE_9 -> {
                        digits = (digits + (code - AndroidKeyEvent.KEYCODE_0)).takeLast(4)
                        digitJob?.cancel()
                        digitJob = scope.launch { delay(2_000); commitDigits() }
                        true
                    }
                    else -> false
                }
            }
            .focusable(),
    ) {
        @Composable
        fun slot(i: Int, modifier: Modifier, texture: Boolean = false) {
            MvSlot(app, i, slots[i], active = i == active, texture = texture, labelInside = true, modifier = modifier, onTap = { tapSlot(i) })
        }

        /** Nebeneinander: Sendername ÜBER dem Bild im freien Bereich, nicht im Bild. */
        @Composable
        fun slotWithTitle(i: Int, modifier: Modifier) {
            Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val ch = slots[i]
                Text(
                    ch?.let { "${it.number}  ${it.channel.name}" } ?: "Bild ${i + 1}",
                    color = if (i == active) Palette.Text else Palette.TextMuted,
                    fontSize = 15.sp, fontWeight = if (i == active) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 4.dp),
                )
                MvSlot(app, i, ch, active = i == active, texture = false, labelInside = false, modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f), onTap = { tapSlot(i) })
            }
        }
        when (layout) {
            MvLayout.SIDE -> if (upright) Column(
                Modifier.fillMaxSize().padding(8.dp).padding(bottom = 90.dp), verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically),
            ) {
                slotWithTitle(0, Modifier.fillMaxWidth())
                slotWithTitle(1, Modifier.fillMaxWidth())
            } else Row(
                Modifier.fillMaxSize().padding(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                slotWithTitle(0, Modifier.weight(1f))
                slotWithTitle(1, Modifier.weight(1f))
            }
            MvLayout.PIP -> Box(Modifier.fillMaxSize()) {
                slot(0, Modifier.fillMaxSize())
                // kleines Bild als TextureView, damit es über dem großen Bild gezeichnet wird
                slot(1, Modifier.align(Alignment.BottomEnd).padding(28.dp).fillMaxWidth(0.32f).aspectRatio(16f / 9f), texture = true)
            }
            MvLayout.GRID -> Column(Modifier.fillMaxSize().padding(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for (r in 0..1) {
                    Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        slot(r * 2, Modifier.weight(1f).fillMaxHeight())
                        slot(r * 2 + 1, Modifier.weight(1f).fillMaxHeight())
                    }
                }
            }
        }

        // Hinweise oben in der Mitte (Anordnung, Bedienung) und getippte Ziffern
        val msg = if (digits.isNotEmpty()) digits else toast
        if (msg != null) {
            GlyphText(
                msg, color = Palette.Text, fontSize = if (digits.isNotEmpty()) 26.sp else 14.sp,
                fontWeight = if (digits.isNotEmpty()) FontWeight.SemiBold else FontWeight.Normal,
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 18.dp)
                    .background(Palette.Ground.copy(alpha = 0.85f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 14.dp, vertical = 6.dp),
            )
        }

        // Tablet: Knöpfe zum Antippen (Fernbedienung braucht sie nicht)
        if (touchDevice && !picker) {
            // Handy hochkant: umbrechen statt quetschen („Schließen“ stand Buchstabe für Buchstabe da, Durchsicht 16.12.)
            androidx.compose.foundation.layout.FlowRow(
                Modifier.align(Alignment.BottomCenter).padding(bottom = 14.dp, start = 10.dp, end = 10.dp)
                    .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(12.dp)).padding(8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TvButton("Sender für Bild ${active + 1}", onClick = { picker = true })
                TvButton("Anordnung", onClick = { nextLayout() })
                TvButton("✕ Schließen", onClick = { onExit(slots[active] ?: slots.firstOrNull { it != null }) })
            }
        }

        if (picker) {
            MvPicker(
                app = app,
                focusTick = pickerFocusTick,
                onFocus = { pickerHasFocus = it },
                title = "Sender für Bild ${active + 1}",
                onPick = { nc ->
                    picker = false
                    val slot = active
                    if (app.needsPin(nc.channel)) app.askPin("Gesperrter Sender", "„${nc.channel.name}“ ist mit PIN gesperrt") { app.unlockForSession(nc.channel); slots[slot] = nc }
                    else slots[active] = nc
                    qaLog("MV_PICK ${active + 1} ${nc.channel.name}")
                },
                onClose = { picker = false },
            )
        }
    }
}

/** Ein Bild im Multi-View: eigener Player, Ton nur im gewählten Bild. */
@OptIn(UnstableApi::class)
@Composable
private fun MvSlot(
    app: AppController,
    index: Int,
    channel: NumberedChannel?,
    active: Boolean,
    texture: Boolean,
    labelInside: Boolean,
    modifier: Modifier,
    onTap: () -> Unit = {},
) {
    val tapNow by androidx.compose.runtime.rememberUpdatedState(onTap)
    // Name im Bild (nur wo kein freier Platz ist): nach dem Umschalten kurz zeigen, dann ausblenden
    var showLabel by remember { mutableStateOf(true) }
    LaunchedEffect(channel?.channel?.key) {
        showLabel = true
        delay(4_000)
        showLabel = false
    }
    Box(
        modifier
            .background(Color.Black, RoundedCornerShape(6.dp))
            .border(if (active) 2.5.dp else 1.dp, if (active) Color.White.copy(alpha = 0.92f) else Palette.Line.copy(alpha = 0.5f), RoundedCornerShape(6.dp))
            .padding(2.dp),
    ) {
        if (channel == null) {
            Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("+", color = if (active) Palette.Highlight else Palette.TextMuted, fontSize = 40.sp, fontWeight = FontWeight.Light)
                Text(if (active) Device.hint("OK = Sender wählen", "Tippen = Sender wählen") else "Sender wählen", color = Palette.TextMuted, fontSize = 14.sp)
            }
        } else if (YouTube.isYouTube(channel.channel.url)) {
            Text("YouTube geht im Multi-View nicht", color = Palette.TextMuted, fontSize = 14.sp, modifier = Modifier.align(Alignment.Center))
        } else {
            // EIN Player je Bild, der beim Umschalten bleibt (kein Neuaufbau, kein Decoder-Neustart)
            MvVideo(app, index, channel, active, texture)
        }
        if (channel != null && labelInside && showLabel) Text(
            "${channel.number}  ${channel.channel.name}",
            color = Palette.Text, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.align(Alignment.TopStart).padding(8.dp)
                .background(Palette.Ground.copy(alpha = if (active) 0.8f else 0.55f), RoundedCornerShape(6.dp))
                .padding(horizontal = 8.dp, vertical = 3.dp),
        )
        // Fläche über dem Bild fürs Antippen (das Video selbst nimmt keine Berührungen an)
        Box(
            Modifier.matchParentSize().qaPos("MV Bild ${index + 1}")
                .pointerInput(Unit) { detectTapGestures(onTap = { tapNow() }) },
        )
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun MvVideo(app: AppController, index: Int, channel: NumberedChannel, active: Boolean, texture: Boolean) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf<String?>("Lädt …") }
    val activeNow by androidx.compose.runtime.rememberUpdatedState(active)
    val chNow by androidx.compose.runtime.rememberUpdatedState(channel)
    /** Portal-Sender: hochzählen = Link neu holen und Sender neu starten */
    var reload by remember { mutableIntStateOf(0) }
    val http = remember {
        DefaultHttpDataSource.Factory()
            .setUserAgent(Http.USER_AGENT)
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15_000)
            // 20 s Geduld wie im normalen Bild (1.0.272): kürzere Lesezeiten halten Sendepausen des Anbieters für eine
            // tote Leitung, verbinden neu und der Anbieter schickt denselben Vorrat noch einmal → Szenen laufen doppelt.
            // Bei 4 Bildern teilen sich die Verbindungen die Leitung, die Pausen sind dann eher länger.
            .setReadTimeoutMs(20_000)
    }
    val live = remember { de.aze.iptv.player.LiveSource(context, http) }
    val viewRef = remember { arrayOfNulls<androidx.media3.ui.PlayerView>(1) }
    val player = remember {
        ExoPlayer.Builder(context)
            .setRenderersFactory(
                DefaultRenderersFactory(context).setEnableDecoderFallback(true)
                    .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON),
            )
            .setMediaSourceFactory(DefaultMediaSourceFactory(DefaultDataSource.Factory(context, http)))
            // 10 MB je Bild (vorher 20): bei 4 Bildern sonst 80 MB – zu viel für Fire TV mit 1–2 GB
            .setLoadControl(PlaybackConfig.loadControl(context, app.bufferLevel, maxBytes = 10 * 1024 * 1024))
            .build()
            .apply { playWhenReady = true }
    }
    // Ton nur im gewählten Bild
    // Ton NUR im gewählten Bild – die anderen bekommen gar keine Tonspur (nicht nur leise):
    // Das Bild richtet sich nach der Ton-Uhr. Ein stummes Bild öffnete trotzdem einen eigenen Tonausgang; bei
    // Dolby-Durchleitung (Soundbar/AV-Receiver über HDMI) gibt es nur EINEN – das zweite Bild wartete ewig → Standbild.
    // Ohne Tonspur läuft das Bild mit eigener Uhr weiter.
    LaunchedEffect(active) {
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, !active)
            .build()
        qaLog("MV_AUDIO $index ${if (active) "an" else "aus"}")
    }

    // Neuversuch je Bild: wird beim Senderwechsel abgebrochen (vorher traf ein verspäteter Neuversuch den nächsten Sender)
    val retryJob = remember { arrayOfNulls<kotlinx.coroutines.Job>(1) }
    val retryCount = remember { intArrayOf(0) }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onRenderedFirstFrame() {
                status = null
                retryCount[0] = 0
                qaLog("MV_FIRST_FRAME $index ${chNow.channel.name}")
            }

            override fun onPlaybackStateChanged(state: Int) {
                // Anbieter beendet Live-Streams ab und zu von sich aus („Ende“). Sofort neu verbinden.
                // (prepare() allein wirkt im Zustand „Ende“ NICHT – erst stop(), dann prepare(): Ursache der Standbilder)
                if (state == Player.STATE_ENDED) {
                    qaLog("MV_ENDED $index")
                    retryJob[0]?.cancel()
                    retryJob[0] = scope.launch {
                        delay(300)
                        viewRef[0]?.setKeepContentOnPlayerReset(true)
                        player.stop()
                        player.prepare()
                    }
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                val http = generateSequence<Throwable>(error) { it.cause }
                    .filterIsInstance<androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException>().firstOrNull()
                status = if (http != null) "Anbieter lehnt ab (${http.responseCode}) – erlaubt er mehrere Verbindungen?"
                else "Kein Bild – neuer Versuch …"
                qaLog("MV_ERROR $index ${error.errorCodeName}")
                retryJob[0]?.cancel()
                retryJob[0] = scope.launch {
                    delay(minOf(3_000L * (retryCount[0] + 1), 15_000L))
                    retryCount[0]++
                    // Portal-Sender: der Link gilt oft nur kurz – beim Neuversuch einen frischen holen
                    if (de.aze.iptv.data.StalkerClient.isStalker(chNow.channel.url)) reload++ else player.prepare()
                }
            }
        }
        player.addListener(listener)
        val detachLive = live.attach(
            player,
            onRejoin = { qaLog("MV_REJOIN $index") },
            onSwitch = { qaLog("MV_TRANSITION $index ${chNow.channel.name}") },
        )
        onDispose {
            detachLive()
            player.removeListener(listener)
            player.release()
        }
    }

    // Wächter je Bild (wie beim normalen Fernsehen): Bild steht 6 s oder 8 s keine neuen Daten → neu verbinden
    val frames = remember { java.util.concurrent.atomic.AtomicLong(0) }
    /** Seit dem letzten Senderwechsel schon ein Bild? (wird beim Umschalten zurückgesetzt) */
    val started = remember { java.util.concurrent.atomic.AtomicBoolean(false) }
    // Messwerte zur Fehlersuche: verworfene Bilder, Decoder, Auflösung
    val dropped = remember { java.util.concurrent.atomic.AtomicLong(0) }
    var decoder by remember { mutableStateOf("?") }
    var size by remember { mutableStateOf("?") }
    /** Messzeile: bei Fehlersuche-Anzeige immer, sonst 20 s nach einem Hänger (zum Abfotografieren) */
    var diag by remember { mutableStateOf<String?>(null) }
    var hang by remember { mutableStateOf<String?>(null) }
    var hangUntil by remember { mutableStateOf(0L) }
    DisposableEffect(player) {
        player.setVideoFrameMetadataListener { _, _, _, _ -> frames.incrementAndGet() }
        val analytics = object : androidx.media3.exoplayer.analytics.AnalyticsListener {
            override fun onDroppedVideoFrames(
                eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime,
                droppedFrames: Int,
                elapsedMs: Long,
            ) { dropped.addAndGet(droppedFrames.toLong()) }

            override fun onVideoDecoderInitialized(
                eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime,
                decoderName: String,
                initializedTimestampMs: Long,
                initializationDurationMs: Long,
            ) { decoder = decoderName.removePrefix("OMX.").removePrefix("c2.") }

            override fun onVideoSizeChanged(
                eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime,
                videoSize: androidx.media3.common.VideoSize,
            ) { size = "${videoSize.width}x${videoSize.height}" }
        }
        player.addAnalyticsListener(analytics)
        onDispose { player.removeAnalyticsListener(analytics) }
    }
    LaunchedEffect(player) {
        var lastF = -1L; var lastBuf = -1L; var lastPos = -1L; var lastDrop = 0L
        var frozen = 0; var starved = 0; var stuck = 0; var jump = 0; var pause = 0
        while (true) {
            delay(1_000)
            val f = frames.get()
            val buf = player.bufferedPosition
            if (f > 0) started.set(true)
            val on = started.get()
            val ready = player.playbackState == Player.STATE_READY && player.videoFormat != null
            val buffering = player.playbackState == Player.STATE_BUFFERING
            frozen = if (on && ready && f == lastF) frozen + 1 else 0
            // auch wenn noch Daten ankommen (Puffer füllt sich), aber 10 s kein neues Bild: hängt
            stuck = if (on && player.playbackState != Player.STATE_IDLE && f == lastF) stuck + 1 else 0
            starved = if (on && buffering && buf == lastBuf) starved + 1 else 0
            // Messzeile: Zustand · Bilder/s · Uhr läuft? · Daten kommen? · Vorrat · verworfen/s · Decoder · Auflösung
            val pos = player.currentPosition
            val d = dropped.get()
            // Zeitsprung im Stream: Uhr (Ton) läuft, Vorrat da, aber kein Bild – Bilder „noch nicht dran“ → neu synchronisieren
            jump = if (on && player.isPlaying && lastPos >= 0 && pos != lastPos && f == lastF && buf - pos > 1_000) jump + 1 else 0
            val st = when (player.playbackState) {
                Player.STATE_READY -> if (player.isPlaying) "läuft" else "bereit"
                Player.STATE_BUFFERING -> "puffert"
                Player.STATE_IDLE -> "aus"
                else -> "Ende"
            }
            val line = "$st · Bilder ${if (lastF < 0) 0 else f - lastF}/s · Uhr ${if (pos != lastPos) "läuft" else "steht"} · " +
                "Daten ${if (buf != lastBuf) "kommen" else "keine"} · Vorrat %.1f s · verworfen +%d · %s · %s".format(
                    (buf - pos).coerceAtLeast(0) / 1000f, d - lastDrop, decoder, size,
                )
            val now = System.currentTimeMillis()
            diag = if (app.showDiag) line else null
            if (now > hangUntil) hang = null
            if (de.aze.iptv.BuildConfig.TEST_HOOKS) qaLog("MV_TICK $index $line")
            lastF = f; lastBuf = buf; lastPos = pos; lastDrop = d
            if (pause > 0) { pause--; continue }
            if (jump >= 2 || frozen >= 6 || starved >= 8 || stuck >= 10) {
                val why = if (jump >= 2) "Zeitsprung im Stream" else if (frozen >= 6) "Bild steht, Player „läuft“" else if (starved >= 8) "keine Daten mehr" else "kein neues Bild"
                qaLog("MV_WATCHDOG $index $why | $line")
                status = "Bild hing ($why) – wird neu verbunden …"
                // Messwerte vom Moment des Hängers 20 s stehen lassen (zum Abfotografieren)
                hang = "Beim Hänger: $line"
                hangUntil = now + 20_000
                val wasJump = jump >= 2
                frozen = 0; starved = 0; stuck = 0; jump = 0; pause = 12
                // letztes Bild stehen lassen statt Schwarz
                viewRef[0]?.setKeepContentOnPlayerReset(true)
                player.stop()
                // Anbieter gibt die alte Verbindung erst nach ein paar Sekunden frei – sonst zählt er eine zu viel
                // und trennt dafür das ANDERE Bild (dann bleibt abwechselnd links/rechts das Bild stehen)
                // Zeitsprung: Verbindung ist in Ordnung – sofort neu; sonst kurz warten, bis der Anbieter die alte freigibt
                delay(if (wasJump) 200 else 2_500)
                player.prepare()
            }
        }
    }

    var firstStart by remember { mutableStateOf(true) }
    val lastKey = remember { arrayOfNulls<String>(1) }
    LaunchedEffect(channel.channel.key, reload) {
        // Senderwechsel in diesem Bild: gleicher Player, nur neue Quelle
        retryJob[0]?.cancel()
        if (lastKey[0] != channel.channel.key) { lastKey[0] = channel.channel.key; retryCount[0] = 0 }
        status = "Lädt …"
        viewRef[0]?.setKeepContentOnPlayerReset(false)
        player.stop()
        frames.set(0)
        started.set(false)
        val url = try {
            app.resolveStreamUrl(channel.channel.url)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            status = "Sender nicht verfügbar"
            return@LaunchedEffect
        }
        val b = MediaItem.Builder().setUri(url)
        if (url.contains(".m3u8", ignoreCase = true)) b.setMimeType(MimeTypes.APPLICATION_M3U8)
        if (url.contains(".mpd", ignoreCase = true)) b.setMimeType(MimeTypes.APPLICATION_MPD)
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setPreferredAudioLanguage(app.audioLanguage)
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, !activeNow)
            // Kleine Bilder brauchen keine volle Auflösung: bei Sendern mit mehreren Qualitätsstufen (HLS)
            // höchstens 720p, das kleine Bild bei „Bild im Bild“ höchstens 480p. (.ts-Streams haben nur eine Stufe.)
            .setMaxVideoSize(if (texture) 854 else 1280, if (texture) 480 else 720)
            .setForceHighestSupportedBitrate(false)
            .build()
        b.setLiveConfiguration(MediaItem.LiveConfiguration.Builder().setMinPlaybackSpeed(1f).setMaxPlaybackSpeed(1f).build())
        player.setMediaSource(live.create(b.build()))
        // Nur beim Öffnen nacheinander starten (erst muss der normale Player seine Verbindung freigegeben haben).
        // Beim Umschalten in einem Bild sofort – lehnt der Anbieter kurz ab, wird alle 0,4 s neu versucht.
        if (firstStart) {
            delay(1_200L + index * 1_200L)
            firstStart = false
        }
        player.prepare()
    }

    Box(Modifier.fillMaxSize()) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                de.aze.iptv.player.createPlayerView(ctx, texture).apply {
                    useController = false
                    setShutterBackgroundColor(android.graphics.Color.BLACK)
                    isFocusable = false
                    // Bildfläche nimmt nie den Fokus (sonst gehen Tasten der Fernbedienung ins Leere)
                    descendantFocusability = android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                }
            },
            update = { it.player = player; viewRef[0] = it },
            onRelease = { it.player = null; if (viewRef[0] === it) viewRef[0] = null },
        )
        status?.let {
            Text(it, color = Palette.TextMuted, fontSize = 13.sp, modifier = Modifier.align(Alignment.Center).padding(12.dp))
        }
        (hang ?: diag)?.let {
            Text(
                it, color = Color.White, fontSize = 11.sp,
                modifier = Modifier.align(Alignment.BottomStart).fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.7f))
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            )
        }
    }
}

/** Senderauswahl für ein Bild: links Gruppen, OK öffnet die Sender der Gruppe; Zurück = Gruppen bzw. schließen. */
@Composable
private fun MvPicker(
    app: AppController,
    focusTick: Int,
    title: String,
    onPick: (NumberedChannel) -> Unit,
    onClose: () -> Unit,
    onFocus: (Boolean) -> Unit = {},
) {
    val groups = app.lineup.groups.filter { it.channels.isNotEmpty() }
    var group by remember { mutableStateOf<Int?>(null) }
    BackHandler { if (group != null) group = null else onClose() }
    val first = remember(group) { FocusRequester() }
    var hasFocus by remember { mutableStateOf(false) }
    // Fokus sicher in die Liste holen (sonst landen die Tasten nirgends und die Liste wirkt eingefroren)
    LaunchedEffect(group, focusTick) {
        repeat(30) {
            withFrameNanos { }
            runCatching { first.requestFocus() }
            withFrameNanos { }
            if (hasFocus) return@LaunchedEffect
        }
    }
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f))
            // Touch: neben die Liste tippen = schließen
            .pointerInput(Unit) { detectTapGestures { onClose() } },
    ) {
        Column(
            Modifier
                .pointerInput(Unit) { detectTapGestures { } } // Tippen in die Liste schließt nicht
                .onFocusChanged { hasFocus = it.hasFocus; onFocus(it.hasFocus) }
                .fillMaxHeight()
                .width(340.dp)
                .glideIn()
                // schwebende Fläche wie die Senderliste (Aziz 22.12.)
                .padding(10.dp)
                .floatPanel(Tints.Blue)
                .padding(horizontal = 12.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                IconDisc(LineIcon.MULTIVIEW, Tints.Blue, 38.dp)
                Text(title, color = Palette.Text, fontSize = 17.sp, fontWeight = FontWeight.Medium, maxLines = 2, modifier = Modifier.weight(1f))
                CloseX(onClick = onClose)
            }
            SectionLabel(if (group == null) "Gruppen" else groups.getOrNull(group!!)?.name ?: "", modifier = Modifier.padding(top = 6.dp, bottom = 4.dp))
            // Touch: zurück zu den Gruppen ohne Zurück-Taste
            if (group != null && Device.isTouch) PickRow(text = "‹ Gruppen", modifier = Modifier, right = "", onClick = { group = null })
            val g = group
            if (g == null) {
                val gs = rememberLazyListState()
                // Rundlauf (Aziz 12.12.)
                LazyColumn(state = gs, verticalArrangement = Arrangement.spacedBy(1.dp),
                    modifier = Modifier.wrapFocus("multiview-gruppen", { gs.scrollToItem(0) }, { gs.scrollToItem((groups.size - 1).coerceAtLeast(0)) })) {
                    itemsIndexed(groups) { i, gr ->
                        PickRow(
                            text = (if (gr.isFavorites) "★ " else "") + gr.name, right = gr.range, group = gr.name, favorites = gr.isFavorites,
                            modifier = if (i == 0) Modifier.focusRequester(first) else Modifier,
                            onClick = { group = i },
                        )
                    }
                }
            } else {
                val list = groups.getOrNull(g)?.channels.orEmpty()
                // ◀ in der Senderliste: zurück zu den Gruppen (wie Zurück)
                val cs = rememberLazyListState()
                LazyColumn(
                    state = cs,
                    verticalArrangement = Arrangement.spacedBy(1.dp),
                    modifier = Modifier.onPreviewKeyEvent { e ->
                        if (e.type == KeyEventType.KeyDown && e.key == androidx.compose.ui.input.key.Key.DirectionLeft) { group = null; true } else false
                    }.wrapFocus("multiview-sender", { cs.scrollToItem(0) }, { cs.scrollToItem((list.size - 1).coerceAtLeast(0)) }),
                ) {
                    itemsIndexed(list, key = { _, nc -> nc.channel.key }) { i, nc ->
                        PickRow(
                            text = nc.channel.name, left = nc.number,
                            modifier = if (i == 0) Modifier.focusRequester(first) else Modifier,
                            onClick = { onPick(nc) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PickRow(text: String, modifier: Modifier, onClick: () -> Unit, left: Int? = null, right: String? = null, group: String? = null, favorites: Boolean = false) {
    Focusable(modifier = modifier.fillMaxWidth(), onClick = onClick, qaName = "MV " + text) { focused ->
        Row(
            Modifier
                .fillMaxWidth()
                .height(40.dp + Device.touchPad)
                .then(if (focused) Modifier.focusGlow(RoundedCornerShape(14.dp)) else Modifier)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (left != null) NumberTile(left, focused, false)
            if (group != null) GroupTile(group, favorites, false, focused)
            GlyphText(
                group ?: text, color = if (focused) Palette.OnFocus else Palette.TextSoft, fontSize = 15.sp,
                fontWeight = if (focused) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
            )
            if (right != null) Text(right, color = if (focused) Palette.OnFocus else Palette.TextMuted, fontSize = 13.sp)
        }
    }
}
