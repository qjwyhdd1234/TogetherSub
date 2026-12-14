package com.togethersub.app.ui.i18n

import androidx.compose.runtime.staticCompositionLocalOf
import com.togethersub.app.model.AppLanguage
import com.togethersub.app.model.EngineMode
import com.togethersub.app.model.UiLanguage
import java.util.Locale

data class UiStrings(
    val resolvedAppLanguage: AppLanguage,
    val appTitle: String,
    val appSubtitle: String,
    val tabHome: String,
    val tabModels: String,
    val tabSettings: String,

    val statusIdle: String,
    val statusPaused: String,
    val statusRunning: String,
    val startOverlayButton: String,
    val openTogetherlyButton: String,
    val goHomeButton: String,
    val stopButton: String,
    val pauseButton: String,
    val resumeButton: String,
    val lockButton: String,
    val unlockButton: String,
    val hideBorderButton: String,
    val showBorderButton: String,

    val rusMissingTitle: String,
    val rusMissingBody: String,
    val goToDownload: String,

    val translationDirectionTitle: String,
    val sourceLangLabel: String,
    val targetLangLabel: String,
    val swapDesc: String,
    val langAuto: String,
    val langZh: String,
    val langEn: String,
    val langRu: String,
    val uiLangSystem: String,
    val uiLangSectionTitle: String,

    val permissionsTitle: String,
    val permOverlay: String,
    val permNotification: String,
    val permGrant: String,
    val permReady: String,

    val togetherlyGuideTitle: String,
    val guideStep1: String,
    val guideStep2: String,
    val guideStep3: String,

    val liveStatusTitle: String,
    val hintPrefix: String,
    val noLogsYet: String,

    val modelsTitle: String,
    val modelsSubtitle: String,
    val refreshModelsDesc: String,
    val downloadBundlePrefix: String,
    val downloadBundleSuffix: String,
    val ocrModelsSection: String,
    val transModelsSection: String,
    val mirrorLabel: String,
    val downloadingText: String,
    val installedText: String,
    val downloadButton: String,
    val deleteModelDesc: String,
    val retryButton: String,

    val settingsTitle: String,
    val engineModeSectionTitle: String,
    val engineOfflineTitle: String,
    val engineOfflineSubtitle: String,
    val engineHybridTitle: String,
    val engineHybridSubtitle: String,
    val engineVisionTitle: String,
    val engineVisionSubtitle: String,

    val subtitleStyleTitle: String,
    val fontSizeLabel: String,
    val bgAlphaLabel: String,
    val hideSameLangTitle: String,
    val hideSameLangSubtitle: String,
    val anchorAboveTitle: String,
    val anchorAboveSubtitle: String,
    val showSourceInOverlayTitle: String,
    val showSourceInOverlaySubtitle: String,
    val cropPreviewLabel: String,

    val captureTuningTitle: String,
    val captureIntervalLabel: String,
    val enhanceContrastTitle: String,
    val enhanceContrastSubtitle: String,
    val resetPositionsButton: String,

    val cloudApiTitle: String,
    val cloudApiHint: String,
    val apiBaseUrlLabel: String,
    val apiModelLabel: String,
    val apiKeyLabel: String,
    val showKey: String,
    val hideKey: String,
    val testRussianBtn: String,
    val testEnglishBtn: String,
    val testSkippedSameLang: String,
    val testFailedPrefix: String,

    val visionApiTitle: String,
    val visionApiBaseLabel: String,
    val visionModelLabel: String,
    val visionKeyLabel: String,

    val overlayBoxHint: String,
    val overlaySubPlaceholder: String,
    val overlaySubWaiting: String,
    val overlaySubPaused: String,
    val dockPillActive: String,
    val dockPillPaused: String,
    val dockSettings: String,
    val dockStop: String,

    val toastNeedOverlay: String,
    val toastNoProjection: String,
    val toastSwitchTogetherly: String,
    val notifTitle: String,
    val notifTextActive: String,
    val notifTextPaused: String,

    val autoPrepPreparing: String,
    val autoPrepReady: String,
    val autoPrepFailed: String,
    val autoPrepRetry: String,
    val autoPrepCloudBtn: String,
    val pasteKeyBtn: String,
    val blackFrameWarning: String,
    val sourceOcrPrefix: String,

    val updateSectionTitle: String,
    val updateCurrentVersionLabel: String,
    val updateAutoCheckTitle: String,
    val updateRepoLabel: String,
    val updateMirrorLabel: String,
    val updateMirrorPresetBtn: String,
    val updateCheckNowBtn: String,
    val updateChecking: String,
    val updateUpToDate: String,
    val updateDialogTitle: String,
    val updateDownloadNowBtn: String,
    val updateInstallNowBtn: String,
    val updateLaterBtn: String,
    val updateDownloadingPrefix: String,
    val updateNeedInstallPerm: String
) {
    fun languageName(lang: AppLanguage): String = when (lang) {
        AppLanguage.AUTO -> langAuto
        AppLanguage.ZH -> langZh
        AppLanguage.EN -> langEn
        AppLanguage.RU -> langRu
    }

    fun uiLanguageOptionLabel(ui: UiLanguage): String = when (ui) {
        UiLanguage.SYSTEM -> uiLangSystem
        UiLanguage.ZH -> "中文"
        UiLanguage.EN -> "English"
        UiLanguage.RU -> "Русский"
    }

    fun engineTitle(mode: EngineMode): String = when (mode) {
        EngineMode.OFFLINE_ONLY -> engineOfflineTitle
        EngineMode.HYBRID_LOCAL_OCR_CLOUD_TRANSLATE -> engineHybridTitle
        EngineMode.CLOUD_VISION_DIRECT -> engineVisionTitle
    }

    fun engineSubtitle(mode: EngineMode): String = when (mode) {
        EngineMode.OFFLINE_ONLY -> engineOfflineSubtitle
        EngineMode.HYBRID_LOCAL_OCR_CLOUD_TRANSLATE -> engineHybridSubtitle
        EngineMode.CLOUD_VISION_DIRECT -> engineVisionSubtitle
    }

    fun modelTitle(id: String, fallback: String): String = when (resolvedAppLanguage) {
        AppLanguage.ZH -> fallback
        AppLanguage.EN -> when (id) {
            "ocr_ru" -> "Russian Offline OCR (Tesseract rus)"
            "ocr_en" -> "English Fallback OCR (Tesseract eng)"
            "ocr_zh" -> "Chinese Fallback OCR (Tesseract chi_sim)"
            "trans_zh" -> "Chinese Offline Translation (ML Kit)"
            "trans_en" -> "English Offline Translation (ML Kit)"
            "trans_ru" -> "Russian Offline Translation (ML Kit)"
            else -> fallback
        }
        AppLanguage.RU -> when (id) {
            "ocr_ru" -> "Офлайн OCR русского (Tesseract rus)"
            "ocr_en" -> "Запасной OCR английского (Tesseract eng)"
            "ocr_zh" -> "Запасной OCR китайского (Tesseract chi_sim)"
            "trans_zh" -> "Офлайн-перевод: китайский (ML Kit)"
            "trans_en" -> "Офлайн-перевод: английский (ML Kit)"
            "trans_ru" -> "Офлайн-перевод: русский (ML Kit)"
            else -> fallback
        }
        AppLanguage.AUTO -> fallback
    }

    fun modelDescription(id: String, fallback: String): String = when (resolvedAppLanguage) {
        AppLanguage.ZH -> fallback
        AppLanguage.EN -> when (id) {
            "ocr_ru" -> "Required for Russian subtitles; bundled inside APK"
            "ocr_en" -> "Optional backup; ML Kit already handles English offline"
            "ocr_zh" -> "Optional backup; ML Kit handles Chinese with higher accuracy"
            "trans_zh" -> "Offline ZH <-> EN / RU translation model"
            "trans_en" -> "Bridge model for EN <-> ZH / RU offline translation"
            "trans_ru" -> "Required for RU <-> ZH / EN offline translation"
            else -> fallback
        }
        AppLanguage.RU -> when (id) {
            "ocr_ru" -> "Необходимо для русских субтитров; встроено в APK"
            "ocr_en" -> "Опционально; английский уже встроен через ML Kit"
            "ocr_zh" -> "Опционально; китайский точнее распознаётся через ML Kit"
            "trans_zh" -> "Офлайн-модель перевода на/с китайского"
            "trans_en" -> "Базовая модель-мост для перевода EN <-> ZH / RU"
            "trans_ru" -> "Необходимо для офлайн-перевода с/на русский"
            else -> fallback
        }
        AppLanguage.AUTO -> fallback
    }
}

