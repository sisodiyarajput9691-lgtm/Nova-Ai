package com.example.ai

import com.example.data.local.MemoryCategory
import com.example.data.local.RecurrenceType
import java.util.Calendar
import java.util.Locale
import java.util.UUID

object TaskPlanner {

    private val sensitiveTypes = setOf(
        NovaActionType.SEND_MESSAGE,
        NovaActionType.DELETE_DATA,
        NovaActionType.CLEAR_MEMORY
    )

    private val sensitiveKeywords = listOf(
        "pay", "payment", "upi", "transfer money", "purchase", "buy now",
        "delete all", "clear memory", "erase", "remove all",
        "send message", "send whatsapp", "message bhej", "bhejo",
        "password", "otp", "bank", "account delete"
    )

    fun classifySafety(action: PlannedAction, rawCommand: String): PlannedAction {
        val lower = rawCommand.lowercase(Locale.ROOT)
        val keywordHit = sensitiveKeywords.any { it in lower }
        if (action.type in sensitiveTypes || action.isSensitive || keywordHit) {
            val reason = when {
                action.sensitivityReason.isNotBlank() -> action.sensitivityReason
                action.type == NovaActionType.SEND_MESSAGE ->
                    "Sending or drafting external messages requires your explicit confirmation."
                action.type == NovaActionType.CLEAR_MEMORY || action.type == NovaActionType.DELETE_DATA ->
                    "Deleting personal data or memory cannot be undone without confirmation."
                "pay" in lower || "upi" in lower || "purchase" in lower ->
                    "NOVA never executes payments, purchases, or bypasses OTP/biometrics automatically."
                else -> "This action affects personal data or external communication and needs your confirmation."
            }
            return action.copy(isSensitive = true, sensitivityReason = reason)
        }
        return action
    }

    fun buildPlan(
        command: String,
        language: DetectedLanguage,
        actions: List<PlannedAction>,
        activeContextApp: String?
    ): TaskPlan {
        val safeSteps = actions
            .filter { it.type != NovaActionType.NONE }
            .map { action ->
                val checked = classifySafety(action, command)
                TaskStep(
                    action = checked,
                    state = if (checked.isSensitive) {
                        StepExecutionState.REQUIRES_CONFIRMATION
                    } else {
                        StepExecutionState.PENDING
                    }
                )
            }
        return TaskPlan(
            id = UUID.randomUUID().toString(),
            userCommand = command,
            detectedLanguage = language,
            steps = safeSteps,
            activeContextApp = activeContextApp
        )
    }

