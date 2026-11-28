package com.togethersub.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.togethersub.app.model.ModelKind
import com.togethersub.app.model.OfflineModelItem
import com.togethersub.app.ui.i18n.LocalUiStrings

@Composable
fun ModelsScreen(
    models: List<OfflineModelItem>,
    tessMirrorUrl: String,
    onUpdateTessMirrorUrl: (String) -> Unit,
    onRefresh: () -> Unit,
    onDownload: (OfflineModelItem) -> Unit,
    onDelete: (OfflineModelItem) -> Unit
) {
    val s = LocalUiStrings.current
    val ocrModels = models.filter { it.kind == ModelKind.TESSERACT_OCR }
    val transModels = models.filter { it.kind == ModelKind.MLKIT_TRANSLATION }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = s.modelsTitle,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = s.modelsSubtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(onClick = onRefresh) {
                Icon(Icons.Rounded.Refresh, contentDescription = s.refreshModelsDesc)
            }
        }

        val missingEssentials = models.filter {
            it.id in setOf("ocr_ru", "trans_zh", "trans_en", "trans_ru") && !it.isDownloaded && !it.isDownloading
        }
        if (missingEssentials.isNotEmpty()) {
            Button(
                onClick = { missingEssentials.forEach(onDownload) },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp)
            ) {
                Icon(Icons.Rounded.Download, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("${s.downloadBundlePrefix}${missingEssentials.size}${s.downloadBundleSuffix}")
            }
        }

        Text(
            text = s.ocrModelsSection,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold
        )
        ocrModels.forEach { item ->
            ModelItemCard(item = item, onDownload = { onDownload(item) }, onDelete = { onDelete(item) })
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(16.dp)
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = s.mirrorLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = tessMirrorUrl,
                    onValueChange = onUpdateTessMirrorUrl,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Mirror Base URL") }
                )
            }
        }

        Text(
            text = s.transModelsSection,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold
        )
        transModels.forEach { item ->
            ModelItemCard(item = item, onDownload = { onDownload(item) }, onDelete = { onDelete(item) })
        }
    }
}

@Composable
private fun ModelItemCard(
    item: OfflineModelItem,
    onDownload: () -> Unit,
    onDelete: () -> Unit
) {
    val s = LocalUiStrings.current
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = s.modelTitle(item.id, item.title),
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "${s.modelDescription(item.id, item.description)} · ${item.approxSizeLabel}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Spacer(Modifier.width(8.dp))

                when {
                    item.isDownloading -> {
                        Text(
                            text = item.progressPercent?.let { "$it%" } ?: s.downloadingText,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.secondary
                        )
                    }
                    item.isDownloaded -> {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = s.installedText,
                                style = MaterialTheme.typography.labelMedium,
                                color = Color(0xFF34D399)
                            )
                            IconButton(onClick = onDelete) {
                                Icon(
                                    Icons.Rounded.DeleteOutline,
                                    contentDescription = s.deleteModelDesc,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                    else -> {
                        FilledTonalButton(onClick = onDownload, shape = RoundedCornerShape(10.dp)) {
                            Text(s.downloadButton)
                        }
                    }
                }
            }

            if (item.isDownloading) {
                val progress = item.progressPercent
                if (progress != null) {
                    LinearProgressIndicator(
                        progress = { progress / 100f },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                    )
                } else {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                    )
                }
            }

            if (!item.error.isNullOrBlank()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = item.error,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = onDownload) {
                        Text(s.retryButton)
                    }
                }
            }
        }
    }
}
