package com.example.ai

import android.content.Context
import android.content.Intent
import android.util.Log
import com.example.BuildConfig
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory
import com.google.firebase.appcheck.recaptcha.RecaptchaAppCheckProviderFactory

private const val TAG = "AppCheckInit"

private const val DEBUG_TOKEN_EXTRA = "FIREBASE_APPCHECK_DEBUG_TOKEN"
private const val DEBUG_STORE_PREFIX = "com.google.firebase.appcheck.debug.store."
private const val DEBUG_SECRET_KEY = "com.google.firebase.appcheck.debug.DEBUG_SECRET"
private const val RECAPTCHA_SITE_KEY_RES = "recaptcha_site_key"

data class FirebaseStatus(
    val isInitialized: Boolean,
    val hasGoogleServicesResources: Boolean,
    val projectId: String?,
    val detail: String
)

object FirebaseInitDiagnostics {

    fun ensureFirebaseInitialized(context: Context): Boolean {
        val appContext = context.applicationContext
        if (FirebaseApp.getApps(appContext).isNotEmpty()) {
            return true
        }
        return runCatching {
            FirebaseApp.initializeApp(appContext) != null
        }.onFailure { err ->
            Log.e(TAG, "FirebaseApp.initializeApp failed", err)
        }.getOrDefault(false)
    }

    fun inspect(context: Context): FirebaseStatus {
        val appContext = context.applicationContext
        val options = runCatching { FirebaseOptions.fromResource(appContext) }.getOrNull()
        val initialized = ensureFirebaseInitialized(appContext)
        val projectId = options?.projectId
            ?: runCatching { FirebaseApp.getInstance().options.projectId }.getOrNull()

        return when {
            initialized -> FirebaseStatus(
                isInitialized = true,
                hasGoogleServicesResources = options != null,
                projectId = projectId,
                detail = "Initialized (${projectId ?: "default"})"
            )
            options == null -> FirebaseStatus(
                isInitialized = false,
                hasGoogleServicesResources = false,
                projectId = null,
                detail = "Missing google-services.json in APK build for ${appContext.packageName}"
            )
            else -> FirebaseStatus(
                isInitialized = false,
                hasGoogleServicesResources = true,
                projectId = projectId,
                detail = "Firebase resources found but default FirebaseApp failed to initialize"
            )
        }
    }
}

fun configureAppCheck(context: Context, intent: Intent?) {
    try {
        val app = FirebaseApp.getApps(context.applicationContext).firstOrNull()
            ?: FirebaseApp.initializeApp(context.applicationContext)

        if (app == null) {
            Log.e(
                TAG,
                "Cannot configure Firebase App Check because default FirebaseApp is not initialized. " +
                    "Verify app/google-services.json is present and matches package ${context.packageName}."
            )
            return
        }

        if (BuildConfig.DEBUG) {
            val debugToken = intent?.getStringExtra(DEBUG_TOKEN_EXTRA)
            if (!debugToken.isNullOrEmpty()) {
                val persistenceKey = app.persistenceKey
                val prefs = context.getSharedPreferences(
                    "$DEBUG_STORE_PREFIX$persistenceKey",
                    Context.MODE_PRIVATE
                )
                // Synchronous commit() avoids a race with DebugAppCheckProviderFactory initialization.
                prefs.edit()
                    .putString(DEBUG_SECRET_KEY, debugToken)
                    .commit()
                Log.d(TAG, "App Check debug secret configured successfully.")
            } else {
                Log.w(TAG, "No debug token found in Intent extra.")
            }

            FirebaseAppCheck.getInstance(app).installAppCheckProviderFactory(
                DebugAppCheckProviderFactory.getInstance()
            )
            Log.d(TAG, "DebugAppCheckProviderFactory installed.")
        } else {
            val resId = context.resources.getIdentifier(
                RECAPTCHA_SITE_KEY_RES,
                "string",
                context.packageName
            )
            if (resId != 0) {
                val siteKey = context.getString(resId)
                if (siteKey.isNotBlank()) {
                    FirebaseAppCheck.getInstance(app).installAppCheckProviderFactory(
                        RecaptchaAppCheckProviderFactory.getInstance(siteKey)
                    )
                    Log.d(TAG, "RecaptchaAppCheckProviderFactory installed.")
                } else {
                    Log.e(TAG, "recaptcha_site_key resource string is blank.")
                }
            } else {
                Log.e(TAG, "recaptcha_site_key string resource not found in package.")
            }
        }
    } catch (e: Exception) {
        Log.e(TAG, "Failed to initialize Firebase App Check", e)
    }
}
