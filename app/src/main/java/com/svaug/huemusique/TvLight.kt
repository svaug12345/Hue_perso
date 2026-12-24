package com.svaug.huemusique

import android.content.SharedPreferences
import android.graphics.Color
import org.json.JSONObject
import kotlin.math.abs

/**
 * Fait danser l'Ambilight de la TV avec les ampoules, MÊME ÉCRAN ÉTEINT (TV en veille).
 *
 * Un fil à part regarde plusieurs fois par seconde les couleurs que le moteur vient de calculer
 * ([ShowEngine.lampColors]) et les recopie sur la TV. Si la TV est lente ou absente, les ampoules n'en souffrent jamais.
 *
 * Deux manières de faire, choisies toutes seules selon l'état de la TV :
 *  - TV allumée  : une couleur par côté, environ 5 fois par seconde ;
 *  - TV en veille : une seule couleur pour tout le tour, environ 3 fois par seconde.
 * Ces cadences sont volontairement basses : la TV ne suit pas un stroboscope, et des flashs plus rapides
 * sur une si grande surface seraient déconseillés aux personnes sensibles.
 *
 * L'appli n'envoie JAMAIS d'ordre d'allumage : l'écran reste comme il est.
 */
object TvLight {
    private const val ON_MS = 180L
    private const val STANDBY_MS = 330L

    /** La TV associée (null = aucune) et l'interrupteur « La TV danse aussi ». */
    @Volatile var tv: PhilipsTv? = null
    @Volatile var enabled = true
    /** Sert à retenir le dernier réglage normal d'Ambilight, pour le remettre à la fin. */
    @Volatile var prefs: SharedPreferences? = null
    /** Message à montrer à l'utilisateur. */
    @Volatile var onMessage: ((String) -> Unit)? = null

    @Volatile private var worker: Worker? = null
    /** Le fil précédent : le suivant attend qu'il ait fini de remettre la TV comme avant (passage DJ → musique). */
    private var previous: Worker? = null

    /** Le spectacle démarre. silent = séance « DJ seul » : la TV attend la première touche pour s'allumer. */
    @Synchronized
    fun begin(silent: Boolean) {
        val t = tv ?: return
        if (!enabled || worker != null) return
        worker = Worker(t, silent, previous).also { it.start() }
    }

    /** Le spectacle s'arrête : la TV retrouve son Ambilight normal (en tâche de fond, sans bloquer). */
    @Synchronized
    fun end() {
        worker?.let { it.running = false; previous = it }
        worker = null
    }

    /** Couleur d'écran → échelle de la TV. Les couleurs du moteur ont une « valeur » de 0,15 (minimum) à 1 : on la ramène à 0..1. */
    fun toTv(argb: Int, level: Float): TvColor {
        val hsv = FloatArray(3)
        Color.colorToHSV(argb, hsv)
        return TvColor((hsv[0] * 255f / 360f).toInt().coerceIn(0, 255), (hsv[1] * 255f).toInt(), (level * 255f).toInt().coerceIn(0, 255))
    }

    /** Luminosité réelle (0..1) d'une couleur du moteur. */
    private fun levelOf(argb: Int): Float {
        val v = maxOf(argb shr 16 and 255, argb shr 8 and 255, argb and 255) / 255f
        return ((v - 0.15f) / 0.85f).coerceIn(0f, 1f)
    }

    /** Remet l'Ambilight comme avant. before = réglage lu au départ (null si la TV était en veille). */
    fun restore(t: PhilipsTv, wasOn: Boolean, before: JSONObject?) {
        if (wasOn) {
            t.setMode("internal")
            (before ?: savedConfig())?.let { t.setAmbilightConfig(it) }
        } else {
            // En veille : on éteint les LED, puis on repose le réglage habituel pour que l'Ambilight
            // fonctionne normalement au prochain allumage (« suivre l'image » n'éclaire rien tant que l'écran est éteint)
            t.ambilightOff()
            Thread.sleep(400)
            t.setAmbilightConfig(savedConfig() ?: JSONObject()
                .put("styleName", "FOLLOW_VIDEO").put("isExpert", false).put("menuSetting", "STANDARD"))
        }
    }

