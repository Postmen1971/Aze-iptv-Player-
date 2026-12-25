package de.aze.iptv.data

/**
 * AZE Deep Discovery – Themen-Wörterbuch und Topic Analyzer (Aziz 14.12.).
 *
 * Jeder Inhalt (Sendung aus der Programmzeitschrift, Film, Serie) bekommt einen thematischen Fingerabdruck:
 * welche Themen darin vorkommen und wie stark (0..1). Grundlage sind nur die echten Daten (Titel, Kategorie/Genre,
 * Beschreibung) – Wörter auf Deutsch, Türkisch und Englisch, auch in zusammengesetzten Wörtern („Swingerpaare“).
 * Sensible Themen werden neutral behandelt wie alle anderen. Läuft komplett auf dem Gerät.
 * Reine Rechenregel ohne Android (Unit-Test TopicsTest).
 */
object Topics {
    class Topic(val id: String, val label: String, val related: List<String>)

    /** Wortstamm: [exact] = nur ganzes Wort; Wörter mit Leerzeichen = Wortgruppe */
    private class Stem(val text: String, val topic: Int, val exact: Boolean)

    private val defs: List<Triple<String, String, String>> = listOf(
        // id, Anzeige, Wortstämme (normalisiert; „$“ = nur ganzes Wort) | verwandte Themen nach „|“
        Triple("partnerschaft", "Partnerschaft", "beziehung partner ehe$ ehen$ ehepaar paare paar$ hochzeit scheidung affare seitensprung fremdgeh swinger partnertausch eifersucht treue relationship couple marriage divorce evlilik iliski bosanma ihanet|sexualitat familie psychologie romantik"),
        Triple("sexualitat", "Sexualität", "sex$ sexual sexuell erotik erotisch lust$ intim swinger partnertausch fetisch bdsm nackt fkk bordell prostitu cinsel erotic|partnerschaft tabu alternativ queer"),
        Triple("queer", "Lesbisch, schwul & queer", "lesb lezbiyen schwul gay$ gays$ homosex queer lgbt bisexu transgender transsexu escinsel coming out|sexualitat romantik partnerschaft"),
        Triple("alternativ", "Alternative Lebensformen", "swinger partnertausch polyamor offene beziehung offene ehe aussteiger kommune lebensform lebensmodell lebensweise minimalis nomad vanlife tiny house wohnmobil auswander selbstversorg|gesellschaft partnerschaft tabu"),
        Triple("tabu", "Gesellschaftliche Tabuthemen", "tabu verbot verboten scham geheim skandal verborgen stigma unaussprech grenzen doppelleben inzest incest ensest|gesellschaft psychologie"),
        Triple("gesellschaft", "Gesellschaft", "gesellschaft sozial soziolog armut obdachlos migration integration rassismus gleichberecht generation jugend alltag schicksal milieu toplum society social|tabu politik psychologie"),
        Triple("psychologie", "Psychologie", "psycho seele trauma depress angst sucht therapie verhalten emotion gefuhl narziss mental manipul psikoloji|gesellschaft medizin"),
        Triple("familie", "Familie", "famil eltern mutter vater kinder geschwister adoption erzieh grossfamilie aile cocuk family|partnerschaft gesellschaft"),
        Triple("crime", "True Crime & Verbrechen", "mord morder verbrech krimi crime kriminal tater opfer ermittl polizei kommissar gangster mafia raub betrug entfuhr serienkiller killer gefangnis knast justiz gericht cinayet polis katil detektiv detective|thriller gesellschaft"),
        Triple("geschichte", "Geschichte", "geschicht histor antik mittelalter kaiser konig weltkrieg romer agypt osman ottoman nazi ddr kalter krieg tarih history archaolog dynastie|krieg wissenschaft"),
        Triple("krieg", "Krieg & Militär", "krieg militar soldat armee schlacht waffe panzer bundeswehr savas asker war$ battle terror|geschichte politik"),
        Triple("politik", "Politik", "politik wahl$ wahlen regierung kanzler prasident parlament partei demokrat diktat siyaset politic|gesellschaft wirtschaft"),
        Triple("wirtschaft", "Wirtschaft & Geld", "wirtschaft geld finanz borse aktie bank konzern firma unternehm millionar reichtum luxus ekonomi money business|gesellschaft"),
        Triple("wissenschaft", "Wissenschaft", "wissenschaft forsch physik chemie biolog experiment labor erfind mathemat quanten evolution bilim science|technik weltall natur"),
        Triple("weltall", "Weltall", "weltall kosmos planet galax universum astronaut raumfahrt mars$ mond$ nasa sterne uzay space$|wissenschaft"),
        Triple("technik", "Technik", "technik technolog computer roboter robot kunstliche intelligenz internet digital autos motor flugzeug eisenbahn maschine ingenieur teknoloji|wissenschaft"),
        Triple("natur", "Natur & Tiere", "natur tier wild dschungel ozean meer wald safari haie lowe wolf vogel insekt umwelt klima vulkan doga hayvan nature animal wildlife|wissenschaft reisen"),
        Triple("medizin", "Medizin & Gesundheit", "medizin arzt arzte klinik krankenhaus notaufnahme krank gesund operation chirurg virus pandem ernahrung saglik hastane doctor hospital|psychologie"),
        Triple("reisen", "Reisen & Länder", "reise urlaub lander stadte kultur kreuzfahrt insel gezi seyahat travel|natur essen"),
        Triple("essen", "Essen & Kochen", "koch kuche rezept essen lebensmittel backen restaurant food yemek mutfak|reisen"),
        Triple("sport", "Sport", "sport fussball futbol bundesliga champions tennis boxen formel motorsport olymp basketball handball soccer football|"),
        Triple("musik", "Musik", "musik konzert sanger song schlager rock$ rap$ hip hop jazz oper muzik sarki music|"),
        Triple("religion", "Religion & Glaube", "relig glaube kirche islam christ juden judisch gott bibel koran kloster sekte inanc cami faith|gesellschaft geschichte"),
        Triple("mystery", "Mystery & Übersinnliches", "mystery mythos ratsel ubersinn geister paranormal ufo alien verschwor legende fluch gizem|horror"),
        Triple("horror", "Horror", "horror grusel zombie vampir damon exorz korku slasher|mystery thriller"),
        Triple("thriller", "Thriller", "thriller spannung geisel flucht rache psychothriller gerilim|crime action"),
        Triple("action", "Action", "action kampf explosion schiesserei agent spion martial aksiyon|thriller krieg"),
        Triple("komodie", "Komödie", "komod comedy lustig humor satire parodie kabarett komedi sitcom|"),
        Triple("romantik", "Liebe & Romantik", "liebe romant romanze verliebt ask$ sevda romance love|partnerschaft"),
        Triple("drama", "Drama", "drama tragod dram$|"),
        Triple("kinder", "Kinder & Animation", "zeichentrick animation anime cartoon trickfilm disney pixar cizgi kids|familie"),
        Triple("fantasy", "Fantasy & Science-Fiction", "fantasy science fiction sci fi scifi zauber magie drache zukunft dystop bilim kurgu|weltall"),
        Triple("western", "Western", "western cowboy|"),
        Triple("doku", "Doku & Reportage", "doku dokument documentary reportage report$ belgesel hintergrund magazin investigat enthull|"),
        Triple("zeitreise", "Zeitreise & Paralleluniversen", "zeitreise zeitmaschine zeitschleife zeitreisend zeitsprung paralleluniversum parallelwelt multiversum zukunft vergangenheit time travel timetravel zaman yolculugu|fantasy wissenschaft"),
        Triple("katastrophe", "Katastrophen & Überleben", "katastroph uberleben survival apokalyp weltuntergang erdbeben tsunami sturm hurrikan flugzeugabsturz absturz feuer brand untergang gestrandet felaket deprem disaster|natur action"),
        Triple("superheld", "Superhelden & Comics", "superheld superhero marvel comic mutant superkraft|action fantasy"),
        Triple("spionage", "Spionage & Geheimdienst", "spion spionage geheimdienst agent cia kgb bnd mossad verdeckt undercover casus|thriller politik"),
        Triple("cyber", "Hacker & Digitale Welt", "hacker cyber darknet internet uberwachung datenschutz algorithmus soziale medien siber|technik crime"),
        Triple("drogen", "Drogen & Sucht", "drogen kokain heroin dealer kartell sucht alkohol uyusturucu drug|crime gesellschaft psychologie"),
        Triple("maerchen", "Märchen & Sagen", "marchen sage sagen mythen fabel prinzessin hexe zwerg masal fairy|kinder fantasy"),
        Triple("kampfsport", "Kampfsport", "kampfsport karate kung fu kickbox boxer mma ninja samurai|action sport"),
        Triple("piraten", "Piraten & Seefahrt", "pirat seefahrt segel schiff kapitan meuterei korsar|abenteuer geschichte"),
        Triple("abenteuer", "Abenteuer", "abenteuer expedition schatz entdecker dschungel macera adventure|reisen action"),
        Triple("erotik", "Erotik", "erotik erotic porn xxx adult playboy strip|sexualitat"),
    )

