package de.aze.iptv.ui

import androidx.compose.ui.graphics.graphicsLayer

import androidx.compose.ui.focus.focusProperties
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.aze.iptv.AppController
import de.aze.iptv.data.ChannelGroup
import de.aze.iptv.data.GroupSections

/**
 * Schmale Senderliste am linken Rand – das Bild bleibt groß sichtbar.
 *  Oben: Gruppenname mit ◀ ▶, darunter die Sender der Gruppe.
 *  Hoch/Runter: Sender, Links: Gruppen, Rechts: Liste schließen (Programm läuft weiter), Spulen: Gruppe wechseln, OK: umschalten, OK lang: Fenster „Zu Favoriten / Ausblenden“.
 *  Links in der Gruppenübersicht: Menü mit TV, Filme, Serien, Suchen, Einstellungen.
 */
@Composable
fun ChannelOverlay(
    app: AppController,
    onClose: () -> Unit,
    onOpenSettings: () -> Unit,
    onSearch: () -> Unit,
    onVod: (series: Boolean) -> Unit = {},
    onExitApp: () -> Unit = onClose,
    onFootball: (() -> Unit)? = null,
    onSkorText: (() -> Unit)? = null,
    onDiscover: (() -> Unit)? = null,
    startInGroups: Boolean = false,
    // Zähler vom Player: ▲/▼ kam an, aber die Liste hatte keinen Fokus → Fokus in die Liste holen
    focusKick: Int = 0,
    onFocusInside: (Boolean) -> Unit = {},
    /** Startauswahl eingestellt: Zurück aus den Gruppen geht gleich zur Auswahl (kein „Nochmal Zurück = beenden“) */
    onHome: (() -> Unit)? = null,
) {
    // Links in der Senderliste → Gruppen, nochmal Links → Menü (TV, Filme, Serien, Suchen, Einstellungen).
    // Zurück: Senderliste → Gruppen → App beenden.
    var showGroups by remember { mutableStateOf(startInGroups) }
    var showMenu by remember { mutableStateOf(false) }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { qaLog("LIST_CLOSED") } }
    // App erst beim zweiten Zurück beenden (innerhalb von 2,5 s) – ein Druck zu viel schloss sonst ohne Nachfrage
    var exitArmedAt by remember { mutableStateOf(0L) }
    BackHandler {
        when {
            showMenu -> showMenu = false
            showGroups && onHome != null -> { qaLog("START_AUSWAHL zurück (Live-TV)"); onHome() }
            showGroups -> {
                val now = android.os.SystemClock.elapsedRealtime()
                if (now - exitArmedAt < 2_500) onExitApp()
                else { exitArmedAt = now; app.message = "Nochmal Zurück drücken = App beenden" }
            }
            else -> showGroups = true
        }
    }

    val filter = app.playlistFilter
    val multi = app.activeSources.size > 1
    // nur neu rechnen, wenn sich Liste oder Filter ändern (nicht bei jedem Neuzeichnen – große Listen)
    val lineup = app.lineup
    // „Zuletzt gesehen“ (nur wenn eingeschaltet): gleich unter den Favoriten, Sender mit ihren Nummern
    val recentOn = app.recentEnabled
    val recentKeys = app.recentKeys
    val groups = remember(lineup, filter, recentOn, recentKeys) {
        val base = lineup.groups.filter {
            (it.channels.isNotEmpty() || it.isFavorites) && (it.isFavorites || filter == null || it.sourceId == filter)
        }
        if (!recentOn) base
        else {
            val recent = ChannelGroup(RECENT_NAME, isFavorites = false, channels = recentKeys.mapNotNull { lineup.byKey[it] }, isRecent = true)
            val at = base.indexOfFirst { it.isFavorites } + 1
            base.subList(0, at) + recent + base.subList(at, base.size)
        }
    }
    if (groups.isEmpty()) return
    val currentKey = app.current?.channel?.key
    val currentNumber = app.current?.number
    var groupIndex by remember {
        // die Gruppe, aus der man schaut (ein Favorit steht auch in seiner eigenen Gruppe – dann die mit derselben Nummer);
        // nicht „Zuletzt gesehen“ – da steht er ja fast immer drin
        mutableIntStateOf(
            groups.indexOfFirst { g -> !g.isRecent && g.channels.any { it.number == currentNumber && it.channel.key == currentKey } }
                .takeIf { it >= 0 }
                ?: groups.indexOfFirst { g -> !g.isRecent && g.channels.any { it.channel.key == currentKey } }.coerceAtLeast(0),
        )
    }
    var firstOpen by remember { mutableIntStateOf(1) }
    // Gruppen haben sich geändert (sortiert, ausgeblendet, Liste neu geladen): dieselbe Gruppe behalten, nicht dieselbe
    // Nummer (Aziz 23.12.: nach dem Sortieren landete man in einer anderen Gruppe)
    val groupIds = remember(groups) { groups.map { (it.sourceId ?: "") + "|" + it.name + it.isFavorites + it.isRecent } }
    val keptIds = remember { arrayOf(groupIds) }
    val keptId = remember { arrayOfNulls<String>(1) }
    if (keptIds[0] !== groupIds) {
        keptIds[0] = groupIds
        val at = groupIds.indexOf(keptId[0])
        if (at >= 0 && at != groupIndex) groupIndex = at else if (at < 0) groupIndex = groupIndex.coerceIn(0, groups.lastIndex)
    }
    keptId[0] = groupIds.getOrNull(groupIndex)
    /** je Gruppe der zuletzt markierte Sender: ◀ zu den Gruppen und wieder hinein landet auf demselben */
    val lastMarked = remember { HashMap<String, String>() }
    val headFocus = remember { FocusRequester() }
    /** markierte Stelle in der Senderliste (für „2 / 10“ im Kopf) */
    var listPos by remember { mutableIntStateOf(0) }
    // Gruppenübersicht wie bei TiviMate: Playlist-Name als farbige Kopfzeile, zum Auf-/Zuklappen
    val sections = remember(groups, multi, filter, app.sources) {
        val one = filter ?: app.activeSources.singleOrNull()?.id
        GroupSections.build(groups, multi && filter == null, one, app.playlistName(one).let { if (one == null) "Meine Sender" else it })
    }
    val collapsed = app.collapsedPlaylists
    val sourceIds = remember(app.sources) { app.sources.map { it.id } }

    fun switchGroup(delta: Int) {
        // Gruppen zugeklappter Playlists überspringen (außer alles ist zu)
        groupIndex = GroupSections.next(sections, collapsed, groups.size, groupIndex, delta) { groups[it].channels.isNotEmpty() }
    }

    val group = groups[groupIndex.coerceIn(0, groups.lastIndex)]

    // Aziz 05.12.: langes OK auf einer Gruppe → Fenster (Gruppe ausblenden, sortieren, Gruppe sperren)
    // Aziz 07.12.: „Gruppe ausblenden“ blendet genau diese Gruppe aus – nach Rückfrage „Wirklich ausblenden?“ mit dem
    // Weg zum Wiedereinblenden (Einstellungen → Live-TV → Ausgeblendete Sender & Gruppen)
    var groupActionFor by remember { mutableStateOf<Int?>(null) }
    var hideGroupAsk by remember { mutableStateOf<Pair<String, String>?>(null) } // Schlüssel, Name
    val gaIdx = groupActionFor
    val gaGroup = gaIdx?.let { groups.getOrNull(it) }
    if (gaIdx != null && gaGroup == null) groupActionFor = null
    hideGroupAsk?.let { (key, name) ->
        HideConfirm(
            kind = "Gruppe", name = name,
            what = "Die Gruppe verschwindet mit allen Sendern aus der Senderliste. Beim Umschalten wird sie übersprungen.",
            where = de.aze.iptv.SHOW_AGAIN_LIVE,
            onYes = {
                hideGroupAsk = null
                // wie die Einstellungen mit PIN geschützt, wenn die PIN-Abfrage an ist
                if (app.pinEnabled) app.askPin("Gruppe ausblenden", "Mit PIN geschützt wie die Einstellungen") { app.hideGroup(key, name) }
                else app.hideGroup(key, name)
            },
            onNo = { hideGroupAsk = null },
        )
    }
    gaGroup?.let { g ->
        val hideKey = app.groupLockKey(g)
        GroupActions(
            name = groupLabel(g),
            count = g.channels.size,
            lockable = hideKey != null,
            locked = app.isGroupLocked(g),
            onHide = if (hideKey == null) null else ({
                groupActionFor = null
                hideGroupAsk = hideKey to groupLabel(g)
            }),
            onSort = {
                groupActionFor = null
                val at = app.groupLockKey(g) ?: ""
                if (app.pinEnabled) app.askPin("Gruppen sortieren", "Mit PIN geschützt wie die Einstellungen") { app.listEditorAt = at }
                else app.listEditorAt = at
            },
            onLock = { groupActionFor = null; app.toggleGroupLock(g) },
            onDismiss = { groupActionFor = null },
        )
    }

    // Tablet/Handy: nach rechts wischen = eine Ebene weiter (Sender → Gruppen → Menü), nach links = zurück
    val fit = rememberFit()
    // hochkant: das Bild steht oben, die Liste darunter; aufs Bild tippen schließt sie
    if (fit.upright) Box(Modifier.fillMaxWidth().height(fit.videoH).clickable(interactionSource = null, indication = null, onClick = onClose))
    Row(
        modifier = Modifier
            .fillMaxSize()
            .padding(top = if (fit.upright) fit.videoH else 0.dp)
            .glideIn()
            .onFocusChanged { onFocusInside(it.hasFocus) }
            .pointerInput(Unit) {
                var dx = 0f
                detectHorizontalDragGestures(
                    onDragStart = { dx = 0f },
                    onHorizontalDrag = { change, amount -> dx += amount; change.consume() },
                    onDragEnd = {
                        val limit = 60.dp.toPx()
                        when {
                            dx > limit -> if (!showGroups) showGroups = true else if (!showMenu) showMenu = true
                            dx < -limit -> when {
                                showMenu -> showMenu = false
                                showGroups -> showGroups = false
                                else -> onClose()
                            }
                        }
                    },
                )
            },
    ) {
        if (showMenu) {
            SideMenu(
                // Aziz 16.12.: „Playlist: Alle“ weg – die Playlists klappt man jetzt in der Gruppenliste auf und zu
                multi = false,
                floating = true,
                room = if (fit.upright) fit.h - fit.videoH.value.toInt() else null,
                wide = fit.upright && fit.slim,
                onClose = onClose,
                playlistLabel = app.playlistName(filter),
                onTv = { showMenu = false },
                onVod = onVod,
                onSearch = onSearch,
                onSettings = onOpenSettings,
                onPlaylist = {
                    app.nextPlaylistFilter()
                    groupIndex = 0
                },
                onRight = { showMenu = false },
                onFootball = onFootball,
                onSkorText = onSkorText,
                onDiscover = onDiscover,
                onQuit = onExitApp,
            )
        }
        // Handy hochkant (seit 02.12. dreht das Handy mit): Liste breiter, sonst blieben für die Namen nur ~150 dp
        val olCfg = androidx.compose.ui.platform.LocalConfiguration.current
        val edge = if (olCfg.screenHeightDp < 480) 5.dp else 10.dp
        val portraitList = Device.portraitLayouts && olCfg.screenWidthDp < 600 && olCfg.screenHeightDp > olCfg.screenWidthDp
        if (!(showMenu && fit.upright && fit.slim)) Column(
            modifier = Modifier
                .fillMaxHeight()
                .then(if (fit.upright) Modifier.weight(1f).padding(end = 10.dp) else if (portraitList) Modifier.fillMaxWidth(if (showMenu) 1f else 0.8f) else Modifier.widthIn(min = 262.dp).fillMaxWidth(0.30f))
                // Aziz 22.12.: schwebende, runde Fläche – Sender und Gruppen gleich
                .padding(start = 10.dp, top = edge, bottom = edge)
                .floatPanel()
                .padding(horizontal = 10.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            if (showGroups) {
                Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 4.dp, top = 4.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Gruppen", color = Palette.Text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    CountPill("${groups.size}")
                    if (Device.isTouch) { Spacer(Modifier.width(6.dp)); RoundTouch(LineIcon.MENU, "☰ Menü") { showMenu = true }; CloseX(onClick = onClose) }
                }
                val rows = GroupSections.rows(sections, collapsed)
                // Ziel für den Fokus: die gewählte Gruppe – ist ihre Playlist zugeklappt, deren Kopfzeile
                val groupSection = GroupSections.sectionOf(sections, groupIndex)?.id
                val targetRow = rows.indexOfFirst { it is GroupSections.Row.Item && it.index == groupIndex }.takeIf { it >= 0 }
                    ?: rows.indexOfFirst { it is GroupSections.Row.Header && it.section.id == groupSection }.coerceAtLeast(0)
                val gState = rememberLazyListState(initialFirstVisibleItemIndex = (targetRow - 5).coerceAtLeast(0))
                val gFirst = remember { FocusRequester() }
                LaunchedEffect(focusKick) {
                    if (focusKick > 0) {
                        // gewählte Gruppe erst ins Bild holen – außerhalb des Bildes lässt sie sich nicht markieren
                        if (gState.layoutInfo.visibleItemsInfo.none { it.index == targetRow }) gState.scrollToItem((targetRow - 5).coerceAtLeast(0))
                        withFrameNanos { }
                        withFrameNanos { }
                        runCatching { gFirst.requestFocus() }
                        qaLog("GROUP_KICK $focusKick")
                    }
                }
                // Rundlauf (Aziz 10.12.): ▲ ganz oben (erste Playlist-Kopfzeile) → ganz unten, ▼ ganz unten → ganz oben
                var gFocusRow by remember { mutableIntStateOf(-1) }
                val gTop = remember { FocusRequester() }
                val gBottom = remember { FocusRequester() }
                val gScope = androidx.compose.runtime.rememberCoroutineScope()
                fun gWrap(toEnd: Boolean) {
                    gScope.launch {
                        gState.scrollToItem(if (toEnd) rows.lastIndex else 0)
                        withFrameNanos { }
                        withFrameNanos { }
                        val row = if (toEnd) rows.lastIndex else 0
                        runCatching { (if (row == targetRow) gFirst else if (toEnd) gBottom else gTop).requestFocus() }
                        qaLog("GRUPPEN_RUNDLAUF ${if (toEnd) "unten" else "oben"}")
                    }
                }
                LazyColumn(
                    state = gState,
                    verticalArrangement = Arrangement.spacedBy(1.dp),
                    modifier = Modifier.onPreviewKeyEvent { e ->
                        if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        // gehaltene Taste läuft nicht über den Rand (sonst springt man beim Scrollen ungewollt)
                        val first = e.nativeKeyEvent.repeatCount == 0
                        when {
                            e.key == Key.DirectionLeft -> { showMenu = true; true }
                            e.key == Key.DirectionUp && first && gFocusRow == 0 && rows.size > 1 -> { gWrap(true); true }
                            e.key == Key.DirectionDown && first && gFocusRow == rows.lastIndex && rows.size > 1 -> { gWrap(false); true }
                            else -> false
                        }
                    },
                ) {
                    itemsIndexed(rows, key = { _, r ->
                        when (r) {
                            is GroupSections.Row.Header -> "h:" + r.section.id
                            is GroupSections.Row.Item -> "g:" + r.index
                        }
                    }) { ri, r ->
                        val rowReq = remember { FocusRequester() }
                        if (r is GroupSections.Row.Header) {
                            PlaylistHeader(
                                title = r.section.title,
                                collapsed = r.collapsed,
                                groupCount = r.section.groups.size,
                                first = ri == 0,
                                tint = PlaylistTint.of(r.section.id, sourceIds),
                                modifier = Modifier.focusRequester(rowAnchor(ri, rows.lastIndex, targetRow, gFirst, gTop, gBottom, rowReq))
                                    .onFocusChanged { if (it.hasFocus) gFocusRow = ri },
                                onClick = {
                                    app.togglePlaylistCollapsed(r.section.id)
                                    qaLog("PLAYLIST_${if (r.collapsed) "AUF" else "ZU"} ${r.section.title}")
                                },
                            )
                            return@itemsIndexed
                        }
                        val i = (r as GroupSections.Row.Item).index
                        val g = groups[i]
                        Focusable(
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusRequester(rowAnchor(ri, rows.lastIndex, targetRow, gFirst, gTop, gBottom, rowReq))
                                .onFocusChanged { if (it.hasFocus) gFocusRow = ri }
                                .onPreviewKeyEvent { e ->
                                    if (e.type == KeyEventType.KeyDown && e.key == Key.DirectionRight) {
                                        groupIndex = i; showGroups = false; true
                                    } else false
                                },
                            qaName = "G " + g.name,
                            onClick = {
                                groupIndex = i
                                showGroups = false
                            },
                            // Aziz 05.12.: langes OK auf einer Gruppe = Fenster mit Ausblenden, Sortieren, Sperren
                            onLongClick = { groupActionFor = i },
                        ) { focused ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(40.dp + Device.touchPad)
                                    // dieselbe Markierung wie in der Senderliste (Aziz 22.12.; vorher rot)
                                    .rowFocus(focused, i == groupIndex, RoundedCornerShape(Palette.radius + 2.dp))
                                    .padding(horizontal = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                GroupTile(g.name, g.isFavorites, g.isRecent, focused)
                                Column(modifier = Modifier.weight(1f).padding(start = 10.dp)) {
                                    GlyphText(
                                        g.name,
                                        color = if (focused) Palette.OnFocus else Palette.TextSoft,
                                        fontSize = 15.sp, fontWeight = if (focused) FontWeight.SemiBold else FontWeight.Normal,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                if (app.isGroupLocked(g)) LineIconView(LineIcon.LOCK, if (focused) Palette.OnFocus else Palette.TextMuted, size = 15.dp, weight = 2f, modifier = Modifier.padding(end = 6.dp))
                                Text(if (g.isRecent) "${g.channels.size}" else g.range, color = if (focused) Palette.OnFocus else Palette.TextMuted, fontSize = 13.sp)
                            }
                        }
                    }
                }
                // Fokus auf die Gruppen – auch wenn man aus dem Menü (Rechts) zurückkommt
                LaunchedEffect(showMenu) {
                    if (!showMenu) {
                        withFrameNanos { }
                        runCatching { gFirst.requestFocus() }
                    }
                    firstOpen = 0
                }
            } else {
            // Gruppenkopf: ◀ Name ▶
            Focusable(
                // Mit der Fernbedienung nur erreichbar, wenn die Gruppe leer ist (sonst landete ▲ hier und OK wechselte die Gruppe)
                modifier = Modifier.fillMaxWidth().focusRequester(headFocus)
                    .focusProperties { canFocus = group.channels.isEmpty() },
                onClick = { switchGroup(+1) },
                onFocus = { qaLog("LIST_HEAD_FOCUS") },
            ) { focused ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(if (Device.isTouch) 48.dp else 34.dp)
                        .background(if (focused) Palette.Raised else Palette.PanelDark.copy(alpha = 0f), RoundedCornerShape(8.dp))
                        .padding(horizontal = if (Device.isTouch) 0.dp else 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                    if (Device.isTouch) {
                        // Touch: eigene Flächen – ☰ Gruppen, ◀ zurück, ▶ weiter (vorher wechselte jedes Antippen nur vorwärts)
                        TouchHeadButton("☰") { showGroups = true }
                        TouchHeadButton("◀") { switchGroup(-1) }
                    } else GlyphText("◀", color = Palette.TextMuted, fontSize = 12.sp)
                    Column(modifier = Modifier.weight(1f, fill = false).padding(horizontal = if (Device.isTouch) 0.dp else 8.dp)) {
                        GlyphText(
                            groupLabel(group),
                            color = Palette.Text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        if (multi && filter == null && group.sourceName != null) {
                            Text(group.sourceName, color = Palette.TextMuted, fontSize = 12.sp, maxLines = 1)
                        }
                    }
                    if (Device.isTouch) { TouchHeadButton("▶") { switchGroup(+1) }; if (portraitList || fit.upright) { Spacer(Modifier.weight(1f)); CloseX(onClick = onClose) } }
                    else GlyphText("▶", color = Palette.TextMuted, fontSize = 12.sp)
                    }
                    // eigener kleiner Baustein: beim Blättern wird nur diese Zahl neu gezeichnet, nicht der ganze Kopf
                    // (Handy hochkant: kein Platz – dort blieb vom Gruppennamen nur „Vi…“)
                    if (group.channels.isNotEmpty() && !portraitList && !(Device.isTouch && olCfg.screenWidthDp < 600)) ListPos({ listPos }, group.channels.size)
                }
            }
            Spacer(Modifier.height(4.dp))

            if (group.channels.isEmpty()) {
                if (group.isRecent) EmptyHint(
                    LineIcon.RECENT, "Noch leer", "Sender, auf denen du mindestens ${app.recentSeconds} Sekunden bleibst, erscheinen hier.", compact = true,
                ) else EmptyHint(
                    LineIcon.STAR, "Noch keine Favoriten",
                    Device.hint(
                        "In einer Gruppe auf einem Sender OK lang drücken → „Zu Favoriten hinzufügen“.",
                        "In einer Gruppe lange auf einen Sender tippen → „Zu Favoriten hinzufügen“.",
                    ),
                    compact = true,
                )
                LaunchedEffect(Unit) {
                    withFrameNanos { }
                    runCatching { headFocus.requestFocus() }
                    firstOpen = 0
                }
            } else {
                key(groupIndex) {
                    val start = remember {
                        val key = lastMarked[groupIds.getOrNull(groupIndex)] ?: currentKey.takeIf { firstOpen == 1 }
                        if (key == null) 0 else group.channels.indexOfFirst { it.channel.key == key }.coerceAtLeast(0)
                    }
                    val listState = rememberLazyListState(initialFirstVisibleItemIndex = (start - 5).coerceAtLeast(0))
                    val first = remember { FocusRequester() }
                    // Rundlauf: ▲ beim ersten Sender → letzter, ▼ beim letzten → erster (nie in die Gruppen-Kopfzeile)
                    val wrapScope = androidx.compose.runtime.rememberCoroutineScope()
                    val wrapReq = remember { FocusRequester() }
                    var focusedIdx by remember { mutableIntStateOf(start) }
                    LaunchedEffect(Unit) { listPos = start }
                    var wrapTo by remember { mutableStateOf<Int?>(null) }
                    val lastIdx = group.channels.size - 1
                    // „Zuletzt gesehen“: zwei Knöpfe über den Sendern (▲ vom ersten Sender), Rückfrage vor dem Ausführen
                    val recentBtn = remember { FocusRequester() }
                    var ask by remember { mutableStateOf(0) } // 1 = zu Favoriten, 2 = leeren
                    // Langes OK auf einem Sender (Aziz 03.12.): erst ein kleines Fenster – Favorit oben, darunter Ausblenden
                    var actionFor by remember { mutableStateOf<Pair<de.aze.iptv.data.NumberedChannel, Int>?>(null) }
                    var hideAsk by remember { mutableStateOf<Pair<de.aze.iptv.data.NumberedChannel, Int>?>(null) }
                    // nach Ausblenden/Entfernen verschwindet die Zeile: Markierung danach auf den Nachbarn
                    var refocus by remember { mutableStateOf<Pair<Int, Int>?>(null) } // Stelle, Anzahl vorher
                    if (group.isRecent) {
                        RecentButtons(
                            app = app,
                            focus = recentBtn,
                            onFavorites = { ask = 1 },
                            onClear = { ask = 2 },
                            onLeft = { showGroups = true },
                        )
                        when (ask) {
                            1 -> ConfirmDialog(
                                "Alle zu Favoriten hinzufügen?",
                                "Die ${group.channels.size} Sender kommen hinten an die Favoriten. Sender, die schon Favorit sind, werden übersprungen.",
                                "Hinzufügen", danger = false,
                                onYes = { ask = 0; app.recentToFavorites() }, onNo = { ask = 0 },
                            )
                            2 -> ConfirmDialog(
                                "„Zuletzt gesehen“ leeren?", "Alle ${group.channels.size} Sender werden aus dieser Liste entfernt (Favoriten bleiben).", "Leeren",
                                onYes = { ask = 0; app.clearRecent() }, onNo = { ask = 0 },
                            )
                        }
                    }
                    // Aziz 07.12.: vor dem Ausblenden fragen – mit dem Weg zum Wiedereinblenden
                    hideAsk?.let { (nc, index) ->
                        HideConfirm(
                            kind = "Sender", name = nc.channel.name,
                            what = "Der Sender verschwindet aus der Gruppe „${groupLabel(group)}“. Beim Umschalten wird er übersprungen.",
                            where = de.aze.iptv.SHOW_AGAIN_LIVE,
                            onYes = {
                                hideAsk = null
                                val doHide = { app.hideChannel(nc.channel); refocus = index to group.channels.size }
                                if (app.pinEnabled) app.askPin("Sender ausblenden", "Mit PIN geschützt wie die Einstellungen") { doHide() }
                                else doHide()
                            },
                            onNo = { hideAsk = null },
                        )
                    }
                    actionFor?.let { (nc, index) ->
                        ChannelActions(
                            nc = nc,
                            groupName = groupLabel(group),
                            inFavoritesGroup = group.isFavorites,
                            onFavorite = {
                                actionFor = null
                                app.toggleFavorite(nc.channel)
                                // aus der Favoriten-Gruppe entfernt → Zeile weg
                                if (group.isFavorites) refocus = index to group.channels.size
                            },
                            onRemoveRecent = if (group.isRecent) ({
                                actionFor = null
                                app.removeRecent(nc.channel)
                                refocus = index to group.channels.size
                            }) else null,
                            // Verschieben wie „Gruppen sortieren“ (Aziz 05.12.): Liste geht mit diesem Sender aufgenommen auf;
                            // in den Favoriten die Reihenfolge der Favoriten, in „Zuletzt gesehen“ nicht (dort zählt die Zeit)
                            onMove = if (group.isRecent) null else ({
                                actionFor = null
                                val at = if (group.isFavorites) FavoritesEditTarget.KEY else app.groupLockKey(nc.channel)
                                val open = { app.listEditorPick = nc.channel.key; app.listEditorAt = at }
                                if (app.pinEnabled) app.askPin("Sender verschieben", "Mit PIN geschützt wie die Einstellungen") { open() }
                                else open()
                            }),
                            onHide = if (group.isFavorites) null else ({
                                actionFor = null
                                hideAsk = nc to index
                            }),
                            locked = app.isChannelLocked(nc.channel),
                            onLock = { actionFor = null; app.toggleChannelLock(nc.channel) },
                            onSearch = { actionFor = null; onSearch() },
                            onDismiss = { actionFor = null },
                        )
                    }
                    fun wrap(target: Int) {
                        qaLog("LIST_WRAP $target")
                        wrapTo = target
                        wrapScope.launch {
                            listState.scrollToItem((target - 5).coerceAtLeast(0))
                            withFrameNanos { }
                            withFrameNanos { }
                            runCatching { wrapReq.requestFocus() }
                        }
                    }
                    LazyColumn(
                        state = listState,
                        verticalArrangement = Arrangement.spacedBy(1.dp),
                        modifier = Modifier
                            .onFocusChanged { qaLog("LIST_FOCUS has=${it.hasFocus}") }
                            .onPreviewKeyEvent { e ->
                            if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                            when (e.key) {
                                // Messpunkt für den Emulator-Test (welcher Sender hat den Fokus, wenn ▲/▼ ankommt)
                                Key.DirectionUp, Key.DirectionDown -> { qaLog("LIST_KEY ${if (e.key == Key.DirectionUp) "up" else "down"} idx=$focusedIdx/$lastIdx"); false }
                                Key.DirectionLeft -> { showGroups = true; true }
                                // Rechts in der Senderliste: Liste schließen, das laufende Programm läuft weiter
                                Key.DirectionRight -> { onClose(); true }
                                Key.MediaFastForward -> { switchGroup(+1); true }
                                Key.MediaRewind -> { switchGroup(-1); true }
                                else -> false
                            }
                        },
                    ) {
                        itemsIndexed(group.channels, key = { _, nc -> nc.channel.key }) { index, nc ->
                            val playing = nc.channel.key == currentKey
                            Focusable(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .then(if (index == start) Modifier.focusRequester(first) else Modifier)
                                    .then(if (index == wrapTo) Modifier.focusRequester(wrapReq) else Modifier)
                                    // Rundlauf direkt am Sender: ▲ beim ersten → letzter, ▼ beim letzten → erster
                                    .onPreviewKeyEvent { e ->
                                        if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                        if (group.isRecent) {
                                            // ☰ (Menü-Taste): Sender aus „Zuletzt gesehen“ entfernen, Markierung bleibt in der Nähe
                                            if (e.key == Key.Menu) {
                                                app.removeRecent(nc.channel)
                                                if (lastIdx > 0) wrap(index.coerceAtMost(lastIdx - 1))
                                                return@onPreviewKeyEvent true
                                            }
                                            if (e.key == Key.DirectionUp && index == 0) {
                                                runCatching { recentBtn.requestFocus() }
                                                return@onPreviewKeyEvent true
                                            }
                                        }
                                        if (lastIdx <= 0) return@onPreviewKeyEvent false
                                        when {
                                            e.key == Key.DirectionUp && index == 0 -> { wrap(lastIdx); true }
                                            e.key == Key.DirectionDown && index == lastIdx -> { wrap(0); true }
                                            else -> false
                                        }
                                    },
                                onFocus = { focusedIdx = index; listPos = index; groupIds.getOrNull(groupIndex)?.let { g -> lastMarked[g] = nc.channel.key }; qaLog("LIST_ITEM_FOCUS $index") },
                                qaName = "C " + nc.channel.name,
                                onClick = {
                                    // merkt sich die Liste fürs Zappen (Favoriten / „Zuletzt gesehen“ / normal)
                                    app.playFrom(nc, group)
                                    onClose()
                                },
                                // OK lang bzw. lange antippen: Fenster mit „Zu Favoriten“ / „Ausblenden“ (Aziz 03.12. –
                                // vorher kam der Sender sofort in die Favoriten)
                                onLongClick = { actionFor = nc to index },
                            ) { focused ->
                                // Sendung nur einmal je Minute nachschlagen, nicht bei jeder Bewegung der Markierung
                                val prog = remember(nc.channel, app.epg, System.currentTimeMillis() / 60_000L) { app.epg.now(nc.channel) }
                                // Fokus: leicht größer, Akzent-Rahmen, zarter Verlauf (nur Zeichnen – kostet kaum Leistung)
                                val sc by androidx.compose.animation.core.animateFloatAsState(if (focused) Palette.style.rowScale else 1f, androidx.compose.animation.core.tween(120), label = "fs")
                                val shape = RoundedCornerShape(Palette.radius + 2.dp)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height((if (prog != null) 48.dp else 40.dp) + Device.touchPad)
                                        .graphicsLayer { scaleX = sc; scaleY = sc }
                                        .rowFocus(focused, playing, shape)
                                        .padding(horizontal = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    NumberTile(nc.number, focused, playing)
                                    Spacer(Modifier.width(10.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            nc.channel.name,
                                            color = if (focused || playing) Palette.Text else Palette.TextSoft,
                                            fontSize = 16.sp,
                                            // etwas schmaler (Aziz 30.11.): mehr vom Namen passt in die Zeile
                                            fontFamily = ChannelFont,
                                            fontWeight = if (focused) FontWeight.SemiBold else FontWeight.Normal,
                                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                                        )
                                        // Laufende Sendung (EPG) klein darunter, mit dünnem Fortschrittsbalken
                                        if (prog != null) {
                                            Text(
                                                prog.title,
                                                color = if (focused) Palette.TextSoft else Palette.EpgText,
                                                fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                            )
                                            Box(Modifier.fillMaxWidth().height(3.dp).background(Palette.Line, RoundedCornerShape(2.dp))) {
                                                Box(
                                                    Modifier.fillMaxWidth(prog.progress(System.currentTimeMillis())).height(3.dp)
                                                        .background(Palette.ProgressBrush, RoundedCornerShape(2.dp)),
                                                )
                                            }
                                        }
                                    }
                                    if (app.isLocked(nc.channel)) LineIconView(LineIcon.LOCK, if (focused) Palette.Text else Palette.TextMuted, size = 15.dp, weight = 2f, modifier = Modifier.padding(end = 4.dp))
                                    if (nc.favorite) GlyphText("★", color = Palette.Highlight, fontSize = 12.sp)
                                    if (playing) PlayingBars(focused, Modifier.padding(start = 8.dp, end = 2.dp))
                                }
                            }
                        }
                    }
                    LaunchedEffect(group.channels, refocus) {
                        val (at, before) = refocus ?: return@LaunchedEffect
                        if (group.channels.isEmpty()) { refocus = null; return@LaunchedEffect }
                        // erst wenn die Zeile wirklich weg ist (die Liste wird im Hintergrund neu gebaut)
                        if (group.channels.size >= before) return@LaunchedEffect
                        refocus = null
                        wrap(at.coerceAtMost(group.channels.size - 1))
                    }
                    LaunchedEffect(focusKick) {
                        if (focusKick > 0) {
                            // Fokus zurückholen: auf den zuletzt markierten Sender (nicht auf Zeile 1 – die ist weiter
                            // unten in der Liste gar nicht sichtbar, dann blieben ▲▼ wirkungslos)
                            val target = focusedIdx.coerceIn(0, lastIdx.coerceAtLeast(0))
                            wrapTo = target
                            if (listState.layoutInfo.visibleItemsInfo.none { it.index == target }) listState.scrollToItem((target - 5).coerceAtLeast(0))
                            withFrameNanos { }
                            withFrameNanos { }
                            runCatching { wrapReq.requestFocus() }
                            qaLog("LIST_KICK $focusKick")
                            return@LaunchedEffect
                        }
                    }
                    LaunchedEffect(Unit) {
                        withFrameNanos { }
                        val ok = runCatching { first.requestFocus() }.isSuccess
                        qaLog("LIST_OPEN ${group.name} start=$start von ${group.channels.size} fokus=$ok")
                        firstOpen = 0
                    }
                }
            }
            }
        }
        // Rest bleibt Bild; Tippen schließt die Liste.
        if (!fit.upright) Box(modifier = Modifier.weight(1f).fillMaxHeight().clickable(onClick = onClose)) {
            if (app.loading) {
                Text(
                    "Senderliste wird aktualisiert …",
                    color = Palette.TextSoft, fontSize = 13.sp,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(16.dp)
                        .background(Palette.Ground.copy(alpha = 0.85f), RoundedCornerShape(6.dp))
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
        }
    }
}

/**
 * Kopfzeile einer Playlist in der Gruppenübersicht (wie TiviMate): Name farbig, rechts ▲ (offen) / ▼ (zu).
 * OK bzw. Antippen klappt die Gruppen darunter zu oder wieder auf.
 */
@Composable
private fun PlaylistHeader(
    title: String,
    collapsed: Boolean,
    groupCount: Int,
    first: Boolean,
    tint: androidx.compose.ui.graphics.Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    // Aziz 03.12.: jede Playlist mit eigener ruhiger Farbe (Streifen links) und etwas Abstand zur vorigen –
    // dezent, aber man sieht sofort, wo ein anderer Anbieter anfängt; Schrift nicht mehr fett
    Focusable(
        modifier = modifier.fillMaxWidth().padding(top = if (first) 0.dp else 14.dp),
        qaName = "P " + title,
        onClick = onClick,
    ) { focused ->
        PlaylistHeadRow(
            title = title,
            detail = "$groupCount ${if (groupCount == 1) "Gruppe" else "Gruppen"}",
            arrow = if (collapsed) "▼" else "▲",
            tint = tint,
            focused = focused,
        )
    }
}

/**
 * Langes OK auf einem Sender (Aziz 03.12.): kleines Fenster statt sofort Favorit. Oben „Zu Favoriten hinzufügen“
 * (bzw. „Aus Favoriten entfernen“), darunter „Ausblenden“ – der Sender verschwindet aus seiner Kategorie; wieder
 * einblenden geht in den Einstellungen (Senderliste verwalten, mit PIN). In „Zuletzt gesehen“ zusätzlich „Entfernen“.
 */
@Composable
private fun ChannelActions(
    nc: de.aze.iptv.data.NumberedChannel,
    groupName: String,
    inFavoritesGroup: Boolean,
    onFavorite: () -> Unit,
    onRemoveRecent: (() -> Unit)?,
    onMove: (() -> Unit)?,
    onHide: (() -> Unit)?,
    locked: Boolean,
    onLock: () -> Unit,
    onSearch: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        qaLog("SENDER_MENUE ${nc.channel.name}")
        withFrameNanos { }
        runCatching { first.requestFocus() }
    }
    // Startauswahl-Look (Aziz 07.12.): Karte mit Farbschimmer
    GlowDialog(tint = Tints.Live, onDismiss = { qaLog("SENDER_MENUE zu"); onDismiss() }, minWidth = 320.dp, maxWidth = 460.dp, spacing = 8.dp) {
        run {
            WindowHeader(LineIcon.TV, Tints.Live, nc.channel.name, sub = "Nr. ${nc.number} · $groupName")
            ActionRow(
                if (nc.favorite || inFavoritesGroup) "Aus Favoriten entfernen" else "Zu Favoriten hinzufügen",
                LineIcon.STAR, Modifier.focusRequester(first), onFavorite,
            )
            if (onRemoveRecent != null) ActionRow("Aus „Zuletzt gesehen“ entfernen", LineIcon.RECENT, onClick = onRemoveRecent)
            if (onMove != null) ActionRow(if (inFavoritesGroup) "In den Favoriten verschieben …" else "Verschieben …", LineIcon.SLIDERS, onClick = onMove)
            if (onHide != null) ActionRow("Ausblenden", LineIcon.EYE_OFF, onClick = onHide)
            ActionRow(if (locked) "Sperre aufheben (PIN)" else "Mit PIN sperren", LineIcon.LOCK, onClick = onLock)
            // Aziz 13.12.: Sender suchen auch hier
            if (onSearch != null) ActionRow("Sender suchen …", LineIcon.SEARCH, onClick = onSearch)
            ActionRow("Abbrechen", LineIcon.CLOSE, onClick = onDismiss)
            if (onHide != null) {
                Text(
                    "Ausgeblendete Sender wieder einblenden: ${de.aze.iptv.SHOW_AGAIN_LIVE}",
                    color = Palette.TextMuted, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp),
                )
            }
        }
    }
}

/** Fenster bei langem OK auf einer Gruppe (Aziz 05.12.) */
@Composable
private fun GroupActions(
    name: String,
    count: Int,
    lockable: Boolean,
    locked: Boolean,
    onHide: (() -> Unit)?,
    onSort: () -> Unit,
    onLock: () -> Unit,
    onDismiss: () -> Unit,
) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        qaLog("GRUPPEN_MENUE $name")
        withFrameNanos { }
        runCatching { first.requestFocus() }
    }
    // Startauswahl-Look (Aziz 07.12.): Karte mit Farbschimmer
    GlowDialog(tint = Tints.Sky, onDismiss = { qaLog("GRUPPEN_MENUE zu"); onDismiss() }, minWidth = 320.dp, maxWidth = 460.dp, spacing = 8.dp) {
        run {
            WindowHeader(LineIcon.PLAYLIST, Tints.Sky, name, sub = if (count == 1) "1 Sender" else "$count Sender", kicker = "Gruppe")
            if (onHide != null) ActionRow("Gruppe ausblenden", LineIcon.EYE_OFF, Modifier.focusRequester(first), onHide)
            ActionRow("Gruppen sortieren …", LineIcon.SLIDERS, if (onHide == null) Modifier.focusRequester(first) else Modifier, onClick = onSort)
            if (lockable) ActionRow(if (locked) "Sperre aufheben (PIN)" else "Gruppe mit PIN sperren", LineIcon.LOCK, onClick = onLock)
            ActionRow("Abbrechen", LineIcon.CLOSE, onClick = onDismiss)
            Text(
                "Gesperrte Sender und Gruppen laufen erst nach Eingabe der PIN; Programm ± überspringt sie.",
                color = Palette.TextMuted, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp),
            )
        }
    }
}

