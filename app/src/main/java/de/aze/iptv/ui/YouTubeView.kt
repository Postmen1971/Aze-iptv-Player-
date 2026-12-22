package de.aze.iptv.ui

import android.annotation.SuppressLint
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import de.aze.iptv.BuildConfig
import de.aze.iptv.data.YouTube
import kotlinx.coroutines.delay

/**
 * YouTube verlangt, dass sich eingebettete Player in Apps über den Referer mit der App-Kennung ausweisen
 * (https://<App-ID>). Fehlt er, meldet YouTube Fehler 153.
 */
private val ORIGIN = "https://${BuildConfig.APPLICATION_ID}"

/**
 * Trailer (Aziz 22.12.: Bild steht, Ton läuft): YouTube schickt sonst VP9/AV1 – das rechnen viele Sticks nur mühsam.
 * Der Seite melden, dass nur H.264 geht; das kann jedes Gerät in der Hardware (bis 1080p). Ton bleibt unberührt.
 */
private const val PREFER_H264 = """(function(){try{
  if(window.__aze264) return; window.__aze264=1;
  var bad=/vp0?8|vp0?9|av01/i;
  [window.MediaSource,window.ManagedMediaSource].forEach(function(M){ if(!M||!M.isTypeSupported) return;
    var o=M.isTypeSupported.bind(M); M.isTypeSupported=function(t){ return bad.test(t||'')?false:o(t); }; });
  var p=window.HTMLMediaElement&&HTMLMediaElement.prototype;
  if(p){ var c=p.canPlayType; p.canPlayType=function(t){ return bad.test(t||'')?'':c.call(this,t); }; }
  var m=navigator.mediaCapabilities;
  if(m&&m.decodingInfo){ var d=m.decodingInfo.bind(m); m.decodingInfo=function(q){
    if(q&&q.video&&bad.test(q.video.contentType||'')) return Promise.resolve({supported:false,smooth:false,powerEfficient:false,configuration:q});
    return d(q); }; }
}catch(e){}})()"""

