package com.hyperbridge.app.relay

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Floating mirror window service supporting Android 10 (API 29) and above,
 * including foreground service types, overlay permission checks, and lifecycle cleanup.
 */
class FloatingMirrorWindowService : Service() {

    companion object {
        const val ACTION_OPEN = "com.hyperbridge.app.relay.OPEN_WINDOW"
        const val ACTION_CLOSE = "com.hyperbridge.app.relay.CLOSE_WINDOW"
        const val EXTRA_PEER_NAME = "extra_peer_name"
        const val EXTRA_PEER_IP = "extra_peer_ip"
        const val EXTRA_TRANSPORT = "extra_transport"
        private const val CHANNEL_ID = "hyperbridge_mirror_window"
        private const val NOTIFICATION_ID = 47991
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var collectJob: Job? = null

    private var windowManager: WindowManager? = null
    private var floatingRoot: LinearLayout? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private var frameView: ImageView? = null
    private var titleView: TextView? = null
    private var statusView: TextView? = null

    private var sizeMode = 1 // 0 = compact, 1 = phone, 2 = landscape
    private var touchRelayEnabled = true

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        createChannel()
        startForegroundCompat("Home screen+ relay ready")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_CLOSE -> {
                removeWindow()
                stopForegroundCompat()
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_OPEN, null -> {
                val peerName = intent?.getStringExtra(EXTRA_PEER_NAME).orEmpty().ifBlank { "Connected Peer" }
                val peerIp = intent?.getStringExtra(EXTRA_PEER_IP).orEmpty()
                val transport = intent?.getStringExtra(EXTRA_TRANSPORT).orEmpty().ifBlank { "LAN" }
                if (peerIp.isNotBlank()) {
                    MirrorSessionStore.onConnected(peerName, peerIp, transport)
                }
                if (canDrawOverlayCompat()) {
                    ensureWindow()
                    observeSession()
                }
            }
        }
        return START_STICKY
    }

    private fun canDrawOverlayCompat(): Boolean {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(this)
    }

    private fun ensureWindow() {
        if (floatingRoot != null) return
        val wm = windowManager ?: return

        val params = WindowManager.LayoutParams(
            dp(260),
            dp(420),
            overlayWindowType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            x = dp(16)
            y = dp(72)
        }

        val bg = GradientDrawable().apply {
            setColor(Color.parseColor("#111722"))
            cornerRadius = dp(18).toFloat()
            setStroke(dp(1), Color.parseColor("#33FFFFFF"))
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = bg
            elevation = dp(12).toFloat()
        }

        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#1B2436"))
            setPadding(dp(10), dp(6), dp(8), dp(6))
        }

        val title = TextView(this).apply {
            text = "Home screen+"
            setTextColor(Color.WHITE)
            textSize = 12f
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        val resizeBtn = Button(this).apply {
            text = "Size"
            textSize = 10f
            setOnClickListener { cycleSize() }
        }

        val touchBtn = Button(this).apply {
            text = "Touch:ON"
            textSize = 10f
            setOnClickListener {
                touchRelayEnabled = !touchRelayEnabled
                text = if (touchRelayEnabled) "Touch:ON" else "Touch:OFF"
            }
        }

        val closeBtn = Button(this).apply {
            text = "X"
            textSize = 10f
            setOnClickListener {
                removeWindow()
                stopForegroundCompat()
                stopSelf()
            }
        }

        bar.addView(title)
        bar.addView(resizeBtn)
        bar.addView(touchBtn)
        bar.addView(closeBtn)

        var downX = 0f
        var downY = 0f
        var origX = 0
        var origY = 0
        bar.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    origX = params.x
                    origY = params.y
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - downX).toInt()
                    val dy = (event.rawY - downY).toInt()
                    params.x = (origX - dx).coerceAtLeast(0)
                    params.y = (origY + dy).coerceAtLeast(0)
                    wm.updateViewLayout(root, params)
                    true
                }
                else -> false
            }
        }

        val stage = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
            setBackgroundColor(Color.parseColor("#0B0F17"))
        }

        val imageView = ImageView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            scaleType = ImageView.ScaleType.FIT_CENTER
        }

        val status = TextView(this).apply {
            text = "Waiting for peer frames…"
            setTextColor(Color.parseColor("#CBD5E1"))
            textSize = 11f
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(12), dp(12), dp(12))
        }

        stage.addView(imageView)
        stage.addView(status)

        root.addView(bar)
        root.addView(stage)

        wm.addView(root, params)
        floatingRoot = root
        layoutParams = params
        frameView = imageView
        titleView = title
        statusView = status
    }

    private fun overlayWindowType(): Int {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }
    }

    private fun cycleSize() {
        val params = layoutParams ?: return
        val root = floatingRoot ?: return
        sizeMode = (sizeMode + 1) % 3
        when (sizeMode) {
            0 -> { params.width = dp(210); params.height = dp(350) }
            1 -> { params.width = dp(260); params.height = dp(420) }
            else -> { params.width = dp(400); params.height = dp(260) }
        }
        windowManager?.updateViewLayout(root, params)
    }

    private fun observeSession() {
        collectJob?.cancel()
        collectJob = scope.launch {
            MirrorSessionStore.state.collectLatest { state ->
                val label = if (state.peerName.isNotBlank()) state.peerName else "Home screen+"
                val ping = state.latencyMs?.let { " · ${it}ms" }.orEmpty()
                titleView?.text = "$label$ping"

                val bmp = state.latestFrame
                if (bmp != null) {
                    frameView?.setImageBitmap(bmp)
                    statusView?.visibility = View.GONE
                } else {
                    frameView?.setImageDrawable(null)
                    statusView?.visibility = View.VISIBLE
                    statusView?.text = when {
                        state.lastError != null -> state.lastError
                        state.isReconnecting -> "Pairing with ${state.peerIp}…"
                        state.isConnected -> "Connected (${state.transport}) · Waiting for first frame"
                        else -> "Idle"
                    }
                }
            }
        }
    }

    private fun removeWindow() {
        collectJob?.cancel()
        collectJob = null
        floatingRoot?.let { view ->
            runCatching { windowManager?.removeView(view) }
        }
        floatingRoot = null
        layoutParams = null
        frameView = null
        titleView = null
        statusView = null
    }

    private fun startForegroundCompat(text: String) {
        val notification = buildNotification(text)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun stopForegroundCompat() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val mgr = getSystemService(NotificationManager::class.java)
            val ch = NotificationChannel(
                CHANNEL_ID,
                "Home screen+ Viewer",
                NotificationManager.IMPORTANCE_LOW
            )
            mgr.createNotificationChannel(ch)
        }
    }

    private fun buildNotification(text: String): Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_share)
            .setContentTitle("HyperBridge Home screen+")
            .setContentText(text)
            .setOngoing(true)
            .build()

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    override fun onDestroy() {
        removeWindow()
        scope.cancel()
        super.onDestroy()
    }
}
