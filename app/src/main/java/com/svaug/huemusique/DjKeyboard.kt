package com.svaug.huemusique

import android.view.InputDevice
import android.view.KeyEvent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Le mode DJ joué sur un CLAVIER d'ordinateur (Bluetooth ou avec récepteur USB), par exemple un Logitech MX Keys.
 *
 * Android envoie pour chaque touche un évènement « enfoncée » puis « relâchée » : c'est exactement ce qu'il faut
 * pour des effets à maintenir. MainActivity.dispatchKeyEvent nous passe ces évènements quand l'onglet DJ est affiché.
 *
 * On reconnaît les touches par leur POSITION sur le clavier (le « scan code »), pas par la lettre gravée dessus :
 * la rangée du haut marche donc pareil en AZERTY et en QWERTY, quel que soit le réglage de langue d'Android.
 *
 * Disposition :
 *  - pavé numérique  : 7 Flash · 8 Strobo · 9 Noir · 4 Vague · 5 Arc-en-ciel · 6 Éclairs · 1 Cœur · 2 Sirène
 *                      0 Flash · + / − = luminosité · point = tout relâcher
 *  - Espace = figer la lumière (un appui fige, un autre relance) · Entrée = Impact (toutes les lampes claquent ensemble) · Tab = battre le tempo
 *  - rangée A Z E R T Y U I O P : dix couleurs. Appui bref = flash de cette couleur ; touche tenue = les lampes
 *    restent dans cette teinte EN GARDANT le rythme ; deux touches = deux couleurs, une lampe sur deux
 *  - rangée Q S D F G H J K L M : jouer les lampes une par une (solo), plusieurs touches = plusieurs lampes
 *  - rangée W X C V B N , ; : ! : « beat », un coup sec à 100 % sur une lampe (au-delà du maximum réglé), relancé à chaque appui
 *  - Retour arrière (⌫)         : avec / sans la musique (sans : seules les touches font réagir les lampes)
 *  - chiffres du haut 1 à 9     : les ambiances (Fête, Club, Disco…)
 *  - ↑ ↓ = luminosité · ← → = effet précédent / suivant · Échap = tout relâcher
 */
object DjKeys {
    // ---- positions des touches (scan codes Linux, les mêmes sur tous les claviers)
    val COLOR_ROW = intArrayOf(16, 17, 18, 19, 20, 21, 22, 23, 24, 25)   // A Z E R T Y U I O P (AZERTY)
    val SOLO_ROW = intArrayOf(30, 31, 32, 33, 34, 35, 36, 37, 38, 39)    // Q S D F G H J K L M
    val DIGIT_ROW = intArrayOf(2, 3, 4, 5, 6, 7, 8, 9, 10)               // 1 à 9 au-dessus des lettres
    val BEAT_ROW = intArrayOf(44, 45, 46, 47, 48, 49, 50, 51, 52, 53)    // W X C V B N , ; : ! (rangée du bas)
    /** Teintes des dix touches de couleur, en degrés : du rouge au rose en passant par tout l'arc-en-ciel. */
    val HUES = floatArrayOf(0f, 28f, 55f, 110f, 165f, 195f, 235f, 270f, 300f, 335f)
    private val HUE_NAMES = listOf("Rouge", "Orange", "Jaune", "Vert", "Turquoise", "Cyan", "Bleu", "Violet", "Magenta", "Rose")

    // ---- ce que l'écran affiche (états Compose : l'écran se redessine tout seul quand ils changent)
    /** Touches actuellement enfoncées (par position), pour les allumer sur le clavier dessiné à l'écran. */
    val pressed = mutableStateMapOf<Int, Boolean>()
    /** Dernière touche reçue et son effet, en clair (ex. « A → couleur Rouge ») ; null tant qu'aucune touche n'est arrivée. */
    var last by mutableStateOf<String?>(null)
        private set

