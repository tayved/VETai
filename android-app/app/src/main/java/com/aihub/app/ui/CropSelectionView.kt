package com.aihub.app.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import kotlin.math.max
import kotlin.math.min

class CropSelectionView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : View(context, attrs) {
    private val shade = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x99000000.toInt() }
    private val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE; style = Paint.Style.STROKE; strokeWidth = 3f
    }
    private val handle = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; style = Paint.Style.FILL }
    private val selection = RectF()
    private val imageArea = RectF()
    private var bitmapWidth = 0
    private var bitmapHeight = 0
    private var dragMode = 0
    private var lastX = 0f
    private var lastY = 0f
    private val hit = 42f

    fun setImageSize(width: Int, height: Int) {
        bitmapWidth = width
        bitmapHeight = height
        updateImageArea()
        selection.setEmpty()
        resetSelection()
        invalidate()
    }

    private fun updateImageArea() {
        if (width <= 0 || height <= 0 || bitmapWidth <= 0 || bitmapHeight <= 0) return
        val scale = min(width.toFloat() / bitmapWidth, height.toFloat() / bitmapHeight)
        val w = bitmapWidth * scale
        val h = bitmapHeight * scale
        val left = (width - w) / 2f
        val top = (height - h) / 2f
        imageArea.set(left, top, left + w, top + h)
    }

    private fun resetSelection() {
        if (imageArea.isEmpty) updateImageArea()
        selection.set(
            imageArea.left + imageArea.width() * .1f,
            imageArea.top + imageArea.height() * .1f,
            imageArea.right - imageArea.width() * .1f,
            imageArea.bottom - imageArea.height() * .1f
        )
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        updateImageArea()
        if (selection.isEmpty) resetSelection()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (imageArea.isEmpty) return
        canvas.drawRect(imageArea.left, imageArea.top, imageArea.right, selection.top, shade)
        canvas.drawRect(imageArea.left, selection.bottom, imageArea.right, imageArea.bottom, shade)
        canvas.drawRect(imageArea.left, selection.top, selection.left, selection.bottom, shade)
        canvas.drawRect(selection.right, selection.top, imageArea.right, selection.bottom, shade)
        canvas.drawRect(selection, border)
        val points = arrayOf(
            selection.left to selection.top, selection.centerX() to selection.top, selection.right to selection.top,
            selection.left to selection.centerY(), selection.right to selection.centerY(),
            selection.left to selection.bottom, selection.centerX() to selection.bottom, selection.right to selection.bottom
        )
        points.forEach { (x, y) -> canvas.drawCircle(x, y, 10f, handle) }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastX = event.x; lastY = event.y
                dragMode = findDragMode(event.x, event.y)
                parent?.requestDisallowInterceptTouchEvent(true)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = event.x - lastX
                val dy = event.y - lastY
                when (dragMode) {
                    1 -> { selection.left = max(imageArea.left, min(selection.right - 60f, selection.left + dx)); selection.top = max(imageArea.top, min(selection.bottom - 60f, selection.top + dy)) }
                    2 -> { selection.right = max(selection.left + 60f, min(imageArea.right, selection.right + dx)); selection.top = max(imageArea.top, min(selection.bottom - 60f, selection.top + dy)) }
                    3 -> { selection.left = max(imageArea.left, min(selection.right - 60f, selection.left + dx)); selection.bottom = max(selection.top + 60f, min(imageArea.bottom, selection.bottom + dy)) }
                    4 -> { selection.right = max(selection.left + 60f, min(imageArea.right, selection.right + dx)); selection.bottom = max(selection.top + 60f, min(imageArea.bottom, selection.bottom + dy)) }
                    5 -> {
                        val w = selection.width(); val h = selection.height()
                        val left = max(imageArea.left, min(imageArea.right - w, selection.left + dx))
                        val top = max(imageArea.top, min(imageArea.bottom - h, selection.top + dy))
                        selection.set(left, top, left + w, top + h)
                    }
                    6 -> { selection.left = max(imageArea.left, min(selection.right - 60f, selection.left + dx)) }
                    7 -> { selection.right = max(selection.left + 60f, min(imageArea.right, selection.right + dx)) }
                    8 -> { selection.top = max(imageArea.top, min(selection.bottom - 60f, selection.top + dy)) }
                    9 -> { selection.bottom = max(selection.top + 60f, min(imageArea.bottom, selection.bottom + dy)) }
                }
                lastX = event.x; lastY = event.y
                invalidate()
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                performClick()
                dragMode = 0
                return true
            }
        }
        return true
    }

    private fun findDragMode(x: Float, y: Float): Int {
        fun near(a: Float, b: Float) = kotlin.math.abs(a - b) <= hit
        return when {
            near(x, selection.left) && near(y, selection.top) -> 1
            near(x, selection.right) && near(y, selection.top) -> 2
            near(x, selection.left) && near(y, selection.bottom) -> 3
            near(x, selection.right) && near(y, selection.bottom) -> 4
            selection.contains(x, y) -> 5
            near(x, selection.left) -> 6
            near(x, selection.right) -> 7
            near(y, selection.top) -> 8
            near(y, selection.bottom) -> 9
            else -> 5
        }
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    fun getBitmapCropRect(): Rect? {
        if (bitmapWidth <= 0 || bitmapHeight <= 0 || imageArea.isEmpty) return null
        val sx = bitmapWidth / imageArea.width()
        val sy = bitmapHeight / imageArea.height()
        val left = ((selection.left - imageArea.left) * sx).toInt().coerceIn(0, bitmapWidth - 1)
        val top = ((selection.top - imageArea.top) * sy).toInt().coerceIn(0, bitmapHeight - 1)
        val right = ((selection.right - imageArea.left) * sx).toInt().coerceIn(left + 1, bitmapWidth)
        val bottom = ((selection.bottom - imageArea.top) * sy).toInt().coerceIn(top + 1, bitmapHeight)
        return Rect(left, top, right, bottom)
    }
}
