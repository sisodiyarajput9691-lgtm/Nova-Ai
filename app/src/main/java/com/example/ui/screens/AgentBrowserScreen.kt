package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.browser.AgentBrowserController
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.PrecisionEmerald
import kotlinx.coroutines.launch

@Composable
fun AgentBrowserScreen(
    onOpenVoice: () -> Unit,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by AgentBrowserController.state.collectAsStateWithLifecycle()
    var urlDraft by remember(state.url) { mutableStateOf(state.url) }

    val shortcuts = listOf(
        "Supabase" to "https://supabase.com/dashboard/projects",
        "ChatGPT" to "https://chatgpt.com",
        "Claude" to "https://claude.ai",
        "Gemini" to "https://gemini.google.com",
        "GitHub" to "https://github.com",
    )

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(ObsidianBackground)
    ) {
        // Top URL & controls bar
        Surface(color = ObsidianSurface, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = MaterialTheme.colorScheme.onSurface)
                    }
                    OutlinedTextField(
                        value = urlDraft,
                        onValueChange = { urlDraft = it },
                        singleLine = true,
                        placeholder = { Text("Enter URL or shortcut…") },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                        keyboardActions = KeyboardActions(onGo = {
                            scope.launch { AgentBrowserController.openUrl(context, urlDraft, openUi = false) }
                        }),
                        textStyle = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = { AgentBrowserController.reload() }) {
                        Icon(Icons.Default.Refresh, contentDescription = "Reload", tint = ElectricCyan)
                    }
                    IconButton(onClick = onOpenVoice) {
                        Icon(Icons.Default.Mic, contentDescription = "Talk to Alexa", tint = PrecisionEmerald)
                    }
                }

                // Shortcuts + navigation controls
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    item {
                        IconButton(
                            onClick = { AgentBrowserController.goBack() },
                            enabled = state.canGoBack,
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Page Back", modifier = Modifier.size(18.dp))
                        }
                    }
                    item {
                        IconButton(
                            onClick = { AgentBrowserController.goForward() },
                            enabled = state.canGoForward,
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = "Page Forward", modifier = Modifier.size(18.dp))
                        }
                    }
                    item {
                        FilterChip(
                            selected = state.desktopMode,
                            onClick = {
                                scope.launch { AgentBrowserController.setDesktopMode(context, !state.desktopMode) }
                            },
                            label = { Text(if (state.desktopMode) "Desktop" else "Mobile", style = MaterialTheme.typography.labelSmall) },
                            leadingIcon = {
                                Icon(
                                    if (state.desktopMode) Icons.Default.Computer else Icons.Default.Smartphone,
                                    contentDescription = null,
                                    modifier = Modifier.size(14.dp),
                                )
                            }
                        )
                    }
                    items(shortcuts) { (label, url) ->
                        FilterChip(
                            selected = state.url.contains(url.substringAfter("://").substringBefore("/"), ignoreCase = true),
                            onClick = {
                                scope.launch { AgentBrowserController.openUrl(context, url, desktopMode = label == "Supabase", openUi = false) }
                            },
                            label = { Text(label, style = MaterialTheme.typography.labelSmall) },
                        )
                    }
                }

                if (state.lastAgentAction.isNotBlank()) {
                    Surface(
                        color = ObsidianBackground,
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, ElectricCyan.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 2.dp),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = ElectricCyan, modifier = Modifier.size(14.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(state.lastAgentAction, style = MaterialTheme.typography.labelSmall, color = ElectricCyan, maxLines = 1)
                        }
                    }
                }
            }
        }

        if (state.isLoading) {
            LinearProgressIndicator(
                progress = { (state.progress / 100f).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().height(2.dp),
                color = ElectricCyan,
            )
        }

        // Live persistent WebView container
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            AndroidView(
                factory = { ctx ->
                    val wv = AgentBrowserController.ensureWebView(ctx)
                    (wv.parent as? android.view.ViewGroup)?.removeView(wv)
                    if (wv.url.isNullOrBlank()) {
                        wv.loadUrl(state.url)
                    }
                    wv
                },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            // Do NOT destroy the persistent WebView so login sessions & active tasks stay alive!
        }
    }
}
