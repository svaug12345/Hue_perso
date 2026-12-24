package com.svaug.huemusique

import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjection
import androidx.core.content.ContextCompat
import org.json.JSONObject
import java.util.concurrent.Executors
import kotlin.math.roundToInt

/**
 * Le "moteur" du spectacle, indépendant de l'écran : il continue de tourner quand
 * l'appli passe en arrière-plan ou que l'écran s'éteint (grâce à ShowService).
 * L'écran (MainActivity) vient juste s'y abonner pour afficher le visuel.
 */
object ShowEngine {

    /** Un seul fil pour le réseau : démarrage, arrêt et remise en état se font dans l'ordre. */
    private val io = Executors.newSingleThreadExecutor()

    @Volatile var playing = false
    /**
     * Séance « DJ seul » en cours : le moteur tourne SANS écouter la musique. Les lampes gardent leur lumière
     * d'origine et ne réagissent qu'aux commandes DJ (clavier, pad, touches). À l'arrêt, tout revient comme avant.
     */
    @Volatile var silent = false
    /** Le fil qui fait tourner le moteur à vide pendant une séance « DJ seul » (il remplace le micro). */
    private var ticker: Thread? = null
        private set

    val tempo = TempoClock()

    @Volatile private var analyzer: AudioAnalyzer? = null
    @Volatile private var show: LightShow? = null
    /**
     * Mode fluide seulement : un SECOND chef d'orchestre, en mode classique, pour les lampes de la pièce qui ne sont
     * pas dans la zone de divertissement (lampes blanches, autres marques, lampes oubliées dans la zone…).
     * Elles suivent la même musique et les mêmes touches, avec la réactivité du mode classique.
     */
    @Volatile private var show2: LightShow? = null
    @Volatile private var bridge: HueBridge? = null
    @Volatile private var saved: Map<String, JSONObject> = emptyMap()
    @Volatile private var stream: HueStream? = null
    @Volatile private var streamArea: String? = null
    /** true quand le mode fluide (streaming) tourne vraiment. */
    @Volatile var fluid = false
        private set

    /** Tempo détecté (0 = inconnu), ou tapé à la main. */
    @Volatile var bpm = 0
        private set
    private val beatTimes = ArrayDeque<Long>()

    // ---- Son du téléphone (Deezer…) : autorisation de capture donnée par l'utilisateur
    /** Réponse de la fenêtre Android « Commencer l'enregistrement ? », transmise au service. */
    @Volatile var captureCode = 0
    @Volatile var captureData: Intent? = null
    /** Jeton de capture, créé par le service (Android exige qu'il tourne déjà au premier plan). */
    @Volatile var projection: MediaProjection? = null

    // ---- Réglages, modifiables en direct pendant le spectacle
    @Volatile var mode = Mode.PULSE
        set(v) { field = v; show?.mode = v; show2?.mode = v }
    @Volatile var palette = Palettes.all[0]
        set(v) { field = v; show?.palette = v; show2?.palette = v }
    @Volatile var sensitivity = 0.5f
        set(v) { field = v; analyzer?.sensitivity = v }
    @Volatile var minBri = 1
        set(v) { field = v; show?.minBri = v; show2?.minBri = v }
    @Volatile var maxBri = 254
        set(v) { field = v; show?.maxBri = v; show2?.maxBri = v }
    @Volatile var restore = true
    /**
     * Vitesse de réaction : -1 = demi-tempo (un battement sur deux),
     * 0 = normal, +1 = double tempo (un battement en plus au milieu de chaque temps).
     */
    @Volatile var tempoMul = 0
    private var extraBeatAt = 0L
    /** Retard des lumières en ms (une enceinte Bluetooth joue le son ~0,2 s en retard). */
    @Volatile var delayMs = 0
    /** Enchaînement auto : l'appli change d'effet toute seule, comme un DJ. */
    @Volatile var autoChain = false
    private var chainBeats = 0
    private var beatNo = 0
    /** File d'attente des paquets de son retardés (utilisée uniquement par le fil audio). */
    private val delayed = ArrayDeque<Pair<Long, AudioFrame>>()

