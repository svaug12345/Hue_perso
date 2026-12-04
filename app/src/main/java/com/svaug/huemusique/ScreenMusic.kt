package com.svaug.huemusique

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * L'onglet Musique : tout ce qu'il faut pour une soirée, sur un seul écran et sans réglage technique.
 *   en haut   : qui danse (pièces / lampes) et la roue des réglages
 *   au centre : la scène — elle montre ce que font les lampes, et on la tape en rythme pour caler le tempo
 *   dessous   : les ambiances (un geste), puis l'effet et les couleurs pour ajuster
 *   en bas    : Lancer / Arrêter, et « Crème »
 */
@Composable
fun MusicScreen(model: Model, act: MainActivity) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // Petit écran : la scène prend une hauteur fixe et la page défile, au lieu de tout écraser
        val compact = maxHeight < 640.dp
        Column(if (compact) Modifier.fillMaxSize().verticalScroll(rememberScrollState()) else Modifier.fillMaxSize()) {
            Header(model)
            Stage(
                model,
                (if (compact) Modifier.height(220.dp) else Modifier.weight(1f))
                    .fillMaxWidth().padding(horizontal = 20.dp),
            )
            AmbianceRow(model)
            EffectRow(model)
            PaletteRow(model)
            PlayBar(model, act)
        }
    }
}

/** Titre de l'appli, bandeau « qui danse ? » et accès aux réglages. */
@Composable
private fun Header(model: Model) {
    Row(
        Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 8.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("Hue Musique", style = MaterialTheme.typography.headlineSmall, color = SV.Ink)
            // Toucher ce bandeau ouvre le choix des pièces et des lampes
            Row(
                Modifier.padding(top = 2.dp).clip(RoundedCornerShape(8.dp))
                    .clickable { model.showLamps = true }.padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Ic.Bulb, null, Modifier.size(16.dp), tint = SV.Teal)
                Spacer(Modifier.width(6.dp))
                Text(
                    model.targetLabel(), style = MaterialTheme.typography.labelMedium, color = SV.Teal,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                )
                Icon(Icons.Filled.KeyboardArrowDown, null, Modifier.size(18.dp), tint = SV.Teal)
            }
        }
        IconButton(onClick = { model.showSettings = true }) {
            Icon(Icons.Filled.Settings, "Réglages", tint = SV.Muted)
        }
    }
}

// ------------------------------------------------------------------------ la scène

/**
 * La scène : un halo de lumière par lampe, aux couleurs que les lampes affichent vraiment.
 * À l'arrêt, elle "respire" doucement avec les couleurs choisies (un aperçu de l'ambiance).
 * Pendant le spectacle, taper dessus en rythme cale le tempo.
 */
