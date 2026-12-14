package com.glucofree

import android.app.Activity
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast

/** Cuenta, umbrales, opciones y permisos. */
class SettingsActivity : Activity() {
    private lateinit var prefs: Prefs
    private lateinit var permissions: Permissions

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        L.set(prefs.language)
        permissions = Permissions(this, prefs)
        val column = column()

        fun <T : View> add(view: T): T {
            column.addView(view, LinearLayout.LayoutParams(-1, -2))
            return view
        }
        fun label(text: String, size: Float = 14f) = add(TextView(this).apply {
            this.text = text
            textSize = size
            setTextColor(MUTED)
        })
        fun field(title: String, initial: String, type: Int): EditText {
            label(title, 12f)
            return add(EditText(this).apply { inputType = type; setText(initial); setSingleLine() })
        }
        fun number(title: String, initial: Int) = field(title, initial.toString(), InputType.TYPE_CLASS_NUMBER)
        fun check(title: String, on: Boolean) = add(CheckBox(this).apply { text = title; isChecked = on })
        fun button(title: String, click: () -> Unit) = add(Button(this).apply { text = title; setOnClickListener { click() } })

        button(L.t("← Volver", "← Back")) { finish() }
        label(L.t("\nCuenta LibreLinkUp", "\nLibreLinkUp account"), 18f)
        val email = field(L.t("Correo", "Email"), prefs.email, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS)
        val password = field(L.t("Contraseña", "Password"), "", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        if (prefs.hasPassword) password.hint = L.t("(guardada)", "(saved)")

        label(L.t("\nAjustes (umbrales en mg/dL)", "\nSettings (thresholds in mg/dL)"), 18f)
        val limits = prefs.limits
        val urgent = number(L.t("Muy baja", "Very low"), limits.urgentLow)
        val low = number(L.t("Baja", "Low"), limits.low)
        val high = number(L.t("Alta", "High"), limits.high)
        val stale = number(L.t("Sin datos tras (min)", "No data after (min)"), limits.staleMinutes)
        val repeat = number(L.t("Repetir alerta cada (min)", "Repeat alert every (min)"), prefs.repeatMinutes)
        label(L.t("Idioma", "Language"), 12f)
        val languages = listOf("auto", "es", "en")
        val language = add(Spinner(this).apply {
            adapter = ArrayAdapter(this@SettingsActivity, android.R.layout.simple_spinner_dropdown_item, listOf("Auto", "Español", "English"))
            setSelection(languages.indexOf(prefs.language).coerceAtLeast(0))
        })
        val mmol = check(L.t("Mostrar en mmol/L", "Show in mmol/L"), prefs.mmol)
        val alerts = check(L.t("Alertas", "Alerts"), prefs.alerts)
        val sound = check(L.t("Alertas con sonido", "Alert sounds"), prefs.sound)
        val bubble = check(L.t("Ventana flotante", "Floating bubble"), prefs.bubble)
        val demo = check(L.t("Modo demostración (datos inventados)", "Demo mode (made-up data)"), prefs.demo)

        val watch = check(L.t("Enviar al reloj cuando el valor cambie", "Send to watch when the value changes"), prefs.watch)
        val delta = number(L.t("Cambio para avisar al reloj (mg/dL)", "Change that notifies the watch (mg/dL)"), prefs.watchDelta)

        val updates = check(L.t("Buscar actualizaciones automáticamente", "Check for updates automatically"), prefs.checkUpdates)

        button(L.t("Guardar e iniciar", "Save and start")) {
            val new = Limits(
                urgent.text.toString().toIntOrNull() ?: 0, low.text.toString().toIntOrNull() ?: 0,
                high.text.toString().toIntOrNull() ?: 0, stale.text.toString().toIntOrNull() ?: 0
            )
            if (new.urgentLow !in 40..80 || new.low !in 60..120 || new.high !in 120..400 ||
                new.urgentLow >= new.low || new.low >= new.high || new.staleMinutes !in 5..60
            ) {
                toast(L.t("Revisa los umbrales: muy baja 40-80, baja 60-120, alta 120-400, sin datos 5-60.", "Check thresholds: very low 40-80, low 60-120, high 120-400, no data 5-60."))
                return@button
            }
            prefs.limits = new
            prefs.repeatMinutes = (repeat.text.toString().toIntOrNull() ?: 15).coerceIn(5, 120)
            prefs.email = email.text.toString().trim()
            if (password.text.isNotEmpty()) {
                prefs.password = password.text.toString()
                password.setText("")
                password.hint = L.t("(guardada)", "(saved)")
            }
            prefs.mmol = mmol.isChecked
            prefs.alerts = alerts.isChecked
            prefs.sound = sound.isChecked
            prefs.bubble = bubble.isChecked
            prefs.demo = demo.isChecked
            prefs.checkUpdates = updates.isChecked
            prefs.watch = watch.isChecked
            prefs.watchDelta = (delta.text.toString().toIntOrNull() ?: 15).coerceIn(5, 100)
            val languageChanged = prefs.language != languages[language.selectedItemPosition]
            prefs.language = languages[language.selectedItemPosition]
            L.set(prefs.language)
            prefs.running = true
            GlucoseService.start(this, GlucoseService.ACTION_RELOAD)
            toast(L.t("Guardado", "Saved"))
            if (languageChanged) recreate() else permissions.requestMissing()
        }
        button(L.t("Detener", "Stop")) { GlucoseService.start(this, GlucoseService.ACTION_STOP) }

        label(L.t("\nPermisos necesarios", "\nRequired permissions"), 18f)
        button(L.t("Permitir ventana flotante", "Allow floating bubble")) { permissions.askOverlay() }
        button(L.t("Permitir funcionar en segundo plano", "Allow background activity")) { permissions.askBattery() }

        show(column)
    }

    override fun onResume() {
        super.onResume()
        permissions.onResume()
    }

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()
}
