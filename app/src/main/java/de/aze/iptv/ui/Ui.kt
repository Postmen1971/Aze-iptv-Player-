package de.aze.iptv.ui

import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Farben aus den Entwürfen. */
/** Ein Farbschema der App. */
class ColorScheme(
    val name: String,
    val ground: Color,
    val panel: Color,
    val panelDark: Color,
    val raised: Color,
    val line: Color,
    val text: Color,
    val textSoft: Color,
    val textMuted: Color,
    /** Auswahl (Fokus) – hell hinterlegt */
    val accent: Color,
    val onAccent: Color,
    /** Hervorhebung: laufender Sender, Fortschritt */
    val highlight: Color,
)

/** Die Farbschemata: dunkel, ruhig, mit dezenten Verläufen (angelehnt an moderne TV-Apps). */
val Schemes = listOf(
    ColorScheme(
        "Mitternacht",
        ground = Color(0xFF0B0F16), panel = Color(0xFF131A26), panelDark = Color(0xFF0D121B),
        raised = Color(0xFF212B3B), line = Color(0xFF2A3549),
        text = Color(0xFFF2F4F8), textSoft = Color(0xFFC9D1DD), textMuted = Color(0xFF8E99A8),
        accent = Color(0xFFE9EDF3), onAccent = Color(0xFF111722), highlight = Color(0xFF5AA0FF),
    ),
    ColorScheme(
        "Ozean",
        ground = Color(0xFF07152B), panel = Color(0xFF0E2242), panelDark = Color(0xFF091932),
        raised = Color(0xFF173563), line = Color(0xFF1E3D6C),
        text = Color(0xFFFFFFFF), textSoft = Color(0xFFC6D4E8), textMuted = Color(0xFF8A9FBF),
        accent = Color(0xFFD5E3F6), onAccent = Color(0xFF07152B), highlight = Color(0xFF4FA3FF),
    ),
    ColorScheme(
        "Graphit",
        ground = Color(0xFF121314), panel = Color(0xFF1C1E21), panelDark = Color(0xFF151618),
        raised = Color(0xFF2C3035), line = Color(0xFF35393F),
        text = Color(0xFFF1F2F3), textSoft = Color(0xFFC4C8CD), textMuted = Color(0xFF8B9096),
        accent = Color(0xFFE8EAED), onAccent = Color(0xFF151618), highlight = Color(0xFFFF9F43),
    ),
    ColorScheme(
        "Kobalt",
        ground = Color(0xFF0A0E24), panel = Color(0xFF141A3D), panelDark = Color(0xFF0E1330),
        raised = Color(0xFF222B5C), line = Color(0xFF2B3569),
        text = Color(0xFFF4F5FF), textSoft = Color(0xFFCBD0F0), textMuted = Color(0xFF8E95C2),
        accent = Color(0xFFE3E7FF), onAccent = Color(0xFF0E1330), highlight = Color(0xFF7C8CFF),
    ),
    ColorScheme(
        "Stahl",
        ground = Color(0xFF0E1318), panel = Color(0xFF17202A), panelDark = Color(0xFF111820),
        raised = Color(0xFF223040), line = Color(0xFF2A394B),
        text = Color(0xFFF0F5F9), textSoft = Color(0xFFC3D0DC), textMuted = Color(0xFF8798A9),
        accent = Color(0xFFE2EEF7), onAccent = Color(0xFF111820), highlight = Color(0xFF38BDF8),
    ),
    ColorScheme(
        "Schwarz",
        ground = Color(0xFF000000), panel = Color(0xFF111111), panelDark = Color(0xFF080808),
        raised = Color(0xFF1F1F1F), line = Color(0xFF2A2A2A),
        text = Color(0xFFFFFFFF), textSoft = Color(0xFFCCCCCC), textMuted = Color(0xFF8C8C8C),
        accent = Color(0xFFF2F2F2), onAccent = Color(0xFF0A0A0A), highlight = Color(0xFFE50914),
    ),
    // „Stadion“: Grüntöne wie im Fußball-Studio (dunkelgrün, sattes Grün, hellgrüne Akzente) – Wunsch von Aziz
    ColorScheme(
        "Stadion",
        ground = Color(0xFF061A0E), panel = Color(0xFF0D2B18), panelDark = Color(0xFF082012),
        raised = Color(0xFF17492A), line = Color(0xFF22633A),
        text = Color(0xFFF2FBF4), textSoft = Color(0xFFCBE9D3), textMuted = Color(0xFF8DB99B),
        accent = Color(0xFFDFF7E5), onAccent = Color(0xFF061A0E), highlight = Color(0xFF5BE36B),
    ),
    // „Aurora“ (Redesign 11/2026): tiefes Nachtblau, ein leuchtender Akzent für die Auswahl, Rot nur für LIVE
    // Aurora-Familie: gleicher Nachtblau-Grund, wählbarer Akzent (Minz, Blau, Bernstein, Violett, Koralle)
    ColorScheme(
        "Aurora",
        ground = Color(0xFF060A13), panel = Color(0xFF0C1524), panelDark = Color(0xFF09101C),
        raised = Color(0xFF13243A), line = Color(0xFF1E2E46),
        text = Color(0xFFEEF3FA), textSoft = Color(0xFFC9D3E2), textMuted = Color(0xFF8A97AC),
        accent = Color(0xFF3EE6C1), onAccent = Color(0xFF06221C), highlight = Color(0xFF3EE6C1),
    ),
    ColorScheme(
        "Aurora Blau",
        ground = Color(0xFF060A13), panel = Color(0xFF0C1524), panelDark = Color(0xFF09101C),
        raised = Color(0xFF13243A), line = Color(0xFF1E2E46),
        text = Color(0xFFEEF3FA), textSoft = Color(0xFFC9D3E2), textMuted = Color(0xFF8A97AC),
        accent = Color(0xFF5AA0FF), onAccent = Color(0xFF071A33), highlight = Color(0xFF5AA0FF),
    ),
    ColorScheme(
        "Aurora Bernstein",
        ground = Color(0xFF060A13), panel = Color(0xFF0C1524), panelDark = Color(0xFF09101C),
        raised = Color(0xFF13243A), line = Color(0xFF1E2E46),
        text = Color(0xFFEEF3FA), textSoft = Color(0xFFC9D3E2), textMuted = Color(0xFF8A97AC),
        accent = Color(0xFFFFB547), onAccent = Color(0xFF2B1A00), highlight = Color(0xFFFFB547),
    ),
    ColorScheme(
        "Aurora Violett",
        ground = Color(0xFF060A13), panel = Color(0xFF0C1524), panelDark = Color(0xFF09101C),
        raised = Color(0xFF13243A), line = Color(0xFF1E2E46),
        text = Color(0xFFEEF3FA), textSoft = Color(0xFFC9D3E2), textMuted = Color(0xFF8A97AC),
        accent = Color(0xFFB78CFF), onAccent = Color(0xFF1E0F3A), highlight = Color(0xFFB78CFF),
    ),
    ColorScheme(
        "Aurora Koralle",
        ground = Color(0xFF060A13), panel = Color(0xFF0C1524), panelDark = Color(0xFF09101C),
        raised = Color(0xFF13243A), line = Color(0xFF1E2E46),
        text = Color(0xFFEEF3FA), textSoft = Color(0xFFC9D3E2), textMuted = Color(0xFF8A97AC),
        accent = Color(0xFFFF7A6B), onAccent = Color(0xFF2E0B07), highlight = Color(0xFFFF7A6B),
    ),
    // Entwurf A (Aziz, 07.11.2026): ruhiges Nachtblau mit Türkis – Standard
    ColorScheme(
        "Aze Nachtblau",
        ground = Color(0xFF0A1430), panel = Color(0xFF0E1A3A), panelDark = Color(0xFF070E22),
        raised = Color(0xFF16264D), line = Color(0xFF223563),
        text = Color(0xFFEEF3FF), textSoft = Color(0xFFB9C8E6), textMuted = Color(0xFF7F93BA),
        accent = Color(0xFF3AD6C0), onAccent = Color(0xFF06122A), highlight = Color(0xFF3AD6C0),
    ),
    // Stil „Kino“ (08.11.2026): fast schwarz, weiße Auswahl, Rot für Laufendes/Fortschritt
    ColorScheme(
        "Kino",
        ground = Color(0xFF0B0B0B), panel = Color(0xFF161616), panelDark = Color(0xFF0E0E0E),
        raised = Color(0xFF242424), line = Color(0xFF303030),
        text = Color(0xFFFFFFFF), textSoft = Color(0xFFD2D2D2), textMuted = Color(0xFF8F8F8F),
        accent = Color(0xFFF5F5F5), onAccent = Color(0xFF0B0B0B), highlight = Color(0xFFE50914),
    ),
    // Stil „Glas“ (08.11.2026): weiche graue Flächen, helle Auswahl, Blau für Laufendes
    ColorScheme(
        "Glas",
        ground = Color(0xFF101318), panel = Color(0xFF1D2129), panelDark = Color(0xFF15181E),
        raised = Color(0xFF2B303A), line = Color(0xFF363C48),
        text = Color(0xFFFFFFFF), textSoft = Color(0xFFD6DAE1), textMuted = Color(0xFF9299A5),
        accent = Color(0xFFF4F6FA), onAccent = Color(0xFF101318), highlight = Color(0xFF0A84FF),
    ),
    // Stil „Klar“ (15.11.2026, Entwurf „nach Store-Richtlinien“): tiefes Nachtblau, ruhige Flächen, weiße Auswahl
    // mit Schatten, Hellblau nur für Laufendes. Farben mit geprüftem Kontrast (Text mind. 4,5:1 auf dem Grund).
    ColorScheme(
        "Klar",
        ground = Color(0xFF0A0E1A), panel = Color(0xFF161D2E), panelDark = Color(0xFF111726),
        raised = Color(0xFF1F2940), line = Color(0xFF2A3550),
        text = Color(0xFFF4F6FA), textSoft = Color(0xFFC9D2E0), textMuted = Color(0xFFA9B6CB),
        accent = Color(0xFFF4F6FA), onAccent = Color(0xFF0A0E1A), highlight = Color(0xFF8EC5FF),
    ),
)

