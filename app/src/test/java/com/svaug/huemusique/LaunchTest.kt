package com.svaug.huemusique

import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * Test de démarrage : ouvre vraiment l'appli dans un Android simulé (Robolectric), sur le serveur de compilation.
 * Une erreur au lancement arrête tout AVANT la publication (c'est arrivé avec la v3.16.0).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LaunchTest {

    /** Premier lancement, sans aucun réglage enregistré. */
    @Test fun ouvre() {
        assertNotNull(Robolectric.buildActivity(MainActivity::class.java).setup().get())
    }

    /** Lancement avec un pont et une TV déjà associés (adresses fictives). */
    @Test fun ouvreAvecPontEtTv() {
        val app: Context = RuntimeEnvironment.getApplication()
        app.getSharedPreferences("hue", Context.MODE_PRIVATE).edit()
            .putString("ip", "127.0.0.1").putString("user", "test")
            .putString("tvIp", "127.0.0.1").putString("tvUser", "test").putString("tvKey", "test").commit()
        // Le Model est unique pour toute l'appli : on efface celui du test précédent
        Model::class.java.getDeclaredField("inst").apply { isAccessible = true }.set(null, null)
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        assertEquals("127.0.0.1", Model.get(a).tvIp)
        // Ouvre aussi les réglages, où se trouve la carte de la TV
        Model.get(a).showSettings = true
        org.robolectric.shadows.ShadowLooper.idleMainLooper()
    }
}
