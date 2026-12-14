package com.togethersub.app.ui.screens

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.togethersub.app.model.AppLanguage
import com.togethersub.app.model.AppSettings
import com.togethersub.app.model.OcrBackend
import com.togethersub.app.model.OfflineModelItem
import com.togethersub.app.model.SubtitleState
import com.togethersub.app.model.UiLanguage
import com.togethersub.app.ui.AutoPrepState
import com.togethersub.app.ui.i18n.LocalUiStrings

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HomeScreen(
    settings: AppSettings,
    subtitleState: SubtitleState,
    latestCropPreview: Bitmap?,
    models: List<OfflineModelItem>,
    hasOverlayPermission: Boolean,
    hasNotificationPermission: Boolean,
    togetherlyPackage: String?,
    autoPrepState: AutoPrepState,
    onRetryAutoPrep: () -> Unit,
    onGoToSettings: () -> Unit,
    onSelectUiLanguage: (UiLanguage) -> Unit,
    onRequestOverlayPermission: () -> Unit,
    onRequestNotificationPermission: () -> Unit,
    onStartCapture: () -> Unit,
    onStopCapture: () -> Unit,
    onTogglePause: () -> Unit,
    onToggleLock: () -> Unit,
    onToggleBorder: () -> Unit,
    onOpenTogetherlyOrHome: () -> Unit,
    onSelectSource: (AppLanguage) -> Unit,
    onSelectTarget: (AppLanguage) -> Unit,
    onSwapLanguages: () -> Unit,
    onIdentifyShow: () -> Unit,
    onClearShow: () -> Unit,
    onGoToModels: () -> Unit
) {
    val s = LocalUiStrings.current
    val rusOcrReady = models.isEmpty() || models.firstOrNull { it.id == "ocr_ru" }?.isDownloaded == true
    val scrollState = rememberScrollState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Hero card
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(20.dp)
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = s.appTitle,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = s.appSubtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    StatusDotBadge(
                        isRunning = subtitleState.isServiceRunning,
                        isPaused = subtitleState.isPaused,
                        idleLabel = s.statusIdle,
                        pausedLabel = s.statusPaused,
                        runningLabel = s.statusRunning
                    )
                }

                // Quick 1-tap App Interface Language switcher (System / 中文 / English / Русский)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    UiLanguage.entries.forEach { uiLang ->
                        FilterChip(
                            selected = settings.uiLanguage == uiLang,
                            onClick = { onSelectUiLanguage(uiLang) },
                            label = {
                                Text(
                                    text = s.uiLanguageOptionLabel(uiLang),
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                        )
                    }
                }

                if (!subtitleState.isServiceRunning) {
                    Button(
                        onClick = onStartCapture,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = s.startOverlayButton,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        FilledTonalButton(
                            onClick = onOpenTogetherlyOrHome,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (togetherlyPackage != null) s.openTogetherlyButton else s.goHomeButton)
                        }
                        Button(
                            onClick = onStopCapture,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.error
                            ),
                            modifier = Modifier.height(48.dp),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Icon(Icons.Rounded.Stop, contentDescription = null)
                            Spacer(Modifier.width(4.dp))
                            Text(s.stopButton)
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = onTogglePause,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(
                                if (subtitleState.isPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(if (subtitleState.isPaused) s.resumeButton else s.pauseButton)
                        }
                        OutlinedButton(
                            onClick = onToggleLock,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(
                                if (settings.overlayLocked) Icons.Rounded.LockOpen else Icons.Rounded.Lock,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(if (settings.overlayLocked) s.unlockButton else s.lockButton)
                        }
                        OutlinedButton(
                            onClick = onToggleBorder,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(
                                if (settings.borderHidden) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(if (settings.borderHidden) s.showBorderButton else s.hideBorderButton)
                        }
                    }
                }
            }
        }

        // Auto-prep status strip (ensures out-of-the-box offline ZH/EN/RU readiness)
        Card(
            colors = CardDefaults.cardColors(
                containerColor = when (autoPrepState) {
                    AutoPrepState.READY -> Color(0xFF132A24)
                    AutoPrepState.FAILED -> Color(0xFF2B2214)
                    AutoPrepState.PREPARING -> MaterialTheme.colorScheme.surfaceVariant
                }
            ),
            shape = RoundedCornerShape(16.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                when (autoPrepState) {
                    AutoPrepState.PREPARING -> {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(10.dp))
                        Text(s.autoPrepPreparing, style = MaterialTheme.typography.bodySmall)
                    }
                    AutoPrepState.READY -> {
                        Icon(
                            Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            tint = Color(0xFF34D399),
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            s.autoPrepReady,
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFFA7F3D0)
                        )
                    }
                    AutoPrepState.FAILED -> {
                        Icon(
                            Icons.Rounded.WarningAmber,
                            contentDescription = null,
                            tint = Color(0xFFFBBF24),
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            s.autoPrepFailed,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = onRetryAutoPrep) { Text(s.autoPrepRetry) }
                        TextButton(onClick = onGoToSettings) { Text(s.autoPrepCloudBtn) }
                    }
                }
            }
        }

        // Russian OCR readiness notice (only relevant when switched to legacy ML Kit/Tesseract backend)
        if (settings.ocrBackend == OcrBackend.MLKIT_TESSERACT &&
            (settings.sourceLanguage == AppLanguage.RU || settings.sourceLanguage == AppLanguage.AUTO) &&
            !rusOcrReady
        ) {
            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFF2B2214)),
                shape = RoundedCornerShape(16.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Rounded.WarningAmber,
                        contentDescription = null,
                        tint = Color(0xFFFBBF24)
                    )
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = s.rusMissingTitle,
                            fontWeight = FontWeight.SemiBold,
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Text(
                            text = s.rusMissingBody,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    TextButton(onClick = onGoToModels) {
                        Text(s.goToDownload)
                    }
                }
            }
        }

        // Language selector card
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(18.dp)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = s.translationDirectionTitle,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = onSwapLanguages,
                        enabled = settings.sourceLanguage != AppLanguage.AUTO
                    ) {
                        Icon(Icons.Rounded.SwapHoriz, contentDescription = s.swapDesc)
                    }
                }

                Text(
                    text = s.sourceLangLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    AppLanguage.selectableSources.forEach { lang ->
                        FilterChip(
                            selected = settings.sourceLanguage == lang,
                            onClick = { onSelectSource(lang) },
                            label = { Text(s.languageName(lang)) }
                        )
                    }
                }

                Text(
                    text = s.targetLangLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    AppLanguage.selectableTargets.forEach { lang ->
                        FilterChip(
                            selected = settings.targetLanguage == lang,
                            onClick = { onSelectTarget(lang) },
                            label = { Text("${s.languageName(lang)} (${lang.nativeName})") }
                        )
                    }
                }
            }
        }

        // Active TV show / movie context quick strip
        if (settings.activeShowTitle.isNotBlank() ||
            subtitleState.showIdentifyStatus.isNotBlank() ||
            subtitleState.isServiceRunning
        ) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(18.dp)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (settings.activeShowTitle.isNotBlank()) {
                                "${s.showContextSectionTitle}: 《${settings.activeShowTitle}》"
                            } else {
                                s.showContextSectionTitle
                            },
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f)
                        )
                        if (subtitleState.isIdentifyingShow) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        }
                    }
                    if (subtitleState.showIdentifyStatus.isNotBlank()) {
                        Text(
                            text = subtitleState.showIdentifyStatus,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.secondary
                        )
                    }
                    if (settings.activeShowGlossary.isNotBlank()) {
                        Text(
                            text = settings.activeShowGlossary.take(180),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (subtitleState.isServiceRunning) {
                            FilledTonalButton(
                                onClick = onIdentifyShow,
                                enabled = !subtitleState.isIdentifyingShow,
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text(s.showScanNowBtn)
                            }
                        }
                        if (settings.activeShowTitle.isNotBlank() || settings.activeShowGlossary.isNotBlank()) {
                            OutlinedButton(
                                onClick = onClearShow,
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text(s.showClearBtn)
                            }
                        } else {
                            OutlinedButton(
                                onClick = onGoToSettings,
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text(s.dockSettings)
                            }
                        }
                    }
                }
            }
        }

        // Permissions checklist
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(18.dp)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = s.permissionsTitle,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                PermissionRow(
                    title = s.permOverlay,
                    granted = hasOverlayPermission,
                    grantLabel = s.permGrant,
                    readyLabel = s.permReady,
                    onGrant = onRequestOverlayPermission
                )
                PermissionRow(
                    title = s.permNotification,
                    granted = hasNotificationPermission,
                    grantLabel = s.permGrant,
                    readyLabel = s.permReady,
                    onGrant = onRequestNotificationPermission
                )
            }
        }

        // Togetherly usage guide
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
            shape = RoundedCornerShape(18.dp)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = s.togetherlyGuideTitle,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = s.guideStep1,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = s.guideStep2,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = s.guideStep3,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Live diagnostics & recent logs
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(18.dp)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = s.liveStatusTitle,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "${subtitleState.lastEngineLabel.ifBlank { s.statusReadyLabel }} · ${subtitleState.lastLatencyMs}ms",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.secondary
                    )
                }

                if (!subtitleState.errorMessage.isNullOrBlank()) {
                    Text(
                        text = "${s.hintPrefix}${subtitleState.errorMessage}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }

                if (latestCropPreview != null && !latestCropPreview.isRecycled) {
                    Text(
                        text = s.cropPreviewLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Image(
                        bitmap = latestCropPreview.asImageBitmap(),
                        contentDescription = s.cropPreviewLabel,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 40.dp, max = 96.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .border(1.dp, Color(0xFF334155), RoundedCornerShape(8.dp))
                            .background(Color.Black)
                    )
                }

                if (subtitleState.captureDebugInfo.isNotBlank() || subtitleState.recognizedSourceText.isNotBlank()) {
                    Text(
                        text = buildString {
                            if (subtitleState.captureDebugInfo.isNotBlank()) {
                                append("[${subtitleState.captureDebugInfo}] ")
                            }
                            if (subtitleState.recognizedSourceText.isNotBlank()) {
                                append("${s.sourceOcrPrefix}${subtitleState.recognizedSourceText}")
                            }
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (subtitleState.translatedText.isNotBlank()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color(0xAA0A0C16))
                            .padding(10.dp)
                    ) {
                        Text(
                            text = subtitleState.translatedText,
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White
                        )
                    }
                }

                if (subtitleState.recentLogs.isEmpty()) {
                    Text(
                        text = s.noLogsYet,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    subtitleState.recentLogs.takeLast(6).asReversed().forEach { line ->
                        Text(
                            text = line,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusDotBadge(
    isRunning: Boolean,
    isPaused: Boolean,
    idleLabel: String,
    pausedLabel: String,
    runningLabel: String
) {
    val (color, label) = when {
        !isRunning -> Color(0xFF64748B) to idleLabel
        isPaused -> Color(0xFFFBBF24) to pausedLabel
        else -> Color(0xFF34D399) to runningLabel
    }
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(20.dp))
            .border(1.dp, color.copy(alpha = 0.5f), RoundedCornerShape(20.dp))
            .background(color.copy(alpha = 0.14f))
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(color)
        )
        Text(text = label, style = MaterialTheme.typography.labelSmall, color = color)
    }
}

@Composable
private fun PermissionRow(
    title: String,
    granted: Boolean,
    grantLabel: String,
    readyLabel: String,
    onGrant: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = if (granted) Icons.Rounded.CheckCircle else Icons.Rounded.WarningAmber,
                contentDescription = null,
                tint = if (granted) Color(0xFF34D399) else Color(0xFFFBBF24),
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(8.dp))
            Text(text = title, style = MaterialTheme.typography.bodySmall)
        }
        if (!granted) {
            TextButton(onClick = onGrant) {
                Text(grantLabel)
            }
        } else {
            Text(
                text = readyLabel,
                style = MaterialTheme.typography.labelSmall,
                color = Color(0xFF34D399)
            )
        }
    }
}
