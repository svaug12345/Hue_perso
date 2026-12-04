package com.svaug.huemusique

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.AttributeSet
import android.util.TypedValue
import android.view.View
import kotlin.math.min

/**
 * Le visuel à l'écran : un rond de la couleur des lampes qui grossit avec le volume
 * et s'illumine sur les battements, plus 3 barres (basses, médiums, aigus).
 */
class VisuView(context: Context, attrs: AttributeSet?) : View(context, attrs) {

    private var bass = 0f
    private var mid = 0f
    private var treble = 0f
    private var level = 0f
    private var flash = 0f
    private var lightColor = Color.parseColor("#3CC2B8")
    private var bpm = 0

    private val accent = Color.parseColor("#3CC2B8")
    private val track = Color.parseColor("#26393C")
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    /** Gros chiffre du tempo, en haut à gauche du visuel */
    private val bpmPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#E6F1F1")
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 30f, resources.displayMetrics)
        isFakeBoldText = true
    }
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#9DB3B5")
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 12f, resources.displayMetrics)
    }

    fun update(f: AudioFrame, c: Int, tempo: Int) {
        bpm = tempo
        bass = f.bass; mid = f.mid; treble = f.treble
        level = level * 0.6f + f.level * 0.4f
        flash = if (f.beat) 1f else flash * 0.85f
        lightColor = c
        invalidate()
    }

    fun reset() {
        bass = 0f; mid = 0f; treble = 0f; level = 0f; flash = 0f; bpm = 0
        lightColor = accent
        invalidate()
    }

    private fun dp(v: Float) = v * resources.displayMetrics.density

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        val row = dp(20f)
        val barsTop = h - 3 * row
        val cx = w / 2f
        val cy = barsTop / 2f
        val r = min(w, barsTop) * 0.46f

        // Halo qui s'allume sur les battements
        fill.color = lightColor
        fill.alpha = (45 + 140 * flash).toInt().coerceIn(0, 255)
        canvas.drawCircle(cx, cy, r * (0.85f + 0.15f * flash), fill)
        // Cœur qui suit le volume
        fill.alpha = 255
        canvas.drawCircle(cx, cy, r * (0.3f + 0.5f * level), fill)

        // Tempo : le chiffre "pulse" (s'éclaire) sur chaque battement
        bpmPaint.alpha = (140 + 115 * flash).toInt().coerceIn(0, 255)
        canvas.drawText(if (bpm > 0) "$bpm" else "—", 0f, bpmPaint.textSize, bpmPaint)
        canvas.drawText("BPM", 0f, bpmPaint.textSize + label.textSize * 1.4f, label)

        // Barres des fréquences
        val names = arrayOf("Basses", "Médiums", "Aigus")
        val vals = floatArrayOf(bass, mid, treble)
        val labelW = dp(72f)
        val barH = dp(10f)
        for (i in 0..2) {
            val y = barsTop + i * row + dp(5f)
            canvas.drawText(names[i], 0f, y + barH, label)
            fill.color = track
            canvas.drawRoundRect(labelW, y, w, y + barH, barH / 2, barH / 2, fill)
            fill.color = accent
            val end = labelW + (w - labelW) * vals[i].coerceIn(0f, 1f)
            if (end > labelW + barH) canvas.drawRoundRect(labelW, y, end, y + barH, barH / 2, barH / 2, fill)
        }
    }
}
