package com.svaug.huemusique

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

/**
 * Une lampe du pont : son numéro, son nom, si elle fait de la couleur, si elle répond, si elle est allumée,
 * et sa couleur du moment telle que le pont la décrit :
 *  - mode "hs" ou "xy" = une couleur : hue (teinte, 0..65535) et sat (saturation, 0..254)
 *  - mode "ct" = un blanc : ct en "mired" (153 = blanc froid … 500 = blanc très chaud)
 * hasCt = la lampe sait régler la température de son blanc.
 */
data class Lamp(
    val id: String, val name: String, val color: Boolean, val reachable: Boolean, val on: Boolean, val bri: Int = 254,
    val hue: Int = 0, val sat: Int = 0, val ct: Int = 366, val mode: String = "", val hasCt: Boolean = false,
)

/** Une scène enregistrée dans le pont pour une pièce (créée dans l'appli Philips Hue). */
data class HueScene(val id: String, val name: String, val group: String)

/**
 * Les effets spéciaux d'une lampe (bougie, feu de cheminée…) : seules certaines lampes en ont.
 * rid = identifiant "v2" de la lampe ; current = l'effet en cours ("no_effect" = aucun) ;
 * v2 = la lampe utilise la nouvelle forme de la commande (effects_v2).
 */
data class LampFx(val rid: String, val effects: List<String>, val current: String, val v2: Boolean)

/**
 * Une "zone de divertissement" créée dans l'appli Philips Hue (Paramètres → Zones de divertissement).
 * channels = numéros de canaux du flux, triés de gauche à droite ; lightIds = numéros "v1" des lampes.
 */
data class EntArea(val id: String, val name: String, val channels: List<Int>, val lightIds: List<String>)

/**
 * Une pièce telle que réglée dans l'appli Philips Hue (Salon, Cuisine…) et ses lampes.
 * anyOn = au moins une lampe allumée ; bri = luminosité de la pièce (1..254).
 */
data class Room(val id: String, val name: String, val lights: List<String>, val anyOn: Boolean = false, val bri: Int = 254)

/**
 * Discussion avec le pont Philips Hue, via son API "v1" :
 * de simples requêtes web en JSON sur le réseau de la maison.
 *  - POST /api                        → association (il faut appuyer sur le bouton du pont)
 *  - GET  /api/<user>/lights          → liste des lampes et leur état
 *  - PUT  /api/<user>/lights/<id>/state → changer couleur / luminosité d'une lampe
 */
class HueBridge(val ip: String, var user: String?) {

    companion object {
        private val JSON = "application/json; charset=utf-8".toMediaType()

        /** Client "normal" pour Internet : sert à la découverte automatique du pont. */
        private val web = OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS).readTimeout(5, TimeUnit.SECONDS).build()

