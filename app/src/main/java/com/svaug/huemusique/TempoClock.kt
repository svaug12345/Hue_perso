package com.svaug.huemusique

import kotlin.math.roundToInt

/**
 * Tempo "tapé à la main" : on tape en rythme sur un bouton, l'appli mesure l'écart
 * moyen entre les tapes et en déduit le tempo (en BPM = battements par minute).
 * Ensuite, c'est cette horloge qui donne les battements, réglés pile sur la musique,
 * au lieu de la détection par le micro (qui sert encore pour le volume).
 */
class TempoClock {
    private val taps = ArrayList<Long>()

    /** Durée d'un battement en ms ; 0 = pas de tempo tapé (on détecte au micro). */
    @Volatile var periodMs = 0L
        private set
    /** Moment du prochain battement prévu. */
    @Volatile private var next = 0L

    val bpm: Int get() = if (periodMs > 0) (60000.0 / periodMs).roundToInt() else 0

    /**
     * Une tape. Renvoie le nombre de tapes de la série en cours.
     * Plus de 2 s depuis la tape précédente = on recommence une nouvelle série.
     */
    fun tap(now: Long = System.currentTimeMillis()): Int {
        if (taps.isNotEmpty() && now - taps.last() > 2000) taps.clear()
        taps.add(now)
        if (taps.size > 8) taps.removeAt(0)          // on garde les 8 dernières tapes
        // 3 tapes au minimum : deux touches accidentelles sur la scène ne changent pas le tempo,
        // et la moyenne sur 2 intervalles est déjà nettement plus juste que sur un seul
        if (taps.size >= 3) {
            val avg = (taps.last() - taps.first()) / (taps.size - 1)
            if (avg in 250L..2000L) {                   // entre 30 et 240 BPM
                periodMs = avg
                next = now + avg                      // la tape cale aussi le "temps 1"
            }
        }
        return taps.size
    }

    /** Ajuster le tempo à la main (boutons -1 / +1 BPM). */
    fun nudge(deltaBpm: Int) {
        val b = (bpm + deltaBpm).coerceIn(30, 240)
        periodMs = (60000.0 / b).toLong()
    }

    fun clear() {
        taps.clear(); periodMs = 0L
    }

    /** Appelé à chaque paquet audio (~23 ms) : true si un battement tombe maintenant. */
    fun beatNow(now: Long = System.currentTimeMillis()): Boolean {
        val p = periodMs
        if (p <= 0) return false
        if (now < next) return false
        // Si on a pris du retard (téléphone occupé), on se recale sans rafale de battements
        next = if (now - next > p) now + p else next + p
        return true
    }
}
