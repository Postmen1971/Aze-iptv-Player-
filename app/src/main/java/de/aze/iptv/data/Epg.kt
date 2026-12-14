package de.aze.iptv.data

import android.content.Context
import android.util.Xml
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.zip.GZIPInputStream

/** Eine Sendung. Zeiten in Millisekunden. */
class Programme(val start: Long, val stop: Long, val title: String) {
    fun progress(now: Long): Float =
        if (stop <= start) 0f else ((now - start).toFloat() / (stop - start)).coerceIn(0f, 1f)
}

/** Mehr zur Sendung (Aziz 12.12.): Beschreibung usw. – liegt nur in einer Datei, gelesen erst beim Öffnen der Info. */
class ProgrammeDetail(val subTitle: String, val category: String, val year: String, val desc: String)

/**
 * Programmdaten (EPG) für die Sender. Zuordnung in dieser Reihenfolge:
 *  1. eigene Zuordnung (im Schnellmenü gewählt), 2. tvg-id (auch bei anderer Groß-/Kleinschreibung),
 *  3. tvg-name, 4. Sendername (ohne „HD“, Länderkürzel wie „DE:“ usw.).
 */
class Epg(
    private val byId: Map<String, List<Programme>>,
    private val idByName: Map<String, String>,
    /** Sender-Schlüssel → EPG-Kennung (eigene Zuordnung) */
    private val manual: Map<String, String> = emptyMap(),
) {
    val channelCount: Int get() = byId.size

    private val byLower: Map<String, String> by lazy { byId.keys.associateBy { it.lowercase(Locale.ROOT) } }

    private fun known(id: String?): String? =
        if (id.isNullOrBlank()) null else if (byId.containsKey(id)) id else byLower[id.lowercase(Locale.ROOT)]

    /**
     * Ergebnis der Zuordnung je Sender merken: die Suche über Namen braucht mehrere Textvergleiche und lief
     * sonst bei jeder Zeile der Senderliste und jeder Fokus-Bewegung neu (spürbares Ruckeln beim Scrollen).
     * "" = kein Programm gefunden. Ein neues Epg-Objekt (neu geladen / neue Zuordnung) startet mit leerem Speicher.
     */
    private val idCache = java.util.concurrent.ConcurrentHashMap<Channel, String>()

    /** Welche EPG-Kennung ein Sender bekommt (null = kein Programm gefunden). */
    fun idFor(ch: Channel): String? {
        if (byId.isEmpty()) return null
        val hit = idCache[ch]
        if (hit != null) return hit.ifEmpty { null }
        val id = findId(ch)
        idCache[ch] = id ?: ""
        return id
    }

    private fun findId(ch: Channel): String? =
        known(manual[ch.key])
            ?: known(ch.tvgId)
            ?: countryOf(ch).let { c -> ch.tvgName?.let { byName(it, c) } ?: byName(ch.name, c) }

    /**
     * Zuordnung über den Namen, aber nur im passenden Land: „TR: ATV“ bekommt das türkische ATV,
     * nicht das österreichische aus einer deutschen EPG-Liste.
     */
    private fun byName(name: String, country: String?): String? {
        val k = normName(name)
        if (k.isEmpty()) return null
        return if (country != null) idByName["$k|$country"] ?: idByName["$k|"]
        else idByName["$k|"] ?: idByName["$k|*"]
    }

    fun isManual(ch: Channel): Boolean = manual.containsKey(ch.key)

    fun withManual(m: Map<String, String>): Epg = Epg(byId, idByName, m)

    fun now(ch: Channel, at: Long = System.currentTimeMillis()): Programme? =
        idFor(ch)?.let { id -> byId[id]?.firstOrNull { it.start <= at && it.stop > at } }

    /** Alle geladenen Sendungen eines Senders (zeitlich sortiert) oder null. */
    fun programmes(ch: Channel): List<Programme>? = idFor(ch)?.let { byId[it] }

    fun next(ch: Channel, at: Long = System.currentTimeMillis()): Programme? =
        idFor(ch)?.let { id -> byId[id]?.firstOrNull { it.start > at } }

    companion object {
        val EMPTY = Epg(emptyMap(), emptyMap())

        /** Namen vergleichbar machen: "DE: Das Erste HD" ≈ "Das Erste" ≈ "das erste". */
        // einmal vorbereitet (wird beim Durchblättern der Senderliste sehr oft gebraucht)
        private val prefixRx = Regex("""^\s*(\|?\s*[a-z]{2,4}\s*[:|]\s*)+""")
        private val qualityRx = Regex("""\b(hd|fhd|uhd|4k|sd|hevc|h265|50fps|\+1)\b""")
        private val otherRx = Regex("[^a-z0-9äöüßçğışİ]")

        // Länderkürzel → einheitlicher Code
        private val countryCodes = mapOf(
            "tr" to "tr", "tur" to "tr", "turk" to "tr", "türk" to "tr", "turkey" to "tr", "turkiye" to "tr", "türkiye" to "tr", "türkei" to "tr", "turkei" to "tr",
            "de" to "de", "ger" to "de", "deu" to "de", "germany" to "de", "deutsch" to "de", "deutschland" to "de",
            "at" to "at", "aut" to "at", "österreich" to "at", "austria" to "at",
            "ch" to "ch", "sui" to "ch", "schweiz" to "ch", "swiss" to "ch",
            "uk" to "uk", "gb" to "uk", "en" to "uk", "nl" to "nl", "fr" to "fr", "it" to "it", "es" to "es", "pl" to "pl",
            "ru" to "ru", "ar" to "ar", "arab" to "ar", "ku" to "ku", "kurd" to "ku", "az" to "az", "aze" to "az",
        )
        // „TR:“, „| TR |“, „(TR)“, „[DE]“
        private val namePrefix = Regex("""^\s*[|(\[]?\s*([A-Za-zÜüÖöİ]{2,7})\s*[:|)\]]""")
        private val groupWords = Regex("""[A-Za-zÜüÖöİıçÇşŞğĞ]+""")
        private val idSuffix = Regex("""\.([a-z]{2})$""")

        /** Land eines Senders aus Vorsatz („TR:“), Gruppe („TR | Haber“, „Türkei“) oder tvg-id („showtv.tr“); null = unbekannt. */
        fun countryOf(ch: Channel): String? {
            namePrefix.find(ch.name)?.groupValues?.get(1)?.lowercase(Locale.ROOT)?.let { countryCodes[it] }?.let { return it }
            groupWords.findAll(ch.group).firstNotNullOfOrNull { countryCodes[it.value.lowercase(Locale.ROOT)] }?.let { return it }
            ch.tvgId?.lowercase(Locale.ROOT)?.let { idSuffix.find(it)?.groupValues?.get(1) }?.let { countryCodes[it] }?.let { return it }
            return null
        }

        /** Land eines EPG-Senders aus seiner Kennung („ATV.tr“) oder der Quelle („…_TR1.xml.gz“). */
        fun epgCountry(id: String, sourceCountry: String?): String? =
            idSuffix.find(id.lowercase(Locale.ROOT))?.groupValues?.get(1)?.let { countryCodes[it] ?: it } ?: sourceCountry

        private val urlCountry = Regex("""(?i)[_/-]([a-z]{2})\d*\.xml""")
        fun urlCountry(url: String): String? =
            urlCountry.find(url.substringBefore('?'))?.groupValues?.get(1)?.lowercase(Locale.ROOT)?.let { countryCodes[it] }

        /** Schlüssel für die Namenssuche */
        fun nameKey(name: String, country: String?): String = "${normName(name)}|${country.orEmpty()}"

        fun normName(s: String): String = s.lowercase(Locale.ROOT)
            .replace(prefixRx, "")
            .replace(qualityRx, "")
            .replace(otherRx, "")
    }
}

