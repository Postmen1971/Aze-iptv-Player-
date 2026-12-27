package de.aze.iptv

import de.aze.iptv.data.NumberedChannel
import de.aze.iptv.data.Topics
import de.aze.iptv.data.VodLibrary
import de.aze.iptv.data.VodRef
import de.aze.iptv.data.VodSearch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext

/**
 * AZE Deep Discovery (Aziz 14.12.): ein Index über ALLE Inhalte – Programmzeitschrift (jetzt bis 3 Tage), Filme und
 * Serien aus allen Playlists – mit thematischem Fingerabdruck je Inhalt (siehe [Topics]). Suche nach Themen statt nur
 * nach Titeln; jeder Treffer sagt, warum er passt. Nur echte, vorhandene Inhalte; fehlende Beschreibung wird angezeigt.
 * Erwachsenen-Inhalte nur, wenn der Nutzer das in der Suche einschaltet. Alles bleibt auf dem Gerät.
 * Eigenes Modul: hängt nur lesend an AppController (Senderliste, EPG, Film-Anbieter).
 */
object Discovery {
    const val TV = 0
    const val FILM = 1
    const val SERIE = 2

    class Entry(
        val kind: Int,
        val title: String,
        /** Sender bzw. Kategorie · Playlist */
        val sub: String,
        val cover: String?,
        val start: Long,
        val stop: Long,
        val fp: Map<String, Float>,
        /** normalisierter Suchtext (Titel, Kategorie, Beschreibung) */
        val text: String,
        val adult: Boolean,
        val hasDesc: Boolean,
        val channel: NumberedChannel? = null,
        val ref: VodRef? = null,
        val desc: String? = null,
        /** Titel in Vergleichsform und Jahr – für den Abgleich mit den Internet-Treffern (einmal beim Einlesen gerechnet) */
        val titleKey: String = "",
        val year: Int? = null,
    )

    class Hit(val e: Entry, val m: Topics.Match)
    class Group(val title: String, val hits: List<Hit>)

    /**
     * Ansicht beim Öffnen eines Films merken (Aziz 16.12.): zurück aus den Details steht alles wieder genau so da –
     * Suche, Treffer, wie weit geblättert, welche Kachel markiert. Nur im Speicher, nie auf dem Gerät gespeichert.
     */
    class Saved(
        val query: String, val groups: List<Group>, val shown: Map<String, Int>,
        val listIndex: Int, val listOffset: Int, val rows: Map<String, Pair<Int, Int>>,
        val focusGroup: String, val focusKey: String,
        /** false = die Internet-Suche lief beim Öffnen des Films noch → nach dem Zurückkommen zu Ende führen */
        val onlineDone: Boolean = true,
    )
    @Volatile var saved: Saved? = null
    fun hitKey(h: Hit) = h.e.kind.toString() + h.e.title + h.e.start + h.e.sub + (h.e.ref?.id ?: "")

    @Volatile private var cache: Pair<List<Any?>, List<Entry>>? = null
    @Volatile var building = false
        private set

    private const val TV_HOURS = 72

    /** Speicher sparen (Aziz 14.12.): 5 Minuten (Speicher knapp: 30 s) nach dem Schließen von „Entdecken“ den Index wieder freigeben */
    private val handler by lazy { android.os.Handler(android.os.Looper.getMainLooper()) }
    private val release = Runnable { cache = null; de.aze.iptv.ui.qaLog("DISCOVERY_FREI") }
    fun opened() = handler.removeCallbacks(release)
    fun closed() { handler.removeCallbacks(release); handler.postDelayed(release, if (de.aze.iptv.data.Ram.tight()) 30_000L else 5 * 60_000L) }

    /**
     * Sofort freigeben (Aziz 17.12.: App beim Wechsel in die YouTube-App vom System beendet, Speicher 501 MB) –
     * vor dem Öffnen einer anderen App und sobald die App nicht mehr sichtbar ist. Der Index wird bei Bedarf neu gebaut.
     */
    fun releaseNow(why: String) {
        if (cache == null) return
        cache = null
        de.aze.iptv.ui.qaLog("DISCOVERY_FREI sofort ($why)")
    }