@Composable
private fun Stage(model: Model, modifier: Modifier) {
    val haptic = LocalHapticFeedback.current
    val playing = model.playing
    Box(
        modifier
            .clip(RoundedCornerShape(28.dp))
            .background(Brush.verticalGradient(listOf(Color(0xFF14262A), Color(0xFF0A1315))))
            .pointerInput(playing) {
                // On réagit dès que le doigt se pose (pas quand il se relève) : c'est plus juste pour taper en rythme
                awaitEachGesture {
                    awaitFirstDown()
                    if (playing) {
                        model.tap()
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    }
                }
            },
    ) {
        StageGlow(model, Modifier.fillMaxSize())

        // Au centre : le tempo pendant le spectacle, sinon le nom de ce qui va jouer
        Column(Modifier.align(Alignment.Center).padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            if (playing) {
                Text(
                    if (model.bpm > 0) "${model.bpm}" else "…",
                    fontSize = 72.sp, fontWeight = FontWeight.Bold, color = Color.White, lineHeight = 76.sp,
                )
                Text(
                    if (model.tapped) "BPM · tapé à la main" else if (model.bpm > 0) "BPM · détecté" else "J'écoute la musique",
                    style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = 0.75f),
                )
            } else {
                // Le nom de l'ambiance si les réglages en cours en sont une, sinon celui des couleurs
                val title = model.allAmbiances().firstOrNull { model.isActive(it) }?.name ?: model.palette().name.substringBefore(" (")
                Text(
                    title, style = MaterialTheme.typography.headlineSmall, color = Color.White,
                    textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                Text(
                    if (model.autoChain) "Effets enchaînés" else model.mode.label,
                    style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = 0.75f),
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }

        // Petit badge quand le mode fluide tourne vraiment
        if (playing && model.fluid) {
            Text(
                "Fluide", style = MaterialTheme.typography.labelSmall, color = SV.OnTeal,
                modifier = Modifier.align(Alignment.TopStart).padding(14.dp)
                    .clip(CircleShape).background(SV.Teal).padding(horizontal = 10.dp, vertical = 4.dp),
            )
        }

        // En bas de la scène : le mode d'emploi du tempo, ou les boutons pour l'ajuster
        if (playing) {
            Row(
                Modifier.align(Alignment.BottomCenter).padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
            ) {
                if (model.tapped) {
                    StagePill("−1") { model.nudge(-1) }
                    StagePill("Retour à l'auto") { model.clearTempo() }
                    StagePill("+1") { model.nudge(+1) }
                } else {
                    Text(
                        if (model.pendingTaps > 0) "Encore… (${model.pendingTaps}/3)"
                        else "Tape ici en rythme si les lampes ne tombent pas pile",
                        style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.6f),
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

/** Petit bouton translucide posé sur la scène. */
@Composable
private fun StagePill(text: String, onClick: () -> Unit) {
    Text(
        text, style = MaterialTheme.typography.labelMedium, color = Color.White,
        modifier = Modifier.clip(CircleShape).background(Color.Black.copy(alpha = 0.35f))
            .clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp),
    )
}

/** Le dessin de la scène (halos + trois barres basses / médiums / aigus). */
@Composable
private fun StageGlow(model: Model, modifier: Modifier) {
    val live = model.live
    val playing = model.playing
    val idleColors = model.palette().colors()
    // Une "horloge" qui tourne en boucle : elle fait dériver lentement les halos
    val clock = rememberInfiniteTransition(label = "scène")
    val phase = clock.animateFloat(
        0f, 1f, infiniteRepeatable(tween(12000, easing = LinearEasing), RepeatMode.Restart), label = "dérive",
    )
    Canvas(modifier) {
        // Lire ces deux valeurs ICI (pendant le dessin) suffit à redessiner quand elles changent,
        // sans reconstruire le reste de l'écran 43 fois par seconde.
        live.tick
        val ph = phase.value
        val two = 2f * PI.toFloat()
        val w = size.width
        val h = size.height
        // Tant que la scène n'a pas de taille (tout premier instant), il n'y a rien à dessiner
        if (w <= 0f || h <= 0f) return@Canvas

        val colors: List<Color> =
            if (playing && live.colors.isNotEmpty()) live.colors.map { Color(it) } else idleColors
        val n = colors.size.coerceIn(1, 10)
        // À l'arrêt : une respiration lente. En spectacle : le volume et les battements.
        val level = if (playing) live.level else 0.30f + 0.08f * sin(ph * two * 2f)
        val flash = if (playing) live.flash else 0f
        val base = min(w, h)

        for (i in 0 until n) {
            val c = colors[i]
            // Les halos sont répartis sur la largeur et dérivent chacun à leur rythme
            val cx = w * (i + 0.5f) / n + sin((ph + i * 0.37f) * two) * w * 0.05f
            val cy = h * 0.46f + cos((ph * 2f + i * 0.61f) * two) * h * 0.14f
            val r = base * (0.34f + 0.26f * level + 0.14f * flash)
            val a = if (playing) 0.55f + 0.35f * flash else 0.42f
            drawCircle(
                Brush.radialGradient(listOf(c.copy(alpha = a), c.copy(alpha = 0f)), Offset(cx, cy), r),
                r, Offset(cx, cy), blendMode = BlendMode.Plus,   // "Plus" = les lumières s'additionnent, comme en vrai
            )
        }

        // Trois petites barres : basses, médiums, aigus
        if (playing) {
            val bw = 5.dp.toPx()
            val gap = 5.dp.toPx()
            val maxH = 26.dp.toPx()
            val x0 = w - 18.dp.toPx() - 3 * bw - 2 * gap
            val yb = 22.dp.toPx() + maxH
            val vals = floatArrayOf(live.bass, live.mid, live.treble)
            for (i in 0..2) {
                val bh = bw + (maxH - bw) * vals[i].coerceIn(0f, 1f)
                drawRoundRect(
                    Color.White.copy(alpha = 0.7f), Offset(x0 + i * (bw + gap), yb - bh), Size(bw, bh),
                    CornerRadius(bw / 2, bw / 2),
                )
            }
        }
    }
}

// ------------------------------------------------------------------------ ambiances, effet, couleurs

/** Titre d'une rangée, avec une action discrète à droite si besoin. */
@Composable
fun RowTitle(title: String, action: (@Composable () -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 14.dp).height(32.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = SV.Ink, modifier = Modifier.weight(1f))
        action?.invoke()
    }
}

/** Les ambiances : une carte = un effet + des couleurs + une luminosité, appliqués d'un geste. */
@Composable
private fun AmbianceRow(model: Model) {
    var naming by remember { mutableStateOf(false) }
    var toDelete by remember { mutableStateOf<Ambiance?>(null) }

    RowTitle("Ambiances") {
        // L'IA reste discrète : un simple lien, qui ouvre une petite feuille
        Row(
            Modifier.clip(CircleShape).clickable { model.showAi = true }.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Ic.Sparkle, null, Modifier.size(16.dp), tint = SV.Teal)
            Spacer(Modifier.width(6.dp))
            Text("Décrire", style = MaterialTheme.typography.labelMedium, color = SV.Teal)
        }
    }
    LazyRow(
        contentPadding = PaddingValues(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.padding(top = 4.dp),
    ) {
        items(model.allAmbiances()) { a ->
            val active = model.isActive(a)
            Box(
                Modifier.size(width = 122.dp, height = 76.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(Brush.linearGradient(a.palette.colors(0.85f).let { if (it.size < 2) it + it else it }))
                    // Voile sombre en bas pour que le texte reste lisible sur n'importe quelle couleur
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.6f))))
                    .then(if (active) Modifier.border(2.5.dp, Color.White, RoundedCornerShape(20.dp)) else Modifier)
                    .combinedClickable(
                        onClick = { model.applyAmbiance(a) },
                        // Appui long sur une ambiance à soi : la supprimer
                        onLongClick = if (a.custom) ({ toDelete = a }) else null,
                    ),
            ) {
                Column(Modifier.align(Alignment.BottomStart).padding(horizontal = 12.dp, vertical = 9.dp)) {
                    Text(a.name, style = MaterialTheme.typography.labelLarge, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(a.mode.label, style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.8f))
                }
            }
        }
        // Dernière carte : garder les réglages du moment comme une ambiance à soi
        item {
            Column(
                Modifier.size(width = 122.dp, height = 76.dp).clip(RoundedCornerShape(20.dp))
                    .border(1.5.dp, SV.Line, RoundedCornerShape(20.dp)).clickable { naming = true },
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
            ) {
                Icon(Icons.Filled.Add, null, tint = SV.Muted)
                Text("Garder celle-ci", style = MaterialTheme.typography.labelSmall, color = SV.Muted)
            }
        }
    }

    if (naming) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { naming = false },
            containerColor = SV.Surface,
            title = { Text("Garder cette ambiance") },
            text = {
                Column {
                    Text(
                        "${if (model.autoChain) "Effets enchaînés" else model.mode.label} · ${model.palette().name} · luminosité ${model.lo}–${model.hi} %",
                        style = MaterialTheme.typography.bodyMedium, color = SV.Muted,
                    )
                    OutlinedTextField(
                        name, { name = it.take(18) }, singleLine = true,
                        placeholder = { Text("Son nom") }, modifier = Modifier.padding(top = 12.dp),
                    )
                }
            },
            confirmButton = { TextButton({ model.saveAmbiance(name); naming = false }) { Text("Enregistrer") } },
            dismissButton = { TextButton({ naming = false }) { Text("Annuler") } },
        )
    }
    toDelete?.let { a ->
        AlertDialog(
            onDismissRequest = { toDelete = null },
            containerColor = SV.Surface,
            title = { Text("Supprimer « ${a.name} » ?") },
            confirmButton = { TextButton({ model.deleteAmbiance(a); toDelete = null }) { Text("Supprimer") } },
            dismissButton = { TextButton({ toDelete = null }) { Text("Annuler") } },
        )
    }
}

