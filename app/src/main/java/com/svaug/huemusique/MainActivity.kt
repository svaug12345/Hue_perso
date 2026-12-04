package com.svaug.huemusique

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.media.projection.MediaProjectionManager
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
import org.json.JSONObject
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
    /** Fenêtre Android « Commencer l'enregistrement / la diffusion ? » pour écouter le son du téléphone. */
    private val askCapture = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val data = r.data
        if (r.resultCode == RESULT_OK && data != null) {
            ShowEngine.captureCode = r.resultCode
            ShowEngine.captureData = data
            launchEngine(phoneSound = true)
        } else {
            toast("Sans cette autorisation, l'appli ne peut pas écouter le son du téléphone.")
        }
    }

    // Aperçu d'une palette sur les lampes (hors spectacle) : état d'origine + heure de fin
    @Volatile private var previewSaved: Map<String, JSONObject>? = null
    @Volatile private var previewUntil = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityMainBinding.inflate(layoutInflater)
        setContentView(b.root)
        b.root.padForSystemBars()   // ne pas passer sous l'heure ni sous les boutons ◀ ● ■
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
        setupSource()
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
        b.btnDj.setOnClickListener { openDj() }
        b.btnRooms.setOnClickListener {
            if (bridge == null) toast("Connecte d'abord le pont.")
            else startActivity(Intent(this, RoomsActivity::class.java))
        }
        b.btnAi.setOnClickListener { aiDialog() }
        b.btnAi.setOnLongClickListener { askKey(); true }
        ShowEngine.aiSongs = prefs.getBoolean("aiSongs", false)
        setupStream()
        b.chkAuto.isChecked = prefs.getBoolean("auto", false)
        ShowEngine.autoChain = b.chkAuto.isChecked
        b.chkAuto.setOnCheckedChangeListener { _, c ->
            prefs.edit().putBoolean("auto", c).apply()
            ShowEngine.autoChain = c
        }
        b.btnStart.setOnClickListener { if (ShowEngine.playing) ShowEngine.stop(this) else tryStart() }
        b.btnCream.setOnClickListener { creamStop() }

        applySettings()
        refresh()
    }

    /** On s'abonne au moteur seulement quand l'écran est visible (inutile de dessiner sinon). */
    override fun onResume() {
        super.onResume()
        ShowEngine.onFrame = { f, c, bpm -> ui.post { b.visu.update(f, c, bpm) } }
        ShowEngine.onState = { ui.post { refresh(); if (!ShowEngine.playing) b.visu.reset() } }
        ShowEngine.onError = { msg -> ui.post { toast(msg) } }
        ShowEngine.onAi = { msg -> ui.post { showAi(msg); rebuildPalettes(); syncControls(); refresh() } }
        // L'IA a pu changer la palette pendant qu'on était sur une autre page
        rebuildPalettes()
        syncControls()
        refresh()
        refreshTempo()
    }

    override fun onPause() {
        ShowEngine.onFrame = null
        ShowEngine.onState = null
        ShowEngine.onError = null
        ShowEngine.onAi = null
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
        // L'effet a pu changer tout seul (enchaînement auto, notification, écran DJ)
        for (i in 0 until b.rgMode.childCount) {
            val rb = b.rgMode.getChildAt(i) as? RadioButton ?: continue
            if (rb.tag == ShowEngine.mode.name && !rb.isChecked) rb.isChecked = true
        }
        refreshStream()
        // Le mode DJ a été demandé avant le lancement : on l'ouvre dès que ça tourne
        if (pendingDj && ShowEngine.playing) {
            pendingDj = false
            startActivity(Intent(this, DjActivity::class.java))
        }
    }

    private fun refreshTempo() {
        if (tempo.periodMs > 0) {
            b.txtTempo.text = "${tempo.bpm} BPM, tapé à la main. « ✕ Annuler » (ou appui long sur le gros bouton) pour revenir à la détection automatique."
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

    /** Palette choisie : son numéro dans la liste, ou -1 = la dernière palette inventée par l'IA. */
    private fun currentPalette(): Palette {
        val i = prefs.getInt("palette", 0)
        if (i == -1) Ai.loadPalette(this)?.let { return it }
        return Palettes.all.getOrElse(i) { Palettes.all[0] }
    }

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
        rebuildPalettes()
        b.rgPalette.setOnCheckedChangeListener { g, id ->
            val i = g.findViewById<View>(id)?.tag as? Int ?: return@setOnCheckedChangeListener
            if (rebuilding) return@setOnCheckedChangeListener
            prefs.edit().putInt("palette", i).apply()
            val p = if (i == -1) Ai.loadPalette(this) ?: Palettes.all[0] else Palettes.all[i]
            ShowEngine.palette = p    // pendant le spectacle : appliqué tout de suite
            previewPalette(p)         // hors spectacle : aperçu sur les lampes
        }
    }

    /** true pendant la reconstruction de la liste (pour ne pas déclencher d'aperçu) */
    private var rebuilding = false

    /** (Re)construit la liste des palettes, avec en tête celle inventée par l'IA s'il y en a une. */
    private fun rebuildPalettes() {
        rebuilding = true
        b.rgPalette.removeAllViews()
        b.rgPalette.clearCheck()
        val current = prefs.getInt("palette", 0)
        fun title(t: String, first: Boolean) {
            b.rgPalette.addView(TextView(this).apply {
                text = t
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.muted))
                textSize = 13f
                setPadding(0, dp(if (first) 4f else 14f), 0, dp(2f))
            })
        }
        fun add(p: Palette, tag: Int) {
            val rb = RadioButton(this).apply {
                id = View.generateViewId()
                text = p.name
                this.tag = tag
                setCompoundDrawablesRelativeWithIntrinsicBounds(null, null, swatch(p), null)
            }
            b.rgPalette.addView(rb, RadioGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            if (tag == current) b.rgPalette.check(rb.id)
        }
        Ai.loadPalette(this)?.let { title("Inventée par l'IA", true); add(it, -1) }
        Palettes.all.forEachIndexed { i, p ->
            // Petits intertitres : "Multicolores" puis "Une seule couleur"
            // (un RadioGroup accepte d'autres vues : seuls les RadioButton comptent)
            if (i == 0 || p.mono != Palettes.all[i - 1].mono) {
                title(if (p.mono) "Une seule couleur" else "Multicolores", i == 0 && b.rgPalette.childCount == 0)
            }
            add(p, i)
        }
        rebuilding = false
    }

    /**
     * Hors spectacle, choisir une palette allume les lampes choisies avec ses couleurs
     * (une couleur par lampe) pendant 3 s, puis elles reviennent comme avant.
     */
    private fun previewPalette(p: Palette) {
        if (ShowEngine.playing) return
        val br = bridge ?: return
        val ids = selectedIds().sortedBy { it.toIntOrNull() ?: 0 }
        if (ids.isEmpty()) return
        previewUntil = System.currentTimeMillis() + 3000
        io.execute {
            // On ne photographie l'état d'origine qu'au premier aperçu (pas l'aperçu précédent !)
            if (previewSaved == null) previewSaved = try { br.snapshot(ids) } catch (e: Exception) { emptyMap() }
            ids.forEachIndexed { i, id ->
                val k = i % p.hues.size
                val st = JSONObject()
                    .put("on", true)
                    .put("hue", p.hues[k] * 65535 / 360)
                    .put("sat", p.sats[k])
                    .put("bri", 200)
                    .put("transitiontime", 2)
                try { br.setState(id, st) } catch (e: Exception) { }
            }
            ui.postDelayed({ endPreview(false) }, 3100)
        }
    }

    /** Fin de l'aperçu : on remet les lampes comme avant (sauf si un autre aperçu a prolongé). */
    private fun endPreview(force: Boolean) {
        if (!force && System.currentTimeMillis() < previewUntil) return
        val saved = previewSaved ?: return
        val br = bridge ?: return
        previewSaved = null
        io.execute { for ((id, st) in saved) try { br.restore(id, st) } catch (e: Exception) { } }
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
        b.seekDelay.progress = prefs.getInt("delay", 0)
        // Une seule barre, deux poignées : [min, max] en %
        b.rangeBri.setValues(prefs.getInt("min", 0), prefs.getInt("bri", 100))
        b.rangeBri.onChange = { _, _, _ -> applySettings() }
        b.rangeBri.onRelease = { saveSliders() }
        val listener = object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                applySettings()
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) { saveSliders() }
        }
        b.seekSens.setOnSeekBarChangeListener(listener)
        b.seekDelay.setOnSeekBarChangeListener(listener)
    }

    private fun briRange(): Pair<Int, Int> = b.rangeBri.lo to b.rangeBri.hi

    private fun saveSliders() {
        val (lo, hi) = briRange()
        prefs.edit()
            .putInt("sens", b.seekSens.progress)
            .putInt("min", lo)
            .putInt("bri", hi)
            .putInt("delay", b.seekDelay.progress)
            .apply()
    }

    /** % de l'écran → échelle du pont (1 à 254). */
    private fun pctToBri(p: Int) = 1 + p * 253 / 100

    private fun applySettings() {
        val (lo, hi) = briRange()
        ShowEngine.sensitivity = b.seekSens.progress / 100f
        ShowEngine.minBri = pctToBri(lo)
        ShowEngine.maxBri = pctToBri(hi)
        ShowEngine.delayMs = b.seekDelay.progress * 10
        b.txtSens.text = "Sensibilité aux battements : ${b.seekSens.progress} %"
        b.txtBri.text = "Luminosité : de $lo % à $hi %"
        b.txtDelay.text = "Retard des lumières : ${b.seekDelay.progress * 10} ms" +
            (if (b.seekDelay.progress == 0) " (à monter si le son sort sur une enceinte Bluetooth)" else "")
    }

    /** Source du son : micro, ou son joué par le téléphone (Android 10 minimum). */
    private fun setupSource() {
        val phoneOk = Build.VERSION.SDK_INT >= 29
        b.srcPhone.isEnabled = phoneOk
        val phone = phoneOk && prefs.getBoolean("phoneSound", false)
        b.rgSource.check(if (phone) b.srcPhone.id else b.srcMic.id)
        refreshSource()
        b.rgSource.setOnCheckedChangeListener { _, id ->
            prefs.edit().putBoolean("phoneSound", id == b.srcPhone.id).apply()
            refreshSource()
            if (ShowEngine.playing) toast("Change pris en compte au prochain lancement.")
        }
    }

    private fun refreshSource() {
        b.txtSource.text = if (b.srcPhone.isChecked)
            "L'appli écoute directement ce que joue le téléphone, même au casque ou sur une enceinte Bluetooth. " +
            "Android demandera l'autorisation à chaque lancement (« Commencer »). " +
            "Si les barres restent à zéro alors que la musique joue, c'est que l'appli de musique interdit l'écoute : repasse sur Micro."
        else
            "Pose le téléphone près de l'enceinte : il écoute avec son micro."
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
        // Appui long sur le gros bouton = annuler aussi le tempo tapé
        b.btnTap.setOnLongClickListener { tempo.clear(); refreshTempo(); toast("Tempo tapé annulé : retour à la détection automatique."); true }
        // ½ / normal / ×2 (ancienne case "demi-tempo" reprise si elle était cochée)
        val mul = prefs.getInt("tempoMul", if (prefs.getBoolean("half", false)) -1 else 0)
        ShowEngine.tempoMul = mul
        b.rgTempoMul.check(when (mul) { -1 -> b.tempoHalf.id; 1 -> b.tempoDouble.id; else -> b.tempoNormal.id })
        b.rgTempoMul.setOnCheckedChangeListener { _, id ->
            val m = when (id) { b.tempoHalf.id -> -1; b.tempoDouble.id -> 1; else -> 0 }
            prefs.edit().putInt("tempoMul", m).apply()
            ShowEngine.tempoMul = m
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
            var key: String? = null
            var err: String? = null
            var errors = 0
            for (i in 0 until 30) {
                if (pairingCancelled) break
                try {
                    val res = br.tryPair()
                    if (res != null) { user = res.first; key = res.second }
                } catch (e: Exception) {
                    err = e.message
                    errors++
                    if (errors >= 3) break   // le pont ne répond pas : inutile d'insister
                }
                if (user != null) break
                Thread.sleep(1000)
            }
            val u = user
            val k = key
            val error = err
            ui.post {
                dlg.dismiss()
                if (u != null) {
                    br.user = u
                    bridge = br
                    showBridge = false   // connecté : on range le réglage du pont
                    prefs.edit().putString("ip", ip).putString("user", u).putString("clientkey", k).apply()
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

    /**
     * Stop « crème tamisée » : arrête la musique-lumière et passe les lampes en blanc chaud doux.
     * Hors spectacle, ça marche aussi : les lampes choisies passent directement en crème.
     */
    private fun creamStop() {
        if (ShowEngine.playing) {
            ShowEngine.stop(this, cream = true)
            return
        }
        val br = bridge ?: return toast("Connecte d'abord le pont.")
        val ids = selectedIds().toList()
        if (ids.isEmpty()) return toast("Choisis d'abord des lampes.")
        previewSaved = null   // pas de retour en arrière d'un aperçu de palette
        io.execute { for (id in ids) try { br.cream(id) } catch (e: Exception) { } }
    }

    // ---------------------------------------------------------------- IA (discrète)

    /** Dictée vocale Android (aucune permission : c'est Google qui écoute, puis renvoie le texte). */
    private val askVoice = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val text = r.data?.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        if (r.resultCode == RESULT_OK && !text.isNullOrBlank()) runAi(text)
    }

    private fun showAi(msg: String) {
        b.txtAi.text = msg
        b.txtAi.visibility = View.VISIBLE
    }

    /** Clé API Claude (console.anthropic.com), gardée uniquement sur le téléphone. */
    private fun askKey(then: (() -> Unit)? = null) {
        val input = EditText(this).apply {
            hint = "sk-ant-…"
            setText(Ai.key(this@MainActivity))
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        val box = FrameLayout(this).apply { setPadding(dp(20f), 0, dp(20f), 0); addView(input) }
        MaterialAlertDialogBuilder(this).setTitle("✨ Clé API Claude")
            .setMessage("Les fonctions IA utilisent ta clé API Claude (console.anthropic.com → API keys). " +
                "Elle reste sur ce téléphone. Chaque demande coûte une fraction de centime.")
            .setView(box)
            .setPositiveButton("Enregistrer") { _, _ ->
                prefs.edit().putString("claudeKey", input.text.toString().trim()).apply()
                if (Ai.key(this).isNotBlank()) then?.invoke()
            }
            .setNegativeButton("Annuler", null)
            .show()
    }

    /** Fenêtre ✨ : décrire une ambiance (texte ou voix) + option « suivre les morceaux ». */
    private fun aiDialog() {
        if (Ai.key(this).isBlank()) return askKey { aiDialog() }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20f), dp(4f), dp(20f), 0)
        }
        val input = EditText(this).apply {
            hint = "Ex. : soirée tropicale, plus calme, ambiance Halloween…"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        }
        box.addView(input)
        val songs = CheckBox(this).apply {
            text = "Adapter les couleurs à chaque morceau (Deezer, Spotify…)"
            isChecked = prefs.getBoolean("aiSongs", false)
        }
        box.addView(songs)
        MaterialAlertDialogBuilder(this).setTitle("✨ Ambiance")
            .setView(box)
            .setPositiveButton("Appliquer") { _, _ ->
                saveSongs(songs.isChecked)
                val t = input.text.toString().trim()
                if (t.isNotEmpty()) runAi(t)
            }
            .setNeutralButton("🎤 Dire") { _, _ ->
                saveSongs(songs.isChecked)
                val i = Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                    .putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL, android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    .putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE, "fr-FR")
                    .putExtra(android.speech.RecognizerIntent.EXTRA_PROMPT, "Quelle ambiance ?")
                try { askVoice.launch(i) } catch (e: Exception) { toast("Dictée vocale indisponible sur ce téléphone.") }
            }
            .setNegativeButton("Fermer") { _, _ -> saveSongs(songs.isChecked) }
            .show()
    }

    /** Option « suivre les morceaux » : il faut l'accès aux notifications pour voir ce que joue Deezer. */
    private fun saveSongs(on: Boolean) {
        if (on == prefs.getBoolean("aiSongs", false)) return
        prefs.edit().putBoolean("aiSongs", on).apply()
        ShowEngine.aiSongs = on
        if (on && !Ai.canReadSongs(this)) {
            MaterialAlertDialogBuilder(this).setTitle("Une autorisation")
                .setMessage("Pour savoir quel morceau joue, Android demande d'autoriser « Hue Musique » dans " +
                    "« Accès aux notifications ». L'appli ne lit que le titre et l'artiste.")
                .setPositiveButton("Ouvrir les réglages") { _, _ ->
                    try { startActivity(Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
                    catch (e: Exception) { toast("Ouvre Réglages → Notifications → Accès aux notifications.") }
                }
                .setNegativeButton("Plus tard", null).show()
        } else if (on) {
            toast("Pris en compte au prochain lancement de la musique-lumière.")
        }
    }

    /** Envoie la demande à Claude, applique la réponse et met l'écran à jour. */
    private fun runAi(text: String) {
        val key = Ai.key(this)
        showAi("✨ …")
        val (lo, hi) = briRange()
        val state = "effet ${ShowEngine.mode.name}, palette « ${currentPalette().name} », " +
            "luminosité $lo-$hi %, sensibilité ${b.seekSens.progress} %, tempo " +
            when (ShowEngine.tempoMul) { -1 -> "half"; 1 -> "double"; else -> "normal" }
        Thread {
            try {
                val r = Ai.request(key, text, state)
                ui.post {
                    Ai.apply(this, r)
                    showAi("✨ " + r.message)
                    rebuildPalettes()
                    syncControls()
                    refresh()
                    // Hors spectacle : aperçu de la nouvelle palette sur les lampes
                    r.palette?.let { previewPalette(it) }
                }
            } catch (e: Exception) {
                ui.post { showAi("✨ ${e.message}") }
            }
        }.start()
    }

    /** Remet les réglages affichés en phase avec les préférences (après un changement par l'IA). */
    private fun syncControls() {
        b.seekSens.progress = prefs.getInt("sens", 50)
        b.rangeBri.setValues(prefs.getInt("min", 0), prefs.getInt("bri", 100))
        b.rgTempoMul.check(when (prefs.getInt("tempoMul", 0)) {
            -1 -> b.tempoHalf.id; 1 -> b.tempoDouble.id; else -> b.tempoNormal.id
        })
        applySettings()
    }

    // ---------------------------------------------------------------- mode DJ

    /** DJ demandé alors que la musique-lumière ne tourne pas : on lance d'abord, puis on ouvre. */
    private var pendingDj = false

    private fun openDj() {
        if (ShowEngine.playing) {
            startActivity(Intent(this, DjActivity::class.java))
        } else {
            pendingDj = true
            tryStart()
        }
    }

    // ---------------------------------------------------------------- mode fluide

    /** Mode fluide prêt = case cochée + zone choisie + clé de streaming obtenue à l'association. */
    private fun streamReady() = b.chkStream.isChecked &&
        prefs.getString("areaId", null) != null && prefs.getString("clientkey", null) != null

    private fun setupStream() {
        b.chkStream.isChecked = prefs.getBoolean("stream", false)
        b.chkStream.setOnCheckedChangeListener { _, c ->
            prefs.edit().putBoolean("stream", c).apply()
            if (c) {
                when {
                    bridge == null -> toast("Connecte d'abord le pont.")
                    // Les associations faites avant la v2.0 n'ont pas la clé de streaming
                    prefs.getString("clientkey", null) == null -> MaterialAlertDialogBuilder(this)
                        .setTitle("Une association de plus")
                        .setMessage("Le mode fluide a besoin d'une clé secrète que le pont ne donne qu'à l'association. " +
                            "Il faut donc réassocier le pont une fois (appui sur son bouton).")
                        .setPositiveButton("Réassocier") { _, _ -> bridge?.let { pair(it.ip) } }
                        .setNegativeButton("Plus tard", null)
                        .show()
                    else -> chooseArea()
                }
            }
            refreshStream()
        }
        b.txtStream.setOnClickListener { if (b.chkStream.isChecked) chooseArea() }
    }

    private fun refreshStream() {
        val area = prefs.getString("areaName", null)
        b.txtStream.text = when {
            !b.chkStream.isChecked ->
                "Jusqu'à 50 images/s au lieu de 10 ordres/s : vrai stroboscope, fondus parfaits. " +
                "Il faut une zone de divertissement (appli Hue → Paramètres → Zones de divertissement)."
            prefs.getString("clientkey", null) == null -> "⚠️ Réassociation du pont nécessaire."
            area == null -> "⚠️ Touche ici pour choisir la zone de divertissement."
            ShowEngine.playing && ShowEngine.fluid -> "Zone « $area » · flux actif ✓ (touche pour changer)"
            else -> "Zone « $area » (touche pour changer). Les lampes de la zone remplacent le choix ci-dessus."
        }
    }

    /** Liste des zones de divertissement du pont. */
    private fun chooseArea() {
        val br = bridge ?: return
        io.execute {
            val areas = try { br.entertainmentAreas() } catch (e: Exception) {
                ui.post { toast("Impossible de lire les zones : ${e.message}") }
                return@execute
            }
            ui.post {
                if (areas.isEmpty()) {
                    MaterialAlertDialogBuilder(this).setTitle("Aucune zone de divertissement")
                        .setMessage("Crée-en une dans l'appli Philips Hue : Paramètres → Zones de divertissement → +, " +
                            "en y mettant les lampes qui doivent danser. Puis reviens ici.")
                        .setPositiveButton("OK", null).show()
                    return@post
                }
                val names = areas.map { "${it.name}  (${it.channels.size} lampes)" }.toTypedArray()
                MaterialAlertDialogBuilder(this).setTitle("Zone de divertissement")
                    .setItems(names) { _, i ->
                        prefs.edit().putString("areaId", areas[i].id).putString("areaName", areas[i].name).apply()
                        refreshStream()
                    }.show()
            }
        }
    }

    // ---------------------------------------------------------------- spectacle

    private fun tryStart() {
        if (bridge == null) return toast("Connecte d'abord le pont Hue.")
        if (selectedIds().isEmpty() && !streamReady()) {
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

    /** Dernière étape avant le lancement : autorisation de capture si on écoute le son du téléphone. */
    private fun startShow() {
        if (b.srcPhone.isChecked && Build.VERSION.SDK_INT >= 29) {
            val mpm = getSystemService(MediaProjectionManager::class.java)
            askCapture.launch(mpm.createScreenCaptureIntent())
        } else {
            launchEngine(phoneSound = false)
        }
    }

    private fun launchEngine(phoneSound: Boolean) {
        val br = bridge ?: return
        val ids = selectedIds().sortedBy { it.toIntOrNull() ?: 0 }
        applySettings()
        // Un aperçu de palette est en cours : on donne au moteur l'état d'ORIGINE des lampes
        val known = previewSaved
        previewSaved = null
        val stream = streamReady()
        ShowEngine.start(
            this, br, ids, phoneSound, known,
            areaId = if (stream) prefs.getString("areaId", null) else null,
            clientKey = if (stream) prefs.getString("clientkey", null) else null,
        )
    }
}
