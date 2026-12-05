package com.svaug.huemusique

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

val switchColors
    @Composable get() = SwitchDefaults.colors(
        checkedThumbColor = SV.OnTeal, checkedTrackColor = SV.Teal,
        uncheckedThumbColor = SV.Muted, uncheckedTrackColor = SV.Line, uncheckedBorderColor = SV.Line,
    )

/** Pourcentage affiché pour une luminosité du pont (1..254). */
fun pct(bri: Int) = (bri * 100 / 254).coerceIn(1, 100)

/** Une pièce est allumée dès qu'une de ses lampes l'est. */
fun roomIsOn(model: Model, room: Room, members: List<Lamp>): Boolean =
    if (room.id.isNotEmpty()) model.on["g${room.id}"] ?: false else members.any { model.on["l${it.id}"] == true }

/** Les couleurs que montrent en ce moment les lampes allumées d'une pièce (pour teinter sa carte). */
fun roomColors(model: Model, members: List<Lamp>): List<Color> =
    members.filter { it.reachable && model.on["l${it.id}"] == true }.mapNotNull { model.looks[it.id]?.color() }

/**
 * L'onglet Maison : la liste des pièces. Volontairement dépouillée : une pièce = une ligne
 * (pastille, nom, état, interrupteur), plus un curseur fin quand elle est allumée.
 * La carte d'une pièce allumée prend la teinte de ses lampes : on voit la maison d'un coup d'œil.
 * Toucher une pièce l'ouvre en grand (couleur, scènes, lampes) : voir ScreenRoom.kt.
 * « Organiser » permet de choisir l'ordre des pièces.
 */
@Composable
fun HomeScreen(model: Model) {
    // À chaque arrivée sur l'onglet, on relit l'état réel des lampes sur le pont
    LaunchedEffect(Unit) { model.loadLights() }
    val groups = model.groups()
    val lit = groups.count { (room, members) -> roomIsOn(model, room, members) }
    var organising by rememberSaveable { mutableStateOf(false) }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Maison", style = MaterialTheme.typography.headlineSmall, color = SV.Ink)
                    Text(
                        when {
                            organising -> "Les flèches montent ou descendent une pièce."
                            model.playing -> "La musique-lumière garde la main sur les lampes qui dansent."
                            model.lamps == null -> " "
                            lit == 0 -> "Tout est éteint."
                            lit == 1 -> "1 pièce allumée sur ${groups.size}."
                            else -> "$lit pièces allumées sur ${groups.size}."
                        },
                        style = MaterialTheme.typography.labelMedium, color = SV.Muted, modifier = Modifier.padding(top = 2.dp),
                    )
                }
                if (groups.size > 1) {
                    Text(
                        if (organising) "Terminé" else "Organiser", style = MaterialTheme.typography.labelLarge, color = SV.Teal,
                        modifier = Modifier.clip(CircleShape).clickable { organising = !organising }.padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                }
            }
        }
        // Deux raccourcis pour toute la maison
        if (!organising) item {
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
            else -> items(groups, key = { it.first.id.ifEmpty { "autres" } }) { (room, members) ->
                if (organising) OrderRow(model, room, groups) else RoomCard(model, room, members)
            }
        }
    }
}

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

/** La carte d'une pièce dans la liste. */
@Composable
private fun RoomCard(model: Model, room: Room, members: List<Lamp>) {
    val real = room.id.isNotEmpty()   // « Autres lampes » n'est pas une vraie pièce du pont : pas de commande groupée
    val isOn = roomIsOn(model, room, members)
    val litCount = members.count { model.on["l${it.id}"] == true }
    val bri = model.bri["g${room.id}"] ?: 254
    val colors = roomColors(model, members)
    val shape = RoundedCornerShape(20.dp)
    // Dégradé des couleurs des lampes allumées (il faut au moins deux couleurs pour un dégradé)
    val glow = if (colors.isEmpty()) null else if (colors.size == 1) listOf(colors[0], colors[0]) else colors

    Column(
        Modifier.fillMaxWidth().clip(shape).background(SV.Surface)
            // Allumée : la carte se teinte légèrement de la lumière de la pièce
            .then(if (isOn && glow != null) Modifier.background(Brush.horizontalGradient(glow.map { it.copy(alpha = 0.22f) })) else Modifier)
            .padding(start = 14.dp, end = 14.dp, top = 10.dp, bottom = 10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            // Toute la partie gauche ouvre la pièce en grand
            Row(
                Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable { model.openRoomId = room.id }.padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Pastille d'état : aux couleurs de la pièce quand elle est allumée
                Box(
                    Modifier.size(38.dp).clip(CircleShape)
                        .then(if (isOn && glow != null) Modifier.background(Brush.linearGradient(glow)) else Modifier.background(SV.Raised)),
                    contentAlignment = Alignment.Center,
                ) { Icon(Ic.Bulb, null, Modifier.size(18.dp), tint = if (isOn) SV.OnTeal else SV.Muted) }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(room.name, style = MaterialTheme.typography.titleMedium, color = SV.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    // Tout l'état en une ligne : « 70 % · 3 lampes sur 9 », ou simplement « 9 lampes » si c'est éteint
                    Text(
                        when {
                            !isOn -> if (members.size > 1) "${members.size} lampes" else "1 lampe"
                            !real -> "$litCount sur ${members.size} allumées"
                            litCount < members.size -> "${pct(bri)} % · $litCount lampes sur ${members.size}"
                            else -> "${pct(bri)} % · " + if (members.size > 1) "${members.size} lampes" else "1 lampe"
                        },
                        style = MaterialTheme.typography.labelSmall, color = if (isOn) SV.Ink.copy(alpha = 0.85f) else SV.Muted,
                    )
                }
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Ouvrir", Modifier.size(20.dp), tint = SV.Muted)
                Spacer(Modifier.width(6.dp))
            }
            if (real) Switch(isOn, { model.switch("g", room.id, it, members) }, colors = switchColors)
        }
        // Le curseur n'existe que quand la pièce est allumée (éteinte, il ne servirait qu'à encombrer)
        if (real) {
            AnimatedVisibility(isOn) {
                ThinSlider(
                    (bri - 1) / 253f, { v, done -> model.dim("g", room.id, (1 + v * 253).toInt(), done, members) },
                    color = SV.Ink,
                )
            }
        }
    }
}

/** Mode « Organiser » : une ligne par pièce, avec deux flèches pour la monter ou la descendre. */
@Composable
private fun OrderRow(model: Model, room: Room, groups: List<Pair<Room, List<Lamp>>>) {
    val ids = groups.map { it.first.id }.filter { it.isNotEmpty() }
    val i = ids.indexOf(room.id)
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(SV.Surface).padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            room.name, style = MaterialTheme.typography.titleMedium, color = SV.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(vertical = 16.dp),
        )
        // « Autres lampes » reste toujours en dernier : pas de flèches
        if (i >= 0) {
            IconButton(onClick = { model.moveRoom(room.id, -1) }, enabled = i > 0) {
                Icon(Icons.Filled.KeyboardArrowUp, "Monter", tint = if (i > 0) SV.Teal else SV.Line)
            }
            IconButton(onClick = { model.moveRoom(room.id, +1) }, enabled = i < ids.size - 1) {
                Icon(Icons.Filled.KeyboardArrowDown, "Descendre", tint = if (i < ids.size - 1) SV.Teal else SV.Line)
            }
        }
    }
}