val LocalUiStrings = staticCompositionLocalOf { AppI18n.ZH }

object AppI18n {

    fun resolveLanguage(
        setting: UiLanguage,
        systemLanguageCode: String = Locale.getDefault().language
    ): AppLanguage = when (setting) {
        UiLanguage.ZH -> AppLanguage.ZH
        UiLanguage.EN -> AppLanguage.EN
        UiLanguage.RU -> AppLanguage.RU
        UiLanguage.SYSTEM -> AppLanguage.defaultForSystemLocale(systemLanguageCode)
    }

    fun forSetting(
        setting: UiLanguage,
        systemLanguageCode: String = Locale.getDefault().language
    ): UiStrings = when (resolveLanguage(setting, systemLanguageCode)) {
        AppLanguage.ZH -> ZH
        AppLanguage.RU -> RU
        AppLanguage.EN, AppLanguage.AUTO -> EN
    }

    val ZH = UiStrings(
        resolvedAppLanguage = AppLanguage.ZH,
        appTitle = "TogetherSub 同影译",
        appSubtitle = "适配 Togetherly 一起看 · 中/英/俄实时悬浮译文",
        tabHome = "主页",
        tabModels = "离线模型",
        tabSettings = "引擎与样式",
        statusIdle = "未启动",
        statusPaused = "已暂停",
        statusRunning = "运行中",
        startOverlayButton = "开启屏幕悬浮翻译",
        openTogetherlyButton = "打开 Togetherly",
        goHomeButton = "切回桌面看剧",
        stopButton = "停止",
        pauseButton = "暂停",
        resumeButton = "继续",
        lockButton = "锁定防误触",
        unlockButton = "解锁拖拽",
        hideBorderButton = "隐藏蓝框",
        showBorderButton = "显示蓝框",
        rusMissingTitle = "俄语离线识别包尚未就绪",
        rusMissingBody = "看俄语电影需俄语离线 OCR 包，点击前往模型页检查或下载。",
        goToDownload = "去查看",
        translationDirectionTitle = "字幕翻译方向（仅输出译文单语）",
        sourceLangLabel = "视频原字幕语言（识别源）",
        targetLangLabel = "翻译输出语言（悬浮窗显示）",
        swapDesc = "互换语言",
        langAuto = "自动识别",
        langZh = "中文",
        langEn = "英语",
        langRu = "俄语",
        uiLangSystem = "跟随系统 (中/英/俄)",
        uiLangSectionTitle = "软件界面语言 (中文 / English / Русский)",
        permissionsTitle = "运行前权限检查",
        permOverlay = "悬浮窗权限（覆盖在 Togetherly 上方）",
        permNotification = "前台服务通知权限（后台保活与快捷控制）",
        permGrant = "去授权",
        permReady = "已就绪",
        togetherlyGuideTitle = "Togetherly「一起看」使用技巧",
        guideStep1 = "1. 开启后系统弹窗可选择「共享整个屏幕」或「单个应用 → Togetherly」。",
        guideStep2 = "2. 切入 Togetherly 后，把蓝色虚线框拖到视频底部的外语字幕上，右下角圆点可缩放大小。",
        guideStep3 = "3. 竖屏与横屏全屏的位置会自动分开记忆；点左侧「译」小圆球可随时「锁定」防误触或「隐框」。",
        liveStatusTitle = "实时状态与记录",
        hintPrefix = "提示：",
        noLogsYet = "尚未产生字幕识别记录",
        modelsTitle = "离线识别与翻译模型",
        modelsSubtitle = "无网可用、零 API 成本；俄语 OCR 包已内置，按需下载离线翻译包",
        refreshModelsDesc = "刷新状态",
        downloadBundlePrefix = "一键下载核心离线翻译包（剩余 ",
        downloadBundleSuffix = " 个）",
        ocrModelsSection = "1. 离线文字识别包 (Tesseract tessdata_fast)",
        transModelsSection = "2. 离线机器翻译包 (Google ML Kit)",
        mirrorLabel = "OCR 模型下载镜像地址（国内默认 jsDelivr CDN，失败自动回退 GitHub）",
        downloadingText = "下载中…",
        installedText = "已安装",
        downloadButton = "下载",
        deleteModelDesc = "删除模型",
        retryButton = "重试",
        settingsTitle = "引擎与字幕样式设置",
        engineModeSectionTitle = "识别与翻译工作模式",
        engineOfflineTitle = "纯离线本地模式",
        engineOfflineSubtitle = "本地 OCR + ML Kit 离线翻译（无网可用，零 API 费用）",
        engineHybridTitle = "本地 OCR + 云端 AI 翻译",
        engineHybridSubtitle = "本地识字延迟低 + 大模型上下文润色（断网自动切回离线）",
        engineVisionTitle = "云端视觉直译模式",
        engineVisionSubtitle = "直接发送字幕截图给多模态 AI 识图翻译（适合花体/极低对比度字幕）",
        subtitleStyleTitle = "单语译文悬浮窗样式",
        fontSizeLabel = "字体大小",
        bgAlphaLabel = "背景不透明度",
        hideSameLangTitle = "同语种时自动隐藏译文",
        hideSameLangSubtitle = "例如目标语言为中文时，画面出现中文标题则不重复翻译",
        anchorAboveTitle = "译文自动显示在原字幕上方",
        anchorAboveSubtitle = "拖动或缩放蓝框时译文条自动紧贴其上方随动（手动拖走译文条后变为自定义位置）",
        showSourceInOverlayTitle = "悬浮窗附带显示识别原文（对照/排错）",
        showSourceInOverlaySubtitle = "开启后在译文上方附一行小字原文，方便核对蓝框是否准确抓到了原字幕",
        cropPreviewLabel = "蓝框实时截取画面（核对是否对准原字幕）",
        captureTuningTitle = "识别频率与 Togetherly 位置预设",
        captureIntervalLabel = "截帧检测间隔（越小越跟手，越大越省电）",
        enhanceContrastTitle = "字幕高对比度增强",
        enhanceContrastSubtitle = "对俄语/英文字幕进行 2x 放大与灰度对比增强，提升准确率",
        resetPositionsButton = "重置竖屏 / 横屏 Togetherly 默认框选位置",
        cloudApiTitle = "云端 AI 字幕翻译接口（OpenAI 兼容格式）",
        cloudApiHint = "留空 API Key 时将自动使用免费离线 ML Kit 翻译；填写后支持电影上下文连贯翻译。",
        apiBaseUrlLabel = "API Base URL",
        apiModelLabel = "模型名称 (Model)",
        apiKeyLabel = "API Key（仅保存在本机）",
        showKey = "显示",
        hideKey = "隐藏",
        testRussianBtn = "测试俄语翻译",
        testEnglishBtn = "测试英语翻译",
        testSkippedSameLang = "源语言与目标语言一致，已按设置自动跳过显示",
        testFailedPrefix = "测试失败：",
        visionApiTitle = "云端视觉大模型配置（可选：单步识图直译模式）",
        visionApiBaseLabel = "Vision API Base URL",
        visionModelLabel = "视觉模型名称（如 gpt-4o-mini / Qwen2.5-VL）",
        visionKeyLabel = "Vision API Key",
        overlayBoxHint = "字幕识别区 · 可拖拽/右下缩放",
        overlaySubPlaceholder = "译文将显示在这里（可拖动位置）",
        overlaySubWaiting = "等待字幕出现…",
        overlaySubPaused = "字幕翻译已暂停",
        dockPillActive = "译",
        dockPillPaused = "停",
        dockSettings = "设置",
        dockStop = "关闭",
        toastNeedOverlay = "请先授予「显示在其他应用上层」悬浮窗权限",
        toastNoProjection = "未授予屏幕录制权限，无法识别字幕",
        toastSwitchTogetherly = "请切换到 Togetherly「一起看」界面",
        notifTitle = "TogetherSub 字幕翻译运行中",
        notifTextActive = "点击返回应用，或使用通知按钮暂停/停止悬浮字幕",
        notifTextPaused = "识别已暂停 · 点击继续恢复实时翻译",
        autoPrepPreparing = "正在自动准备中/英/俄离线翻译包…（无需配置）",
        autoPrepReady = "中/英/俄识字与云端 AI 翻译已就绪 · 可直接使用",
        autoPrepFailed = "离线翻译包自动拉取受阻，可点重试或填云端 AI Key",
        autoPrepRetry = "重试",
        autoPrepCloudBtn = "去配云端AI",
        pasteKeyBtn = "从剪贴板粘贴 API Key",
        blackFrameWarning = "截取区画面全黑（视频可能开启了防录屏 DRM 保护，或共享单应用时切出了目标应用）",
        sourceOcrPrefix = "原文：",
        updateSectionTitle = "应用自动更新 (GitCode / GitHub)",
        updateCurrentVersionLabel = "当前版本",
        updateAutoCheckTitle = "启动时自动检查新版本",
        updateRepoLabel = "更新仓库或清单地址（GitCode / GitHub / .json）",
        updateMirrorLabel = "GitHub 加速前缀（使用 GitCode 可留空）",
        updateMirrorPresetBtn = "使用 ghfast 加速",
        updateCheckNowBtn = "立即检查更新",
        updateChecking = "正在检查更新…",
        updateUpToDate = "当前已是最新版本",
        updateDialogTitle = "发现新版本",
        updateDownloadNowBtn = "立即下载更新",
        updateInstallNowBtn = "立即安装",
        updateLaterBtn = "稍后再说",
        updateDownloadingPrefix = "正在下载安装包 ",
        updateNeedInstallPerm = "请先在系统设置中允许「安装未知应用」后自动安装"
    )

