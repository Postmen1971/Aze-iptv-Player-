package de.aze.iptv

import de.aze.iptv.data.LiveTicker
import de.aze.iptv.data.TodayMatch
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TickerYouthTest {
    private fun m(league: String, home: String, away: String) = TodayMatch("1", league, home, away, 0, "50'", "1:0", true)

    @Test fun clubYouthIsHidden() {
        assertTrue(LiveTicker.youthClub(m("Champions League", "Bayern München U19", "Arsenal U19")))
        assertTrue(LiveTicker.youthClub(m("Premier League", "Chelsea U21", "Everton U21")))
        assertTrue(LiveTicker.youthClub(m("Bundesliga", "Borussia Dortmund II", "VfB Stuttgart II")))
    }

    @Test fun nationalYouthAndSeniorStay() {
        assertFalse(LiveTicker.youthClub(m("Länderspiel", "Germany U21", "France U21")))
        assertFalse(LiveTicker.youthClub(m("Champions League", "Germany U21", "Türkiye U21")))
        assertFalse(LiveTicker.youthClub(m("Bundesliga", "Bayern München", "Borussia Dortmund")))
    }
}
