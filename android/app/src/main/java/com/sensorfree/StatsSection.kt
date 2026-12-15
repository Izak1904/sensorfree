package com.sensorfree

import android.app.Activity
import android.app.AlertDialog
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

/** Estadísticas y análisis, dibujados debajo de la gráfica en la pantalla principal. */
class StatsSection(private val activity: Activity, private val prefs: Prefs) {
    var days = 7
        private set
    private var shown: Long? = null
    private val content = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }

    private var target = content

    fun addTo(column: LinearLayout) {
        val periods = listOf(1, 7, 14, 30, 90)
        val pills = mutableListOf<Button>()
        for ((i, name) in listOf("24 h", "7 d", "14 d", "30 d", "90 d").withIndex()) pills.add(activity.pill(name, periods[i] == days) {
            days = periods[i]
            pills.forEachIndexed { index, it -> it.highlight(index == i) }
            refresh(true)
        })
        column.row(*pills.toTypedArray())
        column.addView(activity.text(L.t("Toca cualquier dato para ver qué significa.", "Tap any figure to see what it means."), 12f, MUTED).apply {
            setPadding(activity.dp(4), activity.dp(6), 0, activity.dp(8))
        })
        column.addView(content)
    }

    /** Fichas de dos en dos. */
    private fun tiles(vararg items: Triple<String, String, String>) {
        for (pair in items.toList().chunked(2)) {
            val line = LinearLayout(activity)
            for ((n, item) in pair.withIndex()) {
                val (name, figure, note) = item
                val tile = LinearLayout(activity).apply {
                    orientation = LinearLayout.VERTICAL
                    background = activity.rounded(CHIP, 12)
                    setPadding(activity.dp(12), activity.dp(8), activity.dp(8), activity.dp(8))
                    addView(activity.text(name, 12f, MUTED))
                    addView(activity.text(figure, if (figure.length > 8) 18f else 24f, bold = true))
                    addView(activity.text(note, 11f, MUTED))
                }
                explainable(tile, name)
                line.addView(tile, LinearLayout.LayoutParams(0, -1, 1f).apply { if (n > 0) marginStart = activity.dp(8) })
            }
            target.addView(line, LinearLayout.LayoutParams(-1, -2).apply { topMargin = activity.dp(8) })
        }
    }

    /** Si hay explicación, al tocar la vista se muestra. */
    private fun explainable(view: View, name: String) {
        val explanation = Glossary.explain(name) ?: return
        view.setOnClickListener {
            AlertDialog.Builder(activity).setTitle(name.removePrefix("● ")).setMessage(explanation).setPositiveButton("OK", null).show()
        }
    }

    private fun text(value: String, size: Float = 14f, color: Int = WHITE, bold: Boolean = false): TextView =
        activity.text(value, size, color, bold).also { target.addView(it) }

    /** Cada título empieza una tarjeta nueva. */
    private fun title(value: String) {
        target = content.card()
        explainable(text("$value  ⓘ", 17f, bold = true), value)
    }

    /** Nombre a la izquierda, valor a la derecha y nota debajo. */
    private fun row(name: String, value: String, note: String = "", color: Int = WHITE) {
        val line = LinearLayout(activity)
        line.addView(activity.text(name, color = color), LinearLayout.LayoutParams(0, -2, 1f))
        line.addView(activity.text(value, bold = true))
        line.setPadding(0, activity.dp(8), 0, 0)
        target.addView(line)
        explainable(line, name)
        if (note.isNotEmpty()) explainable(text(note, 12f, MUTED), name)
    }

    private fun chart(view: View, height: Int) =
        target.addView(view, LinearLayout.LayoutParams(-1, activity.dp(height)).apply { topMargin = activity.dp(8) })

    /** Vuelve a calcular todo solo si hay una lectura nueva, o si se fuerza. */
    fun refresh(force: Boolean = false) {
        val latest = State.snapshot?.current?.timeMs
        if (!force && latest == shown) return
        shown = latest
        render()
    }

    private fun render() {
        content.removeAllViews()
        target = content
        val now = System.currentTimeMillis()
        val store = State.history(activity, prefs)
        val readings = store.between(now - days * HistoryStore.DAY_MS, now)
        val s = Stats.compute(readings, days)
        if (s == null) {
            title(L.t("Todavía no hay lecturas guardadas en este periodo.", "No readings stored for this period yet."))
            return
        }
        val analysis = Analysis.compute(
            readings, store.between(now - 2 * days * HistoryStore.DAY_MS, now - days * HistoryStore.DAY_MS), days, prefs.mmol
        )!!
        val unit = if (prefs.mmol) "mmol/L" else "mg/dL"
        fun f(v: Double) = if (v <= 0) "--" else formatValue(v.roundToInt(), prefs.mmol)
        fun v(x: Int) = formatValue(x, prefs.mmol)
        fun pct(x: Double) = "${(x * 100).roundToInt()} %"
        fun duration(minutes: Int) = if (minutes < 60) "$minutes min" else "${minutes / 60} h ${minutes % 60} min"

        title(L.t("Resumen", "Summary"))
        tiles(
            Triple(L.t("Promedio", "Average"), f(s.mean), unit),
            Triple("GMI (≈ A1c)", String.format(Locale.US, "%.1f %%", s.gmi),
                if (s.days.size < 14) L.t("orientativo", "rough") else L.t("estimación", "estimate")),
            Triple(L.t("Variabilidad (CV)", "Variability (CV)"), "${s.cv.roundToInt()} %", L.t("estable si ≤ 36 %", "stable if ≤ 36 %")),
            Triple(L.t("Desviación estándar", "Standard deviation"), f(s.sd), unit),
            Triple(L.t("Mediana", "Median"), f(s.median), unit),
            Triple(L.t("Mínima / máxima", "Lowest / highest"), "${v(s.min)} / ${v(s.max)}", unit),
            Triple(L.t("Noche (0–6 h) / día", "Night (0–6 h) / day"), "${f(s.night)} / ${f(s.daytime)}", unit),
            Triple(L.t("Datos disponibles", "Data coverage"), pct(s.coverage), L.t("${s.days.size} días con datos", "${s.days.size} days with data")),
        )
        State.snapshot?.sensorStartMs?.let {
            val day = (now - it) / HistoryStore.DAY_MS + 1
            row(L.t("Sensor: día de uso", "Sensor: day of use"), "$day")
        }

        title(L.t("Tiempo en rango", "Time in range"))
        val ranges = listOf(
            Triple(L.t("Muy baja", "Very low") + " < ${v(54)}", s.veryLow, 0xFFEB4048.toInt()),
            Triple(L.t("Baja", "Low") + " ${v(54)}–${v(69)}", s.low, 0xFFFF7043.toInt()),
            Triple(L.t("En rango", "In range") + " ${v(70)}–${v(180)}", s.inRange, 0xFF2EC47A.toInt()),
            Triple(L.t("Alta", "High") + " ${v(181)}–${v(250)}", s.high, 0xFFF6AD25.toInt()),
            Triple(L.t("Muy alta", "Very high") + " > ${v(250)}", s.veryHigh, 0xFFD67614.toInt()),
        )
        chart(RangeBar(activity, ranges.map { it.second to it.third }), 18)
        for ((name, share, color) in ranges.reversed())
            row("● $name", String.format(Locale.US, "%.1f %%", share * 100),
                duration((share * 1440).roundToInt()) + L.t(" al día", " a day"), color)
        row(L.t("Episodios bajos", "Low episodes"), "${s.lows.count}", L.t("el más largo ", "longest ") + duration(s.lows.longestMinutes))
        row(L.t("Episodios altos", "High episodes"), "${s.highs.count}", L.t("el más largo ", "longest ") + duration(s.highs.longestMinutes))

        title(L.t("Patrón por hora del día", "Pattern by hour of day"))
        text(L.t("línea: mediana · banda oscura: 50 % · clara: 80 %", "line: median · dark band: 50 % · light: 80 %"), 12f, MUTED)
        chart(HourChart(activity, s.hours, prefs.mmol), 200)

        title(L.t("Observaciones", "Observations"))
        analysis.insights.forEach { text("• $it") }

        title(L.t("Análisis avanzado", "Advanced analysis"))
        analysis.metrics.forEach { row(it.name, it.value, it.note) }

        title(L.t("Día a día", "Day by day"))
        val format = DateTimeFormatter.ofPattern("EEE d MMM", if (L.english) Locale.US else Locale("es", "ES"))
        for (day in s.days)
            row(
                format.format(day.date), "${f(day.average)} · ${pct(day.inRange)}",
                L.t("mín ${v(day.min)} · máx ${v(day.max)} · bajas ${day.lows} · altas ${day.highs} · datos ${pct(day.coverage)}",
                    "min ${v(day.min)} · max ${v(day.max)} · lows ${day.lows} · highs ${day.highs} · data ${pct(day.coverage)}")
            )
    }

    private companion object {
        const val WHITE = -1
    }
}
