package de.aze.iptv.data

/**
 * Kino-Schild (Aziz 12.12., Wunsch eines Freundes): erkennt am Titel, ob ein Film im Kino abgefilmt wurde
 * (CAM, TS/Telesync, TC/Telecine) oder nur den Kino-Ton hat (MD = Mikrofon, LD = Leitung). Nur was der Anbieter
 * im Titel angibt – die App prüft das Bild nicht. Reine Textregel, im Unit-Test geprüft.
 */
object CinemaTag {
    class Tag(val short: String, val long: String)

    // kurze Kürzel nur als eigenes Wort in Großbuchstaben (sonst Fehltreffer in normalen Titeln)
    private val cam = Regex("""(?<![A-Za-z0-9])(HD-?CAM|CAMRIP|CAM-?RIP|CAM)(?![A-Za-z0-9])""")
    private val ts = Regex("""(?<![A-Za-z0-9])(HD-?TS|TELESYNC|TS|PDVD|HQ-?CAM)(?![A-Za-z0-9])""")
    private val tc = Regex("""(?<![A-Za-z0-9])(HD-?TC|TELECINE|TC)(?![A-Za-z0-9])""")
    private val md = Regex("""(?<![A-Za-z0-9])(MD|MIC-?DUBBED|AC3MD|DTSMD)(?![A-Za-z0-9])""")
    private val ld = Regex("""(?<![A-Za-z0-9])(LD|LINE-?DUBBED|AC3LD|DTSLD)(?![A-Za-z0-9])""")
    private val word = Regex("""(?i)(?<![a-zäöü])(kinoaufnahme|kino-?aufnahme|kino-?version|kino ton|kino-?ton)(?![a-zäöü])""")

    fun of(title: String?): Tag? {
        val t = title ?: return null
        if (t.length < 3) return null
        val picture = when {
            tc.containsMatchIn(t) && !cam.containsMatchIn(t) -> "TC"
            cam.containsMatchIn(t) -> "CAM"
            ts.containsMatchIn(t) -> "TS"
            else -> null
        }
        val sound = when {
            md.containsMatchIn(t) -> "Mic-Ton"
            ld.containsMatchIn(t) -> "Line-Ton"
            else -> null
        }
        if (picture == null && sound == null) {
            return if (word.containsMatchIn(t)) Tag("Kino", "Kino-Aufnahme laut Titel") else null
        }
        val short = listOfNotNull(picture, sound).joinToString(" · ")
        val long = listOfNotNull(
            when (picture) {
                "CAM" -> "im Kino abgefilmt (CAM)"
                "TS" -> "im Kino abgefilmt, Ton direkt (TS)"
                "TC" -> "vom Kino-Film abgetastet (TC)"
                else -> null
            },
            when (sound) {
                "Mic-Ton" -> "Ton im Kino mit Mikrofon aufgenommen"
                "Line-Ton" -> "Ton aus dem Kino über Leitung"
                else -> null
            },
        ).joinToString(" · ")
        return Tag("Kino · $short", long.replaceFirstChar { it.uppercase() })
    }
}