        /**
         * Philips tient un annuaire : chaque pont y déclare son adresse IP locale.
         * Depuis le même Wi-Fi, on récupère donc la liste des ponts de la maison.
         */
        fun discover(): List<String> {
            val req = Request.Builder().url("https://discovery.meethue.com/").build()
            web.newCall(req).execute().use { r ->
                if (!r.isSuccessful) return emptyList()
                val arr = JSONArray(r.body?.string() ?: "[]")
                return (0 until arr.length()).mapNotNull { i ->
                    arr.getJSONObject(i).optString("internalipaddress").ifBlank { null }
                }
            }
        }
    }

    /**
     * Client pour le pont lui-même. Les ponts récents parlent en https mais avec un
     * certificat "maison" signé par Philips, que le téléphone ne connaît pas :
     * on l'accepte, uniquement pour ce client qui ne parle qu'au pont sur le réseau local.
     */
    private val client: OkHttpClient = run {
        val trustAll = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
            override fun getAcceptedIssuers(): Array<X509Certificate> = arrayOf()
        }
        val ssl = SSLContext.getInstance("TLS")
        ssl.init(null, arrayOf<TrustManager>(trustAll), SecureRandom())
        OkHttpClient.Builder()
            .sslSocketFactory(ssl.socketFactory, trustAll)
            .hostnameVerifier { _, _ -> true }
            .connectTimeout(3, TimeUnit.SECONDS)
            .readTimeout(3, TimeUnit.SECONDS)
            .build()
    }

    /** On essaie d'abord https ; si le pont ne sait pas (vieux pont rond), on passe en http. */
    @Volatile private var scheme = "https"

    private fun call(method: String, path: String, body: JSONObject? = null): String {
        val rb = body?.toString()?.toRequestBody(JSON)
        fun build(s: String) = Request.Builder().url("$s://$ip$path").method(method, rb).build()
        return try {
            client.newCall(build(scheme)).execute().use { it.body?.string() ?: "" }
        } catch (e: IOException) {
            if (scheme != "https") throw e
            scheme = "http"
            client.newCall(build(scheme)).execute().use { it.body?.string() ?: "" }
        }
    }

    /** Le pont répond par un tableau [ {"error":…} ] quand quelque chose ne va pas. */
    private fun getObject(path: String): JSONObject {
        val txt = call("GET", path)
        if (txt.trimStart().startsWith("[")) {
            val msg = JSONArray(txt).optJSONObject(0)?.optJSONObject("error")?.optString("description")
            throw IllegalStateException(msg ?: "accès refusé, refais l'association")
        }
        return JSONObject(txt)
    }

    /**
     * Demande d'association. Tant que le bouton du pont n'a pas été appuyé,
     * le pont répond "link button not pressed" → on renvoie null.
     * Une fois appuyé (30 s pour le faire), il renvoie un identifiant à garder précieusement.
     */
    fun tryPair(): Pair<String, String?>? {
        // generateclientkey : le pont donne aussi une clé secrète, nécessaire au mode fluide (streaming)
        val txt = call("POST", "/api",
            JSONObject().put("devicetype", "hue_musique#android").put("generateclientkey", true))
        val first = JSONArray(txt).optJSONObject(0) ?: return null
        val ok = first.optJSONObject("success") ?: return null
        val u = ok.optString("username").ifBlank { null } ?: return null
        return u to ok.optString("clientkey").ifBlank { null }
    }

    // ------------------------------------------------------------ API v2 (mode fluide)

    /** L'API "v2" du pont : toujours en https, l'identifiant passe dans un en-tête. */
    private fun callV2(method: String, path: String, body: JSONObject? = null): String {
        val rb = body?.toString()?.toRequestBody(JSON)
        val req = Request.Builder()
            .url("https://$ip$path")
            .header("hue-application-key", user ?: "")
            .method(method, rb)
            .build()
        client.newCall(req).execute().use { r ->
            val txt = r.body?.string() ?: ""
            if (!r.isSuccessful) throw IOException("le pont répond ${r.code}")
            return txt
        }
    }

    /** Les zones de divertissement du pont, avec leurs canaux et leurs lampes. */
    fun entertainmentAreas(): List<EntArea> {
        // Correspondance identifiant v2 d'une lampe → numéro v1 ("/lights/3" → "3")
        val lights = JSONObject(callV2("GET", "/clip/v2/resource/light")).optJSONArray("data") ?: JSONArray()
        val v1 = HashMap<String, String>()
        for (i in 0 until lights.length()) {
            val l = lights.getJSONObject(i)
            val old = l.optString("id_v1")
            if (old.startsWith("/lights/")) v1[l.getString("id")] = old.removePrefix("/lights/")
        }
        val data = JSONObject(callV2("GET", "/clip/v2/resource/entertainment_configuration"))
            .optJSONArray("data") ?: JSONArray()
        return (0 until data.length()).map { i ->
            val c = data.getJSONObject(i)
            val chans = c.optJSONArray("channels") ?: JSONArray()
            // Canaux triés de gauche à droite (position x dans la pièce) pour les effets de vague
            val ch = (0 until chans.length()).map { chans.getJSONObject(it) }
                .sortedBy { it.optJSONObject("position")?.optDouble("x", 0.0) ?: 0.0 }
                .map { it.getInt("channel_id") }
            val ls = c.optJSONArray("light_services") ?: JSONArray()
            val ids = (0 until ls.length()).mapNotNull { v1[ls.getJSONObject(it).optString("rid")] }
            val name = c.optJSONObject("metadata")?.optString("name")?.ifBlank { null } ?: "Zone"
            EntArea(c.getString("id"), name, ch, ids)
        }
    }

    /** Démarre / arrête le mode streaming d'une zone (le pont n'écoute le flux qu'une fois démarré). */
    fun setStreaming(areaId: String, on: Boolean) {
        callV2("PUT", "/clip/v2/resource/entertainment_configuration/$areaId",
            JSONObject().put("action", if (on) "start" else "stop"))
    }

    fun lamps(): List<Lamp> {
        val all = getObject("/api/$user/lights")
        return all.keys().asSequence().map { id ->
            val l = all.getJSONObject(id)
            val st = l.optJSONObject("state") ?: JSONObject()
            // Une lampe couleur a un "hue" (teinte) ou un "xy" dans son état
            Lamp(id, l.optString("name", "Lampe $id"), st.has("hue") || st.has("xy"),
                st.optBoolean("reachable", true), st.optBoolean("on"), st.optInt("bri", 254),
                st.optInt("hue", 0), st.optInt("sat", 0), st.optInt("ct", 366),
                st.optString("colormode"), st.has("ct"))
        }.sortedBy { it.name.lowercase() }.toList()
    }

    /** Les pièces = les "groupes" de type Room du pont. */
    fun rooms(): List<Room> {
        val all = getObject("/api/$user/groups")
        return all.keys().asSequence().mapNotNull { id ->
            val g = all.getJSONObject(id)
            if (g.optString("type") != "Room") return@mapNotNull null
            val arr = g.optJSONArray("lights") ?: JSONArray()
            Room(id, g.optString("name", "Pièce $id"), (0 until arr.length()).map { arr.getString(it) },
                g.optJSONObject("state")?.optBoolean("any_on") ?: false,
                g.optJSONObject("action")?.optInt("bri", 254) ?: 254)
        }.sortedBy { it.name.lowercase() }.toList()
    }

    /**
     * Éclairage bref pour repérer une lampe :
     * - allumée : "alert select" = elle pulse une fois
     * - éteinte : on l'allume 0,7 s puis on la rééteint
     */
    fun flash(lamps: List<Lamp>) {
        val off = lamps.filter { !it.on }
        for (l in lamps) {
            try {
                if (l.on) setState(l.id, JSONObject().put("alert", "select"))
                else setState(l.id, JSONObject().put("on", true).put("bri", 220).put("transitiontime", 0))
            } catch (e: Exception) { }
        }
        if (off.isEmpty()) return
        Thread.sleep(700)
        for (l in off) {
            try { setState(l.id, JSONObject().put("on", false).put("transitiontime", 0)) } catch (e: Exception) { }
        }
    }

    /** Photo de l'état des lampes avant le spectacle, pour tout remettre comme avant à la fin. */
    fun snapshot(ids: Collection<String>): Map<String, JSONObject> {
        val all = getObject("/api/$user/lights")
        val out = HashMap<String, JSONObject>()
        for (id in ids) {
            val st = all.optJSONObject(id)?.optJSONObject("state") ?: continue
            val s = JSONObject()
                .put("on", st.optBoolean("on"))
                .put("bri", st.optInt("bri", 254))
                .put("transitiontime", 6)   // retour en douceur (0,6 s)
            when (st.optString("colormode")) {
                "ct" -> s.put("ct", st.optInt("ct", 366))                    // blanc chaud/froid
                "xy", "hs" -> st.optJSONArray("xy")?.let { s.put("xy", it) } // couleur
            }
            out[id] = s
        }
        return out
    }

    /** Commande pour toute une pièce d'un coup ("0" = toutes les lampes de la maison). */
    fun setGroup(id: String, action: JSONObject) {
        call("PUT", "/api/$user/groups/$id/action", action)
    }

    fun setState(id: String, state: JSONObject) {
        call("PUT", "/api/$user/lights/$id/state", state)
    }

    // ------------------------------------------------------------ noms, pièces, scènes, effets (onglet Maison)

    /** Le pont répond [ {"success":…} ] ou [ {"error":{"description":…}} ] : on transforme l'erreur en exception. */
    private fun checked(txt: String) {
        if (!txt.trimStart().startsWith("[")) return
        val arr = JSONArray(txt)
        for (i in 0 until arr.length()) {
            val e = arr.optJSONObject(i)?.optJSONObject("error") ?: continue
            throw IllegalStateException(e.optString("description", "le pont a refusé"))
        }
    }

    fun renameLamp(id: String, name: String) = checked(call("PUT", "/api/$user/lights/$id", JSONObject().put("name", name)))

    fun renameRoom(id: String, name: String) = checked(call("PUT", "/api/$user/groups/$id", JSONObject().put("name", name)))

    /** Remplace la liste des lampes d'une pièce (sert à changer une lampe de pièce). */
    fun setRoomLights(id: String, lights: List<String>) =
        checked(call("PUT", "/api/$user/groups/$id", JSONObject().put("lights", JSONArray(lights))))

    /** Les scènes de pièce du pont (« Veilleuse », « Concentration »… créées dans l'appli Philips Hue). */
    fun scenes(): List<HueScene> {
        val all = getObject("/api/$user/scenes")
        return all.keys().asSequence().mapNotNull { id ->
            val sc = all.optJSONObject(id) ?: return@mapNotNull null
            val group = sc.optString("group")
            if (sc.optString("type") != "GroupScene" || group.isBlank()) return@mapNotNull null
            HueScene(id, sc.optString("name", "Scène"), group)
        }.sortedBy { it.name.lowercase() }.toList()
    }

    /**
     * Les effets spéciaux de chaque lampe qui en a (clé = numéro "v1" de la lampe).
     * Ils ne sont décrits que par l'API "v2" du pont.
     */
    fun lightEffects(): Map<String, LampFx> {
        val data = JSONObject(callV2("GET", "/clip/v2/resource/light")).optJSONArray("data") ?: JSONArray()
        val out = HashMap<String, LampFx>()
        for (i in 0 until data.length()) {
            val l = data.getJSONObject(i)
            val v1 = l.optString("id_v1").removePrefix("/lights/")
            if (v1.isBlank()) continue
            // Deux formes selon l'âge de la lampe : "effects" (classique) ou "effects_v2" (récente)
            val old = l.optJSONObject("effects")
            val new = l.optJSONObject("effects_v2")
            val values = old?.optJSONArray("effect_values") ?: old?.optJSONArray("status_values")
                ?: new?.optJSONObject("action")?.optJSONArray("effect_values") ?: continue
            val list = (0 until values.length()).map { values.getString(it) }.filter { it != "no_effect" }
            if (list.isEmpty()) continue
            val current = old?.optString("status")?.ifBlank { null }
                ?: new?.optJSONObject("status")?.optString("effect")?.ifBlank { null } ?: "no_effect"
            out[v1] = LampFx(l.getString("id"), list, current, v2 = old == null)
        }
        return out
    }

    /** Lance un effet sur une lampe ("no_effect" pour l'arrêter). */
    fun setEffect(fx: LampFx, effect: String) {
        val body = if (fx.v2) JSONObject().put("effects_v2", JSONObject().put("action", JSONObject().put("effect", effect)))
                   else JSONObject().put("effects", JSONObject().put("effect", effect))
        callV2("PUT", "/clip/v2/resource/light/${fx.rid}", body.put("on", JSONObject().put("on", true)))
    }

    // ------------------------------------------------------------ programmes horaires (onglet Programmation)

    /**
     * Les programmes horaires enregistrés DANS le pont ("schedules") : c'est le pont qui les déclenche,
     * à l'heure dite, même si le téléphone est éteint ou loin de la maison.
     * Renvoie l'objet JSON brut : numéro du programme → sa description.
     */
    fun schedules(): JSONObject = getObject("/api/$user/schedules")

    /** Crée un programme et renvoie son numéro. Le pont répond [ {"success":{"id":"3"}} ] ou [ {"error":…} ]. */
    fun createSchedule(s: JSONObject): String {
        val first = JSONArray(call("POST", "/api/$user/schedules", s)).optJSONObject(0)
        first?.optJSONObject("success")?.optString("id")?.ifBlank { null }?.let { return it }
        throw IllegalStateException(first?.optJSONObject("error")?.optString("description") ?: "le pont a refusé le programme")
    }

    fun setScheduleEnabled(id: String, on: Boolean) {
        call("PUT", "/api/$user/schedules/$id", JSONObject().put("status", if (on) "enabled" else "disabled"))
    }

    fun deleteSchedule(id: String) {
        call("DELETE", "/api/$user/schedules/$id")
    }

    /** Lumière "crème tamisée" : blanc chaud (2 500 K), à ~30 %, avec un fondu de 1,5 s. */
    fun cream(id: String) {
        setState(id, JSONObject().put("on", true).put("ct", 400).put("bri", 76).put("transitiontime", 15))
    }

    fun restore(id: String, state: JSONObject) {
        // Une lampe éteinte refuse qu'on change sa couleur : on se contente de l'éteindre
        if (!state.optBoolean("on")) setState(id, JSONObject().put("on", false))
        else setState(id, state)
    }
}
