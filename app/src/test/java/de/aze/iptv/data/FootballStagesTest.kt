package de.aze.iptv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Antwort von LiveScore in Wettbewerbe zerlegen, ohne alles auszuwerten (Liveticker, 29.12.) */
class FootballStagesTest {
    private val text = """{"Ts":1,"Stages":[
        {"Sid":"1","Snm":"Bundes\"liga ]}","Scd":"bundesliga","Ccd":"germany","Events":[{"Eid":"7","T1":[{"Nm":"A [x]"}]}]},
        {"Sid":"2","Events":[{"Eid":"8"}],"Scd":"premier-division","Ccd":"ireland"},
        {"Sid":"3","Scd": "group-a", "Ccd": "champions-league","Events":[]}
    ],"Zusatz":[{"Ccd":"turkey"}]}"""

    @Test fun zerlegen() {
        val s = Football.stages(text)!!
        assertEquals(3, s.size)
        assertTrue(s.all { it.startsWith("{") && it.endsWith("}") })
        assertEquals("8", org.json.JSONObject(s[1]).getJSONArray("Events").getJSONObject(0).getString("Eid"))
        assertEquals("Bundes\"liga ]}", org.json.JSONObject(s[0]).getString("Snm"))
    }

    @Test fun nurUnsereLigen() {
        assertEquals(listOf(true, false, true), Football.stages(text)!!.map { Football.wanted(it) })
    }

    @Test fun unerwartet() {
        assertNull(Football.stages("{}"))
        assertNull(Football.stages("""{"Stages":[{"a":1}"""))
        assertEquals(0, Football.stages("""{"Stages":[]}""")!!.size)
        assertFalse(Football.wanted("{}"))
    }
}
