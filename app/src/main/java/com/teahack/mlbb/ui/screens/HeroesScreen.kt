package com.teahack.mlbb.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.teahack.mlbb.models.Hero
import com.teahack.mlbb.ui.*
import com.teahack.mlbb.ui.theme.Mei

enum class HeroSort(val label: String) { NAME("Name"), WIN("Win rate"), PICK("Pick rate"), BAN("Ban rate"), TIER("Tier") }
private val TIER_ORDER = listOf("S+", "S", "A", "B", "C", "D")

fun sortHeroes(list: List<Hero>, sort: HeroSort): List<Hero> = when (sort) {
    HeroSort.NAME -> list.sortedBy { it.name }
    // Heroes without a measurement sort last rather than being given a value.
    HeroSort.WIN -> list.sortedWith(compareBy<Hero> { it.winRate == null }.thenByDescending { it.winRate ?: 0.0 })
    HeroSort.PICK -> list.sortedWith(compareBy<Hero> { it.pickRate == null }.thenByDescending { it.pickRate ?: 0.0 })
    HeroSort.BAN -> list.sortedWith(compareBy<Hero> { it.banRate == null }.thenByDescending { it.banRate ?: 0.0 })
    HeroSort.TIER -> list.sortedWith(compareBy<Hero> { TIER_ORDER.indexOf(it.tier).let { i -> if (i < 0) 99 else i } }.thenByDescending { it.winRate ?: 0.0 })
}

@Composable
fun HeroesScreen(heroes: List<Hero>, onOpen: (Hero) -> Unit) {
    var query by remember { mutableStateOf("") }
    var role by remember { mutableStateOf("All") }
    var lane by remember { mutableStateOf("Any lane") }
    var sort by remember { mutableStateOf(HeroSort.TIER) }
    val shown = remember(heroes, query, role, lane, sort) { sortHeroes(filterHeroes(heroes, query, role, lane), sort) }
    Column(Modifier.fillMaxSize().padding(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Spacer(Modifier.height(6.dp))
        Text("HERO STATISTICS", color = Mei.Gold, fontWeight = FontWeight.Black, letterSpacing = 3.sp, fontSize = 18.sp)
        OutlinedTextField(query, { query = it }, singleLine = true, modifier = Modifier.fillMaxWidth(), placeholder = { Text("Search heroes") },
            leadingIcon = { Icon(Icons.Filled.Search, null, tint = Mei.Gold) },
            colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Mei.Gold, unfocusedBorderColor = Mei.Line, cursorColor = Mei.Gold))
        ChipRow(ROLE_FILTERS, role) { role = it }
        ChipRow(LANE_FILTERS, lane) { lane = it }
        ChipRow(HeroSort.entries.map { "Sort: ${it.label}" }, "Sort: ${sort.label}") { l -> sort = HeroSort.entries.first { "Sort: ${it.label}" == l } }
        Row(Modifier.padding(horizontal = 8.dp)) {
            Text("HERO", color = Mei.Muted, fontSize = 10.sp, modifier = Modifier.weight(1f))
            listOf("WIN", "PICK", "BAN").forEach { Text(it, color = Mei.Muted, fontSize = 10.sp, modifier = Modifier.width(54.dp)) }
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(bottom = 16.dp)) {
            items(shown, key = { it.id }) { h ->
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Mei.Panel).clickable { onOpen(h) }.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    HeroAvatar(h, 38.dp)
                    Spacer(Modifier.width(8.dp))
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(h.name, color = Mei.Text, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            h.tier?.let { Tag(it, tierColor(it)) }
                        }
                        Text(h.roleList.joinToString(" / ") + if (h.lowSample) " • low sample" else "", color = Mei.Muted, fontSize = 10.sp)
                    }
                    listOf(h.winRate, h.pickRate, h.banRate).forEach { Text(pct(it), color = Mei.GoldBright, fontSize = 11.sp, modifier = Modifier.width(54.dp)) }
                }
            }
        }
    }
}
