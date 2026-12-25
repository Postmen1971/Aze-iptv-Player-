package de.aze.iptv.ui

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
internal val ORIGIN = "https://${BuildConfig.APPLICATION_ID}"

/**
 * Trailer (Aziz 22.12.: Bild steht, Ton läuft): YouTube schickt sonst VP9/AV1 – das rechnen viele Sticks nur mühsam.
 * Der Seite melden, dass nur H.264 geht; das kann jedes Gerät in der Hardware (bis 1080p). Ton bleibt unberührt.
 */
internal const val PREFER_H264 = """(function(){try{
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
 * Trailer-Qualität (Aziz 25.12.: „stocken ab und zu“). Früher erlaubte die App nach 20 s 1080p – der Wechsel mitten im Film
 * lädt neu und stockt. Jetzt steht die Stufe VOR dem Start fest: 720p; liefen die letzten Trailer sauber, der nächste bis 1080p.
 */
internal object TrailerQuality {
    /** 0 = 480p–720p, 1 = 720p–1080p */
    var level = 0
        private set
    private var clean = 0
    private var needed = 2

    fun range(l: Int = level) = if (l == 0) "'large','hd720'" else "'hd720','hd1080'"

    /** nach dem Trailer: [seconds] gelaufen, [dropped] von [frames] Bildern verworfen, [waits]-mal nachgeladen */
    fun report(seconds: Int, dropped: Long, frames: Long, waits: Int) {
        val bad = waits > 0 || (frames > 200 && dropped * 100 > frames * 3)
        if (bad) {
            if (level == 1) needed = (needed * 2).coerceAtMost(16)
            level = 0; clean = 0
        } else if (seconds >= 20 && ++clean >= needed) { level = 1; clean = 0 }
    }

    internal fun reset() { level = 0; clean = 0; needed = 2 }
}

/**
 * Offizieller eingebetteter YouTube-Player im Vollbild.
 * Die WebView nimmt keinen Fokus an, damit die Fernbedienung weiter die App steuert.
 */
@Composable
fun YouTubeView(url: String, modifier: Modifier, onPlaying: () -> Unit, onError: (String) -> Unit, trailer: Boolean = false, onLoad: (Float) -> Unit = {}) {
    val context = LocalContext.current
    val playing by rememberUpdatedState(onPlaying)
    val failed by rememberUpdatedState(onError)
    val loading by rememberUpdatedState(onLoad)
    // Absturz der Web-Anzeige (kommt bei wenig Speicher vor): neue WebView anlegen statt die App zu beenden
    var generation by remember { mutableIntStateOf(0) }
    // EINE WebView für alle YouTube-Sender und Trailer (siehe YtPool): meist nur ein neues Video statt einer neuen Seite
    val web = remember(generation) { YtPool.take(context) }
    if (web == null) {
        LaunchedEffect(Unit) { failed("Web-Anzeige gerade nicht verfügbar") }
        return
    }

    // Die WebView wird NICHT in die Compose-Oberfläche eingebettet, sondern direkt ins App-Fenster
    // hinter die Oberfläche gelegt. Eingebettet zeichnen manche Android-TV-Geräte (z. B. SHIELD) das Video nicht –
    // Ton ja, Bild schwarz. Die Oberfläche darüber ist an dieser Stelle durchsichtig.
    val root = remember(context) { YtPool.root(context) }
    DisposableEffect(web, root) {
        web.onGone = { generation++ }
        web.onProgress = { loading(it) }
        YtPool.attach(web, root)
        onDispose { YtPool.give(web) }
    }

    // Adresse laden – kurz warten, damit beim schnellen Durchschalten nur der letzte Sender lädt.
    // Danach beobachten: läuft das Video, zeigt YouTube einen Fehler, oder hängt das Bild?
    LaunchedEffect(web, url) {
        val t0 = android.os.SystemClock.elapsedRealtime()
        // Kanal: das Live-Video vom letzten Mal gleich direkt öffnen (spart die Suche nach dem Livestream)
        val known = if (trailer) null else YouTube.liveOf(context, url)
        var target = known ?: url
        if (web.prepared && web.videoId != null && web.videoId == YouTube.videoOf(target)) {
            qaLog("TRAILER_AUS_VORRAT")
            web.prepared = false
            loading(0.95f)
            web.run("var p=document.getElementById('movie_player');p.seekTo(0,true);p.unMute();p.playVideo();")
        } else if (web.videoId != null && web.videoId == YouTube.videoOf(target)) {
            // wird gerade noch vorgeladen: einfach weiterlaufen lassen, der Ton geht unten an
        } else {
            // alten Sender sofort stumm schalten
            web.run("var v=document.querySelector('video');if(v)v.pause();")
            delay(150)
            web.open(target)
        }
        val range = if (trailer) TrailerQuality.range() else "'hd720','hd1080'"
        var reported = false
        var running = 0
        var lastTime = -1.0
        var stuckSince = 0L
        var reloads = 0
        // Trailer: Ton läuft, Bild steht (Aziz 17.12.) – Bildzähler beobachten
        var lastFrames = -1L
        var frozenTicks = 0
        var unfreezes = 0
        var startKicks = 0
        // für die Trailer-Qualität: verworfene Bilder und Nachlade-Pausen seit dem Start
        var firstAt = 0L
        var drop0 = 0L; var frames0 = 0L; var wait0 = 0
        var drops = 0L; var frames = 0L; var waits = 0
        var lowered = false
        try {
            while (true) {
                // bis zum ersten Bild oft nachsehen, danach selten (jede Abfrage kostet den Player etwas)
                delay(if (running == 0) 300 else if (running < 5) 1_000 else if (trailer) 4_000 else 3_000)
                val want = YouTube.videoOf(target).orEmpty()
                val v = web.js(
                    """(function(){
                        var v=document.querySelector('video'), p=document.getElementById('movie_player'), d=null;
                        try{ d=p&&p.getVideoData&&p.getVideoData(); }catch(x){}
                        // noch das vorige Video: warten
                        if('$want' && d && d.video_id && d.video_id!=='$want') return 'load:0:0';
                        try{
                          // Qualität einmal je Video VOR dem Anlaufen festlegen – ein Wechsel mittendrin lädt neu und stockt
                          var k=(d&&d.video_id)||'?';
                          if(p && p.setPlaybackQualityRange && window.__azeQ!==k){ window.__azeQ=k; p.setPlaybackQualityRange($range); }
                          // Ton an (vorgeladene Trailer laufen stumm an)
                          if(p && p.isMuted && p.isMuted()) p.unMute();
                          if(v && v.muted) v.muted=false;
                          if(v && !v.__aze){ v.__aze=1; window.__azeW=0; v.addEventListener('waiting',function(){ if(v.currentTime>1) window.__azeW++; }); }
                          // ohne Untertitel (Aziz 11.12.: kamen immer mit) – die ersten Sekunden mehrmals abschalten
                          if($trailer && p && v && v.currentTime>0 && (window.__azeCC||0)<3){ window.__azeCC=(window.__azeCC||0)+1;
                            if(p.unloadModule) p.unloadModule('captions');
                            if(p.setOption) p.setOption('captions','track',{});
                          }
                        }catch(x){}
                        var e=document.querySelector('.ytp-error, .ytp-error-content-wrap-reason');
                        if(e && e.offsetParent!==null) return 'err:'+(e.innerText||'').trim().slice(0,80);
                        if(v && v.currentTime>0){
                          // gezeigte Bilder mitzählen: läuft die Zeit (Ton), aber kein neues Bild → Bild steht
                          var fr=-1, dr=0; try{ if(v.getVideoPlaybackQuality){ var g=v.getVideoPlaybackQuality(); fr=g.totalVideoFrames; dr=g.droppedVideoFrames||0; } else fr=v.webkitDecodedFrameCount||-1; }catch(x){}
                          return (v.paused?'pause:':'play:')+v.currentTime+':'+fr+':'+dr+':'+(window.__azeW||0)+':'+((d&&d.video_id)||'')+':'+((d&&d.isLive)?1:0);
                        }
                        // gesperrt/entfernt (z. B. „in deinem Land nicht verfügbar“): YouTube zeigt eine eigene Fehlerseite
                        try{
                          var pr=p && p.getPlayerResponse && p.getPlayerResponse();
                          var ps=pr && pr.playabilityStatus;
                          if(ps && ps.status && ps.status!=='OK' && ps.status!=='LIVE_STREAM_OFFLINE') return 'err:'+((ps.reason||ps.status)+'').slice(0,90);
                        }catch(x){}
                        var t=(document.body && document.body.innerText)||'';
                        var m=t.match(/[^\n]*(nicht verfügbar|nicht zur Verfügung|unavailable|not available|kullanılamıyor|kullanılabilir değil)[^\n]*/i);
                        if(m) return 'err:'+m[0].trim().slice(0,90);
                        if(v) { var be=0; try{ if(v.buffered.length) be=v.buffered.end(0); }catch(x){}
                          // genug geladen, aber steht noch am Anfang (Hänger beim Start): anstoßen
                          if(v.readyState>=3 && v.paused){ window.__azeKick=(window.__azeKick||0)+1; if(window.__azeKick>=4){ window.__azeKick=0; try{ p&&p.playVideo?p.playVideo():v.play(); }catch(x){} } }
                          return 'load:'+(v.readyState||0)+':'+be; }
                        return '';
                    })()""",
                )
                val now = System.currentTimeMillis()
                when {
                    v.startsWith("err:") -> if (known != null && target != url) {
                        // gemerkter Livestream ist vorbei: normal über den Kanal
                        YouTube.forgetLive(context, url)
                        target = url
                        web.load(url)
                    } else if (!reported) {
                        reported = true
                        web.ready = false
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
                        val parts = v.removePrefix("play:").split(':')
                        val t = parts.getOrNull(0)?.toDoubleOrNull() ?: 0.0
                        val fr = parts.getOrNull(1)?.toDoubleOrNull()?.toLong() ?: -1L
                        val dr = parts.getOrNull(2)?.toDoubleOrNull()?.toLong() ?: 0L
                        val wt = parts.getOrNull(3)?.toIntOrNull() ?: 0
                        if (running == 0) {
                            firstAt = now; drop0 = dr; frames0 = fr; wait0 = wt
                            web.ready = true
                            web.prepared = false
                            val ms = android.os.SystemClock.elapsedRealtime() - t0
                            qaLog("YT_START ${ms} ms")
                            de.aze.iptv.data.HangLog.add("YT_START $ms ms ${if (trailer) "Trailer" else "Sender"}")
                        }
                        running++
                        drops = (dr - drop0).coerceAtLeast(0); frames = (fr - frames0).coerceAtLeast(0); waits = (wt - wait0).coerceAtLeast(0)
                        if (!trailer && url.startsWith("youtube:channel:")) {
                            val live = parts.getOrNull(5) == "1"
                            if (live) YouTube.rememberLive(context, url, parts.getOrNull(4).orEmpty())
                            else if (known != null && target != url) {
                                // gemerktes Video ist nur noch eine Aufzeichnung
                                YouTube.forgetLive(context, url)
                                target = url
                                running = 0
                                web.load(url)
                                continue
                            }
                        }
                        // stockt es trotzdem: einmal eine Stufe tiefer (statt weiter zu stocken)
                        if (!lowered && running > 3 && (waits >= 2 || (frames > 200 && drops * 100 > frames * 8))) {
                            lowered = true
                            qaLog("YT_STUFE_TIEFER")
                            web.run("document.getElementById('movie_player').setPlaybackQualityRange('medium','${if (trailer && range.contains("hd1080")) "hd720" else if (trailer) "large" else "hd720"}');")
                        }
                        if (trailer && fr >= 0 && lastTime >= 0 && t > lastTime) {
                            if (fr == lastFrames) frozenTicks++ else frozenTicks = 0
                            if (frozenTicks >= 2 && !reported) {
                                frozenTicks = 0
                                unfreezes++
                                qaLog("TRAILER_BILD_STEHT $unfreezes")
                                de.aze.iptv.data.HangLog.add("TRAILER_BILD_STEHT $unfreezes")
                                if (unfreezes <= 2) {
                                    // Bild neu anstoßen: kurz an dieselbe Stelle springen
                                    web.run("var v=document.querySelector('video');if(v)v.currentTime=Math.max(0,v.currentTime-0.5);")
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
                            web.run("var v=document.querySelector('video');if(v){v.currentTime=v.currentTime+0.3;v.play();}")
                        }
                    }
                    else -> if (stuckSince == 0L) stuckSince = now
                }
                // Bild steht seit 15 Sekunden (Live-Stream hängt): Seite neu laden, höchstens 3-mal hintereinander
                if (!reported && stuckSince > 0L && now - stuckSince > 15_000 && reloads < 3) {
                    reloads++
                    stuckSince = 0L
                    lastTime = -1.0
                    web.load(target)
                }
            }
        } finally {
            if (trailer && firstAt > 0) {
                val sec = ((System.currentTimeMillis() - firstAt) / 1000).toInt()
                de.aze.iptv.data.HangLog.add("TRAILER_LAUF $sec s · verworfen $drops/$frames · nachgeladen $waits · Stufe ${TrailerQuality.level}")
                TrailerQuality.report(sec, drops, frames, waits + unfreezes)
            }
        }
    }
    if (root == null) AndroidView(factory = { web.view }, modifier = modifier)
}
