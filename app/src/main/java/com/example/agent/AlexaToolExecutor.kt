package com.example.agent

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import com.example.automation.NovaAccessibilityService
import com.example.automation.ScreenVisionHelper
import com.example.browser.AgentBrowserController
import com.example.connectors.ExternalAiConnector
import com.example.connectors.GitHubConnector
import com.example.connectors.SupabaseConnector
import com.example.connectors.UniversalHttpConnector
import com.example.data.local.ActionVerificationStatus
import com.example.data.local.AiModelTier
import com.example.data.local.MemoryCategory
import com.example.data.local.MemoryEntity
import com.example.data.local.NovaDatabase
import com.example.data.local.RecurrenceType
import com.example.data.local.SecureKeyStore
import com.example.data.local.TaskLogEntity
import com.example.device.DeviceControlManager
import com.example.device.VolumeControlManager
import com.example.neha.NehaAssistantState
import com.example.neha.NehaConfirmOutcome
import com.example.neha.NehaSafetyGate
import com.example.neha.NehaSafetyRules
import com.example.notifications.NehaNotificationListenerService
import com.example.reminders.ReminderManager
import com.example.telecom.CallController
import com.example.telecom.ContactsHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.Calendar
import java.util.Locale

/**
 * Shared unified tool executor for Alexa v5.0.
 * Handles ALL phone, Accessibility+Vision+Paste, In-App Agentic Browser,
 * Supabase, OpenAI (ChatGPT), Anthropic (Claude), GitHub, Webhook, and memory tools
 * across BOTH Gemini Live voice and the autonomous Chat agent loop.
 */
