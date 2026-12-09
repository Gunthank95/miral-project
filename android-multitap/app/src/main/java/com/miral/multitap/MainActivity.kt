package com.miral.multitap

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {

    private lateinit var config: ClickConfig
    private lateinit var statusText: TextView
    private lateinit var pointsText: TextView
    private lateinit var intervalInput: EditText
    private lateinit var durationInput: EditText
    private lateinit var jitterInput: EditText
    private lateinit var simultaneousCheck: CheckBox
    private var picker: PickerOverlay? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        config = ClickStore.load(this)

        statusText = findViewById(R.id.statusText)
        pointsText = findViewById(R.id.pointsText)
        intervalInput = findViewById(R.id.intervalInput)
        durationInput = findViewById(R.id.durationInput)
        jitterInput = findViewById(R.id.jitterInput)
        simultaneousCheck = findViewById(R.id.simultaneousCheck)

        intervalInput.setText(config.intervalMs.toString())
        durationInput.setText((config.durationMs / 1000L).toString())
        jitterInput.setText(config.jitterPx.toInt().toString())
        simultaneousCheck.isChecked = config.simultaneous

        findViewById<Button>(R.id.btnAccessibility).setOnClickListener {
            openAccessibilitySettings()
        }
        findViewById<Button>(R.id.btnOverlay).setOnClickListener {
            requestOverlayPermission()
        }
        findViewById<Button>(R.id.btnPick).setOnClickListener {
            startPicking()
        }
        findViewById<Button>(R.id.btnClear).setOnClickListener {
            config = config.copy(points = emptyList())
            ClickStore.save(this, config)
            refreshUi()
        }
        findViewById<Button>(R.id.btnStart).setOnClickListener {
            startPanel()
        }

        requestNotificationPermissionIfNeeded()
    }

    override fun onResume() {
        super.onResume()
        refreshUi()
    }

    override fun onDestroy() {
        picker?.hide()
        picker = null
        super.onDestroy()
    }

    private fun refreshUi() {
        val ready = ClickAccessibilityService.isReady
        statusText.text = if (ready) {
            "Layanan aksesibilitas: aktif"
        } else {
            "Layanan aksesibilitas: belum aktif"
        }
        statusText.setTextColor(
            ContextCompat.getColor(this, if (ready) R.color.accent else R.color.warn)
        )
        pointsText.text = "Titik klik: ${config.pointCount} / ${ClickConfig.MAX_POINTS}"
    }

    private fun startPicking() {
        if (!Settings.canDrawOverlays(this)) {
            toast("Izinkan dulu 'tampil di atas aplikasi lain'")
            requestOverlayPermission()
            return
        }
        if (picker != null) return

        val overlay = PickerOverlay(this, config.points) { points ->
            config = config.copy(points = points)
            ClickStore.save(this, config)
            refreshUi()
        }
        overlay.onClosed = {
            picker = null
            refreshUi()
        }
        picker = overlay
        overlay.show()
        // Supaya aplikasi tujuan bisa dibuka di bawah overlay pemilih titik.
        moveTaskToBack(true)
    }

    private fun startPanel() {
        if (config.pointCount < 1) {
            toast("Pilih minimal 1 titik klik dulu")
            return
        }
        if (!ClickAccessibilityService.isReady) {
            toast("Aktifkan layanan aksesibilitas dulu")
            openAccessibilitySettings()
            return
        }
        if (!Settings.canDrawOverlays(this)) {
            toast("Izinkan dulu 'tampil di atas aplikasi lain'")
            requestOverlayPermission()
            return
        }
        if (!readSettings()) return

        ClickService.setup(this)
        toast("Buka aplikasi tujuan, lalu tekan Mulai di panel")
        moveTaskToBack(true)
    }

    private fun readSettings(): Boolean {
        val interval = intervalInput.text.toString().toLongOrNull() ?: 0L
        val seconds = durationInput.text.toString().toLongOrNull() ?: 0L
        val jitter = jitterInput.text.toString().toFloatOrNull() ?: 0f

        if (interval < ClickConfig.MIN_INTERVAL_MS) {
            toast("Interval minimal ${ClickConfig.MIN_INTERVAL_MS} ms")
            return false
        }
        if (seconds < 1) {
            toast("Durasi minimal 1 detik")
            return false
        }
        if (jitter < 0f) {
            toast("Geseran tidak boleh negatif")
            return false
        }

        config = config.copy(
            intervalMs = interval,
            durationMs = seconds * 1000L,
            jitterPx = jitter,
            simultaneous = simultaneousCheck.isChecked
        )
        ClickStore.save(this, config)
        return true
    }

    private fun openAccessibilitySettings() {
        runCatching {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }.onFailure {
            toast("Buka Pengaturan › Aksesibilitas secara manual")
        }
    }

    private fun requestOverlayPermission() {
        if (Settings.canDrawOverlays(this)) {
            toast("Izin overlay sudah aktif")
            return
        }
        runCatching {
            startActivity(
                Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName")
                )
            )
        }.onFailure {
            toast("Buka Pengaturan › Aplikasi › Izin khusus secara manual")
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val granted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) {
            ActivityCompat.requestPermissions(
                this,
                arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                11
            )
        }
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }
}
