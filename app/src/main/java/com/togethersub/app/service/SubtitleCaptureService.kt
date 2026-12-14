package com.togethersub.app.service

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.DisplayMetrics
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import com.togethersub.app.MainActivity
import com.togethersub.app.R
import com.togethersub.app.TogetherSubApp
import com.togethersub.app.model.AppLanguage
import com.togethersub.app.model.AppSettings
import com.togethersub.app.ocr.ImagePreprocessor
import com.togethersub.app.ocr.OcrOutput
import com.togethersub.app.ocr.OcrTextPostProcessor
import com.togethersub.app.ui.i18n.AppI18n
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

class SubtitleCaptureService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val app by lazy { application as TogetherSubApp }
    private val container by lazy { app.container }

    private lateinit var windowManager: WindowManager
    private lateinit var overlayController: OverlayController

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var captureBufferBitmap: Bitmap? = null

    private var currentSettings = AppSettings()
    private var isPaused = false
    private var captureJob: Job? = null
    private var translateJob: Job? = null
    private var settingsJob: Job? = null
    private var showIdentifyJob: Job? = null
    private val translationSeq = AtomicLong(0L)

    private var prevCroppedBitmap: Bitmap? = null
    @Volatile
    private var pendingFullScreenScan: Boolean = false
    @Volatile
    private var pendingFullScreenScanManual: Boolean = false
    @Volatile
    private var autoDialogueIdentifyTried: Boolean = false
    private val recentDialogueForShowId = ArrayDeque<String>(10)

    private var screenWidth = 1080
    private var screenHeight = 1920
    private var screenDensityDpi = 420

    private var lastFrameSignature: FloatArray? = null
    @Volatile
    private var activeSourceText: String = ""
    private var pendingCandidateText: String = ""
    private var pendingCandidateLang: AppLanguage? = null
    private var pendingCandidateEngine: String = ""
    private var pendingCandidateScore: Double = -1.0
    private var pendingCandidateSeenAtMs: Long = 0L
    private var fastConfirmNeeded: Boolean = false
    private var emptyFramesCount = 0
    private var blackFramesCount = 0
    private var lastOcrAttemptAtMs = 0L
    private var lastPreviewUpdateAtMs = 0L
    @Volatile
    private var lastFailedSourceText: String = ""
    @Volatile
    private var lastFailedAtMs: Long = 0L
    private var lastPairKey: String = ""

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        refreshScreenMetrics()

        overlayController = OverlayController(
            context = this,
            windowManager = windowManager,
            onCaptureRectCommitted = { isLandscape, rect ->
                serviceScope.launch {
                    container.settingsRepository.updateSettings { prev ->
                        if (isLandscape) prev.copy(landscapeCaptureRect = rect)
                        else prev.copy(portraitCaptureRect = rect)
                    }
                    resetRecognitionState(clearContext = false)
                }
            },
            onSubtitlePosCommitted = { isLandscape, pos ->
                serviceScope.launch {
                    container.settingsRepository.updateSettings { prev ->
                        val detached = prev.copy(anchorSubtitleAbove = false)
                        if (isLandscape) detached.copy(landscapeSubtitlePos = pos)
                        else detached.copy(portraitSubtitlePos = pos)
                    }
                }
            },
            onTogglePause = { togglePause() },
            onToggleLock = {
                serviceScope.launch {
                    container.settingsRepository.updateSettings { it.copy(overlayLocked = !it.overlayLocked) }
                }
            },
            onToggleBorder = {
                serviceScope.launch {
                    container.settingsRepository.updateSettings { it.copy(borderHidden = !it.borderHidden) }
                }
            },
            onToggleHistory = {
                serviceScope.launch {
                    container.settingsRepository.updateSettings { it.copy(showHistoryOverlay = !it.showHistoryOverlay) }
                }
            },
            onIdentifyShow = {
                requestFullScreenShowScan(manual = true)
            },
            onOpenApp = {
                val openIntent = Intent(this, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                }
                startActivity(openIntent)
            },
            onStopService = { stopSelfAndCleanup() }
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopSelfAndCleanup()
                return START_NOT_STICKY
            }
            ACTION_TOGGLE_PAUSE -> {
                togglePause()
                return START_NOT_STICKY
            }
            ACTION_IDENTIFY_SHOW -> {
                requestFullScreenShowScan(manual = true)
                return START_NOT_STICKY
            }
        }

        ensureNotificationChannel()
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }

        val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
            ?: Activity.RESULT_CANCELED
        val resultData: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent?.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent?.getParcelableExtra(EXTRA_RESULT_DATA)
        }

        if (resultCode != Activity.RESULT_OK || resultData == null) {
            updateError("未获取屏幕采集授权，服务已退出")
            stopSelfAndCleanup()
            return START_NOT_STICKY
        }

        startProjectionPipeline(resultCode, resultData)
        return START_NOT_STICKY
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        refreshScreenMetrics()
        rebuildImageReaderAndResizeDisplay()
        overlayController.onScreenSizeChanged(screenWidth, screenHeight, currentSettings)
        resetRecognitionState(clearContext = false)
    }

    private fun resetRecognitionState(clearContext: Boolean) {
        translationSeq.incrementAndGet()
        translateJob?.cancel()
        translateJob = null
        lastFrameSignature = null
        recyclePrevCrop()
        activeSourceText = ""
        pendingCandidateText = ""
        pendingCandidateScore = -1.0
        fastConfirmNeeded = false
        emptyFramesCount = 0
        blackFramesCount = 0
        lastOcrAttemptAtMs = 0L
        lastFailedSourceText = ""
        lastFailedAtMs = 0L
        if (clearContext) {
            container.translationCoordinator.clearSessionContext()
        }
    }

    private fun startProjectionPipeline(resultCode: Int, resultData: Intent) {
        val projectionManager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val projection = projectionManager.getMediaProjection(resultCode, resultData)
        if (projection == null) {
            updateError("无法创建 MediaProjection 会话")
            stopSelfAndCleanup()
            return
        }

        mediaProjection = projection
        projection.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                mainHandler.post {
                    logEvent("系统停止了屏幕采集")
                    stopSelfAndCleanup()
                }
            }
        }, mainHandler)

        refreshScreenMetrics()
        createVirtualDisplay(projection)

        resetRecognitionState(clearContext = true)
        lastPairKey = ""
        autoDialogueIdentifyTried = false
        synchronized(recentDialogueForShowId) { recentDialogueForShowId.clear() }
        settingsJob?.cancel()
        settingsJob = serviceScope.launch {
            container.settingsRepository.settingsFlow.collectLatest { settings ->
                currentSettings = settings
                val pairKey = "${settings.sourceLanguage.code}->${settings.targetLanguage.code}->${settings.engineMode.name}->${settings.ocrBackend.name}"
                if (lastPairKey.isNotEmpty() && lastPairKey != pairKey) {
                    resetRecognitionState(clearContext = true)
                }
                lastPairKey = pairKey
                overlayController.show(screenWidth, screenHeight, settings)
                overlayController.applySettings(settings, isPaused)
                overlayController.updateHistory(container.subtitleState.value.subtitleHistory)
                val manager = getSystemService(NotificationManager::class.java)
                manager?.notify(NOTIFICATION_ID, buildNotification())
            }
        }

        // Schedule a one-shot full-screen show scan ~3.5s after launch once the user switches to Togetherly
        serviceScope.launch {
            delay(3_500L)
            if (currentSettings.autoIdentifyShow &&
                currentSettings.activeShowTitle.isBlank() &&
                currentSettings.apiKey.isNotBlank()
            ) {
                requestFullScreenShowScan(manual = false)
            }
        }

        container.updateSubtitleState {
            it.copy(
                isServiceRunning = true,
                isPaused = false,
                errorMessage = null,
                recentLogs = it.appendLog("${nowStamp()} 悬浮字幕服务已启动")
            )
        }

        startCaptureLoop()
    }

    @SuppressLint("WrongConstant")
    private fun createVirtualDisplay(projection: MediaProjection) {
        imageReader?.close()
        imageReader = ImageReader.newInstance(
            screenWidth.coerceAtLeast(64),
            screenHeight.coerceAtLeast(64),
            PixelFormat.RGBA_8888,
            2
        )
        virtualDisplay?.release()
        virtualDisplay = projection.createVirtualDisplay(
            "TogetherSubCapture",
            screenWidth,
            screenHeight,
            screenDensityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            imageReader!!.surface,
            null,
            mainHandler
        )
    }

    @SuppressLint("WrongConstant")
    private fun rebuildImageReaderAndResizeDisplay() {
        val vd = virtualDisplay ?: return
        val newReader = ImageReader.newInstance(
            screenWidth.coerceAtLeast(64),
            screenHeight.coerceAtLeast(64),
            PixelFormat.RGBA_8888,
            2
        )
        vd.resize(screenWidth, screenHeight, screenDensityDpi)
        vd.surface = newReader.surface
        imageReader?.close()
        imageReader = newReader
    }

    private fun startCaptureLoop() {
        captureJob?.cancel()
        captureJob = serviceScope.launch(Dispatchers.Default) {
            while (isActive) {
                val interval = currentSettings.captureIntervalMs.coerceIn(200L, 1500L)
                if (isPaused) {
                    delay(300L)
                    continue
                }

                val cycleStart = System.currentTimeMillis()
                runCatching { processSingleTick() }
                    .onFailure { err ->
                        withContext(Dispatchers.Main) {
                            updateError(err.message ?: "字幕处理异常")
                        }
                    }

                val elapsed = System.currentTimeMillis() - cycleStart
                val targetDelay = if (fastConfirmNeeded) 180L else interval
                val remaining = (targetDelay - elapsed).coerceAtLeast(60L)
                delay(remaining)
            }
        }
    }

    private suspend fun processSingleTick() {
        val settings = currentSettings
        val reader = imageReader ?: return
        val image = reader.acquireLatestImage() ?: return

        val croppedBitmap = try {
            extractCroppedBitmap(image, settings)
        } finally {
            image.close()
        } ?: return

        try {
            val signature = ImagePreprocessor.computeSignature(croppedBitmap)
            val cropInfo = "${croppedBitmap.width}×${croppedBitmap.height}"

            if (ImagePreprocessor.isMostlyBlackFrame(signature)) {
                blackFramesCount++
                if (blackFramesCount == 4) {
                    val warn = AppI18n.forSetting(settings.uiLanguage).blackFrameWarning
                    withContext(Dispatchers.Main) {
                        container.updateSubtitleState {
                            it.copy(
                                captureDebugInfo = cropInfo,
                                errorMessage = warn,
                                recentLogs = it.appendLog("${nowStamp()} $warn")
                            )
                        }
                    }
                }
                return
            }
            blackFramesCount = 0

            val nowMs = System.currentTimeMillis()
            if (nowMs - lastPreviewUpdateAtMs >= 700L) {
                lastPreviewUpdateAtMs = nowMs
                container.updateCropPreview(croppedBitmap)
            }

            val changed = ImagePreprocessor.hasSignificantFrameChange(
                lastFrameSignature,
                signature,
                settings.frameDiffThreshold
            )
            val confirmPendingDue = pendingCandidateText.isNotEmpty()
            val periodicVerifyDue = (nowMs - lastOcrAttemptAtMs >= if (activeSourceText.isEmpty()) 800L else 1400L)
            if (!changed && !confirmPendingDue && !periodicVerifyDue) {
                return
            }
            lastFrameSignature = signature
            lastOcrAttemptAtMs = nowMs

            val t0 = System.currentTimeMillis()
            val ocrResult = container.ocrCoordinator.processFrame(
                bitmap = croppedBitmap,
                settings = settings,
                previousBitmap = prevCroppedBitmap
            )
            updatePrevCropSnapshot(croppedBitmap)
            if (ocrResult.isFailure) {
                val msg = ocrResult.exceptionOrNull()?.message ?: "OCR 失败"
                withContext(Dispatchers.Main) { updateError(msg) }
                return
            }

            val ocrOutput = ocrResult.getOrNull()
            if (ocrOutput == null) {
                emptyFramesCount++
                // Tolerate 1 transient frame dropout while waiting to confirm a candidate
                if (pendingCandidateText.isNotEmpty() && (emptyFramesCount >= 2 || nowMs - pendingCandidateSeenAtMs > 1200L)) {
                    pendingCandidateText = ""
                    pendingCandidateScore = -1.0
                    fastConfirmNeeded = false
                }
                withContext(Dispatchers.Main) {
                    if (emptyFramesCount >= 3 && activeSourceText.isNotEmpty()) {
                        translationSeq.incrementAndGet()
                        translateJob?.cancel()
                        activeSourceText = ""
                        overlayController.updateSubtitle("", isPaused)
                        container.updateSubtitleState {
                            it.copy(
                                recognizedSourceText = "",
                                translatedText = "",
                                captureDebugInfo = cropInfo,
                                errorMessage = null
                            )
                        }
                    } else {
                        container.updateSubtitleState {
                            it.copy(captureDebugInfo = cropInfo, errorMessage = null)
                        }
                    }
                }
                return
            }

            emptyFramesCount = 0

            val immediateConfirm = ocrOutput.alreadyTranslated ||
                OcrTextPostProcessor.isHighConfidenceImmediateChinese(ocrOutput.text)

            if (!ocrOutput.alreadyTranslated) {
                val expandingActive = activeSourceText.isNotEmpty() &&
                    OcrTextPostProcessor.isSubstantiallyCompleteExpansion(ocrOutput.text, activeSourceText)

                // Keep active subtitle steady against frame jitter or temporary partial occlusion
                if (!expandingActive &&
                    activeSourceText.isNotEmpty() &&
                    (
                        OcrTextPostProcessor.isEffectivelySameSubtitle(ocrOutput.text, activeSourceText) ||
                            OcrTextPostProcessor.isShrunkJitterFragment(ocrOutput.text, activeSourceText)
                        )
                ) {
                    pendingCandidateText = ""
                    pendingCandidateScore = -1.0
                    fastConfirmNeeded = false
                    return
                }

                if (!immediateConfirm) {
                    // Require two consistent readings (~180ms apart) for short/uncertain candidates
                    val isPendingMatch = pendingCandidateText.isNotEmpty() &&
                        (nowMs - pendingCandidateSeenAtMs <= 1200L) &&
                        OcrTextPostProcessor.isPendingConfirmationMatch(ocrOutput.text, pendingCandidateText)

                    if (!isPendingMatch) {
                        pendingCandidateText = ocrOutput.text
                        pendingCandidateLang = ocrOutput.detectedLanguage
                        pendingCandidateEngine = ocrOutput.engineTag
                        pendingCandidateScore = ocrOutput.qualityScore
                        pendingCandidateSeenAtMs = nowMs
                        fastConfirmNeeded = true
                        return
                    }
                }
            }

            val confirmedOcr = if (!immediateConfirm &&
                pendingCandidateText.isNotEmpty() &&
                pendingCandidateScore > ocrOutput.qualityScore
            ) {
                OcrOutput(
                    text = pendingCandidateText,
                    detectedLanguage = pendingCandidateLang ?: ocrOutput.detectedLanguage,
                    engineTag = pendingCandidateEngine.ifBlank { ocrOutput.engineTag },
                    alreadyTranslated = false,
                    qualityScore = pendingCandidateScore
                )
            } else {
                ocrOutput
            }

            pendingCandidateText = ""
            pendingCandidateScore = -1.0
            fastConfirmNeeded = false

            // Avoid spamming retries on the exact same failing subtitle every 400ms
            if (confirmedOcr.text == lastFailedSourceText && (nowMs - lastFailedAtMs) < 2000L) {
                return
            }

            // Launch non-blocking latest-wins translation (with SSE streaming) so slow networks never freeze OCR
            activeSourceText = confirmedOcr.text
            recordDialogueForShowId(confirmedOcr.text, settings)
            val reqSeq = translationSeq.incrementAndGet()
            translateJob?.cancel()
            translateJob = serviceScope.launch(Dispatchers.IO) {
                val translationResult = container.translationCoordinator.translateOcrOutput(
                    ocr = confirmedOcr,
                    settings = settings,
                    onPartialUpdate = { partial ->
                        withContext(Dispatchers.Main) {
                            if (translationSeq.get() == reqSeq && partial.isNotBlank()) {
                                overlayController.updateSubtitle(partial, isPaused, confirmedOcr.text)
                            }
                        }
                    }
                )
                if (!isActive || translationSeq.get() != reqSeq) {
                    return@launch
                }

                if (translationResult.isFailure) {
                    val msg = translationResult.exceptionOrNull()?.message ?: "翻译失败"
                    if (translationSeq.get() == reqSeq) {
                        activeSourceText = ""
                        lastFailedSourceText = confirmedOcr.text
                        lastFailedAtMs = System.currentTimeMillis()
                    }
                    withContext(Dispatchers.Main) {
                        container.updateSubtitleState {
                            it.copy(
                                recognizedSourceText = confirmedOcr.text,
                                captureDebugInfo = cropInfo,
                                errorMessage = msg,
                                recentLogs = it.appendLog("${nowStamp()} 错误: $msg")
                            )
                        }
                    }
                    return@launch
                }

                val translated = translationResult.getOrNull()
                val latencyMs = System.currentTimeMillis() - t0
                withContext(Dispatchers.Main) {
                    if (translationSeq.get() != reqSeq) return@withContext
                    if (translated == null) {
                        overlayController.updateSubtitle("", isPaused)
                        container.updateSubtitleState {
                            it.copy(
                                recognizedSourceText = confirmedOcr.text,
                                translatedText = "",
                                detectedSourceLanguage = confirmedOcr.detectedLanguage,
                                captureDebugInfo = cropInfo,
                                lastEngineLabel = "${confirmedOcr.engineTag} · 同语隐藏",
                                lastLatencyMs = latencyMs,
                                errorMessage = null
                            )
                        }
                    } else {
                        overlayController.updateSubtitle(translated.translatedText, isPaused, confirmedOcr.text)
                        var updatedHistory = container.subtitleState.value.subtitleHistory
                        container.updateSubtitleState {
                            updatedHistory = it.appendHistory(confirmedOcr.text, translated.translatedText)
                            it.copy(
                                recognizedSourceText = confirmedOcr.text,
                                translatedText = translated.translatedText,
                                detectedSourceLanguage = translated.resolvedSourceLanguage,
                                captureDebugInfo = cropInfo,
                                lastEngineLabel = translated.engineLabel,
                                lastLatencyMs = latencyMs,
                                errorMessage = null,
                                subtitleHistory = updatedHistory,
                                recentLogs = if (translated.fromCache) {
                                    it.recentLogs
                                } else {
                                    it.appendLog(
                                        "${nowStamp()} [${translated.resolvedSourceLanguage?.shortLabel ?: "?"}→${settings.targetLanguage.shortLabel}] ${translated.translatedText.take(28)}"
                                    )
                                }
                            )
                        }
                        overlayController.updateHistory(updatedHistory)
                    }
                }
            }
        } finally {
            if (!croppedBitmap.isRecycled) croppedBitmap.recycle()
        }
    }

    private fun extractCroppedBitmap(image: Image, settings: AppSettings): Bitmap? {
        val plane = image.planes.firstOrNull() ?: return null
        val buffer = plane.buffer
        val pixelStride = plane.pixelStride
        val rowStride = plane.rowStride
        val rowPadding = rowStride - pixelStride * image.width
        val totalWidth = image.width + rowPadding / pixelStride

        val reusable = captureBufferBitmap
        val fullBitmap = if (reusable != null &&
            !reusable.isRecycled &&
            reusable.width == totalWidth &&
            reusable.height == image.height
        ) {
            reusable
        } else {
            reusable?.recycle()
            Bitmap.createBitmap(totalWidth, image.height, Bitmap.Config.ARGB_8888).also {
                captureBufferBitmap = it
            }
        }
        buffer.rewind()
        fullBitmap.copyPixelsFromBuffer(buffer)

        val rawCaptureRect = overlayController.getActiveCapturePixelRect(settings)
        val rawExcludeRects = overlayController.getSelfOverlayRects()
        val captureRect = ImagePreprocessor.scaleRect(
            rawCaptureRect,
            screenWidth,
            screenHeight,
            image.width,
            image.height
        )
        val excludeRects = rawExcludeRects.map {
            ImagePreprocessor.scaleRect(it, screenWidth, screenHeight, image.width, image.height)
        }
        if (pendingFullScreenScan) {
            pendingFullScreenScan = false
            val isManual = pendingFullScreenScanManual
            pendingFullScreenScanManual = false
            val snapshot = buildFullScreenScanSnapshot(fullBitmap, image.width, image.height, excludeRects)
            if (snapshot != null) {
                launchShowIdentification(fullScreenBitmap = snapshot, manualTrigger = isManual)
            }
        }
        return ImagePreprocessor.cropAndMask(fullBitmap, captureRect, excludeRects)
    }

    private fun updatePrevCropSnapshot(cropped: Bitmap) {
        val prev = prevCroppedBitmap
        prevCroppedBitmap = runCatching { cropped.copy(Bitmap.Config.ARGB_8888, false) }.getOrNull()
        if (prev != null && !prev.isRecycled) prev.recycle()
    }

    private fun recyclePrevCrop() {
        val prev = prevCroppedBitmap
        prevCroppedBitmap = null
        if (prev != null && !prev.isRecycled) prev.recycle()
    }

    private fun requestFullScreenShowScan(manual: Boolean) {
        if (showIdentifyJob?.isActive == true) return
        pendingFullScreenScanManual = manual
        pendingFullScreenScan = true
        if (manual) {
            val s = AppI18n.forSetting(currentSettings.uiLanguage)
            container.updateSubtitleState {
                it.copy(
                    isIdentifyingShow = true,
                    showIdentifyStatus = s.showStatusScanning,
                    recentLogs = it.appendLog("${nowStamp()} ${s.showStatusScanning}")
                )
            }
        }
    }

    private fun recordDialogueForShowId(line: String, settings: AppSettings) {
        val clean = line.trim()
        if (clean.length < 3) return
        val shouldTrigger = synchronized(recentDialogueForShowId) {
            if (recentDialogueForShowId.lastOrNull() != clean) {
                if (recentDialogueForShowId.size >= 8) recentDialogueForShowId.removeFirst()
                recentDialogueForShowId.addLast(clean)
            }
            settings.autoIdentifyShow &&
                settings.activeShowTitle.isBlank() &&
                settings.apiKey.isNotBlank() &&
                !autoDialogueIdentifyTried &&
                recentDialogueForShowId.size >= 6 &&
                showIdentifyJob?.isActive != true
        }
        if (shouldTrigger) {
            autoDialogueIdentifyTried = true
            launchShowIdentification(fullScreenBitmap = null, manualTrigger = false)
        }
    }

    private fun buildFullScreenScanSnapshot(
        fullBitmap: Bitmap,
        visibleWidth: Int,
        visibleHeight: Int,
        excludeRects: List<com.togethersub.app.model.IntRect>
    ): Bitmap? {
        val w = visibleWidth.coerceIn(1, fullBitmap.width)
        val h = visibleHeight.coerceIn(1, fullBitmap.height)
        if (w < 64 || h < 64) return null
        val maxSide = 768
        val scale = minOf(1f, maxSide.toFloat() / maxOf(w, h).toFloat())
        val outW = (w * scale).toInt().coerceAtLeast(64)
        val outH = (h * scale).toInt().coerceAtLeast(64)
        val croppedVisible = Bitmap.createBitmap(fullBitmap, 0, 0, w, h)
        val scaled = if (outW != w || outH != h) {
            Bitmap.createScaledBitmap(croppedVisible, outW, outH, true).also {
                croppedVisible.recycle()
            }
        } else {
            croppedVisible
        }
        val mutable = if (scaled.isMutable) scaled else scaled.copy(Bitmap.Config.ARGB_8888, true).also {
            scaled.recycle()
        }
        val canvas = Canvas(mutable)
        val maskPaint = Paint().apply { color = Color.BLACK }
        for (ex in excludeRects) {
            canvas.drawRect(
                ex.left * scale,
                ex.top * scale,
                ex.right * scale,
                ex.bottom * scale,
                maskPaint
            )
        }
        return mutable
    }

    private fun launchShowIdentification(fullScreenBitmap: Bitmap?, manualTrigger: Boolean) {
        val settings = currentSettings
        val s = AppI18n.forSetting(settings.uiLanguage)
        if (settings.apiKey.isBlank()) {
            fullScreenBitmap?.recycle()
            if (manualTrigger) {
                container.updateSubtitleState {
                    it.copy(
                        isIdentifyingShow = false,
                        showIdentifyStatus = s.showStatusNeedKey
                    )
                }
            }
            return
        }

        showIdentifyJob?.cancel()
        showIdentifyJob = serviceScope.launch(Dispatchers.Default) {
            try {
                if (manualTrigger) {
                    withContext(Dispatchers.Main) {
                        container.updateSubtitleState {
                            it.copy(isIdentifyingShow = true, showIdentifyStatus = s.showStatusScanning)
                        }
                    }
                }
                val screenText = if (fullScreenBitmap != null) {
                    container.ocrCoordinator.scanFullScreenForTitleText(fullScreenBitmap, settings)
                } else {
                    ""
                }
                val dialogueCopy = synchronized(recentDialogueForShowId) { recentDialogueForShowId.toList() }
                if (screenText.isBlank() && dialogueCopy.isEmpty()) {
                    if (manualTrigger) {
                        withContext(Dispatchers.Main) {
                            container.updateSubtitleState {
                                it.copy(
                                    isIdentifyingShow = false,
                                    showIdentifyStatus = s.showStatusNotFound
                                )
                            }
                        }
                    }
                    return@launch
                }

                val res = container.showContextManager.identifyFromClues(
                    fullScreenText = screenText,
                    dialogueSamples = dialogueCopy,
                    targetLang = settings.targetLanguage,
                    settings = settings
                )
                res.fold(
                    onSuccess = { profile ->
                        if (profile.identified && profile.title.isNotBlank()) {
                            container.settingsRepository.updateSettings { prev ->
                                prev.copy(
                                    activeShowTitle = profile.title,
                                    activeShowGlossary = profile.glossaryPrompt
                                )
                            }
                            withContext(Dispatchers.Main) {
                                container.updateSubtitleState {
                                    it.copy(
                                        isIdentifyingShow = false,
                                        showIdentifyStatus = "${s.showStatusLockedPrefix}${profile.title}",
                                        recentLogs = it.appendLog("${nowStamp()} ${s.showStatusLockedPrefix}${profile.title}")
                                    )
                                }
                            }
                        } else if (manualTrigger) {
                            withContext(Dispatchers.Main) {
                                container.updateSubtitleState {
                                    it.copy(
                                        isIdentifyingShow = false,
                                        showIdentifyStatus = s.showStatusNotFound
                                    )
                                }
                            }
                        }
                    },
                    onFailure = { err ->
                        if (manualTrigger) {
                            withContext(Dispatchers.Main) {
                                container.updateSubtitleState {
                                    it.copy(
                                        isIdentifyingShow = false,
                                        showIdentifyStatus = "${s.showStatusFailedPrefix}${err.message}"
                                    )
                                }
                            }
                        }
                    }
                )
            } finally {
                if (fullScreenBitmap != null && !fullScreenBitmap.isRecycled) {
                    fullScreenBitmap.recycle()
                }
            }
        }
    }

    private fun togglePause() {
        isPaused = !isPaused
        overlayController.applySettings(currentSettings, isPaused)
        overlayController.updateSubtitle(container.subtitleState.value.translatedText, isPaused)
        container.updateSubtitleState {
            it.copy(
                isPaused = isPaused,
                recentLogs = it.appendLog("${nowStamp()} ${if (isPaused) "已暂停识别" else "已恢复识别"}")
            )
        }
        val manager = getSystemService(NotificationManager::class.java)
        manager?.notify(NOTIFICATION_ID, buildNotification())
    }

    private fun refreshScreenMetrics() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = windowManager.maximumWindowMetrics.bounds
            screenWidth = bounds.width()
            screenHeight = bounds.height()
            screenDensityDpi = resources.configuration.densityDpi
        } else {
            val dm = DisplayMetrics()
            @Suppress("DEPRECATION")
            windowManager.defaultDisplay.getRealMetrics(dm)
            screenWidth = dm.widthPixels
            screenHeight = dm.heightPixels
            screenDensityDpi = dm.densityDpi
        }
    }

    private fun ensureNotificationChannel() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notif_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.notif_channel_desc)
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(): Notification {
        val contentIntent = PendingIntent.getActivity(
            this,
            100,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val pauseIntent = PendingIntent.getService(
            this,
            101,
            Intent(this, SubtitleCaptureService::class.java).setAction(ACTION_TOGGLE_PAUSE),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopIntent = PendingIntent.getService(
            this,
            102,
            Intent(this, SubtitleCaptureService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val s = AppI18n.forSetting(currentSettings.uiLanguage)
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(s.notifTitle)
            .setContentText(
                if (isPaused) s.notifTextPaused else s.notifTextActive
            )
            .setSmallIcon(R.drawable.ic_sub_notification)
            .setOngoing(true)
            .setContentIntent(contentIntent)
            .addAction(0, if (isPaused) s.resumeButton else s.pauseButton, pauseIntent)
            .addAction(0, s.stopButton, stopIntent)
            .build()
    }

    private fun updateError(message: String) {
        container.updateSubtitleState {
            it.copy(
                errorMessage = message,
                recentLogs = it.appendLog("${nowStamp()} 错误: $message")
            )
        }
    }

    private fun logEvent(message: String) {
        container.updateSubtitleState {
            it.copy(recentLogs = it.appendLog("${nowStamp()} $message"))
        }
    }

    private fun stopSelfAndCleanup() {
        captureJob?.cancel()
        settingsJob?.cancel()
        showIdentifyJob?.cancel()
        showIdentifyJob = null
        pendingFullScreenScan = false
        resetRecognitionState(clearContext = true)
        container.updateCropPreview(null)
        overlayController.hide()
        virtualDisplay?.release()
        virtualDisplay = null
        imageReader?.close()
        imageReader = null
        captureBufferBitmap?.recycle()
        captureBufferBitmap = null
        mediaProjection?.stop()
        mediaProjection = null

        container.updateSubtitleState {
            it.copy(
                isServiceRunning = false,
                isPaused = false,
                translatedText = "",
                recentLogs = it.appendLog("${nowStamp()} 服务已停止")
            )
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        stopSelfAndCleanup()
        serviceScope.cancel()
        kotlinx.coroutines.CoroutineScope(Dispatchers.IO).launch {
            container.ocrCoordinator.release()
        }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun nowStamp(): String = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())

    companion object {
        const val EXTRA_RESULT_CODE = "extra_result_code"
        const val EXTRA_RESULT_DATA = "extra_result_data"
        const val ACTION_STOP = "com.togethersub.app.ACTION_STOP"
        const val ACTION_TOGGLE_PAUSE = "com.togethersub.app.ACTION_TOGGLE_PAUSE"
        const val ACTION_IDENTIFY_SHOW = "com.togethersub.app.ACTION_IDENTIFY_SHOW"
        private const val CHANNEL_ID = "togethersub_capture_channel"
        private const val NOTIFICATION_ID = 4201
    }
}
