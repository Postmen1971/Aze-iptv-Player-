package de.aze.iptv.ui

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import de.aze.iptv.data.Ram
import de.aze.iptv.data.YouTube
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * EIN YouTube-Player, der zwischendurch bereitliegt (Aziz 25.12.: YouTube-Sender und Trailer brauchten 13–17 s bis zum Bild).
 * Teuer sind das Anlegen der Web-Anzeige und das Laden der YouTube-Seite – beides passiert jetzt nur noch einmal:
 *  - nächster YouTube-Sender bzw. Trailer: derselbe Player lädt nur das neue Video ([open])
 *  - Markierung auf „Trailer“: er wird stumm im Hintergrund vorgeladen und angehalten ([prepare])
 * Wartet der Player, steht seine Seite still (keine Skripte), nach 1 min ist er weg – die Bedienung geht vor (Aziz 27.12.).
 * Weiter der offizielle eingebettete Player, es werden keine Stream-Adressen ausgelesen.
 */
@SuppressLint("SetJavaScriptEnabled")
internal class YtWeb(context: Context) {
    var onGone: (() -> Unit)? = null
    var onProgress: ((Float) -> Unit)? = null
    /** YouTube-Seite steht und hat schon gespielt → ein neues Video geht ohne Neuladen */
    var ready = false
    /** zuletzt angefordertes Video (null = Kanal-Adresse) */
    var videoId: String? = null
    /** vorgeladen und angehalten: muss beim Öffnen nur noch loslaufen */
    var prepared = false

    val view: WebView = WebView(context).apply {
        isFocusable = false
        isFocusableInTouchMode = false
        // durchsichtig, damit ein "durchgestanztes" Video sichtbar wird; die Seite selbst ist schwarz
        setBackgroundColor(android.graphics.Color.TRANSPARENT)
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.mediaPlaybackRequiresUserGesture = false
        // Seite in voller Bildschirmbreite darstellen (statt halber Breite bei Fernseher-Dichte):
        // YouTube wählt die Qualität nach der Playergröße – so bekommt es Platz für 1080p.
        settings.useWideViewPort = true
        settings.loadWithOverviewMode = true
        val early = runCatching {
            androidx.webkit.WebViewFeature.isFeatureSupported(androidx.webkit.WebViewFeature.DOCUMENT_START_SCRIPT).also {
                if (it) androidx.webkit.WebViewCompat.addDocumentStartJavaScript(this, PREFER_H264, setOf("https://www.youtube.com"))
            }
        }.getOrDefault(false)
        webViewClient = object : WebViewClient() {
            // ältere Web-Anzeige ohne „Skript vor dem Laden“: so früh wie möglich nachreichen
            override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                if (!early) view?.evaluateJavascript(PREFER_H264, null)
            }
            @SuppressLint("NewApi")
            override fun onRenderProcessGone(view: WebView?, detail: android.webkit.RenderProcessGoneDetail?): Boolean {
                // true = die App läuft weiter; die kaputte WebView wird ersetzt
                YtPool.gone(this@YtWeb)
                return true
            }
        }
        // Ladefortschritt der Seite (0–60 % des Kreises beim Trailer, Aziz 19.12.)
        webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) { onProgress?.invoke(newProgress / 100f * 0.6f) }
        }
    }

    suspend fun js(code: String, timeoutMs: Long = 2_500): String {
        val result = CompletableDeferred<String>()
        runCatching { view.evaluateJavascript(code) { r -> result.complete(r?.trim('"').orEmpty()) } }.onFailure { result.complete("") }
        return withTimeoutOrNull(timeoutMs) { result.await() } ?: ""
    }

    fun run(code: String) { runCatching { view.evaluateJavascript("(function(){try{$code}catch(e){}})()", null) } }

    /** Video bzw. Kanal starten – im schon geladenen Player ohne neue Seite */
    suspend fun open(url: String, muted: Boolean = false) {
        val id = YouTube.videoOf(url)
        prepared = false
        videoId = id
        if (ready && id != null) {
            val r = js(
                "(function(){try{var p=document.getElementById('movie_player');if(!p||!p.loadVideoById)return 'nein';" +
                    (if (muted) "p.mute();" else "") + "window.__azeKick=0;window.__azeCC=0;p.loadVideoById('$id');return 'ok';}catch(e){return 'nein';}})()",
            )
            if (r == "ok") { qaLog("YT_WECHSEL ohne Neuladen"); return }
        }
        load(url, muted)
    }

    fun load(url: String, muted: Boolean = false) {
        ready = false
        prepared = false
        videoId = YouTube.videoOf(url)
        runCatching { view.loadUrl(YouTube.embedUrl(url, ORIGIN, muted), mapOf("Referer" to "$ORIGIN/")) }
    }
}

internal object YtPool {
    private var idle: YtWeb? = null
    private val handler by lazy { Handler(Looper.getMainLooper()) }
    private val drop = Runnable { clear("Ruhe") }
    private const val KEEP_MS = 60_000L
    /** wartet gerade ein Player im Hintergrund? (fürs Protokoll) */
    val waiting: Boolean get() = idle != null
    /** Trailer, die YouTube hier nicht abspielt (gesperrt/entfernt) – beim Vorladen gemerkt, dann gleich der nächste */
    private val blocked = HashSet<String>()

    fun isBlocked(id: String) = id in blocked

