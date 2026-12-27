package de.aze.iptv.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SteerTest {
    @Test fun zusammenfassung() {
        val t = (1L..20L).map { it * 10 }
        assertEquals("20 Tasten, Mitte 110 ms, 9 von 10 unter 190 ms, längste 200 ms", Steer.summary(t))
    }

    @Test fun zaehErkennen() {
        assertFalse(Steer.slow(List(20) { 40L }))
        assertTrue(Steer.slow(List(20) { 200L }))
        // jede fünfte Taste hängt
        assertTrue(Steer.slow(List(20) { if (it % 5 == 0) 700L else 30L }))
    }
}
