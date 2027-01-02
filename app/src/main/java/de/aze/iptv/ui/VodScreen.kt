@file:kotlin.OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)

package de.aze.iptv.ui

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.collectLatest
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import android.view.KeyEvent as AndroidKeyEvent
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import kotlinx.coroutines.ensureActive
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.nativeKeyCode
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import de.aze.iptv.data.VodProbe
import de.aze.iptv.data.VideoRes
import androidx.media3.common.MediaItem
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
import coil.compose.AsyncImage
import de.aze.iptv.AppController
import de.aze.iptv.data.Episode
import de.aze.iptv.data.Http
import de.aze.iptv.data.SeriesDetails
import de.aze.iptv.data.VodCategory
import de.aze.iptv.data.VodDetails
import de.aze.iptv.data.VodItem
import de.aze.iptv.data.VodProvider
import de.aze.iptv.player.AspectMode
import de.aze.iptv.player.FpsProbe
import de.aze.iptv.player.FrameRate
import de.aze.iptv.player.rememberDisplayWatch
import de.aze.iptv.player.awaitChange
import de.aze.iptv.player.TrackHelper
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private class Playing(
    val url: String,
    val title: String,
    val resumeKey: String,
    val startMs: Long,
    /** für die Weiterschauen-Reihe */
    val cont: de.aze.iptv.data.ContinueEntry? = null,
    /** Serie: nächste Folge („Nächste Folge in 10 Sekunden“) – null = keine */
    val next: (() -> Playing)? = null,
    val nextLabel: String? = null,
)

/** Eigene Listen ganz oben in den Kategorien (keine Anbieter-Kategorien) */
private const val CAT_CONTINUE = "@weiter"
private const val CAT_WATCH = "@merk"
private const val CAT_DL = "@geladen"
private const val CAT_NEW = "@neu"
/** Verlauf (Aziz 02.12.): zuletzt gesehene Filme bzw. Serien – nie Erwachsenen-Inhalte */
private const val CAT_HISTORY = "@verlauf"
private const val HISTORY_NAME = "↺ Zuletzt gesehen"

/**
 * Filme & Serien – bedient sich wie Live-TV:
 *  links die Kategorien (mit Anzahl), rechts die Poster (durchnummeriert);
 *  ◀ in den Kategorien öffnet das Menü (TV, Filme, Serien, Suchen, Einstellungen).
 */
@Composable
fun VodScreen(
    app: AppController, startWithSeries: Boolean, onExit: () -> Unit, onOpenSettings: () -> Unit = onExit,
    onFootball: (() -> Unit)? = null, onQuit: (() -> Unit)? = null, onSkorText: (() -> Unit)? = null,
    /** Zurück ganz hinaus (aus dem Menü): Live-TV – bzw. die Startauswahl, wenn sie eingestellt ist */
    onBackOut: () -> Unit = onExit,
    /** Details kamen aus Einstellungen → Downloads: Zurück führt wieder dorthin */
    onFirstBack: (() -> Unit)? = null,
) {
    val vodSources = app.vodSources
    // nach der YouTube-App neu gestartet: gleich wieder die Details des Films (siehe AppController.markVodReturn)
    val back = remember { app.pendingVodReturn.also { app.pendingVodReturn = null } }
    // aus Entdecken geöffnet: Zurück aus den Details führt wieder zu Entdecken (Aziz 15.12.)
    val fromDiscover = remember { back != null && app.discoverBack != null }
    // anders hinaus (Menü): Suchbegriff nicht aufheben
    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose { if (!app.pendingDiscover) { app.discoverBack = null; de.aze.iptv.Discovery.saved = null } }
    }
    val kept = remember {
        val p = VodKeep.place as? VodPlace
        val use = p != null && VodKeep.returning && back == null && VodKeep.series == startWithSeries && vodSources.any { it.id == p.sourceId }
        if (back == null) VodKeep.place = null
        VodKeep.returning = false
        if (use) p.also { qaLog("VOD_STELLE_WIEDER") } else null
    }
    var series by remember { mutableStateOf(back?.series ?: startWithSeries) }
    // Emulator-Test: gleich den Test-Anbieter für Filme wählen
    var sourceIdx by remember {
        mutableIntStateOf(
            (back?.sourceId ?: kept?.sourceId)?.let { b -> vodSources.indexOfFirst { it.id == b }.takeIf { it >= 0 } }
                ?: if (app.testOpenVod) vodSources.indexOfFirst { it.name == "Test-VOD" }.coerceAtLeast(0) else 0,
        )
    }
    // Details: Liste, aus der der Film kam (Kategorie oder Suche), und welcher davon – am Handy/Tablet wischt man darin
    var detailList by remember { mutableStateOf<List<VodItem>?>(back?.takeIf { b -> vodSources.any { it.id == b.sourceId } }?.let { listOf(it.toItem()) }) }
    var detailIdx by remember { mutableIntStateOf(0) }
    // Entdecken direkt in Filme & Serien (Aziz 16.12.); Details daraus → Zurück wieder in Entdecken, gleiche Ansicht
    var discover by remember { mutableStateOf(false) }
    var detailFromDiscover by remember { mutableStateOf(false) }
    // „Ähnliche Filme“: Zurück geht Film für Film zurück, nicht gleich in die Übersicht (Aziz 22.12.)
    // (detailFromHistory: aus dem Verlauf geöffnet → Knopf „Aus Verlauf entfernen“)
    val detailPath = remember { ArrayList<DetailStep>() }
    /** true, sobald ein Film aus der Übersicht geöffnet wurde */
    val browseMemOpened = remember { booleanArrayOf(false) }
    val detailSpots = remember { HashMap<String, DetailSpot>() }
    val firstBack = remember { onFirstBack.takeIf { back != null } }
    var detailFromHistory by remember { mutableStateOf(false) }
    val closeDetail: () -> Unit = {
        if (detailPath.isNotEmpty()) {
            val s = detailPath.removeAt(detailPath.lastIndex)
            qaLog("DETAIL_ZURUECK ${s.list[s.idx].name}")
            detailList = s.list; detailIdx = s.idx; detailFromHistory = s.history
        } else if (firstBack != null && !fromDiscover && !detailFromDiscover && browseMemOpened[0].not()) { qaLog("DETAIL_ZURUECK Downloads"); firstBack() }
        else if (detailFromDiscover) { qaLog("DISCOVERY_ZURUECK"); detailFromDiscover = false; detailList = null }
        else if (fromDiscover) { qaLog("DISCOVERY_ZURUECK"); app.pendingDiscover = true; onExit() } else detailList = null
    }
    var playing by remember { mutableStateOf<Playing?>(null) }
    // Trailer (YouTube-ID): eigener Bildschirm über allem
    // Trailer: mögliche YouTube-IDs (deutsch zuerst) – gesperrte werden übersprungen
    var trailer by remember { mutableStateOf<List<String>?>(null) }
    val vodContext = LocalContext.current
    // Stelle im Katalog merken: nach Details oder Film zurück wieder in derselben Kategorie beim selben Eintrag landen
    val browseMem = remember {
        kept?.mem ?: BrowseMemory().also { m ->
            // nach dem Neustart (YouTube-App): war der Film aus der Filmsuche, gleich wieder in diese Suche beim selben Film
            val ps = app.pendingVodSearch.also { app.pendingVodSearch = null }
            val b = back
            if (ps != null && b != null) {
                m.srcId = b.sourceId; m.series = b.series
                m.searching = true; m.searchText = ps.first; m.searchIdx = ps.second
                qaLog("VOD_SUCHE_WIEDER nach Neustart")
            }
        }
    }
    /** Film aus der Suche geöffnet → beim Verlassen der App (YouTube) die Suche mit merken */
    fun markReturn(ref: de.aze.iptv.data.VodRef) =
        if (browseMem.searching) app.markVodReturn(ref, browseMem.searchText, browseMem.searchIdx) else app.markVodReturn(ref)

    /** gleich in die Einstellungen, zu Fußball oder SkorText: Stelle merken */
    fun keepPlace() {
        val m = browseMem
        if (m.catsNow) m.openIdx = -1
        else if (m.lastFocus >= 0) { m.openIdx = m.lastFocus; m.openAt = m.lastFocusAt }
        VodKeep.series = series
        VodKeep.place = VodPlace(m, vodSources.getOrNull(sourceIdx)?.id ?: return)
    }

    if (vodSources.isEmpty()) {
        BackHandler(onBack = onBackOut)
        Box(Modifier.fillMaxSize().glowScreen().padding(32.dp), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text("Noch keine Playlist vorhanden.", color = Palette.TextSoft, fontSize = 18.sp)
                TvButton("Zurück zum Fernsehen", onClick = onExit)
            }
        }
        return
    }
    androidx.compose.runtime.DisposableEffect(Unit) {
        CoverUrls.vodOpen = true
        onDispose { CoverUrls.vodOpen = false }
    }
    val src = vodSources[sourceIdx.coerceIn(0, vodSources.lastIndex)]
    val api = remember(src.id, src.url, src.user) { app.vodProvider(src) }

    val p = playing
    if (p != null) {
        // Verlauf: zählt, wenn der Film bzw. die Folge 10 s läuft (vorher wieder raus = nur hineingeschaut).
        // Serien stehen mit der Serie drin, nicht je Folge. Erwachsenen-Kategorien/-Titel nie (AppController.noteHistory).
        LaunchedEffect(p.resumeKey) {
            val ref = p.cont?.ref ?: return@LaunchedEffect
            delay(10_000)
            val catName = ref.cat?.let { c -> browseMem.catCache["${ref.sourceId}|${if (ref.series) "s" else "m"}"]?.firstOrNull { it.id == c }?.name }
            app.noteHistory(ref, catName)
        }
        // neuer Player je Film/Folge (nächste Folge = neuer Eintrag)
        androidx.compose.runtime.key(p.url, p.resumeKey) {
            VodPlayer(
                app, p,
                onExit = { pos, dur ->
                    app.saveResume(p.resumeKey, pos, dur)
                    p.cont?.let { app.noteContinue(it) }
                    // zurück in der Serie: Staffel und Folge, die zuletzt lief
                    p.cont?.let { c -> c.episode?.let { e -> detailSpots[c.ref.id] = DetailSpot(season = e.season, episode = e.id) } }
                    playing = null
                },
                onNext = { np ->
                    // diese Folge ist zu Ende geschaut
                    app.saveResume(p.resumeKey, 0, 0)
                    p.cont?.let { app.noteContinue(it) }
                    qaLog("VOD_NEXT ${np.title}")
                    playing = np
                },
            )
        }
        return
    }

    val t = trailer
    if (t != null) {
        TrailerView(app, t, onClose = { trailer = null }, beforeApp = {
            detailList?.getOrNull(detailIdx)?.let { markReturn(de.aze.iptv.data.VodRef.of(src.id, series, it)) }
        })
        return
    }

    val dl = detailList
    if (dl != null && detailIdx in dl.indices) {
        // Handy/Tablet: ↑ wischen = nächster Film der Kategorie, ↓ = voriger, ← → = zurück zur Kachel-Übersicht
        // Absturz 23.12. (Aziz): beim Wechsel zwischen „Ähnliche Filme“ und der Liste davor zeichnet der Übergang den alten
        // Titel noch kurz weiter – mit der alten Nummer in der neuen, kürzeren Liste. Neue Liste = alles neu aufbauen.
        androidx.compose.runtime.key(dl) {
        SwipeDetail(
            enabled = Device.isTouch, count = dl.size, index = detailIdx, kind = if (series) "Serie" else "Film",
            onIndex = { n ->
                detailIdx = n
                // zurück in der Übersicht: dort, wo man zuletzt war
                // (nicht beim Blättern in „Ähnliche Filme“ – das ist eine andere Liste)
                if (detailPath.isEmpty()) { if (browseMem.searching) browseMem.searchIdx = n else browseMem.openIdx = n }
                qaLog("VOD_WISCHEN ${n + 1}/${dl.size} ${dl[n].name}")
            },
            onBack = closeDetail,
        ) { idx ->
            DetailView(
                app = app, api = api, item = dl[idx], series = series, sourceId = src.id,
                fromHistory = detailFromHistory,
                onPlay = { playing = it },
                onBack = closeDetail,
                // Ähnlichen Titel öffnen: die ähnlichen werden die neue Liste (▼▲/Wischen blättert darin)
                onOpenSimilar = { list, i ->
                    detailSpots[dl[idx].id] = DetailSpot(similar = list[i].id)
                    detailPath.add(DetailStep(dl, idx, detailFromHistory))
                    detailSpots.remove(list[i].id)
                    detailList = list; detailIdx = i; detailFromHistory = false
                },
                spot = detailSpots[dl[idx].id],
                onSpotUsed = { detailSpots.remove(dl[idx].id) },
                onTrailer = { ids ->
                    detailSpots[dl[idx].id] = DetailSpot(trailer = true)
                    // auf Wunsch gleich in der YouTube-App (Einstellung), Zurück kommt hierher; sonst im Player der App
                    if (app.trailerExternal) { markReturn(de.aze.iptv.data.VodRef.of(src.id, series, dl[idx])); freeForOtherApp(vodContext) }
                    if (app.trailerExternal && de.aze.iptv.data.YouTube.openInApp(vodContext, ids.first())) qaLog("TRAILER_YOUTUBE_APP ${ids.first()} direkt")
                    else { app.clearVodReturn(); trailer = ids }
                },
            )
        }
        }
        return
    }

    if (discover) {
        DiscoverScreen(
            app,
            onOpenRef = { ref ->
                val i = vodSources.indexOfFirst { it.id == ref.sourceId }
                if (i >= 0) {
                    sourceIdx = i; series = ref.series
                    detailList = listOf(ref.toItem()); detailIdx = 0; detailFromHistory = false; detailFromDiscover = true
                }
            },
            onClose = { discover = false },
            // laufende Sendung gewählt: zum Fernsehen, nicht zurück in die Filme (Aziz 02.01.)
            onLive = { discover = false; onExit() },
        )
        return
    }

    Browse(
        mem = browseMem,
        app = app, api = api, series = series, sourceId = src.id,
        sourceLabel = src.name,
        sources = vodSources,
        multi = vodSources.size > 1,
        onSwitch = { series = it },
        // Kategorie einer anderen Playlist gewählt: diese wird die aktive (Kategorie bleibt gewählt)
        onSelectSource = { i, catId ->
            if (i in vodSources.indices && i != sourceIdx) {
                browseMem.pendingSel = catId
                qaLog("VOD_PLAYLIST ${vodSources[i].name}")
                sourceIdx = i
            }
        },
        onOpen = { list, idx, fromHist -> browseMemOpened[0] = true; detailPath.clear(); detailSpots.clear(); detailList = list; detailIdx = idx; detailFromHistory = fromHist },
        onExit = onExit,
        onBackOut = onBackOut,
        onOpenSettings = { keepPlace(); onOpenSettings() },
        onFootball = onFootball?.let { fb -> { keepPlace(); fb() } },
        onSkorText = onSkorText?.let { sk -> { keepPlace(); sk() } },
        onQuit = onQuit,
        onDiscover = { qaLog("VOD_ENTDECKEN"); discover = true },
    )
}

/** Zeile der Kategorienliste: Kopfzeile einer Playlist (cat == null) oder eine Kategorie */
private class VodCatRow(
    val src: Int,
    val srcId: String,
    val cat: VodCategory?,
    val key: String,
    val active: Boolean,
    val count: Int? = null,
)

/**
 * Kopfzeile einer Playlist in der Kategorienliste. Ab zwei Playlists mit Anzahl und ▲ (aufgeklappt) / ▼ (zugeklappt),
 * OK klappt – wie die Gruppen beim Fernsehen. Mit nur einer Playlist steht nur ihr Name da (nicht anwählbar).
 */
@Composable
private fun VodPlaylistHeader(name: String, active: Boolean, multi: Boolean, count: Int?, collapsed: Boolean, kind: String, tint: Color, onToggle: () -> Unit) {
    if (!multi) {
        // eine Playlist: nur ihr Name mit dem Farbstreifen (nicht anwählbar)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(start = 6.dp, top = 2.dp, bottom = 4.dp).qaPos("PL $name"),
        ) {
            Box(Modifier.padding(end = 8.dp).width(3.dp).height(16.dp).background(tint, RoundedCornerShape(2.dp)))
            Text(name, color = Palette.TextSoft, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        return
    }
    // wie beim Fernsehen (Aziz 03.12.): eigene ruhige Farbe je Playlist, etwas Abstand, Schrift nicht fett
    Focusable(modifier = Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 2.dp), onClick = onToggle, qaName = "PL $name") { focused ->
        PlaylistHeadRow(
            title = name,
            detail = count?.let { "$it Kategorien" },
            arrow = if (collapsed) "▼" else "▲",
            tint = tint,
            focused = focused,
            active = active,
        )
    }
}

/**
 * Fernseher: Cover immer gleich groß – Breite aus der vollen Bildschirmbreite (≥ 112 dp, Reihe füllt die Breite);
 * auch für die Platzhalter beim Laden.
 */
private fun tvCellWidth(screenWidthDp: Int): Float {
    val full = (screenWidthDp - 48 - 8).coerceAtLeast(124)
    val cols = ((full + 12) / 124).coerceAtLeast(1)
    return kotlin.math.floor((full - (cols - 1) * 12f) / cols - 0.5f).coerceAtLeast(100f)
}

/**
 * Stelle in Filme & Serien, wenn man von dort in die Einstellungen, zu „Fußball heute“ oder SkorText geht (Aziz 22.12.:
 * „genau an der gleichen Stelle zurückkommen, wo wir rein sind“). Gilt nur für die Rückkehr von dort ([returning]);
 * öffnet man Filme/Serien normal, geht es wie bisher mit den Kategorien los.
 */
object VodKeep {
    internal var place: Any? = null
    var series = false
        internal set
    var returning = false
}
private class VodPlace(val mem: BrowseMemory, val sourceId: String)

/** Wo man in den Details war: Staffel, Folge, Trailer-Knopf oder ähnlicher Film – dorthin geht die Markierung zurück */
private class DetailSpot(val season: Int? = null, val episode: String? = null, val trailer: Boolean = false, val similar: String? = null)
private class DetailStep(val list: List<VodItem>, val idx: Int, val history: Boolean)

/** Wo man im Katalog zuletzt war (kein Compose-Zustand: wird nur beim Wiederaufbau der Übersicht gelesen). */
private class BrowseMemory {
    /** Kategorien-Leiste gerade offen (für die Rückkehr aus den Einstellungen) */
    var catsNow = false
    /** Suche in Filme/Serien mitnehmen beim Wechsel über „Auch in Serien: …“ (Aziz 15./16.12.: Suchen zusammenlegen) */
    var carrySearch: String? = null
    var srcId: String? = null
    var series = false
    /** beim Wechsel in eine andere Playlist: diese Kategorie dort wählen */
    var pendingSel: String? = null
    /** Kategorien je Playlist ("id|m"/"id|s") – beim Wechsel sofort da, und für die Kopfzeilen der anderen Playlists */
    val catCache = androidx.compose.runtime.mutableStateMapOf<String, List<VodCategory>>()
    /** Anzahl je Kategorie je Playlist (sobald bekannt) */
    val countCache = androidx.compose.runtime.mutableStateMapOf<String, Map<String, Int>>()
    var selected = 0
    var selectedId: String? = null
    var query: String? = null
    var openIdx = -1
    var openAt = ""
    /** Suchseite offen (Aziz 11.12.: ganze Seite mit Covern; Zurück aus den Details bleibt in der Suche) */
    var searching by mutableStateOf(false)
    var searchText = ""
    /** in der Suche geöffneter Treffer – dorthin zurück */
    var searchIdx = -1
    /** zuletzt markiertes Cover der Übersicht – nach der Suche wieder dorthin */
    var lastFocus = -1
    var lastFocusAt = ""
}

