package com.svaug.huemusique

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.text.KeyboardOptions
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** Raccourcis de teinte : trois blancs puis cinq couleurs (les mêmes pour une pièce ou pour le sélecteur). */
private val PRESETS: List<Look> = listOf(
    Look(true, 0f, 0f, 400),    // crème : blanc très chaud
    Look(true, 0f, 0f, 300),    // blanc neutre
    Look(true, 0f, 0f, 180),    // blanc froid, lumière du jour
) + listOf(0f, 30f, 120f, 225f, 285f).map { Look(false, it, 1f, 366) }   // rouge, orange, vert, bleu, violet

/** Nom français des effets spéciaux que le pont annonce (nom technique → nom affiché). */
private val FX_NAMES = mapOf(
    "candle" to "Bougie", "fire" to "Feu de cheminée", "sparkle" to "Scintillement", "prism" to "Prisme",
    "opal" to "Opale", "glisten" to "Miroitement", "underwater" to "Sous l'eau", "cosmos" to "Cosmos",
    "sunbeam" to "Rayon de soleil", "enchant" to "Enchantement",
)

/**
 * Une pièce en grand : l'interrupteur et la luminosité de la pièce, sa couleur, ses scènes,
 * puis ses lampes une par une. C'est ici qu'on renomme, qu'on change une lampe de pièce
 * et qu'on lance les effets spéciaux des lampes qui en ont.
 */
