package de.aze.iptv.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Auflösung bei Filmen und Folgen (Aziz 08.12.) */
class VideoResTest {
    @Test
    fun stufen() {
        assertEquals("1080p · Full HD", VideoRes.info("1920x1080", VideoRes.From.PROVIDER)!!.badge)
        // Kinoformat (schwarze Balken weggeschnitten) zählt trotzdem als 1080p
        assertEquals("1080p · Full HD", VideoRes.info("1920x800", VideoRes.From.PROVIDER)!!.badge)
        assertEquals("1080p · Full HD", VideoRes.info("1440x1080", VideoRes.From.PROVIDER)!!.badge)
        assertEquals("4K · Ultra HD", VideoRes.info("3840x1608", VideoRes.From.PROVIDER)!!.badge)
        assertEquals("720p · HD", VideoRes.info("1280x534", VideoRes.From.PROVIDER)!!.badge)
        assertEquals("576p · SD", VideoRes.info("720x576", VideoRes.From.PROVIDER)!!.badge)
        assertEquals("480p · SD", VideoRes.info("720x480", VideoRes.From.PROVIDER)!!.badge)
        assertEquals("1080p (Full HD) · 1920 × 800 · laut Anbieter", VideoRes.info("1920x800", VideoRes.From.PROVIDER)!!.line)
    }

    @Test
    fun anbieterAngabe() {
        val info = JSONObject("""{"plot":"x","video":{"index":0,"codec_name":"hevc","width":3840,"height":2160}}""")
        assertEquals("3840x2160", VideoRes.fromProvider(info))
        // manche Anbieter schicken eine leere Liste statt eines Objekts
        assertNull(VideoRes.fromProvider(JSONObject("""{"video":[]}""")))
        assertEquals("1280x720", VideoRes.fromProvider(JSONObject("""{"video":{"coded_width":1280,"coded_height":720}}""")))
        assertNull(VideoRes.fromProvider(JSONObject("""{"plot":"x"}""")))
    }

    @Test
    fun titel() {
        assertEquals(2160, VideoRes.fromTitle("DE - Avatar (4K)"))
        assertEquals(2160, VideoRes.fromTitle("Dune UHD"))
        assertEquals(1080, VideoRes.fromTitle("TR: Film FHD"))
        assertEquals(1080, VideoRes.fromTitle("Film [1080p]"))
        assertEquals(720, VideoRes.fromTitle("Film 720p"))
        // bloßes „HD“ und Jahreszahlen zählen nicht
        assertNull(VideoRes.fromTitle("Film HD"))
        assertNull(VideoRes.fromTitle("Blade Runner 2049"))
        assertNull(VideoRes.fromTitle("Hazine Avcısı"))
    }

    @Test
    fun gemessenGehtVor() {
        val r = VideoRes.best(measured = "1280x720", provider = "1920x1080", title = "Film 4K")!!
        assertEquals("720p · HD", r.badge)
        assertEquals(VideoRes.From.MEASURED, r.from)
        assertEquals(VideoRes.From.PROVIDER, VideoRes.best(null, "1920x1080", "Film 4K")!!.from)
        assertEquals("4K (Ultra HD) · laut Titel", VideoRes.best(null, null, "Film 4K")!!.line)
        assertNull(VideoRes.best(null, null, "Film"))
    }
}
