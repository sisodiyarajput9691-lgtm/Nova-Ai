# NEHA AI — Personal Android 15 Voice Agent

Upgraded in-place from `Nova-Ai` (preserving package `com.aistudio.novaai.kxrqvn`, Firebase AI Logic, App Check, `google-services.json`, Room DB, DataStore, chat, memory, reminders, notes, vision OCR, and all existing screens).

## Core Architecture
- **One unified assistant (`NEHA`)** with **one** offline wake-word engine (`WakeWordEngine` using `sherpa-onnx` 2.0.4 + Zipformer GigaSpeech 3.3M INT8) and **one** persistent microphone Foreground Service (`NehaVoiceService`, `foregroundServiceType="microphone"`).
- **Dual offline wake phrases**:
  - `"Hey Neha"` (`@HEY_NEHA`, default threshold `0.25`)
  - `"Neha"` (`@NEHA`, stricter default threshold `0.34` to reduce false triggers)
  - Both phrases feed independent sensitivity sliders via `assets/kws/keywords_template.txt` and activate the exact same `NEHA` assistant.
  - Pre-roll audio ring buffer (~1.5s) preserves commands spoken right after `"Neha"` while Gemini Live connects.
- **Gemini Live via existing Firebase AI Logic**: `Firebase.ai.liveModel(...)` (`firebase-ai:18.1.0`, App Check secured — **no hardcoded API keys**). Supports `gemini-3.8-live` (default) and `gemini-4-live`, barge-in interruption, live input/output transcripts, session resumption, and async tool calling.
- **Native Android Telecom (`RoleManager.ROLE_DIALER`)**: `NehaInCallService` + `NehaDialerActivity` (`ACTION_DIAL` / `tel:`) + `CallController` for incoming answer/reject, outgoing calls (with ambiguous contact detection), disconnect, speaker, mute, hold, and missed-call notifications.
- **Call ↔ Wake-Word Mic Coordination**: Keeps offline wake listening available during `RINGING` (when permitted), immediately pauses NEHA's mic when a call becomes `DIALING`/`ACTIVE`/`HOLDING`, and cleanly resumes afterward.
- **Experimental AI Call Conversation**: Opt-in during an active call only. Uses speakerphone + permitted mic audio with `AcousticEchoCanceler` + `NoiseSuppressor` + feedback suppression + visible active indicator and instant Stop button.
- **Verified `AudioManager` Volume & Device Controls**: Media, Ringtone, Alarm, Call, and Notification streams (up, down, percentage, max, silent/vibrate/normal with DND policy checks and read-back verification) plus rear flashlight toggle.
- **Upgraded Accessibility & Notifications**: Semantic-first `AccessibilityNodeInfo` actions (`click`, `long_click`, `scroll`, `set_text`, global Back/Home/Recents/Notifications) with gesture fallbacks and password masking inside `NovaAccessibilityService` (class name preserved), plus opt-in `NehaNotificationListenerService`.
- **11-Item NEHA Permissions Dashboard**: Live Android status checks for Microphone, Contacts, Phone, Default Dialer role, Notifications, Accessibility Service, Notification Listener, Do Not Disturb policy, Battery optimization, Foreground mic service, Internet, and Firebase AI Logic.
- **Safety & Privacy**: Hard-coded `NehaSafetyGate` blocks calls, message drafts, deletes, and risky UI taps until explicit user speech confirmation (*"yes / haan / go ahead"*) or tapping **Confirm**. Includes **Pause Listening**, **Stop Assistant**, and **Emergency Stop**.

## Vivo T2x 5G (Android 15) Setup Guide
1. Install the built Debug APK (`neha-ai-debug.apk`).
2. Open **NEHA AI → Permissions Dashboard** and grant:
   - **Microphone** & **Notifications**
   - **Contacts** & **Phone** (for calling by name and call state)
   - **Default Dialer Role** → choose **NEHA Phone** for full `InCallService` answer/reject/speaker/mute control
   - **Accessibility Service** → on Android 13–15 sideloaded APKs, tap **App Info → ⋮ → Allow restricted settings** first, then turn on **NEHA Phone Control**
   - **Notification Listener** *(optional, to read/open notifications)*
   - **Do Not Disturb Access** *(optional, required for Silent mode / 0% ringtone)*
   - **Battery Optimization** → set to **Unrestricted**
3. **Vivo Funtouch OS 15 background tips**:
   - Settings → Battery → Background power consumption management → **Neha AI** → **High background power usage / Don't restrict**.
   - Allow **Autostart** if listed.
   - Lock **Neha AI** in the Recents switcher.
4. Go to **Voice HUD → Start Standby** to begin offline `"Hey Neha"` / `"Neha"` listening.

## Known Android 15 / Vivo T2x 5G Limitations
- Cannot listen when the phone is completely **powered off**.
- Screen-off / locked-screen wake detection depends on Android and Vivo's battery manager keeping the `microphone` Foreground Service alive; guaranteed 24/7 availability cannot be promised.
- Android 15 forbids auto-starting a `microphone` Foreground Service from `BOOT_COMPLETED`; after reboot, `NehaBootReceiver` posts a notification to resume with one tap.
- **AI Call Conversation** is experimental: ordinary Android apps do not have unrestricted access to internal cellular downlink call audio without hidden/root APIs; it uses a transparent speakerphone route.
- **Unit/CI verification vs. real-device testing**: All automated unit tests and APK packaging run in GitHub Actions. Real-device testing on a Vivo T2x 5G (Android 15) — including wake-word accuracy/false wakes for Hindi-accented `"Hey Neha"` / `"Neha"`, screen-off behavior, battery drain, Telecom role behavior, and AI Call Conversation echo performance — must be performed on the physical phone.
