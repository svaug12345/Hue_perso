package com.svaug.huemusique

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Une tuile colorée : le fond est un dégradé des couleurs données, le nom est posé en bas.
 * Sert aux scènes du pont et aux animations (même langage visuel que les ambiances de l'onglet Musique).
 */
@Composable
fun ColorTile(name: String, colors: List<Color>, selected: Boolean = false, sub: String? = null, onClick: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Box(
        Modifier.fillMaxWidth().height(68.dp).clip(shape)
            .then(
                when {
                    colors.isEmpty() -> Modifier.background(SV.Raised)   // scène sans couleur connue
                    colors.size == 1 -> Modifier.background(colors[0])
                    else -> Modifier.background(Brush.linearGradient(colors))
                }
            )
            // Voile sombre en bas pour que le nom reste lisible sur n'importe quelle couleur
            .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.05f), Color.Black.copy(alpha = 0.6f))))
            .then(if (selected) Modifier.border(2.5.dp, Color.White, shape) else Modifier)
            .clickable(onClick = onClick),
    ) {
        Column(Modifier.align(Alignment.BottomStart).padding(horizontal = 10.dp, vertical = 7.dp)) {
            Text(name, style = MaterialTheme.typography.labelLarge, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = MaterialTheme.typography.labelMedium.lineHeight)
            if (sub != null) Text(sub, style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.8f), maxLines = 1)
        }
    }
}

/**
 * Le sélecteur de pièce : une liste à choix unique, dans l'ordre réglé dans « Organiser » et avec ses séparateurs.
 * withAll ajoute « Toute la maison » (numéro "0") en tête. current = numéro de la pièce cochée.
 */
@Composable
fun RoomPickerDialog(model: Model, title: String, current: String?, withAll: Boolean, onClose: () -> Unit, onPick: (String) -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        containerColor = SV.Surface,
        title = { Text(title) },
        text = {
            // Hauteur bornée : avec beaucoup de pièces, la liste défile dans la fenêtre
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                if (withAll) PickRow("Toute la maison", current == "0") { onPick("0"); onClose() }
                for (r in model.orderedRooms()) {
                    model.roomSeps[r.id]?.let { RoomSeparator(it) }
                    PickRow(r.name, current == r.id) { onPick(r.id); onClose() }
                }
            }
        },
        confirmButton = { TextButton(onClose) { Text("Fermer") } },
    )
}

@Composable
private fun PickRow(text: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(if (selected) SV.TealSoft else Color.Transparent)
            .clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, style = MaterialTheme.typography.bodyLarge, color = SV.Ink, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (selected) Icon(Icons.Filled.Check, null, Modifier.size(20.dp), tint = SV.Teal)
    }
}

/** Date du pont (« 2026-12-04T21:00:00.123Z ») → « 4 déc., 22:00 » à l'heure du téléphone ; null si illisible. */
fun shortDate(iso: String?): String? = runCatching {
    Instant.parse(iso).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("d MMM, HH:mm", Locale.FRENCH))
}.getOrNull()

/** Une ligne d'accessoire : nom, modèle, pile, dernier appui. La toucher ouvre sa fiche (nom, pièce, boutons). */
@Composable
fun AccessoryRow(model: Model, a: Accessory, showRoom: Boolean) {
    var open by remember { mutableStateOf(false) }
    val low = (a.battery ?: 100) <= 20
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { open = true }.padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Ic.Remote, null, Modifier.size(22.dp), tint = SV.Teal)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(a.name, style = MaterialTheme.typography.bodyLarge, color = SV.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            // Tout ce qu'on sait, sur une ligne : pièce, réglage, dernier appui
            val bits = listOfNotNull(
                if (showRoom) a.group?.let { model.roomName(it) } ?: "Sans pièce" else null,
                if (a.rid in model.switches) "réglé ici" else a.product.ifBlank { null },
                shortDate(a.lastUsed)?.let { "dernier appui $it" },
            )
            Text(bits.joinToString(" · "), style = MaterialTheme.typography.labelSmall, color = SV.Muted)
        }
        if (a.battery != null) {
            Text(
                "${a.battery} %", style = MaterialTheme.typography.labelMedium, color = if (low) MaterialTheme.colorScheme.error else SV.Muted,
                modifier = Modifier.padding(start = 8.dp).clip(CircleShape).background(SV.Raised).padding(horizontal = 10.dp, vertical = 5.dp),
            )
        }
    }
    // La fiche lit toujours la version à jour de l'accessoire (son nom ou sa pièce ont pu changer)
    if (open) AccessorySheet(model, model.accessories.firstOrNull { it.rid == a.rid } ?: a) { open = false }
}