/**
 * Offizieller eingebetteter YouTube-Player im Vollbild.
 * Die WebView nimmt keinen Fokus an, damit die Fernbedienung weiter die App steuert.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun YouTubeView(url: String, modifier: Modifier, onPlaying: () -> Unit, onError: (String) -> Unit, trailer: Boolean = false, onLoad: (Float) -> Unit = {}) {
    val context = LocalContext.current
    val playing by rememberUpdatedState(onPlaying)
    val failed by rememberUpdatedState(onError)
    val loading by rememberUpdatedState(onLoad)
    // Absturz der Web-Anzeige (kommt bei wenig Speicher vor): neue WebView anlegen statt die App zu beenden
    var generation by remember { mutableIntStateOf(0) }
    // EINE WebView für alle YouTube-Sender: beim Umschalten wird nur die Adresse gewechselt
    // (eine neue WebView je Sender kostet spürbar Zeit und Speicher)
    val web = remember(generation) {
        // Fire TV aktualisiert die Web-Anzeige manchmal im Hintergrund – dann schlägt das Anlegen fehl (kein Absturz)
        runCatching { WebView(context) }.getOrNull()?.apply {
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
            val early = trailer && runCatching {
                androidx.webkit.WebViewFeature.isFeatureSupported(androidx.webkit.WebViewFeature.DOCUMENT_START_SCRIPT).also {
                    if (it) androidx.webkit.WebViewCompat.addDocumentStartJavaScript(this, PREFER_H264, setOf("https://www.youtube.com"))
                }
            }.getOrDefault(false)
            webViewClient = object : WebViewClient() {
                // ältere Web-Anzeige ohne „Skript vor dem Laden“: so früh wie möglich nachreichen
                override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                    if (trailer && !early) view?.evaluateJavascript(PREFER_H264, null)
                }
                @SuppressLint("NewApi")
                override fun onRenderProcessGone(view: WebView?, detail: android.webkit.RenderProcessGoneDetail?): Boolean {
                    // true = die App läuft weiter; die kaputte WebView wird ersetzt
                    runCatching { (view?.parent as? android.view.ViewGroup)?.removeView(view) }
                    runCatching { view?.destroy() }
                    generation++
                    return true
                }
            }
            // Ladefortschritt der Seite (0–60 % des Kreises beim Trailer, Aziz 19.12.)
            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView?, newProgress: Int) { loading(newProgress / 100f * 0.6f) }
            }
        }
    }
    if (web == null) {
        androidx.compose.runtime.LaunchedEffect(Unit) { failed("Web-Anzeige gerade nicht verfügbar") }
        return
    }

    // Adresse laden – kurz warten, damit beim schnellen Durchschalten nur der letzte Sender lädt.
    // Danach beobachten: läuft das Video, zeigt YouTube einen Fehler, oder hängt das Bild?
    LaunchedEffect(web, url) {
        // alten Sender sofort stumm schalten
        runCatching { web.evaluateJavascript("(function(){var v=document.querySelector('video');if(v){v.pause();v.muted=true;}})()", null) }
        delay(250)
        web.loadUrl(YouTube.embedUrl(url, ORIGIN, trailer), mapOf("Referer" to "$ORIGIN/"))
        var reported = false
        var qualityTries = 0
        var lastTime = -1.0
        var stuckSince = 0L
        var reloads = 0
        // Trailer: Ton läuft, Bild steht (Aziz 17.12.) – Bildzähler beobachten
        var lastFrames = -1L
        var frozenTicks = 0
        var unfreezes = 0
        var startKicks = 0
        while (true) {
            delay(if (qualityTries < 6) 1_000 else 3_000)
            // Qualität nur in den ersten Sekunden hochsetzen – ständiges Setzen lässt YouTube neu puffern (Hänger)
            val setQuality = qualityTries < 6
            val result = kotlinx.coroutines.CompletableDeferred<String>()
            runCatching {
                web.evaluateJavascript(
                    """(function(){
                        var v=document.querySelector('video');
                        try{
                          var p=document.getElementById('movie_player');
                          if($setQuality && p && p.getAvailableQualityLevels){
                            var q=p.getAvailableQualityLevels().filter(function(x){return x!=='auto';});
                            if($trailer){
                              // Trailer: Qualität unten (nach dem Anlaufen) – hier nichts
                            } else if(q.length && p.getPlaybackQuality && p.getPlaybackQuality()!==q[0]){
                              if(p.setPlaybackQualityRange) p.setPlaybackQualityRange(q[0], q[0]);
                              if(p.setPlaybackQuality) p.setPlaybackQuality(q[0]);
                            }
                          }
                        }catch(e){}
                        if($trailer){
                          try{
                            var p2=document.getElementById('movie_player');
                            // ohne Untertitel (Aziz 11.12.: kamen immer mit) – die ersten Sekunden mehrmals abschalten
                            if(p2 && v && v.currentTime>0 && (window.__azeCC||0)<3){ window.__azeCC=(window.__azeCC||0)+1;
                              if(p2.unloadModule) p2.unloadModule('captions');
                              if(p2.setOption) p2.setOption('captions','track',{});
                            }
                            // Start mit 720p (kein Ruckeln beim Anlaufen), nach 6 s Laufzeit darf YouTube bis 1080p
                            // gehen und je nach Leitung zwischen 720p und 1080p wechseln (feste 4K/60 ruckelte)
                            if(p2 && p2.getAvailableQualityLevels && p2.setPlaybackQualityRange){
                              var q2=p2.getAvailableQualityLevels().filter(function(x){return ['hd1080','hd720','large','medium','small','tiny'].indexOf(x)>=0;});
                              var top2=q2.length?q2[0]:null;
                              var low=q2.indexOf('hd720')>=0?'hd720':top2;
                              // Aziz 19.12.: Trailer hing oft am Anfang – kein Umschalten der Qualität mehr während des Anlaufens
                              // (vq=hd720 in der Adresse genügt); erst nach 20 s ruhigen Laufs bis 1080p erlauben
                              if(top2 && !window.__azeQ && v && v.currentTime>20 && !v.paused){ window.__azeQ=2; p2.setPlaybackQualityRange(low, top2); }
                            }
                          }catch(x){}
                        }
                        var e=document.querySelector('.ytp-error, .ytp-error-content-wrap-reason');
                        if(e && e.offsetParent!==null) return 'err:'+(e.innerText||'').trim().slice(0,80);
                        if(v && v.currentTime>0){
                          // gezeigte Bilder mitzählen: läuft die Zeit (Ton), aber kein neues Bild → Bild steht
                          var fr=-1; try{ fr=v.getVideoPlaybackQuality?v.getVideoPlaybackQuality().totalVideoFrames:(v.webkitDecodedFrameCount||-1); }catch(x){}
                          return (v.paused?'pause:':'play:')+v.currentTime+':'+fr;
                        }
                        // gesperrt/entfernt (z. B. „in deinem Land nicht verfügbar“): YouTube zeigt eine eigene Fehlerseite
                        try{
                          var pr=p && p.getPlayerResponse && p.getPlayerResponse();
                          var ps=pr && pr.playabilityStatus;
                          if(ps && ps.status && ps.status!=='OK' && ps.status!=='LIVE_STREAM_OFFLINE') return 'err:'+((ps.reason||ps.status)+'').slice(0,90);
                        }catch(x){}
                        var t=(document.body && document.body.innerText)||'';
                        if(v) { var be=0; try{ if(v.buffered.length) be=v.buffered.end(0); }catch(x){}
                          // genug geladen, aber steht noch am Anfang (Hänger beim Start): anstoßen
                          if($trailer && v.readyState>=3 && v.paused){ window.__azeKick=(window.__azeKick||0)+1; if(window.__azeKick>=2){ try{ v.play(); }catch(x){} } }
                          var pre='load:'+(v.readyState||0)+':'+be;
                          var m0=t.match(/[^\n]*(nicht verfügbar|nicht zur Verfügung|unavailable|not available|kullanılamıyor|kullanılabilir değil)[^\n]*/i);
                          if(m0) return 'err:'+m0[0].trim().slice(0,90);
                          return pre; }
                        var m=t.match(/[^\n]*(nicht verfügbar|nicht zur Verfügung|unavailable|not available|kullanılamıyor|kullanılabilir değil)[^\n]*/i);
                        if(m) return 'err:'+m[0].trim().slice(0,90);
                        return '';
                    })()""",
                ) { r -> result.complete(r?.trim('"').orEmpty()) }
            }.onFailure { result.complete("") }
            val v = kotlinx.coroutines.withTimeoutOrNull(2_500) { result.await() } ?: ""
            val now = System.currentTimeMillis()
            when {
                v.startsWith("err:") -> if (!reported) {
                    reported = true
                    val txt = v.removePrefix("err:")
                    failed(if (txt.isBlank()) "YouTube: kann nicht abgespielt werden" else "YouTube: $txt")
                }
                v.startsWith("load:") -> {
                    // Video lädt: Bereitschaft (0–4) und gepufferte Sekunden → 60–98 % des Kreises
                    val q = v.removePrefix("load:").split(':')
                    val rs = q.getOrNull(0)?.toIntOrNull() ?: 0
                    val be = q.getOrNull(1)?.toDoubleOrNull() ?: 0.0
                    loading((0.6f + rs * 0.07f + (be / 4.0).coerceAtMost(1.0).toFloat() * 0.1f).coerceAtMost(0.98f))
                    if (stuckSince == 0L) stuckSince = now
                }
                v.startsWith("play:") -> {
                    if (qualityTries < 6) qualityTries++
                    val parts = v.removePrefix("play:").split(':')
                    val t = parts.getOrNull(0)?.toDoubleOrNull() ?: 0.0
                    val fr = parts.getOrNull(1)?.toDoubleOrNull()?.toLong() ?: -1L
                    if (trailer && fr >= 0 && lastTime >= 0 && t > lastTime) {
                        if (fr == lastFrames) frozenTicks++ else frozenTicks = 0
                        if (frozenTicks >= 3 && !reported) {
                            frozenTicks = 0
                            unfreezes++
                            qaLog("TRAILER_BILD_STEHT $unfreezes")
                            de.aze.iptv.data.HangLog.add("TRAILER_BILD_STEHT $unfreezes")
                            if (unfreezes <= 2) {
                                // Bild neu anstoßen: Qualität fest auf 720p, kurz an dieselbe Stelle springen
                                runCatching {
                                    web.evaluateJavascript(
                                        "(function(){try{var p=document.getElementById('movie_player');window.__azeQ=3;" +
                                            "if(p&&p.setPlaybackQualityRange)p.setPlaybackQualityRange('hd720','hd720');}catch(e){}" +
                                            "var v=document.querySelector('video');if(v){v.currentTime=Math.max(0,v.currentTime-0.5);}})()",
                                        null,
                                    )
                                }
                            } else {
                                reported = true
                                failed("Bild bleibt stehen")
                            }
                        }
                    }
                    lastFrames = fr
                    if (t != lastTime) {
                        lastTime = t
                        stuckSince = 0L
                        reloads = 0
                        playing()
                    } else if (stuckSince == 0L) stuckSince = now
                    else if (trailer && now - stuckSince > 4_000 && startKicks < 2) {
                        // Trailer steht (meist gleich am Anfang): ein Stück weiter springen und weiterspielen
                        startKicks++
                        stuckSince = now
                        qaLog("TRAILER_ANSTOSS $startKicks bei $t s")
                        de.aze.iptv.data.HangLog.add("TRAILER_ANSTOSS $startKicks")
                        runCatching { web.evaluateJavascript("(function(){var v=document.querySelector('video');if(v){v.currentTime=v.currentTime+0.3;v.play();}})()", null) }
                    }
                }
                else -> if (stuckSince == 0L) stuckSince = now
            }
            // Bild steht seit 15 Sekunden (Live-Stream hängt): Seite neu laden, höchstens 3-mal hintereinander
            if (!reported && stuckSince > 0L && now - stuckSince > 15_000 && reloads < 3) {
                reloads++
                stuckSince = 0L
                lastTime = -1.0
                qualityTries = 0
                web.loadUrl(YouTube.embedUrl(url, ORIGIN, trailer), mapOf("Referer" to "$ORIGIN/"))
            }
        }
    }

    // Die WebView wird NICHT in die Compose-Oberfläche eingebettet, sondern direkt ins App-Fenster
    // hinter die Oberfläche gelegt. Eingebettet zeichnen manche Android-TV-Geräte (z. B. SHIELD) das Video nicht –
    // Ton ja, Bild schwarz. Die Oberfläche darüber ist an dieser Stelle durchsichtig.
    val root = remember(context) {
        de.aze.iptv.player.FrameRate.findActivity(context)?.findViewById<android.view.ViewGroup>(android.R.id.content)
    }
    DisposableEffect(web, root) {
        root?.addView(
            web, 0,
            android.view.ViewGroup.LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.MATCH_PARENT),
        )
        onDispose {
            runCatching { root?.removeView(web) }
            runCatching {
                web.stopLoading()
                web.loadUrl("about:blank")
                web.destroy()
            }
        }
    }
    if (root == null) AndroidView(factory = { web }, modifier = modifier)
}
