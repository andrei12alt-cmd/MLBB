package com.teahack.mlbb

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.Leaderboard
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.teahack.mlbb.models.Hero
import com.teahack.mlbb.scanner.CaptureService
import com.teahack.mlbb.ui.screens.DashboardScreen
import com.teahack.mlbb.ui.screens.HeroDetailScreen
import com.teahack.mlbb.ui.screens.HeroesScreen
import com.teahack.mlbb.ui.screens.ScannerScreen
import com.teahack.mlbb.ui.theme.Mei
import com.teahack.mlbb.ui.theme.MeiHubTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent { MeiHubTheme { MeiHubApp() } }
    }
}

private enum class Tab(val label: String, val icon: ImageVector) {
    DRAFT("Draft", Icons.Filled.Dashboard), HEROES("Heroes", Icons.Filled.Leaderboard), SCANNER("Scanner", Icons.Filled.DocumentScanner)
}

@Composable
private fun MeiHubApp(vm: MeiHubViewModel = viewModel()) {
    val context = LocalContext.current
    var tab by rememberSaveable { mutableStateOf(Tab.DRAFT) }
    var openHero by remember { mutableStateOf<Hero?>(null) }
    val heroes by vm.heroes.collectAsState()
    val heroBackStack = remember { mutableStateListOf<String>() }
    BackHandler(enabled = openHero != null) {
        heroBackStack.removeLastOrNull()
        openHero = heroBackStack.lastOrNull()?.let { id -> heroes.firstOrNull { it.id == id } }
    }
    fun open(h: Hero) { heroBackStack.add(h.id); openHero = h }

    val projectionManager = remember { context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager }
    val captureLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            val service = Intent(context, CaptureService::class.java)
                .putExtra(CaptureService.EXTRA_RESULT_CODE, result.resultCode)
                .putExtra(CaptureService.EXTRA_DATA, result.data)
            ContextCompat.startForegroundService(context, service)
            vm.status.value = "Screen capture allowed • scanner starting"
        } else vm.status.value = "Screen capture permission denied"
    }
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        captureLauncher.launch(projectionManager.createScreenCaptureIntent())
    }
    val startScan = {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else captureLauncher.launch(projectionManager.createScreenCaptureIntent())
    }
    val stopScan = { context.stopService(Intent(context, CaptureService::class.java)); vm.status.value = "Scanner stopped" }

    Scaffold(
        containerColor = Mei.Black,
        bottomBar = {
            NavigationBar(containerColor = Mei.Panel) {
                Tab.entries.forEach { t ->
                    NavigationBarItem(
                        selected = tab == t && openHero == null,
                        onClick = { tab = t; openHero = null; heroBackStack.clear() },
                        icon = { Icon(t.icon, t.label) }, label = { Text(t.label) },
                        colors = NavigationBarItemDefaults.colors(selectedIconColor = Mei.Black, indicatorColor = Mei.Gold,
                            selectedTextColor = Mei.Gold, unselectedIconColor = Mei.Muted, unselectedTextColor = Mei.Muted)
                    )
                }
            }
        }
    ) { padding ->
        Box(Modifier.fillMaxSize().background(Mei.Black).padding(padding)) {
            val h = openHero
            when {
                h != null -> HeroDetailScreen(h, vm, onBack = {
                    heroBackStack.removeLastOrNull()
                    openHero = heroBackStack.lastOrNull()?.let { id -> heroes.firstOrNull { it.id == id } }
                }, onOpen = ::open)
                tab == Tab.DRAFT -> DashboardScreen(vm, onOpenHero = ::open)
                tab == Tab.HEROES -> HeroesScreen(heroes, onOpen = ::open)
                tab == Tab.SCANNER -> ScannerScreen(vm, onStart = startScan, onStop = { stopScan() })
            }
        }
    }
}
