package de.aze.iptv.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Dauerhafte Einstellungen: Quellen, Favoriten, Aktualisierungsintervall, letzter Sender. */
class Store(context: Context) {

    private val prefs = context.getSharedPreferences("aze", Context.MODE_PRIVATE)

    /** Frisch installiert: noch nie etwas gespeichert (vor den einmaligen Umstellungen unten gemessen) */
    val freshInstall: Boolean = prefs.all.isEmpty()

    init {
        // Aziz 06.12.: Standardwerte für NEUE Installationen – PIN-Abfrage aus (PIN bleibt 0000, selbst einschaltbar),
        // Start mit der Auswahl Live-TV · Filme · Serien. Wer die App schon hat, behält, was bisher galt: nie geänderte
        // Werte werden dort mit dem alten Standard festgeschrieben (PIN an, gleich Live-TV).
        if (!prefs.getBoolean("defaults2", false)) {
            val e = prefs.edit()
            if (!freshInstall) {
                if (!prefs.contains("pinEnabled")) e.putBoolean("pinEnabled", true)
                if (!prefs.contains("startScreen")) e.putInt("startScreen", 0)
            } else {
                // Neue Nutzer: beim ersten Live-TV einmal kurz die wichtigsten Tasten zeigen
                e.putBoolean("liveTip", true)
            }
            e.putBoolean("defaults2", true).apply()
        }
        Secure.init(context)
        // Einmalig: ältere, langsam verschlüsselte Werte auf die schnelle Verschlüsselung umstellen
        if (!prefs.getBoolean("enc2Done", false)) {
            val e = prefs.edit()
            listOf("sources", "favorites", "layout", "epgUrl", "lastChannel", "proxyPass").forEach { k ->
                val v = prefs.getString(k, null)
                if (v != null && v.startsWith("enc1:")) Secure.decrypt(v)?.let { e.putString(k, Secure.encrypt(it)) }
            }
            e.putBoolean("enc2Done", true).apply()
        }
        // Einmalig nach dem Update: Tunneling aus (verträgt sich nicht mit dem Anpassen der Bildwiederholrate)
        if (!prefs.getBoolean("tunnelReset1", false)) {
            prefs.edit().putBoolean("tunneling", false).putBoolean("tunnelReset1", true).apply()
        }
        // Einmalig: neue Standardwerte (Puffer mittel, immer Media3, Bildqualität automatisch, nie umschalten)
        if (!prefs.getBoolean("tuned4", false)) {
            prefs.edit().putString("buffer", "MEDIUM").putString("engine", "MEDIA3").putBoolean("forceHighest", false)
                .putBoolean("afr50", false).putBoolean("afr", false)
                .putBoolean("tuned1", true).putBoolean("tuned2", true).putBoolean("tuned3", true).putBoolean("afrReset1", true)
                .putBoolean("tuned4", true).apply()
        }
        // Einmalig: von Aziz festgelegte Standardwerte (Puffer groß, immer Media3, Bildqualität automatisch, 50 Hz in der App)
        if (!prefs.getBoolean("tuned3", false)) {
            prefs.edit().putString("buffer", "LARGE").putString("engine", "MEDIA3").putBoolean("forceHighest", false)
                .putBoolean("afr50", true).putBoolean("afr", false)
                .putBoolean("tuned1", true).putBoolean("tuned2", true).putBoolean("afrReset1", true).putBoolean("tuned3", true).apply()
        }
        // Farbschemata neu sortiert: Mitternacht 0, Ozean 1, Graphit 2 bleiben – alle anderen werden Ozean
        if (!prefs.getBoolean("schemes2", false)) {
            val old = prefs.getInt("scheme", 0)
            val neu = when (old) { 0 -> 0; 2 -> 1; 4 -> 2; else -> 1 }
            prefs.edit().putInt("scheme", neu).putBoolean("schemes2", true).apply()
        }
        // Einmalig: neues Standard-Design „Aze Nachtblau“ (Entwurf A)
        if (!prefs.getBoolean("designA", false)) {
            prefs.edit().putInt("scheme", de.aze.iptv.ui.AzeIndex.coerceAtLeast(0)).putBoolean("designA", true).apply()
        }
        // Einmalig: fest 50 Hz statt Umschalten je Sender (ständiges Umschalten beim Zappen ließ das Bild stehen)
        if (!prefs.getBoolean("tuned2", false)) {
            prefs.edit().putBoolean("afr", false).putBoolean("afr50", true).putInt("afrDelay", 6)
                .putBoolean("tuned1", true).putBoolean("afrReset1", true).putBoolean("tuned2", true).apply()
        }
        // Einmalig: die bei Aziz auf der SHIELD bewährten Werte übernehmen
        // (Bildwiederholrate an Sender anpassen, 6 s Wartezeit, immer beste Stufe, keine Fehlersuche-Anzeige)
        if (!prefs.getBoolean("tuned1", false)) {
            prefs.edit()
                .putBoolean("afr", true).putBoolean("afr50", false).putInt("afrDelay", 6)
                .putBoolean("forceHighest", true).putBoolean("showDiag", false).putBoolean("tunneling", false)
                .putBoolean("afrReset1", true).putBoolean("tuned1", true)
                .apply()
        }
        // Einmalig nach dem Update: Bildwiederholrate anpassen aus (lässt auf manchen Geräten das Bild einfrieren)
        if (!prefs.getBoolean("afrReset1", false)) {
            prefs.edit().putBoolean("afr", false).putBoolean("afrReset1", true).apply()
        }
    }

