package com.svaug.huemusique

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * La charte SV (thème sombre, teal) : les mêmes couleurs que dans les autres applis.
 * Tout l'habillage de l'appli part d'ici : changer une couleur ici la change partout.
 */
object SV {
    val Bg = Color(0xFF0E1A1C)        // fond de l'appli
    val Surface = Color(0xFF152427)   // cartes
    val Raised = Color(0xFF1B2E31)    // éléments posés sur une carte (boutons discrets)
    val Line = Color(0xFF26393C)      // filets, fond des barres
    val Ink = Color(0xFFE6F1F1)       // texte
    val Muted = Color(0xFF9DB3B5)     // texte secondaire
    val Teal = Color(0xFF3CC2B8)      // la couleur de la marque
    val OnTeal = Color(0xFF062022)    // texte posé sur le teal
    val TealSoft = Color(0xFF1C4245)  // sélection, badges
    val Warm = Color(0xFFF3D9A4)      // "crème" : le blanc chaud du bouton Stop crème
}

/** Couleur d'une palette : teinte en degrés, saturation sur l'échelle Hue (0..254). */
fun hueColor(h: Int, s: Int, v: Float = 1f): Color =
    Color.hsv(((h % 360) + 360) % 360f, (s / 254f).coerceIn(0f, 1f), v.coerceIn(0f, 1f))

/** Les couleurs d'une palette, prêtes à dessiner. */
fun Palette.colors(v: Float = 1f): List<Color> = hues.indices.map { hueColor(hues[it], sats[it], v) }

@Composable
fun HueTheme(content: @Composable () -> Unit) {
    val scheme = darkColorScheme(
        primary = SV.Teal, onPrimary = SV.OnTeal,
        primaryContainer = SV.TealSoft, onPrimaryContainer = SV.Ink,
        secondary = SV.Teal, onSecondary = SV.OnTeal,
        secondaryContainer = SV.TealSoft, onSecondaryContainer = SV.Ink,
        tertiary = SV.Warm, onTertiary = SV.OnTeal,
        background = SV.Bg, onBackground = SV.Ink,
        surface = SV.Bg, onSurface = SV.Ink,
        surfaceVariant = SV.Surface, onSurfaceVariant = SV.Muted,
        surfaceContainerLowest = SV.Bg, surfaceContainerLow = SV.Surface,
        surfaceContainer = SV.Surface, surfaceContainerHigh = SV.Surface,
        surfaceContainerHighest = SV.Line,
        outline = SV.Line, outlineVariant = SV.Line,
        error = Color(0xFFFF8A80), onError = SV.OnTeal,
    )
    // Peu de tailles de texte, bien distinctes : un titre, un sous-titre, le texte, les légendes
    val base = Typography()
    val type = base.copy(
        headlineSmall = TextStyle(fontSize = 24.sp, fontWeight = FontWeight.SemiBold, lineHeight = 30.sp),
        titleLarge = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.SemiBold, lineHeight = 26.sp),
        titleMedium = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold, lineHeight = 22.sp),
        bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 23.sp),
        bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp),
        labelLarge = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold, lineHeight = 20.sp),
        labelMedium = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Medium, lineHeight = 17.sp),
        labelSmall = TextStyle(fontSize = 12.sp, lineHeight = 16.sp),
    )
    val shapes = Shapes(
        extraSmall = RoundedCornerShape(8.dp), small = RoundedCornerShape(12.dp),
        medium = RoundedCornerShape(18.dp), large = RoundedCornerShape(24.dp),
        extraLarge = RoundedCornerShape(28.dp),
    )
    MaterialTheme(colorScheme = scheme, typography = type, shapes = shapes, content = content)
}

/**
 * Les quelques icônes dont l'appli a besoin, dessinées à partir de leur tracé (format SVG, grille 24×24).
 * Ça évite d'embarquer la grosse bibliothèque d'icônes de Google (plusieurs Mo) pour dix dessins.
 */
object Ic {
    private fun icon(d: String) = ImageVector.Builder(
        defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f,
    ).addPath(pathData = addPathNodes(d), fill = SolidColor(Color.Black)).build()