@Composable
fun RoomScreen(model: Model) {
    val id = model.openRoomId ?: return
    val entry = model.groups().firstOrNull { it.first.id == id }
    if (entry == null) {
        // La pièce n'existe plus (ou n'a plus de lampe) : on revient à la liste
        LaunchedEffect(Unit) { model.openRoomId = null }
        return
    }
    val (room, members) = entry
    val real = room.id.isNotEmpty()
    val isOn = roomIsOn(model, room, members)
    val bri = model.bri["g${room.id}"] ?: 254

    // Le sélecteur de couleur : null = fermé ; sinon les lampes cochées à l'ouverture (vide = toute la pièce)
    var picking by remember { mutableStateOf<Set<String>?>(null) }
    var sheetLamp by remember { mutableStateOf<String?>(null) }
    var renaming by remember { mutableStateOf(false) }
    // Scènes jouées "animées" ou figées ; vitesse des animations ; fenêtre « ✨ Décrire »
    var animated by rememberSaveable { mutableStateOf(false) }
    var speed by rememberSaveable { mutableStateOf(0.35) }
    var describing by remember { mutableStateOf(false) }
    // Mode « Organiser » des scènes et animations ; scène dont on confirme la suppression ; ajout d'un accessoire
    var organising by remember { mutableStateOf(false) }
    var deleteScene by remember { mutableStateOf<HueScene?>(null) }
    var renameScene by remember { mutableStateOf<HueScene?>(null) }
    var addingAccessory by remember { mutableStateOf(false) }

    picking?.let { initial ->
        // Le retour d'Android referme d'abord le sélecteur
        BackHandler { picking = null }
        ColorPicker(model, room, members, initial) { picking = null }
        return
    }

    Column(Modifier.fillMaxSize().background(SV.Bg).safeDrawingPadding()) {
        // ---------------------------------------------------------- en-tête : retour, nom, interrupteur
        Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 20.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { model.openRoomId = null }) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "Retour", tint = SV.Ink)
            }
            Row(
                Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable(enabled = real) { renaming = true }.padding(vertical = 6.dp, horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    room.name, style = MaterialTheme.typography.headlineSmall, color = SV.Ink,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                )
                if (real) {
                    Spacer(Modifier.width(8.dp))
                    Icon(Icons.Filled.Edit, "Renommer la pièce", Modifier.size(16.dp), tint = SV.Muted)
                }
            }
            if (real) Switch(isOn, { model.switch("g", room.id, it, members) }, colors = switchColors)
        }
        if (real) {
            AnimatedVisibility(isOn) {
                Row(Modifier.padding(start = 20.dp, end = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                    ThinSlider(
                        (bri - 1) / 253f, { v, done -> model.dim("g", room.id, (1 + v * 253).toInt(), done, members) },
                        modifier = Modifier.weight(1f), color = SV.Ink,
                    )
                    Text("${pct(bri)} %", style = MaterialTheme.typography.labelMedium, color = SV.Muted, modifier = Modifier.padding(start = 12.dp))
                }
            }
        }

        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 24.dp),
        ) {
            // ------------------------------------------------------ couleur de la pièce
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(SV.Surface).padding(14.dp)) {
                // Ouvre la roue des couleurs pour toute la pièce
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { picking = emptySet() }.padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    WheelBadge(Modifier.size(34.dp))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Couleur", style = MaterialTheme.typography.titleMedium, color = SV.Ink)
                        Text("Roue des couleurs et des blancs, lampe par lampe ou toute la pièce", style = MaterialTheme.typography.labelSmall, color = SV.Muted)
                    }
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.size(20.dp), tint = SV.Muted)
                }
                Spacer(Modifier.height(12.dp))
                // Raccourcis : une teinte pour toute la pièce, d'un geste
                PresetRow { look -> model.paint(room, members, all = real, look = look, done = true) }
            }

            // ------------------------------------------------------ scènes du pont, en tuiles à leurs couleurs
            val scenes = model.scenesOf(room.id)
            val playing = model.animating[room.id]
            if (real && scenes.isNotEmpty()) {
                Row(Modifier.padding(top = 22.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Scènes", style = MaterialTheme.typography.titleMedium, color = SV.Ink, modifier = Modifier.weight(1f))
                    if (!organising) {
                        // Animées : le pont fait varier lentement les couleurs de la scène entre les lampes
                        Text("Animées", style = MaterialTheme.typography.labelMedium, color = if (animated) SV.Teal else SV.Muted)
                        Switch(animated, { animated = it }, colors = switchColors, modifier = Modifier.scale(0.72f))
                    }
                    // Organiser : changer l'ordre, supprimer (scènes et animations)
                    Text(
                        if (organising) "Terminé" else "Organiser", style = MaterialTheme.typography.labelLarge, color = SV.Teal,
                        modifier = Modifier.clip(CircleShape).clickable { organising = !organising }.padding(horizontal = 10.dp, vertical = 8.dp),
                    )
                }
                if (organising) {
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(SV.Surface).padding(start = 14.dp, end = 2.dp)) {
                        scenes.forEachIndexed { i, sc ->
                            EditRow(sc.name, sc.colors.map { Color(it) }, i > 0, i < scenes.size - 1,
                                onUp = { model.moveScene(sc, -1) }, onDown = { model.moveScene(sc, +1) }, onDelete = { deleteScene = sc },
                                onRename = { renameScene = sc })
                        }
                    }
                } else {
                    Grid(scenes, columns = 3, gap = 10.dp) { sc ->
                        ColorTile(sc.name, sc.colors.map { Color(it) }, selected = playing?.first == sc.rid && sc.rid != null) {
                            model.recallScene(sc, dynamic = animated)
                        }
                    }
                }
            }

            // ------------------------------------------------------ animations : des couleurs qui varient doucement
            if (real) {
                Row(Modifier.padding(top = 22.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Animations", style = MaterialTheme.typography.titleMedium, color = SV.Ink, modifier = Modifier.weight(1f))
                    // Sans scène dans la pièce, le bouton « Organiser » se trouve ici
                    if (scenes.isEmpty()) Text(
                        if (organising) "Terminé" else "Organiser", style = MaterialTheme.typography.labelLarge, color = SV.Teal,
                        modifier = Modifier.clip(CircleShape).clickable { organising = !organising }.padding(horizontal = 10.dp, vertical = 8.dp),
                    )
                }
                if (organising) {
                    Column(Modifier.fillMaxWidth().padding(top = 6.dp).clip(RoundedCornerShape(20.dp)).background(SV.Surface).padding(start = 14.dp, end = 2.dp)) {
                        val list = model.animations
                        list.forEachIndexed { i, p ->
                            EditRow(p.name.substringBefore(" ("), p.colors(), i > 0, i < list.size - 1,
                                onUp = { model.moveAnimation(p, -1) }, onDown = { model.moveAnimation(p, +1) }, onDelete = { model.deleteAnimation(p) })
                        }
                    }
                    Text(
                        "Rétablir les animations d'origine", style = MaterialTheme.typography.labelLarge, color = SV.Teal,
                        modifier = Modifier.padding(top = 6.dp).clip(CircleShape).clickable { model.resetAnimations() }.padding(horizontal = 10.dp, vertical = 10.dp),
                    )
                } else {
                    Text(
                        "Les lampes passent d'une couleur à l'autre. Quand le pont s'en charge, ça continue téléphone éteint.",
                        style = MaterialTheme.typography.labelSmall, color = SV.Muted, modifier = Modifier.padding(bottom = 10.dp),
                    )
                    // null = la tuile « ✨ Décrire »
                    val tiles: List<Palette?> = model.animations + listOf(null)
                    Grid(tiles, columns = 3, gap = 10.dp) { p ->
                        if (p == null) {
                            val shape = RoundedCornerShape(18.dp)
                            Column(
                                Modifier.fillMaxWidth().height(68.dp).clip(shape).border(1.5.dp, SV.Line, shape).clickable { describing = true },
                                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
                            ) {
                                Icon(Ic.Sparkle, null, Modifier.size(20.dp), tint = SV.Teal)
                                Text("Décrire", style = MaterialTheme.typography.labelSmall, color = SV.Teal)
                            }
                        } else {
                            val label = p.name.substringBefore(" (")
                            ColorTile(label, p.colors(), selected = playing?.second == label) { model.playAnimation(room, members, label, p, speed) }
                        }
                    }
                    // La vitesse : un curseur, comme pour la luminosité. Relâché, il s'applique à l'animation en cours.
                    Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Vitesse", style = MaterialTheme.typography.labelMedium, color = SV.Muted)
                        ThinSlider(
                            speed.toFloat(), { v, done -> speed = v.toDouble(); if (done) model.setAnimSpeed(room, speed) },
                            modifier = Modifier.weight(1f).padding(horizontal = 12.dp),
                        )
                        Text(
                            when { speed < 0.25 -> "lente"; speed < 0.6 -> "moyenne"; speed < 0.9 -> "vive"; else -> "très vive" },
                            style = MaterialTheme.typography.labelMedium, color = SV.Muted, modifier = Modifier.width(64.dp),
                        )
                    }
                }
                // Ce qui tourne en ce moment, et comment l'arrêter
                if (model.animBusy || playing != null) {
                    Row(
                        Modifier.fillMaxWidth().padding(top = 12.dp).clip(RoundedCornerShape(16.dp)).background(SV.TealSoft).padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            when {
                                model.animBusy -> "Je prépare l'animation…"
                                // Menée par le téléphone : on prévient qu'elle s'arrête si l'appli est fermée
                                model.phoneAnimated[room.id] == true -> "En cours : ${playing?.second} (par le téléphone)"
                                else -> "En cours : ${playing?.second}"
                            },
                            style = MaterialTheme.typography.labelLarge, color = SV.Ink, modifier = Modifier.weight(1f).padding(vertical = 8.dp),
                        )
                        if (!model.animBusy) TextButton({ model.stopAnimation(room) }) { Text("Arrêter", color = SV.Teal) }
                    }
                    // Si le pont anime trop discrètement : on peut confier l'animation au téléphone
                    if (!model.animBusy && playing != null && model.phoneAnimated[room.id] != true) {
                        Text(
                            "Trop discret ? Animer par le téléphone", style = MaterialTheme.typography.labelMedium, color = SV.Teal,
                            modifier = Modifier.padding(top = 4.dp).clip(CircleShape).clickable { model.animateByPhone(room, members) }.padding(horizontal = 10.dp, vertical = 8.dp),
                        )
                    }
                }
            }

            // ------------------------------------------------------ accessoires de la pièce (interrupteurs, détecteurs)
            val accessories = model.accessories.filter { it.group == room.id }
            // Ceux qu'on peut encore ajouter à cette pièce : tous les autres
            val others = model.accessories.filter { it.group != room.id }
            if (real && (accessories.isNotEmpty() || others.isNotEmpty())) {
                SectionCaption(if (accessories.size > 1) "${accessories.size} accessoires" else if (accessories.size == 1) "1 accessoire" else "Accessoires")
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(SV.Surface).padding(horizontal = 14.dp, vertical = 4.dp)) {
                    for (a in accessories) AccessoryRow(model, a, showRoom = false)
                    if (others.isNotEmpty()) {
                        Text(
                            "+ Ajouter un interrupteur à cette pièce", style = MaterialTheme.typography.labelLarge, color = SV.Teal,
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { addingAccessory = true }.padding(vertical = 14.dp),
                        )
                    }
                }
            }

            // ------------------------------------------------------ lampes
            SectionCaption(if (members.size > 1) "${members.size} lampes" else "1 lampe")
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(SV.Surface).padding(start = 14.dp, end = 4.dp)) {
                members.forEachIndexed { i, l ->
                    if (i > 0) Spacer(Modifier.fillMaxWidth().padding(end = 10.dp).height(1.dp).background(SV.Line))
                    LampRow(model, l, onColor = { picking = setOf(l.id) }, onMore = { sheetLamp = l.id })
                }
            }
        }
    }

    // ---------------------------------------------------------- feuilles et dialogues
    members.firstOrNull { it.id == sheetLamp }?.let { l ->
        LampSheet(model, l, room, onColor = { sheetLamp = null; picking = setOf(l.id) }) { sheetLamp = null }
    }
    if (renaming) NameDialog("Nom de la pièce", room.name, { renaming = false }) { model.renameRoom(room, it) }
    renameScene?.let { sc -> NameDialog("Nom de la scène", sc.name, { renameScene = null }) { model.renameScene(sc, it) } }
    deleteScene?.let { sc ->
        // Une scène est enregistrée dans le pont : la supprimer l'enlève aussi de l'appli Philips Hue
        AlertDialog(
            onDismissRequest = { deleteScene = null },
            containerColor = SV.Surface,
            title = { Text("Supprimer « ${sc.name} » ?") },
            text = { Text("La scène sera effacée du pont : elle disparaîtra aussi de l'appli Philips Hue.", color = SV.Muted) },
            confirmButton = { TextButton({ model.deleteScene(sc); deleteScene = null }) { Text("Supprimer") } },
            dismissButton = { TextButton({ deleteScene = null }) { Text("Annuler") } },
        )
    }
    if (addingAccessory) {
        // Choisir, parmi les accessoires des autres pièces (ou sans pièce), celui qu'on range ici
        val others = model.accessories.filter { it.group != room.id }
        AlertDialog(
            onDismissRequest = { addingAccessory = false },
            containerColor = SV.Surface,
            title = { Text("Ajouter à ${room.name}") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    for (a in others) {
                        Column(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                                .clickable { model.moveAccessory(a, room.id); addingAccessory = false }.padding(horizontal = 12.dp, vertical = 10.dp),
                        ) {
                            Text(a.name, style = MaterialTheme.typography.bodyLarge, color = SV.Ink)
                            Text(a.group?.let { "Actuellement : ${model.roomName(it)}" } ?: "Sans pièce", style = MaterialTheme.typography.labelSmall, color = SV.Muted)
                        }
                    }
                }
            },
            confirmButton = { TextButton({ addingAccessory = false }) { Text("Fermer") } },
        )
    }
    if (describing) {
        // Sans clé API Claude, on la demande d'abord (la même que pour « ✨ Décrire » de l'onglet Musique)
        if (!model.hasKey) KeyDialog(model) { if (!model.hasKey) describing = false }
        else NameDialog("Quelle ambiance ? (ex. Noël, aurore boréale)", "", { describing = false }) { model.aiAnimation(room, members, it) }
    }
}

