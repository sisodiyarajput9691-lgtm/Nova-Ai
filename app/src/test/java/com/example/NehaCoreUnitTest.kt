package com.example

import com.example.ai.DetectedLanguage
import com.example.ai.GeminiErrorKind
import com.example.ai.GeminiRestClient
import com.example.ai.NovaActionType
import com.example.ai.TaskPlanner
import com.example.data.local.SecureKeyStore
import com.example.device.VolumeControlManager
import com.example.neha.AiCallReceptionistHelper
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
    fun `alexa v5 wake prefix, connectors, browser urls, agent router, and tools work accurately`() {
        // Dual Alexa wake phrase formatting
        val alexaTemplate = """
            ▁HE Y ▁A LEX A|@HEY_ALEXA
            ▁A LEX A|@ALEXA
        """.trimIndent()
        val formatted = WakeWordEngine.formatKeywordsTemplate(alexaTemplate, 0.18f, 0.26f, 2.30f)
        assertTrue(formatted.contains(":2.30 #0.18 @HEY_ALEXA"))
        assertTrue(formatted.contains(":2.05 #0.26 @ALEXA"))

        // Strip Alexa wake prefixes
        assertEquals("Supabase table edit karo", TaskPlanner.stripWakePrefix("Hey Alexa, Supabase table edit karo"))
        assertEquals("ChatGPT kholo", TaskPlanner.stripWakePrefix("Alexa, ChatGPT kholo"))

        // Supabase ref extraction & destructive SQL guard
        assertEquals("abcdefg123", com.example.connectors.SupabaseConnector.extractProjectRef("https://abcdefg123.supabase.co"))
        assertTrue(com.example.connectors.SupabaseConnector.isDestructiveSql("DROP TABLE users;"))
        assertTrue(com.example.connectors.SupabaseConnector.isDestructiveSql("DELETE FROM orders;"))
        assertFalse(com.example.connectors.SupabaseConnector.isDestructiveSql("DELETE FROM orders WHERE id = 5;"))
        assertFalse(com.example.connectors.SupabaseConnector.isDestructiveSql("SELECT * FROM users LIMIT 10;"))

        // Agent browser shortcut normalization
        assertEquals("https://supabase.com/dashboard/projects", com.example.browser.AgentBrowserController.normalizeUrl("supabase"))
        assertEquals("https://chatgpt.com", com.example.browser.AgentBrowserController.normalizeUrl("chatgpt"))
        assertEquals("https://claude.ai", com.example.browser.AgentBrowserController.normalizeUrl("claude"))

        // Autonomous loop detection
        assertTrue(com.example.agent.AlexaAgentRunner.shouldUseAutonomousLoop("Chrome mein jaake Supabase table edit karo"))
        assertTrue(com.example.agent.AlexaAgentRunner.shouldUseAutonomousLoop("ChatGPT se prompt puchho"))
        assertFalse(com.example.agent.AlexaAgentRunner.shouldUseAutonomousLoop("Good morning"))

        // Verify v5.0 tool catalog covers Browser, Vision, Supabase, AI connectors, GitHub, Webhooks
        val tools = GeminiProtocol.buildToolDeclarations(includeLiveOnly = false)
        val names = (0 until tools.length()).map { tools.getJSONObject(it).getString("name") }.toSet()
        listOf(
            "browser_open", "browser_read", "browser_click", "browser_type", "browser_eval_js", "browser_vision",
            "capture_screen_vision", "tap_xy", "swipe_xy", "press_enter", "copy_clipboard",
            "supabase_list_tables", "supabase_select", "supabase_insert", "supabase_update", "supabase_delete", "supabase_sql",
            "ask_chatgpt", "ask_claude",
            "github_list_repos", "github_create_repo", "github_read_file", "github_upsert_file", "github_create_issue",
            "call_webhook"
        ).forEach { expected ->
            assertTrue("Missing v5.0 tool: $expected", expected in names)
        }
        assertFalse(names.contains("end_conversation"))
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

    @Test
    fun `safety gate accepts Devanagari Hindi confirmations and cancellations`() = runBlocking {
        var fired = false
        val gate = NehaSafetyGate(uiListener = {})
        gate.request("Call Mummy", "Dial +91...", "call") {
            fired = true
            "Dialing"
        }
        assertEquals(SpeechConfirmDecision.CONFIRMED, gate.onUserSpeechChunk("हाँ कर दो"))
        assertTrue(gate.confirmFromModelTool() is NehaConfirmOutcome.Executed)
        assertTrue(fired)

        var fired2 = false
        gate.request("Clear Memory", "Delete all", "delete") {
            fired2 = true
            "Cleared"
        }
        assertEquals(SpeechConfirmDecision.CANCELLED, gate.onUserSpeechChunk("नहीं मत करो"))
        assertFalse(fired2)
        assertFalse(gate.hasPending())
    }

    @Test
    fun `gemini REST extractGeneratedText skips thought parts before JSON answer`() {
        val raw = """
            {
              "candidates": [
                {
                  "content": {
                    "parts": [
                      {"thought": true, "text": "Let me plan the JSON output carefully."},
                      {"text": "{\"reply\":\"Haan!\",\"detectedLanguage\":\"HINGLISH\",\"actions\":[]}"}
                    ]
                  }
                }
              ]
            }
        """.trimIndent()
        val extracted = GeminiRestClient.extractGeneratedText(raw)
        assertEquals("""{"reply":"Haan!","detectedLanguage":"HINGLISH","actions":[]}""", extracted)
    }

    @Test
    fun `gemini live protocol declares all phone tools and parses interactionStatus`() {
        val setup = JSONObject(
            GeminiProtocol.buildSetupMessage("gemini-3.8-live-extended-thinking", "Aoede", "You are Neha.")
        ).getJSONObject("setup")
        val names = setup.getJSONArray("tools").getJSONObject(0).getJSONArray("functionDeclarations").let { arr ->
            (0 until arr.length()).map { arr.getJSONObject(it).getString("name") }.toSet()
        }
        listOf(
            "open_app", "youtube_search", "web_search", "open_url",
            "create_reminder", "list_reminders", "save_note", "save_memory", "clear_memory",
            "call_contact", "answer_call", "reject_call", "end_call",
            "set_volume", "adjust_volume", "set_ringer_mode", "toggle_flashlight",
            "read_screen", "tap_element", "scroll_screen", "type_text", "navigate_global",
        ).forEach { expected ->
            assertTrue("Missing live tool: $expected", expected in names)
        }
        val statusEvents = GeminiProtocol.parseServerMessage("""{"interactionStatus":"IN_PROGRESS"}""")
        assertTrue(statusEvents.any { it is LiveServerEvent.InteractionStatus && it.status == "IN_PROGRESS" })
    }

    @Test
    fun `offline planner handles Devanagari, trailing punctuation, bare volume percent, and relative reminders`() {
        assertEquals("यूट्यूब खोलो", TaskPlanner.stripWakePrefix("हे नेहा, यूट्यूब खोलो"))
        val yt = TaskPlanner.planOffline("हे नेहा, यूट्यूब खोलो।", DetectedLanguage.HINDI, null)
        assertEquals(NovaActionType.OPEN_APP, yt.actions.first().type)
        assertEquals("यूट्यूब", yt.actions.first().target)

        val openPunct = TaskPlanner.planOffline("Hey Neha, please open YouTube.", DetectedLanguage.ENGLISH, null)
        assertEquals(NovaActionType.OPEN_APP, openPunct.actions.first().type)
        assertEquals("YouTube", openPunct.actions.first().target)

        val callPunct = TaskPlanner.planOffline("Neha, call Mummy.", DetectedLanguage.ENGLISH, null)
        assertEquals(NovaActionType.CALL_CONTACT, callPunct.actions.first().type)
        assertEquals("Mummy", callPunct.actions.first().target)

        val bareVol = TaskPlanner.planOffline("Volume 40", DetectedLanguage.ENGLISH, null)
        assertEquals(NovaActionType.SET_VOLUME, bareVol.actions.first().type)
        assertEquals(40, bareVol.actions.first().hour)

        val normalRinger = TaskPlanner.planOffline("normal mode kar do", DetectedLanguage.HINGLISH, null)
        assertEquals(NovaActionType.SET_RINGER_MODE, normalRinger.actions.first().type)
        assertEquals("normal", normalRinger.actions.first().target)

        val now = System.currentTimeMillis()
        val relTs = TaskPlanner.parseReminderTimestamp("10 minute baad yaad dilana")
        assertTrue(relTs in (now + 8 * 60_000L)..(now + 12 * 60_000L))

        val ytSearch = TaskPlanner.planOffline("Hey Neha, YouTube par Arijit Singh search karo", DetectedLanguage.HINGLISH, "YouTube")
        assertEquals(NovaActionType.YOUTUBE_SEARCH, ytSearch.actions.first().type)
        assertFalse(ytSearch.actions.first().query.contains("Neha", ignoreCase = true))

        val torch = TaskPlanner.planOffline("टॉर्च बंद करो", DetectedLanguage.HINDI, null)
        assertEquals(NovaActionType.TOGGLE_FLASHLIGHT, torch.actions.first().type)
        assertEquals("off", torch.actions.first().query)
    }

    @Test
    fun `ai call receptionist respects toggle scope delay clamping and playback drain gating`() {
        assertFalse(AiCallReceptionistHelper.shouldAutoAnswer(false, "all", false))
        assertTrue(AiCallReceptionistHelper.shouldAutoAnswer(true, "all", true))
        assertTrue(AiCallReceptionistHelper.shouldAutoAnswer(true, "unknown_only", false))
        assertFalse(AiCallReceptionistHelper.shouldAutoAnswer(true, "unknown_only", true))

        assertEquals(5, AiCallReceptionistHelper.clampDelaySeconds(1))
        assertEquals(20, AiCallReceptionistHelper.clampDelaySeconds(20))
        assertEquals(35, AiCallReceptionistHelper.clampDelaySeconds(90))

        // 48,000 bytes @ 24kHz mono PCM16 = 1000ms + 180ms tail guard = 1180ms
        val drainUntil = AiCallReceptionistHelper.computePlaybackDrainUntilMs(10_000L, 0L, 48_000, 24_000)
        assertEquals(11_180L, drainUntil)
        assertTrue(AiCallReceptionistHelper.isPlaybackDraining(modelTurnInProgress = false, nowMs = 10_500L, drainUntilMs = drainUntil))
        assertFalse(AiCallReceptionistHelper.isPlaybackDraining(modelTurnInProgress = false, nowMs = 11_200L, drainUntilMs = drainUntil))

        val prompt = AiCallReceptionistHelper.buildAiCallSystemPrompt(
            ownerName = "Rahul",
            customNote = "Driving right now",
            callerLabel = "Amit",
            isAutoAnswered = true,
        )
        assertTrue(prompt.contains("Rahul"))
        assertTrue(prompt.contains("AI assistant"))
        assertTrue(prompt.contains("Driving right now"))
        assertTrue(prompt.contains("Amit"))

        val fallback = AiCallReceptionistHelper.computeCallSummaryFallback(
            callerLabel = "Amit",
            callerNumber = "+919999999999",
            durationSeconds = 34L,
            timestampMs = 1_766_637_000_000L,
            transcriptLines = listOf(
                "Neha" to "Namaste, main Rahul ki AI assistant Neha hoon.",
                "Caller" to "Bhaiya ko bolna shaam 6 baje call back karein.",
            ),
        )
        assertTrue(fallback.contains("Amit"))
        assertTrue(fallback.contains("+919999999999"))
        assertTrue(fallback.contains("34s"))
        assertTrue(fallback.contains("shaam 6 baje"))

        // Soft gain boost increases amplitude while clamping safely without wraparound
        val loudPcm = byteArrayOf(0x00, 0x60, 0x00, 0xA0.toByte()) // +24576, -24576
        val boosted = AiCallReceptionistHelper.applySoftGainPcm16(loudPcm, 2.2f)
        val s0 = ((boosted[1].toInt() shl 8) or (boosted[0].toInt() and 0xFF)).toShort()
        val s1 = ((boosted[3].toInt() shl 8) or (boosted[2].toInt() and 0xFF)).toShort()
        assertTrue(s0 > 24576 && s0 < Short.MAX_VALUE)
        assertTrue(s1 < -24576 && s1 > Short.MIN_VALUE)
        assertEquals(2.2f, AiCallReceptionistHelper.clampVoiceGain(5.0f), 0.001f)
    }
}
