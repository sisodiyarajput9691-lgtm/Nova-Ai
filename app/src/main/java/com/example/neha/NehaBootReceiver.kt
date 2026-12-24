package com.example.neha

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R

/**
 * Android 14/15 prohibits starting a `microphone` foreground service directly from
 * a background BOOT_COMPLETED broadcast. Instead, post a clean notification so the
 * user can tap once to resume offline "Hey Neha" / "Neha" listening legally.
 */
class NehaBootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_LOCKED_BOOT_COMPLETED) return

        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(
                NotificationChannel(
                    NehaVoiceService.CHANNEL_ID,
                    context.getString(R.string.neha_voice_channel_name),
                    NotificationManager.IMPORTANCE_LOW,
                )
            )
        }

        val tapIntent = PendingIntent.getActivity(
            context,
            9001,
            Intent(context, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                putExtra(MainActivity.EXTRA_START_STANDBY, true)
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        val notif = NotificationCompat.Builder(context, NehaVoiceService.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_nova_notification)
            .setContentTitle("NEHA AI ready after reboot")
            .setContentText("Tap to resume offline \"Hey Neha\" / \"Neha\" listening.")
            .setAutoCancel(true)
            .setContentIntent(tapIntent)
            .build()

        runCatching { nm.notify(9001, notif) }
    }
}
