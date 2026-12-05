package com.svaug.huemusique

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.json.JSONObject

/** Les teintes proposées en pastilles : trois blancs, puis cinq couleurs (8 en tout : assez grosses pour le doigt). */
private val TINTS: List<Pair<Color, JSONObject>> = listOf(
    SV.Warm to JSONObject().put("ct", 400),              // crème : blanc très chaud (2 500 K)
    Color(0xFFFFF4E0) to JSONObject().put("ct", 300),    // blanc neutre (3 300 K)
    Color(0xFFDDEBFF) to JSONObject().put("ct", 180),    // blanc froid, lumière du jour (5 500 K)
) + listOf(0, 30, 120, 225, 285).map { h ->   // rouge, orange, vert, bleu, violet
    Color.hsv(h.toFloat(), 0.85f, 1f) to JSONObject().put("hue", h * 65535 / 360).put("sat", 254)
}

val switchColors
    @Composable get() = SwitchDefaults.colors(
        checkedThumbColor = SV.OnTeal, checkedTrackColor = SV.Teal,
        uncheckedThumbColor = SV.Muted, uncheckedTrackColor = SV.Line, uncheckedBorderColor = SV.Line,
    )

val sliderColors
    @Composable get() = SliderDefaults.colors(
        thumbColor = SV.Teal, activeTrackColor = SV.Teal, inactiveTrackColor = SV.Line,
        activeTickColor = Color.Transparent, inactiveTickColor = Color.Transparent,
    )

/**
 * L'onglet Maison : les lumières à la main, pièce par pièce (sans musique).
 *
 * Deux niveaux bien distincts :
 *  - la PIÈCE = une carte : pastille d'état (dorée si allumée), nom, interrupteur, variateur
 *  - ses LAMPES = un encart plus sombre À L'INTÉRIEUR de la carte, qu'on déplie en touchant la pièce
 * Repliée, une pièce ne montre que l'essentiel : la liste de la maison tient sur un écran.
 */
@Composable
fun HomeScreen(model: Model) {
    // À chaque arrivée sur l'onglet, on relit l'état réel des lampes sur le pont
    LaunchedEffect(Unit) { model.loadLights() }
    val groups = model.groups()
    val lit = groups.count { (room, members) -> roomIsOn(model, room, members) }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Column {
                Text("Maison", style = MaterialTheme.typography.headlineSmall, color = SV.Ink)
                Text(
                    when {
                        model.playing -> "La musique-lumière tourne : elle garde la main sur les lampes qui dansent."
                        model.lamps == null -> " "
                        lit == 0 -> "Tout est éteint."
                        lit == 1 -> "1 pièce allumée sur ${groups.size}."
                        else -> "$lit pièces allumées sur ${groups.size}."
                    },
                    style = MaterialTheme.typography.labelMedium, color = SV.Muted, modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
        // Deux raccourcis pour toute la maison
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                BigAction("Tout éteindre", Ic.Power, SV.Ink, Modifier.weight(1f)) { model.allOff() }
                BigAction("Tout en crème", Ic.Moon, SV.Warm, Modifier.weight(1f)) { model.allCream() }
            }
        }
        when {
            model.lamps == null && model.loadError == null ->
                item { Box(Modifier.fillMaxWidth().padding(40.dp), Alignment.Center) { CircularProgressIndicator(color = SV.Teal) } }
            model.lamps == null ->
                item {
                    Column(Modifier.fillMaxWidth().padding(vertical = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(model.loadError ?: "", style = MaterialTheme.typography.bodyMedium, color = SV.Muted, textAlign = TextAlign.Center)
                        Spacer(Modifier.height(12.dp))
                        Chip("Réessayer", true) { model.loadLights() }
                    }
                }
            else -> items(groups, key = { it.first.id.ifEmpty { "autres" } }) { (room, members) -> RoomCard(model, room, members) }
        }
    }
}

/** Une pièce est allumée dès qu'une de ses lampes l'est. */
private fun roomIsOn(model: Model, room: Room, members: List<Lamp>): Boolean =
    if (room.id.isNotEmpty()) model.on["g${room.id}"] ?: false else members.any { model.on["l${it.id}"] == true }