/**
 * Stil der Oberfläche (Einstellungen → Aussehen). Ändert nur das Zeichnen
 * (Ecken, Fokus, Farben) – keine zusätzlichen Ladevorgänge, kein Weichzeichnen.
 */
enum class AppStyle(
    val title: String,
    val desc: String,
    val schemeName: String,
    /** Ecken von Listenzeilen in dp */
    val radius: Int,
    /** Vergrößerung einer Listenzeile beim Fokus */
    val rowScale: Float,
    /** Vergrößerung eines Posters beim Fokus */
    val posterScale: Float,
    /** Ecken der Poster in dp */
    val posterRadius: Int,
) {
    AZE("Aze", "Nachtblau mit Türkis, Fokus mit farbigem Rahmen", "Aze Nachtblau", 12, 1.03f, 1.0f, 8),
    KINO("Kino", "Fast schwarz, kantig, weiße Auswahl, Rot für Laufendes – Poster wachsen beim Fokus", "Kino", 4, 1.0f, 1.07f, 4),
    GLAS("Glas", "Weiche Flächen, große runde Kacheln, helle Auswahl mit Schatten", "Glas", 18, 1.04f, 1.06f, 14),
    KLAR("Klar", "Neuer Entwurf: tiefes Nachtblau, viel Ruhe, die Auswahl wird hell, größer und hebt sich mit Schatten ab", "Klar", 14, 1.04f, 1.08f, 14),
    ;
    companion object { fun of(i: Int) = entries.getOrElse(i) { AZE } }
}

