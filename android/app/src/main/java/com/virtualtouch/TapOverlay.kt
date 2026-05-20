package com.virtualtouch

import android.accessibilityservice.AccessibilityService
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator

/**
 * 在屏幕指定 (x, y) 显示一个 ~600ms 的「涟漪点击指示」，无需 SYSTEM_ALERT_WINDOW，
 * 仅依赖 AccessibilityService 提供的 [WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY] 浮层。
 */
object TapOverlay {

    private const val TAG = "TapOverlay"
    private const val DURATION_MS = 600L
    /** 涟漪最大半径 (px)。 */
    private const val MAX_RADIUS_PX = 90f

    private val mainHandler = Handler(Looper.getMainLooper())

    /**
     * 异步在 (x, y) 显示涟漪。可在任意线程调用。
     */
    fun show(service: AccessibilityService, x: Float, y: Float) {
        mainHandler.post { runCatching { showInternal(service, x, y) }.onFailure { Log.w(TAG, "show failed", it) } }
    }

    private fun showInternal(service: AccessibilityService, x: Float, y: Float) {
        val wm = service.getSystemService(Context.WINDOW_SERVICE) as? WindowManager ?: return
        val view = RippleView(service)

        val size = (MAX_RADIUS_PX * 2).toInt() + 8

        val lp = WindowManager.LayoutParams().apply {
            // 使用无障碍浮层类型，无需用户授权
            type = WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
            format = PixelFormat.TRANSLUCENT
            flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
            width = size
            height = size
            gravity = Gravity.TOP or Gravity.START
            // (x, y) 是点击中心点，浮层左上角因此要往左上偏移 size/2
            this.x = (x - size / 2f).toInt()
            this.y = (y - size / 2f).toInt()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }

        try {
            wm.addView(view, lp)
        } catch (t: Throwable) {
            Log.w(TAG, "addView failed", t)
            return
        }

        val animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = DURATION_MS
            interpolator = DecelerateInterpolator()
            addUpdateListener {
                val p = it.animatedValue as Float
                view.progress = p
                view.invalidate()
            }
        }
        animator.start()

        mainHandler.postDelayed({
            try { wm.removeView(view) } catch (_: Throwable) {}
        }, DURATION_MS + 50)
    }

    /** 自绘涟漪的 View：实心圆点 + 扩散环 + 渐隐。 */
    private class RippleView(ctx: Context) : View(ctx) {

        var progress: Float = 0f

        private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 6f
            color = Color.parseColor("#FF2196F3") // Material Blue 500
        }
        private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = Color.parseColor("#FF2196F3")
        }

        override fun onDraw(canvas: Canvas) {
            val cx = width / 2f
            val cy = height / 2f

            // 圆点：始终保持 8px 实心点（仅前 50% 时间显示，之后渐隐）
            val dotAlpha = (255 * (1f - progress)).toInt().coerceIn(0, 255)
            dotPaint.alpha = dotAlpha
            canvas.drawCircle(cx, cy, 10f, dotPaint)

            // 扩散环
            val r = MAX_RADIUS_PX * progress
            val ringAlpha = (255 * (1f - progress)).toInt().coerceIn(0, 255)
            ringPaint.alpha = ringAlpha
            canvas.drawCircle(cx, cy, r, ringPaint)
        }
    }
}
