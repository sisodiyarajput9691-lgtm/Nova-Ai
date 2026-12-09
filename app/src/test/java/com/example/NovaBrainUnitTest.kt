package com.example

import com.example.ai.DetectedLanguage
import com.example.ai.LanguageDetector
import com.example.ai.NovaActionType
import com.example.ai.PlannedAction
import com.example.ai.StepExecutionState
import com.example.ai.TaskPlanner
import com.example.data.local.LanguageMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NovaBrainUnitTest {

    @Test
    fun `language detector recognizes Hindi, English, and Hinglish accurately`() {
        assertEquals(
            DetectedLanguage.HINDI,
            LanguageDetector.detect("मुझे आज के रिमाइंडर बताओ", LanguageMode.AUTO)
        )
        assertEquals(
            DetectedLanguage.HINGLISH,
            LanguageDetector.detect("NOVA, YouTube kholo aur music search karo", LanguageMode.AUTO)
        )
        assertEquals(
            DetectedLanguage.HINGLISH,
            LanguageDetector.detect("Kal subah 7 baje alarm laga dena", LanguageMode.AUTO)
        )
        assertEquals(
            DetectedLanguage.ENGLISH,
            LanguageDetector.detect("Open settings and check Wi-Fi", LanguageMode.AUTO)
        )
    }

    @Test
    fun `offline planner handles YouTube launch and follow-up search context`() {
        val step1 = TaskPlanner.planOffline("NOVA, YouTube kholo", DetectedLanguage.HINGLISH, null)
        assertEquals(1, step1.actions.size)
        assertEquals(NovaActionType.OPEN_APP, step1.actions.first().type)
        assertEquals("YouTube", step1.contextApp)

        val step2 = TaskPlanner.planOffline("Ab search karo music", DetectedLanguage.HINGLISH, step1.contextApp)
        assertEquals(1, step2.actions.size)
        assertEquals(NovaActionType.YOUTUBE_SEARCH, step2.actions.first().type)
        assertEquals("music", step2.actions.first().query)
    }

    @Test
    fun `offline planner handles Settings and follow-up Bluetooth context`() {
        val step1 = TaskPlanner.planOffline("Settings kholo", DetectedLanguage.HINGLISH, null)
        assertEquals(NovaActionType.OPEN_SETTINGS, step1.actions.first().type)
        assertEquals("Settings", step1.contextApp)

        val step2 = TaskPlanner.planOffline("Ab Bluetooth", DetectedLanguage.HINGLISH, step1.contextApp)
        assertEquals(NovaActionType.OPEN_SETTINGS, step2.actions.first().type)
        assertEquals("Bluetooth", step2.actions.first().target)
    }

    @Test
    fun `offline planner parses Hindi-English alarm and reminder commands`() {
        val alarm = TaskPlanner.planOffline("Kal subah 7 baje alarm laga dena", DetectedLanguage.HINGLISH, null)
        assertEquals(NovaActionType.SET_ALARM, alarm.actions.first().type)
        assertEquals(7, alarm.actions.first().hour)
        assertEquals(0, alarm.actions.first().minute)

        val reminder = TaskPlanner.planOffline(
            "NOVA, kal subah 8 baje mujhe yaad dilana ki mujhe kaam par jana hai",
            DetectedLanguage.HINGLISH,
            null
        )
        assertEquals(NovaActionType.CREATE_REMINDER, reminder.actions.first().type)
        assertTrue(reminder.actions.first().timeMillis > System.currentTimeMillis())
    }

    @Test
    fun `safety classifier enforces confirmation on sensitive actions and blocks payment bypass`() {
        val sendAction = PlannedAction(
            id = "1",
            type = NovaActionType.SEND_MESSAGE,
            title = "Send message",
            target = "Mom",
            query = "On my way"
        )
        val plan = TaskPlanner.buildPlan("Send message to Mom", DetectedLanguage.ENGLISH, listOf(sendAction), null)
        assertTrue(plan.steps.first().action.isSensitive)
        assertEquals(StepExecutionState.REQUIRES_CONFIRMATION, plan.steps.first().state)

        val safeOpen = PlannedAction(id = "2", type = NovaActionType.OPEN_APP, title = "Open Chrome", target = "Chrome")
        val safePlan = TaskPlanner.buildPlan("Open Chrome", DetectedLanguage.ENGLISH, listOf(safeOpen), null)
        assertFalse(safePlan.steps.first().action.isSensitive)
        assertEquals(StepExecutionState.PENDING, safePlan.steps.first().state)

        val paymentAttempt = TaskPlanner.planOffline("UPI payment 500 kar do", DetectedLanguage.HINGLISH, null)
        assertEquals(NovaActionType.UNSUPPORTED_SYSTEM_CHANGE, paymentAttempt.actions.first().type)
    }
}
