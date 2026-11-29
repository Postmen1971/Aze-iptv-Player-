package de.aze.iptv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RecentChannelsTest {
    @Test
    fun neuesteObenJederNurEinmalHoechstensMax() {
        var l = emptyList<String>()
        l = RecentChannels.add(l, "a")
        l = RecentChannels.add(l, "b")
        l = RecentChannels.add(l, "a") // erneut geschaut → nach oben
        assertEquals(listOf("a", "b"), l)
        repeat(40) { l = RecentChannels.add(l, "k$it") }
        assertEquals(RecentChannels.MAX, l.size)
        assertEquals("k39", l.first())
        assertEquals(listOf("k39", "k38"), RecentChannels.remove(l, "k37").take(2))
    }

    @Test
    fun zuFavoritenOhneDoppelte_hintenAngehaengt() {
        val (fav, n) = RecentChannels.toFavorites(listOf("x", "b"), listOf("a", "b", "c", "a"))
        assertEquals(listOf("x", "b", "a", "c"), fav)
        assertEquals(2, n)
        val (fav2, n2) = RecentChannels.toFavorites(fav, listOf("a", "c"))
        assertEquals(fav, fav2)
        assertEquals(0, n2)
    }

    @Test
    fun erwachsenenSenderNurWennErlaubt() {
        val adult = Channel("Private TV", "XXX | Adult", null, "http://x/1")
        val adult2 = Channel("Blue Hustler", "Unterhaltung", null, "http://x/2")
        val normal = Channel("Das Erste HD", "DE | Allgemein", null, "http://x/3")
        assertFalse(RecentChannels.allowed(adult, adultAllowed = false))
        assertFalse(RecentChannels.allowed(adult2, adultAllowed = false))
        assertTrue(RecentChannels.allowed(adult, adultAllowed = true))
        assertTrue(RecentChannels.allowed(normal, adultAllowed = false))
    }
}
