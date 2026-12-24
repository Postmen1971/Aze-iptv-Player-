package de.aze.iptv.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import kotlinx.coroutines.launch
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.aze.iptv.data.ListEditTarget

/**
 * Nur die Reihenfolge der Favoriten (Aziz 05.12.: „Verschieben“ auf einem Sender in der Favoriten-Gruppe).
 * Eine einzige Kategorie „★ Favoriten“; Ausblenden, Umbenennen und Zurücksetzen gibt es hier nicht.
 */
internal class FavoritesEditTarget(private val app: de.aze.iptv.AppController) : ListEditTarget {
    override val editGroups: List<de.aze.iptv.data.EditGroup>
        get() = listOf(
            de.aze.iptv.data.EditGroup(
                key = KEY, name = "★ Favoriten", originalName = "★ Favoriten", sourceName = null,
                channels = app.favorites.mapNotNull { app.lineup.byKey[it]?.channel }, hidden = false,
            ),
        )
    override val hiddenChannels: Set<String> get() = emptySet()
    override fun channelNote(channel: de.aze.iptv.data.Channel): String = app.channelNote(channel)
    override fun moveGroup(key: String, delta: Int) {}
    override fun toggleGroupHidden(key: String) {}
    override fun setAllGroupsHidden(hide: Boolean) {}
    override fun renameGroup(key: String, name: String) {}
    /** mit dem sichtbaren Nachbarn tauschen (Favoriten, die gerade nicht in der Liste sind, zählen nicht mit) */
    override fun moveChannel(groupKey: String, channelKey: String, delta: Int) {
        val visible = editGroups.first().channels.map { it.key }
        val j = visible.indexOf(channelKey).takeIf { it >= 0 }?.plus(delta) ?: return
        visible.getOrNull(j)?.let { app.swapFavorites(channelKey, it) }
    }
    override fun toggleChannelHidden(channelKey: String) {}
    override fun resetGroup(groupKey: String) {}

    companion object { const val KEY = "*favoriten*" }
}

/**
 * Senderlisten-Verwaltung im Stil von IBO Player:
 *  links die Kategorien, rechts die Sender der gewählten Kategorie.
 *  OK = ein-/ausblenden (Häkchen) · OK lang = Verschieben (dann ▲▼, OK legt ab) · Menü-Taste = umbenennen.
 *  Auf dem Tablet: tippen = ein-/ausblenden, lange drücken = verschieben (▲▼ erscheinen), „›“ zeigt die Sender.
 */