    private const val KEY = 3
    private val PHRASES = setOf(
        "offene beziehung", "offene ehe", "tiny house", "kalter krieg", "kunstliche intelligenz", "hip hop",
        "science fiction", "sci fi", "coming out", "bilim kurgu", "time travel", "zaman yolculugu", "soziale medien", "kung fu",
    )

    val all: List<Topic>
    private val byKey = HashMap<String, MutableList<Stem>>()
    private val phrases = ArrayList<Stem>()
    /** alle Wörter eines Themas (für die Internet-Suche nach Schlagwörtern) */
    private val topicWords = HashMap<Int, MutableList<String>>()
    private val index: Map<String, Int>

    init {
        val list = ArrayList<Topic>()
        defs.forEachIndexed { i, (id, label, spec) ->
            val (words, rel) = spec.split('|').let { it[0] to it.getOrElse(1) { "" } }
            list.add(Topic(id, label, rel.split(' ').filter { it.isNotBlank() }))
            // Wortgruppen erkennen: zwei Wörter hintereinander, die zusammen einen Sinn ergeben
            val parts = words.split(' ').filter { it.isNotBlank() }
            var k = 0
            while (k < parts.size) {
                val w = parts[k]
                val pair = if (k + 1 < parts.size) w + " " + parts[k + 1] else null
                if (pair != null && pair in PHRASES) { phrases.add(Stem(VodSearch.normalize(pair), i, false)); topicWords.getOrPut(i) { ArrayList() }.add(VodSearch.normalize(pair)); k += 2; continue }
                val exact = w.endsWith("$")
                val t = VodSearch.normalize(w.trimEnd('$'))
                if (t.length >= 2) { byKey.getOrPut(t.take(KEY)) { ArrayList() }.add(Stem(t, i, exact)); topicWords.getOrPut(i) { ArrayList() }.add(t) }
                k++
            }
        }
        all = list
        index = list.withIndex().associate { it.value.id to it.index }
    }