/**
 * Une ligne du mode « Organiser » : un aperçu des couleurs, le nom, deux flèches et une corbeille.
 * (Scènes et animations partagent la même ligne.)
 */
@Composable
private fun EditRow(
    name: String, colors: List<Color>, canUp: Boolean, canDown: Boolean,
    onUp: () -> Unit, onDown: () -> Unit, onDelete: () -> Unit, onRename: (() -> Unit)? = null,
) {
    Row(Modifier.fillMaxWidth().height(52.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(26.dp).clip(CircleShape).then(
                when {
                    colors.isEmpty() -> Modifier.background(SV.Raised)
                    colors.size == 1 -> Modifier.background(colors[0])
                    else -> Modifier.background(Brush.linearGradient(colors))
                }
            ),
        )
        Spacer(Modifier.width(12.dp))
        // Toucher le nom le change (quand c'est possible : les scènes ; un petit crayon le signale)
        Row(
            Modifier.weight(1f).then(if (onRename != null) Modifier.clip(RoundedCornerShape(10.dp)).clickable(onClick = onRename) else Modifier).padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(name, style = MaterialTheme.typography.bodyLarge, color = SV.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            if (onRename != null) {
                Spacer(Modifier.width(8.dp))
                Icon(Icons.Filled.Edit, "Renommer", Modifier.size(14.dp), tint = SV.Muted)
            }
        }
        IconButton(onClick = onUp, enabled = canUp) { Icon(Icons.Filled.KeyboardArrowUp, "Monter", tint = if (canUp) SV.Teal else SV.Line) }
        IconButton(onClick = onDown, enabled = canDown) { Icon(Icons.Filled.KeyboardArrowDown, "Descendre", tint = if (canDown) SV.Teal else SV.Line) }
        IconButton(onClick = onDelete) { Icon(Icons.Filled.Delete, "Supprimer", tint = SV.Muted) }
    }
}

@Composable
private fun SectionCaption(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, color = SV.Ink, modifier = Modifier.padding(top = 22.dp, bottom = 10.dp))
}

