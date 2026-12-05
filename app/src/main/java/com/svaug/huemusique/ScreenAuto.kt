package com.svaug.huemusique

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

/** Les trois modèles proposés pour créer un automatisme (on peut tout changer ensuite dans l'éditeur). */
private class Preset(val title: String, val sub: String, val icon: ImageVector, val make: (String) -> Auto)

private val PRESETS = listOf(
    Preset("Réveil en douceur", "La lumière monte doucement avant l'heure du lever", Ic.Clock) { g ->
        Auto(Autos.newId(), AutoKind.ON, Autos.WEEK, 7, 0, g, fade = 20, bri = 100, tint = 1)
    },
    Preset("Allumer à heure fixe", "Par exemple l'entrée ou le salon en fin de journée", Ic.Bulb) { g ->
        Auto(Autos.newId(), AutoKind.ON, Autos.EVERY_DAY, 18, 30, g, fade = 0, bri = 70, tint = 0)
    },
    Preset("Éteindre à heure fixe", "Par exemple tout éteindre la nuit, ou l'heure du coucher", Ic.Moon) { _ ->
        Auto(Autos.newId(), AutoKind.OFF, Autos.EVERY_DAY, 23, 0, "0", fade = 0, bri = 100, tint = 0)
    },
)

/**
 * L'onglet Programmation : des automatismes à heure fixe (réveil en douceur, allumer, éteindre).
 * Ils sont enregistrés DANS le pont Hue : c'est lui qui les déclenche, même téléphone éteint.
 */
@Composable
fun AutoScreen(model: Model) {
    // On relit à chaque arrivée : un autre téléphone de la maison a pu en ajouter
    LaunchedEffect(Unit) {
        model.loadAutos()
        if (model.lamps == null) model.loadLights()   // pour connaître le nom des pièces
    }
    val autos = model.autos
    // Pièce proposée par défaut pour un nouvel automatisme : la première de la maison
    val firstRoom = model.rooms.firstOrNull()?.id ?: "0"

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Column {
                Text("Programmation", style = MaterialTheme.typography.headlineSmall, color = SV.Ink)
                Text(
                    "Enregistré dans le pont Hue : ça se déclenche tout seul, même téléphone éteint.",
                    style = MaterialTheme.typography.labelMedium, color = SV.Muted, modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
        when {
            autos == null && model.autoError == null ->
                item { Box(Modifier.fillMaxWidth().padding(32.dp), Alignment.Center) { CircularProgressIndicator(color = SV.Teal) } }
            autos == null ->
                item {
                    Column(Modifier.fillMaxWidth().padding(vertical = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(model.autoError ?: "", style = MaterialTheme.typography.bodyMedium, color = SV.Muted, textAlign = TextAlign.Center)
                        Spacer(Modifier.height(12.dp))
                        Chip("Réessayer", true) { model.loadAutos() }
                    }
                }
            else -> items(autos, key = { it.id }) { a -> AutoCard(model, a) }
        }
        // Ajouter : toujours les trois mêmes modèles, à toucher
        item {
            Text(
                if (autos.isNullOrEmpty()) "Créer mon premier automatisme" else "Ajouter",
                style = MaterialTheme.typography.titleMedium, color = SV.Ink, modifier = Modifier.padding(top = 10.dp),
            )
        }
        items(PRESETS) { p ->
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).border(1.5.dp, SV.Line, RoundedCornerShape(20.dp))
                    .clickable { model.editingAuto = p.make(firstRoom) }.padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(p.icon, null, Modifier.size(26.dp), tint = SV.Teal)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(p.title, style = MaterialTheme.typography.titleMedium, color = SV.Ink)
                    Text(p.sub, style = MaterialTheme.typography.labelSmall, color = SV.Muted)
                }
                Text("+", fontSize = 24.sp, color = SV.Teal)
            }
        }
    }
}

/** Un automatisme dans la liste : l'heure en grand, ce qu'il fait, et son interrupteur. */
@Composable
private fun AutoCard(model: Model, a: Auto) {
    val ink = if (a.enabled) SV.Ink else SV.Muted
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(SV.Surface)
            .clickable { model.editingAuto = a }.padding(start = 18.dp, end = 14.dp, top = 14.dp, bottom = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(a.time, fontSize = 34.sp, fontWeight = FontWeight.SemiBold, color = ink, lineHeight = 38.sp)
            Text(
                "${a.title} · ${model.roomName(a.group)}", style = MaterialTheme.typography.labelLarge, color = ink,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(
                Autos.daysLabel(a.days) + when {
                    a.fade > 0 && a.kind == AutoKind.ON -> " · montée de ${a.fade} min"
                    a.fade > 0 -> " · baisse de ${a.fade} min"
                    else -> ""
                } + if (a.enabled) "" else " · en pause",
                style = MaterialTheme.typography.labelSmall, color = SV.Muted,
            )
        }
        Switch(a.enabled, { model.enableAuto(a, it) }, colors = switchColors)
    }
}

