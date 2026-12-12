# Grabadora de Clases

App personal de Android para grabar las clases de la universidad y (pronto) subirlas a Google Drive.
Kotlin + Jetpack Compose, un solo módulo.

## Estado

| Fase | Qué incluye | Estado |
|---|---|---|
| 1 | Horario, grabación en segundo plano, guardado local | ✅ |
| 2 | Lista de grabaciones | pendiente |
| 3 | Inicio de sesión con Google + subida a Drive | pendiente |
| 4 | Recordatorios antes de cada clase | pendiente |

## Cómo está organizado

Todo el código está en `app/src/main/java/com/sebastian/grabadora/`:

| Carpeta / archivo | Para qué sirve |
|---|---|
| `App.kt` | Arranque de la app: base de datos y canales de notificación. |
| `data/` | Base de datos local (Room). `SchoolClass` = una clase del horario, `Recording` = una grabación y su estado. |
| `schedule/Schedule.kt` | Zona horaria (America/Bogota), qué clase hay ahora y cuál es la próxima. |
| `recording/RecordingService.kt` | Servicio en primer plano que graba (AAC .m4a, mono, 64 kbps) con la pantalla apagada y muestra la notificación con el tiempo y el botón **Detener**. |
| `recording/FileNaming.kt` | Nombres de archivo `YYYY-MM-DD_HHmm_Clase.m4a`. |
| `ui/` | Pantallas en Compose: `HomeScreen` (Grabar) y `TimetableScreen` (Horario). |

Las grabaciones se guardan en la carpeta privada de la app en el teléfono:
`Android/data/com.sebastian.grabadora/files/Grabaciones/`
(se puede ver conectando el teléfono al computador por USB).
**Ojo:** si desinstalas la app, esa carpeta se borra.

**Para agregar pasos después de grabar** (por ejemplo, transcripción en la v2): el punto
de partida es `RecordingService.stopAndSave()`. A partir de la Fase 3, ahí se encadena el
trabajo de subida (WorkManager), y se pueden agregar más trabajos después.

## Cómo recompilar e instalar

1. Abre la carpeta del proyecto en Android Studio (o **File → Open**).
2. Si Android Studio lo pide, haz clic en **Sync Now** y espera a que termine.
3. Conecta el teléfono por USB (con la *Depuración por USB* activada).
4. Arriba, en la lista de dispositivos, elige tu teléfono y haz clic en el botón verde ▶ **Run**.

Para traer cambios nuevos desde GitHub: **Git → Pull** y luego ▶ **Run**.

Desde la terminal: `./gradlew assembleDebug` (el APK queda en `app/build/outputs/apk/debug/`).

Versiones: Android Gradle Plugin 8.13, Kotlin 2.2, compileSdk/targetSdk 36, minSdk 26.
Si Android Studio ofrece actualizar el Android Gradle Plugin, se puede ignorar.
