package com.miral.multitap

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.PointF
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import java.util.ArrayDeque

/**
 * Layanan aksesibilitas yang mengeksekusi ketukan.
 *
 * Android hanya menjalankan satu gesture dalam satu waktu, dan satu gesture
 * dengan banyak stroke dibaca aplikasi tujuan sebagai beberapa jari yang
 * menyentuh bersamaan, sehingga sering hanya satu titik yang tercatat.
 * Karena itu setiap titik dikirim sebagai gesture sendiri dan gesture
 * berikutnya baru dikirim setelah gesture sebelumnya selesai.
 */
class ClickAccessibilityService : AccessibilityService() {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val queue = ArrayDeque<PointF>()

    private var dispatching = false
    private var tapDurationMs = 20L
    private var failures = 0

    /** Jumlah penolakan dispatchGesture berturut-turut. */
    val consecutiveFailures: Int
        get() = failures

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        Log.i(TAG, "Layanan aksesibilitas terhubung")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() {
        reset()
    }

    override fun onDestroy() {
        reset()
        if (instance === this) instance = null
        super.onDestroy()
    }

    /**
     * Kirim satu putaran ketukan ke semua [points].
     * Mengembalikan false bila putaran sebelumnya belum selesai.
     */
    fun tapPoints(points: List<PointF>, durationMs: Long): Boolean {
        if (points.isEmpty() || dispatching) return false
        queue.clear()
        queue.addAll(points)
        tapDurationMs = durationMs.coerceAtLeast(1L)
        dispatchNext()
        return true
    }

    private fun dispatchNext() {
        val point = queue.pollFirst()
        if (point == null) {
            dispatching = false
            return
        }
        dispatching = true

        val path = Path().apply { moveTo(point.x, point.y) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, tapDurationMs))
            .build()

        val accepted = try {
            dispatchGesture(gesture, callback, mainHandler)
        } catch (exception: RuntimeException) {
            Log.w(TAG, "dispatchGesture gagal", exception)
            false
        }

        if (accepted) {
            failures = 0
        } else {
            failures++
            queue.clear()
            dispatching = false
            Log.w(TAG, "dispatchGesture ditolak sistem ($failures kali)")
        }
    }

    private fun reset() {
        queue.clear()
        dispatching = false
        failures = 0
    }

    private val callback = object : GestureResultCallback() {
        override fun onCompleted(gestureDescription: GestureDescription?) {
            mainHandler.post { dispatchNext() }
        }

        override fun onCancelled(gestureDescription: GestureDescription?) {
            mainHandler.post {
                queue.clear()
                dispatching = false
            }
        }
    }

    companion object {
        private const val TAG = "MultiTap"

        @Volatile
        var instance: ClickAccessibilityService? = null
            private set

        val isReady: Boolean
            get() = instance != null
    }
}
