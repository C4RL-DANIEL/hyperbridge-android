package com.hyperbridge.app.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.view.accessibility.AccessibilityEvent

/**
 * User-space accessibility control bridge for simulated remote interaction.
 * Cannot inject into Xiaomi's OEM system compositor; executes gestures and
 * global actions only after the user explicitly enables the service.
 */
class RemoteControlAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    fun tap(x: Float, y: Float) {
        val path = Path().apply { moveTo(x, y) }
        val stroke = GestureDescription.StrokeDescription(path, 0L, 60L)
        dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null)
    }

    fun swipe(startX: Float, startY: Float, endX: Float, endY: Float, durationMs: Long = 220L) {
        val path = Path().apply {
            moveTo(startX, startY)
            lineTo(endX, endY)
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, durationMs)
        dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null)
    }

    fun globalAction(action: Int): Boolean = performGlobalAction(action)

    companion object {
        @Volatile
        var instance: RemoteControlAccessibilityService? = null

        fun isEnabled(): Boolean = instance != null

        fun dispatchNormalizedTap(normX: Float, normY: Float, screenW: Int, screenH: Int): Boolean {
            val svc = instance ?: return false
            if (screenW <= 0 || screenH <= 0) return false
            val x = (normX.coerceIn(0f, 1f)) * screenW
            val y = (normY.coerceIn(0f, 1f)) * screenH
            svc.tap(x, y)
            return true
        }

        fun dispatchNormalizedSwipe(
            startNormX: Float,
            startNormY: Float,
            endNormX: Float,
            endNormY: Float,
            screenW: Int,
            screenH: Int,
            durationMs: Long = 220L
        ): Boolean {
            val svc = instance ?: return false
            if (screenW <= 0 || screenH <= 0) return false
            svc.swipe(
                (startNormX.coerceIn(0f, 1f)) * screenW,
                (startNormY.coerceIn(0f, 1f)) * screenH,
                (endNormX.coerceIn(0f, 1f)) * screenW,
                (endNormY.coerceIn(0f, 1f)) * screenH,
                durationMs
            )
            return true
        }
    }
}
