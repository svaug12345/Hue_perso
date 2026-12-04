package com.svaug.huemusique

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.BitmapDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.SeekBar
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.svaug.huemusique.databinding.ActivityMainBinding
import org.json.JSONObject
import java.util.concurrent.Executors

/**
 * L'écran unique de l'appli : connexion au pont, choix des lampes, de l'effet,
 * des couleurs, tempo tapé et bouton Lancer / Arrêter.
 */
class MainActivity : AppCompatActivity() {

    private lateinit var b: ActivityMainBinding
    private val prefs by lazy { getSharedPreferences("hue", MODE_PRIVATE) }

    /** Un seul fil pour tout ce qui parle au réseau : les ordres s'exécutent dans l'ordre. */
    private val io = Executors.newSingleThreadExecutor()
    private val ui = Handler(Looper.getMainLooper())

    @Volatile private var bridge: HueBridge? = null
    @Volatile private var analyzer: AudioAnalyzer? = null
    @Volatile private var show: LightShow? = null
    @Volatile private var saved: Map<String, JSONObject> = emptyMap()
    @Volatile private var pairingCancelled = false
    private var playing = false
    private val tempo = TempoClock()

    /** Demande de la permission micro (Android affiche sa propre fenêtre). */
    private val askMic = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) startShow() else toast("Sans le micro, l'appli ne peut pas entendre la musique.")
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityMainBinding.inflate(layoutInflater)
        setContentView(b.root)
        b.txtVersion.text = "v${BuildConfig.VERSION_NAME}"

        // Pont déjà associé lors d'une utilisation précédente ?
        val ip = prefs.getString("ip", null)
        val user = prefs.getString("user", null)
        if (ip != null && user != null) bridge = HueBridge(ip, user)

        setupModes()
        setupPalettes()
        setupSliders()
        setupTempo()
        b.chkRestore.isChecked = prefs.getBoolean("restore", true)
        b.chkRestore.setOnCheckedChangeListener { _, c -> prefs.edit().putBoolean("restore", c).apply() }

        b.btnBridge.setOnClickListener { searchBridge() }
        b.btnBridge.setOnLongClickListener { askIp(); true }
        b.btnLamps.setOnClickListener { chooseLamps() }
        b.btnStart.setOnClickListener { if (playing) stopShow() else tryStart() }

        applySettings()
        refresh()
    }

    override fun onDestroy() {
        if (playing) stopShow()
        io.shutdown()   // laisse finir la remise en état des lampes
        super.onDestroy()
    }

    // ---------------------------------------------------------------- affichage

    private fun refresh() {
        val br = bridge
        b.txtBridge.text = if (br == null) "Pas encore connecté" else "Connecté au pont ${br.ip}"
        b.btnBridge.text = if (br == null) "Connecter le pont" else "Changer de pont"
        val n = selectedIds().size
        b.txtLamps.text = when (n) {
            0 -> "Aucune lampe choisie"
            1 -> "1 lampe choisie"
            else -> "$n lampes choisies"
        }
        b.btnLamps.isEnabled = br != null
        b.btnStart.text = if (playing) "■  Arrêter" else "▶  Lancer la musique-lumière"
    }

    private fun refreshTempo() {
        if (tempo.periodMs > 0) {
            b.txtTempo.text = "${tempo.bpm} BPM, tapé à la main. « Micro » pour revenir à la détection automatique."
            b.btnTap.text = "♩ ${tempo.bpm} BPM — tape pour corriger"
        } else {
            b.txtTempo.text = "Détecté au micro. Si les lampes ne tombent pas pile, tape 4 fois en rythme sur le bouton."
            b.btnTap.text = "TAPE ICI EN RYTHME"
        }
        b.btnSlower.isEnabled = tempo.periodMs > 0
        b.btnFaster.isEnabled = tempo.periodMs > 0
        b.btnAuto.isEnabled = tempo.periodMs > 0
    }

    private fun toast(m: String) {
        Toast.makeText(this, m, Toast.LENGTH_LONG).show()
    }

    private fun selectedIds(): Set<String> = prefs.getStringSet("lamps", emptySet()) ?: emptySet()

    private fun currentMode(): Mode =
        Mode.values().firstOrNull { it.name == prefs.getString("mode", null) } ?: Mode.PULSE

    private fun currentPalette(): Palette =
        Palettes.all.getOrElse(prefs.getInt("palette", 0)) { Palettes.all[0] }

    // ---------------------------------------------------------------- réglages

    private fun setupModes() {
        val current = currentMode()
        for (m in Mode.values()) {
            val rb = RadioButton(this).apply {
                id = View.generateViewId()
                text = m.label
                tag = m.name
                isChecked = m == current
            }
            b.rgMode.addView(rb)
        }
        b.txtModeInfo.text = current.info
        b.rgMode.setOnCheckedChangeListener { g, id ->
            val m = Mode.valueOf(g.findViewById<View>(id).tag as String)
            prefs.edit().putString("mode", m.name).apply()
            b.txtModeInfo.text = m.info
            show?.mode = m
        }
    }

    /** Chaque assortiment de couleurs est présenté avec ses pastilles de couleur. */
    private fun setupPalettes() {
        val current = prefs.getInt("palette", 0)
        Palettes.all.forEachIndexed { i, p ->
            val rb = RadioButton(this).apply {
                id = View.generateViewId()
                text = p.name
                tag = i
                isChecked = i == current
                setCompoundDrawablesRelativeWithIntrinsicBounds(null, null, swatch(p), null)
            }
            b.rgPalette.addView(rb, RadioGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        b.rgPalette.setOnCheckedChangeListener { g, id ->
            val i = g.findViewById<View>(id).tag as Int
            prefs.edit().putInt("palette", i).apply()
            show?.palette = Palettes.all[i]
        }
    }

    /** Dessine une rangée de pastilles rondes, une par couleur de la palette. */
    private fun swatch(p: Palette): BitmapDrawable {
        val d = resources.displayMetrics.density
        val size = (18 * d).toInt()
        val gap = (5 * d).toInt()
        val bmp = Bitmap.createBitmap(p.hues.size * (size + gap), size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        p.hues.forEachIndexed { i, h ->
            paint.color = Color.HSVToColor(floatArrayOf(h.toFloat(), 1f, 1f))
            c.drawCircle(i * (size + gap) + size / 2f, size / 2f, size / 2f, paint)
        }
        return BitmapDrawable(resources, bmp)
    }

    private fun setupSliders() {
        b.seekSens.progress = prefs.getInt("sens", 50)
        b.seekBri.progress = prefs.getInt("bri", 100)
        val listener = object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                applySettings()
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {
                prefs.edit().putInt("sens", b.seekSens.progress).putInt("bri", b.seekBri.progress).apply()
            }
        }
        b.seekSens.setOnSeekBarChangeListener(listener)
        b.seekBri.setOnSeekBarChangeListener(listener)
    }

    private fun applySettings() {
        analyzer?.sensitivity = b.seekSens.progress / 100f
        show?.maxBri = 20 + b.seekBri.progress * 234 / 100
        b.txtSens.text = "Sensibilité aux battements : ${b.seekSens.progress} %"
        b.txtBri.text = "Luminosité maximale : ${b.seekBri.progress} %"
    }

    private fun setupTempo() {
        b.btnTap.setOnClickListener {
            val n = tempo.tap()
            if (tempo.periodMs > 0) refreshTempo()
            else b.btnTap.text = "Encore… ($n)"
        }
        b.btnSlower.setOnClickListener { tempo.nudge(-1); refreshTempo() }
        b.btnFaster.setOnClickListener { tempo.nudge(+1); refreshTempo() }
        b.btnAuto.setOnClickListener { tempo.clear(); refreshTempo() }
        refreshTempo()
    }

    // ---------------------------------------------------------------- pont Hue

    private fun searchBridge() {
        b.txtBridge.text = "Recherche du pont Hue…"
        io.execute {
            val ips = try { HueBridge.discover() } catch (e: Exception) { emptyList() }
            ui.post {
                refresh()
                when (ips.size) {
                    0 -> { toast("Pont introuvable automatiquement : tape son adresse IP."); askIp() }
                    1 -> pair(ips[0])
                    else -> MaterialAlertDialogBuilder(this).setTitle("Quel pont ?")
                        .setItems(ips.toTypedArray()) { _, i -> pair(ips[i]) }.show()
                }
            }
        }
    }

    private fun askIp() {
        val input = EditText(this).apply {
            hint = "ex. 192.168.1.20"
            inputType = InputType.TYPE_CLASS_TEXT
            setText(prefs.getString("ip", ""))
        }
        val box = FrameLayout(this).apply {
            val p = (20 * resources.displayMetrics.density).toInt()
            setPadding(p, 0, p, 0)
            addView(input)
        }
        MaterialAlertDialogBuilder(this).setTitle("Adresse IP du pont")
            .setMessage("Dans l'appli Philips Hue : Paramètres → Ponts Hue → ⓘ à côté du pont.")
            .setView(box)
            .setPositiveButton("OK") { _, _ ->
                val ip = input.text.toString().trim()
                if (ip.isNotEmpty()) pair(ip)
            }
            .setNegativeButton("Annuler", null)
            .show()
    }

    /** Association : on redemande au pont toutes les secondes, pendant 30 s, le temps d'appuyer sur son bouton. */
    private fun pair(ip: String) {
        pairingCancelled = false
        val dlg = MaterialAlertDialogBuilder(this).setTitle("Association")
            .setMessage("Appuie sur le gros bouton rond au centre du pont Hue ($ip).\n\nJ'attends 30 secondes…")
            .setNegativeButton("Annuler") { _, _ -> pairingCancelled = true }
            .setCancelable(false)
            .show()
        io.execute {
            val br = HueBridge(ip, null)
            var user: String? = null
            var err: String? = null
            var errors = 0
            for (i in 0 until 30) {
                if (pairingCancelled) break
                try {
                    user = br.tryPair()
                } catch (e: Exception) {
                    err = e.message
                    errors++
                    if (errors >= 3) break   // le pont ne répond pas : inutile d'insister
                }
                if (user != null) break
                Thread.sleep(1000)
            }
            val u = user
            val error = err
            ui.post {
                dlg.dismiss()
                if (u != null) {
                    br.user = u
                    bridge = br
                    prefs.edit().putString("ip", ip).putString("user", u).apply()
                    toast("Pont associé !")
                    refresh()
                    chooseLamps()
                } else if (!pairingCancelled) {
                    toast(if (errors >= 3) "Pont injoignable ($ip) : $error" else "Le bouton n'a pas été appuyé à temps.")
                    refresh()
                }
            }
        }
    }

    private fun chooseLamps() {
        val br = bridge ?: return toast("Connecte d'abord le pont.")
        io.execute {
            val lamps = try {
                br.lamps()
            } catch (e: Exception) {
                ui.post { toast("Impossible de lire les lampes : ${e.message}") }
                return@execute
            }
            ui.post {
                if (lamps.isEmpty()) {
                    toast("Aucune lampe trouvée sur ce pont.")
                    return@post
                }
                val sel = selectedIds()
                val names = lamps.map { l ->
                    l.name + (if (!l.color) "  (blanc seulement)" else "") + (if (!l.reachable) "  – injoignable" else "")
                }.toTypedArray()
                val checked = BooleanArray(lamps.size) { sel.contains(lamps[it].id) }
                MaterialAlertDialogBuilder(this).setTitle("Lampes qui dansent")
                    .setMultiChoiceItems(names, checked) { _, i, c -> checked[i] = c }
                    .setPositiveButton("OK") { _, _ ->
                        val ids = lamps.indices.filter { checked[it] }.map { lamps[it].id }
                        prefs.edit().putStringSet("lamps", HashSet(ids)).apply()
                        refresh()
                    }
                    .setNegativeButton("Annuler", null)
                    .show()
            }
        }
    }

    // ---------------------------------------------------------------- spectacle

    private fun tryStart() {
        if (bridge == null) return toast("Connecte d'abord le pont Hue.")
        if (selectedIds().isEmpty()) {
            toast("Choisis au moins une lampe.")
            chooseLamps()
            return
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            startShow()
        } else {
            askMic.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    private fun startShow() {
        val br = bridge ?: return
        val ids = selectedIds().sortedBy { it.toIntOrNull() ?: 0 }
        playing = true
        refresh()
        // L'écran reste allumé : Android coupe le micro des applis en arrière-plan
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val mode = currentMode()
        val pal = currentPalette()
        io.execute {
            // Photo de l'état actuel des lampes, pour les remettre comme avant à la fin
            saved = try { br.snapshot(ids) } catch (e: Exception) { emptyMap() }
            val s = LightShow(br, ids)
            s.mode = mode
            s.palette = pal
            val a = AudioAnalyzer(
                onFrame = { f ->
                    // Tempo tapé : c'est l'horloge qui décide des battements, pas le micro
                    val frame = if (tempo.periodMs > 0) f.copy(beat = tempo.beatNow()) else f
                    s.onFrame(frame)
                    val c = s.screenColor
                    ui.post { b.visu.update(frame, c) }
                },
                onError = { msg -> ui.post { toast(msg); if (playing) stopShow() } },
            )
            show = s
            analyzer = a
            ui.post { applySettings() }
            s.start()
            a.start()
        }
    }

    private fun stopShow() {
        playing = false
        refresh()
        b.visu.reset()
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val restore = b.chkRestore.isChecked
        io.execute {
            analyzer?.stop(); analyzer = null
            show?.stop(); show = null
            val br = bridge
            if (restore && br != null) {
                for ((id, st) in saved) {
                    try { br.restore(id, st) } catch (e: Exception) { }
                }
            }
            saved = emptyMap()
        }
    }
}
