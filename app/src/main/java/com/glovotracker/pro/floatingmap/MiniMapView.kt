package com.glovotracker.pro.floatingmap

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.view.View
import com.glovotracker.pro.core.GeoUtils
import kotlin.math.max
import kotlin.math.min

/** Minimapa dibujado en un Canvas (sin teselas): recorrido, posición, rumbo y marcadores. Norte arriba. */
class MiniMapView(context: Context) : View(context) {
    private var data: MiniMapData? = null
    private val bg = Paint().apply { color = 0xCC102027.toInt() }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x33FFFFFF; style = Paint.Style.STROKE; strokeWidth = 1.5f }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF00E5A8.toInt(); style = Paint.Style.STROKE; strokeWidth = 5f; strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.ROUND }
    private val arrow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; style = Paint.Style.FILL }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textAlign = Paint.Align.CENTER; textSize = 24f }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG)

    fun setData(d: MiniMapData) {
        data = d
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        canvas.drawRect(0f, 0f, w, h, bg)
        val d = data
        if (d == null || !d.hasFix || d.points.isEmpty()) {
            canvas.drawText("Sin GPS", w / 2, h / 2, text)
            return
        }
        val cur = d.points.last()
        val rel = d.points.map { GeoUtils.toLocalXY(cur, it) }
        val farthest = rel.maxOf { max(Math.abs(it.first), Math.abs(it.second)) }
        val radius = min(3000.0, max(150.0, farthest * 1.15))
        val half = min(w, h) / 2f - 10f
        val scale = (half / radius).toFloat()
        val cx = w / 2f
        val cy = h / 2f
        canvas.drawCircle(cx, cy, half, ring)
        canvas.drawCircle(cx, cy, half / 2f, ring)

        val path = Path()
        rel.forEachIndexed { i, p ->
            val x = cx + p.first.toFloat() * scale
            val y = cy - p.second.toFloat() * scale
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        canvas.drawPath(path, line)

        for (m in d.markers) {
            val (ex, ny) = GeoUtils.toLocalXY(cur, m.point)
            val x = (cx + ex.toFloat() * scale).coerceIn(12f, w - 12f)
            val y = (cy - ny.toFloat() * scale).coerceIn(12f, h - 12f)
            dot.color = m.color
            canvas.drawCircle(x, y, 13f, dot)
            canvas.drawText(m.letter, x, y + 8f, text)
        }

        canvas.save()
        canvas.rotate(d.heading, cx, cy)
        val a = Path().apply {
            moveTo(cx, cy - 16f); lineTo(cx + 11f, cy + 12f); lineTo(cx, cy + 6f); lineTo(cx - 11f, cy + 12f); close()
        }
        canvas.drawPath(a, arrow)
        canvas.restore()
        canvas.drawText("N", cx, 22f, text)
    }
}
