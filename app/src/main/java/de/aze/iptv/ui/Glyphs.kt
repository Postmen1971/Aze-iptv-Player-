package de.aze.iptv.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.DeviceFontFamilyName
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.em

/**
 * Einheitliche Symbole (Aziz 30.11.): Zeichen wie ★ ⬇ ✓ ↺ ☰ ▲ ▼ ◀ ▶ in Texten werden als Linien-Symbole
 * gleicher Strichstärke gezeichnet – die Schrift-Zeichen sahen je nach Gerät anders aus (mal Emoji, mal winzig).
 *
 * Die Texte selbst bleiben gleich (auch fürs Protokoll und den Emulator-Test): nur die Anzeige ändert sich.
 */
object Glyphs {
    /** Zeichen (als Unicode-Codepunkt, auch Emoji außerhalb der Grundebene wie 📺 🔍) → Linien-Symbol */
    private val icons: Map<Int, LineIcon> = mapOf(
        '★'.code to LineIcon.STAR,
        '⬇'.code to LineIcon.DOWNLOAD,
        '✓'.code to LineIcon.CHECK,
        '↺'.code to LineIcon.RECENT,
        '⟳'.code to LineIcon.FORWARD,
        '☰'.code to LineIcon.MENU,
        '▲'.code to LineIcon.UP,
        '▼'.code to LineIcon.DOWN,
        '◀'.code to LineIcon.LEFT,
        '▶'.code to LineIcon.RIGHT,
        '✕'.code to LineIcon.CLOSE,
        '⏸'.code to LineIcon.PAUSE,
        // bunte Emoji in Knöpfen (Touch-Leisten) – einheitlich als Linien-Symbol (Optik-Durchsicht 02.12.)
        0x1F4FA to LineIcon.TV,        // 📺
        0x1F50D to LineIcon.SEARCH,    // 🔍
        0x2699 to LineIcon.SETTINGS,   // ⚙
        0x26BD to LineIcon.FOOTBALL,   // ⚽
        0x22EF to LineIcon.MORE,       // ⋯
        0x1F512 to LineIcon.LOCK,      // 🔒 gesperrt
    )

    fun has(text: String): Boolean {
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            if (cp in icons) return true
            i += Character.charCount(cp)
        }
        return false
    }

    /**
     * Welches Symbol an Stelle [i]: „▶ Weiterschauen“ (▶ vorn mit Leerzeichen dahinter) = Abspielen,
     * sonst ist ▶ die Pfeiltaste nach rechts („◀ ▶ wählen“, „▶ zu den Sendern“).
     */
    fun iconAt(text: String, i: Int): LineIcon? {
        val cp = text.codePointAt(i)
        if (cp == '▶'.code && text.substring(0, i).isBlank() && i + 1 < text.length && text[i + 1] == ' ') return LineIcon.PLAY
        return icons[cp]
    }

    /** Text mit Platzhaltern an den Symbol-Stellen; das Zeichen selbst bleibt als Ersatztext (Bedienungshilfen, Test) */
    fun build(text: String): Pair<AnnotatedString, Map<String, LineIcon>> {
        val used = HashMap<String, LineIcon>()
        val a = buildAnnotatedString {
            var i = 0
            while (i < text.length) {
                val cp = text.codePointAt(i)
                val n = Character.charCount(cp)
                val icon = iconAt(text, i)
                if (icon == null) {
                    // Variante-Zeichen (U+FE0F) direkt hinter einem ersetzten Emoji weglassen
                    if (!(cp == 0xFE0F && i > 0 && iconAt(text, text.offsetByCodePoints(i, -1)) != null)) append(text, i, i + n)
                } else {
                    val id = "g" + icon.name
                    used[id] = icon
                    appendInlineContent(id, text.substring(i, i + n))
                }
                i += n
            }
        }
        return a to used
    }
}

/**
 * Schrift der Sendernamen, etwas schmaler als die normale (Aziz 30.11.). „sans-serif-condensed“ (Roboto Condensed)
 * ist auf jedem Android schon eingebaut – es wird nichts geladen, das Umschalten bleibt gleich schnell.
 * Fehlt sie auf einem Gerät, nimmt Android einfach die normale Schrift.
 */
@OptIn(ExperimentalTextApi::class)
val ChannelFont: FontFamily = FontFamily(
    Font(DeviceFontFamilyName("sans-serif-condensed"), FontWeight.Normal),
    Font(DeviceFontFamilyName("sans-serif-condensed"), FontWeight.Medium),
    Font(DeviceFontFamilyName("sans-serif-condensed"), FontWeight.SemiBold),
    Font(DeviceFontFamilyName("sans-serif-condensed"), FontWeight.Bold),
)

/**
 * Wie [Text], zeichnet aber die Symbol-Zeichen aus [Glyphs] als Linien-Symbole in der Textfarbe.
 * Ohne solche Zeichen ist es ein ganz normales [Text] (kein Mehraufwand).
 */
@Composable
fun GlyphText(
    textDe: String,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    fontSize: TextUnit = TextUnit.Unspecified,
    fontWeight: FontWeight? = null,
    fontFamily: FontFamily? = null,
    textAlign: TextAlign? = null,
    lineHeight: TextUnit = TextUnit.Unspecified,
    overflow: TextOverflow = TextOverflow.Clip,
    maxLines: Int = Int.MAX_VALUE,
) {
    // in der gewählten Sprache (einmal übersetzen, dann direkt zeichnen)
    @Suppress("UNUSED_VARIABLE") val lt = I18n.tick
    val text = I18n.tr(textDe)
    if (!Glyphs.has(text)) {
        androidx.compose.material3.Text(
            text, modifier = modifier, color = color, fontSize = fontSize, fontWeight = fontWeight, fontFamily = fontFamily,
            textAlign = textAlign, lineHeight = lineHeight, overflow = overflow, maxLines = maxLines,
        )
        return
    }
    val built = remember(text) { Glyphs.build(text) }
    // fett geschriebener Text → Symbol etwas kräftiger
    val weight = if (fontWeight != null && fontWeight.weight >= 600) 2.3f else 2.0f
    val ink = if (color == Color.Unspecified) Palette.Text else color
    val inline = remember(built, ink, weight) {
        built.second.mapValues { (_, icon) ->
            InlineTextContent(Placeholder(1.15.em, 1.15.em, PlaceholderVerticalAlign.TextCenter)) {
                Canvas(Modifier.fillMaxSize()) { drawLineIcon(icon, ink, weight) }
            }
        }
    }
    Text(
        built.first, modifier = modifier, color = color, fontSize = fontSize, fontWeight = fontWeight, fontFamily = fontFamily,
        textAlign = textAlign, lineHeight = lineHeight, overflow = overflow, maxLines = maxLines, inlineContent = inline,
    )
}
