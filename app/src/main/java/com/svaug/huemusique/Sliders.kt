package com.svaug.huemusique

import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import kotlin.math.abs

/*
 * Les curseurs de l'appli : un trait fin (4 dp) et une petite poignée ronde, partout les mêmes.
 * La zone sensible au doigt reste haute (32 dp) même si le dessin est fin : facile à attraper.
 *
 * Les valeurs sont des fractions entre 0 et 1 ; chaque écran les convertit dans son unité (%, 1..254…).
 * onChange(valeur, fini) : fini = false pendant le glissement, true au relâchement (ou sur un simple toucher).
 */

private val TRACK = 4.dp     // épaisseur du trait
private val THUMB = 8.dp     // rayon de la poignée
private val TOUCH = 32.dp    // hauteur de la zone sensible

/** Curseur à une poignée. */
@Composable
fun ThinSlider(
    value: Float, onChange: (Float, Boolean) -> Unit,
    modifier: Modifier = Modifier, color: Color = SV.Teal,
) {
    // Pendant qu'on glisse, c'est la position du doigt qui fait foi
    var drag by remember { mutableStateOf<Float?>(null) }
    // Les gestes sont installés une seule fois : ils doivent appeler la DERNIÈRE version de onChange
    val change by rememberUpdatedState(onChange)
    val f = (drag ?: value).coerceIn(0f, 1f)

    Box(
        modifier.fillMaxWidth().height(TOUCH)
            .pointerInput(Unit) {
                val r = THUMB.toPx()
                // Position du doigt → fraction (la poignée ne sort jamais du trait : on retire son rayon de chaque côté)
                fun at(x: Float) = ((x - r) / (size.width - 2 * r)).coerceIn(0f, 1f)
                detectTapGestures { pos -> change(at(pos.x), true) }
            }
            .pointerInput(Unit) {
                val r = THUMB.toPx()
                fun at(x: Float) = ((x - r) / (size.width - 2 * r)).coerceIn(0f, 1f)
                // Glissement HORIZONTAL seulement : un geste vertical continue de faire défiler la page
                detectHorizontalDragGestures(
                    onDragStart = { pos -> drag = at(pos.x) },
                    onDragEnd = { drag?.let { change(it, true) }; drag = null },
                    onDragCancel = { drag = null },
                ) { ch, _ ->
                    ch.consume()
                    val v = at(ch.position.x)
                    drag = v
                    change(v, false)
                }
            }
            .drawBehind {
                val r = THUMB.toPx()
                val y = size.height / 2
                val x = r + f * (size.width - 2 * r)
                drawLine(SV.Line, Offset(r, y), Offset(size.width - r, y), TRACK.toPx(), StrokeCap.Round)
                drawLine(color, Offset(r, y), Offset(x, y), TRACK.toPx(), StrokeCap.Round)
                // La poignée grossit un peu quand on la tient
                drawCircle(color, if (drag != null) r * 1.35f else r, Offset(x, y))
            },
    )
}

/** Curseur à deux poignées (un plancher et un plafond). On attrape la poignée la plus proche du doigt. */
@Composable
fun ThinRangeSlider(
    low: Float, high: Float, onChange: (Float, Float, Boolean) -> Unit,
    modifier: Modifier = Modifier, color: Color = SV.Teal,
) {
    val change by rememberUpdatedState(onChange)
    val lo by rememberUpdatedState(low.coerceIn(0f, 1f))
    val hi by rememberUpdatedState(high.coerceIn(0f, 1f))
    // Poignée tenue : 0 = plancher, 1 = plafond, -1 = aucune
    var held by remember { mutableIntStateOf(-1) }

    Box(
        modifier.fillMaxWidth().height(TOUCH)
            .pointerInput(Unit) {
                val r = THUMB.toPx()
                fun at(x: Float) = ((x - r) / (size.width - 2 * r)).coerceIn(0f, 1f)
                // La poignée la plus proche ; à égalité (poignées superposées), on prend celle du côté du doigt
                fun nearest(v: Float) = if (abs(v - lo) < abs(v - hi) || (abs(v - lo) == abs(v - hi) && v < lo)) 0 else 1
                detectTapGestures { pos ->
                    val v = at(pos.x)
                    if (nearest(v) == 0) change(v.coerceAtMost(hi), hi, true) else change(lo, v.coerceAtLeast(lo), true)
                }
            }
            .pointerInput(Unit) {
                val r = THUMB.toPx()
                fun at(x: Float) = ((x - r) / (size.width - 2 * r)).coerceIn(0f, 1f)
                fun nearest(v: Float) = if (abs(v - lo) < abs(v - hi) || (abs(v - lo) == abs(v - hi) && v < lo)) 0 else 1
                detectHorizontalDragGestures(
                    onDragStart = { pos -> held = nearest(at(pos.x)) },
                    onDragEnd = { change(lo, hi, true); held = -1 },
                    onDragCancel = { held = -1 },
                ) { ch, _ ->
                    ch.consume()
                    val v = at(ch.position.x)
                    // Le plancher ne dépasse jamais le plafond, et inversement
                    if (held == 0) change(v.coerceAtMost(hi), hi, false) else change(lo, v.coerceAtLeast(lo), false)
                }
            }
            .drawBehind {
                val r = THUMB.toPx()
                val y = size.height / 2
                val w = size.width - 2 * r
                val xl = r + lo * w
                val xh = r + hi * w
                drawLine(SV.Line, Offset(r, y), Offset(size.width - r, y), TRACK.toPx(), StrokeCap.Round)
                drawLine(color, Offset(xl, y), Offset(xh, y), TRACK.toPx(), StrokeCap.Round)
                drawCircle(color, if (held == 0) r * 1.35f else r, Offset(xl, y))
                drawCircle(color, if (held == 1) r * 1.35f else r, Offset(xh, y))
            },
    )
}
