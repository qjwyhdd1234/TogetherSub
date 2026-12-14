package com.togethersub.app.service

import android.content.Context
import android.graphics.PixelFormat
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import com.togethersub.app.model.AppSettings
import com.togethersub.app.model.IntRect
import com.togethersub.app.model.NormalizedRect
import com.togethersub.app.model.SubtitleHistoryItem
import com.togethersub.app.model.SubtitlePosition
import com.togethersub.app.ocr.ImagePreprocessor
import com.togethersub.app.ui.i18n.AppI18n
import kotlin.math.abs
import kotlin.math.roundToInt

class OverlayController(
    private val context: Context,
    private val windowManager: WindowManager,
    private val onCaptureRectCommitted: (isLandscape: Boolean, rect: NormalizedRect) -> Unit,
    private val onSubtitlePosCommitted: (isLandscape: Boolean, pos: SubtitlePosition) -> Unit,
    private val onTogglePause: () -> Unit,
    private val onToggleLock: () -> Unit,
    private val onToggleBorder: () -> Unit,
    private val onToggleHistory: () -> Unit,
    private val onIdentifyShow: () -> Unit,
    private val onOpenApp: () -> Unit,
    private val onStopService: () -> Unit
) {
    private var screenWidth = 1080
    private var screenHeight = 1920
    private var isLandscape = false

    private var captureView: CaptureRegionView? = null
    private var captureParams: WindowManager.LayoutParams? = null

    private var subtitleView: SubtitleBarView? = null
    private var subtitleParams: WindowManager.LayoutParams? = null

    private var dockView: FloatingDockView? = null
    private var dockParams: WindowManager.LayoutParams? = null

    private var historyView: SubtitleHistoryView? = null
    private var historyParams: WindowManager.LayoutParams? = null

    private var currentSettings: AppSettings = AppSettings()
    private var isShowing = false

    // Thread-safe snapshots updated exclusively on Main thread so OCR loop never calls View.getLocationOnScreen off-UI
    @Volatile
    private var cachedCaptureScreenRect: IntRect? = null

    @Volatile
    private var cachedSelfOverlayRects: List<IntRect> = emptyList()

    fun show(initialWidth: Int, initialHeight: Int, settings: AppSettings) {
        screenWidth = initialWidth
        screenHeight = initialHeight
        isLandscape = initialWidth > initialHeight
        currentSettings = settings

        if (isShowing) {
            applySettings(settings)
            return
        }

        val cRect = activeNormalizedCaptureRect(settings).toPixelBounds(screenWidth, screenHeight)
        val cParams = createBaseOverlayParams(
            x = cRect.left,
            y = cRect.top,
            width = cRect.width,
            height = cRect.height,
            touchable = !settings.overlayLocked
        )
        val initialStrings = AppI18n.forSetting(settings.uiLanguage)
        val cView = CaptureRegionView(
            context = context,
            onBoundsChanged = { l, t, r, b ->
                cParams.x = l
                cParams.y = t
                cParams.width = (r - l).coerceAtLeast(100)
                cParams.height = (b - t).coerceAtLeast(48)
                safeUpdateView(captureView, cParams)
                if (currentSettings.anchorSubtitleAbove) {
                    repositionSubtitleAboveCapture(
                        IntRect(l, t, l + cParams.width, t + cParams.height)
                    )
                }
            },
            onDragFinished = { l, t, r, b ->
                val norm = NormalizedRect.fromPixelBounds(l, t, r, b, screenWidth, screenHeight)
                refreshCachedWindowRects()
                onCaptureRectCommitted(isLandscape, norm)
            }
        ).apply {
            updateScreenSize(screenWidth, screenHeight)
            syncLayoutState(cRect.left, cRect.top, cRect.width, cRect.height)
            hintLabel = initialStrings.overlayBoxHint
            isLocked = settings.overlayLocked
            isBorderHidden = effectiveBorderHidden(settings)
            addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
                refreshCachedWindowRects()
            }
        }

        val approxW = (screenWidth * 0.85f).roundToInt()
        val approxH = (48f * context.resources.displayMetrics.density).roundToInt()
        val (sX, sY) = if (settings.anchorSubtitleAbove) {
            SubtitlePosition.computeAnchoredOrigin(
                captureRect = cRect,
                subtitleWidth = approxW,
                subtitleHeight = approxH,
                screenWidth = screenWidth,
                screenHeight = screenHeight,
                gapPx = anchorGapPx(),
                edgeMarginPx = edgeMarginPx()
            )
        } else {
            val subPos = activeSubtitlePos(settings)
            val sWidth = (screenWidth * 0.90f).roundToInt()
            val x = ((screenWidth * subPos.centerXFraction) - sWidth / 2f).roundToInt()
                .coerceIn(0, (screenWidth - sWidth).coerceAtLeast(0))
            val y = (screenHeight * subPos.topYFraction).roundToInt()
                .coerceIn(0, (screenHeight - 120).coerceAtLeast(0))
            x to y
        }

        val sParams = createBaseOverlayParams(
            x = sX,
            y = sY,
            width = WindowManager.LayoutParams.WRAP_CONTENT,
            height = WindowManager.LayoutParams.WRAP_CONTENT,
            touchable = !settings.overlayLocked
        )
        val sView = SubtitleBarView(
            context = context,
            onPositionMoving = { x, y ->
                sParams.x = x
                sParams.y = y
                safeUpdateView(subtitleView, sParams)
            },
            onPositionCommitted = { x, y ->
                val centerFrac = (x + (subtitleView?.width ?: approxW) / 2f) / screenWidth.toFloat()
                val topFrac = y.toFloat() / screenHeight.toFloat()
                onSubtitlePosCommitted(isLandscape, SubtitlePosition(centerFrac, topFrac).clamped())
            }
        ).apply {
            updateScreenSize(screenWidth, screenHeight)
            syncCoordinates(sX, sY)
            applyStyle(settings)
            addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
                refreshCachedWindowRects()
                if (currentSettings.anchorSubtitleAbove && width > 0 && height > 0) {
                    post {
                        if (isShowing && currentSettings.anchorSubtitleAbove && width > 0 && height > 0) {
                            repositionSubtitleAboveCapture(currentCaptureRectForAnchor(currentSettings))
                            refreshCachedWindowRects()
                        }
                    }
                }
            }
        }

        val dX = (16f * context.resources.displayMetrics.density).roundToInt()
        val dY = (screenHeight * 0.16f).roundToInt()
        val dParams = createBaseOverlayParams(
            x = dX,
            y = dY,
            width = WindowManager.LayoutParams.WRAP_CONTENT,
            height = WindowManager.LayoutParams.WRAP_CONTENT,
            touchable = true
        )
        val dView = FloatingDockView(
            context = context,
            onMove = { x, y ->
                dParams.x = x
                dParams.y = y
                safeUpdateView(dockView, dParams)
            },
            onTogglePause = onTogglePause,
            onToggleLock = onToggleLock,
            onToggleBorder = onToggleBorder,
            onToggleHistory = onToggleHistory,
            onIdentifyShow = onIdentifyShow,
            onOpenApp = onOpenApp,
            onStopService = onStopService
        ).apply {
            updateScreenSize(screenWidth, screenHeight)
            syncPosition(dX, dY)
            updateStates(
                isPaused = false,
                isLocked = settings.overlayLocked,
                isBorderHidden = effectiveBorderHidden(settings),
                showHistory = settings.showHistoryOverlay,
                strings = initialStrings
            )
        }

        val hView = SubtitleHistoryView(
            context = context,
            onMove = { x, y ->
                historyParams?.let { hp ->
                    hp.x = x
                    hp.y = y
                    safeUpdateView(historyView, hp)
                    refreshCachedWindowRects()
                }
            },
            onCloseRequested = onToggleHistory
        )
        val hWidth = hView.recommendedWidthPx(screenWidth, screenHeight)
        val hMargin = (8f * context.resources.displayMetrics.density).roundToInt()
        val hX = (screenWidth - hWidth - hMargin).coerceAtLeast(0)
        val hY = (screenHeight * 0.14f).roundToInt()
        val hParams = createBaseOverlayParams(
            x = hX,
            y = hY,
            width = hWidth,
            height = WindowManager.LayoutParams.WRAP_CONTENT,
            touchable = !settings.overlayLocked
        )
        hView.apply {
            updateScreenSize(screenWidth, screenHeight)
            syncCoordinates(hX, hY)
            applySettings(settings)
            addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
                refreshCachedWindowRects()
            }
        }

        captureView = cView
        captureParams = cParams
        subtitleView = sView
        subtitleParams = sParams
        dockView = dView
        dockParams = dParams
        historyView = hView
        historyParams = hParams

        windowManager.addView(cView, cParams)
        windowManager.addView(sView, sParams)
        windowManager.addView(hView, hParams)
        windowManager.addView(dView, dParams)
        isShowing = true
        cView.post { refreshCachedWindowRects() }
    }

    fun onScreenSizeChanged(width: Int, height: Int, settings: AppSettings) {
        if (!isShowing) return
        screenWidth = width
        screenHeight = height
        isLandscape = width > height
        currentSettings = settings

        captureView?.updateScreenSize(width, height)
        subtitleView?.updateScreenSize(width, height)
        dockView?.updateScreenSize(width, height)
        historyView?.let { hv ->
            hv.updateScreenSize(width, height)
            historyParams?.let { hp ->
                val hWidth = hv.recommendedWidthPx(width, height)
                val hMargin = (8f * context.resources.displayMetrics.density).roundToInt()
                hp.width = hWidth
                hp.x = (width - hWidth - hMargin).coerceAtLeast(0)
                hp.y = (height * 0.14f).roundToInt()
                hv.syncCoordinates(hp.x, hp.y)
                safeUpdateView(hv, hp)
            }
        }

        val cRect = activeNormalizedCaptureRect(settings).toPixelBounds(width, height)
        captureParams?.let { cp ->
            cp.x = cRect.left
            cp.y = cRect.top
            cp.width = cRect.width
            cp.height = cRect.height
            captureView?.syncLayoutState(cRect.left, cRect.top, cRect.width, cRect.height)
            safeUpdateView(captureView, cp)
        }

        if (settings.anchorSubtitleAbove) {
            repositionSubtitleAboveCapture(cRect)
        } else {
            val subPos = activeSubtitlePos(settings)
            subtitleParams?.let { sp ->
                val approxW = (subtitleView?.width ?: (width * 0.8f).roundToInt())
                val sx = ((width * subPos.centerXFraction) - approxW / 2f).roundToInt()
                    .coerceIn(0, (width - approxW).coerceAtLeast(0))
                val sy = (height * subPos.topYFraction).roundToInt()
                    .coerceIn(0, (height - 100).coerceAtLeast(0))
                sp.x = sx
                sp.y = sy
                subtitleView?.syncCoordinates(sx, sy)
                safeUpdateView(subtitleView, sp)
            }
        }
    }

    fun applySettings(settings: AppSettings, isPaused: Boolean = false) {
        if (!isShowing) return
        currentSettings = settings
        val strings = AppI18n.forSetting(settings.uiLanguage)

        val borderHiddenNow = effectiveBorderHidden(settings)
        captureView?.hintLabel = strings.overlayBoxHint
        captureView?.isLocked = settings.overlayLocked
        captureView?.isBorderHidden = borderHiddenNow
        captureParams?.let { cp ->
            cp.flags = buildFlags(touchable = !settings.overlayLocked)
            safeUpdateView(captureView, cp)
        }

        subtitleView?.applyStyle(settings)
        subtitleParams?.let { sp ->
            sp.flags = buildFlags(touchable = !settings.overlayLocked)
            safeUpdateView(subtitleView, sp)
        }

        historyView?.applySettings(settings)
        historyParams?.let { hp ->
            hp.flags = buildFlags(touchable = !settings.overlayLocked)
            safeUpdateView(historyView, hp)
        }

        if (settings.anchorSubtitleAbove) {
            repositionSubtitleAboveCapture(currentCaptureRectForAnchor(settings))
        }

        dockView?.updateStates(
            isPaused = isPaused,
            isLocked = settings.overlayLocked,
            isBorderHidden = borderHiddenNow,
            showHistory = settings.showHistoryOverlay,
            strings = strings
        )
        captureView?.post { refreshCachedWindowRects() }
    }

    fun updateSubtitle(text: String, isPaused: Boolean, sourceText: String = "") {
        subtitleView?.updateSubtitle(text, isPaused, sourceText)
        subtitleView?.post { refreshCachedWindowRects() }
    }

    fun updateHistory(items: List<SubtitleHistoryItem>) {
        historyView?.updateItems(items)
        historyView?.post { refreshCachedWindowRects() }
    }

    fun getActiveCapturePixelRect(settings: AppSettings): IntRect {
        val raw = cachedCaptureScreenRect ?: run {
            val cp = captureParams
            if (cp != null && cp.width > 0 && cp.height > 0) {
                IntRect(cp.x, cp.y, cp.x + cp.width, cp.y + cp.height)
            } else {
                activeNormalizedCaptureRect(settings).toPixelBounds(screenWidth, screenHeight)
            }
        }
        return if (effectiveBorderHidden(settings)) {
            raw
        } else {
            val insetPx = (4f * context.resources.displayMetrics.density).roundToInt()
            ImagePreprocessor.insetRect(raw, insetPx)
        }
    }

    private fun effectiveBorderHidden(settings: AppSettings): Boolean {
        // Locking for distraction-free viewing automatically hides the dashed blue frame
        return settings.borderHidden || settings.overlayLocked
    }

    fun getSelfOverlayRects(): List<IntRect> {
        return cachedSelfOverlayRects
    }

    private fun refreshCachedWindowRects() {
        val loc = IntArray(2)
        val cv = captureView
        cachedCaptureScreenRect = if (cv != null && cv.isAttachedToWindow && cv.width > 0 && cv.height > 0) {
            cv.getLocationOnScreen(loc)
            IntRect(loc[0], loc[1], loc[0] + cv.width, loc[1] + cv.height)
        } else {
            captureParams?.takeIf { it.width > 0 && it.height > 0 }?.let { cp ->
                IntRect(cp.x, cp.y, cp.x + cp.width, cp.y + cp.height)
            }
        }

        val list = mutableListOf<IntRect>()
        subtitleView?.let { v ->
            if (v.isAttachedToWindow && v.visibility == View.VISIBLE && v.width > 0 && v.height > 0) {
                v.getLocationOnScreen(loc)
                list.add(IntRect(loc[0], loc[1], loc[0] + v.width, loc[1] + v.height))
            }
        }
        dockView?.let { v ->
            if (v.isAttachedToWindow && v.visibility == View.VISIBLE && v.width > 0 && v.height > 0) {
                v.getLocationOnScreen(loc)
                list.add(IntRect(loc[0], loc[1], loc[0] + v.width, loc[1] + v.height))
            }
        }
        historyView?.let { v ->
            if (v.isAttachedToWindow && v.visibility == View.VISIBLE && v.width > 0 && v.height > 0) {
                v.getLocationOnScreen(loc)
                list.add(IntRect(loc[0], loc[1], loc[0] + v.width, loc[1] + v.height))
            }
        }
        if (cv != null && cv.isAttachedToWindow && !effectiveBorderHidden(currentSettings) &&
            cv.width > 0 && cv.height > 0
        ) {
            cv.getLocationOnScreen(loc)
            val knobSize = (20f * context.resources.displayMetrics.density).roundToInt()
            list.add(
                IntRect(
                    (loc[0] + cv.width - knobSize).coerceAtLeast(loc[0]),
                    (loc[1] + cv.height - knobSize).coerceAtLeast(loc[1]),
                    loc[0] + cv.width,
                    loc[1] + cv.height
                )
            )
        }
        cachedSelfOverlayRects = list
    }

    fun hide() {
        if (!isShowing) return
        listOf(captureView, subtitleView, historyView, dockView).forEach { v ->
            if (v != null) runCatching { windowManager.removeViewImmediate(v) }
        }
        captureView = null
        subtitleView = null
        historyView = null
        dockView = null
        cachedCaptureScreenRect = null
        cachedSelfOverlayRects = emptyList()
        isShowing = false
    }

    private fun currentCaptureRectForAnchor(settings: AppSettings): IntRect {
        val cp = captureParams
        return if (cp != null && cp.width > 0 && cp.height > 0) {
            IntRect(cp.x, cp.y, cp.x + cp.width, cp.y + cp.height)
        } else {
            activeNormalizedCaptureRect(settings).toPixelBounds(screenWidth, screenHeight)
        }
    }

    private fun repositionSubtitleAboveCapture(captureRect: IntRect) {
        val sv = subtitleView ?: return
        val sp = subtitleParams ?: return
        val measuredW = sv.width.takeIf { it > 0 } ?: (screenWidth * 0.85f).roundToInt()
        val measuredH = sv.height.takeIf { it > 0 } ?: (48f * context.resources.displayMetrics.density).roundToInt()
        val (newX, newY) = SubtitlePosition.computeAnchoredOrigin(
            captureRect = captureRect,
            subtitleWidth = measuredW,
            subtitleHeight = measuredH,
            screenWidth = screenWidth,
            screenHeight = screenHeight,
            gapPx = anchorGapPx(),
            edgeMarginPx = edgeMarginPx()
        )
        if (abs(sp.x - newX) >= 3 || abs(sp.y - newY) >= 2) {
            sv.syncCoordinates(newX, newY)
            sp.x = newX
            sp.y = newY
            safeUpdateView(sv, sp)
        } else {
            sv.syncCoordinates(sp.x, sp.y)
        }
    }

    private fun anchorGapPx(): Int = (8f * context.resources.displayMetrics.density).roundToInt()

    private fun edgeMarginPx(): Int = (8f * context.resources.displayMetrics.density).roundToInt()

    private fun activeNormalizedCaptureRect(settings: AppSettings): NormalizedRect {
        return if (isLandscape) settings.landscapeCaptureRect else settings.portraitCaptureRect
    }

    private fun activeSubtitlePos(settings: AppSettings): SubtitlePosition {
        return if (isLandscape) settings.landscapeSubtitlePos else settings.portraitSubtitlePos
    }

    private fun createBaseOverlayParams(
        x: Int,
        y: Int,
        width: Int,
        height: Int,
        touchable: Boolean
    ): WindowManager.LayoutParams {
        return WindowManager.LayoutParams(
            width,
            height,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            buildFlags(touchable),
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            this.x = x
            this.y = y
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
    }

    private fun buildFlags(touchable: Boolean): Int {
        var flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
        if (!touchable) {
            flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        }
        return flags
    }

    private fun safeUpdateView(view: View?, params: WindowManager.LayoutParams) {
        if (view != null && view.isAttachedToWindow) {
            runCatching { windowManager.updateViewLayout(view, params) }
        }
    }
}
