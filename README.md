# Alexa v5.0 — Ultimate Personal Android 15 AI Agent

Upgraded in-place from `Nova-Ai` / `Neha v4.3` (preserving package `com.aistudio.novaai.kxrqvn`, Room DB, DataStore, encrypted Keystore Gemini API key, AI Call Receptionist, isolated `:kws` wake-word process, Telecom `InCallService`, reminders, notes, memory, and all existing screens).

## What's New in v5.0
- **Full Rebrand to `Alexa`**: App name, UI, notifications, Dialer, Accessibility labels, new 3D glowing **`A`** icon suite, and dual offline wake word **`"Hey Alexa"` / `"Alexa"`** (verified GigaSpeech 3.3M BPE tokens).
- **Warm, Human-Like Voice Persona**: Natural, expressive Hindi/Hinglish/English tone with live progress updates and fast barge-in interruption.
- **Layer A — In-App Agentic Browser**: Persistent WebView (cookies stay logged in across tabs!) with Desktop/Mobile toggle, JavaScript DOM element indexing (`[1]..[120]`), React/ProseMirror/CodeMirror-safe typing & submit, safe JS evaluation, and Vision screenshot inspection. Shortcuts for **Supabase**, **ChatGPT**, **Claude**, **Gemini Web**, and **GitHub**.
- **Layer B — Upgraded External Chrome & Any-App Vision Agent**:
  - Android 11+ `AccessibilityService.takeScreenshot()` (`android:canTakeScreenshot="true"`) + Gemini Vision coordinate locator (`capture_screen_vision`).
  - Coordinate gestures (`tap_xy`, `long_press_xy`, `swipe_xy`), richer bounds map (`@(x,y)`), **Clipboard Paste fallback (`ACTION_PASTE`)**, optional **IME Enter/Submit (`ACTION_IME_ENTER`)**, and `wait_ms`.
- **Layer C — Optional Direct Connectors (AES-256-GCM Encrypted Keystore)**:
  - **Supabase**: PostgREST CRUD (`list_tables`, `select`, `insert`, `update`, `delete`) + Management API SQL (`supabase_sql` with destructive SQL confirmation guard).
  - **OpenAI (ChatGPT)**: `ask_chatgpt` direct API.
  - **Anthropic (Claude)**: `ask_claude` direct API.
  - **GitHub**: `list_repos`, `create_repo`, `read_file`, `upsert_file`, `create_issue`.
  - **Universal Webhook**: `call_webhook` (n8n, Zapier, Make, Apps Script, custom APIs).
  - Leave any connector blank and Alexa automatically uses the built-in Agent Browser instead!
- **Autonomous Multi-Step Loop (`AlexaAgentRunner`)**: Shared `AlexaToolExecutor` (50+ tools) powers **both** Gemini Live Voice and multi-step Chat tasks (`Observe → Plan → Act → Verify → Retry`).
- **Smart Confirmation Policy**: Everyday actions run immediately (no unnecessary refusals); 1-line confirmation only for destructive SQL/deletes, phone calls, personal SMS/WhatsApp sends, and payment buttons.

## Honest Android 15 Limitations
- Cannot bypass lock-screen PIN/biometrics, banking/UPI/OTP `FLAG_SECURE` screens, or CAPTCHAs.
- Initial logins to Supabase/ChatGPT/Claude/GitHub are performed once by the user inside the Agent Browser (or optional encrypted API keys in Settings).
- If the official Amazon Alexa app is active on the same device, saying `"Alexa"` may wake both.
- **Signing**: Falls back to the CI debug keystore unless upload keystore secrets are configured in GitHub Actions.
