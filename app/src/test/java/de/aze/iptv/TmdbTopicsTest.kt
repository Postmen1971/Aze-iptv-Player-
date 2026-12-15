package de.aze.iptv

import de.aze.iptv.data.TmdbTopics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Entdecken, Internet-Teil: Begriffe zerlegen und TMDB-Schlagwörter passend auswählen */
class TmdbTopicsTest {
    @Test fun keywordFits() {
        assertTrue(TmdbTopics.fits("time travel paradox", "time travel"))
        assertTrue(TmdbTopics.fits("vampire hunter", "vamp"))
        assertFalse(TmdbTopics.fits("traveler", "time travel"))
        assertFalse(TmdbTopics.fits("the end", "en"))
    }

    @Test fun concepts() {
        val one = TmdbTopics.concepts("Zeitreise")
        assertEquals(1, one.size)
        assertTrue(one[0].contains("time travel"))
        val two = TmdbTopics.concepts("Bankraub mit Rache")
        assertEquals(2, two.size)
        assertTrue(two[0].contains("heist") && two[1].contains("revenge"))
        // Wortgruppe aus dem Wörterbuch bleibt ein Begriff
        assertEquals(1, TmdbTopics.concepts("wahre Geschichte").size)
    }
}
