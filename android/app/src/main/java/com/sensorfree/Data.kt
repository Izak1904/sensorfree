package com.sensorfree

import java.io.File
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import java.util.TreeMap
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.sqrt

/** Historial local (90 días). La nube solo entrega unas 12 h, así que se va acumulando aquí. */
class HistoryStore(private val file: File?, now: Long = System.currentTimeMillis()) {
    private val byMinute = TreeMap<Long, Reading>()

    init {
        if (file != null && file.exists()) {
            var expired = false
            file.forEachLine { line ->
                val p = line.split(',')
                val t = p.getOrNull(0)?.toLongOrNull()
                val v = p.getOrNull(1)?.toIntOrNull()
                if (t != null && v != null) {
                    if (t * 1000 < now - KEEP_DAYS * DAY_MS) expired = true
                    else byMinute[t / 60] = Reading(v, t * 1000, p.getOrNull(2)?.toIntOrNull() ?: 0)
                }
            }
            if (expired) file.writeText(byMinute.values.joinToString("") { line(it) })
        }
    }

    private fun line(r: Reading) = "${r.timeMs / 1000},${r.mgdl},${r.trend}\n"

    @Synchronized
    fun add(readings: List<Reading>) {
        val fresh = StringBuilder()
        for (r in readings) if (byMinute.putIfAbsent(r.timeMs / 60_000, r) == null) fresh.append(line(r))
        if (fresh.isNotEmpty()) file?.appendText(fresh.toString())
    }

    @Synchronized
    fun between(from: Long, to: Long): List<Reading> = byMinute.values.filter { it.timeMs in from..to }

    fun csv(from: Long): String {
        val format = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.US)
        return "local_time,utc_time,mg_dl,mmol_l,trend\n" + between(from, Long.MAX_VALUE).joinToString("") {
            val instant = Instant.ofEpochMilli(it.timeMs)
            "${format.format(instant.atZone(ZoneId.systemDefault()))},$instant,${it.mgdl}," +
                "${String.format(Locale.US, "%.1f", it.mgdl / 18.0182)},${it.arrow}\n"
        }
    }

    companion object {
        const val KEEP_DAYS = 90L
        const val DAY_MS = 86_400_000L
    }
}

data class Episodes(val count: Int, val totalMinutes: Int, val longestMinutes: Int)
data class HourStat(val hour: Int, val p10: Double, val p25: Double, val median: Double, val p75: Double, val p90: Double)
data class DayStat(
    val date: LocalDate, val average: Double, val min: Int, val max: Int,
    val inRange: Double, val lows: Int, val highs: Int, val coverage: Double,
)

private const val SLOT_MS = 900_000L

/** Tramo de 15 minutos, para que las horas con más lecturas no pesen más. */
private data class Slot(val index: Long, val value: Double) {
    val time: ZonedDateTime by lazy { Instant.ofEpochMilli(index * SLOT_MS).atZone(ZoneId.systemDefault()) }
}

private fun toSlots(readings: List<Reading>) = readings.groupBy { it.timeMs / SLOT_MS }.toSortedMap()
    .map { (index, list) -> Slot(index, list.map { it.mgdl }.average()) }

private fun percentile(sorted: List<Double>, p: Double): Double {
    if (sorted.isEmpty()) return 0.0
    val i = (sorted.size - 1) * p
    val a = floor(i).toInt()
    val b = ceil(i).toInt()
    return sorted[a] + (sorted[b] - sorted[a]) * (i - a)
}

private fun runs(slots: List<Slot>, outside: (Double) -> Boolean): Episodes {
    var count = 0
    var total = 0
    var longest = 0
    var first = 0L
    var last = Long.MIN_VALUE / 2
    fun close() {
        if (count == 0) return
        val minutes = (last - first + 1).toInt() * 15
        total += minutes
        longest = max(longest, minutes)
    }
    for (s in slots) {
        if (!outside(s.value)) continue
        // Un tramo que falte no parte el episodio en dos.
        if (s.index - last > 2) { close(); count++; first = s.index }
        last = s.index
    }
    close()
    return Episodes(count, total, longest)
}

