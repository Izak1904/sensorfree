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
            "SensorFree lee de Health Connect, solo con tu permiso, las mediciones que actives en Configuración: pulso, presión arterial, oxígeno en sangre, temperatura, peso, pasos y sueño.\n\n" +
                "Los datos solo se muestran en tu teléfono. No se envían a ningún servidor, no se guardan fuera de Health Connect y no se comparten con nadie.\n\n" +
                "Puedes quitar el permiso cuando quieras desde Health Connect. SensorFree no es una aplicación médica.",
            "SensorFree reads from Health Connect, only with your permission, the measurements you turn on in Settings: heart rate, blood pressure, blood oxygen, temperature, weight, steps and sleep.\n\n" +
                "The data is only shown on your phone. It is not sent to any server, not stored outside Health Connect and not shared with anyone.\n\n" +
                "You can remove the permission any time from Health Connect. SensorFree is not a medical app."
        ), 15f))
        show(column)
    }
}
