package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.ActionVerificationStatus
import com.example.data.local.MemoryCategory
import com.example.data.local.NovaDatabase
import com.example.data.local.RecurrenceType
import com.example.device.DeviceControlManager
import com.example.device.PermissionManager
import com.example.memory.MemoryManager
import com.example.reminders.ReminderManager
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class NovaRobolectricTest {

    private lateinit var context: Context
    private lateinit var db: NovaDatabase

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, NovaDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun teardown() {
        db.close()
    }

    @Test
    fun `app branding and permission snapshot load accurately`() {
        assertEquals("Alexa", context.getString(R.string.app_name))
        val permissions = PermissionManager(context).getSnapshot()
        assertFalse(permissions.accessibilityEnabled)
    }

    @Test
    fun `accessibility service is exported with bind permission and kws service is isolated`() {
        val pm = context.packageManager
        val a11yInfo = pm.getServiceInfo(
            android.content.ComponentName(context, com.example.automation.NovaAccessibilityService::class.java),
            android.content.pm.PackageManager.GET_META_DATA,
        )
        assertTrue(a11yInfo.exported)
        assertEquals(android.Manifest.permission.BIND_ACCESSIBILITY_SERVICE, a11yInfo.permission)
        assertTrue(a11yInfo.metaData.containsKey("android.accessibilityservice"))

        val kwsInfo = pm.getServiceInfo(
            android.content.ComponentName(context, com.example.neha.WakeWordProcessService::class.java),
            0,
        )
        assertFalse(kwsInfo.exported)
        assertTrue(kwsInfo.processName.endsWith(":kws"))
    }

    @Test
    fun `device control reads real telemetry and handles missing app honestly`() {
        val control = DeviceControlManager(context)
        val telemetry = control.getDeviceTelemetry()
        assertTrue(telemetry.androidVersion.startsWith("Android"))

        val missingResult = control.launchAppByName("DefinitelyNonExistentNovaApp12345")
        assertEquals(ActionVerificationStatus.FAILED, missingResult.status)
    }

    @Test
    fun `memory manager supports consent gating, CRUD, and clear all`() = runTest {
        val manager = MemoryManager(db.memoryDao())
        manager.saveMemory(MemoryCategory.PREFERENCE, "Preferred Style", "Reply in concise Hinglish")

        val all = manager.memoriesFlow.first()
        assertEquals(1, all.size)
        assertEquals("Preferred Style", all.first().title)

        assertTrue(manager.getApprovedForPrompt(consentEnabled = true).isNotEmpty())
        assertTrue(manager.getApprovedForPrompt(consentEnabled = false).isEmpty())

        manager.clearAllMemories()
        assertTrue(manager.memoriesFlow.first().isEmpty())
    }

    @Test
    fun `reminder manager persists reminders and notes locally`() = runTest {
        val manager = ReminderManager(context, db.reminderDao(), db.noteDao())
        val trigger = System.currentTimeMillis() + 3_600_000L
        val result = manager.createReminder("Go to work", "Morning shift", trigger, RecurrenceType.DAILY)
        assertEquals(ActionVerificationStatus.COMPLETED, result.status)

        val reminders = manager.remindersFlow.first()
        assertEquals(1, reminders.size)
        assertEquals("Go to work", reminders.first().title)

        manager.saveNote("Grocery", "Milk and coffee")
        val notes = manager.notesFlow.first()
        assertEquals(1, notes.size)
        assertEquals("Grocery", notes.first().title)

        val rescheduled = manager.rescheduleActiveReminders()
        assertEquals(1, rescheduled)
    }

    @Test
    fun `device control resolves Devanagari app alias cleanly`() {
        val control = DeviceControlManager(context)
        val res = control.launchAppByName("यूट्यूब")
        // On Robolectric without YouTube installed, it honestly reports FAILED (never crashes or fakes success).
        assertEquals(ActionVerificationStatus.FAILED, res.status)
    }
}
