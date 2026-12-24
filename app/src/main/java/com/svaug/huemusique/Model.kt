package com.svaug.huemusique

import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Executors

/**
 * Une « ambiance » = un effet + un assortiment de couleurs + une plage de luminosité.
 * C'est le raccourci de l'appli : un seul geste au lieu de trois réglages.
 * custom = créée par l'utilisateur (appui long pour la supprimer).
 */
class Ambiance(
    val name: String, val mode: Mode, val palette: Palette,
    /** Numéro de la palette dans Palettes.all, ou -1 si la palette est propre à cette ambiance. */
    val paletteIdx: Int,
    val lo: Int, val hi: Int, val custom: Boolean = false,
)

object Ambiances {
    private fun a(name: String, mode: Mode, pi: Int, lo: Int, hi: Int) =
        Ambiance(name, mode, Palettes.all[pi], pi, lo, hi)

    /** Les ambiances fournies : de la plus festive à la plus calme, puis les spéciales. */
    val builtIn = listOf(
        a("Fête", Mode.PULSE, 0, 10, 100),
        a("Club", Mode.PULSE, 10, 0, 100),
        a("Disco", Mode.RAINBOW, 7, 20, 100),
        a("Néon", Mode.EXPLOSION, 6, 5, 100),
        a("Tropical", Mode.RAINBOW, 9, 30, 100),
        a("Dîner", Mode.AMBIANCE, 3, 25, 60),
        a("Détente", Mode.AMBIANCE, 4, 15, 50),
        a("Coin du feu", Mode.AMBIANCE, 2, 15, 55),
        a("Noël", Mode.RAINBOW, 1, 30, 90),
    )
}

/** Ce que le visuel de la scène dessine. Mis à jour ~43 fois par seconde pendant le spectacle. */
class Live {
    /** Simple compteur : le visuel le lit, donc se redessine à chaque changement. */
    var tick by mutableIntStateOf(0)
        private set
    var bass = 0f; private set
    var mid = 0f; private set
    var treble = 0f; private set
    var level = 0f; private set
    /** 1 au battement, puis redescend : sert aux "coups" de lumière à l'écran. */
    var flash = 0f; private set
    /** Couleur de chaque lampe. */
    var colors = IntArray(0); private set

    fun update(f: AudioFrame, c: IntArray) {
        bass = bass * 0.5f + f.bass * 0.5f
        mid = mid * 0.5f + f.mid * 0.5f
        treble = treble * 0.5f + f.treble * 0.5f
        level = level * 0.6f + f.level * 0.4f
        flash = if (f.beat) 1f else flash * 0.85f
        colors = c
        tick++
    }

    fun reset() {
        bass = 0f; mid = 0f; treble = 0f; level = 0f; flash = 0f; colors = IntArray(0)
        tick++
    }
}

/**
 * La couleur affichée d'une lampe sur la page Maison.
 * white = false : une couleur (hue en degrés 0..360, sat 0..1) ; white = true : un blanc (ct en mired, 153 froid … 500 chaud).
 */
data class Look(val white: Boolean, val hue: Float, val sat: Float, val ct: Int) {
    /** La couleur à dessiner à l'écran. */
    fun color(): androidx.compose.ui.graphics.Color =
        if (white) whiteColor(ct) else androidx.compose.ui.graphics.Color.hsv(hue.coerceIn(0f, 359.9f), sat.coerceIn(0f, 1f), 1f)
}

/** Couleur d'écran d'un blanc : dégradé du blanc froid (153 mired) à l'orangé très chaud (500 mired). */
fun whiteColor(ct: Int): androidx.compose.ui.graphics.Color {
    val t = ((ct - 153) / 347f).coerceIn(0f, 1f)
    val cool = androidx.compose.ui.graphics.Color(0xFFDDEAFF)
    val mid = androidx.compose.ui.graphics.Color(0xFFFFF1DC)
    val warm = androidx.compose.ui.graphics.Color(0xFFFFB25E)
    return if (t < 0.5f) androidx.compose.ui.graphics.lerp(cool, mid, t * 2) else androidx.compose.ui.graphics.lerp(mid, warm, (t - 0.5f) * 2)
}

/** Les étapes de la connexion au pont (écran d'accueil). */
enum class PairStep { IDLE, START, SEARCHING, CHOOSE, WAITING, MANUAL }

data class PairUi(
    val step: PairStep = PairStep.IDLE,
    val ip: String = "",
    val ips: List<String> = emptyList(),
    /** Secondes restantes pour appuyer sur le bouton du pont. */
    val left: Int = 30,
    val error: String? = null,
)

/** Petit message affiché en bas de l'écran (l'id sert à réafficher deux fois le même texte). */
data class Msg(val text: String, val id: Long = System.nanoTime())

/**
 * L'état de l'appli, en un seul endroit : ce que les écrans affichent, et ce qu'ils peuvent demander.
 *
 * Chaque valeur déclarée avec « by mutableStateOf » est "observable" : dès qu'elle change,
 * Compose redessine tout seul les morceaux d'écran qui s'en servent. Les écrans ne modifient
 * jamais ces valeurs directement : ils appellent une fonction d'ici (chooseMode, pickPalette…),
 * qui met à jour l'affichage, les préférences enregistrées ET le moteur du spectacle.
 */
class Model private constructor(private val app: Context) {

    companion object {
        @Volatile private var inst: Model? = null
        /** Un seul Model pour toute l'appli (il survit aux rotations et aux retours dans l'appli). */
        fun get(ctx: Context): Model = inst ?: synchronized(this) {
            inst ?: Model(ctx.applicationContext).also { inst = it }
        }
    }

    val prefs: SharedPreferences = app.getSharedPreferences("hue", Context.MODE_PRIVATE)
    /** Un fil pour le réseau (le pont répond en quelques dizaines de ms, mais jamais sur le fil de l'écran). */
    private val io = Executors.newSingleThreadExecutor()
    private val ui = Handler(Looper.getMainLooper())
    val tempo get() = ShowEngine.tempo
    val live = Live()

    // ------------------------------------------------------------------ état affiché

    var bridge by mutableStateOf<HueBridge?>(null); private set
    var pair by mutableStateOf(PairUi()); private set

    var playing by mutableStateOf(false); private set
    /** Une séance « DJ seul » tourne (moteur lancé sans écouter la musique, depuis l'onglet DJ). */
    var djOnly by mutableStateOf(false); private set
    var fluid by mutableStateOf(false); private set
    /** Tempo affiché (0 = inconnu) ; tapped = il a été tapé à la main. */
    var bpm by mutableIntStateOf(0); private set
    var tapped by mutableStateOf(false); private set
    /** Tapes déjà données quand le tempo n'est pas encore calé (1 ou 2) : pour afficher « Encore… ». */
    var pendingTaps by mutableIntStateOf(0); private set

    var mode by mutableStateOf(Mode.PULSE); private set
    /** Numéro de la palette choisie, -1 = la palette "à part" (inventée par l'IA ou venue d'une ambiance). */
    var paletteIdx by mutableIntStateOf(0); private set
    var extraPalette by mutableStateOf<Palette?>(null); private set
    var lo by mutableIntStateOf(0); private set          // luminosité min, en %
    var hi by mutableIntStateOf(100); private set        // luminosité max, en %
    var sens by mutableIntStateOf(50); private set       // sensibilité aux battements, en %
    var delay by mutableIntStateOf(0); private set       // retard des lumières, en centièmes de seconde
    var tempoMul by mutableIntStateOf(0); private set    // -1 = ½, 0 = normal, 1 = ×2
    var autoChain by mutableStateOf(false); private set
    var restore by mutableStateOf(true); private set
    var phoneSound by mutableStateOf(false); private set

    var lampIds by mutableStateOf<Set<String>>(emptySet()); private set
    var lampsLabel by mutableStateOf<String?>(null); private set
    var stream by mutableStateOf(false); private set
    var areaId by mutableStateOf<String?>(null); private set
    var areaName by mutableStateOf<String?>(null); private set
    var hasClientKey by mutableStateOf(false); private set

    var myAmbiances by mutableStateOf<List<Ambiance>>(emptyList()); private set

