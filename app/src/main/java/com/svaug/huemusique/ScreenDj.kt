package com.svaug.huemusique

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.platform.LocalContext
import kotlin.math.sqrt
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * L'onglet DJ : on « joue » de la lumière avec les doigts, par-dessus la musique.
 *  - le grand pad : les lampes suivent le doigt (gauche-droite = couleur, haut-bas = luminosité)
 *  - les pastilles : figent une couleur (la musique garde le rythme) ; « Auto » la libère
 *  - deux doigts sur le pad : deux couleurs en même temps (une lampe sur deux)
 *  - huit touches d'effets : Flash, Strobo, Noir, Vague, Arc-en-ciel, Éclairs, Cœur, Sirène — à maintenir,
 *    ou qui restent enfoncées d'un simple toucher
 *  - secouer le téléphone : un flash
 *  - les effets, pour en changer d'un geste
 */
@Composable
fun DjScreen(model: Model, act: MainActivity) {
    // L'écran reste allumé tant qu'on est sur cet onglet, et on relâche tout en le quittant
    val view = LocalView.current
    DisposableEffect(Unit) {
        view.keepScreenOn = true
        model.djVisible = true   // le clavier d'ordinateur pilote les lampes tant qu'on est ici
        onDispose { view.keepScreenOn = false; model.djVisible = false; DjKeys.clear() }
    }

    if (!model.playing) {
        // Rien ne tourne : on explique, et on propose de lancer d'ici
        Column(
            Modifier.fillMaxSize().padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
        ) {
            Icon(Ic.Eq, null, Modifier.size(56.dp), tint = SV.Teal)
            Text(
                "Joue de la lumière avec tes doigts", style = MaterialTheme.typography.titleLarge,
                color = SV.Ink, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 20.dp),
            )
            Text(
                "Couleur au doigt, flash, stroboscope, noir, vague… par-dessus la musique. Lance d'abord la musique-lumière.",
                style = MaterialTheme.typography.bodyMedium, color = SV.Muted, textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 8.dp, bottom = 28.dp),
            )
            Button(
                onClick = { act.tryStart() }, modifier = Modifier.height(56.dp), shape = RoundedCornerShape(28.dp),
                colors = ButtonDefaults.buttonColors(containerColor = SV.Teal, contentColor = SV.OnTeal),
                contentPadding = PaddingValues(horizontal = 28.dp),
            ) {
                Icon(Ic.Play, null)
                Spacer(Modifier.width(8.dp))
                Text("Lancer", fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        return
    }

    // Touches « à maintenir » (false) ou « restent enfoncées » d'un simple toucher (true)
    var latch by remember { mutableStateOf(false) }
    // Secouer le téléphone déclenche un flash (réglage retenu)
    var shake by remember { mutableStateOf(model.prefs.getBoolean("djShake", true)) }
    ShakeToFlash(enabled = shake)
    // Aide-mémoire des touches du clavier d'ordinateur
    var showKeys by remember { mutableStateOf(false) }
    if (showKeys) KeyboardHelp { showKeys = false }

    Column(Modifier.fillMaxSize()) {
        // En-tête : tempo à gauche, arrêt à droite
        Row(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    if (model.bpm > 0) "${model.bpm} BPM" else "… BPM",
                    style = MaterialTheme.typography.headlineSmall, color = SV.Ink,
                )
                Text(
                    if (model.fluid) "Mode fluide" else "Mode classique",
                    style = MaterialTheme.typography.labelSmall, color = SV.Muted,
                )
            }
            Chip("Arrêter", false) { model.stop(act) }
        }

        ColorPad(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 20.dp))

        // Pastilles : figer une des couleurs de l'assortiment en cours.
        // Elles se partagent la largeur (7 au plus) : rien à faire glisser.
        var locked by remember { mutableFloatStateOf(-1f) }
        val p = model.palette()
        val distinct = p.hues.indices.distinctBy { p.hues[it] }   // pas deux fois la même teinte
        // Plus de 7 teintes (palette Fête) : on en garde 7 bien réparties
        val dots = if (distinct.size <= 7) distinct else (0 until 7).map { distinct[it * distinct.size / 7] }
        Row(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            Chip("Auto", locked < 0f) { locked = -1f; Dj.lockHue = -1f }
            for (i in dots) {
                val h = p.hues[i].toFloat()
                // Chaque pastille a sa case de même largeur, mais ne dépasse pas 46 dp (palettes de 2 couleurs)
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    Box(
                        Modifier.widthIn(max = 46.dp).fillMaxWidth().aspectRatio(1f)
                            .then(if (locked == h) Modifier.border(2.5.dp, Color.White, CircleShape) else Modifier)
                            .padding(4.dp).clip(CircleShape).background(hueColor(p.hues[i], p.sats[i]))
                            .clickable { locked = h; Dj.lockHue = h },
                    )
                }
            }
        }

        // Huit touches d'effets, sur deux rangées (on peut en tenir plusieurs à la fois)
        Row(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            HoldKey("Flash", latch, Modifier.weight(1f)) { Dj.flash = it }
            HoldKey("Strobo", latch, Modifier.weight(1f)) { Dj.strobe = it }
            HoldKey("Noir", latch, Modifier.weight(1f)) { Dj.black = it }
            HoldKey("Vague", latch, Modifier.weight(1f)) { Dj.wave = it }
        }
        Row(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            HoldKey("Arc-en-ciel", latch, Modifier.weight(1f)) { Dj.rainbow = it }
            HoldKey("Éclairs", latch, Modifier.weight(1f)) { Dj.storm = it }
            HoldKey("Cœur", latch, Modifier.weight(1f)) { Dj.heart = it }
            HoldKey("Sirène", latch, Modifier.weight(1f)) { Dj.siren = it }
        }
        // Réglages de jeu : garder une touche enfoncée d'un simple toucher, secouer pour flasher, aide du clavier
        FlowRow(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Chip("Clavier", false) { showKeys = true }
            Chip(if (latch) "Touches : restent enfoncées" else "Touches : à maintenir", latch) {
                latch = !latch
                // En quittant le mode « restent enfoncées », on relâche tout
                if (!latch) { Dj.flash = false; Dj.strobe = false; Dj.black = false; Dj.wave = false; Dj.rainbow = false; Dj.storm = false; Dj.heart = false; Dj.siren = false }
            }
            Chip("Secouer = flash", shake) { shake = !shake; model.prefs.edit().putBoolean("djShake", shake).apply() }
        }

        // Changer d'effet d'un geste (les puces passent à la ligne, rien à faire glisser)
        FlowRow(
            Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            for (m in Mode.values()) {
                Chip(m.label, model.mode == m) { model.chooseAuto(false); model.chooseMode(m) }
            }
        }
    }
}

