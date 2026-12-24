package com.svaug.huemusique

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/**
 * Les réglages : tout ce qu'on règle une fois et qu'on oublie, rangé par question qu'on se pose
 * (« ça ne réagit pas assez », « ça tombe en retard », « d'où vient le son »…).
 */
@Composable
fun SettingsScreen(model: Model) {
    var askKey by remember { mutableStateOf(false) }
    // L'activité (la fenêtre de l'appli) : Google Play en a besoin pour afficher son écran de mise à jour
    val activity = LocalContext.current as? android.app.Activity

    Column(Modifier.fillMaxSize().background(SV.Bg).safeDrawingPadding()) {
        Row(Modifier.fillMaxWidth().padding(start = 8.dp, top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { model.showSettings = false }) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "Retour", tint = SV.Ink)
            }
            Text("Réglages", style = MaterialTheme.typography.headlineSmall, color = SV.Ink)
        }
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // ---------------------------------------------------------- la danse
            Card("La danse") {
                Label("Sensibilité aux battements", "${model.sens} %")
                ThinSlider(model.sens / 100f, { v, done -> model.setSensitivity((v * 100).roundToInt(), save = done) })
                Hint("Plus haut : les lampes réagissent à presque tout. Plus bas : seulement aux gros coups de basse.")

                Divider()
                Label("Vitesse", when (model.tempoMul) { -1 -> "un battement sur deux"; 1 -> "deux fois plus vite"; else -> "normale" })
                Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CardChip("½", model.tempoMul == -1) { model.chooseTempoMul(-1) }
                    CardChip("Normale", model.tempoMul == 0) { model.chooseTempoMul(0) }
                    CardChip("×2", model.tempoMul == 1) { model.chooseTempoMul(1) }
                }
            }

            // ---------------------------------------------------------- le son
            Card("Le son") {
                Label("D'où vient la musique ?", null)
                Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CardChip("Micro", !model.phoneSound) { model.choosePhoneSound(false) }
                    // Écouter le son du téléphone n'existe que depuis Android 10
                    if (Build.VERSION.SDK_INT >= 29) CardChip("Ce téléphone", model.phoneSound) { model.choosePhoneSound(true) }
                }
                Hint(
                    if (model.phoneSound)
                        "L'appli écoute directement ce que joue le téléphone (Deezer, Spotify…), même au casque ou sur une enceinte Bluetooth. Android demande l'autorisation à chaque lancement. Si rien ne bouge alors que la musique joue, c'est que l'appli de musique l'interdit : repasse sur Micro."
                    else "Pose le téléphone près de l'enceinte : il écoute avec son micro, quelle que soit la source."
                )

                Divider()
                Label("Retard des lumières", if (model.delay == 0) "aucun" else "${model.delay * 10} ms")
                // 0 à 50 centièmes de seconde (0 à 500 ms)
                ThinSlider(model.delay / 50f, { v, done -> model.setLightDelay((v * 50).roundToInt(), save = done) })
                Hint("À monter si le son sort sur une enceinte Bluetooth (elle joue avec ~0,2 s de retard) et que les lampes sont en avance.")
            }

            // ---------------------------------------------------------- les lampes
            Card("Les lampes") {
                Link("Lampes qui dansent", model.targetLabel(), Ic.Bulb) { model.showLamps = true }
                Divider()
                // Fiches techniques : modèle, génération, ce que chaque appareil sait faire ou non
                Link("Matériel", "Caractéristiques des ampoules et des accessoires : modèle, génération, ce qu'ils savent faire", Ic.Remote) { model.openDevices() }
                Divider()
                Toggle(
                    "Remettre comme avant à l'arrêt",
                    "En arrêtant, chaque lampe retrouve la couleur et la luminosité qu'elle avait. « Crème » passe outre.",
                    model.restore,
                ) { model.chooseRestore(it) }
            }

            // ---------------------------------------------------------- la TV (Ambilight)
            Card("TV Philips (Ambilight)") {
                val ip = model.tvIp
                if (ip == null) {
                    Link("Connecter la TV", "Les lumières derrière la TV dansent avec les ampoules, même écran éteint", Ic.Bulb) { model.searchTv() }
                    Hint("La TV doit être allumée pour la connexion. Ensuite, la laisser en veille suffit.")
                } else {
                    Toggle("La TV danse aussi", "Connectée · $ip", model.tvDances) { model.chooseTvDances(it) }
                    Divider()
                    Link("Tester", model.tvTest ?: "Rouge, vert, bleu. À essayer TV éteinte avec la télécommande.", Ic.Play) { model.testTv() }
                    Hint("Écran éteint, tout le tour de la TV prend une seule couleur. Écran allumé, chaque côté a la sienne.")
                    Divider()
                    Link("Oublier cette TV", "Pour en connecter une autre ou refaire l'association", Ic.Power) { model.forgetTv() }
                }
            }

            // ---------------------------------------------------------- le pont, l'IA
            Card("Connexions") {
                Link("Pont Hue", model.bridge?.let { "Connecté · ${it.ip}" } ?: "Non connecté", Ic.Power) {
                    model.showSettings = false
                    model.openPairing()
                }
                Divider()
                Link(
                    "Ambiances par IA",
                    if (model.hasKey) "Clé API Claude enregistrée" else "Ajouter une clé API Claude pour décrire une ambiance en une phrase",
                    Ic.Sparkle,
                ) { askKey = true }
            }

            // ---------------------------------------------------------- l'application
            Card("L'application") {
                Link("Chercher une mise à jour", model.updateState ?: if (Updates.essai) "Version ${BuildConfig.VERSION_NAME} installée. Variante d'essai : la mise à jour se télécharge depuis GitHub."
                    else "Version ${BuildConfig.VERSION_NAME} installée. Google Play propose l'installation s'il y en a une plus récente.", Ic.Phone) {
                    if (activity != null) Updates.check(activity, model)
                }
                Divider()
                Link("Fiche Google Play", "Ouvrir la page de l'appli dans Google Play", Ic.Play) { if (activity != null) Updates.openStore(activity) }
            }

            Text(
                "Hue Musique v${BuildConfig.VERSION_NAME}",
                style = MaterialTheme.typography.labelSmall, color = SV.Muted,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            )
        }
    }

    if (askKey) KeyDialog(model) { askKey = false }
    TvPairDialog(model)
}

