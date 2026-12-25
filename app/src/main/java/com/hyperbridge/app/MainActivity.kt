package com.hyperbridge.app

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.net.wifi.WifiManager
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.hyperbridge.app.network.LanSyncClient
import com.hyperbridge.app.service.ScreenRelayService
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private var pendingPort = 47989
    private val syncClient = LanSyncClient()

    private val projectionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            val intent = Intent(this, ScreenRelayService::class.java).apply {
                putExtra(ScreenRelayService.EXTRA_RESULT_CODE, result.resultCode)
                putExtra(ScreenRelayService.EXTRA_RESULT_DATA, result.data)
            }
            startForegroundService(intent)
            Toast.makeText(this, "Home screen+ relay started", Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(this, "Screen capture permission cancelled", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContent {
            InterconnectivityApp(
                localIp = getLocalIpAddress(),
                onStartCapture = { requestScreenCapture() },
                onStopCapture = {
                    stopService(Intent(this, ScreenRelayService::class.java))
                },
                onSyncClipboard = { peerIp, onDone ->
                    val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    val text = cm.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString() ?: ""
                    syncClient.sendClipboard(peerIp, pendingPort, text) { ok ->
                        runOnUiThread {
                            if (!ok && text.isNotEmpty()) {
                                cm.setPrimaryClip(ClipData.newPlainText("HyperBridge", text))
                            }
                            onDone(ok)
                        }
                    }
                },
                onOpenHotspotSettings = {
                    startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS))
                }
            )
        }
    }

    private fun requestScreenCapture() {
        val mgr = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        projectionLauncher.launch(mgr.createScreenCaptureIntent())
    }

    private fun getLocalIpAddress(): String {
        val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        val ip = wm.connectionInfo?.ipAddress ?: 0
        if (ip == 0) return "0.0.0.0"
        return listOf(
            ip and 0xff,
            (ip shr 8) and 0xff,
            (ip shr 16) and 0xff,
            (ip shr 24) and 0xff
        ).joinToString(".")
    }
}

@Composable
fun InterconnectivityApp(
    localIp: String,
    onStartCapture: () -> Unit,
    onStopCapture: () -> Unit,
    onSyncClipboard: (String, (Boolean) -> Unit) -> Unit,
    onOpenHotspotSettings: () -> Unit
) {
    val bg = Color(0xFF0A0C10)
    val card = Color(0xFF151922)
    val border = Color(0xFF262D3D)
    val accent = Color(0xFF38BDF8)
    val muted = Color(0xFF94A3B8)

    var peerIp by remember { mutableStateOf("192.168.1.50") }
    var mirrorActive by remember { mutableStateOf(false) }
    var pinApps by remember { mutableStateOf(false) }
    var clipboardSync by remember { mutableStateOf(true) }
    var networkSync by remember { mutableStateOf(false) }
    var statusMsg by remember { mutableStateOf("Ready on $localIp") }
    val scope = rememberCoroutineScope()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(bg)
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = "Interconnectivity",
            color = Color.White,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.SemiBold
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(card)
                .border(1.dp, border, RoundedCornerShape(24.dp))
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF1E293B)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.Devices, contentDescription = null, tint = accent)
                }
                Column {
                    Text("Cross-Device Link", color = Color.White, fontWeight = FontWeight.SemiBold)
                    Text(statusMsg, color = muted, style = MaterialTheme.typography.bodySmall)
                }
            }
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(if (mirrorActive) Color(0xFF22C55E) else accent)
            )
        }

        OutlinedTextField(
            value = peerIp,
            onValueChange = { peerIp = it },
            label = { Text("Target Device IP (LAN / Hotspot)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            FeatureCard(
                title = "Home screen+",
                subtitle = if (mirrorActive) "Streaming" else "Screen relay",
                icon = Icons.Rounded.CastConnected,
                active = mirrorActive,
                accent = accent,
                card = card,
                border = border,
                muted = muted,
                modifier = Modifier.weight(1f),
                onToggle = {
                    mirrorActive = !mirrorActive
                    if (mirrorActive) {
                        onStartCapture()
                        statusMsg = "Relay active -> $peerIp"
                    } else {
                        onStopCapture()
                        statusMsg = "Relay stopped"
                    }
                }
            )
            FeatureCard(
                title = "App Pinning",
                subtitle = "Floating window",
                icon = Icons.Rounded.PictureInPictureAlt,
                active = pinApps,
                accent = accent,
                card = card,
                border = border,
                muted = muted,
                modifier = Modifier.weight(1f),
                onToggle = {
                    pinApps = !pinApps
                    statusMsg = if (pinApps) "App Pinning armed" else "App Pinning off"
                }
            )
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            FeatureCard(
                title = "Clipboard",
                subtitle = "LAN text sync",
                icon = Icons.Rounded.ContentPasteGo,
                active = clipboardSync,
                accent = accent,
                card = card,
                border = border,
                muted = muted,
                modifier = Modifier.weight(1f),
                onToggle = {
                    clipboardSync = !clipboardSync
                    if (clipboardSync) {
                        onSyncClipboard(peerIp) { ok ->
                            statusMsg = if (ok) "Clipboard sent" else "Clipboard queued locally"
                        }
                    }
                }
            )
            FeatureCard(
                title = "Network Sync",
                subtitle = "Hotspot shortcut",
                icon = Icons.Rounded.WifiTethering,
                active = networkSync,
                accent = accent,
                card = card,
                border = border,
                muted = muted,
                modifier = Modifier.weight(1f),
                onToggle = {
                    networkSync = !networkSync
                    onOpenHotspotSettings()
                }
            )
        }

        Spacer(modifier = Modifier.weight(1f))

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                onClick = {
                    mirrorActive = true
                    onStartCapture()
                    statusMsg = "Relay active -> $peerIp"
                },
                modifier = Modifier.weight(1f)
            ) {
                Text("Start Mirror")
            }
            OutlinedButton(
                onClick = {
                    onSyncClipboard(peerIp) { ok ->
                        statusMsg = if (ok) "Clipboard sent" else "Clipboard queued locally"
                    }
                },
                modifier = Modifier.weight(1f)
            ) {
                Text("Push Clip")
            }
        }
    }
}

@Composable
private fun FeatureCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    active: Boolean,
    accent: Color,
    card: Color,
    border: Color,
    muted: Color,
    modifier: Modifier = Modifier,
    onToggle: () -> Unit
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(22.dp))
            .background(card)
            .border(1.dp, if (active) accent else border, RoundedCornerShape(22.dp))
            .clickable(onClick = onToggle)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, contentDescription = null, tint = if (active) accent else muted)
            Switch(checked = active, onCheckedChange = null)
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, color = Color.White, fontWeight = FontWeight.Medium)
            Text(subtitle, color = muted, style = MaterialTheme.typography.bodySmall)
        }
    }
}
