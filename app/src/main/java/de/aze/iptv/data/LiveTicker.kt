package de.aze.iptv.data

/**
 * Liveticker (Aziz 12.12.): Fußball-Ergebnisse dezent unten im Bild, Tore groß eingeblendet.
 * Reine Logik (ohne Android), damit sie im Unit-Test geprüft werden kann. Die Spiele kommen von [Football.today].
 */
object LiveTicker {

    /** Einstellung im Schnellmenü: aus · nur Tore · an (Leiste + Tore) */
    const val OFF = 0
    const val GOALS = 1
    const val ON = 2

    /**
     * Nur die großen Ligen (Aziz 12.12.: keine Zweitligisten, keine Amateure) – Namen wie in [Football].
     * Bewusst NICHT: 2. Bundesliga, 3. Liga, 1. Lig, Pokale (frühe Runden mit Amateuren), Eredivisie, Portugal.
     */
    val BIG = setOf(
        "Bundesliga", "Süper Lig", "Premier League", "LaLiga", "Serie A", "Ligue 1",
        "Champions League", "Europa League", "Conference League", "Länderspiel",
    )

    /** [leagues] = in den Einstellungen gewählte Ligen (ab Werk [BIG]) */
    fun big(now: List<TodayMatch>, leagues: Set<String> = BIG) = now.filter { it.league in leagues && !youthClub(it) }

    /**
     * Aziz 14.12.: keine U21-/U19-/Reserve-Spiele von VEREINEN; bei Nationalmannschaften (auch U21) schon.
     * Jugend/Reserve erkennt man am Namen (U21, U-19, II, Reserves, Youth …); Nationalmannschaft = Länderspiel
     * oder der Name ohne „U21“ ist ein Land.
     */
    private val YOUTH = Regex("""(?i)(\bU-?\d{2}\b|\bII\b|\bB\s*$|\bReserves?\b|\bYouth\b|\bJugend\b|\bAmateure\b|\bJong\b|\bPrimavera\b|\bSub-?\d{2}\b)""")
    private val COUNTRIES: Set<String> by lazy {
        val out = HashSet<String>()
        for (c in java.util.Locale.getISOCountries()) {
            val l = java.util.Locale("", c)
            out.add(l.getDisplayCountry(java.util.Locale.ENGLISH).lowercase())
            out.add(l.getDisplayCountry(java.util.Locale.GERMAN).lowercase())
        }
        out += listOf("england", "scotland", "wales", "northern ireland", "republic of ireland", "kosovo", "turkiye", "türkiye", "turkey", "usa", "czech republic", "bosnia and herzegovina", "north macedonia")
        out
    }
    private fun isCountry(team: String) = YOUTH.replace(team, " ").trim().lowercase().replace(Regex("\\s+"), " ") in COUNTRIES
    fun youthClub(m: TodayMatch): Boolean {
        if (!YOUTH.containsMatchIn(m.home) && !YOUTH.containsMatchIn(m.away)) return false
        if (m.league == "Länderspiel") return false
        return !(isCountry(m.home) && isCountry(m.away))
    }

    // Aziz 12.12.: nur Tore, keine durchlaufenden Ergebnisse → nur noch an (= Tore) / aus; altes „an mit Leiste“ zählt als an
    fun label(mode: Int) = if (mode == OFF) "aus" else "an"
    fun next(mode: Int) = if (mode == OFF) GOALS else OFF

    /** Ein gefallenes Tor: Spiel mit neuem Stand, welche Mannschaft getroffen hat (null = unklar). */
    class Goal(val match: TodayMatch, val home: Boolean?)

    /** „2:1“ → (2, 1); sonst null */
    fun parse(score: String?): Pair<Int, Int>? {
        val p = score?.split(":") ?: return null
        if (p.size != 2) return null
        val a = p[0].trim().toIntOrNull() ?: return null
        val b = p[1].trim().toIntOrNull() ?: return null
        return a to b
    }

    /**
     * Tore seit der letzten Abfrage. [before] = Stand je Spiel-Kennung von vorher (null = noch kein Stand, zählt als 0:0).
     * Spiele, die vorher gar nicht bekannt waren (erste Abfrage), melden nichts. Korrekturen nach unten melden nichts.
     */
    fun goals(before: Map<String, String?>, now: List<TodayMatch>): List<Goal> {
        val out = ArrayList<Goal>()
        for (m in now) {
            if (m.league !in BIG || youthClub(m)) continue
            if (!before.containsKey(m.id)) continue
            val (oh, oa) = parse(before[m.id]) ?: (0 to 0)
            val (nh, na) = parse(m.score) ?: continue
            if (nh + na <= oh + oa) continue
            val home = when {
                nh > oh && na <= oa -> true
                na > oa && nh <= oh -> false
                else -> null
            }
            out.add(Goal(m, home))
        }
        return out
    }

    fun snapshot(now: List<TodayMatch>): Map<String, String?> = now.associate { it.id to it.score }

    /** Was in der Leiste steht: laufende Spiele (nach Liga, Anstoß). */
    fun shown(now: List<TodayMatch>): List<TodayMatch> =
        now.filter { it.live && it.league in BIG && !youthClub(it) }.sortedWith(compareBy({ it.league }, { it.kickoff }))

    /** Text einer Zeile, z. B. „Bundesliga · Bayern München 2:1 Dortmund · 67'“ */
    fun line(m: TodayMatch): String {
        val st = when {
            m.status.isEmpty() -> ""
            m.status == "HZ" || m.status == "Ende" -> " · ${m.status}"
            m.status.all { it.isDigit() } -> " · ${m.status}'"
            else -> " · ${m.status}"
        }
        return "${m.home} ${m.score ?: "-:-"} ${m.away}$st"
    }

    /**
     * Wann wieder abfragen: läuft ein Spiel oder beginnt eins in 3 min → [liveMs];
     * sonst bis kurz vor dem nächsten Anstoß, höchstens 15 min, mindestens [liveMs].
     */
    fun nextPollMs(now: List<TodayMatch>, nowMs: Long, liveMs: Long = 45_000L): Long {
        val big = big(now)
        if (big.any { it.live }) return liveMs
        val next = big.filter { it.status.isEmpty() && it.kickoff > nowMs - 10 * 60_000L }.minOfOrNull { it.kickoff }
        val max = 15 * 60_000L
        if (next == null) return max
        val wait = next - nowMs - 3 * 60_000L
        return wait.coerceIn(liveMs, max)
    }
}