    /**
     * Offline and deterministic Hindi/English/Hinglish intent parser so core device control,
     * follow-ups, reminders, alarms, notes, and diagnostics work reliably even without internet.
     */
    fun planOffline(
        rawCommand: String,
        detectedLanguage: DetectedLanguage,
        lastContextApp: String?
    ): NovaBrainResponse {
        val trimmed = rawCommand.trim()
        val lower = trimmed.lowercase(Locale.ROOT)
        val actions = mutableListOf<PlannedAction>()
        var contextApp = lastContextApp

        // 1. Sensitive payment / security guard
        if (listOf("upi", "pay ", "payment", "otp", "bypass lock", "unlock phone").any { it in lower }) {
            val reply = when (detectedLanguage) {
                DetectedLanguage.HINDI -> "सुरक्षा कारणों से NOVA पेमेंट, OTP या लॉक-स्क्रीन बायपास अपने-आप नहीं करता। कृपया यह काम स्वयं करें।"
                DetectedLanguage.HINGLISH -> "Safety ke liye NOVA payments, OTP, ya lock screen bypass automatically nahi karta. Please ise khud confirm karein."
                DetectedLanguage.ENGLISH -> "For your security, NOVA never performs payments, purchases, or bypasses OTP or lock-screen protections."
            }
            return NovaBrainResponse(
                replyText = reply,
                detectedLanguage = detectedLanguage,
                actions = listOf(
                    PlannedAction(
                        id = UUID.randomUUID().toString(),
                        type = NovaActionType.UNSUPPORTED_SYSTEM_CHANGE,
                        title = "Security Restricted Action",
                        target = trimmed,
                        isSensitive = true,
                        sensitivityReason = "Protected Android security or financial confirmation cannot be bypassed."
                    )
                ),
                usedOfflineFallback = true,
                modelUsed = "Offline Rule Engine"
            )
        }

        // 2. Follow-up context: "Ab search karo music" when YouTube was just opened
        val isSearchIntent = listOf("search karo", "search ", "khojo", "dhoondho", "dhundo").any { it in lower }
        if (isSearchIntent && (lower.contains("youtube") || lastContextApp.equals("YouTube", ignoreCase = true))) {
            val query = extractSearchQuery(trimmed)
            contextApp = "YouTube"
            actions += PlannedAction(
                id = UUID.randomUUID().toString(),
                type = NovaActionType.YOUTUBE_SEARCH,
                title = "Search YouTube for \"$query\"",
                target = "YouTube",
                query = query
            )
            val reply = when (detectedLanguage) {
                DetectedLanguage.HINDI -> "YouTube पर \"$query\" खोज रहा हूँ।"
                DetectedLanguage.HINGLISH -> "YouTube par \"$query\" search kar raha hoon."
                DetectedLanguage.ENGLISH -> "Searching YouTube for \"$query\"."
            }
            return NovaBrainResponse(reply, detectedLanguage, actions, contextApp = contextApp, usedOfflineFallback = true, modelUsed = "Offline Rule Engine")
        }

        // 3. Multi-step or single-step Chrome / web search
        if ((lower.contains("chrome") || lower.contains("google") || isSearchIntent) &&
            !lower.contains("settings") && !lower.contains("bluetooth") && !lower.contains("wi-fi") && !lower.contains("wifi")
        ) {
            val query = extractSearchQuery(trimmed)
            if (query.isNotBlank() && query != lower) {
                contextApp = "Chrome"
                actions += PlannedAction(
                    id = UUID.randomUUID().toString(),
                    type = NovaActionType.WEB_SEARCH,
                    title = "Search web for \"$query\"",
                    target = "Chrome",
                    query = query
                )
                val reply = when (detectedLanguage) {
                    DetectedLanguage.HINDI -> "ब्राउज़र में \"$query\" खोजने का प्रयास कर रहा हूँ। ऑनलाइन सारांश के लिए इंटरनेट आवश्यक है।"
                    DetectedLanguage.HINGLISH -> "Browser mein \"$query\" search open kar raha hoon. Live summary ke liye internet connection chahiye."
                    DetectedLanguage.ENGLISH -> "Opening web search for \"$query\". Connect to the internet for live AI summarization."
                }
                return NovaBrainResponse(reply, detectedLanguage, actions, contextApp = contextApp, usedOfflineFallback = true, modelUsed = "Offline Rule Engine")
            }
        }

        // 4. Settings navigation (including follow-ups like "Ab Bluetooth", "Display option kholo")
        val settingTarget = detectSettingsTarget(lower, lastContextApp)
        if (settingTarget != null) {
            contextApp = "Settings"
            actions += PlannedAction(
                id = UUID.randomUUID().toString(),
                type = NovaActionType.OPEN_SETTINGS,
                title = "Open $settingTarget Settings",
                target = settingTarget
            )
            val reply = when (detectedLanguage) {
                DetectedLanguage.HINDI -> "$settingTarget सेटिंग्स खोल रहा हूँ।"
                DetectedLanguage.HINGLISH -> "$settingTarget settings open kar raha hoon."
                DetectedLanguage.ENGLISH -> "Opening $settingTarget settings."
            }
            return NovaBrainResponse(reply, detectedLanguage, actions, contextApp = contextApp, usedOfflineFallback = true, modelUsed = "Offline Rule Engine")
        }

        // 5. Alarm creation: "Kal subah 7 baje alarm laga dena"
        if (lower.contains("alarm")) {
            val (hour, minute) = parseTime(lower)
            val resolvedHour = if (hour >= 0) hour else 7
            val resolvedMinute = if (minute >= 0) minute else 0
            actions += PlannedAction(
                id = UUID.randomUUID().toString(),
                type = NovaActionType.SET_ALARM,
                title = String.format(Locale.US, "Set Alarm for %02d:%02d", resolvedHour, resolvedMinute),
                target = trimmed,
                hour = resolvedHour,
                minute = resolvedMinute
            )
            val reply = when (detectedLanguage) {
                DetectedLanguage.HINDI -> String.format(Locale.US, "%02d:%02d का अलार्म सेट करने के लिए क्लॉक खोल रहा हूँ।", resolvedHour, resolvedMinute)
                DetectedLanguage.HINGLISH -> String.format(Locale.US, "%02d:%02d ka alarm set karne ke liye system Clock open kar raha hoon.", resolvedHour, resolvedMinute)
                DetectedLanguage.ENGLISH -> String.format(Locale.US, "Opening the system clock to set an alarm for %02d:%02d.", resolvedHour, resolvedMinute)
            }
            return NovaBrainResponse(reply, detectedLanguage, actions, contextApp = "Clock", usedOfflineFallback = true, modelUsed = "Offline Rule Engine")
        }

        // 6. Reminders list or creation
        if (lower.contains("reminder") || lower.contains("yaad dilana") || lower.contains("yaad dila")) {
            val isAskingList = listOf("batao", "show", "list", "aaj ke", "today", "upcoming", "kya hai").any { it in lower }
            if (isAskingList && !lower.contains("yaad dilana") && !lower.contains("add") && !lower.contains("create") && !lower.contains("set")) {
                actions += PlannedAction(
                    id = UUID.randomUUID().toString(),
                    type = NovaActionType.LIST_REMINDERS,
                    title = "Check Saved Reminders"
                )
                val reply = when (detectedLanguage) {
                    DetectedLanguage.HINDI -> "आपके सेव किए गए रिमाइंडर देख रहा हूँ।"
                    DetectedLanguage.HINGLISH -> "Aapke saved reminders check kar raha hoon."
                    DetectedLanguage.ENGLISH -> "Checking your saved reminders."
                }
                return NovaBrainResponse(reply, detectedLanguage, actions, usedOfflineFallback = true, modelUsed = "Offline Rule Engine")
            } else {
                val triggerMillis = parseReminderTimestamp(lower)
                val title = cleanReminderTitle(trimmed)
                val recurrence = when {
                    lower.contains("daily") || lower.contains("roz") || lower.contains("har din") -> RecurrenceType.DAILY
                    lower.contains("weekly") || lower.contains("har hafte") -> RecurrenceType.WEEKLY
                    else -> RecurrenceType.ONCE
                }
                actions += PlannedAction(
                    id = UUID.randomUUID().toString(),
                    type = NovaActionType.CREATE_REMINDER,
                    title = "Create Reminder: $title",
                    target = title,
                    timeMillis = triggerMillis,
                    recurrence = recurrence
                )
                val reply = when (detectedLanguage) {
                    DetectedLanguage.HINDI -> "\"$title\" के लिए रिमाइंडर सेव कर रहा हूँ।"
                    DetectedLanguage.HINGLISH -> "\"$title\" ka reminder save kar raha hoon."
                    DetectedLanguage.ENGLISH -> "Saving your reminder: \"$title\"."
                }
                return NovaBrainResponse(reply, detectedLanguage, actions, usedOfflineFallback = true, modelUsed = "Offline Rule Engine")
            }
        }

        // 7. Screen understanding
        if (listOf("screen par", "on screen", "current screen", "screen summary", "is page ka", "read screen", "kya likha hai").any { it in lower }) {
            actions += PlannedAction(
                id = UUID.randomUUID().toString(),
                type = NovaActionType.READ_SCREEN,
                title = "Inspect Authorized Screen Content"
            )
            val reply = when (detectedLanguage) {
                DetectedLanguage.HINDI -> "अधिकृत स्क्रीन टेक्स्ट की जाँच कर रहा हूँ।"
                DetectedLanguage.HINGLISH -> "Authorized screen content check kar raha hoon."
                DetectedLanguage.ENGLISH -> "Inspecting authorized screen content."
            }
            return NovaBrainResponse(reply, detectedLanguage, actions, usedOfflineFallback = true, modelUsed = "Offline Rule Engine")
        }

        // 8. Device info / battery / storage
        if (listOf("battery", "storage", "device info", "phone info", "charging", "network status", "kitni battery").any { it in lower }) {
            actions += PlannedAction(
                id = UUID.randomUUID().toString(),
                type = NovaActionType.DEVICE_INFO,
                title = "Read Live Device Telemetry"
            )
            val reply = when (detectedLanguage) {
                DetectedLanguage.HINDI -> "आपके फ़ोन की लाइव जानकारी पढ़ रहा हूँ।"
                DetectedLanguage.HINGLISH -> "Aapke phone ki live telemetry check kar raha hoon."
                DetectedLanguage.ENGLISH -> "Reading your live device status."
            }
            return NovaBrainResponse(reply, detectedLanguage, actions, usedOfflineFallback = true, modelUsed = "Offline Rule Engine")
        }

        // 9. Save note
        if (lower.startsWith("note") || lower.contains("note save") || lower.contains("note likho") || lower.contains("save a note")) {
            val noteBody = trimmed.replace(Regex("(?i)(save a note|save note|note likho|note save karo|note:)"), "").trim()
                .ifBlank { trimmed }
            actions += PlannedAction(
                id = UUID.randomUUID().toString(),
                type = NovaActionType.SAVE_NOTE,
                title = "Save Local Note",
                target = noteBody.take(36),
                query = noteBody
            )
            val reply = when (detectedLanguage) {
                DetectedLanguage.HINDI -> "आपका नोट सुरक्षित रूप से सेव कर रहा हूँ।"
                DetectedLanguage.HINGLISH -> "Aapka note locally save kar raha hoon."
                DetectedLanguage.ENGLISH -> "Saving your note locally."
            }
            return NovaBrainResponse(reply, detectedLanguage, actions, usedOfflineFallback = true, modelUsed = "Offline Rule Engine")
        }

        // 10. Clear memory (sensitive!)
        if (lower.contains("clear memory") || lower.contains("memory delete") || lower.contains("sab yaad mitado")) {
            actions += PlannedAction(
                id = UUID.randomUUID().toString(),
                type = NovaActionType.CLEAR_MEMORY,
                title = "Clear All Personal Memory",
                isSensitive = true,
                sensitivityReason = "This will permanently erase all saved personal memories."
            )
            val reply = when (detectedLanguage) {
                DetectedLanguage.HINDI -> "सभी सेव मेमोरी हटाने से पहले कृपया पुष्टि करें।"
                DetectedLanguage.HINGLISH -> "Saari personal memory delete karne se pehle please confirm karein."
                DetectedLanguage.ENGLISH -> "Please confirm before I erase all saved personal memory."
            }
            return NovaBrainResponse(reply, detectedLanguage, actions, usedOfflineFallback = true, modelUsed = "Offline Rule Engine")
        }

        // 11. Open installed app ("YouTube kholo", "Open WhatsApp", "Chrome open karo")
        val appName = extractAppToOpen(trimmed)
        if (appName != null) {
            contextApp = appName
            actions += PlannedAction(
                id = UUID.randomUUID().toString(),
                type = NovaActionType.OPEN_APP,
                title = "Launch $appName",
                target = appName
            )
            val reply = when (detectedLanguage) {
                DetectedLanguage.HINDI -> "$appName खोलने का प्रयास कर रहा हूँ।"
                DetectedLanguage.HINGLISH -> "$appName khol raha hoon."
                DetectedLanguage.ENGLISH -> "Opening $appName."
            }
            return NovaBrainResponse(reply, detectedLanguage, actions, contextApp = contextApp, usedOfflineFallback = true, modelUsed = "Offline Rule Engine")
        }

        // 12. Honest offline fallback message for general AI reasoning
        val offlineReply = when (detectedLanguage) {
            DetectedLanguage.HINDI -> "अभी इंटरनेट उपलब्ध नहीं है। मैं ऑफ़लाइन रहते हुए ऐप्स खोल सकता हूँ, सेटिंग्स पर ले जा सकता हूँ, रिमाइंडर और नोट्स सेव कर सकता हूँ और फ़ोन की जानकारी दिखा सकता हूँ। विस्तृत AI उत्तर के लिए इंटरनेट से जुड़ें।"
            DetectedLanguage.HINGLISH -> "Abhi internet offline hai. Offline mode mein main apps open kar sakta hoon, settings khol sakta hoon, local reminders aur notes save kar sakta hoon, aur device info bata sakta hoon. Advanced AI reasoning ke liye internet connect karein."
            DetectedLanguage.ENGLISH -> "You are currently offline. I can still open installed apps, open Android settings, save local reminders and notes, and show device status. Connect to the internet for full Gemini AI reasoning."
        }
        return NovaBrainResponse(
            replyText = offlineReply,
            detectedLanguage = detectedLanguage,
            usedOfflineFallback = true,
            modelUsed = "Offline Rule Engine"
        )
    }

