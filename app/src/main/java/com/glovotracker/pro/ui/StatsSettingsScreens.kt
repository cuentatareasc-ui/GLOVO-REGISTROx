package com.glovotracker.pro.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.platform.LocalContext
import com.glovotracker.pro.core.Formatters
import com.glovotracker.pro.core.Permissions
import com.glovotracker.pro.core.TimerKind

@Composable
fun StatsScreen(vm: MainViewModel, actions: Actions, modifier: Modifier = Modifier) {
    val (s, days) = vm.stats.collectAsStateWithLifecycle().value
    var personal by remember { mutableStateOf(false) }
    LazyColumn(modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        item { SectionTitle("Estadísticas") }
        item {
            InfoCard {
                Text("Pedidos realizados: ${s.orders}")
                Text("Tiempo total trabajado: " + Formatters.hms(s.workedMs))
                Text("Tiempo medio por pedido: " + Formatters.mmss(s.avgOrderMs))
                Text("Media de recogida: " + Formatters.mmss(s.avgPickupMs))
                Text("Media desplazamiento al restaurante: " + Formatters.mmss(s.avgToRestMs))
                Text("Media desplazamiento al cliente: " + Formatters.mmss(s.avgToCustMs))
                Text("Media de entrega: " + Formatters.mmss(s.avgDeliveryMs))
                Text(String.format("Kilómetros recorridos: %.2f", s.km))
                Text("Tiempo detenido: " + Formatters.hms(s.stoppedMs))
            }
        }
        item {
            SectionTitle("Porcentaje de tiempo por fase")
            InfoCard {
                BarChart(TimerKind.values().map { "${it.number}. ${it.label}".take(24) + String.format(" %.0f%%", s.phasePct[it] ?: 0.0) to (s.phasePct[it] ?: 0.0).toFloat() })
            }
        }
        item {
            SectionTitle("Comparativa entre jornadas (pedidos)")
            InfoCard { BarChart(days.take(14).reversed().map { it.day.toString() to it.orders.toFloat() }) }
            SectionTitle("Comparativa entre jornadas (km)")
            InfoCard { BarChart(days.take(14).reversed().map { it.day.toString() to it.km.toFloat() }) }
        }
        items(days) { d ->
            Text("${d.day}: ${d.orders} pedidos · ${Formatters.hms(d.workedMs)} · ${String.format("%.1f", d.km)} km · media ${Formatters.mmss(d.avgOrderMs)}",
                style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 2.dp))
        }
        item {
            SectionTitle("Exportar (voluntario)")
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = personal, onCheckedChange = { personal = it })
                Text("Incluir datos personales (cliente y direcciones)")
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { actions.exportCsv(personal) }) { Text("CSV") }
                Button(onClick = { actions.exportXlsx(personal) }) { Text("Excel (.xlsx)") }
            }
        }
    }
}

@Composable
fun SettingsScreen(vm: MainViewModel, actions: Actions, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { tick++ }
    val overlayOn by vm.overlayOn.collectAsStateWithLifecycle()
    val timersOn by vm.timersOn.collectAsStateWithLifecycle()
    var autoPhases by remember { mutableStateOf(vm.settings.autoPhases) }
    val captureOn by vm.captureOn.collectAsStateWithLifecycle()
    var ocr by remember { mutableStateOf(vm.settings.ocrEnabled) }
    var retention by remember { mutableIntStateOf(vm.settings.retentionDays) }
    var confirmWipe by remember { mutableStateOf(false) }

    val perms = remember(tick) {
        booleanArrayOf(
            Permissions.hasLocation(ctx), Permissions.hasNotifications(ctx), Permissions.canOverlay(ctx),
            Permissions.accessibilityEnabled(ctx), Permissions.notificationListenerEnabled(ctx)
        )
    }
    val loc = perms[0]
    val notif = perms[1]
    val overlay = perms[2]
    val acc = perms[3]
    val nl = perms[4]

    LazyColumn(modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        item { SectionTitle("Permisos") }
        item { PermRow("Ubicación (GPS)", loc, "Conceder", actions.requestLocation) }
        item { PermRow("Notificaciones", notif, "Conceder", actions.requestNotifications) }
        item { PermRow("Superposición (minimapa)", overlay, "Abrir ajustes", actions.openOverlaySettings) }
        item { PermRow("Accesibilidad (lectura de Glovo)", acc, "Abrir ajustes", actions.openAccessibility) }
        item { PermRow("Acceso a notificaciones", nl, "Abrir ajustes", actions.openNotificationAccess) }
        item { SectionTitle("Funciones") }
        item {
            ToggleRow("Cronómetros flotantes (ventana pequeña)", timersOn) { actions.toggleTimers(it) }
            ToggleRow("Fases automáticas por GPS (restaurante / cliente)", autoPhases) { autoPhases = it; vm.setAutoPhases(it) }
            ToggleRow("Minimapa flotante", overlayOn) { actions.toggleOverlay(it) }
            ToggleRow("Capturas de pantalla (MediaProjection)", captureOn) { actions.toggleCapture(it) }
            ToggleRow("OCR de pantalla (requiere capturas y accesibilidad)", ocr) { ocr = it; vm.settings.ocrEnabled = it }
        }
        item {
            SectionTitle("Privacidad")
            Text("Los datos se guardan solo en este dispositivo. Cliente y direcciones se cifran con Android Keystore.", style = MaterialTheme.typography.bodySmall)
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
                Text("Conservar datos: $retention días", modifier = Modifier.weight(1f))
                OutlinedButton(onClick = { retention = (retention - 30).coerceAtLeast(7); vm.settings.retentionDays = retention }) { Text("-30") }
                OutlinedButton(onClick = { retention = (retention + 30).coerceAtMost(3650); vm.settings.retentionDays = retention }, modifier = Modifier.padding(start = 8.dp)) { Text("+30") }
            }
            OutlinedButton(onClick = { confirmWipe = true }, modifier = Modifier.padding(top = 8.dp)) { Text("Borrar todos los datos") }
        }
    }
    if (confirmWipe) {
        AlertDialog(
            onDismissRequest = { confirmWipe = false },
            title = { Text("¿Borrar todos los datos?") },
            text = { Text("Se eliminarán pedidos, recorridos, jornadas y capturas. No se puede deshacer.") },
            confirmButton = { TextButton(onClick = { vm.deleteAll(); confirmWipe = false }) { Text("Borrar") } },
            dismissButton = { TextButton(onClick = { confirmWipe = false }) { Text("Cancelar") } }
        )
    }
}

@Composable
private fun PermRow(label: String, ok: Boolean, action: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text((if (ok) "✓ " else "✗ ") + label, modifier = Modifier.weight(1f))
        if (!ok) OutlinedButton(onClick = onClick) { Text(action) }
    }
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
