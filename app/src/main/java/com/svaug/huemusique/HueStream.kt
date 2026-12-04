package com.svaug.huemusique

import org.bouncycastle.tls.BasicTlsPSKIdentity
import org.bouncycastle.tls.CipherSuite
import org.bouncycastle.tls.DTLSClientProtocol
import org.bouncycastle.tls.DTLSTransport
import org.bouncycastle.tls.PSKTlsClient
import org.bouncycastle.tls.ProtocolVersion
import org.bouncycastle.tls.UDPTransport
import org.bouncycastle.tls.crypto.impl.bc.BcTlsCrypto
import java.net.DatagramSocket
import java.net.InetSocketAddress
import java.security.SecureRandom

/**
 * Mode fluide = l'API "Entertainment" de Hue (celle de Hue Sync) :
 * au lieu d'envoyer ~10 ordres par seconde, on envoie un flux de 50 images par seconde
 * avec la couleur de chaque lampe. C'est ce qui permet un vrai stroboscope.
 *
 * Le flux passe en UDP sur le port 2100, chiffré en DTLS 1.2 avec une clé partagée (PSK) :
 *  - identité = le "username" obtenu à l'association
 *  - clé      = la "clientkey" (32 caractères hexadécimaux) obtenue à l'association
 * Android ne sait pas faire de DTLS tout seul : on utilise la bibliothèque Bouncy Castle.
 */
class HueStream(
    private val ip: String,
    private val user: String,
    private val clientKey: String,
    private val areaId: String,
    /** Numéros de canaux, dans l'ordre où on fournit les couleurs. */
    val channels: List<Int>,
) {
    private var socket: DatagramSocket? = null
    private var dtls: DTLSTransport? = null
    private var seq = 0

    /** Poignée de main DTLS avec le pont (la zone doit déjà être démarrée en streaming). */
    fun connect() {
        // "a1b2…" → octets
        val psk = ByteArray(clientKey.length / 2) { clientKey.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
        val client = object : PSKTlsClient(BcTlsCrypto(SecureRandom()), BasicTlsPSKIdentity(user.toByteArray(), psk)) {
            // Le pont n'accepte que DTLS 1.2 et cette suite de chiffrement
            override fun getSupportedVersions(): Array<ProtocolVersion> = ProtocolVersion.DTLSv12.only()
            override fun getSupportedCipherSuites(): IntArray = intArrayOf(CipherSuite.TLS_PSK_WITH_AES_128_GCM_SHA256)
            // Abandon au bout de 6 s si le pont ne répond pas
            override fun getHandshakeTimeoutMillis(): Int = 6000
        }
        val s = DatagramSocket()
        s.connect(InetSocketAddress(ip, 2100))
        socket = s
        dtls = DTLSClientProtocol().connect(client, UDPTransport(s, 1400))
    }

    /**
     * Envoie une image : rgb = r, g, b (0 à 65535) pour chaque canal, dans l'ordre de [channels].
     * Format "HueStream" version 2 :
     *   "HueStream" (9 octets) · version 2.0 · n° de séquence · 2 octets réservés
     *   · espace de couleur (0 = RGB) · 1 octet réservé · identifiant de la zone (36 caractères)
     *   · puis pour chaque canal : n° de canal + R, G, B sur 16 bits
     */
    fun send(rgb: IntArray) {
        val t = dtls ?: return
        val n = channels.size
        val buf = ByteArray(52 + 7 * n)
        val header = "HueStream".toByteArray(Charsets.US_ASCII)
        System.arraycopy(header, 0, buf, 0, 9)
        buf[9] = 2                     // version majeure
        buf[10] = 0                    // version mineure
        buf[11] = (seq and 0xFF).toByte()
        seq++
        // 12-13 réservés, 14 = 0 (RGB), 15 réservé : déjà à 0
        val id = areaId.toByteArray(Charsets.US_ASCII)
        System.arraycopy(id, 0, buf, 16, minOf(36, id.size))
        for (i in 0 until n) {
            val o = 52 + 7 * i
            buf[o] = channels[i].toByte()
            for (c in 0..2) {
                val v = rgb[i * 3 + c]
                buf[o + 1 + c * 2] = (v shr 8).toByte()   // octet de poids fort
                buf[o + 2 + c * 2] = v.toByte()           // octet de poids faible
            }
        }
        t.send(buf, 0, buf.size)
    }

    fun close() {
        try { dtls?.close() } catch (e: Exception) { }
        try { socket?.close() } catch (e: Exception) { }
        dtls = null
        socket = null
    }
}
