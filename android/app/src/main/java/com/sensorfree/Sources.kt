package com.sensorfree

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.time.Instant

/** Elige de dónde se leen los datos: LibreLinkUp, Dexcom Share o Nightscout. */
object Sources {
    const val LIBRE = "libre"
    const val DEXCOM = "dexcom"
    const val NIGHTSCOUT = "nightscout"
    const val XDRIP = "xdrip"
    const val JUGGLUCO = "juggluco"
    const val TIDEPOOL = "tidepool"
    /** Fuentes que se leen del mismo teléfono y no necesitan cuenta. */
    fun isLocal(source: String) = source == XDRIP || source == JUGGLUCO

    /** Null si falta algo para conectar (cuenta o contraseña). */
    fun create(prefs: Prefs): GlucoseSource? {
        if (prefs.demo) return DemoSource()
        if (prefs.source == XDRIP || prefs.source == JUGGLUCO) return LocalSource(prefs.source == JUGGLUCO)
        val account = prefs.email
        if (account.isEmpty()) return null
        val password = prefs.password
        return when (prefs.source) {
            NIGHTSCOUT -> NightscoutSource(account, password)
            TIDEPOOL -> if (password.isEmpty()) null else TidepoolSource(account, password)
            DEXCOM -> if (password.isEmpty()) null else DexcomShare(account, password, prefs.dexcomOutsideUs)
            else -> if (password.isEmpty()) null else LibreLinkUp(account, password)
        }
    }

    /** Flechas de tendencia como las usa la app: 1 ↓ … 5 ↑, 0 si no se sabe. */
    fun trendOf(name: String?): Int = when (name) {
        "DoubleUp", "SingleUp" -> 5
        "FortyFiveUp" -> 4
        "Flat" -> 3
        "FortyFiveDown" -> 2
        "SingleDown", "DoubleDown" -> 1
        else -> 0
    }

    fun sha1(text: String) = MessageDigest.getInstance("SHA-1").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }
}

/** Una petición HTTP sencilla: devuelve el código y el cuerpo. Solo desde un hilo de fondo. */
internal fun httpCall(
    url: String, method: String = "GET", body: String? = null,
    headers: Map<String, String> = emptyMap(), followRedirects: Boolean = false,
): Pair<Int, String> {
    val c = URL(url).openConnection() as HttpURLConnection
    try {
        c.connectTimeout = 20_000
        c.readTimeout = 20_000
        c.instanceFollowRedirects = followRedirects
        c.requestMethod = method
        headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
        if (body != null) {
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json")
            c.outputStream.use { it.write(body.toByteArray()) }
        }
        val code = c.responseCode
        val stream = if (code in 200..299) c.inputStream else c.errorStream
        return code to (stream?.bufferedReader()?.use { it.readText() } ?: "")
    } finally {
        c.disconnect()
    }
}

/** Un servidor Nightscout: abierto, y recibe datos de muchos sensores (Libre, Dexcom, Medtronic…). */
class NightscoutSource(private val address: String, private val secret: String) : GlucoseSource {
    override fun fetch(): Snapshot {
        val base = baseOf(address)
            ?: throw LluError(L.t("La dirección de Nightscout no es válida.", "The Nightscout address is not valid."), 3_600_000)
        var url = "$base/api/v1/entries/sgv.json?count=288"
        val headers = mutableMapOf("Accept" to "application/json", "User-Agent" to "SensorFree")
        if (secret.isNotEmpty()) {
            // Un token de acceso tiene la forma nombre-16hex; lo demás se trata como API secret.
            if (TOKEN.matches(secret)) url += "&token=" + URLEncoder.encode(secret, "UTF-8") else headers["api-secret"] = Sources.sha1(secret)
        }
        val (code, body) = httpCall(url, headers = headers, followRedirects = true)
        if (code == 401 || code == 403)
            throw LluError(L.t("Nightscout rechazó el acceso: revisa el secreto o el token.", "Nightscout refused access: check the secret or token."), 900_000)
        if (code !in 200..299) throw LluError(L.t("El servidor respondió $code.", "The server answered $code."), 300_000)
        return parse(body)
    }

    companion object {
        private val TOKEN = Regex("^[A-Za-z0-9_]+-[0-9a-f]{16}$")

        fun baseOf(address: String): String? {
            var text = address.trim().trimEnd('/')
            if (text.isEmpty()) return null
            if (!text.contains("://")) text = "https://$text"
            val uri = runCatching { URI(text) }.getOrNull() ?: return null
            return if ((uri.scheme == "http" || uri.scheme == "https") && !uri.host.isNullOrEmpty()) text else null
        }

        fun parse(json: String): Snapshot {
            val array = try { JSONArray(json) } catch (e: JSONException) {
                throw LluError(L.t("Nightscout no devolvió datos válidos.", "Nightscout did not return valid data."))
            }
            val list = mutableListOf<Reading>()
            for (i in 0 until array.length()) {
                val e = array.optJSONObject(i) ?: continue
                val mgdl = e.optDouble("sgv", 0.0)
                if (mgdl <= 0.0) continue
                val time = when {
                    e.has("date") && e.optLong("date", 0) > 0 -> e.getLong("date")
                    e.has("dateString") -> runCatching { Instant.parse(e.getString("dateString")).toEpochMilli() }.getOrNull()
                    else -> null
                } ?: continue
                list.add(Reading(Math.round(mgdl).toInt(), time, Sources.trendOf(e.optString("direction", ""))))
            }
            if (list.isEmpty()) throw LluError(L.t("Nightscout todavía no tiene lecturas.", "Nightscout has no readings yet."))
            list.sortBy { it.timeMs }
            return Snapshot(list.last(), list)
        }
    }
}

