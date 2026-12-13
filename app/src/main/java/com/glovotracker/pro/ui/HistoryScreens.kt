package com.glovotracker.pro.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.glovotracker.pro.core.Formatters
import com.glovotracker.pro.core.TimerKind
import com.glovotracker.pro.database.OrderFile
import com.glovotracker.pro.orders.OrderHistory
import com.glovotracker.pro.screenshots.ScreenshotStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.ZoneId

@Composable
fun HistoryScreen(vm: MainViewModel, onOpen: (String) -> Unit, modifier: Modifier = Modifier) {
    val orders by vm.orders.collectAsStateWithLifecycle()
    val zone = ZoneId.systemDefault()
    val groups = OrderHistory.groupByDay(orders, zone)
    LazyColumn(modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        item { SectionTitle("Historial de pedidos") }
        if (groups.isEmpty()) item { Text("Todavía no hay pedidos registrados.") }
        groups.forEach { (day, list) ->
            item { Text(day.toString() + "  (${list.size})", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 10.dp)) }
            items(list) { o ->
                InfoCard {
                    Row(Modifier.fillMaxWidth().clickable { onOpen(o.id) }, horizontalArrangement = Arrangement.SpaceBetween) {
                        Text((o.restaurant ?: "Pedido") + " · " + Formatters.clock(o.createdAt, zone))
                        val end = o.completedAt
                        Text(if (end != null) Formatters.mmss(o.timers.totalMs(end)) else "en curso")
                    }
                    Text(String.format("%.2f km · %s", o.distanceM / 1000.0, o.state.label), style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

@Composable
fun OrderDetailScreen(vm: MainViewModel, id: String, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val order by vm.orderFlow(id).collectAsStateWithLifecycle(initialValue = null)
    val events by vm.eventsFlow(id).collectAsStateWithLifecycle(initialValue = emptyList())
    val shots by vm.shotsFlow(id).collectAsStateWithLifecycle(initialValue = emptyList())
    val zone = ZoneId.systemDefault()
    val now = System.currentTimeMillis()
    var editKind by remember { mutableStateOf<TimerKind?>(null) }
    var editDetails by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    val o: OrderFile? = order
    LazyColumn(modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        item { TextButton(onClick = onBack) { Text("← Volver al historial") } }
        if (o == null) { item { Text("Pedido no encontrado.") }; return@LazyColumn }
        item {
            InfoCard {
                Text(o.restaurant ?: "Pedido sin restaurante", style = MaterialTheme.typography.titleMedium)
                Text("Cliente: ${o.client ?: "-"}")
                Text("Recogida: ${o.pickupAddress ?: "-"}")
                Text("Entrega: ${o.deliveryAddress ?: "-"}")
                Text("Estado: ${o.state.label} · ${String.format("%.2f", o.distanceM / 1000.0)} km")
                Text("Total: " + Formatters.hms(o.timers.totalMs(o.completedAt ?: now)))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { editDetails = true }) { Text("Editar datos") }
                    OutlinedButton(onClick = { confirmDelete = true }) { Text("Eliminar") }
                }
            }
        }
        item { SectionTitle("Cronómetros") }
        items(TimerKind.values().toList()) { k ->
            val t = o.timers[k]
            TimerCard(k, t, o.completedAt ?: now) {
                TextButton(onClick = { editKind = k }) { Text("Corregir") }
            }
            if (t.origStartMs != t.startMs || t.origEndMs != t.endMs) {
                Text("Corregido manualmente (original: ${t.origStartMs?.let { Formatters.clock(it, zone) } ?: "-"} → ${t.origEndMs?.let { Formatters.clock(it, zone) } ?: "-"})",
                    style = MaterialTheme.typography.labelSmall)
            }
        }
        item { SectionTitle("Capturas") }
        if (shots.isEmpty()) item { Text("Sin capturas registradas.") }
        items(shots) { s ->
            InfoCard {
                Text("${s.kind} · ${Formatters.clock(s.ts, zone)} · ${s.status}")
                if (s.status == ScreenshotStatus.SAVED && s.path != null) Thumb(s.path)
                else Text("Sin imagen: ${s.note ?: "no disponible"}", style = MaterialTheme.typography.labelMedium)
                if (s.lat != null && s.lon != null) Text(String.format("GPS %.5f, %.5f", s.lat, s.lon), style = MaterialTheme.typography.labelSmall)
            }
        }
        item { SectionTitle("Acontecimientos") }
        items(events) { e ->
            Text("${Formatters.clock(e.ts, zone)}  ${e.type}  ${e.note ?: ""} ${if (e.source.isNotEmpty()) "[${e.source}]" else ""}",
                style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 2.dp))
        }
        item { androidx.compose.foundation.layout.Spacer(Modifier.height(24.dp)) }
    }

    val k = editKind
    if (k != null && o != null) {
        val t = o.timers[k]
        var s by remember(k) { mutableStateOf(t.startMs?.let { Formatters.clock(it, zone) } ?: "") }
        var e by remember(k) { mutableStateOf(t.endMs?.let { Formatters.clock(it, zone) } ?: "") }
        var reason by remember(k) { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { editKind = null },
            title = { Text("Corregir cronómetro ${k.number}") },
            text = {
                androidx.compose.foundation.layout.Column {
                    OutlinedTextField(value = s, onValueChange = { s = it }, label = { Text("Inicio HH:mm:ss") }, singleLine = true)
                    OutlinedTextField(value = e, onValueChange = { e = it }, label = { Text("Fin HH:mm:ss (vacío = sin fin)") }, singleLine = true)
                    OutlinedTextField(value = reason, onValueChange = { reason = it }, label = { Text("Motivo") })
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val ref = t.startMs ?: o.createdAt
                    val ns = Formatters.parseOnDateOf(ref, s, zone)
                    val ne = if (e.isBlank()) null else Formatters.parseOnDateOf(ref, e, zone)
                    if (ns != null) vm.correct(o.id, k, ns, ne, reason.ifBlank { "corrección manual" })
                    editKind = null
                }) { Text("Guardar") }
            },
            dismissButton = { TextButton(onClick = { editKind = null }) { Text("Cancelar") } }
        )
    }
    if (editDetails && o != null) {
        var r by remember { mutableStateOf(o.restaurant ?: "") }
        var c by remember { mutableStateOf(o.client ?: "") }
        var p by remember { mutableStateOf(o.pickupAddress ?: "") }
        var d by remember { mutableStateOf(o.deliveryAddress ?: "") }
        AlertDialog(
            onDismissRequest = { editDetails = false },
            title = { Text("Datos del pedido") },
            text = {
                androidx.compose.foundation.layout.Column {
                    OutlinedTextField(r, { r = it }, label = { Text("Restaurante") }, singleLine = true)
                    OutlinedTextField(c, { c = it }, label = { Text("Cliente (se guarda cifrado)") }, singleLine = true)
                    OutlinedTextField(p, { p = it }, label = { Text("Dirección de recogida") }, singleLine = true)
                    OutlinedTextField(d, { d = it }, label = { Text("Dirección de entrega") }, singleLine = true)
                }
            },
            confirmButton = { TextButton(onClick = { vm.details(o.id, r, c, p, d); editDetails = false }) { Text("Guardar") } },
            dismissButton = { TextButton(onClick = { editDetails = false }) { Text("Cancelar") } }
        )
    }
    if (confirmDelete && o != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("¿Eliminar este pedido?") },
            text = { Text("Se borrarán su expediente, eventos y capturas.") },
            confirmButton = { TextButton(onClick = { vm.deleteOrder(o.id); confirmDelete = false; onBack() }) { Text("Eliminar") } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancelar") } }
        )
    }
}

@Composable
private fun Thumb(path: String) {
    val bmp by produceState<ImageBitmap?>(null, path) {
        value = withContext(Dispatchers.IO) {
            try {
                val opts = BitmapFactory.Options().apply { inSampleSize = 4 }
                BitmapFactory.decodeFile(path, opts)?.asImageBitmap()
            } catch (e: Exception) { null }
        }
    }
    bmp?.let { Image(it, contentDescription = "Captura", modifier = Modifier.height(220.dp), contentScale = ContentScale.Fit) }
}
