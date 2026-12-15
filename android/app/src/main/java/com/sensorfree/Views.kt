package com.sensorfree

import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.view.MotionEvent
import android.view.View
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** Gráfica que se puede recorrer con el dedo y moverse hacia atrás en el tiempo. */
class GraphView(context: Context) : View(context) {
    var hours = 12
        set(v) { field = v; cursor = null; reload() }
    private var back = 0L
    private var cursor: Long? = null
    private var limits = Limits()
    private var mmol = false
    private var points = listOf<Reading>()
    private var history: HistoryStore? = null
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var downX = 0f
    private var downY = 0f
    private val d = resources.displayMetrics.density

    fun show(store: HistoryStore, l: Limits, inMmol: Boolean) {
        history = store
        limits = l
        mmol = inMmol
        reload()
    }

    /** Positivo va hacia el pasado, en cuartos de la ventana. */
    fun scroll(steps: Int) {
        back = (back + steps * hours * 900_000L).coerceIn(0, HistoryStore.KEEP_DAYS * HistoryStore.DAY_MS)
        cursor = null
        reload()
    }

    fun toNow() {
        back = 0
        cursor = null
        reload()
    }

    private val to get() = System.currentTimeMillis() - back
    private val from get() = to - hours * 3_600_000L

    private fun reload() {
        points = history?.between(from, to) ?: emptyList()
        invalidate()
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.action) {
            MotionEvent.ACTION_DOWN -> { downX = e.x; downY = e.y }
            // Solo si el gesto es horizontal se le quita el control al desplazamiento vertical.
            MotionEvent.ACTION_MOVE -> if (abs(e.x - downX) > abs(e.y - downY)) parent.requestDisallowInterceptTouchEvent(true)
            MotionEvent.ACTION_CANCEL -> return true
        }
        cursor = from + ((e.x / width).coerceIn(0f, 1f) * (to - from)).toLong()
        invalidate()
        return true
    }

    private fun stamp(time: Long): String {
        val day = SimpleDateFormat("d/M", Locale.US)
        val clock = SimpleDateFormat("HH:mm", Locale.US).format(Date(time))
        return if (day.format(Date(time)) == day.format(Date())) clock else "${day.format(Date(time))} $clock"
    }

    override fun onDraw(canvas: Canvas) {
        val start = from
        val span = (to - start).toFloat()
        val top = 28 * d
        val bottom = height - 16 * d
        val max = maxOf(250, (points.maxOfOrNull { it.mgdl } ?: 0) + 20).toFloat()
        val min = 40f
        fun x(t: Long) = (t - start) / span * (width - 8 * d) + 4 * d
        fun y(v: Int) = bottom - (v.toFloat().coerceIn(min, max) - min) / (max - min) * (bottom - top)

        paint.style = Paint.Style.FILL
        paint.color = 0x1E2EC47A
        canvas.drawRect(0f, y(limits.high), width.toFloat(), y(limits.low), paint)
        paint.color = 0xFF94A0B8.toInt()
        paint.textSize = 11 * d
        canvas.drawText(formatValue(limits.high, mmol), 0f, y(limits.high) - 3 * d, paint)
        canvas.drawText(formatValue(limits.low, mmol), 0f, y(limits.low) + 12 * d, paint)
        canvas.drawText(stamp(start), 0f, height - 2 * d, paint)
        val end = if (back == 0L) L.t("ahora", "now") else stamp(to)
        canvas.drawText(end, width - paint.measureText(end), height - 2 * d, paint)
        if (points.isEmpty()) canvas.drawText(L.t("Sin datos en este tramo", "No data in this period"), width / 3f, height / 2f, paint)

        paint.style = Paint.Style.STROKE
        paint.strokeWidth = d
        paint.color = 0x5A94A0B8
        paint.pathEffect = DashPathEffect(floatArrayOf(6 * d, 4 * d), 0f)
        canvas.drawLine(0f, y(limits.low), width.toFloat(), y(limits.low), paint)
        canvas.drawLine(0f, y(limits.high), width.toFloat(), y(limits.high), paint)
        paint.pathEffect = null
        paint.strokeWidth = 2 * d

        points.forEachIndexed { i, p ->
            paint.color = limits.level(p, p.timeMs).color
            val previous = points.getOrNull(i - 1)
            // No se unen puntos separados por huecos sin datos.
            if (previous != null && p.timeMs - previous.timeMs <= 30 * 60_000)
                canvas.drawLine(x(previous.timeMs), y(previous.mgdl), x(p.timeMs), y(p.mgdl), paint)
            if (i == points.lastIndex || points.size < 60) {
                paint.style = Paint.Style.FILL
                canvas.drawCircle(x(p.timeMs), y(p.mgdl), (if (i == points.lastIndex) 5 else 2) * d, paint)
                paint.style = Paint.Style.STROKE
            }
        }

        val at = cursor ?: return
        val near = points.minByOrNull { abs(it.timeMs - at) } ?: return
        paint.color = 0xFFFFFFFF.toInt()
        paint.strokeWidth = d
        canvas.drawLine(x(near.timeMs), top, x(near.timeMs), bottom, paint)
        paint.style = Paint.Style.FILL
        canvas.drawCircle(x(near.timeMs), y(near.mgdl), 6 * d, paint)
        paint.textSize = 16 * d
        val text = "${formatValue(near.mgdl, mmol)} ${near.arrow} · ${stamp(near.timeMs)}"
        val width = paint.measureText(text)
        canvas.drawText(text, (x(near.timeMs) - width / 2).coerceIn(0f, this.width - width), 18 * d, paint)
    }
}

