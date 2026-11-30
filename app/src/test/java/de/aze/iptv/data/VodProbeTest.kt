package de.aze.iptv.data

import org.junit.Assert.assertEquals
import org.junit.Test

/** Was schickt der Anbieter, wenn ein Film/eine Folge „im falschen Format“ ist (Fehler 3003, Aziz 30.11.) */
class VodProbeTest {
    private fun b(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }
    private fun s(t: String) = t.toByteArray(Charsets.ISO_8859_1)

    @Test
    fun hlsListeHinterMp4() {
        assertEquals(VodProbe.Kind.HLS, VodProbe.detect(s("#EXTM3U\n#EXT-X-VERSION:3\nseg1.ts\n"), "video/mp4"))
        assertEquals(VodProbe.Kind.HLS, VodProbe.detect("\uFEFF#EXTM3U\n".toByteArray(Charsets.UTF_8), null))
        assertEquals(VodProbe.Kind.HLS, VodProbe.detect(s("\r\n#EXTM3U\n"), null))
        assertEquals(VodProbe.Kind.HLS, VodProbe.detect(s("x"), "application/vnd.apple.mpegurl"))
    }

    @Test
    fun textseite() {
        assertEquals(VodProbe.Kind.HTML, VodProbe.detect(s("<!DOCTYPE html><html><body>Max connections</body></html>"), "text/html"))
        assertEquals(VodProbe.Kind.HTML, VodProbe.detect(s("<html>"), null))
        assertEquals(VodProbe.Kind.TEXT, VodProbe.detect(s("Too many connections. Please try again later."), null))
        assertEquals(VodProbe.Kind.TEXT, VodProbe.detect(s("{\"error\":\"expired\"}"), "application/json"))
    }

    @Test
    fun formate() {
        assertEquals(VodProbe.Kind.ASF, VodProbe.detect(b(0x30, 0x26, 0xB2, 0x75, 0x8E, 0x66, 0xCF, 0x11, 0xA6, 0xD9), null))
        assertEquals(VodProbe.Kind.RM, VodProbe.detect(s(".RMF\u0000\u0000\u0000\u0012"), null))
        assertEquals(VodProbe.Kind.AVI, VodProbe.detect(s("RIFF\u0010\u0000\u0000\u0000AVI LIST"), null))
        assertEquals(VodProbe.Kind.MKV, VodProbe.detect(b(0x1A, 0x45, 0xDF, 0xA3, 0x01, 0x00), null))
        assertEquals(VodProbe.Kind.MP4, VodProbe.detect(b(0, 0, 0, 0x20) + s("ftypisom"), null))
        assertEquals(VodProbe.Kind.FLV, VodProbe.detect(s("FLV\u0001\u0005"), null))
        val ts = ByteArray(376); ts[0] = 0x47; ts[188] = 0x47; ts[1] = 0x40
        assertEquals(VodProbe.Kind.TS, VodProbe.detect(ts, "video/mp2t"))
        assertEquals(VodProbe.Kind.EMPTY, VodProbe.detect(ByteArray(0), null))
        assertEquals(VodProbe.Kind.OTHER, VodProbe.detect(b(0x00, 0x01, 0x02, 0x03, 0x88, 0x99, 0x10, 0x00), null))
    }
}
