package com.svaug.huemusique

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * L'onglet DJ : on « joue » de la lumière avec les doigts, par-dessus la musique.
 *  - le grand pad : les lampes suivent le doigt (gauche-droite = couleur, haut-bas = luminosité)
 *  - les pastilles : figent une couleur (la musique garde le rythme) ; « Auto » la libère
 *  - quatre touches à MAINTENIR : Flash, Strobo, Noir, Vague
 *  - les effets, pour en changer d'un geste
 */
@Composable
fun DjScreen(model: Model, act: MainActivity) {
    // L'écran reste allumé tant qu'on est sur cet onglet, et on relâche tout en le quittant
    val view = LocalView.current
    DisposableEffect(Unit) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false; Dj.reset() }
    }

    if (!model.playing) {
        // Rien ne tourne : on explique, et on propose de lancer d'ici
        Column(
            Modifier.fillMaxSize().padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
        ) {
            Icon(Ic.Eq, null, Modifier.size(56.dp), tint = SV.Teal)
            Text(
                "Joue de la lumière avec tes doigts", style = MaterialTheme.typography.titleLarge,
                color = SV.Ink, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 20.dp),
            )
            Text(
                "Couleur au doigt, flash, stroboscope, noir, vague… par-dessus la musique. Lance d'abord la musique-lumière.",
                style = MaterialTheme.typography.bodyMedium, color = SV.Muted, textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 8.dp, bottom = 28.dp),
            )
            Button(
                onClick = { act.tryStart() }, modifier = Modifier.height(56.dp), shape = RoundedCornerShape(28.dp),
                colors = ButtonDefaults.buttonColors(containerColor = SV.Teal, contentColor = SV.OnTeal),
                contentPadding = PaddingValues(horizontal = 28.dp),
            ) {
                Icon(Ic.Play, null)
                Spacer(Modifier.width(8.dp))
                Text("Lancer", fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        return
    }

    Column(Modifier.fillMaxSize()) {
        // En-tête : tempo à gauche, arrêt à droite
        Row(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    if (model.bpm > 0) "${model.bpm} BPM" else "… BPM",
                    style = MaterialTheme.typography.headlineSmall, color = SV.Ink,
                )
                Text(
                    if (model.fluid) "Mode fluide" else "Mode classique",
                    style = MaterialTheme.typography.labelSmall, color = SV.Muted,
                )
            }
            Chip("Arrêter", false) { model.stop(act) }
        }

        ColorPad(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 20.dp))

        // Pastilles : figer une des couleurs de l'assortiment en cours.
        // Elles se partagent la largeur (7 au plus) : rien à faire glisser.
        var locked by remember { mutableFloatStateOf(-1f) }
        val p = model.palette()
        val distinct = p.hues.indices.distinctBy { p.hues[it] }   // pas deux fois la même teinte
        // Plus de 7 teintes (palette Fête) : on en garde 7 bien réparties
        val dots = if (distinct.size <= 7) distinct else (0 until 7).map { distinct[it * distinct.size / 7] }
        Row(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            Chip("Auto", locked < 0f) { locked = -1f; Dj.lockHue = -1f }
            for (i in dots) {
                val h = p.hues[i].toFloat()
                // Chaque pastille a sa case de même largeur, mais ne dépasse pas 46 dp (palettes de 2 couleurs)
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    Box(
                        Modifier.widthIn(max = 46.dp).fillMaxWidth().aspectRatio(1f)
                            .then(if (locked == h) Modifier.border(2.5.dp, Color.White, CircleShape) else Modifier)
                            .padding(4.dp).clip(CircleShape).background(hueColor(p.hues[i], p.sats[i]))
                            .clickable { locked = h; Dj.lockHue = h },
                    )
                }
            }
        }

        // Les quatre touches à maintenir (on peut en tenir plusieurs à la fois)
        Row(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            HoldKey("Flash", Modifier.weight(1f)) { Dj.flash = it }
            HoldKey("Strobo", Modifier.weight(1f)) { Dj.strobe = it }
            HoldKey("Noir", Modifier.weight(1f)) { Dj.black = it }
            HoldKey("Vague", Modifier.weight(1f)) { Dj.wave = it }
        }

        // Changer d'effet d'un geste (les puces passent à la ligne, rien à faire glisser)
        FlowRow(
            Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            for (m in Mode.values()) {
                Chip(m.label, model.mode == m) { model.chooseAuto(false); model.chooseMode(m) }
            }
        }
    }
}

/** Le pad : un arc-en-ciel qui s'assombrit vers le bas. Les lampes suivent le doigt tant qu'il est posé. */
@Composable
private fun ColorPad(modifier: Modifier) {
    var finger by remember { mutableStateOf<Offset?>(null) }
    val rainbow = remember { (0..360 step 30).map { Color.hsv(it % 360f, 1f, 1f) } }
    Box(
        modifier
            .clip(RoundedCornerShape(28.dp))
            .drawBehind {
                drawRect(Brush.horizontalGradient(rainbow))
                drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.9f))))
                // Un anneau blanc sous le doigt
                finger?.let { f ->
                    drawCircle(Color.White, 26.dp.toPx(), f, style = Stroke(3.dp.toPx()))
                    drawCircle(Color.White.copy(alpha = 0.25f), 26.dp.toPx(), f)
                }
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    // Position du doigt → couleur (0..360°) et luminosité (haut = fort)
                    fun follow(pos: Offset) {
                        val x = pos.x.coerceIn(0f, size.width.toFloat())
                        val y = pos.y.coerceIn(0f, size.height.toFloat())
                        Dj.hue = (x / size.width * 360f).coerceIn(0f, 359.9f)
                        Dj.level = (1f - y / size.height).coerceIn(0.03f, 1f)
                        finger = Offset(x, y)
                    }
                    follow(down.position)
                    Dj.touching = true
                    while (true) {
                        val e = awaitPointerEvent()
                        val c = e.changes.firstOrNull { it.id == down.id } ?: break
                        if (!c.pressed) break
                        follow(c.position)
                        c.consume()
                    }
                    Dj.touching = false
                    finger = null
                }
            },
    ) {
        if (finger == null) {
            Text(
                "Pose le doigt : les lampes te suivent",
                style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = 0.85f),
                modifier = Modifier.align(Alignment.Center),
            )
        }
    }
}

/** Une touche active tant que le doigt reste posé dessus. */
@Composable
private fun HoldKey(label: String, modifier: Modifier, set: (Boolean) -> Unit) {
    var held by remember { mutableStateOf(false) }
    Box(
        modifier.height(68.dp).clip(RoundedCornerShape(20.dp))
            .background(if (held) SV.Teal else SV.Surface)
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown()
                    held = true; set(true)
                    waitForUpOrCancellation()   // relâché, ou geste annulé : dans les deux cas on coupe
                    held = false; set(false)
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = if (held) SV.OnTeal else SV.Ink)
    }
}