/** Ligne « valeur + Changer » qui ouvre un choix (pièce, scène…). */
@Composable
private fun ChoiceRow(value: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(SV.Raised).clickable(onClick = onClick).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(value, style = MaterialTheme.typography.bodyLarge, color = SV.Ink, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text("Changer", style = MaterialTheme.typography.labelMedium, color = SV.Teal)
    }
}

@Composable
private fun SheetTitle(text: String) {
    Text(text, style = MaterialTheme.typography.labelMedium, color = SV.Teal, modifier = Modifier.padding(top = 20.dp, bottom = 10.dp))
}

/**
 * La fiche d'un accessoire : son nom, sa pièce, et — pour un interrupteur variateur — ce que font ses boutons.
 *
 * Régler les boutons ici met EN PAUSE le réglage fait dans l'appli Philips Hue (il n'est pas effacé) et
 * installe des règles dans le pont. Éteindre l'interrupteur « Régler les boutons ici » rend la main à Philips Hue.
 */
@Composable
fun AccessorySheet(model: Model, a: Accessory, onClose: () -> Unit) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var renaming by remember { mutableStateOf(false) }
    var pickRoom by remember { mutableStateOf(false) }
    // Le brouillon du réglage des boutons (rien n'est envoyé au pont avant « Enregistrer »)
    val saved = model.switches[a.rid]
    var managed by remember { mutableStateOf(saved != null) }
    var group by remember { mutableStateOf(saved?.group ?: a.group ?: model.orderedRooms().firstOrNull()?.id ?: "0") }
    var onAction by remember { mutableStateOf(saved?.onAction ?: "on") }
    var offAction by remember { mutableStateOf(saved?.offAction ?: "off") }
    var pickTarget by remember { mutableStateOf(false) }
    // Choix d'une scène : pour quel bouton ("on" / "off"), null = fenêtre fermée
    var pickScene by remember { mutableStateOf<String?>(null) }
    fun sceneName(action: String) = model.scenes.firstOrNull { "scene:${it.id}" == action }?.name ?: "Scène"

    ModalBottomSheet(onDismissRequest = onClose, sheetState = state, containerColor = SV.Surface, contentColor = SV.Ink) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 28.dp)) {
            Row(
                Modifier.clip(RoundedCornerShape(12.dp)).clickable { renaming = true }.padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(a.name, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.width(8.dp))
                Icon(Icons.Filled.Edit, "Renommer", Modifier.size(16.dp), tint = SV.Muted)
            }
            Text(
                listOfNotNull(a.product.ifBlank { null }, a.battery?.let { "pile $it %" }, shortDate(a.lastUsed)?.let { "dernier appui $it" }).joinToString(" · "),
                style = MaterialTheme.typography.labelSmall, color = SV.Muted,
            )

            SheetTitle("Rangé dans")
            ChoiceRow(a.group?.let { model.roomName(it) } ?: "Aucune pièce") { pickRoom = true }

            SheetTitle("Boutons")
            if (a.buttons >= 4 && a.sensorId != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(end = 12.dp)) {
                        Text("Régler les boutons ici", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            "Le réglage de l'appli Philips Hue est mis en pause (pas effacé). Éteins cet interrupteur pour le retrouver.",
                            style = MaterialTheme.typography.labelSmall, color = SV.Muted, modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                    androidx.compose.material3.Switch(managed, {
                        managed = it
                        // Rendre la main : on retire nos règles tout de suite
                        if (!it && saved != null) model.releaseSwitch(a)
                    }, colors = switchColors)
                }
                if (managed) {
                    Text("Pièce commandée", style = MaterialTheme.typography.labelMedium, color = SV.Muted, modifier = Modifier.padding(top = 16.dp, bottom = 8.dp))
                    ChoiceRow(model.roomName(group)) { pickTarget = true }

                    Text("Bouton I (marche)", style = MaterialTheme.typography.labelMedium, color = SV.Muted, modifier = Modifier.padding(top = 16.dp, bottom = 8.dp))
                    androidx.compose.foundation.layout.FlowRow(
                        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp),
                        verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp),
                    ) {
                        CardChip("Rallumer comme avant", onAction == "on") { onAction = "on" }
                        CardChip("Lumière crème", onAction == "cream") { onAction = "cream" }
                        CardChip(if (onAction.startsWith("scene:")) "Scène : ${sceneName(onAction)}" else "Une scène…", onAction.startsWith("scene:")) { pickScene = "on" }
                    }

                    Text("Bouton O (arrêt)", style = MaterialTheme.typography.labelMedium, color = SV.Muted, modifier = Modifier.padding(top = 16.dp, bottom = 8.dp))
                    androidx.compose.foundation.layout.FlowRow(
                        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp),
                        verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp),
                    ) {
                        CardChip("Éteindre", offAction == "off") { offAction = "off" }
                        CardChip(if (offAction.startsWith("scene:")) "Scène : ${sceneName(offAction)}" else "Une scène…", offAction.startsWith("scene:")) { pickScene = "off" }
                    }
                    Text(
                        "Les deux boutons du milieu montent et baissent la luminosité (maintenir pour aller plus vite).",
                        style = MaterialTheme.typography.labelSmall, color = SV.Muted, modifier = Modifier.padding(top = 14.dp),
                    )
                    // Enregistrer : écrit les règles dans le pont
                    val changed = saved == null || saved.group != group || saved.onAction != onAction || saved.offAction != offAction
                    Text(
                        if (model.switchBusy) "Enregistrement…" else if (changed) "Enregistrer dans le pont" else "Enregistré",
                        style = MaterialTheme.typography.labelLarge, color = if (changed && !model.switchBusy) SV.OnTeal else SV.Muted,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        modifier = Modifier.padding(top = 16.dp).fillMaxWidth().clip(CircleShape)
                            .background(if (changed && !model.switchBusy) SV.Teal else SV.Raised)
                            .clickable(enabled = changed && !model.switchBusy) { model.applySwitch(a, SwitchConfig(group, onAction, offAction)) }
                            .padding(vertical = 16.dp),
                    )
                }
            } else {
                Text(
                    "Les boutons de cet accessoire se règlent dans l'appli Philips Hue (seuls les interrupteurs variateurs à 4 boutons se règlent ici).",
                    style = MaterialTheme.typography.labelSmall, color = SV.Muted,
                )
            }
        }
    }

    if (renaming) NameDialog("Nom de l'accessoire", a.name, { renaming = false }) { model.renameAccessory(a, it) }
    if (pickRoom) RoomPickerDialog(model, "Ranger « ${a.name} » dans…", a.group, withAll = false, onClose = { pickRoom = false }) { model.moveAccessory(a, it) }
    if (pickTarget) RoomPickerDialog(model, "Quelle pièce commande-t-il ?", group, withAll = true, onClose = { pickTarget = false }) {
        // Une scène appartient à une pièce : en changeant de pièce, on revient aux actions simples
        if (it != group) { group = it; if (onAction.startsWith("scene:")) onAction = "on"; if (offAction.startsWith("scene:")) offAction = "off" }
    }
    pickScene?.let { which ->
        val scenes = model.scenesOf(group)
        AlertDialog(
            onDismissRequest = { pickScene = null },
            containerColor = SV.Surface,
            title = { Text("Quelle scène ?") },
            text = {
                Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                    if (scenes.isEmpty()) Text("Cette pièce n'a pas de scène.", color = SV.Muted)
                    for (sc in scenes) {
                        val action = "scene:${sc.id}"
                        PickRow(sc.name, (if (which == "on") onAction else offAction) == action) {
                            if (which == "on") onAction = action else offAction = action
                            pickScene = null
                        }
                    }
                }
            },
            confirmButton = { TextButton({ pickScene = null }) { Text("Fermer") } },
        )
    }
}

/** La liste de tous les accessoires de la maison (ouverte depuis le bas de l'onglet Maison). */
@Composable
fun AccessoriesSheet(model: Model, list: List<Accessory>, title: String, onClose: () -> Unit) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onClose, sheetState = state, containerColor = SV.Surface, contentColor = SV.Ink) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 28.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            Text(
                "Interrupteurs et détecteurs reliés au pont. Touche-en un pour le renommer, le ranger dans une pièce ou régler ses boutons.",
                style = MaterialTheme.typography.labelSmall, color = SV.Muted, modifier = Modifier.padding(top = 4.dp, bottom = 8.dp),
            )
            for (a in list) AccessoryRow(model, a, showRoom = true)
        }
    }
}
