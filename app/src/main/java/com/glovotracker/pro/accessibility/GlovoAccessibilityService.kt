package com.glovotracker.pro.accessibility

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.glovotracker.pro.GlovoApp
import com.glovotracker.pro.core.SignalSource
import com.glovotracker.pro.recognition.Observation
import com.glovotracker.pro.recognition.RecognitionDictionary
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Lee los textos visibles de la app de Glovo (solo lectura). Ignora campos de contraseña y editables,
 * no guarda los textos: únicamente se extraen las "señales" (cues) que coinciden con el diccionario.
 */
class GlovoAccessibilityService : AccessibilityService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var lastRead = 0L
    private val container get() = GlovoApp.instance.container

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val e = event ?: return
        val pkg = e.packageName?.toString() ?: return
        if (pkg == packageName) return
        if (e.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            container.glovoInForeground = isGlovo(pkg)
        }
        if (!isGlovo(pkg)) return
        container.glovoInForeground = true
        val now = System.currentTimeMillis()
        if (now - lastRead < 700) return
        lastRead = now
        val root = rootInActiveWindow ?: return
        val sb = StringBuilder()
        collect(root, sb, intArrayOf(0))
        val cues = RecognitionDictionary.classify(sb.toString())
        if (cues.isEmpty()) return
        scope.launch {
            for (c in cues) container.coordinator.onSignal(Observation(SignalSource.ACCESSIBILITY, now, c))
        }
    }

    private fun isGlovo(pkg: String) = pkg.contains("glovo", ignoreCase = true)

    private fun collect(node: AccessibilityNodeInfo, sb: StringBuilder, count: IntArray) {
        if (count[0] > 250) return
        count[0]++
        if (!node.isPassword && !node.isEditable) {
            node.text?.let { sb.append(it).append(' ') }
            node.contentDescription?.let { sb.append(it).append(' ') }
        }
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            collect(child, sb, count)
        }
    }

    override fun onInterrupt() {}

    override fun onDestroy() {
        container.glovoInForeground = false
        scope.cancel()
        super.onDestroy()
    }
}
