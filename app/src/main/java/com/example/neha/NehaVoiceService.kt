package com.example.neha

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.telephony.PhoneStateListener
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.ai.GeminiRestClient
import com.example.automation.NovaAccessibilityService
import com.example.data.local.ActionVerificationStatus
import com.example.data.local.ChatMessageEntity
import com.example.data.local.MemoryCategory
import com.example.data.local.MemoryEntity
import com.example.data.local.NovaDatabase
import com.example.data.local.NovaPreferences
import com.example.data.local.RecurrenceType
import com.example.data.local.SecureKeyStore
import com.example.data.local.SecureStorageManager
import com.example.data.local.TaskLogEntity
import com.example.device.ActivityLauncherHelper
import com.example.device.DeviceControlManager
import com.example.device.VolumeControlManager
import com.example.notifications.NehaNotificationListenerService
import com.example.reminders.ReminderManager
import com.example.telecom.CallController
import com.example.telecom.ContactsHelper
import com.example.telecom.NehaCallPhase
import kotlinx.coroutines.flow.first
import org.json.JSONObject
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Collections
import java.util.Date
import java.util.Locale
import kotlin.coroutines.coroutineContext

/**
 * THE SINGLE persistent microphone Foreground Service for Neha.
 * Owns:
 *  - Dual offline wake-word engine ("Hey Neha" and "Neha" in one stream)
 *  - Direct Gemini Live WebSocket session using user's Keystore-encrypted API key
 *  - Single AudioRecord / AudioTrack lifecycle (prevents duplicate mic listeners)
 *  - Call mic coordination (pauses wake mic during active calls; optional AI Call Conversation)
 *  - Safety confirmation gate for sensitive actions (calls, messages, deletes, risky taps)
 */
class NehaVoiceService : Service() {

    private val coroutineErrorHandler = CoroutineExceptionHandler { _, throwable ->
        NehaCrashLogger.recordNonFatal(this, "VoiceService", "Uncaught coroutine exception", throwable)
        if (!liveActive) {
            NehaAssistantState.updatePhase(
                NehaServicePhase.ATTENTION_REQUIRED,
                "Voice task error: ${throwable.message ?: throwable.javaClass.simpleName}",
            )
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + coroutineErrorHandler)

    private lateinit var storage: SecureStorageManager
    private lateinit var database: NovaDatabase
    private lateinit var deviceControl: DeviceControlManager
    private lateinit var volumeControl: VolumeControlManager
    private lateinit var reminderManager: ReminderManager
    private lateinit var audioEngine: NehaAudioEngine
    private lateinit var wakeWordClient: WakeWordRemoteClient
    private lateinit var safetyGate: NehaSafetyGate
    private lateinit var liveManager: GeminiLiveManager

    private var wakeLock: PowerManager.WakeLock? = null
    private var wakeJob: Job? = null
    private var liveMicJob: Job? = null
    private var preRollCaptureJob: Job? = null
    private var idleWatchJob: Job? = null
    private var callObserverJob: Job? = null
    private var autoAnswerJob: Job? = null
    private var aiCallMaxDurationJob: Job? = null

    private var telephonyManager: TelephonyManager? = null
    private var telephonyCallback: Any? = null
    @Suppress("DEPRECATION")
    private var legacyPhoneStateListener: PhoneStateListener? = null

    @Volatile
    private var autoAnsweredPendingLive = false

    @Volatile
    private var aiCallIsAutoAnswered = false

    @Volatile
    private var aiCallStartedAtMs = 0L

    @Volatile
    private var aiCallCallerName = ""

    @Volatile
    private var aiCallCallerNumber = ""

    @Volatile
    private var savedStreamVolumeBeforeAiCall: Pair<Int, Int>? = null

    private val aiCallTranscript: MutableList<Pair<String, String>> =
        Collections.synchronizedList(mutableListOf())

    @Volatile
    private var standbyEnabled = false

    @Volatile
    private var pausedByUser = false

    @Volatile
    private var pausedForCall = false

    @Volatile
    private var liveActive = false

    @Volatile
    private var aiCallMode = false

    @Volatile
    private var isMuted = false

    @Volatile
    private var lastActivityMs = 0L

    @Volatile
    private var currentPrefs: NovaPreferences = NovaPreferences()

    private var lastCallPhase: NehaCallPhase = NehaCallPhase.IDLE
    private var pendingWakePhrase: String? = null
    private var pendingInitialText: String? = null

    @Volatile
    private var lastLiveError: String? = null

    @Volatile
    private var serverInteractionInProgress = false

    @Volatile
    private var lastNotificationText: String? = null

    @Volatile
    private var lastNotificationPaused: Boolean? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()

        storage = SecureStorageManager(this)
        database = NovaDatabase.getInstance(this)
        deviceControl = DeviceControlManager(this)
        volumeControl = VolumeControlManager(this)
        reminderManager = ReminderManager(this, database.reminderDao(), database.noteDao())
        audioEngine = NehaAudioEngine(this)
        wakeWordClient = WakeWordRemoteClient(this) { reason, circuitTripped ->
            handleIsolatedKwsFailure(reason, circuitTripped)
        }
        safetyGate = NehaSafetyGate()

        liveManager = GeminiLiveManager(
            context = this,
            scope = scope,
            onSetupReady = ::onLiveSetupReady,
            onAudioOutput = ::onLiveAudioOutput,
            onInputTranscript = ::onLiveInputTranscript,
            onOutputTranscript = ::onLiveOutputTranscript,
            onInterrupted = ::onLiveInterrupted,
            onTurnComplete = ::onLiveTurnComplete,
            onInteractionStatus = { status ->
                serverInteractionInProgress = status.equals("IN_PROGRESS", ignoreCase = true)
                lastActivityMs = System.currentTimeMillis()
            },
            onExecuteTool = ::executeLiveTool,
            onError = { msg ->
                lastLiveError = msg
                NehaAssistantState.setError(msg)
                NehaAssistantState.updatePhase(NehaServicePhase.ATTENTION_REQUIRED, msg)
                updateNotification("Attention: ${msg.take(40)}")
            },
            onDisconnected = { reason ->
                if (liveActive) {
                    NehaAssistantState.log("GeminiLive", "Disconnected: $reason")
                    scope.launch { endLiveAndResumeIfAllowed() }
                }
            },
        )

        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "NehaAI::VoiceStandby")
            .apply { setReferenceCounted(false) }

        scope.launch {
            storage.preferencesFlow.collect { prefs ->
                currentPrefs = prefs
            }
        }

        observeCallLifecycle()
        registerTelephonyFallback()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action ?: ACTION_START_STANDBY

        if (action == ACTION_EMERGENCY_STOP || action == ACTION_STOP_ALL) {
            stopEverythingAndExit(isEmergency = action == ACTION_EMERGENCY_STOP)
            return START_NOT_STICKY
        }

        if (!hasMicPermission()) {
            NehaAssistantState.updatePhase(
                NehaServicePhase.MIC_UNAVAILABLE,
                "Microphone permission is required for NEHA listening.",
            )
            NehaAssistantState.setServiceFlags(running = false, standbyEnabled = false, micActive = false)
            stopSelf()
            return START_NOT_STICKY
        }

        if (!promoteToForeground("Initializing Neha…")) {
            stopSelf()
            return START_NOT_STICKY
        }
        NehaAssistantState.setServiceFlags(running = true)