/** Ein Sender aus den EPG-Quellen (für die eigene Zuordnung). */
class EpgChannel(val id: String, val name: String)

/** Lädt XMLTV-Daten speicherschonend (Zeile für Zeile) und hält eine kompakte Kopie auf dem Gerät. */
class EpgRepository(context: Context) {

    private val lowPriority = java.util.concurrent.Executors.newSingleThreadExecutor { r ->
        Thread(r, "epg-laden").apply { priority = Thread.MIN_PRIORITY; isDaemon = true }
    }.asCoroutineDispatcher()

    // neue Datei: Namens-Zuordnung jetzt mit Land (alte Daten werden einmal neu geladen)
    private val file = File(context.filesDir, "epg3.bin")
    /** Beschreibungen getrennt von den Titeln: nicht im Speicher, nur beim Öffnen der Sendungs-Info gelesen */
    private val descFile = File(context.filesDir, "epg3_desc.bin")

    /** Beschreibung einer Sendung (EPG-Kennung + Beginn) aus der Datei; null = keine da */
    suspend fun describe(id: String, start: Long): ProgrammeDetail? = withContext(Dispatchers.IO) {
        if (!descFile.exists()) return@withContext null
        runCatching {
            DataInputStream(BufferedInputStream(descFile.inputStream(), 64 * 1024)).use { input ->
                while (true) {
                    val ch = runCatching { input.readUTF() }.getOrNull() ?: break
                    val st = input.readLong()
                    val sub = input.readUTF(); val cat = input.readUTF(); val year = input.readUTF(); val desc = input.readUTF()
                    if (st == start && ch == id) return@use ProgrammeDetail(sub, cat, year, desc)
                }
                null
            }
        }.getOrNull()
    }

