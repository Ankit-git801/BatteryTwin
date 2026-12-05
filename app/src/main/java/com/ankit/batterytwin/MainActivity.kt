package com.ankit.batterytwin

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.ankit.batterytwin.monitor.TwinMonitorService
import com.ankit.batterytwin.ui.Permissions
import com.ankit.batterytwin.ui.TwinViewModel
import com.ankit.batterytwin.ui.screens.InsightsScreen
import com.ankit.batterytwin.ui.screens.MissionScreen
import com.ankit.batterytwin.ui.screens.OnboardingScreen
import com.ankit.batterytwin.ui.screens.PlanScreen
import com.ankit.batterytwin.ui.screens.SettingsScreen
import com.ankit.batterytwin.ui.screens.TwinScreen
import com.ankit.batterytwin.ui.theme.BatteryTwinTheme
import com.ankit.batterytwin.ui.theme.Tw

class MainActivity : ComponentActivity() {
    private val vm: TwinViewModel by viewModels()
    private val resumeTick = mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { BatteryTwinTheme { Root(vm, resumeTick.intValue) } }
    }

    override fun onResume() {
        super.onResume()
        resumeTick.intValue++
        vm.refreshModel()
        if (vm.settings.value.monitoring && vm.settings.value.onboarded) TwinMonitorService.start(this)
    }
}

private data class Tab(val route: String, val label: String, val icon: ImageVector)

private val tabs = listOf(
    Tab("twin", "Twin", Icons.Rounded.BatteryChargingFull),
    Tab("plan", "Plan", Icons.Rounded.Route),
    Tab("insights", "Insights", Icons.Rounded.Insights),
    Tab("settings", "Settings", Icons.Rounded.Settings),
)

@Composable
private fun Root(vm: TwinViewModel, resumeTick: Int) {
    val settings by vm.settings.collectAsState()
    val ctx = LocalContext.current
    val notif = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        TwinMonitorService.start(ctx)
    }
    if (!settings.onboarded) {
        Scaffold(containerColor = Tw.bg) { pad ->
            androidx.compose.foundation.layout.Box(Modifier.padding(pad)) {
                OnboardingScreen {
                    vm.updateSettings { it.copy(onboarded = true, monitoring = true) }
                    if (Build.VERSION.SDK_INT >= 33) notif.launch(Manifest.permission.POST_NOTIFICATIONS) else TwinMonitorService.start(ctx)
                }
            }
        }
        return
    }

    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route
    val needsPerms = remember(resumeTick) { Permissions.missingEssential(ctx) }
    fun go(r: String) = nav.navigate(r) {
        popUpTo(nav.graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }

    Scaffold(
        containerColor = Tw.bg,
        bottomBar = {
            NavigationBar(containerColor = Tw.surface) {
                tabs.forEach { t ->
                    NavigationBarItem(
                        selected = route == t.route,
                        onClick = { go(t.route) },
                        icon = { Icon(t.icon, t.label) },
                        label = { Text(t.label) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = Tw.green, selectedTextColor = Tw.green,
                            indicatorColor = Tw.green.copy(alpha = 0.14f),
                            unselectedIconColor = Tw.muted, unselectedTextColor = Tw.muted,
                        ),
                    )
                }
            }
        },
    ) { pad ->
        NavHost(nav, startDestination = "twin", modifier = Modifier.fillMaxSize().padding(pad)) {
            composable("twin") {
                TwinScreen(vm, onPlan = { go("plan") }, onMission = { nav.navigate("mission") },
                    onPermissions = { go("settings") }, needsPermissions = needsPerms)
            }
            composable("plan") { PlanScreen(vm, onMissionStarted = { nav.navigate("mission") }) }
            composable("insights") { InsightsScreen(vm) }
            composable("settings") { SettingsScreen(vm, resumeTick) }
            composable("mission") {
                MissionScreen(vm, onBack = { nav.popBackStack() }, onReplan = { go("plan") })
            }
        }
    }
}
