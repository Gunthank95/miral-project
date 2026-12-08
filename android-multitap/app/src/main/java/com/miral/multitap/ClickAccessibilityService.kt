package com.miral.multitap

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.PointF
import android.util.Log
import android.view.accessibility.AccessibilityEvent

/**
 * Layanan aksesibilitas yang mengeksekusi ketukan.
 *
 * Android membatasi jumlah jari dalam satu GestureDescription (biasanya 10).
 * Karena itu titik dikirim dalam beberapa gesture berurutan dalam tick yang sama,
 * sehingga secara praktis terasa bersamaan.
 */
class ClickAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        Log.i(TAG, "Layanan aksesibilitas terhubung")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    fun tapPoints(points: List<PointF>, tapDurationMs: Long) {
        if (points.isEmpty()) return
        points.chunked(MAX_STROKES_PER_GESTURE).forEach { batch ->
            val gesture = GestureDescription.Builder()
            batch.forEach { point ->
                val path = Path().apply { moveTo(point.x, point.y) }
                gesture.addStroke(
                    GestureDescription.StrokeDescription(path, 0L, tapDurationMs.coerceAtLeast(1L))
                )
            }
            try {
                dispatchGesture(gesture.build(), null, null)
            } catch (exception: RuntimeException) {
                Log.w(TAG, "dispatchGesture gagal", exception)
            }
        }
    }

    companion object {
        private const val TAG = "MultiTap"
        private const val MAX_STROKES_PER_GESTURE = 10

        @Volatile
        var instance: ClickAccessibilityService? = null
            private set

        val isReady: Boolean
            get() = instance != null
    }
}