@Composable
fun ListEditor(
    app: ListEditTarget,
    onClose: () -> Unit,
    title: String = "Senderliste verwalten",
    note: String? = null,
    /** aus der Senderliste geöffnet (Aziz 05.12.): bei dieser Gruppe beginnen, gleich im Sortier-Modus */
    startKey: String? = null,
    startSorting: Boolean = false,
    /** „Verschieben“ aus dem Sender-Fenster: dieser Sender ist gleich aufgenommen (▲▼ verschieben, OK legt ab) */
    pickKey: String? = null,
    /** nur sortieren (Favoriten): ohne Umschalten, Umbenennen, Zurücksetzen, Alle abwählen */
    sortOnly: Boolean = false,
) {
    var selectedKey by remember { mutableStateOf(startKey?.takeIf { k -> app.editGroups.any { it.key == k } } ?: app.editGroups.firstOrNull()?.key) }
    var movingGroup by remember { mutableStateOf<String?>(null) }
    var movingChannel by remember { mutableStateOf<String?>(null) }
    var renaming by remember { mutableStateOf<String?>(null) }
    var resetting by remember { mutableStateOf<String?>(null) }
    // Sortier-Modus: OK nimmt den Eintrag auf (▲▼ verschieben, OK legt ab) – ohne langes Drücken
    var sorting by remember { mutableStateOf(startSorting || sortOnly) }
    // Beim Verschieben mitscrollen und den Fokus auf dem verschobenen Eintrag halten
    // (sonst rutschte er oben aus dem Bild, der Fokus sprang auf die Knöpfe und es wirkte wie ein Hänger)
    val groupState = androidx.compose.foundation.lazy.rememberLazyListState()
    val channelState = androidx.compose.foundation.lazy.rememberLazyListState()
    val moveScope = androidx.compose.runtime.rememberCoroutineScope()
    // Je Eintrag ein fester FocusRequester (die Modifier-Kette eines Eintrags ändert sich nie –
    // wechselnde Kette am fokussierten Eintrag führte zum Absturz „BringIntoViewRequester … before parents are placed“)
    val reqs = remember { HashMap<String, FocusRequester>() }
    var panelInfo by remember { mutableStateOf("") }
    fun req(key: String) = reqs.getOrPut(key) { FocusRequester() }
    /**
     * Verschieben mit Mitscrollen: ERST so scrollen, dass über bzw. unter dem Eintrag Platz ist, DANN verschieben.
     * (Vorher wurde erst verschoben – der Eintrag rutschte kurz aus dem Bild und tauchte erst beim nächsten Druck wieder auf.)
     */
    fun moveWithScroll(state: androidx.compose.foundation.lazy.LazyListState, idx: Int, d: Int, key: String, move: () -> Unit) {
        moveScope.launch {
            val info = state.layoutInfo.visibleItemsInfo
            val first = info.firstOrNull()?.index ?: 0
            val last = info.lastOrNull()?.index ?: 0
            val count = (last - first + 1).coerceAtLeast(1)
            val target = idx + d
            when {
                d < 0 && target <= first -> state.scrollToItem((target - 1).coerceAtLeast(0))
                d > 0 && target >= last -> state.scrollToItem((target - count + 2).coerceAtLeast(0))
            }
            move()
            androidx.compose.runtime.withFrameNanos { }
            androidx.compose.runtime.withFrameNanos { }
            runCatching { req(key).requestFocus() }
        }
    }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { qaLog("SORT_CLOSE") } }
    BackHandler {
        when {
            movingGroup != null -> movingGroup = null
            movingChannel != null -> movingChannel = null
            else -> onClose()
        }
    }
    // Fokus auf die erste Gruppe – auch wenn die Senderliste erst nach dem Öffnen fertig geladen ist
    val hasGroups = app.editGroups.isNotEmpty()
    LaunchedEffect(hasGroups) {
        if (!hasGroups) return@LaunchedEffect
        withFrameNanos { }
        withFrameNanos { }
        val startIdx = app.editGroups.indexOfFirst { it.key == selectedKey }.coerceAtLeast(0)
        if (startIdx > 0) { runCatching { groupState.scrollToItem((startIdx - 2).coerceAtLeast(0)) }; withFrameNanos { } }
        app.editGroups.getOrNull(startIdx)?.let { runCatching { req("g:" + it.key).requestFocus() } }
        // Sender gleich aufnehmen: Senderspalte zu ihm rollen, markieren, ⇅
        val pickIdx = pickKey?.let { k -> app.editGroups.getOrNull(startIdx)?.channels?.indexOfFirst { it.key == k } } ?: -1
        if (pickIdx >= 0) {
            withFrameNanos { }
            runCatching { channelState.scrollToItem((pickIdx - 2).coerceAtLeast(0)) }
            withFrameNanos { }
            withFrameNanos { }
            runCatching { req("c:" + pickKey).requestFocus() }
            movingChannel = pickKey
            val chs = app.editGroups[startIdx].channels
            qaLog("SORT_PICK $pickIdx/${chs.size} ${chs[pickIdx].name}")
        } else if (pickKey != null) qaLog("SORT_PICK fehlt")
        qaLog("SORT_OPEN ${app.editGroups.size} Gruppen")
        withFrameNanos { }
        qaLog("SORT_LAYOUT $panelInfo")
    }

    val groups = app.editGroups
    var showChannels by remember { mutableStateOf(pickKey != null) }
    // andere Kategorie gewählt → Senderliste wieder von oben (dann ist der erste Sender sofort fokussierbar)
    LaunchedEffect(selectedKey) { runCatching { channelState.scrollToItem(0) } }
    val selected = groups.firstOrNull { it.key == selectedKey } ?: groups.firstOrNull()
    val hidden = app.hiddenChannels

    Column(Modifier.fillMaxSize().glowScreen().padding(horizontal = if (rememberFit().slim) 12.dp else 20.dp, vertical = if (rememberFit().low) 8.dp else 16.dp)) {
        // Kopfzeile: auf schmalen Bildschirmen (Handy, Hochformat) Knöpfe unter den Titel, sonst daneben –
        // vorher wurde der Hinweistext so schmal, dass die Kopfzeile den ganzen Bildschirm füllte (Sender-Spalte 0 px hoch)
        val narrow = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp < 800
        val fit = rememberFit()
        // Handy hochkant: eine Spalte nach der anderen über die ganze Breite (nebeneinander blieben je ~150 dp)
        val single = fit.upright && fit.slim
        BackHandler(enabled = single && showChannels) { showChannels = false }
        val buttons: @Composable () -> Unit = {
            if (!sortOnly) TvButton(if (sorting) "Sortieren beenden" else "Sortieren", selected = sorting, onClick = {
                sorting = !sorting
                movingGroup = null; movingChannel = null
            })
            if (!sortOnly) selected?.let { g ->
                TvButton("Umbenennen", onClick = { renaming = g.key })
                TvButton("„${g.name.take(18)}“ zurücksetzen", onClick = { resetting = g.key })
            }
            if (!Device.isTouch || (!narrow && !fit.low)) TvButton("Fertig", onClick = onClose)
        }
        val titleText = title
        val title: @Composable () -> Unit = {
            Text(title, color = Palette.Text, fontSize = if (narrow) 20.sp else 24.sp, fontWeight = FontWeight.SemiBold)
            // Hinweis „… ist aufgenommen“ nur, solange der Sender aus dem Sender-Fenster noch aufgenommen ist (1.0.394: stand nach dem Ablegen noch da)
            note?.takeIf { pickKey == null || movingChannel == pickKey }
                ?.let { Text(it, color = Palette.Accent, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis) }
            GlyphText(
                if (sortOnly) Device.hint(
                    "OK = Sender aufnehmen · ▲▼ verschieben · OK = ablegen · fertig: Zurück oder „Fertig“",
                    "Tippen = Sender aufnehmen · ▲▼ verschieben · nochmal tippen = ablegen · fertig: „Fertig“",
                )
                else if (sorting) "SORTIEREN: OK = Kategorie bzw. Sender aufnehmen · ▲▼ verschieben · OK = ablegen · ▶ zu den Sendern · fertig: „Sortieren beenden“"
                else Device.hint(
                    "OK = ein-/ausblenden · OK lang = verschieben (▲▼, OK legt ab) · Menü = umbenennen · ◀ ▶ wechselt zwischen Kategorien und Sendern",
                    "Tippen = ein-/ausblenden · „Sortieren“ = Reihenfolge ändern · „Umbenennen“ = Namen ändern · › zeigt die Sender",
                ),
                color = if (sorting) Palette.Highlight else Palette.TextMuted, fontSize = 12.sp,
                maxLines = if (narrow) 2 else 3, overflow = TextOverflow.Ellipsis,
            )
        }
        if (fit.low) {
            // Handy quer: Titel und Knöpfe in EINER Zeile, der Platz gehört den Listen
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(titleText, color = Palette.Text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, modifier = Modifier.weight(1f))
                Row(Modifier.weight(2.6f, fill = false).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) { buttons() }
                if (Device.isTouch) TvButton("Fertig", primary = true, onClick = onClose)
            }
        } else if (narrow) {
            // „Fertig“ oben rechts immer zu sehen – in der wischbaren Reihe lag er am Handy außerhalb des Bildes
            if (Device.isTouch) Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Column(Modifier.weight(1f)) { title() }
                TvButton("Fertig", primary = true, onClick = onClose)
            } else title()
            Row(
                Modifier.padding(top = 6.dp).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) { buttons() }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Column(Modifier.weight(1f)) { title() }
                buttons()
            }
        }
        if (groups.isEmpty()) {
            Text("Noch keine Sender geladen.", color = Palette.TextMuted, fontSize = 16.sp, modifier = Modifier.padding(top = 20.dp))
            return@Column
        }
        // Kategorien-Spalte passt sich der Breite an (schmale Geräte/Hochformat: sonst blieb für die Sender kein Platz)
        val screenW = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp.dp
        val groupW = (screenW * 0.42f).coerceIn(160.dp, 380.dp)
        Row(Modifier.fillMaxSize().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(if (narrow) 8.dp else 16.dp)) {
            // ---- Kategorien ----
            if (!single || !showChannels) Column((if (single) Modifier.fillMaxWidth() else Modifier.width(groupW)).fillMaxHeight().floatPanel(radius = 24.dp).padding(if (narrow) 5.dp else 10.dp)) {
                Text("Kategorien (${groups.count { !it.hidden }}/${groups.size} sichtbar)", color = Palette.TextSoft, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(6.dp))
                // Alle Kategorien auf einmal ab-/anwählen (Aziz 01.12.: wie „Alle auswählen“ bei Filmen & Serien) –
                // z. B. alles abwählen und dann nur die gewünschten wieder anhaken. ▲ aus der ersten Kategorie.
                if (!sorting && !sortOnly) {
                    val anyVisible = groups.any { !it.hidden }
                    TvButton(
                        if (anyVisible) "Alle abwählen" else "Alle anwählen",
                        modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
                        onClick = {
                            app.setAllGroupsHidden(anyVisible)
                            qaLog(if (anyVisible) "SORT_ALLE_AUS ${groups.size}" else "SORT_ALLE_AN ${groups.size}")
                        },
                    )
                }
                LazyColumn(
                    state = groupState, verticalArrangement = Arrangement.spacedBy(3.dp),
                    modifier = Modifier.onPreviewKeyEvent { e ->
                        if (e.type == KeyEventType.KeyDown && e.key == Key.DirectionRight) qaLog("SORT_RIGHT $panelInfo")
                        false
                    },
                ) {
                    itemsIndexed(groups, key = { _, g -> g.key }) { i, g ->
                        ManageRow(
                            title = g.name,
                            subtitle = "${g.channels.size} Sender" + (g.sourceName?.let { " · $it" } ?: ""),
                            visible = !g.hidden,
                            moving = movingGroup == g.key,
                            active = selected?.key == g.key,
                            modifier = Modifier.focusRequester(req("g:" + g.key)),
                            onFocus = { if (movingGroup == null) selectedKey = g.key; qaLog("SORT_G_FOCUS $i") },
                            onToggle = { if (sorting) movingGroup = g.key else app.toggleGroupHidden(g.key) },
                            onMoveStart = { movingGroup = g.key; qaLog("SORT_START ${g.name} $i") },
                            onMove = { d ->
                                val idx = app.editGroups.indexOfFirst { it.key == g.key }
                                moveWithScroll(groupState, idx, d, "g:" + g.key) {
                                    app.moveGroup(g.key, d)
                                    qaLog("SORT_MOVE ${g.name} ${app.editGroups.indexOfFirst { it.key == g.key }}")
                                }
                            },
                            onMoveEnd = { movingGroup = null; qaLog("SORT_END ${g.name} ${app.editGroups.indexOfFirst { it.key == g.key }}") },
                            onOpen = { selectedKey = g.key; showChannels = true },
                            onRename = { renaming = g.key },
                        )
                    }
                }
            }
            // ---- Sender der gewählten Kategorie ----
            if (!single || showChannels) Column(
                Modifier.weight(1f).fillMaxHeight()
                    .onGloballyPositioned { c -> panelInfo = "Bildschirm ${screenW.value.toInt()} dp · Kategorien ${groupW.value.toInt()} dp · Sender-Spalte ${c.size.width} px × ${c.size.height} px" }
                    .floatPanel(radius = 24.dp).padding(if (narrow) 5.dp else 10.dp),
            ) {
                val g = selected
                if (g != null) {
                    if (single) TvButton("‹ Kategorien", modifier = Modifier.padding(start = 4.dp, top = 4.dp), onClick = { showChannels = false })
                    Text(
                        "${g.name} – ${g.channels.count { it.key !in hidden }}/${g.channels.size} Sender sichtbar" + if (g.hidden) " (Kategorie ausgeblendet)" else "",
                        color = Palette.TextSoft, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(6.dp),
                    )
                    LazyColumn(state = channelState, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        itemsIndexed(g.channels, key = { _, c -> c.key }) { ci, ch ->
                            ManageRow(
                                title = ch.name,
                                subtitle = if (ch.key in hidden) "ausgeblendet" else app.channelNote(ch),
                                visible = ch.key !in hidden,
                                moving = movingChannel == ch.key,
                                active = false,
                                modifier = Modifier.focusRequester(req("c:" + ch.key)),
                                onFocus = { qaLog("SORT_CH_FOCUS $ci") },
                                onToggle = { if (sorting) movingChannel = ch.key else app.toggleChannelHidden(ch.key) },
                                onMoveStart = { movingChannel = ch.key; qaLog("SORT_CH_START ${ch.name} $ci") },
                                onMove = { d ->
                                    val idx = app.editGroups.firstOrNull { it.key == g.key }?.channels?.indexOfFirst { it.key == ch.key } ?: -1
                                    moveWithScroll(channelState, idx, d, "c:" + ch.key) { app.moveChannel(g.key, ch.key, d) }
                                },
                                onMoveEnd = {
                                    movingChannel = null
                                    qaLog("SORT_CH_END ${ch.name} ${app.editGroups.firstOrNull { it.key == g.key }?.channels?.indexOfFirst { it.key == ch.key }}")
                                },
                                onOpen = null,
                                onRename = null,
                            )
                        }
                    }
                }
            }
        }
    }

    renaming?.let { key ->
        val g = app.editGroups.firstOrNull { it.key == key }
        if (g != null) {
            InputDialog(
                label = "Neuer Name für „${g.originalName}“ (leer = Originalname)",
                initial = g.name,
                password = false,
                keyboard = androidx.compose.ui.text.input.KeyboardType.Text,
                onDone = {
                    app.renameGroup(key, it)
                    renaming = null
                },
                onCancel = { renaming = null },
            )
        }
    }
    resetting?.let { key ->
        val g = app.editGroups.firstOrNull { it.key == key }
        if (g != null) {
            ConfirmDialog(
                "Gruppe „${g.name}“ zurücksetzen?",
                "Name, Reihenfolge und ausgeblendete Sender dieser Gruppe kommen wieder wie in der Playlist.",
                "Zurücksetzen",
                onYes = { app.resetGroup(key); resetting = null },
                onNo = { resetting = null },
            )
        } else resetting = null
    }
}

