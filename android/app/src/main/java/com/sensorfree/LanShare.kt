package com.sensorfree

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Protocolo para enviar los datos al PC de la misma red. Todo va cifrado con AES-GCM y una clave
 * derivada del código de emparejamiento: quien no lo tenga no puede pedir ni leer nada.
 */
object Lan {
    const val PORT = 47615
    const val HELLO = "SENSORFREE?1"
    const val HERE = "SENSORFREE!1"
    /** Sin I, L, O, U, 0 ni 1, para no confundirlos al copiar. */
    const val ALPHABET = "ABCDEFGHJKMNPQRSTVWXYZ23456789"
    private val random = java.security.SecureRandom()

    fun newCode() = (1..12).map { ALPHABET[random.nextInt(ALPHABET.length)] }.joinToString("")

    fun pretty(code: String) = code.chunked(4).joinToString("-")

    fun key(code: String): SecretKey {
        val clean = code.uppercase().filter { it in ALPHABET }
        val spec = PBEKeySpec(clean.toCharArray(), "SensorFree-LAN-v1".toByteArray(), 120_000, 256)
        return SecretKeySpec(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded, "AES")
    }

    /** 12 bytes de vector + texto cifrado + etiqueta. */
    fun seal(key: SecretKey, plain: ByteArray, aad: ByteArray): ByteArray {
        val iv = ByteArray(12).also { random.nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv))
        cipher.updateAAD(aad)
        return iv + cipher.doFinal(plain)
    }

    /** Falla (excepción) si la clave no es la misma o los datos se alteraron. */
    fun open(key: SecretKey, sealed: ByteArray, aad: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, sealed, 0, 12))
        cipher.updateAAD(aad)
        return cipher.doFinal(sealed, 12, sealed.size - 12)
    }

    /** Pregunta en pantalla si se acepta el PC que pide emparejarse. */
    fun interface PairPrompt { fun ask(pc: String, number: String, answer: (Boolean) -> Unit) }

    /** Solo hay alguien a quien preguntar mientras «Compartir con mi PC» está abierta. */
    @Volatile var prompt: PairPrompt? = null

    val PAIR = "SF pair".toByteArray()
    val PAIR_HELLO = "SFP1".toByteArray()

    fun sha256(vararg parts: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").run { parts.forEach { update(it) }; digest() }

    /** De lo acordado entre los dos: la clave para mandar el código y el número que se compara en ambas pantallas. */
    fun pairKeys(secret: ByteArray, pcPublic: ByteArray, phonePublic: ByteArray, nonce: ByteArray): Pair<SecretKey, String> {
        val transcript = sha256(pcPublic, phonePublic, nonce)
        fun derive(label: String) = Mac.getInstance("HmacSHA256").run {
            init(SecretKeySpec(secret, "HmacSHA256"))
            doFinal(label.toByteArray() + transcript)
        }
        val number = java.nio.ByteBuffer.wrap(derive("SF pair sas")).int.toUInt() % 1_000_000u
        return SecretKeySpec(derive("SF pair key"), "AES") to number.toString().padStart(6, '0')
    }

    val REQUEST = "SF1 req".toByteArray()
    fun responseAad(request: ByteArray) = "SF1 res".toByteArray() + request.copyOf(12)

    /** Solo redes locales: nunca se contesta a una dirección de internet. */
    fun isLocal(a: InetAddress) = a.isSiteLocalAddress || a.isLinkLocalAddress || a.isLoopbackAddress ||
        (a.address.size == 16 && (a.address[0].toInt() and 0xfe) == 0xfc)

    /** La dirección del teléfono en la red Wi-Fi, para escribirla en el PC si no lo encuentra solo. */
    fun addresses(): List<String> = runCatching {
        java.net.NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback && (it.name.startsWith("wlan") || it.name.startsWith("eth")) }
            .flatMap { it.inetAddresses.toList() }
            .filter { it is java.net.Inet4Address && it.isSiteLocalAddress }
            .map { it.hostAddress!! }
    }.getOrDefault(emptyList())
}

/** Lo que se envía: la glucosa guardada y todas las mediciones que se puedan leer, de los últimos 30 días. */
class LanPayload(private val context: Context, private val prefs: Prefs) {
    /** Lo último que se pudo leer de cada medición: si el teléfono no deja leer en segundo plano, se envía esto. */
    private val cache = HashMap<Vital, List<Sample>>()
    private var health = JSONArray()
    private var healthAt = 0L
    private var healthKey = ""

    fun json(): String {
        val now = System.currentTimeMillis()
        val root = JSONObject().put("v", 1).put("time", now).put("demo", prefs.demo)
        val glucose = JSONArray()
        if (prefs.glucoseOn) {
            val stored = State.history(context, prefs).between(now - MONTH, now)
            val live = State.snapshot?.let { it.history + it.current }.orEmpty()
            val all = (stored + live).distinctBy { it.timeMs / 60_000 }.filter { it.timeMs >= now - MONTH }.sortedBy { it.timeMs }
            // El último día completo; lo anterior, una lectura cada 5 minutos.
            val (old, recent) = all.partition { it.timeMs < now - DAY }
            (old.distinctBy { it.timeMs / 300_000 } + recent)
                .forEach { glucose.put(JSONArray().put(it.timeMs).put(it.mgdl).put(it.trend)) }
        }
        root.put("glucose", glucose)
        return root.put("health", health(now)).toString()
    }

