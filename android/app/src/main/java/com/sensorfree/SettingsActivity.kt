package com.sensorfree

import android.app.Activity
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.widget.Button
import android.view.Gravity
import android.widget.Switch
import android.widget.EditText
import android.widget.LinearLayout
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

        val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, 0, 0, dp(10)) }
        header.addView(pill(L.t("← Volver", "← Back")) { finish() }, LinearLayout.LayoutParams(-2, -2))
        header.addView(text(L.t("Configuración", "Settings"), 21f, bold = true).apply { setPadding(dp(14), 0, 0, 0) })
        column.addView(header)

        var card = column.card(L.t("Pestañas", "Tabs"))
        val glucoseTab = card.let { c -> Switch(this).apply { text = L.t("Glucosa", "Glucose"); isChecked = prefs.glucoseOn; textSize = 15f; setPadding(0, dp(12), 0, dp(12)); c.addView(this, LinearLayout.LayoutParams(-1, -2)) } }
        val metricSwitches = Vital.values().associateWith { m ->
            Switch(this).apply { text = m.title; isChecked = m in prefs.metrics; textSize = 15f; setPadding(0, dp(12), 0, dp(12)); card.addView(this, LinearLayout.LayoutParams(-1, -2)) }
        }
        card.addView(text(L.t("Pulso, oxígeno, temperatura y pasos se leen de:", "Heart rate, oxygen, temperature and steps are read from:"), 12f, MUTED).apply { setPadding(dp(2), dp(8), 0, dp(4)) })
        var health = if (prefs.healthSource == Prefs.GADGETBRIDGE) 1 else 0
        val healthButtons = mutableListOf<Button>()
        for ((n, name) in listOf("Health Connect", L.t("Gadgetbridge (reloj Huawei)", "Gadgetbridge (Huawei watch)")).withIndex()) healthButtons.add(pill(name, n == health) {
            health = n
            healthButtons.forEachIndexed { index, it -> it.highlight(index == n) }
        })
        card.row(*healthButtons.toTypedArray())
        card.addView(text(L.t(
            "Cada medición activada aparece como una pestaña en la pantalla principal cuando tiene datos. Presión, peso y sueño siempre vienen de Health Connect; pulso en reposo, estrés y variabilidad solo de Gadgetbridge. Con Gadgetbridge, SensorFree te pedirá instalarlo.",
            "Each measurement you turn on appears as a tab on the main screen once it has data. Blood pressure, weight and sleep always come from Health Connect; resting heart rate, stress and variability only from Gadgetbridge. With Gadgetbridge, SensorFree will ask you to install it."
        ), 12f, MUTED).apply { setPadding(0, dp(8), 0, 0) })

        card.addView(pill(L.t("Asistente: conectar reloj Huawei", "Guide: connect a Huawei watch")) {
            // Se cierra esta pantalla para que no guarde encima de lo que cambie el asistente.
            startActivity(android.content.Intent(this, SetupActivity::class.java))
            finish()
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })

        card.addView(pill(L.t("Compartir con mi PC", "Share with my PC")) {
            startActivity(android.content.Intent(this, ShareActivity::class.java))
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })

        card = column.card(L.t("Fuente de datos", "Data source"))
        val labels = mutableMapOf<EditText, android.widget.TextView>()
        fun <T : View> add(view: T, into: LinearLayout = card): T {
            into.addView(view, LinearLayout.LayoutParams(-1, -2))
            return view
        }
        fun field(title: String, initial: String, type: Int, into: LinearLayout = card): EditText {
            val label = add(text(title, 12f, MUTED).apply { setPadding(dp(2), dp(8), 0, dp(4)) }, into)
            return add(EditText(this).apply {
                labels[this] = label
                inputType = type
                setText(initial)
                setSingleLine()
                textSize = 16f
                background = rounded(CHIP, 10)
                setPadding(dp(12), dp(11), dp(12), dp(11))
            }, into)
        }
        /** Dos números uno al lado del otro. */
        fun pair(a: String, first: Int, b: String, second: Int): Pair<EditText, EditText> {
            val line = LinearLayout(this)
            val left = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            val right = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            line.addView(left, LinearLayout.LayoutParams(0, -2, 1f))
            line.addView(right, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(10) })
            add(line)
            return field(a, first.toString(), InputType.TYPE_CLASS_NUMBER, left) to field(b, second.toString(), InputType.TYPE_CLASS_NUMBER, right)
        }
        fun check(title: String, on: Boolean) = add(Switch(this).apply {
            text = title
            isChecked = on
            textSize = 15f
            setPadding(0, dp(12), 0, dp(12))
        })
        fun button(title: String, primary: Boolean = false, click: () -> Unit) =
            column.addView(pill(title, primary, click), LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })

        val sources = listOf(Sources.LIBRE, Sources.DEXCOM, Sources.NIGHTSCOUT, Sources.XDRIP, Sources.JUGGLUCO, Sources.TIDEPOOL)
        var source = sources.indexOf(prefs.source).coerceAtLeast(0)
        var refresh = {}
        val sourceButtons = mutableListOf<Button>()
        for ((n, name) in listOf("Libre", "Dexcom", "Nightscout", "xDrip+", "Juggluco", "Tidepool").withIndex()) sourceButtons.add(pill(name, n == source) {
            source = n
            sourceButtons.forEachIndexed { index, it -> it.highlight(index == n) }
            refresh()
        })
        card.row(*sourceButtons.take(3).toTypedArray())
        card.row(*sourceButtons.drop(3).toTypedArray())
        val localInfo = add(text(L.t(
            "Se lee del mismo teléfono, sin cuenta ni internet. Abre la app y activa su servidor web (puerto 17580).",
            "Read from this same phone, no account or internet. Open the app and turn on its web server (port 17580)."
        ), 13f, MUTED).apply { setPadding(dp(2), dp(10), 0, dp(4)) })
        val email = field(L.t("Correo", "Email"), prefs.email, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS)
        val password = field(L.t("Contraseña", "Password"), "", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        if (prefs.hasPassword) password.hint = L.t("(guardada)", "(saved)")
        val region = check(L.t("Dexcom fuera de EE. UU.", "Dexcom outside the US"), prefs.dexcomOutsideUs)
        refresh = {
            val local = Sources.isLocal(sources[source])
            localInfo.visibility = if (local) View.VISIBLE else View.GONE
            for (f in listOf(email, password)) { f.visibility = if (local) View.GONE else View.VISIBLE; labels[f]!!.visibility = f.visibility }
            labels[email]!!.text = when (source) {
                5 -> L.t("Correo de Tidepool", "Tidepool email")
                1 -> L.t("Usuario de Dexcom Share", "Dexcom Share username")
                2 -> L.t("Dirección de Nightscout (https://…)", "Nightscout address (https://…)")
                else -> L.t("Correo de LibreLinkUp", "LibreLinkUp email")
            }
            labels[password]!!.text = when (source) {
                5 -> L.t("Contraseña de Tidepool", "Tidepool password")
                1 -> L.t("Contraseña de Dexcom", "Dexcom password")
                2 -> L.t("API secret o token (opcional)", "API secret or token (optional)")
                else -> L.t("Contraseña", "Password")
            }
            email.inputType = InputType.TYPE_CLASS_TEXT or (if (source == 2) InputType.TYPE_TEXT_VARIATION_URI else InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS)
            region.visibility = if (source == 1) View.VISIBLE else View.GONE
        }
        refresh()

        card = column.card(L.t("Umbrales (mg/dL) y tiempos", "Thresholds (mg/dL) and timing"))
        val limits = prefs.limits
        val (urgent, low) = pair(L.t("Muy baja", "Very low"), limits.urgentLow, L.t("Baja", "Low"), limits.low)
        val (high, stale) = pair(L.t("Alta", "High"), limits.high, L.t("Sin datos tras (min)", "No data after (min)"), limits.staleMinutes)
        val (repeat, delta) = pair(L.t("Repetir alerta (min)", "Repeat alert (min)"), prefs.repeatMinutes, L.t("Cambio al reloj", "Watch change"), prefs.watchDelta)

        card = column.card(L.t("Alertas y reloj", "Alerts and watch"))
        val alerts = check(L.t("Alertas", "Alerts"), prefs.alerts)
        val sound = check(L.t("Alertas con sonido", "Alert sounds"), prefs.sound)
        val watch = check(L.t("Enviar al reloj cuando el valor cambie", "Send to watch when the value changes"), prefs.watch)

        card = column.card("General")
        add(text("Idioma / Language", 12f, MUTED))
        val languages = listOf("auto", "es", "en")
        var chosen = languages.indexOf(prefs.language).coerceAtLeast(0)
        val choices = mutableListOf<Button>()
        for ((n, name) in listOf("Auto", "Español", "English").withIndex()) choices.add(pill(name, n == chosen) {
            chosen = n
            choices.forEachIndexed { index, it -> it.highlight(index == n) }
        })
        card.row(*choices.toTypedArray())
        val mmol = check(L.t("Mostrar en mmol/L", "Show in mmol/L"), prefs.mmol)
        val bubble = check(L.t("Ventana flotante", "Floating bubble"), prefs.bubble)
        val updates = check(L.t("Buscar actualizaciones automáticamente", "Check for updates automatically"), prefs.checkUpdates)
        val demo = check(L.t("Modo demostración (datos inventados)", "Demo mode (made-up data)"), prefs.demo)

        button(L.t("Guardar e iniciar", "Save and start"), true) {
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
            prefs.glucoseOn = glucoseTab.isChecked
            prefs.metrics = metricSwitches.filter { it.value.isChecked }.keys
            prefs.healthSource = if (health == 1) Prefs.GADGETBRIDGE else Prefs.HEALTH_CONNECT
            if (prefs.metrics.any { Metrics.viaGadgetbridge(it, prefs) } && !GadgetbridgeMetrics.installed(this)) askInstallGadgetbridge()
            prefs.repeatMinutes = (repeat.text.toString().toIntOrNull() ?: 15).coerceIn(5, 120)
            prefs.source = sources[source]
            prefs.dexcomOutsideUs = region.isChecked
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
            val languageChanged = prefs.language != languages[chosen]
            prefs.language = languages[chosen]
            L.set(prefs.language)
            prefs.running = prefs.glucoseOn || prefs.share
            if (prefs.running) GlucoseService.start(this, GlucoseService.ACTION_RELOAD) else GlucoseService.start(this, GlucoseService.ACTION_STOP)
            toast(L.t("Guardado", "Saved"))
            if (languageChanged) recreate() else permissions.requestMissing()
        }
        button(L.t("Detener", "Stop")) { GlucoseService.start(this, GlucoseService.ACTION_STOP) }

        column.addView(text(L.t("Permisos", "Permissions"), 17f, bold = true).apply { setPadding(dp(4), dp(10), 0, dp(8)) })
        button(L.t("Permitir ventana flotante", "Allow floating bubble")) { permissions.askOverlay() }
        button(L.t("Permitir funcionar en segundo plano", "Allow background activity")) { permissions.askBattery() }

        show(column)
    }

    /** Gadgetbridge es una app aparte: se pide instalarla y se abre su página de descarga. */
    private fun askInstallGadgetbridge() {
        android.app.AlertDialog.Builder(this)
            .setTitle(L.t("Falta Gadgetbridge", "Gadgetbridge is missing"))
            .setMessage(L.t(
                "Para leer tu reloj, SensorFree usa Gadgetbridge, una app abierta y gratuita que se conecta al reloj. Instálala (se descarga de F-Droid), empareja tu reloj en ella y activa su exportación automática. Luego, en la pestaña, elige el archivo que exporta.",
                "To read your watch, SensorFree uses Gadgetbridge, a free open-source app that connects to the watch. Install it (downloaded from F-Droid), pair your watch in it and turn on its auto export. Then, in the tab, choose the file it exports."
            ))
            .setPositiveButton(L.t("Instalar Gadgetbridge", "Install Gadgetbridge")) { _, _ ->
                runCatching { startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(GadgetbridgeMetrics.INSTALL_URL))) }
            }
            .setNegativeButton(L.t("Más tarde", "Later"), null)
            .show()
    }

    override fun onResume() {
        super.onResume()
        permissions.onResume()
    }

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()
}
