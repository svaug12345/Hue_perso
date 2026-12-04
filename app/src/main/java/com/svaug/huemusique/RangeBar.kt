package com.svaug.huemusique

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Barre à DEUX poignées (min et max), dessinée exactement comme les barres
 * classiques de l'appli (sensibilité, retard) : fine ligne grise, partie active teal,
 * poignées rondes teal.
 */
class RangeBar(context: Context, attrs: AttributeSet?) : View(context, attrs) {

    /** Valeurs en % (0 à 100). */
    var lo = 0
        private set
    var hi = 100
        private set

    /** (min, max, bougé par le doigt ?) */
    var onChange: ((Int, Int, Boolean) -> Unit)? = null
    /** Doigt relevé : bon moment pour enregistrer. */
    var onRelease: (() -> Unit)? = null

    private val d = resources.displayMetrics.density
    private val pad = 16 * d          // marge gauche/droite, comme une SeekBar
    private val thumbR = 8 * d
    private val trackH = 4 * d
    private val accent = Color.parseColor("#3CC2B8")
    private val track = Color.parseColor("#26393C")
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var dragging = -1         // 0 = poignée min, 1 = poignée max, -1 = aucune

    fun setValues(min: Int, max: Int) {
        lo = min.coerceIn(0, 100)
        hi = max.coerceIn(lo, 100)
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(
            resolveSize(suggestedMinimumWidth, widthMeasureSpec),
            resolveSize((40 * d).toInt(), heightMeasureSpec)
        )
    }

    private fun xOf(v: Int) = pad + v / 100f * (width - 2 * pad)
    private fun valueAt(x: Float) = ((x - pad) / (width - 2 * pad) * 100f).roundToInt().coerceIn(0, 100)

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val y = height / 2f
        // Rail complet (gris), puis la partie entre min et max (teal)
        paint.color = track
        canvas.drawRoundRect(pad, y - trackH / 2, width - pad, y + trackH / 2, trackH, trackH, paint)
        paint.color = accent
        canvas.drawRoundRect(xOf(lo), y - trackH / 2, xOf(hi), y + trackH / 2, trackH, trackH, paint)
        // Halo sous la poignée qu'on tient, puis les deux poignées
        if (dragging >= 0) {
            paint.alpha = 60
            canvas.drawCircle(xOf(if (dragging == 0) lo else hi), y, thumbR * 2.2f, paint)
            paint.alpha = 255
        }
        canvas.drawCircle(xOf(lo), y, thumbR, paint)
        canvas.drawCircle(xOf(hi), y, thumbR, paint)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                // On attrape la poignée la plus proche du doigt
                val dLo = abs(e.x - xOf(lo))
                val dHi = abs(e.x - xOf(hi))
                dragging = when {
                    dLo < dHi -> 0
                    dHi < dLo -> 1
                    else -> if (e.x < xOf(lo)) 0 else 1   // poignées l'une sur l'autre
                }
                parent?.requestDisallowInterceptTouchEvent(true)   // pas de défilement de la page
                move(e.x)
            }
            MotionEvent.ACTION_MOVE -> move(e.x)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                dragging = -1
                invalidate()
                onRelease?.invoke()
                if (e.actionMasked == MotionEvent.ACTION_UP) performClick()
            }
        }
        return true
    }

    private fun move(x: Float) {
        val v = valueAt(x)
        if (dragging == 0) lo = minOf(v, hi) else hi = maxOf(v, lo)
        invalidate()
        onChange?.invoke(lo, hi, true)
    }

    override fun performClick(): Boolean = super.performClick()
}
