package com.svaug.huemusique

import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.core.content.ContextCompat
import com.google.android.material.button.MaterialButton
import org.json.JSONObject
import java.util.concurrent.Executors

/**
 * Page « Pièces » : piloter les lumières à la main, pièce par pièce (hors musique).
 *  - interrupteur + luminosité de la pièce
 *  - pastilles : crème, blanc, blanc froid et couleurs
 *  - « Lampes ▾ » : le détail lampe par lampe
 * Construite entièrement en code (pas de fichier XML) : une "carte" par pièce.
 */
class RoomsActivity : AppCompatActivity() {

    private val io = Executors.newSingleThreadExecutor()
    private val ui = Handler(Looper.getMainLooper())
    private lateinit var bridge: HueBridge
    private lateinit var list: LinearLayout

    /** Dernier envoi par pièce/lampe : on ne bombarde pas le pont pendant qu'on glisse le doigt. */
    private val lastSent = HashMap<String, Long>()

    /** Les pastilles : nom, et l'ordre à envoyer au pont. */
    private val presets: List<Pair<String, JSONObject>> by lazy {
        listOf(
            "Crème" to JSONObject().put("ct", 400),       // blanc très chaud (2 500 K)
            "Blanc" to JSONObject().put("ct", 300),       // blanc neutre (3 300 K)
            "Froid" to JSONObject().put("ct", 180),       // blanc du jour (5 500 K)
        ) + listOf(0, 25, 50, 120, 180, 230, 275, 320).map { h ->
            "" to JSONObject().put("hue", h * 65535 / 360).put("sat", 254)
        }
    }

    private fun dp(v: Float) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("hue", MODE_PRIVATE)
        val ip = prefs.getString("ip", null)
        val user = prefs.getString("user", null)
        if (ip == null || user == null) {
            Toast.makeText(this, "Connecte d'abord le pont.", Toast.LENGTH_LONG).show()
            finish()
            return
        }
        bridge = HueBridge(ip, user)