/** Petite roue arc-en-ciel : le pictogramme du sélecteur de couleur. */
@Composable
private fun WheelBadge(modifier: Modifier) {
    Box(
        modifier.clip(CircleShape).background(Brush.sweepGradient(WHEEL_COLORS))
            .background(Brush.radialGradient(listOf(Color.White, Color.White.copy(alpha = 0f)))),
    )
}

/** Rangée des huit raccourcis de teinte (ils se partagent la largeur : rien à faire défiler). */
@Composable
private fun PresetRow(onPick: (Look) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        for (p in PRESETS) {
            Box(
                Modifier.weight(1f).aspectRatio(1f).clip(CircleShape).background(p.color())
                    .border(1.dp, Color.White.copy(alpha = 0.15f), CircleShape).clickable { onPick(p) },
            )
        }
    }
}

/**
 * Une lampe dans la pièce : pastille à sa couleur (la toucher ouvre la roue pour cette lampe),
 * nom, pourcentage, interrupteur, et « ⋮ » pour ses options. Allumée, son curseur apparaît dessous.
 */
@Composable
private fun LampRow(model: Model, l: Lamp, onColor: () -> Unit, onMore: () -> Unit) {
    val isOn = (model.on["l${l.id}"] ?: false) && l.reachable
    val bri = model.bri["l${l.id}"] ?: 254
    val tint = model.looks[l.id]?.color() ?: SV.Warm
    val effect = model.fx[l.id]?.current?.takeIf { it != "no_effect" }
    Column {
        Row(Modifier.height(52.dp), verticalAlignment = Alignment.CenterVertically) {
            // Pastille : la couleur du moment (grise si la lampe est éteinte ou injoignable)
            Box(
                Modifier.size(26.dp).clip(CircleShape).background(if (isOn) tint else SV.Line)
                    .clickable(enabled = l.reachable, onClick = onColor),
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).clickable(onClick = onMore).padding(vertical = 6.dp)) {
                Text(
                    l.name, style = MaterialTheme.typography.bodyLarge, color = if (l.reachable) SV.Ink else SV.Muted,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Text(
                    when {
                        !l.reachable -> "Injoignable"
                        !isOn -> "Éteinte"
                        effect != null -> "${pct(bri)} % · ${FX_NAMES[effect] ?: effect}"
                        else -> "${pct(bri)} %"
                    },
                    style = MaterialTheme.typography.labelSmall, color = SV.Muted,
                )
            }
            if (l.reachable) Switch(isOn, { model.switch("l", l.id, it) }, colors = switchColors, modifier = Modifier.scale(0.78f))
            IconButton(onClick = onMore) { Icon(Icons.Filled.MoreVert, "Options de la lampe", tint = SV.Muted) }
        }
        AnimatedVisibility(isOn) {
            ThinSlider(
                (bri - 1) / 253f, { v, done -> model.dim("l", l.id, (1 + v * 253).toInt(), done) },
                modifier = Modifier.padding(end = 14.dp, bottom = 4.dp), color = SV.Ink,
            )
        }
    }
}

