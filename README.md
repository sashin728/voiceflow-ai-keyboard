# VoiceFlow AI Keyboard

A production-ready Android custom voice keyboard (`InputMethodService`) and Jetpack Compose companion app built in Kotlin (Min SDK 26, Target SDK 35, Gradle Kotlin DSL). Designed for **hands-free long-form dictation (15–60+ minutes)** with zero data loss and direct **Gemini Developer API** audio-to-text + translation.

## Highlights

- **Dark Modern Voice Keyboard (`InputMethodService`)**
  - Horizontal scrollable output mode bar: **`Hinglish` (default)**, `English`, `Casual Eng`, `Marathi`, `Hindi`, and **`🌐 More`** (16+ additional Indian & world languages, custom typed languages, and tones: `Clean`, `Casual`, `Formal`, `Bullet Points`).
  - Input speech is always **Auto-Detect** (supports Hindi, Marathi, English, and seamless code-switching).
  - Large hands-free **Tap-to-Record / Tap-to-Stop** button with live amplitude halo pulse, elapsed timer (`00:00` / `H:MM:SS`), **Cancel**, and **1-Tap Retry**.
  - Bottom utility row: **`ABC`** (1-tap switch to built-in QWERTY typing mode), Switch Keyboard (`🌐`), History (`📋`), Retry Last (`↺`), `Space`, `⌫ Backspace` (tap + hold repeat), and `↵ Enter`.
- **Built-in Dark QWERTY Keyboard (Strictly NO Auto-Correct)**
  - 1-tap toggle between **Voice mode** (default on launch) and **Typing mode** (`ABC` / `🎙️ Voice`).
  - Zero auto-correct, zero space word replacement, zero spell-check substitution, zero forced auto-capitalization — every key commits verbatim via `commitText`.
  - Dedicated `1–0` number row, Gboard-style `#0F172A` / `#1E293B` dark keycaps, key-preview popup bubble, haptic feedback, single-tap Shift / double-tap Caps Lock, hold-repeat Backspace, symbols pages (`?123` & `=\<` with `₹`, `$`, punctuation, emojis), and dynamic Enter/Search/Send/Done action key.
- **Whisper Mode Boost (Dheemi Aawaz)**
  - Toggle pill directly on the Voice Keyboard (plus default toggle in **Settings**).
  - Captures 16 kHz mono 16-bit PCM via `AudioRecord` with hardware `AutomaticGainControl` & `NoiseSuppressor` (when available), applies real-time software dynamic gain boost + noise-floor gating + soft limiter, and encodes to lightweight M4A/AAC inside the same save-first Foreground Service.
  - Automatically appends a subtle soft-speech cue to the Gemini prompt when Whisper Boost was used.
- **Long-Recording Reliability & Zero Data Loss**
  - Dedicated microphone **Foreground Service** (`foregroundServiceType="microphone"`) with live elapsed timer notification, `Stop`/`Cancel` actions, and partial WakeLock.
  - Compresses to **M4A / AAC (16 kHz, 32 kbps, mono)** — ~5 MB for 20 minutes of audio.
  - **Save-First Room Database** (`recordings` table): persists audio in `filesDir/recordings/` and inserts the record *before* calling Gemini.
  - Audio is never deleted on API failure/timeout; retries manually with 1 tap or automatically via **WorkManager** (`NetworkType.CONNECTED`).
  - **Smart Text Delivery**: commits straight into the active field via `InputConnection.commitText`, saves to Room, copies to Clipboard as fallback, and notifies if you switched apps mid-conversion.
- **Gemini Developer API Integration**
  - Endpoint: `https://generativelanguage.googleapis.com/v1beta/models/{model}:generateContent`
  - Default model: **`gemini-3.5-flash-lite`** (switchable to **`gemini-3.8-flash`** or any custom model ID in Settings).
  - Does **not** send deprecated `temperature`, `top_p`, or `top_k` parameters.
  - Streams **inline Base64 (`audio/mp4`)** for files ≤ 20 MB without OOM, and switches automatically to the **Gemini Files API resumable upload** for files > 20 MB (deletes the remote uploaded file after transcription succeeds).
  - OkHttp timeouts: `connect = 30s`, `write = 120s`, `read = 300s`.
- **Jetpack Compose Companion App (Material 3 Dark)**
  - **Setup Tab**: One-tap grants for Microphone & Notification permissions, Enable Keyboard in Settings, Select VoiceFlow Keyboard, plus a live test scratchpad.
  - **History & Backup Tab**: Filterable archive with playback & seek bar, Copy, Share, 1-Tap Retry, **Re-convert to any other language/tone** (reuses saved audio), and Delete.
  - **Settings Tab**: API Key encrypted with **Android Keystore AES-256-GCM** (no deprecated `security-crypto`), **Test API Key** button, Model selector, Default Output Mode & Tone, Auto-Retry toggle, and Auto-Copy toggle.

## Project Structure

```text
app/src/main/java/com/voiceflow/keyboard/
├── VoiceFlowApplication.kt
├── data/
│   ├── db/         # Room Entity, DAO, Database
│   ├── gemini/     # GeminiPromptBuilder, GeminiApiClient (inline + Files API)
│   ├── model/      # OutputModes, OutputTone, RecordingStatus
│   └── prefs/      # SecureKeyStore (AndroidKeyStore AES-GCM), AppPreferences
├── ime/            # VoiceFlowImeService (InputMethodService)
├── service/        # VoiceRecordingService (FGS), TranscriptionCoordinator, VoiceFlowController
├── ui/             # MainActivity, CustomLanguageActivity, theme, audio player, Setup/History/Settings screens
├── util/           # FormatUtils, ClipboardHelper, NotificationHelper, PermissionHelper
└── worker/         # RetryPendingRecordingsWorker (WorkManager)
```

## Download APK via GitHub Actions

1. Push to `main` (or trigger **Build VoiceFlow AI Keyboard APK** via `workflow_dispatch` in the **Actions** tab).
2. Open the completed workflow run and download the artifact **`VoiceFlow-AI-Keyboard-APK`** (`app-debug.apk`).

## Local Build & Tests

Requirements: JDK 17+, Android SDK Platform 35.

```bash
./gradlew testDebugUnitTest assembleDebug
```

The debug APK is generated at `app/build/outputs/apk/debug/app-debug.apk`.
