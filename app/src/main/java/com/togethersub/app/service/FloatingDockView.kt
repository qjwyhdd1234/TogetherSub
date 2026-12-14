package com.togethersub.app.service

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.widget.LinearLayout
import android.widget.TextView
import com.togethersub.app.ui.i18n.UiStrings
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Compact draggable floating action pill so the user can toggle pause, lock pass-through,
 * hide OCR borders, or stop the service without leaving Togetherly.
 */
@SuppressLint("ViewConstructor")
class FloatingDockView(
    context: Context,
    private val onMove: (x: Int, y: Int) -> Unit,
    private val onTogglePause: () -> Unit,
    private val onToggleLock: () -> Unit,
    private val onToggleBorder: () -> Unit,
    private val onToggleHistory: () -> Unit,
    private val onIdentifyShow: () -> Unit,
    private val onOpenApp: () -> Unit,
    private val onStopService: () -> Unit
) : LinearLayout(context) {

    private val density = resources.displayMetrics.density
    private var screenWidth = resources.displayMetrics.widthPixels
    private var screenHeight = resources.displayMetrics.heightPixels

    private var currentX = 0
    private var currentY = 0
    private var downRawX = 0f
    private var downRawY = 0f
    private var startX = 0
    private var startY = 0
    private var moved = false
    private var expanded = false

    private val mainPill = buildChip("译", highlight = true)
    private val pauseBtn = buildChip("暂停")
    private val lockBtn = buildChip("锁定")
    private val borderBtn = buildChip("隐框")
    private val historyBtn = buildChip("回看")
    private val showScanBtn = buildChip("识剧")
    private val homeBtn = buildChip("设置")
    private val stopBtn = buildChip("关闭")

    private val actionRow = LinearLayout(context).apply {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        visibility = GONE
        addView(pauseBtn)
        addView(lockBtn)
        addView(borderBtn)
        addView(historyBtn)
        addView(showScanBtn)
        addView(homeBtn)
        addView(stopBtn)
    }

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        val pad = (4f * density).roundToInt()
        setPadding(pad, pad, pad, pad)
        background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 22f * density
            setColor(Color.argb(210, 20, 24, 44))
            setStroke((1f * density).roundToInt(), Color.argb(120, 91, 178, 255))
        }

        addView(mainPill)
        addView(actionRow)

        pauseBtn.setOnClickListener { onTogglePause() }
        lockBtn.setOnClickListener { onToggleLock() }
        borderBtn.setOnClickListener { onToggleBorder() }
        historyBtn.setOnClickListener { onToggleHistory() }
        showScanBtn.setOnClickListener { onIdentifyShow() }
        homeBtn.setOnClickListener { onOpenApp() }
        stopBtn.setOnClickListener { onStopService() }
    }

    fun updateScreenSize(width: Int, height: Int) {
        screenWidth = width
        screenHeight = height
    }

    fun syncPosition(x: Int, y: Int) {
        currentX = x
        currentY = y
    }

    fun updateStates(
        isPaused: Boolean,
        isLocked: Boolean,
        isBorderHidden: Boolean,
        showHistory: Boolean,
        strings: UiStrings
    ) {
        pauseBtn.text = if (isPaused) strings.resumeButton else strings.pauseButton
        lockBtn.text = if (isLocked) strings.unlockButton else strings.lockButton
        borderBtn.text = if (isBorderHidden) strings.showBorderButton else strings.hideBorderButton
        historyBtn.text = if (showHistory) strings.dockHistoryOn else strings.dockHistoryOff
        showScanBtn.text = strings.dockIdentifyShow
        homeBtn.text = strings.dockSettings
        stopBtn.text = strings.dockStop
        mainPill.text = if (isPaused) strings.dockPillPaused else strings.dockPillActive
    }

    private fun buildChip(label: String, highlight: Boolean = false): TextView {
        return TextView(context).apply {
            text = label
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            val hPad = (7f * density).roundToInt()
            val vPad = (5.5f * density).roundToInt()
            setPadding(hPad, vPad, hPad, vPad)
            if (highlight) {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.rgb(91, 124, 250))
                }
                minWidth = (30f * density).roundToInt()
                minHeight = (30f * density).roundToInt()
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        return when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downRawX = ev.rawX
                downRawY = ev.rawY
                startX = currentX
                startY = currentY
                moved = false
                false
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = abs(ev.rawX - downRawX)
                val dy = abs(ev.rawY - downRawY)
                if (dx > 8f * density || dy > 8f * density) {
                    moved = true
                    true
                } else {
                    false
                }
            }
            else -> false
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downRawX = event.rawX
                downRawY = event.rawY
                startX = currentX
                startY = currentY
                moved = false
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = (event.rawX - downRawX).roundToInt()
                val dy = (event.rawY - downRawY).roundToInt()
                if (abs(dx) > 6 || abs(dy) > 6) moved = true
                if (moved) {
                    currentX = (startX + dx).coerceIn(0, (screenWidth - width).coerceAtLeast(0))
                    currentY = (startY + dy).coerceIn(0, (screenHeight - height).coerceAtLeast(0))
                    onMove(currentX, currentY)
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                if (!moved) {
                    expanded = !expanded
                    actionRow.visibility = if (expanded) VISIBLE else GONE
                }
                return true
            }
        }
        return super.onTouchEvent(event)
    }
}