    /** Message de l'IA à afficher discrètement (« ✨ … »). */
    @Volatile var onAi: ((String) -> Unit)? = null

    // ---- Abonnements de l'écran (null quand l'appli est en arrière-plan)
    /** (paquet de son, couleur affichée, BPM) */
    @Volatile var onFrame: ((AudioFrame, Int, Int) -> Unit)? = null
    @Volatile var onState: (() -> Unit)? = null
    @Volatile var onError: ((String) -> Unit)? = null

    /**
     * @param phoneSound true = écouter le son du téléphone (captureCode/captureData doivent être remplis)
     * @param knownState état des lampes déjà photographié (aperçu de palette en cours), sinon null
     */
    /**
     * @param areaId / clientKey : zone de divertissement pour le mode fluide (null = mode classique)
     */
    fun start(
        ctx: Context, br: HueBridge, ids: List<String>, phoneSound: Boolean,
        knownState: Map<String, JSONObject>?, areaId: String?, clientKey: String?,
        /** true = séance « DJ seul » : pas de micro, pas de notification, lumière d'origine tant qu'aucune touche n'est jouée. */
        djOnly: Boolean = false,
    ) {
        if (playing) return
        playing = true
        silent = djOnly
        bridge = br
        projection = null
        if (!phoneSound) captureData = null
        val app = ctx.applicationContext
        // Le service "au premier plan" (avec sa notification) garde le micro et le Wi-Fi actifs.
        // En « DJ seul » on n'écoute rien et l'appli reste à l'écran : pas besoin de service.
        if (!djOnly) ContextCompat.startForegroundService(app, Intent(app, ShowService::class.java))
        onState?.invoke()
        TvLight.begin(djOnly)   // l'Ambilight de la TV danse aussi (sans effet si aucune TV n'est associée)
        io.execute {
            // Mode fluide : on récupère la zone (canaux + lampes) avant tout
            var area: EntArea? = null
            if (areaId != null && clientKey != null) {
                area = try { br.entertainmentAreas().firstOrNull { it.id == areaId } } catch (e: Exception) { null }
                if (area == null) onError?.invoke("Zone de divertissement introuvable : mode classique.")
            }
            // Photo de l'état actuel des lampes, pour les remettre comme avant à la fin
            // Mode fluide : les AUTRES lampes des pièces de la zone (celles que le flux ne pilote pas). On ne prend que
            // des lampes à intensité réglable : une prise connectée ne doit pas se mettre à clignoter.
            var extraIds: List<String> = emptyList()
            if (area != null) {
                val zone = area.lightIds.toSet()
                extraIds = try {
                    val dimmable = br.dimmableIds()
                    br.rooms().filter { r -> r.lights.any { it in zone } }.flatMap { it.lights }.distinct()
                        .filter { it !in zone && it in dimmable }
                } catch (e: Exception) { emptyList() }
            }
            val snapIds = if (area != null) area.lightIds + extraIds else ids
            saved = (knownState ?: emptyMap()).let { known ->
                // Ce qu'on connaît déjà (aperçu de palette en cours) + une photo du reste
                val missing = snapIds.filter { it !in known }
                if (missing.isEmpty()) known else known + (try { br.snapshot(missing) } catch (e: Exception) { emptyMap() })
            }

            // Démarrage du flux (mode fluide). En cas d'échec, on retombe sur le mode classique.
            var st: HueStream? = null
            if (area != null && clientKey != null) {
                try {
                    br.setStreaming(area.id, true)
                    streamArea = area.id
                    val hs = HueStream(br.ip, br.user ?: "", clientKey, area.id, area.channels)
                    hs.connect()
                    st = hs
                } catch (e: Exception) {
                    onError?.invoke("Mode fluide indisponible (${e.message ?: "erreur"}) : mode classique.")
                    try { br.setStreaming(area.id, false) } catch (e2: Exception) { }
                    streamArea = null
                }
            }
            stream = st
            fluid = st != null
            onState?.invoke()

            // Son du téléphone : on attend (3 s max) que le service ait créé le jeton de capture
            var mp: MediaProjection? = null
            if (phoneSound) {
                for (i in 0 until 30) {
                    mp = projection
                    if (mp != null || !playing) break
                    Thread.sleep(100)
                }
                if (mp == null && playing) {
                    onError?.invoke("Impossible d'écouter le son du téléphone.")
                    stop(app)
                }
            }
            if (!playing) return@execute   // arrêté entre-temps

            // En mode classique sans lampes choisies mais avec une zone : on prend les lampes de la zone
            val classicIds = if (ids.isEmpty() && area != null) area.lightIds else ids
            // Quelles lampes ne font que du blanc ? Elles danseront aussi, mais tamisées (voir LightShow.whiteLamps)
            val whites = try { br.lamps().filter { !it.color }.map { it.id }.toSet() } catch (e: Exception) { emptySet() }
            // Mode classique : un groupe du pont avec les lampes qui dansent, pour les ordres simultanés (flash, noir, strobo…)
            val gid = if (st == null && classicIds.size > 1) try { br.danceGroup(classicIds) } catch (e: Exception) { null } else null
            val s = LightShow(br, classicIds, st, whites, gid)
            s.onStreamError = { msg -> onError?.invoke(msg); stop(app) }
            s.mode = mode
            s.palette = palette
            s.minBri = minBri
            s.maxBri = maxBri
            // Le second chef d'orchestre (voir show2) : seulement si le flux a bien démarré et qu'il reste des lampes
            var s2: LightShow? = null
            if (st != null && extraIds.isNotEmpty()) {
                val gid2 = if (extraIds.size > 1) try { br.danceGroup(extraIds) } catch (e: Exception) { null } else null
                s2 = LightShow(br, extraIds, null, whites, gid2).also {
                    it.indexOffset = st.channels.size   // pour le solo et les beats : ces lampes viennent APRÈS celles de la zone
                    it.mode = mode; it.palette = palette; it.minBri = minBri; it.maxBri = maxBri
                }
            }
            delayed.clear()
            if (djOnly) {
                // ---- DJ seul : la « lumière de base » de chaque lampe est sa lumière d'origine (photographiée plus haut)
                val who = if (st != null) (area?.lightIds ?: classicIds) else classicIds
                val count = st?.channels?.size ?: classicIds.size
                val base = IntArray(count * 5)
                for (i in 0 until count) {
                    val b = baseOf(if (who.isEmpty()) null else saved[who[i % who.size]])
                    for (k in 0..4) base[i * 5 + k] = b[k]
                }
                s.setIdleBase(base)
                if (s2 != null) {
                    val base2 = IntArray(extraIds.size * 5)
                    for (i in extraIds.indices) { val b = baseOf(saved[extraIds[i]]); for (k in 0..4) base2[i * 5 + k] = b[k] }
                    s2.setIdleBase(base2)
                }
                show = s
                show2 = s2
                analyzer = null
                s.start()
                s2?.start()
                // Pas de micro : un petit fil envoie 40 « images vides » par seconde, juste pour que le moteur
                // regarde les touches et fasse vivre les effets (fondus, strobo, retombée d'un beat…)
                val empty = AudioFrame(0f, 0f, 0f, 0f, false)
                Dj.restamp()   // la touche qui a réveillé le moteur doit produire son effet maintenant
                ticker = Thread({
                    try { while (playing && silent) { handleFrame(empty, s); Thread.sleep(25) } } catch (e: InterruptedException) { }
                }, "dj-seul").apply { start() }
                return@execute
            }
            val a = AudioAnalyzer(
                onFrame = { f -> handleFrame(f, s) },
                onError = { msg ->
                    onError?.invoke(msg)
                    stop(app)
                },
                projection = mp,
            )
            a.sensitivity = sensitivity
            show = s
            show2 = s2
            analyzer = a
            s.start()
            s2?.start()
            a.start()
        }
    }

