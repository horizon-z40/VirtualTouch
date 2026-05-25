package com.virtualtouch

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.os.Build
import android.util.Log
import android.view.accessibility.AccessibilityEvent

/**
 * 通过 dispatchGesture 在屏幕任意位置（包括其他 App 之上）执行点击。
 * 需要用户在「设置 → 无障碍 → VirtualTouch」中开启。
 */
class TapAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        Log.i(TAG, "Accessibility service connected")
        instance = this
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        Log.i(TAG, "Accessibility service unbound")
        if (instance === this) instance = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        super.onDestroy()
        if (instance === this) instance = null
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) { /* no-op */ }
    override fun onInterrupt() { /* no-op */ }

    /**
     * 执行点击。
     *
     * @param x        屏幕物理像素 X
     * @param y        屏幕物理像素 Y
     * @param duration 持续时间（毫秒），>=1
     * @return true 表示成功提交手势
     */
    fun tap(x: Float, y: Float, duration: Long = DEFAULT_TAP_DURATION_MS): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) {
            Log.w(TAG, "dispatchGesture requires API 24+")
            return false
        }
        // 先显示一下点击位置的涟漪（无障碍浮层，无需额外权限）
        runCatching { TapOverlay.show(this, x, y) }
        return try {
            val path = Path().apply { moveTo(x, y) }
            val stroke = GestureDescription.StrokeDescription(path, 0L, duration.coerceAtLeast(1L))
            val gesture = GestureDescription.Builder().addStroke(stroke).build()
            dispatchGesture(gesture, null, null)
        } catch (t: Throwable) {
            Log.e(TAG, "tap failed", t)
            false
        }
    }

    companion object {
        private const val TAG = "TapAccessibility"
        const val DEFAULT_TAP_DURATION_MS = 300L

        @Volatile
        var instance: TapAccessibilityService? = null
            private set

        fun isEnabled(): Boolean = instance != null
    }
}
