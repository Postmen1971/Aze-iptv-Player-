package de.aze.iptv.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit

/**
 * Sprachen der App (Aziz 16.12.: „Deutsch, Türkisch und Englisch – App und GitHub“).
 *
 * Die Texte stehen im Code weiter auf Deutsch. Beim Zeichnen ([Text], [GlyphText]) übersetzt [tr] sie nach
 * `assets/i18n.tsv` (Spalten: Deutsch, Englisch, Türkisch). Zusammengesetzte Texte („5 Treffer“) laufen über
 * Vorlagen mit Platzhaltern: `{} Treffer` → `{} results`; `{1}`, `{2}` setzen die Teile in anderer Reihenfolge ein.
 * Fehlt eine Übersetzung, bleibt der deutsche Text stehen (nie leer). Deutsch: keinerlei Mehraufwand.
 * Die Test-Namen (qaName) bleiben deutsch – übersetzt wird nur, was man sieht.
 */
object I18n {
    const val DE = "de"
    const val EN = "en"
    const val TR = "tr"

    /** gerade gezeigte Sprache */
    @Volatile var lang: String = DE
        private set

    /** ändert sich bei jedem Sprachwechsel – alle Texte lesen ihn und werden neu gezeichnet */
    var tick by mutableIntStateOf(0)
        private set

    private class Tpl(val regex: Regex, val target: String)