    /** Appelé par le fil audio pour chaque paquet de son (~43 fois par seconde). */
    private fun handleFrame(f: AudioFrame, s: LightShow) {
        val d = delayMs
        if (d <= 0) {
            play(f, s)
            return
        }
        // Retard : on met le paquet en file d'attente et on joue ceux qui ont "mûri"
        val now = System.currentTimeMillis()
        delayed.addLast(now to f)
        while (delayed.isNotEmpty() && now - delayed.first().first >= d) {
            play(delayed.removeFirst().second, s)
        }
    }

    /**
     * Estimation du tempo : on garde les moments des derniers battements détectés,
     * on prend l'écart médian entre deux (robuste aux battements ratés ou en trop)
     * et on le ramène entre 75 et 170 BPM (doublé ou divisé par deux si besoin).
     */
    private fun noteBeat(now: Long) {
        beatTimes.addLast(now)
        while (beatTimes.size > 16) beatTimes.removeFirst()
        while (beatTimes.isNotEmpty() && now - beatTimes.first() > 10000) beatTimes.removeFirst()
        if (beatTimes.size < 5) return
        val gaps = beatTimes.zipWithNext { a, b -> b - a }.filter { it in 250L..1500L }.sorted()
        if (gaps.size < 4) return
        var b = 60000.0 / gaps[gaps.size / 2]
        while (b < 75) b *= 2
        while (b > 170) b /= 2
        // Lissage pour que l'affichage ne saute pas à chaque battement
        bpm = if (bpm == 0) b.roundToInt() else ((bpm * 3 + b) / 4).roundToInt()
    }

