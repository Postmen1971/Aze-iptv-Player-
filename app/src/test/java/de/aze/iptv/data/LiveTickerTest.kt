package de.aze.iptv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Liveticker (Aziz 12.12.) */
class LiveTickerTest {
    private fun m(id: String, score: String?, status: String = "67", live: Boolean = true, kickoff: Long = 0L, league: String = "Bundesliga") =
        TodayMatch(id, league, "Heim $id", "Gast $id", kickoff, status, score, live)

    @Test
    fun torErkannt() {
        val before = mapOf("1" to "1:0", "2" to "0:0")
        val g = LiveTicker.goals(before, listOf(m("1", "2:0"), m("2", "0:1")))
        assertEquals(2, g.size)
        assertEquals(true, g[0].home)
        assertEquals(false, g[1].home)
    }

    @Test
    fun ersteAbfrageUndKorrekturMeldenNichts() {
        // Spiel war vorher nicht bekannt → kein Tor (sonst käme beim Einschalten zu jedem Spiel ein „Tor“)
        assertTrue(LiveTicker.goals(emptyMap(), listOf(m("1", "3:2"))).isEmpty())
        // Tor zurückgenommen (VAR) → nichts melden
        assertTrue(LiveTicker.goals(mapOf("1" to "2:1"), listOf(m("1", "1:1"))).isEmpty())
        // gleicher Stand → nichts
        assertTrue(LiveTicker.goals(mapOf("1" to "2:1"), listOf(m("1", "2:1"))).isEmpty())
    }

    @Test
    fun spielBeginntMitTor() {
        // vorher noch kein Stand (nicht begonnen) → zählt als 0:0
        val g = LiveTicker.goals(mapOf("1" to null), listOf(m("1", "1:0", "3")))
        assertEquals(1, g.size)
        assertEquals(true, g[0].home)
        // vorher kein Stand, jetzt 0:0 → kein Tor
        assertTrue(LiveTicker.goals(mapOf("1" to null), listOf(m("1", "0:0", "1"))).isEmpty())
    }

    @Test
    fun zeile() {
        assertEquals("Heim 1 2:1 Gast 1 · 67'", LiveTicker.line(m("1", "2:1")))
        assertEquals("Heim 1 0:0 Gast 1 · HZ", LiveTicker.line(m("1", "0:0", "HZ")))
        assertEquals("Heim 1 1:1 Gast 1 · 45+2", LiveTicker.line(m("1", "1:1", "45+2")))
        assertNull(LiveTicker.parse("x:1"))
    }

    @Test
    fun abfrageTakt() {
        val now = 1_000_000_000L
        assertEquals(45_000L, LiveTicker.nextPollMs(listOf(m("1", "0:0")), now))
        // nächster Anstoß in 1 h → bis 3 min vorher, höchstens 15 min
        assertEquals(15 * 60_000L, LiveTicker.nextPollMs(listOf(m("1", null, "", false, now + 3_600_000L)), now))
        // Anstoß in 5 min → in 2 min wieder fragen
        assertEquals(2 * 60_000L, LiveTicker.nextPollMs(listOf(m("1", null, "", false, now + 5 * 60_000L)), now))
        // keine Spiele → 15 min
        assertEquals(15 * 60_000L, LiveTicker.nextPollMs(emptyList(), now))
    }

    @Test
    fun nurGrosseLigen() {
        val zweite = m("9", "1:0", league = "2. Bundesliga")
        assertTrue(LiveTicker.goals(mapOf("9" to "0:0"), listOf(zweite)).isEmpty())
        assertTrue(LiveTicker.shown(listOf(zweite, m("8", "0:0", league = "3. Liga"))).isEmpty())
        assertEquals(1, LiveTicker.shown(listOf(zweite, m("1", "0:0", league = "Süper Lig"))).size)
        // nur ein Zweitliga-Spiel läuft → trotzdem langsamer Takt
        assertEquals(15 * 60_000L, LiveTicker.nextPollMs(listOf(zweite), 1_000_000_000L))
    }

    @Test
    fun schalter() {
        assertEquals(LiveTicker.GOALS, LiveTicker.next(LiveTicker.OFF))
        assertEquals(LiveTicker.OFF, LiveTicker.next(LiveTicker.GOALS))
        assertEquals(LiveTicker.OFF, LiveTicker.next(LiveTicker.ON))
        assertEquals("an", LiveTicker.label(LiveTicker.GOALS))
        assertEquals("aus", LiveTicker.label(LiveTicker.OFF))
    }
}
