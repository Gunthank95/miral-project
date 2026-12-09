package com.miral.multitap

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PointF
import android.util.TypedValue
import android.view.MotionEvent
import android.view.View

/** Lapisan transparan untuk memilih titik klik: setiap ketukan menambah satu titik. */
class PickerView(
    context: Context,
    private val maxPoints: Int,
    initial: List<PointF>,
    private val onChange: (List<PointF>) -> Unit
) : View(context) {

    private val points = initial.toMutableList()
    private val screenLocation = IntArray(2)

    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#994ADE80")
    }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = dp(2f)
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#06130B")
        textAlign = Paint.Align.CENTER
        textSize = dp(12f)
        isFakeBoldText = true
    }

    fun current(): List<PointF> = points.toList()

    fun removeLast() {
        if (points.isEmpty()) return
        points.removeAt(points.size - 1)
        invalidate()
        onChange(current())
    }

    fun clear() {
        if (points.isEmpty()) return
        points.clear()
        invalidate()
        onChange(current())
    }

    private fun dp(value: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, resources.displayMetrics)

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        // Titik disimpan dalam koordinat layar, sedangkan canvas memakai
        // koordinat view. Selisihnya adalah posisi view di layar, misalnya
        // tinggi status bar, jadi harus dikurangi agar titik tidak bergeser.
        getLocationOnScreen(screenLocation)
        val offsetX = screenLocation[0].toFloat()
        val offsetY = screenLocation[1].toFloat()
        points.forEachIndexed { index, point ->
            val x = point.x - offsetX
            val y = point.y - offsetY
            canvas.drawCircle(x, y, dp(13f), dotPaint)
            canvas.drawCircle(x, y, dp(13f), strokePaint)
            val baseline = y - (labelPaint.descent() + labelPaint.ascent()) / 2f
            canvas.drawText((index + 1).toString(), x, baseline, labelPaint)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN && points.size < maxPoints) {
            // rawX/rawY adalah koordinat layar, sama dengan yang dipakai
            // dispatchGesture saat mengklik.
            points.add(PointF(event.rawX, event.rawY))
            invalidate()
            onChange(current())
        }
        return true
    }
}
