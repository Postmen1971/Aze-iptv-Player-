package de.aze.iptv.data

import android.content.Context
import android.content.SharedPreferences
import de.aze.iptv.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Ersatz-Cover von TMDB (The Movie Database), wenn das Cover des Anbieters fehlt, kaputt oder zu langsam ist.
 * Der Schlüssel kommt beim Bauen aus dem GitHub-Secret TMDB_KEY (trägt Aziz selbst ein).
 * Ergebnisse (auch „nichts gefunden“) werden auf dem Gerät gemerkt → jeder Titel wird nur einmal gesucht.
 */
object Tmdb {
    val enabled: Boolean get() = BuildConfig.TMDB_KEY.isNotEmpty()

    private var prefs: SharedPreferences? = null
    private val mem = ConcurrentHashMap<String, String>()
    private val http = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS).readTimeout(6, TimeUnit.SECONDS).build()

    fun init(context: Context) {
        prefs = context.getSharedPreferences("tmdb", Context.MODE_PRIVATE)
    }

    /** Anbieter-Cover, das schon einmal nicht kam → gleich TMDB nehmen */
    /**
     * Merken gebündelt: Android schreibt bei jedem apply() die GANZE Datei neu – bei zehntausenden Titeln mehrere MB je
     * gefundenem Cover, und beim Verlassen der App wartet der Haupt-Thread auf alle offenen Schreibvorgänge („App reagiert
     * nicht“). Deshalb sammeln und alle 20 s einmal schreiben (Durchsicht 29.12.).
     */
    private val pending = HashMap<String, String>()
    private var flushPlanned = false
    private val writer by lazy {
        java.util.concurrent.Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "tmdb-merken").apply { isDaemon = true; priority = Thread.MIN_PRIORITY } }
    }

    private fun remember(key: String, value: String) {
        synchronized(pending) {
            pending[key] = value
            if (flushPlanned) return
            flushPlanned = true
        }
        writer.schedule({ runCatching { flush() } }, 20, TimeUnit.SECONDS)
    }

    private fun flush() {
        val batch = synchronized(pending) { flushPlanned = false; HashMap(pending) }
        // commit im eigenen Thread: nichts bleibt offen, worauf der Haupt-Thread warten müsste
        val ok = prefs?.edit()?.apply { batch.forEach { (k, v) -> putString(k, v) } }?.commit() == true
        if (ok) synchronized(pending) { batch.forEach { (k, v) -> if (pending[k] == v) pending.remove(k) } }
    }

    private fun recall(key: String): String? = synchronized(pending) { pending[key] } ?: prefs?.getString(key, null)

    fun replacementFor(providerUrl: String): String? = recall("u:$providerUrl")?.takeIf { it.isNotEmpty() }
    fun rememberReplacement(providerUrl: String, tmdbUrl: String) {
        remember("u:$providerUrl", tmdbUrl)
    }

    // Muster einmal vorbereiten (Aziz 22.12.: vorher bei jedem Titel neu – bei zehntausenden Filmen spürbar)
    private val C0 = Regex("""[(\[]?\b(19\d{2}|20\d{2})\b[)\]]?""")
    private val C1 = Regex("""^\s*[|\[(]?\s*[A-Z]{2,3}(-[A-Z]{2})?\s*[|\])]?\s*[-:|]\s*""")
    private val C2 = Regex("""^\s*[|\[][A-Z]{2,3}[|\]]\s*""")
    private val C3 = Regex("""[(\[][^)\]]*[)\]]""")
    private val C4 = Regex("""\b(19|20)\d{2}\b""")
    private val C5 = Regex("""(?i)\b(4k|uhd|fhd|hd|sd|hevc|h265|x265|multi[- ]?sub|multi|dual|altyaz[ıi]l[ıi]|t[üu]rk[çc]e dublaj|dublaj)\b""")
    private val C6 = Regex("""\s+""")

    /** Titel aufräumen: „DE - Titel (2019) [4K]“ → „Titel“ */
    internal fun clean(name: String): Pair<String, String?> {
        var n = name.trim()
        val year = C0.findAll(n).lastOrNull()?.groupValues?.get(1)
        n = n.replace(C1, "") // „DE - “, „|TR| “, „EN: “
        n = n.replace(C2, "")
        n = n.replace(C3, " ")                                        // (2019), [4K], (Multi-Sub)
        n = n.replace(C4, " ")
        n = n.replace(C5, " ")
        n = n.replace(C6, " ").trim(' ', '-', ':', '|')
        return n to year
    }

    /** Poster-Adresse bei TMDB suchen (klein, w185). null = nichts gefunden oder TMDB nicht eingerichtet. */
    suspend fun poster(name: String, series: Boolean): String? {
        if (!enabled) return null
        val (title, year) = clean(name)
        if (title.length < 2) return null
        val key = (if (series) "s:" else "m:") + title.lowercase() + "|" + (year ?: "")
        mem[key]?.let { return it.ifEmpty { null } }
        recall(key)?.let { mem[key] = it; return it.ifEmpty { null } }
        val found = withContext(Dispatchers.IO) {
            search(title, year, series) ?: if (year != null) search(title, null, series) else null
        }
        val url = found?.let { "https://image.tmdb.org/t/p/w185$it" } ?: ""
        mem[key] = url
        remember(key, url)
        return url.ifEmpty { null }
    }

    /**
     * Weitere Trailer (YouTube-IDs) von TMDB – deutsch zuerst, dann türkisch, dann englisch; Trailer vor Teasern.
     * Aziz 26.11.: der Trailer des Anbieters war „in deinem Land nicht verfügbar“ – deutsche Trailer der Verleiher
     * laufen hier. Erfolgreiche Antworten werden gemerkt (auch „keine“), Netzfehler nicht.
     */
    suspend fun trailers(tmdbId: String?, name: String, series: Boolean): List<String> {
        if (!enabled) return emptyList()
        val kind = if (series) "tv" else "movie"
        val (title, year) = clean(name)
        val key = "t:$kind:" + (tmdbId ?: (title.lowercase() + "|" + (year ?: "")))
        (mem[key] ?: recall(key))?.let { mem[key] = it; return it.split(',').filter { s -> s.isNotBlank() } }
        if (tmdbId == null && title.length < 2) return emptyList()
        val found = withContext(Dispatchers.IO) {
            val id = tmdbId ?: searchId(title, year, series) ?: (if (year != null) searchId(title, null, series) else null)
                ?: return@withContext emptyList<String>()
            videos(kind, id)
        } ?: return emptyList()
        val s = found.joinToString(",")
        mem[key] = s
        remember(key, s)
        return found
    }

    /** null = Netzfehler (nicht merken) */
    private fun videos(kind: String, id: String): List<String>? = runCatching {
        val url = "https://api.themoviedb.org/3/$kind/$id/videos?api_key=${BuildConfig.TMDB_KEY}&language=de-DE&include_video_language=de,tr,en,null"
        http.newCall(Request.Builder().url(url).build()).execute().use { r ->
            if (r.code == 404) return@use emptyList()
            if (!r.isSuccessful) return@use null
            rankTrailers(JSONObject(r.body?.string() ?: return@use null).optJSONArray("results"))
        }
    }.getOrNull()

    /** YouTube-Videos ordnen: Sprache (de, tr, en, andere), Art (Trailer, Teaser, Rest), offizielle zuerst; höchstens 5 */
    internal fun rankTrailers(arr: org.json.JSONArray?): List<String> {
        if (arr == null) return emptyList()
        // Aziz 11.12.: Deutsch zuerst, dann Englisch, sonst Originalsprache (z. B. Türkisch bei türkischen Filmen)
        val langRank = mapOf("de" to 0, "en" to 1)
        val typeRank = mapOf("Trailer" to 0, "Teaser" to 1)
        return (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
            .filter { it.optString("site").equals("YouTube", true) && Regex("^[A-Za-z0-9_-]{11}$").matches(it.optString("key")) }
            .filter { it.optString("type") in setOf("Trailer", "Teaser", "Clip", "Featurette") }
            .sortedWith(
                compareBy<JSONObject>(
                    { langRank[it.optString("iso_639_1")] ?: 2 },
                    { typeRank[it.optString("type")] ?: 2 },
                    { if (it.optBoolean("official")) 0 else 1 },
                ),
            )
            .map { it.optString("key") }.distinct().take(5)
    }

    internal fun searchId(title: String, year: String?, series: Boolean, adult: Boolean = false): String? = runCatching {
        val q = URLEncoder.encode(title, "UTF-8")
        val y = when {
            year == null -> ""
            series -> "&first_air_date_year=$year"
            else -> "&year=$year"
        }
        val url = "https://api.themoviedb.org/3/search/${if (series) "tv" else "movie"}?api_key=${BuildConfig.TMDB_KEY}&language=de-DE&include_adult=$adult&query=$q$y"
        http.newCall(Request.Builder().url(url).build()).execute().use { r ->
            if (!r.isSuccessful) return@use null
            JSONObject(r.body?.string() ?: return@use null).optJSONArray("results")?.optJSONObject(0)?.optLong("id")?.takeIf { it > 0 }?.toString()
        }
    }.getOrNull()

    private fun search(title: String, year: String?, series: Boolean): String? = runCatching {
        val q = URLEncoder.encode(title, "UTF-8")
        val y = when {
            year == null -> ""
            series -> "&first_air_date_year=$year"
            else -> "&year=$year"
        }
        val url = "https://api.themoviedb.org/3/search/${if (series) "tv" else "movie"}?api_key=${BuildConfig.TMDB_KEY}&language=de-DE&include_adult=false&query=$q$y"
        http.newCall(Request.Builder().url(url).build()).execute().use { r ->
            if (!r.isSuccessful) return@use null
            val arr = JSONObject(r.body?.string() ?: return@use null).optJSONArray("results") ?: return@use null
            (0 until minOf(arr.length(), 5)).asSequence()
                .mapNotNull { arr.optJSONObject(it)?.optString("poster_path")?.takeIf { p -> p.startsWith("/") } }
                .firstOrNull()
        }
    }.getOrNull()

    /**
     * Ähnliche Titel (Aziz 13.12.): Empfehlungen und „ähnlich“ von TMDB plus eine Suche nach denselben HAUPTTHEMEN –
     * gleiches Haupt-Genre und die wichtigsten Schlagwörter (z. B. Rache, Raubüberfall, Erotik). Liefert (Titel, Jahr)
     * in Rangfolge, deutsch und Originaltitel. [adult] = Erwachsenen-Titel mitsuchen (nur wenn der Filter aus ist).
     * Läuft im Hintergrund; Ergebnis wird je Titel im Speicher gemerkt.
     */
    fun similarTitles(tmdbId: String?, name: String, year: String?, series: Boolean, adult: Boolean): List<Pair<String, String?>> {
        if (!enabled) return emptyList()
        val kind = if (series) "tv" else "movie"
        val key = "sim:$kind:${tmdbId ?: name}:$adult"
        simMem[key]?.let { return it }
        val (title, y) = clean(name)
        val id = tmdbId ?: searchId(title, y ?: year, series) ?: (if (y != null || year != null) searchId(title, null, series) else null) ?: return emptyList()
        val k = BuildConfig.TMDB_KEY
        fun get(url: String): JSONObject? = runCatching {
            http.newCall(Request.Builder().url(url).build()).execute().use { r -> if (r.isSuccessful) JSONObject(r.body?.string() ?: "{}") else null }
        }.getOrNull()
        fun titles(o: JSONObject?): List<Pair<String, String?>> {
            val arr = o?.optJSONArray("results") ?: return emptyList()
            return (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }.flatMap { r ->
                val yr = (r.optString(if (series) "first_air_date" else "release_date")).take(4).takeIf { it.length == 4 }
                listOf(r.optString(if (series) "name" else "title"), r.optString(if (series) "original_name" else "original_title"))
                    .filter { it.isNotBlank() }.distinct().map { it to yr }
            }
        }
        val out = ArrayList<Pair<String, String?>>()
        out += titles(get("https://api.themoviedb.org/3/$kind/$id/recommendations?api_key=$k&language=de-DE"))
        // Hauptthemen: Haupt-Genre + bis zu 6 Schlagwörter (ODER) – findet Filme mit demselben Thema
        val info = get("https://api.themoviedb.org/3/$kind/$id?api_key=$k&language=de-DE")
        val genres = info?.optJSONArray("genres")?.let { a -> (0 until a.length()).map { a.optJSONObject(it)?.optInt("id") ?: 0 }.filter { it > 0 } }.orEmpty()
        val kw = get("https://api.themoviedb.org/3/$kind/$id/keywords?api_key=$k")
        val kwArr = kw?.optJSONArray(if (series) "results" else "keywords")
        val kws = kwArr?.let { a -> (0 until minOf(a.length(), 6)).map { a.optJSONObject(it)?.optInt("id") ?: 0 }.filter { it > 0 } }.orEmpty()
        if (kws.isNotEmpty() || genres.isNotEmpty()) {
            val g = genres.take(1).joinToString(",")
            val kp = kws.joinToString("%7C")
            out += titles(get("https://api.themoviedb.org/3/discover/$kind?api_key=$k&language=de-DE&sort_by=popularity.desc&include_adult=$adult" +
                (if (g.isNotEmpty()) "&with_genres=$g" else "") + (if (kp.isNotEmpty()) "&with_keywords=$kp" else "")))
        }
        out += titles(get("https://api.themoviedb.org/3/$kind/$id/similar?api_key=$k&language=de-DE"))
        val res = out.distinctBy { it.first.lowercase() }
        simMem[key] = res
        return res
    }
    private val simMem = ConcurrentHashMap<String, List<Pair<String, String?>>>()

    /**
     * Deep Discovery Stufe 2 (Aziz 14.12.): Beschreibung (deutsch), Genres und Schlagwörter eines Titels.
     * null = bei TMDB nicht gefunden. Wirft bei Netzfehlern (dann später nochmal versuchen).
     */
    fun meta(name: String, year: String?, series: Boolean, adult: Boolean): TmdbMeta.Meta? {
        val (title, y) = clean(name)
        val id = searchId(title, y ?: year, series, adult) ?: (if (y != null || year != null) searchId(title, null, series, adult) else null) ?: return null
        val kind = if (series) "tv" else "movie"
        val url = "https://api.themoviedb.org/3/$kind/$id?api_key=${BuildConfig.TMDB_KEY}&language=de-DE&append_to_response=keywords"
        val o = http.newCall(Request.Builder().url(url).build()).execute().use { r ->
            if (!r.isSuccessful) throw java.io.IOException("TMDB ${r.code}")
            JSONObject(r.body?.string() ?: "{}")
        }
        val genres = o.optJSONArray("genres")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it)?.optString("name") } }.orEmpty()
        val kwArr = o.optJSONObject("keywords")?.optJSONArray(if (series) "results" else "keywords")
        val kws = kwArr?.let { a -> (0 until minOf(a.length(), 20)).mapNotNull { a.optJSONObject(it)?.optString("name") } }.orEmpty()
        return TmdbMeta.Meta(genres.joinToString(", "), kws.joinToString(", "), o.optString("overview"))
    }
}
