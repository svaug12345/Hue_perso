package com.svaug.huemusique

import android.app.Activity
import android.content.Intent
import android.net.Uri
import com.google.android.play.core.appupdate.AppUpdateManagerFactory
import com.google.android.play.core.appupdate.AppUpdateOptions
import com.google.android.play.core.install.model.AppUpdateType
import com.google.android.play.core.install.model.UpdateAvailability

/**
 * Chercher une mise à jour depuis l'appli (Réglages → L'application).
 *
 * On demande directement à GOOGLE PLAY (bibliothèque officielle « in-app updates ») : c'est lui qui sait quelle
 * version il peut réellement installer sur ce téléphone, y compris pour un test fermé. S'il y en a une, Google Play
 * affiche son propre écran de mise à jour par-dessus l'appli, la télécharge, l'installe et relance l'appli.
 *
 * Limite : ça ne marche que si l'appli a été installée PAR Google Play. Installée à la main (fichier APK),
 * Google Play répond par une erreur ; on propose alors d'ouvrir sa fiche.
 */
object Updates {
    /** Numéro arbitraire qui identifie notre demande auprès d'Android (on n'attend pas de réponse en retour). */
    private const val REQUEST = 4201

    /** Vrai dans la variante « essai » (installée depuis GitHub, à côté de la version Google Play). */
    val essai get() = BuildConfig.BUILD_TYPE == "essai"

    /** Lien fixe vers le dernier fichier APK « essai » publié sur GitHub. */
    private const val ESSAI_APK = "https://github.com/svaug12345/Hue_perso/releases/latest/download/HueMusique-essai.apk"

    /**
     * Variante « essai » : Google Play ne la connaît pas, on demande donc à GITHUB quelle est la dernière version publiée.
     * Si elle est plus récente, on ouvre le téléchargement du fichier APK dans le navigateur ; il reste à l'ouvrir
     * pour l'installer par-dessus (Android demande une fois d'autoriser l'installation depuis le navigateur).
     */
    private fun checkGithub(act: Activity, model: Model) {
        Thread {
            // Le réseau est interdit sur le fil principal d'Android : on travaille sur un fil à part
            val msg = try {
                val req = okhttp3.Request.Builder().url("https://api.github.com/repos/svaug12345/Hue_perso/releases/latest").build()
                val body = okhttp3.OkHttpClient().newCall(req).execute().use { it.body?.string() ?: "" }
                val latest = org.json.JSONObject(body).optString("tag_name").removePrefix("v")     // ex. "3.7.2"
                val mine = BuildConfig.VERSION_NAME.removeSuffix("-essai")
                when {
                    latest.isBlank() -> "GitHub n'a pas répondu. Réessaie dans un instant."
                    latest == mine -> "L'appli est à jour (version $mine)."
                    else -> {
                        act.runOnUiThread {
                            try { act.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(ESSAI_APK))) } catch (e: Exception) { }
                        }
                        "Version $latest disponible (installée : $mine). Le téléchargement s'ouvre dans le navigateur : ouvre ensuite le fichier pour l'installer."
                    }
                }
            } catch (e: Exception) {
                "Recherche impossible : ${e.message ?: "pas de réseau"}"
            }
            act.runOnUiThread { model.updateState = msg }
        }.start()
    }

    fun check(act: Activity, model: Model) {
        model.updateState = "Recherche en cours…"
        if (essai) { checkGithub(act, model); return }
        val manager = AppUpdateManagerFactory.create(act)
        manager.appUpdateInfo
            .addOnSuccessListener { info ->
                val available = info.updateAvailability() == UpdateAvailability.UPDATE_AVAILABLE ||
                    // « déjà en cours » : une mise à jour lancée plus tôt a été interrompue, on la reprend
                    info.updateAvailability() == UpdateAvailability.DEVELOPER_TRIGGERED_UPDATE_IN_PROGRESS
                if (!available) {
                    model.updateState = "L'appli est à jour (version ${BuildConfig.VERSION_NAME})."
                    return@addOnSuccessListener
                }
                model.updateState = "Mise à jour disponible (n° ${info.availableVersionCode()}, installée : n° ${BuildConfig.VERSION_CODE})."
                try {
                    if (info.isUpdateTypeAllowed(AppUpdateType.IMMEDIATE)) {
                        // Google Play prend la main : téléchargement, installation, puis relance de l'appli
                        manager.startUpdateFlowForResult(info, act, AppUpdateOptions.newBuilder(AppUpdateType.IMMEDIATE).build(), REQUEST)
                    } else openStore(act)
                } catch (e: Exception) {
                    openStore(act)
                }
            }
            .addOnFailureListener {
                // Cas typique : appli installée à la main, ou pas de réseau
                model.updateState = "Google Play n'a pas répondu (appli installée hors Google Play, ou pas de réseau). Ouvre la fiche Google Play pour vérifier."
            }
    }

    /** Ouvre la fiche de l'appli dans Google Play (ou dans le navigateur s'il n'y a pas Google Play). */
    fun openStore(act: Activity) {
        val id = "com.svaug.huemusique"   // toujours la fiche de la vraie appli, même depuis la variante « essai »
        try {
            act.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$id")))
        } catch (e: Exception) {
            try { act.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=$id"))) } catch (e2: Exception) { }
        }
    }
}
