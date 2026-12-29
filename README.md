# VaaniFlow

An open-source, privacy-first Android voice keyboard and meeting notes app built in Kotlin (Min SDK 26, Target SDK 35, Jetpack Compose, `InputMethodService`, Room, ForegroundService, Gemini Developer API).

[![Download VaaniFlow.apk](https://img.shields.io/badge/Download-VaaniFlow.apk-6C7CFF?style=for-the-badge&logo=android&logoColor=white)](https://github.com/sashin728/voiceflow-ai-keyboard/releases/latest/download/VaaniFlow.apk)

**1-Tap Direct Download (no GitHub login required):**
https://github.com/sashin728/voiceflow-ai-keyboard/releases/latest/download/VaaniFlow.apk

---

## Features

- **Hands-Free Voice Keyboard (`InputMethodService`)**
  - Tap once to speak for 15–60+ minutes, tap Stop when done. Runs inside a dedicated microphone `ForegroundService` (`M4A / AAC`, 16 kHz, 32 kbps mono) so Android keeps recording even with the screen locked.
  - **Wispr-style smart cleanup:** Automatically removes filler words (*"um"*, *"uh"*, *"matlab"*, *"kya bolte hain"*, *"basically"*), stutters, false starts, repeated phrases, and mid-sentence self-corrections — outputting only the clean intended message.
- **Hinglish Default + Strict Language/Script Lock**
  - Always **Auto-Detects** spoken Hindi, Marathi, English, or mixed code-switching.
  - Top bar chips: **`Hinglish` (default)**, `English`, `Casual Eng`, `Marathi`, `Hindi`, plus **`🌐 More`** for 16+ languages, custom typed languages, and tones (`Clean`, `Casual`, `Formal`, `Bullet Points`).
  - Hard script locks ensure **Marathi** and **Hindi** output strictly in Devanagari script, **Hinglish** strictly in Roman/Latin script, and **English** / **Casual Eng** strictly in English.
- **Whisper Mode Boost (Dheemi Aawaz)**
  - Toggle directly on the Voice keyboard, Meeting tab, or Settings. Uses `AudioRecord` + hardware `AutomaticGainControl` & `NoiseSuppressor` (when supported) + real-time software dynamic gain boost and soft limiter to capture soft/whispered speech cleanly.
- **Gboard-Style Multi-Touch QWERTY, `Type→Lang` & Unicode Fonts**
  - Clean `⌨️` button directly to the left of the center Mic switches seamlessly to a spacious **4-row QWERTY** layout (`q–p` with `1–0` top-right hints & long-press digits, single-tap Shift / double-tap Caps Lock, `?123` & `=\<` symbols/currency/emojis, hold-repeat Backspace, key-preview popup, dynamic Enter/Search/Send, and bottom `WindowInsets` safe-area padding).
  - **Multi-touch two-thumb engine** (`VaaniFlowKeyCanvasView`) flushes overlapping thumb presses immediately with full-bleed hitboxes so rapid typing never drops a keystroke.
  - **`Type→Lang` Compose-to-Translate** (default `OFF`): Buffer Hinglish/Hindi/English right above the QWERTY keys with 1-tap target language chips, then press `→` or Enter to commit the translated result into any app.
  - **`Aa` Stylish Unicode Fonts**: Apply `Normal`, `𝐁𝐨𝐥𝐝`, `𝐼𝑡𝑎𝑙𝑖𝑐`, `𝑩𝒐𝒍𝒅 𝑰𝒕𝒂𝒍𝒊𝒄`, `𝓢𝓬𝓻𝓲𝓹𝓽`, `𝔊𝔬𝔱𝔥𝔦𝔠`, `𝙼𝚘𝚗𝚘𝚜𝚙𝚊𝚌𝚎`, `Ⓒⓘⓡⓒⓛⓔⓓ`, `Sᴍᴀʟʟ Cᴀᴘs`, `𝕊𝕥𝕣𝕦𝕔𝕜`, or `Ｗｉｄｅ` directly to Latin text (while keeping Devanagari, emojis, and URLs untouched).
  - **1-Tap `Paste` & `🌐 Tr` Clipboard Translate** buttons, plus a persistent **`Auto: OFF` / `Auto: ON` toggle** (defaults to **`OFF`** for 100% verbatim Hinglish/Marathi typing; **`ON`** adds sentence auto-cap, offline English typo fixes, and a 1-tap `Undo` chip).
  - **Big 3×4 Calculator Numpad** (with `+ - * /` left, `% _ ⌫ ↵` right, and `ABC` / `!?#` toggles) auto-opens for number/phone fields and is also available via `1234` in `?123`.
  - Choose your **Default Keyboard View** (`Voice (Mic)` or `QWERTY Keyboard`) in Settings.
- **Screen Translator (Floating Bubble + Notification Auto-Translate)**
  - Optional draggable edge-snapped **`🌐` Floating Translate Bubble** (uses Overlay + Accessibility permissions) that reads visible chat text on tap and shows a dark overlay card with `Hindi | Hinglish | Marathi | English`, `Copy`, and `Close`.
  - Optional **Incoming Notification Auto-Translate** (`NotificationListenerService`) for WhatsApp, WhatsApp Business, Instagram, and Facebook Messenger into your chosen Reading Language (defaults to `Hindi`).
- **Meeting Notes & Summary Mode**
  - Dedicated **Meeting** tab for 30–60+ minute recordings with Pause/Resume/Stop controls and live timer notification.
  - Automatically generates and saves a structured **Summary**, **Key Points**, **Action Items**, and expandable **Full Clean Transcript** in your chosen language — with inline audio playback, Copy, Share, Retry, and Re-generate in another language.
- **Offline Retry & Zero Data Loss**
  - Every dictation and meeting recording is saved to local app storage and Room DB *before* calling Gemini. Audio is never deleted on failure; retry with 1 tap or automatically via WorkManager when internet returns.
  - Uses **`gemini-3.5-flash-lite`** by default (switchable to **`gemini-3.8-flash`** or any custom model ID), inline Base64 ≤ 20 MB, and Gemini Files API resumable upload > 20 MB (auto-deleted remotely after success). No deprecated sampling parameters are sent.
- **Permanent Release Signing & Auto-Updater**
  - Releases are permanently signed via GitHub Secrets (`KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`) so updates always install in-place without losing your API key, settings, or history.
  - Checks `version.json` on GitHub Releases every 24 hours (plus throttled check on app open and manual check in **Settings → App Updates**) and surfaces a dismissible keyboard top pill, a 1-time notification, and an in-app updater dialog with live download progress.

---

## 4-Step Setup Guide (Bring Your Own Free Gemini API Key)

VaaniFlow is **100% BYOK (Bring Your Own Key)** — no API key is bundled in the app, and your key is encrypted locally with **Android Keystore AES-256-GCM**.

1. **Download & Install:** Tap [VaaniFlow.apk](https://github.com/sashin728/voiceflow-ai-keyboard/releases/latest/download/VaaniFlow.apk) and install it on your Android phone (Android 8.0+).
2. **Get a Free Gemini API Key:** Visit [Google AI Studio](https://aistudio.google.com/apikey), sign in with your Google account, and click **Create API key**.
3. **Paste & Test in VaaniFlow:** Open **VaaniFlow → Settings**, paste your API key, tap **Save Key**, and tap **Test API Key** to verify the connection.
4. **Complete Setup Permissions:** Open the **Setup** tab and tap the 4 buttons to grant Microphone & Notification permissions, enable **VaaniFlow** in Keyboard Settings, and select **VaaniFlow** as your active keyboard.

---

## Build Locally

Requirements: JDK 17+, Android SDK Platform 35.

```bash
./gradlew testDebugUnitTest assembleDebug
```

## License

MIT License — see [LICENSE](LICENSE).