        // ---- Mise en page : en-tête + boutons globaux + liste des pièces
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16f), dp(8f), dp(16f), dp(16f))
        }
        val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        header.addView(TextView(this).apply {
            text = "‹"; textSize = 30f; setTextColor(color(R.color.text))
            setPadding(dp(4f), 0, dp(16f), 0)
            setOnClickListener { finish() }
        })
        header.addView(TextView(this).apply {
            text = "Pièces"; textSize = 24f; setTypeface(typeface, Typeface.BOLD); setTextColor(color(R.color.text))
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        header.addView(TextView(this).apply {
            text = "↻"; textSize = 24f; setTextColor(color(R.color.muted))
            setPadding(dp(12f), 0, dp(4f), 0)
            setOnClickListener { load() }
        })
        root.addView(header)

        if (ShowEngine.playing) root.addView(TextView(this).apply {
            text = "La musique-lumière tourne : elle garde la main sur ses lampes."
            setTextColor(color(R.color.muted)); textSize = 13f
            setPadding(0, dp(4f), 0, 0)
        })

        // Boutons pour toute la maison
        val allRow = LinearLayout(this)
        allRow.addView(MaterialButton(this).apply {
            text = "Tout éteindre"
            setOnClickListener { send("0", JSONObject().put("on", false), force = true); later { load() } }
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        allRow.addView(MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            text = "Tout en crème"
            setTextColor(color(R.color.text))
            setOnClickListener {
                send("0", JSONObject().put("on", true).put("ct", 400).put("bri", 76).put("transitiontime", 10), force = true)
                later { load() }
            }
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(8f) })
        root.addView(allRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = dp(10f) })

        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(list)

        val scroll = ScrollView(this).apply { addView(root) }
        setContentView(scroll)
        scroll.padForSystemBars()
        load()
    }

    override fun onDestroy() {
        io.shutdown()
        super.onDestroy()
    }

    private fun color(id: Int) = ContextCompat.getColor(this, id)
    private fun later(r: () -> Unit) = ui.postDelayed({ r() }, 600)

    /**
     * Envoi d'un ordre au pont. Pendant un glissement de curseur, on n'envoie qu'un ordre
     * toutes les 0,3 s par pièce/lampe (le pont limite les ordres de groupe à ~1 par seconde).
     * @param lamp true = une lampe seule, false = une pièce entière
     */
    private fun send(id: String, action: JSONObject, force: Boolean = false, lamp: Boolean = false) {
        val k = (if (lamp) "l" else "g") + id
        val now = System.currentTimeMillis()
        if (!force && now - (lastSent[k] ?: 0L) < 300) return
        lastSent[k] = now
        io.execute {
            try {
                if (lamp) bridge.setState(id, action) else bridge.setGroup(id, action)
            } catch (e: Exception) {
                ui.post { Toast.makeText(this, "Le pont ne répond pas : ${e.message}", Toast.LENGTH_SHORT).show() }
            }
        }
    }

    /** Lecture des pièces et des lampes, puis construction des cartes. */
    private fun load() {
        io.execute {
            val data = try {
                Pair(bridge.rooms(), bridge.lamps().associateBy { it.id })
            } catch (e: Exception) {
                ui.post { Toast.makeText(this, "Impossible de lire les pièces : ${e.message}", Toast.LENGTH_LONG).show() }
                return@execute
            }
            ui.post { build(data.first, data.second) }
        }
    }

    private fun build(rooms: List<Room>, lamps: Map<String, Lamp>) {
        list.removeAllViews()
        for (room in rooms) {
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(16f), dp(12f), dp(16f), dp(12f))
                background = ContextCompat.getDrawable(this@RoomsActivity, R.drawable.card_bg)
            }

            // Nom + interrupteur
            val top = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
            top.addView(TextView(this).apply {
                text = room.name; textSize = 18f; setTypeface(typeface, Typeface.BOLD); setTextColor(color(R.color.text))
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            val sw = SwitchCompat(this).apply { isChecked = room.anyOn }
            top.addView(sw)
            card.addView(top)

            // Luminosité de la pièce
            val seek = slider(room.bri) { v, done -> send(room.id, JSONObject().put("on", true).put("bri", v), force = done); sw.isChecked = true }
            card.addView(seek)
            sw.setOnCheckedChangeListener { b, on ->
                if (b.isPressed) send(room.id, JSONObject().put("on", on), force = true)
            }

            // Pastilles crème / blanc / froid / couleurs
            card.addView(presetRow { action ->
                sw.isChecked = true
                send(room.id, JSONObject(action.toString()).put("on", true).put("transitiontime", 4), force = true)
            })

            // Détail des lampes (replié au départ)
            val detail = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
            val toggle = TextView(this).apply {
                text = "Lampes ▾"; setTextColor(color(R.color.accent)); textSize = 14f
                setPadding(0, dp(8f), 0, dp(4f))
                setOnClickListener {
                    val open = detail.visibility != View.VISIBLE
                    detail.visibility = if (open) View.VISIBLE else View.GONE
                    text = if (open) "Lampes ▴" else "Lampes ▾"
                }
            }
            card.addView(toggle)
            for (id in room.lights) {
                val l = lamps[id] ?: continue
                detail.addView(lampRow(l))
            }
            card.addView(detail)

            list.addView(card, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(12f) })
        }
    }

    /** Une lampe : nom, interrupteur, luminosité, et ses pastilles. */
    private fun lampRow(l: Lamp): View {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12f), dp(6f), 0, dp(6f)) }
        val top = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        top.addView(TextView(this).apply {
            text = l.name + if (!l.reachable) "  – injoignable" else ""
            setTextColor(color(R.color.text)); textSize = 15f
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val sw = SwitchCompat(this).apply { isChecked = l.on }
        top.addView(sw)
        box.addView(top)
        box.addView(slider(l.bri) { v, done ->
            send(l.id, JSONObject().put("on", true).put("bri", v), force = done, lamp = true); sw.isChecked = true
        })
        sw.setOnCheckedChangeListener { b, on ->
            if (b.isPressed) send(l.id, JSONObject().put("on", on), force = true, lamp = true)
        }
        // Les lampes "blanc seulement" n'ont que les pastilles de blanc
        box.addView(presetRow(whitesOnly = !l.color) { action ->
            sw.isChecked = true
            send(l.id, JSONObject(action.toString()).put("on", true).put("transitiontime", 4), force = true, lamp = true)
        })
        return box
    }

    /** Curseur de luminosité (1..254) aux couleurs de l'appli. done = doigt relevé. */
    private fun slider(start: Int, onValue: (Int, Boolean) -> Unit): SeekBar = SeekBar(this).apply {
        max = 253
        progress = (start - 1).coerceIn(0, 253)
        progressTintList = android.content.res.ColorStateList.valueOf(color(R.color.accent))
        thumbTintList = progressTintList
        progressBackgroundTintList = android.content.res.ColorStateList.valueOf(color(R.color.track))
        setPadding(dp(4f), dp(10f), dp(4f), dp(10f))
        setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) { if (fromUser) onValue(p + 1, false) }
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) { onValue(progress + 1, true) }
        })
    }

    /** Rangée de pastilles rondes (défilable). */
    private fun presetRow(whitesOnly: Boolean = false, onPick: (JSONObject) -> Unit): View {
        val row = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(4f), 0, dp(4f)) }
        for ((name, action) in presets) {
            val isWhite = action.has("ct")
            if (whitesOnly && !isWhite) continue
            val v = TextView(this).apply {
                text = name
                textSize = 11f
                gravity = Gravity.CENTER
                setTextColor(Color.parseColor("#062022"))
                background = GradientDrawable().apply {
                    shape = if (isWhite) GradientDrawable.RECTANGLE else GradientDrawable.OVAL
                    cornerRadius = dp(18f).toFloat()
                    setColor(when {
                        action.optInt("ct") >= 400 -> Color.parseColor("#FFD9A0")   // crème
                        action.optInt("ct") >= 300 -> Color.parseColor("#FFF1DC")   // blanc
                        isWhite -> Color.parseColor("#E8F1FF")                      // blanc froid
                        else -> Color.HSVToColor(floatArrayOf(action.getInt("hue") * 360f / 65535f, 1f, 1f))
                    })
                }
                setOnClickListener { onPick(action) }
            }
            val w = if (isWhite) dp(64f) else dp(36f)
            row.addView(v, LinearLayout.LayoutParams(w, dp(36f)).apply { marginEnd = dp(8f) })
        }
        return HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(row) }
    }
}
