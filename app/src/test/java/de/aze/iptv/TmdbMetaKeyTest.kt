package de.aze.iptv

import de.aze.iptv.data.TmdbMeta
import org.junit.Assert.assertEquals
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
}
