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

    /** längste einstellbare Verzögerung und Schrittweite (Sekunden) */
    const val MAX_DELAY = 120
    const val DELAY_STEP = 5

    /**
     * Meldungen mit ihrer Wartezeit (Aziz 24.12.: je Liga). Halbzeit-/Endstände mehrerer Ligen stehen in EINER Karte –
     * haben die Ligen verschiedene Verzögerungen, wird die Karte danach aufgeteilt.
     */
    fun delayed(n: Notice, delays: Map<String, Int>): List<Pair<Int, Notice>> =
        n.matches.groupBy { delays[it.league] ?: 0 }.map { (sec, ms) -> sec to if (ms.size == n.matches.size) n else Notice(n.kind, ms, n.home, n.was) }

    enum class Kind { GOAL, REVOKED, HALF, END }

    /**
     * Eine Meldung. Tor/aberkanntes Tor: genau ein Spiel, [home] = betroffene Mannschaft (null = unklar), [was] = Stand vorher.
     * Halbzeit/Ende: alle Spiele, bei denen es bei derselben Abfrage so weit war (samstags sonst fünf Karten nacheinander).
     */
    class Notice(val kind: Kind, val matches: List<TodayMatch>, val home: Boolean? = null, val was: String? = null) {
        val match get() = matches.first()
    }

    /**
     * Merkt sich den Stand je Spiel und meldet, was sich geändert hat (Aziz 22.12.: aberkannte Tore, Halbzeit, Endstand).
     * Spiele, die vorher nicht bekannt waren (erste Abfrage), melden nichts. Fällt ein Stand zurück, wird erst bei der
     * nächsten Abfrage gemeldet (die Quelle wackelt manchmal kurz) – in der Pause und nach dem Ende sofort.
     */
    class Tracker {
        private class State(var score: Pair<Int, Int>, var status: String, var live: Boolean, var drop: Pair<Int, Int>? = null)
        private val known = HashMap<String, State>()

        fun reset() = known.clear()

        /** [now] = nur die gewählten Ligen (siehe [big]) */
        fun update(now: List<TodayMatch>): List<Notice> {
            val out = ArrayList<Notice>()
            val half = ArrayList<TodayMatch>()
            val end = ArrayList<TodayMatch>()
            for (m in now) {
                val n = parse(m.score)
                val s = known[m.id]
                if (s == null) { known[m.id] = State(n ?: (0 to 0), m.status, m.live); continue }
                val pause = m.status == "HZ" || m.status == "Ende"
                if (n != null) {
                    val o = s.score
                    if (n.first < o.first || n.second < o.second) {
                        if (s.drop == n || pause) {
                            out.add(Notice(Kind.REVOKED, listOf(m), if (n.first < o.first && n.second < o.second) null else n.first < o.first, "${o.first}:${o.second}"))
                            // zugleich ein Tor auf der anderen Seite (2:0 → 1:1 zwischen zwei Abfragen)
                            if (n.first > o.first || n.second > o.second) out.add(Notice(Kind.GOAL, listOf(m), n.first > o.first))
                            s.score = n; s.drop = null
                        } else s.drop = n
                    } else {
                        s.drop = null
                        if (n != o) {
                            out.add(Notice(Kind.GOAL, listOf(m), if (n.first > o.first && n.second > o.second) null else n.first > o.first))
                            s.score = n
                        }
                    }
                }
                if (s.live && s.status != "HZ" && m.status == "HZ") half.add(m)
                if (s.live && m.status == "Ende") end.add(m)
                s.status = m.status; s.live = m.live
            }
            if (half.isNotEmpty()) out.add(Notice(Kind.HALF, half))
            if (end.isNotEmpty()) out.add(Notice(Kind.END, end))
            return out
        }
    }

    /**
     * Welches Tor wurde aberkannt? Torliste von vorher minus die von jetzt, auf der Seite [home].
     * null = nicht feststellbar (Quelle kannte den Schützen noch nicht) – dann wird nur die Mannschaft genannt.
     */
    fun revoked(before: List<MatchEvent>, now: List<MatchEvent>, home: Boolean?): MatchEvent? {
        val left = before.filter { it.isGoal }.toMutableList()
        for (e in now) if (e.isGoal) left.indexOfLast { it.home == e.home && it.name == e.name }.takeIf { it >= 0 }?.let { left.removeAt(it) }
        return left.filter { home == null || it.home == home }.maxByOrNull { it.sort }?.takeIf { it.name != "?" }
    }

    /** Anzeigedauer: Tore 10 s, Zwischen-/Endstände mehrerer Spiele etwas länger */
    fun showMs(n: Notice): Long = if (n.kind == Kind.REVOKED) 12_000L else (8_000L + 2_000L * n.matches.size).coerceIn(10_000L, 18_000L)

    /** „2:1“ → (2, 1); sonst null */
    fun parse(score: String?): Pair<Int, Int>? {
        val p = score?.split(":") ?: return null
        if (p.size != 2) return null
        val a = p[0].trim().toIntOrNull() ?: return null
        val b = p[1].trim().toIntOrNull() ?: return null
        return a to b
    }

    /** Was in der Leiste steht: laufende Spiele (nach Liga, Anstoß). */
    fun shown(now: List<TodayMatch>, leagues: Set<String> = BIG): List<TodayMatch> =
        big(now, leagues).filter { it.live }.sortedWith(compareBy({ it.league }, { it.kickoff }))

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
    fun nextPollMs(now: List<TodayMatch>, nowMs: Long, liveMs: Long = 45_000L, leagues: Set<String> = BIG): Long {
        val big = big(now, leagues)
        if (big.any { it.live }) return liveMs
        val next = big.filter { it.status.isEmpty() && it.kickoff > nowMs - 10 * 60_000L }.minOfOrNull { it.kickoff }
        val max = 15 * 60_000L
        if (next == null) return max
        val wait = next - nowMs - 3 * 60_000L
        return wait.coerceIn(liveMs, max)
    }
}
