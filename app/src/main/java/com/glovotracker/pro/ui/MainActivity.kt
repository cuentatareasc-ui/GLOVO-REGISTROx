package com.glovotracker.pro.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.glovotracker.pro.core.Permissions
import com.glovotracker.pro.floatingmap.FloatingMapService
import com.glovotracker.pro.floatingmap.FloatingTimersService
import com.glovotracker.pro.screenshots.ScreenCaptureService
import com.glovotracker.pro.tracking.TrackingService

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { GlovoTheme { Root() } }
    }

    @Composable
    private fun Root() {
        var tab by rememberSaveable { mutableStateOf(0) }
        var selected by rememberSaveable { mutableStateOf<String?>(null) }
        var pendingExport by remember { mutableStateOf<Pair<Boolean, Boolean>?>(null) }

        val locationLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            if (Permissions.hasLocation(this)) TrackingService.start(this)
            else toast("Se necesita el permiso de ubicación para el GPS")
        }
        val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
        val projectionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
            val data = r.data
            if (r.resultCode == RESULT_OK && data != null) ScreenCaptureService.start(this, r.resultCode, data)
            else toast("Captura de pantalla no autorizada")
        }
        val csvLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
            val p = pendingExport
            if (uri != null && p != null) vm.export(uri, false, p.second) { ok -> toast(if (ok) "Exportado" else "Error al exportar") }
        }
        val xlsxLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.CreateDocument("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")
        ) { uri ->
            val p = pendingExport
            if (uri != null && p != null) vm.export(uri, true, p.second) { ok -> toast(if (ok) "Exportado" else "Error al exportar") }
        }

        val actions = Actions(
            startTracking = {
                if (Build.VERSION.SDK_INT >= 33 && !Permissions.hasNotifications(this)) notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                if (Permissions.hasLocation(this)) TrackingService.start(this)
                else locationLauncher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
                // La ventana flotante de cronómetros se abre con la jornada si ya se concedió la superposición.
                if (Permissions.canOverlay(this)) FloatingTimersService.start(this)
            },
            stopTracking = {
                TrackingService.stop(this)
                FloatingTimersService.stop(this)
            },
            requestNotifications = {
                if (Build.VERSION.SDK_INT >= 33) notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            },
            toggleOverlay = { on ->
                if (!on) FloatingMapService.stop(this)
                else if (Permissions.canOverlay(this)) FloatingMapService.start(this)
                else openOverlaySettings()
            },
            toggleTimers = { on ->
                if (!on) FloatingTimersService.stop(this)
                else if (Permissions.canOverlay(this)) FloatingTimersService.start(this)
                else openOverlaySettings()
            },
            openOverlaySettings = { openOverlaySettings() },
            openAccessibility = { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) },
            openNotificationAccess = { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) },
            toggleCapture = { on ->
                if (!on) ScreenCaptureService.stop(this)
                else projectionLauncher.launch(getSystemService(MediaProjectionManager::class.java).createScreenCaptureIntent())
            },
            requestLocation = {
                locationLauncher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
            },
            exportCsv = { personal ->
                pendingExport = false to personal
                csvLauncher.launch("glovo_tracker_pedidos.csv")
            },
            exportXlsx = { personal ->
                pendingExport = true to personal
                xlsxLauncher.launch("glovo_tracker_pedidos.xlsx")
            }
        )

        Scaffold(
            bottomBar = {
                NavigationBar {
                    val items = listOf("Panel" to Icons.Default.Home, "Mapa" to Icons.Default.LocationOn, "Historial" to Icons.Default.Menu,
                        "Estadísticas" to Icons.Default.Info, "Ajustes" to Icons.Default.Settings)
                    items.forEachIndexed { i, (label, icon) ->
                        NavigationBarItem(
                            selected = tab == i, onClick = { tab = i; if (i != 2) selected = null },
                            icon = { Icon(icon, contentDescription = label) }, label = { Text(label) }
                        )
                    }
                }
            }
        ) { pad ->
            val m = Modifier.padding(pad)
            when (tab) {
                0 -> DashboardScreen(vm, actions, m)
                1 -> RouteMapScreen(vm, m)
                2 -> {
                    val id = selected
                    if (id == null) HistoryScreen(vm, { selected = it }, m)
                    else OrderDetailScreen(vm, id, { selected = null }, m)
                }
                3 -> StatsScreen(vm, actions, m)
                else -> SettingsScreen(vm, actions, m)
            }
        }
    }

    private fun openOverlaySettings() {
        startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
    }

    private fun toast(t: String) = Toast.makeText(this as Context, t, Toast.LENGTH_LONG).show()
}

class Actions(
    val startTracking: () -> Unit,
    val stopTracking: () -> Unit,
    val requestNotifications: () -> Unit,
    val toggleOverlay: (Boolean) -> Unit,
    val toggleTimers: (Boolean) -> Unit,
    val openOverlaySettings: () -> Unit,
    val openAccessibility: () -> Unit,
    val openNotificationAccess: () -> Unit,
    val toggleCapture: (Boolean) -> Unit,
    val requestLocation: () -> Unit,
    val exportCsv: (Boolean) -> Unit,
    val exportXlsx: (Boolean) -> Unit
)
