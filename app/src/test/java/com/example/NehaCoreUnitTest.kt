package com.example

import com.example.ai.DetectedLanguage
import com.example.ai.NovaActionType
import com.example.ai.TaskPlanner
import com.example.device.VolumeControlManager
import com.example.neha.NehaConfirmOutcome
import com.example.neha.NehaSafetyGate
import com.example.neha.NehaSafetyRules
import com.example.neha.SpeechConfirmDecision
import com.example.neha.WakeWordEngine
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NehaCoreUnitTest {

    @Test
    fun `dual wake phrase template applies independent thresholds to Hey Neha and Neha`() {
        val template = """
            ▁HE Y ▁NE HA|@HEY_NEHA
            ▁NE HA|@NEHA
        """.trimIndent()
        val formatted = WakeWordEngine.formatKeywordsTemplate(
            templateText = template,
            heyNehaThreshold = 0.24f,
            nehaThreshold = 0.35f,
            boostScore = 1.80f,
        )
        assertTrue(formatted.contains("▁HE Y ▁NE HA :1.80 #0.24 @HEY_NEHA"))
        assertTrue(formatted.contains("▁NE HA :1.55 #0.35 @NEHA"))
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
}
