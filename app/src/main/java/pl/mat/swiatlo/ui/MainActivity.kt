package pl.mat.swiatlo.ui

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import pl.mat.swiatlo.tile.LockControlService
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import pl.mat.swiatlo.SwiatloApp
import pl.mat.swiatlo.data.Zone
import pl.mat.swiatlo.ui.screens.DevicesScreen
import pl.mat.swiatlo.ui.screens.RoomScreen
import pl.mat.swiatlo.ui.screens.SceneEditorScreen
import pl.mat.swiatlo.ui.screens.ScenesScreen
import pl.mat.swiatlo.ui.screens.SettingsScreen
import pl.mat.swiatlo.ui.screens.ZoneScreen

private data class Tab(val route: String, val label: String, val icon: ImageVector)

private val TABS = listOf(
    Tab("room", "Pokój", Icons.Filled.Lightbulb),
    Tab("scenes", "Sceny", Icons.Filled.Palette),
    Tab("devices", "Urządzenia", Icons.Filled.Devices),
    Tab("settings", "Ustawienia", Icons.Filled.Settings),
)

class MainActivity : ComponentActivity() {
    private val app get() = application as SwiatloApp
    private var askedNotifications = false

    private val notifPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) LockControlService.start(this)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent { SwiatloTheme { AppRoot(app) } }
    }

    override fun onStart() {
        super.onStart()
        app.repo.onForeground()
        lifecycleScope.launch { ensureLockControls() }
    }

    /** Uruchamia powiadomienie na ekranie blokady; za pierwszym razem prosi o zgodę na powiadomienia. */
    private suspend fun ensureLockControls() {
        if (!app.store.current().lockControls) return
        if (LockControlService.canNotify(this)) {
            LockControlService.start(this)
        } else if (!askedNotifications && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            askedNotifications = true
            notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) app.repo.onBackground()
    }
}

@Composable
private fun AppRoot(app: SwiatloApp) {
    val repo = app.repo
    val nav = rememberNavController()
    val backStack by nav.currentBackStackEntryAsState()
    val route = backStack?.destination?.route
    val snackbar = remember { SnackbarHostState() }
    val error by repo.lastError.collectAsStateWithLifecycle()
    LaunchedEffect(error) {
        error?.let {
            snackbar.showSnackbar(it)
            repo.clearError()
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            if (TABS.any { it.route == route }) {
                NavigationBar(containerColor = Palette.TabBar) {
                    TABS.forEach { tab ->
                        NavigationBarItem(
                            selected = route == tab.route,
                            onClick = { nav.switchTab(tab.route) },
                            icon = { Icon(tab.icon, contentDescription = null) },
                            label = { Text(tab.label) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = Palette.Bg,
                                indicatorColor = Palette.Text,
                                unselectedIconColor = Palette.Sub,
                                unselectedTextColor = Palette.Sub,
                                selectedTextColor = Palette.Text,
                            ),
                        )
                    }
                }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            NavHost(nav, startDestination = "room") {
                composable("room") {
                    RoomScreen(
                        repo,
                        onOpenZone = { nav.navigate("zone/${it.key}") },
                        onAddScene = { nav.navigate("scene/new") },
                    )
                }
                composable("scenes") {
                    ScenesScreen(repo, onAdd = { nav.navigate("scene/new") }, onEdit = { nav.navigate("scene/$it") })
                }
                composable("devices") { DevicesScreen(repo) }
                composable("settings") { SettingsScreen(repo, app.store) }
                composable("zone/{key}") { entry ->
                    val zone = Zone.fromKey(entry.arguments?.getString("key") ?: "") ?: Zone.BIURKO
                    ZoneScreen(repo, zone, onBack = { nav.popBackStack() })
                }
                composable("scene/{id}") { entry ->
                    val id = entry.arguments?.getString("id")?.takeIf { it != "new" }
                    SceneEditorScreen(repo, id, onDone = { nav.popBackStack() })
                }
            }
        }
    }
}

private fun NavHostController.switchTab(route: String) {
    navigate(route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}
