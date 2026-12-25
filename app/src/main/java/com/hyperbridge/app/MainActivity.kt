package com.hyperbridge.app

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.RenderEffect
import android.graphics.Shader
import android.media.projection.MediaProjectionManager
import android.net.wifi.WifiManager
import android.os.Build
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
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
            InterconnectivityApp(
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
                onOpenHotspotSettings = {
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

private fun Modifier.hyperBlur(radiusPx: Float): Modifier {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || radiusPx <= 0f) return this
    return this.graphicsLayer {
        renderEffect = RenderEffect.createBlurEffect(
            radiusPx,
            radiusPx,
            Shader.TileMode.CLAMP
        ).asComposeRenderEffect()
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
    val bgTop = Color(0xFF0B1020)
    val bgBottom = Color(0xFF06070B)
    val glassSurface = Color(0xCC141A29)
    val glassBorder = Color(0x38FFFFFF)
    val accentCyan = Color(0xFF38BDF8)
    val accentBlue = Color(0xFF2563EB)
    val muted = Color(0xFF9FB0C7)

    var peerIp by remember { mutableStateOf("192.168.1.50") }
    var mirrorActive by remember { mutableStateOf(false) }
    var pinApps by remember { mutableStateOf(false) }
    var clipboardSync by remember { mutableStateOf(true) }
    var networkSync by remember { mutableStateOf(false) }
    var statusMsg by remember { mutableStateOf("HyperConnect LAN ready • $localIp") }

    val pulseScale by animateFloatAsState(
        targetValue = if (mirrorActive) 1.04f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessLow),
        label = "pulseScale"
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(bgTop, bgBottom)))
    ) {
        // Ambient HyperOS-style glowing orbs behind blurred glass cards
        Box(
            modifier = Modifier
                .offset(x = (-40).dp, y = 40.dp)
                .size(220.dp)
                .clip(CircleShape)
                .background(accentBlue.copy(alpha = 0.24f))
                .hyperBlur(90f)
        )
        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .offset(x = 50.dp, y = (-70).dp)
                .size(240.dp)
                .clip(CircleShape)
                .background(accentCyan.copy(alpha = 0.18f))
                .hyperBlur(100f)
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = "Interconnectivity",
                color = Color.White,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold
            )

            // Frosted HyperOS Header Card
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer {
                        scaleX = pulseScale
                        scaleY = pulseScale
                    }
                    .clip(RoundedCornerShape(26.dp))
                    .background(glassSurface)
                    .border(1.dp, glassBorder, RoundedCornerShape(26.dp))
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(
                        modifier = Modifier
                            .size(46.dp)
                            .clip(CircleShape)
                            .background(Brush.linearGradient(listOf(accentCyan.copy(alpha = 0.25f), accentBlue.copy(alpha = 0.25f)))),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Rounded.Devices, contentDescription = null, tint = accentCyan)
                    }
                    Column {
                        Text("HyperBridge Peer", color = Color.White, fontWeight = FontWeight.SemiBold)
                        Text(statusMsg, color = muted, style = MaterialTheme.typography.bodySmall)
                    }
                }
                val dotColor by animateColorAsState(
                    targetValue = if (mirrorActive) Color(0xFF22C55E) else accentCyan,
                    label = "dotColor"
                )
                Box(
                    modifier = Modifier
                        .size(11.dp)
                        .clip(CircleShape)
                        .background(dotColor)
                )
            }

            OutlinedTextField(
                value = peerIp,
                onValueChange = { peerIp = it },
                label = { Text("Target Device IP (LAN / Hotspot)") },
                singleLine = true,
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth()
            )

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                HyperFeatureTile(
                    title = "Home screen+",
                    subtitle = if (mirrorActive) "Encoder armed" else "Screen relay",
                    icon = Icons.Rounded.CastConnected,
                    active = mirrorActive,
                    accent = accentCyan,
                    surface = glassSurface,
                    border = glassBorder,
                    muted = muted,
                    modifier = Modifier.weight(1f),
                    onToggle = {
                        mirrorActive = !mirrorActive
                        if (mirrorActive) {
                            onStartCapture()
                            statusMsg = "Relay armed -> $peerIp"
                        } else {
                            onStopCapture()
                            statusMsg = "Relay stopped"
                        }
                    }
                )
                HyperFeatureTile(
                    title = "App Pinning",
                    subtitle = "Floating window",
                    icon = Icons.Rounded.PictureInPictureAlt,
                    active = pinApps,
                    accent = accentCyan,
                    surface = glassSurface,
                    border = glassBorder,
                    muted = muted,
                    modifier = Modifier.weight(1f),
                    onToggle = {
                        pinApps = !pinApps
                        statusMsg = if (pinApps) "Pinning armed" else "Pinning idle"
                    }
                )
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                HyperFeatureTile(
                    title = "Clipboard",
                    subtitle = "2-way LAN sync",
                    icon = Icons.Rounded.ContentPasteGo,
                    active = clipboardSync,
                    accent = accentCyan,
                    surface = glassSurface,
                    border = glassBorder,
                    muted = muted,
                    modifier = Modifier.weight(1f),
                    onToggle = {
                        clipboardSync = !clipboardSync
                        if (clipboardSync) {
                            onSyncClipboard(peerIp) { ok ->
                                statusMsg = if (ok) "Clip sent -> $peerIp" else "Listening on :47989"
                            }
                        }
                    }
                )
                HyperFeatureTile(
                    title = "Network Sync",
                    subtitle = "Hotspot controls",
                    icon = Icons.Rounded.WifiTethering,
                    active = networkSync,
                    accent = accentCyan,
                    surface = glassSurface,
                    border = glassBorder,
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
                        statusMsg = "Relay armed -> $peerIp"
                    },
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Start Mirror")
                }
                OutlinedButton(
                    onClick = {
                        onSyncClipboard(peerIp) { ok ->
                            statusMsg = if (ok) "Clip sent -> $peerIp" else "Peer unreachable (listening)"
                        }
                    },
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Push Clip")
                }
            }
        }
    }
}

@Composable
private fun HyperFeatureTile(
    title: String,
    subtitle: String,
    icon: ImageVector,
    active: Boolean,
    accent: Color,
    surface: Color,
    border: Color,
    muted: Color,
    modifier: Modifier = Modifier,
    onToggle: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.96f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessHigh),
        label = "tileScale"
    )
    val borderColor by animateColorAsState(
        targetValue = if (active) accent.copy(alpha = 0.85f) else border,
        label = "tileBorder"
    )

    Column(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(RoundedCornerShape(24.dp))
            .background(surface)
            .border(1.dp, borderColor, RoundedCornerShape(24.dp))
            .clickable(interactionSource = interaction, indication = null, onClick = onToggle)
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