@Composable
private fun BigAction(text: String, icon: ImageVector, tint: Color, modifier: Modifier, onClick: () -> Unit) {
    Button(
        onClick = onClick, modifier = modifier.height(52.dp), shape = RoundedCornerShape(18.dp),
        colors = ButtonDefaults.buttonColors(containerColor = SV.Surface, contentColor = tint),
        contentPadding = PaddingValues(horizontal = 12.dp),
    ) {
        Icon(icon, null, Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Text(text, style = MaterialTheme.typography.labelLarge, maxLines = 1)
    }
}

/** La carte d'une pièce. */
@Composable
private fun RoomCard(model: Model, room: Room, members: List<Lamp>) {
    // « Autres lampes » n'est pas une vraie pièce du pont : pas de commande groupée, on montre directement les lampes
    val real = room.id.isNotEmpty()
    var open by rememberSaveable(room.id) { mutableStateOf(!real) }
    val isOn = roomIsOn(model, room, members)
    val litCount = members.count { model.on["l${it.id}"] == true }
    val shape = RoundedCornerShape(24.dp)

    Column(
        Modifier.fillMaxWidth().clip(shape).background(SV.Surface)
            // Une pièce allumée se repère de loin : liseré doré autour de sa carte
            .border(1.5.dp, if (isOn) SV.Warm.copy(alpha = 0.45f) else Color.Transparent, shape)
            .padding(16.dp),
    ) {
        // ---- la pièce : pastille d'état, nom, interrupteur. Toucher le nom déplie les lampes.
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).clickable { open = !open },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.size(44.dp).clip(CircleShape).background(if (isOn) SV.Warm else SV.Raised),
                    contentAlignment = Alignment.Center,
                ) { Icon(Ic.Bulb, null, Modifier.size(22.dp), tint = if (isOn) SV.OnTeal else SV.Muted) }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(room.name, style = MaterialTheme.typography.titleLarge, color = SV.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            (if (members.size > 1) "${members.size} lampes" else "1 lampe") +
                                if (litCount in 1 until members.size) " · $litCount allumées" else "",
                            style = MaterialTheme.typography.labelSmall, color = SV.Muted,
                        )
                        Icon(
                            if (open) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                            null, Modifier.size(18.dp), tint = SV.Muted,
                        )
                    }
                }
            }
            if (real) Switch(isOn, { model.switch("g", room.id, it, members) }, colors = switchColors)
        }
        if (real) {
            Spacer(Modifier.height(14.dp))
            Dimmer(model.bri["g${room.id}"] ?: 254, isOn, 40.dp) { v, done -> model.dim("g", room.id, v, done, members) }
        }

        // ---- déplié : la teinte de la pièce, puis ses lampes dans un encart
        AnimatedVisibility(open) {
            Column {
                if (real) {
                    Caption("Teinte de toute la pièce")
                    TintRow(whitesOnly = false) { model.tint("g", room.id, it, members) }
                    Caption("Lampe par lampe")
                }
                Column(
                    Modifier.fillMaxWidth().padding(top = if (real) 0.dp else 14.dp)
                        .clip(RoundedCornerShape(18.dp)).background(SV.Bg).padding(horizontal = 14.dp, vertical = 4.dp),
                ) {
                    members.forEachIndexed { i, l ->
                        if (i > 0) Spacer(Modifier.fillMaxWidth().height(1.dp).background(SV.Line))
                        LampRow(model, l)
                    }
                }
            }
        }
    }
}

/** Petit intertitre à l'intérieur d'une carte. */
@Composable
private fun Caption(text: String) {
    Text(text, style = MaterialTheme.typography.labelSmall, color = SV.Muted, modifier = Modifier.padding(top = 16.dp, bottom = 8.dp))
}

