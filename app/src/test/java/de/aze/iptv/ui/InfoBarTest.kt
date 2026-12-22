package de.aze.iptv.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class InfoBarTest {
    @Test fun bildqualitaet() {
        assertEquals("4K", qualityLabel("2160p"))
        assertEquals("Full HD", qualityLabel("1080p"))
        assertEquals("Full HD", qualityLabel("1088p"))
        assertEquals("HD", qualityLabel("720p"))
        assertEquals("SD", qualityLabel("576p"))
        assertEquals("?", qualityLabel("?"))
    }

    @Test fun ton() {
        assertEquals("Stereo", shortAudio("AAC Stereo"))
        assertEquals("5.1", shortAudio("AAC 5.1"))
        assertEquals("AAC", shortAudio("AAC"))
        assertEquals("Dolby Digital 5.1", shortAudio("Dolby Digital 5.1"))
        assertEquals("Dolby Atmos", shortAudio("Dolby Atmos"))
    }
}
