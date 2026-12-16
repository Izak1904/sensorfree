package com.sensorfree

import android.app.Activity
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.Switch

private const val ASK_BACKGROUND = 1
private const val BACKGROUND_HEALTH = "android.permission.health.READ_HEALTH_DATA_IN_BACKGROUND"

/** Activa el envío de datos al PC de la misma red y muestra el código para emparejarlo. */
class ShareActivity : Activity() {
    private lateinit var prefs: Prefs

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        L.set(prefs.language)
        draw()
    }

    private var question: android.app.AlertDialog? = null

    /** Mientras esta pantalla está abierta, un PC de la red puede pedir emparejarse. */
    override fun onResume() {
        super.onResume()
        Lan.prompt = Lan.PairPrompt { pc, number, answer -> runOnUiThread { ask(pc, number, answer) } }
    }

    override fun onPause() {
        Lan.prompt = null
        question?.dismiss()
        super.onPause()
    }

    private fun ask(pc: String, number: String, answer: (Boolean) -> Unit) {
        if (Lan.prompt == null) return answer(false)
        var accepted = false
        question?.dismiss()
        question = android.app.AlertDialog.Builder(this)
            .setTitle(L.t("¿Emparejar con «$pc»?", "Pair with \"$pc\"?"))
            .setMessage(L.t("Acepta solo si en ese PC ves este mismo número:\n\n${number.chunked(3).joinToString(" ")}\n\nPodrá ver tu glucosa y tus datos de salud.",
                "Accept only if that PC shows this same number:\n\n${number.chunked(3).joinToString(" ")}\n\nIt will be able to see your glucose and health data."))
            .setPositiveButton(L.t("Aceptar", "Accept")) { _, _ -> accepted = true }
            .setNegativeButton(L.t("No", "No"), null)
            .setOnDismissListener { answer(accepted) }
            .show()
    }

    private fun draw() {
        val column = column()
        val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, 0, 0, dp(10)) }
        header.addView(pill(L.t("← Volver", "← Back")) { finish() }, LinearLayout.LayoutParams(-2, -2))
        header.addView(text(L.t("Compartir con mi PC", "Share with my PC"), 19f, bold = true).apply { setPadding(dp(14), 0, 0, 0) })
        column.addView(header)

        val card = column.card()
        card.addView(Switch(this).apply {
            text = L.t("Enviar mis datos a mi PC", "Send my data to my PC")
            textSize = 16f
            isChecked = prefs.share
            setOnCheckedChangeListener { _, on -> turn(on) }
        }, LinearLayout.LayoutParams(-1, -2))
        card.addView(text(L.t(
            "Solo dentro de tu red Wi-Fi y cifrado. Nada pasa por internet. Solo lo puede leer un PC al que le escribas el código.",
            "Only inside your Wi-Fi network, and encrypted. Nothing goes through the internet. Only a PC where you type the code can read it."
        ), 13f, MUTED).apply { setPadding(0, dp(6), 0, 0) })

        card.addView(text(L.t(
            "Se envía tu glucosa y todas las mediciones que SensorFree pueda leer (con los permisos ya dados), de los últimos 30 días.",
            "It sends your glucose and every measurement SensorFree can read (with the permissions already given), from the last 30 days."
        ), 13f, MUTED).apply { setPadding(0, dp(6), 0, 0) })

        if (prefs.share) {
            val pair = column.card(L.t("Emparejar", "Pair"))
            pair.addView(text(L.t("En el PC: icono de SensorFree → «Mi teléfono…», con esta pantalla abierta. El PC encuentra el teléfono solo y aquí te pedirá aceptar.",
                "On the PC: SensorFree icon → \"My phone…\", keeping this screen open. The PC finds the phone by itself and you accept it here."), 14f))
            pair.addView(text(L.t("Si no lo encuentra, escribe en el PC este código:", "If it does not find it, type this code on the PC:"), 13f, MUTED).apply { setPadding(0, dp(12), 0, 0) })
            pair.addView(text(Lan.pretty(prefs.shareCode), 30f, bold = true).apply { gravity = Gravity.CENTER; setPadding(0, dp(14), 0, dp(10)); setTextIsSelectable(true) })
            val ip = Lan.addresses()
            pair.addView(text(
                if (ip.isEmpty()) L.t("El teléfono no está en una red Wi-Fi.", "The phone is not on a Wi-Fi network.")
                else L.t("Si el PC no lo encuentra solo, escribe allí esta dirección: ", "If the PC cannot find it, type this address there: ") + ip.joinToString(), 13f, MUTED
            ))
            pair.addView(pill(L.t("Cambiar el código (desempareja el PC)", "Change the code (unpairs the PC)")) {
                prefs.shareCode = Lan.newCode()
                GlucoseService.start(this, GlucoseService.ACTION_SHARE)
                draw()
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })

            if (needsBackground()) {
                val health = column.card(L.t("Datos de salud con la pantalla apagada", "Health data with the screen off"))
                health.addView(text(L.t(
                    "Para enviar pulso, pasos y demás de Health Connect mientras no usas la app, Android pide un permiso aparte.",
                    "To send heart rate, steps and the rest from Health Connect while you are not using the app, Android asks for a separate permission."
                ), 13f, MUTED))
                health.addView(pill(L.t("Dar permiso", "Allow"), true) { requestPermissions(arrayOf(BACKGROUND_HEALTH), ASK_BACKGROUND) }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
            }
        }
        show(column)
    }

    private fun needsBackground() = Build.VERSION.SDK_INT >= 34 && prefs.metrics.isNotEmpty() &&
        checkSelfPermission(BACKGROUND_HEALTH) != android.content.pm.PackageManager.PERMISSION_GRANTED

    private fun turn(on: Boolean) {
        prefs.share = on
        if (on && prefs.shareCode.isEmpty()) prefs.shareCode = Lan.newCode()
        prefs.running = prefs.glucoseOn || on
        GlucoseService.start(this, if (prefs.running) GlucoseService.ACTION_SHARE else GlucoseService.ACTION_STOP)
        draw()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        draw()
    }
}
