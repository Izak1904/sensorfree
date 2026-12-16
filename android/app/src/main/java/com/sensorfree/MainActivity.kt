package com.sensorfree

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.TextView
import android.widget.Toast

private const val NOTIFICATIONS = 1
private const val EXPORT = 2
private const val HEALTH = 3
private const val GBFILE = 4
const val EXTRA_UPDATE = "update"

/** Lectura actual, gráfica y estadísticas. La configuración está en el menú. */
class MainActivity : Activity() {
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var prefs: Prefs
    private lateinit var permissions: Permissions
    private lateinit var value: TextView
    private lateinit var detail: TextView
    private lateinit var status: TextView
    private lateinit var setup: Button
    private lateinit var graph: GraphView
    private lateinit var stats: StatsSection
    private var language = ""
    private val tabBar by lazy { LinearLayout(this).apply { setPadding(0, 0, 0, dp(10)) } }
    private val glucoseBox by lazy { LinearLayout(this).apply { orientation = LinearLayout.VERTICAL } }
    private val metricsBox by lazy { LinearLayout(this).apply { orientation = LinearLayout.VERTICAL } }
    private val metricTabs = mutableMapOf<Vital, MetricTab>()
    private var tab = "glucose"
    private var tabsKey = ""
    private var metricRefreshAt = 0L
    /** Mediciones activadas que se pueden leer pero no tienen nada en 30 días: su pestaña no se muestra. */
    private var emptyTabs = emptySet<Vital>()
    private var emptyCheckAt = 0L

    private val refresh = object : Runnable {
        override fun run() {
            showState()
            stats.refresh()
            findEmptyTabs()
            if (tab != "glucose" && System.currentTimeMillis() >= metricRefreshAt) { metricTabs[Vital.byId(tab)]?.load(); metricRefreshAt = System.currentTimeMillis() + 60_000 }
            handler.postDelayed(this, 2000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        language = prefs.language
        L.set(language)
        permissions = Permissions(this, prefs)
        stats = StatsSection(this, prefs)
        val column = column()

        val top = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(4), 0, 0, dp(10)) }
        top.addView(View(this).apply { background = rounded(Level.IN_RANGE.color, 8) }, LinearLayout.LayoutParams(dp(14), dp(14)))
        top.addView(text("SensorFree", 21f, bold = true).apply { setPadding(dp(10), 0, 0, 0) }, LinearLayout.LayoutParams(0, -2, 1f))
        lateinit var menu: Button
        menu = pill(L.t("☰ Menú", "☰ Menu")) { showMenu(menu) }
        top.addView(menu, LinearLayout.LayoutParams(-2, -2))
        column.addView(top, LinearLayout.LayoutParams(-1, -2))
        column.addView(android.widget.HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(tabBar) }, LinearLayout.LayoutParams(-1, -2))
        column.addView(glucoseBox, LinearLayout.LayoutParams(-1, -2))
        column.addView(metricsBox, LinearLayout.LayoutParams(-1, -2))

