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

/**
 * La fiche technique d'un appareil (ampoule ou accessoire), pour l'écran « Matériel » des réglages.
 *  - lamp : true = ampoule / luminaire / prise ; false = interrupteur, bouton, détecteur…
 *  - generation : ce qu'on peut dire de sa génération (estimé d'après le modèle), ou null
 *  - can : ce qu'il sait faire ou non (libellé, oui/non, précision éventuelle)
 *  - facts : ses caractéristiques (libellé, valeur)
 */
data class DeviceInfo(
    val id: String, val lamp: Boolean, val name: String, val product: String, val room: String?,
    val generation: String?, val can: List<Triple<String, Boolean, String?>>, val facts: List<Pair<String, String>>,
    val updateReady: Boolean = false,
)

/**
 * Une scène enregistrée dans le pont pour une pièce (créée dans l'appli Philips Hue).
 * rid = son identifiant "v2" (nécessaire pour la jouer en animation) ; colors = ses couleurs, pour la dessiner.
 */
data class HueScene(val id: String, val name: String, val group: String, val rid: String? = null, val colors: List<Int> = emptyList())

/**
 * Un accessoire Hue (interrupteur variateur, bouton, détecteur de mouvement…).
 * battery = niveau de pile en % (null si branché) ; group = numéro de sa pièce (null s'il n'est rangé nulle part) ;
 * lastUsed = date du dernier appui, au format du pont (null si inconnue).
 */
data class Accessory(
    val rid: String, val name: String, val product: String, val battery: Int?, val group: String?, val lastUsed: String?,
    /** Numéro "v1" du capteur (pour programmer ses boutons) et nombre de boutons (4 = interrupteur variateur). */
    val sensorId: String? = null, val buttons: Int = 0,
)

/**
 * Ce que font les boutons d'un interrupteur variateur réglé depuis l'appli.
 *  - group : numéro de la pièce commandée
 *  - onAction : bouton I — "on" (rallumer comme avant), "cream" (lumière crème) ou "scene:<numéro de scène>"
 *  - offAction : bouton O — "off" (éteindre) ou "scene:<numéro de scène>"
 *  - behaviors : les réglages de l'appli Philips Hue qu'on a mis en pause pour cet interrupteur (à réactiver si on rend la main)
 */
data class SwitchConfig(val group: String, val onAction: String = "on", val offAction: String = "off", val behaviors: List<String> = emptyList())

/**
 * Ce que seule l'API "v2" du pont sait dire, lu en une fois :
 * identifiants v2 des lampes et des pièces, effets des lampes, couleurs des scènes, accessoires.
 */
class V2Info(
    val lightRid: Map<String, String>, val roomRid: Map<String, String>, val fx: Map<String, LampFx>,
    val sceneExtra: Map<String, Pair<String, List<Int>>>, val accessories: List<Accessory>,
    /** Pour chaque pièce (numéro v1) : TOUTES ses lampes (identifiant v2, fait-elle de la couleur ?, sait-elle varier ?). */
    val roomLights: Map<String, List<Triple<String, Boolean, Boolean>>> = emptyMap(),
)

/**
 * Conversion entre une couleur d'écran et les coordonnées "xy" du pont (l'espace de couleur CIE 1931,
 * que l'API v2 utilise pour les scènes). Formules standard sRGB ↔ XYZ.
 */
object Xy {
    private fun lin(c: Double) = if (c > 0.04045) Math.pow((c + 0.055) / 1.055, 2.4) else c / 12.92
    private fun gam(c: Double) = if (c <= 0.0031308) 12.92 * c else 1.055 * Math.pow(c, 1 / 2.4) - 0.055

    /** Couleur d'écran (ARGB) → (x, y). */
    fun of(argb: Int): Pair<Double, Double> {
        val r = lin((argb shr 16 and 255) / 255.0)
        val g = lin((argb shr 8 and 255) / 255.0)
        val b = lin((argb and 255) / 255.0)
        val x = r * 0.4124 + g * 0.3576 + b * 0.1805
        val y = r * 0.2126 + g * 0.7152 + b * 0.0722
        val z = r * 0.0193 + g * 0.1192 + b * 0.9505
        val sum = x + y + z
        return if (sum <= 0.0) 0.3127 to 0.3290 else x / sum to y / sum   // noir → point blanc
    }