/** Les options d'une lampe : couleur, effets spéciaux (si elle en a), nom, pièce. */
@Composable
private fun LampSheet(model: Model, l: Lamp, room: Room, onColor: () -> Unit, onClose: () -> Unit) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var renaming by remember { mutableStateOf(false) }
    var choosingRoom by remember { mutableStateOf(false) }
    val fx = model.fx[l.id]

    ModalBottomSheet(onDismissRequest = onClose, sheetState = state, containerColor = SV.Surface, contentColor = SV.Ink) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 28.dp)) {
            // Nom (le toucher le change)
            Row(
                Modifier.clip(RoundedCornerShape(12.dp)).clickable { renaming = true }.padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(l.name, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.width(8.dp))
                Icon(Icons.Filled.Edit, "Renommer la lampe", Modifier.size(16.dp), tint = SV.Muted)
            }
            Text(
                (if (l.color) "Lampe couleur" else if (l.hasCt) "Lampe blanche réglable" else "Lampe blanche") +
                    if (!l.reachable) " · injoignable" else "",
                style = MaterialTheme.typography.labelSmall, color = SV.Muted,
            )

            if (l.reachable && (l.color || l.hasCt)) {
                Spacer(Modifier.height(16.dp))
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(SV.Raised).clickable(onClick = onColor).padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    WheelBadge(Modifier.size(28.dp))
                    Spacer(Modifier.width(12.dp))
                    Text(if (l.color) "Choisir sa couleur" else "Choisir son blanc", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.size(20.dp), tint = SV.Muted)
                }
            }

            // Effets spéciaux : seulement pour les lampes qui en annoncent
            if (l.reachable && fx != null) {
                SheetCaption("Effets")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    CardChip("Aucun", fx.current == "no_effect") { model.setEffect(l, "no_effect") }
                    for (e in fx.effects) CardChip(FX_NAMES[e] ?: e, fx.current == e) { model.setEffect(l, e) }
                }
            }

            // Changer de pièce : une ligne qui ouvre le sélecteur (même ordre et mêmes séparateurs que la liste Maison)
            if (model.rooms.size > 1) {
                SheetCaption("Pièce")
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(SV.Raised).clickable { choosingRoom = true }.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(room.name, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("Changer", style = MaterialTheme.typography.labelMedium, color = SV.Teal)
                }
            }
        }
    }
    if (choosingRoom) {
        RoomPickerDialog(model, "Ranger « ${l.name} » dans…", room.id, withAll = false, onClose = { choosingRoom = false }) { id ->
            model.rooms.firstOrNull { it.id == id }?.let { r -> if (r.id != room.id) { onClose(); model.moveLamp(l, r) } }
        }
    }
    if (renaming) NameDialog("Nom de la lampe", l.name, { renaming = false }) { model.renameLamp(l, it) }
}

