package com.miral.multitap

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.PointF
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.NotificationCompat
import java.util.Locale
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Service foreground yang menjalankan loop klik dan menampilkan panel mengambang
 * (Mulai / Stop / Tutup) yang bisa digeser.
 */
class ClickService : Service() {

    private lateinit var windowManager: WindowManager
    private var config = ClickConfig()
    private var running = false
    private var nextTickAt = 0L
    private var endAt = 0L
    private var tapDurationMs = 40L
    private var offTargetPolls = 0
    private var targetLabel = ""

    private var panel: View? = null
    private var statusView: TextView? = null
    private var picker: PickerOverlay? = null

    private val handler = Handler(Looper.getMainLooper())

    private val ticker = object : Runnable {
        override fun run() {
            if (!running) return
            val now = SystemClock.uptimeMillis()
            val accessibility = ClickAccessibilityService.instance
            if (accessibility == null) {
                finishRun("Layanan aksesibilitas mati. Nyalakan lagi layanan MultiTap.")
                return
            }
            // Mode aplikasi sasaran: keluar dari aplikasi itu menghentikan
            // seluruh sesi. Sesi jalan lagi hanya lewat tombol Mulai.
            if (!accessibility.isAppInFront(config.targetPackage)) {
                accessibility.cancelTaps()
                offTargetPolls++
                if (offTargetPolls >= OFF_TARGET_POLLS) {
                    finishRun(
                        String.format(
                            Locale.US,
                            "Keluar dari %s. Klik berhenti. Tekan Mulai untuk jalan lagi.",
                            targetLabel.ifEmpty { "aplikasi sasaran" }
                        )
                    )
                } else {
                    updatePanelStatus()
                    handler.postDelayed(this, WAIT_POLL_MS)
                }
                return
            }
            offTargetPolls = 0
            if (now >= endAt) {
                finishRun()
                return
            }
            val sent = accessibility.tapPoints(
                jittered(config.points),
                tapDurationMs,
                config.simultaneous
            )
            if (accessibility.consecutiveFailures >= MAX_CONSECUTIVE_FAILURES) {
                finishRun("Sistem menolak ketukan. Matikan lalu nyalakan layanan MultiTap.")
                return
            }
            updatePanelStatus()
            if (!sent) {
                // Putaran sebelumnya belum selesai. Coba lagi sebentar lagi
                // tanpa mengubah jadwal jeda.
                handler.postDelayed(this, BUSY_RETRY_MS)
                return
            }
            nextTickAt += config.intervalMs
            val afterTap = SystemClock.uptimeMillis()
            if (nextTickAt < afterTap) nextTickAt = afterTap
            handler.postDelayed(this, (nextTickAt - now).coerceAtLeast(1L))
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        config = ClickStore.load(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        config = ClickStore.load(this)
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIF_ID, notification)
        }

        when (intent?.action) {
            ACTION_START -> {
                showPanel()
                beginRun()
            }
            ACTION_STOP -> finishRun()
            ACTION_QUIT -> shutdown()
            else -> showPanel()
        }
        return START_NOT_STICKY
    }

    private fun showPanel() {
        val existing = panel
        if (existing != null && existing.isAttachedToWindow) {
            updatePanelStatus()
            return
        }
        if (existing != null) {
            panel = null
            statusView = null
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(10), dp(14), dp(10))
            background = GradientDrawable().apply {
                cornerRadius = dp(18).toFloat()
                setColor(Color.parseColor("#F0171F25"))
                setStroke(dp(1), Color.parseColor("#554ADE80"))
            }
        }