    private var exact: Map<String, String> = emptyMap()
    private var byHead: Map<String, List<Tpl>> = emptyMap()
    private var byTail: Map<String, List<Tpl>> = emptyMap()
    private val cache = object : LinkedHashMap<String, String>(1024, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?) = size > 6000
    }

    /** Test-Build: nicht übersetzte Texte einmal melden (Liste im Emulator-Test) */
    private val missing = HashSet<String>()

    val locale: java.util.Locale
        get() = when (lang) { EN -> java.util.Locale.UK; TR -> java.util.Locale("tr", "TR"); else -> java.util.Locale.GERMANY }

    /** Name der Sprache in ihr selbst */
    fun nameOf(l: String) = when (l) { EN -> "English"; TR -> "Türkçe"; else -> "Deutsch" }

    /** Sprache aus der Einstellung ("" = wie das Gerät: Deutsch, Türkisch, sonst Englisch) */
    fun resolve(setting: String): String = when (setting) {
        DE, EN, TR -> setting
        else -> when (java.util.Locale.getDefault().language) { "de" -> DE; "tr" -> TR; else -> EN }
    }

    /** Sprache setzen und Übersetzungen laden (schnell: einmal die Tabelle lesen) */
    fun apply(context: android.content.Context, wanted: String) {
        if (wanted == lang && (wanted == DE || exact.isNotEmpty())) return
        if (wanted == DE) {
            exact = emptyMap(); byHead = emptyMap(); byTail = emptyMap()
        } else {
            val col = if (wanted == EN) 1 else 2
            val ex = HashMap<String, String>(4096)
            val head = HashMap<String, MutableList<Tpl>>()
            val tail = HashMap<String, MutableList<Tpl>>()
            runCatching {
                context.assets.open("i18n.tsv").bufferedReader(Charsets.UTF_8).useLines { lines ->
                    lines.forEach { line ->
                        if (line.isBlank() || line.startsWith("#")) return@forEach
                        val p = line.split('\t')
                        val de = unescape(p[0])
                        val to = p.getOrNull(col)?.let { unescape(it) }?.takeIf { it.isNotEmpty() } ?: return@forEach
                        if (!de.contains("{}")) { ex[de] = to; return@forEach }
                        val parts = de.split("{}")
                        val first = parts.first()
                        val last = parts.last()
                        if (first.isEmpty() && last.isEmpty() && parts.size <= 2) return@forEach
                        // „{} Sender“, „{} Treffer“ …: vorne steht eine Zahl – sonst würde aus der Gruppe „Viele Sender“
                        // „Viele channels“ (Emulator-Test 17.12.)
                        val countFirst = first.isEmpty() && parts.size > 1 && parts[1].startsWith(" ") &&
                            parts[1].trim().split(' ', '/', ')').firstOrNull()?.trimEnd('.', ',', ':') in COUNT_WORDS
                        val rx = Regex(
                            parts.mapIndexed { i, part -> Regex.escape(part) + if (i < parts.size - 1) (if (i == 0 && countFirst) "(\\d[\\d.,]*)" else "(.+?)") else "" }
                                .joinToString("").let { "^$it$" },
                            RegexOption.DOT_MATCHES_ALL,
                        )
                        val tpl = Tpl(rx, to)
                        if (first.length >= 2) head.getOrPut(first.take(2)) { ArrayList() }.add(tpl)
                        else tail.getOrPut(last.takeLast(2)) { ArrayList() }.add(tpl)
                    }
                }
            }
            exact = ex; byHead = head; byTail = tail
        }
        synchronized(cache) { cache.clear() }
        lang = wanted
        tick++
        qaLog("I18N $wanted ${exact.size + byHead.values.sumOf { it.size } + byTail.values.sumOf { it.size }}")
    }

    /** Text in der gewählten Sprache (Deutsch: unverändert) */
    fun tr(s: String): String {
        if (lang == DE || s.isEmpty()) return s
        exact[s]?.let { return it }
        synchronized(cache) { cache[s] }?.let { return it }
        val r = translate(s)
        synchronized(cache) { cache[s] = r }
        if (r === s && de.aze.iptv.BuildConfig.TEST_HOOKS && looksGerman(s)) synchronized(missing) {
            if (missing.size < 400 && missing.add(s)) qaLog("I18N_FEHLT " + s.replace('\n', ' ').take(160))
        }
        return r
    }

    /** Wörter nach einer Zahl vorne („{} Sender“) */
    private val COUNT_WORDS = setOf(
        "Sender", "Gruppen", "Filme", "Serien", "Treffer", "Kategorien", "Playlists", "Favoriten", "Downloads", "Staffeln",
        "Folgen", "Inhalte", "Einträge", "Filme/Folgen", "Sekunde", "Sekunden", "Bildlücken", "Wächter-Eingriffe", "Fehler",
        "nahtlose", "weitere", "KANÄLE", "ausgeblendet", "von", "Tage", "Bilder", "Stimmen", "Einträge",
    )

    private fun translate(s: String): String {
        fromTemplate(s)?.let { return it }
        // Zeichen vorne („▶  “, „+ “, „★ “): den Rest übersetzen
        val lead = s.indexOfFirst { it.isLetterOrDigit() || it == '„' || it == '“' || it == '"' }
        if (lead in 1 until s.length) {
            val rest = s.substring(lead)
            val t = exact[rest] ?: fromTemplate(rest) ?: composed(rest)
            if (t != null && t != rest) return s.substring(0, lead) + t
        }
        composed(s)?.let { return it }
        // zusammengesetzt mit „ · “, „ – “ oder Zeilen: Teil für Teil
        for (sep in arrayOf("\n", " · ", " – ")) {
            if (s.contains(sep)) {
                val parts = s.split(sep)
                val out = parts.map { p -> exact[p] ?: fromTemplate(p) ?: p }
                if (out.zip(parts).any { (a, b) -> a !== b }) return out.joinToString(sep)
            }
        }
        return s
    }

    /**
     * Aus Stücken zusammengesetzte Sätze („Text A“ + wenn … „ Text B“): vorne das längste bekannte Stück (mind. 12 Zeichen)
     * suchen, den Rest genauso. Teilstücke enden an Leerzeichen oder Satzzeichen.
     */
    private fun composed(s: String, depth: Int = 0): String? {
        if (s.length < 14 || depth > 4) return null
        var k = s.length - 1
        while (k >= 12) {
            val c = s[k]
            val prev = s[k - 1]
            if (c == ' ' || c == '.' || c == ',' || c == ';' || prev == ' ' || prev == '.') {
                val head = s.substring(0, k)
                val t = exact[head]
                if (t != null) {
                    val rest = s.substring(k)
                    val r = exact[rest] ?: fromTemplate(rest) ?: composed(rest, depth + 1)
                        ?: rest.trim().let { tr -> exact[tr]?.let { rest.substring(0, rest.indexOf(tr)) + it } }
                        ?: rest
                    return t + r
                }
            }
            k--
        }
        return null
    }

    private fun fromTemplate(s: String): String? {
        val list = (byHead[s.take(2)].orEmpty()) + (byTail[s.takeLast(2)].orEmpty())
        for (t in list) {
            val m = t.regex.matchEntire(s) ?: continue
            val vals = m.groupValues.drop(1).map { v -> exact[v] ?: v }
            var i = 0
            val out = StringBuilder()
            var k = 0
            val tg = t.target
            while (k < tg.length) {
                if (tg[k] == '{') {
                    val end = tg.indexOf('}', k)
                    if (end > k) {
                        val inner = tg.substring(k + 1, end)
                        val idx = if (inner.isEmpty()) i++ else inner.toIntOrNull()?.minus(1)
                        if (idx != null) { out.append(vals.getOrElse(idx) { "" }); k = end + 1; continue }
                    }
                }
                out.append(tg[k]); k++
            }
            return out.toString()
        }
        return null
    }

    private fun unescape(s: String) = s.replace("\\n", "\n").replace("\\t", "\t")

    private val germanHint = Regex("[äöüÄÖÜß]|\\b(der|die|das|und|nicht|mit|für|ist|wird|Sender|Filme|Serien|Zurück|Schließen|Einstellungen|Suchen|Gruppe)\\b")
    private fun looksGerman(s: String) = germanHint.containsMatchIn(s)
}

