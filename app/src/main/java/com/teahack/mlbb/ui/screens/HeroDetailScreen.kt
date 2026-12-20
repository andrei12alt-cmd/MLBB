package com.teahack.mlbb.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.teahack.mlbb.MeiHubViewModel
import com.teahack.mlbb.models.Hero
import com.teahack.mlbb.models.HeroDetail
import com.teahack.mlbb.models.RankBracket
import com.teahack.mlbb.ui.*
import com.teahack.mlbb.ui.theme.Mei

@Composable
fun HeroDetailScreen(hero: Hero, vm: MeiHubViewModel, onBack: () -> Unit, onOpen: (Hero) -> Unit) {
    val heroes by vm.heroes.collectAsState()
    val rows by vm.matchupRows.collectAsState()
    val stats by vm.bracketStats.collectAsState()
    var bracket by remember { mutableStateOf(vm.bracket.value) }
    var detail by remember(hero.id) { mutableStateOf<HeroDetail?>(null) }
    var detailError by remember(hero.id) { mutableStateOf<String?>(null) }
    LaunchedEffect(hero.id) {
        vm.detail(hero.id).onSuccess { detail = it }.onFailure { detailError = "Base stats unavailable offline (${it.message})" }
    }
    val byId = remember(heroes) { heroes.associateBy { it.id } }
    val mine = rows.filter { it.heroId == hero.id && it.bracket == bracket.key }
    val strong = mine.filter { it.advantage > 0 }.sortedByDescending { it.advantage }
    val weak = mine.filter { it.advantage < 0 }.sortedBy { it.advantage }
    val baseline = stats.firstOrNull { it.heroId == hero.id && it.bracket == bracket.key }?.winRate

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = Mei.Gold) }
            Text(hero.name.uppercase(), color = Mei.Gold, fontWeight = FontWeight.Black, fontSize = 20.sp, letterSpacing = 2.sp)
        }
        Box(Modifier.fillMaxWidth().height(180.dp).clip(RoundedCornerShape(14.dp)).background(Mei.Panel)) {
            AsyncImage(hero.portraitUrl, hero.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            Column(Modifier.align(Alignment.BottomStart).background(Mei.Black.copy(alpha = 0.6f)).fillMaxWidth().padding(10.dp)) {
                if (hero.title.isNotBlank()) Text(hero.title, color = Mei.GoldBright, fontSize = 12.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    hero.tier?.let { Tag("Tier $it", tierColor(it)) }
                    hero.roleList.forEach { Tag(it, Mei.Text) }
                    hero.laneList.forEach { Tag(it, Mei.Muted) }
                }
            }
        }
        GoldPanel(title = "Ranked statistics") {
            StatLine("Win rate", pct(hero.winRate), Mei.GoldBright)
            StatLine("Pick rate", pct(hero.pickRate))
            StatLine("Ban rate", pct(hero.banRate))
            if (hero.lowSample) Text("Low sample size — treat these numbers with caution.", color = Mei.Bad, fontSize = 11.sp)
            if (hero.winRate == null) Text("No ranked measurement published for this hero.", color = Mei.Muted, fontSize = 11.sp)
        }
        GoldPanel(title = "Wiki ratings (0–10)") {
            StatLine("Offense", hero.offenseRating?.toString() ?: "—")
            StatLine("Durability", hero.durabilityRating?.toString() ?: "—")
            StatLine("Ability effects (CC)", hero.abilityEffectsRating?.toString() ?: "—")
            StatLine("Difficulty", hero.difficultyRating?.toString() ?: "—")
            StatLine("Specialties", hero.specializations.replace(",", ", ").ifBlank { "—" })
        }
        GoldPanel(title = "Matchups") {
            ChipRow(RankBracket.entries.map { it.label }, bracket.label) { l -> bracket = RankBracket.entries.first { it.label == l } }
            baseline?.let { StatLine("Baseline win rate (${bracket.label})", pct(it)) }
            if (mine.isEmpty()) Text("No measured matchups cached for this rank. Sync online to fetch them.", color = Mei.Muted, fontSize = 11.sp)
            if (strong.isNotEmpty()) { Text("STRONG AGAINST", color = Mei.Good, fontSize = 11.sp, fontWeight = FontWeight.Bold); MatchupList(strong.map { it.opponentId to it.advantage }, byId, onOpen) }
            if (weak.isNotEmpty()) { Text("COUNTERED BY", color = Mei.Bad, fontSize = 11.sp, fontWeight = FontWeight.Bold); MatchupList(weak.map { it.opponentId to it.advantage }, byId, onOpen) }
            Text("Win-rate point gap vs the hero's baseline, from ranked match statistics.", color = Mei.Muted, fontSize = 10.sp)
        }
        GoldPanel(title = "Base attributes") {
            val d = detail
            if (d == null) Text(detailError ?: "Loading…", color = Mei.Muted, fontSize = 11.sp)
            else {
                if (d.damageType.isNotBlank()) StatLine("Damage type", d.damageType)
                if (d.attackType.isNotBlank()) StatLine("Attack type", d.attackType)
                if (d.resource.isNotBlank()) StatLine("Resource", d.resource)
                d.baseStats.lines().filter { it.contains('=') }.forEach { l -> StatLine(l.substringBefore('='), l.substringAfter('=')) }
            }
        }
        detail?.skills?.takeIf { it.isNotBlank() }?.let { skills ->
            GoldPanel(title = "Skills") {
                skills.lines().forEach { l ->
                    Text(l.substringBefore('\u001F'), color = Mei.GoldBright, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    Text(l.substringAfter('\u001F'), color = Mei.Muted, fontSize = 11.sp)
                }
            }
        }
        Text("Source: MLBBDex • Mobile Legends Wiki (CC BY-SA) • Rone Arena API", color = Mei.Muted, fontSize = 10.sp)
    }
}

@Composable
private fun MatchupList(items: List<Pair<String, Double>>, byId: Map<String, Hero>, onOpen: (Hero) -> Unit) {
    items.forEach { (id, adv) ->
        val h = byId[id]
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(enabled = h != null) { h?.let(onOpen) }.padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
            HeroAvatar(h, 28.dp)
            Spacer(Modifier.width(8.dp))
            Text(h?.name ?: id, color = Mei.Text, fontSize = 12.sp, modifier = Modifier.weight(1f))
            Text("${pts(adv)} pts", color = if (adv >= 0) Mei.Good else Mei.Bad, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        }
    }
}
