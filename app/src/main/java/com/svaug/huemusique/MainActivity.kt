package com.svaug.huemusique

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.svaug.huemusique.databinding.ActivityMainBinding
import java.util.concurrent.Executors

/**
 * L'écran de l'appli : pièces et lampes, effet, couleurs, tempo tapé, réglages
 * et bouton Lancer / Arrêter. Le spectacle lui-même tourne dans ShowEngine,
 * ce qui lui permet de continuer quand on quitte l'écran.
 */
class MainActivity : AppCompatActivity() {

    private lateinit var b: ActivityMainBinding
    private val prefs by lazy { getSharedPreferences("hue", MODE_PRIVATE) }

    /** Fil pour le réseau côté écran (recherche du pont, liste des lampes, flashs). */
    private val io = Executors.newSingleThreadExecutor()
    private val ui = Handler(Looper.getMainLooper())

    @Volatile private var bridge: HueBridge? = null
    @Volatile private var pairingCancelled = false
    /** Réglage du pont affiché ? (caché d'office une fois connecté) */
    private var showBridge = false
    private val tempo get() = ShowEngine.tempo

    /** Permission micro, puis permission notification (Android 13+), puis lancement. */
    private val askMic = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) askNotifThenStart() else toast("Sans le micro, l'appli ne peut pas entendre la musique.")
    }
    private val askNotif = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        // Même refusée, le spectacle marche : la notification est juste invisible
        startShow()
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

        // Les réglages enregistrés sont recopiés dans le moteur
        ShowEngine.mode = currentMode()
        ShowEngine.palette = currentPalette()
        ShowEngine.restore = prefs.getBoolean("restore", true)

        setupModes()
        setupPalettes()
        setupSliders()
        setupTempo()
        b.chkRestore.isChecked = ShowEngine.restore
        b.chkRestore.setOnCheckedChangeListener { _, c ->
            prefs.edit().putBoolean("restore", c).apply()
            ShowEngine.restore = c
        }

        b.btnSettings.setOnClickListener { showBridge = !showBridge; refresh() }
        b.btnBridge.setOnClickListener { searchBridge() }
        b.btnBridge.setOnLongClickListener { askIp(); true }
        b.btnLamps.setOnClickListener { chooseLamps() }
        b.btnStart.setOnClickListener { if (ShowEngine.playing) ShowEngine.stop(this) else tryStart() }

        applySettings()
        refresh()
    }

    /** On s'abonne au moteur seulement quand l'écran est visible (inutile de dessiner sinon). */
    override fun onResume() {
        super.onResume()
        ShowEngine.onFrame = { f, c -> ui.post { b.visu.update(f, c) } }
        ShowEngine.onState = { ui.post { refresh(); if (!ShowEngine.playing) b.visu.reset() } }
        ShowEngine.onError = { msg -> ui.post { toast(msg) } }
        refresh()
        refreshTempo()
    }

    override fun onPause() {
        ShowEngine.onFrame = null
        ShowEngine.onState = null
        ShowEngine.onError = null
        super.onPause()
    }

    override fun onDestroy() {
        // On n'arrête PAS le spectacle : il continue en arrière-plan
        io.shutdown()
        super.onDestroy()
    }

    // ---------------------------------------------------------------- affichage

    private fun refresh() {
        val br = bridge
        b.cardBridge.visibility = if (br == null || showBridge) View.VISIBLE else View.GONE
        b.txtBridge.text = if (br == null) "Pas encore connecté" else "Connecté au pont ${br.ip}"
        b.btnBridge.text = if (br == null) "Connecter le pont" else "Changer de pont"
        b.txtLamps.text = if (selectedIds().isEmpty()) "Aucune lampe choisie"
                          else prefs.getString("lampsLabel", null) ?: "${selectedIds().size} lampe(s)"
        b.btnLamps.isEnabled = br != null
        b.btnStart.text = if (ShowEngine.playing) "■  Arrêter" else "▶  Lancer la musique-lumière"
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

    private fun dp(v: Float) = (v * resources.displayMetrics.density).toInt()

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
            ShowEngine.mode = m
        }
    }

    /** Chaque assortiment de couleurs est présenté avec ses pastilles de couleur. */
    private fun setupPalettes() {
        val current = prefs.getInt("palette", 0)
        Palettes.all.forEachIndexed { i, p ->
            // Petits intertitres : "Multicolores" puis "Une seule couleur"
            // (un RadioGroup accepte d'autres vues : seuls les RadioButton comptent)
            if (i == 0 || p.mono != Palettes.all[i - 1].mono) {
                val title = TextView(this).apply {
                    text = if (p.mono) "Une seule couleur" else "Multicolores"
                    setTextColor(ContextCompat.getColor(this@MainActivity, R.color.muted))
                    textSize = 13f
                    setPadding(0, dp(if (i == 0) 4f else 14f), 0, dp(2f))
                }
                b.rgPalette.addView(title)
            }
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
            ShowEngine.palette = Palettes.all[i]
        }
    }

    /** Dessine une rangée de pastilles rondes, une par couleur de la palette. */
    private fun swatch(p: Palette): BitmapDrawable {
        val size = dp(18f)
        val gap = dp(5f)
        val bmp = Bitmap.createBitmap(p.hues.size * (size + gap), size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        p.hues.forEachIndexed { i, h ->
            // La saturation de la palette : vif, pastel ou blanc
            paint.color = Color.HSVToColor(floatArrayOf(h.toFloat(), p.sats[i] / 254f, 1f))
            c.drawCircle(i * (size + gap) + size / 2f, size / 2f, size / 2f, paint)
        }
        return BitmapDrawable(resources, bmp)
    }

    private fun setupSliders() {
        b.seekSens.progress = prefs.getInt("sens", 50)
        b.seekMin.progress = prefs.getInt("min", 0)
        b.seekBri.progress = prefs.getInt("bri", 100)
        val listener = object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                // Le min ne peut pas dépasser le max (et inversement)
                if (fromUser && seekBar == b.seekMin && progress > b.seekBri.progress) b.seekBri.progress = progress
                if (fromUser && seekBar == b.seekBri && progress < b.seekMin.progress) b.seekMin.progress = progress
                applySettings()
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {
                prefs.edit()
                    .putInt("sens", b.seekSens.progress)
                    .putInt("min", b.seekMin.progress)
                    .putInt("bri", b.seekBri.progress)
                    .apply()
            }
        }
        b.seekSens.setOnSeekBarChangeListener(listener)
        b.seekMin.setOnSeekBarChangeListener(listener)
        b.seekBri.setOnSeekBarChangeListener(listener)
    }

    /** % de l'écran → échelle du pont (1 à 254). */
    private fun pctToBri(p: Int) = 1 + p * 253 / 100

    private fun applySettings() {
        ShowEngine.sensitivity = b.seekSens.progress / 100f
        ShowEngine.minBri = pctToBri(b.seekMin.progress)
        ShowEngine.maxBri = pctToBri(b.seekBri.progress)
        b.txtSens.text = "Sensibilité aux battements : ${b.seekSens.progress} %"
        b.txtMin.text = "Luminosité minimale : ${b.seekMin.progress} %"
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
        b.chkHalf.isChecked = prefs.getBoolean("half", false)
        ShowEngine.halfTempo = b.chkHalf.isChecked
        b.chkHalf.setOnCheckedChangeListener { _, c ->
            prefs.edit().putBoolean("half", c).apply()
            ShowEngine.halfTempo = c
        }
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
            setPadding(dp(20f), 0, dp(20f), 0)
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
                    showBridge = false   // connecté : on range le réglage du pont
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

    // ---------------------------------------------------------------- pièces et lampes

    private fun chooseLamps() {
        val br = bridge ?: return toast("Connecte d'abord le pont.")
        io.execute {
            val data = try {
                Pair(br.lamps(), br.rooms())
            } catch (e: Exception) {
                ui.post { toast("Impossible de lire les lampes : ${e.message}") }
                return@execute
            }
            ui.post { showLampDialog(br, data.first, data.second) }
        }
    }

    /** Petit éclairage pour repérer la ou les lampes qu'on vient de cocher. */
    private fun flash(br: HueBridge, lamps: List<Lamp>) {
        if (ShowEngine.playing || lamps.isEmpty()) return   // pendant le spectacle, ça se verrait mal
        io.execute { br.flash(lamps) }
    }

    /**
     * Liste à cocher, rangée par pièce :
     *  ☐ Salon          ← cocher la pièce coche toutes ses lampes
     *     ☐ Lampadaire
     *     ☐ Suspension
     * Chaque lampe cochée s'allume brièvement pour la repérer.
     */
    private fun showLampDialog(br: HueBridge, lamps: List<Lamp>, rooms: List<Room>) {
        if (lamps.isEmpty()) return toast("Aucune lampe trouvée sur ce pont.")
        val byId = lamps.associateBy { it.id }
        val sel = HashSet(selectedIds().filter { it in byId })

        // Pièces (dans l'ordre alphabétique) + "Autres lampes" pour celles sans pièce
        val placed = rooms.flatMap { it.lights }.toSet()
        val groups = rooms.map { r -> r.name to r.lights.mapNotNull { byId[it] } }
            .filter { it.second.isNotEmpty() }
            .toMutableList()
        val orphans = lamps.filter { it.id !in placed }
        if (orphans.isNotEmpty()) groups.add("Autres lampes" to orphans)

        val list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20f), dp(8f), dp(20f), 0)
        }
        // Évite que cocher une pièce → coche les lampes → recoche la pièce → … en boucle
        var syncing = false

        for ((roomName, members) in groups) {
            val roomBox = CheckBox(this).apply {
                text = roomName
                textSize = 17f
                setTypeface(typeface, Typeface.BOLD)
            }
            list.addView(roomBox, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(6f) })

            val lampBoxes = members.map { l ->
                val cb = CheckBox(this).apply {
                    text = l.name +
                        (if (!l.color) "  (blanc seulement)" else "") +
                        (if (!l.reachable) "  – injoignable" else "")
                    isChecked = l.id in sel
                }
                list.addView(cb, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    .apply { marginStart = dp(28f) })
                l to cb
            }
            roomBox.isChecked = lampBoxes.all { it.second.isChecked }

            roomBox.setOnCheckedChangeListener { _, checked ->
                if (syncing) return@setOnCheckedChangeListener
                syncing = true
                for ((l, cb) in lampBoxes) {
                    cb.isChecked = checked
                    if (checked) sel.add(l.id) else sel.remove(l.id)
                }
                syncing = false
                if (checked) flash(br, members)
            }
            for ((l, cb) in lampBoxes) {
                cb.setOnCheckedChangeListener { _, checked ->
                    if (checked) sel.add(l.id) else sel.remove(l.id)
                    if (syncing) return@setOnCheckedChangeListener
                    syncing = true
                    roomBox.isChecked = lampBoxes.all { it.second.isChecked }
                    syncing = false
                    if (checked) flash(br, listOf(l))
                }
            }
        }

        MaterialAlertDialogBuilder(this).setTitle("Pièces et lampes qui dansent")
            .setView(ScrollView(this).apply { addView(list) })
            .setPositiveButton("OK") { _, _ ->
                // Résumé affiché à l'écran : pièces complètes + nombre de lampes
                val fullRooms = groups.filter { (_, m) -> m.all { it.id in sel } }.map { it.first }
                val n = sel.size
                val count = if (n > 1) "$n lampes" else "$n lampe"
                val label = if (fullRooms.isEmpty()) count else "${fullRooms.joinToString(", ")} · $count"
                prefs.edit().putStringSet("lamps", HashSet(sel)).putString("lampsLabel", label).apply()
                refresh()
            }
            .setNegativeButton("Annuler", null)
            .show()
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
            askNotifThenStart()
        } else {
            askMic.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    private fun askNotifThenStart() {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
            !prefs.getBoolean("notifAsked", false)
        ) {
            prefs.edit().putBoolean("notifAsked", true).apply()   // on ne redemande pas à chaque fois
            askNotif.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            startShow()
        }
    }

    private fun startShow() {
        val br = bridge ?: return
        val ids = selectedIds().sortedBy { it.toIntOrNull() ?: 0 }
        applySettings()
        ShowEngine.start(this, br, ids)
    }
}