class Stats private constructor(readings: List<Reading>, days: Int) {
    private val slots = toSlots(readings)
    private val values = slots.map { it.value }.sorted()
    private fun share(test: (Double) -> Boolean) = values.count(test).toDouble() / values.size

    val min = readings.minOf { it.mgdl }
    val max = readings.maxOf { it.mgdl }
    val mean = values.average()
    val sd = sqrt(values.sumOf { (it - mean) * (it - mean) } / values.size)
    val cv = sd / mean * 100
    val gmi = 3.31 + 0.02392 * mean
    val median = percentile(values, 0.5)
    val coverage = min(1.0, values.size / (days * 96.0))

    // Rangos clínicos estándar (consenso internacional), no los umbrales de alerta.
    val veryLow = share { it < 54 }
    val low = share { it >= 54 && it < 70 }
    val inRange = share { it >= 70 && it <= 180 }
    val high = share { it > 180 && it <= 250 }
    val veryHigh = share { it > 250 }
    val lows = runs(slots) { it < 70 }
    val highs = runs(slots) { it > 180 }
    val night = slots.filter { it.time.hour < 6 }.map { it.value }.average().takeUnless { it.isNaN() } ?: 0.0
    val daytime = slots.filter { it.time.hour >= 6 }.map { it.value }.average().takeUnless { it.isNaN() } ?: 0.0

    val hours = slots.groupBy { it.time.hour }.toSortedMap().map { (hour, list) ->
        val v = list.map { it.value }.sorted()
        HourStat(hour, percentile(v, .1), percentile(v, .25), percentile(v, .5), percentile(v, .75), percentile(v, .9))
    }
    val days = slots.groupBy { it.time.toLocalDate() }.toSortedMap(reverseOrder()).map { (date, list) ->
        DayStat(
            date, list.map { it.value }.average(), list.minOf { it.value }.roundToInt(), list.maxOf { it.value }.roundToInt(),
            list.count { it.value >= 70 && it.value <= 180 }.toDouble() / list.size,
            runs(list) { it < 70 }.count, runs(list) { it > 180 }.count, min(1.0, list.size / 96.0)
        )
    }

    companion object {
        fun compute(readings: List<Reading>, days: Int) = if (readings.isEmpty()) null else Stats(readings, days)
    }
}

data class Metric(val name: String, val value: String, val note: String)

