package com.sensorfree

import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.view.View
import android.view.WindowInsets
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

// Los mismos colores que la ventana de Windows.
const val MUTED = 0xFF94A0B8.toInt()
const val BACKGROUND = 0xFF111622.toInt()
const val CARD = 0xFF1A2132.toInt()
const val CHIP = 0xFF252E44.toInt()
const val ACCENT = 0xFF60A5FA.toInt()
const val DARK = 0xFF0C121C.toInt()

/** Pide leer de Health Connect. Desde Android 14 son permisos normales; antes los pide la app Health Connect. */
fun android.app.Activity.requestHealthPermissions(metrics: Set<Vital>, code: Int) {
    val wanted = HealthConnectMetrics.permissions(metrics)
    if (android.os.Build.VERSION.SDK_INT >= 34) requestPermissions(wanted.toTypedArray(), code)
    else startActivityForResult(
        androidx.health.connect.client.PermissionController.createRequestPermissionResultContract().createIntent(this, wanted), code
    )
}

fun Context.dp(value: Int) = (value * resources.displayMetrics.density).toInt()

fun Context.rounded(color: Int, radius: Int) = GradientDrawable().apply {
    setColor(color)
    cornerRadius = dp(radius).toFloat()
}

fun Context.text(value: String, size: Float = 14f, color: Int = -1, bold: Boolean = false) = TextView(this).apply {
    text = value
    textSize = size
    setTextColor(color)
    if (bold) typeface = Typeface.DEFAULT_BOLD
}

/** Botón redondeado. Con [primary] va resaltado. */
fun Context.pill(title: String, primary: Boolean = false, click: () -> Unit) = Button(this).apply {
    text = title
    isAllCaps = false
    textSize = 14f
    typeface = Typeface.DEFAULT_BOLD
    stateListAnimator = null
    minWidth = 0
    minimumWidth = 0
    minHeight = dp(44)
    minimumHeight = dp(44)
    setPadding(dp(12), 0, dp(12), 0)
    highlight(primary)
    setOnClickListener { click() }
}

fun Button.highlight(on: Boolean) {
    setTextColor(if (on) DARK else -1)
    background = RippleDrawable(ColorStateList.valueOf(0x40FFFFFF), context.rounded(if (on) ACCENT else CHIP, 22), null)
    isSelected = on
}

/** Botones en una fila, a partes iguales. */
fun LinearLayout.row(vararg views: View) {
    val line = LinearLayout(context)
    for ((i, view) in views.withIndex()) line.addView(view, LinearLayout.LayoutParams(0, -2, 1f).apply {
        if (i > 0) marginStart = context.dp(6)
    })
    addView(line, LinearLayout.LayoutParams(-1, -2).apply { topMargin = context.dp(6) })
}

/** Una tarjeta con título opcional, añadida al final. */
fun LinearLayout.card(title: String = ""): LinearLayout {
    val card = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        background = context.rounded(CARD, 16)
        val pad = context.dp(16)
        setPadding(pad, pad, pad, pad)
    }
    if (title.isNotEmpty()) card.addView(context.text(title, 17f, bold = true).apply { setPadding(0, 0, 0, context.dp(6)) })
    addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = context.dp(12) })
    return card
}

fun Activity.column(): LinearLayout {
    val pad = dp(14)
    return LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(pad, pad, pad, pad)
    }
}

/** Muestra la columna con desplazamiento, sin quedar debajo de las barras del sistema ni del teclado. */
fun Activity.show(column: LinearLayout) {
    val scroll = ScrollView(this).apply {
        setBackgroundColor(BACKGROUND)
        addView(column)
    }
    scroll.setOnApplyWindowInsetsListener { v, insets ->
        if (Build.VERSION.SDK_INT >= 30) {
            val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.ime())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
        }
        insets
    }
    setContentView(scroll)
}
