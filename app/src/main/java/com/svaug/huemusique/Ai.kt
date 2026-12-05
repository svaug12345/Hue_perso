package com.svaug.huemusique

import android.content.Context
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Ce que l'IA propose de changer. null = on ne touche pas à ce réglage.
 * brightness = [min, max] en % ; tempoMul = -1 (½), 0 (normal), 1 (×2).
 */
data class AiResult(
    val message: String,
    val palette: Palette?,
    val mode: Mode?,
    val brightness: Pair<Int, Int>?,
    val sensitivity: Int?,
    val tempoMul: Int?,
)

/**
 * Les fonctions IA (API Claude, avec la clé personnelle saisie dans l'appli) :
 *  - ambiance à la demande, au clavier ou à la voix (« soirée tropicale », « plus calme », « strobo ! »)
 * L'analyse du son, elle, reste 100 % sur le téléphone (une IA en ligne serait trop lente).
 */
object Ai {

    /** Petit modèle rapide et peu cher : largement suffisant pour choisir des couleurs. */
    private const val MODEL = "claude-haiku-5-5"

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    fun key(ctx: Context): String =
        ctx.getSharedPreferences("hue", Context.MODE_PRIVATE).getString("claudeKey", "") ?: ""

    /** Envoie un message à Claude, renvoie le texte de sa réponse. À appeler HORS du fil principal. */
    private fun ask(key: String, prompt: String): String {
        val body = JSONObject()
            .put("model", MODEL)
            .put("max_tokens", 600)
            .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", prompt)))
        val req = Request.Builder()
            .url("https://api.anthropic.com/v1/messages")
            .header("x-api-key", key)
            .header("anthropic-version", "2023-06-01")
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()
        client.newCall(req).execute().use { r ->
            val txt = r.body?.string().orEmpty()
            if (!r.isSuccessful) {
                val msg = runCatching { JSONObject(txt).getJSONObject("error").getString("message") }
                    .getOrDefault("erreur ${r.code}")
                throw IOException("IA : $msg")
            }
            val content = JSONObject(txt).getJSONArray("content")
            return (0 until content.length()).map { content.getJSONObject(it) }
                .filter { it.optString("type") == "text" }
                .joinToString("") { it.getString("text") }
        }
    }

    /** Description des effets et du format de réponse attendu, commune aux deux usages. */
    private val RULES = """
        Effets possibles :
        - PULSE : changement de couleur + flash à chaque battement
        - RAINBOW : les couleurs de la palette défilent en fondu
        - AMBIANCE : transitions lentes et douces (dîner, détente)
        - STROBE : flashs blancs très rapides (fête intense)
        - EXPLOSION : calme puis explosion de couleurs au "drop"
        Réponds UNIQUEMENT avec un objet JSON, sans aucun texte autour :
        {"message": "phrase courte et sympa en français, 12 mots max",
         "palette": {"name": "nom court (2-3 mots)", "colors": [[teinte 0-360, saturation 0-100], ...]} ou null,
         "mode": "PULSE" | "RAINBOW" | "AMBIANCE" | "STROBE" | "EXPLOSION" ou null,
         "brightness": [min %, max %] ou null,
         "sensitivity": 0-100 ou null,
         "tempo": "half" | "normal" | "double" ou null}
        La palette compte 3 à 8 couleurs, dans l'ordre où elles s'enchaînent.
        Mets null pour tout ce qui ne doit pas changer.
    """.trimIndent()

    /** Demande libre de l'utilisateur (ambiance, ordre…), avec l'état actuel pour qu'elle puisse ajuster. */
    /**
     * Invente les couleurs d'une animation lumineuse d'ambiance (« ambiance Noël », « aurore boréale »…)
     * pour une pièce de la maison. Renvoie la palette et une phrase de confirmation.
     */
    fun animation(key: String, text: String): AiResult = parse(ask(key, """
        Tu choisis les couleurs d'une animation lumineuse douce pour des ampoules Philips Hue dans une pièce de la maison :
        les lampes passeront lentement d'une couleur à l'autre. Demande de l'utilisateur : « $text »
        Réponds UNIQUEMENT par un objet JSON, sans texte autour :
        {"message": "une phrase courte en français", "palette": {"name": "nom court (2 mots max)", "colors": [[teinte 0-360, saturation 0-100], …]}}
        Donne 4 à 6 couleurs harmonieuses qui évoquent la demande. Pour une ambiance calme, garde des teintes voisines.
    """.trimIndent()))