    /** Couleur de chaque lampe en ce moment (vide si rien ne tourne) : sert au visuel de la scène. */
    fun lampColors(): IntArray = show?.screenColors ?: IntArray(0)

    /** Effet suivant (bouton de la notification, mode DJ, enchaînement auto). */
    fun nextMode() {
        val all = Mode.values()
        mode = all[(mode.ordinal + 1) % all.size]
        chainBeats = 0
        onState?.invoke()
    }

    /** Enchaînement auto : combien de battements on reste sur chaque effet. */
    private fun chainLength(m: Mode) = when (m) {
        Mode.STROBE -> 8          // le strobo, c'est fort mais court
        Mode.AMBIANCE -> 0        // l'ambiance douce n'est pas dans l'enchaînement
        else -> 32
    }

    private fun play(f: AudioFrame, s: LightShow) {
        val now = System.currentTimeMillis()
        if (f.beat) noteBeat(now)
        if (beatTimes.isNotEmpty() && now - beatTimes.last() > 10000) { beatTimes.clear(); bpm = 0 }
        val shownBpm = if (tempo.periodMs > 0) tempo.bpm else bpm
        if (shownBpm > 0) s.beatMs = 60000L / shownBpm

        // Tempo tapé : c'est l'horloge qui décide des battements, pas l'analyse du son
        var beat = if (tempo.periodMs > 0) tempo.beatNow() else f.beat
        val rawBeat = beat
        // Demi-tempo : 1 battement sur 2 (on garde le 1er, le 3e, le 5e…)
        if (rawBeat) {
            beatNo++
            if (tempoMul < 0 && beatNo % 2 == 0) beat = false
        }
        // Double tempo : on programme un battement supplémentaire au milieu du temps
        if (tempoMul > 0) {
            if (rawBeat) {
                extraBeatAt = if (shownBpm > 0) now + 30000L / shownBpm else 0L
            } else if (extraBeatAt in 1L..now) {
                beat = true
                extraBeatAt = 0L
            }
        }
        // Enchaînement auto des effets
        if (beat && autoChain) {
            chainBeats++
            val len = chainLength(mode)
            if (len == 0 || chainBeats >= len) {
                var next = mode
                do { next = Mode.values()[(next.ordinal + 1) % Mode.values().size] } while (chainLength(next) == 0)
                mode = next
                chainBeats = 0
                onState?.invoke()
            }
        }
        val frame = if (beat == f.beat) f else f.copy(beat = beat)
        s.onFrame(frame)
        // Les lampes hors zone suivent la même musique (même image du son, même tempo)
        show2?.let { it.beatMs = s.beatMs; it.onFrame(frame) }
        onFrame?.invoke(frame, s.screenColor, shownBpm)
    }

