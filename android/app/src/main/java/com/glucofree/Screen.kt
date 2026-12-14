package com.glucofree

import android.app.Activity
import android.os.Build
import android.view.WindowInsets
import android.widget.LinearLayout
import android.widget.ScrollView

const val MUTED = 0xFF94A0B8.toInt()

fun Activity.column(): LinearLayout {
    val pad = (20 * resources.displayMetrics.density).toInt()
    return LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(pad, pad, pad, pad)
    }
}

/** Muestra la columna con desplazamiento, sin quedar debajo de las barras del sistema ni del teclado. */
fun Activity.show(column: LinearLayout) {
    val scroll = ScrollView(this).apply {
        setBackgroundColor(0xFF111622.toInt())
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