/** Índices avanzados y observaciones descriptivas. No son un diagnóstico. */
class Analysis(val metrics: List<Metric>, val insights: List<String>) {
    companion object {
        /** Índices de riesgo de Kovatchev (hipoglucemia, hiperglucemia). */
        fun risk(values: List<Double>): Pair<Double, Double> {
            var low = 0.0
            var high = 0.0
            for (v in values) {
                val f = 1.509 * (ln(max(v, 20.0)).pow(1.084) - 5.381)
                if (f < 0) low += 10 * f * f else high += 10 * f * f
            }
            return if (values.isEmpty()) 0.0 to 0.0 else low / values.size to high / values.size
        }

        /** Glycemia Risk Index, de 0 (mejor) a 100. Las fracciones van de 0 a 1. */
        fun gri(veryLow: Double, low: Double, veryHigh: Double, high: Double) =
            min(100.0, 100 * (3.0 * veryLow + 2.4 * low + 1.6 * veryHigh + 0.8 * high))

        /** Amplitud media de las oscilaciones mayores que una desviación estándar (MAGE). */
        private fun mage(v: List<Double>, sd: Double): Double {
            if (v.size < 3) return 0.0
            val swings = mutableListOf<Double>()
            var anchor = v[0]
            var extreme = v[0]
            var direction = 0.0
            for (x in v) {
                if (direction == 0.0) {
                    if (abs(x - anchor) > sd) { direction = sign(x - anchor); extreme = x }
                    continue
                }
                if ((x - extreme) * direction > 0) extreme = x
                else if ((extreme - x) * direction > sd) {
                    swings.add(abs(extreme - anchor))
                    anchor = extreme
                    extreme = x
                    direction = -direction
                }
            }
            if (direction != 0.0) swings.add(abs(extreme - anchor))
            return if (swings.isEmpty()) 0.0 else swings.average()
        }

        fun compute(readings: List<Reading>, previous: List<Reading>, days: Int, mmol: Boolean): Analysis? {
            val stats = Stats.compute(readings, days) ?: return null
            val slots = toSlots(readings)
            val values = slots.map { it.value }
            val bySlot = slots.associate { it.index to it.value }
            val locale = if (L.english) Locale.US else Locale("es", "ES")
            val dayFormat = DateTimeFormatter.ofPattern("EEE d MMM", locale)
            val unit = if (mmol) "mmol/L" else "mg/dL"
            fun f(mgdl: Double) = formatValue(mgdl.roundToInt(), mmol)
            fun signed(v: Double) = (if (v > 0) "+" else if (v < 0) "-" else "") + f(abs(v))
            fun pct(v: Double) = "${(v * 100).roundToInt()} %"

            val metrics = mutableListOf<Metric>()
            fun add(es: String, en: String, value: String, noteEs: String, noteEn: String) =
                metrics.add(Metric(L.t(es, en), value, L.t(noteEs, noteEn)))

            val (lbgi, hbgi) = risk(values)
            val tight = values.count { it >= 70 && it <= 140 }.toDouble() / values.size
            add("Rango estrecho 70–140", "Tight range 70–140", pct(tight), "referencia: más de 50 %", "reference: above 50 %")
            add("Índice de riesgo GRI", "Glycemia Risk Index (GRI)", "${gri(stats.veryLow, stats.low, stats.veryHigh, stats.high).roundToInt()}",
                "0 es lo mejor, 100 lo peor", "0 is best, 100 worst")
            add("Riesgo de hipoglucemia (LBGI)", "Low glucose risk (LBGI)", String.format(locale, "%.1f", lbgi),
                if (lbgi < 1.1) "mínimo" else if (lbgi < 2.5) "bajo" else if (lbgi < 5) "moderado" else "alto",
                if (lbgi < 1.1) "minimal" else if (lbgi < 2.5) "low" else if (lbgi < 5) "moderate" else "high")
            add("Riesgo de hiperglucemia (HBGI)", "High glucose risk (HBGI)", String.format(locale, "%.1f", hbgi),
                if (hbgi < 4.5) "bajo" else if (hbgi < 9) "moderado" else "alto",
                if (hbgi < 4.5) "low" else if (hbgi < 9) "moderate" else "high")
            add("A1c estimada (ADAG)", "Estimated A1c (ADAG)", String.format(locale, "%.1f %%", (stats.mean + 46.7) / 28.7),
                "cálculo, no es un análisis", "calculated, not a lab test")
            add("Índice J", "J-index", "${(0.001 * (stats.mean + stats.sd).pow(2)).roundToInt()}",
                "combina nivel y variabilidad", "combines level and variability")
            add("Amplitud de oscilaciones (MAGE)", "Swing amplitude (MAGE)", f(mage(values, stats.sd)), unit, unit)

            val daily = slots.mapNotNull { s -> bySlot[s.index - 96]?.let { abs(s.value - it) } }
            if (daily.isNotEmpty())
                add("Diferencia entre días (MODD)", "Day-to-day difference (MODD)", f(daily.average()), "misma hora, día anterior", "same time, previous day")

            // 2 mg/dL por minuto equivale a 30 mg/dL en 15 minutos.
            val steps = slots.mapNotNull { s -> bySlot[s.index - 1]?.let { s.value - it } }
            add("Subidas rápidas", "Fast rises", "${steps.count { it >= 30 }}", "30 mg/dL o más en 15 min", "30 mg/dL or more in 15 min")
            add("Bajadas rápidas", "Fast falls", "${steps.count { it <= -30 }}", "30 mg/dL o más en 15 min", "30 mg/dL or more in 15 min")

            val dawn = slots.groupBy { it.time.toLocalDate() }.values.mapNotNull { day ->
                val early = day.filter { it.time.hour == 3 }.map { it.value }
                val wake = day.filter { it.time.hour == 7 }.map { it.value }
                if (early.isEmpty() || wake.isEmpty()) null else wake.average() - early.average()
            }
            if (dawn.isNotEmpty())
                add("Cambio al amanecer (3 h → 7 h)", "Dawn change (3 h → 7 h)", signed(dawn.average()), "fenómeno del alba", "dawn phenomenon")

            val weekdays = slots.groupBy { it.time.dayOfWeek }.filter { it.value.size >= 24 }
                .map { (day, list) -> day to list.map { it.value }.average() }.sortedBy { it.second }
            if (weekdays.size > 1) {
                fun name(d: DayOfWeek) = d.getDisplayName(TextStyle.FULL, locale)
                add("Día de la semana más alto", "Highest weekday", name(weekdays.last().first),
                    "promedio ${f(weekdays.last().second)}", "average ${f(weekdays.last().second)}")
                add("Día de la semana más bajo", "Lowest weekday", name(weekdays.first().first),
                    "promedio ${f(weekdays.first().second)}", "average ${f(weekdays.first().second)}")
            }

            val full = stats.days.filter { it.coverage >= 0.5 }.sortedBy { it.inRange }
            if (full.size > 1) {
                add("Mejor día", "Best day", dayFormat.format(full.last().date), "${pct(full.last().inRange)} en rango", "${pct(full.last().inRange)} in range")
                add("Día más difícil", "Hardest day", dayFormat.format(full.first().date), "${pct(full.first().inRange)} en rango", "${pct(full.first().inRange)} in range")
            }

            // Comparación con el periodo anterior, solo si tiene datos suficientes.
            val before = Stats.compute(previous, days)
            if (before != null && before.coverage >= 0.3) {
                add("Promedio vs. periodo anterior", "Average vs. previous period", signed(stats.mean - before.mean),
                    "antes ${f(before.mean)}", "before ${f(before.mean)}")
                add("En rango vs. periodo anterior", "In range vs. previous period",
                    String.format(Locale.US, "%+d pts", ((stats.inRange - before.inRange) * 100).roundToInt()),
                    "antes ${pct(before.inRange)}", "before ${pct(before.inRange)}")
                add("Episodios bajos vs. anterior", "Low episodes vs. previous",
                    String.format(Locale.US, "%+d", stats.lows.count - before.lows.count),
                    "antes ${before.lows.count}", "before ${before.lows.count}")
            }

            val insights = mutableListOf<String>()
            fun say(es: String, en: String) = insights.add(L.t(es, en))
            if (stats.coverage < 0.7)
                say("Solo hay ${pct(stats.coverage)} de datos en este periodo: toma las cifras como orientativas.",
                    "Only ${pct(stats.coverage)} of the period has data: treat the figures as rough.")
            say("Tiempo en rango ${pct(stats.inRange)} (la referencia habitual es más de 70 %).",
                "Time in range ${pct(stats.inRange)} (the usual reference is above 70 %).")
            val below = String.format(locale, "%.1f %%", (stats.low + stats.veryLow) * 100)
            say("Por debajo de 70: $below (referencia: menos de 4 %).", "Below 70: $below (reference: under 4 %).")
            val cv = stats.cv.roundToInt()
            if (stats.cv <= 36) say("Glucosa estable: variabilidad $cv %.", "Stable glucose: variability $cv %.")
            else say("Glucosa variable: $cv % (se considera estable hasta 36 %).", "Variable glucose: $cv % (stable means up to 36 %).")
            fun block(outside: (Double) -> Boolean, es: String, en: String) {
                val worst = slots.filter { outside(it.value) }.groupBy { it.time.hour / 4 }.maxByOrNull { it.value.size } ?: return
                val from = worst.key * 4
                say("$es se concentran entre las $from y las ${from + 4} h.", "$en cluster between $from:00 and ${from + 4}:00.")
            }
            block({ it < 70 }, "Las bajas", "Lows")
            block({ it > 180 }, "Las altas", "Highs")
            if (dawn.size >= 3 && dawn.average() > 20)
                say("Sueles subir unos ${f(dawn.average())} $unit entre las 3 y las 7 h.",
                    "You tend to rise about ${f(dawn.average())} $unit between 3:00 and 7:00.")
            say("Observaciones automáticas, no un diagnóstico: coméntalas con tu médico.",
                "Automatic observations, not a diagnosis: discuss them with your doctor.")
            return Analysis(metrics, insights)
        }
    }
}
