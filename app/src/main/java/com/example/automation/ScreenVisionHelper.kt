package com.example.automation

import android.content.Context
import android.graphics.Bitmap
import android.util.Base64
import com.example.ai.GeminiRestClient
import com.example.data.local.AiModelTier
import com.example.data.local.SecureKeyStore
import org.json.JSONObject
import java.io.ByteArrayOutputStream

data class VisionLocateResult(
    val ok: Boolean,
    val description: String,
    val targetXPx: Float? = null,
    val targetYPx: Float? = null,
    val blockedReason: String = "",
)

/**
 * Sends a scaled screenshot (AccessibilityService.takeScreenshot or AgentBrowser WebView)
 * to Gemini Vision with automatic 503/429 retry + fallback to visually understand screens
 * and locate unlabeled UI elements (e.g. Supabase cells, Chrome icons, Send buttons).
 */
object ScreenVisionHelper {

    suspend fun analyzeAndLocate(
        context: Context,
        bitmap: Bitmap,
        goal: String,
        screenWidthPx: Int,
        screenHeightPx: Int,
        preferredModel: String = AiModelTier.FLAGSHIP.modelId,
        availableModels: List<String> = emptyList(),
    ): VisionLocateResult {
        val keyStore = SecureKeyStore(context)
        val apiKey = keyStore.getApiKey()
        if (apiKey.isBlank()) {
            return VisionLocateResult(false, "Gemini API key not configured. Add it in Settings.")
        }

        val jpegB64 = ByteArrayOutputStream().use { out ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, 78, out)
            Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
        }

        val prompt = """
            You are Alexa's Android Vision Engine.
            Goal: "$goal"
            Analyze the screenshot carefully and return JSON with:
            - description: brief factual summary of what is visible on screen (2-4 lines max)
            - found: boolean (true only if the exact requested button/input/cell/item is clearly visible)
            - x: integer 0..1000 (normalized horizontal center of the target element, or -1 if not found)
            - y: integer 0..1000 (normalized vertical center of the target element, or -1 if not found)
            - blockedReason: empty string unless screen is blank/FLAG_SECURE/login/password/OTP/CAPTCHA
            Never invent elements that are not visible. Never guess coordinates for passwords or OTPs.
        """.trimIndent()

        val schema = JSONObject()
            .put("type", "OBJECT")
            .put(
                "properties",
                JSONObject()
                    .put("description", JSONObject().put("type", "STRING"))
                    .put("found", JSONObject().put("type", "BOOLEAN"))
                    .put("x", JSONObject().put("type", "INTEGER"))
                    .put("y", JSONObject().put("type", "INTEGER"))
                    .put("blockedReason", JSONObject().put("type", "STRING"))
            )
            .put("required", org.json.JSONArray(listOf("description", "found", "x", "y")))

        val candidates = GeminiRestClient.buildCandidateOrder(preferredModel, availableModels, maxCandidates = 4)
        var rawJson = ""
        var lastErr = ""
        for (model in candidates) {
            try {
                rawJson = GeminiRestClient.generateText(
                    apiKey = apiKey,
                    model = model,
                    userText = prompt,
                    imageBase64Jpeg = jpegB64,
                    responseSchema = schema,
                    maxOutputTokens = 512,
                )
                if (rawJson.isNotBlank()) break
            } catch (e: Exception) {
                lastErr = e.message ?: "Vision request failed"
            }
        }
        if (rawJson.isBlank()) {
            return VisionLocateResult(false, "Vision error: $lastErr")
        }

        val obj = runCatching { JSONObject(rawJson) }.getOrNull()
            ?: return VisionLocateResult(true, rawJson.take(600))
        val desc = obj.optString("description")
        val found = obj.optBoolean("found", false)
        val normX = obj.optInt("x", -1)
        val normY = obj.optInt("y", -1)
        val blocked = obj.optString("blockedReason")
        val px = if (found && normX in 0..1000) (normX / 1000f) * screenWidthPx else null
        val py = if (found && normY in 0..1000) (normY / 1000f) * screenHeightPx else null
        return VisionLocateResult(
            ok = true,
            description = desc,
            targetXPx = px,
            targetYPx = py,
            blockedReason = blocked,
        )
    }
}
