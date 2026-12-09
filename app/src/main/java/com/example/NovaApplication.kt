package com.example

import android.app.Application
import android.util.Log
import com.example.ai.FirebaseInitDiagnostics
import com.google.firebase.FirebaseApp

private const val TAG = "NovaApplication"

/**
 * Application entry point ensuring FirebaseApp is initialized safely process-wide
 * before any Voice, Activity, AccessibilityService, or BroadcastReceiver executes.
 *
 * NOTE: Firebase App Check is intentionally NOT initialized here; it is configured
 * in MainActivity.onCreate() with the launch Intent per Firebase AI Logic requirements.
 */
class NovaApplication : Application() {

    override fun onCreate() {
        super.onCreate()
        try {
            if (FirebaseApp.getApps(applicationContext).isEmpty()) {
                val app = FirebaseApp.initializeApp(applicationContext)
                if (app != null) {
                    Log.d(TAG, "FirebaseApp initialized in NovaApplication: ${app.name}")
                } else {
                    Log.e(
                        TAG,
                        "FirebaseApp.initializeApp returned null. Verify app/google-services.json " +
                            "was packaged for applicationId ${applicationContext.packageName}."
                    )
                }
            } else {
                Log.d(TAG, "Default FirebaseApp already initialized via FirebaseInitProvider.")
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed during FirebaseApp initialization in NovaApplication", e)
        }
        FirebaseInitDiagnostics.inspect(applicationContext)
    }
}