    /** Ce que fait la touche à cette position, en clair ; null si elle ne sert à rien dans le mode DJ. */
    fun effectOf(sc: Int): String? {
        COLOR_ROW.indexOf(sc).let { if (it >= 0) return "couleur ${HUE_NAMES[it]}" }
        SOLO_ROW.indexOf(sc).let { if (it >= 0) return "lampe ${it + 1} en solo" }
        BEAT_ROW.indexOf(sc).let { if (it >= 0) return "beat sur la lampe ${it + 1}" }
        DIGIT_ROW.indexOf(sc).let { if (it >= 0) return "ambiance ${Ambiances.builtIn.getOrNull(it)?.name ?: "—"}" }
        return when (sc) {
            71, 82 -> "Flash"; 72 -> "Strobo"; 57 -> if (frozen) "relancer la lumière" else "figer la lumière"; 73 -> "Noir"; 75 -> "Vague"; 76 -> "Arc-en-ciel"; 77 -> "Éclairs"
            79 -> "Cœur"; 80 -> "Sirène"; 28, 96 -> "Impact (toutes les lampes ensemble)"; 15 -> "battre le tempo"
            78, 103 -> "luminosité +"; 74, 108 -> "luminosité −"
            105 -> "effet précédent"; 106 -> "effet suivant"; 83, 1 -> "tout relâcher"
            14 -> if (manual) "activer la synchro musique" else "couper la synchro musique"
            else -> null
        }
    }

    /** Un « vrai » clavier : matériel (pas le clavier à l'écran) et complet (pas les boutons de volume du téléphone). */
    private fun isRealKeyboard(d: InputDevice?) =
        d != null && !d.isVirtual && d.keyboardType == InputDevice.KEYBOARD_TYPE_ALPHABETIC

    /** Nom du clavier d'ordinateur relié au téléphone, ou null s'il n'y en a pas (sert à dire à l'écran si Android le voit). */
    fun keyboardName(): String? = try {
        InputDevice.getDeviceIds().map { InputDevice.getDevice(it) }.firstOrNull { isRealKeyboard(it) }?.name
    } catch (e: Exception) { null }

    /** Touches de couleur actuellement enfoncées, dans l'ordre où on les a enfoncées (positions 0..9). */
    private val colors = ArrayList<Int>()

    /**
     * Certains claviers ne donnent pas de scan code (0). On retombe alors sur le code Android de la touche,
     * converti en scan code. Pour les lettres, Android raisonne en disposition américaine tant qu'on ne lui a pas
     * indiqué de langue : Q W E R T Y… = la rangée du haut, A S D F… = la rangée du milieu.
     */
    private fun scanOf(e: KeyEvent): Int {
        if (e.scanCode != 0) return e.scanCode
        return when (e.keyCode) {
            KeyEvent.KEYCODE_Q -> 16; KeyEvent.KEYCODE_W -> 17; KeyEvent.KEYCODE_E -> 18; KeyEvent.KEYCODE_R -> 19
            KeyEvent.KEYCODE_T -> 20; KeyEvent.KEYCODE_Y -> 21; KeyEvent.KEYCODE_U -> 22; KeyEvent.KEYCODE_I -> 23
            KeyEvent.KEYCODE_O -> 24; KeyEvent.KEYCODE_P -> 25
            KeyEvent.KEYCODE_A -> 30; KeyEvent.KEYCODE_S -> 31; KeyEvent.KEYCODE_D -> 32; KeyEvent.KEYCODE_F -> 33
            KeyEvent.KEYCODE_G -> 34; KeyEvent.KEYCODE_H -> 35; KeyEvent.KEYCODE_J -> 36; KeyEvent.KEYCODE_K -> 37
            KeyEvent.KEYCODE_L -> 38; KeyEvent.KEYCODE_SEMICOLON -> 39
            KeyEvent.KEYCODE_Z -> 44; KeyEvent.KEYCODE_X -> 45; KeyEvent.KEYCODE_C -> 46; KeyEvent.KEYCODE_V -> 47
            KeyEvent.KEYCODE_B -> 48; KeyEvent.KEYCODE_N -> 49; KeyEvent.KEYCODE_M -> 50; KeyEvent.KEYCODE_COMMA -> 51
            KeyEvent.KEYCODE_PERIOD -> 52; KeyEvent.KEYCODE_SLASH -> 53
            in KeyEvent.KEYCODE_1..KeyEvent.KEYCODE_9 -> e.keyCode - KeyEvent.KEYCODE_1 + 2
            KeyEvent.KEYCODE_NUMPAD_7 -> 71; KeyEvent.KEYCODE_NUMPAD_8 -> 72; KeyEvent.KEYCODE_NUMPAD_9 -> 73
            KeyEvent.KEYCODE_NUMPAD_SUBTRACT -> 74
            KeyEvent.KEYCODE_NUMPAD_4 -> 75; KeyEvent.KEYCODE_NUMPAD_5 -> 76; KeyEvent.KEYCODE_NUMPAD_6 -> 77
            KeyEvent.KEYCODE_NUMPAD_ADD -> 78
            KeyEvent.KEYCODE_NUMPAD_1 -> 79; KeyEvent.KEYCODE_NUMPAD_2 -> 80; KeyEvent.KEYCODE_NUMPAD_3 -> 81
            KeyEvent.KEYCODE_NUMPAD_0 -> 82; KeyEvent.KEYCODE_NUMPAD_DOT -> 83; KeyEvent.KEYCODE_NUMPAD_ENTER -> 96
            KeyEvent.KEYCODE_DEL -> 14
            KeyEvent.KEYCODE_SPACE -> 57; KeyEvent.KEYCODE_ESCAPE -> 1; KeyEvent.KEYCODE_ENTER -> 28; KeyEvent.KEYCODE_TAB -> 15
            KeyEvent.KEYCODE_DPAD_UP -> 103; KeyEvent.KEYCODE_DPAD_LEFT -> 105
            KeyEvent.KEYCODE_DPAD_RIGHT -> 106; KeyEvent.KEYCODE_DPAD_DOWN -> 108
            else -> 0
        }
    }

