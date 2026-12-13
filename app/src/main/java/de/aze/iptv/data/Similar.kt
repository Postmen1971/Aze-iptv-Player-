package de.aze.iptv.data

/**
 * „Ähnliche Filme/Serien“ in den Details (Aziz 13.12.): nur Titel, die der eigene Anbieter wirklich hat.
 * Reihenfolge: Treffer aus TMDB (Empfehlungen, gleiche Hauptthemen, ähnlich) → aufgefüllt mit der eigenen Kategorie
 * (beste Bewertung zuerst). Reine Rechenregel ohne Android (Unit-Test SimilarTest).
 */
object Similar {
    const val MAX = 18

    private fun key(name: String): String = VodSearch.normalize(Tmdb.clean(name).first)

    /**
     * [candidates] = (Titel, Jahr) in Rangfolge, [library] = alle sichtbaren Titel des Anbieters, [sameCategory] = Titel
     * der Kategorie des Films. Der Film selbst ([self]) kommt nie vor, kein Titel doppelt.
     */
    fun pick(self: VodItem, candidates: List<Pair<String, String?>>, library: List<VodItem>, sameCategory: List<VodItem>, max: Int = MAX): List<VodItem> {
        val index = HashMap<String, MutableList<VodItem>>()
        for (it in library) { val k = key(it.name); if (k.length >= 2) index.getOrPut(k) { ArrayList() }.add(it) }
        val selfKey = key(self.name)
        val out = LinkedHashMap<String, VodItem>()
        for ((t, y) in candidates) {
            if (out.size >= max) break
            val k = VodSearch.normalize(t)
            if (k.length < 2 || k == selfKey) continue
            val hits = index[k] ?: continue
            val best = hits.firstOrNull { y != null && (it.year?.take(4) == y || Tmdb.clean(it.name).second == y) } ?: hits.first()
            if (best.id != self.id) out.putIfAbsent(best.id, best)
        }
        if (out.size < max) {
            sameCategory.asSequence()
                .filter { it.id != self.id && key(it.name) != selfKey }
                .sortedByDescending { rating(it) ?: -1.0 }
                .forEach { if (out.size < max) out.putIfAbsent(it.id, it) }
        }
        return out.values.toList()
    }

    fun rating(it: VodItem): Double? = it.rating?.replace(',', '.')?.toDoubleOrNull()?.takeIf { r -> r > 0 }

    /** Jahr für „Neueste zuerst“: Angabe des Anbieters, sonst aus dem Titel */
    fun year(it: VodItem): Int? = (it.year?.take(4)?.toIntOrNull() ?: Tmdb.clean(it.name).second?.toIntOrNull())?.takeIf { y -> y in 1900..2100 }

    /** Sortierung der Kacheln (Aziz 13.12.): 0 = wie der Anbieter, 1 = Neueste zuerst, 2 = Beste Bewertung zuerst */
    fun sort(list: List<VodItem>, mode: Int): List<VodItem> = when (mode) {
        1 -> list.sortedWith(compareByDescending<VodItem> { year(it) ?: -1 }.thenByDescending { it.added })
        2 -> list.sortedWith(compareByDescending<VodItem> { rating(it) ?: -1.0 }.thenByDescending { year(it) ?: -1 })
        else -> list
    }

    fun sortLabel(mode: Int) = when (mode) { 1 -> "Neueste zuerst"; 2 -> "Beste Bewertung"; else -> "Wie Anbieter" }
}