        val reading = glucoseBox.card()
        value = text("", 76f, bold = true)
        status = text("", 15f, DARK, true).apply { setPadding(dp(14), dp(5), dp(14), dp(5)) }
        detail = text("", 14f, MUTED).apply { setPadding(0, dp(8), 0, 0) }
        setup = pill(L.t("Configurar mi cuenta", "Set up my account"), true) { startActivity(Intent(this, SettingsActivity::class.java)) }
        reading.addView(value)
        reading.addView(status, LinearLayout.LayoutParams(-2, -2))
        reading.addView(detail)
        reading.addView(setup, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })

        val chart = glucoseBox.card(L.t("Glucosa", "Glucose"))
        graph = GraphView(this)
        chart.addView(graph, LinearLayout.LayoutParams(-1, dp(220)))
        chart.row(pill("◀") { graph.scroll(1) }, pill(L.t("Ahora", "Now")) { graph.toNow() }, pill("▶") { graph.scroll(-1) })
        val spans = mutableListOf<Button>()
        for (hours in listOf(3, 6, 12, 24)) spans.add(pill("$hours h", graph.hours == hours) {
            graph.hours = hours
            spans.forEach { it.highlight(it.text == "$hours h") }
        })
        chart.row(*spans.toTypedArray())
        chart.addView(text(L.t("Desliza el dedo por la gráfica para ver cada lectura.", "Slide your finger on the graph to see each reading."), 12f, MUTED).apply { setPadding(0, dp(8), 0, 0) })

        glucoseBox.addView(text(L.t("Estadísticas y análisis", "Statistics and analysis"), 19f, bold = true).apply { setPadding(dp(4), dp(6), 0, dp(8)) })
        stats.addTo(glucoseBox)
        glucoseBox.addView(pill(L.t("Exportar CSV", "Export CSV")) { export() }, LinearLayout.LayoutParams(-1, -2))
        column.addView(pill(L.t("☕ Donaciones", "☕ Donations"), true) { donate() }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        column.addView(text(L.t("SensorFree no es una aplicación médica. La usas bajo tu propia responsabilidad y riesgo.", "SensorFree is not a medical app. You use it at your own risk and responsibility."), 12f, MUTED).apply { setPadding(dp(4), dp(10), dp(4), 0) })
        show(column)
        buildTabs()

        if (prefs.acceptedTerms < L.TERMS_VERSION) showTerms(true)
        else {
            if (prefs.running) GlucoseService.start(this)
            if (!prefs.askedPermissions) askFirstPermissions() else requestNotifications()
            if (prefs.checkUpdates && savedInstanceState == null) checkUpdate(false)
        }
    }

    /**
     * Busca cada 5 minutos (y al volver a la app) qué pestañas no tienen datos. Si falta un permiso o
     * una app, la pestaña se queda, porque desde ella se arregla.
     */
    private fun findEmptyTabs() {
        val now = System.currentTimeMillis()
        if (now < emptyCheckAt) return
        emptyCheckAt = now + 300_000
        val metrics = prefs.metrics.toList()
        Thread {
            val empty = metrics.filter { v ->
                runCatching {
                    Metrics.provider(this, prefs, v).status(listOf(v)) == MetricStatus.READY &&
                        Metrics.readWithBackup(this, prefs, v, now - 30 * HistoryStore.DAY_MS, now).isEmpty()
                }.getOrDefault(false)
            }.toSet()
            runOnUiThread {
                if (empty == emptyTabs || isFinishing || isDestroyed) return@runOnUiThread
                emptyTabs = empty
                val before = tab
                buildTabs()
                if (tab != before) onTab()
            }
        }.start()
    }

    /** Las pestañas aparecen solo para lo que está activado en la configuración y tiene datos. */
    private fun buildTabs() {
        val glucose = if (prefs.glucoseOn) listOf("glucose") else emptyList()
        // Si no quedara ninguna pestaña, se muestran todas las activadas.
        val tabs = (glucose + prefs.metrics.filter { it !in emptyTabs }.map { it.id }).ifEmpty { prefs.metrics.map { it.id } }
        val key = tabs.joinToString(",")
        if (tab !in tabs) tab = tabs.firstOrNull() ?: "glucose"
        if (key != tabsKey) {
            tabsKey = key
            tabBar.removeAllViews()
            if (tabs.size > 1) for (id in tabs) {
                val name = if (id == "glucose") L.t("Glucosa", "Glucose") else Vital.byId(id)!!.title
                tabBar.addView(pill(name, id == tab) { tab = id; buildTabs(); onTab() }, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(6) })
            }
        } else for (i in 0 until tabBar.childCount) (tabBar.getChildAt(i) as Button).highlight(tabs[i] == tab)
        glucoseBox.visibility = if (tab == "glucose") View.VISIBLE else View.GONE
        metricsBox.visibility = if (tab == "glucose") View.GONE else View.VISIBLE
        setup.visibility = if (setup.visibility == View.VISIBLE && !prefs.glucoseOn) View.GONE else setup.visibility
    }

    private fun onTab() {
        val metric = Vital.byId(tab) ?: return
        metricsBox.removeAllViews()
        val t = metricTabs.getOrPut(metric) { MetricTab(this, prefs, metric) }
        (t.view.parent as? LinearLayout)?.removeView(t.view)
        metricsBox.addView(t.view)
        t.load()
        metricRefreshAt = System.currentTimeMillis() + 60_000
    }

    /** Pide el archivo que exporta Gadgetbridge y recuerda el permiso de lectura. */
    fun pickGadgetbridgeFile() {
        startActivityForResult(
            Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION), GBFILE
        )
    }

    fun requestHealth(metrics: Set<Vital>) = requestHealthPermissions(metrics, HEALTH)

    private fun showMenu(anchor: View) {
        val menu = PopupMenu(this, anchor)
        fun item(title: String, action: () -> Unit) {
            menu.menu.add(title).setOnMenuItemClickListener { action(); true }
        }
        item(L.t("Configuración", "Settings")) { startActivity(Intent(this, SettingsActivity::class.java)) }
        item(L.t("Silenciar alertas 30 min", "Snooze alerts 30 min")) {
            State.alerts.snoozedUntil = System.currentTimeMillis() + 30 * 60_000
            toast(L.t("Alertas silenciadas 30 min", "Alerts snoozed for 30 min"))
        }
        item(L.t("Exportar CSV", "Export CSV")) { export() }
        item(L.t("☕ Donaciones", "☕ Donations")) { donate() }
        item(L.t("Buscar actualizaciones", "Check for updates")) { checkUpdate(true) }
        item(L.t("Aviso legal", "Legal notice")) { showTerms(false) }
        menu.menu.add("SensorFree ${packageManager.getPackageInfo(packageName, 0).versionName}").isEnabled = false
        menu.show()
    }

    private fun donate() = startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(L.DONATE_URL)))

    private fun export() {
        startActivityForResult(
            Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("text/csv")
                .putExtra(Intent.EXTRA_TITLE, "sensorfree.csv"), EXPORT
        )
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (requestCode == HEALTH) { metricTabs.values.forEach { it.load() }; return }
        if (requestCode == GBFILE) {
            val picked = data?.data
            if (resultCode == RESULT_OK && picked != null) {
                runCatching { contentResolver.takePersistableUriPermission(picked, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
                prefs.gbFile = picked.toString()
                metricTabs.values.forEach { it.load() }
            }
            return
        }
        val uri = data?.data ?: return
        if (requestCode != EXPORT || resultCode != RESULT_OK) return
        val csv = State.history(this, prefs).csv(System.currentTimeMillis() - stats.days * HistoryStore.DAY_MS)
        val ok = runCatching { contentResolver.openOutputStream(uri)!!.use { it.write(csv.toByteArray()) } }.isSuccess
        toast(if (ok) L.t("Exportado", "Exported") else L.t("No se pudo exportar", "Could not export"))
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
        if (requestCode == HEALTH) { metricTabs.values.forEach { it.load() }; return }
        // Una lista vacía significa que el diálogo se interrumpió; se vuelve a pedir en la próxima apertura.
        if (requestCode == NOTIFICATIONS && grantResults.isNotEmpty() && !prefs.askedPermissions) explainPermissions()
    }

    private fun explainPermissions() {
        val overlay = permissions.needsOverlay
        val battery = permissions.needsBattery
        if (!overlay && !battery) {
            prefs.askedPermissions = true
            return
        }
        val reasons = listOfNotNull(
            if (overlay) L.t(
                "• Mostrar sobre otras apps: para la ventana flotante con tu glucosa. Busca SensorFree y actívalo.",
                "• Display over other apps: for the floating bubble with your glucose. Find SensorFree and turn it on."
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
                permissions.requestMissing()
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
                    .setMessage(L.t("Hay una versión nueva: ${update.version}.", "A new version is available: ${update.version}."))
                    .setPositiveButton(L.t("Descargar", "Download")) { _, _ -> download(update) }
                    .setNegativeButton(L.t("Ahora no", "Not now"), null)
                    .show()
                else if (manual) toast(
                    if (result.isSuccess) L.t("Ya tienes la última versión.", "You have the latest version.")
                    else L.t("No se pudo comprobar.", "Could not check.")
                )
            }
        }.start()
    }

    private fun download(update: Update) {
        if (!Updater.canDownload) {
            runCatching { Updater.openInBrowser(this, update) }
            return
        }
        val progress = AlertDialog.Builder(this)
            .setTitle(L.t("Descargando ${update.version}", "Downloading ${update.version}"))
            .setMessage("0 %")
            .setCancelable(false)
            .show()
        Thread {
            var last = 0
            val result = runCatching {
                Updater.download(this, update) { percent ->
                    if (percent != last) {
                        last = percent
                        runOnUiThread { progress.setMessage("$percent %") }
                    }
                }
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                progress.dismiss()
                if (result.isSuccess) AlertDialog.Builder(this)
                    .setTitle(L.t("Descarga lista", "Download complete"))
                    .setMessage(L.t(
                        "Toca «Abrir Descargas» y luego el archivo ${update.fileName} para instalarlo. Android puede pedirte permitir la instalación desde Archivos.",
                        "Tap “Open Downloads”, then the file ${update.fileName} to install it. Android may ask you to allow installing from Files."
                    ))
                    .setPositiveButton(L.t("Abrir Descargas", "Open Downloads")) { _, _ -> runCatching { Updater.openDownloads(this) } }
                    .setNegativeButton(L.t("Luego", "Later"), null)
                    .show()
                else toast(L.t("No se pudo descargar: ", "Could not download: ") + result.exceptionOrNull()?.message)
            }
        }.start()
    }

    // Al tocar el aviso de actualización con la app ya abierta.
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra(EXTRA_UPDATE, false)) checkUpdate(false)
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

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()

    private fun showState() {
        val snapshot = State.snapshot
        val now = System.currentTimeMillis()
        graph.show(State.history(this, prefs), prefs.limits, prefs.mmol)
        if (snapshot == null) {
            value.text = "--"
            status.visibility = View.GONE
            setup.visibility = if (prefs.running) View.GONE else View.VISIBLE
            value.setTextColor(Level.STALE.color)
            detail.text = State.error ?: if (prefs.running) L.t("Conectando…", "Connecting…") else L.t("Abre ☰ Menú → Configuración y escribe tu cuenta.", "Open ☰ Menu → Settings and enter your account.")
            return
        }
        val r = snapshot.current
        val level = prefs.limits.level(r, now)
        value.text = "${formatValue(r.mgdl, prefs.mmol)} ${if (level == Level.STALE) "?" else r.arrow}"
        value.setTextColor(level.color)
        status.visibility = View.VISIBLE
        status.text = level.label
        status.background = rounded(level.color, 20)
        setup.visibility = View.GONE
        val age = r.ageMinutes(now)
        detail.text = "${if (prefs.mmol) "mmol/L" else "mg/dL"} · " +
            (if (age == 0) L.t("ahora mismo", "just now") else L.t("hace $age min", "$age min ago")) +
            (if (prefs.demo) " · DEMO" else "") + (State.error?.let { "\n$it" } ?: "")
    }

    override fun onResume() {
        super.onResume()
        // Al volver de la configuración puede haber cambiado el idioma, las unidades o la cuenta.
        if (prefs.language != language) {
            recreate()
            return
        }
        emptyCheckAt = 0
        buildTabs()
        if (tab != "glucose") onTab()
        stats.refresh(true)
        handler.post(refresh)
        permissions.onResume()
    }

    override fun onPause() {
        handler.removeCallbacks(refresh)
        super.onPause()
    }
}
