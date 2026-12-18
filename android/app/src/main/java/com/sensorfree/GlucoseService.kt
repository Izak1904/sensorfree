package com.sensorfree

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.Icon
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.net.ConnectivityManager
import android.net.Network
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.TextView
import java.util.concurrent.Executors
import kotlin.math.abs

/** Último estado, compartido entre el servicio y la pantalla. */
object State {
    @Volatile var snapshot: Snapshot? = null
    @Volatile var error: String? = null
    val alerts = AlertPolicy()
    val watch = ChangeNotifier()
    private var store: HistoryStore? = null
    private var storeKey: String? = null

    /** El historial de la cuenta actual; en modo demostración solo vive en memoria. */
    @Synchronized
    fun history(context: Context, prefs: Prefs): HistoryStore {
        val key = if (prefs.demo || (prefs.email.isEmpty() && !Sources.isLocal(prefs.source))) "" else
            java.security.MessageDigest.getInstance("SHA-256").digest(prefs.historyKey.lowercase().toByteArray())
                .take(6).joinToString("") { "%02x".format(it) }
        store?.let { if (storeKey == key) return it }
        val file = if (key.isEmpty()) null else java.io.File(context.filesDir, "history-$key.csv")
        return HistoryStore(file).also { store = it; storeKey = key }
    }
}

/** Consulta cada minuto y mantiene la notificación, la burbuja y las alertas. */
class GlucoseService : Service() {
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private lateinit var prefs: Prefs
    private var source: GlucoseSource? = null
    private var nextFetch = 0L
    /** La última consulta falló por falta de conexión (no porque Abbott pidiera esperar). */
    private var offline = false
    private var bubble: TextView? = null
    @Volatile private var generation = 0

