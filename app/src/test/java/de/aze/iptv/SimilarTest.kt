package de.aze.iptv

import de.aze.iptv.data.Similar
import de.aze.iptv.data.VodItem
import org.junit.Assert.assertEquals
import org.junit.Test

class SimilarTest {
    private fun v(id: String, name: String, rating: String? = null, year: String? = null, added: Long = 0) =
        VodItem(id, name, null, rating, year, "mp4", "c1", added)

    @Test fun findsCandidatesInLibraryInOrderWithoutSelf() {
        val self = v("1", "DE - John Wick (2014)")
        val lib = listOf(self, v("2", "DE - Nobody (2021)"), v("3", "DE - The Equalizer (2014) [4K]"), v("4", "DE - Heidi (2015)"))
        val cands = listOf("John Wick" to "2014", "The Equalizer" to "2014", "Unbekannt" to null, "Nobody" to "2021")
        val r = Similar.pick(self, cands, lib, emptyList())
        assertEquals(listOf("3", "2"), r.map { it.id })
    }

    @Test fun fillsWithCategoryByRating() {
        val self = v("1", "Film A")
        val cat = listOf(self, v("2", "Film B", "5.0"), v("3", "Film C", "8.1"), v("4", "Film D"))
        val r = Similar.pick(self, emptyList(), cat, cat, max = 2)
        assertEquals(listOf("3", "2"), r.map { it.id })
    }

    @Test fun sortsNewestAndBestRated() {
        val l = listOf(v("a", "A (2010)", "9"), v("b", "B", "6", "2023"), v("c", "C", null, null, added = 5), v("d", "D (2019)", "7,5"))
        assertEquals(listOf("b", "d", "a", "c"), Similar.sort(l, 1).map { it.id })
        assertEquals(listOf("a", "d", "b", "c"), Similar.sort(l, 2).map { it.id })
        assertEquals(l, Similar.sort(l, 0))
    }
}