    val EN = UiStrings(
        resolvedAppLanguage = AppLanguage.EN,
        appTitle = "TogetherSub",
        appSubtitle = "For Togetherly Watch Together · ZH / EN / RU Subtitles",
        tabHome = "Home",
        tabModels = "Models",
        tabSettings = "Settings",
        statusIdle = "Idle",
        statusPaused = "Paused",
        statusRunning = "Running",
        startOverlayButton = "Start Floating Translation",
        openTogetherlyButton = "Open Togetherly",
        goHomeButton = "Go to Home Screen",
        stopButton = "Stop",
        pauseButton = "Pause",
        resumeButton = "Resume",
        lockButton = "Lock Touch",
        unlockButton = "Unlock Drag",
        hideBorderButton = "Hide Frame",
        showBorderButton = "Show Frame",
        rusMissingTitle = "Russian Offline OCR Not Ready",
        rusMissingBody = "Russian movie subtitles require the rus OCR pack. Open Models to inspect or download.",
        goToDownload = "Open",
        translationDirectionTitle = "Subtitle Translation (Translated Text Only)",
        sourceLangLabel = "Video Subtitle Language (Source)",
        targetLangLabel = "Display Language (Floating Subtitle)",
        swapDesc = "Swap languages",
        langAuto = "Auto Detect",
        langZh = "Chinese",
        langEn = "English",
        langRu = "Russian",
        uiLangSystem = "Follow System (ZH/EN/RU)",
        uiLangSectionTitle = "App Interface Language (中文 / English / Русский)",
        permissionsTitle = "Required Permissions",
        permOverlay = "Display Over Other Apps (Overlay over Togetherly)",
        permNotification = "Notifications (Keep foreground capture alive)",
        permGrant = "Grant",
        permReady = "Ready",
        togetherlyGuideTitle = "Togetherly Watch Together Guide",
        guideStep1 = "1. When prompted, choose \"Entire screen\" or \"A single app -> Togetherly\".",
        guideStep2 = "2. Drag the blue dashed frame over movie subtitles and resize via bottom-right dot.",
        guideStep3 = "3. Portrait and landscape positions save separately. Tap the floating pill to lock or hide frame.",
        liveStatusTitle = "Live Status & Logs",
        hintPrefix = "Note: ",
        noLogsYet = "No subtitle events yet",
        modelsTitle = "Offline OCR & Translation Models",
        modelsSubtitle = "Works offline with zero API cost; Russian OCR is bundled, download translation packs below",
        refreshModelsDesc = "Refresh",
        downloadBundlePrefix = "Download Core Offline Packs (",
        downloadBundleSuffix = " left)",
        ocrModelsSection = "1. Offline OCR Packs (Tesseract tessdata_fast)",
        transModelsSection = "2. Offline Translation Packs (Google ML Kit)",
        mirrorLabel = "OCR Mirror Base URL (defaults to jsDelivr CDN with GitHub fallback)",
        downloadingText = "Downloading…",
        installedText = "Installed",
        downloadButton = "Download",
        deleteModelDesc = "Delete model",
        retryButton = "Retry",
        settingsTitle = "Engine & Subtitle Style",
        engineModeSectionTitle = "Recognition & Translation Engine",
        engineOfflineTitle = "Offline Only",
        engineOfflineSubtitle = "On-device OCR + ML Kit offline translation (free, works offline)",
        engineHybridTitle = "Local OCR + Cloud AI Translation",
        engineHybridSubtitle = "Fast local OCR + LLM dialogue polish (falls back offline automatically)",
        engineVisionTitle = "Cloud Vision Direct Translate",
        engineVisionSubtitle = "Sends cropped frame directly to Vision LLM (best for stylized fonts)",
        subtitleStyleTitle = "Monolingual Subtitle Style",
        fontSizeLabel = "Font Size",
        bgAlphaLabel = "Background Opacity",
        hideSameLangTitle = "Hide if Same as Target Language",
        hideSameLangSubtitle = "Avoid duplicating subtitles when source matches target language",
        anchorAboveTitle = "Auto-place Above Original Subtitles",
        anchorAboveSubtitle = "Keep translated bar anchored right above the capture box (drag manually to detach)",
        showSourceInOverlayTitle = "Show Recognized Source Text (Debug)",
        showSourceInOverlaySubtitle = "Display a tiny line of OCR source text above the translation to verify capture alignment",
        cropPreviewLabel = "Live Capture Box Preview (verify subtitle alignment)",
        captureTuningTitle = "Capture Rate & Togetherly Presets",
        captureIntervalLabel = "Frame check interval (lower = faster, higher = saves battery)",
        enhanceContrastTitle = "High-Contrast Subtitle Boost",
        enhanceContrastSubtitle = "2x upscale + grayscale contrast boost for cleaner Cyrillic/English OCR",
        resetPositionsButton = "Reset Portrait & Landscape Togetherly Positions",
        cloudApiTitle = "Cloud AI Translation API (OpenAI-Compatible)",
        cloudApiHint = "Leave API Key empty to use free offline ML Kit; add a key for context-aware movie translation.",
        apiBaseUrlLabel = "API Base URL",
        apiModelLabel = "Model Name",
        apiKeyLabel = "API Key (stored locally)",
        showKey = "Show",
        hideKey = "Hide",
        testRussianBtn = "Test Russian",
        testEnglishBtn = "Test English",
        testSkippedSameLang = "Source matches target language; hidden per settings",
        testFailedPrefix = "Test failed: ",
        visionApiTitle = "Cloud Vision Model (Optional Direct Image Mode)",
        visionApiBaseLabel = "Vision API Base URL",
        visionModelLabel = "Vision Model (e.g. gpt-4o-mini / Qwen2.5-VL)",
        visionKeyLabel = "Vision API Key",
        overlayBoxHint = "OCR Area · Drag / Resize",
        overlaySubPlaceholder = "Translated subtitle appears here (drag to move)",
        overlaySubWaiting = "Waiting for subtitles…",
        overlaySubPaused = "Subtitle translation paused",
        dockPillActive = "Sub",
        dockPillPaused = "||",
        dockSettings = "Setup",
        dockStop = "Stop",
        toastNeedOverlay = "Please allow \"Display over other apps\" first",
        toastNoProjection = "Screen capture permission was denied",
        toastSwitchTogetherly = "Switch to Togetherly Watch Together",
        notifTitle = "TogetherSub Running",
        notifTextActive = "Tap to open app, or use actions to pause/stop",
        notifTextPaused = "Paused · Tap Resume to continue translating",
        autoPrepPreparing = "Preparing ZH/EN/RU offline translation packs…",
        autoPrepReady = "ZH/EN/RU OCR & Cloud AI translation ready to use",
        autoPrepFailed = "Offline pack download failed. Retry or add a Cloud AI Key.",
        autoPrepRetry = "Retry",
        autoPrepCloudBtn = "Cloud AI",
        pasteKeyBtn = "Paste API Key from Clipboard",
        blackFrameWarning = "Captured area is completely black (video may have DRM protection or single-app capture lost focus)",
        sourceOcrPrefix = "OCR: ",
        updateSectionTitle = "In-App Auto Update (GitCode / GitHub)",
        updateCurrentVersionLabel = "Current Version",
        updateAutoCheckTitle = "Auto-check for updates on launch",
        updateRepoLabel = "Update Repo or Manifest URL (GitCode / GitHub / .json)",
        updateMirrorLabel = "GitHub Mirror Prefix (leave blank for GitCode)",
        updateMirrorPresetBtn = "Use ghfast mirror",
        updateCheckNowBtn = "Check for Updates",
        updateChecking = "Checking for updates…",
        updateUpToDate = "Already on the latest version",
        updateDialogTitle = "New Version Available",
        updateDownloadNowBtn = "Download & Update",
        updateInstallNowBtn = "Install Now",
        updateLaterBtn = "Later",
        updateDownloadingPrefix = "Downloading update ",
        updateNeedInstallPerm = "Please allow \"Install unknown apps\" to continue"
    )

