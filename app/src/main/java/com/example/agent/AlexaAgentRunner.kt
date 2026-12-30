package com.example.agent

import com.example.ai.GeminiApiException
import com.example.ai.GeminiErrorKind
import com.example.ai.GeminiRestClient
import com.example.neha.GeminiProtocol
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject

data class AgentRunResult(
    val finalReply: String,
    val stepsExecuted: List<String>,
    val modelUsed: String,
)

/**
 * Multi-step autonomous Observe → Plan → Act → Verify loop for Chat commands.
 * Uses Gemini REST function calling with ALL Alexa tools (In-App Browser, Chrome+Vision,
 * Supabase, OpenAI, Claude, GitHub, Webhooks, Phone/Volume/Accessibility) up to maxSteps turns.
 */
object AlexaAgentRunner {

    private const val MAX_STEPS = 12

    suspend fun run(
        apiKey: String,
        preferredModel: String,
        availableModels: List<String>,
        systemInstruction: String,
        userPrompt: String,
        executor: AlexaToolExecutor,
        onProgress: (String) -> Unit = {},
    ): AgentRunResult {
        val contents = JSONArray().put(
            JSONObject()
                .put("role", "user")
                .put("parts", JSONArray().put(JSONObject().put("text", userPrompt)))
        )

        val toolsArray = JSONArray().put(
            JSONObject().put("functionDeclarations", GeminiProtocol.buildToolDeclarations(includeLiveOnly = false))
        )

        val steps = mutableListOf<String>()
        var usedModel = preferredModel

        for (step in 1..MAX_STEPS) {
            onProgress(if (step == 1) "Alexa soch rahi hai…" else "Step $step/$MAX_STEPS chal raha hai…")

            val (responseJson, model) = GeminiRestClient.generateRawWithFallback(
                apiKey = apiKey,
                preferredModel = preferredModel,
                availableModels = availableModels,
                contents = contents,
                systemInstruction = systemInstruction,
                tools = toolsArray,
                maxOutputTokens = 2048,
            )
            usedModel = model

            val candidateContent = responseJson
                .optJSONArray("candidates")
                ?.optJSONObject(0)
                ?.optJSONObject("content")
                ?: throw GeminiApiException(GeminiErrorKind.UNKNOWN, message = "Gemini returned an empty agent turn.")

            // Append model turn verbatim (preserves thought signatures if present).
            contents.put(candidateContent)

            val parts = candidateContent.optJSONArray("parts") ?: JSONArray()
            val functionCalls = mutableListOf<Pair<String, JSONObject>>()
            val textSb = StringBuilder()

            for (i in 0 until parts.length()) {
                val p = parts.optJSONObject(i) ?: continue
                p.optJSONObject("functionCall")?.let { fc ->
                    functionCalls.add(fc.optString("name") to (fc.optJSONObject("args") ?: JSONObject()))
                }
                val t = p.optString("text")
                if (t.isNotEmpty() && !p.optBoolean("thought", false)) {
                    textSb.append(t)
                }
            }

            if (functionCalls.isEmpty()) {
                return AgentRunResult(
                    finalReply = textSb.toString().trim().ifBlank { "Kaam poora ho gaya." },
                    stepsExecuted = steps,
                    modelUsed = usedModel,
                )
            }

            val responseParts = JSONArray()
            for ((fnName, argsObj) in functionCalls) {
                if (fnName.isBlank()) continue
                steps.add(fnName)
                onProgress("Running: $fnName…")
                val argsMap = mutableMapOf<String, Any?>()
                argsObj.keys().forEach { k -> argsMap[k] = argsObj.opt(k) }

                val resultObj = try {
                    executor.execute(fnName, argsMap)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    JSONObject().put("status", "error").put("result", e.message ?: "Tool failed")
                }

                responseParts.put(
                    JSONObject().put(
                        "functionResponse",
                        JSONObject()
                            .put("name", fnName)
                            .put("response", resultObj)
                    )
                )
            }

            contents.put(
                JSONObject()
                    .put("role", "user")
                    .put("parts", responseParts)
            )
        }

        return AgentRunResult(
            finalReply = "Maine $MAX_STEPS steps complete kiye (${steps.joinToString(" → ")}). Agar aur aage karna hai to bolo.",
            stepsExecuted = steps,
            modelUsed = usedModel,
        )
    }

    /** Detects commands that benefit from multi-step tool-calling instead of one-shot JSON planning. */
    fun shouldUseAutonomousLoop(text: String): Boolean {
        val low = text.lowercase()
        val keywords = listOf(
            "chrome", "browser", "website", "supabase", "table", "row", "sql", "database",
            "chatgpt", "openai", "claude", "anthropic", "github", "repo", "commit", "issue",
            "prompt", "project", "webhook", "n8n", "screen", "screenshot", "tap ", "click ",
            "paste", "clipboard", "form", "login", "dashboard", "edit ", "insert ", "update ",
            "jaakar", "jake", "jaake", "likh", "bhar", "dikhao", "padho", "karo aur",
            "banao", "bana do", "type", "submit", "search karke", "open karke",
        )
        return keywords.any { low.contains(it) }
    }
}
