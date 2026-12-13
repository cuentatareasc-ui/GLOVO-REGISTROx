package com.glovotracker.pro.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.glovotracker.pro.core.Formatters
import com.glovotracker.pro.core.MotionState
import com.glovotracker.pro.core.OrderState
import com.glovotracker.pro.core.TimerKind
import com.glovotracker.pro.core.TimerStatus
import com.glovotracker.pro.gps.StopClassifier
import com.glovotracker.pro.gps.StopSnapshot
import com.glovotracker.pro.tracking.GpsSnapshot
import com.glovotracker.pro.tracking.SegmentKind
import com.glovotracker.pro.tracking.TrackSegment
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline
import java.io.File

/** Centro por defecto del mapa mientras no haya GPS: Santiago de Compostela (A Coruña, España). */
private val SANTIAGO = GeoPoint(42.8782, -8.5448)

private fun phaseColor(p: OrderState): Int = when (p) {
    OrderState.DESPLAZAMIENTO_CLIENTE, OrderState.RECOGIDA_CONFIRMADA -> 0xFF1E88E5.toInt()
    OrderState.DESPLAZAMIENTO_RESTAURANTE, OrderState.PEDIDO_DISPONIBLE -> 0xFFFB8C00.toInt()
    else -> 0xFF757575.toInt()
}

private fun drivingLabel(p: OrderState): String = when (p) {
    OrderState.DESPLAZAMIENTO_RESTAURANTE, OrderState.PEDIDO_DISPONIBLE -> "Conducción al restaurante"
    OrderState.DESPLAZAMIENTO_CLIENTE, OrderState.RECOGIDA_CONFIRMADA -> "Conducción al cliente"
    else -> "Conducción"
}

private fun drawRoute(mv: MapView, segs: List<TrackSegment>, gps: GpsSnapshot, now: Long, stop: StopSnapshot?) {
    mv.overlays.clear()
    for (s in segs) {
        if (s.kind == SegmentKind.DRIVING) {
            if (s.points.size >= 2) {
                val line = Polyline()
                line.setPoints(s.points.map { GeoPoint(it.lat, it.lon) })
                line.outlinePaint.color = phaseColor(s.phase)
                line.outlinePaint.strokeWidth = 9f
                mv.overlays.add(line)
            }
        } else {
            val p = s.points.firstOrNull() ?: continue
            val end = s.endMs ?: now
            val reason = s.reason ?: stop?.let { StopClassifier.classify(it, now) }
            val m = Marker(mv)
            m.position = GeoPoint(p.lat, p.lon)
            m.title = "${reason?.label ?: "Parada"} · ${Formatters.mmss(end - s.startMs)}"
            m.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
            mv.overlays.add(m)
        }
    }
    if (gps.hasFix) {
        val me = Marker(mv)
        me.position = GeoPoint(gps.lat, gps.lon)
        me.title = "Estás aquí"
        me.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
        mv.overlays.add(me)
    }
    mv.invalidate()
}

/** Pantalla estilo Relive: recorrido sobre el mapa (Santiago de Compostela por defecto), paradas con su tiempo y cronómetros. */
@Composable
fun RouteMapScreen(vm: MainViewModel, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val segments by vm.segments.collectAsStateWithLifecycle()
    val gps by vm.gps.collectAsStateWithLifecycle()
    val order by vm.order.collectAsStateWithLifecycle()
    val now by vm.now.collectAsStateWithLifecycle()
    val stop by vm.stop.collectAsStateWithLifecycle()
    var follow by remember { mutableStateOf(true) }

    val map = remember {
        val cfg = Configuration.getInstance()
        cfg.userAgentValue = ctx.packageName
        cfg.osmdroidBasePath = File(ctx.cacheDir, "osmdroid")
        cfg.osmdroidTileCache = File(ctx.cacheDir, "osmdroid/tiles")
        MapView(ctx).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
            controller.setZoom(15.0)
            controller.setCenter(SANTIAGO)
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { map.onResume() }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { map.onPause() }
    DisposableEffect(map) { onDispose { map.onDetach() } }
    LaunchedEffect(gps.lat, gps.lon, follow) {
        if (follow && gps.hasFix) map.controller.animateTo(GeoPoint(gps.lat, gps.lon))
    }

    val stopped = gps.motion == MotionState.STOPPED
    val segMs = if (gps.motionSinceMs > 0L) (now - gps.motionSinceMs).coerceAtLeast(0L) else 0L
    val reasonLabel = stop?.let { StopClassifier.classify(it, now).label } ?: "Parada"
    val state = order?.state ?: OrderState.SIN_PEDIDO

    Column(modifier.fillMaxSize()) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { map },
                update = { mv -> drawRoute(mv, segments, gps, now, stop) }
            )
            Card(Modifier.align(Alignment.TopCenter).padding(8.dp)) {
                Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                    Text(state.label, style = MaterialTheme.typography.labelMedium)
                    Text(
                        if (stopped) "⏸ ${Formatters.mmss(segMs)} · $reasonLabel" else "▶ ${Formatters.mmss(segMs)} · conduciendo",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        val short = listOf("Recog", "Rest", "Cli", "Entr")
                        TimerKind.values().forEach { k ->
                            val t = order?.timers?.get(k)
                            val mark = if (t?.status() == TimerStatus.ACTIVE) "●" else if (t?.status() == TimerStatus.COMPLETED) "✓" else "○"
                            Text("$mark ${short[k.number - 1]} ${Formatters.mmss(t?.elapsedMs(now) ?: 0L)}", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
            FilledTonalButton(
                onClick = { follow = true; if (gps.hasFix) map.controller.animateTo(GeoPoint(gps.lat, gps.lon)) },
                modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp)
            ) { Text("Centrar") }
        }

        val stops = segments.filter { it.kind == SegmentKind.STOPPED }
        val stoppedTotal = stops.sumOf { (it.endMs ?: now) - it.startMs }
        val drivingTotal = segments.filter { it.kind == SegmentKind.DRIVING }.sumOf { (it.endMs ?: now) - it.startMs }
        Text(
            "Paradas: ${stops.size} · parado ${Formatters.hms(stoppedTotal)} · conduciendo ${Formatters.hms(drivingTotal)}",
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
        )
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 190.dp).padding(horizontal = 12.dp)) {
            items(segments.reversed().take(40)) { s ->
                val dur = (s.endMs ?: now) - s.startMs
                val label = if (s.kind == SegmentKind.DRIVING) {
                    "▶ ${drivingLabel(s.phase)}"
                } else {
                    val r = s.reason ?: stop?.let { StopClassifier.classify(it, now) }
                    "⏸ ${r?.label ?: "Parada"}"
                }
                Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(label, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                    Text(
                        "${Formatters.mmss(dur)}  (${Formatters.clock(s.startMs)})",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }
    }
}
