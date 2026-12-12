package de.aze.iptv.player

import kotlin.math.pow

/**
 * Lautstärke je Sender (Aziz 12.12.): Stufen −2 … +3, je 3 dB. Leiser über die Player-Lautstärke, lauter über
 * Androids Lautheits-Verstärker auf der Tonspur des Players – kostet beim Umschalten nichts (nur ein Wert wird gesetzt).
 * Bei durchgereichtem Dolby-Ton (Passthrough zur Soundbar) wirkt nur „leiser“ – das kann Android nicht verstärken.
 */
object ChannelVolume {
    const val DB_PER_STEP = 3

    fun label(step: Int): String = when {
        step == 0 -> "normal"
        step > 0 -> "lauter +$step"
        else -> "leiser −${-step}"
    }

    /** nächste Stufe beim Drücken im Schnellmenü: normal → +1 → +2 → +3 → −2 → −1 → normal */
    fun next(step: Int): Int = when (step) {
        3 -> -2
        else -> step + 1
    }

    /** Player-Lautstärke 0…1 (nur zum Leiser-Machen) */
    fun playerVolume(step: Int): Float = if (step >= 0) 1f else 10.0.pow(step * DB_PER_STEP / 20.0).toFloat()

    /** Verstärkung in Millibel für den Lautheits-Verstärker (nur lauter) */
    fun gainMb(step: Int): Int = if (step <= 0) 0 else step * DB_PER_STEP * 100

    /** VLC-Lautstärke 0…200 */
    fun vlcVolume(step: Int): Int = (100 * 10.0.pow(step * DB_PER_STEP / 20.0)).toInt().coerceIn(0, 200)
}
