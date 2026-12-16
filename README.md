# SensorFree

[English](#english) · [Español](#español)

<p align="center">
  <a href="https://ko-fi.com/M3U52CHAYW"><img src="https://ko-fi.com/img/githubbutton_sm.svg" alt="Donations on Ko-fi / Donaciones en Ko-fi" height="48"></a>
</p>
<p align="center"><b>☕ Donations — SensorFree is free. If it helps you, you can make a voluntary donation to support its development. No extras or support in return.</b><br>
<b>☕ Donaciones — SensorFree es gratis. Si te sirve, puedes hacer una donación voluntaria para apoyar su desarrollo. No da extras ni soporte.</b></p>

![SensorFree](docs/panel.png)

> **SensorFree** was previously called **Glucofree**. / **SensorFree** antes se llamaba **Glucofree**.

---

## English

Your FreeStyle Libre glucose level always in sight, on Android and Windows 10/11.

> ## ⚠️ This is NOT a medical app
> **You use it entirely at your own risk and responsibility.** Do not use it to make treatment decisions, and do not
> rely on its alerts for your safety. No warranty; to the fullest extent permitted by law the authors are not liable
> for any harm. Not affiliated with Abbott or Dexcom. **Read the full [legal notice](DISCLAIMER.md) before downloading.**

**Status: beta.** Working with a real LibreLinkUp account on Windows and Android, with watch notifications received on a
Huawei Watch GT 5 Pro. Being tried out over several days (since December 2026).

### Download
Get `SensorFree.exe` (Windows) and `SensorFree.apk` (Android) from [Releases](../../releases). The files are not signed
by a store, so Windows SmartScreen and Android will warn you before running them.

### Data sources
In *Settings → Data source* choose:

- **Libre** — FreeStyle Libre through LibreLinkUp (steps below).
- **Dexcom** — Dexcom Share: use the username and password of the account that has *Share* turned on (add a follower, it can be yourself). Tick *outside the US* if you are not in the United States.
- **Nightscout** — your own Nightscout server: its address and, if it is protected, the API secret or an access token. Nightscout also receives data from Libre, Dexcom, Medtronic and other systems.
- **xDrip+ / Juggluco** (Android) — read from the same phone, no account or internet: open the app and turn on its web server (port 17580).
- **Tidepool** — your Tidepool email and password (data arrives with a delay).

**Share with my PC.** On the phone: *Settings → Share with my PC*. On Windows: tray icon → *My phone…*; the PC finds the phone by itself and you accept on the phone (both show the same number). Typing the code also works. You see glucose and every measurement the phone can read, in the **Health** tab of the main panel and in *My phone…*, up to 30 days. Same Wi-Fi network only, encrypted, no internet. If you use the phone as the glucose source and it does not answer, the PC reads your account as usual.

**Other measurements (Android).** In *Settings → Tabs* you can turn on heart rate, blood pressure, blood oxygen, temperature, weight, steps and sleep. Each active one becomes a tab, shown in parallel with glucose. **Huawei watch:** the Huawei Health app shares only steps, sleep and active calories with Health Connect (seen on version 17.0.11), so for the rest SensorFree can read [Gadgetbridge](https://gadgetbridge.org) (a separate free open-source app that talks to the watch; SensorFree asks you to install it and reads the file it exports). That adds stress and heart rate variability (resting heart rate is read from Health Connect or from Gadgetbridge). Beta: some measurements may stay empty depending on the watch. Step-by-step guide, in the app and in [docs/huawei-watch.md](docs/huawei-watch.md#english). They are read from Health Connect (what your watch or devices write), only with your permission; SensorFree just displays them and raises no medical alerts.

**Connectivity is not guaranteed.** Each company (Abbott, Dexcom, Tidepool, Google…) decides how and when it allows access to its data and can change or close it at any time without notice. If they do, SensorFree may show data late or stop working until an update is released. Always keep your sensor's official app.

### Set up your account
The sensor sends data to the LibreLink app, which uploads it to Abbott's cloud. SensorFree reads it every minute.

1. In **LibreLink**: *Connected apps* → *LibreLinkUp* → invite an email address.
2. Install **LibreLinkUp**, create the account with that email, accept the invitation and terms.
3. Type that email and password into SensorFree.

### Windows
Run `SensorFree.exe` once: after you accept the legal notice it installs itself (no admin rights), adds a Start
menu entry and starts with Windows. Uninstall it from *Settings → Apps*.

Coloured number in the system tray, draggable floating widget, one window with graph and statistics (click the icon or widget), low/high/no-data alerts, start with
Windows. Also notifies when the value changes by more than 15 mg/dL (adjustable). On Windows 11, drag the icon out of the `^` menu onto the taskbar.

### Android 8.0+
It starts again by itself after a reboot. On Huawei phones also set *Settings → Apps → App launch → SensorFree →
Manage manually* and enable all three switches.

The main screen shows the reading, graph and statistics; settings are in the ☰ menu. Number in the status bar and on the lock screen, floating bubble, alerts with snooze. The first time you open it, it
asks for notifications, floating window and background activity. Also remove battery restrictions for SensorFree.

**Watches and bands:** a notification is sent when the value changes by more than 15 mg/dL (adjustable).
**Huawei Watch GT 5 Pro:** in Huawei Health go to *Devices* → your watch → *Notifications*, turn them on and enable
SensorFree. The watch may stay silent while you are using the phone.

### History, statistics and updates
Move back through the graph (PC: mouse wheel; phone: buttons and finger). Statistics include time in range, GMI,
variability, risk indexes, hourly pattern, daily table and CSV export; tap or click any of them to see what it means. The cloud only returns about 12 hours, so history
builds up from the moment you install (kept 90 days, only on your device). The apps check GitHub once a day for a new
version and download it if you agree: Windows installs it; Android saves the APK to Downloads and you tap it to install (Android 9 and older use the browser).

### Privacy
No servers of our own, no telemetry: the apps only talk to `*.libreview.io` and, to look for updates (you can turn it
off), to GitHub. The password is stored encrypted. The reading history is a plain file on your own device.

---

## Español

Tu nivel de glucosa FreeStyle Libre siempre a la vista, en Android y en Windows 10/11.

> ## ⚠️ Esta NO es una aplicación médica
> **La usas totalmente bajo tu propia responsabilidad y riesgo.** No la uses para decidir tratamientos ni dependas
> de sus alertas para tu seguridad. Sin garantías; en la máxima medida permitida por la ley los autores no responden
> de ningún daño. No está afiliada a Abbott ni a Dexcom. **Lee el [aviso legal](DISCLAIMER.md) completo antes de descargar.**

**Estado: beta.** Funciona con una cuenta real de LibreLinkUp en Windows y Android, y los avisos llegan a un
Huawei Watch GT 5 Pro. En periodo de prueba durante varios días (desde diciembre de 2026).

### Descarga
Baja `SensorFree.exe` (Windows) y `SensorFree.apk` (Android) desde [Releases](../../releases). No están firmados por
una tienda, así que Windows SmartScreen y Android te avisarán antes de abrirlos.

### Fuentes de datos
En *Configuración → Fuente de datos* elige:

- **Libre** — FreeStyle Libre mediante LibreLinkUp (pasos abajo).
- **Dexcom** — Dexcom Share: usa el usuario y la contraseña de la cuenta que tenga *Share* activado (añade un seguidor, puede ser tú). Marca *fuera de EE. UU.* si no estás en Estados Unidos.
- **Nightscout** — tu propio servidor Nightscout: su dirección y, si está protegido, el API secret o un token de acceso. Nightscout también recibe datos de Libre, Dexcom, Medtronic y otros sistemas.
- **xDrip+ / Juggluco** (Android) — se leen del mismo teléfono, sin cuenta ni internet: abre la app y activa su servidor web (puerto 17580).
- **Tidepool** — tu correo y contraseña de Tidepool (los datos llegan con retraso).

**Compartir con mi PC.** En el teléfono: *Configuración → Compartir con mi PC*. En Windows: icono → *Mi teléfono…*; el PC encuentra el teléfono solo y tú aceptas en el teléfono (los dos muestran el mismo número). También puedes escribir el código. Ves la glucosa y todas las mediciones que el teléfono puede leer, en la pestaña **Salud** del panel principal y en *Mi teléfono…*, hasta 30 días. Solo en la misma red Wi-Fi, cifrado y sin internet. Si usas el teléfono como fuente de glucosa y no responde, el PC lee tu cuenta como siempre.

**Otras mediciones (Android).** En *Configuración → Pestañas* puedes activar pulso, presión arterial, oxígeno en sangre, temperatura, peso, pasos y sueño. Cada una activa es una pestaña, en paralelo con la glucosa. **Reloj Huawei:** la app Salud de Huawei solo comparte pasos, sueño y calorías activas con Health Connect (visto en la versión 17.0.11), así que para lo demás SensorFree puede leer [Gadgetbridge](https://gadgetbridge.org) (una app aparte, gratuita y abierta, que habla con el reloj; SensorFree te pide instalarla y lee el archivo que exporta). Eso agrega estrés y variabilidad cardíaca (el pulso en reposo se lee de Health Connect o de Gadgetbridge). Beta: según el reloj, algunas mediciones pueden quedar vacías. Guía paso a paso, en la app y en [docs/huawei-watch.md](docs/huawei-watch.md#español). Se leen de Health Connect (lo que escriben tu reloj o tus aparatos), solo con tu permiso; SensorFree las muestra y no da alertas médicas.

**La conectividad no está garantizada.** Cada empresa (Abbott, Dexcom, Tidepool, Google…) decide cómo y cuándo permite el acceso a sus datos y puede cambiarlo o cerrarlo en cualquier momento y sin avisar. Si lo hacen, SensorFree puede mostrar datos con retraso o dejar de funcionar hasta que se publique una actualización. Mantén siempre la app oficial de tu sensor.

### Preparar la cuenta
El sensor envía los datos a la app LibreLink, que los sube a la nube de Abbott. SensorFree los lee cada minuto.

1. En **LibreLink**: *Apps conectadas* → *LibreLinkUp* → invita a un correo.
2. Instala **LibreLinkUp**, crea la cuenta con ese correo y acepta la invitación y los términos.
3. Escribe ese correo y contraseña en SensorFree.

### Windows
Abre `SensorFree.exe` una vez: al aceptar el aviso legal se instala solo (sin permisos de administrador), se añade
al menú Inicio y arranca con Windows. Se desinstala desde *Configuración → Aplicaciones*.

Número con color en la bandeja, widget flotante que se arrastra, una ventana con gráfica y estadísticas (clic en el icono o el flotante), alertas de baja/alta/sin datos
e inicio con Windows. Avisa también cuando el valor cambia más de 15 mg/dL (ajustable). En Windows 11 arrastra el icono desde la flecha `^` hasta la barra de tareas.

### Android 8.0+
Vuelve a arrancar solo al reiniciar el teléfono. En teléfonos Huawei ve además a *Ajustes → Aplicaciones → Inicio
de aplicaciones → SensorFree → Gestionar manualmente* y activa los tres interruptores.

La pantalla principal muestra lectura, gráfica y estadísticas; la configuración está en el menú ☰. Número en la barra de estado y en la pantalla de bloqueo, burbuja flotante y alertas con «silenciar». La primera vez que la
abres pide notificaciones, ventana flotante y segundo plano. Quita también las restricciones de batería a SensorFree.

**Relojes y pulseras:** envía una notificación cuando el valor cambia más de 15 mg/dL (ajustable).
**Huawei Watch GT 5 Pro:** en Huawei Health ve a *Dispositivos* → tu reloj → *Notificaciones*, actívalas y marca
SensorFree. El reloj puede no avisar mientras estás usando el teléfono.

### Historial, estadísticas y actualizaciones
Retrocede en la gráfica (PC: rueda del ratón; teléfono: botones y dedo). Las estadísticas incluyen tiempo en rango, GMI,
variabilidad, índices de riesgo, patrón por hora, resumen diario y exportación a CSV; toca o haz clic en cualquiera para ver qué significa. La nube solo entrega unas 12 horas,
así que el historial se acumula desde que instalas (90 días, solo en tu equipo). Las apps consultan GitHub una vez al día
por si hay versión nueva y la descargan si aceptas: Windows la instala; Android guarda el APK en Descargas y lo tocas para instalarlo (Android 9 y anteriores usan el navegador).

### Privacidad
Sin servidores propios ni telemetría: las apps solo hablan con `*.libreview.io` y, para buscar actualizaciones (se puede
desactivar), con GitHub. La contraseña se guarda cifrada. El historial de lecturas es un archivo en tu propio equipo.

---

## Versions / Versiones

Current version in [VERSION](VERSION), history in [CHANGELOG.md](CHANGELOG.md).
Versión actual en [VERSION](VERSION), historial en [CHANGELOG.md](CHANGELOG.md).

## Build / Compilar

```bash
dotnet run --project windows/Tests
dotnet publish windows/SensorFree -c Release -r win-x64 --self-contained -p:PublishSingleFile=true -p:IncludeNativeLibrariesForSelfExtract=true -o dist
cd android && ./gradlew testDebugUnitTest assembleRelease
```

## Credits / Créditos

Inspired by / Inspirado en [F1ATB/Gluco-Monitor](https://github.com/F1ATB/Gluco-Monitor). Protocol cross-checked with
[nightscout-librelink-up](https://github.com/timoschlueter/nightscout-librelink-up). [MIT License](LICENSE).
