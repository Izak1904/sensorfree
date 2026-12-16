package com.sensorfree

import java.time.Instant
import kotlin.math.sin

/** Otras mediciones que se pueden ver además de la glucosa. Cada una es una pestaña. */
enum class Vital(val id: String, private val es: String, private val en: String, private val rawUnit: String, val decimals: Int) {
    HEART("hr", "Pulso", "Heart rate", "bpm", 0),
    PRESSURE("bp", "Presión arterial", "Blood pressure", "mmHg", 0),
    OXYGEN("spo2", "Oxígeno en sangre", "Blood oxygen", "%", 0),
    TEMPERATURE("temp", "Temperatura", "Temperature", "°C", 1),
    WEIGHT("weight", "Peso", "Weight", "kg", 1),
    // El reposo puede venir de Health Connect o de Gadgetbridge; estrés y variabilidad, solo de Gadgetbridge.
    RESTING("rhr", "Pulso en reposo", "Resting heart rate", "bpm", 0),
    STRESS("stress", "Estrés", "Stress", "/100", 0),
    HRV("hrv", "Variabilidad cardíaca", "Heart rate variability", "ms", 0),
    STEPS("steps", "Pasos", "Steps", "", 0),
    SLEEP("sleep", "Sueño", "Sleep", "h", 1);

    val unit get() = if (this == STEPS) L.t("pasos", "steps") else rawUnit
    /** Solo se leen de Gadgetbridge. */
    val gbOnly get() = this == STRESS || this == HRV
    /** Solo se leen de Health Connect. */
    val hcOnly get() = this == PRESSURE || this == WEIGHT || this == SLEEP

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
    if (this == Vital.SLEEP) Math.round(value * 60).let { "%d:%02d".format(it / 60, it % 60) }
    else if (decimals == 0 || value == Math.rint(value) && this == Vital.OXYGEN) "%.0f".format(value) else "%.${decimals}f".format(value)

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

    /** De dónde se lee cada medición: Gadgetbridge o Health Connect. */
    fun viaGadgetbridge(v: Vital, prefs: Prefs) = v.gbOnly || (!v.hcOnly && prefs.healthSource == Prefs.GADGETBRIDGE)

    /** Lee una medición; la temperatura sale del archivo de Gadgetbridge si Health Connect no la tiene. */
    fun readWithBackup(context: android.content.Context, prefs: Prefs, v: Vital, from: Long, to: Long): List<Sample> {
        val list = provider(context, prefs, v).read(v, from, to)
        return if (list.isEmpty() && usesBackup(prefs, v)) GadgetbridgeMetrics(context, prefs).read(v, from, to) else list
    }

    fun usesBackup(prefs: Prefs, v: Vital) = (v == Vital.TEMPERATURE || v == Vital.RESTING) && !viaGadgetbridge(v, prefs) && !prefs.demo && prefs.gbFile.isNotEmpty()

    fun provider(context: android.content.Context, prefs: Prefs, v: Vital): MetricProvider = when {
        prefs.demo -> DemoMetrics()
        viaGadgetbridge(v, prefs) -> GadgetbridgeMetrics(context, prefs)
        else -> HealthConnectMetrics(context)
    }
}

