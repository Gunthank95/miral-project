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
        points.forEachIndexed { index, point ->
            canvas.drawCircle(point.x, point.y, dp(13f), dotPaint)
            canvas.drawCircle(point.x, point.y, dp(13f), strokePaint)
            val baseline = point.y - (labelPaint.descent() + labelPaint.ascent()) / 2f
            canvas.drawText((index + 1).toString(), point.x, baseline, labelPaint)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN && points.size < maxPoints) {
            points.add(PointF(event.rawX, event.rawY))
            invalidate()
            onChange(current())
        }
        return true
    }
}
