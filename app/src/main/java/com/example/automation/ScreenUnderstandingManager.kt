package com.example.automation

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.example.ai.AIEngine
import com.example.data.local.AiModelTier
import com.example.data.local.LanguageMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext

class ScreenUnderstandingManager(
    private val context: Context,
    private val aiEngine: AIEngine
) {
    val latestAccessibilitySnapshot: StateFlow<ScreenSnapshot?> = NovaAccessibilityService.latestSnapshot
    val isAccessibilityConnected: StateFlow<Boolean> = NovaAccessibilityService.isServiceConnected

    suspend fun analyzeScreenshotUri(
        uri: Uri,
        userQuestion: String,
        languageMode: LanguageMode,
        modelTier: AiModelTier
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val bitmap = decodeScaledBitmap(uri, maxDimension = 1280)
                ?: throw IllegalArgumentException("Could not decode the selected image.")
            try {
                aiEngine.analyzeImage(
                    bitmap = bitmap,
                    userPrompt = userQuestion.ifBlank { "Extract text and summarize what is shown on this screen." },
                    preferredLanguage = languageMode,
                    modelTier = modelTier
                )
            } finally {
                bitmap.recycle()
            }
        }
    }

    suspend fun summarizeCurrentAuthorizedScreen(
        userQuestion: String,
        languageMode: LanguageMode,
        modelTier: AiModelTier,
        isOnline: Boolean
    ): Result<String> = withContext(Dispatchers.IO) {
        val snapshot = latestAccessibilitySnapshot.value
            ?: return@withContext Result.failure(
                IllegalStateException("No authorized screen snapshot captured yet. Enable Alexa Phone Control Accessibility Service in Settings, open another app, or pick a screenshot to analyze.")
            )

        if (!isOnline) {
            return@withContext Result.success(
                "Offline Screen Capture (${snapshot.packageName}, ${snapshot.elementCount} elements):\n\n${snapshot.extractedText.take(800)}"
            )
        }

        runCatching {
            aiEngine.summarizeScreenText(
                screenText = snapshot.extractedText,
                userQuestion = userQuestion.ifBlank { "Summarize what is written on this screen." },
                preferredLanguage = languageMode,
                modelTier = modelTier
            )
        }
    }

    fun clearCapturedScreen() {
        NovaAccessibilityService.clearSnapshot()
    }

    private fun decodeScaledBitmap(uri: Uri, maxDimension: Int): Bitmap? {
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, boundsOpts)
        }
        val origW = boundsOpts.outWidth
        val origH = boundsOpts.outHeight
        if (origW <= 0 || origH <= 0) return null

        var sampleSize = 1
        while (origW / sampleSize > maxDimension || origH / sampleSize > maxDimension) {
            sampleSize *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        return context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, decodeOpts)
        }
    }
}