        when (action) {
            ACTION_START_STANDBY -> {
                standbyEnabled = true
                pausedByUser = false
                NehaAssistantState.setServiceFlags(standbyEnabled = true, paused = false)
                acquireWakeLock()
                val alreadyListening = wakeJob?.isActive == true &&
                    NehaAssistantState.state.value.phase == NehaServicePhase.OFFLINE_LISTENING
                if (!liveActive && !pausedForCall && !alreadyListening) {
                    startOfflineWakeWord(allowResetCircuit = true)
                }
            }

            ACTION_PAUSE -> {
                pausedByUser = true
                cancelAutoAnswerCountdown()
                NehaAssistantState.setServiceFlags(paused = true)
                val wj = wakeJob
                wakeJob = null
                scope.launch {
                    cancelAndJoinIfOther(wj)
                    if (liveActive) stopLiveSessionResources()
                    audioEngine.stopMicrophone()
                    NehaAssistantState.updatePhase(NehaServicePhase.PAUSED, "Listening paused by user")
                    updateNotification("NEHA paused • Tap Resume")
                }
            }

            ACTION_RESUME -> {
                pausedByUser = false
                standbyEnabled = true
                NehaAssistantState.setServiceFlags(standbyEnabled = true, paused = false)
                acquireWakeLock()
                if (!liveActive && !pausedForCall) {
                    startOfflineWakeWord(allowResetCircuit = true)
                }
            }

            ACTION_TALK_NOW -> {
                acquireWakeLock()
                if (liveActive && !aiCallMode) {
                    scope.launch { endLiveAndResumeIfAllowed() }
                } else {
                    pausedByUser = false
                    NehaAssistantState.setServiceFlags(paused = false)
                    val preset = intent?.getStringExtra(EXTRA_TEXT)
                    scope.launch {
                        startLiveSession(wakePhrase = null, initialText = preset, forAiCall = false)
                    }
                }
            }

            ACTION_END_CALL_SESSION -> {
                scope.launch { endLiveAndResumeIfAllowed() }
            }

            ACTION_CANCEL_AUTO_ANSWER -> {
                cancelAutoAnswerCountdown()
                NehaAssistantState.log("CallSync", "User cancelled auto-answer for current ringing call")
                updateNotification("Auto-answer cancelled")
            }

            ACTION_START_AI_CALL -> {
                cancelAutoAnswerCountdown()
                val callState = CallController.callState.value
                if (callState.phase != NehaCallPhase.ACTIVE) {
                    NehaAssistantState.setError("AI Call Conversation can only start during an active phone call.")
                    return START_NOT_STICKY
                }
                acquireWakeLock()
                aiCallCallerName = callState.callerName
                aiCallCallerNumber = callState.callerNumber
                if (aiCallStartedAtMs == 0L) {
                    aiCallStartedAtMs = System.currentTimeMillis()
                    aiCallTranscript.clear()
                }
                CallController.setMuted(this, false)
                CallController.setSpeaker(this, true)
                boostPlaybackStreamForAiCall()
                scope.launch {
                    startLiveSession(
                        wakePhrase = null,
                        initialText = null,
                        forAiCall = true,
                        isAutoAnsweredCall = false,
                    )
                    delay(650L)
                    if (aiCallMode && CallController.callState.value.phase == NehaCallPhase.ACTIVE) {
                        CallController.setMuted(this@NehaVoiceService, false)
                        CallController.setSpeaker(this@NehaVoiceService, true)
                    }
                }
            }

            ACTION_STOP_AI_CALL -> {
                if (aiCallMode) {
                    // Keep transcript until the call ends so restarting AI Call merges into one clean summary.
                    scope.launch {
                        stopLiveSessionResources()
                        if (CallController.callState.value.phase == NehaCallPhase.ACTIVE) {
                            pausedForCall = true
                            NehaAssistantState.updatePhase(NehaServicePhase.PAUSED, "AI Call Mode paused (call still active)")
                            updateNotification("Call active • AI paused")
                        } else {
                            finalizeAiCallSummaryIfNeeded()
                            endLiveAndResumeIfAllowed()
                        }
                    }
                }
            }

            ACTION_TOGGLE_MUTE -> {
                if (liveActive) {
                    isMuted = !isMuted
                    NehaAssistantState.setServiceFlags(muted = isMuted)
                    if (isMuted) liveManager.sendAudioStreamEnd()
                    NehaAssistantState.log("Mic", if (isMuted) "Muted" else "Unmuted")
                    updateNotification()
                }
            }

            ACTION_SEND_TEXT -> {
                val text = intent?.getStringExtra(EXTRA_TEXT)?.trim().orEmpty()
                if (text.isNotEmpty()) {
                    lastActivityMs = System.currentTimeMillis()
                    scope.launch {
                        recordUserSpeechForSafety(text)
                        if (liveActive && liveManager.isReady()) {
                            liveManager.sendTextPrompt(text, true)
                        } else {
                            startLiveSession(wakePhrase = null, initialText = text, forAiCall = false)
                        }
                    }
                }
            }

            ACTION_CONFIRM_PENDING -> {
                scope.launch {
                    when (val outcome = safetyGate.confirmFromUserTap()) {
                        is NehaConfirmOutcome.Executed -> {
                            NehaAssistantState.log("Safety", "User tapped Confirm: ${outcome.title}")
                            saveTaskLog(outcome.title, "CONFIRMED", ActionVerificationStatus.COMPLETED.name, outcome.result)
                            if (liveActive && liveManager.isReady()) {
                                liveManager.sendTextPrompt(
                                    "The user tapped Confirm on screen for '${outcome.title}'. Result: ${outcome.result}. Tell them briefly.",
                                    turnComplete = true,
                                )
                                NehaAssistantState.updatePhase(NehaServicePhase.GEMINI_CONNECTED, "Listening…")
                            }
                        }

                        is NehaConfirmOutcome.Failed -> {
                            NehaAssistantState.setError(outcome.error)
                            if (liveActive && liveManager.isReady()) {
                                liveManager.sendTextPrompt(
                                    "Confirmed action '${outcome.title}' failed: ${outcome.error}. Tell the user briefly.",
                                    turnComplete = true,
                                )
                            }
                        }

                        else -> Unit
                    }
                }
            }

            ACTION_CANCEL_PENDING -> {
                val cancelled = safetyGate.cancel()
                if (cancelled != null) {
                    NehaAssistantState.log("Safety", "User cancelled: $cancelled")
                    scope.launch {
                        if (liveActive && liveManager.isReady()) {
                            liveManager.sendTextPrompt("User cancelled '$cancelled'. Acknowledge briefly.", true)
                            NehaAssistantState.updatePhase(NehaServicePhase.GEMINI_CONNECTED, "Cancelled")
                        }
                    }
                }
            }

            ACTION_RELOAD_KWS -> {
                if (standbyEnabled && !pausedByUser && !liveActive && !pausedForCall) {
                    if (wakeJob?.isActive == true) {
                        // Hot-swap only the OnlineStream thresholds in :kws without restarting AudioRecord.
                        scope.launch {
                            val prefs = currentPrefs
                            val ok = wakeWordClient.ensureInitialized(
                                heyNehaThreshold = prefs.heyNehaThreshold,
                                nehaThreshold = prefs.nehaThreshold,
                                boostScore = prefs.wakeBoostScore,
                                allowResetCircuit = true,
                            )
                            if (ok) {
                                NehaAssistantState.log("WakeWord", "Updated wake-word sensitivity live")
                            }
                        }
                    } else {
                        startOfflineWakeWord(allowResetCircuit = true)
                    }
                }
            }
        }

