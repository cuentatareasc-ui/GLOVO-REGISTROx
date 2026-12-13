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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.glovotracker.pro.core.Formatters
import com.glovotracker.pro.core.MotionState
import com.glovotracker.pro.core.OrderState
import com.glovotracker.pro.core.TimerKind
import com.glovotracker.pro.core.TimerStatus
import com.glovotracker.pro.orders.OrderStateMachine
import com.glovotracker.pro.timers.OrderTimers

@Composable
fun DashboardScreen(vm: MainViewModel, actions: Actions, modifier: Modifier = Modifier) {
    val order by vm.order.collectAsStateWithLifecycle()
    val last by vm.lastCompleted.collectAsStateWithLifecycle()
    val gps by vm.gps.collectAsStateWithLifecycle()
    val shift by vm.shift.collectAsStateWithLifecycle()
    val suggestion by vm.suggestion.collectAsStateWithLifecycle()
    val tracking by vm.trackingOn.collectAsStateWithLifecycle()
    val now by vm.now.collectAsStateWithLifecycle()
    val orders by vm.orders.collectAsStateWithLifecycle()

    var showStates by remember { mutableStateOf(false) }
    var showIncident by remember { mutableStateOf(false) }
    var confirmDiscard by remember { mutableStateOf(false) }

    val state = order?.state ?: OrderState.SIN_PEDIDO
    val timers = order?.timers ?: if (state == OrderState.SIN_PEDIDO) (last?.timers ?: OrderTimers()) else OrderTimers()
    val sh = shift
    val shiftOrders = orders.filter { it.completedAt != null && sh != null && it.shiftId == sh.id }
    val avgMs = if (shiftOrders.isEmpty()) 0L else shiftOrders.sumOf { it.timers.totalMs(it.completedAt!!) } / shiftOrders.size

    LazyColumn(modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        item {
            SectionTitle("Glovo Tracker Pro")
            InfoCard {
                val fixAge = if (gps.hasFix) (now - gps.lastFixTs) / 1000 else -1
                val gpsText = when {
                    !tracking -> "GPS detenido"
                    !gps.hasFix -> "Buscando señal GPS…"
                    fixAge > 15 -> "Señal GPS perdida hace ${fixAge}s"
                    gps.motion == MotionState.STOPPED -> "GPS activo · DETENIDO"
                    else -> "GPS activo · EN MOVIMIENTO"
                }
                Text(gpsText, style = MaterialTheme.typography.titleSmall)
                Text(
                    String.format("%.1f km/h (media %.1f · máx %.1f) · %.2f km · precisión %.0f m",
                        gps.speedKmh, gps.avgKmh, gps.maxKmh, gps.distanceKm, gps.accuracyM)
                )
                Text("Jornada: " + (if (sh != null) Formatters.hms(now - sh.startMs) else "sin iniciar") +
                    " · Pedidos: ${shiftOrders.size} · Media: " + Formatters.mmss(avgMs))
                Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (tracking) OutlinedButton(onClick = actions.stopTracking) { Text("Detener GPS") }
                    else Button(onClick = actions.startTracking) { Text("Iniciar jornada y GPS") }
                }
            }
        }
        item {
            InfoCard {
                Text("Estado del pedido", style = MaterialTheme.typography.labelMedium)
                Text(state.label, style = MaterialTheme.typography.headlineSmall)
                if (order != null) Text("Tiempo total del pedido: " + Formatters.hms(timers.totalMs(now)))
                Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (order == null) Button(onClick = vm::manualStart) { Text("Nuevo pedido") }
                    else {
                        val next = OrderStateMachine.next(state)
                        if (next != null) Button(onClick = vm::manualNext) { Text("Siguiente fase") }
                        OutlinedButton(onClick = { showStates = true }) { Text("Corregir estado") }
                    }
                }
                if (order != null) {
                    Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = { showIncident = true }) { Text("Incidencia") }
                        TextButton(onClick = vm::extraShot) { Text("Captura extra") }
                        TextButton(onClick = { confirmDiscard = true }) { Text("Descartar") }
                    }
                }
            }
        }
        suggestion?.let { s ->
            item {
                InfoCard {
                    Text("¿${s.target.label}?", style = MaterialTheme.typography.titleSmall)
                    Text("Detectado por: " + s.sources.joinToString(", ") + " (una sola señal no confirma la fase automáticamente)")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
                        Button(onClick = vm::acceptSuggestion) { Text("Confirmar") }
                        OutlinedButton(onClick = vm::dismissSuggestion) { Text("Ignorar") }
                    }
                }
            }
        }
        item { SectionTitle("Cronómetros") }
        items(TimerKind.values().toList()) { k ->
            TimerCard(k, timers[k], now) {
                if (order != null) {
                    when (timers[k].status()) {
                        TimerStatus.ACTIVE -> TextButton(onClick = { vm.pause(k) }) { Text("Pausar") }
                        TimerStatus.PAUSED -> TextButton(onClick = { vm.resume(k) }) { Text("Reanudar") }
                        else -> {}
                    }
                }
            }
        }
        item { androidx.compose.foundation.layout.Spacer(Modifier.padding(16.dp)) }
    }

    if (showStates) {
        AlertDialog(
            onDismissRequest = { showStates = false },
            confirmButton = { TextButton(onClick = { showStates = false }) { Text("Cerrar") } },
            title = { Text("Corregir estado") },
            text = {
                androidx.compose.foundation.layout.Column {
                    OrderStateMachine.reachable(state).forEach { s ->
                        TextButton(onClick = { vm.setState(s); showStates = false }) { Text(s.label) }
                    }
                }
            }
        )
    }
    if (showIncident) {
        var text by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showIncident = false },
            confirmButton = { TextButton(onClick = { if (text.isNotBlank()) vm.incident(text); showIncident = false }) { Text("Guardar") } },
            dismissButton = { TextButton(onClick = { showIncident = false }) { Text("Cancelar") } },
            title = { Text("Registrar incidencia") },
            text = { OutlinedTextField(value = text, onValueChange = { text = it }, label = { Text("Descripción") }) }
        )
    }
    if (confirmDiscard) {
        AlertDialog(
            onDismissRequest = { confirmDiscard = false },
            confirmButton = { TextButton(onClick = { vm.discardActive(); confirmDiscard = false }) { Text("Descartar") } },
            dismissButton = { TextButton(onClick = { confirmDiscard = false }) { Text("Cancelar") } },
            title = { Text("¿Descartar el pedido activo?") },
            text = { Text("Se borrará su expediente (útil si fue una detección errónea).") }
        )
    }
}
