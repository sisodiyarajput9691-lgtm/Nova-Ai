package com.example

import android.app.Application

/**
 * Application entry point for Neha.
 * Direct Google Gemini API keys are stored encrypted on-device via Android Keystore.
 */
class NovaApplication : Application() {
    override fun onCreate() {
        super.onCreate()
    }
}
