package com.sensorfree

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.text.ParsePosition
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import kotlin.math.roundToInt
import kotlin.math.sin

/** Español / English. */
object L {
    @Volatile var english = false

    fun set(language: String) {
        english = language == "en" || (language != "es" && Locale.getDefault().language != "es")
    }

    fun t(es: String, en: String) = if (english) en else es

    const val TERMS_VERSION = 5
    const val DONATE_URL = "https://ko-fi.com/M3U52CHAYW"
    val legal get() = t(
        "1. SensorFree NO es un producto sanitario ni una aplicación médica. Ninguna autoridad sanitaria la ha evaluado ni aprobado.\n\n2. No la uses para diagnosticar ni para decidir insulina, comida o medicamentos. Confirma con la app oficial o un glucómetro y consulta a tu médico.\n\n3. Los datos pueden ser erróneos, llegar tarde o no llegar, y las alertas pueden fallar. No dependas de ella para tu seguridad y mantén las alarmas oficiales. En una emergencia llama a los servicios de emergencia.\n\n4. La usas bajo tu propia responsabilidad y riesgo.\n\n5. Se entrega TAL CUAL, sin garantías. En la máxima medida permitida por la ley, los autores y colaboradores no responden de lesiones, muerte, daños, pérdida de datos ni bloqueo de cuentas derivados de usarla o de no poder usarla.\n\n6. No está afiliada ni respaldada por Abbott ni por Dexcom. FreeStyle, Libre, LibreLink y LibreLinkUp son marcas de Abbott; Dexcom es marca de Dexcom, Inc.; Nightscout, Tidepool, xDrip+, Juggluco y Gadgetbridge son proyectos o marcas de terceros independientes, Huawei es marca de Huawei Technologies (SensorFree no está afiliada a Huawei) y Health Connect es de Google. Gadgetbridge es una app aparte que instalas tú; SensorFree solo lee el archivo que ella exporta. Las mediciones de Health Connect (pulso, presión, oxígeno, temperatura, peso) solo se muestran: la app no las interpreta ni da alertas médicas. Usa interfaces no oficiales que pueden ir contra los términos de esas empresas.\n\n7. Cada empresa (Abbott, Dexcom, Tidepool, Google y otras) decide por su cuenta cómo y cuándo permite el acceso a sus datos, y puede cambiarlo o cerrarlo en cualquier momento y sin avisar. SensorFree usa esos accesos tal como existen hoy, no controla a esas empresas y por eso NO garantiza que la conexión funcione, ni que siga funcionando. Si una empresa cambia su método de acceso, la app puede mostrar datos con retraso, dejar de mostrarlos o dejar de funcionar hasta que se publique una actualización, y esa actualización puede no llegar. No dependas solo de SensorFree: usa siempre la app oficial de tu sensor.\n\n8. Usa solo tu cuenta, o datos que su titular te haya autorizado a ver.\n\nSi no estás de acuerdo, no uses la app.",
        "1. SensorFree is NOT a medical device or a medical application. No health authority has reviewed or approved it.\n\n2. Do not use it to diagnose or to decide on insulin, food or medication. Confirm with the official app or a glucose meter and talk to your doctor.\n\n3. Readings can be wrong, late or missing, and alerts can fail. Do not rely on it for your safety and keep the official alarms on. In an emergency call emergency services.\n\n4. You use it at your own risk and responsibility.\n\n5. It is provided AS IS, without warranty. To the fullest extent permitted by law, the authors and contributors are not liable for injury, death, damages, data loss or account suspension arising from using it or being unable to use it.\n\n6. It is not affiliated with or endorsed by Abbott or Dexcom. FreeStyle, Libre, LibreLink and LibreLinkUp are Abbott trademarks; Dexcom is a trademark of Dexcom, Inc.; Nightscout, Tidepool, xDrip+, Juggluco and Gadgetbridge are independent third-party projects or trademarks, Huawei is a trademark of Huawei Technologies (SensorFree is not affiliated with Huawei) and Health Connect belongs to Google. Gadgetbridge is a separate app that you install yourself; SensorFree only reads the file it exports. Health Connect measurements (heart rate, blood pressure, oxygen, temperature, weight) are only displayed: the app does not interpret them or raise medical alerts. It uses unofficial interfaces that may breach those companies' terms.\n\n7. Each company (Abbott, Dexcom, Tidepool, Google and others) decides on its own how and when it allows access to its data, and may change or shut it down at any time without notice. SensorFree uses those accesses as they exist today, does not control those companies, and therefore does NOT guarantee that the connection works or that it will keep working. If a company changes its access method, the app may show data late, stop showing it or stop working until an update is released, and that update may never come. Do not rely on SensorFree alone: always use the official app of your sensor.\n\n8. Use only your own account, or data its owner has authorised you to see.\n\nIf you do not agree, do not use the app."
    )
}

