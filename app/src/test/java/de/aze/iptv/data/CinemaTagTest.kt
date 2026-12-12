package de.aze.iptv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CinemaTagTest {
    @Test
    fun erkennt() {
        assertEquals("Kino · CAM", CinemaTag.of("DE - Avatar 3 (2025) [CAM]")?.short)
        assertEquals("Kino · TS", CinemaTag.of("Wicked.For.Good.2025.German.HDTS.x264")?.short)
        assertEquals("Kino · TS · Mic-Ton", CinemaTag.of("Film 2025 German MD TS")?.short)
        assertEquals("Kino · Line-Ton", CinemaTag.of("Film 2025 German LD 1080p")?.short)
        assertEquals("Kino · TC", CinemaTag.of("Film HDTC 720p")?.short)
        assertEquals("Kino", CinemaTag.of("TR - Film (Kinoaufnahme)")?.short)
    }

    @Test
    fun keineFehltreffer() {
        assertNull(CinemaTag.of("DE - Camping mit Freunden"))
        assertNull(CinemaTag.of("Batman Returns"))
        assertNull(CinemaTag.of("The Last of Us"))
        assertNull(CinemaTag.of("Tschick"))
        assertNull(CinemaTag.of("ts kleines Wort"))
        assertNull(CinemaTag.of("DE - Der Kinoabend 1080p"))
        assertNull(null)
    }
}
