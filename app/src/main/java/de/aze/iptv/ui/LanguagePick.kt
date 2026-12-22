package de.aze.iptv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Erster Start nach der Installation: zuerst die Sprache wählen (Aziz 17.12.).
 * Die Namen stehen jeweils in der Sprache selbst und werden nicht übersetzt.
 */
@Composable
fun LanguagePickScreen(onPick: (String) -> Unit) {
    val device = remember { I18n.resolve("") }
    val order = remember { listOf(device) + listOf(I18n.DE, I18n.EN, I18n.TR).filter { it != device } }
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { qaLog("SPRACHWAHL offen"); runCatching { first.requestFocus() } }
    Box(Modifier.fillMaxSize().background(Palette.Ground), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
            AzeLogo(64.dp)
            androidx.compose.material3.Text("Aze-IPTV", color = Palette.Text, fontSize = 26.sp, fontWeight = FontWeight.SemiBold)
            androidx.compose.material3.Text(
                "Sprache wählen · Choose language · Dil seçin",
                color = Palette.TextMuted, fontSize = 15.sp,
            )
            Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                order.forEachIndexed { i, l ->
                    val name = I18n.nameOf(l)
                    Focusable(
                        modifier = if (i == 0) Modifier.focusRequester(first) else Modifier,
                        onClick = { qaLog("SPRACHWAHL $l"); onPick(l) },
                        qaName = "Sprache $l",
                    ) { focused ->
                        val shape = RoundedCornerShape(14.dp)
                        Box(
                            Modifier.width(170.dp)
                                .background(if (focused) Tints.Sky.copy(alpha = 0.22f) else Palette.Panel, shape)
                                .border(2.dp, if (focused) Tints.Sky else Color.White.copy(alpha = 0.08f), shape)
                                .padding(vertical = 18.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            androidx.compose.material3.Text(
                                name, color = Palette.Text, fontSize = 20.sp,
                                fontWeight = if (focused) FontWeight.SemiBold else FontWeight.Normal,
                            )
                        }
                    }
                }
            }
            androidx.compose.material3.Text(
                "Später änderbar: Einstellungen → Aussehen · Can be changed later in Settings · Daha sonra Ayarlar'dan değiştirilebilir",
                color = Palette.TextMuted.copy(alpha = 0.7f), fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp),
            )
        }
    }
}
