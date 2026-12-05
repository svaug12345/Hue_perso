package com.svaug.huemusique

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * Écran « Matériel » (Réglages → Les lampes → Matériel).
 * Une fiche par ampoule et par accessoire : on touche une ligne pour la déplier et voir
 *  - sa génération (estimée d'après le modèle),
 *  - ce qu'elle sait faire ou non (✓ / ✕),
 *  - ses caractéristiques (modèle, fabricant, flux lumineux, logiciel…).
 * Tout est LU dans le pont : cet écran ne modifie rien.
 */
@Composable
fun DevicesScreen(model: Model) {
    // Identifiant de la fiche dépliée (une seule à la fois, pour garder l'écran lisible)
    var open by remember { mutableStateOf<String?>(null) }
    val all = model.devices

    Column(Modifier.fillMaxSize().background(SV.Bg).safeDrawingPadding()) {
        Row(Modifier.fillMaxWidth().padding(start = 8.dp, top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { model.showDevices = false }) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "Retour", tint = SV.Ink)
            }
            Text("Matériel", style = MaterialTheme.typography.headlineSmall, color = SV.Ink)
        }
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            when {
                all == null -> Text("Lecture du pont…", style = MaterialTheme.typography.bodyMedium, color = SV.Muted, modifier = Modifier.padding(top = 12.dp))
                all.isEmpty() -> Text("Aucun appareil trouvé. Vérifie la connexion au pont.", style = MaterialTheme.typography.bodyMedium, color = SV.Muted, modifier = Modifier.padding(top = 12.dp))
                else -> {
                    val lamps = all.filter { it.lamp }
                    val others = all.filter { !it.lamp }
                    Text("Touche un appareil pour voir sa fiche.", style = MaterialTheme.typography.labelSmall, color = SV.Muted)
                    if (lamps.isNotEmpty()) SectionTitle("Ampoules et luminaires", lamps.size)
                    for (d in lamps) DeviceCard(d, model, open == d.id) { open = if (open == d.id) null else d.id }
                    if (others.isNotEmpty()) SectionTitle("Interrupteurs et accessoires", others.size)
                    for (d in others) DeviceCard(d, model, open == d.id) { open = if (open == d.id) null else d.id }
                }
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String, count: Int) {
    Text("$text · $count", style = MaterialTheme.typography.labelMedium, color = SV.Teal, modifier = Modifier.padding(top = 14.dp, bottom = 2.dp))
}

/** La fiche d'un appareil : une ligne repliée (nom, produit, pièce), dépliée au toucher. */
@Composable
private fun DeviceCard(d: DeviceInfo, model: Model, expanded: Boolean, onToggle: () -> Unit) {
    // Pour un accessoire, la pièce vient de ce que l'appli connaît déjà (même nom d'accessoire)
    val room = d.room ?: model.accessories.firstOrNull { it.name == d.name }?.group?.let { g -> model.rooms.firstOrNull { it.id == g }?.name }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(SV.Surface).clickable(onClick = onToggle).padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(if (d.lamp) Ic.Bulb else Ic.Remote, null, Modifier.size(20.dp), tint = SV.Teal)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(d.name, style = MaterialTheme.typography.bodyLarge, color = SV.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    listOfNotNull(d.product.takeIf { it.isNotBlank() }, room).joinToString(" · "),
                    style = MaterialTheme.typography.labelSmall, color = SV.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            // Un point chaud signale une mise à jour du logiciel de l'appareil en attente
            if (d.updateReady) Box(Modifier.size(8.dp).clip(CircleShape).background(SV.Warm))
        }
        if (!expanded) return@Column

        if (d.generation != null) {
            Text(d.generation, style = MaterialTheme.typography.bodyMedium, color = SV.Warm, modifier = Modifier.padding(top = 12.dp))
            Text("Estimé d'après le numéro de modèle.", style = MaterialTheme.typography.labelSmall, color = SV.Muted)
        }
        if (d.updateReady) Text("Une mise à jour de son logiciel est prête (à lancer dans l'appli Philips Hue).", style = MaterialTheme.typography.labelSmall, color = SV.Warm, modifier = Modifier.padding(top = 8.dp))

        // ---- ce qu'il sait faire ou non
        Text("Ce qu'il sait faire", style = MaterialTheme.typography.labelMedium, color = SV.Teal, modifier = Modifier.padding(top = 14.dp, bottom = 4.dp))
        for ((label, yes, detail) in d.can) {
            Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.Top) {
                Text(if (yes) "✓" else "✕", style = MaterialTheme.typography.bodyMedium, color = if (yes) SV.Teal else SV.Muted, modifier = Modifier.width(22.dp))
                Column(Modifier.weight(1f)) {
                    // Ce qu'il ne sait pas faire est grisé
                    Text(label, style = MaterialTheme.typography.bodyMedium, color = if (yes) SV.Ink else SV.Muted)
                    if (detail != null) Text(detail, style = MaterialTheme.typography.labelSmall, color = SV.Muted)
                }
            }
        }

        // ---- caractéristiques
        Spacer(Modifier.padding(vertical = 10.dp).fillMaxWidth().height(1.dp).background(SV.Line))
        for ((label, value) in d.facts) {
            Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                Text(label, style = MaterialTheme.typography.labelMedium, color = SV.Muted, modifier = Modifier.weight(0.45f))
                Text(value, style = MaterialTheme.typography.labelMedium, color = SV.Ink, modifier = Modifier.weight(0.55f))
            }
        }
    }
}