/** Una lectura. El valor siempre está en mg/dL. */
data class Reading(val mgdl: Int, val timeMs: Long, val trend: Int = 0) {
    val arrow get() = when (trend) { 1 -> "↓"; 2 -> "↘"; 3 -> "→"; 4 -> "↗"; 5 -> "↑"; else -> "" }
    fun ageMinutes(now: Long) = ((now - timeMs) / 60_000).coerceAtLeast(0).toInt()
}

data class Snapshot(val current: Reading, val history: List<Reading>, val sensorStartMs: Long? = null)

enum class Level(val color: Int, private val es: String, private val en: String) {
    STALE(0xFF788296.toInt(), "Sin datos recientes", "No recent data"),
    URGENT_LOW(0xFFEB4048.toInt(), "Muy baja", "Very low"),
    LOW(0xFFFF7043.toInt(), "Baja", "Low"),
    IN_RANGE(0xFF2EC47A.toInt(), "En rango", "In range"),
    HIGH(0xFFF6AD25.toInt(), "Alta", "High");

    val label get() = L.t(es, en)
}

data class Limits(val urgentLow: Int = 55, val low: Int = 70, val high: Int = 180, val staleMinutes: Int = 15) {
    fun level(r: Reading, now: Long) = when {
        r.ageMinutes(now) >= staleMinutes -> Level.STALE
        r.mgdl <= urgentLow -> Level.URGENT_LOW
        r.mgdl < low -> Level.LOW
        r.mgdl > high -> Level.HIGH
        else -> Level.IN_RANGE
    }
}

fun formatValue(mgdl: Int, mmol: Boolean): String =
    if (mmol) String.format(Locale.US, "%.1f", mgdl / 18.0182) else mgdl.toString()

/** Decide cuándo avisar: al entrar en una zona mala y luego cada cierto tiempo. */
class AlertPolicy {
    private var last = Level.IN_RANGE
    private var lastAlert = 0L
    @Volatile var snoozedUntil = 0L

    fun shouldAlert(level: Level, repeatMinutes: Int, now: Long): Boolean {
        val worse = level == Level.URGENT_LOW && last != Level.URGENT_LOW
        val changed = level != last
        last = level
        if (level == Level.IN_RANGE || (now < snoozedUntil && !worse)) return false
        val due = changed || now - lastAlert >= repeatMinutes * 60_000L
        if (due) lastAlert = now
        return due
    }
}

/** Avisa al reloj cuando el valor cambia más de [delta] mg/dL desde el último enviado. */
class ChangeNotifier {
    private var sent: Int? = null

    /** Devuelve el cambio (0 la primera vez) o null si no toca avisar. */
    fun change(mgdl: Int, delta: Int): Int? {
        val previous = sent
        if (previous != null && kotlin.math.abs(mgdl - previous) <= delta) return null
        sent = mgdl
        return if (previous == null) 0 else mgdl - previous
    }
}

class LluError(message: String, val retryMs: Long = 60_000) : Exception(message)

interface GlucoseSource {
    fun fetch(): Snapshot
}