/** Eine Zeile mit Häkchen; im Verschiebe-Modus bewegen ▲▼ den Eintrag. */
@Composable
private fun ManageRow(
    title: String,
    subtitle: String,
    visible: Boolean,
    moving: Boolean,
    active: Boolean,
    modifier: Modifier = Modifier,
    onFocus: () -> Unit,
    onToggle: () -> Unit,
    onMoveStart: () -> Unit,
    onMove: (Int) -> Unit,
    onMoveEnd: () -> Unit,
    onOpen: (() -> Unit)?,
    onRename: (() -> Unit)?,
) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Focusable(
            modifier = Modifier
                .weight(1f)
                .then(modifier)
                .onPreviewKeyEvent { e ->
                    if (e.type != KeyEventType.KeyDown) {
                        // OK-Loslassen im Verschiebe-Modus nicht als „Ein-/Ausblenden“ werten
                        return@onPreviewKeyEvent moving && isOkKey(e.key)
                    }
                    if (!moving && e.key == Key.Menu && onRename != null) { onRename(); return@onPreviewKeyEvent true }
                    if (!moving) return@onPreviewKeyEvent false
                    when {
                        e.key == Key.DirectionUp -> { onMove(-1); true }
                        e.key == Key.DirectionDown -> { onMove(+1); true }
                        isOkKey(e.key) || e.key == Key.Back -> { onMoveEnd(); true }
                        else -> true
                    }
                },
            onClick = { if (moving) onMoveEnd() else onToggle() },
            onLongClick = { if (!moving) onMoveStart() },
            onFocus = onFocus,
            qaName = "ROW $title",
        ) { focused ->
            val shape = RoundedCornerShape(14.dp)
            // Handy hochkant: die Spalten sind schmal – kleiner Schalter, weniger Rand, damit der Name lesbar bleibt
            val tiny = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp < 600 && !rememberFit().upright
            Row(
                Modifier
                    .fillMaxWidth()
                    .then(
                        when {
                            moving -> Modifier.background(Palette.Highlight.copy(alpha = 0.35f), shape).border(2.dp, Palette.Highlight, shape)
                            focused -> Modifier.focusGlow(shape)
                            active -> Modifier.background(Palette.Highlight.copy(alpha = 0.12f), shape)
                            else -> Modifier
                        },
                    )
                    .padding(horizontal = if (tiny) 5.dp else 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(if (tiny) 6.dp else 10.dp),
            ) {
                val fg = if (focused && !moving) Palette.OnFocus else if (visible) Palette.Text else Palette.TextMuted
                // Schalter statt Häkchen (Aziz 22.12., wie in den Einstellungen)
                if (moving) Text("⇅", color = Palette.Highlight, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                else MiniSwitch(visible, focused, small = tiny)
                Column(Modifier.weight(1f)) {
                    Text(title, color = fg, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (subtitle.isNotEmpty()) Text(subtitle, color = if (focused && !moving) Palette.OnFocus else Palette.TextMuted, fontSize = 11.sp, maxLines = 1)
                }
            }
        }
        // Tablet: im Verschiebe-Modus Pfeile zum Antippen, sonst „›“ für die Sender der Kategorie
        if (moving) {
            TvButton("▲", onClick = { onMove(-1) })
            TvButton("▼", onClick = { onMove(+1) })
            TvButton("✓", onClick = onMoveEnd)
        } else if (onOpen != null) {
            // nur zum Antippen (Tablet) – mit der Fernbedienung springt ▶ direkt in die Senderliste daneben
            if (Device.isTouch) RoundTouch(LineIcon.RIGHT, "›", onClick = onOpen)
            else TvButton("›", modifier = Modifier.focusProperties { canFocus = false }, onClick = onOpen)
        }
    }
}
