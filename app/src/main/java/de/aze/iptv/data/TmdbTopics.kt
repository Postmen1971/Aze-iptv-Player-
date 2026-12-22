package de.aze.iptv.data

import de.aze.iptv.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Entdecken – Internet-Teil (15.12.): wie die HTML-Themensuche. Statt nur in den gespeicherten Beschreibungen zu
 * suchen, fragt die App TMDB live: „Welche Filme/Serien haben dieses Thema als Schlagwort?“ und gleicht die Antwort
 * danach mit den eigenen Listen ab (das macht [de.aze.iptv.Discovery]). Der Suchbegriff geht nur an TMDB, wird
 * nirgends gespeichert und nicht protokolliert.
 */
object TmdbTopics {
    class Title(val series: Boolean, val names: List<String>, val year: Int?, val rank: Int, val keyword: String)
    /** [keywords]: die gefundenen TMDB-Schlagwörter (Anzeige „warum“) */
    class Result(val titles: List<Title>, val keywords: List<String>)

    private val http = OkHttpClient.Builder().connectTimeout(6, TimeUnit.SECONDS).readTimeout(10, TimeUnit.SECONDS).build()
    private const val API = "https://api.themoviedb.org/3/"

    /** Deutsch/Türkisch → englische TMDB-Schlagwörter (TMDB führt Schlagwörter nur auf Englisch) */
    private val DICT: Map<String, List<String>> = mapOf(
        "zeitreise" to listOf("time travel", "time loop", "time machine"), "zukunftsreise" to listOf("time travel"),
        "zeitschleife" to listOf("time loop"), "zukunft" to listOf("future", "dystopia"), "dystopie" to listOf("dystopia"),
        "mord" to listOf("murder"), "morder" to listOf("murderer", "serial killer"), "serienmorder" to listOf("serial killer"),
        "bankraub" to listOf("bank robbery", "heist"), "raub" to listOf("heist", "robbery"), "uberfall" to listOf("robbery", "heist"),
        "einbruch" to listOf("burglary", "heist"), "rache" to listOf("revenge"), "entfuhrung" to listOf("kidnapping"),
        "geisel" to listOf("hostage"), "gefangnis" to listOf("prison"), "ausbruch" to listOf("prison escape"), "flucht" to listOf("escape", "on the run"),
        "krieg" to listOf("war"), "weltkrieg" to listOf("world war ii", "world war i"), "soldat" to listOf("soldier"),
        "spion" to listOf("spy", "espionage"), "agent" to listOf("secret agent", "spy"), "hacker" to listOf("hacker"),
        "mafia" to listOf("mafia", "organized crime"), "gangster" to listOf("gangster"), "drogen" to listOf("drug", "drug dealer"),
        "kartell" to listOf("drug cartel"), "polizei" to listOf("police"), "detektiv" to listOf("detective"), "anwalt" to listOf("lawyer"),
        "gericht" to listOf("courtroom", "trial"), "korruption" to listOf("corruption"), "verschworung" to listOf("conspiracy"),
        "zombie" to listOf("zombie"), "vampir" to listOf("vampire"), "werwolf" to listOf("werewolf"), "geist" to listOf("ghost"),
        "spuk" to listOf("haunted house"), "damon" to listOf("demon"), "besessen" to listOf("possession"), "exorzismus" to listOf("exorcism"),
        "hexe" to listOf("witch"), "monster" to listOf("monster"), "hai" to listOf("shark"), "dinosaurier" to listOf("dinosaur"),
        "alien" to listOf("alien"), "ausserirdische" to listOf("alien", "extraterrestrial"), "weltraum" to listOf("space", "outer space"),
        "roboter" to listOf("robot", "android"), "kunstliche intelligenz" to listOf("artificial intelligence"),
        "apokalypse" to listOf("apocalypse", "post-apocalyptic future"), "endzeit" to listOf("post-apocalyptic future"),
        "virus" to listOf("virus", "pandemic"), "seuche" to listOf("epidemic", "pandemic"), "katastrophe" to listOf("disaster"),
        "erdbeben" to listOf("earthquake"), "tsunami" to listOf("tsunami"), "vulkan" to listOf("volcano"), "superheld" to listOf("superhero"),
        "superhelden" to listOf("superhero"), "piraten" to listOf("pirate"), "pirat" to listOf("pirate"), "ritter" to listOf("knight"),
        "mittelalter" to listOf("medieval"), "wikinger" to listOf("viking"), "samurai" to listOf("samurai"), "kampfsport" to listOf("martial arts"),
        "boxen" to listOf("boxing"), "fussball" to listOf("soccer"), "rennen" to listOf("car race", "racing"), "verfolgungsjagd" to listOf("car chase"),
        "liebe" to listOf("love", "romance"), "romanze" to listOf("romance"), "hochzeit" to listOf("wedding"), "affare" to listOf("affair", "adultery"),
        "fremdgehen" to listOf("infidelity", "adultery"), "dreiecksbeziehung" to listOf("love triangle"), "eifersucht" to listOf("jealousy"),
        "scheidung" to listOf("divorce"), "familie" to listOf("family"), "weihnachten" to listOf("christmas"), "schule" to listOf("high school"),
        "erwachsenwerden" to listOf("coming of age"), "freundschaft" to listOf("friendship"), "hund" to listOf("dog"), "katze" to listOf("cat"),
        "pferd" to listOf("horse"), "musik" to listOf("music"), "tanz" to listOf("dance"), "kochen" to listOf("cooking"), "reise" to listOf("road trip", "travel"),
        "insel" to listOf("island"), "dschungel" to listOf("jungle"), "wuste" to listOf("desert"), "meer" to listOf("ocean"), "berge" to listOf("mountain"),
        "uberleben" to listOf("survival"), "flugzeug" to listOf("airplane"), "absturz" to listOf("plane crash"), "schiff" to listOf("ship"),
        "u boot" to listOf("submarine"), "zug" to listOf("train"), "wahre geschichte" to listOf("based on true story"), "biografie" to listOf("biography"),
        "sekte" to listOf("cult"), "psychopath" to listOf("psychopath"), "wahnsinn" to listOf("insanity"), "amnesie" to listOf("amnesia"),
        "traum" to listOf("dream"), "parallelwelt" to listOf("parallel world"), "multiversum" to listOf("multiverse"), "zwillinge" to listOf("twins"),
        "betrug" to listOf("con artist", "fraud"), "erpressung" to listOf("blackmail"), "stalker" to listOf("stalker"), "sucht" to listOf("addiction"),
        "zaman yolculugu" to listOf("time travel"), "cinayet" to listOf("murder"), "intikam" to listOf("revenge"), "savas" to listOf("war"),
        "soygun" to listOf("heist"), "ask" to listOf("love"),
    )

