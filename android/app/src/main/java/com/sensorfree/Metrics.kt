package com.sensorfree

import java.time.Instant
import kotlin.math.sin

/** Otras mediciones que se pueden ver además de la glucosa. Cada una es una pestaña. */
enum class Vital(val id: String, private val es: String, private val en: String, val unit: String, val decimals: Int) {
    HEART("hr", "Pulso", "Heart rate", "bpm", 0),
    PRESSURE("bp", "Presión arterial", "Blood pressure", "mmHg", 0),
    OXYGEN("spo2", "Oxígeno en sangre", "Blood oxygen", "%", 0),
    TEMPERATURE("temp", "Temperatura", "Temperature", "°C", 1),
    WEIGHT("weight", "Peso", "Weight", "kg", 1);

    val title get() = L.t(es, en)
    /** La presión lleva dos valores: máxima y mínima. */
    val paired get() = this == PRESSURE

    companion object {
        fun byId(id: String) = values().firstOrNull { it.id == id }
    }
}

/** Una medición: [a] es el valor (en la presión, la máxima) y [b] la mínima. */
data class Sample(val timeMs: Long, val a: Double, val b: Double = 0.0)

fun Vital.format(value: Double): String =
    if (decimals == 0 || value == Math.rint(value) && this == Vital.OXYGEN) "%.0f".format(value) else "%.${decimals}f".format(value)

fun Vital.format(s: Sample): String = if (paired) "${format(s.a)}/${format(s.b)}" else format(s.a)

/** Resumen de un periodo: mínimo, promedio y máximo del valor principal (y el promedio de la mínima en la presión). */
data class Summary(val count: Int, val min: Double, val avg: Double, val max: Double, val avgB: Double)

object Metrics {
    fun summary(samples: List<Sample>): Summary? {
        if (samples.isEmpty()) return null
        return Summary(
            samples.size, samples.minOf { it.a }, samples.map { it.a }.average(),
            samples.maxOf { it.a }, samples.map { it.b }.average()
        )
    }

    /** Reduce a pocos puntos promediando por tramos de tiempo, para que la gráfica sea fluida. */
    fun downsample(samples: List<Sample>, maxPoints: Int): List<Sample> {
        if (samples.size <= maxPoints) return samples
        val first = samples.first().timeMs
        val span = (samples.last().timeMs - first).coerceAtLeast(1)
        return samples.groupBy { ((it.timeMs - first) * (maxPoints - 1) / span).toInt() }
            .toSortedMap().values.map { g -> Sample(g.map { it.timeMs }.average().toLong(), g.map { it.a }.average(), g.map { it.b }.average()) }
    }

    fun provider(context: android.content.Context, prefs: Prefs): MetricProvider =
        if (prefs.demo) DemoMetrics() else HealthConnectMetrics(context)
}

enum class MetricStatus { READY, NEEDS_APP, NEEDS_PERMISSION, UNAVAILABLE }

interface MetricProvider {
    /** Hilo de fondo: dice si se puede leer o qué falta. */
    fun status(metrics: Collection<Vital>): MetricStatus
    /** Hilo de fondo: las mediciones entre [from] y [to], de la más antigua a la más reciente. */
    fun read(metric: Vital, from: Long, to: Long): List<Sample>
}

/** Datos inventados para el modo demostración. */
class DemoMetrics : MetricProvider {
    override fun status(metrics: Collection<Vital>) = MetricStatus.READY

    override fun read(metric: Vital, from: Long, to: Long): List<Sample> {
        val step = when (metric) {
            Vital.HEART -> 10 * 60_000L
            Vital.OXYGEN -> 60 * 60_000L
            Vital.TEMPERATURE -> 6 * 60 * 60_000L
            Vital.PRESSURE -> 12 * 60 * 60_000L
            Vital.WEIGHT -> 24 * 60 * 60_000L
        }
        val out = mutableListOf<Sample>()
        var t = (from / step) * step
        while (t <= to) {
            val x = t / 3_600_000.0
            val hour = (t / 3_600_000L % 24).toInt()
            val wave = sin(x / 3.7) + 0.5 * sin(x / 1.3)
            out.add(when (metric) {
                Vital.HEART -> Sample(t, (if (hour in 0..6) 58.0 else 74.0) + 9 * wave)
                Vital.OXYGEN -> Sample(t, (97.0 + 1.2 * wave).coerceIn(93.0, 100.0))
                Vital.TEMPERATURE -> Sample(t, 36.5 + 0.25 * wave)
                Vital.PRESSURE -> Sample(t, 121 + 6 * wave, 78 + 4 * wave)
                Vital.WEIGHT -> Sample(t, 72.0 + 0.4 * wave - (t - from) / 8.64e7 * 0.02)
            })
            t += step
        }
        return out.filter { it.timeMs in from..to }
    }
}