/**
 * Secouer le téléphone = un flash blanc d'un quart de seconde.
 * On écoute l'accéléromètre : au repos il mesure la pesanteur (≈ 9,8 m/s²) ; une secousse franche dépasse 2,3 fois ça.
 * Aucune autorisation n'est nécessaire, et le capteur n'est écouté que tant que l'onglet DJ est affiché.
 */
@Composable
private fun ShakeToFlash(enabled: Boolean) {
    val ctx = LocalContext.current
    DisposableEffect(enabled) {
        val sm = ctx.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val sensor = sm?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        val listener = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) {
                val g = sqrt(e.values[0] * e.values[0] + e.values[1] * e.values[1] + e.values[2] * e.values[2]) / SensorManager.GRAVITY_EARTH
                if (g > 2.3f) Dj.shakeUntil = System.currentTimeMillis() + 250
            }
            override fun onAccuracyChanged(s: Sensor?, accuracy: Int) {}
        }
        if (enabled && sensor != null) sm.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_GAME)
        onDispose { sm?.unregisterListener(listener) }
    }
}

/**
 * Le pad : un arc-en-ciel qui s'assombrit vers le bas. Les lampes suivent le doigt tant qu'il est posé.
 * Avec DEUX doigts, une lampe sur deux suit chaque doigt : deux couleurs en même temps.
 */