/** Dexcom Share (interfaz no oficial que usan los seguidores de Dexcom). */
class DexcomShare(private val user: String, private val password: String, private val outsideUs: Boolean) : GlucoseSource {
    private var session: String? = null
    private val host get() = if (outsideUs) "https://shareous1.dexcom.com" else "https://share2.dexcom.com"

    private fun post(path: String, body: JSONObject?): Pair<Int, String> = httpCall(
        "$host/ShareWebServices/Services/$path", "POST", body?.toString() ?: "",
        mapOf("User-Agent" to "Dexcom Share/3.0.2.11 CFNetwork/672.0.2 Darwin/14.0.0", "Accept" to "application/json"),
    )

    private fun text(json: String): String? = runCatching { JSONArray("[$json]").getString(0) }.getOrNull()

    private fun failure(code: Int, body: String): LluError = when {
        listOf("InvalidPassword", "AccountPasswordInvalid", "AccountNotFound").any { body.contains(it) } ->
            LluError(L.t("Usuario o contraseña de Dexcom incorrectos.", "Wrong Dexcom username or password."), 3_600_000)
        body.contains("MaxAttempts") ->
            LluError(L.t("Dexcom bloqueó el acceso por demasiados intentos. Esperando.", "Dexcom blocked access after too many attempts. Waiting."), 3_600_000)
        else -> LluError(L.t("Dexcom respondió $code.", "Dexcom answered $code."), 300_000)
    }

    private fun login() {
        session = null
        fun credentials(key: String, value: String) = JSONObject().put(key, value).put("applicationId", APP_ID).put("password", password)
        var (code, body) = post("General/AuthenticatePublisherAccount", credentials("accountName", user))
        val account = if (code == 200) text(body) else null
        if (account.isNullOrEmpty() || account.startsWith("0000")) throw failure(code, body)
        val second = post("General/LoginPublisherAccountById", credentials("accountId", account))
        code = second.first
        body = second.second
        val id = if (code == 200) text(body) else null
        if (id.isNullOrEmpty() || id.startsWith("0000")) throw failure(code, body)
        session = id
    }

    override fun fetch(): Snapshot {
        for (attempt in 0..1) {
            if (session == null) login()
            val (code, body) = post("Publisher/ReadPublisherLatestGlucoseValues?sessionId=${URLEncoder.encode(session, "UTF-8")}&minutes=1440&maxCount=288", null)
            if (code == 200) return parse(body)
            // La sesión caduca: se inicia otra una vez antes de rendirse.
            if (attempt == 0 && (body.contains("SessionNotValid") || body.contains("SessionIdNotFound"))) { session = null; continue }
            throw failure(code, body)
        }
        throw LluError(L.t("Dexcom no respondió.", "Dexcom did not answer."))
    }

    companion object {
        // Identificador público de la app de Dexcom Follow que usan todos los clientes de terceros.
        private const val APP_ID = "d89443d2-327c-4a6f-89e5-496bbb0317db"
        private val STAMP = Regex("""Date\((-?\d+)""")

        fun parse(json: String): Snapshot {
            val array = try { JSONArray(json) } catch (e: JSONException) {
                throw LluError(L.t("Dexcom no devolvió datos válidos.", "Dexcom did not return valid data."))
            }
            val list = mutableListOf<Reading>()
            for (i in 0 until array.length()) {
                val e = array.optJSONObject(i) ?: continue
                val mgdl = e.optDouble("Value", 0.0)
                if (mgdl <= 0.0) continue
                // ST es la hora del sistema en UTC; WT es la hora local sin zona.
                val raw = if (e.has("ST")) e.optString("ST") else e.optString("WT")
                val time = STAMP.find(raw)?.groupValues?.get(1)?.toLongOrNull() ?: continue
                val trend = when (val t = e.opt("Trend")) {
                    is Number -> when (t.toInt()) { 1, 2 -> 5; 3 -> 4; 4 -> 3; 5 -> 2; 6, 7 -> 1; else -> 0 }
                    is String -> Sources.trendOf(t)
                    else -> 0
                }
                list.add(Reading(Math.round(mgdl).toInt(), time, trend))
            }
            if (list.isEmpty()) throw LluError(L.t("Dexcom todavía no tiene lecturas recientes.", "Dexcom has no recent readings yet."))
            list.sortBy { it.timeMs }
            return Snapshot(list.last(), list)
        }
    }
}

/**
 * xDrip+ y Juggluco publican las lecturas en el propio teléfono (servidor web local, puerto 17580).
 * No hay cuenta ni internet: la app solo pregunta a 127.0.0.1.
 */