    fun sources(): List<PlaylistSource> {
        // Gespeichert verschlüsselt (Links enthalten oft Benutzer und Passwort).
        val raw = Secure.decrypt(prefs.getString("sources", "[]")) ?: "[]"
        val arr = runCatching { JSONArray(raw) }.getOrDefault(JSONArray())
        return (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            PlaylistSource(
                id = o.getString("id"),
                name = o.optString("name"),
                type = runCatching { SourceType.valueOf(o.optString("type")) }.getOrDefault(SourceType.M3U),
                url = o.optString("url"),
                user = o.optString("user"),
                pass = o.optString("pass"),
                enabled = o.optBoolean("enabled", true),
            )
        }
    }

    fun saveSources(list: List<PlaylistSource>) {
        val arr = JSONArray()
        list.forEach {
            arr.put(
                JSONObject()
                    .put("id", it.id).put("name", it.name).put("type", it.type.name)
                    .put("url", it.url).put("user", it.user).put("pass", it.pass).put("enabled", it.enabled)
            )
        }
        prefs.edit().putString("sources", Secure.encrypt(arr.toString())).apply()
    }

    fun favorites(): List<String> {
        // Sender-Links enthalten oft Benutzer und Passwort, deshalb verschlüsselt.
        val raw = Secure.decrypt(prefs.getString("favorites", "[]")) ?: "[]"
        val arr = runCatching { JSONArray(raw) }.getOrDefault(JSONArray())
        return (0 until arr.length()).map { arr.getString(it) }
    }

    fun saveFavorites(keys: List<String>) {
        prefs.edit().putString("favorites", Secure.encrypt(JSONArray(keys).toString())).apply()
    }

    /** 0 = nur manuell, sonst Stunden (24, 48, 72, 336 = zwei Wochen). */
    var refreshHours: Int
        get() = prefs.getInt("refreshHours", 24)
        set(v) = prefs.edit().putInt("refreshHours", v).apply()

    var lastRefresh: Long
        get() = prefs.getLong("lastRefresh", 0L)
        set(v) = prefs.edit().putLong("lastRefresh", v).apply()

    var bufferLevel: String?
        get() = prefs.getString("buffer", null)
        set(v) = prefs.edit().putString("buffer", v).apply()

    /** Eigene Anordnung/Ausblendungen. Verschlüsselt, weil Sender-Links Zugangsdaten enthalten können. */
    var layout: ListLayout
        get() = ListLayout.fromJson(Secure.decrypt(prefs.getString("layout", null)))
        set(v) = prefs.edit().putString("layout", Secure.encrypt(v.toJson())).apply()

    var youtube: List<YtEntry>
        get() {
            val arr = runCatching { JSONArray(prefs.getString("youtube", "[]")) }.getOrDefault(JSONArray())
            return (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                YtEntry(o.getString("id"), o.optString("name"), o.optBoolean("channel"), o.getString("ref"))
            }
        }
        set(v) {
            val arr = JSONArray()
            v.forEach { arr.put(JSONObject().put("id", it.id).put("name", it.name).put("channel", it.isChannel).put("ref", it.ref)) }
            prefs.edit().putString("youtube", arr.toString()).apply()
        }

    /** Eigene EPG-Adresse (optional). Verschlüsselt, weil sie Zugangsdaten enthalten kann. */
    var epgUrl: String
        get() = Secure.decrypt(prefs.getString("epgUrl", "")) ?: ""
        set(v) = prefs.edit().putString("epgUrl", if (v.isBlank()) "" else Secure.encrypt(v.trim())).apply()

    /** Weiterschauen-Reihe und Merkliste bei Filmen & Serien (siehe VodLibrary) */
    var vodContinue: String
        get() = prefs.getString("vodContinue", "[]") ?: "[]"
        set(v) = prefs.edit().putString("vodContinue", v).apply()
    var vodWatch: String
        get() = prefs.getString("vodWatch", "[]") ?: "[]"
        set(v) = prefs.edit().putString("vodWatch", v).apply()

    /** Filme & Serien: zuletzt gewählte Ton- und Untertitel-Sprache („aus“ = Untertitel aus) */
    var vodAudioLang: String?
        get() = prefs.getString("vodAudioLang", null)
        set(v) = prefs.edit().putString("vodAudioLang", v).apply()
    /** Untertitel ins Deutsche übersetzen (Filme & Serien), Standard an – wirkt nur bei fremdsprachigen Untertiteln */
    var subTranslate: Boolean
        get() = prefs.getBoolean("subTranslate", true)
        set(v) = prefs.edit().putBoolean("subTranslate", v).apply()

    var vodSubLang: String?
        get() = prefs.getString("vodSubLang", null)
        set(v) = prefs.edit().putString("vodSubLang", v).apply()

    /** Handy/Tablet: beim Verlassen der App im kleinen Fenster weiterlaufen (Bild-im-Bild) */
    var pip: Boolean
        get() = prefs.getBoolean("pip", true)
        set(v) = prefs.edit().putBoolean("pip", v).apply()

