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
import android.widget.RadioGroup
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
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
    private lateinit var scopeGroup: RadioGroup
    private lateinit var targetAppButton: Button
    private lateinit var targetText: TextView
    private var picker: PickerOverlay? = null

    private val scopeListener = RadioGroup.OnCheckedChangeListener { _, checkedId ->
        if (checkedId == R.id.rbTarget) {
            if (config.targetPackage.isEmpty()) chooseTargetApp() else saveScope()
        } else {
            config = config.copy(targetPackage = "")
            ClickStore.save(this, config)
        }
        refreshUi()
    }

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
        scopeGroup = findViewById(R.id.scopeGroup)
        targetAppButton = findViewById(R.id.btnTargetApp)
        targetText = findViewById(R.id.targetText)

        intervalInput.setText(config.intervalMs.toString())
        durationInput.setText((config.durationMs / 1000L).toString())
        jitterInput.setText(config.jitterPx.toInt().toString())
        simultaneousCheck.isChecked = config.simultaneous
        scopeGroup.check(if (config.onlyTargetApp) R.id.rbTarget else R.id.rbScreen)

        scopeGroup.setOnCheckedChangeListener(scopeListener)
        targetAppButton.setOnClickListener { chooseTargetApp() }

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
        targetText.text = if (config.onlyTargetApp) {
            "Aplikasi sasaran: ${appLabel(config.targetPackage)}"
        } else {
            "Belum ada aplikasi dipilih. Mode semua layar aktif."
        }
    }

    private fun saveScope() {
        ClickStore.save(this, config)
        refreshUi()
    }

    private fun chooseTargetApp() {
        val apps = launchableApps()
        if (apps.isEmpty()) {
            toast("Tidak ada aplikasi lain yang bisa dipilih")
            cancelTargetPick()
            return
        }
        val labels = apps.map { it.first }.toTypedArray()
        var picked = apps.indexOfFirst { it.second == config.targetPackage }
        AlertDialog.Builder(this)
            .setTitle("Pilih aplikasi sasaran")
            .setSingleChoiceItems(labels, picked) { _, index -> picked = index }
            .setPositiveButton("Pakai aplikasi ini") { _, _ ->
                if (picked < 0) {
                    toast("Ketuk dulu nama aplikasinya")
                    cancelTargetPick()
                    return@setPositiveButton
                }
                applyTarget(apps[picked].second)
            }
            .setNeutralButton("Semua layar") { _, _ ->
                config = config.copy(targetPackage = "")
                ClickStore.save(this, config)
                scopeGroup.check(R.id.rbScreen)
                refreshUi()
            }
            .setNegativeButton("Batal") { _, _ -> cancelTargetPick() }
            .setOnCancelListener { cancelTargetPick() }
            .show()
    }

    private fun applyTarget(pkg: String) {
        config = config.copy(targetPackage = pkg)
        ClickStore.save(this, config)
        scopeGroup.setOnCheckedChangeListener(null)
        scopeGroup.check(R.id.rbTarget)
        scopeGroup.setOnCheckedChangeListener(scopeListener)
        refreshUi()
    }

    private fun cancelTargetPick() {
        if (config.targetPackage.isEmpty()) scopeGroup.check(R.id.rbScreen)
        refreshUi()
    }

    private fun launchableApps(): List<Pair<String, String>> {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        @Suppress("DEPRECATION")
        val infos = packageManager.queryIntentActivities(intent, 0)
        return infos.mapNotNull { info ->
            val pkg = info.activityInfo?.packageName ?: return@mapNotNull null
            if (pkg == packageName) return@mapNotNull null
            info.loadLabel(packageManager).toString() to pkg
        }.distinctBy { it.second }
            .sortedBy { it.first.lowercase() }
    }

    private fun appLabel(pkg: String): String = runCatching {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
    }.getOrDefault(pkg)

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
        if (config.onlyTargetApp && config.targetPackage.isEmpty()) {
            toast("Pilih aplikasi sasaran dulu")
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