    /** Wörter eines Themas (Stämme/Wortgruppen, normalisiert) */
    fun wordsOf(id: String): List<String> = topicWords[index[id] ?: -1].orEmpty()

    fun label(id: String) = all.getOrNull(index[id] ?: -1)?.label ?: id
    fun idOf(i: Int) = all[i].id

    /** Füllwörter, die nichts über das Thema sagen */
    val STOP = setOf(
        "uber", "die", "der", "das", "und", "mit", "von", "fur", "im", "in", "ein", "eine", "einen", "auf", "zu", "den", "dem",
        "des", "ist", "wie", "was", "zum", "zur", "bei", "aus", "oder", "nach", "als", "an", "am", "um", "es", "sich", "so",
        "film", "filme", "serie", "serien", "sendung", "sendungen", "zeig", "zeige", "mir", "ich", "suche", "etwas", "alles",
        "ve", "ile", "bir", "icin", "hakkinda", "the", "of", "and", "about", "a", "on", "to", "for", "with",
    )

    /** Treffer der Themen in einem Text: Themen-Nummer → Anzahl (verschiedene Wörter) */
    private fun hits(text: String): Map<Int, Int> {
        val n = VodSearch.normalize(text)
        if (n.isEmpty()) return emptyMap()
        val found = HashMap<Int, MutableSet<String>>()
        for (tok in n.split(' ')) {
            if (tok.length < 2) continue
            // Wortanfang
            var covered = 0
            byKey[tok.take(KEY)]?.forEach { s ->
                if (if (s.exact) tok == s.text else tok.startsWith(s.text)) {
                    found.getOrPut(s.topic) { HashSet() }.add(s.text)
                    covered = maxOf(covered, s.text.length)
                }
            }
            // zusammengesetzte Wörter: Stamm (ab 5 Buchstaben) mitten im Wort, z. B. „swingerPAARE“, „lebensMODELL“ –
            // aber nicht innerhalb eines schon erkannten Stamms („ZEITREISEn“ ist keine „Reise“)
            if (tok.length >= 8) for (i in maxOf(1, covered)..tok.length - 5) {
                byKey[tok.substring(i, i + KEY)]?.forEach { s ->
                    if (!s.exact && s.text.length >= 5 && tok.regionMatches(i, s.text, 0, s.text.length)) found.getOrPut(s.topic) { HashSet() }.add(s.text)
                }
            }
        }
        if (phrases.isNotEmpty()) for (p in phrases) if (n.contains(p.text)) found.getOrPut(p.topic) { HashSet() }.add(p.text)
        return found.mapValues { it.value.size }
    }

    /** Wörter, die auch in einer Beschreibung eindeutig eine Doku meinen */
    private val DOKU_SURE = Regex("dokumentarfilm|dokumentation|dokumentarserie|dokureihe|\\bdoku\\b|documentary|belgesel|\\breportage")

