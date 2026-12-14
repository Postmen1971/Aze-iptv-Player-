package de.aze.iptv.data

import java.io.File

/**
 * Deep Discovery Stufe 2 (Aziz 14.12.): Beschreibung, Genres und Schlagwörter von Filmen/Serien, einmal von TMDB
 * geholt und auf dem Gerät gespeichert (eine Zeile je Titel, filesDir/tmdb_meta.tsv). Im Speicher stehen dauerhaft
 * nur die Schlüssel (welche Titel schon geholt sind); die Texte liest nur der Entdecken-Index beim Aufbau.
 */
object TmdbMeta {
    class Meta(val genres: String, val keywords: String, val overview: String)

    private var file: File? = null
    private val keys = HashSet<String>()
    @Volatile private var loaded = false
    /** Titel mit gefundenen Daten (für die Anzeige) */
    @Volatile var found = 0
        private set

    fun init(dir: File) { file = File(dir, "tmdb_meta.tsv") }

    fun key(series: Boolean, name: String, year: String?): String {
        val (t, y) = Tmdb.clean(name)
        return (if (series) "s|" else "m|") + VodSearch.normalize(t) + "|" + (year?.take(4)?.takeIf { it.isNotBlank() } ?: y ?: "")
    }

    /** Prüfsumme des Schlüssels (16 Zeichen) – so steht der Titel in der gemeinsamen Datei (keine Titel im Klartext) */
    fun short(key: String): String {
        val d = java.security.MessageDigest.getInstance("SHA-256").digest(key.toByteArray(Charsets.UTF_8))
        return d.joinToString("") { "%02x".format(it) }.take(16)
    }

    /** Gemeinsame Datei aller Geräte (GitHub-Release „meta“, nachts gebaut aus Aziz' Playlist) */
    const val SHARED_URL = "https://github.com/Postmen1971/Aze-iptv-Player-/releases/download/meta/tmdb_meta.tsv.gz"

    /**
     * Gemeinsame Datei lesen und übernehmen, was zu [wanted] (Prüfsumme → eigener Schlüssel) passt.
     * Gibt die Zahl übernommener Titel zurück. Wirft bei Netzfehlern.
     */
    fun importShared(input: java.io.InputStream, wanted: Map<String, String>): Int {
        var n = 0
        java.util.zip.GZIPInputStream(input).bufferedReader(Charsets.UTF_8).useLines { lines ->
            lines.forEach { l ->
                val tab = l.indexOf('\t')
                if (tab <= 0) return@forEach
                val key = wanted[l.substring(0, tab)] ?: return@forEach
                if (known(key)) return@forEach
                val p = l.split('\t')
                put(key, if (p.size >= 5 && p[1] == "1") Meta(p[2], p[3], p[4]) else null)
                n++
            }
        }
        return n
    }

    @Synchronized fun loadKeys() {
        if (loaded) return
        loaded = true
        val f = file ?: return
        if (!f.exists()) return
        runCatching {
            f.bufferedReader().useLines { lines ->
                lines.forEach { l -> val t = l.indexOf('\t'); if (t > 0) { keys.add(l.substring(0, t)); if (l.startsWith("1", t + 1)) found++ } }
            }
        }
    }

    @Synchronized fun known(key: String) = keys.contains(key)
    @Synchronized fun count() = keys.size

    private fun clean(s: String) = s.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ').trim()

    /** Ergebnis merken (null = bei TMDB nicht gefunden, nicht nochmal fragen) */
    @Synchronized fun put(key: String, m: Meta?) {
        if (!keys.add(key)) return
        if (m != null) found++
        val f = file ?: return
        val line = if (m == null) "$key\t0\n" else "$key\t1\t${clean(m.genres)}\t${clean(m.keywords)}\t${clean(m.overview).take(600)}\n"
        runCatching { f.appendText(line) }
    }

    /** Alle gespeicherten Daten lesen (nur für den Entdecken-Index, danach wieder vergessen) */
    fun readAll(): Map<String, Meta> {
        val f = file ?: return emptyMap()
        if (!f.exists()) return emptyMap()
        val out = HashMap<String, Meta>()
        runCatching {
            f.bufferedReader().useLines { lines ->
                lines.forEach { l ->
                    val p = l.split('\t')
                    if (p.size >= 5 && p[1] == "1") out[p[0]] = Meta(p[2], p[3], p[4])
                }
            }
        }
        return out
    }
}