@kotlin.OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun Browse(
    mem: BrowseMemory,
    app: AppController,
    api: VodProvider,
    series: Boolean,
    sourceId: String,
    sourceLabel: String,
    sources: List<de.aze.iptv.data.PlaylistSource>,
    multi: Boolean,
    onSwitch: (Boolean) -> Unit,
    onSelectSource: (Int, String) -> Unit,
    onOpen: (List<VodItem>, Int, Boolean) -> Unit,
    onExit: () -> Unit,
    onBackOut: () -> Unit = onExit,
    onOpenSettings: () -> Unit,
    onFootball: (() -> Unit)? = null,
    onSkorText: (() -> Unit)? = null,
    onQuit: (() -> Unit)? = null,
    onDiscover: () -> Unit = {},
) {
    val keep = mem.srcId == sourceId && mem.series == series
    if (!keep) {
        // andere Playlist oder Filme ↔ Serien: von vorn – bei Playlist-Wechsel über die Kategorienliste die dort gewählte Kategorie
        mem.selectedId = if (mem.series == series) mem.pendingSel else null
        mem.pendingSel = null
        mem.srcId = sourceId; mem.series = series; mem.selected = 0; mem.query = null; mem.openIdx = -1
        mem.searching = false; mem.searchIdx = -1; mem.lastFocus = -1
        // über „Auch in Serien/Filmen“ gewechselt: dieselbe Suche gleich wieder offen
        mem.carrySearch?.let { t -> mem.carrySearch = null; mem.searching = true; mem.searchText = t; qaLog("VOD_SUCHE_MITGENOMMEN") }
    }
    val cacheKey = "$sourceId|${if (series) "s" else "m"}"
    var cats by remember(api, series) { mutableStateOf<List<VodCategory>?>(mem.catCache[cacheKey]) }
    // gewählte Kategorie per id: oben kommen eigene Listen dazu oder fallen weg (Weiterschauen leer), die Auswahl bleibt
    var selectedId by remember(api, series) { mutableStateOf(mem.selectedId) }
    var items by remember(api, series) { mutableStateOf<List<VodItem>?>(null) }
    var error by remember(api, series) { mutableStateOf<String?>(null) }
    var counts by remember(api, series) { mutableStateOf(mem.countCache[cacheKey] ?: emptyMap()) }
    var menu by remember { mutableStateOf(false) }
    // Fernseher (Entwurf „Filme-Übersicht neu“, Aziz 30.11.): Cover über die ganze Breite mit großem Bild oben,
    // die Kategorien als Leiste von links (◀ oder Zurück). Handy/Tablet bleibt wie bisher.
    val browseCfg = androidx.compose.ui.platform.LocalConfiguration.current
    val tvLook = !Device.isTouch && browseCfg.screenHeightDp >= 400
    // Beim Öffnen von Filme/Serien zuerst die Kategorien zeigen – man sucht sich aus, wo man hineingeht (Aziz 01.12.,
    // Video: OK auf „Filme“ landete gleich in einer Kategorie). Zurück aus den Details: wieder auf dem Cover.
    var catsOpen by remember { mutableStateOf(tvLook && mem.openIdx < 0) }
    // Handy hochkant (Aziz 02.12.): zu schmal für Kategorien UND Cover nebeneinander → erst die Kategorien über die
    // ganze Breite, Antippen zeigt die Cover (3 je Reihe), „‹ Kategorien“ bzw. Zurück wieder die Liste
    val portraitLook = Device.portraitLayouts && Device.isTouch && browseCfg.screenWidthDp < 600 && browseCfg.screenHeightDp > browseCfg.screenWidthDp
    var catsShown by remember { mutableStateOf(mem.openIdx < 0) }
    mem.catsNow = (tvLook && catsOpen) || (portraitLook && catsShown)
    // Cover, auf das die Markierung zurückgeht, wenn die Kategorien-Leiste zugeht
    val posterFirst = remember { FocusRequester() }
    // Suche als ganze Seite (Aziz 11.12.): merkt sich vorher, wo man war – Zurück aus der Suche führt genau dorthin
    fun openSearch() {
        if (tvLook && !catsOpen && !menu && mem.lastFocus >= 0) { mem.openIdx = mem.lastFocus; mem.openAt = mem.lastFocusAt }
        else mem.openIdx = -1
        menu = false
        mem.searchText = ""; mem.searchIdx = -1
        mem.searching = true
        qaLog("VOD_SUCHSEITE auf")
    }
    // Aziz 07.12.: langes OK = ausblenden (mit Rückfrage), nicht mehr Suche. Die Suche bleibt ganz oben über den
    // Kategorien und im Menü.
    var hideAsk by remember { mutableStateOf<Pair<String, VodCategory>?>(null) } // Playlist-id, Kategorie
    var refocusCats by remember { mutableStateOf(0) }
    var query by remember(api, series) { mutableStateOf<String?>(mem.query) }
    var results by remember(api, series) { mutableStateOf<List<VodItem>?>(null) }
    mem.query = query
    val catFocus = remember { FocusRequester() }
    // Rundlauf in der Kategorien-Liste: je Zeile ein fester Anker (Schlüssel = Zeilen-Schlüssel)
    val catReqs = remember { HashMap<String, FocusRequester>() }
    val openFocus = remember { FocusRequester() }
    // eigene Suche (nur Filme bzw. nur Serien): Zeile ganz oben über den Kategorien, erster Treffer
    val searchFocus = remember { FocusRequester() }
    val firstHitFocus = remember { FocusRequester() }
    var focusHits by remember { mutableStateOf(false) }
    // +1: über den Kategorien steht die Suchzeile
    val catListState = androidx.compose.foundation.lazy.rememberLazyListState(initialFirstVisibleItemIndex = (mem.selected + 1 - 3).coerceAtLeast(0))
    val kind = if (series) "Serien" else "Filme"
    val scope = androidx.compose.runtime.rememberCoroutineScope()

    BackHandler(enabled = !mem.searching) {
        when {
            menu -> onBackOut()
            query != null -> {
                // Suche beenden: zurück zur Suchzeile (der Treffer mit dem Fokus verschwindet gleich);
                // Fernseher: wieder auf die Cover der Kategorie
                query = null
                if (!tvLook || catsOpen) scope.launch { withFrameNanos { }; runCatching { searchFocus.requestFocus() } }
            }
            // Fernseher: erst die Kategorien zeigen, dann das Menü, dann raus
            tvLook && !catsOpen -> { catsOpen = true; qaLog("VOD_KATEGORIEN auf (Zurück)") }
            // Handy hochkant: von den Covern zurück zur Kategorienliste
            portraitLook && !catsShown -> { catsShown = true; qaLog("VOD_KATEGORIEN auf (Zurück)") }
            else -> menu = true
        }
    }

    // Markierung verloren (Durcheinander-Test): zurück auf die Kategorie bzw. das Cover
    val rescueTick = FocusRescue.tick
    LaunchedEffect(rescueTick) {
        if (rescueTick == 0 || menu) return@LaunchedEffect
        withFrameNanos { }
        val ok = if (!tvLook || catsOpen) runCatching { catFocus.requestFocus() }.isSuccess else runCatching { posterFirst.requestFocus() }.isSuccess
        if (!ok) runCatching { searchFocus.requestFocus() }
    }
    LaunchedEffect(api, series) {
        cats = runCatching { if (series) api.seriesCategories() else api.movieCategories() }
            .onFailure { error = "Kategorien konnten nicht geladen werden." }
            .getOrDefault(emptyList())
        cats?.takeIf { it.isNotEmpty() }?.let { mem.catCache[cacheKey] = it }
        // (beim Playlist-Wechsel über die Liste ist das dieselbe Zeile, die schon markiert ist)
        // Fernseher: die Markierung startet auf den Covern (siehe unten), außer die Leiste ist offen
        withFrameNanos { }
        if (!tvLook || catsOpen) runCatching { catFocus.requestFocus() }
    }
    // Die anderen Playlists: ihre Kategorien für die Liste (Kopfzeile mit Anzahl, aufgeklappt mit Kategorien)
    LaunchedEffect(series, sources) {
        for (s in sources) {
            val k = "${s.id}|${if (series) "s" else "m"}"
            if (s.id == sourceId || mem.catCache.containsKey(k)) continue
            val l = runCatching { app.vodProvider(s).let { if (series) it.seriesCategories() else it.movieCategories() } }
                .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
                .getOrNull() ?: continue
            mem.catCache[k] = l
        }
    }
    // Anzahl je Kategorie im Hintergrund holen (große Listen brauchen ein paar Sekunden)
    val ctx = LocalContext.current
    LaunchedEffect(api, series) {
        // erst wenn die erste Kategorie da ist – sonst konkurriert die große Gesamtliste mit ihr (und mit den Covern)
        androidx.compose.runtime.snapshotFlow { items }.first { it != null }
        delay(1_500)
        counts = runCatching { api.counts(series) }.getOrDefault(emptyMap())
        if (counts.isNotEmpty()) mem.countCache[cacheKey] = counts
        // Danach im Hintergrund die Cover der bevorzugten Sprache (z. B. erst alle deutschen, dann türkischen
        // Kategorien), dann der Rest – in kleinen Portionen, damit die Leitung frei bleibt.
        val pref = app.vodLang
        // nur einmal je App-Start: lief sonst nach jedem Zurück aus einem Film wieder an (240 Bilder auspacken)
        if (pref == 2 || cacheKey in prefetchDone) return@LaunchedEffect
        val all = runCatching { api.all(series) }.getOrNull() ?: return@LaunchedEffect
        // Ausgeblendete Kategorien (und Erwachsenen-Filter) werden gar nicht erst geladen
        val skip = cats.orEmpty().filter {
            app.isVodHidden(sourceId, series, it.id) || (app.adultFilter && de.aze.iptv.data.AdultFilter.isAdult(it.name))
        }.map { it.id }.toSet()
        val langOf = cats.orEmpty().associate { it.id to vodLanguage(it.name) }
        val order = if (pref == 0) listOf("de", "tr") else listOf("tr", "de")
        // Nicht die ganze Bibliothek vorladen (überlastet Leitung und Anbieter-Server):
        // nur die ersten Reihen (24 Cover) jeder Kategorie der bevorzugten Sprache, höchstens 240.
        delay(8_000)
        Steer.quiet()
        prefetchDone.add(cacheKey)
        // Durchsuchen der ganzen Bibliothek nicht im Bedien-Teil (sonst ruckelt das Blättern genau dann)
        val queue = withContext(Steer.low) {
            val visible = all.filter { it.cat !in skip }
            order.flatMap { l -> visible.filter { langOf[it.cat] == l }.groupBy { it.cat }.values.flatMap { it.take(24) } }
                .mapNotNull { it.poster }.distinct().take(240)
        }
        qaLog("VOD_PREFETCH ${queue.size} Cover (${order.joinToString(" → ")} zuerst)")
        CoverUrls.prefetch(ctx, queue) { posterRequest(ctx, it) }
    }
    // zurück in der Übersicht: kein YouTube-Player mehr im Hintergrund (Aziz 27.12.: Blättern war zäh)
    LaunchedEffect(Unit) { Steer.place = "Filme-Übersicht"; delay(300); YtPool.clear("Übersicht") }
    // Erwachsenen-Filter: solche Kategorien gar nicht erst zeigen
    val adultOff = app.adultFilter
    val allCats = remember(cats, adultOff) {
        cats.orEmpty().let { l -> if (adultOff) l.filterNot { de.aze.iptv.data.AdultFilter.isAdult(it.name) } else l }
    }
    // Vom Nutzer ausgeblendete Kategorien (Dialog „Kategorien ausblenden“)
    val hiddenVod = app.vodHidden
    val catList = remember(allCats, hiddenVod, sourceId, series) {
        allCats.filterNot { app.isVodHidden(sourceId, series, it.id) }
    }
    // Eigene Listen ganz oben (Aziz 25.11.): Weiterschauen, Merkliste, Neu hinzugefügt
    val contEntries = app.continueFor(sourceId, series)
    val watchRefs = app.watchFor(sourceId, series)
    val newOk = remember(cats) { cats != null && api.supportsNew() }
    val hasCont = contEntries.isNotEmpty()
    val hasWatch = watchRefs.isNotEmpty()
    // Verlauf: beim Anzeigen noch einmal ohne Erwachsenen-Kategorien (falls die Kategorie beim Merken unbekannt war)
    val historyAll = app.vodHistory
    val histRefs = remember(historyAll, cats, sourceId, series) {
        val names = cats.orEmpty().associate { it.id to it.name }
        app.historyFor(sourceId, series).filter { r -> de.aze.iptv.data.VodLibrary.historyAllowed(r, r.cat?.let { names[it] }) }
    }
    val hasHist = histRefs.isNotEmpty()
    // Heruntergeladen (Aziz 26.11.): Filme bzw. Serien dieser Playlist, die (ganz oder teilweise) auf dem Gerät liegen
    val dlEntries = de.aze.iptv.data.Downloader.entries
    val dlRefs = remember(dlEntries, sourceId, series) {
        dlEntries.filter { it.ref.sourceId == sourceId && it.ref.series == series }.sortedByDescending { it.added }
            .map { it.ref }.distinctBy { it.id }
    }
    val hasDl = dlRefs.isNotEmpty()
    // Verlauf steht IMMER da (auch leer, mit Hinweis) – Aziz 03.12.: „mir fehlt der Verlauf“ (er war noch leer und darum
    // unsichtbar); erst sobald die Kategorien geladen sind (cats != null)
    val shownCats = remember(hasCont, hasHist, hasWatch, hasDl, newOk, catList, cats != null) {
        buildList {
            if (hasCont) add(VodCategory(CAT_CONTINUE, "▶ Weiterschauen"))
            if (hasHist || cats != null) add(VodCategory(CAT_HISTORY, HISTORY_NAME))
            if (hasDl) add(VodCategory(CAT_DL, "⬇ Heruntergeladen"))
            if (hasWatch) add(VodCategory(CAT_WATCH, "★ Merkliste"))
            if (newOk) add(VodCategory(CAT_NEW, "✦ Neu hinzugefügt"))
            addAll(catList)
        }
    }
    // Anfang (oder gewählte Liste fällt weg): Weiterschauen, sonst die erste Kategorie des Anbieters –
    // nicht „Neu hinzugefügt“, das braucht die ganze Bibliothek und wäre beim Öffnen zu langsam
    val catKeys = remember(shownCats) {
        val seen = HashMap<String, Int>()
        shownCats.map { c -> val n = (seen[c.id] ?: 0) + 1; seen[c.id] = n; if (n == 1) c.id else "${c.id}#$n" }
    }
    val selected = shownCats.indexOfFirst { it.id == selectedId }.let { at ->
        if (at >= 0) at else shownCats.indexOfFirst { it.id == CAT_CONTINUE || !it.id.startsWith("@") }.coerceAtLeast(0)
    }
    val selCat = shownCats.getOrNull(selected)
    // ---- Kategorienliste über alle Playlists (Aziz 27.11.) ----
    val catCacheNow = mem.catCache.toMap()
    val collapsedNow = app.vodCollapsed
    val ownLists = sources.map { s -> Triple(app.continueFor(s.id, series).isNotEmpty(), app.historyFor(s.id, series).isNotEmpty(), app.watchFor(s.id, series).isNotEmpty()) }
    // (nur ob es eigene Listen gibt – sonst wurden beim Entfernen eines Films alle Kategorien aller Playlists neu geprüft)
    val otherLists: Map<String, List<VodCategory>?> = remember(catCacheNow, hiddenVod, adultOff, dlEntries, series, sources, sourceId, ownLists) {
        sources.associate { s ->
            val raw: List<VodCategory>? = if (s.id == sourceId) null else catCacheNow["${s.id}|${if (series) "s" else "m"}"]
            val shown: List<VodCategory>? = raw?.let { r ->
                val filtered = r.filterNot { c -> (adultOff && de.aze.iptv.data.AdultFilter.isAdult(c.name)) || app.isVodHidden(s.id, series, c.id) }
                buildList<VodCategory> {
                    if (app.continueFor(s.id, series).isNotEmpty()) add(VodCategory(CAT_CONTINUE, "▶ Weiterschauen"))
                    if (app.historyFor(s.id, series).isNotEmpty()) add(VodCategory(CAT_HISTORY, HISTORY_NAME))
                    if (dlEntries.any { d -> d.ref.sourceId == s.id && d.ref.series == series }) add(VodCategory(CAT_DL, "⬇ Heruntergeladen"))
                    if (app.watchFor(s.id, series).isNotEmpty()) add(VodCategory(CAT_WATCH, "★ Merkliste"))
                    if (filtered.isNotEmpty() && runCatching { app.vodProvider(s).supportsNew() }.getOrDefault(false)) add(VodCategory(CAT_NEW, "✦ Neu hinzugefügt"))
                    addAll(filtered)
                }
            }
            s.id to shown
        }
    }
    // Playlists ohne Filme/Serien (reine Live-Listen) erscheinen gar nicht; die aktive immer
    val listedSources = sources.indices.filter { i ->
        val s = sources[i]
        s.id == sourceId || otherLists[s.id]?.isNotEmpty() != false
    }
    // Ab zwei Playlists: Kopfzeilen zum Auf-/Zuklappen; mit einer nur der Name obendrüber (Aziz 27.11.)
    val multiShown = listedSources.size > 1
    val catRows = remember(listedSources, otherLists, shownCats, catKeys, collapsedNow, multiShown, cats) {
        val out = ArrayList<VodCatRow>()
        for (i in listedSources) {
            val s = sources[i]
            val active = s.id == sourceId
            val list: List<VodCategory>? = if (active) (if (cats == null) null else shownCats) else otherLists[s.id]
            out += VodCatRow(i, s.id, null, "pl|${s.id}", active, list?.count { !it.id.startsWith("@") })
            if (multiShown && "${s.id}|${if (series) "s" else "m"}" in collapsedNow) continue
            if (active) shownCats.forEachIndexed { j, c -> out += VodCatRow(i, s.id, c, "${s.id}|${catKeys.getOrElse(j) { "$j|${c.id}" }}", true) }
            else {
                val seen = HashMap<String, Int>()
                list?.forEach { c ->
                    val n = (seen[c.id] ?: 0) + 1; seen[c.id] = n
                    out += VodCatRow(i, s.id, c, "${s.id}|" + (if (n == 1) c.id else "${c.id}#$n"), false)
                }
            }
        }
        out
    }
    // Aktive Playlist hat gar keine Filme/Serien (z. B. reine Live-Liste), eine andere schon: gleich dorthin
    LaunchedEffect(cats, otherLists) {
        if (cats?.isEmpty() != true) return@LaunchedEffect
        val i = listedSources.firstOrNull { sources[it].id != sourceId && otherLists[sources[it].id]?.isNotEmpty() == true } ?: return@LaunchedEffect
        val l = otherLists[sources[i].id] ?: return@LaunchedEffect
        val first = l.firstOrNull { !it.id.startsWith("@") } ?: l.first()
        qaLog("VOD_PLAYLIST_LEER → ${sources[i].name}")
        onSelectSource(i, first.id)
    }
    val selectedRow = catRows.indexOfFirst { it.active && it.cat != null && it.cat.id == selCat?.id }
    mem.selected = selectedRow.coerceAtLeast(0)
    mem.selectedId = selCat?.id ?: selectedId
    LaunchedEffect(selCat?.id, cats) {
        if (cats != null && selCat != null && selCat.id != selectedId) selectedId = selCat.id
    }
    // eigene Liste geändert (z. B. Eintrag entfernt): neu anzeigen
    val specialData: Any? = when (selCat?.id) {
        CAT_CONTINUE -> contEntries
        CAT_HISTORY -> histRefs
        CAT_WATCH -> watchRefs
        CAT_DL -> dlRefs
        else -> null
    }
    val vodSort = app.vodSort
    LaunchedEffect(api, series, selCat?.id, cats, catList, specialData, vodSort) {
        val c = selCat ?: return@LaunchedEffect
        // Altes Raster bleibt kurz stehen: ist die Kategorie schnell da (Gesamtliste im Speicher), gibt es kein
        // „Lade …“-Aufblitzen; erst wenn es dauert, kommt die Ladeanzeige.
        delay(150) // erst laden, wenn man kurz auf einer Kategorie stehen bleibt
        val t0 = System.currentTimeMillis()
        val showLoading = launch { delay(250); items = null }
        val adultOn = app.adultFilter
        items = runCatching {
            val l = when (c.id) {
                CAT_CONTINUE -> contEntries.map { it.ref.toItem() }
                CAT_HISTORY -> histRefs.map { it.toItem() }
                CAT_WATCH -> watchRefs.map { it.toItem() }
                CAT_DL -> dlRefs.map { it.toItem() }
                CAT_NEW -> {
                    // die neuesten Titel des Anbieters – ohne ausgeblendete Kategorien und NIE Erwachsenen-Inhalte
                    // (Aziz 27.11.: keine Kategorie, die mit X anfängt, auch wenn der Erwachsenen-Filter aus ist)
                    val all = api.all(series)
                    val shown = catList.filterNot { de.aze.iptv.data.VodLibrary.adultCategory(it.name) }.map { it.id }.toSet()
                    withContext(kotlinx.coroutines.Dispatchers.Default) {
                        de.aze.iptv.data.VodLibrary.newest(all, {
                            (it.cat == null || it.cat in shown) && !de.aze.iptv.data.AdultFilter.isAdult(it.name)
                        })
                    }
                }
                else -> if (series) api.series(c.id) else api.movies(c.id)
            }
            val f = if (adultOn) withContext(kotlinx.coroutines.Dispatchers.Default) { l.filterNot { de.aze.iptv.data.AdultFilter.isAdult(it.name) } } else l
            // Sortieren (Aziz 13.12.): nur echte Kategorien – eigene Listen (Weiterschauen, Neu …) behalten ihre Reihenfolge
            if (vodSort != 0 && !c.id.startsWith("@") && c.id != CAT_NEW) withContext(kotlinx.coroutines.Dispatchers.Default) { de.aze.iptv.data.Similar.sort(f, vodSort) } else f
        }
            // abgebrochen (Kategorie gewechselt): nicht als Fehler werten und die neue Liste nicht überschreiben
            .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
            .onSuccess { error = null; qaLog("VOD_CAT ${c.name} ${it.size} in ${System.currentTimeMillis() - t0} ms") }
            .onFailure { error = "Inhalte konnten nicht geladen werden."; qaLog("VOD_CAT_ERROR ${c.name} ${it.javaClass.simpleName}") }
            .getOrDefault(emptyList())
        showLoading.cancel()
    }
    LaunchedEffect(query, catList) {
        val q = query ?: return@LaunchedEffect
        if (cats == null) return@LaunchedEffect // Kategorien noch nicht da (Rückkehr in eine Suche)
        results = null
        // Nur in Filmen bzw. Serien dieser Playlist, in allen Kategorien – ohne ausgeblendete Kategorien und ohne
        // Titel, die der Erwachsenen-Filter verbirgt (siehe VodSearch)
        val shown = catList.map { it.id }.toSet()
        val adultOn = app.adultFilter
        val t0 = System.currentTimeMillis()
        val all = runCatching { api.all(series) }
            .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
            .getOrDefault(emptyList())
        // ganze Bibliothek durchsuchen: nicht im Bedien-Teil
        results = withContext(kotlinx.coroutines.Dispatchers.Default) {
            de.aze.iptv.data.VodSearch.search(all, q, { it.name }) {
                (it.cat == null || it.cat in shown) && !(adultOn && de.aze.iptv.data.AdultFilter.isAdult(it.name))
            }
        }
        qaLog("VOD_SEARCH „$q“ ${results?.size} Treffer (${if (series) "Serien" else "Filme"}, ${all.size} durchsucht) in ${System.currentTimeMillis() - t0} ms")
    }
    LaunchedEffect(menu) {
        if (!menu && (!tvLook || catsOpen)) {
            withFrameNanos { }
            runCatching { catFocus.requestFocus() }
        }
    }
    // Fernseher: Leiste auf → Markierung auf die gewählte Kategorie; zu → zurück aufs Cover
    var panelSeen by remember { mutableStateOf(false) }
    LaunchedEffect(catsOpen) {
        if (!tvLook) return@LaunchedEffect
        if (!catsOpen && !panelSeen) return@LaunchedEffect
        panelSeen = true
        if (catsOpen) {
            // gewählte Kategorie in Sicht holen (sonst fände die Markierung keine Zeile)
            withFrameNanos { }
            if (selectedRow >= 0) runCatching { catListState.scrollToItem((selectedRow + 1 - 3).coerceAtLeast(0)) }
        }
        repeat(12) {
            withFrameNanos { }
            if (runCatching { (if (catsOpen) catFocus else posterFirst).requestFocus() }.isSuccess) return@LaunchedEffect
        }
        // Kategorie ohne gewählte Zeile (Playlist zugeklappt): irgendeine Zeile der Leiste
        if (catsOpen) runCatching { searchFocus.requestFocus() }
    }

    // nach der Suche: Markierung dorthin, wo man vorher war (Kategorie; ein Cover holt das Raster selbst zurück)
    var wasSearching by remember { mutableStateOf(false) }
    LaunchedEffect(mem.searching) {
        if (mem.searching) { wasSearching = true; return@LaunchedEffect }
        if (!wasSearching) return@LaunchedEffect
        wasSearching = false
        if (mem.openIdx >= 0 && tvLook && !catsOpen) return@LaunchedEffect
        repeat(12) {
            withFrameNanos { }
            if (runCatching { (if (!tvLook || catsOpen) catFocus else posterFirst).requestFocus() }.isSuccess) return@LaunchedEffect
        }
        runCatching { searchFocus.requestFocus() }
    }
    if (mem.searching) {
        val shownIds = remember(catList) { catList.map { it.id }.toSet() }
        val adultOn = app.adultFilter
        // je Bereich eine eigene Suchseite (nach „Auch in Serien“ neu laden)
        androidx.compose.runtime.key(series) {
        VodSearchPage(
            app = app, mem = mem, kind = kind, series = series, sourceId = sourceId, tvLook = tvLook,
            filterKey = shownIds to (cats != null),
            load = { api.all(series) },
            allowed = { (it.cat == null || it.cat in shownIds) && !(adultOn && de.aze.iptv.data.AdultFilter.isAdult(it.name)) },
            onPick = { hits, i -> mem.searchIdx = i; qaLog("VOD_SUCHSEITE öffnet ${hits[i].name}"); onOpen(hits, i, false) },
            onClose = { mem.searching = false; mem.searchText = ""; mem.searchIdx = -1; qaLog("VOD_SUCHSEITE zu") },
            // dieselbe Suche zählt auch im anderen Bereich (Filme ↔ Serien) – ein Druck wechselt dorthin
            loadOther = { api.all(!series) },
            allowedOther = { !(adultOn && de.aze.iptv.data.AdultFilter.isAdult(it.name)) },
            otherKind = if (series) "Filme" else "Serien",
            onOther = { t -> qaLog("VOD_SUCHE_ANDERE $t"); mem.carrySearch = t; onSwitch(!series) },
        )
        }
        return
    }
    val ctxTouch = LocalContext.current
    val touchDevice = Device.isTouch
    Column(Modifier.fillMaxSize().glowScreen().softAppear()) {
    // Tablet/Handy: Leiste oben zum Wechseln (auf dem Fernseher über ◀ im Seitenmenü)
    if (touchDevice) {
        Row(
            Modifier.fillMaxWidth().background(Palette.PanelBrush).horizontalScroll(rememberScrollState()).padding(horizontal = if (rememberFit().slim) 4.dp else 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(if (rememberFit().slim) 0.dp else 8.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            val slimBar = rememberFit().w < 900
            if (slimBar) RoundTouch(LineIcon.TV, "📺 Live-TV", onClick = onExit) else TvButton("📺 Live-TV", onClick = onExit)
            TvButton("Filme", selected = !series, onClick = { query = null; onSwitch(false) })
            TvButton("Serien", selected = series, onClick = { query = null; onSwitch(true) })
            // Handy hochkant: runde Symbole, damit alles ohne Wischen in eine Zeile passt
            if (slimBar) {
                RoundTouch(LineIcon.SEARCH, "🔍 $kind suchen", onClick = { openSearch() })
                RoundTouch(LineIcon.STAR, "Entdecken", onClick = onDiscover)
                RoundTouch(LineIcon.SETTINGS, "⚙ Einstellungen", onClick = onOpenSettings)
            } else {
                TvButton("🔍 $kind suchen", onClick = { openSearch() })
                TvButton("Entdecken", icon = LineIcon.STAR, onClick = onDiscover)
                TvButton("⚙ Einstellungen", onClick = onOpenSettings)
            }
        }
    }
    val gridArea: @Composable (Modifier) -> Unit = { mod ->
        androidx.compose.foundation.layout.BoxWithConstraints(mod) {
            // Fernseher mit Menü + Kategorien daneben: zu schmal für das große Bild oben → nur Kacheln
            val heroRoom = maxWidth >= 560.dp
            val q = query
            val raw = if (q != null) results else items
            // Erwachsenen-Filter läuft schon beim Laden (im Hintergrund), nicht hier beim Zeichnen
            val list = raw
            val title = if (q != null) "Suche: „$q“ · alle Kategorien" + (if (multi) " · $sourceLabel" else "") else selCat?.name.orEmpty()
            // Weiterschauen/Merkliste: einzelne Einträge entfernen (Menütaste; am Handy in den Details)
            val removable = q == null && (selCat?.id == CAT_CONTINUE || selCat?.id == CAT_WATCH || selCat?.id == CAT_HISTORY)
            // Vorschau oben (wie im Entwurf): zeigt den gewählten Film – sonst den ersten der Liste
            // (je Kategorie/Suche – lädt dieselbe Liste neu, z. B. Download-Stand, bleibt die Auswahl)
            val heroState = remember(selCat?.id, q) { mutableStateOf<VodItem?>(null) }
            // Rückkehr aus Details/Film: wieder zum geöffneten Eintrag (nur in derselben Kategorie/Suche)
            val restore = remember(list) { if (list != null && mem.openIdx in list.indices && mem.openAt == "${selCat?.id}|$q") mem.openIdx else -1 }
            // Fernseher: welches Cover markiert ist („2 / 1.234“, und dorthin zurück, wenn die Kategorien-Leiste zugeht)
            val focusedIdx = remember(selCat?.id, q) { mutableIntStateOf(restore.coerceAtLeast(0)) }
            // Fernseher: steht die Markierung schon in den Covern? (dann beim Neuladen derselben Liste nicht springen)
            var gridHasFocus by remember { mutableStateOf(false) }
            // „Zuletzt gesehen“ (Aziz 25.12.): alles auf einmal löschen, danach „Rückgängig“
            val histPage = q == null && selCat?.id == CAT_HISTORY
            val histUndo = histPage && app.canUndoHistory(sourceId, series)
            val clearFocus = remember { FocusRequester() }
            var askClear by remember { mutableStateOf(false) }
            val clearAll: @Composable () -> Unit = {
                TvButton(
                    "Alles löschen", icon = LineIcon.CLOSE, onClick = { askClear = true },
                    modifier = Modifier.padding(end = 12.dp).qaPos("VERLAUF ALLES").focusRequester(clearFocus)
                        .focusProperties {
                            canFocus = !tvLook || (!catsOpen && !menu)
                            if (tvLook) { up = FocusRequester.Cancel; right = FocusRequester.Cancel; down = posterFirst }
                        }
                        .onPreviewKeyEvent { e ->
                            if (!tvLook || e.key != Key.DirectionLeft) false
                            else { if (e.type == KeyEventType.KeyDown) { catsOpen = true; qaLog("VOD_KATEGORIEN auf") }; true }
                        },
                )
            }
            if (askClear) ConfirmDialog(
                if (series) "Zuletzt gesehene Serien löschen?" else "Zuletzt gesehene Filme löschen?",
                "Die ganze Liste wird geleert. Gleich danach kannst du das noch rückgängig machen.", "Alles löschen",
                onYes = { askClear = false; app.clearHistory(sourceId, series) },
                onNo = { askClear = false; scope.launch { repeat(3) { withFrameNanos { } }; runCatching { clearFocus.requestFocus() } } },
            )
            // Fernseher ohne Einträge (oder Playlist ohne Filme): gleich die Kategorien zeigen – sonst wäre nichts anwählbar
            val noCats = cats != null && shownCats.isEmpty()
            LaunchedEffect(list, tvLook, noCats) {
                if (tvLook && !catsOpen && !menu && !histUndo && ((list != null && list.isEmpty() && q == null) || noCats)) {
                    catsOpen = true; qaLog("VOD_KATEGORIEN auf (leer)")
                }
            }
            Column {
                val cfg = androidx.compose.ui.platform.LocalConfiguration.current
                if (tvLook) {
                    // Entwurf „Filme-Übersicht neu“ (Aziz 30.11.): großes Bild oben, darunter Kategorie und Zähler
                    if (!list.isNullOrEmpty() && heroRoom) VodHeroSlot(app, api, heroState, list.first(), series, sourceId, title, big = true)
                    else Spacer(Modifier.height(18.dp))
                    Row(Modifier.fillMaxWidth().padding(start = 28.dp, end = 26.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        GlyphText(
                            title.ifBlank { kind },
                            color = Palette.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                        )
                        if (histPage && !list.isNullOrEmpty()) clearAll()
                        if (!list.isNullOrEmpty() && (removable || (!catsOpen && !menu))) GlyphText(
                            if (removable) "Menütaste ☰: aus der Liste entfernen" else "◀ Kategorien · OK lang = Suche",
                            color = Palette.TextMuted, fontSize = 12.sp, modifier = Modifier.padding(end = 16.dp),
                        )
                        if (!list.isNullOrEmpty()) Text(
                            "${(focusedIdx.intValue + 1).coerceAtMost(list.size)} / ${"%,d".format(java.util.Locale.GERMANY, list.size)}",
                            color = Palette.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                        )
                    }
                } else {
                    // Vorschau nur mit Fernbedienung: am Handy/Tablet startet Antippen den Film sofort, die Leiste
                    // zeigte dort nur den ersten Film und nahm Platz weg (Aziz) → nur Kacheln
                    if (!Device.isTouch && !list.isNullOrEmpty() && cfg.screenHeightDp >= 480 && cfg.screenWidthDp >= 600) {
                        VodHeroSlot(app, api, heroState, list.first(), series, sourceId, title)
                    }
                    // Oben: Kategorie bzw. Suche und rechts die Anzahl
                    Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            title,
                            color = Palette.TextSoft, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                        )
                        if (histPage && !list.isNullOrEmpty()) clearAll()
                        if (list != null) Text("${list.size} $kind", color = Palette.Highlight, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    }
                    if (removable && !list.isNullOrEmpty()) {
                        GlyphText(
                            Device.hint("Menütaste ☰ auf einem Cover: aus der Liste entfernen", "Entfernen: Cover antippen → in den Details"),
                            color = Palette.TextMuted, fontSize = 12.sp, modifier = Modifier.padding(bottom = 6.dp),
                        )
                    }
                }
                Box(if (tvLook) Modifier.padding(horizontal = 24.dp) else Modifier) {
                when {
                    // Laden: ruhige Platzhalter in Covergröße statt „Lade …“ (Aziz 03.12.); Suche: kurze Ladeanzeige
                    list == null -> if (q != null) LoadingHint("Suche läuft …")
                        else PosterPlaceholders(if (tvLook) tvCellWidth(cfg.screenWidthDp).dp else null, tvLook)
                    list.isEmpty() -> Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                        when {
                            q != null -> EmptyHint(LineIcon.SEARCH, "Nichts gefunden", "Ausgeblendete Kategorien werden nicht durchsucht.")
                            histUndo -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                val undoFocus = remember { FocusRequester() }
                                EmptyHint(LineIcon.RECENT, "Alles gelöscht", "Aus Versehen? Solange die App offen ist, kannst du die Liste zurückholen.")
                                TvButton(
                                    "Rückgängig", icon = LineIcon.RECENT, onClick = { app.undoHistory() },
                                    modifier = Modifier.qaPos("VERLAUF ZURUECK").focusRequester(undoFocus)
                                        .focusProperties { canFocus = !tvLook || (!catsOpen && !menu) }
                                        .onPreviewKeyEvent { e ->
                                            if (!tvLook || e.key != Key.DirectionLeft) false
                                            else { if (e.type == KeyEventType.KeyDown) { catsOpen = true; qaLog("VOD_KATEGORIEN auf") }; true }
                                        },
                                )
                                LaunchedEffect(catsOpen, menu) {
                                    if (Device.isTouch || (tvLook && catsOpen) || menu) return@LaunchedEffect
                                    repeat(6) { withFrameNanos { }; if (runCatching { undoFocus.requestFocus() }.isSuccess) return@LaunchedEffect }
                                }
                            }
                            selCat?.id == CAT_HISTORY -> EmptyHint(LineIcon.RECENT, "Noch leer", "Filme und Serien, die du mindestens 10 Sekunden schaust, erscheinen hier – neueste zuerst.")
                            selCat?.id == CAT_CONTINUE -> EmptyHint(LineIcon.PLAY, "Noch nichts angefangen", "Was du anfängst, kannst du hier später weiterschauen.")
                            selCat?.id == CAT_WATCH -> EmptyHint(LineIcon.BOOKMARK, "Merkliste ist leer", "In den Details „Vormerken“ wählen.")
                            selCat?.id == CAT_DL -> EmptyHint(LineIcon.DOWNLOAD, "Noch nichts heruntergeladen", "In den Details „Herunterladen“ wählen.")
                            else -> EmptyHint(if (series) LineIcon.SERIES else LineIcon.MOVIE, "Keine Einträge", "In dieser Kategorie gibt es gerade nichts.")
                        }
                    }
                    else -> {
                      val gridState = androidx.compose.foundation.lazy.grid.rememberLazyGridState(initialFirstVisibleItemIndex = restore.coerceAtLeast(0))
                      // neue Suche: gleich auf den ersten Treffer (mit der Fernbedienung direkt weiter blättern)
                      LaunchedEffect(list) {
                          if (q == null || !focusHits || restore >= 0) return@LaunchedEffect
                          focusHits = false
                          repeat(12) {
                              withFrameNanos { }
                              if (runCatching { firstHitFocus.requestFocus() }.isSuccess) return@LaunchedEffect
                          }
                      }
                      LaunchedEffect(list) {
                          if (restore < 0) return@LaunchedEffect
                          mem.openIdx = -1
                          focusedIdx.intValue = restore
                          repeat(12) {
                              withFrameNanos { }
                              if (runCatching { openFocus.requestFocus() }.isSuccess) return@LaunchedEffect
                          }
                      }
                      // andere Kategorie bzw. neue Suche: oben anfangen (sonst stünde das Raster noch weiter unten);
                      // dieselbe Liste neu geladen (z. B. Download-Stand): Stelle bleibt
                      val listKey = "${selCat?.id}|$q"
                      var shownKey by remember { mutableStateOf<String?>(null) }
                      LaunchedEffect(list) {
                          val changed = shownKey != null && shownKey != listKey
                          shownKey = listKey
                          if (changed && restore < 0 && gridState.firstVisibleItemIndex > 0) gridState.scrollToItem(0)
                      }
                      // Fernseher: die Markierung startet auf dem ersten Cover (Kategorien nur mit ◀)
                      LaunchedEffect(list) {
                          if (!tvLook || q != null || restore >= 0) return@LaunchedEffect
                          repeat(12) {
                              withFrameNanos { }
                              // erst nach einem Bild prüfen: dann ist klar, ob die Markierung noch in den Covern steht
                              // (dieselbe Liste neu geladen) – dann nicht springen
                              if (catsOpen || menu || gridHasFocus) return@LaunchedEffect
                              if (runCatching { posterFirst.requestFocus() }.isSuccess) return@LaunchedEffect
                          }
                      }
                      // Poster der nächsten Reihen schon vorladen, damit beim schnellen Blättern Bilder da sind
                      val ctx = LocalContext.current
                      val vodFast = app.vodFast
                      // Vorrat holt die Cover dieser Kategorie jetzt zuerst (ab der sichtbaren Stelle)
                      androidx.compose.runtime.DisposableEffect(list) {
                          CoverUrls.focusList = list; CoverUrls.focusSeries = series; CoverUrls.focusFrom = 0
                          onDispose { if (CoverUrls.focusList === list) CoverUrls.focusList = null }
                      }
                      LaunchedEffect(gridState) {
                          androidx.compose.runtime.snapshotFlow { gridState.firstVisibleItemIndex }.collect { CoverUrls.focusFrom = it }
                      }
                      LaunchedEffect(list, gridState) {
                          val requested = HashSet<String>()
                          val loader = coil.Coil.imageLoader(ctx)
                          // Nur wenige Cover direkt hinter dem sichtbaren Bereich vorladen, nie die ganze Kategorie.
                          // collectLatest: erst wenn das Blättern 300 ms ruht (sonst drängeln sie sich vor die sichtbaren)
                          androidx.compose.runtime.snapshotFlow { gridState.firstVisibleItemIndex }.collectLatest {
                              kotlinx.coroutines.delay(300)
                              val from = ((gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) + 1).coerceAtMost(list.size)
                              list.subList(from, list.size).take(if (vodFast) 24 else 12).forEach { item ->
                                  val url = item.poster ?: return@forEach
                                  if (requested.add(url)) loader.enqueue(posterRequest(ctx, url, item.name, series))
                              }
                          }
                      }
                      val gridFocus = androidx.compose.ui.platform.LocalFocusManager.current
                      // Fernseher: Cover immer gleich groß – Breite aus der vollen Bildschirmbreite (≥ 112 dp, Reihe füllt die
                      // Breite); mit offener Kategorien-Leiste passen dann nur weniger nebeneinander, statt dass sie größer
                      // werden und die Reihe unten abgeschnitten ist (Emulator-Bild 1.0.368)
                      val tvCellW = remember(cfg.screenWidthDp) { tvCellWidth(cfg.screenWidthDp) }
                      // Fernseher (Aziz 02.12., Foto): beim Blättern rückt die markierte Reihe ganz nach oben – kein Rest der
                      // Reihe darüber, die Reihe selbst ganz sichtbar (statt nur so weit scrollen, bis sie gerade hineinpasst)
                      val defaultScrollSpec = androidx.compose.foundation.gestures.LocalBringIntoViewSpec.current
                      val rowTopPx = with(androidx.compose.ui.platform.LocalDensity.current) { 6.dp.toPx() }
                      val gridScrollSpec = remember(tvLook, rowTopPx, defaultScrollSpec) {
                          if (!tvLook) defaultScrollSpec
                          else object : androidx.compose.foundation.gestures.BringIntoViewSpec {
                              override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = offset - rowTopPx
                          }
                      }
                      androidx.compose.runtime.CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides gridScrollSpec) {
                      LazyVerticalGrid(
                        state = gridState,
                        columns = if (tvLook) GridCells.FixedSize(tvCellW.dp) else GridCells.Adaptive(100.dp),
                        horizontalArrangement = Arrangement.spacedBy(if (tvLook) 12.dp else 8.dp),
                        verticalArrangement = Arrangement.spacedBy(if (tvLook) 14.dp else 8.dp),
                        // Platz für das größer werdende markierte Cover
                        contentPadding = if (tvLook) androidx.compose.foundation.layout.PaddingValues(top = 6.dp, bottom = 16.dp, start = 4.dp, end = 4.dp)
                            else androidx.compose.foundation.layout.PaddingValues(0.dp),
                        // Fernseher: ◀ am linken Rand öffnet die Kategorien-Leiste
                        // Rundlauf (Aziz 12.12.): ▼ in der letzten Reihe → erstes Cover, ▲ in der ersten → letzte Reihe
                        modifier = Modifier.then(if (!histPage) Modifier else Modifier.onPreviewKeyEvent { e ->
                            // „Zuletzt gesehen“: ▲ in der ersten Reihe → „Alles löschen“ (statt Rundlauf nach unten)
                            if (e.key != Key.DirectionUp || e.type != KeyEventType.KeyDown || e.nativeKeyEvent.repeatCount > 0) return@onPreviewKeyEvent false
                            val at = gridState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == focusedIdx.intValue }
                            at?.row == 0 && runCatching { clearFocus.requestFocus() }.isSuccess
                        }).wrapFocus("cover", toStart = { gridState.scrollToItem(0) }, toEnd = { gridState.scrollToItem((list.size - 1).coerceAtLeast(0)) })
                            .then(if (!tvLook) Modifier else Modifier.onFocusChanged { gridHasFocus = it.hasFocus }.onPreviewKeyEvent { e ->
                            if (e.type != KeyEventType.KeyDown || e.key != Key.DirectionLeft) return@onPreviewKeyEvent false
                            if (gridFocus.moveFocus(androidx.compose.ui.focus.FocusDirection.Left)) return@onPreviewKeyEvent true
                            if (e.nativeKeyEvent.repeatCount == 0) { catsOpen = true; qaLog("VOD_KATEGORIEN auf") }
                            true
                        }),
                    ) {
                        gridItemsIndexed(list, key = { i, it -> "$i|${it.id}" }) { idx, item ->
                            // nur das markierte Cover trägt den Rücksprung-Anker (derivedStateOf: beim Blättern werden
                            // nicht alle sichtbaren Cover neu aufgebaut, nur das alte und das neue)
                            val anchor by remember(idx, focusedIdx) { androidx.compose.runtime.derivedStateOf { tvLook && focusedIdx.intValue == idx } }
                            PosterCard(
                                item, number = idx + 1, resumed = !series && app.resumeOf("m:$sourceId:${item.id}") > 0, series = series,
                                // gleiche Karte auf Fernseher, Tablet und Handy (einheitlich, 02.12.)
                                tvBar = true,
                                // Aziz 11.12.: lange OK auf einem Cover öffnet die Suche (mit Vorschlägen beim Tippen)
                                onLongClick = { qaLog("VOD_SUCHE_LANG"); openSearch() },
                                onFocus = { heroState.value = item; focusedIdx.intValue = idx; mem.lastFocus = idx; mem.lastFocusAt = "${selCat?.id}|$q" },
                                modifier = Modifier
                                    .then(if (idx == restore) Modifier.focusRequester(openFocus) else Modifier)
                                    .then(if (idx == 0 && q != null) Modifier.focusRequester(firstHitFocus) else Modifier)
                                    .then(if (anchor) Modifier.focusRequester(posterFirst) else Modifier)
                                    // Fernseher: solange die Kategorien-Leiste offen ist, sind die Cover dahinter nicht anwählbar
                                    .then(if (tvLook) Modifier.focusProperties { canFocus = !catsOpen && !menu } else Modifier)
                                    .then(
                                    if (!removable) Modifier else Modifier.onPreviewKeyEvent { e ->
                                        if (e.key.nativeKeyCode != AndroidKeyEvent.KEYCODE_MENU) return@onPreviewKeyEvent false
                                        if (e.type == KeyEventType.KeyUp) {
                                            // danach steht der Fokus auf dem Cover, das nachrückt
                                            mem.openIdx = idx.coerceAtMost(list.size - 2).coerceAtLeast(0)
                                            mem.openAt = "${selCat?.id}|$q"
                                            when (selCat?.id) {
                                                CAT_CONTINUE -> app.removeContinue(sourceId, series, item.id)
                                                CAT_HISTORY -> app.removeHistory(sourceId, series, item.id)
                                                else -> app.toggleWatch(de.aze.iptv.data.VodRef.of(sourceId, series, item))
                                            }
                                            // letzter Eintrag weg: die Liste verschwindet → Markierung auf die Kategorien
                                            // (erst nach dem Neuaufbau, sonst hinge sie noch an der alten Zeile)
                                            if (list.size <= 1) scope.launch {
                                                repeat(3) { withFrameNanos { } }
                                                if (tvLook) catsOpen = true else runCatching { catFocus.requestFocus() }
                                            }
                                        }
                                        true
                                    },
                                ),
                            ) { mem.openIdx = idx; mem.openAt = "${selCat?.id}|$q"; onOpen(list, idx, q == null && selCat?.id == CAT_HISTORY) }
                        }
                      }
                      }
                    }
                }
                }
            }
        }
    }
    val sideMenu: @Composable () -> Unit = {
        SideMenu(
            // Playlists stehen jetzt alle in der Kategorienliste (Kopfzeilen) – kein Umschalten mehr nötig
            multi = false,
            playlistLabel = sourceLabel,
            onTv = onExit,
            // Filme ↔ Serien (auch OK auf dem schon gewählten Eintrag): Kategorien bleiben offen zum Aussuchen
            onVod = { s -> menu = false; if (tvLook) catsOpen = true; query = null; onSwitch(s) },
            onSearch = { menu = false; openSearch() },
            // hier sucht „Suchen“ nur in Filmen bzw. Serien – so steht es auch da
            searchLabel = "$kind suchen",
            onSettings = onOpenSettings,
            onPlaylist = { menu = false },
            onRight = { menu = false },
            // dasselbe Menü wie beim Fernsehen – auch „Fußball heute“ und „App beenden“
            onFootball = onFootball,
            onSkorText = onSkorText,
            onQuit = onQuit,
            onDiscover = { menu = false; onDiscover() },
        )
    }
    val catPanel: @Composable () -> Unit = {
        Column(
            Modifier
                .then(
                    if (portraitLook) Modifier.fillMaxWidth()
                    else Modifier.width(if (tvLook) 310.dp else minOf(260, (androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp * 0.32f).toInt()).dp),
                )
                .fillMaxHeight()
                // wie die Gruppenübersicht beim Fernsehen; Fernseher: Leiste über dem Bild
                .then(
                    // schwebende, runde Fläche wie Seitenmenü und Gruppenliste (Aziz 23.12.: jedes Menü gleich)
                    if (portraitLook) Modifier.background(Palette.PanelBrush)
                    else Modifier.padding(start = 10.dp, top = 10.dp, bottom = 10.dp).floatPanel(if (series) Tints.Series else Tints.Film),
                )
                .padding(10.dp)
                .onPreviewKeyEvent { e ->
                    if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when {
                        // gehaltenes ◀ (vom Öffnen der Leiste) öffnet nicht gleich das Menü
                        e.key == Key.DirectionLeft -> { if (e.nativeKeyEvent.repeatCount == 0) menu = true; true }
                        // Fernseher: ▶ = Leiste zu, zurück zu den Covern
                        tvLook && e.key == Key.DirectionRight -> { catsOpen = false; qaLog("VOD_KATEGORIEN zu"); true }
                        else -> false
                    }
                },
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(verticalAlignment = Alignment.Bottom, modifier = Modifier.padding(start = 4.dp, bottom = 6.dp)) {
                Text(kind, color = Palette.Text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            }
            if (cats == null) LoadingHint("Kategorien werden geladen …")
            error?.let { Text(it, color = Palette.Error, fontSize = 13.sp) }
            if (cats != null && shownCats.isEmpty() && error == null && !multiShown) {
                EmptyHint(if (series) LineIcon.SERIES else LineIcon.MOVIE, "Keine $kind in dieser Playlist", compact = true)
                api.sourceInfo().takeIf { it.isNotBlank() }?.let { Text("Quelle: $it", color = Palette.TextMuted, fontSize = 11.sp) }
            }
            LazyColumn(
                state = catListState, verticalArrangement = Arrangement.spacedBy(1.dp),
                // Rundlauf (Aziz 12.12.): ▼ unten → Suchzeile oben, ▲ oben → letzte Kategorie
                modifier = Modifier.wrapFocus(
                    "kategorien",
                    toStart = { catListState.scrollToItem(0) },
                    toEnd = { catListState.scrollToItem(catRows.size) },
                    focusStart = { searchFocus.requestFocus(); true },
                    focusEnd = { catRows.lastOrNull { it.cat != null }?.let { catReqs[it.key]?.requestFocus(); true } ?: false },
                ),
            ) {
                // Ganz oben: eigene Suche – ▲ aus der ersten Kategorie oder antippen
                if (cats != null && (shownCats.isNotEmpty() || multiShown)) item(key = "suche") {
                    VodSearchRow(kind = kind, query = query, modifier = Modifier.focusRequester(searchFocus)) { openSearch() }
                }
                // Sortieren (Aziz 13.12.): OK schaltet Wie Anbieter → Neueste zuerst → Beste Bewertung
                // Entdecken: Themensuche über Filme, Serien und TV (Aziz 16.12.)
                if (cats != null && (shownCats.isNotEmpty() || multiShown)) item(key = "entdecken") {
                    VodDiscoverRow(onDiscover)
                }
                if (cats != null && (shownCats.isNotEmpty() || multiShown)) item(key = "sortieren") {
                    VodSortRow(app.vodSort) { app.nextVodSort() }
                }
                // Je Playlist eine Kopfzeile (Name; ab zwei Playlists mit Anzahl und ▲/▼ zum Auf-/Zuklappen,
                // wie die Gruppen beim Fernsehen), darunter ihre Kategorien. Schlüssel = Playlist + Kategorie-id:
                // beim Wechsel in die andere Playlist bleibt die markierte Zeile dieselbe.
                itemsIndexed(catRows, key = { _, r -> r.key }) { ri, r ->
                    val c = r.cat
                    if (c == null) {
                        VodPlaylistHeader(
                            name = sources[r.src].name, active = r.active, multi = multiShown, count = r.count,
                            collapsed = multiShown && app.isVodCollapsed(r.srcId, series),
                            kind = kind,
                            tint = PlaylistTint.of(r.srcId, app.sources.map { it.id }),
                            onToggle = { app.toggleVodCollapsed(r.srcId, series); qaLog("VOD_PLAYLIST_KLAPPEN ${sources[r.src].name}") },
                        )
                        return@itemsIndexed
                    }
                    val own = c.id.startsWith("@")
                    val isSel = r.active && ri == selectedRow
                    Focusable(
                        modifier = Modifier.fillMaxWidth().focusRequester(catReqs.getOrPut(r.key) { FocusRequester() })
                            .then(if (isSel) Modifier.focusRequester(catFocus) else Modifier),
                        onClick = {
                            if (r.active) { selectedId = c.id; query = null } else { query = null; onSelectSource(r.src, c.id) }
                            // Fernseher: OK = diese Kategorie, Leiste zu; Handy hochkant: gleich die Cover
                            if (tvLook) { catsOpen = false; qaLog("VOD_KATEGORIEN zu") }
                            if (portraitLook) { catsShown = false; qaLog("VOD_KATEGORIEN zu") }
                        },
                        // OK lang gedrückt (Aziz 07.12.): Kategorie ausblenden – erst eine Rückfrage. Eigene Listen
                        // (Weiterschauen, Verlauf, Merkliste, Neu, Heruntergeladen) lassen sich nicht ausblenden.
                        onLongClick = {
                            if (own) { app.message = "„${c.name.trim()}“ ist eine eigene Liste und lässt sich nicht ausblenden."; qaLog("KATEGORIE_EIGENE ${c.name}") }
                            else hideAsk = r.srcId to c
                        },
                        // Nur beim Wechsel der Kategorie die Suche beenden (nicht wenn der Fokus nach der Suche zurückkommt)
                        onFocus = {
                            if (!r.active) { query = null; onSelectSource(r.src, c.id) }
                            else if (!isSel) { selectedId = c.id; query = null }
                        },
                        qaName = "K ${c.name}",
                    ) { focused ->
                        val count = if (r.active) when (c.id) {
                            CAT_CONTINUE -> contEntries.size
                            CAT_HISTORY -> histRefs.size
                            CAT_WATCH -> watchRefs.size
                            CAT_DL -> dlRefs.size
                            else -> counts[c.id] ?: items?.size?.takeIf { isSel }
                        } else mem.countCache["${r.srcId}|${if (series) "s" else "m"}"]?.get(c.id)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                // Startauswahl-Look (Aziz 07.12.): Farbschimmer der Filme bzw. Serien, heller Rahmen
                                .then(
                                    when {
                                        focused -> Modifier.focusGlow(RoundedCornerShape(14.dp), if (series) Tints.Series else Tints.Film)
                                        isSel -> Modifier.background((if (series) Tints.Series else Tints.Film).copy(alpha = 0.18f), RoundedCornerShape(14.dp))
                                        else -> Modifier
                                    },
                                )
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            GlyphText(
                                c.name,
                                // eigene Listen (Weiterschauen, Merkliste, Neu) in der Hervorhebungsfarbe
                                color = if (focused) Palette.OnFocus else if (own) Palette.Highlight else Palette.TextSoft,
                                fontSize = 15.sp,
                                fontWeight = if (focused) FontWeight.Medium else FontWeight.Normal,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            if (count != null) {
                                Text(
                                    "$count",
                                    color = if (focused) Palette.OnFocus else Palette.TextMuted,
                                    fontSize = 13.sp,
                                    modifier = Modifier.padding(start = 6.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
    Box(Modifier.fillMaxWidth().weight(1f)) {
        if (portraitLook) {
            Row(Modifier.fillMaxSize()) {
                if (menu) sideMenu()
                if (menu || catsShown) catPanel()
                else Column(Modifier.fillMaxSize()) {
                    TvButton(
                        "‹ Kategorien", modifier = Modifier.padding(start = 10.dp, top = 8.dp),
                        onClick = { catsShown = true; qaLog("VOD_KATEGORIEN auf") },
                    )
                    gridArea(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp))
                }
            }
        } else if (!tvLook) {
            Row(Modifier.fillMaxSize()) {
                // Menü wie beim Fernsehen: schiebt sich links neben die Kategorien
                if (menu) sideMenu()
                catPanel()
                gridArea(Modifier.weight(1f).fillMaxHeight().padding(12.dp))
            }
        } else {
            // Fernseher: Kategorien (und Menü) stehen links NEBEN dem Inhalt – nichts überlappt (Aziz 02.12., Foto:
            // Leiste über dem Bild „nicht grad schön“); Leiste zu = Bild und Cover über die ganze Breite
            Row(Modifier.fillMaxSize()) {
                if (menu) sideMenu()
                if (catsOpen || menu) catPanel()
                gridArea(Modifier.weight(1f).fillMaxHeight())
            }
        }


        hideAsk?.let { (srcId, c) ->
            HideConfirm(
                kind = "Kategorie", name = c.name.trim(),
                what = "Die Kategorie verschwindet bei ${if (series) "Serien" else "Filmen"} aus der Liste – ihre Cover werden auch nicht mehr geladen.",
                where = de.aze.iptv.showAgainVod(series),
                onYes = {
                    hideAsk = null
                    val doHide = { app.hideVodCategory(srcId, series, c.id, c.name.trim()); refocusCats++ }
                    if (app.pinEnabled) app.askPin("Kategorie ausblenden", "Mit PIN geschützt wie die Einstellungen") { doHide() }
                    else doHide()
                },
                onNo = { hideAsk = null; refocusCats++ },
            )
        }
        // nach dem Ausblenden (oder Abbrechen) die Markierung zurück in die Kategorien
        LaunchedEffect(refocusCats) {
            if (refocusCats == 0) return@LaunchedEffect
            while (app.pinRequest != null) kotlinx.coroutines.delay(100)
            repeat(10) {
                androidx.compose.runtime.withFrameNanos { }
                if (runCatching { catFocus.requestFocus() }.isSuccess) return@LaunchedEffect
            }
        }
    }
    }
}

/** Zeile „Sortieren“ unter der Suche: OK wechselt die Reihenfolge der Kacheln */
@Composable
private fun VodDiscoverRow(onClick: () -> Unit) {
    Focusable(modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp), qaName = "VOD_ENTDECKEN", onClick = onClick) { focused ->
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (focused) Modifier.focusGlow(RoundedCornerShape(14.dp), Tints.Series) else Modifier.background(Palette.Highlight.copy(alpha = 0.05f), RoundedCornerShape(14.dp)))
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LineIconView(LineIcon.STAR, if (focused) Palette.OnFocus else Tints.Series, size = 16.dp, modifier = Modifier.padding(end = 8.dp))
            // immer einzeilig – in schmalen Leisten brach der Text sonst Buchstabe für Buchstabe um (Durchsicht 16.12.)
            Text("Entdecken", color = if (focused) Palette.OnFocus else Palette.TextSoft, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (!rememberFit().let { it.upright && !it.slim }) Text("nach Themen", color = if (focused) Palette.OnFocus else Tints.Series, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
        }
    }
}

@Composable
private fun VodSortRow(mode: Int, onClick: () -> Unit) {
    Focusable(modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp), qaName = "VOD_SORTIEREN", onClick = onClick) { focused ->
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (focused) Modifier.focusGlow(RoundedCornerShape(14.dp), Tints.Orange) else Modifier.background(Palette.Highlight.copy(alpha = 0.05f), RoundedCornerShape(14.dp)))
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LineIconView(LineIcon.SLIDERS, if (focused) Palette.OnFocus else Tints.Orange, size = 16.dp, modifier = Modifier.padding(end = 8.dp))
            // Tablet hochkant: schmale Leiste – der Wert neben dem Symbol genügt („Sortie…“ war abgeschnitten)
            if (!rememberFit().let { it.upright && !it.slim }) Text("Sortieren", color = if (focused) Palette.OnFocus else Palette.TextSoft, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Text(de.aze.iptv.data.Similar.sortLabel(mode), color = if (focused) Palette.OnFocus else Tints.Orange, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false,
                modifier = Modifier.qaPos("SORT_WERT ${de.aze.iptv.data.Similar.sortLabel(mode)}"))
        }
    }
}

/**
 * Suchzeile ganz oben in den Kategorien (eigene Suche nur in Filmen bzw. Serien). Ohne Suche „🔍 Filme suchen“,
 * mit Suche der Suchbegriff (OK ändert ihn, Zurück beendet die Suche).
 */
@Composable
private fun VodSearchRow(kind: String, query: String?, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Focusable(modifier = modifier.fillMaxWidth().padding(bottom = 6.dp), qaName = "VOD_SUCHE", onClick = onClick, onLongClick = onClick) { focused ->
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    when {
                        focused -> Modifier.focusGlow(RoundedCornerShape(14.dp), Tints.Sky)
                        query != null -> Modifier.background(Palette.Highlight.copy(alpha = 0.16f), RoundedCornerShape(14.dp))
                        else -> Modifier.background(Palette.Highlight.copy(alpha = 0.07f), RoundedCornerShape(14.dp))
                    },
                )
                .padding(horizontal = 10.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // gleiche Linien-Symbole wie in den anderen Zeilen (statt Emoji)
            LineIconView(LineIcon.SEARCH, if (focused) Palette.OnFocus else Tints.Sky, size = 16.dp, modifier = Modifier.padding(end = 8.dp))
            Text(
                if (query != null) "„$query“" else "$kind suchen",
                color = when {
                    focused -> Palette.OnFocus
                    query != null -> Palette.Highlight
                    else -> Palette.TextSoft
                },
                fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (query != null && focused) Text("OK ändern", color = Palette.OnFocus, fontSize = 11.sp)
        }
    }
}

/**
 * Kleine Cover-Variante: Viele Anbieter verlinken TMDB-Bilder in voller Größe (oft 200–500 KB). TMDB liefert dieselben
 * Bilder auch klein (w185, ca. 15 KB) – für die Kacheln reicht das völlig und lädt ein Vielfaches schneller.
 */
private val tmdbSize = Regex("(image\\.tmdb\\.org/t/p/)(original|w\\d+(_and_h\\d+[^/]*)?|h\\d+)/")
internal fun smallPoster(url: String): String = CoverUrls.small(url, 200, 300)

/**
 * Cover-Adressen: TMDB-Bilder in kleiner Größe; Cover vom Server des Anbieters über images.weserv.nl
 * (holt das Bild einmal ab, verkleinert es auf Kachelgröße und liefert es von schnellen Servern).
 * Klappt das nicht, lädt die App das Original direkt (siehe CoverFallback in MainActivity).
 */
object CoverUrls {
    const val PROXY = "https://images.weserv.nl/"
    @Volatile var proxy = false
    @Volatile var tmdbFirst = false
    /** Filme & Serien gerade offen → Vorrat-Auffüllen pausiert */
    @Volatile var vodOpen = false
    /** gerade offene Kategorie (Filme & Serien offen): deren Cover holt der Vorrat zuerst, ab der sichtbaren Stelle */
    @Volatile var focusList: List<VodItem>? = null
    @Volatile var focusSeries = false
    @Volatile var focusFrom = 0
    /** Zeitpunkt des letzten Umschaltens – der Vorrat pausiert danach kurz */
    @Volatile var lastZap = 0L
    /** eigener Bildlader nur fürs Vorladen (schmale Leitung, siehe MainActivity) */
    @Volatile var bg: coil.ImageLoader? = null

    /** Cover nacheinander im Hintergrund holen (2 gleichzeitig) – blockiert nie die sichtbaren Cover */
    suspend fun prefetch(ctx: android.content.Context, urls: List<String>, request: (String) -> coil.request.ImageRequest) {
        val loader = bg ?: return
        kotlinx.coroutines.coroutineScope {
            urls.chunked(2).forEach { pair ->
                Steer.quiet()
                pair.map { u -> async { runCatching { loader.execute(request(u)) } } }.forEach { it.await() }
            }
        }
    }

    fun small(url: String, w: Int, h: Int, force: Boolean = false): String {
        if (url.contains("image.tmdb.org/t/p/")) return url.replace(tmdbSize, when { w <= 200 -> "$1w185/"; w <= 400 -> "$1w342/"; else -> "$1w780/" })
        if (!(proxy || force) || !url.startsWith("http")) return url
        // Adressen mit Zugangsdaten nie an einen fremden Dienst geben
        val low = url.lowercase()
        if ("username=" in low || "password=" in low || "token=" in low || url.substringAfter("://").substringBefore("/").contains("@")) return url
        return PROXY + "?url=" + java.net.URLEncoder.encode(url, "UTF-8") + "&w=$w&h=$h&fit=cover&output=webp&q=70"
    }
}

/** Poster in fester, kleiner Größe laden: schneller und passt immer in den Zwischenspeicher. */
internal fun posterRequest(context: android.content.Context, url: String?, title: String? = null, series: Boolean = false, shrinkOnServer: Boolean = false): coil.request.ImageRequest =
    coil.request.ImageRequest.Builder(context)
        .data(if (url == null) "tmdb:" else CoverUrls.small(url, 200, 300, force = shrinkOnServer))
        .size(200, 300)
        .crossfade(false)
        // Fester Schlüssel: Kachel, Vorschau und Vorrat teilen sich dasselbe Bild im Arbeitsspeicher, und ein schon
        // geladenes Cover wird beim Zurückblättern sofort gezeigt (ohne den Umweg über den Hintergrund-Thread).
        .apply { val k = "p:" + (url ?: "tmdb:${title.orEmpty()}:$series"); memoryCacheKey(k); placeholderMemoryCacheKey(k) }
        // Titel für den TMDB-Ersatz (nicht Teil des Zwischenspeicher-Schlüssels)
        .apply { if (title != null) { setParameter("title", title, memoryCacheKey = null); setParameter("series", series, memoryCacheKey = null) } }
        .build()

/**
 * Vorschau-Bereich oben in Filme/Serien (Entwurf „Nachtblau – Filme“ / „Kino – Filme“):
 * Titel, Jahr, Bewertung, „Weiter ab …“. Nutzt nur das Poster, das schon im Zwischenspeicher liegt
 * (gleiche Anfrage wie die Kachel) – keine zusätzlichen Downloads, macht nichts langsamer.
 */
/**
 * Liest die Auswahl in einem eigenen Bereich: beim Wechsel des Posters wird NUR die Vorschau neu gezeichnet –
 * nicht die ganze Seite mit Kategorien und Raster (das machte das Blättern unnötig schwer).
 */
@Composable
private fun VodHeroSlot(
    app: AppController, api: VodProvider, hero: androidx.compose.runtime.State<VodItem?>, first: VodItem,
    series: Boolean, sourceId: String, category: String, big: Boolean = false,
) {
    val item = hero.value ?: first
    // Inhaltsangabe: erst laden, wenn die Auswahl 0,6 s auf einem Film ruht (schnelles Blättern löst keine Anfragen aus),
    // danach im Speicher gemerkt – beim Zurückblättern und in den Details sofort da.
    val cacheKey = (if (series) "s:" else "m:") + sourceId + ":" + item.id
    var details by remember(cacheKey) { mutableStateOf(HeroInfo.get(cacheKey)) }
    // Serien: Anzahl Staffeln (großes Bild oben zeigt „3 Staffeln“)
    var seasons by remember(cacheKey) { mutableStateOf(HeroInfo.seasons(cacheKey)) }
    LaunchedEffect(cacheKey) {
        if (details != null && (!series || !big || seasons != null)) return@LaunchedEffect
        kotlinx.coroutines.delay(600)
        if (series) {
            val sd = runCatching { api.seriesDetails(item.id) }.getOrNull() ?: return@LaunchedEffect
            HeroInfo.put(cacheKey, sd.info); HeroInfo.putSeasons(cacheKey, sd.seasons.size)
            details = sd.info; seasons = sd.seasons.size
        } else {
            val d = runCatching { api.movieDetails(item.id) }.getOrNull()
            if (d != null) { HeroInfo.put(cacheKey, d); details = d }
        }
    }
    if (big) {
        // „Weiter ab …“ bzw. bei Serien „Weiter mit S1 E4 ab …“
        val resumeLine = if (!series) app.resumeOf("m:$sourceId:${item.id}").takeIf { it > 0 }?.let { "Weiter ab ${fmtTime(it)}" }
        else app.continueFor(sourceId, true).firstOrNull { it.ref.id == item.id }?.let { e ->
            val at = app.resumeOf(e.resumeKey)
            val ep = e.episode
            when {
                ep != null && at > 0 -> "Weiter mit S${ep.season} E${ep.number} ab ${fmtTime(at)}"
                ep != null -> "Weiter mit S${ep.season} E${ep.number}"
                else -> null
            }
        }
        val res = if (series) VideoRes.best(null, null, item.name)
        else VideoRes.best(app.measuredRes("m:$sourceId:${item.id}"), details?.video, item.name)
        VodHeroBig(item = item, series = series, resumeLine = resumeLine, details = details, seasons = seasons, res = res?.badge)
    } else {
        VodHero(item = item, series = series, resumeMs = if (series) 0L else app.resumeOf("m:$sourceId:${item.id}"), category = category, details = details)
        Spacer(Modifier.height(12.dp))
    }
}

/** Kleiner Speicher für Inhaltsangaben der Vorschau (höchstens 300 Einträge, älteste fliegen raus). */
internal object HeroInfo {
    private val map = object : LinkedHashMap<String, VodDetails>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, VodDetails>?) = size > 300
    }
    @Synchronized fun get(k: String): VodDetails? = map[k]
    @Synchronized fun put(k: String, v: VodDetails) { map[k] = v }
    private val seasonCount = object : LinkedHashMap<String, Int>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Int>?) = size > 300
    }
    @Synchronized fun seasons(k: String): Int? = seasonCount[k]
    @Synchronized fun putSeasons(k: String, n: Int) { seasonCount[k] = n }
}

