package com.example.device

import android.app.ActivityManager
import android.app.ActivityOptions
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.example.R
import com.example.automation.NovaAccessibilityService

/**
 * Reliable Activity & PendingIntent launcher for Android 14/15.
 * When called from the background (e.g. NehaVoiceService after "Hey Neha" on the home screen),
 * routes through the bound AccessibilityService context when available and provides a clean
 * tap-to-open notification fallback if Android/OEM Background Activity Launch (BAL) blocks it.
 */
object ActivityLauncherHelper {

    private const val LAUNCH_CHANNEL_ID = "neha_action_launch_channel"
    private const val LAUNCH_NOTIF_BASE_ID = 4100

    fun isAppInForeground(context: Context): Boolean {
        return runCatching {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return false
            val procs = am.runningAppProcesses ?: return false
            procs.any {
                it.processName == context.packageName &&
                    it.importance == ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND
            }
        }.getOrDefault(false)
    }

    data class LaunchOutcome(
        val dispatched: Boolean,
        val usedAccessibilityContext: Boolean,
        val postedTapFallback: Boolean = false,
        val error: String? = null,
    )

    fun launchActivity(
        context: Context,
        intent: Intent,
        fallbackTitle: String? = null,
        fallbackText: String? = null,
    ): LaunchOutcome {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val inForeground = isAppInForeground(context)
        val a11y = NovaAccessibilityService.instance

        if (!inForeground && a11y != null) {
            val viaA11y = runCatching {
                a11y.startActivity(intent)
                true
            }.getOrDefault(false)
            if (viaA11y) {
                return LaunchOutcome(dispatched = true, usedAccessibilityContext = true)
            }
        }

        return try {
            context.startActivity(intent)
            LaunchOutcome(dispatched = true, usedAccessibilityContext = false)
        } catch (e: Throwable) {
            val posted = if (!fallbackTitle.isNullOrBlank()) {
                postTapToOpenNotification(
                    context = context,
                    intent = intent,
                    title = fallbackTitle,
                    text = fallbackText ?: "Tap to open now",
                )
            } else {
                false
            }
            LaunchOutcome(
                dispatched = false,
                usedAccessibilityContext = false,
                postedTapFallback = posted,
                error = e.localizedMessage ?: e.javaClass.simpleName,
            )
        }
    }

    fun sendPendingIntentAllowBal(context: Context, pendingIntent: PendingIntent): Boolean {
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val opts = ActivityOptions.makeBasic()
                    .setPendingIntentBackgroundActivityStartMode(
                        ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
                    )
                    .toBundle()
                pendingIntent.send(context, 0, null, null, null, null, opts)
            } else {
                pendingIntent.send()
            }
            true
        }.getOrDefault(false)
    }

    fun postTapToOpenNotification(
        context: Context,
        intent: Intent,
        title: String,
        text: String,
    ): Boolean {
        return runCatching {
            val nm = context.getSystemService(NotificationManager::class.java) ?: return false
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                nm.createNotificationChannel(
                    NotificationChannel(
                        LAUNCH_CHANNEL_ID,
                        "Neha Quick Open Actions",
                        NotificationManager.IMPORTANCE_HIGH,
                    ).apply {
                        description = "Tap-to-open fallback when Android blocks automatic background launch."
                    }
                )
            }
            val reqCode = LAUNCH_NOTIF_BASE_ID + ((title.hashCode() and 0x7FFF) % 500)
            val pi = PendingIntent.getActivity(
                context,
                reqCode,
                Intent(intent).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val notif = NotificationCompat.Builder(context, LAUNCH_CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_nova_notification)
                .setContentTitle(title)
                .setContentText(text)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setContentIntent(pi)
                .build()
            nm.notify(reqCode, notif)
            true
        }.getOrDefault(false)
    }
}