/** Lee de Health Connect, el almacén de salud de Android donde escriben relojes y aparatos. */
class HealthConnectMetrics(private val context: android.content.Context) : MetricProvider {
    private val client by lazy { androidx.health.connect.client.HealthConnectClient.getOrCreate(context) }

    override fun status(metrics: Collection<Vital>): MetricStatus {
        if (androidx.health.connect.client.HealthConnectClient.getSdkStatus(context) != androidx.health.connect.client.HealthConnectClient.SDK_AVAILABLE)
            return if (androidx.health.connect.client.HealthConnectClient.getSdkStatus(context) == androidx.health.connect.client.HealthConnectClient.SDK_UNAVAILABLE)
                MetricStatus.UNAVAILABLE else MetricStatus.NEEDS_APP
        val granted = kotlinx.coroutines.runBlocking { client.permissionController.getGrantedPermissions() }
        return if (permissions(metrics).all { it in granted }) MetricStatus.READY else MetricStatus.NEEDS_PERMISSION
    }

    override fun read(metric: Vital, from: Long, to: Long): List<Sample> = kotlinx.coroutines.runBlocking {
        val range = androidx.health.connect.client.time.TimeRangeFilter.between(Instant.ofEpochMilli(from), Instant.ofEpochMilli(to))
        val out = mutableListOf<Sample>()
        var token: String? = null
        var pages = 0
        do {
            when (metric) {
                Vital.HEART -> {
                    val r = client.readRecords(androidx.health.connect.client.request.ReadRecordsRequest(androidx.health.connect.client.records.HeartRateRecord::class, range, pageSize = 5000, pageToken = token))
                    r.records.forEach { rec -> rec.samples.forEach { out.add(Sample(it.time.toEpochMilli(), it.beatsPerMinute.toDouble())) } }
                    token = r.pageToken
                }
                Vital.PRESSURE -> {
                    val r = client.readRecords(androidx.health.connect.client.request.ReadRecordsRequest(androidx.health.connect.client.records.BloodPressureRecord::class, range, pageSize = 5000, pageToken = token))
                    r.records.forEach { out.add(Sample(it.time.toEpochMilli(), it.systolic.inMillimetersOfMercury, it.diastolic.inMillimetersOfMercury)) }
                    token = r.pageToken
                }
                Vital.OXYGEN -> {
                    val r = client.readRecords(androidx.health.connect.client.request.ReadRecordsRequest(androidx.health.connect.client.records.OxygenSaturationRecord::class, range, pageSize = 5000, pageToken = token))
                    r.records.forEach { out.add(Sample(it.time.toEpochMilli(), it.percentage.value)) }
                    token = r.pageToken
                }
                Vital.TEMPERATURE -> {
                    val r = client.readRecords(androidx.health.connect.client.request.ReadRecordsRequest(androidx.health.connect.client.records.BodyTemperatureRecord::class, range, pageSize = 5000, pageToken = token))
                    r.records.forEach { out.add(Sample(it.time.toEpochMilli(), it.temperature.inCelsius)) }
                    token = r.pageToken
                }
                Vital.WEIGHT -> {
                    val r = client.readRecords(androidx.health.connect.client.request.ReadRecordsRequest(androidx.health.connect.client.records.WeightRecord::class, range, pageSize = 5000, pageToken = token))
                    r.records.forEach { out.add(Sample(it.time.toEpochMilli(), it.weight.inKilograms)) }
                    token = r.pageToken
                }
            }
        } while (token != null && ++pages < 6)
        out.sortedBy { it.timeMs }
    }

    companion object {
        const val PACKAGE = "com.google.android.apps.healthdata"

        fun permissions(metrics: Collection<Vital>): Set<String> = metrics.map {
            androidx.health.connect.client.permission.HealthPermission.getReadPermission(
                when (it) {
                    Vital.HEART -> androidx.health.connect.client.records.HeartRateRecord::class
                    Vital.PRESSURE -> androidx.health.connect.client.records.BloodPressureRecord::class
                    Vital.OXYGEN -> androidx.health.connect.client.records.OxygenSaturationRecord::class
                    Vital.TEMPERATURE -> androidx.health.connect.client.records.BodyTemperatureRecord::class
                    Vital.WEIGHT -> androidx.health.connect.client.records.WeightRecord::class
                }
            )
        }.toSet()
    }
}
