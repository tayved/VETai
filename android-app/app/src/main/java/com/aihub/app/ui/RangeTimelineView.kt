package com.aihub.app.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

class RangeTimelineView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : View(context, attrs) {
    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF667085.toInt(); strokeWidth = 8f; strokeCap = Paint.Cap.ROUND }
    private val selected = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF2E7D32.toInt(); strokeWidth = 12f; strokeCap = Paint.Cap.ROUND }
    private val knob = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt(); style = Paint.Style.FILL }
    private val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF2E7D32.toInt(); style = Paint.Style.STROKE; strokeWidth = 4f }
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF202124.toInt(); textSize = 32f }
    var durationMs: Long = 0L
        private set
    var startMs: Long = 0L
        private set
    var endMs: Long = 0L
        private set
    var onRangeChanged: ((Long, Long) -> Unit)? = null
    private var activeHandle = 0
    private val leftX get() = 28f
    private val rightX get() = width - 28f
    private val lineY get() = height * .62f
    private fun xFor(time: Long) = leftX + (rightX - leftX) * (time.toFloat() / durationMs.coerceAtLeast(1))
    private fun timeFor(x: Float) = (((x.coerceIn(leftX, rightX) - leftX) / (rightX - leftX).coerceAtLeast(1f)) * durationMs).toLong()

    fun setDuration(value: Long) {
        durationMs = value.coerceAtLeast(1L)
        startMs = 0L
        endMs = durationMs
        visibility = View.VISIBLE
        onRangeChanged?.invoke(startMs, endMs)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (durationMs <= 0L) return
        val sx = xFor(startMs); val ex = xFor(endMs)
        canvas.drawLine(leftX, lineY, rightX, lineY, track)
        canvas.drawLine(sx, lineY, ex, lineY, selected)
        canvas.drawCircle(sx, lineY, 18f, knob); canvas.drawCircle(sx, lineY, 18f, outline)
        canvas.drawCircle(ex, lineY, 18f, knob); canvas.drawCircle(ex, lineY, 18f, outline)
        canvas.drawText("Başlangıç  ${format(startMs)}", leftX, 34f, label)
        val endText = "Bitiş  ${format(endMs)}"
        canvas.drawText(endText, max(leftX, rightX - label.measureText(endText)), 34f, label)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (durationMs <= 0L) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val sx = xFor(startMs); val ex = xFor(endMs)
                activeHandle = if (abs(event.x - sx) <= abs(event.x - ex)) 1 else 2
                parent?.requestDisallowInterceptTouchEvent(true)
                update(event.x)
                return true
            }
            MotionEvent.ACTION_MOVE -> { update(event.x); return true }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                performClick()
                return true
            }
        }
        return true
    }

    private fun update(x: Float) {
        val t = timeFor(x)
        if (activeHandle == 1) startMs = t.coerceIn(0L, (endMs - 500L).coerceAtLeast(0L))
        else endMs = t.coerceIn((startMs + 500L).coerceAtMost(durationMs), durationMs)
        onRangeChanged?.invoke(startMs, endMs)
        invalidate()
    }

    override fun performClick(): Boolean { super.performClick(); return true }
    private fun format(ms: Long): String {
        val total = ms / 1000L
        return "%02d:%02d".format(total / 60L, total % 60L)
    }
}
