package com.togethersub.app.model

data class SubtitleState(
    val isServiceRunning: Boolean = false,
    val isPaused: Boolean = false,
    val recognizedSourceText: String = "",
    val translatedText: String = "",
    val detectedSourceLanguage: AppLanguage? = null,
    val captureDebugInfo: String = "",
    val lastEngineLabel: String = "就绪",
    val lastLatencyMs: Long = 0L,
    val errorMessage: String? = null,
    val recentLogs: List<String> = emptyList(),
    val subtitleHistory: List<SubtitleHistoryItem> = emptyList(),
    val isIdentifyingShow: Boolean = false,
    val showIdentifyStatus: String = ""
) {
    fun appendLog(entry: String): List<String> {
        val next = recentLogs + entry
        return if (next.size > 30) next.takeLast(30) else next
    }

    fun appendHistory(source: String, translated: String, maxItems: Int = 5): List<SubtitleHistoryItem> {
        val cleanTrans = translated.trim()
        if (cleanTrans.isEmpty()) return subtitleHistory
        val last = subtitleHistory.lastOrNull()
        if (last != null && last.translatedText == cleanTrans) return subtitleHistory
        val next = subtitleHistory + SubtitleHistoryItem(
            sourceText = source.trim(),
            translatedText = cleanTrans
        )
        return if (next.size > maxItems) next.takeLast(maxItems) else next
    }
}
