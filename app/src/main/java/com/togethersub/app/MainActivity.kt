package com.togethersub.app

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DownloadForOffline
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.togethersub.app.service.SubtitleCaptureService
import com.togethersub.app.ui.MainViewModel
import com.togethersub.app.ui.UpdatePhase
import com.togethersub.app.ui.i18n.AppI18n
import com.togethersub.app.ui.i18n.LocalUiStrings
import com.togethersub.app.ui.screens.HomeScreen
import com.togethersub.app.ui.screens.ModelsScreen
import com.togethersub.app.ui.screens.SettingsScreen
import com.togethersub.app.ui.theme.TogetherSubTheme
import java.io.File

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    private val overlaySettingsLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        viewModel.refreshPermissions()
    }

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        viewModel.refreshPermissions()
    }

    private val installPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        val updater = (application as TogetherSubApp).container.appUpdater
        val pendingFile = viewModel.updateState.value.downloadedApk
        if (pendingFile != null && updater.canRequestPackageInstalls()) {
            startActivity(updater.createInstallIntent(pendingFile))
        }
    }

    private val screenCaptureLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val s = AppI18n.forSetting(viewModel.settings.value.uiLanguage)
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            val serviceIntent = Intent(this, SubtitleCaptureService::class.java).apply {
                putExtra(SubtitleCaptureService.EXTRA_RESULT_CODE, result.resultCode)
                putExtra(SubtitleCaptureService.EXTRA_RESULT_DATA, result.data)
            }
            startForegroundService(serviceIntent)
        } else {
            Toast.makeText(this, s.toastNoProjection, Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            TogetherSubTheme {
                val settings by viewModel.settings.collectAsStateWithLifecycle()
                val subtitleState by viewModel.subtitleState.collectAsStateWithLifecycle()
                val latestCropPreview by viewModel.latestCropPreview.collectAsStateWithLifecycle()
                val models by viewModel.models.collectAsStateWithLifecycle()
                val hasOverlay by viewModel.hasOverlayPermission.collectAsStateWithLifecycle()
                val hasNotif by viewModel.hasNotificationPermission.collectAsStateWithLifecycle()
                val togetherlyPkg by viewModel.togetherlyPackage.collectAsStateWithLifecycle()
                val testMsg by viewModel.testResultMessage.collectAsStateWithLifecycle()
                val isTesting by viewModel.isTesting.collectAsStateWithLifecycle()
                val autoPrepState by viewModel.autoPrepState.collectAsStateWithLifecycle()
                val updateState by viewModel.updateState.collectAsStateWithLifecycle()

                val uiStrings = AppI18n.forSetting(settings.uiLanguage)
                var selectedTab by rememberSaveable { mutableIntStateOf(0) }

                CompositionLocalProvider(LocalUiStrings provides uiStrings) {
                    Scaffold(
                        bottomBar = {
                            NavigationBar {
                                NavigationBarItem(
                                    selected = selectedTab == 0,
                                    onClick = { selectedTab = 0 },
                                    icon = { Icon(Icons.Rounded.Home, contentDescription = null) },
                                    label = { Text(uiStrings.tabHome) }
                                )
                                NavigationBarItem(
                                    selected = selectedTab == 1,
                                    onClick = { selectedTab = 1 },
                                    icon = { Icon(Icons.Rounded.DownloadForOffline, contentDescription = null) },
                                    label = { Text(uiStrings.tabModels) }
                                )
                                NavigationBarItem(
                                    selected = selectedTab == 2,
                                    onClick = { selectedTab = 2 },
                                    icon = { Icon(Icons.Rounded.Tune, contentDescription = null) },
                                    label = { Text(uiStrings.tabSettings) }
                                )
                            }
                        }
                    ) { innerPadding ->
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(innerPadding)
                        ) {
                            when (selectedTab) {
                                0 -> HomeScreen(
                                    settings = settings,
                                    subtitleState = subtitleState,
                                    latestCropPreview = latestCropPreview,
                                    models = models,
                                    hasOverlayPermission = hasOverlay,
                                    hasNotificationPermission = hasNotif,
                                    togetherlyPackage = togetherlyPkg,
                                    autoPrepState = autoPrepState,
                                    onRetryAutoPrep = { viewModel.prepareOfflineEssentials() },
                                    onGoToSettings = { selectedTab = 2 },
                                    onSelectUiLanguage = { viewModel.setUiLanguage(it) },
                                    onRequestOverlayPermission = { openOverlayPermissionSettings() },
                                    onRequestNotificationPermission = { requestNotificationPermission() },
                                    onStartCapture = { launchCaptureFlow(uiStrings.toastNeedOverlay) },
                                    onStopCapture = {
                                        startService(
                                            Intent(this@MainActivity, SubtitleCaptureService::class.java)
                                                .setAction(SubtitleCaptureService.ACTION_STOP)
                                        )
                                    },
                                    onTogglePause = {
                                        startService(
                                            Intent(this@MainActivity, SubtitleCaptureService::class.java)
                                                .setAction(SubtitleCaptureService.ACTION_TOGGLE_PAUSE)
                                        )
                                    },
                                    onToggleLock = {
                                        viewModel.updateSettings { it.copy(overlayLocked = !it.overlayLocked) }
                                    },
                                    onToggleBorder = {
                                        viewModel.updateSettings { it.copy(borderHidden = !it.borderHidden) }
                                    },
                                    onOpenTogetherlyOrHome = {
                                        openTogetherlyOrHome(togetherlyPkg, uiStrings.toastSwitchTogetherly)
                                    },
                                    onSelectSource = { viewModel.setSourceLanguage(it) },
                                    onSelectTarget = { viewModel.setTargetLanguage(it) },
                                    onSwapLanguages = { viewModel.swapLanguages() },
                                    onIdentifyShow = {
                                        startService(
                                            Intent(this@MainActivity, SubtitleCaptureService::class.java)
                                                .setAction(SubtitleCaptureService.ACTION_IDENTIFY_SHOW)
                                        )
                                    },
                                    onClearShow = { viewModel.clearActiveShow() },
                                    onGoToModels = { selectedTab = 1 }
                                )

                                1 -> ModelsScreen(
                                    models = models,
                                    tessMirrorUrl = settings.tessMirrorBaseUrl,
                                    onUpdateTessMirrorUrl = { url ->
                                        viewModel.updateSettings { it.copy(tessMirrorBaseUrl = url) }
                                    },
                                    onRefresh = { viewModel.refreshModels() },
                                    onDownload = { viewModel.downloadModel(it) },
                                    onDelete = { viewModel.deleteModel(it) }
                                )

                                else -> SettingsScreen(
                                    settings = settings,
                                    subtitleState = subtitleState,
                                    isTesting = isTesting,
                                    testResultMessage = testMsg,
                                    updateState = updateState,
                                    onSelectUiLanguage = { viewModel.setUiLanguage(it) },
                                    onSelectEngineMode = { viewModel.setEngineMode(it) },
                                    onSelectOcrBackend = { viewModel.setOcrBackend(it) },
                                    onUpdateSettings = { viewModel.updateSettings(it) },
                                    onGenerateShowGlossary = { viewModel.generateGlossaryForTitle(it) },
                                    onIdentifyShowNow = {
                                        startService(
                                            Intent(this@MainActivity, SubtitleCaptureService::class.java)
                                                .setAction(SubtitleCaptureService.ACTION_IDENTIFY_SHOW)
                                        )
                                    },
                                    onClearShow = { viewModel.clearActiveShow() },
                                    onResetPositions = { viewModel.resetPositionsForTogetherly() },
                                    onTestPipeline = { text, lang ->
                                        viewModel.testTranslationPipeline(text, lang)
                                    },
                                    onCheckUpdates = { viewModel.checkForUpdates(silentIfUnavailable = false) },
                                    onDownloadUpdate = {
                                        viewModel.downloadUpdateAndInstall(::triggerApkInstall)
                                    }
                                )
                            }
                        }
                    }

                    if (updateState.showDialog && updateState.info != null) {
                        val info = updateState.info!!
                        AlertDialog(
                            onDismissRequest = {
                                if (updateState.phase != UpdatePhase.DOWNLOADING) {
                                    viewModel.dismissUpdateDialog()
                                }
                            },
                            title = { Text("${uiStrings.updateDialogTitle}: ${info.versionName}") },
                            text = {
                                Column(modifier = Modifier.fillMaxWidth()) {
                                    if (info.changelog.isNotBlank()) {
                                        Text(info.changelog)
                                        Spacer(Modifier.height(10.dp))
                                    }
                                    if (updateState.phase == UpdatePhase.DOWNLOADING) {
                                        LinearProgressIndicator(
                                            progress = { updateState.progressPercent / 100f },
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                        Spacer(Modifier.height(6.dp))
                                        Text("${uiStrings.updateDownloadingPrefix}${updateState.progressPercent}%")
                                    }
                                }
                            },
                            confirmButton = {
                                when (updateState.phase) {
                                    UpdatePhase.DOWNLOADING -> Unit
                                    UpdatePhase.READY_TO_INSTALL -> {
                                        Button(onClick = {
                                            updateState.downloadedApk?.let(::triggerApkInstall)
                                        }) {
                                            Text(uiStrings.updateInstallNowBtn)
                                        }
                                    }
                                    else -> {
                                        Button(onClick = {
                                            viewModel.downloadUpdateAndInstall(::triggerApkInstall)
                                        }) {
                                            Text(uiStrings.updateDownloadNowBtn)
                                        }
                                    }
                                }
                            },
                            dismissButton = {
                                if (updateState.phase != UpdatePhase.DOWNLOADING) {
                                    TextButton(onClick = { viewModel.dismissUpdateDialog() }) {
                                        Text(uiStrings.updateLaterBtn)
                                    }
                                }
                            }
                        )
                    }
                }
            }
        }
    }

    private fun triggerApkInstall(apkFile: File) {
        val updater = (application as TogetherSubApp).container.appUpdater
        val s = AppI18n.forSetting(viewModel.settings.value.uiLanguage)
        if (!updater.canRequestPackageInstalls()) {
            Toast.makeText(this, s.updateNeedInstallPerm, Toast.LENGTH_LONG).show()
            val permIntent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:$packageName")
            )
            installPermissionLauncher.launch(permIntent)
            return
        }
        startActivity(updater.createInstallIntent(apkFile))
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshPermissions()
        viewModel.detectTogetherlyApp()
    }

    private fun launchCaptureFlow(needOverlayToast: String) {
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, needOverlayToast, Toast.LENGTH_SHORT).show()
            openOverlayPermissionSettings()
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !viewModel.hasNotificationPermission.value
        ) {
            requestNotificationPermission()
        }
        val projectionManager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        screenCaptureLauncher.launch(projectionManager.createScreenCaptureIntent())
    }

    private fun openOverlayPermissionSettings() {
        val intent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:$packageName")
        )
        overlaySettingsLauncher.launch(intent)
    }

    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    private fun openTogetherlyOrHome(togetherlyPackage: String?, switchToast: String) {
        if (togetherlyPackage != null) {
            val launch = packageManager.getLaunchIntentForPackage(togetherlyPackage)
            if (launch != null) {
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                startActivity(launch)
                return
            }
        }
        val home = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_HOME)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        startActivity(home)
        Toast.makeText(this, switchToast, Toast.LENGTH_SHORT).show()
    }
}
