# Grabadora de Clases

App personal de Android para grabar las clases de la universidad y (pronto) subirlas a Google Drive.
Kotlin + Jetpack Compose, un solo módulo.

## Estado

| Fase | Qué incluye | Estado |
|---|---|---|
| 1 | Horario, grabación en segundo plano, guardado local | ✅ |
| 2 | Lista de grabaciones + clases desde Google Calendar | ✅ |
| 3 | Conexión con Google + subida a Drive | ✅ |
| 4 | Recordatorios antes de cada clase | ✅ |

## Cómo está organizado

Todo el código está en `app/src/main/java/com/sebastian/grabadora/`:

| Carpeta / archivo | Para qué sirve |
|---|---|
| `App.kt` | Arranque de la app: base de datos y canales de notificación. |
| `data/` | Base de datos local (Room). `SchoolClass` = una clase del horario, `Recording` = una grabación y su estado. |
| `schedule/Schedule.kt` | Zona horaria (America/Bogota), qué clase hay ahora y cuál es la próxima. Une las clases del calendario y las manuales en una sola lista (`ClassSlot`). |
| `calendar/CalendarSource.kt` | Lee los eventos de los calendarios elegidos (Google Calendar sincronizado en el teléfono; no requiere iniciar sesión en la app). El título del evento es el nombre de la clase. Se ignoran los eventos de todo el día. |
| `settings/AppSettings.kt` | Ajustes guardados en el teléfono (calendarios elegidos, Drive conectado, "Subir solo con Wi-Fi"). |
| `drive/DriveAuth.kt` | Permiso de Google con el alcance mínimo `drive.file` (la app solo ve lo que ella misma creó). |
| `drive/DriveClient.kt` | Llamadas a la API REST de Drive v3: crear/buscar carpetas y subida reanudable por partes de 5 MB. |
| `pipeline/Pipeline.kt` | Qué pasa con una grabación al terminar. Hoy: subir. **Aquí se agregan pasos futuros** (`.then(...)`, p. ej. transcripción). |
| `pipeline/UploadWorker.kt` | Trabajo en segundo plano (WorkManager) que sube a `Mi unidad/Clases/[clase]/`, reintenta solo y borra el archivo local solo si Drive confirma el tamaño completo. |
| `recording/RecordingService.kt` | Servicio en primer plano que graba (AAC .m4a, mono, 64 kbps) con la pantalla apagada y muestra la notificación con el tiempo y el botón **Detener**. |
| `recording/FileNaming.kt` | Nombres de archivo `YYYY-MM-DD_HHmm_Clase.m4a`. |
| `reminders/` | `ReminderScheduler` deja programada una alarma exacta para la próxima clase (calendario + manuales); `ReminderReceiver` muestra "[Clase] empieza pronto — ¿Grabar?" y programa la siguiente, y vuelve a programar tras reiniciar el teléfono; `ReminderRefreshWorker` revisa cada hora por si cambió el calendario. Al tocar el aviso, `MainActivity` empieza a grabar esa clase. |
| `ui/` | Pantallas en Compose: `HomeScreen` (Grabar), `TimetableScreen` + `CalendarCard` (Horario), `RecordingsScreen` + `DriveCard` (Grabaciones, Drive, reproductor y borrado), `RemindersCard` (ajustes de recordatorios). |

Las grabaciones se guardan en la carpeta privada de la app en el teléfono:
`Android/data/com.sebastian.grabadora/files/Grabaciones/`
(se puede ver conectando el teléfono al computador por USB).
**Ojo:** si desinstalas la app, esa carpeta se borra.

**Para agregar pasos después de grabar** (por ejemplo, transcripción en la v2): agrega un
nuevo `Worker` y encadénalo en `Pipeline.enqueue()` con `.then(...)`.

## Configuración de Google Cloud (una sola vez)

- Proyecto con la **Google Drive API** habilitada.
- Pantalla de consentimiento (Google Auth Platform) en modo **Testing**, con tu correo como usuario de prueba y el alcance `.../auth/drive.file`.
- Cliente OAuth tipo **Android**: paquete `com.sebastian.grabadora` + la SHA-1 de abajo.
- La app no lleva ningún "client ID" en el código: Google lo reconoce por el paquete + SHA-1.
- En modo Testing, Google puede pedir reconectar cada 7 días. Si molesta, se puede **publicar** la app en la consola (con solo `drive.file` no requiere verificación).

## Cómo instalar (la forma fácil)

Descarga el archivo `GrabadoraClases-vX.apk` en el teléfono, ábrelo y toca **Instalar**.
La primera vez Android pide permitir "instalar apps desconocidas" para la app desde la que lo
abriste. Las versiones nuevas se instalan encima y no borran tus datos.

## Firma de la app (importante)

Todas las versiones se firman con la misma clave: `app/grabadora.keystore` + `keystore.properties`.
Esos dos archivos **no están en git** (son secretos). Guarda una copia (por ejemplo en tu Drive):
sin ellos, una versión nueva no se puede instalar encima de la anterior y habría que cambiar la
huella SHA-1 registrada en Google Cloud. Para compilar, ponlos así:

    keystore.properties          (en la carpeta principal del proyecto)
    app/grabadora.keystore

SHA-1 de la clave (se usa en la Fase 3): `8B:27:14:08:F0:13:E7:89:3C:32:AC:5F:A6:AE:D1:5D:A0:74:B4:68`

Si faltan, la app compila igual pero con una clave de prueba distinta.

## Cómo recompilar e instalar con Android Studio (opcional)

1. Abre la carpeta del proyecto en Android Studio (o **File → Open**).
2. Si Android Studio lo pide, haz clic en **Sync Now** y espera a que termine.
3. Conecta el teléfono por USB (con la *Depuración por USB* activada).
4. Arriba, en la lista de dispositivos, elige tu teléfono y haz clic en el botón verde ▶ **Run**.

Para traer cambios nuevos desde GitHub: **Git → Pull** y luego ▶ **Run**.

Pruebas: `./gradlew testDebugUnitTest`.

Desde la terminal: `./gradlew assembleRelease` (el APK queda en `app/build/outputs/apk/release/`).

Versiones: Android Gradle Plugin 8.13, Kotlin 2.2, compileSdk/targetSdk 36, minSdk 26.
Si Android Studio ofrece actualizar el Android Gradle Plugin, se puede ignorar.
