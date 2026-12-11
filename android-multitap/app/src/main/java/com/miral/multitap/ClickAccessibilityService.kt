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
import android.view.accessibility.AccessibilityWindowInfo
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
 * Bila [guardPackage] diisi, setiap gesture memeriksa dulu aplikasi yang
 * sedang tampil. Saat aplikasi itu tidak tampil lagi, antrean gesture langsung
 * dibuang supaya tidak ada ketukan yang tersisa di aplikasi lain.
 */
class ClickAccessibilityService : AccessibilityService() {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val queue = ArrayDeque<List<PointF>>()
    private val keyboardPackages = mutableSetOf<String>()

    private var dispatching = false
    private var tapDurationMs = 20L
    private var failures = 0
    private var dispatchGeneration = 0

    /** Jumlah penolakan dispatchGesture berturut-turut. */
    val consecutiveFailures: Int
        get() = failures

    /**
     * Paket aplikasi sasaran. Kosong berarti ketukan boleh ke semua layar.
     * Diisi oleh ClickService saat sesi berjalan.
     */
    @Volatile
    var guardPackage: String = ""

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        rememberKeyboards()
        refreshForeground()
        Log.i(TAG, "Layanan aksesibilitas terhubung")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        when (event.eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                val pkg = event.packageName?.toString().orEmpty()
                if (pkg.isNotEmpty() && pkg != packageName && !keyboardPackages.contains(pkg)) {
                    foregroundPackage = pkg
                    // Aplikasi sasaran baru saja ditinggalkan: buang antrean
                    // sekarang juga, jangan tunggu pemeriksaan berikutnya.
                    if (guardPackage.isNotEmpty() && pkg != guardPackage) {
                        cancelTaps()
                    }
                } else if (pkg.isNotEmpty() && pkg == guardPackage) {
                    // Kembali ke aplikasi sasaran. Ticker ClickService yang
                    // melanjutkan ketukan.
                    foregroundPackage = pkg
                }
            }
            // Urutan jendela berubah juga saat pindah aplikasi tanpa event state.
            AccessibilityEvent.TYPE_WINDOWS_CHANGED -> refreshForeground()
        }
    }

    override fun onInterrupt() {
        reset()
    }

    override fun onDestroy() {
        reset()
        guardPackage = ""
        if (instance === this) instance = null
        super.onDestroy()
    }

    /**
     * Kirim satu putaran ketukan ke semua [points].
     * Mengembalikan false bila putaran sebelumnya belum selesai.
     */
    fun tapPoints(points: List<PointF>, durationMs: Long, simultaneous: Boolean): Boolean {
        if (points.isEmpty()) return false
        if (dispatching) return false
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

    /** Buang semua ketukan yang belum dikirim. Dipakai saat pindah aplikasi. */
    fun dropPendingTaps() {
        queue.clear()
    }

    /**
     * Buang antrean ketukan. Gesture yang sedang berjalan dibiarkan selesai;
     * membatalkannya membuat ketukan berikutnya ditolak sistem.
     */
    fun cancelTaps() {
        queue.clear()
    }

    /** Nol-kan hitungan penolakan, dipakai saat sesi baru dimulai. */
    fun resetFailures() {
        failures = 0
    }

    /** true bila [pkg] sedang tampil di depan. Paket kosong berarti semua layar. */
    fun isAppInFront(pkg: String): Boolean {
        if (pkg.isEmpty()) return true
        return refreshForeground() == pkg
    }

    /**
     * Baca paket aplikasi yang sedang tampil dari daftar jendela.
     * Hasilnya juga disimpan di [foregroundPackage].
     */
    private fun refreshForeground(): String {
        // Jendela yang sedang menerima sentuhan paling dipercaya.
        val fromRoot = runCatching { getRootInActiveWindow()?.packageName?.toString() }
            .getOrNull()
            ?.takeIf { it.isNotEmpty() && it != packageName && !keyboardPackages.contains(it) }
        if (fromRoot != null) {
            foregroundPackage = fromRoot
            return fromRoot
        }

        // Cadangan bila jendela aktif tidak terbaca.
        val fromWindows = runCatching {
            windows.asSequence()
                .filter { it.isActive && it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
                .mapNotNull { window ->
                    runCatching { window.root?.packageName?.toString() }.getOrNull()
                }
                .firstOrNull { it.isNotEmpty() && it != packageName && !keyboardPackages.contains(it) }
        }.getOrNull()
        if (fromWindows != null) {
            foregroundPackage = fromWindows
            return fromWindows
        }

        return foregroundPackage
    }

    private fun rememberKeyboards() {
        runCatching {
            val manager = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            manager.enabledInputMethodList.mapTo(keyboardPackages) { it.packageName }
        }
    }

    private fun guardedOut(): Boolean {
        if (guardPackage.isEmpty()) return false
        val current = refreshForeground()
        // Bila aplikasi depan tidak bisa dipastikan, paket hasil event terakhir
        // tetap dipakai. Kalau itu bukan sasaran, ketukan dihentikan.
        return current != guardPackage
    }

    private fun dispatchNext() {
        // Aplikasi sasaran sudah ditinggalkan: hentikan sisa putaran.
        if (guardedOut()) {
            queue.clear()
            dispatching = false
            return
        }
        val batch = queue.pollFirst()
        if (batch == null) {
            dispatching = false
            return
        }
        dispatching = true
        dispatchGeneration++
        val generation = dispatchGeneration

        val builder = GestureDescription.Builder()
        batch.forEach { point ->
            val path = Path().apply { moveTo(point.x, point.y) }
            builder.addStroke(
                GestureDescription.StrokeDescription(path, 0L, tapDurationMs)
            )
        }
        val gesture = builder.build()

        val accepted = try {
            dispatchGesture(gesture, callbackFor(generation), mainHandler)
        } catch (exception: RuntimeException) {
            Log.w(TAG, "dispatchGesture gagal", exception)
            false
        }

        if (accepted) {
            failures = 0
            // Jaring pengaman: bila callback tidak pernah datang, jangan macet.
            mainHandler.postDelayed({
                if (generation == dispatchGeneration && dispatching) {
                    dispatching = false
                    dispatchNext()
                }
            }, tapDurationMs + WATCHDOG_MS)
        } else {
            failures++
            queue.clear()
            dispatching = false
            Log.w(TAG, "dispatchGesture ditolak sistem ($failures kali)")
        }
    }

    private fun callbackFor(generation: Int) = object : GestureResultCallback() {
        override fun onCompleted(gestureDescription: GestureDescription?) {
            mainHandler.post { onGestureFinished(generation) }
        }

        override fun onCancelled(gestureDescription: GestureDescription?) {
            mainHandler.post {
                if (generation == dispatchGeneration) {
                    queue.clear()
                    dispatching = false
                }
            }
        }
    }

    private fun onGestureFinished(generation: Int) {
        if (generation != dispatchGeneration) return
        dispatching = false
        dispatchNext()
    }

    private fun reset() {
        queue.clear()
        dispatching = false
        failures = 0
        dispatchGeneration++
    }

    companion object {
        private const val TAG = "MultiTap"
        private const val MAX_STROKES_PER_GESTURE = 10
        private const val WATCHDOG_MS = 500L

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
