package de.aze.iptv

import de.aze.iptv.ui.QuickLayout
import org.junit.Assert.assertEquals
import org.junit.Test

class QuickLayoutTest {
    @Test fun footballTakesThePlaceOfMultiView() {
        val m = QuickLayout.migrate("Bild|L\nSpiele|L\nMulti-View|L\nTon|L\nPuffer|M")
        assertEquals("Bild|L\nFußball heute|L\nTon|L\nPuffer|M\nMulti-View|M", m)
        assertEquals(m, QuickLayout.migrate(m))
    }

    @Test fun ownPlaceOfMultiViewIsKept() {
        assertEquals("Fußball heute|L\nMulti-View|M", QuickLayout.migrate("Spiele|L\nMulti-View|M"))
        assertEquals("Multi-View|L\nTon|L", QuickLayout.migrate("Multi-View|L\nTon|L"))
        assertEquals("", QuickLayout.migrate(""))
    }
}