/** Index von „Aze Nachtblau“ (Standard-Design) in [Schemes] */
val AzeIndex: Int get() = Schemes.indexOfFirst { it.name == "Aze Nachtblau" }

/** Index von „Aurora“ in [Schemes] */
val AuroraIndex: Int get() = Schemes.indexOfFirst { it.name == "Aurora" }

/** Wählbare Schriftfarben (null = wie im Farbschema). */
val TextColors: List<Pair<String, Color?>> = listOf(
    "Standard" to null,
    "Reinweiß" to Color(0xFFFFFFFF),
    "Warmweiß" to Color(0xFFFFF3DD),
    "Hellblau" to Color(0xFFD8E8FF),
    "Gelb" to Color(0xFFFFE27A),
)

/** Farben der Oberfläche – folgen dem gewählten Farbschema. */
object Palette {
    var scheme by mutableStateOf(Schemes[0])
    var style by mutableStateOf(AppStyle.AZE)
    /** Ecken für Listenzeilen und Knöpfe (folgt dem Stil) */
    val radius get() = style.radius.dp
    /** Ecken für große Flächen (Infoleiste, Fenster) */
    val barRadius get() = when (style) { AppStyle.AZE -> 20.dp; AppStyle.KINO -> 6.dp; AppStyle.GLAS -> 28.dp; AppStyle.KLAR -> 24.dp }

