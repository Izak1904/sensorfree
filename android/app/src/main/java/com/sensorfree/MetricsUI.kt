package com.sensorfree

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import java.text.DateFormat
import java.util.Date

/** Gráfica sencilla de una medición; al deslizar el dedo muestra cada valor. */
class MetricGraph(context: Context) : View(context) {
    private fun dp(v: Int) = context.dp(v)
    var metric = Vital.HEART
    var samples: List<Sample> = emptyList()
    var from = 0L
    var to = 1L
    var onSelect: (Sample?) -> Unit = {}
    private var selected: Sample? = null
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = dp(2).toFloat(); strokeJoin = Paint.Join.ROUND }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG)
    private val grid = Paint().apply { color = 0x33FFFFFF; strokeWidth = 1f }
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = MUTED; textSize = dp(11).toFloat() }
    private val left get() = dp(40).toFloat()

    private fun bounds(): Pair<Double, Double> {
        val values = samples.flatMap { if (metric.paired) listOf(it.a, it.b) else listOf(it.a) }
        if (values.isEmpty()) return 0.0 to 1.0
        var lo = values.min()
        var hi = values.max()
        val pad = ((hi - lo) * 0.15).coerceAtLeast(if (metric.decimals > 0) 0.5 else 3.0)
        lo -= pad; hi += pad
        return lo to hi
    }

    private fun x(t: Long) = left + (t - from).toFloat() / (to - from).coerceAtLeast(1) * (width - left - dp(8))
    private fun y(v: Double, lo: Double, hi: Double) = dp(8) + (1 - ((v - lo) / (hi - lo)).toFloat()) * (height - dp(30))

    override fun onDraw(canvas: Canvas) {
        val (lo, hi) = bounds()
        for (i in 0..3) {
            val v = lo + (hi - lo) * i / 3
            val yy = y(v, lo, hi)
            canvas.drawLine(left, yy, width.toFloat(), yy, grid)
            canvas.drawText(metric.format(v), 0f, yy + dp(4), label)
        }
        val span = to - from
        val fmt = if (span <= 36 * 3_600_000L) DateFormat.getTimeInstance(DateFormat.SHORT) else DateFormat.getDateInstance(DateFormat.SHORT)
        for (i in 0..2) {
            val t = from + span * i / 2
            val text = fmt.format(Date(t))
            val w = label.measureText(text)
            canvas.drawText(text, (x(t) - w / 2).coerceIn(left, width - w), height - dp(4).toFloat(), label)
        }
        if (samples.isEmpty()) {
            val msg = L.t("Sin mediciones en este periodo", "No measurements in this period")
            canvas.drawText(msg, (width - label.measureText(msg)) / 2, height / 2f, label)
            return
        }
        fun series(color: Int, value: (Sample) -> Double) {
            line.color = color
            dot.color = color
            val path = Path()
            samples.forEachIndexed { i, s -> if (i == 0) path.moveTo(x(s.timeMs), y(value(s), lo, hi)) else path.lineTo(x(s.timeMs), y(value(s), lo, hi)) }
            if (samples.size > 1) canvas.drawPath(path, line)
            if (samples.size <= 80) samples.forEach { canvas.drawCircle(x(it.timeMs), y(value(it), lo, hi), dp(3).toFloat(), dot) }
        }
        series(ACCENT) { it.a }
        if (metric.paired) series(0xFFA78BFA.toInt()) { it.b }
        selected?.let {
            dot.color = -1
            canvas.drawCircle(x(it.timeMs), y(it.a, lo, hi), dp(5).toFloat(), dot)
            if (metric.paired) canvas.drawCircle(x(it.timeMs), y(it.b, lo, hi), dp(5).toFloat(), dot)
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        parent?.requestDisallowInterceptTouchEvent(e.action != MotionEvent.ACTION_UP && e.action != MotionEvent.ACTION_CANCEL)
        if (e.action == MotionEvent.ACTION_UP || e.action == MotionEvent.ACTION_CANCEL) {
            selected = null
            onSelect(null)
        } else if (samples.isNotEmpty()) {
            selected = samples.minByOrNull { kotlin.math.abs(x(it.timeMs) - e.x) }
            onSelect(selected)
        }
        invalidate()
        return true
    }
}

/** El contenido de una pestaña de medición: valor actual, gráfica y resumen. */
class MetricTab(private val activity: MainActivity, private val prefs: Prefs, val metric: Vital) {
    val view = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
    private val value: TextView
    private val detail: TextView
    private val message: TextView
    private val action: Button
    private val graph = MetricGraph(activity)
    private val summary: TextView
    private val spans = mutableListOf<Button>()
    private var hours = 24
    private var generation = 0
    private var granted = false
    private var all: List<Sample> = emptyList()
    private val gb get() = Metrics.viaGadgetbridge(metric, prefs)
    /** Lo que se muestra salió del archivo de Gadgetbridge porque Health Connect no lo tenía. */
    private var fromFile = false
    private val footer = activity.text("", 12f, MUTED)