enum class MetricStatus { READY, NEEDS_APP, NEEDS_PERMISSION, NEEDS_SETUP, UNAVAILABLE }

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
            Vital.WEIGHT, Vital.RESTING, Vital.STEPS -> 24 * 60 * 60_000L
            Vital.STRESS -> 60 * 60_000L
            Vital.HRV -> 6 * 60 * 60_000L
            Vital.SLEEP -> 24 * 60 * 60_000L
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
                Vital.RESTING -> Sample(t, 58.0 + 3 * wave)
                Vital.STRESS -> Sample(t, (35.0 + 18 * wave).coerceIn(1.0, 99.0))
                Vital.HRV -> Sample(t, 48.0 + 12 * wave)
                Vital.STEPS -> Sample(t, 7500.0 + 2500 * wave)
                Vital.SLEEP -> Sample(t, 7.0 + 0.7 * wave)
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
        if (metric == Vital.STEPS) return@runBlocking dailySteps(from, to)
        val nights = mutableListOf<Night>()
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
                Vital.STRESS, Vital.HRV, Vital.STEPS -> return@runBlocking emptyList()
                Vital.RESTING -> {
                    val r = client.readRecords(androidx.health.connect.client.request.ReadRecordsRequest(androidx.health.connect.client.records.RestingHeartRateRecord::class, range, pageSize = 5000, pageToken = token))
                    r.records.forEach { out.add(Sample(it.time.toEpochMilli(), it.beatsPerMinute.toDouble())) }
                    token = r.pageToken
                }
                Vital.SLEEP -> {
                    val r = client.readRecords(androidx.health.connect.client.request.ReadRecordsRequest(androidx.health.connect.client.records.SleepSessionRecord::class, range, pageSize = 1000, pageToken = token))
                    r.records.forEach { rec ->
                        val awake = rec.stages.filter { it.stage in AWAKE }.map { it.startTime.toEpochMilli() to it.endTime.toEpochMilli() }
                        nights.add(Night(rec.startTime.toEpochMilli(), rec.endTime.toEpochMilli(), awake))
                    }
                    token = r.pageToken
                }
                Vital.WEIGHT -> {
                    val r = client.readRecords(androidx.health.connect.client.request.ReadRecordsRequest(androidx.health.connect.client.records.WeightRecord::class, range, pageSize = 5000, pageToken = token))
                    r.records.forEach { out.add(Sample(it.time.toEpochMilli(), it.weight.inKilograms)) }
                    token = r.pageToken
                }
            }
        } while (token != null && ++pages < 20)
        if (metric == Vital.SLEEP) return@runBlocking Gb.sleepByDay(nights)
        // Varias apps pueden anotar el reposo el mismo día: se muestra el último.
        if (metric == Vital.RESTING) return@runBlocking Gb.dailyLast(out.sortedBy { it.timeMs })
        out.sortedBy { it.timeMs }
    }

    /** Total de pasos de cada día. Health Connect no cuenta dos veces lo que escriben varias apps. */
    private suspend fun dailySteps(from: Long, to: Long): List<Sample> {
        val zone = java.time.ZoneId.systemDefault()
        val start = Instant.ofEpochMilli(from).atZone(zone).toLocalDate().atStartOfDay()
        val end = java.time.LocalDateTime.ofInstant(Instant.ofEpochMilli(to), zone)
        val total = androidx.health.connect.client.records.StepsRecord.COUNT_TOTAL
        return client.aggregateGroupByPeriod(
            androidx.health.connect.client.request.AggregateGroupByPeriodRequest(
                setOf(total), androidx.health.connect.client.time.TimeRangeFilter.between(start, end), java.time.Period.ofDays(1)
            )
        ).mapNotNull { day ->
            day.result[total]?.let { Sample(day.startTime.plusHours(12).atZone(zone).toInstant().toEpochMilli(), it.toDouble()) }
        }
    }

    companion object {
        /** Fases de una sesión en las que la persona no dormía. */
        private val AWAKE = setOf(
            androidx.health.connect.client.records.SleepSessionRecord.STAGE_TYPE_AWAKE,
            androidx.health.connect.client.records.SleepSessionRecord.STAGE_TYPE_OUT_OF_BED,
            androidx.health.connect.client.records.SleepSessionRecord.STAGE_TYPE_AWAKE_IN_BED
        )
        const val PACKAGE = "com.google.android.apps.healthdata"

        fun permissions(metrics: Collection<Vital>): Set<String> = metrics.filter { !it.gbOnly }.map {
            androidx.health.connect.client.permission.HealthPermission.getReadPermission(
                when (it) {
                    Vital.HEART -> androidx.health.connect.client.records.HeartRateRecord::class
                    Vital.PRESSURE -> androidx.health.connect.client.records.BloodPressureRecord::class
                    Vital.OXYGEN -> androidx.health.connect.client.records.OxygenSaturationRecord::class
                    Vital.TEMPERATURE -> androidx.health.connect.client.records.BodyTemperatureRecord::class
                    Vital.WEIGHT -> androidx.health.connect.client.records.WeightRecord::class
                    Vital.STEPS -> androidx.health.connect.client.records.StepsRecord::class
                    Vital.SLEEP -> androidx.health.connect.client.records.SleepSessionRecord::class
                    Vital.RESTING -> androidx.health.connect.client.records.RestingHeartRateRecord::class
                    else -> throw IllegalArgumentException(it.id)
                }
            )
        }.toSet()
    }
}

/**
 * Lee la base de datos que exporta Gadgetbridge (la app que se conecta al reloj, por ejemplo uno Huawei).
 * Gadgetbridge es otra app: SensorFree solo pide instalarla y lee el archivo que ella misma exporta.
 */
class GadgetbridgeMetrics(private val context: android.content.Context, private val prefs: Prefs) : MetricProvider {
    override fun status(metrics: Collection<Vital>): MetricStatus {
        if (!installed(context)) return MetricStatus.NEEDS_APP
        val uri = prefs.gbFile.takeIf { it.isNotEmpty() }?.let { android.net.Uri.parse(it) } ?: return MetricStatus.NEEDS_SETUP
        return try { context.contentResolver.openInputStream(uri)?.close(); MetricStatus.READY } catch (e: Exception) { MetricStatus.NEEDS_SETUP }
    }

