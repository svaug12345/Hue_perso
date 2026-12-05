package com.svaug.huemusique

import org.json.JSONObject
import java.util.Locale

/** Ce que fait un automatisme : allumer ou éteindre. */
enum class AutoKind(val code: String) { ON("o"), OFF("f") }

/**
 * Un automatisme de l'onglet Programmation.
 *  - days : les jours, en "masque de bits" comme le veut le pont : lundi = 64, mardi = 32, mercredi = 16,
 *    jeudi = 8, vendredi = 4, samedi = 2, dimanche = 1 (on additionne : lundi + mardi = 96, tous = 127)
 *  - group : numéro de la pièce sur le pont ("0" = toute la maison)
 *  - fade : durée de la montée / de la baisse en minutes (0 = d'un coup)
 *  - bri : luminosité visée en % ; tint : numéro de la teinte dans Autos.TINTS
 *  - scheduleIds : les numéros des programmes du pont qui réalisent cet automatisme (1 ou 2)
 */
data class Auto(
    val id: String, val kind: AutoKind, val days: Int, val hour: Int, val minute: Int,
    val group: String, val fade: Int, val bri: Int, val tint: Int,
    val enabled: Boolean = true, val scheduleIds: List<String> = emptyList(),
) {
    /** Nom lisible de ce que fait l'automatisme. */
    val title: String
        get() = when {
            kind == AutoKind.ON && fade > 0 -> "Réveil en douceur"
            kind == AutoKind.ON -> "Allumer"
            fade > 0 -> "Extinction en douceur"
            else -> "Éteindre"
        }

    val time: String get() = "%02d:%02d".format(hour, minute)
}

/**
 * Traduction d'un automatisme en programmes horaires du pont Hue, et inversement.
 *
 * Rien n'est stocké sur le téléphone : la définition de l'automatisme est écrite dans le champ
 * "description" de ses programmes sur le pont (ex. « HM1;k3f9;1;o;124;0700;3;20;100;1 »).
 * L'appli les retrouve donc après une réinstallation, et sur le téléphone de n'importe qui à la maison.
 */
object Autos {
    private const val TAG = "HM1"

    /** Les teintes proposées : nom, puis température de blanc en "mired" (unité du pont : 153 = froid, 500 = très chaud). */
    val TINTS = listOf("Crème" to 400, "Blanc chaud" to 320, "Lumière du jour" to 200)

    /** L'ordre d'affichage des jours et leur bit. */
    val DAYS = listOf("L" to 64, "M" to 32, "M" to 16, "J" to 8, "V" to 4, "S" to 2, "D" to 1)
    private val DAY_NAMES = listOf("Lun", "Mar", "Mer", "Jeu", "Ven", "Sam", "Dim")
    const val EVERY_DAY = 127
    const val WEEK = 124      // lundi → vendredi
    const val WEEKEND = 3     // samedi + dimanche

    fun daysLabel(days: Int): String = when (days) {
        EVERY_DAY -> "Tous les jours"
        WEEK -> "Du lundi au vendredi"
        WEEKEND -> "Le week-end"
        0 -> "Aucun jour"
        else -> DAYS.indices.filter { days and DAYS[it].second != 0 }.joinToString(", ") { DAY_NAMES[it] }
    }

    fun newId(): String = (1..4).map { "abcdefghijkmnpqrstuvwxyz23456789".random() }.joinToString("")

    /** Les jours décalés d'un cran quand un horaire passe de l'autre côté de minuit. */
    private fun dayBefore(d: Int) = ((d shl 1) and 127) or (d shr 6)
    private fun dayAfter(d: Int) = (d shr 1) or ((d and 1) shl 6)

    /**
     * Horaire récurrent au format du pont : « W124/T06:40:00 » (W + jours sur 3 chiffres, T + heure).
     * sec = secondes depuis minuit ; il peut être négatif ou dépasser 24 h (un réveil à 00:10 avec
     * 20 min de montée commence la VEILLE à 23:50) : on décale alors les jours.
     */
    fun localtime(days: Int, sec: Int): String {
        var d = days
        var s = sec
        if (s < 0) { s += 86400; d = dayBefore(d) }
        if (s >= 86400) { s -= 86400; d = dayAfter(d) }
        // Locale.US : des chiffres "0-9" quel que soit le réglage de langue du téléphone
        return "W%03d/T%02d:%02d:%02d".format(Locale.US, d, s / 3600, s / 60 % 60, s % 60)
    }

