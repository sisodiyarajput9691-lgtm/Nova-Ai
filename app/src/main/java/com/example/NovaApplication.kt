package com.example

import android.app.Application
import com.example.neha.NehaCrashLogger

/**
 * Application entry point for Neha.
 * Direct Google Gemini API keys are stored encrypted on-device via Android Keystore.
 * Installs persistent crash logging and historical exit-reason capture across processes.
 */
class NovaApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        NehaCrashLogger.install(this)
    }
}