    /** Lampes, pièces et zones lues sur le pont (null = pas encore lues). */
    var lamps by mutableStateOf<List<Lamp>?>(null); private set
    var rooms by mutableStateOf<List<Room>>(emptyList()); private set
    var areas by mutableStateOf<List<EntArea>?>(null); private set
    var loadError by mutableStateOf<String?>(null); private set
    /** État allumé / luminosité affiché sur la page Maison (clé = "g12" pour une pièce, "l7" pour une lampe). */
    val on = mutableStateMapOf<String, Boolean>()
    val bri = mutableStateMapOf<String, Int>()
    /** Couleur du moment de chaque lampe (clé = numéro de la lampe). */
    val looks = mutableStateMapOf<String, Look>()
    /** Scènes du pont et effets spéciaux des lampes (lus avec les lampes ; vides si le pont ne les donne pas). */
    var scenes by mutableStateOf<List<HueScene>>(emptyList()); private set
    var fx by mutableStateOf<Map<String, LampFx>>(emptyMap()); private set
    /** Ordre des pièces choisi par l'utilisateur (numéros de pièces ; les nouvelles pièces vont à la fin). */
    var roomOrder by mutableStateOf<List<String>>(emptyList()); private set
    /** Séparateurs de la liste des pièces : numéro de pièce → titre du séparateur placé AVANT elle ("" = simple trait). */
    var roomSeps by mutableStateOf<Map<String, String>>(emptyMap()); private set
    /** Accessoires du pont (interrupteurs, détecteurs…). */
    var accessories by mutableStateOf<List<Accessory>>(emptyList()); private set
    /** Les animations proposées (modifiables : on peut en retirer, en ajouter par l'IA, changer leur ordre). */
    var animations by mutableStateOf<List<Palette>>(emptyList()); private set
    /** Ordre des scènes choisi par l'utilisateur (numéros de scènes ; les autres suivent par ordre alphabétique). */
    var sceneOrder by mutableStateOf<List<String>>(emptyList()); private set
    /** Interrupteurs réglés depuis l'appli : identifiant de l'accessoire → ce que font ses boutons. */
    var switches by mutableStateOf<Map<String, SwitchConfig>>(emptyMap()); private set
    var switchBusy by mutableStateOf(false); private set
    /** Animation en cours par pièce : numéro de pièce → (identifiant v2 de la scène animée, nom affiché). */
    val animating = mutableStateMapOf<String, Pair<String, String>>()
    var animBusy by mutableStateOf(false); private set
    /** Identifiants "v2" des lampes et des pièces (nécessaires aux animations). */
    @Volatile private var v2: V2Info? = null
    /** La pièce ouverte en plein écran (null = aucune ; "" = « Autres lampes »). */
    var openRoomId by mutableStateOf<String?>(null)

    /** Automatismes lus sur le pont (null = pas encore lus) ; autoBusy = un enregistrement est en cours. */
    var autos by mutableStateOf<List<Auto>?>(null); private set
    var autoError by mutableStateOf<String?>(null); private set
    var autoBusy by mutableStateOf(false); private set
    /** L'automatisme ouvert dans l'éditeur (null = éditeur fermé). */
    var editingAuto by mutableStateOf<Auto?>(null)

    var aiBusy by mutableStateOf(false); private set
    var aiMessage by mutableStateOf<String?>(null); private set
    var hasKey by mutableStateOf(false); private set

    var message by mutableStateOf<Msg?>(null); private set
    // Feuilles et pages ouvertes
    var showLamps by mutableStateOf(false)
    /** L'onglet DJ est à l'écran : le clavier d'ordinateur pilote alors les lampes (voir DjKeyboard.kt). */
    @Volatile var djVisible = false
    /** Résultat de la dernière recherche de mise à jour (null = pas encore cherché) ; affiché dans les réglages. */
    var updateState by mutableStateOf<String?>(null)
    /** Écran « Matériel » (fiches techniques des ampoules et accessoires) ouvert ; devices = null tant qu'on charge. */
    var showDevices by mutableStateOf(false)
    var devices by mutableStateOf<List<DeviceInfo>?>(null); private set

    /**
     * Fait « respirer » une ampoule une fois (sa lumière monte et redescend brièvement) pour la repérer dans la pièce.
     * C'est la fonction d'identification prévue par Philips ("alert": "select") : l'ampoule revient toute seule
     * à son état d'avant, même si elle était éteinte. deviceId = identifiant de fiche (« L12 » pour la lampe 12).
     */
    fun identify(deviceId: String) {
        val br = bridge ?: return
        if (!deviceId.startsWith("L")) return   // seulement les ampoules, pas les accessoires
        io.execute {
            try { br.setState(deviceId.removePrefix("L"), JSONObject().put("alert", "select")) } catch (e: Exception) { }
        }
    }

    /** Ouvre l'écran « Matériel » et lit les fiches techniques dans le pont (relu à chaque ouverture). */
    fun openDevices() {
        showDevices = true
        val br = bridge ?: run { devices = emptyList(); return }
        io.execute {
            try {
                val list = br.devices()
                ui.post { devices = list }
            } catch (e: Exception) {
                ui.post { if (devices == null) devices = emptyList(); say("Lecture du matériel impossible : ${e.message ?: "erreur"}") }
            }
        }
    }
    var showAi by mutableStateOf(false)
    var showSettings by mutableStateOf(false)

    // ---- TV Philips. ⚠️ À garder AVANT le bloc init : Kotlin crée les variables dans l'ordre du fichier,
    // et init appelle loadTv(). Déclarées plus bas, elles n'existent pas encore et l'appli plante au lancement (v3.16.0).
    /** Adresse de la TV associée (null = aucune), interrupteur « La TV danse aussi », et résultat du dernier test. */
    var tvIp by mutableStateOf<String?>(null); private set
    var tvDances by mutableStateOf(true); private set
    var tvTest by mutableStateOf<String?>(null); private set
    /** Fenêtre de connexion à la TV (null = fermée). */
    var tvPair by mutableStateOf<TvPairUi?>(null); private set
    @Volatile private var tvPending: PhilipsTv.Pairing? = null
    /** Un fil à part : une TV en veille profonde peut mettre plusieurs secondes à ne pas répondre. */
    private val tvIo = Executors.newSingleThreadExecutor()

    init {
        val ip = prefs.getString("ip", null)
        val user = prefs.getString("user", null)
        if (ip != null && user != null) bridge = HueBridge(ip, user)
        hasClientKey = prefs.getString("clientkey", null) != null

        mode = Mode.values().firstOrNull { it.name == prefs.getString("mode", null) } ?: Mode.PULSE
        extraPalette = Ai.loadPalette(app)
        paletteIdx = prefs.getInt("palette", 0).let { if (it == -1 && extraPalette == null) 0 else it }
        lo = prefs.getInt("min", 0)
        hi = prefs.getInt("bri", 100)
        sens = prefs.getInt("sens", 50)
        delay = prefs.getInt("delay", 0)
        tempoMul = prefs.getInt("tempoMul", 0)
        autoChain = prefs.getBoolean("auto", false)
        restore = prefs.getBoolean("restore", true)
        phoneSound = prefs.getBoolean("phoneSound", false) && android.os.Build.VERSION.SDK_INT >= 29
        lampIds = prefs.getStringSet("lamps", emptySet())?.toSet() ?: emptySet()
        lampsLabel = prefs.getString("lampsLabel", null)
        stream = prefs.getBoolean("stream", false)
        areaId = prefs.getString("areaId", null)
        areaName = prefs.getString("areaName", null)
        hasKey = Ai.key(app).isNotBlank()
        myAmbiances = loadAmbiances()
        roomOrder = (prefs.getString("roomOrder", "") ?: "").split(",").filter { it.isNotBlank() }
        sceneOrder = (prefs.getString("sceneOrder", "") ?: "").split(",").filter { it.isNotBlank() }
        animations = loadAnimations()
        switches = runCatching {
            val j = JSONObject(prefs.getString("switches", "{}") ?: "{}")
            j.keys().asSequence().associateWith { k ->
                val c = j.getJSONObject(k)
                val b = c.optJSONArray("behaviors") ?: JSONArray()
                SwitchConfig(c.optString("group"), c.optString("on", "on"), c.optString("off", "off"), (0 until b.length()).map { b.getString(it) })
            }
        }.getOrDefault(emptyMap())
        roomSeps = runCatching {
            val j = JSONObject(prefs.getString("roomSeps", "{}") ?: "{}")
            j.keys().asSequence().associateWith { j.optString(it) }
        }.getOrDefault(emptyMap())
        loadTv()
        pushToEngine()
        syncFromEngine()
    }

    fun say(text: String) { message = Msg(text) }

    /** La palette en cours. */
    fun palette(): Palette =
        if (paletteIdx == -1) extraPalette ?: Palettes.all[0] else Palettes.all.getOrElse(paletteIdx) { Palettes.all[0] }

    /** Mode fluide utilisable = activé + zone choisie + clé de streaming obtenue à l'association. */
    fun streamReady() = stream && areaId != null && hasClientKey

    /** Texte du bandeau « qui danse ? » en haut de la scène. */
    fun targetLabel(): String = when {
        streamReady() -> "Zone « ${areaName ?: "?"} » · fluide"
        lampIds.isEmpty() -> "Choisir les lampes"
        else -> lampsLabel ?: "${lampIds.size} lampe(s)"
    }

    private fun pctToBri(p: Int) = 1 + p * 253 / 100

    /** Recopie les réglages dans le moteur (qui les applique en direct si le spectacle tourne). */
    private fun pushToEngine() {
        if (!ShowEngine.playing) ShowEngine.mode = mode
        ShowEngine.palette = palette()
        ShowEngine.sensitivity = sens / 100f
        ShowEngine.minBri = pctToBri(lo)
        ShowEngine.maxBri = pctToBri(hi)
        ShowEngine.delayMs = delay * 10
        ShowEngine.tempoMul = tempoMul
        ShowEngine.autoChain = autoChain
        ShowEngine.restore = restore
    }

    /** Le moteur a pu changer tout seul (enchaînement auto, bouton de la notification, arrêt…). */
    private fun syncFromEngine() {
        playing = ShowEngine.playing
        djOnly = ShowEngine.playing && ShowEngine.silent
        fluid = ShowEngine.fluid
        if (ShowEngine.playing) mode = ShowEngine.mode
        if (!playing) {
            live.reset()
            bpm = 0
            // Le tempo tapé à la main ne vaut que pour le morceau en cours
            tempo.clear()
            tapped = false
        }
    }

