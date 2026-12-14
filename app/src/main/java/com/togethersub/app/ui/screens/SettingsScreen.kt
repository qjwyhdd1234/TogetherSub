package com.togethersub.app.ui.screens

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.togethersub.app.BuildConfig
import com.togethersub.app.model.AppLanguage
import com.togethersub.app.model.AppSettings
import com.togethersub.app.model.EngineMode
import com.togethersub.app.model.UiLanguage
import com.togethersub.app.ui.UpdatePhase
import com.togethersub.app.ui.UpdateUiState
import com.togethersub.app.ui.i18n.LocalUiStrings
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    settings: AppSettings,
    isTesting: Boolean,
    testResultMessage: String?,
    updateState: UpdateUiState,
    onSelectUiLanguage: (UiLanguage) -> Unit,
    onSelectEngineMode: (EngineMode) -> Unit,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit,
    onResetPositions: () -> Unit,
    onTestPipeline: (String, AppLanguage) -> Unit,
    onCheckUpdates: () -> Unit,
    onDownloadUpdate: () -> Unit
) {
    val s = LocalUiStrings.current
    val clipboardManager = LocalClipboardManager.current
    var showApiKey by remember { mutableStateOf(false) }
    var showVisionKey by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = s.settingsTitle,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold
        )

        // App UI Language selector (System / Chinese / English / Russian)
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(18.dp)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = s.uiLangSectionTitle,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    UiLanguage.entries.forEach { uiLang ->
                        FilterChip(
                            selected = settings.uiLanguage == uiLang,
                            onClick = { onSelectUiLanguage(uiLang) },
                            label = { Text(s.uiLanguageOptionLabel(uiLang)) }
                        )
                    }
                }
            }
        }

        // Engine mode selector
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(18.dp)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = s.engineModeSectionTitle,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                EngineMode.entries.forEach { mode ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = settings.engineMode == mode,
                            onClick = { onSelectEngineMode(mode) }
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = s.engineTitle(mode),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = s.engineSubtitle(mode),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        // Subtitle appearance (monolingual)
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(18.dp)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = s.subtitleStyleTitle,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF1F2937))
                        .padding(vertical = 16.dp, horizontal = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color(0xFF0C0E18).copy(alpha = settings.subtitleBgAlpha))
                            .padding(horizontal = 14.dp, vertical = 8.dp)
                    ) {
                        Text(
                            text = when (settings.targetLanguage) {
                                AppLanguage.ZH -> "很高兴认识你，我们一起看这部电影吧。"
                                AppLanguage.EN -> "Nice to meet you, let's watch this movie together."
                                AppLanguage.RU -> "Приятно познакомиться, давай посмотрим этот фильм вместе."
                                AppLanguage.AUTO -> ""
                            },
                            color = Color.White,
                            fontSize = settings.subtitleFontSizeSp.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = settings.subtitleMaxLines
                        )
                    }
                }

                Text(
                    text = "${s.fontSizeLabel}: ${settings.subtitleFontSizeSp.roundToInt()} sp",
                    style = MaterialTheme.typography.bodySmall
                )
                Slider(
                    value = settings.subtitleFontSizeSp,
                    onValueChange = { v -> onUpdateSettings { it.copy(subtitleFontSizeSp = v) } },
                    valueRange = 13f..30f
                )

                Text(
                    text = "${s.bgAlphaLabel}: ${(settings.subtitleBgAlpha * 100).roundToInt()}%",
                    style = MaterialTheme.typography.bodySmall
                )
                Slider(
                    value = settings.subtitleBgAlpha,
                    onValueChange = { v -> onUpdateSettings { it.copy(subtitleBgAlpha = v) } },
                    valueRange = 0f..0.95f
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(s.hideSameLangTitle, style = MaterialTheme.typography.bodyMedium)
                        Text(
                            s.hideSameLangSubtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = settings.hideSameLanguageSubtitle,
                        onCheckedChange = { checked ->
                            onUpdateSettings { it.copy(hideSameLanguageSubtitle = checked) }
                        }
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(s.anchorAboveTitle, style = MaterialTheme.typography.bodyMedium)
                        Text(
                            s.anchorAboveSubtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = settings.anchorSubtitleAbove,
                        onCheckedChange = { checked ->
                            onUpdateSettings { it.copy(anchorSubtitleAbove = checked) }
                        }
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(s.showSourceInOverlayTitle, style = MaterialTheme.typography.bodyMedium)
                        Text(
                            s.showSourceInOverlaySubtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = settings.showSourceTextInOverlay,
                        onCheckedChange = { checked ->
                            onUpdateSettings { it.copy(showSourceTextInOverlay = checked) }
                        }
                    )
                }
            }
        }

        // Capture tuning
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(18.dp)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = s.captureTuningTitle,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "${s.captureIntervalLabel}: ${settings.captureIntervalMs} ms",
                    style = MaterialTheme.typography.bodySmall
                )
                Slider(
                    value = settings.captureIntervalMs.toFloat(),
                    onValueChange = { v ->
                        val snapped = ((v / 50f).roundToInt() * 50L).coerceIn(200L, 1200L)
                        onUpdateSettings { it.copy(captureIntervalMs = snapped) }
                    },
                    valueRange = 200f..1200f
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(s.enhanceContrastTitle, style = MaterialTheme.typography.bodyMedium)
                        Text(
                            s.enhanceContrastSubtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = settings.enhanceSubtitleContrast,
                        onCheckedChange = { checked ->
                            onUpdateSettings { it.copy(enhanceSubtitleContrast = checked) }
                        }
                    )
                }

                OutlinedButton(
                    onClick = onResetPositions,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text(s.resetPositionsButton)
                }
            }
        }

        // Cloud Text Translation API
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(18.dp)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = s.cloudApiTitle,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = s.cloudApiHint,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    AssistChip(
                        onClick = {
                            onUpdateSettings {
                                it.copy(
                                    apiBaseUrl = "https://api.deepseek.com/v1",
                                    apiModel = "deepseek-chat"
                                )
                            }
                        },
                        label = { Text("DeepSeek") }
                    )
                    AssistChip(
                        onClick = {
                            onUpdateSettings {
                                it.copy(
                                    apiBaseUrl = "https://api.openai.com/v1",
                                    apiModel = "gpt-4o-mini"
                                )
                            }
                        },
                        label = { Text("OpenAI") }
                    )
                    AssistChip(
                        onClick = {
                            onUpdateSettings {
                                it.copy(
                                    apiBaseUrl = "https://api.siliconflow.cn/v1",
                                    apiModel = "tencent/Hunyuan-MT-7B"
                                )
                            }
                        },
                        label = { Text("SiliconFlow (Hunyuan-MT)") }
                    )
                    AssistChip(
                        onClick = {
                            onUpdateSettings {
                                it.copy(
                                    apiBaseUrl = "https://api.siliconflow.cn/v1",
                                    apiModel = "THUDM/GLM-4-9B-0414"
                                )
                            }
                        },
                        label = { Text("SiliconFlow (GLM-4-9B)") }
                    )
                    AssistChip(
                        onClick = {
                            onUpdateSettings {
                                it.copy(
                                    apiBaseUrl = "https://api.siliconflow.cn/v1",
                                    apiModel = "Qwen/Qwen2.5-7B-Instruct"
                                )
                            }
                        },
                        label = { Text("SiliconFlow (Qwen2.5-7B)") }
                    )
                }

                OutlinedTextField(
                    value = settings.apiBaseUrl,
                    onValueChange = { v -> onUpdateSettings { it.copy(apiBaseUrl = v) } },
                    label = { Text(s.apiBaseUrlLabel) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = settings.apiModel,
                    onValueChange = { v -> onUpdateSettings { it.copy(apiModel = v) } },
                    label = { Text(s.apiModelLabel) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = settings.apiKey,
                    onValueChange = { v -> onUpdateSettings { it.copy(apiKey = v) } },
                    label = { Text(s.apiKeyLabel) },
                    singleLine = true,
                    visualTransformation = if (showApiKey) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        OutlinedButton(onClick = { showApiKey = !showApiKey }) {
                            Text(if (showApiKey) s.hideKey else s.showKey)
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedButton(
                    onClick = {
                        val clip = clipboardManager.getText()?.text?.trim()
                        if (!clip.isNullOrEmpty()) {
                            onUpdateSettings { it.copy(apiKey = clip) }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text(s.pasteKeyBtn)
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilledTonalButton(
                        onClick = {
                            onTestPipeline("Я так рад, что мы смотрим это вместе.", AppLanguage.RU)
                        },
                        enabled = !isTesting,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(s.testRussianBtn)
                    }
                    FilledTonalButton(
                        onClick = {
                            onTestPipeline("Don't worry, we'll figure it out together.", AppLanguage.EN)
                        },
                        enabled = !isTesting,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(s.testEnglishBtn)
                    }
                }

                if (!testResultMessage.isNullOrBlank()) {
                    Text(
                        text = testResultMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.secondary
                    )
                }
            }
        }

        // Cloud Vision VLM API
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(18.dp)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = s.visionApiTitle,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                OutlinedTextField(
                    value = settings.visionApiBaseUrl,
                    onValueChange = { v -> onUpdateSettings { it.copy(visionApiBaseUrl = v) } },
                    label = { Text(s.visionApiBaseLabel) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = settings.visionModel,
                    onValueChange = { v -> onUpdateSettings { it.copy(visionModel = v) } },
                    label = { Text(s.visionModelLabel) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = settings.visionApiKey,
                    onValueChange = { v -> onUpdateSettings { it.copy(visionApiKey = v) } },
                    label = { Text(s.visionKeyLabel) },
                    singleLine = true,
                    visualTransformation = if (showVisionKey) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        Button(onClick = { showVisionKey = !showVisionKey }) {
                            Text(if (showVisionKey) s.hideKey else s.showKey)
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        // In-App Auto Update (GitHub Releases)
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
                        text = s.updateSectionTitle,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = "${s.updateCurrentVersionLabel}: v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.secondary
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(s.updateAutoCheckTitle, style = MaterialTheme.typography.bodyMedium)
                    Switch(
                        checked = settings.autoCheckUpdates,
                        onCheckedChange = { checked ->
                            onUpdateSettings { it.copy(autoCheckUpdates = checked) }
                        }
                    )
                }

                OutlinedTextField(
                    value = settings.updateRepo,
                    onValueChange = { v -> onUpdateSettings { it.copy(updateRepo = v) } },
                    label = { Text(s.updateRepoLabel) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = settings.githubMirrorPrefix,
                    onValueChange = { v -> onUpdateSettings { it.copy(githubMirrorPrefix = v) } },
                    label = { Text(s.updateMirrorLabel) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                AssistChip(
                    onClick = {
                        onUpdateSettings { it.copy(githubMirrorPrefix = "https://ghfast.top/") }
                    },
                    label = { Text(s.updateMirrorPresetBtn) }
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onCheckUpdates,
                        enabled = updateState.phase != UpdatePhase.CHECKING &&
                            updateState.phase != UpdatePhase.DOWNLOADING,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(s.updateCheckNowBtn)
                    }
                    if (updateState.phase == UpdatePhase.AVAILABLE ||
                        updateState.phase == UpdatePhase.READY_TO_INSTALL
                    ) {
                        Button(
                            onClick = onDownloadUpdate,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text(s.updateDownloadNowBtn)
                        }
                    }
                }

                if (updateState.phase == UpdatePhase.DOWNLOADING) {
                    LinearProgressIndicator(
                        progress = { updateState.progressPercent / 100f },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                    )
                }

                if (!updateState.statusMessage.isNullOrBlank()) {
                    Text(
                        text = updateState.statusMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (updateState.phase == UpdatePhase.ERROR) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.secondary
                        }
                    )
                }
            }
        }

        Spacer(Modifier.height(12.dp))
    }
}
