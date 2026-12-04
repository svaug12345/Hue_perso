package com.svaug.huemusique

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * L'accueil : connecter le pont Hue, une étape à la fois, avec une seule action par écran.
 *   START     → « Chercher mon pont »
 *   SEARCHING → recherche sur le Wi-Fi
 *   CHOOSE    → plusieurs ponts trouvés : lequel ?
 *   WAITING   → « Appuie sur le bouton du pont » + compte à rebours de 30 s
 *   MANUAL    → saisie de l'adresse du pont (si la recherche échoue)
 * Sert aussi à « Changer de pont » depuis les réglages (le retour d'Android referme alors l'écran).
 */
@Composable
fun Onboarding(model: Model) {
    val pair = model.pair
    // Au tout premier lancement, l'étape est IDLE alors qu'il n'y a pas de pont : on affiche l'accueil
    val step = if (pair.step == PairStep.IDLE) PairStep.START else pair.step

    Box(Modifier.fillMaxSize()) {
        Aurora(Modifier.fillMaxSize())
        Column(
            Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 28.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.weight(1f))
            when (step) {
                PairStep.WAITING -> Countdown(pair.left)
                PairStep.SEARCHING -> CircularProgressIndicator(modifier = Modifier.size(72.dp), color = SV.Teal, strokeWidth = 5.dp)
                else -> Icon(Ic.Bulb, null, Modifier.size(72.dp), tint = SV.Teal)
            }
            Spacer(Modifier.height(28.dp))
            Text(
                when (step) {
                    PairStep.SEARCHING -> "Je cherche ton pont Hue…"
                    PairStep.CHOOSE -> "Quel pont ?"
                    PairStep.WAITING -> "Appuie sur le bouton du pont"
                    PairStep.MANUAL -> "Adresse du pont"
                    else -> "Fais danser tes lampes"
                },
                style = MaterialTheme.typography.headlineSmall, color = SV.Ink, textAlign = TextAlign.Center,
            )
            Text(
                when (step) {
                    PairStep.SEARCHING -> "Le téléphone doit être sur le Wi-Fi de la maison."
                    PairStep.CHOOSE -> "Plusieurs ponts répondent sur ce réseau."
                    PairStep.WAITING -> "Le gros bouton rond au centre du pont (${pair.ip}). L'appli s'y connecte dès que tu as appuyé."
                    PairStep.MANUAL -> pair.error ?: "Dans l'appli Philips Hue : Paramètres → Ponts Hue → ⓘ à côté du pont."
                    else -> "Hue Musique synchronise tes ampoules Philips Hue avec la musique. Première étape : connecter ton pont Hue."
                },
                style = MaterialTheme.typography.bodyLarge, color = SV.Muted, textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 10.dp),
            )
            Spacer(Modifier.weight(1f))

            // Bas de l'écran : l'action de l'étape
            when (step) {
                PairStep.START -> {
                    Primary("Chercher mon pont") { model.searchBridge() }
                    Secondary("Saisir son adresse") { model.askManualIp() }
                    if (model.bridge != null) Secondary("Annuler") { model.closePairing() }
                }
                PairStep.CHOOSE -> {
                    for (ip in pair.ips) Primary(ip) { model.pairWith(ip) }
                    Secondary("Annuler") { model.closePairing() }
                }
                PairStep.MANUAL -> {
                    var ip by remember { mutableStateOf(pair.ip) }
                    OutlinedTextField(
                        ip, { ip = it.trim() }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text("ex. 192.168.1.20") }, shape = RoundedCornerShape(18.dp),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                        keyboardActions = KeyboardActions(onGo = { if (ip.isNotEmpty()) model.pairWith(ip) }),
                    )
                    Spacer(Modifier.height(12.dp))
                    Primary("Connecter") { if (ip.isNotEmpty()) model.pairWith(ip) }
                    Secondary("Relancer la recherche") { model.searchBridge() }
                    if (model.bridge != null) Secondary("Annuler") { model.closePairing() }
                }
                else -> Secondary("Annuler") { model.closePairing() }
            }
        }
    }
}

@Composable
private fun Primary(text: String, onClick: () -> Unit) {
    Button(
        onClick = onClick, modifier = Modifier.fillMaxWidth().padding(top = 8.dp).height(58.dp),
        shape = RoundedCornerShape(29.dp),
        colors = ButtonDefaults.buttonColors(containerColor = SV.Teal, contentColor = SV.OnTeal),
        contentPadding = PaddingValues(horizontal = 24.dp),
    ) { Text(text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold) }
}

@Composable
private fun Secondary(text: String, onClick: () -> Unit) {
    Text(
        text, style = MaterialTheme.typography.labelLarge, color = SV.Muted, textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp).clip(RoundedCornerShape(24.dp))
            .clickable(onClick = onClick).padding(vertical = 14.dp),
    )
}

/** Le compte à rebours : un anneau qui se vide en 30 s, avec les secondes au milieu. */
@Composable
private fun Countdown(left: Int) {
    Box(Modifier.size(112.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val w = 7.dp.toPx()
            val inset = Offset(w / 2, w / 2)
            val box = Size(size.width - w, size.height - w)
            drawArc(SV.Line, 0f, 360f, false, inset, box, style = Stroke(w))
            drawArc(SV.Teal, -90f, 360f * left / 30f, false, inset, box, style = Stroke(w, cap = StrokeCap.Round))
        }
        Text("$left", fontSize = 36.sp, fontWeight = FontWeight.Bold, color = SV.Ink)
    }
}

/** Fond de l'accueil : trois grands halos de couleur qui dérivent lentement (l'esprit de la scène). */
@Composable
private fun Aurora(modifier: Modifier) {
    val clock = rememberInfiniteTransition(label = "accueil")
    val phase = clock.animateFloat(0f, 1f, infiniteRepeatable(tween(16000, easing = LinearEasing)), label = "dérive")
    val colors = remember { listOf(SV.Teal, Color(0xFF7A5CFF), Color(0xFFFF5C8A)) }
    Canvas(modifier) {
        if (size.width <= 0f || size.height <= 0f) return@Canvas
        val two = 2f * PI.toFloat()
        val ph = phase.value
        for (i in colors.indices) {
            val cx = size.width * (0.5f + 0.38f * sin((ph + i / 3f) * two))
            val cy = size.height * (0.30f + 0.12f * cos((ph * 2f + i * 0.4f) * two))
            val r = size.width * 0.75f
            drawCircle(
                Brush.radialGradient(listOf(colors[i].copy(alpha = 0.26f), Color.Transparent), Offset(cx, cy), r),
                r, Offset(cx, cy), blendMode = BlendMode.Plus,
            )
        }
    }
}