@Composable
private fun SheetCaption(text: String) {
    Text(text, style = MaterialTheme.typography.labelMedium, color = SV.Teal, modifier = Modifier.padding(top = 20.dp, bottom = 10.dp))
}

/** Petit dialogue pour saisir un nom (pièce ou lampe). */
@Composable
fun NameDialog(title: String, initial: String, onClose: () -> Unit, allowEmpty: Boolean = false, onSave: (String) -> Unit) {
    var name by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onClose,
        containerColor = SV.Surface,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                name, { name = it.take(32) }, singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            )
        },
        confirmButton = { TextButton({ if (allowEmpty || name.isNotBlank()) onSave(name); onClose() }) { Text("Enregistrer") } },
        dismissButton = { TextButton(onClose) { Text("Annuler") } },
    )
}

// ============================================================================ le sélecteur de couleur

/** Les teintes de la roue, dans l'ordre où Android les dessine (à partir de « 3 heures », dans le sens des aiguilles). */
private val WHEEL_COLORS = listOf(0, 60, 120, 180, 240, 300, 360).map { Color.hsv(it % 360f, 1f, 1f) }

/**
 * Le sélecteur de couleur, en plein écran (rien ne défile : la roue ne peut pas partir avec la page).
 *  - deux roues : Couleurs (teinte autour, pastel vers le centre) et Blancs (froid en haut, chaud en bas)
 *  - chaque lampe de la pièce est une pastille posée sur la roue, à l'endroit de sa couleur
 *  - en bas : quelles lampes on règle — toute la pièce, ou seulement celles qu'on coche
 * Poser ou glisser le doigt sur la roue donne la couleur aux lampes réglées, en direct.
 */
