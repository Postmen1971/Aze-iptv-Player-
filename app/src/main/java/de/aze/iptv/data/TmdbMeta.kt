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
    /** Titel, die TMDB auf dem Gerät nicht gefunden hat – die gemeinsame Datei darf sie trotzdem füllen */
    private val missing = HashSet<String>()
    @Volatile private var loaded = false
    /** Titel mit gefundenen Daten (für die Anzeige) */
    @Volatile var found = 0
        private set

    fun init(dir: File) { file = File(dir, "tmdb_meta.tsv") }

    /**
     * Schlüssel-Varianten für die gemeinsame Datei: das Jahr beim Anbieter weicht oft um 1 ab (Kino-Start hier/dort)
     * oder fehlt → mit Jahr, Jahr ±1 und ohne Jahr suchen (alle zeigen auf denselben eigenen Schlüssel).
     */
    fun variants(key: String): List<String> {
        val cut = key.lastIndexOf('|')
        if (cut < 0) return listOf(key)
        val base = key.substring(0, cut + 1)
        val y = key.substring(cut + 1).toIntOrNull() ?: return listOf(key)
        return listOf(key, base + (y - 1), base + (y + 1), base)
    }

    fun key(series: Boolean, name: String, year: String?): String {
        val (t, y) = Tmdb.clean(name)
        return (if (series) "s|" else "m|") + VodSearch.normalize(t) + "|" + (year?.take(4)?.takeIf { it.isNotBlank() } ?: y ?: "")
    }

    /** Prüfsumme des Schlüssels (16 Zeichen) – so steht der Titel in der gemeinsamen Datei (keine Titel im Klartext) */
    fun short(key: String): String {
        val d = java.security.MessageDigest.getInstance("SHA-256").digest(key.toByteArray(Charsets.UTF_8))
        return d.joinToString("") { "%02x".format(it) }.take(16)
    }

    /** Gemeinsame Datei aller Geräte (GitHub-Release „meta“, nachts gebaut aus den TMDB-Listen) */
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
                if (!open(key)) return@forEach
                val p = l.split('\t')
                if (p.size < 5 || p[1] != "1") return@forEach
                put(key, Meta(p[2], p[3], p[4]))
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
                lines.forEach { l ->
                    val t = l.indexOf('\t')
                    if (t > 0) {
                        val k = l.substring(0, t)
                        if (l.startsWith("1", t + 1)) { if (keys.add(k) || missing.remove(k)) found++; keys.add(k) }
                        else if (keys.add(k)) missing.add(k)
                    }
                }
            }
        }
    }

    @Synchronized fun known(key: String) = keys.contains(key)
    /** noch ohne Beschreibung (nie geholt oder auf dem Gerät nicht gefunden) */
    @Synchronized fun open(key: String) = !keys.contains(key) || missing.contains(key)
    @Synchronized fun count() = keys.size

    private fun clean(s: String) = s.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ').trim()

    /** Ergebnis merken (null = bei TMDB nicht gefunden, nicht nochmal fragen) */
    @Synchronized fun put(key: String, m: Meta?) {
        if (!keys.add(key)) {
            // vorher „nicht gefunden“, jetzt doch Daten (gemeinsame Datei) → nachtragen
            if (m == null || !missing.remove(key)) return
        } else if (m == null) missing.add(key)
        if (m != null) found++
        val f = file ?: return
        val line = if (m == null) "$key\t0\n" else "$key\t1\t${clean(m.genres)}\t${clean(m.keywords)}\t${clean(m.overview).take(600)}\n"
        runCatching { f.appendText(line) }
    }

    /** Alle gespeicherten Daten lesen (nur für den Entdecken-Index, danach wieder vergessen) */
    fun readAll(want: (String) -> Boolean = { true }): Map<String, Meta> {
        val f = file ?: return emptyMap()
        if (!f.exists()) return emptyMap()
        val out = HashMap<String, Meta>()
        runCatching {
            f.bufferedReader().useLines { lines ->
                lines.forEach { l ->
                    val t = l.indexOf('\t')
                    if (t <= 0 || !want(l.substring(0, t))) return@forEach
                    val p = l.split('\t')
                    if (p.size >= 5 && p[1] == "1") out[p[0]] = Meta(p[2], p[3], p[4])
                }
            }
        }
        return out
    }
}