    /** Index bauen (oder den gemerkten nehmen, solange Senderliste, EPG und Playlists gleich sind) */
    suspend fun index(app: AppController, progress: (String) -> Unit = {}): List<Entry> {
        val key = listOf(app.lineup, app.epg, app.vodSources.map { it.id + it.url }, app.vodHidden, de.aze.iptv.data.TmdbMeta.found / 2000)
        cache?.let { (k, v) -> if (k.size == key.size && k.indices.all { k[it] === key[it] || k[it] == key[it] }) return v }
        building = true
        val t0 = android.os.SystemClock.elapsedRealtime()
        val free = de.aze.iptv.data.Ram.free()
        // Aziz 25.12. (Shield): 2 s nach dem Öffnen von „Entdecken“ hat Android die App beendet (Signal 9, vermutlich Speicher
        // knapp). Ist wenig frei: Bilder und Film-Listen vorher freigeben, mit weniger Kernen einlesen (kleinere Spitze).
        val tight = de.aze.iptv.data.Ram.tight()
        de.aze.iptv.ui.qaLog("ENTDECKEN_SPEICHER frei $free MB${if (tight) " – knapp" else ""}")
        if (tight) de.aze.iptv.data.Ram.makeRoom()
        try {
            val out = ArrayList<Entry>()
            withContext(de.aze.iptv.ui.Steer.work) { out += tvEntries(app, progress) }
            out += vodEntries(app, progress, tight)
            cache = key to out
            de.aze.iptv.ui.qaLog("DISCOVERY_ZEIT ${android.os.SystemClock.elapsedRealtime() - t0} ms")
            de.aze.iptv.ui.qaLog("DISCOVERY_INDEX ${out.size} (TV ${out.count { it.kind == TV }}, Filme ${out.count { it.kind == FILM }}, Serien ${out.count { it.kind == SERIE }})")
            return out
        } finally { building = false }
    }

    private suspend fun tvEntries(app: AppController, progress: (String) -> Unit): List<Entry> {
        val epg = app.epg
        val now = System.currentTimeMillis()
        val until = now + TV_HOURS * 3_600_000L
        progress("Programmzeitschrift … 0 %")
        // je EPG-Kennung nur ein Sender (HD/SD doppelt → der mit der kleinsten Nummer)
        val seen = HashSet<String>()
        val rows = ArrayList<Triple<NumberedChannel, String, de.aze.iptv.data.Programme>>()
        for (nc in app.lineup.all.sortedBy { it.number }) {
            val id = epg.idFor(nc.channel) ?: continue
            if (!seen.add(id)) continue
            epg.programmes(nc.channel)?.forEach { p -> if (p.stop > now && p.start < until) rows.add(Triple(nc, id, p)) }
        }
        val wanted = HashSet<String>(rows.size * 2)
        rows.forEach { wanted.add(it.second + "|" + it.third.start) }
        val details = HashMap<String, de.aze.iptv.data.ProgrammeDetail>()
        app.epgDetails({ id, st -> (id + "|" + st) in wanted }) { id, st, d -> details[id + "|" + st] = d }
        coroutineContext.ensureActive()
        val dedupe = HashSet<String>()
        val out = ArrayList<Entry>(rows.size)
        for ((nc, id, p) in rows) {
            if (!dedupe.add(VodSearch.normalize(p.title) + "|" + p.start)) continue
            val d = details[id + "|" + p.start]
            val desc = d?.desc.orEmpty()
            val cat = d?.category.orEmpty()
            val title = if (d?.subTitle.isNullOrBlank()) p.title else p.title + " – " + d!!.subTitle
            out.add(
                Entry(
                    TV, title, nc.channel.name, nc.channel.logo, p.start, p.stop,
                    Topics.analyze(title, cat, desc), VodSearch.normalize("$title $cat ${desc.take(400)}"),
                    adult = app.isAdultChannel(nc.channel) || de.aze.iptv.data.AdultFilter.isAdult(title),
                    hasDesc = desc.isNotBlank(), channel = nc, desc = desc.takeIf { it.isNotBlank() },
                ),
            )
        }
        return out
    }

