package com.teahack.mlbb.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.teahack.mlbb.analysis.DraftState
import com.teahack.mlbb.analysis.PickResult
import com.teahack.mlbb.analysis.Side
import com.teahack.mlbb.models.Hero
import com.teahack.mlbb.ui.HeroAvatar
import com.teahack.mlbb.ui.theme.Mei

val ROLE_FILTERS = listOf("All", "Tank", "Fighter", "Assassin", "Mage", "Marksman", "Support")
val LANE_FILTERS = listOf("Any lane", "Gold", "Exp", "Mid", "Jungle", "Roam")

fun filterHeroes(heroes: List<Hero>, query: String, role: String, lane: String): List<Hero> = heroes.filter { h ->
    (query.isBlank() || h.name.contains(query.trim(), true)) &&
        (role == "All" || h.hasRole(role)) &&
        (lane == "Any lane" || h.laneList.any { it.equals(lane, true) })
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HeroPickerSheet(
    heroes: List<Hero>,
    draft: DraftState,
    side: Side,
    slot: Int?,
    onPick: (Hero, Int?) -> PickResult,
    onDismiss: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    var role by remember { mutableStateOf("All") }
    var lane by remember { mutableStateOf("Any lane") }
    var rapid by remember { mutableStateOf(slot == null) }
    var message by remember { mutableStateOf<String?>(null) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val sideColor = if (side == Side.ALLY) Mei.Ally else Mei.Enemy
    val filtered = remember(heroes, query, role, lane) { filterHeroes(heroes, query, role, lane) }
    val teamCount = draft.team(side).count { it != null }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState, containerColor = Mei.Black, dragHandle = { BottomSheetDefaults.DragHandle(color = Mei.GoldDim) }) {
        Column(Modifier.padding(horizontal = 14.dp).fillMaxHeight(0.92f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(if (side == Side.ALLY) "PICK FOR YOUR TEAM" else "PICK FOR ENEMY TEAM", color = sideColor, fontWeight = FontWeight.Black, letterSpacing = 1.sp)
                    Text(if (slot != null) "Slot P${slot + 1}" else "$teamCount/5 picked • next empty slot", color = Mei.Muted, fontSize = 12.sp)
                }
                if (slot == null) Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Rapid", color = Mei.Muted, fontSize = 12.sp); Spacer(Modifier.width(6.dp))
                    Switch(checked = rapid, onCheckedChange = { rapid = it }, colors = SwitchDefaults.colors(checkedTrackColor = Mei.Gold, checkedThumbColor = Mei.Black))
                }
            }
            OutlinedTextField(
                value = query, onValueChange = { query = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("Search ${heroes.size} heroes") },
                leadingIcon = { Icon(Icons.Filled.Search, null, tint = Mei.Gold) },
                trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Filled.Close, "Clear", tint = Mei.Muted) } },
                colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Mei.Gold, unfocusedBorderColor = Mei.Line, cursorColor = Mei.Gold)
            )
            ChipRow(ROLE_FILTERS, role) { role = it }
            ChipRow(LANE_FILTERS, lane) { lane = it }
            message?.let { Text(it, color = Mei.Bad, fontSize = 12.sp) }
            if (filtered.isEmpty()) Text("No heroes match these filters.", color = Mei.Muted, modifier = Modifier.padding(16.dp))
            LazyVerticalGrid(columns = GridCells.Adaptive(76.dp), modifier = Modifier.weight(1f), contentPadding = PaddingValues(bottom = 24.dp)) {
                items(filtered, key = { it.id }) { hero ->
                    val takenBy = draft.sideOf(hero.id)
                    val disabled = takenBy != null
                    Column(
                        Modifier.padding(4.dp).clip(RoundedCornerShape(10.dp))
                            .background(if (disabled) Mei.Panel else Mei.PanelHigh)
                            .border(1.dp, if (disabled) Mei.Line else Mei.GoldDim.copy(alpha = 0.6f), RoundedCornerShape(10.dp))
                            .clickable {
                                when (val r = onPick(hero, slot)) {
                                    is PickResult.Placed -> {
                                        message = null; query = ""
                                        if (!rapid || slot != null || r.state.isFull(side)) onDismiss()
                                    }
                                    is PickResult.Duplicate -> message = "${hero.name} is already picked by the ${if (r.takenBy == Side.ALLY) "your" else "enemy"} team"
                                    PickResult.TeamFull -> { message = "Team is full"; onDismiss() }
                                }
                            }
                            .alpha(if (disabled) 0.35f else 1f)
                            .padding(6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        HeroAvatar(hero, 54.dp, ring = when (takenBy) { Side.ALLY -> Mei.Ally; Side.ENEMY -> Mei.Enemy; null -> Mei.GoldDim })
                        Text(hero.name, color = Mei.Text, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 4.dp))
                        Text(
                            when (takenBy) { Side.ALLY -> "YOURS"; Side.ENEMY -> "ENEMY"; null -> hero.roleList.firstOrNull().orEmpty() },
                            color = when (takenBy) { Side.ALLY -> Mei.Ally; Side.ENEMY -> Mei.Enemy; null -> Mei.Muted }, fontSize = 9.sp
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChipRow(options: List<String>, selected: String, onSelect: (String) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        options.forEach { o ->
            FilterChip(
                selected = selected == o, onClick = { onSelect(o) }, label = { Text(o, fontSize = 12.sp) },
                colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Mei.Gold, selectedLabelColor = Mei.Black, labelColor = Mei.Muted),
                border = FilterChipDefaults.filterChipBorder(enabled = true, selected = selected == o, borderColor = Mei.Line, selectedBorderColor = Mei.Gold)
            )
        }
    }
}
