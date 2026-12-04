package com.svaug.huemusique

import android.graphics.Color
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/** Les effets proposés. */
enum class Mode(val label: String, val info: String) {
    PULSE("Pulsation",
        "À chaque battement, les lampes changent de couleur et flashent. Entre deux, elles suivent le volume."),
    RAINBOW("Arc-en-ciel",
        "Les couleurs de la palette défilent en fondu, plus vite quand la musique est forte ; les battements font des sauts. (Avec la palette Fête = tout l'arc-en-ciel.)"),
    AMBIANCE("Ambiance douce",
        "Transitions lentes : les basses donnent les premières couleurs de la palette, les aigus les dernières. Idéal pour un dîner."),
    STROBE("Stroboscope",
        "Flash plein pot sur chaque battement, noir entre deux. Toutes les lampes ensemble. ⚠️ À éviter avec des personnes sensibles aux flashs."),
    EXPLOSION("Explosion",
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
 * Le "chef d'orchestre" : transforme chaque paquet de son en couleur pour chaque lampe,
 * puis un second fil envoie ces couleurs au pont, sans dépasser ~10 ordres par seconde
 * (au-delà, le pont Hue sature et les lampes rament).
 */
class LightShow(private val bridge: HueBridge, private val ids: List<String>) {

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

    companion object { const val REQ_PER_SEC = 10 }

    /** Ce qu'on VEUT pour une lampe, et ce qu'on lui a vraiment ENVOYÉ en dernier. */
    private class Target {
        var hue = 0          // teinte 0..65535 (échelle Hue)
        var sat = 254        // saturation 0..254
        var bri = 1          // luminosité 1..254
        var tt = 1           // durée de transition, en dixièmes de seconde
        var urgent = false   // un battement vient de tomber : à envoyer en priorité
        var sentHue = -1
        var sentSat = -1
        var sentBri = -1

        /** Assez différent de ce que la lampe affiche déjà pour valoir une requête ? */
        fun changed(): Boolean {
            if (sentBri < 0) return true
            var dh = abs(hue - sentHue)
            if (dh > 32768) dh = 65536 - dh   // la teinte fait le tour (rouge = 0 = 65535)
            return dh > 400 || abs(bri - sentBri) > 8 || abs(sat - sentSat) > 10
        }

        fun toJson(): JSONObject {
            val j = JSONObject()
            if (sentBri < 0) j.put("on", true)   // on allume seulement au premier envoi
            j.put("hue", hue).put("sat", sat).put("bri", bri).put("transitiontime", tt)
            sentHue = hue; sentSat = sat; sentBri = bri; urgent = false
            return j
        }
    }

    private val targets = List(ids.size) { Target() }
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

    fun start() {
        running = true
        sender = Thread({ sendLoop() }, "hue").apply { start() }
    }

    fun stop() {
        running = false
        sender?.interrupt()
        sender?.join(1000)
        sender = null
    }

    /** Appelé ~43 fois par seconde par l'analyseur audio. */
    fun onFrame(f: AudioFrame) {
        val n = ids.size
        if (n == 0) return
        level = level * 0.7f + f.level * 0.3f
        slowLevel = slowLevel * 0.95f + f.level * 0.05f
        calmLevel = calmLevel * 0.992f + f.level * 0.008f
        flash = if (f.beat) 1f else flash * 0.85f
        if (f.beat) beatCount++
        val p = palette
        val size = p.hues.size
        if (colorIdx >= size) colorIdx = 0   // on vient peut-être de passer à une palette plus courte

        synchronized(lock) {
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
                    // Toutes les lampes ensemble : couleur suivante à chaque flash
                    if (f.beat) colorIdx = (colorIdx + 1) % size
                    val lit = flash > 0.45f   // allumé ~0,1 s après le battement, puis noir
                    for (i in 0 until n) {
                        val t = targets[i]
                        t.hue = degToHue(p.hues[colorIdx].toFloat())
                        t.sat = p.sats[colorIdx]
                        t.bri = if (lit) briFrom(1f) else briFrom(0f)
                        t.tt = 0          // pas de fondu : coupé net
                        if (f.beat) t.urgent = true
                    }
                }
                Mode.EXPLOSION -> explosion(f, n, p)
            }
            val t0 = targets[0]
            screenColor = Color.HSVToColor(
                floatArrayOf(t0.hue * 360f / 65535f, t0.sat / 254f, 0.35f + 0.65f * t0.bri / 254f)
            )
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

    /** Envoie au pont, à tour de rôle, la lampe la plus "en retard" (les urgentes d'abord). */
    private fun sendLoop() {
        var rr = 0
        try {
            while (running) {
                val t0 = System.currentTimeMillis()
                var idx = -1
                var body: JSONObject? = null
                synchronized(lock) {
                    val n = targets.size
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
                val bd = body
                if (bd != null) {
                    // Une requête perdue n'est pas grave : la suivante corrigera
                    try { bridge.setState(ids[idx], bd) } catch (e: Exception) { }
                }
                val wait = 1000L / REQ_PER_SEC - (System.currentTimeMillis() - t0)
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
