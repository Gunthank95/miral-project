package com.miral.multitap

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.PointF
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.Gravity
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

/**
 * Overlay layar penuh untuk memilih titik klik. Overlay tetap berada di atas
 * aplikasi lain, jadi pengguna bisa membuka aplikasi tujuan lalu mengetuk
 * posisi yang ingin diklik. Bisa dipakai dari Activity maupun dari service
 * panel melayang.
 */
class PickerOverlay(
    private val context: Context,
    private val initialPoints: List<PointF>,
    private val onPointsChanged: (List<PointF>) -> Unit
) {

    private val windowManager =
        context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val density = context.resources.displayMetrics.density

    private var root: FrameLayout? = null
    private var pickerView: PickerView? = null
    private var infoText: TextView? = null

    var onClosed: (() -> Unit)? = null

    private fun dp(value: Int): Int = (value * density).toInt()

    fun show() {
        if (root != null) return

        val frame = FrameLayout(context)
        frame.setBackgroundColor(Color.parseColor("#40000000"))

        val picker = PickerView(context, ClickConfig.MAX_POINTS, initialPoints) { points ->
            updateInfo(points.size)
            onPointsChanged(points)
        }
        frame.addView(
            picker,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        val bar = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
            background = GradientDrawable().apply {
                cornerRadius = dp(18).toFloat()
                setColor(Color.parseColor("#F0171F25"))
                setStroke(dp(1), Color.parseColor("#554ADE80"))
            }
        }

        bar.addView(
            TextView(context).apply {
                setTextColor(Color.parseColor("#E6EDF3"))
                textSize = 13f
                text = "Buka aplikasi tujuan, lalu ketuk posisi yang ingin diklik."
            }
        )

        val counter = TextView(context).apply {
            setTextColor(Color.parseColor("#4ADE80"))
            textSize = 12f
            setPadding(0, dp(4), 0, dp(8))
        }
        bar.addView(counter)

        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(barButton("Hapus 1") { picker.removeLast() })
        row.addView(barButton("Bersihkan") { picker.clear() })
        row.addView(
            barButton("Selesai") {
                val points = picker.current()
                if (points.isEmpty()) {
                    Toast.makeText(context, "Tambahkan minimal 1 titik", Toast.LENGTH_SHORT).show()
                } else {
                    onPointsChanged(points)
                    hide()
                }
            }
        )
        bar.addView(row)

        frame.addView(
            bar,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                gravity = Gravity.TOP
                topMargin = dp(56)
                leftMargin = dp(16)
                rightMargin = dp(16)
            }
        )

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            } else {
                @Suppress("DEPRECATION")
                WindowManager.LayoutParams.TYPE_PHONE
            },
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
        }

        val added = runCatching { windowManager.addView(frame, params) }.isSuccess
        if (!added) {
            Toast.makeText(
                context,
                "Izin 'tampil di atas aplikasi lain' belum aktif",
                Toast.LENGTH_SHORT
            ).show()
            return
        }

        root = frame
        pickerView = picker
        infoText = counter
        updateInfo(initialPoints.size)
    }

    fun hide() {
        val frame = root ?: return
        root = null
        pickerView = null
        infoText = null
        runCatching { windowManager.removeView(frame) }
        onClosed?.invoke()
    }

    private fun updateInfo(count: Int) {
        infoText?.text = "Titik terpilih: $count / ${ClickConfig.MAX_POINTS}"
    }

    private fun barButton(label: String, onClick: () -> Unit): Button =
        Button(context).apply {
            text = label
            isAllCaps = false
            textSize = 12f
            minWidth = 0
            minimumWidth = 0
            setPadding(dp(12), 0, dp(12), 0)
            setTextColor(Color.parseColor("#E6EDF3"))
            backgroundTintList = ColorStateList.valueOf(Color.parseColor("#243039"))
            setOnClickListener { onClick() }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                dp(40)
            ).apply { marginEnd = dp(8) }
        }
}
