package com.svaug.huemusique

import android.graphics.Color
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/** Les effets proposés. */
enum class Mode(val label: String, val short: String, val info: String) {
    PULSE("Pulsation", "Change de couleur et flashe à chaque battement.",
        "À chaque battement, les lampes changent de couleur et flashent. Entre deux, elles suivent le volume."),
    RAINBOW("Arc-en-ciel", "Les couleurs défilent en fondu, plus vite quand ça monte.",
        "Les couleurs de la palette défilent en fondu, plus vite quand la musique est forte ; les battements font des sauts. (Avec la palette Fête = tout l'arc-en-ciel.)"),
    AMBIANCE("Douce", "Transitions lentes et douces, idéal pour un dîner.",
        "Transitions lentes : les basses donnent les premières couleurs de la palette, les aigus les dernières. Idéal pour un dîner."),
    STROBE("Strobo", "Flashs blancs calés sur le tempo. À éviter si quelqu'un est sensible aux flashs.",
        "Flashs blancs plein pot calés sur le tempo (4 flashs par temps en mode fluide), noir entre deux. ⚠️ À éviter avec des personnes sensibles aux flashs."),
    EXPLOSION("Explosion", "Calme et tamisé… puis tout part d'un coup au drop.",
        "Lumière calme et tamisée… puis quand la musique part d'un coup (le « drop »), tout s'allume en grand et les couleurs s'emballent pendant quelques secondes."),
}

/**
 * Une palette = des teintes en degrés (0 rouge, 60 jaune, 120 vert, 240 bleu, 300 rose)
 * et, pour chacune, une saturation (254 = couleur vive, 100 = pastel, 0 = blanc).
 */
class Palette(
    val name: String,
    val hues: IntArray,
    val sats: IntArray = IntArray(hues.size) { 254 },
    val mono: Boolean = false,
)

object Palettes {
    /**
     * Palette d'une seule couleur : la même teinte, légèrement décalée (±8°),
     * en version vive / pastel pour que ça bouge quand même.
     */
    private fun mono(name: String, h: Int) = Palette(
        name,
        intArrayOf(h, (h + 352) % 360, h, (h + 8) % 360, h),
        intArrayOf(254, 170, 254, 110, 210),
        mono = true,
    )

    // ⚠️ L'ordre compte : l'appli enregistre le NUMÉRO de la palette choisie.
    // Toujours ajouter les nouvelles palettes à la fin.
    val all = listOf(
        // --- Multicolores (en Pulsation, on passe de l'une à la suivante à chaque battement)
        Palette("Fête", intArrayOf(0, 30, 55, 120, 180, 220, 275, 320)),
        Palette("Noël", intArrayOf(0, 120, 45, 0, 140, 40)),
        Palette("Feu", intArrayOf(0, 15, 30, 45, 340)),
        Palette("Coucher de soleil", intArrayOf(20, 35, 345, 320, 280)),
        Palette("Océan", intArrayOf(180, 195, 210, 235, 265)),
        Palette("Forêt", intArrayOf(90, 120, 150, 60, 170)),
        Palette("Néon", intArrayOf(310, 140, 185, 60, 270)),
        Palette("Disco", intArrayOf(310, 285, 255, 220, 190)),
        Palette("Bonbon", intArrayOf(330, 160, 270, 50, 195)),
        Palette("Tropical", intArrayOf(165, 30, 330, 55, 195)),
        Palette("Club (rouge et bleu)", intArrayOf(0, 240, 0, 230, 350, 250)),
        Palette("SV (teal)", intArrayOf(175, 165, 190, 150, 200)),
        // --- Une seule couleur
        mono("Rouge", 0),
        mono("Orange", 25),
        mono("Or", 45),
        mono("Vert", 120),
        mono("Turquoise", 172),
        mono("Bleu", 230),
        mono("Violet", 275),
        mono("Rose", 320),
        Palette("Blanc (chaud à pur)", intArrayOf(35, 35, 35, 30, 35), intArrayOf(0, 70, 0, 130, 35), mono = true),
    )
}

/**
 * Mode DJ : ce que l'utilisateur fait avec ses doigts sur l'écran DJ.
 * Ces commandes passent PAR-DESSUS l'effet musical en cours.
 */