    /** Weiterschauen: gemerkte Stelle je Film/Folge (Millisekunden). */
    fun resumePositions(): MutableMap<String, Long> {
        val o = runCatching { JSONObject(prefs.getString("resume", "{}")) }.getOrDefault(JSONObject())
        val m = LinkedHashMap<String, Long>() // Reihenfolge = alt → neu (für „höchstens 300 behalten“)
        o.keys().forEach { k -> m[k] = o.optLong(k) }
        return m
    }

    fun saveResumePositions(m: Map<String, Long>) {
        val o = JSONObject()
        // höchstens 300 Einträge behalten
        m.entries.toList().takeLast(300).forEach { (k, v) -> o.put(k, v) }
        prefs.edit().putString("resume", o.toString()).apply()
    }

    /** Zu Ende geschaute Folgen (Schlüssel „e:<playlist>:<folge>“) – für „gesehen“ in der Folgenliste, alt → neu */
    fun seenEpisodes(): LinkedHashSet<String> {
        val arr = runCatching { JSONArray(prefs.getString("seenEp", "[]")) }.getOrDefault(JSONArray())
        return LinkedHashSet<String>().apply { for (i in 0 until arr.length()) add(arr.optString(i)) }
    }

    fun saveSeenEpisodes(s: Collection<String>) {
        // höchstens 2000 behalten (die neuesten)
        prefs.edit().putString("seenEp", JSONArray(s.toList().takeLast(2000)).toString()).apply()
    }

    /** Beim Abspielen gemessene Bildgröße je Film/Folge (Schlüssel wie Weiterschauen „m:…“/„e:…“ → „1920x1080“), alt → neu */
    fun vodResolutions(): LinkedHashMap<String, String> {
        val o = runCatching { JSONObject(prefs.getString("vodRes", "{}") ?: "{}") }.getOrDefault(JSONObject())
        return LinkedHashMap<String, String>().apply { o.keys().forEach { k -> o.optString(k).takeIf { it.isNotBlank() }?.let { put(k, it) } } }
    }

    fun saveVodResolutions(m: Map<String, String>) {
        val o = JSONObject()
        // höchstens 1000 behalten (die neuesten)
        m.entries.toList().takeLast(1000).forEach { (k, v) -> o.put(k, v) }
        prefs.edit().putString("vodRes", o.toString()).apply()
    }

    var playerEngine: String?
        get() = prefs.getString("engine", null)
        set(v) = prefs.edit().putString("engine", v).apply()

    var forceHighest: Boolean
        get() = prefs.getBoolean("forceHighest", false)
        set(v) = prefs.edit().putBoolean("forceHighest", v).apply()

    var tunneling: Boolean
        get() = prefs.getBoolean("tunneling", false)
        set(v) = prefs.edit().putBoolean("tunneling", v).apply()

    /** Bildwiederholrate des Bildschirms an den Sender anpassen (25/50 Hz). */
    var afr: Boolean
        get() = prefs.getBoolean("afr", false)
        set(v) = prefs.edit().putBoolean("afr", v).apply()

    /** Bildschirm fest auf 50 Hz (einmal beim Start umschalten statt bei jedem Sender). */
    var afr50: Boolean
        get() = prefs.getBoolean("afr50", false)
        set(v) = prefs.edit().putBoolean("afr50", v).apply()

    /** Wartezeit nach dem Umschalten der Frequenz (Sekunden), wie bei TiviMate einstellbar. */
    var afrDelay: Int
        get() = prefs.getInt("afrDelay", 6)
        set(v) = prefs.edit().putInt("afrDelay", v).apply()

    /** Kleine Anzeige zur Fehlersuche im Bild (Frequenz, Bilder, Position). */
    /** Cover über den schnellen Bilderdienst images.weserv.nl (verkleinert, schnelle Server); sonst direkt vom Anbieter */
    var coverProxy: Boolean
        get() = prefs.getBoolean("coverProxy2", false)
        set(v) = prefs.edit().putBoolean("coverProxy2", v).apply()
    var coverTmdbFirst: Boolean
        get() = prefs.getBoolean("coverTmdbFirst", false)
        set(v) = prefs.edit().putBoolean("coverTmdbFirst", v).apply()

    /** Bevorzugte Sprache bei Filmen & Serien: 0 = Deutsch, dann Türkisch · 1 = Türkisch, dann Deutsch · 2 = keine */
    var vodLang: Int
        get() = prefs.getInt("vodLang", 0)
        set(v) = prefs.edit().putInt("vodLang", v).apply()

    /** Filme & Serien bevorzugt: Cover großzügig vorladen und länger auf dem Gerät behalten (mehr Speicher) */
    var vodFast: Boolean
        get() = prefs.getBoolean("vodFast", false)
        set(v) = prefs.edit().putBoolean("vodFast", v).apply()

    /** Multi-View (Beta) im Schnellmenü anbieten */
    var multiViewOn: Boolean
        get() = prefs.getBoolean("multiViewOn", true)
        set(v) = prefs.edit().putBoolean("multiViewOn", v).apply()
    /** „Fußball heute“, SkorText und Liveticker zeigen (Aziz 14.12.: ausblendbar, ab Werk an) */
    var footballShown: Boolean
        get() = prefs.getBoolean("footballShown", true)
        set(v) = prefs.edit().putBoolean("footballShown", v).apply()
    /** SkorText (Fußball-Videotext) zeigen – eigener Schalter seit 16.12. */
    var skorShown: Boolean
        get() = prefs.getBoolean("skorShown", true)
        set(v) = prefs.edit().putBoolean("skorShown", v).apply()

