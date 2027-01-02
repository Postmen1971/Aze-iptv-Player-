package de.aze.iptv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

/** Neuer Favorit: der laufende Sender bleibt in der Gruppe, aus der man schaut (Aziz 02.01.2027) */
class SameEntryTest {
    private fun ch(n: String, g: String) = Channel(name = n, group = g, logo = null, url = "http://x/$n")
    private val list = listOf(ch("A", "G1"), ch("B", "G1"), ch("C", "G2"), ch("D", "G2"))
    private fun lineup(vararg fav: String) = Numbering.build(list, list.filter { it.name in fav }.map { it.key })

    @Test fun neuerFavoritBleibtInSeinerGruppe() {
        val old = lineup()
        val c = old.groups.first { it.name == "G2" }.channels.first { it.channel.name == "D" }
        val new = lineup("D")
        val now = new.sameEntry(old, c)!!
        assertEquals("D", now.channel.name)
        assertEquals(new.groups.first { it.name == "G2" }.channels.last().number, now.number)
        assertFalse(now.number == new.groups.first { it.isFavorites }.channels.first().number)
    }

    @Test fun ausDenFavoritenBleibtInDenFavoriten() {
        val old = lineup("D")
        val fav = old.groups.first { it.isFavorites }.channels.first()
        val new = lineup("A", "D")
        assertEquals(2, new.sameEntry(old, fav)!!.number)
    }

    @Test fun favoritEntferntGehtInDieEigeneGruppe() {
        val old = lineup("D")
        val fav = old.groups.first { it.isFavorites }.channels.first()
        val new = lineup()
        assertEquals(4, new.sameEntry(old, fav)!!.number)
    }

    @Test fun senderWeg() {
        val old = lineup()
        assertNull(Numbering.build(list.take(3), emptyList()).sameEntry(old, old.all.last()))
    }
}