    /** Tout relâcher (en quittant l'onglet DJ, ou avec Échap / le point du pavé numérique). */
    fun clear() {
        colors.clear()
        pressed.clear()
        Dj.reset()
    }

    /**
     * Reporte les touches de couleur enfoncées dans les commandes DJ : la 1re donne la teinte, la 2e la seconde teinte.
     * On n'impose QUE la teinte (Dj.keyHue) : la luminosité reste celle de la musique, donc le rythme continue.
     */
    private fun pushColors() {
        Dj.keyHue = if (colors.isNotEmpty()) HUES[colors[0]] else -1f
        Dj.keyHue2 = if (colors.size >= 2) HUES[colors[1]] else -1f
    }

    /** Teinte du dernier « impact », pour ne pas tirer deux fois la même de suite. */
    private var lastImpact = -1

    /**
     * Traite un évènement clavier. Renvoie true si la touche fait partie du mode DJ (elle est alors « consommée »),
     * false sinon (Android la traite normalement : retour, volume…).
     */
    fun handle(model: Model, e: KeyEvent): Boolean {
        // On ne s'occupe que des vrais claviers, pas du clavier à l'écran ni des boutons du téléphone
        if (!isRealKeyboard(e.device)) return false
        val down = when (e.action) { KeyEvent.ACTION_DOWN -> true; KeyEvent.ACTION_UP -> false; else -> return false }
        val sc = scanOf(e)
        // Une touche tenue se « répète » toute seule : on ignore ces répétitions (mais on les consomme)
        val first = down && e.repeatCount == 0

        // Le nom Android de la touche (« KEYCODE_NUMPAD_7 » → « NUMPAD 7 ») ; pour les lettres, l'écran dessiné fait foi
        val name = KeyEvent.keyCodeToString(e.keyCode).removePrefix("KEYCODE_").replace('_', ' ')
        return press(model, sc, down, first, name)
    }

    /**
     * Mode « sans la musique » (voir Dj.manual). Tenu ici en état Compose pour que les boutons de l'écran le reflètent ;
     * chaque changement est recopié dans le moteur.
     */
    var manual by mutableStateOf(false)
        private set
    fun chooseManual(on: Boolean) { onSync?.invoke() }
    /** L'onglet DJ branche ici « basculer la synchro musique » (il faut l'activité pour lancer ou arrêter la musique). */
    var onSync: (() -> Unit)? = null
    /** L'onglet DJ indique ici si on est « sans la musique » (séance DJ seul), pour l'afficher sur la touche ⌫. */
    fun showManual(on: Boolean) { manual = on }

    /** Lumière figée (barre d'espace, voir Dj.freeze) : même principe, un état Compose recopié dans le moteur. */
    var frozen by mutableStateOf(false)
        private set
    fun chooseFreeze(on: Boolean) { frozen = on; Dj.freeze = on }

    /** Le modèle de l'appli, renseigné par l'onglet DJ : sert aux touches dessinées à l'écran. */
    var model: Model? = null

    /** Une touche DESSINÉE à l'écran vient d'être touchée (ou relâchée) : même effet que la vraie touche du clavier. */
    fun touch(sc: Int, down: Boolean, name: String) {
        press(model ?: return, sc, down, down, name)
    }

