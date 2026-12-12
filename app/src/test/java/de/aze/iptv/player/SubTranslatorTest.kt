package de.aze.iptv.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SubTranslatorTest {
    @Test
    fun sprachen() {
        assertEquals("en", SubTranslator.normalize("eng"))
        assertEquals("en", SubTranslator.normalize("en-US"))
        assertEquals("tr", SubTranslator.normalize("tur"))
        assertEquals("zh", SubTranslator.normalize("chi"))
        assertEquals("ja", SubTranslator.normalize("jpn"))
        assertEquals("de", SubTranslator.normalize("ger"))
        assertNull(SubTranslator.normalize("und"))
        assertNull(SubTranslator.normalize(null))
    }
}
