package com.glovotracker.pro.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.glovotracker.pro.core.Formatters
import com.glovotracker.pro.core.TimerKind
import com.glovotracker.pro.core.TimerStatus
import com.glovotracker.pro.timers.PhaseTimer

@Composable
fun SectionTitle(t: String) {
    Text(t, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 12.dp, bottom = 4.dp))
}

@Composable
fun InfoCard(content: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Column(Modifier.padding(12.dp)) { content() }
    }
}

@Composable
fun TimerCard(kind: TimerKind, timer: PhaseTimer, now: Long, actions: @Composable () -> Unit = {}) {
    val status = timer.status()
    val colors = when (status) {
        TimerStatus.ACTIVE -> CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
        TimerStatus.COMPLETED -> CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)
        TimerStatus.PAUSED -> CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
        TimerStatus.PENDING -> CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    }
    val label = when (status) {
        TimerStatus.ACTIVE -> "ACTIVO"; TimerStatus.COMPLETED -> "COMPLETADO"
        TimerStatus.PAUSED -> if (timer.pauseReason == PhaseTimer.REASON_STOP) "PAUSADO (PARADA)" else "PAUSADO"
        TimerStatus.PENDING -> "PENDIENTE"
    }
    Card(Modifier.fillMaxWidth().padding(vertical = 4.dp), colors = colors) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("${kind.number}. ${kind.label}", style = MaterialTheme.typography.bodyMedium)
                Text(label, style = MaterialTheme.typography.labelMedium)
                if (timer.stoppedMs > 0) Text("Detenido: ${Formatters.mmss(timer.stoppedMs)}", style = MaterialTheme.typography.labelSmall)
            }
            Text(Formatters.mmss(timer.elapsedMs(now)), fontSize = 30.sp, fontWeight = FontWeight.Bold)
        }
        Row(Modifier.padding(horizontal = 8.dp), horizontalArrangement = Arrangement.End) { actions() }
    }
}

@Composable
fun BarChart(values: List<Pair<String, Float>>, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.primary) {
    val max = (values.maxOfOrNull { it.second } ?: 0f).coerceAtLeast(0.0001f)
    Column(modifier.fillMaxWidth()) {
        values.forEach { (label, v) ->
            Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(label, modifier = Modifier.weight(0.38f), style = MaterialTheme.typography.labelSmall)
                Canvas(Modifier.weight(0.62f).height(16.dp)) {
                    drawRect(color.copy(alpha = 0.15f), size = Size(size.width, size.height))
                    drawRect(color, topLeft = Offset.Zero, size = Size(size.width * (v / max), size.height))
                }
            }
        }
    }
}