    /** Schnelles Umschalten (einzelner Wechsel startet nach 60 ms statt 220 ms) – abschaltbar zum Vergleichen */
    var zapFast: Boolean
        get() = prefs.getBoolean("zapFast", true)
        set(v) = prefs.edit().putBoolean("zapFast", v).apply()

    /** Beim Umschalten das letzte Bild des alten Senders stehen lassen, bis das neue da ist (statt Schwarz). */
    var holdFrame: Boolean
        get() = prefs.getBoolean("holdFrame", true)
        set(v) = prefs.edit().putBoolean("holdFrame", v).apply()

    /** Wächter greift bei stehendem Bild schon nach 4 s statt 6 s ein – zum Ausprobieren, Standard aus */
    var freezeFast: Boolean
        get() = prefs.getBoolean("freezeFast", false)
        set(v) = prefs.edit().putBoolean("freezeFast", v).apply()

    var showDiag: Boolean
        get() = prefs.getBoolean("showDiag", false)
        set(v) = prefs.edit().putBoolean("showDiag", v).apply()

    /** YouTube-Sender in der offiziellen YouTube-App öffnen statt im eingebauten Player. */
    var youtubeExternal: Boolean
        get() = prefs.getBoolean("ytExternal", false)
        set(v) = prefs.edit().putBoolean("ytExternal", v).apply()

    /** Trailer in der YouTube-App statt im Player der App (Standard: im Player – läuft seit 1.0.342 mit Bild) */
    var trailerExternal: Boolean
        get() = prefs.getBoolean("trailerExternal2", false)
        set(v) = prefs.edit().putBoolean("trailerExternal2", v).apply()

    /** Beim ersten Live-TV nach der Installation die wichtigsten Tasten zeigen (einmal) */
    var liveTip: Boolean
        get() = prefs.getBoolean("liveTip", false)
        set(v) = prefs.edit().putBoolean("liveTip", v).apply()

    /** PIN-Abfrage vor den Einstellungen (an/aus). Neu installiert: aus (Aziz 06.12.), bestehende Installationen s. init. */
    var pinEnabled: Boolean
        get() = prefs.getBoolean("pinEnabled", false)
        set(v) = prefs.edit().putBoolean("pinEnabled", v).apply()

    /** Ausgeblendete Film-/Serien-Kategorien: Einträge "playlistId|m|kategorieId" bzw. "|s|" für Serien. */
    var vodHidden: Set<String>
        get() = runCatching {
            val a = JSONArray(prefs.getString("vodHidden", "[]"))
            (0 until a.length()).map { a.getString(it) }.toSet()
        }.getOrDefault(emptySet())
        set(v) = prefs.edit().putString("vodHidden", JSONArray(v.toList()).toString()).apply()

    /** Namen ausgeblendeter Kategorien (Schlüssel wie [vodHidden]) – nur für die Einblenden-Liste in den Einstellungen */
    var vodHiddenNames: Map<String, String>
        get() = runCatching {
            val o = org.json.JSONObject(prefs.getString("vodHiddenNames", "{}") ?: "{}")
            o.keys().asSequence().associateWith { o.getString(it) }
        }.getOrDefault(emptyMap())
        set(v) = prefs.edit().putString("vodHiddenNames", org.json.JSONObject(v as Map<*, *>).toString()).apply()

    /** Filme & Serien: zugeklappte Playlists in der Kategorienliste (Einträge "playlistId|m" bzw. "|s") */
    var vodCollapsed: Set<String>
        get() = runCatching {
            val a = JSONArray(prefs.getString("vodCollapsed", "[]"))
            (0 until a.length()).map { a.getString(it) }.toSet()
        }.getOrDefault(emptySet())
        set(v) = prefs.edit().putString("vodCollapsed", JSONArray(v.toList()).toString()).apply()

    /** Optional: Schlüssel für omdbapi.com, um IMDb-Bewertungen anzuzeigen. */
    var omdbKey: String
        get() = Secure.decrypt(prefs.getString("omdbKey", "")) ?: ""
        set(v) = prefs.edit().putString("omdbKey", if (v.isBlank()) "" else Secure.encrypt(v.trim())).apply()

    /** Erwachsenen-Inhalte ausblenden (Standard: an). */
    var adultFilter: Boolean
        get() = prefs.getBoolean("adultFilter", true)
        set(v) = prefs.edit().putBoolean("adultFilter", v).apply()

    // ---- „Zuletzt gesehen“ ----
    // Standard AN seit 02.12. (Aziz: am Handy/Tablet fehlte der Verlauf – dort war er nie eingeschaltet worden).
    // Wer ihn selbst ausgeschaltet hat, behält „aus“ (gespeicherter Wert). Test-Build: aus, außer ein Test schaltet ihn
    // ein (sonst verschiebt die zusätzliche Gruppe die Tastenwege aller Emulator-Tests).
    var recentEnabled: Boolean
        get() = prefs.getBoolean("recentEnabled", !de.aze.iptv.BuildConfig.TEST_HOOKS)
        set(v) = prefs.edit().putBoolean("recentEnabled", v).apply()

