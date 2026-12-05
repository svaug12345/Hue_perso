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
import androidx.compose.ui.draw.scale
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
 *  - la PIÈCE = une carte : pastille d'état (dorée si allumée), nom, interrupteur
 *  - ses LAMPES = un encart plus sombre À L'INTÉRIEUR de la carte, qu'on déplie en touchant la pièce
 * Compact : une pièce éteinte tient sur une seule ligne ; le curseur de luminosité (fin) n'apparaît
 * que quand c'est allumé, et le pourcentage se lit dans la ligne sous le nom.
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
        verticalArrangement = Arrangement.spacedBy(10.dp),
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
        onClick = onClick, modifier = modifier.height(46.dp), shape = RoundedCornerShape(16.dp),
        colors = ButtonDefaults.buttonColors(containerColor = SV.Surface, contentColor = tint),
        contentPadding = PaddingValues(horizontal = 12.dp),
    ) {
        Icon(icon, null, Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Text(text, style = MaterialTheme.typography.labelLarge, maxLines = 1)
    }
}

/** Pourcentage affiché pour une luminosité du pont (1..254). */
private fun pct(bri: Int) = (bri * 100 / 254).coerceIn(1, 100)

/** La carte d'une pièce. */
@Composable
private fun RoomCard(model: Model, room: Room, members: List<Lamp>) {
    // « Autres lampes » n'est pas une vraie pièce du pont : pas de commande groupée, on montre directement les lampes
    val real = room.id.isNotEmpty()
    var open by rememberSaveable(room.id) { mutableStateOf(!real) }
    val isOn = roomIsOn(model, room, members)
    val litCount = members.count { model.on["l${it.id}"] == true }
    val bri = model.bri["g${room.id}"] ?: 254
    val shape = RoundedCornerShape(20.dp)

    Column(
        Modifier.fillMaxWidth().clip(shape).background(SV.Surface)
            // Une pièce allumée se repère de loin : liseré doré autour de sa carte
            .border(1.5.dp, if (isOn) SV.Warm.copy(alpha = 0.45f) else Color.Transparent, shape)
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        // ---- la pièce : pastille d'état, nom, interrupteur. Toucher le nom déplie les lampes.
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable { open = !open }.padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.size(36.dp).clip(CircleShape).background(if (isOn) SV.Warm else SV.Raised),
                    contentAlignment = Alignment.Center,
                ) { Icon(Ic.Bulb, null, Modifier.size(18.dp), tint = if (isOn) SV.OnTeal else SV.Muted) }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(room.name, style = MaterialTheme.typography.titleMedium, color = SV.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        // Tout l'état en une ligne : « 70 % · 3 lampes sur 9 », ou simplement « 9 lampes » si c'est éteint
                        Text(
                            when {
                                !isOn -> if (members.size > 1) "${members.size} lampes" else "1 lampe"
                                !real -> "$litCount sur ${members.size} allumées"
                                litCount < members.size -> "${pct(bri)} % · $litCount lampes sur ${members.size}"
                                else -> "${pct(bri)} % · " + if (members.size > 1) "${members.size} lampes" else "1 lampe"
                            },
                            style = MaterialTheme.typography.labelSmall, color = if (isOn) SV.Warm else SV.Muted,
                        )
                        Icon(
                            if (open) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                            null, Modifier.size(16.dp), tint = SV.Muted,
                        )
                    }
                }
            }
            if (real) Switch(isOn, { model.switch("g", room.id, it, members) }, colors = switchColors)
        }
        // Le curseur n'existe que quand la pièce est allumée (éteinte, il ne servirait qu'à encombrer)
        if (real) {
            AnimatedVisibility(isOn) {
                ThinSlider(
                    (bri - 1) / 253f, { v, done -> model.dim("g", room.id, (1 + v * 253).toInt(), done, members) },
                    color = SV.Warm,
                )
            }
        }

        // ---- déplié : la teinte de la pièce, puis ses lampes dans un encart
        AnimatedVisibility(open) {
            Column(Modifier.padding(bottom = 4.dp)) {
                if (real) {
                    Caption("Teinte de la pièce")
                    TintRow(whitesOnly = false) { model.tint("g", room.id, it, members) }
                    Caption("Lampes")
                }
                Column(
                    Modifier.fillMaxWidth().padding(top = if (real) 0.dp else 10.dp)
                        .clip(RoundedCornerShape(14.dp)).background(SV.Bg).padding(start = 12.dp, end = 4.dp),
                ) {
                    members.forEachIndexed { i, l ->
                        if (i > 0) Spacer(Modifier.fillMaxWidth().padding(end = 8.dp).height(1.dp).background(SV.Line))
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
    Text(text, style = MaterialTheme.typography.labelSmall, color = SV.Muted, modifier = Modifier.padding(top = 12.dp, bottom = 8.dp))
}

/**
 * Une lampe dans l'encart d'une pièce : une seule ligne (point d'état, nom, pourcentage, petit interrupteur).
 * Allumée, son curseur fin apparaît dessous ; toucher son nom montre ses teintes.
 */
@Composable
private fun LampRow(model: Model, l: Lamp) {
    var tints by rememberSaveable(l.id) { mutableStateOf(false) }
    val isOn = (model.on["l${l.id}"] ?: false) && l.reachable
    val bri = model.bri["l${l.id}"] ?: 254
    Column {
        Row(Modifier.height(44.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).clickable(enabled = l.reachable) { tints = !tints }.padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Point d'état : doré = allumée
                Box(Modifier.size(8.dp).clip(CircleShape).background(if (isOn) SV.Warm else SV.Line))
                Spacer(Modifier.width(10.dp))
                Text(
                    l.name, style = MaterialTheme.typography.bodyMedium, color = if (l.reachable) SV.Ink else SV.Muted,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                )
            }
            when {
                // Une lampe injoignable (interrupteur mural coupé) ne peut rien recevoir : pas de commandes inutiles
                !l.reachable -> Text("injoignable", style = MaterialTheme.typography.labelSmall, color = SV.Muted, modifier = Modifier.padding(end = 12.dp))
                else -> {
                    if (isOn) Text("${pct(bri)} %", style = MaterialTheme.typography.labelSmall, color = SV.Warm)
                    // Interrupteur un cran plus petit que celui de la pièce : on voit tout de suite qui commande quoi
                    Switch(isOn, { model.switch("l", l.id, it) }, colors = switchColors, modifier = Modifier.scale(0.72f))
                }
            }
        }
        if (l.reachable) {
            AnimatedVisibility(isOn) {
                ThinSlider(
                    (bri - 1) / 253f, { v, done -> model.dim("l", l.id, (1 + v * 253).toInt(), done) },
                    modifier = Modifier.padding(end = 8.dp), color = SV.Warm,
                )
            }
            AnimatedVisibility(tints) {
                // Une lampe "blanc seulement" ne reçoit que les trois blancs
                Column(Modifier.padding(top = 4.dp, bottom = 12.dp, end = 8.dp)) { TintRow(whitesOnly = !l.color) { model.tint("l", l.id, it) } }
            }
        }
    }
}

/** Rangée de pastilles de teinte : elles se partagent la largeur, donc rien à faire défiler. */
@Composable
private fun TintRow(whitesOnly: Boolean, onPick: (JSONObject) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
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
