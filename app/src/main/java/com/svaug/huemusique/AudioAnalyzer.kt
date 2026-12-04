package com.svaug.huemusique

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.projection.MediaProjection
import android.os.Build
import androidx.annotation.RequiresApi
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Ce que l'oreille de l'appli a entendu pendant ~23 ms de son.
 * bass / mid / treble / level sont ramenés entre 0 et 1 ; beat = un battement vient de tomber.
 */
data class AudioFrame(val bass: Float, val mid: Float, val treble: Float, val level: Float, val beat: Boolean)

/**
 * Écoute le micro en continu et analyse la musique :
 *  1. on lit 1024 échantillons (44 100 par seconde → un paquet toutes les 23 ms)
 *  2. une FFT (transformée de Fourier) découpe ce son en fréquences
 *  3. on regroupe en 3 bandes : basses (43-170 Hz), médiums (170-2000 Hz), aigus (2-8 kHz)
 *  4. battement = les basses dépassent nettement leur moyenne de la dernière seconde
 */
class AudioAnalyzer(
    private val onFrame: (AudioFrame) -> Unit,
    private val onError: (String) -> Unit,
    /** null = on écoute le micro ; sinon on "copie" le son joué par les autres applis (Deezer…). */
    private val projection: MediaProjection? = null,
) {
    /** 0 = ne réagit qu'aux gros coups de basse, 1 = réagit à presque tout. */
    @Volatile var sensitivity = 0.5f

    @Volatile private var running = false
    private var thread: Thread? = null

    companion object {
        const val RATE = 44100
        const val N = 1024          // taille d'un paquet (puissance de 2 pour la FFT)
        const val HISTORY = 43      // 43 paquets ≈ 1 seconde de mémoire
        const val MIN_BEAT_GAP_MS = 280L   // pas plus de ~210 battements par minute
    }

    fun start() {
        if (running) return
        running = true
        thread = Thread({ loop() }, "audio").apply { start() }
    }

    fun stop() {
        running = false
        thread?.join(800)
        thread = null
    }

    // La permission micro est vérifiée par MainActivity avant de lancer l'écoute
    @SuppressLint("MissingPermission")
    private fun loop() {
        val minBuf = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val rec = try {
            if (projection != null && Build.VERSION.SDK_INT >= 29) phoneRecorder(projection, max(minBuf, N * 4))
            else AudioRecord(MediaRecorder.AudioSource.MIC, RATE, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT, max(minBuf, N * 4))
        } catch (e: Exception) {
            running = false; onError("Micro indisponible : ${e.message}"); return
        }
        if (rec.state != AudioRecord.STATE_INITIALIZED) {
            rec.release(); running = false; onError("Micro indisponible (une autre appli l'utilise ?)"); return
        }

        val pcm = ShortArray(N)
        val re = FloatArray(N)
        val im = FloatArray(N)
        // Fenêtre de Hann : adoucit les bords du paquet pour une FFT plus propre
        val window = FloatArray(N) { (0.5 - 0.5 * cos(2 * PI * it / (N - 1))).toFloat() }

        val history = FloatArray(HISTORY)
        var hIdx = 0
        var hCount = 0
        var prevBass = 0f
        var lastBeat = 0L
        // "Plafonds" qui s'adaptent au volume : la musique forte ou douce donne toujours 0 → 1
        var bassPeak = 1f
        var midPeak = 1f
        var treblePeak = 1f
        var levelPeak = 0.02f

        rec.startRecording()
        try {
            while (running) {
                val r = rec.read(pcm, 0, N)
                if (r < 0) { onError("Le micro a décroché"); break }
                if (r < N) continue

                // 1. Volume global (RMS) + préparation de la FFT
                var sum = 0.0
                for (i in 0 until N) {
                    val v = pcm[i] / 32768f
                    sum += v * v
                    re[i] = v * window[i]
                    im[i] = 0f
                }
                val rms = sqrt(sum / N).toFloat()

                // 2. FFT
                fft(re, im)

                // 3. Énergie moyenne de chaque bande (une case = 44100/1024 ≈ 43 Hz)
                fun band(a: Int, b: Int): Float {
                    var s = 0f
                    for (k in a..b) s += sqrt(re[k] * re[k] + im[k] * im[k])
                    return s / (b - a + 1)
                }
                val bass = band(1, 4)
                val mid = band(5, 46)
                val treble = band(47, 185)

                // Les plafonds redescendent doucement (0,5 % par paquet) et remontent tout de suite
                bassPeak = max(max(bassPeak * 0.995f, bass), 0.5f)
                midPeak = max(max(midPeak * 0.995f, mid), 0.2f)
                treblePeak = max(max(treblePeak * 0.995f, treble), 0.1f)
                levelPeak = max(max(levelPeak * 0.997f, rms), 0.02f)

                // Silence (pièce calme) : on ne fait rien danser
                val silent = rms < 0.003f

                // 4. Détection du battement
                var mean = 0f
                for (k in 0 until hCount) mean += history[k]
                mean = if (hCount > 0) mean / hCount else bass
                val factor = 1.6f - 0.5f * sensitivity.coerceIn(0f, 1f)   // 1,6 (peu sensible) → 1,1 (très)
                val now = System.currentTimeMillis()
                val beat = !silent && hCount >= HISTORY / 2 &&
                    bass > mean * factor && bass > prevBass &&
                    now - lastBeat > MIN_BEAT_GAP_MS
                if (beat) lastBeat = now

                history[hIdx] = bass
                hIdx = (hIdx + 1) % HISTORY
                if (hCount < HISTORY) hCount++
                prevBass = bass

                onFrame(
                    AudioFrame(
                        bass = if (silent) 0f else (bass / bassPeak).coerceIn(0f, 1f),
                        mid = if (silent) 0f else (mid / midPeak).coerceIn(0f, 1f),
                        treble = if (silent) 0f else (treble / treblePeak).coerceIn(0f, 1f),
                        level = if (silent) 0f else (rms / levelPeak).coerceIn(0f, 1f),
                        beat = beat,
                    )
                )
            }
        } finally {
            try { rec.stop() } catch (e: Exception) { }
            rec.release()
            running = false
        }
    }

    /**
     * Enregistreur branché sur le son du téléphone (Android 10+, "AudioPlaybackCapture") :
     * on reçoit une copie du son des applis de musique, de jeux… Sauf celles qui l'interdisent.
     * Le son continue de sortir normalement (haut-parleur, casque, enceinte Bluetooth).
     */
    @RequiresApi(29)
    @SuppressLint("MissingPermission")
    private fun phoneRecorder(mp: MediaProjection, bufBytes: Int): AudioRecord {
        val cfg = AudioPlaybackCaptureConfiguration.Builder(mp)
            .addMatchingUsage(AudioAttributes.USAGE_MEDIA)     // musique, vidéos
            .addMatchingUsage(AudioAttributes.USAGE_GAME)
            .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
            .build()
        val fmt = AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(RATE)
            .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
            .build()
        return AudioRecord.Builder()
            .setAudioPlaybackCaptureConfig(cfg)
            .setAudioFormat(fmt)
            .setBufferSizeInBytes(bufBytes)
            .build()
    }

    /** FFT classique (Cooley-Tukey, en place). re = partie réelle, im = partie imaginaire. */
    private fun fft(re: FloatArray, im: FloatArray) {
        val n = re.size
        // a) Réordonner les cases ("bit reversal")
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while ((j and bit) != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j xor bit
            if (i < j) {
                var t = re[i]; re[i] = re[j]; re[j] = t
                t = im[i]; im[i] = im[j]; im[j] = t
            }
        }
        // b) Combiner par blocs de 2, 4, 8… jusqu'à n
        var len = 2
        while (len <= n) {
            val ang = -2 * PI / len
            val wr = cos(ang).toFloat()
            val wi = sin(ang).toFloat()
            val half = len / 2
            var i = 0
            while (i < n) {
                var cr = 1f
                var ci = 0f
                for (k in 0 until half) {
                    val a = i + k
                    val b = a + half
                    val xr = re[b] * cr - im[b] * ci
                    val xi = re[b] * ci + im[b] * cr
                    re[b] = re[a] - xr; im[b] = im[a] - xi
                    re[a] += xr; im[a] += xi
                    val ncr = cr * wr - ci * wi
                    ci = cr * wi + ci * wr
                    cr = ncr
                }
                i += len
            }
            len = len shl 1
        }
    }
}