    val Ground get() = scheme.ground
    val Panel get() = scheme.panel
    val PanelDark get() = scheme.panelDark
    val Raised get() = scheme.raised
    val Line get() = scheme.line
    /** Eigene Schriftfarbe (Einstellungen → Darstellung) */
    var textOverride by mutableStateOf<Color?>(null)
    /** Laufende Sendung (EPG): dezentes Gelb, hebt sich vom Sendernamen ab */
    val EpgText = Color(0xFFDCC27A)
    /** Farbrolle „läuft gerade“ (siehe Design.kt) */
    val Running get() = EpgText
    /** Farbrolle Bewertung (★, IMDb): Gold nur dafür */
    val Rating = Color(0xFFF2C94C)
    /** Text auf Gold */
    val OnRating = Color(0xFF1A1400)
    /** Farbrolle Fehler/Löschen: weicheres Korallrot – Rot ([Live]) bleibt allein für LIVE */
    val Error = Color(0xFFEE7B6E)
    val Text get() = textOverride ?: scheme.text
    val TextSoft get() = scheme.textSoft
    val TextMuted get() = scheme.textMuted
    val Accent get() = scheme.accent
    val OnAccent get() = scheme.onAccent
    val Highlight get() = scheme.highlight
    val Live = Color(0xFFD64545)

    // ---- Dezente Verläufe ----
    /** Bildschirm-Hintergrund: oben etwas heller */
    val ScreenBrush get() = Brush.verticalGradient(listOf(lerp(scheme.ground, scheme.raised, 0.45f), scheme.ground, scheme.ground))
    /** Seitenleisten und Kopfzeilen */
    val PanelBrush get() = Brush.verticalGradient(listOf(lerp(scheme.panel, scheme.raised, 0.35f), scheme.panelDark))
    /** Ebenen über dem laufenden Bild (Senderliste, Menü) */
    fun overlayBrush(alpha: Float = 0.94f) = Brush.horizontalGradient(
        listOf(scheme.panelDark.copy(alpha = alpha), lerp(scheme.panel, scheme.raised, 0.25f).copy(alpha = alpha * 0.95f)),
    )
    /** Gruppenübersicht: leicht im Akzentton */
    val GroupBrush get() = Brush.verticalGradient(
        listOf(scheme.panelDark.copy(alpha = 0.94f), scheme.panelDark.copy(alpha = 0.94f)),
    )
    /** Zweite Fokusfarbe (Verlauf Türkis → Blau) */
    val Accent2 = Color(0xFF2B7CFF)
    /** Fokus in Listen: zarter Verlauf im Akzentton (Text bleibt hell) */
    val FocusTint get() = Brush.horizontalGradient(listOf(scheme.accent.copy(alpha = 0.24f), Accent2.copy(alpha = 0.14f)))
    /** Fortschrittsbalken (Aze: Verlauf, Kino/Glas: einfarbig in der Hervorhebung) */
    val ProgressBrush get() = if (style == AppStyle.AZE) Brush.horizontalGradient(listOf(scheme.highlight, lerp(scheme.highlight, Accent2, 0.7f)))
        else Brush.horizontalGradient(listOf(scheme.highlight, scheme.highlight))
    /** Fokus: heller Verlauf */
    val FocusBrush get() = Brush.verticalGradient(listOf(scheme.accent, lerp(scheme.accent, scheme.highlight, 0.22f)))