/** Une puce à choix : pleine (teal) quand elle est choisie. */
@Composable
fun Chip(text: String, selected: Boolean, onClick: () -> Unit) {
    Text(
        text, style = MaterialTheme.typography.labelLarge,
        color = if (selected) SV.OnTeal else SV.Ink,
        modifier = Modifier.clip(CircleShape)
            .background(if (selected) SV.Teal else SV.Surface)
            .clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp),
    )
}

/** L'effet : cinq façons de danser, plus « Enchaîner » qui les fait tourner toutes seules. */
@Composable
private fun EffectRow(model: Model) {
    RowTitle("Effet")
    LazyRow(
        contentPadding = PaddingValues(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.padding(top = 4.dp),
    ) {
        items(Mode.values().toList()) { m ->
            Chip(m.label, model.mode == m && !model.autoChain) { model.chooseAuto(false); model.chooseMode(m) }
        }
        item { Chip("Enchaîner", model.autoChain) { model.chooseAuto(!model.autoChain) } }
    }
    // Une ligne d'explication, toujours à la même place (2 lignes réservées pour que rien ne saute)
    Text(
        if (!model.autoChain) model.mode.short
        else "L'appli change d'effet toute seule, comme un DJ." + if (model.playing) " En ce moment : ${model.mode.label}." else "",
        style = MaterialTheme.typography.labelSmall, color = SV.Muted, minLines = 2, maxLines = 2,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp),
    )
}

