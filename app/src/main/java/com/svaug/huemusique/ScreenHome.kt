package com.svaug.huemusique

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.LazyRow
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
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.json.JSONObject

/** Les teintes proposées en pastilles : trois blancs, puis six couleurs. */
private val TINTS: List<Pair<Color, JSONObject>> = listOf(
    SV.Warm to JSONObject().put("ct", 400),              // crème : blanc très chaud (2 500 K)
    Color(0xFFFFF4E0) to JSONObject().put("ct", 300),    // blanc neutre (3 300 K)
    Color(0xFFDDEBFF) to JSONObject().put("ct", 180),    // blanc froid, lumière du jour (5 500 K)
) + listOf(0, 30, 120, 180, 240, 300).map { h ->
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
 * Chaque pièce : interrupteur, luminosité, pastilles de teinte ; la flèche déplie le détail lampe par lampe.
 */
@Composable
fun HomeScreen(model: Model) {
    // À chaque arrivée sur l'onglet, on relit l'état réel des lampes sur le pont
    LaunchedEffect(Unit) { model.loadLights() }
    val groups = model.groups()

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text("Maison", style = MaterialTheme.typography.headlineSmall, color = SV.Ink, modifier = Modifier.padding(bottom = 4.dp))
            if (model.playing) {
                Text(
                    "La musique-lumière tourne : elle reprend la main sur les lampes qui dansent.",
                    style = MaterialTheme.typography.labelSmall, color = SV.Muted,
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
                        Text(model.loadError ?: "", style = MaterialTheme.typography.bodyMedium, color = SV.Muted)
                        Spacer(Modifier.height(12.dp))
                        Chip("Réessayer", true) { model.loadLights() }
                    }
                }
            else -> items(groups, key = { it.first.id.ifEmpty { "autres" } }) { (room, members) -> RoomCard(model, room, members) }
        }
    }
}

@Composable
private fun BigAction(
    text: String, icon: androidx.compose.ui.graphics.vector.ImageVector, tint: Color, modifier: Modifier, onClick: () -> Unit,
) {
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
    val isOn = if (real) model.on["g${room.id}"] ?: false else members.any { model.on["l${it.id}"] == true }

    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(SV.Surface).padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).clickable { open = !open }) {
                Text(room.name, style = MaterialTheme.typography.titleMedium, color = SV.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (members.size > 1) "${members.size} lampes" else "1 lampe",
                        style = MaterialTheme.typography.labelSmall, color = SV.Muted,
                    )
                    Icon(
                        if (open) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                        null, Modifier.size(18.dp), tint = SV.Muted,
                    )
                }
            }
            if (real) Switch(isOn, { model.switch("g", room.id, it, members) }, colors = switchColors)
        }
        if (real) {
            DimSlider(model.bri["g${room.id}"] ?: 254) { v, done -> model.dim("g", room.id, v, done, members) }
            TintRow(whitesOnly = false) { model.tint("g", room.id, it, members) }
        }
        AnimatedVisibility(open) {
            Column {
                for (l in members) LampRow(model, l)
            }
        }
    }
}

/** Une lampe dans le détail d'une pièce. */
@Composable
private fun LampRow(model: Model, l: Lamp) {
    Column(Modifier.padding(top = 14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                l.name + if (!l.reachable) "  · injoignable" else "",
                style = MaterialTheme.typography.bodyMedium, color = if (l.reachable) SV.Ink else SV.Muted,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
            )
            Switch(model.on["l${l.id}"] ?: false, { model.switch("l", l.id, it) }, colors = switchColors)
        }
        DimSlider(model.bri["l${l.id}"] ?: 254) { v, done -> model.dim("l", l.id, v, done) }
        // Une lampe "blanc seulement" ne reçoit que les trois blancs
        TintRow(whitesOnly = !l.color) { model.tint("l", l.id, it) }
    }
}

/** Barre de luminosité (1..254, l'échelle du pont). L'ordre part pendant le glissement ET au relâchement. */
@Composable
private fun DimSlider(value: Int, onValue: (Int, Boolean) -> Unit) {
    // Pendant qu'on glisse, c'est la position du doigt qui fait foi (pas la valeur relue)
    var drag by remember { mutableStateOf<Float?>(null) }
    Slider(
        value = drag ?: value.toFloat(),
        onValueChange = { drag = it; onValue(it.toInt(), false) },
        onValueChangeFinished = { drag?.let { onValue(it.toInt(), true) }; drag = null },
        valueRange = 1f..254f, colors = sliderColors,
        modifier = Modifier.fillMaxWidth().height(40.dp),
    )
}

/** Rangée de pastilles de teinte. */
@Composable
private fun TintRow(whitesOnly: Boolean, onPick: (JSONObject) -> Unit) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        items(if (whitesOnly) TINTS.take(3) else TINTS) { (c, action) ->
            Box(
                Modifier.size(34.dp).clip(CircleShape).background(c)
                    .border(1.dp, Color.White.copy(alpha = 0.15f), CircleShape).clickable { onPick(action) },
            )
        }
    }
}
