# Nova AI — Native Android Personal AI Assistant

Nova AI is a native Kotlin and Jetpack Compose personal Android assistant built for Android 15 (optimized for Vivo T2x 5G) with two-way Hindi, English, and Hinglish voice conversation, Firebase AI Logic Gemini reasoning, verified Android device control, optional Accessibility screen reading + zero-permission Screenshot Vision analysis, and private on-device Room persistence for reminders, daily notes, personal memory, and chat history.

No Google Sign-In or mandatory account login is required.

## Automated APK Builds (GitHub Actions)

Every push to the `main` branch (or manual run via **Actions → Build Nova AI Debug APK → Run workflow**) automatically:
1. Decodes `debug.keystore.base64` (preserving the registered debug signing certificate).
2. Runs core JVM unit tests (`NovaBrainUnitTest`).
3. Builds the installable debug APK (`:app:assembleDebug`).
4. Publishes **`nova-ai-debug-apk`** as a downloadable workflow artifact containing `nova-ai-debug.apk`.

## Local Build Instructions

Requirements: JDK 21 and Android SDK (API 36.1).

```bash
# Restore debug keystore (if not already present)
[ -f debug.keystore ] || base64 -d debug.keystore.base64 > debug.keystore

# Run unit tests
./gradlew :app:testDebugUnitTest --tests "com.example.NovaBrainUnitTest"

# Build installable debug APK
./gradlew :app:assembleDebug
```

The generated APK is written to:
`app/build/outputs/apk/debug/app-debug.apk`

## Installing the APK on Your Android Phone

1. Download the `nova-ai-debug-apk` artifact ZIP from the latest green run in the **Actions** tab on GitHub (or export the APK directly from AI Studio's menu).
2. Extract `nova-ai-debug.apk` and transfer it to your Android phone.
3. Open the APK in your phone's **Files** app and allow **Install unknown apps** for that file manager if prompted.
4. Launch **Nova AI**, complete the onboarding walkthrough, and grant **Microphone** and **Notifications** permissions (plus optional **Exact Alarms** and **Accessibility Service** if you want exact reminder triggers and live screen reading).