    // Gruppenübersicht: etwas heller abgesetzt im gleichen Farbton
    val GroupBlue get() = scheme.panel.copy(alpha = 0.96f)
    val GroupSelect get() = scheme.accent
    val GroupActive get() = scheme.raised
    val GroupSoft get() = scheme.textMuted
}

/**
 * Hintergrund einer Listenzeile je Stil (Senderliste, Gruppen):
 * Aze = zarter Verlauf + Akzent-Rahmen, Kino = heller Grund + weißer Rahmen, Glas = milchig hell + Schatten.
 * Nur Zeichnen – Schatten nur am fokussierten Eintrag.
 */
fun Modifier.rowFocus(focused: Boolean, playing: Boolean, rowShape: androidx.compose.ui.graphics.Shape): Modifier {
    val shape = rowShape
    return when {
    focused -> when (Palette.style) {
        // Startauswahl-Look (Aziz 07.12., app-weit): Farbschimmer, heller Rahmen, farbiger Schatten
        AppStyle.AZE -> this.focusGlow(shape)
        AppStyle.KINO -> this.background(Color.White.copy(alpha = 0.13f), shape).border(2.dp, Color.White.copy(alpha = 0.9f), shape)
        AppStyle.GLAS -> this
            .graphicsLayer { shadowElevation = 10f; this.shape = rowShape; clip = false }
            .background(Color.White.copy(alpha = 0.20f), shape)
            .border(1.dp, Color.White.copy(alpha = 0.28f), shape)
        // Klar: deutlich hell + weißer Rahmen + Schatten – die Auswahl ist nicht nur an der Farbe zu erkennen
        AppStyle.KLAR -> this
            .graphicsLayer { shadowElevation = 14f; this.shape = rowShape; clip = false }
            .background(Color.White.copy(alpha = 0.24f), shape)
            .border(2.dp, Color.White.copy(alpha = 0.92f), shape)
    }
    playing -> this.background(Palette.Highlight.copy(alpha = if (Palette.style == AppStyle.KINO) 0.16f else 0.10f), shape)
    else -> this
    }
}

fun isOkKey(key: Key): Boolean =
    key == Key.DirectionCenter || key == Key.Enter || key == Key.NumPadEnter

private val NOT_PRESSED: androidx.compose.runtime.State<Boolean> = mutableStateOf(false)