    /**
     * Thematischer Fingerabdruck: Thema → Relevanz 0..1. Titel zählt dreifach, Kategorie/Genre doppelt, Beschreibung
     * einfach; ab Gewicht 3 ist ein Thema voll da.
     */
    fun analyze(title: String, category: String = "", desc: String = ""): Map<String, Float> {
        val w = HashMap<Int, Float>()
        hits(title).forEach { (t, c) -> w[t] = (w[t] ?: 0f) + 3f * c }
        if (category.isNotBlank()) hits(category).forEach { (t, c) -> w[t] = (w[t] ?: 0f) + 2f * c }
        if (desc.isNotBlank()) {
            val doku = index["doku"]
            hits(desc).forEach { (t, c) ->
                // Aziz 23.12. (Foto): Spielfilme standen unter „Dokus“, weil in der Beschreibung „Hintergrund“, „enthüllt“ oder
                // „geheime Dokumente“ vorkam. Aus der Beschreibung zählt nur, was eindeutig eine Doku meint.
                if (t != doku || DOKU_SURE.containsMatchIn(VodSearch.normalize(desc))) w[t] = (w[t] ?: 0f) + 1f * c
            }
        }
        // die meisten Titel haben kein oder ein Thema: keine großen Tabellen dafür (zehntausende Einträge im Speicher)
        if (w.isEmpty()) return emptyMap()
        if (w.size == 1) return w.entries.first().let { java.util.Collections.singletonMap(all[it.key].id, minOf(1f, it.value / 3f)) }
        return w.entries.associate { all[it.key].id to minOf(1f, it.value / 3f) }
    }

    /** Suchanfrage: Themen direkt (1.0) und verwandt (0.4), dazu die Suchwörter ohne Füllwörter */
    class Query(val raw: String, val direct: Set<String>, val weights: Map<String, Float>, val words: List<String>)

    fun query(q: String): Query {
        val direct = analyze(q).keys
        val weights = HashMap<String, Float>()
        direct.forEach { weights[it] = 1f }
        direct.forEach { id -> all[index[id]!!].related.forEach { r -> if (r !in weights) weights[r] = 0.4f } }
        val words = VodSearch.normalize(q).split(' ').filter { it.length >= 3 && it !in STOP }.map { stem(it) }.distinct()
        return Query(q, direct, weights, words)
    }

    /**
     * Wörtliche Suche etwas großzügiger: Endungen weg, damit z. B. „Liebe“ auch „lieben“/„Liebesfilm“
     * findet. Mindestens 4 Buchstaben bleiben stehen.
     */
    internal fun stem(w: String): String {
        if (w.length < 6) return if (w.length == 5 && (w.endsWith("e") || w.endsWith("n") || w.endsWith("s"))) w.dropLast(1) else w
        for (suf in listOf("isch", "ung", "en", "er", "es", "e", "n", "s")) if (w.endsWith(suf) && w.length - suf.length >= 4) return w.dropLast(suf.length)
        return w
    }

    class Match(val percent: Int, val shared: List<String>, val reason: String)

    /**
     * Wie gut passt ein Inhalt (Fingerabdruck [fp], Suchtext [text] normalisiert) zur Anfrage? null = gar nicht.
     * Nie nur wegen EINES Schlagworts: hat die Anfrage zwei oder mehr Themen, müssen mindestens zwei davon
     * vorkommen – außer alle Suchwörter stehen wörtlich im Inhalt.
     */
    fun match(q: Query, fp: Map<String, Float>, text: String): Match? {
        val sharedDirect = q.direct.filter { (fp[it] ?: 0f) > 0f }
        val wordHits = if (q.words.isEmpty()) 0 else q.words.count { w -> text.contains(w) }
        val allWords = q.words.isNotEmpty() && wordHits == q.words.size
        val need = minOf(2, q.direct.size)
        if (!allWords && (need == 0 || sharedDirect.size < need)) return null
        val denom = q.direct.size.coerceAtLeast(1).toFloat()
        var overlap = 0f
        q.weights.forEach { (t, qw) -> overlap += qw * (fp[t] ?: 0f) }
        overlap = minOf(1f, overlap / denom)
        val wordPart = if (q.words.isEmpty()) 0f else wordHits.toFloat() / q.words.size
        val score = if (q.direct.isEmpty()) 0.4f + 0.6f * wordPart else 0.7f * overlap + 0.3f * wordPart
        val shared = (sharedDirect + q.weights.keys.filter { it !in q.direct && (fp[it] ?: 0f) > 0f }).distinct()
        val labels = shared.take(3).map { label(it) }
        val reason = when {
            labels.isNotEmpty() -> "Ähnlich wegen: " + labels.joinToString(", ")
            else -> "Suchwörter kommen darin vor"
        }
        return Match((score * 100).toInt().coerceIn(1, 100), shared, reason)
    }
}