/** Szenenbild für das große Bild oben: feste Größe (schnell, passt in den Zwischenspeicher), weich eingeblendet. */
private fun backdropRequest(context: android.content.Context, url: String): coil.request.ImageRequest =
    coil.request.ImageRequest.Builder(context)
        .data(CoverUrls.small(url, 960, 540))
        .size(960, 540)
        .crossfade(250)
        .memoryCacheKey("b:$url")
        .build()

/** Bewertung wie „7,4“ */
private fun ratingDe(r: String?): String? =
    r?.replace(',', '.')?.toDoubleOrNull()?.takeIf { it > 0 }?.let { String.format(java.util.Locale.GERMANY, "%.1f", it) }

/**
 * Großes Bild oben in der Übersicht (Fernseher, Entwurf „Filme-Übersicht neu“ vom 30.11.): Szenenbild rechts,
 * links Titel, Bewertung, Jahr · Dauer bzw. Staffeln · Genre, Besetzung/Regie, „Weiter …“ und Inhaltsangabe.
 * Das Szenenbild kommt erst, wenn die Auswahl 0,6 s ruht (vorher das Cover aus dem Zwischenspeicher).
 */
@Composable
private fun VodHeroBig(item: VodItem, series: Boolean, resumeLine: String?, details: VodDetails?, seasons: Int?, res: String? = null) {
    val ctx = LocalContext.current
    val cfg = androidx.compose.ui.platform.LocalConfiguration.current
    val h = (cfg.screenHeightDp * 0.52f).coerceIn(240f, 330f)
    Box(Modifier.fillMaxWidth().height(h.dp).clipToBounds()) {
        Box(Modifier.align(Alignment.TopEnd).fillMaxWidth(0.64f).fillMaxHeight()) {
            val bd = details?.backdrop?.trim()?.takeIf { it.startsWith("http") }
            if (bd != null) {
                AsyncImage(model = backdropRequest(ctx, bd), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            } else if (item.poster != null || de.aze.iptv.data.Tmdb.enabled) {
                // noch kein Szenenbild: das Cover (liegt schon im Speicher) ruhig am rechten Rand
                AsyncImage(
                    model = posterRequest(ctx, item.poster, item.name, series), contentDescription = null,
                    contentScale = ContentScale.Crop, alpha = 0.5f,
                    modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight().aspectRatio(2f / 3f),
                )
            }
        }
        Box(
            Modifier.matchParentSize().background(
                Brush.horizontalGradient(0f to Palette.Ground, 0.34f to Palette.Ground, 0.55f to Palette.Ground.copy(alpha = 0.75f), 1f to Palette.Ground.copy(alpha = 0.15f)),
            ),
        )
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(0.6f to Color.Transparent, 1f to Palette.Ground)))
        Column(
            Modifier.fillMaxWidth(0.6f).padding(start = 28.dp, top = 18.dp, end = 8.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Text(
                item.name, color = Palette.Text, fontSize = 28.sp, lineHeight = 31.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                ratingDe(details?.rating ?: item.rating)?.let { r ->
                    Row(
                        Modifier.height(22.dp).background(Palette.Text, RoundedCornerShape(5.dp)).padding(horizontal = 7.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        LineIconView(LineIcon.STAR, Palette.Ground, size = 13.dp, weight = 2.2f)
                        Text(r, color = Palette.Ground, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
                res?.let { ResBadge(it, height = 22.dp) }
                remember(item.name) { de.aze.iptv.data.CinemaTag.of(item.name) }?.let { CinemaBadge(it.short, height = 22.dp) }
                val meta = listOfNotNull(
                    (details?.year ?: item.year)?.trim()?.takeIf { it.isNotEmpty() }?.take(4),
                    if (series) seasons?.takeIf { it > 0 }?.let { if (it == 1) "1 Staffel" else "$it Staffeln" }
                    else details?.duration?.trim()?.takeIf { it.isNotEmpty() },
                    details?.genre?.trim()?.takeIf { it.isNotEmpty() },
                ).joinToString("  •  ")
                if (meta.isNotEmpty()) Text(meta, color = Palette.TextSoft, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            val cast = details?.cast?.trim()?.takeIf { it.isNotEmpty() }
            val director = details?.director?.trim()?.takeIf { it.isNotEmpty() && !series }
            if (cast != null || director != null) Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                cast?.let { HeroFact("Besetzung", it) }
                director?.let { HeroFact("Regie", it) }
            }
            resumeLine?.let {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    LineIconView(LineIcon.PLAY, Palette.Accent, size = 14.dp, weight = 2.2f)
                    Text(it, color = Palette.Accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
            }
            val plot = details?.plot?.trim()?.takeIf { it.isNotEmpty() }
            Text(
                plot ?: "OK = Details · ◀ = Kategorien",
                color = if (plot != null) Palette.Text.copy(alpha = 0.9f) else Palette.TextMuted,
                fontSize = 14.sp, lineHeight = 20.sp, maxLines = if (h >= 310f) 4 else 3, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun HeroFact(label: String, value: String) {
    Row {
        Text(label, color = Palette.TextMuted, fontSize = 13.sp, modifier = Modifier.width(84.dp))
        Text(value, color = Palette.TextSoft, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun VodHero(item: VodItem, series: Boolean, resumeMs: Long, category: String, details: VodDetails? = null) {
    val st = Palette.style
    val shape = RoundedCornerShape(Palette.barRadius)
    val ctx = LocalContext.current
    Box(
        Modifier
            .fillMaxWidth()
            // 150 dp war zu knapp: der Hinweis „OK = Details“ wurde unten abgeschnitten (Foto aus dem Fernseher-Test)
            .height(186.dp)
            .clip(shape)
            .background(Palette.Panel),
    ) {
        // Poster rechts als ruhiges Hintergrundbild, nach links ausgeblendet
        if (item.poster != null || de.aze.iptv.data.Tmdb.enabled) {
            AsyncImage(
                model = posterRequest(ctx, item.poster, item.name, series),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                alpha = if (st == de.aze.iptv.ui.AppStyle.KINO) 0.55f else 0.40f,
                modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight().fillMaxWidth(0.45f),
            )
        }
        Box(
            Modifier.matchParentSize().background(
                Brush.horizontalGradient(
                    0f to Palette.Panel, 0.5f to Palette.Panel.copy(alpha = 0.92f), 1f to Palette.Panel.copy(alpha = 0.15f),
                ),
            ),
        )
        Column(
            Modifier.align(Alignment.TopStart).fillMaxWidth(0.72f).padding(start = 22.dp, end = 22.dp, top = 10.dp, bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                (if (resumeMs > 0) tr("Weiterschauen").uppercase(I18n.locale) else category.uppercase()),
                color = Palette.Highlight, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.5.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(
                item.name, color = Palette.Text, fontSize = 24.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            val meta = listOfNotNull(
                (details?.year ?: item.year)?.takeIf { it.isNotBlank() },
                details?.genre?.takeIf { it.isNotBlank() } ?: if (series) "Serie" else "Film",
                details?.duration?.takeIf { it.isNotBlank() && !series },
                item.rating?.toDoubleOrNull()?.takeIf { it > 0 }?.let { "★ " + "%.1f".format(it) },
            ).joinToString(" · ")
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                if (resumeMs > 0) {
                    GlyphText(
                        "▶ Weiter ab ${fmtTime(resumeMs)}",
                        color = Palette.OnAccent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.background(Palette.Accent, RoundedCornerShape(Palette.radius)).padding(horizontal = 10.dp, vertical = 3.dp),
                    )
                }
                GlyphText(meta, color = Palette.TextMuted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            // kurze Inhaltsangabe – worum es geht (kommt vom Anbieter, sobald die Auswahl kurz ruht)
            val plot = details?.plot?.trim()?.takeIf { it.isNotEmpty() }
            Text(
                plot ?: Device.hint("OK = Details", "Tippen = Details"),
                color = if (plot != null) Palette.TextSoft else Palette.TextMuted,
                fontSize = 13.sp, lineHeight = 18.sp, maxLines = 4, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun PosterCard(
    item: VodItem, number: Int, resumed: Boolean, series: Boolean = false, onFocus: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null, modifier: Modifier = Modifier, tvBar: Boolean = false, onClick: () -> Unit,
) {
    if (tvBar) {
        // Fernseher (Entwurf „Filme-Übersicht neu“): Cover mit gelber Bewertung unten links, darunter der Titel in einer
        // Leiste; markiert = türkiser Rahmen, Leiste türkis, etwas größer
        Focusable(modifier = modifier, onClick = onClick, onLongClick = onLongClick, onFocus = onFocus, qaName = "V $number") { focused ->
            val shape = RoundedCornerShape(12.dp)
            val ps by androidx.compose.animation.core.animateFloatAsState(if (focused) 1.06f else 1f, androidx.compose.animation.core.tween(140), label = "ps")
            // Startauswahl-Look (Aziz 07.12.): markiert = heller Rahmen und farbiger Schatten (Filme blau, Serien violett)
            val tint = if (series) Tints.Series else Tints.Film
            Column(
                Modifier
                    .fillMaxWidth()
                    .graphicsLayer {
                        scaleX = ps; scaleY = ps
                        if (focused) { shadowElevation = 22f; this.shape = shape; ambientShadowColor = tint; spotShadowColor = tint }
                    }
                    .clip(shape)
                    .background(Palette.Raised)
                    // feiner Rand auch unmarkiert: dunkle Cover heben sich vom Hintergrund ab (22.12.)
                    .then(if (focused) Modifier.border(2.5.dp, Color.White.copy(alpha = 0.95f), shape) else Modifier.border(1.dp, Color.White.copy(alpha = 0.08f), shape)),
            ) {
                Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f), contentAlignment = Alignment.Center) {
                    CoverImage(item.poster, item.name, series, Modifier.fillMaxSize())
                    ratingDe(item.rating)?.let { r ->
                        // Aziz 22.12.: oben rechts auf dunklem Schild – unten links verdeckte es den Titel auf dem Cover
                        GlyphText(
                            "★ $r", color = Palette.Rating, fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.align(Alignment.TopEnd).padding(6.dp)
                                .background(Palette.Ground.copy(alpha = 0.82f), RoundedCornerShape(7.dp))
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                    if (resumed) Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(4.dp).background(Palette.Accent))
                    // Kino-Schild (Aziz 12.12.): abgefilmt (CAM/TS/TC) oder Kino-Ton – laut Titel
                    remember(item.name) { de.aze.iptv.data.CinemaTag.of(item.name) }?.let { k ->
                        Text(
                            k.short.removePrefix("Kino · "), color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                            modifier = Modifier.align(Alignment.TopStart).padding(6.dp)
                                .background(Palette.Error.copy(alpha = 0.92f), RoundedCornerShape(4.dp))
                                .padding(horizontal = 5.dp, vertical = 1.dp),
                        )
                    }
                }
                Box(
                    Modifier.fillMaxWidth().height(28.dp)
                        .then(
                            if (focused) Modifier.background(Brush.linearGradient(listOf(tint.copy(alpha = 0.75f), tint.copy(alpha = 0.35f))))
                            else Modifier.background(Palette.Panel),
                        )
                        .padding(horizontal = 8.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Text(
                        item.name, color = if (focused) Palette.OnFocus else Palette.TextSoft,
                        fontSize = 12.sp, fontWeight = if (focused) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        return
    }
    Focusable(modifier = modifier, onClick = onClick, onLongClick = onLongClick, onFocus = onFocus, qaName = "V $number") { focused ->
        // Stil: Aze = Rahmen, Kino = wächst + weißer Rahmen, Glas = wächst + Schatten (nur Zeichnen)
        val st = Palette.style
        val pShape = RoundedCornerShape(st.posterRadius.dp)
        val ps by androidx.compose.animation.core.animateFloatAsState(if (focused) st.posterScale else 1f, androidx.compose.animation.core.tween(140), label = "ps")
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(2f / 3f)
                    .graphicsLayer {
                        scaleX = ps; scaleY = ps
                        if (focused && (st == de.aze.iptv.ui.AppStyle.GLAS || st == de.aze.iptv.ui.AppStyle.KLAR)) { shadowElevation = 16f; shape = pShape }
                    }
                    .clip(pShape)
                    .background(Palette.Raised)
                    .then(
                        if (!focused) Modifier
                        else when (st) {
                            de.aze.iptv.ui.AppStyle.AZE -> Modifier.border(3.dp, Palette.Accent, pShape)
                            de.aze.iptv.ui.AppStyle.KINO -> Modifier.border(2.dp, Color.White, pShape)
                            de.aze.iptv.ui.AppStyle.GLAS -> Modifier.border(1.dp, Color.White.copy(alpha = 0.5f), pShape)
                            de.aze.iptv.ui.AppStyle.KLAR -> Modifier.border(3.dp, Color.White, pShape)
                        },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                CoverImage(item.poster, item.name, series, Modifier.fillMaxSize())
                // Laufende Nummer oben links
                Text(
                    "$number",
                    color = Palette.Text, fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.align(Alignment.TopStart).padding(5.dp)
                        .background(Palette.Ground.copy(alpha = 0.8f), RoundedCornerShape(4.dp))
                        .padding(horizontal = 5.dp, vertical = 1.dp),
                )
                item.rating?.toDoubleOrNull()?.takeIf { it > 0 }?.let { r ->
                    GlyphText(
                        "★ ${"%.1f".format(r)}",
                        color = Palette.Text, fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.align(Alignment.TopEnd).padding(5.dp)
                            .background(Palette.Ground.copy(alpha = 0.8f), RoundedCornerShape(4.dp))
                            .padding(horizontal = 5.dp, vertical = 1.dp),
                    )
                }
                if (resumed) {
                    Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(3.dp).background(Palette.Accent))
                }
            }
            Text(
                item.name,
                color = if (focused) Palette.Accent else Palette.Text,
                fontSize = 12.sp, fontWeight = if (focused) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@kotlin.OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun DetailView(
    app: AppController,
    api: VodProvider,
    item: VodItem,
    series: Boolean,
    sourceId: String,
    fromHistory: Boolean = false,
    onPlay: (Playing) -> Unit,
    onBack: () -> Unit,
    onTrailer: (List<String>) -> Unit = {},
    onOpenSimilar: (List<VodItem>, Int) -> Unit = { _, _ -> },
    spot: DetailSpot? = null,
    onSpotUsed: () -> Unit = {},
) {
    BackHandler(onBack = onBack)
    // Rückkehr aus Trailer, Folge oder ähnlichem Film: Markierung wieder dorthin (nur kurz nach dem Aufbau)
    val spotNow = remember(item.id) { spot }
    val spotFocus = remember(item.id) { FocusRequester() }
    LaunchedEffect(item.id) {
        if (spotNow == null) return@LaunchedEffect
        onSpotUsed()
        if (Device.isTouch) return@LaunchedEffect
        // kommt das Ziel erst nach dem Laden dazu (Folgen, ähnliche Filme), höchstens 5 s darauf warten
        val until = android.os.SystemClock.elapsedRealtime() + 5_000
        delay(250)
        while (android.os.SystemClock.elapsedRealtime() < until) {
            withFrameNanos { }
            if (runCatching { spotFocus.requestFocus() }.isSuccess) { qaLog("DETAIL_STELLE_WIEDER"); break }
            delay(120)
        }
    }
    var info by remember(item.id) { mutableStateOf<VodDetails?>(if (series) null else HeroInfo.get("m:$sourceId:${item.id}")) }
    var sd by remember(item.id) { mutableStateOf<SeriesDetails?>(null) }
    var season by remember(item.id) { mutableIntStateOf(-1) }
    // nach ▼ auf der letzten Folge: Markierung auf die erste Folge der nächsten Staffel
    var toFirstEpisode by remember(item.id) { mutableStateOf(false) }
    val firstEpisode = remember { FocusRequester() }
    var failed by remember(item.id) { mutableStateOf(false) }
    // IMDb-Bewertung (nur mit eigenem OMDb-Schlüssel in den Einstellungen)
    var imdb by remember(item.id) { mutableStateOf<de.aze.iptv.data.Omdb.Rating?>(null) }
    val playButton = remember { FocusRequester() }
    /** „Zurück“ oben links – Markierung dorthin, wenn es nichts zum Abspielen gibt */
    val backButton = remember { FocusRequester() }
    var attempt by remember(item.id) { mutableIntStateOf(0) }
    val ref = remember(item.id, sourceId, series) { de.aze.iptv.data.VodRef.of(sourceId, series, item) }
    // Markierung verloren: zurück auf „Abspielen“ (sonst „Zurück“)
    val rescueTick = FocusRescue.tick
    LaunchedEffect(rescueTick) {
        if (rescueTick == 0) return@LaunchedEffect
        if (runCatching { playButton.requestFocus() }.isFailure) runCatching { backButton.requestFocus() }
    }
    // Trailer: deutsche von TMDB zuerst, dann der des Anbieters, dann weitere (Aziz 26.11.: Anbieter-Trailer
    // „in deinem Land nicht verfügbar“). Der Knopf erscheint sofort, wenn der Anbieter einen hat.
    var trailers by remember(item.id) { mutableStateOf<List<String>>(emptyList()) }
    LaunchedEffect(item.id, info) {
        val i = info ?: return@LaunchedEffect
        val own = listOfNotNull(i.trailer)
        if (trailers.isEmpty()) trailers = own
        val more = runCatching { de.aze.iptv.data.Tmdb.trailers(i.tmdbId, i.originalName ?: item.name, series) }.getOrDefault(emptyList())
        if (more.isNotEmpty()) {
            // erst die deutschen (TMDB ordnet sie nach vorn), dann Anbieter, dann der Rest
            trailers = (more.take(2) + own + more.drop(2)).distinct()
            qaLog("TRAILER_KANDIDATEN ${trailers.size}")
        }
    }
    // Trailer vorladen, sobald die Markierung auf „Trailer“ stehen bleibt – beim Drücken läuft er dann schneller an.
    // (25.–27.12. lud er bei JEDEM geöffneten Film: im Hintergrund lief dann YouTube mit und die Bedienung wurde zäh.)
    val trailerContext = LocalContext.current
    var onTrailerButton by remember(item.id) { mutableStateOf(false) }
    LaunchedEffect(Unit) { Steer.place = if (series) "Serien-Details" else "Film-Details" }
    LaunchedEffect(trailers, onTrailerButton) {
        if (trailers.isEmpty() || app.trailerExternal || !onTrailerButton) return@LaunchedEffect
        delay(1_000)
        YtPool.prepare(trailerContext, trailers)
    }
    // Ähnliche Titel (Aziz 13.12.): TMDB nach Empfehlungen und denselben Hauptthemen (Genre + Schlagwörter),
    // nur was der Anbieter hat, ohne ausgeblendete Kategorien; Rest aus derselben Kategorie (beste Bewertung)
    var similar by remember(item.id) { mutableStateOf<List<VodItem>?>(null) }
    LaunchedEffect(item.id, info) {
        if (series) return@LaunchedEffect // vorerst nur Filme (Aziz 13.12.)
        delay(350) // beim schnellen Durchblättern nicht für jeden Titel suchen
        val adultOn = app.adultFilter
        val lib = runCatching { api.all(series) }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrDefault(emptyList())
        val i = info
        val cands = withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching { de.aze.iptv.data.Tmdb.similarTitles(i?.tmdbId, i?.originalName ?: item.name, i?.year ?: item.year, series, adult = !adultOn) }.getOrDefault(emptyList())
        }
        // 27.12.: Verzeichnis nur einmal je Bibliothek, mit niedriger Priorität und abbrechbar (vorher bei jedem Film zweimal)
        if (!de.aze.iptv.data.Similar.has(lib)) Steer.quiet()
        val r = withContext(Steer.low) {
            val job = coroutineContext
            val index = de.aze.iptv.data.Similar.index(lib) { job.ensureActive() }
            val same = item.cat?.let { c -> lib.filter { it.cat == c } }.orEmpty()
            de.aze.iptv.data.Similar.pick(item, cands, index, same) { v ->
                (v.cat == null || !app.isVodHidden(sourceId, series, v.cat)) && !(adultOn && de.aze.iptv.data.AdultFilter.isAdult(v.name))
            }
        }
        similar = r
        qaLog("AEHNLICH ${item.name}: ${r.size} (TMDB ${cands.size})")
    }
    val watched = app.isWatched(sourceId, series, item.id)
    val dScope = rememberCoroutineScope()
    /** Markierung zurück auf den ersten Knopf, wenn der markierte verschwindet (Fernbedienung) */
    fun refocus() {
        dScope.launch {
            repeat(3) { withFrameNanos { } }
            repeat(6) { if (runCatching { playButton.requestFocus() }.isSuccess) return@launch; withFrameNanos { } }
            runCatching { backButton.requestFocus() }
        }
    }

    /** Folge abspielen – mit Eintrag für Weiterschauen und der nächsten Folge (Staffel für Staffel) */
    fun episodePlaying(e: Episode, start: Long, all: SeriesDetails?): Playing {
        val flat = all?.seasons?.values?.flatten().orEmpty()
        val at = flat.indexOfFirst { it.id == e.id }
        val nxt = if (at >= 0) flat.getOrNull(at + 1) else null
        val key = "e:$sourceId:${e.id}"
        return Playing(
            de.aze.iptv.data.Downloader.localUri(key) ?: api.episodeUrl(e), "${item.name} – S${e.season} E${e.number}", key, start,
            cont = de.aze.iptv.data.ContinueEntry(ref, key, de.aze.iptv.data.EpisodeRef.of(e)),
            next = nxt?.let { n -> { episodePlaying(n, app.resumeOf("e:$sourceId:${n.id}"), all) } },
            nextLabel = nxt?.let { n -> "S${n.season} E${n.number}" + n.title.takeIf { t -> t.isNotBlank() }?.let { t -> " · $t" }.orEmpty() },
        )
    }
    fun moviePlaying(start: Long): Playing {
        val key = "m:$sourceId:${item.id}"
        return Playing(de.aze.iptv.data.Downloader.localUri(key) ?: api.movieUrl(item), item.name, key, start, cont = de.aze.iptv.data.ContinueEntry(ref, key))
    }
    /** Trailer, Vormerken, aus Weiterschauen entfernen – bei Filmen und Serien gleich */
    val extraButtons: @Composable (inContinue: Boolean) -> Unit = { inContinue ->
        if (trailers.isNotEmpty()) {
            TvButton("Trailer", icon = LineIcon.TRAILER, modifier = (if (spotNow?.trailer == true) Modifier.focusRequester(spotFocus) else Modifier).onFocusChanged { onTrailerButton = it.hasFocus && !Device.isTouch }, onClick = { qaLog("TRAILER ${trailers.first()} (${trailers.size})"); onTrailer(trailers) })
        }
        if (watched) TvButton("✓ Vorgemerkt", selected = true, onClick = { app.toggleWatch(ref) })
        else TvButton("Vormerken", icon = LineIcon.BOOKMARK, onClick = { app.toggleWatch(ref) })
        if (inContinue) TvButton("Aus Weiterschauen entfernen", icon = LineIcon.CLOSE, onClick = {
            app.removeContinue(sourceId, series, item.id)
            // der Knopf verschwindet – Fokus auf „Abspielen“ bzw. die erste Staffel (erst nach dem Neuaufbau)
            refocus()
        })
        // aus dem Verlauf geöffnet: dort wieder herausnehmen (Fernbedienung geht auch mit ☰ auf dem Cover)
        if (fromHistory && app.inHistory(sourceId, series, item.id)) TvButton("Aus Verlauf entfernen", icon = LineIcon.CLOSE, onClick = {
            app.removeHistory(sourceId, series, item.id)
            refocus()
        })
    }

    LaunchedEffect(item.id, attempt) {
        failed = false
        runCatching {
            if (series) {
                val s = api.seriesDetails(item.id)
                sd = s
                info = s.info
                season = spotNow?.season?.takeIf { it in s.seasons } ?: s.seasons.keys.firstOrNull() ?: -1
            } else {
                info = api.movieDetails(item.id)
            }
        }.onFailure {
            // ohne Internet: geladene Folgen dieser Serie trotzdem zeigen (laufen vom Gerät)
            val off = if (series) offlineSeries(sourceId, item.id) else null
            if (off != null) {
                sd = off; info = off.info; season = off.seasons.keys.first()
                qaLog("VOD_OHNE_NETZ ${item.name} ${off.seasons.values.sumOf { it.size }} Folgen")
            } else failed = true
        }
        withFrameNanos { }
        // (Rückkehr an eine gemerkte Stelle: die Markierung setzt der Block oben)
        if (spotNow == null || Device.isTouch) runCatching { playButton.requestFocus() }.onFailure { runCatching { backButton.requestFocus() } }
        else {
            delay(900)
            if (!FocusRescue.anyFocused) runCatching { playButton.requestFocus() }.onFailure { runCatching { backButton.requestFocus() } }
        }
    }
    val i = info
    // Handy: wenig Höhe (quer) oder schmal (hoch) → kleineres Poster, alles scrollbar.
    // Grenze 500 dp: Fernseher mit Statusleiste (960×516) bekommen die große Ansicht (Emulator-Bild 30.11.)
    val cfg = androidx.compose.ui.platform.LocalConfiguration.current
    val compact = cfg.screenHeightDp < 500 || cfg.screenWidthDp < 600
    val narrow = cfg.screenWidthDp < 600
    val omdb = app.omdbKey
    LaunchedEffect(item.id, omdb, i) {
        if (omdb.isBlank() || i == null) return@LaunchedEffect
        imdb = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching { de.aze.iptv.data.Omdb.rating(omdb, item.name, i.originalName, i.year ?: item.year) }.getOrNull()
        }
    }

    // Neu gestaltet nach dem Entwurf vom 30.11. (Aziz: „Passt es wie du es gemacht hast“): großes Cover links,
    // Szenenbild oben rechts abgedunkelt (ohne Unschärfe – bleibt schnell), „Zurück“ oben links, Knöpfe mit Symbolen
    // gleich unter dem Titel, Regie/Besetzung, bei Serien Staffeln und Folgen mit Stand (gesehen, auf dem Gerät, ab …).
    Box(Modifier.fillMaxSize().background(Palette.Ground)) {
        i?.backdrop?.let {
            AsyncImage(
                model = CoverUrls.small(it, 1280, 720), contentDescription = null, contentScale = ContentScale.Crop,
                modifier = Modifier.align(Alignment.TopEnd).fillMaxWidth(if (narrow) 1f else 0.68f).fillMaxHeight(if (series) 0.68f else 0.75f),
            )
        }
        // kein Szenenbild (Aziz 22.12.): statt Schwarz die Farben des Covers
        val glow = i?.backdrop == null && (i != null || failed)
        if (glow) CoverGlow(item.poster, item.name, series, Modifier.fillMaxSize().graphicsLayer { alpha = 0.62f })
        Box(
            Modifier.fillMaxSize().background(
                if (glow) Brush.horizontalGradient(0f to Palette.Ground.copy(alpha = 0.62f), 0.55f to Palette.Ground.copy(alpha = 0.55f), 1f to Palette.Ground.copy(alpha = 0.25f))
                else Brush.horizontalGradient(0f to Palette.Ground, 0.3f to Palette.Ground, 0.5f to Palette.Ground.copy(alpha = 0.86f), 1f to Palette.Ground.copy(alpha = 0.5f)),
            ),
        )
        Box(
            Modifier.fillMaxSize().background(
                if (glow) Brush.verticalGradient(0f to Color.Transparent, 0.4f to Color.Transparent, 1f to Palette.Ground.copy(alpha = 0.92f))
                else Brush.verticalGradient(0f to Color.Transparent, (if (series) 0.3f else 0.42f) to Color.Transparent, (if (series) 0.62f else 0.74f) to Palette.Ground),
            ),
        )
        Column(Modifier.fillMaxSize()) {
            // oben: Zurück und wo man ist („Filme · Drama“)
            Row(
                Modifier.padding(start = if (compact) 10.dp else 18.dp, top = if (compact) 6.dp else 12.dp, end = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // Tablet/Handy: zum Antippen. Fernseher: nur Anzeige (Zurück-Taste) – nicht anwählbar, sonst landeten ▲ und ◀
                // dort statt beim vorigen Film bzw. in der Übersicht (Aziz 26.11.)
                if (Device.isTouch) TvButton("Zurück", icon = LineIcon.LEFT, modifier = Modifier.focusRequester(backButton), onClick = onBack)
                else Row(
                    Modifier.height(32.dp).background(Palette.Raised.copy(alpha = 0.7f), RoundedCornerShape(50)).border(1.dp, Palette.Line, RoundedCornerShape(50))
                        .padding(start = 6.dp, end = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    LineIconView(LineIcon.LEFT, Palette.TextSoft, size = 18.dp, weight = 1.9f)
                    Text("Zurück", color = Palette.TextSoft, fontSize = 13.sp)
                }
                val genre = i?.genre?.split(',', '/', '|')?.firstOrNull()?.trim()?.takeIf { it.isNotEmpty() }
                Text(
                    listOfNotNull(if (series) "Serien" else "Filme", genre).joinToString(" · "),
                    color = Palette.TextMuted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            Row(
                Modifier.fillMaxSize().padding(
                    start = if (compact) 14.dp else 28.dp, end = if (compact) 14.dp else 28.dp,
                    top = if (compact) 8.dp else 12.dp, bottom = if (compact) 10.dp else 14.dp,
                ),
                horizontalArrangement = Arrangement.spacedBy(if (compact) 14.dp else 28.dp),
            ) {
                if (!narrow) {
                    val posterW = when {
                        compact -> 110.dp
                        series -> 180.dp
                        else -> 220.dp
                    }
                    Column(Modifier.width(posterW), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        Box(
                            Modifier.fillMaxWidth().aspectRatio(2f / 3f)
                                .graphicsLayer { shadowElevation = 20.dp.toPx(); shape = RoundedCornerShape(16.dp); clip = true }
                                .background(Palette.Raised).border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(16.dp)),
                        ) {
                            // das kleine Cover aus der Übersicht steht sofort da, das große legt sich darüber
                            CoverImage(item.poster, item.name, series, Modifier.fillMaxSize())
                            if (item.poster != null) AsyncImage(model = CoverUrls.small(item.poster, 400, 600), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                        }
                        // Serie: Besetzung unter dem Cover – rechts braucht die Folgenliste den Platz
                        if (series && !compact) i?.cast?.takeIf { it.isNotBlank() }?.let { c ->
                            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text("Besetzung", color = Palette.TextMuted, fontSize = 12.sp)
                                Text(c, color = Palette.TextSoft, fontSize = 13.sp, maxLines = 4, overflow = TextOverflow.Ellipsis, lineHeight = 17.sp)
                            }
                        }
                    }
                }
                // Film (und Serie auf niedrigen Bildschirmen): ganze Spalte scrollbar. Serie sonst: Folgenliste scrollt selbst.
                val colMod = if (!series || compact) Modifier.weight(1f).verticalScroll(rememberScrollState()) else Modifier.weight(1f)
                Column(colMod, verticalArrangement = Arrangement.spacedBy(if (compact) 7.dp else 10.dp)) {
                    // Handy hochkant: Cover neben dem Titel (vorher fehlte es dort ganz)
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (narrow) Box(
                            Modifier.width(96.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(14.dp))
                                .background(Palette.Raised).border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(14.dp)),
                        ) { CoverImage(item.poster, item.name, series, Modifier.fillMaxSize()) }
                        Text(
                            item.name, color = Palette.Text, fontSize = if (narrow) 22.sp else if (compact) 20.sp else if (series) 30.sp else 34.sp,
                            fontWeight = FontWeight.SemiBold, maxLines = if (narrow) 4 else 2, overflow = TextOverflow.Ellipsis,
                            lineHeight = if (narrow) 27.sp else if (compact) 24.sp else if (series) 34.sp else 38.sp,
                        )
                    }
                    // Bewertungen (IMDb falls Schlüssel, die des Anbieters – meist TMDB) und Eckdaten in einer Zeile
                    val meta = listOfNotNull(i?.year ?: item.year, i?.duration?.let { shortDuration(it) }, i?.genre).filter { it.isNotBlank() }.joinToString("  ·  ")
                    // Auflösung (Aziz 08.12.): Film – gemessen beim letzten Abspielen, sonst Anbieter, sonst Titel;
                    // Serie – die erste Folge, zu der es eine Angabe gibt
                    val res = if (!series) VideoRes.best(app.measuredRes("m:$sourceId:${item.id}"), i?.video, item.name)
                    else sd?.seasons?.values?.asSequence()?.flatten()
                        ?.mapNotNull { e -> VideoRes.best(app.measuredRes("e:$sourceId:${e.id}"), e.video, null) }?.firstOrNull()
                        ?: VideoRes.best(null, null, item.name)
                    androidx.compose.foundation.layout.FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        imdb?.let { r ->
                            Box(Modifier.height(26.dp).background(Palette.Rating, RoundedCornerShape(6.dp)).padding(horizontal = 9.dp), contentAlignment = Alignment.Center) {
                                Text(
                                    "IMDb ${r.imdb}/10" + (r.votes?.let { "  ($it Stimmen)" } ?: ""),
                                    color = Palette.OnRating, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                        (i?.rating ?: item.rating)?.toDoubleOrNull()?.takeIf { it > 0 }?.let { r ->
                            // Gold = Bewertung (steht IMDb schon golden daneben, bleibt diese ruhig)
                            val gold = imdb == null
                            Box(Modifier.height(26.dp).background(if (gold) Palette.Rating else Palette.Raised, RoundedCornerShape(8.dp)).padding(horizontal = 9.dp), contentAlignment = Alignment.Center) {
                                GlyphText("★ ${String.format(java.util.Locale.GERMANY, "%.1f", r)}", color = if (gold) Palette.OnRating else Palette.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                        res?.let { ResBadge(it.badge, qa = "DETAIL_RES ${it.badge}") }
                        remember(item.name) { de.aze.iptv.data.CinemaTag.of(item.name) }?.let { CinemaBadge(it.short, qa = "DETAIL_KINO ${it.short}") }
                        if (meta.isNotEmpty()) Box(Modifier.height(26.dp), contentAlignment = Alignment.CenterStart) {
                            Text(meta, color = Palette.TextSoft, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    if (!series) {
                        val key = "m:$sourceId:${item.id}"
                        val resume = app.resumeOf(key)
                        androidx.compose.foundation.layout.FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(top = 8.dp),
                        ) {
                            if (resume > 0) {
                                TvButton("Weiterschauen ab ${fmtTime(resume)}", icon = LineIcon.PLAY, primary = true, modifier = Modifier.focusRequester(playButton), onClick = {
                                    onPlay(moviePlaying(resume))
                                })
                                TvButton("Von vorn", onClick = { onPlay(moviePlaying(0)) })
                            } else {
                                TvButton("Abspielen", icon = LineIcon.PLAY, primary = true, modifier = Modifier.focusRequester(playButton), onClick = {
                                    onPlay(moviePlaying(0))
                                })
                            }
                            extraButtons(resume > 0)
                            DownloadButtons(key, ref, null, onGone = { refocus() })
                        }
                    }
                    // Serie lädt nicht: „Nochmal versuchen“ (Zurück steht oben links)
                    if (failed && series) TvButton("Nochmal versuchen", modifier = Modifier.focusRequester(playButton), onClick = { attempt++ })
                    when {
                        failed && !series && de.aze.iptv.data.Downloader.localUri("m:$sourceId:${item.id}") != null ->
                            Text("Ohne Internet – der Film läuft vom Gerät.", color = Palette.TextSoft, fontSize = 14.sp)
                        failed -> Text("Details konnten nicht geladen werden.", color = Palette.Error, fontSize = 14.sp)
                        i == null -> LoadingHint("Details werden geladen …")
                    }
                    if (series) {
                        val s = sd
                        // zuletzt angefangene Folge dieser Serie (Weiterschauen-Reihe)
                        val ce = app.continueFor(sourceId, true).firstOrNull { it.ref.id == item.id }
                        val ceEp = ce?.episode
                        if (i != null) {
                            androidx.compose.foundation.layout.FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.padding(top = 4.dp),
                            ) {
                                if (ceEp != null && ce != null) {
                                    TvButton(
                                        "Weiterschauen S${ceEp.season} E${ceEp.number} ab ${fmtTime(app.resumeOf(ce.resumeKey))}",
                                        icon = LineIcon.PLAY,
                                        modifier = Modifier.focusRequester(playButton),
                                        onClick = { onPlay(episodePlaying(ceEp.toEpisode(), app.resumeOf(ce.resumeKey), s)) },
                                    )
                                }
                                extraButtons(ce != null)
                                if (s != null && season in s.seasons) SeasonDownloadButton(sourceId, ref, season, s.seasons[season].orEmpty())
                            }
                        }
                        i?.plot?.takeIf { it.isNotBlank() }?.let {
                            Text(it, color = Palette.Text.copy(alpha = 0.9f), fontSize = 14.sp, lineHeight = 20.sp, maxLines = if (compact) 3 else 2, overflow = TextOverflow.Ellipsis)
                        }
                        if (s != null && s.seasons.isNotEmpty()) {
                            // Aziz 03.12.: ▼ auf der letzten Folge einer Staffel → erste Folge der nächsten Staffel (statt
                            // nächste Serie); die Staffel-Leiste rückt sichtbar mit. Erst nach der letzten Staffel geht es
                            // wie bisher zur nächsten Serie.
                            val seasonKeys = s.seasons.keys.toList()
                            val nextSeason = seasonKeys.getOrNull(seasonKeys.indexOf(season) + 1)
                            val seasonRow = androidx.compose.foundation.lazy.rememberLazyListState()
                            LaunchedEffect(season) {
                                val i = seasonKeys.indexOf(season)
                                if (i >= 0 && seasonRow.layoutInfo.visibleItemsInfo.none { it.index == i && it.offset >= 0 && it.offset + it.size <= seasonRow.layoutInfo.viewportEndOffset }) {
                                    seasonRow.animateScrollToItem(i)
                                }
                            }
                            LaunchedEffect(season, toFirstEpisode) {
                                if (!toFirstEpisode) return@LaunchedEffect
                                repeat(12) {
                                    withFrameNanos { }
                                    if (runCatching { firstEpisode.requestFocus() }.isSuccess) { toFirstEpisode = false; return@LaunchedEffect }
                                }
                                toFirstEpisode = false
                            }
                            // letzte Folge: ▼ springt in die nächste Staffel; gehaltene Taste wechselt nicht
                            val episodeMod: (Int, Int) -> Modifier = { idx, size ->
                                (if (idx == 0) Modifier.focusRequester(firstEpisode) else Modifier).then(
                                    if (idx == size - 1 && nextSeason != null) Modifier.onPreviewKeyEvent { ev ->
                                        if (ev.type != KeyEventType.KeyDown || ev.key != Key.DirectionDown) return@onPreviewKeyEvent false
                                        if (ev.nativeKeyEvent.repeatCount == 0) {
                                            qaLog("STAFFEL_WEITER $nextSeason")
                                            season = nextSeason
                                            toFirstEpisode = true
                                        }
                                        true
                                    } else Modifier,
                                )
                            }
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                LazyRow(state = seasonRow, horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.weight(1f, fill = false)) {
                                    items(s.seasons.keys.toList()) { n ->
                                        TvButton(
                                            "Staffel $n",
                                            selected = n == season,
                                            modifier = if (n == s.seasons.keys.first() && ceEp == null) Modifier.focusRequester(playButton) else Modifier,
                                            onClick = { season = n },
                                        )
                                    }
                                }
                                if (!compact) Text(
                                    Device.hint("OK lang auf einer Folge: nur diese herunterladen", "Folge lange antippen: nur diese herunterladen"),
                                    color = Palette.TextMuted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (compact) Text(
                                Device.hint("OK lang auf einer Folge: nur diese herunterladen", "Folge lange antippen: nur diese herunterladen"),
                                color = Palette.TextMuted, fontSize = 12.sp,
                            )
                            val eps = s.seasons[season].orEmpty()
                            // Handy quer (wenig Höhe, Emulator-Test 30.11.): Folgen in der scrollenden Spalte, sonst blieb für sie kein Platz
                            if (compact) Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                                // lange Staffeln (100+ Folgen) stückweise aufbauen, sonst steht die Seite beim Öffnen kurz still
                                var shown by remember(season, eps) { mutableIntStateOf(maxOf(20, eps.indexOfFirst { it.id == spotNow?.episode } + 10)) }
                                LaunchedEffect(season, eps) { while (shown < eps.size) { withFrameNanos { }; withFrameNanos { }; shown += 8 } }
                                eps.take(shown).forEachIndexed { idx, e ->
                                    androidx.compose.runtime.key(e.id) {
                                        EpisodeRow(app, e, sourceId, ref, episodeMod(idx, eps.size).then(if (e.id == spotNow?.episode) Modifier.focusRequester(spotFocus) else Modifier)) { start -> onPlay(episodePlaying(e, start, s)) }
                                    }
                                }
                            } else {
                                // je Staffel eine eigene Liste (beginnt oben – sonst wäre die erste Folge nach dem Wechsel nicht da)
                                val epList = remember(season) {
                                    androidx.compose.foundation.lazy.LazyListState((eps.indexOfFirst { it.id == spotNow?.episode } - 1).coerceAtLeast(0))
                                }
                                LazyColumn(state = epList, verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                                    items(eps.size, key = { i -> "$i|${eps[i].id}" }) { i ->
                                        val e = eps[i]
                                        EpisodeRow(app, e, sourceId, ref, episodeMod(i, eps.size).then(if (e.id == spotNow?.episode) Modifier.focusRequester(spotFocus) else Modifier)) { start ->
                                            onPlay(episodePlaying(e, start, s))
                                        }
                                    }
                                }
                            }
                        } else if (s != null) {
                            EmptyHint(LineIcon.SERIES, "Keine Folgen gefunden", "Der Anbieter liefert für diese Serie gerade keine Folgen.", compact = true)
                        }
                    } else {
                        i?.plot?.takeIf { it.isNotBlank() }?.let {
                            Text(
                                it, color = Palette.Text.copy(alpha = 0.9f), fontSize = if (compact) 14.sp else 15.sp, lineHeight = if (compact) 20.sp else 23.sp,
                                maxLines = if (compact) 4 else 5, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp),
                            )
                        }
                        // Regie und Besetzung als kleine Tabelle
                        val rows = listOfNotNull(
                            i?.director?.takeIf { it.isNotBlank() }?.let { "Regie" to it },
                            i?.cast?.takeIf { it.isNotBlank() }?.let { "Besetzung" to it },
                            res?.let { "Auflösung" to it.line },
                        )
                        if (rows.isNotEmpty()) Column(Modifier.padding(top = 2.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            rows.forEach { (label, value) ->
                                Row {
                                    Text(label, color = Palette.TextMuted, fontSize = 13.sp, modifier = Modifier.width(92.dp))
                                    Text(value, color = Palette.TextSoft, fontSize = 14.sp, maxLines = if (label == "Besetzung") 2 else 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                        similar?.takeIf { it.isNotEmpty() }?.let { sim -> SimilarRow(sim, series, compact, spotNow?.similar, spotFocus) { idx -> onOpenSimilar(sim, idx) } }
                    }
                }
            }
        }
    }
}

/** „01:42:00“ → „1 h 42 min“ (in jeder Sprache gleich); alles andere bleibt, wie der Anbieter es schreibt */
internal fun shortDuration(d: String): String {
    val m = Regex("""(\d{1,2}):(\d{2}):\d{2}""").matchEntire(d.trim()) ?: return d
    val h = m.groupValues[1].toInt(); val min = m.groupValues[2].toInt()
    return when { h > 0 && min > 0 -> "$h h $min min"; h > 0 -> "$h h"; min > 0 -> "$min min"; else -> d }
}

/** „Ähnliche Filme“: kleine Cover in einer Reihe, OK öffnet die Details (Aziz 13.12.) */
@Composable
private fun SimilarRow(list: List<VodItem>, series: Boolean, compact: Boolean, back: String?, backFocus: FocusRequester, onOpen: (Int) -> Unit) {
    val w = if (compact) 72.dp else 96.dp
    Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(if (series) "Ähnliche Serien" else "Ähnliche Filme", color = Palette.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        val row = remember(list) { androidx.compose.foundation.lazy.LazyListState((list.indexOfFirst { it.id == back } - 1).coerceAtLeast(0)) }
        androidx.compose.foundation.lazy.LazyRow(state = row, horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 4.dp, horizontal = 2.dp)) {
            itemsIndexed(list, key = { i, v -> "$i|${v.id}" }) { idx, v ->
                Focusable(modifier = if (v.id == back) Modifier.focusRequester(backFocus) else Modifier, onClick = { qaLog("AEHNLICH_OEFFNET ${v.name}"); onOpen(idx) }, qaName = "AE ${v.name}") { focused ->
                    Column(Modifier.width(w), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Box(
                            Modifier.width(w).height(w * 1.5f)
                                .then(if (focused) Modifier.focusGlow(RoundedCornerShape(10.dp), Tints.Film).padding(2.dp) else Modifier)
                                .clip(RoundedCornerShape(10.dp)).background(Palette.Raised),
                        ) {
                            CoverImage(v.poster, v.name, series, Modifier.fillMaxSize(), small = true)
                        }
                        Text(v.name, color = if (focused) Palette.Text else Palette.TextSoft, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

/**
 * Trailer (YouTube) im Vollbild. Die YouTube-Anzeige liegt – wie bei den YouTube-Sendern – HINTER der Oberfläche
 * (eingebettet zeigen SHIELD & Co. nur Ton, kein Bild). Deshalb ist hier alles durchsichtig und die Details sind
 * währenddessen weg (Aziz 26.11.: „Trailer nur Ton, kein Bild“ – vorher lag ein schwarzes Feld darüber).
 */
@Composable
private fun TrailerView(app: AppController, ids: List<String>, onClose: () -> Unit, beforeApp: () -> Unit = {}) {
    val context = LocalContext.current
    BackHandler(onBack = onClose)
    // gesperrter/nicht startender Trailer → automatisch der nächste (deutsche zuerst)
    // (gesperrte sind vom Vorladen schon bekannt)
    var idx by remember(ids) { mutableIntStateOf(ids.indexOfFirst { !YtPool.isBlocked(it) }.coerceAtLeast(0)) }
    val id = ids[idx.coerceIn(0, ids.lastIndex)]
    // solange der Trailer läuft, holt die App im Hintergrund keine Film-Beschreibungen
    androidx.compose.runtime.DisposableEffect(Unit) { app.trailerPlaying = true; onDispose { app.trailerPlaying = false } }
    var skipped by remember(ids) { mutableStateOf<String?>(null) }
    var error by remember(id) { mutableStateOf<String?>(null) }
    var playing by remember(id) { mutableStateOf(false) }
    // 12 s ohne Bild: Hinweis auf die YouTube-App (Aziz 26.11.: Trailer schwarz, ohne Ton)
    var slow by remember(id) { mutableStateOf(false) }
    // Ladekreis (Aziz 19.12.): füllt sich, bis der Trailer läuft
    var load by remember(id) { mutableStateOf(0f) }
    val next: (String) -> Boolean = { why ->
        if (idx < ids.lastIndex) {
            qaLog("TRAILER_NAECHSTER $id → ${ids[idx + 1]} · $why")
            de.aze.iptv.data.HangLog.add("TRAILER_UEBERSPRUNGEN $id · $why")
            skipped = why
            idx++
            true
        } else false
    }
    // In der offiziellen YouTube-App öffnen – läuft dort auf jedem Gerät mit Bild und Ton; Zurück kommt hierher
    val openApp: () -> Boolean = {
        beforeApp()
        freeForOtherApp(context)
        val ok = de.aze.iptv.data.YouTube.openInApp(context, id)
        if (!ok) app.clearVodReturn()
        qaLog("TRAILER_YOUTUBE_APP $id ${if (ok) "geöffnet" else "fehlt"}")
        ok
    }
    LaunchedEffect(id) {
        // Aziz 22.12.: nicht mehr stur nach 12 s aufgeben – solange der Kreis weiterläuft, lädt der Trailer noch
        // (langsame Leitung/Stick). Erst 12 s ohne Fortschritt oder 40 s insgesamt zählen als „startet nicht“.
        val t0 = android.os.SystemClock.elapsedRealtime()
        var best = 0f
        var moved = t0
        while (!playing) {
            delay(500)
            val nowMs = android.os.SystemClock.elapsedRealtime()
            if (load > best + 0.005f) { best = load; moved = nowMs }
            if (nowMs - moved > 12_000 || nowMs - t0 > 40_000) break
        }
        if (!playing && !next("startet nicht")) {
            slow = true
            qaLog("TRAILER_STARTET_NICHT $id")
            de.aze.iptv.data.HangLog.add("TRAILER_STARTET_NICHT $id" + (error?.let { " · $it" } ?: ""))
        }
    }
    // Markierung hier halten: die Fernbedienung steuert nichts dahinter; Zurück schließt, OK = YouTube-App
    val focus = remember { FocusRequester() }
    LaunchedEffect(id) { withFrameNanos { }; runCatching { focus.requestFocus() } }
    Box(
        Modifier.fillMaxSize()
            .focusRequester(focus)
            .focusable()
            .onPreviewKeyEvent { e ->
                if (e.type == KeyEventType.KeyUp) when (e.key) {
                    Key.Back, Key.Escape -> onClose()
                    Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> if (openApp()) onClose() else { error = "YouTube-App ist nicht installiert" }
                    else -> {}
                }
                true
            },
    ) {
        YouTubeView(
            url = "youtube:video:$id",
            modifier = Modifier.fillMaxSize(),
            trailer = true,
            onLoad = { f -> if (f > load) load = f },
            onPlaying = {
                error = null
                slow = false
                skipped = null
                if (!playing) { playing = true; qaLog("TRAILER_LAEUFT $id") }
            },
            onError = {
                qaLog("TRAILER_FEHLER $it")
                if (!next(it)) {
                    error = it
                    de.aze.iptv.data.HangLog.add("TRAILER_FEHLER $id · $it")
                }
            },
        )
        // Hinweis kurz bzw. bis das Bild da ist; bei Fehler oder ohne Bild mit dem Weg in die YouTube-App
        var hint by remember(id) { mutableStateOf(true) }
        LaunchedEffect(id) { delay(5_000); hint = false }
        val ytHint = Device.hint("OK = in der YouTube-App öffnen", "„YouTube-App“ antippen")
        if (!playing && error == null && !slow) {
            LoadRing(
                load,
                if (skipped != null) "Anderer Trailer (${idx + 1} von ${ids.size}) …" else "Trailer lädt …",
                modifier = Modifier.align(Alignment.Center).qaPos("TRAILER LADEKREIS"),
            )
        }
        if (error != null || slow || (hint && playing)) {
            Text(
                when {
                    error != null -> (if (ids.size > 1) "Kein Trailer verfügbar – $error" else "$error") + " · $ytHint"
                    slow -> "Trailer startet hier nicht · $ytHint"
                    skipped != null && !playing -> "Trailer nicht verfügbar – versuche einen anderen (${idx + 1} von ${ids.size}) …"
                    playing -> "Trailer · Zurück schließt ihn · " + Device.hint("OK = YouTube-App", "YouTube-App möglich")
                    else -> "Trailer lädt … · Zurück schließt ihn"
                },
                color = if (error != null || slow) Palette.Error else Palette.TextSoft, fontSize = 14.sp,
                modifier = Modifier.align(Alignment.TopStart).padding(16.dp)
                    .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(8.dp)).padding(horizontal = 10.dp, vertical = 5.dp)
                    .qaPos("TRAILER HINWEIS"),
            )
        }
        if (Device.isTouch) {
            Row(Modifier.align(Alignment.TopEnd).padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TvButton("▶ YouTube-App", onClick = { if (openApp()) onClose() else { error = "YouTube-App ist nicht installiert" } })
                TvButton("✕ Schließen", onClick = onClose)
            }
        }
    }
}

/**
 * Wischen durch die Filme einer Kategorie (Handy/Tablet, Aziz 25.11.): nach oben = nächster Film mit Beschreibung,
 * nach unten = voriger, nach links oder rechts = zurück zur Kachel-Übersicht. Scrollt dabei etwas in der Ansicht (lange
 * Beschreibung, Folgenliste, Staffeln), ist das kein Wischen zum nächsten – erst wenn dort nichts mehr zu scrollen ist.
 */
@Composable
private fun SwipeDetail(
    enabled: Boolean,
    count: Int,
    index: Int,
    kind: String,
    onIndex: (Int) -> Unit,
    onBack: () -> Unit,
    content: @Composable (Int) -> Unit,
) {
    // hat während dieser Berührung etwas in der Ansicht gescrollt?
    val scrolled = remember { booleanArrayOf(false) }
    val conn = remember {
        object : androidx.compose.ui.input.nestedscroll.NestedScrollConnection {
            override fun onPostScroll(
                consumed: androidx.compose.ui.geometry.Offset,
                available: androidx.compose.ui.geometry.Offset,
                source: androidx.compose.ui.input.nestedscroll.NestedScrollSource,
            ): androidx.compose.ui.geometry.Offset {
                if (consumed.x != 0f || consumed.y != 0f) scrolled[0] = true
                return androidx.compose.ui.geometry.Offset.Zero
            }
        }
    }
    val minPx = with(androidx.compose.ui.platform.LocalDensity.current) { 70.dp.toPx() }
    val current = androidx.compose.runtime.rememberUpdatedState(index)
    val toIndex = androidx.compose.runtime.rememberUpdatedState(onIndex)
    val toBack = androidx.compose.runtime.rememberUpdatedState(onBack)
    // „der nächste Film“ / „die nächste Serie“
    val film = kind == "Film"
    val art = if (film) "der" else "die"
    val next = if (film) "nächster" else "nächste"
    var edge by remember { mutableStateOf<String?>(null) }
    var help by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) { delay(6_000); help = false }
    LaunchedEffect(edge) { if (edge != null) { delay(2_500); edge = null } }
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    // Kurzer Halt am Rand (Aziz 30.11.): kam die Markierung gerade erst mit derselben Taste hierher (z. B. ◀ bis „Staffel 1“),
    // tut ein weiterer Druck in diese Richtung 2 s lang nichts – erst danach geht es zur Übersicht bzw. zum nächsten Titel.
    val lastMove = remember { longArrayOf(-1L, 0L) } // Richtung (0 ▼, 1 ▲, 2 ◀), Zeitpunkt
    val holdMs = 2_000L
    Box(
        Modifier
            .fillMaxSize()
            .softAppear()
            .background(Palette.Ground)
            // Fernbedienung (Aziz 26.11.): ▼ nächster Film mit Beschreibung, ▲ voriger, ◀ zurück zur Kachel-Übersicht –
            // aber nur, wenn die Markierung in diese Richtung nicht mehr weiterkommt (Knöpfe in zwei Zeilen, Folgenliste,
            // Staffeln). Gehaltene Taste wechselt nicht (sonst rauscht man vom Ende der Folgenliste in die nächste Serie).
            .onKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onKeyEvent false
                val dir = when (e.key) {
                    Key.DirectionDown -> androidx.compose.ui.focus.FocusDirection.Down
                    Key.DirectionUp -> androidx.compose.ui.focus.FocusDirection.Up
                    Key.DirectionLeft -> androidx.compose.ui.focus.FocusDirection.Left
                    else -> return@onKeyEvent false
                }
                val code = when (dir) {
                    androidx.compose.ui.focus.FocusDirection.Down -> 0L
                    androidx.compose.ui.focus.FocusDirection.Up -> 1L
                    else -> 2L
                }
                val now = android.os.SystemClock.uptimeMillis()
                if (focusManager.moveFocus(dir)) { lastMove[0] = code; lastMove[1] = now; return@onKeyEvent true }
                if (e.nativeKeyEvent.repeatCount > 0) return@onKeyEvent true
                if (lastMove[0] == code && now - lastMove[1] < holdMs) {
                    qaLog("RAND_HALT ${listOf("unten", "oben", "links")[code.toInt()]}")
                    edge = when (code) {
                        2L -> "Nochmal ◀ = zur Übersicht"
                        0L -> "Nochmal ▼ = $next $kind"
                        else -> "Nochmal ▲ = " + (if (film) "voriger" else "vorige") + " $kind"
                    }
                    return@onKeyEvent true
                }
                val i = current.value
                when (dir) {
                    androidx.compose.ui.focus.FocusDirection.Left -> toBack.value()
                    else -> {
                        val n = if (dir == androidx.compose.ui.focus.FocusDirection.Down) i + 1 else i - 1
                        if (n in 0 until count) toIndex.value(n)
                        else edge = if (n >= count) "Das war $art letzte $kind dieser Kategorie" else "Das ist $art erste $kind dieser Kategorie"
                    }
                }
                true
            }
            .nestedScroll(conn)
            .pointerInput(count) {
                if (!enabled) return@pointerInput
                awaitEachGesture {
                    // nur mitlesen (nichts verbrauchen): Knöpfe und Scrollen darunter funktionieren normal
                    val down = awaitFirstDown(requireUnconsumed = false, pass = androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                    scrolled[0] = false
                    var pos = down.position
                    var multi = false
                    while (true) {
                        val ev = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                        if (ev.changes.size > 1) multi = true
                        val c = ev.changes.firstOrNull { it.id == down.id } ?: break
                        pos = c.position
                        if (!c.pressed) break
                    }
                    if (multi || scrolled[0]) return@awaitEachGesture
                    val dx = pos.x - down.position.x
                    val dy = pos.y - down.position.y
                    val i = current.value
                    when {
                        kotlin.math.abs(dy) >= minPx && kotlin.math.abs(dy) > 1.4f * kotlin.math.abs(dx) -> {
                            val n = if (dy < 0) i + 1 else i - 1
                            if (n in 0 until count) toIndex.value(n)
                            else edge = if (dy < 0) "Das war $art letzte $kind dieser Kategorie" else "Das ist $art erste $kind dieser Kategorie"
                        }
                        kotlin.math.abs(dx) >= minPx && kotlin.math.abs(dx) > 1.4f * kotlin.math.abs(dy) -> toBack.value()
                    }
                }
            },
    ) {
        androidx.compose.animation.AnimatedContent(
            targetState = index,
            transitionSpec = {
                val forward = targetState > initialState
                (
                    androidx.compose.animation.slideInVertically(androidx.compose.animation.core.tween(280)) { h -> if (forward) h else -h } +
                        androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(280))
                    ) togetherWith (
                    androidx.compose.animation.slideOutVertically(androidx.compose.animation.core.tween(280)) { h -> if (forward) -h / 3 else h / 3 } +
                        androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(200))
                    )
            },
            label = "wischen",
        ) { i -> content(i) }
        // Wo man ist: 12 / 500
        Text(
            "${index + 1} / $count",
            color = Palette.TextSoft, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.align(Alignment.TopEnd).padding(10.dp)
                .background(Palette.Ground.copy(alpha = 0.7f), RoundedCornerShape(8.dp)).padding(horizontal = 8.dp, vertical = 3.dp),
        )
        val note = edge ?: if (help) {
            if (enabled) "↑ wischen: $next $kind · ↓ zurück · ← → Übersicht" else "▼ $next $kind · ▲ zurück · ◀ Übersicht"
        } else null
        if (note != null) {
            GlyphText(
                note,
                color = Palette.Text, fontSize = 13.sp,
                // Fernseher: oben in der Mitte (dort ist Platz) – unten deckte der Hinweis „Ähnliche Filme“ bzw. Regie und
                // Besetzung ab (Durchsicht 16.12.); Handy/Tablet bleibt unten, oben ist es dort zu eng
                modifier = Modifier.align(if (Device.isTv) Alignment.TopCenter else Alignment.BottomCenter)
                    .padding(top = if (Device.isTv) 10.dp else 0.dp, bottom = if (Device.isTv) 0.dp else 14.dp)
                    .background(Palette.Ground.copy(alpha = 0.85f), RoundedCornerShape(10.dp)).padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }
    }
}

@Composable
private fun EpisodeRow(app: AppController, e: Episode, sourceId: String, ref: de.aze.iptv.data.VodRef, modifier: Modifier = Modifier, onPlay: (Long) -> Unit) {
    val key = "e:$sourceId:${e.id}"
    val resume = app.resumeOf(key)
    val dl = de.aze.iptv.data.Downloader.entries.firstOrNull { it.key == key }
    var askDelete by remember { mutableStateOf(false) }
    if (askDelete) ConfirmDialog(
        "Folge vom Gerät löschen?", "S${e.season} E${e.number} ${e.title}".trim() + " – läuft danach wieder nur mit Internet.", "Löschen",
        onYes = { de.aze.iptv.data.Downloader.delete(key); askDelete = false }, onNo = { askDelete = false },
    )
    // OK lang (bzw. lange antippen): nur diese Folge laden / anhalten / weiter / löschen
    val onLong: () -> Unit = {
        when (dl?.state) {
            null -> de.aze.iptv.data.Downloader.enqueue(ref, key, de.aze.iptv.data.EpisodeRef.of(e))
            de.aze.iptv.data.DlState.WAIT, de.aze.iptv.data.DlState.RUN -> de.aze.iptv.data.Downloader.pause(key)
            de.aze.iptv.data.DlState.PAUSE, de.aze.iptv.data.DlState.FAIL -> de.aze.iptv.data.Downloader.resume(key)
            de.aze.iptv.data.DlState.DONE -> { askDelete = true }
        }
        Unit
    }
    val seen = resume == 0L && app.isSeen(key)
    // Entwurf 30.11.: Nummer im Kästchen, Titel, Dauer, rechts der Stand (ab …, Download, gesehen) – ohne Balken
    Focusable(modifier = modifier.fillMaxWidth(), onClick = { onPlay(resume) }, onLongClick = onLong, qaName = "E ${e.season}.${e.number}") { focused ->
        val shape = RoundedCornerShape(10.dp)
        val soft = if (focused) Palette.OnFocus else Palette.TextMuted
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 46.dp + Device.touchPad)
                .then(
                    if (focused) Modifier.focusGlow(shape)
                    else Modifier.background(Palette.Panel.copy(alpha = 0.85f), shape).border(1.dp, Palette.Line.copy(alpha = 0.6f), shape),
                )
                .padding(start = 6.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                Modifier.width(38.dp).height(32.dp).background(if (focused) Palette.OnFocus.copy(alpha = 0.12f) else Palette.Raised, RoundedCornerShape(7.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "E${e.number}", color = if (focused) Palette.OnFocus else if (seen) Palette.TextMuted else Palette.TextSoft,
                    fontSize = 13.sp, fontWeight = if (resume > 0) FontWeight.SemiBold else FontWeight.Normal,
                )
            }
            Text(
                e.title.ifBlank { "Folge ${e.number}" }, color = if (focused) Palette.OnFocus else if (seen) Palette.TextSoft else Palette.Text,
                fontSize = 15.sp, fontWeight = if (focused) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
            )
            VideoRes.best(app.measuredRes(key), e.video, null)?.let { Text(it.short, color = soft, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1) }
            e.duration?.takeIf { it.isNotBlank() }?.let { Text(it, color = soft, fontSize = 13.sp, maxLines = 1) }
            if (resume > 0) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                LineIconView(LineIcon.PLAY, if (focused) Palette.OnFocus else Palette.Text, size = 14.dp, weight = 2f)
                Text("ab ${fmtTime(resume)}", color = if (focused) Palette.OnFocus else Palette.Text, fontSize = 12.sp)
            }
            if (dl != null) GlyphText(dlShort(dl), color = if (focused) Palette.OnFocus else if (dl.state == de.aze.iptv.data.DlState.FAIL) Palette.Error else Palette.Highlight, fontSize = 12.sp)
            else if (seen) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                LineIconView(LineIcon.CHECK, soft, size = 14.dp, weight = 2f)
                Text("gesehen", color = soft, fontSize = 12.sp)
            }
        }
    }
}

/** Angaben zum laufenden Film (Aziz 11.12.): „1280×720“, „25 FPS“, „STEREO“ / „DOLBY 5.1“ */
private fun streamInfo(player: androidx.media3.common.Player): List<String> {
    val out = ArrayList<String>()
    var v: androidx.media3.common.Format? = null
    var a: androidx.media3.common.Format? = null
    runCatching {
        for (g in player.currentTracks.groups) {
            if (!g.isSelected) continue
            for (i in 0 until g.length) {
                if (!g.isTrackSelected(i)) continue
                val f = g.getTrackFormat(i)
                if (g.type == androidx.media3.common.C.TRACK_TYPE_VIDEO && v == null) v = f
                if (g.type == androidx.media3.common.C.TRACK_TYPE_AUDIO && a == null) a = f
            }
        }
    }
    val vs = player.videoSize
    val w = if (vs.width > 0) vs.width else v?.width ?: 0
    val h = if (vs.height > 0) vs.height else v?.height ?: 0
    if (w > 0 && h > 0) out += "${w}×$h"
    v?.frameRate?.takeIf { it > 0f }?.let { fr ->
        val r = Math.round(fr * 100) / 100f
        out += (if (r == Math.round(r).toFloat()) "${Math.round(r)}" else String.format(java.util.Locale.GERMANY, "%.2f", r).trimEnd('0').trimEnd(',')) + " FPS"
    }
    a?.let { f ->
        val ch = when (f.channelCount) {
            1 -> "MONO"
            2 -> "STEREO"
            6 -> "5.1"
            8 -> "7.1"
            in 3..16 -> "${f.channelCount} KANÄLE"
            else -> null
        }
        val mime = f.sampleMimeType.orEmpty()
        val codec = when {
            mime.contains("eac3") || mime.contains("ac3") || mime.contains("ac4") -> "DOLBY"
            mime.contains("dts") -> "DTS"
            else -> null
        }
        listOfNotNull(codec, ch).joinToString(" ").takeIf { it.isNotEmpty() }?.let { out += it }
    }
    return out
}

/** Kino-Schild („Kino · CAM“) – abgefilmt oder Kino-Ton laut Titel (Aziz 12.12.) */
@Composable
private fun CinemaBadge(text: String, qa: String? = null, height: androidx.compose.ui.unit.Dp = 26.dp) {
    val shape = RoundedCornerShape(6.dp)
    Box(
        Modifier.height(height).qaPos(qa).background(Palette.Error.copy(alpha = 0.22f), shape).border(1.dp, Palette.Error.copy(alpha = 0.7f), shape).padding(horizontal = 9.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = Palette.Text, fontSize = if (height < 26.dp) 13.sp else 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

/** Auflösung als kleines Abzeichen („1080p · Full HD“) – Film-Player, Details, großes Bild oben */
@Composable
private fun ResBadge(text: String, qa: String? = null, height: androidx.compose.ui.unit.Dp = 26.dp) {
    val shape = RoundedCornerShape(6.dp)
    Box(
        Modifier.height(height).qaPos(qa).background(Palette.Raised.copy(alpha = 0.9f), shape).border(1.dp, Palette.Line, shape).padding(horizontal = 9.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = Palette.Text, fontSize = if (height < 26.dp) 13.sp else 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

/** Kurz für Folgen-Zeilen und Knöpfe: „⬇ 45 %“, „✓ auf dem Gerät“ … */
private fun dlShort(d: de.aze.iptv.data.DlEntry): String = when (d.state) {
    de.aze.iptv.data.DlState.DONE -> "✓ auf dem Gerät"
    de.aze.iptv.data.DlState.RUN -> "⬇ " + (if (d.percent >= 0) "${d.percent} %" else de.aze.iptv.data.DownloadRules.size(d.done))
    de.aze.iptv.data.DlState.WAIT -> "⬇ wartet" + (if (d.percent > 0) " · ${d.percent} %" else "")
    de.aze.iptv.data.DlState.PAUSE -> "⏸ angehalten" + (if (d.percent >= 0) " · ${d.percent} %" else "")
    de.aze.iptv.data.DlState.FAIL -> "⚠ Download fehlgeschlagen"
}

/** Ohne Internet: geladene Folgen einer Serie als Staffeln (zum Abspielen vom Gerät) */
private fun offlineSeries(sourceId: String, seriesId: String): SeriesDetails? {
    val eps = de.aze.iptv.data.Downloader.entries.filter {
        it.ref.series && it.ref.sourceId == sourceId && it.ref.id == seriesId && it.state == de.aze.iptv.data.DlState.DONE && it.episode != null
    }.mapNotNull { it.episode?.toEpisode() }
    if (eps.isEmpty()) return null
    val seasons = eps.groupBy { it.season }.toSortedMap().mapValues { (_, l) -> l.sortedBy { it.number } }
    return SeriesDetails(VodDetails("Ohne Internet: nur die Folgen auf dem Gerät.", null, null, null, null, null, null, null), seasons)
}

/**
 * Knopf „Herunterladen“ in den Film-Details (Aziz 26.11.) – zeigt den Stand und bedient ihn:
 * laden → anhalten → weiter; fertig → löschen (mit Rückfrage). Dazu „Abbrechen“, solange es nicht fertig ist.
 */
@Composable
private fun DownloadButtons(key: String, ref: de.aze.iptv.data.VodRef, episode: de.aze.iptv.data.EpisodeRef?, onGone: () -> Unit) {
    val d = de.aze.iptv.data.Downloader.entries.firstOrNull { it.key == key }
    var ask by remember { mutableStateOf(false) }
    val label = when (d?.state) {
        null -> "⬇ Herunterladen"
        de.aze.iptv.data.DlState.DONE -> "✓ Auf dem Gerät · löschen"
        de.aze.iptv.data.DlState.RUN, de.aze.iptv.data.DlState.WAIT -> dlShort(d) + " · anhalten"
        de.aze.iptv.data.DlState.PAUSE -> dlShort(d) + " · weiter"
        de.aze.iptv.data.DlState.FAIL -> "⚠ ${d.error ?: "Fehler"} · nochmal"
    }
    TvButton(label, selected = d?.state == de.aze.iptv.data.DlState.DONE, modifier = Modifier.qaPos("DL KNOPF"), onClick = {
        when (d?.state) {
            null -> {
                de.aze.iptv.data.Downloader.enqueue(ref, key, episode)
            }
            de.aze.iptv.data.DlState.RUN, de.aze.iptv.data.DlState.WAIT -> de.aze.iptv.data.Downloader.pause(key)
            de.aze.iptv.data.DlState.PAUSE, de.aze.iptv.data.DlState.FAIL -> de.aze.iptv.data.Downloader.resume(key)
            de.aze.iptv.data.DlState.DONE -> { ask = true }
        }
    })
    if (d != null && d.state != de.aze.iptv.data.DlState.DONE) {
        TvButton("Download abbrechen", danger = true, onClick = { de.aze.iptv.data.Downloader.delete(key); onGone() })
    }
    if (ask) ConfirmDialog(
        "Vom Gerät löschen?", "„${d?.title ?: ref.name}“ läuft danach wieder nur mit Internet.", "Löschen",
        onYes = { de.aze.iptv.data.Downloader.delete(key); ask = false; onGone() }, onNo = { ask = false },
    )
}

/** Ganze Staffel laden (fehlende Folgen in die Warteschlange) bzw. Stand der Staffel */
@Composable
private fun SeasonDownloadButton(sourceId: String, ref: de.aze.iptv.data.VodRef, season: Int, eps: List<Episode>) {
    if (eps.isEmpty()) return
    val all = de.aze.iptv.data.Downloader.entries
    val keys = eps.map { "e:$sourceId:${it.id}" }
    val mine = all.filter { it.key in keys }
    val done = mine.count { it.state == de.aze.iptv.data.DlState.DONE }
    val busy = mine.any { it.state == de.aze.iptv.data.DlState.RUN || it.state == de.aze.iptv.data.DlState.WAIT }
    var ask by remember(season) { mutableStateOf(false) }
    val label = when {
        done == eps.size -> "✓ Staffel $season auf dem Gerät"
        busy -> "⬇ Staffel $season: $done von ${eps.size} · anhalten"
        mine.isNotEmpty() -> "⬇ Staffel $season: $done von ${eps.size} · weiter laden"
        else -> "⬇ Staffel $season herunterladen"
    }
    TvButton(label, selected = done == eps.size, modifier = Modifier.qaPos("DL STAFFEL"), onClick = {
        when {
            done == eps.size -> { ask = true }
            busy -> mine.filter { it.state == de.aze.iptv.data.DlState.RUN || it.state == de.aze.iptv.data.DlState.WAIT }
                .forEach { de.aze.iptv.data.Downloader.pause(it.key) }
            else -> eps.forEach { e ->
                val k = "e:$sourceId:${e.id}"
                val d = mine.firstOrNull { it.key == k }
                if (d == null) de.aze.iptv.data.Downloader.enqueue(ref, k, de.aze.iptv.data.EpisodeRef.of(e))
                else if (d.state != de.aze.iptv.data.DlState.DONE) de.aze.iptv.data.Downloader.resume(k)
            }
        }
    })
    if (ask) ConfirmDialog(
        "Staffel $season vom Gerät löschen?", "${eps.size} Folgen laufen danach wieder nur mit Internet.", "Löschen",
        onYes = { keys.forEach { de.aze.iptv.data.Downloader.delete(it) }; ask = false }, onNo = { ask = false },
    )
}

private fun fmtTime(ms: Long): String {
    val s = ms / 1000
    val h = s / 3600
    val m = (s % 3600) / 60
    val sec = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
}


/** Sprungweite beim Spulen: je länger die Taste gehalten wird, desto weiter. */
private fun seekStep(repeat: Int): Long = when {
    repeat < 4 -> 10_000L
    repeat < 12 -> 30_000L
    repeat < 24 -> 60_000L
    else -> 300_000L
}

/** Dateiendung der Adresse („mkv“) – fürs Protokoll, ohne Zugangsdaten */
internal fun vodExt(url: String): String =
    url.substringBefore('?').substringAfterLast('/').substringAfterLast('.', "").take(5).lowercase()

/** Fehler beim Abspielen von Filmen/Folgen verständlich (Code, Endung und erkannte Art klein dahinter, für Rückfragen) */
@OptIn(UnstableApi::class)
internal fun vodErrorText(code: Int, kind: VodProbe.Kind?, ext: String): String {
    val known = setOf(VodProbe.Kind.AVI, VodProbe.Kind.MKV, VodProbe.Kind.MP4, VodProbe.Kind.TS, VodProbe.Kind.FLV)
    val why = when {
        kind == VodProbe.Kind.HTML || kind == VodProbe.Kind.TEXT ->
            "Der Anbieter schickt statt des Videos eine Textseite – oft, weil gerade zu viele Verbindungen offen sind. Bitte gleich nochmal versuchen."
        kind == VodProbe.Kind.ASF -> "Dieses Video ist im Format WMV gespeichert – das kann der Player nicht abspielen."
        kind == VodProbe.Kind.RM -> "Dieses Video ist im Format RealMedia gespeichert – das kann der Player nicht abspielen."
        kind == VodProbe.Kind.EMPTY -> "Der Anbieter schickt eine leere Datei."
        kind == VodProbe.Kind.FAIL -> "Der Anbieter antwortet gerade nicht richtig. Bitte gleich nochmal versuchen."
        code in 3000..3999 && kind in known -> "Die Datei (${kind?.label}) ist beschädigt oder ungewöhnlich gespeichert."
        code in 2000..2999 -> if (code == PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS) "Der Anbieter lehnt den Film gerade ab." else "Keine Verbindung zum Anbieter."
        code in 3000..3999 -> "Dieses Format kann das Gerät nicht abspielen."
        code in 4000..4999 -> "Bild oder Ton kann das Gerät nicht entschlüsseln."
        else -> "Wiedergabe nicht möglich."
    }
    val tail = listOfNotNull(code.toString(), ext.takeIf { it.isNotBlank() }?.let { ".$it" }, kind?.takeIf { it != VodProbe.Kind.OTHER }?.label).joinToString(" · ")
    return "$why\n($tail)"
}

/**
 * Film-/Folgen-Player:
 *  ◀ ▶ (oder ◀◀ ▶▶) spulen gezielt – erst 10 s, beim Halten 30 s, 1 min, 5 min; gesprungen wird nach kurzer Pause.
 *  OK = Pause/weiter und Bedienleiste zeigen · ▲ ▼ / Menü = Bedienleiste · 0–9 = an 0 %, 10 % … 90 % springen.
 *  In der Leiste: Zurück 10 s, Pause, Vor 30 s, Tonspur, Untertitel, Bildformat.
 */
@OptIn(UnstableApi::class)
@Composable
private fun VodPlayer(
    app: AppController,
    p: Playing,
    onExit: (posMs: Long, durMs: Long) -> Unit,
    onNext: (Playing) -> Unit = {},
) {
    val context = LocalContext.current
    // für Bild-im-Bild (Handy/Tablet): beim Verlassen der App weiter im kleinen Fenster
    androidx.compose.runtime.DisposableEffect(Unit) {
        app.vodPlaying = true
        YtPool.clear("Film")
        // vom Anbieter (nicht vom Gerät): ein Download wartet bzw. bremst dann (Verbindungen des Anbieters)
        app.vodRemote = !p.url.startsWith("file:")
        if (!app.vodRemote) qaLog("VOD_VOM_GERAET ${p.title}")
        onDispose { app.vodPlaying = false; app.vodRemote = false }
    }
    val inPip = app.inPip
    // Filme/Serien: allgemeiner Ton-Bild-Versatz aus den Einstellungen
    val syncMs = app.audioDelay
    androidx.compose.runtime.SideEffect { de.aze.iptv.player.AudioSync.setMs(syncMs) }
    val scope = rememberCoroutineScope()
    var error by remember { mutableStateOf<String?>(null) }
    var showUi by remember { mutableStateOf(true) }
    var uiTick by remember { mutableIntStateOf(0) }
    var pending by remember { mutableStateOf<Long?>(null) }
    var seekJob by remember { mutableStateOf<Job?>(null) }
    var position by remember { mutableLongStateOf(p.startMs) }
    var duration by remember { mutableLongStateOf(0L) }
    var buffered by remember { mutableLongStateOf(0L) }
    var isPlaying by remember { mutableStateOf(true) }
    var buffering by remember { mutableStateOf(true) }
    var aspect by remember { mutableStateOf(AspectMode.FIT) }
    var picker by remember { mutableStateOf<Int?>(null) } // C.TRACK_TYPE_AUDIO / C.TRACK_TYPE_TEXT
    var toast by remember { mutableStateOf<String?>(null) }
    var tracksVersion by remember { mutableIntStateOf(0) }
    val playFocus = remember { FocusRequester() }
    val rootFocus = remember { FocusRequester() }
    val rescueTick = FocusRescue.tick
    LaunchedEffect(rescueTick) { if (rescueTick > 0) runCatching { rootFocus.requestFocus() } }
    // Serie: „Nächste Folge in 10 Sekunden“ (in den letzten Sekunden oder am Ende der Folge)
    var nextHint by remember { mutableStateOf(false) }
    var readyLogged by remember { mutableStateOf(false) }
    var nextDismissed by remember { mutableStateOf(false) }
    var ended by remember { mutableStateOf(false) }
    var countdown by remember { mutableIntStateOf(10) }
    val nextFocus = remember { FocusRequester() }
    // Format-Fehler: einmal nachsehen, was der Anbieter schickt (VodProbe)
    var formatTried by remember { mutableStateOf(false) }
    var probed by remember { mutableStateOf<VodProbe.Kind?>(null) }
    // Auflösung, in der der Film gerade läuft (Aziz 08.12.) – oben in der Leiste neben dem Titel
    var videoSize by remember { mutableStateOf<String?>(null) }
    // Untertitel ins Deutsche übersetzen (Aziz 12.12.): eigene Anzeige statt der Player-Untertitel, solange übersetzt wird
    val subT = remember { de.aze.iptv.player.SubTranslator() }
    var cueText by remember { mutableStateOf<String?>(null) }
    var subLang by remember { mutableStateOf<String?>(null) }
    var subState by remember { mutableStateOf(de.aze.iptv.player.SubTranslator.State.IDLE) }
    var subShown by remember { mutableStateOf<String?>(null) }
    DisposableEffect(Unit) { onDispose { subT.close() } }
    // Sprache der Untertitel bekannt (oder am ersten Text erkannt) → Sprachpaket bereitlegen
    val needSample = subLang == null || subLang == "und"
    LaunchedEffect(app.subTranslate, subLang, if (needSample) cueText != null else false) {
        if (!app.subTranslate || subLang == null) { subState = de.aze.iptv.player.SubTranslator.State.IDLE; return@LaunchedEffect }
        if (needSample && cueText == null) return@LaunchedEffect
        subState = de.aze.iptv.player.SubTranslator.State.PREPARING
        val st = subT.prepare(subLang, cueText)
        subState = st
        qaLog("UNTERTITEL_UEBERSETZUNG ${subT.source ?: subLang} → de: $st")
    }
    LaunchedEffect(subState) {
        if (subState == de.aze.iptv.player.SubTranslator.State.FAILED && app.subTranslate) {
            val t = "Übersetzen geht hier gerade nicht – Original-Untertitel (beim ersten Mal Internet nötig)"
            toast = t
            kotlinx.coroutines.delay(6_000)
            if (toast == t) toast = null
        }
    }
    LaunchedEffect(cueText, subState) {
        val t = cueText
        subShown = if (t == null || subState != de.aze.iptv.player.SubTranslator.State.READY) null
        else subT.translate(t) ?: t
    }

    val player = remember {
        val http = DefaultHttpDataSource.Factory().setUserAgent(Http.USER_AGENT).setAllowCrossProtocolRedirects(true)
        ExoPlayer.Builder(context)
            .setRenderersFactory(
                (if (app.audioDelay != 0) de.aze.iptv.player.SyncRenderersFactory(context) else DefaultRenderersFactory(context))
                    .setEnableDecoderFallback(true)
                    .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON),
            )
            .setMediaSourceFactory(DefaultMediaSourceFactory(DefaultDataSource.Factory(context, http)))
            .setAudioAttributes(
                androidx.media3.common.AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(),
                true,
            )
            .setHandleAudioBecomingNoisy(!de.aze.iptv.player.FrameRate.isTv(context))
            // Speichergrenze wie beim Live-TV (sonst bis ~130 MB Vorrat – zu viel für schwache Fire TV Sticks)
            .setLoadControl(de.aze.iptv.player.PlaybackConfig.loadControl(context, de.aze.iptv.player.BufferLevel.LARGE))
            .build()
            .apply {
                videoChangeFrameRateStrategy = C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_OFF
                // gemerkte Sprachen (Aziz 25.11.): Tonspur und Untertitel wie beim letzten Film, wenn vorhanden
                val audio = app.vodAudioLang ?: app.audioLanguage
                val sub = app.vodSubLang
                trackSelectionParameters = trackSelectionParameters.buildUpon().apply {
                    if (!audio.isNullOrBlank()) setPreferredAudioLanguage(audio)
                    when {
                        sub == "aus" -> setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                        !sub.isNullOrBlank() -> setPreferredTextLanguage(sub)
                    }
                }.build()
            }
    }
    // Home-Taste / Bildschirmschoner: Film anhalten (läuft sonst hinter anderen Apps weiter)
    val vodLifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(vodLifecycle, player) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e ->
            if (e == androidx.lifecycle.Lifecycle.Event.ON_STOP) player.playWhenReady = false
        }
        vodLifecycle.lifecycle.addObserver(obs)
        onDispose { vodLifecycle.lifecycle.removeObserver(obs) }
    }
    // Bildwiederholrate an den Film anpassen (z. B. 24 Hz bei Kinofilmen)
    val activity = remember(context) { FrameRate.findActivity(context) }
    // Umschalten wie bei TiviMate: anhalten → Frequenz umstellen → warten → an gleicher Stelle weiter
    val displayWatch = rememberDisplayWatch()
    var switching by remember { mutableStateOf(false) }
    fun restartAt(pos: Long) {
        player.stop()
        player.prepare()
        player.seekTo(pos)
        player.playWhenReady = true
    }
    val probe = remember(player) {
        FpsProbe { fps ->
            val act = activity ?: return@FpsProbe
            if (!app.afr || switching) return@FpsProbe
            val mode = FrameRate.target(act, fps) ?: return@FpsProbe
            switching = true
            val pos = player.currentPosition
            player.stop()
            scope.launch {
                val before = displayWatch.tick
                FrameRate.apply(act, mode)
                displayWatch.awaitChange(before, 6_000)
                delay(app.afrDelay * 1_000L)
                switching = false
                restartAt(pos)
            }
        }.also { it.attach(player) }
    }
    // Wächter: Film läuft, aber 5 s lang kein neues Bild → an gleicher Stelle neu starten (höchstens 3×)
    LaunchedEffect(player) {
        var last = -1L
        var still = 0
        var restarts = 0
        while (true) {
            delay(1_000)
            val f = probe.frames
            val active = !switching && player.playbackState == Player.STATE_READY && player.isPlaying && player.videoFormat != null
            if (active && f == last) still++ else still = 0
            last = f
            if (still >= 5 && restarts < 3) {
                still = 0
                restarts++
                restartAt(player.currentPosition)
            }
        }
    }

    fun exit() {
        val pos = pending ?: player.currentPosition
        val dur = player.duration.takeIf { it != C.TIME_UNSET } ?: 0L
        onExit(pos, dur)
    }

    fun flash(text: String) {
        toast = text
        scope.launch {
            delay(1_800)
            if (toast == text) toast = null
        }
    }

    fun nudge(dir: Int, repeat: Int) {
        val dur = player.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: Long.MAX_VALUE
        val base = pending ?: player.currentPosition
        pending = (base + dir * seekStep(repeat)).coerceIn(0L, (dur - 1_000L).coerceAtLeast(0L))
        seekJob?.cancel()
        seekJob = scope.launch {
            delay(900)
            pending?.let { player.seekTo(it) }
            pending = null
        }
    }

    fun jumpPercent(n: Int) {
        val dur = player.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: return
        seekJob?.cancel()
        pending = null
        player.seekTo(dur * n / 10)
        flash("${n * 10} %")
    }

    fun togglePause() {
        if (player.isPlaying) player.pause() else player.play()
    }

    DisposableEffect(player) {
        val l = object : Player.Listener {
            override fun onPlayerError(e: PlaybackException) {
                val ext = vodExt(p.url)
                // Format nicht lesbar (Aziz 30.11.: Serie mit Fehler 3003): einmal nachsehen, was der Anbieter schickt.
                // HLS-Liste hinter .mp4/.mkv → gleich als HLS nochmal; sonst verständlicher Grund statt nur „Format“.
                if (e.errorCode in 3000..3999 && !formatTried && !p.url.startsWith("file:")) {
                    formatTried = true
                    buffering = true
                    val at = player.currentPosition.takeIf { it > 0 } ?: p.startMs
                    scope.launch {
                        val r = withContext(kotlinx.coroutines.Dispatchers.IO) { VodProbe.probe(p.url) }
                        probed = r.kind
                        de.aze.iptv.data.HangLog.add("VOD_FORMAT ${e.errorCode} ${p.title} · .$ext · ${r.line}")
                        qaLog("VOD_FORMAT ${e.errorCode} ${r.kind}")
                        if (r.kind == VodProbe.Kind.HLS) {
                            qaLog("VOD_ALS_HLS")
                            player.setMediaItem(MediaItem.Builder().setUri(p.url).setMimeType(androidx.media3.common.MimeTypes.APPLICATION_M3U8).build(), at)
                            player.prepare()
                            player.playWhenReady = true
                        } else {
                            buffering = false
                            error = vodErrorText(e.errorCode, r.kind, ext)
                        }
                    }
                    return
                }
                de.aze.iptv.data.HangLog.add("VOD_FEHLER ${e.errorCode} ${p.title} · .$ext" + (probed?.let { " · ${it.label}" } ?: ""))
                error = vodErrorText(e.errorCode, probed, ext)
            }

            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }

            override fun onPlaybackStateChanged(state: Int) {
                buffering = state == Player.STATE_BUFFERING
                if (state == Player.STATE_READY && !readyLogged) {
                    readyLogged = true
                    qaLog("VOD_READY ${player.duration / 1000} s")
                }
                if (state == Player.STATE_ENDED) {
                    // Serie: nächste Folge ankündigen (außer der Hinweis wurde weggeklickt)
                    if (p.next != null && !nextDismissed) { ended = true; nextHint = true }
                    else scope.launch { onExit(0, 0) }
                }
            }

            override fun onTracksChanged(tracks: Tracks) {
                tracksVersion++
            }

            override fun onVideoSizeChanged(vs: androidx.media3.common.VideoSize) {
                val size = VideoRes.encode(vs.width, vs.height) ?: return
                if (size == videoSize) return
                videoSize = size
                qaLog("VOD_AUFLOESUNG $size ${VideoRes.info(size, VideoRes.From.MEASURED)?.badge}")
                // gemerkt: die Details zeigen beim nächsten Mal, in welcher Auflösung der Film kam
                app.noteMeasuredRes(p.resumeKey, size)
            }
        }
        player.addListener(l)
        // Untertitel mitlesen (für die Übersetzung) und Sprache der gewählten Untertitel-Spur merken
        val subL = object : androidx.media3.common.Player.Listener {
            override fun onCues(cueGroup: androidx.media3.common.text.CueGroup) {
                cueText = cueGroup.cues.mapNotNull { it.text?.toString()?.trim() }.filter { it.isNotEmpty() }.joinToString("\n").ifEmpty { null }
            }
            override fun onTracksChanged(tracks: androidx.media3.common.Tracks) {
                subLang = tracks.groups.firstOrNull { it.type == C.TRACK_TYPE_TEXT && it.isSelected }
                    ?.let { g -> (0 until g.length).firstOrNull { g.isTrackSelected(it) }?.let { g.getTrackFormat(it).language } ?: "und" }
            }
        }
        player.addListener(subL)
        qaLog("VOD_PLAY ${p.title} ab ${p.startMs / 1000} s" + (p.nextLabel?.let { " · danach $it" } ?: ""))
        player.setMediaItem(MediaItem.fromUri(p.url), p.startMs)
        player.prepare()
        player.playWhenReady = true
        onDispose {
            seekJob?.cancel()
            player.removeListener(l)
            player.release()
        }
    }

    // Zeit/Fortschritt aktualisieren
    LaunchedEffect(player) {
        while (true) {
            position = player.currentPosition
            buffered = player.bufferedPosition
            duration = player.duration.takeIf { it != C.TIME_UNSET } ?: 0L
            // letzte 10 Sekunden einer Folge: Hinweis auf die nächste schon jetzt
            if (p.next != null && !nextDismissed && !nextHint && duration > 60_000 && player.isPlaying &&
                duration - position in 1..10_000
            ) nextHint = true
            delay(500)
        }
    }
    // Countdown bis zur nächsten Folge (läuft nicht, solange angehalten)
    LaunchedEffect(nextHint) {
        if (!nextHint) return@LaunchedEffect
        qaLog("NAECHSTE_FOLGE ${p.nextLabel}")
        showUi = false
        picker = null
        var left = if (ended) 10_000L else (duration - player.currentPosition).coerceIn(1_000L, 10_000L)
        launch {
            repeat(12) {
                withFrameNanos { }
                if (runCatching { nextFocus.requestFocus() }.isSuccess) return@launch
            }
        }
        while (left > 0) {
            countdown = ((left + 999) / 1000).toInt()
            delay(200)
            if (ended || player.isPlaying) left -= 200
        }
        p.next?.invoke()?.let(onNext)
    }
    // Leiste nach 5 s ausblenden (nicht während Pause oder Auswahl)
    LaunchedEffect(showUi, uiTick, isPlaying, picker) {
        if (showUi && isPlaying && picker == null) {
            delay(5_000)
            showUi = false
        }
    }
    LaunchedEffect(showUi, picker) {
        withFrameNanos { }
        runCatching { if (showUi && picker == null) playFocus.requestFocus() else if (!showUi && !nextHint) rootFocus.requestFocus() }
    }

    fun dismissNext() {
        qaLog("NAECHSTE_FOLGE_AB")
        nextHint = false
        nextDismissed = true
        if (ended) onExit(0, 0) else runCatching { rootFocus.requestFocus() }
    }

    BackHandler {
        when {
            // Zurück schließt nur den Hinweis (Aziz 25.11.); die Folge läuft zu Ende
            nextHint -> dismissNext()
            picker != null -> picker = null
            pending != null -> { seekJob?.cancel(); pending = null }
            showUi -> showUi = false
            else -> exit()
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(rootFocus)
            .focusable()
            .onPreviewKeyEvent { e ->
                // Hinweis „Nächste Folge“: Zurück schließt ihn – hier abfangen, sonst nimmt Compose das erste Zurück
                // nur als „Markierung aus dem Knopf heraus“ und der Countdown läuft weiter
                if (nextHint && (e.key == Key.Back || e.key == Key.Escape)) {
                    if (e.type == KeyEventType.KeyUp) dismissNext()
                    return@onPreviewKeyEvent true
                }
                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                uiTick++
                val code = e.key.nativeKeyCode
                val repeat = e.nativeKeyEvent.repeatCount
                // Emulator-Test (Durcheinander-Test): Taste kam im Film-Player an (nur Test-Build, siehe qaUiNoise)
                if (repeat == 0) qaLog("VOD_KEY $code")
                // Medientasten gehen immer
                when (code) {
                    AndroidKeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> { togglePause(); showUi = true; return@onPreviewKeyEvent true }
                    AndroidKeyEvent.KEYCODE_MEDIA_PLAY -> { player.play(); return@onPreviewKeyEvent true }
                    AndroidKeyEvent.KEYCODE_MEDIA_PAUSE -> { player.pause(); showUi = true; return@onPreviewKeyEvent true }
                    AndroidKeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> { nudge(+1, repeat); return@onPreviewKeyEvent true }
                    AndroidKeyEvent.KEYCODE_MEDIA_REWIND -> { nudge(-1, repeat); return@onPreviewKeyEvent true }
                }
                // Fehlermeldung offen: Tasten gehören den Knöpfen „Nochmal versuchen“ / „Zurück“
                if (error != null) return@onPreviewKeyEvent false
                // Hinweis „Nächste Folge“: Tasten gehören seinen Knöpfen
                if (nextHint) return@onPreviewKeyEvent false
                if (code in AndroidKeyEvent.KEYCODE_0..AndroidKeyEvent.KEYCODE_9 && picker == null) {
                    jumpPercent(code - AndroidKeyEvent.KEYCODE_0)
                    return@onPreviewKeyEvent true
                }
                if (showUi || picker != null) return@onPreviewKeyEvent false
                when {
                    e.key == Key.DirectionLeft -> { nudge(-1, repeat); true }
                    e.key == Key.DirectionRight -> { nudge(+1, repeat); true }
                    isOkKey(e.key) -> {
                        if (pending != null) {
                            seekJob?.cancel()
                            pending?.let { player.seekTo(it) }
                            pending = null
                        } else {
                            togglePause()
                        }
                        showUi = true
                        true
                    }
                    e.key == Key.DirectionUp || e.key == Key.DirectionDown || code == AndroidKeyEvent.KEYCODE_MENU ||
                        code == AndroidKeyEvent.KEYCODE_INFO -> { showUi = true; true }
                    else -> false
                }
            }
            // Tablet/Handy: Tippen zeigt/versteckt die Leiste, doppelt Tippen links/rechts spult 10 s
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { if (picker != null) picker = null else if (!nextHint) { showUi = !showUi; uiTick++ } },
                    onDoubleTap = { o ->
                        if (o.x < size.width / 2) { nudge(-1, 0); flash("−10 s") } else { nudge(+1, 0); flash("+10 s") }
                    },
                )
            },
    ) {
        val videoModifier = if (aspect.ratio != null) {
            Modifier.align(Alignment.Center).aspectRatio(aspect.ratio!!)
        } else {
            Modifier.fillMaxSize()
        }
        AndroidView(
            modifier = videoModifier,
            factory = { ctx ->
                PlayerView(ctx).apply {
                    this.player = player
                    useController = false
                    setShutterBackgroundColor(android.graphics.Color.BLACK)
                    isFocusable = false
                }
            },
            update = { v ->
                // übersetzte Untertitel zeichnet die App selbst – die Original-Untertitel des Players dann ausblenden
                v.subtitleView?.visibility = if (subState == de.aze.iptv.player.SubTranslator.State.READY) android.view.View.INVISIBLE else android.view.View.VISIBLE
                v.resizeMode = when (aspect) {
                    AspectMode.FIT -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                    AspectMode.ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                    else -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                }
            },
        )

        // übersetzte Untertitel (unten mittig, wie normale Untertitel)
        subShown?.let { st ->
            Text(
                st, color = Color.White, fontSize = if (inPip) 11.sp else 24.sp, lineHeight = if (inPip) 13.sp else 31.sp,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                style = androidx.compose.ui.text.TextStyle(shadow = androidx.compose.ui.graphics.Shadow(Color.Black, androidx.compose.ui.geometry.Offset(2f, 2f), 6f)),
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = if (inPip) 6.dp else 48.dp, start = 40.dp, end = 40.dp)
                    .background(Color.Black.copy(alpha = 0.45f), RoundedCornerShape(6.dp)).padding(horizontal = 10.dp, vertical = 4.dp)
                    .qaPos("UNTERTITEL_DE"),
            )
        }
        // Bild-im-Bild: nur das Bild, keine Leisten oder Hinweise
        if (inPip) return@Box
        if (subState == de.aze.iptv.player.SubTranslator.State.PREPARING && app.subTranslate) {
            Text(
                "Untertitel werden ins Deutsche übersetzt – Sprachpaket wird einmalig geladen …",
                color = Palette.Text, fontSize = 14.sp,
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 18.dp)
                    .background(Palette.PanelDark.copy(alpha = 0.85f), RoundedCornerShape(8.dp)).padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }

        if (buffering && error == null) {
            Text(
                "Lädt …",
                color = Palette.Text, fontSize = 18.sp,
                modifier = Modifier.align(Alignment.Center)
                    .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(8.dp))
                    .padding(horizontal = 14.dp, vertical = 6.dp),
            )
        }

        toast?.let {
            Text(
                it,
                color = Palette.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.align(Alignment.TopEnd).padding(24.dp)
                    .background(Palette.Ground.copy(alpha = 0.85f), RoundedCornerShape(8.dp))
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }

        // Spulen ohne Leiste: große Zielzeit in der Mitte
        val target = pending
        if (target != null && !showUi) {
            val diff = target - position
            Column(
                Modifier.align(Alignment.Center)
                    .background(Palette.Ground.copy(alpha = 0.8f), RoundedCornerShape(12.dp))
                    .padding(horizontal = 22.dp, vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(fmtTime(target), color = Palette.Text, fontSize = 34.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    (if (diff >= 0) "+" else "−") + fmtTime(kotlin.math.abs(diff)),
                    color = Palette.Highlight, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                )
            }
        }

        if ((showUi || target != null || !isPlaying) && !nextHint) {
            // nur Handy: hochkant ohne die Angaben zum Bild (Titel braucht den Platz), wenig Rand
            val pf = rememberFit()
            val tight = pf.upright && pf.slim
            val edge = if (Device.isTouch && (pf.slim || pf.low)) 16.dp else 32.dp
            Column(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.85f))))
                    // Handy quer: weniger Rand oben, sonst deckt die Leiste zwei Drittel des Bildes ab
                    .padding(start = edge, end = edge, top = if (androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp < 480) 12.dp else 40.dp, bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(p.title, color = Palette.Text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    if (!tight) VideoRes.info(videoSize, VideoRes.From.MEASURED)?.let { r ->
                        Spacer(Modifier.width(12.dp))
                        ResBadge(r.badge, qa = "VOD_RES")
                    }
                    Spacer(Modifier.weight(1f))
                    if (!isPlaying && target == null) Text("Pause", color = Palette.Highlight, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(end = 12.dp))
                    // Aziz 11.12. (Foto): rechts kleine Angaben zu Bild und Ton – Größe, Bilder/s, Ton
                    val tvv = tracksVersion
                    val info = remember(tvv, videoSize) { streamInfo(player) }
                    if (!tight) Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.qaPos("VOD_INFO ${info.joinToString(" ")}")) {
                        info.forEach { ResBadge(it, height = 24.dp) }
                    }
                }
                // Zeitleiste: antippen oder ziehen springt an die Stelle (Tablet/Handy)
                Box(
                    Modifier.fillMaxWidth().height(28.dp)
                        .pointerInput(duration) {
                            if (duration <= 0) return@pointerInput
                            detectTapGestures { o ->
                                uiTick++
                                seekJob?.cancel(); pending = null
                                player.seekTo((duration * (o.x / size.width).coerceIn(0f, 1f)).toLong())
                            }
                        }
                        .pointerInput(duration) {
                            if (duration <= 0) return@pointerInput
                            detectHorizontalDragGestures(
                                onDragEnd = { pending?.let { player.seekTo(it) }; pending = null },
                            ) { change, _ ->
                                uiTick++
                                seekJob?.cancel()
                                pending = (duration * (change.position.x / size.width).coerceIn(0f, 1f)).toLong()
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    ProgressBar(position = position, target = target, buffered = buffered, duration = duration)
                }
                Row {
                    Text(fmtTime(target ?: position), color = Palette.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.weight(1f))
                    if (duration > 0) Text("−" + fmtTime(duration - (target ?: position)) + "  ·  " + fmtTime(duration), color = Palette.TextSoft, fontSize = 14.sp)
                }
                if (showUi) {
                    val playerButtons: @Composable () -> Unit = {
                        TvButton("✕", onClick = { exit() })
                        TvButton("⟲ 10 s", onClick = { uiTick++; nudge(-1, 0) })
                        TvButton(if (isPlaying) "⏸ Pause" else "▶ Weiter", modifier = Modifier.focusRequester(playFocus), onClick = { uiTick++; togglePause() })
                        TvButton("30 s ⟳", onClick = { uiTick++; nudge(+1, 4) })
                        TvButton("Ton", onClick = { picker = C.TRACK_TYPE_AUDIO })
                        TvButton("Untertitel", onClick = { picker = C.TRACK_TYPE_TEXT })
                        TvButton("Bild: ${aspect.label}", onClick = {
                            uiTick++
                            aspect = AspectMode.entries[(aspect.ordinal + 1) % AspectMode.entries.size]
                        })
                    }
                    // Handy hochkant: umbrechen – alle Knöpfe zu sehen; sonst eine Zeile (seitlich wischbar)
                    if (rememberFit().upright) androidx.compose.foundation.layout.FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) { playerButtons() }
                    else Row(
                        horizontalArrangement = Arrangement.spacedBy(if (Device.isTouch && pf.low) 6.dp else 10.dp), verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.horizontalScroll(androidx.compose.foundation.rememberScrollState()),
                    ) { playerButtons() }
                    GlyphText(
                        Device.hint("◀ ▶ spulen (halten = schneller) · OK Pause · 0–9 springt auf 0–90 %", "Leiste antippen oder ziehen · doppelt tippen = ±10 s"),
                        color = Palette.TextMuted, fontSize = 12.sp,
                    )
                }
            }
        }

        val pk = picker
        if (pk != null) {
            val tv = tracksVersion
            val opts = remember(pk, tv) { TrackHelper.options(player, pk) }
            val textOff = player.trackSelectionParameters.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT)
            val first = remember(pk) { FocusRequester() }
            LaunchedEffect(pk) {
                withFrameNanos { }
                runCatching { first.requestFocus() }
            }
            Column(
                Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = if (rememberFit().slim) 16.dp else 32.dp, bottom = if (rememberFit().low) 14.dp else 130.dp)
                    .width(320.dp)
                    // Aziz 08.12.: Fenster im neuen Look (Farbe wie „Ton“ im Schnellmenü)
                    .windowCard(Tints.Sky, radius = 24.dp)
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) { WindowLook(Tints.Sky) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    IconDisc(if (pk == C.TRACK_TYPE_AUDIO) LineIcon.SOUND else LineIcon.INFOBAR, Tints.Sky, 32.dp)
                    Text(if (pk == C.TRACK_TYPE_AUDIO) "Tonspur" else "Untertitel", color = Palette.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                }
                if (pk == C.TRACK_TYPE_TEXT) {
                    TvButton("Aus", selected = textOff, modifier = Modifier.fillMaxWidth().focusRequester(first), onClick = {
                        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build()
                        app.rememberVodSub("aus")
                        picker = null
                    })
                    TvButton(
                        "Auf Deutsch übersetzen: ${if (app.subTranslate) "an" else "aus"}", selected = app.subTranslate,
                        modifier = Modifier.fillMaxWidth().qaPos("UNTERTITEL UEBERSETZEN"),
                        onClick = { app.updateSubTranslate(!app.subTranslate) },
                    )
                }
                if (opts.isEmpty()) Text("Keine weiteren Spuren", color = Palette.TextMuted, fontSize = 13.sp)
                LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    itemsIndexed(opts) { i, o ->
                        val sel = o.selected && !(pk == C.TRACK_TYPE_TEXT && textOff)
                        TvButton(
                            (if (sel) "✓ " else "") + o.label,
                            selected = sel,
                            modifier = Modifier.fillMaxWidth().then(if (i == 0 && pk == C.TRACK_TYPE_AUDIO) Modifier.focusRequester(first) else Modifier),
                            onClick = {
                                TrackHelper.select(player, o)
                                // Sprache merken – der nächste Film nimmt sie, wenn er sie hat
                                if (pk == C.TRACK_TYPE_AUDIO) app.rememberVodAudio(o.language) else app.rememberVodSub(o.language)
                                picker = null
                            },
                        )
                    }
                }
            } }
        }

        error?.let {
            val retryFocus = remember { androidx.compose.ui.focus.FocusRequester() }
            Column(
                Modifier.align(Alignment.Center).widthIn(max = 560.dp).windowCard(Palette.Error).padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp),
            ) { WindowLook(Palette.Error) {
                IconDisc(LineIcon.INFO, Palette.Error, 46.dp)
                Text(it, color = Palette.Text, fontSize = 18.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    TvButton("Nochmal versuchen", icon = LineIcon.RECENT, modifier = Modifier.focusRequester(retryFocus), onClick = {
                        error = null
                        player.prepare(); player.play()
                    })
                    TvButton("Zurück", onClick = { exit() })
                }
            } }
            LaunchedEffect(it) { androidx.compose.runtime.withFrameNanos { }; runCatching { retryFocus.requestFocus() } }
        }

        // Serie: „Nächste Folge in 10 Sekunden“ – unten rechts, Zurück oder „Abbrechen“ schließt den Hinweis
        if (nextHint && error == null) {
            // Aziz 08.12.: Fenster im neuen Look (Farbe wie „Serien“)
            Column(
                Modifier.align(Alignment.BottomEnd).padding(28.dp).widthIn(max = 440.dp)
                    .windowCard(Tints.Series, radius = 24.dp)
                    .padding(16.dp)
                    .qaPos("NAECHSTE FOLGE"),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) { WindowLook(Tints.Series) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    IconDisc(LineIcon.FORWARD, Tints.Series, 40.dp)
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            "Nächste Folge in $countdown " + if (countdown == 1) "Sekunde" else "Sekunden",
                            color = Palette.Text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold,
                        )
                        p.nextLabel?.let { Text(it, color = Palette.TextSoft, fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    TvButton("▶ Jetzt ansehen", modifier = Modifier.focusRequester(nextFocus), onClick = {
                        nextHint = false
                        p.next?.invoke()?.let(onNext)
                    })
                    TvButton("Abbrechen", onClick = { dismissNext() })
                }
            } }
        }
    }
}

@Composable
private fun ProgressBar(position: Long, target: Long?, buffered: Long, duration: Long) {
    Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(Color.White.copy(alpha = 0.18f))) {
        if (duration > 0) {
            val f = { v: Long -> (v.toFloat() / duration).coerceIn(0f, 1f) }
            Box(Modifier.fillMaxWidth(f(buffered)).fillMaxHeight().background(Color.White.copy(alpha = 0.25f)))
            Box(Modifier.fillMaxWidth(f(position)).fillMaxHeight().background(Palette.Highlight))
            if (target != null) {
                Box(Modifier.fillMaxWidth(f(target)).fillMaxHeight()) {
                    Box(Modifier.align(Alignment.CenterEnd).width(4.dp).fillMaxHeight().background(Color.White))
                }
            }
        }
    }
}

/**
 * Sprache einer Kategorie für das Vorladen: „DE• Action“, „DE | …“, „GER …“, „Deutsch …“ = de;
 * „TR …“ oder türkische Wörter/Buchstaben („KONSERLER“, „TIYATRO“, „… FILMLERI“, „Yerli“, „Dizi“) = tr.
 */
private val deCat = Regex("(?i)^\\W*(de|ger|deu)\\b|deutsch")
private val trCat = Regex("(?i)^\\W*tr\\b|türk|turk|yerli|dizi|filmleri|konser|tiyatro|sinema")
// türkische Sonderbuchstaben – bewusst OHNE (?i), sonst passt „İ“ auch auf jedes „i“
private val trChars = Regex("[ıİşŞğĞ]")
internal fun vodLanguage(name: String): String? = when {
    deCat.containsMatchIn(name) -> "de"
    trCat.containsMatchIn(name) || trChars.containsMatchIn(name) -> "tr"
    else -> null
}



private fun stockKey(it: VodItem) = it.poster ?: ("tmdb:" + it.name)
/** Playlist/Bereich, deren erste Cover in dieser Sitzung schon vorgeladen wurden */
private val prefetchDone = HashSet<String>()
/** schon versucht (auch erfolglos) – nicht endlos wiederholen; wird je Runde geleert */
private val stockTried = java.util.Collections.synchronizedSet(HashSet<String>())
private fun stockWanted(it: VodItem) =
    (it.poster != null || de.aze.iptv.data.Tmdb.enabled) && stockKey(it) !in stockTried && !de.aze.iptv.data.CoverStore.has(stockKey(it))

private val stockHttp by lazy {
    okhttp3.OkHttpClient.Builder()
        .connectTimeout(6, java.util.concurrent.TimeUnit.SECONDS)
        .readTimeout(10, java.util.concurrent.TimeUnit.SECONDS)
        .build()
}

/** Bild holen, höchstens 3 MB (sonst auslassen) */
private fun stockBytes(url: String): ByteArray? = runCatching {
    stockHttp.newCall(okhttp3.Request.Builder().url(url).build()).execute().use { r ->
        if (!r.isSuccessful) return null
        val input = r.body?.byteStream() ?: return null
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        while (true) {
            val n = input.read(buf); if (n < 0) break
            out.write(buf, 0, n)
            if (out.size() > 3_000_000) return null
        }
        out.toByteArray()
    }
}.getOrNull()

/** ein Cover für den Vorrat: verkleinert vom Bilderdienst, sonst Original vom Anbieter, sonst TMDB */
private suspend fun stockOne(item: VodItem, series: Boolean) {
    val key = stockKey(item)
    item.poster?.let { p ->
        val small = CoverUrls.small(p, 200, 300, force = true)
        for (u in if (small != p) listOf(small, p) else listOf(p)) {
            val b = stockBytes(u) ?: continue
            Steer.quiet()
            if (de.aze.iptv.data.CoverStore.saveFrom(b, key)) return
        }
    }
    if (de.aze.iptv.data.Tmdb.enabled) de.aze.iptv.data.Tmdb.poster(item.name, series)?.let { u ->
        stockBytes(u)?.let { de.aze.iptv.data.CoverStore.saveFrom(it, key) }
    }
}

/**
 * 2 Cover gleichzeitig holen – ohne die Bildbibliothek (kein Zwischenspeicher, kein großes Bild im Speicher).
 * Direkt nach dem Umschalten 15 s Pause, damit der neue Sender in Ruhe anläuft.
 */
private suspend fun stockFetch(@Suppress("UNUSED_PARAMETER") loader: Any?, @Suppress("UNUSED_PARAMETER") ctx: android.content.Context, items: List<VodItem>, series: Boolean) {
    items.forEach { stockTried.add(stockKey(it)) }
    while (System.currentTimeMillis() - CoverUrls.lastZap < 15_000) delay(1_000)
    kotlinx.coroutines.coroutineScope {
        items.chunked(2).forEach { pair ->
            // auch mitten im Block: nach einem Senderwechsel erst wieder 15 s Ruhe für den neuen Sender
            while (System.currentTimeMillis() - CoverUrls.lastZap < 15_000) delay(1_000)
            Steer.quiet()
            pair.map { item -> async { runCatching { stockOne(item, series) } } }.forEach { it.await() }
        }
    }
}

/** Liste, deren Cover alle da (oder versucht) sind */
private var stockDone: List<VodItem>? = null

/** Filme & Serien offen: Cover der offenen Kategorie ab der sichtbaren Stelle holen; true = es gab etwas zu tun */
private suspend fun stockFocus(loader: Any?, ctx: android.content.Context): Boolean {
    val list = CoverUrls.focusList ?: return false
    if (stockDone === list) return false // schon vollständig – nicht alle 2 s jede Datei neu prüfen
    Steer.quiet()
    // die sichtbaren (~12) lädt das Raster selbst – der Vorrat macht direkt dahinter weiter
    val from = (CoverUrls.focusFrom + 12).coerceIn(0, list.size)
    val next = (list.subList(from, list.size).asSequence() + list.subList(0, from).asSequence())
        .filter { stockWanted(it) }.take(4).toList()
    if (next.isEmpty()) { stockDone = list; return false }
    stockFetch(loader, ctx, next, CoverUrls.focusSeries)
    return true
}

/**
 * Cover-Vorrat im Hintergrund auffüllen: alle Cover (bevorzugte Sprache zuerst, ohne ausgeblendete Kategorien)
 * einmal holen und klein speichern. Sind Filme & Serien offen, kommt zuerst die gerade offene Kategorie dran –
 * so hilft der Vorrat auch direkt nach der Installation.
 */
internal suspend fun runCoverStock(app: AppController, ctx: android.content.Context) {
    val loader: Any? = null
    // erst nach dem Start (Sender soll in Ruhe anlaufen) – außer Filme werden gleich geöffnet
    for (i in 0 until 20) { if (CoverUrls.vodOpen) break; delay(1_000) }
    while (true) {
        var fetched = 0
        stockTried.clear()
        for (src in app.vodSources) for (series in listOf(false, true)) {
            val api = runCatching { app.vodProvider(src) }.getOrNull() ?: continue
            val cats = runCatching { if (series) api.seriesCategories() else api.movieCategories() }.getOrNull() ?: continue
            val all = runCatching { api.all(series) }.getOrNull() ?: continue
            val skip = cats.filter {
                app.isVodHidden(src.id, series, it.id) || (app.adultFilter && de.aze.iptv.data.AdultFilter.isAdult(it.name))
            }.map { it.id }.toSet()
            val langOf = cats.associate { it.id to vodLanguage(it.name) }
            val order = if (app.vodLang == 1) listOf("tr", "de") else listOf("de", "tr")
            val visible = all.filter { it.cat !in skip }
            val queue = (order.flatMap { l -> visible.filter { langOf[it.cat] == l } } + visible.filter { langOf[it.cat] !in order })
                .filter { stockWanted(it) }
            var i = 0
            while (i < queue.size) {
                if (de.aze.iptv.data.CoverStore.full) return
                // Filme & Serien offen: erst die offene Kategorie; ist die fertig, kurz warten (nichts anderes bremst dann)
                if (CoverUrls.vodOpen) {
                    if (stockFocus(loader, ctx)) { fetched += 4; continue }
                    delay(2_000); continue
                }
                val chunk = queue.subList(i, minOf(i + 4, queue.size)).filter { stockWanted(it) }
                i += 4
                if (chunk.isEmpty()) continue
                stockFetch(loader, ctx, chunk, series)
                fetched += chunk.size
            }
        }
        qaLog("COVER_STOCK Runde fertig: $fetched neu, ${de.aze.iptv.data.CoverStore.count} im Vorrat")
        // fertig: alle 6 Stunden nach neuen Filmen schauen – offene Kategorien aber weiter sofort bedienen
        val until = System.currentTimeMillis() + 6 * 60 * 60_000L
        while (System.currentTimeMillis() < until) {
            if (!(CoverUrls.vodOpen && stockFocus(loader, ctx))) delay(2_000)
        }
    }
}


/** Erklär-Video aus den Einstellungen abspielen (gleicher Player wie bei Filmen) */
@Composable
internal fun HelpVideoPlayer(app: AppController, url: String, title: String, onExit: () -> Unit) {
    VodPlayer(app, Playing(url, title, "hilfe:$title", 0L), onExit = { _, _ -> onExit() })
}

/**
 * Suche in Filmen bzw. Serien als ganze Seite (Aziz 11.12.): oben das Eingabefeld, darunter gleich die Cover – schon
 * nach dem ersten Buchstaben oder der ersten Zahl, mit jedem Zeichen genauer (Rang wie [de.aze.iptv.data.VodSearch]).
 * OK auf einem Cover öffnet die Details; Zurück von dort landet wieder hier auf demselben Cover, erst ein weiteres
 * Zurück beendet die Suche (dann wieder dort, wo man vorher war).
 */
@kotlin.OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun VodSearchPage(
    app: AppController,
    mem: BrowseMemory,
    kind: String,
    series: Boolean,
    sourceId: String,
    tvLook: Boolean,
    filterKey: Any,
    load: suspend () -> List<VodItem>,
    allowed: (VodItem) -> Boolean,
    onPick: (List<VodItem>, Int) -> Unit,
    onClose: () -> Unit,
    loadOther: (suspend () -> List<VodItem>)? = null,
    allowedOther: (VodItem) -> Boolean = { true },
    otherKind: String = "",
    onOther: (String) -> Unit = {},
) {
    var text by remember { mutableStateOf(mem.searchText) }
    // Treffer im anderen Bereich (Serien bei Filmen und umgekehrt) – nur die Anzahl, als Sprung dorthin
    var otherAll by remember { mutableStateOf<List<VodItem>?>(null) }
    var otherCount by remember { mutableIntStateOf(0) }
    var all by remember { mutableStateOf<List<VodItem>?>(null) }
    var busy by remember { mutableStateOf(false) }
    var hits by remember { mutableStateOf<List<VodItem>?>(if (mem.searchText.isBlank()) emptyList() else null) }
    val field = remember { FocusRequester() }
    val firstHit = remember { FocusRequester() }
    val back = remember { FocusRequester() }
    val restoreIdx = remember { mem.searchIdx }
    val tint = if (series) Tints.Series else Tints.Blue
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val gridState = androidx.compose.foundation.lazy.grid.rememberLazyGridState(initialFirstVisibleItemIndex = restoreIdx.coerceAtLeast(0))
    val cfg = androidx.compose.ui.platform.LocalConfiguration.current
    BackHandler { onClose() }
    LaunchedEffect(Unit) {
        all = runCatching { load() }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrDefault(emptyList())
    }
    LaunchedEffect(text, all, filterKey) {
        mem.searchText = text
        val a = all ?: return@LaunchedEffect
        val q = text.trim()
        if (q.isEmpty()) { hits = emptyList(); busy = false; return@LaunchedEffect }
        busy = true   // die alten Treffer bleiben stehen, bis die neuen da sind
        kotlinx.coroutines.delay(120)   // beim schnellen Tippen nicht jeden Buchstaben einzeln rechnen
        val t0 = System.currentTimeMillis()
        val r = withContext(kotlinx.coroutines.Dispatchers.Default) { de.aze.iptv.data.VodSearch.search(a, q, { it.name }, allowed) }
        hits = r
        busy = false
        if (loadOther != null) {
            if (otherAll == null) otherAll = runCatching { loadOther() }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrDefault(emptyList())
            val o = otherAll.orEmpty()
            otherCount = withContext(kotlinx.coroutines.Dispatchers.Default) { de.aze.iptv.data.VodSearch.search(o, q, { it.name }, allowedOther).size }
        }
        qaLog("VOD_VORSCHLAG „$q“ ${r.size} in ${System.currentTimeMillis() - t0} ms")
        qaLog("VOD_SEARCH „$q“ ${r.size} Treffer (${if (series) "Serien" else "Filme"}, ${a.size} durchsucht) in ${System.currentTimeMillis() - t0} ms")
    }
    // erster Aufruf: gleich ins Eingabefeld; zurück aus den Details: auf das Cover, das offen war
    var restored by remember { mutableStateOf(restoreIdx < 0) }
    LaunchedEffect(Unit) {
        if (restoreIdx >= 0) return@LaunchedEffect
        repeat(12) { withFrameNanos { }; if (runCatching { field.requestFocus() }.isSuccess) return@LaunchedEffect }
    }
    LaunchedEffect(hits) {
        val h = hits ?: return@LaunchedEffect
        if (restored) return@LaunchedEffect
        restored = true
        if (restoreIdx !in h.indices) { runCatching { field.requestFocus() }; return@LaunchedEffect }
        qaLog("VOD_SUCHSEITE wieder ${restoreIdx + 1}")
        runCatching { gridState.scrollToItem(restoreIdx) }
        repeat(12) { withFrameNanos { }; if (runCatching { back.requestFocus() }.isSuccess) return@LaunchedEffect }
    }
    // Tastatur „Suchen“/Enter: Tastatur zu, Markierung auf den ersten Treffer
    fun submit() {
        keyboard?.hide()
        qaLog("VOD_SUCHE_ENTER „${text.trim()}“")
        scope.launch { repeat(12) { withFrameNanos { }; if (runCatching { firstHit.requestFocus() }.isSuccess) return@launch } }
    }
    Column(Modifier.fillMaxSize().glowScreen().padding(horizontal = if (tvLook) 28.dp else 12.dp, vertical = 10.dp)) {
        Row(
            Modifier.fillMaxWidth().qaPos("EINGABE KNOEPFE"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val h = hits
            SearchField(
                value = text,
                onValueChange = { text = it },
                placeholder = "$kind suchen – Titel eintippen",
                tint = tint,
                searching = (all == null || busy) && text.isNotBlank(),
                count = when {
                    text.isBlank() -> ""
                    all == null || h == null -> "sucht …"
                    h.isEmpty() -> "keine Treffer"
                    h.size == 1 -> "1 Treffer"
                    else -> "${"%,d".format(java.util.Locale.GERMANY, h.size)} Treffer"
                },
                onSubmit = { submit() },
                modifier = Modifier.weight(1f).focusRequester(field).qaPos("VOD_SUCHFELD").onPreviewKeyEvent { e ->
                    val enter = e.key == Key.Enter || e.key == Key.NumPadEnter
                    if (enter && e.type == KeyEventType.KeyUp) submit()
                    enter
                },
            )
        }
        if (text.isBlank()) GlyphText(
            Device.hint("▼ zu den Covern · OK = Details · Zurück = Suche beenden", "Cover antippen = Details · Zurück = Suche beenden"),
            color = Palette.TextMuted, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp, bottom = 8.dp, start = 22.dp),
        ) else Row(Modifier.padding(top = 8.dp, bottom = 8.dp, start = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            // wo gesucht wird: dieser Bereich (farbig) und daneben der andere mit seinen Treffern – OK wechselt
            Row(Modifier.background(tint, RoundedCornerShape(20.dp)).padding(horizontal = 16.dp, vertical = 7.dp), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                Text(kind, color = Palette.Ground, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Text("%,d".format(java.util.Locale.GERMANY, hits?.size ?: 0), color = Palette.Ground, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
            if (otherCount > 0) {
                val otherTint = if (series) Tints.Blue else Tints.Series
                Focusable(qaName = "VOD_SUCHE_ANDERE", onClick = { onOther(text.trim()) }) { focused ->
                    Row(
                        Modifier
                            .then(
                                if (focused) Modifier.focusGlow(RoundedCornerShape(20.dp), otherTint)
                                else Modifier.background(otherTint.copy(alpha = 0.18f), RoundedCornerShape(20.dp)).border(1.dp, otherTint.copy(alpha = 0.4f), RoundedCornerShape(20.dp)),
                            )
                            .padding(horizontal = 16.dp, vertical = 7.dp),
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        Text(otherKind, color = Palette.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        Text("${"%,d".format(java.util.Locale.GERMANY, otherCount)}  ›", color = Palette.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
        val h = hits
        when {
            all == null -> LoadingHint("$kind werden geladen …")
            text.isBlank() -> Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                EmptyHint(LineIcon.SEARCH, "Ersten Buchstaben eintippen", "Die passenden Cover erscheinen sofort – in allen Kategorien (ohne ausgeblendete).")
            }
            h == null -> LoadingHint("Suche läuft …")
            h.isEmpty() -> Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                EmptyHint(LineIcon.SEARCH, "Nichts gefunden", "Ausgeblendete Kategorien werden nicht durchsucht.")
            }
            else -> {
                // neue Treffer: oben anfangen (außer gerade aus den Details zurück)
                var shown by remember { mutableStateOf<List<VodItem>?>(null) }
                LaunchedEffect(h) {
                    if (shown != null && shown !== h && gridState.firstVisibleItemIndex > 0) gridState.scrollToItem(0)
                    shown = h
                }
                val defaultScrollSpec = androidx.compose.foundation.gestures.LocalBringIntoViewSpec.current
                val rowTopPx = with(androidx.compose.ui.platform.LocalDensity.current) { 6.dp.toPx() }
                val spec = remember(tvLook, rowTopPx, defaultScrollSpec) {
                    if (!tvLook) defaultScrollSpec
                    else object : androidx.compose.foundation.gestures.BringIntoViewSpec {
                        override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = offset - rowTopPx
                    }
                }
                val cellW = remember(cfg.screenWidthDp) { tvCellWidth(cfg.screenWidthDp) }
                androidx.compose.runtime.CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides spec) {
                    LazyVerticalGrid(
                        state = gridState,
                        columns = if (tvLook) GridCells.FixedSize(cellW.dp) else GridCells.Adaptive(100.dp),
                        horizontalArrangement = Arrangement.spacedBy(if (tvLook) 12.dp else 8.dp),
                        verticalArrangement = Arrangement.spacedBy(if (tvLook) 14.dp else 8.dp),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(top = 6.dp, bottom = 16.dp, start = 4.dp, end = 4.dp),
                        modifier = Modifier.imePadding(),
                    ) {
                        gridItemsIndexed(h, key = { i, it -> "$i|${it.id}" }) { idx, item ->
                            PosterCard(
                                item, number = idx + 1, resumed = !series && app.resumeOf("m:$sourceId:${item.id}") > 0, series = series,
                                tvBar = true,
                                modifier = Modifier
                                    .then(if (idx == 0) Modifier.focusRequester(firstHit) else Modifier)
                                    .then(if (idx == restoreIdx) Modifier.focusRequester(back) else Modifier),
                            ) { onPick(h, idx) }
                        }
                    }
                }
            }
        }
    }
}


/** Vor dem Wechsel in eine andere App (YouTube): großen Speicher freigeben, damit das System uns nicht beendet */
internal fun freeForOtherApp(ctx: android.content.Context) {
    de.aze.iptv.Discovery.releaseNow("andere App")
    runCatching { coil.Coil.imageLoader(ctx).memoryCache?.clear() }
    YtPool.clear("andere App")
    System.gc()
}
