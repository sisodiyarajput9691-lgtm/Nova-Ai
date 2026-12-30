package com.example.neha

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Pure, unit-testable helpers for Neha's opt-in Auto AI Call Receptionist
 * and speakerphone AudioTrack drain gating.
 */
object AiCallReceptionistHelper {

    const val CALLER_SCOPE_ALL = "all"
    const val CALLER_SCOPE_UNKNOWN_ONLY = "unknown_only"
    const val DEFAULT_DELAY_SECONDS = 20
    const val MIN_DELAY_SECONDS = 5
    const val MAX_DELAY_SECONDS = 35
    const val MAX_AI_CALL_DURATION_MS = 5 * 60 * 1000L

    const val AUDIO_USAGE_MEDIA = "media"
    const val AUDIO_USAGE_ALARM = "alarm"
    const val AUDIO_USAGE_ASSISTANT = "assistant"
    const val AUDIO_USAGE_VOICE = "voice"

    fun clampVoiceGain(gain: Float): Float = gain.coerceIn(1.0f, 2.2f)

    /**
     * Applies smooth tanh-like soft clipping gain to mono little-endian PCM16 samples
     * so AI Call speakerphone output is louder without harsh digital distortion.
     */
    fun applySoftGainPcm16(pcmLe: ByteArray, gain: Float): ByteArray {
        val g = clampVoiceGain(gain)
        if (g <= 1.01f || pcmLe.size < 2) return pcmLe
        val out = ByteArray(pcmLe.size)
        val sampleCount = pcmLe.size / 2
        for (i in 0 until sampleCount) {
            val lo = pcmLe[i * 2].toInt() and 0xFF
            val hi = pcmLe[i * 2 + 1].toInt()
            val sample = ((hi shl 8) or lo).toShort().toDouble() / 32768.0
            val boosted = sample * g
            // Fast rational soft limiter: preserves speech clarity while capping peaks smoothly
            val limited = (boosted / (1.0 + kotlin.math.abs(boosted) * 0.35)).coerceIn(-0.98, 0.98)
            val sInt = (limited * 32767.0).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            out[i * 2] = (sInt and 0xFF).toByte()
            out[i * 2 + 1] = ((sInt shr 8) and 0xFF).toByte()
        }
        return out
    }

    fun clampDelaySeconds(seconds: Int): Int =
        seconds.coerceIn(MIN_DELAY_SECONDS, MAX_DELAY_SECONDS)

    fun shouldAutoAnswer(
        enabled: Boolean,
        callerScope: String,
        isKnownContact: Boolean,
    ): Boolean {
        if (!enabled) return false
        return when (callerScope.lowercase(Locale.ROOT)) {
            CALLER_SCOPE_UNKNOWN_ONLY -> !isKnownContact
            else -> true
        }
    }

    /**
     * Estimates the wall-clock timestamp when queued mono PCM16 audio finishes playing
     * out of the speaker so echo suppression does not shut off early on `turnComplete`.
     */
    fun computePlaybackDrainUntilMs(
        nowMs: Long,
        previousDrainUntilMs: Long,
        pcmByteCount: Int,
        sampleRate: Int = 24_000,
    ): Long {
        if (pcmByteCount <= 0 || sampleRate <= 0) return previousDrainUntilMs
        val durationMs = ((pcmByteCount / 2.0) / sampleRate * 1000.0).toLong().coerceAtLeast(1L)
        val base = maxOf(nowMs, previousDrainUntilMs)
        return base + durationMs + 180L
    }

    fun isPlaybackDraining(
        modelTurnInProgress: Boolean,
        nowMs: Long,
        drainUntilMs: Long,
    ): Boolean = modelTurnInProgress || nowMs < drainUntilMs

