package com.example.neha

import java.util.Locale
import java.util.UUID

object NehaSafetyRules {

    private val riskyStandaloneWords = setOf(
        "send", "reply", "delete", "remove", "erase", "uninstall",
        "pay", "buy", "purchase", "checkout", "transfer", "upi", "order",
        "format", "wipe", "bhejo", "bhej", "mitao", "hatao",
    )

    private val riskyPhrases = listOf(
        "place order", "confirm order", "confirm payment", "pay now",
        "send now", "send message", "send money", "delete all",
        "clear all", "clear data", "factory reset", "remove account",
        "delete account", "proceed to pay", "complete purchase",
        "transfer now", "confirm transfer", "uninstall app",
        "bhej do", "pay karo", "delete karo",
    )

    private val safeContextPhrases = listOf(
        "call history", "call log", "call logs", "recent calls",
        "missed calls", "order history", "my orders",
        "payment methods", "payment history", "send feedback",
        "deleted items", "recently deleted",
    )

    private val affirmativePhrases = listOf(
        "yes", "yeah", "yep", "yup", "sure", "confirm", "confirmed",
        "go ahead", "do it", "proceed", "send it", "call them",
        "make the call", "delete it", "pay it", "ok", "okay", "alright",
        "haan", "han", "ha", "ji haan", "kar do", "kardo", "bhej do",
        "thik hai", "theek hai", "bilkul", "yes please",
        "हाँ", "हां", "हा", "जी हाँ", "जी हां", "कर दो", "करदो", "भेज दो",
        "ठीक है", "बिल्कुल", "जी",
    )

    private val negativePhrases = listOf(
        "no", "nope", "nah", "cancel", "stop", "abort", "wait", "hold on",
        "don't", "do not", "never mind", "skip",
        "nahi", "nahin", "mat", "mat karo", "ruko", "rehne do", "band karo",
        "नहीं", "नही", "मत", "मत करो", "रुको", "रहने दो", "बंद करो", "कैंसिल",
    )

    fun isRiskyUiLabel(label: String?, contentDesc: String? = null, viewId: String? = null): Boolean {
        val combined = listOfNotNull(label, contentDesc)
            .joinToString(" ")
            .lowercase(Locale.US)
            .trim()

        val idTail = viewId?.substringAfterLast('/')?.lowercase(Locale.US)?.replace('_', ' ') ?: ""

        if (combined.isNotEmpty() && safeContextPhrases.any { combined.contains(it) }) {
            return false
        }

        for (text in listOf(combined, idTail).filter { it.isNotBlank() }) {
            if (riskyPhrases.any { text.contains(it) }) return true
            val words = text.split(Regex("[^a-z0-9]+")).filter { it.isNotBlank() }
            if (words.size <= 4 && words.any { it in riskyStandaloneWords }) return true
        }
        return false
    }

    fun isAffirmative(utterance: String): Boolean {
        val norm = normalize(utterance)
        if (norm.isEmpty() || isNegative(utterance)) return false
        return affirmativePhrases.any { phrase ->
            norm == phrase || norm.startsWith("$phrase ") || norm.endsWith(" $phrase") || norm.contains(" $phrase ")
        }
    }

    fun isNegative(utterance: String): Boolean {
        val norm = normalize(utterance)
        if (norm.isEmpty()) return false
        return negativePhrases.any { phrase ->
            norm == phrase || norm.startsWith("$phrase ") || norm.endsWith(" $phrase") || norm.contains(" $phrase ")
        }
    }

    private fun normalize(text: String): String = text
        .lowercase(Locale.US)
        .replace(Regex("[^a-z0-9'\\u0900-\\u097F\\s]"), " ")
        .replace(Regex("\\s+"), " ")
        .trim()
}

data class PendingNehaAction(
    val id: String,
    val title: String,
    val description: String,
    val riskType: String,
    val createdAtMs: Long,
    var confirmedBySpeech: Boolean = false,
    val execute: suspend () -> String,
)

