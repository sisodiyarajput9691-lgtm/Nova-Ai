package com.example.telecom

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.TelecomManager
import android.telecom.VideoProfile
import android.telephony.TelephonyManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.R
import com.example.ai.ExecutionResult
import com.example.data.local.ActionVerificationStatus
import com.example.neha.NehaAssistantState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class NehaCallPhase(val label: String) {
    IDLE("No active call"),
    RINGING("Incoming call"),
    DIALING("Calling…"),
    ACTIVE("Active call"),
    HOLDING("On hold"),
    DISCONNECTED("Call ended"),
}

data class NehaCallUiState(
    val phase: NehaCallPhase = NehaCallPhase.IDLE,
    val callerName: String = "",
    val callerNumber: String = "",
    val isKnownContact: Boolean = false,
    val isSpeakerOn: Boolean = false,
    val isMuted: Boolean = false,
    val isHoldSupported: Boolean = false,
    val inCallServiceBound: Boolean = false,
    val lastMissedCaller: String? = null,
    val callConnectedAtMs: Long = 0L,
)

/**
 * Shared Telecom call controller bridged to NehaInCallService (Default Dialer role).
 * Honestly reports permission or role limitations instead of faking call control.
 */
object CallController {

    private const val CALL_CHANNEL_ID = "neha_call_channel"
    private const val MISSED_CALL_NOTIF_ID = 2002

    private val _callState = MutableStateFlow(NehaCallUiState())
    val callState: StateFlow<NehaCallUiState> = _callState.asStateFlow()

    @Volatile
    private var inCallService: NehaInCallService? = null

    @Volatile
    private var currentCall: Call? = null

    @Volatile
    private var sawActiveForCurrentCall = false

    private val callCallback = object : Call.Callback() {
        override fun onStateChanged(call: Call, state: Int) {
            if (call !== currentCall) return
            syncCallState(call, state)
        }

        override fun onDetailsChanged(call: Call, details: Call.Details) {
            if (call !== currentCall) return
            syncCallState(call, currentAndroidCallState(call))
        }
    }

    fun attachService(service: NehaInCallService) {
        inCallService = service
        _callState.update { it.copy(inCallServiceBound = true) }
        NehaAssistantState.log("Telecom", "NehaInCallService attached (Default Dialer active)")
    }

    fun detachService(service: NehaInCallService) {
        if (inCallService === service) {
            inCallService = null
            _callState.update { it.copy(inCallServiceBound = false) }
            NehaAssistantState.log("Telecom", "NehaInCallService detached")
        }
    }

    fun onCallAdded(context: Context, call: Call) {
        currentCall?.unregisterCallback(callCallback)
        currentCall = call
        sawActiveForCurrentCall = false
        call.registerCallback(callCallback)
        syncCallState(call, currentAndroidCallState(call), context)
    }

    fun onCallRemoved(context: Context, call: Call) {
        call.unregisterCallback(callCallback)
        if (call === currentCall) {
            val prev = _callState.value
            if (prev.phase == NehaCallPhase.RINGING && !sawActiveForCurrentCall) {
                val missedLabel = prev.callerName.ifBlank { prev.callerNumber.ifBlank { "Unknown caller" } }
                _callState.update { it.copy(lastMissedCaller = missedLabel) }
                postMissedCallNotification(context, missedLabel)
            }
            currentCall = null
            sawActiveForCurrentCall = false
            _callState.update {
                it.copy(
                    phase = NehaCallPhase.IDLE,
                    callerName = "",
                    callerNumber = "",
                    isKnownContact = false,
                    isHoldSupported = false,
                    isSpeakerOn = false,
                    isMuted = false,
                    callConnectedAtMs = 0L,
                )
            }
            NehaAssistantState.log("Telecom", "Call removed; state returned to IDLE")
        }
    }

    fun onAudioStateChanged(audioState: CallAudioState) {
        _callState.update {
            it.copy(
                isSpeakerOn = audioState.route == CallAudioState.ROUTE_SPEAKER,
                isMuted = audioState.isMuted,
            )
        }
    }