/** Eintrag im Sender-/Gruppen-Fenster: Karte mit Symbol im Farbkreis (Aziz 08.12.: Fenster im neuen Look) */
@Composable
private fun ActionRow(label: String, icon: LineIcon, modifier: Modifier = Modifier, onClick: () -> Unit) {
    WindowAction(label, icon, actionTint(icon, Palette.Accent), modifier, qaName = "A $label", onClick = onClick)
}

@Composable
private fun SmallButton(label: String, onClick: () -> Unit) {
    Focusable(onClick = onClick) { focused ->
        Text(
            label,
            color = if (focused) Palette.OnFocus else Palette.TextSoft,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            modifier = Modifier
                .then(if (focused) Modifier.focusGlow(RoundedCornerShape(6.dp)) else Modifier.background(Palette.Raised, RoundedCornerShape(6.dp)))
                .padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}

/** Schmales Menü links: TV, Filme, Serien, Suchen, Einstellungen. */
@Composable
internal fun SideMenu(
    multi: Boolean,
    playlistLabel: String,
    onTv: () -> Unit,
    onVod: (series: Boolean) -> Unit,
    onSearch: () -> Unit,
    onSettings: () -> Unit,
    onPlaylist: () -> Unit,
    onRight: () -> Unit,
    onFootball: (() -> Unit)? = null,
    onQuit: (() -> Unit)? = null,
    onSkorText: (() -> Unit)? = null,
    /** in Filme/Serien „Filme suchen“ bzw. „Serien suchen“ (sucht dort nur in Filmen bzw. Serien) */
    searchLabel: String = "Suchen",
    /** Entdecken (Themensuche) – im Menü beim Fernsehen und in Filme/Serien (Aziz 16.12.) */
    onDiscover: (() -> Unit)? = null,
    /** über dem laufenden Bild: schwebende, runde Fläche wie Senderliste und Gruppen (Aziz 22.12.) */
    floating: Boolean = false,
    /** Höhe, die da ist (dp), wenn es nicht der ganze Bildschirm ist */
    room: Int? = null,
    /** Handy hochkant: über die ganze Breite statt als schmale Leiste */
    wide: Boolean = false,
    onClose: (() -> Unit)? = null,
) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        runCatching { first.requestFocus() }
    }
    // Einträge mit dünnen Linien-Symbolen (ruhiges Design „Orbit“)
    val entries = buildList {
        add(Triple("TV", LineIcon.TV, onTv))
        add(Triple("Filme", LineIcon.MOVIE, { onVod(false) }))
        add(Triple("Serien", LineIcon.SERIES, { onVod(true) }))
        add(Triple(searchLabel, LineIcon.SEARCH, onSearch))
        if (onDiscover != null) add(Triple("Entdecken", LineIcon.STAR, onDiscover))
        if (onFootball != null && FootballUi.shown) add(Triple("Fußball heute", LineIcon.FOOTBALL, onFootball))
        if (onSkorText != null && FootballUi.skor) add(Triple("SkorText", LineIcon.SKORTEXT, onSkorText))
        if (multi) add(Triple("Playlist: $playlistLabel", LineIcon.PLAYLIST, onPlaylist))
    }
    // Passt das Menü nicht in die Höhe (Fernseher 540 dp, seit „Entdecken“ dazukam – Aziz 16.12.: „Menü abgeschnitten“),
    // werden die Einträge etwas enger; reicht das nicht (Handy quer), scrollt das Menü.
    val screenH = (room ?: androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp) - (if (floating) 20 else 0)
    val count = entries.size + 1 + (if (onQuit != null) 1 else 0)
    val pad = Device.touchPad.value
    fun need(row: Float, top: Int, head: Int, bottom: Int) = top + 36 + head + bottom + count * (row + pad) + (count + 1) * 4
    val compact = need(42f, 18, 16, 18) > screenH
    val short = screenH < 480 || (compact && need(38f, 16, 12, 10) > screenH)
    val tight = compact || short
    val rowH = if (tight) 38.dp else 42.dp
    val menuScroll = rememberScrollState()
    Column(
        modifier = Modifier
            .fillMaxHeight()
            .then(if (wide) Modifier.fillMaxWidth().padding(end = 10.dp) else Modifier.width(236.dp))
            // Hintergrund wie die Startauswahl (weiches Leuchten oben links)
            .then(if (floating) Modifier.padding(start = 10.dp, top = if (screenH < 460) 5.dp else 10.dp, bottom = if (screenH < 460) 5.dp else 10.dp).floatPanel() else Modifier.glowScreen())
            // Rundlauf (Aziz 12.12.): ▼ auf dem letzten Eintrag → erster, ▲ auf dem ersten → letzter
            .wrapFocus("seitenmenue", { menuScroll.scrollTo(0) }, { menuScroll.scrollTo(menuScroll.maxValue) })
            .then(if (short) Modifier.verticalScroll(menuScroll) else Modifier)
            .padding(start = 18.dp, end = 14.dp, top = if (tight) 16.dp else 18.dp, bottom = if (tight) 10.dp else 18.dp)
            .onPreviewKeyEvent { e ->
                if (e.type == KeyEventType.KeyDown && e.key == Key.DirectionRight) { onRight(); true } else false
            },
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        // Logo oben
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(start = 10.dp, bottom = if (tight) 12.dp else 16.dp),
        ) {
            // Logo kleiner (Aziz 16.12.), damit alle Einträge in voller Größe auf einen Blick passen
            AzeLogo(24.dp)
            // wie in den Einstellungen und auf der Startseite: Name, darunter Uhrzeit mit Datum (einheitlich, 02.12.)
            Column {
                Text("Aze-IPTV", color = Palette.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                AzeClock(11.sp)
            }
            if (wide && onClose != null) { Spacer(Modifier.weight(1f)); CloseX(onClick = onClose) }
        }

        @Composable
        fun entry(label: String, icon: LineIcon, action: () -> Unit, isFirst: Boolean = false, danger: Boolean = false) {
            Focusable(
                modifier = Modifier.fillMaxWidth().then(if (isFirst) Modifier.focusRequester(first) else Modifier),
                onClick = action,
                qaName = "M " + label,
            ) { focused ->
                val fg = if (focused) Palette.OnFocus else if (danger) Palette.Error else Palette.TextSoft
                // Startauswahl-Look (Aziz 07.12.): jedes Ziel mit eigener Farbe, Symbol im getönten Kreis
                val tint = menuTint(icon)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusGrow(focused, 0.03f)
                        .height(rowH + Device.touchPad)
                        .then(if (focused) Modifier.focusGlow(RoundedCornerShape(14.dp), tint) else Modifier)
                        .padding(horizontal = 8.dp),
                ) {
                    IconDisc(icon, tint, 30.dp, focused = focused)
                    Text(
                        label, color = fg, fontSize = 15.sp,
                        fontWeight = if (focused) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        entries.forEachIndexed { i, (label, icon, action) -> entry(label, icon, action, isFirst = i == 0) }
        if (short) Spacer(Modifier.height(10.dp)) else Spacer(Modifier.weight(1f))
        entry("Einstellungen", LineIcon.SETTINGS, onSettings)
        // „App beenden“ ganz unten
        if (onQuit != null) entry("App beenden", LineIcon.EXIT, onQuit, danger = true)
    }
}


/** „2 / 10“ im Kopf der Senderliste (Tablet: nur die Anzahl, dort wandert keine Markierung) */
@Composable
private fun ListPos(pos: () -> Int, size: Int) = CountPill(if (Device.isTouch) "$size" else "${(pos() + 1).coerceIn(1, size)} / $size")

/** Touch: Knopf im Gruppenkopf, mindestens 48 dp breit und hoch */
@Composable
private fun TouchHeadButton(label: String, onClick: () -> Unit) {
    Box(
        Modifier.size(48.dp).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { GlyphText(label, color = Palette.TextSoft, fontSize = 18.sp) }
}


/** Name der Gruppe „Zuletzt gesehen“ (auch im Emulator-Test: „G ↺ Zuletzt gesehen“) */
const val RECENT_NAME = "Zuletzt gesehen"

/** Anzeigename einer Gruppe mit Zeichen davor (★ Favoriten, ↺ Zuletzt gesehen) */
private fun groupLabel(g: ChannelGroup): String = when {
    g.isFavorites -> "★ " + g.name
    g.isRecent -> "↺ " + g.name
    else -> g.name
}

/** Die zwei Knöpfe über „Zuletzt gesehen“ – ruhig wie die Senderliste, untereinander (die Liste ist schmal) */
@Composable
private fun RecentButtons(
    app: AppController,
    focus: FocusRequester,
    onFavorites: () -> Unit,
    onClear: () -> Unit,
    onLeft: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 4.dp)
            .onPreviewKeyEvent { e ->
                if (e.type == KeyEventType.KeyDown && e.key == Key.DirectionLeft) { onLeft(); true } else false
            },
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        TvButton("★ Alle zu Favoriten hinzufügen", modifier = Modifier.fillMaxWidth(), onClick = onFavorites)
        TvButton("Liste leeren", modifier = Modifier.fillMaxWidth().focusRequester(focus), onClick = onClear)
        GlyphText(
            Device.hint("☰ auf einem Sender: aus der Liste entfernen", "Sender lange antippen: aus der Liste entfernen"),
            color = Palette.TextMuted, fontSize = 11.sp, modifier = Modifier.padding(start = 4.dp),
        )
    }
    // nur damit der Name im Test-Protokoll steht
    androidx.compose.runtime.LaunchedEffect(Unit) { qaLog("RECENT_LIST ${app.recentKeys.size}") }
}

/**
 * Fokus-Anker einer Zeile der Gruppenübersicht. Immer genau EIN focusRequester je Zeile (Aziz 11.12., Video: VoLTE
 * ließ sich nicht öffnen) – wechselte die Zahl der Anker beim Auf-/Zuklappen, änderte sich die Modifier-Kette der
 * markierten Zeile. Vorrang: Ziel (gewählte Gruppe) → erste Zeile → letzte Zeile → eigener Anker. Erste/letzte Zeile
 * sind fürs Weiterspringen im Rundlauf da; ist sie zugleich das Ziel, springt der Rundlauf über [gFirst] dorthin.
 */
private fun rowAnchor(
    ri: Int, last: Int, target: Int, gFirst: FocusRequester, gTop: FocusRequester, gBottom: FocusRequester, own: FocusRequester,
): FocusRequester = when (ri) {
    target -> gFirst
    0 -> gTop
    last -> gBottom
    else -> own
}
