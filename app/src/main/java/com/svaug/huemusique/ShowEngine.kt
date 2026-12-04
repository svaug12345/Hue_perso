package com.svaug.huemusique

import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjection
import androidx.core.content.ContextCompat
import org.json.JSONObject
import java.util.concurrent.Executors

/**
 * Le "moteur" du spectacle, indépendant de l'écran : il continue de tourner quand
 * l'appli passe en arrière-plan ou que l'écran s'éteint (grâce à ShowService).
 * L'écran (MainActivity) vient juste s'y abonner pour afficher le visuel.
 */
object ShowEngine {

    /** Un seul fil pour le réseau : démarrage, arrêt et remise en état se font dans l'ordre. */
    private val io = Executors.newSingleThreadExecutor()

    @Volatile var playing = false
        private set

    val tempo = TempoClock()

    @Volatile private var analyzer: AudioAnalyzer? = null
    @Volatile private var show: LightShow? = null
    @Volatile private var bridge: HueBridge? = null
    @Volatile private var saved: Map<String, JSONObject> = emptyMap()

    // ---- Son du téléphone (Deezer…) : autorisation de capture donnée par l'utilisateur
    /** Réponse de la fenêtre Android « Commencer l'enregistrement ? », transmise au service. */
    @Volatile var captureCode = 0
    @Volatile var captureData: Intent? = null
    /** Jeton de capture, créé par le service (Android exige qu'il tourne déjà au premier plan). */
    @Volatile var projection: MediaProjection? = null

    // ---- Réglages, modifiables en direct pendant le spectacle
    @Volatile var mode = Mode.PULSE
        set(v) { field = v; show?.mode = v }
    @Volatile var palette = Palettes.all[0]
        set(v) { field = v; show?.palette = v }
    @Volatile var sensitivity = 0.5f
        set(v) { field = v; analyzer?.sensitivity = v }
    @Volatile var minBri = 1
        set(v) { field = v; show?.minBri = v }
    @Volatile var maxBri = 254
        set(v) { field = v; show?.maxBri = v }
    @Volatile var restore = true
    /** Demi-tempo : on ne garde qu'un battement sur deux (ambiance plus posée). */
    @Volatile var halfTempo = false
    /** Retard des lumières en ms (une enceinte Bluetooth joue le son ~0,2 s en retard). */
    @Volatile var delayMs = 0
    private var beatNo = 0
    /** File d'attente des paquets de son retardés (utilisée uniquement par le fil audio). */
    private val delayed = ArrayDeque<Pair<Long, AudioFrame>>()

    // ---- Abonnements de l'écran (null quand l'appli est en arrière-plan)
    @Volatile var onFrame: ((AudioFrame, Int) -> Unit)? = null
    @Volatile var onState: (() -> Unit)? = null
    @Volatile var onError: ((String) -> Unit)? = null

    /**
     * @param phoneSound true = écouter le son du téléphone (captureCode/captureData doivent être remplis)
     * @param knownState état des lampes déjà photographié (aperçu de palette en cours), sinon null
     */
    fun start(ctx: Context, br: HueBridge, ids: List<String>, phoneSound: Boolean, knownState: Map<String, JSONObject>?) {
        if (playing) return
        playing = true
        bridge = br
        projection = null
        if (!phoneSound) captureData = null
        val app = ctx.applicationContext
        // Le service "au premier plan" (avec sa notification) garde le micro et le Wi-Fi actifs
        ContextCompat.startForegroundService(app, Intent(app, ShowService::class.java))
        onState?.invoke()
        io.execute {
            // Photo de l'état actuel des lampes, pour les remettre comme avant à la fin
            saved = knownState ?: try { br.snapshot(ids) } catch (e: Exception) { emptyMap() }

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

            val s = LightShow(br, ids)
            s.mode = mode
            s.palette = palette
            s.minBri = minBri
            s.maxBri = maxBri
            delayed.clear()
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
            analyzer = a
            s.start()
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

    private fun play(f: AudioFrame, s: LightShow) {
        // Tempo tapé : c'est l'horloge qui décide des battements, pas l'analyse du son
        var beat = if (tempo.periodMs > 0) tempo.beatNow() else f.beat
        // Demi-tempo : 1 battement sur 2 (on garde le 1er, le 3e, le 5e…)
        if (beat) {
            beatNo++
            if (halfTempo && beatNo % 2 == 0) beat = false
        }
        val frame = if (beat == f.beat) f else f.copy(beat = beat)
        s.onFrame(frame)
        onFrame?.invoke(frame, s.screenColor)
    }

    fun stop(ctx: Context) {
        if (!playing) return
        playing = false
        val app = ctx.applicationContext
        app.stopService(Intent(app, ShowService::class.java))
        onState?.invoke()
        val restoreNow = restore
        io.execute {
            analyzer?.stop(); analyzer = null
            show?.stop(); show = null
            // On rend le jeton de capture (fin de l'icône "enregistrement" d'Android)
            try { projection?.stop() } catch (e: Exception) { }
            projection = null
            captureData = null
            val br = bridge
            if (restoreNow && br != null) {
                for ((id, st) in saved) {
                    try { br.restore(id, st) } catch (e: Exception) { }
                }
            }
            saved = emptyMap()
        }
    }
}