@Composable
private fun ColorPicker(model: Model, room: Room, members: List<Lamp>, initial: Set<String>, onClose: () -> Unit) {
    val real = room.id.isNotEmpty()
    // Lampes cochées ; vide = toute la pièce
    var selected by remember { mutableStateOf(initial) }
    val usable = members.filter { it.reachable }
    val chosen = if (selected.isEmpty()) usable else usable.filter { it.id in selected }
    // On ne rallume pas ce qui est éteint : la couleur va aux lampes allumées… sauf si aucune ne l'est
    val lit = chosen.filter { model.on["l${it.id}"] == true }
    val targets = lit.ifEmpty { chosen }
    // Toute la pièce d'un coup = un seul ordre au pont (plus fluide)
    val all = real && selected.isEmpty() && targets.size == usable.size

    // Onglet de départ : Blancs si les lampes réglées sont surtout en blanc
    var white by remember {
        mutableStateOf(targets.isNotEmpty() && targets.count { model.looks[it.id]?.white == true } * 2 > targets.size)
    }
    // Une lampe "blanc seulement" ne peut pas prendre une couleur
    val noColor = !white && targets.none { it.color }

    Column(Modifier.fillMaxSize().background(SV.Bg).safeDrawingPadding()) {
        Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 20.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Retour", tint = SV.Ink) }
            Column(Modifier.weight(1f).padding(start = 4.dp)) {
                Text("Couleur", style = MaterialTheme.typography.headlineSmall, color = SV.Ink)
                Text(room.name, style = MaterialTheme.typography.labelMedium, color = SV.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            // Les deux roues
            Row(Modifier.clip(CircleShape).background(SV.Surface).padding(4.dp)) {
                Tab("Couleurs", !white) { white = false }
                Tab("Blancs", white) { white = true }
            }
        }

        // La roue prend toute la place restante (carrée, centrée)
        Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 28.dp, vertical = 12.dp), contentAlignment = Alignment.Center) {
            Wheel(
                white = white,
                pins = usable.mapNotNull { l ->
                    val look = model.looks[l.id] ?: return@mapNotNull null
                    // Sur la roue des couleurs on ne montre que les lampes en couleur, et inversement
                    if (look.white != white) null else Pin(look, l in targets, model.on["l${l.id}"] == true)
                },
                enabled = !noColor,
            ) { look, done -> model.paint(room, targets, all, look, done) }
            if (noColor) {
                Text(
                    "Ces lampes ne font que du blanc :\npasse sur l'onglet Blancs.",
                    style = MaterialTheme.typography.labelLarge, color = Color.White, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    modifier = Modifier.clip(RoundedCornerShape(16.dp)).background(Color.Black.copy(alpha = 0.55f)).padding(16.dp),
                )
            }
        }

        Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 18.dp)) {
            PresetRow { look ->
                white = look.white
                model.paint(room, targets, all, look, done = true)
            }
            Text(
                when {
                    selected.isEmpty() && lit.isNotEmpty() && lit.size < usable.size -> "Je règle les ${lit.size} lampes allumées de la pièce"
                    selected.isEmpty() -> "Je règle toute la pièce"
                    chosen.size == 1 -> "Je règle « ${chosen[0].name} »"
                    else -> "Je règle ${chosen.size} lampes"
                },
                style = MaterialTheme.typography.titleMedium, color = SV.Ink, modifier = Modifier.padding(top = 18.dp, bottom = 10.dp),
            )
            // Quelles lampes : toute la pièce, ou on en coche une ou plusieurs
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                LampChip("Toute la pièce", null, selected.isEmpty()) { selected = emptySet() }
                for (l in usable) {
                    val isOn = model.on["l${l.id}"] == true
                    LampChip(l.name, if (isOn) model.looks[l.id]?.color() else SV.Line, l.id in selected) {
                        selected = if (l.id in selected) selected - l.id else selected + l.id
                    }
                }
            }
        }
    }
}

/** Un onglet du sélecteur (Couleurs / Blancs). */
@Composable
private fun Tab(text: String, selected: Boolean, onClick: () -> Unit) {
    Text(
        text, style = MaterialTheme.typography.labelLarge, color = if (selected) SV.OnTeal else SV.Muted,
        modifier = Modifier.clip(CircleShape).background(if (selected) SV.Teal else Color.Transparent)
            .clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp),
    )
}

