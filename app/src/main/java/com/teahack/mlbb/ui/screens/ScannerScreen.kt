package com.teahack.mlbb.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.teahack.mlbb.MeiHubViewModel
import com.teahack.mlbb.analysis.Side
import com.teahack.mlbb.ui.*
import com.teahack.mlbb.ui.theme.Mei

@Composable
fun ScannerScreen(vm: MeiHubViewModel, onStart: () -> Unit, onStop: () -> Unit) {
    val scan by vm.scan.collectAsState()
    val auto by vm.autoApplyScan.collectAsState()
    val draft by vm.draft.collectAsState()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("SCREEN SCANNER", color = Mei.Gold, fontWeight = FontWeight.Black, letterSpacing = 3.sp, fontSize = 18.sp)
        GoldPanel(title = "Capture diagnostics") {
            StatLine("State", if (scan.running) "Running" else "Stopped", if (scan.running) Mei.Good else Mei.Muted)
            StatLine("Frames captured", scan.framesCaptured.toString())
            StatLine("OCR passes", scan.framesProcessed.toString())
            StatLine("Frames skipped", scan.framesSkipped.toString())
            StatLine("Hero catalog", if (scan.catalogReady) "Ready" else "Waiting")
            Text(scan.message, color = Mei.GoldBright, fontSize = 12.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onStart, enabled = !scan.running, modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(containerColor = Mei.Gold, contentColor = Mei.Black)) { Text("START SCAN", fontWeight = FontWeight.Bold) }
                OutlinedButton(onClick = onStop, enabled = scan.running, modifier = Modifier.weight(1f)) { Text("STOP", color = Mei.Gold) }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Auto-fill draft from detections", color = Mei.Text, fontSize = 13.sp, modifier = Modifier.weight(1f))
                Switch(auto, { vm.autoApplyScan.value = it }, colors = SwitchDefaults.colors(checkedTrackColor = Mei.Gold, checkedThumbColor = Mei.Black))
            }
        }
        GoldPanel(title = "Detected heroes", trailing = {
            TextButton(onClick = { vm.applyDetections() }, enabled = scan.detections.isNotEmpty()) { Text("APPLY", color = Mei.Gold) }
        }) {
            if (scan.detections.isEmpty()) Text("Nothing detected yet.", color = Mei.Muted, fontSize = 12.sp)
            scan.detections.sortedWith(compareBy({ it.side }, { it.yFraction })).forEach { d ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    HeroAvatar(d.hero, 32.dp, ring = if (d.side == Side.ENEMY) Mei.Enemy else Mei.Ally)
                    Spacer(Modifier.width(8.dp))
                    Column(Modifier.weight(1f)) {
                        Text(d.hero.name, color = Mei.Text, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        Text("Read \"${d.matchedText}\" • ${(d.confidence * 100).toInt()}%", color = Mei.Muted, fontSize = 10.sp)
                    }
                    val placed = draft.sideOf(d.hero.id)
                    Tag(when { placed != null -> "IN DRAFT"; d.side == Side.ENEMY -> "ENEMY?"; d.side == Side.ALLY -> "ALLY?"; else -> "?" },
                        if (d.side == Side.ENEMY) Mei.Enemy else Mei.Ally)
                }
            }
        }
        GoldPanel(title = "How it works") {
            Text("1. Tap Start and approve screen capture.\n2. Open Mobile Legends and enter the draft screen.\n3. MeiHub captures the visible screen and runs hero-name OCR at a throttled interval.\n4. Check detections before applying them; left/right placement is only a screen-position estimate.",
                color = Mei.Muted, fontSize = 12.sp)
            Text("Captured frames are processed on this device. MeiHub reads only visible screen content; it does not access game memory or private game data.",
                color = Mei.Muted, fontSize = 11.sp)
        }
    }
}