    private fun get(path: String, params: Map<String, String>): JSONObject? {
        val b = (API + path).toHttpUrl().newBuilder().addQueryParameter("api_key", BuildConfig.TMDB_KEY)
        params.forEach { (k, v) -> b.addQueryParameter(k, v) }
        return runCatching {
            http.newCall(Request.Builder().url(b.build()).build()).execute().use { r -> if (r.isSuccessful) JSONObject(r.body?.string() ?: "{}") else null }
        }.getOrNull()
    }

    /**
     * Die Anfrage in Begriffe zerlegen – je Begriff die Suchwörter für TMDB (Übersetzungen, das Wort selbst und die
     * Wörter des erkannten Themas, wenn es überschaubar ist). Mehrere Begriffe müssen später ALLE zutreffen.
     */
    internal fun concepts(q: String): List<List<String>> {
        val n = VodSearch.normalize(q)
        DICT[n]?.let { return listOf(it + n) }
        val tokens = n.split(' ').filter { it.length >= 3 && it !in Topics.STOP }
        val out = ArrayList<List<String>>()
        var i = 0
        while (i < tokens.size) {
            val pair = if (i + 1 < tokens.size) tokens[i] + " " + tokens[i + 1] else null
            val word = if (pair != null && DICT.containsKey(pair)) pair else tokens[i]
            val t = LinkedHashSet<String>()
            DICT[word]?.let { t += it }
            t += word
            if (word.length >= 6) t += Topics.stem(word)
            for (id in Topics.query(word).direct) {
                val w = Topics.wordsOf(id)
                if (w.size <= 22) w.filter { it.length >= 4 }.forEach { t += it }
            }
            out.add(t.take(16))
            i += if (word == pair) 2 else 1
        }
        return out
    }