    /**
     * Startbildschirm (Aziz 02.12.): 0 = gleich Live-TV, 1 = erst die Auswahl Live-TV / Filme / Serien
     * (dabei läuft noch kein Sender). Neu installiert: die Auswahl (Aziz 06.12.), bestehende Installationen s. init.
     */
    var startScreen: Int
        get() = prefs.getInt("startScreen", 1)
        set(v) = prefs.edit().putInt("startScreen", v).apply()

    /** Verlauf einmal aus „Weiterschauen“ vorbelegt */
    var vodHistorySeeded: Boolean
        get() = prefs.getBoolean("vodHistorySeeded", false)
        set(v) = prefs.edit().putBoolean("vodHistorySeeded", v).apply()

    /** Verlauf bei Filmen & Serien (VodRef-Liste als JSON) – verschlüsselt, wer will schon, dass jeder ihn mitliest */
    var vodHistory: String
        get() = prefs.getString("vodHistory", null)?.let { Secure.decrypt(it) } ?: "[]"
        set(v) {
            if (v == "[]") prefs.edit().remove("vodHistory").apply()
            else prefs.edit().putString("vodHistory", Secure.encrypt(v)).apply()
        }

    /** so viele Sekunden muss man auf einem Sender bleiben */
    var recentSeconds: Int
        get() = prefs.getInt("recentSeconds", 10)
        set(v) = prefs.edit().putInt("recentSeconds", v).apply()

    /** Schnellmenü (Aziz 30.11.): 0 = Leiste unten mit Kacheln (Standard), 1 = Seitenleiste rechts */
    var quickStyle: Int
        get() = prefs.getInt("quickStyle", 0)
        set(v) = prefs.edit().putInt("quickStyle", v).apply()

    /** Sprache der App (Aziz 16.12.): "de", "en", "tr" oder "" = wie das Gerät */
    var appLang: String
        get() = prefs.getString("appLang", "") ?: ""
        set(v) = prefs.edit().putString("appLang", v).apply()
    val hasAppLang: Boolean get() = prefs.contains("appLang")

    /** eigene Reihenfolge im Schnellmenü (Aziz 16.12.): je Zeile „Titel|L/M/N“, leer = wie vorgegeben */
    var quickLayout: String
        get() = prefs.getString("quickLayout", "") ?: ""
        set(v) = prefs.edit().putString("quickLayout", v).apply()

    /** Erwachsenen-Sender dürfen in die Liste (Standard: nein) */
    var recentAdult: Boolean
        get() = prefs.getBoolean("recentAdult", false)
        set(v) = prefs.edit().putBoolean("recentAdult", v).apply()

    /** Sender-Schlüssel (= Links, enthalten oft Zugangsdaten) – deshalb verschlüsselt wie die Favoriten */
    fun recentChannels(): List<String> {
        val raw = Secure.decrypt(prefs.getString("recentChannels", null) ?: return emptyList()) ?: return emptyList()
        val arr = runCatching { JSONArray(raw) }.getOrDefault(JSONArray())
        return (0 until arr.length()).map { arr.getString(it) }
    }

    /** Mit PIN gesperrte Sender (Schlüssel) bzw. Gruppen („Playlist|Gruppe“) – verschlüsselt wie die Favoriten */
    fun lockedSet(name: String): Set<String> {
        val raw = Secure.decrypt(prefs.getString(name, null) ?: return emptySet()) ?: return emptySet()
        val arr = runCatching { JSONArray(raw) }.getOrDefault(JSONArray())
        return (0 until arr.length()).map { arr.getString(it) }.toSet()
    }

    fun saveLockedSet(name: String, keys: Set<String>) {
        if (keys.isEmpty()) prefs.edit().remove(name).apply()
        else prefs.edit().putString(name, Secure.encrypt(JSONArray(keys.toList()).toString())).apply()
    }

    fun saveRecentChannels(keys: List<String>) {
        if (keys.isEmpty()) prefs.edit().remove("recentChannels").apply()
        else prefs.edit().putString("recentChannels", Secure.encrypt(JSONArray(keys).toString())).apply()
    }

    /** Eigene EPG-Zuordnung: Sender-Schlüssel → EPG-Kennung (verschlüsselt, Schlüssel enthalten Login-Daten) */
    fun epgMap(): Map<String, String> = jsonMap(Secure.decrypt(prefs.getString("epgMap", "")) ?: "") { o, k -> o.getString(k) }

    fun saveEpgMap(m: Map<String, String>) {
        prefs.edit().putString("epgMap", Secure.encrypt(JSONObject(m as Map<*, *>).toString())).apply()
    }

    /** Programmzeitschrift laden (aus = kein EPG, spart Rechenzeit) */
    var epgEnabled: Boolean
        get() = prefs.getBoolean("epgEnabled", true)
        set(v) = prefs.edit().putBoolean("epgEnabled", v).apply()

    /** Zeitverschiebung je EPG-Quelle (Adresse → Stunden) */
    fun epgShifts(): Map<String, Int> = jsonMap(Secure.decrypt(prefs.getString("epgShifts", "")) ?: "") { o, k -> o.getInt(k) }

    fun saveEpgShifts(m: Map<String, Int>) {
        prefs.edit().putString("epgShifts", Secure.encrypt(JSONObject(m as Map<*, *>).toString())).apply()
    }

    /** Ton-Versatz für alle Sender in Millisekunden (positiv = Ton später) */
    var audioDelay: Int
        get() = prefs.getInt("audioDelay", 0)
        set(v) = prefs.edit().putInt("audioDelay", v).apply()