    private fun detectSettingsTarget(lower: String, lastContextApp: String?): String? {
        val mentionsSettings = lower.contains("setting") || lower.contains("सेटिंग") ||
            lastContextApp.equals("Settings", ignoreCase = true)
        return when {
            lower.contains("wi-fi") || lower.contains("wifi") || lower.contains("वाई-फाई") -> "Wi-Fi"
            lower.contains("bluetooth") || lower.contains("ब्लूटूथ") -> "Bluetooth"
            lower.contains("display") || lower.contains("brightness") || lower.contains("स्क्रीन") ->
                if (mentionsSettings || lower.contains("display") || lower.contains("brightness")) "Display" else null
            lower.contains("sound") || lower.contains("volume") || lower.contains("आवाज़") ->
                if (mentionsSettings || lower.contains("sound")) "Sound" else null
            lower.contains("battery") && (mentionsSettings || lower.contains("open") || lower.contains("kholo")) -> "Battery"
            lower.contains("notification") && (mentionsSettings || lower.contains("open") || lower.contains("kholo")) -> "Notifications"
            lower.contains("accessibility") -> "Accessibility"
            lower.contains("setting") || lower.contains("सेटिंग") -> "Main"
            else -> null
        }
    }

    private fun extractAppToOpen(raw: String): String? {
        val cleaned = raw
            .replace(Regex("(?i)^nova[,\\s]+"), "")
            .replace(Regex("(?i)^hey nova[,\\s]+"), "")
            .trim()

        val patterns = listOf(
            Regex("(?i)^open\\s+([a-zA-Z0-9 ._+]+)$"),
            Regex("(?i)^launch\\s+([a-zA-Z0-9 ._+]+)$"),
            Regex("(?i)^start\\s+([a-zA-Z0-9 ._+]+)$"),
            Regex("(?i)^([a-zA-Z0-9 ._+]+?)\\s+(?:kholo|khol\\s+do|khol|open\\s+karo|chalu\\s+karo|खोलो)$")
        )
        for (regex in patterns) {
            val match = regex.find(cleaned)
            if (match != null) {
                val candidate = match.groupValues[1].trim()
                if (candidate.isNotBlank() && candidate.length <= 40) {
                    return candidate
                }
            }
        }
        return null
    }