    /** (x, y) → couleur d'écran bien lumineuse (on ne garde que la teinte, pas la luminosité). */
    fun toArgb(x: Double, y: Double): Int {
        if (y <= 0.0) return 0xFFFFFFFF.toInt()
        val bigX = x / y
        val bigZ = (1 - x - y) / y
        var r = bigX * 3.2406 - 1.5372 - bigZ * 0.4986
        var g = -bigX * 0.9689 + 1.8758 + bigZ * 0.0415
        var b = bigX * 0.0557 - 0.2040 + bigZ * 1.0570
        // On ramène la composante la plus forte à 1 (couleur la plus vive possible), sans valeur négative
        val max = maxOf(r, g, b, 1e-6)
        r = gam((r / max).coerceIn(0.0, 1.0)); g = gam((g / max).coerceIn(0.0, 1.0)); b = gam((b / max).coerceIn(0.0, 1.0))
        return (255 shl 24) or ((r * 255).toInt() shl 16) or ((g * 255).toInt() shl 8) or (b * 255).toInt()
    }
}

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
            if (!r.isSuccessful) {
                // Le pont explique son refus dans { "errors": [ { "description": … } ] }
                val why = runCatching { JSONObject(txt).optJSONArray("errors")?.optJSONObject(0)?.optString("description") }.getOrNull()
                throw IOException(why?.ifBlank { null } ?: "le pont répond ${r.code}")
            }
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

    // ------------------------------------------------------------------ fiches techniques (écran « Matériel »)

    /** Génération d'une AMPOULE, estimée d'après son numéro de modèle et sa gamme de couleurs (null si on ne sait pas). */
    private fun lampGeneration(model: String, gamut: String): String? {
        val m = model.uppercase()
        return when {
            // Les modèles en LCA / LWA / LTA… sont ceux qui ont aussi le Bluetooth (à partir de 2019)
            Regex("^L[CWT]A\\d").containsMatchIn(m) -> "Génération Bluetooth + Zigbee (2019 et après)"
            m == "LCT001" -> "1re génération d'ampoule couleur (2012)"
            m == "LCT007" -> "2e génération d'ampoule couleur (2015)"
            m in setOf("LCT010", "LCT014", "LCT015", "LCT016") -> "3e génération d'ampoule couleur (couleurs plus riches)"
            // À défaut, la gamme de couleurs donne l'époque
            gamut == "A" -> "Ancienne gamme de couleurs (A) : premières lampes d'ambiance et premiers rubans"
            gamut == "B" -> "Gamme de couleurs B : premières ampoules Hue couleur"
            gamut == "C" -> "Gamme de couleurs C : génération récente (verts et bleus plus riches)"
            else -> null
        }
    }

    /** Génération d'un ACCESSOIRE, d'après son numéro de modèle (null si on ne sait pas). */
    private fun accessoryGeneration(model: String): String? = when (model.uppercase()) {
        "RWL020", "RWL021" -> "Interrupteur variateur, 1re génération (4 boutons)"
        "RWL022" -> "Interrupteur variateur, 2e génération (2021)"
        "ROM001" -> "Smart button, 1re génération"
        "RDM003" -> "Smart button, 2e génération"
        "RDM001" -> "Module pour interrupteur mural"
        "RDM002" -> "Interrupteur à molette (Tap dial)"
        "ZGPSWITCH" -> "Hue Tap : sans pile, l'appui fournit l'énergie"
        "SML001" -> "Détecteur de mouvement intérieur, 1re génération"
        "SML003" -> "Détecteur de mouvement intérieur, 2e génération"
        "SML002" -> "Détecteur de mouvement extérieur, 1re génération"
        "SML004" -> "Détecteur de mouvement extérieur, 2e génération"
        else -> null
    }

    /**
     * Les fiches techniques de toutes les ampoules et de tous les accessoires.
     * Trois lectures sur l'API classique (lampes, pièces, capteurs) + une sur l'API v2 (effets, dégradé) si elle répond.
     */
    fun devices(): List<DeviceInfo> {
        val out = ArrayList<DeviceInfo>()
        // ---- dans quelle pièce est chaque lampe ?
        val roomOf = HashMap<String, String>()
        for (r in rooms()) for (l in r.lights) roomOf[l] = r.name
        // ---- dans quelle zone de divertissement est chaque lampe ? (c'est ce qui décide si elle réagit en mode fluide)
        val zoneOf = HashMap<String, String>()
        try { for (a in entertainmentAreas()) for (l in a.lightIds) zoneOf[l] = a.name } catch (e: Exception) { }
        // ---- ce que seule l'API v2 sait : effets spéciaux et dégradé (facultatif : on s'en passe si elle ne répond pas)
        val fxOf = HashMap<String, List<String>>()
        val gradient = HashSet<String>()
        try {
            for (l in v2List("light")) {
                val id = l.optString("id_v1").substringAfterLast('/')
                val vals = l.optJSONObject("effects_v2")?.optJSONObject("action")?.optJSONArray("effect_values")
                    ?: l.optJSONObject("effects")?.optJSONArray("effect_values")
                if (vals != null) fxOf[id] = (0 until vals.length()).map { vals.getString(it) }.filter { it != "no_effect" }
                if (l.has("gradient")) gradient.add(id)
            }
        } catch (e: Exception) { /* pont ancien ou v2 indisponible : pas grave */ }

        // ---- les lampes
        val lights = getObject("/api/$user/lights")
        for (id in lights.keys()) {
            val l = lights.getJSONObject(id)
            val st = l.optJSONObject("state") ?: JSONObject()
            val caps = l.optJSONObject("capabilities") ?: JSONObject()
            val ctl = caps.optJSONObject("control") ?: JSONObject()
            val type = l.optString("type")
            val model = l.optString("modelid")
            val gamut = ctl.optString("colorgamuttype")
            val color = st.has("hue") || st.has("xy")
            val dim = st.has("bri")
            val ct = ctl.optJSONObject("ct")
            // Les blancs sont donnés en "mired" ; en kelvins (plus parlant) : K = 1 000 000 / mired
            val ctRange = if (ct != null && ct.optInt("min") > 0 && ct.optInt("max") > 0)
                "${1_000_000 / ct.optInt("max") / 100 * 100} K (chaud) à ${1_000_000 / ct.optInt("min") / 100 * 100} K (froid)" else null
            val stream = caps.optJSONObject("streaming")?.optBoolean("renderer") ?: false
            val fx = fxOf[id].orEmpty()
            val can = listOf(
                Triple("Variation d'intensité", dim, if (dim) null else "allumé / éteint seulement"),
                Triple("Blanc chaud ↔ froid", st.has("ct"), ctRange),
                Triple("Couleurs", color, if (color && gamut.isNotBlank()) "gamme $gamut" else null),
                Triple("Effets spéciaux (bougie, feu…)", fx.isNotEmpty(), if (fx.isNotEmpty()) "${fx.size} effets" else null),
                Triple("Dégradé de plusieurs couleurs", id in gradient, null),
                Triple("Compatible mode fluide", stream, if (stream) null else "suit en mode classique, moins réactif"),
                Triple("Dans une zone de divertissement", id in zoneOf,
                    zoneOf[id] ?: if (stream) "à ajouter à la zone dans l'appli Philips Hue" else null),
                Triple("Danse avec la musique", dim, when { !dim -> null; color -> "en couleurs"; else -> "en blanc tamisé" }),
            )
            val facts = ArrayList<Pair<String, String>>()
            if (model.isNotBlank()) facts.add("Modèle" to model)
            l.optString("manufacturername").takeIf { it.isNotBlank() }?.let { facts.add("Fabricant" to it) }
            if (type.isNotBlank()) facts.add("Type déclaré" to type)
            ctl.optInt("maxlumen").takeIf { it > 0 }?.let { facts.add("Flux lumineux max" to "$it lumens") }
            l.optJSONObject("config")?.optString("archetype")?.takeIf { it.isNotBlank() }?.let { facts.add("Forme" to it) }
            if (caps.has("certified")) facts.add("Certifiée Philips Hue" to if (caps.optBoolean("certified")) "oui" else "non (autre marque)")
            l.optString("swversion").takeIf { it.isNotBlank() }?.let { facts.add("Logiciel" to it) }
            facts.add("Joignable" to if (st.optBoolean("reachable", true)) "oui" else "non")
            out.add(DeviceInfo(
                "L$id", true, l.optString("name", "Lampe $id"), l.optString("productname").ifBlank { type }, roomOf[id],
                lampGeneration(model, gamut), can, facts,
                l.optJSONObject("swupdate")?.optString("state") == "readytoinstall",
            ))
        }

        // ---- les accessoires : un même appareil peut apparaître en plusieurs "capteurs" (un détecteur = mouvement +
        //      température + luminosité) ; on les regroupe par adresse matérielle (début de "uniqueid")
        val sensors = getObject("/api/$user/sensors")
        val byDevice = LinkedHashMap<String, MutableList<JSONObject>>()
        for (id in sensors.keys()) {
            val sn = sensors.getJSONObject(id)
            val type = sn.optString("type")
            // Les capteurs "CLIP…" et "Daylight" sont logiciels (créés par des applis), pas du matériel
            if (type.startsWith("CLIP") || type == "Daylight" || type == "Geofence") continue
            val uid = sn.optString("uniqueid")
            byDevice.getOrPut(if (uid.length >= 23) uid.take(23) else "id$id") { ArrayList() }.add(sn.put("_id", id))
        }
        for ((key, list) in byDevice) {
            val types = list.map { it.optString("type") }
            // Le capteur "principal" donne le nom : l'interrupteur, ou la partie mouvement d'un détecteur
            val main = list.firstOrNull { it.optString("type").let { t -> "Switch" in t || "Rotary" in t || "Presence" in t } } ?: list[0]
            val model = main.optString("modelid")
            val buttons = main.optJSONObject("capabilities")?.optJSONArray("inputs")?.length() ?: 0
            val battery = list.firstNotNullOfOrNull { it.optJSONObject("config")?.takeIf { c -> c.has("battery") }?.optInt("battery") }
            val isSwitch = types.any { "Switch" in it }
            val can = listOf(
                Triple("Boutons", isSwitch, if (buttons > 0) "$buttons" else null),
                Triple("Molette", types.any { "Rotary" in it }, null),
                Triple("Détection de mouvement", types.any { "Presence" in it }, null),
                Triple("Mesure de la luminosité", types.any { "LightLevel" in it }, null),
                Triple("Mesure de la température", types.any { "Temperature" in it }, null),
                // Seuls les interrupteurs variateurs (4 boutons) se règlent depuis cette appli
                Triple("Boutons réglables dans cette appli", types.any { it == "ZLLSwitch" } && buttons == 4, null),
            )
            val facts = ArrayList<Pair<String, String>>()
            if (model.isNotBlank()) facts.add("Modèle" to model)
            main.optString("manufacturername").takeIf { it.isNotBlank() }?.let { facts.add("Fabricant" to it) }
            facts.add("Alimentation" to when {
                battery != null -> "pile ($battery %)"
                types.any { it == "ZGPSwitch" } -> "sans pile (énergie de l'appui)"
                else -> "secteur ou non précisé"
            })
            main.optString("swversion").takeIf { it.isNotBlank() }?.let { facts.add("Logiciel" to it) }
            main.optJSONObject("state")?.optString("lastupdated")?.takeIf { it.isNotBlank() && it != "none" }
                ?.let { facts.add("Dernière utilisation" to it.replace('T', ' ')) }
            main.optJSONObject("config")?.takeIf { it.has("reachable") }?.let { facts.add("Joignable" to if (it.optBoolean("reachable")) "oui" else "non") }
            out.add(DeviceInfo(
                "S$key", false, main.optString("name", "Accessoire"), main.optString("productname").ifBlank { main.optString("type") },
                null, accessoryGeneration(model), can, facts,
                main.optJSONObject("swupdate")?.optString("state") == "readytoinstall",
            ))
        }
        return out.sortedBy { it.name.lowercase() }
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

    /**
     * Le groupe « Hue Musique danse » : un groupe technique du pont (type LightGroup, invisible dans l'appli Philips Hue)
     * qui contient exactement les lampes qui dansent. Créé une fois, puis mis à jour à chaque lancement.
     * Renvoie son numéro, ou null si le pont refuse. Sert à envoyer UN ordre à toutes les lampes en même temps.
     */
    fun danceGroup(ids: List<String>): String? {
        val lights = JSONArray(ids)
        val all = getObject("/api/$user/groups")
        for (id in all.keys()) {
            val g = all.getJSONObject(id)
            if (g.optString("type") == "LightGroup" && g.optString("name") == "Hue Musique danse") {
                call("PUT", "/api/$user/groups/$id", JSONObject().put("lights", lights))
                return id
            }
        }
        val txt = call("POST", "/api/$user/groups", JSONObject().put("name", "Hue Musique danse").put("type", "LightGroup").put("lights", lights))
        return JSONArray(txt).optJSONObject(0)?.optJSONObject("success")?.optString("id")?.takeIf { it.isNotBlank() }
    }

    /** Commande pour toute une pièce d'un coup ("0" = toutes les lampes de la maison). */
    fun setGroup(id: String, action: JSONObject) {
        call("PUT", "/api/$user/groups/$id/action", action)
    }

    /** Les lampes dont on peut régler l'intensité (donc pas les prises connectées, qui ne font qu'allumé / éteint). */
    fun dimmableIds(): Set<String> {
        val all = getObject("/api/$user/lights")
        val out = HashSet<String>()
        for (id in all.keys()) if (all.getJSONObject(id).optJSONObject("state")?.has("bri") == true) out.add(id)
        return out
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

    private fun v2List(type: String): List<JSONObject> {
        val data = JSONObject(callV2("GET", "/clip/v2/resource/$type")).optJSONArray("data") ?: JSONArray()
        return (0 until data.length()).map { data.getJSONObject(it) }
    }

    /** Couleur d'écran d'une action de scène v2 (une couleur "xy", ou un blanc en "mirek") ; null si aucune. */
    private fun actionColor(a: JSONObject?): Int? {
        a ?: return null
        a.optJSONObject("color")?.optJSONObject("xy")?.let { return Xy.toArgb(it.optDouble("x", 0.33), it.optDouble("y", 0.33)) }
        a.optJSONObject("color_temperature")?.let { ct ->
            val m = ct.optInt("mirek", 0)
            if (m > 0) {
                // Même dégradé que partout dans l'appli : blanc froid (153) → orangé chaud (500)
                val t = ((m - 153) / 347.0).coerceIn(0.0, 1.0)
                fun mix(c1: Int, c2: Int, k: Double) = (c1 + (c2 - c1) * k).toInt()
                val (c1, c2, k) = if (t < 0.5) Triple(0xDDEAFF, 0xFFF1DC, t * 2) else Triple(0xFFF1DC, 0xFFB25E, (t - 0.5) * 2)
                return (255 shl 24) or (mix(c1 shr 16 and 255, c2 shr 16 and 255, k) shl 16) or
                    (mix(c1 shr 8 and 255, c2 shr 8 and 255, k) shl 8) or mix(c1 and 255, c2 and 255, k)
            }
        }
        return null
    }

    /**
     * Tout ce que seule l'API v2 sait dire, en cinq lectures : lampes (effets), pièces, scènes (couleurs),
     * appareils (accessoires), piles et boutons.
     */
    fun v2Info(): V2Info {
        // ---- lampes : identifiant v2 et effets
        val lightRid = HashMap<String, String>()
        val fx = HashMap<String, LampFx>()
        val lightsOfDevice = HashMap<String, ArrayList<Triple<String, Boolean, Boolean>>>()
        for (l in v2List("light")) {
            val v1 = l.optString("id_v1").removePrefix("/lights/")
            if (v1.isBlank()) continue
            lightRid[v1] = l.getString("id")
            // Appareil propriétaire de la lampe, et capacité couleur : pour reconstituer les lampes de chaque pièce
            l.optJSONObject("owner")?.optString("rid")?.let { lightsOfDevice.getOrPut(it) { ArrayList() }.add(Triple(l.getString("id"), l.has("color"), l.has("dimming"))) }
            // Deux formes selon l'âge de la lampe : "effects" (classique) ou "effects_v2" (récente)
            val old = l.optJSONObject("effects")
            val new = l.optJSONObject("effects_v2")
            val values = old?.optJSONArray("effect_values") ?: old?.optJSONArray("status_values")
                ?: new?.optJSONObject("action")?.optJSONArray("effect_values") ?: continue
            val list = (0 until values.length()).map { values.getString(it) }.filter { it != "no_effect" }
            if (list.isEmpty()) continue
            val current = old?.optString("status")?.ifBlank { null }
                ?: new?.optJSONObject("status")?.optString("effect")?.ifBlank { null } ?: "no_effect"
            fx[v1] = LampFx(l.getString("id"), list, current, v2 = old == null)
        }
        // ---- pièces : identifiant v2, et à quelle pièce appartient chaque appareil
        val roomRid = HashMap<String, String>()
        val roomLights = HashMap<String, List<Triple<String, Boolean, Boolean>>>()
        val deviceRoom = HashMap<String, String>()   // identifiant d'appareil → numéro v1 de sa pièce
        for (r in v2List("room")) {
            val v1 = r.optString("id_v1").removePrefix("/groups/")
            if (v1.isBlank()) continue
            roomRid[v1] = r.getString("id")
            val kids = r.optJSONArray("children") ?: JSONArray()
            val lights = ArrayList<Triple<String, Boolean, Boolean>>()
            for (i in 0 until kids.length()) {
                val dev = kids.getJSONObject(i).optString("rid")
                deviceRoom[dev] = v1
                lightsOfDevice[dev]?.let { lights.addAll(it) }
            }
            roomLights[v1] = lights
        }
        // ---- scènes : identifiant v2 et couleurs (celles de ses lampes, sinon celles de sa palette)
        val sceneExtra = HashMap<String, Pair<String, List<Int>>>()
        for (sc in v2List("scene")) {
            val v1 = sc.optString("id_v1").removePrefix("/scenes/")
            if (v1.isBlank()) continue
            val colors = ArrayList<Int>()
            val acts = sc.optJSONArray("actions") ?: JSONArray()
            for (i in 0 until acts.length()) actionColor(acts.getJSONObject(i).optJSONObject("action"))?.let { colors.add(it) }
            if (colors.isEmpty()) {
                val pal = sc.optJSONObject("palette")
                val pc = pal?.optJSONArray("color") ?: JSONArray()
                for (i in 0 until pc.length()) actionColor(pc.getJSONObject(i))?.let { colors.add(it) }
                val pt = pal?.optJSONArray("color_temperature") ?: JSONArray()
                for (i in 0 until pt.length()) actionColor(pt.getJSONObject(i))?.let { colors.add(it) }
            }
            sceneExtra[v1] = sc.getString("id") to colors.distinct().take(6)
        }
        // ---- accessoires : les appareils qui ont un bouton, une molette ou un détecteur, mais pas de lampe
        val battery = HashMap<String, Int>()
        for (pw in v2List("device_power")) {
            val owner = pw.optJSONObject("owner")?.optString("rid") ?: continue
            val level = pw.optJSONObject("power_state")?.optInt("battery_level", -1) ?: -1
            if (level >= 0) battery[owner] = level
        }
        val lastUsed = HashMap<String, String>()
        for (b in v2List("button")) {
            val owner = b.optJSONObject("owner")?.optString("rid") ?: continue
            val t = b.optJSONObject("button")?.optJSONObject("button_report")?.optString("updated")?.ifBlank { null } ?: continue
            if (t > (lastUsed[owner] ?: "")) lastUsed[owner] = t   // les dates ISO se comparent comme du texte
        }
        val accessories = ArrayList<Accessory>()
        for (dv in v2List("device")) {
            val sv = dv.optJSONArray("services") ?: JSONArray()
            val types = (0 until sv.length()).map { sv.getJSONObject(it).optString("rtype") }
            if ("light" in types || "bridge" in types) continue
            if (types.none { it == "button" || it == "relative_rotary" || it == "motion" || it == "contact" }) continue
            val id = dv.getString("id")
            accessories.add(Accessory(
                id, dv.optJSONObject("metadata")?.optString("name")?.ifBlank { null } ?: "Accessoire",
                dv.optJSONObject("product_data")?.optString("product_name") ?: "", battery[id], deviceRoom[id], lastUsed[id],
                sensorId = dv.optString("id_v1").removePrefix("/sensors/").ifBlank { null }, buttons = types.count { it == "button" },
            ))
        }
        return V2Info(lightRid, roomRid, fx, sceneExtra, accessories.sortedBy { it.name.lowercase() }, roomLights)
    }

    fun renameScene(id: String, name: String) = checked(call("PUT", "/api/$user/scenes/$id", JSONObject().put("name", name)))

    /** Supprime une scène du pont. */
    fun deleteScene(id: String) = checked(call("DELETE", "/api/$user/scenes/$id"))

    /**
     * Range un accessoire dans une pièce : une pièce v2 liste ses appareils dans "children".
     * On le retire de son ancienne pièce (s'il en avait une), puis on l'ajoute à la nouvelle.
     */
    fun moveAccessory(deviceRid: String, fromRoomRid: String?, toRoomRid: String) {
        fun children(room: String): JSONArray =
            JSONObject(callV2("GET", "/clip/v2/resource/room/$room")).optJSONArray("data")?.optJSONObject(0)?.optJSONArray("children") ?: JSONArray()
        fun put(room: String, kids: List<JSONObject>) =
            callV2("PUT", "/clip/v2/resource/room/$room", JSONObject().put("children", JSONArray(kids)))
        fun list(a: JSONArray) = (0 until a.length()).map { a.getJSONObject(it) }
        val target = list(children(toRoomRid))
        if (target.none { it.optString("rid") == deviceRid }) {
            put(toRoomRid, target + JSONObject().put("rid", deviceRid).put("rtype", "device"))
        }
        if (fromRoomRid != null && fromRoomRid != toRoomRid) {
            try { put(fromRoomRid, list(children(fromRoomRid)).filter { it.optString("rid") != deviceRid }) } catch (e: Exception) { }
        }
    }

    // ------------------------------------------------------------ boutons d'un interrupteur variateur

    /*
     * Le pont exécute des "règles" (rules) : « quand tel bouton de tel interrupteur est pressé, envoie tel ordre ».
     * Un interrupteur variateur Hue signale ses boutons par un code :
     *   bouton I (marche) 1002 = relâché ; ☀+ 2000 = appuyé, 2001 = maintenu ; ☀− 3000 / 3001 ; bouton O (arrêt) 4002 = relâché.
     * Nos règles s'appellent « HM<capteur>:… » pour qu'on les retrouve et qu'on les enlève proprement.
     */

    private fun ruleIds(sensorId: String): List<String> {
        val all = getObject("/api/$user/rules")
        return all.keys().asSequence().filter { all.optJSONObject(it)?.optString("name")?.startsWith("HM$sensorId:") == true }.toList()
    }

    private fun rule(sensorId: String, tag: String, code: Int, group: String, body: JSONObject): JSONObject = JSONObject()
        .put("name", "HM$sensorId:$tag")
        .put("conditions", JSONArray()
            .put(JSONObject().put("address", "/sensors/$sensorId/state/buttonevent").put("operator", "eq").put("value", code.toString()))
            // "dx" = seulement au moment où l'état vient de changer (sinon la règle se redéclencherait toute seule)
            .put(JSONObject().put("address", "/sensors/$sensorId/state/lastupdated").put("operator", "dx")))
        .put("actions", JSONArray().put(JSONObject().put("address", "/groups/$group/action").put("method", "PUT").put("body", body)))

    /**
     * Prend la main sur un interrupteur : met en pause son réglage de l'appli Philips Hue (réversible),
     * puis installe nos règles. Renvoie les réglages Philips mis en pause, à garder pour pouvoir les réactiver.
     */
    fun applySwitch(a: Accessory, cfg: SwitchConfig): List<String> {
        val sensor = a.sensorId ?: throw IllegalStateException("cet accessoire n'a pas de boutons programmables")
        // 1) le réglage fait dans l'appli Philips Hue : on le met en pause (sinon les deux répondraient au même appui)
        val paused = ArrayList(cfg.behaviors)
        try {
            for (b in v2List("behavior_instance")) {
                if (b.optBoolean("enabled") && b.toString().contains(a.rid)) {
                    callV2("PUT", "/clip/v2/resource/behavior_instance/${b.getString("id")}", JSONObject().put("enabled", false))
                    if (b.getString("id") !in paused) paused.add(b.getString("id"))
                }
            }
        } catch (e: Exception) { }
        // 2) nos anciennes règles pour cet interrupteur, puis les nouvelles
        for (id in ruleIds(sensor)) try { call("DELETE", "/api/$user/rules/$id") } catch (e: Exception) { }
        fun action(what: String, fallback: JSONObject): JSONObject = when {
            what.startsWith("scene:") -> JSONObject().put("scene", what.removePrefix("scene:"))
            what == "cream" -> JSONObject().put("on", true).put("ct", 400).put("bri", 120)
            else -> fallback
        }
        val rules = listOf(
            rule(sensor, "on", 1002, cfg.group, action(cfg.onAction, JSONObject().put("on", true))),
            rule(sensor, "up", 2000, cfg.group, JSONObject().put("bri_inc", 30).put("transitiontime", 9)),
            rule(sensor, "uph", 2001, cfg.group, JSONObject().put("bri_inc", 56).put("transitiontime", 9)),
            rule(sensor, "dn", 3000, cfg.group, JSONObject().put("bri_inc", -30).put("transitiontime", 9)),
            rule(sensor, "dnh", 3001, cfg.group, JSONObject().put("bri_inc", -56).put("transitiontime", 9)),
            rule(sensor, "off", 4002, cfg.group, action(cfg.offAction, JSONObject().put("on", false))),
        )
        for (r in rules) {
            val first = JSONArray(call("POST", "/api/$user/rules", r)).optJSONObject(0)
            first?.optJSONObject("error")?.let { throw IllegalStateException(it.optString("description", "règle refusée")) }
        }
        return paused
    }

    /** Rend la main à l'appli Philips Hue : retire nos règles et réactive ses réglages mis en pause. */
    fun releaseSwitch(a: Accessory, behaviors: List<String>) {
        a.sensorId?.let { s -> for (id in ruleIds(s)) try { call("DELETE", "/api/$user/rules/$id") } catch (e: Exception) { } }
        for (b in behaviors) try {
            callV2("PUT", "/clip/v2/resource/behavior_instance/$b", JSONObject().put("enabled", true))
        } catch (e: Exception) { }
    }

    fun renameAccessory(rid: String, name: String) {
        callV2("PUT", "/clip/v2/resource/device/$rid", JSONObject().put("metadata", JSONObject().put("name", name)))
    }

    /** Joue une scène du pont : figée, ou "animée" (le pont fait alors varier lentement ses couleurs entre les lampes). */
    fun recallSceneV2(rid: String, dynamic: Boolean) {
        callV2("PUT", "/clip/v2/resource/scene/$rid",
            JSONObject().put("recall", JSONObject().put("action", if (dynamic) "dynamic_palette" else "active")))
    }

    /**
     * Change la vitesse d'une scène animée. Le pont n'applique la nouvelle vitesse à une animation déjà
     * lancée que si on la relance : on enregistre donc la vitesse, puis on rappelle la scène en animation.
     */
    fun setSceneSpeed(rid: String, speed: Double) {
        callV2("PUT", "/clip/v2/resource/scene/$rid", JSONObject().put("speed", speed.coerceIn(0.0, 1.0)))
        recallSceneV2(rid, dynamic = true)
    }

    /**
     * Combien de ces lampes le pont anime-t-il vraiment en ce moment ?
     * Chaque lampe v2 indique son état dans "dynamics.status" : "dynamic_palette" = elle suit une scène animée.
     * Sert à vérifier qu'une animation a bien démarré, au lieu de le supposer.
     */
    fun dynamicCount(lightRids: Set<String>): Int =
        v2List("light").count { it.optString("id") in lightRids && it.optJSONObject("dynamics")?.optString("status") == "dynamic_palette" }

    /** Fige une scène animée (les lampes gardent la couleur du moment). */
    fun freezeScene(rid: String) {
        callV2("PUT", "/clip/v2/resource/scene/$rid", JSONObject().put("recall", JSONObject().put("action", "static")))
    }

    /**
     * Crée (ou met à jour) dans le pont LA scène d'animation d'une pièce, puis la lance en animation.
     * L'animation tourne ensuite dans le pont : elle continue téléphone éteint.
     *
     *  - roomRid : identifiant v2 de la pièce ; lights : TOUTES les lampes de la pièce (identifiant v2, fait-elle
     *    de la couleur ?) — le pont refuse la scène si la liste ne correspond pas exactement aux lampes de la pièce
     *  - colors : les couleurs de l'animation (ARGB), 2 à 9 ; bri : luminosité en % ; speed : 0 (lent) … 1 (rapide)
     * Une seule scène par pièce, reconnue à son nom « Animation : … » : on la réécrit au lieu d'en empiler.
     * Renvoie l'identifiant v2 de la scène.
     */
    fun playAnimation(roomRid: String, name: String, lights: List<Triple<String, Boolean, Boolean>>, colors: List<Int>, bri: Int, speed: Double): String {
        val prefix = "Animation : "
        val level = bri.coerceIn(1, 100).toDouble()
        fun xy(c: Int) = Xy.of(c).let { JSONObject().put("xy", JSONObject().put("x", it.first).put("y", it.second)) }
        // Au départ, chaque lampe prend une couleur de la palette, à tour de rôle
        val actions = JSONArray()
        lights.forEachIndexed { i, (rid, color, dimmable) ->
            // Chaque lampe ne reçoit que ce qu'elle sait faire (une prise connectée ne sait qu'allumer)
            val a = JSONObject().put("on", JSONObject().put("on", true))
            if (dimmable) a.put("dimming", JSONObject().put("brightness", level))
            if (color) a.put("color", xy(colors[i % colors.size]))
            actions.put(JSONObject().put("target", JSONObject().put("rid", rid).put("rtype", "light")).put("action", a))
        }
        val palette = JSONObject()
            .put("color", JSONArray(colors.take(9).map { JSONObject().put("color", xy(it)).put("dimming", JSONObject().put("brightness", level)) }))
            .put("dimming", JSONArray()).put("color_temperature", JSONArray()).put("effects", JSONArray())
        val body = JSONObject().put("metadata", JSONObject().put("name", (prefix + name).take(32)))
            .put("actions", actions).put("palette", palette).put("speed", speed).put("auto_dynamic", true)

        val existing = v2List("scene").firstOrNull {
            it.optJSONObject("group")?.optString("rid") == roomRid && it.optJSONObject("metadata")?.optString("name")?.startsWith(prefix) == true
        }?.optString("id")
        val id = if (existing != null) {
            callV2("PUT", "/clip/v2/resource/scene/$existing", body)
            existing
        } else {
            body.put("type", "scene").put("group", JSONObject().put("rid", roomRid).put("rtype", "room"))
            JSONObject(callV2("POST", "/clip/v2/resource/scene", body)).optJSONArray("data")?.optJSONObject(0)?.optString("rid")
                ?.ifBlank { null } ?: throw IOException("le pont n'a pas créé la scène")
        }
        recallSceneV2(id, dynamic = true)
        return id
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