/** Saisie de la clé API Claude (elle reste sur le téléphone). */
@Composable
fun KeyDialog(model: Model, onDone: () -> Unit) {
    val ctx = LocalContext.current
    var key by remember { mutableStateOf(Ai.key(ctx)) }
    AlertDialog(
        onDismissRequest = onDone,
        containerColor = SV.Surface,
        title = { Text("Clé API Claude") },
        text = {
            Column {
                Text(
                    "Décrire une ambiance en une phrase utilise ta clé API Claude (console.anthropic.com → API keys). Elle reste sur ce téléphone ; chaque demande coûte une fraction de centime.",
                    style = MaterialTheme.typography.bodyMedium, color = SV.Muted,
                )
                OutlinedTextField(
                    key, { key = it }, singleLine = true, placeholder = { Text("sk-ant-…") },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.padding(top = 12.dp),
                )
            }
        },
        confirmButton = { TextButton({ model.saveKey(key); onDone() }) { Text("Enregistrer") } },
        dismissButton = { TextButton(onDone) { Text("Annuler") } },
    )
}

// ------------------------------------------------------------------------ petites briques des réglages

@Composable
private fun Card(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(SV.Surface).padding(18.dp)) {
        Text(title, style = MaterialTheme.typography.labelMedium, color = SV.Teal, modifier = Modifier.padding(bottom = 10.dp))
        content()
    }
}

@Composable
private fun Label(text: String, value: String?) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = MaterialTheme.typography.bodyLarge, color = SV.Ink, modifier = Modifier.weight(1f))
        if (value != null) Text(value, style = MaterialTheme.typography.labelMedium, color = SV.Muted)
    }
}

@Composable
private fun Hint(text: String) {
    Text(text, style = MaterialTheme.typography.labelSmall, color = SV.Muted, modifier = Modifier.padding(top = 6.dp))
}

@Composable
private fun Divider() {
    Spacer(Modifier.padding(vertical = 14.dp).fillMaxWidth().height(1.dp).background(SV.Line))
}

/** Une ligne qui ouvre autre chose. */
@Composable
private fun Link(title: String, sub: String, icon: ImageVector, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(22.dp), tint = SV.Teal)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = SV.Ink)
            Text(sub, style = MaterialTheme.typography.labelSmall, color = SV.Muted)
        }
    }
}

/** Une ligne avec un interrupteur. */
@Composable
fun Toggle(title: String, sub: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = SV.Ink)
            if (sub != null) Text(sub, style = MaterialTheme.typography.labelSmall, color = SV.Muted, modifier = Modifier.padding(top = 2.dp))
        }
        Switch(checked, onChange, colors = switchColors)
    }
}