    /** Zusätzlicher Ton-Versatz je Sender (Sender-Schlüssel → ms) */
    /** Lautstärke je Sender (Sender-Schlüssel → Stufe −2…+3, je 3 dB), verschlüsselt wie die Bildformate */
    fun channelVolumes(): Map<String, Int> = jsonMap(Secure.decrypt(prefs.getString("chVolume", "")) ?: "") { o, k -> o.getInt(k) }
    fun saveChannelVolumes(m: Map<String, Int>) {
        prefs.edit().putString("chVolume", Secure.encrypt(JSONObject(m as Map<*, *>).toString())).apply()
    }

    /** Bildformat je Sender (Sender-Schlüssel → AspectMode-Name), verschlüsselt wie die Sender-Versätze */
    fun channelAspects(): Map<String, String> = jsonMap(Secure.decrypt(prefs.getString("chAspects", "")) ?: "") { o, k -> o.getString(k) }
    fun saveChannelAspects(m: Map<String, String>) {
        prefs.edit().putString("chAspects", Secure.encrypt(JSONObject(m as Map<*, *>).toString())).apply()
    }

    /** Zugang je Playlist laut Anbieter (Ablaufdatum, Verbindungen) – siehe AccountInfo */
    fun accountInfo(): Map<String, AccountInfo> = runCatching {
        val o = JSONObject(prefs.getString("accountInfo", "{}") ?: "{}")
        o.keys().asSequence().associateWith { AccountInfo.fromJson(o.getJSONObject(it)) }
    }.getOrDefault(emptyMap())

    fun saveAccountInfo(m: Map<String, AccountInfo>) {
        prefs.edit().putString("accountInfo", JSONObject().apply { m.forEach { (k, v) -> put(k, v.toJson()) } }.toString()).apply()
    }

    /** Tag (yyyyMMdd) der letzten Warnung „Zugang läuft bald ab“ – höchstens einmal am Tag */
    var accountWarnDay: String
        get() = prefs.getString("accountWarnDay", "") ?: ""
        set(v) = prefs.edit().putString("accountWarnDay", v).apply()

    /** In der Gruppenübersicht zugeklappte Playlists (Playlist-IDs, „*“ = Alle Playlists) */
    fun collapsedPlaylists(): Set<String> = prefs.getStringSet("collapsedPl", null)?.toSet() ?: emptySet()
    fun saveCollapsedPlaylists(s: Set<String>) {
        prefs.edit().putStringSet("collapsedPl", HashSet(s)).apply()
    }

    /** Im Schnellmenü von Hand gewählter Player je Sender (Aziz 10.12.: bleibt dauerhaft) – Sender-Schlüssel → „vlc“/„media3“ */
    fun channelEngines(): Map<String, String> = jsonMap(Secure.decrypt(prefs.getString("chEngine", "")) ?: "") { o, k -> o.getString(k) }
    fun saveChannelEngines(m: Map<String, String>) {
        prefs.edit().putString("chEngine", Secure.encrypt(JSONObject(m as Map<*, *>).toString())).apply()
    }

    /** Sender, bei denen Dolby-Ton immer in der App umgewandelt wird (Schnellmenü „Dolby-Ton umwandeln“). */
    fun dolbyChannels(): Set<String> = jsonMap(Secure.decrypt(prefs.getString("chDolby", "")) ?: "") { o, k -> o.getInt(k) }.keys
    fun saveDolbyChannels(s: Set<String>) {
        prefs.edit().putString("chDolby", Secure.encrypt(JSONObject(s.associateWith { 1 } as Map<*, *>).toString())).apply()
    }

    fun audioDelays(): Map<String, Int> = jsonMap(Secure.decrypt(prefs.getString("audioDelays", "")) ?: "") { o, k -> o.getInt(k) }

    fun saveAudioDelays(m: Map<String, Int>) {
        prefs.edit().putString("audioDelays", Secure.encrypt(JSONObject(m as Map<*, *>).toString())).apply()
    }

    /** Selbst bestätigte Zuordnung: Sender laut liveonsat (klein geschrieben) → eigener Sender (Schlüssel) */
    fun losLearned(): Map<String, String> = jsonMap(Secure.decrypt(prefs.getString("losLearned", "")) ?: "") { o, k -> o.getString(k) }

    fun saveLosLearned(m: Map<String, String>) {
        prefs.edit().putString("losLearned", Secure.encrypt(JSONObject(m as Map<*, *>).toString())).apply()
    }

    /** Dazu der Sendername (zum Teilen – auf anderen Geräten hat der Sender einen anderen Schlüssel) */
    fun losLearnedNames(): Map<String, String> = jsonMap(Secure.decrypt(prefs.getString("losLearnedNames", "")) ?: "") { o, k -> o.getString(k) }

    fun saveLosLearnedNames(m: Map<String, String>) {
        prefs.edit().putString("losLearnedNames", Secure.encrypt(JSONObject(m as Map<*, *>).toString())).apply()
    }

    /** Zwischengespeicherte Gemeinschaftsliste (öffentlich, darum unverschlüsselt) und Zeitpunkt des Abrufs */
    var communityJson: String
        get() = prefs.getString("communityJson", "") ?: ""
        set(v) = prefs.edit().putString("communityJson", v).apply()
    var communityAt: Long
        get() = prefs.getLong("communityAt", 0L)
        set(v) = prefs.edit().putLong("communityAt", v).apply()