    init {
        val reading = view.card()
        value = activity.text("--", 64f, bold = true)
        detail = activity.text("", 14f, MUTED).apply { setPadding(0, activity.dp(6), 0, 0) }
        message = activity.text("", 14f, MUTED).apply { setPadding(0, activity.dp(8), 0, 0); visibility = View.GONE }
        action = activity.pill("", true) { act() }.apply { visibility = View.GONE }
        reading.addView(value)
        reading.addView(detail)
        reading.addView(message)
        reading.addView(action, LinearLayout.LayoutParams(-1, -2).apply { topMargin = activity.dp(10) })

        val chart = view.card(metric.title)
        graph.metric = metric
        graph.onSelect = { s -> if (s == null) show() else detail.text = "${metric.format(s)} ${metric.unit} · ${DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(s.timeMs))}" }
        chart.addView(graph, LinearLayout.LayoutParams(-1, activity.dp(200)))
        for ((h, name) in listOf(24 to "24 h", 168 to L.t("7 días", "7 days"), 720 to L.t("30 días", "30 days"))) spans.add(activity.pill(name, h == hours) {
            hours = h
            spans.forEachIndexed { i, b -> b.highlight(listOf(24, 168, 720)[i] == h) }
            load()
        })
        chart.row(*spans.toTypedArray())
        chart.addView(activity.text(L.t("Desliza el dedo por la gráfica para ver cada medición.", "Slide your finger on the graph to see each measurement."), 12f, MUTED).apply { setPadding(0, activity.dp(8), 0, 0) })

        val stats = view.card(L.t("Resumen", "Summary"))
        summary = activity.text("", 15f)
        stats.addView(summary)
        view.addView(footer.apply { setPadding(activity.dp(4), 0, activity.dp(4), activity.dp(8)) })
    }

    private var current = MetricStatus.READY