/** Barra apilada del tiempo en rango. */
class RangeBar(context: Context, private val parts: List<Pair<Double, Int>>) : View(context) {
    private val paint = Paint()

    override fun onDraw(canvas: Canvas) {
        var x = 0f
        val gap = 2 * resources.displayMetrics.density
        for ((share, color) in parts) {
            val w = (share * width).toFloat()
            if (w <= 0) continue
            paint.color = color
            canvas.drawRect(x, 0f, x + maxOf(1f, w - gap), height.toFloat(), paint)
            x += w
        }
    }
}

/** Patrón por hora: mediana y bandas del 50 % y 80 %. Tocando se ve cada hora. */
class HourChart(context: Context, private val hours: List<HourStat>, private val mmol: Boolean) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val d = resources.displayMetrics.density
    private var selected: Int? = null

    override fun onTouchEvent(e: MotionEvent): Boolean {
        selected = ((e.x - 28 * d) / (width - 34 * d) * 23).roundToInt().coerceIn(0, 23)
        invalidate()
        return true
    }

    override fun onDraw(canvas: Canvas) {
        val max = maxOf(250.0, hours.maxOf { it.p90 } + 20)
        val min = 40.0
        val top = 22 * d
        val bottom = height - 16 * d
        fun x(hour: Int) = 28 * d + hour / 23f * (width - 34 * d)
        fun y(v: Double) = (bottom - (v.coerceIn(min, max) - min) / (max - min) * (bottom - top)).toFloat()

        paint.style = Paint.Style.FILL
        paint.textSize = 11 * d
        for (v in listOf(70, 180)) {
            paint.color = 0xFF94A0B8.toInt()
            canvas.drawText(formatValue(v, mmol), 0f, y(v.toDouble()) + 4 * d, paint)
            paint.color = 0x4694A0B8
            canvas.drawRect(28 * d, y(v.toDouble()), width.toFloat(), y(v.toDouble()) + d, paint)
        }
        paint.color = 0xFF94A0B8.toInt()
        for (h in 0..21 step 3) canvas.drawText("${h}h", x(h) - 6 * d, height - 2 * d, paint)

        // Las horas sin datos cortan la banda y la línea.
        val runs = mutableListOf<MutableList<HourStat>>()
        for (h in hours) {
            if (runs.isEmpty() || h.hour != runs.last().last().hour + 1) runs.add(mutableListOf())
            runs.last().add(h)
        }
        for (run in runs) {
            fun band(upper: (HourStat) -> Double, lower: (HourStat) -> Double, color: Int) {
                val path = Path()
                run.forEachIndexed { i, h -> if (i == 0) path.moveTo(x(h.hour), y(upper(h))) else path.lineTo(x(h.hour), y(upper(h))) }
                run.asReversed().forEach { path.lineTo(x(it.hour), y(lower(it))) }
                path.close()
                paint.style = Paint.Style.FILL
                paint.color = color
                canvas.drawPath(path, paint)
            }
            band({ it.p90 }, { it.p10 }, 0x2860A5FA)
            band({ it.p75 }, { it.p25 }, 0x5060A5FA)
            paint.color = 0xFF60A5FA.toInt()
            paint.strokeWidth = 2 * d
            for (i in 1 until run.size)
                canvas.drawLine(x(run[i - 1].hour), y(run[i - 1].median), x(run[i].hour), y(run[i].median), paint)
            paint.style = Paint.Style.FILL
            if (run.size == 1) canvas.drawCircle(x(run[0].hour), y(run[0].median), 3 * d, paint)
        }

        val at = hours.firstOrNull { it.hour == selected } ?: return
        fun f(v: Double) = formatValue(v.roundToInt(), mmol)
        paint.color = 0xFFFFFFFF.toInt()
        canvas.drawRect(x(at.hour), top, x(at.hour) + d, bottom, paint)
        paint.textSize = 13 * d
        canvas.drawText(
            "${at.hour}:00 · ${L.t("mediana", "median")} ${f(at.median)} · 50 %: ${f(at.p25)}–${f(at.p75)}",
            28 * d, 14 * d, paint
        )
    }
}