class LocalSource(private val juggluco: Boolean) : GlucoseSource {
    override fun fetch(): Snapshot {
        val paths = if (juggluco) listOf("/api/v1/entries/sgv.json?count=288", "/sgv.json?count=288")
        else listOf("/sgv.json?count=288", "/api/v1/entries/sgv.json?count=288")
        var last: Exception? = null
        for (path in paths) {
            try {
                val (code, body) = httpCall("http://127.0.0.1:17580$path", headers = mapOf("Accept" to "application/json"))
                if (code in 200..299) return NightscoutSource.parse(body)
            } catch (e: LluError) {
                last = e
            } catch (e: java.io.IOException) {
                last = e
            }
        }
        val app = if (juggluco) "Juggluco" else "xDrip+"
        throw (last as? LluError) ?: LluError(
            L.t("No encuentro $app en este teléfono. Ábrelo y activa su servidor web (puerto 17580).",
                "Cannot reach $app on this phone. Open it and turn on its web server (port 17580)."), 120_000
        )
    }
}

/** Tidepool: reúne datos de bombas y sensores de varias marcas. Los datos llegan con retraso. */
class TidepoolSource(private val email: String, private val password: String) : GlucoseSource {
    private var token: String? = null
    private var userId: String? = null

    private fun login() {
        val basic = android.util.Base64.encodeToString("$email:$password".toByteArray(), android.util.Base64.NO_WRAP)
        val c = URL("https://api.tidepool.org/auth/login").openConnection() as HttpURLConnection
        try {
            c.requestMethod = "POST"
            c.connectTimeout = 20_000
            c.readTimeout = 20_000
            c.setRequestProperty("Authorization", "Basic $basic")
            c.doOutput = true
            c.outputStream.use { }
            val code = c.responseCode
            if (code == 401 || code == 403)
                throw LluError(L.t("Correo o contraseña de Tidepool incorrectos.", "Wrong Tidepool email or password."), 3_600_000)
            if (code !in 200..299) throw LluError(L.t("Tidepool respondió $code.", "Tidepool answered $code."), 300_000)
            token = c.getHeaderField("x-tidepool-session-token")
            val body = c.inputStream.bufferedReader().use { it.readText() }
            userId = runCatching { JSONObject(body).getString("userid") }.getOrNull()
            if (token.isNullOrEmpty() || userId.isNullOrEmpty())
                throw LluError(L.t("Tidepool no devolvió una sesión válida.", "Tidepool did not return a valid session."), 900_000)
        } finally {
            c.disconnect()
        }
    }

    override fun fetch(): Snapshot {
        for (attempt in 0..1) {
            if (token == null) login()
            val now = Instant.now()
            val url = "https://api.tidepool.org/data/$userId?type=cbg&startDate=${now.minusSeconds(86_400)}&endDate=$now"
            val (code, body) = httpCall(url, headers = mapOf("x-tidepool-session-token" to token!!, "Accept" to "application/json"))
            if (code == 401 && attempt == 0) { token = null; continue }
            if (code !in 200..299) throw LluError(L.t("Tidepool respondió $code.", "Tidepool answered $code."), 300_000)
            return parse(body)
        }
        throw LluError(L.t("Tidepool no respondió.", "Tidepool did not answer."))
    }

    companion object {
        fun parse(json: String): Snapshot {
            val array = try { JSONArray(json) } catch (e: JSONException) {
                throw LluError(L.t("Tidepool no devolvió datos válidos.", "Tidepool did not return valid data."))
            }
            val list = mutableListOf<Reading>()
            for (i in 0 until array.length()) {
                val e = array.optJSONObject(i) ?: continue
                val value = e.optDouble("value", 0.0)
                if (value <= 0.0) continue
                // Tidepool guarda siempre mmol/L.
                val mgdl = if (e.optString("units", "mmol/L") == "mg/dL") value else value * 18.01559
                val time = runCatching { Instant.parse(e.getString("time")).toEpochMilli() }.getOrNull() ?: continue
                list.add(Reading(Math.round(mgdl).toInt(), time, 0))
            }
            if (list.isEmpty()) throw LluError(L.t("Tidepool no tiene lecturas del último día.", "Tidepool has no readings from the last day."))
            list.sortBy { it.timeMs }
            // Sin flecha propia: se calcula con la variación de los últimos 15 min.
            val last = list.last()
            val before = list.lastOrNull { last.timeMs - it.timeMs >= 10 * 60_000 }
            val trend = if (before == null) 0 else when (val d = (last.mgdl - before.mgdl) * 15.0 / ((last.timeMs - before.timeMs) / 60_000.0)) {
                in Double.NEGATIVE_INFINITY..-45.0 -> 1
                in -45.0..-15.0 -> 2
                in -15.0..15.0 -> 3
                in 15.0..45.0 -> 4
                else -> 5
            }
            val fixed = list.dropLast(1) + Reading(last.mgdl, last.timeMs, trend)
            return Snapshot(fixed.last(), fixed)
        }
    }
}
