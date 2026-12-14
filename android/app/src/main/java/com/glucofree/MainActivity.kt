package com.glucofree

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.widget.ArrayAdapter
import android.widget.Spinner
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.text.InputType
import android.view.View
import android.view.WindowInsets
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

private const val MUTED = 0xFF94A0B8.toInt()
private const val NOTIFICATIONS = 1

class MainActivity : Activity() {
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var prefs: Prefs
    private lateinit var value: TextView
    private lateinit var detail: TextView
    private lateinit var graph: GraphView
    // Permisos que aún faltan por pedir, uno cada vez que se vuelve a la pantalla.
    private val pending = ArrayDeque<() -> Unit>()

    private val refresh = object : Runnable {
        override fun run() {
            showState()
            handler.postDelayed(this, 2000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        L.set(prefs.language)
        val d = resources.displayMetrics.density
        val pad = (20 * d).toInt()
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }

        fun <T : View> add(view: T, height: Int = LinearLayout.LayoutParams.WRAP_CONTENT): T {
            column.addView(view, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, height))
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

        value = add(TextView(this).apply { textSize = 72f; typeface = Typeface.DEFAULT_BOLD })
        detail = label("")
        graph = add(GraphView(this), (220 * d).toInt())
        fun buttons(vararg items: Pair<String, () -> Unit>) {
            val line = LinearLayout(this)
            for ((title, click) in items) line.addView(
                Button(this).apply { text = title; minWidth = 0; minimumWidth = 0; setOnClickListener { click() } },
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            )
            add(line)
        }
        buttons("◀" to { graph.scroll(1) }, L.t("Ahora", "Now") to { graph.toNow() }, "▶" to { graph.scroll(-1) })
        buttons("3 h" to { graph.hours = 3 }, "6 h" to { graph.hours = 6 }, "12 h" to { graph.hours = 12 }, "24 h" to { graph.hours = 24 })
        label(L.t("Desliza el dedo por la gráfica para ver cada lectura.", "Slide your finger on the graph to see each reading."), 12f)
        button(L.t("Estadísticas y análisis", "Statistics and analysis")) { startActivity(Intent(this, StatsActivity::class.java)) }
        button(L.t("Silenciar alertas 30 min", "Snooze alerts 30 min")) {
            State.alerts.snoozedUntil = System.currentTimeMillis() + 30 * 60_000
            toast(L.t("Alertas silenciadas 30 min", "Alerts snoozed for 30 min"))
        }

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
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, listOf("Auto", "Español", "English"))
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
            if (languageChanged) recreate() else requestMissing()
        }
        button(L.t("Detener", "Stop")) { GlucoseService.start(this, GlucoseService.ACTION_STOP) }

        label(L.t("\nPermisos necesarios", "\nRequired permissions"), 18f)
        button(L.t("Permitir ventana flotante", "Allow floating bubble")) {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }
        button(L.t("Permitir funcionar en segundo plano", "Allow background activity")) { askBattery() }
        label(L.t("Glucofree no es una aplicación médica. La usas bajo tu propia responsabilidad y riesgo.", "Glucofree is not a medical app. You use it at your own risk and responsibility."), 12f)
        button(L.t("Buscar actualizaciones", "Check for updates")) { checkUpdate(true) }
        button(L.t("Aviso legal", "Legal notice")) { showTerms(false) }
        label("Glucofree ${packageManager.getPackageInfo(packageName, 0).versionName}", 12f)