    /**
     * Réveil du moteur : appelé au premier geste (touche du clavier, touche à l'écran, doigt sur le pad).
     * Tant que personne ne joue, RIEN ne tourne et rien n'est envoyé au pont : la lumière ne peut pas bouger.
     * L'onglet DJ branche ici le lancement de la séance « DJ seul ».
     */
    var onWake: (() -> Unit)? = null
    fun wake() { onWake?.invoke() }

    /** Le cœur : applique l'effet de la touche à la position sc (venue du clavier ou de l'écran). */
    private fun press(model: Model, sc: Int, down: Boolean, first: Boolean, name: String): Boolean {
        // ---- pour l'affichage : quelle touche, et ce qu'elle fait (même si elle ne fait rien : ça aide à comprendre)
        if (down) pressed[sc] = true else pressed.remove(sc)
        if (first && effectOf(sc) != null) wake()   // une touche utile réveille le moteur s'il dort
        if (first) last = effectOf(sc)?.let { "$name → $it" } ?: "$name : pas d'effet (position $sc)"

        // ---- touches à maintenir : actives tant que la touche est enfoncée
        when (sc) {
            71, 82 -> { Dj.flash = down; return true }          // pavé 7, pavé 0
            72 -> { Dj.strobe = down; return true }             // pavé 8
            73 -> { Dj.black = down; return true }              // pavé 9
            75 -> { Dj.wave = down; return true }               // pavé 4
            76 -> { Dj.rainbow = down; return true }            // pavé 5
            77 -> { Dj.storm = down; return true }              // pavé 6
            79 -> { Dj.heart = down; return true }              // pavé 1
            80 -> { Dj.siren = down; return true }              // pavé 2
        }
        val c = COLOR_ROW.indexOf(sc)
        if (c >= 0) {
            if (down) { if (c !in colors) colors.add(c) } else colors.remove(c as Any)
            // À l'appui : un flash franc de cette couleur (c'est tout ce qu'on voit d'un appui bref).
            // Si la touche reste enfoncée, pushColors garde ensuite la teinte, au rythme de la musique.
            if (first) { Dj.hitHue = HUES[c]; Dj.hitUntil = System.currentTimeMillis() + 180 }
            pushColors()
            return true
        }
        val b = BEAT_ROW.indexOf(sc)
        if (b >= 0) {
            // Beat : un coup sec sur cette lampe, relancé à chaque appui (la répétition automatique d'une touche tenue ne compte pas)
            if (first) Dj.beatAt[b] = System.currentTimeMillis()
            return true
        }
        val l = SOLO_ROW.indexOf(sc)
        if (l >= 0) {
            // Un bit par lampe : on l'allume à l'appui, on l'éteint au relâchement
            Dj.solo = if (down) Dj.solo or (1 shl l) else Dj.solo and (1 shl l).inv()
            return true
        }

        // ---- touches « un coup » : elles agissent une fois, à l'appui
        val a = DIGIT_ROW.indexOf(sc)
        when {
            a >= 0 -> { if (first) Ambiances.builtIn.getOrNull(a)?.let { model.applyAmbiance(it) } }
            sc == 28 || sc == 96 -> if (first) {                                                       // Entrée (les deux) : impact
                // Une teinte au hasard, différente de la précédente, pour que chaque coup se voie
                var i = (0 until HUES.size).random()
                if (i == lastImpact) i = (i + 3) % HUES.size
                lastImpact = i
                Dj.impactHue = HUES[i]; Dj.impactAt = System.currentTimeMillis()
            }
            sc == 15 -> { if (first) model.tap() }                                                     // Tab : battre le tempo
            sc == 78 || sc == 103 -> { if (first) model.setBrightness(model.lo, model.hi + 10, save = true) }   // + ou ↑
            sc == 74 || sc == 108 -> { if (first) model.setBrightness(model.lo, (model.hi - 10).coerceAtLeast(model.lo + 10), save = true) }  // − ou ↓
            sc == 105 || sc == 106 -> if (first) {                                                     // ← → : effet précédent / suivant
                val all = Mode.values()
                val i = (all.indexOf(model.mode) + (if (sc == 106) 1 else -1) + all.size) % all.size
                model.chooseAuto(false); model.chooseMode(all[i])
            }
            sc == 57 -> { if (first) chooseFreeze(!frozen) }                                           // Espace : figer / relancer la lumière
            sc == 14 -> { if (first) chooseManual(!manual) }                                           // Retour arrière : avec / sans la musique
            sc == 83 || sc == 1 -> { if (first) clear() }                                              // point du pavé, Échap
            else -> return false
        }
        return true
    }
}