    // ------------------------------------------------------------------ lien avec le moteur

    /** L'écran devient visible : on s'abonne au moteur pour dessiner. */
    fun attach() {
        ShowEngine.onFrame = { f, _, b ->
            val colors = ShowEngine.lampColors()
            ui.post {
                live.update(f, colors)
                if (b != bpm) bpm = b
            }
        }
        ShowEngine.onState = { ui.post { syncFromEngine() } }
        ShowEngine.onError = { m -> ui.post { say(m) } }
        ShowEngine.onAi = null
        syncFromEngine()
    }

    /** L'écran n'est plus visible : inutile de dessiner (le spectacle, lui, continue). */
    fun detach() {
        ShowEngine.onFrame = null
        ShowEngine.onState = null
        ShowEngine.onError = null
        // En quittant l'appli, on relâche les commandes du mode DJ : la musique reprend la main
        Dj.reset()
    }

    // ------------------------------------------------------------------ réglages du spectacle

    fun chooseMode(m: Mode) {
        mode = m
        prefs.edit().putString("mode", m.name).apply()
        ShowEngine.mode = m
    }

    fun chooseAuto(b: Boolean) {
        autoChain = b
        prefs.edit().putBoolean("auto", b).apply()
        ShowEngine.autoChain = b
    }

    /** Choisir une palette : appliquée tout de suite pendant le spectacle, sinon aperçu 3 s sur les lampes. */
    fun pickPalette(i: Int, preview: Boolean = true) {
        paletteIdx = i
        prefs.edit().putInt("palette", i).apply()
        val p = palette()
        ShowEngine.palette = p
        if (preview) previewPalette(p)
    }

    /** save = false pendant qu'on fait glisser la barre (on n'écrit les préférences qu'au relâchement). */
    fun setBrightness(a: Int, b: Int, save: Boolean) {
        lo = minOf(a, b).coerceIn(0, 100)
        hi = maxOf(a, b).coerceIn(0, 100)
        ShowEngine.minBri = pctToBri(lo)
        ShowEngine.maxBri = pctToBri(hi)
        if (save) prefs.edit().putInt("min", lo).putInt("bri", hi).apply()
    }

    fun setSensitivity(v: Int, save: Boolean) {
        sens = v.coerceIn(0, 100)
        ShowEngine.sensitivity = sens / 100f
        if (save) prefs.edit().putInt("sens", sens).apply()
    }

    fun setLightDelay(v: Int, save: Boolean) {
        delay = v.coerceIn(0, 50)
        ShowEngine.delayMs = delay * 10
        if (save) prefs.edit().putInt("delay", delay).apply()
    }

    fun chooseTempoMul(m: Int) {
        tempoMul = m
        prefs.edit().putInt("tempoMul", m).apply()
        ShowEngine.tempoMul = m
    }

    fun chooseRestore(b: Boolean) {
        restore = b
        prefs.edit().putBoolean("restore", b).apply()
        ShowEngine.restore = b
    }

    fun choosePhoneSound(b: Boolean) {
        phoneSound = b
        prefs.edit().putBoolean("phoneSound", b).apply()
        if (playing) say("Pris en compte au prochain lancement.")
    }

    // ------------------------------------------------------------------ tempo tapé

    private val forgetTaps = Runnable { pendingTaps = 0 }

    /** Une tape sur la scène. À la 3e tape en rythme, c'est ce tempo qui commande les lampes. */
    fun tap(at: Long = System.currentTimeMillis()) {
        val n = tempo.tap(at)
        ui.removeCallbacks(forgetTaps)
        if (tempo.periodMs > 0) {
            tapped = true
            bpm = tempo.bpm
            pendingTaps = 0
        } else {
            // Pas encore assez de tapes : on encourage, et on oublie si l'utilisateur s'arrête (2 s)
            pendingTaps = n
            ui.postDelayed(forgetTaps, 2000)
        }
    }

    fun nudge(d: Int) {
        if (tempo.periodMs <= 0) return
        tempo.nudge(d)
        bpm = tempo.bpm
    }

    /** Retour à la détection automatique. */
    fun clearTempo() {
        tempo.clear()
        tapped = false
        pendingTaps = 0
    }

    // ------------------------------------------------------------------ ambiances

    fun allAmbiances(): List<Ambiance> = myAmbiances + Ambiances.builtIn

    private fun same(a: Palette, b: Palette) = a.hues.contentEquals(b.hues) && a.sats.contentEquals(b.sats)

    /** L'ambiance correspond-elle exactement aux réglages en cours ? (pour la mettre en évidence) */
    fun isActive(a: Ambiance) = !autoChain && a.mode == mode && a.lo == lo && a.hi == hi && same(a.palette, palette())

    fun applyAmbiance(a: Ambiance) {
        chooseAuto(false)
        chooseMode(a.mode)
        setBrightness(a.lo, a.hi, save = true)
        if (a.paletteIdx >= 0) {
            pickPalette(a.paletteIdx)
        } else {
            // Palette propre à l'ambiance : elle prend la place de la palette "à part"
            Ai.savePalette(app, a.palette)
            extraPalette = a.palette
            pickPalette(-1)
        }
    }

    /** Enregistre les réglages en cours comme une ambiance à soi. */
    fun saveAmbiance(name: String) {
        val n = name.trim().ifEmpty { "Mon ambiance" }
        val a = Ambiance(n, mode, palette(), paletteIdx, lo, hi, custom = true)
        myAmbiances = listOf(a) + myAmbiances.filter { it.name != n }
        storeAmbiances()
        say("Ambiance « $n » enregistrée.")
    }

    fun deleteAmbiance(a: Ambiance) {
        myAmbiances = myAmbiances.filter { it !== a }
        storeAmbiances()
    }

    private fun storeAmbiances() {
        val arr = JSONArray()
        for (a in myAmbiances) arr.put(
            JSONObject().put("name", a.name).put("mode", a.mode.name).put("pi", a.paletteIdx)
                .put("pname", a.palette.name)
                .put("hues", JSONArray(a.palette.hues.toList())).put("sats", JSONArray(a.palette.sats.toList()))
                .put("lo", a.lo).put("hi", a.hi)
        )
        prefs.edit().putString("ambiances", arr.toString()).apply()
    }

    private fun loadAmbiances(): List<Ambiance> = runCatching {
        val arr = JSONArray(prefs.getString("ambiances", "[]"))
        (0 until arr.length()).mapNotNull { i ->
            val j = arr.getJSONObject(i)
            val h = j.getJSONArray("hues")
            val s = j.getJSONArray("sats")
            val m = Mode.values().firstOrNull { it.name == j.optString("mode") } ?: return@mapNotNull null
            val pi = j.optInt("pi", -1)
            // Palette de la liste si son numéro existe toujours, sinon celle recopiée dans l'ambiance
            val p = Palettes.all.getOrNull(pi) ?: Palette(
                j.optString("pname", j.getString("name")),
                IntArray(h.length()) { h.getInt(it) }, IntArray(s.length()) { s.getInt(it) },
            )
            Ambiance(j.getString("name"), m, p, if (pi in Palettes.all.indices) pi else -1,
                j.optInt("lo", 0), j.optInt("hi", 100), custom = true)
        }
    }.getOrDefault(emptyList())

    // ------------------------------------------------------------------ aperçu d'une palette sur les lampes

    @Volatile private var previewSaved: Map<String, JSONObject>? = null
    @Volatile private var previewUntil = 0L

    private fun sortedIds() = lampIds.sortedBy { it.toIntOrNull() ?: 0 }

    /** Les lampes de la zone du mode fluide, retenues après la première lecture (zone → ses lampes). */
    @Volatile private var areaLights: Pair<String, List<String>>? = null

    /**
     * Les lampes qui dansent, quel que soit le mode : en mode fluide ce sont celles de la zone de
     * divertissement (il faut les demander au pont), sinon celles cochées dans « Qui danse ? ».
     * ⚠️ Fait un appel réseau : à n'appeler que depuis le fil `io`.
     */
    private fun danceIds(br: HueBridge): List<String> {
        val zone = areaId
        if (!streamReady() || zone == null) return sortedIds()
        areaLights?.let { if (it.first == zone) return it.second }
        val ids = try { br.entertainmentAreas().firstOrNull { it.id == zone }?.lightIds } catch (e: Exception) { null }
        if (ids != null) areaLights = zone to ids
        return ids ?: emptyList()
    }

    /**
     * Hors spectacle, choisir des couleurs allume les lampes qui dansent avec ces couleurs
     * (une par lampe) pendant 3 s, puis elles reviennent comme avant.
     */
    private fun previewPalette(p: Palette) {
        if (ShowEngine.playing) return
        val br = bridge ?: return
        previewUntil = System.currentTimeMillis() + 3000
        io.execute {
            val ids = danceIds(br)
            if (ids.isEmpty() || ShowEngine.playing) return@execute
            // On ne photographie l'état d'origine qu'au premier aperçu (pas l'aperçu précédent !)
            if (previewSaved == null) previewSaved = try { br.snapshot(ids) } catch (e: Exception) { emptyMap() }
            ids.forEachIndexed { i, id ->
                val k = i % p.hues.size
                val st = JSONObject().put("on", true)
                    .put("hue", p.hues[k] * 65535 / 360).put("sat", p.sats[k])
                    .put("bri", 200).put("transitiontime", 2)
                try { br.setState(id, st) } catch (e: Exception) { }
            }
            ui.postDelayed({ endPreview() }, 3100)
        }
    }

