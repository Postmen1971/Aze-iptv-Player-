package de.aze.iptv.data

import org.junit.Assert.assertEquals
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

class EpgTimeTest {
    private val f = SimpleDateFormat("yyyyMMddHHmmss", Locale.ROOT).apply { timeZone = TimeZone.getTimeZone("UTC") }

    @Test fun wieDerKalender() {
        // jeden Tag über Schaltjahre hinweg, mit wechselnder Uhrzeit
        var t = f.parse("19991230013005")!!.time
        repeat(12_000) {
            assertEquals(t, EpgTime.parse(f.format(t)))
            t += 86_400_000L + 61_000L
        }
    }

    @Test fun zeitzonen() {
        val base = f.parse("20261030190000")!!.time
        assertEquals(base, EpgTime.parse("20261030190000"))
        assertEquals(base - 3 * 3_600_000L, EpgTime.parse("20261030190000 +0300"))
        assertEquals(base - 3 * 3_600_000L, EpgTime.parse("20261030190000+0300"))
        assertEquals(base - (3 * 60 + 30) * 60_000L, EpgTime.parse(" 20261030190000 +03:30"))
        assertEquals(base + 5 * 3_600_000L, EpgTime.parse("20261030190000 -0500"))
        assertEquals(base - 2 * 3_600_000L, EpgTime.parse("20261030190000 +02"))
    }

    @Test fun unlesbar() {
        for (s in listOf(null, "", "abc", "2026103019", "2026-10-30 19:00")) assertEquals(0L, EpgTime.parse(s))
    }
}
