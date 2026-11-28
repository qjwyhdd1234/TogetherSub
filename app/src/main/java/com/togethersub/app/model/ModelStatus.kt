package com.togethersub.app.model

enum class ModelKind {
    TESSERACT_OCR,
    MLKIT_TRANSLATION
}

data class OfflineModelItem(
    val id: String,
    val language: AppLanguage,
    val kind: ModelKind,
    val title: String,
    val description: String,
    val approxSizeLabel: String,
    val isDownloaded: Boolean = false,
    val isDownloading: Boolean = false,
    val progressPercent: Int? = null,
    val error: String? = null
)
