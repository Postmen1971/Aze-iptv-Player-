package de.aze.iptv.ui

import de.aze.iptv.data.YouTube
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrailerQualityTest {
    @Test
    fun stufeFolgtDenLetztenTrailern() {
        TrailerQuality.reset()
        TrailerQuality.report(60, 0, 1500, 0)
        assertEquals(0, TrailerQuality.level)
        TrailerQuality.report(5, 0, 100, 0) // nur kurz angesehen: zählt nicht
        assertEquals(0, TrailerQuality.level)
        TrailerQuality.report(60, 3, 1500, 0)
        assertEquals(1, TrailerQuality.level)
        TrailerQuality.report(60, 0, 1500, 2) // stockte → zurück, danach länger sauber nötig
        assertEquals(0, TrailerQuality.level)
        repeat(3) { TrailerQuality.report(60, 0, 1500, 0) }
        assertEquals(0, TrailerQuality.level)
        TrailerQuality.report(60, 0, 1500, 0)
        assertEquals(1, TrailerQuality.level)
        TrailerQuality.report(60, 200, 1500, 0) // Bilder verworfen
        assertEquals(0, TrailerQuality.level)
    }

    @Test
    fun adressen() {
        assertEquals("abcdefghijk", YouTube.videoOf("youtube:video:abcdefghijk"))
        assertNull(YouTube.videoOf("youtube:channel:UCx"))
        assertTrue(YouTube.embedUrl("youtube:video:abcdefghijk", "https://x", muted = true).contains("&mute=1&"))
        assertFalse(YouTube.embedUrl("youtube:channel:UCx", "https://x").contains("mute"))
    }
}
