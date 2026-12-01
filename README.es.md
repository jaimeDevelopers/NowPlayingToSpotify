# Now Playing to Spotify

[English](README.md) · **Español**

Añade automáticamente a una lista de Spotify las canciones que reconoce **Now Playing** de tu Pixel.

[Disponible en Google Play](https://play.google.com/store/apps/details?id=com.jaime.addtracksspotifynowplaying) · paquete `com.jaime.addtracksspotifynowplaying`

<p>
  <img src="docs/screenshots/02-home.png" width="230" alt="Pantalla principal: lista de canciones reconocidas, cada una con la canción de Spotify añadida">
  <img src="docs/screenshots/03-song-detail.png" width="230" alt="Detalle de una canción: título de Now Playing, canción de Spotify, hora y detalles de la búsqueda, con los botones Corregir esta canción e Informar de canción incorrecta">
  <img src="docs/screenshots/06-settings.png" width="230" alt="Ajustes: Spotify conectado, acceso a notificaciones permitido, nombre de la lista y última sincronización">
</p>

## Cómo funciona

1. Now Playing del Pixel reconoce una canción que suena cerca y muestra una notificación.
2. La app lee solo esa notificación (acceso a notificaciones de Android), toma la canción y el artista y la busca en Spotify.
3. Añade el mejor resultado a tu lista (por defecto `<año> Now Playing`; puedes cambiarle el nombre). Una canción que ya está en la lista no se añade otra vez.

El listener funciona por eventos: sin sondeos, temporizadores, tareas en segundo plano ni wakelocks. La app solo trabaja cuando Now Playing publica una canción nueva. Sin anuncios.

## Requisitos

- Un Google Pixel con **Now Playing** activado.
- **Spotify Premium** y la app de Spotify (sin la app, el inicio de sesión abre la web de Spotify).
- Android 8.0 o posterior (minSdk 26). La app se instala en otros teléfonos, pero solo detecta canciones donde existe Now Playing.

## Importante: cambios de Now Playing en 2026

Google cambió Now Playing durante 2026. Según la prensa, desde el Pixel Drop de marzo de 2026 Now Playing es una app independiente en Pixel 6 y posteriores (`com.google.android.apps.pixel.nowplaying`), y la notificación de la canción que lee esta app dejó de aparecer. Noticias de septiembre de 2026 dicen que Google la está recuperando poco a poco con un cambio en sus servidores. Para recibirla puede que tengas que actualizar Now Playing y Android System Intelligence y permitir sus notificaciones. La app muestra estos pasos en «Pixel 6 o posterior».

Qué está verificado y qué no:

| | Estado |
|---|---|
| Notificación clásica (Android System Intelligence, Pixel 3 / Android 12): paquete, canal y formato «Canción by Artista» | Verificado en un dispositivo real |
| El paquete de la app independiente Now Playing existe en Google Play | Verificado |
| Qué paquete publica la notificación recuperada en Pixel 6+, su canal y su formato de texto | **No verificado** (no había ningún Pixel 6+ disponible) |

Por eso la app acepta también el paquete nuevo y varios formatos de notificación. Una notificación de Now Playing en un canal desconocido nunca se usa automáticamente: la pantalla principal muestra el aviso «Nuevo tipo de notificación de Now Playing detectado» para que la revises. Los detalles están en [MIGRATION_NOTES.md](MIGRATION_NOTES.md) («Now Playing 2026 changes»). Si tienes un Pixel 6 o posterior, un informe desde **Detectar Now Playing → Informar de este tipo** ayuda mucho.

## Configuración

<p>
  <img src="docs/screenshots/01-onboarding.png" width="230" alt="Pantalla de configuración con tres pasos: conectar Spotify, permitir el acceso a notificaciones y la nota para Pixel 6 o posterior">
  <img src="docs/screenshots/09-reconnect-banner.png" width="230" alt="Pantalla principal con el aviso Vuelve a conectar Spotify sobre la lista">
</p>

Al abrir la app por primera vez aparece una lista de tres pasos:

1. **Conectar Spotify.** Pulsa Conectar y acepta en la app de Spotify (o en su web). La app usa el flujo Authorization Code con PKCE de Spotify.
2. **Permitir el acceso a notificaciones.** El botón abre la página de acceso a notificaciones de Android para esta app. En Android 13 y posteriores, si la app se instaló fuera de una tienda y el interruptor está en gris, abre Información de la app, pulsa ⋮ → **Permitir ajustes restringidos** y vuelve a intentarlo (Ajustes muestra esta ayuda).
3. **Sincronizar.** La app busca o crea la lista y lee qué canciones contiene ya, para no añadirlas dos veces. El nombre de la lista se cambia en Ajustes → Lista de reproducción.

Quien actualiza desde una versión anterior ve una vez **Vuelve a conectar Spotify**. Se conservan el historial, la lista y los ajustes.

## Funciones

<p>
  <img src="docs/screenshots/04-report-wrong-song.png" width="230" alt="Informe de canción incorrecta con el texto exacto que se enviará">
  <img src="docs/screenshots/05-fix-this-song.png" width="230" alt="Corregir esta canción: buscar en Spotify la canción correcta">
  <img src="docs/screenshots/07-detection-rules.png" width="230" alt="Reglas de detección de Now Playing: paquetes de apps y canales de notificación aceptados">
  <img src="docs/screenshots/08-detect-now-playing.png" width="230" alt="Detectar Now Playing: escuchando notificaciones, con los títulos ocultos">
</p>

Las capturas de arriba están en inglés.

- **Informar de una canción incorrecta.** Elige un motivo y ves el informe completo antes de que salga nada del teléfono. Solo se envía si pulsas Copiar o Enviar por correo (tu propia app de correo).
- **Corregir esta canción.** Busca en Spotify y elige la canción correcta, que se añade a la lista. La incorrecta solo se quita si la app puede demostrar que añadió esa única copia. Si no, pregunta antes, y Cancelar es la opción por defecto. La corrección se recuerda para ese título de Now Playing.
- **Reglas de detección editables y Detectar Now Playing.** Puedes ver y cambiar qué apps y canales de notificación cuentan como Now Playing. Detectar muestra las notificaciones en vivo con los títulos ocultos, para elegir la correcta.
- **Sin duplicados.** Cada canción se identifica por su ID de Spotify, así que la misma canción con otro título de Now Playing no se añade dos veces. Sincronizar la lista nunca borra tu historial.
- **Interfaz adaptable.** Teléfonos, horizontal, tabletas y plegables: lista y detalle lado a lado en pantallas anchas, también según la bisagra.
- **Inglés y español.**

<img src="docs/screenshots/10-foldable-two-pane-es.png" width="700" alt="Plegable abierto: la lista de canciones a la izquierda y el detalle de la canción seleccionada a la derecha, en español">

## Idiomas: el separador «Canción by Artista»

Now Playing escribe el título en el idioma del teléfono. La app separa canción y artista con la palabra que usa Now Playing:

| Idioma del teléfono | Separador |
|---|---|
| Inglés (en) | ` by ` |
| Español (es) | ` de ` |
| Alemán (de) | ` von ` |
| Francés (fr) | ` par ` |
| Italiano (it) | ` di ` |
| Neerlandés (nl) | ` van ` |
| Portugués (pt) | ` de ` |

Los demás idiomas, como polaco, ruso y japonés, no tienen separador. En ellos todos los signos de puntuación del título se cambian por espacios, así que `Canción – Artista`, `Canción, Artista` y `Canción (Artista)` se buscan como `Canción Artista`. Si un título en un idioma con separador no lo contiene, se busca el título completo. La coincidencia usa **SongMatcher v2**: texto normalizado (acentos, cirílico, «feat.», sufijos como «Remastered»), puntuaciones separadas para canción y artista, y un umbral de 0,80. Se comprobó con 40 casos reales de desarrollo y 18 de validación; ver [MIGRATION_NOTES.md](MIGRATION_NOTES.md).

## Privacidad

- Sin servidores, analíticas, rastreadores ni anuncios. La app solo se comunica con Spotify, para buscar la canción y leer y actualizar tu lista.
- Solo lee la notificación de Now Playing. El historial se guarda en el teléfono («Borrar historial de detección» lo elimina; desinstalar lo borra todo).
- Un **informe de canción incorrecta** contiene el título de Now Playing de esa canción, la canción elegida, las puntuaciones y búsquedas, la versión de la app y de Android, el modelo del dispositivo, el idioma y las reglas de detección. Nunca incluye tokens, tu cuenta, tu lista, otras canciones ni identificadores del dispositivo. Lo ves completo antes, y lo envías tú.

## Tecnología y arquitectura

Kotlin, Coroutines/Flow, Jetpack Compose + Material 3, Navigation 3, DataStore, Room (KSP), Paging 3, Retrofit 3 + OkHttp 5 + kotlinx.serialization, Spotify android-auth (Authorization Code + PKCE), androidx.window para plegables, commons-text (Jaro-Winkler). Inyección de dependencias manual con `AppContainer`.

```
GetNowPlayingNotifications (NotificationListenerService)
  -> NowPlayingProcessor -> NotificationFilter / NowPlayingExtractor -> TitleParser
  -> SpotifyRepository: TrackSearchFlow -> SongMatcher v2 -> RecognitionFlow (sin duplicados) -> lista de Spotify
  -> historial Room  <-  interfaz Compose (MainActivity, Navigation 3)
```

| Paquete | Contenido |
|---|---|
| (raíz) | `GetNowPlayingNotifications` (listener), `NowPlayingProcessor`, `MainActivity`, `AppContainer`, `SpotifyActions`, `NotificationDetector` |
| `core` | Lógica pura sin dependencias de Android: `TitleParser`, `TrackSearchFlow`, `SongMatcher` (v2), `TrackMatcher` (referencia v1), `RecognitionFlow`, `NotificationFilter`, `NowPlayingExtractor`, `NotificationTypes`, `PlaylistFinder`, `Pkce`, `WrongSongReport`, `DetectionReport`, `Diagnostics` |
| `data.db` | Base de datos Room (esquema v4), `SongRepository`, `HistoryMerge` (sincronización no destructiva) |
| `data.settings` | Ajustes en DataStore (migrados desde las antiguas SharedPreferences `accounts`) |
| `data.spotify` | APIs Retrofit, autenticación y renovación (`SpotifyAuth`), interceptores (renovación en 401, espera en 429), `SpotifyRepository`, `TrackCorrector` |
| `data.report` | Construye los informes desde una lista explícita de campos permitidos |
| `ui.*` | Pantallas Compose: inicio, configuración inicial, ajustes, detección/Detectar, corregir, informe, tema, navegación |

## Compilar y probar

Requisitos: JDK 17 o posterior (vale el JBR incluido en Android Studio) y el Android SDK con la plataforma 37.1.

```bash
./gradlew test lint assembleDebug
```

- **No hace falta ningún secreto para compilar.** El inicio de sesión de Spotify usa PKCE, y solo el client ID público está en el código.
- **Si haces un fork:** crea tu propia app en el [panel de desarrolladores de Spotify](https://developer.spotify.com/dashboard). Añade la URI de redirección `spotify-sdk://auth` y tu nombre de paquete y SHA-1 del certificado de firma, y pon tu client ID en `SpotifyConfig.CLIENT_ID` (`app/src/main/java/.../data/spotify/SpotifyConfig.kt`).
- **Versión release:** `./gradlew bundleRelease` genera un bundle minificado con R8. Solo se firma si existe un `keystore.properties` ignorado por git (plantilla: `keystore.properties.example`). Sin él, el resultado queda sin firmar.
- **Pruebas instrumentadas** (`app/src/androidTest`) en emulador o dispositivo: `MainScreensTest` (todas las pantallas, con capturas), `ReportSheetTest`, `SettingsIntentsTest`, `SettingsStatesTest`. Instala los APK debug y androidTest y ejecuta `adb shell am instrument -w -e class com.jaime.addtracksspotifynowplaying.MainScreensTest com.jaime.addtracksspotifynowplaying.test/androidx.test.runner.AndroidJUnitRunner`. Evita `connectedAndroidTest` en un teléfono personal: desinstala la app al terminar. `ReadmeScreenshotsTest` regenera las imágenes de este README con datos falsos; ejecútalo solo en un emulador.
- **Hooks solo para debug** (`app/src/debug`, nunca en release): `DebugNowPlayingReceiver` mete un título en la misma cadena que el listener. Está protegido con `android.permission.DUMP`, así que solo `adb shell` puede llamarlo. Ejemplo:
  `adb shell "am broadcast -a com.jaime.addtracksspotifynowplaying.debug.INJECT -n com.jaime.addtracksspotifynowplaying/.debug.DebugNowPlayingReceiver --es title 'Song by Artist' --es mode preview"`
  (`preview` = solo búsqueda; `process`/`notify` también guardan y añaden). Los resultados salen en logcat con la etiqueta `NowPlayingDebug`.

Las decisiones de diseño, los resultados de las pruebas y la historia de la modernización 5.x están en [MIGRATION_NOTES.md](MIGRATION_NOTES.md) (en inglés).

## Contribuir e informar de problemas

- Canción incorrecta: usa **Informar de canción incorrecta** en la app (detalle de la canción o menú ⋮ de una canción). También hay una [hoja de cálculo pública de informes](https://docs.google.com/spreadsheets/d/1Xy89xNbtkOzrlh80kp72ZpUgAOQhqpc5c2sQ-iavAkg/edit?usp=sharing).
- Errores e ideas: [issues de GitHub](https://github.com/jaimeDevelopers/NowPlayingToSpotify/issues), o un correo a jaimedevelopers@gmail.com.
- Los pull requests son bienvenidos. Mantén `./gradlew test lint` en verde y explica los cambios de comportamiento.
- Apoya el proyecto: [PayPal](https://www.paypal.com/paypalme/jaimedevelopers).

## Licencia

[MIT](LICENSE). La licencia cubre solo el código propio de este repositorio; las bibliotecas de terceros mantienen sus propias licencias. «Spotify» es una marca registrada de Spotify AB. Esta app no está afiliada a Spotify ni a Google, ni cuenta con su respaldo.

## Créditos

- [Spotify Web API](https://developer.spotify.com/documentation/web-api) y [Spotify android-auth](https://github.com/spotify/android-auth)
- [Apache Commons Text](https://commons.apache.org/proper/commons-text/) (similitud Jaro-Winkler)
- AndroidX: Jetpack Compose, Material 3, Navigation 3, Room, DataStore, Paging, Lifecycle, Activity, WindowManager
- [Retrofit](https://github.com/square/retrofit) y [OkHttp](https://github.com/square/okhttp) de Square
- [Kotlin](https://kotlinlang.org/), kotlinx.coroutines, kotlinx.serialization
- Pruebas: JUnit 4, Robolectric, MockWebServer, AndroidX Test / Espresso