    val RU = UiStrings(
        resolvedAppLanguage = AppLanguage.RU,
        appTitle = "TogetherSub",
        appSubtitle = "Для Togetherly · Субтитры ZH / EN / RU в реальном времени",
        tabHome = "Главная",
        tabModels = "Модели",
        tabSettings = "Настройки",
        statusIdle = "Остановлен",
        statusPaused = "Пауза",
        statusRunning = "Активен",
        startOverlayButton = "Запустить перевод субтитров",
        openTogetherlyButton = "Открыть Togetherly",
        goHomeButton = "На рабочий стол",
        stopButton = "Стоп",
        pauseButton = "Пауза",
        resumeButton = "Старт",
        lockButton = "Блокировать",
        unlockButton = "Разблок.",
        hideBorderButton = "Скрыть рамку",
        showBorderButton = "Показать рамку",
        rusMissingTitle = "Офлайн OCR для русского не готов",
        rusMissingBody = "Для русских субтитров нужен пакет rus. Откройте «Модели» для проверки.",
        goToDownload = "Открыть",
        translationDirectionTitle = "Направление перевода (только перевод)",
        sourceLangLabel = "Язык субтитров в видео (источник)",
        targetLangLabel = "Язык отображения (на экране)",
        swapDesc = "Поменять языки",
        langAuto = "Авто",
        langZh = "Китайский",
        langEn = "Английский",
        langRu = "Русский",
        uiLangSystem = "Системный (ZH/EN/RU)",
        uiLangSectionTitle = "Язык интерфейса (中文 / English / Русский)",
        permissionsTitle = "Проверка разрешений",
        permOverlay = "Поверх других окон (для оверлея в Togetherly)",
        permNotification = "Уведомления (фоновая работа службы захвата)",
        permGrant = "Выдать",
        permReady = "Готово",
        togetherlyGuideTitle = "Как пользоваться в Togetherly",
        guideStep1 = "1. При запросе выберите «Весь экран» или «Одно приложение → Togetherly».",
        guideStep2 = "2. Наведите синюю рамку на субтитры видео; размер меняется за правый нижний угол.",
        guideStep3 = "3. Позиции для портрета и пейзажа запоминаются отдельно. Нажмите кнопку «Пер» для блокировки.",
        liveStatusTitle = "Статус и журнал",
        hintPrefix = "Внимание: ",
        noLogsYet = "Записей распознавания пока нет",
        modelsTitle = "Офлайн-модели OCR и перевода",
        modelsSubtitle = "Работают без интернета; русский OCR уже встроен, языковые пакеты можно скачать ниже",
        refreshModelsDesc = "Обновить",
        downloadBundlePrefix = "Скачать основные пакеты (осталось ",
        downloadBundleSuffix = ")",
        ocrModelsSection = "1. Офлайн-пакеты OCR (Tesseract tessdata_fast)",
        transModelsSection = "2. Офлайн-перевод (Google ML Kit)",
        mirrorLabel = "Зеркало для загрузки OCR (по умолчанию jsDelivr CDN, резерв — GitHub)",
        downloadingText = "Загрузка…",
        installedText = "Установлено",
        downloadButton = "Скачать",
        deleteModelDesc = "Удалить модель",
        retryButton = "Повтор",
        settingsTitle = "Движок и стиль субтитров",
        engineModeSectionTitle = "Режим распознавания и перевода",
        engineOfflineTitle = "Только офлайн",
        engineOfflineSubtitle = "Локальный OCR + офлайн-перевод ML Kit (бесплатно и без сети)",
        engineHybridTitle = "Локальный OCR + Облачный AI",
        engineHybridSubtitle = "Быстрый локальный OCR + живой перевод LLM (при сбое сети — офлайн)",
        engineVisionTitle = "Облачный Vision-перевод",
        engineVisionSubtitle = "Распознавание и перевод по кадру через Vision LLM (для сложных шрифтов)",
        subtitleStyleTitle = "Стиль одноязычных субтитров",
        fontSizeLabel = "Размер шрифта",
        bgAlphaLabel = "Прозрачность фона",
        hideSameLangTitle = "Скрывать при совпадении языков",
        hideSameLangSubtitle = "Не показывать перевод, если язык субтитров совпадает с целевым",
        anchorAboveTitle = "Перевод над оригинальными субтитрами",
        anchorAboveSubtitle = "Автоматически крепить перевод над синей рамкой (ручной перенос отключает привязку)",
        showSourceInOverlayTitle = "Показывать распознанный оригинал (проверка)",
        showSourceInOverlaySubtitle = "Маленькая строка оригинала над переводом — помогает проверить, точно ли рамка наведена на субтитры",
        cropPreviewLabel = "Кадр внутри синей рамки (проверьте совпадение с субтитрами)",
        captureTuningTitle = "Частота захвата и позиции Togetherly",
        captureIntervalLabel = "Интервал проверки кадра (меньше — быстрее, больше — экономия заряда)",
        enhanceContrastTitle = "Повышение контраста субтитров",
        enhanceContrastSubtitle = "Увеличение 2x и ч/б контраст для более чёткого распознавания кириллицы и латиницы",
        resetPositionsButton = "Сбросить позиции рамок для Togetherly",
        cloudApiTitle = "Облачный AI перевод (формат OpenAI)",
        cloudApiHint = "Оставьте ключ пустым для бесплатного офлайн-перевода ML Kit.",
        apiBaseUrlLabel = "API Base URL",
        apiModelLabel = "Модель (Model)",
        apiKeyLabel = "API Key (хранится локально)",
        showKey = "Показать",
        hideKey = "Скрыть",
        testRussianBtn = "Тест RU",
        testEnglishBtn = "Тест EN",
        testSkippedSameLang = "Языки совпадают — скрыто по настройкам",
        testFailedPrefix = "Ошибка теста: ",
        visionApiTitle = "Настройка Vision LLM (опционально)",
        visionApiBaseLabel = "Vision API Base URL",
        visionModelLabel = "Vision модель (напр. gpt-4o-mini)",
        visionKeyLabel = "Vision API Key",
        overlayBoxHint = "Область OCR · Тяните / Размер",
        overlaySubPlaceholder = "Здесь появится перевод (можно перетащить)",
        overlaySubWaiting = "Ожидание субтитров…",
        overlaySubPaused = "Перевод на паузе",
        dockPillActive = "Пер",
        dockPillPaused = "||",
        dockSettings = "Настр",
        dockStop = "Стоп",
        toastNeedOverlay = "Сначала выдайте разрешение «Поверх других окон»",
        toastNoProjection = "Доступ к захвату экрана не предоставлен",
        toastSwitchTogetherly = "Переключитесь на экран Togetherly",
        notifTitle = "TogetherSub работает",
        notifTextActive = "Нажмите, чтобы открыть, или используйте кнопки паузы и остановки",
        notifTextPaused = "Пауза · Нажмите Старт для возобновления",
        autoPrepPreparing = "Загрузка офлайн-пакетов перевода ZH/EN/RU…",
        autoPrepReady = "Распознавание ZH/EN/RU и AI-перевод готовы к работе",
        autoPrepFailed = "Не удалось скачать пакеты. Повторите или укажите ключ AI.",
        autoPrepRetry = "Повтор",
        autoPrepCloudBtn = "Настр. AI",
        pasteKeyBtn = "Вставить API Key из буфера",
        blackFrameWarning = "Область захвата полностью чёрная (возможно, видео защищено DRM или вы вышли из выбранного приложения)",
        sourceOcrPrefix = "OCR: ",
        updateSectionTitle = "Автообновление (GitCode / GitHub)",
        updateCurrentVersionLabel = "Текущая версия",
        updateAutoCheckTitle = "Проверять обновления при запуске",
        updateRepoLabel = "Репозиторий или URL манифеста (.json)",
        updateMirrorLabel = "Зеркало для GitHub (для GitCode оставьте пустым)",
        updateMirrorPresetBtn = "Ускорение ghfast",
        updateCheckNowBtn = "Проверить обновления",
        updateChecking = "Проверка обновлений…",
        updateUpToDate = "Установлена последняя версия",
        updateDialogTitle = "Доступна новая версия",
        updateDownloadNowBtn = "Скачать и обновить",
        updateInstallNowBtn = "Установить сейчас",
        updateLaterBtn = "Позже",
        updateDownloadingPrefix = "Загрузка обновления ",
        updateNeedInstallPerm = "Разрешите установку из неизвестных источников"
    )
}
