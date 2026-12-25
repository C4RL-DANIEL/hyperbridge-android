package com.hyperbridge.app.network

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.Context

data class BluetoothPeer(
    val name: String,
    val address: String
)

/**
 * Last-resort Bluetooth discovery fallback when DNS-SD and Wi-Fi Direct
 * find no peer on the local network.
 */
class BluetoothFallbackScanner(context: Context) {

    private val adapter: BluetoothAdapter? =
        (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter

    fun isAvailable(): Boolean = adapter != null

    fun isEnabled(): Boolean = adapter?.isEnabled == true

    @SuppressLint("MissingPermission")
    fun bondedPeers(): List<BluetoothPeer> {
        val bt = adapter ?: return emptyList()
        return try {
            bt.bondedDevices.orEmpty().map { device: BluetoothDevice ->
                BluetoothPeer(
                    name = device.name ?: "BT Peer",
                    address = device.address
                )
            }
        } catch (_: SecurityException) {
            emptyList()
        }
    }

    @SuppressLint("MissingPermission")
    fun startDiscovery(): Boolean {
        val bt = adapter ?: return false
        if (!bt.isEnabled) return false
        return try {
            if (bt.isDiscovering) bt.cancelDiscovery()
            bt.startDiscovery()
        } catch (_: SecurityException) {
            false
        }
    }

    @SuppressLint("MissingPermission")
    fun cancelDiscovery() {
        try {
            adapter?.cancelDiscovery()
        } catch (_: SecurityException) {
        }
    }
}
