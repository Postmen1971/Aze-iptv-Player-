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
     * Titel-Verzeichnis der ganzen Bibliothek. Aufwendig (jeder Titel wird bereinigt, bei Aziz über 23.000) – deshalb einmal
     * bauen und behalten. Bis 27.12. entstand es bei JEDEM Öffnen der Film-Details zweimal neu; das machte die Bedienung zäh.
     */
    class Index(val library: List<VodItem>, goOn: () -> Unit = {}) {
        private val first = HashMap<String, Int>(library.size * 4 / 3 + 1)
        private val next = IntArray(library.size)

        init {
            // von hinten, damit die Treffer in der Reihenfolge des Anbieters bleiben
            for (i in library.indices.reversed()) {
                if (i % 200 == 0) goOn()
                val k = key(library[i].name)
                next[i] = -1
                if (k.length >= 2) { next[i] = first[k] ?: -1; first[k] = i }
            }
        }

        fun hits(k: String): List<VodItem> {
            var i = first[k] ?: return emptyList()
            val out = ArrayList<VodItem>()
            while (i >= 0) { out.add(library[i]); i = next[i] }
            return out
        }
    }

    @Volatile private var kept: Index? = null

    /** Verzeichnis für [library] – aus dem Speicher, wenn es dieselbe Liste ist. [goOn] darf abbrechen (Ausnahme) oder warten. */
    fun index(library: List<VodItem>, goOn: () -> Unit = {}): Index =
        kept?.takeIf { it.library === library } ?: Index(library, goOn).also { kept = it }

    fun has(library: List<VodItem>) = kept?.library === library

    /** Speicher freigeben (App nicht sichtbar oder wenig Speicher) */
    fun forget() { kept = null }

    /**
     * [candidates] = (Titel, Jahr) in Rangfolge, [index] = alle Titel des Anbieters, [sameCategory] = Titel der Kategorie des
     * Films, [allowed] = darf gezeigt werden. Der Film selbst ([self]) kommt nie vor, kein Titel doppelt.
     */
    fun pick(
        self: VodItem, candidates: List<Pair<String, String?>>, index: Index, sameCategory: List<VodItem>, max: Int = MAX,
        allowed: (VodItem) -> Boolean = { true },
    ): List<VodItem> {
        val selfKey = key(self.name)
        val out = LinkedHashMap<String, VodItem>()
        for ((t, y) in candidates) {
            if (out.size >= max) break
            val k = VodSearch.normalize(t)
            if (k.length < 2 || k == selfKey) continue
            val hits = index.hits(k).filter(allowed).ifEmpty { null } ?: continue
            val best = hits.firstOrNull { y != null && (it.year?.take(4) == y || Tmdb.clean(it.name).second == y) } ?: hits.first()
            if (best.id != self.id) out.putIfAbsent(best.id, best)
        }
        if (out.size < max) {
            // erst nach Bewertung ordnen, dann nur so viele Titel prüfen wie nötig
            for (it in sameCategory.filter { it.id != self.id }.sortedByDescending { rating(it) ?: -1.0 }) {
                if (out.size >= max) break
                if (allowed(it) && key(it.name) != selfKey) out.putIfAbsent(it.id, it)
            }
        }
        return out.values.toList()
    }

    fun pick(self: VodItem, candidates: List<Pair<String, String?>>, library: List<VodItem>, sameCategory: List<VodItem>, max: Int = MAX): List<VodItem> =
        pick(self, candidates, Index(library), sameCategory, max)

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
