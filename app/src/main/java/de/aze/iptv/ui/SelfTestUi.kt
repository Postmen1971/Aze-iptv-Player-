package de.aze.iptv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.aze.iptv.selftest.SelfTest

/**
 * Selbsttest-App: Kennzeichen „TEST“ oben rechts (immer) und während des Tests ein kleines Laufband mit dem Schritt.
 * Bei Fotos ausgeblendet, damit es nichts verdeckt.
 */
@Composable
fun SelfTestOverlay(modifier: Modifier = Modifier) {
    if (SelfTest.shooting) return
    Column(modifier.padding(top = 10.dp, end = 12.dp), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            "TEST", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp,
            modifier = Modifier.background(Palette.Error, RoundedCornerShape(6.dp)).padding(horizontal = 8.dp, vertical = 2.dp),
        )
        if (SelfTest.running) {
            Column(
                Modifier.width(300.dp).background(Palette.PanelDark.copy(alpha = 0.9f), RoundedCornerShape(10.dp)).padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text("Selbsttest läuft – bitte nichts drücken", color = Palette.Text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Text(SelfTest.phase, color = Palette.TextSoft, fontSize = 12.sp, maxLines = 2)
                Row(Modifier.fillMaxWidth().height(3.dp).background(Palette.Raised, RoundedCornerShape(2.dp))) {
                    Row(Modifier.fillMaxWidth(SelfTest.progress.coerceIn(0f, 1f)).height(3.dp).background(Palette.Highlight, RoundedCornerShape(2.dp))) {}
                }
            }
        }
    }
}
