package com.example.ai

import com.example.data.local.LanguageMode
import java.util.Locale

enum class DetectedLanguage(
    val displayLabel: String,
    val speechLocaleTag: String,
    val ttsLocale: Locale
) {
    HINDI("Hindi", "hi-IN", Locale.forLanguageTag("hi-IN")),
    HINGLISH("Hinglish", "hi-IN", Locale.forLanguageTag("en-IN")),
    ENGLISH("English", "en-IN", Locale.forLanguageTag("en-IN"))
}

object LanguageDetector {

    private val hinglishKeywords = setOf(
        "kholo", "khol", "kholna", "batao", "bata", "karo", "kar", "karna",
        "mujhe", "mera", "meri", "mere", "aaj", "kal", "parso", "subah", "shaam",
        "raat", "baje", "yaad", "dilana", "dila", "laga", "lagao", "dena", "do",
        "kya", "hai", "hain", "mein", "me", "par", "pe", "ab", "abhi", "chalo",
        "band", "likha", "likho", "kaam", "jana", "jaana", "sunao", "bhejo",
        "bhej", "kaise", "kahan", "kab", "kyun", "nahi", "haan", "theek",
        "samjhao", "padho", "dekh", "dekho", "chalu", "shuru", "ruko", "roko",
        "kitna", "kitni", "bhi", "aur", "se", "ko", "ka", "ki", "ke", "ye", "yeh",
        "woh", "wo", "iska", "uska", "hamara", "tum", "aap", "namaste", "shukriya"
    )

    fun detect(text: String, preferredMode: LanguageMode = LanguageMode.AUTO): DetectedLanguage {
        if (preferredMode == LanguageMode.HINDI) return DetectedLanguage.HINDI
        if (preferredMode == LanguageMode.ENGLISH) return DetectedLanguage.ENGLISH
        if (preferredMode == LanguageMode.HINGLISH) return DetectedLanguage.HINGLISH

        val trimmed = text.trim()
        if (trimmed.isEmpty()) return DetectedLanguage.ENGLISH

        val hasDevanagari = trimmed.any { ch -> ch in '\u0900'..'\u097F' }
        val hasLatin = trimmed.any { ch -> ch in 'a'..'z' || ch in 'A'..'Z' }

        if (hasDevanagari && hasLatin) {
            return DetectedLanguage.HINGLISH
        }
        if (hasDevanagari) {
            return DetectedLanguage.HINDI
        }

        val tokens = trimmed
            .lowercase(Locale.ROOT)
            .split(Regex("[^a-z]+"))
            .filter { it.isNotBlank() }

        if (tokens.isEmpty()) return DetectedLanguage.ENGLISH

        val hinglishHits = tokens.count { it in hinglishKeywords }
        val ratio = hinglishHits.toFloat() / tokens.size.toFloat()

        return if (hinglishHits >= 2 || (hinglishHits == 1 && ratio >= 0.25f)) {
            DetectedLanguage.HINGLISH
        } else {
            DetectedLanguage.ENGLISH
        }
    }

    fun recognitionLocaleFor(mode: LanguageMode): String = when (mode) {
        LanguageMode.HINDI -> "hi-IN"
        LanguageMode.ENGLISH -> "en-IN"
        LanguageMode.HINGLISH -> "en-IN"
        LanguageMode.AUTO -> "en-IN"
    }

    fun ttsLocaleFor(text: String, detected: DetectedLanguage): Locale {
        val hasDevanagari = text.any { it in '\u0900'..'\u097F' }
        return if (hasDevanagari || detected == DetectedLanguage.HINDI) {
            Locale.forLanguageTag("hi-IN")
        } else {
            Locale.forLanguageTag("en-IN")
        }
    }
}
