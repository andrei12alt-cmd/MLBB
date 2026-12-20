package com.projectmei.meihub

import android.app.Activity
import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.Brush
import coil.compose.AsyncImage
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.core.content.ContextCompat
import com.projectmei.meihub.models.Hero
import com.projectmei.meihub.database.AppDatabase
import com.projectmei.meihub.repository.HeroRepository
import com.projectmei.meihub.analysis.DraftAnalyzer
import com.projectmei.meihub.scanner.CaptureService
import com.projectmei.meihub.FloatingWindowService
import kotlinx.coroutines.launch

private val Black = Color(0xFF080A0F)
private val Neon: Color = Color(0xFFD6B15E)
private val DarkGreen = Color(0xFF171A22)
private val EnemyRed = Color(0xFFFF647C)
private val Muted = Color(0xFF9AA3B2)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val repository = HeroRepository(AppDatabase.get(this).heroDao())
        setContent { MaterialTheme(colorScheme = darkColorScheme(background=Black, surface=DarkGreen, primary=Neon, onPrimary=Black, onBackground=Color.White, onSurface=Color.White)) {
            DraftApp(repository, this)
        } }
    }
}

@Composable
private fun DraftApp(repository: HeroRepository, context: Context) {
    val scope = rememberCoroutineScope()
    var heroes by remember { mutableStateOf(emptyList<Hero>()) }
    var ally by remember { mutableStateOf(List<Hero?>(5) { null }) }
    var enemy by remember { mutableStateOf(List<Hero?>(5) { null }) }
    var selecting by remember { mutableStateOf(true) }
    var selectedSlot by remember { mutableIntStateOf(0) }
    var query by remember { mutableStateOf("") }
    var roleFilter by remember { mutableStateOf("ALL") }
    var side by remember { mutableStateOf("ALLY") }
    var showPicker by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("OFFLINE • LOCAL ANALYSIS") }
    var requestedScanMode by remember { mutableStateOf("DRAFT") }
    var floatingEnabled by remember { mutableStateOf(false) }
    var floatingServiceStarted by remember { mutableStateOf(false) }
    var activeTab by remember { mutableStateOf("HOME") }
    var undo by remember { mutableStateOf<Pair<List<Hero?>,List<Hero?>>?>(null) }
    LaunchedEffect(Unit) {
        repository.seedIfEmpty()
        repository.heroes.collect { heroes = it }
    }

    DisposableEffect(context, heroes) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                when (intent?.action) {
                    CaptureService.ACTION_HERO_DETECTED -> {
                        val hero = heroes.firstOrNull { it.id == intent.getStringExtra("hero_id") }
                        val detectedSide = intent.getStringExtra("side") ?: "ALLY"
                        if (hero != null) {
                            val slot = intent.getIntExtra("slot", -1)
                            val alreadyAdded = (ally + enemy).filterNotNull().any { it.id == hero.id }
                            if (!alreadyAdded && slot in 0..4) {
                                if (detectedSide == "ALLY" && ally[slot] == null) {
                                    ally = ally.toMutableList().also { it[slot] = hero }
                                    status = "CONFIRMED PICK • ${hero.name} → ALLY SLOT ${slot + 1}"
                                } else if (detectedSide == "ENEMY" && enemy[slot] == null) {
                                    enemy = enemy.toMutableList().also { it[slot] = hero }
                                    status = "CONFIRMED PICK • ${hero.name} → ENEMY SLOT ${slot + 1}"
                                }
                            }
                        } else status = "DETECTED HERO NOT IN LOCAL DATABASE"
                    }
                    CaptureService.ACTION_SCAN_STATUS -> status = intent.getStringExtra("status") ?: "SCANNER STATUS"
                }
            }
        }
        val filter = IntentFilter().apply {
            addAction(CaptureService.ACTION_HERO_DETECTED)
            addAction(CaptureService.ACTION_SCAN_STATUS)
        }
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        onDispose { context.unregisterReceiver(receiver) }
    }

    val analysis = remember(ally, enemy, heroes) {
        DraftAnalyzer.analyze(ally.filterNotNull(), enemy.filterNotNull(), heroes)
    }

    LaunchedEffect(floatingEnabled, floatingServiceStarted, analysis, status) {
        if (floatingEnabled) {
            val suggestions = analysis.recommendations.take(3).mapIndexed { index, rec ->
                "${index + 1}. ${rec.hero.name} • ${rec.explanation}"
            }.joinToString("\n")
            val body = "SCANNER • $status\n${analysis.advantagePercent}% estimated advantage\nTOP COUNTERS\n" +
                if (suggestions.isBlank()) "Add heroes in MeiHub to see suggestions." else suggestions
            val update = Intent(FloatingWindowService.ACTION_UPDATE)
                .setPackage(context.packageName)
                .putExtra(FloatingWindowService.EXTRA_TITLE, "MEIHUB • LIVE DRAFT")
                .putExtra(FloatingWindowService.EXTRA_BODY, body)
            if (floatingServiceStarted) context.sendBroadcast(update)
            else {
                context.startService(update.setClass(context, FloatingWindowService::class.java))
                floatingServiceStarted = true
            }
        }
    }
    val projectionManager = remember { context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager }
    val captureLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            val service = Intent(context, CaptureService::class.java)
                .putExtra("resultCode", result.resultCode)
                .putExtra("data", result.data)
                .putExtra("scan_mode", requestedScanMode)
            if (requestedScanMode == "DRAFT") {
                service.putStringArrayListExtra("hero_ids", ArrayList(heroes.map { it.id }))
                service.putStringArrayListExtra("hero_names", ArrayList(heroes.map { it.name }))
            }
            ContextCompat.startForegroundService(context, service)
            status = "CAPTURE PERMISSION GRANTED • STARTING SCANNER"
        } else status = "SCREEN CAPTURE PERMISSION DENIED"
    }
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        captureLauncher.launch(projectionManager.createScreenCaptureIntent())
    }
    val requestCapture: (String) -> Unit = { mode ->
        context.stopService(Intent(context, CaptureService::class.java))
        requestedScanMode = mode
        status = if (mode == "DRAFT") "PREPARING DRAFT SCANNER…" else "PREPARING LIVE HUD SCANNER…"
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            captureLauncher.launch(projectionManager.createScreenCaptureIntent())
        }
    }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)
            .background(Color(0xFF171A22), RoundedCornerShape(18.dp))
            .border(1.dp, Color(0xFF51452B), RoundedCornerShape(18.dp))
            .padding(5.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        listOf("HOME", "AI COACH").forEach { tab ->
            val selected = activeTab == tab
            Box(
                Modifier.weight(1f)
                    .background(if (selected) Neon else Color.Transparent, RoundedCornerShape(13.dp))
                    .clickable { activeTab = tab }
                    .padding(vertical = 12.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(tab, color = if (selected) Black else Muted, fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.labelLarge)
            }
        }
    }
    if (activeTab == "HOME") {
    Column(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF11141C), Black))).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement=Arrangement.spacedBy(14.dp)) {
        Column(
            Modifier.fillMaxWidth()
                .background(Brush.linearGradient(listOf(Color(0xFF29251D), Color(0xFF171A22))), RoundedCornerShape(22.dp))
                .border(1.dp, Color(0xFF51452B), RoundedCornerShape(22.dp))
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            Text("MEIHUB", color=Neon, style=MaterialTheme.typography.headlineMedium, fontWeight=FontWeight.Black)
            Text("MLBB DRAFT COMPANION", color=Color.White, style=MaterialTheme.typography.labelLarge, fontWeight=FontWeight.Bold)
            Text("SCANNER STATUS", color=Neon, style=MaterialTheme.typography.labelSmall, fontWeight=FontWeight.Bold)
            Text(status, color=Muted, style=MaterialTheme.typography.labelSmall)
        }
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            Button(onClick={ side="ALLY"; showPicker=true }, modifier=Modifier.weight(1f)) { Text("+ YOUR PICK") }
            Button(onClick={ side="ENEMY"; showPicker=true }, modifier=Modifier.weight(1f), colors=ButtonDefaults.buttonColors(containerColor=EnemyRed)) { Text("+ ENEMY") }
        }
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick={ undo?.let { ally=it.first; enemy=it.second; undo=null } }, modifier=Modifier.weight(1f)) { Text("UNDO") }
            OutlinedButton(onClick={ ally=List(5){null}; enemy=List(5){null}; status="DRAFT RESET" }, modifier=Modifier.weight(1f)) { Text("RESET") }
        }
        Text("YOUR TEAM  ${ally.count { it!=null }}/5", color=Neon, fontWeight=FontWeight.Bold)
        TeamSlots(ally, false) { slot -> selectedSlot=slot; side="ALLY"; showPicker=true }
        Text("ENEMY TEAM  ${enemy.count { it!=null }}/5", color=EnemyRed, fontWeight=FontWeight.Bold)
        TeamSlots(enemy, true) { slot -> selectedSlot=slot; side="ENEMY"; showPicker=true }
        Card(
            modifier = Modifier.fillMaxWidth().border(1.dp, Color(0xFF51452B), RoundedCornerShape(18.dp)),
            shape = RoundedCornerShape(18.dp),
            colors=CardDefaults.cardColors(containerColor=DarkGreen)
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement=Arrangement.spacedBy(7.dp)) {
                Text("DRAFT ADVANTAGE", color=Neon, fontWeight=FontWeight.Bold, style=MaterialTheme.typography.labelLarge)
                Text("${analysis.advantagePercent}%", style=MaterialTheme.typography.displaySmall, color=Color.White, fontWeight=FontWeight.Black)
                Text("HEURISTIC ESTIMATE", color=Muted, style=MaterialTheme.typography.labelSmall)
                Text(analysis.summary, color=Color.LightGray, style=MaterialTheme.typography.bodyMedium)
            }
        }
        Text("TOP COUNTER PICKS", color=Neon, fontWeight=FontWeight.Bold, style=MaterialTheme.typography.titleMedium)
        analysis.recommendations.forEach { rec ->
            Row(Modifier.fillMaxWidth().background(DarkGreen, RoundedCornerShape(14.dp)).border(1.dp, Color(0xFF292E39), RoundedCornerShape(14.dp)).padding(13.dp), horizontalArrangement=Arrangement.SpaceBetween) {
                Column(Modifier.weight(1f)) {
                    Text("${rec.hero.name} • ${rec.hero.roles}", color=Color.White, fontWeight=FontWeight.Bold)
                    Text(rec.explanation, color=Color.LightGray, style=MaterialTheme.typography.bodySmall)
                }
                Text("${rec.score}", color=Neon, fontWeight=FontWeight.Bold)
            }
        }
        Spacer(Modifier.height(4.dp))
        Button(
            onClick = {
                scope.launch {
                    status = "CONNECTING TO ONLINE HERO DATABASE…"
                    runCatching { repository.syncOnline() }
                        .onSuccess { count -> status = "ONLINE SYNC COMPLETE • $count HEROES CACHED OFFLINE" }
                        .onFailure { error -> status = "SYNC FAILED • ${error.message ?: "NETWORK ERROR"} • USING LOCAL CACHE" }
                }
            },
            modifier = Modifier.fillMaxWidth()
        ) { Text("↻ SYNC HERO DATA ONLINE") }
        Text("Source: MLBBDex / Mobile Legends Wiki • CC BY-SA • cached locally", color=Color.LightGray, style=MaterialTheme.typography.labelSmall)
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            Button(onClick={ requestCapture("DRAFT") }, modifier=Modifier.weight(1f)) { Text("DRAFT SCAN") }
            OutlinedButton(onClick={ context.stopService(Intent(context, CaptureService::class.java)); status="SCANNER STOPPED" }, modifier=Modifier.weight(1f)) { Text("STOP SCAN") }
        }
        Button(
            onClick = { requestCapture("HUD") },
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = Neon, contentColor = Black)
        ) { Text("START LIVE HUD SCANNER") }
        Button(
            onClick = {
                if (floatingEnabled) {
                    context.stopService(Intent(context, FloatingWindowService::class.java))
                    floatingServiceStarted = false
                    floatingEnabled = false
                } else if (Settings.canDrawOverlays(context)) {
                    floatingEnabled = true
                } else {
                    status = "ALLOW DISPLAY OVER OTHER APPS, THEN TAP FLOATING WINDOW AGAIN"
                    context.startActivity(
                        Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))
                    )
                }
            },
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = if (floatingEnabled) EnemyRed else Neon, contentColor = Black)
        ) { Text(if (floatingEnabled) "HIDE FLOATING WINDOW" else "ENABLE FLOATING SUGGESTIONS") }
    }
    } else {
        Column(
            Modifier.fillMaxSize()
                .background(Brush.verticalGradient(listOf(Color(0xFF11141C), Black)))
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Column(
                Modifier.fillMaxWidth()
                    .background(Brush.linearGradient(listOf(Color(0xFF29251D), Color(0xFF171A22))), RoundedCornerShape(22.dp))
                    .border(1.dp, Color(0xFF51452B), RoundedCornerShape(22.dp))
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("AI COACH", color = Neon, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Black)
                Text("LIVE GAMEPLAY COMPANION", color = Color.White, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                Text("Uses information visible on your screen. Start the HUD scanner to provide live game context.", color = Muted, style = MaterialTheme.typography.bodySmall)
            }
            Card(
                Modifier.fillMaxWidth().border(1.dp, Color(0xFF51452B), RoundedCornerShape(18.dp)),
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = DarkGreen)
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("SCANNER CONNECTION", color = Neon, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
                    Text(status, color = Color.White, style = MaterialTheme.typography.bodyMedium)
                    Text("The coach can only interpret details that the scanner can read reliably.", color = Muted, style = MaterialTheme.typography.bodySmall)
                    Button(onClick = { requestCapture("HUD") }, modifier = Modifier.fillMaxWidth()) {
                        Text("START LIVE HUD SCANNER")
                    }
                    OutlinedButton(
                        onClick = { context.stopService(Intent(context, CaptureService::class.java)); status = "SCANNER STOPPED" },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("STOP SCANNER") }
                }
            }
            Text("COACHING CHECKLIST", color = Neon, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
            listOf(
                "Check the minimap before moving into an unwarded area.",
                "Avoid starting major objectives when nearby enemies are unaccounted for.",
                "Compare team gold and item timings before forcing a fight.",
                "After winning a fight, look for a safe objective or turret rather than chasing."
            ).forEachIndexed { index, tip ->
                Row(
                    Modifier.fillMaxWidth()
                        .background(DarkGreen, RoundedCornerShape(14.dp))
                        .border(1.dp, Color(0xFF292E39), RoundedCornerShape(14.dp))
                        .padding(14.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("0${index + 1}", color = Neon, fontWeight = FontWeight.Black)
                    Text(tip, color = Color.LightGray, style = MaterialTheme.typography.bodyMedium)
                }
            }
            Text("These are general reminders, not live AI judgments. Live recommendations will depend on reliable scanner readings.", color = Muted, style = MaterialTheme.typography.labelSmall)
            Button(
                onClick = {
                    if (floatingEnabled) {
                        context.stopService(Intent(context, FloatingWindowService::class.java))
                        floatingServiceStarted = false
                        floatingEnabled = false
                    } else if (Settings.canDrawOverlays(context)) {
                        floatingEnabled = true
                    } else {
                        status = "ALLOW DISPLAY OVER OTHER APPS, THEN RETURN HERE"
                        context.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}")))
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = if (floatingEnabled) EnemyRed else Neon, contentColor = Black)
            ) { Text(if (floatingEnabled) "DISABLE FLOATING ASSISTANT" else "ENABLE FLOATING ASSISTANT") }
        }
    }
    if (showPicker) {
        val roleOptions = listOf("ALL", "Tank", "Fighter", "Assassin", "Mage", "Marksman", "Support")
        val filteredHeroes = heroes.filter { hero ->
            hero.name.contains(query, true) &&
            (roleFilter == "ALL" || hero.roles.contains(roleFilter, true))
        }
        AlertDialog(
            onDismissRequest = { showPicker = false },
            containerColor = Color(0xFF171A22),
            title = { Text("SELECT $side HERO", color = Color(0xFFD6B15E)) },
            text = {
                Column {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        label = { Text("Search hero") },
                        singleLine = true
                    )
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        roleOptions.forEach { role ->
                            FilterChip(
                                selected = roleFilter == role,
                                onClick = { roleFilter = role },
                                label = { Text(role) }
                            )
                        }
                    }
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(3),
                        modifier = Modifier.heightIn(max = 420.dp)
                    ) {
                        items(filteredHeroes, key = { it.id }) { hero ->
                            Card(
                                modifier = Modifier
                                    .padding(4.dp)
                                    .fillMaxWidth()
                                    .clickable {
                                        val allUsed = (ally + enemy).filterNotNull().map { it.id }.toSet()
                                        if (hero.id !in allUsed) {
                                            undo = ally to enemy
                                            if (side == "ALLY") ally = ally.toMutableList().also { it[selectedSlot] = hero }
                                            else enemy = enemy.toMutableList().also { it[selectedSlot] = hero }
                                        }
                                        query = ""
                                        roleFilter = "ALL"
                                        showPicker = false
                                    },
                                colors = CardDefaults.cardColors(containerColor = Color(0xFF211B10))
                            ) {
                                AsyncImage(
                                    model = hero.portraitUrl,
                                    contentDescription = hero.name,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxWidth().height(105.dp)
                                )
                                Text(
                                    hero.name,
                                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
                                    color = Color(0xFFD6B15E),
                                    style = MaterialTheme.typography.labelMedium
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showPicker = false }) { Text("CLOSE") }
            }
        )
    }
}

@Composable
private fun TeamSlots(team: List<Hero?>, enemy: Boolean, onSlot: (Int)->Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement=Arrangement.spacedBy(5.dp)) {
        repeat(5) { index ->
            Box(Modifier.weight(1f).height(48.dp).background(DarkGreen, RoundedCornerShape(6.dp)).clickable { onSlot(index) }.padding(4.dp), contentAlignment=Alignment.Center) {
                Text(team.getOrNull(index)?.name ?: "P${index+1}", color=if(enemy) EnemyRed else Neon, style=MaterialTheme.typography.labelSmall, fontWeight=FontWeight.Bold)
            }
        }
    }
}
