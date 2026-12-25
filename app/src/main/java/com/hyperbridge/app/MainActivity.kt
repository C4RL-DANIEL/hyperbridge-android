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
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.hyperbridge.app.network.LanSyncClient
import com.hyperbridge.app.service.ScreenRelayService

class MainActivity : ComponentActivity() {

    private val syncPort = 47989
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

        syncClient.startListener(syncPort) { incomingText ->
            runOnUiThread {
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("HyperBridge Sync", incomingText))
                Toast.makeText(this, "Synced clipboard from peer", Toast.LENGTH_SHORT).show()
            }
        }

        setContent {
            HyperBridgeSheet(
                localIp = getLocalIpAddress(),
                onStartCapture = { requestScreenCapture() },
                onStopCapture = {
                    stopService(Intent(this, ScreenRelayService::class.java))
                },
                onSyncClipboard = { peerIp, onDone ->
                    val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    val text = cm.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString() ?: ""
                    syncClient.sendClipboard(peerIp, syncPort, text) { ok ->
                        runOnUiThread { onDone(ok) }
                    }
                },
                onOpenWireless = {
                    startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS))
                }
            )
        }
    }

    override fun onDestroy() {
        syncClient.stopListener()
        super.onDestroy()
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
private fun HyperBridgeSheet(
    localIp: String,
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

    var tabIndex by remember { mutableIntStateOf(1) } // 0 = Hub, 1 = Interconnectivity
    var interconnectEnabled by remember { mutableStateOf(true) }
    var homeScreenPlus by remember { mutableStateOf(false) }
    var appsHandoff by remember { mutableStateOf(true) }
    var notificationsSync by remember { mutableStateOf(true) }
    var clipboardSync by remember { mutableStateOf(true) }
    var peerIp by remember { mutableStateOf("192.168.49.8") }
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
            // Compact Hub view: Redmi Pad 2 Pro node + LAN fallback
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(22.dp))
                    .background(groupBg)
                    .border(1.dp, divider, RoundedCornerShape(22.dp))
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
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
                    Text(statusLabel, color = labelMuted, style = MaterialTheme.typography.bodySmall)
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
            // Top illustration banner + master switch matching Xiaomi Settings
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(22.dp))
                    .background(groupBg)
                    .border(1.dp, divider, RoundedCornerShape(22.dp))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DevicesOther,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(36.dp)
                    )
                    Text(
                        text = "LAN discovery & pairing only. Native Smart Hub trust is not available on third-party APKs.",
                        color = labelMuted,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                HorizontalDivider(color = divider, thickness = 1.dp)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { interconnectEnabled = !interconnectEnabled }
                        .padding(horizontal = 18.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Interconnectivity", color = Color.White, fontWeight = FontWeight.Medium)
                    Switch(
                        checked = interconnectEnabled,
                        onCheckedChange = { interconnectEnabled = it },
                        colors = SwitchDefaults.colors(checkedTrackColor = activeBlue)
                    )
                }
            }

            // Grouped rows: Cast / Wireless / Peer IP
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(22.dp))
                    .background(groupBg)
                    .border(1.dp, divider, RoundedCornerShape(22.dp))
            ) {
                SettingsRow(
                    title = "Cast",
                    valueText = statusLabel,
                    onClick = {
                        homeScreenPlus = true
                        onStartCapture()
                        statusLabel = "Relay -> $peerIp"
                    }
                )
                HorizontalDivider(color = divider, thickness = 1.dp)
                SettingsRow(
                    title = "Wireless & LAN",
                    valueText = peerIp,
                    onClick = onOpenWireless
                )
            }

            // Grouped rows: Home screen+ / Apps / Notifications / Clipboard
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(22.dp))
                    .background(groupBg)
                    .border(1.dp, divider, RoundedCornerShape(22.dp))
            ) {
                SettingsRow(
                    title = "Home screen+",
                    subtitle = "Capture your phone screen for LAN relay",
                    valueText = if (homeScreenPlus) "On" else "Off",
                    onClick = {
                        homeScreenPlus = !homeScreenPlus
                        if (homeScreenPlus) {
                            onStartCapture()
                            statusLabel = "Relay -> $peerIp"
                        } else {
                            onStopCapture()
                            statusLabel = "LAN $localIp"
                        }
                    }
                )
                HorizontalDivider(color = divider, thickness = 1.dp)
                SettingsRow(
                    title = "Apps",
                    subtitle = "Local handoff state only",
                    valueText = if (appsHandoff) "On" else "Off",
                    onClick = { appsHandoff = !appsHandoff }
                )
                HorizontalDivider(color = divider, thickness = 1.dp)
                SettingsRow(
                    title = "Notifications",
                    valueText = if (notificationsSync) "On" else "Off",
                    onClick = { notificationsSync = !notificationsSync }
                )
                HorizontalDivider(color = divider, thickness = 1.dp)
                SettingsRow(
                    title = "Clipboard",
                    valueText = if (clipboardSync) "On" else "Off",
                    onClick = {
                        clipboardSync = !clipboardSync
                        if (clipboardSync) {
                            onSyncClipboard(peerIp) { ok ->
                                statusLabel = if (ok) "Sent -> $peerIp" else "Listen :47989"
                            }
                        }
                    }
                )
            }

            // Footer row: Privacy / Peer IP
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(22.dp))
                    .background(groupBg)
                    .border(1.dp, divider, RoundedCornerShape(22.dp))
            ) {
                SettingsRow(
                    title = "Privacy",
                    subtitle = "TOFU fingerprint pairing • $localIp",
                    valueText = "",
                    onClick = { tabIndex = 0 }
                )
            }
        }
    }
}

@Composable
private fun SettingsRow(
    title: String,
    subtitle: String? = null,
    valueText: String,
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.985f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow),
        label = "rowScale"
    )
    val tint by animateColorAsState(
        targetValue = if (pressed) Color(0xFF222429) else Color.Transparent,
        label = "rowTint"
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .background(tint)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(title, color = Color.White, fontWeight = FontWeight.Medium)
            if (subtitle != null) {
                Text(subtitle, color = Color(0xFF9E9EA6), style = MaterialTheme.typography.bodySmall)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (valueText.isNotEmpty()) {
                Text(valueText, color = Color(0xFF9E9EA6), style = MaterialTheme.typography.bodyMedium)
            }
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = Color(0xFF7A7A82)
            )
        }
    }
}