@Composable
private fun ColorPad(modifier: Modifier) {
    // Position des deux doigts (null = pas posé), pour dessiner un anneau sous chacun
    var finger by remember { mutableStateOf<Offset?>(null) }
    var finger2 by remember { mutableStateOf<Offset?>(null) }
    val rainbow = remember { (0..360 step 30).map { Color.hsv(it % 360f, 1f, 1f) } }
    Box(
        modifier
            .clip(RoundedCornerShape(28.dp))
            .drawBehind {
                drawRect(Brush.horizontalGradient(rainbow))
                drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.9f))))
                // Un anneau blanc sous chaque doigt
                for (f in listOfNotNull(finger, finger2)) {
                    drawCircle(Color.White, 26.dp.toPx(), f, style = Stroke(3.dp.toPx()))
                    drawCircle(Color.White.copy(alpha = 0.25f), 26.dp.toPx(), f)
                }
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    // Position d'un doigt → (couleur 0..360°, luminosité : haut = fort, position bornée au pad)
                    fun read(pos: Offset): Triple<Float, Float, Offset> {
                        val x = pos.x.coerceIn(0f, size.width.toFloat())
                        val y = pos.y.coerceIn(0f, size.height.toFloat())
                        return Triple((x / size.width * 360f).coerceIn(0f, 359.9f), (1f - y / size.height).coerceIn(0.03f, 1f), Offset(x, y))
                    }
                    var first = down.id        // le doigt qui commande les lampes paires
                    var second: PointerId? = null   // l'éventuel deuxième doigt (lampes impaires)
                    read(down.position).let { (h, l, o) -> Dj.hue = h; Dj.level = l; finger = o }
                    Dj.touching = true
                    while (true) {
                        val e = awaitPointerEvent()
                        val pressed = e.changes.filter { it.pressed }
                        if (pressed.isEmpty()) break
                        // Le premier doigt s'est levé : celui qui reste prend sa place
                        if (pressed.none { it.id == first }) { first = pressed[0].id; second = null }
                        // Un autre doigt posé devient le deuxième ; s'il se lève, on revient à une seule couleur
                        if (second == null || pressed.none { it.id == second }) second = pressed.firstOrNull { it.id != first }?.id
                        for (c in pressed) {
                            val (h, l, o) = read(c.position)
                            if (c.id == first) { Dj.hue = h; Dj.level = l; finger = o }
                            else if (c.id == second) { Dj.hue2 = h; Dj.level2 = l; finger2 = o }
                            c.consume()
                        }
                        Dj.touching2 = second != null
                        if (second == null) finger2 = null
                    }
                    Dj.touching = false; Dj.touching2 = false
                    finger = null; finger2 = null
                }
            },
    ) {
        if (finger == null) {
            Text(
                "Pose un doigt : les lampes te suivent.\nDeux doigts : deux couleurs.",
                style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = 0.85f),
                textAlign = TextAlign.Center, modifier = Modifier.align(Alignment.Center),
            )
        }
    }
}

/**
 * Une touche d'effet.
 *  - latch = false : active tant que le doigt reste posé dessus
 *  - latch = true  : un toucher l'enfonce, un autre la relâche (pour garder les mains libres)
 */
@Composable
private fun HoldKey(label: String, latch: Boolean, modifier: Modifier, set: (Boolean) -> Unit) {
    var held by remember { mutableStateOf(false) }
    // En repassant en mode « à maintenir », plus aucune touche n'est enfoncée
    LaunchedEffect(latch) { if (!latch) held = false }
    val locked by rememberUpdatedState(latch)
    Box(
        modifier.height(56.dp).clip(RoundedCornerShape(18.dp))
            .background(if (held) SV.Teal else SV.Surface)
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown()
                    if (locked) {
                        held = !held; set(held)
                        waitForUpOrCancellation()
                    } else {
                        held = true; set(true)
                        waitForUpOrCancellation()   // relâché, ou geste annulé : dans les deux cas on coupe
                        held = false; set(false)
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = if (held) SV.OnTeal else SV.Ink, maxLines = 1)
    }
}

/**
 * Aide-mémoire : ce que fait chaque touche d'un clavier d'ordinateur relié au téléphone (voir DjKeyboard.kt).
 * Rien à régler dans l'appli : il suffit que le clavier soit appairé en Bluetooth et que l'onglet DJ soit ouvert.
 */
@Composable
private fun KeyboardHelp(onClose: () -> Unit) {
    val lines = listOf(
        "Pavé numérique" to "7 Flash · 8 Strobo · 9 Noir\n4 Vague · 5 Arc-en-ciel · 6 Éclairs\n1 Cœur · 2 Sirène · 0 Flash\nEntrée : battre le tempo\n+ / − : luminosité · point : tout relâcher",
        "A Z E R T Y U I O P" to "Dix couleurs, du rouge au rose. Deux touches à la fois = deux couleurs.",
        "Q S D F G H J K L M" to "Jouer les lampes une par une (les autres passent au noir). Plusieurs touches = plusieurs lampes.",
        "Chiffres 1 à 9" to "Ambiances : " + Ambiances.builtIn.take(9).joinToString(", ") { it.name },
        "Autres" to "Espace : Flash · ↑ ↓ : luminosité\n← → : changer d'effet · Échap : tout relâcher",
    )
    AlertDialog(
        onDismissRequest = onClose,
        containerColor = SV.Raised,
        title = { Text("Jouer au clavier", color = SV.Ink) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    "Appaire un clavier Bluetooth au téléphone, lance la musique et reste sur cet onglet : les touches pilotent les lampes, tant qu'elles sont enfoncées.",
                    style = MaterialTheme.typography.bodyMedium, color = SV.Muted,
                )
                for ((title, what) in lines) Column {
                    Text(title, style = MaterialTheme.typography.labelMedium, color = SV.Teal)
                    Text(what, style = MaterialTheme.typography.bodyMedium, color = SV.Ink)
                }
            }
        },
        confirmButton = { TextButton(onClose) { Text("Fermer", color = SV.Teal) } },
    )
}
