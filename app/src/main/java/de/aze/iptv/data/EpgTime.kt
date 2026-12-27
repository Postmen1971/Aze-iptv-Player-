package de.aze.iptv.data

/**
 * Zeitangaben der Programmzeitschrift („20261030190000 +0300“, ohne Leerzeichen, „+03:00“ oder ohne Angabe = UTC).
 * Von Hand gerechnet: der alte Weg legte je Sendung zwei Datums-Helfer an – bei hunderttausenden Sendungen sammelte sich
 * so viel Abfall im Speicher, dass die ganze App nach dem Start und beim Nachladen stockte (Durchsicht 27.12.).
 */
internal object EpgTime {
    /** Millisekunden seit 1970, 0 = nicht lesbar */
    fun parse(raw: String?): Long {
        if (raw == null) return 0L
        var i = 0
        val n = raw.length
        while (i < n && raw[i] <= ' ') i++
        if (n - i < 14) return 0L
        for (k in i until i + 14) if (raw[k] !in '0'..'9') return 0L
        fun num(at: Int, len: Int): Int { var v = 0; for (k in at until at + len) v = v * 10 + (raw[k] - '0'); return v }
        val t = days(num(i, 4), num(i + 4, 2), num(i + 6, 2)) * 86_400_000L +
            num(i + 8, 2) * 3_600_000L + num(i + 10, 2) * 60_000L + num(i + 12, 2) * 1_000L
        i += 14
        while (i < n && raw[i] <= ' ') i++
        if (i >= n || (raw[i] != '+' && raw[i] != '-')) return t
        val plus = raw[i] == '+'
        i++
        if (n - i < 2 || raw[i] !in '0'..'9' || raw[i + 1] !in '0'..'9') return t
        var off = num(i, 2) * 60
        i += 2
        if (i < n && raw[i] == ':') i++
        if (n - i >= 2 && raw[i] in '0'..'9' && raw[i + 1] in '0'..'9') off += num(i, 2)
        return if (plus) t - off * 60_000L else t + off * 60_000L
    }

    /** Tage seit 1.1.1970 (gregorianischer Kalender) */
    private fun days(y0: Int, m: Int, d: Int): Long {
        val y = if (m <= 2) y0 - 1 else y0
        val era = (if (y >= 0) y else y - 399) / 400
        val yoe = y - era * 400
        val doy = (153 * (m + (if (m > 2) -3 else 9)) + 2) / 5 + d - 1
        val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
        return era * 146_097L + doe - 719_468L
    }
}
