package com.glovocopiloto

import android.os.SystemClock
import kotlinx.coroutines.*

class Temporizador(
    private val scope: CoroutineScope,
    private val onTick: (segundosRestantes: Int) -> Unit,
    private val onAlerta: () -> Unit
) {
    private var job: Job? = null

    /** alertaSeg = null -> sin aviso de retraso. */
    fun iniciar(alertaSeg: Int?) {
        job?.cancel()
        job = scope.launch {
            val inicio = SystemClock.elapsedRealtime()
            var avisado = false
            while (isActive) {
                val seg = ((SystemClock.elapsedRealtime() - inicio) / 1000).toInt()
                onTick(Config.CUENTA_ATRAS_SEG - seg)
                if (alertaSeg != null && seg >= alertaSeg && !avisado) {
                    avisado = true
                    onAlerta()
                }
                delay(1000)
            }
        }
    }

    fun parar() { job?.cancel(); job = null }
}