object Dj {
    @Volatile var touching = false   // doigt posé sur le pad de couleurs
    @Volatile var hue = 0f           // couleur choisie au doigt (degrés)
    @Volatile var level = 1f         // luminosité choisie au doigt (0..1)
    // Deuxième doigt sur le pad : une lampe sur deux prend SA couleur (deux couleurs en même temps)
    @Volatile var touching2 = false
    @Volatile var hue2 = 0f
    @Volatile var level2 = 1f
    @Volatile var flash = false      // touche Flash maintenue
    @Volatile var strobe = false     // touche Strobo maintenue
    @Volatile var black = false      // touche Noir maintenue
    @Volatile var wave = false       // touche Vague maintenue
    @Volatile var rainbow = false    // touche Arc-en-ciel : chaque lampe une teinte, et ça tourne
    @Volatile var storm = false      // touche Éclairs : noir, avec des éclairs blancs au hasard
    @Volatile var heart = false      // touche Cœur : double pulsation rouge, comme un battement de cœur
    @Volatile var siren = false      // touche Sirène : rouge / bleu qui s'échangent
    @Volatile var lockHue = -1f      // couleur verrouillée par une pastille (-1 = aucune)
    /**
     * Lampes jouées « en solo » au clavier : un bit par lampe (bit 0 = 1re lampe, bit 1 = 2e…).
     * 0 = pas de solo. Sinon, seules les lampes dont le bit est à 1 restent allumées, les autres passent au noir.
     */
    @Volatile var solo = 0
    /**
     * Couleur(s) tenue(s) au clavier (-1 = aucune) : les lampes prennent cette teinte mais GARDENT le rythme de la musique
     * (leur luminosité continue de danser). keyHue2 = seconde couleur, donnée à une lampe sur deux.
     */
    @Volatile var keyHue = -1f
    @Volatile var keyHue2 = -1f
    /** Flash de couleur : toutes les lampes à fond dans la teinte hitHue jusqu'à l'instant hitUntil (ms). Appui bref sur une couleur. */
    @Volatile var hitHue = 0f
    @Volatile var hitUntil = 0L
    /** Impact (touche Entrée) : à l'instant impactAt, toutes les lampes claquent ENSEMBLE dans la teinte impactHue, puis retombent. */
    @Volatile var impactHue = 0f
    @Volatile var impactAt = 0L
    /**
     * « Beat » : un coup sec sur UNE lampe. beatAt[i] = instant (ms) du dernier coup donné à la lampe n° i.
     * La lampe monte d'un coup à 100 % (au-delà du réglage de luminosité maximum) puis retombe très vite.
     * Chaque nouvel appui relance le coup : on peut ainsi battre le rythme à la main sur une lampe.
     */
    val beatAt = LongArray(32)
    /**
     * Mode « sans la musique » : la musique est ignorée, les lampes restent en veilleuse dans les couleurs de la palette
     * et seules les commandes DJ (clavier, pad, touches) les font réagir. Pratique pour voir exactement ce que fait chaque touche.
     * (Volontairement pas remis à zéro par reset() : c'est un réglage, pas une touche tenue.)
     */
    @Volatile var manual = false
    /**
     * Lumière figée (barre d'espace) : les lampes gardent exactement la couleur et la luminosité qu'elles avaient
     * au moment de l'appui, la musique n'y change plus rien. Un nouvel appui les relâche. Les autres touches
     * continuent d'agir par-dessus, puis la lumière revient à l'image figée.
     */
    @Volatile var freeze = false
    /** Le téléphone vient d'être secoué : flash blanc jusqu'à cet instant (ms). */
    @Volatile var shakeUntil = 0L

    /**
     * Le moteur vient de démarrer alors qu'une touche « à un coup » (flash de couleur, impact, beat) a été jouée
     * juste avant : on remet son horloge à maintenant, sinon l'effet serait déjà terminé avant d'avoir commencé.
     */
    fun restamp() {
        val now = System.currentTimeMillis()
        if (hitUntil > now - 3000) hitUntil = now + 180
        if (impactAt > now - 3000) impactAt = now
        for (i in beatAt.indices) if (beatAt[i] > now - 3000) beatAt[i] = now
    }

    fun reset() {
        touching = false; touching2 = false; flash = false; strobe = false; black = false; wave = false
        rainbow = false; storm = false; heart = false; siren = false; lockHue = -1f; shakeUntil = 0L; solo = 0
        keyHue = -1f; keyHue2 = -1f; hitUntil = 0L; impactAt = 0L
        beatAt.fill(0L)
    }
}

/**
 * Le "chef d'orchestre" : transforme chaque paquet de son en couleur pour chaque lampe,
 * puis un second fil envoie ces couleurs au pont :
 *  - mode classique : ~10 ordres par seconde au maximum (au-delà, le pont sature)
 *  - mode fluide (stream non null) : 50 images par seconde pour toutes les lampes d'un coup
 */
