package com.togethersub.app.ui

import android.app.Application
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Build
import android.provider.Settings
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.togethersub.app.BuildConfig
import com.togethersub.app.TogetherSubApp
import com.togethersub.app.model.AppLanguage
import com.togethersub.app.model.AppSettings
import com.togethersub.app.model.EngineMode
import com.togethersub.app.model.ModelKind
import com.togethersub.app.model.NormalizedRect
import com.togethersub.app.model.OcrBackend
import com.togethersub.app.model.OfflineModelItem
import com.togethersub.app.model.SubtitlePosition
import com.togethersub.app.model.SubtitleState
import com.togethersub.app.model.UiLanguage
import com.togethersub.app.ocr.OcrOutput
import com.togethersub.app.ui.i18n.AppI18n
import com.togethersub.app.updater.UpdateCheckResult
import com.togethersub.app.updater.UpdateInfo
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class AutoPrepState {
    PREPARING,
    READY,
    FAILED
}

enum class UpdatePhase {
    IDLE,
    CHECKING,
    UP_TO_DATE,
    AVAILABLE,
    DOWNLOADING,
    READY_TO_INSTALL,
    ERROR
}

data class UpdateUiState(
    val phase: UpdatePhase = UpdatePhase.IDLE,
    val showDialog: Boolean = false,
    val info: UpdateInfo? = null,
    val progressPercent: Int = 0,
    val downloadedApk: File? = null,
    val statusMessage: String? = null
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as TogetherSubApp
    private val container = app.container

    val settings: StateFlow<AppSettings> = container.settingsRepository.settingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppSettings())

    val subtitleState: StateFlow<SubtitleState> = container.subtitleState

    val latestCropPreview: StateFlow<Bitmap?> = container.latestCropPreview

    private val _models = MutableStateFlow<List<OfflineModelItem>>(emptyList())
    val models: StateFlow<List<OfflineModelItem>> = _models.asStateFlow()

    private val _hasOverlayPermission = MutableStateFlow(false)
    val hasOverlayPermission: StateFlow<Boolean> = _hasOverlayPermission.asStateFlow()

    private val _hasNotificationPermission = MutableStateFlow(true)
    val hasNotificationPermission: StateFlow<Boolean> = _hasNotificationPermission.asStateFlow()

    private val _togetherlyPackage = MutableStateFlow<String?>(null)
    val togetherlyPackage: StateFlow<String?> = _togetherlyPackage.asStateFlow()

    private val _testResultMessage = MutableStateFlow<String?>(null)
    val testResultMessage: StateFlow<String?> = _testResultMessage.asStateFlow()

    private val _isTesting = MutableStateFlow(false)
    val isTesting: StateFlow<Boolean> = _isTesting.asStateFlow()

    private val _autoPrepState = MutableStateFlow(AutoPrepState.PREPARING)
    val autoPrepState: StateFlow<AutoPrepState> = _autoPrepState.asStateFlow()

    private val _updateState = MutableStateFlow(UpdateUiState())
    val updateState: StateFlow<UpdateUiState> = _updateState.asStateFlow()

    init {
        refreshPermissions()
        detectTogetherlyApp()
        prepareOfflineEssentials()
        viewModelScope.launch {
            val s = container.settingsRepository.settingsFlow.first()
            if (s.autoCheckUpdates) {
                checkForUpdates(silentIfUnavailable = true)
            }
        }
    }

    fun prepareOfflineEssentials() {
        viewModelScope.launch {
            _autoPrepState.value = AutoPrepState.PREPARING
            container.settingsRepository.ensureLocalePresetApplied()
            val initialItems = container.offlineModelManager.getAllModelItems()
            _models.value = initialItems

            val currentSettings = container.settingsRepository.settingsFlow.first()
            // Pre-warm bundled PaddleOCR v5 for the active source language (e.g. ZH on Russian phones)
            launch {
                container.paddleOcrEngine.warmUp(currentSettings.sourceLanguage)
            }
            val hasCloudKey = currentSettings.apiKey.isNotBlank()
            if (hasCloudKey) {
                // Cloud AI is immediately usable; still pre-fetch offline packs silently as instant fallback
                _autoPrepState.value = AutoPrepState.READY
            }

            val neededTrans = initialItems.filter {
                it.kind == ModelKind.MLKIT_TRANSLATION && !it.isDownloaded
            }
            if (neededTrans.isEmpty()) {
                _autoPrepState.value = AutoPrepState.READY
                return@launch
            }

            var anyFailure = false
            for (item in neededTrans) {
                val res = container.offlineModelManager.downloadMlKitTranslationModel(item.language)
                if (res.isFailure) anyFailure = true
            }

            _models.value = container.offlineModelManager.getAllModelItems()
            if (!hasCloudKey) {
                _autoPrepState.value = if (anyFailure) AutoPrepState.FAILED else AutoPrepState.READY
            }
        }
    }

    fun refreshPermissions() {
        _hasOverlayPermission.value = Settings.canDrawOverlays(app)
        _hasNotificationPermission.value = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                app,
                android.Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun detectTogetherlyApp() {
        viewModelScope.launch {
            val pm = app.packageManager
            val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val resolved = runCatching { pm.queryIntentActivities(launcherIntent, 0) }.getOrDefault(emptyList())
            val match = resolved.firstOrNull { info ->
                val pkg = info.activityInfo.packageName.lowercase()
                val label = info.loadLabel(pm).toString().lowercase()
                pkg.contains("togetherly") || label.contains("togetherly")
            }
            _togetherlyPackage.value = match?.activityInfo?.packageName
        }
    }

    fun refreshModels() {
        viewModelScope.launch {
            _models.value = container.offlineModelManager.getAllModelItems()
        }
    }

    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        viewModelScope.launch {
            container.settingsRepository.updateSettings(transform)
        }
    }

    fun setSourceLanguage(lang: AppLanguage) {
        updateSettings { current ->
            val nextTarget = if (lang != AppLanguage.AUTO && lang == current.targetLanguage) {
                if (lang == AppLanguage.ZH) AppLanguage.EN else AppLanguage.ZH
            } else {
                current.targetLanguage
            }
            current.copy(sourceLanguage = lang, targetLanguage = nextTarget)
        }
    }

    fun setTargetLanguage(lang: AppLanguage) {
        if (lang == AppLanguage.AUTO) return
        updateSettings { current ->
            val nextSource = if (current.sourceLanguage == lang) AppLanguage.AUTO else current.sourceLanguage
            current.copy(sourceLanguage = nextSource, targetLanguage = lang)
        }
    }

    fun swapLanguages() {
        updateSettings { current ->
            if (current.sourceLanguage == AppLanguage.AUTO) return@updateSettings current
            current.copy(
                sourceLanguage = current.targetLanguage,
                targetLanguage = current.sourceLanguage
            )
        }
    }

    fun setUiLanguage(uiLanguage: UiLanguage) {
        updateSettings { it.copy(uiLanguage = uiLanguage) }
    }

    fun setEngineMode(mode: EngineMode) {
        updateSettings { it.copy(engineMode = mode) }
    }

    fun setOcrBackend(backend: OcrBackend) {
        updateSettings { it.copy(ocrBackend = backend) }
    }

    fun generateGlossaryForTitle(manualTitle: String) {
        val clean = manualTitle.trim()
        if (clean.isEmpty()) return
        viewModelScope.launch {
            val currentSettings = container.settingsRepository.settingsFlow.first()
            val s = AppI18n.forSetting(currentSettings.uiLanguage)
            container.updateSubtitleState {
                it.copy(isIdentifyingShow = true, showIdentifyStatus = "${s.showStatusGeneratingPrefix}$clean…")
            }
            val result = container.showContextManager.generateProfileForTitle(
                manualTitle = clean,
                targetLang = currentSettings.targetLanguage,
                settings = currentSettings
            )
            result.fold(
                onSuccess = { profile ->
                    val resolvedTitle = profile.title.ifBlank { clean }
                    container.settingsRepository.updateSettings { prev ->
                        prev.copy(
                            activeShowTitle = resolvedTitle,
                            activeShowGlossary = profile.glossaryPrompt
                        )
                    }
                    container.translationCoordinator.clearSessionContext()
                    container.updateSubtitleState {
                        it.copy(
                            isIdentifyingShow = false,
                            showIdentifyStatus = "${s.showStatusLockedPrefix}$resolvedTitle",
                            recentLogs = it.appendLog("${s.showStatusLockedPrefix}$resolvedTitle")
                        )
                    }
                },
                onFailure = { err ->
                    container.updateSubtitleState {
                        it.copy(
                            isIdentifyingShow = false,
                            showIdentifyStatus = "${s.showStatusFailedPrefix}${err.message}"
                        )
                    }
                }
            )
        }
    }

    fun clearActiveShow() {
        viewModelScope.launch {
            container.settingsRepository.updateSettings { prev ->
                prev.copy(activeShowTitle = "", activeShowGlossary = "")
            }
            container.translationCoordinator.clearSessionContext()
            container.updateSubtitleState {
                it.copy(isIdentifyingShow = false, showIdentifyStatus = "")
            }
        }
    }

    fun resetPositionsForTogetherly() {
        updateSettings {
            it.copy(
                portraitCaptureRect = NormalizedRect.DEFAULT_PORTRAIT,
                landscapeCaptureRect = NormalizedRect.DEFAULT_LANDSCAPE,
                portraitSubtitlePos = SubtitlePosition.DEFAULT_PORTRAIT,
                landscapeSubtitlePos = SubtitlePosition.DEFAULT_LANDSCAPE,
                anchorSubtitleAbove = true,
                overlayLocked = false,
                borderHidden = false
            )
        }
    }

    fun downloadModel(item: OfflineModelItem) {
        if (item.isDownloading) return
        viewModelScope.launch {
            _models.update { list ->
                list.map {
                    if (it.id == item.id) it.copy(isDownloading = true, progressPercent = 0, error = null)
                    else it
                }
            }

            val result = when (item.kind) {
                ModelKind.TESSERACT_OCR -> {
                    container.offlineModelManager.downloadTesseractModel(
                        language = item.language,
                        preferredMirrorBaseUrl = settings.value.tessMirrorBaseUrl,
                        onProgress = { pct ->
                            _models.update { list ->
                                list.map {
                                    if (it.id == item.id) it.copy(progressPercent = pct) else it
                                }
                            }
                        }
                    )
                }
                ModelKind.MLKIT_TRANSLATION -> {
                    container.offlineModelManager.downloadMlKitTranslationModel(item.language)
                }
            }

            val updated = container.offlineModelManager.getAllModelItems()
            _models.value = if (result.isFailure) {
                val msg = result.exceptionOrNull()?.message ?: "下载失败"
                updated.map { if (it.id == item.id) it.copy(error = msg) else it }
            } else {
                updated
            }
        }
    }

    fun deleteModel(item: OfflineModelItem) {
        viewModelScope.launch {
            when (item.kind) {
                ModelKind.TESSERACT_OCR -> container.offlineModelManager.deleteTesseractModel(item.language)
                ModelKind.MLKIT_TRANSLATION -> container.offlineModelManager.deleteMlKitTranslationModel(item.language)
            }
            refreshModels()
        }
    }

    fun testTranslationPipeline(sampleText: String, sampleLang: AppLanguage) {
        if (_isTesting.value) return
        viewModelScope.launch {
            _isTesting.value = true
            _testResultMessage.value = null
            val currentSettings = settings.value
            val s = AppI18n.forSetting(currentSettings.uiLanguage)
            val fakeOcr = OcrOutput(
                text = sampleText,
                detectedLanguage = sampleLang,
                engineTag = "Test",
                alreadyTranslated = false
            )
            val result = container.translationCoordinator.translateOcrOutput(fakeOcr, currentSettings)
            _testResultMessage.value = result.fold(
                onSuccess = { res ->
                    if (res == null) {
                        s.testSkippedSameLang
                    } else {
                        "[${res.engineLabel}]\n${res.translatedText}"
                    }
                },
                onFailure = { err ->
                    "${s.testFailedPrefix}${err.message}"
                }
            )
            _isTesting.value = false
        }
    }

    fun checkForUpdates(silentIfUnavailable: Boolean = false) {
        if (_updateState.value.phase == UpdatePhase.CHECKING ||
            _updateState.value.phase == UpdatePhase.DOWNLOADING
        ) {
            return
        }
        viewModelScope.launch {
            val currentSettings = container.settingsRepository.settingsFlow.first()
            val s = AppI18n.forSetting(currentSettings.uiLanguage)
            _updateState.update {
                it.copy(
                    phase = UpdatePhase.CHECKING,
                    statusMessage = s.updateChecking
                )
            }

            when (
                val res = container.appUpdater.checkForUpdate(
                    repoOrManifestInput = currentSettings.updateRepo,
                    mirrorPrefix = currentSettings.githubMirrorPrefix,
                    currentVersionCode = BuildConfig.VERSION_CODE,
                    currentVersionName = BuildConfig.VERSION_NAME
                )
            ) {
                is UpdateCheckResult.Available -> {
                    _updateState.value = UpdateUiState(
                        phase = UpdatePhase.AVAILABLE,
                        showDialog = true,
                        info = res.info,
                        statusMessage = "${s.updateDialogTitle}: ${res.info.versionName}"
                    )
                }
                is UpdateCheckResult.UpToDate -> {
                    _updateState.value = UpdateUiState(
                        phase = UpdatePhase.UP_TO_DATE,
                        showDialog = false,
                        statusMessage = "${s.updateUpToDate} (${res.latestName})"
                    )
                }
                is UpdateCheckResult.Error -> {
                    if (silentIfUnavailable) {
                        _updateState.value = UpdateUiState(phase = UpdatePhase.IDLE)
                    } else {
                        _updateState.value = UpdateUiState(
                            phase = UpdatePhase.ERROR,
                            showDialog = false,
                            statusMessage = res.reason
                        )
                    }
                }
            }
        }
    }

    fun downloadUpdateAndInstall(onReadyToInstall: (File) -> Unit) {
        val info = _updateState.value.info ?: return
        if (_updateState.value.phase == UpdatePhase.DOWNLOADING) return

        viewModelScope.launch {
            val currentSettings = container.settingsRepository.settingsFlow.first()
            val s = AppI18n.forSetting(currentSettings.uiLanguage)
            _updateState.update {
                it.copy(
                    phase = UpdatePhase.DOWNLOADING,
                    progressPercent = 0,
                    statusMessage = "${s.updateDownloadingPrefix}0%"
                )
            }

            val result = container.appUpdater.downloadApk(
                apkUrl = info.apkUrl,
                mirrorPrefix = currentSettings.githubMirrorPrefix,
                onProgress = { pct ->
                    _updateState.update {
                        it.copy(
                            progressPercent = pct,
                            statusMessage = "${s.updateDownloadingPrefix}$pct%"
                        )
                    }
                }
            )

            result.fold(
                onSuccess = { apkFile ->
                    _updateState.update {
                        it.copy(
                            phase = UpdatePhase.READY_TO_INSTALL,
                            progressPercent = 100,
                            downloadedApk = apkFile,
                            statusMessage = null
                        )
                    }
                    onReadyToInstall(apkFile)
                },
                onFailure = { err ->
                    _updateState.update {
                        it.copy(
                            phase = UpdatePhase.ERROR,
                            statusMessage = err.message ?: "下载失败"
                        )
                    }
                }
            )
        }
    }

    fun dismissUpdateDialog() {
        _updateState.update { it.copy(showDialog = false) }
    }
}
