package de.aze.iptv.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Einheitliche Symbole (30.11.): welches Zeichen wird welches Linien-Symbol */
class GlyphsTest {
    @Test
    fun abspielenNurVorn() {
        // „▶ Weiterschauen“ = Abspielen, „◀ ▶ wählen“ = Pfeiltaste
        assertEquals(LineIcon.PLAY, Glyphs.iconAt("▶ Weiterschauen", 0))
        assertEquals(LineIcon.PLAY, Glyphs.iconAt("▶  Erklär-Video", 0))
        assertEquals(LineIcon.RIGHT, Glyphs.iconAt("◀ ▶ wählen", 2))
        assertEquals(LineIcon.LEFT, Glyphs.iconAt("◀ ▶ wählen", 0))
        assertEquals(LineIcon.RIGHT, Glyphs.iconAt("▶", 0))
        assertEquals(LineIcon.RIGHT, Glyphs.iconAt("Sender · ▶ oder OK", 9))
    }

    @Test
    fun zeichen() {
        assertEquals(LineIcon.STAR, Glyphs.iconAt("★ Merkliste", 0))
        assertEquals(LineIcon.DOWNLOAD, Glyphs.iconAt("⬇ Herunterladen", 0))
        assertEquals(LineIcon.CHECK, Glyphs.iconAt("✓ An", 0))
        assertEquals(LineIcon.RECENT, Glyphs.iconAt("↺ Zuletzt gesehen", 0))
        assertEquals(LineIcon.MENU, Glyphs.iconAt("☰ Sender", 0))
        assertEquals(LineIcon.UP, Glyphs.iconAt("▲▼", 0))
        assertEquals(LineIcon.DOWN, Glyphs.iconAt("▲▼", 1))
        assertEquals(LineIcon.PAUSE, Glyphs.iconAt("⏸ Pause", 0))
        assertNull(Glyphs.iconAt("Abspielen", 0))
    }

    @Test
    fun nurMitZeichenUmbauen() {
        assertTrue(Glyphs.has("Wischen ▲▼ = Sender"))
        assertFalse(Glyphs.has("Abspielen"))
        assertFalse(Glyphs.has("● LIVE"))
    }
}