    /** Passt ein TMDB-Schlagwort zum Suchwort? (Wortanfang bzw. ganze Wortgruppe) */
    internal fun fits(keyword: String, term: String): Boolean {
        val k = VodSearch.normalize(keyword)
        val t = VodSearch.normalize(term)
        if (t.length < 3) return false
        return if (' ' in t) k.contains(t) else k.split(' ').any { it.startsWith(t) }
    }

    /** [onFirst] bekommt gleich die beliebtesten Treffer (wenige Seiten), das Ergebnis danach ist vollständig */
    suspend fun find(q: String, adult: Boolean, moviePages: Int = 25, tvPages: Int = 10, onFirst: (suspend (Result) -> Unit)? = null): Result? = withContext(Dispatchers.IO) {
        if (BuildConfig.TMDB_KEY.isEmpty()) return@withContext null
        val gate = Semaphore(6)
        coroutineScope {
            // 1) Schlagwörter je Begriff
            val names = HashMap<Int, String>()
            val perConcept = concepts(q).map { terms ->
                async {
                    val ids = LinkedHashSet<Int>()
                    terms.map { t -> async { gate.withPermit { t to get("search/keyword", mapOf("query" to t, "page" to "1")) } } }
                        .awaitAll().forEach { (t, o) ->
                            val arr = o?.optJSONArray("results") ?: return@forEach
                            var n = 0
                            for (i in 0 until arr.length()) {
                                val k = arr.optJSONObject(i) ?: continue
                                if (n < 5 && fits(k.optString("name"), t)) {
                                    ids.add(k.optInt("id")); synchronized(names) { names[k.optInt("id")] = k.optString("name") }; n++
                                }
                            }
                        }
                    ids.toList()
                }
            }.awaitAll().filter { it.isNotEmpty() }
            if (perConcept.isEmpty()) return@coroutineScope Result(emptyList(), emptyList())

            class Raw(val t: Title, val id: Int, val pop: Double)
            suspend fun pages(series: Boolean, withKeywords: String, max: Int): List<Raw> {
                val kind = if (series) "tv" else "movie"
                fun page(p: Int) = get("discover/$kind", mapOf(
                    "with_keywords" to withKeywords, "include_adult" to adult.toString(), "language" to "de-DE",
                    "sort_by" to "popularity.desc", "page" to p.toString(),
                ))
                val first = gate.withPermit { page(1) } ?: return emptyList()
                val total = first.optInt("total_pages", 1).coerceAtMost(max)
                val rest = (2..total).map { p -> async { gate.withPermit { page(p) } } }.awaitAll()
                val out = ArrayList<Raw>()
                for (o in listOf(first) + rest) {
                    val arr = o?.optJSONArray("results") ?: continue
                    for (i in 0 until arr.length()) {
                        val r = arr.optJSONObject(i) ?: continue
                        val nm = listOf(r.optString(if (series) "name" else "title"), r.optString(if (series) "original_name" else "original_title"))
                            .filter { it.isNotBlank() }.distinct()
                        val y = r.optString(if (series) "first_air_date" else "release_date").take(4).toIntOrNull()
                        out.add(Raw(Title(series, nm, y, 0, ""), r.optInt("id"), r.optDouble("popularity", 0.0)))
                    }
                }
                return out
            }
            // 2) ein Begriff: alle Schlagwörter (oder). Mehrere: je ein Schlagwort aus Begriff 1 UND aus Begriff 2.
            val queries: List<Pair<String, Int>> = if (perConcept.size == 1) listOf(perConcept[0].take(40).joinToString("|") to 0)
                else perConcept[0].take(4).flatMap { a -> perConcept[1].take(4).map { b -> "$a,$b" to 1 } }
            suspend fun load(mp: Int, tp: Int): Result {
                val raw = queries.map { (w, multi) ->
                    async { pages(false, w, if (multi == 0) mp else minOf(mp, 5)) + pages(true, w, if (multi == 0) tp else minOf(tp, 3)) }
                }.awaitAll().flatten()
                val seen = HashSet<String>()
                val titles = raw.sortedByDescending { it.pop }
                    .filter { seen.add((if (it.t.series) "s" else "m") + it.id) }
                    .mapIndexed { i, r -> Title(r.t.series, r.t.names, r.t.year, i, "") }
                return Result(titles, perConcept.flatten().mapNotNull { names[it] }.distinct())
            }
            // Aziz 22.12.: nicht warten, bis alle Seiten da sind
            if (onFirst != null) onFirst(load(3, 1))
            load(moviePages, tvPages)
        }
    }
}