/**
 * Fokussierbares Element für Fernbedienung und Touch.
 * OK kurz = onClick, OK lang gedrückt = onLongClick. Bei Touch: Tippen bzw. lange Tippen.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Focusable(
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    onFocus: (() -> Unit)? = null,
    qaName: String? = null,
    content: @Composable (focused: Boolean) -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    // für die Markierungs-Rettung: ist überhaupt irgendein Knopf/eine Zeile markiert?
    val area = LocalFocusArea.current
    val rescueToken = remember { FocusSpot() }
    rescueToken.name = qaName; rescueToken.area = area
    androidx.compose.runtime.DisposableEffect(Unit) { FocusRescue.attached(rescueToken); onDispose { FocusRescue.detached(rescueToken) } }
    val qaMod = Modifier.qaPos(qaName)
    // Test: ändert sich die Aufschrift eines markierten Knopfs (z. B. „⬇ 45 %“ → „✓ Auf dem Gerät“), neu melden –
    // sonst sucht der Test mit dem alten Namen
    if (qaName != null && de.aze.iptv.BuildConfig.TEST_HOOKS) {
        androidx.compose.runtime.LaunchedEffect(qaName) { if (focused) qaLog("FOCUS $qaName") }
    }
    // Handy/Tablet (Aziz 24.12.): der helle Rahmen gehört zur Fernbedienung – mit dem Finger gibt es keinen „markierten“
    // Knopf. Stattdessen gibt der Knopf beim Drücken sichtbar nach.
    val touchUi = Device.isTouch
    val press = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val pressed = if (touchUi) press.collectIsPressedAsState() else NOT_PRESSED
    val fingers = touchUi && androidx.compose.ui.platform.LocalInputModeManager.current.inputMode == androidx.compose.ui.input.InputMode.Touch
    var longFired by remember { mutableStateOf(false) }
    // Nur auf OK reagieren, wenn der Tastendruck auch hier begonnen hat
    // (sonst würde das Loslassen eines langen OK, das ein Menü geöffnet hat, sofort etwas auslösen).
    var downSeen by remember { mutableStateOf(false) }
    Box(
        modifier = Modifier.focusRequester(rescueToken.req).then(modifier)
            .then(
                if (area == null) Modifier else Modifier.onPlaced { c ->
                    runCatching {
                        area.origin?.takeIf { it.isAttached && c.isAttached }?.let { o ->
                            val p = o.localPositionOf(c, androidx.compose.ui.geometry.Offset.Zero)
                            rescueToken.x = p.x; rescueToken.y = p.y
                            rescueToken.w = c.size.width.toFloat(); rescueToken.h = c.size.height.toFloat()
                        }
                    }
                },
            )
            .then(qaMod)
            .then(
                // Test: Knöpfe, die für den Finger zu klein sind
                if (!touchUi || !de.aze.iptv.BuildConfig.TEST_HOOKS || qaName == null) Modifier else Modifier.onSizeChanged { s ->
                    val d = android.content.res.Resources.getSystem().displayMetrics.density
                    if (s.height > 0 && s.height < 40 * d) qaLog("KLEIN $qaName ${(s.height / d).toInt()} dp")
                },
            )
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) FocusRescue.gained(rescueToken) else FocusRescue.released(rescueToken)
                if (it.isFocused) onFocus?.invoke()
                if (it.isFocused && qaName != null && de.aze.iptv.BuildConfig.TEST_HOOKS) qaLog("FOCUS $qaName")
            }
            .onPreviewKeyEvent { e ->
                if (!isOkKey(e.key)) return@onPreviewKeyEvent false
                when (e.type) {
                    KeyEventType.KeyDown -> {
                        if (e.nativeKeyEvent.repeatCount == 0) {
                            longFired = false
                            downSeen = true
                        } else if (downSeen && !longFired && onLongClick != null) {
                            longFired = true
                            onLongClick()
                        }
                        true
                    }
                    KeyEventType.KeyUp -> {
                        if (downSeen && !longFired) onClick()
                        longFired = false
                        downSeen = false
                        true
                    }
                    else -> false
                }
            }
            .then(
                if (touchUi) Modifier.combinedClickable(interactionSource = press, indication = null, onClick = onClick, onLongClick = onLongClick)
                else Modifier.combinedClickable(onClick = onClick, onLongClick = onLongClick),
            )
            .then(if (touchUi) Modifier.graphicsLayer { if (pressed.value) { alpha = 0.72f; scaleX = 0.97f; scaleY = 0.97f } } else Modifier),
    ) {
        content(focused && !fingers)
    }
}

/** Einfache Schaltfläche im Stil der Entwürfe. */
@Composable
fun TvButton(
    label: String,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    danger: Boolean = false,
    /** Linien-Symbol vor der Aufschrift (Film-Details: Abspielen, Trailer, Vormerken …) */
    icon: LineIcon? = null,
    /** wichtigster Knopf der Seite (Abspielen): markiert bzw. auf dem Handy immer weiß, sonst kräftig blau */
    primary: Boolean = false,
    onClick: () -> Unit,
) {
    // in einem Fenster (Aziz 08.12.): Karte mit Farbschimmer + Symbol im Farbkreis, wie Schnellmenü/Startauswahl
    val window = LocalWindowTint.current
    if (window != null) {
        WindowButton(label, modifier, selected, danger, icon, window, onClick)
        return
    }
    Focusable(modifier = modifier, onClick = onClick, qaName = label.trim()) { focused ->
        val shape = RoundedCornerShape(Palette.radius + 2.dp)
        val white = primary && (focused || Device.isTouch)
        val fg = when {
            white -> Color(0xFF07101F)
            focused -> Palette.OnFocus
            danger -> Palette.Error
            else -> Palette.Text
        }
        Box(
            modifier = Modifier
                .heightIn(min = 38.dp + Device.touchPad)
                .then(
                    when {
                        white -> Modifier.shadow(if (focused) 14.dp else 0.dp, shape, ambientColor = Tints.Film, spotColor = Tints.Film).background(Color.White, shape)
                        primary -> Modifier.background(Tints.Film.copy(alpha = 0.32f), shape).border(1.5.dp, Tints.Film.copy(alpha = 0.8f), shape)
                        focused -> Modifier.focusGlow(shape)
                        selected -> Modifier
                            // gewählt ≠ markiert (Aziz 23.12.: alles stimmig): gefüllt mit zartem Rand; den hellen Rahmen
                            // trägt überall nur, was gerade markiert ist
                            .background(Palette.Highlight.copy(alpha = 0.26f), shape)
                            .border(1.dp, Palette.Highlight.copy(alpha = 0.45f), shape)
                        else -> Modifier
                            .background(Palette.Panel.copy(alpha = 0.75f), shape)
                            .border(1.dp, Palette.Line.copy(alpha = 0.7f), shape)
                    },
                )
                .padding(PaddingValues(horizontal = 14.dp, vertical = 7.dp)),
            contentAlignment = Alignment.Center,
        ) {
            if (icon == null) GlyphText(label, color = fg, fontSize = 14.sp, fontWeight = if (focused || selected) FontWeight.SemiBold else FontWeight.Medium)
            else Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LineIconView(icon, if (focused || white) fg else if (danger) Palette.Error else Palette.Accent, size = 18.dp, weight = 1.9f)
                GlyphText(label, color = fg, fontSize = 14.sp, fontWeight = if (focused || selected) FontWeight.SemiBold else FontWeight.Medium)
            }
        }
    }
}