    /** Den bereitliegenden Player nehmen oder einen neuen anlegen (null = Web-Anzeige gerade nicht da) */
    fun take(context: Context): YtWeb? {
        handler.removeCallbacks(drop)
        idle?.let { y ->
            idle = null
            runCatching { y.view.resumeTimers() }
            if (y.view.context === context) {
                runCatching { y.view.onResume() }
                return y
            }
            kill(y)
        }
        return runCatching { YtWeb(context) }.getOrNull()
    }

    /** Nicht mehr gebraucht: anhalten und kurz bereithalten – bei wenig Speicher gleich weg */
    fun give(y: YtWeb) {
        y.onGone = null
        y.onProgress = null
        y.prepared = false
        runCatching { (y.view.parent as? ViewGroup)?.removeView(y.view) }
        if (!y.ready || (idle != null && idle !== y) || Ram.tight()) { if (idle === y) idle = null; kill(y); return }
        y.videoId = null
        runCatching {
            y.view.evaluateJavascript("(function(){try{var p=document.getElementById('movie_player');if(p){p.mute();p.stopVideo();}}catch(e){}})()") {
                if (idle === y && y.view.parent == null) runCatching { y.view.onPause(); y.view.pauseTimers() }
            }
        }
        idle = y
        handler.removeCallbacks(drop)
        handler.postDelayed(drop, KEEP_MS)
    }

    fun gone(y: YtWeb) {
        if (idle === y) idle = null
        runCatching { (y.view.parent as? ViewGroup)?.removeView(y.view) }
        runCatching { y.view.resumeTimers() }
        runCatching { y.view.destroy() }
        y.onGone?.invoke()
    }

    fun clear(why: String) {
        if (Looper.myLooper() != Looper.getMainLooper()) { handler.post { clear(why) }; return }
        handler.removeCallbacks(drop)
        val y = idle ?: return
        idle = null
        kill(y)
        qaLog("YT_FREI ($why)")
    }

    private fun kill(y: YtWeb) {
        runCatching { (y.view.parent as? ViewGroup)?.removeView(y.view) }
        runCatching { y.view.resumeTimers() } // gilt für alle Web-Anzeigen der App
        runCatching { y.view.stopLoading(); y.view.loadUrl("about:blank"); y.view.destroy() }
    }

    fun root(context: Context): ViewGroup? =
        de.aze.iptv.player.FrameRate.findActivity(context)?.findViewById(android.R.id.content)

    /** hinter die Oberfläche legen (dort zeigen alle Geräte das Video) */
    fun attach(y: YtWeb, root: ViewGroup?) {
        if (root == null || y.view.parent === root) return
        runCatching { (y.view.parent as? ViewGroup)?.removeView(y.view) }
        root.addView(y.view, 0, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    @Volatile private var warmed = false

    /** Web-Baustein im Hintergrund laden, bevor er gebraucht wird (das erste Mal dauert sonst mit) */
    suspend fun warmUp(context: Context) {
        if (warmed) return
        warmed = true
        withContext(Dispatchers.IO) { runCatching { android.webkit.WebSettings.getDefaultUserAgent(context.applicationContext) } }
    }

    /**
     * Trailer vorladen, solange die Film-Details offen sind: stumm anlaufen lassen, sofort anhalten – YouTube füllt den Vorrat.
     * Gesperrte Trailer fallen dabei schon heraus. Läuft, bis die Details zugehen (Abbruch) oder der Trailer startet.
     */
    suspend fun prepare(context: Context, ids: List<String>) {
        if (ids.isEmpty() || Ram.tight()) return
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? android.net.ConnectivityManager
        if (runCatching { cm?.isActiveNetworkMetered }.getOrNull() == true) return // Mobilfunk: kein Datenverbrauch auf Verdacht
        val root = root(context) ?: return
        warmUp(context)
        val y = take(context) ?: return
        idle = y
        try {
            attach(y, root)
            for (id in ids.filter { it !in blocked }.take(3)) {
                y.open("youtube:video:$id", muted = true)
                var ok = false
                var tries = 0
                while (!ok && tries++ < 50) {
                    delay(400)
                    if (idle !== y) return // der Trailer wurde schon geöffnet
                    val r = y.js(prepareScript(id))
                    if (idle !== y) return
                    when (r) {
                        "da" -> ok = true
                        "weg" -> { blocked.add(id); y.ready = false; qaLog("TRAILER_GESPERRT $id"); tries = 99 }
                    }
                }
                if (ok) {
                    y.ready = true
                    y.prepared = true
                    qaLog("TRAILER_VORGELADEN $id")
                    awaitCancellation()
                }
                if (tries < 99) break // lädt nicht (Netz): nicht weiter probieren
            }
        } finally {
            // Markierung weg vom Knopf oder Details zu: ganz weg, nicht weiter im Hintergrund
            if (idle === y) { idle = null; kill(y) }
        }
    }

    private fun prepareScript(id: String) = """(function(){try{
        var p=document.getElementById('movie_player'), v=document.querySelector('video');
        if(!p) return '';
        var s=p.getPlayerResponse&&p.getPlayerResponse(); s=s&&s.playabilityStatus;
        var d=p.getVideoData&&p.getVideoData(); if(d&&d.video_id&&d.video_id!=='$id') return '';
        if(s&&s.status&&s.status!=='OK'&&s.status!=='LIVE_STREAM_OFFLINE') return 'weg';
        var e=document.querySelector('.ytp-error'); if(e&&e.offsetParent!==null) return 'weg';
        if(p.mute) p.mute();
        if(v&&v.readyState>=3&&v.currentTime>0){ p.pauseVideo(); p.seekTo(0,true); return 'da'; }
        return '';
    }catch(e){return '';}})()"""
}