    /** En cuanto vuelve la señal se consulta de nuevo, sin esperar al siguiente minuto. */
    private val network = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            if (!prefs.running) return
            // Va por la misma cola que las consultas: si hay una fallando, se evalúa después.
            worker.execute {
                if (!offline) return@execute
                nextFetch = 0
                main.post { if (bound) poll() }
            }
        }
    }
    private var bound = false
    private var lan: LanServer? = null
    private var lanCode = ""

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
        L.set(prefs.language)
        createChannels()
        getSystemService(ConnectivityManager::class.java).registerDefaultNetworkCallback(network, main)
        bound = true
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val notification = statusNotification()
        if (Build.VERSION.SDK_INT >= 34)
            startForeground(ID_STATUS, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(ID_STATUS, notification)

        when (intent?.action) {
            ACTION_STOP -> {
                prefs.running = false
                alarms().cancel(alarmIntent())
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_RELOAD -> { L.set(prefs.language); createChannels(); source = null; generation++; nextFetch = 0; State.snapshot = null; State.error = null }
            ACTION_SHARE -> L.set(prefs.language)
            ACTION_SNOOZE -> State.alerts.snoozedUntil = System.currentTimeMillis() + 30 * 60_000
        }
        if (prefs.acceptedTerms < L.TERMS_VERSION) {
            stopSelf()
            return START_NOT_STICKY
        }
        share()
        schedule()
        poll()
        checkUpdate()
        return START_STICKY
    }

    /** Arranca o detiene el envío al PC según la configuración. */
    private fun share() {
        val code = if (prefs.share) prefs.shareCode else ""
        if (code == lanCode) return
        lan?.stop()
        lan = null
        lanCode = code
        if (code.isEmpty()) return
        val payload = LanPayload(applicationContext, prefs)
        lan = LanServer(payload::json, code).also { it.start() }
    }

    /** Una vez al día avisa si hay versión nueva; descargarla siempre lo decide la persona. */
    private fun checkUpdate() {
        val now = System.currentTimeMillis()
        if (!prefs.checkUpdates || now - prefs.lastUpdateCheck < HistoryStore.DAY_MS) return
        prefs.lastUpdateCheck = now
        Thread {
            val update = runCatching { Updater.check(this) }.getOrNull() ?: return@Thread
            val open = PendingIntent.getActivity(
                this, 3, Intent(this, MainActivity::class.java).putExtra(EXTRA_UPDATE, true),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            getSystemService(NotificationManager::class.java).notify(
                ID_UPDATE, Notification.Builder(this, "status")
                    .setSmallIcon(R.drawable.ic_launcher)
                    .setContentTitle(L.t("Actualización disponible", "Update available"))
                    .setContentText(L.t("Toca para descargar la versión ${update.version}", "Tap to download version ${update.version}"))
                    .setContentIntent(open)
                    .setAutoCancel(true)
                    .build()
            )
        }.start()
    }

    private fun poll() {
        val lock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "sensorfree:poll")
        lock.acquire(60_000)
        worker.execute {
            try {
                fetchIfDue()
            } finally {
                main.post { update() }
                if (lock.isHeld) lock.release()
            }
        }
    }

    private fun fetchIfDue() {
        // Puede que el servicio esté en marcha solo para enviar los datos de salud al PC.
        if (!prefs.glucoseOn) return
        val started = generation
        val src = source ?: newSource().also { source = it }
        if (src == null) { State.error = L.t("Escribe tu cuenta en Configuración.", "Enter your account in Settings."); return }
        // Margen de 5 s: la alarma puede adelantarse un poco.
        if (System.currentTimeMillis() < nextFetch - 5_000) return
        var wait = 60_000L
        try {
            val snapshot = src.fetch()
            if (started == generation) {
                State.snapshot = snapshot
                State.error = null
                offline = false
                runCatching { State.history(this, prefs).add(snapshot.history) }
            }
        } catch (e: LluError) {
            offline = false
            wait = e.retryMs
            if (started == generation) State.error = e.message
        } catch (e: Exception) {
            offline = e is java.io.IOException
            if (started == generation) State.error = L.t("Sin conexión o respuesta inesperada.", "Offline or unexpected response.")
        }
        if (started == generation) nextFetch = System.currentTimeMillis() + wait
    }

    private fun newSource(): GlucoseSource? {
        return Sources.create(prefs)
    }

    private fun alarms() = getSystemService(AlarmManager::class.java)

    private fun alarmIntent() = PendingIntent.getForegroundService(
        this, 1, Intent(this, GlucoseService::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    private fun schedule() {
        val at = SystemClock.elapsedRealtime() + 60_000
        val manager = alarms()
        if (Build.VERSION.SDK_INT < 31 || manager.canScheduleExactAlarms())
            manager.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, alarmIntent())
        else manager.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, alarmIntent())
    }

    private fun update() {
        if (!prefs.running) return
        val manager = getSystemService(NotificationManager::class.java)
        manager.notify(ID_STATUS, statusNotification())
        updateBubble()
        val reading = State.snapshot?.current ?: return
        val now = System.currentTimeMillis()
        val level = prefs.limits.level(reading, now)
        // Las notificaciones fijas no llegan al reloj; esta sí. Nunca se envía un dato viejo.
        if (prefs.watch && level != Level.STALE) State.watch.change(reading.mgdl, prefs.watchDelta)?.let {
            // Se borra antes para que el reloj la reciba como nueva y vuelva a vibrar.
            manager.cancel(ID_WATCH)
            manager.notify(ID_WATCH, watchNotification(level, reading, it))
        }
        if (level == Level.IN_RANGE) manager.cancel(ID_ALERT)
        if (State.alerts.shouldAlert(level, prefs.repeatMinutes, now) && prefs.alerts)
            manager.notify(ID_ALERT, alertNotification(level, reading, now))
    }

    private fun createChannels() {
        val manager = getSystemService(NotificationManager::class.java)
        // Importancia normal y sin sonido: así se ve en la pantalla de bloqueo.
        manager.createNotificationChannel(
            NotificationChannel("status", L.t("Nivel actual", "Current level"), NotificationManager.IMPORTANCE_DEFAULT).apply {
                setSound(null, null)
                enableVibration(false)
                setShowBadge(false)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            })
        // Importancia alta (sin sonido ni vibración) para que su icono sea el primero de la barra de estado. Canal nuevo: Android no deja subir la importancia de uno ya creado.
        manager.createNotificationChannel(
            NotificationChannel("level_top", L.t("Nivel actual (siempre visible)", "Current level (always visible)"), NotificationManager.IMPORTANCE_HIGH).apply {
                setSound(null, null)
                enableVibration(false)
                setShowBadge(false)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            })
        manager.createNotificationChannel(
            NotificationChannel("watch", L.t("Cambios (reloj)", "Changes (watch)"), NotificationManager.IMPORTANCE_DEFAULT).apply {
                setSound(null, null)
                enableVibration(true)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            })
        manager.createNotificationChannel(
            NotificationChannel("alert_sound", L.t("Alertas con sonido", "Alerts with sound"), NotificationManager.IMPORTANCE_HIGH).apply {
                setSound(
                    RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM),
                    AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build()
                )
                enableVibration(true)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            })
        manager.createNotificationChannel(
            NotificationChannel("alert_quiet", L.t("Alertas sin sonido", "Silent alerts"), NotificationManager.IMPORTANCE_HIGH).apply {
                setSound(null, null)
                enableVibration(true)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            })
    }

    private fun watchNotification(level: Level, reading: Reading, change: Int): Notification {
        val unit = if (prefs.mmol) "mmol/L" else "mg/dL"
        val sign = if (change > 0) "+" else "-"
        val difference = if (change == 0) "" else " · $sign${formatValue(abs(change), prefs.mmol)}"
        return Notification.Builder(this, "watch")
            .setSmallIcon(numberIcon(formatValue(reading.mgdl, prefs.mmol)))
            .setContentTitle("${formatValue(reading.mgdl, prefs.mmol)} $unit ${reading.arrow}")
            .setContentText(level.label + difference + if (prefs.demo) " · DEMO" else "")
            .setColor(level.color)
            .setContentIntent(openApp())
            .setAutoCancel(true)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .build()
    }

    private fun openApp() = PendingIntent.getActivity(
        this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
    )

    private fun action(code: Int, name: String, title: String) = Notification.Action.Builder(
        null, title,
        PendingIntent.getForegroundService(
            this, code, Intent(this, GlucoseService::class.java).setAction(name), PendingIntent.FLAG_IMMUTABLE
        )
    ).build()

    /** El número dibujado como icono de la barra de estado (Android solo usa la silueta). */
    private fun numberIcon(text: String): Icon {
        val size = 96
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
            textAlign = Paint.Align.CENTER
            textSize = 78f
        }
        val width = paint.measureText(text)
        if (width > size) paint.textScaleX = size / width
        val metrics = paint.fontMetrics
        Canvas(bitmap).drawText(text, size / 2f, size / 2f - (metrics.ascent + metrics.descent) / 2, paint)
        return Icon.createWithBitmap(bitmap)
    }

    private fun statusNotification(): Notification {
        val reading = State.snapshot?.current
        val now = System.currentTimeMillis()
        val level = reading?.let { prefs.limits.level(it, now) } ?: Level.STALE
        val value = reading?.let { formatValue(it.mgdl, prefs.mmol) }
        val unit = if (prefs.mmol) "mmol/L" else "mg/dL"
        val title: String
        val text: String
        if (reading == null) {
            title = "SensorFree"
            text = State.error ?: L.t("Conectando…", "Connecting…")
        } else {
            title = "$value $unit ${if (level == Level.STALE) "" else reading.arrow}"
            val age = reading.ageMinutes(now)
            text = level.label + " · " + (if (age == 0) L.t("ahora mismo", "just now") else L.t("hace $age min", "$age min ago")) +
                (if (State.error != null) L.t(" · sin conexión", " · offline") else "") +
                (if (prefs.demo) " · DEMO" else "")
        }
        return Notification.Builder(this, "level_top")
            .setSmallIcon(numberIcon(if (value == null || level == Level.STALE) "--" else value))
            .setContentTitle(title)
            .setContentText(text)
            .setColor(level.color)
            .setContentIntent(openApp())
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setCategory(Notification.CATEGORY_STATUS)
            .setPriority(Notification.PRIORITY_MAX)
            .apply { if (Build.VERSION.SDK_INT >= 31) setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE) }
            .apply {
                // Android 16 y One UI 8: notificación en vivo. El número va dibujado en el icono (una sola vez); sin texto extra, para que el chip no lo repita ni lo corte.
                if (Build.VERSION.SDK_INT >= 36) {
                    addExtras(android.os.Bundle().apply { putBoolean("android.requestPromotedOngoing", true) })
                }
            }
            .build()
    }

    private fun alertNotification(level: Level, reading: Reading, now: Long): Notification {
        val unit = if (prefs.mmol) "mmol/L" else "mg/dL"
        val title = when (level) {
            Level.URGENT_LOW -> L.t("⚠ Glucosa MUY BAJA", "⚠ VERY LOW glucose")
            Level.LOW -> L.t("Glucosa baja", "Low glucose")
            Level.HIGH -> L.t("Glucosa alta", "High glucose")
            else -> L.t("Sin datos del sensor", "No sensor data")
        }
        val text = if (level == Level.STALE) L.t("La última lectura es de hace ${reading.ageMinutes(now)} min.", "The last reading is ${reading.ageMinutes(now)} min old.")
        else "${formatValue(reading.mgdl, prefs.mmol)} $unit ${reading.arrow}"
        return Notification.Builder(this, if (prefs.sound) "alert_sound" else "alert_quiet")
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle(title)
            .setContentText(text)
            .setColor(level.color)
            .setContentIntent(openApp())
            .setAutoCancel(true)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setCategory(Notification.CATEGORY_ALARM)
            .addAction(action(2, ACTION_SNOOZE, L.t("Silenciar 30 min", "Snooze 30 min")))
            .build()
    }

    private fun updateBubble() {
        if (!prefs.bubble || !Settings.canDrawOverlays(this)) { removeBubble(); return }
        val view = bubble ?: createBubble()
        val reading = State.snapshot?.current
        val level = reading?.let { prefs.limits.level(it, System.currentTimeMillis()) } ?: Level.STALE
        view.text = when {
            reading == null -> "--"
            level == Level.STALE -> "-- ?"
            else -> "${formatValue(reading.mgdl, prefs.mmol)} ${reading.arrow}"
        }
        (view.background as GradientDrawable).setColor(level.color)
    }

    private fun createBubble(): TextView {
        val windows = getSystemService(WindowManager::class.java)
        val d = resources.displayMetrics.density
        val view = TextView(this).apply {
            textSize = 22f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(0xFF0C121C.toInt())
            gravity = Gravity.CENTER
            setPadding((14 * d).toInt(), (6 * d).toInt(), (14 * d).toInt(), (6 * d).toInt())
            background = GradientDrawable().apply { cornerRadius = 40 * d }
            elevation = 6 * d
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = prefs.bubbleX
            y = prefs.bubbleY
        }
        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        var moved = false
        view.setOnTouchListener { v, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX; downY = e.rawY; startX = params.x; startY = params.y; moved = false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX
                    val dy = e.rawY - downY
                    if (abs(dx) + abs(dy) > 8 * d) moved = true
                    if (moved) {
                        params.x = startX + dx.toInt()
                        params.y = startY + dy.toInt()
                        windows.updateViewLayout(v, params)
                    }
                }
                MotionEvent.ACTION_UP -> if (moved) {
                    prefs.bubbleX = params.x
                    prefs.bubbleY = params.y
                } else startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            true
        }
        windows.addView(view, params)
        bubble = view
        return view
    }

    private fun removeBubble() {
        bubble?.let { getSystemService(WindowManager::class.java).removeView(it) }
        bubble = null
    }

    override fun onDestroy() {
        bound = false
        lan?.stop()
        getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(network)
        removeBubble()
        worker.shutdown()
        super.onDestroy()
    }

    companion object {
        const val ACTION_STOP = "stop"
        const val ACTION_RELOAD = "reload"
        const val ACTION_SNOOZE = "snooze"
        const val ACTION_SHARE = "share"
        private const val ID_STATUS = 1
        private const val ID_ALERT = 2
        private const val ID_WATCH = 3
        private const val ID_UPDATE = 4

        fun start(context: Context, action: String? = null) {
            context.startForegroundService(Intent(context, GlucoseService::class.java).setAction(action))
        }
    }
}

/** Vuelve a arrancar tras reiniciar el teléfono o actualizar la app. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (Prefs(context).running) GlucoseService.start(context)
    }
}
