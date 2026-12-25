package com.hyperbridge.app.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.hyperbridge.app.network.PairedPeer
import com.hyperbridge.app.network.PairingStore
import com.hyperbridge.app.relay.FloatingMirrorWindowService
import com.hyperbridge.app.relay.MirrorSessionStore

/**
 * Floating overlay handshake card (SYSTEM_ALERT_WINDOW) that replaces
 * system banners for incoming peer pairing requests.
 */
class OverlayHandshakeService : Service() {

    private var windowManager: WindowManager? = null
    private var overlayView: View? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_DISMISS) {
            removeOverlay()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        ensureChannel()
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            @Suppress("DEPRECATION")
            startForeground(NOTIFICATION_ID, notification)
        }

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(this)) {
            val peerName = intent?.getStringExtra(EXTRA_PEER_NAME) ?: "Redmi Pad 2 Pro"
            val peerIp = intent?.getStringExtra(EXTRA_PEER_IP) ?: "0.0.0.0"
            val transport = intent?.getStringExtra(EXTRA_TRANSPORT) ?: "DNS-SD"
            val fingerprint = intent?.getStringExtra(EXTRA_FINGERPRINT) ?: peerIp
            val sasCode = PairingStore(this).generateSasCode(Build.MODEL ?: "Phone", fingerprint)
            showOverlay(peerName, peerIp, transport, fingerprint, sasCode)
        }
        return START_NOT_STICKY
    }

    private fun showOverlay(
        peerName: String,
        peerIp: String,
        transport: String,
        fingerprint: String,
        sasCode: String
    ) {
        removeOverlay()
        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        windowManager = wm

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(44, 36, 44, 36)
            background = GradientDrawable().apply {
                setColor(0xF017181B.toInt())
                cornerRadius = 56f
                setStroke(3, 0xFF0A84FF.toInt())
            }
        }

        val title = TextView(this).apply {
            text = "$peerName · $transport"
            setTextColor(0xFFFFFFFF.toInt())
            textSize = 16f
        }

        val subtitle = TextView(this).apply {
            text = "SAS $sasCode · $peerIp"
            setTextColor(0xFF9E9EA6.toInt())
            textSize = 13f
        }

        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 24, 0, 0)
        }

        val acceptBtn = Button(this).apply {
            text = "Accept"
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = 16
            }
            setOnClickListener {
                PairingStore(this@OverlayHandshakeService).pinPeer(
                    PairedPeer(fingerprint = fingerprint, displayName = peerName, lastSeenIp = peerIp)
                )
                MirrorSessionStore.onConnected(peerName, peerIp, transport)
                val mirrorIntent = Intent(this@OverlayHandshakeService, FloatingMirrorWindowService::class.java).apply {
                    action = FloatingMirrorWindowService.ACTION_OPEN
                    putExtra(FloatingMirrorWindowService.EXTRA_PEER_NAME, peerName)
                    putExtra(FloatingMirrorWindowService.EXTRA_PEER_IP, peerIp)
                    putExtra(FloatingMirrorWindowService.EXTRA_TRANSPORT, transport)
                }
                ContextCompat.startForegroundService(this@OverlayHandshakeService, mirrorIntent)
                removeOverlay()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }

        val rejectBtn = Button(this).apply {
            text = "Reject"
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener {
                removeOverlay()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }

        actions.addView(acceptBtn)
        actions.addView(rejectBtn)
        container.addView(title)
        container.addView(subtitle)
        container.addView(actions)

        val layoutType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            layoutType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            x = 0
            y = 96
        }

        overlayView = container
        try {
            wm.addView(container, params)
        } catch (_: Exception) {
            overlayView = null
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun removeOverlay() {
        overlayView?.let { view ->
            try {
                windowManager?.removeView(view)
            } catch (_: Exception) {
            }
        }
        overlayView = null
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val mgr = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val ch = NotificationChannel(
                CHANNEL_ID,
                "HyperBridge Overlay",
                NotificationManager.IMPORTANCE_LOW
            )
            mgr.createNotificationChannel(ch)
        }
    }

    private fun buildNotification(): Notification {
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        return builder
            .setContentTitle("HyperBridge Handshake Overlay")
            .setContentText("Waiting for peer confirmation")
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .build()
    }

    override fun onDestroy() {
        removeOverlay()
        super.onDestroy()
    }

    companion object {
        const val CHANNEL_ID = "hyperbridge_overlay"
        const val NOTIFICATION_ID = 47990
        const val ACTION_DISMISS = "com.hyperbridge.app.action.DISMISS_OVERLAY"
        const val EXTRA_PEER_NAME = "peer_name"
        const val EXTRA_PEER_IP = "peer_ip"
        const val EXTRA_TRANSPORT = "transport"
        const val EXTRA_FINGERPRINT = "fingerprint"
    }
}
