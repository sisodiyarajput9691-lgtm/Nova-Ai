package com.example.automation

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class ScreenSnapshot(
    val packageName: String,
    val extractedText: String,
    val elementCount: Int,
    val capturedAtMillis: Long
)

/**
 * Optional, user-authorized AccessibilityService.
 * Only active if the user manually enables Nova AI inside Android Accessibility Settings.
 * Never reads password fields and never performs unauthorized background actions.
 */
class NovaAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        _isServiceConnected.value = true
        captureCurrentWindow()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val pkg = event.packageName?.toString().orEmpty()
        // Ignore Nova AI's own screens when updating external screen snapshot so user can switch back and ask about the previous app
        if (pkg.isNotBlank() && pkg != packageName) {
            captureCurrentWindow(pkg)
        }
    }

    override fun onInterrupt() {
        _isServiceConnected.value = false
    }

    override fun onDestroy() {
        _isServiceConnected.value = false
        super.onDestroy()
    }

    private fun captureCurrentWindow(eventPkg: String = "") {
        val root = rootInActiveWindow ?: return
        val pkg = eventPkg.ifBlank { root.packageName?.toString().orEmpty() }
        if (pkg == packageName) return

        val lines = LinkedHashSet<String>()
        var count = 0

        fun traverse(node: AccessibilityNodeInfo?, depth: Int) {
            if (node == null || depth > 14 || count > 180) return
            count++
            // Strict privacy filter: skip password inputs completely
            if (node.isPassword) return

            val text = node.text?.toString()?.trim().orEmpty()
            val desc = node.contentDescription?.toString()?.trim().orEmpty()
            if (text.isNotBlank() && text.length <= 300) {
                lines.add(text)
            } else if (desc.isNotBlank() && desc.length <= 200) {
                lines.add(desc)
            }

            for (i in 0 until node.childCount) {
                traverse(node.getChild(i), depth + 1)
            }
        }

        runCatching { traverse(root, 0) }
        val combined = lines.joinToString("\n").take(4000)
        if (combined.isNotBlank()) {
            _latestSnapshot.value = ScreenSnapshot(
                packageName = pkg,
                extractedText = combined,
                elementCount = count,
                capturedAtMillis = System.currentTimeMillis()
            )
        }
    }

    companion object {
        private val _isServiceConnected = MutableStateFlow(false)
        val isServiceConnected: StateFlow<Boolean> = _isServiceConnected.asStateFlow()

        private val _latestSnapshot = MutableStateFlow<ScreenSnapshot?>(null)
        val latestSnapshot: StateFlow<ScreenSnapshot?> = _latestSnapshot.asStateFlow()

        fun clearSnapshot() {
            _latestSnapshot.value = null
        }
    }
}
