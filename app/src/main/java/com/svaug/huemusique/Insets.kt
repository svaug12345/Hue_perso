package com.svaug.huemusique

import android.view.View
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

/**
 * Depuis Android 15/16, l'appli s'affiche SOUS la barre d'état (heure, batterie)
 * et SOUS la barre de navigation (◀ ● ■). On ajoute donc à la vue une marge intérieure
 * égale à la hauteur de ces barres (et de l'encoche de la caméra), pour que rien ne soit caché.
 */
fun View.padForSystemBars() {
    val l = paddingLeft
    val t = paddingTop
    val r = paddingRight
    val b = paddingBottom
    ViewCompat.setOnApplyWindowInsetsListener(this) { v, insets ->
        val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
        v.setPadding(l + bars.left, t + bars.top, r + bars.right, b + bars.bottom)
        insets
    }
}
