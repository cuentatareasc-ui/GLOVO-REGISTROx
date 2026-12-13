# GLOVO TRACKER PRO

Aplicación Android nativa (Kotlin + Jetpack Compose) para repartidores de Glovo: registra la jornada con GPS,
reconoce las fases del pedido, gestiona **cuatro cronómetros independientes**, muestra un **minimapa flotante**,
guarda capturas de recogida/entrega y genera historial y estadísticas.

> La app funciona de forma independiente a Glovo: **no modifica ni controla sus pedidos**, no elude protecciones
> de Android ni de otras apps y guarda los datos solo en el dispositivo.

## ⚠️ Estado real del proyecto (léelo antes de empezar)

- Este proyecto se generó **sin Android SDK, sin Gradle y sin red**. **No se ha compilado, no se han ejecutado las pruebas ni Lint y no existe ningún APK probado.**
  La primera compilación real será la de GitHub Actions. Si falla algún import o dependencia, copia el log y se corrige.
- **No incluye `gradle-wrapper.jar`** (no se puede generar sin red). El workflow usa `gradle/actions/setup-gradle` con Gradle 8.9, así que no lo necesita en CI.
  Para usar `./gradlew` en local: instala Gradle y ejecuta `gradle wrapper --gradle-version 8.9`.
- Las frases de reconocimiento de Glovo Rider (`recognition/RecognitionDictionary.kt`) están **calibradas solo en parte** con capturas reales
  (aviso de pedido aceptado, diálogos de confirmar recogida/entrega y pantalla *Cliente no disponible*). El resto son aproximaciones:
  faltan capturas de llegada al restaurante, de después de confirmar recogida/entrega y de una oferta de pedido nueva.

## Versiones (compatibles entre sí)

| Componente | Versión |
|---|---|
| Gradle (CI) | 8.9 |
| Android Gradle Plugin | 8.5.2 |
| Kotlin / KSP | 1.9.24 / 1.9.24-1.0.20 |
| Compose BOM / compilador | 2024.06.00 / 1.5.14 |
| Room | 2.6.1 |
| Play Services Location (Fused) | 21.3.0 |
| ML Kit Text Recognition | 16.0.0 |
| Coroutines | 1.8.1 |
| compileSdk / targetSdk / minSdk | 34 / 34 / 26 |
| JDK | 17 |

## Paso a paso: del ZIP al APK

1. **Descarga** `GLOVO_TRACKER_PRO_GITHUB.zip`.
2. **Descomprímelo**. Verás `app/`, `.github/`, `build.gradle.kts`, etc. en la raíz.
3. **Crea un repositorio nuevo** en GitHub (vacío, sin README).
4. **Sube el contenido** descomprimido a la **raíz** del repositorio (arrastrando los ficheros en la web, o con `git add . && git commit && git push`).
   Asegúrate de que `.github/workflows/android-build.yml` queda subido (carpeta oculta).