    /**
     * Alle gespeicherten Beschreibungen einmal durchgehen (Deep Discovery): [want] entscheidet je EPG-Kennung + Beginn,
     * ob die Sendung gebraucht wird; nur dann wird [block] aufgerufen. Liest die Datei nur einmal von vorn bis hinten.
     */
    suspend fun forEachDetail(want: (String, Long) -> Boolean, block: (String, Long, ProgrammeDetail) -> Unit) = withContext(Dispatchers.IO) {
        if (!descFile.exists()) return@withContext
        runCatching {
            DataInputStream(BufferedInputStream(descFile.inputStream(), 64 * 1024)).use { input ->
                while (true) {
                    val ch = runCatching { input.readUTF() }.getOrNull() ?: break
                    val st = input.readLong()
                    val sub = input.readUTF(); val cat = input.readUTF(); val year = input.readUTF(); val desc = input.readUTF()
                    if (want(ch, st)) block(ch, st, ProgrammeDetail(sub, cat, year, desc))
                }
            }
        }
    }

    init {
        runCatching { File(context.filesDir, "epg.bin").delete() }
    }

    /** Gespeichertes EPG ist älter als [hours] Stunden (oder fehlt). */
    fun isStale(hours: Int): Boolean =
        !file.exists() || System.currentTimeMillis() - file.lastModified() > hours * 3_600_000L

    suspend fun load(): Epg = withContext(Dispatchers.IO) {
        if (!file.exists()) return@withContext Epg.EMPTY
        runCatching {
            DataInputStream(BufferedInputStream(file.inputStream())).use { input ->
                val nNames = input.readInt()
                val names = HashMap<String, String>(nNames * 2)
                repeat(nNames) { names[input.readUTF()] = input.readUTF() }
                val nIds = input.readInt()
                val byId = HashMap<String, List<Programme>>(nIds * 2)
                repeat(nIds) {
                    val id = input.readUTF()
                    val n = input.readInt()
                    byId[id] = List(n) { Programme(input.readLong(), input.readLong(), input.readUTF()) }
                }
                Epg(byId, names)
            }
        }.getOrDefault(Epg.EMPTY)
    }

    private val catalogFile = File(context.filesDir, "epg_channels.txt")

    /** Ergebnis der letzten Aktualisierung, z. B. „2 von 3 Quellen geladen“. */
    var lastReport: String = ""
        private set

    /** Alle Sender, die in den EPG-Quellen stehen (für „EPG zuordnen“). */
    suspend fun catalog(): List<EpgChannel> = withContext(Dispatchers.IO) {
        runCatching {
            catalogFile.readLines().mapNotNull { l ->
                val i = l.indexOf('\t')
                if (i <= 0) null else EpgChannel(l.substring(0, i), l.substring(i + 1))
            }
        }.getOrDefault(emptyList())
    }

