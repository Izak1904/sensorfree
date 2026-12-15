package com.sensorfree

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast

/** Permisos de ventana flotante y segundo plano, pedidos de uno en uno. */
class Permissions(private val activity: Activity, private val prefs: Prefs) {
    private val handler = Handler(Looper.getMainLooper())
    // Los que aún faltan por pedir, uno cada vez que se vuelve a la pantalla.
    private val pending = ArrayDeque<() -> Unit>()

    val needsOverlay get() = prefs.bubble && !Settings.canDrawOverlays(activity)
    val needsBattery get() = !activity.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(activity.packageName)

    fun requestMissing() {
        pending.clear()
        if (needsOverlay) pending.add {
            toast(L.t("Activa SensorFree para ver la ventana flotante", "Enable SensorFree to show the floating bubble"))
            askOverlay()
        }
        if (needsBattery) pending.add { askBattery() }
        pending.removeFirstOrNull()?.invoke()
    }

    fun onResume() {
        pending.removeFirstOrNull()?.let { handler.postDelayed({ it() }, 500) }
    }

    fun askOverlay() {
        activity.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${activity.packageName}")))
    }

    @SuppressLint("BatteryLife")
    fun askBattery() {
        if (!needsBattery) toast(L.t("Ya está permitido", "Already allowed"))
        else activity.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${activity.packageName}")))
    }

    private fun toast(text: String) = Toast.makeText(activity, text, Toast.LENGTH_LONG).show()
}