/** Puce d'une lampe dans le sélecteur : un point à sa couleur, son nom ; pleine quand elle est cochée. */
@Composable
private fun LampChip(text: String, dot: Color?, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.clip(CircleShape).background(if (selected) SV.Teal else SV.Surface).clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (dot != null) {
            Box(Modifier.size(12.dp).clip(CircleShape).background(dot).border(1.dp, Color.Black.copy(alpha = 0.25f), CircleShape))
            Spacer(Modifier.width(8.dp))
        }
        Text(text, style = MaterialTheme.typography.labelMedium, color = if (selected) SV.OnTeal else SV.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Une lampe posée sur la roue. active = elle fait partie des lampes qu'on règle ; lit = elle est allumée. */
private class Pin(val look: Look, val active: Boolean, val lit: Boolean)

/**
 * La roue elle-même.
 * Géométrie : on travaille dans un disque de rayon 1 centré sur la roue (x vers la droite, y vers le bas).
 *  - Couleurs : l'angle donne la teinte, la distance au centre la saturation (centre = blanc)
 *  - Blancs   : seule la hauteur compte — tout en haut le blanc le plus froid, tout en bas le plus chaud
 */
@Composable
private fun Wheel(white: Boolean, pins: List<Pin>, enabled: Boolean, onPick: (Look, Boolean) -> Unit) {
    val pick by rememberUpdatedState(onPick)
    val isWhite by rememberUpdatedState(white)
    val active by rememberUpdatedState(enabled)

    Canvas(
        Modifier.fillMaxSize()
            .pointerInput(Unit) {
                // Position du doigt (en pixels) → couleur
                fun lookAt(pos: Offset, size: IntSize): Look {
                    val r0 = min(size.width, size.height) / 2f
                    val dx = (pos.x - size.width / 2f) / r0
                    val dy = (pos.y - size.height / 2f) / r0
                    val dist = hypot(dx, dy)
                    // Un doigt qui sort de la roue reste "collé" à son bord
                    val k = if (dist > 1f) 1f / dist else 1f
                    return if (isWhite) Look(true, 0f, 0f, (153 + (dy * k + 1f) / 2f * 347f).roundToInt())
                    else Look(false, ((atan2(dy, dx) * 180f / PI.toFloat()) + 360f) % 360f, min(dist, 1f), 366)
                }
                awaitEachGesture {
                    val down = awaitFirstDown()
                    if (!active) return@awaitEachGesture
                    down.consume()
                    var last = down.position
                    pick(lookAt(last, size), false)
                    while (true) {
                        val e = awaitPointerEvent()
                        val c = e.changes.firstOrNull { it.id == down.id } ?: break
                        if (!c.pressed) break
                        c.consume()
                        last = c.position
                        pick(lookAt(last, size), false)
                    }
                    // Au relâchement, on envoie la couleur finale sans la limite de cadence
                    pick(lookAt(last, size), true)
                }
            },
    ) {
        val r0 = min(size.width, size.height) / 2f
        if (r0 <= 0f) return@Canvas
        val c = Offset(size.width / 2f, size.height / 2f)
        if (white) {
            drawCircle(
                Brush.verticalGradient(listOf(whiteColor(153), whiteColor(326), whiteColor(500)), startY = c.y - r0, endY = c.y + r0),
                r0, c,
            )
        } else {
            drawCircle(Brush.sweepGradient(WHEEL_COLORS, c), r0, c)
            // Voile blanc au centre : plus on s'approche du milieu, plus la couleur est pastel
            drawCircle(Brush.radialGradient(listOf(Color.White, Color.White.copy(alpha = 0f)), c, r0), r0, c)
        }
        if (!enabled) drawCircle(Color.Black.copy(alpha = 0.45f), r0, c)

        // Les lampes : d'abord celles qu'on ne règle pas (petites), puis celles qu'on règle (grosses, au-dessus)
        for (pass in 0..1) {
            pins.forEachIndexed { i, p ->
                if (p.active != (pass == 1)) return@forEachIndexed
                val pos = if (p.look.white) {
                    val uy = ((p.look.ct - 153) / 347f * 2f - 1f).coerceIn(-0.92f, 0.92f)
                    // Les blancs n'ont qu'une hauteur : on écarte un peu les lampes pour qu'elles ne se cachent pas
                    val room = sqrt(1f - uy * uy) * 0.7f
                    val ux = (((i % 5) - 2) * 0.16f).coerceIn(-room, room)
                    Offset(c.x + ux * r0, c.y + uy * r0)
                } else {
                    val a = p.look.hue / 180f * PI.toFloat()
                    val s = p.look.sat.coerceIn(0f, 0.94f)
                    Offset(c.x + cos(a) * s * r0, c.y + sin(a) * s * r0)
                }
                val rad = (if (p.active) 13.dp else 7.dp).toPx()
                drawCircle(Color.Black.copy(alpha = 0.25f), rad + 3.dp.toPx(), pos)
                drawCircle(Color.White, rad + 2.dp.toPx(), pos)
                drawCircle(p.look.color().copy(alpha = if (p.lit) 1f else 0.45f), rad, pos)
            }
        }
    }
}
