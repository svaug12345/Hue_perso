package com.svaug.huemusique

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.Base64
import java.util.Collections
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

/**
 * Une couleur pour l'Ambilight : teinte, saturation, luminosité, toutes de 0 à 255 (l'échelle de la TV).
 */
data class TvColor(val hue: Int, val sat: Int, val bri: Int)

/**
 * Discussion avec une TV Philips Android / Google TV, sur le réseau de la maison (jamais par internet).
 * C'est l'API locale de la TV, dite « JointSpace » : du JSON en https sur le port 1926.
 * Elle n'est pas documentée par Philips : ce qu'on en sait vient de projets libres (pylips, ha-philipsjs de Home Assistant).
 *
 * - Association : la TV affiche un code à 4 chiffres, on le renvoie signé ([requestPairing] puis [grantPairing]).
 * - Ensuite, chaque requête est signée avec l'identifiant et la clé obtenus (authentification « Digest »).
 */
class PhilipsTv(val ip: String, private val user: String, private val pass: String, private val port: Int = 1926) {

    /** Ce qu'il faut garder entre la demande d'association et la saisie du code. */
    class Pairing(val ip: String, val deviceId: String, val authKey: String, val timestamp: String)

    companion object {
        private val JSON = "application/json; charset=utf-8".toMediaType()

        /** Clé commune à toutes les TV Philips, publique : elle sert à signer le code lors de l'association. */
        private const val SHARED_KEY = "ZmVay1EQVFOaZhwQ4Kv81ypLAZNczV9sG4KkseXWn1NEk6cXmPKO/MCa9sryslvLCFMnNe4Z4CPXzToowvhHvA=="

        /**
         * Le certificat https de la TV est « maison » : aucun téléphone ne le connaît. On l'accepte,
         * uniquement pour ce client qui ne parle qu'à la TV sur le réseau local (même principe que le pont Hue).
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
                .readTimeout(4, TimeUnit.SECONDS)
                .build()
        }

        private fun device(id: String) = JSONObject()
            .put("device_name", "Hue Musique").put("device_os", "Android").put("type", "native")
            .put("id", id).put("app_id", "com.svaug.huemusique").put("app_name", "Hue Musique")

        /** Étape 1 : demande l'association. La TV (qui doit être allumée) affiche alors un code à 4 chiffres. */
        fun requestPairing(ip: String, port: Int = 1926): Pairing {
            val id = ByteArray(8).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
            val body = JSONObject()
                .put("scope", org.json.JSONArray(listOf("read", "write", "control")))
                .put("access", JSONObject().put("scope", org.json.JSONArray(listOf("read", "write", "control"))))
                .put("device", device(id))
            val req = Request.Builder().url("https://$ip:$port/6/pair/request").post(body.toString().toRequestBody(JSON)).build()
            client.newCall(req).execute().use { r ->
                val txt = r.body?.string() ?: ""
                val j = runCatching { JSONObject(txt) }.getOrNull() ?: throw IOException("la TV répond ${r.code}")
                if (j.optString("error_id") != "SUCCESS") throw IOException(j.optString("error_text").ifBlank { j.optString("error_id") })
                return Pairing(ip, id, j.getString("auth_key"), j.get("timestamp").toString())
            }
        }

        /** Étape 2 : renvoie le code lu sur la TV. En cas de succès, donne la TV prête à l'emploi. */
        fun grantPairing(p: Pairing, pin: String, port: Int = 1926): PhilipsTv {
            // Signature = HMAC-SHA1(clé commune, heure donnée par la TV + code)
            val mac = Mac.getInstance("HmacSHA1")
            mac.init(SecretKeySpec(Base64.getDecoder().decode(SHARED_KEY), "HmacSHA1"))
            val sign = Base64.getEncoder().encodeToString(mac.doFinal((p.timestamp + pin).toByteArray()))
            val body = JSONObject()
                .put("auth", JSONObject().put("auth_appId", "1").put("auth_AppId", "1")
                    .put("auth_timestamp", p.timestamp.toLongOrNull() ?: p.timestamp)
                    .put("auth_signature", sign).put("pin", pin))
                .put("device", device(p.deviceId))
            val tv = PhilipsTv(p.ip, p.deviceId, p.authKey, port)
            val j = tv.call("POST", "pair/grant", body) ?: throw IOException("la TV n'a pas répondu")
            if (j.optString("error_id") != "SUCCESS") throw IOException(j.optString("error_text").ifBlank { "code refusé" })
            return tv
        }

        /**
         * Cherche les TV sur le Wi-Fi : on essaie d'ouvrir le port 1926 sur chaque adresse du réseau (x.y.z.1 à .254).
         * Les essais se font 64 par 64, donc la recherche dure environ 2 secondes. La TV doit être allumée.
         */
        fun discover(): List<String> {
            val mine = Collections.list(NetworkInterface.getNetworkInterfaces())
                // Ni la 4G/5G (rmnet), ni un VPN (tun) : seulement le réseau de la maison
                .filter { it.isUp && !it.isLoopback && !it.name.startsWith("rmnet") && !it.name.startsWith("tun") }
                .flatMap { Collections.list(it.inetAddresses) }
                .filterIsInstance<Inet4Address>().filter { it.isSiteLocalAddress }.mapNotNull { it.hostAddress }
            val found = Collections.synchronizedList(ArrayList<String>())
            val pool = Executors.newFixedThreadPool(64)
            for (base in mine.map { it.substringBeforeLast('.') }.distinct()) for (i in 1..254) pool.execute {
                val ip = "$base.$i"
                try { Socket().use { it.connect(InetSocketAddress(ip, 1926), 500) }; found.add(ip) } catch (e: Exception) { }
            }
            pool.shutdown()
            pool.awaitTermination(10, TimeUnit.SECONDS)
            return found.sorted()
        }

        private fun md5(s: String) =
            MessageDigest.getInstance("MD5").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
    }