enum class SpeechConfirmDecision { NO_PENDING, STILL_WAITING, CONFIRMED, CANCELLED, EXPIRED }

sealed interface NehaConfirmOutcome {
    data object NoPending : NehaConfirmOutcome
    data object Expired : NehaConfirmOutcome
    data class WaitingForUser(val title: String, val description: String) : NehaConfirmOutcome
    data class Executed(val title: String, val result: String) : NehaConfirmOutcome
    data class Failed(val title: String, val error: String) : NehaConfirmOutcome
}

class NehaSafetyGate(
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val uiListener: (PendingConfirmationBanner?) -> Unit = { NehaAssistantState.setPendingConfirmation(it) },
    private val expiryMs: Long = 60_000L,
) {
    private val lock = Any()
    private var pending: PendingNehaAction? = null
    private val speechBuffer = StringBuilder()

    fun request(
        title: String,
        description: String,
        riskType: String,
        execute: suspend () -> String,
    ): PendingConfirmationBanner {
        val banner = synchronized(lock) {
            val id = UUID.randomUUID().toString()
            pending = PendingNehaAction(
                id = id,
                title = title,
                description = description,
                riskType = riskType,
                createdAtMs = clockMs(),
                execute = execute,
            )
            speechBuffer.clear()
            PendingConfirmationBanner(id, title, description, riskType)
        }
        uiListener(banner)
        return banner
    }

    fun onUserSpeechChunk(chunk: String): SpeechConfirmDecision {
        synchronized(lock) {
            val p = pending ?: return SpeechConfirmDecision.NO_PENDING
            if (isExpired(p)) {
                clearLocked()
                uiListener(null)
                return SpeechConfirmDecision.EXPIRED
            }
            speechBuffer.append(chunk)
            val text = speechBuffer.toString()
            return when {
                NehaSafetyRules.isNegative(text) -> {
                    clearLocked()
                    uiListener(null)
                    SpeechConfirmDecision.CANCELLED
                }
                NehaSafetyRules.isAffirmative(text) -> {
                    p.confirmedBySpeech = true
                    SpeechConfirmDecision.CONFIRMED
                }
                else -> SpeechConfirmDecision.STILL_WAITING
            }
        }
    }

    fun hasPending(): Boolean = synchronized(lock) {
        val p = pending ?: return false
        if (isExpired(p)) {
            clearLocked()
            uiListener(null)
            return false
        }
        true
    }

    suspend fun confirmFromModelTool(): NehaConfirmOutcome {
        val record = synchronized(lock) {
            val p = pending ?: return NehaConfirmOutcome.NoPending
            if (isExpired(p)) {
                clearLocked()
                uiListener(null)
                return NehaConfirmOutcome.Expired
            }
            if (!p.confirmedBySpeech) {
                return NehaConfirmOutcome.WaitingForUser(p.title, p.description)
            }
            clearLocked()
            p
        }
        uiListener(null)
        return runCatching { NehaConfirmOutcome.Executed(record.title, record.execute()) }
            .getOrElse { NehaConfirmOutcome.Failed(record.title, it.message ?: "Execution failed") }
    }

    suspend fun confirmFromUserTap(): NehaConfirmOutcome {
        val record = synchronized(lock) {
            val p = pending ?: return NehaConfirmOutcome.NoPending
            if (isExpired(p)) {
                clearLocked()
                uiListener(null)
                return NehaConfirmOutcome.Expired
            }
            clearLocked()
            p
        }
        uiListener(null)
        return runCatching { NehaConfirmOutcome.Executed(record.title, record.execute()) }
            .getOrElse { NehaConfirmOutcome.Failed(record.title, it.message ?: "Execution failed") }
    }

    fun cancel(): String? {
        val title = synchronized(lock) {
            val t = pending?.title
            clearLocked()
            t
        }
        uiListener(null)
        return title
    }

    private fun isExpired(p: PendingNehaAction): Boolean = clockMs() - p.createdAtMs > expiryMs

    private fun clearLocked() {
        pending = null
        speechBuffer.clear()
    }
}
