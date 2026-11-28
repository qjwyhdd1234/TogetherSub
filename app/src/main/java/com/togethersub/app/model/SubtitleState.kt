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
    val recentLogs: List<String> = emptyList()
) {
    fun appendLog(entry: String): List<String> {
        val next = recentLogs + entry
        return if (next.size > 30) next.takeLast(30) else next
    }
}