    /** Fin de l'aperçu : on remet les lampes comme avant (sauf si un autre aperçu a prolongé). */
    private fun endPreview() {
        if (System.currentTimeMillis() < previewUntil) return
        val saved = previewSaved ?: return
        val br = bridge ?: return
        previewSaved = null
        if (ShowEngine.playing) return
        io.execute { for ((id, st) in saved) try { br.restore(id, st) } catch (e: Exception) { } }
    }

    // ------------------------------------------------------------------ lancer / arrêter

    /** Dernière étape du lancement (les autorisations Android ont été obtenues par MainActivity). */
    fun launchEngine(ctx: Context, withPhoneSound: Boolean) {
        val br = bridge ?: return
        // Une séance « DJ seul » tournait : on la termine d'abord (elle rend la lumière d'origine), puis on lance la musique
        if (ShowEngine.playing && ShowEngine.silent) ShowEngine.stop(ctx)
        pushToEngine()
        // Un aperçu de palette est en cours : on donne au moteur l'état d'ORIGINE des lampes
        val known = previewSaved
        previewSaved = null
        val st = streamReady()
        ShowEngine.start(
            ctx, br, sortedIds(), withPhoneSound, known,
            areaId = if (st) areaId else null,
            clientKey = if (st) prefs.getString("clientkey", null) else null,
        )
        syncFromEngine()
    }

    /** Peut-on lancer quelque chose ? (un pont, et des lampes ou une zone choisies) */
    fun canDance() = bridge != null && (lampIds.isNotEmpty() || streamReady())

    /**
     * Séance « DJ seul » : le moteur démarre sans micro ni notification. Les lampes gardent leur lumière ;
     * elles ne changent que lorsqu'on joue une touche, et tout revient comme avant à la fin.
     */
    fun launchDjOnly(ctx: Context) {
        val br = bridge ?: return
        if (ShowEngine.playing || !canDance()) return
        pushToEngine()
        previewSaved = null
        val st = streamReady()
        ShowEngine.start(
            ctx, br, sortedIds(), false, null,
            areaId = if (st) areaId else null,
            clientKey = if (st) prefs.getString("clientkey", null) else null,
            djOnly = true,
        )
        syncFromEngine()
    }

    /** restoreLight = true : remettre la lumière d'origine quoi que dise le réglage (coupure de la synchro depuis le DJ). */
    fun stop(ctx: Context, restoreLight: Boolean = false) {
        ShowEngine.stop(ctx, forceRestore = restoreLight)
        syncFromEngine()
    }

    /**
     * « Crème » : arrête le spectacle et passe les lampes en blanc chaud tamisé.
     * Hors spectacle, ça marche aussi : les lampes choisies passent directement en crème.
     */
    fun cream(ctx: Context) {
        if (ShowEngine.playing) {
            ShowEngine.stop(ctx, cream = true)
            syncFromEngine()
            return
        }
        val br = bridge ?: return
        if (lampIds.isEmpty() && !streamReady()) return say("Choisis d'abord des lampes.")
        previewSaved = null   // pas de retour en arrière d'un aperçu de palette
        io.execute {
            val ids = danceIds(br)
            for (id in ids) try { br.cream(id) } catch (e: Exception) { }
            ui.post { say(if (ids.isEmpty()) "Impossible de joindre les lampes." else "Lumière crème tamisée.") }
        }
    }

    // ------------------------------------------------------------------ TV Philips (Ambilight)

    /** Au démarrage de l'appli : retrouve la TV déjà associée. */
    private fun loadTv() {
        TvLight.prefs = prefs
        TvLight.onMessage = { m -> ui.post { say(m) } }
        tvDances = prefs.getBoolean("tvDances", true)
        TvLight.enabled = tvDances
        val ip = prefs.getString("tvIp", null) ?: return
        val user = prefs.getString("tvUser", null) ?: return
        val key = prefs.getString("tvKey", null) ?: return
        TvLight.tv = PhilipsTv(ip, user, key)
        tvIp = ip
    }

    fun searchTv() {
        tvPair = TvPairUi(TvStep.SEARCHING)
        tvIo.execute {
            val ips = try { PhilipsTv.discover() } catch (e: Exception) { emptyList() }
            ui.post {
                when (ips.size) {
                    0 -> tvPair = TvPairUi(TvStep.ADDRESS, error = "TV introuvable automatiquement. Vérifie qu'elle est allumée et sur le même Wi-Fi.")
                    1 -> requestTvPin(ips[0])
                    else -> tvPair = TvPairUi(TvStep.ADDRESS, ips)
                }
            }
        }
    }

    /** Demande à la TV d'afficher son code. */
    fun requestTvPin(ip: String) {
        tvPair = TvPairUi(TvStep.BUSY)
        tvIo.execute {
            try {
                tvPending = PhilipsTv.requestPairing(ip)
                ui.post { tvPair = TvPairUi(TvStep.PIN) }
            } catch (e: Exception) {
                ui.post { tvPair = TvPairUi(TvStep.ADDRESS, error = "La TV ($ip) ne répond pas : ${e.message ?: "erreur"}") }
            }
        }
    }

    /** Renvoie le code lu sur la TV ; si elle l'accepte, elle est associée pour de bon. */
    fun grantTvPin(pin: String) {
        val p = tvPending ?: return
        tvPair = TvPairUi(TvStep.BUSY)
        tvIo.execute {
            try {
                val tv = PhilipsTv.grantPairing(p, pin)
                TvLight.tv = tv
                prefs.edit().putString("tvIp", tv.ip).putString("tvUser", tv.userName).putString("tvKey", tv.key).apply()
                // La TV est allumée : on note son réglage d'Ambilight habituel, pour savoir le remettre plus tard
                try { TvLight.remember(tv) } catch (e: Exception) { }
                ui.post { tvIp = tv.ip; tvTest = null; tvPair = null; say("TV connectée !") }
            } catch (e: Exception) {
                ui.post { tvPair = TvPairUi(TvStep.ADDRESS, listOf(p.ip), "Code refusé (${e.message ?: "erreur"}). Touche l'adresse pour obtenir un nouveau code.") }
            }
        }
    }

    fun closeTvPairing() { tvPair = null; tvPending = null }

    fun forgetTv() {
        TvLight.end()
        TvLight.tv = null
        prefs.edit().remove("tvIp").remove("tvUser").remove("tvKey").remove("tvConfig").apply()
        tvIp = null; tvTest = null
    }

    fun chooseTvDances(b: Boolean) {
        tvDances = b
        prefs.edit().putBoolean("tvDances", b).apply()
        TvLight.enabled = b
        // Effet immédiat si le spectacle tourne déjà
        if (!b) TvLight.end() else if (ShowEngine.playing) TvLight.begin(ShowEngine.silent)
    }

    /**
     * « Tester » : trois couleurs d'une seconde et demie, avec la commande utilisée quand la TV est en veille.
     * Le résultat affiché donne l'état exact annoncé par la TV, utile si rien ne s'allume.
     */
    fun testTv() {
        val tv = TvLight.tv ?: return
        if (ShowEngine.playing) return say("Arrête d'abord le spectacle.")
        tvTest = "Test en cours…"
        tvIo.execute {
            val txt = try {
                val state = tv.powerState()
                val on = state == "On"
                val before = if (on) TvLight.remember(tv) else null
                for (h in listOf(0, 85, 170)) { tv.setColor(TvColor(h, 255, 255)); Thread.sleep(1500) }   // rouge, vert, bleu
                TvLight.restore(tv, on, before)
                "État annoncé par la TV : ${state ?: "inconnu"}. Commandes acceptées. Tu dois avoir vu rouge, vert, bleu."
            } catch (e: Exception) { "Échec : ${e.message ?: "la TV ne répond pas"}" }
            ui.post { tvTest = txt }
        }
    }

    // ------------------------------------------------------------------ pont Hue

    @Volatile private var pairingCancelled = false

    /** Ouvre l'écran de connexion (premier lancement, ou « Changer de pont » dans les réglages). */
    fun openPairing() { pair = PairUi(PairStep.START) }

    fun closePairing() {
        pairingCancelled = true
        pair = PairUi(if (bridge == null) PairStep.START else PairStep.IDLE)
    }

    fun askManualIp() { pair = PairUi(PairStep.MANUAL, ip = prefs.getString("ip", "") ?: "") }

    /** Cherche le pont sur le Wi-Fi de la maison (annuaire de Philips). */
    fun searchBridge() {
        pair = PairUi(PairStep.SEARCHING)
        io.execute {
            val ips = try { HueBridge.discover() } catch (e: Exception) { emptyList() }
            ui.post {
                if (pair.step != PairStep.SEARCHING) return@post   // annulé entre-temps
                when (ips.size) {
                    0 -> pair = PairUi(PairStep.MANUAL, error = "Pont introuvable automatiquement. Vérifie que le téléphone est sur le Wi-Fi de la maison, ou tape l'adresse du pont.")
                    1 -> pairWith(ips[0])
                    else -> pair = PairUi(PairStep.CHOOSE, ips = ips)
                }
            }
        }
    }