    private fun act() {
        when (current) {
            MetricStatus.NEEDS_PERMISSION -> activity.requestHealth(prefs.metrics.filter { !Metrics.viaGadgetbridge(it, prefs) }.toSet())
            MetricStatus.NEEDS_SETUP -> activity.pickGadgetbridgeFile()
            MetricStatus.NEEDS_APP -> runCatching {
                activity.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(
                    if (gb) GadgetbridgeMetrics.INSTALL_URL else "market://details?id=${HealthConnectMetrics.PACKAGE}")))
            }
            else -> {}
        }
    }

    /** Lee en segundo plano y luego muestra. */
    fun load() {
        val mine = ++generation
        val now = System.currentTimeMillis()
        val span = hours * 3_600_000L
        Thread {
            val provider = Metrics.provider(activity, prefs, metric)
            var status: MetricStatus
            var list: List<Sample> = emptyList()
            var error: String? = null
            try {
                status = provider.status(listOf(metric))
                if (status == MetricStatus.READY) list = provider.read(metric, now - 30L * 24 * 3_600_000, now)
            } catch (e: Exception) {
                status = MetricStatus.READY
                error = L.t("No se pudo leer: ", "Could not read: ") + (e.message ?: e.javaClass.simpleName)
            }
            // Gadgetbridge no pasa la temperatura de la piel a Health Connect: si allí no hay, se lee de su archivo.
            var backup = false
            if (metric == Vital.TEMPERATURE && list.isEmpty() && !gb && !prefs.demo && prefs.gbFile.isNotEmpty()) {
                val file = runCatching { GadgetbridgeMetrics(activity, prefs).read(metric, now - 30L * 24 * 3_600_000, now) }.getOrDefault(emptyList())
                if (file.isNotEmpty()) {
                    list = file
                    status = MetricStatus.READY
                    error = null
                    backup = true
                }
            }
            activity.runOnUiThread {
                if (mine != generation || activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                current = status
                fromFile = backup
                granted = status == MetricStatus.READY
                // Los totales diarios se fechan a mediodía; antes de esa hora, el de hoy se muestra como de ahora.
                all = list.map { if (it.timeMs > now) it.copy(timeMs = now) else it }
                graph.from = now - span
                graph.to = now
                show(error)
            }
        }.start()
    }

    private fun show(error: String? = null) {
        message.visibility = View.GONE
        action.visibility = View.GONE
        val skin = if (metric == Vital.TEMPERATURE && (gb || fromFile)) L.t("Es la temperatura de la piel que mide el reloj, no la corporal. ", "This is the skin temperature the watch measures, not body temperature. ") else ""
        footer.text = skin + if (gb || fromFile) L.t(
            "Estos datos vienen de Gadgetbridge, la app que se conecta a tu reloj. Se actualizan cuando Gadgetbridge exporta su archivo (conviene cada 1 hora). SensorFree solo los muestra: no los interpreta ni da alertas médicas. Consulta a tu médico.",
            "This data comes from Gadgetbridge, the app that connects to your watch. It updates when Gadgetbridge exports its file (every 1 hour is best). SensorFree only shows it: it does not interpret it or raise medical alerts. Ask your doctor."
        ) else L.t(
            "Estos datos vienen de Health Connect (lo que escriben tu reloj o tus aparatos). SensorFree solo los muestra: no los interpreta ni da alertas médicas. Consulta a tu médico.",
            "This data comes from Health Connect (what your watch or devices write). SensorFree only shows it: it does not interpret it or raise medical alerts. Ask your doctor."
        )
        when (current) {
            MetricStatus.NEEDS_APP -> if (gb) notice(L.t(
                "Para leer tu reloj SensorFree necesita Gadgetbridge, una app abierta y gratuita. Instálala (se descarga de F-Droid), empareja tu reloj en ella y vuelve aquí.",
                "To read your watch SensorFree needs Gadgetbridge, a free open-source app. Install it (downloaded from F-Droid), pair your watch in it and come back here."
            ), L.t("Instalar Gadgetbridge", "Install Gadgetbridge")) else notice(L.t("Instala o actualiza Health Connect para ver esta medición.", "Install or update Health Connect to see this measurement."), L.t("Abrir Google Play", "Open Google Play"))
            MetricStatus.UNAVAILABLE -> notice(L.t("Este teléfono no tiene Health Connect.", "This phone does not have Health Connect."), null)
            MetricStatus.NEEDS_PERMISSION -> notice(L.t("Falta tu permiso para leer estos datos de Health Connect.", "Your permission to read this data from Health Connect is missing."), L.t("Dar permiso", "Allow"))
            MetricStatus.NEEDS_SETUP -> notice(L.t(
                "Falta elegir el archivo que exporta Gadgetbridge. En Gadgetbridge: Ajustes → Exportación automática → actívala, elige un archivo y un intervalo de 1 hora. Luego toca el botón y elige ese mismo archivo.",
                "The file Gadgetbridge exports is not chosen yet. In Gadgetbridge: Settings → Auto export → turn it on, pick a file and a 1-hour interval. Then tap the button and choose that same file."
            ), L.t("Elegir el archivo de Gadgetbridge", "Choose the Gadgetbridge file"))
            MetricStatus.READY -> {}
        }
        val now = System.currentTimeMillis()
        val span = hours * 3_600_000L
        graph.from = now - span
        graph.to = now
        val inRange = all.filter { it.timeMs >= now - span }
        graph.samples = Metrics.downsample(inRange, 240)
        graph.invalidate()
        val last = all.lastOrNull()
        if (last == null) {
            value.text = "--"
            detail.text = error ?: if (granted) (if (gb) L.t("Todavía no hay mediciones de este tipo en el archivo de Gadgetbridge.", "No measurements of this kind in the Gadgetbridge file yet.")
                else L.t("Todavía no hay mediciones en Health Connect.", "No measurements in Health Connect yet.")) else ""
        } else {
            value.text = metric.format(last)
            val ago = (now - last.timeMs) / 60_000
            val when_ = when {
                ago < 1 -> L.t("ahora mismo", "just now")
                ago < 90 -> L.t("hace $ago min", "$ago min ago")
                ago < 48 * 60 -> L.t("hace ${ago / 60} h", "${ago / 60} h ago")
                else -> L.t("hace ${ago / 1440} días", "${ago / 1440} days ago")
            }
            detail.text = "${metric.unit} · $when_" + (if (prefs.demo) " · DEMO" else "") + (error?.let { "\n$it" } ?: "")
        }
        val s = Metrics.summary(inRange)
        summary.text = if (s == null) L.t("Sin mediciones en este periodo.", "No measurements in this period.") else
            if (metric.paired) L.t(
                "Mediciones: ${s.count}\nPromedio: ${metric.format(s.avg)}/${metric.format(s.avgB)} ${metric.unit}\nMáxima más alta: ${metric.format(s.max)}\nMáxima más baja: ${metric.format(s.min)}",
                "Measurements: ${s.count}\nAverage: ${metric.format(s.avg)}/${metric.format(s.avgB)} ${metric.unit}\nHighest systolic: ${metric.format(s.max)}\nLowest systolic: ${metric.format(s.min)}"
            ) else L.t(
                "Mediciones: ${s.count}\nPromedio: ${metric.format(s.avg)} ${metric.unit}\nMínimo: ${metric.format(s.min)}\nMáximo: ${metric.format(s.max)}",
                "Measurements: ${s.count}\nAverage: ${metric.format(s.avg)} ${metric.unit}\nMinimum: ${metric.format(s.min)}\nMaximum: ${metric.format(s.max)}"
            )
    }

    private fun notice(text: String, button: String?) {
        message.text = text
        message.visibility = View.VISIBLE
        if (button != null) { action.text = button; action.visibility = View.VISIBLE }
    }
}
