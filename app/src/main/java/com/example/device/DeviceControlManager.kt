package com.example.device

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.AlarmClock
import android.provider.Settings
import com.example.BuildConfig
import com.example.ai.ExecutionResult
import com.example.data.local.ActionVerificationStatus
import java.net.URLEncoder
import java.util.Locale

data class InstalledAppInfo(
    val label: String,
    val packageName: String
)

data class DeviceTelemetry(
    val deviceModel: String,
    val manufacturer: String,
    val androidVersion: String,
    val sdkInt: Int,
    val batteryPercent: Int,
    val isCharging: Boolean,
    val availableStorageGb: Float,
    val totalStorageGb: Float,
    val networkStatus: String,
    val isOnline: Boolean,
    val appVersion: String
)

class DeviceControlManager(private val context: Context) {

    private val appAliases = mapOf(
        "yt" to listOf("youtube"),
        "youtube" to listOf("youtube"),
        "whatsapp" to listOf("whatsapp"),
        "wa" to listOf("whatsapp"),
        "chrome" to listOf("chrome", "browser"),
        "google" to listOf("google", "chrome"),
        "maps" to listOf("maps", "google maps"),
        "camera" to listOf("camera"),
        "gallery" to listOf("photos", "gallery", "albums"),
        "photos" to listOf("photos", "gallery"),
        "calculator" to listOf("calculator"),
        "clock" to listOf("clock", "alarm"),
        "calendar" to listOf("calendar"),
        "messages" to listOf("messages", "sms"),
        "phone" to listOf("phone", "dialer", "contacts"),
        "gmail" to listOf("gmail", "mail"),
        "play store" to listOf("play store", "google play")
    )

    fun isOnline(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    fun getDeviceTelemetry(): DeviceTelemetry {
        val batteryIntent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val batteryPct = if (level >= 0 && scale > 0) (level * 100) / scale else -1
        val status = batteryIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL

        val (availGb, totalGb) = runCatching {
            val stat = StatFs(Environment.getDataDirectory().path)
            val totalBytes = stat.blockCountLong * stat.blockSizeLong
            val availBytes = stat.availableBlocksLong * stat.blockSizeLong
            val gbDiv = 1024f * 1024f * 1024f
            (availBytes / gbDiv) to (totalBytes / gbDiv)
        }.getOrDefault(0f to 0f)

        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val caps = cm?.activeNetwork?.let { cm.getNetworkCapabilities(it) }
        val online = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
        val netLabel = when {
            caps == null || !online -> "Offline"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi Connected"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Mobile Data (5G/4G)"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
            else -> "Connected"
        }

        return DeviceTelemetry(
            deviceModel = Build.MODEL.orEmpty().ifBlank { "Android Device" },
            manufacturer = Build.MANUFACTURER.orEmpty().replaceFirstChar { it.uppercase(Locale.ROOT) },
            androidVersion = "Android ${Build.VERSION.RELEASE ?: Build.VERSION.SDK_INT}",
            sdkInt = Build.VERSION.SDK_INT,
            batteryPercent = batteryPct,
            isCharging = isCharging,
            availableStorageGb = availGb,
            totalStorageGb = totalGb,
            networkStatus = netLabel,
            isOnline = online,
            appVersion = "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})"
        )
    }

    fun getLaunchableApps(): List<InstalledAppInfo> {
        val pm = context.packageManager
        val mainIntent = Intent(Intent.ACTION_MAIN, null).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }
        val resolved = runCatching {
            pm.queryIntentActivities(mainIntent, 0)
        }.getOrDefault(emptyList())

        return resolved
            .mapNotNull { info ->
                val pkg = info.activityInfo?.packageName ?: return@mapNotNull null
                if (pkg == context.packageName) return@mapNotNull null
                val label = info.loadLabel(pm)?.toString()?.trim().orEmpty().ifBlank { pkg }
                InstalledAppInfo(label = label, packageName = pkg)
            }
            .distinctBy { it.packageName }
            .sortedBy { it.label.lowercase(Locale.ROOT) }
    }