    override fun read(metric: Vital, from: Long, to: Long): List<Sample> {
        val file = copy() ?: return emptyList()
        val db = android.database.sqlite.SQLiteDatabase.openDatabase(file.path, null, android.database.sqlite.SQLiteDatabase.OPEN_READONLY)
        db.use { d ->
            fun has(table: String) = d.rawQuery("SELECT 1 FROM sqlite_master WHERE type='table' AND name=?", arrayOf(table)).use { it.moveToFirst() }
            fun rows(sql: String, args: Array<String>, map: (android.database.Cursor) -> Sample?): List<Sample> =
                d.rawQuery(sql, args).use { c -> val out = ArrayList<Sample>(); while (c.moveToNext()) map(c)?.let(out::add); out }
            // Las muestras de actividad guardan segundos; las demás, milisegundos. Se acepta cualquiera.
            val lo = from / 1000
            val hi = to / 1000
            return when (metric) {
                Vital.HEART -> if (!has("HUAWEI_ACTIVITY_SAMPLE")) emptyList() else
                    rows("SELECT TIMESTAMP, HEART_RATE FROM HUAWEI_ACTIVITY_SAMPLE WHERE (TIMESTAMP BETWEEN ? AND ? OR TIMESTAMP BETWEEN ? AND ?) AND HEART_RATE BETWEEN 30 AND 250 ORDER BY TIMESTAMP", arrayOf("$lo", "$hi", "$from", "$to")) {
                        Sample(Gb.toMillis(it.getLong(0)), it.getDouble(1))
                    }
                Vital.OXYGEN -> if (!has("HUAWEI_ACTIVITY_SAMPLE")) emptyList() else
                    rows("SELECT TIMESTAMP, SPO FROM HUAWEI_ACTIVITY_SAMPLE WHERE (TIMESTAMP BETWEEN ? AND ? OR TIMESTAMP BETWEEN ? AND ?) AND SPO BETWEEN 50 AND 100 ORDER BY TIMESTAMP", arrayOf("$lo", "$hi", "$from", "$to")) {
                        Sample(Gb.toMillis(it.getLong(0)), it.getDouble(1))
                    }
                Vital.RESTING -> if (!has("HUAWEI_ACTIVITY_SAMPLE")) emptyList() else Gb.dailyLast(
                    rows("SELECT TIMESTAMP, RESTING_HEART_RATE FROM HUAWEI_ACTIVITY_SAMPLE WHERE (TIMESTAMP BETWEEN ? AND ? OR TIMESTAMP BETWEEN ? AND ?) AND RESTING_HEART_RATE BETWEEN 30 AND 150 ORDER BY TIMESTAMP", arrayOf("$lo", "$hi", "$from", "$to")) {
                        Sample(Gb.toMillis(it.getLong(0)), it.getDouble(1))
                    })
                Vital.STEPS -> if (!has("HUAWEI_ACTIVITY_SAMPLE")) emptyList() else Gb.dailySum(
                    rows("SELECT TIMESTAMP, STEPS FROM HUAWEI_ACTIVITY_SAMPLE WHERE (TIMESTAMP BETWEEN ? AND ? OR TIMESTAMP BETWEEN ? AND ?) AND STEPS > 0 ORDER BY TIMESTAMP", arrayOf("$lo", "$hi", "$from", "$to")) {
                        Sample(Gb.toMillis(it.getLong(0)), it.getDouble(1))
                    })
                Vital.TEMPERATURE -> if (!has("HUAWEI_TEMPERATURE_SAMPLE")) emptyList() else
                    rows("SELECT TIMESTAMP, TEMPERATURE FROM HUAWEI_TEMPERATURE_SAMPLE WHERE (TIMESTAMP BETWEEN ? AND ? OR TIMESTAMP BETWEEN ? AND ?) AND TEMPERATURE BETWEEN 25 AND 45 ORDER BY TIMESTAMP", arrayOf("$lo", "$hi", "$from", "$to")) {
                        Sample(Gb.toMillis(it.getLong(0)), it.getDouble(1))
                    }
                Vital.STRESS -> if (!has("HUAWEI_STRESS_SAMPLE")) emptyList() else
                    rows("SELECT TIMESTAMP, STRESS FROM HUAWEI_STRESS_SAMPLE WHERE (TIMESTAMP BETWEEN ? AND ? OR TIMESTAMP BETWEEN ? AND ?) AND STRESS BETWEEN 0 AND 100 ORDER BY TIMESTAMP", arrayOf("$lo", "$hi", "$from", "$to")) {
                        Sample(Gb.toMillis(it.getLong(0)), it.getDouble(1))
                    }
                Vital.HRV -> if (!has("HUAWEI_HRV_VALUE_SAMPLE")) emptyList() else
                    rows("SELECT TIMESTAMP, VALUE FROM HUAWEI_HRV_VALUE_SAMPLE WHERE (TIMESTAMP BETWEEN ? AND ? OR TIMESTAMP BETWEEN ? AND ?) AND VALUE > 0 ORDER BY TIMESTAMP", arrayOf("$lo", "$hi", "$from", "$to")) {
                        Sample(Gb.toMillis(it.getLong(0)), it.getDouble(1))
                    }
                else -> emptyList()
            }
        }
    }

