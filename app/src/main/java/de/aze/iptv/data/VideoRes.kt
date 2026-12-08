package de.aze.iptv.data

import org.json.JSONObject

/**
 * Auflösung von Filmen und Folgen (Aziz 08.12.: „welche Auflösung der Film ausgestrahlt wird“ – beim Abspielen
 * und in den Details). Quellen, beste zuerst:
 *  1. beim Abspielen gemessen (echte Bildgröße des Players, auf dem Gerät gemerkt),
 *  2. Angabe des Anbieters (Xtream `info.video.width/height`, wie ffprobe sie liefert),
 *  3. Kürzel im Titel („4K“, „UHD“, „FHD“, „1080p“, „720p“) – nur grob, darum „laut Titel“.
 * Gespeichert/weitergereicht wird die Größe als „1920x1080“.
 */
object VideoRes {
    enum class From(val label: String) {
        MEASURED("beim Abspielen gemessen"),
        PROVIDER("laut Anbieter"),
        TITLE("laut Titel"),
    }

    class Info(val short: String, val klass: String, val size: String?, val from: From) {
        /** kurz für Abzeichen: „1080p · Full HD“ */
        val badge: String get() = "$short · $klass"
        /** ausführlich für die Details: „1080p (Full HD) · 1920 × 800 · laut Anbieter“ */
        val line: String get() = listOfNotNull("$short ($klass)", size, from.label).joinToString(" · ")
    }

    /** Zeilen wie bei Fernsehnormen: Breitbild 1920×800 zählt als 1080, 1440×1080 ebenso */
    fun lines(w: Int, h: Int): Int = maxOf(h, (w * 9 + 15) / 16)

    fun short(lines: Int): String = when {
        lines >= 1800 -> "4K"
        lines >= 1300 -> "1440p"
        lines >= 900 -> "1080p"
        lines >= 650 -> "720p"
        lines >= 560 -> "576p"
        lines >= 440 -> "480p"
        else -> "${lines}p"
    }

    fun klass(lines: Int): String = when {
        lines >= 1800 -> "Ultra HD"
        lines >= 1300 -> "Quad HD"
        lines >= 900 -> "Full HD"
        lines >= 650 -> "HD"
        else -> "SD"
    }

    fun encode(w: Int, h: Int): String? = if (w > 0 && h > 0) "${w}x$h" else null

    fun decode(s: String?): Pair<Int, Int>? {
        val m = Regex("""^\s*(\d{2,5})\s*[x×*]\s*(\d{2,5})\s*$""").find(s ?: return null) ?: return null
        val w = m.groupValues[1].toInt()
        val h = m.groupValues[2].toInt()
        return if (w in 16..16000 && h in 16..16000) w to h else null
    }

    /** Anbieter-Angabe aus `get_vod_info` → `info` bzw. aus `info` einer Folge */
    fun fromProvider(info: JSONObject?): String? {
        if (info == null) return null
        val v = info.optJSONObject("video")
        if (v != null) {
            val w = v.optInt("width").takeIf { it > 0 } ?: v.optInt("coded_width")
            val h = v.optInt("height").takeIf { it > 0 } ?: v.optInt("coded_height")
            encode(w, h)?.let { return it }
        }
        decode(info.optString("resolution").takeIf { it.isNotBlank() })?.let { (w, h) -> return encode(w, h) }
        return encode(info.optInt("width"), info.optInt("height"))
    }

    private val titleTags = listOf(
        Regex("""(?i)(^|[^a-z0-9])(4k|uhd|2160p?)([^a-z0-9]|$)""") to 2160,
        Regex("""(?i)(^|[^a-z0-9])(fhd|1080p?|full ?hd)([^a-z0-9]|$)""") to 1080,
        Regex("""(?i)(^|[^a-z0-9])(720p)([^a-z0-9]|$)""") to 720,
    )

    /** grob aus dem Titel – null, wenn nichts Eindeutiges drinsteht (bloßes „HD“ zählt nicht, das ist bei Anbietern mal 720, mal 1080) */
    fun fromTitle(name: String?): Int? {
        if (name.isNullOrBlank()) return null
        return titleTags.firstOrNull { (rx, _) -> rx.containsMatchIn(name) }?.second
    }

    fun info(size: String?, from: From): Info? {
        val (w, h) = decode(size) ?: return null
        val l = lines(w, h)
        return Info(short(l), klass(l), "$w × $h", from)
    }

    /** beste bekannte Angabe: gemessen → Anbieter → Titel */
    fun best(measured: String?, provider: String?, title: String?): Info? =
        info(measured, From.MEASURED)
            ?: info(provider, From.PROVIDER)
            ?: fromTitle(title)?.let { Info(short(it), klass(it), null, From.TITLE) }
}
