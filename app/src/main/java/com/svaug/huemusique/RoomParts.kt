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

/** Une ligne d'accessoire : nom, modèle, pile, dernier appui. La toucher permet de le renommer. */
@Composable
fun AccessoryRow(model: Model, a: Accessory, showRoom: Boolean) {
    var renaming by remember { mutableStateOf(false) }
    val low = (a.battery ?: 100) <= 20
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { renaming = true }.padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Ic.Remote, null, Modifier.size(22.dp), tint = SV.Teal)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(a.name, style = MaterialTheme.typography.bodyLarge, color = SV.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            // Tout ce qu'on sait, sur une ligne : pièce, modèle, dernier appui
            val bits = listOfNotNull(
                if (showRoom) a.group?.let { model.roomName(it) } ?: "Sans pièce" else null,
                a.product.ifBlank { null },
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
        Spacer(Modifier.width(8.dp))
        Icon(Icons.Filled.Edit, "Renommer", Modifier.size(16.dp), tint = SV.Muted)
    }
    if (renaming) NameDialog("Nom de l'accessoire", a.name, { renaming = false }) { model.renameAccessory(a, it) }
}

/** La liste de tous les accessoires de la maison (ouverte depuis le bas de l'onglet Maison). */
@Composable
fun AccessoriesSheet(model: Model, list: List<Accessory>, title: String, onClose: () -> Unit) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onClose, sheetState = state, containerColor = SV.Surface, contentColor = SV.Ink) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 28.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            Text(
                "Interrupteurs et détecteurs reliés au pont : niveau de pile, dernier appui, nom. Ce que fait chaque bouton se règle pour l'instant dans l'appli Philips Hue.",
                style = MaterialTheme.typography.labelSmall, color = SV.Muted, modifier = Modifier.padding(top = 4.dp, bottom = 8.dp),
            )
            for (a in list) AccessoryRow(model, a, showRoom = true)
        }
    }
}
