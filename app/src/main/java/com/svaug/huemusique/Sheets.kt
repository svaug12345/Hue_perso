package com.svaug.huemusique

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** Case à cocher ronde aux couleurs de l'appli. */
@Composable
private fun Tick(checked: Boolean, partial: Boolean = false) {
    Box(
        Modifier.size(26.dp).clip(CircleShape).background(if (checked) SV.Teal else if (partial) SV.TealSoft else SV.Line),
        contentAlignment = Alignment.Center,
    ) {
        if (checked) Icon(Icons.Filled.Check, null, Modifier.size(18.dp), tint = SV.OnTeal)
        else if (partial) Box(Modifier.size(width = 10.dp, height = 2.5.dp).background(SV.Teal))
    }
}

/**
 * « Qui danse ? » : la feuille qui monte du bas pour choisir les pièces et les lampes.
 * Chaque choix est pris en compte tout de suite (pas de bouton OK) ; une lampe cochée
 * s'allume brièvement pour qu'on la repère. Tout en bas : le mode fluide.
 */
@Composable
fun LampsSheet(model: Model) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    LaunchedEffect(Unit) { model.loadLights() }

    ModalBottomSheet(
        onDismissRequest = { model.showLamps = false },
        sheetState = state, containerColor = SV.Surface, contentColor = SV.Ink,
    ) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 28.dp)) {
            Text("Qui danse ?", style = MaterialTheme.typography.titleLarge)
            Text(
                "Coche une pièce entière ou des lampes au choix. Chaque lampe cochée clignote pour que tu la repères.",
                style = MaterialTheme.typography.labelSmall, color = SV.Muted, modifier = Modifier.padding(top = 4.dp, bottom = 8.dp),
            )

            val groups = model.groups()
            when {
                model.lamps == null && model.loadError == null ->
                    Box(Modifier.fillMaxWidth().padding(32.dp), Alignment.Center) { CircularProgressIndicator(color = SV.Teal) }
                model.lamps == null -> {
                    Text(model.loadError ?: "", style = MaterialTheme.typography.bodyMedium, color = SV.Muted, modifier = Modifier.padding(vertical = 16.dp))
                    Chip("Réessayer", true) { model.loadLights() }
                }
                groups.isEmpty() ->
                    Text("Aucune lampe trouvée sur ce pont.", style = MaterialTheme.typography.bodyMedium, color = SV.Muted, modifier = Modifier.padding(vertical = 16.dp))
                else -> { for ((room, members) in groups) {
                    // Les mêmes séparateurs que dans la liste Maison
                    model.roomSeps[room.id]?.let { RoomSeparator(it) }
                    val n = members.count { it.id in model.lampIds }
                    val all = n == members.size
                    // La ligne de la pièce : la cocher coche (ou décoche) toutes ses lampes
                    Row(
                        Modifier.fillMaxWidth().padding(top = 10.dp).clip(RoundedCornerShape(14.dp))
                            .clickable { model.selectLamps(members, !all) }.padding(vertical = 10.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Tick(all, partial = n > 0)
                        Spacer(Modifier.width(14.dp))
                        Text(room.name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        Text(if (n == 0) "" else "$n / ${members.size}", style = MaterialTheme.typography.labelSmall, color = SV.Muted)
                    }
                    // Ses lampes, en puces qu'on touche une à une
                    FlowRow(
                        Modifier.padding(start = 40.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        for (l in members) {
                            val sel = l.id in model.lampIds
                            Text(
                                l.name + (if (!l.color) " · blanc" else "") + (if (!l.reachable) " · injoignable" else ""),
                                style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                color = if (sel) SV.OnTeal else if (l.reachable) SV.Ink else SV.Muted,
                                modifier = Modifier.clip(CircleShape).background(if (sel) SV.Teal else SV.Raised)
                                    .clickable { model.selectLamps(listOf(l), !sel) }.padding(horizontal = 14.dp, vertical = 9.dp),
                            )
                        }
                    }
                } }
            }

            // ------------------------------------------------------ mode fluide
            Spacer(Modifier.padding(top = 22.dp, bottom = 16.dp).fillMaxWidth().height(1.dp).background(SV.Line))
            Toggle(
                "Mode fluide",
                "50 images par seconde au lieu de 10 ordres : vrai stroboscope, fondus parfaits. Il utilise une « zone de divertissement » de l'appli Philips Hue, qui remplace alors le choix ci-dessus.",
                model.stream,
            ) { model.chooseStream(it) }

            if (model.stream) {
                LaunchedEffect(Unit) { if (model.areas == null) model.loadAreas() }
                val areas = model.areas
                when {
                    !model.hasClientKey -> {
                        // Les associations faites avant la v2.0 n'ont pas la clé de streaming
                        Text(
                            "Il faut réassocier le pont une fois (appui sur son bouton) pour obtenir la clé du mode fluide.",
                            style = MaterialTheme.typography.labelSmall, color = SV.Warm, modifier = Modifier.padding(vertical = 10.dp),
                        )
                        Chip("Réassocier le pont", true) {
                            model.showLamps = false
                            model.bridge?.let { model.pairWith(it.ip) }
                        }
                    }
                    areas == null -> Box(Modifier.fillMaxWidth().padding(16.dp), Alignment.Center) { CircularProgressIndicator(color = SV.Teal) }
                    areas.isEmpty() -> Text(
                        "Aucune zone de divertissement. Crées-en une dans l'appli Philips Hue : Paramètres → Zones de divertissement → +, avec les lampes qui doivent danser.",
                        style = MaterialTheme.typography.labelSmall, color = SV.Warm, modifier = Modifier.padding(top = 10.dp),
                    )
                    else -> FlowRow(
                        Modifier.padding(top = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        for (a in areas) Chip("${a.name} · ${a.channels.size} lampes", model.areaId == a.id) { model.chooseArea(a) }
                    }
                }
                if (model.playing) {
                    Text(
                        "Pris en compte au prochain lancement.",
                        style = MaterialTheme.typography.labelSmall, color = SV.Muted, modifier = Modifier.padding(top = 10.dp),
                    )
                }
            }
        }
    }
}

/**
 * ✨ Décrire une ambiance : une phrase (au clavier ou à la voix), et Claude choisit
 * les couleurs, l'effet, la luminosité. Volontairement discret : une petite feuille, rien de plus.
 */
@Composable
fun AiSheet(model: Model, act: MainActivity) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var text by remember { mutableStateOf("") }
    var askKey by remember { mutableStateOf(!model.hasKey) }
    val ideas = listOf("Soirée tropicale", "Plus calme", "Ambiance Halloween", "Feu d'artifice", "Aurore boréale")

    fun send(t: String) {
        if (t.isBlank()) return
        if (!model.hasKey) { askKey = true; return }
        model.runAi(t)
    }

    ModalBottomSheet(
        onDismissRequest = { model.showAi = false; model.clearAiMessage() },
        sheetState = state, containerColor = SV.Surface, contentColor = SV.Ink,
    ) {
        Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 28.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Ic.Sparkle, null, Modifier.size(22.dp), tint = SV.Teal)
                Spacer(Modifier.width(10.dp))
                Text("Décris l'ambiance", style = MaterialTheme.typography.titleLarge)
            }
            Row(Modifier.padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    text, { text = it }, singleLine = true, modifier = Modifier.weight(1f),
                    placeholder = { Text("Soirée tropicale, plus calme…") },
                    shape = RoundedCornerShape(18.dp),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { send(text) }),
                )
                Spacer(Modifier.width(8.dp))
                // Micro : dictée vocale d'Android
                Box(
                    Modifier.size(52.dp).clip(CircleShape).background(SV.Raised).clickable { if (model.hasKey) act.dictate() else askKey = true },
                    contentAlignment = Alignment.Center,
                ) { Icon(Ic.Mic, "Dicter", tint = SV.Teal) }
            }
            // Quelques idées, à toucher
            FlowRow(
                Modifier.padding(top = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (i in ideas) {
                    Text(
                        i, style = MaterialTheme.typography.labelMedium, color = SV.Ink,
                        modifier = Modifier.clip(CircleShape).background(SV.Raised).clickable { text = i; send(i) }
                            .padding(horizontal = 14.dp, vertical = 9.dp),
                    )
                }
            }
            // La réponse (ou l'attente)
            Row(Modifier.padding(top = 16.dp).height(44.dp), verticalAlignment = Alignment.CenterVertically) {
                if (model.aiBusy) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), color = SV.Teal, strokeWidth = 2.dp)
                    Spacer(Modifier.width(12.dp))
                    Text("Je compose…", style = MaterialTheme.typography.bodyMedium, color = SV.Muted)
                } else {
                    Text(model.aiMessage ?: "", style = MaterialTheme.typography.bodyMedium, color = SV.Ink, modifier = Modifier.weight(1f))
                    Spacer(Modifier.width(8.dp))
                    Chip("Appliquer", true) { send(text) }
                }
            }
        }
    }
    if (askKey) KeyDialog(model) { askKey = false; if (!model.hasKey) model.showAi = false }
}
