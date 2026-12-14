package com.glucofree

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Typeface
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

/** Estadísticas y análisis, dibujados debajo de la gráfica en la pantalla principal. */
class StatsSection(private val activity: Activity, private val prefs: Prefs) {
    var days = 7
        private set
    private var shown: Long? = null
    private val d get() = activity.resources.displayMetrics.density
    private val content = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }

    fun addTo(column: LinearLayout) {
        val periods = listOf(1, 7, 14, 30, 90)
        val spinner = Spinner(activity)
        spinner.adapter = ArrayAdapter(
            activity, android.R.layout.simple_spinner_dropdown_item,
            listOf(L.t("Últimas 24 h", "Last 24 h"), L.t("7 días", "7 days"), L.t("14 días", "14 days"), L.t("30 días", "30 days"), L.t("90 días", "90 days"))
        )
        spinner.setSelection(periods.indexOf(days))
        spinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                if (days == periods[position]) return
                days = periods[position]
                refresh(true)
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
        column.addView(spinner)
        column.addView(TextView(activity).apply {
            text = L.t("Toca una estadística para ver qué significa.", "Tap a statistic to see what it means.")
            textSize = 12f
            setTextColor(MUTED)
        })
        column.addView(content)
    }

    /** Si hay explicación, al tocar la vista se muestra. */
    private fun explainable(view: View, name: String) {
        val explanation = Glossary.explain(name) ?: return
        view.setOnClickListener {
            AlertDialog.Builder(activity).setTitle(name.removePrefix("● ")).setMessage(explanation).setPositiveButton("OK", null).show()
        }
    }

    private fun text(value: String, size: Float = 14f, color: Int = WHITE, bold: Boolean = false): TextView =
        TextView(activity).apply {
            text = value
            textSize = size
            setTextColor(color)
            if (bold) typeface = Typeface.DEFAULT_BOLD
            content.addView(this)
        }

    private fun title(value: String) {
        text("")
        explainable(text("$value  ⓘ", 18f, bold = true), value)
    }

    /** Nombre a la izquierda, valor a la derecha y nota debajo. */
    private fun row(name: String, value: String, note: String = "", color: Int = WHITE) {
        val line = LinearLayout(activity)
        line.addView(TextView(activity).apply { text = name; setTextColor(color) }, LinearLayout.LayoutParams(0, -2, 1f))
        line.addView(TextView(activity).apply { text = value; setTextColor(WHITE); typeface = Typeface.DEFAULT_BOLD })
        line.setPadding(0, (6 * d).toInt(), 0, 0)
        content.addView(line)
        explainable(line, name)
        if (note.isNotEmpty()) explainable(text(note, 12f, MUTED), name)
    }

    private fun chart(view: View, height: Int) = content.addView(view, LinearLayout.LayoutParams(-1, (height * d).toInt()))

    /** Vuelve a calcular todo solo si hay una lectura nueva, o si se fuerza. */
    fun refresh(force: Boolean = false) {
        val latest = State.snapshot?.current?.timeMs
        if (!force && latest == shown) return
        shown = latest
        render()
    }

    private fun render() {
        content.removeAllViews()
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
        row(L.t("Promedio", "Average"), "${f(s.mean)} $unit")
        row("GMI (≈ A1c)", String.format(Locale.US, "%.1f %%", s.gmi),
            if (s.days.size < 14) L.t("orientativo: menos de 14 días", "rough: under 14 days") else L.t("estimación", "estimate"))
        row(L.t("Variabilidad (CV)", "Variability (CV)"), "${s.cv.roundToInt()} %", L.t("estable si ≤ 36 %", "stable if ≤ 36 %"))
        row(L.t("Desviación estándar", "Standard deviation"), f(s.sd))
        row(L.t("Mediana", "Median"), f(s.median))
        row(L.t("Mínima / máxima", "Lowest / highest"), "${v(s.min)} / ${v(s.max)}")
        row(L.t("Noche (0–6 h) / día", "Night (0–6 h) / day"), "${f(s.night)} / ${f(s.daytime)}")
        row(L.t("Datos disponibles", "Data coverage"), pct(s.coverage), L.t("${s.days.size} días con datos", "${s.days.size} days with data"))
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
        const val MUTED = 0xFF94A0B8.toInt()
    }
}
