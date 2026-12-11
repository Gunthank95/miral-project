package com.miral.multitap

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.graphics.Path
import android.graphics.PointF
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.inputmethod.InputMethodManager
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
 *
 * Layanan ini juga mencatat nama paket aplikasi yang sedang tampil, supaya
 * ClickService bisa berhenti saat pengguna pindah aplikasi.
 */
class ClickAccessibilityService : AccessibilityService() {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val queue = ArrayDeque<List<PointF>>()
    private val keyboardPackages = mutableSetOf<String>()

    private var dispatching = false
    private var tapDurationMs = 20L
    private var failures = 0

    /** Jumlah penolakan dispatchGesture berturut-turut. */
    val consecutiveFailures: Int
        get() = failures

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        rememberKeyboards()
        Log.i(TAG, "Layanan aksesibilitas terhubung")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString().orEmpty()
        if (pkg.isEmpty()) return
        // Panel dan pemilih titik milik kita sendiri tidak dianggap pindah aplikasi.
        if (pkg == packageName) return
        // Papan ketik muncul di atas aplikasi tujuan, bukan pindah aplikasi.
        if (keyboardPackages.contains(pkg)) return
        foregroundPackage = pkg
    }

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

    /**
     * true bila [pkg] sedang tampil di depan. Paket kosong berarti semua layar.
     */
    fun isAppInFront(pkg: String): Boolean {
        if (pkg.isEmpty()) return true
        if (foregroundPackage == pkg) return true
        // Cadangan bila event tidak sampai: cek jendela yang sedang aktif.
        return runCatching {
            windows.any { window ->
                window.root?.packageName?.toString() == pkg && window.isActive
            }
        }.getOrDefault(false)
    }

    private fun rememberKeyboards() {
        runCatching {
            val manager = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            manager.enabledInputMethodList.mapTo(keyboardPackages) { it.packageName }
        }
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

        /** Paket aplikasi yang terakhir tampil di depan. */
        @Volatile
        var foregroundPackage: String = ""
            private set

        val isReady: Boolean
            get() = instance != null
    }
}
