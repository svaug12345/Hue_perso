package com.svaug.huemusique

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp

/** Les étapes de la connexion à la TV Philips. */
enum class TvStep { SEARCHING, ADDRESS, PIN, BUSY }

/** ips = TV trouvées (étape ADDRESS) ; error = ce qui n'a pas marché à l'étape précédente. */
data class TvPairUi(val step: TvStep, val ips: List<String> = emptyList(), val error: String? = null)

/** La petite fenêtre de connexion à la TV : recherche, adresse si besoin, puis le code affiché par la TV. */
@Composable
fun TvPairDialog(model: Model) {
    val ui = model.tvPair ?: return
    // Un champ neuf à chaque étape (l'adresse ne doit pas se retrouver dans la case du code)
    var text by remember(ui.step) { mutableStateOf("") }
    val waiting = ui.step == TvStep.SEARCHING || ui.step == TvStep.BUSY
    AlertDialog(
        onDismissRequest = { if (!waiting) model.closeTvPairing() },
        containerColor = SV.Surface,
        title = { Text("Connecter la TV Philips") },
        text = {
            Column {
                Text(
                    when (ui.step) {
                        TvStep.SEARCHING -> "Recherche sur le Wi-Fi… La TV doit être allumée pour cette étape (une seule fois)."
                        TvStep.ADDRESS -> if (ui.ips.isEmpty()) "Tape l'adresse IP de la TV (sur la TV : Paramètres, Réseau et Internet)." else "Plusieurs appareils trouvés. Lequel est la TV ?"
                        TvStep.PIN -> "La TV affiche un code à 4 chiffres. Recopie-le ici."
                        TvStep.BUSY -> "Un instant…"
                    },
                    style = MaterialTheme.typography.bodyMedium, color = SV.Muted,
                )
                ui.error?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = SV.Ink, modifier = Modifier.padding(top = 10.dp)) }
                if (waiting) CircularProgressIndicator(color = SV.Teal, modifier = Modifier.padding(top = 16.dp))
                if (ui.step == TvStep.ADDRESS) for (ip in ui.ips) TextButton({ model.requestTvPin(ip) }) { Text(ip) }
                if (!waiting) OutlinedTextField(
                    text, { text = it }, singleLine = true,
                    placeholder = { Text(if (ui.step == TvStep.PIN) "1234" else "192.168.1.20") },
                    keyboardOptions = KeyboardOptions(keyboardType = if (ui.step == TvStep.PIN) KeyboardType.Number else KeyboardType.Decimal),
                    modifier = Modifier.padding(top = 12.dp),
                )
            }
        },
        confirmButton = {
            if (!waiting) TextButton(
                { if (ui.step == TvStep.PIN) model.grantTvPin(text.trim()) else model.requestTvPin(text.trim()) },
                enabled = text.isNotBlank(),
            ) { Text("Continuer") }
        },
        dismissButton = { if (!waiting) TextButton({ model.closeTvPairing() }) { Text("Annuler") } },
    )
}
