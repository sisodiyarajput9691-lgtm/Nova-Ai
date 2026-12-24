package com.example

import com.example.ai.DetectedLanguage
import com.example.ai.GeminiErrorKind
import com.example.ai.GeminiRestClient
import com.example.ai.NovaActionType
import com.example.ai.TaskPlanner
import com.example.data.local.SecureKeyStore
import com.example.device.VolumeControlManager
import com.example.neha.GeminiProtocol
import com.example.neha.KwsCrashCircuitBreaker
import com.example.neha.LiveServerEvent
import com.example.neha.NehaConfirmOutcome
import com.example.neha.NehaSafetyGate
import com.example.neha.NehaSafetyRules
import com.example.neha.SpeechConfirmDecision
import com.example.neha.WakeWordEngine
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NehaCoreUnitTest {

    @Test
    fun `dual wake phrase template applies independent thresholds to Hey Neha and Neha`() {
        val template = """
            ▁HE Y ▁NE HA|@HEY_NEHA
            ▁HE ▁K NE E HA|@HEY_NEHA
            ▁NE HA|@NEHA
            ▁N I HA|@NEHA
        """.trimIndent()
        val formatted = WakeWordEngine.formatKeywordsTemplate(
            templateText = template,
            heyNehaThreshold = 0.15f,
            nehaThreshold = 0.22f,
            boostScore = 2.50f,
        )
        assertTrue(formatted.contains("▁HE Y ▁NE HA :2.50 #0.15 @HEY_NEHA"))
        assertTrue(formatted.contains("▁HE ▁K NE E HA :2.50 #0.15 @HEY_NEHA"))
        assertTrue(formatted.contains("▁NE HA :2.25 #0.22 @NEHA"))
        assertTrue(formatted.contains("▁N I HA :2.25 #0.22 @NEHA"))
        assertTrue(formatted.contains("/"))
    }

    @Test
    fun `offline planner strips both Hey Neha and Neha wake prefixes`() {
        assertEquals("Instagram kholo", TaskPlanner.stripWakePrefix("Neha, Instagram kholo"))
        assertEquals("volume kam karo", TaskPlanner.stripWakePrefix("Hey Neha, volume kam karo"))

        val ig = TaskPlanner.planOffline("Neha, Instagram kholo", DetectedLanguage.HINGLISH, null)
        assertEquals(NovaActionType.OPEN_APP, ig.actions.first().type)
        assertEquals("Instagram", ig.actions.first().target)
    }

    @Test
    fun `offline planner parses Telecom call commands in Hindi English Hinglish`() {
        val answer = TaskPlanner.planOffline("Neha, meri call uthao", DetectedLanguage.HINGLISH, null)
        assertEquals(NovaActionType.ANSWER_CALL, answer.actions.first().type)

        val reject = TaskPlanner.planOffline("Neha, call reject karo", DetectedLanguage.HINGLISH, null)
        assertEquals(NovaActionType.REJECT_CALL, reject.actions.first().type)

        val end = TaskPlanner.planOffline("Neha, call kaat do", DetectedLanguage.HINGLISH, null)
        assertEquals(NovaActionType.END_CALL, end.actions.first().type)

        val speaker = TaskPlanner.planOffline("Neha, speaker on karo", DetectedLanguage.HINGLISH, null)
        assertEquals(NovaActionType.CALL_SPEAKER, speaker.actions.first().type)
        assertEquals("on", speaker.actions.first().query)

        val mute = TaskPlanner.planOffline("Neha, mute kar do", DetectedLanguage.HINGLISH, null)
        assertEquals(NovaActionType.CALL_MUTE, mute.actions.first().type)
        assertEquals("on", mute.actions.first().query)

        val callMom = TaskPlanner.planOffline("Neha, mummy ko call lagao", DetectedLanguage.HINGLISH, null)
        assertEquals(NovaActionType.CALL_CONTACT, callMom.actions.first().type)
        assertEquals("mummy", callMom.actions.first().target)
        assertTrue(callMom.actions.first().isSensitive)
    }

    @Test
    fun `offline planner parses volume, ringer, flashlight, notifications, and accessibility commands`() {
        val vUp = TaskPlanner.planOffline("Neha, volume badhao", DetectedLanguage.HINGLISH, null)
        assertEquals(NovaActionType.VOLUME_UP, vUp.actions.first().type)

        val vPct = TaskPlanner.planOffline("Alarm volume 30 percent kar do", DetectedLanguage.HINGLISH, null)
        assertEquals(NovaActionType.SET_VOLUME, vPct.actions.first().type)
        assertEquals("alarm", vPct.actions.first().target)
        assertEquals(30, vPct.actions.first().hour)

        val silent = TaskPlanner.planOffline("Phone silent kar do", DetectedLanguage.HINGLISH, null)
        assertEquals(NovaActionType.SET_RINGER_MODE, silent.actions.first().type)

        val torch = TaskPlanner.planOffline("Neha, flashlight on karo", DetectedLanguage.HINGLISH, null)
        assertEquals(NovaActionType.TOGGLE_FLASHLIGHT, torch.actions.first().type)

        val notifs = TaskPlanner.planOffline("Neha, aaj ke notifications padho", DetectedLanguage.HINGLISH, null)
        assertEquals(NovaActionType.READ_NOTIFICATIONS, notifs.actions.first().type)

        val scroll = TaskPlanner.planOffline("Neha, neeche scroll karo", DetectedLanguage.HINGLISH, null)
        assertEquals(NovaActionType.SCROLL_SCREEN, scroll.actions.first().type)
        assertEquals("down", scroll.actions.first().target)

        val back = TaskPlanner.planOffline("Neha, back jao", DetectedLanguage.HINGLISH, null)
        assertEquals(NovaActionType.NAV_BACK, back.actions.first().type)
    }

    @Test
    fun `volume percentage math clamps properly`() {
        assertEquals(0, VolumeControlManager.computeTargetVolume(-10, 15))
        assertEquals(8, VolumeControlManager.computeTargetVolume(50, 15))
        assertEquals(15, VolumeControlManager.computeTargetVolume(120, 15))
    }

    @Test
    fun `safety gate blocks premature model confirm and respects speech yes and no`() = runBlocking {
        var fired = false
        val gate = NehaSafetyGate(uiListener = {})
        gate.request("Call Mummy", "Dial +91...", "call") {
            fired = true
            "Dialing"
        }

        assertTrue(gate.confirmFromModelTool() is NehaConfirmOutcome.WaitingForUser)
        assertFalse(fired)

        assertEquals(SpeechConfirmDecision.CONFIRMED, gate.onUserSpeechChunk("haan kar do"))
        assertTrue(gate.confirmFromModelTool() is NehaConfirmOutcome.Executed)
        assertTrue(fired)

        var fired2 = false
        gate.request("Send SMS", "Hello", "message") {
            fired2 = true
            "Sent"
        }
        assertEquals(SpeechConfirmDecision.CANCELLED, gate.onUserSpeechChunk("nahi mat karo"))
        assertFalse(fired2)
        assertFalse(gate.hasPending())
    }

    @Test
    fun `risky UI label detector protects send delete pay while allowing call history`() {
        assertTrue(NehaSafetyRules.isRiskyUiLabel("Send"))
        assertTrue(NehaSafetyRules.isRiskyUiLabel("Confirm payment"))
        assertTrue(NehaSafetyRules.isRiskyUiLabel("Delete"))
        assertFalse(NehaSafetyRules.isRiskyUiLabel("Call history"))
        assertFalse(NehaSafetyRules.isRiskyUiLabel("Payment methods"))
    }

    @Test
    fun `secure key mask hides secret middle while handling short or empty keys`() {
        assertEquals("", SecureKeyStore.maskKey("   "))
        assertEquals("••••••••", SecureKeyStore.maskKey("12345678"))
        assertEquals("TEST••••••9XYZ", SecureKeyStore.maskKey("TEST_KEY_ABCDEFGH_123456789XYZ"))
    }

    @Test
    fun `gemini REST client classifies API key, quota, model, and server errors accurately`() {
        val badKey = GeminiRestClient.classifyHttpError(400, """{"error":{"message":"API key not valid. Please pass a valid API key."}}""")
        assertEquals(GeminiErrorKind.INVALID_KEY, badKey.kind)

        val unauth = GeminiRestClient.classifyHttpError(401, """{"error":{"message":"Unauthenticated"}}""")
        assertEquals(GeminiErrorKind.INVALID_KEY, unauth.kind)

        val quota = GeminiRestClient.classifyHttpError(429, """{"error":{"message":"Quota exceeded"}}""")
        assertEquals(GeminiErrorKind.QUOTA_EXCEEDED, quota.kind)
        assertTrue(quota.isTransient)

        val missingModel = GeminiRestClient.classifyHttpError(404, """{"error":{"message":"models/bad-model is not found"}}""")
        assertEquals(GeminiErrorKind.MODEL_NOT_FOUND, missingModel.kind)

        val serverErr = GeminiRestClient.classifyHttpError(503, """{"error":{"message":"Service unavailable"}}""")
        assertEquals(GeminiErrorKind.SERVER_ERROR, serverErr.kind)
        assertTrue(serverErr.isTransient)

        val timeoutErr = com.example.ai.GeminiApiException(
            kind = GeminiErrorKind.NETWORK_ERROR,
            modelName = "gemini-3.8-flash",
            message = "Network error reaching Gemini API: timeout.",
            isTimeout = true,
        )
        assertTrue(timeoutErr.isTransient)
    }

    @Test
    fun `gemini REST client parses generateContent models and extracts text`() {
        val modelsJson = """
            {
              "models": [
                {"name": "models/gemini-3.5-flash-lite", "supportedGenerationMethods": ["generateContent"]},
                {"name": "models/gemini-3.8-flash", "supportedGenerationMethods": ["generateContent"]},
                {"name": "models/gemma-4-31b-it", "supportedGenerationMethods": ["generateContent"]},
                {"name": "models/gemini-3.1-flash-image", "supportedGenerationMethods": ["generateContent"]},
                {"name": "models/text-embedding-004", "supportedGenerationMethods": ["embedContent"]},
                {"name": "models/gemini-embedding-001", "supportedGenerationMethods": ["generateContent"]},
                {"name": "models/gemini-tts-preview", "supportedGenerationMethods": ["generateContent"]}
              ]
            }
        """.trimIndent()
        val parsed = GeminiRestClient.parseModelNames(modelsJson)
        assertEquals(listOf("gemini-3.8-flash", "gemini-3.5-flash-lite", "gemma-4-31b-it"), parsed)

        val candidates = GeminiRestClient.buildCandidateOrder("gemini-3.8-flash", parsed)
        assertEquals(listOf("gemini-3.8-flash", "gemini-3.5-flash-lite", "gemma-4-31b-it"), candidates)

        val replyJson = """
            {
              "candidates": [
                {"content": {"parts": [{"text": "Namaste "}, {"text": "ji!"}]}}
              ]
            }
        """.trimIndent()
        assertEquals("Namaste ji!", GeminiRestClient.extractGeneratedText(replyJson))
    }

    @Test
    fun `gemini Live protocol omits thinkingConfig on base model and enables it on extended thinking`() {
        val baseSetup = JSONObject(
            GeminiProtocol.buildSetupMessage(
                modelName = "gemini-3.8-live",
                voiceName = "Aoede",
                systemPrompt = "You are Neha."
            )
        ).getJSONObject("setup")
        assertEquals("models/gemini-3.8-live", baseSetup.getString("model"))
        assertFalse(baseSetup.getJSONObject("generationConfig").has("thinkingConfig"))

        val fnDecls = baseSetup.getJSONArray("tools").getJSONObject(0).getJSONArray("functionDeclarations")
        assertTrue(fnDecls.length() >= 25)
        for (i in 0 until fnDecls.length()) {
            assertEquals("NON_BLOCKING", fnDecls.getJSONObject(i).getString("behavior"))
        }

        val extSetup = JSONObject(
            GeminiProtocol.buildSetupMessage(
                modelName = "gemini-3.8-live-extended-thinking",
                voiceName = "Kore",
                systemPrompt = "You are Neha."
            )
        ).getJSONObject("setup")
        assertEquals(
            "low",
            extSetup.getJSONObject("generationConfig").getJSONObject("thinkingConfig").getString("thinkingLevel")
        )

        val events = GeminiProtocol.parseServerMessage(
            """{"setupComplete":{},"serverContent":{"inputTranscription":{"text":"Hey Neha"},"turnComplete":true}}"""
        )
        assertTrue(events.any { it is LiveServerEvent.SetupComplete })
        assertTrue(events.any { it is LiveServerEvent.InputTranscript && it.text == "Hey Neha" })
        assertTrue(events.any { it is LiveServerEvent.TurnComplete })
    }

    @Test
    fun `kws crash circuit breaker trips after repeated disconnects and resets after window`() {
        var nowMs = 1_000L
        val breaker = KwsCrashCircuitBreaker(maxDisconnects = 2, windowMs = 10_000L, clockMs = { nowMs })

        assertFalse(breaker.recordUnexpectedDisconnect())
        assertEquals(1, breaker.recentCount())

        nowMs = 15_000L // past window
        assertFalse(breaker.recordUnexpectedDisconnect())
        assertEquals(1, breaker.recentCount())

        nowMs = 20_000L // within window
        assertTrue(breaker.recordUnexpectedDisconnect())
        assertEquals(2, breaker.recentCount())

        breaker.reset()
        assertEquals(0, breaker.recentCount())
        assertFalse(breaker.recordUnexpectedDisconnect())
    }
}