class LightShow(
    private val bridge: HueBridge,
    private val ids: List<String>,
    private val stream: HueStream? = null,
    /** Numéros des lampes qui ne font que du blanc : elles dansent aussi, mais tamisées (voir whiteLamps). */
    private val whiteIds: Set<String> = emptySet(),
    /**
     * Mode classique : numéro d'un GROUPE du pont qui contient toutes les lampes qui dansent (null = pas de groupe).
     * Un ordre envoyé au groupe part vers toutes ses lampes en même temps : c'est ce qui permet un flash, un noir
     * ou un stroboscope vraiment simultanés, au lieu d'allumer les lampes une par une (10 ordres par seconde).
     */
    private val groupId: String? = null,
) {
    /** Mode fluide : permet des effets beaucoup plus rapides (vrai stroboscope). */
    private val fast = stream != null
    /** Durée de l'« impact » (touche Entrée), en millisecondes. */
    private val IMPACT_MS = 500L
    /** Durée d'un « beat » sur une lampe : un coup sec, donc court. */
    private val BEAT_MS = 260L
    /** Dernier coup déjà pris en compte pour chaque lampe (pour repérer un nouvel appui). */
    private val beatSeen = LongArray(32)
    /**
     * Séance « DJ seul » : la lumière de base de chaque lampe (5 nombres par lampe : teinte, saturation, luminosité,
     * éteinte, température de blanc). Tant qu'aucune commande DJ n'agit, les lampes restent exactement là.
     */
    private var idleBase: IntArray? = null

    /** À appeler avant start() pour une séance « DJ seul ». */
    fun setIdleBase(base: IntArray) {
        synchronized(lock) {
            idleBase = base
            // On considère que les lampes affichent DÉJÀ cette lumière (c'est la leur) : rien ne part vers le pont
            // tant qu'aucune touche n'est jouée. C'est ce qui garantit que « la lumière ne bouge pas » à l'entrée.
            for (i in targets.indices) {
                val t = targets[i]
                t.hue = base[i * 5]; t.sat = base[i * 5 + 1]; t.bri = base[i * 5 + 2]; t.off = base[i * 5 + 3] == 1; t.ct = base[i * 5 + 4]
                t.sentHue = t.hue; t.sentSat = t.sat; t.sentCt = t.ct
                if (t.off) { t.sentOff = true; t.sentBri = -1 } else { t.sentOff = false; t.sentBri = t.bri }
            }
        }
    }

    /**
     * Décalage de numérotation des lampes pour le solo et les beats : 0 pour le chef d'orchestre principal ;
     * pour le second (lampes hors zone en mode fluide), le nombre de lampes du premier. Ainsi la touche « lampe 1 »
     * ne désigne qu'une seule lampe, et les lampes hors zone prennent les numéros suivants.
     */
    var indexOffset = 0

    /** L'image figée (barre d'espace) : teinte, saturation, luminosité et extinction de chaque lampe à l'instant de l'appui. */
    private var frozen: IntArray? = null
    /** Durée d'un battement (ms), donnée par le tempo détecté ou tapé. */
    @Volatile var beatMs = 500L
    /** Appelé si le flux du mode fluide s'interrompt. */
    @Volatile var onStreamError: ((String) -> Unit)? = null

    @Volatile var mode = Mode.PULSE
    /** Changer de palette = toutes les lampes passent en priorité pour un effet immédiat. */
    @Volatile var palette = Palettes.all[0]
        set(v) {
            field = v
            synchronized(lock) { for (t in targets) t.urgent = true }
        }
    /** Luminosités minimale et maximale (1 à 254, l'échelle du pont). */
    @Volatile var minBri = 1
    @Volatile var maxBri = 254
    /** Couleur affichée à l'écran (celle de la 1re lampe). */
    @Volatile var screenColor: Int = Color.parseColor("#3CC2B8")
    /** Couleur de chaque lampe (12 au plus), pour dessiner la scène à l'écran. Noir = lampe éteinte. */
    @Volatile var screenColors: IntArray = IntArray(0)

    // 8 ordres par seconde au lieu de 10 : au-delà, le pont met les ordres en file d'attente et les exécute
    // avec plusieurs secondes de retard (l'« effet mémoire » : les lampes rejouent des ordres périmés).
    companion object { const val REQ_PER_SEC = 8 }
    /** Instant du dernier ordre de groupe : le pont n'en digère qu'environ deux par seconde. */
    private var lastGroupAt = 0L

    /** Ce qu'on VEUT pour une lampe, et ce qu'on lui a vraiment ENVOYÉ en dernier. */
    private class Target {
        var hue = 0          // teinte 0..65535 (échelle Hue)
        var sat = 254        // saturation 0..254
        var bri = 1          // luminosité 1..254
        var tt = 1           // durée de transition, en dixièmes de seconde
        var urgent = false   // un battement vient de tomber : à envoyer en priorité
        var off = false      // noir complet (mode fluide ; en classique = luminosité minimale)
        var white = false    // lampe "blanc seulement" : on lui envoie une température de blanc, pas une couleur
        var ct = 366         // température de blanc voulue (mired : 153 froid … 500 chaud)
        var sentCt = -1
        var sentOff = false  // la lampe a reçu l'ordre de s'éteindre (mode classique) : il faudra la rallumer
        var sentHue = -1
        var sentSat = -1
        var sentBri = -1

        /** Assez différent de ce que la lampe affiche déjà pour valoir une requête ? */
        fun changed(): Boolean {
            if (off) return !sentOff          // on la veut éteinte : à envoyer seulement si ce n'est pas déjà fait
            if (sentBri < 0) return true
            // Seuils larges : les blanches ne doivent pas voler les envois (10 par seconde) aux lampes couleur
            if (white) return abs(bri - sentBri) > 10 || abs(ct - sentCt) > 30
            var dh = abs(hue - sentHue)
            if (dh > 32768) dh = 65536 - dh   // la teinte fait le tour (rouge = 0 = 65535)
            return dh > 400 || abs(bri - sentBri) > 8 || abs(sat - sentSat) > 10
        }

        fun toJson(): JSONObject {
            val j = JSONObject()
            if (off) {
                // Vrai noir : on éteint la lampe (et on note qu'il faudra la rallumer : sentBri = -1)
                j.put("on", false).put("transitiontime", 0)
                sentOff = true; sentBri = -1; urgent = false
                return j
            }
            sentOff = false
            if (sentBri < 0) j.put("on", true)   // on allume seulement au premier envoi (ou après un noir)
            if (white) {
                // Une lampe blanche ne comprend ni teinte ni saturation : luminosité + température de blanc
                j.put("bri", bri).put("ct", ct).put("transitiontime", tt)
                sentBri = bri; sentCt = ct; urgent = false
                return j
            }
            j.put("hue", hue).put("sat", sat).put("bri", bri).put("transitiontime", tt)
            sentHue = hue; sentSat = sat; sentBri = bri; urgent = false
            return j
        }
    }

    /** Un "emplacement" par lampe (classique) ou par canal de la zone (fluide). */
    private val targets = List(stream?.channels?.size ?: ids.size) { i ->
        // En mode classique, on sait quelles lampes sont blanches ; en mode fluide, une zone ne contient que des lampes couleur
        Target().apply { white = stream == null && ids.getOrNull(i) in whiteIds }
    }
    private val lock = Any()
    @Volatile private var running = false
    private var sender: Thread? = null

    // État des effets
    private var colorIdx = 0
    private var beatCount = 0
    private var rainbow = 0f        // position dans la palette (Arc-en-ciel)
    private var level = 0f          // volume lissé (rapide, ~0,1 s)
    private var slowLevel = 0f      // volume lissé (lent, ~0,5 s)
    private var calmLevel = 0f      // volume "de fond" (très lent, ~3 s) pour repérer le drop
    private var flash = 0f          // 1 au battement, puis redescend
    private var ambPos = 0f         // 0 = plutôt basses, 1 = plutôt aigus
    private var burst = 0f          // Explosion : 1 au drop, redescend en ~5 s
    private var lastDrop = 0L
    private var lastBeatAt = 0L     // moment du dernier battement (stroboscope)
    private var lastDjSig = 0       // "signature" des commandes DJ, pour repérer un changement

    fun start() {
        running = true
        val st = stream
        sender = Thread({ if (st != null) streamLoop(st) else sendLoop() }, "hue").apply { start() }
    }

    fun stop() {
        running = false
        sender?.interrupt()
        sender?.join(1000)
        sender = null
    }

    /** Appelé ~43 fois par seconde par l'analyseur audio. */
    fun onFrame(f: AudioFrame) {
        val n = targets.size
        if (n == 0) return
        val now = System.currentTimeMillis()
        level = level * 0.7f + f.level * 0.3f
        slowLevel = slowLevel * 0.95f + f.level * 0.05f
        calmLevel = calmLevel * 0.992f + f.level * 0.008f
        flash = if (f.beat) 1f else flash * 0.85f
        if (f.beat) beatCount++
        val p = palette
        val size = p.hues.size
        if (colorIdx >= size) colorIdx = 0   // on vient peut-être de passer à une palette plus courte

        synchronized(lock) {
            for (t in targets) t.off = false
            when (mode) {
                Mode.PULSE -> {
                    if (f.beat) colorIdx = (colorIdx + 1) % size
                    for (i in 0 until n) {
                        val t = targets[i]
                        // Chaque lampe prend la couleur suivante de la palette : décalées entre elles
                        val k = (colorIdx + i) % size
                        t.hue = degToHue(p.hues[k].toFloat())
                        t.sat = p.sats[k]
                        t.bri = briFrom(max(level * 0.7f, flash))
                        t.tt = if (f.beat) 0 else 2
                        if (f.beat) t.urgent = true
                    }
                }
                Mode.RAINBOW -> {
                    // "rainbow" = position dans la palette (2,5 = à mi-chemin entre la 3e et la 4e couleur)
                    rainbow = (rainbow + 0.01f + level * 0.07f + (if (f.beat) 0.7f else 0f)) % size
                    for (i in 0 until n) {
                        val t = targets[i]
                        // Les lampes sont réparties tout le long de la palette
                        val pos = (rainbow + i.toFloat() * size / n) % size
                        val a = pos.toInt() % size
                        val b2 = (a + 1) % size
                        val k = pos - pos.toInt()      // 0..1 entre les deux couleurs
                        t.hue = degToHue(lerpHue(p.hues[a].toFloat(), p.hues[b2].toFloat(), k))
                        t.sat = (p.sats[a] + (p.sats[b2] - p.sats[a]) * k).roundToInt()
                        t.bri = briFrom(max(level, flash * 0.8f))
                        t.tt = 1
                        if (f.beat) t.urgent = true
                    }
                }
                Mode.AMBIANCE -> {
                    val total = f.bass + f.mid + f.treble + 0.001f
                    val pos = (f.mid * 0.5f + f.treble) / total
                    ambPos = ambPos * 0.97f + pos * 0.03f
                    val base = (ambPos * (size - 1)).roundToInt()
                    for (i in 0 until n) {
                        val t = targets[i]
                        val k = (base + i) % size
                        t.hue = degToHue(p.hues[k].toFloat())
                        t.sat = p.sats[k] * 7 / 8
                        t.bri = briFrom(0.3f + 0.7f * slowLevel)
                        t.tt = 6
                    }
                }
                Mode.STROBE -> {
                    // Flashs calés sur le tempo : 1 par temps en classique (le pont ne suit pas plus vite),
                    // 4 par temps (doubles croches) en mode fluide. Le 1er flash du temps est en couleur.
                    if (f.beat) { colorIdx = (colorIdx + 1) % size; lastBeatAt = now }
                    val period = beatMs.coerceIn(250L, 1500L)
                    val since = now - lastBeatAt
                    val sub = if (fast) period / 4 else period
                    val onMs = if (fast) 35L else 130L
                    val lit = since < period + 60 && (since % sub) < onMs
                    val first = since < sub
                    for (i in 0 until n) {
                        val t = targets[i]
                        t.hue = if (first) degToHue(p.hues[colorIdx].toFloat()) else degToHue(40f)
                        t.sat = if (first) p.sats[colorIdx] else 0      // 0 = blanc
                        t.bri = if (lit) 254 else briFrom(0f)           // plein pot, quel que soit le max
                        t.off = !lit && fast                            // vrai noir en mode fluide
                        t.tt = 0
                        if (f.beat) t.urgent = true
                    }
                }
                Mode.EXPLOSION -> explosion(f, n, p)
            }
            // DJ seul : la musique n'a pas voix au chapitre, chaque lampe repart de sa lumière d'origine
            val ib = idleBase
            if (ib != null) for (i in 0 until n) {
                val t = targets[i]
                t.hue = ib[i * 5]; t.sat = ib[i * 5 + 1]; t.bri = ib[i * 5 + 2]; t.off = ib[i * 5 + 3] == 1; t.ct = ib[i * 5 + 4]; t.tt = 2
            }
            // Lumière figée : au premier passage on photographie l'état des lampes, ensuite on le remet à chaque image
            if (Dj.freeze) {
                val snap = frozen ?: IntArray(n * 4).also { a ->
                    for (i in 0 until n) { val t = targets[i]; a[i * 4] = t.hue; a[i * 4 + 1] = t.sat; a[i * 4 + 2] = t.bri; a[i * 4 + 3] = if (t.off) 1 else 0 }
                    frozen = a
                }
                for (i in 0 until n) {
                    val t = targets[i]
                    t.hue = snap[i * 4]; t.sat = snap[i * 4 + 1]; t.bri = snap[i * 4 + 2]; t.off = snap[i * 4 + 3] == 1; t.tt = 2
                }
            } else frozen = null
            // Mode « sans la musique » : on efface ce que la musique vient de décider et on pose une veilleuse fixe
            // (≈ 6 % de luminosité, couleurs de la palette). Les commandes DJ s'appliquent ensuite par-dessus.
            if (Dj.manual && !Dj.freeze) for (i in 0 until n) {
                val t = targets[i]
                val k = i % size
                t.hue = degToHue(p.hues[k].toFloat()); t.sat = p.sats[k]
                t.bri = 16; t.off = false; t.tt = 2
            }
            applyDj(n, now)
            if (!Dj.manual && !Dj.freeze && ib == null) whiteLamps(n, now)
            val t0 = targets[0]
            screenColor = Color.HSVToColor(
                floatArrayOf(t0.hue * 360f / 65535f, t0.sat / 254f, 0.35f + 0.65f * t0.bri / 254f)
            )
            // Une couleur par lampe : la luminosité de la lampe devient la "valeur" de la couleur
            val out = IntArray(minOf(n, 12))
            for (i in out.indices) {
                val t = targets[i]
                out[i] = when {
                    t.off -> Color.BLACK
                    // Lampe blanche : un blanc chaud, à sa luminosité
                    t.white -> Color.HSVToColor(floatArrayOf(38f, 0.28f, 0.15f + 0.85f * t.bri / 254f))
                    else -> Color.HSVToColor(floatArrayOf(t.hue * 360f / 65535f, t.sat / 254f, 0.15f + 0.85f * t.bri / 254f))
                }
            }
            screenColors = out
        }
    }

    /**
     * Effet Explosion :
     *  - phase calme : lumière tamisée, une seule couleur qui change lentement (tous les 8 battements)
     *  - drop = le volume bondit bien au-dessus du volume "de fond" des 3 dernières secondes
     *    → flash blanc sur toutes les lampes, puis ~5 s de couleurs qui changent à chaque battement
     */
    private fun explosion(f: AudioFrame, n: Int, p: Palette) {
        val size = p.hues.size
        val now = System.currentTimeMillis()
        burst *= 0.995f
        var drop = false
        if (level > 0.55f && level > calmLevel * 1.6f && now - lastDrop > 6000 && burst < 0.3f) {
            drop = true
            burst = 1f
            lastDrop = now
            flash = 1f
        }
        val wild = burst > 0.25f
        if (wild) {
            if (f.beat) colorIdx = (colorIdx + 1) % size
        } else if (f.beat && beatCount % 8 == 0) {
            colorIdx = (colorIdx + 1) % size
        }
        val white = now - lastDrop < 250   // le tout premier instant du drop : flash blanc
        for (i in 0 until n) {
            val t = targets[i]
            if (white) {
                t.hue = degToHue(40f); t.sat = 0; t.bri = briFrom(1f); t.tt = 0; t.urgent = true
            } else if (wild) {
                val k = (colorIdx + i) % size
                t.hue = degToHue(p.hues[k].toFloat())
                t.sat = p.sats[k]
                t.bri = briFrom(max(flash, 0.5f * burst + 0.5f * level))
                t.tt = if (f.beat) 0 else 1
                if (f.beat) t.urgent = true
            } else {
                t.hue = degToHue(p.hues[colorIdx].toFloat())
                t.sat = p.sats[colorIdx] * 3 / 4
                t.bri = briFrom(0.08f + 0.3f * slowLevel)
                t.tt = 8   // fondus lents
            }
            if (drop) t.urgent = true
        }
    }

    /**
     * Les lampes "blanc seulement" participent à la fête sans éblouir : elles restent très tamisées
     * (au plus ~30 % de la plage de luminosité), respirent avec le volume, bougent chacune à son rythme,
     * marquent légèrement les battements, et leur blanc glisse du chaud au plus froid.
     * Les commandes DJ franches (Noir, Flash, Strobo, Éclairs, secousse) gardent la main sur elles.
     */
    private fun whiteLamps(n: Int, now: Long) {
        val d = Dj
        if (d.black || d.flash || d.strobe || d.storm || d.solo != 0 || now < d.shakeUntil) return
        // Flash de couleur et impact : les blanches claquent avec les autres (dans leur blanc), on ne les tamise pas
        if (now < d.hitUntil || now - d.impactAt in 0 until IMPACT_MS) return
        for (i in 0 until n) {
            val t = targets[i]
            if (!t.white) continue
            if (now - d.beatAt[(i + indexOffset) % 32] in 0 until BEAT_MS) continue   // un « beat » en cours sur cette lampe : on le laisse claquer
            // Une vague lente propre à chaque lampe (périodes ~7 s et ~11 s, décalées d'une lampe à l'autre)
            val drift = 0.5f + 0.5f * kotlin.math.sin(now / 1100.0 + i * 2.1).toFloat()
            val slow = 0.5f + 0.5f * kotlin.math.sin(now / 1750.0 + i * 1.3).toFloat()
            val amount = (0.30f * (0.25f + 0.45f * slowLevel + 0.30f * drift) + 0.08f * flash).coerceIn(0f, 0.38f)
            t.bri = briFrom(amount)
            t.ct = (300 + 150 * slow).roundToInt()   // du blanc neutre au blanc très chaud
            t.off = false
            t.tt = 3                                  // fondus doux : pas de saccade sur les blanches
        }
    }

    /** Commandes du mode DJ, appliquées par-dessus l'effet musical (la plus prioritaire d'abord). */
    private fun applyDj(n: Int, now: Long) {
        val d = Dj
        val white = degToHue(40f)
        if (d.lockHue >= 0f) for (t in targets) { t.hue = degToHue(d.lockHue); t.sat = 254 }
        // Couleur tenue au clavier : on impose la teinte, on NE TOUCHE PAS à la luminosité → le rythme continue
        if (d.keyHue >= 0f) for (i in 0 until n) {
            val t = targets[i]
            t.hue = degToHue(if (d.keyHue2 >= 0f && i % 2 == 1) d.keyHue2 else d.keyHue); t.sat = 254
            if (d.manual || idleBase != null) { t.bri = 254; t.tt = 0 }   // sans la musique, pas de rythme à suivre : la couleur tenue est à fond
        }
        // Phase d'un effet qui clignote (strobo, cœur) : chaque bascule compte comme un changement de commande,
        // pour que l'ordre parte tout de suite et, en classique, vers tout le groupe à la fois
        var pulse = false
        when {
            d.black -> for (t in targets) { t.off = true; t.bri = 1; t.tt = 0 }
            // Flash : touche maintenue, ou téléphone secoué
            d.flash || now < d.shakeUntil -> for (t in targets) { t.hue = white; t.sat = 0; t.bri = 254; t.tt = 0 }
            d.strobe -> {
                // En fluide : 12,5 flashs/s (40 ms allumé, 40 ms éteint), calé sur le rythme du pont qui relaie
                // 25 ordres par seconde aux lampes. En classique : ~3 flashs/s, mais envoyés au GROUPE, donc
                // toutes les lampes clignotent ensemble (voir sendLoop).
                // En classique : un flash par seconde seulement. Plus vite, le pont empile les ordres et les rejoue en retard.
                val lit = if (fast) now % 80 < 40 else now % 1000 < 500
                pulse = lit
                for (t in targets) {
                    t.hue = white; t.sat = 0; t.tt = 0
                    t.bri = if (lit) 254 else 1
                    t.off = !lit && fast
                }
            }
            d.storm -> {
                // Éclairs : tout est noir ; de temps en temps, une lampe prise au hasard claque en blanc.
                // Le "hasard" vient du numéro de la tranche de temps, mélangé : le même pour toutes les lampes.
                val slot = now / (if (fast) 80 else 300)
                val r = ((slot * 1103515245L + 12345L) ushr 8).toInt() and 0x7fffffff
                val strike = if (r % 3 == 0) (r / 3) % n else -1
                for (i in 0 until n) {
                    val t = targets[i]
                    t.hue = white; t.sat = 0; t.tt = 0
                    t.bri = if (i == strike) 254 else 1
                    t.off = fast && i != strike
                }
            }
            d.siren -> {
                // Sirène : une lampe sur deux en rouge, l'autre en bleu, et elles s'échangent
                val swap = (now / (if (fast) 260 else 450)) % 2 == 0L
                for (i in 0 until n) {
                    val t = targets[i]
                    t.hue = degToHue(if ((i % 2 == 0) == swap) 0f else 235f); t.sat = 254; t.bri = 254; t.tt = 0
                }
            }
            d.heart -> {
                // Cœur : deux pulsations rapprochées puis une pause, calées sur deux temps du morceau
                val period = (beatMs * 2).coerceIn(700L, 1800L)
                val ph = (now % period).toFloat() / period
                val lit = ph < 0.13f || (ph > 0.24f && ph < 0.37f)
                pulse = lit
                for (t in targets) {
                    t.hue = degToHue(350f); t.sat = 254; t.tt = if (lit) 0 else 2
                    t.bri = if (lit) 254 else 18
                }
            }
            d.rainbow -> {
                // Arc-en-ciel : les teintes sont réparties sur les lampes et tout tourne
                val turn = (now / (if (fast) 6.0 else 12.0)) % 360.0
                for (i in 0 until n) {
                    val t = targets[i]
                    t.hue = degToHue(((turn + i * 360.0 / n) % 360.0).toFloat()); t.sat = 254; t.bri = 254
                    t.tt = if (fast) 0 else 2
                }
            }
            // Flash de couleur (appui sur une touche de couleur) : tout à fond dans cette teinte, un court instant
            now < d.hitUntil -> for (t in targets) { t.hue = degToHue(d.hitHue); t.sat = 254; t.bri = 254; t.off = false; t.tt = 0 }
            d.touching -> for (i in 0 until n) {
                val t = targets[i]
                // Deux doigts : les lampes paires suivent le premier, les impaires le second
                val second = d.touching2 && i % 2 == 1
                t.hue = degToHue(if (second) d.hue2 else d.hue); t.sat = 254; t.tt = 0
                t.bri = (1 + (if (second) d.level2 else d.level) * 253).roundToInt().coerceIn(1, 254)
            }
            d.wave -> {
                // Une seule lampe allumée à la fois, qui se déplace de gauche à droite
                val pos = ((now / (if (fast) 120 else 350)) % n).toInt()
                for (i in 0 until n) {
                    val t = targets[i]
                    t.bri = if (i == pos) 254 else 1
                    t.off = fast && i != pos
                    t.tt = 0
                }
            }
        }
        // Impact (Entrée) : toutes les lampes claquent ensemble, à fond, puis retombent en une demi-seconde vers la musique.
        // On ne fait que RELEVER la luminosité (jamais la baisser) : la retombée se fond dans le rythme.
        val age = now - d.impactAt
        val impact = age in 0 until IMPACT_MS && !d.black
        if (impact) {
            val k = 1f - age.toFloat() / IMPACT_MS            // 1 au moment du coup → 0 à la fin
            val bri = (254 * k * k).roundToInt()              // retombée rapide au début, douce à la fin
            for (t in targets) {
                t.hue = degToHue(d.impactHue); t.sat = if (age < 60) 0 else 254   // un éclat blanc de 60 ms, puis la couleur
                if (bri > t.bri) { t.bri = bri; t.off = false }
                t.tt = 0
            }
        }
        // Beat : un coup sec sur une lampe. On part de 254, le maximum ABSOLU de la lampe : le réglage de luminosité
        // maximum de l'appli ne s'applique pas ici, c'est ce qui fait ressortir le coup au-dessus du reste.
        if (!d.black) for (i in 0 until n) {
            val at = d.beatAt[(i + indexOffset) % 32]
            val a = now - at
            if (a !in 0 until BEAT_MS) continue
            val t = targets[i]
            val k = 1f - a.toFloat() / BEAT_MS
            val bri = (254 * k).roundToInt()
            if (bri > t.bri) { t.bri = bri; t.off = false }
            if (a < 50) t.sat = t.sat / 3                 // les 50 premières millisecondes : presque blanc, pour le « claquement »
            t.tt = 0
            // Nouvel appui : cette lampe passe en tête de file pour l'envoi
            if (beatSeen[(i + indexOffset) % 32] != at) { beatSeen[(i + indexOffset) % 32] = at; t.urgent = true }
        }
        // Solo (clavier) : par-dessus tout le reste, les lampes jouées sont à fond et les autres passent au noir.
        // Au-delà de 31 lampes on reboucle (un entier n'a que 32 bits) : largement assez pour une maison.
        if (d.solo != 0) for (i in 0 until n) {
            val t = targets[i]
            if ((d.solo shr ((i + indexOffset) % 31)) and 1 == 0) { t.off = true; t.bri = 1; t.tt = 0 }
            else if (!d.black) { t.bri = 254; t.off = false; t.tt = 0 }   // bien visible : la lampe jouée s'allume plein pot
        }
        // Une commande DJ vient de changer : toutes les lampes passent en priorité.
        // On résume l'état des commandes en un seul nombre ; s'il change, c'est qu'une commande a bougé.
        val sig = java.util.Objects.hash(
            d.solo, d.black, d.flash || now < d.shakeUntil, d.strobe, d.touching, d.touching2, d.wave, d.lockHue >= 0f,
            d.rainbow, d.storm, d.heart, d.siren, d.keyHue, d.keyHue2, now < d.hitUntil, impact, pulse, d.manual, d.freeze,
        )
        if (sig != lastDjSig) {
            lastDjSig = sig
            for (t in targets) t.urgent = true
        }
    }

    /**
     * Mode fluide : 50 fois par seconde, on envoie la couleur de TOUTES les lampes.
     * Les transitions ("tt") sont refaites ici par un fondu progressif vers la couleur voulue.
     */
    private fun streamLoop(st: HueStream) {
        val n = targets.size
        val cur = FloatArray(n * 3)
        val rgb = IntArray(n * 3)
        val hsv = FloatArray(3)
        try {
            while (running) {
                val t0 = System.currentTimeMillis()
                synchronized(lock) {
                    for (i in 0 until n) {
                        val t = targets[i]
                        hsv[0] = t.hue * 360f / 65535f
                        hsv[1] = t.sat / 254f
                        hsv[2] = if (t.off) 0f else t.bri / 254f
                        val c = Color.HSVToColor(hsv)
                        // Part du chemin parcourue en 20 ms : tout (tt = 0) ou 20 ms / durée du fondu
                        val k = if (t.tt <= 0) 1f else (0.02f / (t.tt * 0.1f)).coerceAtMost(1f)
                        val goal = floatArrayOf(Color.red(c) / 255f, Color.green(c) / 255f, Color.blue(c) / 255f)
                        for (j in 0..2) {
                            cur[i * 3 + j] += (goal[j] - cur[i * 3 + j]) * k
                            rgb[i * 3 + j] = (cur[i * 3 + j] * 65535f).roundToInt().coerceIn(0, 65535)
                        }
                    }
                }
                st.send(rgb)
                val wait = 20L - (System.currentTimeMillis() - t0)
                if (wait > 0) Thread.sleep(wait)
            }
        } catch (e: InterruptedException) {
            // arrêt demandé
        } catch (e: Exception) {
            if (running) onStreamError?.invoke("Flux interrompu : ${e.message}")
        }
    }

    /** Envoie au pont, à tour de rôle, la lampe la plus "en retard" (les urgentes d'abord). */
    private fun sendLoop() {
        var rr = 0
        try {
            while (running) {
                val t0 = System.currentTimeMillis()
                var idx = -1
                var body: JSONObject? = null
                var groupBody: JSONObject? = null
                var hold = false
                synchronized(lock) {
                    val n = targets.size
                    // ---- D'abord : peut-on tout dire en UN SEUL ordre au groupe ? (toutes les lampes réagissent ensemble)
                    if (groupId != null && n > 1) {
                        val a = targets[0]
                        var same = true; var urgent = false
                        var needOff = 0; var needOn = 0; var wantOff = 0
                        for (t in targets) {
                            if (t.hue != a.hue || t.sat != a.sat || t.bri != a.bri || t.off != a.off) same = false
                            if (t.urgent) urgent = true
                            if (t.off) wantOff++
                            if (t.off && !t.sentOff) needOff++
                            if (!t.off && t.sentOff) needOn++
                        }
                        // Pas plus d'un ordre de groupe toutes les 500 ms
                        val groupOk = t0 - lastGroupAt >= 500
                        when {
                            // Trop tôt pour un nouvel ordre de groupe : on patiente quelques dizaines de millisecondes
                            // plutôt que d'envoyer les lampes une par une (elles ne seraient plus ensemble)
                            same && urgent && !groupOk -> hold = true
                            // Toutes les lampes veulent la même chose et c'est pressé (flash, noir, strobo, impact, couleur…)
                            same && urgent -> {
                                val g = JSONObject()
                                if (a.off) {
                                    g.put("on", false).put("transitiontime", 0)
                                    for (t in targets) { t.sentOff = true; t.sentBri = -1; t.urgent = false }
                                } else {
                                    if (targets.any { it.sentBri < 0 }) g.put("on", true)
                                    g.put("hue", a.hue).put("sat", a.sat).put("bri", a.bri).put("transitiontime", 0)
                                    for (t in targets) { t.sentHue = a.hue; t.sentSat = a.sat; t.sentBri = a.bri; t.sentOff = false; t.urgent = false }
                                }
                                groupBody = g
                            }
                            // Plusieurs lampes à éteindre (solo) : on éteint tout le groupe d'un coup ; les lampes à garder
                            // sont alors « à rallumer » et repartent dans les envois suivants, une par une
                            needOff >= 3 && groupOk -> {
                                groupBody = JSONObject().put("on", false).put("transitiontime", 0)
                                for (t in targets) { t.sentOff = true; t.sentBri = -1 }
                            }
                            // Fin d'un noir : on rallume tout le groupe d'un coup, les couleurs s'affinent ensuite lampe par lampe
                            needOn >= 3 && wantOff == 0 && groupOk -> {
                                groupBody = JSONObject().put("on", true).put("bri", a.bri).put("transitiontime", 0)
                                for (t in targets) { t.sentOff = false; t.sentBri = a.bri }
                            }
                        }
                    }
                    if (groupBody == null && !hold) {
                    for (k in 0 until n) {
                        val i = (rr + k) % n
                        if (targets[i].urgent) { idx = i; break }
                    }
                    if (idx < 0) for (k in 0 until n) {
                        val i = (rr + k) % n
                        if (targets[i].changed()) { idx = i; break }
                    }
                    if (idx >= 0) {
                        body = targets[idx].toJson()
                        rr = idx + 1
                    }
                    }
                }
                val bd = body
                val gb = groupBody
                if (gb != null && groupId != null) {
                    lastGroupAt = t0
                    try { bridge.setGroup(groupId, gb) } catch (e: Exception) { }
                } else if (bd != null) {
                    // Une requête perdue n'est pas grave : la suivante corrigera
                    try { bridge.setState(ids[idx], bd) } catch (e: Exception) { }
                }
                // Le pont a mis longtemps à répondre ? C'est qu'il est débordé : on lui laisse souffler d'autant
                // (au plus 600 ms). Mieux vaut sauter des ordres que les voir arriver avec 4 secondes de retard.
                val took = System.currentTimeMillis() - t0
                if (took > 200) Thread.sleep(took.coerceAtMost(600))
                if (hold) { Thread.sleep(40); continue }
                // Un ordre de groupe pèse plus lourd pour le pont : on lui laisse 200 ms
                val wait = (if (gb != null) 200L else 1000L / REQ_PER_SEC) - (System.currentTimeMillis() - t0)
                if (wait > 0) Thread.sleep(wait)
            }
        } catch (e: InterruptedException) {
            // arrêt demandé
        }
    }

    /** Mélange de deux teintes par le chemin le plus court (de 350° à 10°, on passe par 0°, pas par 180°). */
    private fun lerpHue(a: Float, b: Float, k: Float): Float {
        val d = ((b - a + 540f) % 360f) - 180f
        return a + d * k
    }

    private fun degToHue(d: Float): Int {
        val deg = ((d % 360f) + 360f) % 360f
        return (deg / 360f * 65535f).roundToInt()
    }

    /** 0 → luminosité min, 1 → luminosité max (si min > max, on les inverse). */
    private fun briFrom(x: Float): Int {
        val lo = minOf(minBri, maxBri)
        val hi = maxOf(minBri, maxBri)
        return (lo + x.coerceIn(0f, 1f) * (hi - lo)).roundToInt().coerceIn(1, 254)
    }
}