    private fun <T> jsonMap(json: String, get: (JSONObject, String) -> T): Map<String, T> =
        if (json.isBlank()) emptyMap() else runCatching {
            val o = JSONObject(json)
            o.keys().asSequence().associateWith { get(o, it) }
        }.getOrDefault(emptyMap())

    /** Belegung der Fernbedienungstasten (JSON) */
    var keyMap: String
        get() = prefs.getString("keyMap", "{}") ?: "{}"
        set(v) = prefs.edit().putString("keyMap", v).apply()

    /** Hoch/Runter nur innerhalb der aktuellen Gruppe */
    var zapInGroup: Boolean
        get() = prefs.getBoolean("zapInGroup", false)
        set(v) = prefs.edit().putBoolean("zapInGroup", v).apply()

    /** Sendername beim Umschalten: 0 = nur bei schwarzem Bild, 1 = 3 Sekunden mit Sendung, 2 = aus */
    /** Aurora-Design wurde einmal automatisch eingestellt (danach entscheidet Aziz selbst) */
    var auroraApplied: Boolean
        get() = prefs.getBoolean("auroraApplied", false)
        set(v) = prefs.edit().putBoolean("auroraApplied", v).apply()

    var infoSeconds: Int
        get() = prefs.getInt("infoSeconds", 4)
        set(v) = prefs.edit().putInt("infoSeconds", v).apply()
    /** Durchsichtigkeit der Infoleiste in Prozent (0 = deckend … 80), Standard 15 = wie bisher */
    var infoTransparency: Int
        get() = prefs.getInt("infoTransparency", 15)
        set(v) = prefs.edit().putInt("infoTransparency", v).apply()

    /** Liveticker: 0 aus, 1 nur Tore, 2 an (Aziz 12.12.) */
    /** Ligen für den Liveticker (Zeilen); null = ab Werk die großen Ligen */
    var tickerLeagues: Set<String>?
        get() = prefs.getString("tickerLeagues", null)?.split('\n')?.filter { it.isNotBlank() }?.toSet()
        set(v) = prefs.edit().apply { if (v == null) remove("tickerLeagues") else putString("tickerLeagues", v.joinToString("\n")) }.apply()

    /** Liveticker: Verzögerung je Liga in Sekunden (Aziz 24.12.); Zeilen „Liga<Tab>Sekunden“, nur wo eine eingestellt ist */
    var tickerDelays: Map<String, Int>
        get() = prefs.getString("tickerDelays", null).orEmpty().split('\n').mapNotNull { l ->
            val p = l.split('\t'); p.getOrNull(1)?.toIntOrNull()?.takeIf { it > 0 }?.let { p[0] to it }
        }.toMap()
        set(v) = prefs.edit().putString("tickerDelays", v.filterValues { it > 0 }.entries.joinToString("\n") { "${it.key}\t${it.value}" }).apply()

    /** Liveticker: auch Halbzeit- und Endstände einblenden (Aziz 22.12.) */
    var tickerBreaks: Boolean
        get() = prefs.getBoolean("tickerBreaks", true)
        set(v) = prefs.edit().putBoolean("tickerBreaks", v).apply()

    var tickerMode: Int
        // ab Werk an (Aziz 14.12.); im Test-Build aus, damit keine Tor-Einblendungen die Tests stören
        get() = prefs.getInt("tickerMode", if (de.aze.iptv.BuildConfig.TEST_HOOKS) 0 else 1)
        set(v) = prefs.edit().putInt("tickerMode", v).apply()
    /** Sortierung der Film-/Serien-Kacheln (Aziz 13.12.): 0 Anbieter, 1 Neueste, 2 Bewertung */
    var vodSort: Int
        get() = prefs.getInt("vodSort", 0)
        set(v) = prefs.edit().putInt("vodSort", v).apply()
    /** Deep Discovery (Aziz 14.12.): zuletzt gesuchte Themen – nur auf dem Gerät, jederzeit löschbar */
    var discoverRecent: List<String>
        get() = prefs.getString("discoverRecent", "").orEmpty().split('\n').filter { it.isNotBlank() }
        set(v) = prefs.edit().putString("discoverRecent", v.joinToString("\n")).apply()
    /** Tag, an dem die gemeinsame Beschreibungs-Datei zuletzt geladen wurde (yyyyMMdd) */
    var metaSharedDay: String
        get() = prefs.getString("metaSharedDay", "").orEmpty()
        set(v) = prefs.edit().putString("metaSharedDay", v).apply()
    /** Deep Discovery: Erwachsenen-Inhalte einbeziehen (aus = Standard) */
    var discoverAdult: Boolean
        get() = prefs.getBoolean("discoverAdult", false)
        set(v) = prefs.edit().putBoolean("discoverAdult", v).apply()
    var nameDisplay: Int
        // Standard: Infoleiste unten (3). Einmalig auch für bestehende Installationen gesetzt – änderbar in Einstellungen → Bedienung
        get() {
            if (!prefs.getBoolean("nameDisplayBar", false)) prefs.edit().putInt("nameDisplay", 3).putBoolean("nameDisplayBar", true).apply()
            return prefs.getInt("nameDisplay", 3)
        }
        set(v) = prefs.edit().putInt("nameDisplay", v).apply()