    /**
     * @param cream true = au lieu de remettre les lampes comme avant,
     *              on les passe en lumière crème tamisée (bouton « Stop crème »)
     */
    fun stop(ctx: Context, cream: Boolean = false, forceRestore: Boolean = false) {
        if (!playing) return
        playing = false
        TvLight.end()
        val app = ctx.applicationContext
        app.stopService(Intent(app, ShowService::class.java))
        onState?.invoke()
        // Après une séance « DJ seul », on remet TOUJOURS la lumière d'origine (c'est le principe même du mode)
        // forceRestore : demandé par l'onglet DJ quand on coupe la synchro musique (la lumière d'origine doit revenir,
        // même si le réglage « Remettre comme avant à l'arrêt » est décoché)
        val restoreNow = restore || silent || forceRestore
        silent = false
        io.execute {
            ticker?.interrupt(); ticker?.join(500); ticker = null
            analyzer?.stop(); analyzer = null
            show?.stop(); show = null
            show2?.stop(); show2 = null
            // Fin du flux : on ferme le DTLS et on rend la zone au pont
            stream?.close(); stream = null
            fluid = false
            val area = streamArea
            streamArea = null
            if (area != null) try { bridge?.setStreaming(area, false) } catch (e: Exception) { }
            Dj.reset()
            beatTimes.clear(); bpm = 0
            // On rend le jeton de capture (fin de l'icône "enregistrement" d'Android)
            try { projection?.stop() } catch (e: Exception) { }
            projection = null
            captureData = null
            val br = bridge
            if (br != null && cream) {
                for (id in saved.keys) {
                    try { br.cream(id) } catch (e: Exception) { }
                }
            } else if (restoreNow && br != null) {
                for ((id, st) in saved) {
                    try { br.restore(id, st) } catch (e: Exception) { }
                }
            }
            saved = emptyMap()
        }
    }

    /**
     * Traduit l'état d'origine d'une lampe (tel que le pont le décrit) en « lumière de base » pour le moteur :
     * [teinte 0..65535, saturation 0..254, luminosité 1..254, éteinte 0/1, température de blanc].
     * C'est une approximation : le pont donne les couleurs en coordonnées x,y, le moteur travaille en teinte/saturation.
     * La lumière EXACTE est de toute façon remise à l'arrêt de la séance.
     */
    private fun baseOf(st: JSONObject?): IntArray {
        if (st == null) return intArrayOf(6400, 120, 120, 0, 366)   // lampe inconnue : un blanc chaud moyen
        val off = if (st.optBoolean("on", true)) 0 else 1
        val bri = st.optInt("bri", 254).coerceIn(1, 254)
        val xy = st.optJSONArray("xy")
        if (xy != null && xy.length() >= 2) {
            val hsv = FloatArray(3)
            android.graphics.Color.colorToHSV(Xy.toArgb(xy.optDouble(0, 0.33), xy.optDouble(1, 0.33)), hsv)
            return intArrayOf((hsv[0] / 360f * 65535f).toInt(), (hsv[1] * 254f).toInt(), bri, off, 366)
        }
        // Un blanc : plus il est chaud (ct élevé), plus on le teinte d'orangé
        val ct = st.optInt("ct", 366)
        val warm = ((ct - 153) / 347f).coerceIn(0f, 1f)
        return intArrayOf(6400, (25 + warm * 150).toInt(), bri, off, ct)
    }
}
