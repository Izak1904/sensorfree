package com.sensorfree

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

class Prefs(context: Context) {
    private val p = context.getSharedPreferences("sensorfree", Context.MODE_PRIVATE)

    /** libre, dexcom o nightscout. En "email" va el correo, el usuario de Dexcom o la dirección de Nightscout. */
    var source get() = p.getString("source", Sources.LIBRE)!!; set(v) = p.edit().putString("source", v).apply()
    var dexcomOutsideUs get() = p.getBoolean("dexcomOus", false); set(v) = p.edit().putBoolean("dexcomOus", v).apply()
    /** Clave del historial: no mezcla fuentes distintas con el mismo nombre de cuenta. */
    val historyKey get() = if (Sources.isLocal(source)) "$source:local" else if (source == Sources.LIBRE) email else "$source:$email"
    var email get() = p.getString("email", "")!!; set(v) = p.edit().putString("email", v).apply()
    /** Pestañas activas: las mediciones extra (ids separados por coma) y la glucosa. */
    var metrics: Set<Vital>
        get() = p.getString("metrics", "")!!.split(",").mapNotNull { Vital.byId(it) }.toSet()
        set(v) = p.edit().putString("metrics", v.joinToString(",") { it.id }).apply()
    /** De dónde se leen pulso, oxígeno y temperatura: Health Connect o Gadgetbridge. */
    var healthSource get() = p.getString("healthSource", HEALTH_CONNECT)!!; set(v) = p.edit().putString("healthSource", v).apply()
    /** El archivo (documento de Android) que exporta Gadgetbridge. */
    var gbFile get() = p.getString("gbFile", "")!!; set(v) = p.edit().putString("gbFile", v).apply()
    /** Enviar los datos al PC de la misma red. */
    var share get() = p.getBoolean("share", false); set(v) = p.edit().putBoolean("share", v).apply()
    var shareCode get() = p.getString("shareCode", "")!!; set(v) = p.edit().putString("shareCode", v).apply()
    var glucoseOn get() = p.getBoolean("glucoseOn", true); set(v) = p.edit().putBoolean("glucoseOn", v).apply()
    var language get() = p.getString("language", "auto")!!; set(v) = p.edit().putString("language", v).apply()
    var acceptedTerms get() = p.getInt("terms", 0); set(v) = p.edit().putInt("terms", v).apply()
    var askedPermissions get() = p.getBoolean("asked", false); set(v) = p.edit().putBoolean("asked", v).apply()
    var checkUpdates get() = p.getBoolean("updates", true); set(v) = p.edit().putBoolean("updates", v).apply()
    var lastUpdateCheck get() = p.getLong("updateCheck", 0); set(v) = p.edit().putLong("updateCheck", v).apply()
    var mmol get() = p.getBoolean("mmol", false); set(v) = p.edit().putBoolean("mmol", v).apply()
    var alerts get() = p.getBoolean("alerts", true); set(v) = p.edit().putBoolean("alerts", v).apply()
    var sound get() = p.getBoolean("sound", true); set(v) = p.edit().putBoolean("sound", v).apply()
    var bubble get() = p.getBoolean("bubble", true); set(v) = p.edit().putBoolean("bubble", v).apply()
    var demo get() = p.getBoolean("demo", false); set(v) = p.edit().putBoolean("demo", v).apply()
    var running get() = p.getBoolean("running", false); set(v) = p.edit().putBoolean("running", v).apply()
    var watch get() = p.getBoolean("watch", true); set(v) = p.edit().putBoolean("watch", v).apply()
    var watchDelta get() = p.getInt("watchDelta", 15); set(v) = p.edit().putInt("watchDelta", v).apply()
    var repeatMinutes get() = p.getInt("repeat", 15); set(v) = p.edit().putInt("repeat", v).apply()
    var bubbleX get() = p.getInt("bx", 30); set(v) = p.edit().putInt("bx", v).apply()
    var bubbleY get() = p.getInt("by", 200); set(v) = p.edit().putInt("by", v).apply()

    var limits
        get() = Limits(p.getInt("urgent", 55), p.getInt("low", 70), p.getInt("high", 180), p.getInt("stale", 15))
        set(v) = p.edit().putInt("urgent", v.urgentLow).putInt("low", v.low).putInt("high", v.high)
            .putInt("stale", v.staleMinutes).apply()

    val hasPassword get() = p.contains("secret")

    // La contraseña se cifra con una clave que no sale del Keystore del teléfono.
    var password: String
        get() = try {
            val bytes = Base64.decode(p.getString("secret", "")!!, Base64.NO_WRAP)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, 12))
            String(cipher.doFinal(bytes, 12, bytes.size - 12))
        } catch (e: Exception) { "" }
        set(value) {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key())
            val bytes = cipher.iv + cipher.doFinal(value.toByteArray())
            p.edit().putString("secret", Base64.encodeToString(bytes, Base64.NO_WRAP)).apply()
        }

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey("sensorfree", null) as SecretKey?)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder("sensorfree", KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build()
        )
        return generator.generateKey()
    }

    companion object {
        const val HEALTH_CONNECT = "hc"
        const val GADGETBRIDGE = "gb"
    }
}
