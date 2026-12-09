package com.miral.multitap

import android.graphics.PointF

/**
 * Konfigurasi satu sesi klik: daftar titik (koordinat layar), jeda antar klik,
 * total durasi, dan besar geseran acak tiap klik.
 */
data class ClickConfig(
    val points: List<PointF> = emptyList(),
    val intervalMs: Long = 100L,
    val durationMs: Long = 10_000L,
    val jitterPx: Float = 4f,
    /** true = semua titik dalam satu gesture, false = satu titik per gesture. */
    val simultaneous: Boolean = false
) {
    val pointCount: Int
        get() = points.size

    companion object {
        const val MAX_POINTS = 30
        const val MIN_INTERVAL_MS = 30L
    }
}