    /** Association : on redemande au pont chaque seconde, pendant 30 s, le temps d'appuyer sur son bouton. */
    fun pairWith(ip: String) {
        pairingCancelled = false
        pair = PairUi(PairStep.WAITING, ip = ip, left = 30)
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
                val left = 29 - i
                ui.post { if (pair.step == PairStep.WAITING) pair = pair.copy(left = left) }
                Thread.sleep(1000)
            }
            val u = user
            val k = key
            val failed = errors >= 3
            val error = err
            ui.post {
                if (u != null) {
                    br.user = u
                    bridge = br
                    hasClientKey = k != null
                    prefs.edit().putString("ip", ip).putString("user", u).putString("clientkey", k).apply()
                    pair = PairUi()
                    lamps = null
                    areas = null
                    autos = null
                    say("Pont connecté !")
                    // Première fois : on enchaîne sur le choix des lampes
                    if (lampIds.isEmpty()) showLamps = true
                } else if (!pairingCancelled) {
                    pair = PairUi(PairStep.MANUAL, ip = ip,
                        error = if (failed) "Pont injoignable ($ip) : ${error ?: "pas de réponse"}"
                                else "Le bouton du pont n'a pas été appuyé à temps. Réessaie.")
                }
            }
        }
    }

    // ------------------------------------------------------------------ lampes, pièces, zones

    /** Lit les lampes et les pièces sur le pont (pour le choix des lampes et la page Maison). */
    fun loadLights() {
        val br = bridge ?: return
        io.execute {
            try {
                val l = br.lamps()
                val r = br.rooms()
                ui.post {
                    lamps = l
                    rooms = r
                    loadError = null
                    for (x in l) {
                        on["l${x.id}"] = x.on
                        bri["l${x.id}"] = x.bri
                        // Le pont dit dans quel "mode" est la lampe : ct = un blanc, sinon une couleur
                        looks[x.id] = Look(x.mode == "ct" || !x.color, x.hue * 360f / 65535f, x.sat / 254f, x.ct)
                    }
                    for (x in r) { on["g${x.id}"] = x.anyOn; bri["g${x.id}"] = x.bri }
                }
            } catch (e: Exception) {
                ui.post { loadError = "Impossible de lire les lampes : ${e.message ?: "le pont ne répond pas"}" }
                return@execute
            }
            loadExtras(br)
            autoFluid(br)
        }
    }

    @Volatile private var extrasAt = 0L

    /**
     * Scènes, effets, accessoires : un plus (s'ils échouent, la page Maison marche quand même).
     * Ça représente sept lectures sur le pont : on les fait sur un fil À PART, pour ne pas retarder
     * les ordres aux lampes, et au plus une fois toutes les 30 secondes (ces informations bougent peu).
     */
    private fun loadExtras(br: HueBridge, force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && now - extrasAt < 30_000) return
        extrasAt = now
        Thread {
            val sc = try { br.scenes() } catch (e: Exception) { null }
            val info = try { br.v2Info() } catch (e: Exception) { null }
            if (info != null) v2 = info
            if (sc == null && info == null) extrasAt = 0L   // rien n'a marché : on réessaiera à la prochaine occasion
            ui.post {
                // Chaque scène reçoit son identifiant v2 et ses couleurs (pour la dessiner et l'animer)
                if (sc != null) scenes = sc.map { x -> info?.sceneExtra?.get(x.id)?.let { x.copy(rid = it.first, colors = it.second) } ?: x }
                if (info != null) { fx = info.fx; accessories = info.accessories }
            }
        }.start()
    }

    /** Relit l'état des lampes un peu plus tard (le temps qu'une scène ou un effet se mette en place). */
    private fun reloadSoon() { ui.postDelayed({ loadLights() }, 800) }

    /**
     * Les pièces avec leurs lampes, dans l'ordre choisi par l'utilisateur, plus « Autres lampes »
     * pour celles qui ne sont dans aucune pièce.
     */
    fun groups(): List<Pair<Room, List<Lamp>>> {
        val all = lamps ?: return emptyList()
        val byId = all.associateBy { it.id }
        val placed = rooms.flatMap { it.lights }.toSet()
        // Une pièce absente de l'ordre enregistré (nouvelle) passe après les autres, par ordre alphabétique
        val rank = roomOrder.withIndex().associate { it.value to it.index }
        val out = rooms.sortedBy { rank[it.id] ?: Int.MAX_VALUE }
            .map { r -> r to r.lights.mapNotNull { byId[it] } }.filter { it.second.isNotEmpty() }.toMutableList()
        val orphans = all.filter { it.id !in placed }
        if (orphans.isNotEmpty()) out.add(Room("", "Autres lampes", orphans.map { it.id }) to orphans)
        return out
    }

    /** Toutes les pièces du pont (même vides), dans l'ordre choisi : pour les listes où l'on choisit une pièce. */
    fun orderedRooms(): List<Room> {
        val rank = roomOrder.withIndex().associate { it.value to it.index }
        return rooms.sortedBy { rank[it.id] ?: Int.MAX_VALUE }
    }

    /** Ajoute ou retire le séparateur placé avant une pièce. */
    fun toggleSep(id: String) {
        roomSeps = if (id in roomSeps) roomSeps - id else roomSeps + (id to "")
        storeSeps()
    }

    /** Donne un titre à un séparateur (« Étage », « Rez-de-chaussée »…). */
    fun nameSep(id: String, label: String) {
        roomSeps = roomSeps + (id to label.trim().take(24))
        storeSeps()
    }

    private fun storeSeps() {
        val j = JSONObject()
        for ((k, v) in roomSeps) j.put(k, v)
        prefs.edit().putString("roomSeps", j.toString()).apply()
    }

    /** Monte (delta = -1) ou descend (+1) une pièce dans la liste. */
    fun moveRoom(id: String, delta: Int) {
        val ids = groups().map { it.first.id }.filter { it.isNotEmpty() }.toMutableList()
        val i = ids.indexOf(id)
        val j = i + delta
        if (i < 0 || j < 0 || j >= ids.size) return
        ids[i] = ids[j]
        ids[j] = id
        roomOrder = ids
        prefs.edit().putString("roomOrder", ids.joinToString(",")).apply()
    }

    /** Coche / décoche des lampes qui dansent ; celles qu'on vient de cocher s'allument brièvement. */
    fun selectLamps(changed: List<Lamp>, checked: Boolean) {
        val ids = changed.map { it.id }.toSet()
        val next = if (checked) lampIds + ids else lampIds - ids
        // Résumé affiché en haut de la scène : pièces complètes + nombre de lampes
        val full = groups().filter { (_, m) -> m.isNotEmpty() && m.all { it.id in next } }.map { it.first.name }
        val count = if (next.size > 1) "${next.size} lampes" else "${next.size} lampe"
        val label = if (full.isEmpty() || full.size > 2) count else "${full.joinToString(", ")} · $count"
        lampIds = next
        lampsLabel = label
        prefs.edit().putStringSet("lamps", HashSet(next)).putString("lampsLabel", label).apply()
        val br = bridge ?: return
        if (checked && !ShowEngine.playing) io.execute { try { br.flash(changed) } catch (e: Exception) { } }
    }

    /**
     * Mode fluide automatique (une seule fois par installation) : si le pont a une zone de divertissement et qu'on n'a
     * encore rien choisi, on prend la plus grande et on active le mode fluide. En fluide, toutes les lampes reçoivent
     * leur couleur dans le même paquet, 50 fois par seconde : réactions immédiates et simultanées, sans file d'attente.
     * L'utilisateur peut toujours revenir au mode classique dans « Qui danse ? » : on ne le refera pas à sa place.
     */
    private fun autoFluid(br: HueBridge) {
        if (prefs.getBoolean("autoFluidDone", false) || !hasClientKey || streamReady()) return
        val best = try { br.entertainmentAreas().maxByOrNull { it.channels.size } } catch (e: Exception) { return }
        prefs.edit().putBoolean("autoFluidDone", true).apply()
        if (best == null) return
        ui.post {
            chooseArea(best)
            chooseStream(true)
            say("Mode fluide activé sur la zone « ${best.name} » : réactions immédiates.")
        }
    }

    fun chooseStream(b: Boolean) {
        stream = b
        prefs.edit().putBoolean("stream", b).apply()
        if (b && areas == null) loadAreas()
    }

    fun loadAreas() {
        val br = bridge ?: return
        io.execute {
            try {
                val a = br.entertainmentAreas()
                ui.post { areas = a }
            } catch (e: Exception) {
                ui.post { areas = emptyList(); say("Impossible de lire les zones : ${e.message ?: "erreur"}") }
            }
        }
    }

    fun chooseArea(a: EntArea) {
        areaId = a.id
        areaName = a.name
        prefs.edit().putString("areaId", a.id).putString("areaName", a.name).apply()
    }

    // ------------------------------------------------------------------ page Maison (lumières à la main)

    private val lastSend = HashMap<String, Long>()

    /**
     * Envoie un ordre à une pièce ("g") ou une lampe ("l").
     * Pendant qu'on fait glisser une barre, on n'envoie qu'un ordre toutes les 150 ms
     * (le pont sature au-delà de ~10 ordres par seconde) ; force = true pour l'ordre final.
     */
    fun send(kind: String, id: String, action: JSONObject, force: Boolean = true, gap: Long = 150) {
        val br = bridge ?: return
        val key = kind + id
        val now = System.currentTimeMillis()
        if (!force && now - (lastSend[key] ?: 0L) < gap) return
        lastSend[key] = now
        io.execute {
            try { if (kind == "l") br.setState(id, action) else br.setGroup(id, action) } catch (e: Exception) { }
        }
    }

    /**
     * Après un ordre donné à UNE lampe, l'interrupteur de sa pièce doit suivre :
     * une pièce est "allumée" dès qu'une de ses lampes l'est.
     */
    private fun refreshRooms() {
        for (r in rooms) on["g${r.id}"] = r.lights.any { on["l$it"] == true }
    }

    fun switch(kind: String, id: String, value: Boolean, members: List<Lamp> = emptyList()) {
        // Éteindre une pièce arrête aussi son animation (sinon le téléphone la rallumerait à l'étape suivante)
        if (kind == "g" && !value) { stopLoop(id); animating.remove(id) }
        on[kind + id] = value
        for (m in members) on["l${m.id}"] = value
        if (kind == "l") refreshRooms()
        send(kind, id, JSONObject().put("on", value))
    }

    fun dim(kind: String, id: String, value: Int, done: Boolean, members: List<Lamp> = emptyList()) {
        val v = value.coerceIn(1, 254)
        bri[kind + id] = v
        on[kind + id] = true
        for (m in members) { on["l${m.id}"] = true; bri["l${m.id}"] = v }
        if (kind == "l") refreshRooms()
        send(kind, id, JSONObject().put("on", true).put("bri", v), force = done)
    }

    /** Pastille de couleur ou de blanc. */
    fun tint(kind: String, id: String, action: JSONObject, members: List<Lamp> = emptyList()) {
        on[kind + id] = true
        for (m in members) on["l${m.id}"] = true
        if (kind == "l") refreshRooms()
        send(kind, id, JSONObject(action.toString()).put("on", true).put("transitiontime", 4))
    }

    /**
     * Le sélecteur de couleur : donne une couleur (ou un blanc) à des lampes.
     *  - room + all = true : toutes les lampes de la pièce → UN seul ordre à la pièce (plus fluide)
     *  - sinon : un ordre par lampe, espacés pour ne pas saturer le pont (~10 ordres par seconde au total)
     * done = false pendant qu'on fait glisser le doigt sur la roue, true au relâchement.
     */
    fun paint(room: Room, targets: List<Lamp>, all: Boolean, look: Look, done: Boolean) {
        val action = JSONObject().put("on", true).put("transitiontime", 2)
        if (look.white) action.put("ct", look.ct.coerceIn(153, 500))
        else action.put("hue", (look.hue / 360f * 65535f).toInt().coerceIn(0, 65535)).put("sat", (look.sat * 254).toInt().coerceIn(0, 254))
        // Une lampe "blanc seulement" ne peut pas prendre une couleur : elle garde son blanc
        animating.remove(room.id)   // une couleur choisie à la main prend la place de l'animation
        stopLoop(room.id)
        val able = targets.filter { it.reachable && (look.white || it.color) }
        for (l in able) { looks[l.id] = look; on["l${l.id}"] = true }
        refreshRooms()
        if (all && room.id.isNotEmpty()) {
            on["g${room.id}"] = true
            send("g", room.id, action, force = done, gap = 350)
        } else {
            for (l in able) send("l", l.id, JSONObject(action.toString()), force = done, gap = 110L * able.size.coerceAtLeast(1))
        }
    }

    /**
     * Joue une scène du pont pour sa pièce, puis relit les lampes pour afficher leurs nouvelles couleurs.
     * dynamic = true : le pont fait ensuite varier lentement les couleurs de la scène entre les lampes.
     */
    fun recallScene(sc: HueScene, dynamic: Boolean = false) {
        val br = bridge ?: return
        on["g${sc.group}"] = true
        val rid = sc.rid
        stopLoop(sc.group)
        if (dynamic && rid != null) {
            animating[sc.group] = rid to sc.name
            io.execute {
                try { br.recallSceneV2(rid, dynamic = true) } catch (e: Exception) {
                    // Scène sans palette (ou pont trop ancien) : on la joue figée
                    try { br.setGroup(sc.group, JSONObject().put("scene", sc.id)) } catch (x: Exception) { }
                    ui.post { animating.remove(sc.group); say("Cette scène ne s'anime pas : je l'ai mise figée.") }
                }
            }
        } else {
            animating.remove(sc.group)
            send("g", sc.group, JSONObject().put("scene", sc.id))
        }
        reloadSoon()
    }

    /** Pièces dont l'animation est menée par le TÉLÉPHONE (le pont n'ayant pas voulu l'animer lui-même). */
    val phoneAnimated = mutableStateMapOf<String, Boolean>()
    /** Les boucles d'animation menées par le téléphone : numéro de pièce → la tâche qui se relance toute seule. */
    private val loops = HashMap<String, Runnable>()
    private val loopSpeed = HashMap<String, Double>()
    /** Dernière animation lancée dans chaque pièce (pour pouvoir la confier au téléphone après coup). */
    private val lastAnim = HashMap<String, Pair<Palette, Double>>()

    /**
     * Lance une animation dans une pièce : les lampes passent d'une couleur de la palette à l'autre.
     *
     * 1) On demande au PONT de s'en charger (une scène « Animation : … » y est enregistrée et jouée en
     *    mode animé) : dans ce cas elle continue téléphone éteint.
     * 2) On VÉRIFIE ensuite que le pont anime vraiment les lampes. Sinon, c'est le téléphone qui prend le
     *    relais : il envoie lui-même les couleurs, tant que l'appli reste ouverte.
     * speed : 0 = très lent … 1 = rapide.
     */
    fun playAnimation(room: Room, members: List<Lamp>, name: String, palette: Palette, speed: Double = 0.3) {
        val br = bridge ?: return
        val info = v2
        val roomRid = info?.roomRid?.get(room.id)
        // TOUTES les lampes de la pièce, même injoignables : le pont refuse une scène qui n'en vise qu'une partie
        val lights = info?.roomLights?.get(room.id).orEmpty()
        if (roomRid == null || lights.isEmpty()) return say("Animation impossible ici : le pont n'a pas donné les informations de la pièce.")
        val colors = palette.hues.indices.map { android.graphics.Color.HSVToColor(floatArrayOf(palette.hues[it].toFloat(), palette.sats[it] / 254f, 1f)) }
        // On garde la luminosité de la pièce si elle est allumée, sinon 70 %
        val level = if (on["g${room.id}"] == true) (bri["g${room.id}"] ?: 178) * 100 / 254 else 70
        stopLoop(room.id)
        lastAnim[room.id] = palette to speed
        animBusy = true
        io.execute {
            try {
                val rid = br.playAnimation(roomRid, name, lights, colors, level, speed)
                // Le pont met un instant à démarrer : on lui laisse 1,5 s avant de vérifier
                Thread.sleep(1500)
                val moving = try { br.dynamicCount(lights.map { it.first }.toSet()) } catch (e: Exception) { -1 }
                ui.post {
                    animBusy = false
                    animating[room.id] = rid to name
                    on["g${room.id}"] = true
                    for (l in members) if (l.reachable) on["l${l.id}"] = true
                    if (moving == 0) {
                        // Le pont a bien enregistré la scène mais n'anime aucune lampe : le téléphone prend le relais
                        startLoop(room, members, palette, speed)
                        say("Le pont n'anime pas ces lampes : le téléphone s'en charge (tant que l'appli reste ouverte).")
                    } else {
                        say(if (moving > 0) "Animation lancée par le pont sur $moving lampe(s)." else "Animation lancée.")
                    }
                    reloadSoon()
                }
            } catch (e: Exception) {
                ui.post { animBusy = false; say("Le pont a refusé l'animation : ${e.message ?: "erreur"}") }
            }
        }
    }

    /** Durée d'une étape de l'animation menée par le téléphone : de 20 s (très lent) à 1,5 s (rapide). */
    private fun stepMs(speed: Double): Long {
        val slow = 1.0 - speed.coerceIn(0.0, 1.0)
        return (1500 + 18500 * slow * slow).toLong()
    }

    /**
     * L'animation menée par le téléphone : à chaque étape, chaque lampe couleur reçoit la couleur suivante
     * de la palette, avec un fondu qui dure presque toute l'étape (les lampes ne s'arrêtent donc jamais de glisser).
     */
    private fun startLoop(room: Room, members: List<Lamp>, palette: Palette, speed: Double) {
        stopLoop(room.id)
        val lamps = members.filter { it.reachable && it.color }
        if (lamps.isEmpty()) return
        loopSpeed[room.id] = speed
        phoneAnimated[room.id] = true
        var step = 0
        val task = object : Runnable {
            override fun run() {
                if (loops[room.id] !== this) return   // arrêtée ou remplacée entre-temps
                val period = stepMs(loopSpeed[room.id] ?: speed)
                lamps.forEachIndexed { i, l ->
                    val k = (i + step) % palette.hues.size
                    looks[l.id] = Look(false, palette.hues[k].toFloat(), palette.sats[k] / 254f, 366)
                    send("l", l.id, JSONObject().put("on", true)
                        .put("hue", palette.hues[k] * 65535 / 360).put("sat", palette.sats[k])
                        .put("transitiontime", (period * 9 / 1000).toInt().coerceAtLeast(4)))   // dixièmes de seconde, 90 % de l'étape
                }
                step++
                ui.postDelayed(this, period)
            }
        }
        loops[room.id] = task
        task.run()
    }

    private fun stopLoop(roomId: String) {
        loops.remove(roomId)?.let { ui.removeCallbacks(it) }
        loopSpeed.remove(roomId)
        phoneAnimated.remove(roomId)
    }

    /**
     * Confie au téléphone l'animation que le pont mène (utile si le pont l'anime trop discrètement) :
     * on fige la scène du pont, puis le téléphone envoie lui-même les couleurs.
     */
    fun animateByPhone(room: Room, members: List<Lamp>) {
        val br = bridge ?: return
        val (palette, speed) = lastAnim[room.id] ?: return
        val rid = animating[room.id]?.first ?: return
        io.execute {
            try { br.freezeScene(rid) } catch (e: Exception) { }
            ui.post { startLoop(room, members, palette, loopSpeed[room.id] ?: speed) }
        }
    }

    /** Le curseur de vitesse : s'applique tout de suite à l'animation en cours de la pièce. */
    fun setAnimSpeed(room: Room, speed: Double) {
        val br = bridge ?: return
        lastAnim[room.id]?.let { lastAnim[room.id] = it.first to speed }
        val rid = animating[room.id]?.first ?: return
        if (phoneAnimated[room.id] == true) {
            loopSpeed[room.id] = speed   // prise en compte à l'étape suivante
        } else {
            io.execute { try { br.setSceneSpeed(rid, speed) } catch (e: Exception) { } }
        }
    }

    /** Arrête l'animation d'une pièce : les lampes gardent la couleur du moment. */
    fun stopAnimation(room: Room) {
        val br = bridge ?: return
        val byPhone = phoneAnimated[room.id] == true
        stopLoop(room.id)
        val rid = animating.remove(room.id)?.first ?: return
        if (!byPhone) io.execute { try { br.freezeScene(rid) } catch (e: Exception) { } }
        reloadSoon()
    }

    /** ✨ Demande à Claude les couleurs d'une animation (« ambiance Noël »), puis la lance dans la pièce. */
    fun aiAnimation(room: Room, members: List<Lamp>, text: String) {
        val key = Ai.key(app)
        if (key.isBlank() || text.isBlank()) return
        animBusy = true
        Thread {
            try {
                val r = Ai.animation(key, text)
                ui.post {
                    val p = r.palette
                    if (p == null) { animBusy = false; say(r.message) }
                    else {
                        say(r.message)
                        // L'animation inventée devient une tuile (en tête), qu'on pourra relancer ou supprimer
                        val kept = Palette(p.name.removePrefix("✨ ").take(18), p.hues, p.sats)
                        storeAnimations(listOf(kept) + animations.filter { it.name != kept.name })
                        playAnimation(room, members, kept.name, kept)
                    }
                }
            } catch (e: Exception) {
                ui.post { animBusy = false; say(e.message ?: "L'IA n'a pas répondu.") }
            }
        }.start()
    }

    // ------------------------------------------------------------------ scènes et animations : ordre, suppression

    /** Les scènes d'une pièce, dans l'ordre choisi (celles jamais déplacées suivent, par ordre alphabétique). */
    fun scenesOf(group: String): List<HueScene> {
        val rank = sceneOrder.withIndex().associate { it.value to it.index }
        return scenes.filter { it.group == group }.sortedBy { rank[it.id] ?: Int.MAX_VALUE }
    }

    fun moveScene(sc: HueScene, delta: Int) {
        val ids = scenesOf(sc.group).map { it.id }.toMutableList()
        val i = ids.indexOf(sc.id)
        val j = i + delta
        if (i < 0 || j < 0 || j >= ids.size) return
        ids[i] = ids[j]
        ids[j] = sc.id
        // On garde l'ordre des autres pièces, et on remplace celui de cette pièce
        val others = sceneOrder.filter { id -> scenes.none { it.id == id && it.group == sc.group } }
        sceneOrder = others + ids
        prefs.edit().putString("sceneOrder", sceneOrder.joinToString(",")).apply()
    }

    /** Renomme une scène dans le pont (le nouveau nom apparaît aussi dans l'appli Philips Hue). */
    fun renameScene(sc: HueScene, name: String) {
        val br = bridge ?: return
        val n = name.trim().take(32)
        if (n.isEmpty() || n == sc.name) return
        scenes = scenes.map { if (it.id == sc.id) it.copy(name = n) else it }
        io.execute {
            try { br.renameScene(sc.id, n) } catch (e: Exception) { ui.post { say("Renommage refusé : ${e.message ?: "erreur"}"); extrasAt = 0L; loadLights() } }
        }
    }

    /** Supprime une scène DU PONT (elle disparaît aussi de l'appli Philips Hue). */
    fun deleteScene(sc: HueScene) {
        val br = bridge ?: return
        scenes = scenes.filter { it.id != sc.id }
        io.execute {
            try { br.deleteScene(sc.id) } catch (e: Exception) { ui.post { say("Suppression refusée : ${e.message ?: "erreur"}"); extrasAt = 0L; loadLights() } }
        }
    }

    /** Les animations d'origine : des assortiments de l'appli qui s'y prêtent (retrouvés par leur nom). */
    private fun defaultAnimations(): List<Palette> =
        listOf("Noël", "Feu", "Coucher de soleil", "Océan", "Forêt", "Bonbon", "Tropical", "Néon")
            .mapNotNull { n -> Palettes.all.firstOrNull { it.name == n } }

    private fun loadAnimations(): List<Palette> {
        val txt = prefs.getString("animations", null) ?: return defaultAnimations()
        return runCatching {
            val arr = JSONArray(txt)
            (0 until arr.length()).map { i ->
                val j = arr.getJSONObject(i)
                val h = j.getJSONArray("hues")
                val sa = j.getJSONArray("sats")
                Palette(j.getString("name"), IntArray(h.length()) { h.getInt(it) }, IntArray(sa.length()) { sa.getInt(it) })
            }
        }.getOrDefault(defaultAnimations())
    }

    private fun storeAnimations(list: List<Palette>) {
        animations = list
        val arr = JSONArray()
        for (p in list) arr.put(JSONObject().put("name", p.name).put("hues", JSONArray(p.hues.toList())).put("sats", JSONArray(p.sats.toList())))
        prefs.edit().putString("animations", arr.toString()).apply()
    }

    fun moveAnimation(p: Palette, delta: Int) {
        val list = animations.toMutableList()
        val i = list.indexOf(p)
        val j = i + delta
        if (i < 0 || j < 0 || j >= list.size) return
        list[i] = list[j]
        list[j] = p
        storeAnimations(list)
    }

    fun deleteAnimation(p: Palette) = storeAnimations(animations.filter { it !== p })

    fun resetAnimations() = storeAnimations(defaultAnimations())

    // ------------------------------------------------------------------ accessoires : pièce, boutons

    /** Range un accessoire dans une pièce. */
    fun moveAccessory(a: Accessory, toGroup: String) {
        val br = bridge ?: return
        val info = v2
        val to = info?.roomRid?.get(toGroup) ?: return say("Le pont n'a pas donné les informations de cette pièce.")
        val from = a.group?.let { info?.roomRid?.get(it) }
        accessories = accessories.map { if (it.rid == a.rid) it.copy(group = toGroup) else it }
        io.execute {
            try { br.moveAccessory(a.rid, from, to) } catch (e: Exception) {
                ui.post { say("Rangement refusé : ${e.message ?: "erreur"}"); extrasAt = 0L; loadLights() }
            }
        }
    }

    private fun storeSwitches(map: Map<String, SwitchConfig>) {
        switches = map
        val j = JSONObject()
        for ((k, c) in map) j.put(k, JSONObject().put("group", c.group).put("on", c.onAction).put("off", c.offAction).put("behaviors", JSONArray(c.behaviors)))
        prefs.edit().putString("switches", j.toString()).apply()
    }

    /**
     * Enregistre dans le pont ce que font les boutons d'un interrupteur. Le réglage fait dans l'appli
     * Philips Hue est mis en pause (pas effacé) : « Rendre la main » le rétablit.
     */
    fun applySwitch(a: Accessory, cfg: SwitchConfig) {
        val br = bridge ?: return
        switchBusy = true
        // Les réglages Philips déjà mis en pause lors d'un enregistrement précédent restent à réactiver plus tard
        val previous = switches[a.rid]?.behaviors.orEmpty()
        io.execute {
            try {
                val paused = br.applySwitch(a, cfg.copy(behaviors = previous))
                ui.post {
                    switchBusy = false
                    storeSwitches(switches + (a.rid to cfg.copy(behaviors = paused)))
                    say("Interrupteur réglé. Essaie ses boutons.")
                }
            } catch (e: Exception) {
                ui.post { switchBusy = false; say("Le pont a refusé : ${e.message ?: "erreur"}") }
            }
        }
    }

    /** Rend la main à l'appli Philips Hue pour cet interrupteur. */
    fun releaseSwitch(a: Accessory) {
        val br = bridge ?: return
        val cfg = switches[a.rid] ?: return
        storeSwitches(switches - a.rid)
        io.execute { try { br.releaseSwitch(a, cfg.behaviors) } catch (e: Exception) { } }
        say("L'interrupteur reprend son réglage de l'appli Philips Hue.")
    }

    fun renameAccessory(a: Accessory, name: String) {
        val br = bridge ?: return
        val n = name.trim().take(32)
        if (n.isEmpty() || n == a.name) return
        accessories = accessories.map { if (it.rid == a.rid) it.copy(name = n) else it }
        io.execute {
            try { br.renameAccessory(a.rid, n) } catch (e: Exception) { ui.post { say("Renommage refusé : ${e.message ?: "erreur"}"); loadLights() } }
        }
    }

    /** Lance (ou arrête, avec "no_effect") un effet spécial sur une lampe. */
    fun setEffect(l: Lamp, effect: String) {
        val br = bridge ?: return
        val f = fx[l.id] ?: return
        fx = fx + (l.id to f.copy(current = effect))
        if (effect != "no_effect") { on["l${l.id}"] = true; refreshRooms() }
        io.execute {
            try { br.setEffect(f, effect) } catch (e: Exception) { ui.post { say("La lampe a refusé cet effet.") } }
        }
        extrasAt = 0L   // l'effet en cours a changé : à relire au prochain passage
        reloadSoon()
    }

    fun renameLamp(l: Lamp, name: String) {
        val br = bridge ?: return
        val n = name.trim().take(32)
        if (n.isEmpty() || n == l.name) return
        lamps = lamps?.map { if (it.id == l.id) it.copy(name = n) else it }   // affiché tout de suite
        io.execute {
            try { br.renameLamp(l.id, n) } catch (e: Exception) { ui.post { say("Renommage refusé : ${e.message ?: "erreur"}"); loadLights() } }
        }
    }

    fun renameRoom(r: Room, name: String) {
        val br = bridge ?: return
        val n = name.trim().take(32)
        if (n.isEmpty() || n == r.name || r.id.isEmpty()) return
        rooms = rooms.map { if (it.id == r.id) it.copy(name = n) else it }
        io.execute {
            try { br.renameRoom(r.id, n) } catch (e: Exception) { ui.post { say("Renommage refusé : ${e.message ?: "erreur"}"); loadLights() } }
        }
    }

    /**
     * Change une lampe de pièce : on l'ajoute à la nouvelle pièce, puis on la retire de l'ancienne
     * (dans cet ordre : si quelque chose échoue, la lampe ne se retrouve pas sans pièce).
     */
    fun moveLamp(l: Lamp, to: Room) {
        val br = bridge ?: return
        val from = rooms.firstOrNull { l.id in it.lights }
        if (from?.id == to.id) return
        // Affichage immédiat
        rooms = rooms.map {
            when (it.id) {
                to.id -> it.copy(lights = it.lights + l.id)
                from?.id -> it.copy(lights = it.lights - l.id)
                else -> it
            }
        }
        io.execute {
            try {
                br.setRoomLights(to.id, to.lights + l.id)
                // Le pont retire souvent tout seul la lampe de son ancienne pièce ; on s'en assure
                if (from != null) try { br.setRoomLights(from.id, from.lights - l.id) } catch (e: Exception) { }
                ui.post { say("« ${l.name} » est maintenant dans ${to.name}."); loadLights() }
            } catch (e: Exception) {
                ui.post { say("Déplacement refusé : ${e.message ?: "erreur"}"); loadLights() }
            }
        }
    }

    /** "0" = le groupe de toutes les lampes de la maison. */
    fun allOff() {
        for (id in loops.keys.toList()) stopLoop(id)
        animating.clear()
        for (k in on.keys.toList()) on[k] = false
        send("g", "0", JSONObject().put("on", false))
    }

    fun allCream() {
        for (k in on.keys.toList()) on[k] = true
        for (k in bri.keys.toList()) bri[k] = 76
        send("g", "0", JSONObject().put("on", true).put("ct", 400).put("bri", 76).put("transitiontime", 10))
    }

    // ------------------------------------------------------------------ Programmation (automatismes)

    /** Nom de la pièce d'un automatisme ("0" = toute la maison). */
    fun roomName(group: String): String =
        if (group == "0") "Toute la maison" else rooms.firstOrNull { it.id == group }?.name ?: "Pièce $group"

    /** Relit les automatismes enregistrés dans le pont. */
    fun loadAutos() {
        val br = bridge ?: return
        io.execute {
            try {
                val list = Autos.parse(br.schedules())
                ui.post { autos = list; autoError = null }
            } catch (e: Exception) {
                ui.post { autoError = "Impossible de lire les automatismes : ${e.message ?: "le pont ne répond pas"}" }
            }
        }
    }

    /**
     * Enregistre un automatisme dans le pont : on crée ses nouveaux programmes, PUIS on supprime
     * les anciens (dans cet ordre : si la création échoue, l'ancien réglage reste en place).
     */
    fun saveAuto(a: Auto) {
        val br = bridge ?: return
        val user = br.user ?: return
        val name = roomName(a.group)
        autoBusy = true
        io.execute {
            val created = ArrayList<String>()
            try {
                for (s in Autos.schedules(a, user, name)) created.add(br.createSchedule(s))
                for (old in a.scheduleIds) try { br.deleteSchedule(old) } catch (e: Exception) { }
                val list = Autos.parse(br.schedules())
                ui.post {
                    autos = list
                    autoBusy = false
                    editingAuto = null
                    say("Enregistré dans le pont : ${a.title.lowercase()} à ${a.time}.")
                }
            } catch (e: Exception) {
                // On ne laisse pas un automatisme à moitié créé
                for (id in created) try { br.deleteSchedule(id) } catch (x: Exception) { }
                ui.post { autoBusy = false; say("Le pont a refusé : ${e.message ?: "erreur"}") }
            }
        }
    }

    fun deleteAuto(a: Auto) {
        val br = bridge ?: return
        autos = autos?.filter { it.id != a.id }
        editingAuto = null
        io.execute {
            for (id in a.scheduleIds) try { br.deleteSchedule(id) } catch (e: Exception) { }
            ui.post { loadAutos() }
        }
    }

    /** Interrupteur d'un automatisme : on le met en pause sans le perdre. */
    fun enableAuto(a: Auto, value: Boolean) {
        val br = bridge ?: return
        autos = autos?.map { if (it.id == a.id) it.copy(enabled = value) else it }
        io.execute {
            try {
                for (id in a.scheduleIds) br.setScheduleEnabled(id, value)
            } catch (e: Exception) {
                ui.post { say("Le pont ne répond pas."); loadAutos() }
            }
        }
    }

    /**
     * « Essayer » : joue tout de suite l'automatisme en accéléré (8 s au lieu de plusieurs minutes),
     * pour voir la teinte et la luminosité sans attendre demain matin.
     */
    fun tryAuto(a: Auto) {
        val br = bridge ?: return
        val ct = Autos.TINTS.getOrElse(a.tint) { Autos.TINTS[1] }.second
        val target = (1 + a.bri.coerceIn(1, 100) * 253 / 100).coerceIn(1, 254)
        io.execute {
            try {
                if (a.kind == AutoKind.OFF) {
                    br.setGroup(a.group, JSONObject().put("on", false).put("transitiontime", if (a.fade > 0) 80 else 4))
                } else if (a.fade > 0) {
                    br.setGroup(a.group, JSONObject().put("on", true).put("bri", 1).put("ct", ct).put("transitiontime", 0))
                    Thread.sleep(600)
                    br.setGroup(a.group, JSONObject().put("on", true).put("bri", target).put("ct", ct).put("transitiontime", 80))
                } else {
                    br.setGroup(a.group, JSONObject().put("on", true).put("bri", target).put("ct", ct).put("transitiontime", 10))
                }
            } catch (e: Exception) {
                ui.post { say("Le pont ne répond pas.") }
            }
        }
        say(if (a.fade > 0) "Essai en accéléré : 8 secondes au lieu de ${a.fade} min." else "Essai lancé.")
    }

    // ------------------------------------------------------------------ IA (discrète)

    fun saveKey(k: String) {
        prefs.edit().putString("claudeKey", k.trim()).apply()
        hasKey = k.isNotBlank()
    }

    fun clearAiMessage() { aiMessage = null }

    /** Envoie la demande (« soirée tropicale », « plus calme »…) à Claude et applique sa réponse. */
    fun runAi(text: String) {
        val key = Ai.key(app)
        if (key.isBlank() || text.isBlank()) return
        aiBusy = true
        aiMessage = null
        val state = "effet ${mode.name}, palette « ${palette().name} », luminosité $lo-$hi %, " +
            "sensibilité $sens %, tempo " + when (tempoMul) { -1 -> "half"; 1 -> "double"; else -> "normal" }
        Thread {
            try {
                val r = Ai.request(key, text, state)
                ui.post {
                    Ai.apply(app, r)
                    // L'IA a écrit dans les préférences et dans le moteur : on relit pour l'affichage
                    r.palette?.let { extraPalette = it; paletteIdx = -1 }
                    if (r.mode != null && !autoChain) mode = r.mode
                    lo = prefs.getInt("min", lo)
                    hi = prefs.getInt("bri", hi)
                    sens = prefs.getInt("sens", sens)
                    tempoMul = prefs.getInt("tempoMul", tempoMul)
                    aiBusy = false
                    aiMessage = r.message
                    r.palette?.let { previewPalette(it) }
                }
            } catch (e: Exception) {
                ui.post { aiBusy = false; aiMessage = e.message ?: "L'IA n'a pas répondu." }
            }
        }.start()
    }
}
