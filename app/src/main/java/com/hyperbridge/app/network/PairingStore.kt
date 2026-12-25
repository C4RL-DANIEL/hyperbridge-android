package com.hyperbridge.app.network

import android.content.Context
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom

data class PairedPeer(
    val fingerprint: String,
    val displayName: String,
    val lastSeenIp: String
)

/**
 * Trust-On-First-Use (TOFU) peer pairing store that replaces OEM/OWE trust
 * with a local fingerprint + 6-digit SAS verification code in app preferences.
 */
class PairingStore(context: Context) {

    private val prefs = context.getSharedPreferences("hyperbridge_pairing", Context.MODE_PRIVATE)

    fun generateSasCode(localId: String, remoteFingerprint: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("$localId:$remoteFingerprint".toByteArray(StandardCharsets.UTF_8))
        val value = ((digest[0].toInt() and 0xFF) shl 16) or
            ((digest[1].toInt() and 0xFF) shl 8) or
            (digest[2].toInt() and 0xFF)
        return String.format("%06d", value % 1_000_000)
    }

    fun newSessionNonce(): String {
        val bytes = ByteArray(16)
        SecureRandom().nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }

    fun pinPeer(peer: PairedPeer) {
        prefs.edit()
            .putString("peer_${peer.fingerprint}", "${peer.displayName}|${peer.lastSeenIp}")
            .apply()
    }

    fun unpinPeer(fingerprint: String) {
        prefs.edit()
            .remove("peer_$fingerprint")
            .apply()
    }

    fun isPinned(fingerprint: String): Boolean =
        prefs.contains("peer_$fingerprint")

    fun getPinnedPeers(): List<PairedPeer> =
        prefs.all.entries
            .filter { it.key.startsWith("peer_") }
            .mapNotNull { (key, raw) ->
                val parts = (raw as? String)?.split("|") ?: return@mapNotNull null
                if (parts.size < 2) return@mapNotNull null
                PairedPeer(
                    fingerprint = key.removePrefix("peer_"),
                    displayName = parts[0],
                    lastSeenIp = parts[1]
                )
            }
}