    /**
     * Fallback listener path used by [com.example.neha.NehaVoiceService] when Neha is NOT
     * set as Default Dialer (so [NehaInCallService] is not bound). Never overrides active InCallService state.
     */
    fun onTelephonyCallStateChanged(context: Context, state: Int, incomingNumber: String? = null) {
        if (inCallService != null || currentCall != null) return

        val mapped = when (state) {
            TelephonyManager.CALL_STATE_RINGING -> NehaCallPhase.RINGING
            TelephonyManager.CALL_STATE_OFFHOOK -> {
                val prev = _callState.value.phase
                if (prev == NehaCallPhase.RINGING || prev == NehaCallPhase.ACTIVE) {
                    sawActiveForCurrentCall = true
                    NehaCallPhase.ACTIVE
                } else {
                    NehaCallPhase.ACTIVE
                }
            }
            else -> NehaCallPhase.IDLE
        }

        val cleanNumber = incomingNumber?.trim().orEmpty()
        val resolvedName = if (cleanNumber.isNotEmpty()) {
            runCatching { ContactsHelper.lookupDisplayNameByNumber(context, cleanNumber) }.getOrNull().orEmpty()
        } else {
            ""
        }

        _callState.update { prev ->
            if (mapped == NehaCallPhase.IDLE) {
                sawActiveForCurrentCall = false
                prev.copy(
                    phase = NehaCallPhase.IDLE,
                    callerName = "",
                    callerNumber = "",
                    isKnownContact = false,
                    isHoldSupported = false,
                    isSpeakerOn = false,
                    isMuted = false,
                    callConnectedAtMs = 0L,
                )
            } else {
                val num = cleanNumber.ifBlank { prev.callerNumber }
                val name = resolvedName.ifBlank { prev.callerName }
                prev.copy(
                    phase = mapped,
                    callerName = name,
                    callerNumber = num,
                    isKnownContact = if (cleanNumber.isNotEmpty()) resolvedName.isNotBlank() else prev.isKnownContact,
                    callConnectedAtMs = if (mapped == NehaCallPhase.ACTIVE && prev.callConnectedAtMs == 0L) {
                        System.currentTimeMillis()
                    } else {
                        prev.callConnectedAtMs
                    },
                )
            }
        }
        NehaAssistantState.log("Telecom", "Telephony fallback state -> ${mapped.name}")
    }