    /** Leer 30 días cuesta batería: se rehace como mucho cada 5 minutos, o si cambia la configuración. */
    private fun health(now: Long): JSONArray {
        val key = "${prefs.demo} ${prefs.healthSource} ${prefs.gbFile} ${prefs.metrics}"
        if (key == healthKey && now - healthAt < 300_000) return health
        if (key != healthKey) cache.clear()
        val out = JSONArray()
        for (v in Vital.values()) {
            // Sin permiso o sin datos, la lectura falla o sale vacía y esa medición no se envía.
            val read = runCatching { Metrics.readWithBackup(context, prefs, v, now - MONTH, now) }.getOrNull()
            if (!read.isNullOrEmpty()) cache[v] = read
            val all = cache[v].orEmpty()
            if (all.isEmpty()) continue
            val (old, recent) = all.partition { it.timeMs < now - DAY }
            val samples = JSONArray()
            (Metrics.downsample(old, 500) + Metrics.downsample(recent, 300))
                .forEach { samples.put(JSONArray().put(minOf(it.timeMs, now)).put(it.a).put(it.b)) }
            out.put(JSONObject().put("id", v.id).put("samples", samples))
        }
        health = out
        healthAt = now
        healthKey = key
        return out
    }

    private companion object {
        const val DAY = 86_400_000L
        const val MONTH = 30 * DAY
    }
}

/** Contesta a las búsquedas (UDP) y a las peticiones (TCP) del PC emparejado. */
class LanServer(private val payload: () -> String, private val code: String) {
    @Volatile private var running = true
    private var server: ServerSocket? = null
    private var discovery: DatagramSocket? = null
    private val pairing = AtomicBoolean(false)

    fun start() {
        Thread({
            val key = Lan.key(code)
            while (running) {
                try {
                    val socket = ServerSocket().apply { reuseAddress = true; bind(InetSocketAddress(Lan.PORT)) }
                    server = socket
                    while (running) {
                        val client = socket.accept()
                        var handedOver = false
                        runCatching {
                            if (!Lan.isLocal(client.inetAddress)) return@runCatching
                            client.soTimeout = 5_000
                            val request = read(client, 29..256)
                            if (request.size >= 36 && request.copyOf(4).contentEquals(Lan.PAIR_HELLO)) {
                                handedOver = pair(client, request)
                                return@runCatching
                            }
                            if (String(Lan.open(key, request, Lan.REQUEST)) != "get") return@runCatching
                            write(client, Lan.seal(key, payload().toByteArray(), Lan.responseAad(request)))
                        }
                        if (!handedOver) runCatching { client.close() }
                    }
                } catch (e: Exception) {
                    server?.runCatching { close() }
                    if (running) Thread.sleep(5_000)
                }
            }
        }, "sensorfree-lan").start()
        Thread({
            while (running) {
                try {
                    val socket = DatagramSocket(null).apply { reuseAddress = true; bind(InetSocketAddress(Lan.PORT)) }
                    discovery = socket
                    val buffer = ByteArray(64)
                    while (running) {
                        val packet = DatagramPacket(buffer, buffer.size)
                        socket.receive(packet)
                        if (!Lan.isLocal(packet.address) || String(packet.data, 0, packet.length) != Lan.HELLO) continue
                        val reply = Lan.HERE.toByteArray()
                        socket.send(DatagramPacket(reply, reply.size, packet.address, packet.port))
                    }
                } catch (e: Exception) {
                    discovery?.runCatching { close() }
                    if (running) Thread.sleep(5_000)
                }
            }
        }, "sensorfree-find").start()
    }

    private fun read(client: Socket, sizes: IntRange): ByteArray {
        val input = DataInputStream(client.getInputStream())
        val size = input.readInt()
        require(size in sizes)
        return ByteArray(size).also { input.readFully(it) }
    }

    private fun write(client: Socket, body: ByteArray) {
        DataOutputStream(client.getOutputStream()).apply { writeInt(body.size); write(body); flush() }
    }

    /**
     * Emparejar sin escribir el código. El PC se compromete primero a su clave (así nadie en medio puede
     * fabricar una que dé el mismo número), se comparan los números y solo si la persona acepta aquí
     * se le manda el código, cifrado. Uno a la vez y en su propio hilo, porque espera a la persona.
     */
    private fun pair(client: Socket, hello: ByteArray): Boolean {
        val prompt = Lan.prompt ?: return false
        if (!pairing.compareAndSet(false, true)) return false
        Thread {
            runCatching {
                client.use {
                    val commit = hello.copyOfRange(4, 36)
                    val name = hello.copyOfRange(36, hello.size)
                    val mine = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
                    val phonePublic = mine.public.encoded
                    write(client, phonePublic)
                    client.soTimeout = 10_000
                    val reveal = read(client, 107..107)
                    val pcPublic = reveal.copyOf(91)
                    val nonce = reveal.copyOfRange(91, 107)
                    require(MessageDigest.isEqual(Lan.sha256(pcPublic, nonce, name), commit))
                    val agreement = KeyAgreement.getInstance("ECDH")
                    agreement.init(mine.private)
                    agreement.doPhase(KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(pcPublic)), true)
                    val (key, number) = Lan.pairKeys(Lan.sha256(agreement.generateSecret()), pcPublic, phonePublic, nonce)
                    val answered = CountDownLatch(1)
                    var accepted = false
                    val pc = String(name).filter { !it.isISOControl() }.take(32)
                    prompt.ask(pc, number) { accepted = it; answered.countDown() }
                    if (answered.await(60, TimeUnit.SECONDS) && accepted && running)
                        write(client, Lan.seal(key, code.toByteArray(), Lan.PAIR))
                }
            }
            pairing.set(false)
        }.start()
        return true
    }

    fun stop() {
        running = false
        server?.runCatching { close() }
        discovery?.runCatching { close() }
    }
}