    private suspend fun vodEntries(app: AppController, progress: (String) -> Unit, tight: Boolean): List<Entry> {
        val out = ArrayList<Entry>()
        val dedupe = HashSet<String>()
        val catFp = HashMap<String, Map<String, Float>>()
        // Stufe 2: Beschreibung/Genres/Schlagwörter von TMDB (soweit schon geholt) – nur für den Aufbau gelesen
        progress("Beschreibungen … 5 %")
        val parts = (app.vodSources.size * 2).coerceAtLeast(1)
        var part = 0
        // Gesamt-Fortschritt: Fernsehen 0–5 %, Beschreibungen 5–10 %, dann Filme/Serien je Playlist bis 100 %
        fun pct(frac: Float) = (10 + 90 * (part + frac) / parts).toInt().coerceIn(0, 99)
        for (src in app.vodSources) for (series in listOf(false, true)) {
            progress((if (series) "Serien aus ${src.name} …" else "Filme aus ${src.name} …") + " ${pct(0f)} %")
            val api = app.vodProvider(src)
            val cats = runCatching { if (series) api.seriesCategories() else api.movieCategories() }
                .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrDefault(emptyList())
            val catName = cats.associate { it.id to it.name }
            val items = runCatching { api.all(series) }
                .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrDefault(emptyList())
            val label = if (series) "Serien aus ${src.name}" else "Filme aus ${src.name}"
            // Aziz 22.12.: auf mehreren Prozessorkernen gleichzeitig einlesen (einer bleibt frei für die Bedienung)
            val cores = (Runtime.getRuntime().availableProcessors() - 1).coerceIn(1, if (tight) 2 else 4)
            val kind = if (series) "s|" else "m|"
            class Pre(val v: de.aze.iptv.data.VodItem, val title: String, val year: String?, val key: String)
            val visible = items.filter { v -> v.cat == null || !app.isVodHidden(src.id, series, v.cat) }
            val total = visible.size.coerceAtLeast(1)
            val done = java.util.concurrent.atomic.AtomicInteger(0)
            val multi = app.vodSources.size > 1
            withContext(de.aze.iptv.ui.Steer.work.limitedParallelism(cores)) {
                val pre = visible.chunked(1_000).map { chunk ->
                    async {
                        ensureActive()
                        chunk.map { v ->
                            val (clean, y) = de.aze.iptv.data.Tmdb.clean(v.name)
                            val t = VodSearch.normalize(clean)
                            val yr = v.year?.take(4)?.takeIf { it.isNotBlank() } ?: y
                            Pre(v, t, yr, kind + t + "|" + (yr ?: ""))
                        }
                    }
                }.awaitAll().flatten()
                // gleicher Titel in mehreren Playlists: einmal zeigen (die erste Playlist)
                val fresh = pre.filter { dedupe.add(it.key) }
                for (cn in fresh.mapNotNull { p -> p.v.cat?.let { catName[it] } }.distinct()) if (cn.isNotBlank()) catFp.getOrPut(cn) { Topics.analyze("", cn) }
                // nur die Beschreibungen dieses Teils in den Speicher holen (vorher alle auf einmal)
                val need = HashSet<String>(fresh.size * 2).apply { fresh.forEach { add(it.key) } }
                val metas = withContext(Dispatchers.IO) { de.aze.iptv.data.TmdbMeta.readAll { it in need } }
                out += fresh.chunked(500).map { chunk ->
                    async {
                        ensureActive()
                        val l = chunk.map { p ->
                            val v = p.v
                            val cn = v.cat?.let { catName[it] }.orEmpty()
                            val cf = catFp[cn].orEmpty()
                            val meta = metas[p.key]
                            val tf = if (meta == null) Topics.analyze(v.name)
                                else Topics.analyze(v.name, meta.genres, meta.overview + " " + meta.keywords)
                            val fp = if (cf.isEmpty()) tf else if (tf.isEmpty()) cf else (cf.keys + tf.keys).associateWith { maxOf(cf[it] ?: 0f, tf[it] ?: 0f) }
                            Entry(
                                if (series) SERIE else FILM, v.name, listOfNotNull(cn.ifBlank { null }, src.name.takeIf { multi }).joinToString(" · "),
                                v.poster, 0, 0, fp,
                                VodSearch.normalize(v.name + " " + cn + if (meta != null) " " + meta.genres + " " + meta.keywords + " " + meta.overview.take(350) else ""),
                                adult = de.aze.iptv.data.AdultFilter.isAdult(v.name) || (cn.isNotBlank() && VodLibrary.adultCategory(cn)),
                                hasDesc = meta != null && meta.overview.isNotBlank(),
                                ref = VodRef(src.id, series, v.id, v.name, v.poster, v.rating, v.year, v.ext, v.cat),
                                desc = meta?.overview?.takeIf { it.isNotBlank() }?.let { if (it.length > 140) it.take(139).trimEnd(' ', ',', '.') + "…" else it },
                                titleKey = p.title, year = p.year?.toIntOrNull(),
                            )
                        }
                        val d = done.addAndGet(chunk.size)
                        progress("$label … ${pct(d.toFloat() / total)} %")
                        l
                    }
                }.awaitAll().flatten()
            }
            coroutineContext.ensureActive()
            // knapp: die rohe Liste dieses Teils gleich wieder loslassen (liegt als Kopie auf dem Gerät)
            if (tight) de.aze.iptv.data.XtreamVod.trimMemory()
            part++
        }
        return out
    }

