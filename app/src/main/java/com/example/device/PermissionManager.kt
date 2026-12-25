package com.example.device

import android.Manifest
import android.accessibilityservice.AccessibilityServiceInfo
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.NotificationManager
import android.app.role.RoleManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.telecom.TelecomManager
import android.view.accessibility.AccessibilityManager
import androidx.core.content.ContextCompat
import com.example.automation.NovaAccessibilityService
import com.example.data.local.SecureKeyStore
import com.example.neha.NehaAssistantState
import com.example.notifications.NehaNotificationListenerService

data class PermissionSnapshot(
    val microphoneGranted: Boolean = false,
    val contactsGranted: Boolean = false,
    val phonePermissionsGranted: Boolean = false,
    val notificationsGranted: Boolean = true,
    val exactAlarmGranted: Boolean = true,
    val accessibilityEnabled: Boolean = false,
    val accessibilityQuarantined: Boolean = false,
    val defaultDialerHeld: Boolean = false,
    val notificationListenerEnabled: Boolean = false,
    val dndAccessGranted: Boolean = false,
    val ignoringBatteryOptimizations: Boolean = false,
    val overlayGranted: Boolean = false,
    val foregroundServiceRunning: Boolean = false,
    val internetConnected: Boolean = false,
    val geminiApiKeyConfigured: Boolean = false,
)

class PermissionManager(private val context: Context) {

    fun getSnapshot(): PermissionSnapshot {
        val mic = hasPerm(Manifest.permission.RECORD_AUDIO)
        val contacts = hasPerm(Manifest.permission.READ_CONTACTS)
        val phoneBase = hasPerm(Manifest.permission.CALL_PHONE) && hasPerm(Manifest.permission.READ_PHONE_STATE)
        val answerCalls = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            hasPerm(Manifest.permission.ANSWER_PHONE_CALLS)
        } else {
            true
        }

        val notif = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            hasPerm(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            true
        }

        val exactAlarm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager)?.canScheduleExactAlarms() ?: false
        } else {
            true
        }

        val dnd = (context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager)
            ?.isNotificationPolicyAccessGranted ?: false

        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val ignoringBattery = pm?.isIgnoringBatteryOptimizations(context.packageName) ?: false
        val overlayOk = canDrawOverlays()

        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val online = cm?.activeNetwork?.let { cm.getNetworkCapabilities(it) }
            ?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true

        val hasApiKey = runCatching {
            SecureKeyStore(context).hasApiKey()
        }.getOrDefault(false)

        val a11yBound = isAccessibilityServiceEnabled()
        val a11yQuarantined = !a11yBound && isAccessibilityEnabledInSettings()

        return PermissionSnapshot(
            microphoneGranted = mic,
            contactsGranted = contacts,
            phonePermissionsGranted = phoneBase && answerCalls,
            notificationsGranted = notif,
            exactAlarmGranted = exactAlarm,
            accessibilityEnabled = a11yBound,
            accessibilityQuarantined = a11yQuarantined,
            defaultDialerHeld = isDefaultDialer(),
            notificationListenerEnabled = isNotificationListenerEnabled(),
            dndAccessGranted = dnd,
            ignoringBatteryOptimizations = ignoringBattery,
            overlayGranted = overlayOk,
            foregroundServiceRunning = NehaAssistantState.state.value.isServiceRunning,
            internetConnected = online,
            geminiApiKeyConfigured = hasApiKey,
        )
    }

    fun isAccessibilityServiceEnabled(): Boolean {
        return runCatching {
            val am = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
                ?: return false
            val enabledServices = am.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
            val targetClass = NovaAccessibilityService::class.java.name
            enabledServices.any { info ->
                val si = info.resolveInfo?.serviceInfo
                si != null && si.packageName == context.packageName && si.name == targetClass
            }
        }.getOrDefault(false)
    }

    fun isAccessibilityEnabledInSettings(): Boolean {
        return runCatching {
            val raw = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
            ).orEmpty()
            val expected = ComponentName(context, NovaAccessibilityService::class.java).flattenToString()
            val shortExpected = ComponentName(context, NovaAccessibilityService::class.java).flattenToShortString()
            raw.split(':').any { entry ->
                entry.equals(expected, ignoreCase = true) || entry.equals(shortExpected, ignoreCase = true)
            }
        }.getOrDefault(false)
    }

    fun isDefaultDialer(): Boolean {
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val rm = context.getSystemService(RoleManager::class.java)
                rm?.isRoleHeld(RoleManager.ROLE_DIALER) == true
            } else {
                val tm = context.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager
                tm?.defaultDialerPackage == context.packageName
            }
        }.getOrDefault(false)
    }

    fun isNotificationListenerEnabled(): Boolean {
        return runCatching {
            val enabled = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners").orEmpty()
            val expected = ComponentName(context, NehaNotificationListenerService::class.java).flattenToString()
            enabled.contains(expected)
        }.getOrDefault(false)
    }

    fun createDefaultDialerRequestIntent(): Intent? {
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val rm = context.getSystemService(RoleManager::class.java)
                if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_DIALER)) {
                    rm.createRequestRoleIntent(RoleManager.ROLE_DIALER)
                } else {
                    null
                }
            } else {
                @Suppress("DEPRECATION")
                Intent(TelecomManager.ACTION_CHANGE_DEFAULT_DIALER).putExtra(
                    TelecomManager.EXTRA_CHANGE_DEFAULT_DIALER_PACKAGE_NAME,
                    context.packageName,
                )
            }
        }.getOrNull()
    }

    fun openAppSettings(): Boolean = startSettingsIntent(
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", context.packageName, null)
        }
    )

    fun openNotificationSettings(): Boolean = startSettingsIntent(
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            }
        } else {
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.fromParts("package", context.packageName, null)
            }
        }
    )

    fun openNotificationListenerSettings(): Boolean =
        startSettingsIntent(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))

    fun openDndSettings(): Boolean =
        startSettingsIntent(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))

    fun openExactAlarmSettings(): Boolean {
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                data = Uri.fromParts("package", context.packageName, null)
            }
        } else {
            Intent(Settings.ACTION_SETTINGS)
        }
        return startSettingsIntent(intent)
    }

    fun openAccessibilitySettings(): Boolean =
        startSettingsIntent(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))

    fun canDrawOverlays(): Boolean = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            Settings.canDrawOverlays(context)
        } else {
            true
        }
    }.getOrDefault(false)

    fun openOverlaySettings(): Boolean = startSettingsIntent(
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.fromParts("package", context.packageName, null),
            )
        } else {
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.fromParts("package", context.packageName, null)
            }
        }
    )

    @SuppressLint("BatteryLife")
    fun openBatterySettings(): Boolean =
        startSettingsIntent(
            Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                data = Uri.fromParts("package", context.packageName, null)
            }
        ) || startSettingsIntent(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) ||
            startSettingsIntent(Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS))

    private fun hasPerm(permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    private fun startSettingsIntent(intent: Intent): Boolean = runCatching {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        true
    }.getOrDefault(false)
}
