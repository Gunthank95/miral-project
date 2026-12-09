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
 * Mode bergantian: satu titik per gesture, berurutan. Ini cara paling aman
 * karena setiap titik dibaca aplikasi tujuan sebagai satu ketukan.
 *
 * Mode barengan: beberapa titik dikirim sebagai banyak stroke dalam satu
 * gesture, jadi titik diketuk dalam waktu yang sama. Android membatasi jumlah
 * jari per gesture (biasanya 10), sehingga titik ke-11 dan seterusnya dikirim
 * pada gesture berikutnya.
 *
 * Android hanya menjalankan satu gesture dalam satu waktu, jadi gesture
 * berikutnya selalu dikirim setelah gesture sebelumnya selesai.
 */
class ClickAccessibilityService : AccessibilityService() {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val queue = ArrayDeque<List<PointF>>()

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
    fun tapPoints(points: List<PointF>, durationMs: Long, simultaneous: Boolean): Boolean {
        if (points.isEmpty() || dispatching) return false
        queue.clear()
        if (simultaneous) {
            queue.addAll(points.chunked(MAX_STROKES_PER_GESTURE))
        } else {
            points.forEach { queue.add(listOf(it)) }
        }
        tapDurationMs = durationMs.coerceAtLeast(1L)
        dispatchNext()
        return true
    }

    private fun dispatchNext() {
        val batch = queue.pollFirst()
        if (batch == null) {
            dispatching = false
            return
        }
        dispatching = true

        val builder = GestureDescription.Builder()
        batch.forEach { point ->
            val path = Path().apply { moveTo(point.x, point.y) }
            builder.addStroke(
                GestureDescription.StrokeDescription(path, 0L, tapDurationMs)
            )
        }
        val gesture = builder.build()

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
        private const val MAX_STROKES_PER_GESTURE = 10

        @Volatile
        var instance: ClickAccessibilityService? = null
            private set

        val isReady: Boolean
            get() = instance != null
    }
}
