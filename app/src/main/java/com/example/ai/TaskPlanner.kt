package com.example.ai

import com.example.data.local.MemoryCategory
import com.example.data.local.RecurrenceType
import java.util.Calendar
import java.util.Locale
import java.util.UUID

object TaskPlanner {

    private val sensitiveTypes = setOf(
        NovaActionType.SEND_MESSAGE,
        NovaActionType.CALL_CONTACT,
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
                action.type == NovaActionType.CALL_CONTACT ->
                    "Placing a phone call requires your explicit confirmation."
                action.type == NovaActionType.CLEAR_MEMORY || action.type == NovaActionType.DELETE_DATA ->
                    "Deleting personal data or memory cannot be undone without confirmation."
                "pay" in lower || "upi" in lower || "purchase" in lower ->
                    "NEHA never executes payments, purchases, or bypasses OTP/biometrics automatically."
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
        val stripped = stripWakePrefix(trimmed)
        val lower = stripped.lowercase(Locale.ROOT)
        val actions = mutableListOf<PlannedAction>()
        var contextApp = lastContextApp

        // 1. Sensitive payment / security guard
        if (listOf("upi", "pay ", "payment", "otp", "bypass lock", "unlock phone").any { it in lower }) {
            val reply = when (detectedLanguage) {
                DetectedLanguage.HINDI -> "सुरक्षा कारणों से NEHA पेमेंट, OTP या लॉक-स्क्रीन बायपास अपने-आप नहीं करती। कृपया यह काम स्वयं करें।"
                DetectedLanguage.HINGLISH -> "Safety ke liye NEHA payments, OTP, ya lock screen bypass automatically nahi karti. Please ise khud confirm karein."
                DetectedLanguage.ENGLISH -> "For your security, NEHA never performs payments, purchases, or bypasses OTP or lock-screen protections."
            }
            return NovaBrainResponse(
                replyText = reply,
                detectedLanguage = detectedLanguage,
                actions = listOf(
                    PlannedAction(
                        id = UUID.randomUUID().toString(),
                        type = NovaActionType.UNSUPPORTED_SYSTEM_CHANGE,
                        title = "Security Restricted Action",
                        target = stripped,
                        isSensitive = true,
                        sensitivityReason = "Protected Android security or financial confirmation cannot be bypassed."
                    )
                ),
                usedOfflineFallback = true,
                modelUsed = "Offline Rule Engine"
            )
        }

        // 1b. Telecom Call commands
        planCallCommand(stripped, lower, detectedLanguage)?.let { return it }

        // 1c. Volume & Ringer commands
        planVolumeCommand(lower, detectedLanguage)?.let { return it }

        // 1d. Flashlight commands (English, Hinglish & Devanagari)
        if (lower.contains("flashlight") || lower.contains("torch") || lower.contains("टॉर्च") || lower.contains("फ्लैशलाइट") || lower.contains("फ़्लैशलाइट")) {
            val turnOff = lower.contains("off") || lower.contains("band") || lower.contains("बंद")
            actions += PlannedAction(
                id = UUID.randomUUID().toString(),
                type = NovaActionType.TOGGLE_FLASHLIGHT,
                title = if (turnOff) "Turn Flashlight OFF" else "Turn Flashlight ON",
                query = if (turnOff) "off" else "on"
            )
            val reply = if (turnOff) "Flashlight band kar rahi hoon." else "Flashlight on kar rahi hoon."
            return NovaBrainResponse(reply, detectedLanguage, actions, usedOfflineFallback = true, modelUsed = "Offline Rule Engine")
        }

        // 1e. Notification reading
        if (lower.contains("notification") && (lower.contains("padho") || lower.contains("read") || lower.contains("batao") || lower.contains("show") || lower.contains("aaj ke"))) {
            actions += PlannedAction(
                id = UUID.randomUUID().toString(),
                type = NovaActionType.READ_NOTIFICATIONS,
                title = "Read Recent Notifications"
            )
            return NovaBrainResponse("Recent notifications check kar rahi hoon.", detectedLanguage, actions, usedOfflineFallback = true, modelUsed = "Offline Rule Engine")
        }

        // 1f. Accessibility navigation / scroll / type
        planAccessibilityCommand(stripped, lower, detectedLanguage)?.let { return it }

        // 2. Follow-up context: "Ab search karo music" when YouTube was just opened
        val isSearchIntent = listOf("search karo", "search ", "khojo", "dhoondho", "dhundo").any { it in lower }
        if (isSearchIntent && (lower.contains("youtube") || lastContextApp.equals("YouTube", ignoreCase = true))) {
            val query = extractSearchQuery(stripped)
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
            val query = extractSearchQuery(stripped)
            if (query.isNotBlank() && query.lowercase(Locale.ROOT) != lower) {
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
                val title = cleanReminderTitle(stripped)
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
            val noteBody = stripped.replace(Regex("(?i)(save a note|save note|note likho|note save karo|note:)"), "").trim()
                .ifBlank { stripped }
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

        // 11. Open installed app ("YouTube kholo", "Open WhatsApp", "यूट्यूब खोलो")
        val appName = extractAppToOpen(stripped)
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
        val cleaned = stripWakePrefix(raw)
            .replace(Regex("[.?!,।]+$"), "")
            .replace(Regex("(?i)^(please|plz|mera|meri|mere)\\s+"), "")
            .replace(Regex("(?i)\\s+(please|plz|app)$"), "")
            .trim()

        val patterns = listOf(
            Regex("(?i)^(?:open|launch|start)\\s+(?:the\\s+)?([\\p{L}\\p{M}0-9 ._+]+)$"),
            Regex("(?i)^([\\p{L}\\p{M}0-9 ._+]+?)\\s+(?:kholo|khol\\s+do|khol|open\\s+karo|chalu\\s+karo|खोलो|खोल\\s+दो|चालू\\s+करो)$")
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

    fun stripWakePrefix(raw: String): String {
        return raw
            .replace(Regex("(?i)^(hey\\s+alexa|alexa|hey\\s+neha|hey\\s+nya|henya|hanya|neha|hey\\s+nova|nova|हे\\s+एलेक्सा|एलेक्सा|हे\\s+नेहा|है\\s+नेहा|हेन्या|नेहा)[,\\s:।]+"), "")
            .trim()
    }

    private fun planCallCommand(raw: String, lower: String, lang: DetectedLanguage): NovaBrainResponse? {
        when {
            listOf("call uthao", "answer call", "pick up call", "phone uthao").any { it in lower } ->
                return NovaBrainResponse(
                    "Incoming call uthane ki koshish kar rahi hoon.",
                    lang,
                    listOf(PlannedAction(UUID.randomUUID().toString(), NovaActionType.ANSWER_CALL, "Answer Incoming Call")),
                    usedOfflineFallback = true,
                    modelUsed = "Offline Rule Engine",
                )
            listOf("call reject", "reject call", "call decline").any { it in lower } ->
                return NovaBrainResponse(
                    "Incoming call reject kar rahi hoon.",
                    lang,
                    listOf(PlannedAction(UUID.randomUUID().toString(), NovaActionType.REJECT_CALL, "Reject Incoming Call")),
                    usedOfflineFallback = true,
                    modelUsed = "Offline Rule Engine",
                )
            listOf("call kaat", "end call", "hang up", "disconnect call", "phone kaat").any { it in lower } ->
                return NovaBrainResponse(
                    "Call disconnect kar rahi hoon.",
                    lang,
                    listOf(PlannedAction(UUID.randomUUID().toString(), NovaActionType.END_CALL, "End Active Call")),
                    usedOfflineFallback = true,
                    modelUsed = "Offline Rule Engine",
                )
            lower.contains("speaker on") || lower.contains("loudspeaker on") ->
                return NovaBrainResponse(
                    "Speaker on kar rahi hoon.",
                    lang,
                    listOf(PlannedAction(UUID.randomUUID().toString(), NovaActionType.CALL_SPEAKER, "Turn Speaker ON", query = "on")),
                    usedOfflineFallback = true,
                    modelUsed = "Offline Rule Engine",
                )
            lower.contains("speaker off") || lower.contains("loudspeaker off") ->
                return NovaBrainResponse(
                    "Speaker off kar rahi hoon.",
                    lang,
                    listOf(PlannedAction(UUID.randomUUID().toString(), NovaActionType.CALL_SPEAKER, "Turn Speaker OFF", query = "off")),
                    usedOfflineFallback = true,
                    modelUsed = "Offline Rule Engine",
                )
            lower.contains("unmute") ->
                return NovaBrainResponse(
                    "Mic unmute kar rahi hoon.",
                    lang,
                    listOf(PlannedAction(UUID.randomUUID().toString(), NovaActionType.CALL_MUTE, "Unmute Call Mic", query = "off")),
                    usedOfflineFallback = true,
                    modelUsed = "Offline Rule Engine",
                )
            lower.contains("mute kar") || lower == "mute" ->
                return NovaBrainResponse(
                    "Mic mute kar rahi hoon.",
                    lang,
                    listOf(PlannedAction(UUID.randomUUID().toString(), NovaActionType.CALL_MUTE, "Mute Call Mic", query = "on")),
                    usedOfflineFallback = true,
                    modelUsed = "Offline Rule Engine",
                )
            lower.contains("hold call") || lower.contains("call hold") ->
                return NovaBrainResponse(
                    "Call hold toggle kar rahi hoon.",
                    lang,
                    listOf(PlannedAction(UUID.randomUUID().toString(), NovaActionType.CALL_HOLD, "Toggle Call Hold")),
                    usedOfflineFallback = true,
                    modelUsed = "Offline Rule Engine",
                )
        }

        val cleanedRaw = raw.trim().replace(Regex("[.?!,।]+$"), "").trim()
        val hindiCallMatch = Regex("(?i)^(.+?)\\s+ko\\s+(?:call|phone)\\s+(?:lagao|karo|laga\\s+do|kar\\s+do)$").find(cleanedRaw)
        val engCallMatch = Regex("(?i)^call\\s+(.+)$").find(cleanedRaw)
        val target = (hindiCallMatch?.groupValues?.get(1) ?: engCallMatch?.groupValues?.get(1))?.trim()?.trim('.', ',', '!', '?').orEmpty()
        if (target.isNotBlank() && !lower.contains("history") && !lower.contains("log") && !lower.contains("volume")) {
            return NovaBrainResponse(
                "Please confirm before I call $target.",
                lang,
                listOf(
                    PlannedAction(
                        id = UUID.randomUUID().toString(),
                        type = NovaActionType.CALL_CONTACT,
                        title = "Call $target",
                        target = target,
                        isSensitive = true,
                        sensitivityReason = "Placing a phone call to $target requires your confirmation.",
                    )
                ),
                usedOfflineFallback = true,
                modelUsed = "Offline Rule Engine",
            )
        }
        return null
    }

    fun planVolumeCommand(lower: String, lang: DetectedLanguage): NovaBrainResponse? {
        if (listOf("phone silent", "silent mode", "silent kar").any { it in lower }) {
            return NovaBrainResponse(
                "Phone silent karne ki koshish kar rahi hoon.",
                lang,
                listOf(PlannedAction(UUID.randomUUID().toString(), NovaActionType.SET_RINGER_MODE, "Set Silent Mode", target = "silent")),
                usedOfflineFallback = true,
                modelUsed = "Offline Rule Engine",
            )
        }
        if (listOf("vibrate mode", "vibrate kar").any { it in lower }) {
            return NovaBrainResponse(
                "Vibrate mode set kar rahi hoon.",
                lang,
                listOf(PlannedAction(UUID.randomUUID().toString(), NovaActionType.SET_RINGER_MODE, "Set Vibrate Mode", target = "vibrate")),
                usedOfflineFallback = true,
                modelUsed = "Offline Rule Engine",
            )
        }
        if (listOf("normal mode", "ringer normal", "sound on", "unmute phone").any { it in lower }) {
            return NovaBrainResponse(
                "Ringer normal mode set kar rahi hoon.",
                lang,
                listOf(PlannedAction(UUID.randomUUID().toString(), NovaActionType.SET_RINGER_MODE, "Set Normal Ringer Mode", target = "normal")),
                usedOfflineFallback = true,
                modelUsed = "Offline Rule Engine",
            )
        }
        if (!lower.contains("volume") && !lower.contains("awaaz") && !lower.contains("awaz")) return null

        val stream = when {
            lower.contains("ring") -> "ring"
            lower.contains("alarm") -> "alarm"
            lower.contains("call") -> "call"
            lower.contains("notif") -> "notification"
            else -> "media"
        }

        if (lower.contains("full") || lower.contains("max") || lower.contains("100")) {
            return NovaBrainResponse(
                "$stream volume 100% kar rahi hoon.",
                lang,
                listOf(PlannedAction(UUID.randomUUID().toString(), NovaActionType.SET_VOLUME, "Set $stream volume to 100%", target = stream, hour = 100)),
                usedOfflineFallback = true,
                modelUsed = "Offline Rule Engine",
            )
        }
        val pctMatch = Regex("(\\d{1,3})\\s*(?:%|percent)?").find(lower)
        if (pctMatch != null) {
            val pct = pctMatch.groupValues[1].toIntOrNull()?.coerceIn(0, 100) ?: 50
            return NovaBrainResponse(
                "$stream volume $pct% set kar rahi hoon.",
                lang,
                listOf(PlannedAction(UUID.randomUUID().toString(), NovaActionType.SET_VOLUME, "Set $stream volume to $pct%", target = stream, hour = pct)),
                usedOfflineFallback = true,
                modelUsed = "Offline Rule Engine",
            )
        }
        if (listOf("badhao", "increase", "up", "tez", "zyada", "jyada").any { it in lower }) {
            return NovaBrainResponse(
                "$stream volume badha rahi hoon.",
                lang,
                listOf(PlannedAction(UUID.randomUUID().toString(), NovaActionType.VOLUME_UP, "Increase $stream volume", target = stream)),
                usedOfflineFallback = true,
                modelUsed = "Offline Rule Engine",
            )
        }
        if (listOf("kam", "decrease", "down", "low", "dheere").any { it in lower }) {
            return NovaBrainResponse(
                "$stream volume kam kar rahi hoon.",
                lang,
                listOf(PlannedAction(UUID.randomUUID().toString(), NovaActionType.VOLUME_DOWN, "Decrease $stream volume", target = stream)),
                usedOfflineFallback = true,
                modelUsed = "Offline Rule Engine",
            )
        }
        return null
    }

    private fun planAccessibilityCommand(raw: String, lower: String, lang: DetectedLanguage): NovaBrainResponse? {
        val clean = lower.trim().trim('.', '!', '?', '।')
        return when {
            clean.contains("neeche scroll") || clean.contains("scroll down") || clean.contains("niche scroll") ->
                NovaBrainResponse("Neeche scroll kar rahi hoon.", lang, listOf(PlannedAction(UUID.randomUUID().toString(), NovaActionType.SCROLL_SCREEN, "Scroll Down", target = "down")), usedOfflineFallback = true, modelUsed = "Offline Rule Engine")
            clean.contains("upar scroll") || clean.contains("scroll up") ->
                NovaBrainResponse("Upar scroll kar rahi hoon.", lang, listOf(PlannedAction(UUID.randomUUID().toString(), NovaActionType.SCROLL_SCREEN, "Scroll Up", target = "up")), usedOfflineFallback = true, modelUsed = "Offline Rule Engine")
            clean == "back" || clean.contains("back jao") || clean.contains("go back") || clean.contains("piche jao") ->
                NovaBrainResponse("Back ja rahi hoon.", lang, listOf(PlannedAction(UUID.randomUUID().toString(), NovaActionType.NAV_BACK, "Navigate Back")), usedOfflineFallback = true, modelUsed = "Offline Rule Engine")
            clean == "home" || clean.contains("home jao") || clean.contains("go home") || clean.contains("home screen") ->
                NovaBrainResponse("Home screen par ja rahi hoon.", lang, listOf(PlannedAction(UUID.randomUUID().toString(), NovaActionType.NAV_HOME, "Navigate Home")), usedOfflineFallback = true, modelUsed = "Offline Rule Engine")
            clean.contains("type karo") -> {
                val txt = raw.replace(Regex("(?i)(search\\s+mein|\\bmein\\b|type\\s+karo)"), "").trim()
                if (txt.isNotBlank()) NovaBrainResponse("\"$txt\" type kar rahi hoon.", lang, listOf(PlannedAction(UUID.randomUUID().toString(), NovaActionType.TYPE_TEXT, "Type text", target = "", query = txt)), usedOfflineFallback = true, modelUsed = "Offline Rule Engine") else null
            }
            else -> null
        }
    }

    private fun extractSearchQuery(raw: String): String {
        return stripWakePrefix(raw)
            .replace(Regex("(?i)open chrome[,\\s]*"), "")
            .replace(Regex("(?i)chrome mein\\s*"), "")
            .replace(Regex("(?i)youtube par\\s*"), "")
            .replace(Regex("(?i)youtube mein\\s*"), "")
            .replace(Regex("(?i)\\bab\\s+"), "")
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
        val relMinMatch = Regex("(\\d{1,3})\\s*(?:min|mins|minute|minutes|मिनट)\\b").find(lower)
        val relHrMatch = Regex("(\\d{1,2})\\s*(?:hr|hrs|hour|hours|ghante|ghanta|घंटे|घंटा)\\b").find(lower)
        if (relMinMatch != null && (lower.contains("baad") || lower.contains("after") || lower.contains("in ") || lower.contains("बाद"))) {
            cal.add(Calendar.MINUTE, relMinMatch.groupValues[1].toIntOrNull()?.coerceIn(1, 720) ?: 10)
            return cal.timeInMillis
        }
        if (relHrMatch != null && (lower.contains("baad") || lower.contains("after") || lower.contains("in ") || lower.contains("बाद"))) {
            cal.add(Calendar.HOUR_OF_DAY, relHrMatch.groupValues[1].toIntOrNull()?.coerceIn(1, 48) ?: 1)
            return cal.timeInMillis
        }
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
        val cleaned = stripWakePrefix(raw)
            .replace(Regex("(?i)(kal|aaj|tomorrow|today|subah|shaam|raat)"), "")
            .replace(Regex("(?i)\\d{1,2}(:\\d{2})?\\s*(am|pm|baje)?"), "")
            .replace(Regex("(?i)(mujhe|yaad dilana|yaad dila dena|remind me to|remind me|set a reminder for|set reminder|\\bki\\b)"), "")
            .replace(Regex("\\s+"), " ")
            .trim()
            .trim(',', '.', '?', '!')
        return cleaned.ifBlank { stripWakePrefix(raw).trim() }
    }
}