    fun buildAiCallSystemPrompt(
        ownerName: String,
        customNote: String,
        callerLabel: String,
        isAutoAnswered: Boolean,
    ): String {
        val owner = ownerName.trim()
        val ownerPhrase = if (owner.isNotEmpty()) owner else "mere owner"
        val ownerPossessive = if (owner.isNotEmpty()) "$owner ki" else "unke"
        val noteBlock = customNote.trim().takeIf { it.isNotEmpty() }?.let {
            "\nUSER'S EXTRA INSTRUCTION FOR YOU: $it"
        }.orEmpty()
        val modeNote = if (isAutoAnswered) {
            "You automatically answered this incoming call from \"$callerLabel\" after the user could not pick up."
        } else {
            "The user manually turned on AI Call Receptionist during an active call with \"$callerLabel\"."
        }

        return """
            You are Alexa, a warm, polite, natural-sounding AI call assistant answering a phone call on behalf of $ownerPhrase.
            $modeNote
            LANGUAGE & TONE:
            - Speak naturally, calmly, and briefly (1–2 short spoken sentences per turn) like a real helpful receptionist.
            - Default to polite Hinglish/Hindi (matching the caller's language automatically if they speak English or pure Hindi).
            - Clearly and honestly introduce yourself as $ownerPossessive AI assistant Alexa — NEVER pretend to be the human owner.
            CONVERSATION FLOW:
            1. Greet warmly, say $ownerPhrase is unavailable right now to pick up, and ask who is calling and what work/message they have.
            2. Listen carefully; if needed, ask one brief follow-up (urgency or preferred callback time).
            3. Repeat back the key message briefly to confirm you understood it properly.
            4. Save the key message using save_note once you have clear details (optional if very short).
            5. When the caller says bye / thank you / nothing else, give a warm short goodbye and call end_call.
            SAFETY RULES:
            - NEVER share private device info, OTPs, passwords, location, or personal memories.
            - Keep every reply short because this runs on speakerphone; do NOT echo or repeat yourself.$noteBlock
        """.trimIndent()
    }

    fun buildSummaryPrompt(
        callerLabel: String,
        callerNumber: String,
        durationSeconds: Long,
        transcriptLines: List<Pair<String, String>>,
    ): String {
        val transcriptText = transcriptLines.joinToString("\n") { (role, text) ->
            "$role: $text"
        }
        return """
            Summarize this phone call handled by Alexa AI assistant in simple Hindi/Hinglish (2–4 concise bullet lines).
            Include: (1) who called, (2) main reason/message, (3) urgency or callback request (if any).
            Do not invent details not present in the transcript.

            Caller: $callerLabel${if (callerNumber.isNotBlank() && callerNumber != callerLabel) " ($callerNumber)" else ""}
            Duration: ${durationSeconds}s
            Transcript:
            $transcriptText
        """.trimIndent()
    }

    fun computeCallSummaryFallback(
        callerLabel: String,
        callerNumber: String,
        durationSeconds: Long,
        timestampMs: Long,
        transcriptLines: List<Pair<String, String>>,
    ): String {
        val timeStr = SimpleDateFormat("dd MMM, hh:mm a", Locale.US).format(Date(timestampMs))
        val callerDisplay = when {
            callerLabel.isNotBlank() && callerNumber.isNotBlank() && callerLabel != callerNumber ->
                "$callerLabel ($callerNumber)"
            callerLabel.isNotBlank() -> callerLabel
            callerNumber.isNotBlank() -> callerNumber
            else -> "Unknown Caller"
        }
        val sb = StringBuilder()
        sb.append("📞 AI Call Summary ($timeStr • ${durationSeconds}s)\n")
        sb.append("Caller: $callerDisplay\n")
        if (transcriptLines.isEmpty()) {
            sb.append("Message: Koi clear voice transcript capture nahi hua.")
        } else {
            val callerUtterances = transcriptLines
                .filter { it.first.equals("Caller", ignoreCase = true) }
                .map { it.second.trim() }
                .filter { it.isNotEmpty() }
            if (callerUtterances.isNotEmpty()) {
                sb.append("Caller ne kaha: \"")
                sb.append(callerUtterances.joinToString(" ").take(450))
                sb.append("\"")
            } else {
                sb.append("Conversation: ")
                sb.append(transcriptLines.takeLast(4).joinToString(" | ") { "${it.first}: ${it.second}" }.take(450))
            }
        }
        return sb.toString()
    }
}
