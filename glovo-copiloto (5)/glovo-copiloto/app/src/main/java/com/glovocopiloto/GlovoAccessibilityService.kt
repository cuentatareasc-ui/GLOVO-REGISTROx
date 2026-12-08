package com.glovocopiloto

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Path
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Toast
import java.io.File

/**
 * Solo actúa cuando el servicio principal se lo pide y únicamente si la app de Glovo
 * está en primer plano. No procesa eventos por su cuenta.
 */
class GlovoAccessibilityService : AccessibilityService() {

    enum class Resultado { PULSADO, NO_GLOVO, NO_ENCONTRADO }

    companion object {
        @Volatile var instance: GlovoAccessibilityService? = null
    }

    override fun onServiceConnected() { instance = this }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}
    override fun onUnbind(intent: Intent?): Boolean { instance = null; return super.onUnbind(intent) }
    override fun onDestroy() { instance = null; super.onDestroy() }

    fun pulsarMapa(): Resultado {
        val root = rootInActiveWindow ?: return Resultado.NO_GLOVO
        if (root.packageName?.toString() !in Config.GLOVO_PACKAGES) return Resultado.NO_GLOVO

        val nodo = buscar(root)
        if (nodo != null) {
            var n: AccessibilityNodeInfo? = nodo
            while (n != null && !n.isClickable) n = n.parent
            if (n != null && n.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return Resultado.PULSADO
        }
        if (Config.MAPA_TAP_X >= 0f && Config.MAPA_TAP_Y >= 0f) {
            val m = resources.displayMetrics
            tocar(Config.MAPA_TAP_X * m.widthPixels, Config.MAPA_TAP_Y * m.heightPixels)
            return Resultado.PULSADO
        }
        return Resultado.NO_ENCONTRADO
    }

    private fun buscar(n: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        if (n.isVisibleToUser) {
            val t = (n.text?.toString() ?: "").lowercase()
            val d = (n.contentDescription?.toString() ?: "").lowercase()
            val id = (n.viewIdResourceName ?: "").lowercase()
            if (Config.MAPA_TEXTOS.any { it in t || it in d || it in id }) return n
        }
        for (i in 0 until n.childCount) {
            val hijo = n.getChild(i) ?: continue
            buscar(hijo)?.let { return it }
        }
        return null
    }

    private fun tocar(x: Float, y: Float) {
        val path = Path().apply { moveTo(x, y) }
        val g = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 60)).build()
        dispatchGesture(g, null, null)
    }

    /** Guarda el árbol de la pantalla actual para averiguar textos/ids reales de los botones. */
    fun volcarConRetraso() {
        Toast.makeText(this, "Ve a la pantalla de Glovo: volcado en 6 s", Toast.LENGTH_LONG).show()
        Handler(Looper.getMainLooper()).postDelayed({
            val root = rootInActiveWindow
            if (root == null) { Toast.makeText(this, "No pude leer la pantalla", Toast.LENGTH_LONG).show(); return@postDelayed }
            val sb = StringBuilder("paquete=${root.packageName}\n")
            volcar(root, 0, sb)
            val dir = getExternalFilesDir("dumps")!!.apply { mkdirs() }
            val f = File(dir, "pantalla_${System.currentTimeMillis()}.txt")
            f.writeText(sb.toString())
            Toast.makeText(this, "Guardado: ${f.absolutePath}", Toast.LENGTH_LONG).show()
        }, 6000)
    }

    private fun volcar(n: AccessibilityNodeInfo, depth: Int, sb: StringBuilder) {
        val r = Rect(); n.getBoundsInScreen(r)
        sb.append("  ".repeat(depth))
            .append(n.className).append(" | text=").append(n.text)
            .append(" | desc=").append(n.contentDescription)
            .append(" | id=").append(n.viewIdResourceName)
            .append(" | click=").append(n.isClickable)
            .append(" | ").append(r.flattenToString()).append('\n')
        for (i in 0 until n.childCount) n.getChild(i)?.let { volcar(it, depth + 1, sb) }
    }
}
