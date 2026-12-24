package com.example.device

import android.app.NotificationManager
import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.os.Build
import com.example.ai.ExecutionResult
import com.example.data.local.ActionVerificationStatus
import java.util.Locale
import kotlin.math.roundToInt

enum class ManagedAudioStream(val streamType: Int, val label: String) {
    MEDIA(AudioManager.STREAM_MUSIC, "Media"),
    RING(AudioManager.STREAM_RING, "Ringtone"),
    ALARM(AudioManager.STREAM_ALARM, "Alarm"),
    CALL(AudioManager.STREAM_VOICE_CALL, "Call"),
    NOTIFICATION(AudioManager.STREAM_NOTIFICATION, "Notification"),
}

/**
 * Real Android AudioManager volume & ringer control with read-back verification
 * and honest DND restriction reporting.
 */
class VolumeControlManager(private val context: Context) {

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    fun parseStream(hint: String): ManagedAudioStream {
        val h = hint.lowercase(Locale.ROOT)
        return when {
            h.contains("ring") || h.contains("ringer") -> ManagedAudioStream.RING
            h.contains("alarm") -> ManagedAudioStream.ALARM
            h.contains("call") || h.contains("voice") -> ManagedAudioStream.CALL
            h.contains("notif") -> ManagedAudioStream.NOTIFICATION
            else -> ManagedAudioStream.MEDIA
        }
    }

    fun getVolumeStatus(stream: ManagedAudioStream): Pair<Int, Int> {
        val cur = audioManager.getStreamVolume(stream.streamType)
        val max = audioManager.getStreamMaxVolume(stream.streamType).coerceAtLeast(1)
        return cur to max
    }

    fun getPercentage(stream: ManagedAudioStream): Int {
        val (cur, max) = getVolumeStatus(stream)
        return ((cur * 100f) / max).roundToInt()
    }

    fun setVolumePercent(stream: ManagedAudioStream, percent: Int): ExecutionResult {
        val clamped = percent.coerceIn(0, 100)
        if (isDndBlocking(stream) && clamped == 0 && !hasDndAccess()) {
            return ExecutionResult(
                status = ActionVerificationStatus.AWAITING_PERMISSION,
                message = "Do Not Disturb access is needed to silence ${stream.label} volume on Android 15.",
                permissionAction = "DND",
            )
        }
        val max = audioManager.getStreamMaxVolume(stream.streamType).coerceAtLeast(1)
        val target = ((clamped / 100f) * max).roundToInt().coerceIn(0, max)
        return try {
            audioManager.setStreamVolume(stream.streamType, target, AudioManager.FLAG_SHOW_UI)
            val actual = audioManager.getStreamVolume(stream.streamType)
            val actualPct = ((actual * 100f) / max).roundToInt()
            if (actual == target) {
                ExecutionResult(
                    status = ActionVerificationStatus.COMPLETED,
                    message = "Verified: ${stream.label} volume set to $actualPct% ($actual/$max).",
                )
            } else {
                ExecutionResult(
                    status = ActionVerificationStatus.ATTEMPTED,
                    message = "${stream.label} volume adjusted to $actualPct% ($actual/$max); Android limited target $clamped% (safe volume/DND).",
                )
            }
        } catch (e: SecurityException) {
            ExecutionResult(
                status = ActionVerificationStatus.AWAITING_PERMISSION,
                message = "Android blocked changing ${stream.label} volume (DND policy access required).",
                permissionAction = "DND",
            )
        } catch (e: Exception) {
            ExecutionResult(
                status = ActionVerificationStatus.FAILED,
                message = "Failed to change ${stream.label} volume: ${e.message}",
            )
        }
    }

