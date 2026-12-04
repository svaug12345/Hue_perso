package com.svaug.huemusique

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat

/**
 * Service "au premier plan" : tant qu'il tourne (avec sa notification),
 * Android laisse l'appli utiliser le micro même écran éteint ou appli fermée.
 * Il garde aussi le processeur et le Wi-Fi éveillés pour parler au pont.
 * Le spectacle lui-même est dans ShowEngine.
 */
class ShowService : Service() {

    companion object {
        const val ACTION_STOP = "com.svaug.huemusique.STOP"
        const val ACTION_NEXT = "com.svaug.huemusique.NEXT"
        const val ACTION_CREAM = "com.svaug.huemusique.CREAM"
        private const val CHANNEL = "spectacle"
        private const val NOTIF_ID = 1
    }

    private var wake: PowerManager.WakeLock? = null
    private var wifi: WifiManager.WifiLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Bouton "Arrêter" de la notification
        if (intent?.action == ACTION_CREAM) {
            ShowEngine.stop(this, cream = true)
            stopSelf()
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_STOP) {
            ShowEngine.stop(this)
            stopSelf()
            return START_NOT_STICKY
        }
        // Bouton "Effet suivant" de la notification
        if (intent?.action == ACTION_NEXT) {
            ShowEngine.nextMode()
            return START_NOT_STICKY
        }

        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Spectacle en cours", NotificationManager.IMPORTANCE_LOW)
        )
        // Toucher la notification = revenir dans l'appli
        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE
        )
        val stop = PendingIntent.getService(
            this, 1,
            Intent(this, ShowService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE
        )
        val next = PendingIntent.getService(
            this, 2,
            Intent(this, ShowService::class.java).setAction(ACTION_NEXT),
            PendingIntent.FLAG_IMMUTABLE
        )
        val cream = PendingIntent.getService(
            this, 3,
            Intent(this, ShowService::class.java).setAction(ACTION_CREAM),
            PendingIntent.FLAG_IMMUTABLE
        )
        val notif = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle("Hue Musique")
            .setContentText("Les lampes dansent sur la musique 🎶")
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(0, "Effet suivant", next)
            .addAction(0, "Arrêter", stop)
            .addAction(0, "Crème", cream)
            .build()
        // Type "microphone" : obligatoire depuis Android 14 pour écouter en arrière-plan.
        // + type "mediaProjection" si on écoute le son du téléphone (Deezer…)
        val capture = ShowEngine.captureData
        var type = ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        if (capture != null && Build.VERSION.SDK_INT >= 29) type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
        ServiceCompat.startForeground(this, NOTIF_ID, notif, type)

        // Le jeton de capture ne peut être créé qu'une fois le service au premier plan (Android 14)
        if (capture != null && ShowEngine.projection == null) {
            try {
                val mpm = getSystemService(MediaProjectionManager::class.java)
                val mp = mpm.getMediaProjection(ShowEngine.captureCode, capture) ?: throw IllegalStateException("capture refusée")
                // Si Android coupe la capture (ex. : l'utilisateur la stoppe depuis la barre d'état), on arrête tout
                mp.registerCallback(object : MediaProjection.Callback() {
                    override fun onStop() { ShowEngine.stop(this@ShowService) }
                }, Handler(Looper.getMainLooper()))
                ShowEngine.projection = mp
            } catch (e: Exception) {
                // ShowEngine verra qu'il n'y a pas de jeton et préviendra l'utilisateur
            }
        }

        if (wake == null) {
            val pm = getSystemService(POWER_SERVICE) as PowerManager
            wake = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "huemusique:spectacle").apply {
                acquire(6 * 60 * 60 * 1000L)   // sécurité : 6 h maximum
            }
        }
        if (wifi == null) {
            val wm = applicationContext.getSystemService(WIFI_SERVICE) as WifiManager
            val wifiMode = if (Build.VERSION.SDK_INT >= 29) WifiManager.WIFI_MODE_FULL_LOW_LATENCY
                           else WifiManager.WIFI_MODE_FULL_HIGH_PERF
            wifi = wm.createWifiLock(wifiMode, "huemusique").apply { acquire() }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        wake?.let { if (it.isHeld) it.release() }
        wifi?.let { if (it.isHeld) it.release() }
        wake = null
        wifi = null
        super.onDestroy()
    }
}