    /** Suchen und in Gruppen ordnen. [adult] = Erwachsenen-Inhalte einbeziehen */
    suspend fun search(entries: List<Entry>, q: String, adult: Boolean): List<Group> = withContext(Dispatchers.Default) {
        val query = Topics.query(q)
        if (query.direct.isEmpty() && query.words.isEmpty()) return@withContext emptyList()
        val hits = ArrayList<Hit>()
        for (e in entries) {
            if (e.adult && !adult) continue
            Topics.match(query, e.fp, e.text)?.let { hits.add(Hit(e, it)) }
        }
        val byScore = compareByDescending<Hit> { it.m.percent }.thenBy { if (it.e.kind == TV) it.e.start else 0L }
        val doku = hits.filter { (it.e.fp["doku"] ?: 0f) > 0f }.sortedWith(byScore)
        val rest = hits.filterNot { (it.e.fp["doku"] ?: 0f) > 0f }
        listOf(
            // alle Treffer behalten – angezeigt werden erst 40, „Weiter“ zeigt jeweils 40 mehr (Aziz 15.12.)
            Group("Dokus & Reportagen", doku),
            Group("Im Fernsehen – jetzt und demnächst", rest.filter { it.e.kind == TV }.sortedWith(byScore)),
            Group("Filme", rest.filter { it.e.kind == FILM }.sortedWith(byScore)),
            Group("Serien", rest.filter { it.e.kind == SERIE }.sortedWith(byScore)),
        ).filter { it.hits.isNotEmpty() }
    }

    /**
     * Internet-Treffer (TMDB-Themensuche, wie die HTML-Version) mit den eigenen Filmen/Serien abgleichen und zu den
     * Gruppen dazunehmen. Abgleich über den Titel (deutsch oder original), Jahr darf um 1 abweichen.
     */
    suspend fun withLive(groups: List<Group>, entries: List<Entry>, live: de.aze.iptv.data.TmdbTopics.Result, adult: Boolean): List<Group> =
        withContext(Dispatchers.Default) {
            if (live.titles.isEmpty()) return@withContext groups
            val idx = HashMap<String, MutableList<Entry>>()
            for (e in entries) {
                if (e.kind == TV || (e.adult && !adult)) continue
                if (e.titleKey.isNotEmpty()) idx.getOrPut(e.titleKey) { ArrayList(2) }.add(e)
            }
            val why = "Thema laut Internet: " + live.keywords.take(3).joinToString(", ")
            val total = live.titles.size.coerceAtLeast(1)
            val found = LinkedHashMap<Entry, Int>()
            for (t in live.titles) {
                val kind = if (t.series) SERIE else FILM
                for (name in t.names) {
                    val k = VodSearch.normalize(de.aze.iptv.data.Tmdb.clean(name).first)
                    for (e in idx[k].orEmpty()) {
                        if (e.kind != kind) continue
                        val y = e.year
                        if (t.year != null && y != null && kotlin.math.abs(t.year - y) > 1) continue
                        // beliebteste zuerst: 95 % … 60 %
                        val pct = (95 - t.rank * 35 / total).coerceIn(60, 95)
                        if ((found[e] ?: 0) < pct) found[e] = pct
                    }
                }
            }
            if (found.isEmpty()) return@withContext groups
            val byScore = compareByDescending<Hit> { it.m.percent }
            val out = groups.map { g ->
                if (g.hits.none { it.e.kind != TV }) return@map g
                val merged = g.hits.map { h ->
                    val p = found.remove(h.e) ?: return@map h
                    Hit(h.e, Topics.Match(maxOf(p, h.m.percent).coerceAtMost(99), h.m.shared, if (h.m.reason.endsWith(why)) h.m.reason else h.m.reason + " · " + why))
                }
                // Reihenfolge NICHT neu sortieren (Aziz 19.12.: Entdecken sprang hin und her, wenn die Internet-Treffer
                // kamen) – nur die Prozente werden aktualisiert, neue Treffer kommen hinten dazu
                Group(g.title, merged)
            }.toMutableList()
            for (kind in listOf(FILM, SERIE)) {
                val add = found.filterKeys { it.kind == kind }.map { (e, p) -> Hit(e, Topics.Match(p, emptyList(), why)) }
                if (add.isEmpty()) continue
                val title = if (kind == FILM) "Filme" else "Serien"
                val i = out.indexOfFirst { it.title == title }
                if (i >= 0) out[i] = Group(title, out[i].hits + add.sortedWith(byScore)) else out.add(Group(title, add.sortedWith(byScore)))
            }
            out
        }
}
