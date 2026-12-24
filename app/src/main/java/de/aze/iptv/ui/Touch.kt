package de.aze.iptv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Handy und Tablet (Aziz 24.12.: „soll sich an kleine und große Displays anpassen“): eine Stelle, die sagt, wie viel
 * Platz da ist – statt eigener Grenzwerte auf jeder Seite.
 */
internal class Fit(val w: Int, val h: Int, touch: Boolean) {
    /** schmal wie ein Handy in der Hand */
    val slim = w < 600
    /** niedrig wie ein Handy quer */
    val low = h < 480
    /** Handy oder Tablet hochkant: Bild oben, Listen darunter über die ganze Breite */
    val upright = touch && Device.portraitLayouts && h > w
    /** Höhe des Bildes (16:9), wenn es oben steht */
    val videoH: Dp get() = (w * 9f / 16f).dp
}

@Composable
internal fun rememberFit(): Fit {
    val c = LocalConfiguration.current
    val touch = Device.isTouch
    return remember(c.screenWidthDp, c.screenHeightDp, touch) { Fit(c.screenWidthDp, c.screenHeightDp, touch) }
}

/** Rundes ✕ zum Schließen – nur auf Handy/Tablet (dort ist die Zurück-Geste im Vollbild umständlich) */
@Composable
internal fun CloseX(name: String = "Schließen", onClick: () -> Unit) {
    if (Device.isTouch) RoundTouch(LineIcon.CLOSE, name, onClick = onClick)
}

/** runder Symbol-Knopf, 48 dp Tippfläche */
@Composable
internal fun RoundTouch(icon: LineIcon, name: String, tint: Color = Palette.TextSoft, onClick: () -> Unit) {
    Focusable(onClick = onClick, qaName = name) { focused ->
        Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
            Box(
                Modifier.size(40.dp).then(
                    if (focused) Modifier.focusGlow(CircleShape)
                    else Modifier.background(Color.White.copy(alpha = 0.08f), CircleShape).border(1.dp, Color.White.copy(alpha = 0.10f), CircleShape),
                ),
                contentAlignment = Alignment.Center,
            ) { LineIconView(icon, tint, size = 20.dp) }
        }
    }
}

/** Symbol mit Beschriftung darunter – Knopfleiste über dem Bild */
@Composable
internal fun RowScope.BarTouch(icon: LineIcon, label: String, name: String, tint: Color, fill: Boolean, onClick: () -> Unit) {
    Focusable(onClick = onClick, qaName = name, modifier = if (fill) Modifier.weight(1f) else Modifier) { focused ->
        Column(
            Modifier.then(if (fill) Modifier.fillMaxWidth() else Modifier).heightIn(min = 62.dp)
                .then(if (focused) Modifier.focusGlow(RoundedCornerShape(14.dp), tint) else Modifier)
                .padding(horizontal = if (fill) 0.dp else 10.dp, vertical = 5.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            IconDisc(icon, tint, 34.dp, focused = focused)
            Text(
                label, color = Palette.Text, fontSize = if (fill && LocalConfiguration.current.screenWidthDp < 420) 10.sp else 11.sp, letterSpacing = 0.sp, lineHeight = 13.sp, fontWeight = FontWeight.Medium,
                maxLines = 1, overflow = TextOverflow.Ellipsis, softWrap = false, textAlign = TextAlign.Center,
            )
        }
    }
}
