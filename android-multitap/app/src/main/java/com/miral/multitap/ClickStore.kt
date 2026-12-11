package com.miral.multitap

import android.content.Context
import android.graphics.PointF

/** Menyimpan titik klik dan pengaturan ke SharedPreferences. */
object ClickStore {

    private const val PREFS = "multitap_prefs"
    private const val KEY_POINTS = "points"
    private const val KEY_INTERVAL = "interval_ms"
    private const val KEY_DURATION = "duration_ms"
    private const val KEY_JITTER = "jitter_px"
    private const val KEY_SIMULTANEOUS = "simultaneous"
    private const val KEY_TARGET_PACKAGE = "target_package"

    fun load(context: Context): ClickConfig {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return ClickConfig(
            points = decodePoints(prefs.getString(KEY_POINTS, "").orEmpty()),
            intervalMs = prefs.getLong(KEY_INTERVAL, 100L).coerceAtLeast(ClickConfig.MIN_INTERVAL_MS),
            durationMs = prefs.getLong(KEY_DURATION, 10_000L).coerceAtLeast(1_000L),
            jitterPx = prefs.getFloat(KEY_JITTER, 4f).coerceAtLeast(0f),
            simultaneous = prefs.getBoolean(KEY_SIMULTANEOUS, false),
            targetPackage = prefs.getString(KEY_TARGET_PACKAGE, "").orEmpty()
        )
    }

    fun save(context: Context, config: ClickConfig) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_POINTS, encodePoints(config.points))
            .putLong(KEY_INTERVAL, config.intervalMs)
            .putLong(KEY_DURATION, config.durationMs)
            .putFloat(KEY_JITTER, config.jitterPx)
            .putBoolean(KEY_SIMULTANEOUS, config.simultaneous)
            .putString(KEY_TARGET_PACKAGE, config.targetPackage)
            .apply()
    }

    private fun encodePoints(points: List<PointF>): String =
        points.joinToString("|") { "${it.x},${it.y}" }

    private fun decodePoints(raw: String): List<PointF> {
        if (raw.isBlank()) return emptyList()
        return raw.split("|")
            .mapNotNull { entry ->
                val parts = entry.split(",")
                val x = parts.getOrNull(0)?.toFloatOrNull()
                val y = parts.getOrNull(1)?.toFloatOrNull()
                if (x != null && y != null) PointF(x, y) else null
            }
            .take(ClickConfig.MAX_POINTS)
    }
}
