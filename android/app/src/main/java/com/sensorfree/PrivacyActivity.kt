package com.sensorfree

import android.app.Activity
import android.os.Bundle
import android.widget.LinearLayout

/** Explica qué datos de Health Connect lee SensorFree y qué hace con ellos. */
class PrivacyActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        L.set(Prefs(this).language)
        val column = column()
        column.addView(pill(L.t("← Volver", "← Back")) { finish() }, LinearLayout.LayoutParams(-2, -2).apply { bottomMargin = dp(12) })
        val card = column.card(L.t("Tus datos de salud", "Your health data"))
        card.addView(text(L.t(
            "SensorFree lee de Health Connect, solo con tu permiso, las mediciones que actives en Configuración: pulso, pulso en reposo, presión arterial, oxígeno en sangre, temperatura, peso, pasos y sueño.\n\n" +
                "Los datos se muestran en tu teléfono. Solo si activas «Compartir con mi PC» se envían tu glucosa y las mediciones de los últimos 30 días que SensorFree tenga permiso para leer, cifrados y dentro de tu red Wi-Fi, al PC que empareje tu código. No se envían a ningún servidor.\n\n" +
                "Puedes quitar el permiso cuando quieras desde Health Connect. SensorFree no es una aplicación médica.",
            "SensorFree reads from Health Connect, only with your permission, the measurements you turn on in Settings: heart rate, resting heart rate, blood pressure, blood oxygen, temperature, weight, steps and sleep.\n\n" +
                "The data is shown on your phone. Only if you turn on \"Share with my PC\" are your glucose and the last 30 days of the measurements SensorFree is allowed to read sent, encrypted and inside your Wi-Fi network, to the PC paired with your code. It is not sent to any server.\n\n" +
                "You can remove the permission any time from Health Connect. SensorFree is not a medical app."
        ), 15f))
        show(column)
    }
}
