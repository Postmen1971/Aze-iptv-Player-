package de.aze.iptv

import de.aze.iptv.data.Topics
import de.aze.iptv.data.VodSearch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TopicsTest {
    private fun fp(title: String, cat: String = "", desc: String = "") = Topics.analyze(title, cat, desc)
    private fun text(vararg s: String) = VodSearch.normalize(s.joinToString(" "))

    @Test fun fingerprintFindsThemesInCompoundWords() {
        val f = fp("Das Leben im Swingerclub", "Dokumentation", "Paare erzählen, warum sie den Partnertausch ausprobieren.")
        assertTrue("sexualitat" in f.keys)
        assertTrue("alternativ" in f.keys)
        assertTrue("partnerschaft" in f.keys)
        assertTrue("doku" in f.keys)
    }

    @Test fun swingerQueryFindsRelatedDocsButNotRandomDocs() {
        val q = Topics.query("Dokumentationen über Swinger-Paare")
        assertTrue(q.direct.containsAll(listOf("doku", "partnerschaft")))
        val related = Topics.match(q, fp("Offene Beziehungen – Liebe ohne Grenzen", "Reportage", "Paare leben eine offene Beziehung."), text("Offene Beziehungen Reportage"))
        assertNotNull(related)
        assertTrue(related!!.reason.startsWith("Ähnlich wegen:"))
        // eine Doku über Autos teilt nur „Doku“ → kein Treffer (nie wegen eines einzigen Schlagworts)
        assertNull(Topics.match(q, fp("Die schnellsten Autos der Welt", "Dokumentation"), text("Die schnellsten Autos der Welt")))
    }

    @Test fun plainWordsWorkWithoutThemes() {
        val q = Topics.query("Kahramanmaraş")
        assertEquals(0, q.direct.size)
        assertNotNull(Topics.match(q, fp("Der Schatz von Kahramanmaraş"), text("Der Schatz von Kahramanmaraş")))
        assertNull(Topics.match(q, fp("Heidi"), text("Heidi")))
    }

    @Test fun turkishWords() {
        assertTrue("crime" in fp("Cinayet Dosyası").keys)
        assertTrue("doku" in fp("Belgesel: Osmanlı Tarihi").keys)
        assertTrue("geschichte" in fp("Belgesel: Osmanlı Tarihi").keys)
    }

    @Test fun timeTravelAndMurder() {
        assertTrue("zeitreise" in fp("Zurück in die Zukunft", "", "Marty reist mit einer Zeitmaschine in die Vergangenheit.").keys)
        val q = Topics.query("Filme über Zeitreisen")
        assertTrue("zeitreise" in q.direct)
        assertNotNull(Topics.match(q, fp("Die Zeitmaschine"), text("Die Zeitmaschine")))
        assertTrue("crime" in Topics.query("Mord").direct)
        assertNotNull(Topics.match(Topics.query("Mord"), fp("Tatort: Der Mörder im Haus", "Krimi"), text("Tatort Der Mörder im Haus Krimi")))
    }

    // Aziz 15.12.: „Lesben Liebe“ und „Inzest“ fanden nichts
    @Test fun lesbianLoveAndIncest() {
        val q = Topics.query("Lesben Liebe")
        assertTrue(q.direct.containsAll(listOf("queer", "romantik")))
        val d = "Zwei Frauen verlieben sich. Liebesfilm, Drama. lesbian relationship, coming out"
        assertNotNull(Topics.match(q, fp("Blau ist eine warme Farbe", "Filme", d), text("Blau ist eine warme Farbe", d)))
        assertNull(Topics.match(q, fp("Stirb langsam", "Action"), text("Stirb langsam Action")))
        val i = Topics.query("Inzest")
        val di = "Ein Geschwisterpaar verbirgt eine verbotene Liebe. incest, siblings"
        assertNotNull(Topics.match(i, fp("Verbotene Liebe", "Drama", di), text("Verbotene Liebe Drama", di)))
        assertEquals("lesb", Topics.stem("lesben"))
        assertEquals("lieb", Topics.stem("liebe"))
    }
}