    private fun savedConfig(): JSONObject? =
        prefs?.getString("tvConfig", null)?.let { runCatching { JSONObject(it) }.getOrNull() }

    /** À appeler TV allumée : note son réglage d'Ambilight habituel. */
    fun remember(t: PhilipsTv): JSONObject? {
        val c = t.ambilightConfig() ?: return null
        // Pas notre propre couleur fixe, qui aurait pu rester après une coupure de l'appli
        if (c.optString("styleName") == "FOLLOW_COLOR" && c.optBoolean("isExpert")) return null
        prefs?.edit()?.putString("tvConfig", c.toString())?.apply()
        return c
    }

    private class Worker(private val t: PhilipsTv, private val silent: Boolean, private var waitFor: Worker?) : Thread("ambilight") {
        @Volatile var running = true
        private var touched = false        // a-t-on déjà changé quelque chose sur la TV ?
        private var isOn = false
        private var before: JSONObject? = null
        private var last: Any? = null      // dernière image envoyée, pour ne pas répéter

        override fun run() {
            waitFor?.join(8000)
            waitFor = null
            var fails = 0
            var nextCheck = 0L
            var baseline: IntArray? = null // « DJ seul » : la lumière d'origine, tant qu'elle ne bouge pas on n'allume rien
            while (running) {
                val t0 = System.currentTimeMillis()
                try {
                    // Toutes les 5 s : la TV a-t-elle été allumée ou éteinte entre-temps ?
                    if (t0 >= nextCheck) {
                        val on = t.powerState() == "On"
                        if (on != isOn || nextCheck == 0L) {
                            isOn = on
                            last = null
                            if (on) { if (before == null) before = TvLight.remember(t); if (touched) t.setMode("manual") }
                        }
                        nextCheck = t0 + 5000
                    }
                    val colors = ShowEngine.lampColors()
                    if (colors.isNotEmpty()) {
                        if (silent && baseline == null) baseline = colors.copyOf()
                        if (!silent || touched || !colors.contentEquals(baseline)) paint(colors)
                    }
                    fails = 0
                } catch (e: InterruptedException) {
                    break
                } catch (e: Exception) {
                    // En veille, la TV laisse parfois tomber une requête : on ne s'inquiète qu'au bout de 3 de suite
                    fails++
                    if (fails == 3) TvLight.onMessage?.invoke("La TV ne répond pas (${e.message ?: "erreur"}). Si elle est éteinte depuis longtemps, allume-la puis éteins-la.")
                    if (fails >= 3) pause(5000)
                }
                pause((if (isOn) ON_MS else STANDBY_MS) - (System.currentTimeMillis() - t0))
            }
            // Fin : jusqu'à trois essais pour remettre la TV comme avant
            if (touched) for (i in 0..2) {
                try { TvLight.restore(t, isOn, before); break } catch (e: Exception) { sleep(700) }
            }
        }

        /** Attend, mais s'arrête tout de suite si le spectacle se termine. */
        private fun pause(ms: Long) {
            val end = System.currentTimeMillis() + maxOf(ms, 20L)
            while (running) { val left = end - System.currentTimeMillis(); if (left <= 0) return; sleep(minOf(left, 100L)) }
        }

        private fun paint(c: IntArray) {
            if (isOn) {
                // Les lampes sont réparties sur les côtés, dans l'ordre : gauche, haut, droite, bas
                val s = List(4) { c[it % c.size] }
                if (s == last) return
                if (!touched) { touched = true; t.setMode("manual") }
                t.setSides(s[0], s[1], s[2], s[3])
                last = s
            } else {
                // Une seule couleur : celle de la première lampe ALLUMÉE, à la luminosité de la plus forte
                val lit = c.firstOrNull { it and 0xFFFFFF != 0 }
                val v = TvLight.toTv(lit ?: Color.BLACK, c.maxOf { TvLight.levelOf(it) })
                val p = last as? TvColor
                // Changement trop petit pour être vu : inutile de déranger la TV
                if (p != null && abs(p.bri - v.bri) < 10 && abs(p.sat - v.sat) < 12 && minOf(abs(p.hue - v.hue), 255 - abs(p.hue - v.hue)) < 4) return
                touched = true
                t.setColor(v)
                last = v
            }
        }
    }
}
