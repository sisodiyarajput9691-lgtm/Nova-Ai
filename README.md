# Neha — Personal Android 15 Voice Agent

Upgraded in-place from `Nova-Ai` (preserving package `com.aistudio.novaai.kxrqvn`, Room DB, DataStore, chat, memory, reminders, notes, vision OCR, dual offline wake word, Telecom calling, Accessibility, Notification Listener, and all existing screens).

## What Changed in v3.0
- **Official App Name**: **`Neha`** across launcher, UI, notifications, and strings.
- **Premium 3D `N` App Icon**: Generated adaptive launcher icon (`mipmap-*` square & round PNGs, `drawable-nodpi/ic_neha_n_adaptive_fg.png`, monochrome notification/themed `N`, and splash emblem).
- **Direct Google Gemini API (Zero Firebase / Zero App Check)**:
  - Completely removed Firebase AI Logic, Firebase App Check, `DebugAppCheckProviderFactory`, `google-services`, `google-services.json`, and `firebase_applet_config.xml`.
  - Users enter their own Google AI Studio Gemini API key in **Settings → Direct Google Gemini API Key**.
  - Key is encrypted on-device with **Android Keystore (`AES/GCM/NoPadding`)** via `SecureKeyStore`. Never hardcoded, committed, or logged.
  - Direct REST client (`GeminiRestClient`) targets `https://generativelanguage.googleapis.com/v1beta` with `x-goog-api-key` header, real connectivity test (`GET /v1beta/models` + test `generateContent`), live model listing, custom model override, and clear classification for invalid keys, quota (`429`), model-not-found (`404`), and network/server errors.
  - Direct Gemini Live WebSocket client (`GeminiLiveManager` + `GeminiProtocol`) connects to `wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent` supporting `gemini-3.8-live` and `gemini-3.8-live-extended-thinking`, barge-in, session resumption, and non-blocking phone tool calling.

## Core Features Preserved
- **One unified assistant (`Neha`)** with one offline wake-word engine (`WakeWordEngine` using `sherpa-onnx` 2.0.4 + Zipformer GigaSpeech 3.3M INT8) and one persistent microphone Foreground Service (`NehaVoiceService`, `foregroundServiceType="microphone"`).
- **Dual offline wake phrases**: `"Hey Neha"` (`@HEY_NEHA`, default threshold `0.25`) and `"Neha"` (`@NEHA`, stricter default threshold `0.34`), independently tunable in Settings.
- **Native Android Telecom (`RoleManager.ROLE_DIALER`)**: `NehaInCallService` + `NehaDialerActivity` + `CallController` for answer/reject, outgoing calls, disconnect, speaker, mute, hold, and call ↔ wake-word mic coordination.
- **Experimental AI Call Conversation**: Opt-in speakerphone + echo cancellation route during active calls.
- **Verified `AudioManager` Volume & Device Controls**: Media, Ringtone, Alarm, Call, Notification, silent/vibrate/normal (DND checked), and rear flashlight.
- **Accessibility & Notification Access**: Semantic-first `NovaAccessibilityService` actions and opt-in `NehaNotificationListenerService`.
- **11-Item Permissions Dashboard**: Live Android status checks including Direct Gemini API Key saved status.
- **Safety & Privacy**: `NehaSafetyGate` confirmation for calls/messages/deletes/risky taps, plus Pause, Stop Assistant, and Emergency Stop.

## Vivo T2x 5G (Android 15) Setup Guide
1. Install `neha-release.apk`.
2. Open **Settings → Direct Google Gemini API Key**, paste your key from Google AI Studio, and tap **Save & Test**.
3. Open **Permissions Dashboard** and grant Microphone, Notifications, Contacts, Phone, Default Dialer Role, Accessibility (first tap **App Info → ⋮ → Allow restricted settings** for sideloaded APKs), Notification Listener (optional), DND access (optional), and Battery **Unrestricted**.
4. In Vivo Funtouch OS 15: allow high background power usage, Autostart (if present), and lock **Neha** in Recents.
5. Open **Voice → Start Standby** to start offline `"Hey Neha"` / `"Neha"` listening.

## Honest Limitations & Notes
- Cannot listen when the phone is completely **powered off**. Screen-off/lock-screen listening depends on Android/Vivo keeping the microphone Foreground Service alive.
- Android 15 blocks auto-starting microphone Foreground Services on boot; tap Neha's post-reboot notification to resume.
- **AI Call Conversation** uses a transparent speakerphone route because ordinary Android apps cannot capture unrestricted internal cellular downlink audio.
- **Signing**: If no upload keystore secrets (`KEYSTORE_PATH` / `STORE_PASSWORD` / `KEY_ALIAS` / `KEY_PASSWORD`) are provided in GitHub Actions, the release APK falls back to the CI debug keystore so it installs directly on test devices.
- **Verification scope**: Automated unit/Robolectric tests, resource/icon packaging, zero-Firebase verification, and APK compilation run in GitHub Actions. Real-device testing with your personal Gemini API key on a Vivo T2x 5G (Android 15) must be performed on the physical device.
