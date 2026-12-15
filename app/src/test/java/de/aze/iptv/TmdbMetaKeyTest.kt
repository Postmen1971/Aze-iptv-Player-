package de.aze.iptv

import de.aze.iptv.data.TmdbMeta
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Gleiche Schlüssel wie der nächtliche GitHub-Ablauf (.github/tmdb/aze_key.py) – sonst passt die gemeinsame Datei nicht */
class TmdbMetaKeyTest {
    @Test fun sameKeysAsSharedFile() {
        val f = listOf(File("../.github/tmdb/key_cases.tsv"), File(".github/tmdb/key_cases.tsv")).first { it.exists() }
        f.readLines(Charsets.UTF_8).filter { it.isNotBlank() }.forEach { line ->
            val (s, name, year, key, short) = line.split('\t')
            val k = TmdbMeta.key(s == "s", name, year.ifEmpty { null })
            assertEquals("Schlüssel für „$name“", key, k)
            assertEquals("Prüfsumme für „$name“", short, TmdbMeta.short(k))
        }
    }

    @Test fun yearVariants() {
        assertEquals(listOf("m|john wick|2014", "m|john wick|2013", "m|john wick|2015", "m|john wick|"), TmdbMeta.variants("m|john wick|2014"))
        assertEquals(listOf("s|dark|"), TmdbMeta.variants("s|dark|"))
    }

    @Test fun sharedFileFillsNotFound() {
        val dir = kotlin.io.path.createTempDirectory().toFile()
        TmdbMeta.init(dir)
        TmdbMeta.put("m|testfilm|2001", null)
        assertTrue(TmdbMeta.open("m|testfilm|2001"))
        val gz = java.io.ByteArrayOutputStream().also { b ->
            java.util.zip.GZIPOutputStream(b).bufferedWriter().use { it.write(TmdbMeta.short("m|testfilm|2002") + "\t1\tDrama\tkw\tEine Beschreibung\n") }
        }.toByteArray()
        val wanted = TmdbMeta.variants("m|testfilm|2001").associateBy { TmdbMeta.short(it) }.mapValues { "m|testfilm|2001" }
        assertEquals(1, TmdbMeta.importShared(java.io.ByteArrayInputStream(gz), wanted))
        assertFalse(TmdbMeta.open("m|testfilm|2001"))
        assertEquals("Eine Beschreibung", TmdbMeta.readAll()["m|testfilm|2001"]?.overview)
    }
}
