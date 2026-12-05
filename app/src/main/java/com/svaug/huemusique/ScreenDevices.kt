package com.svaug.huemusique

import androidx.compose.foundation.background
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.BoxWithConstraints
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
    // Filtre choisi (un seul à la fois) et affichage : fiches détaillées ou tableau comparatif
    var filter by remember { mutableStateOf(Filter.ALL) }
    var compare by remember { mutableStateOf(false) }
    // Colonne de tri du tableau (-1 = par nom)
    var sortBy by remember { mutableStateOf(-1) }
    val all = model.devices

    Column(Modifier.fillMaxSize().background(SV.Bg).safeDrawingPadding()) {
        Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 12.dp, top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { model.showDevices = false }) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "Retour", tint = SV.Ink)
            }
            Text("Matériel", style = MaterialTheme.typography.headlineSmall, color = SV.Ink, modifier = Modifier.weight(1f))
            // Bascule fiches ↔ tableau comparatif
            Chip("Fiches", !compare) { compare = false }
            Spacer(Modifier.width(8.dp))
            Chip("Comparer", compare) { compare = true }
        }
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            when {
                all == null -> Text("Lecture du pont…", style = MaterialTheme.typography.bodyMedium, color = SV.Muted, modifier = Modifier.padding(top = 12.dp))
                all.isEmpty() -> Text("Aucun appareil trouvé. Vérifie la connexion au pont.", style = MaterialTheme.typography.bodyMedium, color = SV.Muted, modifier = Modifier.padding(top = 12.dp))
                else -> {
                    // ---- les filtres, avec le nombre d'appareils concernés (un filtre vide n'est pas proposé)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (f in Filter.values()) {
                            val n = all.count { f.keep(it) }
                            if (n > 0 || f == Filter.ALL) Chip("${f.label} · $n", filter == f) { filter = f }
                        }
                    }
                    val shown = all.filter { filter.keep(it) }
                    val lamps = shown.filter { it.lamp }
                    val others = shown.filter { !it.lamp }
                    if (shown.isEmpty()) Text("Aucun appareil ne correspond à ce filtre.", style = MaterialTheme.typography.bodyMedium, color = SV.Muted)

                    if (compare) {
                        // ---- tableau comparatif : une ligne par ampoule, une colonne par capacité
                        if (lamps.isNotEmpty()) CompareTable(lamps, sortBy, { sortBy = if (sortBy == it) -1 else it }, open, { open = if (open == it) null else it }, model)
                        else if (shown.isNotEmpty()) Text("Le comparatif concerne les ampoules ; ce filtre ne montre que des accessoires.", style = MaterialTheme.typography.bodyMedium, color = SV.Muted)
                    } else {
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
}

/** L'appareil sait-il faire ça ? On retrouve la capacité par le début de son libellé (voir HueBridge.devices). */
private fun DeviceInfo.can(prefix: String) = can.firstOrNull { it.first.startsWith(prefix) }?.second == true

/** Une caractéristique par son libellé (ex. « Flux lumineux max »), ou null. */
private fun DeviceInfo.fact(label: String) = facts.firstOrNull { it.first == label }?.second

/** Les filtres de l'écran Matériel : un libellé et la règle qui dit si un appareil est gardé. */
private enum class Filter(val label: String, val keep: (DeviceInfo) -> Boolean) {
    ALL("Tout", { true }),
    COLOR("Couleur", { it.lamp && it.can("Couleurs") }),
    WHITE("Blanc seulement", { it.lamp && !it.can("Couleurs") }),
    IN_ZONE("Dans la zone fluide", { it.lamp && it.can("Dans une zone") }),
    // Les lampes qui ne réagiront pas (ou moins vite) en mode fluide : c'est la liste à regarder en cas de souci
    OUT_ZONE("Hors zone fluide", { it.lamp && !it.can("Dans une zone") }),
    FX("Avec effets", { it.lamp && it.can("Effets") }),
    UPDATE("Mise à jour prête", { it.updateReady }),
    LOST("Non joignables", { it.fact("Joignable") == "non" }),
    ACCESSORIES("Accessoires", { !it.lamp }),
}

/**
 * Le tableau comparatif : une ligne par ampoule, une colonne par capacité (✓ ou ✕), plus le flux lumineux.
 * Toucher un titre de colonne trie par cette colonne (les ✓ d'abord, ou les plus lumineuses) ; toucher une ligne ouvre la fiche.
 * Sur un écran étroit on garde cinq colonnes ; sur tablette on ajoute le dégradé et la génération.
 */
@Composable
private fun CompareTable(lamps: List<DeviceInfo>, sortBy: Int, onSort: (Int) -> Unit, open: String?, onOpen: (String) -> Unit, model: Model) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val wide = maxWidth >= 560.dp
        // Colonnes : titre court, et ce qu'on regarde dans la fiche
        val cols = buildList {
            add("Coul." to "Couleurs"); add("Blancs" to "Blanc chaud"); add("Effets" to "Effets")
            if (wide) add("Dégr." to "Dégradé")
            add("Fluide" to "Compatible mode fluide"); add("Zone" to "Dans une zone")
        }
        val lumens: (DeviceInfo) -> Int = { it.fact("Flux lumineux max")?.substringBefore(' ')?.toIntOrNull() ?: 0 }
        val sorted = when {
            sortBy in cols.indices -> lamps.sortedByDescending { it.can(cols[sortBy].second) }
            sortBy == cols.size -> lamps.sortedByDescending(lumens)
            else -> lamps
        }
        val cell = if (wide) 64.dp else 40.dp
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            // ---- ligne de titres (touchables pour trier)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Ampoule", style = MaterialTheme.typography.labelSmall, color = SV.Muted, modifier = Modifier.weight(1f))
                for ((i, c) in cols.withIndex()) Text(
                    c.first, style = MaterialTheme.typography.labelSmall, color = if (sortBy == i) SV.Teal else SV.Muted, maxLines = 1,
                    textAlign = TextAlign.Center, modifier = Modifier.width(cell).clip(RoundedCornerShape(6.dp)).clickable { onSort(i) }.padding(vertical = 8.dp),
                )
                Text(
                    "Lumens", style = MaterialTheme.typography.labelSmall, color = if (sortBy == cols.size) SV.Teal else SV.Muted, maxLines = 1,
                    textAlign = TextAlign.Center, modifier = Modifier.width(if (wide) 72.dp else 46.dp).clip(RoundedCornerShape(6.dp)).clickable { onSort(cols.size) }.padding(vertical = 8.dp),
                )
            }
            for (d in sorted) {
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(SV.Surface).clickable { onOpen(d.id) }.padding(start = 12.dp, top = 10.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(d.name, style = MaterialTheme.typography.bodyMedium, color = SV.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        // Sur tablette, la génération tient sous le nom
                        if (wide && d.generation != null) Text(d.generation, style = MaterialTheme.typography.labelSmall, color = SV.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    for (c in cols) {
                        val yes = d.can(c.second)
                        Text(if (yes) "✓" else "✕", color = if (yes) SV.Teal else SV.Line, textAlign = TextAlign.Center,
                            style = MaterialTheme.typography.bodyLarge, modifier = Modifier.width(cell))
                    }
                    val lm = lumens(d)
                    Text(if (lm > 0) "$lm" else "—", style = MaterialTheme.typography.labelMedium, color = SV.Ink,
                        textAlign = TextAlign.Center, modifier = Modifier.width(if (wide) 72.dp else 46.dp))
                }
                // La fiche complète s'ouvre sous la ligne touchée
                if (open == d.id) DeviceCard(d, model, true) { onOpen(d.id) }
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
