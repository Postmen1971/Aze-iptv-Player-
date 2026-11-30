package de.aze.iptv.data

import java.net.HttpURLConnection
import java.net.URL

/**
 * Film/Folge lässt sich nicht abspielen („Dieses Format kann das Gerät nicht abspielen“, Fehler 3003 – Aziz 30.11.):
 * die ersten Bytes ansehen, um zu erkennen, WAS der Anbieter da schickt. Häufige Ursachen:
 * eine HLS-Liste hinter einer .mp4/.mkv-Adresse (dann mit HLS nochmal versuchen), eine Textseite statt der Datei
 * (z. B. „zu viele Verbindungen“) oder ein Format, das der Player nicht kann (WMV, RealMedia).
 * [detect] ist ohne Android (Unit-Test VodProbeTest).
 */
object VodProbe {
    enum class Kind(val label: String) {
        HLS("HLS-Liste"),
        HTML("Textseite"),
        TEXT("Text"),
        ASF("WMV/ASF"),
        RM("RealMedia"),
        AVI("AVI"),
        MKV("MKV/WebM"),
        MP4("MP4/MOV"),
        TS("TS"),
        FLV("FLV"),
        EMPTY("leer"),
        FAIL("nicht erreichbar"),
        OTHER("unbekannt"),
    }

    class Result(val kind: Kind, val http: Int, val contentType: String?) {
        /** fürs Protokoll: „HLS-Liste · HTTP 200 · application/vnd.apple.mpegurl“ (keine Adresse) */
        val line: String get() = listOfNotNull(kind.label, http.takeIf { it > 0 }?.let { "HTTP $it" }, contentType?.take(60)).joinToString(" · ")
    }

    fun detect(head: ByteArray, contentType: String?): Kind {
        val ct = contentType.orEmpty().lowercase()
        if (head.isEmpty()) return Kind.EMPTY
        fun at(i: Int, vararg b: Int) = head.size >= i + b.size && b.indices.all { head[i + it].toInt() and 0xFF == b[it] }
        fun ascii(i: Int, s: String) = head.size >= i + s.length && s.indices.all { head[i + it].toInt().toChar() == s[it] }
        // Text vorn (Leerzeichen/BOM überspringen)
        val text = String(head, 0, minOf(head.size, 1024), Charsets.ISO_8859_1)
        val lead = text.trimStart('\uFEFF', '\u00EF', '\u00BB', '\u00BF', ' ', '\r', '\n', '\t')
        if (lead.startsWith("#EXTM3U")) return Kind.HLS
        if (ct.contains("mpegurl")) return Kind.HLS
        val low = lead.take(300).lowercase()
        if (low.startsWith("<!doctype") || low.startsWith("<html") || low.contains("<html") || low.contains("<body") || ct.contains("text/html")) return Kind.HTML
        if (at(0, 0x30, 0x26, 0xB2, 0x75, 0x8E, 0x66, 0xCF, 0x11)) return Kind.ASF
        if (ascii(0, ".RMF")) return Kind.RM
        if (ascii(0, "RIFF") && ascii(8, "AVI")) return Kind.AVI
        if (at(0, 0x1A, 0x45, 0xDF, 0xA3)) return Kind.MKV
        if (ascii(4, "ftyp") || ascii(4, "moov") || ascii(4, "mdat") || ascii(4, "free") || ascii(4, "wide")) return Kind.MP4
        if (ascii(0, "FLV")) return Kind.FLV
        if (head[0].toInt() == 0x47 && (head.size < 189 || head[188].toInt() == 0x47)) return Kind.TS
        // fast nur druckbare Zeichen → Text (z. B. Fehlermeldung des Anbieters, JSON)
        val sample = head.take(512)
        val printable = sample.count { val c = it.toInt() and 0xFF; c == 9 || c == 10 || c == 13 || c in 32..126 || c >= 0xC0 }
        if (ct.startsWith("text/") || ct.contains("json") || printable >= sample.size * 0.95) return Kind.TEXT
        return Kind.OTHER
    }

    /** Ersten 4 KB holen (Range) – im Hintergrund aufrufen. Nie mit Adresse im Ergebnis. */
    fun probe(url: String): Result = runCatching {
        var current = url
        var conn: HttpURLConnection? = null
        var code = 0
        repeat(6) {
            val c = URL(current).openConnection() as HttpURLConnection
            c.instanceFollowRedirects = false
            c.connectTimeout = 8_000
            c.readTimeout = 8_000
            c.setRequestProperty("User-Agent", Http.USER_AGENT)
            c.setRequestProperty("Range", "bytes=0-4095")
            code = c.responseCode
            if (code in 300..399) {
                val loc = c.getHeaderField("Location")
                c.disconnect()
                if (loc == null) return Result(Kind.FAIL, code, null)
                current = URL(URL(current), loc).toString()
            } else {
                conn = c
                return@runCatching finish(c, code)
            }
        }
        conn?.disconnect()
        Result(Kind.FAIL, code, null)
    }.getOrElse { Result(Kind.FAIL, 0, it.javaClass.simpleName) }

    private fun finish(c: HttpURLConnection, code: Int): Result {
        try {
            val ct = c.contentType
            val stream = if (code >= 400) c.errorStream else c.inputStream
            val buf = ByteArray(4096)
            var n = 0
            stream?.use { s ->
                while (n < buf.size) {
                    val r = s.read(buf, n, buf.size - n)
                    if (r <= 0) break
                    n += r
                }
            }
            val kind = if (code >= 400) Kind.FAIL else detect(buf.copyOf(n), ct)
            return Result(kind, code, ct)
        } finally {
            c.disconnect()
        }
    }
}
