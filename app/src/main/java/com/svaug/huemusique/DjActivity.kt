package com.svaug.huemusique

import android.annotation.SuppressLint
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton
import com.svaug.huemusique.databinding.ActivityDjBinding

/**
 * Écran DJ : on "joue" de la lumière avec les doigts, par-dessus la musique.
 *  - pad de couleurs : les lampes suivent le doigt (couleur + luminosité)
 *  - pastilles : verrouillent une couleur (la musique garde le rythme) ; « Auto » libère
 *  - boutons à MAINTENIR : Flash, Strobo, Noir, Vague
 *  - rangée d'effets : changer d'effet en un geste
 */
class DjActivity : AppCompatActivity() {

    private lateinit var b: ActivityDjBinding
    private val ui = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityDjBinding.inflate(layoutInflater)
        setContentView(b.root)
        b.root.padForSystemBars()   // ne pas passer sous l'heure ni sous les boutons ◀ ● ■
        // L'écran reste allumé pendant qu'on mixe
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        b.btnBack.setOnClickListener { finish() }

        hold(b.btnFlash) { Dj.flash = it }
        hold(b.btnStrobe) { Dj.strobe = it }
        hold(b.btnBlack) { Dj.black = it }
        hold(b.btnWave) { Dj.wave = it }

        buildColorPads()
        buildModeButtons()
        b.btnNext.setOnClickListener { ShowEngine.nextMode() }
    }

    override fun onResume() {
        super.onResume()
        ShowEngine.onFrame = { f, _, bpm ->
            ui.post {
                b.txtBpm.text = if (bpm > 0) "$bpm BPM" else "— BPM"
                // Le BPM "clignote" sur chaque battement
                if (f.beat) b.txtBpm.alpha = 1f else b.txtBpm.alpha = maxOf(0.45f, b.txtBpm.alpha * 0.9f)
            }
        }
        ShowEngine.onState = { ui.post { refreshModes(); if (!ShowEngine.playing) finish() } }
        ShowEngine.onError = { msg -> ui.post { Toast.makeText(this, msg, Toast.LENGTH_LONG).show() } }
        b.txtFluid.text = if (ShowEngine.fluid) "Mode fluide ✓" else "Mode classique"
        refreshModes()
    }

    override fun onPause() {
        ShowEngine.onFrame = null
        ShowEngine.onState = null
        ShowEngine.onError = null
        // En quittant l'écran DJ, la musique reprend la main
        Dj.reset()
        super.onPause()
    }

    /** Bouton actif tant que le doigt est posé dessus (plusieurs doigts possibles en même temps). */
    @SuppressLint("ClickableViewAccessibility")
    private fun hold(v: View, set: (Boolean) -> Unit) {
        v.setOnTouchListener { view, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { set(true); view.isPressed = true }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { set(false); view.isPressed = false }
            }
            true
        }
    }

    private fun dp(v: Float) = (v * resources.displayMetrics.density).toInt()

    /** Pastilles rondes : les couleurs de la palette en cours. Toucher = verrouiller cette couleur. */
    private fun buildColorPads() {
        val p = ShowEngine.palette
        val row = b.rowColors
        row.removeAllViews()
        val seen = HashSet<Int>()
        for (i in p.hues.indices) {
            val h = p.hues[i]
            if (!seen.add(h)) continue   // pas deux fois la même couleur
            val v = View(this)
            v.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.HSVToColor(floatArrayOf(h.toFloat(), p.sats[i] / 254f, 1f)))
            }
            v.setOnClickListener { Dj.lockHue = h.toFloat(); markLocked(v) }
            row.addView(v, LinearLayout.LayoutParams(dp(44f), dp(44f)).apply { marginEnd = dp(10f) })
        }
        // Pastille "Auto" : on rend la couleur à l'effet musical
        val auto = MaterialButton(this).apply {
            text = "Auto"
            setOnClickListener { Dj.lockHue = -1f; markLocked(null) }
        }
        row.addView(auto)
    }

    private fun markLocked(sel: View?) {
        for (i in 0 until b.rowColors.childCount) {
            val c = b.rowColors.getChildAt(i)
            c.scaleX = if (c == sel) 1.25f else 1f
            c.scaleY = c.scaleX
        }
    }

    /** Un bouton par effet, pour changer d'un geste. */
    private fun buildModeButtons() {
        b.rowModes.removeAllViews()
        for (m in Mode.values()) {
            val btn = MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
                text = m.label
                tag = m.name
                setOnClickListener { ShowEngine.mode = m; refreshModes() }
            }
            b.rowModes.addView(btn, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = dp(8f) })
        }
    }

    /** L'effet en cours est mis en évidence (fond teal). */
    private fun refreshModes() {
        for (i in 0 until b.rowModes.childCount) {
            val btn = b.rowModes.getChildAt(i) as MaterialButton
            val on = btn.tag == ShowEngine.mode.name
            btn.setBackgroundColor(if (on) getColor(R.color.accent) else Color.TRANSPARENT)
            btn.setTextColor(if (on) getColor(R.color.onAccent) else getColor(R.color.text))
        }
    }
}
