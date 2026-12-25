package com.hyperbridge.app.network

import android.annotation.SuppressLint
import android.content.Context
import android.net.wifi.p2p.WifiP2pConfig
import android.net.wifi.p2p.WifiP2pDevice
import android.net.wifi.p2p.WifiP2pManager

/**
 * Standard Android Wi-Fi Direct (P2P) peer-discovery and connection helper.
 *
 * Note: Third-party apps cannot forge or inject Xiaomi's OEM OWE/HyperConnect
 * trust signatures or account attestation; this class only manages standard
 * Android WifiP2pManager group/peer handshakes for LAN/P2P sockets.
 */
class WifiDirectHandshake(context: Context) {

    private val manager: WifiP2pManager? =
        context.getSystemService(Context.WIFI_P2P_SERVICE) as? WifiP2pManager
    private var channel: WifiP2pManager.Channel? =
        manager?.initialize(context.applicationContext, context.mainLooper, null)

    @SuppressLint("MissingPermission")
    fun discoverPeers(onStatus: (String) -> Unit) {
        val mgr = manager ?: return onStatus("Wi-Fi P2P unavailable")
        val ch = channel ?: return onStatus("Wi-Fi P2P channel not initialized")
        mgr.discoverPeers(ch, object : WifiP2pManager.ActionListener {
            override fun onSuccess() = onStatus("Wi-Fi Direct scan started")
            override fun onFailure(reason: Int) = onStatus("Wi-Fi Direct scan failed ($reason)")
        })
    }

    @SuppressLint("MissingPermission")
    fun connect(device: WifiP2pDevice, onStatus: (String) -> Unit) {
        val mgr = manager ?: return onStatus("Wi-Fi P2P unavailable")
        val ch = channel ?: return onStatus("Wi-Fi P2P channel not initialized")
        val config = WifiP2pConfig().apply {
            deviceAddress = device.deviceAddress
        }
        mgr.connect(ch, config, object : WifiP2pManager.ActionListener {
            override fun onSuccess() = onStatus("Handshaking with ${device.deviceName}")
            override fun onFailure(reason: Int) = onStatus("Handshake failed ($reason)")
        })
    }
}