        val scroll = ScrollView(this).apply {
            setBackgroundColor(0xFF111622.toInt())
            addView(column)
        }
        scroll.setOnApplyWindowInsetsListener { v, insets ->
            if (Build.VERSION.SDK_INT >= 30) {
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.ime())
                v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            }
            insets
        }
        setContentView(scroll)

        if (prefs.acceptedTerms < L.TERMS_VERSION) showTerms(true)
        else {
            if (prefs.running) GlucoseService.start(this)
            if (!prefs.askedPermissions) askFirstPermissions() else requestNotifications()
            if (prefs.checkUpdates && savedInstanceState == null) checkUpdate(false)
        }
    }

    private fun requestNotifications(): Boolean {
        if (Build.VERSION.SDK_INT < 33 ||
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        ) return false
        requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), NOTIFICATIONS)
        return true
    }

    /** La primera vez se piden todos los permisos seguidos: notificaciones, ventana flotante y batería. */
    private fun askFirstPermissions() {
        if (!requestNotifications()) explainPermissions()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        // Una lista vacía significa que el diálogo se interrumpió; se vuelve a pedir en la próxima apertura.
        if (requestCode == NOTIFICATIONS && grantResults.isNotEmpty() && !prefs.askedPermissions) explainPermissions()
    }

    private fun explainPermissions() {
        val overlay = prefs.bubble && !Settings.canDrawOverlays(this)
        val battery = !getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)
        if (!overlay && !battery) {
            prefs.askedPermissions = true
            return
        }
        val reasons = listOfNotNull(
            if (overlay) L.t(
                "• Mostrar sobre otras apps: para la ventana flotante con tu glucosa. Busca Glucofree y actívalo.",
                "• Display over other apps: for the floating bubble with your glucose. Find Glucofree and turn it on."
            ) else null,
            if (battery) L.t(
                "• Funcionar en segundo plano: para seguir midiendo y avisando con el teléfono bloqueado.",
                "• Run in the background: to keep reading and alerting while the phone is locked."
            ) else null,
        )
        AlertDialog.Builder(this)
            .setTitle(L.t("Permisos necesarios", "Required permissions"))
            .setMessage(reasons.joinToString("\n\n"))
            .setCancelable(false)
            .setPositiveButton(L.t("Continuar", "Continue")) { _, _ ->
                prefs.askedPermissions = true
                requestMissing()
            }
            .setNegativeButton(L.t("Más tarde", "Later")) { _, _ -> prefs.askedPermissions = true }
            .show()
    }

    private fun checkUpdate(manual: Boolean) {
        Thread {
            val result = runCatching { Updater.check(this) }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                val update = result.getOrNull()
                if (update != null) AlertDialog.Builder(this)
                    .setTitle(L.t("Actualización disponible", "Update available"))
                    .setMessage(L.t("Hay una versión nueva: ${update.version}. Se abrirá la página oficial para descargarla.", "A new version is available: ${update.version}. The official page will open so you can download it."))
                    .setPositiveButton(L.t("Descargar", "Download")) { _, _ ->
                        runCatching { Updater.open(this, update) }
                    }
                    .setNegativeButton(L.t("Ahora no", "Not now"), null)
                    .show()
                else if (manual) toast(
                    if (result.isSuccess) L.t("Ya tienes la última versión.", "You have the latest version.")
                    else L.t("No se pudo comprobar.", "Could not check.")
                )
            }
        }.start()
    }

    /** La primera vez hay que aceptar el aviso; si no, la app se cierra. */
    private fun showTerms(mustAccept: Boolean) {
        val dialog = AlertDialog.Builder(this)
            .setTitle(L.t("Aviso legal", "Legal notice"))
            .setMessage(L.legal)
            .setCancelable(!mustAccept)
        if (mustAccept) {
            dialog.setPositiveButton(L.t("Acepto", "I accept")) { _, _ ->
                prefs.acceptedTerms = L.TERMS_VERSION
                askFirstPermissions()
                if (prefs.running) GlucoseService.start(this)
            }
            dialog.setNegativeButton(L.t("No acepto", "I do not accept")) { _, _ -> finish() }
        } else dialog.setPositiveButton("OK", null)
        dialog.show()
    }

    private fun requestMissing() {
        pending.clear()
        if (prefs.bubble && !Settings.canDrawOverlays(this)) pending.add {
            toast(L.t("Activa Glucofree para ver la ventana flotante", "Enable Glucofree to show the floating bubble"))
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }
        if (!getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)) pending.add { askBattery() }
        pending.removeFirstOrNull()?.invoke()
    }

    @SuppressLint("BatteryLife")
    private fun askBattery() {
        if (getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)) toast(L.t("Ya está permitido", "Already allowed"))
        else startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
    }

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()

    private fun showState() {
        val snapshot = State.snapshot
        val now = System.currentTimeMillis()
        graph.show(State.history(this, prefs), prefs.limits, prefs.mmol)
        if (snapshot == null) {
            value.text = "--"
            value.setTextColor(Level.STALE.color)
            detail.text = State.error ?: if (prefs.running) L.t("Conectando…", "Connecting…") else L.t("Configura tu cuenta y pulsa «Guardar e iniciar».", "Set up your account and tap “Save and start”.")
            return
        }
        val r = snapshot.current
        val level = prefs.limits.level(r, now)
        value.text = "${formatValue(r.mgdl, prefs.mmol)} ${if (level == Level.STALE) "?" else r.arrow}"
        value.setTextColor(level.color)
        val age = r.ageMinutes(now)
        detail.text = "${if (prefs.mmol) "mmol/L" else "mg/dL"} · ${level.label} · " +
            (if (age == 0) L.t("ahora mismo", "just now") else L.t("hace $age min", "$age min ago")) +
            (if (prefs.demo) " · DEMO" else "") + (State.error?.let { "\n$it" } ?: "")
    }

    override fun onResume() {
        super.onResume()
        handler.post(refresh)
        pending.removeFirstOrNull()?.let { handler.postDelayed({ it() }, 500) }
    }

    override fun onPause() {
        handler.removeCallbacks(refresh)
        super.onPause()
    }
}
