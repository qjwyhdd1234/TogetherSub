package com.togethersub.app.service

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.widget.FrameLayout
import android.widget.TextView
import com.togethersub.app.model.AppSettings
import com.togethersub.app.ui.i18n.AppI18n
import com.togethersub.app.ui.i18n.UiStrings
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Floating monolingual translated subtitle overlay bar.
 * Displays ONLY the translated target language text to minimize occlusion over Togetherly.
 */
@SuppressLint("ViewConstructor")
class SubtitleBarView(
    context: Context,
    private val onPositionMoving: (x: Int, y: Int) -> Unit,
    private val onPositionCommitted: (x: Int, y: Int) -> Unit
) : FrameLayout(context) {

    private val density = resources.displayMetrics.density
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var screenWidth = resources.displayMetrics.widthPixels
    private var screenHeight = resources.displayMetrics.heightPixels

    private var currentX = 0
    private var currentY = 0
    private var downRawX = 0f
    private var downRawY = 0f
    private var startX = 0
    private var startY = 0
    private var didDragMove = false

    var isLocked: Boolean = false
    private var uiStrings: UiStrings = AppI18n.ZH

    private val bgDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = 12f * density
        setColor(Color.argb(190, 12, 14, 24))
    }

    private val subtitleTextView = TextView(context).apply {
        setTextColor(Color.WHITE)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        gravity = Gravity.CENTER
        ellipsize = TextUtils.TruncateAt.END
        maxLines = 3
        setShadowLayer(4f, 0f, 1.5f, Color.BLACK)
        setPadding(
            (16f * density).roundToInt(),
            (8f * density).roundToInt(),
            (16f * density).roundToInt(),
            (8f * density).roundToInt()
        )
        background = bgDrawable
    }

    init {
        val lp = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER)
        addView(subtitleTextView, lp)
        subtitleTextView.text = "译文将显示在这里（可拖动位置）"
    }

    fun updateScreenSize(width: Int, height: Int) {
        screenWidth = width
        screenHeight = height
        subtitleTextView.minWidth = (180f * density).roundToInt().coerceAtMost((width * 0.7f).roundToInt())
        subtitleTextView.maxWidth = (width * 0.90f).roundToInt()
    }

    fun syncCoordinates(x: Int, y: Int) {
        currentX = x
        currentY = y
    }

    fun applyStyle(settings: AppSettings) {
        isLocked = settings.overlayLocked
        uiStrings = AppI18n.forSetting(settings.uiLanguage)
        subtitleTextView.setTextSize(TypedValue.COMPLEX_UNIT_SP, settings.subtitleFontSizeSp)
        subtitleTextView.maxLines = settings.subtitleMaxLines
        val alphaInt = (settings.subtitleBgAlpha * 255f).roundToInt().coerceIn(0, 245)
        bgDrawable.setColor(Color.argb(alphaInt, 12, 14, 24))
        bgDrawable.setStroke(
            if (settings.overlayLocked) 0 else (1f * density).roundToInt(),
            Color.argb(if (settings.overlayLocked) 0 else 80, 255, 255, 255)
        )
    }

    private var currentRenderedText: String? = null
    private var currentRenderedPaused: Boolean? = null

    fun updateSubtitle(text: String, isPaused: Boolean) {
        if (currentRenderedText == text && currentRenderedPaused == isPaused) {
            return
        }
        currentRenderedText = text
        currentRenderedPaused = isPaused
        when {
            isPaused -> {
                subtitleTextView.text = uiStrings.overlaySubPaused
                visibility = VISIBLE
            }
            text.isBlank() -> {
                if (isLocked) {
                    visibility = GONE
                } else {
                    subtitleTextView.text = uiStrings.overlaySubWaiting
                    visibility = VISIBLE
                }
            }
            else -> {
                subtitleTextView.text = text
                visibility = VISIBLE
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (isLocked) return false

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downRawX = event.rawX
                downRawY = event.rawY
                startX = currentX
                startY = currentY
                didDragMove = false
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = (event.rawX - downRawX).roundToInt()
                val dy = (event.rawY - downRawY).roundToInt()
                if (!didDragMove && abs(dx) < touchSlop && abs(dy) < touchSlop) {
                    return true
                }
                didDragMove = true
                val maxW = (screenWidth - width).coerceAtLeast(0)
                val maxH = (screenHeight - height).coerceAtLeast(0)
                currentX = (startX + dx).coerceIn(0, maxW)
                currentY = (startY + dy).coerceIn(0, maxH)
                onPositionMoving(currentX, currentY)
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (didDragMove) {
                    didDragMove = false
                    onPositionCommitted(currentX, currentY)
                }
                return true
            }
        }
        return super.onTouchEvent(event)
    }
}
