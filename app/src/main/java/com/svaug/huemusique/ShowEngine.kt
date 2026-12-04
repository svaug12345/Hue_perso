package com.svaug.huemusique

import android.content.Context
import android.content.Intent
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
    private var beatNo = 0

    // ---- Abonnements de l'écran (null quand l'appli est en arrière-plan)
    @Volatile var onFrame: ((AudioFrame, Int) -> Unit)? = null
    @Volatile var onState: (() -> Unit)? = null
    @Volatile var onError: ((String) -> Unit)? = null

    fun start(ctx: Context, br: HueBridge, ids: List<String>) {
        if (playing) return
        playing = true
        bridge = br
        val app = ctx.applicationContext
        // Le service "au premier plan" (avec sa notification) garde le micro et le Wi-Fi actifs
        ContextCompat.startForegroundService(app, Intent(app, ShowService::class.java))
        onState?.invoke()
        io.execute {
            // Photo de l'état actuel des lampes, pour les remettre comme avant à la fin
            saved = try { br.snapshot(ids) } catch (e: Exception) { emptyMap() }
            if (!playing) return@execute   // arrêté entre-temps
            val s = LightShow(br, ids)
            s.mode = mode
            s.palette = palette
            s.minBri = minBri
            s.maxBri = maxBri
            val a = AudioAnalyzer(
                onFrame = { f ->
                    // Tempo tapé : c'est l'horloge qui décide des battements, pas le micro
                    var beat = if (tempo.periodMs > 0) tempo.beatNow() else f.beat
                    // Demi-tempo : 1 battement sur 2 (on garde le 1er, le 3e, le 5e…)
                    if (beat) {
                        beatNo++
                        if (halfTempo && beatNo % 2 == 0) beat = false
                    }
                    val frame = if (beat == f.beat) f else f.copy(beat = beat)
                    s.onFrame(frame)
                    onFrame?.invoke(frame, s.screenColor)
                },
                onError = { msg ->
                    onError?.invoke(msg)
                    stop(app)
                },
            )
            a.sensitivity = sensitivity
            show = s
            analyzer = a
            s.start()
            a.start()
        }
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