/** Une lampe dans l'encart d'une pièce : plus petite que la pièce, et toucher son nom montre ses teintes. */
@Composable
private fun LampRow(model: Model, l: Lamp) {
    var tints by rememberSaveable(l.id) { mutableStateOf(false) }
    val isOn = model.on["l${l.id}"] ?: false
    Column(Modifier.padding(vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).clickable(enabled = l.reachable) { tints = !tints }.padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Point d'état : doré = allumée
                Box(Modifier.size(10.dp).clip(CircleShape).background(if (isOn && l.reachable) SV.Warm else SV.Line))
                Spacer(Modifier.width(10.dp))
                Column {
                    Text(
                        l.name, style = MaterialTheme.typography.bodyMedium, color = if (l.reachable) SV.Ink else SV.Muted,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    if (!l.reachable) Text("Injoignable (hors tension ?)", style = MaterialTheme.typography.labelSmall, color = SV.Muted)
                }
            }
            if (l.reachable) Switch(isOn, { model.switch("l", l.id, it) }, colors = switchColors)
        }
        // Une lampe injoignable (interrupteur mural coupé) ne peut rien recevoir : pas de commandes inutiles
        if (l.reachable) {
            Spacer(Modifier.height(6.dp))
            Dimmer(model.bri["l${l.id}"] ?: 254, isOn, 28.dp) { v, done -> model.dim("l", l.id, v, done) }
            AnimatedVisibility(tints) {
                // Une lampe "blanc seulement" ne reçoit que les trois blancs
                Column(Modifier.padding(top = 10.dp)) { TintRow(whitesOnly = !l.color) { model.tint("l", l.id, it) } }
            }
        }
    }
}

/**
 * Le variateur : une barre arrondie qui se remplit (dorée quand c'est allumé), avec le pourcentage à droite.
 * On la fait glisser du doigt, ou on touche l'endroit voulu. Valeur sur l'échelle du pont : 1..254.
 * onChange(valeur, fini) : fini = false pendant le glissement, true au relâchement.
 */
@Composable
fun Dimmer(value: Int, on: Boolean, height: Dp, onChange: (Int, Boolean) -> Unit) {
    // Pendant qu'on glisse, c'est la position du doigt qui fait foi (0..1)
    var drag by remember { mutableStateOf<Float?>(null) }
    // Les gestes sont installés une seule fois : ils doivent toujours appeler la DERNIÈRE version de onChange
    val change by rememberUpdatedState(onChange)
    val fraction = drag ?: ((value - 1) / 253f).coerceIn(0f, 1f)
    fun toBri(f: Float) = (1 + f.coerceIn(0f, 1f) * 253f).toInt()

    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.weight(1f).height(height).clip(RoundedCornerShape(height / 2)).background(SV.Line)
                .pointerInput(Unit) {
                    detectTapGestures { pos -> change(toBri(pos.x / size.width), true) }
                }
                .pointerInput(Unit) {
                    // Glissement HORIZONTAL seulement : un geste vertical continue de faire défiler la page
                    detectHorizontalDragGestures(
                        onDragStart = { pos -> drag = (pos.x / size.width).coerceIn(0f, 1f) },
                        onDragEnd = { drag?.let { change(toBri(it), true) }; drag = null },
                        onDragCancel = { drag = null },
                    ) { ch, amount ->
                        ch.consume()
                        val f = ((drag ?: 0f) + amount / size.width).coerceIn(0f, 1f)
                        drag = f
                        change(toBri(f), false)
                    }
                },
        ) {
            Box(
                // Au moins un petit bout visible, même à 1 %
                Modifier.fillMaxHeight().fillMaxWidth(fraction.coerceAtLeast(0.04f))
                    .background(if (on || drag != null) SV.Warm else SV.Muted.copy(alpha = 0.35f)),
            )
        }
        Text(
            if (on || drag != null) "${(fraction * 100).toInt().coerceAtLeast(1)} %" else "Éteint",
            style = MaterialTheme.typography.labelMedium, color = if (on || drag != null) SV.Ink else SV.Muted,
            textAlign = TextAlign.End, modifier = Modifier.width(52.dp),
        )
    }
}

/** Rangée de pastilles de teinte : elles se partagent la largeur, donc rien à faire défiler. */
@Composable
private fun TintRow(whitesOnly: Boolean, onPick: (JSONObject) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for ((c, action) in TINTS) {
            // Pour une lampe blanche, les couleurs laissent leur place vide : les blancs gardent la même taille
            val shown = !whitesOnly || action.has("ct")
            Box(
                Modifier.weight(1f).aspectRatio(1f).clip(CircleShape)
                    .then(
                        if (shown) Modifier.background(c).border(1.dp, Color.White.copy(alpha = 0.15f), CircleShape).clickable { onPick(action) }
                        else Modifier
                    ),
            )
        }
    }
}
