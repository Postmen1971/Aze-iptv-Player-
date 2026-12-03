package de.aze.iptv.ui

import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Eine Stelle für das Aussehen (Aziz 03.12., „aus einem Guss“): feste Schriftgrößen und -gewichte, ein Abstandsraster
 * und die Farbrollen. Neue oder geänderte Oberflächen nehmen die Werte von hier statt eigener Zahlen.
 *
 * Farbrollen (stehen in [Palette]):
 *  - Auswahl/Fokus: [Palette.Accent] (folgt dem gewählten Design)
 *  - Bewertungen (★, IMDb): [Palette.Rating] – Gold nur dafür
 *  - LIVE: [Palette.Live] – Rot nur dafür
 *  - laufende Sendung: [Palette.Running] – gedämpftes Gelb
 *  - Fehler und „Löschen“: [Palette.Error] – ein weicheres Korallrot, damit Rot allein LIVE bedeutet
 */
object Type {
    // ---- Größen ----
    /** Seitentitel (Einstellungen, Startauswahl) */
    val Page = 24.sp
    /** Titel in Fenstern (Sicherheitsfrage, Sender-Fenster) */
    val Title = 20.sp
    /** Überschrift eines Abschnitts */
    val Heading = 16.sp
    /** normaler Text, Listeneinträge */
    val Body = 15.sp
    /** Knöpfe, Bereiche in der linken Leiste */
    val Label = 14.sp
    /** Erklärungen unter Einstellungen */
    val Hint = 13.sp
    /** Nebenangaben (aktueller Wert, Zähler) */
    val Small = 12.sp

    // ---- Gewichte: eher leicht, nie fett ----
    /** Titel und Überschriften */
    val Strong = FontWeight.SemiBold
    /** Auswahl, Knopf-Aufschrift, Listennamen */
    val Medium = FontWeight.Medium
    /** Fließtext */
    val Regular = FontWeight.Normal
}

/** Abstandsraster 4 / 8 / 12 / 16 / 24 dp – Ränder, Zwischenräume und Polster nur in diesen Stufen. */
object Space {
    val XS = 4.dp
    val S = 8.dp
    val M = 12.dp
    val L = 16.dp
    val XL = 24.dp
}
