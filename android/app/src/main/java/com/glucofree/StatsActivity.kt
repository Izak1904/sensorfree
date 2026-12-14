package com.glucofree

import android.app.Activity
import android.content.Intent
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.WindowInsets
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

class StatsActivity : Activity() {
    private lateinit var prefs: Prefs
    private lateinit var content: LinearLayout
    private var days = 7
    private val d get() = resources.displayMetrics.density

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        L.set(prefs.language)
        title = L.t("Estadísticas", "Statistics")

        val pad = (16 * d).toInt()
        val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(pad, pad, pad, pad) }
        val periods = listOf(1, 7, 14, 30, 90)
        val spinner = Spinner(this)
        spinner.adapter = ArrayAdapter(
            this, android.R.layout.simple_spinner_dropdown_item,
            listOf(L.t("Últimas 24 h", "Last 24 h"), L.t("7 días", "7 days"), L.t("14 días", "14 days"), L.t("30 días", "30 days"), L.t("90 días", "90 days"))
        )
        spinner.setSelection(1)
        spinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                days = periods[position]
                render()
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
        column.addView(spinner)
        column.addView(Button(this).apply {
            text = L.t("Exportar CSV", "Export CSV")
            setOnClickListener {
                startActivityForResult(
                    Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("text/csv")
                        .putExtra(Intent.EXTRA_TITLE, "glucofree.csv"), EXPORT
                )
            }
        })
        content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        column.addView(content)

        val scroll = ScrollView(this).apply { setBackgroundColor(0xFF111622.toInt()); addView(column) }
        scroll.setOnApplyWindowInsetsListener { v, insets ->
            if (Build.VERSION.SDK_INT >= 30) {
                val bars = insets.getInsets(WindowInsets.Type.systemBars())
                v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            }
            insets
        }
        setContentView(scroll)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        val uri = data?.data ?: return
        if (requestCode != EXPORT || resultCode != RESULT_OK) return
        val csv = State.history(this, prefs).csv(System.currentTimeMillis() - days * HistoryStore.DAY_MS)
        val ok = runCatching { contentResolver.openOutputStream(uri)!!.use { it.write(csv.toByteArray()) } }.isSuccess
        Toast.makeText(this, if (ok) L.t("Exportado", "Exported") else L.t("No se pudo exportar", "Could not export"), Toast.LENGTH_LONG).show()
    }

    private fun text(value: String, size: Float = 14f, color: Int = WHITE, bold: Boolean = false) {
        content.addView(TextView(this).apply {
            text = value
            textSize = size
            setTextColor(color)
            if (bold) typeface = Typeface.DEFAULT_BOLD
        })
    }

    private fun title(value: String) {
        text("")
        text(value, 18f, bold = true)
    }

    /** Nombre a la izquierda, valor a la derecha y nota debajo. */
    private fun row(name: String, value: String, note: String = "", color: Int = WHITE) {
        val line = LinearLayout(this)
        line.addView(TextView(this).apply { text = name; setTextColor(color) }, LinearLayout.LayoutParams(0, -2, 1f))
        line.addView(TextView(this).apply { text = value; setTextColor(WHITE); typeface = Typeface.DEFAULT_BOLD })
        line.setPadding(0, (6 * d).toInt(), 0, 0)
        content.addView(line)
        if (note.isNotEmpty()) text(note, 12f, MUTED)
    }

    private fun chart(view: View, height: Int) = content.addView(view, LinearLayout.LayoutParams(-1, (height * d).toInt()))

    private fun render() {
        content.removeAllViews()
        val now = System.currentTimeMillis()
        val store = State.history(this, prefs)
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
        chart(RangeBar(this, ranges.map { it.second to it.third }), 18)
        for ((name, share, color) in ranges.reversed())
            row("● $name", String.format(Locale.US, "%.1f %%", share * 100),
                duration((share * 1440).roundToInt()) + L.t(" al día", " a day"), color)
        row(L.t("Episodios bajos", "Low episodes"), "${s.lows.count}", L.t("el más largo ", "longest ") + duration(s.lows.longestMinutes))
        row(L.t("Episodios altos", "High episodes"), "${s.highs.count}", L.t("el más largo ", "longest ") + duration(s.highs.longestMinutes))

        title(L.t("Patrón por hora del día", "Pattern by hour of day"))
        text(L.t("línea: mediana · banda oscura: 50 % · clara: 80 %", "line: median · dark band: 50 % · light: 80 %"), 12f, MUTED)
        chart(HourChart(this, s.hours, prefs.mmol), 200)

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

    companion object {
        private const val EXPORT = 1
        private const val WHITE = -1
        private const val MUTED = 0xFF94A0B8.toInt()
    }
}