        val status = TextView(this).apply {
            setTextColor(Color.parseColor("#E6EDF3"))
            textSize = 12f
            text = "MultiTap"
        }
        root.addView(status)

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(6), 0, 0)
        }
        row.addView(panelButton("Mulai") { beginRun() })
        row.addView(panelButton("Stop") { finishRun() })
        row.addView(panelButton("Titik") { beginPicking() })
        row.addView(panelButton("Tutup") { shutdown() })
        root.addView(row)

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            } else {
                @Suppress("DEPRECATION")
                WindowManager.LayoutParams.TYPE_PHONE
            },
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(16)
            y = dp(100)
        }

        val added = runCatching { windowManager.addView(root, params) }.isSuccess
        if (!added) {
            toast("Izinkan 'tampil di atas aplikasi lain' dulu")
            stopSelf()
            return
        }

        makeDraggable(root, params)
        panel = root
        statusView = status
        updatePanelStatus()
    }

    private fun makeDraggable(view: View, params: WindowManager.LayoutParams) {
        var startX = 0
        var startY = 0
        var touchX = 0f
        var touchY = 0f
        view.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startX = params.x
                    startY = params.y
                    touchX = event.rawX
                    touchY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    params.x = startX + (event.rawX - touchX).toInt()
                    params.y = startY + (event.rawY - touchY).toInt()
                    runCatching { windowManager.updateViewLayout(view, params) }
                    true
                }
                else -> true
            }
        }
    }

    private fun panelButton(label: String, onClick: () -> Unit): Button =
        Button(this).apply {
            text = label
            isAllCaps = false
            textSize = 12f
            minWidth = 0
            minimumWidth = 0
            setPadding(dp(12), 0, dp(12), 0)
            setTextColor(Color.parseColor("#06130B"))
            backgroundTintList = ColorStateList.valueOf(Color.parseColor("#4ADE80"))
            setOnClickListener { onClick() }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                dp(38)
            ).apply { marginEnd = dp(8) }
        }

    private fun beginRun() {
        if (running) return
        config = ClickStore.load(this)
        if (config.points.isEmpty()) {
            toast("Belum ada titik klik. Tekan 'Pilih titik' dulu.")
            return
        }
        if (!ClickAccessibilityService.isReady) {
            toast("Layanan aksesibilitas belum aktif")
            return
        }
        // Mode bergantian: satu putaran harus selesai dalam satu jeda, jadi
        // durasi ketukan dibagi rata ke semua titik. Mode bersamaan cukup
        // satu durasi pendek untuk semua titik.
        tapDurationMs = if (config.simultaneous) {
            TAP_MS_SIMULTANEOUS
        } else {
            (config.intervalMs / config.pointCount.coerceAtLeast(1))
                .coerceIn(MIN_TAP_MS, 50L)
        }
        val now = SystemClock.uptimeMillis()
        targetLabel = resolveTargetLabel()
        // Mode aplikasi sasaran hanya jalan saat aplikasi itu tampil.
        val accessibility = ClickAccessibilityService.instance
        if (config.onlyTargetApp && accessibility != null &&
            !accessibility.isAppInFront(config.targetPackage)
        ) {
            toast(
                String.format(
                    Locale.US,
                    "Buka %s dulu, lalu tekan Mulai",
                    targetLabel.ifEmpty { "aplikasi sasaran" }
                )
            )
            return
        }
        accessibility?.resetFailures()
        offTargetPolls = 0
        nextTickAt = now
        endAt = now + config.durationMs
        ClickAccessibilityService.instance?.guardPackage = config.targetPackage
        running = true
        updatePanelStatus()
        handler.post(ticker)
    }

    /** Pilih titik langsung di atas aplikasi tujuan. */
    private fun beginPicking() {
        if (picker != null) return
        finishRun()
        val overlay = PickerOverlay(this, config.points) { points ->
            config = config.copy(points = points)
            ClickStore.save(this, config)
            updatePanelStatus()
        }
        overlay.onClosed = {
            picker = null
            updatePanelStatus()
        }
        picker = overlay
        overlay.show()
        toast("Ketuk layar untuk menambah titik, lalu tekan Selesai")
    }

    private fun finishRun(message: String? = null) {
        running = false
        offTargetPolls = 0
        ClickAccessibilityService.instance?.guardPackage = ""
        ClickAccessibilityService.instance?.cancelTaps()
        handler.removeCallbacks(ticker)
        if (message != null) toast(message)
        updatePanelStatus()
    }

    private fun shutdown() {
        running = false
        offTargetPolls = 0
        handler.removeCallbacks(ticker)
        picker?.hide()
        picker = null
        panel?.let { view -> runCatching { windowManager.removeView(view) } }
        panel = null
        statusView = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun updatePanelStatus() {
        val view = statusView ?: return
        view.text = if (running) {
            val remaining = (endAt - SystemClock.uptimeMillis()).coerceAtLeast(0L) / 1000.0
            String.format(
                Locale.US,
                "Mengklik %s · sisa %.1f s",
                targetLabel.ifEmpty { "${config.pointCount} titik" },
                remaining
            )
        } else {
            val scope = if (config.onlyTargetApp) {
                val name = resolveTargetLabel().ifEmpty { config.targetPackage }
                " · hanya $name"
            } else {
                ""
            }
            String.format(
                Locale.US,
                "%d titik · %s · jeda %.2f s · durasi %d s%s",
                config.pointCount,
                if (config.simultaneous) "bersamaan" else "bergantian",
                config.intervalMs / 1000.0,
                config.durationMs / 1000,
                scope
            )
        }
    }

    private fun resolveTargetLabel(): String {
        val pkg = config.targetPackage
        if (pkg.isEmpty()) return ""
        return runCatching {
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
        }.getOrDefault(pkg)
    }

    private fun jittered(points: List<PointF>): List<PointF> {
        if (config.jitterPx <= 0f) return points
        val width = screenSize().first
        val height = screenSize().second
        return points.map { point ->
            val angle = Random.nextDouble(0.0, Math.PI * 2)
            val radius = sqrt(Random.nextDouble()) * config.jitterPx
            val x = point.x + (cos(angle) * radius).toFloat()
            val y = point.y + (sin(angle) * radius).toFloat()
            PointF(
                x.coerceIn(0f, (width - 1).toFloat()),
                y.coerceIn(0f, (height - 1).toFloat())
            )
        }
    }

    private fun screenSize(): Pair<Int, Int> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = windowManager.currentWindowMetrics.bounds
            bounds.width() to bounds.height()
        } else {
            val metrics = resources.displayMetrics
            metrics.widthPixels to metrics.heightPixels
        }
    }

    private fun buildNotification(): Notification {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (manager.getNotificationChannel(CHANNEL_ID) == null) {
                manager.createNotificationChannel(
                    NotificationChannel(
                        CHANNEL_ID,
                        getString(R.string.notification_channel),
                        NotificationManager.IMPORTANCE_LOW
                    )
                )
            }
        }
        val openApp = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopAction = PendingIntent.getService(
            this,
            1,
            Intent(this, ClickService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle("MultiTap")
            .setContentText("Panel siap · ${config.pointCount} titik")
            .setContentIntent(openApp)
            .setOngoing(true)
            .setSilent(true)
            .addAction(0, "Stop", stopAction)
            .build()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    companion object {
        private const val CHANNEL_ID = "multitap"
        private const val NOTIF_ID = 1001
        private const val MAX_CONSECUTIVE_FAILURES = 3
        private const val TAP_MS_SIMULTANEOUS = 30L
        private const val MIN_TAP_MS = 8L
        private const val WAIT_POLL_MS = 120L
        /** Jumlah pemeriksaan berturut-turut sebelum sesi dianggap keluar. */
        private const val OFF_TARGET_POLLS = 2
        private const val BUSY_RETRY_MS = 15L

        const val ACTION_SETUP = "com.miral.multitap.action.SETUP"
        const val ACTION_START = "com.miral.multitap.action.START"
        const val ACTION_STOP = "com.miral.multitap.action.STOP"
        const val ACTION_QUIT = "com.miral.multitap.action.QUIT"

        fun setup(context: Context) {
            val intent = Intent(context, ClickService::class.java).setAction(ACTION_SETUP)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }
    }
}
