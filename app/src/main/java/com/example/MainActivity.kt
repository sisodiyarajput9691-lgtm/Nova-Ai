package com.example

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.core.content.ContextCompat
import com.example.neha.NehaVoiceService
import com.example.ui.navigation.NovaApp
import com.example.ui.theme.NovaTheme
import com.example.viewmodel.NovaViewModel

class MainActivity : ComponentActivity() {

    private val novaViewModel: NovaViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )

        handleShortcutIntent(intent)

        setContent {
            NovaTheme {
                NovaApp(viewModel = novaViewModel)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleShortcutIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        novaViewModel.refreshDeviceAndPermissions()
    }

    private fun handleShortcutIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(EXTRA_START_STANDBY, false) == true) {
            intent.removeExtra(EXTRA_START_STANDBY)
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
            ) {
                NehaVoiceService.sendAction(this, NehaVoiceService.ACTION_START_STANDBY)
            }
        }
        if (intent?.getBooleanExtra(EXTRA_OPEN_VOICE, false) == true) {
            intent.removeExtra(EXTRA_OPEN_VOICE)
            novaViewModel.requestOpenVoiceScreen()
        }
    }

    companion object {
        const val EXTRA_START_STANDBY = "extra_start_neha_standby"
        const val EXTRA_OPEN_VOICE = "extra_open_neha_voice"
    }
}