    /** Copia el archivo exportado a la caché; solo se vuelve a copiar si cambió. */
    private fun copy(): java.io.File? = synchronized(PACKAGES) {
        // La pantalla, la búsqueda de pestañas vacías y el envío al PC leen a la vez: solo copia uno.
        val uri = android.net.Uri.parse(prefs.gbFile)
        val target = java.io.File(context.cacheDir, "gadgetbridge.db")
        val stamp = context.contentResolver.query(uri, arrayOf(android.provider.DocumentsContract.Document.COLUMN_LAST_MODIFIED, android.provider.DocumentsContract.Document.COLUMN_SIZE), null, null, null)
            ?.use { if (it.moveToFirst()) "${it.getLong(0)}-${it.getLong(1)}" else null }
        val marker = java.io.File(context.cacheDir, "gadgetbridge.stamp")
        if (target.exists() && stamp != null && marker.exists() && marker.readText() == "$uri $stamp") return@synchronized target
        context.contentResolver.openInputStream(uri)?.use { input -> target.outputStream().use { input.copyTo(it) } } ?: return@synchronized null
        if (stamp != null) marker.writeText("$uri $stamp") else marker.delete()
        target
    }

    companion object {
        /** Gadgetbridge (versión normal y de pruebas), publicada en F-Droid y Codeberg, no en Google Play. */
        val PACKAGES = listOf("nodomain.freeyourgadget.gadgetbridge", "nodomain.freeyourgadget.gadgetbridge.nightly", "nodomain.freeyourgadget.gadgetbridge.nightly_nopebble")
        const val INSTALL_URL = "https://f-droid.org/packages/nodomain.freeyourgadget.gadgetbridge/"

        fun installed(context: android.content.Context): Boolean {
            // Solo en una compilación de depuración: un archivo marcador permite probar sin tener Gadgetbridge.
            val debuggable = context.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0
            if (debuggable && java.io.File(context.filesDir, "gb-force").exists()) return true
            return PACKAGES.any { try { context.packageManager.getPackageInfo(it, 0); true } catch (e: Exception) { false } }
        }
    }
}

/** Una sesión de sueño y los ratos despierto dentro de ella. */
data class Night(val start: Long, val end: Long, val awake: List<Pair<Long, Long>> = emptyList())

/** Utilidades puras para los datos de Gadgetbridge (se prueban sin teléfono). */
object Gb {
    /** Segundos o milisegundos: un tiempo menor que 100 000 000 000 se toma como segundos. */
    fun toMillis(raw: Long) = if (raw < 100_000_000_000L) raw * 1000 else raw

    private fun dayStart(ms: Long): Long {
        val c = java.util.Calendar.getInstance().apply { timeInMillis = ms; set(java.util.Calendar.HOUR_OF_DAY, 12); set(java.util.Calendar.MINUTE, 0); set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0) }
        return c.timeInMillis
    }

    /** Horas dormidas por día (el día en que se despierta). Si dos apps anotan la misma noche, se cuenta una vez. */
    fun sleepByDay(nights: List<Night>): List<Sample> =
        nights.groupBy { dayStart(it.end) }.toSortedMap().map { (day, list) ->
            val asleep = list.flatMap { n ->
                var from = n.start
                val parts = mutableListOf<Pair<Long, Long>>()
                for ((a, b) in n.awake.sortedBy { it.first }) { if (a > from) parts.add(from to a); from = maxOf(from, b) }
                if (n.end > from) parts.add(from to n.end)
                parts
            }.sortedBy { it.first }
            var total = 0L
            var reached = Long.MIN_VALUE
            for ((a, b) in asleep) { if (b > reached) { total += b - maxOf(a, reached); reached = b } }
            Sample(day, total / 3_600_000.0)
        }

    /** Una suma por día (por ejemplo, los pasos). */
    fun dailySum(samples: List<Sample>): List<Sample> =
        samples.groupBy { dayStart(it.timeMs) }.toSortedMap().map { (day, g) -> Sample(day, g.sumOf { it.a }) }

    /** El último valor de cada día (por ejemplo, el pulso en reposo). */
    fun dailyLast(samples: List<Sample>): List<Sample> =
        samples.groupBy { dayStart(it.timeMs) }.toSortedMap().map { (day, g) -> Sample(day, g.maxByOrNull { it.timeMs }!!.a) }
}
