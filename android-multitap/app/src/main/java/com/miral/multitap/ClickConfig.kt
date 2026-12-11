package com.miral.multitap

import android.graphics.PointF

/**
 * Konfigurasi satu sesi klik: daftar titik (koordinat layar), jeda antar klik,
 * total durasi, dan besar geseran acak tiap klik.
 *
 * [targetPackage] kosong berarti klik berlaku untuk semua yang tampil di layar.
 * Bila diisi, klik hanya jalan saat aplikasi itu ada di depan.
 */
data class ClickConfig(
    val points: List<PointF> = emptyList(),
    val intervalMs: Long = 100L,
    val durationMs: Long = 10_000L,
    val jitterPx: Float = 4f,
    /** true = semua titik dalam satu gesture, false = satu titik per gesture. */
    val simultaneous: Boolean = false,
    /** Kosong = semua layar. */
    val targetPackage: String = ""
) {
    val pointCount: Int
        get() = points.size

    val onlyTargetApp: Boolean
        get() = targetPackage.isNotEmpty()

    companion object {
        const val MAX_POINTS = 30
        const val MIN_INTERVAL_MS = 30L
    }
}