    /**
     * Lädt alle EPG-Adressen und behält nur Sendungen der vorhandenen Sender
     * im Zeitfenster von 2 Stunden zurück bis 24 Stunden voraus.
     * [manual] = eigene Zuordnungen (Sender-Schlüssel → EPG-Kennung).
     */
    suspend fun refresh(
        urls: List<String>,
        channels: List<Channel>,
        manual: Map<String, String> = emptyMap(),
        /** Zeitverschiebung je Quelle in Stunden (falls eine Quelle falsche Zeiten liefert) */
        shifts: Map<String, Int> = emptyMap(),
    ): Result<Epg> = withContext(lowPriority) {
        // Große EPG-Dateien (über 100 MB) brauchen lange Rechenzeit. Mit niedriger Priorität bekommt der
        // Player immer zuerst die Rechenzeit – sonst kann das Bild beim Zappen stehen bleiben.
        runCatching { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_LOWEST) }
        runCatching {
            val wantedIds = (channels.mapNotNull { it.tvgId } + manual.values).map { it.lowercase(Locale.ROOT) }.toHashSet()
            // Namen aller Sender – auch mit tvg-id, denn fremde EPG-Quellen nutzen oft andere Kennungen
            val wantedNames = HashSet<String>()
            channels.forEach { c ->
                Epg.normName(c.name).takeIf { it.isNotEmpty() }?.let { wantedNames.add(it) }
                c.tvgName?.let { Epg.normName(it) }?.takeIf { it.isNotEmpty() }?.let { wantedNames.add(it) }
            }
            val from = System.currentTimeMillis() - 2 * 3_600_000L
            val to = System.currentTimeMillis() + 24 * 3_600_000L
            val byId = HashMap<String, MutableList<Programme>>()
            val idByName = HashMap<String, String>()
            val catalog = LinkedHashMap<String, String>()
            val list = urls.distinct()
            var ok = 0
            val descTmp = File(descFile.path + ".tmp")
            val descOut = runCatching { DataOutputStream(descTmp.outputStream().buffered(64 * 1024)) }.getOrNull()
            try {
                list.forEach { url ->
                    val good = runCatching {
                        val conn = Http.open(url)
                        try {
                            parse(conn.inputStream, wantedIds, wantedNames, from, to, byId, idByName, catalog, Epg.urlCountry(url), (shifts[url] ?: 0) * 3_600_000L, descOut)
                        } finally {
                            conn.disconnect()
                        }
                    }.isSuccess
                    if (good) ok++
                }
            } finally {
                runCatching { descOut?.close() }
            }
            if (ok > 0 && descOut != null) runCatching { if (!descTmp.renameTo(descFile)) { descTmp.copyTo(descFile, overwrite = true); descTmp.delete() } }
            else runCatching { descTmp.delete() }
            lastReport = "$ok von ${list.size} EPG-Quellen geladen"
            if (ok == 0) error("EPG konnte nicht geladen werden")
            byId.values.forEach { l -> l.sortBy { it.start } }
            save(byId, idByName)
            runCatching {
                catalogFile.bufferedWriter().use { w ->
                    catalog.forEach { (id, name) -> w.write(id.replace('\t', ' ').replace('\n', ' ')); w.write("\t"); w.write(name.replace('\n', ' ')); w.write("\n") }
                }
            }
            Epg(byId, idByName, manual)
        }
    }

    private fun parse(
        raw: InputStream,
        wantedIds: Set<String>,
        wantedNames: Set<String>,
        from: Long,
        to: Long,
        byId: HashMap<String, MutableList<Programme>>,
        idByName: HashMap<String, String>,
        catalog: HashMap<String, String>,
        sourceCountry: String?,
        shiftMs: Long = 0L,
        descOut: DataOutputStream? = null,
    ) {
        val buffered = BufferedInputStream(raw, 64 * 1024)
        // gzip erkennen (viele EPG-Dateien sind .xml.gz)
        buffered.mark(2)
        val b1 = buffered.read()
        val b2 = buffered.read()
        buffered.reset()
        val input: InputStream = if (b1 == 0x1f && b2 == 0x8b) GZIPInputStream(buffered, 64 * 1024) else buffered

        val fmt = SimpleDateFormat("yyyyMMddHHmmss Z", Locale.ROOT)
        val p = Xml.newPullParser()
        p.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        p.setInput(input, null)

        val nameIds = HashSet<String>(idByName.values)
        var channelId: String? = null
        var progChannel: String? = null
        var progStart = 0L
        var progStop = 0L
        var inTitle = false
        var inDisplayName = false
        var title: String? = null
        // Mehr zur Sendung (nur für behaltene Sendungen, wird direkt in die Datei geschrieben)
        var field = ""
        var sub = ""; var cat = ""; var year = ""; var desc = ""

        var ev = p.eventType
        while (ev != XmlPullParser.END_DOCUMENT) {
            when (ev) {
                XmlPullParser.START_TAG -> when (p.name) {
                    "channel" -> channelId = p.getAttributeValue(null, "id")
                    "display-name" -> inDisplayName = channelId != null
                    "programme" -> {
                        val ch = p.getAttributeValue(null, "channel")
                        val keep = ch != null && (ch in nameIds || ch.lowercase(Locale.ROOT) in wantedIds)
                        if (keep) {
                            progStart = parseTime(fmt, p.getAttributeValue(null, "start")) + shiftMs
                            progStop = parseTime(fmt, p.getAttributeValue(null, "stop")) + shiftMs
                            progChannel = if (progStop > from && progStart < to) ch else null
                        } else {
                            progChannel = null
                        }
                        title = null
                        sub = ""; cat = ""; year = ""; desc = ""; field = ""
                    }
                    "title" -> inTitle = progChannel != null && title == null
                    "desc", "sub-title", "category", "date" -> field = if (progChannel != null && descOut != null) p.name else ""
                }
                XmlPullParser.TEXT -> {
                    if (inDisplayName) {
                        val id = channelId
                        val text = p.text?.trim().orEmpty()
                        if (id != null && text.isNotEmpty() && catalog.size < 40_000 && !catalog.containsKey(id)) catalog[id] = text
                        val norm = Epg.normName(text)
                        if (id != null && norm.isNotEmpty() && norm in wantedNames) {
                            val cc = Epg.epgCountry(id, sourceCountry).orEmpty()
                            if (!idByName.containsKey("$norm|$cc")) { idByName["$norm|$cc"] = id; nameIds.add(id) }
                            if (!idByName.containsKey("$norm|*")) { idByName["$norm|*"] = id; nameIds.add(id) }
                        }
                    }
                    if (inTitle) title = p.text?.trim()
                    if (field.isNotEmpty()) {
                        val t = p.text?.trim().orEmpty()
                        if (t.isNotEmpty()) when (field) {
                            "desc" -> if (desc.isEmpty()) desc = t
                            "sub-title" -> if (sub.isEmpty()) sub = t
                            "category" -> if (cat.isEmpty()) cat = t
                            "date" -> if (year.isEmpty()) year = t.take(4)
                        }
                    }
                }
                XmlPullParser.END_TAG -> when (p.name) {
                    "channel" -> channelId = null
                    "display-name" -> inDisplayName = false
                    "title" -> inTitle = false
                    "desc", "sub-title", "category", "date" -> field = ""
                    "programme" -> {
                        val ch = progChannel
                        val t = title
                        if (ch != null && !t.isNullOrEmpty() && progStop > progStart) {
                            byId.getOrPut(ch) { ArrayList() }.add(Programme(progStart, progStop, t))
                            if (descOut != null && (desc.isNotEmpty() || sub.isNotEmpty() || cat.isNotEmpty())) runCatching {
                                descOut.writeUTF(ch); descOut.writeLong(progStart)
                                descOut.writeUTF(sub.take(200)); descOut.writeUTF(cat.take(80)); descOut.writeUTF(year); descOut.writeUTF(desc.take(1500))
                            }
                        }
                        progChannel = null
                    }
                }
            }
            ev = p.next()
        }
    }

    // „20261030190000 +0300“, „20261030190000+0300“, „20261030190000 +03:00“ oder ohne Angabe (= UTC)
    private val timeRx = Regex("""^(\d{14})\s*(?:([+-])(\d{2}):?(\d{2})?)?""")
    private val utc = java.util.TimeZone.getTimeZone("UTC")

    private fun parseTime(@Suppress("UNUSED_PARAMETER") fmt: SimpleDateFormat, s: String?): Long {
        if (s.isNullOrBlank()) return 0L
        val m = timeRx.find(s.trim()) ?: return 0L
        return runCatching {
            val base = SimpleDateFormat("yyyyMMddHHmmss", Locale.ROOT).apply { timeZone = utc }.parse(m.groupValues[1])?.time ?: return 0L
            val sign = m.groupValues[2]
            if (sign.isEmpty()) return base
            val off = (m.groupValues[3].toInt() * 60 + (m.groupValues[4].ifEmpty { "0" }).toInt()) * 60_000L
            if (sign == "+") base - off else base + off
        }.getOrDefault(0L)
    }

    private fun save(byId: Map<String, List<Programme>>, idByName: Map<String, String>) {
        val tmp = File(file.path + ".tmp")
        DataOutputStream(tmp.outputStream().buffered()).use { out ->
            out.writeInt(idByName.size)
            idByName.forEach { (k, v) -> out.writeUTF(k); out.writeUTF(v) }
            out.writeInt(byId.size)
            byId.forEach { (id, list) ->
                out.writeUTF(id)
                out.writeInt(list.size)
                list.forEach { pr ->
                    out.writeLong(pr.start)
                    out.writeLong(pr.stop)
                    out.writeUTF(pr.title.take(200))
                }
            }
        }
        if (!tmp.renameTo(file)) {
            tmp.copyTo(file, overwrite = true)
            tmp.delete()
        }
    }
}