class AlexaToolExecutor(
    private val context: Context,
    private val safetyGate: NehaSafetyGate,
    private val database: NovaDatabase = NovaDatabase.getInstance(context),
    private val keyStore: SecureKeyStore = SecureKeyStore(context),
    private val deviceControl: DeviceControlManager = DeviceControlManager(context),
    private val volumeControl: VolumeControlManager = VolumeControlManager(context),
    private val reminderManager: ReminderManager = ReminderManager(context, database.reminderDao(), database.noteDao()),
    private val onRequestEndConversation: (() -> Unit)? = null,
    private val aiCallModeProvider: () -> Boolean = { false },
    private val preferredModelProvider: () -> String = { AiModelTier.FLAGSHIP.modelId },
    private val availableModelsProvider: () -> List<String> = { emptyList() },
) {

    suspend fun execute(name: String, args: Map<String, Any?>): JSONObject {
        fun argStr(k: String): String = args[k]?.toString()?.trim().orEmpty()
        fun argInt(k: String, default: Int = 0): Int = when (val v = args[k]) {
            is Number -> v.toInt()
            is String -> v.toIntOrNull() ?: default
            else -> default
        }
        fun argFloat(k: String, default: Float = 0f): Float = when (val v = args[k]) {
            is Number -> v.toFloat()
            is String -> v.toFloatOrNull() ?: default
            else -> default
        }
        fun argBool(k: String, default: Boolean = false): Boolean = when (val v = args[k]) {
            is Boolean -> v
            is String -> v.equals("true", true) || v == "1"
            else -> default
        }

        return try {
            when (name) {
                // ───── Core Device, Apps & Settings ─────
                "open_app" -> {
                    val requested = argStr("app_name")
                    val res = deviceControl.launchAppByName(requested)
                    val a11y = NovaAccessibilityService.instance
                    val finalMsg = if (res.status == ActionVerificationStatus.ATTEMPTED && a11y != null) {
                        delay(700L)
                        val fgPkg = a11y.foregroundPackage().orEmpty()
                        val matched = deviceControl.findMatchingApp(requested)
                        if (matched != null && fgPkg == matched.packageName) {
                            "Verified: ${matched.label} is now open."
                        } else if (fgPkg == context.packageName || fgPkg.isBlank()) {
                            "${res.message} If blocked from background, enable Vivo background pop-up permission."
                        } else {
                            res.message
                        }
                    } else res.message
                    logTask("Open $requested", "OPEN_APP", res.status.name, finalMsg)
                    jsonResult(res.status.name, finalMsg)
                }

                "youtube_search" -> {
                    val q = argStr("query")
                    val res = deviceControl.openYouTubeSearch(q)
                    logTask("YouTube search $q", "YOUTUBE_SEARCH", res.status.name, res.message)
                    jsonResult(res.status.name, res.message)
                }

                "web_search" -> {
                    val q = argStr("query")
                    val res = deviceControl.openWebSearch(q)
                    logTask("Web search $q", "WEB_SEARCH", res.status.name, res.message)
                    jsonResult(res.status.name, res.message)
                }

                "open_url" -> {
                    val url = argStr("url")
                    val res = deviceControl.openUrl(url)
                    logTask("Open URL $url", "OPEN_URL", res.status.name, res.message)
                    jsonResult(res.status.name, res.message)
                }

                "open_settings" -> {
                    val res = deviceControl.openSettingsPage(argStr("section"))
                    logTask("Settings ${argStr("section")}", "OPEN_SETTINGS", res.status.name, res.message)
                    jsonResult(res.status.name, res.message)
                }

                "set_volume" -> {
                    val stream = volumeControl.parseStream(argStr("stream"))
                    val res = volumeControl.setVolumePercent(stream, argInt("percent", 50))
                    logTask("Set ${stream.label} volume", "SET_VOLUME", res.status.name, res.message)
                    jsonResult(res.status.name, res.message)
                }

                "adjust_volume" -> {
                    val stream = volumeControl.parseStream(argStr("stream"))
                    val up = !argStr("direction").equals("down", ignoreCase = true)
                    val res = volumeControl.adjustVolume(stream, up)
                    logTask("${stream.label} volume ${if (up) "up" else "down"}", "ADJUST_VOLUME", res.status.name, res.message)
                    jsonResult(res.status.name, res.message)
                }

                "set_ringer_mode" -> {
                    val res = volumeControl.setRingerMode(argStr("mode"))
                    logTask("Ringer mode", "RINGER", res.status.name, res.message)
                    jsonResult(res.status.name, res.message)
                }

                "toggle_flashlight" -> {
                    val res = volumeControl.setFlashlight(argBool("enabled", true))
                    logTask("Flashlight", "FLASHLIGHT", res.status.name, res.message)
                    jsonResult(res.status.name, res.message)
                }

                "get_device_info" -> {
                    val t = deviceControl.getDeviceTelemetry()
                    val call = CallController.callState.value
                    val fg = NovaAccessibilityService.instance?.foregroundPackage() ?: "unknown"
                    val summary = String.format(
                        Locale.US,
                        "%s %s | %s | Battery: %d%% (%s) | Storage: %.1f/%.1f GB free | Network: %s | %s | Foreground: %s | Call: %s",
                        t.manufacturer, t.deviceModel, t.androidVersion, t.batteryPercent,
                        if (t.isCharging) "charging" else "battery",
                        t.availableStorageGb, t.totalStorageGb, t.networkStatus,
                        volumeControl.getAudioSummary(), fg, call.phase.label,
                    )
                    jsonResult("ok", summary)
                }

                // ───── Telecom Calling ─────
                "call_contact" -> {
                    val recipient = argStr("recipient")
                    val matches = ContactsHelper.searchContacts(context, recipient)
                    when {
                        matches.isEmpty() -> jsonResult("error", "No contact/number found for '$recipient'.")
                        matches.size > 1 -> jsonResult(
                            "ambiguous",
                            "Multiple contacts matched '$recipient': ${matches.joinToString("; ") { "${it.displayName} (${it.label}: ${it.phoneNumber})" }}. Ask which one."
                        )
                        else -> {
                            val target = matches.first()
                            safetyGate.request(
                                title = "Call ${target.displayName}",
                                description = "Place a phone call to ${target.displayName} (${target.phoneNumber}).",
                                riskType = "call",
                            ) {
                                val r = CallController.placeCallNumber(context, target.phoneNumber, target.displayName)
                                logTask("Call ${target.displayName}", "CALL", r.status.name, r.message)
                                r.message
                            }
                            JSONObject()
                                .put("status", "confirmation_required")
                                .put("instruction", "Ask the user briefly: '${target.displayName} ko call laga doon?' Call confirm_pending_action after yes.")
                        }
                    }
                }

                "answer_call" -> {
                    val res = CallController.answerCall(context)
                    logTask("Answer Call", "ANSWER_CALL", res.status.name, res.message)
                    jsonResult(res.status.name, res.message)
                }

                "reject_call" -> {
                    val res = CallController.rejectOrEndCall(context, preferReject = true)
                    logTask("Reject Call", "REJECT_CALL", res.status.name, res.message)
                    jsonResult(res.status.name, res.message)
                }

                "end_call" -> {
                    if (aiCallModeProvider()) {
                        val res = CallController.rejectOrEndCall(context, preferReject = false)
                        logTask("End Call", "END_CALL", res.status.name, res.message)
                        jsonResult("ok", "Call ending after closing line.")
                    } else {
                        val res = CallController.rejectOrEndCall(context, preferReject = false)
                        logTask("End Call", "END_CALL", res.status.name, res.message)
                        jsonResult(res.status.name, res.message)
                    }
                }

                "set_call_speaker" -> {
                    val res = CallController.setSpeaker(context, argBool("enabled", true))
                    jsonResult(res.status.name, res.message)
                }

                "set_call_mute" -> {
                    val res = CallController.setMuted(context, argBool("muted", true))
                    jsonResult(res.status.name, res.message)
                }

                "toggle_call_hold" -> {
                    val res = CallController.toggleHold()
                    jsonResult(res.status.name, res.message)
                }

                // ───── Layer B: Accessibility + Vision + Gestures + Paste ─────
                "read_screen" -> {
                    val a11y = NovaAccessibilityService.instance
                        ?: return jsonResult("permission_required", "Alexa Phone Control Accessibility Service is OFF. Ask user to enable it in Permissions.")
                    jsonResult("ok", a11y.describeInteractiveScreen())
                }

                "capture_screen_vision" -> {
                    val a11y = NovaAccessibilityService.instance
                        ?: return jsonResult("permission_required", "Enable Alexa Phone Control Accessibility Service (Android 11+) for screen vision.")
                    val goal = argStr("goal").ifBlank { "Describe everything visible on screen and locate key buttons or inputs." }
                    val bmp = a11y.takeScreenBitmap()
                        ?: return jsonResult("error", "Could not capture screen (Android 11+ required, or app uses FLAG_SECURE like banking/UPI/password screens).")
                    val (sw, sh) = a11y.screenSizePx()
                    val v = ScreenVisionHelper.analyzeAndLocate(
                        context = context,
                        bitmap = bmp,
                        goal = goal,
                        screenWidthPx = sw,
                        screenHeightPx = sh,
                        preferredModel = preferredModelProvider(),
                        availableModels = availableModelsProvider(),
                    )
                    bmp.recycle()
                    JSONObject().apply {
                        put("status", if (v.ok) "ok" else "error")
                        put("description", v.description)
                        if (v.targetXPx != null && v.targetYPx != null) {
                            put("target_x", v.targetXPx.toInt())
                            put("target_y", v.targetYPx.toInt())
                        }
                        if (v.blockedReason.isNotBlank()) put("blocked_reason", v.blockedReason)
                    }
                }

                "tap_element" -> {
                    val label = argStr("text")
                    val a11y = NovaAccessibilityService.instance
                        ?: return jsonResult("permission_required", "Enable Alexa Phone Control Accessibility Service first.")
                    if (NehaSafetyRules.isRiskyUiLabel(label) && !isSafePromptSend(label, a11y.foregroundPackage().orEmpty())) {
                        safetyGate.request("Tap \"$label\"", "Confirm tapping sensitive UI element \"$label\".", "risky_tap") {
                            val ok = a11y.clickElementByText(label)
                            if (ok) "Tapped \"$label\"." else "Could not tap \"$label\"."
                        }
                        jsonResult("confirmation_required", "Ask user briefly to confirm tapping \"$label\".")
                    } else {
                        val ok = a11y.clickElementByText(label)
                        jsonResult(if (ok) "ok" else "error", if (ok) "Tapped \"$label\"." else "Element \"$label\" not found. Try capture_screen_vision + tap_xy.")
                    }
                }

                "tap_xy" -> {
                    val a11y = NovaAccessibilityService.instance
                        ?: return jsonResult("permission_required", "Enable Alexa Phone Control Accessibility Service first.")
                    val x = argFloat("x", -1f)
                    val y = argFloat("y", -1f)
                    val ok = if (x >= 0f && y >= 0f) a11y.tapAt(x, y) else false
                    delay(350L)
                    jsonResult(if (ok) "ok" else "error", if (ok) "Tapped at (${x.toInt()}, ${y.toInt()})." else "Tap failed.")
                }

                "long_press_element" -> {
                    val a11y = NovaAccessibilityService.instance
                        ?: return jsonResult("permission_required", "Enable Alexa Phone Control Accessibility Service first.")
                    val ok = a11y.longPressElementByText(argStr("text"))
                    jsonResult(if (ok) "ok" else "error", if (ok) "Long-pressed element." else "Element not found.")
                }

                "long_press_xy" -> {
                    val a11y = NovaAccessibilityService.instance
                        ?: return jsonResult("permission_required", "Enable Alexa Phone Control Accessibility Service first.")
                    val ok = a11y.longPressAt(argFloat("x"), argFloat("y"))
                    jsonResult(if (ok) "ok" else "error", if (ok) "Long-pressed coordinates." else "Long press failed.")
                }

                "swipe_xy" -> {
                    val a11y = NovaAccessibilityService.instance
                        ?: return jsonResult("permission_required", "Enable Alexa Phone Control Accessibility Service first.")
                    val ok = a11y.swipeCoords(argFloat("x1"), argFloat("y1"), argFloat("x2"), argFloat("y2"), argInt("duration_ms", 320).toLong())
                    jsonResult(if (ok) "ok" else "error", if (ok) "Swiped screen." else "Swipe failed.")
                }

                "scroll_screen" -> {
                    val a11y = NovaAccessibilityService.instance
                        ?: return jsonResult("permission_required", "Enable Alexa Phone Control Accessibility Service first.")
                    val dir = argStr("direction")
                    val ok = a11y.scroll(dir)
                    delay(350L)
                    jsonResult(if (ok) "ok" else "error", if (ok) "Scrolled $dir." else "Scroll $dir failed.")
                }

                "type_text" -> {
                    val a11y = NovaAccessibilityService.instance
                        ?: return jsonResult("permission_required", "Enable Alexa Phone Control Accessibility Service first.")
                    val text = argStr("text")
                    val hint = argStr("target_hint").ifBlank { null }
                    val submit = argBool("submit", false)
                    val ok = a11y.typeText(text, hint, submit)
                    delay(if (submit) 600L else 200L)
                    jsonResult(
                        if (ok) "ok" else "error",
                        if (ok) "Entered text${if (submit) " and pressed Enter" else ""}." else "No editable field found. Try tapping the input first or use browser_* tools."
                    )
                }

                "press_enter" -> {
                    val a11y = NovaAccessibilityService.instance
                        ?: return jsonResult("permission_required", "Enable Alexa Phone Control Accessibility Service first.")
                    val ok = a11y.pressImeEnter()
                    delay(450L)
                    jsonResult(if (ok) "ok" else "error", if (ok) "Pressed Enter/Submit." else "Could not trigger IME Enter.")
                }

                "copy_clipboard" -> {
                    val text = argStr("text")
                    val ok = withContext(Dispatchers.Main) {
                        runCatching {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return@withContext false
                            cm.setPrimaryClip(ClipData.newPlainText("Alexa", text))
                            true
                        }.getOrDefault(false)
                    }
                    jsonResult(if (ok) "ok" else "error", if (ok) "Copied to clipboard." else "Clipboard copy failed.")
                }

                "read_clipboard" -> {
                    val text = withContext(Dispatchers.Main) {
                        runCatching {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return@withContext ""
                            cm.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
                        }.getOrDefault("")
                    }
                    jsonResult("ok", text.ifBlank { "(Clipboard is empty or restricted by Android background focus)" }.take(2000))
                }

                "wait_ms" -> {
                    val ms = argInt("ms", 1500).coerceIn(200, 10_000).toLong()
                    delay(ms)
                    jsonResult("ok", "Waited ${ms}ms.")
                }

                "navigate_global" -> {
                    val a11y = NovaAccessibilityService.instance
                        ?: return jsonResult("permission_required", "Enable Alexa Phone Control Accessibility Service first.")
                    val action = argStr("action")
                    val ok = a11y.performGlobal(action)
                    jsonResult(if (ok) "ok" else "error", if (ok) "Navigated: $action." else "Navigation failed: $action.")
                }

                // ───── Layer A: In-App Agentic Browser (DOM + JS + Vision) ─────
                "browser_open" -> {
                    val url = argStr("url")
                    val desktop = if (args.containsKey("desktop_mode")) argBool("desktop_mode") else null
                    val out = AgentBrowserController.openUrl(context, url, desktopMode = desktop, openUi = true)
                    logTask("Browser open $url", "BROWSER_OPEN", "COMPLETED", out.take(180))
                    jsonResult("ok", out)
                }

                "browser_read" -> {
                    jsonResult("ok", AgentBrowserController.readDom(context))
                }

                "browser_click" -> {
                    val res = AgentBrowserController.clickElement(context, argInt("element_id"))
                    jsonResult(if (res.startsWith("ERR")) "error" else "ok", res)
                }

                "browser_type" -> {
                    val res = AgentBrowserController.typeIntoElement(
                        context = context,
                        elementId = argInt("element_id"),
                        text = argStr("text"),
                        submit = argBool("submit", false),
                    )
                    jsonResult(if (res.startsWith("ERR")) "error" else "ok", res)
                }

                "browser_press_key" -> {
                    val res = AgentBrowserController.pressKey(context, argStr("key").ifBlank { "Enter" })
                    jsonResult("ok", res)
                }

                "browser_scroll" -> {
                    val res = AgentBrowserController.scroll(context, argStr("direction").ifBlank { "down" })
                    jsonResult("ok", res)
                }

                "browser_back" -> {
                    AgentBrowserController.goBack()
                    delay(450L)
                    jsonResult("ok", AgentBrowserController.readDom(context))
                }

                "browser_desktop_mode" -> {
                    val res = AgentBrowserController.setDesktopMode(context, argBool("enabled", true))
                    jsonResult("ok", res)
                }

                "browser_eval_js" -> {
                    val res = AgentBrowserController.evalSafeJs(context, argStr("script"))
                    jsonResult(if (res.startsWith("ERR")) "error" else "ok", res)
                }

                "browser_vision" -> {
                    val bmp = AgentBrowserController.captureBitmap(context)
                        ?: return jsonResult("error", "Browser screenshot unavailable.")
                    val v = ScreenVisionHelper.analyzeAndLocate(
                        context = context,
                        bitmap = bmp,
                        goal = argStr("goal").ifBlank { "Describe the webpage state and interactive controls." },
                        screenWidthPx = bmp.width,
                        screenHeightPx = bmp.height,
                        preferredModel = preferredModelProvider(),
                        availableModels = availableModelsProvider(),
                    )
                    bmp.recycle()
                    jsonResult(if (v.ok) "ok" else "error", v.description)
                }

                // ───── Layer C: Direct Connectors (Supabase, ChatGPT, Claude, GitHub, Webhooks) ─────
                "supabase_list_tables" -> {
                    val r = SupabaseConnector.listTables(keyStore)
                    jsonResult(if (r.ok) "ok" else "error", "${r.summary}\n${r.data}".trim())
                }

                "supabase_select" -> {
                    val r = SupabaseConnector.selectRows(
                        keyStore = keyStore,
                        table = argStr("table"),
                        columns = argStr("columns").ifBlank { "*" },
                        filterQuery = argStr("filter"),
                        limit = argInt("limit", 25),
                    )
                    jsonResult(if (r.ok) "ok" else "error", "${r.summary}\n${r.data}".trim())
                }

                "supabase_insert" -> {
                    val r = SupabaseConnector.insertRow(keyStore, argStr("table"), argStr("row_json"))
                    logTask("Supabase insert ${argStr("table")}", "SUPABASE_INSERT", if (r.ok) "COMPLETED" else "FAILED", r.summary)
                    jsonResult(if (r.ok) "ok" else "error", "${r.summary}\n${r.data}".trim())
                }

                "supabase_update" -> {
                    val r = SupabaseConnector.updateRows(keyStore, argStr("table"), argStr("filter"), argStr("patch_json"))
                    logTask("Supabase update ${argStr("table")}", "SUPABASE_UPDATE", if (r.ok) "COMPLETED" else "FAILED", r.summary)
                    jsonResult(if (r.ok) "ok" else "error", "${r.summary}\n${r.data}".trim())
                }

                "supabase_delete" -> {
                    val table = argStr("table")
                    val filter = argStr("filter")
                    safetyGate.request(
                        title = "Delete rows in Supabase '$table'",
                        description = "Filter: $filter",
                        riskType = "delete",
                    ) {
                        val r = SupabaseConnector.deleteRows(keyStore, table, filter)
                        logTask("Supabase delete $table", "SUPABASE_DELETE", if (r.ok) "COMPLETED" else "FAILED", r.summary)
                        "${r.summary}\n${r.data}".trim()
                    }
                    jsonResult("confirmation_required", "Ask user briefly: 'Supabase table $table se ye rows delete kar doon?' Call confirm_pending_action after yes.")
                }

                "supabase_sql" -> {
                    val sql = argStr("sql")
                    if (SupabaseConnector.isDestructiveSql(sql)) {
                        safetyGate.request(
                            title = "Run Destructive Supabase SQL",
                            description = sql.take(260),
                            riskType = "delete",
                        ) {
                            val r = SupabaseConnector.executeSql(keyStore, sql)
                            logTask("Supabase SQL", "SUPABASE_SQL", if (r.ok) "COMPLETED" else "FAILED", r.summary)
                            "${r.summary}\n${r.data}".trim()
                        }
                        jsonResult("confirmation_required", "This SQL modifies/deletes data or schema broadly. Ask user briefly to confirm before running.")
                    } else {
                        val r = SupabaseConnector.executeSql(keyStore, sql)
                        logTask("Supabase SQL", "SUPABASE_SQL", if (r.ok) "COMPLETED" else "FAILED", r.summary)
                        jsonResult(if (r.ok) "ok" else "error", "${r.summary}\n${r.data}".trim())
                    }
                }

                "ask_chatgpt" -> {
                    val r = ExternalAiConnector.askOpenAI(keyStore, argStr("prompt"), argStr("model"))
                    jsonResult(if (r.ok) "ok" else "error", if (r.ok) r.data else r.summary)
                }

                "ask_claude" -> {
                    val r = ExternalAiConnector.askClaude(keyStore, argStr("prompt"), argStr("model"))
                    jsonResult(if (r.ok) "ok" else "error", if (r.ok) r.data else r.summary)
                }

                "github_list_repos" -> {
                    val r = GitHubConnector.listRepos(keyStore, argInt("limit", 20))
                    jsonResult(if (r.ok) "ok" else "error", "${r.summary}\n${r.data}".trim())
                }

                "github_create_repo" -> {
                    val r = GitHubConnector.createRepo(keyStore, argStr("name"), argStr("description"), argBool("private", false))
                    logTask("GitHub create repo ${argStr("name")}", "GITHUB_REPO", if (r.ok) "COMPLETED" else "FAILED", r.summary)
                    jsonResult(if (r.ok) "ok" else "error", "${r.summary}\n${r.data}".trim())
                }

                "github_read_file" -> {
                    val r = GitHubConnector.readFile(keyStore, argStr("owner"), argStr("repo"), argStr("path"))
                    jsonResult(if (r.ok) "ok" else "error", "${r.summary}\n${r.data}".trim())
                }

                "github_upsert_file" -> {
                    val r = GitHubConnector.upsertFile(
                        keyStore = keyStore,
                        owner = argStr("owner"),
                        repo = argStr("repo"),
                        path = argStr("path"),
                        content = argStr("content"),
                        commitMessage = argStr("commit_message"),
                        branch = argStr("branch"),
                    )
                    logTask("GitHub commit ${argStr("path")}", "GITHUB_COMMIT", if (r.ok) "COMPLETED" else "FAILED", r.summary)
                    jsonResult(if (r.ok) "ok" else "error", "${r.summary}\n${r.data}".trim())
                }

                "github_create_issue" -> {
                    val r = GitHubConnector.createIssue(keyStore, argStr("owner"), argStr("repo"), argStr("title"), argStr("body"))
                    jsonResult(if (r.ok) "ok" else "error", "${r.summary}\n${r.data}".trim())
                }

                "call_webhook" -> {
                    val r = UniversalHttpConnector.callWebhook(keyStore, argStr("event"), argStr("payload_json"), argStr("url"))
                    jsonResult(if (r.ok) "ok" else "error", "${r.summary}\n${r.data}".trim())
                }

                // ───── Notifications, Reminders, Notes, Memory, Safety ─────
                "read_notifications" -> jsonResult("ok", NehaNotificationListenerService.formatSummary())

                "open_notification" -> {
                    val ok = NehaNotificationListenerService.openNotificationByQuery(context, argStr("query"))
                    jsonResult(if (ok) "ok" else "error", if (ok) "Opened notification." else "Matching notification not found or access disabled.")
                }

                "draft_message" -> {
                    val recipient = argStr("recipient")
                    val message = argStr("message")
                    safetyGate.request(
                        title = "Message to $recipient",
                        description = "\"$message\"",
                        riskType = "message",
                    ) {
                        deviceControl.openDraftMessage(recipient, message).message
                    }
                    jsonResult("confirmation_required", "Ask user briefly to confirm sending/drafting this message to $recipient.")
                }

                "create_reminder" -> {
                    val title = argStr("title")
                    val hour = argInt("hour", -1)
                    val minute = argInt("minute", 0)
                    val dayOffset = argInt("day_offset", 0).coerceIn(0, 365)
                    val recHint = argStr("recurrence").lowercase(Locale.ROOT)
                    val recurrence = when {
                        recHint.contains("daily") -> RecurrenceType.DAILY
                        recHint.contains("weekly") -> RecurrenceType.WEEKLY
                        else -> RecurrenceType.ONCE
                    }
                    val cal = Calendar.getInstance()
                    if (dayOffset > 0) cal.add(Calendar.DAY_OF_YEAR, dayOffset)
                    if (hour in 0..23) {
                        cal.set(Calendar.HOUR_OF_DAY, hour)
                        cal.set(Calendar.MINUTE, minute.coerceIn(0, 59))
                        cal.set(Calendar.SECOND, 0)
                        if (cal.timeInMillis <= System.currentTimeMillis()) cal.add(Calendar.DAY_OF_YEAR, 1)
                    } else if (dayOffset == 0) {
                        cal.add(Calendar.HOUR_OF_DAY, 1)
                    }
                    val res = reminderManager.createReminder(title, "", cal.timeInMillis, recurrence)
                    logTask("Reminder: $title", "CREATE_REMINDER", res.status.name, res.message)
                    jsonResult(res.status.name, res.message)
                }

                "list_reminders" -> {
                    val list = reminderManager.remindersFlow.first().filter { !it.isCompleted }
                    val summary = if (list.isEmpty()) "No active reminders saved."
                    else list.take(8).joinToString("; ") { "${it.title} (${ReminderManager.formatTime(it.triggerAtMillis)})" }
                    jsonResult("ok", summary)
                }

                "save_note" -> {
                    val body = argStr("body").ifBlank { argStr("title") }
                    val title = argStr("title").ifBlank { body.take(36) }
                    if (body.isBlank()) jsonResult("error", "Note content cannot be empty.")
                    else {
                        reminderManager.saveNote(title, body)
                        logTask("Save note $title", "SAVE_NOTE", ActionVerificationStatus.COMPLETED.name, "Saved locally.")
                        jsonResult("ok", "Saved note \"$title\" locally.")
                    }
                }

                "save_memory" -> {
                    val title = argStr("title").ifBlank { "Preference" }
                    val content = argStr("content")
                    if (content.isBlank()) jsonResult("error", "Memory content cannot be empty.")
                    else {
                        database.memoryDao().insert(
                            MemoryEntity(category = MemoryCategory.PREFERENCE.name, title = title, content = content)
                        )
                        jsonResult("ok", "Saved \"$title\" to personal memory.")
                    }
                }

                "clear_memory" -> {
                    safetyGate.request(
                        title = "Clear All Personal Memory",
                        description = "Permanently erase all saved personal memories.",
                        riskType = "delete",
                    ) {
                        database.memoryDao().clearAll()
                        "All personal memories cleared."
                    }
                    jsonResult("confirmation_required", "Ask user briefly to confirm erasing all saved memories.")
                }

                "set_alarm" -> {
                    val res = deviceControl.setSystemAlarm(argInt("hour", 7), argInt("minute", 0), argStr("label").ifBlank { "Alexa Alarm" })
                    jsonResult(res.status.name, res.message)
                }

                "confirm_pending_action" -> {
                    when (val outcome = safetyGate.confirmFromModelTool()) {
                        is NehaConfirmOutcome.Executed -> jsonResult("ok", outcome.result)
                        is NehaConfirmOutcome.WaitingForUser -> jsonResult(
                            "confirmation_required",
                            "User hasn't confirmed '${outcome.title}' yet. Ask briefly or tell them to tap Confirm."
                        )
                        is NehaConfirmOutcome.NoPending -> jsonResult("error", "No pending confirmation.")
                        is NehaConfirmOutcome.Expired -> jsonResult("error", "Confirmation expired; ask again.")
                        is NehaConfirmOutcome.Failed -> jsonResult("error", outcome.error)
                    }
                }

                "cancel_pending_action" -> {
                    val c = safetyGate.cancel()
                    jsonResult("ok", if (c != null) "Cancelled $c." else "Nothing pending.")
                }

                "end_conversation" -> {
                    onRequestEndConversation?.invoke()
                    jsonResult("ok", "Returning to offline standby.")
                }

                else -> jsonResult("error", "Unknown tool: $name")
            }
        } catch (e: Exception) {
            NehaAssistantState.log("Tool", "Error in $name: ${e.message}")
            jsonResult("error", e.message ?: "Tool execution failed")
        }
    }

    /** Allows tapping "Send" inside AI chat apps (ChatGPT/Claude/Gemini/Perplexity) without blocking, while protecting SMS/WhatsApp/Email/Payments. */
    private fun isSafePromptSend(label: String, fgPackage: String): Boolean {
        val lowLabel = label.lowercase(Locale.ROOT)
        val lowPkg = fgPackage.lowercase(Locale.ROOT)
        val isAiApp = lowPkg.contains("openai") || lowPkg.contains("chatgpt") ||
            lowPkg.contains("anthropic") || lowPkg.contains("claude") ||
            lowPkg.contains("bard") || lowPkg.contains("perplexity")
        return isAiApp && (lowLabel.contains("send") || lowLabel.contains("submit"))
    }

    private suspend fun logTask(command: String, type: String, status: String, detail: String) {
        runCatching {
            database.taskLogDao().insert(
                TaskLogEntity(command = command, stepsSummary = type, status = status, detail = detail)
            )
        }
    }

    private fun jsonResult(status: String, message: String): JSONObject = JSONObject()
        .put("status", status)
        .put("result", message)
}