    fun findMatchingApp(query: String): InstalledAppInfo? {
        val normalized = query.trim().lowercase(Locale.ROOT)
        if (normalized.isEmpty()) return null
        val apps = getLaunchableApps()

        // 1. Exact label match
        apps.firstOrNull { it.label.equals(normalized, ignoreCase = true) }?.let { return it }

        // 2. Alias expansion
        val aliasCandidates = appAliases[normalized] ?: listOf(normalized)
        for (candidate in aliasCandidates) {
            apps.firstOrNull { it.label.lowercase(Locale.ROOT) == candidate }?.let { return it }
            apps.firstOrNull { it.label.lowercase(Locale.ROOT).contains(candidate) }?.let { return it }
            apps.firstOrNull { it.packageName.lowercase(Locale.ROOT).contains(candidate) }?.let { return it }
        }

        // 3. Partial containment
        return apps.firstOrNull {
            it.label.lowercase(Locale.ROOT).contains(normalized) ||
                normalized.contains(it.label.lowercase(Locale.ROOT))
        }
    }

    fun launchAppByName(appName: String): ExecutionResult {
        val matched = findMatchingApp(appName)
            ?: return ExecutionResult(
                status = ActionVerificationStatus.FAILED,
                message = "Could not find an installed launchable app matching \"$appName\"."
            )
        return launchAppByPackage(matched.packageName, matched.label)
    }

    fun launchAppByPackage(packageName: String, displayName: String = packageName): ExecutionResult {
        val launchIntent = context.packageManager.getLaunchIntentForPackage(packageName)
            ?: return ExecutionResult(
                status = ActionVerificationStatus.FAILED,
                message = "$displayName does not expose a launchable activity."
            )
        return runCatching {
            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(launchIntent)
            ExecutionResult(
                status = ActionVerificationStatus.ATTEMPTED,
                message = "Launch intent sent to $displayName ($packageName). Android handles foreground switching independently."
            )
        }.getOrElse { err ->
            ExecutionResult(
                status = ActionVerificationStatus.FAILED,
                message = "Unable to launch $displayName: ${err.localizedMessage ?: "Unknown error"}"
            )
        }
    }

    fun openSettingsPage(target: String): ExecutionResult {
        val normalized = target.trim().lowercase(Locale.ROOT)
        val (action, label) = when {
            normalized.contains("wi-fi") || normalized.contains("wifi") ->
                Settings.ACTION_WIFI_SETTINGS to "Wi-Fi Settings"
            normalized.contains("bluetooth") ->
                Settings.ACTION_BLUETOOTH_SETTINGS to "Bluetooth Settings"
            normalized.contains("display") || normalized.contains("brightness") ->
                Settings.ACTION_DISPLAY_SETTINGS to "Display Settings"
            normalized.contains("sound") || normalized.contains("volume") ->
                Settings.ACTION_SOUND_SETTINGS to "Sound Settings"
            normalized.contains("battery") ->
                Settings.ACTION_BATTERY_SAVER_SETTINGS to "Battery Settings"
            normalized.contains("notification") ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    Settings.ACTION_APP_NOTIFICATION_SETTINGS to "Notification Settings"
                } else {
                    Settings.ACTION_SETTINGS to "Notification Settings"
                }
            normalized.contains("accessibility") ->
                Settings.ACTION_ACCESSIBILITY_SETTINGS to "Accessibility Settings"
            else -> Settings.ACTION_SETTINGS to "Android Settings"
        }

        val intent = Intent(action).apply {
            if (action == Settings.ACTION_APP_NOTIFICATION_SETTINGS && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            }
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val resolved = intent.resolveActivity(context.packageManager)
        val finalIntent = if (resolved != null) {
            intent
        } else {
            Intent(Settings.ACTION_SETTINGS).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
        }

        return runCatching {
            context.startActivity(finalIntent)
            ExecutionResult(
                status = ActionVerificationStatus.ATTEMPTED,
                message = "Opened $label via official Android system intent."
            )
        }.getOrElse { e ->
            ExecutionResult(
                status = ActionVerificationStatus.FAILED,
                message = "Could not open $label: ${e.localizedMessage ?: "System rejected intent."}"
            )
        }
    }