    private fun extractSearchQuery(raw: String): String {
        return raw
            .replace(Regex("(?i)nova[,\\s]*"), "")
            .replace(Regex("(?i)open chrome[,\\s]*"), "")
            .replace(Regex("(?i)chrome mein\\s*"), "")
            .replace(Regex("(?i)youtube par\\s*"), "")
            .replace(Regex("(?i)youtube mein\\s*"), "")
            .replace(Regex("(?i)ab\\s+"), "")
            .replace(Regex("(?i)search karo\\s*"), "")
            .replace(Regex("(?i)search for\\s*"), "")
            .replace(Regex("(?i)search\\s*"), "")
            .replace(Regex("(?i)google kholo\\s*"), "Google")
            .replace(Regex("(?i)and summarize it"), "")
            .replace(Regex("(?i)aur summarize karo"), "")
            .trim()
            .trim('.', '?', '!')
    }

    fun parseTime(lower: String): Pair<Int, Int> {
        val regex = Regex("(\\d{1,2})(?::(\\d{2}))?\\s*(am|pm|baje)?")
        val match = regex.find(lower) ?: return -1 to -1
        var hour = match.groupValues[1].toIntOrNull() ?: return -1 to -1
        val minute = match.groupValues[2].toIntOrNull() ?: 0
        val suffix = match.groupValues[3]
        if (suffix == "pm" && hour in 1..11) hour += 12
        if (suffix == "am" && hour == 12) hour = 0
        if ((lower.contains("shaam") || lower.contains("evening") || lower.contains("night") || lower.contains("raat")) && hour in 1..11) {
            hour += 12
        }
        return hour.coerceIn(0, 23) to minute.coerceIn(0, 59)
    }

