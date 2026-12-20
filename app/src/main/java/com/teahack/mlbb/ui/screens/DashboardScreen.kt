package com.teahack.mlbb.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.teahack.mlbb.MeiHubViewModel
import com.teahack.mlbb.analysis.*
import com.teahack.mlbb.models.Hero
import com.teahack.mlbb.models.RankBracket
import com.teahack.mlbb.ui.*
import com.teahack.mlbb.ui.theme.Mei
import java.text.DateFormat
import java.util.Date

@Composable
fun DashboardScreen(vm: MeiHubViewModel, onOpenHero: (Hero) -> Unit) {
    val heroes by vm.heroes.collectAsState()
    val draft by vm.draft.collectAsState()
    val analysis by vm.analysis.collectAsState()
    val status by vm.status.collectAsState()
    val info by vm.info.collectAsState()
    val progress by vm.syncProgress.collectAsState()
    val bracket by vm.bracket.collectAsState()
    val matchupIdx by vm.matchupIndex.collectAsState()
    var picker by remember { mutableStateOf<Pair<Side, Int?>?>(null) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Header(status)
        DataCard(heroes.size, info, progress, matchupIdx.isEmpty, onSync = vm::sync)

        GoldPanel(title = "Draft board", trailing = {
            Row {
                IconButton(onClick = vm::undo) { Icon(Icons.AutoMirrored.Filled.Undo, "Undo", tint = Mei.Gold) }
                IconButton(onClick = vm::reset) { Icon(Icons.Filled.RestartAlt, "Reset", tint = Mei.Gold) }
            }
        }) {
            TeamRow("YOUR TEAM", draft.ally, Mei.Ally, onSlot = { picker = Side.ALLY to it }, onClear = { vm.clearSlot(Side.ALLY, it) })
            TeamRow("ENEMY TEAM", draft.enemy, Mei.Enemy, onSlot = { picker = Side.ENEMY to it }, onClear = { vm.clearSlot(Side.ENEMY, it) })
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { picker = Side.ALLY to null }, enabled = !draft.isFull(Side.ALLY), modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(containerColor = Mei.Gold, contentColor = Mei.Black)) { Text("+ YOUR PICK", fontWeight = FontWeight.Bold) }
                OutlinedButton(onClick = { picker = Side.ENEMY to null }, enabled = !draft.isFull(Side.ENEMY), modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Mei.Enemy)) { Text("+ ENEMY PICK", fontWeight = FontWeight.Bold) }
            }
            Text("Tap a slot to pick into it • long-press to clear", color = Mei.Muted, fontSize = 11.sp)
        }

        GoldPanel(title = "Matchup data rank") {
            ChipRow(RankBracket.entries.map { it.label }, bracket.label) { label -> vm.bracket.value = RankBracket.entries.first { it.label == label } }
        }

        AdvantagePanel(analysis)
        if (draft.allyPicks.isNotEmpty() || draft.enemyPicks.isNotEmpty()) CompositionPanel(analysis)
        RecommendationsPanel(analysis, onOpenHero)
        if (analysis.matchupAnswers.isNotEmpty()) AnswersPanel(analysis.matchupAnswers, onOpenHero)

        Text("Hero data: MLBBDex public API • Mobile Legends Wiki (CC BY-SA) • ranked stats via Rone Arena API • game data © Moonton. Cached on this device.",
            color = Mei.Muted, fontSize = 10.sp)
        Spacer(Modifier.height(8.dp))
    }

    picker?.let { (side, slot) ->
        HeroPickerSheet(heroes, draft, side, slot, onPick = { h, s -> vm.pick(side, h, s) }, onDismiss = { picker = null })
    }
}