        return if (standbyEnabled) START_STICKY else START_NOT_STICKY
    }

    private fun observeCallLifecycle() {
        callObserverJob?.cancel()
        callObserverJob = scope.launch {
            CallController.callState.collect { callUi ->
                val phase = callUi.phase
                if (phase == lastCallPhase) return@collect
                lastCallPhase = phase

                when (phase) {
                    NehaCallPhase.RINGING -> {
                        val callerLabel = callUi.callerName.ifBlank { callUi.callerNumber.ifBlank { "Unknown Caller" } }
                        NehaAssistantState.log("CallSync", "Incoming call ringing ($callerLabel, known=${callUi.isKnownContact})")
                        scheduleAutoAnswerIfEnabled(callUi.callerName, callUi.callerNumber, callUi.isKnownContact)
                    }

                    NehaCallPhase.DIALING, NehaCallPhase.HOLDING -> {
                        cancelAutoAnswerCountdown()
                        if (!aiCallMode) {
                            pausedForCall = true
                            val wj = wakeJob
                            wakeJob = null
                            cancelAndJoinIfOther(wj)
                            if (liveActive) {
                                stopLiveSessionResources()
                            } else {
                                audioEngine.stopMicrophone()
                            }
                            NehaAssistantState.updatePhase(NehaServicePhase.PAUSED, "Mic paused during phone call")
                            updateNotification("Mic paused during call")
                            NehaAssistantState.log("CallSync", "Paused NEHA mic to avoid conflicting with cellular call")
                        }
                    }

                    NehaCallPhase.ACTIVE -> {
                        autoAnswerJob?.cancel()
                        autoAnswerJob = null
                        if (autoAnsweredPendingLive) {
                            autoAnsweredPendingLive = false
                            pausedForCall = false
                            aiCallCallerName = callUi.callerName.ifBlank { aiCallCallerName }
                            aiCallCallerNumber = callUi.callerNumber.ifBlank { aiCallCallerNumber }
                            aiCallStartedAtMs = System.currentTimeMillis()
                            aiCallTranscript.clear()
                            acquireWakeLock()
                            CallController.setMuted(this@NehaVoiceService, false)
                            CallController.setSpeaker(this@NehaVoiceService, true)
                            boostPlaybackStreamForAiCall()
                            NehaAssistantState.log("CallSync", "Auto-answered call is ACTIVE; starting AI Call Receptionist on speakerphone")
                            delay(500L)
                            CallController.setSpeaker(this@NehaVoiceService, true)
                            startLiveSession(
                                wakePhrase = null,
                                initialText = null,
                                forAiCall = true,
                                isAutoAnsweredCall = true,
                            )
                        } else if (!aiCallMode) {
                            pausedForCall = true
                            val wj = wakeJob
                            wakeJob = null
                            cancelAndJoinIfOther(wj)
                            if (liveActive) {
                                stopLiveSessionResources()
                            } else {
                                audioEngine.stopMicrophone()
                            }
                            NehaAssistantState.updatePhase(NehaServicePhase.PAUSED, "Mic paused during phone call")
                            updateNotification("Mic paused during call")
                            NehaAssistantState.log("CallSync", "Paused NEHA mic to avoid conflicting with cellular call")
                        }
                    }

                    NehaCallPhase.IDLE, NehaCallPhase.DISCONNECTED -> {
                        cancelAutoAnswerCountdown()
                        val wasPausedForCall = pausedForCall
                        pausedForCall = false
                        if (aiCallMode || aiCallStartedAtMs > 0L) {
                            NehaAssistantState.log("CallSync", "Call ended; finalizing AI Call Mode & saving summary")
                            finalizeAiCallSummaryIfNeeded()
                            if (aiCallMode) {
                                endLiveAndResumeIfAllowed()
                            } else if (wasPausedForCall && standbyEnabled && !pausedByUser && !liveActive) {
                                delay(600L)
                                startOfflineWakeWord()
                            }
                        } else {
                            restorePlaybackStreamAfterAiCall()
                            if (wasPausedForCall && standbyEnabled && !pausedByUser && !liveActive) {
                                delay(600L)
                                startOfflineWakeWord()
                            }
                        }
                    }
                }
            }
        }
    }

    private fun scheduleAutoAnswerIfEnabled(callerName: String, callerNumber: String, isKnownContact: Boolean) {
        autoAnswerJob?.cancel()
        autoAnswerJob = null
        autoAnsweredPendingLive = false

        val prefs = currentPrefs
        if (!AiCallReceptionistHelper.shouldAutoAnswer(
                enabled = prefs.autoAnswerAiCallEnabled,
                callerScope = prefs.autoAnswerCallerScope,
                isKnownContact = isKnownContact,
            )
        ) {
            return
        }
        if (!hasMicPermission()) {
            NehaAssistantState.log("CallSync", "Auto-answer skipped: Microphone permission missing")
            return
        }
        if (!SecureKeyStore(this).hasApiKey()) {
            NehaAssistantState.log("CallSync", "Auto-answer skipped: No Gemini API key saved")
            ActivityLauncherHelper.postTapToOpenNotification(
                context = this,
                intent = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                title = "Auto AI Call skipped",
                text = "Save your Gemini API key in Settings so Neha can answer calls.",
            )
            return
        }

        val delaySec = AiCallReceptionistHelper.clampDelaySeconds(prefs.autoAnswerDelaySeconds)
        val callerLabel = callerName.ifBlank { callerNumber.ifBlank { "Incoming Call" } }
        aiCallCallerName = callerName
        aiCallCallerNumber = callerNumber
        NehaAssistantState.log("CallSync", "Auto-answer scheduled in ${delaySec}s for $callerLabel")
        updateNotification("Incoming call • Neha answering in ${delaySec}s", includeCancelAutoAnswer = true)

        autoAnswerJob = scope.launch {
            delay(delaySec * 1000L)
            if (!isActive) return@launch
            if (!currentPrefs.autoAnswerAiCallEnabled) return@launch
            if (CallController.callState.value.phase != NehaCallPhase.RINGING) return@launch

            autoAnsweredPendingLive = true
            NehaAssistantState.log("CallSync", "Auto-answering unanswered call from $callerLabel")
            val res = CallController.answerCall(this@NehaVoiceService)
            NehaAssistantState.log("CallSync", "answerCall result: ${res.status} - ${res.message}")
            if (res.status == ActionVerificationStatus.FAILED || res.status == ActionVerificationStatus.AWAITING_PERMISSION) {
                autoAnsweredPendingLive = false
                updateNotification("Auto-answer failed: ${res.message.take(36)}")
                return@launch
            }
            // Clear pending flag if Telecom never transitions to ACTIVE within 7 seconds
            delay(7_000L)
            if (autoAnsweredPendingLive) {
                autoAnsweredPendingLive = false
                NehaAssistantState.log("CallSync", "Auto-answer timed out waiting for ACTIVE call state")
            }
        }
    }

    private fun cancelAutoAnswerCountdown() {
        autoAnswerJob?.cancel()
        autoAnswerJob = null
        autoAnsweredPendingLive = false
    }

    private fun boostPlaybackStreamForAiCall() {
        runCatching {
            val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val stream = when (currentPrefs.aiCallAudioUsage.lowercase(Locale.ROOT)) {
                AiCallReceptionistHelper.AUDIO_USAGE_ALARM -> AudioManager.STREAM_ALARM
                AiCallReceptionistHelper.AUDIO_USAGE_VOICE -> AudioManager.STREAM_VOICE_CALL
                else -> AudioManager.STREAM_MUSIC
            }
            val current = am.getStreamVolume(stream)
            val max = am.getStreamMaxVolume(stream).coerceAtLeast(1)
            val target = max
            if (savedStreamVolumeBeforeAiCall == null) {
                savedStreamVolumeBeforeAiCall = stream to current
            }
            if (current < target) {
                am.setStreamVolume(stream, target, 0)
                NehaAssistantState.log("Audio", "Boosted stream=$stream volume $current -> $target/$max for AI Call")
            }
        }
    }

    private fun restorePlaybackStreamAfterAiCall() {
        val prev = savedStreamVolumeBeforeAiCall ?: return
        savedStreamVolumeBeforeAiCall = null
        runCatching {
            val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
            am.setStreamVolume(prev.first, prev.second, 0)
            NehaAssistantState.log("Audio", "Restored stream=${prev.first} volume to ${prev.second}")
        }
    }

    private fun registerTelephonyFallback() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_PHONE_STATE) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val tm = getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager ?: return
        telephonyManager = tm
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val cb = object : TelephonyCallback(), TelephonyCallback.CallStateListener {
                    override fun onCallStateChanged(state: Int) {
                        CallController.onTelephonyCallStateChanged(this@NehaVoiceService, state, null)
                    }
                }
                telephonyCallback = cb
                tm.registerTelephonyCallback(mainExecutor, cb)
            } else {
                @Suppress("DEPRECATION")
                val listener = object : PhoneStateListener() {
                    @Deprecated("Deprecated in Java")
                    override fun onCallStateChanged(state: Int, phoneNumber: String?) {
                        CallController.onTelephonyCallStateChanged(this@NehaVoiceService, state, phoneNumber)
                    }
                }
                legacyPhoneStateListener = listener
                @Suppress("DEPRECATION")
                tm.listen(listener, PhoneStateListener.LISTEN_CALL_STATE)
            }
            NehaAssistantState.log("Telecom", "Registered telephony call-state fallback listener")
        }.onFailure {
            NehaAssistantState.log("Telecom", "Telephony fallback listener failed: ${it.message}")
        }
    }

    private fun unregisterTelephonyFallback() {
        val tm = telephonyManager ?: return
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (telephonyCallback as? TelephonyCallback)?.let { tm.unregisterTelephonyCallback(it) }
                telephonyCallback = null
            } else {
                @Suppress("DEPRECATION")
                legacyPhoneStateListener?.let { tm.listen(it, PhoneStateListener.LISTEN_NONE) }
                legacyPhoneStateListener = null
            }
        }
        telephonyManager = null
    }

    private suspend fun cancelAndJoinIfOther(job: Job?) {
        if (job != null && job !== coroutineContext[Job]) {
            job.cancelAndJoin()
        }
    }

    private fun handleIsolatedKwsFailure(reason: String, circuitTripped: Boolean) {
        wakeJob?.cancel()
        wakeJob = null
        audioEngine.stopMicrophone()
        NehaAssistantState.setAudioLevel(0f)

        if (circuitTripped) {
            pausedByUser = true
            NehaAssistantState.setServiceFlags(paused = true, micActive = false)
            NehaAssistantState.updatePhase(
                NehaServicePhase.ATTENTION_REQUIRED,
                "Wake-word engine paused after repeated error. Accessibility & Talk Now remain active.",
            )
            updateNotification("Wake word paused • Tap Resume")
        } else if (standbyEnabled && !pausedByUser && !pausedForCall && !liveActive) {
            NehaAssistantState.log("WakeWord", "$reason — retrying once in isolated :kws process")
            scope.launch {
                delay(1500L)
                if (standbyEnabled && !pausedByUser && !pausedForCall && !liveActive) {
                    startOfflineWakeWord(allowResetCircuit = false)
                }
            }
        }
    }

    private fun startOfflineWakeWord(allowResetCircuit: Boolean = false) {
        wakeJob?.cancel()
        preRollCaptureJob?.cancel()
        if (pausedByUser || pausedForCall) return

        NehaAssistantState.updatePhase(NehaServicePhase.INITIALIZING_KWS, "Loading offline \"Hey Neha\" & \"Neha\" engine…")
        updateNotification("Loading wake word…")

        wakeJob = scope.launch {
            val prefs = currentPrefs
            val ready = wakeWordClient.ensureInitialized(
                heyNehaThreshold = prefs.heyNehaThreshold,
                nehaThreshold = prefs.nehaThreshold,
                boostScore = prefs.wakeBoostScore,
                allowResetCircuit = allowResetCircuit,
            )
            if (!ready) {
                NehaAssistantState.updatePhase(
                    NehaServicePhase.MIC_UNAVAILABLE,
                    "Offline wake-word model failed to load. Check Diagnostics; Accessibility remains active.",
                )
                updateNotification("Wake-word model unavailable")
                return@launch
            }

            val recorder = audioEngine.startMicrophone(forLiveOrCallConversation = false)
            if (recorder == null) {
                NehaAssistantState.updatePhase(NehaServicePhase.MIC_UNAVAILABLE, "Microphone unavailable")
                updateNotification("Microphone unavailable")
                return@launch
            }

            NehaAssistantState.updatePhase(
                NehaServicePhase.OFFLINE_LISTENING,
                "Listening offline • Say \"Hey Neha\" or \"Neha\"",
            )
            // Keep any recent Gemini Live error visible so the user knows why Live fell back to standby.
            lastLiveError?.let { NehaAssistantState.setError(it) }
            updateNotification("Offline standby • \"Hey Neha\" / \"Neha\"")

            val chunk = ShortArray(1600) // 100ms @ 16kHz
            var detectedPhrase: String? = null
            try {
                while (isActive && standbyEnabled && !pausedByUser && !pausedForCall && !liveActive) {
                    val read = recorder.read(chunk, 0, chunk.size)
                    if (read > 0) {
                        val level = NehaAudioEngine.computeRmsLevel(chunk, read)
                        NehaAssistantState.setAudioLevel(level * 0.42f)
                        val hit = wakeWordClient.feedPcmAndPollDetection(chunk, read)
                        if (hit != null) {
                            NehaAssistantState.recordWakePhrase(hit.rawTag)
                            audioEngine.playWakeChime()
                            detectedPhrase = hit.displayPhrase
                            break
                        }
                    } else if (read < 0) {
                        delay(60)
                    }
                }
            } finally {
                audioEngine.stopMicrophone()
                NehaAssistantState.setAudioLevel(0f)
            }

            if (detectedPhrase != null && isActive && !pausedByUser && !liveActive) {
                startLiveSession(wakePhrase = detectedPhrase, initialText = null, forAiCall = false, isAutoAnsweredCall = false)
            }
        }
    }

    private suspend fun startLiveSession(
        wakePhrase: String?,
        initialText: String?,
        forAiCall: Boolean,
        isAutoAnsweredCall: Boolean = false,
    ) {
        val prevWake = wakeJob
        wakeJob = null
        val prevPreRoll = preRollCaptureJob
        preRollCaptureJob = null
        val prevLiveMic = liveMicJob
        liveMicJob = null
        cancelAndJoinIfOther(prevWake)
        cancelAndJoinIfOther(prevPreRoll)
        cancelAndJoinIfOther(prevLiveMic)
        audioEngine.stopMicrophone()
        audioEngine.clearPreRoll()

        liveActive = true
        aiCallMode = forAiCall
        aiCallIsAutoAnswered = forAiCall && isAutoAnsweredCall
        isMuted = false
        lastLiveError = null
        serverInteractionInProgress = false
        pendingWakePhrase = wakePhrase
        pendingInitialText = initialText
        lastActivityMs = System.currentTimeMillis()

        NehaAssistantState.setServiceFlags(
            liveConnected = false,
            muted = false,
            aiCallActive = forAiCall,
        )
        NehaAssistantState.updatePhase(
            if (forAiCall) NehaServicePhase.AI_CALL_ACTIVE else NehaServicePhase.CONNECTING_LIVE,
            if (wakePhrase != null) "Woke on \"$wakePhrase\" • Connecting Gemini Live…" else "Connecting to Gemini Live…",
        )
        updateNotification(if (forAiCall) "AI Call Receptionist ACTIVE" else "Connecting to NEHA…")

        // When woken outside the app, show Neha's Voice screen (or a tap-to-open heads-up notification fallback on Vivo).
        if (wakePhrase != null && !forAiCall && !ActivityLauncherHelper.isAppInForeground(this)) {
            val openVoiceIntent = Intent(this, MainActivity::class.java).apply {
                putExtra(MainActivity.EXTRA_OPEN_VOICE, true)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            }
            if (currentPrefs.openAppOnBackgroundWake) {
                val outcome = ActivityLauncherHelper.launchActivity(
                    context = this,
                    intent = openVoiceIntent,
                    fallbackTitle = "Neha is listening ($wakePhrase)",
                    fallbackText = "Tap to open voice screen",
                )
                NehaAssistantState.log(
                    "WakeUI",
                    "Background wake launch: dispatched=${outcome.dispatched}, a11y=${outcome.usedAccessibilityContext}, fallbackNotif=${outcome.postedTapFallback}, err=${outcome.error ?: "none"}",
                )
            } else {
                ActivityLauncherHelper.postTapToOpenNotification(
                    context = this,
                    intent = openVoiceIntent,
                    title = "Neha is listening ($wakePhrase)",
                    text = "Tap to open voice screen",
                )
            }
        }

        // Buffer spoken words while Gemini Live handshake completes so commands right after "Neha" aren't clipped.
        if (wakePhrase != null && !forAiCall) {
            startPreRollCapture()
        }

        val prefs = currentPrefs
        audioEngine.startPlayback(
            isCallMode = forAiCall,
            callAudioUsage = prefs.aiCallAudioUsage,
            voiceGain = prefs.aiCallVoiceGain,
        )
        val ok = liveManager.connect(
            modelName = prefs.liveModelName,
            voiceName = prefs.liveVoiceName,
            systemPrompt = buildLiveSystemPrompt(wakePhrase, forAiCall, isAutoAnsweredCall),
        )
        if (!ok) {
            delay(1500L)
            endLiveAndResumeIfAllowed()
            return
        }
        if (forAiCall) {
            startAiCallMaxDurationGuard()
        } else {
            startIdleWatchdog()
        }
    }

    private fun startAiCallMaxDurationGuard() {
        aiCallMaxDurationJob?.cancel()
        aiCallMaxDurationJob = scope.launch {
            delay(AiCallReceptionistHelper.MAX_AI_CALL_DURATION_MS)
            if (isActive && liveActive && aiCallMode) {
                NehaAssistantState.log("CallSync", "AI Call reached 5m safety cap; ending call session")
                finalizeAiCallSummaryIfNeeded()
                endLiveAndResumeIfAllowed()
            }
        }
    }

    private fun startPreRollCapture() {
        preRollCaptureJob?.cancel()
        preRollCaptureJob = scope.launch {
            val rec = audioEngine.startMicrophone(forLiveOrCallConversation = false) ?: return@launch
            val chunk = ShortArray(1600)
            try {
                while (isActive && liveActive && !liveManager.isReady()) {
                    val read = rec.read(chunk, 0, chunk.size)
                    if (read > 0) {
                        val bytes = NehaAudioEngine.shortsToLittleEndianBytes(chunk, read)
                        audioEngine.pushPreRoll(bytes)
                        NehaAssistantState.setAudioLevel(NehaAudioEngine.computeRmsLevel(chunk, read))
                    } else {
                        delay(20)
                    }
                }
            } finally {
                audioEngine.stopMicrophone()
            }
        }
    }

    private fun onLiveSetupReady() {
        scope.launch {
            val prevPreRoll = preRollCaptureJob
            preRollCaptureJob = null
            cancelAndJoinIfOther(prevPreRoll)
            lastActivityMs = System.currentTimeMillis()
            NehaAssistantState.setServiceFlags(liveConnected = true)
            NehaAssistantState.updatePhase(
                if (aiCallMode) NehaServicePhase.AI_CALL_ACTIVE else NehaServicePhase.GEMINI_CONNECTED,
                if (aiCallMode) "AI Call Receptionist active (speakerphone)" else "Gemini Live listening",
            )
            updateNotification(if (aiCallMode) "AI Call Receptionist ACTIVE" else "NEHA Live listening")

            // Flush pre-roll PCM captured while connecting so "Neha, volume kam karo" arrives intact.
            val buffered = audioEngine.drainPreRoll()
            val hasPreRollSpeech = buffered.any { chunk ->
                NehaAudioEngine.computeRmsLevelBytes(chunk) > 0.14f
            }
            for (b in buffered) {
                liveManager.sendAudioChunk(b)
            }

            startLiveMicStreaming()

            val preset = pendingInitialText
            pendingInitialText = null
            val wake = pendingWakePhrase
            pendingWakePhrase = null

            when {
                !preset.isNullOrBlank() -> liveManager.sendTextPrompt(preset, true)
                aiCallMode && aiCallIsAutoAnswered -> {
                    val callerLabel = aiCallCallerName.ifBlank { aiCallCallerNumber.ifBlank { "the caller" } }
                    val owner = currentPrefs.aiCallOwnerName.trim().ifBlank { "mere owner" }
                    liveManager.sendTextPrompt(
                        "Incoming call from '$callerLabel' was just auto-answered on speakerphone. Greet warmly right now in 1–2 short natural Hinglish sentences as Neha, $owner ki AI assistant, and politely ask their purpose or message.",
                        turnComplete = true,
                    )
                }
                aiCallMode -> liveManager.sendTextPrompt(
                    "AI Call Receptionist started on speakerphone. Greet politely in 1 short Hinglish sentence as Neha and ask how you can help.",
                    turnComplete = true,
                )
                wake != null && currentPrefs.speakWakeGreeting && !hasPreRollSpeech -> {
                    liveManager.sendTextPrompt(
                        "User woke you with '$wake'. Give a very brief response like 'Haan, boliye!' or 'Yes, listening!' and wait.",
                        turnComplete = true,
                    )
                }
            }
        }
    }

    private fun startLiveMicStreaming() {
        liveMicJob?.cancel()
        liveMicJob = scope.launch {
            val recorder = audioEngine.startMicrophone(
                forLiveOrCallConversation = true,
                isCellularCallActive = aiCallMode,
            )
            if (recorder == null) {
                NehaAssistantState.updatePhase(NehaServicePhase.MIC_UNAVAILABLE, "Microphone unavailable for Gemini Live")
                endLiveAndResumeIfAllowed()
                return@launch
            }

            val chunk = ShortArray(1600)
            try {
                while (isActive && liveActive) {
                    val read = recorder.read(chunk, 0, chunk.size)
                    if (read > 0) {
                        if (!isMuted && liveManager.isReady()) {
                            val level = NehaAudioEngine.computeRmsLevel(chunk, read)
                            // In AI Call Mode, suppress speakerphone echo while NEHA's queued AudioTrack is still draining
                            if (aiCallMode && audioEngine.isModelAudioPlaying && level < 0.30f) {
                                continue
                            }
                            NehaAssistantState.setAudioLevel(level)
                            if (level > 0.14f) {
                                lastActivityMs = System.currentTimeMillis()
                            }
                            val bytes = NehaAudioEngine.shortsToLittleEndianBytes(chunk, read)
                            liveManager.sendAudioChunk(bytes)
                        } else {
                            NehaAssistantState.setAudioLevel(0f)
                        }
                    } else if (read < 0) {
                        delay(40)
                    }
                }
            } finally {
                audioEngine.stopMicrophone()
            }
        }
    }

    private fun onLiveAudioOutput(pcm24k: ByteArray) {
        lastActivityMs = System.currentTimeMillis()
        if (!safetyGate.hasPending() && !aiCallMode) {
            // Note: onLiveAudioOutput fires ~5x/sec while speaking, so deduplicated updateNotification avoids spamming NMS.
            NehaAssistantState.updatePhase(NehaServicePhase.SPEAKING, "NEHA is speaking")
            updateNotification("NEHA is speaking")
        }
        NehaAssistantState.setAudioLevel(NehaAudioEngine.computeRmsLevelBytes(pcm24k))
        audioEngine.writePlayback(pcm24k)
    }

    private fun onLiveInputTranscript(text: String) {
        lastActivityMs = System.currentTimeMillis()
        NehaAssistantState.appendUserTranscript(text)
        recordUserSpeechForSafety(text)
    }

    private fun onLiveOutputTranscript(text: String) {
        lastActivityMs = System.currentTimeMillis()
        commitUserTranscriptIfAny()
        NehaAssistantState.appendAssistantTranscript(text)
    }

    private fun onLiveInterrupted() {
        audioEngine.clearPlayback()
        commitBothTranscripts()
        if (!safetyGate.hasPending()) {
            NehaAssistantState.updatePhase(
                if (aiCallMode) NehaServicePhase.AI_CALL_ACTIVE else NehaServicePhase.GEMINI_CONNECTED,
                "Listening…",
            )
        }
    }

    private fun onLiveTurnComplete() {
        lastActivityMs = System.currentTimeMillis()
        // Keep drain-time echo gating active until queued speaker PCM finishes playing.
        audioEngine.markModelTurnComplete()
        commitBothTranscripts()
        if (safetyGate.hasPending()) {
            NehaAssistantState.updatePhase(NehaServicePhase.ATTENTION_REQUIRED, "Confirmation needed")
            updateNotification("NEHA needs your confirmation")
        } else {
            NehaAssistantState.updatePhase(
                if (aiCallMode) NehaServicePhase.AI_CALL_ACTIVE else NehaServicePhase.GEMINI_CONNECTED,
                if (aiCallMode) "AI Call Mode active" else "Gemini Live listening",
            )
            updateNotification(if (aiCallMode) "AI Call Mode ACTIVE" else "NEHA Live listening")
        }
    }

    private fun commitUserTranscriptIfAny() {
        val text = NehaAssistantState.state.value.liveUserTranscript.trim()
        if (text.isEmpty()) return
        NehaAssistantState.clearUserStreamingOnly()
        if (aiCallMode) {
            aiCallTranscript.add("Caller" to text)
        }
        scope.launch {
            database.chatMessageDao().insert(
                ChatMessageEntity(
                    role = "user",
                    content = if (aiCallMode) "[Call] $text" else text,
                    detectedLanguage = if (aiCallMode) "AI_CALL" else "LIVE",
                )
            )
        }
    }

    private fun commitBothTranscripts() {
        val user = NehaAssistantState.state.value.liveUserTranscript.trim()
        val ai = NehaAssistantState.state.value.liveAssistantTranscript.trim()
        val inCall = aiCallMode
        NehaAssistantState.clearStreamingTranscripts()
        if (inCall) {
            if (user.isNotEmpty()) aiCallTranscript.add("Caller" to user)
            if (ai.isNotEmpty()) aiCallTranscript.add("Neha" to ai)
        }
        scope.launch {
            if (user.isNotEmpty()) {
                database.chatMessageDao().insert(
                    ChatMessageEntity(
                        role = "user",
                        content = if (inCall) "[Call] $user" else user,
                        detectedLanguage = if (inCall) "AI_CALL" else "LIVE",
                    )
                )
            }
            if (ai.isNotEmpty()) {
                database.chatMessageDao().insert(
                    ChatMessageEntity(
                        role = "assistant",
                        content = if (inCall) "[Call] $ai" else ai,
                        detectedLanguage = if (inCall) "AI_CALL" else "LIVE",
                        actionSummary = if (inCall) "AI Call Receptionist" else "Gemini Live",
                    )
                )
            }
        }
    }

    private fun finalizeAiCallSummaryIfNeeded() {
        // Flush any in-flight partial streaming text before snapshotting
        val pendingUser = NehaAssistantState.state.value.liveUserTranscript.trim()
        val pendingAi = NehaAssistantState.state.value.liveAssistantTranscript.trim()
        if (pendingUser.isNotEmpty()) aiCallTranscript.add("Caller" to pendingUser)
        if (pendingAi.isNotEmpty()) aiCallTranscript.add("Neha" to pendingAi)
        NehaAssistantState.clearStreamingTranscripts()

        val lines = synchronized(aiCallTranscript) {
            val copy = aiCallTranscript.toList()
            aiCallTranscript.clear()
            copy
        }
        val started = aiCallStartedAtMs
        aiCallStartedAtMs = 0L
        val callerName = aiCallCallerName
        val callerNumber = aiCallCallerNumber
        aiCallCallerName = ""
        aiCallCallerNumber = ""
        restorePlaybackStreamAfterAiCall()

        val callerLabel = callerName.ifBlank { callerNumber.ifBlank { "Unknown Caller" } }
        val durationSec = if (started > 0L) ((System.currentTimeMillis() - started) / 1000L).coerceAtLeast(1L) else 0L
        val nowMs = System.currentTimeMillis()

        scope.launch {
            val summaryText = runCatching {
                val apiKey = SecureKeyStore(this@NehaVoiceService).getApiKey()
                if (apiKey.isNotBlank() && lines.isNotEmpty()) {
                    val model = currentPrefs.customRestModel.ifBlank { currentPrefs.aiModelTier.modelId }
                    val generated = GeminiRestClient.generateText(
                        apiKey = apiKey,
                        model = model,
                        userText = AiCallReceptionistHelper.buildSummaryPrompt(
                            callerLabel = callerLabel,
                            callerNumber = callerNumber,
                            durationSeconds = durationSec,
                            transcriptLines = lines,
                        ),
                        maxOutputTokens = 320,
                    ).trim()
                    if (generated.isNotBlank()) {
                        val timeStr = SimpleDateFormat("dd MMM, hh:mm a", Locale.US).format(Date(nowMs))
                        "📞 AI Call Summary ($callerLabel • $timeStr • ${durationSec}s)\n$generated"
                    } else {
                        null
                    }
                } else {
                    null
                }
            }.getOrNull() ?: AiCallReceptionistHelper.computeCallSummaryFallback(
                callerLabel = callerLabel,
                callerNumber = callerNumber,
                durationSeconds = durationSec,
                timestampMs = nowMs,
                transcriptLines = lines,
            )

            runCatching {
                database.chatMessageDao().insert(
                    ChatMessageEntity(
                        role = "assistant",
                        content = summaryText,
                        detectedLanguage = "AI_CALL",
                        actionSummary = "AI Call Summary ($callerLabel)",
                        verificationStatus = ActionVerificationStatus.COMPLETED.name,
                    )
                )
            }
            runCatching {
                reminderManager.saveNote("Call Summary: $callerLabel", summaryText)
            }
            ActivityLauncherHelper.postTapToOpenNotification(
                context = this@NehaVoiceService,
                intent = Intent(this@NehaVoiceService, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                title = "Call summary saved: $callerLabel",
                text = "Tap to read what the caller said in Chat / Notes.",
            )
            NehaAssistantState.log("CallSync", "Saved AI call summary for $callerLabel (${lines.size} turns, ${durationSec}s)")
        }
    }

    private fun recordUserSpeechForSafety(chunk: String) {
        when (safetyGate.onUserSpeechChunk(chunk)) {
            SpeechConfirmDecision.CONFIRMED -> NehaAssistantState.log("Safety", "Speech confirmation captured")
            SpeechConfirmDecision.CANCELLED -> {
                NehaAssistantState.log("Safety", "Pending action cancelled by speech")
                NehaAssistantState.updatePhase(NehaServicePhase.GEMINI_CONNECTED, "Action cancelled")
            }
            SpeechConfirmDecision.EXPIRED -> NehaAssistantState.log("Safety", "Confirmation expired")
            else -> Unit
        }
    }

    private suspend fun executeLiveTool(call: LiveFunctionCall): JSONObject {
        val name = call.name
        NehaAssistantState.log("Tool", "$name(${call.args})")
        lastActivityMs = System.currentTimeMillis()
        if (!safetyGate.hasPending() && !aiCallMode) {
            NehaAssistantState.updatePhase(NehaServicePhase.PROCESSING, "Running $name…")
        }

        fun argStr(k: String): String = call.args[k]?.toString().orEmpty()
        fun argInt(k: String, default: Int = 0): Int = when (val v = call.args[k]) {
            is Number -> v.toInt()
            is String -> v.toIntOrNull() ?: default
            else -> default
        }
        fun argBool(k: String, default: Boolean = false): Boolean = when (val v = call.args[k]) {
            is Boolean -> v
            is String -> v.equals("true", ignoreCase = true)
            else -> default
        }

        // Security guard: during an auto-answered incoming call, prevent callers from
        // manipulating phone settings, reading notifications/screen, placing calls, or wiping memory.
        if (aiCallMode && aiCallIsAutoAnswered && name !in setOf("end_call", "end_conversation", "save_note")) {
            NehaAssistantState.log("Safety", "Blocked tool '$name' during auto-answered incoming call")
            return jsonResult("error", "This tool is disabled during an incoming AI call for security.")
        }

        return try {
            when (name) {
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
                        } else if (fgPkg == packageName || fgPkg.isBlank()) {
                            "${res.message} If it did not appear on screen, Android may have blocked background launch; check the tap-to-open notification or enable Vivo background pop-up permission."
                        } else {
                            res.message
                        }
                    } else {
                        res.message
                    }
                    saveTaskLog("Open $requested", "OPEN_APP", res.status.name, finalMsg)
                    jsonResult(res.status.name, finalMsg)
                }

                "youtube_search" -> {
                    val q = argStr("query")
                    val res = deviceControl.openYouTubeSearch(q)
                    saveTaskLog("YouTube search $q", "YOUTUBE_SEARCH", res.status.name, res.message)
                    jsonResult(res.status.name, res.message)
                }

                "web_search" -> {
                    val q = argStr("query")
                    val res = deviceControl.openWebSearch(q)
                    saveTaskLog("Web search $q", "WEB_SEARCH", res.status.name, res.message)
                    jsonResult(res.status.name, res.message)
                }

                "open_url" -> {
                    val url = argStr("url")
                    val res = deviceControl.openUrl(url)
                    saveTaskLog("Open URL $url", "OPEN_URL", res.status.name, res.message)
                    jsonResult(res.status.name, res.message)
                }

                "open_settings" -> {
                    val res = deviceControl.openSettingsPage(argStr("section"))
                    saveTaskLog("Settings ${argStr("section")}", "OPEN_SETTINGS", res.status.name, res.message)
                    jsonResult(res.status.name, res.message)
                }

                "set_volume" -> {
                    val stream = volumeControl.parseStream(argStr("stream"))
                    val res = volumeControl.setVolumePercent(stream, argInt("percent", 50))
                    saveTaskLog("Set ${stream.label} volume", "SET_VOLUME", res.status.name, res.message)
                    jsonResult(res.status.name, res.message)
                }

                "adjust_volume" -> {
                    val stream = volumeControl.parseStream(argStr("stream"))
                    val up = !argStr("direction").equals("down", ignoreCase = true)
                    val res = volumeControl.adjustVolume(stream, up)
                    saveTaskLog("${stream.label} volume ${if (up) "up" else "down"}", "ADJUST_VOLUME", res.status.name, res.message)
                    jsonResult(res.status.name, res.message)
                }

                "set_ringer_mode" -> {
                    val res = volumeControl.setRingerMode(argStr("mode"))
                    saveTaskLog("Ringer mode", "RINGER", res.status.name, res.message)
                    jsonResult(res.status.name, res.message)
                }

                "toggle_flashlight" -> {
                    val res = volumeControl.setFlashlight(argBool("enabled", true))
                    saveTaskLog("Flashlight", "FLASHLIGHT", res.status.name, res.message)
                    jsonResult(res.status.name, res.message)
                }

                "call_contact" -> {
                    val recipient = argStr("recipient")
                    val matches = ContactsHelper.searchContacts(this, recipient)
                    when {
                        matches.isEmpty() -> jsonResult("error", "No contact/number found for '$recipient'. Check Contacts permission or ask for the number.")
                        matches.size > 1 -> {
                            val opts = matches.joinToString("; ") { "${it.displayName} (${it.label}: ${it.phoneNumber})" }
                            jsonResult("ambiguous", "Multiple contacts matched '$recipient': $opts. Ask the user which one to call.")
                        }
                        else -> {
                            val target = matches.first()
                            safetyGate.request(
                                title = "Call ${target.displayName}",
                                description = "Place a phone call to ${target.displayName} (${target.phoneNumber}).",
                                riskType = "call",
                            ) {
                                val r = CallController.placeCallNumber(this, target.phoneNumber, target.displayName)
                                saveTaskLog("Call ${target.displayName}", "CALL", r.status.name, r.message)
                                r.message
                            }
                            JSONObject()
                                .put("status", "confirmation_required")
                                .put("instruction", "Ask the user verbally: 'Should I call ${target.displayName}?' Call confirm_pending_action ONLY after they clearly say yes.")
                        }
                    }
                }

                "answer_call" -> {
                    val res = CallController.answerCall(this)
                    saveTaskLog("Answer Call", "ANSWER_CALL", res.status.name, res.message)
                    jsonResult(res.status.name, res.message)
                }

                "reject_call" -> {
                    val res = CallController.rejectOrEndCall(this, preferReject = true)
                    saveTaskLog("Reject Call", "REJECT_CALL", res.status.name, res.message)
                    jsonResult(res.status.name, res.message)
                }

                "end_call" -> {
                    if (aiCallMode) {
                        scope.launch {
                            delay(2500L) // Let Neha's closing line finish over speakerphone before hanging up
                            val res = CallController.rejectOrEndCall(this@NehaVoiceService, preferReject = false)
                            saveTaskLog("End Call", "END_CALL", res.status.name, res.message)
                        }
                        jsonResult("ok", "Ending call politely after your goodbye.")
                    } else {
                        val res = CallController.rejectOrEndCall(this, preferReject = false)
                        saveTaskLog("End Call", "END_CALL", res.status.name, res.message)
                        jsonResult(res.status.name, res.message)
                    }
                }

                "set_call_speaker" -> {
                    val res = CallController.setSpeaker(this, argBool("enabled", true))
                    jsonResult(res.status.name, res.message)
                }

                "set_call_mute" -> {
                    val res = CallController.setMuted(this, argBool("muted", true))
                    jsonResult(res.status.name, res.message)
                }

                "toggle_call_hold" -> {
                    val res = CallController.toggleHold()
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

                "read_screen" -> {
                    val a11y = NovaAccessibilityService.instance
                        ?: return jsonResult("permission_required", "NEHA Phone Control Accessibility Service is OFF. Ask user to enable it in Permissions.")
                    jsonResult("ok", a11y.describeInteractiveScreen())
                }

                "tap_element" -> {
                    val label = argStr("text")
                    val a11y = NovaAccessibilityService.instance
                        ?: return jsonResult("permission_required", "Enable NEHA Phone Control Accessibility Service first.")
                    if (NehaSafetyRules.isRiskyUiLabel(label)) {
                        safetyGate.request("Tap \"$label\"", "Confirm tapping sensitive UI element \"$label\".", "risky_tap") {
                            val ok = a11y.clickElementByText(label)
                            if (ok) "Tapped \"$label\"." else "Could not tap \"$label\"."
                        }
                        jsonResult("confirmation_required", "Ask user to confirm tapping \"$label\" before calling confirm_pending_action.")
                    } else {
                        val ok = a11y.clickElementByText(label)
                        jsonResult(if (ok) "ok" else "error", if (ok) "Tapped \"$label\"." else "Element \"$label\" not found.")
                    }
                }

                "long_press_element" -> {
                    val a11y = NovaAccessibilityService.instance
                        ?: return jsonResult("permission_required", "Enable NEHA Phone Control Accessibility Service first.")
                    val ok = a11y.longPressElementByText(argStr("text"))
                    jsonResult(if (ok) "ok" else "error", if (ok) "Long-pressed element." else "Element not found.")
                }

                "scroll_screen" -> {
                    val a11y = NovaAccessibilityService.instance
                        ?: return jsonResult("permission_required", "Enable NEHA Phone Control Accessibility Service first.")
                    val dir = argStr("direction")
                    val ok = a11y.scroll(dir)
                    jsonResult(if (ok) "ok" else "error", if (ok) "Scrolled $dir." else "Scroll $dir failed.")
                }

                "type_text" -> {
                    val a11y = NovaAccessibilityService.instance
                        ?: return jsonResult("permission_required", "Enable NEHA Phone Control Accessibility Service first.")
                    val ok = a11y.typeText(argStr("text"), argStr("target_hint").ifBlank { null })
                    jsonResult(if (ok) "ok" else "error", if (ok) "Entered text (not sent)." else "No editable field found.")
                }

                "navigate_global" -> {
                    val a11y = NovaAccessibilityService.instance
                        ?: return jsonResult("permission_required", "Enable NEHA Phone Control Accessibility Service first.")
                    val action = argStr("action")
                    val ok = a11y.performGlobal(action)
                    jsonResult(if (ok) "ok" else "error", if (ok) "Navigated: $action." else "Navigation failed: $action.")
                }

                "read_notifications" -> {
                    jsonResult("ok", NehaNotificationListenerService.formatSummary())
                }

                "open_notification" -> {
                    val ok = NehaNotificationListenerService.openNotificationByQuery(this, argStr("query"))
                    jsonResult(if (ok) "ok" else "error", if (ok) "Opened notification." else "Matching notification not found or access disabled.")
                }

                "draft_message" -> {
                    val recipient = argStr("recipient")
                    val message = argStr("message")
                    safetyGate.request(
                        title = "Draft message to $recipient",
                        description = "\"$message\"",
                        riskType = "message",
                    ) {
                        val res = deviceControl.openDraftMessage(recipient, message)
                        res.message
                    }
                    jsonResult("confirmation_required", "Ask user to confirm opening the message draft to $recipient before calling confirm_pending_action.")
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
                    saveTaskLog("Reminder: $title", "CREATE_REMINDER", res.status.name, res.message)
                    jsonResult(res.status.name, res.message)
                }

                "list_reminders" -> {
                    val list = reminderManager.remindersFlow.first().filter { !it.isCompleted }
                    val summary = if (list.isEmpty()) {
                        "No active reminders saved."
                    } else {
                        list.take(6).joinToString("; ") { "${it.title} (${ReminderManager.formatTime(it.triggerAtMillis)})" }
                    }
                    jsonResult("ok", summary)
                }

                "save_note" -> {
                    val body = argStr("body").ifBlank { argStr("title") }
                    val title = argStr("title").ifBlank { body.take(36) }
                    if (body.isBlank()) {
                        jsonResult("error", "Note content cannot be empty.")
                    } else {
                        reminderManager.saveNote(title, body)
                        saveTaskLog("Save note $title", "SAVE_NOTE", ActionVerificationStatus.COMPLETED.name, "Saved locally.")
                        jsonResult("ok", "Saved note \"$title\" locally.")
                    }
                }

                "save_memory" -> {
                    val title = argStr("title").ifBlank { "Preference" }
                    val content = argStr("content")
                    if (content.isBlank()) {
                        jsonResult("error", "Memory content cannot be empty.")
                    } else {
                        database.memoryDao().insert(
                            MemoryEntity(
                                category = MemoryCategory.PREFERENCE.name,
                                title = title,
                                content = content,
                            )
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
                    jsonResult("confirmation_required", "Ask user to confirm erasing all saved personal memories before calling confirm_pending_action.")
                }

                "set_alarm" -> {
                    val res = deviceControl.setSystemAlarm(argInt("hour", 7), argInt("minute", 0), argStr("label").ifBlank { "Neha Alarm" })
                    jsonResult(res.status.name, res.message)
                }

                "confirm_pending_action" -> {
                    when (val outcome = safetyGate.confirmFromModelTool()) {
                        is NehaConfirmOutcome.Executed -> jsonResult("ok", outcome.result)
                        is NehaConfirmOutcome.WaitingForUser -> jsonResult(
                            "confirmation_required",
                            "User has NOT confirmed '${outcome.title}' yet. Ask verbally or tell them to tap Confirm on screen.",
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
                    scope.launch {
                        delay(1200L)
                        endLiveAndResumeIfAllowed()
                    }
                    jsonResult("ok", "Ending live conversation and returning to offline standby.")
                }

                else -> jsonResult("error", "Unknown tool: $name")
            }
        } catch (e: Exception) {
            NehaAssistantState.log("Tool", "Error in $name: ${e.message}")
            jsonResult("error", e.message ?: "Tool execution failed")
        }
    }

    private fun startIdleWatchdog() {
        idleWatchJob?.cancel()
        idleWatchJob = scope.launch {
            while (isActive && liveActive && !aiCallMode) {
                delay(2000L)
                val sec = currentPrefs.autoSleepSeconds
                if (sec <= 0) continue
                val phase = NehaAssistantState.state.value.phase
                if (serverInteractionInProgress ||
                    phase == NehaServicePhase.SPEAKING ||
                    phase == NehaServicePhase.ATTENTION_REQUIRED ||
                    phase == NehaServicePhase.CONNECTING_LIVE
                ) {
                    lastActivityMs = System.currentTimeMillis()
                    continue
                }
                if (System.currentTimeMillis() - lastActivityMs > sec * 1000L) {
                    NehaAssistantState.log("Service", "Auto-sleeping after ${sec}s silence; returning to offline wake word")
                    endLiveAndResumeIfAllowed()
                    break
                }
            }
        }
    }

    private suspend fun stopLiveSessionResources() {
        val wasAiCall = aiCallMode
        liveActive = false
        aiCallMode = false
        aiCallIsAutoAnswered = false
        idleWatchJob?.cancel()
        idleWatchJob = null
        aiCallMaxDurationJob?.cancel()
        aiCallMaxDurationJob = null
        val prevPreRoll = preRollCaptureJob
        preRollCaptureJob = null
        val prevLiveMic = liveMicJob
        liveMicJob = null
        cancelAndJoinIfOther(prevPreRoll)
        cancelAndJoinIfOther(prevLiveMic)
        safetyGate.cancel()
        liveManager.disconnect()
        audioEngine.releaseAll(restoreAudioMode = CallController.callState.value.phase == NehaCallPhase.IDLE)
        if (wasAiCall) {
            restorePlaybackStreamAfterAiCall()
        }
        commitBothTranscripts()
        NehaAssistantState.setServiceFlags(liveConnected = false, muted = false, aiCallActive = false)
        NehaAssistantState.setAudioLevel(0f)
    }

    private suspend fun endLiveAndResumeIfAllowed() {
        stopLiveSessionResources()
        if (standbyEnabled && !pausedByUser && !pausedForCall) {
            startOfflineWakeWord()
        } else if (standbyEnabled && pausedForCall) {
            NehaAssistantState.updatePhase(NehaServicePhase.PAUSED, "Mic paused during phone call")
            updateNotification("Mic paused during call")
        } else if (standbyEnabled && pausedByUser) {
            NehaAssistantState.updatePhase(NehaServicePhase.PAUSED, "Listening paused")
            updateNotification("NEHA paused • Tap Resume")
        } else {
            stopEverythingAndExit(isEmergency = false)
        }
    }

    private fun stopEverythingAndExit(isEmergency: Boolean) {
        cancelAutoAnswerCountdown()
        aiCallMaxDurationJob?.cancel()
        aiCallMaxDurationJob = null
        restorePlaybackStreamAfterAiCall()
        standbyEnabled = false
        pausedByUser = false
        pausedForCall = false
        wakeJob?.cancel()
        wakeJob = null
        preRollCaptureJob?.cancel()
        preRollCaptureJob = null
        liveMicJob?.cancel()
        liveMicJob = null
        idleWatchJob?.cancel()
        idleWatchJob = null
        safetyGate.cancel()
        liveActive = false
        aiCallMode = false
        aiCallIsAutoAnswered = false
        scope.launch {
            runCatching { liveManager.disconnect() }
        }
        wakeWordClient.release()
        audioEngine.releaseAll(restoreAudioMode = true)
        releaseWakeLock()
        NehaAssistantState.setServiceFlags(
            running = false,
            standbyEnabled = false,
            paused = false,
            liveConnected = false,
            micActive = false,
            muted = false,
            aiCallActive = false,
        )
        NehaAssistantState.setAudioLevel(0f)
        NehaAssistantState.updatePhase(
            NehaServicePhase.STOPPED,
            if (isEmergency) "Emergency stop executed — mic released" else "Standby stopped",
        )
        lastNotificationText = null
        lastNotificationPaused = null
        if (isEmergency) NehaAssistantState.log("Safety", "EMERGENCY STOP triggered — all audio/AI resources released")
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private suspend fun saveTaskLog(command: String, type: String, status: String, detail: String) {
        runCatching {
            database.taskLogDao().insert(
                TaskLogEntity(
                    command = command,
                    stepsSummary = type,
                    status = status,
                    detail = detail,
                )
            )
        }
    }

    private fun buildLiveSystemPrompt(
        wakePhrase: String?,
        forAiCall: Boolean,
        isAutoAnsweredCall: Boolean = false,
    ): String {
        if (forAiCall) {
            val callerLabel = aiCallCallerName.ifBlank { aiCallCallerNumber.ifBlank { "Unknown Caller" } }
            return AiCallReceptionistHelper.buildAiCallSystemPrompt(
                ownerName = currentPrefs.aiCallOwnerName,
                customNote = currentPrefs.aiCallPersonaNote,
                callerLabel = callerLabel,
                isAutoAnswered = isAutoAnsweredCall,
            )
        }
        val base = """
            You are NEHA, the user's personal hands-free Android 15 AI assistant running on Vivo T2x 5G.
            There is only ONE assistant named NEHA. Both "Hey Neha" and "Neha" activate you.
            Speak naturally and concisely (1–2 short sentences) in Hindi, English, or Hinglish — matching the user's language.
            Use the provided tools for real phone actions: open apps, open settings, volume control (media/ring/alarm/call/notification), ringer silent/vibrate/normal, flashlight, calls (answer/reject/end/speaker/mute/hold/call_contact), notifications, Accessibility screen reading/tapping/scrolling/typing/navigation, reminders, alarms, and device telemetry.
            HONESTY & SAFETY RULES:
            - NEVER claim an action succeeded unless the tool returned "ok" / "COMPLETED". Report permission requirements honestly.
            - ALWAYS ask for explicit verbal confirmation before calling someone, drafting/sending messages, deleting anything, paying, or tapping sensitive buttons (Send/Delete/Pay/Uninstall).
            - Call confirm_pending_action ONLY after the user explicitly confirms ("yes", "haan", "go ahead", "kar do").
            - When the user says stop/bye/sleep/"go to standby", give a brief farewell and call end_conversation.
        """.trimIndent()
        return if (wakePhrase != null) "$base\nActivated by wake phrase: \"$wakePhrase\"." else base
    }

    private fun jsonResult(status: String, message: String): JSONObject = JSONObject()
        .put("status", status)
        .put("result", message)

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java) ?: return
            nm.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    getString(R.string.neha_voice_channel_name),
                    NotificationManager.IMPORTANCE_LOW,
                ).apply {
                    description = getString(R.string.neha_voice_channel_description)
                    setShowBadge(false)
                    enableVibration(false)
                    setSound(null, null)
                }
            )
        }
    }

    private fun promoteToForeground(text: String): Boolean {
        return try {
            lastNotificationText = text
            lastNotificationPaused = pausedByUser
            val notif = buildNotification(text)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceCompat.startForeground(this, NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            } else {
                startForeground(NOTIF_ID, notif)
            }
            true
        } catch (e: Exception) {
            NehaAssistantState.log("Service", "startForeground failed: ${e.message}")
            NehaAssistantState.updatePhase(NehaServicePhase.MIC_UNAVAILABLE, "Open Neha to start listening: ${e.message}")
            false
        }
    }

    private fun updateNotification(text: String? = null, includeCancelAutoAnswer: Boolean = false) {
        val label = text ?: NehaAssistantState.state.value.statusDetail
        if (!includeCancelAutoAnswer && label == lastNotificationText && pausedByUser == lastNotificationPaused) {
            return
        }
        lastNotificationText = label
        lastNotificationPaused = pausedByUser
        runCatching {
            val nm = getSystemService(NotificationManager::class.java)
            nm?.notify(NOTIF_ID, buildNotification(label, includeCancelAutoAnswer))
        }
    }

    private fun buildNotification(text: String, includeCancelAutoAnswer: Boolean = false): Notification {
        val openApp = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val pauseOrResume = servicePendingIntent(1, if (pausedByUser) ACTION_RESUME else ACTION_PAUSE)
        val stop = servicePendingIntent(2, ACTION_EMERGENCY_STOP)

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_nova_notification)
            .setContentTitle("Neha")
            .setContentText(text)
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(openApp)
            .addAction(0, if (pausedByUser) "Resume" else "Pause", pauseOrResume)
            .addAction(0, "Stop", stop)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)

        if (includeCancelAutoAnswer) {
            builder.addAction(0, "Cancel Answer", servicePendingIntent(3, ACTION_CANCEL_AUTO_ANSWER))
        }
        return builder.build()
    }

    private fun servicePendingIntent(reqCode: Int, action: String): PendingIntent {
        return PendingIntent.getService(
            this, reqCode,
            Intent(this, NehaVoiceService::class.java).setAction(action),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    private fun acquireWakeLock() {
        runCatching {
            if (wakeLock?.isHeld == false) {
                wakeLock?.acquire(4 * 60 * 60 * 1000L)
            }
        }
    }

    private fun releaseWakeLock() {
        runCatching {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        }
    }

    private fun hasMicPermission(): Boolean = ContextCompat.checkSelfPermission(
        this, Manifest.permission.RECORD_AUDIO
    ) == PackageManager.PERMISSION_GRANTED

    override fun onDestroy() {
        super.onDestroy()
        unregisterTelephonyFallback()
        cancelAutoAnswerCountdown()
        aiCallMaxDurationJob?.cancel()
        restorePlaybackStreamAfterAiCall()
        callObserverJob?.cancel()
        wakeJob?.cancel()
        preRollCaptureJob?.cancel()
        liveMicJob?.cancel()
        idleWatchJob?.cancel()
        wakeWordClient.release()
        audioEngine.releaseAll(restoreAudioMode = CallController.callState.value.phase == NehaCallPhase.IDLE)
        releaseWakeLock()
        scope.cancel()
    }

    companion object {
        const val CHANNEL_ID = "neha_voice_channel"
        const val NOTIF_ID = 1001

        const val ACTION_START_STANDBY = "com.example.neha.START_STANDBY"
        const val ACTION_PAUSE = "com.example.neha.PAUSE"
        const val ACTION_RESUME = "com.example.neha.RESUME"
        const val ACTION_TALK_NOW = "com.example.neha.TALK_NOW"
        const val ACTION_END_CALL_SESSION = "com.example.neha.END_CALL_SESSION"
        const val ACTION_START_AI_CALL = "com.example.neha.START_AI_CALL"
        const val ACTION_STOP_AI_CALL = "com.example.neha.STOP_AI_CALL"
        const val ACTION_CANCEL_AUTO_ANSWER = "com.example.neha.CANCEL_AUTO_ANSWER"
        const val ACTION_TOGGLE_MUTE = "com.example.neha.TOGGLE_MUTE"
        const val ACTION_SEND_TEXT = "com.example.neha.SEND_TEXT"
        const val ACTION_CONFIRM_PENDING = "com.example.neha.CONFIRM_PENDING"
        const val ACTION_CANCEL_PENDING = "com.example.neha.CANCEL_PENDING"
        const val ACTION_RELOAD_KWS = "com.example.neha.RELOAD_KWS"
        const val ACTION_STOP_ALL = "com.example.neha.STOP_ALL"
        const val ACTION_EMERGENCY_STOP = "com.example.neha.EMERGENCY_STOP"
        const val EXTRA_TEXT = "extra_text"

        fun sendAction(context: Context, action: String, configure: (Intent.() -> Unit)? = null) {
            val intent = Intent(context, NehaVoiceService::class.java).apply {
                this.action = action
                configure?.invoke(this)
            }
            val needsForegroundStart = action == ACTION_START_STANDBY ||
                action == ACTION_RESUME ||
                action == ACTION_TALK_NOW ||
                action == ACTION_START_AI_CALL
            if (needsForegroundStart) {
                ContextCompat.startForegroundService(context, intent)
            } else {
                runCatching { context.startService(intent) }
            }
        }
    }
}