    fun parseReminderTimestamp(lower: String): Long {
        val cal = Calendar.getInstance()
        if (lower.contains("kal") || lower.contains("tomorrow")) {
            cal.add(Calendar.DAY_OF_YEAR, 1)
        }
        val (hour, minute) = parseTime(lower)
        if (hour >= 0) {
            cal.set(Calendar.HOUR_OF_DAY, hour)
            cal.set(Calendar.MINUTE, minute)
            cal.set(Calendar.SECOND, 0)
            if (cal.timeInMillis <= System.currentTimeMillis()) {
                cal.add(Calendar.DAY_OF_YEAR, 1)
            }
        } else {
            cal.add(Calendar.HOUR_OF_DAY, 1)
        }
        return cal.timeInMillis
    }

    private fun cleanReminderTitle(raw: String): String {
        val cleaned = raw
            .replace(Regex("(?i)nova[,\\s]*"), "")
            .replace(Regex("(?i)(kal|aaj|tomorrow|today|subah|shaam|raat)"), "")
            .replace(Regex("(?i)\\d{1,2}(:\\d{2})?\\s*(am|pm|baje)?"), "")
            .replace(Regex("(?i)(mujhe|yaad dilana|yaad dila dena|remind me to|remind me|set a reminder for|set reminder|ki)"), "")
            .replace(Regex("\\s+"), " ")
            .trim()
            .trim(',', '.', '?', '!')
        return cleaned.ifBlank { raw.trim() }
    }
}
