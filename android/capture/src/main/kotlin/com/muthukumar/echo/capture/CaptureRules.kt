package com.muthukumar.echo.capture

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** `shared/capture-rules.json`: the filters and default denylists the phone and the Mac share. */
@Serializable
data class CaptureRules(
    val version: Int,
    val minWords: Int,
    val englishRatio: Double,
    val dedupeMinutes: Int,
    val maxChars: Int,
    val wordPattern: String,
    val skipPatterns: Map<String, String>,
    val codeSymbolRatio: Double,
    val codeSymbols: String,
    val android: AndroidRules,
) {
    @Serializable
    data class AndroidRules(val denyPackages: List<String>, val denyKeywords: List<String>)

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        fun parse(text: String): CaptureRules = json.decodeFromString(serializer(), text)

        /** The bundled copy of `shared/capture-rules.json`. */
        val bundled: CaptureRules by lazy {
            val text = CaptureRules::class.java.getResourceAsStream("/capture-rules.json")
                ?.use { it.readBytes().decodeToString() }
                ?: error("capture-rules.json is missing from the build")
            parse(text)
        }
    }
}
