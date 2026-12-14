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
import android.widget.LinearLayout
import android.widget.TextView
import com.togethersub.app.model.AppSettings
import com.togethersub.app.model.SubtitleHistoryItem
import com.togethersub.app.model.UiLanguage
import com.togethersub.app.ui.i18n.AppI18n
import com.togethersub.app.ui.i18n.UiStrings
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Compact, translucent side-edge floating dialog showing the last 4 translated lines for quick
 * catch-up during fast sitcom dialogue. Draggable when unlocked; fully touch-passthrough when locked.
 */
@SuppressLint("ViewConstructor")
class SubtitleHistoryView(
    context: Context,
    private val onMove: (x: Int, y: Int) -> Unit,
    private val onCloseRequested: () -> Unit
) : LinearLayout(context) {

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
    private var didDrag = false

    private var isLocked = false
    private var isEnabledBySetting = true
    private var showSourceSnippet = false
    private var uiStrings: UiStrings = AppI18n.forSetting(UiLanguage.SYSTEM)
    private var cachedItems: List<SubtitleHistoryItem> = emptyList()

    private val bgDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = 12f * density
        setColor(Color.argb(82, 10, 14, 24))
        setStroke((0.8f * density).roundToInt().coerceAtLeast(1), Color.argb(62, 255, 255, 255))
    }

    private val titleView = TextView(context).apply {
        text = uiStrings.historyBoxTitle
        setTextColor(Color.argb(185, 180, 215, 255))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
        typeface = Typeface.DEFAULT_BOLD
        setShadowLayer(2.5f, 0f, 1f, Color.argb(210, 0, 0, 0))
    }

    private val closeView = TextView(context).apply {
        text = "×"
        setTextColor(Color.argb(190, 255, 255, 255))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        typeface = Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER
        val hPad = (6f * density).roundToInt()
        setPadding(hPad, 0, hPad, 0)
        setOnClickListener {
            if (!isLocked) onCloseRequested()
        }
    }

    private val headerRow = LinearLayout(context).apply {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        addView(titleView, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        addView(closeView, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        setPadding(0, 0, 0, (3f * density).roundToInt())
    }

    private val listContainer = LinearLayout(context).apply {
        orientation = VERTICAL
    }

    init {
        orientation = VERTICAL
        background = bgDrawable
        val hPad = (9f * density).roundToInt()
        val vPad = (6f * density).roundToInt()
        setPadding(hPad, vPad, hPad, vPad)
        addView(headerRow, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(listContainer, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        visibility = GONE
    }

    fun recommendedWidthPx(width: Int, height: Int): Int {
        val isLandscape = width > height
        val frac = if (isLandscape) 0.25f else 0.42f
        val maxDp = if (isLandscape) 210f else 172f
        return minOf((width * frac).roundToInt(), (maxDp * density).roundToInt())
            .coerceAtLeast((124f * density).roundToInt())
    }

    fun updateScreenSize(width: Int, height: Int) {
        screenWidth = width
        screenHeight = height
    }

    fun syncCoordinates(x: Int, y: Int) {
        currentX = x
        currentY = y
    }

    fun applySettings(settings: AppSettings) {
        isLocked = settings.overlayLocked
        isEnabledBySetting = settings.showHistoryOverlay
        showSourceSnippet = settings.showSourceTextInOverlay
        uiStrings = AppI18n.forSetting(settings.uiLanguage)
        titleView.text = uiStrings.historyBoxTitle
        closeView.visibility = if (isLocked) GONE else VISIBLE
        bgDrawable.setStroke(
            if (isLocked) 0 else (0.8f * density).roundToInt().coerceAtLeast(1),
            Color.argb(if (isLocked) 0 else 65, 255, 255, 255)
        )
        renderItems()
    }

    fun updateItems(items: List<SubtitleHistoryItem>) {
        if (cachedItems == items) return
        cachedItems = items.takeLast(MAX_VISIBLE_ITEMS)
        renderItems()
    }

    private fun renderItems() {
        if (!isEnabledBySetting || cachedItems.isEmpty()) {
            visibility = GONE
            return
        }
        visibility = VISIBLE
        listContainer.removeAllViews()
        val count = cachedItems.size
        cachedItems.forEachIndexed { idx, item ->
            val alpha = when {
                idx == count - 1 -> 248
                idx == count - 2 -> 215
                idx == count - 3 -> 182
                else -> 150
            }
            val tv = TextView(context).apply {
                text = if (showSourceSnippet && item.sourceText.isNotBlank()) {
                    "${item.translatedText}\n${item.sourceText.replace("\n", " ").take(26)}"
                } else {
                    item.translatedText
                }
                setTextColor(Color.argb(alpha, 255, 255, 255))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                maxLines = if (showSourceSnippet) 3 else 2
                ellipsize = TextUtils.TruncateAt.END
                setShadowLayer(3.5f, 0f, 1.2f, Color.argb(235, 0, 0, 0))
                if (idx > 0) {
                    setPadding(0, (3f * density).roundToInt(), 0, 0)
                }
            }
            listContainer.addView(tv, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (isLocked) return false
        return when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downRawX = ev.rawX
                downRawY = ev.rawY
                startX = currentX
                startY = currentY
                didDrag = false
                false
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = abs(ev.rawX - downRawX)
                val dy = abs(ev.rawY - downRawY)
                if (dx > touchSlop || dy > touchSlop) {
                    didDrag = true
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
        if (isLocked) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downRawX = event.rawX
                downRawY = event.rawY
                startX = currentX
                startY = currentY
                didDrag = false
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = (event.rawX - downRawX).roundToInt()
                val dy = (event.rawY - downRawY).roundToInt()
                if (!didDrag && abs(dx) < touchSlop && abs(dy) < touchSlop) return true
                didDrag = true
                val maxW = (screenWidth - width).coerceAtLeast(0)
                val maxH = (screenHeight - height).coerceAtLeast(0)
                currentX = (startX + dx).coerceIn(0, maxW)
                currentY = (startY + dy).coerceIn(0, maxH)
                onMove(currentX, currentY)
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                didDrag = false
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    companion object {
        private const val MAX_VISIBLE_ITEMS = 4
    }
}
