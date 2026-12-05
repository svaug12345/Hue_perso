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
                        // D'abord le classement des modèles, puis le détail ampoule par ampoule, pièce par pièce
                        if (lamps.isNotEmpty()) ModelRanking(lamps)
                        // Toucher une ligne : l'ampoule « respire » une fois dans la pièce (pour la repérer) et sa fiche s'ouvre
                        if (lamps.isNotEmpty()) CompareTable(lamps, sortBy, { sortBy = if (sortBy == it || it < 0) -1 else it }, open,
                            { if (open != it) model.identify(it); open = if (open == it) null else it }, model)
                        else if (shown.isNotEmpty()) Text("Le comparatif concerne les ampoules ; ce filtre ne montre que des accessoires.", style = MaterialTheme.typography.bodyMedium, color = SV.Muted)
                    } else {
                        Text("Touche un appareil pour voir sa fiche. Une ampoule touchée clignote une fois pour se faire repérer.", style = MaterialTheme.typography.labelSmall, color = SV.Muted)
                        if (lamps.isNotEmpty()) SectionTitle("Ampoules et luminaires", lamps.size)
                        for (d in lamps) DeviceCard(d, model, open == d.id) { if (open != d.id) model.identify(d.id); open = if (open == d.id) null else d.id }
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

/**
 * Note de performance d'une ampoule, sur 10, calculée à partir de ce que le pont déclare :
 *  - couleurs : 2 points (1,5 si l'ancienne gamme de couleurs A ou B, moins riche que la C)
 *  - blancs réglables du chaud au froid : 1 point
 *  - effets spéciaux : 1 point · dégradé : 1 point
 *  - compatible mode fluide : 2 points
 *  - puissance lumineuse : jusqu'à 3 points (3 à partir de 1 600 lumens, au prorata en dessous)
 * Ce n'est pas un test en laboratoire : juste un moyen rapide de repérer les modèles les plus complets.
 */
private fun DeviceInfo.score(): Float {
    var p = 0f
    if (can("Couleurs")) p += if (can.any { it.first.startsWith("Couleurs") && it.third == "gamme C" }) 2f else 1.5f
    if (can("Blanc chaud")) p += 1f
    if (can("Effets")) p += 1f
    if (can("Dégradé")) p += 1f
    if (can("Compatible mode fluide")) p += 2f
    p += 3f * (lumens().coerceAtMost(1600) / 1600f)
    return p
}

/** Flux lumineux maximum en lumens (0 si le pont ne le dit pas). */
private fun DeviceInfo.lumens() = fact("Flux lumineux max")?.substringBefore(' ')?.toIntOrNull() ?: 0

/** Une note affichée à la française : « 8,5 ». */
private fun note(v: Float) = String.format(java.util.Locale.FRANCE, "%.1f", v)

/**
 * Le classement des MODÈLES (et non des ampoules une par une) : les ampoules identiques sont regroupées,
 * et les modèles sont rangés du plus au moins performant. Le premier porte une étiquette.
 */
@Composable
private fun ModelRanking(lamps: List<DeviceInfo>) {
    // Un modèle = un nom de produit + un numéro de modèle
    val groups = lamps.groupBy { it.product to (it.fact("Modèle") ?: "") }
        .map { (k, list) -> Triple(k, list, list.maxOf { it.score() }) }
        .sortedByDescending { it.third }
    if (groups.isEmpty()) return
    val best = groups.first().third
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(SV.Surface).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Modèles, du plus au moins performant", style = MaterialTheme.typography.labelMedium, color = SV.Teal)
        for ((i, g) in groups.withIndex()) {
            val (key, list, sc) = g
            val d = list.first()
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${i + 1}", style = MaterialTheme.typography.titleMedium, color = SV.Muted, modifier = Modifier.width(26.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(key.first.ifBlank { "Modèle inconnu" }, style = MaterialTheme.typography.bodyMedium, color = SV.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                        // Le ou les modèles en tête portent une étiquette bien visible
                        if (sc >= best - 0.05f) {
                            Spacer(Modifier.width(8.dp))
                            Text("Le plus performant", style = MaterialTheme.typography.labelSmall, color = SV.OnTeal,
                                modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(SV.Warm).padding(horizontal = 8.dp, vertical = 2.dp), maxLines = 1)
                        }
                    }
                    // Ce qui fait sa note, en clair
                    val strengths = listOfNotNull(
                        "couleurs".takeIf { d.can("Couleurs") }, "blancs réglables".takeIf { d.can("Blanc chaud") },
                        "effets".takeIf { d.can("Effets") }, "dégradé".takeIf { d.can("Dégradé") }, "fluide".takeIf { d.can("Compatible mode fluide") },
                        d.lumens().takeIf { it > 0 }?.let { "$it lumens" },
                    )
                    Text(
                        listOfNotNull(key.second.takeIf { it.isNotBlank() }, "${list.size} ampoule${if (list.size > 1) "s" else ""}").joinToString(" · ") +
                            if (strengths.isEmpty()) "" else " · " + strengths.joinToString(", "),
                        style = MaterialTheme.typography.labelSmall, color = SV.Muted, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.width(8.dp))
                Text("${note(sc)}/10", style = MaterialTheme.typography.titleMedium, color = if (sc >= best - 0.05f) SV.Warm else SV.Ink)
            }
        }
        Text("Note : couleurs 2, blancs réglables 1, effets 1, dégradé 1, mode fluide 2, puissance lumineuse jusqu'à 3.", style = MaterialTheme.typography.labelSmall, color = SV.Muted)
    }
}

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
 * Le tableau comparatif : une ligne par ampoule, rangées PAR PIÈCE (séparateur au nom de la pièce, dans l'ordre de
 * l'onglet Maison), une colonne par capacité (✓ ou ✕), le flux lumineux et la note sur 10.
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
        val lumens: (DeviceInfo) -> Int = { it.lumens() }
        // Le tri s'applique À L'INTÉRIEUR de chaque pièce. Sans colonne choisie : les mieux notées d'abord.
        val order: (List<DeviceInfo>) -> List<DeviceInfo> = { l ->
            when {
                sortBy in cols.indices -> l.sortedByDescending { it.can(cols[sortBy].second) }
                sortBy == cols.size -> l.sortedByDescending(lumens)
                else -> l.sortedByDescending { it.score() }
            }
        }
        // Les pièces dans l'ordre choisi dans l'onglet Maison, puis les ampoules sans pièce
        val roomNames = model.orderedRooms().map { it.name }
        val byRoom = lamps.groupBy { it.room ?: "Sans pièce" }
        val rooms = roomNames.filter { it in byRoom } + byRoom.keys.filter { it !in roomNames }
        val best = lamps.maxOfOrNull { it.score() } ?: 0f
        val cell = if (wide) 64.dp else 40.dp
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            // ---- ligne de titres (touchables pour trier)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Ampoule", style = MaterialTheme.typography.labelSmall, color = SV.Muted, modifier = Modifier.weight(1f))
                for ((i, c) in cols.withIndex()) Text(
                    c.first, style = MaterialTheme.typography.labelSmall, color = if (sortBy == i) SV.Teal else SV.Muted, maxLines = 1,
                    textAlign = TextAlign.Center, modifier = Modifier.width(cell).clip(RoundedCornerShape(6.dp)).clickable { onSort(i) }.padding(vertical = 8.dp),
                )
                // Sur un écran étroit, la note remplace les lumens (qu'on retrouve dans le classement des modèles)
                if (wide) Text(
                    "Lumens", style = MaterialTheme.typography.labelSmall, color = if (sortBy == cols.size) SV.Teal else SV.Muted, maxLines = 1,
                    textAlign = TextAlign.Center, modifier = Modifier.width(72.dp).clip(RoundedCornerShape(6.dp)).clickable { onSort(cols.size) }.padding(vertical = 8.dp),
                )
                Text(
                    "Note", style = MaterialTheme.typography.labelSmall, color = if (sortBy !in 0..cols.size) SV.Teal else SV.Muted, maxLines = 1,
                    textAlign = TextAlign.Center, modifier = Modifier.width(46.dp).clip(RoundedCornerShape(6.dp)).clickable { onSort(-1) }.padding(vertical = 8.dp),
                )
            }
            for (room in rooms) {
              // ---- séparateur de pièce : son nom, le nombre d'ampoules, et un filet
              Row(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                  Text("$room · ${byRoom[room]?.size ?: 0}", style = MaterialTheme.typography.labelMedium, color = SV.Teal)
                  Spacer(Modifier.width(10.dp))
                  Spacer(Modifier.weight(1f).height(1.dp).background(SV.Line))
              }
              for (d in order(byRoom[room].orEmpty())) {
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
                    if (wide) Text(if (lm > 0) "$lm" else "—", style = MaterialTheme.typography.labelMedium, color = SV.Ink,
                        textAlign = TextAlign.Center, modifier = Modifier.width(72.dp))
                    // La note sur 10 ; les meilleures de la liste ressortent en couleur chaude
                    val sc = d.score()
                    Text(note(sc), style = MaterialTheme.typography.titleSmall, color = if (sc >= best - 0.05f) SV.Warm else SV.Ink,
                        textAlign = TextAlign.Center, modifier = Modifier.width(46.dp))
                }
                // La fiche complète s'ouvre sous la ligne touchée
                if (open == d.id) DeviceCard(d, model, true) { onOpen(d.id) }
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