/** Les couleurs : un disque par assortiment. */
@Composable
private fun PaletteRow(model: Model) {
    RowTitle("Couleurs")
    // La palette "à part" (inventée par l'IA ou venue d'une ambiance) passe en tête, avec le numéro -1
    val list = buildList {
        model.extraPalette?.let { add(-1 to it) }
        Palettes.all.forEachIndexed { i, p -> add(i to p) }
    }
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        modifier = Modifier.padding(top = 4.dp),
    ) {
        items(list) { (i, p) ->
            val sel = model.paletteIdx == i
            Column(
                Modifier.width(66.dp).clip(RoundedCornerShape(14.dp)).clickable { model.pickPalette(i) }.padding(vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    Modifier.size(50.dp)
                        .then(if (sel) Modifier.border(2.5.dp, SV.Teal, CircleShape) else Modifier)
                        .padding(5.dp).clip(CircleShape)
                        // Dégradé "en camembert" : on voit toutes les couleurs de l'assortiment d'un coup d'œil
                        .background(Brush.sweepGradient(p.colors().let { it + it.first() })),
                )
                Text(
                    // Les noms longs sont raccourcis : « Club (rouge et bleu) » → « Club »
                    p.name.substringBefore(" ("), style = MaterialTheme.typography.labelSmall,
                    color = if (sel) SV.Ink else SV.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
    }
}

// ------------------------------------------------------------------------ lancer / arrêter

/** Le bas de l'écran : un gros bouton, et « Crème » (lumière chaude tamisée) toujours à portée de pouce. */
@Composable
private fun PlayBar(model: Model, act: MainActivity) {
    Row(
        Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Button(
            onClick = { act.toggle() },
            modifier = Modifier.weight(1f).height(60.dp),
            shape = RoundedCornerShape(30.dp),
            colors = if (model.playing) ButtonDefaults.buttonColors(containerColor = SV.Raised, contentColor = SV.Ink)
                     else ButtonDefaults.buttonColors(containerColor = SV.Teal, contentColor = SV.OnTeal),
        ) {
            Icon(if (model.playing) Ic.Stop else Ic.Play, null)
            Spacer(Modifier.width(8.dp))
            Text(if (model.playing) "Arrêter" else "Lancer", fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        }
        // Crème : pendant le spectacle = arrêter ET tamiser ; sinon = tamiser les lampes choisies
        Button(
            onClick = { model.cream(act) },
            modifier = Modifier.height(60.dp),
            shape = RoundedCornerShape(30.dp),
            colors = ButtonDefaults.buttonColors(containerColor = SV.Surface, contentColor = SV.Warm),
            contentPadding = PaddingValues(horizontal = 20.dp),
        ) {
            Icon(Ic.Moon, null, Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text("Crème", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}
