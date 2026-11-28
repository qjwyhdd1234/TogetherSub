package com.togethersub.app.service

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import kotlin.math.roundToInt

/**
 * Semi-transparent draggable & resizable OCR crop frame placed over Togetherly's subtitles.
 */
@SuppressLint("ViewConstructor")
class CaptureRegionView(
    context: Context,
    private val onBoundsChanged: (left: Int, top: Int, right: Int, bottom: Int) -> Unit,
    private val onDragFinished: (left: Int, top: Int, right: Int, bottom: Int) -> Unit
) : View(context) {

    private enum class DragMode { NONE, MOVE, RESIZE_BR }

    private val density = resources.displayMetrics.density
    private val handleRadiusPx = 18f * density
    private val minWidthPx = (96f * density).roundToInt()
    private val minHeightPx = (40f * density).roundToInt()

    private var screenWidth = resources.displayMetrics.widthPixels
    private var screenHeight = resources.displayMetrics.heightPixels

    private var currentX = 0
    private var currentY = 0
    private var currentW = 400
    private var currentH = 120

    private var dragMode = DragMode.NONE
    private var downRawX = 0f
    private var downRawY = 0f
    private var startX = 0
    private var startY = 0
    private var startW = 0
    private var startH = 0

    var hintLabel: String = "字幕识别区 · 可拖拽/缩放"
        set(value) {
            field = value
            invalidate()
        }

    var isLocked: Boolean = false
        set(value) {
            field = value
            invalidate()
        }

    var isBorderHidden: Boolean = false
        set(value) {
            field = value
            visibility = if (value) INVISIBLE else VISIBLE
        }

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(10, 91, 124, 250)
        style = Paint.Style.FILL
    }

    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(220, 91, 178, 255)
        style = Paint.Style.STROKE
        strokeWidth = 2.5f * density
        pathEffect = DashPathEffect(floatArrayOf(12f * density, 6f * density), 0f)
    }

    private val lockedBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(110, 91, 178, 255)
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * density
    }

    private val cornerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(91, 178, 255)
        style = Paint.Style.STROKE
        strokeWidth = 3.5f * density
        strokeCap = Paint.Cap.ROUND
    }

    private val handlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(91, 178, 255)
        style = Paint.Style.FILL
    }

    private val handleStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * density
    }

    fun updateScreenSize(width: Int, height: Int) {
        screenWidth = width
        screenHeight = height
    }

    fun syncLayoutState(x: Int, y: Int, w: Int, h: Int) {
        currentX = x
        currentY = y
        currentW = w
        currentH = h
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (isBorderHidden) return

        val pad = 2f * density
        val rect = RectF(pad, pad, width - pad, height - pad)
        canvas.drawRoundRect(rect, 8f * density, 8f * density, fillPaint)
        canvas.drawRoundRect(
            rect,
            8f * density,
            8f * density,
            if (isLocked) lockedBorderPaint else borderPaint
        )

        if (!isLocked) {
            val arm = 16f * density
            val l = pad
            val t = pad
            val r = width - pad
            val b = height - pad
            // Corner brackets (keeps crop interior 100% clear of text labels)
            canvas.drawLine(l, t + arm, l, t, cornerPaint)
            canvas.drawLine(l, t, l + arm, t, cornerPaint)
            canvas.drawLine(r - arm, t, r, t, cornerPaint)
            canvas.drawLine(r, t, r, t + arm, cornerPaint)
            canvas.drawLine(l, b - arm, l, b, cornerPaint)
            canvas.drawLine(l, b, l + arm, b, cornerPaint)

            // Bottom-right resize knob
            val cx = width - 10f * density
            val cy = height - 10f * density
            canvas.drawCircle(cx, cy, 8f * density, handlePaint)
            canvas.drawCircle(cx, cy, 8f * density, handleStrokePaint)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (isLocked || isBorderHidden) return false

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downRawX = event.rawX
                downRawY = event.rawY
                startX = currentX
                startY = currentY
                startW = currentW
                startH = currentH

                val nearBottomRight = event.x >= width - handleRadiusPx * 1.8f &&
                    event.y >= height - handleRadiusPx * 1.8f
                dragMode = if (nearBottomRight) DragMode.RESIZE_BR else DragMode.MOVE
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                val dx = (event.rawX - downRawX).roundToInt()
                val dy = (event.rawY - downRawY).roundToInt()
                when (dragMode) {
                    DragMode.MOVE -> {
                        currentX = (startX + dx).coerceIn(0, (screenWidth - currentW).coerceAtLeast(0))
                        currentY = (startY + dy).coerceIn(0, (screenHeight - currentH).coerceAtLeast(0))
                    }
                    DragMode.RESIZE_BR -> {
                        currentW = (startW + dx).coerceIn(minWidthPx, (screenWidth - currentX).coerceAtLeast(minWidthPx))
                        currentH = (startH + dy).coerceIn(minHeightPx, (screenHeight - currentY).coerceAtLeast(minHeightPx))
                    }
                    DragMode.NONE -> return false
                }
                onBoundsChanged(currentX, currentY, currentX + currentW, currentY + currentH)
                return true
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (dragMode != DragMode.NONE) {
                    dragMode = DragMode.NONE
                    onDragFinished(currentX, currentY, currentX + currentW, currentY + currentH)
                }
                return true
            }
        }
        return super.onTouchEvent(event)
    }
}