    private fun describe(a: Auto, part: Int) =
        "$TAG;${a.id};$part;${a.kind.code};${a.days};%02d%02d;${a.group};${a.fade};${a.bri};${a.tint}".format(Locale.US, a.hour, a.minute)

    private fun briOf(pct: Int) = (1 + pct.coerceIn(1, 100) * 253 / 100).coerceIn(1, 254)

    /** Heure (secondes depuis minuit) à laquelle la lumière commence à bouger. */
    fun startSec(a: Auto): Int =
        if (a.kind == AutoKind.ON) a.hour * 3600 + a.minute * 60 - a.fade * 60 else a.hour * 3600 + a.minute * 60

    /** Heure affichable à partir de secondes depuis minuit (avec retour à 0 après 24 h). */
    fun clock(sec: Int): String {
        val s = ((sec % 86400) + 86400) % 86400
        return "%02d:%02d".format(s / 3600, s / 60 % 60)
    }

    /**
     * Les programmes à créer sur le pont pour un automatisme.
     *
     *  - Allumer d'un coup : 1 programme à l'heure dite.
     *  - Réveil en douceur : 2 programmes. Le premier allume au minimum, le second (3 s après) lance
     *    une montée lente jusqu'à la luminosité voulue. L'heure choisie est celle où la lumière est COMPLÈTE.
     *  - Éteindre : 1 programme ; avec une baisse, l'heure choisie est celle où ça COMMENCE à baisser.
     *
     * "transitiontime" est la durée du fondu en dixièmes de seconde (600 = 1 minute).
     */
    fun schedules(a: Auto, user: String, roomName: String): List<JSONObject> {
        val address = "/api/$user/groups/${a.group}/action"
        val ct = TINTS.getOrElse(a.tint) { TINTS[1] }.second
        val start = startSec(a)
        fun schedule(part: Int, sec: Int, body: JSONObject) = JSONObject()
            .put("name", "${a.title} $roomName".take(32))
            .put("description", describe(a, part))
            .put("command", JSONObject().put("address", address).put("method", "PUT").put("body", body))
            .put("localtime", localtime(a.days, sec))
            .put("status", if (a.enabled) "enabled" else "disabled")

        return when {
            a.kind == AutoKind.ON && a.fade > 0 -> listOf(
                schedule(1, start, JSONObject().put("on", true).put("bri", 1).put("ct", ct).put("transitiontime", 0)),
                schedule(2, start + 3, JSONObject().put("on", true).put("bri", briOf(a.bri)).put("ct", ct)
                    .put("transitiontime", a.fade * 600 - 30)),
            )
            a.kind == AutoKind.ON -> listOf(
                schedule(1, start, JSONObject().put("on", true).put("bri", briOf(a.bri)).put("ct", ct).put("transitiontime", 10)),
            )
            a.fade > 0 -> listOf(schedule(1, start, JSONObject().put("on", false).put("transitiontime", a.fade * 600)))
            else -> listOf(schedule(1, start, JSONObject().put("on", false)))
        }
    }

    /** Relit les automatismes à partir de tous les programmes du pont (on ne garde que ceux de l'appli). */
    fun parse(all: JSONObject): List<Auto> {
        // id de l'automatisme → (champs de la description, numéros de programmes, tous activés ?)
        val found = LinkedHashMap<String, Triple<List<String>, MutableList<String>, BooleanArray>>()
        for (sid in all.keys()) {
            val s = all.optJSONObject(sid) ?: continue
            val f = s.optString("description").split(";")
            if (f.size < 10 || f[0] != TAG) continue
            val e = found.getOrPut(f[1]) { Triple(f, mutableListOf(), booleanArrayOf(true)) }
            e.second.add(sid)
            if (s.optString("status") != "enabled") e.third[0] = false
        }
        return found.mapNotNull { (id, e) ->
            val f = e.first
            runCatching {
                Auto(
                    id = id, kind = if (f[3] == "o") AutoKind.ON else AutoKind.OFF,
                    days = f[4].toInt(), hour = f[5].take(2).toInt(), minute = f[5].drop(2).toInt(),
                    group = f[6], fade = f[7].toInt(), bri = f[8].toInt(), tint = f[9].toInt(),
                    enabled = e.third[0], scheduleIds = e.second.sortedBy { it.toIntOrNull() ?: 0 },
                )
            }.getOrNull()
        }.sortedBy { it.hour * 60 + it.minute }
    }
}
