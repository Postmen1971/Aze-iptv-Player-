package de.aze.iptv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Liveticker (Aziz 12.12.) */
class LiveTickerTest {
    private fun m(id: String, score: String?, status: String = "67", live: Boolean = true, kickoff: Long = 0L, league: String = "Bundesliga") =
        TodayMatch(id, league, "Heim $id", "Gast $id", kickoff, status, score, live)

    private fun tracker(vararg start: TodayMatch) = LiveTicker.Tracker().also { assertTrue(it.update(start.toList()).isEmpty()) }
    private val GOAL = LiveTicker.Kind.GOAL
    private val REVOKED = LiveTicker.Kind.REVOKED

    @Test
    fun torErkannt() {
        val t = tracker(m("1", "1:0"), m("2", "0:0"))
        val g = t.update(listOf(m("1", "2:0"), m("2", "0:1")))
        assertEquals(listOf(GOAL, GOAL), g.map { it.kind })
        assertEquals(true, g[0].home)
        assertEquals(false, g[1].home)
        assertTrue(t.update(listOf(m("1", "2:0"), m("2", "0:1"))).isEmpty())
    }

    @Test
    fun ersteAbfrageMeldetNichts() {
        // Spiel war vorher nicht bekannt → kein Tor (sonst käme beim Einschalten zu jedem Spiel ein „Tor“)
        assertTrue(LiveTicker.Tracker().update(listOf(m("1", "3:2"), m("2", "1:0", "Ende", live = false))).isEmpty())
    }

    @Test
    fun torAberkannt() {
        // Aziz 22.12.: 2:0 gemeldet, Tor zählt nicht
        val t = tracker(m("1", "1:0"))
        assertEquals(1, t.update(listOf(m("1", "2:0"))).size)
        // erste Abfrage mit dem kleineren Stand: noch abwarten, zweite: melden
        assertTrue(t.update(listOf(m("1", "1:0"))).isEmpty())
        val r = t.update(listOf(m("1", "1:0"))).single()
        assertEquals(REVOKED, r.kind)
        assertEquals(true, r.home)
        assertEquals("2:0", r.was)
        assertEquals("1:0", r.match.score)
        assertTrue(t.update(listOf(m("1", "1:0"))).isEmpty())
        // danach zählt das nächste Tor wieder normal
        assertEquals(false, t.update(listOf(m("1", "1:1"))).single().home)
    }

    @Test
    fun wackelnderStandMeldetNichts() {
        val t = tracker(m("1", "2:0"))
        assertTrue(t.update(listOf(m("1", "1:0"))).isEmpty())
        assertTrue(t.update(listOf(m("1", "2:0"))).isEmpty())
        assertTrue(t.update(listOf(m("1", "1:0"))).isEmpty())
    }

    @Test
    fun aberkanntUndTorAufDerAnderenSeite() {
        val t = tracker(m("1", "2:0"))
        t.update(listOf(m("1", "1:1")))
        val r = t.update(listOf(m("1", "1:1")))
        assertEquals(listOf(REVOKED, GOAL), r.map { it.kind })
        assertEquals(listOf(true, false), r.map { it.home })
        // nach dem Ende wird nicht gewartet
        val e = tracker(m("1", "2:0")).update(listOf(m("1", "1:0", "Ende", live = false)))
        assertEquals(listOf(REVOKED, LiveTicker.Kind.END), e.map { it.kind })
    }

    @Test
    fun halbzeitUndEnde() {
        val t = tracker(m("1", "1:0"), m("2", "0:0"), m("3", null, "", live = false))
        val h = t.update(listOf(m("1", "1:0", "HZ"), m("2", "0:0", "HZ"), m("3", null, "", live = false))).single()
        assertEquals(LiveTicker.Kind.HALF, h.kind)
        assertEquals(2, h.matches.size)
        assertTrue(t.update(listOf(m("1", "1:0", "HZ"), m("2", "0:0", "HZ"))).isEmpty())
        t.update(listOf(m("1", "1:0", "46"), m("2", "0:0", "46")))
        val e = t.update(listOf(m("1", "1:0", "Ende", live = false), m("2", "0:0", "90+3"))).single()
        assertEquals(LiveTicker.Kind.END, e.kind)
        assertEquals("1", e.match.id)
        assertTrue(t.update(listOf(m("1", "1:0", "Ende", live = false), m("2", "0:0", "90+3"))).isEmpty())
    }

    @Test
    fun welchesTorAberkannt() {
        val a = MatchEvent(true, "23", 2300, MatchEvent.GOAL, "Muster")
        val b = MatchEvent(true, "61", 6100, MatchEvent.GOAL, "Beispiel")
        val c = MatchEvent(false, "70", 7000, MatchEvent.GOAL, "Gast")
        assertEquals("Beispiel", LiveTicker.revoked(listOf(a, b, c), listOf(a, c), true)?.name)
        assertNull(LiveTicker.revoked(listOf(a), listOf(a), true))
        assertNull(LiveTicker.revoked(emptyList(), listOf(a), true))
    }

    @Test
    fun spielBeginntMitTor() {
        // vorher noch kein Stand (nicht begonnen) → zählt als 0:0
        assertEquals(true, tracker(m("1", null, "", live = false)).update(listOf(m("1", "1:0", "3"))).single().home)
        assertTrue(tracker(m("1", null, "", live = false)).update(listOf(m("1", "0:0", "1"))).isEmpty())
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
        assertTrue(LiveTicker.big(listOf(zweite)).isEmpty())
        // selbst dazugewählte Liga zählt überall mit (22.12.: meldete vorher nie ein Tor)
        val mine = LiveTicker.BIG + "2. Bundesliga"
        assertEquals(1, LiveTicker.shown(listOf(zweite), mine).size)
        assertEquals(45_000L, LiveTicker.nextPollMs(listOf(zweite), 1_000_000_000L, leagues = mine))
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

    @Test
    fun verzoegerungJeLiga() {
        val a = m("1", "1:0"); val b = m("2", "0:0", league = "Süper Lig"); val c = m("3", "2:2")
        val half = LiveTicker.Notice(LiveTicker.Kind.HALF, listOf(a, b, c))
        // gleiche (keine) Verzögerung: eine Karte
        assertEquals(listOf(0 to half), LiveTicker.delayed(half, emptyMap()))
        // verschieden: je Verzögerung eine Karte
        val d = LiveTicker.delayed(half, mapOf("Süper Lig" to 40, "Bundesliga" to 15)).associate { it.first to it.second.matches.map { x -> x.id } }
        assertEquals(mapOf(15 to listOf("1", "3"), 40 to listOf("2")), d)
        val goal = LiveTicker.Notice(GOAL, listOf(b), true)
        assertEquals(listOf(40 to goal), LiveTicker.delayed(goal, mapOf("Süper Lig" to 40)))
    }
}
