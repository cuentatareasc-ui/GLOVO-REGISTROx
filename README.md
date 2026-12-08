# Glovo Copiloto

App Android (Kotlin) de apoyo para repartidores: GPS continuo, lectura de pantalla por OCR (ML Kit),
detección de fase del pedido, cuenta atrás de 7 min, aviso a los 10 min en recogida, detección de paradas,
capturas automáticas, logs en Room exportables a CSV y minimapa flotante (OpenStreetMap).

## Compilar
- **Android Studio**: File > Open sobre esta carpeta y pulsa Run en el móvil.
- **GitHub Actions**: cada push a `main` genera el APK (pestaña Actions > artefacto `glovo-copiloto-debug`).

## Ajustes imprescindibles
- `Config.kt`: tiempos y package de Glovo (`adb shell pm list packages | grep -i glovo`).
- `Fase.kt`: palabras clave del OCR según las pantallas reales de Glovo.

## Limitaciones
- Android 14+: el permiso de captura de pantalla se pide cada vez que inicias el turno.
- Si Glovo marca sus pantallas como seguras (FLAG_SECURE) la captura saldrá negra y el OCR no funcionará.
- Revisa los términos de uso de Glovo antes de usarla en tu cuenta.

## Auto-pulsar el mapa (Accesibilidad)
1. Ajustes > Accesibilidad > Apps instaladas > Glovo Copiloto > Activar.
2. Android 13+ con APK instalado a mano: Ajustes > Apps > Glovo Copiloto > menú ⋮ > "Permitir ajustes restringidos", y repite el paso 1.
3. Abre la pantalla de Glovo donde está el botón del mapa y pulsa "Volcar pantalla de Glovo". Mira el .txt generado
   (carpeta Android/data/com.glovocopiloto/files/dumps) y pon el texto/id real del botón en `Config.MAPA_TEXTOS`.