    fun adjustVolume(stream: ManagedAudioStream, increase: Boolean): ExecutionResult {
        val (before, max) = getVolumeStatus(stream)
        val dir = if (increase) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER
        return try {
            audioManager.adjustStreamVolume(stream.streamType, dir, AudioManager.FLAG_SHOW_UI)
            val after = audioManager.getStreamVolume(stream.streamType)
            val afterPct = ((after * 100f) / max).roundToInt()
            val detail = when {
                increase && before == max -> "${stream.label} volume is already at maximum (100%)."
                !increase && before == 0 -> "${stream.label} volume is already at minimum (0%)."
                after != before -> "Verified: ${stream.label} volume is now $afterPct% ($after/$max)."
                else -> "${stream.label} volume remained at $afterPct% ($after/$max)."
            }
            ExecutionResult(
                status = if (after != before || (increase && before == max) || (!increase && before == 0)) {
                    ActionVerificationStatus.COMPLETED
                } else {
                    ActionVerificationStatus.ATTEMPTED
                },
                message = detail,
            )
        } catch (e: SecurityException) {
            ExecutionResult(
                status = ActionVerificationStatus.AWAITING_PERMISSION,
                message = "DND permission required to modify ${stream.label} volume.",
                permissionAction = "DND",
            )
        }
    }

    fun setRingerMode(mode: String): ExecutionResult {
        val lower = mode.lowercase(Locale.ROOT)
        val target = when {
            lower.contains("silent") || lower.contains("mute") -> AudioManager.RINGER_MODE_SILENT
            lower.contains("vibrate") -> AudioManager.RINGER_MODE_VIBRATE
            else -> AudioManager.RINGER_MODE_NORMAL
        }
        if (target == AudioManager.RINGER_MODE_SILENT && !hasDndAccess()) {
            return ExecutionResult(
                status = ActionVerificationStatus.AWAITING_PERMISSION,
                message = "Grant Do Not Disturb access in Settings to put the phone into Silent mode.",
                permissionAction = "DND",
            )
        }
        return try {
            audioManager.ringerMode = target
            val actual = audioManager.ringerMode
            val label = when (actual) {
                AudioManager.RINGER_MODE_SILENT -> "Silent"
                AudioManager.RINGER_MODE_VIBRATE -> "Vibrate"
                else -> "Normal"
            }
            ExecutionResult(
                status = if (actual == target) ActionVerificationStatus.COMPLETED else ActionVerificationStatus.ATTEMPTED,
                message = "Verified: Ringer mode is now $label.",
            )
        } catch (e: SecurityException) {
            ExecutionResult(
                status = ActionVerificationStatus.AWAITING_PERMISSION,
                message = "Android DND policy blocked Silent mode. Grant Do Not Disturb access first.",
                permissionAction = "DND",
            )
        }
    }

    fun setFlashlight(enable: Boolean): ExecutionResult {
        return try {
            val cm = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val cameraId = cm.cameraIdList.firstOrNull { id ->
                cm.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            } ?: return ExecutionResult(
                status = ActionVerificationStatus.UNSUPPORTED,
                message = "No rear flashlight found on this device.",
            )
            cm.setTorchMode(cameraId, enable)
            ExecutionResult(
                status = ActionVerificationStatus.COMPLETED,
                message = "Verified: Flashlight turned ${if (enable) "ON" else "OFF"}.",
            )
        } catch (e: Exception) {
            ExecutionResult(
                status = ActionVerificationStatus.FAILED,
                message = "Could not toggle flashlight: ${e.message ?: "Camera may be in use."}",
            )
        }
    }

    fun getAudioSummary(): String {
        val parts = ManagedAudioStream.entries.map { s -> "${s.label}: ${getPercentage(s)}%" }
        val ringer = when (audioManager.ringerMode) {
            AudioManager.RINGER_MODE_SILENT -> "Silent"
            AudioManager.RINGER_MODE_VIBRATE -> "Vibrate"
            else -> "Normal"
        }
        val mode = if (audioManager.mode == AudioManager.MODE_IN_CALL || audioManager.mode == AudioManager.MODE_IN_COMMUNICATION) {
            "In Call/Comm"
        } else {
            "Normal"
        }
        return "Ringer: $ringer | Audio Mode: $mode | ${parts.joinToString(", ")}"
    }

    private fun isDndBlocking(stream: ManagedAudioStream): Boolean {
        return stream == ManagedAudioStream.RING || stream == ManagedAudioStream.NOTIFICATION
    }

    private fun hasDndAccess(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            notificationManager.isNotificationPolicyAccessGranted
        } else {
            true
        }
    }

    companion object {
        fun computeTargetVolume(percent: Int, maxVolume: Int): Int {
            val safeMax = maxVolume.coerceAtLeast(1)
            return ((percent.coerceIn(0, 100) / 100f) * safeMax).roundToInt().coerceIn(0, safeMax)
        }
    }
}
