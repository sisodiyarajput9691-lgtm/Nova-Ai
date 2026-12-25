package com.example.automation

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.example.neha.NehaAssistantState
import com.example.neha.NehaCrashLogger
import com.example.neha.NehaSafetyRules
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withTimeoutOrNull

data class ScreenSnapshot(
    val packageName: String,
    val extractedText: String,
    val elementCount: Int,
    val capturedAtMillis: Long
)

/**
 * Optional, user-authorized AccessibilityService (class name preserved for upgrade compatibility).
 * Provides semantic-first AccessibilityNodeInfo actions before gesture fallbacks,
 * strictly masks password fields, and tracks foreground app name cleanly.
 */
class NovaAccessibilityService : AccessibilityService() {

    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var lastCaptureAtMs = 0L

    override fun onServiceConnected() {
        try {
            super.onServiceConnected()
            instance = this
            _isServiceConnected.value = true
            NehaAssistantState.log("A11y", "NEHA Phone Control Accessibility connected")
            mainHandler.post {
                runCatching { captureCurrentWindow() }
                    .onFailure { NehaCrashLogger.recordNonFatal(this, "A11y", "Initial capture failed", it) }
            }
        } catch (t: Throwable) {
            NehaCrashLogger.recordNonFatal(this, "A11y", "onServiceConnected failed", t)
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        try {
            val pkg = event.packageName?.toString().orEmpty()
            if (pkg.isBlank() || pkg == packageName) return
            NehaAssistantState.setForegroundApp(pkg)

            val now = System.currentTimeMillis()
            val isWindowStateChange = event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
            if (isWindowStateChange || now - lastCaptureAtMs >= CAPTURE_THROTTLE_MS) {
                lastCaptureAtMs = now
                captureCurrentWindow(pkg)
            }
        } catch (t: Throwable) {
            NehaCrashLogger.recordNonFatal(this, "A11y", "onAccessibilityEvent error", t)
        }
    }

    override fun onInterrupt() {
        // onInterrupt signals temporary feedback interruption, NOT disconnection.
        NehaAssistantState.log("A11y", "Accessibility feedback interrupted (service remains connected)")
    }

    override fun onUnbind(intent: Intent?): Boolean {
        mainHandler.removeCallbacksAndMessages(null)
        if (instance === this) {
            instance = null
        }
        _isServiceConnected.value = false
        clearSnapshot()
        NehaAssistantState.log("A11y", "NEHA Phone Control Accessibility unbound")
        return runCatching { super.onUnbind(intent) }.getOrDefault(false)
    }

    override fun onDestroy() {
        mainHandler.removeCallbacksAndMessages(null)
        if (instance === this) {
            instance = null
        }
        _isServiceConnected.value = false
        NehaAssistantState.log("A11y", "NEHA Phone Control Accessibility destroyed")
        runCatching { super.onDestroy() }
    }

    fun foregroundPackage(): String? = runCatching {
        rootInActiveWindow?.packageName?.toString()
    }.getOrNull()

    private fun captureCurrentWindow(eventPkg: String = "") {
        val root = runCatching { rootInActiveWindow }.getOrNull() ?: return
        val pkg = eventPkg.ifBlank { root.packageName?.toString().orEmpty() }
        if (pkg == packageName) {
            recycleQuietly(root)
            return
        }

        val lines = LinkedHashSet<String>()
        var count = 0

        fun traverse(node: AccessibilityNodeInfo?, depth: Int) {
            if (node == null || depth > 14 || count > 180) return
            count++
            if (runCatching { node.isPassword }.getOrDefault(true)) return

            val text = runCatching { node.text?.toString()?.trim().orEmpty() }.getOrDefault("")
            val desc = runCatching { node.contentDescription?.toString()?.trim().orEmpty() }.getOrDefault("")
            if (text.isNotBlank() && text.length <= 300) {
                lines.add(text)
            } else if (desc.isNotBlank() && desc.length <= 200) {
                lines.add(desc)
            }
            val childCount = runCatching { node.childCount }.getOrDefault(0)
            for (i in 0 until childCount) {
                val child = runCatching { node.getChild(i) }.getOrNull() ?: continue
                try {
                    traverse(child, depth + 1)
                } finally {
                    recycleQuietly(child)
                }
            }
        }

        try {
            runCatching { traverse(root, 0) }
                .onFailure { NehaCrashLogger.recordNonFatal(this, "A11y", "Window traverse failed", it) }
        } finally {
            recycleQuietly(root)
        }
        val combined = lines.joinToString("\n").take(4000)
        if (combined.isNotBlank()) {
            _latestSnapshot.value = ScreenSnapshot(
                packageName = pkg,
                extractedText = combined,
                elementCount = count,
                capturedAtMillis = System.currentTimeMillis(),
            )
        }
    }

    private fun recycleQuietly(node: AccessibilityNodeInfo?) {
        if (node == null || Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return
        @Suppress("DEPRECATION")
        runCatching { node.recycle() }
    }

    fun describeInteractiveScreen(): String {
        val root = runCatching { rootInActiveWindow }.getOrNull()
            ?: return "No active window readable right now."
        val pkg = root.packageName?.toString() ?: "unknown"
        val sb = StringBuilder()
        sb.appendLine("Foreground app: $pkg")
        var idx = 0

        fun walk(node: AccessibilityNodeInfo?, depth: Int) {
            if (node == null || depth > 18 || idx >= 100) return
            if (!node.isVisibleToUser) return
            val isPassword = node.isPassword
            val text = if (isPassword) "[PASSWORD MASKED]" else node.text?.toString()?.trim().orEmpty()
            val desc = if (isPassword) "" else node.contentDescription?.toString()?.trim().orEmpty()
            val useful = text.isNotEmpty() || desc.isNotEmpty() || node.isEditable || node.isClickable
            if (useful) {
                val rect = Rect()
                node.getBoundsInScreen(rect)
                val label = buildString {
                    if (text.isNotEmpty()) append("\"${text.take(100)}\"")
                    if (desc.isNotEmpty() && desc != text) {
                        if (isNotEmpty()) append(" ")
                        append("[desc: \"${desc.take(100)}\"]")
                    }
                    if (isEmpty()) append("(${node.className?.toString()?.substringAfterLast('.') ?: "View"})")
                }
                val tags = buildList {
                    if (node.isClickable) add("clickable")
                    if (node.isEditable) add("editable")
                    if (node.isScrollable) add("scrollable")
                    if (isPassword) add("password")
                    if (NehaSafetyRules.isRiskyUiLabel(text, desc, node.viewIdResourceName)) add("SENSITIVE")
                }.joinToString(",")
                sb.appendLine("#$idx $label${if (tags.isNotEmpty()) " [$tags]" else ""}")
                idx++
            }
            for (i in 0 until node.childCount) {
                val child = runCatching { node.getChild(i) }.getOrNull() ?: continue
                try {
                    walk(child, depth + 1)
                } finally {
                    recycleQuietly(child)
                }
            }
        }
        try {
            runCatching { walk(root, 0) }
        } finally {
            recycleQuietly(root)
        }
        return sb.toString()
    }

    suspend fun clickElementByText(query: String): Boolean {
        val node = findBestMatchingNode(query) ?: return false
        // Semantic AccessibilityNodeInfo click first (node itself, then ancestors up to 8 hops)
        if (node.isClickable && node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
            return true
        }
        var cur: AccessibilityNodeInfo? = node.parent
        var hops = 0
        while (cur != null && hops < 8) {
            if (cur.isClickable && cur.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                return true
            }
            cur = cur.parent
            hops++
        }
        if (node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
            return true
        }
        // Gesture fallback only if semantic click unavailable
        val rect = Rect()
        node.getBoundsInScreen(rect)
        return if (!rect.isEmpty) dispatchTapGesture(rect.centerX().toFloat(), rect.centerY().toFloat()) else false
    }

    suspend fun longPressElementByText(query: String): Boolean {
        val node = findBestMatchingNode(query) ?: return false
        var cur: AccessibilityNodeInfo? = node
        var hops = 0
        while (cur != null && hops < 5) {
            if (cur.isLongClickable && cur.performAction(AccessibilityNodeInfo.ACTION_LONG_CLICK)) {
                return true
            }
            cur = cur.parent
            hops++
        }
        val rect = Rect()
        node.getBoundsInScreen(rect)
        val path = Path().apply { moveTo(rect.centerX().toFloat(), rect.centerY().toFloat()) }
        val stroke = GestureDescription.StrokeDescription(path, 0, 750)
        return dispatchGestureAwait(GestureDescription.Builder().addStroke(stroke).build())
    }

    suspend fun scroll(direction: String): Boolean {
        val dir = direction.lowercase().trim()
        val root = runCatching { rootInActiveWindow }.getOrNull()
        // Semantic scroll first
        if (root != null && (dir == "down" || dir == "up")) {
            val actionCode = if (dir == "down") {
                AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
            } else {
                AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
            }
            val scrollable = findScrollableNode(root)
            if (scrollable != null && scrollable.performAction(actionCode)) {
                return true
            }
        }
        // Gesture fallback
        val dm = resources.displayMetrics
        val cx = dm.widthPixels / 2f
        val cy = dm.heightPixels / 2f
        val dx = dm.widthPixels * 0.34f
        val dy = dm.heightPixels * 0.28f
        val coords = when (dir) {
            "down" -> listOf(cx, cy + dy, cx, cy - dy)
            "up" -> listOf(cx, cy - dy, cx, cy + dy)
            "right" -> listOf(cx + dx, cy, cx - dx, cy)
            "left" -> listOf(cx - dx, cy, cx + dx, cy)
            else -> return false
        }
        val path = Path().apply {
            moveTo(coords[0], coords[1])
            lineTo(coords[2], coords[3])
        }
        val stroke = GestureDescription.StrokeDescription(path, 0, 300)
        return dispatchGestureAwait(GestureDescription.Builder().addStroke(stroke).build())
    }

    fun typeText(text: String, targetHint: String?): Boolean {
        val root = runCatching { rootInActiveWindow }.getOrNull() ?: return false
        var target: AccessibilityNodeInfo? = null
        if (!targetHint.isNullOrBlank()) {
            val q = targetHint.trim().lowercase()
            fun findEditableByHint(node: AccessibilityNodeInfo?, depth: Int): AccessibilityNodeInfo? {
                if (node == null || depth > 18) return null
                if (node.isEditable && node.isVisibleToUser) {
                    val hay = listOfNotNull(
                        node.text?.toString(),
                        node.contentDescription?.toString(),
                        node.hintText?.toString(),
                        node.viewIdResourceName,
                    ).joinToString(" ").lowercase()
                    if (hay.contains(q)) return node
                }
                for (i in 0 until node.childCount) {
                    findEditableByHint(node.getChild(i), depth + 1)?.let { return it }
                }
                return null
            }
            target = findEditableByHint(root, 0)
        }
        if (target == null) {
            target = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.takeIf { it.isEditable }
        }
        if (target == null) {
            fun findAnyEditable(node: AccessibilityNodeInfo?, depth: Int): AccessibilityNodeInfo? {
                if (node == null || depth > 18) return null
                if (node.isEditable && node.isVisibleToUser) return node
                for (i in 0 until node.childCount) {
                    findAnyEditable(node.getChild(i), depth + 1)?.let { return it }
                }
                return null
            }
            target = findAnyEditable(root, 0)
        }
        val input = target ?: return false
        input.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        return input.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    fun performGlobal(action: String): Boolean {
        val code = when (action.lowercase().trim()) {
            "back" -> GLOBAL_ACTION_BACK
            "home" -> GLOBAL_ACTION_HOME
            "recents", "overview" -> GLOBAL_ACTION_RECENTS
            "notifications" -> GLOBAL_ACTION_NOTIFICATIONS
            "quick_settings", "quicksettings" -> GLOBAL_ACTION_QUICK_SETTINGS
            else -> return false
        }
        return performGlobalAction(code)
    }

    private fun findScrollableNode(node: AccessibilityNodeInfo?, depth: Int = 0): AccessibilityNodeInfo? {
        if (node == null || depth > 14) return null
        if (node.isScrollable && node.isVisibleToUser) return node
        for (i in 0 until node.childCount) {
            findScrollableNode(node.getChild(i), depth + 1)?.let { return it }
        }
        return null
    }

    private fun findBestMatchingNode(query: String): AccessibilityNodeInfo? {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return null
        val roots = buildList {
            runCatching { rootInActiveWindow }.getOrNull()?.let { add(it) }
            runCatching { windows }.getOrNull()?.forEach { w ->
                runCatching { w.root }.getOrNull()?.let { r ->
                    if (none { it === r }) add(r)
                }
            }
        }
        if (roots.isEmpty()) return null
        var best: AccessibilityNodeInfo? = null
        var bestScore = Int.MIN_VALUE

        fun walk(node: AccessibilityNodeInfo?, depth: Int) {
            if (node == null || depth > 18) return
            if (node.isVisibleToUser && !node.isPassword) {
                val t = node.text?.toString()?.trim()?.lowercase().orEmpty()
                val d = node.contentDescription?.toString()?.trim()?.lowercase().orEmpty()
                var score = when {
                    t == q || d == q -> 100
                    t.startsWith(q) || d.startsWith(q) -> 75
                    t.contains(q) || d.contains(q) -> 50
                    else -> Int.MIN_VALUE
                }
                if (score > 0 && node.isClickable) score += 15
                if (score > bestScore) {
                    bestScore = score
                    best = node
                }
            }
            for (i in 0 until node.childCount) {
                walk(node.getChild(i), depth + 1)
            }
        }
        for (root in roots) {
            runCatching { walk(root, 0) }
        }
        return best
    }

    private suspend fun dispatchTapGesture(x: Float, y: Float): Boolean {
        val path = Path().apply { moveTo(x, y) }
        val stroke = GestureDescription.StrokeDescription(path, 0, 80)
        return dispatchGestureAwait(GestureDescription.Builder().addStroke(stroke).build())
    }

    private suspend fun dispatchGestureAwait(gesture: GestureDescription): Boolean {
        val done = CompletableDeferred<Boolean>()
        val started = dispatchGesture(
            gesture,
            object : GestureResultCallback() {
                override fun onCompleted(gestureDescription: GestureDescription?) {
                    done.complete(true)
                }

                override fun onCancelled(gestureDescription: GestureDescription?) {
                    done.complete(false)
                }
            },
            null,
        )
        if (!started) return false
        return withTimeoutOrNull(3000L) { done.await() } ?: false
    }

    companion object {
        private const val CAPTURE_THROTTLE_MS = 350L

        @Volatile
        var instance: NovaAccessibilityService? = null
            private set

        private val _isServiceConnected = MutableStateFlow(false)
        val isServiceConnected: StateFlow<Boolean> = _isServiceConnected.asStateFlow()

        private val _latestSnapshot = MutableStateFlow<ScreenSnapshot?>(null)
        val latestSnapshot: StateFlow<ScreenSnapshot?> = _latestSnapshot.asStateFlow()

        fun clearSnapshot() {
            _latestSnapshot.value = null
        }
    }
}