/**
 * L'éditeur d'un automatisme, en plein écran : Quoi, Quand, Où, Comment — dans l'ordre où on se pose
 * les questions. On travaille sur un brouillon ; rien n'est envoyé au pont avant « Enregistrer ».
 */
@Composable
fun AutoEditor(model: Model) {
    val initial = model.editingAuto ?: return
    // Le brouillon : une copie qu'on modifie librement
    var a by remember(initial.id) { mutableStateOf(initial) }
    val isNew = initial.scheduleIds.isEmpty()
    var pickTime by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var pickRoom by remember { mutableStateOf(false) }
    val on = a.kind == AutoKind.ON

    Column(Modifier.fillMaxSize().background(SV.Bg).safeDrawingPadding()) {
        Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 12.dp, top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { model.editingAuto = null }) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "Retour", tint = SV.Ink)
            }
            Text(
                if (isNew) "Nouvel automatisme" else "Modifier", style = MaterialTheme.typography.headlineSmall,
                color = SV.Ink, modifier = Modifier.weight(1f),
            )
            if (!isNew) TextButton({ confirmDelete = true }) { Text("Supprimer", color = MaterialTheme.colorScheme.error) }
        }

        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // ------------------------------------------------------ Quoi
            Panel("Quoi") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    // En changeant de sens, la durée repart à « d'un coup » (10 min de montée ≠ 5 min de baisse)
                    CardChip("Allumer", on) { if (!on) a = a.copy(kind = AutoKind.ON, fade = 0) }
                    CardChip("Éteindre", !on) { if (on) a = a.copy(kind = AutoKind.OFF, fade = 0) }
                }
            }

            // ------------------------------------------------------ Quand
            Panel("Quand") {
                // L'heure en très grand : on la touche pour la changer
                Text(
                    a.time, fontSize = 56.sp, fontWeight = FontWeight.Bold, color = SV.Ink, lineHeight = 60.sp,
                    modifier = Modifier.clip(RoundedCornerShape(16.dp)).clickable { pickTime = true }.padding(horizontal = 6.dp),
                )
                Text("Touche l'heure pour la changer", style = MaterialTheme.typography.labelSmall, color = SV.Muted)
                Spacer(Modifier.height(16.dp))
                // Les sept jours, à cocher un par un
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for ((letter, bit) in Autos.DAYS) {
                        val sel = a.days and bit != 0
                        Box(
                            Modifier.weight(1f).aspectRatio(1f).clip(CircleShape).background(if (sel) SV.Teal else SV.Raised)
                                .clickable { a = a.copy(days = a.days xor bit) },
                            contentAlignment = Alignment.Center,
                        ) { Text(letter, style = MaterialTheme.typography.labelLarge, color = if (sel) SV.OnTeal else SV.Muted) }
                    }
                }
                Text(
                    Autos.daysLabel(a.days), style = MaterialTheme.typography.labelMedium,
                    color = if (a.days == 0) MaterialTheme.colorScheme.error else SV.Muted, modifier = Modifier.padding(top = 10.dp, bottom = 8.dp),
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    CardChip("Tous les jours", a.days == Autos.EVERY_DAY) { a = a.copy(days = Autos.EVERY_DAY) }
                    CardChip("Semaine", a.days == Autos.WEEK) { a = a.copy(days = Autos.WEEK) }
                    CardChip("Week-end", a.days == Autos.WEEKEND) { a = a.copy(days = Autos.WEEKEND) }
                }
            }

            // ------------------------------------------------------ Où
            Panel("Où") {
                // Une ligne qui ouvre le sélecteur de pièce (même ordre et mêmes séparateurs que la liste Maison)
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(SV.Raised).clickable { pickRoom = true }.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(model.roomName(a.group), style = MaterialTheme.typography.bodyLarge, color = SV.Ink, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("Changer", style = MaterialTheme.typography.labelMedium, color = SV.Teal)
                }
            }

            // ------------------------------------------------------ Comment
            Panel("Comment") {
                Text(if (on) "Montée de la lumière" else "Baisse de la lumière", style = MaterialTheme.typography.bodyLarge, color = SV.Ink)
                FlowRow(
                    Modifier.padding(top = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    for (m in if (on) listOf(0, 10, 20, 30) else listOf(0, 5, 15, 30)) {
                        CardChip(if (m == 0) "D'un coup" else "$m min", a.fade == m) { a = a.copy(fade = m) }
                    }
                }
                // La phrase qui lève le doute : à quelle heure ça commence, à quelle heure c'est fini
                Text(
                    when {
                        on && a.fade > 0 -> "La lumière commence à monter à ${Autos.clock(Autos.startSec(a))} et elle est complète à ${a.time}."
                        on -> "La lumière s'allume d'un coup à ${a.time}."
                        a.fade > 0 -> "La lumière commence à baisser à ${a.time} et elle est éteinte à ${Autos.clock(Autos.startSec(a) + a.fade * 60)}."
                        else -> "Tout s'éteint d'un coup à ${a.time}."
                    },
                    style = MaterialTheme.typography.labelMedium, color = SV.Teal, modifier = Modifier.padding(top = 10.dp),
                )

                if (on) {
                    Spacer(Modifier.padding(vertical = 14.dp).fillMaxWidth().height(1.dp).background(SV.Line))
                    Text("Teinte", style = MaterialTheme.typography.bodyLarge, color = SV.Ink)
                    FlowRow(
                        Modifier.padding(top = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Autos.TINTS.forEachIndexed { i, t -> CardChip(t.first, a.tint == i) { a = a.copy(tint = i) } }
                    }
                    Spacer(Modifier.height(16.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Luminosité", style = MaterialTheme.typography.bodyLarge, color = SV.Ink, modifier = Modifier.weight(1f))
                        Text("${a.bri} %", style = MaterialTheme.typography.labelMedium, color = SV.Muted)
                    }
                    ThinSlider(a.bri / 100f, { v, _ -> a = a.copy(bri = (v * 100).roundToInt().coerceIn(1, 100)) }, color = SV.Warm)
                }
            }
        }

        // ---------------------------------------------------------- bas de l'écran : essayer, enregistrer
        Spacer(Modifier.fillMaxWidth().height(1.dp).background(SV.Line))
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            Button(
                onClick = { model.tryAuto(a) }, modifier = Modifier.height(58.dp), shape = RoundedCornerShape(29.dp),
                colors = ButtonDefaults.buttonColors(containerColor = SV.Surface, contentColor = SV.Ink),
                contentPadding = PaddingValues(horizontal = 22.dp),
            ) { Text("Essayer", fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
            Button(
                onClick = { model.saveAuto(a) },
                // Sans aucun jour coché, l'automatisme ne se déclencherait jamais
                enabled = a.days != 0 && !model.autoBusy,
                modifier = Modifier.weight(1f).height(58.dp), shape = RoundedCornerShape(29.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = SV.Teal, contentColor = SV.OnTeal,
                    disabledContainerColor = SV.Raised, disabledContentColor = SV.Muted,
                ),
            ) {
                Text(
                    if (model.autoBusy) "Enregistrement…" else if (a.days == 0) "Choisis un jour" else "Enregistrer",
                    fontSize = 17.sp, fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }

    if (pickTime) {
        // L'horloge standard d'Android, en 24 h
        val st = rememberTimePickerState(initialHour = a.hour, initialMinute = a.minute, is24Hour = true)
        AlertDialog(
            onDismissRequest = { pickTime = false },
            containerColor = SV.Surface,
            text = { Box(Modifier.fillMaxWidth(), Alignment.Center) { TimePicker(st) } },
            confirmButton = { TextButton({ a = a.copy(hour = st.hour, minute = st.minute); pickTime = false }) { Text("OK") } },
            dismissButton = { TextButton({ pickTime = false }) { Text("Annuler") } },
        )
    }
    if (pickRoom) RoomPickerDialog(model, "Où ?", a.group, withAll = true, onClose = { pickRoom = false }) { a = a.copy(group = it) }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            containerColor = SV.Surface,
            title = { Text("Supprimer cet automatisme ?") },
            text = { Text("${initial.title} à ${initial.time} · ${model.roomName(initial.group)}", color = SV.Muted) },
            confirmButton = { TextButton({ confirmDelete = false; model.deleteAuto(initial) }) { Text("Supprimer") } },
            dismissButton = { TextButton({ confirmDelete = false }) { Text("Annuler") } },
        )
    }
}

/** Un bloc de l'éditeur, avec son petit titre teal. */
@Composable
private fun Panel(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(SV.Surface).padding(18.dp)) {
        Text(title, style = MaterialTheme.typography.labelMedium, color = SV.Teal, modifier = Modifier.padding(bottom = 10.dp))
        content()
    }
}

/** Puce de choix posée sur une carte (fond un cran plus clair que la carte quand elle n'est pas choisie). */
@Composable
fun CardChip(text: String, selected: Boolean, onClick: () -> Unit) {
    Text(
        text, style = MaterialTheme.typography.labelLarge, color = if (selected) SV.OnTeal else SV.Ink,
        maxLines = 1, overflow = TextOverflow.Ellipsis,
        modifier = Modifier.widthIn(max = 260.dp).clip(CircleShape).background(if (selected) SV.Teal else SV.Raised)
            .clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp),
    )
}