/** Cliente de la API (no oficial) de LibreLinkUp. Solo desde un hilo de fondo. */
class LibreLinkUp(private val email: String, private val password: String, private val version: String = "4.17.0") :
    GlucoseSource {
    private var host = "https://api.libreview.io"
    private var token: String? = null
    private var accountId = ""
    private var expires = 0L
    private var nextLogbook = 0L
    private var logbook = listOf<Reading>()

    private fun send(path: String, body: JSONObject? = null): JSONObject {
        val c = URL(host + path).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 20_000
            c.readTimeout = 20_000
            c.instanceFollowRedirects = false
            c.setRequestProperty("product", "llu.android")
            c.setRequestProperty("version", version)
            c.setRequestProperty("Accept", "application/json")
            c.setRequestProperty("User-Agent", "okhttp/4.9.0")
            token?.let {
                c.setRequestProperty("Authorization", "Bearer $it")
                c.setRequestProperty("Account-Id", accountId)
            }
            if (body != null) {
                c.requestMethod = "POST"
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json")
                c.outputStream.use { it.write(body.toString().toByteArray()) }
            }
            val code = c.responseCode
            if (code == 401) { token = null; throw LluError(L.t("La sesión caducó; reintentando.", "Session expired; retrying.")) }
            if (code == 429 || code == 430) throw LluError(L.t("Abbott limitó las peticiones. Esperando.", "Abbott is rate limiting requests. Waiting."), 600_000)
            if (code !in 200..299) throw LluError(L.t("El servidor respondió $code.", "The server answered $code."), 300_000)
            return JSONObject(c.inputStream.bufferedReader().use { it.readText() })
        } finally {
            c.disconnect()
        }
    }

    private fun login() {
        token = null
        repeat(2) {
            val root = send("/llu/auth/login", JSONObject().put("email", email).put("password", password))
            val status = root.optInt("status", -1)
            val data = root.optJSONObject("data")
            if (status == 2) throw LluError(L.t("Correo o contraseña incorrectos.", "Wrong email or password."), 3_600_000)
            if (status == 4) throw LluError(L.t("Abre la app LibreLinkUp y acepta los términos pendientes.", "Open the LibreLinkUp app and accept the pending terms."), 300_000)
            if (data != null && data.optBoolean("redirect")) {
                val region = data.optString("region").lowercase(Locale.US)
                if (!region.matches(Regex("[a-z0-9]{1,4}"))) throw LluError(L.t("Región desconocida.", "Unknown region."))
                host = "https://api-$region.libreview.io"
                return@repeat
            }
            val ticket = data?.optJSONObject("authTicket")
            if (status != 0 || ticket == null) throw LluError(L.t("No se pudo iniciar sesión (estado $status).", "Could not sign in (status $status)."), 900_000)
            val userId = data.getJSONObject("user").getString("id")
            accountId = MessageDigest.getInstance("SHA-256").digest(userId.toByteArray())
                .joinToString("") { "%02x".format(it) }
            token = ticket.getString("token")
            expires = ticket.getLong("expires") * 1000
            return
        }
        throw LluError(L.t("Demasiadas redirecciones de región.", "Too many region redirects."))
    }

    override fun fetch(): Snapshot {
        if (token == null || System.currentTimeMillis() > expires - 300_000) login()
        val list = send("/llu/connections").optJSONArray("data")
        if (list == null || list.length() == 0)
            throw LluError(L.t("Nadie comparte datos con esta cuenta. Invítala desde LibreLink.", "Nobody is sharing data with this account. Invite it from LibreLink."), 300_000)
        val id = list.getJSONObject(0).getString("patientId")
        if (!id.matches(Regex("[A-Za-z0-9-]+"))) throw LluError(L.t("Identificador de paciente inválido.", "Invalid patient identifier."))
        val snapshot = parseGraph(send("/llu/connections/$id/graph").getJSONObject("data"))
        refreshLogbook(id)
        return if (logbook.isEmpty()) snapshot else snapshot.copy(history = (snapshot.history + logbook).sortedBy { it.timeMs })
    }

    /** El registro trae escaneos y alarmas de días anteriores. Es un extra: si falla, se ignora. */
    private fun refreshLogbook(id: String) {
        if (System.currentTimeMillis() < nextLogbook) return
        nextLogbook = System.currentTimeMillis() + 3_600_000
        runCatching {
            val data = send("/llu/connections/$id/logbook").optJSONArray("data") ?: return
            logbook = (0 until data.length()).mapNotNull { parseReading(data.getJSONObject(it)) }
        }
    }

    companion object {
        fun parseGraph(data: JSONObject): Snapshot {
            val measurement = data.getJSONObject("connection").optJSONObject("glucoseMeasurement")
                ?: throw LluError(L.t("Todavía no hay ninguna lectura del sensor.", "There is no sensor reading yet."))
            val current = parseReading(measurement) ?: throw LluError(L.t("La lectura llegó incompleta.", "The reading arrived incomplete."))
            val history = mutableListOf(current)
            data.optJSONArray("graphData")?.let { graph ->
                for (i in 0 until graph.length()) parseReading(graph.getJSONObject(i))?.let(history::add)
            }
            history.sortBy { it.timeMs }
            return Snapshot(current, history, sensorStart(data))
        }

        private fun sensorStart(data: JSONObject): Long? {
            fun from(owner: JSONObject?) = owner?.optJSONObject("sensor")?.optLong("a")?.takeIf { it > 0 }?.times(1000)
            val active = data.optJSONArray("activeSensors")
            return from(data.optJSONObject("connection"))
                ?: (0 until (active?.length() ?: 0)).firstNotNullOfOrNull { from(active!!.optJSONObject(it)) }
        }

        private fun parseReading(o: JSONObject): Reading? {
            if (!o.has("ValueInMgPerDl")) return null
            // FactoryTimestamp viene en UTC, formato estadounidense.
            val format = SimpleDateFormat("M/d/yyyy h:mm:ss a", Locale.US)
            format.timeZone = TimeZone.getTimeZone("UTC")
            val time = format.parse(o.optString("FactoryTimestamp"), ParsePosition(0)) ?: return null
            return Reading(o.getDouble("ValueInMgPerDl").roundToInt(), time.time, o.optInt("TrendArrow", 0))
        }
    }
}

/** Datos inventados para probar la app sin cuenta. */
class DemoSource : GlucoseSource {
    private fun value(t: Long): Int {
        val h = t / 3_600_000.0
        return (132 + 52 * sin(h * 2.1) + 18 * sin(h * 0.27) + 12 * sin(h * 0.031)).toInt()
    }

    override fun fetch(): Snapshot {
        val now = System.currentTimeMillis()
        val history = (2880 downTo 1).map { now - it * 900_000L }.map { Reading(value(it), it) }
        val diff = value(now) - value(now - 900_000)
        val trend = if (diff > 20) 5 else if (diff > 8) 4 else if (diff < -20) 1 else if (diff < -8) 2 else 3
        val current = Reading(value(now), now, trend)
        return Snapshot(current, history + current, now - 5 * 86_400_000L)
    }
}