@Composable
private fun Header(status: String) {
    Column {
        Text("MEIHUB", color = Mei.Gold, fontSize = 28.sp, fontWeight = FontWeight.Black, letterSpacing = 6.sp)
        Box(Modifier.width(64.dp).height(2.dp).background(Mei.GoldGradient))
        Text("MLBB DRAFT ANALYZER", color = Mei.Muted, fontSize = 11.sp, letterSpacing = 3.sp, modifier = Modifier.padding(top = 4.dp))
        Text(status, color = Mei.GoldBright, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp), maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun DataCard(count: Int, info: com.teahack.mlbb.repository.CatalogInfo, progress: com.teahack.mlbb.repository.SyncProgress?, noMatchups: Boolean, onSync: () -> Unit) {
    GoldPanel(title = "Hero database", trailing = {
        TextButton(onClick = onSync, enabled = progress == null) {
            Icon(Icons.Filled.Refresh, null, tint = Mei.Gold, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text("SYNC", color = Mei.Gold)
        }
    }) {
        StatLine("Heroes cached offline", count.toString(), Mei.GoldBright)
        StatLine("Source", info.dataOrigin ?: "—")
        StatLine("Ranked stats measured", info.rankingsMeasuredAt?.take(10) ?: "—")
        StatLine("Last online sync", info.lastSyncMillis?.let { DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(it)) } ?: "Never")
        if (noMatchups) Text("No measured counters cached for this rank yet.", color = Mei.Muted, fontSize = 11.sp)
        progress?.let { p ->
            Text("${p.stage} ${if (p.total > 1) "${p.done}/${p.total}" else ""}", color = Mei.Muted, fontSize = 11.sp)
            LinearProgressIndicator(progress = { if (p.total > 0) p.done / p.total.toFloat() else 0f }, modifier = Modifier.fillMaxWidth(), color = Mei.Gold, trackColor = Mei.Line)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TeamRow(label: String, team: List<Hero?>, color: Color, onSlot: (Int) -> Unit, onClear: (Int) -> Unit) {
    Text("$label  ${team.count { it != null }}/5", color = color, fontWeight = FontWeight.Bold, fontSize = 12.sp, letterSpacing = 1.sp)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        team.forEachIndexed { i, hero ->
            Column(
                Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).combinedClickable(onClick = { onSlot(i) }, onLongClick = { onClear(i) }).padding(vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                HeroAvatar(hero, 50.dp, ring = if (hero != null) color else Mei.Line)
                Text(hero?.name ?: "P${i + 1}", color = if (hero != null) Mei.Text else Mei.Muted, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun AdvantagePanel(a: DraftAnalysis) {
    GoldPanel(title = "Draft advantage • heuristic") {
        Row(verticalAlignment = Alignment.Bottom) {
            Text("${a.advantagePercent}%", color = Mei.GoldBright, fontSize = 40.sp, fontWeight = FontWeight.Black)
            Spacer(Modifier.width(8.dp))
            Text(when { a.advantagePercent >= 58 -> "Your draft leads"; a.advantagePercent <= 42 -> "Enemy draft leads"; else -> "Even draft" },
                color = Mei.Muted, modifier = Modifier.padding(bottom = 8.dp))
        }
        Box(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(50)).background(Mei.Enemy.copy(alpha = 0.6f))) {
            Box(Modifier.fillMaxWidth(a.advantagePercent / 100f).fillMaxHeight().background(Mei.GoldGradient))
        }
        a.measuredEdge?.let { StatLine("Measured head-to-head edge", "${pts(it)} win-rate pts", if (it >= 0) Mei.Good else Mei.Bad) }
        Text(a.summary, color = Mei.Muted, fontSize = 11.sp)
    }
}

@Composable
private fun CompositionPanel(a: DraftAnalysis) {
    GoldPanel(title = "Role balance") {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            a.allyReport?.let { Column(Modifier.weight(1f)) { TeamComp("Your team", it, Mei.Ally) } }
            a.enemyReport?.let { Column(Modifier.weight(1f)) { TeamComp("Enemy", it, Mei.Enemy) } }
        }
    }
}

@Composable
private fun TeamComp(label: String, r: TeamReport, color: Color) {
    Text(label, color = color, fontWeight = FontWeight.Bold, fontSize = 12.sp)
    DraftAnalyzer.LANES.forEach { lane ->
        val h = r.coveredLanes[lane]
        Text("$lane: ${h?.name ?: "—"}", color = if (h != null) Mei.Text else Mei.Muted, fontSize = 11.sp, maxLines = 1)
    }
    Text("Magic ${r.magicCount} • Physical ${r.physicalCount}", color = Mei.Muted, fontSize = 11.sp)
    r.warnings.forEach { Text("⚠ $it", color = Mei.Bad, fontSize = 11.sp) }
}

@Composable
private fun RecommendationsPanel(a: DraftAnalysis, onOpenHero: (Hero) -> Unit) {
    GoldPanel(title = "Recommended picks") {
        if (a.recommendations.isEmpty()) Text("Your team is complete.", color = Mei.Muted, fontSize = 12.sp)
        a.recommendations.forEachIndexed { i, rec ->
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Mei.PanelHigh)
                    .clickable { onOpenHero(rec.hero) }.padding(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("${i + 1}", color = Mei.GoldDim, fontWeight = FontWeight.Black, modifier = Modifier.width(18.dp))
                HeroAvatar(rec.hero, 40.dp, ring = Mei.Gold)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(rec.hero.name, color = Mei.Text, fontWeight = FontWeight.Bold)
                        rec.hero.tier?.let { Tag(it, tierColor(it)) }
                    }
                    Text(rec.explanation, color = Mei.Muted, fontSize = 11.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    Text(buildString {
                        append("Counter ${rec.counterPoints?.let { pts(it) } ?: "n/a"}")
                        append(" • Comp ${if (rec.compositionPoints >= 0) "+" else ""}${rec.compositionPoints}")
                        append(" • Meta ${if (rec.metaPoints >= 0) "+" else ""}${rec.metaPoints}")
                    }, color = Mei.GoldDim, fontSize = 10.sp)
                }
                Text("${rec.score}", color = Mei.GoldBright, fontWeight = FontWeight.Black, fontSize = 20.sp)
            }
        }
    }
}

@Composable
private fun AnswersPanel(answers: List<MatchupAnswer>, onOpenHero: (Hero) -> Unit) {
    GoldPanel(title = "Matchup answers (measured)") {
        answers.forEach { ans ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                HeroAvatar(ans.enemy, 30.dp, ring = Mei.Enemy)
                Spacer(Modifier.width(8.dp))
                Text("vs ${ans.enemy.name}", color = Mei.Enemy, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(96.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(ans.answers.joinToString { "${it.first.name} ${pts(it.second)}" }, color = Mei.Text, fontSize = 11.sp, modifier = Modifier.weight(1f))
            }
        }
        Text("Values are win-rate point gaps from ranked statistics for the selected rank.", color = Mei.Muted, fontSize = 10.sp)
    }
}
