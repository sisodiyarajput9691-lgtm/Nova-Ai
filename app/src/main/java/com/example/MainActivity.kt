package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.example.ai.configureAppCheck
import com.example.ui.navigation.NovaApp
import com.example.ui.theme.NovaTheme
import com.example.viewmodel.NovaViewModel

class MainActivity : ComponentActivity() {

    private val novaViewModel: NovaViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // STEP 1: Configure Firebase App Check with launch intent BEFORE UI, ViewModels, or Firebase calls
        configureAppCheck(this, intent)

        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )

        setContent {
            NovaTheme {
                NovaApp(viewModel = novaViewModel)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        novaViewModel.refreshDeviceAndPermissions()
    }
}
