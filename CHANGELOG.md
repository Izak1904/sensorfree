# Changelog / Historial de cambios

Versions follow / Las versiones siguen [SemVer](https://semver.org): `MAJOR.MINOR.PATCH`.

## 2.9.5 — 2026-12-19
- Android: the glucose value shows only once in the status bar. The notice sent to the watch is removed after a minute, and the Android 16 live notification (which drew the number twice) is off again. / Android: el valor de glucosa se ve una sola vez en la barra de estado. El aviso que se envía al reloj se retira al minuto, y la notificación en vivo de Android 16 (que dibujaba el número dos veces) vuelve a estar desactivada.

## 2.9.4 — 2026-12-17
- Android: the glucose notification now has high importance (silent), so its icon goes first in the status bar. It uses a new notification channel, “Current level (always visible)”. / Android: la notificación de glucosa ahora tiene importancia alta (sin sonido), así su icono va primero en la barra de estado. Usa un canal nuevo, «Nivel actual (siempre visible)».

## 2.9.3 — 2026-12-17
- Android 16: the live notification shows the number inside its icon, once (no repeated or cut-off number in the status bar). / Android 16: la notificación en vivo muestra el número dentro del icono, una sola vez (sin número repetido ni cortado en la barra de estado).

## 2.9.2 — 2026-12-17
- Android 16: the glucose value no longer appears twice in the status bar (the live notification now uses the app icon next to the number). / Android 16: el valor de glucosa ya no aparece dos veces en la barra de estado (la notificación en vivo usa el icono de la app junto al número).

## 2.9.1 — 2026-12-17
- Android 16 / One UI 8: the permanent notification is now a **live notification**, so the glucose value can show in the status bar, on the lock screen and in the Now Bar / Always On Display. Turn it on in Settings → Notifications → Live notifications. / Android 16 / One UI 8: la notificación permanente ahora es una **notificación en vivo**, así el valor de glucosa puede verse en la barra de estado, en la pantalla de bloqueo y en la Now Bar / Always On Display. Actívala en Ajustes → Notificaciones → Notificaciones en vivo.

## 2.9.0 — 2026-12-17
- **Gadgetbridge is no longer used.** Health measurements are read only from Health Connect (whatever your watch or apps write there); tabs without data stay hidden. Heart rate variability now comes from Health Connect; stress is removed because Health Connect does not offer it. The Huawei guide and the Gadgetbridge setup assistant are gone. / **Ya no se usa Gadgetbridge.** Las mediciones de salud se leen solo de Health Connect (lo que escriban tu reloj o tus apps); las pestañas sin datos siguen ocultas. La variabilidad cardíaca ahora viene de Health Connect; se quitó el estrés porque Health Connect no lo ofrece. Se eliminaron la guía de Huawei y el asistente de Gadgetbridge.

## 2.8.0 — 2026-12-16
- Windows: the main panel has a new **Health** tab with the measurements from your paired phone (heart rate, oxygen, temperature, weight, stress, steps…), following the period chosen at the top (up to 30 days). / Windows: el panel principal tiene una nueva pestaña **Salud** con las mediciones de tu teléfono emparejado (pulso, oxígeno, temperatura, peso, estrés, pasos…), según el periodo elegido arriba (hasta 30 días).

## 2.7.0 — 2026-12-16
- **Pairing without typing**: open “Share with my PC” on the phone and “My phone…” on the PC; the PC finds the phone by itself, both show the same number and you accept on the phone. Typing the code still works. Both apps need this version. / **Emparejar sin escribir**: abre «Compartir con mi PC» en el teléfono y «Mi teléfono…» en el PC; el PC encuentra el teléfono solo, los dos muestran el mismo número y aceptas en el teléfono. Escribir el código sigue funcionando. Las dos apps necesitan esta versión.

## 2.6.2 — 2026-12-16
- Android: **resting heart rate** is now also read from Health Connect (what apps such as Google Fit or Gadgetbridge write there), not only from the Gadgetbridge file. / Android: el **pulso en reposo** ahora también se lee de Health Connect (lo que escriben apps como Google Fit o Gadgetbridge), no solo del archivo de Gadgetbridge.

## 2.6.1 — 2026-12-16
- Measurements with no data are no longer shown: neither their tab on Android nor their block on Windows. They come back by themselves when a watch or device provides them. / Las mediciones sin datos ya no se muestran: ni su pestaña en Android ni su bloque en Windows. Vuelven solas cuando un reloj o aparato las entrega.

## 2.6.0 — 2026-12-16
- **Share with my PC**: the phone can send its glucose and health measurements (everything it has permission to read, last 30 days, with graphs on the PC) to SensorFree for Windows on the same Wi-Fi network. If the phone does not answer, the PC reads your account from the cloud as usual. Pair once with a 12-character code; data is encrypted and nothing goes through the internet. On Windows: tray icon → My phone… / **Compartir con mi PC**: el teléfono puede enviar su glucosa y mediciones de salud (todo lo que tiene permiso para leer, últimos 30 días, con gráficas en el PC) a SensorFree para Windows en la misma red Wi-Fi. Si el teléfono no responde, el PC lee tu cuenta en la nube como siempre. Se empareja una vez con un código de 12 caracteres; los datos van cifrados y nada pasa por internet. En Windows: icono → Mi teléfono…

## 2.5.0 — 2026-12-16
- Android: **guide to connect a Huawei watch** (Settings → Tabs): one step at a time, with a tick on what is already done, including how to get your Huawei ID. See [docs/huawei-watch.md](docs/huawei-watch.md). / Android: **asistente para conectar un reloj Huawei** (Configuración → Pestañas): un paso a la vez, marcando lo ya hecho, con cómo obtener tu identificador de Huawei. Ver [docs/huawei-watch.md](docs/huawei-watch.md).

## 2.4.1 — 2026-12-16
- Android: when Health Connect has no temperature, the **Temperature** tab reads it from the Gadgetbridge file (it is skin temperature, and the tab says so). / Android: cuando Health Connect no tiene temperatura, la pestaña **Temperatura** la lee del archivo de Gadgetbridge (es temperatura de la piel, y la pestaña lo dice).

## 2.4.0 — 2026-12-16
- **Sleep tab (Android)**, read from Health Connect. / **Pestaña de sueño (Android)**, leída de Health Connect.
- **Steps** can now be read from Health Connect (they were only read from Gadgetbridge). This brings in what the Huawei Health app shares. / Los **pasos** ya se pueden leer de Health Connect (antes solo de Gadgetbridge). Así llega lo que comparte la app Salud de Huawei.
- Each tab now asks only for its own permission. / Cada pestaña pide ahora solo su propio permiso.

## 2.3.0 — 2026-12-15
- **Huawei watch via Gadgetbridge (Android)**: Gadgetbridge is a separate free open-source app that connects to the watch. SensorFree asks you to install it and then reads the file it exports. New tabs: resting heart rate, stress, heart rate variability and steps; heart rate, oxygen and temperature can also come from it (Settings → Tabs). Beta: not tested with a real watch. / **Reloj Huawei con Gadgetbridge (Android)**: Gadgetbridge es una app aparte, gratuita y abierta, que se conecta al reloj. SensorFree te pide instalarla y luego lee el archivo que exporta. Pestañas nuevas: pulso en reposo, estrés, variabilidad cardíaca y pasos; pulso, oxígeno y temperatura también pueden venir de ahí (Configuración → Pestañas). Beta: no probado con un reloj real.
- The legal notice is updated and shown again once. / El aviso legal se actualiza y se muestra otra vez una vez.

## 2.2.1 — 2026-12-15
- Legal notice: new clear warning that each company decides its own access methods and may change or close them at any time, so connectivity is not guaranteed. It is shown again once. / Aviso legal: nueva advertencia clara de que cada empresa decide sus métodos de acceso y puede cambiarlos o cerrarlos en cualquier momento, por lo que no se garantiza la conectividad. Se muestra otra vez una vez.

## 2.2.0 — 2026-12-15
- **Tabs**: besides glucose, you can turn on heart rate, blood pressure, blood oxygen, temperature and weight in Settings → Tabs. Each active one appears as its own tab, in parallel with the others. Android reads them from Health Connect (with your permission); the app only shows them, with no medical alerts. / **Pestañas**: además de la glucosa, puedes activar pulso, presión arterial, oxígeno en sangre, temperatura y peso en Configuración → Pestañas. Cada una activa aparece como su propia pestaña, en paralelo con las demás. Android las lee de Health Connect (con tu permiso); la app solo las muestra, sin alertas médicas.
- New glucose sources: **xDrip+** and **Juggluco** (read from the same phone, no account, no internet) and **Tidepool** (also on Windows). / Nuevas fuentes de glucosa: **xDrip+** y **Juggluco** (se leen del mismo teléfono, sin cuenta ni internet) y **Tidepool** (también en Windows).
- The legal notice is updated and shown again once. / El aviso legal se actualiza y se muestra otra vez una vez.

## 2.1.0 — 2026-12-15
- New data sources: **Dexcom** (Share) and **Nightscout**, chosen in Settings → Data source. Same graph, statistics and alerts for all. / Nuevas fuentes de datos: **Dexcom** (Share) y **Nightscout**, elegidas en Configuración → Fuente de datos. La misma gráfica, estadísticas y alertas para todas.
- The legal notice now also mentions Dexcom and Nightscout, so it is shown again once. / El aviso legal ahora menciona también a Dexcom y Nightscout, así que se muestra otra vez una vez.

## 2.0.0 — 2026-12-15
- Glucofree is now **SensorFree**: same idea, ready to support more kinds of sensors. New name, files (`SensorFree.exe`, `SensorFree.apk`) and repository. / Glucofree ahora se llama **SensorFree**: la misma idea, preparada para más tipos de sensores. Nuevo nombre, archivos (`SensorFree.exe`, `SensorFree.apk`) y repositorio.
- Windows: installing it replaces Glucofree and keeps your settings, history and start-with-Windows choice. / Al instalarla sustituye a Glucofree y conserva tu configuración, historial y arranque con Windows.
- Android: it is a new app (`com.sensorfree`), so install it, enter your account again and uninstall Glucofree. / Es una app nueva (`com.sensorfree`): instálala, escribe tu cuenta otra vez y desinstala Glucofree.

## 1.6.1 — 2026-12-15
- The Ko-fi button is now labelled “Donations”, and the README shows a larger button. / El botón de Ko-fi ahora dice «Donaciones» y el README muestra un botón más grande.

## 1.6.0 — 2026-12-15
- Voluntary “Support development” button (Ko-fi) in the README, the PC window and tray menu, and the phone's main screen and menu. It adds no features or support. / Botón voluntario «Apoya el desarrollo» (Ko-fi) en el README, la ventana y el menú del PC, y la pantalla principal y el menú del teléfono. No da funciones ni soporte.

## 1.5.1 — 2026-12-14
- If the connection drops, the app reloads by itself as soon as it comes back (phone and PC). On PC it also retries every 15 seconds while offline. / Si se pierde la señal, la app recarga sola en cuanto vuelve (teléfono y PC). En el PC además reintenta cada 15 segundos mientras no hay conexión.

## 1.5.0 — 2026-12-14
- Same dark card style for the Windows settings window and for both Android screens. / El mismo estilo oscuro de tarjetas en la configuración de Windows y en las dos pantallas de Android.

## 1.4.0 — 2026-12-14
- Windows: redesigned window: a dark dashboard next to the tray with the reading, graph and Summary, Analysis and Day by day tabs. / Ventana rediseñada: un panel oscuro junto a la bandeja con la lectura, la gráfica y las pestañas Resumen, Análisis y Día a día.

## 1.3.0 — 2026-12-14
- Tap (phone) or click (PC) any statistic to see what it means. / Toca (teléfono) o haz clic (PC) en cualquier estadística para ver qué significa.

## 1.2.0 — 2026-12-14
- Android: the main screen shows the reading, graph, statistics and analysis; settings moved to the ☰ menu. / La pantalla principal muestra lectura, gráfica, estadísticas y análisis; la configuración pasa al menú ☰.
- Windows: clicking the floating widget or tray icon opens one window with levels and statistics. / Un clic en el flotante o en el icono abre una ventana con niveles y estadísticas.
- Both download updates themselves: Windows shows progress; Android saves the APK to Downloads for you to tap. / Ambas descargan las actualizaciones: Windows muestra el progreso; Android guarda el APK en Descargas para que lo toques.

## 1.1.2 — 2026-12-14
- Android asks for every permission the first time you open it / Android pide todos los permisos la primera vez que se abre.

## 1.1.1 — 2026-12-14
- Android no longer installs updates itself (Google Play Protect blocked 1.1.0): it notifies you and opens the official
  download page / Android ya no instala las actualizaciones por sí mismo (Google Play Protect bloqueaba la 1.1.0):
  avisa y abre la página oficial de descarga.

## 1.1.0 — 2026-12-14
- Move back through the graph and read any point / Retrocede en la gráfica y consulta cualquier punto.
- Local 90-day history, statistics, advanced analysis and CSV export / Historial local de 90 días, estadísticas, análisis avanzado y exportación a CSV.
- Checks for updates and asks before installing / Busca actualizaciones y pide permiso antes de instalar.
- Windows also notifies when the value changes / Windows también avisa cuando el valor cambia.

## 1.0.2 — 2026-12-14
- The version number is shown inside both apps / El número de versión se ve dentro de las dos apps.
- Updating on Windows keeps your "Start with Windows" choice / Actualizar en Windows respeta tu elección de «Iniciar con Windows».

## 1.0.1 — 2026-12-14
- Windows installs itself and starts with Windows / Windows se instala solo y arranca con Windows.
- Android guides the permissions setup / Android guía la concesión de permisos.

## 1.0.0 — 2026-12-14
- First beta: Android and Windows apps, alerts, watch notifications, English and Spanish, legal notice.
- Primera beta: apps para Android y Windows, alertas, avisos al reloj, español e inglés, aviso legal.