    val Play by lazy { icon("M8,5v14l11,-7z") }
    val Stop by lazy { icon("M6,6h12v12H6z") }
    val Music by lazy { icon("M12,3v10.55c-0.59,-0.34 -1.27,-0.55 -2,-0.55 -2.21,0 -4,1.79 -4,4s1.79,4 4,4 4,-1.79 4,-4V7h4V3h-6z") }
    val Bulb by lazy { icon("M9,21c0,0.55 0.45,1 1,1h4c0.55,0 1,-0.45 1,-1v-1H9v1zM12,2C8.14,2 5,5.14 5,9c0,2.38 1.19,4.47 3,5.74V17c0,0.55 0.45,1 1,1h6c0.55,0 1,-0.45 1,-1v-2.26c1.81,-1.27 3,-3.36 3,-5.74 0,-3.86 -3.14,-7 -7,-7z") }
    val Mic by lazy { icon("M12,14c1.66,0 3,-1.34 3,-3V5c0,-1.66 -1.34,-3 -3,-3S9,3.34 9,5v6c0,1.66 1.34,3 3,3zM17.3,11c0,3 -2.54,5.1 -5.3,5.1S6.7,14 6.7,11H5c0,3.41 2.72,6.23 6,6.72V21h2v-3.28c3.28,-0.48 6,-3.3 6,-6.72h-1.7z") }
    val Moon by lazy { icon("M12,3c-4.97,0 -9,4.03 -9,9s4.03,9 9,9 9,-4.03 9,-9c0,-0.46 -0.04,-0.92 -0.1,-1.36 -0.98,1.37 -2.58,2.26 -4.4,2.26 -2.98,0 -5.4,-2.42 -5.4,-5.4 0,-1.81 0.89,-3.42 2.26,-4.4C12.92,3.04 12.46,3 12,3z") }
    val Sparkle by lazy { icon("M19,9l1.25,-2.75L23,5l-2.75,-1.25L19,1l-1.25,2.75L15,5l2.75,1.25L19,9zM11.5,9.5L9,4 6.5,9.5 1,12l5.5,2.5L9,20l2.5,-5.5L17,12l-5.5,-2.5zM19,15l-1.25,2.75L15,19l2.75,1.25L19,23l1.25,-2.75L23,19l-2.75,-1.25L19,15z") }
    val Eq by lazy { icon("M7,18h2V6H7v12zM11,22h2V2h-2v20zM3,14h2v-4H3v4zM15,18h2V6h-2v12zM19,10v4h2v-4h-2z") }
    val Power by lazy { icon("M13,3h-2v10h2V3zM17.83,5.17l-1.42,1.42C17.99,7.86 19,9.81 19,12c0,3.87 -3.13,7 -7,7s-7,-3.13 -7,-7c0,-2.19 1.01,-4.14 2.58,-5.42L6.17,5.17C4.23,6.82 3,9.26 3,12c0,4.97 4.03,9 9,9s9,-4.03 9,-9c0,-2.74 -1.23,-5.18 -3.17,-6.83z") }
    val Clock by lazy { icon("M11.99,2C6.47,2 2,6.48 2,12s4.47,10 9.99,10C17.52,22 22,17.52 22,12S17.52,2 11.99,2zM12,20c-4.42,0 -8,-3.58 -8,-8s3.58,-8 8,-8 8,3.58 8,8 -3.58,8 -8,8zM12.5,7H11v6l5.25,3.15 0.75,-1.23 -4.5,-2.67z") }
    val Remote by lazy { icon("M15,9H9c-0.55,0 -1,0.45 -1,1v12c0,0.55 0.45,1 1,1h6c0.55,0 1,-0.45 1,-1V10c0,-0.55 -0.45,-1 -1,-1zM12,15c-1.1,0 -2,-0.9 -2,-2s0.9,-2 2,-2 2,0.9 2,2 -0.9,2 -2,2zM7.05,6.05l1.41,1.41C9.37,6.56 10.62,6 12,6s2.63,0.56 3.54,1.46l1.41,-1.41C15.68,4.78 13.93,4 12,4s-3.68,0.78 -4.95,2.05zM12,0C8.96,0 6.21,1.23 4.22,3.22l1.41,1.41C7.26,3.01 9.51,2 12,2s4.74,1.01 6.36,2.64l1.41,-1.41C17.79,1.23 15.04,0 12,0z") }
    val Phone by lazy { icon("M17,1.01L7,1c-1.1,0 -2,0.9 -2,2v18c0,1.1 0.9,2 2,2h10c1.1,0 2,-0.9 2,-2V3c0,-1.1 -0.9,-1.99 -2,-1.99zM17,19H7V5h10v14z") }
}