5. Entra en la pestaña **Actions** del repositorio.
6. El workflow **Android CI** se ejecuta solo con cada *push*/*pull request*; también puedes relanzarlo con *Re-run jobs*.
7. **Consulta los resultados**: pasos *Compilar APK Debug*, *Pruebas unitarias* y *Android Lint*. Si alguno falla, abre su log.
   El APK se sube aunque fallen las pruebas o Lint (el run queda marcado en rojo para que no se oculte el fallo).
8. **Descarga el APK** en el run → sección **Artifacts** → `glovo-tracker-pro-debug-apk` (`app-debug.apk`). El artefacto `informes` contiene los informes de pruebas y Lint.
9. **Instálalo** en el móvil Android (8.0+): copia el APK, permite "instalar apps de orígenes desconocidos" y ábrelo.
10. **Configura los permisos** en *Ajustes* de la app (cada fila indica si está concedido):
    - **Ubicación (GPS)**: botón *Conceder*.
    - **Notificaciones** (Android 13+): necesarias para la notificación persistente.
    - **Superposición**: *Ajustes → Permitir mostrar sobre otras apps* (minimapa).
    - **Accesibilidad**: activa "Glovo Tracker Pro - lector de pantalla de Glovo". Android mostrará su aviso de seguridad. En Android 13+ con APK instalado fuera de Play Store puede requerir *Ajustes de la app → ⋮ → Permitir ajustes restringidos*.
    - **Acceso a notificaciones**: activa Glovo Tracker Pro.
    - **Capturas de pantalla**: interruptor "Capturas" → Android pide autorización de MediaProjection en cada sesión.

## Uso rápido

1. Panel → **Iniciar jornada y GPS** (notificación persistente con botón *Detener GPS*).
2. **Minimapa flotante** y **Capturas** se activan en Ajustes. El OCR (opcional, desactivado por defecto) solo actúa si la accesibilidad indica que Glovo está en primer plano y tapa la zona del minimapa para no leerse a sí mismo.
3. El reconocimiento **nunca confirma una fase con una sola señal**: combina accesibilidad, OCR, notificaciones y GPS. Con una sola señal propone una sugerencia (*Confirmar / Ignorar*). Siempre puedes usar *Siguiente fase*, *Corregir estado*, *Pausar*, *Incidencia* y *Captura extra*.
4. Historial → abre un pedido para ver cronómetros (con **corrección manual** que conserva los valores originales), eventos y capturas.
5. Estadísticas → gráficos y exportación **voluntaria** a CSV/Excel (`.xlsx`); los datos personales solo se exportan si marcas la casilla.

## Los cuatro cronómetros

| # | Cronómetro | Inicio | Fin |
|---|---|---|---|
| 1 | Recogida | Llegada al restaurante (parada detectada) | Recogida confirmada |
| 2 | Desplazamiento al restaurante | Detección/inicio del trayecto | Llegada al restaurante |
| 3 | Desplazamiento al cliente | Recogida confirmada | Llegada al cliente |
| 4 | Tiempo en punto de entrega | Llegada al destino (parada) | Entrega confirmada |

Son independientes, usan marcas de tiempo absolutas (sobreviven a reinicios), son idempotentes (sin duplicados) y los de **desplazamiento
se pausan automáticamente cuando el GPS detecta una parada** (la parada no cuenta como desplazamiento; se acumula como "tiempo detenido").


## Seguimiento automático por GPS (estilo Relive)

Con **Ajustes → Fases automáticas por GPS** activado (por defecto), el recorrido se divide en tramos de **conducción** y **parada**, y cada tramo tiene su cronómetro (se reinicia en cada cambio):

1. Al iniciar la jornada, el **primer desplazamiento es al restaurante** (se abre el pedido solo y arranca el cronómetro 2).
2. Una parada **menor de 5 min** es semáforo/tráfico: no cambia de fase (se etiqueta *Semáforo* o *Atasco* si hay varias paradas seguidas).
3. Una parada **de 5 min o más** tras recorrer al menos 100 m es **llegada**: en el restaurante empieza la recogida (cronómetro 1).
4. El siguiente movimiento es el **desplazamiento al cliente** (cronómetro 3); una parada de 5 min o más allí es la **entrega** (cronómetro 4).
5. Al volver a moverse se cierra el pedido, y el siguiente desplazamiento vuelve a ser al restaurante.

Las señales de Glovo (accesibilidad / OCR) siguen confirmando la llegada antes de los 5 min junto con el GPS. Todos los umbrales están en `gps/PhaseRules.kt`.

**Avisos de retraso** (notificación + ventana roja): 10 min parado en el restaurante, 7 min parado en el punto de entrega.

**Ventana flotante de cronómetros**: pequeña, arrastrable y minimizable; muestra el tramo actual (conduciendo/parado y motivo) y los cuatro cronómetros. Se abre con la jornada si ya diste el permiso de superposición.

**Pestaña Mapa**: mapa de OpenStreetMap centrado en Santiago de Compostela (o en tu posición) con el recorrido por tramos, marcadores de parada con su duración y la lista de tramos. *Esta pestaña descarga teselas de internet* (OpenStreetMap); el resto de datos sigue guardándose solo en el dispositivo.

Límites: con GPS solo, una entrega de menos de 5 min se ve como semáforo (confírmala con *Siguiente fase* o con OCR/accesibilidad). Los tramos del mapa solo se guardan en memoria durante la sesión; las paradas con motivo y duración quedan registradas como eventos del pedido.

## Arquitectura (`app/src/main/java/com/glovotracker/pro/`)

`core/` (modelos, reloj, cifrado Keystore, permisos) · `gps/` (filtro, detector de paradas, métricas) · `tracking/` (coordinador + servicio GPS) ·
`recognition/` (diccionario y motor multi-señal) · `accessibility/` · `notifications/` · `ocr/` · `timers/` · `floatingmap/` ·
`screenshots/` · `orders/` (máquina de estados, repositorio, deduplicación) · `database/` (Room) · `statistics/` · `export/` · `ui/` (Compose).

El minimapa se dibuja en un Canvas (recorrido, posición, rumbo, marcadores R/C, norte arriba): **no usa teselas de mapa**, para no depender de claves de API.

## Privacidad y seguridad

- Datos solo en local. Cliente y direcciones se **cifran** (AES-256/GCM, Android Keystore). Capturas en almacenamiento privado de la app.
- Notificación persistente durante GPS, capturas y minimapa, cada una con botón para detener.
- Política de conservación configurable (por defecto 90 días) y botón *Borrar todos los datos*.
- La accesibilidad ignora campos de contraseña y editables; no se guarda el texto leído (solo las señales detectadas). No se guardan datos de pago.
- Si Android o Glovo bloquean la captura (pantalla en negro/contenido protegido) se registra el hecho **sin simular una imagen**.

## Pruebas

**Unitarias (JVM, `./gradlew testDebugUnitTest`)** — escritas, **no ejecutadas aún**: cuatro cronómetros, duración total, pausas/tiempo detenido, correcciones,
transiciones de estado, filtro GPS, detección de paradas, distancias, motor de reconocimiento, ciclo completo de pedido simulado con GPS+señales,
recuperación tras reinicio (con almacén en memoria), evitar pedidos duplicados, registro de eventos, asociación de capturas (política y registro sin imagen),
historial, estadísticas, exportación CSV/XLSX.

**Requieren dispositivo/emulador (`androidTest/DeviceTests.kt`)**: persistencia real en Room, cifrado con Keystore, recuperación del coordinador desde Room, purga por conservación.

**Solo comprobables en un Android físico (no hay prueba automática)**: precisión real del GPS en ruta, servicio en segundo plano y ahorro de batería,
minimapa sobre Glovo y su aparición en grabaciones de pantalla, lectura real de Glovo Rider (accesibilidad/OCR), MediaProjection y capturas bloqueadas, notificaciones.

## Limitaciones conocidas

- Reconocimiento: frases por calibrar; no extrae automáticamente nombre de restaurante/cliente/direcciones (se editan a mano en el expediente).
- Sin teselas de mapa en el minimapa. No se adapta a cambios de rotación en la captura de pantalla.
- La captura/OCR requieren autorizar MediaProjection cada vez que se inicia el servicio (política de Android).
- Si el sistema mata el servicio GPS, se recupera al reiniciarlo; el tiempo sin GPS no se rellena (las paradas/movimiento de ese intervalo se desconocen).
- Las capturas guardan lo que hay en pantalla (incluido el minimapa). El APK es *debug* sin firmar para publicación.