    fun request(key: String, text: String, state: String): AiResult = parse(ask(key, """
        Tu pilotes une appli qui synchronise des ampoules Philips Hue avec la musique.
        Réglages actuels : $state
        Demande de l'utilisateur : « $text »
        Ne change que ce que la demande implique (ex. « plus calme » : effet et luminosité, pas forcément la palette).
        $RULES
    """.trimIndent()))

    /** Lecture du JSON renvoyé par l'IA (on tolère un éventuel texte autour). */
    private fun parse(txt: String): AiResult {
        val start = txt.indexOf('{')
        val end = txt.lastIndexOf('}')
        if (start < 0 || end <= start) throw IOException("IA : réponse incompréhensible")
        val j = JSONObject(txt.substring(start, end + 1))

        val palette = j.optJSONObject("palette")?.let { p ->
            val cols = p.optJSONArray("colors") ?: return@let null
            val hues = ArrayList<Int>()
            val sats = ArrayList<Int>()
            for (i in 0 until cols.length()) {
                val c = cols.optJSONArray(i) ?: continue
                hues.add(((c.optDouble(0, 0.0) % 360 + 360) % 360).toInt())
                // saturation 0-100 → échelle Hue 0-254
                sats.add((c.optDouble(1, 100.0).coerceIn(0.0, 100.0) * 2.54).toInt())
            }
            if (hues.isEmpty()) null
            else Palette("✨ " + p.optString("name", "IA"), hues.toIntArray(), sats.toIntArray())
        }
        val mode = Mode.values().firstOrNull { it.name == j.optString("mode") }
        val bri = j.optJSONArray("brightness")?.let {
            if (it.length() < 2) null
            else it.optInt(0).coerceIn(0, 100) to it.optInt(1).coerceIn(0, 100)
        }
        val sens = if (j.isNull("sensitivity") || !j.has("sensitivity")) null else j.optInt("sensitivity").coerceIn(0, 100)
        val tempo = when (j.optString("tempo")) { "half" -> -1; "normal" -> 0; "double" -> 1; else -> null }
        return AiResult(j.optString("message", "C'est fait !"), palette, mode, bri, sens, tempo)
    }

    // ------------------------------------------------------------ palette IA enregistrée

    /** La dernière palette proposée par l'IA est gardée dans les préférences (numéro -1). */
    fun savePalette(ctx: Context, p: Palette) {
        val j = JSONObject().put("name", p.name)
            .put("hues", JSONArray(p.hues.toList())).put("sats", JSONArray(p.sats.toList()))
        ctx.getSharedPreferences("hue", Context.MODE_PRIVATE).edit()
            .putString("aiPalette", j.toString()).putInt("palette", -1).apply()
    }

    fun loadPalette(ctx: Context): Palette? {
        val s = ctx.getSharedPreferences("hue", Context.MODE_PRIVATE).getString("aiPalette", null) ?: return null
        return runCatching {
            val j = JSONObject(s)
            val h = j.getJSONArray("hues")
            val sa = j.getJSONArray("sats")
            Palette(j.getString("name"),
                IntArray(h.length()) { h.getInt(it) },
                IntArray(sa.length()) { sa.getInt(it) })
        }.getOrNull()
    }

    /**
     * Applique un résultat de l'IA au moteur ET l'enregistre (pour que l'écran l'affiche).
     * keepMode = true en enchaînement auto : on laisse l'appli choisir l'effet.
     */
    fun apply(ctx: Context, r: AiResult) {
        val prefs = ctx.getSharedPreferences("hue", Context.MODE_PRIVATE)
        val e = prefs.edit()
        r.palette?.let { savePalette(ctx, it); ShowEngine.palette = it }
        if (r.mode != null && !ShowEngine.autoChain) { ShowEngine.mode = r.mode; e.putString("mode", r.mode.name) }
        r.brightness?.let { (lo, hi) ->
            val a = minOf(lo, hi); val b = maxOf(lo, hi)
            ShowEngine.minBri = 1 + a * 253 / 100
            ShowEngine.maxBri = 1 + b * 253 / 100
            e.putInt("min", a).putInt("bri", b)
        }
        r.sensitivity?.let { ShowEngine.sensitivity = it / 100f; e.putInt("sens", it) }
        r.tempoMul?.let { ShowEngine.tempoMul = it; e.putInt("tempoMul", it) }
        e.apply()
    }

}