/** Kurzform für Texte, die nicht über [Text] gezeichnet werden (z. B. Meldungen, Benachrichtigungen) */
fun tr(s: String): String = I18n.tr(s)

/**
 * Wie Material3-[androidx.compose.material3.Text], aber in der gewählten Sprache. Im Paket `ui` ersetzt es den
 * Material-Text (dort ohne dessen Import), so laufen alle sichtbaren Texte durch die Übersetzung.
 */
@Composable
fun Text(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    fontSize: TextUnit = TextUnit.Unspecified,
    fontStyle: FontStyle? = null,
    fontWeight: FontWeight? = null,
    fontFamily: FontFamily? = null,
    letterSpacing: TextUnit = TextUnit.Unspecified,
    textDecoration: TextDecoration? = null,
    textAlign: TextAlign? = null,
    lineHeight: TextUnit = TextUnit.Unspecified,
    overflow: TextOverflow = TextOverflow.Clip,
    softWrap: Boolean = true,
    maxLines: Int = Int.MAX_VALUE,
    minLines: Int = 1,
    onTextLayout: ((TextLayoutResult) -> Unit)? = null,
    style: TextStyle = androidx.compose.material3.LocalTextStyle.current,
) {
    @Suppress("UNUSED_VARIABLE") val t = I18n.tick
    androidx.compose.material3.Text(
        I18n.tr(text), modifier = modifier, color = color, fontSize = fontSize, fontStyle = fontStyle, fontWeight = fontWeight,
        fontFamily = fontFamily, letterSpacing = letterSpacing, textDecoration = textDecoration, textAlign = textAlign,
        lineHeight = lineHeight, overflow = overflow, softWrap = softWrap, maxLines = maxLines, minLines = minLines,
        onTextLayout = onTextLayout, style = style,
    )
}

/** Text mit Auszeichnungen (ohne Übersetzung – der Inhalt wird vorher übersetzt zusammengebaut) */
@Composable
fun Text(
    text: AnnotatedString,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    fontSize: TextUnit = TextUnit.Unspecified,
    fontStyle: FontStyle? = null,
    fontWeight: FontWeight? = null,
    fontFamily: FontFamily? = null,
    letterSpacing: TextUnit = TextUnit.Unspecified,
    textDecoration: TextDecoration? = null,
    textAlign: TextAlign? = null,
    lineHeight: TextUnit = TextUnit.Unspecified,
    overflow: TextOverflow = TextOverflow.Clip,
    softWrap: Boolean = true,
    maxLines: Int = Int.MAX_VALUE,
    minLines: Int = 1,
    inlineContent: Map<String, androidx.compose.foundation.text.InlineTextContent> = mapOf(),
    onTextLayout: (TextLayoutResult) -> Unit = {},
    style: TextStyle = androidx.compose.material3.LocalTextStyle.current,
) {
    androidx.compose.material3.Text(
        text, modifier = modifier, color = color, fontSize = fontSize, fontStyle = fontStyle, fontWeight = fontWeight,
        fontFamily = fontFamily, letterSpacing = letterSpacing, textDecoration = textDecoration, textAlign = textAlign,
        lineHeight = lineHeight, overflow = overflow, softWrap = softWrap, maxLines = maxLines, minLines = minLines,
        inlineContent = inlineContent, onTextLayout = onTextLayout, style = style,
    )
}
