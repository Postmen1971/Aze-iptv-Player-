package de.aze.iptv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GroupCodeTest {
    @Test fun kuerzelVorne() {
        assertEquals("DE", GroupCode.of("DE Deutsch"))
        assertEquals("DE", GroupCode.of("DE | Sport"))
        assertEquals("TR", GroupCode.of("[TR] Ulusal"))
        assertEquals("UK", GroupCode.of("|UK| NEWS"))
        assertEquals("USA", GroupCode.of("USA: Movies"))
        assertEquals("TR", GroupCode.of("TR"))
    }

    @Test fun keinKuerzel() {
        assertNull(GroupCode.of("Deutschland"))
        assertNull(GroupCode.of("DEUTSCH"))
        assertNull(GroupCode.of("VIP Sport"))
        assertNull(GroupCode.of("4K UHD"))
        assertNull(GroupCode.of("De luxe"))
        assertNull(GroupCode.of(""))
    }
}
