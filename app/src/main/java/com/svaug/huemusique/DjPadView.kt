package com.svaug.huemusique

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View

/**
 * Le pad du mode DJ : un grand rectangle de couleurs.
 *  - de gauche à droite : la couleur (tout l'arc-en-ciel)
 *  - de haut en bas     : la luminosité (en haut = plein pot, en bas = presque éteint)
 * Tant que le doigt est posé, toutes les lampes suivent le doigt.
 */
class DjPadView(context: Context, attrs: AttributeSet?) : View(context, attrs) {

    private var gradient: Bitmap? = null
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.WHITE
    }
    private val clip = Path()
    private var fx = -1f
    private var fy = -1f

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        // Dégradé calculé en petit (1/4 de la taille) puis agrandi : rapide et lisse
        val bw = maxOf(1, w / 4)
        val bh = maxOf(1, h / 4)
        val px = IntArray(bw * bh)
        val hsv = FloatArray(3)
        for (y in 0 until bh) {
            for (x in 0 until bw) {
                hsv[0] = x * 360f / bw
                hsv[1] = 1f
                hsv[2] = 1f - 0.85f * y / bh
                px[y * bw + x] = Color.HSVToColor(hsv)
            }
        }
        gradient = Bitmap.createBitmap(px, bw, bh, Bitmap.Config.ARGB_8888)
        val r = 24 * resources.displayMetrics.density
        clip.reset()
        clip.addRoundRect(RectF(0f, 0f, w.toFloat(), h.toFloat()), r, r, Path.Direction.CW)
        ring.strokeWidth = 4 * resources.displayMetrics.density
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val g = gradient ?: return
        canvas.save()
        canvas.clipPath(clip)
        canvas.drawBitmap(g, null, Rect(0, 0, width, height), paint)
        canvas.restore()
        // Rond blanc sous le doigt
        if (fx >= 0f) canvas.drawCircle(fx, fy, 34 * resources.displayMetrics.density, ring)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                fx = e.x.coerceIn(0f, width.toFloat())
                fy = e.y.coerceIn(0f, height.toFloat())
                Dj.hue = fx / width * 360f
                Dj.level = 1f - fy / height
                Dj.touching = true
                parent?.requestDisallowInterceptTouchEvent(true)
                invalidate()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                Dj.touching = false
                fx = -1f
                invalidate()
                if (e.actionMasked == MotionEvent.ACTION_UP) performClick()
            }
        }
        return true
    }

    override fun performClick(): Boolean = super.performClick()
}