    @Suppress("DEPRECATION")
    private fun currentAndroidCallState(call: Call): Int {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            call.details.state
        } else {
            call.state
        }
    }

    private fun syncCallState(call: Call, androidState: Int, ctx: Context? = inCallService) {
        val number = call.details.handle?.schemeSpecificPart.orEmpty()
        val displayFromDetails = call.details.callerDisplayName?.takeIf { it.isNotBlank() }
        val contactMatch = ctx?.let { ContactsHelper.lookupDisplayNameByNumber(it, number) }?.takeIf { it.isNotBlank() }
        val resolvedName = displayFromDetails ?: contactMatch ?: ""
        val isKnown = contactMatch != null
        val holdSupported = (call.details.callCapabilities and Call.Details.CAPABILITY_HOLD) != 0

        val mapped = when (androidState) {
            Call.STATE_RINGING -> NehaCallPhase.RINGING
            Call.STATE_DIALING, Call.STATE_CONNECTING -> NehaCallPhase.DIALING
            Call.STATE_ACTIVE -> {
                sawActiveForCurrentCall = true
                NehaCallPhase.ACTIVE
            }
            Call.STATE_HOLDING -> NehaCallPhase.HOLDING
            Call.STATE_DISCONNECTED, Call.STATE_DISCONNECTING -> NehaCallPhase.DISCONNECTED
            else -> _callState.value.phase
        }

        _callState.update { prev ->
            prev.copy(
                phase = mapped,
                callerName = resolvedName.ifBlank { prev.callerName },
                callerNumber = number.ifBlank { prev.callerNumber },
                isKnownContact = isKnown || prev.isKnownContact,
                isHoldSupported = holdSupported,
                callConnectedAtMs = if (mapped == NehaCallPhase.ACTIVE && prev.callConnectedAtMs == 0L) {
                    System.currentTimeMillis()
                } else {
                    prev.callConnectedAtMs
                },
            )
        }
        NehaAssistantState.log("Telecom", "Call state -> ${mapped.name} (${resolvedName.ifBlank { number.ifBlank { "unknown" } }})")
    }

    @SuppressLint("MissingPermission")
    fun answerCall(context: Context): ExecutionResult {
        val call = currentCall
        if (call != null && _callState.value.phase == NehaCallPhase.RINGING) {
            call.answer(VideoProfile.STATE_AUDIO_ONLY)
            return ExecutionResult(ActionVerificationStatus.ATTEMPTED, "Answering incoming call via Telecom InCallService.")
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && hasPerm(context, Manifest.permission.ANSWER_PHONE_CALLS)) {
            val tm = context.getSystemService(Context.TELECOM_SERVICE) as TelecomManager
            return runCatching {
                tm.acceptRingingCall()
                ExecutionResult(ActionVerificationStatus.ATTEMPTED, "Sent answer request via TelecomManager.")
            }.getOrElse {
                ExecutionResult(ActionVerificationStatus.FAILED, "Could not answer call: ${it.message}")
            }
        }
        return ExecutionResult(
            status = ActionVerificationStatus.AWAITING_PERMISSION,
            message = "Set Alexa as Default Dialer (or grant Answer Phone Calls) to answer incoming calls by voice.",
            permissionAction = "DIALER",
        )
    }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    fun rejectOrEndCall(context: Context, preferReject: Boolean): ExecutionResult {
        val call = currentCall
        if (call != null) {
            return if (_callState.value.phase == NehaCallPhase.RINGING && preferReject) {
                call.reject(false, null)
                ExecutionResult(ActionVerificationStatus.ATTEMPTED, "Rejected incoming call via InCallService.")
            } else {
                call.disconnect()
                ExecutionResult(ActionVerificationStatus.ATTEMPTED, "Ended call via InCallService.")
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && hasPerm(context, Manifest.permission.ANSWER_PHONE_CALLS)) {
            val tm = context.getSystemService(Context.TELECOM_SERVICE) as TelecomManager
            val ended = runCatching { tm.endCall() }.getOrDefault(false)
            return if (ended) {
                ExecutionResult(ActionVerificationStatus.COMPLETED, "Verified: Ended call via TelecomManager.")
            } else {
                ExecutionResult(ActionVerificationStatus.FAILED, "No active/ringing call could be ended.")
            }
        }
        return ExecutionResult(
            status = ActionVerificationStatus.AWAITING_PERMISSION,
            message = "Set Alexa as Default Dialer or grant Phone permissions to reject/end calls.",
            permissionAction = "DIALER",
        )
    }

    fun setSpeaker(context: Context, enable: Boolean): ExecutionResult {
        val svc = inCallService
        if (svc != null && currentCall != null) {
            val route = if (enable) CallAudioState.ROUTE_SPEAKER else CallAudioState.ROUTE_WIRED_OR_EARPIECE
            svc.setAudioRoute(route)
            return ExecutionResult(
                status = ActionVerificationStatus.ATTEMPTED,
                message = "Call speaker turned ${if (enable) "ON" else "OFF"} via InCallService.",
            )
        }
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        @Suppress("DEPRECATION")
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (enable) {
                    val speaker = audio.availableCommunicationDevices
                        .firstOrNull { it.type == android.media.AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
                    if (speaker != null) audio.setCommunicationDevice(speaker)
                } else {
                    audio.clearCommunicationDevice()
                }
            }
            audio.isSpeakerphoneOn = enable
            val actual = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                audio.communicationDevice?.type == android.media.AudioDeviceInfo.TYPE_BUILTIN_SPEAKER || audio.isSpeakerphoneOn
            } else {
                audio.isSpeakerphoneOn
            }
            ExecutionResult(
                status = if (actual == enable) ActionVerificationStatus.COMPLETED else ActionVerificationStatus.ATTEMPTED,
                message = "Speakerphone is now ${if (actual) "ON" else "OFF"}.",
            )
        }.getOrElse {
            ExecutionResult(ActionVerificationStatus.FAILED, "Could not switch speakerphone: ${it.message}")
        }
    }

    fun setMuted(context: Context, muted: Boolean): ExecutionResult {
        val svc = inCallService
        if (svc != null && currentCall != null) {
            svc.setMuted(muted)
            return ExecutionResult(
                status = ActionVerificationStatus.ATTEMPTED,
                message = "Call microphone ${if (muted) "muted" else "unmuted"} via InCallService.",
            )
        }
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        return runCatching {
            audio.isMicrophoneMute = muted
            val actual = audio.isMicrophoneMute
            ExecutionResult(
                status = if (actual == muted) ActionVerificationStatus.COMPLETED else ActionVerificationStatus.ATTEMPTED,
                message = "Microphone ${if (actual) "muted" else "unmuted"}.",
            )
        }.getOrElse {
            ExecutionResult(ActionVerificationStatus.FAILED, "Could not change mic mute: ${it.message}")
        }
    }

    fun toggleHold(): ExecutionResult {
        val call = currentCall ?: return ExecutionResult(ActionVerificationStatus.FAILED, "No active call to hold.")
        val phase = _callState.value.phase
        return if (phase == NehaCallPhase.HOLDING) {
            call.unhold()
            ExecutionResult(ActionVerificationStatus.ATTEMPTED, "Resuming call from hold.")
        } else if (phase == NehaCallPhase.ACTIVE) {
            if (!_callState.value.isHoldSupported) {
                return ExecutionResult(ActionVerificationStatus.UNSUPPORTED, "Hold is not supported by this carrier/call.")
            }
            call.hold()
            ExecutionResult(ActionVerificationStatus.ATTEMPTED, "Putting call on hold.")
        } else {
            ExecutionResult(ActionVerificationStatus.FAILED, "Call is not active.")
        }
    }

    @SuppressLint("MissingPermission")
    fun placeCallNumber(context: Context, number: String, displayName: String = number): ExecutionResult {
        val clean = number.filter { it.isDigit() || it == '+' }
        if (clean.isEmpty()) {
            return ExecutionResult(ActionVerificationStatus.FAILED, "Invalid phone number.")
        }
        val uri = Uri.fromParts("tel", clean, null)
        return if (hasPerm(context, Manifest.permission.CALL_PHONE)) {
            runCatching {
                val tm = context.getSystemService(Context.TELECOM_SERVICE) as TelecomManager
                tm.placeCall(uri, Bundle())
                ExecutionResult(ActionVerificationStatus.ATTEMPTED, "Calling $displayName ($clean) via Android Telecom.")
            }.getOrElse {
                // Fallback to ACTION_CALL intent via BAL-aware launcher
                val outcome = com.example.device.ActivityLauncherHelper.launchActivity(
                    context = context,
                    intent = Intent(Intent.ACTION_CALL, uri),
                    fallbackTitle = "Call $displayName",
                    fallbackText = "Tap to call $clean",
                )
                if (outcome.dispatched) {
                    ExecutionResult(ActionVerificationStatus.ATTEMPTED, "Calling $displayName ($clean).")
                } else {
                    ExecutionResult(ActionVerificationStatus.FAILED, "Call failed: ${outcome.error ?: "Blocked by Android"}")
                }
            }
        } else {
            val outcome = com.example.device.ActivityLauncherHelper.launchActivity(
                context = context,
                intent = Intent(Intent.ACTION_DIAL, uri),
                fallbackTitle = "Dial $displayName",
                fallbackText = "Tap to dial $clean",
            )
            if (outcome.dispatched) {
                ExecutionResult(
                    ActionVerificationStatus.ATTEMPTED,
                    "Opened dialer for $displayName ($clean). Grant Call Phone permission for direct dialing.",
                    permissionAction = "PHONE",
                )
            } else {
                ExecutionResult(ActionVerificationStatus.FAILED, "Could not open dialer: ${outcome.error ?: "Blocked by Android"}")
            }
        }
    }

    private fun postMissedCallNotification(context: Context, caller: String) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(
                NotificationChannel(
                    CALL_CHANNEL_ID,
                    context.getString(R.string.neha_call_channel_name),
                    NotificationManager.IMPORTANCE_DEFAULT,
                )
            )
        }
        val openDialer = PendingIntent.getActivity(
            context,
            MISSED_CALL_NOTIF_ID,
            Intent(context, NehaDialerActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notif = NotificationCompat.Builder(context, CALL_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_nova_notification)
            .setContentTitle("Missed call")
            .setContentText(caller)
            .setAutoCancel(true)
            .setContentIntent(openDialer)
            .build()
        runCatching { nm.notify(MISSED_CALL_NOTIF_ID, notif) }
    }

    private fun hasPerm(context: Context, perm: String): Boolean =
        ContextCompat.checkSelfPermission(context, perm) == PackageManager.PERMISSION_GRANTED
}