/** [TvButton] in einem Fenster: Karte mit Farbschimmer, Symbol im Farbkreis, markiert heller Rahmen + farbiger Schatten */
@Composable
private fun WindowButton(
    label: String, modifier: Modifier, selected: Boolean, danger: Boolean, icon: LineIcon?, window: androidx.compose.ui.graphics.Color, onClick: () -> Unit,
) {
    val tint = windowButtonTint(label, danger, window)
    val ic = icon ?: windowButtonIcon(label)
    Focusable(modifier = modifier, onClick = onClick, qaName = label.trim()) { focused ->
        val shape = RoundedCornerShape(14.dp)
        Row(
            Modifier
                .heightIn(min = 42.dp + Device.touchPad)
                .focusGrow(focused, 0.04f)
                .glowCard(tint, focused, shape, strength = if (selected) 1.4f else 0.9f)
                .padding(start = if (ic != null) 7.dp else 16.dp, end = 16.dp, top = 5.dp, bottom = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            if (ic != null) IconDisc(ic, tint, 28.dp, focused)
            GlyphText(
                label, color = if (danger && !focused) Palette.Error else Palette.Text, fontSize = 14.sp,
                fontWeight = if (focused || selected) FontWeight.SemiBold else FontWeight.Medium,
            )
        }
    }
}

/** Nur im Test-Build: Position eines antippbaren Elements ins Protokoll (Emulator-Test tippt dort hin). */
@Composable
fun Modifier.qaPos(name: String?): Modifier {
    if (!de.aze.iptv.BuildConfig.TEST_HOOKS || name == null) return this
    var last by remember { mutableStateOf("") }
    val view = androidx.compose.ui.platform.LocalView.current
    androidx.compose.runtime.DisposableEffect(name) { onDispose { qaLog("GONE $name") } }
    return this.onGloballyPositioned { c ->
        // Fenster-Versatz dazu (Dialoge liegen in einem eigenen Fenster)
        val off = IntArray(2).also { view.getLocationOnScreen(it) }
        val p = c.positionInWindow(); val vis = c.boundsInWindow()
        // Nur ein Rand schaut noch aus der Liste: die Mitte läge außerhalb und ein Tipp ginge ins Leere → Mitte des sichtbaren Teils
        val mid = androidx.compose.ui.geometry.Offset(p.x + c.size.width / 2, p.y + c.size.height / 2)
        val at = if (vis.height >= 10f && vis.width >= 10f && !vis.contains(mid)) vis.center else mid
        val line = "POS $name|${(off[0] + at.x).toInt()}|${(off[1] + at.y).toInt()}|${minOf(vis.height, vis.width).toInt()}|${vis.width.toInt()}"
        if (line != last) { last = line; qaLog(line) }
    }
}


/** Tablet/Handy: Link direkt antippen und im Browser öffnen (Fernseher ohne Browser brauchen das nicht). */
@Composable
fun LinkOpenButton(url: String, label: String = "🔗 Im Browser öffnen") {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val touch = Device.isTouch
    if (!touch || url.isBlank()) return
    TvButton(label, onClick = {
        qaLog("OPEN_URL $url")
        runCatching {
            ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url))
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure { android.widget.Toast.makeText(ctx, tr("Kein Browser gefunden"), android.widget.Toast.LENGTH_LONG).show() }
    })
}


