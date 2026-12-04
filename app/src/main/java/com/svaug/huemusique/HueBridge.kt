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

/** Une lampe du pont : son numéro, son nom, si elle fait de la couleur, si elle répond, si elle est allumée. */
data class Lamp(val id: String, val name: String, val color: Boolean, val reachable: Boolean, val on: Boolean)

/** Une pièce telle que réglée dans l'appli Philips Hue (Salon, Cuisine…) et ses lampes. */
data class Room(val id: String, val name: String, val lights: List<String>)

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
    fun tryPair(): String? {
        val txt = call("POST", "/api", JSONObject().put("devicetype", "hue_musique#android"))
        val first = JSONArray(txt).optJSONObject(0) ?: return null
        val ok = first.optJSONObject("success") ?: return null
        return ok.optString("username").ifBlank { null }
    }

    fun lamps(): List<Lamp> {
        val all = getObject("/api/$user/lights")
        return all.keys().asSequence().map { id ->
            val l = all.getJSONObject(id)
            val st = l.optJSONObject("state") ?: JSONObject()
            // Une lampe couleur a un "hue" (teinte) ou un "xy" dans son état
            Lamp(id, l.optString("name", "Lampe $id"), st.has("hue") || st.has("xy"),
                st.optBoolean("reachable", true), st.optBoolean("on"))
        }.sortedBy { it.name.lowercase() }.toList()
    }

    /** Les pièces = les "groupes" de type Room du pont. */
    fun rooms(): List<Room> {
        val all = getObject("/api/$user/groups")
        return all.keys().asSequence().mapNotNull { id ->
            val g = all.getJSONObject(id)
            if (g.optString("type") != "Room") return@mapNotNull null
            val arr = g.optJSONArray("lights") ?: JSONArray()
            Room(id, g.optString("name", "Pièce $id"), (0 until arr.length()).map { arr.getString(it) })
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

    fun setState(id: String, state: JSONObject) {
        call("PUT", "/api/$user/lights/$id/state", state)
    }

    fun restore(id: String, state: JSONObject) {
        // Une lampe éteinte refuse qu'on change sa couleur : on se contente de l'éteindre
        if (!state.optBoolean("on")) setState(id, JSONObject().put("on", false))
        else setState(id, state)
    }
}