    fun openYouTubeSearch(query: String): ExecutionResult {
        val encoded = URLEncoder.encode(query.trim(), "UTF-8")
        val deepLink = Uri.parse("https://www.youtube.com/results?search_query=$encoded")
        val intent = Intent(Intent.ACTION_VIEW, deepLink).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            ExecutionResult(
                status = ActionVerificationStatus.ATTEMPTED,
                message = "Opened YouTube search deep link for \"$query\"."
            )
        }.getOrElse { e ->
            ExecutionResult(
                status = ActionVerificationStatus.FAILED,
                message = "Could not open YouTube search: ${e.localizedMessage ?: "No browser or YouTube app available."}"
            )
        }
    }

    fun openWebSearch(query: String): ExecutionResult {
        val encoded = URLEncoder.encode(query.trim(), "UTF-8")
        val uri = Uri.parse("https://www.google.com/search?q=$encoded")
        val intent = Intent(Intent.ACTION_VIEW, uri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            ExecutionResult(
                status = ActionVerificationStatus.ATTEMPTED,
                message = "Opened browser search for \"$query\"."
            )
        }.getOrElse { e ->
            ExecutionResult(
                status = ActionVerificationStatus.FAILED,
                message = "No browser could open search: ${e.localizedMessage ?: "Intent unresolved."}"
            )
        }
    }

    fun openUrl(rawUrl: String): ExecutionResult {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) {
            return ExecutionResult(
                status = ActionVerificationStatus.FAILED,
                message = "No URL was provided."
            )
        }
        val lower = trimmed.lowercase(Locale.ROOT)
        val blockedSchemes = listOf("javascript:", "file:", "content:", "intent:", "data:")
        if (blockedSchemes.any { lower.startsWith(it) }) {
            return ExecutionResult(
                status = ActionVerificationStatus.UNSUPPORTED,
                message = "Blocked unsafe URL scheme for your security."
            )
        }
        val safeUrl = if (lower.startsWith("http://") || lower.startsWith("https://")) {
            trimmed
        } else {
            "https://$trimmed"
        }
        val parsed = Uri.parse(safeUrl)
        val scheme = parsed.scheme?.lowercase(Locale.ROOT)
        if ((scheme != "http" && scheme != "https") || parsed.host.isNullOrBlank()) {
            return ExecutionResult(
                status = ActionVerificationStatus.FAILED,
                message = "Invalid web URL: $rawUrl"
            )
        }
        val intent = Intent(Intent.ACTION_VIEW, parsed).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            ExecutionResult(
                status = ActionVerificationStatus.ATTEMPTED,
                message = "Opened URL: $safeUrl"
            )
        }.getOrElse { e ->
            ExecutionResult(
                status = ActionVerificationStatus.FAILED,
                message = "Could not open $safeUrl: ${e.localizedMessage ?: "Unsupported URL."}"
            )
        }
    }

    fun openDraftMessage(recipient: String, body: String): ExecutionResult {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, body)
            putExtra(Intent.EXTRA_SUBJECT, recipient)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            val chooser = Intent.createChooser(intent, "Send message to $recipient").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
            ExecutionResult(
                status = ActionVerificationStatus.ATTEMPTED,
                message = "Opened Android share sheet with your confirmed message draft. You control final sending."
            )
        }.getOrElse { e ->
            ExecutionResult(
                status = ActionVerificationStatus.FAILED,
                message = "Unable to open messaging app: ${e.localizedMessage ?: "No messaging handler."}"
            )
        }
    }

    fun setSystemAlarm(hour: Int, minute: Int, label: String): ExecutionResult {
        val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
            putExtra(AlarmClock.EXTRA_HOUR, hour.coerceIn(0, 23))
            putExtra(AlarmClock.EXTRA_MINUTES, minute.coerceIn(0, 59))
            putExtra(AlarmClock.EXTRA_MESSAGE, label.ifBlank { "Nova AI Alarm" })
            putExtra(AlarmClock.EXTRA_SKIP_UI, false)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            if (intent.resolveActivity(context.packageManager) != null) {
                context.startActivity(intent)
                ExecutionResult(
                    status = ActionVerificationStatus.ATTEMPTED,
                    message = String.format(
                        Locale.US,
                        "Opened system Clock to confirm %02d:%02d alarm.",
                        hour.coerceIn(0, 23),
                        minute.coerceIn(0, 59)
                    )
                )
            } else {
                ExecutionResult(
                    status = ActionVerificationStatus.UNSUPPORTED,
                    message = "No compatible Clock app responded to ACTION_SET_ALARM on this device."
                )
            }
        }.getOrElse { e ->
            ExecutionResult(
                status = ActionVerificationStatus.FAILED,
                message = "Failed to launch system alarm intent: ${e.localizedMessage ?: "Permission or clock error."}"
            )
        }
    }
}
