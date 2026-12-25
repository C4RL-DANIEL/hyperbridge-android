package com.hyperbridge.app

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.TabletMac
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.hyperbridge.app.network.BluetoothFallbackScanner
import com.hyperbridge.app.network.DnssdDiscovery
import com.hyperbridge.app.network.LanSyncClient
import com.hyperbridge.app.network.WifiDirectHandshake
import com.hyperbridge.app.service.OverlayHandshakeService
import com.hyperbridge.app.service.RemoteControlAccessibilityService
import com.hyperbridge.app.service.ScreenRelayService
import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.Collections

class MainActivity : ComponentActivity() {

    private val syncPort = 47989
    private val syncClient = LanSyncClient()
    private lateinit var dnssd: DnssdDiscovery
    private lateinit var wifiDirect: WifiDirectHandshake
    private lateinit var btFallback: BluetoothFallbackScanner

    private var discoveryStatus by mutableStateOf("Idle")
    private var cameraGranted by mutableStateOf(false)

    private val projectionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            val intent = Intent(this, ScreenRelayService::class.java).apply {
                putExtra(ScreenRelayService.EXTRA_RESULT_CODE, result.resultCode)
                putExtra(ScreenRelayService.EXTRA_RESULT_DATA, result.data)
            }
            startForegroundServiceSafe(intent)
            Toast.makeText(this, "Home screen+ relay started", Toast.LENGTH_SHORT).show()
        }
    }

    private val startupPermissionsLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        refreshPermissionStates()
    }

    private val cameraPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        cameraGranted = granted
        Toast.makeText(
            this,
            if (granted) "Camera relay permission granted" else "Camera permission denied",
            Toast.LENGTH_SHORT
        ).show()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        dnssd = DnssdDiscovery(this)
        wifiDirect = WifiDirectHandshake(this)
        btFallback = BluetoothFallbackScanner(this)

        refreshPermissionStates()
        requestNeededStartupPermissions()

        syncClient.startListener(syncPort) { incomingText ->
            runOnUiThread {
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("HyperBridge Sync", incomingText))
            }
        }

        setContent {
            HyperBridgeSheet(
                localIp = getLocalIpAddress(),
                discoveryStatus = discoveryStatus,
                overlayGranted = canDrawOverlays(),
                accessibilityEnabled = RemoteControlAccessibilityService.isEnabled(),
                cameraGranted = cameraGranted,
                onRunDiscoveryChain = { peerIp -> runDiscoveryChain(peerIp) },
                onShowOverlayTest = { peerIp -> showOverlayHandshake(peerIp, discoveryStatus) },
                onOpenOverlaySettings = {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                        startActivity(
                            Intent(
                                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                Uri.parse("package:$packageName")
                            )
                        )
                    }
                },
                onOpenAccessibilitySettings = {
                    startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                },
                onRequestCameraRelay = {
                    if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) ==
                        PackageManager.PERMISSION_GRANTED
                    ) {
                        cameraGranted = true
                    } else {
                        cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                    }
                },
                onStartCapture = { requestScreenCapture() },
                onStopCapture = { stopService(Intent(this, ScreenRelayService::class.java)) },
                onSyncClipboard = { peerIp, onDone ->
                    val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    val text = cm.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString() ?: ""
                    syncClient.sendClipboard(peerIp, syncPort, text) { ok ->
                        runOnUiThread { onDone(ok) }
                    }
                },
                onOpenWireless = { startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS)) }
            )
        }
    }

    override fun onResume() {
        super.onResume()
        refreshPermissionStates()
    }

    override fun onDestroy() {
        dnssd.stopDiscovery()
        dnssd.unregisterService()
        btFallback.cancelDiscovery()
        syncClient.stopListener()
        super.onDestroy()
    }

    private fun refreshPermissionStates() {
        cameraGranted = ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
    }

    private fun requestNeededStartupPermissions() {
        val needed = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            needed += Manifest.permission.POST_NOTIFICATIONS
            needed += Manifest.permission.NEARBY_WIFI_DEVICES
            needed += Manifest.permission.BLUETOOTH_SCAN
            needed += Manifest.permission.BLUETOOTH_CONNECT
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            needed += Manifest.permission.BLUETOOTH_SCAN
            needed += Manifest.permission.BLUETOOTH_CONNECT
            needed += Manifest.permission.ACCESS_FINE_LOCATION
        } else {
            needed += Manifest.permission.ACCESS_FINE_LOCATION
        }
        val missing = needed.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isNotEmpty()) {
            startupPermissionsLauncher.launch(missing.toTypedArray())
        }
    }

    private fun runDiscoveryChain(peerIp: String) {
        discoveryStatus = "Scanning DNS-SD..."
        var foundPeer = false
        dnssd.registerService("HyperBridge-${Build.MODEL ?: "Android"}", syncPort)
        dnssd.startDiscovery { peer ->
            foundPeer = true
            runOnUiThread {
                discoveryStatus = "DNS-SD ${peer.host}"
                showOverlayHandshake(peer.host, "DNS-SD")
            }
        }
        wifiDirect.discoverPeers { status ->
            runOnUiThread {
                if (!foundPeer) {
                    discoveryStatus = status
                    if (status.contains("failed")) {
                        val startedBt = btFallback.startDiscovery()
                        discoveryStatus = if (startedBt) "BT Fallback Scan" else "Peer $peerIp"
                        showOverlayHandshake(peerIp, "BT Fallback")
                    }
                }
            }
        }
    }

    private fun showOverlayHandshake(peerIp: String, transport: String) {
        if (!canDrawOverlays()) return
        val intent = Intent(this, OverlayHandshakeService::class.java).apply {
            putExtra(OverlayHandshakeService.EXTRA_PEER_NAME, "Redmi Pad 2 Pro")
            putExtra(OverlayHandshakeService.EXTRA_PEER_IP, peerIp)
            putExtra(OverlayHandshakeService.EXTRA_TRANSPORT, transport)
            putExtra(OverlayHandshakeService.EXTRA_FINGERPRINT, peerIp)
        }
        startForegroundServiceSafe(intent)
    }

    private fun startForegroundServiceSafe(intent: Intent) {
        try {
            ContextCompat.startForegroundService(this, intent)
        } catch (ex: Exception) {
            Toast.makeText(this, "Relay start failed: ${ex.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun canDrawOverlays(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(this)

    private fun requestScreenCapture() {
        val mgr = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        projectionLauncher.launch(mgr.createScreenCaptureIntent())
    }

    private fun getLocalIpAddress(): String {
        return try {
            val interfaces = Collections.list(NetworkInterface.getNetworkInterfaces())
            for (intf in interfaces) {
                if (!intf.isUp || intf.isLoopback) continue
                val addrs = Collections.list(intf.inetAddresses)
                for (addr in addrs) {
                    if (!addr.isLoopbackAddress && addr is Inet4Address) {
                        val host = addr.hostAddress
                        if (!host.isNullOrBlank() && !host.startsWith("127.")) {
                            return host
                        }
                    }
                }
            }
            "0.0.0.0"
        } catch (_: Exception) {
            "0.0.0.0"
        }
    }
}

@Composable
private fun HyperBridgeSheet(
    localIp: String,
    discoveryStatus: String,
    overlayGranted: Boolean,
    accessibilityEnabled: Boolean,
    cameraGranted: Boolean,
    onRunDiscoveryChain: (String) -> Unit,
    onShowOverlayTest: (String) -> Unit,
    onOpenOverlaySettings: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onRequestCameraRelay: () -> Unit,
    onStartCapture: () -> Unit,
    onStopCapture: () -> Unit,
    onSyncClipboard: (String, (Boolean) -> Unit) -> Unit,
    onOpenWireless: () -> Unit
) {
    val canvasBg = Color(0xFF0A0B0D)
    val groupBg = Color(0xFF17181B)
    val divider = Color(0x18FFFFFF)
    val activeBlue = Color(0xFF0A84FF)
    val labelMuted = Color(0xFF9E9EA6)

    var tabIndex by remember { mutableIntStateOf(1) }
    var interconnectivityEnabled by remember { mutableStateOf(true) }
    var homeScreenPlus by remember { mutableStateOf(false) }
    var clipboardSync by remember { mutableStateOf(true) }
    var peerIp by remember { mutableStateOf(if (localIp != "0.0.0.0") localIp else "192.168.1.1") }
    var statusLabel by remember { mutableStateOf("LAN $localIp") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(canvasBg)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(
                    imageVector = Icons.Rounded.ArrowBack,
                    contentDescription = "Back",
                    tint = Color.White,
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable { tabIndex = if (tabIndex == 0) 1 else 0 }
                        .padding(6.dp)
                )
                Text(
                    text = if (tabIndex == 0) "Xiaomi Smart Hub" else "Interconnectivity",
                    color = Color.White,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold
                )
            }
            TextButton(onClick = { tabIndex = if (tabIndex == 0) 1 else 0 }) {
                Text(if (tabIndex == 0) "Settings" else "Hub", color = activeBlue)
            }
        }

        if (tabIndex == 0) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(22.dp))
                    .background(groupBg)
                    .border(1.dp, divider, RoundedCornerShape(22.dp))
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(
                        modifier = Modifier
                            .size(92.dp)
                            .clip(CircleShape)
                            .background(Color(0xFF26292E))
                            .border(1.dp, divider, CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Rounded.TabletMac, contentDescription = null, tint = Color.White, modifier = Modifier.size(40.dp))
                    }
                    Text("Redmi Pad 2 Pro", color = Color.White, fontWeight = FontWeight.Medium)
                    Text(discoveryStatus, color = labelMuted, style = MaterialTheme.typography.bodySmall)
                }
            }

            OutlinedTextField(
                value = peerIp,
                onValueChange = { peerIp = it },
                singleLine = true,
                label = { Text("Peer IPv4") },
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            )
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(22.dp))
                    .background(groupBg)
                    .border(1.dp, divider, RoundedCornerShape(22.dp))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { interconnectivityEnabled = !interconnectivityEnabled }
                        .padding(horizontal = 18.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text("Interconnectivity", color = Color.White, fontWeight = FontWeight.Medium)
                        Text(discoveryStatus, color = labelMuted, style = MaterialTheme.typography.bodySmall)
                    }
                    Switch(
                        checked = interconnectivityEnabled,
                        onCheckedChange = { interconnectivityEnabled = it },
                        colors = SwitchDefaults.colors(checkedTrackColor = activeBlue)
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(22.dp))
                    .background(groupBg)
                    .border(1.dp, divider, RoundedCornerShape(22.dp))
            ) {
                SheetRow("Scan Wi-Fi -> P2P -> BT", discoveryStatus) { onRunDiscoveryChain(peerIp) }
                HorizontalDivider(color = divider, thickness = 1.dp)
                SheetRow("Overlay Handshake", if (overlayGranted) "Ready" else "Settings") {
                    if (overlayGranted) onShowOverlayTest(peerIp) else onOpenOverlaySettings()
                }
                HorizontalDivider(color = divider, thickness = 1.dp)
                SheetRow("Accessibility Control", if (accessibilityEnabled) "On" else "Settings") {
                    onOpenAccessibilitySettings()
                }
                HorizontalDivider(color = divider, thickness = 1.dp)
                SheetRow("Home screen+", if (homeScreenPlus) "On" else "Off") {
                    homeScreenPlus = !homeScreenPlus
                    if (homeScreenPlus) onStartCapture() else onStopCapture()
                }
                HorizontalDivider(color = divider, thickness = 1.dp)
                SheetRow("Clipboard (:47989)", if (clipboardSync) "On" else "Off") {
                    clipboardSync = !clipboardSync
                    if (clipboardSync) {
                        onSyncClipboard(peerIp) { ok ->
                            statusLabel = if (ok) "Sent -> $peerIp" else "Listen :47989"
                        }
                    }
                }
                HorizontalDivider(color = divider, thickness = 1.dp)
                SheetRow("Camera Relay (Optional)", if (cameraGranted) "Granted" else "Request") {
                    onRequestCameraRelay()
                }
                HorizontalDivider(color = divider, thickness = 1.dp)
                SheetRow("Wireless & LAN", statusLabel, onOpenWireless)
            }
        }
    }
}

@Composable
private fun SheetRow(title: String, valueText: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(title, color = Color.White, fontWeight = FontWeight.Medium)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(valueText, color = Color(0xFF9E9EA6), style = MaterialTheme.typography.bodyMedium)
            Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = Color(0xFF7A7A82))
        }
    }
}