    val userName get() = user
    val key get() = pass

    // ---- Authentification Digest : la TV pose une question (« nonce »), on la garde pour ne pas refaire l'aller-retour
    private var realm = ""
    private var nonce: String? = null
    private var opaque: String? = null
    private var qop = false
    private var count = 0

    private fun authHeader(method: String, uri: String): String? {
        val n = nonce ?: return null
        val ha1 = md5("$user:$realm:$pass")
        val ha2 = md5("$method:$uri")
        val op = opaque?.let { ", opaque=\"$it\"" } ?: ""
        if (!qop) return "Digest username=\"$user\", realm=\"$realm\", nonce=\"$n\", uri=\"$uri\", response=\"${md5("$ha1:$n:$ha2")}\"$op"
        val nc = "%08x".format(++count)
        val cn = "%08x".format(SecureRandom().nextInt())
        val resp = md5("$ha1:$n:$nc:$cn:auth:$ha2")
        return "Digest username=\"$user\", realm=\"$realm\", nonce=\"$n\", uri=\"$uri\", qop=auth, nc=$nc, cnonce=\"$cn\", response=\"$resp\"$op"
    }

    private fun readChallenge(h: String) {
        fun field(k: String) = Regex("\\b$k=\"?([^\",]+)\"?", RegexOption.IGNORE_CASE).find(h)?.groupValues?.get(1)
        realm = field("realm") ?: ""
        nonce = field("nonce")
        opaque = field("opaque")
        qop = field("qop") != null
        count = 0
    }

    /**
     * Envoie une requête. Renvoie le JSON de la réponse ({} si elle est vide, ce qui est normal),
     * ou null si la TV ne connaît pas cette adresse (erreur 404). Lève une IOException si elle ne répond pas ou refuse.
     */
    @Synchronized
    fun call(method: String, path: String, body: JSONObject? = null): JSONObject? {
        val uri = "/6/$path"
        for (attempt in 0..1) {
            val b = Request.Builder().url("https://$ip:$port$uri").method(method, body?.toString()?.toRequestBody(JSON))
            authHeader(method, uri)?.let { b.header("Authorization", it) }
            client.newCall(b.build()).execute().use { r ->
                val txt = r.body?.string() ?: ""
                if (r.code == 401) {
                    val ch = r.headers("WWW-Authenticate").firstOrNull { it.startsWith("Digest", true) }
                    if (attempt == 1 || ch == null) throw IOException("accès refusé, refais l'association")
                    readChallenge(ch)
                } else {
                    if (r.code == 404) return null
                    if (!r.isSuccessful) throw IOException("la TV répond ${r.code}")
                    return runCatching { JSONObject(txt) }.getOrDefault(JSONObject())
                }
            }
        }
        throw IOException("accès refusé")
    }

    /** « On », « Standby », « StandbyKeep » (veille, encore joignable)… ou null si la TV ne sait pas le dire. */
    fun powerState(): String? = call("GET", "powerstate")?.optString("powerstate")?.ifBlank { null }

    /** Le réglage d'Ambilight en cours (null si la TV ne le donne pas, ce qui est le cas en veille). */
    fun ambilightConfig(): JSONObject? = call("GET", "ambilight/currentconfiguration")?.takeIf { it.has("styleName") }

    fun setAmbilightConfig(c: JSONObject) { need("ambilight/currentconfiguration", c) }

    /**
     * UNE couleur pour tout le tour de la TV. C'est la seule commande qui éclaire aussi TV EN VEILLE :
     * les couleurs « directes » de [setSides] y sont acceptées mais les LED restent noires (mesuré sur une OLED708).
     */
    fun setColor(c: TvColor) {
        val zero = JSONObject().put("hue", 0).put("saturation", 0).put("brightness", 0)
        setAmbilightConfig(JSONObject()
            .put("styleName", "FOLLOW_COLOR").put("isExpert", true).put("speed", 2)
            .put("colorSettings", JSONObject()
                .put("algorithm", "MANUAL_HUE")
                .put("color", JSONObject().put("hue", c.hue).put("saturation", c.sat).put("brightness", c.bri))
                .put("colorDelta", zero)))
    }

    /** TV ALLUMÉE : une couleur par côté (couleurs d'écran ARGB), à utiliser après setMode("manual"). */
    fun setSides(left: Int, top: Int, right: Int, bottom: Int) {
        fun rgb(c: Int) = JSONObject().put("r", c shr 16 and 255).put("g", c shr 8 and 255).put("b", c and 255)
        need("ambilight/cached", JSONObject().put("layer1", JSONObject()
            .put("left", rgb(left)).put("top", rgb(top)).put("right", rgb(right)).put("bottom", rgb(bottom))))
    }

    /** « manual » = on fournit les couleurs ; « internal » = la TV reprend la main. */
    fun setMode(mode: String) { need("ambilight/mode", JSONObject().put("current", mode)) }

    fun ambilightOff() = setAmbilightConfig(JSONObject().put("styleName", "OFF").put("isExpert", false))

    /** Comme [call], mais une adresse inconnue de la TV est une erreur. */
    private fun need(path: String, body: JSONObject) {
        call("POST", path, body) ?: throw IOException("cette TV ne connaît pas la commande $path")
    }
}