    /** Erweiterte Einstellungen anzeigen */
    var expertMode: Boolean
        get() = prefs.getBoolean("expertMode", false)
        set(v) = prefs.edit().putBoolean("expertMode", v).apply()

    var autostart: Boolean
        get() = prefs.getBoolean("autostart", false)
        set(v) = prefs.edit().putBoolean("autostart", v).apply()

    /** Schriftfarbe (Index in TextColors, 0 = Standard) */
    var textColor: Int
        get() = prefs.getInt("textColor", 0)
        set(v) = prefs.edit().putInt("textColor", v).apply()

    var scheme: Int
        get() = prefs.getInt("scheme", 0)
        set(v) = prefs.edit().putInt("scheme", v).apply()

    /** Stil der Oberfläche (Index in AppStyle: 0 Aze, 1 Kino, 2 Glas, 3 Klar) */
    var appStyle: Int
        get() = prefs.getInt("appStyle", 0)
        set(v) = prefs.edit().putInt("appStyle", v).apply()

    /** Geräteart: 0 = automatisch erkennen, 1 = Fernseher, 2 = Tablet, 3 = Handy */
    var deviceMode: Int
        get() = prefs.getInt("deviceMode", 0)
        set(v) = prefs.edit().putInt("deviceMode", v).apply()

    /** "MODERN" oder "ENIGMA" */
    var listStyle: String?
        get() = prefs.getString("listStyle", null)
        set(v) = prefs.edit().putString("listStyle", v).apply()

    var aspectMode: String?
        get() = prefs.getString("aspect", null)
        set(v) = prefs.edit().putString("aspect", v).apply()

    /** Bevorzugte Tonspur-Sprache, z. B. "tr" oder "de". */
    var audioLanguage: String?
        get() = prefs.getString("audioLang", null)
        set(v) = prefs.edit().putString("audioLang", v).apply()

    var subtitlesOn: Boolean
        get() = prefs.getBoolean("subtitles", false)
        set(v) = prefs.edit().putBoolean("subtitles", v).apply()

    var proxy: ProxySettings
        get() = ProxySettings(
            type = runCatching { ProxyType.valueOf(prefs.getString("proxyType", "OFF")!!) }.getOrDefault(ProxyType.OFF),
            host = prefs.getString("proxyHost", "")!!,
            port = prefs.getInt("proxyPort", 0),
            user = prefs.getString("proxyUser", "")!!,
            pass = Secure.decrypt(prefs.getString("proxyPass", "")) ?: "",
        )
        set(v) = prefs.edit()
            .putString("proxyType", v.type.name).putString("proxyHost", v.host).putInt("proxyPort", v.port)
            .putString("proxyUser", v.user).putString("proxyPass", if (v.pass.isEmpty()) "" else Secure.encrypt(v.pass))
            .apply()

    /** PIN für die Einstellungen. Standard: 0000. Gespeichert wird nur eine Prüfsumme. */
    fun checkPin(pin: String): Boolean {
        val salt = prefs.getString("pinSalt", null) ?: return pin == DEFAULT_PIN
        return Secure.hashPin(pin, salt) == prefs.getString("pinHash", null)
    }

    fun setPin(pin: String) {
        val salt = Secure.newSalt()
        prefs.edit().putString("pinSalt", salt).putString("pinHash", Secure.hashPin(pin, salt)).apply()
    }

    val pinIsDefault: Boolean get() = prefs.getString("pinSalt", null) == null || checkPin(DEFAULT_PIN)

    companion object {
        const val DEFAULT_PIN = "0000"
    }

    // Eigene kleine Datei: wird bei JEDEM Umschalten geschrieben. In der großen Einstellungs-Datei (mit Senderlisten-
    // Anordnung) hieß das jedes Mal die ganze Datei neu schreiben – Ruckeln beim Zappen und Hänger beim Verlassen der App.
    private val lastPrefs = context.getSharedPreferences("aze_last", Context.MODE_PRIVATE)

    var lastChannelKey: String?
        get() = Secure.decrypt(lastPrefs.getString("lastChannel", null) ?: prefs.getString("lastChannel", null))
        set(v) = lastPrefs.edit().putString("lastChannel", v?.let { Secure.encrypt(it) }).apply()

    /**
     * Letzten Sender komplett merken (Nummer, Name, Gruppe, Adresse) – für den Sofortstart:
     * beim nächsten Start läuft er schon, während die Senderliste noch gelesen wird.
     */
    fun saveLast(nc: NumberedChannel) {
        val c = nc.channel
        val info = listOf(nc.number.toString(), c.name, c.group, c.source, c.tvgId.orEmpty(), c.tvgName.orEmpty(), c.url).joinToString("\u0001")
        lastPrefs.edit()
            .putString("lastChannel", Secure.encrypt(c.key))
            .putString("lastInfo", Secure.encrypt(info))
            .apply()
    }

    fun lastChannel(): NumberedChannel? {
        val p = Secure.decrypt(lastPrefs.getString("lastInfo", null))?.split('\u0001') ?: return null
        if (p.size != 7 || p[6].isBlank()) return null
        val n = p[0].toIntOrNull() ?: return null
        return NumberedChannel(
            n,
            Channel(name = p[1], group = p[2], logo = null, url = p[6], source = p[3], tvgId = p[4].ifEmpty { null }, tvgName = p[5].ifEmpty { null }),
            false,
        )
    }
}
