package com.example.notifications

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class ReadableNotification(
    val key: String,
    val packageName: String,
    val appLabel: String,
    val title: String,
    val text: String,
    val postedAtMs: Long,
    val contentIntent: PendingIntent?,
)

/**
 * Opt-in NotificationListenerService allowing NEHA to summarize recent non-sensitive
 * notifications and open their destination when explicitly authorized in Android Settings.
 */
class NehaNotificationListenerService : NotificationListenerService() {

    override fun onListenerConnected() {
        super.onListenerConnected()
        _isConnected.value = true
        refreshActiveNotifications()
    }

    override fun onListenerDisconnected() {
        _isConnected.value = false
        super.onListenerDisconnected()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        if (sbn.packageName == packageName) return
        if (sbn.isOngoing) return
        val item = toReadable(sbn) ?: return
        _recent.update { current ->
            (listOf(item) + current.filterNot { it.key == item.key }).take(30)
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        if (sbn == null) return
        _recent.update { list -> list.filterNot { it.key == sbn.key } }
    }

    private fun refreshActiveNotifications() {
        val items = runCatching {
            activeNotifications
                ?.filter { !it.isOngoing && it.packageName != packageName }
                ?.mapNotNull { toReadable(it) }
                ?.sortedByDescending { it.postedAtMs }
                ?.take(30)
                .orEmpty()
        }.getOrDefault(emptyList())
        _recent.value = items
    }

    private fun toReadable(sbn: StatusBarNotification): ReadableNotification? {
        val extras = sbn.notification.extras ?: return null
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.trim().orEmpty()
        val text = bigText.ifBlank {
            extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
        }
        if (title.isBlank() && text.isBlank()) return null

        val appLabel = runCatching {
            val ai = packageManager.getApplicationInfo(sbn.packageName, 0)
            packageManager.getApplicationLabel(ai).toString()
        }.getOrDefault(sbn.packageName)

        return ReadableNotification(
            key = sbn.key,
            packageName = sbn.packageName,
            appLabel = appLabel,
            title = title.take(100),
            text = text.take(260),
            postedAtMs = sbn.postTime,
            contentIntent = sbn.notification.contentIntent,
        )
    }

    companion object {
        private val _isConnected = MutableStateFlow(false)
        val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

        private val _recent = MutableStateFlow<List<ReadableNotification>>(emptyList())
        val recent: StateFlow<List<ReadableNotification>> = _recent.asStateFlow()

        private val fmt = SimpleDateFormat("hh:mm a", Locale.US)

        fun formatSummary(limit: Int = 8): String {
            val list = _recent.value
            if (list.isEmpty()) {
                return if (_isConnected.value) {
                    "No recent notifications right now."
                } else {
                    "Notification access is not enabled yet. Enable 'NEHA Notification Reader' in Android Settings."
                }
            }
            return list.take(limit).joinToString("\n") { n ->
                val who = n.title.ifBlank { n.appLabel }
                val body = if (n.text.isNotBlank()) ": ${n.text}" else ""
                "• [${n.appLabel} ${fmt.format(Date(n.postedAtMs))}] $who$body"
            }
        }

        fun openNotificationByQuery(context: Context, query: String): Boolean {
            val q = query.trim().lowercase(Locale.ROOT)
            if (q.isEmpty()) return false
            val match = _recent.value.firstOrNull {
                it.appLabel.lowercase(Locale.ROOT).contains(q) ||
                    it.title.lowercase(Locale.ROOT).contains(q) ||
                    it.text.lowercase(Locale.ROOT).contains(q)
            } ?: return false
            val intent = match.contentIntent ?: return false
            return com.example.device.ActivityLauncherHelper.sendPendingIntentAllowBal(context, intent)
        }
    }
}
