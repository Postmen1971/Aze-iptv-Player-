package de.aze.iptv.player

import org.junit.Assert.assertEquals
import org.junit.Test

class ChannelVolumeTest {
    @Test
    fun stufen() {
        assertEquals(1, ChannelVolume.next(0))
        assertEquals(-2, ChannelVolume.next(3))
        assertEquals(0, ChannelVolume.next(-1))
        assertEquals("normal", ChannelVolume.label(0))
        assertEquals("lauter +2", ChannelVolume.label(2))
        assertEquals("leiser −1", ChannelVolume.label(-1))
        assertEquals(1f, ChannelVolume.playerVolume(2), 0.001f)
        assertEquals(0.708f, ChannelVolume.playerVolume(-1), 0.01f)
        assertEquals(600, ChannelVolume.gainMb(2))
        assertEquals(0, ChannelVolume.gainMb(-1))
        assertEquals(200, ChannelVolume.vlcVolume(3))
        assertEquals(100, ChannelVolume.vlcVolume(0))
    }
}
