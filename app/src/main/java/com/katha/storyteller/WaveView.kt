package com.katha.storyteller

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sin

/** A soft animated waveform shown while the story is being told. */
class WaveView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    private var t = 0f

    var barColor: Int = Color.WHITE
        set(value) { field = value; invalidate() }

    var active: Boolean = false
        set(value) {
            field = value
            if (value) postInvalidateOnAnimation() else invalidate()
        }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val n = 36
        val gap = w / n
        paint.strokeWidth = gap * 0.5f
        paint.color = barColor
        for (i in 0 until n) {
            val x = gap * (i + 0.5f)
            val bell = sin(PI * (i + 0.5) / n).toFloat()
            val amp = if (active) 0.25f + 0.75f * abs(sin(t * 2.1f + i * 0.55f) * sin(t * 1.3f + i * 0.23f)) else 0.14f
            val bh = max(h * 0.08f, h * bell * amp)
            canvas.drawLine(x, h / 2 - bh / 2, x, h / 2 + bh / 2, paint)
        }
        if (active) {
            t += 0.045f
            postInvalidateOnAnimation()
        }
    }
}
