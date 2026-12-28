package de.aze.iptv.data

import org.json.JSONObject
import java.text.Normalizer
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/** Ein Spiel des Tages (Quelle wie bei SkorText: LiveScore). */
class TodayMatch(
    val id: String,
    val league: String,
    val home: String,
    val away: String,
    /** Anstoß in Millisekunden */
    val kickoff: Long,
    /** "" = noch nicht begonnen, sonst z. B. "67'", "HZ", "Ende" */
    val status: String,
    val score: String?,
    val live: Boolean,
)

/** Ein Ereignis im Spiel (Tor oder Platzverweis) – [home] = Heim-Mannschaft betroffen */
class MatchEvent(val home: Boolean, val minute: String, val sort: Int, val type: Int, val name: String) {
    val isGoal get() = type == GOAL || type == PENALTY || type == OWN_GOAL
    companion object { const val GOAL = 1; const val PENALTY = 2; const val OWN_GOAL = 3; const val YELLOW_RED = 4; const val RED = 5 }
}

/** Ein Sender, der laut Programmzeitschrift das Spiel zeigt. */
class MatchChannel(
    val channel: NumberedChannel,
    /** Sendung aus der Programmzeitschrift (null = laut TV-Plan) */
    val programme: Programme?,
    val sure: Boolean,
    /** Name des Senders laut TV-Plan, falls daher */
    val listed: String? = null,
)

/**
 * „Welches Spiel läuft wo?“
 *  1. Die Spiele des Tages kommen von derselben Quelle wie bei SkorText (LiveScore), nur die Ligen von SkorText.
 *  2. Für jedes Spiel wird in der Programmzeitschrift (EPG) der eigenen Sender gesucht, wer es zeigt:
 *     beide Mannschaften im Titel = sicher; eine Mannschaft + Fußball + passende Uhrzeit = wahrscheinlich.
 */
object Football {

    private val hosts = listOf("https://prod-public-api.livescore.com", "https://prod-cdn-public-api.livescore.com")

    /** Nur im Test-Build: eigener Test-Server statt LiveScore (Liveticker-Test). */
    @Volatile var testHost: String? = null

    /** Ligen wie in SkorText: Land, Wettbewerb (Anfang des Codes; leer = alle), Anzeigename */
    private val leagues = listOf(
        Triple("germany", "bundesliga", "Bundesliga"),
        Triple("germany", "2-bundesliga", "2. Bundesliga"),
        Triple("germany", "3-liga", "3. Liga"),
        Triple("germany", "dfb-cup", "DFB-Pokal"),
        Triple("turkey", "super-lig", "Süper Lig"),
        Triple("turkey", "1st-lig", "1. Lig"),
        Triple("turkey", "turkiye-cup", "Türkiye Kupası"),
        Triple("england", "premier-league", "Premier League"),
        Triple("spain", "laliga", "LaLiga"),
        Triple("italy", "serie-a", "Serie A"),
        Triple("france", "ligue-1", "Ligue 1"),
        Triple("champions-league", "", "Champions League"),
        Triple("europa-league", "", "Europa League"),
        Triple("conference-league", "", "Conference League"),
        Triple("holland", "eredivisie", "Eredivisie"),
        Triple("portugal", "primeira-liga", "Liga Portugal"),
        // weitere europäische Ligen (Aziz 19.12.: im Liveticker wählbar) – Codes mit „|“ = mehrere Schreibweisen bei LiveScore
        Triple("belgium", "jupiler-pro-league|first-division-a|pro-league", "Pro League (Belgien)"),
        Triple("scotland", "premiership", "Premiership (Schottland)"),
        Triple("austria", "bundesliga", "Bundesliga (Österreich)"),
        Triple("switzerland", "super-league", "Super League (Schweiz)"),
        Triple("greece", "super-league", "Super League (Griechenland)"),
        Triple("denmark", "superliga", "Superliga (Dänemark)"),
        Triple("norway", "eliteserien", "Eliteserien (Norwegen)"),
        Triple("sweden", "allsvenskan", "Allsvenskan (Schweden)"),
        Triple("poland", "ekstraklasa", "Ekstraklasa (Polen)"),
        Triple("czech-republic|czechia", "first-league|1-liga|czech-liga|chance-liga", "1. Liga (Tschechien)"),
        Triple("croatia", "hnl|1-hnl|supersport-hnl|prva-hnl", "HNL (Kroatien)"),
        Triple("serbia", "super-liga|superliga", "Superliga (Serbien)"),
        Triple("romania", "liga-i|liga-1|superliga", "Superliga (Rumänien)"),
        Triple("ukraine", "premier-league", "Premier Liha (Ukraine)"),
        Triple("hungary", "nb-i|otp-bank-liga", "NB I (Ungarn)"),
        Triple("cyprus", "first-division|1-division", "1. Division (Zypern)"),
        Triple("israel", "ligat-ha-al|premier-league", "Ligat ha'Al (Israel)"),
        Triple("bulgaria", "first-league|parva-liga|1-liga", "Parva Liga (Bulgarien)"),
        Triple("slovakia", "super-liga|nike-liga|1-liga", "Niké Liga (Slowakei)"),
        Triple("slovenia", "prvaliga|1-snl|prva-liga", "PrvaLiga (Slowenien)"),
        Triple("azerbaijan", "premier-league", "Premyer Liqa (Aserbaidschan)"),
        Triple("england", "championship", "Championship (England)"),
        Triple("spain", "laliga2|segunda", "LaLiga 2"),
        Triple("italy", "serie-b", "Serie B"),
        Triple("france", "ligue-2", "Ligue 2"),
    )

