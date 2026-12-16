# Huawei watch with SensorFree / Reloj Huawei con SensorFree

[English](#english) · [Español](#español)

## English

SensorFree reads a Huawei watch through [Gadgetbridge](https://gadgetbridge.org), a separate free app. Neither is affiliated with Huawei. In the app: *Settings → Guide: connect a Huawei watch*.

**Read this first.** While the watch is in Gadgetbridge, the Huawei Health app does not manage it and some watch features are lost. Going back to Huawei Health may force you to reset the watch.

### Get your Huawei ID

A 17-digit number. It lets Gadgetbridge pair without resetting the watch.

**On a computer (easiest)**

1. Open <https://cloud.huawei.com/> and sign in.
2. Press F12.
3. Chrome or Edge: *Application* tab → *Cookies*. Firefox: *Storage* tab → *Cookies*. Choose `https://cloud.huawei.com`.
4. Copy the value of the `userId` row.

Copy only that row. The others give access to your account: never share them.

**Over USB with adb (advanced)**, while the Huawei Health app is running:

```
adb logcat -d | grep huid=
```

These methods come from the [Gadgetbridge pairing guide](https://gadgetbridge.org/basics/pairing/huawei-honor-pairing/), which also covers rooted phones. They can stop working if Huawei changes its site or app.

### Pair and send the data

1. Do **not** unpair the watch in Huawei Health or remove it from Bluetooth. Force-stop the app.
2. In Gadgetbridge add a device. Long-press the watch → authentication settings → Huawei account → enter the number. Then tap the watch.
3. If the watch asks to reset or erase data, cancel.
4. In Gadgetbridge turn on: auto export of the database (1 hour), auto fetch of activity data, Health Connect export with sync after device sync, and in the watch's Health settings heart rate, SpO₂ and temperature.
5. In SensorFree choose the exported file and allow Health Connect.

SensorFree is not a medical app. The temperature shown from the watch is skin temperature, not body temperature.

## Español

SensorFree lee un reloj Huawei mediante [Gadgetbridge](https://gadgetbridge.org), una app aparte y gratuita. Ninguna está asociada a Huawei. En la app: *Configuración → Asistente: conectar reloj Huawei*.

**Lee esto primero.** Mientras el reloj esté en Gadgetbridge, la app Salud de Huawei no lo maneja y algunas funciones del reloj se pierden. Volver a la app de Huawei puede obligarte a restablecer el reloj.

### Obtener tu identificador de Huawei

Es un número de 17 dígitos. Permite que Gadgetbridge empareje sin restablecer el reloj.

**En un computador (lo más fácil)**

1. Abre <https://cloud.huawei.com/> y entra con tu cuenta.
2. Pulsa F12.
3. Chrome o Edge: pestaña *Application* → *Cookies*. Firefox: pestaña *Almacenamiento* → *Cookies*. Elige `https://cloud.huawei.com`.
4. Copia el valor de la fila `userId`.

Copia solo esa fila. Las demás dan acceso a tu cuenta: no las compartas nunca.

**Por USB con adb (avanzado)**, con la app Salud de Huawei abierta:

```
adb logcat -d | grep huid=
```

Estos métodos vienen de la [guía de emparejamiento de Gadgetbridge](https://gadgetbridge.org/basics/pairing/huawei-honor-pairing/), que también explica el caso de teléfonos con root. Pueden dejar de funcionar si Huawei cambia su web o su app.

### Emparejar y enviar los datos

1. **No** desvincules el reloj en la app Salud de Huawei ni lo borres del Bluetooth. Fuerza la detención de la app.
2. En Gadgetbridge añade un dispositivo. Mantén pulsado el reloj → ajustes de autenticación → Cuenta de Huawei → escribe el número. Después toca el reloj.
3. Si el reloj pide restablecerse o borrar datos, cancela.
4. En Gadgetbridge activa: exportación automática de la base de datos (1 hora), extracción automática de datos de actividad, exportación a Health Connect con sincronización tras la del dispositivo, y en los ajustes de Salud del reloj el pulso, SpO₂ y temperatura.
5. En SensorFree elige el archivo exportado y permite Health Connect.

SensorFree no es una aplicación médica. La temperatura que se muestra del reloj es la de la piel, no la corporal.
