package com.sensorfree

import android.app.Activity
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PersistableBundle
import android.text.InputType
import android.view.Gravity
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast

private const val PICK_FILE = 1
private const val ASK_HEALTH = 2

/** Lo que se leyó del teléfono para saber qué pasos ya están hechos. */
private class SetupState(val installed: Boolean, val file: Boolean, val found: List<Pair<Vital, Int>>, val health: MetricStatus)

/** Identificador de la cuenta Huawei: 17 dígitos. */
fun isHuaweiId(value: String) = value.length == 17 && value.all { it in '0'..'9' }

/** Asistente para conectar un reloj Huawei con Gadgetbridge, un paso a la vez, marcando lo que ya está hecho. */
class SetupActivity : Activity() {
    private lateinit var prefs: Prefs
    private lateinit var column: LinearLayout
    private var state: SetupState? = null
    private var generation = 0
    private val wanted = setOf(Vital.HEART, Vital.OXYGEN, Vital.TEMPERATURE, Vital.STEPS, Vital.SLEEP)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        L.set(prefs.language)
        column = column()
        show(column)
    }

    override fun onResume() {
        super.onResume()
        check()
    }

    /** Vuelve a mirar el teléfono en segundo plano y redibuja. */
    private fun check() {
        val mine = ++generation
        if (state == null) draw()
        Thread {
            val installed = GadgetbridgeMetrics.installed(this)
            val provider = GadgetbridgeMetrics(this, prefs)
            val file = prefs.gbFile.isNotEmpty() && runCatching { contentResolver.openInputStream(Uri.parse(prefs.gbFile))!!.close() }.isSuccess
            val now = System.currentTimeMillis()
            val found = if (!file) emptyList() else listOf(Vital.HEART, Vital.OXYGEN, Vital.TEMPERATURE, Vital.STEPS, Vital.STRESS, Vital.HRV).map { v ->
                v to runCatching { provider.read(v, now - 48L * 3_600_000, now).size }.getOrDefault(0)
            }.filter { it.second > 0 }
            val health = runCatching { HealthConnectMetrics(this).status(wanted) }.getOrDefault(MetricStatus.UNAVAILABLE)
            runOnUiThread {
                if (mine != generation || isFinishing || isDestroyed) return@runOnUiThread
                state = SetupState(installed, file, found, health)
                draw()
            }
        }.start()
    }

    private fun draw() {
        column.removeAllViews()
        val s = state
        val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, 0, 0, dp(10)) }
        header.addView(pill(L.t("← Volver", "← Back")) { finish() }, LinearLayout.LayoutParams(-2, -2))
        header.addView(text(L.t("Conectar reloj Huawei", "Connect a Huawei watch"), 19f, bold = true).apply { setPadding(dp(14), 0, 0, 0) })
        column.addView(header)

        val warning = column.card(L.t("Antes de empezar", "Before you start"))
        warning.body(L.t(
            "Se usa Gadgetbridge, una app aparte y gratuita. Mientras el reloj esté en ella, la app Salud de Huawei no lo maneja y algunas funciones del reloj se pierden. Volver a la app de Huawei puede obligarte a restablecer el reloj. Si no quieres ese riesgo, no sigas.",
            "This uses Gadgetbridge, a separate free app. While the watch is in it, the Huawei Health app does not manage it and some watch features are lost. Going back to Huawei's app may force you to reset the watch. If you do not want that risk, stop here."
        ))
        if (s == null) {
            column.card().body(L.t("Revisando el teléfono…", "Checking the phone…"))
            return
        }
        val paired = s.found.isNotEmpty()

        var card = step(1, L.t("Instalar Gadgetbridge", "Install Gadgetbridge"), s.installed)
        if (!s.installed) {
            card.body(L.t("Se descarga de F-Droid, no está en Google Play.", "It is downloaded from F-Droid; it is not on Google Play."))
            card.action(L.t("Descargar Gadgetbridge", "Download Gadgetbridge"), true) { open(GadgetbridgeMetrics.INSTALL_URL) }
        }

        card = step(2, L.t("Obtener tu identificador de Huawei", "Get your Huawei ID"), paired)
        if (!paired) {
            card.body(L.t(
                "Sirve para emparejar sin restablecer el reloj. Es un número de 17 dígitos. En un computador:\n\n" +
                    "1. Abre cloud.huawei.com con Chrome, Edge o Firefox y entra con tu cuenta.\n" +
                    "2. Pulsa la tecla F12.\n" +
                    "3. Chrome o Edge: pestaña «Application» → «Cookies». Firefox: pestaña «Almacenamiento» → «Cookies». Elige https://cloud.huawei.com.\n" +
                    "4. Busca la fila «userId» y copia su valor.\n\n" +
                    "No es tu contraseña, pero no lo compartas. No copies ni compartas las otras filas: dan acceso a tu cuenta.",
                "It lets you pair without resetting the watch. It is a 17-digit number. On a computer:\n\n" +
                    "1. Open cloud.huawei.com in Chrome, Edge or Firefox and sign in.\n" +
                    "2. Press the F12 key.\n" +
                    "3. Chrome or Edge: \"Application\" tab → \"Cookies\". Firefox: \"Storage\" tab → \"Cookies\". Choose https://cloud.huawei.com.\n" +
                    "4. Find the \"userId\" row and copy its value.\n\n" +
                    "It is not your password, but do not share it. Do not copy or share the other rows: they give access to your account."
            ))
            val input = EditText(this).apply {
                inputType = InputType.TYPE_CLASS_NUMBER
                hint = L.t("Escribe aquí el número", "Type the number here")
                textSize = 16f
                background = rounded(CHIP, 10)
                setPadding(dp(12), dp(11), dp(12), dp(11))
            }
            card.addView(input, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
            card.action(L.t("Comprobar y copiar", "Check and copy")) { copyId(input.text.toString().filterNot { it.isWhitespace() }) }
        }

        card = step(3, L.t("Emparejar el reloj", "Pair the watch"), paired)
        if (!paired) {
            card.body(L.t(
                "• No desvincules el reloj en la app de Huawei ni lo borres del Bluetooth. Solo ciérrala (Ajustes → Aplicaciones → Salud → Forzar detención).\n" +
                    "• Abre Gadgetbridge y añade un dispositivo.\n" +
                    "• Mantén pulsado tu reloj → «Ajustes de autenticación» → «Cuenta de Huawei» → pega el número y acepta.\n" +
                    "• Vuelve y toca tu reloj para emparejar.\n" +
                    "• Si el reloj pide restablecerse o borrar datos, cancela.",
                "• Do not unpair the watch in Huawei's app or remove it from Bluetooth. Just close the app (Settings → Apps → Health → Force stop).\n" +
                    "• Open Gadgetbridge and add a device.\n" +
                    "• Long-press your watch → \"Authentication settings\" → \"Huawei account\" → paste the number and accept.\n" +
                    "• Go back and tap your watch to pair.\n" +
                    "• If the watch asks to reset or erase data, cancel."
            ))
            if (s.installed) card.action(L.t("Abrir Gadgetbridge", "Open Gadgetbridge")) { openGadgetbridge() }
        }

        val exporting = s.file && paired
        card = step(4, L.t("Enviar los datos a SensorFree", "Send the data to SensorFree"), exporting)
        if (!exporting) {
            card.body(L.t(
                "En Gadgetbridge:\n" +
                    "• Ajustes → Automatizaciones → «Exportar base de datos automáticamente»: actívala, elige un archivo y pon 1 hora. Toca «Ejecutar ahora».\n" +
                    "• Ajustes → Automatizaciones → «Extracción automática de datos de actividad»: actívala.\n" +
                    "• Ajustes → Integraciones externas → Health Connect: actívala y también «Sincronizar tras la sincronización del dispositivo».\n" +
                    "• Ajustes del reloj → Salud: enciende pulso, SpO₂ y temperatura.\n\n" +
                    "Después elige aquí el mismo archivo. Las primeras mediciones pueden tardar un rato.",
                "In Gadgetbridge:\n" +
                    "• Settings → Automations → \"Auto export database\": turn it on, pick a file and set 1 hour. Tap \"Run now\".\n" +
                    "• Settings → Automations → \"Auto fetch activity data\": turn it on.\n" +
                    "• Settings → External integrations → Health Connect: turn it on, and also \"Sync after device sync\".\n" +
                    "• Watch settings → Health: turn on heart rate, SpO₂ and temperature.\n\n" +
                    "Then choose that same file here. The first measurements may take a while."
            ))
            if (s.installed) card.action(L.t("Abrir Gadgetbridge", "Open Gadgetbridge")) { openGadgetbridge() }
            if (s.file) card.body(L.t("Archivo elegido, pero todavía sin mediciones de los últimos 2 días.", "File chosen, but no measurements from the last 2 days yet."))
        }
        card.action(if (s.file) L.t("Cambiar el archivo", "Change the file") else L.t("Elegir el archivo", "Choose the file"), !s.file) { pickFile() }
        if (paired) card.body(L.t("Encontrado (últimas 48 h): ", "Found (last 48 h): ") + s.found.joinToString { "${it.first.title} ${it.second}" })

        val allowed = s.health == MetricStatus.READY
        card = step(5, L.t("Permitir leer Health Connect", "Allow reading Health Connect"), allowed)
        when (s.health) {
            MetricStatus.READY -> {}
            MetricStatus.NEEDS_PERMISSION -> card.action(L.t("Dar permiso", "Allow"), true) { requestHealthPermissions(wanted, ASK_HEALTH) }
            MetricStatus.NEEDS_APP -> card.action(L.t("Instalar Health Connect", "Install Health Connect")) { open("market://details?id=${HealthConnectMetrics.PACKAGE}") }
            else -> card.body(L.t("Este teléfono no tiene Health Connect. Las pestañas pueden leer solo del archivo.", "This phone has no Health Connect. Tabs can read from the file only."))
        }

        column.addView(pill(L.t("Activar las pestañas de salud", "Turn on the health tabs"), true) {
            prefs.metrics = prefs.metrics + setOf(Vital.HEART, Vital.OXYGEN, Vital.TEMPERATURE, Vital.STEPS, Vital.STRESS, Vital.HRV)
            prefs.healthSource = if (s.health == MetricStatus.UNAVAILABLE) Prefs.GADGETBRIDGE else Prefs.HEALTH_CONNECT
            toast(L.t("Pestañas activadas", "Tabs turned on"))
            finish()
        }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
        column.addView(text(L.t(
            "SensorFree no es una aplicación médica ni está asociada a Huawei ni a Gadgetbridge.",
            "SensorFree is not a medical app and is not affiliated with Huawei or Gadgetbridge."
        ), 12f, MUTED).apply { setPadding(dp(4), dp(4), dp(4), dp(8)) })
    }

    private fun step(number: Int, title: String, done: Boolean) = column.card((if (done) "✔  " else "$number.  ") + title)

    private fun LinearLayout.body(value: String) = addView(text(value, 14f, MUTED).apply { setPadding(0, dp(6), 0, 0) })

    private fun LinearLayout.action(title: String, primary: Boolean = false, click: () -> Unit) =
        addView(pill(title, primary, click), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })

    private fun copyId(id: String) {
        if (!isHuaweiId(id)) return toast(L.t("Deben ser 17 dígitos. Escribiste ${id.length}.", "It must be 17 digits. You typed ${id.length}."))
        // No se guarda: solo se copia, marcado como dato sensible.
        val clip = ClipData.newPlainText("Huawei ID", id)
        if (Build.VERSION.SDK_INT >= 33) clip.description.extras = PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true) }
        (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(clip)
        toast(L.t("Copiado. Pégalo en Gadgetbridge.", "Copied. Paste it in Gadgetbridge."))
    }

    private fun open(url: String) {
        runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
    }

    private fun openGadgetbridge() {
        val intent = GadgetbridgeMetrics.PACKAGES.firstNotNullOfOrNull { packageManager.getLaunchIntentForPackage(it) }
        if (intent != null) startActivity(intent) else toast(L.t("No se pudo abrir Gadgetbridge.", "Could not open Gadgetbridge."))
    }

    private fun pickFile() {
        startActivityForResult(
            Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION), PICK_FILE
        )
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        val picked = data?.data
        if (requestCode == PICK_FILE && resultCode == RESULT_OK && picked != null) {
            runCatching { contentResolver.takePersistableUriPermission(picked, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            prefs.gbFile = picked.toString()
        }
        // onResume vuelve a revisar.
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        check()
    }

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()
}