    /** alle Ligen (Anzeigenamen) – für die Auswahl im Liveticker */
    val leagueNames: List<String> get() = leagues.map { it.third } + "Länderspiel"

    private fun leagueOf(ccd: String, scd: String): String? {
        if (scd.contains("women")) return null
        return leagues.firstOrNull { (c, s, _) ->
            c.split('|').any { it == ccd } && (s.isEmpty() || s.split('|').any { scd.startsWith(it) })
        }?.third
            ?: if (ccd.contains("nations-league") || (ccd.contains("qualification") && ccd.contains("uefa"))) "Länderspiel" else null
    }

    /** Spiele von heute (lokales Datum). Läuft im Hintergrund. */
    fun today(): List<TodayMatch> {
        val key = SimpleDateFormat("yyyyMMdd", Locale.ROOT).format(Calendar.getInstance().time)
        val path = "/v1/api/app/date/soccer/$key/0?MD=1"
        var lastError: Exception? = null
        for (h in testHost?.let { listOf(it) } ?: hosts) {
            try {
                val text = Http.text(h + path)
                // Die Antwort enthält ALLE Ligen der Welt (1–2 MB) – nur unsere auswerten: der Liveticker fragt alle 45 s, das
                // Zerlegen des Ganzen machte jedes Mal zig MB Abfall mitten im Fernsehen
                val parts = stages(text) ?: return parse(JSONObject(text))
                val o = JSONObject().put("Stages", org.json.JSONArray())
                parts.filter { wanted(it) }.forEach { o.getJSONArray("Stages").put(JSONObject(it)) }
                return parse(o)
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw lastError ?: IllegalStateException("Keine Daten")
    }

    /** Die Wettbewerbe der Antwort als einzelne Textstücke („Stages“: [ {…}, {…} ]) – null = Aufbau unerwartet */
    internal fun stages(text: String): List<String>? {
        val at = text.indexOf("\"Stages\"")
        if (at < 0) return null
        var i = text.indexOf('[', at)
        if (i < 0) return null
        i++
        val out = ArrayList<String>()
        var depth = 0
        var start = -1
        var quoted = false
        while (i < text.length) {
            val c = text[i]
            if (quoted) {
                if (c == '\\') i++ else if (c == '"') quoted = false
            } else when (c) {
                '"' -> quoted = true
                '{', '[' -> { if (depth == 0) start = i; depth++ }
                '}', ']' -> {
                    if (depth == 0) return out // Ende der Liste
                    depth--
                    if (depth == 0) out.add(text.substring(start, i + 1))
                }
            }
            i++
        }
        return null
    }

    private val ccdRx = Regex("\"Ccd\"\\s*:\\s*\"([^\"]*)\"")
    private val scdRx = Regex("\"Scd\"\\s*:\\s*\"([^\"]*)\"")

    /** Könnte das eine unserer Ligen sein? (genau prüft danach [parse]) */
    internal fun wanted(stage: String): Boolean {
        val lands = ccdRx.findAll(stage).map { it.groupValues[1] }.distinct().toList()
        val names = scdRx.findAll(stage).map { it.groupValues[1] }.distinct().toList().ifEmpty { listOf("") }
        return lands.any { l -> names.any { n -> leagueOf(l, n) != null } }
    }

    /**
     * Tore und Platzverweise eines Spiels (Aziz 13.12.: OK auf die Tor-Einblendung) – gleiche Quelle und gleiche
     * Ereignis-Arten wie SkorText (36 Tor, 37 Elfmeter, 39 Eigentor, 44 Gelb-Rot, 45 Rot). Läuft im Hintergrund.
     */
    fun incidents(id: String): List<MatchEvent> {
        val path = "/v1/api/app/incidents/soccer/$id?locale=en"
        var lastError: Exception? = null
        for (h in testHost?.let { listOf(it) } ?: hosts) {
            try {
                return parseIncidents(JSONObject(Http.text(h + path)))
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw lastError ?: IllegalStateException("Keine Daten")
    }

    private val incTypes = mapOf(36 to MatchEvent.GOAL, 37 to MatchEvent.PENALTY, 39 to MatchEvent.OWN_GOAL, 44 to MatchEvent.YELLOW_RED, 45 to MatchEvent.RED)

    fun parseIncidents(o: JSONObject): List<MatchEvent> {
        val out = ArrayList<MatchEvent>()
        val incs = o.optJSONObject("Incs") ?: return out
        val periods = incs.keys().asSequence().toList().sortedBy { it.toIntOrNull() ?: 0 }
        for (per in periods) {
            val arr = incs.optJSONArray(per) ?: continue
            for (i in 0 until arr.length()) {
                val it = arr.optJSONObject(i) ?: continue
                val all = ArrayList<JSONObject>().apply {
                    add(it)
                    it.optJSONArray("Incs")?.let { sub -> for (k in 0 until sub.length()) sub.optJSONObject(k)?.let { x -> add(x) } }
                }
                for (x in all) {
                    val type = incTypes[x.optInt("IT", -1)] ?: continue
                    val mn = x.optInt("Min", 0); val ex = x.optInt("MinEx", 0)
                    val name = listOf("Pn", "Ln", "Snm").map { k -> x.optString(k) }.firstOrNull { n -> n.isNotBlank() } ?: "?"
                    out.add(MatchEvent(home = x.optInt("Nm", 1) != 2, minute = if (ex > 0) "$mn+$ex" else "$mn", sort = mn * 100 + ex, type = type, name = name))
                }
            }
        }
        return out.sortedBy { it.sort }
    }

    private val esd = SimpleDateFormat("yyyyMMddHHmmss", Locale.ROOT).apply { timeZone = TimeZone.getTimeZone("UTC") }

    private fun parse(o: JSONObject): List<TodayMatch> {
        val out = ArrayList<TodayMatch>()
        val stages = o.optJSONArray("Stages") ?: return out
        for (i in 0 until stages.length()) {
            val st = stages.getJSONObject(i)
            val league = leagueOf(st.optString("Ccd"), st.optString("Scd")) ?: continue
            val events = st.optJSONArray("Events") ?: continue
            for (k in 0 until events.length()) {
                val e = events.getJSONObject(k)
                val home = e.optJSONArray("T1")?.optJSONObject(0)?.optString("Nm").orEmpty()
                val away = e.optJSONArray("T2")?.optJSONObject(0)?.optString("Nm").orEmpty()
                if (home.isEmpty() || away.isEmpty()) continue
                val start = runCatching { esd.parse(e.optString("Esd").padEnd(14, '0'))?.time }.getOrNull() ?: continue
                val eps = e.optString("Eps").trim()
                val (status, live) = when {
                    eps == "NS" || eps.isEmpty() -> "" to false
                    eps == "HT" -> "HZ" to true
                    eps in listOf("FT", "AET", "AP", "Pen.", "FT Pen", "After Pen.") -> "Ende" to false
                    eps in listOf("Postp.", "Canc.", "Aband.", "Postponed", "Cancelled") -> "abgesagt" to false
                    else -> eps to true
                }
                val s1 = e.optString("Tr1"); val s2 = e.optString("Tr2")
                out.add(
                    TodayMatch(
                        id = e.optString("Eid"), league = league, home = fix(home), away = fix(away),
                        kickoff = start, status = status, score = if (s1.isNotEmpty() && s2.isNotEmpty()) "$s1:$s2" else null, live = live,
                    ),
                )
            }
        }
        return out.sortedWith(compareBy({ it.kickoff }, { it.league }))
    }

    // Häufige englische Schreibweisen → so, wie sie im deutschen/türkischen Programm stehen
    private val nameFix = listOf(
        "Bayern Munich" to "Bayern München", "FC Cologne" to "1. FC Köln", "Cologne" to "Köln", "Nuremberg" to "Nürnberg",
        "Monchengladbach" to "Mönchengladbach", "Dusseldorf" to "Düsseldorf", "Besiktas" to "Beşiktaş", "Fenerbahce" to "Fenerbahçe",
        "Basaksehir" to "Başakşehir", "Kasimpasa" to "Kasımpaşa", "Goztepe" to "Göztepe", "Caykur" to "Çaykur", "Eyupspor" to "Eyüpspor",
        "Genclerbirligi" to "Gençlerbirliği", "Karagumruk" to "Karagümrük", "Atletico Madrid" to "Atlético Madrid",
    )

    private fun fix(n: String): String {
        var s = n
        nameFix.forEach { (a, b) -> if (s.contains(a)) s = s.replace(a, b) }
        return s
    }

    // ---- Zuordnung zur Programmzeitschrift ----

    private val generic = setOf(
        "fc", "sc", "sv", "afc", "cf", "ac", "as", "ss", "ssc", "us", "rc", "rcd", "cd", "ud", "sd", "fk", "sk", "bk", "if", "aik",
        "club", "spor", "kulubu", "calcio", "united", "city", "real", "sporting", "athletic", "1", "04", "05", "09", "96", "98",
        "tsg", "vfb", "vfl", "rb", "fsv", "sv", "ksc", "1899", "1846", "1860", "1907", "de", "la", "le",
    )

    // einmal vorbereitet: bei zehntausenden Sendern und Sendungen kostete das Muster je Aufruf Sekunden (Durchsicht 29.12.)
    private val noWord = Regex("[^a-z0-9]+")
    private val marks = Regex("\\p{Mn}+")

    fun norm(s: String): String =
        Normalizer.normalize(s.lowercase(Locale.ROOT).replace('ı', 'i').replace("ß", "ss"), Normalizer.Form.NFD)
            .replace(marks, "")

    /** Aussagekräftige Wörter eines Vereinsnamens, z. B. "Borussia Dortmund" → [borussia, dortmund]. */
    private val teamAlias = mapOf("internazionale" to "inter")

    fun tokens(team: String): List<String> =
        norm(team).split(noWord).filter { it.length >= 3 && it !in generic }
            .map { teamAlias[it] ?: it } // „Internazionale“ heißt bei liveonsat „Inter Milan“
            .ifEmpty { listOf(norm(team).replace(noWord, "")) }

    private val genericFootball = listOf("fussball", "football", "futbol", "canli mac", "live-fussball", "livefussball")

    // Wettbewerbe, wie sie in Sendungstiteln stehen (vereinfacht geschrieben, siehe norm)
    private val leagueAliases = mapOf(
        "Bundesliga" to listOf("bundesliga"),
        "2. Bundesliga" to listOf("2. bundesliga", "2 bundesliga", "zweite liga"),
        "3. Liga" to listOf("3. liga", "3 liga"),
        "DFB-Pokal" to listOf("dfb-pokal", "dfb pokal"),
        "Süper Lig" to listOf("super lig", "superlig"),
        "1. Lig" to listOf("1. lig", "1 lig"),
        "Türkiye Kupası" to listOf("turkiye kupasi", "ziraat"),
        "Premier League" to listOf("premier league"),
        "LaLiga" to listOf("laliga", "la liga", "primera division"),
        "Serie A" to listOf("serie a"),
        "Ligue 1" to listOf("ligue 1"),
        "Champions League" to listOf("champions league"),
        "Europa League" to listOf("europa league"),
        "Conference League" to listOf("conference league"),
        "Eredivisie" to listOf("eredivisie"),
        "Liga Portugal" to listOf("liga portugal", "primeira liga"),
        // weitere Ligen: gleiche Wörter wie bei großen Ligen dürfen das Spiel nicht ausschließen
        "Bundesliga (Österreich)" to listOf("bundesliga", "admiral bundesliga"),
        "Premiership (Schottland)" to listOf("premiership", "scottish"),
        "Super League (Schweiz)" to listOf("super league"),
        "Super League (Griechenland)" to listOf("super league"),
        "Premier Liha (Ukraine)" to listOf("premier league", "premier liha"),
        "Premyer Liqa (Aserbaidschan)" to listOf("premier league", "premyer liqa"),
        "Ligat ha'Al (Israel)" to listOf("premier league", "ligat"),
        "Championship (England)" to listOf("championship"),
        "Pro League (Belgien)" to listOf("pro league", "jupiler"),
    )

    /**
     * Nennt der Sendungstitel einen ANDEREN Wettbewerb als den des Spiels?
     * ("Fußball: Premier League" ist nicht Fenerbahçe – Göztepe aus der Süper Lig.)
     */
    fun namesOtherLeague(title: String, league: String): Boolean {
        val (own, others) = leagueWords.getOrPut(league) { leagueAliases[league].orEmpty() to leagueAliases.filterKeys { it != league }.values.flatten() }
        // "2. bundesliga" enthält "bundesliga": der längere Name zählt
        val ownHit = own.any { a -> title.contains(a) && others.none { o -> o.length > a.length && o.contains(a) && title.contains(o) } }
        val otherHit = others.any { o -> title.contains(o) && own.none { a -> a.length > o.length && a.contains(o) && title.contains(a) } }
        return otherHit && !ownHit
    }

    private val leagueWords = java.util.concurrent.ConcurrentHashMap<String, Pair<List<String>, List<String>>>()

    private val footballWords = listOf("fussball", "football", "futbol", "liga", "lig ", "league", "cup", "kupa", "pokal", "mac", "canli")

    // ---- Sendernamen aus dem TV-Plan den eigenen Sendern zuordnen ----

    // Wörter, die beim Vergleich der Sendernamen nicht zählen (Qualität, Länder, liveonsat-Zusätze wie "($/geo/R)")
    private val nameNoise = setOf(
        "hd", "fhd", "uhd", "4k", "sd", "tv", "tr", "de", "at", "ch", "live", "geo", "r", "online", "bar", "streaming",
        "turkiye", "turkey", "germany", "deutschland", "deutsch", "austria", "osterreich", "schweiz", "swiss",
        "italia", "espana", "france", "belgium", "hungary", "slovenija", "bih", "srbija", "hrvatska", "romania", "ro", "polska",
        "baltic", "bulgaria", "suomi", "portugal", "nederland", "netherlands", "greece", "hellas", "cyprus", "uk", "ireland",
        "danmark", "denmark", "sverige", "norge", "czech", "cz", "slovakia", "sk", "albania", "kosovo", "macedonia", "mk",
    )

    // Schreibweisen vereinheitlichen: "beIN SPORT 1" = "beIN Sports 1"
    private val tokenAlias = mapOf("sports" to "sport", "spor" to "sport", "sporty" to "sport")

    private fun nameTokens(s: String): List<String> =
        norm(s).split(noWord).filter { it.isNotEmpty() && it !in nameNoise }.map { tokenAlias[it] ?: it }

    /**
     * Eigene Sender zu einem Sendernamen aus der Gemeinschaftsliste (Name eines anderen Geräts/Anbieters):
     * erst genau gleiche Wörter, sonst alle Wörter enthalten.
     */
    fun byOwnName(name: String, idx: NameIndex, limit: Int = 3): List<NumberedChannel> {
        val t = nameTokens(name)
        if (t.isEmpty()) return emptyList()
        val exact = " " + t.joinToString(" ") + " "
        val same = idx.items.filter { it.second == exact }.map { it.first }
        if (same.isNotEmpty()) return same.take(limit)
        return idx.items.filter { (_, n) -> t.all { n.contains(" $it ") } }.map { it.first }.take(limit)
    }

    /** Eigene Sender mit vorbereiteten Namen und Land (einmal je Fenster). */
    class NameIndex(val items: List<Pair<NumberedChannel, String>>, val countries: List<String?> = emptyList())

    fun nameIndex(lineup: Lineup): NameIndex = names?.takeIf { it.first === lineup }?.second ?: buildNames(lineup).also { names = lineup to it }

    /** Sendernamen der aktuellen Liste – bleiben, solange sich die Liste nicht ändert (jedes Öffnen von „Fußball heute“ rechnete neu) */
    @Volatile private var names: Pair<Lineup, NameIndex>? = null
    fun forget() { names = null }

    private fun buildNames(lineup: Lineup): NameIndex =
        NameIndex(
            lineup.all.map { it to " " + nameTokens(it.channel.name).joinToString(" ") + " " },
            lineup.all.map { ownCountry(it.channel) },
        )

    // Länder-Kürzel, wie sie vorne/hinten in Sendernamen oder Gruppen stehen ("FR: …", "… FR", Gruppe "FR | SPORT")
    private val shortCodes = setOf(
        "fr", "de", "tr", "uk", "it", "es", "pl", "pt", "nl", "be", "ru", "ro", "hr", "rs", "ba", "si", "al", "gr", "bg", "hu",
        "cz", "sk", "dk", "se", "no", "fi", "at", "ch", "kz", "gb", "ger", "fra", "ita", "esp", "por", "pol", "rus",
    )
    private val shortAlias = mapOf("gb" to "uk", "ger" to "de", "fra" to "fr", "ita" to "it", "esp" to "es", "por" to "pt", "pol" to "pl", "rus" to "ru")

    // Länderkürzel, wie sie als Vorsatz stehen: "BE: DAZN 1", "| PT | Sport TV", Gruppe "BE-BELGIUM"
    private val prefixCodes = shortCodes + setOf("ie", "us", "ca", "mk", "xk", "cy", "ua", "lt", "lv", "ee", "me", "az", "tur", "bel", "ned", "sui", "aut")
    private val prefixAlias = shortAlias + mapOf("tur" to "tr", "bel" to "be", "ned" to "nl", "sui" to "ch", "aut" to "at", "ie" to "uk")
    // im Sendernamen nur mit ":" "|" oder Klammer (ein Bindestrich wäre z. B. bei "RS-TV" kein Länder-Vorsatz),
    // in der Gruppe auch mit Bindestrich ("BE-BELGIUM", "DE-Doku")
    private val namePrefixRx = Regex("""^\s*[|(\[]?\s*([A-Za-z]{2,3})\s*[:|)\]]""")
    private val groupPrefixRx = Regex("""^\s*[|(\[]?\s*([A-Za-z]{2,3})\s*[:|)\]\-–]""")
    private fun prefixCountry(s: String, rx: Regex): String? =
        rx.find(s)?.groupValues?.get(1)?.lowercase(Locale.ROOT)?.takeIf { it in prefixCodes }?.let { prefixAlias[it] ?: it }

    /**
     * Land eines eigenen Senders. Der ausdrückliche Vorsatz im Namen ("BE: …") und die Gruppe ("BE-BELGIUM") zählen
     * zuerst – vor der tvg-id, denn Anbieter übernehmen die oft vom deutschen Sender ("dazn1.de" beim belgischen DAZN).
     */
    fun ownCountry(ch: Channel): String? {
        prefixCountry(ch.name, namePrefixRx)?.let { return it }
        prefixCountry(ch.group, groupPrefixRx)?.let { return it }
        listedCountry(ch.group)?.let { return it }
        Epg.countryOf(ch)?.let { return it }
        listedCountry(ch.name)?.let { return it }
        listedCountry(ch.group)?.let { return it }
        for (s in listOf(ch.name, ch.group)) {
            val w = norm(s).split(noWord).filter { it.isNotEmpty() }
            for (c in listOfNotNull(w.firstOrNull(), w.lastOrNull())) if (c in shortCodes) return shortAlias[c] ?: c
        }
        return null
    }

    // Länder in Sendernamen von liveonsat (z. B. "Disney+ Norge", "Sky Sport Deutschland", "beIN Sports Türkiye")
    private val listedCountryWords = mapOf(
        "norge" to "no", "norway" to "no", "deutschland" to "de", "germany" to "de", "deutsch" to "de",
        "turkiye" to "tr", "turkey" to "tr", "austria" to "at", "osterreich" to "at", "schweiz" to "ch", "swiss" to "ch",
        "uk" to "uk", "ireland" to "uk", "italia" to "it", "espana" to "es", "france" to "fr", "belgium" to "be",
        "polska" to "pl", "portugal" to "pt", "nederland" to "nl", "netherlands" to "nl", "danmark" to "dk", "denmark" to "dk",
        "sverige" to "se", "suomi" to "fi", "bih" to "ba", "srbija" to "rs", "hrvatska" to "hr", "slovenija" to "si",
        "hungary" to "hu", "romania" to "ro", "bulgaria" to "bg", "greece" to "gr", "hellas" to "gr", "cyprus" to "cy",
        "czech" to "cz", "slovakia" to "sk", "albania" to "al", "kosovo" to "xk", "macedonia" to "mk", "baltic" to "baltic",
        "francais" to "fr", "italy" to "it", "spain" to "es", "poland" to "pl", "russia" to "ru", "rossiya" to "ru",
        "qazaqstan" to "kz", "kazakhstan" to "kz", "english" to "uk",
        "belgique" to "be", "belgie" to "be", "belgien" to "be", "sweden" to "se", "finland" to "fi", "croatia" to "hr",
        "serbia" to "rs", "bosnia" to "ba", "slovenia" to "si", "turkei" to "tr", "armenia" to "am", "georgia" to "ge",
        "israel" to "il", "ukraine" to "ua", "arabia" to "ar", "mena" to "ar", "usa" to "us", "canada" to "ca",
    )

    private val countryNames = mapOf(
        "be" to "Belgien", "fr" to "Frankreich", "es" to "Spanien", "it" to "Italien", "pt" to "Portugal", "nl" to "Niederlande",
        "uk" to "England", "pl" to "Polen", "ro" to "Rumänien", "bg" to "Bulgarien", "gr" to "Griechenland", "rs" to "Serbien",
        "hr" to "Kroatien", "ba" to "Bosnien", "si" to "Slowenien", "hu" to "Ungarn", "cz" to "Tschechien", "sk" to "Slowakei",
        "dk" to "Dänemark", "se" to "Schweden", "no" to "Norwegen", "fi" to "Finnland", "ru" to "Russland", "al" to "Albanien",
        "de" to "Deutschland", "at" to "Österreich", "ch" to "Schweiz", "tr" to "Türkei", "am" to "Armenien", "us" to "USA",
    )

    /**
     * Hinweis für die Auswahl: Der Sender aus dem TV-Plan gehört zu einem Land, aber der erste Vorschlag aus der eigenen
     * Liste nicht (z. B. „DAZN Belgium“ → nur deutsche DAZN-Sender gefunden). null = passt oder Land unbekannt.
     */
    fun otherCountryHint(listed: String, first: Channel?): String? {
        val lc = listedCountry(listed) ?: return null
        if (first == null || ownCountry(first) == lc) return null
        return "Kein Sender aus ${countryNames[lc] ?: lc.uppercase(Locale.ROOT)} mit diesem Namen in deiner Liste – das sind ähnliche aus anderen Ländern."
    }

    /** Land eines Senders laut liveonsat-Namen (null = nicht angegeben). */
    fun listedCountry(listed: String): String? =
        norm(listed).split(noWord).firstNotNullOfOrNull { listedCountryWords[it] }

    /** Eigene Listen sind meist deutsch/türkisch: Sender ohne erkennbares Land gelten nur für diese Länder. */
    private val homeCountries = setOf("de", "tr", "at", "ch")

    /**
     * Eigene Sender, deren Name zum Sender aus dem TV-Plan passt (z. B. "beIN Sports 1" → "TR: BEIN SPORTS 1 HD").
     * Das Land muss passen: "Disney+ Norge" ist NICHT der türkische oder deutsche Disney-Sender.
     */
    fun matchByName(listed: String, idx: NameIndex): List<NumberedChannel> {
        val t = nameTokens(listed)
        if (t.isEmpty()) return emptyList()
        val lc = listedCountry(listed)
        return idx.items.indices.filter { i ->
            val n = idx.items[i].second
            if (!t.all { n.contains(" $it ") }) return@filter false
            val own = idx.countries.getOrNull(i)
            lc == null || own == lc || (own == null && lc in homeCountries)
        }.map { idx.items[it].first }.take(4)
    }

    // Wörter, die für die Ähnlichkeitssuche zu allgemein sind
    private val weakTokens = setOf("sport", "channel", "tv", "plus", "streaming", "connect", "max", "premium")

    /**
     * Ähnliche eigene Sender für einen Sender aus dem TV-Plan, OHNE Länder-Prüfung (zum Selbst-Auswählen).
     * Erst alle Wörter, sonst alle aussagekräftigen Wörter; passendes Land zuerst.
     */
    fun matchByNameLoose(listed: String, idx: NameIndex, limit: Int = 12): List<NumberedChannel> {
        val t = nameTokens(listed)
        if (t.isEmpty()) return emptyList()
        val lc = listedCountry(listed)
        fun find(tokens: List<String>) = idx.items.indices.filter { i -> tokens.all { idx.items[i].second.contains(" $it ") } }
        var hits = find(t)
        if (hits.isEmpty()) {
            val strong = t.filter { it !in weakTokens }
            if (strong.isNotEmpty() && strong.size < t.size) hits = find(strong)
        }
        return hits.sortedBy { i -> if (lc != null && idx.countries.getOrNull(i) == lc) 0 else 1 }
            .map { idx.items[it].first }.take(limit)
    }

    /** Vorbereitete Programmzeitschrift: je Sender die Sendungen des Tages mit vereinfachtem Titel. */
    class EpgIndex(val items: List<Pair<NumberedChannel, List<Pair<Programme, String>>>>)

    fun index(epg: Epg, lineup: Lineup, from: Long, to: Long): EpgIndex {
        // dieselbe Sendung steht bei HD/FHD/4K desselben Senders – jeden Titel nur einmal vereinfachen
        val seen = HashMap<String, String>()
        return EpgIndex(
            lineup.all.mapNotNull { nc ->
                val progs = epg.programmes(nc.channel)?.filter { it.stop > from && it.start < to } ?: return@mapNotNull null
                if (progs.isEmpty()) null else nc to progs.map { it to seen.getOrPut(it.title) { norm(it.title) } }
            },
        )
    }

    /** Sender, die das Spiel laut Programmzeitschrift zeigen (sichere zuerst). */
    fun channelsFor(m: TodayMatch, idx: EpgIndex): List<MatchChannel> {
        val t1 = tokens(m.home)
        val t2 = tokens(m.away)
        val out = ArrayList<MatchChannel>()
        val possible = ArrayList<MatchChannel>()
        val leagueKey = norm(m.league)
        idx.items.forEach { (nc, progs) ->
            for ((p, t) in progs) {
                // Sendung muss den Anstoß abdecken (Vorberichte zählen mit)
                if (p.stop < m.kickoff + 20 * 60_000L || p.start > m.kickoff + 30 * 60_000L) continue
                val h1 = t1.any { t.contains(it) }
                val h2 = t2.any { t.contains(it) }
                val sure = h1 && h2
                val other = namesOtherLeague(t, m.league)
                val likely = (h1 || h2) && footballWords.any { t.contains(it) } && !other
                if (sure || likely) {
                    out.add(MatchChannel(nc, p, sure))
                    break
                }
                // Notlösung: zur Anstoßzeit läuft dort Fußball aus diesem Wettbewerb (ohne Mannschaftsnamen im Titel)
                if (!other && (t.contains(leagueKey) || genericFootball.any { t.contains(it) })) {
                    possible.add(MatchChannel(nc, p, false))
                    break
                }
            }
        }
        val sorted = out.sortedWith(compareBy({ !it.sure }, { it.channel.number }))
        return if (sorted.isNotEmpty()) sorted else possible.sortedBy { it.channel.number }.take(10)
    }
}