/** Kurze Meldung unten in der Mitte (5 s, dann weg). Nimmt nie die Markierung. */
@Composable
fun MessageToast(app: de.aze.iptv.AppController) {
    val msg = app.message
    androidx.compose.runtime.LaunchedEffect(msg) {
        if (msg != null) { kotlinx.coroutines.delay(5_000); if (app.message == msg) app.message = null }
    }
    androidx.compose.animation.AnimatedVisibility(
        visible = msg != null,
        enter = androidx.compose.animation.fadeIn(),
        exit = androidx.compose.animation.fadeOut(),
        modifier = Modifier.fillMaxSize(),
    ) {
        var last by remember { mutableStateOf("") }
        if (msg != null) last = msg
        Box(Modifier.fillMaxSize().padding(bottom = 28.dp, start = 24.dp, end = 24.dp), contentAlignment = Alignment.BottomCenter) {
            // Aziz 08.12.: Meldung im neuen Look – Karte mit Farbschimmer, Symbol im Farbkreis
            Row(
                Modifier
                    .widthIn(max = 720.dp)
                    .windowCard(Tints.Mint, radius = 18.dp)
                    .padding(start = 10.dp, end = 18.dp, top = 9.dp, bottom = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                IconDisc(LineIcon.INFO, Tints.Mint, 32.dp)
                GlyphText(last, color = Palette.Text, fontSize = 15.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
